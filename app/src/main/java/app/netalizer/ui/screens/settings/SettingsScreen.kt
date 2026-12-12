package app.netalizer.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.netalizer.BuildConfig
import app.netalizer.R
import app.netalizer.data.settings.ThemeMode
import app.netalizer.data.settings.UserSettings
import app.netalizer.ui.components.DetailAppBar
import app.netalizer.ui.theme.supportsDynamicColor
import kotlin.math.roundToInt

@Composable
fun SettingsRoute(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    SettingsScreen(
        settings = settings,
        onBack = onBack,
        onThemeMode = viewModel::setThemeMode,
        onDynamicColor = viewModel::setDynamicColor,
        onPingCount = viewModel::setPingCount,
        onPingTimeout = viewModel::setPingTimeout,
        onPortConcurrency = viewModel::setPortConcurrency,
    )
}

/** Concurrency is picked from powers of two; a free slider over 8..512 is too fiddly. */
internal val CONCURRENCY_STEPS = listOf(8, 16, 32, 64, 128, 256, 512)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: UserSettings?,
    onBack: () -> Unit,
    onThemeMode: (ThemeMode) -> Unit,
    onDynamicColor: (Boolean) -> Unit,
    onPingCount: (Int) -> Unit,
    onPingTimeout: (Int) -> Unit,
    onPortConcurrency: (Int) -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = { DetailAppBar(stringResource(R.string.action_settings), onBack, scrollBehavior) },
    ) { padding ->
        if (settings == null) return@Scaffold
        // Center a readable column on tablets / unfolded foldables.
        Box(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().testTag("settings_list")) {
                SectionHeader(stringResource(R.string.settings_section_appearance))
                ThemeModeSelector(settings.themeMode, onThemeMode)
                val dynamicSupported = supportsDynamicColor()
                SwitchRow(
                    title = stringResource(R.string.settings_dynamic_color),
                    summary = stringResource(
                        if (dynamicSupported) R.string.settings_dynamic_color_summary
                        else R.string.settings_dynamic_color_unsupported,
                    ),
                    checked = settings.dynamicColor && dynamicSupported,
                    enabled = dynamicSupported,
                    onCheckedChange = onDynamicColor,
                )

                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionHeader(stringResource(R.string.settings_section_ping))
                IntSliderRow(
                    title = stringResource(R.string.settings_ping_count),
                    value = settings.pingCount,
                    range = UserSettings.PING_COUNT_RANGE,
                    format = { pluralStringResource(R.plurals.ping_count_value, it, it) },
                    onValueCommitted = onPingCount,
                )
                IntSliderRow(
                    title = stringResource(R.string.settings_ping_timeout),
                    value = settings.pingTimeoutSeconds,
                    range = UserSettings.PING_TIMEOUT_RANGE,
                    steps = UserSettings.PING_TIMEOUT_RANGE.count() - 2,
                    format = { stringResource(R.string.unit_seconds, it) },
                    onValueCommitted = onPingTimeout,
                )

                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionHeader(stringResource(R.string.settings_section_port_scan))
                ConcurrencySlider(settings.portScanConcurrency, onPortConcurrency)

                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionHeader(stringResource(R.string.settings_section_about))
                ListItem(supportingContent = { Text(stringResource(R.string.settings_privacy)) }) {
                    Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME))
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

@Composable
private fun ThemeModeSelector(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    val options = listOf(
        ThemeMode.SYSTEM to R.string.settings_theme_system,
        ThemeMode.LIGHT to R.string.settings_theme_light,
        ThemeMode.DARK to R.string.settings_theme_dark,
    )
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.bodyLarge)
        SingleChoiceSegmentedButtonRow(
            Modifier.fillMaxWidth().padding(top = 8.dp).testTag("theme_selector"),
        ) {
            options.forEachIndexed { index, (mode, label) ->
                SegmentedButton(
                    selected = mode == selected,
                    onClick = { onSelect(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                ) { Text(stringResource(label), maxLines = 1) }
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    // The whole row is the toggle target (large touch area, single TalkBack node).
    ListItem(
        supportingContent = { Text(summary) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        modifier = Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = onCheckedChange,
        ),
    ) { Text(title) }
}

@Composable
private fun IntSliderRow(
    title: String,
    value: Int,
    range: IntRange,
    format: @Composable (Int) -> String,
    onValueCommitted: (Int) -> Unit,
    steps: Int = 0,
) {
    // Local state while dragging; persisted only when the gesture ends.
    val state = remember(value) {
        SliderState(value.toFloat(), steps, range.first.toFloat()..range.last.toFloat())
    }
    val shown = state.value.roundToInt()
    val valueText = format(shown)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(valueText, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            state = state,
            onValueChange = { state.value = it },
            onValueChangeFinished = { onValueCommitted(state.value.roundToInt()) },
            modifier = Modifier.semantics {
                contentDescription = title
                stateDescription = valueText
            },
        )
    }
}

@Composable
private fun ConcurrencySlider(value: Int, onValueCommitted: (Int) -> Unit) {
    val title = stringResource(R.string.settings_port_concurrency)
    val initialIndex = CONCURRENCY_STEPS.indexOfFirst { it >= value }.let { if (it < 0) CONCURRENCY_STEPS.lastIndex else it }
    val state = remember(value) {
        SliderState(initialIndex.toFloat(), CONCURRENCY_STEPS.size - 2, 0f..CONCURRENCY_STEPS.lastIndex.toFloat())
    }
    val shown = CONCURRENCY_STEPS[state.value.roundToInt()]
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(shown.toString(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        }
        Text(
            stringResource(R.string.settings_port_concurrency_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            state = state,
            onValueChange = { state.value = it },
            onValueChangeFinished = { onValueCommitted(CONCURRENCY_STEPS[state.value.roundToInt()]) },
            modifier = Modifier.semantics {
                contentDescription = title
                stateDescription = shown.toString()
            },
        )
    }
}
