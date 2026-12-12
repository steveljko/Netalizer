package app.netalizer.ui.screens.portscan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.netalizer.R
import app.netalizer.core.Format
import app.netalizer.core.validation.PortError
import app.netalizer.tools.portscan.PortPreset
import app.netalizer.tools.portscan.PortResult
import app.netalizer.tools.portscan.PortServices
import app.netalizer.tools.portscan.PortState
import app.netalizer.ui.components.DetailAppBar
import app.netalizer.ui.components.EmptyState
import app.netalizer.ui.components.ErrorSnackbarEffect
import app.netalizer.ui.components.HostInputField
import app.netalizer.ui.components.HostText
import app.netalizer.ui.components.NumberField
import app.netalizer.ui.components.ResultActions
import app.netalizer.ui.components.RunButton
import app.netalizer.ui.components.SectionCard
import app.netalizer.ui.components.StatRow
import app.netalizer.ui.components.ToolLayout
import app.netalizer.ui.theme.MonoTextStyle
import app.netalizer.ui.theme.NetalizerTheme

@Composable
fun PortScanRoute(onBack: () -> Unit, viewModel: PortScanViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val recent by viewModel.recentHosts.collectAsStateWithLifecycle()
    PortScanScreen(
        state, recent, onBack, viewModel::onHostChange, viewModel::onPresetChange, viewModel::onCustomPortsChange,
        viewModel::onConcurrencyChange, viewModel::onTimeoutChange, viewModel::toggleShown, viewModel::start, viewModel::stop,
        viewModel::errorShown,
    )
}

