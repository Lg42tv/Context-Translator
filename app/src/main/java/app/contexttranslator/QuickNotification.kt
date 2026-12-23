package app.contexttranslator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * The optional persistent notification (Settings > Notification). Pressing it opens the same popup as the
 * Quick Settings tile. If the user dismisses it, [NotificationReceiver] posts it again.
 */
object QuickNotification {
    /** Runtime permission on Android 13+; asked for only when the user switches the notification on. */
    const val PERMISSION = "android.permission.POST_NOTIFICATIONS"

    private const val CHANNEL = "quick_translate"
    private const val ID = 1

    fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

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
            val channel = NotificationChannel(
                CHANNEL, context.getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW,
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
                .setContentTitle(context.getString(R.string.tile_label))
                .setContentText(context.getString(R.string.notification_text))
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
