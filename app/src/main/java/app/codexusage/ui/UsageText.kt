package app.codexusage.ui

import android.content.Context
import android.text.format.DateFormat
import app.codexusage.R
import app.codexusage.data.SyncErrorCode
import app.codexusage.usage.Countdown
import app.codexusage.usage.PlanNames
import app.codexusage.usage.WindowKind
import app.codexusage.widget.LimitKind
import app.codexusage.widget.LimitRow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Localized text for usage values. Shared by the app UI and the widget. */
object UsageText {

    fun windowLabel(context: Context, kind: WindowKind, windowSeconds: Long?): String = when (kind) {
        WindowKind.FIVE_HOUR -> context.getString(R.string.window_five_hour)
        WindowKind.WEEKLY -> context.getString(R.string.window_weekly)
        WindowKind.DAILY -> context.getString(R.string.window_daily)
        WindowKind.MONTHLY -> context.getString(R.string.window_monthly)
        WindowKind.OTHER -> customWindow(context, windowSeconds)
        WindowKind.UNKNOWN -> context.getString(R.string.window_unknown)
    }

    fun shortWindowLabel(context: Context, kind: WindowKind, windowSeconds: Long?): String = when (kind) {
        WindowKind.FIVE_HOUR -> context.getString(R.string.window_short_five_hour)
        WindowKind.WEEKLY -> context.getString(R.string.window_short_weekly)
        else -> windowLabel(context, kind, windowSeconds)
    }

    private fun customWindow(context: Context, seconds: Long?): String {
        if (seconds == null) return context.getString(R.string.window_unknown)
        val hours = seconds / 3600
        return if (hours >= 48 && hours % 24 == 0L) {
            context.resources.getQuantityString(R.plurals.window_days, (hours / 24).toInt(), (hours / 24).toInt())
        } else {
            val h = hours.coerceAtLeast(1).toInt()
            context.resources.getQuantityString(R.plurals.window_hours, h, h)
        }
    }

    fun rowLabel(context: Context, row: LimitRow, short: Boolean = false): String {
        val window = if (short) shortWindowLabel(context, row.windowKind, row.windowSeconds) else windowLabel(context, row.windowKind, row.windowSeconds)
        return when {
            row.name == null -> window
            row.windowKind == WindowKind.UNKNOWN -> displayName(row.name)
            else -> context.getString(R.string.bucket_with_window, displayName(row.name), window)
        }
    }

    /** Readable bucket name: backend names like `codex_other` become `Codex other`. */
    fun displayName(raw: String): String =
        if (raw.any { it.isUpperCase() } || raw.contains('-') || raw.contains('.')) raw
        else raw.replace('_', ' ').replaceFirstChar { it.titlecase(Locale.getDefault()) }

    fun value(context: Context, row: LimitRow): String = when (row.kind) {
        LimitKind.AVAILABLE -> if (row.belowOne) context.getString(R.string.percent_below_one)
        else context.getString(R.string.percent_value, row.percent ?: 0)
        LimitKind.EXHAUSTED -> context.getString(R.string.percent_value, 0)
        LimitKind.NOT_IN_PLAN -> context.getString(R.string.status_not_in_plan)
        LimitKind.UNAVAILABLE -> context.getString(R.string.status_unavailable)
    }

    /** Status word so meaning never depends on color alone. Null when the percentage says enough. */
    fun levelWord(context: Context, row: LimitRow): String? = when {
        row.kind == LimitKind.EXHAUSTED -> context.getString(R.string.status_exhausted)
        row.kind == LimitKind.AVAILABLE && row.level == app.codexusage.usage.UsageLevel.CRITICAL -> context.getString(R.string.level_low)
        else -> null
    }

    fun duration(context: Context, c: Countdown.Remaining, compact: Boolean = false): String = when {
        c.days > 0 && compact -> if (c.hours == 0L) context.getString(R.string.duration_days, c.days)
        else context.getString(R.string.duration_days_hours, c.days, c.hours)
        c.days > 0 -> context.getString(R.string.duration_days_hours_minutes, c.days, c.hours, c.minutes)
        c.hours > 0 && c.minutes == 0L -> context.getString(R.string.duration_hours, c.hours)
        c.hours > 0 -> context.getString(R.string.duration_hours_minutes, c.hours, c.minutes)
        else -> context.getString(R.string.duration_minutes, c.minutes)
    }

    /** Fully spelled-out duration for screen readers ("2 hours 34 minutes"). */
    fun spokenDuration(context: Context, c: Countdown.Remaining): String {
        val r = context.resources
        val parts = buildList {
            if (c.days > 0) add(r.getQuantityString(R.plurals.spoken_days, c.days.toInt(), c.days.toInt()))
            if (c.hours > 0) add(r.getQuantityString(R.plurals.spoken_hours, c.hours.toInt(), c.hours.toInt()))
            if (c.days == 0L && c.minutes > 0) add(r.getQuantityString(R.plurals.spoken_minutes, c.minutes.toInt(), c.minutes.toInt()))
        }
        return parts.joinToString(" ")
    }

