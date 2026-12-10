package app.codexusage.notify

import app.codexusage.data.AppSettings
import app.codexusage.data.NotificationState
import app.codexusage.usage.PercentFormat
import app.codexusage.usage.UsageSnapshot
import app.codexusage.usage.UsageWindow
import app.codexusage.usage.WindowKind

sealed interface UsageAlert {
    data class Low(val kind: WindowKind, val remainingPercent: Int, val threshold: Int) : UsageAlert
    data class Exhausted(val kind: WindowKind) : UsageAlert
    data class Reset(val kind: WindowKind) : UsageAlert
    data object AuthExpired : UsageAlert
}

/**
 * Decides which alerts a new snapshot warrants. Each threshold fires at most once per window
 * period (identified by its reset timestamp), and only the most severe newly crossed threshold
 * produces a notification, so a big jump never causes a burst of alerts.
 */
object ThresholdEvaluator {
    private val TRACKED = listOf(WindowKind.FIVE_HOUR, WindowKind.WEEKLY)
    private const val RESET_SLACK_SEC = 60

    fun evaluate(
        previous: UsageSnapshot?,
        current: UsageSnapshot,
        settings: AppSettings,
        state: NotificationState,
    ): Pair<List<UsageAlert>, NotificationState> {
        val alerts = mutableListOf<UsageAlert>()
        val sent = mutableMapOf<String, Set<Int>>()
        val resets = state.notifiedResets.toMutableMap()
        for (kind in TRACKED) {
            val window = current.window(kind) ?: continue
            val remaining = window.remainingPercent ?: continue
            val display = PercentFormat.displayPercent(remaining) ?: continue
            val key = periodKey(kind, window.resetAtEpochSec, state.sentThresholds.keys)
            val already = state.sentThresholds[key].orEmpty()
            val crossed = settings.thresholds.filter { display <= it }.toSet()
            sent[key] = already + crossed
            val enabled = settings.notificationsEnabled && when (kind) {
                WindowKind.FIVE_HOUR -> settings.notifyFiveHour
                else -> settings.notifyWeekly
            }
            val newly = crossed - already
            if (enabled && newly.isNotEmpty()) {
                val worst = newly.min()
                alerts += if (remaining <= 0.0) UsageAlert.Exhausted(kind) else UsageAlert.Low(kind, display, worst)
            }
            // Reset alerts are independent of the low-usage alerts and fire once per new period.
            val before = previous?.window(kind)
            if (before != null && isConfirmedReset(before, window)) {
                val period = window.resetAtEpochSec ?: 0
                val announced = resets[kind.name]
                if (announced == null || kotlin.math.abs(announced - period) > RESET_SLACK_SEC) {
                    if (settings.notifyReset) alerts += UsageAlert.Reset(kind)
                    resets[kind.name] = period
                }
            }
        }
        return alerts to state.copy(sentThresholds = sent, notifiedResets = resets)
    }

    /**
     * Identifies a window period. A reset time derived from `reset_after_seconds` shifts by a few
     * seconds between fetches, so an existing key within [RESET_SLACK_SEC] is reused.
     */
    fun periodKey(kind: WindowKind, resetAt: Long?, existing: Collection<String>): String {
        if (resetAt == null) return "${kind.name}@none"
        val prefix = "${kind.name}@"
        val match = existing.firstOrNull { key ->
            key.startsWith(prefix) && key.removePrefix(prefix).toLongOrNull()?.let { kotlin.math.abs(it - resetAt) <= RESET_SLACK_SEC } == true
        }
        return match ?: "$prefix$resetAt"
    }

    /** A reset is reported only when the backend shows a later window period with lower usage. */
    fun isConfirmedReset(before: UsageWindow, after: UsageWindow): Boolean {
        val b = before.resetAtEpochSec ?: return false
        val a = after.resetAtEpochSec ?: return false
        val usedBefore = before.usedPercent ?: return false
        val usedAfter = after.usedPercent ?: return false
        return a > b + RESET_SLACK_SEC && usedAfter < usedBefore
    }

    private fun UsageSnapshot.window(kind: WindowKind): UsageWindow? =
        main?.takeIf { it.reported }?.windows?.firstOrNull { it.kind == kind }
}
