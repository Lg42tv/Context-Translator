package app.contexttranslator

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val WIKI_UA =
    "ContextTranslator/1.0 (https://github.com/Lg42tv/Context-Translator; unofficial Android client)"

/** The Context tab's 22 languages as Wikipedia languages; used until the full list has been downloaded. */
fun fallbackWikiLangs(): List<WikiLang> = LANGS.map { WikiLang(it.code, it.name, it.code + "wiki") }

/**
 * Wikipedia tab: article search on `<lang>.wikipedia.org` (MediaWiki API) and the matching article in
 * another language from Wikidata (wbgetentities). Official, public JSON APIs; no HTML is read.
 */
class WikiRepository(context: Context) {
    private val langFile = File(context.applicationContext.filesDir, "wiki_languages.json")

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun get(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", WIKI_UA)
            .header("Accept", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            return resp.body?.string().orEmpty()
        }
    }

    private fun errorOf(root: JSONObject): String? =
        root.optJSONObject("error")?.let { it.optString("info").ifBlank { it.optString("code") } }

    /** Articles whose title or text is close to [text], best match first. */
    suspend fun search(src: WikiLang, text: String): List<WikiCandidate> = withContext(Dispatchers.IO) {
        val url = "https://${src.code}.wikipedia.org/w/api.php?action=query&format=json&formatversion=2" +
            "&generator=search&gsrsearch=${enc(text.trim())}&gsrnamespace=0&gsrlimit=10" +
            "&prop=pageprops%7Cdescription&ppprop=wikibase_item&redirects=1"
        val root = JSONObject(get(url))
        errorOf(root)?.let { throw IOException(it) }
        val pages = root.optJSONObject("query")?.optJSONArray("pages") ?: return@withContext emptyList()
        val found = mutableListOf<Pair<Int, WikiCandidate>>()
        for (i in 0 until pages.length()) {
            val p = pages.optJSONObject(i) ?: continue
            val title = p.optString("title")
            if (title.isBlank()) continue
            val desc = p.optString("description").ifBlank { null }
            val qid = p.optJSONObject("pageprops")?.optString("wikibase_item")?.ifBlank { null }
            found.add(Pair(p.optInt("index", i), WikiCandidate(title, desc, qid)))
        }
        found.sortedBy { it.first }.map { it.second }
    }

    /** Wikipedia articles and, below them, Wikidata items for [text]. The Wikidata part never fails the search. */
    suspend fun searchAll(src: WikiLang, trg: WikiLang, text: String): WikiMatches = coroutineScope {
        val data = async { searchWikidata(src, text) }
        val articles = search(src, text)
        val known = articles.mapNotNull { it.qid }.toSet()
        val wikidata = data.await().filter { it.qid !in known }
        // Look up every match in the target language in one request, so the list can show those titles.
        val titles = targetTitles((articles + wikidata).mapNotNull { it.qid }.distinct(), trg)
        fun List<WikiCandidate>.withTargets(): List<WikiCandidate> {
            if (titles.isEmpty()) return this
            val mapped = map { c -> titles[c.qid]?.let { c.copy(trgTitle = it.first, description = it.second ?: c.description) } ?: c }
            // Matches with nothing in the target language are left out; if the lookup found nothing at all, the list stays as it was.
            return mapped.filter { it.trgTitle != null }
        }
        WikiMatches(articles.withTargets(), wikidata.withTargets())
    }

    /**
     * For each Wikidata item the article title in [trg] (else the Wikidata label there) and the description in that
     * language, in one request. Empty on any failure, so the list then simply shows the source titles.
     */
    private suspend fun targetTitles(qids: List<String>, trg: WikiLang): Map<String, Pair<String, String?>> =
        withContext(Dispatchers.IO) {
            if (qids.isEmpty()) return@withContext emptyMap()
            try {
                val base = "https://www.wikidata.org/w/api.php?action=wbgetentities&format=json" +
                    "&ids=${enc(qids.take(50).joinToString("|"))}&sitefilter=${enc(trg.db)}"
                var root = JSONObject(get(base + "&props=sitelinks%7Clabels%7Cdescriptions&languages=${enc(trg.code)}"))
                if (errorOf(root) != null) root = JSONObject(get(base + "&props=sitelinks"))
                if (errorOf(root) != null) return@withContext emptyMap()
                val entities = root.optJSONObject("entities") ?: return@withContext emptyMap()
                val out = HashMap<String, Pair<String, String?>>()
                val keys = entities.keys()
                while (keys.hasNext()) {
                    val q = keys.next()
                    val ent = entities.optJSONObject(q) ?: continue
                    val title = ent.optJSONObject("sitelinks")?.optJSONObject(trg.db)?.optString("title")?.ifBlank { null }
                        ?: ent.optJSONObject("labels")?.optJSONObject(trg.code)?.optString("value")?.ifBlank { null }
                        ?: continue
                    val desc = ent.optJSONObject("descriptions")?.optJSONObject(trg.code)?.optString("value")?.ifBlank { null }
                    out[q] = Pair(title, desc)
                }
                out
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyMap()
            }
        }

