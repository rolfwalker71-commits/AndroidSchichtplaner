package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Celebration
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.Holidays
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.ui.ChevronButton
import ch.rolfwalker.shiftplanner.ui.DayPickerSheet
import ch.rolfwalker.shiftplanner.ui.IconLabel
import ch.rolfwalker.shiftplanner.ui.IosFont
import ch.rolfwalker.shiftplanner.ui.Screen
import ch.rolfwalker.shiftplanner.ui.ShiftRowContent
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.colorOf
import ch.rolfwalker.shiftplanner.ui.horizontalSwipe
import ch.rolfwalker.shiftplanner.ui.secondaryFill
import java.time.LocalDate

/** Woche: 7 rows with shift image, name, times; swipe or arrows change the week (WeekView.swift). */
@Composable
fun WeekScreen() {
    var weekStart by rememberSaveable { mutableStateOf(DayKey.weekStart(DayKey.todayDate)) }
    var picked by remember { mutableStateOf<String?>(null) }
    val shared = displayedSharedPlan()
    val byDate = Store.typesByDate

    Screen(
        L("Woche"),
        leading = { PlanPickerMenu() },
        actions = { TextButton(onClick = { weekStart = DayKey.weekStart(DayKey.todayDate) }) { Text(L("Heute"), color = Tok.accent, fontSize = IosFont.body) } },
    ) { pad ->
        AnimatedContent(weekStart, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "week") { ws ->
            val days = (0L until 7L).map { ws.plusDays(it) }
            val hours = shared?.hours(days) ?: days.sumOf { byDate[DayKey.key(it)]?.netHours ?: 0.0 }
            Column(
                Modifier.fillMaxSize().padding(top = pad.calculateTopPadding())
                    .horizontalSwipe { weekStart = weekStart.plusWeeks(it.toLong()) }
                    .verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (shared != null) SharedPlanBanner(shared)
                WeekHeader(ws, hours) { weekStart = weekStart.plusWeeks(it.toLong()) }
                if (shared != null) {
                    val sharedByDate = shared.shiftsByDate
                    val vacations = shared.vacationStatusByDay
                    days.forEach { day -> SharedWeekRow(shared, day, sharedByDate[DayKey.key(day)], vacations[DayKey.key(day)]) }
                } else {
                    days.forEach { day -> WeekRow(day, byDate[DayKey.key(day)]) { picked = it } }
                }
            }
        }
    }

    picked?.let { key -> DayPickerSheet(key, byDate[key]) { picked = null } }
}

@Composable
private fun WeekHeader(weekStart: LocalDate, hours: Double, onShift: (Int) -> Unit) {
    val end = weekStart.plusDays(6)
    val kw = DayKey.weekOfYear(weekStart)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ChevronButton(left = true) { onShift(-1) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(L("KW %d", kw), fontSize = IosFont.headline, fontWeight = FontWeight.SemiBold, color = Tok.label)
            Text("${Fmt.date(weekStart)} – ${Fmt.date(end)} · ${L("%s Std.", DayKey.hoursString(hours))}", fontSize = IosFont.caption, color = Tok.secondary)
        }
        ChevronButton(left = false) { onShift(1) }
    }
}

@Composable
private fun WeekRow(day: LocalDate, type: ShiftType?, onPick: (String) -> Unit) {
    val key = DayKey.key(day)
    val isToday = key == DayKey.today
    val holiday = Holidays.name(key)
    val bg = type?.let { colorOf(it.colorHex).copy(alpha = 0.16f) } ?: secondaryFill(0.08f)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 70.dp).clip(RoundedCornerShape(16.dp)).background(bg)
            .let { if (isToday) it.border(2.dp, Tok.accent, RoundedCornerShape(16.dp)) else it }
            .clickable { onPick(key) }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        WeekDayColumn(day, holiday != null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (type != null) ShiftRowContent(type, artSize = 58.dp)
            else Text("–", color = Tok.tertiary, fontSize = IosFont.body)
            if (holiday != null) IconLabel(Icons.Filled.Celebration, holiday, Tok.red, IosFont.caption)
        }
    }
}
