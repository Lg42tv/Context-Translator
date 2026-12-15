package com.example.contextlite

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

private val NAV_LIGHT_SCRIM = android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val NAV_DARK_SCRIM = android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)

@Composable
fun AppRoot(vm: MainViewModel = viewModel()) {
    val dark = isDarkTheme(vm.themeMode)
    val activity = LocalContext.current as? ComponentActivity

    // Keep status/navigation bar icons readable when the in-app theme differs from the system theme.
    DisposableEffect(dark) {
        activity?.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ) { dark },
            navigationBarStyle = SystemBarStyle.auto(NAV_LIGHT_SCRIM, NAV_DARK_SCRIM) { dark },
        )
        onDispose { }
    }

    var screen by rememberSaveable { mutableStateOf("main") }
    BackHandler(enabled = screen != "main") { screen = "main" }

    AppTheme(themeMode = vm.themeMode, paletteId = vm.paletteId) {
        when (screen) {
            "settings" -> SettingsScreen(
                onlineVoice = vm.onlineVoice,
                onOnlineVoiceChange = { vm.updateOnlineVoice(it) },
                englishAccent = vm.englishAccent,
                onEnglishAccentChange = { vm.updateEnglishAccent(it) },
                themeMode = vm.themeMode,
                onThemeModeChange = { vm.updateThemeMode(it) },
                paletteId = vm.paletteId,
                onPaletteChange = { vm.updatePalette(it) },
                onBack = { screen = "main" },
            )
            "about" -> AboutScreen(onBack = { screen = "main" })
            else -> MainScreen(
                vm = vm,
                onOpenSettings = { screen = "settings" },
                onOpenAbout = { screen = "about" },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onlineVoice: Boolean,
    onOnlineVoiceChange: (Boolean) -> Unit,
    englishAccent: String,
    onEnglishAccentChange: (String) -> Unit,
    themeMode: String,
    onThemeModeChange: (String) -> Unit,
    paletteId: String,
    onPaletteChange: (String) -> Unit,
    onBack: () -> Unit,
) {
    val dark = isDarkTheme(themeMode)
    val ctx = LocalContext.current
    val dynamicOk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    // Without Material You support the "dynamic" choice falls back to the first palette.
    val effectiveId = if (paletteId == PALETTE_DYNAMIC && !dynamicOk) PALETTES.first().id else paletteId
    val paletteName = if (effectiveId == PALETTE_DYNAMIC) {
        "Dynamic (from your wallpaper)"
    } else {
        PALETTES.firstOrNull { it.id == effectiveId }?.name ?: PALETTES.first().name
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
            )
        }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            // ---------- Appearance ----------
            SectionTitle("Appearance")
            OptionRow("System default", themeMode == THEME_SYSTEM) { onThemeModeChange(THEME_SYSTEM) }
            OptionRow("Light", themeMode == THEME_LIGHT) { onThemeModeChange(THEME_LIGHT) }
            OptionRow("Dark", themeMode == THEME_DARK) { onThemeModeChange(THEME_DARK) }
            OptionRow("High contrast dark", themeMode == THEME_DARK_HC) { onThemeModeChange(THEME_DARK_HC) }

            Spacer(Modifier.height(16.dp))
            Text("Color palette", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (dynamicOk) {
                    PaletteCircle(
                        color = paletteSwatch(PALETTE_DYNAMIC, dark, ctx),
                        selected = effectiveId == PALETTE_DYNAMIC,
                        onClick = { onPaletteChange(PALETTE_DYNAMIC) },
                    )
                }
                PALETTES.forEach { p ->
                    PaletteCircle(
                        color = paletteSwatch(p.id, dark, ctx),
                        selected = effectiveId == p.id,
                        onClick = { onPaletteChange(p.id) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                paletteName,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Palettes are generated with Google's Material 3 color algorithm (HCT).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(24.dp))

            // ---------- Pronunciation ----------
            SectionTitle("Pronunciation")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOnlineVoiceChange(!onlineVoice) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Online pronunciation", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (onlineVoice) "On: using Reverso's voices" else "Off: using your phone's voice",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(checked = onlineVoice, onCheckedChange = onOnlineVoiceChange)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Online uses Reverso's data: the same voices as the Reverso website, downloaded from " +
                    "Reverso's servers. The word or sentence you listen to is sent to Reverso, and it " +
                    "needs an internet connection.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Off uses your phone's built-in text-to-speech. It works offline, but the language's " +
                    "voice must be installed on your phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Languages Reverso has no voice for (Catalan, Danish, Thai, Vietnamese) always use " +
                    "the phone's voice. If the online voice fails, the phone's voice is used as a backup.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(16.dp))
            Text("English accent", style = MaterialTheme.typography.titleSmall)
            OptionRow("American English", englishAccent != ACCENT_UK) { onEnglishAccentChange(ACCENT_US) }
            OptionRow("British English", englishAccent == ACCENT_UK) { onEnglishAccentChange(ACCENT_UK) }
            Spacer(Modifier.height(4.dp))
            Text(
                "Used for English words and sentences. When you search from English, the word also " +
                    "gets separate US and UK buttons.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

@Composable
private fun OptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun PaletteCircle(color: Color, selected: Boolean, onClick: () -> Unit) {
    val ring = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(color)
            .then(if (selected) Modifier.border(3.dp, ring, CircleShape) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                Icons.Default.Check,
                contentDescription = "Selected",
                tint = if (color.luminance() > 0.5f) Color.Black else Color.White,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).padding(16.dp)) {
            // Intentionally empty for now
        }
    }
}
