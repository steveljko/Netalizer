package app.netalizer.core.validation

import app.netalizer.core.net.Ipv4
import app.netalizer.core.net.Ipv6
import java.net.IDN

enum class HostType { IPV4, IPV6, HOSTNAME }

enum class HostError { EMPTY, INVALID_IP, INVALID_CHARACTERS, TOO_LONG, INVALID_LABEL }

sealed interface HostValidation {
    data class Valid(val host: String, val type: HostType) : HostValidation
    data class Invalid(val error: HostError) : HostValidation
}

enum class PortError { EMPTY, NOT_A_NUMBER, OUT_OF_RANGE, BAD_RANGE, TOO_MANY }

sealed interface PortsValidation {
    data class Valid(val ports: List<Int>) : PortsValidation
    data class Invalid(val error: PortError, val token: String? = null) : PortsValidation
}

object InputValidator {

    /**
     * Validates a host the user typed or pasted. Forgiving about wrapping: URLs, "user@",
     * ":port" suffixes and IPv6 brackets are stripped, so pasting "https://[::1]:8443/x" works.
     */
    fun validateHost(raw: String): HostValidation {
        val host = normalizeHost(raw)
        if (host.isEmpty()) return HostValidation.Invalid(HostError.EMPTY)

        if (host.contains(':')) {
            return if (Ipv6.isValid(host)) HostValidation.Valid(host.lowercase(), HostType.IPV6)
            else HostValidation.Invalid(HostError.INVALID_IP)
        }
        if (host.all { it.isDigit() || it == '.' }) {
            return if (Ipv4.isValid(host)) HostValidation.Valid(host, HostType.IPV4)
            else HostValidation.Invalid(HostError.INVALID_IP)
        }

        val labels = host.trimEnd('.').split('.')
        val asciiLabels = ArrayList<String>(labels.size)
        for (label in labels) {
            if (label.isEmpty()) return HostValidation.Invalid(HostError.INVALID_LABEL)
            // Only internationalized labels go through IDNA; it rejects structure errors less clearly.
            val ascii = if (label.all { it.code < 128 }) label else try {
                IDN.toASCII(label, IDN.ALLOW_UNASSIGNED)
            } catch (_: IllegalArgumentException) {
                return HostValidation.Invalid(HostError.INVALID_CHARACTERS)
            }
            if (!ascii.all { it.code < 128 && (it.isLetterOrDigit() || it == '-' || it == '_') }) {
                return HostValidation.Invalid(HostError.INVALID_CHARACTERS)
            }
            if (ascii.length > 63 || ascii.startsWith('-') || ascii.endsWith('-')) {
                return HostValidation.Invalid(HostError.INVALID_LABEL)
            }
            asciiLabels += ascii
        }
        val ascii = asciiLabels.joinToString(".")
        if (ascii.length > 253) return HostValidation.Invalid(HostError.TOO_LONG)
        return HostValidation.Valid(ascii.lowercase(), HostType.HOSTNAME)
    }

    internal fun normalizeHost(raw: String): String {
        var s = raw.trim()
        s.indexOf("://").takeIf { it >= 0 }?.let { s = s.substring(it + 3) }
        s = s.substringBefore('/').substringBefore('?').substringBefore('#')
        s.lastIndexOf('@').takeIf { it >= 0 }?.let { s = s.substring(it + 1) }
        if (s.startsWith('[')) {
            val end = s.indexOf(']')
            return if (end > 0) s.substring(1, end) else s
        }
        // "host:port" (exactly one colon) - IPv6 literals have at least two.
        if (s.count { it == ':' } == 1) s = s.substringBefore(':')
        return s
    }

    fun validatePort(raw: String): Int? = raw.trim().toIntOrNull()?.takeIf { it in 1..65535 }

    /** Parses "22, 80, 8000-8100" into a sorted, de-duplicated list. */
    fun parsePorts(raw: String, maxPorts: Int = 65535): PortsValidation {
        val tokens = raw.split(',', ' ', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return PortsValidation.Invalid(PortError.EMPTY)
        val result = sortedSetOf<Int>()
        for (token in tokens) {
            val dash = token.indexOf('-')
            if (dash >= 0) {
                val a = token.substring(0, dash).trim()
                val b = token.substring(dash + 1).trim()
                val start = a.toIntOrNull() ?: return PortsValidation.Invalid(PortError.NOT_A_NUMBER, token)
                val end = b.toIntOrNull() ?: return PortsValidation.Invalid(PortError.NOT_A_NUMBER, token)
                if (start !in 1..65535 || end !in 1..65535) return PortsValidation.Invalid(PortError.OUT_OF_RANGE, token)
                if (start > end) return PortsValidation.Invalid(PortError.BAD_RANGE, token)
                for (p in start..end) result += p
            } else {
                val p = token.toIntOrNull() ?: return PortsValidation.Invalid(PortError.NOT_A_NUMBER, token)
                if (p !in 1..65535) return PortsValidation.Invalid(PortError.OUT_OF_RANGE, token)
                result += p
            }
            if (result.size > maxPorts) return PortsValidation.Invalid(PortError.TOO_MANY)
        }
        return PortsValidation.Valid(result.toList())
    }
}
