// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import uk.jj.tracewire.data.ThemeMode

/** Tracewire's own colour set, on top of Material's. */
@Immutable
data class Tw(
    val dark: Boolean,
    val bg: Color,
    val bgGlow: Color,
    val card: Color,
    val cardHi: Color,
    val border: Color,
    val text: Color,
    val dim: Color,
    val faint: Color,
    val accent: Color,     // cyan: downloads, live, primary actions
    val accentDeep: Color,
    val up: Color,         // violet: uploads
    val good: Color,
    val warn: Color,
    val bad: Color,
    val onAccent: Color,
)

val DarkTw = Tw(
    dark = true,
    bg = Color(0xFF060A14), bgGlow = Color(0xFF0E2148),
    card = Color(0xFF0D1424), cardHi = Color(0xFF131D33), border = Color(0x1F8FB4FF),
    text = Color(0xFFEAF1FF), dim = Color(0xFF9AA8C4), faint = Color(0xFF5D6B88),
    accent = Color(0xFF22D3EE), accentDeep = Color(0xFF0891B2), up = Color(0xFFA78BFA),
    good = Color(0xFF34D399), warn = Color(0xFFFBBF24), bad = Color(0xFFFB7185), onAccent = Color(0xFF04121A),
)

val LightTw = Tw(
    dark = false,
    bg = Color(0xFFF3F6FC), bgGlow = Color(0xFFDDEBFF),
    card = Color(0xFFFFFFFF), cardHi = Color(0xFFF6F9FF), border = Color(0x1A0B1630),
    text = Color(0xFF0B1630), dim = Color(0xFF4E5D7A), faint = Color(0xFF8A97B0),
    accent = Color(0xFF0891B2), accentDeep = Color(0xFF0E7490), up = Color(0xFF7C3AED),
    good = Color(0xFF059669), warn = Color(0xFFD97706), bad = Color(0xFFE11D48), onAccent = Color(0xFFFFFFFF),
)

val LocalTw = staticCompositionLocalOf { DarkTw }

private val type = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 34.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 19.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, letterSpacing = 1.1.sp),
)

/** Numbers line up when they tick over. */
val Mono = FontFamily.Monospace

@Composable
fun TracewireTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
    val tw = if (dark) DarkTw else LightTw
    val scheme = if (dark) darkColorScheme(
        primary = tw.accent, onPrimary = tw.onAccent, secondary = tw.up, background = tw.bg, onBackground = tw.text,
        surface = tw.card, onSurface = tw.text, surfaceVariant = tw.cardHi, onSurfaceVariant = tw.dim, outline = tw.border,
        error = tw.bad, surfaceContainerHigh = tw.cardHi, surfaceContainer = tw.card,
    ) else lightColorScheme(
        primary = tw.accent, onPrimary = tw.onAccent, secondary = tw.up, background = tw.bg, onBackground = tw.text,
        surface = tw.card, onSurface = tw.text, surfaceVariant = tw.cardHi, onSurfaceVariant = tw.dim, outline = tw.border,
        error = tw.bad, surfaceContainerHigh = tw.cardHi, surfaceContainer = tw.card,
    )
    CompositionLocalProvider(LocalTw provides tw) {
        MaterialTheme(colorScheme = scheme, typography = type, content = content)
    }
}
