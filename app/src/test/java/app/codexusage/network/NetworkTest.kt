package app.codexusage.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant
import javax.net.ssl.SSLHandshakeException

class NetworkTest {
    private val now = Instant.parse("2025-12-10T12:00:00Z")

    @Test
    fun retryAfterSeconds() {
        assertEquals(Duration.ofSeconds(120), RetryAfter.parse("120", now))
        assertEquals(Duration.ofSeconds(0), RetryAfter.parse("0", now))
        assertNull(RetryAfter.parse("-1", now))
        assertNull(RetryAfter.parse(null, now))
        assertNull(RetryAfter.parse("soon", now))
        assertEquals(Duration.ofHours(6), RetryAfter.parse("999999", now))
    }

    @Test
    fun retryAfterHttpDate() {
        assertEquals(Duration.ofMinutes(5), RetryAfter.parse("Wed, 10 Dec 2025 12:05:00 GMT", now))
        assertEquals(Duration.ZERO, RetryAfter.parse("Wed, 10 Dec 2025 11:00:00 GMT", now))
    }

    @Test
    fun statusMapping() {
        assertTrue(ApiError.fromStatus(401, null, now) is ApiError.Unauthorized)
        assertTrue(ApiError.fromStatus(403, null, now) is ApiError.Forbidden)
        assertTrue(ApiError.fromStatus(404, null, now) is ApiError.NotFound)
        val rl = ApiError.fromStatus(429, "30", now) as ApiError.RateLimited
        assertEquals(Duration.ofSeconds(30), rl.retryAfter)
        assertEquals(502, (ApiError.fromStatus(502, null, now) as ApiError.Server).status)
        assertEquals(418, (ApiError.fromStatus(418, null, now) as ApiError.Http).status)
        assertTrue(ApiError.fromStatus(500, null, now).isTransient)
        assertTrue(!ApiError.fromStatus(403, null, now).isTransient)
    }

    @Test
    fun ioMapping() {
        assertTrue(ApiError.fromIo(UnknownHostException()) is ApiError.Offline)
        assertTrue(ApiError.fromIo(ConnectException()) is ApiError.Offline)
        assertTrue(ApiError.fromIo(SocketTimeoutException()) is ApiError.Timeout)
        assertTrue(ApiError.fromIo(SSLHandshakeException("x")) is ApiError.Tls)
        assertTrue(ApiError.fromIo(BlockedRequestException("x")) is ApiError.Blocked)
    }

    @Test
    fun hostPolicy() {
        HostPolicy.PRODUCTION.check("https", "chatgpt.com")
        HostPolicy.PRODUCTION.check("https", "auth.openai.com")
        for ((scheme, host) in listOf("http" to "chatgpt.com", "https" to "evil.example", "https" to "chatgpt.com.evil.example")) {
            try {
                HostPolicy.PRODUCTION.check(scheme, host)
                fail("$scheme://$host should be blocked")
            } catch (_: BlockedRequestException) {
            }
        }
    }
}
