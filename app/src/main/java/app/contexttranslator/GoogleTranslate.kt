package app.contexttranslator

import android.content.Context
import android.webkit.CookieManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.FormBody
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
data class GoogleExtra(
    val detected: String?,
    val dictionary: List<GoogleDictEntry>,
    /** Google's transcription (romanization) of the source text, for languages not written in Latin letters; else null. */
    val srcTranslit: String? = null,
    /** The same for the translation. */
    val trgTranslit: String? = null,
)


/** The translation plus the optional extras (null when that request failed or was not made). */
data class GoogleResult(val text: String, val extra: GoogleExtra?)

/** What an answer from translate.google.com/m is (see [GoogleTranslate.pageState]). */
enum class GooglePage { REAL, CONSENT, SORRY, RATE_LIMITED, REFUSED, OTHER }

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

    private const val MAX_ENTRIES = 6
    private const val MAX_WORDS_PER_ENTRY = 8
    private const val MAX_BACK = 4

    /**
     * Above this many characters the text no longer travels in a page address (a long address can be refused): the
     * translation then comes from the JSON endpoint, which is asked by POST.
     */
    const val LONG_TEXT = 800

    /** Text found on a real result page. */
    const val MARKER = "result-container"

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun mobileUrl(src: String, trg: String, text: String): String =
        "$BASE/m?sl=${enc(src)}&tl=${enc(trg)}&q=${enc(text)}&hl=en"

    /**
     * The extras request. [hl] is the language of the app, so the parts of speech come back in it.
     * dt=t (the translation itself), dt=bd (the dictionary) and dt=rm (the transcriptions) are asked for; dj=1 names
     * every field. The dictionary only comes back for words and short phrases, the transcriptions only for
     * languages that are not written in Latin letters.
     */
    fun extrasUrl(src: String, trg: String, text: String, hl: String): String =
        apiUrl(src, trg, hl) + "&q=${enc(text)}"

    /** The same request without the text (it is sent as a form field in a POST for long texts). */
    fun apiUrl(src: String, trg: String, hl: String): String =
        "$API?client=gtx&sl=${enc(src)}&tl=${enc(trg)}&hl=${enc(hl)}&dt=t&dt=bd&dt=rm&dj=1"

    /** The translation read from the JSON answer itself (sentences[].trans), for the direct model. "" when there is none. */
    fun parseApiText(json: String): String {
        if (!json.trimStart().startsWith("{")) return ""
        val o = try {
            JSONObject(json)
        } catch (e: Exception) {
            return ""
        }
        val sentences = o.optJSONArray("sentences") ?: return ""
        val out = StringBuilder()
        for (i in 0 until sentences.length()) {
            val s = sentences.optJSONObject(i) ?: continue
            if (s.has("trans")) out.append(s.optString("trans"))
        }
        return out.toString().trim()
    }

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
        // The transcriptions sit in their own sentences[] element: src_translit (source) and translit (translation).
        val srcT = StringBuilder()
        val trgT = StringBuilder()
        val sentences = o.optJSONArray("sentences")
        if (sentences != null) {
            for (i in 0 until sentences.length()) {
                val s = sentences.optJSONObject(i) ?: continue
                val a = s.optString("src_translit").trim()
                val b = s.optString("translit").trim()
                if (a.isNotEmpty()) {
                    if (srcT.isNotEmpty()) srcT.append(' ')
                    srcT.append(a)
                }
                if (b.isNotEmpty()) {
                    if (trgT.isNotEmpty()) trgT.append(' ')
                    trgT.append(b)
                }
            }
        }
        val srcTranslit = srcT.toString().takeIf { it.isNotEmpty() }
        val trgTranslit = trgT.toString().takeIf { it.isNotEmpty() }
        if (detected == null && entries.isEmpty() && srcTranslit == null && trgTranslit == null) return null
        return GoogleExtra(detected, entries, srcTranslit, trgTranslit)
    }

    /**
     * What an answer is, judged by the address it ended on, the status code and the HTML. A page with the result box is
     * real whatever else it says. The first matching rule wins.
     */
    fun pageState(host: String, path: String, code: Int, html: String): GooglePage = when {
        html.contains(MARKER) -> GooglePage.REAL
        host.startsWith("consent.") -> GooglePage.CONSENT
        path.startsWith("/sorry") -> GooglePage.SORRY
        code == 429 -> GooglePage.RATE_LIMITED
        code == 403 || code == 503 -> GooglePage.REFUSED
        else -> GooglePage.OTHER
    }

    /** The names (never the values) of the cookies in a Cookie request header, for the log; "none" when there are none. */
    fun cookieNames(header: String?): String {
        val names = header.orEmpty().split(';')
            .mapNotNull { part -> part.trim().takeIf { it.contains('=') }?.substringBefore('=')?.trim() }
            .filter { it.isNotEmpty() }
        return if (names.isEmpty()) "none" else names.joinToString(",")
    }

    /** The names (never the values) of the cookies a response sets, from its Set-Cookie headers, for the log. */
    fun responseCookieNames(headers: List<String>): String {
        val names = headers.map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }
        return if (names.isEmpty()) "none" else names.joinToString(",")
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

