package app.netalizer.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsRepositoryTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun TestScope.newStore() = PreferenceDataStoreFactory.create(
        scope = backgroundScope,
        produceFile = { tmp.newFile("test.preferences_pb").also { it.delete() } },
    )

    @Test
    fun `defaults when nothing stored`() = runTest(UnconfinedTestDispatcher()) {
        val repo = DataStoreSettingsRepository(newStore())
        assertEquals(UserSettings(), repo.settings.first())
    }

    @Test
    fun `values round-trip`() = runTest(UnconfinedTestDispatcher()) {
        val repo = DataStoreSettingsRepository(newStore())
        repo.setThemeMode(ThemeMode.DARK)
        repo.setDynamicColor(false)
        repo.setPingCount(25)
        repo.setPingTimeoutSeconds(5)
        repo.setPortScanConcurrency(256)
        assertEquals(
            UserSettings(ThemeMode.DARK, false, 25, 5, 256),
            repo.settings.first(),
        )
    }

    @Test
    fun `out of range values are clamped on write`() = runTest(UnconfinedTestDispatcher()) {
        val repo = DataStoreSettingsRepository(newStore())
        repo.setPingCount(10_000)
        repo.setPingTimeoutSeconds(0)
        repo.setPortScanConcurrency(1)
        val s = repo.settings.first()
        assertEquals(UserSettings.PING_COUNT_RANGE.last, s.pingCount)
        assertEquals(UserSettings.PING_TIMEOUT_RANGE.first, s.pingTimeoutSeconds)
        assertEquals(UserSettings.PORT_CONCURRENCY_RANGE.first, s.portScanConcurrency)
    }

    @Test
    fun `corrupt stored values fall back safely`() = runTest(UnconfinedTestDispatcher()) {
        val store = newStore()
        store.edit {
            it[stringPreferencesKey("theme_mode")] = "PURPLE"
            it[intPreferencesKey("ping_count")] = -5
        }
        val s = DataStoreSettingsRepository(store).settings.first()
        assertEquals(ThemeMode.SYSTEM, s.themeMode)
        assertEquals(UserSettings.PING_COUNT_RANGE.first, s.pingCount)
    }
}
