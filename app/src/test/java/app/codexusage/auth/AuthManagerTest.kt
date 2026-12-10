package app.codexusage.auth

import app.codexusage.testutil.FakeClock
import app.codexusage.testutil.InMemoryTokenStore
import app.codexusage.testutil.fakeAccessToken
import app.codexusage.testutil.fakeIdToken
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class AuthManagerTest {
    private val server = MockWebServer()
    private val clock = FakeClock()
    private lateinit var store: InMemoryTokenStore
    private lateinit var manager: AuthManager
    private lateinit var config: AuthConfig

    @Before
    fun setUp() {
        server.start()
        config = AuthConfig(issuer = server.url("/").toString().trimEnd('/'), clientId = "client-test")
        store = InMemoryTokenStore()
        manager = AuthManager(config, store, AuthApi(OkHttpClient(), config, "ua", clock), clock)
    }

    @After
    fun tearDown() = server.close()

    private fun session(accessExp: Long, refresh: String = "r1") = StoredSession(
        accessToken = fakeAccessToken(accessExp, tag = "old"),
        refreshToken = refresh,
        idToken = fakeIdToken(),
        accountId = "acct-test",
        email = "user@example.com",
        planType = "plus",
        accessExpiresAtEpochSec = accessExp,
        lastRefreshEpochMs = clock.now().toEpochMilli(),
    )

    private fun refreshResponse(newRefresh: String? = "r2", tag: String = "new", delayMs: Long = 0): MockResponse {
        val access = fakeAccessToken(clock.now().epochSecond + 3600, tag = tag)
        val rt = newRefresh?.let { ""","refresh_token":"$it"""" }.orEmpty()
        return MockResponse.Builder().code(200).addHeader("Content-Type", "application/json")
            .body("""{"access_token":"$access"$rt}""")
            .apply { if (delayMs > 0) headersDelay(delayMs, TimeUnit.MILLISECONDS) }
            .build()
    }

    @Test
    fun loadsStates() = runTest {
        manager.load()
        assertEquals(AuthState.SignedOut, manager.state.value)

        val m2 = AuthManager(config, InMemoryTokenStore(session(clock.now().epochSecond + 3600)), AuthApi(OkHttpClient(), config, "ua", clock), clock)
        m2.load()
        assertTrue(m2.state.value is AuthState.SignedIn)

        val noClient = AuthConfig(clientId = "")
        val m3 = AuthManager(noClient, InMemoryTokenStore(), AuthApi(OkHttpClient(), noClient, "ua", clock), clock)
        m3.load()
        assertEquals(AuthState.NotConfigured, m3.state.value)
    }

    @Test
    fun corruptedStorageResetsToSignedOut() = runTest {
        store.failRead = true
        manager.load()
        assertEquals(AuthState.SignedOut, manager.state.value)
        assertTrue(manager.storageError.value)
    }

    @Test
    fun transientStorageFailureKeepsCredentials() = runTest {
        store.session = session(clock.now().epochSecond + 3600)
        store.failReadTransient = true
        manager.load()
        assertTrue(manager.state.value is AuthState.SignedIn)
        assertTrue(store.session != null)
        try {
            manager.credentials()
            fail()
        } catch (_: AuthException.Transient) {
        }
        assertTrue("credentials must not be wiped", store.session != null)
        store.failReadTransient = false
        assertEquals(store.session!!.accessToken, manager.credentials().accessToken)
    }

    @Test
    fun markUnauthorizedIgnoresNewerSession() = runTest {
        store.session = session(clock.now().epochSecond + 3600)
        manager.markUnauthorized("some-older-token")
        assertEquals("r1", store.session!!.refreshToken)
        manager.markUnauthorized(store.session!!.accessToken!!)
        assertNull(store.session!!.refreshToken)
    }

    @Test
    fun validTokenIsReturnedWithoutRefresh() = runTest {
        store.session = session(clock.now().epochSecond + 3600)
        val c = manager.credentials()
        assertEquals(store.session!!.accessToken, c.accessToken)
        assertEquals("acct-test", c.accountId)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun expiringTokenIsRefreshedAndRotated() = runTest {
        store.session = session(clock.now().epochSecond + 60)
        server.enqueue(refreshResponse())
        val c = manager.credentials()
        assertTrue(c.accessToken.isNotEmpty())
        assertEquals(1, server.requestCount)
        assertEquals("r2", store.session!!.refreshToken)
        assertEquals(c.accessToken, store.session!!.accessToken)
        assertTrue(manager.state.value is AuthState.SignedIn)
    }

    @Test
    fun refreshWithoutNewRefreshTokenKeepsOldOne() = runTest {
        store.session = session(clock.now().epochSecond - 10)
        server.enqueue(refreshResponse(newRefresh = null))
        manager.credentials()
        assertEquals("r1", store.session!!.refreshToken)
    }

    @Test
    fun concurrentCallersShareOneRefresh() = runTest {
        store.session = session(clock.now().epochSecond - 10)
        server.enqueue(refreshResponse(delayMs = 200))
        val results = (1..8).map { async { manager.credentials() } }.awaitAll()
        assertEquals(1, server.requestCount)
        assertEquals(1, results.map { it.accessToken }.toSet().size)
        assertEquals(1, store.writes)
    }

    @Test
    fun unauthorizedTokenForcesSingleRefresh() = runTest {
        store.session = session(clock.now().epochSecond + 3600)
        val rejected = store.session!!.accessToken!!
        server.enqueue(refreshResponse())
        val first = manager.credentials(rejectedAccessToken = rejected)
        assertEquals(1, server.requestCount)
        // A second caller reporting the same stale token must not trigger another refresh.
        val second = manager.credentials(rejectedAccessToken = rejected)
        assertEquals(first.accessToken, second.accessToken)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun revokedRefreshTokenExpiresSession() = runTest {
        store.session = session(clock.now().epochSecond - 10)
        server.enqueue(MockResponse.Builder().code(401).body("""{"error":"refresh_token_invalidated"}""").build())
        try {
            manager.credentials()
            fail()
        } catch (e: AuthException.SessionExpired) {
            assertEquals(ExpiryReason.REFRESH_REJECTED, e.reason)
        }
        assertNull(store.session!!.refreshToken)
        assertNull(store.session!!.accessToken)
        assertTrue(manager.state.value is AuthState.SessionExpired)
        assertEquals("user@example.com", (manager.state.value as AuthState.SessionExpired).account?.email)
        // Further calls fail fast without network.
        try {
            manager.credentials()
            fail()
        } catch (_: AuthException.SessionExpired) {
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun transientRefreshFailureKeepsSession() = runTest {
        store.session = session(clock.now().epochSecond - 10)
        server.enqueue(MockResponse.Builder().code(502).build())
        try {
            manager.credentials()
            fail()
        } catch (_: AuthException.Transient) {
        }
        assertEquals("r1", store.session!!.refreshToken)
    }

    @Test
    fun storageFailureDuringRefreshEndsSession() = runTest {
        store.session = session(clock.now().epochSecond - 10)
        server.enqueue(refreshResponse())
        store.failWrite = true
        try {
            manager.credentials()
            fail()
        } catch (e: AuthException.SessionExpired) {
            assertEquals(ExpiryReason.SECURE_STORAGE, e.reason)
        }
    }

    @Test
    fun completeSignInStoresAccount() = runTest {
        val account = manager.completeSignIn(TokenResponse(fakeAccessToken(clock.now().epochSecond + 3600), "r", fakeIdToken(email = "x@example.com", plan = "pro")))
        assertEquals("x@example.com", account.email)
        assertEquals("pro", account.planType)
        assertTrue(manager.state.value is AuthState.SignedIn)
        assertEquals(clock.now().epochSecond + 3600, store.session!!.accessExpiresAtEpochSec)
    }

    @Test
    fun signOutRevokesAndClears() = runBlocking {
        store.session = session(clock.now().epochSecond + 3600)
        server.enqueue(MockResponse.Builder().code(200).body("{}").build())
        manager.signOut()
        assertNull(store.session)
        assertEquals(AuthState.SignedOut, manager.state.value)
        assertEquals("/oauth/revoke", server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)!!.url.encodedPath)
    }

    @Test
    fun signOutSucceedsOffline() = runBlocking {
        store.session = session(clock.now().epochSecond + 3600)
        server.close()
        manager.signOut()
        assertNull(store.session)
    }
}
