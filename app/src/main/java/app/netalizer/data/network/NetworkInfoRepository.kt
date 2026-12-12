package app.netalizer.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.annotation.RequiresApi
import app.netalizer.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Live view of the default network, driven by ConnectivityManager.NetworkCallback. Shared by
 * the Info tab, the LAN scanner (subnet/gateway) and the tools (offline checks).
 */
@Singleton
class NetworkInfoRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @ApplicationScope scope: CoroutineScope,
) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val wifiManager = context.applicationContext.getSystemService(WifiManager::class.java)

    val snapshot: StateFlow<NetworkSnapshot> = callbackFlow {
        var caps: NetworkCapabilities? = null
        var link: LinkProperties? = null

        fun publish(network: Network?) {
            trySend(if (network == null) NetworkSnapshot.Disconnected else build(caps, link))
        }

        val callback = SnapshotCallback.create(
            onCaps = { network, nc -> caps = nc; publish(network) },
            onLink = { network, lp -> link = lp; publish(network) },
            onLostNetwork = { caps = null; link = null; publish(null) },
        )
        // Initial state, so the UI never waits for the first callback.
        val active = connectivity.activeNetwork
        caps = active?.let { connectivity.getNetworkCapabilities(it) }
        link = active?.let { connectivity.getLinkProperties(it) }
        publish(active)

        connectivity.registerDefaultNetworkCallback(callback)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }
        .conflate()
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), currentSnapshot())

    /** Synchronous read, for one-off checks (e.g. "is there a network at all?"). */
    fun currentSnapshot(): NetworkSnapshot {
        val active = connectivity.activeNetwork ?: return NetworkSnapshot.Disconnected
        return build(connectivity.getNetworkCapabilities(active), connectivity.getLinkProperties(active))
    }

    fun isOnline(): Boolean = connectivity.activeNetwork != null

    /** The non-VPN network used for LAN work (scanning goes to the local link, not the tunnel). */
    fun localNetworkSnapshot(): NetworkSnapshot? {
        @Suppress("DEPRECATION") // allNetworks is the only way to see non-default networks without a request.
        val networks = connectivity.allNetworks
        val local = networks.firstOrNull { n ->
            val c = connectivity.getNetworkCapabilities(n) ?: return@firstOrNull false
            !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        } ?: return null
        return build(connectivity.getNetworkCapabilities(local), connectivity.getLinkProperties(local))
    }

    private fun build(caps: NetworkCapabilities?, lp: LinkProperties?): NetworkSnapshot {
        if (caps == null && lp == null) return NetworkSnapshot.Disconnected
        val transports = buildList {
            caps ?: return@buildList
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) add(Transport.VPN)
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) add(Transport.WIFI)
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) add(Transport.CELLULAR)
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) add(Transport.ETHERNET)
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) add(Transport.BLUETOOTH)
            if (isEmpty()) add(Transport.OTHER)
        }
        val addresses = lp?.linkAddresses.orEmpty()
        val routes = lp?.routes.orEmpty()
        val gw4 = routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address && !it.gateway!!.isAnyLocalAddress }?.gateway
        val gw6 = routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet6Address && !it.gateway!!.isAnyLocalAddress }?.gateway

        val privateDns = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.P || lp == null -> PrivateDnsMode.UNKNOWN
            lp.privateDnsServerName != null -> PrivateDnsMode.STRICT
            lp.isPrivateDnsActive -> PrivateDnsMode.AUTOMATIC
            else -> PrivateDnsMode.OFF
        }

        return NetworkSnapshot(
            connected = true,
            transports = transports,
            interfaceName = lp?.interfaceName,
            ipv4 = addresses.filter { it.address is Inet4Address }.map { "${it.address.hostAddress}/${it.prefixLength}" },
            ipv6 = addresses.filter { it.address is Inet6Address }.map { "${it.address.hostAddress?.substringBefore('%')}/${it.prefixLength}" },
            gatewayV4 = gw4?.hostAddress,
            gatewayV6 = gw6?.hostAddress?.substringBefore('%'),
            dnsServers = lp?.dnsServers.orEmpty().mapNotNull { it.hostAddress?.substringBefore('%') },
            searchDomains = lp?.domains,
            proxy = lp?.httpProxy?.let { p -> if (p.host.isNullOrEmpty()) p.pacFileUrl?.toString() else "${p.host}:${p.port}" },
            mtu = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) lp?.mtu?.takeIf { it > 0 } else null,
            privateDns = privateDns,
            privateDnsServer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) lp?.privateDnsServerName else null,
            validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
            metered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false,
            downstreamKbps = caps?.linkDownstreamBandwidthKbps?.takeIf { it > 0 },
            upstreamKbps = caps?.linkUpstreamBandwidthKbps?.takeIf { it > 0 },
            signalStrength = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                caps?.signalStrength?.takeIf { it != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED }
            } else null,
            wifi = if (Transport.WIFI in transports) wifiLink(caps) else null,
        )
    }

    private fun wifiLink(caps: NetworkCapabilities?): WifiLink? {
        val info: WifiInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            caps?.transportInfo as? WifiInfo
        } else {
            @Suppress("DEPRECATION") wifiManager?.connectionInfo
        } ?: return null
        @Suppress("DEPRECATION") // getSSID/getBSSID are still the way to read them; null when redacted.
        val ssid = info.ssid?.takeUnless { it == WifiManager.UNKNOWN_SSID || it.isBlank() }?.removeSurrounding("\"")
        val bssid = info.bssid?.takeUnless { it == "02:00:00:00:00:00" }
        val freq = info.frequency.takeIf { it > 0 }
        return WifiLink(
            ssid = ssid,
            bssid = bssid,
            rssi = info.rssi.takeIf { it in -127..0 && it != -127 },
            linkSpeedMbps = info.linkSpeed.takeIf { it > 0 },
            txLinkSpeedMbps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.txLinkSpeedMbps.takeIf { it > 0 } else null,
            rxLinkSpeedMbps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.rxLinkSpeedMbps.takeIf { it > 0 } else null,
            frequencyMhz = freq,
            standard = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) WifiStandard.from(info.wifiStandard, freq ?: 0) else null,
        )
    }

    companion object {
        fun firstIpv4(snapshot: NetworkSnapshot): Pair<InetAddress, Int>? {
            val cidr = snapshot.ipv4.firstOrNull() ?: return null
            val addr = runCatching { InetAddress.getByName(cidr.substringBefore('/')) }.getOrNull() ?: return null
            return addr to (cidr.substringAfter('/').toIntOrNull() ?: 24)
        }
    }
}

