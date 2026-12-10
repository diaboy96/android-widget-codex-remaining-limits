package app.codexusage.testutil

import app.codexusage.auth.StoredSession
import app.codexusage.auth.TokenStore
import app.codexusage.core.Clock
import app.codexusage.security.SecretCipher
import app.codexusage.security.SecureStorageException
import java.time.Instant
import java.time.ZoneId
import java.util.Base64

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

/** Builds an unsigned JWT-shaped string with the given payload. Test-only, contains no real credentials. */
fun fakeJwt(payloadJson: String): String {
    val enc = Base64.getUrlEncoder().withoutPadding()
    return enc.encodeToString("""{"alg":"none"}""".toByteArray()) + "." +
        enc.encodeToString(payloadJson.toByteArray()) + ".sig"
}

fun fakeAccessToken(expEpochSec: Long, accountId: String = "acct-test", plan: String = "plus", tag: String = "a"): String =
    fakeJwt("""{"exp":$expEpochSec,"tag":"$tag","https://api.openai.com/auth":{"chatgpt_account_id":"$accountId","chatgpt_plan_type":"$plan"}}""")

fun fakeIdToken(email: String = "user@example.com", accountId: String = "acct-test", plan: String = "plus"): String =
    fakeJwt("""{"email":"$email","https://api.openai.com/auth":{"chatgpt_account_id":"$accountId","chatgpt_plan_type":"$plan","chatgpt_user_id":"user-test"}}""")

class InMemoryTokenStore(var session: StoredSession? = null) : TokenStore {
    var failRead = false
    var failReadTransient = false
    var failWrite = false
    var writes = 0
    override suspend fun read(): StoredSession? {
        if (failRead) throw SecureStorageException("boom")
        if (failReadTransient) throw SecureStorageException("busy", permanent = false)
        return session
    }

    override suspend fun write(session: StoredSession) {
        if (failWrite) throw SecureStorageException("boom")
        writes++
        this.session = session
    }

    override suspend fun clear() {
        session = null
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
