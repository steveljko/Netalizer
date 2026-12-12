package app.netalizer.ui.screens.wifi

import androidx.compose.ui.platform.LocalResources
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.netalizer.R
import app.netalizer.core.Format
import app.netalizer.tools.wifi.WifiBand
import app.netalizer.tools.wifi.WifiNetwork
import app.netalizer.tools.wifi.WifiPrecondition
import app.netalizer.tools.wifi.WifiScanRepository
import app.netalizer.ui.components.EmptyState
import app.netalizer.ui.components.InfoRow
import app.netalizer.ui.components.ResultActions
import app.netalizer.ui.components.SectionCard
import app.netalizer.ui.components.TopLevelAppBar
import app.netalizer.ui.components.isPermanentlyDenied
import app.netalizer.ui.components.openAppSettings
import app.netalizer.ui.theme.MonoTextStyle
import app.netalizer.ui.theme.NetalizerTheme
import app.netalizer.tools.wifi.WifiChannels

@Composable
fun WifiRoute(onOpenSettings: () -> Unit, viewModel: WifiViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refreshPreconditions()
        onPauseOrDispose {}
    }
    WifiScreen(
        state = state,
        onOpenSettings = onOpenSettings,
        onScan = { viewModel.scan() },
        onSort = viewModel::setSort,
        onBand = viewModel::setBand,
        onPermissionsResult = viewModel::refreshPreconditions,
        onMessageShown = viewModel::messageShown,
    )
}

@Composable
fun WifiScreen(
    state: WifiUiState,
    onOpenSettings: () -> Unit,
    onScan: () -> Unit,
    onSort: (WifiSort) -> Unit,
    onBand: (WifiBand?) -> Unit,
    onPermissionsResult: () -> Unit,
    onMessageShown: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(state.controls.message) {
        val msg = state.controls.message ?: return@LaunchedEffect
        snackbar.showSnackbar(
            when (msg) {
                is WifiMessage.Throttled -> resources.getString(R.string.wifi_throttled, msg.waitSeconds.toInt())
                WifiMessage.ScanFailed -> resources.getString(R.string.wifi_scan_failed)
            },
            withDismissAction = true,
        )
        onMessageShown()
    }
    val title = stringResource(R.string.nav_wifi)
    val ok = state.precondition == WifiPrecondition.OK
    Scaffold(
        topBar = {
            TopLevelAppBar(title, onOpenSettings) {
                if (ok) {
                    val waitS = ((state.throttleWaitMs + 999) / 1000).toInt()
                    IconButton(onClick = onScan, modifier = Modifier.testTag("wifi_scan")) {
                        Icon(
                            painterResource(R.drawable.ic_refresh),
                            if (waitS > 0) stringResource(R.string.wifi_scan_wait, waitS) else stringResource(R.string.wifi_scan),
                            tint = if (waitS > 0) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f) else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    ResultActions(stringResource(R.string.wifi_report_label), enabled = state.allNetworks.isNotEmpty()) { wifiReport(state) }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (state.precondition) {
                WifiPrecondition.OK -> WifiContent(state, onSort, onBand)
                WifiPrecondition.PERMISSION_MISSING -> WifiPermissionRequest(onPermissionsResult)
                WifiPrecondition.WIFI_OFF -> EmptyState(
                    R.drawable.ic_wifi_off, stringResource(R.string.wifi_off_title), stringResource(R.string.wifi_off_body),
                    actionLabel = stringResource(R.string.wifi_turn_on),
                    onAction = {
                        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Intent(Settings.Panel.ACTION_WIFI)
                        else Intent(Settings.ACTION_WIFI_SETTINGS)
                        context.startActivity(intent)
                    },
                )
                WifiPrecondition.LOCATION_OFF -> EmptyState(
                    R.drawable.ic_location_on, stringResource(R.string.wifi_location_off_title), stringResource(R.string.wifi_location_off_body),
                    actionLabel = stringResource(R.string.wifi_turn_on_location),
                    onAction = { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
                )
                WifiPrecondition.WIFI_UNSUPPORTED -> EmptyState(
                    R.drawable.ic_wifi_off, stringResource(R.string.wifi_unsupported_title), stringResource(R.string.wifi_unsupported_body),
                )
            }
        }
    }
}

/** Rationale first, then the system dialog; after a permanent denial, a path to Settings. */
@Composable
private fun WifiPermissionRequest(onResult: () -> Unit) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val permissions = remember { WifiScanRepository.requiredPermissions() }
    var deniedOnce by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        deniedOnce = result.values.any { !it }
        onResult()
    }
    val permanentlyDenied = deniedOnce && activity?.isPermanentlyDenied(permissions) == true
    EmptyState(
        icon = R.drawable.ic_wifi_outlined,
        title = stringResource(R.string.wifi_perm_title),
        body = stringResource(if (deniedOnce) R.string.wifi_perm_denied else R.string.wifi_perm_body),
        actionLabel = stringResource(if (permanentlyDenied) R.string.open_settings else R.string.wifi_perm_continue),
        onAction = { if (permanentlyDenied) context.openAppSettings() else launcher.launch(permissions.toTypedArray()) },
        modifier = Modifier.verticalScroll(rememberScrollState()).testTag("wifi_rationale"),
    ) {
        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Text("• " + stringResource(R.string.wifi_perm_nearby), style = MaterialTheme.typography.bodyMedium)
            }
            Text("• " + stringResource(R.string.wifi_perm_location), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun WifiContent(state: WifiUiState, onSort: (WifiSort) -> Unit, onBand: (WifiBand?) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 840.dp) {
            // Tablet / unfolded: list on the left, charts on the right.
            Row(Modifier.fillMaxSize()) {
                LazyColumn(
                    Modifier.weight(1f).testTag("wifi_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    header(state, onSort, onBand)
                    networkItems(state)
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ChannelsPanel(state)
                    SignalPanel(state)
                }
            }
        } else {
            var tab by rememberSaveable { mutableIntStateOf(0) }
            Column(Modifier.fillMaxSize()) {
                PrimaryTabRow(selectedTabIndex = tab) {
                    listOf(R.string.wifi_tab_networks, R.string.wifi_tab_channels, R.string.wifi_tab_signal).forEachIndexed { i, label ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(label)) })
                    }
                }
                when (tab) {
                    0 -> LazyColumn(
                        Modifier.fillMaxSize().testTag("wifi_list"),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        header(state, onSort, onBand)
                        networkItems(state)
                    }
                    1 -> Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { ChannelsPanel(state) }
                    else -> Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SignalPanel(state)
                    }
                }
            }
        }
    }
}

