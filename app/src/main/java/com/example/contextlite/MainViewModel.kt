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
    private val repo = ReversoRepository(app)
    private val speaker = Speaker(app)

    var src by mutableStateOf(LANGS.first { it.code == "en" })
    var trg by mutableStateOf(LANGS.first { it.code == "fr" })
    var query by mutableStateOf("")
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var result by mutableStateOf<SearchResult?>(null)

    // What the current result was searched with (the dropdowns may change afterwards).
    var resultQuery by mutableStateOf("")
    var resultSrc by mutableStateOf(src)
    var resultTrg by mutableStateOf(trg)

    private var job: Job? = null
    private var counter = 0

    fun swap() {
        val t = src
        src = trg
        trg = t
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

    fun speak(text: String, lang: Lang) = speaker.speak(text, lang)

    override fun onCleared() {
        speaker.shutdown()
        super.onCleared()
    }
}
