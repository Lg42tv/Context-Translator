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
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext

const val THEME_SYSTEM = "system"
const val THEME_LIGHT = "light"
const val THEME_DARK = "dark"
const val THEME_BLACK = "black"
const val PALETTE_DYNAMIC = "dynamic"

/** A palette = a seed color run through Google's Material 3 algorithm (see Mcu.java). */
data class Palette(val id: String, val name: String, val seed: Int, val style: Int)

val PALETTES = listOf(
    Palette("blue", "Blue", 0xFF1A73E8.toInt(), Mcu.STYLE_TONAL_SPOT),
    Palette("teal", "Teal", 0xFF009688.toInt(), Mcu.STYLE_TONAL_SPOT),
    Palette("green", "Green", 0xFF34A853.toInt(), Mcu.STYLE_TONAL_SPOT),
    Palette("amber", "Amber", 0xFFFBBC04.toInt(), Mcu.STYLE_TONAL_SPOT),
    Palette("orange", "Orange", 0xFFFF6D00.toInt(), Mcu.STYLE_TONAL_SPOT),
    Palette("rose", "Rose", 0xFFE91E63.toInt(), Mcu.STYLE_TONAL_SPOT),
    Palette("purple", "Purple", 0xFF6750A4.toInt(), Mcu.STYLE_TONAL_SPOT),
    Palette("slate", "Slate", 0xFF607D8B.toInt(), Mcu.STYLE_NEUTRAL),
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
fun AppTheme(themeMode: String, paletteId: String, content: @Composable () -> Unit) {
    val dark = isDarkTheme(themeMode)
    val black = themeMode == THEME_BLACK
    val ctx = LocalContext.current
    val scheme = remember(paletteId, dark, black) {
        colorSchemeFor(paletteId, dark, black, ctx)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

fun colorSchemeFor(paletteId: String, dark: Boolean, black: Boolean, context: Context): ColorScheme {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && paletteId == PALETTE_DYNAMIC) {
        if (!black) {
            return if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        // The Black theme needs its own surface colors, so use the wallpaper's primary as the seed.
        val seed = dynamicDarkColorScheme(context).primary.toArgb()
        return fromMcu(blackSurfaces(Mcu.scheme(seed, Mcu.STYLE_TONAL_SPOT, true, 0.0)))
    }

    val p = PALETTES.firstOrNull { it.id == paletteId } ?: PALETTES.first()
    val colors = Mcu.scheme(p.seed, p.style, dark, 0.0)
    return fromMcu(if (black) blackSurfaces(colors) else colors)
}

/** AMOLED black: pure black backgrounds, the cards and containers keep their dark palette colors. */
private fun blackSurfaces(c: IntArray): IntArray {
    val black = 0xFF000000.toInt()
    c[Mcu.BACKGROUND] = black
    c[Mcu.SURFACE] = black
    c[Mcu.SURFACE_DIM] = black
    c[Mcu.SURFACE_CONTAINER_LOWEST] = black
    return c
}

/** The color shown in the settings picker for a palette. */
fun paletteSwatch(paletteId: String, dark: Boolean, context: Context): Color {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && paletteId == PALETTE_DYNAMIC) {
        return (if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)).primary
    }
    val p = PALETTES.firstOrNull { it.id == paletteId } ?: PALETTES.first()
    return Color(Mcu.swatch(p.seed, p.style, dark))
}

private fun fromMcu(c: IntArray): ColorScheme = lightColorScheme(
    primary = Color(c[Mcu.PRIMARY]),
    onPrimary = Color(c[Mcu.ON_PRIMARY]),
    primaryContainer = Color(c[Mcu.PRIMARY_CONTAINER]),
    onPrimaryContainer = Color(c[Mcu.ON_PRIMARY_CONTAINER]),
    inversePrimary = Color(c[Mcu.INVERSE_PRIMARY]),
    secondary = Color(c[Mcu.SECONDARY]),
    onSecondary = Color(c[Mcu.ON_SECONDARY]),
    secondaryContainer = Color(c[Mcu.SECONDARY_CONTAINER]),
    onSecondaryContainer = Color(c[Mcu.ON_SECONDARY_CONTAINER]),
    tertiary = Color(c[Mcu.TERTIARY]),
    onTertiary = Color(c[Mcu.ON_TERTIARY]),
    tertiaryContainer = Color(c[Mcu.TERTIARY_CONTAINER]),
    onTertiaryContainer = Color(c[Mcu.ON_TERTIARY_CONTAINER]),
    background = Color(c[Mcu.BACKGROUND]),
    onBackground = Color(c[Mcu.ON_BACKGROUND]),
    surface = Color(c[Mcu.SURFACE]),
    onSurface = Color(c[Mcu.ON_SURFACE]),
    surfaceVariant = Color(c[Mcu.SURFACE_VARIANT]),
    onSurfaceVariant = Color(c[Mcu.ON_SURFACE_VARIANT]),
    surfaceTint = Color(c[Mcu.PRIMARY]),
    inverseSurface = Color(c[Mcu.INVERSE_SURFACE]),
    inverseOnSurface = Color(c[Mcu.INVERSE_ON_SURFACE]),
    error = Color(c[Mcu.ERROR]),
    onError = Color(c[Mcu.ON_ERROR]),
    errorContainer = Color(c[Mcu.ERROR_CONTAINER]),
    onErrorContainer = Color(c[Mcu.ON_ERROR_CONTAINER]),
    outline = Color(c[Mcu.OUTLINE]),
    outlineVariant = Color(c[Mcu.OUTLINE_VARIANT]),
    scrim = Color(c[Mcu.SCRIM]),
    surfaceBright = Color(c[Mcu.SURFACE_BRIGHT]),
    surfaceDim = Color(c[Mcu.SURFACE_DIM]),
    surfaceContainerLowest = Color(c[Mcu.SURFACE_CONTAINER_LOWEST]),
    surfaceContainerLow = Color(c[Mcu.SURFACE_CONTAINER_LOW]),
    surfaceContainer = Color(c[Mcu.SURFACE_CONTAINER]),
    surfaceContainerHigh = Color(c[Mcu.SURFACE_CONTAINER_HIGH]),
    surfaceContainerHighest = Color(c[Mcu.SURFACE_CONTAINER_HIGHEST]),
)
