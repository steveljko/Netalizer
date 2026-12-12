package app.netalizer.ui.screens.whois

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.netalizer.core.error.NetError
import app.netalizer.core.error.UiError
import app.netalizer.data.history.HistoryRepository
import app.netalizer.data.network.NetworkInfoRepository
import app.netalizer.tools.whois.NotFoundException
import app.netalizer.tools.whois.WhoisClient
import app.netalizer.tools.whois.WhoisQuery
import app.netalizer.tools.whois.WhoisResult
import app.netalizer.ui.navigation.Tool
import app.netalizer.ui.navigation.WhoisRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class WhoisUiState(
    val query: String = "",
    val invalid: Boolean = false,
    val running: Boolean = false,
    val result: WhoisResult? = null,
    val notFound: Boolean = false,
    val showRaw: Boolean = false,
    val error: UiError? = null,
)

@HiltViewModel
class WhoisViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val client: WhoisClient,
    private val network: NetworkInfoRepository,
    private val history: HistoryRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(WhoisUiState(query = savedStateHandle.toRoute<WhoisRoute>().host.orEmpty()))
    val state: StateFlow<WhoisUiState> = _state.asStateFlow()
    val recentHosts = history.recentHosts().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private var job: Job? = null

    fun onQueryChange(v: String) = _state.update { it.copy(query = v, invalid = false) }
    fun toggleRaw() = _state.update { it.copy(showRaw = !it.showRaw) }
    fun errorShown() = _state.update { it.copy(error = null) }

    fun lookup() {
        val q = WhoisQuery.parse(_state.value.query) ?: run { _state.update { it.copy(invalid = true) }; return }
        if (!network.isOnline()) { _state.update { it.copy(error = UiError(NetError.NO_NETWORK)) }; return }
        job?.cancel()
        _state.update { it.copy(running = true, notFound = false, result = null, error = null) }
        job = viewModelScope.launch {
            val label = _state.value.query.trim()
            if (q !is WhoisQuery.Asn) history.rememberHost(label)
            try {
                val r = client.lookup(q)
                _state.update { it.copy(result = r) }
                launch {
                    val s = r.summary
                    val summary = listOfNotNull(s.registrar ?: s.organization ?: s.name, s.expires?.let { "expires $it" }, s.range)
                        .joinToString(", ").ifEmpty { r.source }
                    history.record(Tool.WHOIS, label, summary, r.raw)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: NotFoundException) {
                _state.update { it.copy(notFound = true) }
            } catch (e: Throwable) {
                _state.update { it.copy(error = UiError.from(e)) }
            } finally {
                _state.update { it.copy(running = false) }
            }
        }
    }
}