    private fun spokenCountdown(context: Context, countdown: Countdown): String =
        if (countdown is Countdown.Remaining) context.getString(R.string.reset_in, spokenDuration(context, countdown))
        else countdown(context, countdown)

    /** Short countdown for narrow widget columns ("↻ 1 h 56 min"); the reset time passing is still explicit. */
    fun shortCountdown(context: Context, countdown: Countdown): String = when (countdown) {
        is Countdown.Remaining -> context.getString(R.string.reset_in_short, duration(context, countdown, compact = true))
        Countdown.LessThanMinute -> context.getString(R.string.reset_in_short, context.getString(R.string.duration_less_than_minute))
        else -> countdown(context, countdown)
    }

    fun countdown(context: Context, countdown: Countdown): String = when (countdown) {
        is Countdown.Remaining -> context.getString(R.string.reset_in, duration(context, countdown))
        Countdown.LessThanMinute -> context.getString(R.string.reset_in, context.getString(R.string.duration_less_than_minute))
        Countdown.Due -> context.getString(R.string.reset_pending)
        Countdown.Unknown -> context.getString(R.string.reset_unknown)
    }

    fun resetDateTime(context: Context, epochSec: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(locale(context)).withZone(zone).format(Instant.ofEpochSecond(epochSec))

    fun time(context: Context, epochMs: Long, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        val instant = Instant.ofEpochMilli(epochMs)
        val sameDay = instant.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate()
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
        val timeText = DateTimeFormatter.ofPattern(pattern, locale(context)).withZone(zone).format(instant)
        if (sameDay) return timeText
        val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale(context)).withZone(zone).format(instant)
        return "$date $timeText"
    }

    fun plan(context: Context, raw: String?): String = PlanNames.displayName(raw) ?: context.getString(R.string.plan_unknown)

    fun error(context: Context, code: SyncErrorCode, httpStatus: Int? = null): String = when (code) {
        SyncErrorCode.OFFLINE -> context.getString(R.string.error_offline)
        SyncErrorCode.TIMEOUT -> context.getString(R.string.error_timeout)
        SyncErrorCode.TLS -> context.getString(R.string.error_tls)
        SyncErrorCode.UNAUTHORIZED, SyncErrorCode.SESSION_EXPIRED -> context.getString(R.string.error_session_expired)
        SyncErrorCode.FORBIDDEN -> context.getString(R.string.error_forbidden)
        SyncErrorCode.NOT_FOUND -> context.getString(R.string.error_not_found)
        SyncErrorCode.RATE_LIMITED -> context.getString(R.string.error_rate_limited)
        SyncErrorCode.SERVER -> context.getString(R.string.error_server, httpStatus ?: 500)
        SyncErrorCode.HTTP -> context.getString(R.string.error_http, httpStatus ?: 0)
        SyncErrorCode.INVALID_RESPONSE -> context.getString(R.string.error_schema)
        SyncErrorCode.SECURE_STORAGE -> context.getString(R.string.error_secure_storage)
        SyncErrorCode.NOT_SIGNED_IN -> context.getString(R.string.error_not_signed_in)
        SyncErrorCode.BLOCKED -> context.getString(R.string.error_blocked)
        SyncErrorCode.UNKNOWN, SyncErrorCode.BUSY -> context.getString(R.string.error_unknown)
    }

    fun shortError(context: Context, code: SyncErrorCode): String = when (code) {
        SyncErrorCode.OFFLINE, SyncErrorCode.TIMEOUT, SyncErrorCode.TLS -> context.getString(R.string.state_offline)
        SyncErrorCode.SESSION_EXPIRED, SyncErrorCode.UNAUTHORIZED, SyncErrorCode.NOT_SIGNED_IN, SyncErrorCode.SECURE_STORAGE ->
            context.getString(R.string.state_signed_out_short)
        else -> context.getString(R.string.state_update_failed)
    }

    private fun locale(context: Context): Locale = context.resources.configuration.locales[0]

    fun rowDescription(context: Context, row: LimitRow): String {
        val parts = mutableListOf(rowLabel(context, row))
        parts += when (row.kind) {
            LimitKind.AVAILABLE, LimitKind.EXHAUSTED -> context.getString(R.string.cd_remaining, value(context, row))
            else -> value(context, row)
        }
        levelWord(context, row)?.let { parts += it }
        if (row.kind == LimitKind.AVAILABLE || row.kind == LimitKind.EXHAUSTED) parts += spokenCountdown(context, row.countdown)
        return parts.joinToString(", ")
    }
}
