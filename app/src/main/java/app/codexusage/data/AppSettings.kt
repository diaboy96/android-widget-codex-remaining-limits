package app.codexusage.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val syncIntervalMinutes: Int = DEFAULT_INTERVAL,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val widgetTheme: ThemeMode = ThemeMode.SYSTEM,
    val widgetDynamicColor: Boolean = false,
    val widgetShowAdditional: Boolean = false,
    val showAdditional: Boolean = true,
    val showDot: Boolean = true,
    val notificationsEnabled: Boolean = false,
    val notifyFiveHour: Boolean = true,
    val notifyWeekly: Boolean = true,
    val notifyReset: Boolean = false,
    val notifyAuth: Boolean = true,
    /** Sound for confirmed limit resets (separate channel; system volume and DND still apply). */
    val resetSound: Boolean = true,
    /** Optional ongoing notification with both limits and local countdowns. */
    val statusNotification: Boolean = false,
    val thresholds: Set<Int> = DEFAULT_THRESHOLDS,
) {
    companion object {
        const val DEFAULT_INTERVAL = 15
        val INTERVALS = listOf(15, 30, 60, 120)
        val DEFAULT_THRESHOLDS = setOf(20, 10, 0)
        val THRESHOLD_CHOICES = listOf(50, 30, 20, 10, 5, 0)
    }
}

class SettingsRepository(private val store: DataStore<Preferences>) {
    private object Keys {
        val interval = intPreferencesKey("sync_interval_minutes")
        val theme = stringPreferencesKey("theme")
        val dynamic = booleanPreferencesKey("dynamic_color")
        val widgetTheme = stringPreferencesKey("widget_theme")
        val widgetDynamic = booleanPreferencesKey("widget_dynamic_color")
        val widgetAdditional = booleanPreferencesKey("widget_show_additional")
        val showAdditional = booleanPreferencesKey("show_additional")
        val showDot = booleanPreferencesKey("show_dot")
        val notifications = booleanPreferencesKey("notifications_enabled")
        val notifyFiveHour = booleanPreferencesKey("notify_five_hour")
        val notifyWeekly = booleanPreferencesKey("notify_weekly")
        val notifyReset = booleanPreferencesKey("notify_reset")
        val notifyAuth = booleanPreferencesKey("notify_auth")
        val resetSound = booleanPreferencesKey("reset_sound")
        val statusNotification = booleanPreferencesKey("status_notification")
        val thresholds = stringSetPreferencesKey("thresholds")
        val accountEmail = stringPreferencesKey("account_email")
        val accountPlan = stringPreferencesKey("account_plan")
        val accountId = stringPreferencesKey("account_id")
    }

    /** Last account reported by Codex; shown while no fresh read is available. */
    suspend fun account(): app.codexusage.auth.AccountInfo {
        val p = store.data.catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }.first()
        return app.codexusage.auth.AccountInfo(p[Keys.accountEmail], p[Keys.accountPlan], p[Keys.accountId])
    }

    suspend fun setAccount(account: app.codexusage.auth.AccountInfo?) {
        store.edit { p ->
            fun put(key: androidx.datastore.preferences.core.Preferences.Key<String>, v: String?) {
                if (v == null) p.remove(key) else p[key] = v
            }
            put(Keys.accountEmail, account?.email)
            put(Keys.accountPlan, account?.planType)
            put(Keys.accountId, account?.accountId)
        }
    }

    val settings: Flow<AppSettings> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p -> fromPreferences(p) }

    suspend fun current(): AppSettings = settings.first()

    private fun fromPreferences(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            syncIntervalMinutes = p[Keys.interval]?.takeIf { it in AppSettings.INTERVALS } ?: d.syncIntervalMinutes,
            theme = p[Keys.theme].toTheme(),
            dynamicColor = p[Keys.dynamic] ?: d.dynamicColor,
            widgetTheme = p[Keys.widgetTheme].toTheme(),
            widgetDynamicColor = p[Keys.widgetDynamic] ?: d.widgetDynamicColor,
            widgetShowAdditional = p[Keys.widgetAdditional] ?: d.widgetShowAdditional,
            showAdditional = p[Keys.showAdditional] ?: d.showAdditional,
            showDot = p[Keys.showDot] ?: d.showDot,
            notificationsEnabled = p[Keys.notifications] ?: d.notificationsEnabled,
            notifyFiveHour = p[Keys.notifyFiveHour] ?: d.notifyFiveHour,
            notifyWeekly = p[Keys.notifyWeekly] ?: d.notifyWeekly,
            notifyReset = p[Keys.notifyReset] ?: d.notifyReset,
            notifyAuth = p[Keys.notifyAuth] ?: d.notifyAuth,
            resetSound = p[Keys.resetSound] ?: d.resetSound,
            statusNotification = p[Keys.statusNotification] ?: d.statusNotification,
            thresholds = p[Keys.thresholds]?.mapNotNull { it.toIntOrNull() }?.filter { it in 0..100 }?.toSet() ?: d.thresholds,
        )
    }

    private fun String?.toTheme(): ThemeMode = runCatching { ThemeMode.valueOf(this ?: "") }.getOrDefault(ThemeMode.SYSTEM)

    suspend fun setSyncInterval(minutes: Int) {
        require(minutes in AppSettings.INTERVALS)
        store.edit { it[Keys.interval] = minutes }
    }

    suspend fun setTheme(mode: ThemeMode) = store.edit { it[Keys.theme] = mode.name }
    suspend fun setDynamicColor(enabled: Boolean) = store.edit { it[Keys.dynamic] = enabled }
    suspend fun setWidgetTheme(mode: ThemeMode) = store.edit { it[Keys.widgetTheme] = mode.name }
    suspend fun setWidgetDynamicColor(enabled: Boolean) = store.edit { it[Keys.widgetDynamic] = enabled }
    suspend fun setWidgetShowAdditional(enabled: Boolean) = store.edit { it[Keys.widgetAdditional] = enabled }
    suspend fun setShowAdditional(enabled: Boolean) = store.edit { it[Keys.showAdditional] = enabled }
    suspend fun setShowDot(enabled: Boolean) = store.edit { it[Keys.showDot] = enabled }
    suspend fun setNotificationsEnabled(enabled: Boolean) = store.edit { it[Keys.notifications] = enabled }
    suspend fun setNotifyFiveHour(enabled: Boolean) = store.edit { it[Keys.notifyFiveHour] = enabled }
    suspend fun setNotifyWeekly(enabled: Boolean) = store.edit { it[Keys.notifyWeekly] = enabled }
    suspend fun setNotifyReset(enabled: Boolean) = store.edit { it[Keys.notifyReset] = enabled }
    suspend fun setNotifyAuth(enabled: Boolean) = store.edit { it[Keys.notifyAuth] = enabled }
    suspend fun setResetSound(enabled: Boolean) = store.edit { it[Keys.resetSound] = enabled }
    suspend fun setStatusNotification(enabled: Boolean) = store.edit { it[Keys.statusNotification] = enabled }
    suspend fun setThresholds(values: Set<Int>) =
        store.edit { p -> p[Keys.thresholds] = values.filter { it in 0..100 }.map { it.toString() }.toSet() }
}
