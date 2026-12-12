package app.netalizer.tools.lan

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

data class MdnsService(
    val ip: String,
    val instanceName: String,
    val type: String,
    /** Model/description from TXT records (md, model, ty, am), when advertised. */
    val model: String?,
    val friendlyName: String?,
)

/** Bonjour / DNS-SD discovery through NsdManager. */
@Singleton
class MdnsDiscovery @Inject constructor(@param:ApplicationContext private val context: Context) {

    private val nsd: NsdManager? = context.getSystemService(NsdManager::class.java)

    fun discover(types: List<String> = SERVICE_TYPES): Flow<MdnsService> = callbackFlow {
        val manager = nsd ?: run { close(); return@callbackFlow }
        val found = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val executor = Executors.newSingleThreadExecutor()

        val listeners = types.map { type ->
            object : NsdManager.DiscoveryListener {
                override fun onServiceFound(info: NsdServiceInfo) { found.trySend(info) }
                override fun onServiceLost(info: NsdServiceInfo) = Unit
                override fun onDiscoveryStarted(serviceType: String) = Unit
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            }.also { runCatching { manager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, it) } }
        }

        // Resolve one at a time: before API 34 NsdManager rejects concurrent resolves.
        launch {
            for (info in found) {
                val resolved = withTimeoutOrNull(3_000) { resolve(manager, info, executor) } ?: continue
                resolved.forEach { trySend(it) }
            }
        }

        awaitClose {
            listeners.forEach { runCatching { manager.stopServiceDiscovery(it) } }
            found.close()
            executor.shutdown()
        }
    }

    private suspend fun resolve(manager: NsdManager, info: NsdServiceInfo, executor: java.util.concurrent.Executor): List<MdnsService> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            suspendCancellableCoroutine { cont ->
                val callback = object : NsdManager.ServiceInfoCallback {
                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                        if (cont.isActive) cont.resume(emptyList())
                    }
                    override fun onServiceUpdated(updated: NsdServiceInfo) {
                        if (cont.isActive) {
                            runCatching { manager.unregisterServiceInfoCallback(this) }
                            cont.resume(toServices(updated, updated.hostAddresses.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }))
                        }
                    }
                    override fun onServiceLost() = Unit
                    override fun onServiceInfoCallbackUnregistered() = Unit
                }
                runCatching { manager.registerServiceInfoCallback(info, executor, callback) }
                    .onFailure { if (cont.isActive) cont.resume(emptyList()) }
                cont.invokeOnCancellation { runCatching { manager.unregisterServiceInfoCallback(callback) } }
            }
        } else {
            suspendCancellableCoroutine { cont ->
                @Suppress("DEPRECATION") // Replaced by registerServiceInfoCallback on API 34+, used above.
                val listener = object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        if (cont.isActive) cont.resume(emptyList())
                    }
                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        val host = resolved.host
                        if (cont.isActive) cont.resume(if (host is Inet4Address) toServices(resolved, listOfNotNull(host.hostAddress)) else emptyList())
                    }
                }
                @Suppress("DEPRECATION")
                runCatching { manager.resolveService(info, listener) }.onFailure { if (cont.isActive) cont.resume(emptyList()) }
            }
        }

    private fun toServices(info: NsdServiceInfo, ips: List<String>): List<MdnsService> {
        val attrs = info.attributes.mapValues { (_, v) -> v?.let { String(it, Charsets.UTF_8) } }
        val model = attrs["md"] ?: attrs["model"] ?: attrs["am"] ?: attrs["ty"] ?: attrs["usb_MDL"]
        val friendly = attrs["fn"] ?: attrs["n"]
        return ips.map { MdnsService(it, info.serviceName, info.serviceType.trim('.'), model?.takeIf { m -> m.isNotBlank() }, friendly) }
    }

    companion object {
        val SERVICE_TYPES = listOf(
            "_googlecast._tcp", "_airplay._tcp", "_raop._tcp", "_companion-link._tcp", "_spotify-connect._tcp",
            "_ipp._tcp", "_printer._tcp", "_pdl-datastream._tcp", "_scanner._tcp", "_smb._tcp", "_afpovertcp._tcp",
            "_ssh._tcp", "_sftp-ssh._tcp", "_http._tcp", "_workstation._tcp", "_hap._tcp", "_homekit._tcp",
            "_matter._tcp", "_androidtvremote2._tcp", "_amzn-wplay._tcp", "_sonos._tcp", "_nvstream._tcp",
            "_adb-tls-connect._tcp", "_home-assistant._tcp",
        )
    }
}
