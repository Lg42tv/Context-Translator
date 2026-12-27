package app.contexttranslator

import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Extras used to hand a query over to the full app. */
const val EXTRA_QUERY = "app.contexttranslator.extra.QUERY"
const val EXTRA_SRC = "app.contexttranslator.extra.SRC"
const val EXTRA_TRG = "app.contexttranslator.extra.TRG"

/** Set when the Wiki popup hands its query to the Wikipedia tab. */
const val EXTRA_WIKI = "app.contexttranslator.extra.WIKI"

/** Set when the Translation popup hands its query to the Translation tab. */
const val EXTRA_GOOGLE = "app.contexttranslator.extra.GOOGLE"

/** Set by the Quick Settings tile: the popup opens with an empty text box instead of selected text. */
const val EXTRA_QUICK = "app.contexttranslator.extra.QUICK"

/**
 * Small popup that appears when you select text in another app and choose "Context"
 * from the selection menu (Android's PROCESS_TEXT action).
 */
class PopupActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The popup sits on a dark scrim, so keep the system bar icons light.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        val quick = intent?.getBooleanExtra(EXTRA_QUICK, false) == true
        val selected = intent?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            ?.toString()?.trim().orEmpty().take(500)
        if (selected.isEmpty() && !quick) {
            finish()
            return
        }

        val prefs = Prefs(this)
        setContent {
            val vm: PopupViewModel = viewModel()
            val wvm: WikiPopupViewModel = viewModel()
            val gvm: GooglePopupViewModel = viewModel()
            LaunchedEffect(selected, quick) {
                if (quick) {
                    vm.startQuick()
                    wvm.startQuick()
                    gvm.startQuick()
                } else {
                    vm.start(selected)
                }
            }
            LaunchedEffect(vm.redirect) {
                vm.redirect?.let { (query, src, trg) -> openFullApp(query, src, trg) }
            }
            LaunchedEffect(gvm.redirect) {
                gvm.redirect?.let { (query, src, trg) -> openFullGoogleApp(query, src, trg) }
            }
            AppTheme(themeMode = prefs.themeMode, paletteId = prefs.paletteId, layoutFactor = prefs.layoutFactor()) {
                PopupContent(
                    vm = vm,
                    wvm = wvm,
                    gvm = gvm,
                    onClose = { finish() },
                    onOpenApp = { query, src, trg -> openFullApp(query, src, trg) },
                    onOpenWikiApp = { query, src, trg -> openFullWikiApp(query, src, trg) },
                    onOpenGoogleApp = { query, src, trg -> openFullGoogleApp(query, src, trg) },
                )
            }
        }
    }

    private fun openFullApp(query: String, src: Lang, trg: Lang) {
        val i = Intent(this, MainActivity::class.java)
            .putExtra(EXTRA_QUERY, query)
            .putExtra(EXTRA_SRC, src.code)
            .putExtra(EXTRA_TRG, trg.code)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(i)
        finish()
    }

    private fun openFullGoogleApp(query: String, src: String, trg: String) {
        val i = Intent(this, MainActivity::class.java)
            .putExtra(EXTRA_QUERY, query)
            .putExtra(EXTRA_SRC, src)
            .putExtra(EXTRA_TRG, trg)
            .putExtra(EXTRA_GOOGLE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(i)
        finish()
    }

    private fun openFullWikiApp(query: String, src: String, trg: String) {
        val i = Intent(this, MainActivity::class.java)
            .putExtra(EXTRA_QUERY, query)
            .putExtra(EXTRA_SRC, src)
            .putExtra(EXTRA_TRG, trg)
            .putExtra(EXTRA_WIKI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(i)
        finish()
    }
}

class PopupViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ReversoRepository(app)
    private val history = HistoryStore(app)
    private val cache = ResultCache(app)
    private val prefs = Prefs(app)
    private val pair = langPair(prefs.srcCode, prefs.trgCode)

    var text by mutableStateOf("")
        private set
    /** Goes up each time the box refuses a word over the cap (the popup shows a notice and vibrates). */
    var limitHits by mutableStateOf(0)
        private set
    /** true when opened from the Quick Settings tile: the text box is editable and so are the languages. */
    var quick by mutableStateOf(false)
        private set
    /** MODE_CONTEXT, MODE_GOOGLE or MODE_WIKI (the Wikipedia chip of Context): which search the quick popup shows (the saved tab when "Save last open state" is on). */
    var popupMode by mutableStateOf(prefs.startMode().takeIf { it != MODE_IMAGES } ?: MODE_CONTEXT) // the popup has no Images tab
        private set
    /** The Context chip used last in the popup (MODE_CONTEXT = Reverso, or MODE_WIKI); the Context switch returns to it. */
    var contextChip by mutableStateOf(if (popupMode == MODE_WIKI) MODE_WIKI else MODE_CONTEXT)
        private set
    /** The popup's tabs in the order chosen in Settings (without Images). */
    val popupTabs: List<String> = sanitizeTabs(prefs.tabOrder.split(",")).filter { it != MODE_IMAGES }
    var src by mutableStateOf(pair.first)
        private set
    var trg by mutableStateOf(pair.second)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var result by mutableStateOf<SearchResult?>(null)
        private set

    /** Set when the site wants a browser check: the activity then opens the app, which has the verify button. */
    var redirect by mutableStateOf<Triple<String, Lang, Lang>?>(null)
        private set

    private var started = false
    private var searched = false
    private var job: Job? = null
    private var counter = 0
    private var autoJob: Job? = null
    private var pendingHistory: (() -> Unit)? = null
    private var settleJob: Job? = null

    fun start(selected: String) {
        if (started) return
        started = true
        text = selected
        load()
    }

    fun startQuick() {
        if (started) return
        started = true
        quick = true
    }

    /** Switches between Context (Reverso or Wikipedia chip) and Translation in the quick popup; the choice is remembered like the app's tab. */
    fun updateMode(m: String) {
        popupMode = m
        prefs.lastMode = m
        if (m == MODE_CONTEXT || m == MODE_WIKI) contextChip = m
    }

    fun updateText(v: String) {
        val next = limitWords(v).take(500) // the box cannot hold more than CONTEXT_MAX_WORDS words
        if (wordCount(v) > CONTEXT_MAX_WORDS) limitHits++
        val changed = next.trim() != text.trim()
        text = next
        if (!changed) return
        settleJob?.cancel()
        pendingHistory = null
        autoJob?.cancel()
        if (!prefs.autoTranslate) return
        if (next.isBlank()) {
            job?.cancel()
            counter++
            searched = false
            loading = false
            error = null
            result = null
            return
        }
        autoJob = viewModelScope.launch {
            delay(prefs.autoDelayMs.toLong())
            load(auto = true)
        }
    }

    private fun flushHistory() {
        settleJob?.cancel()
        val save = pendingHistory
        pendingHistory = null
        save?.invoke()
    }

    override fun onCleared() {
        flushHistory()
        super.onCleared()
    }

    /** Search the typed text (quick mode). */
    fun submit() {
        if (text.isNotBlank()) load()
    }

    /** Language changes only apply to this popup. The first box decides: the second box only offers what works with it. */
    fun updateSrc(l: Lang) {
        trg = targetAfterSrcChange(l, trg, src)
        src = l
        reloadIfSearched()
    }

    fun updateTrg(l: Lang) {
        if (!pairOk(src, l)) return
        trg = l
        reloadIfSearched()
    }

    /** The swap button only works when Reverso Context also has the opposite direction. */
    val canSwap: Boolean get() = pairOk(trg, src)

    private fun reloadIfSearched() {
        if (searched) load()
    }

    /** Swaps the direction for this popup only (useful when the selected text is in the other language). */
    fun swap() {
        if (!canSwap) return
        val s = src
        src = trg
        trg = s
        reloadIfSearched()
    }

    private fun load(auto: Boolean = false) {
        autoJob?.cancel()
        flushHistory()
        val q = text.trim()
        if (q.isEmpty()) return
        searched = true
        val s = src
        val t = trg
        job?.cancel()
        val id = ++counter
        loading = true
        error = null
        result = null
        job = viewModelScope.launch {
            try {
                AppLog.add(AppLog.POPUP, 'I', "Context search ${s.code}>${t.code} ${if (auto) "auto" else "manual"}, text ${AppLog.quote(q)}")
                val r = repo.search(s, t, q)
                if (id == counter) {
                    result = r
                    if (!r.isEmpty && prefs.historyEnabled) {
                        val save: () -> Unit = {
                            history.add(q, s.code, t.code)
                            // Remember the result for the history, unless the app already has a fuller one.
                            val entry = HistoryEntry(q, s.code, t.code, 0L)
                            if (cache.load(entry) == null) cache.save(entry, CachedResult(r, null, emptyList(), emptyList()))
                        }
                        if (auto) {
                            pendingHistory = save
                            settleJob = viewModelScope.launch {
                                delay(HISTORY_SETTLE_MS)
                                flushHistory()
                            }
                        } else {
                            save()
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.add(AppLog.POPUP, 'E', "Context search error: ${AppLog.describe(e)}")
                if (id == counter) {
                    if (e is ChallengeException) redirect = Triple(q, s, t)
                    else error = getApplication<Application>().errorText(e)
                }
            } finally {
                if (id == counter) loading = false
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PopupContent(
    vm: PopupViewModel,
    wvm: WikiPopupViewModel,
    gvm: GooglePopupViewModel,
    onClose: () -> Unit,
    onOpenApp: (String, Lang, Lang) -> Unit,
    onOpenWikiApp: (String, String, String) -> Unit,
    onOpenGoogleApp: (String, String, String) -> Unit,
) {
    val scrimSource = remember { MutableInteractionSource() }
    val cardSource = remember { MutableInteractionSource() }

    // Tapping the dark area closes the popup; tapping the card itself does not.
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f))
            .imePadding()
            .clickable(interactionSource = scrimSource, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        CopyNoticeHost(bottomPadding = 32.dp)
        Card(
            modifier = Modifier
                .padding(24.dp)
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .clickable(interactionSource = cardSource, indication = null, onClick = {}),
            shape = RoundedCornerShape(28.dp),
            // Same surface as the app's own screens (pure black in the Black theme), with a thin
            // outline so the card still stands out from the scrim.
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(20.dp)) {
                if (vm.quick && (vm.popupMode == MODE_CONTEXT || vm.popupMode == MODE_WIKI)) {
                    ContextSourceChips(vm.popupMode, vm::updateMode)
                    Spacer(Modifier.height(12.dp))
                }
                if (vm.quick && vm.popupMode == MODE_WIKI) {
                    WikiQuickPanel(wvm, onClose, onOpenWikiApp)
                } else if (vm.quick && vm.popupMode == MODE_GOOGLE) {
                    GooglePanel(gvm, onClose, onOpenGoogleApp)
                } else {
                    ContextPanel(vm, onClose, onOpenApp)
                }
                if (vm.quick) {
                    Spacer(Modifier.height(12.dp))
                    ModeSwitch(vm.popupTabs, vm.popupMode) { id -> vm.updateMode(if (id == MODE_CONTEXT) vm.contextChip else id) }
                }
            }
        }
    }
}

/** Context | Translation tabs at the bottom of the quick popup (same order as the app's bottom bar, without Images). Context stays selected while its Wikipedia chip shows. */
@Composable
private fun ModeSwitch(tabs: List<String>, mode: String, onChange: (String) -> Unit) {
    val selected = tabs.indexOfFirst { it == mode || (it == MODE_CONTEXT && mode == MODE_WIKI) }.coerceAtLeast(0)
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    TabRow(
        selectedTabIndex = selected,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.primary,
        divider = {},
        modifier = Modifier.fillMaxWidth(),
    ) {
        tabs.forEachIndexed { i, id ->
            Tab(
                selected = i == selected,
                onClick = { onChange(id) },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                text = { ChipLabel(stringResource(modeLabelRes(id))) },
            )
        }
    }
}

/** A chip label that always stays on one line: the text shrinks a little until it fits (long words like "Translation"). */
@Composable
private fun ChipLabel(text: String) {
    var size by remember(text) { mutableStateOf(14f) }
    Text(
        text,
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        fontSize = size.sp,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        onTextLayout = { if (it.hasVisualOverflow && size > 9f) size -= 0.5f },
    )
}

/** Wikipedia half of the quick popup: language bar, text box, matches or the chosen article, buttons. */
@Composable
private fun WikiQuickPanel(
    wvm: WikiPopupViewModel,
    onClose: () -> Unit,
    onOpenWikiApp: (String, String, String) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        wvm.ensureLanguages()
        try {
            focusRequester.requestFocus()
        } catch (e: Exception) {
            // the box is not on screen yet; the user can tap it
        }
    }
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            WikiLangButton(wvm.lang(wvm.srcCode), wvm.langs, null, { wvm.updateSrc(it) }, Modifier.weight(1f))
            IconButton(onClick = wvm::swap, modifier = Modifier.size(48.dp)) {
                Icon(painterResource(R.drawable.ic_swap), stringResource(R.string.swap_languages))
            }
            WikiLangButton(wvm.lang(wvm.trgCode), wvm.langs, wvm.lang(wvm.srcCode), { wvm.updateTrg(it) }, Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = wvm.text,
        onValueChange = { wvm.updateText(it) },
        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
        shape = RoundedCornerShape(24.dp),
        minLines = 2,
        maxLines = 4,
        placeholder = { Text(stringResource(R.string.wiki_search_hint)) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { wvm.submit() }),
        trailingIcon = {
            FilledIconButton(
                onClick = { wvm.submit() },
                modifier = Modifier.padding(end = 6.dp).size(48.dp),
            ) { Icon(Icons.Default.Search, stringResource(R.string.search)) }
        },
    )
    Spacer(Modifier.height(12.dp))
    WikiPopupBody(wvm, Modifier.heightIn(max = 280.dp))
    Spacer(Modifier.height(16.dp))
    WikiPopupButtons(wvm, onClose, onOpenWikiApp)
}

/** Context half of the popup (selected text or quick mode): header or input, translations, buttons. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContextPanel(
    vm: PopupViewModel,
    onClose: () -> Unit,
    onOpenApp: (String, Lang, Lang) -> Unit,
) {
    val err = vm.error
    val result = vm.result
    if (vm.quick) {
        QuickInput(vm)
    } else {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    vm.text,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    stringResource(
                        R.string.lang_pair,
                        LocalContext.current.langLabel(vm.src.code, vm.src.name),
                        LocalContext.current.langLabel(vm.trg.code, vm.trg.name),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = vm::swap) {
                Icon(painterResource(R.drawable.ic_swap), stringResource(R.string.swap_languages))
            }
        }
    }

    Spacer(Modifier.height(12.dp))

    when {
        vm.loading -> Box(
            Modifier.fillMaxWidth().padding(vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator() }
        err != null -> Text(
            stringResource(R.string.error_with_message, err),
            color = MaterialTheme.colorScheme.error,
        )
        result == null -> Unit
        result.translations.isEmpty() -> Text(
            stringResource(R.string.no_translations),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        else -> {
            val posByIndex = result.posFilters.associateBy { it.index }
            // Same Noun / Verb / Adjective ... filters as in the app (tap to filter, tap again to clear).
            var posFilter by remember(result) { mutableStateOf(-1) }
            val shown = if (posFilter < 0) result.translations
            else result.translations.filter { posFilter in it.posIndexes }
            if (result.posFilters.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    result.posFilters.forEach { f ->
                        ColorChip(
                            label = f.label,
                            colors = listOf(posColor(f.key)),
                            selected = posFilter == f.index,
                            onClick = { posFilter = if (posFilter == f.index) -1 else f.index },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                shown.take(12).forEach { t ->
                    val keys = t.posIndexes.mapNotNull { posByIndex[it]?.key }
                    val label = (t.article?.let { "$it " } ?: "") + t.term
                    // Tapping a translation opens it in the full app, looked up the other way round.
                    ColorChip(
                        label = label,
                        colors = posColors(keys),
                        onClick = { onOpenApp(t.term, vm.trg, vm.src) },
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(16.dp))
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        Spacer(Modifier.size(8.dp))
        Button(
            onClick = { onOpenApp(vm.text.trim(), vm.src, vm.trg) },
            enabled = vm.text.isNotBlank(),
        ) { Text(stringResource(R.string.open_in_app)) }
    }
}

/** Quick mode (from the Quick Settings tile): language bar, a text box and a search button. */
@Composable
private fun QuickInput(vm: PopupViewModel) {
    WordLimitFeedback(vm.limitHits)
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (e: Exception) {
            // the box is not on screen yet; the user can tap it
        }
    }
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            LangDropdown(vm.src, { vm.updateSrc(it) }, Modifier.weight(1f))
            IconButton(onClick = vm::swap, enabled = vm.canSwap, modifier = Modifier.size(48.dp)) {
                Icon(painterResource(R.drawable.ic_swap), stringResource(R.string.swap_languages))
            }
            LangDropdown(vm.trg, { vm.updateTrg(it) }, Modifier.weight(1f), options = targetsFor(vm.src))
        }
    }
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = vm.text,
        onValueChange = { vm.updateText(it) },
        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
        shape = RoundedCornerShape(24.dp),
        minLines = 2,
        maxLines = 4,
        placeholder = { Text(stringResource(R.string.popup_hint)) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { vm.submit() }),
        trailingIcon = {
            FilledIconButton(
                onClick = { vm.submit() },
                modifier = Modifier.padding(end = 6.dp).size(48.dp),
            ) { Icon(Icons.Default.Search, stringResource(R.string.search)) }
        },
    )
}
