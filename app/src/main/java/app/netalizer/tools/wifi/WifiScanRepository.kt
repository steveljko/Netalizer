package app.netalizer.tools.wifi

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import app.netalizer.data.network.WifiStandard
import app.netalizer.data.oui.OuiDatabase
import app.netalizer.ui.components.hasPermissions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import javax.inject.Inject
import javax.inject.Singleton

data class WifiNetwork(
    val ssid: String?,
    val bssid: String,
    val rssi: Int,
    val frequencyMhz: Int,
    val centerFrequencyMhz: Int,
    val channelWidthMhz: Int,
    val band: WifiBand,
    val channel: Int?,
    val security: SecurityInfo,
    val standard: WifiStandard?,
    val vendor: String?,
    val randomizedBssid: Boolean,
    /** Wall-clock time this BSS was last seen. */
    val seenAtMillis: Long,
) {
    val quality: Int get() = app.netalizer.core.Format.rssiQuality(rssi)
}

enum class WifiPrecondition { OK, WIFI_UNSUPPORTED, PERMISSION_MISSING, WIFI_OFF, LOCATION_OFF }

/** Result of asking for a scan. */
enum class ScanRequest { STARTED, THROTTLED, FAILED }

@Singleton
class WifiScanRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val oui: OuiDatabase,
) {
    private val wifi: WifiManager? = context.applicationContext.getSystemService(WifiManager::class.java)
    private val location: LocationManager? = context.getSystemService(LocationManager::class.java)
    private val throttle = ScanThrottle()

    /** Per-BSSID RSSI samples, one per scan result batch, for the signal-over-time chart. */
    private val _history = MutableStateFlow<Map<String, List<Pair<Long, Int>>>>(emptyMap())
    val history: StateFlow<Map<String, List<Pair<Long, Int>>>> = _history.asStateFlow()

    fun precondition(): WifiPrecondition = when {
        wifi == null -> WifiPrecondition.WIFI_UNSUPPORTED
        !context.hasPermissions(requiredPermissions()) -> WifiPrecondition.PERMISSION_MISSING
        !wifi.isWifiEnabled -> WifiPrecondition.WIFI_OFF
        location != null && !LocationManagerCompat.isLocationEnabled(location) -> WifiPrecondition.LOCATION_OFF
        else -> WifiPrecondition.OK
    }

    fun scansRemaining(now: Long = System.currentTimeMillis()) = throttle.remaining(now)
    fun throttleWaitMs(now: Long = System.currentTimeMillis()) = throttle.waitMs(now)

    /** Asks for a scan unless it would break Android's quota. Results arrive via [results]. */
    @Suppress("DEPRECATION") // startScan is deprecated with no replacement; it still works under the quota.
    fun requestScan(): ScanRequest {
        val now = System.currentTimeMillis()
        if (throttle.waitMs(now) > 0) return ScanRequest.THROTTLED
        val manager = wifi ?: return ScanRequest.FAILED
        val started = try {
            manager.startScan()
        } catch (_: SecurityException) {
            false
        }
        if (started) throttle.record(now)
        return if (started) ScanRequest.STARTED else ScanRequest.FAILED
    }

    /** Current results immediately, then every time the system delivers a new batch. */
    fun results(): Flow<List<WifiNetwork>> = callbackFlow {
        oui.load()
        trySend(read())
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                trySend(read())
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        awaitClose { context.unregisterReceiver(receiver) }
    }

    /** Live RSSI of the connected network (no location permission needed for this field). */
    @Suppress("DEPRECATION")
    fun connectedRssi(): Int? = wifi?.connectionInfo?.rssi?.takeIf { it in -126..-1 }

    private fun read(): List<WifiNetwork> {
        val raw = try {
            wifi?.scanResults.orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        }
        val nowWall = System.currentTimeMillis()
        val nowBoot = SystemClock.elapsedRealtime()
        val networks = raw.map { it.toNetwork(nowWall, nowBoot) }
        recordHistory(networks)
        return networks
    }

    private fun recordHistory(networks: List<WifiNetwork>) {
        val map = _history.value.toMutableMap()
        networks.forEach { n ->
            val list = map[n.bssid].orEmpty()
            if (list.lastOrNull()?.first != n.seenAtMillis) {
                map[n.bssid] = (list + (n.seenAtMillis to n.rssi)).takeLast(MAX_HISTORY)
            }
        }
        _history.value = map
    }

    @Suppress("DEPRECATION") // SSID/BSSID fields: still the only API before 33 and still populated after.
    private fun ScanResult.toNetwork(nowWall: Long, nowBoot: Long): WifiNetwork {
        val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            wifiSsid?.toString()?.removeSurrounding("\"")
        } else SSID
        val width = when (channelWidth) {
            ScanResult.CHANNEL_WIDTH_40MHZ -> 40
            ScanResult.CHANNEL_WIDTH_80MHZ -> 80
            ScanResult.CHANNEL_WIDTH_160MHZ, ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
            5 -> 320 // CHANNEL_WIDTH_320MHZ (API 33)
            else -> 20
        }
        val center = if (width > 20 && centerFreq0 > 0) centerFreq0 else frequency
        val seenAt = nowWall - (nowBoot - timestamp / 1000)
        return WifiNetwork(
            ssid = name?.takeIf { it.isNotBlank() && it != WifiManager.UNKNOWN_SSID },
            bssid = BSSID.orEmpty(),
            rssi = level,
            frequencyMhz = frequency,
            centerFrequencyMhz = center,
            channelWidthMhz = width,
            band = WifiChannels.bandOf(frequency),
            channel = WifiChannels.channelOf(frequency),
            security = WifiSecurityParser.parse(capabilities),
            standard = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) WifiStandard.from(wifiStandard, frequency) else null,
            vendor = oui.vendorForLoaded(BSSID),
            randomizedBssid = OuiDatabase.isRandomized(BSSID),
            seenAtMillis = seenAt,
        )
    }

    companion object {
        private const val MAX_HISTORY = 40

        /**
         * Android 13+: NEARBY_WIFI_DEVICES, plus fine location, which the platform still requires for
         * startScan()/getScanResults() even on 13+. Older versions: fine (+ coarse) location.
         */
        fun requiredPermissions(): List<String> = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.NEARBY_WIFI_DEVICES)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }
}
