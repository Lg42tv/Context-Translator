package app.contexttranslator

import android.app.Application
import android.content.Context
import android.os.Build

/** Only here so that the Application's own strings (errors, toasts) follow the language chosen in Settings; it also starts the in-app log. */
class App : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocale.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        AppUa.appContext = this
        val prefs = Prefs(this)
        AppLog.enabled = prefs.logEnabled
        AppLog.detailed = prefs.logDetailed
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) {
            "?"
        }
        AppLog.add(AppLog.APP, 'I', "app started, version $version, Android ${Build.VERSION.SDK_INT}")
    }
}
