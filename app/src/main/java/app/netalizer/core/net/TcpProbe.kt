package app.netalizer.core.net

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException

enum class TcpOutcome {
    /** Handshake completed: port open. */
    OPEN,
    /** RST received: host is up, port closed. */
    REFUSED,
    /** No answer within the timeout: probably dropped by a firewall. */
    TIMEOUT,
    /** ICMP unreachable / no route. */
    UNREACHABLE,
}

data class TcpResult(val outcome: TcpOutcome, val elapsedMs: Double)

object TcpProbe {

    /**
     * Timed TCP connect that stops promptly on cancellation: a watcher coroutine closes the
     * socket as soon as the caller is cancelled, which aborts the blocking connect().
     */
    suspend fun connect(
        address: InetAddress,
        port: Int,
        timeoutMs: Int,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): TcpResult = coroutineScope {
        val socket = Socket()
        val watcher = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                runCatching { socket.close() }
            }
        }
        val start = System.nanoTime()
        try {
            val outcome = runInterruptible(dispatcher) {
                try {
                    socket.connect(InetSocketAddress(address, port), timeoutMs)
                    TcpOutcome.OPEN
                } catch (_: SocketTimeoutException) {
                    TcpOutcome.TIMEOUT
                } catch (e: ConnectException) {
                    // Android reports ECONNREFUSED / EHOSTUNREACH / ENETUNREACH via message text.
                    val msg = e.message.orEmpty()
                    when {
                        "ECONNREFUSED" in msg || "refused" in msg -> TcpOutcome.REFUSED
                        "ETIMEDOUT" in msg -> TcpOutcome.TIMEOUT
                        else -> TcpOutcome.UNREACHABLE
                    }
                } catch (_: NoRouteToHostException) {
                    TcpOutcome.UNREACHABLE
                }
            }
            TcpResult(outcome, (System.nanoTime() - start) / 1_000_000.0)
        } finally {
            watcher.cancel()
            runCatching { socket.close() }
        }
    }
}
