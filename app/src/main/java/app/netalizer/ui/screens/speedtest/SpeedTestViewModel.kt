package app.netalizer.ui.screens.speedtest

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.netalizer.core.Format
import app.netalizer.core.error.NetError
import app.netalizer.core.error.UiError
import app.netalizer.data.db.SpeedTestEntity
import app.netalizer.data.history.HistoryRepository
import app.netalizer.data.network.NetworkInfoRepository
import app.netalizer.tools.speedtest.SpeedEvent
import app.netalizer.tools.speedtest.SpeedMath
import app.netalizer.tools.speedtest.SpeedPhase
import app.netalizer.tools.speedtest.SpeedTestEngine
import app.netalizer.ui.navigation.Tool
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
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

data class SpeedTestUiState(
    val running: Boolean = false,
    val phase: SpeedPhase? = null,
    val liveMbps: Double = 0.0,
    val phaseFraction: Float = 0f,
    val pingMs: Double? = null,
    val jitterMs: Double? = null,
    val downloadMbps: Double? = null,
    val uploadMbps: Double? = null,
    val bytesUsed: Long = 0,
    val server: String? = null,
    val finished: Boolean = false,
    val metered: Boolean = false,
    val error: UiError? = null,
) {
    val hasResult get() = pingMs != null || downloadMbps != null
}

@HiltViewModel
class SpeedTestViewModel @Inject constructor(
    private val engine: SpeedTestEngine,
    private val network: NetworkInfoRepository,
    private val history: HistoryRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(SpeedTestUiState(metered = network.currentSnapshot().metered))
    val state: StateFlow<SpeedTestUiState> = _state.asStateFlow()
    val past = history.speedTestResults.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private var job: Job? = null

    fun errorShown() = _state.update { it.copy(error = null) }
    fun delete(id: Long) { viewModelScope.launch { history.deleteSpeedTest(id) } }
    fun clearPast() { viewModelScope.launch { history.clearSpeedTests() } }

    fun start() {
        if (_state.value.running) return
        if (!network.isOnline()) { _state.update { it.copy(error = UiError(NetError.NO_NETWORK)) }; return }
        val snapshot = network.currentSnapshot()
        _state.value = SpeedTestUiState(running = true, metered = snapshot.metered)
        job = viewModelScope.launch {
            var transferred = 0L
            try {
                engine.run().collect { e ->
                    when (e) {
                        is SpeedEvent.PhaseStarted -> _state.update { it.copy(phase = e.phase, liveMbps = 0.0, phaseFraction = 0f) }
                        is SpeedEvent.Server -> _state.update { it.copy(server = e.location) }
                        is SpeedEvent.Latency -> _state.update {
                            it.copy(pingMs = SpeedMath.median(e.samplesMs), jitterMs = SpeedMath.jitter(e.samplesMs), phaseFraction = e.samplesMs.size / SpeedTestEngine.LATENCY_SAMPLES.toFloat())
                        }
                        is SpeedEvent.Progress -> _state.update {
                            it.copy(liveMbps = e.mbps, phaseFraction = e.fraction, bytesUsed = transferred + e.bytes)
                        }
                        is SpeedEvent.PhaseResult -> {
                            transferred += e.bytes
                            _state.update {
                                if (e.phase == SpeedPhase.DOWNLOAD) it.copy(downloadMbps = e.mbps, liveMbps = e.mbps, bytesUsed = transferred)
                                else it.copy(uploadMbps = e.mbps, liveMbps = e.mbps, bytesUsed = transferred)
                            }
                        }
                    }
                }
                _state.update { it.copy(finished = true, phase = null) }
                val s = _state.value
                val entity = SpeedTestEntity(
                    timestamp = System.currentTimeMillis(),
                    pingMs = s.pingMs ?: 0.0,
                    jitterMs = s.jitterMs ?: 0.0,
                    downloadMbps = s.downloadMbps ?: 0.0,
                    uploadMbps = s.uploadMbps ?: 0.0,
                    server = s.server,
                    networkType = snapshot.transports.firstOrNull()?.name,
                )
                history.saveSpeedTest(entity)
                history.record(Tool.SPEED_TEST, "Cloudflare${s.server?.let { " $it" } ?: ""}", summary(s), report(s))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(error = UiError.from(e)) }
            } finally {
                _state.update { it.copy(running = false, phase = null) }
            }
        }
    }

    fun stop() { job?.cancel() }

    companion object {
        fun summary(s: SpeedTestUiState) =
            "↓ ${Format.mbps(s.downloadMbps)} Mbps  ↑ ${Format.mbps(s.uploadMbps)} Mbps  ping ${Format.ms(s.pingMs)} ms"

        fun report(s: SpeedTestUiState) = buildString {
            appendLine("Speed test (Cloudflare${s.server?.let { ", $it" } ?: ""})")
            appendLine("Download: ${Format.mbps(s.downloadMbps)} Mbps")
            appendLine("Upload:   ${Format.mbps(s.uploadMbps)} Mbps")
            appendLine("Ping:     ${Format.ms(s.pingMs)} ms (jitter ${Format.ms(s.jitterMs)} ms)")
            appendLine("Data used: ${s.bytesUsed / 1_000_000} MB")
        }

        fun report(e: SpeedTestEntity) = buildString {
            appendLine("Speed test, ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.timestamp))}")
            appendLine("Download ${Format.mbps(e.downloadMbps)} Mbps, upload ${Format.mbps(e.uploadMbps)} Mbps, ping ${Format.ms(e.pingMs)} ms")
        }
    }
}
