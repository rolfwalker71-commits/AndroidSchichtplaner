package ch.rolfwalker.shiftplanner.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.AlarmOn
import androidx.compose.material.icons.filled.ArrowCircleRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.rolfwalker.shiftplanner.core.Fmt
import java.time.LocalDate
import kotlin.math.cos
import kotlin.math.sin

/*
 * Vector illustrations for onboarding and screen headers (port of Onboarding/OnboardingArt.swift).
 * Drawn purely with Compose shapes and Material icons (SF Symbols replaced by the closest Material icon).
 * Every art is laid out in a 280 dp high box; offsets are relative to its center like the SwiftUI ZStack.
 */

/** Colors of the illustrations (Palette in Swift). */
object ArtPalette {
    val early = Color(0xFFE8A87C)
    val late = Color(0xFFC4B5E8)
    val night = Color(0xFF8FA8D8)
    val off = Color(0xFFE8D48A)
    val vacation = Color(0xFF7DCEA0)
    val ink = Color(0xFF2B2D42)
}

private val ArtHeight = 280.dp

/** Soft colored glow (Circle with blur in Swift; a radial gradient works on every API level). */
@Composable
fun Blob(color: Color, size: Dp = 220.dp, x: Dp = 0.dp, y: Dp = 0.dp) {
    Box(
        Modifier.offset(x, y).requiredSize(size + 56.dp)
            .background(Brush.radialGradient(listOf(color.copy(alpha = 0.35f), color.copy(alpha = 0.22f), Color.Transparent)), CircleShape),
    )
}

/** Small code chip of the illustrations. */
@Composable
fun MiniChip(code: String, color: Color, scale: Float = 1f) {
    Box(
        Modifier.size(33.dp * scale, 25.dp * scale).background(color, RoundedCornerShape(9.dp * scale)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            code, color = color.readableForeground, fontWeight = FontWeight.Black, fontFamily = FontFamily.SansSerif,
            fontSize = (if (code.length > 3) 10f else 12f).times(scale).sp, maxLines = 1, softWrap = false,
        )
    }
}

/** Gentle up and down motion (the `.floating()` modifier in Swift). */
@Composable
private fun Modifier.floating(amount: Float = 6f, delay: Double = 0.0): Modifier {
    val t = rememberInfiniteTransition(label = "floating")
    val v by t.animateFloat(
        initialValue = amount, targetValue = -amount,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse, StartOffset((delay * 1000).toInt())),
        label = "float",
    )
    return this.graphicsLayer { translationY = v * density }
}

/** Icon in a round "badge" with background and shadow (Image(systemName:).padding().background(.background, in: .circle).shadow()). */
@Composable
private fun RoundBadge(icon: ImageVector, tint: Color, iconSize: Dp, pad: Dp, background: Color = Tok.card, modifier: Modifier = Modifier) {
    Box(modifier.shadow(6.dp, CircleShape).background(background, CircleShape).padding(pad), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun ArtBox(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.fillMaxWidth().height(ArtHeight), contentAlignment = Alignment.Center, content = content)

private fun Modifier.card(shape: Shape, color: Color, elevation: Dp) = this.shadow(elevation, shape).background(color, shape)

// ---- 1 Welcome ----------------------------------------------------------------------------------------------------

@Composable
fun WelcomeArt(modifier: Modifier = Modifier) {
    val e = ArtPalette.early; val l = ArtPalette.late; val n = ArtPalette.night; val o = ArtPalette.off
    val rows: List<List<Pair<String, Color>?>> = listOf(
        listOf("F2" to e, "F2" to e, "S1" to l, "S1" to l, "Frei" to o, "Frei" to o, "N" to n),
        listOf("N" to n, "Frei" to o, "Frei" to o, "F2" to e, "F2" to e, "S1" to l, null),
    )
    ArtBox(modifier) {
        Blob(ArtPalette.early, x = (-80).dp, y = (-40).dp)
        Blob(ArtPalette.night, x = 90.dp, y = 30.dp)
        Column(
            Modifier.floating(5f).rotate(-4f).width(298.dp).card(RoundedCornerShape(24.dp), Tok.card, 18.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Fmt.pattern("LLLL", LocalDate.now()), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Tok.label)
                Spacer(Modifier.weight(1f))
                Icon(Icons.Filled.CalendarMonth, null, tint = Tok.red, modifier = Modifier.size(20.dp))
            }
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { cell -> if (cell != null) MiniChip(cell.first, cell.second) else Spacer(Modifier.size(33.dp, 25.dp)) }
                }
            }
        }
        Icon(Icons.Filled.WbSunny, null, tint = Tok.orange, modifier = Modifier.offset((-135).dp, (-80).dp).floating(8f, 0.4).size(38.dp))
        Icon(Icons.Filled.NightsStay, null, tint = ArtPalette.night, modifier = Modifier.offset(135.dp, 80.dp).floating(8f, 0.8).size(34.dp))
        RoundBadge(Icons.Filled.AlarmOn, ArtPalette.vacation, 28.dp, 10.dp, background = ArtPalette.ink,
            modifier = Modifier.offset(130.dp, (-90).dp).floating(6f, 0.2))
    }
}

