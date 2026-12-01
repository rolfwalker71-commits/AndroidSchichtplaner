package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.AlarmOn
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.LocalNav
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Section
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.WelcomeArt
import ch.rolfwalker.shiftplanner.ui.headerSection

/** "Mehr" tab (MoreView.swift): illustrated header and the list of all further screens. */
@Composable
fun MoreScreen() {
    val nav = LocalNav.current
    data class Entry(val title: String, val subtitle: String, val icon: ImageVector, val tint: Color, val open: () -> Unit)
    val entries = listOf(
        Entry(L("Schichtarten"), L("Codes, Zeiten und Farben"), Icons.AutoMirrored.Filled.ListAlt, Tok.blue) { nav.push { ShiftTypesScreen() } },
        Entry(L("Stunden und Saldo"), L("Soll, Ist, Zuschläge, Ferien"), Icons.Filled.AlarmOn, Tok.indigo) { nav.push { HoursScreen() } },
        Entry(L("Zeiterfassung"), L("Effektive Zeiten festhalten"), Icons.Filled.History, Tok.blue) { nav.push { TimeTrackingScreen() } },
        Entry(L("Ferienplanung"), L("Ferienblöcke planen"), Icons.Filled.BeachAccess, Tok.green) { nav.push { VacationScreen() } },
        Entry(L("Wunschfrei und Ferien"), L("Wünsche erfassen, Konflikte sehen"), Icons.Filled.FavoriteBorder, Tok.red) { nav.push { WishesScreen() } },
        Entry(L("Schichttausch"), L("Tausche mit Kolleginnen festhalten"), Icons.Filled.SwapHoriz, Tok.mint) { nav.push { SwapsScreen() } },
        Entry(L("Jahresübersicht"), L("Nächte, Wochenenden, Feiertage"), Icons.Filled.BarChart, Tok.orange) { nav.push { YearOverviewScreen() } },
        Entry(L("Plan teilen"), L("Partner oder Familie, nur lesend"), Icons.Filled.People, Tok.cyan) { nav.push { PlanSharingScreen() } },
        Entry(L("Exportieren"), L("PDF, Bild und Kalenderdatei"), Icons.Filled.IosShare, Tok.pink) { nav.push { ExportScreen() } },
        Entry(L("Dienstplan einlesen"), L("Monats-PDF prüfen und übernehmen"), Icons.Filled.DocumentScanner, Tok.purple) { nav.push { ImportScreen() } },
        Entry(L("Einstellungen"), L("Erinnerungen und Kalender"), Icons.Filled.Settings, Tok.gray) { nav.push { SettingsScreen() } },
        Entry(L("Hilfe"), L("Kurztour und Tipps"), Icons.AutoMirrored.Filled.HelpOutline, Tok.green) { nav.push { HelpScreen() } },
    )
    ListScreen(L("Mehr")) {
        item { UpdateSection() }
        headerSection { WelcomeArt() }
        item {
            Section {
                entries.forEachIndexed { i, e ->
                    if (i > 0) RowDivider(inset = 54.dp)
                    MoreRow(e.title, e.subtitle, e.icon, e.tint, e.open)
                }
            }
        }
    }
}

/** Row with colored icon, semibold title and secondary subtitle (Label with VStack in MoreView). */
@Composable
private fun MoreRow(title: String, subtitle: String, icon: ImageVector, tint: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = Tok.label)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Tok.secondary)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Tok.tertiary)
    }
}
