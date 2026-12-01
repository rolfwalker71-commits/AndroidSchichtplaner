package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.HolidayRegion
import ch.rolfwalker.shiftplanner.core.Holidays
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.YearStats
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Section
import ch.rolfwalker.shiftplanner.ui.ShiftChip
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.ValueRow

/** Year overview (YearOverviewView.swift): nights, weekends, public holidays, days off and hours per year. */
@Composable
fun YearOverviewScreen() {
    var year by rememberSaveable { mutableIntStateOf(DayKey.todayDate.year) }
    val data = Store.data
    val byDate = remember(data) { Store.typesByDate }
    val stats = remember(data, year) { YearStats.compute(year, byDate) }
    val holidays = Holidays.list(year)
    val used = Store.types.filter { stats.perType[it.uuid] != null }

    ListScreen(L("Jahresübersicht")) {
        item {
            Section {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { year -= 1 }) { Icon(Icons.Filled.ChevronLeft, null, tint = Tok.accent) }
                    Spacer(Modifier.weight(1f))
                    Text("$year", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = Tok.label)
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { year += 1 }) { Icon(Icons.Filled.ChevronRight, null, tint = Tok.accent) }
                }
            }
        }
        item {
            val tiles = listOf(
                Tile(L("Arbeitstage"), "${stats.workDays}", Icons.Filled.Work, Tok.blue),
                Tile(L("Stunden"), DayKey.hoursString(stats.hours), Icons.Filled.Schedule, Tok.indigo),
                Tile(L("Nachtdienste"), "${stats.nightShifts}", Icons.Filled.NightsStay, Tok.purple),
                Tile(L("Frühdienste"), "${stats.earlyShifts}", Icons.Filled.LightMode, Tok.orange),
                Tile(L("Spätdienste"), "${stats.lateShifts}", Icons.Filled.WbTwilight, Tok.pink),
                Tile(L("Freie Tage"), "${stats.offDays}", Icons.Filled.Home, Tok.yellow),
                Tile(L("Ferientage"), "${stats.vacationDays}", Icons.Filled.BeachAccess, Tok.green),
                Tile(L("Ohne Eintrag"), "${stats.unplannedDays}", Icons.AutoMirrored.Filled.Help, Tok.gray),
            )
            // Adaptive grid (minimum 140 dp per tile, like GridItem(.adaptive(minimum: 140))).
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                val columns = maxOf(1, ((maxWidth + 10.dp) / 150.dp).toInt())
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    tiles.chunked(columns).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { TileView(it, Modifier.weight(1f)) }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        item {
            Section(L("Wochenenden")) {
                ValueRow(L("Gearbeitet"), L("%d von %d", stats.weekendsWorked, stats.weekendsTotal))
                RowDivider()
                ValueRow(L("Frei"), "${stats.weekendsFree}")
            }
        }
        item {
            Section(L("Feiertage"), footer = if (Holidays.region == HolidayRegion.NONE) L("Die Region der Feiertage stellst du unter Einstellungen ein.") else null) {
                ValueRow(L("Feiertage im Jahr"), "${stats.holidaysTotal}")
                RowDivider()
                ValueRow(L("Davon Mo–Fr"), "${stats.holidaysOnWeekdays}")
                RowDivider()
                ValueRow(L("An Feiertagen gearbeitet"), "${stats.holidaysWorked}")
                holidays.forEach { h ->
                    RowDivider()
                    ListRow(h.name, trailing = {
                        byDate[h.key]?.let { ShiftChip(it, compact = true) }
                        Text(Fmt.weekdayDate(h.date), color = Tok.secondary, style = MaterialTheme.typography.bodyMedium)
                    })
                }
            }
        }
        if (used.isNotEmpty()) item {
            Section(L("Nach Schichtart")) {
                used.forEachIndexed { i, t ->
                    if (i > 0) RowDivider()
                    ListRow(t.name, leading = { ShiftChip(t, compact = true) }, trailing = {
                        Text("${stats.perType[t.uuid] ?: 0}", color = Tok.secondary, style = MaterialTheme.typography.bodyLarge)
                    })
                }
            }
        }
    }
}

private data class Tile(val title: String, val value: String, val icon: ImageVector, val color: Color)

@Composable
private fun TileView(t: Tile, modifier: Modifier) {
    Column(
        modifier.background(t.color.copy(alpha = 0.14f), RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(t.icon, null, tint = t.color, modifier = Modifier.size(22.dp))
        Text(t.value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Tok.label)
        Text(t.title, style = MaterialTheme.typography.bodyMedium, color = Tok.secondary)
    }
}
