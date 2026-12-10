package app.codexusage.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.codexusage.CodexUsageApp
import app.codexusage.data.SyncResult
import app.codexusage.data.SyncTrigger
import java.time.Duration

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as CodexUsageApp).container
        container.awaitReady()
        val trigger = runCatching { SyncTrigger.valueOf(inputData.getString(KEY_TRIGGER) ?: "") }
            .getOrDefault(SyncTrigger.PERIODIC)
        return when (val result = container.usageRepository.refresh(trigger)) {
            SyncResult.Success, SyncResult.Skipped -> Result.success()
            is SyncResult.Failed -> when {
                !result.transient -> Result.success()
                result.retryAfter != null -> {
                    // Honor Retry-After instead of WorkManager's own backoff.
                    if (result.retryAfter <= MAX_RETRY_AFTER) {
                        container.syncScheduler.syncNow(SyncTrigger.RETRY, result.retryAfter.plusSeconds(5))
                    }
                    Result.success()
                }
                runAttemptCount + 1 < MAX_ATTEMPTS -> Result.retry()
                else -> Result.success()
            }
        }
    }

    companion object {
        const val KEY_TRIGGER = "trigger"
        private const val MAX_ATTEMPTS = 3
        private val MAX_RETRY_AFTER: Duration = Duration.ofHours(2)
    }
}