// ---- 2 Shift types ------------------------------------------------------------------------------------------------

@Composable
fun ShiftsArt(modifier: Modifier = Modifier) {
    data class Card(val code: String, val name: String, val time: String, val color: Color)
    val cards = listOf(
        Card("F2", "Frühdienst", "06:30–15:00", ArtPalette.early),
        Card("S1", "Spätdienst", "14:00–22:00", ArtPalette.late),
        Card("N", "Nachtdienst", "22:00–06:00", ArtPalette.night),
    )
    ArtBox(modifier) {
        Blob(ArtPalette.late, x = 70.dp, y = (-50).dp)
        cards.forEachIndexed { i, c ->
            Row(
                Modifier.offset(((i - 1) * 10).dp, ((i - 1) * 74).dp).floating(4f, i * 0.3).rotate((i - 1) * 4f)
                    .width(250.dp).card(RoundedCornerShape(20.dp), Tok.card, 12.dp).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MiniChip(c.code, c.color, scale = 1.15f)
                Column(Modifier.weight(1f)) {
                    Text(c.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Tok.label)
                    Text(c.time, style = MaterialTheme.typography.bodySmall, color = Tok.secondary)
                }
                Box(Modifier.size(12.dp).background(c.color, CircleShape))
            }
        }
        RoundBadge(Icons.Filled.Palette, ArtPalette.early, 26.dp, 12.dp, modifier = Modifier.offset(125.dp, (-100).dp).floating(7f))
    }
}

// ---- 3 Reminders --------------------------------------------------------------------------------------------------

@Composable
fun BellArt(modifier: Modifier = Modifier) {
    ArtBox(modifier) {
        Blob(Tok.orange, x = (-60).dp, y = 30.dp)
        // Phone
        Box(Modifier.size(150.dp, 250.dp).background(ArtPalette.ink, RoundedCornerShape(36.dp)).padding(6.dp)) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(ArtPalette.night, ArtPalette.late)), RoundedCornerShape(28.dp)))
            Box(Modifier.align(Alignment.TopCenter).padding(top = 6.dp).size(52.dp, 15.dp).background(Color.Black, RoundedCornerShape(50)))
        }
        // Notification
        Column(
            Modifier.offset(40.dp, (-50).dp).floating(6f).width(190.dp)
                .card(RoundedCornerShape(16.dp), Tok.card.copy(alpha = 0.94f), 10.dp).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(18.dp).background(ArtPalette.early, RoundedCornerShape(6.dp)))
                Text("F2", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Tok.label)
                Spacer(Modifier.weight(1f))
                Text("18:00", style = MaterialTheme.typography.labelSmall, color = Tok.secondary)
            }
            Text("06:30–15:00 · 30 min", style = MaterialTheme.typography.labelSmall, color = Tok.secondary)
        }
        Box(Modifier.offset((-90).dp, 70.dp).floating(8f, 0.5).rotate(-12f)) {
            RoundBadge(Icons.Filled.NotificationsActive, Tok.yellow, 44.dp, 16.dp)
            Box(Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 14.dp).size(13.dp).background(Tok.red, CircleShape))
        }
    }
}

// ---- 4 Calendar ---------------------------------------------------------------------------------------------------

