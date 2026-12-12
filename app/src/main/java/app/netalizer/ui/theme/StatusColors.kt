package app.netalizer.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Semantic colors for results (open port, good signal, warning, failure). Material 3 has no
 * "success"/"warning" roles, so these are fixed hues tuned for contrast on light and dark
 * surfaces. Always pair them with text or an icon; color is never the only signal.
 */
@Immutable
data class StatusColors(
    val good: Color,
    val onGood: Color,
    val goodContainer: Color,
    val onGoodContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
)

internal val LightStatusColors = StatusColors(
    good = Color(0xFF146C2E),
    onGood = Color(0xFFFFFFFF),
    goodContainer = Color(0xFFB7F1BC),
    onGoodContainer = Color(0xFF002107),
    warning = Color(0xFF7A5900),
    onWarning = Color(0xFFFFFFFF),
    warningContainer = Color(0xFFFFDEA6),
    onWarningContainer = Color(0xFF261900),
)

internal val DarkStatusColors = StatusColors(
    good = Color(0xFF8BD89A),
    onGood = Color(0xFF003911),
    goodContainer = Color(0xFF005320),
    onGoodContainer = Color(0xFFB7F1BC),
    warning = Color(0xFFF5BF48),
    onWarning = Color(0xFF402D00),
    warningContainer = Color(0xFF5C4300),
    onWarningContainer = Color(0xFFFFDEA6),
)

internal val LocalStatusColors = staticCompositionLocalOf { LightStatusColors }

object NetalizerTheme {
    val statusColors: StatusColors
        @Composable @ReadOnlyComposable get() = LocalStatusColors.current
}
