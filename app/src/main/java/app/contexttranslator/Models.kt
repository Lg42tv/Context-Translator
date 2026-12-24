package app.contexttranslator

data class Lang(val code: String, val name: String) {
    /** Reverso uses lowercase English names in URLs, e.g. english-german. */
    val slug: String get() = name.lowercase()
}

/** A piece of text; bold = the word that was searched (<em> on the site). */
data class Segment(val text: String, val bold: Boolean)

/** Part-of-speech filter button above the translations (Noun, Verb, Adjective...). */
data class PosFilter(val index: Int, val key: String, val label: String)

/** [posIndexes]: the part-of-speech buttons this translation belongs to (a word can be a noun and a verb). */
data class Translation(val term: String, val article: String?, val posIndexes: List<Int>)

data class Example(val src: List<Segment>, val trg: List<Segment>)

data class Expression(val phrase: String, val translation: String, val example: String?)

/** One transcription. [label] is "US" or "UK" when the page says which accent it is. */
data class Ipa(val label: String?, val text: String)

data class SearchResult(
    val ipas: List<Ipa> = emptyList(),
    val posFilters: List<PosFilter> = emptyList(),
    val translations: List<Translation> = emptyList(),
    val examples: List<Example> = emptyList(),
    val expressions: List<Expression> = emptyList(),
    val images: List<ImageItem> = emptyList(),
    /** Set when the text was too long for Reverso Context: the whole text translated by Reverso's text translator. */
    val fullText: String? = null,
) {
    val isEmpty: Boolean
        get() = translations.isEmpty() && examples.isEmpty() && expressions.isEmpty() && fullText.isNullOrBlank()
}

/** Reverso Context only handles up to this many words; the website switches to its text translator after that. */
const val CONTEXT_MAX_WORDS = 9

fun wordCount(text: String): Int = text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }

fun tooLongForContext(text: String): Boolean = wordCount(text) > CONTEXT_MAX_WORDS

val LANGS = listOf(
    Lang("ar", "Arabic"), Lang("ca", "Catalan"), Lang("zh", "Chinese"), Lang("da", "Danish"),
    Lang("nl", "Dutch"), Lang("en", "English"), Lang("fr", "French"), Lang("de", "German"),
    Lang("he", "Hebrew"), Lang("it", "Italian"), Lang("ja", "Japanese"), Lang("ko", "Korean"),
    Lang("pl", "Polish"), Lang("pt", "Portuguese"), Lang("ro", "Romanian"), Lang("ru", "Russian"),
    Lang("es", "Spanish"), Lang("sv", "Swedish"), Lang("th", "Thai"), Lang("tr", "Turkish"),
    Lang("uk", "Ukrainian"), Lang("vi", "Vietnamese"),
)

/** Which backend a saved search belongs to. */
const val MODE_CONTEXT = "c"
const val MODE_WIKI = "w"

/** [mode] = MODE_CONTEXT (a Reverso Context search) or MODE_WIKI ([query] is then an article title). */
data class HistoryEntry(
    val query: String,
    val srcCode: String,
    val trgCode: String,
    val time: Long,
    val mode: String = MODE_CONTEXT,
)

/** A Wikipedia language: [code] is the subdomain (en, ar, zh-min-nan), [db] the Wikidata site id (enwiki). */
data class WikiLang(val code: String, val name: String, val db: String)

/** One article found by the Wikipedia search. [qid] is its Wikidata item (links the languages together). */
data class WikiCandidate(
    val title: String,
    val description: String?,
    val qid: String?,
    /** true for a Wikidata item found by the extra Wikidata search (the title is its label in the source language). */
    val fromWikidata: Boolean = false,
)

/** true when [r] is the result of picking this candidate (same Wikidata item; the title when there is none). */
fun WikiCandidate.isResult(r: WikiResult): Boolean =
    if (qid != null && r.qid != null) qid == r.qid else title == r.srcTitle

/** What one search found: Wikipedia articles first, then Wikidata items that are not among them. */
data class WikiMatches(val articles: List<WikiCandidate>, val wikidata: List<WikiCandidate>)

/**
 * The chosen article and its counterpart in the target language. [trgTitle] is the article title there;
 * when there is no article, [trgLabel] is the Wikidata label in that language (if any).
 */
data class WikiResult(
    val srcTitle: String,
    val srcDescription: String?,
    val qid: String?,
    val trgTitle: String?,
    val trgUrl: String?,
    val trgLabel: String?,
    val trgDescription: String?,
)

/** A language that differs from [l]; used when a saved or chosen pair would be one language twice. */
fun defaultPartner(l: Lang): Lang = LANGS.first { it.code == (if (l.code == "en") "es" else "en") }

/** Restores a language pair. The two languages are never the same. */
fun langPair(srcCode: String, trgCode: String): Pair<Lang, Lang> {
    val s = LANGS.firstOrNull { it.code == srcCode } ?: LANGS.first { it.code == "en" }
    val t = LANGS.firstOrNull { it.code == trgCode } ?: LANGS.first { it.code == "es" }
    return if (t == s) Pair(s, defaultPartner(s)) else Pair(s, t)
}

/** One picture from the "Images" section of a result page. */
data class ImageItem(
    val url: String,
    val caption: String,
    val definition: String?,
    val translations: List<String>,
)

data class SynWord(val word: String, val register: String?)

/** Words of one part of speech, e.g. noun: [pane, glass]. */
data class WordGroup(val pos: String, val words: List<SynWord>)

data class Synonyms(val synonyms: List<WordGroup>, val antonyms: List<WordGroup>)

/** The sections of a result, in their default order. They can be reordered by dragging. */
val DEFAULT_SECTIONS =
    listOf("transcription", "translation", "synonyms", "antonyms", "images", "examples", "expressions")

/** The string resource with a section's title, or 0 for an unknown id. */
fun sectionTitle(id: String): Int = when (id) {
    "transcription" -> R.string.section_transcription
    "translation" -> R.string.section_translation
    "synonyms" -> R.string.section_synonyms
    "antonyms" -> R.string.section_antonyms
    "images" -> R.string.section_images
    "examples" -> R.string.section_examples
    "expressions" -> R.string.section_expressions
    else -> 0
}

/** Keeps a saved order valid: known ids only, no duplicates, nothing missing. */
fun sanitizeOrder(saved: List<String>): List<String> {
    val known = saved.filter { it in DEFAULT_SECTIONS }.distinct()
    // A saved order from before the Transcription section existed gets it at the top.
    val front = if ("transcription" !in known) listOf("transcription") else emptyList()
    return front + known + DEFAULT_SECTIONS.filter { it !in known && it !in front }
}

/** The transcription sources the user can switch on and off in Settings. */
const val TS_REVERSO = "reverso"
const val TS_MW = "mw"
const val TS_CAMBRIDGE = "cambridge"
val ALL_TRANSCRIPTIONS = listOf(TS_REVERSO, TS_MW, TS_CAMBRIDGE)

fun transcriptionTitle(id: String): String = when (id) {
    TS_REVERSO -> "Reverso"
    TS_MW -> "Merriam-Webster"
    TS_CAMBRIDGE -> "Cambridge"
    else -> id
}
