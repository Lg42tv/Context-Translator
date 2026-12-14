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

    var src by mutableStateOf(LANGS.first { it.code == "en" })
    var trg by mutableStateOf(LANGS.first { it.code == "fr" })
    var query by mutableStateOf("")
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var result by mutableStateOf<SearchResult?>(null)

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
        job?.cancel()
        val id = ++counter
        loading = true
        error = null
        job = viewModelScope.launch {
            try {
                val r = repo.search(src, trg, q)
                if (id == counter) result = r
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
}
