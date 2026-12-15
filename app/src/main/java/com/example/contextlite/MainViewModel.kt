package com.example.contextlite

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
    private val repo = ReversoRepository(app)
    private val speaker = Speaker(app)

    // Languages are restored from the last session.
    var src by mutableStateOf(LANGS.firstOrNull { it.code == prefs.srcCode } ?: LANGS.first { it.code == "en" })
        private set
    var trg by mutableStateOf(LANGS.firstOrNull { it.code == prefs.trgCode } ?: LANGS.first { it.code == "fr" })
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

    fun updateSrc(l: Lang) {
        src = l
        prefs.srcCode = l.code
    }

    fun updateTrg(l: Lang) {
        trg = l
        prefs.trgCode = l.code
    }

    fun swap() {
        val s = src
        val t = trg
        updateSrc(t)
        updateTrg(s)
    }

    fun updateOnlineVoice(on: Boolean) {
        onlineVoice = on
        prefs.onlineVoice = on
    }

    fun updateEnglishAccent(accent: String) {
        englishAccent = accent
        prefs.englishAccent = accent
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

    /** accent = null uses the accent chosen in Settings (only matters for English). */
    fun speak(text: String, lang: Lang, accent: String? = null) {
        val a = accent ?: englishAccent
        speakJob?.cancel()
        speakJob = viewModelScope.launch { speaker.speak(text, lang, onlineVoice, a) }
    }

    override fun onCleared() {
        speaker.shutdown()
        super.onCleared()
    }
}
