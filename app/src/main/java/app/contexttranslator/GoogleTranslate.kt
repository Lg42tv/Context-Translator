package app.contexttranslator

import android.webkit.CookieManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** One translation of a word with the words that translate back to the source language. */
data class GoogleDictWord(val word: String, val back: List<String>)

/** "More translations": the translations of a word for one part of speech, best first. */
data class GoogleDictEntry(val pos: String, val words: List<GoogleDictWord>)

/** What Google's dictionary data adds to a translation: the detected source language and the more translations. */
data class GoogleExtra(val detected: String?, val dictionary: List<GoogleDictEntry>)

/** The translation plus the optional extras (null when that request failed or was not made). */
data class GoogleResult(val text: String, val extra: GoogleExtra?)

/**
 * Google Translate's basic mobile page (translate.google.com/m): the translation is already in the
 * HTML (div.result-container), so no script has to run. The detected language and the "more translations"
 * (dictionary) come from the small JSON endpoint translate.googleapis.com/translate_a/single, asked with named
 * fields (dj=1), so no array positions are guessed.
 */
object GoogleTranslate {
    const val SITE = "Google Translate"
    private const val BASE = "https://translate.google.com"
    private const val API = "https://translate.googleapis.com/translate_a/single"

    /** The dictionary only exists for words and short phrases, so a longer text is not asked for it (unless the language is detected). */
    private const val DICT_MAX_WORDS = 4
    private const val MAX_ENTRIES = 6
    private const val MAX_WORDS_PER_ENTRY = 8
    private const val MAX_BACK = 4

    /** Text found on a real result page. */
    const val MARKER = "result-container"

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun mobileUrl(src: String, trg: String, text: String): String =
        "$BASE/m?sl=${enc(src)}&tl=${enc(trg)}&q=${enc(text)}&hl=en"

    /**
     * The extras request. [hl] is the language of the app, so the parts of speech come back in it.
     * dt=t (the translation itself) and dt=bd (the dictionary) are asked for; dj=1 names every field.
     */
    fun extrasUrl(src: String, trg: String, text: String, hl: String): String =
        "$API?client=gtx&sl=${enc(src)}&tl=${enc(trg)}&hl=${enc(hl)}&dt=t&dt=bd&dj=1&q=${enc(text)}"

    /** true when the extras are worth a request: the language must be found out, or the text is a word or a short phrase. */
    fun wantsExtras(src: String, text: String): Boolean =
        src == GOOGLE_AUTO || text.trim().split(Regex("\\s+")).size <= DICT_MAX_WORDS

    /** Reads the extras answer ({"sentences":[...],"dict":[...],"src":"en"}). Null when it is not that JSON. */
    fun parseExtra(json: String): GoogleExtra? {
        if (!json.trimStart().startsWith("{")) return null
        val o = try {
            JSONObject(json)
        } catch (e: Exception) {
            return null
        }
        val detected = o.optString("src").trim().takeIf { it.isNotEmpty() }
        val dict = o.optJSONArray("dict")
        val entries = ArrayList<GoogleDictEntry>()
        if (dict != null) {
            for (i in 0 until minOf(dict.length(), MAX_ENTRIES)) {
                val d = dict.optJSONObject(i) ?: continue
                val list = d.optJSONArray("entry") ?: continue
                val words = ArrayList<GoogleDictWord>()
                for (j in 0 until minOf(list.length(), MAX_WORDS_PER_ENTRY)) {
                    val e = list.optJSONObject(j) ?: continue
                    val w = e.optString("word").trim()
                    if (w.isEmpty()) continue
                    val back = ArrayList<String>()
                    val rt = e.optJSONArray("reverse_translation")
                    if (rt != null) {
                        for (k in 0 until minOf(rt.length(), MAX_BACK)) {
                            val b = rt.optString(k).trim()
                            if (b.isNotEmpty()) back.add(b)
                        }
                    }
                    words.add(GoogleDictWord(w, back))
                }
                if (words.isNotEmpty()) entries.add(GoogleDictEntry(d.optString("pos").trim(), words))
            }
        }
        if (detected == null && entries.isEmpty()) return null
        return GoogleExtra(detected, entries)
    }

