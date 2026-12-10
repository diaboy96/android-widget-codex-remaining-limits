package app.codexusage.codex

import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Base64

/** Exports Android's trusted CA certificates as a PEM bundle for the App Server (`SSL_CERT_FILE`). */
object CaBundle {
    private const val MAX_AGE_MS = 24L * 3600 * 1000

    fun ensure(file: File): File {
        if (file.isFile && file.length() > 0 && System.currentTimeMillis() - file.lastModified() < MAX_AGE_MS) return file
        val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        val encoder = Base64.getMimeEncoder(64, "\n".toByteArray())
        val pem = buildString {
            for (alias in store.aliases()) {
                val cert = store.getCertificate(alias) as? X509Certificate ?: continue
                append("-----BEGIN CERTIFICATE-----\n")
                append(encoder.encodeToString(cert.encoded))
                append("\n-----END CERTIFICATE-----\n")
            }
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(pem)
        tmp.renameTo(file)
        return file
    }
}
