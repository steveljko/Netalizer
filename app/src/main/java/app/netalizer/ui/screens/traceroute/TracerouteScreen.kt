package app.netalizer.ui.screens.traceroute

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.netalizer.R
import app.netalizer.core.Format
import app.netalizer.tools.ping.IpFamily
import app.netalizer.tools.traceroute.Hop
import app.netalizer.tools.traceroute.HopStatus
import app.netalizer.ui.components.DetailAppBar
import app.netalizer.ui.components.EmptyState
import app.netalizer.ui.components.ErrorSnackbarEffect
import app.netalizer.ui.components.HostInputField
import app.netalizer.ui.components.HostText
import app.netalizer.ui.components.IpFamilySelector
import app.netalizer.ui.components.NumberField
import app.netalizer.ui.components.ResultActions
import app.netalizer.ui.components.RunButton
import app.netalizer.ui.components.SectionCard
import app.netalizer.ui.components.ToolLayout
import app.netalizer.ui.theme.MonoTextStyle
import app.netalizer.ui.theme.NetalizerTheme

@Composable
fun TracerouteRoute(onBack: () -> Unit, viewModel: TracerouteViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val recent by viewModel.recentHosts.collectAsStateWithLifecycle()
    TracerouteScreen(
        state, recent, onBack,
        viewModel::onHostChange, viewModel::onMaxHopsChange, viewModel::onTimeoutChange, viewModel::onFamilyChange,
        viewModel::start, viewModel::stop, viewModel::errorShown,
    )
}

@Composable
fun TracerouteScreen(
    state: TracerouteUiState,
    recentHosts: List<String>,
    onBack: () -> Unit,
    onHostChange: (String) -> Unit,
    onMaxHopsChange: (String) -> Unit,
    onTimeoutChange: (String) -> Unit,
    onFamilyChange: (IpFamily) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onErrorShown: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbarEffect(state.error, snackbar, onRetry = onStart, onShown = onErrorShown)
    val title = stringResource(R.string.tool_traceroute)
    Scaffold(
        topBar = {
            DetailAppBar(title, onBack) {
                ResultActions(title, enabled = state.hops.isNotEmpty()) { TracerouteViewModel.report(state) }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        ToolLayout(
            modifier = Modifier.padding(padding),
            controls = {
                HostInputField(state.host, onHostChange, state.hostError, onStart, enabled = !state.running, recentHosts = recentHosts)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(stringResource(R.string.trace_max_hops), state.maxHops, onMaxHopsChange, TracerouteUiState.HOPS_RANGE, Modifier.weight(1f), !state.running)
                    NumberField(stringResource(R.string.ping_timeout), state.timeout, onTimeoutChange, TracerouteUiState.TIMEOUT_RANGE, Modifier.weight(1f), !state.running)
                }
                IpFamilySelector(state.family, onFamilyChange, !state.running)
                RunButton(state.running, onStart, onStop, Modifier.fillMaxWidth(), enabled = state.optionsValid)
                if (state.running) LinearProgressIndicator(Modifier.fillMaxWidth())
            },
            results = {
                if (state.target == null) {
                    item(key = "empty") {
                        EmptyState(
                            R.drawable.ic_route, stringResource(R.string.empty_trace_title),
                            modifier = Modifier.heightIn(min = 240.dp),
                        )
                    }
                    return@ToolLayout
                }
                item(key = "summary") {
                    SectionCard(null) {
                        HostText(state.target, style = MaterialTheme.typography.titleMedium)
                        state.address?.let { HostText(it, style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        state.reached?.let { reached ->
                            Text(
                                if (reached) stringResource(R.string.trace_reached, state.target, state.hops.size)
                                else stringResource(R.string.trace_not_reached, state.hops.size),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
                items(state.hops, key = { "hop-${it.number}" }) { hop -> HopRow(hop) }
            },
        )
    }
}

@Composable
private fun HopRow(hop: Hop) {
    val statusText = when (hop.status) {
        HopStatus.PENDING -> stringResource(R.string.trace_pending)
        HopStatus.TIMEOUT -> stringResource(R.string.trace_timeout)
        HopStatus.UNREACHABLE -> stringResource(R.string.trace_unreachable)
        else -> hop.address.orEmpty()
    }
    val rtt = hop.rttMs?.let {
        if (hop.rttApproximate) stringResource(R.string.trace_rtt_approx, Format.ms(it))
        else stringResource(R.string.ms_value, Format.ms(it))
    }
    val description = stringResource(
        R.string.trace_hop_desc, hop.number,
        listOfNotNull(statusText, hop.hostname, rtt).joinToString(", "),
    )
    val good = NetalizerTheme.statusColors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = CircleShape,
            color = if (hop.status == HopStatus.DESTINATION) good.goodContainer else MaterialTheme.colorScheme.secondaryContainer,
            contentColor = if (hop.status == HopStatus.DESTINATION) good.onGoodContainer else MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(36.dp),
        ) {
            Box(contentAlignment = Alignment.Center) { Text(hop.number.toString(), style = MaterialTheme.typography.labelLarge) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            if (hop.address != null && hop.status != HopStatus.TIMEOUT) {
                HostText(hop.address, style = MonoTextStyle)
            } else {
                Text(statusText, style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            hop.hostname?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        when {
            hop.status == HopStatus.PENDING -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            rtt != null -> Text(rtt, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
