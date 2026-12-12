package app.netalizer.ui.screens.portscan

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.netalizer.core.error.NetError
import app.netalizer.core.error.UiError
import app.netalizer.core.validation.HostError
import app.netalizer.core.validation.HostValidation
import app.netalizer.core.validation.InputValidator
import app.netalizer.core.validation.PortError
import app.netalizer.core.validation.PortsValidation
import app.netalizer.data.history.HistoryRepository
import app.netalizer.data.network.NetworkInfoRepository
import app.netalizer.data.settings.SettingsRepository
import app.netalizer.di.IoDispatcher
import app.netalizer.tools.ping.IpFamily
import app.netalizer.tools.ping.PingRunner
import app.netalizer.tools.portscan.PortPreset
import app.netalizer.tools.portscan.PortPresets
import app.netalizer.tools.portscan.PortResult
import app.netalizer.tools.portscan.PortScanner
import app.netalizer.tools.portscan.PortServices
import app.netalizer.tools.portscan.PortState
import app.netalizer.ui.navigation.PortScanRoute
import app.netalizer.ui.navigation.Tool
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class PortScanUiState(
    val host: String = "",
    val hostError: HostError? = null,
    val preset: PortPreset = PortPreset.COMMON,
    val customPorts: String = "1-1024",
    val customError: PortError? = null,
    val customErrorToken: String? = null,
    val concurrency: String = "128",
    val timeoutMs: String = "1000",
    val running: Boolean = false,
    val target: String? = null,
    val address: String? = null,
    val total: Int = 0,
    val done: Int = 0,
    val results: List<PortResult> = emptyList(),
    val openCount: Int = 0,
    val closedCount: Int = 0,
    val filteredCount: Int = 0,
    val shownStates: Set<PortState> = setOf(PortState.OPEN),
    val elapsedMs: Long = 0,
    val error: UiError? = null,
) {
    val optionsValid get() = concurrency.toIntOrNull() in CONCURRENCY_RANGE && timeoutMs.toIntOrNull() in TIMEOUT_RANGE
    val visibleResults get() = results.filter { it.state in shownStates }.sortedBy { it.port }

    companion object {
        val CONCURRENCY_RANGE = 1..1024
        val TIMEOUT_RANGE = 100..10_000
    }
}

@HiltViewModel
class PortScanViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val scanner: PortScanner,
    private val pingRunner: PingRunner,
    private val network: NetworkInfoRepository,
    private val history: HistoryRepository,
    settings: SettingsRepository,
    @ApplicationContext context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ViewModel() {

    private val _state = MutableStateFlow(PortScanUiState(host = savedStateHandle.toRoute<PortScanRoute>().host.orEmpty()))
    val state: StateFlow<PortScanUiState> = _state.asStateFlow()
    val recentHosts = history.recentHosts().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private var job: Job? = null

    init {
        viewModelScope.launch {
            _state.update { it.copy(concurrency = settings.settings.first().portScanConcurrency.toString()) }
        }
        viewModelScope.launch(io) { PortServices.load(context) }
    }

    fun onHostChange(v: String) = _state.update { it.copy(host = v, hostError = null) }
    fun onPresetChange(p: PortPreset) = _state.update { it.copy(preset = p) }
    fun onCustomPortsChange(v: String) = _state.update { it.copy(customPorts = v, customError = null, customErrorToken = null) }
    fun onConcurrencyChange(v: String) = _state.update { it.copy(concurrency = v) }
    fun onTimeoutChange(v: String) = _state.update { it.copy(timeoutMs = v) }
    fun toggleShown(s: PortState) = _state.update {
        it.copy(shownStates = if (s in it.shownStates) it.shownStates - s else it.shownStates + s)
    }
    fun errorShown() = _state.update { it.copy(error = null) }

    fun start() {
        val s = _state.value
        if (s.running) return
        val host = when (val v = InputValidator.validateHost(s.host)) {
            is HostValidation.Invalid -> { _state.update { it.copy(hostError = v.error) }; return }
            is HostValidation.Valid -> v.host
        }
        val ports = if (s.preset == PortPreset.CUSTOM) {
            when (val p = InputValidator.parsePorts(s.customPorts)) {
                is PortsValidation.Invalid -> { _state.update { it.copy(customError = p.error, customErrorToken = p.token) }; return }
                is PortsValidation.Valid -> p.ports
            }
        } else PortPresets.ports(s.preset)
        if (!s.optionsValid) return
        if (!network.isOnline()) { _state.update { it.copy(error = UiError(NetError.NO_NETWORK)) }; return }

        val concurrency = s.concurrency.toInt()
        val timeout = s.timeoutMs.toInt()
        _state.update {
            it.copy(
                host = host, running = true, target = host, address = null, total = ports.size, done = 0,
                results = emptyList(), openCount = 0, closedCount = 0, filteredCount = 0, elapsedMs = 0, error = null,
            )
        }
        job = viewModelScope.launch {
            history.rememberHost(host)
            val started = System.currentTimeMillis()
            val results = ArrayList<PortResult>(ports.size)
            var open = 0; var closed = 0; var filtered = 0
            var lastPublish = 0L
            fun publish() = _state.update {
                it.copy(
                    done = results.size, results = results.toList(), openCount = open, closedCount = closed,
                    filteredCount = filtered, elapsedMs = System.currentTimeMillis() - started,
                )
            }
            try {
                val address = pingRunner.resolve(host, IpFamily.AUTO)
                _state.update { it.copy(address = address.hostAddress?.substringBefore('%')) }
                scanner.scan(address, ports, concurrency, timeout).collect { r ->
                    results += r
                    when (r.state) {
                        PortState.OPEN -> open++
                        PortState.CLOSED -> closed++
                        PortState.FILTERED -> filtered++
                    }
                    val now = System.currentTimeMillis()
                    if (r.state == PortState.OPEN || now - lastPublish > PUBLISH_MS) {
                        lastPublish = now; publish()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(error = UiError.from(e)) }
            } finally {
                publish()
                _state.update { it.copy(running = false) }
                val done = _state.value
                if (done.done > 0) launch { history.record(Tool.PORT_SCAN, host, summary(done), report(done)) }
            }
        }
    }

    /** Cancels the scan; in-flight sockets are closed immediately by TcpProbe. */
    fun stop() {
        job?.cancel()
    }

    companion object {
        private const val PUBLISH_MS = 150L

        fun summary(s: PortScanUiState) = "${s.openCount} open, ${s.closedCount} closed, ${s.filteredCount} filtered of ${s.done}" +
            if (s.done < s.total) " (stopped at ${s.done}/${s.total})" else ""

        fun report(s: PortScanUiState): String = buildString {
            appendLine("Port scan of ${s.target} (${s.address ?: "?"})")
            appendLine(summary(s))
            s.results.filter { it.state == PortState.OPEN }.sortedBy { it.port }.forEach {
                appendLine("${it.port}/tcp\topen\t${PortServices.nameOf(it.port) ?: ""}")
            }
        }
    }
}
