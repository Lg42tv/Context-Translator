package app.contexttranslator

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

private const val UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/124.0.0.0 Mobile Safari/537.36"

/** Languages the synonyms API supports (the ones the website links to its synonyms pages for). */
private val SYNONYM_LANGS = setOf("ar", "de", "en", "es", "fr", "he", "it", "ja", "nl", "pl", "pt", "ro", "ru")

/** The user agent every Reverso request and WebView uses, so a passed check (cookie) stays valid. */
internal const val REVERSO_UA = UA

/** Text found on a real Reverso result page. */
private val REVERSO_MARKERS = listOf("examples-content", "no-results")

class ReversoRepository(context: Context) {
    private val appContext = context.applicationContext

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun search(src: Lang, trg: Lang, query: String): SearchResult {
        // Context only looks up up to CONTEXT_MAX_WORDS words.
        if (tooLongForContext(query)) throw AppException(R.string.context_max_words, CONTEXT_MAX_WORDS)
        val url = buildUrl(src, trg, query)
        val html = try {
            httpGet(url)
        } catch (e: BlockedException) {
            // Plain HTTP got blocked: retry through a real (hidden) WebView.
            webViewGet("Reverso", url, REVERSO_MARKERS, UA)
        }
        val result = withContext(Dispatchers.Default) { ReversoParser.parse(html) }
        // Nothing parsed and none of the usual page parts: not the same as "no results".
        if (result.isEmpty && html.isNotBlank() && REVERSO_MARKERS.none { html.contains(it) }) {
            SiteCheck.log("Reverso", "unexpected page", html)
            throw AppException(R.string.site_layout, "Reverso")
        }
        return result
    }

    /** Cookies the WebViews collected for [url] (for example a passed Cloudflare check), or null. */
    private fun cookiesFor(url: String): String? = try {
        CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        null // no WebView on this device
    }

    private fun buildUrl(src: Lang, trg: Lang, query: String): String {
        val q = URLEncoder.encode(query.trim(), "UTF-8") // spaces -> '+', same as the site
        return "https://context.reverso.net/translation/${src.slug}-${trg.slug}/$q"
    }

    private suspend fun httpGet(url: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .apply { cookiesFor(url)?.let { header("Cookie", it) } }
            .build()
        client.newCall(req).execute().use { resp -> SiteCheck.read("Reverso", resp, REVERSO_MARKERS) }
    }