/**
 * NetworkCallback(flags) exists only on API 31+, where FLAG_INCLUDE_LOCATION_INFO is needed to see
 * the SSID/BSSID. Older releases use the no-argument constructor (location info is included there).
 */
private class SnapshotCallback : ConnectivityManager.NetworkCallback {
    private val onCaps: (Network, NetworkCapabilities) -> Unit
    private val onLink: (Network, LinkProperties) -> Unit
    private val onLostNetwork: () -> Unit

    private constructor(
        onCaps: (Network, NetworkCapabilities) -> Unit,
        onLink: (Network, LinkProperties) -> Unit,
        onLostNetwork: () -> Unit,
    ) : super() {
        this.onCaps = onCaps; this.onLink = onLink; this.onLostNetwork = onLostNetwork
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private constructor(
        flags: Int,
        onCaps: (Network, NetworkCapabilities) -> Unit,
        onLink: (Network, LinkProperties) -> Unit,
        onLostNetwork: () -> Unit,
    ) : super(flags) {
        this.onCaps = onCaps; this.onLink = onLink; this.onLostNetwork = onLostNetwork
    }

    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = onCaps(network, networkCapabilities)
    override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = onLink(network, linkProperties)
    override fun onLost(network: Network) = onLostNetwork()

    companion object {
        fun create(
            onCaps: (Network, NetworkCapabilities) -> Unit,
            onLink: (Network, LinkProperties) -> Unit,
            onLostNetwork: () -> Unit,
        ): SnapshotCallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SnapshotCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO, onCaps, onLink, onLostNetwork)
        } else {
            SnapshotCallback(onCaps, onLink, onLostNetwork)
        }
    }
}
