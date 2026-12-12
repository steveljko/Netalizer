package app.netalizer.ui.screens.devices

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.netalizer.R
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBox
import app.netalizer.core.Format
import app.netalizer.core.net.LocalNetworkAccess
import app.netalizer.tools.lan.LanDevice
import app.netalizer.ui.components.EmptyState
import app.netalizer.ui.components.ErrorSnackbarEffect
import app.netalizer.ui.components.ResultActions
import app.netalizer.ui.components.TopLevelAppBar
import app.netalizer.ui.components.isPermanentlyDenied
import app.netalizer.ui.components.openAppSettings
import app.netalizer.ui.theme.MonoTextStyle

@Composable
fun DevicesRoute(onOpenSettings: () -> Unit, onOpenDevice: (String) -> Unit, viewModel: DevicesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refreshPreconditions()
        onPauseOrDispose {}
    }
    DevicesScreen(
        state, onOpenSettings, onOpenDevice, viewModel::scan, viewModel::stop, viewModel::onQuery, viewModel::onSort,
        viewModel::refreshPreconditions, viewModel::errorShown,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesScreen(
    state: DevicesUiState,
    onOpenSettings: () -> Unit,
    onOpenDevice: (String) -> Unit,
    onScan: () -> Unit,
    onStop: () -> Unit,
    onQuery: (String) -> Unit,
    onSort: (DeviceSort) -> Unit,
    onPermissionResult: () -> Unit,
    onErrorShown: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbarEffect(state.progress.error, snackbar, onRetry = onScan, onShown = onErrorShown)
    val scanning = state.progress.scanning
    Scaffold(
        topBar = {
            TopLevelAppBar(stringResource(R.string.nav_devices), onOpenSettings) {
                if (state.precondition == DevicesPrecondition.OK) {
                    IconButton(onClick = if (scanning) onStop else onScan, modifier = Modifier.testTag("devices_scan")) {
                        Icon(
                            painterResource(if (scanning) R.drawable.ic_close else R.drawable.ic_refresh),
                            stringResource(if (scanning) R.string.action_stop else R.string.devices_scan),
                        )
                    }
                    ResultActions(stringResource(R.string.devices_report_label), enabled = state.totalDevices > 0) { devicesReport(state) }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (state.precondition) {
                DevicesPrecondition.PERMISSION_MISSING -> LocalNetworkPermissionRequest(onPermissionResult)
                DevicesPrecondition.NO_LAN -> EmptyState(
                    R.drawable.ic_wifi_off, stringResource(R.string.devices_no_lan_title), stringResource(R.string.devices_no_lan_body),
                    actionLabel = stringResource(R.string.action_retry), onAction = onPermissionResult,
                )
                DevicesPrecondition.OK -> PullToRefreshBox(
                    isRefreshing = scanning && state.progress.done == 0,
                    onRefresh = onScan,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    DeviceList(state, onOpenDevice, onScan, onQuery, onSort)
                }
            }
        }
    }
}

@Composable
private fun DeviceList(
    state: DevicesUiState,
    onOpenDevice: (String) -> Unit,
    onScan: () -> Unit,
    onQuery: (String) -> Unit,
    onSort: (DeviceSort) -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 840.dp).fillMaxSize().testTag("devices_list"),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            item(key = "header") {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val p = state.progress
                    if (p.subnet != null) {
                        Text(
                            if (p.scanning) stringResource(R.string.devices_scanning, p.subnet, p.done, p.total)
                            else stringResource(R.string.devices_scanned, p.subnet, state.totalDevices),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (p.scanning) {
                        LinearProgressIndicator(
                            progress = { if (p.total == 0) 0f else p.done / p.total.toFloat() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (p.truncated) Text(stringResource(R.string.devices_truncated), style = MaterialTheme.typography.bodySmall)
                    if (state.totalDevices > 0) SearchAndSort(state, onQuery, onSort)
                }
            }
            when {
                state.totalDevices == 0 && !state.progress.scanning -> item(key = "empty") {
                    EmptyState(
                        R.drawable.ic_devices_outlined, stringResource(R.string.devices_empty_title),
                        modifier = Modifier.heightIn(min = 320.dp), actionLabel = stringResource(R.string.devices_scan), onAction = onScan,
                    )
                }
                state.devices.isEmpty() && state.totalDevices > 0 -> item(key = "nomatch") {
                    Text(stringResource(R.string.devices_no_match), Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            items(state.devices, key = { it.ip }) { d -> DeviceItem(d, onClick = { onOpenDevice(d.ip) }) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchAndSort(state: DevicesUiState, onQuery: (String) -> Unit, onSort: (DeviceSort) -> Unit) {
    var sortOpen by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    // Both controls are outlined text fields: same height, outline, shape and colors.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.query,
            onValueChange = onQuery,
            label = { Text(stringResource(R.string.devices_search)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
            trailingIcon = if (state.query.isNotEmpty()) {
                {
                    IconButton(onClick = { onQuery("") }) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.devices_search_clear))
                    }
                }
            } else null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            modifier = Modifier.weight(1f).testTag("devices_search"),
        )
        ExposedDropdownMenuBox(expanded = sortOpen, onExpandedChange = { sortOpen = it }, modifier = Modifier.width(176.dp)) {
            OutlinedTextField(
                value = stringResource(state.sort.label()),
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                label = { Text(stringResource(R.string.devices_sort_by)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = sortOpen) },
                modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).testTag("devices_sort"),
            )
            ExposedDropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                DeviceSort.entries.forEach { s ->
                    DropdownMenuItem(
                        text = { Text(stringResource(s.label())) },
                        onClick = { onSort(s); sortOpen = false },
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                    )
                }
            }
        }
    }
}

private fun DeviceSort.label() = when (this) {
    DeviceSort.IP -> R.string.devices_sort_ip
    DeviceSort.NAME -> R.string.devices_sort_name
    DeviceSort.RESPONSE -> R.string.devices_sort_response
}

fun deviceIcon(d: LanDevice): Int = when {
    d.isGateway -> R.drawable.ic_router
    d.isSelf -> R.drawable.ic_smartphone
    d.mdnsServices.any { "googlecast" in it || "airplay" in it || "androidtv" in it || "amzn" in it } -> R.drawable.ic_tv
    d.mdnsServices.any { "ipp" in it || "printer" in it || "pdl" in it } -> R.drawable.ic_print
    d.mdnsServices.any { "raop" in it || "spotify" in it || "sonos" in it } -> R.drawable.ic_speaker
    d.netbiosName != null || d.mdnsServices.any { "smb" in it || "workstation" in it || "ssh" in it } -> R.drawable.ic_computer
    else -> R.drawable.ic_devices_other
}

@Composable
private fun DeviceItem(d: LanDevice, onClick: () -> Unit) {
    val name = d.displayName ?: stringResource(R.string.devices_unnamed)
    val badges = listOfNotNull(
        if (d.isSelf) stringResource(R.string.devices_this_device) else null,
        if (d.isGateway) stringResource(R.string.devices_gateway) else null,
    )
    val rtt = d.rttMs?.takeIf { !d.isSelf }?.let { stringResource(R.string.ms_value, Format.ms(it)) }
    val description = stringResource(R.string.devices_item_desc, name, d.ip) +
        (badges.joinToString(prefix = ", ", separator = ", ").takeIf { badges.isNotEmpty() } ?: "") +
        (rtt?.let { ", $it" } ?: "") + (d.vendor?.let { ", $it" } ?: d.model?.let { ", $it" } ?: "")
    ListItem(
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = description },
        leadingContent = {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(40.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(painterResource(deviceIcon(d)), null) }
            }
        },
        supportingContent = {
            Column {
                Text(d.ip, style = MonoTextStyle)
                (d.model ?: d.vendor)?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
            }
        },
        trailingContent = { rtt?.let { Text(it, style = MaterialTheme.typography.labelLarge) } },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
            badges.forEach { DeviceBadge(it, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer) }
        }
    }
}

@Composable
fun DeviceBadge(text: String, bg: Color, fg: Color) {
    Surface(color = bg, contentColor = fg, shape = MaterialTheme.shapes.small, modifier = Modifier.padding(start = 6.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

@Composable
private fun LocalNetworkPermissionRequest(onResult: () -> Unit) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val permissions = remember { if (LocalNetworkAccess.isRequired()) listOf(android.Manifest.permission.ACCESS_LOCAL_NETWORK) else emptyList() }
    var denied by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        denied = r.values.any { !it }
        onResult()
    }
    val permanentlyDenied = denied && activity?.isPermanentlyDenied(permissions) == true
    EmptyState(
        R.drawable.ic_lan,
        stringResource(R.string.devices_perm_title),
        stringResource(R.string.devices_perm_body),
        actionLabel = stringResource(if (permanentlyDenied) R.string.open_settings else R.string.wifi_perm_continue),
        onAction = { if (permanentlyDenied) context.openAppSettings() else launcher.launch(permissions.toTypedArray()) },
    )
}

fun devicesReport(state: DevicesUiState): String = buildString {
    state.progress.subnet?.let { appendLine("Subnet: $it") }
    appendLine("IP\tName\tResponse\tVendor/Model\tOpen ports")
    state.devices.forEach { d ->
        val tags = listOfNotNull(if (d.isSelf) "this device" else null, if (d.isGateway) "gateway" else null)
        appendLine(
            listOf(
                d.ip, (d.displayName ?: "") + (if (tags.isEmpty()) "" else " (${tags.joinToString()})"),
                d.rttMs?.let { "${Format.ms(it)} ms" } ?: "", d.model ?: d.vendor ?: "", d.openPorts.joinToString(","),
            ).joinToString("\t"),
        )
    }
}
