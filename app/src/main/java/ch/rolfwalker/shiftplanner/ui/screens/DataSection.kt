package ch.rolfwalker.shiftplanner.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.data.Backup
import ch.rolfwalker.shiftplanner.data.FileShare
import ch.rolfwalker.shiftplanner.data.tr
import ch.rolfwalker.shiftplanner.services.ServerSync
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.LocalNav
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Section
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.ToggleRow

/**
 * Settings sections "Synchronisierung" and "Backup" (DataSection.swift). There is no iCloud on Android: several devices
 * share a plan over the own server ([ServerSync]); the backup is compatible with the iOS app.
 */
@Composable
fun DataSection() {
    val ctx = LocalContext.current
    var includeImages by rememberSaveable { mutableStateOf(true) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = FileShare.read(ctx, uri)?.toString(Charsets.UTF_8)?.removePrefix("﻿")
        message = try {
            if (text == null) throw IllegalStateException(L("Die Datei ist kein gültiges Shiftplanner-Backup."))
            val (types, shifts) = Backup.restore(text)
            L("Importiert: %d Schichtarten neu, %d Schichten.", types, shifts)
        } catch (e: Exception) {
            e.message ?: L("Die Datei ist kein gültiges Shiftplanner-Backup.")
        }
    }

    Section(
        header = L("Synchronisierung"),
        footer = if (ServerSync.connected) null else tr(
            "Mit einem Server zeigen mehrere Geräte denselben Plan. Ohne Server bleiben die Daten auf diesem Gerät.",
            "With a server, several devices show the same plan. Without one, the data stays on this device.",
        ),
    ) {
        val nav = LocalNav.current
        ListRow(
            tr("Server", "Server"),
            serverSummary(),
            leading = { Icon(if (ServerSync.connected) Icons.Filled.CloudDone else Icons.Filled.CloudOff, null, tint = if (ServerSync.connected) Tok.accent else Tok.orange, modifier = Modifier.size(22.dp)) },
            chevron = true,
            onClick = { nav.push { ServerScreen() } },
        )
    }

    Section(
        header = L("Backup"),
        footer = L("Beim Import werden Schichtarten und Schichten zusammengeführt. Bestehende Schichten an denselben Tagen werden überschrieben."),
    ) {
        ToggleRow(L("Schichtbilder einschliessen"), includeImages) { includeImages = it }
        RowDivider()
        ActionRow(Icons.Filled.IosShare, L("Backup exportieren (JSON)")) {
            runCatching { Backup.write(ctx, includeImages) }.onSuccess { FileShare.share(ctx, it, "application/json") }
                .onFailure { message = it.message }
        }
        RowDivider()
        ActionRow(Icons.Filled.TableChart, L("Schichten exportieren (CSV)")) {
            runCatching { Backup.writeCSV(ctx) }.onSuccess { FileShare.share(ctx, it, "text/csv") }.onFailure { message = it.message }
        }
        RowDivider()
        ActionRow(Icons.Filled.FileDownload, L("Backup importieren …")) {
            // Some file managers report .json as octet-stream or text/plain
            picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        }
        message?.let {
            RowDivider()
            Text(it, color = Tok.secondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
        }
    }
}

@Composable
private fun ActionRow(icon: ImageVector, title: String, onClick: () -> Unit) =
    ListRow(title, titleColor = Tok.accent, leading = { Icon(icon, null, tint = Tok.accent, modifier = Modifier.size(22.dp)) }, onClick = onClick)
