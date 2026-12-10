package app.codexusage.usage

import app.codexusage.testutil.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageSummaryTest {

    @Test
    fun windowClassificationBoundaries() {
        assertEquals(WindowKind.UNKNOWN, WindowKind.classify(null))
        assertEquals(WindowKind.UNKNOWN, WindowKind.classify(0))
        assertEquals(WindowKind.UNKNOWN, WindowKind.classify(-5))
        assertEquals(WindowKind.FIVE_HOUR, WindowKind.classify(18_000))
        assertEquals(WindowKind.FIVE_HOUR, WindowKind.classify(18_060))
        assertEquals(WindowKind.OTHER, WindowKind.classify(3_600))
        assertEquals(WindowKind.DAILY, WindowKind.classify(86_400))
        assertEquals(WindowKind.WEEKLY, WindowKind.classify(604_800))
        assertEquals(WindowKind.MONTHLY, WindowKind.classify(30L * 86_400))
        assertEquals(WindowKind.OTHER, WindowKind.classify(3L * 86_400))
    }

    @Test
    fun remainingIsHundredMinusUsedAndRoundedDown() {
        assertEquals(78, PercentFormat.displayPercent(UsageWindow("p", usedPercent = 22.0).remainingPercent))
        assertEquals(77, PercentFormat.displayPercent(UsageWindow("p", usedPercent = 22.4).remainingPercent))
        assertEquals(100, PercentFormat.displayPercent(UsageWindow("p", usedPercent = 0.0).remainingPercent))
        assertEquals(0, PercentFormat.displayPercent(UsageWindow("p", usedPercent = 100.0).remainingPercent))
        assertNull(PercentFormat.displayPercent(UsageWindow("p").remainingPercent))
        assertTrue(PercentFormat.isBelowOne(0.4))
        assertFalse(PercentFormat.isBelowOne(0.0))
        assertFalse(PercentFormat.isBelowOne(1.0))
    }

    @Test
    fun levelsMatchThresholds() {
        assertEquals(UsageLevel.GOOD, UsageLevel.of(100))
        assertEquals(UsageLevel.GOOD, UsageLevel.of(51))
        assertEquals(UsageLevel.WARNING, UsageLevel.of(50))
        assertEquals(UsageLevel.WARNING, UsageLevel.of(21))
        assertEquals(UsageLevel.CRITICAL, UsageLevel.of(20))
        assertEquals(UsageLevel.CRITICAL, UsageLevel.of(0))
        assertEquals(UsageLevel.UNKNOWN, UsageLevel.of(null))
    }

    @Test
    fun distinctStates() {
        assertEquals(LimitState.Unavailable, UsageSummary.stateFor(null, WindowKind.FIVE_HOUR))
        assertEquals(LimitState.Unavailable, UsageSummary.stateFor(LimitGroup("codex", null, reported = false), WindowKind.FIVE_HOUR))
        assertEquals(LimitState.NotInPlan, UsageSummary.stateFor(LimitGroup("codex", null, reported = true), WindowKind.FIVE_HOUR))
        val exhausted = LimitGroup("codex", null, true, windows = listOf(UsageWindow("p", 100.0, 18_000, 1)))
        assertTrue(UsageSummary.stateFor(exhausted, WindowKind.FIVE_HOUR) is LimitState.Exhausted)
        val unknownUse = LimitGroup("codex", null, true, windows = listOf(UsageWindow("p", null, 18_000, 1)))
        assertEquals(LimitState.Unavailable, UsageSummary.stateFor(unknownUse, WindowKind.FIVE_HOUR))
        assertEquals(LimitState.Unavailable, UsageSummary.from(null).fiveHour)
    }

    @Test
    fun dotOnlyWhenSeparateBucketReported() {
        val withoutDot = UsageSummary.from(UsageParser.parse(Fixtures.read("usage_pro_additional.json"), 0))
        assertNull(withoutDot.dot)
        assertEquals(2, withoutDot.additional.size)
        val withDot = UsageSummary.from(UsageParser.parse(Fixtures.read("usage_dot.json"), 0))
        assertNotNull(withDot.dot)
        assertEquals("dot_tasks", withDot.dot!!.id)
        assertTrue(withDot.additional.isEmpty())
    }

    @Test
    fun dotDetectorMatchesWholeTokensOnly() {
        assertTrue(DotDetector.isDot(LimitGroup("dot", null, true)))
        assertTrue(DotDetector.isDot(LimitGroup("x", "Dot daily", true)))
        assertFalse(DotDetector.isDot(LimitGroup("codex_dotnet", "dotnet", true)))
        assertFalse(DotDetector.isDot(LimitGroup("codex_other", "codex_other", true)))
    }

    @Test
    fun planNames() {
        assertEquals("ChatGPT Plus", PlanNames.displayName("plus"))
        assertEquals("ChatGPT Pro", PlanNames.displayName("PRO"))
        assertEquals("Some New Plan", PlanNames.displayName("some_new_plan"))
        assertNull(PlanNames.displayName("unknown"))
        assertNull(PlanNames.displayName(null))
        assertNull(PlanNames.displayName(" "))
    }
}
