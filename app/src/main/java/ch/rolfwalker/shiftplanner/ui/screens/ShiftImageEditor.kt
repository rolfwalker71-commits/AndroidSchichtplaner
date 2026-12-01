package ch.rolfwalker.shiftplanner.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ch.rolfwalker.shiftplanner.ai.ImageJobs
import ch.rolfwalker.shiftplanner.ai.ShiftImageService
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.ShiftImages
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.ui.Section
import ch.rolfwalker.shiftplanner.ui.ShiftArt
import ch.rolfwalker.shiftplanner.ui.Tok
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The "Bild" section of the shift type editor (ShiftTypeEditor in ShiftTypesView.swift): preview (tap to enlarge),
 * generate with OpenAI, placeholder, pick a photo, remove. Saves via Store.setImage.
 *
 * [scene] and [showCode] are the editor's current (unsaved) inputs; they are used for the image description like on iOS.
 * [extra] is appended inside the same section (the editor puts the scene field and the "Code im Bild zeigen" toggle there).
 */
@Composable
fun ShiftImageEditor(
    typeUuid: String,
    scene: String? = null,
    showCode: Boolean? = null,
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val type = Store.type(typeUuid)
    var pickError by remember { mutableStateOf<String?>(null) }
    var enlarged by remember { mutableStateOf(false) }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            try {
                val data = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } ?: return@launch
                ShiftImageService.applyImported(data, typeUuid)
                pickError = null
                ImageJobs.errors.remove(typeUuid)
            } catch (e: Exception) {
                pickError = e.message
            }
        }
    }

    Section(header = L("Bild")) {
        if (type != null) {
            val generating = ImageJobs.generating[typeUuid] == true
            Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                ShiftArt(type, 96.dp, modifier = Modifier.clickable(enabled = type.hasImage) { enlarged = true })
            }

            val buttons = buildList<Triple<String, Color?, () -> Unit>> {
                add(Triple(if (!type.hasImage) L("Bild erzeugen") else L("Neu erzeugen"), null) {
                    pickError = null
                    ImageJobs.generate(type.copy(sceneDescription = scene ?: type.sceneDescription, showCodeInImage = showCode ?: type.showCodeInImage))
                })
                if (ShiftImageService.hasPlaceholder(type)) add(Triple(L("Platzhalter verwenden"), null) {
                    ShiftImageService.placeholder(type)?.let { ShiftImageService.apply(it, typeUuid) }
                })
                add(Triple(L("Bild aus Fotos wählen"), null) {
                    pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                })
                if (type.hasImage) add(Triple(L("Bild entfernen"), Tok.red) { ShiftImageService.remove(typeUuid) })
            }
            Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for ((rowIndex, row) in buttons.chunked(2).withIndex()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            for ((i, b) in row.withIndex()) {
                                val (label, color, action) = b
                                val isGenerate = rowIndex == 0 && i == 0
                                ImageButton(label, color, enabled = !(isGenerate && generating), busy = isGenerate && generating,
                                    modifier = Modifier.weight(1f), onClick = action)
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            (pickError ?: ImageJobs.errors[typeUuid])?.let {
                Text(it, color = Tok.red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
            }
        } else {
            Text(L("Sichere die Schichtart zuerst, danach kannst du ein Bild erzeugen."), color = Tok.secondary,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp))
        }
        extra()
    }

    if (enlarged && type != null) {
        Dialog(onDismissRequest = { enlarged = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable { enlarged = false }, contentAlignment = Alignment.Center) {
                ShiftArt(type.code, type.colorHex, ShiftImages.bitmap(type), 300.dp, showCode = true, corner = 24.dp)
            }
        }
    }
}

/** Equal-size image buttons: same min height, centered text, at most two lines (imageButtonLabel on iOS). */
@Composable
private fun ImageButton(label: String, color: Color?, enabled: Boolean, busy: Boolean, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Tok.fill, contentColor = color ?: Tok.accent,
            disabledContainerColor = Tok.fill, disabledContentColor = Tok.tertiary),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        modifier = modifier.heightIn(min = 44.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, maxLines = 2)
        if (busy) {
            Spacer(Modifier.size(6.dp))
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        }
    }
}
