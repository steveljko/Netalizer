package app.netalizer.data.network

import android.annotation.SuppressLint
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

data class CellularInfo(
    val carrier: String?,
    val simCarrier: String?,
    val countryIso: String?,
    val roaming: Boolean?,
    /** Null when READ_PHONE_STATE is not granted. */
    val networkType: String?,
    /** 0 (none) – 4 (great), or null when unknown. */
    val signalLevel: Int?,
    val signalDbm: Int?,
    val hasPhoneStatePermission: Boolean,
)

@Singleton
class CellularRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val telephony: TelephonyManager? = context.getSystemService(TelephonyManager::class.java)

    val hasTelephony: Boolean
        get() = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY) && telephony != null

    fun hasPhoneStatePermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    /** Polls basic info every few seconds and listens for 5G NSA display info where possible. */
    fun observe(): Flow<CellularInfo> {
        val tm = telephony ?: return flowOf()
        val polled = flow {
            while (true) {
                emit(read(tm))
                delay(POLL_MS)
            }
        }
        return combine(polled, displayOverride(tm)) { info, override ->
            if (override != null && info.networkType != null) info.copy(networkType = override) else info
        }.distinctUntilChanged()
    }

    // dataNetworkType is only read when hasPhoneStatePermission() is true; lint can't follow that.
    @SuppressLint("MissingPermission")
    private fun read(tm: TelephonyManager): CellularInfo {
        val permitted = hasPhoneStatePermission()
        val type = if (permitted) {
            runCatching { networkTypeName(tm.dataNetworkType) }.getOrNull()
        } else null
        val strength = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { tm.signalStrength }.getOrNull() else null
        val dbm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            strength?.cellSignalStrengths?.firstOrNull()?.dbm?.takeIf { it in -150..-20 }
        } else null
        return CellularInfo(
            carrier = tm.networkOperatorName?.takeIf { it.isNotBlank() },
            simCarrier = tm.simOperatorName?.takeIf { it.isNotBlank() },
            countryIso = tm.networkCountryIso?.takeIf { it.isNotBlank() }?.uppercase(),
            roaming = if (permitted) runCatching { tm.isNetworkRoaming }.getOrNull() else null,
            networkType = type,
            signalLevel = strength?.level,
            signalDbm = dbm,
            hasPhoneStatePermission = permitted,
        )
    }

    /** "5G NSA" / "LTE-A" overrides that dataNetworkType alone doesn't reveal (API 31+). */
    private fun displayOverride(tm: TelephonyManager): Flow<String?> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !hasPhoneStatePermission()) return flowOf(null)
        return callbackFlow {
            val executor = Executors.newSingleThreadExecutor()
            val callback = object : TelephonyCallback(), TelephonyCallback.DisplayInfoListener {
                override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) {
                    trySend(
                        when (info.overrideNetworkType) {
                            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA -> "5G NR (NSA)"
                            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED -> "5G NR Advanced"
                            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO -> "LTE Advanced Pro"
                            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA -> "LTE-CA"
                            else -> null
                        },
                    )
                }
            }
            trySend(null)
            try {
                tm.registerTelephonyCallback(executor, callback)
            } catch (_: SecurityException) {
                // Permission revoked between the check and the call; just show the basic type.
            }
            awaitClose {
                tm.unregisterTelephonyCallback(callback)
                executor.shutdown()
            }
        }
    }

    private companion object {
        const val POLL_MS = 3_000L

        fun networkTypeName(type: Int): String = when (type) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G NR (SA)"
            TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
            TelephonyManager.NETWORK_TYPE_IWLAN -> "IWLAN (Wi-Fi calling)"
            TelephonyManager.NETWORK_TYPE_HSPAP -> "HSPA+"
            TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSDPA, TelephonyManager.NETWORK_TYPE_HSUPA -> "HSPA"
            TelephonyManager.NETWORK_TYPE_UMTS -> "UMTS (3G)"
            TelephonyManager.NETWORK_TYPE_EDGE -> "EDGE"
            TelephonyManager.NETWORK_TYPE_GPRS -> "GPRS"
            TelephonyManager.NETWORK_TYPE_TD_SCDMA -> "TD-SCDMA"
            TelephonyManager.NETWORK_TYPE_GSM -> "GSM"
            TelephonyManager.NETWORK_TYPE_UNKNOWN -> "Unknown"
            else -> "Other ($type)"
        }
    }
}
