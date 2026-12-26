package app.contexttranslator

import android.content.Context
import androidx.compose.ui.res.stringResource
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Popup for the "Wikipedia translate" entry of the text selection menu: lists the Wikipedia articles that
 * match the selected text, and shows the title of the tapped one in the target language.
 */
class WikiPopupActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val selected = intent?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            ?.toString()?.trim().orEmpty().take(500)
        if (selected.isEmpty()) {
            finish()
            return
        }

        val prefs = Prefs(this)
        setContent {
            val vm: WikiPopupViewModel = viewModel()
            LaunchedEffect(selected) { vm.start(selected) }
            AppTheme(themeMode = prefs.themeMode, paletteId = prefs.paletteId, layoutFactor = prefs.layoutFactor()) {
                WikiPopupContent(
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
            .putExtra(EXTRA_WIKI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(i)
        finish()
    }
}

class WikiPopupViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = WikiRepository(app)
    private val history = HistoryStore(app)
    private val cache = ResultCache(app)
    private val prefs = Prefs(app)
    var langs by mutableStateOf(repo.cachedLanguages().ifEmpty { fallbackWikiLangs() })
        private set
    private var langsLoaded = langs.size > 30
    private var langsJob: Job? = null

    private val pair = prefs.wikiSrcCode.let { a ->
        val b = prefs.wikiTrgCode
        if (a != b) Pair(a, b) else Pair(a, if (a == "en") "es" else "en")
    }
    var srcCode by mutableStateOf(pair.first)
        private set
    var trgCode by mutableStateOf(pair.second)
        private set

    var text by mutableStateOf("")
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var candidates by mutableStateOf<List<WikiCandidate>?>(null)
        private set

    /** Wikidata items for the same text (listed below the articles, under a divider). */
    var dataCandidates by mutableStateOf<List<WikiCandidate>>(emptyList())
        private set

    /** First sentences of the chosen article and of its counterpart in the target language. */
    var srcExtract by mutableStateOf<String?>(null)
        private set
    var trgExtract by mutableStateOf<String?>(null)
        private set
    var result by mutableStateOf<WikiResult?>(null)
        private set

    /** true when used from the Quick Settings popup: editable text box and language boxes. */
    var quick by mutableStateOf(false)
        private set

    private var started = false
    private var searched = false
    private var job: Job? = null
    private var counter = 0
    private var autoJob: Job? = null
    private var extractJob: Job? = null

    fun langName(code: String): String =
        getApplication<Application>().langLabel(code, langs.firstOrNull { it.code == code }?.name ?: code)

    fun lang(code: String): WikiLang =
        langs.firstOrNull { it.code == code } ?: WikiLang(code, code, code + "wiki")

    fun startQuick() {
        if (started) return
        started = true
        quick = true
    }

    /** Downloads the full language list the first time it is needed (quick mode). */
    fun ensureLanguages() {
        if (langsLoaded || langsJob?.isActive == true) return
        langsJob = viewModelScope.launch {
            try {
                val list = repo.fetchLanguages()
                if (list.size > 30) {
                    langs = list
                    langsLoaded = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // the short list stays available
            }
        }
    }

    fun updateText(v: String) {
        val next = v.take(500)
        val changed = next.trim() != text.trim()
        text = next
        if (!changed) return
        autoJob?.cancel()
        if (!prefs.autoTranslate) return
        if (next.isBlank()) {
            job?.cancel()
            counter++
            searched = false
            loading = false
            error = null
            candidates = null
            dataCandidates = emptyList()
            result = null
            return
        }
        autoJob = viewModelScope.launch {
            delay(prefs.autoDelayMs.toLong())
            search()
        }
    }

    /** Search the typed text (quick mode). */
    fun submit() {
        if (text.isNotBlank()) search()
    }

    fun updateSrc(l: WikiLang) {
        val old = srcCode
        if (l.code == trgCode) trgCode = old
        srcCode = l.code
        if (searched) search()
    }

    fun updateTrg(l: WikiLang) {
        val old = trgCode
        if (l.code == srcCode) srcCode = old
        trgCode = l.code
        if (searched) search()
    }

    fun start(selected: String) {
        if (started) return
        started = true
        text = selected
        search()
    }

    /** Swaps the direction for this popup only. */
    fun swap() {
        val s = srcCode
        srcCode = trgCode
        trgCode = s
        search()
    }

    /** Back from a chosen article to the list of matches. */
    fun back() {
        extractJob?.cancel()
        srcExtract = null
        trgExtract = null
        result = null
    }

    private fun search() {
        val q = text.trim()
        if (q.isEmpty()) return
        val s = lang(srcCode)
        val t = lang(trgCode)
        autoJob?.cancel()
        searched = true
        job?.cancel()
        val id = ++counter
        loading = true
        error = null
        result = null
        candidates = null
        dataCandidates = emptyList()
        extractJob?.cancel()
        srcExtract = null
        trgExtract = null
        job = viewModelScope.launch {
            try {
                AppLog.add(AppLog.POPUP, 'I', "Wikipedia search ${s.code}>${t.code}, text ${AppLog.quote(q)}")
                val found = repo.searchAll(s, t, q)
                if (id == counter) {
                    candidates = found.articles
                    dataCandidates = found.wikidata
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.add(AppLog.POPUP, 'E', "Wikipedia error: ${AppLog.describe(e)}")
                if (id == counter) error = getApplication<Application>().errorText(e)
            } finally {
                if (id == counter) loading = false
            }
        }
    }

    /** Fetches the intro text of both articles without holding back the result. */
    private fun loadExtracts(r: WikiResult, s: WikiLang, t: WikiLang, id: Int) {
        extractJob?.cancel()
        extractJob = viewModelScope.launch {
            val a = async { repo.extract(s, r.srcTitle) }
            val b = async { r.trgTitle?.let { repo.extract(t, it) } }
            val srcText = a.await()
            val trgText = b.await()
            if (id == counter) {
                srcExtract = srcText
                trgExtract = trgText
            }
        }
    }

    fun pick(c: WikiCandidate) {
        val s = lang(srcCode)
        val t = lang(trgCode)
        job?.cancel()
        extractJob?.cancel()
        srcExtract = null
        trgExtract = null
        val id = ++counter
        loading = true
        error = null
        job = viewModelScope.launch {
            try {
                val r = repo.resolve(c, t)
                if (id == counter) {
                    result = r
                    loadExtracts(r, s, t, id)
                    if (prefs.historyEnabled) {
                        history.add(r.srcTitle, s.code, t.code, MODE_WIKI)
                        val entry = HistoryEntry(r.srcTitle, s.code, t.code, 0L, MODE_WIKI)
                        if (cache.load(entry) == null) {
                            cache.save(entry, CachedResult(SearchResult(), null, emptyList(), emptyList(), r))
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.add(AppLog.POPUP, 'E', "Wikipedia error: ${AppLog.describe(e)}")
                if (id == counter) error = getApplication<Application>().errorText(e)
            } finally {
                if (id == counter) loading = false
            }
        }
    }
}

@Composable
private fun WikiPopupContent(
    vm: WikiPopupViewModel,
    onClose: () -> Unit,
    onOpenApp: (String, String, String) -> Unit,
) {
    val scrimSource = remember { MutableInteractionSource() }
    val cardSource = remember { MutableInteractionSource() }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f))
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
                            stringResource(R.string.lang_pair, vm.langName(vm.srcCode), vm.langName(vm.trgCode)) +
                                " \u00b7 " + stringResource(R.string.wikipedia),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = vm::swap) {
                        Icon(painterResource(R.drawable.ic_swap), stringResource(R.string.swap_languages))
                    }
                }

                Spacer(Modifier.height(12.dp))

                WikiPopupBody(vm, Modifier.weight(1f, fill = false))

                Spacer(Modifier.height(16.dp))
                WikiPopupButtons(vm, onClose, onOpenApp)
            }
        }
    }
}

