package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.data.Export
import ch.rolfwalker.shiftplanner.data.FileShare
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.section
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/** Month plan and shifts to share: PDF, image, calendar file (ExportView.swift). Files are built when tapped. */
@Composable
fun ExportScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var monthKey by rememberSaveable { mutableStateOf(DayKey.key(DayKey.monthStart(DayKey.todayDate))) }
    val month = LocalDate.parse(monthKey)
    var busy by remember { mutableStateOf<String?>(null) }
    val prefix = monthKey.take(7)
    val hours = Store.current.filter { it.date.startsWith(prefix) }.sumOf { it.type.netHours }

    fun share(id: String, mime: String, build: () -> File?) {
        if (busy != null) return
        busy = id
        scope.launch {
            val f = withContext(Dispatchers.Default) { build() }
            busy = null
            if (f != null) FileShare.share(ctx, f, mime)
        }
    }

    ListScreen(L("Exportieren")) {
        section {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { monthKey = DayKey.key(month.minusMonths(1)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, tint = Tok.accent) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(Fmt.monthYear(month), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                    Text(L("%s Std. geplant", DayKey.hoursString(hours)), color = Tok.secondary, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { monthKey = DayKey.key(month.plusMonths(1)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Tok.accent) }
            }
        }
        section(
            header = L("Monatsplan teilen"),
            footer = L("Praktisch für den Kühlschrank oder die Familie: Das PDF eignet sich zum Drucken, das Bild zum Versenden per Nachricht."),
        ) {
            ShareRow(Icons.Filled.PictureAsPdf, Tok.red, L("Monatsplan als PDF"), busy == "pdf") {
                share("pdf", "application/pdf") { Export.pdf(ctx, month) }
            }
            RowDivider(52.dp)
            ShareRow(Icons.Filled.Image, Tok.blue, L("Monatsplan als Bild"), busy == "png") {
                share("png", "image/png") { Export.png(ctx, month) }
            }
        }
        section(
            header = L("Kalenderdatei"),
            footer = L("Die .ics-Datei lässt sich in jeden Kalender importieren, auch bei Personen ohne diese App."),
        ) {
            ShareRow(Icons.Filled.EditCalendar, Tok.orange, L("Kalenderdatei dieses Monats (.ics)"), busy == "icsMonth") {
                share("icsMonth", "text/calendar") { Export.ics(ctx, prefix, "Shiftplanner ${Fmt.monthYear(month)}") }
            }
            RowDivider(52.dp)
            ShareRow(Icons.Filled.CalendarMonth, Tok.orange, L("Kalenderdatei aller Schichten (.ics)"), busy == "icsAll") {
                share("icsAll", "text/calendar") { Export.ics(ctx, "", "Shiftplanner") }
            }
        }
    }
}

@Composable
private fun ShareRow(icon: ImageVector, tint: Color, title: String, busy: Boolean, onClick: () -> Unit) =
    ListRow(
        title,
        titleColor = Tok.accent,
        leading = { Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp)) },
        trailing = if (busy) ({ CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) }) else null,
        onClick = onClick,
    )
