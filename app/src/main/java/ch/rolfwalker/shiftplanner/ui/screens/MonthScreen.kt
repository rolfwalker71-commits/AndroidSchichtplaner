package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.ui.DayPickerSheet
import ch.rolfwalker.shiftplanner.ui.IosFont
import ch.rolfwalker.shiftplanner.ui.MonthGrid
import ch.rolfwalker.shiftplanner.ui.MonthHeader
import ch.rolfwalker.shiftplanner.ui.MonthMath
import ch.rolfwalker.shiftplanner.ui.Screen
import ch.rolfwalker.shiftplanner.ui.Tok

/** Monat: month grid that fills the screen height (MonthView.swift). */
@Composable
fun MonthScreen() {
    var month by rememberSaveable { mutableStateOf(DayKey.monthStart(DayKey.todayDate)) }
    var picked by remember { mutableStateOf<String?>(null) }
    val shared = displayedSharedPlan()
    val data = Store.data
    val byDate = Store.typesByDate

    Screen(
        L("Monat"),
        leading = { PlanPickerMenu() },
        actions = { TextButton(onClick = { month = DayKey.monthStart(DayKey.todayDate) }) { Text(L("Heute"), color = Tok.accent, fontSize = IosFont.body) } },
    ) { pad ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding())) {
            val available = maxHeight.value
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (shared != null) {
                    SharedPlanBanner(shared)
                    MonthHeader(month, { month = it }, shared.hoursInMonth(month))
                    SharedMonthGrid(shared, month, MonthMath.cellHeight(available, month, reserved = 185f).dp)
                } else {
                    MonthHeader(month, { month = it }, MonthMath.hours(month))
                    MonthGrid(
                        month, byDate,
                        cellHeight = MonthMath.cellHeight(available, month, reserved = 125f).dp,
                        wishes = MonthMath.wishesByDay(data.wishes),
                        plannedVacation = MonthMath.vacationStatusByDay(data.vacations),
                        onTap = { picked = it },
                    )
                }
            }
        }
    }

    picked?.let { key -> DayPickerSheet(key, byDate[key]) { picked = null } }
}
