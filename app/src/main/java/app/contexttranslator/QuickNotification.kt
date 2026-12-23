package app.contexttranslator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * The optional persistent notification (Settings > Notification). Pressing it opens the same popup as the
 * Quick Settings tile. If the user dismisses it, [NotificationReceiver] posts it again.
 */
object QuickNotification {
    /** Runtime permission on Android 13+; asked for only when the user switches the notification on. */
    const val PERMISSION = "android.permission.POST_NOTIFICATIONS"

    private const val CHANNEL = "quick_translate"
    private const val ID = 1

    /** The runtime permission (always true below Android 13). */
    fun permissionGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** The app may post: permission granted and notifications not switched off for the app in the system. */
    fun allowed(context: Context): Boolean =
        permissionGranted(context) &&
            (context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() ?: true)

    /** Opens the app's notification settings in the system (fallback when the app cannot post). */
    fun openSystemSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (e2: Exception) {
                // no settings screen to open
            }
        }
    }

    /** Shows the notification when it is switched on (and allowed), removes it otherwise. */
    fun apply(context: Context, prefs: Prefs) {
        if (prefs.notificationEnabled && allowed(context)) show(context) else cancel(context)
    }

    private fun cancel(context: Context) {
        try {
            context.getSystemService(NotificationManager::class.java)?.cancel(ID)
        } catch (e: Exception) {
            // nothing to remove
        }
    }

    private fun show(context: Context) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            // The receiver gets the plain system context, so the chosen app language is applied here.
            val text = AppLocale.wrap(context)
            val channel = NotificationChannel(
                CHANNEL, text.getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW,
            )
            channel.setShowBadge(false)
            nm.createNotificationChannel(channel)

            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, PopupActivity::class.java)
                    .putExtra(EXTRA_QUICK, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val dismissed = PendingIntent.getBroadcast(
                context, 1, Intent(context, NotificationReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_tile)
                .setContentTitle(text.getString(R.string.tile_label))
                .setContentText(text.getString(R.string.notification_text))
                .setContentIntent(open)
                .setDeleteIntent(dismissed)
                .setOngoing(true)
                .setShowWhen(false)
                .build()
            nm.notify(ID, n)
        } catch (e: Exception) {
            // no permission or the system refused: the notification simply is not shown
        }
    }
}

/** Runs when the notification is dismissed and posts it again (while the setting is on). */
class NotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        QuickNotification.apply(context, Prefs(context))
    }
}
