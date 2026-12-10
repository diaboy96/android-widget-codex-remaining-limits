package app.codexusage.notify

import app.codexusage.data.AppSettings
import app.codexusage.data.NotificationState
import app.codexusage.usage.LimitGroup
import app.codexusage.usage.UsageSnapshot
import app.codexusage.usage.UsageWindow
import app.codexusage.usage.WindowKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThresholdEvaluatorTest {
    private val enabled = AppSettings(notificationsEnabled = true)

    private fun snap(fiveUsed: Double?, weeklyUsed: Double? = 10.0, fiveReset: Long = 1000, weeklyReset: Long = 9000) = UsageSnapshot(
        fetchedAtEpochMs = 0,
        main = LimitGroup(
            "codex", null, true,
            windows = listOfNotNull(
                fiveUsed?.let { UsageWindow("primary_window", it, 18_000, fiveReset) },
                weeklyUsed?.let { UsageWindow("secondary_window", it, 604_800, weeklyReset) },
            ),
        ),
    )

    @Test
    fun noAlertAboveThresholds() {
        val (alerts, _) = ThresholdEvaluator.evaluate(null, snap(50.0), enabled, NotificationState())
        assertTrue(alerts.isEmpty())
    }

    @Test
    fun crossingThresholdAlertsOnce() {
        val (a1, s1) = ThresholdEvaluator.evaluate(null, snap(81.0), enabled, NotificationState())
        assertEquals(listOf<UsageAlert>(UsageAlert.Low(WindowKind.FIVE_HOUR, 19, 20)), a1)
        val (a2, s2) = ThresholdEvaluator.evaluate(snap(81.0), snap(85.0), enabled, s1)
        assertTrue("no duplicate", a2.isEmpty())
        val (a3, _) = ThresholdEvaluator.evaluate(snap(85.0), snap(92.0), enabled, s2)
        assertEquals(listOf<UsageAlert>(UsageAlert.Low(WindowKind.FIVE_HOUR, 8, 10)), a3)
    }

    @Test
    fun jumpProducesSingleMostSevereAlert() {
        val (alerts, state) = ThresholdEvaluator.evaluate(null, snap(100.0), enabled, NotificationState())
        assertEquals(listOf<UsageAlert>(UsageAlert.Exhausted(WindowKind.FIVE_HOUR)), alerts)
        assertEquals(setOf(20, 10, 0), state.sentThresholds["FIVE_HOUR@1000"])
    }

    @Test
    fun newPeriodRearmsThresholds() {
        val (_, s1) = ThresholdEvaluator.evaluate(null, snap(95.0), enabled, NotificationState())
        val (alerts, _) = ThresholdEvaluator.evaluate(snap(95.0), snap(95.0, fiveReset = 20_000), enabled, s1)
        assertEquals(listOf<UsageAlert>(UsageAlert.Low(WindowKind.FIVE_HOUR, 5, 10)), alerts)
    }

    @Test
    fun weeklyAlertsIndependently() {
        val (alerts, _) = ThresholdEvaluator.evaluate(null, snap(10.0, weeklyUsed = 85.0), enabled, NotificationState())
        assertEquals(listOf<UsageAlert>(UsageAlert.Low(WindowKind.WEEKLY, 15, 20)), alerts)
        val (none, _) = ThresholdEvaluator.evaluate(null, snap(10.0, weeklyUsed = 85.0), enabled.copy(notifyWeekly = false), NotificationState())
        assertTrue(none.isEmpty())
    }

    @Test
    fun disabledNotificationsStillTrackState() {
        val (alerts, state) = ThresholdEvaluator.evaluate(null, snap(95.0), AppSettings(), NotificationState())
        assertTrue(alerts.isEmpty())
        assertEquals(setOf(20, 10), state.sentThresholds["FIVE_HOUR@1000"])
    }

    @Test
    fun resetRequiresBackendConfirmation() {
        val s = enabled.copy(notifyReset = true)
        val before = snap(90.0)
        val (sameWindow, _) = ThresholdEvaluator.evaluate(before, snap(90.0), s, NotificationState())
        assertTrue(sameWindow.none { it is UsageAlert.Reset })
        val (reset, _) = ThresholdEvaluator.evaluate(before, snap(0.0, fiveReset = 1000 + 18_000), s, NotificationState())
        assertTrue(reset.contains(UsageAlert.Reset(WindowKind.FIVE_HOUR)))
        val (noReset, _) = ThresholdEvaluator.evaluate(before, snap(95.0, fiveReset = 1000 + 18_000), s, NotificationState())
        assertTrue(noReset.none { it is UsageAlert.Reset })
    }

    @Test
    fun derivedResetJitterDoesNotRepeatAlerts() {
        val (a1, s1) = ThresholdEvaluator.evaluate(null, snap(85.0, fiveReset = 1000), enabled, NotificationState())
        assertEquals(1, a1.size)
        // reset_at derived from reset_after_seconds drifts by a second or two between fetches.
        val (a2, s2) = ThresholdEvaluator.evaluate(snap(85.0), snap(86.0, fiveReset = 1002), enabled, s1)
        assertTrue(a2.isEmpty())
        val (a3, _) = ThresholdEvaluator.evaluate(snap(86.0), snap(87.0, fiveReset = 999), enabled, s2)
        assertTrue(a3.isEmpty())
    }

    @Test
    fun resetAlertIsIndependentAndNotRepeated() {
        val s = AppSettings(notificationsEnabled = false, notifyReset = true)
        val before = snap(90.0)
        val after = snap(0.0, fiveReset = 1000 + 18_000)
        val (first, state) = ThresholdEvaluator.evaluate(before, after, s, NotificationState())
        assertEquals(listOf<UsageAlert>(UsageAlert.Reset(WindowKind.FIVE_HOUR)), first)
        // The same confirmed reset seen again (e.g. compared with an older cached snapshot) is not re-announced.
        val (second, _) = ThresholdEvaluator.evaluate(before, after, s, state)
        assertTrue(second.isEmpty())
        // Disabled: no alert.
        val (off, _) = ThresholdEvaluator.evaluate(before, after, s.copy(notifyReset = false), NotificationState())
        assertTrue(off.isEmpty())
    }

    @Test
    fun missingUsageNeverAlerts() {
        val (alerts, _) = ThresholdEvaluator.evaluate(null, snap(null, null), enabled, NotificationState())
        assertTrue(alerts.isEmpty())
    }
}
