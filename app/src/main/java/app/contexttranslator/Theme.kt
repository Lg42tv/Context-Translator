package app.contexttranslator

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dynamiccolor.ColorSpec.SpecVersion
import dynamiccolor.DynamicScheme
import dynamiccolor.Variant
import hct.Hct
import scheme.SchemeNeutral
import scheme.SchemeTonalSpot

const val THEME_SYSTEM = "system"
const val THEME_LIGHT = "light"
const val THEME_DARK = "dark"
const val THEME_BLACK = "black"
const val PALETTE_DYNAMIC = "dynamic"

/** A palette = a seed color run through Google's Material 3 algorithm (Google's material-color-utilities, Kotlin version). */
data class Palette(val id: String, val name: Int, val seed: Int, val style: Variant)

val PALETTES = listOf(
    Palette("blue", R.string.palette_blue, 0xFF1A73E8.toInt(), Variant.TONAL_SPOT),
    Palette("teal", R.string.palette_teal, 0xFF009688.toInt(), Variant.TONAL_SPOT),
    Palette("green", R.string.palette_green, 0xFF34A853.toInt(), Variant.TONAL_SPOT),
    Palette("amber", R.string.palette_amber, 0xFFFBBC04.toInt(), Variant.TONAL_SPOT),
    Palette("orange", R.string.palette_orange, 0xFFFF6D00.toInt(), Variant.TONAL_SPOT),
    Palette("rose", R.string.palette_rose, 0xFFE91E63.toInt(), Variant.TONAL_SPOT),
    Palette("purple", R.string.palette_purple, 0xFF6750A4.toInt(), Variant.TONAL_SPOT),
    Palette("slate", R.string.palette_slate, 0xFF607D8B.toInt(), Variant.NEUTRAL),
)

@Composable
fun isDarkTheme(themeMode: String): Boolean {
    val system = isSystemInDarkTheme()
    return when (themeMode) {
        THEME_LIGHT -> false
        THEME_DARK, THEME_BLACK -> true
        else -> system
    }
}

@Composable
fun AppTheme(themeMode: String, paletteId: String, layoutFactor: Float = 1f, content: @Composable () -> Unit) {
    val dark = isDarkTheme(themeMode)
    val black = themeMode == THEME_BLACK
    val ctx = LocalContext.current
    val scheme = remember(paletteId, dark, black) {
        colorSchemeFor(paletteId, dark, black, ctx)
    }
    // The layout size option: scales dp and sp together. 1 = the system size.
    val base = LocalDensity.current
    val density = remember(base, layoutFactor) {
        if (layoutFactor == 1f) base else Density(base.density * layoutFactor, base.fontScale)
    }
    CompositionLocalProvider(LocalDensity provides density) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

fun colorSchemeFor(paletteId: String, dark: Boolean, black: Boolean, context: Context): ColorScheme {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && paletteId == PALETTE_DYNAMIC) {
        if (!black) {
            return if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        // The Black theme needs its own surface colors, so use the wallpaper's primary as the seed.
        val seed = dynamicDarkColorScheme(context).primary.toArgb()
        return fromScheme(dynamicSchemeOf(seed, Variant.TONAL_SPOT, true), black = true)
    }

    val p = PALETTES.firstOrNull { it.id == paletteId } ?: PALETTES.first()
    return fromScheme(dynamicSchemeOf(p.seed, p.style, dark), black)
}

/**
 * The newest color spec that TonalSpot and Neutral support. The library itself falls back from the
 * 2026 spec to this one for these two styles (2026 only changes other styles), so asking for 2026
 * would give the same colors.
 */
private val COLOR_SPEC = SpecVersion.SPEC_2025

/** The Material 3 scheme for a seed color; contrast level 0.0 = standard. */
private fun dynamicSchemeOf(seed: Int, style: Variant, dark: Boolean): DynamicScheme =
    if (style == Variant.NEUTRAL) SchemeNeutral(Hct.fromInt(seed), dark, 0.0, COLOR_SPEC)
    else SchemeTonalSpot(Hct.fromInt(seed), dark, 0.0, COLOR_SPEC)

/** The color shown in the settings picker for a palette. */
fun paletteSwatch(paletteId: String, dark: Boolean, context: Context): Color {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && paletteId == PALETTE_DYNAMIC) {
        return (if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)).primary
    }
    val p = PALETTES.firstOrNull { it.id == paletteId } ?: PALETTES.first()
    return Color(dynamicSchemeOf(p.seed, p.style, dark).primary)
}

/**
 * AMOLED black ([black]): pure black backgrounds; the cards and containers keep their dark palette colors.
 */
private fun fromScheme(c: DynamicScheme, black: Boolean = false): ColorScheme = lightColorScheme(
    primary = Color(c.primary),
    onPrimary = Color(c.onPrimary),
    primaryContainer = Color(c.primaryContainer),
    onPrimaryContainer = Color(c.onPrimaryContainer),
    inversePrimary = Color(c.inversePrimary),
    secondary = Color(c.secondary),
    onSecondary = Color(c.onSecondary),
    secondaryContainer = Color(c.secondaryContainer),
    onSecondaryContainer = Color(c.onSecondaryContainer),
    tertiary = Color(c.tertiary),
    onTertiary = Color(c.onTertiary),
    tertiaryContainer = Color(c.tertiaryContainer),
    onTertiaryContainer = Color(c.onTertiaryContainer),
    background = if (black) Color.Black else Color(c.background),
    onBackground = Color(c.onBackground),
    surface = if (black) Color.Black else Color(c.surface),
    onSurface = Color(c.onSurface),
    surfaceVariant = Color(c.surfaceVariant),
    onSurfaceVariant = Color(c.onSurfaceVariant),
    surfaceTint = Color(c.primary),
    inverseSurface = Color(c.inverseSurface),
    inverseOnSurface = Color(c.inverseOnSurface),
    error = Color(c.error),
    onError = Color(c.onError),
    errorContainer = Color(c.errorContainer),
    onErrorContainer = Color(c.onErrorContainer),
    outline = Color(c.outline),
    outlineVariant = Color(c.outlineVariant),
    scrim = Color(c.scrim),
    surfaceBright = Color(c.surfaceBright),
    surfaceDim = if (black) Color.Black else Color(c.surfaceDim),
    surfaceContainerLowest = if (black) Color.Black else Color(c.surfaceContainerLowest),
    surfaceContainerLow = Color(c.surfaceContainerLow),
    surfaceContainer = Color(c.surfaceContainer),
    surfaceContainerHigh = Color(c.surfaceContainerHigh),
    surfaceContainerHighest = Color(c.surfaceContainerHighest),
)
