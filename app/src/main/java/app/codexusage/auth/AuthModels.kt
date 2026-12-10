package app.codexusage.auth

import java.time.Instant

sealed interface AuthState {
    /** Not yet determined. */
    data object Loading : AuthState

    /** The bundled Codex App Server cannot run on this device (non-ARM64 CPU). */
    data object NotConfigured : AuthState
    data object SignedOut : AuthState
    data class SignedIn(val account: AccountInfo) : AuthState
    data class SessionExpired(val account: AccountInfo?, val reason: ExpiryReason) : AuthState
}

enum class ExpiryReason { REFRESH_REJECTED, UNAUTHORIZED, SECURE_STORAGE }

data class AccountInfo(val email: String?, val planType: String?, val accountId: String?)

sealed class AuthException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class NotSignedIn : AuthException("Not signed in")
    class SessionExpired(val reason: ExpiryReason) : AuthException("Session expired: $reason")
    class Transient(cause: Exception) : AuthException("Temporarily unavailable", cause)

    /** Another App Server session (e.g. an ongoing sign-in) is running. */
    class Busy : AuthException("Codex is busy")
}

sealed interface LoginState {
    data object Idle : LoginState
    data object RequestingCode : LoginState
    data class AwaitingApproval(val userCode: String, val verificationUrl: String, val expiresAt: Instant) : LoginState
    data object Exchanging : LoginState
    data class Success(val account: AccountInfo) : LoginState

    /** [detail] is the (redacted) message from Codex, shown to make failures actionable. */
    data class Failed(val error: LoginError, val detail: String? = null) : LoginState
}

enum class LoginError {
    NOT_CONFIGURED, DEVICE_AUTH_DISABLED, EXPIRED, NETWORK, RATE_LIMITED, SERVER, REJECTED, INVALID_RESPONSE, SECURE_STORAGE
}
