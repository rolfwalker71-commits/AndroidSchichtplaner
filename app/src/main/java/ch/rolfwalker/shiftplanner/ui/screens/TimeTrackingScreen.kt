package ch.rolfwalker.shiftplanner.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.PlannedTimes
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.TimeEntry
import ch.rolfwalker.shiftplanner.core.TimeStatus
import ch.rolfwalker.shiftplanner.core.WorkTime
import ch.rolfwalker.shiftplanner.core.WorkTimeConfig
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.ShiftChip
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.section
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

private data class WorkDayRow(
    val key: String,
    val date: LocalDate,
    val type: ShiftType?,
    val planned: PlannedTimes?,
    val entry: TimeEntry?,
    val status: TimeStatus,
)

/**
 * Time tracking: planned and actual times per month, confirm open days and compare with the employer's
 * time sheet (TimeTrackingView.swift). The month's CSV is shared via the Android share sheet.
 */
@Composable
fun TimeTrackingScreen() {
    val context = LocalContext.current
    var monthKey by rememberSaveable { mutableStateOf(DayKey.key(DayKey.monthStart(DayKey.todayDate))) }
    val month = LocalDate.parse(monthKey)
    val prefix = monthKey.take(7)
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmAll by remember { mutableStateOf(false) }

    Settings.revision
    val config = WorkTimeConfig()
    val types = Store.typesByDate
    val entries = Store.timeEntriesByDate
    val planned = WorkTime.month(month, types, config)
    val actual = WorkTime.month(month, types, config, entries)
    val days = workDayRows(month, types, entries)
    val openDays = days.filter { it.status == TimeStatus.OPEN }

    // Employer figures per month (UserDefaults.standard on iOS).
    val employerWorked = Settings.has("employerWorked-$prefix").let { if (it) Settings.double("employerWorked-$prefix", 0.0) else null }
    val employerBalance = Settings.has("employerBalance-$prefix").let { if (it) Settings.double("employerBalance-$prefix", 0.0) else null }

    // Suggestion for the extra entry: today if in the shown month, otherwise the first day of the month.
    val extraDayKey = if (DayKey.today.startsWith(prefix)) DayKey.today else monthKey

    ListScreen(
        L("Zeiterfassung"),
        actions = {
            IconButton(onClick = { shareTimeSheet(context, month, types, entries) }) { Icon(Icons.Filled.Share, L("Teilen")) }
        },
    ) {
        item { WorkMonthSwitcher(month) { monthKey = DayKey.key(it) } }

        item {
            val delta = actual.worked - planned.worked
            WorkTiles(
                footer = L("Tage ohne Erfassung zählen mit den geplanten Zeiten. Tippe einen Tag, um die effektiven Zeiten einzutragen."),
                below = if (openDays.isEmpty()) null else ({
                    ListRow(
                        L("%d offene Tage wie geplant bestätigen", openDays.size), titleColor = Tok.accent,
                        leading = { Icon(Icons.Outlined.CheckCircle, null, tint = Tok.accent) }, onClick = { confirmAll = true },
                    )
                }),
            ) {
                WorkTile(L("Geplant"), DayKey.hoursString(planned.worked), Tok.gray)
                WorkTile(L("Erfasst"), DayKey.hoursString(actual.worked), Tok.blue)
                WorkTile(L("Differenz"), WorkTime.signedHours(delta), if (abs(delta) < 0.05) Tok.gray else if (delta > 0) Tok.green else Tok.orange)
            }
        }

        section(header = L("Tage")) {
            if (days.isEmpty()) {
                Text(L("Keine Arbeitstage in diesem Monat."), color = Tok.secondary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
                RowDivider()
            }
            days.forEach { row ->
                WorkDayRowView(row) { editing = row.key }
                RowDivider()
            }
            ListRow(
                L("Zusatzeintrag für einen anderen Tag"), titleColor = Tok.accent,
                leading = { Icon(Icons.Outlined.AddCircleOutline, null, tint = Tok.accent) }, onClick = { editing = extraDayKey },
            )
        }

        section(
            header = L("Vergleich mit der Abrechnung"),
            footer = L("Trage die Zahlen aus der Zeitabrechnung des Geschäfts ein. Differenzen entstehen oft durch Rundung, Zuschläge oder nicht erfasste Pausen. Die Zuschläge hier sind Platzhalter."),
        ) {
            androidx.compose.runtime.key(prefix) {
                WorkNumberRow(L("Gearbeitete Stunden laut Abrechnung"), employerWorked, placeholder = "–") { Settings.set("employerWorked-$prefix", it) }
                if (employerWorked != null) WorkCompareRow(actual.worked, employerWorked)
                RowDivider()
                WorkNumberRow(L("Saldo laut Abrechnung (Monat)"), employerBalance, placeholder = "–") { Settings.set("employerBalance-$prefix", it) }
                if (employerBalance != null) WorkCompareRow(actual.balance, employerBalance)
            }
        }
    }

    editing?.let { key -> TimeEntrySheet(key) { editing = null } }

    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text(L("%d Tage wie geplant bestätigen?", openDays.size)) },
            text = { Text(L("Für diese Tage werden die geplanten Zeiten als gearbeitet übernommen. Einzelne Tage kannst du danach anpassen.")) },
            confirmButton = {
                TextButton(onClick = {
                    openDays.forEach { d -> d.planned?.let { Store.saveTimeEntry(it, "", true, 0, d.key) } }
                    confirmAll = false
                }) { Text(L("Bestätigen")) }
            },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text(L("Abbrechen")) } },
        )
    }
}

