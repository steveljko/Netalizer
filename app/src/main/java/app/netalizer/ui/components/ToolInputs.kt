package app.netalizer.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.netalizer.R
import app.netalizer.core.validation.HostError
import app.netalizer.tools.ping.IpFamily

@Composable
fun HostError.message(): String = stringResource(
    when (this) {
        HostError.EMPTY -> R.string.host_error_empty
        HostError.INVALID_IP -> R.string.host_error_invalid_ip
        HostError.INVALID_CHARACTERS -> R.string.host_error_chars
        HostError.TOO_LONG -> R.string.host_error_too_long
        HostError.INVALID_LABEL -> R.string.host_error_label
    },
)

/**
 * Host/IP field with inline validation, an IME "Go" action and recent-host chips.
 * [error] is shown only once the user has tried to submit (see the view models).
 */
@Composable
fun HostInputField(
    value: String,
    onValueChange: (String) -> Unit,
    error: HostError?,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    recentHosts: List<String> = emptyList(),
    label: String = stringResource(R.string.host_label),
) {
    val focus = LocalFocusManager.current
    val errorText = error?.message()
    Column(modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            placeholder = { Text(stringResource(R.string.host_placeholder)) },
            singleLine = true,
            enabled = enabled,
            isError = error != null,
            supportingText = errorText?.let { { Text(it) } },
            trailingIcon = if (value.isNotEmpty() && enabled) {
                {
                    IconButton(onClick = { onValueChange("") }) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_input))
                    }
                }
            } else null,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Go,
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
            ),
            keyboardActions = KeyboardActions(onGo = { focus.clearFocus(); onSubmit() }),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("host_input")
                .semantics { if (errorText != null) error(errorText) },
        )
        val suggestions = recentHosts.filter { it != value }.take(6)
        if (enabled && suggestions.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                suggestions.forEach { host ->
                    SuggestionChip(onClick = { onValueChange(host) }, label = { Text(host, maxLines = 1) })
                }
            }
        }
    }
}

/** Integer field that validates against [range] and shows the allowed range on error. */
@Composable
fun NumberField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    range: IntRange,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    decimal: Boolean = false,
) {
    val parsed = if (decimal) value.toDoubleOrNull() else value.toIntOrNull()?.toDouble()
    val invalid = parsed == null || parsed < range.first || parsed > range.last
    val errorText = if (invalid) stringResource(R.string.number_error_range, range.first, range.last) else null
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onValueChange(v.filter { it.isDigit() || (decimal && it == '.') }.take(6)) },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        enabled = enabled,
        isError = invalid,
        supportingText = errorText?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
            imeAction = ImeAction.Next,
        ),
        modifier = modifier.semantics { if (errorText != null) error(errorText) },
    )
}

/** Primary start/stop control. A stop button is always available while a tool runs. */
@Composable
fun RunButton(running: Boolean, onStart: () -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val focus = LocalFocusManager.current
    if (running) {
        FilledTonalButton(onClick = onStop, modifier = modifier.heightIn(min = 48.dp).testTag("stop_button")) {
            Text(stringResource(R.string.action_stop))
        }
    } else {
        Button(onClick = { focus.clearFocus(); onStart() }, enabled = enabled, modifier = modifier.heightIn(min = 48.dp).testTag("start_button")) {
            Text(stringResource(R.string.action_start))
        }
    }
}

/** One-shot action (lookup): hides the keyboard so results aren't covered. */
@Composable
fun SubmitButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val focus = LocalFocusManager.current
    Button(onClick = { focus.clearFocus(); onClick() }, enabled = enabled, modifier = modifier.heightIn(min = 48.dp).testTag("start_button")) {
        Text(label)
    }
}

@Composable
fun IpFamilySelector(selected: IpFamily, onSelect: (IpFamily) -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    val options = listOf(IpFamily.AUTO to R.string.ip_auto, IpFamily.IPV4 to R.string.ip_v4, IpFamily.IPV6 to R.string.ip_v6)
    Column(modifier) {
        Text(stringResource(R.string.ip_family), style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            options.forEachIndexed { i, (family, label) ->
                SegmentedButton(
                    selected = selected == family,
                    onClick = { onSelect(family) },
                    enabled = enabled,
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                ) { Text(stringResource(label)) }
            }
        }
    }
}
