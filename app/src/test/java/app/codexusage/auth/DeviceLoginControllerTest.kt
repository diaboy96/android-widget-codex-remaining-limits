package app.codexusage.auth

import app.codexusage.testutil.FakeClock
import app.codexusage.testutil.InMemoryTokenStore
import app.codexusage.testutil.fakeAccessToken
import app.codexusage.testutil.fakeIdToken
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceLoginControllerTest {
    private val server = MockWebServer()
    private val clock = FakeClock()
    private lateinit var config: AuthConfig

    @Before
    fun setUp() {
        server.start()
        config = AuthConfig(issuer = server.url("/").toString().trimEnd('/'), clientId = "client-test")
    }

    @After
    fun tearDown() = server.close()

    private fun json(code: Int, body: String) = MockResponse.Builder().code(code).body(body).build()

    @Test
    fun fullFlowSignsIn() = runTest {
        server.enqueue(json(200, """{"device_auth_id":"d","user_code":"WXYZ-0000","interval":"2"}"""))
        server.enqueue(json(403, "{}"))
        server.enqueue(json(200, """{"authorization_code":"c","code_challenge":"x","code_verifier":"v"}"""))
        server.enqueue(json(200, """{"access_token":"${fakeAccessToken(clock.now().epochSecond + 3600)}","refresh_token":"r","id_token":"${fakeIdToken()}"}"""))
        val store = InMemoryTokenStore()
        val api = AuthApi(OkHttpClient(), config, "ua", clock)
        val manager = AuthManager(config, store, api, clock)
        var signedIn = false
        val controller = DeviceLoginController(config, api, manager, clock, this) { signedIn = true }
        controller.start()
        val state = controller.state.first { it is LoginState.Success || it is LoginState.Failed }
        assertTrue("state was $state", state is LoginState.Success)
        assertTrue(signedIn)
        assertEquals("r", store.session!!.refreshToken)
        assertEquals(4, server.requestCount)
    }

    @Test
    fun disabledDeviceAuthIsReported() = runTest {
        server.enqueue(json(404, "{}"))
        val api = AuthApi(OkHttpClient(), config, "ua", clock)
        val controller = DeviceLoginController(config, api, AuthManager(config, InMemoryTokenStore(), api, clock), clock, this) {}
        controller.start()
        assertEquals(LoginState.Failed(LoginError.DEVICE_AUTH_DISABLED), controller.state.first { it is LoginState.Failed })
    }

    @Test
    fun notConfiguredFailsImmediately() = runTest {
        val empty = AuthConfig(clientId = "")
        val api = AuthApi(OkHttpClient(), empty, "ua", clock)
        val controller = DeviceLoginController(empty, api, AuthManager(empty, InMemoryTokenStore(), api, clock), clock, this) {}
        controller.start()
        assertEquals(LoginState.Failed(LoginError.NOT_CONFIGURED), controller.state.value)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun cancelReturnsToIdle() = runTest {
        server.enqueue(json(200, """{"device_auth_id":"d","user_code":"C","interval":"5"}"""))
        repeat(5) { server.enqueue(json(403, "{}")) }
        val api = AuthApi(OkHttpClient(), config, "ua", clock)
        val controller = DeviceLoginController(config, api, AuthManager(config, InMemoryTokenStore(), api, clock), clock, backgroundScope) {}
        controller.start()
        testScheduler.advanceTimeBy(100)
        controller.cancel()
        assertEquals(LoginState.Idle, controller.state.value)
    }
}
