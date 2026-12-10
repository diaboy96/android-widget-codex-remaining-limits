package app.codexusage.usage

import app.codexusage.testutil.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageParserTest {
    private val fetchedMs = 1_765_368_000_000L // 2025-12-10T12:00:00Z

    @Test
    fun parsesPlusResponse() {
        val s = UsageParser.parse(Fixtures.read("usage_plus.json"), fetchedMs)
        assertEquals("plus", s.planType)
        val main = s.main!!
        assertTrue(main.reported)
        assertEquals(true, main.allowed)
        assertEquals(2, main.windows.size)
        val five = main.windows.first { it.kind == WindowKind.FIVE_HOUR }
        assertEquals(22.0, five.usedPercent!!, 0.0)
        assertEquals(78.0, five.remainingPercent!!, 0.0)
        assertEquals(1765375200L, five.resetAtEpochSec)
        val weekly = main.windows.first { it.kind == WindowKind.WEEKLY }
        assertEquals(36.0, weekly.remainingPercent!!, 0.0)
        assertEquals(false, s.credits?.hasCredits)
        assertEquals("0", s.credits?.balance)
        assertEquals(0, s.resetCreditsAvailable)
        assertTrue(s.additional.isEmpty())
        assertNull(s.limitReachedType)
    }

    @Test
    fun parsesAdditionalBucketsAndIgnoresUnknownFields() {
        val s = UsageParser.parse(Fixtures.read("usage_pro_additional.json"), fetchedMs)
        assertEquals(2, s.additional.size)
        val spark = s.additional[0]
        assertEquals("codex_bengalfox", spark.id)
        assertEquals("GPT-5.3-Codex-Spark", spark.name)
        assertEquals(listOf(WindowKind.DAILY, WindowKind.WEEKLY), spark.windows.map { it.kind })
        val other = s.additional[1]
        assertEquals("codex_other", other.id)
        assertFalse("null rate_limit means not reported", other.reported)
        assertEquals(54.5, s.main!!.windows[0].remainingPercent!!, 1e-9)
        assertEquals("1250", s.credits?.balance)
        assertEquals(2, s.resetCreditsAvailable)
    }

    @Test
    fun classifiesByDurationNotByPosition() {
        val s = UsageParser.parse(Fixtures.read("usage_swapped_windows.json"), fetchedMs)
        val summary = UsageSummary.from(s)
        val five = summary.fiveHour as LimitState.Available
        assertEquals("secondary_window", five.window.source)
        assertEquals(70.0, five.window.remainingPercent!!, 0.0)
        assertEquals(1765375200L, five.window.resetAtEpochSec) // numeric string accepted
        val weekly = summary.weekly as LimitState.Available
        assertEquals("primary_window", weekly.window.source)
    }

    @Test
    fun weeklyOnlyPlanHasNoFiveHourLimitAndExhaustedWeekly() {
        val s = UsageParser.parse(Fixtures.read("usage_free_weekly_only.json"), fetchedMs)
        val summary = UsageSummary.from(s)
        assertEquals(LimitState.NotInPlan, summary.fiveHour)
        assertTrue(summary.weekly is LimitState.Exhausted)
        assertEquals("rate_limit_reached", s.limitReachedType)
    }

    @Test
    fun missingFieldsStayUnknown() {
        val s = UsageParser.parse(Fixtures.read("usage_missing_fields.json"), fetchedMs)
        val w0 = s.main!!.windows[0]
        assertNull(w0.usedPercent)
        assertNull(w0.resetAtEpochSec)
        assertEquals(WindowKind.FIVE_HOUR, w0.kind)
        val w1 = s.main.windows[1]
        assertEquals(WindowKind.UNKNOWN, w1.kind)
        val summary = UsageSummary.from(s)
        assertEquals(LimitState.Unavailable, summary.fiveHour)
        // A window of unknown duration might be the weekly one, so it is not claimed "not in plan".
        assertEquals(LimitState.Unavailable, summary.weekly)
        assertEquals(1, summary.otherMainWindows.size)
    }

    @Test
    fun rateLimitNullMeansUnavailable() {
        val s = UsageParser.parse(Fixtures.read("usage_spend_control.json"), fetchedMs)
        assertFalse(s.main!!.reported)
        val summary = UsageSummary.from(s)
        assertEquals(LimitState.Unavailable, summary.fiveHour)
        assertEquals(LimitState.Unavailable, summary.weekly)
        assertEquals(true, s.spendControl?.reached)
        assertEquals(0.0, s.spendControl?.remainingPercent!!, 0.0)
        assertEquals("workspace_member_usage_limit_reached", s.limitReachedType)
    }

    @Test
    fun resetAfterSecondsUsedWhenResetAtMissing() {
        val body = """{"rate_limit":{"primary_window":{"used_percent":1,"limit_window_seconds":18000,"reset_after_seconds":600}}}"""
        val w = UsageParser.parse(body, fetchedMs).main!!.windows.single()
        assertEquals(fetchedMs / 1000 + 600, w.resetAtEpochSec)
    }

    @Test
    fun millisecondResetAtIsNormalized() {
        val body = """{"rate_limit":{"primary_window":{"used_percent":1,"limit_window_seconds":18000,"reset_at":1765375200000}}}"""
        assertEquals(1765375200L, UsageParser.parse(body, fetchedMs).main!!.windows.single().resetAtEpochSec)
    }

    @Test
    fun outOfRangePercentagesAreClamped() {
        val body = """{"rate_limit":{"primary_window":{"used_percent":140,"limit_window_seconds":18000},"secondary_window":{"used_percent":-5,"limit_window_seconds":604800}}}"""
        val ws = UsageParser.parse(body, fetchedMs).main!!.windows
        assertEquals(0.0, ws[0].remainingPercent!!, 0.0)
        assertEquals(100.0, ws[1].remainingPercent!!, 0.0)
    }

    @Test
    fun extraWindowKeysAreKept() {
        val body = """{"rate_limit":{"tertiary_window":{"used_percent":10,"limit_window_seconds":2592000},"primary_window":{"used_percent":1,"limit_window_seconds":18000}}}"""
        val ws = UsageParser.parse(body, fetchedMs).main!!.windows
        assertEquals(listOf("primary_window", "tertiary_window"), ws.map { it.source })
        assertEquals(WindowKind.MONTHLY, ws[1].kind)
    }

    @Test
    fun wrongTypesAreIgnored() {
        val body = """{"plan_type":7,"rate_limit":{"allowed":"yes","primary_window":{"used_percent":{"x":1},"limit_window_seconds":"abc"}},"additional_rate_limits":{"not":"an array"}}"""
        val s = UsageParser.parse(body, fetchedMs)
        assertNull(s.planType)
        assertNull(s.main!!.windows.single().usedPercent)
        assertTrue(s.additional.isEmpty())
    }

    @Test(expected = UsageParseException::class)
    fun invalidJsonFails() {
        UsageParser.parse("<html>blocked</html>", fetchedMs)
    }

    @Test(expected = UsageParseException::class)
    fun nonObjectFails() {
        UsageParser.parse("[1,2,3]", fetchedMs)
    }

    @Test(expected = UsageParseException::class)
    fun objectWithoutUsageFails() {
        UsageParser.parse("""{"detail":"Unauthorized"}""", fetchedMs)
    }
}
