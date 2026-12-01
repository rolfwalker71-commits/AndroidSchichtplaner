package ch.rolfwalker.shiftplanner.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider as GColor
import ch.rolfwalker.shiftplanner.R
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import java.time.LocalDateTime

/*
 * Widget layouts, port of WidgetViews.swift (Glance instead of SwiftUI).
 * Glance can't layer views with free alignment or clip images, so artwork comes as pre-rendered bitmaps (WidgetArt)
 * sized from the widget size. Containers hold at most 10 children (RemoteViews limit), hence paddings instead of spacers.
 */

/** iOS label colors; [light] is used by the medium widget, which is always white like on iOS. */
internal class Palette(
    val background: GColor,
    val label: GColor,
    val secondary: GColor,
    val tertiary: GColor,
    val emptyTile: Int,
)

internal val DayNight = Palette(
    background = ColorProvider(Color.White, Color.Black),
    label = ColorProvider(Color.Black, Color.White),
    secondary = ColorProvider(Color(0x993C3C43), Color(0x99EBEBF5)),
    tertiary = ColorProvider(Color(0x4D3C3C43), Color(0x4DEBEBF5)),
    emptyTile = R.drawable.widget_tile_empty,
)

internal val LightOnly = Palette(
    background = GColor(Color.White),
    label = GColor(Color.Black),
    secondary = GColor(Color(0x993C3C43)),
    tertiary = GColor(Color(0x4D3C3C43)),
    emptyTile = R.drawable.widget_tile_empty_light,
)

internal val LocalPalette = staticCompositionLocalOf { DayNight }
private val pal: Palette @Composable get() = LocalPalette.current
private val White = GColor(Color.White)

/** Widget corner radius used for full-bleed artwork (clipped by the launcher on Android 12+ anyway). */
internal val WidgetCorner = 20.dp

// ---- Building blocks ------------------------------------------------------------------------------------------------

@Composable
private fun T(
    text: String, size: TextUnit = 12.sp, color: GColor? = null, weight: FontWeight = FontWeight.Normal,
    modifier: GlanceModifier = GlanceModifier, maxLines: Int = 1, align: TextAlign = TextAlign.Start,
) = Text(text, modifier, style = TextStyle(color = color ?: pal.label, fontSize = size, fontWeight = weight, textAlign = align), maxLines = maxLines)