private fun LazyListScope.header(state: WifiUiState, onSort: (WifiSort) -> Unit, onBand: (WifiBand?) -> Unit) {
    item(key = "connected") { ConnectedCard(state) }
    item(key = "status") { ScanStatus(state) }
    item(key = "filters") { Filters(state, onSort, onBand) }
}

private fun LazyListScope.networkItems(state: WifiUiState) {
    if (state.networks.isEmpty()) {
        item(key = "empty") {
            EmptyState(
                R.drawable.ic_wifi_outlined,
                stringResource(if (state.allNetworks.isEmpty()) R.string.wifi_empty_title else R.string.wifi_empty_band),
                modifier = Modifier.heightIn(min = 200.dp),
            )
        }
    } else {
        items(state.networks, key = { it.bssid + it.frequencyMhz }) { n -> NetworkItem(n, n.bssid == state.connectedBssid) }
    }
}

@Composable
private fun ConnectedCard(state: WifiUiState) {
    val wifi = state.connection.wifi
    SectionCard(wifi?.ssid ?: if (wifi != null) stringResource(R.string.info_ssid_hidden) else stringResource(R.string.wifi_not_connected)) {
        if (wifi == null) return@SectionCard
        wifi.rssi?.let { InfoRow(stringResource(R.string.info_signal), stringResource(R.string.dbm_quality, it, Format.rssiQuality(it))) }
        wifi.linkSpeedMbps?.let { InfoRow(stringResource(R.string.info_link_speed), stringResource(R.string.info_link_speed_value, it)) }
        wifi.frequencyMhz?.let { f ->
            val ch = WifiChannels.channelOf(f)
            InfoRow(
                stringResource(R.string.info_frequency),
                if (ch != null) stringResource(R.string.mhz_channel, f, ch, WifiChannels.bandOf(f).label) else stringResource(R.string.mhz_value, f),
            )
        }
        wifi.standard?.let { InfoRow(stringResource(R.string.info_standard), it.label) }
        state.connection.ipv4.firstOrNull()?.let { InfoRow(stringResource(R.string.wifi_ip), it.substringBefore('/'), isHost = true, mono = true) }
        state.connection.gatewayV4?.let { InfoRow(stringResource(R.string.info_gateway), it, isHost = true, mono = true) }
    }
}

