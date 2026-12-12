package app.netalizer.tools.whois

/** Best-effort field extraction from classic port-43 whois text (formats vary by registry). */
object WhoisTextParser {

    private fun keys(vararg k: String) = k.map { it.lowercase() }.toSet()

    private val NAME = keys("domain name", "domain", "netname", "as-name", "asname", "network name")
    private val HANDLE = keys("nethandle", "aut-num", "orghandle", "registry domain id")
    private val REGISTRAR = keys("registrar", "sponsoring registrar", "registrar name")
    private val REGISTRANT = keys("registrant organization", "registrant", "registrant name")
    private val ORG = keys("orgname", "org-name", "organisation", "organization", "owner", "descr")
    private val CREATED = keys("creation date", "created", "registered on", "regdate", "registration time", "created on", "domain registration date")
    private val UPDATED = keys("updated date", "last-modified", "changed", "updated", "last updated", "updated on")
    private val EXPIRES = keys("registry expiry date", "registrar registration expiration date", "expiration date", "expiry date", "paid-till", "expires", "expires on", "domain expiration date")
    private val STATUS = keys("domain status", "status", "state")
    private val NS = keys("name server", "nserver", "nameserver", "name servers")
    private val RANGE = keys("netrange", "inetnum", "inet6num")
    private val CIDR = keys("cidr", "route", "route6")
    private val COUNTRY = keys("country", "registrant country")
    private val ABUSE = keys("orgabuseemail", "abuse-mailbox", "registrar abuse contact email")

    fun parse(text: String): WhoisSummary {
        val fields = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith('%') && !it.startsWith('#') && !it.startsWith(">>>") }
            .mapNotNull { line ->
                val i = line.indexOf(':')
                if (i <= 0) null else line.substring(0, i).trim().lowercase() to line.substring(i + 1).trim()
            }
            .filter { it.second.isNotEmpty() }
            .toList()

        fun first(k: Set<String>) = fields.firstOrNull { it.first in k }?.second
        fun all(k: Set<String>) = fields.filter { it.first in k }.map { it.second }.distinct()

        return WhoisSummary(
            name = first(NAME)?.lowercase()?.takeIf { it.isNotBlank() },
            handle = first(HANDLE),
            registrar = first(REGISTRAR),
            registrant = first(REGISTRANT),
            organization = first(ORG),
            created = first(CREATED)?.substringBefore('T'),
            updated = first(UPDATED)?.substringBefore('T'),
            expires = first(EXPIRES)?.substringBefore('T'),
            status = all(STATUS).map { it.substringBefore(' ') },
            nameservers = all(NS).map { it.substringBefore(' ').lowercase().trimEnd('.') }.distinct(),
            range = first(RANGE),
            cidr = all(CIDR).flatMap { it.split(',').map(String::trim) }.filter { it.isNotEmpty() },
            country = first(COUNTRY)?.uppercase(),
            abuseEmail = first(ABUSE),
        )
    }

    /** Where to ask next: IANA's "refer:", ARIN's "ReferralServer:", or a registrar whois server. */
    fun referral(text: String): String? {
        val patterns = listOf(
            Regex("""(?im)^\s*refer:\s*(\S+)"""),
            Regex("""(?im)^\s*ReferralServer:\s*(?:whois://|rwhois://)?([^\s:/]+)"""),
            Regex("""(?im)^\s*Registrar WHOIS Server:\s*(?:whois://)?([^\s/]+)"""),
            Regex("""(?im)^\s*whois:\s*(\S+)"""),
        )
        return patterns.firstNotNullOfOrNull { it.find(text)?.groupValues?.get(1)?.trim()?.lowercase() }
            ?.takeIf { it.contains('.') }
    }
}
