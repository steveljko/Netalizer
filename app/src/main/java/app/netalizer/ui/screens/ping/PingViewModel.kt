package app.netalizer.ui.screens.ping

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
import app.netalizer.tools.ping.PingEvent
import app.netalizer.tools.ping.PingMethod
import app.netalizer.tools.ping.PingOptions
import app.netalizer.tools.ping.PingRunner
import app.netalizer.tools.ping.PingStats
import app.netalizer.ui.navigation.PingRoute
import app.netalizer.ui.navigation.Tool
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

data class PingRow(val seq: Int, val timeMs: Double?, val from: String?, val ttl: Int?, val reason: String?)

data class PingUiState(
    val host: String = "",
    val hostError: HostError? = null,
    val count: String = "10",
    val interval: String = "1",
    val timeout: String = "2",
    val size: String = "56",
    val family: IpFamily = IpFamily.AUTO,
    val running: Boolean = false,
    val target: String? = null,
    val address: String? = null,
    val method: PingMethod? = null,
    val rows: List<PingRow> = emptyList(),
    val stats: PingStats = PingStats.Empty,
    val plannedCount: Int = 0,
    val error: UiError? = null,
) {
    val optionsValid: Boolean
        get() = count.toIntOrNull() in COUNT_RANGE && interval.toDoubleOrNull()?.let { it in 0.2..60.0 } == true &&
            timeout.toIntOrNull() in TIMEOUT_RANGE && size.toIntOrNull() in SIZE_RANGE

    companion object {
        val COUNT_RANGE = 1..1000
        val TIMEOUT_RANGE = 1..30
        val SIZE_RANGE = 0..65000
        const val TCP_PORT = 443
    }
}

@HiltViewModel
class PingViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val runner: PingRunner,
    private val network: NetworkInfoRepository,
    private val history: HistoryRepository,
    settings: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(PingUiState(host = savedStateHandle.toRoute<PingRoute>().host.orEmpty()))
    val state: StateFlow<PingUiState> = _state.asStateFlow()

    val recentHosts = history.recentHosts().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var job: Job? = null

    init {
        viewModelScope.launch {
            val s = settings.settings.first()
            _state.update { it.copy(count = s.pingCount.toString(), timeout = s.pingTimeoutSeconds.toString()) }
        }
    }

    fun onHostChange(v: String) = _state.update { it.copy(host = v, hostError = null) }
    fun onCountChange(v: String) = _state.update { it.copy(count = v) }
    fun onIntervalChange(v: String) = _state.update { it.copy(interval = v) }
    fun onTimeoutChange(v: String) = _state.update { it.copy(timeout = v) }
    fun onSizeChange(v: String) = _state.update { it.copy(size = v) }
    fun onFamilyChange(v: IpFamily) = _state.update { it.copy(family = v) }
    fun errorShown() = _state.update { it.copy(error = null) }

    fun start() {
        val s = _state.value
        if (s.running) return
        val validation = InputValidator.validateHost(s.host)
        if (validation is HostValidation.Invalid) {
            _state.update { it.copy(hostError = validation.error) }
            return
        }
        if (!s.optionsValid) return
        if (!network.isOnline()) {
            _state.update { it.copy(error = UiError(NetError.NO_NETWORK)) }
            return
        }
        val host = (validation as HostValidation.Valid).host
        val options = PingOptions(
            count = s.count.toInt(),
            intervalSeconds = s.interval.toDouble(),
            timeoutSeconds = s.timeout.toInt(),
            packetSize = s.size.toInt(),
            family = s.family,
            tcpPort = PingUiState.TCP_PORT,
        )
        _state.update {
            it.copy(
                host = host, running = true, rows = emptyList(), stats = PingStats.Empty, target = host,
                address = null, method = null, plannedCount = options.count, error = null,
            )
        }
        job = viewModelScope.launch {
            history.rememberHost(host)
            try {
                runner.ping(host, options).collect { event -> onEvent(event) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(error = UiError.from(e)) }
            } finally {
                _state.update { it.copy(running = false) }
                saveToHistory()
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private fun onEvent(event: PingEvent) = _state.update { s ->
        when (event) {
            is PingEvent.Started -> s.copy(address = event.address, method = event.method)
            is PingEvent.Reply -> s.withRow(PingRow(event.seq, event.timeMs, event.from, event.ttl, null))
            is PingEvent.Lost -> s.withRow(PingRow(event.seq, null, null, null, event.reason))
            is PingEvent.Finished -> s.copy(stats = event.stats)
        }
    }

    private fun PingUiState.withRow(row: PingRow): PingUiState {
        val rows = rows + row
        return copy(rows = rows, stats = PingStats.of(rows.size, rows.mapNotNull { it.timeMs }))
    }

    private fun saveToHistory() {
        val s = _state.value
        val target = s.target ?: return
        if (s.rows.isEmpty()) return
        viewModelScope.launch {
            history.record(Tool.PING, target, summary(s), report(s))
        }
    }

    companion object {
        fun summary(s: PingUiState): String = with(s.stats) {
            "$received/$sent received, ${Format.percent(lossPercent)}% loss, avg ${Format.ms(avgMs)} ms"
        }

        fun report(s: PingUiState): String = buildString {
            val method = if (s.method == PingMethod.TCP) "TCP connect to port ${PingUiState.TCP_PORT}" else "ICMP"
            appendLine("PING ${s.target} (${s.address ?: "?"}) via $method")
            s.rows.forEach { r ->
                if (r.timeMs != null) {
                    appendLine("seq=${r.seq} from ${r.from}${r.ttl?.let { " ttl=$it" } ?: ""} time=${Format.ms(r.timeMs)} ms")
                } else {
                    appendLine("seq=${r.seq} ${r.reason ?: "no reply"}")
                }
            }
            with(s.stats) {
                appendLine("--- ${s.target} statistics ---")
                appendLine("$sent sent, $received received, ${Format.percent(lossPercent)}% loss")
                appendLine("min/avg/max/jitter = ${Format.ms(minMs)}/${Format.ms(avgMs)}/${Format.ms(maxMs)}/${Format.ms(jitterMs)} ms")
            }
        }
    }
}
