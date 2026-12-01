package ch.rolfwalker.shiftplanner.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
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
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider as GColor
import ch.rolfwalker.shiftplanner.R
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L

/*
 * Lock screen widgets, port of LockRectangular / LockCircular in WidgetViews.swift (iOS accessory families).
 * Lock screen widgets sit on the wallpaper: white text on a translucent dark background, like the iOS accessories.
 */

internal val LockBackground = GColor(Color(0x73000000))
private val LockWhite = GColor(Color.White)
private val LockSecondary = GColor(Color(0xCCFFFFFF))

@Composable
private fun LT(text: String, size: TextUnit, color: GColor = LockWhite, weight: FontWeight = FontWeight.Normal, align: TextAlign = TextAlign.Start) =
    Text(text, style = TextStyle(color = color, fontSize = size, fontWeight = weight, textAlign = align), maxLines = 1)

/** Next work shift with image, "Heute · F2", name, time and alarm. */
@Composable
internal fun LockRectangular(snap: WidgetSnapshot, c: WidgetConf) {
    val ctx: Context = LocalContext.current
    val d = snap.upcomingWork
    val s = d?.shift
    Row(GlanceModifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (d == null || s == null) {
            LT(L("Keine Schicht geplant"), 13.sp, LockSecondary)
            return@Row
        }
        if (c.showImages && s.image != null) {
            val bmp = WidgetArt.tile(ctx, s.copy(code = ""), true, 48f, 48f, 1f, WidgetArt.Corners(10f))
            Image(ImageProvider(bmp), s.code, GlanceModifier.size(48.dp), contentScale = ContentScale.FillBounds)
            Spacer(GlanceModifier.width(8.dp))
        }
        Column {
            LT("${d.label(snap.now)} · ${s.code}", 15.sp, weight = FontWeight.Bold)
            LT(s.name, 12.sp, LockSecondary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                LT(if (s.allDay) s.timeRange else L("%s Uhr", s.timeRange), 11.sp, LockSecondary)
                val a = s.alarm(snap.now)
                if (a != null) {
                    Spacer(GlanceModifier.width(6.dp))
                    Image(ImageProvider(R.drawable.widget_alarm), null, GlanceModifier.size(10.dp), colorFilter = ColorFilter.tint(LockWhite))
                    Spacer(GlanceModifier.width(2.dp))
                    LT(Fmt.time(a), 11.sp, weight = FontWeight.Bold)
                }
            }
        }
    }
}

/** Round: shift image in a circle with the code in a capsule, or code + weekday; alarm symbol top right. */
@Composable
internal fun LockCircular(snap: WidgetSnapshot, c: WidgetConf) {
    val ctx: Context = LocalContext.current
    val side = minOf(LocalSize.current.width.value, LocalSize.current.height.value).coerceAtLeast(40f)
    val d = snap.upcomingWork
    val s = d?.shift
    Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            s != null && c.showImages && s.image != null -> {
                val bmp = WidgetArt.tile(ctx, s.copy(code = ""), true, side - 4, side - 4, 1f, WidgetArt.Corners((side - 4) / 2))
                Image(ImageProvider(bmp), s.code, GlanceModifier.size((side - 4).dp), contentScale = ContentScale.FillBounds)
                Box(GlanceModifier.fillMaxSize().padding(bottom = 3.dp), contentAlignment = Alignment.BottomCenter) {
                    Box(GlanceModifier.background(ImageProvider(R.drawable.widget_capsule_alarm)).padding(horizontal = 5.dp)) {
                        LT(s.code, (side * 0.17f).coerceIn(10f, 15f).sp, weight = FontWeight.Bold, align = TextAlign.Center)
                    }
                }
            }
            s != null && d != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LT(s.code, (side * 0.26f).coerceIn(12f, 20f).sp, weight = FontWeight.Bold, align = TextAlign.Center)
                LT(Fmt.weekdayShort(d.date), 9.sp, LockSecondary, align = TextAlign.Center)
            }
            else -> Image(ImageProvider(R.drawable.widget_moon), L("Keine Schicht geplant"), GlanceModifier.size(22.dp), colorFilter = ColorFilter.tint(LockWhite))
        }
        if (s?.alarm(snap.now) != null) {
            Box(GlanceModifier.fillMaxSize().padding(top = 6.dp, end = 6.dp), contentAlignment = Alignment.TopEnd) {
                Image(ImageProvider(R.drawable.widget_alarm), null, GlanceModifier.size(11.dp), colorFilter = ColorFilter.tint(LockWhite))
            }
        }
    }
}
