package app.codexusage.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.codexusage.R
import app.codexusage.auth.AuthState
import app.codexusage.data.AppSettings
import app.codexusage.data.CachedState
import app.codexusage.data.SyncErrorCode
import app.codexusage.data.SyncResult
import app.codexusage.ui.LabeledValue
import app.codexusage.ui.LimitCard
import app.codexusage.ui.MainViewModel
import app.codexusage.ui.SectionCard
import app.codexusage.ui.SectionTitle
import app.codexusage.ui.UsageText
import app.codexusage.ui.openOfficialPage
import app.codexusage.usage.UsageSummary
import app.codexusage.widget.WidgetPresenter
import java.time.Instant


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: MainViewModel,
    onOpenSettings: () -> Unit,
    onSignIn: () -> Unit,
) {
    val auth by viewModel.auth.collectAsStateWithLifecycle()
    val cached by viewModel.cached.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    val settingsOrNull by viewModel.settings.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val settings = settingsOrNull ?: AppSettings()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val successText = stringResource(R.string.sync_success)
    val upToDateText = stringResource(R.string.sync_up_to_date)

    LaunchedEffect(Unit) {
        viewModel.syncResults.collect { result ->
            val text = when (result) {
                SyncResult.Success -> successText
                SyncResult.Skipped -> upToDateText
                is SyncResult.Failed -> UsageText.error(context, result.code)
            }
            snackbar.showSnackbar(text)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    if (auth is AuthState.SignedIn) {
                        if (syncing) {
                            CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
                        } else {
                            IconButton(onClick = viewModel::refresh) {
                                Icon(painterResource(R.drawable.ic_refresh), contentDescription = stringResource(R.string.action_refresh))
                            }
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.settings_title))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = syncing,
            onRefresh = { if (auth is AuthState.SignedIn) viewModel.refresh() },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            when (val a = auth) {
                AuthState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                AuthState.NotConfigured -> CenteredMessage(
                    title = stringResource(R.string.not_configured_title),
                    body = stringResource(R.string.not_configured_body),
                    action = null,
                    onAction = {},
                )
                AuthState.SignedOut -> CenteredMessage(
                    title = stringResource(R.string.signed_out_title),
                    body = stringResource(R.string.signed_out_body),
                    action = stringResource(R.string.sign_in_start),
                    onAction = onSignIn,
                )
                is AuthState.SessionExpired -> CenteredMessage(
                    title = stringResource(R.string.session_expired_title),
                    body = stringResource(
                        if (a.reason == app.codexusage.auth.ExpiryReason.SECURE_STORAGE) R.string.error_secure_storage else R.string.session_expired_body,
                    ),
                    action = stringResource(R.string.sign_in_again),
                    onAction = onSignIn,
                )
                is AuthState.SignedIn -> UsageContent(a, cached, settings, syncing, now)
            }
        }
    }
}

@Composable
private fun CenteredMessage(title: String, body: String, action: String?, onAction: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.Center) {
        item {
            SectionCard {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.padding(4.dp))
                if (action != null) Button(onClick = onAction) { Text(action) }
            }
        }
    }
}

