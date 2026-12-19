package app.contexttranslator

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * A list of searches stored only on this device (SharedPreferences, newest first).
 * Used for the search history ("history", max 300) and for the favourites ("favorites", no limit).
 */
class HistoryStore(
    context: Context,
    name: String = "history",
    private val maxItems: Int = MAX_ITEMS,
) {
    private val sp = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    fun load(): List<HistoryEntry> {
        val raw = sp.getString("items", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                HistoryEntry(
                    o.getString("q"), o.getString("s"), o.getString("t"), o.optLong("ts", 0L),
                    o.optString("m", MODE_CONTEXT),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(items: List<HistoryEntry>) {
        val arr = JSONArray()
        for (e in items) {
            val o = JSONObject()
            o.put("q", e.query)
            o.put("s", e.srcCode)
            o.put("t", e.trgCode)
            o.put("ts", e.time)
            if (e.mode != MODE_CONTEXT) o.put("m", e.mode)
            arr.put(o)
        }
        sp.edit().putString("items", arr.toString()).apply()
    }

    /** The same query + language pair is moved to the top instead of being saved twice. */
    fun add(query: String, srcCode: String, trgCode: String, mode: String = MODE_CONTEXT): List<HistoryEntry> {
        val q = query.trim()
        if (q.isEmpty()) return load()
        val items = load()
            .filterNot { it.query == q && it.srcCode == srcCode && it.trgCode == trgCode && it.mode == mode }
            .toMutableList()
        items.add(0, HistoryEntry(q, srcCode, trgCode, System.currentTimeMillis(), mode))
        val kept = items.take(maxItems)
        save(kept)
        return kept
    }

    fun remove(entry: HistoryEntry): List<HistoryEntry> {
        val kept = load().filterNot { it == entry }
        save(kept)
        return kept
    }

    /** Removes the entry for this query + language pair, whatever its time stamp is. */
    fun removeKey(query: String, srcCode: String, trgCode: String, mode: String = MODE_CONTEXT): List<HistoryEntry> {
        val kept = load().filterNot {
            it.query == query && it.srcCode == srcCode && it.trgCode == trgCode && it.mode == mode
        }
        save(kept)
        return kept
    }

    fun clear() {
        sp.edit().remove("items").apply()
    }

    companion object {
        const val MAX_ITEMS = 300
    }
}
