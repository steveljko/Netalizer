package app.netalizer.tools.lan

import app.netalizer.core.net.Ipv4
import app.netalizer.core.net.Ipv4Subnet
import app.netalizer.core.net.TcpOutcome
import app.netalizer.core.net.TcpProbe
import app.netalizer.data.oui.OuiDatabase
import app.netalizer.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

data class LanDevice(
    val ip: String,
    val sortKey: Long,
    val isSelf: Boolean = false,
    val isGateway: Boolean = false,
    val rttMs: Double? = null,
    /** How the host answered first, e.g. "TCP 443" or "ICMP". */
    val detectedBy: String? = null,
    val openPorts: List<Int> = emptyList(),
    val hostname: String? = null,
    val mdnsName: String? = null,
    val mdnsServices: List<String> = emptyList(),
    val model: String? = null,
    val netbiosName: String? = null,
    val netbiosGroup: String? = null,
    val mac: String? = null,
    val vendor: String? = null,
) {
    val displayName: String? get() = mdnsName ?: netbiosName ?: hostname
}

sealed interface LanEvent {
    data class Started(val subnet: Ipv4Subnet, val total: Int, val truncated: Boolean) : LanEvent
    data class Progress(val done: Int, val total: Int) : LanEvent
    data class Device(val device: LanDevice) : LanEvent
    data object SweepFinished : LanEvent
}

data class LanScanConfig(
    val selfIp: Int,
    val prefix: Int,
    val gateway: Int?,
    val concurrency: Int = 64,
    val timeoutMs: Int = 700,
)

/**
 * Sweeps the local IPv4 subnet. Liveness = any TCP answer (SYN-ACK or RST) on a set of common
 * ports, or InetAddress.isReachable (ICMP echo where the kernel allows it). Android 10+ hides
 * the ARP table, so MAC addresses only appear when a host volunteers one (NetBIOS).
 */
@Singleton
class LanScanner @Inject constructor(
    @param:IoDispatcher private val io: CoroutineDispatcher,
    private val oui: OuiDatabase,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val connectDispatcher = Dispatchers.IO.limitedParallelism(1024)

    fun scan(config: LanScanConfig): Flow<LanEvent> = channelFlow {
        val full = Ipv4Subnet.containing(config.selfIp, config.prefix)
        // Very large subnets (e.g. /16) would take minutes; scan the /24 around us instead.
        val subnet = if (full.prefix < MIN_PREFIX) Ipv4Subnet.containing(config.selfIp, 24) else full
        val hosts = subnet.hosts().toList()
        send(LanEvent.Started(subnet, hosts.size, truncated = subnet != full))
        oui.load()

        val semaphore = Semaphore(config.concurrency)
        val done = AtomicInteger()
        val alive = java.util.concurrent.ConcurrentHashMap<Int, LanDevice>()
        coroutineScope {
            hosts.forEach { host ->
                launch {
                    val device = semaphore.withPermit { probe(host, config) }
                    if (device != null) {
                        alive[host] = device
                        send(LanEvent.Device(device))
                    }
                    send(LanEvent.Progress(done.incrementAndGet(), hosts.size))
                }
            }
        }
        send(LanEvent.SweepFinished)

        // Name resolution for the hosts that answered.
        val names = Semaphore(32)
        coroutineScope {
            alive.values.forEach { device ->
                launch {
                    names.withPermit {
                        val enriched = enrich(device)
                        if (enriched != device) send(LanEvent.Device(enriched))
                    }
                }
            }
        }
    }

    private suspend fun ProducerScope<LanEvent>.probe(host: Int, c: LanScanConfig): LanDevice? {
        val ip = Ipv4.format(host)
        val base = LanDevice(
            ip = ip,
            sortKey = host.toLong() and 0xFFFFFFFFL,
            isSelf = host == c.selfIp,
            isGateway = host == c.gateway,
        )
        if (base.isSelf) return base.copy(rttMs = 0.0, detectedBy = "self")
        val address = InetAddress.getByAddress(Ipv4.toBytes(host))

        return coroutineScope {
            val tcp = PROBE_PORTS.map { port ->
                async {
                    val r = TcpProbe.connect(address, port, c.timeoutMs, connectDispatcher)
                    when (r.outcome) {
                        TcpOutcome.OPEN, TcpOutcome.REFUSED -> Triple(port, r.elapsedMs, r.outcome == TcpOutcome.OPEN)
                        else -> null
                    }
                }
            }
            val icmp = async(connectDispatcher) {
                val start = System.nanoTime()
                val ok = runCatching { runInterruptible { address.isReachable(c.timeoutMs) } }.getOrDefault(false)
                if (ok) (System.nanoTime() - start) / 1_000_000.0 else null
            }
            val answers = tcp.awaitAll().filterNotNull()
            val icmpMs = icmp.await()
            val fastest = answers.minByOrNull { it.second }
            when {
                fastest != null && (icmpMs == null || fastest.second <= icmpMs) ->
                    base.copy(rttMs = fastest.second, detectedBy = "TCP ${fastest.first}", openPorts = answers.filter { it.third }.map { it.first }.sorted())
                icmpMs != null ->
                    base.copy(rttMs = icmpMs, detectedBy = "ICMP", openPorts = answers.filter { it.third }.map { it.first }.sorted())
                base.isGateway -> base // Always list the gateway, even if it ignores probes.
                else -> null
            }
        }
    }

    private suspend fun enrich(device: LanDevice): LanDevice = coroutineScope {
        val rdns = async { reverseDns(device.ip) }
        val nb = async { netBios(device.ip) }
        val hostname = rdns.await()
        val netbios = nb.await()
        val mac = netbios?.mac
        device.copy(
            hostname = hostname ?: device.hostname,
            netbiosName = netbios?.name ?: device.netbiosName,
            netbiosGroup = netbios?.group ?: device.netbiosGroup,
            mac = mac ?: device.mac,
            vendor = oui.vendorFor(mac) ?: device.vendor,
        )
    }

    private suspend fun reverseDns(ip: String): String? = withTimeoutOrNull(2_500) {
        runInterruptible(io) {
            runCatching {
                InetAddress.getByName(ip).canonicalHostName.takeIf { it != ip }
            }.getOrNull()
        }
    }

    private suspend fun netBios(ip: String): NetBiosInfo? = withTimeoutOrNull(2_000) {
        runInterruptible(io) {
            try {
                DatagramSocket().use { socket ->
                    socket.soTimeout = 1_200
                    val request = NetBios.nodeStatusRequest(Random.nextInt(0x10000))
                    socket.send(DatagramPacket(request, request.size, InetAddress.getByName(ip), NetBios.PORT))
                    val buf = ByteArray(1024)
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    NetBios.parseNodeStatus(buf, packet.length)
                }
            } catch (_: SocketTimeoutException) {
                null
            } catch (_: java.io.IOException) {
                null
            }
        }
    }

    companion object {
        /** Ports the spec asks for: web, ssh, SMB/NetBIOS, DNS, mDNS, Apple lockdown (iPhones). */
        val PROBE_PORTS = listOf(80, 443, 22, 445, 139, 53, 5353, 62078)
        const val MIN_PREFIX = 22
    }
}
