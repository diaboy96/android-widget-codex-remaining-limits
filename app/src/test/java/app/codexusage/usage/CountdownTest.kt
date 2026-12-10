package app.codexusage.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class CountdownTest {
    private val now = Instant.parse("2025-12-10T12:00:00Z")

    @Test
    fun hoursAndMinutes() {
        assertEquals(Countdown.Remaining(0, 2, 34), Countdown.between(now, now.plusSeconds(2 * 3600 + 34 * 60 + 30).epochSecond))
    }

    @Test
    fun daysAndHours() {
        assertEquals(Countdown.Remaining(3, 12, 0), Countdown.between(now, now.plusSeconds(3 * 86400 + 12 * 3600).epochSecond))
    }

    @Test
    fun lessThanAMinute() {
        assertEquals(Countdown.LessThanMinute, Countdown.between(now, now.plusSeconds(59).epochSecond))
    }

    @Test
    fun passedResetIsDueNotFull() {
        assertEquals(Countdown.Due, Countdown.between(now, now.epochSecond))
        assertEquals(Countdown.Due, Countdown.between(now, now.minusSeconds(3600).epochSecond))
    }

    @Test
    fun unknownWithoutTimestamp() {
        assertEquals(Countdown.Unknown, Countdown.between(now, null))
    }

    @Test
    fun countdownAcrossDstUsesAbsoluteTime() {
        // Europe/Prague leaves DST on 2025-10-26 03:00 local (clocks go back one hour).
        val zone = ZoneId.of("Europe/Prague")
        val start = ZonedDateTime.of(2025, 10, 26, 0, 0, 0, 0, zone).toInstant()
        val reset = ZonedDateTime.of(2025, 10, 26, 5, 0, 0, 0, zone).toInstant()
        // 5 local hours but 6 real hours elapse.
        assertEquals(Countdown.Remaining(0, 6, 0), Countdown.between(start, reset.epochSecond))
        // Spring forward: 2026-03-29 02:00 -> 03:00.
        val s2 = ZonedDateTime.of(2026, 3, 29, 0, 0, 0, 0, zone).toInstant()
        val r2 = ZonedDateTime.of(2026, 3, 29, 5, 0, 0, 0, zone).toInstant()
        assertEquals(Countdown.Remaining(0, 4, 0), Countdown.between(s2, r2.epochSecond))
    }

    @Test
    fun countdownIndependentOfDeviceZone() {
        val reset = now.plusSeconds(90 * 60).epochSecond
        val a = Countdown.between(now, reset)
        val b = Countdown.between(now.atZone(ZoneId.of("Pacific/Auckland")).toInstant(), reset)
        assertEquals(a, b)
    }

    @Test
    fun staleness() {
        val fetched = now.minusSeconds(39 * 60).toEpochMilli()
        assertFalse(Staleness.isStale(now, fetched, 15))
        assertTrue(Staleness.isStale(now, now.minusSeconds(41 * 60).toEpochMilli(), 15))
        assertFalse(Staleness.isStale(now, now.minusSeconds(100 * 60).toEpochMilli(), 60))
        assertFalse(Staleness.isStale(now, null, 15))
    }

    @Test
    fun passedResetDetected() {
        val snap = UsageSnapshot(
            0, main = LimitGroup("codex", null, true, windows = listOf(UsageWindow("p", 10.0, 18000, now.minusSeconds(1).epochSecond))),
        )
        assertTrue(Staleness.hasPassedReset(now, snap))
        assertFalse(Staleness.hasPassedReset(now.minusSeconds(10), snap))
    }
}
