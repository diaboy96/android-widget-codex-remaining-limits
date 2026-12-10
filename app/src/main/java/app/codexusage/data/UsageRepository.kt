package app.codexusage.data

import androidx.datastore.core.DataStore
import app.codexusage.auth.AuthException
import app.codexusage.auth.ExpiryReason
import app.codexusage.core.AppLog
import app.codexusage.core.Clock
import app.codexusage.network.ApiError
import app.codexusage.notify.AlertSink
import app.codexusage.notify.ThresholdEvaluator
import app.codexusage.notify.UsageAlert
import app.codexusage.usage.UsageSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.time.Duration

enum class SyncTrigger { MANUAL, APP_OPEN, PERIODIC, AFTER_SIGN_IN, RETRY, RESET_DUE }

sealed interface SyncResult {
    data object Success : SyncResult

    /** No request was made because the cached data is still fresh. */
    data object Skipped : SyncResult
    data class Failed(val code: SyncErrorCode, val transient: Boolean, val retryAfter: Duration? = null) : SyncResult
}

/** Where usage comes from: the Codex App Server. Returns the snapshot and the owning account ID. */
interface UsageSource {
    suspend fun fetchUsage(): Pair<UsageSnapshot, String?>
}

/** Notifies UI surfaces (widgets) that displayed state changed. */
fun interface DisplayRefresher {
    suspend fun refresh()
}

/**
 * Single source of truth for usage data. Synchronizations are deduplicated: concurrent callers
 * share one in-flight request, and the last good snapshot is kept on every kind of failure.
 */
