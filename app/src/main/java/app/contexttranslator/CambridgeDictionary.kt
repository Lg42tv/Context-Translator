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
 * Only the pronunciation (IPA transcription) of an English word from dictionary.cambridge.org,
 * shown next to the other transcriptions. Nothing else from that site is used. Unofficial; the app
 * is not affiliated with Cambridge University Press & Assessment.
 */
object CambridgeDictionary {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /** `job` -> .../dictionary/english/job, `ice cream` -> .../dictionary/english/ice-cream */
    fun urlFor(word: String): String =
        "https://dictionary.cambridge.org/dictionary/english/" +
            Uri.encode(word.trim().lowercase().split(Regex("\\s+")).joinToString("-"))

    /** The page's HTML, "" for 404. Throws [BlockedException] when the site refuses plain requests. */
    suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", MerriamWebster.UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-GB,en;q=0.9")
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
     * The first entry header that has pronunciations (the main entry of the first dictionary):
     * `<span class="uk dpron-i">... <span class="ipa dipa">dʒɒb</span></span>` and the same with `us`.
     * The page shows the IPA without slashes inside `.ipa`; they are added here.
     */
    fun parse(html: String): List<Ipa> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parse(html)
        val header = doc.select(".pos-header").firstOrNull { it.selectFirst(".dpron-i .ipa") != null }
            ?: return emptyList()
        val out = mutableListOf<Ipa>()
        for ((cls, label) in listOf("uk" to "UK", "us" to "US")) {
            val text = header.selectFirst(".$cls .ipa")?.text()?.replace('\u00A0', ' ')?.trim().orEmpty()
            if (text.isNotEmpty()) out.add(Ipa(label, "/$text/"))
        }
        return out
    }
}
