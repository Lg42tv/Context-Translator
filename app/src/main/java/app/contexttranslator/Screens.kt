package app.contexttranslator

import androidx.compose.ui.res.stringResource
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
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
    val appCtx = LocalContext.current
    val activity = appCtx as? ComponentActivity

    // Set when the user was sent to the system notification settings; checked when the app comes back.
    var awaitingNotificationSettings by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && awaitingNotificationSettings) {
                awaitingNotificationSettings = false
                if (QuickNotification.allowed(appCtx)) vm.updateNotification(true)
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    // Asked only when the user switches the notification on in Settings.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            vm.updateNotification(true)
        } else {
            Toast.makeText(appCtx, R.string.notification_denied, Toast.LENGTH_LONG).show()
            // Refused for good (the system no longer shows its dialog): send the user to the system settings.
            if (activity?.shouldShowRequestPermissionRationale(QuickNotification.PERMISSION) == false) {
                awaitingNotificationSettings = true
                QuickNotification.openSystemSettings(appCtx)
            }
        }
    }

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
            "log" -> "settings"
            else -> "main"
        }
    }

    // On the search screen, Back first clears the result of the open tab; only an empty tab lets the app close.
    BackHandler(enabled = screen == "main" && vm.hasResultToClear) { vm.clearCurrent() }

    LaunchedEffect(incoming) {
        if (incoming != null) {
            val q = incoming.getStringExtra(EXTRA_QUERY)
            if (!q.isNullOrBlank()) {
                if (incoming.getBooleanExtra(EXTRA_WIKI, false)) {
                    vm.openExternalWiki(q, incoming.getStringExtra(EXTRA_SRC), incoming.getStringExtra(EXTRA_TRG))
                } else if (incoming.getBooleanExtra(EXTRA_GOOGLE, false)) {
                    vm.openExternalGoogle(q, incoming.getStringExtra(EXTRA_SRC), incoming.getStringExtra(EXTRA_TRG))
                } else {
                    vm.openExternal(q, incoming.getStringExtra(EXTRA_SRC), incoming.getStringExtra(EXTRA_TRG))
                }
                screen = "main"
            }
            onIncomingHandled()
        }
    }

    AppTheme(themeMode = vm.themeMode, paletteId = vm.paletteId, layoutFactor = vm.layoutFactor) {
        Box(Modifier.fillMaxSize()) {
        when (screen) {
            "settings" -> SettingsScreen(
                uiLanguage = vm.uiLanguage,
                onUiLanguageChange = {
                    if (it != vm.uiLanguage) {
                        vm.updateUiLanguage(it)
                        // Rebuilds the screen so every text is read again in the new language.
                        activity?.recreate()
                    }
                },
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
                tabOrder = vm.tabOrder,
                onMoveTab = { id, to -> vm.moveTab(id, to) },
                notificationEnabled = vm.notificationEnabled,
                onNotificationChange = { on ->
                    if (on && !QuickNotification.allowed(appCtx)) {
                        if (!QuickNotification.permissionGranted(appCtx)) {
                            notificationPermission.launch(QuickNotification.PERMISSION)
                        } else {
                            // Notifications are switched off for the app in the system: open that screen.
                            Toast.makeText(appCtx, R.string.notification_denied, Toast.LENGTH_LONG).show()
                            awaitingNotificationSettings = true
                            QuickNotification.openSystemSettings(appCtx)
                        }
                    } else {
                        vm.updateNotification(on)
                    }
                },
                autoLayout = vm.autoLayout,
                onAutoLayoutChange = { vm.updateAutoLayout(it) },
                layoutPercent = vm.layoutPercent,
                onLayoutPercentChange = { vm.updateLayoutPercent(it) },
                menuContext = vm.menuContext,
                onMenuContextChange = { vm.updateMenuContext(it) },
                menuTranslation = vm.menuTranslation,
                onMenuTranslationChange = { vm.updateMenuTranslation(it) },
                menuWiki = vm.menuWiki,
                onMenuWikiChange = { vm.updateMenuWiki(it) },
                themeMode = vm.themeMode,
                onThemeModeChange = { vm.updateThemeMode(it) },
                paletteId = vm.paletteId,
                onPaletteChange = { vm.updatePalette(it) },
                logEnabled = vm.logEnabled,
                onLogEnabledChange = { vm.updateLogEnabled(it) },
                logDetailed = vm.logDetailed,
                onLogDetailedChange = { vm.updateLogDetailed(it) },
                onOpenLog = { screen = "log" },
                onBack = { screen = "main" },
            )
            "log" -> LogScreen(logEnabled = vm.logEnabled, onBack = { screen = "settings" })
            "history" -> HistoryScreen(
                entries = vm.historyItems,
                nameOf = vm::langName,
                onOpen = {
                    vm.openHistory(it)
                    screen = "main"
                },
                onDelete = { vm.removeHistory(it) },
                thumbOf = vm::historyThumbnail,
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
        CopyNoticeHost()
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
    thumbOf: suspend (HistoryEntry) -> android.graphics.Bitmap?,
    onClearAll: () -> Unit,
    onBack: () -> Unit,
) {
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val engines = HISTORY_ENGINES
    var on by rememberSaveable { mutableStateOf(engines.joinToString(",")) }
    val selected = on.split(",").filter { it.isNotEmpty() }.toSet()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                actions = {
                    if (entries.isNotEmpty()) {
                        TextButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.clear_all)) }
                    }
                },
            )
        }
    ) { pad ->
        if (entries.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.no_history),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(Modifier.padding(pad).fillMaxSize()) {
                item {
                    Text(
                        stringResource(R.string.history_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    )
                }
                item { EngineChips(engines, selected) { on = selected.toggled(it).joinToString(",") } }
                val shown = filterByEngine(entries, engines, selected)
                if (shown.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.nothing_here),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(shown) { e -> HistoryRow(e, nameOf, onOpen, onDelete, thumbOf = thumbOf) }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.clear_history_title)) },
            text = { Text(stringResource(R.string.clear_history_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClearAll()
                }) { Text(stringResource(R.string.clear_all)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** The engines a saved search can come from, in the order of the filter chips (the favourites have no Images). */
private val HISTORY_ENGINES = listOf(MODE_CONTEXT, MODE_GOOGLE, MODE_PROTON, MODE_WIKI, MODE_IMAGES)

/** The name of an engine, as written on its chip and in the history rows: Reverso, Google Translate, Proton Translate, Wikipedia, Images. */
@Composable
private fun engineName(mode: String): String = stringResource(
    when (mode) {
        MODE_GOOGLE -> R.string.engine_google
        MODE_PROTON -> R.string.engine_proton
        MODE_WIKI -> R.string.wikipedia
        MODE_IMAGES -> R.string.tab_images
        else -> R.string.chip_reverso
    },
)

/**
 * The filter chips at the top of the history and favourites lists: one per engine. [selected] holds the ids of the chips
 * that are on. They wrap onto more lines instead of scrolling, and a long press moves a chip between the others; the
 * order is saved ([Prefs.historyChipOrder]) and shared by the history and the favourites.
 */
@Composable
private fun EngineChips(engines: List<String>, selected: Set<String>, onToggle: (String) -> Unit) {
    val prefs = remember { Prefs(LocalContext.current) }
    var saved by remember { mutableStateOf(prefs.historyChipOrder) }
    ReorderableChips(
        order = sanitizeChipOrder(saved, engines),
        selected = selected,
        label = { engineName(it) },
        onToggle = onToggle,
        onReorder = { list ->
            // Only the chips of this list moved; the ones it does not show (Images in the favourites) keep their place.
            val all = sanitizeChipOrder(saved, HISTORY_ENGINES)
            val iter = list.iterator()
            val next = all.map { id -> if (id in engines) iter.next() else id }
            saved = next.joinToString(",")
            prefs.historyChipOrder = saved
        },
    )
}

/** All chips on (or all off) shows everything; otherwise only the entries of the engines whose chip is on. */
private fun filterByEngine(entries: List<HistoryEntry>, engines: List<String>, selected: Set<String>): List<HistoryEntry> =
    if (selected.isEmpty() || engines.all { it in selected }) entries else entries.filter { it.mode in selected }

/** The chips that are on, kept over a rotation as one text ("c,g,p"). */
private fun Set<String>.toggled(id: String): Set<String> = if (id in this) this - id else this + id

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    entries: List<HistoryEntry>,
    nameOf: (String) -> String,
    onOpen: (HistoryEntry) -> Unit,
    onRemove: (HistoryEntry) -> Unit,
    onBack: () -> Unit,
) {
    val engines = HISTORY_ENGINES.filter { it != MODE_IMAGES }
    var on by rememberSaveable { mutableStateOf(engines.joinToString(",")) }
    val selected = on.split(",").filter { it.isNotEmpty() }.toSet()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.favourites)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        }
    ) { pad ->
        if (entries.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.no_favourites),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
        } else {
            LazyColumn(Modifier.padding(pad).fillMaxSize()) {
                item {
                    Text(
                        stringResource(R.string.favourites_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    )
                }
                item { EngineChips(engines, selected) { on = selected.toggled(it).joinToString(",") } }
                val shown = filterByEngine(entries, engines, selected)
                if (shown.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.nothing_here),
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
    thumbOf: (suspend (HistoryEntry) -> android.graphics.Bitmap?)? = null,
) {
    val srcName = nameOf(e.srcCode)
    val trgName = nameOf(e.trgCode)
    val tag = " \u00b7 " + engineName(e.mode)
    val isImage = e.mode == MODE_IMAGES
    // An Images entry is twice as tall as a text entry and starts with a thumbnail of its translated picture.
    var thumb by remember(e) { mutableStateOf<android.graphics.Bitmap?>(null) }
    if (isImage && thumbOf != null) LaunchedEffect(e) { thumb = thumbOf(e) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = if (isImage) 112.dp else 0.dp)
            .clickable { onOpen(e) }
            .padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isImage) {
            Box(
                Modifier
                    .padding(end = 12.dp)
                    .size(96.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = thumb
                if (bmp != null) {
                    androidx.compose.foundation.Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(painterResource(R.drawable.ic_image), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                e.query,
                style = if (isImage) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.lang_pair, srcName, trgName) + tag,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = { onDelete(e) }) {
            if (heart) {
                Icon(
                    painterResource(R.drawable.ic_heart),
                    stringResource(R.string.remove_favourite),
                    tint = MaterialTheme.colorScheme.primary,
                )
            } else {
                Icon(Icons.Default.Close, stringResource(R.string.remove_history))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiLanguage: String,
    onUiLanguageChange: (String) -> Unit,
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
    tabOrder: List<String>,
    onMoveTab: (String, Int) -> Unit,
    notificationEnabled: Boolean,
    onNotificationChange: (Boolean) -> Unit,
    autoLayout: Boolean,
    onAutoLayoutChange: (Boolean) -> Unit,
    layoutPercent: Int,
    onLayoutPercentChange: (Int) -> Unit,
    menuContext: Boolean,
    onMenuContextChange: (Boolean) -> Unit,
    menuTranslation: Boolean,
    onMenuTranslationChange: (Boolean) -> Unit,
    menuWiki: Boolean,
    onMenuWikiChange: (Boolean) -> Unit,
    themeMode: String,
    onThemeModeChange: (String) -> Unit,
    paletteId: String,
    onPaletteChange: (String) -> Unit,
    logEnabled: Boolean,
    onLogEnabledChange: (Boolean) -> Unit,
    logDetailed: Boolean,
    onLogDetailedChange: (Boolean) -> Unit,
    onOpenLog: () -> Unit,
    onBack: () -> Unit,
) {
    val dark = isDarkTheme(themeMode)
    val ctx = LocalContext.current
    val dynamicOk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    // Without Material You support the "dynamic" choice falls back to the first palette.
    val effectiveId = if (paletteId == PALETTE_DYNAMIC && !dynamicOk) PALETTES.first().id else paletteId
    val paletteName = if (effectiveId == PALETTE_DYNAMIC) {
        stringResource(R.string.palette_dynamic_long)
    } else {
        stringResource(PALETTES.firstOrNull { it.id == effectiveId }?.name ?: PALETTES.first().name)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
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
            // ---------- Language (first) ----------
            SectionTitle(stringResource(R.string.language))
            // Same look as the language bar on the search screen: one rounded bar with a centered dropdown.
            AppLanguageBar(uiLanguage, onUiLanguageChange)
            Spacer(Modifier.height(24.dp))

            // ---------- Context (transcription and online pronunciation only apply to the Context tab) ----------
            SectionTitle(stringResource(R.string.context))
            var transcriptionOpen by rememberSaveable { mutableStateOf(false) }
            ExpandRow(
                title = stringResource(R.string.section_transcription),
                summary = if (transcriptions.isEmpty()) stringResource(R.string.none)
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
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOnlineVoiceChange(!onlineVoice) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.online_voice_title), style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (onlineVoice) stringResource(R.string.online_voice_on) else stringResource(R.string.online_voice_off),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(checked = onlineVoice, onCheckedChange = onOnlineVoiceChange)
            }
            Spacer(Modifier.height(24.dp))

            // ---------- Translation ----------
            SectionTitle(stringResource(R.string.section_translation))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onAutoTranslateChange(!autoTranslate) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.auto_translate_title), style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (autoTranslate) stringResource(R.string.auto_translate_on) else stringResource(R.string.auto_translate_off),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(checked = autoTranslate, onCheckedChange = onAutoTranslateChange)
            }
            if (autoTranslate) {
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.delay_ms, autoDelayMs), style = MaterialTheme.typography.bodyLarge)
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
            SectionTitle(stringResource(R.string.history))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onHistoryEnabledChange(!historyEnabled) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.save_history_title), style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (historyEnabled) stringResource(R.string.save_history_on) else stringResource(R.string.save_history_off),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(checked = historyEnabled, onCheckedChange = onHistoryEnabledChange)
            }
            Spacer(Modifier.height(24.dp))

            // ---------- Last open state ----------
            SectionTitle(stringResource(R.string.last_open_state))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onSaveLastStateChange(!saveLastState) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.save_state_title), style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when {
                            saveLastState -> stringResource(R.string.save_state_on)
                            fixedMode == MODE_GOOGLE -> stringResource(R.string.opens_google)
                            fixedMode == MODE_IMAGES -> stringResource(R.string.opens_images)
                            else -> stringResource(R.string.opens_context)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(checked = saveLastState, onCheckedChange = onSaveLastStateChange)
            }
            Spacer(Modifier.height(8.dp))
            // The tabs in their order. The radio buttons (which tab to open on) only show while "Save last open
            // state" is off; the handles on the right reorder the bottom bar and the quick popup.
            TabOrderList(
                order = tabOrder,
                selected = if (saveLastState) null else fixedMode,
                onSelect = onFixedModeChange,
                onMove = onMoveTab,
            )
            Text(
                stringResource(R.string.tab_order_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(24.dp))

            // ---------- Notification ----------
            SectionTitle(stringResource(R.string.notification))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onNotificationChange(!notificationEnabled) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.notification_title), style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (notificationEnabled) stringResource(R.string.notification_on) else stringResource(R.string.notification_off),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(checked = notificationEnabled, onCheckedChange = onNotificationChange)
            }
            Spacer(Modifier.height(24.dp))

            // ---------- Text selection menu ----------
            SectionTitle(stringResource(R.string.selection_menu))
            var menuOpen by rememberSaveable { mutableStateOf(false) }
            ExpandRow(
                title = stringResource(R.string.menu_entries),
                summary = listOfNotNull(
                    stringResource(R.string.menu_context).takeIf { menuContext },
                    stringResource(R.string.menu_translation).takeIf { menuTranslation },
                    stringResource(R.string.menu_wiki).takeIf { menuWiki },
                ).joinToString(", ").ifEmpty { stringResource(R.string.none) },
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
                    Text(stringResource(R.string.menu_context), style = MaterialTheme.typography.bodyLarge)
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onMenuTranslationChange(!menuTranslation) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = menuTranslation, onCheckedChange = onMenuTranslationChange)
                    Text(stringResource(R.string.menu_translation), style = MaterialTheme.typography.bodyLarge)
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onMenuWikiChange(!menuWiki) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = menuWiki, onCheckedChange = onMenuWikiChange)
                    Text(stringResource(R.string.menu_wiki), style = MaterialTheme.typography.bodyLarge)
                }
            }
            Spacer(Modifier.height(24.dp))

            // ---------- Layout size ----------
            SectionTitle(stringResource(R.string.layout_size))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onAutoLayoutChange(!autoLayout) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.layout_auto_title), style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (autoLayout) stringResource(R.string.layout_auto_on) else stringResource(R.string.layout_auto_off),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(checked = autoLayout, onCheckedChange = onAutoLayoutChange)
            }
            if (!autoLayout) {
                Spacer(Modifier.height(12.dp))
                // The size is applied when the finger is lifted, so the slider does not move while it is dragged.
                var dragging by remember { mutableStateOf<Int?>(null) }
                val shown = dragging ?: layoutPercent
                Text(stringResource(R.string.layout_percent, shown), style = MaterialTheme.typography.bodyLarge)
                Slider(
                    value = shown.toFloat(),
                    onValueChange = { dragging = (it / 5f).roundToInt() * 5 },
                    onValueChangeFinished = {
                        dragging?.let { onLayoutPercentChange(it) }
                        dragging = null
                    },
                    valueRange = LAYOUT_MIN.toFloat()..LAYOUT_MAX.toFloat(),
                    // Stops every 5 %.
                    steps = (LAYOUT_MAX - LAYOUT_MIN) / 5 - 1,
                )
            }
            Spacer(Modifier.height(24.dp))

            // ---------- Appearance (last; press to open) ----------
            SectionTitle(stringResource(R.string.appearance))
            var appearanceOpen by rememberSaveable { mutableStateOf(true) }
            val themeName = when (themeMode) {
                THEME_LIGHT -> stringResource(R.string.theme_light)
                THEME_DARK -> stringResource(R.string.theme_dark)
                THEME_BLACK -> stringResource(R.string.theme_black)
                else -> stringResource(R.string.theme_system)
            }
            ExpandRow(
                title = stringResource(R.string.theme_and_palette),
                summary = themeName + ", " + (if (effectiveId == PALETTE_DYNAMIC) stringResource(R.string.palette_dynamic) else paletteName),
                open = appearanceOpen,
                onToggle = { appearanceOpen = !appearanceOpen },
            )
            if (appearanceOpen) {
                Spacer(Modifier.height(8.dp))
                OptionRow(stringResource(R.string.theme_system), themeMode == THEME_SYSTEM) { onThemeModeChange(THEME_SYSTEM) }
                OptionRow(stringResource(R.string.theme_light), themeMode == THEME_LIGHT) { onThemeModeChange(THEME_LIGHT) }
                OptionRow(stringResource(R.string.theme_dark), themeMode == THEME_DARK) { onThemeModeChange(THEME_DARK) }
                OptionRow(stringResource(R.string.theme_black), themeMode == THEME_BLACK) { onThemeModeChange(THEME_BLACK) }

                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.color_palette), style = MaterialTheme.typography.titleSmall)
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

            // ---------- Log (very last) ----------
            Spacer(Modifier.height(24.dp))
            SectionTitle(stringResource(R.string.log_title))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onLogEnabledChange(!logEnabled) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.log_keep), style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (logEnabled) stringResource(R.string.log_keep_on) else stringResource(R.string.log_keep_off),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(checked = logEnabled, onCheckedChange = onLogEnabledChange)
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onLogDetailedChange(!logDetailed) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.log_detailed), style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (logDetailed) stringResource(R.string.log_detailed_on) else stringResource(R.string.log_detailed_off),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(checked = logDetailed, onCheckedChange = onLogDetailedChange)
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onOpenLog, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.log_view))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** A row that opens and closes when pressed: a title, a short summary of the current choice, and an arrow. */
/** App language picker styled like the translate language bar: rounded bar, centered name, dropdown arrow. */
@Composable
private fun AppLanguageBar(uiLanguage: String, onChange: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val label = UI_LANGUAGES.firstOrNull { it.code == uiLanguage }?.label
        ?: stringResource(R.string.language_system)
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable { open = true }
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
        }
    }
    if (open) {
        // Language names are shown in their own language, so this list is not translated.
        val choices = listOf(UiLang("", stringResource(R.string.language_system))) + UI_LANGUAGES
        var filter by rememberSaveable { mutableStateOf("") }
        val f = filter.trim().lowercase()
        val shown = if (f.isEmpty()) choices else choices.filter {
            it.label.lowercase().contains(f) || it.code.lowercase().startsWith(f)
        }
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
            title = { Text(stringResource(R.string.app_language)) },
            text = {
                Column {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.search)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown, key = { it.code }) { l ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onChange(l.code)
                                    open = false
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                l.label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (l.code == uiLanguage) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (l.code.isNotEmpty()) {
                                Text(
                                    l.code,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                }
            },
        )
    }
}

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
            contentDescription = if (open) stringResource(R.string.collapse) else stringResource(R.string.expand),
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

