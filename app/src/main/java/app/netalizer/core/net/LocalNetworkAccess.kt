package app.netalizer.core.net

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton

/** Thrown before talking to a LAN address while Android 17's local-network permission is missing. */
class LocalNetworkPermissionException(val address: String) : SecurityException("Local network access not granted for $address")

/**
 * Android 17 (API 37) "local network protection": apps targeting 37 need the runtime
 * ACCESS_LOCAL_NETWORK permission for any TCP/UDP traffic to LAN addresses. Without it TCP
 * silently times out, which would look like "host down", so we check up front instead.
 */
@Singleton
class LocalNetworkAccess @Inject constructor(@param:ApplicationContext private val context: Context) {

    fun permissions(): List<String> = if (isRequired()) listOf(Manifest.permission.ACCESS_LOCAL_NETWORK) else emptyList()

    fun isGranted(): Boolean = !isRequired() ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    fun requireFor(address: InetAddress) {
        if (isLocal(address) && !isGranted()) throw LocalNetworkPermissionException(address.hostAddress ?: "?")
    }

    fun requireLan() {
        if (!isGranted()) throw LocalNetworkPermissionException("LAN")
    }

    companion object {
        fun isRequired(): Boolean = Build.VERSION.SDK_INT >= 37

        /** Private, link-local, CGNAT, unique-local IPv6 and multicast. Loopback is never restricted. */
        fun isLocal(address: InetAddress): Boolean = when {
            address.isLoopbackAddress -> false
            address.isSiteLocalAddress || address.isLinkLocalAddress || address.isMulticastAddress -> true
            address is Inet4Address -> Ipv4.isPrivate(Ipv4.fromBytes(address.address))
            address is Inet6Address -> (address.address[0].toInt() and 0xFE) == 0xFC // fc00::/7
            else -> false
        }
    }
}
