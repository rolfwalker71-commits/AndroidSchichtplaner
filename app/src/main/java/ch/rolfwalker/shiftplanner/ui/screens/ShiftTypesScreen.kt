package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import ch.rolfwalker.shiftplanner.core.AppLanguage
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Lang
import ch.rolfwalker.shiftplanner.core.ShiftTemplate
import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.TimeMath
import ch.rolfwalker.shiftplanner.ui.EmptyState
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.LocalNav
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Screen
import ch.rolfwalker.shiftplanner.ui.Section
import ch.rolfwalker.shiftplanner.ui.ShiftArt
import ch.rolfwalker.shiftplanner.ui.ShiftRowContent
import ch.rolfwalker.shiftplanner.ui.ShiftsArt
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.ToggleRow
import ch.rolfwalker.shiftplanner.ui.colorOf
import ch.rolfwalker.shiftplanner.ui.headerSection
import ch.rolfwalker.shiftplanner.ui.hexString
import kotlinx.coroutines.delay

/**
 * Shift types (ShiftTypesView.swift): list with large art, long press for preview, edit mode for reorder and delete
 * (cascade: deleting a type removes its shifts), "Demo-Schichten" catalogue, editor as a pushed screen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShiftTypesScreen() {
    val nav = LocalNav.current
    val types = Store.types
    var editMode by rememberSaveable { mutableStateOf(false) }
    var previewing by remember { mutableStateOf<ShiftType?>(null) }
    var deleting by remember { mutableStateOf<ShiftType?>(null) }

    ListScreen(
        L("Schichtarten"),
        actions = {
            if (types.isNotEmpty()) TextButton(onClick = { editMode = !editMode }) { Text(if (editMode) L("Fertig") else L("Bearbeiten")) }
            IconButton(onClick = { nav.push { ShiftTypeEditorScreen(null) } }) { Icon(Icons.Filled.Add, L("Neu")) }
        },
    ) {
        if (types.isEmpty()) {
            item {
                Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyState(Icons.AutoMirrored.Filled.ListAlt, L("Keine Schichtarten"), L("Lege deine erste Schichtart an."))
                    Button(onClick = { nav.push { TemplatesScreen() } }) {
                        Icon(Icons.Filled.Layers, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(L("Demo-Schichten"))
                    }
                }
            }
            return@ListScreen
        }
        if (types.size < 4) headerSection { ShiftsArt() }
        item {
            Section {
                types.forEachIndexed { i, type ->
                    if (i > 0) RowDivider(inset = 84.dp)
                    var menu by remember(type.uuid) { mutableStateOf(false) }
                    Box {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 68.dp)
                                .combinedClickable(onClick = { if (!editMode) nav.push { ShiftTypeEditorScreen(type.uuid) } }, onLongClick = { if (!editMode) menu = true })
                                .padding(start = if (editMode) 4.dp else 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (editMode) IconButton(onClick = { deleting = type }) { Icon(Icons.Filled.RemoveCircle, L("Löschen"), tint = Tok.red) }
                            Box(Modifier.weight(1f)) { ShiftRowContent(type, artSize = 56.dp) }
                            if (editMode) {
                                IconButton(onClick = { move(types, i, -1) }, enabled = i > 0) { Icon(Icons.Filled.ArrowUpward, null) }
                                IconButton(onClick = { move(types, i, 1) }, enabled = i < types.lastIndex) { Icon(Icons.Filled.ArrowDownward, null) }
                            }
                        }
                        DropdownMenu(menu, onDismissRequest = { menu = false }) {
                            if (type.hasImage) DropdownMenuItem(
                                text = { Text(L("Bild vergrössern")) }, leadingIcon = { Icon(Icons.Filled.OpenInFull, null) },
                                onClick = { menu = false; previewing = type },
                            )
                            DropdownMenuItem(
                                text = { Text(L("Bearbeiten")) }, leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                onClick = { menu = false; nav.push { ShiftTypeEditorScreen(type.uuid) } },
                            )
                        }
                    }
                }
            }
        }
        item {
            Section {
                ListRow(L("Demo-Schichten"), leading = { Icon(Icons.Filled.Layers, null, tint = Tok.accent) }, titleColor = Tok.accent,
                    onClick = { nav.push { TemplatesScreen() } })
            }
        }
    }

    previewing?.let { t -> ShiftImagePreviewDialog(t) { previewing = null } }
    deleting?.let { t ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(t.name) },
            confirmButton = { TextButton(onClick = { Store.deleteType(t.uuid); deleting = null }) { Text(L("Löschen"), color = Tok.red) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(L("Abbrechen")) } },
        )
    }
}

private fun move(types: List<ShiftType>, index: Int, by: Int) {
    val list = types.map { it.uuid }.toMutableList()
    val to = index + by
    if (to !in list.indices) return
    list.add(to, list.removeAt(index))
    Store.reorderTypes(list)
}

/** Large image view (shiftImagePreview / context menu preview in Swift). */
@Composable
private fun ShiftImagePreviewDialog(type: ShiftType, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Box(Modifier.clickable(onClick = onDismiss)) {
            ShiftArt(type.code, type.colorHex, ch.rolfwalker.shiftplanner.core.ShiftImages.bitmap(type), size = 300.dp, showCode = true, corner = 24.dp)
        }
    }
}

