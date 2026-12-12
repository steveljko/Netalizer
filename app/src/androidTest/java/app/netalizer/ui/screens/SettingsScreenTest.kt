package app.netalizer.ui.screens

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.netalizer.data.settings.ThemeMode
import app.netalizer.data.settings.UserSettings
import app.netalizer.ui.screens.settings.SettingsScreen
import app.netalizer.ui.theme.NetalizerTheme
import org.junit.Rule
import org.junit.Test

class SettingsScreenTest {

    @get:Rule val compose = createComposeRule()

    @Test
    fun choosingDarkTheme_updatesSelection() {
        var settings by mutableStateOf(UserSettings())
        compose.setContent {
            NetalizerTheme(dynamicColor = false) {
                SettingsScreen(
                    settings = settings,
                    onBack = {},
                    onThemeMode = { settings = settings.copy(themeMode = it) },
                    onDynamicColor = {},
                    onPingCount = {},
                    onPingTimeout = {},
                    onPortConcurrency = {},
                )
            }
        }
        compose.onNodeWithText("System default").assertIsSelected()
        compose.onNodeWithText("Dark").performClick()
        compose.onNodeWithText("Dark").assertIsSelected()
        assert(settings.themeMode == ThemeMode.DARK)
    }
}
