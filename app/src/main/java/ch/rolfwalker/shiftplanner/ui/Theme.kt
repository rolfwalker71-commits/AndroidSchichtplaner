package ch.rolfwalker.shiftplanner.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** iOS system colors (light / dark), so the app looks like the iOS original. */
@Immutable
data class Tokens(
    val dark: Boolean,
    /** grouped background (systemGroupedBackground) */
    val background: Color,
    /** cell background (secondarySystemGroupedBackground) */
    val card: Color,
    val label: Color,
    val secondary: Color,
    val tertiary: Color,
    val separator: Color,
    val fill: Color,
    val accent: Color,
    val orange: Color, val blue: Color, val red: Color, val purple: Color, val teal: Color, val green: Color,
    val indigo: Color, val mint: Color, val cyan: Color, val pink: Color, val yellow: Color, val gray: Color, val brown: Color,
)

private val Light = Tokens(
    dark = false,
    background = Color(0xFFF2F2F7), card = Color.White, label = Color.Black, secondary = Color(0x993C3C43),
    tertiary = Color(0x4D3C3C43), separator = Color(0x4A3C3C43), fill = Color(0x1F787880), accent = Color(0xFF007AFF),
    orange = Color(0xFFFF9500), blue = Color(0xFF007AFF), red = Color(0xFFFF3B30), purple = Color(0xFFAF52DE),
    teal = Color(0xFF30B0C7), green = Color(0xFF34C759), indigo = Color(0xFF5856D6), mint = Color(0xFF00C7BE),
    cyan = Color(0xFF32ADE6), pink = Color(0xFFFF2D55), yellow = Color(0xFFFFCC00), gray = Color(0xFF8E8E93), brown = Color(0xFFA2845E),
)

private val Dark = Tokens(
    dark = true,
    background = Color.Black, card = Color(0xFF1C1C1E), label = Color.White, secondary = Color(0x99EBEBF5),
    tertiary = Color(0x4DEBEBF5), separator = Color(0x99545458), fill = Color(0x3D787880), accent = Color(0xFF0A84FF),
    orange = Color(0xFFFF9F0A), blue = Color(0xFF0A84FF), red = Color(0xFFFF453A), purple = Color(0xFFBF5AF2),
    teal = Color(0xFF40C8E0), green = Color(0xFF30D158), indigo = Color(0xFF5E5CE6), mint = Color(0xFF63E6E2),
    cyan = Color(0xFF64D2FF), pink = Color(0xFFFF375F), yellow = Color(0xFFFFD60A), gray = Color(0xFF8E8E93), brown = Color(0xFFAC8E68),
)

val LocalTok = staticCompositionLocalOf { Light }
val Tok: Tokens @Composable get() = LocalTok.current

@Composable
fun ShiftTheme(content: @Composable () -> Unit) {
    val t = if (isSystemInDarkTheme()) Dark else Light
    val scheme = if (t.dark) darkColorScheme(
        primary = t.accent, background = t.background, surface = t.background, surfaceContainer = t.card,
        surfaceContainerLow = t.card, surfaceContainerHigh = Color(0xFF2C2C2E), surfaceContainerHighest = Color(0xFF3A3A3C),
        onSurfaceVariant = t.secondary, error = t.red, outlineVariant = t.separator,
    ) else lightColorScheme(
        primary = t.accent, background = t.background, surface = t.background, surfaceContainer = t.card,
        surfaceContainerLow = t.card, surfaceContainerHigh = Color(0xFFF7F7FA), surfaceContainerHighest = Color(0xFFE5E5EA),
        onSurfaceVariant = t.secondary, error = t.red, outlineVariant = t.separator,
    )
    CompositionLocalProvider(LocalTok provides t) { MaterialTheme(colorScheme = scheme, content = content) }
}

/** "#E8A87C" → Color (ColorHex.swift). */
fun colorOf(hex: String): Color {
    val v = hex.trim().removePrefix("#").toLongOrNull(16) ?: 0x888888
    return Color(0xFF000000 or (v and 0xFFFFFF))
}

/** Color → "#RRGGBB". */
fun Color.hexString(): String {
    fun c(f: Float) = Math.round(f * 255).coerceIn(0, 255)
    return "#%02X%02X%02X".format(c(red), c(green), c(blue))
}

/** Readable text color on this background. */
val Color.readableForeground: Color
    get() = if (0.299 * red + 0.587 * green + 0.114 * blue > 0.6) Color.Black.copy(alpha = 0.85f) else Color.White
