package app.codexusage.widget

import app.codexusage.auth.AuthState
import app.codexusage.data.AppSettings
import app.codexusage.data.CachedState
import app.codexusage.data.SyncErrorCode
import app.codexusage.usage.Countdown
import app.codexusage.usage.LimitGroup
import app.codexusage.usage.LimitState
import app.codexusage.usage.PercentFormat
import app.codexusage.usage.Staleness
import app.codexusage.usage.UsageLevel
import app.codexusage.usage.UsageSummary
import app.codexusage.usage.UsageWindow
import app.codexusage.usage.WindowKind
import java.time.Instant

enum class WidgetStatus { LOADING, NOT_CONFIGURED, SIGNED_OUT, SESSION_EXPIRED, NO_DATA, CONTENT }

enum class LimitKind { AVAILABLE, EXHAUSTED, NOT_IN_PLAN, UNAVAILABLE }

/** Fully computed, resource-independent presentation of one limit row. */
data class LimitRow(
    /** null for the main 5-hour / weekly rows, otherwise the bucket name. */
    val name: String?,
    val windowKind: WindowKind,
    val kind: LimitKind,
    val percent: Int?,
    val belowOne: Boolean,
    /** 0f..1f fill of the progress bar; 0 when unknown. */
    val fraction: Float,
    val level: UsageLevel,
    val countdown: Countdown,
    val windowSeconds: Long?,
    val resetAtEpochSec: Long? = null,
)

data class WidgetModel(
    val status: WidgetStatus,
    val fiveHour: LimitRow,
    val weekly: LimitRow,
    val extras: List<LimitRow>,
    val updatedAtEpochMs: Long?,
    val planType: String?,
    val syncing: Boolean,
    val stale: Boolean,
    val resetPending: Boolean,
    val error: SyncErrorCode?,
    /** Time the model was computed; relative labels are based on it. */
    val nowEpochMs: Long = 0,
)

object WidgetPresenter {

    fun present(
        cached: CachedState?,
        auth: AuthState,
        settings: AppSettings,
        syncing: Boolean,
        now: Instant,
        includeExtras: Boolean = settings.widgetShowAdditional,
    ): WidgetModel {
        val snapshot = cached?.snapshot
        val summary = UsageSummary.from(snapshot)
        val status = when {
            auth is AuthState.Loading || cached == null -> WidgetStatus.LOADING
            auth is AuthState.NotConfigured -> WidgetStatus.NOT_CONFIGURED
            auth is AuthState.SignedOut -> WidgetStatus.SIGNED_OUT
            auth is AuthState.SessionExpired -> WidgetStatus.SESSION_EXPIRED
            snapshot == null -> WidgetStatus.NO_DATA
            else -> WidgetStatus.CONTENT
        }
        val extras = buildList {
            if (settings.showDot) summary.dot?.let { addAll(groupRows(it, now)) }
            if (includeExtras) {
                summary.otherMainWindows.forEach { add(row(null, it, now)) }
                summary.additional.forEach { addAll(groupRows(it, now)) }
            }
        }
        val plan = snapshot?.planType ?: (auth as? AuthState.SignedIn)?.account?.planType
        return WidgetModel(
            status = status,
            fiveHour = stateRow(summary.fiveHour, WindowKind.FIVE_HOUR, now),
            weekly = stateRow(summary.weekly, WindowKind.WEEKLY, now),
            extras = extras,
            updatedAtEpochMs = cached?.sync?.lastSuccessEpochMs ?: snapshot?.fetchedAtEpochMs,
            planType = plan,
            syncing = syncing,
            stale = Staleness.isStale(now, snapshot?.fetchedAtEpochMs, settings.syncIntervalMinutes),
            resetPending = Staleness.hasPassedReset(now, snapshot),
            error = cached?.sync?.lastError,
            nowEpochMs = now.toEpochMilli(),
        )
    }

    fun groupRows(group: LimitGroup, now: Instant): List<LimitRow> {
        val name = group.name ?: group.id
        if (!group.reported || group.windows.isEmpty()) {
            return listOf(LimitRow(name, WindowKind.UNKNOWN, LimitKind.UNAVAILABLE, null, false, 0f, UsageLevel.UNKNOWN, Countdown.Unknown, null))
        }
        return group.windows.map { row(name, it, now) }
    }

    fun row(name: String?, window: UsageWindow, now: Instant): LimitRow =
        stateRow(UsageSummary.windowState(window), window.kind, now, name)

    fun stateRow(state: LimitState, kind: WindowKind, now: Instant, name: String? = null): LimitRow = when (state) {
        is LimitState.Available -> {
            val remaining = state.window.remainingPercent
            val percent = PercentFormat.displayPercent(remaining)
            LimitRow(
                name, kind, LimitKind.AVAILABLE, percent, PercentFormat.isBelowOne(remaining),
                ((remaining ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f),
                UsageLevel.of(percent), Countdown.between(now, state.window.resetAtEpochSec), state.window.windowSeconds,
                state.window.resetAtEpochSec,
            )
        }
        is LimitState.Exhausted -> LimitRow(
            name, kind, LimitKind.EXHAUSTED, 0, false, 0f, UsageLevel.CRITICAL,
            Countdown.between(now, state.window.resetAtEpochSec), state.window.windowSeconds, state.window.resetAtEpochSec,
        )
        LimitState.NotInPlan -> LimitRow(name, kind, LimitKind.NOT_IN_PLAN, null, false, 0f, UsageLevel.UNKNOWN, Countdown.Unknown, null)
        LimitState.Unavailable -> LimitRow(name, kind, LimitKind.UNAVAILABLE, null, false, 0f, UsageLevel.UNKNOWN, Countdown.Unknown, null)
    }
}