/** Capsule with alarm symbol and alarm time; sits at the edge of a shift without covering the code. */
@Composable
private fun AlarmCapsule(time: LocalDateTime, small: Boolean = false) {
    var text = Fmt.time(time)
    if (small && text.startsWith("0")) text = text.drop(1)
    Row(
        GlanceModifier.background(ImageProvider(R.drawable.widget_capsule_alarm))
            .padding(start = if (small) 3.dp else 5.dp, end = if (small) 4.dp else 7.dp, top = if (small) 1.dp else 2.dp, bottom = if (small) 1.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(ImageProvider(R.drawable.widget_alarm), L("Wecker %s", Fmt.time(time)), GlanceModifier.size(if (small) 8.dp else 11.dp))
        Spacer(GlanceModifier.width(if (small) 2.dp else 3.dp))
        T(text, if (small) 9.sp else 11.sp, White, FontWeight.Bold)
    }
}

/** Shift artwork bitmap (image with code band, or colored tile with code) filling [modifier]. */
@Composable
private fun Art(
    shift: ShiftInfo, c: WidgetConf, w: Dp, h: Dp, codeSize: Float, corners: WidgetArt.Corners,
    modifier: GlanceModifier = GlanceModifier.fillMaxSize(), showImage: Boolean = c.showImages,
) {
    val ctx: Context = LocalContext.current
    val bmp = WidgetArt.tile(ctx, shift, showImage, w.value.coerceAtLeast(8f), h.value.coerceAtLeast(8f), codeSize, corners)
    Image(ImageProvider(bmp), shift.code, modifier, contentScale = ContentScale.FillBounds)
}

@Composable
private fun EmptyDayTile(modifier: GlanceModifier = GlanceModifier.fillMaxSize()) {
    Box(modifier.background(ImageProvider(pal.emptyTile)), contentAlignment = Alignment.Center) {
        T("–", 12.sp, pal.tertiary)
    }
}

private fun ShiftInfo?.shown(c: WidgetConf): ShiftInfo? = this?.takeIf { c.showFree || !it.allDay }

private fun kw(date: java.time.LocalDate) = L("KW %d", DayKey.weekOfYear(date))
private fun hoursText(days: List<DayInfo>) = L("%s Std.", DayKey.hoursString(weekHours(days)))

// ---- Root ----------------------------------------------------------------------------------------------------------

@Composable
internal fun WidgetContent(kind: WidgetKind, snap: WidgetSnapshot, c: WidgetConf) {
    when (kind) {
        WidgetKind.SMALL -> when (c.small) {
            "today" -> TodaySmall(snap, c)
            "countdown" -> CountdownSmall(snap)
            else -> NextShiftSmall(snap, c)
        }
        WidgetKind.MEDIUM -> CompositionLocalProvider(LocalPalette provides LightOnly) {
            if (c.medium == "week") WeekStrip(snap, c) else TwoDays(snap, c)
        }
        WidgetKind.LARGE -> when (c.large) {
            "twoWeeks" -> TwoWeeks(snap, c)
            "month" -> MonthGrid(snap, c, extraLarge = false)
            else -> WeekList(snap, c)
        }
        WidgetKind.EXTRA_LARGE -> if (c.extraLarge == "week") WeekTiles(snap, c) else MonthGrid(snap, c, extraLarge = true)
        WidgetKind.LOCK_RECT -> LockRectangular(snap, c)
        WidgetKind.LOCK_CIRCLE -> LockCircular(snap, c)
    }
}

/** Background color of the widget (the medium widget is white in light and dark mode, like on iOS). */
internal fun backgroundFor(kind: WidgetKind): GColor = when (kind) {
    WidgetKind.MEDIUM -> LightOnly.background
    WidgetKind.LOCK_RECT, WidgetKind.LOCK_CIRCLE -> LockBackground
    else -> DayNight.background
}

// ---- Small ---------------------------------------------------------------------------------------------------------

@Composable
private fun NextShiftSmall(snap: WidgetSnapshot, c: WidgetConf) {
    val d = snap.upcomingWork
    val s = d?.shift
    if (d == null || s == null) {
        Column(GlanceModifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
            Image(ImageProvider(R.drawable.widget_sun), null, GlanceModifier.size(28.dp), colorFilter = ColorFilter.tint(pal.secondary))
            Spacer(GlanceModifier.height(4.dp))
            T(L("Keine Schicht geplant"), 12.sp, pal.secondary, align = TextAlign.Center, maxLines = 2)
        }
        return
    }
    val size = LocalSize.current
    val fg = GColor(Color(WidgetArt.readableForeground(WidgetArt.parseColor(s.colorHex))))
    // Full bleed: the artwork fills the whole widget.
    Box(GlanceModifier.fillMaxSize()) {
        Art(s, c, size.width, size.height, 54f, WidgetArt.Corners(WidgetCorner.value))
        Box(GlanceModifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.BottomStart) {
            Column {
                T(d.label(snap.now), 12.sp, fg, FontWeight.Bold)
                if (c.showTimes) T(s.timeRange, 11.sp, fg)
            }
        }
        s.alarm(snap.now)?.let { a ->
            Box(GlanceModifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.TopEnd) { AlarmCapsule(a) }
        }
    }
}

@Composable
private fun TodaySmall(snap: WidgetSnapshot, c: WidgetConf) {
    val size = LocalSize.current
    val today = snap.today?.shift
    val next = snap.upcomingWork
    val showNext = next?.shift != null && today?.allDay != false
    Column(GlanceModifier.fillMaxSize().padding(12.dp)) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            T(L("Heute"), 12.sp, pal.secondary, FontWeight.Bold)
            Spacer(GlanceModifier.defaultWeight())
            today?.alarm(snap.now)?.let { AlarmCapsule(it, small = true) }
        }
        if (today != null) {
            val artH = size.height - 24.dp - 16.dp - 6.dp - (if (c.showTimes) 22.dp else 0.dp) - (if (showNext) 20.dp else 0.dp)
            Box(GlanceModifier.fillMaxWidth().defaultWeight().padding(top = 6.dp)) {
                Art(today, c, size.width - 24.dp, artH, 38f, WidgetArt.Corners(14f))
            }
            if (c.showTimes) T(if (today.allDay) today.name else today.timeRange, 12.sp, modifier = GlanceModifier.padding(top = 6.dp))
        } else {
            Spacer(GlanceModifier.defaultWeight())
            T(L("Nichts eingeteilt"), 13.sp, pal.secondary)
            Spacer(GlanceModifier.defaultWeight())
        }
        if (showNext) T(L("Nächste: %s %s", next.shift.code, next.label(snap.now)), 11.sp, pal.secondary, modifier = GlanceModifier.padding(top = 6.dp))
    }
}

