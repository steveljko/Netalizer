package app.netalizer.ui.screens.info

import android.Manifest
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.netalizer.R
import app.netalizer.core.Format
import app.netalizer.data.network.NetworkSnapshot
import app.netalizer.data.network.PrivateDnsMode
import app.netalizer.data.network.Transport
import app.netalizer.tools.wifi.WifiChannels
import app.netalizer.ui.components.EmptyState
import app.netalizer.ui.components.InfoRow
import app.netalizer.ui.components.ResultActions
import app.netalizer.ui.components.SectionCard
import app.netalizer.ui.components.TopLevelAppBar
import app.netalizer.ui.components.isPermanentlyDenied
import app.netalizer.ui.components.openAppSettings

@Composable
fun InfoRoute(onOpenSettings: () -> Unit, viewModel: InfoViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    InfoScreen(state, onOpenSettings, viewModel::lookupExternalIp, viewModel::onPermissionResult)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfoScreen(
    state: InfoUiState,
    onOpenSettings: () -> Unit,
    onLookupExternalIp: () -> Unit,
    onPermissionResult: () -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val title = stringResource(R.string.nav_info)
    val reportLabel = stringResource(R.string.info_section_copy)
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopLevelAppBar(title, onOpenSettings, scrollBehavior) {
                ResultActions(reportLabel, enabled = state.network.connected) { infoReport(state) }
            }
        },
    ) { padding ->
        val net = state.network
        if (!net.connected) {
            EmptyState(
                icon = R.drawable.ic_wifi_off,
                title = stringResource(R.string.info_offline_title),
                body = stringResource(R.string.info_offline_body),
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 340.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.widthIn(max = 1200.dp).testTag("info_list"),
            ) {
                item(key = "connection") { ConnectionCard(net) }
                item(key = "addresses") { AddressesCard(net) }
                item(key = "dns") { DnsCard(net) }
                net.wifi?.let { item(key = "wifi") { WifiCard(net) } }
                item(key = "external") { ExternalIpCard(state.external, onLookupExternalIp) }
                if (state.hasTelephony) item(key = "cellular") { CellularCard(state, onPermissionResult) }
            }
        }
    }
}

@Composable
fun Transport.label(): String = stringResource(
    when (this) {
        Transport.WIFI -> R.string.transport_wifi
        Transport.CELLULAR -> R.string.transport_cellular
        Transport.ETHERNET -> R.string.transport_ethernet
        Transport.VPN -> R.string.transport_vpn
        Transport.BLUETOOTH -> R.string.transport_bluetooth
        Transport.OTHER -> R.string.transport_other
    },
)

@Composable
private fun ConnectionCard(net: NetworkSnapshot) {
    val yes = stringResource(R.string.yes)
    val no = stringResource(R.string.no)
    SectionCard(stringResource(R.string.info_connection)) {
        InfoRow(stringResource(R.string.info_transport), net.transports.map { it.label() }.joinToString(" + "))
        InfoRow(stringResource(R.string.info_interface), net.interfaceName)
        InfoRow(stringResource(R.string.info_validated), if (net.validated) yes else no)
        InfoRow(stringResource(R.string.info_metered), if (net.metered) yes else no)
        if (net.downstreamKbps != null && net.upstreamKbps != null) {
            InfoRow(
                stringResource(R.string.info_bandwidth),
                stringResource(R.string.info_bandwidth_value, Format.kbps(net.downstreamKbps), Format.kbps(net.upstreamKbps)),
            )
        }
        InfoRow(stringResource(R.string.info_mtu), net.mtu?.toString())
        InfoRow(stringResource(R.string.info_proxy), net.proxy)
    }
}

