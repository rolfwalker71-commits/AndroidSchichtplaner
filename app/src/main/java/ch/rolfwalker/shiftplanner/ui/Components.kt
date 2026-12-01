package ch.rolfwalker.shiftplanner.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.ShiftImages
import ch.rolfwalker.shiftplanner.core.ShiftType

// ---- Navigation ---------------------------------------------------------------------------------------------------

/**
 * A navigation stack per tab (like NavigationStack on iOS). Push a composable, pop with back.
 * Usage in a screen: `val nav = LocalNav.current; nav.push { ShiftTypesScreen() }`.
 */
class NavStack {
    val entries = mutableStateListOf<@Composable () -> Unit>()
    fun push(screen: @Composable () -> Unit) { entries += screen }
    fun pop() { if (entries.isNotEmpty()) entries.removeAt(entries.lastIndex) }
    fun popToRoot() { entries.clear() }
    val canPop: Boolean get() = entries.isNotEmpty()
}

val LocalNav = compositionLocalOf { NavStack() }

/** Shows the root or the top of the stack, with system back popping. */
@Composable
fun NavHostStack(stack: NavStack, root: @Composable () -> Unit) {
    BackHandler(enabled = stack.canPop) { stack.pop() }
    androidx.compose.runtime.CompositionLocalProvider(LocalNav provides stack) {
        val top = stack.entries.lastOrNull()
        if (top == null) root() else androidx.compose.runtime.key(stack.entries.size) { top() }
    }
}

// ---- Screen scaffold ----------------------------------------------------------------------------------------------

/**
 * A screen with a title bar (back arrow when it was pushed) on the grouped background, like an iOS List screen.
 * [actions] go to the right of the bar, [leading] replaces the back arrow on root screens (e.g. a plan picker).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(
    title: String,
    actions: @Composable RowScope.() -> Unit = {},
    leading: (@Composable () -> Unit)? = null,
    floating: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val nav = LocalNav.current
    Scaffold(
        containerColor = Tok.background,
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (nav.canPop) IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L("Zurück")) }
                    else leading?.invoke()
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Tok.background, scrolledContainerColor = Tok.background),
            )
        },
        floatingActionButton = floating,
        content = content,
    )
}

/** A screen whose content is a grouped list (LazyColumn with sections). */
@Composable
fun ListScreen(
    title: String,
    actions: @Composable RowScope.() -> Unit = {},
    leading: (@Composable () -> Unit)? = null,
    floating: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) = Screen(title, actions, leading, floating) { pad ->
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp), content = content)
}

// ---- Grouped list building blocks ---------------------------------------------------------------------------------

/** An inset grouped section (header, rounded card with rows separated by hairlines, footer). */
@Composable
fun Section(header: String? = null, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (header != null) Text(header.uppercase(), style = MaterialTheme.typography.labelMedium, color = Tok.secondary, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tok.card), content = content)
        if (footer != null) Text(footer, style = MaterialTheme.typography.bodySmall, color = Tok.secondary, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
    }
}

fun LazyListScope.section(header: String? = null, footer: String? = null, content: @Composable ColumnScope.() -> Unit) =
    item { Section(header, footer, content) }

@Composable
fun RowDivider(inset: Dp = 16.dp) = HorizontalDivider(Modifier.padding(start = inset), thickness = 0.5.dp, color = Tok.separator)

/** A list row: optional leading content, title/subtitle, trailing content; clickable when [onClick] is set. */
@Composable
fun ListRow(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    titleColor: Color = Tok.label,
    chevron: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, color = titleColor, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, color = Tok.secondary, style = MaterialTheme.typography.bodyMedium)
        }
        trailing?.invoke()
        if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Tok.tertiary)
    }
}

/** Navigation row with a colored icon (MoreView style). */
@Composable
fun NavRow(icon: ImageVector, tint: Color, title: String, subtitle: String? = null, onClick: () -> Unit) =
    ListRow(title, subtitle, leading = { Icon(icon, null, tint = tint, modifier = Modifier.size(26.dp)) }, chevron = true, onClick = onClick)

