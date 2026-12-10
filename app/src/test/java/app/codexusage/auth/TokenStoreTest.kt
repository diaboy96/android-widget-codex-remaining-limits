package app.codexusage.auth

import app.codexusage.security.SecureStorageException
import app.codexusage.testutil.FakeCipher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TokenStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val session = StoredSession("access-AAAA", "refresh-BBBB", "id-CCCC", "acct", "e@example.com", "plus", 100, 5)

    @Test
    fun roundTripIsEncryptedAtRest() = runTest {
        val cipher = FakeCipher()
        val store = EncryptedFileTokenStore(tmp.root, cipher)
        assertNull(store.read())
        store.write(session)
        assertEquals(session, store.read())
        val raw = File(tmp.root, EncryptedFileTokenStore.FILE_NAME).readBytes().decodeToString()
        assertFalse(raw.contains("refresh-BBBB"))
        assertFalse(File(tmp.root, EncryptedFileTokenStore.FILE_NAME + ".tmp").exists())
    }

    @Test
    fun rotationReplacesWholeRecord() = runTest {
        val store = EncryptedFileTokenStore(tmp.root, FakeCipher())
        store.write(session)
        store.write(session.copy(accessToken = "access-2", refreshToken = "refresh-2"))
        val read = store.read()!!
        assertEquals("access-2", read.accessToken)
        assertEquals("refresh-2", read.refreshToken)
    }

    @Test
    fun clearDeletesFileAndKey() = runTest {
        val cipher = FakeCipher()
        val store = EncryptedFileTokenStore(tmp.root, cipher)
        store.write(session)
        store.clear()
        assertNull(store.read())
        assertTrue(cipher.destroyed)
    }

    @Test
    fun tamperedFileRaisesSecureStorageException() = runTest {
        val store = EncryptedFileTokenStore(tmp.root, FakeCipher())
        store.write(session)
        val f = File(tmp.root, EncryptedFileTokenStore.FILE_NAME)
        val bytes = f.readBytes()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1] + 1).toByte()
        f.writeBytes(bytes)
        try {
            store.read()
            fail()
        } catch (_: SecureStorageException) {
        }
    }

    @Test
    fun keystoreFailureRaisesSecureStorageException() = runTest {
        val cipher = FakeCipher()
        val store = EncryptedFileTokenStore(tmp.root, cipher)
        store.write(session)
        cipher.failDecrypt = true
        try {
            store.read()
            fail()
        } catch (_: SecureStorageException) {
        }
    }
}