    /**
     * Synonyms and antonyms, from the same API the website's script calls
     * (definition-api.reverso.net). Only some languages are supported.
     */
    suspend fun synonyms(src: Lang, text: String): Synonyms = withContext(Dispatchers.IO) {
        if (src.code !in SYNONYM_LANGS || text.isBlank() || tooLongForContext(text)) {
            return@withContext Synonyms(emptyList(), emptyList())
        }
        val url = "https://definition-api.reverso.net/synonyms/api/v3/search/${src.code}/${Uri.encode(text.trim())}" +
            "?merge=true&fuzzy=false&rude=true&examples=false&maxPerPos=8&maxPerCluster=0&maxExpressions=0"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .header("X-Reverso-Origin", "context.web")
            .header("Referer", "https://context.reverso.net/")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            parseSynonyms(resp.body?.string().orEmpty())
        }
    }

    private fun parseSynonyms(body: String): Synonyms {
        val none = Synonyms(emptyList(), emptyList())
        val root = try {
            JSONObject(body)
        } catch (e: Exception) {
            return none
        }
        val entries = root.optJSONArray("entries") ?: return none
        val syn = mutableListOf<WordGroup>()
        val ant = mutableListOf<WordGroup>()
        for (i in 0 until entries.length()) {
            val entry = entries.optJSONObject(i) ?: continue
            val pos = entry.optString("pos").takeIf { it != "null" }.orEmpty()
            val clusters = entry.optJSONArray("clusters") ?: continue
            val synWords = mutableListOf<SynWord>()
            val antWords = mutableListOf<SynWord>()
            for (j in 0 until clusters.length()) {
                val cluster = clusters.optJSONObject(j) ?: continue
                collectWords(cluster.opt("synonyms"), synWords)
                collectWords(cluster.opt("antonyms"), antWords)
            }
            val s = synWords.distinctBy { it.word }.take(8)
            val a = antWords.distinctBy { it.word }.take(8)
            if (s.isNotEmpty()) syn.add(WordGroup(pos, s))
            if (a.isNotEmpty()) ant.add(WordGroup(pos, a))
        }
        return Synonyms(syn, ant)
    }

    /** A cluster lists its words either as an array or as an object of words. */
    private fun collectWords(node: Any?, out: MutableList<SynWord>) {
        fun add(o: JSONObject?) {
            val word = o?.optString("word").orEmpty()
            if (word.isBlank() || word == "null") return
            val register = o?.optString("register")?.takeIf { it.isNotBlank() && it != "null" }
            out.add(SynWord(word, register))
        }
        if (node is JSONArray) {
            for (k in 0 until node.length()) add(node.optJSONObject(k))
        } else if (node is JSONObject) {
            val keys = node.keys()
            while (keys.hasNext()) add(node.optJSONObject(keys.next()))
        }
    }

    /**
     * The Merriam-Webster transcriptions of an English word (only the pronunciation is used).
     * Plain HTTP first, then a hidden WebView if the site refuses plain requests.
     */
    suspend fun merriamTranscriptions(word: String): List<String> {
        val url = MerriamWebster.urlFor(word)
        val html = try {
            MerriamWebster.fetch(url)
        } catch (e: BlockedException) {
            webViewGet("Merriam-Webster", url, MerriamWebster.MARKERS, MerriamWebster.UA)
        }
        val list = withContext(Dispatchers.Default) { MerriamWebster.parse(html) }
        // Say why there is nothing, so it is visible in the app instead of silently missing.
        if (list.isEmpty()) {
            if (html.isNotBlank()) SiteCheck.log("Merriam-Webster", "no transcription found", html)
            throw AppException(if (html.isBlank()) R.string.word_not_found else R.string.no_transcription)
        }
        return list
    }

    /**
     * The Cambridge Dictionary transcriptions (UK and US IPA) of an English word.
     * Plain HTTP first, then a hidden WebView if the site refuses plain requests.
     */
    suspend fun cambridgeTranscriptions(word: String): List<Ipa> {
        val url = CambridgeDictionary.urlFor(word)
        val html = try {
            CambridgeDictionary.fetch(url)
        } catch (e: BlockedException) {
            webViewGet("Cambridge", url, CambridgeDictionary.MARKERS, MerriamWebster.UA)
        }
        val list = withContext(Dispatchers.Default) { CambridgeDictionary.parse(html) }
        if (list.isEmpty()) {
            if (html.isNotBlank()) SiteCheck.log("Cambridge", "no transcription found", html)
            throw AppException(if (html.isBlank()) R.string.word_not_found else R.string.no_transcription)
        }
        return list
    }

    /**
     * Loads the page in a hidden WebView. A challenge page can finish loading, run its check and
     * then reload, so the page is polled until one of the [markers] appears (or time runs out).
     */
    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun webViewGet(
        site: String,
        url: String,
        markers: List<String>,
        userAgent: String,
    ): String = withContext(Dispatchers.Main) {
        var failure: String? = null
        var notFound = false
        var html = ""
        val wv = WebView(appContext)
        try {
            wv.settings.javaScriptEnabled = true
            wv.settings.userAgentString = userAgent
            wv.webViewClient = object : WebViewClient() {
                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError,
                ) {
                    if (request.isForMainFrame) failure = error.description.toString()
                }

                override fun onReceivedHttpError(
                    view: WebView,
                    request: WebResourceRequest,
                    errorResponse: WebResourceResponse,
                ) {
                    if (request.isForMainFrame && errorResponse.statusCode == 404) notFound = true
                }
            }
            wv.loadUrl(url)
            withTimeoutOrNull(20_000) {
                while (failure == null && !notFound) {
                    delay(500)
                    html = wv.currentHtml()
                    if (wv.progress == 100 && markers.any { html.contains(it) }) break
                }
            }
        } finally {
            wv.destroy()
        }
        when {
            notFound -> ""
            markers.any { html.contains(it) } -> html
            else -> {
                val error = failure?.let { AppException(R.string.webview_error, site, it) }
                    ?: if (SiteCheck.isChallenge(html)) ChallengeException(url, R.string.webview_check, site)
                    else AppException(R.string.webview_blocked, site)
                // The log stays in the app's default (English) wording.
                SiteCheck.log(site, "WebView failed: ${failure ?: "no usable page"}", html)
                throw error
            }
        }
    }

    private suspend fun WebView.currentHtml(): String = suspendCancellableCoroutine { cont ->
        evaluateJavascript("(function(){return document.documentElement.outerHTML;})()") { raw ->
            val text = try {
                JSONTokener(raw).nextValue() as? String ?: ""
            } catch (e: Exception) {
                ""
            }
            if (cont.isActive) cont.resume(text)
        }
    }
}
