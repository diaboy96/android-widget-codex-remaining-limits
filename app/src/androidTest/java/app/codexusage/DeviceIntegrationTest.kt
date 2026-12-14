package app.codexusage

import android.appwidget.AppWidgetManager
import android.os.Build
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.content.ComponentName
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.codexusage.security.KeystoreSecretCipher
import app.codexusage.security.SecureStorageException
import app.codexusage.widget.UsageWidgetReceiver
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a device or emulator: exercises the real Android Keystore and AppWidget framework. */
@RunWith(AndroidJUnit4::class)
class DeviceIntegrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val cipher = KeystoreSecretCipher(alias = "codex_usage_instrumented_test")

    @After
    fun cleanUp() = cipher.destroyKey()

    @Test
    fun keystoreRoundTrip() {
        val secret = "not-a-real-token".encodeToByteArray()
        val a = cipher.encrypt(secret)
        val b = cipher.encrypt(secret)
        assertFalse("IV must be random", a.contentEquals(b))
        assertArrayEquals(secret, cipher.decrypt(a))
    }

    @Test
    fun tamperingIsDetected() {
        val payload = cipher.encrypt(byteArrayOf(1, 2, 3))
        payload[payload.size - 1] = (payload[payload.size - 1] + 1).toByte()
        try {
            cipher.decrypt(payload)
            fail()
        } catch (_: SecureStorageException) {
        }
    }

    @Test
    fun destroyedKeyCannotDecrypt() {
        val payload = cipher.encrypt(byteArrayOf(9))
        cipher.destroyKey()
        try {
            cipher.decrypt(payload)
            fail()
        } catch (_: SecureStorageException) {
        }
    }

    @Test
    fun widgetIsOfferedInPicker() {
        val providers = AppWidgetManager.getInstance(context).installedProviders
        val ours = ComponentName(context, UsageWidgetReceiver::class.java)
        val provider = providers.single { it.provider == ours }
        assertTrue(provider.loadPreviewImage(context, 0) != null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val preview = RemoteViews(ours.packageName, provider.previewLayout)
            val host = FrameLayout(context)
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
                preview.apply(context, host)
            }
        }
    }
}
