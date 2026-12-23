package app.contexttranslator

import android.content.Context
import java.util.Locale

/** The text to show for a failure, in the app's language where the app wrote the message. */
fun Context.errorText(e: Throwable, fallback: String? = null): String =
    if (e is AppException) getString(e.textId, *e.textArgs)
    else e.message ?: fallback ?: getString(R.string.error_generic)

/**
 * The name of a language as shown to the user, in the language of the strings in use
 * (R.string.ui_language). [english] is kept for English and for codes Android does not know.
 * Only for display: Reverso's URLs are built from the English [Lang.name].
 */
fun Context.langLabel(code: String, english: String): String {
    val ui = getString(R.string.ui_language)
    if (ui == "en" || '-' in code) return english
    val name = Locale.forLanguageTag(code).getDisplayLanguage(Locale.forLanguageTag(ui))
    return if (name.isBlank() || name == code) english else name
}

/** A language list sorted by the names shown (English lists keep their order). */
fun Context.sortedByLabel(langs: List<WikiLang>): List<WikiLang> =
    if (getString(R.string.ui_language) == "en") langs
    else langs.sortedBy { langLabel(it.code, it.name).lowercase() }
