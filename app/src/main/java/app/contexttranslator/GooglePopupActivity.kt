@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.contexttranslator

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Popup for the "Translation" entry of the text selection menu: translates the selected text with Google Translate
 * (the source language is detected unless the Translation tab has one chosen) and shows the more translations of a word.
 */
class GooglePopupActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val selected = limitChars(
            intent?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim().orEmpty(),
        )
        if (selected.isEmpty()) {
            finish()
            return
        }

        val prefs = Prefs(this)
        setContent {
            val vm: GooglePopupViewModel = viewModel()
            LaunchedEffect(selected) { vm.start(selected) }
            LaunchedEffect(vm.redirect) {
                vm.redirect?.let { (query, src, trg) -> openFullApp(query, src, trg) }
            }
            AppTheme(themeMode = prefs.themeMode, paletteId = prefs.paletteId, layoutFactor = prefs.layoutFactor()) {
                GooglePopupContent(
                    vm = vm,
                    onClose = { finish() },
                    onOpenApp = { query, src, trg -> openFullApp(query, src, trg) },
                )
            }
        }
    }

    private fun openFullApp(query: String, src: String, trg: String) {
        val i = Intent(this, MainActivity::class.java)
            .putExtra(EXTRA_QUERY, query)
            .putExtra(EXTRA_SRC, src)
            .putExtra(EXTRA_TRG, trg)
            .putExtra(EXTRA_GOOGLE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(i)
        finish()
    }
}