private fun workDayRows(month: LocalDate, types: Map<String, ShiftType>, entries: Map<String, TimeEntry>): List<WorkDayRow> {
    val start = DayKey.monthStart(month)
    val count = YearMonth.from(start).lengthOfMonth()
    val today = DayKey.today
    return (0 until count).mapNotNull { i ->
        val day = start.plusDays(i.toLong())
        val key = DayKey.key(day)
        val type = types[key]
        val plan = PlannedTimes.of(type)
        val entry = entries[key]
        if (plan == null && entry == null) return@mapNotNull null
        val status = entry?.status(plan) ?: if (key <= today) TimeStatus.OPEN else TimeStatus.UPCOMING
        WorkDayRow(key, day, type, plan, entry, status)
    }
}

@Composable
private fun WorkDayRowView(row: WorkDayRow, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.width(36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(Fmt.weekdayShort(row.date), style = MaterialTheme.typography.labelSmall, color = Tok.secondary)
            Text(Fmt.dayNumber(row.date), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        row.type?.let { ShiftChip(it, compact = true) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val entry = row.entry
            if (entry != null) {
                Text(entry.timeRange, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                val p = row.planned
                if (p != null && row.status == TimeStatus.ADJUSTED) {
                    Text(L("Plan: %s", "${Fmt.clock(p.start)}–${Fmt.clock(p.end)}"), style = MaterialTheme.typography.bodySmall, color = Tok.secondary)
                }
                if (entry.note.isNotEmpty()) Text(entry.note, style = MaterialTheme.typography.bodySmall, color = Tok.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else if (row.type != null) {
                Text(row.type.timeRange, style = MaterialTheme.typography.bodyMedium, color = Tok.secondary)
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(L("%s Std.", DayKey.hoursString(row.entry?.netHours ?: row.planned?.netHours ?: 0.0)), style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val entry = row.entry
                val plan = row.planned
                if (entry != null && plan != null && abs(entry.netHours - plan.netHours) >= 0.05) {
                    val d = entry.netHours - plan.netHours
                    Text(WorkTime.signedHours(d), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = if (d > 0) Tok.green else Tok.orange)
                }
                WorkStatusIcon(row.status)
            }
        }
    }
}

@Composable
private fun WorkStatusIcon(status: TimeStatus) {
    val m = Modifier.size(18.dp)
    when (status) {
        TimeStatus.AS_PLANNED -> Icon(Icons.Filled.CheckCircle, L("Wie geplant"), tint = Tok.green, modifier = m)
        TimeStatus.ADJUSTED -> Icon(Icons.Filled.Edit, L("Angepasst"), tint = Tok.orange, modifier = m)
        TimeStatus.OPEN -> Icon(Icons.Outlined.ErrorOutline, L("Offen"), tint = Tok.red, modifier = m)
        TimeStatus.UPCOMING -> Icon(Icons.Outlined.RadioButtonUnchecked, null, tint = Tok.secondary, modifier = m)
    }
}

@Composable
private fun WorkCompareRow(own: Double, theirs: Double) {
    val delta = own - theirs
    val ok = abs(delta) < 0.05
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(L("Eigene Zahl: %s", DayKey.hoursString(own)), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Tok.secondary)
        Icon(if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning, null, tint = if (ok) Tok.green else Tok.orange, modifier = Modifier.size(16.dp))
        Text(
            if (ok) L("Stimmt überein") else L("Differenz %s Std.", WorkTime.signedHours(delta)),
            Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            color = if (ok) Tok.green else Tok.orange,
        )
    }
}

// ---- CSV export (TimeSheetExport) ---------------------------------------------------------------------------------

/** CSV of the month for comparing and passing on (semicolon, with BOM for Excel), written to the cache directory. */
internal fun workTimeSheetCsv(context: Context, month: LocalDate, types: Map<String, ShiftType>, entries: Map<String, TimeEntry>): File? {
    val prefix = DayKey.key(month).take(7)
    val keys = HashSet(entries.keys.filter { it.startsWith(prefix) })
    keys += types.filter { it.key.startsWith(prefix) && PlannedTimes.of(it.value) != null }.keys
    val lines = mutableListOf("Datum;Schicht;Plan Beginn;Plan Ende;Plan Pause (Min);Plan Netto (Std);Ist Beginn;Ist Ende;Ist Pause (Min);Ist Netto (Std);Abweichung (Std);Notiz")
    for (key in keys.sorted()) {
        val day = DayKey.date(key) ?: continue
        val type = types[key]
        val plan = PlannedTimes.of(type)
        val entry = entries[key]
        val actual = entry?.let { PlannedTimes(it.startMinutes, it.endMinutes, it.breakMinutes) } ?: plan
        val actualNet = entry?.netHours ?: plan?.netHours ?: 0.0
        val delta = actualNet - (plan?.netHours ?: 0.0)
        val fields = listOf(
            Fmt.date(day), type?.code ?: "",
            plan?.let { Fmt.clock(it.start) } ?: "", plan?.let { Fmt.clock(it.end) } ?: "",
            plan?.breakMinutes?.toString() ?: "", plan?.let { DayKey.hoursString(it.netHours) } ?: "",
            actual?.let { Fmt.clock(it.start) } ?: "", actual?.let { Fmt.clock(it.end) } ?: "",
            actual?.breakMinutes?.toString() ?: "", if (actual == null) "" else DayKey.hoursString(actualNet),
            // Same columns as iOS (incl. the correction minutes, which have no header there either).
            DayKey.hoursString(delta), entry?.adjustMinutes?.toString() ?: "", entry?.note ?: "",
        )
        lines += fields.joinToString(";") { workCsvField(it) }
    }
    return runCatching {
        val dir = File(context.cacheDir, "export").apply { mkdirs() }
        File(dir, "Shiftplanner-Zeiten-$prefix.csv").apply { writeText("﻿" + lines.joinToString("\n") + "\n", Charsets.UTF_8) }
    }.getOrNull()
}

private fun workCsvField(s: String): String =
    if (s.contains(";") || s.contains("\"") || s.contains("\n")) "\"" + s.replace("\"", "\"\"") + "\"" else s

private fun shareTimeSheet(context: Context, month: LocalDate, types: Map<String, ShiftType>, entries: Map<String, TimeEntry>) {
    val file = workTimeSheetCsv(context, month, types, entries) ?: return
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, file.name)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}
