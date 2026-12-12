package app.netalizer.ui.screens.speedtest

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.netalizer.R
import app.netalizer.core.Format
import app.netalizer.data.db.SpeedTestEntity
import app.netalizer.tools.speedtest.SpeedPhase
import app.netalizer.ui.components.DetailAppBar
import app.netalizer.ui.components.ErrorSnackbarEffect
import app.netalizer.ui.components.ResultActions
import app.netalizer.ui.components.RunButton
import app.netalizer.ui.components.SectionCard
import app.netalizer.ui.components.StatRow
import app.netalizer.ui.components.ToolLayout
import java.text.DateFormat
import java.util.Date

@Composable
fun SpeedTestRoute(onBack: () -> Unit, viewModel: SpeedTestViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val past by viewModel.past.collectAsStateWithLifecycle()
    SpeedTestScreen(state, past, onBack, viewModel::start, viewModel::stop, viewModel::delete, viewModel::clearPast, viewModel::errorShown)
}

@Composable
fun SpeedTestScreen(
    state: SpeedTestUiState,
    past: List<SpeedTestEntity>,
    onBack: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onDelete: (Long) -> Unit,
    onClearPast: () -> Unit,
    onErrorShown: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbarEffect(state.error, snackbar, onRetry = onStart, onShown = onErrorShown)
    val title = stringResource(R.string.tool_speed_test)
    Scaffold(
        topBar = { DetailAppBar(title, onBack) { ResultActions(title, enabled = state.finished) { SpeedTestViewModel.report(state) } } },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        ToolLayout(
            modifier = Modifier.padding(padding),
            controls = {
                val caption = when (state.phase) {
                    SpeedPhase.LATENCY -> stringResource(R.string.speed_phase_latency)
                    SpeedPhase.DOWNLOAD -> stringResource(R.string.speed_phase_download)
                    SpeedPhase.UPLOAD -> stringResource(R.string.speed_phase_upload)
                    null -> stringResource(if (state.finished) R.string.speed_done else R.string.speed_idle)
                }
                // After the test, rest the needle on the download result.
                val gaugeMbps = if (state.finished) state.downloadMbps ?: 0.0 else if (state.phase == SpeedPhase.LATENCY) 0.0 else state.liveMbps
                val value = Format.mbps(gaugeMbps)
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    SpeedGauge(gaugeMbps, value, stringResource(R.string.speed_unit), caption, stringResource(R.string.speed_gauge_desc, caption, value))
                }
                if (state.running) LinearProgressIndicator(progress = { state.phaseFraction }, modifier = Modifier.fillMaxWidth())
                SectionCard(null) {
                    StatRow(
                        listOf(
                            stringResource(R.string.speed_download) to stringResource(R.string.speed_value_mbps, Format.mbps(state.downloadMbps)),
                            stringResource(R.string.speed_upload) to stringResource(R.string.speed_value_mbps, Format.mbps(state.uploadMbps)),
                            stringResource(R.string.speed_ping) to stringResource(R.string.ms_value, Format.ms(state.pingMs)),
                            stringResource(R.string.speed_jitter) to stringResource(R.string.ms_value, Format.ms(state.jitterMs)),
                        ),
                    )
                    if (state.hasResult || state.running) {
                        Text(
                            state.server?.let { stringResource(R.string.speed_server, it) } ?: stringResource(R.string.speed_server_unknown),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        Text(
                            stringResource(R.string.speed_data_used, (state.bytesUsed / 1_000_000).toInt()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (state.metered) {
                    Text(stringResource(R.string.speed_metered_warning), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                RunButton(state.running, onStart, onStop, Modifier.fillMaxWidth())
            },
            results = {
                item(key = "past-h") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.speed_history), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        if (past.isNotEmpty()) TextButton(onClick = onClearPast) { Text(stringResource(R.string.speed_clear)) }
                    }
                }
                if (past.isEmpty()) {
                    item(key = "past-empty") {
                        Text(stringResource(R.string.speed_history_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(past, key = { it.id }) { PastRow(it, onDelete) }
            },
        )
    }
}

@Composable
private fun PastRow(e: SpeedTestEntity, onDelete: (Long) -> Unit) {
    val date = remember(e.timestamp) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.timestamp)) }
    val desc = stringResource(R.string.speed_item_desc, date, Format.mbps(e.downloadMbps), Format.mbps(e.uploadMbps), Format.ms(e.pingMs))
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = desc }) {
            Text(date + (e.networkType?.let { " · ${it.lowercase().replaceFirstChar(Char::uppercase)}" } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("↓ ${Format.mbps(e.downloadMbps)}", style = MaterialTheme.typography.titleMedium)
                Text("↑ ${Format.mbps(e.uploadMbps)}", style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.ms_value, Format.ms(e.pingMs)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.align(Alignment.CenterVertically))
            }
        }
        IconButton(onClick = { onDelete(e.id) }) {
            Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.speed_delete_desc, date))
        }
    }
}
