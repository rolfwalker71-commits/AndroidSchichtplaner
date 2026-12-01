package ch.rolfwalker.shiftplanner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ch.rolfwalker.shiftplanner.core.AppLanguage
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.DayWish
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.Holidays
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Lang
import ch.rolfwalker.shiftplanner.core.ShiftImages
import ch.rolfwalker.shiftplanner.core.ShiftKind
import ch.rolfwalker.shiftplanner.core.ShiftType
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.VacationPlan
import ch.rolfwalker.shiftplanner.core.WishStatus
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.math.ceil

/*
 * Building blocks of the planning tabs (Heute, Woche, Monat, Einteilen):
 * port of Components/MonthGrid.swift, DayPickerSheet.swift and ShiftImagePreview.swift.
 */

// ---- Font sizes of the iOS text styles ---------------------------------------------------------------------------

internal object IosFont {
    val caption2 = 11.sp
    val caption = 12.sp
    val footnote = 13.sp
    val subheadline = 15.sp
    val body = 17.sp
    val headline = 17.sp
    val title3 = 20.sp
    val title2 = 22.sp
}

/** `Color.secondary.opacity(x)` on iOS. */
@Composable
internal fun secondaryFill(opacity: Float): Color = Tok.secondary.copy(alpha = Tok.secondary.alpha * opacity)

/** `.quaternary.opacity(0.5)` background of the month cells. */
@Composable
internal fun cellFill(): Color = Tok.secondary.copy(alpha = if (Tok.dark) 0.08f else 0.09f)

// ---- Month math --------------------------------------------------------------------------------------------------

object MonthMath {
    /** Cell height so the grid fills the available height (min 62, max 240). */
    fun cellHeight(available: Float, month: LocalDate, reserved: Float): Float {
        val rows = maxOf(1, ceil(DayKey.monthCells(month).size / 7.0).toInt())
        val h = (available - reserved - (rows - 1) * 4f) / rows
        return minOf(maxOf(62f, h), 240f)
    }

    /** Planned net hours of the own plan in the month. */
    fun hours(month: LocalDate): Double {
        val prefix = DayKey.key(month).take(7)
        return Store.typesByDate.entries.filter { it.key.startsWith(prefix) }.sumOf { it.value.netHours }
    }

    /** Planned vacation blocks: day → status (approved before requested before planned). VacationPlan.statusByDay. */
    fun vacationStatusByDay(plans: List<VacationPlan>): Map<String, String> {
        val rank = mapOf(VacationPlan.PLANNED to 0, VacationPlan.REQUESTED to 1, VacationPlan.APPROVED to 2)
        val out = HashMap<String, String>()
        for (p in plans) for (k in p.dayKeys) {
            if ((rank[p.status] ?: 0) >= (rank[out[k]] ?: -1)) out[k] = p.status
        }
        return out
    }

    /** Wishes per day (first one wins, like `uniquingKeysWith: { a, _ in a }`). */
    fun wishesByDay(wishes: List<DayWish>): Map<String, DayWish> {
        val out = LinkedHashMap<String, DayWish>()
        for (w in wishes) if (w.date !in out) out[w.date] = w
        return out
    }
}

// ---- Month header ------------------------------------------------------------------------------------------------

/** "‹  Oktober 2026 / 160 Std. geplant  ›" (MonthHeader). */
@Composable
fun MonthHeader(month: LocalDate, onMonthChange: (LocalDate) -> Unit, hours: Double) {
    Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        ChevronButton(left = true) { onMonthChange(month.minusMonths(1)) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(Fmt.monthYear(month), fontSize = IosFont.headline, fontWeight = FontWeight.SemiBold, color = Tok.label)
            Text(L("%s Std. geplant", DayKey.hoursString(hours)), fontSize = IosFont.caption, color = Tok.secondary)
        }
        ChevronButton(left = false) { onMonthChange(month.plusMonths(1)) }
    }
}

