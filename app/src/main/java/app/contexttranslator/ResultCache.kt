package app.contexttranslator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Everything shown for one search, so a history item can be opened without the network. */
class CachedResult(
    val result: SearchResult,
    val synonyms: Synonyms?,
    val mw: List<String>,
    val cambridge: List<Ipa>,
    val wiki: WikiResult? = null, // set for a Wikipedia entry (the other fields are then empty)
    val google: String? = null, // set for a Translation (Google) entry: the translation (the other fields are then empty)
    val googleExtra: GoogleExtra? = null, // the more translations saved with it
    val imageBytes: ByteArray? = null, // set for an Images entry: the translated picture exactly as Google returned it ([google] then holds the text found in it)
    val imageMime: String? = null,
)

/**
 * Results of searches that are in the history, stored as small JSON files on the device
 * (files/cache/). One file per history entry (query + language pair). An entry's file is removed
 * when the entry is removed from the history or the history is cleared.
 * The favourites use a second instance with its own folder ("favorites"), so clearing the history
 * never touches a favourite's saved result.
 */
class ResultCache(context: Context, dirName: String = "cache") {
    private val dir = File(context.applicationContext.filesDir, dirName)

    private fun fileFor(e: HistoryEntry): File {
        // Context entries keep their original file names; other modes get the mode in the key.
        val key = if (e.mode == MODE_CONTEXT) "${e.srcCode}\n${e.trgCode}\n${e.query}"
        else "${e.mode}\n${e.srcCode}\n${e.trgCode}\n${e.query}"
        val digest = MessageDigest.getInstance("SHA-1").digest(key.toByteArray(Charsets.UTF_8))
        return File(dir, digest.joinToString("") { "%02x".format(it) } + ".json")
    }

    /** The picture of an Images entry sits beside its JSON file, byte for byte as received. */
    private fun imageFileFor(e: HistoryEntry): File {
        val f = fileFor(e)
        return File(dir, f.name.removeSuffix(".json") + ".img")
    }

    fun save(entry: HistoryEntry, data: CachedResult) {
        try {
            dir.mkdirs()
            val bytes = data.imageBytes
            if (bytes != null) imageFileFor(entry).writeBytes(bytes)
            fileFor(entry).writeText(toJson(data).toString())
        } catch (ex: Exception) {
            // the cache is optional
        }
    }

    /** True when a saved copy exists (it is not read). */
    fun has(entry: HistoryEntry): Boolean = fileFor(entry).isFile

    fun load(entry: HistoryEntry): CachedResult? {
        val f = fileFor(entry)
        if (!f.isFile) return null
        return try {
            val o = JSONObject(f.readText())
            val base = fromJson(o)
            val mime = o.optString("imt").takeIf { it.isNotEmpty() }
            if (mime == null) {
                base
            } else {
                val img = imageFileFor(entry)
                if (!img.isFile) {
                    f.delete()
                    return null
                }
                CachedResult(
                    base.result, base.synonyms, base.mw, base.cambridge, base.wiki, base.google, base.googleExtra,
                    img.readBytes(), mime,
                )
            }
        } catch (ex: Exception) {
            f.delete()
            null
        }
    }

    /** A small copy of an Images entry's saved picture (the saved file itself is not changed), or null. */
    fun loadThumbnail(entry: HistoryEntry, maxSide: Int): Bitmap? {
        val f = imageFileFor(entry)
        if (!f.isFile) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxSide && bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (ex: Exception) {
            null
        }
    }

    fun remove(entry: HistoryEntry) {
        try {
            fileFor(entry).delete()
            imageFileFor(entry).delete()
        } catch (ex: Exception) {
            // ignored
        }
    }

    fun clear() {
        try {
            dir.listFiles()?.forEach { it.delete() }
        } catch (ex: Exception) {
            // ignored
        }
    }

    /** Deletes every cached file that does not belong to one of [entries]. */
    fun prune(entries: List<HistoryEntry>) {
        try {
            val keep = entries.flatMap { listOf(fileFor(it).name, imageFileFor(it).name) }.toSet()
            dir.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
        } catch (ex: Exception) {
            // ignored
        }
    }

    // ---------------------------------------------------------------- JSON

