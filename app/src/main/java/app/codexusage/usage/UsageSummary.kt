package app.codexusage.usage

import java.time.Duration
import java.time.Instant
import kotlin.math.floor

/** Display state of one limit. The states are deliberately distinct and never conflated. */
sealed interface LimitState {
    /** Usage is known and above zero. */
    data class Available(val window: UsageWindow) : LimitState

    /** The backend reports the allowance as fully used. */
    data class Exhausted(val window: UsageWindow) : LimitState

    /** The backend reported this account's limits, but this window is not part of them. */
    data object NotInPlan : LimitState

    /** No usable data: never synced, field missing, or the response omitted the limit. */
    data object Unavailable : LimitState
}

/** Color/label severity of a remaining percentage. */
enum class UsageLevel {
    GOOD, WARNING, CRITICAL, UNKNOWN;

    companion object {
        /** 51–100 good, 21–50 warning, 0–20 critical, based on the displayed whole percentage. */
        fun of(displayPercent: Int?): UsageLevel = when {
            displayPercent == null -> UNKNOWN
            displayPercent >= 51 -> GOOD
            displayPercent >= 21 -> WARNING
            else -> CRITICAL
        }
    }
}

/** Remaining percentage as displayed: rounded down so remaining allowance is never overstated. */
object PercentFormat {
    fun displayPercent(remaining: Double?): Int? = remaining?.let { floor(it + 1e-9).toInt().coerceIn(0, 100) }

    /** True when some allowance remains but less than one whole percent. */
    fun isBelowOne(remaining: Double?): Boolean = remaining != null && remaining > 0.0 && remaining < 1.0
}

data class UsageSummary(
    val fiveHour: LimitState,
    val weekly: LimitState,
    /** Main-allowance windows that are neither 5-hour nor weekly (e.g. daily or unknown duration). */
    val otherMainWindows: List<UsageWindow>,
    /** A separately measured Dot allowance, only if the backend reports one. */
    val dot: LimitGroup?,
    val additional: List<LimitGroup>,
) {
    companion object {
        val EMPTY = UsageSummary(LimitState.Unavailable, LimitState.Unavailable, emptyList(), null, emptyList())

        fun from(snapshot: UsageSnapshot?): UsageSummary {
            if (snapshot == null) return EMPTY
            val main = snapshot.main
            val fiveHour = stateFor(main, WindowKind.FIVE_HOUR)
            val weekly = stateFor(main, WindowKind.WEEKLY)
            val windows = main?.takeIf { it.reported }?.windows.orEmpty()
            val chosen = listOfNotNull(
                windows.firstOrNull { it.kind == WindowKind.FIVE_HOUR },
                windows.firstOrNull { it.kind == WindowKind.WEEKLY },
            )
            val others = windows.filter { w -> chosen.none { it === w } }
            val dot = snapshot.additional.firstOrNull { DotDetector.isDot(it) && it.windows.any { w -> w.usedPercent != null } }
            return UsageSummary(fiveHour, weekly, others, dot, snapshot.additional.filter { it !== dot })
        }

        fun stateFor(group: LimitGroup?, kind: WindowKind): LimitState {
            if (group == null || !group.reported) return LimitState.Unavailable
            val window = group.windows.firstOrNull { it.kind == kind }
                ?: return if (group.windows.any { it.kind == WindowKind.UNKNOWN }) {
                    // A window without a duration might be this one: we cannot claim it is absent.
                    LimitState.Unavailable
                } else {
                    LimitState.NotInPlan
                }
            return windowState(window)
        }

        fun windowState(window: UsageWindow): LimitState {
            val remaining = window.remainingPercent ?: return LimitState.Unavailable
            return if (remaining <= 0.0) LimitState.Exhausted(window) else LimitState.Available(window)
        }
    }
}

/**
 * Identifies a Dot-specific bucket by its backend identifiers. No such bucket has been observed in
 * the usage response; without one, Dot information is hidden entirely.
 */
object DotDetector {
    fun isDot(group: LimitGroup): Boolean {
        val tokens = listOfNotNull(group.id, group.name)
            .flatMap { it.lowercase().split(Regex("[^a-z0-9]+")) }
        return "dot" in tokens || "dots" in tokens
    }
}

/** Time remaining until a reset, computed from the absolute reset timestamp and the current time. */
sealed interface Countdown {
    data class Remaining(val days: Long, val hours: Long, val minutes: Long) : Countdown
    data object LessThanMinute : Countdown

    /** The reset time has passed locally; the new values are not confirmed by the backend yet. */
    data object Due : Countdown
    data object Unknown : Countdown

    companion object {
        fun between(now: Instant, resetAtEpochSec: Long?): Countdown {
            if (resetAtEpochSec == null) return Unknown
            val reset = Instant.ofEpochSecond(resetAtEpochSec)
            if (!reset.isAfter(now)) return Due
            val d = Duration.between(now, reset)
            if (d < Duration.ofMinutes(1)) return LessThanMinute
            return Remaining(d.toDays(), d.toHours() % 24, d.toMinutes() % 60)
        }
    }
}

/** Data freshness relative to the configured sync interval. */
object Staleness {
    fun isStale(now: Instant, fetchedAtEpochMs: Long?, syncIntervalMinutes: Int): Boolean {
        if (fetchedAtEpochMs == null) return false
        val threshold = Duration.ofMinutes(syncIntervalMinutes.toLong() * 2 + 10)
        return Duration.between(Instant.ofEpochMilli(fetchedAtEpochMs), now) > threshold
    }

    /** True if any displayed window's reset time has passed since the snapshot was taken. */
    fun hasPassedReset(now: Instant, snapshot: UsageSnapshot?): Boolean =
        snapshot?.main?.windows.orEmpty().any { w -> w.resetAtEpochSec?.let { it <= now.epochSecond } == true }
}