@Composable
private fun AddressesCard(net: NetworkSnapshot) {
    SectionCard(stringResource(R.string.info_addresses)) {
        if (net.ipv4.isEmpty()) InfoRow(stringResource(R.string.info_ipv4), null)
        net.ipv4.forEach { InfoRow(stringResource(R.string.info_ipv4), it.substringBefore('/') + " /" + it.substringAfter('/'), isHost = false, mono = true) }
        net.ipv6.forEach { InfoRow(stringResource(R.string.info_ipv6), it.substringBefore('/'), isHost = true, mono = true) }
        InfoRow(stringResource(R.string.info_gateway), net.gatewayV4, isHost = true, mono = true)
        net.gatewayV6?.let { InfoRow(stringResource(R.string.info_gateway_v6), it, isHost = true, mono = true) }
    }
}

@Composable
private fun DnsCard(net: NetworkSnapshot) {
    SectionCard(stringResource(R.string.info_dns)) {
        if (net.dnsServers.isEmpty()) InfoRow(stringResource(R.string.info_dns_servers), null)
        net.dnsServers.forEach { InfoRow(stringResource(R.string.info_dns_servers), it, isHost = true, mono = true) }
        InfoRow(
            stringResource(R.string.info_private_dns),
            when (net.privateDns) {
                PrivateDnsMode.OFF -> stringResource(R.string.info_private_dns_off)
                PrivateDnsMode.AUTOMATIC -> stringResource(R.string.info_private_dns_auto)
                PrivateDnsMode.STRICT -> stringResource(R.string.info_private_dns_strict, net.privateDnsServer.orEmpty())
                PrivateDnsMode.UNKNOWN -> stringResource(R.string.info_private_dns_unknown)
            },
        )
        net.searchDomains?.let { InfoRow(stringResource(R.string.info_search_domains), it) }
    }
}

@Composable
private fun WifiCard(net: NetworkSnapshot) {
    val wifi = net.wifi ?: return
    SectionCard(stringResource(R.string.info_wifi)) {
        InfoRow(stringResource(R.string.info_ssid), wifi.ssid ?: stringResource(R.string.info_ssid_hidden))
        wifi.bssid?.let { InfoRow(stringResource(R.string.info_bssid), it, mono = true) }
        wifi.rssi?.let { InfoRow(stringResource(R.string.info_signal), stringResource(R.string.dbm_quality, it, Format.rssiQuality(it))) }
        wifi.linkSpeedMbps?.let { speed ->
            InfoRow(
                stringResource(R.string.info_link_speed),
                if (wifi.txLinkSpeedMbps != null && wifi.rxLinkSpeedMbps != null) {
                    stringResource(R.string.info_link_speed_txrx, speed, wifi.txLinkSpeedMbps, wifi.rxLinkSpeedMbps)
                } else stringResource(R.string.info_link_speed_value, speed),
            )
        }
        wifi.frequencyMhz?.let { f ->
            val ch = WifiChannels.channelOf(f)
            InfoRow(
                stringResource(R.string.info_frequency),
                if (ch != null) stringResource(R.string.mhz_channel, f, ch, WifiChannels.bandOf(f).label)
                else stringResource(R.string.mhz_value, f),
            )
        }
        wifi.standard?.let { InfoRow(stringResource(R.string.info_standard), it.label) }
    }
}

@Composable
private fun ExternalIpCard(state: ExternalIpState, onLookup: () -> Unit) {
    SectionCard(stringResource(R.string.info_external)) {
        when (state) {
            ExternalIpState.Idle -> {
                FilledTonalButton(onClick = onLookup, modifier = Modifier.padding(top = 8.dp)) {
                    Text(stringResource(R.string.info_external_lookup))
                }
            }
            ExternalIpState.Loading -> CircularProgressIndicator(Modifier.size(32.dp))
            is ExternalIpState.Loaded -> {
                InfoRow(stringResource(R.string.info_ipv4), state.ipv4 ?: stringResource(R.string.info_external_none), isHost = state.ipv4 != null, mono = true)
                InfoRow(stringResource(R.string.info_ipv6), state.ipv6 ?: stringResource(R.string.info_external_none), isHost = state.ipv6 != null, mono = true)
                OutlinedButton(onClick = onLookup, modifier = Modifier.padding(top = 4.dp)) { Text(stringResource(R.string.action_retry)) }
            }
            is ExternalIpState.Failed -> {
                Text(stringResource(state.error.error.message), color = MaterialTheme.colorScheme.error)
                FilledTonalButton(onClick = onLookup, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.action_retry)) }
            }
        }
    }
}

