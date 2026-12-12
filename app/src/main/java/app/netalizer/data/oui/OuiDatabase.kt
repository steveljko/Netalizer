package app.netalizer.data.oui

import android.content.Context
import app.netalizer.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Vendor lookup from the IEEE MA-L registry, bundled as assets/oui.tsv (the APK zip compresses it; aapt would unpack a .gz anyway)
 * ("AABBCC<TAB>Vendor" per line). Loaded lazily on first use, then kept in memory (~2 MB).
 */
@Singleton
class OuiDatabase @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) {
    private val mutex = Mutex()
    @Volatile private var table: Map<Int, String>? = null

    suspend fun vendorFor(mac: String?): String? {
        val key = prefixOf(mac) ?: return null
        return load()[key]
    }

    /** Lookup for code that already called [load] (e.g. while mapping a scan result list). */
    fun vendorForLoaded(mac: String?): String? = prefixOf(mac)?.let { table?.get(it) }

    suspend fun load(): Map<Int, String> = table ?: mutex.withLock {
        table ?: withContext(io) {
            val map = HashMap<Int, String>(48_000)
            try {
                context.assets.open("oui.tsv").bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (line.indexOf('\t') != 6) continue
                        line.substring(0, 6).toIntOrNull(16)?.let { map[it] = line.substring(7) }
                    }
                }
            } catch (_: java.io.IOException) {
                // Vendor names are a nice-to-have; never fail a scan because of them.
            }
            map
        }.also { table = it }
    }

    companion object {
        /** 24-bit OUI of a MAC; null for invalid or locally administered (randomized) addresses. */
        fun prefixOf(mac: String?): Int? {
            val hex = mac?.filter { it.isLetterOrDigit() } ?: return null
            if (hex.length < 6) return null
            val prefix = hex.substring(0, 6).toIntOrNull(16) ?: return null
            return if (isLocallyAdministered(prefix)) null else prefix
        }

        /** Second-least-significant bit of the first octet: set on randomized/private MACs. */
        fun isLocallyAdministered(prefix: Int): Boolean = (prefix shr 16) and 0x02 != 0

        fun isRandomized(mac: String?): Boolean {
            val first = mac?.filter { it.isLetterOrDigit() }?.take(2)?.toIntOrNull(16) ?: return false
            return first and 0x02 != 0
        }
    }
}