@Composable
internal fun ChevronButton(left: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp)) {
        Icon(
            if (left) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = if (left) L("Zurück") else L("Weiter"), tint = Tok.accent, modifier = Modifier.size(30.dp),
        )
    }
}

// ---- Month grid --------------------------------------------------------------------------------------------------

/** "Mo Di Mi …" above a month grid. */
@Composable
internal fun WeekdayHeader() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        DayKey.weekdaySymbols.forEach { s ->
            Text(s, fontSize = IosFont.caption, fontWeight = FontWeight.SemiBold, color = Tok.secondary, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        }
    }
}

/** 7 columns with 4 dp spacing; [cell] draws a day, null cells stay empty. */
@Composable
internal fun MonthCells(month: LocalDate, cellHeight: Dp, cell: @Composable (LocalDate, Modifier) -> Unit) {
    val cells = DayKey.monthCells(month)
    val rows = cells.chunked(7)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in 0 until 7) {
                    val day = row.getOrNull(i)
                    val m = Modifier.weight(1f).height(cellHeight)
                    if (day != null) cell(day, m) else Spacer(m)
                }
            }
        }
    }
}

/** The image fills the cell (narrow margin only), limited by cell width and height. */
internal fun monthArtSize(cellHeight: Float, gridWidth: Float): Float {
    val cellWidth = if (gridWidth > 0) (gridWidth - 24) / 7 else 100f
    return maxOf(28f, minOf(cellHeight - 22, cellWidth - 2, 200f))
}

/** Day number (+ red dot on public holidays) at the top of a month cell. */
@Composable
internal fun DayNumber(day: LocalDate, isToday: Boolean, holiday: Boolean, large: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            day.dayOfMonth.toString(),
            fontSize = if (large) IosFont.subheadline else IosFont.caption,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
            color = if (isToday) Tok.accent else if (holiday) Tok.red else Tok.label,
        )
        if (holiday) Box(Modifier.size(5.dp).clip(CircleShape).background(Tok.red))
    }
}

/**
 * Month grid of the own plan (MonthGrid.swift): shift image or chip per day, holiday dot, wish marker (top right) and
 * planned-vacation marker (top left). [cellHeight] grows with the available space.
 * The iPad drag & drop target (`onDrop`) is not ported (no palette dragging on Android).
 */
@Composable
fun MonthGrid(
    month: LocalDate,
    shifts: Map<String, ShiftType>,
    cellHeight: Dp = 62.dp,
    wishes: Map<String, DayWish> = emptyMap(),
    plannedVacation: Map<String, String> = emptyMap(),
    onTap: (String) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val art = monthArtSize(cellHeight.value, maxWidth.value).dp
        val large = cellHeight.value > 90
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            WeekdayHeader()
            MonthCells(month, cellHeight) { day, m ->
                val key = DayKey.key(day)
                val isToday = key == DayKey.today
                val holiday = Holidays.name(key)
                val type = shifts[key]
                val label = holiday?.let { "${Fmt.weekdayDate(day)}, $it" } ?: Fmt.weekdayDate(day)
                Box(
                    m.clip(RoundedCornerShape(12.dp)).background(cellFill())
                        .let { if (isToday) it.border(2.dp, Tok.accent, RoundedCornerShape(12.dp)) else it }
                        .clickable { onTap(key) }
                        .semantics(mergeDescendants = true) { contentDescription = label },
                ) {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = if (type != null) Arrangement.spacedBy(4.dp, Alignment.CenterVertically) else Arrangement.Top,
                    ) {
                        DayNumber(day, isToday, holiday != null, large)
                        if (type != null) {
                            if (type.hasImage) ShiftArt(type, art)
                            else Box(Modifier.scale(if (large) 1.4f else 1f)) { ShiftChip(type, compact = true) }
                        }
                    }
                    WishMarker(wishes[key], type, Modifier.align(Alignment.TopEnd))
                    VacationMarker(plannedVacation[key], type, Modifier.align(Alignment.TopStart))
                }
            }
        }
    }
}