@Composable
private fun ScanStatus(state: WifiUiState) {
    val last = state.lastScanAt?.let { at ->
        val ago = ((state.now - at) / 1000).coerceAtLeast(0)
        stringResource(
            R.string.wifi_last_scan,
            if (ago < 120) stringResource(R.string.wifi_seconds_ago, ago.toInt()) else stringResource(R.string.wifi_minutes_ago, (ago / 60).toInt()),
        )
    } ?: stringResource(R.string.wifi_last_scan_never)
    val quota = if (state.throttleWaitMs > 0) {
        stringResource(R.string.wifi_next_scan, ((state.throttleWaitMs + 999) / 1000).toInt())
    } else stringResource(R.string.wifi_scans_left, state.scansRemaining)
    Column {
        Text(
            listOf(last, quota, stringResource(R.string.wifi_network_count, state.allNetworks.size)).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.controls.scanning) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
    }
}

@Composable
private fun Filters(state: WifiUiState, onSort: (WifiSort) -> Unit, onBand: (WifiBand?) -> Unit) {
    var sortOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            AssistChip(
                onClick = { sortOpen = true },
                label = { Text(stringResource(R.string.wifi_sort) + ": " + stringResource(state.controls.sort.label())) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_sort), null, Modifier.size(18.dp)) },
            )
            DropdownMenu(sortOpen, { sortOpen = false }) {
                WifiSort.entries.forEach { s ->
                    DropdownMenuItem(text = { Text(stringResource(s.label())) }, onClick = { onSort(s); sortOpen = false })
                }
            }
        }
        FilterChip(state.controls.band == null, { onBand(null) }, { Text(stringResource(R.string.wifi_band_all)) })
        listOf(WifiBand.GHZ_2_4, WifiBand.GHZ_5, WifiBand.GHZ_6).forEach { b ->
            FilterChip(state.controls.band == b, { onBand(if (state.controls.band == b) null else b) }, { Text(b.label) })
        }
    }
}

private fun WifiSort.label() = when (this) {
    WifiSort.SIGNAL -> R.string.wifi_sort_signal
    WifiSort.NAME -> R.string.wifi_sort_name
    WifiSort.CHANNEL -> R.string.wifi_sort_channel
}

