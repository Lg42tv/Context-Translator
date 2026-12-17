package app.contexttranslator

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Only the pronunciation (transcription) of an English word from merriam-webster.com, shown next
 * to Reverso's own transcriptions. Nothing else from that site is used. Unofficial; the app is not
 * affiliated with Merriam-Webster.
 */
object MerriamWebster {
    /** A desktop browser, the same kind of page that was used to write the parser. */
    const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/124.0.0.0 Safari/537.36"

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun urlFor(word: String): String =
        "https://www.merriam-webster.com/dictionary/" + Uri.encode(word.trim().lowercase())

    /** The page's HTML, "" for 404. Throws [BlockedException] when the site refuses plain requests. */
    suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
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
     * The first `.prons-entries-list-inline` on the page belongs to the main entry:
     * `<a class="play-pron-v2 prons-entry-list-item ...">ˈbaŋk&nbsp;<svg>...</svg></a>`.
     */
    fun parse(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parse(html)
        val items = doc.selectFirst(".prons-entries-list-inline")?.select("a.prons-entry-list-item")
            ?: doc.select("a.prons-entry-list-item").take(1).ifEmpty { doc.select(".prs .pr, .prs .mw").take(1) }
        return items.mapNotNull { a ->
            // the speaker icon holds a <title> text, and ".l" spans are labels such as "also"
            a.select("svg, .l, .l2").remove()
            a.text().replace('\u00A0', ' ').trim().takeIf { it.isNotEmpty() }
        }.distinct()
    }
}
