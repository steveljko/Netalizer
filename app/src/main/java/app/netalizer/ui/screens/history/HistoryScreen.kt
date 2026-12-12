package app.netalizer.ui.screens.history

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.netalizer.R
import app.netalizer.data.db.HistoryEntity
import app.netalizer.ui.components.DetailAppBar
import app.netalizer.ui.components.EmptyState
import app.netalizer.ui.components.ResultActions
import app.netalizer.ui.navigation.Tool
import app.netalizer.ui.theme.MonoTextStyle
import java.text.DateFormat
import java.util.Date

@Composable
fun HistoryRoute(onBack: () -> Unit, onOpenTool: (Tool, String?) -> Unit, viewModel: HistoryViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    HistoryScreen(state, onBack, onOpenTool, viewModel::setFilter, viewModel::toggle, viewModel::delete, viewModel::clearAll)
}

@Composable
fun HistoryScreen(
    state: HistoryUiState,
    onBack: () -> Unit,
    onOpenTool: (Tool, String?) -> Unit,
    onFilter: (Tool?) -> Unit,
    onToggle: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onClearAll: () -> Unit,
) {
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            DetailAppBar(stringResource(R.string.history), onBack) {
                if (state.toolsPresent.isNotEmpty()) {
                    IconButton(onClick = { confirmClear = true }, modifier = Modifier.testTag("history_clear")) {
                        Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.history_clear))
                    }
                }
            }
        },
    ) { padding ->
        if (!state.loading && state.toolsPresent.isEmpty()) {
            EmptyState(R.drawable.ic_history, stringResource(R.string.history_empty_title), modifier = Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "filters") {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(state.filter == null, { onFilter(null) }, { Text(stringResource(R.string.history_filter_all)) }, modifier = Modifier.heightIn(min = 48.dp))
                    state.toolsPresent.forEach { t ->
                        FilterChip(state.filter == t, { onFilter(t) }, { Text(stringResource(t.title)) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
            }
            items(state.entries, key = { it.id }) { e ->
                HistoryItem(e, e.id in state.expanded, { onToggle(e.id) }, { onDelete(e.id) }, onOpenTool, Modifier.widthIn(max = 840.dp).animateItem())
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.history_clear_confirm_title)) },
            text = { Text(stringResource(R.string.history_clear_confirm_body)) },
            confirmButton = { TextButton(onClick = { confirmClear = false; onClearAll() }) { Text(stringResource(R.string.history_clear)) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun HistoryItem(
    e: HistoryEntity,
    expanded: Boolean,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    onOpenTool: (Tool, String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tool = HistoryViewModel.toolOf(e)
    val date = remember(e.timestamp) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.timestamp)) }
    val expandedLabel = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    Card(
        modifier.fillMaxWidth().animateContentSize(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle).semantics { stateDescription = expandedLabel }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (tool != null) Icon(painterResource(tool.icon), null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(e.target, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(e.summary, style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded) 4 else 1)
                Text(
                    (tool?.let { stringResource(it.title) + " · " } ?: "") + date,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(painterResource(if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more), null)
        }
        if (expanded) {
            SelectionContainer {
                Text(
                    e.details,
                    style = MonoTextStyle,
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                )
            }
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (tool != null) {
                    TextButton(onClick = { onOpenTool(tool, if (tool.acceptsHost) HistoryViewModel.hostOf(e) else null) }) {
                        Text(stringResource(R.string.history_open, stringResource(tool.title)))
                    }
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                    ResultActions(e.target) { e.details }
                    IconButton(onClick = onDelete) { Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.history_delete)) }
                }
            }
        }
    }
}
