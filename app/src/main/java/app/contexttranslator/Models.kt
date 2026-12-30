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
) {
    val isEmpty: Boolean
        get() = translations.isEmpty() && examples.isEmpty() && expressions.isEmpty()
}

/** Reverso Context looks up at most this many words; longer text is refused with a message. */
const val CONTEXT_MAX_WORDS = 2

fun wordCount(text: String): Int = text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }

fun tooLongForContext(text: String): Boolean = wordCount(text) > CONTEXT_MAX_WORDS

/**
 * Cuts [text] after its [max]-th word, so the Context text boxes cannot hold more (typing or pasting a further
 * word has no effect). Spaces after the last allowed word stay (also when a refused word follows them).
 */
fun limitWords(text: String, max: Int = CONTEXT_MAX_WORDS): String {
    var i = 0
    var words = 0
    val n = text.length
    while (i < n) {
        while (i < n && text[i].isWhitespace()) i++
        if (i >= n) break
        while (i < n && !text[i].isWhitespace()) i++
        words++
        if (words == max) {
            var j = i
            while (j < n && text[j].isWhitespace()) j++
            // Keep the spaces after the last allowed word and drop whatever was typed after them.
            return text.substring(0, j)
        }
    }
    return text
}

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
const val MODE_GOOGLE = "g"

/** A text translated with the Proton chip of the Translation tab. Only a saved-entry mode (history, favourites, cache): the screen showing it is still [MODE_GOOGLE]. */
const val MODE_PROTON = "p"

/** The Images tab (Google's own image-translation page in a WebView). Not a search mode: never in history or favourites (it can be the start tab of the app, not of the quick popup). */
const val MODE_IMAGES = "i"

/**
 * The tabs of the bottom bar in their default order; the user can reorder them in Settings (the quick popup leaves out
 * [MODE_IMAGES]). Wikipedia is a chip inside the Context tab, so [MODE_WIKI] is not a tab (a saved order that still
 * has it is repaired by [sanitizeTabs]).
 */
val DEFAULT_TABS = listOf(MODE_CONTEXT, MODE_GOOGLE, MODE_IMAGES)

/** Keeps a saved tab order valid: known ids only, no duplicates, nothing missing. */
fun sanitizeTabs(saved: List<String>): List<String> {
    val known = saved.filter { it in DEFAULT_TABS }.distinct()
    return known + DEFAULT_TABS.filter { it !in known }
}

/** The string resource with a tab's name (Context, Translation, Wikipedia, Images). */
fun modeLabelRes(id: String): Int = when (id) {
    MODE_GOOGLE -> R.string.google
    MODE_WIKI -> R.string.wikipedia
    MODE_IMAGES -> R.string.tab_images
    else -> R.string.context
}

/** The drawable with a tab's icon. */
fun modeIconRes(id: String): Int = when (id) {
    MODE_GOOGLE -> R.drawable.ic_translate
    MODE_WIKI -> R.drawable.ic_wiki
    MODE_IMAGES -> R.drawable.ic_image
    else -> R.drawable.ic_tile
}

/** The Google tab sends its text in the page address, so it holds at most this many characters. */
const val GOOGLE_MAX_CHARS = 5000

/** Proton Translate's limit for a visitor without an account (its box has no maxlength; the page itself refuses more). */
const val PROTON_MAX_CHARS = 2000

/** [text] cut to [max] characters (never in the middle of a surrogate pair). */
fun limitChars(text: String, max: Int = GOOGLE_MAX_CHARS): String {
    if (text.length <= max) return text
    var end = max
    if (Character.isHighSurrogate(text[end - 1])) end--
    return text.substring(0, end)
}

/** [mode] = MODE_CONTEXT (a Reverso Context search), MODE_WIKI ([query] is then an article title), MODE_GOOGLE (a Google Translate text), MODE_PROTON (a Proton Translate text) or MODE_IMAGES. */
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
    /** The same article (or Wikidata label) in the target language, when the search could look it up. */
    val trgTitle: String? = null,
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

/**
 * Which target languages Reverso Context offers for each source language (the site's own table,
 * `languages.pairs` in bst.constants-en.js). Any other pair makes the site redirect to its translator.
 * The first box decides: the second box only lists [targetsFor] the first one.
 */
private val CONTEXT_PAIRS: Map<String, Set<String>> = mapOf(
    "ar" to "de en es fr he it pt ru tr",
    "ca" to "en fr",
    "da" to "en fr",
    "de" to "ar en es fr he it ja nl pl pt ro ru sv tr",
    "en" to "ar ca da de es fr he it ja ko nl pl pt ro ru sv th tr uk vi zh",
    "es" to "ar de en fr he it ja nl pl pt ro ru sv tr uk zh",
    "fr" to "ar ca da de en es he it ja nl pl pt ro ru sv th tr uk vi zh",
    "he" to "ar de en es fr it nl pt ru",
    "it" to "ar de en es fr he ja nl pl pt ro ru sv tr uk",
    "ja" to "de en es fr it pt ru",
    "ko" to "en",
    "nl" to "de en es fr he it pt ru",
    "pl" to "de en es fr it",
    "pt" to "ar de en es fr he it ja nl ru tr",
    "ro" to "de en es fr it tr",
    "ru" to "ar de en es fr he it ja nl pt tr uk",
    "sv" to "de en es fr it",
    "th" to "en fr",
    "tr" to "ar de en es fr it pt ro ru",
    "uk" to "en es fr it ru",
    "vi" to "en fr",
    "zh" to "en es fr",
).mapValues { it.value.split(" ").toSet() }

/** The languages the second box may offer for [src], in the usual list order. */
fun targetsFor(src: Lang): List<Lang> {
    val ok = CONTEXT_PAIRS[src.code] ?: return LANGS.filter { it != src }
    return LANGS.filter { it.code in ok }
}

/** true when Reverso Context has this direction. */
fun pairOk(src: Lang, trg: Lang): Boolean = src != trg && trg.code in (CONTEXT_PAIRS[src.code] ?: LANGS.map { it.code }.toSet())

/** A target that works with [l]: English if possible (Spanish for English itself), otherwise the first one on offer. */
fun defaultPartner(l: Lang): Lang {
    val options = targetsFor(l)
    val preferred = if (l.code == "en") "es" else "en"
    return options.firstOrNull { it.code == preferred } ?: options.first()
}

/**
 * The target to use after the first box changed to [src]. Keeps [wanted] when it still works. If the user picked
 * the language that [wanted] already was, the two swap (when the old source works as a target). Otherwise a default.
 */
fun targetAfterSrcChange(src: Lang, wanted: Lang, previousSrc: Lang): Lang = when {
    pairOk(src, wanted) -> wanted
    wanted == src && pairOk(src, previousSrc) -> previousSrc
    else -> defaultPartner(src)
}

/** Restores a language pair. It always is a pair that Reverso Context has. */
fun langPair(srcCode: String, trgCode: String): Pair<Lang, Lang> {
    val s = LANGS.firstOrNull { it.code == srcCode } ?: LANGS.first { it.code == "en" }
    val t = LANGS.firstOrNull { it.code == trgCode } ?: LANGS.first { it.code == "es" }
    return if (pairOk(s, t)) Pair(s, t) else Pair(s, defaultPartner(s))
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
