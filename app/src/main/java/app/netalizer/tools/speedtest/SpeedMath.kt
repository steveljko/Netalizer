package app.netalizer.tools.speedtest

import kotlin.math.abs
import kotlin.math.ln

/** Pure helpers, unit-tested. */
object SpeedMath {
    fun mbps(bytes: Long, nanos: Long): Double = if (nanos <= 0) 0.0 else bytes * 8.0 / (nanos / 1e9) / 1e6

    fun median(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    /** Mean absolute difference between consecutive samples (same definition as ping). */
    fun jitter(values: List<Double>): Double? =
        if (values.size < 2) null else values.zipWithNext { a, b -> abs(b - a) }.average()

    /** Sample = (elapsed nanos, cumulative bytes). */
    data class Sample(val nanos: Long, val bytes: Long)

    /**
     * Throughput after the TCP ramp-up: ignores everything before [skipNanos] (slow start,
     * TLS handshakes) and measures from there to the last sample.
     */
    fun steadyMbps(samples: List<Sample>, skipNanos: Long): Double? {
        if (samples.size < 2) return null
        val last = samples.last()
        val start = samples.lastOrNull { it.nanos <= skipNanos }?.takeIf { last.nanos - it.nanos > skipNanos / 2 } ?: samples.first()
        return mbps(last.bytes - start.bytes, last.nanos - start.nanos)
    }

    /** Live speed over the trailing [windowNanos]. */
    fun windowMbps(samples: List<Sample>, windowNanos: Long): Double {
        if (samples.size < 2) return 0.0
        val last = samples.last()
        val from = samples.lastOrNull { last.nanos - it.nanos >= windowNanos } ?: samples.first()
        return mbps(last.bytes - from.bytes, last.nanos - from.nanos)
    }

    /**
     * Time the server spent on the request, subtracted from the measured RTT. Cloudflare has used
     * "cfRequestDuration;dur=12.3" and, more recently, "cfSpeedEdge;dur=4, cfSpeedWorker;dur=21".
     * Stages may overlap, so the largest one is taken (a conservative correction).
     */
    fun serverTimingMs(header: String?): Double? = header?.let { h ->
        Regex("""(cfRequestDuration|cfSpeedEdge|cfSpeedWorker);dur=([\d.]+)""").findAll(h)
            .mapNotNull { it.groupValues[2].toDoubleOrNull() }.maxOrNull()
    }

    /** Data-centre code: "cf-meta-colo", else the suffix of "CF-RAY: a644d5cc8e088e88-BEG". */
    fun colo(metaColo: String?, cfRay: String?): String? =
        metaColo?.takeIf { it.isNotBlank() } ?: cfRay?.substringAfterLast('-', "")?.takeIf { it.length in 3..4 && it.all(Char::isLetter) }

    /** Gauge position 0..1 on a log scale from 0 to [max] Mbps (most links sit in 10–500). */
    fun gaugeFraction(mbps: Double, max: Double = 1000.0): Float {
        if (mbps <= 0) return 0f
        return (ln(1 + mbps) / ln(1 + max)).toFloat().coerceIn(0f, 1f)
    }
}
