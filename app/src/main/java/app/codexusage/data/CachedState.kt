package app.codexusage.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import app.codexusage.usage.UsageSnapshot
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/** Reason the most recent synchronization failed. Contains no response bodies or credentials. */
@Serializable
enum class SyncErrorCode {
    OFFLINE, TIMEOUT, TLS, UNAUTHORIZED, FORBIDDEN, NOT_FOUND, RATE_LIMITED, SERVER, HTTP,
    INVALID_RESPONSE, SESSION_EXPIRED, SECURE_STORAGE, NOT_SIGNED_IN, BLOCKED, BUSY, UNKNOWN
}

@Serializable
data class SyncStatus(
    val lastAttemptEpochMs: Long? = null,
    val lastSuccessEpochMs: Long? = null,
    val lastError: SyncErrorCode? = null,
    val lastErrorHttpStatus: Int? = null,
    /** Redacted message from Codex for the last failure, shown to make errors actionable. */
    val lastErrorDetail: String? = null,
    /** Do not contact the backend before this time (from Retry-After). */
    val retryNotBeforeEpochMs: Long? = null,
)

@Serializable
data class NotificationState(
    /** Thresholds already notified, keyed by `<kind>@<resetAt>` so each window period alerts once. */
    val sentThresholds: Map<String, Set<Int>> = emptyMap(),
    val authExpiryNotified: Boolean = false,
    /** Last confirmed reset already announced per window kind (new period's reset time). */
    val notifiedResets: Map<String, Long> = emptyMap(),
)

/** Everything persisted about usage. Schema-versioned; unreadable data is discarded, never guessed. */
@Serializable
data class CachedState(
    val version: Int = CURRENT_VERSION,
    /** Account the snapshot belongs to; data of another account is never reused. */
    val accountId: String? = null,
    val snapshot: UsageSnapshot? = null,
    val sync: SyncStatus = SyncStatus(),
    val notifications: NotificationState = NotificationState(),
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}

object CachedStateSerializer : Serializer<CachedState> {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    override val defaultValue: CachedState = CachedState()

    override suspend fun readFrom(input: InputStream): CachedState {
        val text = input.readBytes().decodeToString()
        if (text.isBlank()) return defaultValue
        val state = try {
            json.decodeFromString(CachedState.serializer(), text)
        } catch (e: Exception) {
            throw CorruptionException("Usage cache is corrupted", e)
        }
        return if (state.version != CachedState.CURRENT_VERSION) defaultValue else state
    }

    override suspend fun writeTo(t: CachedState, output: OutputStream) {
        output.write(json.encodeToString(CachedState.serializer(), t).encodeToByteArray())
    }
}
