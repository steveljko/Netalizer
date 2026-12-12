package app.netalizer.ui.screens.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.netalizer.data.db.HistoryEntity
import app.netalizer.data.history.HistoryRepository
import app.netalizer.ui.navigation.Tool
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HistoryUiState(
    val loading: Boolean = true,
    val entries: List<HistoryEntity> = emptyList(),
    val toolsPresent: List<Tool> = emptyList(),
    val filter: Tool? = null,
    val expanded: Set<Long> = emptySet(),
)

@HiltViewModel
class HistoryViewModel @Inject constructor(private val history: HistoryRepository) : ViewModel() {
    private val filter = MutableStateFlow<Tool?>(null)
    private val expanded = MutableStateFlow<Set<Long>>(emptySet())

    val state: StateFlow<HistoryUiState> = combine(history.entries, filter, expanded) { all, f, ex ->
        val present = Tool.entries.filter { t -> all.any { it.tool == t.name } }
        val effective = f?.takeIf { it in present }
        HistoryUiState(false, all.filter { effective == null || it.tool == effective.name }, present, effective, ex)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUiState())

    fun setFilter(t: Tool?) { filter.value = t }
    fun toggle(id: Long) = expanded.update { if (id in it) it - id else it + id }
    fun delete(id: Long) { viewModelScope.launch { history.delete(id) } }
    fun clearAll() {
        viewModelScope.launch {
            history.clearAll()
            history.clearSpeedTests()
        }
    }

    companion object {
        /** The host to re-open a tool with (DNS stores "name TYPE"). */
        fun hostOf(e: HistoryEntity): String = e.target.substringBefore(' ')
        fun toolOf(e: HistoryEntity): Tool? = Tool.entries.firstOrNull { it.name == e.tool }
    }
}
