package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SupervisedUserCircle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.DisplayedPlan
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.Holidays
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.SharedPlanSnapshot
import ch.rolfwalker.shiftplanner.core.SharedPlanStore
import ch.rolfwalker.shiftplanner.core.SharedShiftEntry
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.VacationPlan
import ch.rolfwalker.shiftplanner.ui.DayNumber
import ch.rolfwalker.shiftplanner.ui.IconLabel
import ch.rolfwalker.shiftplanner.ui.IosFont
import ch.rolfwalker.shiftplanner.ui.MonthCells
import ch.rolfwalker.shiftplanner.ui.RelativeTimeText
import ch.rolfwalker.shiftplanner.ui.ShiftArt
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.WeekdayHeader
import ch.rolfwalker.shiftplanner.ui.cellFill
import ch.rolfwalker.shiftplanner.ui.colorOf
import ch.rolfwalker.shiftplanner.ui.monthArtSize
import ch.rolfwalker.shiftplanner.ui.readableForeground
import ch.rolfwalker.shiftplanner.ui.secondaryFill
import ch.rolfwalker.shiftplanner.ui.vacationColor
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/*
 * Showing a shared plan (read-only) in Heute, Woche and Monat (port of SharedPlanDisplay.swift). On the device of the
 * person a plan was shared with there is often no own plan; the tabs would stay empty otherwise.
 */

/** The plan the planning tabs show right now (null = own plan). Recomposes on settings / store / shared plan changes. */
@Composable
fun displayedSharedPlan(): SharedPlanSnapshot? {
    Settings.revision
    Store.data
    SharedPlanStore.plans
    return DisplayedPlan.shared()
}

/** Choice in the bar: own plan or a shared plan. Only shown when someone shared a plan with me. */
@Composable
fun PlanPickerMenu() {
    Settings.revision
    if (SharedPlanStore.plans.isEmpty()) return
    val shown = displayedSharedPlan()
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = L("Plan") }) {
            Icon(if (shown == null) Icons.Filled.AccountCircle else Icons.Filled.SupervisedUserCircle, null, tint = Tok.accent)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Tok.card) {
            val selectedId = shown?.id ?: Settings.PlanChoice.own
            PickerItem(L("Mein Plan"), Icons.Filled.Person, selectedId == Settings.PlanChoice.own) {
                Settings.set(Settings.Key.displayedPlan, Settings.PlanChoice.own); open = false
            }
            SharedPlanStore.plans.forEach { plan ->
                PickerItem(plan.title, Icons.Filled.People, selectedId == plan.id) {
                    Settings.set(Settings.Key.displayedPlan, plan.id); open = false
                }
            }
        }
    }
}

@Composable
private fun PickerItem(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(title, color = Tok.label) },
        onClick = onClick,
        leadingIcon = { Box(Modifier.width(20.dp)) { if (selected) Icon(Icons.Filled.Check, null, tint = Tok.label, modifier = Modifier.size(18.dp)) } },
        trailingIcon = { Icon(icon, null, tint = Tok.label) },
    )
}

/** Header line above a shared plan. */
@Composable
fun SharedPlanBanner(plan: SharedPlanSnapshot) {
    val updated = LocalDateTime.ofInstant(Instant.ofEpochMilli(plan.updatedAt), ZoneId.systemDefault())
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Tok.card).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Filled.People, null, tint = Tok.accent, modifier = Modifier.size(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(plan.title, fontSize = IosFont.subheadline, fontWeight = FontWeight.SemiBold, color = Tok.label)
            Text(L("Nur lesbar · aktualisiert %s", "${Fmt.date(updated.toLocalDate())} ${Fmt.time(updated)}"), fontSize = IosFont.caption, color = Tok.secondary)
        }
    }
}

// ---- Helpers on the snapshot (extensions in SharedPlanDisplay.swift) ---------------------------------------------

fun SharedPlanSnapshot.image(shift: SharedShiftEntry) = SharedPlanStore.bitmap(id, shift.imageKey)

fun SharedPlanSnapshot.hours(days: List<LocalDate>): Double {
    val byDate = shiftsByDate
    return days.sumOf { byDate[DayKey.key(it)]?.hours ?: 0.0 }
}