/** Drives the Translation popup (selected text) and the Translation side of the Quick Settings popup. */
class GooglePopupViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = GoogleRepository(app)
    private val history = HistoryStore(app)
    private val cache = ResultCache(app)
    private val prefs = Prefs(app)
    private val pair = restoreGooglePair(prefs.googleSrcCode, prefs.googleTrgCode)

    /** The source box (GOOGLE_AUTO or a code) and the target; changes here only apply to this popup. */
    var srcCode by mutableStateOf(pair.first)
        private set
    var trgCode by mutableStateOf(pair.second)
        private set

    var text by mutableStateOf("")
        private set

    /** Goes up each time the box cuts text over the cap (the popup shows a notice and vibrates). */
    var limitHits by mutableStateOf(0)
        private set

    /** true when opened from the Quick Settings tile: the text box is editable. */
    var quick by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var result by mutableStateOf<String?>(null)
        private set
    var extra by mutableStateOf<GoogleExtra?>(null)
        private set

    /** The source language the shown result was made with (the detected one when the box said "Detect language"). */
    var resultSrc by mutableStateOf("")
        private set
    private var resultSel = ""

    /** Set when Google wants its consent page or a check: the activity then opens the app, which has the verify button. */
    var redirect by mutableStateOf<Triple<String, String, String>?>(null)
        private set

    private var started = false
    private var searched = false
    private var job: Job? = null
    private var counter = 0
    private var autoJob: Job? = null
    private var pendingHistory: (() -> Unit)? = null
    private var settleJob: Job? = null

    /** The language Google found for the shown result, when the source box said "Detect language". */
    val detected: String?
        get() = resultSrc.takeIf { result != null && resultSel == GOOGLE_AUTO && it != GOOGLE_AUTO && it.isNotEmpty() }

    /** The source to hand to the app: the language really used when it is known. */
    val appSrc: String get() = resultSrc.ifEmpty { srcCode }

    val canSwap: Boolean get() = srcCode != GOOGLE_AUTO || detected != null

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

    fun updateText(v: String) {
        val next = limitChars(v)
        if (next.length < v.length) limitHits++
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
            extra = null
            return
        }
        autoJob = viewModelScope.launch {
            delay(prefs.autoDelayMs.toLong())
            load(auto = true)
        }
    }

    fun submit() {
        if (text.isNotBlank()) load()
    }

    fun updateSrc(l: WikiLang) {
        val old = srcCode
        if (l.code == trgCode) trgCode = if (old == GOOGLE_AUTO) (if (l.code == "en") "de" else "en") else old
        srcCode = l.code
        reloadIfSearched()
    }

    fun updateTrg(l: WikiLang) {
        val old = trgCode
        if (l.code == srcCode) srcCode = old
        trgCode = l.code
        reloadIfSearched()
    }

    /** With "Detect language" the language found for the shown result moves to the target. */
    fun swap() {
        val a = if (srcCode == GOOGLE_AUTO) (detected ?: return) else srcCode
        val b = trgCode
        if (a == b) return
        srcCode = b
        trgCode = a
        reloadIfSearched()
    }

    private fun reloadIfSearched() {
        if (searched) load()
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

    private fun load(auto: Boolean = false) {
        autoJob?.cancel()
        flushHistory()
        val q = text.trim()
        if (q.isEmpty()) return
        searched = true
        val s = srcCode
        val t = trgCode
        job?.cancel()
        val id = ++counter
        loading = true
        error = null
        result = null
        extra = null
        job = viewModelScope.launch {
            try {
                AppLog.add(AppLog.POPUP, 'I', "Translation $s>$t ${if (auto) "auto" else "manual"}, text ${AppLog.quote(q)}")
                val r = repo.translate(s, t, q, getApplication<Application>().uiCode())
                if (id == counter) {
                    val used = if (s == GOOGLE_AUTO) r.extra?.detected?.takeIf { it.isNotEmpty() } ?: s else s
                    resultSel = s
                    resultSrc = used
                    result = r.text
                    extra = r.extra
                    if (r.text.isNotEmpty() && prefs.historyEnabled) {
                        val save: () -> Unit = {
                            history.add(q, used, t, MODE_GOOGLE)
                            // Remember the result for the history, unless the app already has one.
                            val entry = HistoryEntry(q, used, t, 0L, MODE_GOOGLE)
                            if (cache.load(entry) == null) {
                                cache.save(entry, CachedResult(SearchResult(), null, emptyList(), emptyList(), null, r.text, r.extra))
                            }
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
                AppLog.add(AppLog.POPUP, 'E', "Translation error: ${AppLog.describe(e)}")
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

@Composable
private fun GooglePopupContent(
    vm: GooglePopupViewModel,
    onClose: () -> Unit,
    onOpenApp: (String, String, String) -> Unit,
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
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(20.dp)) {
                GooglePanel(vm, onClose, onOpenApp)
            }
        }
    }
}

/** The Translation popup body: header or input, the translation with its more translations, buttons. Also used by the Quick Settings popup. */
@Composable
internal fun GooglePanel(
    vm: GooglePopupViewModel,
    onClose: () -> Unit,
    onOpenApp: (String, String, String) -> Unit,
) {
    val ctx = LocalContext.current
    if (vm.quick) {
        GoogleQuickInput(vm)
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
                val s = googleLang(vm.detected ?: vm.srcCode)
                val t = googleLang(vm.trgCode)
                Text(
                    stringResource(R.string.lang_pair, ctx.langLabel(s.code, s.name), ctx.langLabel(t.code, t.name)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = vm::swap, enabled = vm.canSwap) {
                Icon(painterResource(R.drawable.ic_swap), stringResource(R.string.swap_languages))
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    GooglePopupBody(vm, Modifier.heightIn(max = 280.dp))
    Spacer(Modifier.height(16.dp))
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        Spacer(Modifier.size(8.dp))
        Button(
            onClick = { onOpenApp(vm.text.trim(), vm.appSrc, vm.trgCode) },
            enabled = vm.text.isNotBlank(),
        ) { Text(stringResource(R.string.open_in_app)) }
    }
}

@Composable
private fun GooglePopupBody(vm: GooglePopupViewModel, modifier: Modifier = Modifier) {
    val err = vm.error
    val res = vm.result
    val ctx = LocalContext.current
    val copy = rememberCopier()
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            vm.loading -> Box(
                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            err != null -> Text(stringResource(R.string.error_with_message, err), color = MaterialTheme.colorScheme.error)
            res == null -> Unit
            res.isEmpty() -> Text(stringResource(R.string.no_results), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> {
                vm.detected?.let { code ->
                    val d = googleLang(code)
                    Text(
                        stringResource(R.string.detected_language, ctx.langLabel(d.code, d.name)),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                // Long press copies the translation, like in the app.
                Box(Modifier.combinedClickable(onClick = {}, onLongClick = { copy(res) })) {
                    Text(res, style = MaterialTheme.typography.titleLarge)
                }
                vm.extra?.trgTranslit?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val more = vm.extra?.dictionary.orEmpty()
                if (more.isNotEmpty()) GoogleMoreCard(more)
            }
        }
    }
}

/** Quick mode (from the Quick Settings tile): language bar, a text box and a search button. */
@Composable
private fun GoogleQuickInput(vm: GooglePopupViewModel) {
    GoogleLimitFeedback(vm.limitHits)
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
            WikiLangButton(googleLang(vm.srcCode), GOOGLE_SRC_LANGS, null, { vm.updateSrc(it) }, Modifier.weight(1f))
            IconButton(onClick = vm::swap, enabled = vm.canSwap, modifier = Modifier.size(48.dp)) {
                Icon(painterResource(R.drawable.ic_swap), stringResource(R.string.swap_languages))
            }
            WikiLangButton(googleLang(vm.trgCode), GOOGLE_LANGS, googleLang(vm.srcCode), { vm.updateTrg(it) }, Modifier.weight(1f))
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
        placeholder = { Text(stringResource(R.string.google_hint)) },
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
