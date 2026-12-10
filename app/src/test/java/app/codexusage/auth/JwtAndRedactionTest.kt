package app.codexusage.auth

import app.codexusage.core.Redaction
import app.codexusage.testutil.fakeAccessToken
import app.codexusage.testutil.fakeIdToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JwtAndRedactionTest {
    @Test
    fun readsClaims() {
        val id = Jwt.claims(fakeIdToken(email = "a@example.com", accountId = "acct-1", plan = "pro"))!!
        assertEquals("a@example.com", id.email)
        assertEquals("acct-1", id.accountId)
        assertEquals("pro", id.planType)
        assertEquals("user-test", id.userId)
        assertEquals(123L, Jwt.claims(fakeAccessToken(123))!!.expiresAtEpochSec)
    }

    @Test
    fun malformedTokensAreNull() {
        assertNull(Jwt.claims(null))
        assertNull(Jwt.claims("not-a-jwt"))
        assertNull(Jwt.claims("a.%%%.c"))
    }

    @Test
    fun redactsCredentials() {
        val jwt = fakeAccessToken(1)
        val text = "Authorization: Bearer $jwt refresh_token=rt_abcdefghijklmnop123 {\"access_token\":\"xyz123\"} code_verifier=v1"
        val out = Redaction.redact(text)
        assertFalse(out.contains(jwt))
        assertFalse(out.contains("rt_abcdefghijklmnop123"))
        assertFalse(out.contains("xyz123"))
        assertFalse(out.contains("=v1"))
        assertTrue(out.contains("[REDACTED"))
        assertEquals("HTTP 401 status code: 401", Redaction.redact("HTTP 401 status code: 401"))
    }

    @Test
    fun sessionToStringHidesTokens() {
        val s = StoredSession("access-secret", "refresh-secret", "id-secret", "acct", "e@x", "plus", 1, 0)
        assertFalse(s.toString().contains("secret"))
        assertFalse(Credentials("access-secret", "acct").toString().contains("secret"))
    }
}
