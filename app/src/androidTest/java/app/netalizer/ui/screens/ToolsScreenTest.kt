package app.netalizer.ui.screens

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import app.netalizer.ui.navigation.Tool
import app.netalizer.ui.screens.tools.ToolsScreen
import app.netalizer.ui.theme.NetalizerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ToolsScreenTest {

    @get:Rule val compose = createComposeRule()

    @Test
    fun everyToolHasAClickableCard() {
        val opened = mutableListOf<Tool>()
        compose.setContent {
            NetalizerTheme(dynamicColor = false) { ToolsScreen(onOpenTool = { opened += it }, onOpenSettings = {}) }
        }
        Tool.entries.forEach { tool ->
            compose.onNodeWithTag("tools_grid").performScrollToNode(hasTestTag("tool_${tool.name}"))
            compose.onNodeWithTag("tool_${tool.name}").assertHasClickAction().performClick()
        }
        assertEquals(Tool.entries, opened)
    }
}
