package app.codexusage.widget

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.codexusage.CodexUsageApp
import app.codexusage.R
import app.codexusage.data.AppSettings
import app.codexusage.data.DisplayRefresher
import app.codexusage.data.SyncTrigger
import app.codexusage.data.ThemeMode
import app.codexusage.ui.MainActivity
import app.codexusage.ui.UsageText
import java.time.Instant

/**
 * Home screen widget. Rendering only reads locally cached state; it never performs network I/O.
 * Network refreshes are delegated to WorkManager via [RefreshAction].
 */
class UsageWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = (context.applicationContext as CodexUsageApp).container
        container.awaitReady()
        val repo = container.usageRepository
        val initialCache = repo.current()
        val initialSettings = container.settingsRepository.current()
        provideContent {
            val cached by repo.state.collectAsState(initialCache)
            val syncing by repo.syncing.collectAsState()
            val auth by container.authManager.state.collectAsState()
            val settings by container.settingsRepository.settings.collectAsState(initialSettings)
            val model = WidgetPresenter.present(cached, auth, settings, syncing, Instant.now())
            GlanceTheme {
                WidgetContent(model, settings)
            }
        }
    }
}

class UsageWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = UsageWidget()
}

/** Manual refresh from the widget: enqueues background work instead of fetching in the receiver. */
class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val container = (context.applicationContext as CodexUsageApp).container
        container.syncScheduler.syncNow(SyncTrigger.MANUAL)
    }
}

class WidgetUpdater(private val context: Context) : DisplayRefresher {
    override suspend fun refresh() {
        UsageWidget().updateAll(context)
    }
}

private val Padding = 14.dp

@Composable
fun WidgetContent(model: WidgetModel, settings: AppSettings) {
    val palette = WidgetPalette.resolve(settings.widgetTheme, settings.widgetDynamicColor)
    val size = LocalSize.current
    val fontScale = LocalContext.current.resources.configuration.fontScale
    val layout = WidgetLayout.forSize(size, fontScale)
    val pad = if (layout == WidgetLayout.COMPACT) 10.dp else Padding
    val contentWidth = (size.width - pad * 2).coerceAtLeast(40.dp)
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .surface(palette, settings)
            .cornerRadius(24.dp)
            .clickable(actionStartActivity<MainActivity>()),
    ) {
        Column(modifier = GlanceModifier.fillMaxSize().padding(pad)) {
            Header(model, palette, layout)
            if (model.status == WidgetStatus.CONTENT) {
                when (layout) {
                    WidgetLayout.COMPACT -> CompactBody(model, palette, contentWidth)
                    WidgetLayout.HORIZONTAL -> HorizontalBody(model, palette, contentWidth)
                    WidgetLayout.DETAILED -> DetailedBody(model, palette, contentWidth, extras = 0)
                    WidgetLayout.LARGE -> DetailedBody(model, palette, contentWidth, extras = WidgetLayout.extraRowsThatFit(size, fontScale))
                }
            } else {
                MessageBody(model, palette)
            }
        }
        // Drawn on top of the header so its 44 dp touch target does not take layout space.
        RefreshButton(model, palette, touch = if (layout == WidgetLayout.COMPACT) 40.dp else 44.dp)
    }
}

@Composable
private fun RefreshButton(model: WidgetModel, palette: WidgetPalette, touch: Dp) {
    val context = LocalContext.current
    Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        if (model.syncing) {
            Box(modifier = GlanceModifier.size(touch), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = GlanceModifier.size(16.dp), color = palette.muted)
            }
        } else if (model.status == WidgetStatus.CONTENT || model.status == WidgetStatus.NO_DATA) {
            Box(
                modifier = GlanceModifier.size(touch).cornerRadius(touch / 2).clickable(actionRunCallback<RefreshAction>()),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_refresh),
                    contentDescription = context.getString(R.string.action_refresh),
                    colorFilter = ColorFilter.tint(palette.muted),
                    modifier = GlanceModifier.size(20.dp),
                )
            }
        }
    }
}

/** Rounded corners need a drawable before Android 12; Glance's cornerRadius is ignored there. */
private fun GlanceModifier.surface(palette: WidgetPalette, settings: AppSettings): GlanceModifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        background(palette.surface)
    } else {
        background(
            ImageProvider(
                when (settings.widgetTheme) {
                    ThemeMode.LIGHT -> R.drawable.widget_bg_light
                    ThemeMode.DARK -> R.drawable.widget_bg_dark
                    ThemeMode.SYSTEM -> R.drawable.widget_bg_system
                },
            ),
        )
    }