@Composable
internal fun UsageContent(auth: AuthState.SignedIn, cached: CachedState?, settings: AppSettings, syncing: Boolean, now: Instant) {
    val context = LocalContext.current
    val snapshot = cached?.snapshot
    val model = WidgetPresenter.present(cached, auth, settings, syncing, now, includeExtras = settings.showAdditional)
    val summary = UsageSummary.from(snapshot)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { StatusBanner(cached, model.stale, model.resetPending, syncing) }
        if (isXiaomi()) item { AutostartHint() }
        if (snapshot == null) {
            item {
                SectionCard {
                    Text(
                        stringResource(if (syncing) R.string.widget_loading_usage else R.string.no_data_yet),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        } else {
            item { LimitCard(model.fiveHour) }
            item { LimitCard(model.weekly) }
            if (settings.showDot && summary.dot != null) {
                item { SectionTitle(stringResource(R.string.dot_title)) }
                WidgetPresenter.groupRows(summary.dot, now).forEach { row -> item { LimitCard(row.copy(name = null)) } }
            }
            if (settings.showAdditional) {
                val extraRows = summary.otherMainWindows.map { WidgetPresenter.row(null, it, now) } +
                    summary.additional.flatMap { WidgetPresenter.groupRows(it, now) }
                if (extraRows.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.additional_limits)) }
                    extraRows.forEach { row -> item { LimitCard(row) } }
                }
                item { AccountExtras(snapshot) }
            }
        }
        item {
            SectionCard {
                Text(UsageText.plan(context, model.planType), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                auth.account.email?.let { Text(stringResource(R.string.signed_in_as, it), style = MaterialTheme.typography.bodyMedium) }
                auth.account.accountId?.let {
                    Text(
                        stringResource(R.string.workspace_id, maskId(it)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            SectionCard {
                LabeledValue(
                    stringResource(R.string.last_successful_refresh),
                    cached?.sync?.lastSuccessEpochMs?.let { UsageText.time(context, it, now) } ?: stringResource(R.string.never),
                )
                cached?.sync?.lastAttemptEpochMs?.let {
                    LabeledValue(stringResource(R.string.last_attempt), UsageText.time(context, it, now))
                }
                LabeledValue(stringResource(R.string.sync_interval), pluralStringResource(R.plurals.minutes_value, settings.syncIntervalMinutes, settings.syncIntervalMinutes))
            }
        }
        item { Spacer(Modifier.padding(8.dp)) }
    }
}

@Composable
private fun StatusBanner(cached: CachedState?, stale: Boolean, resetPending: Boolean, syncing: Boolean) {
    val context = LocalContext.current
    val error = cached?.sync?.lastError
    val text = when {
        syncing -> stringResource(R.string.state_refreshing)
        error != null -> UsageText.error(context, error, cached.sync.lastErrorHttpStatus) +
            (cached.sync.lastErrorDetail?.let { "\n$it" } ?: "") +
            if (cached.snapshot != null && error != SyncErrorCode.SESSION_EXPIRED) "\n" + stringResource(R.string.showing_last_data) else ""
        resetPending -> stringResource(R.string.reset_pending_banner)
        stale -> stringResource(R.string.state_stale_detail)
        else -> null
    } ?: return
    val container = if (error != null && !syncing) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    val onContainer = if (error != null && !syncing) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
    androidx.compose.material3.Surface(color = container, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, color = onContainer, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun AccountExtras(snapshot: app.codexusage.usage.UsageSnapshot) {
    // Only meaningful values: an empty balance or zero banked resets is noise, not information.
    val credits = snapshot.credits?.takeIf { c ->
        c.unlimited == true || c.hasCredits == true || (c.balance != null && c.balance.toDoubleOrNull() != 0.0)
    }
    val spend = snapshot.spendControl?.takeIf { it.reached == true || it.remainingPercent != null }
    val reached = snapshot.limitReachedType
    val resets = snapshot.resetCreditsAvailable?.takeIf { it > 0 }
    if (credits == null && spend == null && reached == null && resets == null) return
    SectionCard {
        Text(stringResource(R.string.account_allowances), style = MaterialTheme.typography.titleMedium)
        credits?.let { c ->
            val value = when {
                c.unlimited == true -> stringResource(R.string.status_unlimited)
                c.balance != null -> c.balance
                c.hasCredits == false -> stringResource(R.string.credits_none)
                else -> stringResource(R.string.status_unavailable)
            }
            LabeledValue(stringResource(R.string.credits), value)
        }
        resets?.let { LabeledValue(stringResource(R.string.reset_credits), it.toString()) }
        spend?.let { s ->
            s.remainingPercent?.let { LabeledValue(stringResource(R.string.spend_limit), stringResource(R.string.percent_remaining_value, it.toInt())) }
            if (s.reached == true) Text(stringResource(R.string.spend_limit_reached), color = MaterialTheme.colorScheme.error)
        }
        reached?.let { Text(reachedText(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun reachedText(type: String): String = when (type) {
    "rate_limit_reached" -> stringResource(R.string.reached_rate_limit)
    "workspace_owner_credits_depleted", "workspace_member_credits_depleted" -> stringResource(R.string.reached_credits_depleted)
    "workspace_owner_usage_limit_reached", "workspace_member_usage_limit_reached" -> stringResource(R.string.reached_workspace_limit)
    else -> stringResource(R.string.reached_generic)
}

private fun maskId(id: String): String = if (id.length <= 8) id else "…" + id.takeLast(6)

/** Signed-in dashboard body without the scaffold; used for rendering checks and screenshots. */
@Composable
fun DashboardPreviewContent(auth: AuthState.SignedIn, cached: CachedState?, settings: AppSettings, syncing: Boolean, now: Instant) =
    UsageContent(auth, cached, settings, syncing, now)

private fun isXiaomi(): Boolean =
    android.os.Build.MANUFACTURER.lowercase(java.util.Locale.ROOT) in setOf("xiaomi", "redmi", "poco")

/** MIUI blocks WorkManager jobs unless "Autostart" is enabled for the app; offer a shortcut. */
@Composable
private fun AutostartHint() {
    val context = LocalContext.current
    SectionCard {
        Text(stringResource(R.string.miui_autostart_title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.miui_autostart_body), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = {
            val miui = android.content.Intent().setComponent(
                android.content.ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            val fallback = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(android.net.Uri.fromParts("package", context.packageName, null))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(miui) }.onFailure { runCatching { context.startActivity(fallback) } }
        }) { Text(stringResource(R.string.miui_autostart_action)) }
    }
}
