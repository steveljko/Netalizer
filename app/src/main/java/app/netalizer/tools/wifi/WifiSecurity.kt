package app.netalizer.tools.wifi

enum class Security(val label: String, val rank: Int) {
    OPEN("Open", 0),
    OWE("Enhanced Open (OWE)", 1),
    WEP("WEP", 2),
    WPA("WPA", 3),
    WPA2("WPA2", 4),
    WPA3("WPA3", 5),
}

data class SecurityInfo(
    /** Every protocol advertised, weakest first (a WPA2/WPA3 transition network lists both). */
    val protocols: List<Security>,
    val enterprise: Boolean,
    val wps: Boolean,
) {
    val strongest: Security get() = protocols.maxByOrNull { it.rank } ?: Security.OPEN
    val label: String
        get() = buildString {
            append(protocols.joinToString("/") { it.label }.ifEmpty { Security.OPEN.label })
            if (enterprise) append(" Enterprise")
        }
}

/**
 * Parses ScanResult.capabilities, e.g. "[WPA2-PSK-CCMP][RSN-SAE+PSK-CCMP][ESS][WPS]".
 * RSN = WPA2 unless the key management is SAE/OWE/SUITE-B (WPA3).
 */
object WifiSecurityParser {
    fun parse(capabilities: String?): SecurityInfo {
        val caps = capabilities.orEmpty().uppercase()
        val blocks = Regex("""\[([^\]]*)]""").findAll(caps).map { it.groupValues[1] }.toList()
        val found = sortedSetOf<Security>(compareBy { it.rank })
        var enterprise = false
        for (b in blocks) {
            when {
                b.startsWith("WEP") -> found += Security.WEP
                b.startsWith("OWE") && !b.startsWith("OWE_TRANSITION") -> found += Security.OWE
                b.startsWith("WPA2") -> found += Security.WPA2
                b.startsWith("WPA3") -> found += Security.WPA3
                b.startsWith("WPA") -> found += Security.WPA
                b.startsWith("RSN") -> {
                    // Key management is the part before the cipher: RSN-<AKM[+AKM]>-<cipher>
                    val tokens = b.removePrefix("RSN-").split('+', '-', '/').toSet()
                    if ("SAE" in tokens || "SAE_EXT_KEY" in tokens || tokens.any { "SUITE_B" in it }) found += Security.WPA3
                    if ("OWE" in tokens) found += Security.OWE
                    if ("PSK" in tokens || "EAP" in tokens) found += Security.WPA2
                }
            }
            if ("EAP" in b || "802.1X" in b) enterprise = true
        }
        return SecurityInfo(found.toList(), enterprise, wps = blocks.any { it == "WPS" })
    }
}

/** Android's own scan quota: 4 startScan() calls per 2 minutes for a foreground app (API 28+). */
class ScanThrottle(private val maxScans: Int = 4, private val windowMs: Long = 120_000) {
    private val history = ArrayDeque<Long>()

    @Synchronized fun record(now: Long) {
        prune(now); history.addLast(now)
    }

    @Synchronized fun remaining(now: Long): Int {
        prune(now); return (maxScans - history.size).coerceAtLeast(0)
    }

    /** Milliseconds until another scan is allowed (0 = now). */
    @Synchronized fun waitMs(now: Long): Long {
        prune(now)
        return if (history.size < maxScans) 0 else (history.first() + windowMs - now).coerceAtLeast(0)
    }

    private fun prune(now: Long) {
        while (history.isNotEmpty() && now - history.first() >= windowMs) history.removeFirst()
    }
}
