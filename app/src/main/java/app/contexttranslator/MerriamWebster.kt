package app.contexttranslator

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

/**
 * Only the pronunciation (transcription) of an English word from merriam-webster.com, shown next
 * to Reverso's own transcriptions. Nothing else from that site is used. Unofficial; the app is not
 * affiliated with Merriam-Webster.
 */
object MerriamWebster {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/124.0.0.0 Mobile Safari/537.36"

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /** The transcriptions of [word] (usually one), or an empty list. Throws on network errors. */
    suspend fun transcriptions(word: String): List<String> = withContext(Dispatchers.IO) {
        val url = "https://www.merriam-webster.com/dictionary/" + Uri.encode(word.trim().lowercase())
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext emptyList<String>()
            val html = resp.body?.string().orEmpty()
            parse(html)
        }
    }

    /**
     * The first `.prons-entries-list-inline` on the page belongs to the main entry:
     * `<a class="play-pron-v2 prons-entry-list-item ...">ˈbaŋk&nbsp;<svg>...</svg></a>`.
     */
    fun parse(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val list = Jsoup.parse(html).selectFirst(".prons-entries-list-inline") ?: return emptyList()
        return list.select("a.prons-entry-list-item").mapNotNull { a ->
            // the speaker icon holds a <title> text, and ".l" spans are labels such as "also"
            a.select("svg, .l, .l2").remove()
            a.text().replace('\u00A0', ' ').trim().takeIf { it.isNotEmpty() }
        }.distinct()
    }
}
