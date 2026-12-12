package app.netalizer.ui.navigation

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Lets any screen open a tool (optionally with a host pre-filled) without depending on
 * NavController. Provided once at the root of the UI.
 */
@Immutable
fun interface ToolNavigator {
    fun open(tool: Tool, host: String?)
}

val LocalToolNavigator = staticCompositionLocalOf<ToolNavigator> {
    ToolNavigator { _, _ -> /* no-op outside the app shell (previews, tests) */ }
}
