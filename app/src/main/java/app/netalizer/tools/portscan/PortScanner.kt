package app.netalizer.tools.portscan

import app.netalizer.core.net.TcpOutcome
import app.netalizer.core.net.TcpProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton

enum class PortState { OPEN, CLOSED, FILTERED }

data class PortResult(val port: Int, val state: PortState, val latencyMs: Double)

enum class PortPreset { COMMON, TOP_100, TOP_1000, CUSTOM }

object PortPresets {
    val COMMON = listOf(
        21, 22, 23, 25, 53, 80, 110, 111, 135, 139, 143, 443, 445, 465, 587, 993, 995,
        1433, 1723, 3306, 3389, 5432, 5900, 6379, 8080, 8443,
    )

    /** The 100 ports most often found open on the Internet (well-known ordering, nmap-style). */
    val TOP_100 = listOf(
        7, 9, 13, 21, 22, 23, 25, 26, 37, 53, 79, 80, 81, 88, 106, 110, 111, 113, 119, 135, 139, 143, 144, 179, 199,
        389, 427, 443, 444, 445, 465, 513, 514, 515, 543, 544, 548, 554, 587, 631, 646, 873, 990, 993, 995, 1025,
        1026, 1027, 1028, 1029, 1110, 1433, 1720, 1723, 1755, 1900, 2000, 2001, 2049, 2121, 2717, 3000, 3128, 3306,
        3389, 3986, 4899, 5000, 5009, 5051, 5060, 5101, 5190, 5357, 5432, 5631, 5666, 5800, 5900, 6000, 6001, 6646,
        7070, 8000, 8008, 8009, 8080, 8081, 8443, 8888, 9100, 9999, 10000, 32768, 49152, 49153, 49154, 49155,
        49156, 49157,
    )

    private val EXTRA_HIGH = listOf(
        1080, 1194, 1352, 1434, 1521, 1883, 2082, 2083, 2086, 2087, 2181, 2222, 2375, 2376, 2483, 2484, 3001,
        3260, 3268, 3269, 3333, 3690, 4000, 4040, 4369, 4443, 4444, 4567, 4711, 4848, 5001, 5002, 5003, 5004,
        5005, 5006, 5007, 5008, 5010, 5222, 5223, 5269, 5353, 5355, 5433, 5555, 5601, 5672, 5683, 5800, 5801,
        5901, 5902, 5903, 5984, 5985, 5986, 6080, 6443, 6667, 6881, 7000, 7001, 7002, 7071, 7080, 7443, 7547,
        7777, 8001, 8002, 8010, 8020, 8042, 8060, 8069, 8086, 8088, 8089, 8090, 8091, 8096, 8123, 8180, 8181,
        8200, 8222, 8243, 8280, 8281, 8333, 8384, 8400, 8444, 8500, 8530, 8531, 8545, 8649, 8686, 8800, 8834,
        8880, 8883, 8899, 8983, 9000, 9001, 9002, 9042, 9043, 9060, 9080, 9090, 9091, 9092, 9200, 9300, 9418,
        9443, 9600, 9800, 9876, 9981, 10001, 10050, 10051, 10243, 11211, 15672, 16992, 16993, 17000, 18080,
        19999, 20000, 25565, 27017, 27018, 28017, 32400, 37777, 44818, 47808, 49158, 49159, 49160, 50000,
        50070, 51413, 54321, 55443, 60000, 62078,
    )

    /**
     * About 1000 ports: the top 100, then every well-known port (1–1023), then common higher
     * service ports, deduplicated and capped. An approximation of frequency-ranked top-1000 lists.
     */
    val TOP_1000: List<Int> by lazy {
        val ordered = LinkedHashSet<Int>()
        ordered += TOP_100
        ordered += EXTRA_HIGH
        ordered += 1..1023
        ordered.take(1000).sorted()
    }

    fun ports(preset: PortPreset): List<Int> = when (preset) {
        PortPreset.COMMON -> COMMON
        PortPreset.TOP_100 -> TOP_100
        PortPreset.TOP_1000 -> TOP_1000
        PortPreset.CUSTOM -> emptyList()
    }
}

/**
 * TCP connect scan. A fixed pool of workers pulls ports from a channel, so memory stays flat
 * even for 65 535 ports. Cancelling the collecting coroutine closes in-flight sockets at once.
 */
@Singleton
class PortScanner @Inject constructor() {

    @OptIn(ExperimentalCoroutinesApi::class)
    private val dispatcher = Dispatchers.IO.limitedParallelism(1024)

    fun scan(address: InetAddress, ports: List<Int>, concurrency: Int, timeoutMs: Int): Flow<PortResult> = channelFlow {
        val queue = Channel<Int>(Channel.UNLIMITED)
        ports.forEach { queue.trySend(it) }
        queue.close()
        coroutineScope {
            repeat(concurrency.coerceIn(1, 1024).coerceAtMost(ports.size.coerceAtLeast(1))) {
                launch {
                    for (port in queue) {
                        val r = TcpProbe.connect(address, port, timeoutMs, dispatcher)
                        val state = when (r.outcome) {
                            TcpOutcome.OPEN -> PortState.OPEN
                            TcpOutcome.REFUSED -> PortState.CLOSED
                            TcpOutcome.TIMEOUT, TcpOutcome.UNREACHABLE -> PortState.FILTERED
                        }
                        send(PortResult(port, state, r.elapsedMs))
                    }
                }
            }
        }
    }
}