// ---- Editor -------------------------------------------------------------------------------------------------------

/** Editor for a new ([typeUuid] = null) or existing shift type (ShiftTypeEditor in Swift, a sheet there). */
@Composable
fun ShiftTypeEditorScreen(typeUuid: String?) {
    val nav = LocalNav.current
    val original = remember(typeUuid) { Store.type(typeUuid) }
    var code by rememberSaveable { mutableStateOf(original?.code ?: "") }
    var name by rememberSaveable { mutableStateOf(original?.name ?: "") }
    var allDay by rememberSaveable { mutableStateOf(original?.allDay ?: false) }
    var start by rememberSaveable { mutableIntStateOf(original?.startMinutes ?: (6 * 60 + 30)) }
    var end by rememberSaveable { mutableIntStateOf(original?.endMinutes ?: (15 * 60)) }
    var breakMinutes by rememberSaveable { mutableIntStateOf(original?.breakMinutes ?: 30) }
    var colorHex by rememberSaveable { mutableStateOf(original?.colorHex ?: "#E8A87C") }
    var scene by rememberSaveable { mutableStateOf(original?.sceneDescription ?: "") }
    var showCode by rememberSaveable { mutableStateOf(original?.showCodeInImage ?: false) }
    var pickColor by remember { mutableStateOf(false) }

    val trimmedCode = code.trim()
    val existingCodes = Store.types.filter { it.uuid != typeUuid }.map { it.code }
    val duplicate = existingCodes.any { it.equals(trimmedCode, ignoreCase = true) }
    val valid = trimmedCode.isNotEmpty() && name.trim().isNotEmpty() && !duplicate

    // The image generator reads scene and "show code" from the stored type (Swift writes them into the type before
    // generating), so for existing types they are stored shortly after editing.
    if (typeUuid != null) LaunchedEffect(scene, showCode) {
        delay(500)
        val t = Store.type(typeUuid) ?: return@LaunchedEffect
        if (t.sceneDescription != scene || t.showCodeInImage != showCode) Store.upsertType(t.copy(sceneDescription = scene, showCodeInImage = showCode))
    }

    fun save() {
        val base = Store.type(typeUuid) ?: ShiftType(sortOrder = Store.types.size)
        Store.upsertType(
            base.copy(
                code = trimmedCode,
                name = name.trim(),
                allDay = allDay,
                startTime = if (allDay) null else TimeMath.clock(start),
                endTime = if (allDay) null else TimeMath.clock(end),
                breakMinutes = if (allDay) 0 else breakMinutes,
                colorHex = colorHex,
                sceneDescription = scene,
                showCodeInImage = showCode,
            ),
        )
        nav.pop()
    }

    Screen(
        if (original == null) L("Neue Schichtart") else L("Schichtart"),
        actions = { TextButton(onClick = ::save, enabled = valid) { Text(L("Sichern"), fontWeight = FontWeight.SemiBold) } },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Section {
                OptTextField(code, { code = it }, L("Code (z. B. F2)"), caps = true)
                if (duplicate) Text(L("Dieser Code existiert bereits."), color = Tok.red, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
                RowDivider()
                OptTextField(name, { name = it }, L("Name"))
                RowDivider()
                ListRow(L("Farbe"), trailing = {
                    Box(Modifier.size(28.dp).background(colorOf(colorHex), CircleShape).border(1.dp, Tok.separator, CircleShape))
                }, onClick = { pickColor = true })
            }
            Section(L("Arbeitszeit")) {
                ToggleRow(L("Ganztägig"), allDay) { allDay = it }
                if (!allDay) {
                    RowDivider()
                    OptTimeRow(L("Start"), start) { start = it }
                    RowDivider()
                    OptTimeRow(L("Ende"), end) { end = it }
                    RowDivider()
                    ListRow(L("Pause: %d Min.", breakMinutes), trailing = {
                        OptStepper(onMinus = { breakMinutes = (breakMinutes - 5).coerceAtLeast(0) }, onPlus = { breakMinutes = (breakMinutes + 5).coerceAtMost(240) },
                            minusEnabled = breakMinutes > 0, plusEnabled = breakMinutes < 240)
                    })
                    val net = TimeMath.netHours(start, end, breakMinutes)
                    val overnight = end <= start
                    val over = if (!overnight) "" else if (Lang.current == AppLanguage.EN) " · past midnight" else " · über Mitternacht"
                    Text(L("Netto: %s Std.%s", DayKey.hoursString(net), over), style = MaterialTheme.typography.bodySmall, color = Tok.secondary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
                }
            }
            if (typeUuid != null && original != null) {
                ShiftImageEditor(typeUuid)
            } else {
                Section(L("Bild")) {
                    Text(L("Sichere die Schichtart zuerst, danach kannst du ein Bild erzeugen."), style = MaterialTheme.typography.bodySmall,
                        color = Tok.secondary, modifier = Modifier.padding(16.dp))
                }
            }
            Section {
                OptTextField(scene, { scene = it }, L("Szene (z. B. Tablett ins Zimmer, Abendlicht)"), singleLine = false)
                RowDivider()
                ToggleRow(L("Code im Bild zeigen"), showCode) { showCode = it }
            }
        }
    }

    if (pickColor) ColorPickerDialog(colorHex, onDismiss = { pickColor = false }) { colorHex = it; pickColor = false }
}

@Composable
internal fun OptTextField(value: String, onChange: (String) -> Unit, placeholder: String, caps: Boolean = false, singleLine: Boolean = true) {
    TextField(
        value, onChange, Modifier.fillMaxWidth(),
        placeholder = { Text(placeholder, color = Tok.tertiary) },
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(capitalization = if (caps) KeyboardCapitalization.Characters else KeyboardCapitalization.Sentences),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/** − / + like the iOS Stepper. */
@Composable
internal fun OptStepper(onMinus: () -> Unit, onPlus: () -> Unit, minusEnabled: Boolean = true, plusEnabled: Boolean = true) {
    Row(Modifier.background(Tok.fill, RoundedCornerShape(8.dp)), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onMinus, enabled = minusEnabled) { Text("−", style = MaterialTheme.typography.titleMedium) }
        Box(Modifier.width(1.dp).heightIn(min = 18.dp).background(Tok.separator))
        TextButton(onClick = onPlus, enabled = plusEnabled) { Text("+", style = MaterialTheme.typography.titleMedium) }
    }
}

/** Color selection (ColorPicker without opacity on iOS): preset swatches plus hue/saturation/brightness. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorPickerDialog(initial: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(android.graphics.Color.parseColor(normalizedHex(initial)), it) } }
    var h by remember { mutableFloatStateOf(hsv[0]) }
    var s by remember { mutableFloatStateOf(hsv[1]) }
    var v by remember { mutableFloatStateOf(hsv[2]) }
    val current = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))
    val presets = (ShiftTemplate.demo.map { it.colorHex } + listOf(
        "#8FA8D8", "#F4A6A6", "#9AD0EC", "#F7D794", "#B8E0D2", "#D6A2E8", "#FFB385", "#A3C4BC", "#C9C9C9", "#6C7A89",
    )).distinct()
    fun set(hex: String) {
        val a = FloatArray(3); android.graphics.Color.colorToHSV(android.graphics.Color.parseColor(normalizedHex(hex)), a)
        h = a[0]; s = a[1]; v = a[2]
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("Farbe")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).background(current, RoundedCornerShape(12.dp)))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { hex ->
                        Box(Modifier.size(32.dp).background(colorOf(hex), CircleShape).border(1.dp, Tok.separator, CircleShape).clickable { set(hex) })
                    }
                }
                Slider(h, { h = it }, valueRange = 0f..360f)
                Slider(s, { s = it })
                Slider(v, { v = it })
            }
        },
        confirmButton = { TextButton(onClick = { onPick(current.hexString()) }) { Text(L("Fertig")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("Abbrechen")) } },
    )
}

private fun normalizedHex(hex: String): String {
    val h = hex.trim().removePrefix("#")
    return if (h.length == 6 && h.all { it.isLetterOrDigit() }) "#$h" else "#888888"
}
