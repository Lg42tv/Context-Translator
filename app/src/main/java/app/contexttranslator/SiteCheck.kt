package app.contexttranslator

import androidx.annotation.StringRes
import android.util.Log
import okhttp3.Response
import java.io.IOException

/** The site refused a plain request; a real WebView may still get through. */
/** An error with a translatable text: a string resource and its arguments (see [errorText]). */
open class AppException(@StringRes val textId: Int, vararg val textArgs: Any) : IOException()

class BlockedException(@StringRes textId: Int, vararg textArgs: Any) : AppException(textId, *textArgs)

/**
 * Last resort: even the hidden WebView got no real page. [url] is a page the user can open in a visible
 * WebView (see VerifyDialog) to pass the check by hand; the app then searches again.
 */
class ChallengeException(val url: String, @StringRes textId: Int, vararg textArgs: Any) : AppException(textId, *textArgs)

/** Works out why a site returned no usable page, and writes the reason to Logcat (tag SiteCheck). */
object SiteCheck {
    private const val TAG = "SiteCheck"

    /** Only strings found on challenge pages themselves, not on normal pages protected by the same service. */
    private val CHALLENGE_SIGNS = listOf("<title>Just a moment", "cf_chl_opt", "geo.captcha-delivery.com")

    fun isChallenge(html: String): Boolean = CHALLENGE_SIGNS.any { html.contains(it) }

    /**
     * The page's HTML, "" for 404. Throws [BlockedException] for a challenge or a refusal.
     * A page containing one of [markers] is a real page, whatever else it contains.
     */
    fun read(site: String, resp: Response, markers: List<String>): String {
        if (resp.code == 404) return ""
        val body = resp.body?.string().orEmpty()
        val real = resp.isSuccessful && markers.any { body.contains(it) }
        val challenge = !real &&
            (resp.header("cf-mitigated") == "challenge" || isChallenge(body))
        if (resp.isSuccessful && !challenge) return body
        log(
            site,
            "HTTP ${resp.code}, server=${resp.header("server")}, cf-ray=${resp.header("cf-ray")}, " +
                "cf-mitigated=${resp.header("cf-mitigated")}",
            body,
        )
        throw when {
            challenge -> BlockedException(R.string.site_verification, site, resp.code)
            resp.code == 429 -> AppException(R.string.site_rate_limit, site)
            resp.code == 403 || resp.code == 503 -> BlockedException(R.string.site_refused, site, resp.code)
            else -> IOException("$site: HTTP ${resp.code}")
        }
    }

    fun log(site: String, what: String, html: String, tab: String? = null) {
        val title = html.substringAfter("<title>", "").substringBefore("</title>").take(80)
        val line = "$site: $what, title=\"$title\", ${html.length} chars"
        Log.w(TAG, line)
        AppLog.add(tab ?: AppLog.tabForSite(site), 'W', line)
    }
}
