package app.codexusage.sync

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.codexusage.data.SyncTrigger
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Schedules background synchronization with WorkManager. Periodic work survives reboots and
 * process death; Android may defer it under Doze or battery optimization, so the interval is a
 * minimum, not an exact schedule.
 */
class SyncScheduler(private val workManager: WorkManager) {

    private val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun schedulePeriodic(intervalMinutes: Int, replace: Boolean = false) {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(intervalMinutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .setInputData(workDataOf(SyncWorker.KEY_TRIGGER to SyncTrigger.PERIODIC.name))
            .addTag(TAG)
            .build()
        workManager.enqueueUniquePeriodicWork(
            PERIODIC_NAME,
            if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    /** One-off sync, e.g. from the widget button. Duplicate requests collapse into one. */
    fun syncNow(trigger: SyncTrigger, delay: Duration = Duration.ZERO) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            // Manual refreshes run even offline so the user immediately sees the offline state.
            .setConstraints(if (trigger == SyncTrigger.MANUAL) Constraints.NONE else constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .setInitialDelay(delay.toMillis().coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(SyncWorker.KEY_TRIGGER to trigger.name))
            .addTag(TAG)
            .build()
        // Delayed retries have their own name so a pending retry never swallows a manual refresh.
        workManager.enqueueUniqueWork(
            if (trigger == SyncTrigger.RETRY) RETRY_NAME else ONE_TIME_NAME,
            if (trigger == SyncTrigger.RETRY) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun cancelAll() {
        workManager.cancelUniqueWork(PERIODIC_NAME)
        workManager.cancelUniqueWork(ONE_TIME_NAME)
        workManager.cancelUniqueWork(RETRY_NAME)
        workManager.cancelUniqueWork(RENDER_NAME)
    }

    /**
     * Re-renders widgets without network access at [at] so countdowns, "reset due" and "stale"
     * labels stay correct while syncs are deferred (offline, Doze).
     */
    fun scheduleRender(delay: Duration) {
        val request = OneTimeWorkRequestBuilder<WidgetRenderWorker>()
            .setInitialDelay(delay.toMillis().coerceAtLeast(MIN_RENDER_DELAY_MS), TimeUnit.MILLISECONDS)
            .addTag(TAG)
            .build()
        workManager.enqueueUniqueWork(RENDER_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    companion object {
        const val PERIODIC_NAME = "usage-sync-periodic"
        const val ONE_TIME_NAME = "usage-sync-now"
        const val RETRY_NAME = "usage-sync-retry"
        const val RENDER_NAME = "widget-render"
        private const val MIN_RENDER_DELAY_MS = 60_000L
        const val TAG = "usage-sync"
        private const val BACKOFF_SECONDS = 60L
    }
}
