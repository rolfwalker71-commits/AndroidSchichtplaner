package ch.rolfwalker.shiftplanner.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.ai.ImageJobs
import ch.rolfwalker.shiftplanner.ai.OpenAIImageModel
import ch.rolfwalker.shiftplanner.ai.OpenAIKey
import ch.rolfwalker.shiftplanner.ai.ShiftImageService
import ch.rolfwalker.shiftplanner.core.AppLanguage
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Lang
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.ui.ImageGenArt
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.ToggleRow
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.ValueRow
import ch.rolfwalker.shiftplanner.ui.section
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Port of ImageSettingsView.swift. Android has no Apple Image Playground, so OpenAI is the only provider. */
@Composable
fun ImageSettingsScreen() {
    Settings.revision
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val types = Store.types

    var badge by remember { mutableStateOf(Settings.bool(Settings.Key.imageBadge)) }
    var workplace by remember { mutableStateOf(Settings.string(Settings.Key.imageWorkplace) ?: "") }
    var person by remember { mutableStateOf(Settings.string(Settings.Key.imagePerson) ?: "") }
    var role by remember { mutableStateOf(Settings.string(Settings.Key.imageRole) ?: "") }
    var useReference by remember { mutableStateOf(Settings.bool(Settings.Key.imageUseReference, true)) }
    var openAIModel by remember { mutableStateOf(Settings.string(Settings.Key.openAIModel) ?: OpenAIImageModel.recommended) }
    var customModel by remember { mutableStateOf(Settings.string(Settings.Key.openAICustomModel) ?: "") }
    var quality by remember { mutableStateOf(Settings.string(Settings.Key.openAIQuality) ?: "high") }
    var apiKey by remember { mutableStateOf(OpenAIKey.load() ?: "") }
    var referenceVersion by remember { mutableIntStateOf(0) }
    val busy = ImageJobs.batchBusy

    val pickReference = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val data = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                    ?.also { ShiftImageService.setReference(it) }
            }
            if (data != null) referenceVersion++
        }
    }
    val reference by produceState<Bitmap?>(null, referenceVersion) {
        value = withContext(Dispatchers.IO) { ShiftImageService.referenceBitmap() }
    }

    ListScreen(L("Schichtbilder")) {
        item {
            Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(0.dp)), contentAlignment = Alignment.Center) { ImageGenArt() }
        }

        // Provider (OpenAI only on Android)
        section(
            header = L("Bild-Erzeugung"),
            footer = tr(
                "Der Schlüssel bleibt verschlüsselt auf diesem Gerät (Android-Schlüsselspeicher). Beim Erzeugen werden Beschreibung und Referenzbild an OpenAI gesendet; die Nutzung wird über dein OpenAI-Konto abgerechnet. Höhere Qualität kostet pro Bild mehr und dauert länger.\n\nApple Image Playground gibt es auf Android nicht, deshalb entstehen die Bilder mit OpenAI. Ohne Schlüssel kannst du Platzhalterbilder oder eigene Fotos verwenden.",
                "The key stays encrypted on this device (Android Keystore). When creating images, the description and reference image are sent to OpenAI; usage is billed to your OpenAI account. Higher quality costs more per image and takes longer.\n\nApple Image Playground is not available on Android, so images are created with OpenAI. Without a key you can use placeholder images or your own photos.",
            ),
        ) {
            ValueRow(L("Anbieter"), "OpenAI")
            RowDivider()
            FieldRow(apiKey, L("OpenAI-API-Schlüssel (sk-…)"), secret = true) { apiKey = it; OpenAIKey.save(it) }
            RowDivider()
            PickerRow(
                L("Modell"),
                OpenAIImageModel.all.map { m -> m.id to (if (m.id == OpenAIImageModel.recommended) tr("${m.title} · Empfohlen", "${m.title} · Recommended") else m.title) } +
                    (OpenAIImageModel.custom to L("Eigenes Modell …")),
                openAIModel,
            ) { openAIModel = it; Settings.set(Settings.Key.openAIModel, it) }
            if (openAIModel == OpenAIImageModel.custom) {
                RowDivider()
                FieldRow(customModel, L("Modellname"), plain = true) { customModel = it; Settings.set(Settings.Key.openAICustomModel, it) }
            } else {
                OpenAIImageModel.all.firstOrNull { it.id == openAIModel }?.let { m ->
                    RowDivider()
                    FootnoteRow(L(m.note))
                }
            }
            RowDivider()
            PickerRow(
                L("Qualität"),
                listOf("low" to L("Niedrig"), "medium" to L("Mittel"), "high" to L("Hoch · Empfohlen")),
                quality,
            ) { quality = it; Settings.set(Settings.Key.openAIQuality, it) }
            if (apiKey.isEmpty()) {
                RowDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Key, null, tint = Tok.orange, modifier = Modifier.size(16.dp))
                    Text(L("Ohne Schlüssel kann OpenAI nicht verwendet werden."), color = Tok.orange, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        section(header = L("Darstellung"), footer = L("Text wird nachträglich über das Bild gelegt, weil Image Playground keine Schrift zeichnen kann.")) {
            ToggleRow(L("Namensschild im Bild"), badge) { badge = it; Settings.set(Settings.Key.imageBadge, it) }
            if (badge) {
                RowDivider()
                FieldRow(workplace, L("Arbeitgeber (1. Zeile)")) { workplace = it; Settings.set(Settings.Key.imageWorkplace, it) }
                RowDivider()
                FieldRow(person, L("Name (2. Zeile)")) { person = it; Settings.set(Settings.Key.imagePerson, it) }
            }
            RowDivider()
            FieldRow(role, L("Tätigkeit (z. B. Gästebetreuung im Restaurant)"), singleLine = false) { role = it; Settings.set(Settings.Key.imageRole, it) }
        }

        section(header = L("Referenzbild"), footer = L("Das Bild dient als Anhaltspunkt für Figur und Stil. Eine exakt gleiche Person kann Image Playground nicht garantieren.")) {
            ToggleRow(L("Referenzbild verwenden"), useReference) { useReference = it; Settings.set(Settings.Key.imageUseReference, it) }
            if (useReference) {
                RowDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(72.dp).clip(RoundedCornerShape(14.dp)).background(Tok.secondary.copy(alpha = 0.2f))) {
                        reference?.let { Image(it.asImageBitmap(), null, Modifier.size(72.dp), contentScale = ContentScale.Crop) }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LinkText(L("Referenzbild wählen")) {
                            pickReference.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                        LinkText(L("Standard-Referenz"), small = true) { ShiftImageService.setReference(null); referenceVersion++ }
                    }
                }
            }
        }

        section(header = L("Schichtbilder")) {
            ButtonRow(L("Alle Schichtbilder erzeugen"), enabled = !busy && types.isNotEmpty() && apiKey.isNotEmpty(), busy = busy) {
                ImageJobs.generateAll()
            }
            if (types.any { ShiftImageService.hasPlaceholder(it) }) {
                RowDivider()
                ButtonRow(L("Platzhalterbilder verwenden"), enabled = !busy) {
                    for (t in Store.types) if (ShiftImageService.hasPlaceholder(t)) ShiftImageService.placeholder(t)?.let { ShiftImageService.apply(it, t.uuid) }
                }
            }
            if (types.any { it.hasImage }) {
                RowDivider()
                ButtonRow(L("Alle Bilder entfernen"), enabled = !busy, color = Tok.red) {
                    for (t in Store.types) ShiftImageService.remove(t.uuid)
                }
            }
            if (ImageJobs.batchProgress.isNotEmpty()) { RowDivider(); FootnoteRow(ImageJobs.batchProgress) }
            ImageJobs.batchMessage?.let { RowDivider(); FootnoteRow(it, Tok.red) }
        }
    }
}