@Composable
private fun CellularCard(state: InfoUiState, onPermissionResult: () -> Unit) {
    val cell = state.cellular
    val activity = LocalActivity.current
    val context = LocalContext.current
    var denied by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        onPermissionResult()
    }
    val yes = stringResource(R.string.yes)
    val no = stringResource(R.string.no)
    SectionCard(stringResource(R.string.info_cellular)) {
        InfoRow(stringResource(R.string.info_carrier), cell?.carrier)
        cell?.simCarrier?.takeIf { it != cell.carrier }?.let { InfoRow(stringResource(R.string.info_sim_carrier), it) }
        cell?.countryIso?.let { InfoRow(stringResource(R.string.info_country), it) }
        cell?.signalLevel?.let { level ->
            InfoRow(
                stringResource(R.string.info_cell_signal),
                cell.signalDbm?.let { stringResource(R.string.info_cell_signal_value, level, it) }
                    ?: stringResource(R.string.info_cell_signal_level, level),
            )
        }
        if (cell?.hasPhoneStatePermission == true) {
            InfoRow(stringResource(R.string.info_network_type), cell.networkType)
            cell.roaming?.let { InfoRow(stringResource(R.string.info_roaming), if (it) yes else no) }
        } else {
            Text(
                stringResource(if (denied) R.string.info_cell_denied else R.string.info_cell_optin_body),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
            val permanentlyDenied = denied && activity?.isPermanentlyDenied(listOf(Manifest.permission.READ_PHONE_STATE)) == true
            FilledTonalButton(
                onClick = {
                    if (permanentlyDenied) context.openAppSettings()
                    else launcher.launch(Manifest.permission.READ_PHONE_STATE)
                },
                modifier = Modifier.padding(top = 8.dp).fillMaxWidth(),
            ) {
                Text(stringResource(if (permanentlyDenied) R.string.open_settings else R.string.info_cell_optin))
            }
        }
    }
}

/** Plain-text version of everything on screen, for copy/share. */
fun infoReport(state: InfoUiState): String = buildString {
    val n = state.network
    appendLine("Transport: ${n.transports.joinToString("+")}")
    n.interfaceName?.let { appendLine("Interface: $it") }
    appendLine("Internet access: ${n.validated}  Metered: ${n.metered}")
    n.ipv4.forEach { appendLine("IPv4: $it") }
    n.ipv6.forEach { appendLine("IPv6: $it") }
    n.gatewayV4?.let { appendLine("Gateway: $it") }
    n.gatewayV6?.let { appendLine("IPv6 gateway: $it") }
    if (n.dnsServers.isNotEmpty()) appendLine("DNS: ${n.dnsServers.joinToString(", ")}")
    appendLine("Private DNS: ${n.privateDns}${n.privateDnsServer?.let { " ($it)" } ?: ""}")
    n.proxy?.let { appendLine("Proxy: $it") }
    n.mtu?.let { appendLine("MTU: $it") }
    n.wifi?.let { w ->
        appendLine("Wi-Fi: ${w.ssid ?: "(hidden)"} ${w.bssid ?: ""}".trimEnd())
        w.rssi?.let { appendLine("  Signal: $it dBm") }
        w.linkSpeedMbps?.let { appendLine("  Link speed: $it Mbps") }
        w.frequencyMhz?.let { appendLine("  Frequency: $it MHz") }
        w.standard?.let { appendLine("  Standard: ${it.label}") }
    }
    (state.external as? ExternalIpState.Loaded)?.let { e ->
        appendLine("Public IPv4: ${e.ipv4 ?: "n/a"}")
        appendLine("Public IPv6: ${e.ipv6 ?: "n/a"}")
    }
    state.cellular?.let { c ->
        appendLine("Carrier: ${c.carrier ?: "n/a"}")
        c.networkType?.let { appendLine("Cellular type: $it") }
        c.signalDbm?.let { appendLine("Cellular signal: $it dBm") }
    }
}