fun SharedPlanSnapshot.hoursInMonth(month: LocalDate): Double {
    val prefix = DayKey.key(month).take(7)
    return shifts.filter { it.date.startsWith(prefix) }.sumOf { it.hours ?: 0.0 }
}

val SharedShiftEntry.detail: String
    get() {
        if (allDay) return L("ganztags")
        val h = hours
        if (h == null || h <= 0) return timeRange
        return "$timeRange · ${L("%s Std.", DayKey.hoursString(h))}"
    }

/** Start of the shift (iOS stores it as Date; here day + "HH:mm"). */
val SharedShiftEntry.start: LocalDateTime?
    get() {
        if (allDay) return null
        val d = DayKey.date(date) ?: return null
        val m = startTime?.let(ch.rolfwalker.shiftplanner.core.TimeMath::minutes) ?: return null
        return d.atStartOfDay().plusMinutes(m.toLong())
    }

// ---- Heute -------------------------------------------------------------------------------------------------------

@Composable
fun SharedTodayContent(plan: SharedPlanSnapshot, modifier: Modifier = Modifier) {
    val byDate = plan.shiftsByDate
    val vacations = plan.vacationStatusByDay
    val today = DayKey.today
    val tomorrow = DayKey.key(DayKey.todayDate.plusDays(1))
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SharedPlanBanner(plan)
        SharedDayCard(plan, L("Heute"), today, byDate[today], vacations[today])
        val now = LocalDateTime.now()
        val next = plan.shifts.sortedBy { it.date }.firstOrNull { (it.start ?: LocalDateTime.MIN) > now }
        val start = next?.start
        if (next != null && start != null) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Tok.card).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(L("NÄCHSTE SCHICHT"), fontSize = IosFont.caption, fontWeight = FontWeight.SemiBold, color = Tok.secondary)
                RelativeTimeText(start, IosFont.title2, FontWeight.SemiBold)
                Text("${next.code} · ${Fmt.weekdayDate(start.toLocalDate())}, ${next.timeRange}", color = Tok.secondary, fontSize = IosFont.body)
            }
        }
        SharedDayCard(plan, L("Morgen"), tomorrow, byDate[tomorrow], vacations[tomorrow])
    }
}

@Composable
private fun SharedDayCard(plan: SharedPlanSnapshot, title: String, key: String, shift: SharedShiftEntry?, vacation: String?) {
    val holiday = Holidays.name(key)
    val bg = shift?.let { colorOf(it.colorHex).copy(alpha = 0.18f) } ?: secondaryFill(0.1f)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(bg).padding(14.dp)) {
        if (shift != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                ShiftArt(shift.code, shift.colorHex, plan.image(shift), size = 112.dp)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                    Text(title.uppercase(), fontSize = IosFont.caption, fontWeight = FontWeight.SemiBold, color = Tok.secondary)
                    if (holiday != null) IconLabel(Icons.Filled.Celebration, holiday, Tok.red, IosFont.subheadline)
                    Text(shift.name, fontSize = IosFont.title3, fontWeight = FontWeight.SemiBold, color = Tok.label)
                    Text(shift.detail, color = Tok.secondary, fontSize = IosFont.body)
                    if (vacation != null) SharedVacationLabel(vacation)
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Text(title.uppercase(), fontSize = IosFont.caption, fontWeight = FontWeight.SemiBold, color = Tok.secondary)
                if (holiday != null) IconLabel(Icons.Filled.Celebration, holiday, Tok.red, IosFont.subheadline)
                if (vacation != null) SharedVacationLabel(vacation) else Text(L("Nichts eingeteilt"), color = Tok.secondary, fontSize = IosFont.body)
            }
        }
    }
}

@Composable
fun SharedVacationLabel(status: String?) {
    val title = when (status) {
        VacationPlan.APPROVED -> L("Ferien bewilligt")
        VacationPlan.REQUESTED -> L("Ferien beantragt")
        else -> L("Ferien geplant")
    }
    IconLabel(Icons.Filled.BeachAccess, title, vacationColor(status), IosFont.caption)
}

