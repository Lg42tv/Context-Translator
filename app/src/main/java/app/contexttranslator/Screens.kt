package app.contexttranslator

import android.content.Intent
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt

private val NAV_LIGHT_SCRIM = android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val NAV_DARK_SCRIM = android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)

/**
 * [incoming] is the intent that started (or re-opened) the app. When it carries a query, e.g. from
 * the text-selection popup, that query is searched; [onIncomingHandled] clears it afterwards.
 */
@Composable
fun AppRoot(
    incoming: Intent? = null,
    onIncomingHandled: () -> Unit = {},
    vm: MainViewModel = viewModel(),
) {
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
    var licenseFile by rememberSaveable { mutableStateOf("") }
    BackHandler(enabled = screen != "main") {
        screen = when (screen) {
            "licenseText" -> "licenses"
            "licenses" -> "about"
            else -> "main"
        }
    }

    LaunchedEffect(incoming) {
        if (incoming != null) {
            val q = incoming.getStringExtra(EXTRA_QUERY)
            if (!q.isNullOrBlank()) {
                if (incoming.getBooleanExtra(EXTRA_WIKI, false)) {
                    vm.openExternalWiki(q, incoming.getStringExtra(EXTRA_SRC), incoming.getStringExtra(EXTRA_TRG))
                } else {
                    vm.openExternal(q, incoming.getStringExtra(EXTRA_SRC), incoming.getStringExtra(EXTRA_TRG))
                }
                screen = "main"
            }
            onIncomingHandled()
        }
    }

    AppTheme(themeMode = vm.themeMode, paletteId = vm.paletteId) {
        when (screen) {
            "settings" -> SettingsScreen(
                autoTranslate = vm.autoTranslate,
                onAutoTranslateChange = { vm.updateAutoTranslate(it) },
                autoDelayMs = vm.autoDelayMs,
                onAutoDelayChange = { vm.updateAutoDelay(it) },
                transcriptions = vm.transcriptions,
                onTranscriptionChange = { id, on -> vm.updateTranscription(id, on) },
                onlineVoice = vm.onlineVoice,
                onOnlineVoiceChange = { vm.updateOnlineVoice(it) },
                historyEnabled = vm.historyEnabled,
                onHistoryEnabledChange = { vm.updateHistoryEnabled(it) },
                saveLastState = vm.saveLastState,
                onSaveLastStateChange = { vm.updateSaveLastState(it) },
                fixedMode = vm.fixedMode,
                onFixedModeChange = { vm.updateFixedMode(it) },
                menuContext = vm.menuContext,
                onMenuContextChange = { vm.updateMenuContext(it) },
                menuWiki = vm.menuWiki,
                onMenuWikiChange = { vm.updateMenuWiki(it) },
                themeMode = vm.themeMode,
                onThemeModeChange = { vm.updateThemeMode(it) },
                paletteId = vm.paletteId,
                onPaletteChange = { vm.updatePalette(it) },
                onBack = { screen = "main" },
            )
            "history" -> HistoryScreen(
                entries = vm.historyItems,
                nameOf = vm::langName,
                onOpen = {
                    vm.openHistory(it)
                    screen = "main"
                },
                onDelete = { vm.removeHistory(it) },
                onClearAll = { vm.clearHistory() },
                onBack = { screen = "main" },
            )
            "favorites" -> FavoritesScreen(
                entries = vm.favoriteItems,
                nameOf = vm::langName,
                onOpen = {
                    vm.openFavorite(it)
                    screen = "main"
                },
                onRemove = { vm.removeFavorite(it) },
                onBack = { screen = "main" },
            )
            "about" -> AboutScreen(onBack = { screen = "main" }, onOpenLicenses = { screen = "licenses" })
            "licenses" -> LicensesScreen(
                onBack = { screen = "about" },
                onOpenText = {
                    licenseFile = it
                    screen = "licenseText"
                },
            )
            "licenseText" -> LicenseTextScreen(file = licenseFile, onBack = { screen = "licenses" })
            else -> MainScreen(
                vm = vm,
                onOpenSettings = { screen = "settings" },
                onOpenHistory = {
                    vm.refreshHistory()
                    screen = "history"
                },
                onOpenFavorites = { screen = "favorites" },
                onOpenAbout = { screen = "about" },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    entries: List<HistoryEntry>,
    nameOf: (String) -> String,
    onOpen: (HistoryEntry) -> Unit,
    onDelete: (HistoryEntry) -> Unit,
    onClearAll: () -> Unit,
    onBack: () -> Unit,
) {
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var showContext by rememberSaveable { mutableStateOf(true) }
    var showWiki by rememberSaveable { mutableStateOf(true) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("History") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                actions = {
                    if (entries.isNotEmpty()) {
                        TextButton(onClick = { confirmClear = true }) { Text("Clear all") }
                    }
                },
            )
        }
    ) { pad ->
        if (entries.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No history yet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(Modifier.padding(pad).fillMaxSize()) {
                item {
                    Text(
                        "Saved on this device. Tap a search to reopen it instantly from its saved copy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    )
                }
                item { ModeChips(showContext, showWiki, { showContext = it }, { showWiki = it }) }
                val shown = filterByMode(entries, showContext, showWiki)
                if (shown.isEmpty()) {
                    item {
                        Text(
                            "Nothing here.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(shown) { e -> HistoryRow(e, nameOf, onOpen, onDelete) }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all history?") },
            text = { Text("This removes every saved search from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClearAll()
                }) { Text("Clear all") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            },
        )
    }
}

/** The two filter chips at the top of the history and favourites lists. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeChips(
    context: Boolean,
    wiki: Boolean,
    onContext: (Boolean) -> Unit,
    onWiki: (Boolean) -> Unit,
) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(selected = context, onClick = { onContext(!context) }, label = { Text("Context") })
        FilterChip(selected = wiki, onClick = { onWiki(!wiki) }, label = { Text("Wikipedia") })
    }
}

/** Both chips on (or both off) shows everything; one chip shows only that backend's entries. */
private fun filterByMode(entries: List<HistoryEntry>, context: Boolean, wiki: Boolean): List<HistoryEntry> =
    if (context == wiki) entries else entries.filter { (it.mode == MODE_WIKI) == wiki }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    entries: List<HistoryEntry>,
    nameOf: (String) -> String,
    onOpen: (HistoryEntry) -> Unit,
    onRemove: (HistoryEntry) -> Unit,
    onBack: () -> Unit,
) {
    var showContext by rememberSaveable { mutableStateOf(true) }
    var showWiki by rememberSaveable { mutableStateOf(true) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Favourites") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
            )
        }
    ) { pad ->
        if (entries.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No favourites yet. Tap the heart on a result to save it.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
        } else {
            LazyColumn(Modifier.padding(pad).fillMaxSize()) {
                item {
                    Text(
                        "Saved on this device with their whole result. They stay here when the history is cleared.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    )
                }
                item { ModeChips(showContext, showWiki, { showContext = it }, { showWiki = it }) }
                val shown = filterByMode(entries, showContext, showWiki)
                if (shown.isEmpty()) {
                    item {
                        Text(
                            "Nothing here.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(shown) { e -> HistoryRow(e, nameOf, onOpen, onRemove, heart = true) }
            }
        }
    }
}

@Composable
private fun HistoryRow(
    e: HistoryEntry,
    nameOf: (String) -> String,
    onOpen: (HistoryEntry) -> Unit,
    onDelete: (HistoryEntry) -> Unit,
    heart: Boolean = false, // true in the favourites list: the button is a filled heart
) {
    val srcName = nameOf(e.srcCode)
    val trgName = nameOf(e.trgCode)
    val tag = if (e.mode == MODE_WIKI) " \u00b7 Wikipedia" else ""
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onOpen(e) }
            .padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                e.query,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "$srcName \u2192 $trgName$tag",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = { onDelete(e) }) {
            if (heart) {
                Icon(
                    painterResource(R.drawable.ic_heart),
                    "Remove from favourites",
                    tint = MaterialTheme.colorScheme.primary,
                )
            } else {
                Icon(Icons.Default.Close, "Remove from history")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    autoTranslate: Boolean,
    onAutoTranslateChange: (Boolean) -> Unit,
    autoDelayMs: Int,
    onAutoDelayChange: (Int) -> Unit,
    transcriptions: Set<String>,
    onTranscriptionChange: (String, Boolean) -> Unit,
    onlineVoice: Boolean,
    onOnlineVoiceChange: (Boolean) -> Unit,
    historyEnabled: Boolean,
    onHistoryEnabledChange: (Boolean) -> Unit,
    saveLastState: Boolean,
    onSaveLastStateChange: (Boolean) -> Unit,
    fixedMode: String,
    onFixedModeChange: (String) -> Unit,
    menuContext: Boolean,
    onMenuContextChange: (Boolean) -> Unit,
    menuWiki: Boolean,
    onMenuWikiChange: (Boolean) -> Unit,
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
            // ---------- Transcription ----------
            SectionTitle("Transcription")
            var transcriptionOpen by rememberSaveable { mutableStateOf(false) }
            ExpandRow(
                title = "Transcription",
                summary = if (transcriptions.isEmpty()) "None"
                else ALL_TRANSCRIPTIONS.filter { it in transcriptions }
                    .joinToString(", ") { transcriptionTitle(it) },
                open = transcriptionOpen,
                onToggle = { transcriptionOpen = !transcriptionOpen },
            )
            if (transcriptionOpen) {
                ALL_TRANSCRIPTIONS.forEach { id ->
                    val on = id in transcriptions
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onTranscriptionChange(id, !on) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = on, onCheckedChange = { onTranscriptionChange(id, it) })
                        Text(transcriptionTitle(id), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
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
            Spacer(Modifier.height(24.dp))

            // ---------- Translation ----------
            SectionTitle("Translation")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onAutoTranslateChange(!autoTranslate) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Automatic translation", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (autoTranslate) "On: translates while you type" else "Off: press Search to translate",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(checked = autoTranslate, onCheckedChange = onAutoTranslateChange)
            }
            if (autoTranslate) {
                Spacer(Modifier.height(12.dp))
                Text("Delay: $autoDelayMs ms", style = MaterialTheme.typography.bodyLarge)
                Slider(
                    value = autoDelayMs.toFloat(),
                    onValueChange = { onAutoDelayChange((it / 100f).roundToInt() * 100) },
                    valueRange = AUTO_DELAY_MIN.toFloat()..AUTO_DELAY_MAX.toFloat(),
                    // Stops every 100 ms.
                    steps = (AUTO_DELAY_MAX - AUTO_DELAY_MIN) / 100 - 1,
                )
            }
            Spacer(Modifier.height(24.dp))

            // ---------- History ----------
            SectionTitle("History")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onHistoryEnabledChange(!historyEnabled) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Save search history", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (historyEnabled) "On: searches are saved on this device" else "Off: searches are not saved",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(checked = historyEnabled, onCheckedChange = onHistoryEnabledChange)
            }
            Spacer(Modifier.height(24.dp))

            // ---------- Last open state ----------
            SectionTitle("Last open state")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onSaveLastStateChange(!saveLastState) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Save last open state", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when {
                            saveLastState -> "On: opens on Context or Wikipedia, as you left it"
                            fixedMode == MODE_WIKI -> "Off: always opens on Wikipedia"
                            else -> "Off: always opens on Context"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(checked = saveLastState, onCheckedChange = onSaveLastStateChange)
            }
            if (!saveLastState) {
                Spacer(Modifier.height(8.dp))
                OptionRow("Context", fixedMode == MODE_CONTEXT) { onFixedModeChange(MODE_CONTEXT) }
                OptionRow("Wikipedia", fixedMode == MODE_WIKI) { onFixedModeChange(MODE_WIKI) }
            }
            Spacer(Modifier.height(24.dp))

            // ---------- Text selection menu ----------
            SectionTitle("Text selection menu")
            var menuOpen by rememberSaveable { mutableStateOf(false) }
            ExpandRow(
                title = "Menu entries in other apps",
                summary = listOfNotNull(
                    "Context translate".takeIf { menuContext },
                    "Wiki translate".takeIf { menuWiki },
                ).joinToString(", ").ifEmpty { "None" },
                open = menuOpen,
                onToggle = { menuOpen = !menuOpen },
            )
            if (menuOpen) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onMenuContextChange(!menuContext) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = menuContext, onCheckedChange = onMenuContextChange)
                    Text("Context translate", style = MaterialTheme.typography.bodyLarge)
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onMenuWikiChange(!menuWiki) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = menuWiki, onCheckedChange = onMenuWikiChange)
                    Text("Wiki translate", style = MaterialTheme.typography.bodyLarge)
                }
            }
            Spacer(Modifier.height(24.dp))

            // ---------- Appearance (last; press to open) ----------
            SectionTitle("Appearance")
            var appearanceOpen by rememberSaveable { mutableStateOf(false) }
            val themeName = when (themeMode) {
                THEME_LIGHT -> "Light"
                THEME_DARK -> "Dark"
                THEME_BLACK -> "Black"
                else -> "System default"
            }
            ExpandRow(
                title = "Theme and color palette",
                summary = themeName + ", " + (if (effectiveId == PALETTE_DYNAMIC) "Dynamic" else paletteName),
                open = appearanceOpen,
                onToggle = { appearanceOpen = !appearanceOpen },
            )
            if (appearanceOpen) {
                Spacer(Modifier.height(8.dp))
                OptionRow("System default", themeMode == THEME_SYSTEM) { onThemeModeChange(THEME_SYSTEM) }
                OptionRow("Light", themeMode == THEME_LIGHT) { onThemeModeChange(THEME_LIGHT) }
                OptionRow("Dark", themeMode == THEME_DARK) { onThemeModeChange(THEME_DARK) }
                OptionRow("Black", themeMode == THEME_BLACK) { onThemeModeChange(THEME_BLACK) }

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
            }
        }
    }
}

/** A row that opens and closes when pressed: a title, a short summary of the current choice, and an arrow. */
@Composable
private fun ExpandRow(title: String, summary: String, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Icon(
            Icons.Default.ArrowDropDown,
            contentDescription = if (open) "Collapse" else "Expand",
            modifier = Modifier.rotate(if (open) 180f else 0f),
        )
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