/** Color of a vacation status (approved green, requested orange, planned gray). */
@Composable
fun vacationColor(status: String?): Color = when (status) {
    VacationPlan.APPROVED -> Tok.green
    VacationPlan.REQUESTED -> Tok.orange
    else -> Tok.gray
}

@Composable
private fun VacationMarker(status: String?, type: ShiftType?, modifier: Modifier) {
    if (status == null || type?.kind == ShiftKind.VACATION) return
    Icon(Icons.Filled.BeachAccess, null, tint = vacationColor(status), modifier = modifier.padding(5.dp).size(11.dp))
}

@Composable
private fun WishMarker(wish: DayWish?, type: ShiftType?, modifier: Modifier) {
    wish ?: return
    when (wish.status(type)) {
        is WishStatus.Conflict -> Icon(Icons.Filled.Warning, null, tint = Tok.red, modifier = modifier.padding(5.dp).size(12.dp))
        WishStatus.Granted -> Icon(Icons.Filled.Favorite, null, tint = Tok.green, modifier = modifier.padding(5.dp).size(11.dp))
        WishStatus.Open -> Icon(Icons.Filled.FavoriteBorder, null, tint = Tok.orange, modifier = modifier.padding(5.dp).size(11.dp))
    }
}

// ---- Day picker sheet --------------------------------------------------------------------------------------------

/** Choose the shift type for a day or clear the day (DayPickerSheet.swift). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayPickerSheet(dayKey: String, current: ShiftType?, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState()
    val title = DayKey.date(dayKey)?.let { Fmt.weekdayDate(it, wide = true) } ?: dayKey
    val types = Store.types
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Tok.background) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterStart)) { Text(L("Abbrechen"), color = Tok.accent, fontSize = IosFont.body) }
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = IosFont.headline, color = Tok.label, modifier = Modifier.align(Alignment.Center).padding(horizontal = 96.dp), maxLines = 1, textAlign = TextAlign.Center)
        }
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding()) {
            item {
                Section {
                    types.forEachIndexed { i, type ->
                        if (i > 0) RowDivider(inset = 84.dp)
                        Row(
                            Modifier.fillMaxWidth().clickable { Store.assign(type, dayKey); onDismiss() }.padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.weight(1f)) { ShiftRowContent(type, artSize = 56.dp) }
                            if (type.uuid == current?.uuid) Icon(Icons.Filled.Check, null, tint = Tok.accent)
                        }
                    }
                }
            }
            if (current != null) item {
                Section {
                    Text(
                        L("Schicht entfernen"), color = Tok.red, fontSize = IosFont.body,
                        modifier = Modifier.fillMaxWidth().clickable { Store.clear(dayKey); onDismiss() }.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 13.dp),
                    )
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

// ---- Large shift image (long press) ------------------------------------------------------------------------------

/** Shift image large as overlay: appears after a long press on a shift image, a tap closes it (ShiftImagePreview.swift). */
@Composable
fun ShiftImagePreview(type: ShiftType, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                .semantics { contentDescription = "${type.name}, ${type.code}" },
            contentAlignment = Alignment.Center,
        ) {
            val side = maxOf(200f, minOf(maxWidth.value - 32, maxHeight.value - 200, 900f)).dp
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ShiftArt(
                    type.code, type.colorHex, ShiftImages.bitmap(type), size = side, showCode = true, corner = 28.dp,
                    modifier = Modifier.shadow(24.dp, RoundedCornerShape(28.dp), ambientColor = Color.Black.copy(alpha = 0.45f), spotColor = Color.Black.copy(alpha = 0.45f)),
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(type.name, fontSize = IosFont.title2, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
                    Text("${type.code} · ${type.timeRange}", fontSize = IosFont.subheadline, color = Color.White.copy(alpha = 0.75f))
                }
                Text(L("Tippen zum Schliessen"), fontSize = IosFont.footnote, color = Color.White.copy(alpha = 0.55f))
            }
        }
    }
}