/**
 * The tabs in their saved order, one 48 dp row each: a radio button (only when [selected] is not null: the tab the app
 * opens on) and a handle on the right. Pressing a handle and moving the finger drags the row; [onMove] is called each
 * time it passes a neighbour. Gestures are read on the (non-moving) list on the Initial pass, so the Settings page
 * does not scroll while a row is dragged and the row under the finger can move freely.
 */
@Composable
private fun TabOrderList(
    order: List<String>,
    selected: String?,
    onSelect: (String) -> Unit,
    onMove: (String, Int) -> Unit,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val rowPx = with(density) { 48.dp.toPx() }
    val handlePx = with(density) { 56.dp.toPx() }
    val orderState = rememberUpdatedState(order)
    val moveState = rememberUpdatedState(onMove)
    var dragId by remember { mutableStateOf<String?>(null) }
    var fingerY by remember { mutableFloatStateOf(0f) } // finger position inside the list
    var grab by remember { mutableFloatStateOf(0f) }    // finger offset from the top of the dragged row

    Column(
        Modifier
            .fillMaxWidth()
            .pointerInput(rtl) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val onHandle = if (rtl) down.position.x <= handlePx else down.position.x >= size.width - handlePx
                    if (!onHandle) return@awaitEachGesture
                    val index = (down.position.y / rowPx).toInt()
                    val id = orderState.value.getOrNull(index) ?: return@awaitEachGesture
                    down.consume()
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    fingerY = down.position.y
                    grab = down.position.y - index * rowPx
                    dragId = id
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val c = event.changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            fingerY = c.position.y
                            val ids = orderState.value
                            val target = ((fingerY - grab + rowPx / 2f) / rowPx).toInt().coerceIn(0, ids.lastIndex)
                            val move = moveState.value
                            if (target != ids.indexOf(id)) move(id, target)
                        }
                    } finally {
                        dragId = null
                    }
                }
            },
    ) {
        order.forEach { id ->
            key(id) {
                val dragged = dragId == id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .zIndex(if (dragged) 1f else 0f)
                        .graphicsLayer {
                            // The dragged row stays under the finger while the others move aside.
                            if (dragged) translationY = (fingerY - grab) - orderState.value.indexOf(id) * rowPx
                        }
                        .background(
                            if (dragged) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent,
                            RoundedCornerShape(12.dp),
                        )
                        .then(if (selected != null) Modifier.clickable { onSelect(id) } else Modifier),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selected != null) {
                        RadioButton(selected = selected == id, onClick = { onSelect(id) })
                    } else {
                        Spacer(Modifier.width(16.dp))
                    }
                    Text(
                        stringResource(modeLabelRes(id)),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    // The "grip": press it and drag to move the tab.
                    Icon(
                        Icons.Default.Menu,
                        contentDescription = stringResource(R.string.drag_to_reorder),
                        modifier = Modifier.padding(horizontal = 16.dp).size(24.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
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
                contentDescription = stringResource(R.string.selected),
                tint = if (color.luminance() > 0.5f) Color.Black else Color.White,
            )
        }
    }
}