@Composable
private fun Header(model: WidgetModel, palette: WidgetPalette, layout: WidgetLayout) {
    val context = LocalContext.current
    val compactWithData = layout == WidgetLayout.COMPACT && model.status == WidgetStatus.CONTENT
    // The 2×2 layout has no room for a footer, so its header carries the sync time and state.
    val text = if (compactWithData) compactStatus(context, model)
    else context.getString(if (layout == WidgetLayout.COMPACT) R.string.widget_title_short else R.string.widget_title).uppercase()
    Row(modifier = GlanceModifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = text,
            style = TextStyle(color = palette.muted, fontSize = 11.sp, fontWeight = if (compactWithData) FontWeight.Medium else FontWeight.Bold),
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight(),
        )
        Spacer(GlanceModifier.width(24.dp))
    }
}

@Composable
private fun Bar(row: LimitRow, palette: WidgetPalette, width: Dp, height: Dp = 6.dp) {
    Box(modifier = GlanceModifier.width(width).height(height).background(palette.track).cornerRadius(height / 2)) {
        val fill = width * row.fraction
        if (row.fraction > 0f) {
            Box(
                modifier = GlanceModifier.width(fill.coerceAtLeast(height)).height(height)
                    .background(palette.level(row.level)).cornerRadius(height / 2),
            ) {}
        }
    }
}

@Composable
private fun ValueText(row: LimitRow, palette: WidgetPalette, fontSize: Float) {
    val context = LocalContext.current
    val numeric = row.kind == app.codexusage.widget.LimitKind.AVAILABLE || row.kind == app.codexusage.widget.LimitKind.EXHAUSTED
    Text(
        text = UsageText.value(context, row),
        style = TextStyle(
            color = if (numeric) palette.text else palette.muted,
            fontSize = (if (numeric) fontSize else fontSize - 3f).sp,
            fontWeight = if (numeric) FontWeight.Bold else FontWeight.Normal,
        ),
        maxLines = 1,
    )
}