/**
 * Long press (0.4 s on iOS, system long-press timeout here) shows the large image via [onPreview] – only if the type has
 * an image. A plain tap calls [onTap]. Port of `onShiftImageLongPress` / `enlargeShiftImage`.
 */
fun Modifier.onShiftImageLongPress(type: ShiftType, onTap: (() -> Unit)? = null, onPreview: (ShiftType) -> Unit): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    pointerInput(type.uuid, type.imageVersion, onTap) {
        detectTapGestures(
            onTap = { onTap?.invoke() },
            onLongPress = {
                if (type.hasImage) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onPreview(type)
                } else onTap?.invoke()
            },
        )
    }
}

// ---- Gestures ----------------------------------------------------------------------------------------------------

/**
 * Horizontal swipe that doesn't block scrolling (simultaneousGesture DragGesture(minimumDistance: 40) in WeekView):
 * fires when the horizontal distance is > 40 dp and 1.5× the vertical one. [onSwipe] gets -1 (to the right = back) or +1.
 */
internal fun Modifier.horizontalSwipe(onSwipe: (Int) -> Unit): Modifier = pointerInput(Unit) {
    val min = 40.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val start = down.position
        var last = start
        val id = down.id
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == id } ?: break
            last = change.position
            if (!change.pressed) break
        }
        val dx = last.x - start.x
        val dy = last.y - start.y
        if (abs(dx) > min && abs(dx) > abs(dy) * 1.5f) onSwipe(if (dx < 0) 1 else -1)
    }
}

// ---- Relative time ("in 2 Std., 5 Min.") -------------------------------------------------------------------------

/** Live countdown text like SwiftUI `Text(date, style: .relative)` (two largest units, ticks every second). */
@Composable
fun RelativeTimeText(target: LocalDateTime, fontSize: androidx.compose.ui.unit.TextUnit, fontWeight: FontWeight? = null, color: Color = Tok.label) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(target) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    val text = relativeString(Duration.between(LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), java.time.ZoneId.systemDefault()), target).seconds)
    Text(text, fontSize = fontSize, fontWeight = fontWeight, color = color)
}

internal fun relativeString(secondsSigned: Long): String {
    val s = abs(secondsSigned)
    val de = Lang.current == AppLanguage.DE
    val d = s / 86400; val h = (s % 86400) / 3600; val m = (s % 3600) / 60; val sec = s % 60
    fun day(n: Long) = if (de) (if (n == 1L) "1 Tag" else "$n Tage") else (if (n == 1L) "1 day" else "$n days")
    fun hr(n: Long) = if (de) "$n Std." else "$n hr"
    fun min(n: Long) = if (de) "$n Min." else "$n min"
    fun sc(n: Long) = if (de) "$n Sek." else "$n sec"
    val parts = when {
        d > 0 -> listOfNotNull(day(d), h.takeIf { it > 0 }?.let(::hr))
        h > 0 -> listOfNotNull(hr(h), m.takeIf { it > 0 }?.let(::min))
        m > 0 -> listOfNotNull(min(m), sec.takeIf { it > 0 }?.let(::sc))
        else -> listOf(sc(sec))
    }
    return parts.joinToString(", ")
}

/** Small tinted button (`.buttonStyle(.bordered).controlSize(.small)`). */
@Composable
internal fun BorderedSmallButton(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier.padding(top = 2.dp).clip(RoundedCornerShape(8.dp)).background(Tok.accent.copy(alpha = 0.15f)).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, null, tint = Tok.accent, modifier = Modifier.size(14.dp))
        Text(text, fontSize = IosFont.caption, fontWeight = FontWeight.SemiBold, color = Tok.accent)
    }
}

/** Icon + text label (SwiftUI `Label`). */
@Composable
internal fun IconLabel(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color, fontSize: androidx.compose.ui.unit.TextUnit, fontWeight: FontWeight? = FontWeight.SemiBold) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, tint = color, modifier = Modifier.size((fontSize.value + 1).dp))
        Text(text, color = color, fontSize = fontSize, fontWeight = fontWeight)
    }
}
