package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.Lang
import ch.rolfwalker.shiftplanner.data.tr
import ch.rolfwalker.shiftplanner.ui.Section
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.update.Updater
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * In-app update card at the top of "Mehr" (adapted from androidHockey's UpdateCard). Checks GitHub at most every
 * 6 hours and renders nothing unless a newer APK exists (or one is being downloaded/installed).
 */
@Composable
fun UpdateSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    LaunchedEffect(Unit) { Updater.check() }
    val canInstall = remember(tick) { Updater.canInstall(ctx) }
    val st = Updater.state
    if (st !is Updater.State.Available && st !is Updater.State.Downloading && st !is Updater.State.Installing && st !is Updater.State.Failed) return

    fun start(r: Updater.Release) {
        if (!Updater.canInstall(ctx)) Updater.openInstallPermission(ctx) else scope.launch { Updater.downloadAndInstall(ctx, r) }
    }

    Section {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.SystemUpdate, null, tint = Tok.accent, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(12.dp))
                Text(tr("App-Update", "App update"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(tr("Version %s", "Version %s", Updater.currentVersion), color = Tok.secondary, style = MaterialTheme.typography.bodySmall)
            }
            when (st) {
                is Updater.State.Available -> {
                    val r = st.release
                    Text(tr("Neue Version verfügbar: %s", "New version available: %s", r.name), fontWeight = FontWeight.SemiBold)
                    Text(
                        listOfNotNull(
                            "Build ${r.versionCode}",
                            r.size.takeIf { it > 0 }?.let { String.format(Lang.locale, "%.1f MB", it / 1_048_576.0) },
                            published(r.publishedAt)?.let { tr("vom %s", "from %s", it) },
                        ).joinToString(" · "),
                        color = Tok.secondary, style = MaterialTheme.typography.bodySmall,
                    )
                    if (r.notes.isNotBlank()) Text(r.notes.trim().take(600), style = MaterialTheme.typography.bodySmall)
                    if (!canInstall) Text(
                        tr("Android fragt einmalig, ob diese App Updates installieren darf. Erlauben und danach zurückkehren.",
                            "Android asks once whether this app may install updates. Allow it and come back."),
                        color = Tok.orange, style = MaterialTheme.typography.bodySmall,
                    )
                    Button(onClick = { start(r) }) {
                        Text(if (canInstall) tr("Herunterladen und installieren", "Download and install") else tr("Installation erlauben", "Allow installation"))
                    }
                }
                is Updater.State.Downloading -> {
                    Text(tr("Lade %s herunter …", "Downloading %s …", st.release.name))
                    LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth())
                }
                is Updater.State.Installing -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(tr("Installiere … Bitte die Android-Abfrage bestätigen.", "Installing … Please confirm the Android prompt."))
                }
                is Updater.State.Failed -> {
                    Text(st.message, color = Tok.red)
                    OutlinedButton(onClick = { start(st.release) }) { Text(tr("Erneut versuchen", "Try again")) }
                }
                else -> {}
            }
        }
    }
}

/** GitHub ISO timestamp → "dd.MM.yyyy HH:mm" (local time). */
private fun published(iso: String?): String? = runCatching {
    Fmt.dateTime(Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDateTime())
}.getOrNull()
