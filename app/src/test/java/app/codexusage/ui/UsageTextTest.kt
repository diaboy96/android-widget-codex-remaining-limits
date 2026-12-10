package app.codexusage.ui

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.codexusage.data.SyncErrorCode
import app.codexusage.usage.Countdown
import app.codexusage.usage.UsageLevel
import app.codexusage.usage.WindowKind
import app.codexusage.widget.LimitKind
import app.codexusage.widget.LimitRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

private fun row(percent: Int?, kind: LimitKind = LimitKind.AVAILABLE, countdown: Countdown = Countdown.Remaining(0, 2, 34)) =
    LimitRow(null, WindowKind.FIVE_HOUR, kind, percent, false, (percent ?: 0) / 100f, UsageLevel.of(percent), countdown, 18_000)

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class UsageTextEnglishTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun formatsValuesAndCountdowns() {
        assertEquals("78%", UsageText.value(context, row(78)))
        assertEquals("Reset in 2h 34m", UsageText.countdown(context, Countdown.Remaining(0, 2, 34)))
        assertEquals("Reset in 3d 12h 5m", UsageText.countdown(context, Countdown.Remaining(3, 12, 5)))
        assertEquals("↻ 3d 12h", UsageText.shortCountdown(context, Countdown.Remaining(3, 12, 5)))
        assertEquals("Reset in 45m", UsageText.countdown(context, Countdown.Remaining(0, 0, 45)))
        assertEquals("Reset in 2h", UsageText.countdown(context, Countdown.Remaining(0, 2, 0)))
        assertEquals("Reset in 4d 0h 9m", UsageText.countdown(context, Countdown.Remaining(4, 0, 9)))
        assertEquals("↻ 4d", UsageText.shortCountdown(context, Countdown.Remaining(4, 0, 9)))
        assertEquals("2 hours 34 minutes", UsageText.spokenDuration(context, Countdown.Remaining(0, 2, 34)))
        assertEquals("1 day 1 hour", UsageText.spokenDuration(context, Countdown.Remaining(1, 1, 5)))
        assertEquals("Reset in <1m", UsageText.countdown(context, Countdown.LessThanMinute))
        assertEquals("Reset due · awaiting update", UsageText.countdown(context, Countdown.Due))
        assertEquals("Not in plan", UsageText.value(context, row(null, LimitKind.NOT_IN_PLAN)))
        assertEquals("Not available", UsageText.value(context, row(null, LimitKind.UNAVAILABLE)))
        assertEquals("Exhausted", UsageText.levelWord(context, row(0, LimitKind.EXHAUSTED)))
        assertEquals("Low", UsageText.levelWord(context, row(12)))
        assertEquals(null, UsageText.levelWord(context, row(60)))
    }

    @Test
    fun labelsWindows() {
        assertEquals("5-hour limit", UsageText.windowLabel(context, WindowKind.FIVE_HOUR, 18_000))
        assertEquals("Weekly limit", UsageText.windowLabel(context, WindowKind.WEEKLY, 604_800))
        assertEquals("3-day limit", UsageText.windowLabel(context, WindowKind.OTHER, 3L * 86_400))
        assertEquals("2-hour limit", UsageText.windowLabel(context, WindowKind.OTHER, 7_200))
        assertEquals("Codex other", UsageText.displayName("codex_other"))
        assertEquals("GPT-5.3-Codex-Spark", UsageText.displayName("GPT-5.3-Codex-Spark"))
        assertEquals("ChatGPT Plus", UsageText.plan(context, "plus"))
        assertEquals("Unknown plan", UsageText.plan(context, null))
    }

    @Test
    fun accessibleDescriptionDoesNotRelyOnColor() {
        val d = UsageText.rowDescription(context, row(12))
        assertTrue(d, d.contains("5-hour limit") && d.contains("12% remaining") && d.contains("Low") && d.contains("Reset in 2 hours 34 minutes"))
    }

    @Test
    fun errorsAreActionable() {
        SyncErrorCode.entries.forEach { assertTrue(UsageText.error(context, it, 500).isNotBlank()) }
        assertEquals("OpenAI service error (HTTP 503). The app will retry later.", UsageText.error(context, SyncErrorCode.SERVER, 503))
    }

    @Test
    fun resetDateUsesLocalZoneAcrossDst() {
        val zone = ZoneId.of("Europe/Prague")
        val winter = ZonedDateTime.of(2025, 12, 10, 18, 30, 0, 0, zone).toEpochSecond()
        val summer = ZonedDateTime.of(2026, 7, 10, 18, 30, 0, 0, zone).toEpochSecond()
        assertTrue(UsageText.resetDateTime(context, winter, zone).contains("6:30"))
        assertTrue(UsageText.resetDateTime(context, summer, zone).contains("6:30"))
        assertTrue(UsageText.resetDateTime(context, winter, ZoneId.of("UTC")).contains("5:30"))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "cs")
class UsageTextCzechTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun formatsCzech() {
        assertEquals("78\u00A0%", UsageText.value(context, row(78)))
        assertEquals("Obnovení za 2\u00A0h 34\u00A0min", UsageText.countdown(context, Countdown.Remaining(0, 2, 34)))
        assertEquals("Obnovení za 3\u00A0d 12\u00A0h 0\u00A0min", UsageText.countdown(context, Countdown.Remaining(3, 12, 0)))
        assertEquals("2 hodiny 34 minut", UsageText.spokenDuration(context, Countdown.Remaining(0, 2, 34)))
        assertEquals("5hodinový limit", UsageText.windowLabel(context, WindowKind.FIVE_HOUR, 18_000))
        assertEquals("Týdenní limit", UsageText.windowLabel(context, WindowKind.WEEKLY, 604_800))
        assertEquals("Chybí připojení k internetu.", UsageText.error(context, SyncErrorCode.OFFLINE))
    }

    @Test
    fun czechDateFormatting() {
        val zone = ZoneId.of("Europe/Prague")
        val t = ZonedDateTime.of(2025, 12, 10, 18, 30, 0, 0, zone).toEpochSecond()
        assertTrue(UsageText.resetDateTime(context, t, zone).contains("18:30"))
    }
}
