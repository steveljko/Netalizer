package app.netalizer.core

import java.util.Locale

object Format {
    /** "12.3" for latencies; whole numbers above 100 ms. */
    fun ms(value: Double?): String = when {
        value == null -> "–"
        value >= 100 -> String.format(Locale.getDefault(), "%.0f", value)
        value >= 10 -> String.format(Locale.getDefault(), "%.1f", value)
        else -> String.format(Locale.getDefault(), "%.2f", value)
    }

    fun percent(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString()
        else String.format(Locale.getDefault(), "%.1f", value)

    fun mbps(value: Double?): String = when {
        value == null -> "–"
        value >= 100 -> String.format(Locale.getDefault(), "%.0f", value)
        else -> String.format(Locale.getDefault(), "%.1f", value)
    }

    /** 1234 ms → "1.2" (seconds, one decimal). */
    fun seconds(millis: Long): String = String.format(Locale.getDefault(), "%.1f", millis / 1000.0)

    fun kbps(kbps: Int): String = when {
        kbps >= 1_000_000 -> String.format(Locale.getDefault(), "%.1f Gbps", kbps / 1_000_000.0)
        kbps >= 1_000 -> String.format(Locale.getDefault(), "%.0f Mbps", kbps / 1_000.0)
        else -> "$kbps kbps"
    }

    /** Signal quality 0–100 % from RSSI: -100 dBm → 0, -50 dBm → 100. */
    fun rssiQuality(rssi: Int): Int = (2 * (rssi + 100)).coerceIn(0, 100)
}