@Composable
private fun CountdownSmall(snap: WidgetSnapshot) {
    val ctx = LocalContext.current
    val d = snap.upcomingWork
    val s = d?.shift
    val start = s?.start
    val end = s?.end
    Column(GlanceModifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (s != null && start != null && end != null) {
            Image(ImageProvider(WidgetArt.dot(ctx, s.colorHex, 10f)), null, GlanceModifier.size(10.dp))
            Spacer(GlanceModifier.height(4.dp))
            val upcoming = start.isAfter(snap.now)
            T(if (upcoming) L("Nächste Schicht") else L("Schicht läuft"), 12.sp, pal.secondary)
            T(s.code, 36.sp, weight = FontWeight.Bold)
            if (upcoming) T(relativeText(snap.now, start), 17.sp, weight = FontWeight.Bold, maxLines = 2)
            else T(L("bis %s", Fmt.time(end)), 17.sp, weight = FontWeight.Bold)
            s.alarm(snap.now)?.let { a -> Box(GlanceModifier.padding(top = 6.dp)) { AlarmCapsule(a) } }
        } else {
            Image(ImageProvider(R.drawable.widget_moon), null, GlanceModifier.size(28.dp), colorFilter = ColorFilter.tint(pal.secondary))
            Spacer(GlanceModifier.height(4.dp))
            T(L("Keine Schicht geplant"), 12.sp, pal.secondary, maxLines = 2)
        }
    }
}

// ---- Medium --------------------------------------------------------------------------------------------------------

@Composable
private fun TwoDays(snap: WidgetSnapshot, c: WidgetConf) {
    // Borderless: the images fill the whole widget, only a thin separator stays in the middle.
    val size = LocalSize.current
    val w = (size.width - 2.dp) / 2
    val r = WidgetCorner.value
    Row(GlanceModifier.fillMaxSize()) {
        FullBleedDay(snap.today, snap.now, c, w, size.height, WidgetArt.Corners(r, 0f, 0f, r), GlanceModifier.defaultWeight().fillMaxHeight())
        Spacer(GlanceModifier.width(2.dp))
        FullBleedDay(snap.tomorrow, snap.now, c, w, size.height, WidgetArt.Corners(0f, r, r, 0f), GlanceModifier.defaultWeight().fillMaxHeight())
    }
}

/** A day that fills its whole area with the shift image; day and time sit on top as a small capsule. */
@Composable
private fun FullBleedDay(day: DayInfo?, now: LocalDateTime, c: WidgetConf, w: Dp, h: Dp, corners: WidgetArt.Corners, modifier: GlanceModifier) {
    val s = day?.shift.shown(c)
    Box(modifier) {
        if (s != null) Art(s, c, w, h, 38f, corners)
        else Box(GlanceModifier.fillMaxSize().background(GColor(Color(0x268E8E93))), contentAlignment = Alignment.Center) {
            T("–", 22.sp, pal.tertiary)
        }
        if (day != null) Column(GlanceModifier.fillMaxSize().padding(8.dp)) {
            Row(
                GlanceModifier.background(ImageProvider(R.drawable.widget_capsule_label)).padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                T(day.label(now), 12.sp, White, FontWeight.Bold)
                if (c.showTimes && s != null) {
                    Spacer(GlanceModifier.width(4.dp))
                    T(if (s.allDay) s.name else s.timeRange, 11.sp, White)
                }
            }
            s?.alarm(now)?.let { a -> Box(GlanceModifier.padding(top = 4.dp)) { AlarmCapsule(a) } }
        }
    }
}

