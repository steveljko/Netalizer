package app.netalizer.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

interface SettingsRepository {
    val settings: Flow<UserSettings>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setDynamicColor(enabled: Boolean)
    suspend fun setPingCount(count: Int)
    suspend fun setPingTimeoutSeconds(seconds: Int)
    suspend fun setPortScanConcurrency(concurrency: Int)
}

@Singleton
class DataStoreSettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : SettingsRepository {

    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val DYNAMIC = booleanPreferencesKey("dynamic_color")
        val PING_COUNT = intPreferencesKey("ping_count")
        val PING_TIMEOUT = intPreferencesKey("ping_timeout_s")
        val PORT_CONCURRENCY = intPreferencesKey("port_concurrency")
    }

    override val settings: Flow<UserSettings> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            val d = UserSettings()
            UserSettings(
                themeMode = p[Keys.THEME]
                    ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } }
                    ?: d.themeMode,
                dynamicColor = p[Keys.DYNAMIC] ?: d.dynamicColor,
                pingCount = (p[Keys.PING_COUNT] ?: d.pingCount)
                    .coerceIn(UserSettings.PING_COUNT_RANGE),
                pingTimeoutSeconds = (p[Keys.PING_TIMEOUT] ?: d.pingTimeoutSeconds)
                    .coerceIn(UserSettings.PING_TIMEOUT_RANGE),
                portScanConcurrency = (p[Keys.PORT_CONCURRENCY] ?: d.portScanConcurrency)
                    .coerceIn(UserSettings.PORT_CONCURRENCY_RANGE),
            )
        }
        .distinctUntilChanged()

    override suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME] = mode.name }
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[Keys.DYNAMIC] = enabled }
    }

    override suspend fun setPingCount(count: Int) {
        dataStore.edit { it[Keys.PING_COUNT] = count.coerceIn(UserSettings.PING_COUNT_RANGE) }
    }

    override suspend fun setPingTimeoutSeconds(seconds: Int) {
        dataStore.edit { it[Keys.PING_TIMEOUT] = seconds.coerceIn(UserSettings.PING_TIMEOUT_RANGE) }
    }

    override suspend fun setPortScanConcurrency(concurrency: Int) {
        dataStore.edit {
            it[Keys.PORT_CONCURRENCY] = concurrency.coerceIn(UserSettings.PORT_CONCURRENCY_RANGE)
        }
    }
}
