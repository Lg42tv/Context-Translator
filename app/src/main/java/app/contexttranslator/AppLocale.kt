package app.contexttranslator

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

/**
 * A language the app itself can be shown in. [code] is the suffix of its resource folder
 * (`values-<code>`, English is the default `values`); [label] is its own name and is never translated.
 */
class UiLang(val code: String, val label: String)

/**
 * Every app language, English first. Adding a language: add it here, add `res/values-<code>/strings.xml`
 * with every string, and set `ui_language` in that file to the same code.
 */
val UI_LANGUAGES = listOf(
    UiLang("en", "English"),
    UiLang("ar", "العربية"),
    UiLang("de", "Deutsch"),
    UiLang("es", "Español"),
    UiLang("fr", "Français"),
    UiLang("pt", "Português"),
    UiLang("ru", "Русский"),
)

/**
 * The app language chosen in Settings (an empty code means: follow the system language).
 * Works on every supported Android version without AppCompat: each Activity, the Application and the
 * Quick Settings tile wrap their base context with [wrap].
 */
object AppLocale {
    /** [base] with the chosen language applied; [base] itself when the system language is used. */
    fun wrap(base: Context): Context {
        val code = Prefs(base).uiLanguage
        if (code.isEmpty()) return base
        val config = Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(code))
        return base.createConfigurationContext(config)
    }

    /** Makes the strings read through the Application (errors, toasts) follow the language now saved. */
    @Suppress("DEPRECATION")
    fun refresh(app: Application) {
        val code = Prefs(app).uiLanguage
        val res = app.resources
        val config = Configuration(res.configuration)
        if (code.isEmpty()) {
            config.setLocales(Resources.getSystem().configuration.locales)
        } else {
            config.setLocale(Locale.forLanguageTag(code))
        }
        res.updateConfiguration(config, res.displayMetrics)
    }
}
