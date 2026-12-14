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

    /** Mirrors the "reset sound" setting; read when a reset alert is posted. */
    @Volatile
    var resetSound: Boolean = true

    fun createChannels() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_USAGE, context.getString(R.string.channel_usage), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = context.getString(R.string.channel_usage_description) },
        )
        // Separate channels because a channel's sound cannot change after creation. System volume
        // and Do Not Disturb are applied by Android to the sound channel as usual.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RESET_SOUND, context.getString(R.string.channel_reset_sound), NotificationManager.IMPORTANCE_DEFAULT)
                .apply {
                    description = context.getString(R.string.channel_reset_description)
                    setSound(
                        android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION),
                        android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RESET_SILENT, context.getString(R.string.channel_reset_silent), NotificationManager.IMPORTANCE_LOW)
                .apply { description = context.getString(R.string.channel_reset_description) },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_STATUS, context.getString(R.string.channel_status), NotificationManager.IMPORTANCE_LOW)
                .apply {
                    description = context.getString(R.string.channel_status_description)
                    setShowBadge(false)
                },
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
            idFor(alert.kind, 2), if (resetSound) CHANNEL_RESET_SOUND else CHANNEL_RESET_SILENT,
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

    /**
     * Shows or updates the optional ongoing status notification. It is a normal notification
     * (no foreground service); the user can still dismiss it, and it is re-posted on the next update.
     */
    fun showStatus(model: app.codexusage.widget.WidgetModel) {
        if (!canPost() || model.status != app.codexusage.widget.WidgetStatus.CONTENT) {
            cancelStatus()
            return
        }
        val views = android.widget.RemoteViews(context.packageName, R.layout.notification_status)
        bindRow(views, model.fiveHour, R.id.five_label, R.id.five_value, R.id.five_bar)
        bindRow(views, model.weekly, R.id.week_label, R.id.week_value, R.id.week_bar)
        val summary = listOf(model.fiveHour, model.weekly).joinToString("  ·  ") { row ->
            app.codexusage.ui.UsageText.shortWindowLabel(context, row.windowKind, row.windowSeconds) + " " +
                app.codexusage.ui.UsageText.value(context, row)
        }
        val collapsed = android.widget.RemoteViews(context.packageName, R.layout.notification_status_compact)
        collapsed.setTextViewText(R.id.status_summary, summary)
        val notification = NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.widget_title))
            .setContentText(summary)
            .setCustomContentView(collapsed)
            .setCustomBigContentView(views)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(ID_STATUS, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun bindRow(views: android.widget.RemoteViews, row: app.codexusage.widget.LimitRow, label: Int, value: Int, bar: Int) {
        val ui = app.codexusage.ui.UsageText
        val numeric = row.kind == app.codexusage.widget.LimitKind.AVAILABLE || row.kind == app.codexusage.widget.LimitKind.EXHAUSTED
        views.setTextViewText(label, ui.windowLabel(context, row.windowKind, row.windowSeconds) +
            if (numeric) "  " + ui.shortCountdown(context, row.countdown) else "")
        views.setTextViewText(value, ui.value(context, row))
        views.setProgressBar(bar, 100, (row.fraction * 100).toInt(), false)
        views.setViewVisibility(bar, if (numeric) android.view.View.VISIBLE else android.view.View.GONE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val color = when (row.level) {
                app.codexusage.usage.UsageLevel.GOOD -> 0xFF2E9E5B.toInt()
                app.codexusage.usage.UsageLevel.WARNING -> 0xFFD98B0B.toInt()
                app.codexusage.usage.UsageLevel.CRITICAL -> 0xFFD9473E.toInt()
                app.codexusage.usage.UsageLevel.UNKNOWN -> 0xFF8A94A3.toInt()
            }
            views.setColorStateList(bar, "setProgressTintList", android.content.res.ColorStateList.valueOf(color))
        }
    }

    fun cancelStatus() = NotificationManagerCompat.from(context).cancel(ID_STATUS)

    fun cancelAll() = NotificationManagerCompat.from(context).cancelAll()

    companion object {
        const val CHANNEL_USAGE = "usage_alerts"
        const val CHANNEL_ACCOUNT = "account_alerts"
        const val CHANNEL_RESET_SOUND = "limit_reset_sound"
        const val CHANNEL_RESET_SILENT = "limit_reset_silent"
        const val CHANNEL_STATUS = "usage_status"
        const val ID_STATUS = 800
        private const val ID_AUTH = 900
    }
}