    /** The translation: the text of the result box, line breaks kept. "" when the page has no such box. */
    fun parse(html: String): String {
        val box = Jsoup.parse(html).selectFirst("div.result-container") ?: return ""
        val out = StringBuilder()
        collect(box, out)
        return out.toString().trim()
    }

    private fun collect(node: Node, out: StringBuilder) {
        for (child in node.childNodes()) {
            if (child is TextNode) {
                out.append(child.text())
            } else if (child is Element) {
                if (child.tagName() == "br") out.append('\n') else collect(child, out)
            }
        }
    }
}

class GoogleRepository {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** Cookies the WebViews collected for [url] (for example a passed consent page), or null. */
    private fun cookiesFor(url: String): String? = try {
        CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        null // no WebView on this device
    }

    /**
     * Translates [text] from [src] (a Google code or [GOOGLE_AUTO]) to [trg]. The translation comes from the basic page;
     * the detected language and the more translations are asked at the same time and are optional (a failure there
     * leaves [GoogleResult.extra] empty and never fails the translation). Throws [ChallengeException] when Google
     * answers with its consent page or an "unusual traffic" check: the user passes it in the verify dialog, then
     * searches again. [hl] is the app's language code, for the labels of the more translations.
     */
    suspend fun translate(src: String, trg: String, text: String, hl: String): GoogleResult = coroutineScope {
        val extra = async {
            if (!GoogleTranslate.wantsExtras(src, text)) null
            else try {
                fetchExtra(src, trg, text, hl)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null // optional, like the synonyms
            }
        }
        val page = translatePage(src, trg, text)
        GoogleResult(page, extra.await())
    }

    private suspend fun fetchExtra(src: String, trg: String, text: String, hl: String): GoogleExtra? =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url(GoogleTranslate.extrasUrl(src, trg, text, hl))
                .header("User-Agent", REVERSO_UA)
                .header("Accept", "application/json,text/plain,*/*")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else GoogleTranslate.parseExtra(resp.body?.string().orEmpty())
            }
        }

    private suspend fun translatePage(src: String, trg: String, text: String): String = withContext(Dispatchers.IO) {
        val url = GoogleTranslate.mobileUrl(src, trg, text)
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", REVERSO_UA) // the same agent as the verify dialog's WebView
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .apply { cookiesFor(url)?.let { header("Cookie", it) } }
            .build()
        client.newCall(req).execute().use { resp ->
            val finalUrl = resp.request.url
            val html = resp.body?.string().orEmpty()
            val real = html.contains(GoogleTranslate.MARKER)
            val redirected = finalUrl.host.startsWith("consent.") || finalUrl.encodedPath.startsWith("/sorry")
            if (!real && (redirected || resp.code == 429)) {
                SiteCheck.log(GoogleTranslate.SITE, "HTTP ${resp.code}, ${finalUrl.host}${finalUrl.encodedPath}", html)
                // The consent or check page itself when Google redirected there, else the request's own address.
                val open = if (redirected) finalUrl.toString() else url
                throw ChallengeException(open, R.string.site_verification, GoogleTranslate.SITE, resp.code)
            }
            if (!resp.isSuccessful) {
                SiteCheck.log(GoogleTranslate.SITE, "HTTP ${resp.code}", html)
                throw if (resp.code == 403 || resp.code == 503) {
                    BlockedException(R.string.site_refused, GoogleTranslate.SITE, resp.code)
                } else {
                    IOException("${GoogleTranslate.SITE}: HTTP ${resp.code}")
                }
            }
            if (!real) {
                SiteCheck.log(GoogleTranslate.SITE, "unexpected page", html)
                throw AppException(R.string.site_layout, GoogleTranslate.SITE)
            }
            GoogleTranslate.parse(html)
        }
    }
}
