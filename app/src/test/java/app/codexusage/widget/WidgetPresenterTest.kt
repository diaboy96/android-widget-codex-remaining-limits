package app.codexusage.widget

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.codexusage.auth.AccountInfo
import app.codexusage.auth.AuthState
import app.codexusage.auth.ExpiryReason
import app.codexusage.data.AppSettings
import app.codexusage.data.CachedState
import app.codexusage.data.SyncErrorCode
import app.codexusage.data.SyncStatus
import app.codexusage.testutil.Fixtures
import app.codexusage.usage.Countdown
import app.codexusage.usage.UsageLevel
import app.codexusage.usage.UsageParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class WidgetPresenterTest {
    private val now = Instant.ofEpochSecond(1_765_368_000)
    private val signedIn = AuthState.SignedIn(AccountInfo("user@example.com", "plus", "acct"))
    private fun cached(fixture: String, error: SyncErrorCode? = null, fetchedAt: Instant = now) = CachedState(
        snapshot = UsageParser.parse(Fixtures.read(fixture), fetchedAt.toEpochMilli()),
        sync = SyncStatus(lastSuccessEpochMs = fetchedAt.toEpochMilli(), lastError = error),
    )

    @Test
    fun contentState() {
        val m = WidgetPresenter.present(cached("usage_plus.json"), signedIn, AppSettings(), syncing = false, now = now)
        assertEquals(WidgetStatus.CONTENT, m.status)
        assertEquals(78, m.fiveHour.percent)
        assertEquals(UsageLevel.GOOD, m.fiveHour.level)
        assertEquals(0.78f, m.fiveHour.fraction, 0.001f)
        assertEquals(Countdown.Remaining(0, 2, 0), m.fiveHour.countdown)
        assertEquals(36, m.weekly.percent)
        assertEquals(UsageLevel.WARNING, m.weekly.level)
        assertEquals("plus", m.planType)
        assertTrue(m.extras.isEmpty())
        assertFalse(m.stale)
    }

    @Test
    fun statusesForAuthStates() {
        val c = cached("usage_plus.json")
        assertEquals(WidgetStatus.LOADING, WidgetPresenter.present(null, signedIn, AppSettings(), false, now).status)
        assertEquals(WidgetStatus.LOADING, WidgetPresenter.present(c, AuthState.Loading, AppSettings(), false, now).status)
        assertEquals(WidgetStatus.NOT_CONFIGURED, WidgetPresenter.present(c, AuthState.NotConfigured, AppSettings(), false, now).status)
        assertEquals(WidgetStatus.SIGNED_OUT, WidgetPresenter.present(c, AuthState.SignedOut, AppSettings(), false, now).status)
        assertEquals(
            WidgetStatus.SESSION_EXPIRED,
            WidgetPresenter.present(c, AuthState.SessionExpired(null, ExpiryReason.UNAUTHORIZED), AppSettings(), false, now).status,
        )
        assertEquals(WidgetStatus.NO_DATA, WidgetPresenter.present(CachedState(), signedIn, AppSettings(), false, now).status)
    }

    @Test
    fun staleAndOfflineFlags() {
        val old = now.minusSeconds(3 * 3600)
        val m = WidgetPresenter.present(cached("usage_plus.json", SyncErrorCode.OFFLINE, old), signedIn, AppSettings(), false, now)
        assertTrue(m.stale)
        assertEquals(SyncErrorCode.OFFLINE, m.error)
        assertEquals(WidgetStatus.CONTENT, m.status)
    }

    @Test
    fun expiredCountdownDoesNotShowFull() {
        val later = Instant.ofEpochSecond(1_765_375_200 + 60)
        val m = WidgetPresenter.present(cached("usage_plus.json"), signedIn, AppSettings(), false, later)
        assertEquals(Countdown.Due, m.fiveHour.countdown)
        assertEquals(78, m.fiveHour.percent)
        assertTrue(m.resetPending)
    }

    @Test
    fun dotRowOnlyWhenReported() {
        val withDot = WidgetPresenter.present(cached("usage_dot.json"), signedIn, AppSettings(), false, now)
        assertEquals(1, withDot.extras.size)
        assertEquals("Dot tasks", withDot.extras[0].name)
        val hidden = WidgetPresenter.present(cached("usage_dot.json"), signedIn, AppSettings(showDot = false), false, now)
        assertTrue(hidden.extras.isEmpty())
        val noDot = WidgetPresenter.present(cached("usage_pro_additional.json"), signedIn, AppSettings(), false, now)
        assertTrue("no placeholder row without a Dot bucket", noDot.extras.isEmpty())
    }

    @Test
    fun additionalBucketsWhenEnabled() {
        val m = WidgetPresenter.present(cached("usage_pro_additional.json"), signedIn, AppSettings(widgetShowAdditional = true), false, now)
        assertEquals(3, m.extras.size)
        assertEquals(LimitKind.UNAVAILABLE, m.extras.last().kind)
    }

    @Test
    fun weeklyOnlyPlan() {
        val m = WidgetPresenter.present(cached("usage_free_weekly_only.json"), signedIn, AppSettings(), false, now)
        assertEquals(LimitKind.NOT_IN_PLAN, m.fiveHour.kind)
        assertEquals(LimitKind.EXHAUSTED, m.weekly.kind)
        assertEquals(UsageLevel.CRITICAL, m.weekly.level)
        assertEquals(UsageLevel.UNKNOWN, m.fiveHour.level)
    }

    @Test
    fun layoutSelection() {
        assertEquals(WidgetLayout.COMPACT, WidgetLayout.forSize(DpSize(110.dp, 110.dp)))
        assertEquals(WidgetLayout.COMPACT, WidgetLayout.forSize(DpSize(150.dp, 300.dp)))
        assertEquals(WidgetLayout.HORIZONTAL, WidgetLayout.forSize(DpSize(250.dp, 110.dp)))
        assertEquals(WidgetLayout.DETAILED, WidgetLayout.forSize(DpSize(250.dp, 180.dp)))
        assertEquals(WidgetLayout.LARGE, WidgetLayout.forSize(DpSize(250.dp, 250.dp)))
    }
}
