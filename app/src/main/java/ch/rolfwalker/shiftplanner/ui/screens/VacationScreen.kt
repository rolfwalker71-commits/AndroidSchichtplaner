package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.Holidays
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.ShiftKind
import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.VacationPlan
import ch.rolfwalker.shiftplanner.core.WorkTime
import ch.rolfwalker.shiftplanner.core.WorkTimeConfig
import ch.rolfwalker.shiftplanner.ui.EmptyState
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Section
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.section
import java.time.LocalDate

// ---- VacationPlan helpers (extension in VacationView.swift) -------------------------------------------------------

/** Status per day for calendar markings (approved before requested before planned). */
fun vacationStatusByDay(plans: List<VacationPlan>): Map<String, String> {
    val rank = mapOf(VacationPlan.PLANNED to 0, VacationPlan.REQUESTED to 1, VacationPlan.APPROVED to 2)
    val out = HashMap<String, String>()
    for (plan in plans) {
        for (key in plan.dayKeys) {
            if ((rank[plan.status] ?: 0) >= (rank[out[key] ?: ""] ?: -1)) out[key] = plan.status
        }
    }
    return out
}

val VacationPlan.statusTitle: String
    get() = when (status) {
        VacationPlan.APPROVED -> L("Bewilligt")
        VacationPlan.REQUESTED -> L("Beantragt")
        else -> L("Geplant")
    }

/** Status color (green / orange / gray). */
val VacationPlan.statusColor: Color
    @Composable get() = when (status) {
        VacationPlan.APPROVED -> Tok.green
        VacationPlan.REQUESTED -> Tok.orange
        else -> Tok.gray
    }

private fun isWorkdayKey(key: String): Boolean {
    val d = DayKey.date(key) ?: return false
    return d.dayOfWeek.value <= 5 && !Holidays.isHoliday(key)
}

// ---- Screen -------------------------------------------------------------------------------------------------------

/** Vacation planning: vacation blocks with status, conflicts and taking them over into the plan (VacationView.swift). */
@Composable
fun VacationScreen() {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var toAssign by remember { mutableStateOf<VacationPlan?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    Settings.revision
    val plans = Store.vacationsSorted
    val byDate = Store.typesByDate
    val config = WorkTimeConfig()
    val year = DayKey.todayDate.year
    val taken = WorkTime.vacationDaysTaken(year, byDate)
    val plannedOpen = plans.filter { it.startDate.startsWith("$year-") }.sumOf { plan ->
        plan.dayKeys.count { key -> byDate[key]?.kind != ShiftKind.VACATION && isWorkdayKey(key) }
    }
    val remaining = config.vacationDaysPerYear - taken - plannedOpen

    ListScreen(
        L("Ferienplanung"),
        actions = { IconButton(onClick = { creating = true }) { Icon(Icons.Filled.Add, L("Ferien planen")) } },
    ) {
        section(
            header = L("Ferienguthaben %s", year.toString()),
            footer = L("Geplante Ferien zählen mit ihren Werktagen (Montag bis Freitag ohne Feiertage). Den Anspruch stellst du unter Stunden und Saldo ein."),
        ) {
            WorkValueRow(L("Anspruch"), L("%s Tage", DayKey.hoursString(config.vacationDaysPerYear))); RowDivider()
            WorkValueRow(L("Im Plan eingetragen"), L("%d Tage", taken)); RowDivider()
            WorkValueRow(L("Geplant, noch nicht eingetragen"), L("%d Tage", plannedOpen)); RowDivider()
            WorkValueRow(L("Verbleibend"), L("%s Tage", DayKey.hoursString(remaining)), bold = true, valueColor = if (remaining < 0) Tok.red else Tok.label)
        }

        if (plans.isEmpty()) {
            item {
                EmptyState(
                    Icons.Filled.BeachAccess, L("Noch keine Ferien geplant"),
                    L("Lege einen Ferienblock an. Du kannst ihn später anpassen und mit einem Tipp im Plan eintragen."),
                )
            }
        } else {
            section {
                plans.forEachIndexed { i, plan ->
                    androidx.compose.runtime.key(plan.uuid) {
                        WorkSwipeRow(
                            leading = WorkSwipeAction(Icons.Filled.EventAvailable, L("Im Plan eintragen"), Tok.green) { toAssign = plan },
                            trailing = WorkSwipeAction(Icons.Filled.Delete, L("Löschen"), Tok.red) { Store.deleteVacation(plan.uuid) },
                        ) {
                            VacationPlanRow(plan, byDate, onClick = { editing = plan.uuid })
                        }
                    }
                    if (i < plans.lastIndex) RowDivider()
                }
            }
        }
        message?.let { m -> section { Text(m, style = MaterialTheme.typography.bodySmall, color = Tok.secondary, modifier = Modifier.padding(16.dp)) } }
    }

    if (creating) VacationEditSheet(null) { creating = false }
    editing?.let { id ->
        val plan = Store.data.vacations.firstOrNull { it.uuid == id }
        if (plan != null) VacationEditSheet(plan) { editing = null }
    }

    toAssign?.let { plan ->
        val conflicts = plan.dayKeys.count { byDate[it]?.kind?.isWork == true }
        AlertDialog(
            onDismissRequest = { toAssign = null },
            title = { Text(L("Ferien im Plan eintragen?")) },
            text = {
                Text(if (conflicts > 0) L("%d eingeteilte Schichten werden durch Ferien ersetzt.", conflicts) else L("Die Tage werden mit der Schichtart «Ferien» eingetragen."))
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { message = assignVacation(plan, weekdaysOnly = false); toAssign = null }) { Text(L("Alle Tage eintragen")) }
                    TextButton(onClick = { message = assignVacation(plan, weekdaysOnly = true); toAssign = null }) { Text(L("Nur Montag bis Freitag ohne Feiertage")) }
                    TextButton(onClick = { toAssign = null }) { Text(L("Abbrechen")) }
                }
            },
        )
    }
}

