package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.TimeFormatOption
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.Tok

/*
 * Small form controls used by the settings, shift type and onboarding screens (agent B):
 * an iOS-like menu Picker row and a time row with a Material3 time picker dialog.
 */

/** "Title ...... value ⌃⌄" row; a tap opens a menu with the options (SwiftUI Picker in a Form). */
@Composable
internal fun <T> OptPickerRow(title: String, options: List<Pair<T, String>>, selected: T, enabled: Boolean = true, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.first == selected }?.second ?: ""
    ListRow(
        title,
        trailing = {
            Box {
                Text(current, color = Tok.secondary, style = MaterialTheme.typography.bodyLarge)
                DropdownMenu(open, onDismissRequest = { open = false }) {
                    options.forEach { (value, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = { open = false; onSelect(value) },
                            trailingIcon = { if (value == selected) Icon(Icons.Filled.Check, null, tint = Tok.accent) },
                        )
                    }
                }
            }
            Icon(Icons.Filled.UnfoldMore, null, tint = Tok.tertiary, modifier = Modifier.size(18.dp))
        },
        titleColor = if (enabled) Tok.label else Tok.tertiary,
        onClick = if (enabled) ({ open = true }) else null,
    )
}

/** "Title ...... 06:30" row (DatePicker with .hourAndMinute); minutes since midnight. */
@Composable
internal fun OptTimeRow(title: String, minutes: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ListRow(title, trailing = { Text(Fmt.clock(minutes), color = Tok.accent, style = MaterialTheme.typography.bodyLarge) }, onClick = { open = true })
    if (open) OptTimePickerDialog(title, minutes, onDismiss = { open = false }) { onChange(it); open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OptTimePickerDialog(title: String, minutes: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    val m = ((minutes % 1440) + 1440) % 1440
    val state = rememberTimePickerState(m / 60, m % 60, is24Hour = Fmt.timeOption == TimeFormatOption.H24)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(state) },
        confirmButton = { TextButton(onClick = { onConfirm(state.hour * 60 + state.minute) }) { Text(L("Fertig")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("Abbrechen")) } },
    )
}
