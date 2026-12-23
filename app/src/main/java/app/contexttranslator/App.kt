package app.contexttranslator

import android.app.Application
import android.content.Context

/** Only here so that the Application's own strings (errors, toasts) follow the language chosen in Settings. */
class App : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocale.wrap(base))
    }
}
