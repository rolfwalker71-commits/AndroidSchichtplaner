package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.ai.PlanAssistant
import ch.rolfwalker.shiftplanner.ai.PlanProposal
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Section
import ch.rolfwalker.shiftplanner.ui.ShiftArt
import ch.rolfwalker.shiftplanner.ui.Tok
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Text input for planning ("F2 von Montag bis Freitag, Sonntag N"), port of PlanAssistantSheet.swift.
 * iOS processes the text on the device with Apple Intelligence; Android uses OpenAI (see [PlanAssistant]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanAssistantSheet(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var proposals by remember { mutableStateOf<List<PlanProposal>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun run() {
        busy = true; error = null; proposals = emptyList()
        scope.launch {
            try {
                proposals = PlanAssistant.parse(text, Store.types)
                if (proposals.isEmpty()) error = L("Dazu habe ich nichts gefunden. Nenne Schichtcode und Tage.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                busy = false
            }
        }
    }

    fun apply() {
        // Later entries win, like assigning one after the other on iOS.
        val plan = LinkedHashMap<String, String?>()
        for (p in proposals) for (day in p.days) plan[DayKey.key(day)] = p.type.uuid
        if (plan.isNotEmpty()) Store.applyPlan(plan)
        onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Tok.background,
    ) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterStart)) { Text(L("Abbrechen")) }
                Text(L("Mit Text einteilen"), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.align(Alignment.Center))
            }

            Section(
                footer = tr(
                    "Der Text wird mit OpenAI verarbeitet (mit deinem Schlüssel aus den Bildeinstellungen). Du bestätigst den Vorschlag, bevor etwas geändert wird.",
                    "The text is processed with OpenAI (using your key from the image settings). You confirm the suggestion before anything is changed.",
                ),
            ) {
                FieldRow(text, L("z. B. F2 von Montag bis Freitag, Sonntag N"), singleLine = false, minLines = 2) { text = it }
                RowDivider()
                val enabled = text.isNotBlank() && !busy
                Row(
                    Modifier.fillMaxWidth().let { if (enabled) it.clickable { run() } else it }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val color = if (enabled) Tok.accent else Tok.tertiary
                    Icon(Icons.Filled.AutoAwesome, null, tint = color, modifier = Modifier.size(20.dp))
                    Text(L("Vorschlag erstellen"), color = color, modifier = Modifier.weight(1f))
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }

            error?.let { Section { FootnoteRow(it, Tok.red) } }

            if (proposals.isNotEmpty()) {
                Section(header = L("Vorschlag")) {
                    for (p in proposals) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ShiftArt(p.type, 36.dp)
                            Text("${Fmt.date(p.from)} – ${Fmt.date(p.to)}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(L("%d Tage", p.days.size), style = MaterialTheme.typography.bodySmall, color = Tok.secondary)
                        }
                        RowDivider()
                    }
                    ButtonRow(L("Übernehmen")) { apply() }
                }
            }
        }
    }
}

/** Whether the assistant can be used: an OpenAI key is set (iOS: Apple Intelligence available). */
object PlanAssistantAvailability {
    val isAvailable: Boolean get() = PlanAssistant.isAvailable
}
