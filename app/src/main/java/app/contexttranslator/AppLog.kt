package app.contexttranslator

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** One line of the in-app log: when, which tab it belongs to ([AppLog] tags), a level (I info, W warning, E error, D detail) and the text. */
class LogEntry(val time: Long, val tab: String, val level: Char, val text: String)

/**
 * The app's log (Settings > Log). Kept **in memory only**: it is gone when the app process ends or when the log is turned
 * off. [add] does nothing while [enabled] is false. Log texts are written in English on purpose (they are technical and are
 * meant to be sent to the developer). The searched text and the text found in pictures are only recorded when [detailed]
 * is on (see [quote]); cookie values and picture data are never recorded.
 */
object AppLog {
    const val APP = "App"
    const val CONTEXT = "Context"
    const val TRANSLATION = "Translation"
    const val WIKI = "Wikipedia"
    const val IMAGES = "Images"
    const val POPUP = "Popup"
    val TABS = listOf(APP, CONTEXT, TRANSLATION, WIKI, IMAGES, POPUP)

    private const val MAX_ENTRIES = 1000
    private const val MAX_TEXT = 60_000
    private const val MAX_TOTAL_CHARS = 1_500_000

    @Volatile var enabled = false
    @Volatile var detailed = false

    private val lock = Any()
    private val items = ArrayDeque<LogEntry>()
    private var total = 0

    /** Goes up (on the main thread) after entries were added or cleared, so a screen showing the log can refresh. */
    var version by mutableIntStateOf(0)
        private set

    private val main = Handler(Looper.getMainLooper())
    private val pending = AtomicBoolean(false)

    private fun bump() {
        if (pending.compareAndSet(false, true)) {
            main.post {
                pending.set(false)
                version++
            }
        }
    }

    fun add(tab: String, level: Char, text: String) {
        if (!enabled) return
        val t = if (text.length > MAX_TEXT) text.take(MAX_TEXT) + "…" else text
        synchronized(lock) {
            items.addLast(LogEntry(System.currentTimeMillis(), tab, level, t))
            total += t.length
            while (items.size > MAX_ENTRIES || (total > MAX_TOTAL_CHARS && items.size > 1)) {
                total -= items.pollFirst()?.text?.length ?: 0
            }
        }
        bump()
    }

    fun snapshot(): List<LogEntry> = synchronized(lock) { items.toList() }

    fun clear() {
        synchronized(lock) {
            items.clear()
            total = 0
        }
        bump()
    }

    /** The searched text: its first 80 characters in quotes with the detailed log, else only how long it is. */
    fun quote(text: String): String = if (detailed) "\"${text.take(80)}\"" else "${text.length} chars"

    /** A short English description of a failure. The text of a check page's address is cut before its query. */
    fun describe(e: Throwable): String {
        // Fixed names: the release build renames classes, so simpleName would read like "Y0".
        val name = when (e) {
            is ChallengeException -> "ChallengeException"
            is BlockedException -> "BlockedException"
            is AppException -> "AppException"
            is ImageFailure -> "ImageFailure"
            else -> e.javaClass.simpleName
        }
        val sb = StringBuilder(name)
        if (e is ImageFailure) {
            sb.append(": ").append(e.message)
        } else if (e is AppException) {
            sb.append(" (").append(e.textArgs.joinToString()).append(')')
            if (e is ChallengeException) sb.append(" check page ").append(e.url.substringBefore('?'))
        } else {
            e.message?.let { sb.append(": ").append(it) }
        }
        return sb.toString()
    }

    fun tabForSite(site: String): String = if (site == GoogleTranslate.SITE) TRANSLATION else CONTEXT

    fun line(e: LogEntry, f: SimpleDateFormat): String = "${f.format(Date(e.time))} ${e.level} [${e.tab}] ${e.text}"

    fun formatter(): SimpleDateFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun asText(entries: List<LogEntry>): String {
        val f = formatter()
        return entries.joinToString("\n") { line(it, f) }
    }
}
