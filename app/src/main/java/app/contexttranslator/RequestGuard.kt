package app.contexttranslator

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * One browser identity for every site request and WebView. The user agent carries the Chrome version of the phone's own
 * WebView: the WebView sends client hints with that real version, so a user agent that claims another one (the old
 * fixed "Chrome 124") looks like a script to sites that check, and a passed check (cookie) is tied to the agent.
 */
object AppUa {
    @Volatile var appContext: Context? = null
    @Volatile private var cached: String? = null

    val mobile: String
        get() = cached ?: build().also { cached = it }

    private fun build(): String {
        val v = try {
            appContext?.let { Regex("Chrome/([\\d.]+)").find(WebSettings.getDefaultUserAgent(it))?.groupValues?.get(1) }
        } catch (e: Exception) {
            null
        }
        return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${v ?: "139.0.0.0"} Mobile Safari/537.36"
    }
}

/**
 * Lets OkHttp share Android's WebView cookie store: cookies a site sets on a plain request are kept (and written to disk),
 * and cookies the WebViews collected (a passed consent page or check) are sent. Without it every plain request looked
 * like a first visit, and a cookie set by one request was lost before the next.
 */
object WebCookieJar : CookieJar {
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        try {
            val cm = CookieManager.getInstance()
            cookies.forEach { cm.setCookie(url.toString(), it.toString()) }
            cm.flush()
        } catch (e: Exception) {
            // no WebView on this device
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> = try {
        val raw = CookieManager.getInstance().getCookie(url.toString()).orEmpty()
        raw.split(';').mapNotNull { part -> part.trim().takeIf { it.contains('=') }?.let { Cookie.parse(url, it) } }
    } catch (e: Exception) {
        emptyList()
    }
}
