package app.netalizer.ui.screens.whois

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.netalizer.R
import app.netalizer.tools.whois.WhoisProtocol
import app.netalizer.tools.whois.WhoisResult
import app.netalizer.ui.components.DetailAppBar
import app.netalizer.ui.components.EmptyState
import app.netalizer.ui.components.ErrorSnackbarEffect
import app.netalizer.ui.components.InfoRow
import app.netalizer.ui.components.ResultActions
import app.netalizer.ui.components.SectionCard
import app.netalizer.ui.components.SubmitButton
import app.netalizer.ui.components.ToolLayout
import app.netalizer.ui.theme.MonoTextStyle
import androidx.compose.foundation.horizontalScroll as hScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.SuggestionChip

@Composable
fun WhoisRoute(onBack: () -> Unit, viewModel: WhoisViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val recent by viewModel.recentHosts.collectAsStateWithLifecycle()
    WhoisScreen(state, recent, onBack, viewModel::onQueryChange, viewModel::lookup, viewModel::toggleRaw, viewModel::errorShown)
}

@Composable
fun WhoisScreen(
    state: WhoisUiState,
    recentHosts: List<String>,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onLookup: () -> Unit,
    onToggleRaw: () -> Unit,
    onErrorShown: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbarEffect(state.error, snackbar, onRetry = onLookup, onShown = onErrorShown)
    val title = stringResource(R.string.tool_whois)
    Scaffold(
        topBar = { DetailAppBar(title, onBack) { ResultActions(title, enabled = state.result != null) { state.result?.raw.orEmpty() } } },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        ToolLayout(
            modifier = Modifier.padding(padding),
            controls = {
                val focus = LocalFocusManager.current
                val err = if (state.invalid) stringResource(R.string.whois_invalid) else null
                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    label = { Text(stringResource(R.string.whois_query_label)) },
                    placeholder = { Text(stringResource(R.string.whois_query_hint)) },
                    isError = err != null,
                    supportingText = err?.let { { Text(it) } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Search, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); onLookup() }),
                    modifier = Modifier.fillMaxWidth().testTag("host_input").semantics { if (err != null) error(err) },
                )
                val suggestions = recentHosts.filter { it != state.query }.take(6)
                if (suggestions.isNotEmpty()) {
                    Row(Modifier.hScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        suggestions.forEach { h -> SuggestionChip(onClick = { onQueryChange(h) }, label = { Text(h) }) }
                    }
                }
                SubmitButton(stringResource(R.string.whois_lookup), onLookup, Modifier.fillMaxWidth(), enabled = !state.running)
                if (state.running) LinearProgressIndicator(Modifier.fillMaxWidth())
            },
            results = {
                val result = state.result
                when {
                    state.notFound -> item(key = "nf") {
                        EmptyState(R.drawable.ic_travel_explore, stringResource(R.string.whois_not_found), state.query, Modifier.heightIn(min = 240.dp))
                    }
                    result == null -> item(key = "empty") {
                        EmptyState(R.drawable.ic_travel_explore, stringResource(R.string.empty_whois_title), modifier = Modifier.heightIn(min = 240.dp))
                    }
                    else -> {
                        item(key = "summary") { SummaryCard(result) }
                        item(key = "raw") {
                            SectionCard(stringResource(R.string.whois_raw), actions = {
                                TextButton(onClick = onToggleRaw) {
                                    Text(stringResource(if (state.showRaw) R.string.whois_hide_raw else R.string.whois_show_raw))
                                }
                            }) {
                                if (state.showRaw) {
                                    SelectionContainer {
                                        Text(result.raw, style = MonoTextStyle, modifier = Modifier.horizontalScroll(rememberScrollState()))
                                    }
                                }
                            }
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun SummaryCard(r: WhoisResult) {
    val s = r.summary
    SectionCard(stringResource(R.string.whois_summary)) {
        InfoRow(
            stringResource(R.string.whois_source),
            if (r.protocol == WhoisProtocol.RDAP) stringResource(R.string.whois_via_rdap, r.source) else stringResource(R.string.whois_via_whois, r.source),
        )
        s.name?.let { InfoRow(stringResource(R.string.whois_name), it) }
        s.handle?.let { InfoRow(stringResource(R.string.whois_handle), it, mono = true) }
        s.registrar?.let { InfoRow(stringResource(R.string.whois_registrar), it) }
        s.registrant?.let { InfoRow(stringResource(R.string.whois_registrant), it) }
        s.organization?.takeIf { it != s.registrant }?.let { InfoRow(stringResource(R.string.whois_org), it) }
        s.created?.let { InfoRow(stringResource(R.string.whois_created), it) }
        s.updated?.let { InfoRow(stringResource(R.string.whois_updated), it) }
        s.expires?.let { InfoRow(stringResource(R.string.whois_expires), it) }
        if (s.status.isNotEmpty()) InfoRow(stringResource(R.string.whois_status), s.status.joinToString("\n"))
        s.nameservers.forEach { InfoRow(stringResource(R.string.whois_nameservers), it, isHost = true, mono = true) }
        s.range?.let { InfoRow(stringResource(R.string.whois_range), it, mono = true) }
        if (s.cidr.isNotEmpty()) InfoRow(stringResource(R.string.whois_cidr), s.cidr.joinToString("\n"), mono = true)
        s.country?.let { InfoRow(stringResource(R.string.whois_country), it) }
        s.abuseEmail?.let { InfoRow(stringResource(R.string.whois_abuse), it) }
    }
}
