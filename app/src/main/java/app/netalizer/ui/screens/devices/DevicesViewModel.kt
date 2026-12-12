package app.netalizer.ui.screens.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.netalizer.core.error.UiError
import app.netalizer.core.net.Ipv4
import app.netalizer.core.net.LocalNetworkAccess
import app.netalizer.data.network.NetworkInfoRepository
import app.netalizer.tools.lan.LanDevice
import app.netalizer.tools.lan.LanEvent
import app.netalizer.tools.lan.LanScanConfig
import app.netalizer.tools.lan.LanScanner
import app.netalizer.tools.lan.LanStore
import app.netalizer.tools.lan.MdnsDiscovery
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.Inet4Address
import javax.inject.Inject

enum class DevicesPrecondition { OK, NO_LAN, PERMISSION_MISSING }
enum class DeviceSort { IP, NAME, RESPONSE }

data class ScanProgress(
    val scanning: Boolean = false,
    val subnet: String? = null,
    val truncated: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val finishedAt: Long? = null,
    val error: UiError? = null,
)

data class DevicesUiState(
    val precondition: DevicesPrecondition = DevicesPrecondition.OK,
    val progress: ScanProgress = ScanProgress(),
    val devices: List<LanDevice> = emptyList(),
    val totalDevices: Int = 0,
    val query: String = "",
    val sort: DeviceSort = DeviceSort.IP,
)

@HiltViewModel
class DevicesViewModel @Inject constructor(
    private val scanner: LanScanner,
    private val mdns: MdnsDiscovery,
    private val store: LanStore,
    private val network: NetworkInfoRepository,
    private val localNetwork: LocalNetworkAccess,
) : ViewModel() {

    private val precondition = MutableStateFlow(computePrecondition())
    private val progress = MutableStateFlow(ScanProgress())
    private val query = MutableStateFlow("")
    private val sort = MutableStateFlow(DeviceSort.IP)
    private var job: Job? = null
    private var autoStarted = false

    val state: StateFlow<DevicesUiState> = combine(precondition, progress, store.devices, query, sort) { pre, prog, devices, q, s ->
        val all = devices.values.toList()
        DevicesUiState(
            precondition = pre,
            progress = prog,
            devices = all.filter { it.matches(q) }.sortedWith(comparator(s)),
            totalDevices = all.size,
            query = q,
            sort = s,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DevicesUiState(precondition = precondition.value))

    fun refreshPreconditions() {
        precondition.value = computePrecondition()
        if (precondition.value == DevicesPrecondition.OK && !autoStarted && store.devices.value.isEmpty()) {
            autoStarted = true
            scan()
        }
    }

    fun onQuery(q: String) { query.value = q }
    fun onSort(s: DeviceSort) { sort.value = s }
    fun errorShown() = progress.update { it.copy(error = null) }

    fun scan() {
        if (job?.isActive == true) return
        precondition.value = computePrecondition()
        if (precondition.value != DevicesPrecondition.OK) return
        val local = network.localNetworkSnapshot() ?: return
        val (self, prefix) = NetworkInfoRepository.firstIpv4(local) ?: return
        val selfInt = Ipv4.fromBytes((self as Inet4Address).address)
        val gateway = local.gatewayV4?.let(Ipv4::parse)

        store.clear()
        progress.value = ScanProgress(scanning = true)
        job = viewModelScope.launch {
            val mdnsJob = launch { runCatching { mdns.discover().collect { store.addMdns(it) } } }
            try {
                var scanned: app.netalizer.core.net.Ipv4Subnet? = null
                scanner.scan(LanScanConfig(selfInt, prefix, gateway)).collect { e ->
                    when (e) {
                        is LanEvent.Started -> scanned = e.subnet
                        else -> Unit
                    }
                    when (e) {
                        is LanEvent.Started -> progress.update { it.copy(subnet = e.subnet.toString(), truncated = e.truncated, total = e.total) }
                        is LanEvent.Progress -> progress.update { it.copy(done = e.done, total = e.total) }
                        is LanEvent.Device -> store.put(e.device)
                        LanEvent.SweepFinished -> Unit
                    }
                }
                // Hosts that only showed up via mDNS still count, if they're on the scanned subnet
                // (mDNS can also relay hosts from other networks, e.g. through an emulator or VPN).
                store.mdnsOnlyIps().forEach { ip ->
                    Ipv4.parse(ip)?.takeIf { scanned?.contains(it) == true }?.let { store.put(LanDevice(ip, it.toLong() and 0xFFFFFFFFL, detectedBy = "mDNS")) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                progress.update { it.copy(error = UiError.from(e)) }
            } finally {
                mdnsJob.cancel()
                progress.update { it.copy(scanning = false, finishedAt = System.currentTimeMillis()) }
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    private fun computePrecondition(): DevicesPrecondition = when {
        !localNetwork.isGranted() -> DevicesPrecondition.PERMISSION_MISSING
        network.localNetworkSnapshot()?.let { NetworkInfoRepository.firstIpv4(it) } == null -> DevicesPrecondition.NO_LAN
        else -> DevicesPrecondition.OK
    }

    companion object {
        fun LanDevice.matches(q: String): Boolean {
            if (q.isBlank()) return true
            val needle = q.trim().lowercase()
            return listOfNotNull(ip, hostname, mdnsName, netbiosName, model, vendor, mac).any { needle in it.lowercase() }
        }

        fun comparator(s: DeviceSort): Comparator<LanDevice> = when (s) {
            DeviceSort.IP -> compareBy { it.sortKey }
            DeviceSort.NAME -> compareBy<LanDevice, String?>(nullsLast(String.CASE_INSENSITIVE_ORDER)) { it.displayName }.thenBy { it.sortKey }
            DeviceSort.RESPONSE -> compareBy<LanDevice, Double?>(nullsLast()) { it.rttMs }.thenBy { it.sortKey }
        }
    }
}