class UsageRepository(
    private val cache: DataStore<CachedState>,
    private val source: UsageSource,
    private val settings: SettingsRepository,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val alerts: AlertSink,
    private val display: DisplayRefresher,
) {
    val state: Flow<CachedState> = cache.data.catch { e -> if (e is IOException) emit(CachedState()) else throw e }

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val lock = Mutex()
    private var inFlight: Deferred<SyncResult>? = null

    suspend fun current(): CachedState = state.first()

    suspend fun refresh(trigger: SyncTrigger): SyncResult {
        val job = lock.withLock {
            inFlight?.takeIf { it.isActive } ?: scope.async { runSync(trigger) }.also { inFlight = it }
        }
        val result = try {
            job.await()
        } catch (e: CancellationException) {
            // The shared sync was cancelled by clear(); only propagate if this caller was cancelled.
            if (!currentCoroutineContext().isActive) throw e
            return SyncResult.Skipped
        }
        // Even without a network request, re-render widgets so countdowns stay current.
        if (result == SyncResult.Skipped || (result as? SyncResult.Failed)?.code == SyncErrorCode.RATE_LIMITED) safeDisplayRefresh()
        return result
    }

    private suspend fun runSync(trigger: SyncTrigger): SyncResult {
        val before = current()
        val now = clock.now()
        val nowMs = now.toEpochMilli()
        val appSettings = settings.current()

        val lastSuccess = before.sync.lastSuccessEpochMs
        val freshFor = when (trigger) {
            SyncTrigger.APP_OPEN -> Duration.ofMinutes(appSettings.syncIntervalMinutes.toLong())
            SyncTrigger.PERIODIC, SyncTrigger.RETRY -> Duration.ofMinutes(2)
            // A passed reset time makes the cached data outdated, whatever its age.
            SyncTrigger.RESET_DUE -> Duration.ZERO
            SyncTrigger.MANUAL, SyncTrigger.AFTER_SIGN_IN -> Duration.ofSeconds(MIN_MANUAL_SPACING_SEC)
        }
        if (trigger != SyncTrigger.AFTER_SIGN_IN && before.snapshot != null && lastSuccess != null &&
            nowMs - lastSuccess in 0 until freshFor.toMillis()
        ) {
            return SyncResult.Skipped
        }
        before.sync.retryNotBeforeEpochMs?.let { notBefore ->
            if (nowMs < notBefore) {
                return SyncResult.Failed(SyncErrorCode.RATE_LIMITED, transient = true, Duration.ofMillis(notBefore - nowMs))
            }
        }

        _syncing.value = true
        safeDisplayRefresh()
        try {
            val (snapshot, accountId) = fetchWithAuthRetry()
            // Never compare against, or keep de-duplication state from, a different account.
            val sameAccount = before.accountId == null || before.accountId == accountId
            val previous = if (sameAccount) before.snapshot else null
            val previousNotifications = if (sameAccount) before.notifications else NotificationState()
            val (newAlerts, notificationState) =
                ThresholdEvaluator.evaluate(previous, snapshot, appSettings, previousNotifications)
            cache.updateData {
                it.copy(
                    accountId = accountId,
                    snapshot = snapshot,
                    sync = SyncStatus(lastAttemptEpochMs = nowMs, lastSuccessEpochMs = clock.now().toEpochMilli()),
                    notifications = notificationState.copy(authExpiryNotified = false),
                )
            }
            if (newAlerts.isNotEmpty()) alerts.post(newAlerts)
            return SyncResult.Success
        } catch (e: CancellationException) {
            throw e
        } catch (e: AuthException.Busy) {
            // A sign-in is using Codex right now; try again on the next trigger.
            return SyncResult.Skipped
        } catch (e: Exception) {
            val failure = classify(e)
            AppLog.w("Sync failed: ${failure.code}")
            recordFailure(failure, nowMs, e, appSettings)
            return failure
        } finally {
            _syncing.value = false
            safeDisplayRefresh()
        }
    }

    private suspend fun fetchWithAuthRetry(): Pair<UsageSnapshot, String?> = source.fetchUsage()

    private fun classify(e: Exception): SyncResult.Failed = when (e) {
        is AuthException.NotSignedIn -> SyncResult.Failed(SyncErrorCode.NOT_SIGNED_IN, transient = false)
        is AuthException.Busy -> SyncResult.Failed(SyncErrorCode.BUSY, transient = true)
        is AuthException.SessionExpired -> SyncResult.Failed(
            if (e.reason == ExpiryReason.SECURE_STORAGE) SyncErrorCode.SECURE_STORAGE else SyncErrorCode.SESSION_EXPIRED,
            transient = false,
        )
        is AuthException.Transient -> (e.cause as? ApiError)?.let { classify(it) }
            ?: SyncResult.Failed(SyncErrorCode.UNKNOWN, transient = true)
        is ApiError.Offline -> SyncResult.Failed(SyncErrorCode.OFFLINE, true)
        is ApiError.Timeout -> SyncResult.Failed(SyncErrorCode.TIMEOUT, true)
        is ApiError.Tls -> SyncResult.Failed(SyncErrorCode.TLS, true)
        is ApiError.Unauthorized -> SyncResult.Failed(SyncErrorCode.UNAUTHORIZED, false)
        is ApiError.Forbidden -> SyncResult.Failed(SyncErrorCode.FORBIDDEN, false)
        is ApiError.NotFound -> SyncResult.Failed(SyncErrorCode.NOT_FOUND, false)
        is ApiError.RateLimited -> SyncResult.Failed(SyncErrorCode.RATE_LIMITED, true, e.retryAfter)
        is ApiError.Server -> SyncResult.Failed(SyncErrorCode.SERVER, true)
        is ApiError.Http -> SyncResult.Failed(SyncErrorCode.HTTP, false)
        is ApiError.InvalidResponse -> SyncResult.Failed(SyncErrorCode.INVALID_RESPONSE, false)
        is ApiError.Blocked -> SyncResult.Failed(SyncErrorCode.BLOCKED, false)
        else -> SyncResult.Failed(SyncErrorCode.UNKNOWN, true)
    }

    private suspend fun recordFailure(failure: SyncResult.Failed, nowMs: Long, e: Exception, s: AppSettings) {
        val status = (e as? ApiError.Server)?.status ?: (e as? ApiError.Http)?.status
        val notBefore = when {
            failure.retryAfter != null -> nowMs + failure.retryAfter.toMillis()
            failure.code == SyncErrorCode.RATE_LIMITED -> nowMs + DEFAULT_RATE_LIMIT_BACKOFF_MS
            else -> null
        }
        val sessionLost = failure.code == SyncErrorCode.SESSION_EXPIRED || failure.code == SyncErrorCode.SECURE_STORAGE
        var notifyAuth = false
        cache.updateData { current ->
            notifyAuth = sessionLost && s.notificationsEnabled && s.notifyAuth && !current.notifications.authExpiryNotified
            current.copy(
                // The previous valid snapshot is intentionally kept.
                sync = current.sync.copy(
                    lastAttemptEpochMs = nowMs,
                    lastError = failure.code,
                    lastErrorHttpStatus = status,
                    lastErrorDetail = (e.cause ?: e).message?.let { app.codexusage.core.Redaction.redact(it).take(300) },
                    retryNotBeforeEpochMs = notBefore,
                ),
                notifications = if (sessionLost) current.notifications.copy(authExpiryNotified = true) else current.notifications,
            )
        }
        if (notifyAuth) alerts.post(listOf(UsageAlert.AuthExpired))
    }

    /** Removes all cached account data (used on sign-out and account change). */
    suspend fun clear() {
        // Stop an in-flight sync first so it cannot write data back after the reset.
        lock.withLock {
            inFlight?.cancelAndJoin()
            inFlight = null
            cache.updateData { CachedState() }
        }
        _syncing.value = false
        safeDisplayRefresh()
    }

    private suspend fun safeDisplayRefresh() {
        try {
            display.refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w("Display refresh failed", e)
        }
    }

    companion object {
        const val MIN_MANUAL_SPACING_SEC = 20L
        private const val DEFAULT_RATE_LIMIT_BACKOFF_MS = 5 * 60 * 1000L
    }
}
