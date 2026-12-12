package app.netalizer.ui.screens.traceroute

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.netalizer.core.Format
import app.netalizer.core.error.NetError
import app.netalizer.core.error.UiError
import app.netalizer.core.validation.HostError
import app.netalizer.core.validation.HostValidation
import app.netalizer.core.validation.InputValidator
import app.netalizer.data.history.HistoryRepository
import app.netalizer.data.network.NetworkInfoRepository
import app.netalizer.data.settings.SettingsRepository
import app.netalizer.tools.ping.IpFamily
import app.netalizer.tools.traceroute.Hop
import app.netalizer.tools.traceroute.HopStatus
import app.netalizer.tools.traceroute.TraceEvent
import app.netalizer.tools.traceroute.TraceOptions
import app.netalizer.tools.traceroute.TracerouteRunner
import app.netalizer.ui.navigation.Tool
import app.netalizer.ui.navigation.TracerouteRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TracerouteUiState(
    val host: String = "",
    val hostError: HostError? = null,
    val maxHops: String = "30",
    val timeout: String = "2",
    val family: IpFamily = IpFamily.AUTO,
    val running: Boolean = false,
    val target: String? = null,
    val address: String? = null,
    val hops: List<Hop> = emptyList(),
    val reached: Boolean? = null,
    val error: UiError? = null,
) {
    val optionsValid get() = maxHops.toIntOrNull() in HOPS_RANGE && timeout.toIntOrNull() in TIMEOUT_RANGE

    companion object {
        val HOPS_RANGE = 1..64
        val TIMEOUT_RANGE = 1..10
    }
}

@HiltViewModel
class TracerouteViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val runner: TracerouteRunner,
    private val network: NetworkInfoRepository,
    private val history: HistoryRepository,
    settings: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(TracerouteUiState(host = savedStateHandle.toRoute<TracerouteRoute>().host.orEmpty()))
    val state: StateFlow<TracerouteUiState> = _state.asStateFlow()
    val recentHosts = history.recentHosts().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private var job: Job? = null

    init {
        viewModelScope.launch {
            val timeout = settings.settings.first().pingTimeoutSeconds.coerceIn(TracerouteUiState.TIMEOUT_RANGE)
            _state.update { it.copy(timeout = timeout.toString()) }
        }
    }

    fun onHostChange(v: String) = _state.update { it.copy(host = v, hostError = null) }
    fun onMaxHopsChange(v: String) = _state.update { it.copy(maxHops = v) }
    fun onTimeoutChange(v: String) = _state.update { it.copy(timeout = v) }
    fun onFamilyChange(v: IpFamily) = _state.update { it.copy(family = v) }
    fun errorShown() = _state.update { it.copy(error = null) }

    fun start() {
        val s = _state.value
        if (s.running) return
        val validation = InputValidator.validateHost(s.host)
        if (validation is HostValidation.Invalid) {
            _state.update { it.copy(hostError = validation.error) }; return
        }
        if (!s.optionsValid) return
        if (!network.isOnline()) {
            _state.update { it.copy(error = UiError(NetError.NO_NETWORK)) }; return
        }
        val host = (validation as HostValidation.Valid).host
        val options = TraceOptions(maxHops = s.maxHops.toInt(), timeoutSeconds = s.timeout.toInt(), family = s.family)
        _state.update { it.copy(host = host, running = true, target = host, address = null, hops = emptyList(), reached = null, error = null) }
        job = viewModelScope.launch {
            history.rememberHost(host)
            try {
                runner.trace(host, options).collect { e ->
                    _state.update { st ->
                        when (e) {
                            is TraceEvent.Started -> st.copy(address = e.address)
                            is TraceEvent.HopUpdated -> st.copy(hops = st.hops.merge(e.hop))
                            is TraceEvent.Finished -> st.copy(
                                reached = e.reached,
                                hops = st.hops.filter { it.number <= e.hops },
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(error = UiError.from(e)) }
            } finally {
                _state.update { it.copy(running = false) }
                val done = _state.value
                if (done.hops.isNotEmpty()) {
                    launch { history.record(Tool.TRACEROUTE, host, summary(done), report(done)) }
                }
            }
        }
    }

    fun stop() {
        job?.cancel(); job = null
    }

    companion object {
        /** Keeps hops sorted; a hostname update never downgrades an already-known result. */
        internal fun List<Hop>.merge(hop: Hop): List<Hop> {
            val existing = firstOrNull { it.number == hop.number }
            val merged = when {
                existing == null -> hop
                hop.status == HopStatus.PENDING && existing.status != HopStatus.PENDING -> existing
                else -> hop.copy(hostname = hop.hostname ?: existing.hostname.takeIf { existing.address == hop.address })
            }
            return (filter { it.number != hop.number } + merged).sortedBy { it.number }
        }

        fun summary(s: TracerouteUiState): String =
            if (s.reached == true) "Reached in ${s.hops.size} hops" else "${s.hops.size} hops, destination not reached"

        fun report(s: TracerouteUiState): String = buildString {
            appendLine("traceroute to ${s.target} (${s.address ?: "?"})")
            s.hops.forEach { h ->
                val line = when (h.status) {
                    HopStatus.TIMEOUT -> "*"
                    HopStatus.PENDING -> "…"
                    else -> buildString {
                        append(h.address ?: "?")
                        h.hostname?.let { append(" ($it)") }
                        h.rttMs?.let { append("  ${if (h.rttApproximate) "≈" else ""}${Format.ms(it)} ms") }
                        if (h.status == HopStatus.UNREACHABLE) append("  !unreachable")
                    }
                }
                appendLine("%2d  %s".format(h.number, line))
            }
        }
    }
}