@Composable
private fun WikiPopupResult(vm: WikiPopupViewModel, r: WikiResult) {
    val shown = r.trgTitle ?: r.trgLabel
    val srcExtract = vm.srcExtract
    // The source article's page is only linked once its intro text was found (a Wikidata-only item has no page).
    val srcUrl = if (srcExtract != null) wikiPageUrl(vm.srcCode, r.srcTitle) else null

    // Article in the target language, with the open-in-browser icon at its top right.
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(
                vm.langName(vm.trgCode),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            if (shown != null) {
                Text(shown, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (r.trgTitle == null) {
                    Text(
                        stringResource(R.string.wikidata_label_only, vm.langName(vm.trgCode)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text(
                    if (r.qid == null) stringResource(R.string.not_linked) else stringResource(R.string.nothing_found_in, vm.langName(vm.trgCode)),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        OpenPageButton(r.trgUrl)
    }
    val trgExtract = vm.trgExtract
    if (trgExtract != null) {
        Spacer(Modifier.height(6.dp))
        Text(trgExtract, style = MaterialTheme.typography.bodyMedium)
    } else if (shown != null) {
        r.trgDescription?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    Spacer(Modifier.height(12.dp))
    HorizontalDivider()
    Spacer(Modifier.height(12.dp))

    // The article that was searched.
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(
                vm.langName(vm.srcCode),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(r.srcTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        OpenPageButton(srcUrl)
    }
    if (srcExtract != null) {
        Spacer(Modifier.height(6.dp))
        Text(srcExtract, style = MaterialTheme.typography.bodyMedium)
    } else {
        r.srcDescription?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Article address on a language's Wikipedia. */
internal fun wikiPageUrl(code: String, title: String): String =
    "https://$code.wikipedia.org/wiki/" + java.net.URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "%20")

/** The "open in a browser" icon at the top right of an article; nothing when there is no address. */
@Composable
internal fun OpenPageButton(url: String?) {
    if (url == null) return
    val ctx = LocalContext.current
    IconButton(
        onClick = {
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (e: Exception) {
                // no browser installed
            }
        },
        modifier = Modifier.size(40.dp),
    ) { Icon(painterResource(R.drawable.ic_open_in_new), stringResource(R.string.open_article)) }
}

/** The matches (or the chosen article) of the Wiki popup; also used inside the Quick Settings popup. */
@Composable
internal fun WikiPopupBody(vm: WikiPopupViewModel, modifier: Modifier = Modifier) {
    val err = vm.error
    val result = vm.result
    val candidates = vm.candidates
    val data = vm.dataCandidates
    Column(modifier.verticalScroll(rememberScrollState())) {
        when {
            vm.loading -> Box(
                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            err != null -> Text(stringResource(R.string.error_with_message, err), color = MaterialTheme.colorScheme.error)
            result != null -> WikiPopupResult(vm, result)
            candidates == null -> Unit
            candidates.isEmpty() && data.isEmpty() -> Text(
                stringResource(R.string.no_articles),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> {
                candidates.take(6).forEach { c -> WikiPopupRow(vm, c) }
                if (data.isNotEmpty()) {
                    // Wikidata items sit below the Wikipedia matches, separated by a divider.
                    if (candidates.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text(
                        stringResource(R.string.from_wikidata),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    data.take(4).forEach { c -> WikiPopupRow(vm, c) }
                }
            }
        }
    }
}

@Composable
private fun WikiPopupRow(vm: WikiPopupViewModel, c: WikiCandidate) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable { vm.pick(c) }
            .padding(vertical = 8.dp),
    ) {
        Text(c.trgTitle ?: c.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (c.trgTitle != null && c.trgTitle != c.title) {
            Text(
                c.title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        c.description?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun WikiPopupButtons(
    vm: WikiPopupViewModel,
    onClose: () -> Unit,
    onOpenApp: (String, String, String) -> Unit,
) {
    val result = vm.result
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (result != null) {
            TextButton(onClick = vm::back) { Text(stringResource(R.string.back)) }
        }
        TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        Spacer(Modifier.size(8.dp))
        Button(
            onClick = { onOpenApp(result?.srcTitle ?: vm.text.trim(), vm.srcCode, vm.trgCode) },
            enabled = vm.text.isNotBlank(),
        ) { Text(stringResource(R.string.open_in_app)) }
    }
}
