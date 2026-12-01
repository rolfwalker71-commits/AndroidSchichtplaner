package ch.rolfwalker.shiftplanner.data

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.ui.ShiftTheme
import ch.rolfwalker.shiftplanner.ui.Tabs

/**
 * Translucent dialog over the app for files opened from other apps (MainActivity → DeepLinks → PlanShare):
 * confirms a received plan, or asks before restoring a received backup.
 */
class IncomingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val item = PlanShare.incoming
        if (item == null) { finish(); return }
        setContent {
            ShiftTheme {
                var result by remember { mutableStateOf<String?>(null) }
                val close = { PlanShare.incoming = null; finish() }
                when {
                    result != null -> AlertDialog(
                        onDismissRequest = close,
                        title = { Text(L("Backup")) },
                        text = { Text(result!!) },
                        confirmButton = { TextButton(onClick = close) { Text(tr("OK", "OK")) } },
                    )
                    item is PlanShare.Incoming.PlanReceived -> AlertDialog(
                        onDismissRequest = close,
                        title = { Text(tr("Geteilter Plan empfangen", "Shared plan received")) },
                        text = {
                            Text(
                                if (item.replaced) tr("«%s» wurde aktualisiert (%d Schichten). Heute, Woche und Monat können den Plan anzeigen.",
                                    "“%s” was updated (%d shifts). Today, Week and Month can show the plan.", item.plan.title, item.plan.shifts.size)
                                else tr("«%s» wurde gespeichert (%d Schichten). Heute, Woche und Monat können den Plan anzeigen.",
                                    "“%s” was saved (%d shifts). Today, Week and Month can show the plan.", item.plan.title, item.plan.shifts.size),
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                Settings.set(Settings.Key.displayedPlan, item.plan.id)
                                Tabs.selected = 0
                                close()
                            }) { Text(tr("Anzeigen", "Show")) }
                        },
                        dismissButton = { TextButton(onClick = close) { Text(tr("OK", "OK")) } },
                    )
                    item is PlanShare.Incoming.BackupReceived -> AlertDialog(
                        onDismissRequest = close,
                        title = { Text(tr("Backup wiederherstellen?", "Restore backup?")) },
                        text = {
                            Text(listOfNotNull(item.name, L("Beim Import werden Schichtarten und Schichten zusammengeführt. Bestehende Schichten an denselben Tagen werden überschrieben.")).joinToString("\n\n"))
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                result = try {
                                    val (types, shifts) = Backup.restore(item.text)
                                    L("Importiert: %d Schichtarten neu, %d Schichten.", types, shifts)
                                } catch (e: Exception) {
                                    e.message ?: L("Die Datei ist kein gültiges Shiftplanner-Backup.")
                                }
                            }) { Text(tr("Importieren", "Import")) }
                        },
                        dismissButton = { TextButton(onClick = close) { Text(L("Abbrechen")) } },
                    )
                    item is PlanShare.Incoming.Failed -> AlertDialog(
                        onDismissRequest = close,
                        title = { Text(L("Plan teilen")) },
                        text = { Text(item.message) },
                        confirmButton = { TextButton(onClick = close) { Text(tr("OK", "OK")) } },
                    )
                }
            }
        }
    }
}
