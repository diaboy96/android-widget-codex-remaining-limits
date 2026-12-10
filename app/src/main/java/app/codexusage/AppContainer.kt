package app.codexusage

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.work.WorkManager
import app.codexusage.auth.AuthState
import app.codexusage.codex.CodexAccountService
import app.codexusage.codex.CodexRuntime
import app.codexusage.core.Clock
import app.codexusage.core.SystemClock
import app.codexusage.core.bestEffort
import app.codexusage.data.CachedState
import app.codexusage.data.CachedStateSerializer
import app.codexusage.data.SettingsRepository
import app.codexusage.data.SyncTrigger
import app.codexusage.data.UsageRepository
import app.codexusage.notify.UsageNotifier
import app.codexusage.security.KeystoreSecretCipher
import app.codexusage.sync.SyncScheduler
import app.codexusage.widget.UsageWidgetReceiver
import app.codexusage.widget.WidgetPresenter
import app.codexusage.sync.CountdownTicker
import app.codexusage.usage.Staleness
import app.codexusage.widget.WidgetUpdater
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Duration
import java.time.Instant

/** Manual dependency container. One instance per process, owned by [CodexUsageApp]. */
class AppContainer(context: Context, val clock: Clock = SystemClock) {
    private val appContext = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ready = CompletableDeferred<Unit>()
    private val widgetUpdater = WidgetUpdater(appContext)


    val settingsRepository = SettingsRepository(
        PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            produceFile = { File(appContext.noBackupFilesDir, "datastore/settings.preferences_pb") },
        ),
    )

    private val cacheStore = DataStoreFactory.create(
        serializer = CachedStateSerializer,
        corruptionHandler = ReplaceFileCorruptionHandler { CachedState() },
        produceFile = { File(appContext.noBackupFilesDir, "datastore/usage_cache.json") },
    )

    private val codexRuntime = CodexRuntime(appContext, KeystoreSecretCipher())
    val authManager = CodexAccountService(codexRuntime, settingsRepository, clock, scope)
    val notifier = UsageNotifier(appContext)
    val syncScheduler = SyncScheduler(WorkManager.getInstance(appContext))

    val usageRepository = UsageRepository(
        cache = cacheStore,
        source = authManager,
        settings = settingsRepository,
        clock = clock,
        scope = scope,
        alerts = notifier,
        display = { refreshDisplays() },
    )

    init {
        authManager.onSignedIn = {
            // A new sign-in: drop any data from a previous account before the first sync.
            usageRepository.clear()
            notifier.cancelAll()
            syncScheduler.schedulePeriodic(settingsRepository.current().syncIntervalMinutes, replace = true)
            scope.launch { usageRepository.refresh(SyncTrigger.AFTER_SIGN_IN) }
        }
    }

    fun start() {
        notifier.createChannels()
        scope.launch {
            try {
                authManager.load()
            } finally {
                // Widgets and workers wait on this; never leave them hanging.
                ready.complete(Unit)
            }
            if (authManager.state.value is AuthState.SignedIn) {
                // UPDATE (not KEEP) re-registers the job with the system scheduler on every process
                // start, so a lost JobScheduler entry heals itself; the period's timing is kept.
                syncScheduler.schedulePeriodic(settingsRepository.current().syncIntervalMinutes, replace = true)
            }
        }
        scope.launch {
            // Apply notification-related settings immediately (status notification, reset sound).
            settingsRepository.settings.map { it.statusNotification to it.resetSound }.distinctUntilChanged().collect { (_, sound) ->
                notifier.resetSound = sound
                awaitReady()
                bestEffort { refreshDisplays() }
            }
        }
        scope.launch {
            // Apply interval changes to the existing periodic work.
            settingsRepository.settings.map { it.syncIntervalMinutes }.distinctUntilChanged().drop(1).collect { minutes ->
                awaitReady()
                if (authManager.state.value is AuthState.SignedIn) syncScheduler.schedulePeriodic(minutes, replace = true)
            }
        }
        scope.launch {
            // Keep widgets in sync with authentication changes (sign-out, expiry).
            authManager.state.drop(1).collect { state ->
                // No point waking up every interval for an account that must sign in again.
                if (state is AuthState.SessionExpired) syncScheduler.cancelAll()
                bestEffort { refreshDisplays() }
            }
        }
    }

    suspend fun awaitReady() = ready.await()

    /** Re-renders widgets and the status notification from cached data, then arms the minute tick. */
    suspend fun refreshDisplays() {
        widgetUpdater.refresh()
        val settings = settingsRepository.current()
        val signedIn = authManager.state.value is AuthState.SignedIn
        if (settings.statusNotification && signedIn) {
            val model = WidgetPresenter.present(usageRepository.current(), authManager.state.value, settings, usageRepository.syncing.value, clock.now())
            notifier.showStatus(model)
        } else {
            notifier.cancelStatus()
        }
        val hasWidgets = AppWidgetManager.getInstance(appContext)
            .getAppWidgetIds(ComponentName(appContext, UsageWidgetReceiver::class.java)).isNotEmpty()
        if (signedIn && (hasWidgets || settings.statusNotification)) CountdownTicker.schedule(appContext)
        else CountdownTicker.cancel(appContext)
    }

    /**
     * Minute tick: updates countdowns locally. Once a reset time has passed, the backend is asked
     * to confirm the reset (at most every [RESET_CHECK_SPACING]); nothing is assumed locally.
     */
    suspend fun onTick() {
        refreshDisplays()
        if (authManager.state.value !is AuthState.SignedIn) return
        val cached = usageRepository.current()
        val now = clock.now()
        val lastAttempt = cached.sync.lastAttemptEpochMs ?: 0
        if (Staleness.hasPassedReset(now, cached.snapshot) && now.toEpochMilli() - lastAttempt > RESET_CHECK_SPACING.toMillis()) {
            usageRepository.refresh(SyncTrigger.RESET_DUE)
        }
    }

    /** Completes even if the caller is cancelled (e.g. the screen is closed during revocation). */
    suspend fun signOut() = withContext(NonCancellable) {
        syncScheduler.cancelAll()
        CountdownTicker.cancel(appContext)
        usageRepository.clear()
        notifier.cancelAll()
        authManager.signOut()
    }

    private companion object {
        /** Minimum time between backend checks while a passed reset awaits confirmation. */
        val RESET_CHECK_SPACING: Duration = Duration.ofMinutes(2)
    }
}
