package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.ShiftTemplate
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.LocalNav
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Section
import ch.rolfwalker.shiftplanner.ui.ShiftArt
import ch.rolfwalker.shiftplanner.ui.Tok

/** Demo shift types (TemplatesView.swift): always available as a catalogue; single ones can be adopted as real types. */
@Composable
fun TemplatesScreen() {
    val nav = LocalNav.current
    val types = Store.types
    ListScreen(L("Demo-Schichten"), actions = { TextButton(onClick = { nav.pop() }) { Text(L("Fertig"), fontWeight = FontWeight.SemiBold) } }) {
        item {
            Section(footer = L("Diese Demo-Schichten bleiben immer hier verfügbar. Übernommene Schichtarten kannst du frei anpassen.")) {
                ShiftTemplate.demo.forEachIndexed { i, t ->
                    if (i > 0) RowDivider(inset = 72.dp)
                    val adopted = types.any { it.code.equals(t.code, ignoreCase = true) }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ShiftArt(t.code, t.colorHex, null, size = 44.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(L(t.name), fontWeight = FontWeight.SemiBold, color = Tok.label)
                            Text(
                                if (t.allDay) t.timeRange else "${t.timeRange} · ${L("Pause %d Min", t.breakMinutes)}",
                                style = MaterialTheme.typography.bodyMedium, color = Tok.secondary,
                            )
                        }
                        if (adopted) Icon(Icons.Filled.CheckCircle, L("Übernommen"), tint = Tok.green)
                        else OutlinedButton(
                            onClick = { Store.upsertType(t.makeType(types.size)) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 32.dp),
                        ) { Text(L("Übernehmen"), style = MaterialTheme.typography.labelLarge) }
                    }
                }
            }
        }
    }
}
