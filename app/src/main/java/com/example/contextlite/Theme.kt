package com.example.contextlite

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs

const val THEME_SYSTEM = "system"
const val THEME_LIGHT = "light"
const val THEME_DARK = "dark"
const val PALETTE_DYNAMIC = "dynamic"

/** A Material 3 palette generated from one seed hue. */
data class Palette(val id: String, val name: String, val hue: Float, val sat: Float)

val PALETTES = listOf(
    Palette("blue", "Blue", 215f, 0.62f),
    Palette("teal", "Teal", 178f, 0.60f),
    Palette("green", "Green", 125f, 0.45f),
    Palette("amber", "Amber", 42f, 0.75f),
    Palette("orange", "Orange", 22f, 0.75f),
    Palette("rose", "Rose", 345f, 0.62f),
    Palette("purple", "Purple", 272f, 0.50f),
    Palette("slate", "Slate", 210f, 0.18f),
)

@Composable
fun isDarkTheme(themeMode: String): Boolean {
    val system = isSystemInDarkTheme()
    return when (themeMode) {
        THEME_LIGHT -> false
        THEME_DARK -> true
        else -> system
    }
}

@Composable
fun AppTheme(themeMode: String, paletteId: String, content: @Composable () -> Unit) {
    val dark = isDarkTheme(themeMode)
    val ctx = LocalContext.current
    val scheme = remember(paletteId, dark) { colorSchemeFor(paletteId, dark, ctx) }
    MaterialTheme(colorScheme = scheme, content = content)
}

fun colorSchemeFor(paletteId: String, dark: Boolean, context: Context): ColorScheme {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && paletteId == PALETTE_DYNAMIC) {
        return if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    val p = PALETTES.firstOrNull { it.id == paletteId } ?: PALETTES.first()
    return if (dark) darkScheme(p) else lightScheme(p)
}

private fun hsl(h: Float, s: Float, l: Float): Color {
    val hh = ((h % 360f) + 360f) % 360f
    val ss = s.coerceIn(0f, 1f)
    val ll = l.coerceIn(0f, 1f)
    val c = (1f - abs(2f * ll - 1f)) * ss
    val hp = hh / 60f
    val x = c * (1f - abs(hp % 2f - 1f))
    val rgb = when {
        hp < 1f -> Triple(c, x, 0f)
        hp < 2f -> Triple(x, c, 0f)
        hp < 3f -> Triple(0f, c, x)
        hp < 4f -> Triple(0f, x, c)
        hp < 5f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val m = ll - c / 2f
    return Color(
        (rgb.first + m).coerceIn(0f, 1f),
        (rgb.second + m).coerceIn(0f, 1f),
        (rgb.third + m).coerceIn(0f, 1f),
    )
}

private fun lightScheme(p: Palette): ColorScheme {
    val h = p.hue
    val s = p.sat
    val n = s * 0.35f // neutral tint
    val h3 = h + 60f
    return lightColorScheme(
        primary = hsl(h, s, 0.40f),
        onPrimary = Color.White,
        primaryContainer = hsl(h, s, 0.90f),
        onPrimaryContainer = hsl(h, s, 0.12f),
        secondary = hsl(h, s * 0.45f, 0.42f),
        onSecondary = Color.White,
        secondaryContainer = hsl(h, s * 0.5f, 0.90f),
        onSecondaryContainer = hsl(h, s * 0.5f, 0.13f),
        tertiary = hsl(h3, s * 0.5f, 0.42f),
        onTertiary = Color.White,
        tertiaryContainer = hsl(h3, s * 0.55f, 0.90f),
        onTertiaryContainer = hsl(h3, s * 0.55f, 0.13f),
        background = hsl(h, n, 0.985f),
        onBackground = hsl(h, n, 0.10f),
        surface = hsl(h, n, 0.985f),
        onSurface = hsl(h, n, 0.10f),
        surfaceVariant = hsl(h, n, 0.90f),
        onSurfaceVariant = hsl(h, n, 0.30f),
        outline = hsl(h, n, 0.46f),
        outlineVariant = hsl(h, n, 0.80f),
        surfaceTint = hsl(h, s, 0.40f),
        surfaceBright = hsl(h, n, 0.985f),
        surfaceDim = hsl(h, n, 0.875f),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = hsl(h, n, 0.965f),
        surfaceContainer = hsl(h, n, 0.945f),
        surfaceContainerHigh = hsl(h, n, 0.925f),
        surfaceContainerHighest = hsl(h, n, 0.905f),
    )
}

private fun darkScheme(p: Palette): ColorScheme {
    val h = p.hue
    val s = p.sat
    val n = s * 0.35f
    val h3 = h + 60f
    return darkColorScheme(
        primary = hsl(h, s, 0.78f),
        onPrimary = hsl(h, s, 0.18f),
        primaryContainer = hsl(h, s, 0.28f),
        onPrimaryContainer = hsl(h, s, 0.90f),
        secondary = hsl(h, s * 0.45f, 0.78f),
        onSecondary = hsl(h, s * 0.45f, 0.20f),
        secondaryContainer = hsl(h, s * 0.45f, 0.28f),
        onSecondaryContainer = hsl(h, s * 0.45f, 0.90f),
        tertiary = hsl(h3, s * 0.5f, 0.78f),
        onTertiary = hsl(h3, s * 0.5f, 0.20f),
        tertiaryContainer = hsl(h3, s * 0.5f, 0.28f),
        onTertiaryContainer = hsl(h3, s * 0.5f, 0.90f),
        background = hsl(h, n, 0.07f),
        onBackground = hsl(h, n, 0.90f),
        surface = hsl(h, n, 0.07f),
        onSurface = hsl(h, n, 0.90f),
        surfaceVariant = hsl(h, n, 0.27f),
        onSurfaceVariant = hsl(h, n, 0.78f),
        outline = hsl(h, n, 0.56f),
        outlineVariant = hsl(h, n, 0.27f),
        surfaceTint = hsl(h, s, 0.78f),
        surfaceBright = hsl(h, n, 0.20f),
        surfaceDim = hsl(h, n, 0.07f),
        surfaceContainerLowest = hsl(h, n, 0.05f),
        surfaceContainerLow = hsl(h, n, 0.095f),
        surfaceContainer = hsl(h, n, 0.115f),
        surfaceContainerHigh = hsl(h, n, 0.14f),
        surfaceContainerHighest = hsl(h, n, 0.165f),
    )
}
