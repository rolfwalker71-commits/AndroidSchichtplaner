package ch.rolfwalker.shiftplanner.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.RecentActors
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.SharedPlanSnapshot
import ch.rolfwalker.shiftplanner.core.SharedPlanStore
import ch.rolfwalker.shiftplanner.data.Backup
import ch.rolfwalker.shiftplanner.data.FileShare
import ch.rolfwalker.shiftplanner.data.PlanShare
import ch.rolfwalker.shiftplanner.data.tr
import ch.rolfwalker.shiftplanner.ui.EmptyState
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Tabs
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.section
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Share the own plan read-only with partner or family, and the plans others shared with me (PlanSharingView.swift).
 * Android ↔ Android works with a `.shiftplan` file sent through any messenger instead of iCloud invitations.
 */
@Composable
fun PlanSharingScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val rev = Settings.revision
    var displayName by remember { mutableStateOf(Settings.string(Settings.Key.shareDisplayName) ?: Settings.string(Settings.Key.imagePerson, "") ?: "") }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<SharedPlanSnapshot?>(null) }
    var pendingBackup by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        PlanShare.handleBytes(ctx, FileShare.read(ctx, uri), FileShare.displayName(ctx, uri))
        when (val r = PlanShare.incoming) {
            is PlanShare.Incoming.PlanReceived -> { info = tr("«%s» wurde gespeichert (%d Schichten).", "“%s” was saved (%d shifts).", r.plan.title, r.plan.shifts.size); errorText = null }
            is PlanShare.Incoming.BackupReceived -> pendingBackup = r.text
            is PlanShare.Incoming.Failed -> { errorText = r.message; info = null }
            null -> {}
        }
        PlanShare.incoming = null
    }

    ListScreen(L("Plan teilen")) {
        section {
            Text(
                L("Partner oder Familie sehen deinen Plan in ihrer Shiftplanner-App, nur lesend. Übertragen werden Tag, Schichtcode, Name, Zeiten, Farbe, Schichtbild und die Ferienblöcke (Titel, Zeitraum, Status), sonst nichts."),
                color = Tok.secondary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp),
            )
        }

        section(
            header = L("Mein Plan"),
            footer = tr(
                "Der Plan wird als Datei geteilt, zum Beispiel per WhatsApp, Signal oder Mail. Nach Änderungen teilst du ihn einfach erneut: Die neue Datei ersetzt beim Empfänger den alten Stand.",
                "The plan is shared as a file, for example via WhatsApp, Signal or email. After changes simply share it again: the new file replaces the old state at the receiver.",
            ),
        ) {
            OutlinedTextField(
                displayName,
                { displayName = it; Settings.set(Settings.Key.shareDisplayName, it) },
                label = { Text(L("Name für die Freigabe (z. B. Plan von Anna)")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            rev.let { PlanShare.lastExport }?.let { last ->
                RowDivider()
                ListRow(tr("Zuletzt geteilt", "Last shared"), trailing = { Text(Fmt.dateTime(local(last)), color = Tok.secondary) })
            }
            RowDivider()
            ListRow(
                L("Plan teilen"),
                titleColor = if (busy) Tok.tertiary else Tok.accent,
                leading = { Icon(Icons.Filled.GroupAdd, null, tint = Tok.accent, modifier = Modifier.size(22.dp)) },
                onClick = if (busy) null else ({
                    busy = true; errorText = null
                    scope.launch {
                        val f = runCatching { withContext(Dispatchers.IO) { PlanShare.writeFile(ctx) } }
                        busy = false
                        f.onSuccess { FileShare.share(ctx, it, "application/octet-stream", it.nameWithoutExtension) }
                            .onFailure { errorText = it.message }
                    }
                }),
            )
            errorText?.let { RowDivider(); Text(it, color = Tok.red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp)) }
        }

        val plans = SharedPlanStore.plans
        section(
            header = L("Mit mir geteilte Pläne"),
            footer = tr(
                "Wenn dir jemand einen Plan schickt, öffnest du die .shiftplan-Datei auf diesem Gerät (oder wählst sie hier aus). Der Plan erscheint dann hier und in Heute, Woche und Monat.",
                "When someone sends you a plan, open the .shiftplan file on this device (or choose it here). The plan then appears here and in Today, Week and Month.",
            ),
        ) {
            if (plans.isEmpty()) {
                EmptyState(
                    Icons.Filled.RecentActors, L("Noch kein geteilter Plan"),
                    tr("Öffne die Datei, die dir jemand geschickt hat.", "Open the file someone sent you."),
                )
            }
            plans.forEachIndexed { i, plan ->
                if (i > 0) RowDivider()
                ListRow(
                    plan.title,
                    subtitle = tr("Zuletzt aktualisiert: %s", "Last updated: %s", Fmt.dateTime(local(plan.updatedAt))),
                    trailing = {
                        androidx.compose.foundation.layout.Row {
                            IconButton(onClick = {
                                Settings.set(Settings.Key.displayedPlan, plan.id)
                                Tabs.selected = 0
                            }) { Icon(Icons.Filled.Visibility, tr("Anzeigen", "Show"), tint = Tok.accent) }
                            IconButton(onClick = { confirmDelete = plan }) { Icon(Icons.Filled.Delete, L("Löschen"), tint = Tok.red) }
                        }
                    },
                )
            }
            run {
                if (plans.isNotEmpty()) RowDivider()
                ListRow(
                    tr("Datei wählen …", "Choose file …"),
                    titleColor = Tok.accent,
                    leading = { Icon(Icons.Filled.FileOpen, null, tint = Tok.accent, modifier = Modifier.size(22.dp)) },
                    onClick = { picker.launch(arrayOf("*/*")) },
                )
            }
            info?.let { RowDivider(); Text(it, color = Tok.secondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp)) }
        }
    }

    confirmDelete?.let { plan ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(L("Plan verlassen?")) },
            text = { Text(tr("«%s» wird von diesem Gerät entfernt. Schickt dir die Person den Plan erneut, erscheint er wieder.",
                "“%s” is removed from this device. If the person sends you the plan again, it appears again.", plan.title)) },
            confirmButton = {
                TextButton(onClick = { PlanShare.remove(ctx, plan.id); confirmDelete = null }) { Text(L("Plan verlassen"), color = Tok.red) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(L("Abbrechen")) } },
        )
    }

    pendingBackup?.let { text ->
        AlertDialog(
            onDismissRequest = { pendingBackup = null },
            title = { Text(tr("Backup wiederherstellen?", "Restore backup?")) },
            text = { Text(L("Beim Import werden Schichtarten und Schichten zusammengeführt. Bestehende Schichten an denselben Tagen werden überschrieben.")) },
            confirmButton = {
                TextButton(onClick = {
                    info = try {
                        val (types, shifts) = Backup.restore(text)
                        L("Importiert: %d Schichtarten neu, %d Schichten.", types, shifts)
                    } catch (e: Exception) { e.message }
                    pendingBackup = null
                }) { Text(tr("Importieren", "Import")) }
            },
            dismissButton = { TextButton(onClick = { pendingBackup = null }) { Text(L("Abbrechen")) } },
        )
    }
}

private fun local(millis: Long): LocalDateTime = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDateTime()
