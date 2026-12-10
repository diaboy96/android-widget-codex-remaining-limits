package app.codexusage.codex

import android.content.Context
import app.codexusage.BuildConfig
import app.codexusage.core.AppLog
import app.codexusage.security.SecretCipher
import app.codexusage.security.SecureStorageException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Runs the official Codex App Server bundled with the app and gives callers exclusive sessions.
 *
 * Codex manages the ChatGPT sign-in and token refresh itself and keeps them in
 * `CODEX_HOME/auth.json`. While no session is running, that file is kept only in encrypted form
 * (AES-GCM, Android Keystore); it exists in plain form inside private app storage only while
 * the server process runs.
 */
class CodexRuntime(context: Context, private val cipher: SecretCipher) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()
    private val root = File(appContext.noBackupFilesDir, "codex")
    val codexHome = File(root, "home")
    private val authFile get() = File(codexHome, "auth.json")
    private val vaultFile get() = File(root, "auth.vault")
    private val binary get() = File(appContext.applicationInfo.nativeLibraryDir, BINARY_NAME)

    val isSupported: Boolean get() = binary.isFile

    /** True when sign-in data exists (encrypted or, after a crash, still in plain form). */
    val hasCredentials: Boolean get() = vaultFile.isFile || authFile.isFile

    val isBusy: Boolean get() = mutex.isLocked

    /** Runs [block] with a freshly started App Server; only one session runs at a time. */
    suspend fun <T> session(block: suspend (AppServerProcess) -> T): T = mutex.withLock {
        withContext(Dispatchers.IO) { prepare() }
        val proxy = LocalConnectProxy()
        try {
            val server = AppServerProcess.start(binary, codexHome, environment(proxy), BuildConfig.VERSION_NAME)
            try {
                block(server)
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { server.close() }
            }
        } finally {
            proxy.close()
            withContext(NonCancellable + Dispatchers.IO) { seal() }
        }
    }

    /** Deletes everything Codex stored, including the encrypted credentials. */
    suspend fun wipe() = mutex.withLock {
        withContext(NonCancellable + Dispatchers.IO) {
            if (authFile.exists()) runCatching { authFile.writeBytes(ByteArray(authFile.length().toInt())) }
            root.deleteRecursively()
            cipher.destroyKey()
        }
    }

    private fun prepare() {
        codexHome.mkdirs()
        File(root, "tmp").mkdirs()
        // Rewritten on every start so existing installs always get the current settings.
        File(codexHome, "config.toml").writeText(CODEX_CONFIG)
        if (!authFile.exists() && vaultFile.isFile) {
            val plain = try {
                cipher.decrypt(vaultFile.readBytes())
            } catch (e: SecureStorageException) {
                if (e.permanent) {
                    AppLog.w("Stored Codex sign-in unreadable; removing", e)
                    vaultFile.delete()
                }
                throw e
            }
            try {
                writeAtomically(authFile, plain)
            } finally {
                plain.fill(0)
            }
        }
    }

    private fun seal() {
        val f = authFile
        if (!f.isFile) return
        val plain = f.readBytes()
        try {
            writeAtomically(vaultFile, cipher.encrypt(plain))
            f.writeBytes(ByteArray(plain.size))
            f.delete()
        } catch (e: Exception) {
            // Keep the plain file rather than lose the sign-in; it is retried on the next session.
            AppLog.w("Could not encrypt Codex sign-in", e)
        } finally {
            plain.fill(0)
        }
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw SecureStorageException("Could not write ${target.name}", permanent = false)
        }
    }

    private fun environment(proxy: LocalConnectProxy): Map<String, String> {
        val ca = CaBundle.ensure(File(root, "cacerts.pem"))
        return mapOf(
            "HOME" to root.absolutePath,
            "CODEX_HOME" to codexHome.absolutePath,
            "TMPDIR" to File(root, "tmp").absolutePath,
            "PATH" to "/system/bin",
            "SSL_CERT_FILE" to ca.absolutePath,
            "HTTPS_PROXY" to proxy.url,
            "HTTP_PROXY" to proxy.url,
            "ALL_PROXY" to proxy.url,
            "NO_PROXY" to "",
            "RUST_LOG" to "warn",
            "NO_COLOR" to "1",
        )
    }

    companion object {
        /** The official `codex-app-server` binary, packaged as a native library so Android allows executing it. */
        const val BINARY_NAME = "libcodex_app_server.so"

        /**
         * Codex settings for this read-only client. Verified against the codex-rs config schema:
         * credentials in a file (no desktop keyring on Android); no analytics, feedback uploads,
         * metrics export, update checks or plugin sync, so Codex only contacts OpenAI to sign in
         * and to read usage.
         */
        private val CODEX_CONFIG = """
            cli_auth_credentials_store = "file"
            check_for_update_on_startup = false

            [analytics]
            enabled = false

            [feedback]
            enabled = false

            [otel]
            metrics_exporter = "none"

            [features]
            plugins = false
        """.trimIndent() + "\n"
    }
}