    private fun toJson(c: CachedResult): JSONObject {
        val r = c.result
        val o = JSONObject()
        o.put("v", 1)
        o.put("ipas", arr(r.ipas) { JSONObject().putOpt("l", it.label).put("t", it.text) })
        o.put("pos", arr(r.posFilters) { JSONObject().put("i", it.index).put("k", it.key).put("l", it.label) })
        o.put(
            "tr",
            arr(r.translations) {
                JSONObject().put("t", it.term).putOpt("a", it.article).put("p", JSONArray(it.posIndexes))
            },
        )
        o.put("ex", arr(r.examples) { JSONObject().put("s", segs(it.src)).put("t", segs(it.trg)) })
        o.put(
            "xp",
            arr(r.expressions) {
                JSONObject().put("p", it.phrase).put("t", it.translation).putOpt("e", it.example)
            },
        )
        o.put(
            "im",
            arr(r.images) {
                JSONObject().put("u", it.url).put("c", it.caption).putOpt("d", it.definition)
                    .put("t", JSONArray(it.translations))
            },
        )
        c.synonyms?.let { s ->
            o.put("syn", JSONObject().put("s", groups(s.synonyms)).put("a", groups(s.antonyms)))
        }
        o.put("mw", JSONArray(c.mw))
        o.put("cb", arr(c.cambridge) { JSONObject().putOpt("l", it.label).put("t", it.text) })
        c.google?.let { o.put("gt", it) }
        c.imageMime?.let { o.put("imt", it) }
        c.googleExtra?.let { x ->
            o.put(
                "gx",
                JSONObject().putOpt("d", x.detected).putOpt("s", x.srcTranslit).putOpt("r", x.trgTranslit).put(
                    "m",
                    arr(x.dictionary) { e ->
                        JSONObject().put("p", e.pos).put(
                            "w",
                            arr(e.words) { w -> JSONObject().put("w", w.word).put("b", JSONArray(w.back)) },
                        )
                    },
                ),
            )
        }
        c.wiki?.let { w ->
            o.put(
                "wk",
                JSONObject().put("st", w.srcTitle).putOpt("sd", w.srcDescription).putOpt("q", w.qid)
                    .putOpt("tt", w.trgTitle).putOpt("tu", w.trgUrl).putOpt("tl", w.trgLabel)
                    .putOpt("td", w.trgDescription),
            )
        }
        return o
    }

    private fun fromJson(o: JSONObject): CachedResult {
        val result = SearchResult(
            ipas = o.optJSONArray("ipas").objs { Ipa(it.str("l"), it.getString("t")) },
            posFilters = o.optJSONArray("pos").objs { PosFilter(it.getInt("i"), it.getString("k"), it.getString("l")) },
            translations = o.optJSONArray("tr").objs { Translation(it.getString("t"), it.str("a"), it.ints("p")) },
            examples = o.optJSONArray("ex").objs { Example(readSegs(it.optJSONArray("s")), readSegs(it.optJSONArray("t"))) },
            expressions = o.optJSONArray("xp").objs { Expression(it.getString("p"), it.getString("t"), it.str("e")) },
            images = o.optJSONArray("im").objs {
                ImageItem(it.getString("u"), it.getString("c"), it.str("d"), it.optJSONArray("t").strings())
            },
        )
        val synonyms = o.optJSONObject("syn")?.let {
            Synonyms(readGroups(it.optJSONArray("s")), readGroups(it.optJSONArray("a")))
        }
        return CachedResult(
            result = result,
            synonyms = synonyms,
            mw = o.optJSONArray("mw").strings(),
            cambridge = o.optJSONArray("cb").objs { Ipa(it.str("l"), it.getString("t")) },
            google = o.optString("gt").takeIf { it.isNotEmpty() },
            googleExtra = o.optJSONObject("gx")?.let { x ->
                GoogleExtra(
                    x.str("d"),
                    x.optJSONArray("m").objs { e ->
                        GoogleDictEntry(
                            e.getString("p"),
                            e.optJSONArray("w").objs { w -> GoogleDictWord(w.getString("w"), w.optJSONArray("b").strings()) },
                        )
                    },
                    x.str("s"),
                    x.str("r"),
                )
            },
            wiki = o.optJSONObject("wk")?.let {
                WikiResult(
                    it.getString("st"), it.str("sd"), it.str("q"), it.str("tt"),
                    it.str("tu"), it.str("tl"), it.str("td"),
                )
            },
        )
    }

    private fun <T> arr(items: List<T>, f: (T) -> JSONObject): JSONArray {
        val a = JSONArray()
        items.forEach { a.put(f(it)) }
        return a
    }

    private fun segs(list: List<Segment>): JSONArray = arr(list) { JSONObject().put("t", it.text).put("b", it.bold) }

    private fun readSegs(a: JSONArray?): List<Segment> = a.objs { Segment(it.getString("t"), it.optBoolean("b")) }

    private fun groups(list: List<WordGroup>): JSONArray = arr(list) { g ->
        JSONObject().put("p", g.pos).put("w", arr(g.words) { JSONObject().put("w", it.word).putOpt("r", it.register) })
    }

    private fun readGroups(a: JSONArray?): List<WordGroup> = a.objs { g ->
        WordGroup(g.getString("p"), g.optJSONArray("w").objs { SynWord(it.getString("w"), it.str("r")) })
    }

    private fun <T> JSONArray?.objs(f: (JSONObject) -> T): List<T> =
        if (this == null) emptyList() else (0 until length()).map { f(getJSONObject(it)) }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).map { getString(it) }

    private fun JSONObject.str(k: String): String? = if (isNull(k)) null else getString(k)

    /** Reads a list of ints; an older cache file has a single number (or nothing) instead. */
    private fun JSONObject.ints(k: String): List<Int> {
        val v = opt(k)
        return when (v) {
            is JSONArray -> (0 until v.length()).map { v.getInt(it) }
            is Int -> listOf(v)
            else -> emptyList()
        }
    }
}
