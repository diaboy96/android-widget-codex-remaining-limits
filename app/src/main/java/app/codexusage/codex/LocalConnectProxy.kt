package app.codexusage.codex

import app.codexusage.core.AppLog
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale

/**
 * Loopback-only HTTP CONNECT proxy for the Codex App Server.
 *
 * The App Server is a statically linked Linux binary; its resolver expects `/etc/resolv.conf`,
 * which Android does not have. Routing it through this proxy lets Android resolve host names.
 * The proxy only tunnels TLS to the two OpenAI hosts needed (sign-in and usage) and requires a random per-run credential,
 * so other apps on the device cannot use it.
 */
class LocalConnectProxy(private val allowedHosts: Set<String> = DEFAULT_ALLOWED) : AutoCloseable {
    // Explicit IPv4 loopback: on Android getLoopbackAddress() is ::1, but the proxy URL uses 127.0.0.1.
    private val server = ServerSocket().apply { bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), 0)) }
    private val user = "codex"
    private val secret = ByteArray(24).also { SecureRandom().nextBytes(it) }.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
    private val expectedAuth = "Basic " + Base64.getEncoder().encodeToString("$user:$secret".toByteArray())

    /** Proxy URL including the per-run credential, for `HTTPS_PROXY`. */
    val url: String get() = "http://$user:$secret@127.0.0.1:${server.localPort}"

    private val acceptThread = Thread({ acceptLoop() }, "codex-proxy-accept").apply { isDaemon = true; start() }

    private fun acceptLoop() {
        while (!server.isClosed) {
            val client = try {
                server.accept()
            } catch (_: Exception) {
                return
            }
            Thread({ handle(client) }, "codex-proxy-conn").apply { isDaemon = true; start() }
        }
    }

    private fun handle(client: Socket) {
        client.use { c ->
            c.soTimeout = 30_000
            val input = c.getInputStream()
            val output = c.getOutputStream()
            val head = readHead(input) ?: return
            val lines = head.split("\r\n")
            val parts = lines.first().split(" ")
            val auth = lines.drop(1).firstOrNull { it.lowercase(Locale.ROOT).startsWith("proxy-authorization:") }
                ?.substringAfter(':')?.trim()
            if (app.codexusage.BuildConfig.DEBUG) AppLog.d("proxy: ${parts.take(2)} auth=${auth != null}")
            if (auth != expectedAuth) return respond(output, "407 Proxy Authentication Required")
            if (parts.size < 2 || parts[0] != "CONNECT") return respond(output, "405 Method Not Allowed")
            val host = parts[1].substringBeforeLast(':').lowercase(Locale.ROOT).trim('[', ']')
            val port = parts[1].substringAfterLast(':').toIntOrNull() ?: return respond(output, "400 Bad Request")
            if (port != 443 || host !in allowedHosts) {
                AppLog.w("Blocked proxy request to $host:$port")
                return respond(output, "403 Forbidden")
            }
            val upstream = try {
                Socket().apply { connect(InetSocketAddress(host, port), 15_000) }
            } catch (e: Exception) {
                AppLog.w("Proxy could not reach $host", e)
                return respond(output, "502 Bad Gateway")
            }
            upstream.use { up ->
                respond(output, "200 Connection Established")
                c.soTimeout = 0
                val back = Thread({ pump(up.getInputStream(), output) { c.shutdownOutput() } }, "codex-proxy-down").apply { isDaemon = true; start() }
                pump(input, up.getOutputStream()) { up.shutdownOutput() }
                back.join()
            }
        }
    }

    private fun pump(from: InputStream, to: OutputStream, onEnd: () -> Unit) {
        try {
            from.copyTo(to, 16 * 1024)
        } catch (_: Exception) {
        } finally {
            runCatching(onEnd)
        }
    }

    private fun readHead(input: InputStream): String? {
        val buf = StringBuilder()
        while (buf.length < 8192) {
            val b = input.read()
            if (b < 0) return null
            buf.append(b.toChar())
            if (buf.endsWith("\r\n\r\n")) return buf.substring(0, buf.length - 4)
        }
        return null
    }

    private fun respond(output: OutputStream, status: String) {
        runCatching {
            output.write("HTTP/1.1 $status\r\n\r\n".toByteArray())
            output.flush()
        }
    }

    override fun close() {
        runCatching { server.close() }
    }

    companion object {
        /** Exactly the hosts needed for sign-in and usage reads; everything else is refused. */
        val DEFAULT_ALLOWED = setOf("auth.openai.com", "chatgpt.com")
    }
}
