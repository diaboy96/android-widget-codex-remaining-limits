package app.codexusage.codex

import app.codexusage.core.AppLog
import app.codexusage.core.Redaction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.BufferedWriter
import java.io.Closeable
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** A JSON-RPC error returned by the Codex App Server, or a failure of the server process itself. */
class AppServerException(val code: Int?, message: String) : Exception(message)

/**
 * One running instance of the official Codex App Server (`codex-app-server`), talking JSON-RPC
 * over stdio (newline-delimited JSON, `"jsonrpc"` header omitted, as documented by OpenAI).
 * The process only ever receives account requests; it never starts threads or turns.
 */
class AppServerProcess private constructor(private val process: Process) : Closeable {
    private val json = Json { ignoreUnknownKeys = true }
    private val writer: BufferedWriter = process.outputStream.bufferedWriter()
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<JsonElement>>()
    private val nextId = AtomicLong(1)
    private val stderrTail = ArrayDeque<String>()
    private val _notifications = MutableSharedFlow<JsonObject>(replay = 16, extraBufferCapacity = 64)

    /** Server notifications (`method` without `id`). Replays recent ones so none are missed. */
    val notifications: SharedFlow<JsonObject> = _notifications

    private val stdoutThread = Thread({ readStdout() }, "codex-app-server-stdout").apply { isDaemon = true; start() }
    private val stderrThread = Thread({ readStderr() }, "codex-app-server-stderr").apply { isDaemon = true; start() }

    private fun readStdout() {
        try {
            process.inputStream.bufferedReader().forEachLine { line ->
                if (line.isBlank()) return@forEachLine
                val msg = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return@forEachLine
                val id = (msg["id"] as? JsonPrimitive)?.longOrNull
                val method = (msg["method"] as? JsonPrimitive)?.contentOrNull
                when {
                    id != null && method == null -> pending.remove(id)?.let { deferred ->
                        val error = msg["error"] as? JsonObject
                        if (error != null) {
                            val code = (error["code"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                            val message = (error["message"] as? JsonPrimitive)?.contentOrNull ?: "error"
                            deferred.completeExceptionally(AppServerException(code, Redaction.redact(message)))
                        } else {
                            deferred.complete(msg["result"] ?: JsonNull)
                        }
                    }
                    // Server-to-client requests (approvals etc.) never apply to an account-only client.
                    id != null && method != null -> send(
                        buildJsonObject {
                            put("id", id)
                            put("error", buildJsonObject { put("code", -32601); put("message", "unsupported") })
                        },
                    )
                    method != null -> _notifications.tryEmit(msg)
                }
            }
        } catch (_: Exception) {
            // Stream closed.
        } finally {
            val failure = AppServerException(null, "Codex App Server exited${exitDetail()}")
            pending.values.forEach { it.completeExceptionally(failure) }
            pending.clear()
        }
    }

    private fun readStderr() {
        try {
            process.errorStream.bufferedReader().forEachLine { line ->
                if (app.codexusage.BuildConfig.DEBUG) AppLog.d("server: " + line.take(400))
                synchronized(stderrTail) {
                    stderrTail.addLast(Redaction.redact(line).take(300))
                    while (stderrTail.size > 20) stderrTail.removeFirst()
                }
            }
        } catch (_: Exception) {
        }
    }

    /** Last diagnostic lines written by the server (redacted). */
    fun diagnostics(): List<String> = synchronized(stderrTail) { stderrTail.toList() }

    private fun exitDetail(): String {
        val code = runCatching { process.exitValue() }.getOrNull()
        val tail = diagnostics().lastOrNull()
        return listOfNotNull(code?.let { " (code $it)" }, tail?.let { ": $it" }).joinToString("")
    }

    @Synchronized
    private fun send(message: JsonObject) {
        writer.write(message.toString())
        writer.write("\n")
        writer.flush()
    }

    suspend fun request(method: String, params: JsonElement? = null, timeoutMs: Long = DEFAULT_TIMEOUT_MS): JsonElement {
        val id = nextId.getAndIncrement()
        val deferred = CompletableDeferred<JsonElement>()
        pending[id] = deferred
        try {
            withContext(Dispatchers.IO) {
                send(
                    buildJsonObject {
                        put("method", method)
                        put("id", id)
                        if (params != null) put("params", params)
                    },
                )
            }
        } catch (e: Exception) {
            pending.remove(id)
            throw AppServerException(null, "Codex App Server is not running${exitDetail()}")
        }
        return try {
            withTimeout(timeoutMs) { deferred.await() }
        } finally {
            pending.remove(id)
        }
    }

    suspend fun notify(method: String, params: JsonElement? = null) = withContext(Dispatchers.IO) {
        send(buildJsonObject { put("method", method); if (params != null) put("params", params) })
    }

    override fun close() {
        runCatching { writer.close() }
        if (!process.waitFor(CLOSE_GRACE_MS, TimeUnit.MILLISECONDS)) {
            process.destroy()
            if (!process.waitFor(CLOSE_GRACE_MS, TimeUnit.MILLISECONDS)) process.destroyForcibly()
        }
    }

    companion object {
        private const val DEFAULT_TIMEOUT_MS = 60_000L
        private const val CLOSE_GRACE_MS = 3_000L

        /** Starts the server and performs the `initialize` / `initialized` handshake. */
        suspend fun start(binary: File, workDir: File, env: Map<String, String>, clientVersion: String): AppServerProcess {
            if (!binary.canExecute()) throw AppServerException(null, "Codex App Server binary is missing for this device")
            val process = withContext(Dispatchers.IO) {
                ProcessBuilder(binary.absolutePath, "--listen", "stdio://")
                    .directory(workDir)
                    .apply {
                        environment().clear()
                        environment().putAll(env)
                    }
                    .start()
            }
            val server = AppServerProcess(process)
            try {
                server.request(
                    "initialize",
                    buildJsonObject {
                        put(
                            "clientInfo",
                            buildJsonObject {
                                put("name", "codex_usage_android")
                                put("title", "Usage widget for Codex")
                                put("version", clientVersion)
                            },
                        )
                    },
                    timeoutMs = 30_000,
                )
                server.notify("initialized")
            } catch (e: Exception) {
                AppLog.w("App server start failed: ${server.diagnostics().takeLast(3)}")
                server.close()
                throw e as? AppServerException ?: AppServerException(null, "Codex App Server did not start")
            }
            return server
        }
    }
}
