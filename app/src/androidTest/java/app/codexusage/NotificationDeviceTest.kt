package app.codexusage

import android.app.NotificationManager
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.codexusage.auth.AccountInfo
import app.codexusage.auth.AuthState
import app.codexusage.data.AppSettings
import app.codexusage.data.CachedState
import app.codexusage.data.SyncStatus
import app.codexusage.notify.UsageAlert
import app.codexusage.notify.UsageNotifier
import app.codexusage.usage.LimitGroup
import app.codexusage.usage.UsageSnapshot
import app.codexusage.usage.UsageWindow
import app.codexusage.usage.WindowKind
import app.codexusage.widget.WidgetPresenter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/** Posts the real notifications on the device and inspects what Android shows. */
@RunWith(AndroidJUnit4::class)
class NotificationDeviceTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val notifier = UsageNotifier(context).apply { createChannels() }

    @After
    fun cleanUp() {
        notifier.cancelStatus()
        manager.cancel(102)
        manager.cancel(122)
    }

    private fun active(id: Int) = manager.activeNotifications.firstOrNull { it.id == id }

    /**
     * Full reset path without waiting for a real reset: two fabricated snapshots (before / after a
     * new window period with lower usage) go through the real ThresholdEvaluator, and the resulting
     * alerts are posted by the real notifier on the sound channel.
     */
    @Test
    fun confirmedResetPostsNotificationWithSound() {
        assumeTrue(notifier.canPost())
        kotlinx.coroutines.runBlocking { (context.applicationContext as CodexUsageApp).container.awaitReady() }
        val t = Instant.now().epochSecond
        fun snap(fiveUsed: Double, fiveReset: Long, weekUsed: Double, weekReset: Long) = UsageSnapshot(
            System.currentTimeMillis(), "plus",
            LimitGroup("codex", null, true, windows = listOf(
                UsageWindow("primary", fiveUsed, 18_000, fiveReset),
                UsageWindow("secondary", weekUsed, 604_800, weekReset),
            )),
        )
        val before = snap(80.0, t, 60.0, t)
        val after = snap(0.0, t + 18_000, 0.0, t + 604_800)
        val settings = AppSettings(notifyReset = true, resetSound = true)
        val (alerts, state) = app.codexusage.notify.ThresholdEvaluator.evaluate(before, after, settings, app.codexusage.data.NotificationState())
        assertEquals(listOf(UsageAlert.Reset(WindowKind.FIVE_HOUR), UsageAlert.Reset(WindowKind.WEEKLY)), alerts)
        // The same confirmed reset is never announced twice.
        assertTrue(app.codexusage.notify.ThresholdEvaluator.evaluate(before, after, settings, state).first.isEmpty())
        notifier.resetSound = true
        notifier.post(alerts)
        kotlinx.coroutines.runBlocking { (context.applicationContext as CodexUsageApp).container.refreshDisplays() }
        Thread.sleep(800)
        for (id in listOf(102, 122)) {
            val posted = active(id)
            assertNotNull("reset notification $id", posted)
            assertEquals(UsageNotifier.CHANNEL_RESET_SOUND, posted!!.notification.channelId)
        }
        assertNotNull(manager.getNotificationChannel(UsageNotifier.CHANNEL_RESET_SOUND).sound)
    }

    @Test
    fun resetChannelsHaveIndependentSound() {
        val sound = manager.getNotificationChannel(UsageNotifier.CHANNEL_RESET_SOUND)
        val silent = manager.getNotificationChannel(UsageNotifier.CHANNEL_RESET_SILENT)
        assertNotNull(sound.sound)
        assertTrue(sound.importance >= NotificationManager.IMPORTANCE_DEFAULT)
        assertTrue(silent.importance <= NotificationManager.IMPORTANCE_LOW)
    }

    @Test
    fun resetNotificationUsesChannelForSoundSetting() {
        assumeTrue(notifier.canPost())
        notifier.resetSound = true
        notifier.post(listOf(UsageAlert.Reset(WindowKind.FIVE_HOUR)))
        Thread.sleep(500)
        val withSound = active(102)
        assertNotNull(withSound)
        assertEquals(UsageNotifier.CHANNEL_RESET_SOUND, withSound!!.notification.channelId)
        manager.cancel(102)
        notifier.resetSound = false
        notifier.post(listOf(UsageAlert.Reset(WindowKind.FIVE_HOUR)))
        Thread.sleep(500)
        assertEquals(UsageNotifier.CHANNEL_RESET_SILENT, active(102)!!.notification.channelId)
    }

    @Test
    fun statusNotificationIsOngoingAndCancellable() {
        assumeTrue(notifier.canPost())
        val now = Instant.ofEpochSecond(1_800_000_000)
        val snapshot = UsageSnapshot(
            now.toEpochMilli(), "plus",
            LimitGroup("codex", null, true, windows = listOf(
                UsageWindow("primary", 40.0, 18_000, now.epochSecond + 9_000),
                UsageWindow("secondary", 10.0, 604_800, now.epochSecond + 300_000),
            )),
        )
        val model = WidgetPresenter.present(
            CachedState(snapshot = snapshot, sync = SyncStatus(lastSuccessEpochMs = now.toEpochMilli())),
            AuthState.SignedIn(AccountInfo(null, "plus", null)), AppSettings(), false, now,
        )
        // The app's own startup re-render cancels the status notification while the setting is off;
        // let it finish first so it does not race with this test.
        kotlinx.coroutines.runBlocking { (context.applicationContext as CodexUsageApp).container.awaitReady() }
        Thread.sleep(3000)
        notifier.showStatus(model)
        Thread.sleep(500)
        val posted = active(UsageNotifier.ID_STATUS)
        assertNotNull(
            "status=${model.status} canPost=${notifier.canPost()} active=${manager.activeNotifications.map { it.id }}",
            posted,
        )
        assertTrue(posted!!.isOngoing)
        assertEquals(UsageNotifier.CHANNEL_STATUS, posted.notification.channelId)
        assertNotNull(posted.notification.contentIntent)
        notifier.cancelStatus()
        Thread.sleep(300)
        assertTrue(active(UsageNotifier.ID_STATUS) == null)
    }
}