@Composable
fun CalendarArt(modifier: Modifier = Modifier) {
    ArtBox(modifier) {
        Blob(Tok.red, x = 70.dp, y = (-30).dp)
        Column(Modifier.floating(5f).rotate(3f).width(220.dp).shadow(16.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).background(Tok.card)) {
            Box(Modifier.fillMaxWidth().height(34.dp).background(Tok.red), contentAlignment = Alignment.Center) {
                Text(Fmt.pattern("LLLL", LocalDate.now()), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
            }
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EventRow("F2", ArtPalette.early, 150.dp)
                EventRow("F2", ArtPalette.early, 150.dp)
                EventRow("S1", ArtPalette.late, 120.dp)
                EventRow("N", ArtPalette.night, 170.dp)
            }
        }
        listOf(Icons.Filled.Cloud, Icons.Filled.Email, Icons.Filled.Dns).forEachIndexed { i, icon ->
            RoundBadge(icon, ArtPalette.ink, 20.dp, 11.dp, modifier = Modifier.offset((-125).dp, ((i - 1) * 70).dp).floating(6f, i * 0.3))
        }
    }
}

@Composable
private fun EventRow(code: String, color: Color, width: Dp) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(5.dp, 28.dp).background(color, RoundedCornerShape(3.dp)))
        Box(Modifier.size(width.coerceAtMost(173.dp), 28.dp).background(color.copy(alpha = 0.35f), RoundedCornerShape(8.dp)), contentAlignment = Alignment.CenterStart) {
            Text(code, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Tok.label, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

// ---- 5 Widgets and live notification ------------------------------------------------------------------------------

@Composable
fun WidgetsArt(modifier: Modifier = Modifier) {
    ArtBox(modifier) {
        Blob(ArtPalette.vacation, x = (-70).dp, y = 40.dp)
        Box(Modifier.size(170.dp, 260.dp).background(ArtPalette.ink, RoundedCornerShape(36.dp)).padding(6.dp)) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.linearGradient(listOf(ArtPalette.late.copy(alpha = 0.9f), ArtPalette.night.copy(alpha = 0.9f))), RoundedCornerShape(29.dp),
                ),
            )
        }
        // Status bar pill with timer (Dynamic Island on iOS)
        Row(
            Modifier.offset(y = (-112).dp).height(28.dp).background(Color.Black, RoundedCornerShape(50)).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MiniChip("F2", ArtPalette.early, scale = 0.8f)
            Text("5:42", color = Color.White, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
        }
        // Widget
        Column(
            Modifier.offset(y = 10.dp).card(RoundedCornerShape(18.dp), Tok.card, 8.dp).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("41", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Tok.label)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("F2" to ArtPalette.early, "F2" to ArtPalette.early, "S1" to ArtPalette.late, "N" to ArtPalette.night).forEach { (c, col) ->
                    Box(Modifier.size(24.dp, 30.dp).background(col, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                        Text(c, fontSize = 9.sp, fontWeight = FontWeight.Black, color = col.readableForeground)
                    }
                }
            }
        }
        RoundBadge(Icons.Filled.Widgets, ArtPalette.ink, 26.dp, 12.dp, modifier = Modifier.offset(110.dp, (-70).dp).floating(7f))
        RoundBadge(Icons.Filled.Lock, ArtPalette.ink, 22.dp, 12.dp, modifier = Modifier.offset((-115).dp, 80.dp).floating(7f, 0.5))
    }
}

// ---- 6 Ready ------------------------------------------------------------------------------------------------------

@Composable
fun ReadyArt(modifier: Modifier = Modifier) {
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow)) }
    val p = pop.value
    val colors = listOf(ArtPalette.early, ArtPalette.late, ArtPalette.night, ArtPalette.off, ArtPalette.vacation)
    ArtBox(modifier) {
        Blob(ArtPalette.vacation, size = 260.dp)
        for (i in 0 until 14) {
            val angle = i / 14.0 * 2 * Math.PI
            val r = if (i % 2 == 0) 12.dp else 8.dp
            val rx = 40 + (120 - 40) * p
            val ry = 36 + (105 - 36) * p
            Box(
                Modifier.offset((cos(angle) * rx).dp, (sin(angle) * ry).dp).size(r)
                    .graphicsLayer { alpha = p.coerceIn(0f, 1f) }.background(colors[i % 5], CircleShape),
            )
        }
        val s = 0.4f + 0.6f * p
        Box(
            Modifier.graphicsLayer { scaleX = s; scaleY = s }.size(110.dp)
                .shadow(16.dp, CircleShape, ambientColor = ArtPalette.vacation, spotColor = ArtPalette.vacation)
                .background(ArtPalette.vacation, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(70.dp))
        }
    }
}

