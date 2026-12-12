package app.netalizer.tools.whois

import android.content.Context
import app.netalizer.core.error.HttpStatusException
import app.netalizer.core.net.await
import app.netalizer.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import javax.inject.Inject
import javax.inject.Singleton

class NotFoundException : IOException("not found")

@Singleton
class WhoisClient @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val http: OkHttpClient,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) {
    private val bootstrapMutex = Mutex()

    suspend fun lookup(query: WhoisQuery): WhoisResult {
        val rdapBase = runCatching { rdapBaseFor(query) }.getOrNull()
        if (rdapBase != null) {
            try {
                return rdap(query, rdapBase)
            } catch (e: NotFoundException) {
                throw e
            } catch (_: IOException) {
                // RDAP server down or misbehaving: fall through to port 43.
            } catch (_: IllegalArgumentException) {
                // Unparseable JSON: likewise.
            }
        }
        return whois(query)
    }

    // ---- RDAP ----

    private suspend fun rdap(query: WhoisQuery, base: String): WhoisResult {
        when (query) {
            is WhoisQuery.Domain -> {
                // Registries only know registered names: strip subdomains until one is found.
                var labels = query.name.split('.')
                while (true) {
                    val name = labels.joinToString(".")
                    val url = "${base}domain/$name"
                    val raw = try {
                        get(url)
                    } catch (e: NotFoundException) {
                        if (labels.size > 2) { labels = labels.drop(1); continue } else throw e
                    }
                    var summary = RdapParser.parse(raw)
                    var combinedRaw = RdapParser.prettyPrint(raw)
                    // Thin registries (.com/.net) link to the registrar's RDAP record for contacts.
                    RdapParser.relatedLinks(raw).firstOrNull()?.let { related ->
                        runCatching { get(related) }.getOrNull()?.let { r2 ->
                            summary = summary.mergedWith(runCatching { RdapParser.parse(r2) }.getOrDefault(WhoisSummary()))
                            combinedRaw += "\n\n// Registrar record: $related\n" + RdapParser.prettyPrint(r2)
                        }
                    }
                    return WhoisResult(query, summary, WhoisProtocol.RDAP, url, combinedRaw)
                }
            }
            is WhoisQuery.Ip -> {
                val url = "${base}ip/${query.address}"
                val raw = get(url)
                return WhoisResult(query, RdapParser.parse(raw), WhoisProtocol.RDAP, url, RdapParser.prettyPrint(raw))
            }
            is WhoisQuery.Asn -> {
                val url = "${base}autnum/${query.number}"
                val raw = get(url)
                return WhoisResult(query, RdapParser.parse(raw), WhoisProtocol.RDAP, url, RdapParser.prettyPrint(raw))
            }
        }
    }

    private suspend fun get(url: String): String = withContext(io) {
        val request = Request.Builder().url(url).header("Accept", "application/rdap+json, application/json").build()
        http.newCall(request).await().use { r ->
            if (r.code == 404) throw NotFoundException()
            if (!r.isSuccessful) throw HttpStatusException(r.code)
            r.body.string()
        }
    }

    private suspend fun rdapBaseFor(query: WhoisQuery): String? {
        val file = when (query) {
            is WhoisQuery.Domain -> "dns.json"
            is WhoisQuery.Ip -> if (query.v6) "ipv6.json" else "ipv4.json"
            is WhoisQuery.Asn -> "asn.json"
        }
        val services = RdapBootstrap.parse(bootstrap(file))
        return when (query) {
            is WhoisQuery.Domain -> RdapBootstrap.forDomain(services, query.name)
            is WhoisQuery.Ip -> RdapBootstrap.forIp(services, query.address)
            is WhoisQuery.Asn -> RdapBootstrap.forAsn(services, query.number)
        }
    }

    /** IANA bootstrap file, cached for a week; a stale copy is used if the refresh fails. */
    private suspend fun bootstrap(name: String): String = bootstrapMutex.withLock {
        withContext(io) {
            val dir = File(context.cacheDir, "rdap").apply { mkdirs() }
            val cached = File(dir, name)
            val fresh = cached.exists() && System.currentTimeMillis() - cached.lastModified() < BOOTSTRAP_TTL_MS
            if (fresh) return@withContext cached.readText()
            try {
                get("https://data.iana.org/rdap/$name").also { cached.writeText(it) }
            } catch (e: IOException) {
                if (cached.exists()) cached.readText() else throw e
            }
        }
    }

    // ---- Classic whois (TCP 43) ----

    private suspend fun whois(query: WhoisQuery): WhoisResult {
        val text = when (query) {
            is WhoisQuery.Domain -> query.name
            is WhoisQuery.Ip -> query.address
            is WhoisQuery.Asn -> "AS${query.number}"
        }
        var server = "whois.iana.org"
        var response = whoisQuery(server, text)
        val visited = mutableSetOf(server)
        // Follow referrals: IANA → registry → registrar (max three hops).
        repeat(3) {
            val next = WhoisTextParser.referral(response) ?: return@repeat
            if (!visited.add(next)) return@repeat
            val nextResponse = runCatching { whoisQuery(next, if (next == "whois.arin.net") "n + $text" else text) }.getOrNull() ?: return@repeat
            server = next
            response = nextResponse
        }
        val summary = WhoisTextParser.parse(response)
        if (summary.isEmpty && response.contains("no match", ignoreCase = true)) throw NotFoundException()
        return WhoisResult(query, summary, WhoisProtocol.WHOIS, server, response.trim())
    }

    private suspend fun whoisQuery(server: String, text: String): String = coroutineScope {
        val socket = Socket()
        val watcher = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { runCatching { socket.close() } }
        }
        try {
            runInterruptible(io) {
                socket.soTimeout = 10_000
                socket.connect(InetSocketAddress(server, 43), 8_000)
                socket.getOutputStream().apply { write("$text\r\n".toByteArray(Charsets.UTF_8)); flush() }
                // Manual loop: InputStream.readNBytes needs API 33.
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                val input = socket.getInputStream()
                while (out.size() < MAX_WHOIS_BYTES) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                out.toString("UTF-8")
            }
        } finally {
            watcher.cancel()
            runCatching { socket.close() }
        }
    }

    private companion object {
        const val BOOTSTRAP_TTL_MS = 7L * 24 * 60 * 60 * 1000
        const val MAX_WHOIS_BYTES = 256 * 1024
    }
}
