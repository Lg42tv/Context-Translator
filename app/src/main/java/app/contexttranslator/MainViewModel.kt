package app.contexttranslator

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
import kotlinx.coroutines.Job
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

    // Appearance is restored from the last session.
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
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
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

    /** Picking the language that the other box already has swaps the two, so they never match. */
    fun updateSrc(l: Lang) {
        val oldSrc = src
        if (l == trg) {
            trg = oldSrc
            prefs.trgCode = oldSrc.code
        }
        src = l
        prefs.srcCode = l.code
    }

    fun updateTrg(l: Lang) {
        val oldTrg = trg
        if (l == src) {
            src = oldTrg
            prefs.srcCode = oldTrg.code
        }
        trg = l
        prefs.trgCode = l.code
    }

    fun swap() {
        val s = src
        val t = trg
        src = t
        trg = s
        prefs.srcCode = t.code
        prefs.trgCode = s.code
    }

    fun updateOnlineVoice(on: Boolean) {
        onlineVoice = on
        prefs.onlineVoice = on
    }

    fun updateHistoryEnabled(on: Boolean) {
        historyEnabled = on
        prefs.historyEnabled = on
    }

    fun updateTranscription(id: String, on: Boolean) {
        transcriptions = if (on) transcriptions + id else transcriptions - id
        prefs.transcriptions = transcriptions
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

    /** True when the result on screen is saved in the favourites. */
    val isFavorite: Boolean
        get() = favoriteItems.any {
            it.query == resultQuery && it.srcCode == resultSrc.code && it.trgCode == resultTrg.code
        }

    private fun isFavoriteKey(q: String, s: Lang, t: Lang): Boolean =
        favoriteItems.any { it.query == q && it.srcCode == s.code && it.trgCode == t.code }

    /** The heart: saves the whole result on screen, or removes it (and its saved result) again. */
    fun toggleFavorite() {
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

    fun removeFavorite(entry: HistoryEntry) {
        favoriteItems = favorites.removeKey(entry.query, entry.srcCode, entry.trgCode)
        viewModelScope.launch(Dispatchers.IO) { favCache.remove(entry) }
    }

    fun clear() {
        query = ""
        result = null
        synonyms = null
        error = null
    }

    fun search() {
        val q = query.trim()
        if (q.isEmpty()) return
        val s = src
        val t = trg
        job?.cancel()
        val id = ++counter
        loading = true
        error = null
        synonyms = null
        mwTranscriptions = emptyList()
        mwError = null
        cambridgeIpas = emptyList()
        cambridgeError = null
        job = viewModelScope.launch {
            // Optional lookups; a failure in any of them never breaks the main result.
            val kids = mutableListOf<Job>()
            if (wantsMerriam(s, q)) kids += launchMerriam(this, id, q)
            if (wantsCambridge(s, q)) kids += launchCambridge(this, id, q)
            kids += launchSynonyms(this, id, s, q)
            try {
                val r = repo.search(s, t, q)
                if (id == counter) {
                    result = r
                    resultQuery = q
                    resultSrc = s
                    resultTrg = t
                    if (!r.isEmpty && historyEnabled) {
                        val items = history.add(q, s.code, t.code)
                        historyItems = items
                        // Entries that fell off the end of the history lose their cached result too.
                        launch(Dispatchers.IO) { cache.prune(items) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (id == counter) {
                    error = e.message ?: "Something went wrong"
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

    private fun isShortEnglish(l: Lang, q: String) = l.code == "en" && q.split(Regex("\\s+")).size <= 3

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
            if (id == counter) mwError = e.message ?: e.javaClass.simpleName
        }
    }

    private fun launchCambridge(scope: CoroutineScope, id: Int, q: String): Job = scope.launch {
        try {
            val list = repo.cambridgeTranscriptions(q)
            if (id == counter) cambridgeIpas = list
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (id == counter) cambridgeError = e.message ?: e.javaClass.simpleName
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
        val fav = isFavoriteKey(q, s, t)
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
        val pair = langPair(srcCode ?: src.code, trgCode ?: trg.code)
        src = pair.first
        trg = pair.second
        prefs.srcCode = pair.first.code
        prefs.trgCode = pair.second.code
        query = text
        search()
    }

    /**
     * A history item opens from the cache when it has one. Sources that are switched on but are
     * missing from the cached result (they were off, or failed, when it was saved) are fetched now.
     */
    fun openHistory(entry: HistoryEntry) = openSaved(entry, fromFavorites = false)

    /** Opens a favourite from its own saved result (it stays there even if the history is cleared). */
    fun openFavorite(entry: HistoryEntry) = openSaved(entry, fromFavorites = true)

    private fun openSaved(entry: HistoryEntry, fromFavorites: Boolean) {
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
        query = q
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

    override fun onCleared() {
        speaker.shutdown()
        super.onCleared()
    }
}
