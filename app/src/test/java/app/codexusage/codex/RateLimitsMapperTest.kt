package app.codexusage.codex

import app.codexusage.testutil.Fixtures
import app.codexusage.usage.LimitState
import app.codexusage.usage.UsageParseException
import app.codexusage.usage.UsageSummary
import app.codexusage.usage.WindowKind
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RateLimitsMapperTest {
    private fun map(text: String) = RateLimitsMapper.map(Json.parseToJsonElement(text), 1_765_368_000_000)

    @Test
    fun mapsAppServerResponse() {
        val s = map(Fixtures.read("appserver_ratelimits.json"))
        assertEquals("plus", s.planType)
        val summary = UsageSummary.from(s)
        val five = summary.fiveHour as LimitState.Available
        assertEquals(78.0, five.window.remainingPercent!!, 0.0)
        assertEquals(WindowKind.FIVE_HOUR, five.window.kind)
        assertEquals(1765375200L, five.window.resetAtEpochSec)
        val weekly = summary.weekly as LimitState.Available
        assertEquals(36.0, weekly.window.remainingPercent!!, 0.0)
        assertEquals(1, s.additional.size)
        assertEquals("GPT-5.3-Codex-Spark", s.additional[0].name)
        assertEquals(1, s.resetCreditsAvailable)
    }

    @Test
    fun fallsBackToSingleBucketView() {
        val s = map("""{"rateLimits":{"primary":{"usedPercent":100,"windowDurationMins":10080,"resetsAt":1765668360},"planType":"free"}}""")
        val summary = UsageSummary.from(s)
        assertEquals(LimitState.NotInPlan, summary.fiveHour)
        assertTrue(summary.weekly is LimitState.Exhausted)
    }

    @Test
    fun missingFieldsStayUnknown() {
        val s = map("""{"rateLimits":{"primary":{"usedPercent":5},"secondary":null}}""")
        val summary = UsageSummary.from(s)
        assertEquals(LimitState.Unavailable, summary.fiveHour)
        assertEquals(LimitState.Unavailable, summary.weekly)
    }

    @Test(expected = UsageParseException::class)
    fun rejectsEmptyResult() {
        map("""{"foo":1}""")
    }
}