@Composable
private fun LevelWord(row: LimitRow, palette: WidgetPalette) {
    val context = LocalContext.current
    UsageText.levelWord(context, row)?.let {
        Text(
            text = "$it  ",
            style = TextStyle(color = palette.level(row.level), fontSize = 11.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

/** Non-color cue for critical levels where there is no room for the "Low" word. */
@Composable
private fun CriticalMark(row: LimitRow, palette: WidgetPalette) {
    if (row.level == app.codexusage.usage.UsageLevel.CRITICAL) {
        Text(text = "! ", style = TextStyle(color = palette.level(row.level), fontSize = 13.sp, fontWeight = FontWeight.Bold), maxLines = 1)
    }
}

@Composable
private fun LimitBlock(row: LimitRow, palette: WidgetPalette, width: Dp, short: Boolean, countdown: Boolean, valueSize: Float = 14f) {
    val context = LocalContext.current
    Column(modifier = GlanceModifier.width(width).semantics { contentDescription = UsageText.rowDescription(context, row) }) {
        Row(modifier = GlanceModifier.width(width), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = UsageText.rowLabel(context, row, short),
                style = TextStyle(color = palette.text, fontSize = 13.sp),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            Spacer(GlanceModifier.width(6.dp))
            if (!short) LevelWord(row, palette) else CriticalMark(row, palette)
            ValueText(row, palette, valueSize)
        }
        Spacer(GlanceModifier.height(3.dp))
        if (row.kind == LimitKind.AVAILABLE || row.kind == LimitKind.EXHAUSTED) {
            Bar(row, palette, width, height = 5.dp)
        } else {
            // Keeps rows aligned without drawing an empty track that would read as 0 %.
            Spacer(GlanceModifier.height(5.dp))
        }
        if (countdown && (row.kind == LimitKind.AVAILABLE || row.kind == LimitKind.EXHAUSTED)) {
            Spacer(GlanceModifier.height(2.dp))
            Text(
                text = UsageText.countdown(context, row.countdown),
                style = TextStyle(color = palette.muted, fontSize = 11.sp),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun Footer(model: WidgetModel, palette: WidgetPalette, includePlan: Boolean, fontSize: Float = 11f) {
    val context = LocalContext.current
    val parts = mutableListOf<String>()
    when {
        model.syncing -> parts += context.getString(R.string.state_refreshing)
        model.error != null && (model.stale || model.error.isConnectivity()) -> parts += UsageText.shortError(context, model.error)
        model.stale -> parts += context.getString(R.string.state_stale)
    }
    model.updatedAtEpochMs?.let { parts += context.getString(R.string.updated_at, UsageText.time(context, it, Instant.ofEpochMilli(model.nowEpochMs))) }
    if (includePlan) parts += UsageText.plan(context, model.planType)
    Text(
        text = parts.joinToString(" · "),
        style = TextStyle(color = palette.muted, fontSize = fontSize.sp),
        maxLines = 1,
    )
}

private fun app.codexusage.data.SyncErrorCode.isConnectivity() =
    this == app.codexusage.data.SyncErrorCode.OFFLINE || this == app.codexusage.data.SyncErrorCode.TIMEOUT

@Composable
private fun ColumnScope.CompactBody(model: WidgetModel, palette: WidgetPalette, width: Dp) {
    Spacer(GlanceModifier.height(4.dp))
    LimitBlock(model.fiveHour, palette, width, short = true, countdown = false, valueSize = 13f)
    Spacer(GlanceModifier.height(6.dp))
    LimitBlock(model.weekly, palette, width, short = true, countdown = false, valueSize = 13f)
    Spacer(GlanceModifier.defaultWeight())
}

private fun compactStatus(context: android.content.Context, model: WidgetModel): String {
    val updated = model.updatedAtEpochMs?.let { UsageText.time(context, it, Instant.ofEpochMilli(model.nowEpochMs)) }
    val prefix = when {
        model.syncing -> context.getString(R.string.state_refreshing)
        model.error != null && model.error.isConnectivity() -> context.getString(R.string.state_offline)
        model.stale -> context.getString(R.string.state_stale)
        else -> null
    }
    return listOfNotNull(prefix, updated).joinToString(" · ")
}

@Composable
private fun ColumnScope.HorizontalBody(model: WidgetModel, palette: WidgetPalette, width: Dp) {
    val gap = 16.dp
    val column = (width - gap) / 2
    Spacer(GlanceModifier.height(2.dp))
    Row(modifier = GlanceModifier.fillMaxWidth()) {
        LimitBlock(model.fiveHour, palette, column, short = true, countdown = true)
        Spacer(GlanceModifier.width(gap))
        LimitBlock(model.weekly, palette, column, short = true, countdown = true)
    }
    Spacer(GlanceModifier.defaultWeight())
    Footer(model, palette, includePlan = true, fontSize = 10f)
}

@Composable
private fun ColumnScope.DetailedBody(model: WidgetModel, palette: WidgetPalette, width: Dp, extras: Int) {
    Spacer(GlanceModifier.height(8.dp))
    LimitBlock(model.fiveHour, palette, width, short = false, countdown = true)
    Spacer(GlanceModifier.height(10.dp))
    LimitBlock(model.weekly, palette, width, short = false, countdown = true)
    model.extras.take(extras).forEach { row ->
        Spacer(GlanceModifier.height(10.dp))
        LimitBlock(row, palette, width, short = false, countdown = true)
    }
    Spacer(GlanceModifier.defaultWeight())
    Footer(model, palette, includePlan = true)
}


@Composable
private fun ColumnScope.MessageBody(model: WidgetModel, palette: WidgetPalette) {
    val context = LocalContext.current
    val (title, hint) = when (model.status) {
        WidgetStatus.LOADING -> context.getString(R.string.widget_loading) to null
        WidgetStatus.NOT_CONFIGURED -> context.getString(R.string.widget_not_configured) to context.getString(R.string.widget_open_app)
        WidgetStatus.SIGNED_OUT -> context.getString(R.string.widget_signed_out) to context.getString(R.string.widget_open_app)
        WidgetStatus.SESSION_EXPIRED -> context.getString(R.string.widget_session_expired) to context.getString(R.string.widget_sign_in_again)
        WidgetStatus.NO_DATA -> when {
            model.syncing -> context.getString(R.string.widget_loading_usage) to null
            model.error != null -> UsageText.error(context, model.error) to null
            else -> context.getString(R.string.widget_no_data) to context.getString(R.string.widget_tap_refresh)
        }
        WidgetStatus.CONTENT -> "" to null
    }
    Spacer(GlanceModifier.defaultWeight())
    Text(text = title, style = TextStyle(color = palette.text, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 3)
    hint?.let {
        Spacer(GlanceModifier.height(4.dp))
        Text(text = it, style = TextStyle(color = palette.muted, fontSize = 11.sp), maxLines = 2)
    }
    Spacer(GlanceModifier.defaultWeight())
}

