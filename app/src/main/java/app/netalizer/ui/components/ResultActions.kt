package app.netalizer.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import app.netalizer.R
import app.netalizer.util.copyToClipboard
import app.netalizer.util.shareText

/**
 * Copy + share buttons for any result. [text] is evaluated lazily, on tap, so callers can
 * format large results without paying for it on every recomposition.
 */
@Composable
fun ResultActions(
    label: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    text: () -> String,
) {
    val context = LocalContext.current
    Row(modifier) {
        IconButton(onClick = { context.copyToClipboard(label, text()) }, enabled = enabled) {
            Icon(painterResource(R.drawable.ic_content_copy), stringResource(R.string.action_copy))
        }
        IconButton(onClick = { context.shareText(text(), subject = label) }, enabled = enabled) {
            Icon(painterResource(R.drawable.ic_share), stringResource(R.string.action_share))
        }
    }
}
