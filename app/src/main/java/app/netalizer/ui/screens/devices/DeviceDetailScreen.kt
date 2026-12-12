package app.netalizer.ui.screens.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.toRoute
import app.netalizer.R
import app.netalizer.core.Format
import app.netalizer.tools.lan.LanDevice
import app.netalizer.tools.lan.LanStore
import app.netalizer.tools.portscan.PortServices
import app.netalizer.ui.components.DetailAppBar
import app.netalizer.ui.components.EmptyState
import app.netalizer.ui.components.InfoRow
import app.netalizer.ui.components.ResultActions
import app.netalizer.ui.components.SectionCard
import app.netalizer.ui.navigation.DeviceDetailRoute
import app.netalizer.ui.navigation.LocalToolNavigator
import app.netalizer.ui.navigation.Tool
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class DeviceDetailViewModel @Inject constructor(savedStateHandle: SavedStateHandle, store: LanStore) : ViewModel() {
    val ip: String = savedStateHandle.toRoute<DeviceDetailRoute>().ip
    val device: StateFlow<LanDevice?> = store.devices.map { it[ip] }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), store.devices.value[ip])
}

@Composable
fun DeviceDetailRoute(onBack: () -> Unit, viewModel: DeviceDetailViewModel = hiltViewModel()) {
    val device by viewModel.device.collectAsStateWithLifecycle()
    DeviceDetailScreen(viewModel.ip, device, onBack)
}

@Composable
fun DeviceDetailScreen(ip: String, device: LanDevice?, onBack: () -> Unit) {
    val navigator = LocalToolNavigator.current
    val title = device?.displayName ?: ip
    Scaffold(
        topBar = {
            DetailAppBar(title, onBack) {
                if (device != null) ResultActions(title) { deviceReport(device) }
            }
        },
    ) { padding ->
        if (device == null) {
            EmptyState(R.drawable.ic_devices_other, ip, stringResource(R.string.device_not_found), Modifier.padding(padding))
            return@Scaffold
        }
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SectionCard(stringResource(R.string.device_actions)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(Tool.PING, Tool.TRACEROUTE, Tool.PORT_SCAN).forEach { tool ->
                            FilledTonalButton(onClick = { navigator.open(tool, ip) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Icon(painterResource(tool.icon), null, Modifier.size(18.dp))
                                Text("  " + stringResource(tool.title))
                            }
                        }
                    }
                }
                SectionCard(stringResource(R.string.device_network)) {
                    InfoRow(stringResource(R.string.device_ip), device.ip, isHost = true, mono = true)
                    if (!device.isSelf) device.rttMs?.let { InfoRow(stringResource(R.string.device_response), stringResource(R.string.ms_value, Format.ms(it))) }
                    device.detectedBy?.takeIf { !device.isSelf }?.let { InfoRow(stringResource(R.string.device_detected_by), it) }
                    if (device.openPorts.isNotEmpty()) {
                        InfoRow(
                            stringResource(R.string.device_open_ports),
                            device.openPorts.joinToString("\n") { p -> PortServices.label(p) },
                        )
                    }
                    if (device.mdnsServices.isNotEmpty()) InfoRow(stringResource(R.string.device_services), device.mdnsServices.joinToString("\n"))
                }
                SectionCard(stringResource(R.string.device_identity)) {
                    InfoRow(stringResource(R.string.device_hostname), device.hostname, isHost = device.hostname != null)
                    device.mdnsName?.let { InfoRow(stringResource(R.string.device_mdns_name), it) }
                    device.netbiosName?.let { InfoRow(stringResource(R.string.device_netbios), it) }
                    device.netbiosGroup?.let { InfoRow(stringResource(R.string.device_workgroup), it) }
                    device.model?.let { InfoRow(stringResource(R.string.device_model), it) }
                    device.vendor?.let { InfoRow(stringResource(R.string.device_vendor), it) }
                    device.mac?.let { InfoRow(stringResource(R.string.device_mac), it, mono = true) }
                }
            }
        }
    }
}

fun deviceReport(d: LanDevice): String = buildString {
    appendLine("IP: ${d.ip}${if (d.isSelf) " (this device)" else ""}${if (d.isGateway) " (gateway)" else ""}")
    d.displayName?.let { appendLine("Name: $it") }
    d.hostname?.let { appendLine("DNS: $it") }
    d.netbiosName?.let { appendLine("NetBIOS: $it${d.netbiosGroup?.let { g -> " / $g" } ?: ""}") }
    d.model?.let { appendLine("Model: $it") }
    d.vendor?.let { appendLine("Vendor: $it") }
    d.mac?.let { appendLine("MAC: $it") }
    d.rttMs?.let { appendLine("Response: ${Format.ms(it)} ms via ${d.detectedBy}") }
    if (d.openPorts.isNotEmpty()) appendLine("Open ports: ${d.openPorts.joinToString()}")
    if (d.mdnsServices.isNotEmpty()) appendLine("Services: ${d.mdnsServices.joinToString()}")
}
