package app.netalizer.tools.ping

import kotlin.math.abs

data class PingStats(
    val sent: Int,
    val received: Int,
    val minMs: Double?,
    val avgMs: Double?,
    val maxMs: Double?,
    /** Mean absolute difference between consecutive RTTs (RFC 3550-style, unsmoothed). */
    val jitterMs: Double?,
) {
    val lost: Int get() = (sent - received).coerceAtLeast(0)
    val lossPercent: Double get() = if (sent == 0) 0.0 else lost * 100.0 / sent

    companion object {
        val Empty = PingStats(0, 0, null, null, null, null)

        /** [rtts] in send order; [sent] includes probes that never got a reply. */
        fun of(sent: Int, rtts: List<Double>): PingStats {
            if (rtts.isEmpty()) return PingStats(sent, 0, null, null, null, null)
            val jitter = if (rtts.size < 2) null else rtts.zipWithNext { a, b -> abs(b - a) }.average()
            return PingStats(sent, rtts.size, rtts.min(), rtts.average(), rtts.max(), jitter)
        }
    }
}
