package app.netalizer.tools.whois

import app.netalizer.core.net.Ipv4
import app.netalizer.core.net.Ipv6
import app.netalizer.core.validation.HostValidation
import app.netalizer.core.validation.InputValidator

sealed interface WhoisQuery {
    data class Domain(val name: String) : WhoisQuery
    data class Ip(val address: String, val v6: Boolean) : WhoisQuery
    data class Asn(val number: Long) : WhoisQuery

    companion object {
        private val asnRe = Regex("""^(?:AS)?\s*(\d{1,10})$""", RegexOption.IGNORE_CASE)

        /** "AS13335"/"as 13335" → ASN; bare digits only when prefixed, so "1234" stays invalid. */
        fun parse(raw: String): WhoisQuery? {
            val s = raw.trim()
            if (s.uppercase().startsWith("AS")) {
                return asnRe.find(s)?.groupValues?.get(1)?.toLongOrNull()?.takeIf { it in 0..4_294_967_295 }?.let(::Asn)
            }
            return when (val v = InputValidator.validateHost(s)) {
                is HostValidation.Invalid -> null
                is HostValidation.Valid -> when {
                    Ipv4.isValid(v.host) -> Ip(v.host, false)
                    Ipv6.isValid(v.host) -> Ip(v.host, true)
                    v.host.contains('.') -> Domain(v.host)
                    else -> null
                }
            }
        }
    }
}

data class WhoisSummary(
    val name: String? = null,
    val handle: String? = null,
    val registrar: String? = null,
    val registrant: String? = null,
    val organization: String? = null,
    val created: String? = null,
    val updated: String? = null,
    val expires: String? = null,
    val status: List<String> = emptyList(),
    val nameservers: List<String> = emptyList(),
    val range: String? = null,
    val cidr: List<String> = emptyList(),
    val country: String? = null,
    val abuseEmail: String? = null,
) {
    fun mergedWith(other: WhoisSummary) = WhoisSummary(
        name = name ?: other.name,
        handle = handle ?: other.handle,
        registrar = registrar ?: other.registrar,
        registrant = registrant ?: other.registrant,
        organization = organization ?: other.organization,
        created = created ?: other.created,
        updated = updated ?: other.updated,
        expires = expires ?: other.expires,
        status = status.ifEmpty { other.status },
        nameservers = nameservers.ifEmpty { other.nameservers },
        range = range ?: other.range,
        cidr = cidr.ifEmpty { other.cidr },
        country = country ?: other.country,
        abuseEmail = abuseEmail ?: other.abuseEmail,
    )

    val isEmpty: Boolean get() = this == WhoisSummary()
}

enum class WhoisProtocol { RDAP, WHOIS }

data class WhoisResult(
    val query: WhoisQuery,
    val summary: WhoisSummary,
    val protocol: WhoisProtocol,
    /** RDAP URL or whois server that answered. */
    val source: String,
    val raw: String,
)
