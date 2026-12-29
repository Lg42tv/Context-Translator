package app.contexttranslator

import android.content.Context

/** Range of the automatic translation delay (the time without typing before the search starts). */
const val AUTO_DELAY_MIN = 200
const val AUTO_DELAY_MAX = 2500
const val AUTO_DELAY_DEFAULT = 800

/** Range of the manual interface size, in percent. */
const val LAYOUT_MIN = 70
const val LAYOUT_MAX = 150
const val LAYOUT_DEFAULT = 100

/** An automatic search enters the history only after its text stayed unchanged this long. */
const val HISTORY_SETTLE_MS = 2000L

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var srcCode: String
        get() = sp.getString("src", "en") ?: "en"
        set(v) {
            sp.edit().putString("src", v).apply()
        }

    var trgCode: String
        get() = sp.getString("trg", "es") ?: "es"
        set(v) {
            sp.edit().putString("trg", v).apply()
        }

    /** Languages of the Wikipedia tab (they start as the same pair as the Context tab). */
    var wikiSrcCode: String
        get() = sp.getString("wiki_src", null) ?: srcCode
        set(v) {
            sp.edit().putString("wiki_src", v).apply()
        }

    var wikiTrgCode: String
        get() = sp.getString("wiki_trg", null) ?: trgCode
        set(v) {
            sp.edit().putString("wiki_trg", v).apply()
        }

    /** Languages of the Google tab (Google's own codes; they start as the Context pair). */
    var googleSrcCode: String
        get() = sp.getString("google_src", null) ?: googleCodeFor(srcCode)
        set(v) {
            sp.edit().putString("google_src", v).apply()
        }

    var googleTrgCode: String
        get() = sp.getString("google_trg", null) ?: googleCodeFor(trgCode)
        set(v) {
            sp.edit().putString("google_trg", v).apply()
        }

    /** The order of the filter chips in the history and favourites lists (engine ids joined by commas; empty = default order). */
    var historyChipOrder: String
        get() = sp.getString("history_chip_order", "") ?: ""
        set(v) {
            sp.edit().putString("history_chip_order", v).apply()
        }

    /** The typed "Custom" target language of the Proton chip, and whether it is the chosen target. */
    var protonCustomText: String
        get() = sp.getString("proton_custom", "") ?: ""
        set(v) {
            sp.edit().putString("proton_custom", v).apply()
        }

    var protonCustomOn: Boolean
        get() = sp.getBoolean("proton_custom_on", false)
        set(v) {
            sp.edit().putBoolean("proton_custom_on", v).apply()
        }

    /** The chip showing in the Translation tab: [SOURCE_GOOGLE] or [SOURCE_PROTON]. */
    var translationSource: String
        get() = sp.getString("translation_source", SOURCE_GOOGLE)?.takeIf { it == SOURCE_PROTON } ?: SOURCE_GOOGLE
        set(v) {
            sp.edit().putString("translation_source", v).apply()
        }

    /** Languages of the Images tab (Google's codes; own pair, independent of the Translation tab; first start = the Translation pair). */
    var imageSrcCode: String
        get() = sp.getString("image_src", null) ?: googleSrcCode
        set(v) {
            sp.edit().putString("image_src", v).apply()
        }

    var imageTrgCode: String
        get() = sp.getString("image_trg", null) ?: googleTrgCode
        set(v) {
            sp.edit().putString("image_trg", v).apply()
        }

    /** "" = follow the system language; otherwise a code from [UI_LANGUAGES] (the language of the app itself) */
    var uiLanguage: String
        get() = (sp.getString("app_language", "") ?: "").takeIf { c -> UI_LANGUAGES.any { it.code == c } } ?: ""
        set(v) {
            sp.edit().putString("app_language", v).apply()
        }

    /** true = Reverso's own voices (default), false = phone text-to-speech */
    var onlineVoice: Boolean
        get() = sp.getBoolean("online_voice", true)
        set(v) {
            sp.edit().putBoolean("online_voice", v).apply()
        }

    /** true (default) = typed text is translated without pressing Search */
    var autoTranslate: Boolean
        get() = sp.getBoolean("auto_translate", true)
        set(v) {
            sp.edit().putBoolean("auto_translate", v).apply()
        }

    var autoDelayMs: Int
        get() = sp.getInt("auto_delay_ms", AUTO_DELAY_DEFAULT).coerceIn(AUTO_DELAY_MIN, AUTO_DELAY_MAX)
        set(v) {
            sp.edit().putInt("auto_delay_ms", v).apply()
        }

    /** true (default) = searches are added to the history and their results are saved with it */
    var historyEnabled: Boolean
        get() = sp.getBoolean("history_enabled", true)
        set(v) {
            sp.edit().putBoolean("history_enabled", v).apply()
        }

    /** false (default) = the in-app log (Settings > Log) records nothing */
    var logEnabled: Boolean
        get() = sp.getBoolean("log_enabled", false)
        set(v) {
            sp.edit().putBoolean("log_enabled", v).apply()
        }

    /** true = the log also records the searched text and full technical details */
    var logDetailed: Boolean
        get() = sp.getBoolean("log_detailed", false)
        set(v) {
            sp.edit().putBoolean("log_detailed", v).apply()
        }

    /** true = the app and the Quick Settings popup reopen on the tab (Context / Translation / Wikipedia) used last; off by default */
    var saveLastState: Boolean
        get() = sp.getBoolean("save_last_state", false)
        set(v) {
            sp.edit().putBoolean("save_last_state", v).apply()
        }

    /** MODE_CONTEXT, MODE_WIKI, MODE_GOOGLE or MODE_IMAGES: the tab used last. Always stored; only read when [saveLastState] is on. */
    var lastMode: String
        get() = sp.getString("last_mode", MODE_CONTEXT)?.takeIf { it == MODE_WIKI || it == MODE_GOOGLE || it == MODE_IMAGES } ?: MODE_CONTEXT
        set(v) {
            sp.edit().putString("last_mode", v).apply()
        }

    /** MODE_CONTEXT (default), MODE_GOOGLE or MODE_IMAGES: the tab to open on when [saveLastState] is off. A saved MODE_WIKI (Wikipedia is no tab any more) reads as Context. */
    var fixedMode: String
        get() = sp.getString("fixed_mode", MODE_CONTEXT)?.takeIf { it == MODE_GOOGLE || it == MODE_IMAGES } ?: MODE_CONTEXT
        set(v) {
            sp.edit().putString("fixed_mode", v).apply()
        }

    /** The order of the tabs (comma separated mode ids): bottom bar, quick popup switch and the list in Settings. */
    var tabOrder: String
        get() = sp.getString("tab_order", null) ?: DEFAULT_TABS.joinToString(",")
        set(v) {
            sp.edit().putString("tab_order", v).apply()
        }

    /** The tab to start on. */
    fun startMode(): String = if (saveLastState) lastMode else fixedMode

    /** Text selection menu entries (shown in other apps' menus); all on by default. */
    var menuContext: Boolean
        get() = sp.getBoolean("menu_context", true)
        set(v) {
            sp.edit().putBoolean("menu_context", v).apply()
        }

    var menuWiki: Boolean
        get() = sp.getBoolean("menu_wiki", true)
        set(v) {
            sp.edit().putBoolean("menu_wiki", v).apply()
        }

    var menuTranslation: Boolean
        get() = sp.getBoolean("menu_translation", true)
        set(v) {
            sp.edit().putBoolean("menu_translation", v).apply()
        }

    /** Which transcriptions are shown and loaded (ids from ALL_TRANSCRIPTIONS). Default: Merriam-Webster only; empty = none. */
    var transcriptions: Set<String>
        get() {
            val raw = sp.getString("transcriptions", null) ?: return setOf(TS_MW)
            return raw.split(",").filter { it in ALL_TRANSCRIPTIONS }.toSet()
        }
        set(v) {
            sp.edit().putString("transcriptions", v.joinToString(",")).apply()
        }

    /** true = a persistent notification opens the Quick Settings popup (off by default; needs the notification permission). */
    var notificationEnabled: Boolean
        get() = sp.getBoolean("notification_enabled", false)
        set(v) {
            sp.edit().putBoolean("notification_enabled", v).apply()
        }

    /** true (default) = the interface uses the system size; false = [layoutPercent] */
    var autoLayout: Boolean
        get() = sp.getBoolean("auto_layout", true)
        set(v) {
            sp.edit().putBoolean("auto_layout", v).apply()
        }

    /** Interface size in percent, used when [autoLayout] is off. */
    var layoutPercent: Int
        get() = sp.getInt("layout_percent", LAYOUT_DEFAULT).coerceIn(LAYOUT_MIN, LAYOUT_MAX)
        set(v) {
            sp.edit().putInt("layout_percent", v).apply()
        }

    /** Factor applied to the interface density: 1 for automatic. */
    fun layoutFactor(): Float = if (autoLayout) 1f else layoutPercent / 100f

    /** THEME_SYSTEM / THEME_LIGHT / THEME_DARK / THEME_BLACK */
    var themeMode: String
        get() {
            val v = sp.getString("theme_mode", THEME_SYSTEM) ?: THEME_SYSTEM
            // "High contrast dark" was replaced by Black.
            return if (v == "dark_hc") THEME_BLACK else v
        }
        set(v) {
            sp.edit().putString("theme_mode", v).apply()
        }

    /** PALETTE_DYNAMIC or one of PALETTES ids */
    var paletteId: String
        get() = sp.getString("palette", PALETTE_DYNAMIC) ?: PALETTE_DYNAMIC
        set(v) {
            sp.edit().putString("palette", v).apply()
        }

    /** ACCENT_US or ACCENT_UK, used for English pronunciation */
    var englishAccent: String
        get() = sp.getString("english_accent", ACCENT_US) ?: ACCENT_US
        set(v) {
            sp.edit().putString("english_accent", v).apply()
        }

    /** The order of the result sections, comma separated ids. */
    var sectionOrder: String
        get() = sp.getString("section_order", null) ?: DEFAULT_SECTIONS.joinToString(",")
        set(v) {
            sp.edit().putString("section_order", v).apply()
        }

    /** Examples and expressions keep their old keys so the saved state carries over. Images start closed. */
    fun isSectionOpen(id: String): Boolean = sp.getBoolean(openKey(id), id != "images")

    fun storeSectionOpen(id: String, open: Boolean) {
        sp.edit().putBoolean(openKey(id), open).apply()
    }

    private fun openKey(id: String): String = when (id) {
        "examples" -> "examples_open"
        "expressions" -> "expressions_open"
        else -> "section_open_$id"
    }
}
