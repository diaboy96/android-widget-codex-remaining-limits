package app.codexusage.data

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import app.codexusage.auth.AuthApi
import app.codexusage.auth.AuthConfig
import app.codexusage.auth.AuthManager
import app.codexusage.auth.AuthState
import app.codexusage.auth.StoredSession
import app.codexusage.notify.UsageAlert
import app.codexusage.testutil.FakeClock
import app.codexusage.testutil.Fixtures
import app.codexusage.testutil.InMemoryTokenStore
import app.codexusage.testutil.fakeAccessToken
import app.codexusage.testutil.fakeIdToken
import app.codexusage.usage.WindowKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class UsageRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val clock = FakeClock()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val alerts = CopyOnWriteArrayList<UsageAlert>()
    private val displayRefreshes = AtomicInteger()
    private lateinit var store: InMemoryTokenStore
    private lateinit var auth: AuthManager
    private lateinit var settings: SettingsRepository
    private lateinit var repo: UsageRepository
    private lateinit var cacheFile: File

    @Before
    fun setUp() {
        server.start()
        cacheFile = File(tmp.root, "cache.json")
        build()
    }

    private fun build(client: OkHttpClient = OkHttpClient()) {
        val config = AuthConfig(issuer = server.url("/").toString().trimEnd('/'), clientId = "client-test")
        store = InMemoryTokenStore(
            StoredSession(
                fakeAccessToken(clock.now().epochSecond + 3600, tag = "first"), "r1", fakeIdToken(), "acct-test",
                "user@example.com", "plus", clock.now().epochSecond + 3600, clock.now().toEpochMilli(),
            ),
        )
        auth = AuthManager(config, store, AuthApi(client, config, "ua", clock), clock)
        settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(tmp.root, "settings_${System.nanoTime()}.preferences_pb") }),
        )
        val cache = DataStoreFactory.create(
            serializer = CachedStateSerializer,
            corruptionHandler = ReplaceFileCorruptionHandler { CachedState() },
            scope = scope,
            produceFile = { cacheFile },
        )
        repo = UsageRepository(
            cache, UsageApi(client, "ua", clock, server.url("/backend-api/wham/usage").toString()), auth, settings, clock, scope,
            alerts = { alerts.addAll(it) }, display = { displayRefreshes.incrementAndGet() },
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun ok(name: String = "usage_plus.json") = MockResponse.Builder().code(200).body(Fixtures.read(name)).build()
    private fun status(code: Int, header: Pair<String, String>? = null) =
        MockResponse.Builder().code(code).body("{}").apply { header?.let { addHeader(it.first, it.second) } }.build()

    private fun later(minutes: Long = 5) = clock.advanceSeconds(minutes * 60)

    @Test
    fun successStoresSnapshotAndSendsHeaders() = runBlocking {
        server.enqueue(ok())
        assertEquals(SyncResult.Success, repo.refresh(SyncTrigger.MANUAL))
        val req = server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)!!
        assertEquals("GET", req.method)
        assertTrue(req.headers["Authorization"]!!.startsWith("Bearer "))
        assertEquals("acct-test", req.headers["ChatGPT-Account-Id"])
        val state = repo.current()
        assertEquals("plus", state.snapshot!!.planType)
        assertNull(state.sync.lastError)
        assertEquals(clock.now().toEpochMilli(), state.sync.lastSuccessEpochMs)
        assertTrue(displayRefreshes.get() >= 2)
    }

    @Test
    fun serverErrorKeepsPreviousSnapshot() = runBlocking {
        server.enqueue(ok())
        repo.refresh(SyncTrigger.MANUAL)
        later()
        server.enqueue(status(503))
        val result = repo.refresh(SyncTrigger.PERIODIC) as SyncResult.Failed
        assertEquals(SyncErrorCode.SERVER, result.code)
        assertTrue(result.transient)
        val state = repo.current()
        assertNotNull(state.snapshot)
        assertEquals(SyncErrorCode.SERVER, state.sync.lastError)
        assertEquals(503, state.sync.lastErrorHttpStatus)
    }

    @Test
    fun httpErrorsAreClassified() = runBlocking {
        val cases = listOf(403 to SyncErrorCode.FORBIDDEN, 404 to SyncErrorCode.NOT_FOUND, 500 to SyncErrorCode.SERVER, 418 to SyncErrorCode.HTTP)
        for ((code, expected) in cases) {
            later()
            server.enqueue(status(code))
            assertEquals(expected, (repo.refresh(SyncTrigger.MANUAL) as SyncResult.Failed).code)
        }
    }

    @Test
    fun unauthorizedRefreshesOnceAndRetries() = runBlocking {
        server.enqueue(status(401))
        server.enqueue(
            MockResponse.Builder().code(200)
                .body("""{"access_token":"${fakeAccessToken(clock.now().epochSecond + 7200, tag = "second")}","refresh_token":"r2"}""").build(),
        )
        server.enqueue(ok())
        assertEquals(SyncResult.Success, repo.refresh(SyncTrigger.MANUAL))
        assertEquals("/backend-api/wham/usage", server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)!!.url.encodedPath)
        assertEquals("/oauth/token", server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)!!.url.encodedPath)
        assertEquals("/backend-api/wham/usage", server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)!!.url.encodedPath)
        assertEquals("r2", store.session!!.refreshToken)
    }

    @Test
    fun repeatedUnauthorizedExpiresSession() = runBlocking {
        server.enqueue(status(401))
        server.enqueue(MockResponse.Builder().code(200).body("""{"access_token":"${fakeAccessToken(clock.now().epochSecond + 7200, tag = "x")}"}""").build())
        server.enqueue(status(401))
        val result = repo.refresh(SyncTrigger.MANUAL) as SyncResult.Failed
        assertEquals(SyncErrorCode.SESSION_EXPIRED, result.code)
        assertTrue(auth.state.value is AuthState.SessionExpired)
        assertNull(store.session!!.refreshToken)
    }

    @Test
    fun revokedRefreshTokenExpiresSession() = runBlocking {
        store.session = store.session!!.copy(accessExpiresAtEpochSec = clock.now().epochSecond - 1)
        server.enqueue(status(400).newBuilder().body("""{"error":"invalid_grant"}""").build())
        assertEquals(SyncErrorCode.SESSION_EXPIRED, (repo.refresh(SyncTrigger.MANUAL) as SyncResult.Failed).code)
    }

    @Test
    fun rateLimitHonorsRetryAfter() = runBlocking {
        server.enqueue(status(429, "Retry-After" to "120"))
        val first = repo.refresh(SyncTrigger.MANUAL) as SyncResult.Failed
        assertEquals(SyncErrorCode.RATE_LIMITED, first.code)
        assertEquals(Duration.ofSeconds(120), first.retryAfter)
        clock.advanceSeconds(60)
        val second = repo.refresh(SyncTrigger.MANUAL) as SyncResult.Failed
        assertEquals(SyncErrorCode.RATE_LIMITED, second.code)
        assertEquals(1, server.requestCount)
        clock.advanceSeconds(61)
        server.enqueue(ok())
        assertEquals(SyncResult.Success, repo.refresh(SyncTrigger.MANUAL))
        assertNull(repo.current().sync.retryNotBeforeEpochMs)
    }

    @Test
    fun offlineIsTransientAndKeepsData() = runBlocking {
        server.enqueue(ok())
        repo.refresh(SyncTrigger.MANUAL)
        later()
        server.close()
        val result = repo.refresh(SyncTrigger.MANUAL) as SyncResult.Failed
        assertEquals(SyncErrorCode.OFFLINE, result.code)
        assertTrue(result.transient)
        assertNotNull(repo.current().snapshot)
    }

    @Test
    fun timeoutIsReported() = runBlocking {
        build(OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build())
        server.enqueue(ok().newBuilder().headersDelay(2, TimeUnit.SECONDS).build())
        assertEquals(SyncErrorCode.TIMEOUT, (repo.refresh(SyncTrigger.MANUAL) as SyncResult.Failed).code)
    }

    @Test
    fun changedSchemaIsReportedWithoutLosingData() = runBlocking {
        server.enqueue(ok())
        repo.refresh(SyncTrigger.MANUAL)
        later()
        server.enqueue(MockResponse.Builder().code(200).body("<html>maintenance</html>").build())
        assertEquals(SyncErrorCode.INVALID_RESPONSE, (repo.refresh(SyncTrigger.MANUAL) as SyncResult.Failed).code)
        assertEquals("plus", repo.current().snapshot!!.planType)
    }

    @Test
    fun concurrentRefreshesShareOneRequest() = runBlocking {
        server.enqueue(ok().newBuilder().headersDelay(300, TimeUnit.MILLISECONDS).build())
        val results = (1..6).map { async(Dispatchers.IO) { repo.refresh(SyncTrigger.MANUAL) } }.awaitAll()
        assertEquals(1, server.requestCount)
        assertTrue(results.all { it == SyncResult.Success || it == SyncResult.Skipped })
    }

    @Test
    fun freshDataIsNotRefetched() = runBlocking {
        server.enqueue(ok())
        repo.refresh(SyncTrigger.MANUAL)
        clock.advanceSeconds(5)
        assertEquals(SyncResult.Skipped, repo.refresh(SyncTrigger.MANUAL))
        assertEquals(SyncResult.Skipped, repo.refresh(SyncTrigger.APP_OPEN))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun signedOutDoesNotCallNetwork() = runBlocking {
        store.session = null
        assertEquals(SyncErrorCode.NOT_SIGNED_IN, (repo.refresh(SyncTrigger.MANUAL) as SyncResult.Failed).code)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun thresholdAlertsFireOncePerPeriod() = runBlocking {
        settings.setNotificationsEnabled(true)
        val low = """{"plan_type":"plus","rate_limit":{"primary_window":{"used_percent":85,"limit_window_seconds":18000,"reset_at":1765375200}}}"""
        server.enqueue(MockResponse.Builder().code(200).body(low).build())
        repo.refresh(SyncTrigger.MANUAL)
        assertEquals(listOf<UsageAlert>(UsageAlert.Low(WindowKind.FIVE_HOUR, 15, 20)), alerts.toList())
        later()
        server.enqueue(MockResponse.Builder().code(200).body(low).build())
        repo.refresh(SyncTrigger.MANUAL)
        assertEquals(1, alerts.size)
    }

    @Test
    fun otherAccountsDataIsNeverReused() = runBlocking {
        settings.setNotificationsEnabled(true)
        val low = """{"plan_type":"plus","rate_limit":{"primary_window":{"used_percent":85,"limit_window_seconds":18000,"reset_at":1765375200}}}"""
        server.enqueue(MockResponse.Builder().code(200).body(low).build())
        repo.refresh(SyncTrigger.MANUAL)
        assertEquals("acct-test", repo.current().accountId)
        assertEquals(1, alerts.size)
        // A different account signs in; its first sync must not inherit de-duplication state.
        store.session = store.session!!.copy(accountId = "acct-other")
        later()
        server.enqueue(MockResponse.Builder().code(200).body(low).build())
        repo.refresh(SyncTrigger.MANUAL)
        assertEquals("acct-other", repo.current().accountId)
        assertEquals(2, alerts.size)
    }

    @Test
    fun corruptedCacheIsDiscarded() = runBlocking {
        cacheFile.writeText("{not json")
        build()
        assertEquals(CachedState(), repo.current())
    }

    @Test
    fun clearRemovesAccountData() = runBlocking {
        server.enqueue(ok())
        repo.refresh(SyncTrigger.MANUAL)
        repo.clear()
        assertNull(repo.current().snapshot)
    }
}
