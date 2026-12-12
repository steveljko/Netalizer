package app.netalizer.ui.components

import androidx.compose.ui.platform.LocalResources
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.netalizer.R
import app.netalizer.core.error.NetError
import app.netalizer.core.error.UiError
import app.netalizer.ui.theme.MonoTextStyle

/** A labelled number, read by TalkBack as one phrase ("Avg, 12.3 ms"). */
@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .widthIn(min = 72.dp)
            .clearAndSetSemantics { contentDescription = "$label, $value" },
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun StatRow(stats: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        stats.forEach { (label, value) -> StatTile(label, value) }
    }
}

@Composable
fun SectionCard(title: String?, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp)) {
            if (title != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    actions()
                }
                androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 8.dp))
            }
            content()
        }
    }
}

/**
 * Label/value row. Host-like values ([isHost]) get the long-press "send to tool" menu;
 * everything else is plain monospace-free text.
 */
@Composable
fun InfoRow(label: String, value: String?, modifier: Modifier = Modifier, isHost: Boolean = false, mono: Boolean = false) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 40.dp).padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.4f).padding(end = 12.dp),
        )
        val shown = value ?: stringResource(R.string.info_none)
        if (isHost && value != null) {
            HostText(value, style = if (mono) MonoTextStyle else MaterialTheme.typography.bodyMedium, maxLines = 2, modifier = Modifier.weight(0.6f))
        } else {
            Text(shown, style = if (mono) MonoTextStyle else MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.6f))
        }
    }
}

/** Shows [error] as a snackbar with a Retry action, then reports it consumed. */
@Composable
fun ErrorSnackbarEffect(
    error: UiError?,
    snackbarHostState: SnackbarHostState,
    onRetry: (() -> Unit)?,
    onShown: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val retry = stringResource(R.string.action_retry)
    val allow = stringResource(R.string.action_allow)
    // Android 17 local-network permission: the snackbar action requests it, then retries.
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onRetry?.invoke()
    }
    LaunchedEffect(error) {
        if (error == null) return@LaunchedEffect
        val needsPermission = error.error == NetError.LOCAL_NETWORK_PERMISSION
        val base = resources.getString(error.error.message)
        val text = if (needsPermission) base
            else error.detail?.takeIf { it.isNotBlank() && it.length < 120 }?.let { "$base: $it" } ?: base
        val result = snackbarHostState.showSnackbar(
            message = text,
            actionLabel = if (needsPermission) allow else if (onRetry != null) retry else null,
            withDismissAction = true,
            duration = SnackbarDuration.Long,
        )
        onShown()
        if (result == SnackbarResult.ActionPerformed) {
            if (needsPermission) {
                if (Build.VERSION.SDK_INT >= 37) permissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
            } else onRetry?.invoke()
        }
    }
}
