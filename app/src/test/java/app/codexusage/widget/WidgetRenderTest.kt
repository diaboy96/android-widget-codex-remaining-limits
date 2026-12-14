package app.codexusage.widget

import android.app.Application
import android.content.Context
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasContentDescription
import androidx.glance.testing.unit.hasText
import androidx.glance.testing.unit.hasTextEqualTo
import androidx.test.core.app.ApplicationProvider
import app.codexusage.auth.AccountInfo
import app.codexusage.auth.AuthState
import app.codexusage.data.AppSettings
import app.codexusage.data.CachedState
import app.codexusage.data.SyncErrorCode
import app.codexusage.data.SyncStatus
import app.codexusage.data.ThemeMode
import app.codexusage.testutil.Fixtures
import app.codexusage.usage.UsageParser
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

private val NOW: Instant = Instant.ofEpochSecond(1_765_368_000)
private val SIGNED_IN = AuthState.SignedIn(AccountInfo("user@example.com", "plus", "acct"))

internal fun model(fixture: String = "usage_plus.json", settings: AppSettings = AppSettings(), auth: AuthState = SIGNED_IN, error: SyncErrorCode? = null, syncing: Boolean = false) =
    WidgetPresenter.present(
        CachedState(snapshot = UsageParser.parse(Fixtures.read(fixture), NOW.toEpochMilli()), sync = SyncStatus(lastSuccessEpochMs = NOW.toEpochMilli(), lastError = error)),
        auth, settings, syncing, NOW,
    )

private val SIZES = mapOf(
    "compact" to DpSize(110.dp, 110.dp),
    "horizontal" to DpSize(250.dp, 110.dp),
    "detailed" to DpSize(250.dp, 180.dp),
    "large" to DpSize(320.dp, 320.dp),
)

/** Runs on Android 8.0 (API 26, minimum), Android 12 (API 31) and Android 14 (API 34). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [26, 31, 34])
class WidgetRenderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun detailedLayoutShowsCoreValues() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(SIZES.getValue("detailed"))
        setContext(context)
        val settings = AppSettings()
        provideComposable { WidgetContent(model(settings = settings), settings) }
        // At the minimum 4×3 height the header carries sync time and plan instead of the title.
        onNode(hasTextEqualTo("CODEX USAGE")).assertDoesNotExist()
        onNode(hasTextEqualTo("5-hour limit")).assertExists()
        onNode(hasTextEqualTo("78%")).assertExists()
        onNode(hasTextEqualTo("Weekly limit")).assertExists()
        onNode(hasTextEqualTo("36%")).assertExists()
        onNode(hasTextEqualTo("Reset in 2h")).assertExists()
        onNode(hasTextEqualTo("Reset in 3d 11h 26m")).assertExists()
        onNode(hasText("ChatGPT Plus")).assertExists()
        onNode(hasContentDescription("Refresh")).assertExists()
        onNode(hasText("Dot")).assertDoesNotExist()
        onNode(hasText("Shared allowance")).assertDoesNotExist()
    }

    @Test
    fun allSizesAndThemesRender() {
        for ((_, size) in SIZES) for (theme in ThemeMode.entries) {
            runGlanceAppWidgetUnitTest {
                setAppWidgetSize(size)
                setContext(context)
                val settings = AppSettings(widgetTheme = theme)
                provideComposable { WidgetContent(model(settings = settings), settings) }
                onNode(hasText("78%")).assertExists()
                onNode(hasText("36%")).assertExists()
            }
        }
    }

    @Test
    fun compactUsesShortLabels() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(SIZES.getValue("compact"))
        setContext(context)
        val settings = AppSettings()
        provideComposable { WidgetContent(model(settings = settings), settings) }
        onNode(hasTextEqualTo("5h")).assertExists()
        onNode(hasTextEqualTo("Week")).assertExists()
        onNode(hasText("↻")).assertDoesNotExist()
    }

    @Test
    fun tallCompactShowsBothCountdowns() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(DpSize(179.dp, 154.dp))
        setContext(context)
        val settings = AppSettings()
        provideComposable { WidgetContent(model(settings = settings), settings) }
        onNode(hasTextEqualTo("↻ 2h")).assertExists()
        onNode(hasTextEqualTo("↻ 3d 11h")).assertExists()
    }

    @Test
    fun largeLayoutShowsAdditionalBucketsWhenEnabled() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(SIZES.getValue("large"))
        setContext(context)
        val settings = AppSettings(widgetShowAdditional = true)
        provideComposable { WidgetContent(model("usage_pro_additional.json", settings), settings) }
        // One row per window of the bucket (daily and weekly).
        onAllNodes(hasText("GPT-5.3-Codex-Spark")).assertCountEquals(2)
    }

    @Test
    fun dotRowAppearsOnlyWithRealBucket() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(SIZES.getValue("large"))
        setContext(context)
        val settings = AppSettings()
        provideComposable { WidgetContent(model("usage_dot.json", settings), settings) }
        onNode(hasText("Dot tasks")).assertExists()
    }

    @Test
    fun signedOutState() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(SIZES.getValue("detailed"))
        setContext(context)
        val settings = AppSettings()
        provideComposable { WidgetContent(model(auth = AuthState.SignedOut, settings = settings), settings) }
        onNode(hasTextEqualTo("Sign in to show your usage")).assertExists()
        onNode(hasTextEqualTo("78%")).assertDoesNotExist()
    }

    @Test
    fun offlineStaleLabel() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(SIZES.getValue("detailed"))
        setContext(context)
        val settings = AppSettings()
        provideComposable { WidgetContent(model(error = SyncErrorCode.OFFLINE, settings = settings), settings) }
        onNode(hasText("Offline")).assertExists()
        onNode(hasTextEqualTo("78%")).assertExists()
    }

    @Test
    fun weeklyOnlyPlanShowsNotInPlan() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(SIZES.getValue("detailed"))
        setContext(context)
        val settings = AppSettings()
        provideComposable { WidgetContent(model("usage_free_weekly_only.json", settings), settings) }
        onNode(hasTextEqualTo("Not in plan")).assertExists()
        onNode(hasText("Exhausted")).assertExists()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "cs-night")
class WidgetRenderCzechTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun czechDarkDetailed() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(DpSize(250.dp, 180.dp))
        setContext(context)
        val settings = AppSettings()
        provideComposable { WidgetContent(model(settings = settings), settings) }
        onNode(hasText("ChatGPT Plus")).assertExists()
        onNode(hasTextEqualTo("5hodinový limit")).assertExists()
        onNode(hasTextEqualTo("78\u00A0%")).assertExists()
        onNode(hasTextEqualTo("Obnovení za 2\u00A0h")).assertExists()
        onNode(hasTextEqualTo("Týdenní limit")).assertExists()
    }
}
