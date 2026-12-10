package app.codexusage.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.codexusage.R
import app.codexusage.ui.MainActivity
import app.codexusage.usage.WindowKind

/** Posts local notifications. Nothing is sent anywhere; alerts are only shown on this device. */
class UsageNotifier(private val context: Context) : AlertSink {

    fun createChannels() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_USAGE, context.getString(R.string.channel_usage), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = context.getString(R.string.channel_usage_description) },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ACCOUNT, context.getString(R.string.channel_account), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = context.getString(R.string.channel_account_description) },
        )
    }

    fun canPost(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    override fun post(alerts: List<UsageAlert>) {
        if (!canPost()) return
        val manager = NotificationManagerCompat.from(context)
        for (alert in alerts) {
            val (id, channel, title, text) = content(alert)
            val notification = NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .build()
            try {
                manager.notify(id, notification)
            } catch (_: SecurityException) {
                return
            }
        }
    }

    private data class Content(val id: Int, val channel: String, val title: String, val text: String)

    private fun windowName(kind: WindowKind) = context.getString(
        if (kind == WindowKind.FIVE_HOUR) R.string.window_five_hour else R.string.window_weekly,
    )

    private fun content(alert: UsageAlert): Content = when (alert) {
        is UsageAlert.Low -> Content(
            idFor(alert.kind, 1), CHANNEL_USAGE,
            context.getString(R.string.notif_low_title, windowName(alert.kind)),
            context.getString(R.string.notif_low_text, alert.remainingPercent),
        )
        is UsageAlert.Exhausted -> Content(
            idFor(alert.kind, 3), CHANNEL_USAGE,
            context.getString(R.string.notif_exhausted_title, windowName(alert.kind)),
            context.getString(R.string.notif_exhausted_text),
        )
        is UsageAlert.Reset -> Content(
            idFor(alert.kind, 2), CHANNEL_USAGE,
            context.getString(R.string.notif_reset_title, windowName(alert.kind)),
            context.getString(R.string.notif_reset_text),
        )
        UsageAlert.AuthExpired -> Content(
            ID_AUTH, CHANNEL_ACCOUNT,
            context.getString(R.string.notif_auth_title),
            context.getString(R.string.notif_auth_text),
        )
    }

    private fun idFor(kind: WindowKind, type: Int) = 100 + kind.ordinal * 10 + type

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun cancelAll() = NotificationManagerCompat.from(context).cancelAll()

    companion object {
        const val CHANNEL_USAGE = "usage_alerts"
        const val CHANNEL_ACCOUNT = "account_alerts"
        private const val ID_AUTH = 900
    }
}