@Composable
private fun WeekStrip(snap: WidgetSnapshot, c: WidgetConf) {
    val size = LocalSize.current
    val week = snap.days(DayKey.weekStart(snap.now.toLocalDate()), 7)
    val todayKey = DayKey.key(snap.now.toLocalDate())
    val tileW = (size.width - 12.dp - 24.dp) / 7
    val tileH = size.height - 12.dp - 16.dp - 6.dp - 34.dp
    Column(GlanceModifier.fillMaxSize().padding(6.dp)) {
        Row(GlanceModifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            T(kw(snap.now.toLocalDate()), 12.sp, weight = FontWeight.Bold)
            Spacer(GlanceModifier.defaultWeight())
            if (c.showHours) T(hoursText(week), 12.sp, pal.secondary)
        }
        Row(GlanceModifier.fillMaxWidth().defaultWeight().padding(top = 6.dp)) {
            week.forEach { day ->
                Column(GlanceModifier.defaultWeight().fillMaxHeight().padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    T(Fmt.weekdayNarrow(day.date), 11.sp, pal.secondary)
                    val s = day.shift.shown(c)
                    Box(GlanceModifier.fillMaxWidth().defaultWeight().padding(vertical = 3.dp), contentAlignment = Alignment.TopCenter) {
                        if (s != null) {
                            Art(s, c, tileW, tileH, 16f, WidgetArt.Corners(8f))
                            s.alarm(snap.now)?.let { a -> Box(GlanceModifier.padding(top = 2.dp)) { AlarmCapsule(a, small = true) } }
                        } else EmptyDayTile()
                    }
                    T(Fmt.dayNumber(day.date), 11.sp, weight = if (day.key == todayKey) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}

// ---- Large ---------------------------------------------------------------------------------------------------------

@Composable
private fun WeekList(snap: WidgetSnapshot, c: WidgetConf) {
    val size = LocalSize.current
    val week = snap.days(DayKey.weekStart(snap.now.toLocalDate()), 7)
    // The images fill the row height that results from the available height.
    val rowSpacing = 6.dp
    val header = 26.dp
    val rowHeight = ((size.height - 24.dp - header - rowSpacing * 7) / 7).coerceIn(26.dp, 52.dp)
    val artW = rowHeight * (34f / 26f)
    Column(GlanceModifier.fillMaxSize().padding(12.dp)) {
        Row(GlanceModifier.fillMaxWidth().height(header), verticalAlignment = Alignment.CenterVertically) {
            T(if (c.showHours) kw(snap.now.toLocalDate()) else L("Woche"), 17.sp, weight = FontWeight.Bold)
            Spacer(GlanceModifier.defaultWeight())
            if (c.showHours) T(hoursText(week), 15.sp, pal.secondary)
        }
        week.forEach { day ->
            Row(GlanceModifier.fillMaxWidth().padding(top = rowSpacing).height(rowHeight + rowSpacing), verticalAlignment = Alignment.CenterVertically) {
                T("${Fmt.weekdayShort(day.date)} ${Fmt.dayNumber(day.date)}", 12.sp, modifier = GlanceModifier.width(52.dp))
                Spacer(GlanceModifier.width(10.dp))
                val s = day.shift.shown(c)
                if (s != null) {
                    Art(s, c, artW, rowHeight, maxOf(14f, rowHeight.value * 0.5f), WidgetArt.Corners(7f), GlanceModifier.width(artW).height(rowHeight))
                    Spacer(GlanceModifier.width(10.dp))
                    T(s.name, 12.sp, weight = FontWeight.Bold, modifier = GlanceModifier.defaultWeight())
                    s.alarm(snap.now)?.let { a -> AlarmCapsule(a, small = true); Spacer(GlanceModifier.width(6.dp)) }
                    if (c.showTimes) T(if (s.allDay) L("ganztags") else s.timeRange, 12.sp, pal.secondary)
                } else {
                    T("–", 14.sp, pal.tertiary)
                    Spacer(GlanceModifier.defaultWeight())
                }
            }
        }
    }
}

@Composable
private fun TwoWeeks(snap: WidgetSnapshot, c: WidgetConf) {
    val size = LocalSize.current
    val start = DayKey.weekStart(snap.now.toLocalDate())
    val tileW = (size.width - 24.dp - 24.dp) / 7
    Column(GlanceModifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        for (w in 0 until 2) {
            val week = snap.days(start.plusDays(7L * w), 7)
            Column(GlanceModifier.fillMaxWidth().padding(top = if (w == 0) 0.dp else 12.dp)) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    T(kw(week.firstOrNull()?.date ?: snap.now.toLocalDate()), 12.sp, weight = FontWeight.Bold)
                    Spacer(GlanceModifier.defaultWeight())
                    if (c.showHours) T(hoursText(week), 12.sp, pal.secondary)
                }
                Row(GlanceModifier.fillMaxWidth().padding(top = 4.dp)) {
                    week.forEach { day ->
                        Column(GlanceModifier.defaultWeight().padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            T("${Fmt.weekdayNarrow(day.date)} ${Fmt.dayNumber(day.date)}", 10.sp, pal.secondary)
                            val s = day.shift.shown(c)
                            Box(GlanceModifier.fillMaxWidth().height(57.dp).padding(top = 3.dp), contentAlignment = Alignment.TopCenter) {
                                if (s != null) {
                                    Art(s, c, tileW, 54.dp, 18f, WidgetArt.Corners(9f))
                                    s.alarm(snap.now)?.let { a -> Box(GlanceModifier.padding(top = 2.dp)) { AlarmCapsule(a, small = true) } }
                                } else EmptyDayTile()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthGrid(snap: WidgetSnapshot, c: WidgetConf, extraLarge: Boolean) {
    val size = LocalSize.current
    val today = snap.now.toLocalDate()
    val todayKey = DayKey.key(today)
    val cells = DayKey.monthCells(today).let { it + List((7 - it.size % 7) % 7) { null } }
    val weeks = cells.chunked(7)
    val monthPrefix = todayKey.take(7)
    val month = snap.days.filter { it.key.startsWith(monthPrefix) }
    val byKey = snap.days.associateBy { it.key }
    val spec = if (extraLarge) 62.dp else 38.dp
    val cellH = ((size.height - 24.dp - 24.dp - 18.dp - 3.dp * weeks.size) / weeks.size).coerceIn(20.dp, spec)
    val cellW = (size.width - 24.dp - 3.dp * 6) / 7
    Column(GlanceModifier.fillMaxSize().padding(12.dp)) {
        Row(GlanceModifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically) {
            T(Fmt.monthYear(today), 17.sp, weight = FontWeight.Bold)
            Spacer(GlanceModifier.defaultWeight())
            if (c.showHours) T(hoursText(month), 15.sp, pal.secondary)
        }
        Row(GlanceModifier.fillMaxWidth().padding(top = 4.dp)) {
            DayKey.weekdaySymbols.forEach { T(it, 10.sp, pal.secondary, align = TextAlign.Center, modifier = GlanceModifier.defaultWeight()) }
        }
        weeks.forEach { week ->
            Row(GlanceModifier.fillMaxWidth().padding(top = 3.dp)) {
                week.forEachIndexed { i, date ->
                    val cellMod = GlanceModifier.defaultWeight().height(cellH).padding(start = if (i == 0) 0.dp else 1.5.dp, end = if (i == 6) 0.dp else 1.5.dp)
                    if (date == null) { Box(cellMod) {}; return@forEachIndexed }
                    val key = DayKey.key(date)
                    val s = byKey[key]?.shift.shown(c)
                    Box(cellMod) {
                        if (s != null) Art(s, c, cellW, cellH, 13f, WidgetArt.Corners(6f), showImage = c.showImages && extraLarge)
                        else Box(GlanceModifier.fillMaxSize().background(ImageProvider(R.drawable.widget_cell_empty))) {}
                        Box(GlanceModifier.fillMaxSize().padding(2.dp), contentAlignment = Alignment.TopStart) {
                            T(Fmt.dayNumber(date), 8.sp, pal.secondary, FontWeight.Medium)
                        }
                        s?.alarm(snap.now)?.let { a ->
                            Box(GlanceModifier.fillMaxSize().padding(bottom = 2.dp), contentAlignment = Alignment.BottomCenter) { AlarmCapsule(a, small = true) }
                        }
                        if (key == todayKey) Box(GlanceModifier.fillMaxSize().background(ImageProvider(R.drawable.widget_cell_today))) {}
                    }
                }
            }
        }
    }
}

// ---- Extra large (iPad on iOS) -------------------------------------------------------------------------------------

@Composable
private fun WeekTiles(snap: WidgetSnapshot, c: WidgetConf) {
    val size = LocalSize.current
    val week = snap.days(DayKey.weekStart(snap.now.toLocalDate()), 7)
    val tileW = (size.width - 24.dp - 48.dp) / 7
    val tileH = size.height - 24.dp - 26.dp - 10.dp - 18.dp - (if (c.showTimes) 18.dp else 0.dp) - 22.dp
    Column(GlanceModifier.fillMaxSize().padding(12.dp)) {
        Row(GlanceModifier.fillMaxWidth().height(26.dp), verticalAlignment = Alignment.CenterVertically) {
            T(kw(snap.now.toLocalDate()), 20.sp, weight = FontWeight.Bold)
            Spacer(GlanceModifier.defaultWeight())
            if (c.showHours) T(hoursText(week), 17.sp, pal.secondary)
        }
        Row(GlanceModifier.fillMaxWidth().defaultWeight().padding(top = 10.dp)) {
            week.forEach { day ->
                Column(GlanceModifier.defaultWeight().fillMaxHeight().padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    T(day.label(snap.now), 12.sp, pal.secondary, FontWeight.Bold)
                    val s = day.shift.shown(c)
                    Box(GlanceModifier.fillMaxWidth().defaultWeight().padding(vertical = 4.dp)) {
                        if (s != null) Art(s, c, tileW, tileH, 34f, WidgetArt.Corners(12f)) else EmptyDayTile()
                    }
                    if (s != null) {
                        if (c.showTimes) T(if (s.allDay) s.name else s.timeRange, 11.sp, pal.secondary)
                        s.alarm(snap.now)?.let { AlarmCapsule(it) }
                    }
                }
            }
        }
    }
}
