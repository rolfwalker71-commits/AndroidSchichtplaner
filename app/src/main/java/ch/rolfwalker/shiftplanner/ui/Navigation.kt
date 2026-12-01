package ch.rolfwalker.shiftplanner.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.ui.screens.MonthScreen
import ch.rolfwalker.shiftplanner.ui.screens.MoreScreen
import ch.rolfwalker.shiftplanner.ui.screens.PlanScreen
import ch.rolfwalker.shiftplanner.ui.screens.TodayScreen
import ch.rolfwalker.shiftplanner.ui.screens.WeekScreen

/** Tabs of the app (RootView.swift): Heute, Woche, Monat, Einteilen, Mehr – each with its own navigation stack. */
object Tabs {
    /** Selected tab index; deep links (widgets, notifications) set it. */
    var selected by mutableIntStateOf(0)
}

private data class TabDef(val title: String, val icon: ImageVector, val color: @Composable () -> Color, val content: @Composable () -> Unit)

@Composable
fun MainTabs() {
    val tabs = listOf(
        TabDef(L("Heute"), Icons.Filled.WbSunny, { Tok.orange }) { TodayScreen() },
        TabDef(L("Woche"), Icons.Filled.ViewWeek, { Tok.blue }) { WeekScreen() },
        TabDef(L("Monat"), Icons.Filled.CalendarMonth, { Tok.red }) { MonthScreen() },
        TabDef(L("Einteilen"), Icons.Filled.EditCalendar, { Tok.purple }) { PlanScreen() },
        TabDef(L("Mehr"), Icons.Filled.MoreHoriz, { Tok.teal }) { MoreScreen() },
    )
    val stacks = remember { List(tabs.size) { NavStack() } }
    Scaffold(
        containerColor = Tok.background,
        bottomBar = {
            NavigationBar(containerColor = Tok.card) {
                tabs.forEachIndexed { i, t ->
                    val c = t.color()
                    NavigationBarItem(
                        selected = Tabs.selected == i,
                        onClick = { if (Tabs.selected == i) stacks[i].popToRoot() else Tabs.selected = i },
                        icon = { Icon(t.icon, t.title, tint = c) },
                        label = { Text(t.title) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = c.copy(alpha = 0.15f)),
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding())) {
            val i = Tabs.selected
            androidx.compose.runtime.key(i) { NavHostStack(stacks[i]) { tabs[i].content() } }
        }
    }
}