// ---- Woche -------------------------------------------------------------------------------------------------------

@Composable
fun SharedWeekRow(plan: SharedPlanSnapshot, day: LocalDate, shift: SharedShiftEntry?, vacation: String?) {
    val key = DayKey.key(day)
    val holiday = Holidays.name(key)
    val bg = shift?.let { colorOf(it.colorHex).copy(alpha = 0.16f) } ?: secondaryFill(0.08f)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 70.dp).clip(RoundedCornerShape(16.dp)).background(bg)
            .let { if (key == DayKey.today) it.border(2.dp, Tok.accent, RoundedCornerShape(16.dp)) else it }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        WeekDayColumn(day, holiday != null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (shift != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val image = plan.image(shift)
                    ShiftArt(shift.code, shift.colorHex, image, size = 58.dp, showCode = image != null)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(shift.name, fontSize = IosFont.body, fontWeight = FontWeight.SemiBold, color = Tok.label)
                        Text(shift.detail, fontSize = IosFont.subheadline, color = Tok.secondary)
                    }
                }
            } else if (vacation == null) {
                Text("–", color = Tok.tertiary, fontSize = IosFont.body)
            }
            if (vacation != null) SharedVacationLabel(vacation)
            if (holiday != null) IconLabel(Icons.Filled.Celebration, holiday, Tok.red, IosFont.caption)
        }
    }
}

/** "Mo / 6" column at the left of a week row. */
@Composable
internal fun WeekDayColumn(day: LocalDate, holiday: Boolean) {
    Column(Modifier.width(44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(Fmt.weekdayShort(day), fontSize = IosFont.caption, color = Tok.secondary, maxLines = 1, overflow = TextOverflow.Clip)
        Text(Fmt.dayNumber(day), fontSize = IosFont.title3, fontWeight = FontWeight.SemiBold, color = if (holiday) Tok.red else Tok.label)
    }
}

// ---- Monat -------------------------------------------------------------------------------------------------------

@Composable
fun SharedMonthGrid(plan: SharedPlanSnapshot, month: LocalDate, cellHeight: Dp = 62.dp) {
    val byDate = plan.shiftsByDate
    val vacations = plan.vacationStatusByDay
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val art = monthArtSize(cellHeight.value, maxWidth.value).dp
        val large = cellHeight.value > 90
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            WeekdayHeader()
            MonthCells(month, cellHeight) { day, m ->
                val key = DayKey.key(day)
                val isToday = key == DayKey.today
                val holiday = Holidays.name(key)
                val shift = byDate[key]
                val vacation = vacations[key]
                Box(
                    m.clip(RoundedCornerShape(12.dp)).background(cellFill())
                        .let { if (isToday) it.border(2.dp, Tok.accent, RoundedCornerShape(12.dp)) else it }
                        .semantics(mergeDescendants = true) { contentDescription = holiday?.let { "${Fmt.weekdayDate(day)}, $it" } ?: Fmt.weekdayDate(day) },
                ) {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        DayNumber(day, isToday, holiday != null, large)
                        if (shift != null) {
                            val image = plan.image(shift)
                            if (image != null) {
                                ShiftArt(shift.code, shift.colorHex, image, size = art)
                            } else {
                                val color = colorOf(shift.colorHex)
                                Box(Modifier.scale(if (large) 1.4f else 1f)) {
                                    Text(
                                        shift.code, fontSize = IosFont.caption, fontWeight = FontWeight.Bold, maxLines = 1, color = color.readableForeground,
                                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(color).padding(horizontal = 6.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        } else if (vacation != null) {
                            Icon(Icons.Filled.BeachAccess, null, tint = vacationColor(vacation), modifier = Modifier.size(15.dp))
                        }
                        Spacer(Modifier.weight(1f))
                    }
                    if (vacation != null && shift != null) {
                        Icon(Icons.Filled.BeachAccess, null, tint = vacationColor(vacation), modifier = Modifier.align(Alignment.TopStart).padding(5.dp).size(11.dp))
                    }
                }
            }
        }
    }
}