// ---- Header illustrations for screens -----------------------------------------------------------------------------

/** PDF roster becomes shifts in the calendar. */
@Composable
fun ImportArt(modifier: Modifier = Modifier) {
    val cols = listOf(ArtPalette.early, ArtPalette.late, ArtPalette.night, ArtPalette.off)
    ArtBox(modifier) {
        Blob(ArtPalette.night, x = (-60).dp, y = 20.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.rotate(-5f).card(RoundedCornerShape(14.dp), Tok.card, 10.dp).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text("PDF", fontSize = 11.sp, fontWeight = FontWeight.Black, color = Tok.red)
                for (r in 0 until 4) Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (c in 0 until 6) Box(Modifier.size(14.dp, 11.dp).background(cols[(r + c) % 4].copy(alpha = 0.7f), RoundedCornerShape(3.dp)))
                }
            }
            Icon(Icons.Filled.ArrowCircleRight, null, tint = ArtPalette.vacation, modifier = Modifier.floating(4f).size(34.dp))
            Column(
                Modifier.rotate(4f).card(RoundedCornerShape(14.dp), Tok.card, 10.dp).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                MiniChip("F2", ArtPalette.early); MiniChip("S1", ArtPalette.late); MiniChip("N", ArtPalette.night)
            }
        }
    }
}

/** Image generation. */
@Composable
fun ImageGenArt(modifier: Modifier = Modifier) {
    ArtBox(modifier) {
        Blob(ArtPalette.late, x = 40.dp, y = (-20).dp)
        Box(
            Modifier.floating(5f).rotate(-4f).size(190.dp).shadow(14.dp, RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(listOf(ArtPalette.early, ArtPalette.late)), RoundedCornerShape(26.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.AccountBox, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(110.dp))
        }
        Icon(Icons.Filled.AutoAwesome, null, tint = Tok.yellow, modifier = Modifier.offset(100.dp, (-90).dp).floating(8f, 0.3).size(44.dp))
        RoundBadge(Icons.Filled.AutoFixHigh, ArtPalette.ink, 34.dp, 14.dp, modifier = Modifier.offset((-105).dp, 80.dp).floating(7f, 0.6))
    }
}

/** Settings: gear, bell, calendar. */
@Composable
fun SettingsArt(modifier: Modifier = Modifier) {
    ArtBox(modifier) {
        Blob(ArtPalette.vacation, x = (-50).dp, y = 10.dp)
        Icon(Icons.Filled.Settings, null, tint = ArtPalette.ink.copy(alpha = 0.85f), modifier = Modifier.floating(4f).rotate(12f).size(140.dp))
        RoundBadge(Icons.Filled.Notifications, Tok.orange, 34.dp, 14.dp, modifier = Modifier.offset(100.dp, (-70).dp).floating(7f))
        RoundBadge(Icons.Filled.CalendarMonth, Tok.red, 32.dp, 14.dp, modifier = Modifier.offset((-105).dp, 60.dp).floating(7f, 0.4))
        RoundBadge(Icons.Filled.Public, ArtPalette.night, 28.dp, 12.dp, modifier = Modifier.offset(105.dp, 75.dp).floating(6f, 0.7))
    }
}

// ---- Headers ------------------------------------------------------------------------------------------------------

/** Compact header above lists and forms (illustration scaled down to [height]). */
@Composable
fun IllustratedHeader(height: Dp = 150.dp, modifier: Modifier = Modifier, art: @Composable () -> Unit) {
    val s = height / ArtHeight
    Box(modifier.fillMaxWidth().height(height).clipToBounds(), contentAlignment = Alignment.Center) {
        Box(Modifier.requiredSize(420.dp, ArtHeight).graphicsLayer { scaleX = s; scaleY = s }, contentAlignment = Alignment.Center) { art() }
    }
}

/** Illustrated header as the first (transparent) row of a list. */
fun LazyListScope.headerSection(art: @Composable () -> Unit) = item { IllustratedHeader(art = art) }