@Composable
fun PortScanScreen(
    state: PortScanUiState,
    recentHosts: List<String>,
    onBack: () -> Unit,
    onHostChange: (String) -> Unit,
    onPresetChange: (PortPreset) -> Unit,
    onCustomPortsChange: (String) -> Unit,
    onConcurrencyChange: (String) -> Unit,
    onTimeoutChange: (String) -> Unit,
    onToggleShown: (PortState) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onErrorShown: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbarEffect(state.error, snackbar, onRetry = onStart, onShown = onErrorShown)
    val title = stringResource(R.string.tool_port_scan)
    Scaffold(
        topBar = {
            DetailAppBar(title, onBack) { ResultActions(title, enabled = state.done > 0) { PortScanViewModel.report(state) } }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        ToolLayout(
            modifier = Modifier.padding(padding),
            controls = {
                val enabled = !state.running
                HostInputField(state.host, onHostChange, state.hostError, onStart, enabled = enabled, recentHosts = recentHosts)
                Text(stringResource(R.string.ports_preset), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        PortPreset.COMMON to R.string.ports_common, PortPreset.TOP_100 to R.string.ports_top100,
                        PortPreset.TOP_1000 to R.string.ports_top1000, PortPreset.CUSTOM to R.string.ports_custom,
                    ).forEach { (p, label) ->
                        FilterChip(state.preset == p, { onPresetChange(p) }, { Text(stringResource(label)) }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
                if (state.preset == PortPreset.CUSTOM) {
                    val err = state.customError?.let { portErrorText(it, state.customErrorToken) }
                    OutlinedTextField(
                        value = state.customPorts,
                        onValueChange = onCustomPortsChange,
                        label = { Text(stringResource(R.string.ports_custom_label)) },
                        placeholder = { Text(stringResource(R.string.ports_custom_hint)) },
                        isError = err != null,
                        supportingText = err?.let { { Text(it) } },
                        enabled = enabled,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth().testTag("custom_ports").semantics { if (err != null) error(err) },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(stringResource(R.string.ports_concurrency), state.concurrency, onConcurrencyChange, PortScanUiState.CONCURRENCY_RANGE, Modifier.weight(1f), enabled)
                    NumberField(stringResource(R.string.ports_timeout), state.timeoutMs, onTimeoutChange, PortScanUiState.TIMEOUT_RANGE, Modifier.weight(1f), enabled)
                }
                RunButton(state.running, onStart, onStop, Modifier.fillMaxWidth(), enabled = state.optionsValid)
            },
            results = {
                if (state.target == null) {
                    item(key = "empty") {
                        EmptyState(R.drawable.ic_door_open, stringResource(R.string.empty_ports_title), modifier = Modifier.heightIn(min = 240.dp))
                    }
                    return@ToolLayout
                }
                item(key = "summary") { Summary(state, onToggleShown) }
                val visible = state.visibleResults
                if (visible.isEmpty() && !state.running) {
                    item(key = "none") {
                        Text(
                            stringResource(if (PortState.OPEN in state.shownStates && state.shownStates.size == 1) R.string.ports_none_open else R.string.ports_none_shown),
                            Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                items(visible, key = { "p${it.port}" }) { PortRow(it) }
            },
        )
    }
}

@Composable
private fun portErrorText(e: PortError, token: String?): String = when (e) {
    PortError.EMPTY -> stringResource(R.string.ports_error_empty)
    PortError.NOT_A_NUMBER -> stringResource(R.string.ports_error_nan, token.orEmpty())
    PortError.OUT_OF_RANGE -> stringResource(R.string.ports_error_range, token.orEmpty())
    PortError.BAD_RANGE -> stringResource(R.string.ports_error_bad_range, token.orEmpty())
    PortError.TOO_MANY -> stringResource(R.string.ports_error_too_many)
}

@Composable
private fun Summary(state: PortScanUiState, onToggleShown: (PortState) -> Unit) {
    SectionCard(null) {
        HostText(state.target.orEmpty(), style = MaterialTheme.typography.titleMedium)
        state.address?.takeIf { it != state.target }?.let { HostText(it, style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        StatRow(
            listOf(
                stringResource(R.string.ports_progress, state.done, state.total) to
                    stringResource(R.string.ports_elapsed, Format.seconds(state.elapsedMs)),
            ),
            Modifier.padding(top = 8.dp),
        )
        if (state.running) {
            LinearProgressIndicator(
                progress = { if (state.total == 0) 0f else state.done / state.total.toFloat() },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple(PortState.OPEN, R.string.ports_open, state.openCount),
                Triple(PortState.CLOSED, R.string.ports_closed, state.closedCount),
                Triple(PortState.FILTERED, R.string.ports_filtered, state.filteredCount),
            ).forEach { (s, label, count) ->
                FilterChip(
                    selected = s in state.shownStates,
                    onClick = { onToggleShown(s) },
                    label = { Text(stringResource(R.string.ports_filter_chip, stringResource(label), count)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }
}

@Composable
private fun stateColors(s: PortState): Pair<Color, Color> {
    val status = NetalizerTheme.statusColors
    return when (s) {
        PortState.OPEN -> status.goodContainer to status.onGoodContainer
        PortState.CLOSED -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        PortState.FILTERED -> status.warningContainer to status.onWarningContainer
    }
}

@Composable
private fun PortRow(r: PortResult) {
    val service = PortServices.nameOf(r.port)
    val stateLabel = stringResource(
        when (r.state) {
            PortState.OPEN -> R.string.ports_open
            PortState.CLOSED -> R.string.ports_closed
            PortState.FILTERED -> R.string.ports_filtered
        },
    )
    val desc = stringResource(R.string.ports_item_desc, r.port, stateLabel, service ?: "")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clearAndSetSemantics { contentDescription = desc },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(r.port.toString(), style = MonoTextStyle.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize), modifier = Modifier.padding(end = 16.dp))
        Column(Modifier.weight(1f)) {
            Text(service ?: "—", style = MaterialTheme.typography.bodyMedium)
            if (r.state == PortState.OPEN) {
                Text(stringResource(R.string.ms_value, Format.ms(r.latencyMs)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val (bg, fg) = stateColors(r.state)
        Surface(color = bg, contentColor = fg, shape = CircleShape) {
            Text(stateLabel, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
        }
    }
}
