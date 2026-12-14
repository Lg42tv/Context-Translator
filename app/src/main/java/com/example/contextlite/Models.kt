package com.example.contextlite

data class Lang(val code: String, val name: String) {
    /** Reverso uses lowercase English names in URLs, e.g. english-german. */
    val slug: String get() = name.lowercase()
}

/** A piece of text; bold = the word that was searched (<em> on the site). */
data class Segment(val text: String, val bold: Boolean)

/** Part-of-speech filter button above the translations (Noun, Verb, Adjective...). */
data class PosFilter(val index: Int, val key: String, val label: String)

data class Translation(val term: String, val article: String?, val posIndex: Int?)

data class Example(val src: List<Segment>, val trg: List<Segment>)

data class Expression(val phrase: String, val translation: String, val example: String?)

data class SearchResult(
    val ipa: String? = null,
    val posFilters: List<PosFilter> = emptyList(),
    val translations: List<Translation> = emptyList(),
    val examples: List<Example> = emptyList(),
    val expressions: List<Expression> = emptyList(),
) {
    val isEmpty: Boolean
        get() = translations.isEmpty() && examples.isEmpty() && expressions.isEmpty()
}

val LANGS = listOf(
    Lang("ar", "Arabic"), Lang("ca", "Catalan"), Lang("zh", "Chinese"), Lang("da", "Danish"),
    Lang("nl", "Dutch"), Lang("en", "English"), Lang("fr", "French"), Lang("de", "German"),
    Lang("he", "Hebrew"), Lang("it", "Italian"), Lang("ja", "Japanese"), Lang("ko", "Korean"),
    Lang("pl", "Polish"), Lang("pt", "Portuguese"), Lang("ro", "Romanian"), Lang("ru", "Russian"),
    Lang("es", "Spanish"), Lang("sv", "Swedish"), Lang("th", "Thai"), Lang("tr", "Turkish"),
    Lang("uk", "Ukrainian"), Lang("vi", "Vietnamese"),
)
