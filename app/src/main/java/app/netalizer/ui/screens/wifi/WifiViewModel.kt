package app.netalizer.ui.screens.wifi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.netalizer.data.network.NetworkInfoRepository
import app.netalizer.data.network.NetworkSnapshot
import app.netalizer.tools.wifi.ScanRequest
import app.netalizer.tools.wifi.WifiBand
import app.netalizer.tools.wifi.WifiNetwork
import app.netalizer.tools.wifi.WifiPrecondition
import app.netalizer.tools.wifi.WifiScanRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject

enum class WifiSort { SIGNAL, NAME, CHANNEL }

sealed interface WifiMessage {
    data class Throttled(val waitSeconds: Long) : WifiMessage
    data object ScanFailed : WifiMessage
}

data class WifiControls(
    val sort: WifiSort = WifiSort.SIGNAL,
    val band: WifiBand? = null,
    val scanning: Boolean = false,
    val message: WifiMessage? = null,
)

data class WifiUiState(
    val precondition: WifiPrecondition = WifiPrecondition.OK,
    val networks: List<WifiNetwork> = emptyList(),
    val allNetworks: List<WifiNetwork> = emptyList(),
    val connection: NetworkSnapshot = NetworkSnapshot.Disconnected,
    val liveRssi: List<Pair<Long, Int>> = emptyList(),
    val history: Map<String, List<Pair<Long, Int>>> = emptyMap(),
    val now: Long = System.currentTimeMillis(),
    val lastScanAt: Long? = null,
    val scansRemaining: Int = 4,
    val throttleWaitMs: Long = 0,
    val controls: WifiControls = WifiControls(),
) {
    val connectedBssid: String? get() = connection.wifi?.bssid
}

@HiltViewModel
class WifiViewModel @Inject constructor(
    private val repository: WifiScanRepository,
    network: NetworkInfoRepository,
) : ViewModel() {

    private val precondition = MutableStateFlow(repository.precondition())
    private val controls = MutableStateFlow(WifiControls())
    private var autoScanned = false

    private val ticker = flow {
        while (true) {
            emit(System.currentTimeMillis()); delay(1_000)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val results = precondition.flatMapLatest { p ->
        if (p == WifiPrecondition.OK) repository.results().onEach { controls.update { c -> c.copy(scanning = false) } }
        else flowOf(emptyList())
    }

    /** One RSSI sample per second for the connected network, last two minutes. */
    private val liveRssi = ticker.runningFold(emptyList<Pair<Long, Int>>()) { acc, now ->
        val rssi = repository.connectedRssi()
        val next = if (rssi != null) acc + (now to rssi) else acc
        next.filter { now - it.first <= LIVE_WINDOW_MS }
    }

    val state: StateFlow<WifiUiState> = combine(
        precondition, results, network.snapshot, combine(liveRssi, repository.history, ::Pair), combine(ticker, controls, ::Pair),
    ) { pre, nets, conn, (live, hist), (now, ctl) ->
        WifiUiState(
            precondition = pre,
            networks = nets.filter { ctl.band == null || it.band == ctl.band }.sortedWith(comparatorFor(ctl.sort)),
            allNetworks = nets,
            connection = conn,
            liveRssi = live,
            history = hist,
            now = now,
            lastScanAt = nets.maxOfOrNull { it.seenAtMillis },
            scansRemaining = repository.scansRemaining(now),
            throttleWaitMs = repository.throttleWaitMs(now),
            controls = ctl,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WifiUiState(precondition = precondition.value))

    /** Call on resume and after permission results: the user may have changed things in Settings. */
    fun refreshPreconditions() {
        val p = repository.precondition()
        precondition.value = p
        if (p == WifiPrecondition.OK && !autoScanned) {
            autoScanned = true
            // Only if the cached results are stale; never burn quota on every tab switch.
            scan(userInitiated = false)
        }
    }

    fun scan(userInitiated: Boolean = true) {
        when (repository.requestScan()) {
            ScanRequest.STARTED -> controls.update { it.copy(scanning = true) }
            ScanRequest.THROTTLED -> if (userInitiated) {
                controls.update { it.copy(message = WifiMessage.Throttled((repository.throttleWaitMs() + 999) / 1000)) }
            }
            ScanRequest.FAILED -> if (userInitiated) controls.update { it.copy(message = WifiMessage.ScanFailed) }
        }
    }

    fun setSort(sort: WifiSort) = controls.update { it.copy(sort = sort) }
    fun setBand(band: WifiBand?) = controls.update { it.copy(band = band) }
    fun messageShown() = controls.update { it.copy(message = null) }

    companion object {
        const val LIVE_WINDOW_MS = 120_000L

        fun comparatorFor(sort: WifiSort): Comparator<WifiNetwork> = when (sort) {
            WifiSort.SIGNAL -> compareByDescending<WifiNetwork> { it.rssi }
            WifiSort.NAME -> compareBy<WifiNetwork, String?>(nullsLast(String.CASE_INSENSITIVE_ORDER)) { it.ssid }.thenByDescending { it.rssi }
            WifiSort.CHANNEL -> compareBy<WifiNetwork> { it.frequencyMhz }.thenByDescending { it.rssi }
        }
    }
}
