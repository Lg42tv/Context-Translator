package app.contexttranslator

import kotlinx.coroutines.isActive
import android.net.Uri
import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val history = HistoryStore(app)
    private val cache = ResultCache(app)
    // Favourites keep their own list and their own saved results (not touched by the history).
    private val favorites = HistoryStore(app, "favorites", Int.MAX_VALUE)
    private val favCache = ResultCache(app, "favorites")
    private val repo = ReversoRepository(app)
    private val wikiRepo = WikiRepository(app)
    private val speaker = Speaker(app)
    private val initialPair = langPair(prefs.srcCode, prefs.trgCode)

    // Languages are restored from the last session (and are never the same language twice).
    var src by mutableStateOf(initialPair.first)
        private set
    var trg by mutableStateOf(initialPair.second)
        private set

    var onlineVoice by mutableStateOf(prefs.onlineVoice)
        private set
    /** Transcription sources chosen in Settings; only these are loaded and shown. */
    var transcriptions by mutableStateOf(prefs.transcriptions)
        private set
    var englishAccent by mutableStateOf(prefs.englishAccent)
        private set
    /** When off, searches are not added to the history and their results are not saved with it. */
    var historyEnabled by mutableStateOf(prefs.historyEnabled)
        private set
    /** Settings > Log: whether the in-app log records, and whether it also records searched text and technical details. */
    var logEnabled by mutableStateOf(prefs.logEnabled)
        private set
    var logDetailed by mutableStateOf(prefs.logDetailed)
        private set
    /** When on, the app and the Quick Settings popup reopen on the tab used last. */
    var saveLastState by mutableStateOf(prefs.saveLastState)
        private set
    var fixedMode by mutableStateOf(prefs.fixedMode)
        private set

    /** Translate while typing, after [autoDelayMs] without a change (Settings). */
    var autoTranslate by mutableStateOf(prefs.autoTranslate)
        private set
    var autoDelayMs by mutableStateOf(prefs.autoDelayMs)
        private set

    /** Persistent notification that opens the Quick Settings popup (Settings > Notification). */
    var notificationEnabled by mutableStateOf(prefs.notificationEnabled && QuickNotification.allowed(app))
        private set

    /** Layout size: automatic (the system size) or [layoutPercent]. */
    var autoLayout by mutableStateOf(prefs.autoLayout)
        private set
    var layoutPercent by mutableStateOf(prefs.layoutPercent)
        private set
    val layoutFactor: Float get() = if (autoLayout) 1f else layoutPercent / 100f

    private var autoJob: Job? = null
    private var wikiAutoJob: Job? = null
    private var wikiSearchedKey: String? = null

    /** The history entry of an automatic search that is still waiting to be saved. */
    private var pendingHistory: (() -> Unit)? = null
    private var settleJob: Job? = null

    /** Which entries the text selection menu of other apps shows (Settings). */
    var menuContext by mutableStateOf(prefs.menuContext)
        private set
    var menuTranslation by mutableStateOf(prefs.menuTranslation)
        private set
    var menuWiki by mutableStateOf(prefs.menuWiki)
        private set

    // Appearance is restored from the last session.
    /** Language of the app itself: "" = system, else a code from [UI_LANGUAGES]. */
    var uiLanguage by mutableStateOf(prefs.uiLanguage)
        private set
    var themeMode by mutableStateOf(prefs.themeMode)
        private set
    var paletteId by mutableStateOf(prefs.paletteId)
        private set

    // Result sections: their order, and which ones are expanded, are saved.
    var sectionOrder by mutableStateOf(sanitizeOrder(prefs.sectionOrder.split(",")))
        private set
    private val openStates = mutableStateMapOf<String, Boolean>().apply {
        for (id in DEFAULT_SECTIONS) put(id, prefs.isSectionOpen(id))
    }

    var historyItems by mutableStateOf(history.load())
        private set

    var favoriteItems by mutableStateOf(favorites.load())
        private set

    // ---------------------------------------------------------------- Wikipedia tab

    /** The screen that is showing: MODE_CONTEXT, MODE_WIKI (the Wikipedia chip of the Context tab), MODE_GOOGLE or MODE_IMAGES. */
    var mode by mutableStateOf(prefs.startMode())
        private set

    /** The chip of the Context tab used last (MODE_CONTEXT = Reverso, or MODE_WIKI); the Context item of the bottom bar returns to it. */
    var contextChip by mutableStateOf(if (prefs.startMode() == MODE_WIKI) MODE_WIKI else MODE_CONTEXT)
        private set

    /** Every Wikipedia language (downloaded once and saved); the Context tab's 22 until then. */
    var wikiLangs by mutableStateOf(wikiRepo.cachedLanguages().ifEmpty { fallbackWikiLangs() })
        private set
    private var wikiLangsLoaded = wikiLangs.size > 30
    private var wikiLangsJob: Job? = null

    private val wikiPair = prefs.wikiSrcCode.let { a ->
        val b = prefs.wikiTrgCode
        if (a != b) Pair(a, b) else Pair(a, if (a == "en") "es" else "en")
    }
    var wikiSrcCode by mutableStateOf(wikiPair.first)
        private set
    var wikiTrgCode by mutableStateOf(wikiPair.second)
        private set

    var wikiQuery by mutableStateOf("")
    var wikiLoading by mutableStateOf(false)
        private set
    var wikiError by mutableStateOf<String?>(null)
        private set

    /** Articles found for the typed text; null until a search was made. */
    var wikiCandidates by mutableStateOf<List<WikiCandidate>?>(null)
        private set

    /** First sentences of the chosen article and of its counterpart in the target language. */
    var wikiSrcExtract by mutableStateOf<String?>(null)
        private set
    var wikiTrgExtract by mutableStateOf<String?>(null)
        private set
    private var wikiExtractJob: Job? = null

    private fun clearWikiExtracts() {
        wikiExtractJob?.cancel()
        wikiSrcExtract = null
        wikiTrgExtract = null
    }

    /** Fetches the intro text of both articles; the result is already on screen while it loads. */
    private fun loadWikiExtracts(r: WikiResult, srcCode: String, trgCode: String, id: Int) {
        wikiExtractJob?.cancel()
        wikiExtractJob = viewModelScope.launch {
            val a = async { wikiRepo.extract(wikiLang(srcCode), r.srcTitle) }
            val b = async { r.trgTitle?.let { wikiRepo.extract(wikiLang(trgCode), it) } }
            val srcText = a.await()
            val trgText = b.await()
            if (id == wikiCounter) {
                wikiSrcExtract = srcText
                wikiTrgExtract = trgText
            }
        }
    }

    /** Wikidata items for the same text (shown below the articles, under a divider). */
    var wikiDataCandidates by mutableStateOf<List<WikiCandidate>>(emptyList())
        private set

    /** The chosen article and its target-language counterpart, with the languages it was made with. */
    var wikiResult by mutableStateOf<WikiResult?>(null)
        private set
    var wikiResultSrc by mutableStateOf("")
        private set
    var wikiResultTrg by mutableStateOf("")
        private set

    private var wikiJob: Job? = null
    private var wikiCounter = 0

    val wikiSrc: WikiLang get() = wikiLang(wikiSrcCode)
    val wikiTrg: WikiLang get() = wikiLang(wikiTrgCode)

    fun wikiLang(code: String): WikiLang =
        wikiLangs.firstOrNull { it.code == code }
            ?: WikiLang(code, LANGS.firstOrNull { it.code == code }?.name ?: code, code + "wiki")

    /** Display name of a language code of either tab (used by the history and favourites lists). */
    fun langName(code: String): String =
        getApplication<Application>().langLabel(
            code,
            LANGS.firstOrNull { it.code == code }?.name ?: wikiLangs.firstOrNull { it.code == code }?.name
                ?: GOOGLE_LANGS.firstOrNull { it.code == code }?.name ?: code,
        )

    fun updateMode(m: String) {
        mode = m
        prefs.lastMode = m
        if (m == MODE_CONTEXT || m == MODE_WIKI) contextChip = m
        if (m == MODE_GOOGLE) warmProton()
    }

    /** With the Proton chip on, its page is loaded as soon as the Translation tab is shown (at start or when the tab is opened). */
    private fun warmProton() {
        if (translationSource == SOURCE_PROTON) protonRepo.warm()
    }

    /** The order of the tabs in the bottom bar (and the quick popup); changed by dragging in Settings. */
    var tabOrder by mutableStateOf(sanitizeTabs(prefs.tabOrder.split(",")))
        private set

    /** Moves tab [id] to position [toIndex] and saves the new order. */
    fun moveTab(id: String, toIndex: Int) {
        val list = tabOrder.toMutableList()
        val from = list.indexOf(id)
        if (from < 0) return
        list.removeAt(from)
        list.add(toIndex.coerceIn(0, list.size), id)
        tabOrder = list
        prefs.tabOrder = list.joinToString(",")
    }

    fun updateFixedMode(m: String) {
        fixedMode = m
        prefs.fixedMode = m
    }

    fun updateSaveLastState(on: Boolean) {
        saveLastState = on
        prefs.saveLastState = on
    }

    /** Downloads the full language list the first time the Wikipedia tab is used. */
    fun ensureWikiLanguages() {
        if (wikiLangsLoaded || wikiLangsJob?.isActive == true) return
        wikiLangsJob = viewModelScope.launch {
            try {
                val list = wikiRepo.fetchLanguages()
                if (list.size > 30) {
                    wikiLangs = list
                    wikiLangsLoaded = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // the Context tab's languages stay available
            }
        }
    }

    fun updateWikiSrc(l: WikiLang) {
        val old = wikiSrcCode
        if (l.code == wikiTrgCode) {
            wikiTrgCode = old
            prefs.wikiTrgCode = old
        }
        wikiSrcCode = l.code
        prefs.wikiSrcCode = l.code
        scheduleWikiAuto()
    }

    fun updateWikiTrg(l: WikiLang) {
        val old = wikiTrgCode
        if (l.code == wikiSrcCode) {
            wikiSrcCode = old
            prefs.wikiSrcCode = old
        }
        wikiTrgCode = l.code
        prefs.wikiTrgCode = l.code
        // An article is already chosen: translate it into the new language.
        val shown = wikiResult
        val picked = shown?.let { cur -> (wikiCandidates.orEmpty() + wikiDataCandidates).firstOrNull { it.isResult(cur) } }
        if (autoTranslate && picked != null && wikiResultSrc == wikiSrcCode) wikiPick(picked) else scheduleWikiAuto()
    }

    fun swapWiki() {
        val a = wikiSrcCode
        val b = wikiTrgCode
        wikiSrcCode = b
        wikiTrgCode = a
        prefs.wikiSrcCode = b
        prefs.wikiTrgCode = a
        scheduleWikiAuto()
    }

    /** Typing in the Wikipedia box. */
    fun typeWikiQuery(v: String) {
        val changed = v.trim() != wikiQuery.trim()
        wikiQuery = v
        if (changed) scheduleWikiAuto()
    }

    private fun scheduleWikiAuto() {
        wikiAutoJob?.cancel()
        if (!autoTranslate) return
        val q = wikiQuery.trim()
        if (q.isEmpty()) {
            wikiClear()
            return
        }
        wikiAutoJob = viewModelScope.launch {
            delay(autoDelayMs.toLong())
            if (wikiError != null || wikiSearchedKey != "$wikiSrcCode|$wikiTrgCode|$q") wikiSearch()
        }
    }

    fun wikiClear() {
        wikiAutoJob?.cancel()
        wikiSearchedKey = null
        wikiJob?.cancel()
        wikiCounter++
        wikiLoading = false
        wikiQuery = ""
        wikiError = null
        wikiCandidates = null
        wikiDataCandidates = emptyList()
        wikiResult = null
        clearWikiExtracts()
    }

    /** Step 1: look for articles in the source language whose title is close to the typed text. */
    fun wikiSearch() {
        val q = wikiQuery.trim()
        if (q.isEmpty()) return
        val s = wikiSrc
        wikiAutoJob?.cancel()
        wikiSearchedKey = "${s.code}|${wikiTrgCode}|$q"
        wikiJob?.cancel()
        val id = ++wikiCounter
        AppLog.add(AppLog.WIKI, 'I', "search ${s.code}>${wikiTrgCode}, text ${AppLog.quote(q)}")
        wikiLoading = true
        wikiError = null
        wikiResult = null
        clearWikiExtracts()
        wikiCandidates = null
        wikiDataCandidates = emptyList()
        wikiJob = viewModelScope.launch {
            try {
                val found = wikiRepo.searchAll(s, wikiTrg, q)
                AppLog.add(AppLog.WIKI, 'I', "found ${found.articles.size} articles")
                if (id == wikiCounter) {
                    wikiCandidates = found.articles
                    wikiDataCandidates = found.wikidata
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.add(AppLog.WIKI, 'E', "error: ${AppLog.describe(e)}")
                if (id == wikiCounter) wikiError = getApplication<Application>().errorText(e)
            } finally {
                if (id == wikiCounter) wikiLoading = false
            }
        }
    }

    /** Step 2: the article the user meant. Finds its title in the target language and saves it. */
    fun wikiPick(c: WikiCandidate) {
        val s = wikiSrc
        val t = wikiTrg
        wikiAutoJob?.cancel()
        wikiJob?.cancel()
        clearWikiExtracts()
        val id = ++wikiCounter
        AppLog.add(AppLog.WIKI, 'I', "open article ${s.code}>${t.code}")
        wikiLoading = true
        wikiError = null
        wikiJob = viewModelScope.launch {
            try {
                val r = wikiRepo.resolve(c, t)
                if (id == wikiCounter) {
                    wikiResult = r
                    loadWikiExtracts(r, s.code, t.code, id)
                    wikiResultSrc = s.code
                    wikiResultTrg = t.code
                    if (historyEnabled) {
                        val items = history.add(r.srcTitle, s.code, t.code, MODE_WIKI)
                        historyItems = items
                        launch(Dispatchers.IO) { cache.prune(items) }
                    }
                    saveWikiCache(r, s.code, t.code, toHistory = historyEnabled)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.add(AppLog.WIKI, 'E', "error: ${AppLog.describe(e)}")
                if (id == wikiCounter) wikiError = getApplication<Application>().errorText(e)
            } finally {
                if (id == wikiCounter) wikiLoading = false
            }
        }
    }

    private suspend fun saveWikiCache(r: WikiResult, s: String, t: String, toHistory: Boolean) {
        val data = CachedResult(SearchResult(), null, emptyList(), emptyList(), r)
        val entry = HistoryEntry(r.srcTitle, s, t, 0L, MODE_WIKI)
        val fav = isFavoriteKey(r.srcTitle, s, t, MODE_WIKI)
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            if (toHistory) cache.save(entry, data)
            if (fav) favCache.save(entry, data)
        }
    }

    /** Opens a saved Wikipedia entry (history or favourites) from its saved copy. */
    private fun openWikiSaved(entry: HistoryEntry, fromFavorites: Boolean) {
        val w = (if (fromFavorites) favCache else cache).load(entry)?.wiki
        updateMode(MODE_WIKI)
        wikiSrcCode = entry.srcCode
        wikiTrgCode = entry.trgCode
        prefs.wikiSrcCode = entry.srcCode
        prefs.wikiTrgCode = entry.trgCode
        wikiQuery = entry.query
        wikiAutoJob?.cancel()
        wikiSearchedKey = null
        wikiJob?.cancel()
        wikiCounter++
        wikiLoading = false
        wikiError = null
        wikiCandidates = null
        wikiDataCandidates = emptyList()
        clearWikiExtracts()
        if (w != null) {
            wikiResult = w
            wikiResultSrc = entry.srcCode
            wikiResultTrg = entry.trgCode
            loadWikiExtracts(w, entry.srcCode, entry.trgCode, wikiCounter)
            if (!fromFavorites && historyEnabled) {
                historyItems = history.add(entry.query, entry.srcCode, entry.trgCode, MODE_WIKI)
            }
        } else {
            wikiResult = null
            wikiSearch() // no saved copy: look the title up again
        }
    }

    // ---------------------------------------------------------------- Google tab

    private val googleRepo = GoogleRepository(app)
    private val protonRepo = ProtonRepository(app)

    /** The chip showing in the Translation tab: [SOURCE_GOOGLE] or [SOURCE_PROTON] (Proton Translate, read through a hidden page). */
    var translationSource by mutableStateOf(prefs.translationSource)
        private set

    /** The saved-entry mode of what the Translation tab shows now: Google's and Proton's texts are kept apart in history, favourites and cache. */
    private val googleEntryMode: String get() = if (translationSource == SOURCE_PROTON) MODE_PROTON else MODE_GOOGLE

    fun updateTranslationSource(source: String) {
        if (source == translationSource) return
        translationSource = source
        prefs.translationSource = source
        if (source == SOURCE_PROTON) protonRepo.warm()
        // Proton takes less text than Google: a longer text is cut, with the usual notice.
        limitChars(googleQuery, googleMaxChars).let {
            if (it.length < googleQuery.length) {
                googleQuery = it
                googleLimitHits++
            }
        }
        // The shown translation is the other source's: take it off and make it again with this one.
        googleAutoJob?.cancel()
        googleJob?.cancel()
        googleCounter++
        googleLoading = false
        googleResult = null
        googleExtra = null
        googleError = null
        googleVerifyUrl = null
        if (autoTranslate && googleQuery.isNotBlank()) googleSearch(auto = true, useSaved = true) // the other source's own saved copy, if there is one
    }

    private val googlePair = restoreGooglePair(prefs.googleSrcCode, prefs.googleTrgCode)
    var googleSrcCode by mutableStateOf(googlePair.first)
        private set
    var googleTrgCode by mutableStateOf(googlePair.second)
        private set

    var googleQuery by mutableStateOf("")
    var googleLoading by mutableStateOf(false)
        private set
    var googleError by mutableStateOf<String?>(null)
        private set

    /** Set with [googleError] when the user can pass Google's consent page or check by hand: the page to open. */
    var googleVerifyUrl by mutableStateOf<String?>(null)
        private set

    /** The translation on screen (null until a search was made), and what it was made with. */
    var googleResult by mutableStateOf<String?>(null)
        private set
    var googleResultQuery by mutableStateOf("")
        private set
    var googleResultSrc by mutableStateOf("")
        private set
    var googleResultTrg by mutableStateOf("")
        private set

    /** The source box as it was when the result was made (GOOGLE_AUTO or a code); [googleResultSrc] is the language really used. */
    var googleResultSel by mutableStateOf("")
        private set

    /** The more translations (and detected language) that came with the result, if Google had any. */
    var googleExtra by mutableStateOf<GoogleExtra?>(null)
        private set

    /** The language Google found for the shown result, when the source box said "Detect language". */
    val googleDetected: String?
        get() = googleResultSrc.takeIf { googleResult != null && googleResultSel == GOOGLE_AUTO && it != GOOGLE_AUTO && it.isNotEmpty() }

    /** With "Detect language" the swap button needs a detected language to swap with. */
    val canSwapGoogle: Boolean get() = (googleSrcCode != GOOGLE_AUTO || googleDetected != null) && !customTarget

    /** The typed "Custom" target of the Proton chip (kept when another language is picked) and whether it is the chosen target. */
    var protonCustomText by mutableStateOf(prefs.protonCustomText)
        private set
    var protonCustomOn by mutableStateOf(prefs.protonCustomOn)
        private set

    /** True while the Proton chip is on and its target is the typed Custom language (the Google chip never uses it). */
    val customTarget: Boolean get() = translationSource == SOURCE_PROTON && protonCustomOn && protonCustomText.isNotBlank()

    /** The target as searches, history entries and results carry it: a language code, or [PROTON_CUSTOM_PREFIX] + the typed name. */
    private val googleTrgNow: String
        get() = if (customTarget) PROTON_CUSTOM_PREFIX + protonCustomText.trim() else googleTrgCode

    /** Goes up each time the box cuts text over the cap; the screen shows a notice and vibrates. */
    var googleLimitHits by mutableStateOf(0)
        private set

    private var googleJob: Job? = null
    private var googleAutoJob: Job? = null
    private var googleCounter = 0

    val googleSrc: WikiLang get() = googleLang(googleSrcCode)
    val googleTrg: WikiLang get() = googleLang(googleTrgCode)

    /** What the target box shows: the typed name for the Custom target, else the chosen language. */
    val googleTrgShown: WikiLang
        get() = if (customTarget) WikiLang(PROTON_CUSTOM_CODE, protonCustomText.trim(), "") else googleTrg

    fun updateGoogleSrc(l: WikiLang) {
        val old = googleSrcCode
        if (l.code == googleTrgCode) {
            // The target takes the old source; "Detect language" cannot be a target, so a plain language is used then.
            val next = if (old == GOOGLE_AUTO) (if (l.code == "en") "de" else "en") else old
            googleTrgCode = next
            prefs.googleTrgCode = next
        }
        googleSrcCode = l.code
        prefs.googleSrcCode = l.code
        scheduleGoogleAuto()
    }

    fun updateGoogleTrg(l: WikiLang) {
        if (protonCustomOn) {
            protonCustomOn = false
            prefs.protonCustomOn = false
        }
        val old = googleTrgCode
        if (l.code == googleSrcCode) {
            googleSrcCode = old
            prefs.googleSrcCode = old
        }
        googleTrgCode = l.code
        prefs.googleTrgCode = l.code
        scheduleGoogleAuto()
    }

    /** The user typed a language name in the Custom box of the Proton target list: it becomes the target. */
    fun updateProtonCustom(text: String) {
        val v = text.trim().replace(Regex("\\s+"), " ").take(PROTON_CUSTOM_MAX)
        if (v.isEmpty()) return
        protonCustomText = v
        protonCustomOn = true
        prefs.protonCustomText = v
        prefs.protonCustomOn = true
        AppLog.add(AppLog.TRANSLATION, 'I', "proton custom target set, name ${AppLog.quote(v)}")
        scheduleGoogleAuto()
    }

    fun swapGoogle() {
        if (customTarget) return
        // With "Detect language" the language found for the shown result is the one that moves to the target.
        val a = if (googleSrcCode == GOOGLE_AUTO) (googleDetected ?: return) else googleSrcCode
        val b = googleTrgCode
        if (a == b) return
        googleSrcCode = b
        googleTrgCode = a
        prefs.googleSrcCode = b
        prefs.googleTrgCode = a
        scheduleGoogleAuto()
    }

    /** The most characters the Translation box takes: Google's cap, or Proton's lower one while the Proton chip is on. */
    val googleMaxChars: Int get() = if (translationSource == SOURCE_PROTON) PROTON_MAX_CHARS else GOOGLE_MAX_CHARS

    /** Typing in the Google box (text over [GOOGLE_MAX_CHARS] characters is cut). */
    fun typeGoogleQuery(raw: String) {
        val v = limitChars(raw, googleMaxChars)
        if (v.length < raw.length) googleLimitHits++
        val changed = v.trim() != googleQuery.trim()
        googleQuery = v
        if (!changed) return
        if (translationSource == SOURCE_PROTON && v.isNotBlank()) protonRepo.warm() // load the page while the user is still typing
        // The text moved on, so the previous automatic search was only a step on the way.
        settleJob?.cancel()
        pendingHistory = null
        scheduleGoogleAuto()
    }

    private fun scheduleGoogleAuto() {
        googleAutoJob?.cancel()
        if (!autoTranslate) return
        if (googleQuery.isBlank()) {
            // Everything was deleted: take the old result off the screen too.
            googleJob?.cancel()
            googleCounter++
            googleLoading = false
            googleResult = null
            googleExtra = null
            googleError = null
            googleVerifyUrl = null
            return
        }
        googleAutoJob = viewModelScope.launch {
            delay(autoDelayMs.toLong())
            val shown = googleResult != null && googleError == null && googleResultQuery == googleQuery.trim() &&
                googleResultSel == googleSrcCode && googleResultTrg == googleTrgNow
            if (!shown) googleSearch(auto = true)
        }
    }

    fun googleClear() {
        googleAutoJob?.cancel()
        flushHistory()
        googleJob?.cancel()
        googleCounter++
        googleLoading = false
        googleQuery = ""
        googleResult = null
        googleExtra = null
        googleError = null
        googleVerifyUrl = null
    }

    /** [auto] = started by typing or a language change, not by the user asking for it. */
    fun googleSearch(auto: Boolean = false, useSaved: Boolean = true) {
        googleAutoJob?.cancel()
        flushHistory()
        val q = googleQuery.trim()
        if (q.isEmpty()) return
        // Already in the history (same text, same two languages, saved copy on the device): bring that up, no request.
        // Not with "Detect language": the saved entry is filed under the language that was found.
        val proton = translationSource == SOURCE_PROTON
        if (useSaved && googleSrcCode != GOOGLE_AUTO) {
            savedEntry(q, googleSrcCode, googleTrgNow, googleEntryMode)?.let {
                AppLog.add(AppLog.TRANSLATION, 'I', "translate $googleSrcCode>$googleTrgNow: shown from the saved copy in the history")
                openGoogleSaved(it, fromFavorites = false, keepQuery = true)
                return
            }
        }
        val s = googleSrcCode
        val t = googleTrgNow
        googleJob?.cancel()
        val id = ++googleCounter
        AppLog.add(AppLog.TRANSLATION, 'I', "translate $s>$t ${if (auto) "auto" else "manual"} with ${if (proton) "Proton" else "Google"}, text ${AppLog.quote(q)}")
        googleLoading = true
        googleError = null
        googleVerifyUrl = null
        googleJob = viewModelScope.launch {
            try {
                val r = if (proton) {
                    GoogleResult(protonRepo.translate(s, t, q), null)
                } else {
                    googleRepo.translate(s, t, q, getApplication<Application>().uiCode())
                }
                AppLog.add(AppLog.TRANSLATION, 'I', "result: ${if (r.text.isEmpty()) "empty" else "ok"}")
                if (id == googleCounter) {
                    val text = r.text
                    val extra = r.extra
                    // With "Detect language" the history and the favourites keep the language Google found.
                    val used = if (s == GOOGLE_AUTO) extra?.detected?.takeIf { it.isNotEmpty() } ?: s else s
                    googleResult = text
                    googleExtra = extra
                    googleResultQuery = q
                    googleResultSel = s
                    googleResultSrc = used
                    googleResultTrg = t
                    if (text.isNotEmpty()) {
                        if (historyEnabled && auto) {
                            // Like the Context tab: an automatic search enters the history once its text settled.
                            pendingHistory = { saveGoogle(q, used, t, text, extra, toHistory = true) }
                            settleJob = viewModelScope.launch {
                                delay(HISTORY_SETTLE_MS)
                                flushHistory()
                            }
                        } else {
                            saveGoogle(q, used, t, text, extra, toHistory = historyEnabled)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.add(AppLog.TRANSLATION, 'E', "error: ${AppLog.describe(e)}")
                if (id == googleCounter) {
                    googleError = getApplication<Application>().errorText(e)
                    googleVerifyUrl = (e as? ChallengeException)?.url
                    googleResult = null
                    googleExtra = null
                }
            } finally {
                if (id == googleCounter) googleLoading = false
            }
        }
    }

    /** Adds the search to the history with its saved translation ([toHistory]), and refreshes a favourite's copy. */
    private fun saveGoogle(q: String, s: String, t: String, text: String, extra: GoogleExtra?, toHistory: Boolean) {
        val entry = HistoryEntry(q, s, t, 0L, googleEntryMode)
        val data = CachedResult(SearchResult(), null, emptyList(), emptyList(), null, text, extra)
        val fav = isFavoriteKey(q, s, t, googleEntryMode)
        if (toHistory) {
            val items = history.add(q, s, t, googleEntryMode)
            historyItems = items
            viewModelScope.launch(Dispatchers.IO) {
                cache.prune(items)
                cache.save(entry, data)
                if (fav) favCache.save(entry, data)
            }
        } else if (fav) {
            viewModelScope.launch(Dispatchers.IO) { favCache.save(entry, data) }
        }
    }

    private fun toggleGoogleFavorite() {
        val text = googleResult ?: return
        val q = googleResultQuery
        val s = googleResultSrc
        val t = googleResultTrg
        val entry = HistoryEntry(q, s, t, 0L, googleEntryMode)
        if (isFavorite) {
            favoriteItems = favorites.removeKey(q, s, t, googleEntryMode)
            viewModelScope.launch(Dispatchers.IO) { favCache.remove(entry) }
        } else {
            favoriteItems = favorites.add(q, s, t, googleEntryMode)
            val data = CachedResult(SearchResult(), null, emptyList(), emptyList(), null, text, googleExtra)
            viewModelScope.launch(Dispatchers.IO) { favCache.save(entry, data) }
        }
    }

    /** Opens a saved Google entry (history or favourites) from its saved translation. */
    private fun openGoogleSaved(entry: HistoryEntry, fromFavorites: Boolean, keepQuery: Boolean = false) {
        val saved = (if (fromFavorites) favCache else cache).load(entry)
        val text = saved?.google
        // A saved Proton text opens on the Proton chip, a Google one on the Google chip.
        val source = if (entry.mode == MODE_PROTON) SOURCE_PROTON else SOURCE_GOOGLE
        if (translationSource != source) {
            translationSource = source
            prefs.translationSource = source
        }
        updateMode(MODE_GOOGLE)
        autoJob?.cancel()
        googleAutoJob?.cancel()
        flushHistory()
        googleJob?.cancel()
        googleCounter++
        googleSrcCode = entry.srcCode
        prefs.googleSrcCode = entry.srcCode
        if (entry.trgCode.startsWith(PROTON_CUSTOM_PREFIX)) {
            // A Proton text made with the Custom target: the typed name comes back into the box.
            protonCustomText = entry.trgCode.removePrefix(PROTON_CUSTOM_PREFIX)
            protonCustomOn = true
            prefs.protonCustomText = protonCustomText
            prefs.protonCustomOn = true
        } else {
            protonCustomOn = false
            prefs.protonCustomOn = false
            googleTrgCode = entry.trgCode
            prefs.googleTrgCode = entry.trgCode
        }
        if (!keepQuery) googleQuery = entry.query
        googleLoading = false
        googleError = null
        googleVerifyUrl = null
        if (text != null) {
            googleResult = text
            googleExtra = saved?.googleExtra
            googleResultQuery = entry.query
            googleResultSel = entry.srcCode
            googleResultSrc = entry.srcCode
            googleResultTrg = entry.trgCode
            // Re-opening a history item moves it to the top; opening a favourite does not touch the history.
            if (!fromFavorites && historyEnabled) {
                historyItems = history.add(entry.query, entry.srcCode, entry.trgCode, entry.mode)
            }
        } else {
            googleResult = null
            googleExtra = null
            googleSearch(useSaved = false) // no saved copy: translate it again
        }
    }

    init {
        // A restored backup can bring the setting without the component state.
        MenuEntries.apply(getApplication(), prefs)
        // The notification is posted again whenever the app starts (it is gone after a restart of the phone).
        // If the permission was taken away in the system settings, the switch goes back to off.
        if (prefs.notificationEnabled && !QuickNotification.allowed(getApplication())) prefs.notificationEnabled = false
        QuickNotification.apply(getApplication(), prefs)
    }

    init {
        if (mode == MODE_GOOGLE) warmProton() // the app opens on the Translation tab
    }

    init {
        // Cached results whose history / favourite entry no longer exists are not kept.
        val keep = historyItems
        val keepFav = favoriteItems
        viewModelScope.launch(Dispatchers.IO) {
            cache.prune(keep)
            favCache.prune(keepFav)
        }
    }

    var query by mutableStateOf("")
    /** Goes up each time the Context box refuses a word over the cap; the screen shows a notice and vibrates. */
    var limitHits by mutableStateOf(0)
        private set
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    /** Set with [error] when the user can pass a site's check by hand: the page to open in the verify dialog. */
    var verifyUrl by mutableStateOf<String?>(null)
        private set
    var result by mutableStateOf<SearchResult?>(null)

    /** Synonyms and antonyms arrive separately (another request); null until they are loaded. */
    var synonyms by mutableStateOf<Synonyms?>(null)
        private set

    /** Merriam-Webster transcriptions of the searched English word (loaded separately, may stay empty). */
    var mwTranscriptions by mutableStateOf<List<String>>(emptyList())
        private set

    /** Why the Merriam-Webster lookup failed (shown next to "Merriam-Webster"), or null. */
    var mwError by mutableStateOf<String?>(null)
        private set

    /** Cambridge Dictionary IPA (UK/US) of the searched English word (loaded separately, may stay empty). */
    var cambridgeIpas by mutableStateOf<List<Ipa>>(emptyList())
        private set

    /** Why the Cambridge lookup failed (shown next to "Cambridge"), or null. */
    var cambridgeError by mutableStateOf<String?>(null)
        private set

    // What the current result was searched with (the dropdowns may change afterwards).
    var resultQuery by mutableStateOf("")
    var resultSrc by mutableStateOf(src)
    var resultTrg by mutableStateOf(trg)

    private var job: Job? = null
    private var speakJob: Job? = null
    private var counter = 0

    /** The first box decides: if the current target does not work with [l], the target changes (see [targetAfterSrcChange]). */
    fun updateSrc(l: Lang) {
        val newTrg = targetAfterSrcChange(l, trg, src)
        if (newTrg != trg) {
            trg = newTrg
            prefs.trgCode = newTrg.code
        }
        src = l
        prefs.srcCode = l.code
        scheduleAuto()
    }

    /** The second box only offers languages that work with the first one. */
    fun updateTrg(l: Lang) {
        if (!pairOk(src, l)) return
        trg = l
        prefs.trgCode = l.code
        scheduleAuto()
    }

    /** The swap button only works when Reverso Context also has the opposite direction. */
    val canSwap: Boolean get() = pairOk(trg, src)

    fun swap() {
        if (!canSwap) return
        val s = src
        val t = trg
        src = t
        trg = s
        prefs.srcCode = t.code
        prefs.trgCode = s.code
        scheduleAuto()
    }

    fun updateAutoTranslate(on: Boolean) {
        autoTranslate = on
        prefs.autoTranslate = on
        if (!on) {
            autoJob?.cancel()
            wikiAutoJob?.cancel()
            googleAutoJob?.cancel()
        }
    }

    fun updateNotification(on: Boolean) {
        notificationEnabled = on
        prefs.notificationEnabled = on
        QuickNotification.apply(getApplication(), prefs)
    }

    fun updateAutoLayout(on: Boolean) {
        autoLayout = on
        prefs.autoLayout = on
        // Each switch starts again from 100 %, not from the size used last.
        layoutPercent = LAYOUT_DEFAULT
        prefs.layoutPercent = LAYOUT_DEFAULT
    }

    fun updateLayoutPercent(percent: Int) {
        layoutPercent = percent
        prefs.layoutPercent = percent
    }

    fun updateAutoDelay(ms: Int) {
        autoDelayMs = ms
        prefs.autoDelayMs = ms
    }

    /** Typing in the Context box. */
    fun typeQuery(raw: String) {
        val v = limitWords(raw) // the Context box cannot hold more than CONTEXT_MAX_WORDS words
        if (wordCount(raw) > CONTEXT_MAX_WORDS) limitHits++
        val changed = v.trim() != query.trim()
        query = v
        if (!changed) return
        // The text moved on, so the previous automatic search was only a step on the way.
        settleJob?.cancel()
        pendingHistory = null
        scheduleAuto()
    }

    private fun scheduleAuto() {
        autoJob?.cancel()
        if (!autoTranslate) return
        if (query.isBlank()) {
            // Everything was deleted: take the old result off the screen too.
            job?.cancel()
            counter++
            loading = false
            result = null
            synonyms = null
            error = null
            return
        }
        autoJob = viewModelScope.launch {
            delay(autoDelayMs.toLong())
            val shown = result != null && error == null && resultQuery == query.trim() &&
                resultSrc == src && resultTrg == trg
            if (!shown) search(auto = true)
        }
    }

    private fun flushHistory() {
        settleJob?.cancel()
        val save = pendingHistory
        pendingHistory = null
        save?.invoke()
    }

    private fun addToHistory(q: String, s: Lang, t: Lang) {
        val items = history.add(q, s.code, t.code)
        historyItems = items
        // Entries that fell off the end of the history lose their cached result too.
        viewModelScope.launch(Dispatchers.IO) { cache.prune(items) }
    }

    fun updateOnlineVoice(on: Boolean) {
        onlineVoice = on
        prefs.onlineVoice = on
    }

    fun updateHistoryEnabled(on: Boolean) {
        historyEnabled = on
        prefs.historyEnabled = on
    }

    fun updateLogEnabled(on: Boolean) {
        if (!on) {
            // Turning the log off also empties it (it only lives in memory).
            AppLog.clear()
        }
        logEnabled = on
        prefs.logEnabled = on
        AppLog.enabled = on
        if (on) AppLog.add(AppLog.APP, 'I', "log turned on")
    }

    fun updateLogDetailed(on: Boolean) {
        logDetailed = on
        prefs.logDetailed = on
        AppLog.detailed = on
        AppLog.add(AppLog.APP, 'I', "detailed log turned ${if (on) "on" else "off"}")
    }

    fun updateMenuContext(on: Boolean) {
        menuContext = on
        prefs.menuContext = on
        MenuEntries.apply(getApplication(), prefs)
    }

    fun updateMenuTranslation(on: Boolean) {
        menuTranslation = on
        prefs.menuTranslation = on
        MenuEntries.apply(getApplication(), prefs)
    }

    fun updateMenuWiki(on: Boolean) {
        menuWiki = on
        prefs.menuWiki = on
        MenuEntries.apply(getApplication(), prefs)
    }

    fun updateTranscription(id: String, on: Boolean) {
        transcriptions = if (on) transcriptions + id else transcriptions - id
        prefs.transcriptions = transcriptions
    }

    fun updateUiLanguage(code: String) {
        uiLanguage = code
        prefs.uiLanguage = code
        AppLocale.refresh(getApplication<Application>())
        // Posts the notification again, now with its text in the new language.
        QuickNotification.apply(getApplication<Application>(), prefs)
    }

    fun updateThemeMode(mode: String) {
        themeMode = mode
        prefs.themeMode = mode
    }

    fun updatePalette(id: String) {
        paletteId = id
        prefs.paletteId = id
    }

    fun isSectionOpen(id: String): Boolean = openStates[id] ?: true

    fun toggleSection(id: String) {
        val open = !isSectionOpen(id)
        openStates[id] = open
        prefs.storeSectionOpen(id, open)
    }

    /** Used while dragging: the two sections trade places and the new order is saved. */
    fun swapSections(a: String, b: String) {
        val list = sectionOrder.toMutableList()
        val i = list.indexOf(a)
        val j = list.indexOf(b)
        if (i < 0 || j < 0) return
        list[i] = b
        list[j] = a
        sectionOrder = list
        prefs.sectionOrder = list.joinToString(",")
    }

    /** True when there is a result on screen (in the current tab) that the heart can save. */
    val canFavorite: Boolean
        get() = when (mode) {
            MODE_WIKI -> wikiResult != null && wikiError == null
            MODE_GOOGLE -> !googleResult.isNullOrEmpty() && googleError == null
            MODE_IMAGES -> imageResult != null
            else -> error == null && result?.isEmpty == false
        }

    /** True when the result on screen is saved in the favourites. */
    val isFavorite: Boolean
        get() = when (mode) {
            MODE_WIKI -> {
                val w = wikiResult
                w != null && isFavoriteKey(w.srcTitle, wikiResultSrc, wikiResultTrg, MODE_WIKI)
            }
            MODE_GOOGLE -> isFavoriteKey(googleResultQuery, googleResultSrc, googleResultTrg, googleEntryMode)
            MODE_IMAGES -> isFavoriteKey(imageResultName, imageUsedSrc, imageUsedTrg, MODE_IMAGES)
            else -> isFavoriteKey(resultQuery, resultSrc.code, resultTrg.code, MODE_CONTEXT)
        }

    private fun isFavoriteKey(q: String, s: String, t: String, m: String): Boolean =
        favoriteItems.any { it.query == q && it.srcCode == s && it.trgCode == t && it.mode == m }

    /** The heart: saves the whole result on screen, or removes it (and its saved result) again. */
    fun toggleFavorite() {
        if (mode == MODE_WIKI) {
            toggleWikiFavorite()
            return
        }
        if (mode == MODE_GOOGLE) {
            toggleGoogleFavorite()
            return
        }
        if (mode == MODE_IMAGES) {
            toggleImageFavorite()
            return
        }
        val r = result ?: return
        if (r.isEmpty) return
        val q = resultQuery
        val s = resultSrc
        val t = resultTrg
        val entry = HistoryEntry(q, s.code, t.code, 0L)
        if (isFavorite) {
            favoriteItems = favorites.removeKey(q, s.code, t.code)
            viewModelScope.launch(Dispatchers.IO) { favCache.remove(entry) }
        } else {
            favoriteItems = favorites.add(q, s.code, t.code)
            val data = CachedResult(r, synonyms, mwTranscriptions, cambridgeIpas)
            viewModelScope.launch(Dispatchers.IO) { favCache.save(entry, data) }
        }
    }

    /** The heart on the Images tab: keeps the translated picture and its text (as received) in the favourites. */
    private fun toggleImageFavorite() {
        val r = imageResult ?: return
        val name = imageResultName
        val s = imageUsedSrc
        val t = imageUsedTrg
        val entry = HistoryEntry(name, s, t, 0L, MODE_IMAGES)
        if (isFavorite) {
            favoriteItems = favorites.removeKey(name, s, t, MODE_IMAGES)
            viewModelScope.launch(Dispatchers.IO) { favCache.remove(entry) }
        } else {
            favoriteItems = favorites.add(name, s, t, MODE_IMAGES)
            val data = CachedResult(SearchResult(), null, emptyList(), emptyList(), null, r.text, null, r.bytes, r.mime)
            viewModelScope.launch(Dispatchers.IO) { favCache.save(entry, data) }
        }
    }

    private fun toggleWikiFavorite() {
        val w = wikiResult ?: return
        val s = wikiResultSrc
        val t = wikiResultTrg
        val entry = HistoryEntry(w.srcTitle, s, t, 0L, MODE_WIKI)
        if (isFavorite) {
            favoriteItems = favorites.removeKey(w.srcTitle, s, t, MODE_WIKI)
            viewModelScope.launch(Dispatchers.IO) { favCache.remove(entry) }
        } else {
            favoriteItems = favorites.add(w.srcTitle, s, t, MODE_WIKI)
            val data = CachedResult(SearchResult(), null, emptyList(), emptyList(), w)
            viewModelScope.launch(Dispatchers.IO) { favCache.save(entry, data) }
        }
    }

    fun removeFavorite(entry: HistoryEntry) {
        favoriteItems = favorites.removeKey(entry.query, entry.srcCode, entry.trgCode, entry.mode)
        viewModelScope.launch(Dispatchers.IO) { favCache.remove(entry) }
    }

    /** true when the open tab shows a result, matches or an error that the Back button should clear first. */
    val hasResultToClear: Boolean
        get() = when (mode) {
            MODE_WIKI -> wikiResult != null || wikiCandidates != null || wikiError != null
            MODE_GOOGLE -> googleResult != null || googleError != null
            MODE_IMAGES -> imageUri != null || imageResult != null
            else -> result != null || error != null
        }

    /** Back button: empties the open tab (the same as its clear button) instead of leaving the app. */
    fun clearCurrent() {
        when (mode) {
            MODE_WIKI -> wikiClear()
            MODE_GOOGLE -> googleClear()
            MODE_IMAGES -> clearImage()
            else -> clear()
        }
    }

    fun clear() {
        autoJob?.cancel()
        flushHistory()
        job?.cancel()
        counter++
        loading = false
        query = ""
        result = null
        verifyUrl = null
        synonyms = null
        error = null
    }

    /** [auto] = started by typing or a language change, not by the user asking for it. */
    fun search(auto: Boolean = false) {
        autoJob?.cancel()
        flushHistory()
        val q = query.trim()
        if (q.isEmpty()) return
        val s = src
        val t = trg
        // Already in the history (same text, same languages, saved copy on the device): bring that up, no request.
        savedEntry(q, s.code, t.code, MODE_CONTEXT)?.let {
            AppLog.add(AppLog.CONTEXT, 'I', "search ${s.code}>${t.code}: shown from the saved copy in the history")
            openSaved(it, fromFavorites = false, keepQuery = true)
            return
        }
        job?.cancel()
        val id = ++counter
        AppLog.add(AppLog.CONTEXT, 'I', "search ${s.code}>${t.code} ${if (auto) "auto" else "manual"}, text ${AppLog.quote(q)}")
        loading = true
        error = null
        verifyUrl = null
        synonyms = null
        mwTranscriptions = emptyList()
        mwError = null
        cambridgeIpas = emptyList()
        cambridgeError = null
        job = viewModelScope.launch {
            // Optional lookups; a failure in any of them never breaks the main result.
            // They are only asked for once the page itself gave a real result, so a check page or a half-typed word
            // does not cost three more requests.
            val kids = mutableListOf<Job>()
            try {
                val r = repo.search(s, t, q)
                AppLog.add(AppLog.CONTEXT, 'I', "result: ${if (r.isEmpty) "empty" else "ok"}")
                if (id == counter) {
                    if (!r.isEmpty) {
                        if (wantsMerriam(s, q)) kids += launchMerriam(this, id, q)
                        if (wantsCambridge(s, q)) kids += launchCambridge(this, id, q)
                        kids += launchSynonyms(this, id, s, q)
                    }
                    result = r
                    resultQuery = q
                    resultSrc = s
                    resultTrg = t
                    if (!r.isEmpty && historyEnabled) {
                        if (auto) {
                            pendingHistory = { addToHistory(q, s, t) }
                            settleJob = viewModelScope.launch {
                                delay(HISTORY_SETTLE_MS)
                                flushHistory()
                            }
                        } else {
                            addToHistory(q, s, t)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.add(AppLog.CONTEXT, 'E', "error: ${AppLog.describe(e)}")
                if (id == counter) {
                    error = getApplication<Application>().errorText(e)
                    verifyUrl = (e as? ChallengeException)?.url
                    result = null
                }
            } finally {
                if (id == counter) loading = false
            }
            // Once everything has arrived, remember the whole result for the history.
            kids.joinAll()
            if (id == counter) saveToCache(s, t, q, toHistory = historyEnabled)
        }
    }

    private fun isShortEnglish(l: Lang, q: String) = l.code == "en" && !tooLongForContext(q)

    private fun wantsMerriam(l: Lang, q: String) = TS_MW in transcriptions && isShortEnglish(l, q)

    private fun wantsCambridge(l: Lang, q: String) = TS_CAMBRIDGE in transcriptions && isShortEnglish(l, q)

    private fun launchMerriam(scope: CoroutineScope, id: Int, q: String): Job = scope.launch {
        try {
            val list = repo.merriamTranscriptions(q)
            if (id == counter) mwTranscriptions = list
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Never breaks the result; the reason is shown on the Merriam-Webster card instead.
            AppLog.add(AppLog.CONTEXT, 'W', "Merriam-Webster: ${AppLog.describe(e)}")
            if (id == counter) mwError = getApplication<Application>().errorText(e, e.javaClass.simpleName)
        }
    }

    private fun launchCambridge(scope: CoroutineScope, id: Int, q: String): Job = scope.launch {
        try {
            val list = repo.cambridgeTranscriptions(q)
            if (id == counter) cambridgeIpas = list
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.add(AppLog.CONTEXT, 'W', "Cambridge: ${AppLog.describe(e)}")
            if (id == counter) cambridgeError = getApplication<Application>().errorText(e, e.javaClass.simpleName)
        }
    }

    // Synonyms and antonyms are optional: a failure here must never break the main result.
    private fun launchSynonyms(scope: CoroutineScope, id: Int, s: Lang, q: String): Job = scope.launch {
        try {
            val syn = repo.synonyms(s, q)
            if (id == counter) synonyms = syn
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // ignored on purpose
        }
    }

    /**
     * Stores what is on screen for [q] so that opening it from the history needs no network
     * ([toHistory]), and refreshes the favourite's saved copy when the search is a favourite.
     */
    private suspend fun saveToCache(s: Lang, t: Lang, q: String, toHistory: Boolean) {
        val r = result ?: return
        if (r.isEmpty) return
        val data = CachedResult(r, synonyms, mwTranscriptions, cambridgeIpas)
        val entry = HistoryEntry(q, s.code, t.code, 0L)
        val fav = isFavoriteKey(q, s.code, t.code, MODE_CONTEXT)
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            if (toHistory) cache.save(entry, data)
            if (fav) favCache.save(entry, data)
        }
    }

    /** Tapping a translation looks it up in the reverse direction, like the site. */
    fun openTranslation(term: String) {
        swap()
        query = term
        search()
    }

    /** Tapping an expression or a synonym searches it in the same direction. */
    fun openExpression(phrase: String) {
        query = phrase
        search()
    }

    /** Used by history items and by the text-selection popup: search [text] with a given pair. */
    fun openExternal(text: String, srcCode: String?, trgCode: String?) {
        updateMode(MODE_CONTEXT)
        val pair = langPair(srcCode ?: src.code, trgCode ?: trg.code)
        src = pair.first
        trg = pair.second
        prefs.srcCode = pair.first.code
        prefs.trgCode = pair.second.code
        query = text
        search()
    }

    /** Used by the Wiki popup: opens the Wikipedia tab on [text], from its saved copy when there is one. */
    fun openExternalWiki(text: String, srcCode: String?, trgCode: String?) {
        openWikiSaved(HistoryEntry(text, srcCode ?: wikiSrcCode, trgCode ?: wikiTrgCode, 0L, MODE_WIKI), fromFavorites = false)
    }

    /** Used by the Translation popup: opens the Translation tab on [text], from its saved copy when there is one. */
    fun openExternalGoogle(text: String, srcCode: String?, trgCode: String?) {
        val pair = restoreGooglePair(srcCode ?: googleSrcCode, trgCode ?: googleTrgCode)
        openGoogleSaved(HistoryEntry(limitChars(text), pair.first, pair.second, 0L, googleEntryMode), fromFavorites = false)
    }

    /**
     * A history item opens from the cache when it has one. Sources that are switched on but are
     * missing from the cached result (they were off, or failed, when it was saved) are fetched now.
     */
    fun openHistory(entry: HistoryEntry) = openSaved(entry, fromFavorites = false)

    /** Opens a favourite from its own saved result (it stays there even if the history is cleared). */
    fun openFavorite(entry: HistoryEntry) = openSaved(entry, fromFavorites = true)

    /** The history entry for exactly this text, pair and mode, when its saved copy is on the device. */
    private fun savedEntry(q: String, s: String, t: String, m: String): HistoryEntry? =
        historyItems.firstOrNull { it.mode == m && it.query == q && it.srcCode == s && it.trgCode == t }
            ?.takeIf { cache.has(it) }

    private fun openSaved(entry: HistoryEntry, fromFavorites: Boolean, keepQuery: Boolean = false) {
        if (entry.mode == MODE_WIKI) {
            openWikiSaved(entry, fromFavorites)
            return
        }
        if (entry.mode == MODE_GOOGLE || entry.mode == MODE_PROTON) {
            openGoogleSaved(entry, fromFavorites)
            return
        }
        if (entry.mode == MODE_IMAGES) {
            openImageSaved(entry, fromFavorites)
            return
        }
        updateMode(MODE_CONTEXT)
        autoJob?.cancel()
        flushHistory()
        val cached = (if (fromFavorites) favCache else cache).load(entry)
        if (cached == null) {
            openExternal(entry.query, entry.srcCode, entry.trgCode)
            return
        }
        val pair = langPair(entry.srcCode, entry.trgCode)
        src = pair.first
        trg = pair.second
        prefs.srcCode = pair.first.code
        prefs.trgCode = pair.second.code
        val q = entry.query
        job?.cancel()
        val id = ++counter
        if (!keepQuery) query = q
        error = null
        loading = false
        result = cached.result
        resultQuery = q
        resultSrc = pair.first
        resultTrg = pair.second
        synonyms = cached.synonyms
        mwTranscriptions = cached.mw
        mwError = null
        cambridgeIpas = cached.cambridge
        cambridgeError = null
        // Re-opening a history item moves it to the top; opening a favourite does not touch the history.
        if (!fromFavorites && historyEnabled) historyItems = history.add(q, pair.first.code, pair.second.code)

        val s = pair.first
        val t = pair.second
        val missingMw = wantsMerriam(s, q) && cached.mw.isEmpty()
        val missingCambridge = wantsCambridge(s, q) && cached.cambridge.isEmpty()
        val missingSyn = cached.synonyms == null
        if (!missingMw && !missingCambridge && !missingSyn) return
        job = viewModelScope.launch {
            val kids = mutableListOf<Job>()
            if (missingMw) kids += launchMerriam(this, id, q)
            if (missingCambridge) kids += launchCambridge(this, id, q)
            if (missingSyn) kids += launchSynonyms(this, id, s, q)
            kids.joinAll()
            if (id == counter) saveToCache(s, t, q, toHistory = !fromFavorites)
        }
    }

    /** The small picture shown in front of an Images history row (decoded off the main thread). */
    suspend fun favoriteThumbnail(entry: HistoryEntry): android.graphics.Bitmap? =
        withContext(Dispatchers.IO) { favCache.loadThumbnail(entry, 256) }

    suspend fun historyThumbnail(entry: HistoryEntry): android.graphics.Bitmap? =
        withContext(Dispatchers.IO) { cache.loadThumbnail(entry, 256) }

    /** Entries can also be added by the popup, so reload before showing the list. */
    fun refreshHistory() {
        historyItems = history.load()
    }

    fun removeHistory(entry: HistoryEntry) {
        historyItems = history.remove(entry)
        viewModelScope.launch(Dispatchers.IO) { cache.remove(entry) }
    }

    fun clearHistory() {
        history.clear()
        historyItems = emptyList()
        viewModelScope.launch(Dispatchers.IO) { cache.clear() }
    }

    /** accent = null uses the remembered accent (only matters for English). */
    fun speak(text: String, lang: Lang, accent: String? = null) {
        if (accent != null) {
            // Tapping the US / UK button also decides which accent English examples use.
            englishAccent = accent
            prefs.englishAccent = accent
        }
        val a = accent ?: englishAccent
        speakJob?.cancel()
        speakJob = viewModelScope.launch { speaker.speak(text, lang, onlineVoice, a) }
    }

    // ---------- Images tab ----------

    /** The picked image (kept so the languages can be changed and the image translated again). */
    private val imagePair = restoreGooglePair(prefs.imageSrcCode, prefs.imageTrgCode)
    var imageSrcCode by mutableStateOf(imagePair.first)
        private set
    var imageTrgCode by mutableStateOf(imagePair.second)
        private set
    val imageSrc: WikiLang get() = googleLang(imageSrcCode)
    val imageTrg: WikiLang get() = googleLang(imageTrgCode)

    /** The picture's source language is never detected back into the box, so swapping needs a real source language. */
    val canSwapImage: Boolean get() = imageSrcCode != GOOGLE_AUTO

    fun updateImageSrc(l: WikiLang) {
        val old = imageSrcCode
        if (l.code == imageTrgCode) {
            val next = if (old == GOOGLE_AUTO) (if (l.code == "en") "de" else "en") else old
            imageTrgCode = next
            prefs.imageTrgCode = next
        }
        imageSrcCode = l.code
        prefs.imageSrcCode = l.code
    }

    fun updateImageTrg(l: WikiLang) {
        val old = imageTrgCode
        if (l.code == imageSrcCode) {
            imageSrcCode = old
            prefs.imageSrcCode = old
        }
        imageTrgCode = l.code
        prefs.imageTrgCode = l.code
    }

    fun swapImage() {
        val a = imageSrcCode
        val b = imageTrgCode
        if (a == GOOGLE_AUTO || a == b) return
        imageSrcCode = b
        imageTrgCode = a
        prefs.imageSrcCode = b
        prefs.imageTrgCode = a
    }

    var imageUri by mutableStateOf<Uri?>(null)
        private set
    var imageResult by mutableStateOf<ImageTranslation?>(null)
        private set
    var imageLoading by mutableStateOf(false)
        private set
    var imageFailed by mutableStateOf(false)
        private set

    /** The failure was "Google returned the picture unchanged" (no text found, or its translation step did not run). */
    var imageUnchanged by mutableStateOf(false)
        private set

    /** A view of the screen the hidden Google page is attached to (set by the Images tab while it is shown). */
    var imageHost: android.view.ViewGroup? = null

    /** Set with [imageFailed] when Google asked for a check (consent / unusual traffic) or refused: the text to show. */
    var imageError by mutableStateOf<String?>(null)
        private set

    /** Set with [imageFailed] when Google asked for its consent page: the page to open in the verify dialog. */
    var imageVerifyUrl by mutableStateOf<String?>(null)
        private set
    private var imageJob: Job? = null
    /** The picture's name as the history and favourites file it (set with the result). */
    private var imageResultName by mutableStateOf("")
    private var imageUsedSrc = ""
    private var imageUsedTrg = ""

    /** Sends [uri] to Google (see [GoogleImageTranslator]) with the languages of the Translation tab. */
    fun translateImage(uri: Uri) {
        imageJob?.cancel()
        imageUri = uri
        imageResult = null
        imageFailed = false
        imageUnchanged = false
        imageError = null
        imageVerifyUrl = null
        imageLoading = true
        val s = imageSrcCode
        val t = imageTrgCode
        imageUsedSrc = s
        imageUsedTrg = t
        val app = getApplication<Application>()
        imageJob = viewModelScope.launch {
            try {
                val r = GoogleImageTranslator(app).translate(uri, s, t, app.uiCode(), imageHost)
                imageResult = r
                val name = app.imageDisplayName(uri) ?: app.getString(R.string.tab_images)
                imageResultName = name
                if (historyEnabled) {
                    saveImageHistory(name, s, t, r)
                }
                val found = r.text
                AppLog.add(
                    AppLog.IMAGES, 'I',
                    "result: picture ${r.bytes.size} bytes, text " + if (found.isNullOrEmpty()) "none" else "${found.length} chars",
                )
                // The full dump (page network log, answers, text found) only with the detailed log.
                r.note?.let { if (AppLog.detailed) AppLog.add(AppLog.IMAGES, 'D', "DIAGNOSTIC\n$it") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.add(AppLog.IMAGES, 'E', "failed: ${AppLog.describe(e)}")
                (e as? ImageFailure)?.diagnostic?.takeIf { it.isNotEmpty() }?.let {
                    AppLog.add(
                        AppLog.IMAGES, 'D',
                        if (AppLog.detailed) "DIAGNOSTIC\n$it" else "diagnostic not recorded (turn on the detailed log in Settings > Log to record it)",
                    )
                }
                imageFailed = true
                imageUnchanged = e is ImageFailure && e.message.orEmpty().startsWith("unchanged")
                imageError = if (e is AppException) getApplication<Application>().errorText(e) else null
                imageVerifyUrl = (e as? ChallengeException)?.url
            } finally {
                if (isActive) imageLoading = false // a cancelled job leaves the flag to the job that replaced it
            }
        }
    }

    /** Adds the translated picture (as received) and its text to the history; opening the entry needs no network. */
    private fun saveImageHistory(name: String, s: String, t: String, r: ImageTranslation) {
        val entry = HistoryEntry(name, s, t, 0L, MODE_IMAGES)
        val data = CachedResult(SearchResult(), null, emptyList(), emptyList(), null, r.text, null, r.bytes, r.mime)
        val items = history.add(name, s, t, MODE_IMAGES)
        historyItems = items
        viewModelScope.launch(Dispatchers.IO) {
            cache.prune(items)
            cache.save(entry, data)
        }
    }

    /** Opens a saved Images entry: the saved picture and text come back at once (the original photo is not kept). */
    private fun openImageSaved(entry: HistoryEntry, fromFavorites: Boolean) {
        flushHistory()
        updateMode(MODE_IMAGES)
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { (if (fromFavorites) favCache else cache).load(entry) }
            val bytes = saved?.imageBytes ?: return@launch
            clearImage()
            imageSrcCode = entry.srcCode
            imageTrgCode = entry.trgCode
            prefs.imageSrcCode = entry.srcCode
            prefs.imageTrgCode = entry.trgCode
            imageUsedSrc = entry.srcCode
            imageUsedTrg = entry.trgCode
            imageResultName = entry.query
            imageResult = ImageTranslation(bytes, saved.imageMime ?: "image/jpeg", saved.google)
            if (historyEnabled && !fromFavorites) historyItems = history.add(entry.query, entry.srcCode, entry.trgCode, MODE_IMAGES)
        }
    }

    /** Called when the languages may have changed: the image on screen is translated again. */
    fun retranslateImageIfLanguagesChanged() {
        val u = imageUri ?: return
        if (imageUsedSrc == imageSrcCode && imageUsedTrg == imageTrgCode) return
        translateImage(u)
    }

    fun retryImage() {
        imageUri?.let { translateImage(it) }
    }

    fun clearImage() {
        imageJob?.cancel()
        imageUri = null
        imageResult = null
        imageLoading = false
        imageFailed = false
        imageUnchanged = false
        imageError = null
        imageVerifyUrl = null
    }

    /** Plays Google's voice for [text] in the Google language [code] (never [GOOGLE_AUTO]). */
    fun speakGoogle(text: String, code: String) {
        if (text.isBlank() || code.isEmpty() || code == GOOGLE_AUTO || code.startsWith(PROTON_CUSTOM_PREFIX)) return
        speakJob?.cancel()
        speakJob = viewModelScope.launch { speaker.speakGoogle(text, code, Lang(code, googleLang(code).name)) }
    }

    override fun onCleared() {
        imageHost = null
        flushHistory()
        speaker.shutdown()
        super.onCleared()
    }
}