@Composable
fun ToggleRow(title: String, checked: Boolean, subtitle: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
    ListRow(title, subtitle, trailing = { Switch(checked, onChange, enabled = enabled) }, onClick = if (enabled) ({ onChange(!checked) }) else null)

/** "Label ........ value" row. */
@Composable
fun ValueRow(title: String, value: String, valueColor: Color = Tok.secondary, onClick: (() -> Unit)? = null) =
    ListRow(title, trailing = { Text(value, color = valueColor, style = MaterialTheme.typography.bodyLarge) }, chevron = onClick != null, onClick = onClick)

/** Centered empty-state text (ContentUnavailableView). */
@Composable
fun EmptyState(icon: ImageVector, title: String, text: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, tint = Tok.secondary, modifier = Modifier.size(48.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (text != null) Text(text, color = Tok.secondary, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    }
}

// ---- Shift visuals ------------------------------------------------------------------------------------------------

/**
 * Shift image or, without image, a colored tile with the code. Same everywhere (ShiftArt.swift):
 * with an image and [showCode], a semi-transparent band in the shift color with the bold code at the bottom.
 */
@Composable
fun ShiftArt(code: String, colorHex: String, image: Bitmap?, size: Dp = 44.dp, showCode: Boolean = true, corner: Dp? = null, modifier: Modifier = Modifier) {
    val color = colorOf(colorHex)
    val radius = corner ?: (size * 0.28f)
    Box(modifier.size(size).clip(RoundedCornerShape(radius)).background(color), contentAlignment = Alignment.BottomCenter) {
        if (image != null) {
            Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (showCode) Text(
                code, color = color.readableForeground, fontWeight = FontWeight.Black, maxLines = 1, textAlign = TextAlign.Center,
                fontSize = (size.value * 0.17f).coerceAtLeast(9f).sp,
                modifier = Modifier.fillMaxWidth().background(color.copy(alpha = 0.62f)).padding(horizontal = 3.dp, vertical = size * 0.03f),
            )
        } else {
            Text(
                code, color = color.readableForeground, fontWeight = FontWeight.Black, maxLines = 1, textAlign = TextAlign.Center,
                fontSize = autoSize(code, size.value * 0.36f, size.value), modifier = Modifier.align(Alignment.Center).padding(3.dp),
            )
        }
    }
}

/** Shrinks long codes so they fit (minimumScaleFactor 0.5). */
private fun autoSize(text: String, base: Float, box: Float): TextUnit {
    val est = text.length * base * 0.62f
    val avail = box - 6
    return (if (est > avail) maxOf(base * 0.5f, base * avail / est) else base).sp
}

@Composable
fun ShiftArt(type: ShiftType, size: Dp = 44.dp, showCode: Boolean = true, modifier: Modifier = Modifier) =
    ShiftArt(type.code, type.colorHex, ShiftImages.bitmap(type), size, showCode, modifier = modifier)

/** Colored capsule with the code (ShiftChip.swift). */
@Composable
fun ShiftChip(code: String, colorHex: String, compact: Boolean = false) {
    val c = colorOf(colorHex)
    Text(
        code, color = c.readableForeground, fontWeight = FontWeight.Bold, maxLines = 1, textAlign = TextAlign.Center,
        style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge,
        modifier = Modifier.widthIn(min = if (compact) 0.dp else 44.dp).clip(RoundedCornerShape(if (compact) 8.dp else 12.dp)).background(c)
            .padding(horizontal = if (compact) 6.dp else 10.dp, vertical = if (compact) 3.dp else 6.dp),
    )
}

@Composable
fun ShiftChip(type: ShiftType, compact: Boolean = false) = ShiftChip(type.code, type.colorHex, compact)

/** Image + name + "06:30–15:14 · 8,2 Std." (ShiftRowContent). */
@Composable
fun ShiftRowContent(type: ShiftType, artSize: Dp = 46.dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ShiftArt(type, artSize, showCode = type.hasImage)
        Column {
            Text(type.name, fontWeight = FontWeight.SemiBold)
            Text(shiftDetail(type), color = Tok.secondary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

fun shiftDetail(type: ShiftType): String =
    if (type.allDay) L("ganztags") else "${type.timeRange} · ${L("%s Std.", DayKey.hoursString(type.netHours))}"

@Composable
fun VSpace(h: Dp) = Spacer(Modifier.height(h))

@Composable
fun HSpace(w: Dp) = Spacer(Modifier.width(w))
