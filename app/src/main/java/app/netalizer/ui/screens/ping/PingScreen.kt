package app.netalizer.ui.screens.ping

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.netalizer.R
import app.netalizer.core.Format
import app.netalizer.tools.ping.IpFamily
import app.netalizer.tools.ping.PingMethod
import app.netalizer.ui.components.DetailAppBar
import app.netalizer.ui.components.EmptyState
import app.netalizer.ui.components.ErrorSnackbarEffect
import app.netalizer.ui.components.HostInputField
import app.netalizer.ui.components.HostText
import app.netalizer.ui.components.IpFamilySelector
import app.netalizer.ui.components.LatencyChart
import app.netalizer.ui.components.NumberField
import app.netalizer.ui.components.ResultActions
import app.netalizer.ui.components.RunButton
import app.netalizer.ui.components.SectionCard
import app.netalizer.ui.components.StatRow
import app.netalizer.ui.components.ToolLayout
import app.netalizer.ui.theme.MonoTextStyle

@Composable
fun PingRoute(onBack: () -> Unit, viewModel: PingViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val recent by viewModel.recentHosts.collectAsStateWithLifecycle()
    PingScreen(
        state = state,
        recentHosts = recent,
        onBack = onBack,
        onHostChange = viewModel::onHostChange,
        onCountChange = viewModel::onCountChange,
        onIntervalChange = viewModel::onIntervalChange,
        onTimeoutChange = viewModel::onTimeoutChange,
        onSizeChange = viewModel::onSizeChange,
        onFamilyChange = viewModel::onFamilyChange,
        onStart = viewModel::start,
        onStop = viewModel::stop,
        onErrorShown = viewModel::errorShown,
    )
}

@Composable
fun PingScreen(
    state: PingUiState,
    recentHosts: List<String>,
    onBack: () -> Unit,
    onHostChange: (String) -> Unit,
    onCountChange: (String) -> Unit,
    onIntervalChange: (String) -> Unit,
    onTimeoutChange: (String) -> Unit,
    onSizeChange: (String) -> Unit,
    onFamilyChange: (IpFamily) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onErrorShown: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbarEffect(state.error, snackbar, onRetry = onStart, onShown = onErrorShown)
    val title = stringResource(R.string.tool_ping)

    Scaffold(
        topBar = {
            DetailAppBar(title, onBack) {
                ResultActions(label = title, enabled = state.rows.isNotEmpty()) { PingViewModel.report(state) }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        ToolLayout(
            modifier = Modifier.padding(padding),
            controls = {
                HostInputField(
                    value = state.host,
                    onValueChange = onHostChange,
                    error = state.hostError,
                    onSubmit = onStart,
                    enabled = !state.running,
                    recentHosts = recentHosts,
                )
                PingOptions(state, onCountChange, onIntervalChange, onTimeoutChange, onSizeChange, onFamilyChange)
                RunButton(state.running, onStart, onStop, Modifier.fillMaxWidth(), enabled = state.optionsValid)
                if (state.running) {
                    LinearProgressIndicator(
                        progress = { if (state.plannedCount == 0) 0f else state.rows.size / state.plannedCount.toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            results = {
                if (state.target == null) {
                    item(key = "empty") {
                        EmptyState(
                            icon = R.drawable.ic_network_ping,
                            title = stringResource(R.string.empty_ping_title),
                            modifier = Modifier.heightIn(min = 240.dp),
                        )
                    }
                    return@ToolLayout
                }
                item(key = "summary") { PingSummaryCard(state) }
                if (state.rows.any { it.timeMs != null } || state.rows.size > 1) {
                    item(key = "chart") {
                        SectionCard(stringResource(R.string.latency_chart)) {
                            LatencyChart(state.rows.map { it.timeMs })
                        }
                    }
                }
                if (state.rows.isNotEmpty()) {
                    item(key = "replies_header") {
                        Text(
                            stringResource(R.string.replies),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
                items(state.rows.asReversed(), key = { "seq-${it.seq}" }) { row -> PingRowItem(row) }
            },
        )
    }
}

@Composable
private fun PingOptions(
    state: PingUiState,
    onCountChange: (String) -> Unit,
    onIntervalChange: (String) -> Unit,
    onTimeoutChange: (String) -> Unit,
    onSizeChange: (String) -> Unit,
    onFamilyChange: (IpFamily) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val enabled = !state.running
    Column {
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.options))
            Icon(
                painterResource(if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
                contentDescription = null,
            )
        }
        AnimatedVisibility(expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(stringResource(R.string.ping_count), state.count, onCountChange, PingUiState.COUNT_RANGE, Modifier.weight(1f), enabled)
                    NumberField(stringResource(R.string.ping_interval), state.interval, onIntervalChange, 0..60, Modifier.weight(1f), enabled, decimal = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(stringResource(R.string.ping_timeout), state.timeout, onTimeoutChange, PingUiState.TIMEOUT_RANGE, Modifier.weight(1f), enabled)
                    NumberField(stringResource(R.string.ping_size), state.size, onSizeChange, PingUiState.SIZE_RANGE, Modifier.weight(1f), enabled)
                }
                IpFamilySelector(state.family, onFamilyChange, enabled)
            }
        }
    }
}

@Composable
private fun PingSummaryCard(state: PingUiState) {
    SectionCard(title = null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HostText(state.target.orEmpty(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
            state.address?.takeIf { it != state.target }?.let {
                Text("  ")
                HostText(it, style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        state.method?.let { method ->
            Text(
                if (method == PingMethod.ICMP) stringResource(R.string.ping_method_icmp)
                else stringResource(R.string.ping_method_tcp, PingUiState.TCP_PORT),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val st = state.stats
        StatRow(
            listOf(
                stringResource(R.string.stat_sent) to st.sent.toString(),
                stringResource(R.string.stat_received) to st.received.toString(),
                stringResource(R.string.stat_loss) to stringResource(R.string.percent_value, Format.percent(st.lossPercent)),
                stringResource(R.string.stat_min) to msText(st.minMs),
                stringResource(R.string.stat_avg) to msText(st.avgMs),
                stringResource(R.string.stat_max) to msText(st.maxMs),
                stringResource(R.string.stat_jitter) to msText(st.jitterMs),
            ),
            Modifier.padding(top = 12.dp),
        )
    }
}

@Composable
private fun PingRowItem(row: PingRow) {
    val lost = row.timeMs == null
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = when {
                !lost -> stringResource(R.string.ping_reply, row.seq, stringResource(R.string.ms_value, Format.ms(row.timeMs)))
                row.reason != null -> stringResource(R.string.ping_lost_reason, row.seq, row.reason)
                else -> stringResource(R.string.ping_lost, row.seq)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (lost) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        row.ttl?.let {
            Text("ttl $it", style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun msText(v: Double?): String = if (v == null) "–" else stringResource(R.string.ms_value, Format.ms(v))
