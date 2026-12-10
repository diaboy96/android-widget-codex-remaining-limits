package app.codexusage.sync

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.codexusage.CodexUsageApp
import kotlinx.coroutines.launch

/**
 * Minute tick for countdowns in the widget and the status notification. Uses a non-wakeup,
 * inexact alarm: it never wakes the device and is only delivered while the device is awake, so it
 * costs nothing with the screen off. Ticks only re-render cached data; they never call the API,
 * except to confirm a reset with the backend once a reset time has passed.
 */
object CountdownTicker {
    private const val WINDOW_MS = 15_000L

    fun schedule(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val now = System.currentTimeMillis()
        val next = now - now % 60_000 + 60_000 + 1_000
        alarm.setWindow(AlarmManager.RTC, next, WINDOW_MS, pendingIntent(context))
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(pendingIntent(context))
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, TickReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

class TickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val container = (context.applicationContext as CodexUsageApp).container
        container.scope.launch {
            try {
                container.awaitReady()
                container.onTick()
            } finally {
                pending.finish()
            }
        }
    }
}
