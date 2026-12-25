package app.contexttranslator

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** Shows or hides the three entries of the text selection menu by enabling or disabling their components. */
object MenuEntries {
    fun apply(context: Context, prefs: Prefs) {
        set(context, "app.contexttranslator.ContextMenuAlias", prefs.menuContext)
        set(context, "app.contexttranslator.GooglePopupActivity", prefs.menuTranslation)
        set(context, "app.contexttranslator.WikiPopupActivity", prefs.menuWiki)
    }

    private fun set(context: Context, className: String, on: Boolean) {
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        try {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, className), state, PackageManager.DONT_KILL_APP,
            )
        } catch (e: Exception) {
            // the entry just keeps its old state
        }
    }
}
