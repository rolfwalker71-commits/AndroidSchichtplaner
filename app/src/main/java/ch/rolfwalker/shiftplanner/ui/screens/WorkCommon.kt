package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Lang
import ch.rolfwalker.shiftplanner.core.TimeFormatOption
import ch.rolfwalker.shiftplanner.ui.Section
import ch.rolfwalker.shiftplanner.ui.Tok
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/*
 * Shared building blocks of agent C's screens (hours, time tracking, vacation, wishes, swaps):
 * month switcher, summary tiles, number/date/time rows, segmented picker, form sheet and swipe rows.
 */

/** "‹  November 2026  ›" (the month header of HoursView / TimeTrackingView). */
@Composable
internal fun WorkMonthSwitcher(month: LocalDate, onChange: (LocalDate) -> Unit) {
    Section {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onChange(month.minusMonths(1).withDayOfMonth(1)) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, L("Zurück"), tint = Tok.accent)
            }
            Text(Fmt.monthYear(month), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            IconButton(onClick = { onChange(month.plusMonths(1).withDayOfMonth(1)) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, L("Weiter"), tint = Tok.accent)
            }
        }
    }
}

/** Three colored summary tiles (Soll/Ist/Saldo …) without card background. */
@Composable
internal fun WorkTiles(footer: String?, below: (@Composable ColumnScope.() -> Unit)? = null, tiles: @Composable RowScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 0.dp, vertical = 0.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), content = tiles)
        if (below != null) {
            Column(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(12.dp)).background(Tok.card), content = below)
        }
        if (footer != null) Text(footer, style = MaterialTheme.typography.bodySmall, color = Tok.secondary, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
    }
}

@Composable
internal fun RowScope.WorkTile(title: String, value: String, color: Color) {
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = 0.15f)).padding(vertical = 14.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = Tok.secondary, maxLines = 1)
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Plain "title …… value" row with optional emphasis. */
@Composable
internal fun WorkValueRow(title: String, value: String, bold: Boolean = false, valueColor: Color? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontWeight = if (bold) FontWeight.SemiBold else null, color = Tok.label)
        Text(value, fontWeight = if (bold) FontWeight.SemiBold else null, color = valueColor ?: if (bold) Tok.label else Tok.secondary)
    }
}

// ---- Numbers -------------------------------------------------------------------------------------------------------

/** Formats with 0…2 decimals in the app locale (de-CH: "7,5"). */
internal fun workFormatNumber(v: Double?): String {
    if (v == null) return ""
    val nf = NumberFormat.getNumberInstance(Lang.locale).apply { maximumFractionDigits = 2; minimumFractionDigits = 0; isGroupingUsed = false }
    return nf.format(v)
}

/** Parses "7,5", "7.5", "−3", "-3". Returns null for empty or invalid input. */
internal fun workParseNumber(s: String): Double? {
    val t = s.trim().replace('−', '-').replace('’', ' ').replace('\'', ' ').replace(" ", "").replace(',', '.')
    if (t.isEmpty()) return null
    return t.toDoubleOrNull()
}

/** "Title ....... [number]" with an inline text field (TextField(value:format:) on iOS). [value] null = empty. */
@Composable
internal fun WorkNumberRow(title: String, value: Double?, placeholder: String = "0", width: Dp = 90.dp, integer: Boolean = false, onChange: (Double?) -> Unit) {
    var text by remember { mutableStateOf(workFormatNumber(value)) }
    LaunchedEffect(value) { if (workParseNumber(text) != value) text = workFormatNumber(value) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = Tok.label)
        BasicTextField(
            value = text,
            onValueChange = { new ->
                text = new
                val parsed = workParseNumber(new)
                if (parsed != null) onChange(if (integer) Math.round(parsed).toDouble() else parsed)
                else if (new.isBlank()) onChange(null)
            },
            singleLine = true,
            textStyle = TextStyle(color = Tok.label, textAlign = TextAlign.End, fontSize = MaterialTheme.typography.bodyLarge.fontSize),
            cursorBrush = SolidColor(Tok.accent),
            keyboardOptions = KeyboardOptions(keyboardType = if (integer) KeyboardType.Number else KeyboardType.Decimal),
            modifier = Modifier.width(width),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterEnd) {
                    if (text.isEmpty()) Text(placeholder, color = Tok.tertiary, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                    inner()
                }
            },
        )
    }
}

/** Single-line (or multi-line) text field inside a section card, with placeholder. */
@Composable
internal fun WorkTextRow(placeholder: String, value: String, singleLine: Boolean = true, onChange: (String) -> Unit) {
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = singleLine,
        textStyle = TextStyle(color = Tok.label, fontSize = MaterialTheme.typography.bodyLarge.fontSize),
        cursorBrush = SolidColor(Tok.accent),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 14.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(placeholder, color = Tok.tertiary)
                inner()
            }
        },
    )
}

