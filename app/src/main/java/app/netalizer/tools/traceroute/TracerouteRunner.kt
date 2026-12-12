package app.netalizer.tools.traceroute

import app.netalizer.di.IoDispatcher
import app.netalizer.tools.ping.IpFamily
import app.netalizer.tools.ping.PingLine
import app.netalizer.tools.ping.PingParser
import app.netalizer.tools.ping.PingRunner
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet6Address
import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton

/** What one TTL-limited probe saw. */
sealed interface ProbeResult {
    /** A router on the path answered with ICMP time exceeded. */
    data class Hop(val address: String) : ProbeResult
    /** The destination itself answered. [timeMs] is ping's own measurement when available. */
    data class Reached(val address: String, val timeMs: Double?) : ProbeResult
    data class Unreachable(val address: String?) : ProbeResult
    data object NoReply : ProbeResult
}

object TracerouteParser {
    /** Interprets the full output of `ping -c 1 -t <ttl> <dest>`. */
    fun parseProbe(output: String): ProbeResult {
        var result: ProbeResult = ProbeResult.NoReply
        for (raw in output.lineSequence()) {
            when (val line = PingParser.parse(raw)) {
                is PingLine.TtlExceeded -> return ProbeResult.Hop(line.from)
                is PingLine.Reply -> return ProbeResult.Reached(line.from, line.timeMs)
                is PingLine.Unreachable -> result = ProbeResult.Unreachable(line.from)
                else -> Unit
            }
        }
        return result
    }

    /** True when the binary rejected the flag, i.e. we picked the wrong TTL option. */
    fun isUsageError(output: String): Boolean = output.lineSequence().any {
        (PingParser.parse(it) as? PingLine.Error)?.kind == PingLine.ErrorKind.USAGE
    }
}

enum class HopStatus { PENDING, RESPONDED, DESTINATION, TIMEOUT, UNREACHABLE }

data class Hop(
    val number: Int,
    val status: HopStatus = HopStatus.PENDING,
    val address: String? = null,
    val hostname: String? = null,
    val rttMs: Double? = null,
    /** True when the RTT is wall-clock time around the probe, not ping's own figure. */
    val rttApproximate: Boolean = false,
)

sealed interface TraceEvent {
    data class Started(val target: String, val address: String, val maxHops: Int) : TraceEvent
    data class HopUpdated(val hop: Hop) : TraceEvent
    data class Finished(val reached: Boolean, val hops: Int) : TraceEvent
}

data class TraceOptions(
    val maxHops: Int = 30,
    val timeoutSeconds: Int = 2,
    val probesPerHop: Int = 2,
    val parallelism: Int = 6,
    val family: IpFamily = IpFamily.AUTO,
)

/**
 * Traceroute built on the system ping: one ping per TTL, parsing "Time to live exceeded"
 * replies. Hops are probed in parallel batches; results stream in hop by hop.
 */
@Singleton
class TracerouteRunner @Inject constructor(
    private val pingRunner: PingRunner,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) {
    @Volatile private var ttlFlag: String? = null

    fun trace(target: String, options: TraceOptions): Flow<TraceEvent> = channelFlow {
        val address = pingRunner.resolve(target, options.family)
        val ip = address.hostAddress!!.substringBefore('%')
        send(TraceEvent.Started(target, ip, options.maxHops))

        val flag = ttlFlag ?: detectTtlFlag(address).also { ttlFlag = it }
        val mutex = Mutex()
        var destinationHop = Int.MAX_VALUE

        var ttl = 1
        while (ttl <= options.maxHops && ttl < destinationHop) {
            val batch = ttl until minOf(ttl + options.parallelism, options.maxHops + 1)
            coroutineScope {
                batch.map { hopNumber ->
                    async {
                        send(TraceEvent.HopUpdated(Hop(hopNumber)))
                        val hop = probeHop(address, hopNumber, flag, options)
                        if (hop.status == HopStatus.DESTINATION) {
                            mutex.withLock { destinationHop = minOf(destinationHop, hopNumber) }
                        }
                        hop
                    }
                }.awaitAll().forEach { hop ->
                    if (hop.number <= destinationHop) {
                        send(TraceEvent.HopUpdated(hop))
                        hop.address?.let { addr ->
                            launch {
                                reverseDns(addr)?.let { name -> send(TraceEvent.HopUpdated(hop.copy(hostname = name))) }
                            }
                        }
                    }
                }
            }
            ttl = batch.last + 1
        }
        val reached = destinationHop != Int.MAX_VALUE
        send(TraceEvent.Finished(reached, if (reached) destinationHop else options.maxHops))
    }.flowOn(io)

    private suspend fun probeHop(dest: InetAddress, ttl: Int, flag: String, o: TraceOptions): Hop {
        repeat(o.probesPerHop) {
            val started = System.nanoTime()
            val output = runPing(dest, ttl, flag, o.timeoutSeconds)
            val wallMs = (System.nanoTime() - started) / 1_000_000.0
            when (val r = TracerouteParser.parseProbe(output)) {
                is ProbeResult.Hop -> return Hop(ttl, HopStatus.RESPONDED, r.address, rttMs = wallMs, rttApproximate = true)
                is ProbeResult.Reached -> return Hop(ttl, HopStatus.DESTINATION, r.address, rttMs = r.timeMs ?: wallMs, rttApproximate = r.timeMs == null)
                is ProbeResult.Unreachable -> return Hop(ttl, HopStatus.UNREACHABLE, r.address)
                ProbeResult.NoReply -> Unit
            }
        }
        return Hop(ttl, HopStatus.TIMEOUT)
    }

    private suspend fun runPing(dest: InetAddress, ttl: Int, flag: String, timeout: Int): String {
        val command = PingRunner.pingCommand(dest is Inet6Address) +
            listOf("-n", "-c", "1", "-W", timeout.toString(), flag, ttl.toString(), dest.hostAddress!!.substringBefore('%'))
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        return try {
            runInterruptible(io) { process.inputStream.bufferedReader().readText().also { process.waitFor() } }
        } finally {
            process.destroy()
        }
    }

    /** iputils/toybox use -t for TTL; BSD-style binaries use -m. Try -t first. */
    private suspend fun detectTtlFlag(dest: InetAddress): String {
        val output = runCatching { runPing(dest, 64, "-t", 1) }.getOrDefault("")
        return if (TracerouteParser.isUsageError(output)) "-m" else "-t"
    }

    private suspend fun reverseDns(address: String): String? = withTimeoutOrNull(3_000) {
        runInterruptible(io) {
            runCatching {
                val addr = InetAddress.getByName(address)
                addr.canonicalHostName.takeIf { it != address && it != addr.hostAddress }
            }.getOrNull()
        }
    }
}
