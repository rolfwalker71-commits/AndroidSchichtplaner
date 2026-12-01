package ch.rolfwalker.shiftplanner.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.PhoneAndroid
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
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Section
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.ToggleRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.Alignment

/**
 * Settings sections "Synchronisierung" and "Backup" (DataSection.swift). There is no iCloud on Android: the data stays
 * on this device; moving it (also from/to the iPhone) works with the backup, which is compatible with the iOS app.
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
        footer = tr(
            "Die Daten bleiben auf diesem Gerät. Für ein neues Gerät oder den Wechsel vom iPhone exportierst du ein Backup und importierst es dort.",
            "Data stays on this device. For a new device or when switching from the iPhone, export a backup and import it there.",
        ),
    ) {
        ListRow(L("Synchronisierung"), trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.PhoneAndroid, null, tint = Tok.orange, modifier = Modifier.size(18.dp))
                Text(L("Nur auf diesem Gerät"), color = Tok.orange, style = MaterialTheme.typography.bodyMedium)
            }
        })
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