    /** Wikidata items whose label or alias in the source language is close to [text]; empty on any failure. */
    private suspend fun searchWikidata(src: WikiLang, text: String): List<WikiCandidate> = withContext(Dispatchers.IO) {
        try {
            val url = "https://www.wikidata.org/w/api.php?action=wbsearchentities&format=json&type=item&limit=8" +
                "&search=${enc(text.trim())}&language=${enc(src.code)}&uselang=${enc(src.code)}"
            val root = JSONObject(get(url))
            if (errorOf(root) != null) return@withContext emptyList()
            val arr = root.optJSONArray("search") ?: return@withContext emptyList()
            val list = mutableListOf<WikiCandidate>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").ifBlank { null } ?: continue
                val label = o.optString("label").ifBlank { null } ?: continue
                list.add(WikiCandidate(label, o.optString("description").ifBlank { null }, id, fromWikidata = true))
            }
            list
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** The first sentences of the article [title] on [lang]'s Wikipedia as plain text; null if there is none. */
    suspend fun extract(lang: WikiLang, title: String): String? = withContext(Dispatchers.IO) {
        try {
            val url = "https://${lang.code}.wikipedia.org/w/api.php?action=query&format=json&formatversion=2" +
                "&prop=extracts&exintro=1&explaintext=1&exsentences=3&redirects=1&titles=${enc(title)}"
            val root = JSONObject(get(url))
            if (errorOf(root) != null) return@withContext null
            val page = root.optJSONObject("query")?.optJSONArray("pages")?.optJSONObject(0)
            val text = page?.optString("extract")?.trim().orEmpty()
            if (text.isEmpty()) null else if (text.length > 600) text.take(600).trimEnd() + "\u2026" else text
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** The chosen article in the target language, found through its Wikidata item. */
    suspend fun resolve(c: WikiCandidate, trg: WikiLang): WikiResult = withContext(Dispatchers.IO) {
        val qid = c.qid ?: return@withContext WikiResult(c.title, c.description, null, null, null, null, null)
        val base = "https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&ids=${enc(qid)}" +
            "&sitefilter=${enc(trg.db)}"
        var root = JSONObject(get(base + "&props=sitelinks%2Furls%7Clabels%7Cdescriptions&languages=${enc(trg.code)}"))
        if (errorOf(root) != null) {
            // Some wiki codes are not Wikidata language codes: ask for the article link only.
            root = JSONObject(get(base + "&props=sitelinks%2Furls"))
            errorOf(root)?.let { throw IOException(it) }
        }
        val entities = root.optJSONObject("entities")
        val ent = if (entities != null && entities.length() > 0) entities.optJSONObject(entities.keys().next()) else null
        val site = ent?.optJSONObject("sitelinks")?.optJSONObject(trg.db)
        val title = site?.optString("title")?.ifBlank { null }
        var url = site?.optString("url")?.ifBlank { null }
        if (title != null && url == null) {
            url = "https://${trg.code}.wikipedia.org/wiki/" + enc(title.replace(' ', '_')).replace("+", "%20")
        }
        val label = ent?.optJSONObject("labels")?.optJSONObject(trg.code)?.optString("value")?.ifBlank { null }
        val desc = ent?.optJSONObject("descriptions")?.optJSONObject(trg.code)?.optString("value")?.ifBlank { null }
        WikiResult(c.title, c.description, qid, title, url, label, desc)
    }

    // ------------------------------------------------------------ languages

    /** The language list saved by [fetchLanguages], or empty if it was never downloaded. */
    fun cachedLanguages(): List<WikiLang> {
        if (!langFile.isFile) return emptyList()
        return try {
            val arr = JSONArray(langFile.readText())
            val list = mutableListOf<WikiLang>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(WikiLang(o.getString("c"), o.getString("n"), o.getString("d")))
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Every language that has a (not closed) Wikipedia, from the site matrix. Saved for next time. */
    suspend fun fetchLanguages(): List<WikiLang> = withContext(Dispatchers.IO) {
        val url = "https://en.wikipedia.org/w/api.php?action=sitematrix&format=json&smtype=language" +
            "&smlangprop=code%7Clocalname%7Csite&smsiteprop=dbname%7Ccode%7Cclosed&uselang=en"
        val matrix = JSONObject(get(url)).optJSONObject("sitematrix") ?: return@withContext emptyList()
        val list = mutableListOf<WikiLang>()
        val keys = matrix.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k == "count" || k == "specials") continue
            val lang = matrix.optJSONObject(k) ?: continue
            val code = lang.optString("code")
            val sites = lang.optJSONArray("site") ?: continue
            if (code.isBlank()) continue
            for (i in 0 until sites.length()) {
                val s = sites.optJSONObject(i) ?: continue
                if (s.optString("code") == "wiki" && !s.has("closed")) {
                    val name = lang.optString("localname").ifBlank { code }
                    list.add(WikiLang(code, name, s.optString("dbname").ifBlank { code + "wiki" }))
                    break
                }
            }
        }
        val sorted = list.distinctBy { it.code }.sortedBy { it.name.lowercase() }
        if (sorted.size > 30) {
            try {
                val arr = JSONArray()
                sorted.forEach { arr.put(JSONObject().put("c", it.code).put("n", it.name).put("d", it.db)) }
                langFile.writeText(arr.toString())
            } catch (e: Exception) {
                // the list is only a convenience cache
            }
        }
        sorted
    }
}
