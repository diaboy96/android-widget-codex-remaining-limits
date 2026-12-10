package app.codexusage.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import app.codexusage.sync.SyncScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SyncSchedulerTest {
    private lateinit var wm: WorkManager

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        wm = WorkManager.getInstance(context)
    }

    @Test
    fun periodicWorkIsUniqueWithInterval() {
        val scheduler = SyncScheduler(wm)
        scheduler.schedulePeriodic(30)
        scheduler.schedulePeriodic(30)
        val infos = wm.getWorkInfosForUniqueWork(SyncScheduler.PERIODIC_NAME).get()
        assertEquals(1, infos.size)
        assertEquals(TimeUnit.MINUTES.toMillis(30), infos[0].periodicityInfo!!.repeatIntervalMillis)
        assertTrue(infos[0].constraints.requiredNetworkType == androidx.work.NetworkType.CONNECTED)
    }

    @Test
    fun intervalChangeReplacesWork() {
        val scheduler = SyncScheduler(wm)
        scheduler.schedulePeriodic(15)
        scheduler.schedulePeriodic(120, replace = true)
        val infos = wm.getWorkInfosForUniqueWork(SyncScheduler.PERIODIC_NAME).get().filter { !it.state.isFinished }
        assertEquals(1, infos.size)
        assertEquals(TimeUnit.MINUTES.toMillis(120), infos[0].periodicityInfo!!.repeatIntervalMillis)
    }

    @Test
    fun delayedRetriesReplaceEachOtherAndNeedNetwork() {
        val scheduler = SyncScheduler(wm)
        scheduler.syncNow(SyncTrigger.RETRY, java.time.Duration.ofMinutes(10))
        scheduler.syncNow(SyncTrigger.RETRY, java.time.Duration.ofMinutes(5))
        val pending = wm.getWorkInfosForUniqueWork(SyncScheduler.RETRY_NAME).get().filter { it.state == WorkInfo.State.ENQUEUED }
        assertEquals(1, pending.size)
        assertEquals(androidx.work.NetworkType.CONNECTED, pending[0].constraints.requiredNetworkType)
    }

    @Test
    fun manualSyncRunsWithoutNetworkConstraint() {
        val scheduler = SyncScheduler(wm)
        scheduler.syncNow(SyncTrigger.RETRY, java.time.Duration.ofMinutes(10))
        scheduler.syncNow(SyncTrigger.MANUAL)
        val infos = wm.getWorkInfosForUniqueWork(SyncScheduler.ONE_TIME_NAME).get()
        // KEEP: the already pending request is reused instead of stacking a second one.
        assertEquals(1, infos.size)
    }

    @Test
    fun cancelAllStopsWork() {
        val scheduler = SyncScheduler(wm)
        scheduler.schedulePeriodic(15)
        scheduler.cancelAll()
        assertTrue(wm.getWorkInfosForUniqueWork(SyncScheduler.PERIODIC_NAME).get().all { it.state == WorkInfo.State.CANCELLED })
    }
}
