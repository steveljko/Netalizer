package app.netalizer.tools.whois

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigInteger
import java.net.InetAddress

/** RDAP (RFC 9083) response → [WhoisSummary]. Tolerant: every field is optional. */
object RdapParser {
    val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val pretty = Json { prettyPrint = true }

    fun prettyPrint(raw: String): String = runCatching {
        pretty.encodeToString(JsonElement.serializer(), json.parseToJsonElement(raw))
    }.getOrDefault(raw)

    fun parse(raw: String): WhoisSummary {
        val root = json.parseToJsonElement(raw).jsonObject
        val entities = root.arr("entities").mapNotNull { it as? JsonObject }
        val events = root.arr("events").mapNotNull { it as? JsonObject }
            .associate { (it.str("eventAction") ?: "") to it.str("eventDate") }

        val cidrs = root.arr("cidr0_cidrs").mapNotNull { it as? JsonObject }.mapNotNull { c ->
            val prefix = c.str("v4prefix") ?: c.str("v6prefix") ?: return@mapNotNull null
            "$prefix/${c["length"]?.jsonPrimitive?.contentOrNull ?: "?"}"
        }
        val range = when {
            root.str("startAddress") != null -> "${root.str("startAddress")} – ${root.str("endAddress")}"
            root.str("startAutnum") != null -> {
                val a = root.str("startAutnum"); val b = root.str("endAutnum")
                if (a == b || b == null) "AS$a" else "AS$a – AS$b"
            }
            else -> null
        }

        return WhoisSummary(
            name = root.str("ldhName")?.lowercase() ?: root.str("name"),
            handle = root.str("handle"),
            registrar = findEntity(entities, "registrar")?.let(::fn),
            registrant = findEntity(entities, "registrant")?.let { org(it) ?: fn(it) },
            organization = (findEntity(entities, "registrant") ?: findEntity(entities, "administrative"))?.let { org(it) ?: fn(it) },
            created = events["registration"]?.let(::shortDate),
            updated = events["last changed"]?.let(::shortDate),
            expires = events["expiration"]?.let(::shortDate),
            status = root.arr("status").mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            nameservers = root.arr("nameservers").mapNotNull { (it as? JsonObject)?.str("ldhName")?.lowercase() },
            range = range,
            cidr = cidrs,
            country = root.str("country"),
            abuseEmail = findEntity(entities, "abuse")?.let { vcard(it, "email") },
        )
    }

    /** Links to a more detailed RDAP record, e.g. the registrar's server for thin registries (.com). */
    fun relatedLinks(raw: String): List<String> = runCatching {
        json.parseToJsonElement(raw).jsonObject.arr("links").mapNotNull { it as? JsonObject }
            .filter { it.str("rel") == "related" && (it.str("type") ?: "application/rdap+json").contains("rdap") }
            .mapNotNull { it.str("href") }
    }.getOrDefault(emptyList())

    /** Depth-first search including nested entities (abuse contacts live inside the registrar/org). */
    private fun findEntity(entities: List<JsonObject>, role: String): JsonObject? {
        entities.firstOrNull { e -> e.arr("roles").any { (it as? JsonPrimitive)?.contentOrNull == role } }?.let { return it }
        for (e in entities) {
            findEntity(e.arr("entities").mapNotNull { it as? JsonObject }, role)?.let { return it }
        }
        return null
    }

    private fun fn(e: JsonObject) = vcard(e, "fn")?.takeIf { it.isNotBlank() }
    private fun org(e: JsonObject) = vcard(e, "org")?.takeIf { it.isNotBlank() }

    /** jCard (RFC 7095): ["vcard", [[name, params, type, value], ...]] */
    private fun vcard(e: JsonObject, property: String): String? {
        val card = e["vcardArray"] as? JsonArray ?: return null
        val props = card.getOrNull(1) as? JsonArray ?: return null
        return props.mapNotNull { it as? JsonArray }.firstOrNull { (it.getOrNull(0) as? JsonPrimitive)?.contentOrNull == property }
            ?.getOrNull(3)?.let { v ->
                when (v) {
                    is JsonPrimitive -> v.contentOrNull
                    is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.filter { it.isNotBlank() }.joinToString(" ")
                    else -> null
                }
            }
    }

    private fun shortDate(s: String?): String? = s?.substringBefore('T')

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.arr(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()
}

/**
 * IANA RDAP bootstrap registry (RFC 9224): {"services": [[[entries...], [urls...]], ...]}.
 */
object RdapBootstrap {
    data class Service(val entries: List<String>, val urls: List<String>) {
        /** Prefer HTTPS. */
        val baseUrl: String? get() = (urls.firstOrNull { it.startsWith("https") } ?: urls.firstOrNull())?.let { if (it.endsWith("/")) it else "$it/" }
    }

    fun parse(raw: String): List<Service> = RdapParser.json.parseToJsonElement(raw).jsonObject["services"]!!.jsonArray.map { svc ->
        val pair = svc.jsonArray
        Service(pair[0].jsonArray.map { it.jsonPrimitive.content.lowercase() }, pair[1].jsonArray.map { it.jsonPrimitive.content })
    }

    /** Longest matching suffix among labels: "a.b.co.uk" tries "co.uk", then "uk". */
    fun forDomain(services: List<Service>, domain: String): String? {
        val labels = domain.lowercase().trimEnd('.').split('.')
        for (i in labels.indices) {
            val suffix = labels.drop(i).joinToString(".")
            services.firstOrNull { suffix in it.entries }?.baseUrl?.let { return it }
        }
        return null
    }

    fun forIp(services: List<Service>, ip: String): String? {
        val addr = InetAddress.getByName(ip)
        val value = BigInteger(1, addr.address)
        val bits = addr.address.size * 8
        return services.flatMap { s -> s.entries.map { it to s } }
            .mapNotNull { (cidr, s) ->
                val (net, lenStr) = cidr.split('/').let { if (it.size == 2) it[0] to it[1] else return@mapNotNull null }
                val netAddr = runCatching { InetAddress.getByName(net) }.getOrNull() ?: return@mapNotNull null
                if (netAddr.address.size * 8 != bits) return@mapNotNull null
                val len = lenStr.toIntOrNull() ?: return@mapNotNull null
                val shift = bits - len
                if (BigInteger(1, netAddr.address).shiftRight(shift) == value.shiftRight(shift)) len to s else null
            }
            .maxByOrNull { it.first }?.second?.baseUrl
    }

    fun forAsn(services: List<Service>, asn: Long): String? = services.firstOrNull { s ->
        s.entries.any { e ->
            val parts = e.split('-')
            val lo = parts[0].toLongOrNull() ?: return@any false
            val hi = parts.getOrNull(1)?.toLongOrNull() ?: lo
            asn in lo..hi
        }
    }?.baseUrl
}
