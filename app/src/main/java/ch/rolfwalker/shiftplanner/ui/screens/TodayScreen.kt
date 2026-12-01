package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreTime
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import ch.rolfwalker.shiftplanner.core.PlannedShift
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.services.AlarmService
import ch.rolfwalker.shiftplanner.ui.BorderedSmallButton
import ch.rolfwalker.shiftplanner.ui.DayPickerSheet
import ch.rolfwalker.shiftplanner.ui.IconLabel
import ch.rolfwalker.shiftplanner.ui.IosFont
import ch.rolfwalker.shiftplanner.ui.RelativeTimeText
import ch.rolfwalker.shiftplanner.ui.Screen
import ch.rolfwalker.shiftplanner.ui.ShiftArt
import ch.rolfwalker.shiftplanner.ui.ShiftImagePreview
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.colorOf
import ch.rolfwalker.shiftplanner.ui.onShiftImageLongPress
import ch.rolfwalker.shiftplanner.ui.secondaryFill
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Heute: today, the next shift (countdown) and tomorrow (TodayView.swift). Shows a shared plan if one is chosen. */
@Composable
fun TodayScreen() {
    // Redraw once the alarms were re-set after a plan change (alarmRevision / scheduledAlarms live in Settings).
    Settings.revision
    val shared = displayedSharedPlan()
    var picked by remember { mutableStateOf<String?>(null) }
    var timeDay by remember { mutableStateOf<String?>(null) }
    var previewing by remember { mutableStateOf<ShiftType?>(null) }

    Screen(L("Heute"), leading = { PlanPickerMenu() }) { pad ->
        val m = Modifier.padding(top = pad.calculateTopPadding())
        if (shared != null) SharedTodayContent(shared, m)
        else OwnTodayContent(m, onPick = { picked = it }, onTime = { timeDay = it }, onPreview = { previewing = it })
    }

    previewing?.let { ShiftImagePreview(it) { previewing = null } }
    timeDay?.let { TimeEntrySheet(it) { timeDay = null } }
    picked?.let { key -> DayPickerSheet(key, Store.typesByDate[key]) { picked = null } }
}

@Composable
private fun OwnTodayContent(modifier: Modifier, onPick: (String) -> Unit, onTime: (String) -> Unit, onPreview: (ShiftType) -> Unit) {
    val all = Store.current
    val byDate = all.associateBy { it.date }
    val todayKey = DayKey.today
    val tomorrowKey = DayKey.key(DayKey.todayDate.plusDays(1))
    val now = LocalDateTime.now()
    val next = all.firstOrNull { s -> s.start?.let { it > now } ?: false }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        DayCard(L("Heute"), todayKey, byDate[todayKey], onPick, onTime, onPreview)
        if (next != null) NextCard(next)
        DayCard(L("Morgen"), tomorrowKey, byDate[tomorrowKey], onPick, onTime, onPreview)
    }
}

@Composable
private fun DayCard(title: String, key: String, shift: PlannedShift?, onPick: (String) -> Unit, onTime: (String) -> Unit, onPreview: (ShiftType) -> Unit) {
    val holiday = Holidays.name(key)
    val type = shift?.type
    val bg = type?.let { colorOf(it.colorHex).copy(alpha = 0.18f) } ?: secondaryFill(0.1f)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(bg).clickable { onPick(key) }.padding(14.dp)) {
        if (type != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                // The title sits next to the image so the image can use the full card height.
                ShiftArt(type, size = 112.dp, modifier = Modifier.onShiftImageLongPress(type, onTap = { onPick(key) }, onPreview = onPreview))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title.uppercase(), fontSize = IosFont.caption, fontWeight = FontWeight.SemiBold, color = Tok.secondary)
                    if (holiday != null) IconLabel(Icons.Filled.Celebration, holiday, Tok.red, IosFont.subheadline)
                    Text(type.name, fontSize = IosFont.title3, fontWeight = FontWeight.SemiBold, color = Tok.label)
                    Text(
                        if (type.allDay) L("ganztags") else "${type.timeRange} · ${L("%s Std.", DayKey.hoursString(type.netHours))}",
                        color = Tok.secondary, fontSize = IosFont.body,
                    )
                    if (!type.allDay && key <= DayKey.today) TimeButton(key, onTime)
                    AlarmService.alarm(key)?.let { alarm ->
                        val fire = LocalDateTime.ofInstant(Instant.ofEpochMilli(alarm.fire), ZoneId.systemDefault())
                        IconLabel(Icons.Filled.Alarm, L("Wecker %s", Fmt.time(fire)), Tok.orange, IosFont.caption)
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title.uppercase(), fontSize = IosFont.caption, fontWeight = FontWeight.SemiBold, color = Tok.secondary)
                if (holiday != null) IconLabel(Icons.Filled.Celebration, holiday, Tok.red, IosFont.subheadline)
                IconLabel(Icons.Outlined.AddCircleOutline, L("Nichts eingeteilt"), Tok.secondary, IosFont.body, fontWeight = null)
            }
        }
    }
}

/** Quick access to the time entry of the day. */
@Composable
private fun TimeButton(key: String, onTime: (String) -> Unit) {
    val entry = Store.timeEntry(key)
    if (entry != null) BorderedSmallButton(Icons.Filled.CheckCircle, entry.timeRange) { onTime(key) }
    else BorderedSmallButton(Icons.Filled.MoreTime, L("Zeiten erfassen")) { onTime(key) }
}

@Composable
private fun NextCard(shift: PlannedShift) {
    val start = shift.start ?: return
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Tok.card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(L("NÄCHSTE SCHICHT"), fontSize = IosFont.caption, fontWeight = FontWeight.SemiBold, color = Tok.secondary)
        RelativeTimeText(start, IosFont.title2, FontWeight.SemiBold)
        Text("${shift.type.code} · ${Fmt.weekdayDate(start.toLocalDate())}, ${shift.type.timeRange}", color = Tok.secondary, fontSize = IosFont.body)
    }
}
