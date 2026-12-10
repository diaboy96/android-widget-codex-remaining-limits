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
                syncScheduler.schedulePeriodic(settingsRepository.current().syncIntervalMinutes)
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

    /** Re-renders all widgets and schedules the next network-free re-render. */
    suspend fun refreshDisplays() {
        widgetUpdater.refresh()
        scheduleNextRender()
    }

    private suspend fun scheduleNextRender() {
        val manager = AppWidgetManager.getInstance(appContext)
        val hasWidgets = manager.getAppWidgetIds(ComponentName(appContext, UsageWidgetReceiver::class.java)).isNotEmpty()
        if (!hasWidgets || authManager.state.value !is AuthState.SignedIn) return
        val cached = usageRepository.current()
        val snapshot = cached.snapshot ?: return
        val now = clock.now()
        val interval = settingsRepository.current().syncIntervalMinutes
        val candidates = buildList {
            snapshot.main?.windows.orEmpty().mapNotNullTo(this) { w ->
                w.resetAtEpochSec?.let { Instant.ofEpochSecond(it).plusSeconds(5) }
            }
            add(Instant.ofEpochMilli(snapshot.fetchedAtEpochMs).plus(Duration.ofMinutes(interval * 2L + 10)).plusSeconds(5))
            add(now.plus(MAX_RENDER_GAP))
        }
        val next = candidates.filter { it.isAfter(now) }.minOrNull() ?: return
        syncScheduler.scheduleRender(Duration.between(now, next))
    }

    /** Completes even if the caller is cancelled (e.g. the screen is closed during revocation). */
    suspend fun signOut() = withContext(NonCancellable) {
        syncScheduler.cancelAll()
        usageRepository.clear()
        notifier.cancelAll()
        authManager.signOut()
    }

    private companion object {
        /** Upper bound between network-free widget re-renders, so countdowns stay accurate. */
        val MAX_RENDER_GAP: Duration = Duration.ofMinutes(30)
    }
}
