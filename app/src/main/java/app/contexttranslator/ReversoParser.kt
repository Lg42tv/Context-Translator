package app.contexttranslator

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/** Parses a Reverso Context result page (selectors taken from a real saved page). */
object ReversoParser {

    private val IGNORED_CLASSES = setOf("active", "selected", "disabled", "hidden")

    fun parse(html: String): SearchResult {
        if (html.isBlank()) return SearchResult()
        val doc = Jsoup.parse(html)

        val ipa = doc.selectFirst("#transliteration-content .ipa")
            ?.text()?.trim()?.takeIf { it.isNotEmpty() }

        // <button class="n" data-index="0">Noun</button>, <button class="v" data-index="1">Verb</button>
        val posFilters = doc.select("#pos-filters button").mapNotNull { b ->
            val idx = b.attr("data-index").toIntOrNull()
            if (idx == null) {
                null
            } else {
                val key = b.classNames().firstOrNull { it.isNotBlank() && it !in IGNORED_CLASSES }.orEmpty()
                PosFilter(idx, key, b.text().trim())
            }
        }

        val translations = doc.select("#translations-content .translation").mapNotNull { el ->
            val term = el.selectFirst(".display-term")?.text()?.trim().orEmpty()
            if (term.isEmpty()) {
                null
            } else {
                Translation(
                    term = term,
                    article = el.attr("data-article").trim().ifEmpty { null },
                    posIndex = el.attr("data-pos-index").toIntOrNull(),
                )
            }
        }.distinctBy { it.term }

        val examples = doc.select("#examples-content div.example").mapNotNull { ex ->
            val src = ex.children().firstOrNull { it.hasClass("src") }?.selectFirst(".text")
            val trg = ex.children().firstOrNull { it.hasClass("trg") }?.selectFirst(".text")
            if (src == null || trg == null) null else Example(segments(src), segments(trg))
        }

        val expressions = doc.select("#search-expressions .search-expressions-item").mapNotNull { el ->
            val phrase = el.selectFirst(".search-expression")?.text()?.trim().orEmpty()
            val tr = el.selectFirst(".search-expression-translation")?.text()?.trim().orEmpty()
            if (phrase.isEmpty() || tr.isEmpty()) {
                null
            } else {
                val example = el.selectFirst(".search-expression-example")
                    ?.text()?.trim()?.trim('"')?.takeIf { it.isNotEmpty() }
                Expression(phrase, tr, example)
            }
        }

        // "Images" section: <div class="search-images-item"> with the picture, a caption and translations.
        val definitions = imageDefinitions(html)
        val images = doc.select("#search-images-content .search-images-item").mapIndexedNotNull { index, el ->
            val url = el.selectFirst("img.search-images-item-image")?.attr("src")?.trim().orEmpty()
            if (url.isEmpty()) {
                null
            } else {
                ImageItem(
                    url = url,
                    caption = el.selectFirst(".search-images-item-text")?.text()?.trim()?.trim('(', ')').orEmpty(),
                    definition = definitions.getOrNull(index),
                    translations = el.select(".image-translation").map { it.text().trim() }.filter { it.isNotEmpty() },
                )
            }
        }

        return SearchResult(ipa, posFilters, translations, examples, expressions, images)
    }

    /** Flattens an element into text segments, marking <em> content as bold. */
    private fun segments(root: Element): List<Segment> {
        val raw = mutableListOf<Segment>()

        fun walk(n: Node, bold: Boolean) {
            if (n is TextNode) {
                raw.add(Segment(n.wholeText, bold))
            } else if (n is Element) {
                val b = bold || n.tagName() == "em"
                for (child in n.childNodes()) walk(child, b)
            }
        }
        for (child in root.childNodes()) walk(child, false)

        val ws = Regex("\\s+")
        val cleaned = raw.map { it.copy(text = it.text.replace(ws, " ")) }.toMutableList()
        if (cleaned.isNotEmpty()) {
            cleaned[0] = cleaned[0].copy(text = cleaned[0].text.trimStart())
            val last = cleaned.lastIndex
            cleaned[last] = cleaned[last].copy(text = cleaned[last].text.trimEnd())
        }
        return cleaned.filter { it.text.isNotEmpty() }
    }

    /** The page also carries `const searchImages = [...]` as JSON, which has a definition per image. */
    private fun imageDefinitions(html: String): List<String?> {
        return try {
            val m = Regex("const searchImages = (\\[.*?\\]);", RegexOption.DOT_MATCHES_ALL).find(html)
                ?: return emptyList()
            val arr = org.json.JSONArray(m.groupValues[1])
            (0 until arr.length()).map { i ->
                arr.optJSONObject(i)?.optString("Def")?.takeIf { it.isNotBlank() && it != "null" }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
