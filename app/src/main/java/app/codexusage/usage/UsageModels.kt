package app.codexusage.usage

import kotlinx.serialization.Serializable

/**
 * Normalized copy of one successful usage response. Only values reported by the backend are stored;
 * missing values stay null and are never filled with estimates.
 */
@Serializable
data class UsageSnapshot(
    val fetchedAtEpochMs: Long,
    val planType: String? = null,
    /** The main Codex allowance (`rate_limit`). Null when the backend omitted it. */
    val main: LimitGroup? = null,
    /** Entries of `additional_rate_limits`. */
    val additional: List<LimitGroup> = emptyList(),
    val credits: Credits? = null,
    val spendControl: SpendControl? = null,
    /** `rate_limit_reached_type.type`, e.g. `rate_limit_reached`. */
    val limitReachedType: String? = null,
    val resetCreditsAvailable: Int? = null,
)

@Serializable
data class LimitGroup(
    /** `codex` for the main allowance, otherwise `metered_feature`. */
    val id: String,
    /** `limit_name` for additional limits. */
    val name: String? = null,
    /** Whether a `rate_limit` object was present at all. */
    val reported: Boolean,
    val allowed: Boolean? = null,
    val limitReached: Boolean? = null,
    val windows: List<UsageWindow> = emptyList(),
)

@Serializable
data class UsageWindow(
    /** JSON key the window came from, e.g. `primary_window`. Never used to infer duration. */
    val source: String,
    /** Percentage consumed, 0–100, as reported. Null if missing or invalid. */
    val usedPercent: Double? = null,
    /** Duration of the window in seconds. Null if missing or non-positive. */
    val windowSeconds: Long? = null,
    /** Absolute reset time, epoch seconds. From `reset_at`, else derived from `reset_after_seconds`. */
    val resetAtEpochSec: Long? = null,
) {
    val kind: WindowKind get() = WindowKind.classify(windowSeconds)

    /** Remaining percentage (100 − used), clamped to 0–100. Null if usage is unknown. */
    val remainingPercent: Double? get() = usedPercent?.let { (100.0 - it).coerceIn(0.0, 100.0) }
}

@Serializable
data class Credits(val hasCredits: Boolean? = null, val unlimited: Boolean? = null, val balance: String? = null)

@Serializable
data class SpendControl(
    val reached: Boolean? = null,
    val remainingPercent: Double? = null,
    val resetAtEpochSec: Long? = null,
    val unit: String? = null,
)

/** Semantic classification of a usage window, based solely on its reported duration. */
enum class WindowKind {
    FIVE_HOUR, DAILY, WEEKLY, MONTHLY, OTHER, UNKNOWN;

    companion object {
        private const val HOUR = 3600L
        private const val DAY = 24 * HOUR

        fun classify(seconds: Long?): WindowKind = when {
            seconds == null || seconds <= 0 -> UNKNOWN
            seconds in (4 * HOUR + HOUR / 2)..(5 * HOUR + HOUR / 2) -> FIVE_HOUR
            seconds in (23 * HOUR)..(25 * HOUR) -> DAILY
            seconds in (6 * DAY + 12 * HOUR)..(7 * DAY + 12 * HOUR) -> WEEKLY
            seconds in (28 * DAY)..(31 * DAY) -> MONTHLY
            else -> OTHER
        }
    }
}
