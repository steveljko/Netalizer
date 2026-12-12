package app.netalizer.ui.screens.dns

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.netalizer.R
import app.netalizer.tools.dns.DnsRecord
import app.netalizer.tools.dns.DnsRecordType
import app.netalizer.tools.dns.ResolverChoice
import app.netalizer.ui.components.DetailAppBar
import app.netalizer.ui.components.EmptyState
import app.netalizer.ui.components.ErrorSnackbarEffect
import app.netalizer.ui.components.HostInputField
import app.netalizer.ui.components.HostText
import app.netalizer.ui.components.ResultActions
import app.netalizer.ui.components.SectionCard
import app.netalizer.ui.components.SubmitButton
import app.netalizer.ui.components.ToolLayout
import app.netalizer.ui.theme.MonoTextStyle

@Composable
fun DnsRoute(onBack: () -> Unit, viewModel: DnsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val recent by viewModel.recentHosts.collectAsStateWithLifecycle()
    DnsScreen(
        state, recent, onBack, viewModel::onNameChange, viewModel::onTypeChange, viewModel::onResolverChange,
        viewModel::onCustomResolverChange, viewModel::lookup, viewModel::errorShown,
    )
}

@Composable
fun DnsScreen(
    state: DnsUiState,
    recentHosts: List<String>,
    onBack: () -> Unit,
    onNameChange: (String) -> Unit,
    onTypeChange: (DnsRecordType) -> Unit,
    onResolverChange: (ResolverChoice) -> Unit,
    onCustomResolverChange: (String) -> Unit,
    onLookup: () -> Unit,
    onErrorShown: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbarEffect(state.error, snackbar, onRetry = onLookup, onShown = onErrorShown)
    val title = stringResource(R.string.tool_dns)
    Scaffold(
        topBar = { DetailAppBar(title, onBack) { ResultActions(title, enabled = state.result != null) { state.result?.raw.orEmpty() } } },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        ToolLayout(
            modifier = Modifier.padding(padding),
            controls = {
                HostInputField(state.name, onNameChange, state.nameError, onLookup, recentHosts = recentHosts, label = stringResource(R.string.dns_name_label))
                Text(stringResource(R.string.dns_type), style = MaterialTheme.typography.labelLarge)
                // One swipeable row, like the resolver chips below.
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("dns_types"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DnsRecordType.entries.forEach { t ->
                        FilterChip(state.type == t, { onTypeChange(t) }, { Text(t.name) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
                Text(stringResource(R.string.dns_resolver), style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ResolverChoice.entries.forEach { r ->
                        val label = when (r) {
                            ResolverChoice.SYSTEM -> state.systemResolver?.let { stringResource(R.string.dns_resolver_system, it) }
                                ?: stringResource(R.string.dns_resolver_system_none)
                            ResolverChoice.CUSTOM -> stringResource(R.string.dns_resolver_custom)
                            else -> r.label
                        }
                        FilterChip(state.resolver == r, { onResolverChange(r) }, { Text(label) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
                if (state.resolver == ResolverChoice.CUSTOM) {
                    OutlinedTextField(
                        value = state.customResolver,
                        onValueChange = onCustomResolverChange,
                        label = { Text(stringResource(R.string.dns_custom_label)) },
                        isError = state.customResolverInvalid,
                        supportingText = if (state.customResolverInvalid) { { Text(stringResource(R.string.dns_custom_error)) } } else null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                SubmitButton(stringResource(R.string.dns_lookup), onLookup, Modifier.fillMaxWidth(), enabled = !state.running)
                if (state.running) LinearProgressIndicator(Modifier.fillMaxWidth())
            },
            results = {
                val result = state.result
                if (result == null) {
                    item(key = "empty") {
                        EmptyState(R.drawable.ic_dns, stringResource(R.string.empty_dns_title), modifier = Modifier.heightIn(min = 240.dp))
                    }
                    return@ToolLayout
                }
                item(key = "status") {
                    SectionCard(null) {
                        Text(result.query, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.dns_status, result.rcode, result.queryTimeMs, result.server) + " · " + result.flags,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                for (section in listOf("ANSWER" to R.string.dns_answer, "AUTHORITY" to R.string.dns_authority, "ADDITIONAL" to R.string.dns_additional)) {
                    val records = result.records.filter { it.section == section.first }
                    if (records.isEmpty() && section.first != "ANSWER") continue
                    item(key = "h-${section.first}") {
                        Text(stringResource(section.second), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    }
                    if (records.isEmpty()) {
                        item(key = "none") { Text(stringResource(R.string.dns_no_records, result.type.name), style = MaterialTheme.typography.bodyMedium) }
                    }
                    items(records.withIndex().toList(), key = { "${section.first}-${it.index}" }) { (_, r) -> RecordRow(r) }
                }
                item(key = "raw") {
                    SectionCard(stringResource(R.string.dns_raw)) {
                        SelectionContainer {
                            Text(result.raw, style = MonoTextStyle, modifier = Modifier.horizontalScroll(rememberScrollState()))
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun RecordRow(r: DnsRecord) {
    val desc = stringResource(R.string.dns_record_desc, r.type, r.ttl.toString(), r.data)
    SectionCard(null, Modifier.semantics(mergeDescendants = true) { contentDescription = desc }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
                Text(r.type, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
            }
            Text("  " + r.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1)
            Text(stringResource(R.string.dns_ttl, r.ttl.toString()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.padding(top = 6.dp)) {
            if (r.target != null) {
                // Show the full data (e.g. "10 mx.example.com.") but make the host itself actionable.
                if (r.data.trimEnd('.') != r.target) Text(r.data, style = MonoTextStyle)
                HostText(r.target, style = MonoTextStyle, maxLines = 3)
            } else {
                SelectionContainer { Text(r.data, style = MonoTextStyle) }
            }
        }
    }
}
