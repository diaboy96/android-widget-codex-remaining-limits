package app.codexusage

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.codexusage.widget.UsageWidgetReceiver
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Resizes a real widget instance through the Android AppWidget framework, exactly as a launcher
 * does (options update), and checks the rendered layout on the device after each size change:
 * no clipped or ellipsized text, no overlapping text, layout-specific content present.
 * Requires: adb shell appwidget grantbind --package app.codexusage
 */
@RunWith(AndroidJUnit4::class)
class WidgetResizeDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val manager = AppWidgetManager.getInstance(context)
    private lateinit var host: AppWidgetHost
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private val density get() = context.resources.displayMetrics.density
    private val outDir = File(context.getExternalFilesDir(null), "widget-shots").apply { mkdirs() }

    @Before
    fun setUp() {
        instrumentation.runOnMainSync {
            host = AppWidgetHost(context, HOST_ID)
            host.startListening()
        }
        widgetId = host.allocateAppWidgetId()
        val bound = manager.bindAppWidgetIdIfAllowed(widgetId, ComponentName(context, UsageWidgetReceiver::class.java), options(250f, 180f))
        assumeTrue("Run 'adb shell appwidget grantbind --package app.codexusage' first", bound)
    }

    @After
    fun tearDown() {
        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) host.deleteAppWidgetId(widgetId)
        instrumentation.runOnMainSync { host.stopListening() }
    }

    private fun options(w: Float, h: Float) = Bundle().apply {
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w.toInt())
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, w.toInt())
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, h.toInt())
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, h.toInt())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(w, h)))
        }
    }

    private class Rendered(val root: ViewGroup, val host: View, val texts: List<TextView>, val signature: String)

    /** Builds a host view of the given size and waits until the widget's rendering is stable. */
    private fun renderAt(name: String, w: Float, h: Float): Rendered {
        manager.updateAppWidgetOptions(widgetId, options(w, h))
        val wPx = (w * density).toInt()
        val hPx = (h * density).toInt()
        var result: Rendered? = null
        var last: String? = null
        var stable = 0
        val deadline = System.currentTimeMillis() + 20_000
        // Glance re-renders asynchronously after the options change: wait until the view tree
        // (texts plus geometry) is stable for two consecutive polls.
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(800)
            instrumentation.runOnMainSync {
                val info = manager.getAppWidgetInfo(widgetId)
                val view: AppWidgetHostView = host.createView(context, widgetId, info)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) view.updateAppWidgetSize(Bundle(), listOf(SizeF(w, h)))
                val frame = FrameLayout(context)
                frame.addView(view, FrameLayout.LayoutParams(wPx, hPx))
                frame.measure(View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY))
                frame.layout(0, 0, wPx, hPx)
                val texts = mutableListOf<TextView>()
                collect(frame, texts)
                val sig = texts.joinToString("|") { it.text.toString() }
                val geometry = sig + texts.joinToString(",") { "${it.width}x${it.height}" } + countViews(frame)
                stable = if (geometry == last) stable + 1 else 0
                last = geometry
                if (texts.isNotEmpty() && stable >= 2) result = Rendered(frame, view, texts, sig)
            }
            if (result != null) break
        }
        val r = result ?: error("Widget did not render at $name")
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        instrumentation.runOnMainSync { r.root.draw(Canvas(bmp).apply { drawColor(0xFF202830.toInt()) }) }
        File(outDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return r
    }

    private fun countViews(v: View): Int = if (v is ViewGroup) 1 + (0 until v.childCount).sumOf { countViews(v.getChildAt(it)) } else 1

    private fun collect(v: View, out: MutableList<TextView>) {
        if (v.visibility != View.VISIBLE) return
        if (v is TextView && v.text.isNotBlank()) out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i), out)
    }

    private fun bounds(v: View, root: View): Rect {
        var x = 0
        var y = 0
        var cur: View? = v
        while (cur != null && cur !== root) {
            x += cur.left - cur.scrollX
            y += cur.top - cur.scrollY
            cur = cur.parent as? View
        }
        return Rect(x, y, x + v.width, y + v.height)
    }

    /** Asserts every text fits the widget, is not ellipsized or clipped, and no two texts overlap. */
    private fun assertCleanLayout(name: String, r: Rendered) {
        // The area the widget may draw into: the host view minus its padding (content is clipped there).
        val h = r.host
        val root = Rect(h.left + h.paddingLeft, h.top + h.paddingTop, h.right - h.paddingRight, h.bottom - h.paddingBottom)
        val rects = r.texts.map { it to bounds(it, r.root) }
        for ((tv, rect) in rects) {
            assertTrue("$name: '${tv.text}' outside widget $rect", root.contains(rect))
            val layout = tv.layout
            if (layout != null) {
                for (line in 0 until layout.lineCount) {
                    assertTrue("$name: '${tv.text}' is ellipsized", layout.getEllipsisCount(line) == 0)
                }
                assertTrue("$name: '${tv.text}' is clipped vertically", layout.height <= tv.height - tv.totalPaddingTop - tv.totalPaddingBottom + 1)
                val textWidth = (0 until layout.lineCount).maxOf { layout.getLineWidth(it) }
                assertTrue("$name: '${tv.text}' is clipped horizontally", textWidth <= tv.width - tv.totalPaddingLeft - tv.totalPaddingRight + 1)
            }
        }
        for (i in rects.indices) for (j in i + 1 until rects.size) {
            assertTrue("$name: '${rects[i].first.text}' overlaps '${rects[j].first.text}'", !Rect.intersects(rects[i].second, rects[j].second))
        }
    }

    @Test
    fun resizingAdaptsLayoutWithoutClipping() {
        val sizes = listOf(
            "4x3_detailed" to (250f to 180f),
            "4x1_row" to (250f to 50f),
            "2x1_row" to (110f to 50f),
            "2x2_compact" to (110f to 110f),
            "2x2_pixel" to (179f to 154f),
            "4x2_horizontal" to (250f to 110f),
            "4x4_large" to (250f to 260f),
            "5x3_wide" to (320f to 180f),
        )
        val seen = mutableMapOf<String, String>()
        for ((name, size) in sizes) {
            val r = renderAt(name, size.first, size.second)
            seen[name] = r.signature
            assertCleanLayout(name, r)
        }
        // A signed-out widget shows the same message at every size; with data, the layouts differ.
        val res = context.resources
        if (seen.values.any { it.contains(res.getString(R.string.window_short_five_hour)) }) {
            val resetPrefix = res.getString(R.string.reset_in, "").trim()
            val resetShort = res.getString(R.string.reset_in_short, "").trim()
            val title = res.getString(R.string.widget_title).uppercase()
            val five = res.getString(R.string.window_five_hour)
            assertTrue("4x3: " + seen["4x3_detailed"], seen.getValue("4x3_detailed").contains(five))
            assertTrue("4x1: " + seen["4x1_row"], !seen.getValue("4x1_row").contains(resetPrefix) && !seen.getValue("4x1_row").contains(resetShort))
            val pixelCountdowns = seen.getValue("2x2_pixel").split('|').count { it.startsWith(resetShort) }
            if (154f / res.configuration.fontScale >= 130f) assertTrue("2x2: " + seen["2x2_pixel"], pixelCountdowns == 2)
            assertTrue("4x2: " + seen["4x2_horizontal"], seen.getValue("4x2_horizontal").contains(resetShort))
            assertTrue("4x4: " + seen["4x4_large"], seen.getValue("4x4_large").contains(title))
        }
    }

    private companion object {
        const val HOST_ID = 4711
    }
}