// ---- Date and time ------------------------------------------------------------------------------------------------

private fun LocalDate.utcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun Long.utcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

/** "Von ........ [Di., 01.12.2026]" opening a Material date picker (DatePicker(.date) on iOS). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkDateRow(title: String, date: LocalDate, min: LocalDate? = null, onChange: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = Tok.label)
        WorkPill(Fmt.date(date)) { open = true }
    }
    if (open) {
        val minMillis = min?.utcMillis()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.utcMillis(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = minMillis == null || utcTimeMillis >= minMillis
            },
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = { state.selectedDateMillis?.let { onChange(it.utcDate()) }; open = false }) { Text(L("OK")) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(L("Abbrechen")) } },
        ) { DatePicker(state) }
    }
}

/** "Beginn ........ [06:30]" opening a Material time picker (DatePicker(.hourAndMinute) on iOS). [minutes] since midnight. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkTimeRow(title: String, minutes: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = Tok.label)
        WorkPill(Fmt.clock(minutes)) { open = true }
    }
    if (open) {
        val m = ((minutes % 1440) + 1440) % 1440
        val state = rememberTimePickerState(initialHour = m / 60, initialMinute = m % 60, is24Hour = Fmt.timeOption == TimeFormatOption.H24)
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { onChange(state.hour * 60 + state.minute); open = false }) { Text(L("OK")) } },
            dismissButton = { TextButton(onClick = { open = false }) { Text(L("Abbrechen")) } },
            text = { TimePicker(state) },
        )
    }
}

/** Gray capsule with a value (the look of the iOS compact date picker or a bordered small button). */
@Composable
internal fun WorkPill(text: String, color: Color = Tok.label, onClick: () -> Unit) {
    Text(
        text, color = color, style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Tok.fill).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

/** Small bordered step button ("+15", "−30"). */
@Composable
internal fun WorkStepButton(text: String, onClick: () -> Unit) {
    Text(
        text, color = Tok.accent, style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Tok.accent.copy(alpha = 0.12f)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

/** Segmented picker (Picker(.segmented) on iOS). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> WorkSegmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                label = { Text(label, maxLines = 1) },
            )
        }
    }
}

// ---- Sheet --------------------------------------------------------------------------------------------------------

/**
 * A form in a bottom sheet with "Abbrechen" / title / "Sichern" like the iOS sheets with a NavigationStack toolbar.
 * [onSave] is null for sheets without a save button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkFormSheet(
    title: String,
    onDismiss: () -> Unit,
    onSave: (() -> Unit)?,
    saveEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun close(after: () -> Unit) {
        scope.launch { state.hide() }.invokeOnCompletion { after() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Tok.background) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { close(onDismiss) }) { Text(L("Abbrechen")) }
            Text(title, Modifier.weight(1f), textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (onSave != null) {
                TextButton(onClick = { close(onSave) }, enabled = saveEnabled) { Text(L("Sichern"), fontWeight = FontWeight.SemiBold) }
            } else {
                TextButton(onClick = {}, enabled = false) { Text("") }
            }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(bottom = 24.dp), content = content)
    }
}

// ---- Swipe actions ------------------------------------------------------------------------------------------------

/** One swipe action (like .swipeActions): icon + label on a colored background. */
internal class WorkSwipeAction(val icon: ImageVector, val label: String, val color: Color, val onAction: () -> Unit)

/** A row with optional leading (swipe right) and trailing (swipe left) actions. The row snaps back after an action. */
@Composable
internal fun WorkSwipeRow(leading: WorkSwipeAction? = null, trailing: WorkSwipeAction? = null, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = leading != null,
        enableDismissFromEndToStart = trailing != null,
        onDismiss = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> leading?.onAction?.invoke()
                SwipeToDismissBoxValue.EndToStart -> trailing?.onAction?.invoke()
                else -> {}
            }
            scope.launch { state.reset() }
        },
        backgroundContent = {
            val action = when (state.dismissDirection) {
                SwipeToDismissBoxValue.StartToEnd -> leading
                SwipeToDismissBoxValue.EndToStart -> trailing
                else -> null
            }
            if (action != null) {
                Row(
                    Modifier.fillMaxSize().background(action.color).padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (action === leading) Arrangement.Start else Arrangement.End,
                ) {
                    Icon(action.icon, action.label, tint = Color.White)
                }
            }
        },
    ) {
        Box(Modifier.fillMaxWidth().background(Tok.card)) { content() }
    }
}
