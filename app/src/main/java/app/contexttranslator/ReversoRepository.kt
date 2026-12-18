package app.contexttranslator

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/124.0.0.0 Mobile Safari/537.36"

/** Languages the synonyms API supports (the ones the website links to its synonyms pages for). */
private val SYNONYM_LANGS = setOf("ar", "de", "en", "es", "fr", "he", "it", "ja", "nl", "pl", "pt", "ro", "ru")

class BlockedException : IOException("Blocked by the site (HTTP 403/429/503)")

class ReversoRepository(context: Context) {
    private val appContext = context.applicationContext

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun search(src: Lang, trg: Lang, query: String): SearchResult {
        val url = buildUrl(src, trg, query)
        val html = try {
            httpGet(url)
        } catch (e: BlockedException) {
            // Plain HTTP got blocked: retry through a real (hidden) WebView.
            webViewGet(url)
        }
        return withContext(Dispatchers.Default) { ReversoParser.parse(html) }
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
            .build()
        client.newCall(req).execute().use { resp ->
            when {
                resp.code == 404 -> ""
                resp.code == 403 || resp.code == 429 || resp.code == 503 -> throw BlockedException()
                !resp.isSuccessful -> throw IOException("HTTP ${resp.code}")
                else -> resp.body?.string().orEmpty()
            }
        }
    }

    /**
     * Synonyms and antonyms, from the same API the website's script calls
     * (definition-api.reverso.net). Only some languages are supported.
     */
    suspend fun synonyms(src: Lang, text: String): Synonyms = withContext(Dispatchers.IO) {
        if (src.code !in SYNONYM_LANGS || text.isBlank()) return@withContext Synonyms(emptyList(), emptyList())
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

    @SuppressLint("SetJavaScriptEnabled")
    /**
     * The Merriam-Webster transcriptions of an English word (only the pronunciation is used).
     * Plain HTTP first, then a hidden WebView if the site refuses plain requests.
     */
    suspend fun merriamTranscriptions(word: String): List<String> {
        val url = MerriamWebster.urlFor(word)
        val html = try {
            MerriamWebster.fetch(url)
        } catch (e: BlockedException) {
            webViewGet(url, listOf("prons-entries-list-inline", "hword", "dictionary-entry"), MerriamWebster.UA)
        }
        val list = withContext(Dispatchers.Default) { MerriamWebster.parse(html) }
        // Say why there is nothing, so it is visible in the app instead of silently missing.
        if (list.isEmpty()) {
            throw IOException(if (html.isBlank()) "word not found" else "no transcription in page, ${html.length} chars")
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
            webViewGet(url, listOf("pos-header", "dpos-h", "dictionary"), MerriamWebster.UA)
        }
        val list = withContext(Dispatchers.Default) { CambridgeDictionary.parse(html) }
        if (list.isEmpty()) {
            throw IOException(if (html.isBlank()) "word not found" else "no transcription in page, ${html.length} chars")
        }
        return list
    }

    private suspend fun webViewGet(
        url: String,
        markers: List<String> = listOf("examples-content", "no-results"),
        userAgent: String = UA,
    ): String {
        val html = withContext(Dispatchers.Main) {
            withTimeout(30_000) {
                suspendCancellableCoroutine<String> { cont ->
                    val wv = WebView(appContext)
                    wv.settings.javaScriptEnabled = true
                    wv.settings.userAgentString = userAgent
                    wv.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, finishedUrl: String?) {
                            view.evaluateJavascript(
                                "(function(){return document.documentElement.outerHTML;})()"
                            ) { raw ->
                                val text = try {
                                    JSONTokener(raw).nextValue() as? String ?: ""
                                } catch (e: Exception) {
                                    ""
                                }
                                wv.destroy()
                                if (cont.isActive) cont.resume(text)
                            }
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError,
                        ) {
                            if (request.isForMainFrame && cont.isActive) {
                                wv.destroy()
                                cont.resumeWithException(IOException("WebView error: ${error.description}"))
                            }
                        }
                    }
                    cont.invokeOnCancellation { wv.destroy() }
                    wv.loadUrl(url)
                }
            }
        }
        if (markers.none { html.contains(it) }) {
            throw IOException("The site blocked this request (captcha/challenge). Try again later.")
        }
        return html
    }
}
