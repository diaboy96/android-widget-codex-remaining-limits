package app.codexusage.auth

import app.codexusage.network.ApiError
import app.codexusage.testutil.FakeClock
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class AuthApiTest {
    private val server = MockWebServer()
    private lateinit var api: AuthApi
    private lateinit var config: AuthConfig

    @Before
    fun setUp() {
        server.start()
        config = AuthConfig(issuer = server.url("/").toString().trimEnd('/'), clientId = "client-test")
        api = AuthApi(OkHttpClient(), config, "test-agent", FakeClock())
    }

    @After
    fun tearDown() = server.close()

    private fun json(code: Int, body: String) = MockResponse.Builder().code(code).body(body).addHeader("Content-Type", "application/json").build()

    @Test
    fun requestsDeviceCode() = runTest {
        server.enqueue(json(200, """{"device_auth_id":"dev-1","usercode":"ABCD-1234","interval":"3"}"""))
        val code = api.requestDeviceCode()
        assertEquals("dev-1", code.deviceAuthId)
        assertEquals("ABCD-1234", code.userCode)
        assertEquals(3L, code.intervalSeconds)
        val req = server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)!!
        assertEquals("/api/accounts/deviceauth/usercode", req.url.encodedPath)
        assertEquals("""{"client_id":"client-test"}""", req.body!!.utf8())
        assertEquals("test-agent", req.headers["User-Agent"])
    }

    @Test
    fun deviceCodeNotEnabled() = runTest {
        server.enqueue(json(404, "{}"))
        try {
            api.requestDeviceCode()
            fail()
        } catch (e: AuthApiException.DeviceAuthUnavailable) {
            // expected
        }
    }

    @Test
    fun pollingPendingThenApproved() = runTest {
        server.enqueue(json(403, """{"error":"authorization_pending"}"""))
        server.enqueue(json(404, "{}"))
        server.enqueue(json(200, """{"authorization_code":"auth-code","code_challenge":"ch","code_verifier":"ver"}"""))
        val code = DeviceCode("dev-1", "ABCD", 1)
        assertEquals(DevicePollResult.Pending, api.pollDeviceCode(code))
        assertEquals(DevicePollResult.Pending, api.pollDeviceCode(code))
        val approved = api.pollDeviceCode(code) as DevicePollResult.Approved
        assertEquals("auth-code", approved.authorizationCode)
        assertEquals("ver", approved.codeVerifier)
    }

    @Test
    fun exchangeUsesFormEncodingAndDeviceRedirect() = runTest {
        server.enqueue(json(200, """{"id_token":"i","access_token":"a","refresh_token":"r","expires_in":3600}"""))
        val tokens = api.exchangeCode(DevicePollResult.Approved("auth-code", "ver"))
        assertEquals("a", tokens.accessToken)
        val req = server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)!!
        assertEquals("/oauth/token", req.url.encodedPath)
        assertTrue(req.headers["Content-Type"]!!.startsWith("application/x-www-form-urlencoded"))
        val body = req.body!!.utf8()
        assertTrue(body.contains("grant_type=authorization_code"))
        assertTrue(body.contains("client_id=client-test"))
        assertTrue(body.contains("code=auth-code"))
        assertTrue(body.contains("code_verifier=ver"))
        assertTrue(body.contains("redirect_uri=" + java.net.URLEncoder.encode(config.deviceRedirectUri, "UTF-8")))
    }

    @Test(expected = ApiError.InvalidResponse::class)
    fun incompleteExchangeRejected() = runTest {
        server.enqueue(json(200, """{"access_token":"a"}"""))
        api.exchangeCode(DevicePollResult.Approved("c", "v"))
    }

    @Test
    fun refreshUsesJson() = runTest {
        server.enqueue(json(200, """{"access_token":"a2","refresh_token":"r2"}"""))
        val tokens = api.refresh("r1")
        assertEquals("r2", tokens.refreshToken)
        val req = server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)!!
        assertTrue(req.headers["Content-Type"]!!.startsWith("application/json"))
        val body = req.body!!.utf8()
        assertTrue(body.contains("\"grant_type\":\"refresh_token\""))
        assertTrue(body.contains("\"refresh_token\":\"r1\""))
        assertTrue(body.contains("\"client_id\":\"client-test\""))
    }

    @Test
    fun refreshPermanentFailures() = runTest {
        for ((code, body) in listOf(
            401 to "{}",
            400 to """{"error":"invalid_grant"}""",
            400 to """{"error":{"code":"refresh_token_reused"}}""",
            403 to """{"error":"refresh_token_expired"}""",
            400 to """{"error":"refresh_token_invalidated"}""",
        )) {
            server.enqueue(json(code, body))
            try {
                api.refresh("r")
                fail("expected rejection for $code $body")
            } catch (e: AuthApiException.RefreshRejected) {
                // expected
            }
        }
    }

    @Test
    fun refreshTransientFailures() = runTest {
        server.enqueue(json(503, "{}"))
        try {
            api.refresh("r")
            fail()
        } catch (e: ApiError.Server) {
            assertEquals(503, e.status)
        }
        server.enqueue(json(429, "{}"))
        try {
            api.refresh("r")
            fail()
        } catch (e: ApiError.RateLimited) {
            // expected
        }
    }

    @Test
    fun revokeSendsRefreshToken() = runTest {
        server.enqueue(json(200, "{}"))
        api.revoke("r1")
        val req = server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)!!
        assertEquals("/oauth/revoke", req.url.encodedPath)
        assertTrue(req.body!!.utf8().contains("\"token_type_hint\":\"refresh_token\""))
    }
}
