package app.contexttranslator

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val history = HistoryStore(app)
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
    var englishAccent by mutableStateOf(prefs.englishAccent)
        private set

    // Appearance + section states are restored from the last session.
    var themeMode by mutableStateOf(prefs.themeMode)
        private set
    var paletteId by mutableStateOf(prefs.paletteId)
        private set
    var examplesOpen by mutableStateOf(prefs.examplesOpen)
        private set
    var expressionsOpen by mutableStateOf(prefs.expressionsOpen)
        private set

    var historyItems by mutableStateOf(history.load())
        private set

    var query by mutableStateOf("")
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var result by mutableStateOf<SearchResult?>(null)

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

    fun updateThemeMode(mode: String) {
        themeMode = mode
        prefs.themeMode = mode
    }

    fun updatePalette(id: String) {
        paletteId = id
        prefs.paletteId = id
    }

    fun toggleExamples() {
        examplesOpen = !examplesOpen
        prefs.examplesOpen = examplesOpen
    }

    fun toggleExpressions() {
        expressionsOpen = !expressionsOpen
        prefs.expressionsOpen = expressionsOpen
    }

    fun clear() {
        query = ""
        result = null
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
        job = viewModelScope.launch {
            try {
                val r = repo.search(s, t, q)
                if (id == counter) {
                    result = r
                    resultQuery = q
                    resultSrc = s
                    resultTrg = t
                    if (!r.isEmpty) historyItems = history.add(q, s.code, t.code)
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
        }
    }

    /** Tapping a translation looks it up in the reverse direction, like the site. */
    fun openTranslation(term: String) {
        swap()
        query = term
        search()
    }

    /** Tapping an expression searches it in the same direction. */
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

    fun openHistory(entry: HistoryEntry) = openExternal(entry.query, entry.srcCode, entry.trgCode)

    /** Entries can also be added by the popup, so reload before showing the list. */
    fun refreshHistory() {
        historyItems = history.load()
    }

    fun removeHistory(entry: HistoryEntry) {
        historyItems = history.remove(entry)
    }

    fun clearHistory() {
        history.clear()
        historyItems = emptyList()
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
