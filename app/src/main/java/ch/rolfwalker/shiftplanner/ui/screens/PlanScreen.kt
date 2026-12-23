package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.ui.IosFont
import ch.rolfwalker.shiftplanner.ui.MonthGrid
import ch.rolfwalker.shiftplanner.ui.MonthHeader
import ch.rolfwalker.shiftplanner.ui.MonthMath
import ch.rolfwalker.shiftplanner.ui.Screen
import ch.rolfwalker.shiftplanner.ui.ShiftArt
import ch.rolfwalker.shiftplanner.ui.ShiftChip
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.colorOf
import ch.rolfwalker.shiftplanner.ui.readableForeground

/**
 * Einteilen: choose a shift type, then tap days (PlanView.swift). The iPad drag & drop of a palette tile onto a day
 * is not ported; tap-to-assign covers the same function.
 */
@Composable
fun PlanScreen() {
    var month by rememberSaveable { mutableStateOf(DayKey.monthStart(DayKey.todayDate)) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var erase by rememberSaveable { mutableStateOf(false) }
    var showAssistant by remember { mutableStateOf(false) }
    val data = Store.data
    val types = Store.types
    val selectedType = selected?.let { id -> types.firstOrNull { it.uuid == id } }

    fun apply(key: String) {
        if (erase) Store.clear(key)
        else selectedType?.let { Store.assign(it, key) }
    }

    Screen(
        L("Einteilen"),
        actions = {
            if (PlanAssistantAvailability.isAvailable) {
                IconButton(onClick = { showAssistant = true }) { Icon(Icons.Filled.AutoAwesome, L("Mit Text einteilen"), tint = Tok.accent) }
            }
        },
    ) { pad ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding())) {
            val available = maxHeight.value
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Palette(types, selected, erase,
                    onSelect = { type -> val on = selected == type.uuid && !erase; erase = false; selected = if (on) null else type.uuid },
                    onErase = { erase = !erase; selected = null })
                if (selectedType != null && !erase) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ShiftChip(selectedType, compact = true)
                        Text(selectedType.name, fontSize = IosFont.subheadline, fontWeight = FontWeight.SemiBold, color = Tok.label)
                        Text(selectedType.timeRange, fontSize = IosFont.subheadline, color = Tok.secondary)
                    }
                }
                MonthHeader(month, { month = it }, MonthMath.hours(month))
                MonthGrid(
                    month, Store.typesByDate,
                    cellHeight = MonthMath.cellHeight(available, month, reserved = 245f).dp,
                    wishes = MonthMath.wishesByDay(data.wishes),
                    plannedVacation = MonthMath.vacationStatusByDay(data.vacations),
                    // Not `::apply`: function references are equal even when the captured selection differs, so Compose kept the first one.
                    onTap = { apply(it) },
                )
                val hint = when {
                    erase -> L("Tage antippen, um die Schicht zu entfernen.")
                    selected != null -> L("Tage antippen, um die gewählte Schicht einzutragen.")
                    else -> L("Schichtart wählen – oder auf dem iPad auf einen Tag ziehen.")
                }
                Text(hint, fontSize = IosFont.footnote, color = Tok.secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
    }

    if (showAssistant) PlanAssistantSheet { showAssistant = false }
}

@Composable
private fun Palette(types: List<ShiftType>, selected: String?, erase: Boolean, onSelect: (ShiftType) -> Unit, onErase: () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        types.forEach { type ->
            val on = selected == type.uuid && !erase
            val color = colorOf(type.colorHex)
            Column(
                Modifier.clip(RoundedCornerShape(14.dp)).background(if (on) color.copy(alpha = 0.25f) else Color.Transparent)
                    .border(2.dp, if (on) color else Color.Transparent, RoundedCornerShape(14.dp))
                    .clickable { onSelect(type) }.padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ShiftArt(type, size = 56.dp)
                Text(
                    type.code, fontSize = IosFont.caption, fontWeight = FontWeight.Bold, maxLines = 1, color = color.readableForeground,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(color).padding(horizontal = 8.dp, vertical = 2.dp),
                )
                Text(type.timeRange, fontSize = IosFont.caption2, color = Tok.secondary, maxLines = 1)
            }
        }
        Column(
            Modifier.clip(RoundedCornerShape(14.dp)).border(2.dp, if (erase) Tok.accent else Color.Transparent, RoundedCornerShape(14.dp))
                .clickable(onClick = onErase).padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(Modifier.widthIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(Tok.fill).padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.CleaningServices, null, tint = Tok.label, modifier = Modifier.size(18.dp))
            }
            Text(L("Leeren"), fontSize = IosFont.caption2, color = Tok.secondary)
        }
    }
}
