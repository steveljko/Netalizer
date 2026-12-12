package app.netalizer.tools.speedtest

import app.netalizer.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

enum class SpeedPhase { LATENCY, DOWNLOAD, UPLOAD }

sealed interface SpeedEvent {
    data class PhaseStarted(val phase: SpeedPhase) : SpeedEvent
    data class Server(val location: String) : SpeedEvent
    data class Latency(val samplesMs: List<Double>) : SpeedEvent
    /** Live throughput and phase progress 0..1. */
    data class Progress(val phase: SpeedPhase, val mbps: Double, val fraction: Float, val bytes: Long) : SpeedEvent
    data class PhaseResult(val phase: SpeedPhase, val mbps: Double, val bytes: Long) : SpeedEvent
}

/**
 * Speed test against Cloudflare's public endpoints (speed.cloudflare.com/__down and /__up).
 * Each transfer phase runs [STREAMS] parallel connections for a fixed time, with a byte cap so a
 * test can't burn unlimited mobile data. Cancelling the collector cancels every HTTP call.
 */
@Singleton
class SpeedTestEngine @Inject constructor(
    http: OkHttpClient,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) {
    private val client = http.newBuilder()
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    fun run(): Flow<SpeedEvent> = channelFlow {
        // ---- Latency: small requests; first one pays for DNS + TLS, so it's dropped. ----
        send(SpeedEvent.PhaseStarted(SpeedPhase.LATENCY))
        val samples = mutableListOf<Double>()
        repeat(LATENCY_SAMPLES + 1) { i ->
            val started = System.nanoTime()
            val (serverMs, colo) = client.newCall(get("${BASE}__down?bytes=0")).executeCancellable { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                r.body.bytes()
                SpeedMath.serverTimingMs(r.headers("Server-Timing").joinToString(",")) to SpeedMath.colo(r.header("cf-meta-colo"), r.header("CF-RAY"))
            }
            val rtt = (System.nanoTime() - started) / 1e6 - (serverMs ?: 0.0)
            if (i == 0) {
                colo?.let { send(SpeedEvent.Server(it)) }
            } else {
                samples += rtt.coerceAtLeast(0.0)
                send(SpeedEvent.Latency(samples.toList()))
            }
        }

        // ---- Download ----
        transfer(SpeedPhase.DOWNLOAD) { counter -> downloadWorker(counter) }
        // ---- Upload ----
        transfer(SpeedPhase.UPLOAD) { counter -> uploadWorker(counter) }
    }

    private suspend fun kotlinx.coroutines.channels.ProducerScope<SpeedEvent>.transfer(
        phase: SpeedPhase,
        worker: suspend (AtomicLong) -> Unit,
    ) = coroutineScope {
        send(SpeedEvent.PhaseStarted(phase))
        val counter = AtomicLong()
        val start = System.nanoTime()
        val samples = ArrayList<SpeedMath.Sample>()
        var lastError: IOException? = null
        // A failing stream must not abort the others; the phase only fails if nothing got through.
        val workers = List(STREAMS) { launch { try { worker(counter) } catch (e: IOException) { lastError = e } } }
        try {
            while (true) {
                delay(TICK_MS)
                val elapsed = System.nanoTime() - start
                val bytes = counter.get()
                samples += SpeedMath.Sample(elapsed, bytes)
                val fraction = maxOf(elapsed / PHASE_NANOS.toFloat(), bytes / MAX_BYTES_PER_PHASE.toFloat())
                send(SpeedEvent.Progress(phase, SpeedMath.windowMbps(samples, WINDOW_NANOS), fraction.coerceAtMost(1f), bytes))
                if (fraction >= 1f) break
                // Every worker failed (e.g. blocked by a firewall): surface it instead of reporting 0.
                if (workers.all { it.isCompleted } && bytes == 0L) throw lastError ?: IOException("No data transferred")
            }
        } finally {
            workers.forEach { it.cancelAndJoin() }
        }
        send(SpeedEvent.PhaseResult(phase, SpeedMath.steadyMbps(samples, RAMP_NANOS) ?: 0.0, counter.get()))
    }

    private suspend fun downloadWorker(counter: AtomicLong) {
        var size = 1_000_000L
        var failures = 0
        while (true) {
            try {
                client.newCall(get("${BASE}__down?bytes=$size")).executeCancellable { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val source = r.body.source()
                    val buf = ByteArray(BUFFER)
                    val stream = source.inputStream()
                    while (true) {
                        val n = stream.read(buf)
                        if (n < 0) break
                        counter.addAndGet(n.toLong())
                    }
                }
                size = (size * 2).coerceAtMost(MAX_REQUEST_BYTES)
                failures = 0
            } catch (e: IOException) {
                if (++failures >= MAX_FAILURES) throw e
                delay(250)
            }
        }
    }

    private suspend fun uploadWorker(counter: AtomicLong) {
        var size = 1_000_000L
        var failures = 0
        while (true) {
            try {
                val body = CountingBody(size, counter)
                val request = Request.Builder().url("${BASE}__up").post(body).build()
                client.newCall(request).executeCancellable { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    r.body.bytes()
                }
                size = (size * 2).coerceAtMost(MAX_UPLOAD_REQUEST_BYTES)
                failures = 0
            } catch (e: IOException) {
                if (++failures >= MAX_FAILURES) throw e
                delay(250)
            }
        }
    }

    /** Streams [size] random bytes, counting as they are handed to the socket. */
    private class CountingBody(private val size: Long, private val counter: AtomicLong) : RequestBody() {
        override fun contentType() = "application/octet-stream".toMediaType()
        override fun contentLength() = size
        override fun writeTo(sink: BufferedSink) {
            var left = size
            while (left > 0) {
                val n = minOf(left, PAYLOAD.size.toLong()).toInt()
                sink.write(PAYLOAD, 0, n)
                sink.flush()
                counter.addAndGet(n.toLong())
                left -= n
            }
        }
    }

    private fun get(url: String) = Request.Builder().url(url).header("Cache-Control", "no-store").build()

    /** Blocking execute on [io], cancelled (socket closed) as soon as the coroutine is. */
    private suspend fun <T> Call.executeCancellable(block: (Response) -> T): T = coroutineScope {
        val call = this@executeCancellable
        val watcher = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            runInterruptible(io) { call.execute().use(block) }
        } finally {
            watcher.cancel()
        }
    }

    companion object {
        const val BASE = "https://speed.cloudflare.com/"
        const val STREAMS = 4
        const val LATENCY_SAMPLES = 10
        const val PHASE_NANOS = 10_000_000_000L
        const val RAMP_NANOS = 2_000_000_000L
        const val WINDOW_NANOS = 1_500_000_000L
        const val TICK_MS = 200L
        /** Hard cap per phase: 10 s or 250 MB, whichever comes first. */
        const val MAX_BYTES_PER_PHASE = 250_000_000L
        const val MAX_REQUEST_BYTES = 50_000_000L
        const val MAX_UPLOAD_REQUEST_BYTES = 16_000_000L
        const val MAX_FAILURES = 3
        const val BUFFER = 64 * 1024
        private val PAYLOAD = Random(42).nextBytes(BUFFER)
    }
}
