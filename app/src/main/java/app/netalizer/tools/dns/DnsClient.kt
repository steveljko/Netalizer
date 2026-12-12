package app.netalizer.tools.dns

import app.netalizer.core.net.Ipv4
import app.netalizer.core.net.Ipv6
import app.netalizer.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import org.xbill.DNS.DClass
import org.xbill.DNS.Flags
import org.xbill.DNS.Message
import org.xbill.DNS.Name
import org.xbill.DNS.Rcode
import org.xbill.DNS.Record
import org.xbill.DNS.ReverseMap
import org.xbill.DNS.Section
import org.xbill.DNS.SimpleResolver
import org.xbill.DNS.Type
import java.net.InetAddress
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

enum class DnsRecordType(val code: Int) {
    A(Type.A), AAAA(Type.AAAA), CNAME(Type.CNAME), MX(Type.MX), NS(Type.NS), TXT(Type.TXT), SOA(Type.SOA),
    SRV(Type.SRV), PTR(Type.PTR), CAA(Type.CAA), HTTPS(Type.HTTPS), SVCB(Type.SVCB);
}

enum class ResolverChoice(val label: String, val address: String?) {
    SYSTEM("System", null),
    CLOUDFLARE("Cloudflare (1.1.1.1)", "1.1.1.1"),
    GOOGLE("Google (8.8.8.8)", "8.8.8.8"),
    QUAD9("Quad9 (9.9.9.9)", "9.9.9.9"),
    CUSTOM("Custom", null),
}

data class DnsRecord(
    val section: String,
    val name: String,
    val ttl: Long,
    val type: String,
    val data: String,
    /** A host/IP inside the data worth offering "send to tool" for (A/AAAA/CNAME/NS/MX/PTR/SRV). */
    val target: String?,
)

data class DnsResult(
    val query: String,
    val type: DnsRecordType,
    val server: String,
    val rcode: String,
    val flags: String,
    val queryTimeMs: Long,
    val records: List<DnsRecord>,
    val raw: String,
)

@Singleton
class DnsClient @Inject constructor(@param:IoDispatcher private val io: CoroutineDispatcher) {

    /** [server] is an IP literal. IP input with PTR (or any type) is reverse-mapped automatically. */
    suspend fun query(input: String, type: DnsRecordType, server: String): DnsResult = withContext(io) {
        val isIp = Ipv4.isValid(input) || Ipv6.isValid(input)
        val effectiveType = if (isIp && type != DnsRecordType.PTR) DnsRecordType.PTR else type
        val name = if (isIp) ReverseMap.fromAddress(InetAddress.getByName(input)) else Name.fromString(input.trimEnd('.') + ".")

        val resolver = SimpleResolver(InetAddress.getByName(server)).apply {
            timeout = Duration.ofSeconds(5)
        }
        val query = Message.newQuery(Record.newRecord(name, effectiveType.code, DClass.IN))
        val started = System.nanoTime()
        // sendAsync is cancellable: cancelling the coroutine cancels the CompletableFuture.
        val response = resolver.sendAsync(query).toCompletableFuture().await()
        val elapsed = (System.nanoTime() - started) / 1_000_000

        val records = buildList {
            for ((section, label) in listOf(Section.ANSWER to "ANSWER", Section.AUTHORITY to "AUTHORITY", Section.ADDITIONAL to "ADDITIONAL")) {
                response.getSection(section).forEach { r ->
                    if (r.type == Type.OPT) return@forEach
                    add(DnsRecord(label, r.name.toString(), r.ttl, Type.string(r.type), r.rdataToString(), targetOf(r)))
                }
            }
        }
        DnsResult(
            query = name.toString(),
            type = effectiveType,
            server = server,
            rcode = Rcode.string(response.header.rcode),
            flags = flagsOf(response),
            queryTimeMs = elapsed,
            records = records,
            raw = digStyle(response, server, elapsed),
        )
    }

    private fun flagsOf(m: Message): String =
        listOf(Flags.QR, Flags.AA, Flags.TC, Flags.RD, Flags.RA, Flags.AD, Flags.CD)
            .filter { m.header.getFlag(it.toInt()) }
            .joinToString(" ") { Flags.string(it.toInt()) }

    private fun targetOf(r: Record): String? = when (r) {
        is org.xbill.DNS.ARecord -> r.address.hostAddress
        is org.xbill.DNS.AAAARecord -> r.address.hostAddress
        is org.xbill.DNS.CNAMERecord -> r.target.toString(true)
        is org.xbill.DNS.NSRecord -> r.target.toString(true)
        is org.xbill.DNS.MXRecord -> r.target.toString(true)
        is org.xbill.DNS.PTRRecord -> r.target.toString(true)
        is org.xbill.DNS.SRVRecord -> r.target.toString(true)
        else -> null
    }?.takeIf { it.isNotEmpty() && it != "." } // "." = root, e.g. a null MX (RFC 7505)

    /** Output modelled on `dig`, so it's familiar when copied into a ticket or chat. */
    private fun digStyle(m: Message, server: String, ms: Long): String = buildString {
        appendLine(";; ->>HEADER<<- opcode: QUERY, status: ${Rcode.string(m.header.rcode)}, id: ${m.header.id}")
        appendLine(";; flags: ${flagsOf(m).lowercase()}; QUERY: ${m.getSection(Section.QUESTION).size}, ANSWER: ${m.getSection(Section.ANSWER).size}, AUTHORITY: ${m.getSection(Section.AUTHORITY).size}, ADDITIONAL: ${m.getSection(Section.ADDITIONAL).size}")
        appendLine()
        appendLine(";; QUESTION SECTION:")
        m.getSection(Section.QUESTION).forEach { appendLine(";${it.name}\t\t${DClass.string(it.dClass)}\t${Type.string(it.type)}") }
        for ((section, label) in listOf(Section.ANSWER to "ANSWER", Section.AUTHORITY to "AUTHORITY", Section.ADDITIONAL to "ADDITIONAL")) {
            val rs = m.getSection(section).filter { it.type != Type.OPT }
            if (rs.isEmpty()) continue
            appendLine()
            appendLine(";; $label SECTION:")
            rs.forEach { appendLine(it.toString()) }
        }
        appendLine()
        appendLine(";; Query time: $ms msec")
        appendLine(";; SERVER: $server#53")
    }
}
