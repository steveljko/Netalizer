package app.netalizer.data.network

import app.netalizer.core.error.HttpStatusException
import app.netalizer.core.net.Ipv4
import app.netalizer.core.net.Ipv6
import app.netalizer.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import app.netalizer.core.net.await
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class ExternalIps(val ipv4: Result<String>, val ipv6: Result<String>)

/** Public addresses from ipify. Called only when the user asks for them. */
@Singleton
class ExternalIpRepository @Inject constructor(
    client: OkHttpClient,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) {
    private val client = client.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()

    suspend fun fetch(): ExternalIps = coroutineScope {
        // api.ipify.org answers over IPv4 only, api6 over IPv6 only, so each result is unambiguous.
        val v4 = async { runCatching { get("https://api.ipify.org").also { require(Ipv4.isValid(it)) } } }
        val v6 = async { runCatching { get("https://api6.ipify.org").also { require(Ipv6.isValid(it)) } } }
        ExternalIps(v4.await(), v6.await())
    }

    private suspend fun get(url: String): String = withContext(io) {
        client.newCall(Request.Builder().url(url).build()).await().use { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            response.body.string().trim()
        }
    }
}