@Composable
fun signalColors(rssi: Int): Pair<Color, Color> {
    val status = NetalizerTheme.statusColors
    return when {
        rssi >= -60 -> status.goodContainer to status.onGoodContainer
        rssi >= -75 -> status.warningContainer to status.onWarningContainer
        else -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
}

@Composable
private fun NetworkItem(n: WifiNetwork, connected: Boolean) {
    val name = n.ssid ?: stringResource(R.string.wifi_hidden)
    val channel = n.channel?.toString() ?: "?"
    val description = stringResource(
        R.string.wifi_item_desc, name, n.rssi, n.quality, channel, n.band.label, n.security.label,
    ) + (if (connected) ", " + stringResource(R.string.wifi_connected) else "") +
        (n.vendor?.let { ", $it" } ?: "")
    SectionCard(title = null, modifier = Modifier.clearAndSetSemantics { contentDescription = description }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (bg, fg) = signalColors(n.rssi)
            Surface(shape = CircleShape, color = bg, contentColor = fg, modifier = Modifier.size(48.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Text(n.rssi.toString(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false),
                        color = if (n.ssid == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                    if (connected) Badge(stringResource(R.string.wifi_connected), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                    if (n.security.wps) Badge(stringResource(R.string.wifi_wps), MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                }
                Text(
                    stringResource(R.string.wifi_channel_line, channel, n.band.label, n.channelWidthMhz) + " · " + n.security.label,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    n.bssid + "  " + (n.vendor ?: if (n.randomizedBssid) stringResource(R.string.wifi_randomized) else ""),
                    style = MonoTextStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                n.standard?.let {
                    Text(it.label + " · ${n.quality}%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String, bg: Color, fg: Color) {
    Surface(color = bg, contentColor = fg, shape = MaterialTheme.shapes.small, modifier = Modifier.padding(start = 6.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

@Composable
private fun ChannelsPanel(state: WifiUiState) {
    val bands = listOf(WifiBand.GHZ_2_4, WifiBand.GHZ_5, WifiBand.GHZ_6)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    SectionCard(stringResource(R.string.wifi_tab_channels)) {
        SecondaryTabRow(selectedTabIndex = tab) {
            bands.forEachIndexed { i, b ->
                val count = state.allNetworks.count { it.band == b }
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text("${b.label} ($count)") })
            }
        }
        val band = bands[tab]
        val count = state.allNetworks.count { it.band == band }
        if (count == 0) {
            Text(
                stringResource(R.string.wifi_empty_band),
                Modifier.padding(vertical = 48.dp).fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            ChannelGraph(
                state.allNetworks, band,
                stringResource(R.string.wifi_channel_graph_desc, band.label, count),
                Modifier.padding(top = 12.dp).testTag("channel_graph"),
            )
        }
    }
}

@Composable
private fun SignalPanel(state: WifiUiState) {
    val wifi = state.connection.wifi
    if (wifi != null) {
        SectionCard(stringResource(R.string.wifi_live_signal)) {
            val current = state.liveRssi.lastOrNull()?.second
            RssiTimeChart(
                listOf(RssiSeries(wifi.ssid ?: "", MaterialTheme.colorScheme.primary, state.liveRssi)),
                now = state.now,
                windowMs = WifiViewModel.LIVE_WINDOW_MS,
                description = stringResource(R.string.wifi_live_signal_desc, current?.let { "$it dBm" } ?: "–"),
            )
            current?.let { Text(stringResource(R.string.dbm_quality, it, Format.rssiQuality(it)), style = MaterialTheme.typography.titleMedium) }
        }
    }
    val top = state.allNetworks.sortedByDescending { it.rssi }.take(6)
    SectionCard(stringResource(R.string.wifi_scan_signal)) {
        if (top.isEmpty()) {
            Text(stringResource(R.string.wifi_empty_body), style = MaterialTheme.typography.bodyMedium)
            return@SectionCard
        }
        val series = top.map { n -> RssiSeries(n.ssid ?: n.bssid, colorFor(n.bssid), state.history[n.bssid].orEmpty()) }
        val oldest = series.flatMap { it.points }.minOfOrNull { it.first } ?: state.now
        RssiTimeChart(
            series, state.now, (state.now - oldest).coerceAtLeast(120_000L),
            stringResource(R.string.wifi_scan_signal_desc, series.size),
        )
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            series.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = s.color, shape = CircleShape, modifier = Modifier.size(10.dp)) {}
                    Text(
                        "  ${s.label}  ${s.points.lastOrNull()?.second ?: ""} dBm",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

fun wifiReport(state: WifiUiState): String = buildString {
    appendLine("SSID\tBSSID\tRSSI\tCh\tBand\tWidth\tSecurity\tWPS\tVendor\tStandard")
    state.allNetworks.sortedByDescending { it.rssi }.forEach { n ->
        appendLine(
            listOf(
                n.ssid ?: "(hidden)", n.bssid, "${n.rssi} dBm", n.channel ?: "?", n.band.label, "${n.channelWidthMhz} MHz",
                n.security.label, if (n.security.wps) "yes" else "no", n.vendor ?: "", n.standard?.label ?: "",
            ).joinToString("\t"),
        )
    }
}
