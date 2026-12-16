package app.contexttranslator

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Search history, stored only on this device (SharedPreferences, newest first). */
class HistoryStore(context: Context) {
    private val sp = context.getSharedPreferences("history", Context.MODE_PRIVATE)

    fun load(): List<HistoryEntry> {
        val raw = sp.getString("items", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                HistoryEntry(o.getString("q"), o.getString("s"), o.getString("t"), o.optLong("ts", 0L))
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
            arr.put(o)
        }
        sp.edit().putString("items", arr.toString()).apply()
    }

    /** The same query + language pair is moved to the top instead of being saved twice. */
    fun add(query: String, srcCode: String, trgCode: String): List<HistoryEntry> {
        val q = query.trim()
        if (q.isEmpty()) return load()
        val items = load()
            .filterNot { it.query == q && it.srcCode == srcCode && it.trgCode == trgCode }
            .toMutableList()
        items.add(0, HistoryEntry(q, srcCode, trgCode, System.currentTimeMillis()))
        val kept = items.take(MAX_ITEMS)
        save(kept)
        return kept
    }

    fun remove(entry: HistoryEntry): List<HistoryEntry> {
        val kept = load().filterNot { it == entry }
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
