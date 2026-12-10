package app.codexusage.screenshots

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.provideContent
import androidx.test.core.app.ApplicationProvider
import app.codexusage.auth.AccountInfo
import app.codexusage.auth.AuthState
import app.codexusage.data.AppSettings
import app.codexusage.data.CachedState
import app.codexusage.data.SyncStatus
import app.codexusage.data.ThemeMode
import app.codexusage.testutil.Fixtures
import app.codexusage.ui.screens.DashboardPreviewContent
import app.codexusage.ui.theme.CodexUsageTheme
import app.codexusage.usage.UsageParser
import app.codexusage.widget.WidgetContent
import app.codexusage.widget.WidgetPresenter
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

/**
 * Renders the dashboard and widget to PNG files (build/screenshots) using Robolectric's native
 * graphics. Used instead of emulator screenshots where hardware virtualization is unavailable.
 * The data shown comes from sanitized test fixtures, not from a real account.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w393dp-h852dp-xhdpi")
abstract class ScreenshotBase {
    @get:Rule
    val compose = createComposeRule()
    protected val context: Context get() = ApplicationProvider.getApplicationContext()
    protected val now: Instant = Instant.ofEpochSecond(1_765_368_000)
    protected val auth = AuthState.SignedIn(AccountInfo("user@example.com", "plus", "00000000-0000-4000-8000-000000000001"))

    protected fun cached(fixture: String) = CachedState(
        snapshot = UsageParser.parse(Fixtures.read(fixture), now.minusSeconds(240).toEpochMilli()),
        sync = SyncStatus(lastSuccessEpochMs = now.minusSeconds(240).toEpochMilli(), lastAttemptEpochMs = now.minusSeconds(240).toEpochMilli()),
    )

    protected fun save(bitmap: Bitmap, name: String) {
        val dir = File(System.getProperty("screenshotDir") ?: "build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    protected fun dashboard(name: String, dark: Boolean, fixture: String = "usage_pro_additional.json") {
        compose.setContent {
            CodexUsageTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    DashboardPreviewContent(auth, cached(fixture), AppSettings(), syncing = false, now = now)
                }
            }
        }
        save(compose.onRoot().captureToImage().asAndroidBitmap(), name)
    }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    protected fun widget(name: String, size: DpSize, theme: ThemeMode, fixture: String = "usage_plus.json", settings: AppSettings = AppSettings(widgetTheme = theme)) {
        val model = WidgetPresenter.present(cached(fixture), auth, settings, false, now)
        val widget = object : GlanceAppWidget() {
            override val sizeMode = SizeMode.Exact
            override suspend fun provideGlance(context: Context, id: GlanceId) {
                provideContent { WidgetContent(model, settings) }
            }
        }
        val views = runBlocking { widget.compose(context, size = size, options = Bundle()) }
        val density = context.resources.displayMetrics.density
        val w = (size.width.value * density).toInt()
        val h = (size.height.value * density).toInt()
        val host = FrameLayout(context)
        val view = views.apply(context, host)
        host.addView(view, FrameLayout.LayoutParams(w, h))
        host.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        host.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(if (theme == ThemeMode.DARK) 0xFF3A4A5A.toInt() else 0xFFB8C7D6.toInt())
        host.draw(canvas)
        save(bmp, name)
    }
}

class ScreenshotEnglishTest : ScreenshotBase() {
    @Test fun dashboardLight() = dashboard("dashboard_light_en", dark = false)
    @Test fun dashboardDark() = dashboard("dashboard_dark_en", dark = true)
    @Test fun widgetDetailedDark() = widget("widget_4x3_dark_en", DpSize(250.dp, 180.dp), ThemeMode.DARK)
    @Test fun widgetDetailedLight() = widget("widget_4x3_light_en", DpSize(250.dp, 180.dp), ThemeMode.LIGHT)
    @Test fun widgetHorizontal() = widget("widget_4x2_dark_en", DpSize(250.dp, 110.dp), ThemeMode.DARK)
    @Test fun widgetCompact() = widget("widget_2x2_dark_en", DpSize(110.dp, 110.dp), ThemeMode.DARK)
    @Test fun widgetLarge() = widget("widget_4x4_light_en", DpSize(250.dp, 260.dp), ThemeMode.LIGHT, "usage_pro_additional.json", AppSettings(widgetTheme = ThemeMode.LIGHT, widgetShowAdditional = true))
    @Test fun widgetWeeklyOnly() = widget("widget_4x3_weekly_only_dark_en", DpSize(250.dp, 180.dp), ThemeMode.DARK, "usage_free_weekly_only.json")
}

@Config(qualifiers = "cs-w393dp-h852dp-xhdpi")
class ScreenshotCzechTest : ScreenshotBase() {
    @Test fun dashboardDark() = dashboard("dashboard_dark_cs", dark = true, fixture = "usage_plus.json")
    @Test fun widgetDetailed() = widget("widget_4x3_light_cs", DpSize(250.dp, 180.dp), ThemeMode.LIGHT)
}
