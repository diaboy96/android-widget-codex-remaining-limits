package app.codexusage.codex

import app.codexusage.auth.AccountInfo
import app.codexusage.auth.AuthException
import app.codexusage.auth.AuthState
import app.codexusage.auth.ExpiryReason
import app.codexusage.auth.LoginError
import app.codexusage.auth.LoginState
import app.codexusage.core.AppLog
import app.codexusage.core.Clock
import app.codexusage.data.SettingsRepository
import app.codexusage.data.UsageSource
import app.codexusage.network.ApiError
import app.codexusage.security.SecureStorageException
import app.codexusage.usage.UsageParseException
import app.codexusage.usage.UsageSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.util.Locale

/**
 * Sign-in, sign-out and usage reads through the official Codex App Server:
 * `account/login/start` (`chatgptDeviceCode`), `account/read`, `account/rateLimits/read` and
 * `account/logout`. Codex itself owns the OAuth tokens and refreshes them.
 */
class CodexAccountService(
    private val runtime: CodexRuntime,
    private val settings: SettingsRepository,
    private val clock: Clock,
    private val scope: CoroutineScope,
) : UsageSource {
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    private val _login = MutableStateFlow<LoginState>(LoginState.Idle)
    val login: StateFlow<LoginState> = _login.asStateFlow()
    private var loginJob: Job? = null

    /** Invoked after a successful sign-in (account data reset, first sync). */
    var onSignedIn: suspend () -> Unit = {}

    suspend fun load() {
        _state.value = when {
            !runtime.isSupported -> AuthState.NotConfigured
            !runtime.hasCredentials -> AuthState.SignedOut
            else -> AuthState.SignedIn(settings.account())
        }
    }

    // ---- usage -------------------------------------------------------------------------------

    override suspend fun fetchUsage(): Pair<UsageSnapshot, String?> {
        if (!runtime.isSupported) throw AuthException.NotSignedIn()
        if (!runtime.hasCredentials) {
            _state.value = AuthState.SignedOut
            throw AuthException.NotSignedIn()
        }
        if (runtime.isBusy) throw AuthException.Busy()
        try {
            return runtime.session { server ->
                val account = parseAccount(server.request("account/read", buildJsonObject { put("refreshToken", false) }))
                    ?: throw AuthException.SessionExpired(ExpiryReason.UNAUTHORIZED)
                rememberAccount(account)
                val result = server.request("account/rateLimits/read", buildJsonObject { put("excludeResetCreditDetails", true) })
                RateLimitsMapper.map(result, clock.now().toEpochMilli()) to account.accountId
            }
        } catch (e: AuthException.SessionExpired) {
            _state.value = AuthState.SessionExpired(settings.account(), e.reason)
            throw e
        } catch (e: SecureStorageException) {
            if (e.permanent) {
                _state.value = AuthState.SessionExpired(null, ExpiryReason.SECURE_STORAGE)
                throw AuthException.SessionExpired(ExpiryReason.SECURE_STORAGE)
            }
            throw AuthException.Transient(e)
        } catch (e: UsageParseException) {
            throw ApiError.InvalidResponse(e.message ?: "schema")
        } catch (e: TimeoutCancellationException) {
            throw ApiError.Timeout()
        } catch (e: AppServerException) {
            throw classify(e)
        }
    }

    private suspend fun rememberAccount(account: AccountInfo) {
        if (settings.account() != account) settings.setAccount(account)
        if (_state.value !is AuthState.SignedIn || (_state.value as AuthState.SignedIn).account != account) {
            _state.value = AuthState.SignedIn(account)
        }
    }

    private fun parseAccount(result: JsonElement): AccountInfo? {
        val account = (result as? JsonObject)?.get("account") as? JsonObject ?: return null
        val type = (account["type"] as? JsonPrimitive)?.contentOrNull
        if (type != "chatgpt") return null
        return AccountInfo(
            email = (account["email"] as? JsonPrimitive)?.contentOrNull,
            planType = (account["planType"] as? JsonPrimitive)?.contentOrNull,
            accountId = ((result["userId"] as? JsonPrimitive)?.contentOrNull),
        )
    }

    /** Maps App Server error messages (which wrap backend HTTP failures) to the app's error types. */
    private fun classify(e: AppServerException): Exception {
        val m = e.message.orEmpty().lowercase(Locale.ROOT)
        AppLog.w("Codex App Server error: ${e.message}")
        return when {
            listOf("401", "unauthorized", "refresh token", "sign in again", "log in again", "login again", "expired", "not logged in", "authentication required")
                .any { it in m } -> {
                _state.value = AuthState.SessionExpired(null, ExpiryReason.REFRESH_REJECTED)
                AuthException.SessionExpired(ExpiryReason.REFRESH_REJECTED)
            }
            "403" in m || "forbidden" in m -> ApiError.Forbidden()
            "404" in m -> ApiError.NotFound()
            "429" in m || "too many requests" in m || "rate limit" in m -> ApiError.RateLimited(null)
            "timed out" in m || "timeout" in m -> ApiError.Timeout()
            listOf("dns", "connect", "network", "sending request", "unreachable", "proxy").any { it in m } -> ApiError.Offline()
            "missing" in m && "binary" in m -> AuthException.NotSignedIn()
            listOf("500", "502", "503", "504").any { it in m } -> ApiError.Server(500)
            else -> AuthException.Transient(e)
        }
    }

    // ---- sign-in -----------------------------------------------------------------------------

    fun startLogin() {
        if (loginJob?.isActive == true) return
        if (!runtime.isSupported) {
            _login.value = LoginState.Failed(LoginError.NOT_CONFIGURED)
            return
        }
        loginJob = scope.launch { runLogin() }
    }

    fun cancelLogin() {
        loginJob?.cancel()
        loginJob = null
        _login.value = LoginState.Idle
    }

    fun resetLogin() {
        if (loginJob?.isActive != true) _login.value = LoginState.Idle
    }

    private suspend fun runLogin() {
        _login.value = LoginState.RequestingCode
        try {
            val account = runtime.session { server ->
                val start = server.request("account/login/start", buildJsonObject { put("type", "chatgptDeviceCode") }) as? JsonObject
                    ?: throw AppServerException(null, "Unexpected sign-in response")
                val loginId = (start["loginId"] as? JsonPrimitive)?.contentOrNull
                val userCode = (start["userCode"] as? JsonPrimitive)?.contentOrNull
                val url = (start["verificationUrl"] as? JsonPrimitive)?.contentOrNull
                if (userCode == null || url == null) throw AppServerException(null, "Sign-in code missing in response")
                _login.value = LoginState.AwaitingApproval(userCode, url, clock.now().plusMillis(LOGIN_TIMEOUT_MS))
                val done = withTimeoutOrNull(LOGIN_TIMEOUT_MS) {
                    server.notifications.first { n ->
                        val method = (n["method"] as? JsonPrimitive)?.contentOrNull
                        val params = n["params"] as? JsonObject
                        val id = (params?.get("loginId") as? JsonPrimitive)?.contentOrNull
                        method == "account/login/completed" && (id == null || loginId == null || id == loginId)
                    }
                } ?: throw LoginExpired()
                val params = done["params"] as? JsonObject
                val success = (params?.get("success") as? JsonPrimitive)?.contentOrNull == "true"
                if (!success) {
                    throw AppServerException(null, (params?.get("error") as? JsonPrimitive)?.contentOrNull ?: "Sign-in was not completed")
                }
                _login.value = LoginState.Exchanging
                parseAccount(server.request("account/read", buildJsonObject { put("refreshToken", false) }))
                    ?: throw AppServerException(null, "Signed in, but Codex reports no ChatGPT account")
            }
            withContext(NonCancellable) {
                settings.setAccount(account)
                _state.value = AuthState.SignedIn(account)
                onSignedIn()
            }
            _login.value = LoginState.Success(account)
        } catch (e: CancellationException) {
            throw e
        } catch (e: LoginExpired) {
            _login.value = LoginState.Failed(LoginError.EXPIRED)
        } catch (e: SecureStorageException) {
            _login.value = LoginState.Failed(LoginError.SECURE_STORAGE)
        } catch (e: Exception) {
            val detail = e.message
            AppLog.w("Sign-in failed: $detail")
            val m = detail.orEmpty().lowercase(Locale.ROOT)
            val kind = when {
                "device code" in m && ("not enabled" in m || "not available" in m || "404" in m) -> LoginError.DEVICE_AUTH_DISABLED
                "429" in m || "too many" in m -> LoginError.RATE_LIMITED
                listOf("dns", "connect", "network", "sending request", "timed out", "proxy").any { it in m } -> LoginError.NETWORK
                else -> LoginError.REJECTED
            }
            _login.value = LoginState.Failed(kind, detail)
        }
    }

    private class LoginExpired : Exception()

    // ---- sign-out ----------------------------------------------------------------------------

    suspend fun signOut() = withContext(NonCancellable) {
        cancelLogin()
        if (runtime.isSupported && runtime.hasCredentials) {
            // Lets Codex revoke its tokens; local data is removed regardless of the outcome.
            withTimeoutOrNull(LOGOUT_TIMEOUT_MS) {
                runCatching { runtime.session { it.request("account/logout", timeoutMs = LOGOUT_TIMEOUT_MS) } }
            }
        }
        runtime.wipe()
        settings.setAccount(null)
        _state.value = if (runtime.isSupported) AuthState.SignedOut else AuthState.NotConfigured
    }

    private companion object {
        const val LOGIN_TIMEOUT_MS = 15L * 60 * 1000
        const val LOGOUT_TIMEOUT_MS = 10_000L
    }
}
