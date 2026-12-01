package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.PlannedTimes
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.WorkTime
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Section
import ch.rolfwalker.shiftplanner.ui.ShiftChip
import ch.rolfwalker.shiftplanner.ui.Tok
import kotlin.math.abs

/**
 * Records the actually worked times of a day (TimeEntrySheet.swift). The official shift times are suggested.
 * Shown as a ModalBottomSheet; [onDismiss] is called after cancel, save or delete.
 */
@Composable
fun TimeEntrySheet(dayKey: String, onDismiss: () -> Unit) {
    val type = Store.shift(dayKey)?.type
    val planned = PlannedTimes.of(type)
    val existing = Store.timeEntry(dayKey)

    // Initial values (load() on iOS): existing entry, else the plan, else 08:00–16:00 for extra hours.
    val initial = remember(dayKey) {
        existing?.let { PlannedTimes(it.startMinutes, it.endMinutes, it.breakMinutes) } ?: planned ?: PlannedTimes(8 * 60, 16 * 60, 30)
    }
    var start by remember(dayKey) { mutableIntStateOf(initial.start) }
    var end by remember(dayKey) { mutableIntStateOf(initial.end) }
    var breakMinutes by remember(dayKey) { mutableIntStateOf(initial.breakMinutes) }
    var note by remember(dayKey) { mutableStateOf(existing?.note ?: "") }
    var adjust by remember(dayKey) { mutableIntStateOf(existing?.adjustMinutes ?: 0) }

    fun apply(p: PlannedTimes) { start = p.start; end = p.end; breakMinutes = p.breakMinutes; adjust = 0 }
    val current = PlannedTimes(start, end, breakMinutes)
    val netWithAdjust = maxOf(0.0, current.netHours + adjust / 60.0)
    val title = DayKey.date(dayKey)?.let { Fmt.weekdayDate(it) } ?: dayKey
    val steps = listOf(-60, -30, -15, 15, 30, 60)
    fun stepLabel(step: Int) = "${if (step > 0) "+" else "−"}${abs(step)}"
    fun wrap(m: Int) = ((m % 1440) + 1440) % 1440

    WorkFormSheet(
        title = title,
        onDismiss = onDismiss,
        onSave = {
            val matches = planned == current && adjust == 0 && note.trim().isEmpty()
            Store.saveTimeEntry(current, note, matches, adjust, dayKey)
            onDismiss()
        },
    ) {
        Section {
            if (type != null && planned != null) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShiftChip(type, compact = true)
                    Text(L("Geplant: %s · %s", type.timeRange, L("%s Std.", DayKey.hoursString(planned.netHours))), color = Tok.label)
                }
            } else {
                Text(L("Kein Dienst eingeteilt. Du erfasst Zusatzstunden."), color = Tok.secondary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
            }
            if (planned != null) {
                RowDivider()
                ListRow(L("Wie geplant"), titleColor = Tok.accent, leading = { Icon(Icons.Filled.Replay, null, tint = Tok.accent) }, onClick = { apply(planned) })
            }
        }

        Section(header = L("Effektiv gearbeitet")) {
            WorkTimeRow(L("Beginn"), start) { start = it }
            WorkStepChips(steps.map { stepLabel(it) to { start = wrap(start + it) } })
            RowDivider()
            WorkTimeRow(L("Ende"), end) { end = it }
            WorkStepChips(steps.map { stepLabel(it) to { end = wrap(end + it) } })
            RowDivider()
            // Stepper("Pause: … Min.", 0...240, step 5)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(L("Pause: %d Min.", breakMinutes), Modifier.weight(1f), color = Tok.label)
                IconButton(onClick = { breakMinutes = maxOf(0, breakMinutes - 5) }, enabled = breakMinutes > 0) { Icon(Icons.Filled.Remove, "−") }
                IconButton(onClick = { breakMinutes = minOf(240, breakMinutes + 5) }, enabled = breakMinutes < 240) { Icon(Icons.Filled.Add, "+") }
            }
            RowDivider()
            WorkTextRow(L("Notiz (optional)"), note) { note = it }
        }

        Section(
            header = L("Eigene Korrektur"),
            footer = L("Minuten, die zur Arbeitszeit dazukommen (plus) oder abgezogen werden (minus), zum Beispiel −45 bei früherem Gehen oder +20 für die Übergabe. Beginn und Ende bleiben unverändert."),
        ) {
            WorkNumberRow(L("Korrektur (Minuten)"), adjust.toDouble(), width = 80.dp, integer = true) { adjust = it?.toInt() ?: 0 }
            WorkStepChips(steps.map { stepLabel(it) to { adjust += it } })
            if (adjust != 0) {
                RowDivider()
                ListRow(L("Zurücksetzen"), titleColor = Tok.accent, onClick = { adjust = 0 })
            }
        }

        Section {
            WorkValueRow(L("Netto"), L("%s Std.", DayKey.hoursString(netWithAdjust)), bold = true)
            if (planned != null) {
                val delta = netWithAdjust - planned.netHours
                RowDivider()
                WorkValueRow(
                    L("Abweichung zum Plan"), L("%s Std.", WorkTime.signedHours(delta)),
                    valueColor = if (abs(delta) < 0.05) Tok.secondary else if (delta > 0) Tok.green else Tok.orange,
                )
            }
        }

        if (existing != null) {
            Section {
                ListRow(L("Eintrag löschen"), titleColor = Tok.red, onClick = { Store.clearTimeEntry(dayKey); onDismiss() })
            }
        }
    }
}

/** Row of small "+15"/"−30" buttons. */
@Composable
internal fun WorkStepChips(buttons: List<Pair<String, () -> Unit>>) {
    val label = L("Minuten anpassen")
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp).semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        buttons.forEach { (text, action) -> WorkStepButton(text, action) }
    }
}