class GoogleRepository(context: Context) {
    private val appContext = context.applicationContext

    private val client = OkHttpClient.Builder()
        .cookieJar(WebCookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private companion object {
        /** When the last request to Google was made (any search, any screen), for the idle time in the log. */
        @Volatile var lastRequestMs = 0L
    }

    /** Seconds since the previous request to Google (-1: none since the app started); marks this one as the latest. */
    private fun markRequest(): Long {
        val now = System.currentTimeMillis()
        val before = lastRequestMs
        lastRequestMs = now
        return if (before == 0L) -1L else (now - before) / 1000
    }

    /** Cookies the WebViews collected for [url] (for example a passed consent page), or null. */
    private fun cookiesFor(url: String): String? = try {
        CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        null // no WebView on this device
    }

    /**
     * Translates [text] from [src] (a Google code or [GOOGLE_AUTO]) to [trg]. The translation comes from the basic page;
     * the detected language and the more translations are asked at the same time and are optional (a failure there
     * leaves [GoogleResult.extra] empty and never fails the translation). When Google refuses the plain request (429 or
     * its "unusual traffic" page) the page is asked once more through a hidden WebView; only if that is refused too, or
     * Google shows its consent page, [ChallengeException] is thrown: the user passes it in the verify dialog, then
     * searches again. [hl] is the app's language code, for the labels of the more translations.
     */
    suspend fun translate(
        src: String,
        trg: String,
        text: String,
        hl: String,
    ): GoogleResult = coroutineScope {
        val idle = markRequest()
        if (text.length > GoogleTranslate.LONG_TEXT) return@coroutineScope translateApi(src, trg, text, hl)
        val extra = async {
            try {
                fetchExtra(src, trg, text, hl)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null // optional, like the synonyms
            }
        }
        val page = translatePage(src, trg, text, idle)
        GoogleResult(page, extra.await())
    }

    /** The JSON endpoint's status code and body. */
    private suspend fun apiBody(src: String, trg: String, text: String, hl: String): Pair<Int, String> =
        withContext(Dispatchers.IO) {
            val b = Request.Builder()
            if (text.length > GoogleTranslate.LONG_TEXT) {
                b.url(GoogleTranslate.apiUrl(src, trg, hl)).post(FormBody.Builder().add("q", text).build())
            } else {
                b.url(GoogleTranslate.extrasUrl(src, trg, text, hl))
            }
            val req = b
                .header("User-Agent", REVERSO_UA)
                .header("Accept", "application/json,text/plain,*/*")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            client.newCall(req).execute().use { resp -> resp.code to resp.body?.string().orEmpty() }
        }

    private suspend fun fetchExtra(src: String, trg: String, text: String, hl: String): GoogleExtra? {
        val (code, body) = apiBody(src, trg, text, hl)
        if (code !in 200..299) {
            // Optional request, but its refusal is worth seeing in the log.
            SiteCheck.log(GoogleTranslate.SITE, "HTTP $code (extras)", body)
            return null
        }
        return GoogleTranslate.parseExtra(body)
    }

    /** Long texts: translation, detected language, more translations and transcriptions all from the one JSON answer. */
    private suspend fun translateApi(src: String, trg: String, text: String, hl: String): GoogleResult {
        val (code, body) = apiBody(src, trg, text, hl)
        if (code !in 200..299) {
            SiteCheck.log(GoogleTranslate.SITE, "HTTP $code (api)", body)
            throw if (code == 403 || code == 429 || code == 503) {
                BlockedException(R.string.site_refused, GoogleTranslate.SITE, code)
            } else {
                IOException("${GoogleTranslate.SITE}: HTTP $code")
            }
        }
        val translated = GoogleTranslate.parseApiText(body)
        if (translated.isEmpty()) {
            SiteCheck.log(GoogleTranslate.SITE, "unexpected answer (api)", body)
            throw AppException(R.string.site_layout, GoogleTranslate.SITE)
        }
        return GoogleResult(translated, GoogleTranslate.parseExtra(body))
    }

    /** One answer of the basic page, not judged yet. */
    private class PageFetch(
        val code: Int,
        val host: String,
        val path: String,
        val finalUrl: String,
        val html: String,
        val retryAfter: String?,
        val server: String?,
        val setCookies: String,
    )

    private suspend fun fetchPage(url: String): PageFetch = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", REVERSO_UA) // the same agent as the verify dialog's WebView
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .apply { cookiesFor(url)?.let { header("Cookie", it) } }
            .build()
        client.newCall(req).execute().use { resp ->
            val finalUrl = resp.request.url
            PageFetch(
                code = resp.code,
                host = finalUrl.host,
                path = finalUrl.encodedPath,
                finalUrl = finalUrl.toString(),
                html = resp.body?.string().orEmpty(),
                retryAfter = resp.header("Retry-After"),
                server = resp.header("server"),
                setCookies = GoogleTranslate.responseCookieNames(resp.headers("Set-Cookie")),
            )
        }
    }

