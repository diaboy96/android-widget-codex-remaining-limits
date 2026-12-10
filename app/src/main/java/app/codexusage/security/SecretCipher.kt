package app.codexusage.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import app.codexusage.core.bestEffort
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Authenticated encryption of small secrets. */
interface SecretCipher {
    /** @throws SecureStorageException */
    fun encrypt(plaintext: ByteArray): ByteArray

    /** @throws SecureStorageException */
    fun decrypt(payload: ByteArray): ByteArray

    /** Removes the key material, making existing ciphertext unreadable. */
    fun destroyKey()
}

/**
 * Secure storage failure. [permanent] errors mean the stored data can never be read again (key
 * invalidated or missing, tampered or corrupted data); others (e.g. a busy Keystore right after
 * boot) may succeed on retry and must not cause stored credentials to be deleted.
 */
class SecureStorageException(message: String, cause: Throwable? = null, val permanent: Boolean = true) : Exception(message, cause)

/**
 * AES-256-GCM with a non-exportable key held in the Android Keystore.
 * Payload layout: [version:1][iv:12][ciphertext+tag].
 */
class KeystoreSecretCipher(private val alias: String = DEFAULT_ALIAS) : SecretCipher {

    override fun encrypt(plaintext: ByteArray): ByteArray = guard("encrypt") {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        check(iv.size == IV_SIZE) { "Unexpected IV size" }
        val body = cipher.doFinal(plaintext)
        byteArrayOf(VERSION) + iv + body
    }

    override fun decrypt(payload: ByteArray): ByteArray = guard("decrypt") {
        if (payload.size < 1 + IV_SIZE + TAG_BYTES || payload[0] != VERSION) {
            throw SecureStorageException("Unsupported or truncated payload")
        }
        val key = existingKey() ?: throw SecureStorageException("Encryption key is missing")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, payload, 1, IV_SIZE))
        cipher.doFinal(payload, 1 + IV_SIZE, payload.size - 1 - IV_SIZE)
    }

    override fun destroyKey() {
        bestEffort { keyStore().deleteEntry(alias) }
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun existingKey(): SecretKey? = (keyStore().getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey

    @Synchronized
    private fun getOrCreateKey(): SecretKey = existingKey() ?: run {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        generator.generateKey()
    }

    private inline fun <T> guard(operation: String, block: () -> T): T = try {
        block()
    } catch (e: SecureStorageException) {
        throw e
    } catch (e: Exception) {
        val permanent = e is KeyPermanentlyInvalidatedException || e is AEADBadTagException ||
            e is UnrecoverableKeyException || e is IllegalArgumentException
        // The cause is kept only by type; its message is never surfaced.
        throw SecureStorageException("Keystore $operation failed: ${e.javaClass.simpleName}", null, permanent)
    }

    companion object {
        const val DEFAULT_ALIAS = "codex_usage_credentials_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_SIZE = 12
        private const val TAG_BYTES = 16
        private const val VERSION: Byte = 1
    }
}
