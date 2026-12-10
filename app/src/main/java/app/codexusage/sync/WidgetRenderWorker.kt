package app.codexusage.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.codexusage.CodexUsageApp

/** Re-renders widgets from cached data only; never touches the network. */
class WidgetRenderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as CodexUsageApp).container
        container.awaitReady()
        container.refreshDisplays()
        return Result.success()
    }
}
