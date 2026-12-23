package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.data.FileShare
import ch.rolfwalker.shiftplanner.data.tr
import ch.rolfwalker.shiftplanner.services.ServerSync
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.ValueRow
import ch.rolfwalker.shiftplanner.ui.section
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId

/** One line for the settings: state of the server sync. */
@Composable
internal fun serverSummary(): String {
    val st = ServerSync.status
    return when {
        st is ServerSync.Status.Failed -> st.message
        !ServerSync.connected -> tr("Nicht verbunden", "Not connected")
        ServerSync.lastSync == 0L -> tr("Verbunden", "Connected")
        else -> tr("Zuletzt abgeglichen: %s", "Last synced: %s", lastSyncText())
    }
}

private fun lastSyncText() = Fmt.dateTime(Instant.ofEpochMilli(ServerSync.lastSync).atZone(ZoneId.systemDefault()).toLocalDateTime())

/** Connect this device to the server, see the state, sync now, disconnect. */
@Composable
fun ServerScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmDisconnect by remember { mutableStateOf(false) }

    ListScreen(tr("Server", "Server")) {
        if (ServerSync.connected) {
            section(
                tr("Verbindung", "Connection"),
                tr(
                    "Schichten, Schichtarten und Bilder sind auf allen verbundenen Geräten gleich. Wird derselbe Tag auf zwei Geräten geändert, gilt die zuletzt übertragene Änderung. Wünsche, Tausche, Zeiterfassung, Ferienplanung und Einstellungen bleiben auf dem Gerät.",
                    "Shifts, shift types and images are the same on all connected devices. If the same day is changed on two devices, the change sent last applies. Wishes, swaps, time tracking, vacation planning and settings stay on the device.",
                ),
            ) {
                ListRow(tr("Adresse", "Address"), ServerSync.url)
                RowDivider()
                ListRow(tr("Konto", "Account"), ServerSync.account)
                RowDivider()
                ValueRow(tr("Zuletzt abgeglichen", "Last synced"), if (ServerSync.lastSync == 0L) "–" else lastSyncText())
                if (ServerSync.calendarPending > 0) {
                    RowDivider()
                    ListRow(
                        tr("Kalender des Servers", "Server calendar"),
                        tr("%d Einträge ausstehend, der Server versucht es weiter.", "%d entries pending, the server keeps trying.", ServerSync.calendarPending),
                    )
                }
                Problem()
                RowDivider()
                val running = ServerSync.status is ServerSync.Status.Running
                ListRow(
                    if (running) tr("Gleicht ab …", "Syncing …") else tr("Jetzt abgleichen", "Sync now"), titleColor = Tok.accent,
                    trailing = { if (running) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) },
                    onClick = if (running) null else ({ scope.launch { ServerSync.sync() } }),
                )
            }
            section {
                ListRow(tr("Verbindung trennen", "Disconnect"), titleColor = Tok.red, onClick = { confirmDisconnect = true })
            }
        } else item { ConnectForm() }

        ServerSync.backup?.let { file ->
            section(
                tr("Sicherung", "Backup"),
                tr(
                    "Der Plan dieses Geräts, wie er vor dem Verbinden war. Er lässt sich in den Einstellungen unter Backup importieren.",
                    "This device's plan as it was before connecting. It can be imported in the settings under Backup.",
                ),
            ) {
                ListRow(tr("Sicherung teilen oder speichern", "Share or save backup"), titleColor = Tok.accent, onClick = {
                    runCatching { file.copyTo(File(FileShare.dir(ctx), file.name), overwrite = true) }.onSuccess { FileShare.share(ctx, it, "application/json") }
                })
            }
        }
    }

    if (confirmDisconnect) AlertDialog(
        onDismissRequest = { confirmDisconnect = false },
        title = { Text(tr("Verbindung trennen?", "Disconnect?")) },
        text = { Text(tr("Der Plan bleibt auf diesem Gerät und auf dem Server. Änderungen werden nicht mehr abgeglichen.", "The plan stays on this device and on the server. Changes are no longer synced.")) },
        confirmButton = { TextButton(onClick = { confirmDisconnect = false; ServerSync.disconnect(ctx) }) { Text(tr("Trennen", "Disconnect"), color = Tok.red) } },
        dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text(L("Abbrechen")) } },
    )
}

@Composable
private fun Problem() {
    val st = ServerSync.status as? ServerSync.Status.Failed ?: return
    Text(st.message, color = Tok.red, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
private fun ConnectForm() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf(ServerSync.url) }
    var code by rememberSaveable { mutableStateOf("") }
    var keepLocal by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val busy = ServerSync.status is ServerSync.Status.Running
    val hasShifts = Store.data.shifts.isNotEmpty()

    ch.rolfwalker.shiftplanner.ui.Section(
        tr("Mit Server verbinden", "Connect to server"),
        tr(
            "Den Code erzeugst du in der Web-Version unter Einstellungen › Geräte. Er gilt 10 Minuten und für ein Gerät.",
            "Create the code in the web version under Einstellungen › Geräte. It is valid for 10 minutes and for one device.",
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                url, { url = it }, Modifier.fillMaxWidth(), label = { Text(tr("Server-Adresse", "Server address")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            )
            OutlinedTextField(
                code, { code = it.uppercase().take(12) }, Modifier.fillMaxWidth(), label = { Text("Code") }, placeholder = { Text("ABCD-2345") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
            )
        }
        if (hasShifts) {
            RowDivider()
            OptPickerRow(
                tr("Plan auf diesem Gerät", "Plan on this device"),
                listOf(false to tr("Durch Server ersetzen", "Replace with server"), true to tr("Fehlende Tage ergänzen", "Add missing days")),
                keepLocal,
            ) { keepLocal = it }
            Text(
                if (keepLocal) tr("Tage und Schichtarten, die auf dem Server fehlen, werden von diesem Gerät hochgeladen. Sonst gilt der Server.", "Days and shift types missing on the server are uploaded from this device. Otherwise the server applies.")
                else tr("Das Gerät übernimmt den Plan vom Server. Der bisherige Plan wird vorher gesichert.", "The device takes over the server's plan. The current plan is backed up first."),
                style = MaterialTheme.typography.bodySmall, color = Tok.secondary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        error?.let { Text(it, color = Tok.red, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) } ?: Problem()
        Button(
            onClick = {
                error = null
                scope.launch { error = ServerSync.connect(ctx, url, code, if (keepLocal && hasShifts) ServerSync.FirstSync.MERGE else ServerSync.FirstSync.LOAD) }
            },
            enabled = !busy && code.count { it.isLetterOrDigit() } == 8 && url.isNotBlank(),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) { Text(if (busy) tr("Verbinde …", "Connecting …") else tr("Verbinden", "Connect")) }
    }
}