/** Enters the block with the vacation shift type. Returns the message to show (null on success). */
private fun assignVacation(plan: VacationPlan, weekdaysOnly: Boolean): String? {
    val type: ShiftType = Store.types.firstOrNull { it.kind == ShiftKind.VACATION }
        ?: return L("Es gibt keine Schichtart «Ferien». Lege unter Schichtarten zuerst eine ganztägige Schichtart «Ferien» an.")
    val days = plan.dayKeys.filter { !weekdaysOnly || isWorkdayKey(it) }
    if (days.isNotEmpty()) Store.assign(type.uuid, days)
    return null
}

@Composable
private fun VacationPlanRow(plan: VacationPlan, byDate: Map<String, ShiftType>, onClick: () -> Unit) {
    val conflicts = plan.dayKeys.count { byDate[it]?.kind?.isWork == true }
    val entered = plan.dayKeys.isNotEmpty() && plan.dayKeys.all { byDate[it]?.kind == ShiftKind.VACATION }
    val color = plan.statusColor
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(plan.title.ifEmpty { L("Ferien") }, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Text(
                plan.statusTitle, color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(CircleShape).background(color.copy(alpha = 0.18f)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        val a = DayKey.date(plan.startDate)
        val b = DayKey.date(plan.endDate)
        if (a != null && b != null) Text("${Fmt.weekdayDate(a)} – ${Fmt.weekdayDate(b)}", style = MaterialTheme.typography.bodyMedium, color = Tok.secondary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(L("%d Werktage", plan.workdays), style = MaterialTheme.typography.bodySmall)
            if (entered) {
                WorkIconLabel(Icons.Filled.CheckCircle, L("Im Plan eingetragen"), Tok.green)
            } else if (conflicts > 0) {
                WorkIconLabel(Icons.Filled.Warning, L("%d Tage mit Schichten", conflicts), Tok.orange)
            }
        }
        if (plan.note.isNotEmpty()) Text(plan.note, style = MaterialTheme.typography.bodySmall, color = Tok.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun WorkIconLabel(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, null, tint = color, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

// ---- Edit sheet ---------------------------------------------------------------------------------------------------

/** Create or edit a vacation block (VacationEditSheet). */
@Composable
private fun VacationEditSheet(plan: VacationPlan?, onDismiss: () -> Unit) {
    val today = DayKey.todayDate
    var title by remember { mutableStateOf(plan?.title ?: "") }
    var from by remember { mutableStateOf(plan?.let { DayKey.date(it.startDate) } ?: today) }
    var to by remember { mutableStateOf(plan?.let { DayKey.date(it.endDate) } ?: from) }
    var status by remember { mutableStateOf(plan?.status ?: VacationPlan.PLANNED) }
    var note by remember { mutableStateOf(plan?.note ?: "") }

    val end: LocalDate = if (to.isBefore(from)) from else to
    val preview = VacationPlan(startDate = DayKey.key(from), endDate = DayKey.key(end))
    val byDate = Store.typesByDate
    val conflicts = preview.dayKeys.count { byDate[it]?.kind?.isWork == true }

    WorkFormSheet(
        title = if (plan == null) L("Ferien planen") else L("Ferien anpassen"),
        onDismiss = onDismiss,
        onSave = {
            val base = plan ?: VacationPlan()
            Store.upsertVacation(base.copy(title = title, startDate = DayKey.key(from), endDate = DayKey.key(end), status = status, note = note))
            onDismiss()
        },
    ) {
        Section {
            WorkTextRow(L("Titel (z. B. Sommerferien)"), title) { title = it }
            RowDivider()
            WorkDateRow(L("Von"), from) { from = it; if (to.isBefore(it)) to = it }
            RowDivider()
            WorkDateRow(L("Bis"), end, min = from) { to = it }
            RowDivider()
            WorkSegmented(
                listOf(VacationPlan.PLANNED to L("Geplant"), VacationPlan.REQUESTED to L("Beantragt"), VacationPlan.APPROVED to L("Bewilligt")),
                status,
            ) { status = it }
            RowDivider()
            WorkTextRow(L("Notiz (optional)"), note, singleLine = false) { note = it }
        }
        Section {
            WorkValueRow(L("Kalendertage"), preview.dayKeys.size.toString()); RowDivider()
            WorkValueRow(L("Werktage (Mo–Fr ohne Feiertage)"), preview.workdays.toString())
            if (conflicts > 0) {
                RowDivider()
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    WorkIconLabel(Icons.Filled.Warning, L("%d Tage mit eingeteilten Schichten", conflicts), Tok.orange)
                }
            }
        }
        if (plan != null) {
            Section {
                ListRow(L("Ferienblock löschen"), titleColor = Tok.red, onClick = { Store.deleteVacation(plan.uuid); onDismiss() })
            }
        }
    }
}
