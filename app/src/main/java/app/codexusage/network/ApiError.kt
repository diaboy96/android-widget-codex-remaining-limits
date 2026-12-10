package app.codexusage.network

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Duration
import javax.net.ssl.SSLException

/** Classified failure of a remote call. Messages never contain response bodies or credentials. */
sealed class ApiError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Offline(cause: Throwable? = null) : ApiError("No network connection", cause)
    class Timeout(cause: Throwable? = null) : ApiError("Request timed out", cause)
    class Tls(cause: Throwable? = null) : ApiError("Secure connection failed", cause)
    class Unauthorized : ApiError("HTTP 401")
    class Forbidden : ApiError("HTTP 403")
    class NotFound : ApiError("HTTP 404")
    class RateLimited(val retryAfter: Duration?) : ApiError("HTTP 429")
    class Server(val status: Int) : ApiError("HTTP $status")
    class Http(val status: Int) : ApiError("HTTP $status")
    class InvalidResponse(detail: String, cause: Throwable? = null) : ApiError("Invalid response: $detail", cause)
    class Blocked(cause: Throwable? = null) : ApiError("Request blocked by policy", cause)

    val isTransient: Boolean
        get() = this is Offline || this is Timeout || this is Server || this is RateLimited

    companion object {
        fun fromStatus(status: Int, retryAfterHeader: String?, now: java.time.Instant): ApiError = when (status) {
            401 -> Unauthorized()
            403 -> Forbidden()
            404 -> NotFound()
            429 -> RateLimited(RetryAfter.parse(retryAfterHeader, now))
            in 500..599 -> Server(status)
            else -> Http(status)
        }

        fun fromIo(e: IOException): ApiError = when (e) {
            is BlockedRequestException -> Blocked(e)
            is SocketTimeoutException -> Timeout(e)
            is UnknownHostException, is ConnectException, is NoRouteToHostException -> Offline(e)
            is SSLException -> Tls(e)
            is InterruptedIOException -> Timeout(e)
            else -> Offline(e)
        }
    }
}

object RetryAfter {
    private val MAX = Duration.ofHours(6)

    /** Parses delta-seconds or an HTTP-date. Returns null when absent or invalid. */
    fun parse(header: String?, now: java.time.Instant): Duration? {
        val value = header?.trim().orEmpty()
        if (value.isEmpty()) return null
        value.toLongOrNull()?.let { seconds ->
            return if (seconds < 0) null else Duration.ofSeconds(seconds).coerceAtMost(MAX)
        }
        return runCatching {
            val date = java.time.ZonedDateTime.parse(value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
            Duration.between(now, date.toInstant()).coerceAtLeast(Duration.ZERO).coerceAtMost(MAX)
        }.getOrNull()
    }
}
