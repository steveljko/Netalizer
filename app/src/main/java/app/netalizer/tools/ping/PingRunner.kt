package app.netalizer.tools.ping

import app.netalizer.core.net.TcpOutcome
import app.netalizer.core.net.TcpProbe
import app.netalizer.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

enum class IpFamily { AUTO, IPV4, IPV6 }

enum class PingMethod { ICMP, TCP }

data class PingOptions(
    val count: Int,
    val intervalSeconds: Double = 1.0,
    val timeoutSeconds: Int = 2,
    val packetSize: Int = 56,
    val family: IpFamily = IpFamily.AUTO,
    /** Port used by the TCP fallback. */
    val tcpPort: Int = 443,
)

sealed interface PingEvent {
    data class Started(val target: String, val address: String, val method: PingMethod) : PingEvent
    data class Reply(val seq: Int, val from: String, val timeMs: Double, val ttl: Int?, val bytes: Int?) : PingEvent
    data class Lost(val seq: Int, val reason: String? = null) : PingEvent
    data class Finished(val stats: PingStats) : PingEvent
}

/** Thrown when ICMP isn't usable so the caller can explain the TCP fallback. */
class IcmpUnavailableException(message: String) : Exception(message)

@Singleton
class PingRunner @Inject constructor(
    @param:IoDispatcher private val io: CoroutineDispatcher,
    private val localNetwork: app.netalizer.core.net.LocalNetworkAccess,
) {

    fun ping(target: String, options: PingOptions): Flow<PingEvent> = channelFlow {
        val address = resolve(target, options.family)
        val icmpOk = try {
            runIcmp(target, address, options)
            true
        } catch (_: IcmpUnavailableException) {
            false
        }
        if (!icmpOk) runTcp(target, address, options)
    }.flowOn(io)

    suspend fun resolve(target: String, family: IpFamily): InetAddress = withContext(io) {
        val all = runInterruptible { InetAddress.getAllByName(target) }.toList()
        val picked = when (family) {
            IpFamily.AUTO -> all.firstOrNull { it is Inet4Address } ?: all.first()
            IpFamily.IPV4 -> all.firstOrNull { it is Inet4Address } ?: throw UnknownHostException("$target has no IPv4 address")
            IpFamily.IPV6 -> all.firstOrNull { it is Inet6Address } ?: throw UnknownHostException("$target has no IPv6 address")
        }
        localNetwork.requireFor(picked)
        picked
    }

    private suspend fun ProducerScope<PingEvent>.runIcmp(target: String, address: InetAddress, o: PingOptions) {
        val isV6 = address is Inet6Address
        val command = buildList {
            addAll(pingCommand(isV6))
            add("-n")
            add("-c"); add(o.count.toString())
            // Unprivileged ping refuses intervals under 0.2 s.
            add("-i"); add(String.format(Locale.US, "%.1f", o.intervalSeconds.coerceAtLeast(0.2)))
            add("-W"); add(o.timeoutSeconds.toString())
            add("-s"); add(o.packetSize.toString())
            add(address.hostAddress!!.substringBefore('%'))
        }
        val process = try {
            ProcessBuilder(command).redirectErrorStream(true).start()
        } catch (e: Exception) {
            throw IcmpUnavailableException(e.message ?: "cannot start ping")
        }

        val rtts = mutableListOf<Double>()
        var nextSeq = 1
        var sentStarted = false
        var summary: PingLine.Summary? = null

        try {
            runInterruptible {
                process.inputStream.bufferedReader().useLines { lines ->
                    for (raw in lines) {
                        when (val line = PingParser.parse(raw)) {
                            is PingLine.Header -> {
                                sentStarted = true
                                trySendBlocking(PingEvent.Started(target, address.hostAddress!!.substringBefore('%'), PingMethod.ICMP))
                            }
                            is PingLine.Reply -> {
                                val seq = line.seq ?: nextSeq
                                // ping prints nothing for lost packets; fill the gap.
                                while (nextSeq < seq) trySendBlocking(PingEvent.Lost(nextSeq++))
                                if (line.timeMs != null) {
                                    rtts += line.timeMs
                                    trySendBlocking(PingEvent.Reply(seq, line.from, line.timeMs, line.ttl, line.bytes))
                                }
                                nextSeq = maxOf(nextSeq, seq + 1)
                            }
                            is PingLine.Unreachable -> {
                                val seq = line.seq ?: nextSeq
                                while (nextSeq < seq) trySendBlocking(PingEvent.Lost(nextSeq++))
                                trySendBlocking(PingEvent.Lost(seq, line.reason.ifBlank { "unreachable" }))
                                nextSeq = maxOf(nextSeq, seq + 1)
                            }
                            is PingLine.TtlExceeded -> {
                                val seq = line.seq ?: nextSeq
                                trySendBlocking(PingEvent.Lost(seq, "TTL exceeded at ${line.from}"))
                                nextSeq = maxOf(nextSeq, seq + 1)
                            }
                            is PingLine.Timeout -> {
                                val seq = line.seq ?: nextSeq
                                if (seq >= nextSeq) {
                                    while (nextSeq < seq) trySendBlocking(PingEvent.Lost(nextSeq++))
                                    trySendBlocking(PingEvent.Lost(seq))
                                    nextSeq = seq + 1
                                }
                            }
                            is PingLine.Summary -> summary = line
                            is PingLine.Error -> when (line.kind) {
                                PingLine.ErrorKind.PERMISSION, PingLine.ErrorKind.USAGE ->
                                    if (!sentStarted) throw IcmpUnavailableException(line.message)
                                PingLine.ErrorKind.UNKNOWN_HOST -> throw UnknownHostException(line.message)
                                PingLine.ErrorKind.NETWORK_UNREACHABLE ->
                                    throw java.net.NoRouteToHostException(line.message)
                                PingLine.ErrorKind.OTHER -> if (!sentStarted) throw IcmpUnavailableException(line.message)
                            }
                            is PingLine.RttSummary, null -> Unit
                        }
                    }
                }
                process.waitFor()
            }
        } finally {
            process.destroy()
        }

        if (!sentStarted) throw IcmpUnavailableException("ping produced no output")
        val sent = summary?.transmitted ?: o.count
        while (nextSeq <= sent) send(PingEvent.Lost(nextSeq++))
        send(PingEvent.Finished(PingStats.of(sent, rtts)))
    }

    /** TCP connect timing: an answer (SYN-ACK or RST) proves the host is up. */
    private suspend fun ProducerScope<PingEvent>.runTcp(target: String, address: InetAddress, o: PingOptions) {
        val ip = address.hostAddress!!.substringBefore('%')
        send(PingEvent.Started(target, ip, PingMethod.TCP))
        val rtts = mutableListOf<Double>()
        for (seq in 1..o.count) {
            val started = System.nanoTime()
            val result = TcpProbe.connect(address, o.tcpPort, o.timeoutSeconds * 1000, io)
            when (result.outcome) {
                TcpOutcome.OPEN, TcpOutcome.REFUSED -> {
                    rtts += result.elapsedMs
                    send(PingEvent.Reply(seq, ip, result.elapsedMs, null, null))
                }
                TcpOutcome.TIMEOUT -> send(PingEvent.Lost(seq))
                TcpOutcome.UNREACHABLE -> send(PingEvent.Lost(seq, "unreachable"))
            }
            if (seq < o.count) {
                val waitMs = (o.intervalSeconds * 1000).roundToInt() - (System.nanoTime() - started) / 1_000_000
                if (waitMs > 0) delay(waitMs)
            }
        }
        send(PingEvent.Finished(PingStats.of(o.count, rtts)))
    }

    companion object {
        /** IPv6 uses ping6 where it exists (older Android), else `ping -6`. */
        fun pingCommand(ipv6: Boolean): List<String> = when {
            !ipv6 -> listOf(binary("ping"))
            File("/system/bin/ping6").exists() -> listOf("/system/bin/ping6")
            else -> listOf(binary("ping"), "-6")
        }

        private fun binary(name: String): String =
            listOf("/system/bin/$name", "/system/xbin/$name", "/bin/$name", "/sbin/$name")
                .firstOrNull { File(it).exists() } ?: name
    }
}
