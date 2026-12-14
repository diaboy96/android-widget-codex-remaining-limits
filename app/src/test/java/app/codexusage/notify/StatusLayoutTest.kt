package app.codexusage.notify

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.codexusage.R
import app.codexusage.widget.model
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [31], qualifiers = "en-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StatusLayoutTest {
    @Test
    fun bothNotificationSizesFitAtNormalAndLargeFontScales() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        for (scale in listOf(1f, 1.3f)) {
            val context = app.createConfigurationContext(Configuration(app.resources.configuration).apply { fontScale = scale })
            val notifier = UsageNotifier(context)
            notifier.createChannels()
            notifier.showStatus(model())
            val status = context.getSystemService(NotificationManager::class.java).activeNotifications
                .single { it.id == UsageNotifier.ID_STATUS }.notification
            val collapsed = render(context, status.contentView)
            val summary = collapsed.findViewById<TextView>(R.id.status_summary)
            assertTrue(summary.text.contains("5h 78%") && summary.text.contains("Week 36%"))
            assertTrue(collapsed.measuredHeight <= 48)

            val expanded = render(context, status.bigContentView)
            for (id in listOf(R.id.five_label, R.id.week_label)) {
                val label = expanded.findViewById<TextView>(id)
                assertTrue(label.text.contains("↻"))
                assertTrue(label.layout.getEllipsisCount(0) == 0)
            }
            assertTrue(expanded.measuredHeight <= 252)
        }
    }

    private fun render(context: Context, views: RemoteViews): View {
        val view = views.apply(context, FrameLayout(context))
        view.measure(View.MeasureSpec.makeMeasureSpec(280, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return view
    }
}
