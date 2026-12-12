package app.netalizer.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import app.netalizer.R
import app.netalizer.ui.navigation.LocalToolNavigator
import app.netalizer.ui.navigation.Tool
import app.netalizer.util.copyToClipboard
import app.netalizer.util.shareText
import androidx.compose.material3.MaterialTheme

/**
 * Shows an IP address or host name. Long-press (or the TalkBack "actions" menu) opens copy,
 * share and "send to tool" options. Use this everywhere a host appears so the gesture is
 * consistent across the app.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HostText(
    host: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = LocalContentColor.current,
    maxLines: Int = 1,
    onClick: (() -> Unit)? = null,
) {
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val actionsLabel = stringResource(R.string.host_actions_hint)

    Box(modifier) {
        Text(
            text = host,
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.combinedClickable(
                onClickLabel = if (onClick == null) actionsLabel else null,
                onLongClickLabel = actionsLabel,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    menuOpen = true
                },
                onClick = { if (onClick != null) onClick() else menuOpen = true },
            ),
        )
        HostActionsMenu(host = host, expanded = menuOpen, onDismiss = { menuOpen = false })
    }
}

@Composable
fun HostActionsMenu(host: String, expanded: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val navigator = LocalToolNavigator.current
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_copy)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_content_copy), null) },
            onClick = { onDismiss(); context.copyToClipboard(host, host) },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_share)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_share), null) },
            onClick = { onDismiss(); context.shareText(host) },
        )
        HorizontalDivider()
        Tool.entries.filter { it.acceptsHost }.forEach { tool ->
            DropdownMenuItem(
                text = { Text(stringResource(tool.title)) },
                leadingIcon = { Icon(painterResource(tool.icon), null) },
                onClick = { onDismiss(); navigator.open(tool, host) },
            )
        }
    }
}
