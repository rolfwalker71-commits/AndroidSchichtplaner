package ch.rolfwalker.shiftplanner.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.data.ImportedDay
import ch.rolfwalker.shiftplanner.data.PlanPdfImporter
import ch.rolfwalker.shiftplanner.ui.ImportArt
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.LocalNav
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.headerSection
import ch.rolfwalker.shiftplanner.ui.section
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth

/** Read a monthly roster PDF, check the days and take them over (ImportView.swift). */
@Composable
fun ImportScreen() {
    val ctx = LocalContext.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var person by rememberSaveable { mutableStateOf(Settings.string("importPerson", "") ?: "") }
    var year by rememberSaveable { mutableStateOf(DayKey.todayDate.year) }
    var month by rememberSaveable { mutableStateOf(DayKey.todayDate.monthValue) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val days = remember { mutableStateListOf<ImportedDay>() }
    var readName by remember { mutableStateOf<String?>(null) }
    val types = Store.types

    val unknownCodes = days.mapNotNull { if (it.typeId == null) it.rawCode else null }.toSet().sorted()

    fun load(uri: Uri) {
        busy = true; error = null; days.clear()
        val y = year; val m = month; val p = person
        scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { PlanPdfImporter.read(ctx, uri, y, m, p) }
                readName = r.person
                val t = Store.types
                days.addAll(r.days.map { it.copy(typeId = PlanPdfImporter.match(it.rawCode, t)?.uuid) })
            } catch (e: Exception) {
                error = e.message ?: L("Die PDF-Datei konnte nicht gelesen werden.")
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) load(uri) }

    fun createMissing() {
        for (code in unknownCodes) {
            val allDay = code.lowercase() in listOf("frei", "ferien", "urlaub", "u")
            val t = ShiftType(
                code = code, name = code, startTime = "06:30", endTime = "15:00", breakMinutes = 30, allDay = allDay,
                colorHex = if (allDay) "#E8D48A" else "#C5CCD6", sortOrder = types.size,
            )
            Store.upsertType(t)
            for (i in days.indices) if (days[i].rawCode == code && days[i].typeId == null) days[i] = days[i].copy(typeId = t.uuid)
        }
    }

    fun commit() {
        val ym = YearMonth.of(year, month)
        val assignments = LinkedHashMap<String, String?>()
        // the whole month is replaced: days without a choice are cleared
        for (d in 1..ym.lengthOfMonth()) assignments[DayKey.key(ym.atDay(d))] = null
        val known = Store.data.shiftTypes.map { it.uuid }.toSet()
        for (d in days) if (d.typeId != null && d.typeId in known) assignments[d.date] = d.typeId
        Store.applyPlan(assignments)
        nav.pop()
    }

    ListScreen(L("Dienstplan einlesen")) {
        headerSection { ImportArt() }
        section(footer = L("Die PDF wird auf dem Gerät gelesen. Punkt und X gelten als frei, die Palme als Ferien. Falsch gelesene Tage korrigierst du in der Liste.")) {
            OutlinedTextField(
                person, { person = it; Settings.set("importPerson", it) },
                label = { Text(L("Name im Dienstplan")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            RowDivider()
            MonthPicker(month) { month = it }
            RowDivider()
            ListRow(L("Jahr"), trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(year.toString(), color = Tok.secondary)
                    IconButton(onClick = { if (year > 2020) year-- }) { Icon(Icons.Filled.Remove, null) }
                    IconButton(onClick = { if (year < 2100) year++ }) { Icon(Icons.Filled.Add, null) }
                }
            })
            RowDivider()
            val enabled = person.isNotBlank() && !busy
            ListRow(
                L("PDF wählen und einlesen"),
                titleColor = if (enabled) Tok.accent else Tok.tertiary,
                leading = { Icon(Icons.Filled.DocumentScanner, null, tint = if (enabled) Tok.accent else Tok.tertiary, modifier = Modifier.size(22.dp)) },
                trailing = if (busy) ({ CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) }) else null,
                onClick = if (enabled) ({ picker.launch(arrayOf("application/pdf")) }) else null,
            )
        }
        error?.let { e -> section { Text(e, color = Tok.red, modifier = Modifier.padding(16.dp)) } }

        if (days.isNotEmpty()) {
            section(header = readName?.let { L("Gelesen für %s", it) }) {
                days.forEachIndexed { i, day ->
                    if (i > 0) RowDivider()
                    DayRow(day, types) { id -> days[i] = day.copy(typeId = id) }
                }
            }
            if (unknownCodes.isNotEmpty()) {
                section {
                    Text(L("Unbekannte Codes: %s", unknownCodes.joinToString(", ")), modifier = Modifier.padding(16.dp))
                    RowDivider()
                    ListRow(L("Fehlende Schichtarten anlegen"), titleColor = Tok.accent, onClick = { createMissing() })
                }
            }
            section {
                ListRow(L("Monat ersetzen und übernehmen"), titleColor = Tok.accent, onClick = { commit() })
            }
        }
    }
}

@Composable
private fun MonthPicker(month: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun name(m: Int) = Fmt.pattern("LLLL", LocalDate.of(2026, m, 1))
    Box {
        ListRow(L("Monat"), trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name(month), color = Tok.secondary)
                Icon(Icons.Filled.ArrowDropDown, null, tint = Tok.secondary)
            }
        }, onClick = { open = true })
        DropdownMenu(open, { open = false }, modifier = Modifier.align(Alignment.TopEnd)) {
            for (m in 1..12) DropdownMenuItem(text = { Text(name(m)) }, onClick = { onChange(m); open = false })
        }
    }
}

@Composable
private fun DayRow(day: ImportedDay, types: List<ShiftType>, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val type = types.firstOrNull { it.uuid == day.typeId }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            DayKey.date(day.date)?.let { Fmt.weekdayDateShort(it) } ?: day.date,
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(100.dp),
        )
        Box(Modifier.weight(1f)) {
            Row(Modifier.clickable { open = true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(type?.let { "${it.code} · ${it.name}" } ?: L("Nicht eintragen"), color = Tok.accent)
                Icon(Icons.Filled.ArrowDropDown, null, tint = Tok.accent)
            }
            DropdownMenu(open, { open = false }) {
                DropdownMenuItem(text = { Text(L("Nicht eintragen")) }, onClick = { onPick(null); open = false })
                for (t in types) DropdownMenuItem(text = { Text("${t.code} · ${t.name}") }, onClick = { onPick(t.uuid); open = false })
            }
        }
        if (day.typeId == null && day.rawCode != null) Text(day.rawCode, color = Tok.orange, style = MaterialTheme.typography.labelSmall)
        else if (day.rawCode == null) Icon(Icons.AutoMirrored.Filled.HelpOutline, null, tint = Tok.orange, modifier = Modifier.size(20.dp))
    }
}
