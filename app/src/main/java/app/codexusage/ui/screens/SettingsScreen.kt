package app.codexusage.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.codexusage.BuildConfig
import app.codexusage.R
import app.codexusage.auth.AuthState
import app.codexusage.data.AppSettings
import app.codexusage.data.ThemeMode
import app.codexusage.ui.BackTopBar
import app.codexusage.ui.LabeledValue
import app.codexusage.ui.MainViewModel
import app.codexusage.ui.SectionCard
import app.codexusage.ui.SectionTitle
import app.codexusage.ui.UsageText

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(viewModel: MainViewModel, onBack: () -> Unit) {
    val settingsOrNull by viewModel.settings.collectAsStateWithLifecycle()
    val auth by viewModel.auth.collectAsStateWithLifecycle()
    val s = settingsOrNull ?: AppSettings()
    val context = LocalContext.current
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    var showLicenses by rememberSaveable { mutableStateOf(false) }
    if (showLicenses) LicensesDialog { showLicenses = false }

    // The setting to switch on once notification permission is granted (Android 13+).
    var pendingEnable by remember { mutableStateOf<(suspend app.codexusage.data.SettingsRepository.() -> Unit)?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingEnable
        pendingEnable = null
        if (granted && action != null) viewModel.update(action) else if (!granted) permissionDenied = true
    }

    /** Applies [on] when enabling, after asking for notification permission if needed; [off] otherwise. */
    fun withPermission(enable: Boolean, on: suspend app.codexusage.data.SettingsRepository.() -> Unit, off: suspend app.codexusage.data.SettingsRepository.() -> Unit) {
        if (!enable) {
            viewModel.update(off)
            return
        }
        val needsPermission = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingEnable = on
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.update(on)
        }
    }

    fun enableNotifications(enable: Boolean) =
        withPermission(enable, { setNotificationsEnabled(true) }, { setNotificationsEnabled(false) })

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text(stringResource(R.string.sign_out_confirm_title)) },
            text = { Text(stringResource(R.string.sign_out_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmSignOut = false
                    viewModel.signOut()
                }) { Text(stringResource(R.string.action_sign_out)) }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    Scaffold(topBar = { BackTopBar(stringResource(R.string.settings_title), onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionTitle(stringResource(R.string.settings_sync))
            SectionCard {
                Column(Modifier.selectableGroup()) {
                    AppSettings.INTERVALS.forEach { minutes ->
                        RadioRow(
                            label = pluralStringResource(R.plurals.minutes_value, minutes, minutes),
                            selected = s.syncIntervalMinutes == minutes,
                            onSelect = { viewModel.update { setSyncInterval(minutes) } },
                        )
                    }
                }
                Hint(stringResource(R.string.settings_sync_hint))
            }

            SectionTitle(stringResource(R.string.settings_appearance))
            SectionCard {
                Text(stringResource(R.string.settings_app_theme), style = MaterialTheme.typography.titleSmall)
                ThemePicker(s.theme) { viewModel.setTheme(it) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SwitchRow(stringResource(R.string.settings_dynamic_color), s.dynamicColor) { v -> viewModel.update { setDynamicColor(v) } }
                }
                SwitchRow(stringResource(R.string.settings_show_additional), s.showAdditional) { v -> viewModel.update { setShowAdditional(v) } }
                SwitchRow(stringResource(R.string.settings_show_dot), s.showDot) { v -> viewModel.update { setShowDot(v) } }
                Hint(stringResource(R.string.settings_show_dot_hint))
            }

            SectionTitle(stringResource(R.string.settings_widget))
            SectionCard {
                Text(stringResource(R.string.settings_widget_theme), style = MaterialTheme.typography.titleSmall)
                ThemePicker(s.widgetTheme) { m -> viewModel.update { setWidgetTheme(m) } }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SwitchRow(stringResource(R.string.settings_widget_dynamic), s.widgetDynamicColor) { v -> viewModel.update { setWidgetDynamicColor(v) } }
                    if (s.widgetDynamicColor && s.widgetTheme != ThemeMode.SYSTEM) Hint(stringResource(R.string.settings_widget_dynamic_hint))
                }
                SwitchRow(stringResource(R.string.settings_widget_additional), s.widgetShowAdditional) { v -> viewModel.update { setWidgetShowAdditional(v) } }
                Hint(stringResource(R.string.settings_widget_hint))
            }

            SectionTitle(stringResource(R.string.settings_notifications))
            SectionCard {
                SwitchRow(stringResource(R.string.settings_status_notification), s.statusNotification) { v ->
                    withPermission(v, { setStatusNotification(true) }, { setStatusNotification(false) })
                }
                Hint(stringResource(R.string.settings_status_notification_hint))
                SwitchRow(stringResource(R.string.settings_reset_notifications), s.notifyReset) { v ->
                    withPermission(v, { setNotifyReset(true) }, { setNotifyReset(false) })
                }
                if (s.notifyReset) {
                    SwitchRow(stringResource(R.string.settings_reset_sound), s.resetSound) { v -> viewModel.update { setResetSound(v) } }
                }
                Hint(stringResource(R.string.settings_reset_hint))
            }
            SectionCard {
                SwitchRow(stringResource(R.string.settings_notifications_enable), s.notificationsEnabled) { enableNotifications(it) }
                if (permissionDenied) Hint(stringResource(R.string.settings_notifications_denied))
                if (s.notificationsEnabled) {
                    SwitchRow(stringResource(R.string.settings_notify_five_hour), s.notifyFiveHour) { v -> viewModel.update { setNotifyFiveHour(v) } }
                    SwitchRow(stringResource(R.string.settings_notify_weekly), s.notifyWeekly) { v -> viewModel.update { setNotifyWeekly(v) } }
                    SwitchRow(stringResource(R.string.settings_notify_auth), s.notifyAuth) { v -> viewModel.update { setNotifyAuth(v) } }
                    Text(stringResource(R.string.settings_thresholds), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppSettings.THRESHOLD_CHOICES.forEach { t ->
                            val selected = t in s.thresholds
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val next = if (selected) s.thresholds - t else s.thresholds + t
                                    viewModel.update { setThresholds(next) }
                                },
                                label = { Text(stringResource(R.string.percent_value, t)) },
                            )
                        }
                    }
                    Hint(stringResource(R.string.settings_thresholds_hint))
                }
            }

            SectionTitle(stringResource(R.string.settings_account))
            SectionCard {
                when (val a = auth) {
                    is AuthState.SignedIn -> {
                        a.account.email?.let { LabeledValue(stringResource(R.string.account_email), it) }
                        LabeledValue(stringResource(R.string.account_plan), UsageText.plan(context, a.account.planType))
                        OutlinedButton(onClick = { confirmSignOut = true }) { Text(stringResource(R.string.action_sign_out)) }
                    }
                    is AuthState.SessionExpired -> {
                        Text(stringResource(R.string.session_expired_title))
                        OutlinedButton(onClick = { confirmSignOut = true }) { Text(stringResource(R.string.action_remove_account)) }
                    }
                    else -> Text(stringResource(R.string.not_signed_in))
                }
            }

            SectionTitle(stringResource(R.string.settings_privacy))
            SectionCard {
                Text(stringResource(R.string.privacy_summary), style = MaterialTheme.typography.bodyMedium)
            }

            SectionCard {
                LabeledValue(stringResource(R.string.app_version), BuildConfig.VERSION_NAME)
                TextButton(onClick = { showLicenses = true }) { Text(stringResource(R.string.open_source_licenses)) }
            }
        }
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun RadioRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = selected, onClick = onSelect, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked, onValueChange = onChange, role = Role.Switch),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun ThemePicker(current: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    Column(Modifier.selectableGroup()) {
        listOf(
            ThemeMode.SYSTEM to R.string.theme_system,
            ThemeMode.LIGHT to R.string.theme_light,
            ThemeMode.DARK to R.string.theme_dark,
        ).forEach { (mode, label) ->
            RadioRow(stringResource(label), current == mode) { onSelect(mode) }
        }
    }
}

/** Bundled license texts (app, Codex App Server with its NOTICE, third-party notices). */
@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var full by remember { mutableStateOf(false) }
    val lines = remember(full) {
        val names = if (full) {
            listOf("CODEX-THIRD-PARTY-LICENSES.txt")
        } else {
            listOf("THIRD_PARTY_NOTICES.md", "CODEX-NOTICE.txt", "APACHE-2.0.txt", "GPL-3.0.txt")
        }
        names.flatMap { name ->
            runCatching { context.assets.open("licenses/$name").bufferedReader().use { it.readLines() } }.getOrDefault(emptyList()) +
                listOf("", "────────", "")
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (full) R.string.licenses_codex_dependencies else R.string.open_source_licenses)) },
        text = {
            // Lazy list: the full Codex dependency notices are ~40 000 lines.
            androidx.compose.foundation.lazy.LazyColumn {
                items(lines.size) { i -> Text(lines[i], style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
        dismissButton = {
            TextButton(onClick = { full = !full }) {
                Text(stringResource(if (full) R.string.open_source_licenses else R.string.licenses_codex_dependencies))
            }
        },
    )
}
