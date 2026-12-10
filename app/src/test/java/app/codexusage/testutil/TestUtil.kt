package app.codexusage.testutil

import app.codexusage.core.Clock
import app.codexusage.security.SecretCipher
import app.codexusage.security.SecureStorageException
import java.time.Instant
import java.time.ZoneId

object Fixtures {
    fun read(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource("fixtures/$name")) { "Missing fixture $name" }.readText()
}

class FakeClock(var current: Instant = Instant.parse("2025-12-10T12:00:00Z"), var zoneId: ZoneId = ZoneId.of("UTC")) : Clock {
    override fun now(): Instant = current
    override fun zone(): ZoneId = zoneId
    fun advanceSeconds(s: Long) {
        current = current.plusSeconds(s)
    }
}

/** Reversible test cipher with an integrity check, standing in for the Android Keystore. */
class FakeCipher : SecretCipher {
    var destroyed = false
    var failDecrypt = false
    override fun encrypt(plaintext: ByteArray): ByteArray {
        destroyed = false
        val body = plaintext.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        return byteArrayOf(body.fold(0) { acc, b -> acc + b }.toByte()) + body
    }

    override fun decrypt(payload: ByteArray): ByteArray {
        if (failDecrypt || destroyed || payload.isEmpty()) throw SecureStorageException("cannot decrypt")
        val body = payload.copyOfRange(1, payload.size)
        if (body.fold(0) { acc, b -> acc + b }.toByte() != payload[0]) throw SecureStorageException("tag mismatch")
        return body.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
    }

    override fun destroyKey() {
        destroyed = true
    }
}