// ---- Small form helpers shared by the F2 screens (image editor, plan assistant) ----

/** German / English text for Android-only wording that has no key in the iOS string catalog. */
internal fun tr(de: String, en: String): String = if (Lang.current == AppLanguage.EN) en else de

/** Plain text field inside a section row (like a TextField in an iOS Form). */
@Composable
internal fun FieldRow(
    value: String,
    placeholder: String,
    secret: Boolean = false,
    plain: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    onChange: (String) -> Unit,
) {
    TextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(placeholder, color = Tok.tertiary) },
        singleLine = singleLine,
        minLines = minLines,
        maxLines = if (singleLine) 1 else 5,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = when {
            secret -> KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None)
            plain -> KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None)
            else -> KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
        },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, disabledContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** "Title ..... selected ⌃⌄" row with a dropdown menu (Picker in an iOS Form). */
@Composable
internal fun PickerRow(title: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ListRow(
            title,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(options.firstOrNull { it.first == selected }?.second ?: selected, color = Tok.secondary, style = MaterialTheme.typography.bodyLarge)
                    Icon(Icons.Filled.UnfoldMore, null, tint = Tok.secondary, modifier = Modifier.size(18.dp))
                }
            },
            onClick = { open = true },
        )
        DropdownMenu(open, onDismissRequest = { open = false }, modifier = Modifier.align(Alignment.TopEnd)) {
            for ((id, label) in options) DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onSelect(id) })
        }
    }
}

/** A button row in a section (iOS Form button): accent text, optional spinner. */
@Composable
internal fun ButtonRow(title: String, enabled: Boolean = true, busy: Boolean = false, color: Color = Tok.accent, onClick: () -> Unit) =
    ListRow(
        title,
        titleColor = if (enabled) color else Tok.tertiary,
        trailing = if (busy) ({ CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) }) else null,
        onClick = if (enabled) onClick else null,
    )

@Composable
internal fun FootnoteRow(text: String, color: Color = Tok.secondary) =
    Text(text, color = color, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp))

@Composable
private fun LinkText(text: String, small: Boolean = false, onClick: () -> Unit) =
    Text(text, color = Tok.accent, style = if (small) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick))
