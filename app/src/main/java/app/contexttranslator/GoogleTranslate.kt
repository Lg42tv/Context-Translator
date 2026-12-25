package app.contexttranslator

import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Google Translate's basic mobile page (translate.google.com/m): the translation is already in the
 * HTML (div.result-container), so no script has to run. Only the translation is read from it.
 */
object GoogleTranslate {
    const val SITE = "Google Translate"
    private const val BASE = "https://translate.google.com"

    /** Text found on a real result page. */
    const val MARKER = "result-container"

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun mobileUrl(src: String, trg: String, text: String): String =
        "$BASE/m?sl=${enc(src)}&tl=${enc(trg)}&q=${enc(text)}&hl=en"

    /** The full site, for the "open in Google Translate" button (it also has the dictionary). */
    fun pageUrl(src: String, trg: String, text: String): String =
        "$BASE/?sl=${enc(src)}&tl=${enc(trg)}&text=${enc(text)}&op=translate"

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
     * Translates [text] from [src] to [trg] (Google codes). Throws [ChallengeException] when Google answers with its
     * consent page or an "unusual traffic" check: the user passes it in the verify dialog, then searches again.
     */
    suspend fun translate(src: String, trg: String, text: String): String = withContext(Dispatchers.IO) {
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
