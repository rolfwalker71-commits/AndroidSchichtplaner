package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.ShiftSwap
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.ui.EmptyState
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Section
import ch.rolfwalker.shiftplanner.ui.ShiftChip
import ch.rolfwalker.shiftplanner.ui.ToggleRow
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.section

/** Record shift swaps without the colleague needing the app (SwapsView.swift). */
@Composable
fun SwapsScreen() {
    var showAdd by rememberSaveable { mutableStateOf(false) }
    val swaps = Store.data.swaps.sortedByDescending { it.date }
    val summary = swaps.groupBy { it.partner }
        .map { (partner, list) -> Triple(partner, list.count { it.gaveCode.isNotEmpty() }, list.count { it.tookCode.isNotEmpty() }) }
        .sortedBy { it.first }

    ListScreen(
        L("Schichttausch"),
        actions = { IconButton(onClick = { showAdd = true }) { Icon(Icons.Filled.Add, L("Tausch erfassen")) } },
    ) {
        if (swaps.isEmpty()) {
            item {
                EmptyState(
                    Icons.Filled.SwapHoriz, L("Noch keine Tausche"),
                    L("Halte fest, wer mit dir welche Schicht getauscht hat. So behältst du den Überblick, wem du noch etwas schuldest."),
                )
            }
        }
        if (summary.isNotEmpty()) {
            section(header = L("Bilanz pro Person")) {
                summary.forEachIndexed { i, (partner, gave, took) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(partner, Modifier.weight(1f))
                        Text(L("%d abgegeben · %d übernommen", gave, took), style = MaterialTheme.typography.bodyMedium, color = Tok.secondary)
                    }
                    if (i < summary.lastIndex) RowDivider()
                }
            }
        }
        if (swaps.isNotEmpty()) {
            section(header = L("Verlauf")) {
                swaps.forEachIndexed { i, swap ->
                    androidx.compose.runtime.key(swap.uuid) {
                        WorkSwipeRow(trailing = WorkSwipeAction(Icons.Filled.Delete, L("Löschen"), Tok.red) { Store.deleteSwap(swap.uuid) }) {
                            SwapRow(swap)
                        }
                    }
                    if (i < swaps.lastIndex) RowDivider()
                }
            }
        }
    }

    if (showAdd) AddSwapSheet(swaps.map { it.partner }.toSet().sorted()) { showAdd = false }
}

@Composable
private fun SwapRow(swap: ShiftSwap) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("${DayKey.date(swap.date)?.let { Fmt.weekdayDate(it) } ?: swap.date} · ${swap.partner}", fontWeight = FontWeight.SemiBold)
        val d = swapDescription(swap)
        if (d.isNotEmpty()) Text(d, style = MaterialTheme.typography.bodyMedium, color = Tok.secondary)
        if (swap.note.isNotEmpty()) Text(swap.note, style = MaterialTheme.typography.bodySmall, color = Tok.secondary)
    }
}

private fun swapDescription(s: ShiftSwap): String = when {
    s.gaveCode.isNotEmpty() && s.tookCode.isNotEmpty() -> L("Abgegeben: %s · Übernommen: %s", s.gaveCode, s.tookCode)
    s.gaveCode.isNotEmpty() -> L("Abgegeben: %s", s.gaveCode)
    s.tookCode.isNotEmpty() -> L("Übernommen: %s", s.tookCode)
    else -> ""
}

/** New swap (AddSwapSheet). Optionally applies it to the plan: the taken shift replaces mine, or the day is cleared. */
@Composable
private fun AddSwapSheet(knownPartners: List<String>, onDismiss: () -> Unit) {
    var date by remember { mutableStateOf(DayKey.todayDate) }
    var partner by remember { mutableStateOf("") }
    var took by remember { mutableStateOf<String?>(null) }
    var apply by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }

    val key = DayKey.key(date)
    val mine = Store.shift(key)?.type
    val types = Store.types
    val tookType = took?.let { id -> types.firstOrNull { it.uuid == id } }

    WorkFormSheet(
        title = L("Neuer Tausch"),
        onDismiss = onDismiss,
        saveEnabled = partner.trim().isNotEmpty() && !(mine == null && tookType == null),
        onSave = {
            Store.upsertSwap(ShiftSwap(date = key, partner = partner.trim(), gaveCode = mine?.code ?: "", tookCode = tookType?.code ?: "", note = note))
            if (apply) {
                if (tookType != null) Store.assign(tookType, key) else Store.clear(key)
            }
            onDismiss()
        },
    ) {
        Section { WorkDateRow(L("Tag"), date) { date = it } }

        Section(header = L("Mit wem")) {
            WorkTextRow(L("Name"), partner) { partner = it }
            if (knownPartners.isNotEmpty()) {
                RowDivider()
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    knownPartners.forEach { n -> WorkStepButton(n) { partner = n } }
                }
            }
        }

        Section(footer = L("Ist das eingeschaltet, ersetzt die übernommene Schicht deinen Eintrag an diesem Tag, oder der Tag wird geleert, wenn du nichts übernimmst.")) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(L("Ich gebe ab"), Modifier.weight(1f))
                if (mine != null) ShiftChip(mine, compact = true) else Text(L("Nichts eingeteilt"), color = Tok.secondary)
            }
            RowDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(L("Ich übernehme"), Modifier.weight(1f))
                Box {
                    WorkPill(tookType?.let { "${it.code} · ${it.name}" } ?: L("Nichts"), color = Tok.accent) { menu = true }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(L("Nichts")) }, onClick = { took = null; menu = false })
                        types.forEach { t ->
                            DropdownMenuItem(text = { Text("${t.code} · ${t.name}") }, onClick = { took = t.uuid; menu = false })
                        }
                    }
                }
            }
            RowDivider()
            ToggleRow(L("Im Plan übernehmen"), apply) { apply = it }
        }

        Section { WorkTextRow(L("Notiz (optional)"), note) { note = it } }
    }
}
