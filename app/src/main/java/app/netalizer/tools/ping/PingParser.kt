package app.netalizer.tools.ping

/** One parsed line of ping output. Unknown lines are ignored by the runner. */
sealed interface PingLine {
    /** "PING host (1.2.3.4) 56(84) bytes of data." */
    data class Header(val host: String, val address: String?) : PingLine
    /** "64 bytes from 1.2.3.4: icmp_seq=1 ttl=117 time=12.3 ms" */
    data class Reply(val seq: Int?, val bytes: Int?, val from: String, val ttl: Int?, val timeMs: Double?) : PingLine
    /** "From 10.0.0.1 icmp_seq=3 Destination Host Unreachable" */
    data class Unreachable(val seq: Int?, val from: String?, val reason: String) : PingLine
    /** "From 10.0.0.1 icmp_seq=1 Time to live exceeded" or "92 bytes from 10.0.0.1: Time to live exceeded" */
    data class TtlExceeded(val seq: Int?, val from: String) : PingLine
    /** "no answer yet for icmp_seq=4" (iputils -O) or "Request timeout for icmp_seq 4" (BSD). */
    data class Timeout(val seq: Int?) : PingLine
    /** "4 packets transmitted, 3 received, 25% packet loss, time 3004ms" */
    data class Summary(val transmitted: Int, val received: Int, val lossPercent: Double?) : PingLine
    /** "rtt min/avg/max/mdev = 11.1/12.0/13.2/0.8 ms" */
    data class RttSummary(val min: Double, val avg: Double, val max: Double, val mdev: Double?) : PingLine
    /** "ping: unknown host" / "connect: Network is unreachable" / permission errors. */
    data class Error(val message: String, val kind: ErrorKind) : PingLine

    enum class ErrorKind { UNKNOWN_HOST, NETWORK_UNREACHABLE, PERMISSION, USAGE, OTHER }
}

object PingParser {

    private val header = Regex("""^PING6?\s*\(?\s*([^\s()]+)\)?\s*(?:\(([^)]+)\))?""")
    private val seqRe = Regex("""icmp_[sr]eq[=\s](\d+)""")
    private val ttlRe = Regex("""(?:ttl|hlim)=(\d+)""")
    private val timeRe = Regex("""time[=<]\s*([\d.]+)\s*(ms|s|us)?""")
    private val bytesFromRe = Regex("""^(\d+)\s+bytes from\s+(.+?):\s""")
    private val fromRe = Regex("""^From\s+(\S+)(?:\s+\(([^)]+)\))?""")
    private val summaryRe = Regex("""(\d+)\s+packets transmitted,\s+(\d+)\s+(?:packets\s+)?received(?:,.*?([\d.]+)%\s+packet loss)?""")
    private val rttRe = Regex("""(?:rtt|round-trip)\s+min/avg/max(?:/(?:mdev|stddev))?\s*=\s*([\d.]+)/([\d.]+)/([\d.]+)(?:/([\d.]+))?""")
    private val timeoutRe = Regex("""(?:no answer yet for icmp_seq=(\d+))|(?:Request timeout for icmp_seq\s+(\d+))""")

    fun parse(rawLine: String): PingLine? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null

        timeoutRe.find(line)?.let { m ->
            return PingLine.Timeout((m.groupValues[1].ifEmpty { m.groupValues[2] }).toIntOrNull())
        }
        rttRe.find(line)?.let { m ->
            return PingLine.RttSummary(
                m.groupValues[1].toDouble(), m.groupValues[2].toDouble(), m.groupValues[3].toDouble(),
                m.groupValues[4].toDoubleOrNull(),
            )
        }
        summaryRe.find(line)?.let { m ->
            return PingLine.Summary(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toDoubleOrNull())
        }

        val seq = seqRe.find(line)?.groupValues?.get(1)?.toIntOrNull()
        val lower = line.lowercase()

        bytesFromRe.find(line)?.let { m ->
            val from = cleanAddress(m.groupValues[2])
            if ("time to live exceeded" in lower || "hop limit" in lower) return PingLine.TtlExceeded(seq, from)
            if ("unreachable" in lower) return PingLine.Unreachable(seq, from, line.substringAfterLast(':').trim())
            return PingLine.Reply(
                seq = seq,
                bytes = m.groupValues[1].toIntOrNull(),
                from = from,
                ttl = ttlRe.find(line)?.groupValues?.get(1)?.toIntOrNull(),
                timeMs = timeRe.find(line)?.let { t -> toMs(t.groupValues[1].toDouble(), t.groupValues[2]) },
            )
        }
        fromRe.find(line)?.let { m ->
            val from = cleanAddress(m.groupValues[2].ifEmpty { m.groupValues[1] })
            return when {
                "time to live exceeded" in lower || "hop limit" in lower -> PingLine.TtlExceeded(seq, from)
                else -> PingLine.Unreachable(seq, from, line.substringAfter(if (seq != null) "icmp_seq=$seq" else from).trim())
            }
        }
        header.find(line)?.takeIf { line.startsWith("PING") }?.let { m ->
            return PingLine.Header(m.groupValues[1], m.groupValues[2].ifEmpty { null })
        }

        return when {
            "unknown host" in lower || "name or service not known" in lower || "cannot resolve" in lower ->
                PingLine.Error(line, PingLine.ErrorKind.UNKNOWN_HOST)
            "network is unreachable" in lower -> PingLine.Error(line, PingLine.ErrorKind.NETWORK_UNREACHABLE)
            "permission denied" in lower || "operation not permitted" in lower ->
                PingLine.Error(line, PingLine.ErrorKind.PERMISSION)
            lower.startsWith("usage") || "invalid option" in lower || "illegal option" in lower ||
                "invalid argument" in lower -> PingLine.Error(line, PingLine.ErrorKind.USAGE)
            lower.startsWith("ping:") || lower.startsWith("ping6:") || lower.startsWith("connect:") ->
                PingLine.Error(line, PingLine.ErrorKind.OTHER)
            else -> null
        }
    }

    private fun cleanAddress(s: String): String {
        // "host (1.2.3.4)" -> "1.2.3.4"; strip trailing ':' and IPv6 zone.
        val inParens = Regex("""\(([^)]+)\)""").find(s)?.groupValues?.get(1)
        return (inParens ?: s).trim().trimEnd(':').substringBefore('%')
    }

    private fun toMs(value: Double, unit: String): Double = when (unit) {
        "s" -> value * 1000
        "us" -> value / 1000
        else -> value
    }
}
