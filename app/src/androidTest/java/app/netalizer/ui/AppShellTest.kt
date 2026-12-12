package app.netalizer.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import app.netalizer.MainActivity
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@HiltAndroidTest
class AppShellTest {

    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Before fun setUp() = hilt.inject()

    @Test
    fun switchingTabs_selectsTheTab_andShowsItsScreen() {
        compose.onNodeWithTag("nav_TOOLS").performClick()
        compose.onNodeWithTag("tools_grid").assertIsDisplayed()
        compose.onNodeWithTag("nav_TOOLS").assertIsSelected()
    }

    @Test
    fun toolCard_opensTool_andBackReturns() {
        compose.onNodeWithTag("nav_TOOLS").performClick()
        compose.onNodeWithTag("tool_PING").performClick()
        compose.onNodeWithContentDescription("Navigate up").assertIsDisplayed().performClick()
        compose.onNodeWithTag("tools_grid").assertIsDisplayed()
    }

    @Test
    fun settingsAction_opensSettings() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithTag("settings_list").assertIsDisplayed()
    }
}