    private suspend fun translatePage(src: String, trg: String, text: String, idle: Long): String {
        val url = GoogleTranslate.mobileUrl(src, trg, text)
        AppLog.add(
            AppLog.TRANSLATION, 'I',
            "page request: idle=${idle}s, cookies sent=${GoogleTranslate.cookieNames(cookiesFor(url))}",
        )
        val page = fetchPage(url)
        val state = GoogleTranslate.pageState(page.host, page.path, page.code, page.html)
        if (state != GooglePage.REAL) {
            SiteCheck.log(
                GoogleTranslate.SITE,
                "HTTP ${page.code}, ${page.host}${page.path}, state=$state, retry-after=${page.retryAfter}, " +
                    "server=${page.server}, set-cookie=${page.setCookies}",
                page.html,
            )
        }
        return when (state) {
            GooglePage.REAL -> withContext(Dispatchers.Default) { GoogleTranslate.parse(page.html) }
            // The consent page needs a human (accept), so the hidden page would end there too.
            GooglePage.CONSENT ->
                throw ChallengeException(page.finalUrl, R.string.site_verification, GoogleTranslate.SITE, page.code)
            GooglePage.SORRY, GooglePage.RATE_LIMITED -> {
                // The check page itself when Google redirected there, else the request's own address.
                val open = if (state == GooglePage.SORRY) page.finalUrl else url
                retryInWebView(url, ChallengeException(open, R.string.site_verification, GoogleTranslate.SITE, page.code))
            }
            GooglePage.REFUSED -> throw BlockedException(R.string.site_refused, GoogleTranslate.SITE, page.code)
            GooglePage.OTHER -> throw if (page.code !in 200..299) {
                IOException("${GoogleTranslate.SITE}: HTTP ${page.code}")
            } else {
                AppException(R.string.site_layout, GoogleTranslate.SITE)
            }
        }
    }

    /**
     * One more try at [url] in a hidden WebView (Chrome's own network stack and the shared cookie store). Returns the
     * translation. When the WebView lands on a check page, that is thrown; for any other failure [original] is thrown,
     * so the user gets the verify button as before.
     */
    private suspend fun retryInWebView(url: String, original: ChallengeException): String {
        AppLog.add(AppLog.TRANSLATION, 'I', "retry through the hidden WebView")
        val started = System.currentTimeMillis()
        try {
            val html = googlePageViaWebView(appContext, url, REVERSO_UA)
            AppLog.add(
                AppLog.TRANSLATION, 'I',
                "retry through the hidden WebView: ok in ${System.currentTimeMillis() - started} ms",
            )
            return withContext(Dispatchers.Default) { GoogleTranslate.parse(html) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ChallengeException) {
            val u = android.net.Uri.parse(e.url)
            AppLog.add(
                AppLog.TRANSLATION, 'W',
                "retry through the hidden WebView: check page again (${u.host}${u.path}) after " +
                    "${System.currentTimeMillis() - started} ms",
            )
            throw e
        } catch (e: Exception) {
            AppLog.add(AppLog.TRANSLATION, 'W', "retry through the hidden WebView failed: ${AppLog.describe(e)}")
            throw original
        }
    }
}
