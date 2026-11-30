package com.minimal.applock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordHasherTest {
    // Low iteration count only to keep the tests fast; production default is DEFAULT_ITERATIONS.
    private val fast = 1_000

    @Test
    fun correctPasswordVerifies() {
        val stored = PasswordHasher.hash("correct horse".toCharArray(), fast)
        assertTrue(PasswordHasher.verify("correct horse".toCharArray(), stored))
    }

    @Test
    fun wrongPasswordIsRejected() {
        val stored = PasswordHasher.hash("correct horse".toCharArray(), fast)
        assertFalse(PasswordHasher.verify("correct horsf".toCharArray(), stored))
        assertFalse(PasswordHasher.verify("".toCharArray(), stored))
        assertFalse(PasswordHasher.verify("Correct horse".toCharArray(), stored))
    }

    @Test
    fun samePasswordGetsDifferentSaltAndHash() {
        val a = PasswordHasher.hash("1234".toCharArray(), fast)
        val b = PasswordHasher.hash("1234".toCharArray(), fast)
        assertNotEquals(a, b)
        assertNotEquals(a.split(":")[2], b.split(":")[2]) // salt
        assertNotEquals(a.split(":")[3], b.split(":")[3]) // hash
        assertTrue(PasswordHasher.verify("1234".toCharArray(), a))
        assertTrue(PasswordHasher.verify("1234".toCharArray(), b))
    }

    @Test
    fun storedValueNeverContainsThePassword() {
        val stored = PasswordHasher.hash("s3cretPassw0rd".toCharArray(), fast)
        assertFalse(stored.contains("s3cretPassw0rd"))
    }

    @Test
    fun formatIsSelfDescribing() {
        val parts = PasswordHasher.hash("x".toCharArray(), fast).split(":")
        assertEquals(4, parts.size)
        assertEquals("pbkdf2-sha256", parts[0])
        assertEquals("1000", parts[1])
    }

    @Test
    fun iterationCountFromStoredValueIsUsed() {
        // A hash made with N iterations must still verify when the default changes later.
        val stored = PasswordHasher.hash("pw".toCharArray(), 2_000)
        assertTrue(PasswordHasher.verify("pw".toCharArray(), stored))
    }

    @Test
    fun unicodePasswordsWork() {
        val stored = PasswordHasher.hash("סיסמה-🔒-ü".toCharArray(), fast)
        assertTrue(PasswordHasher.verify("סיסמה-🔒-ü".toCharArray(), stored))
        assertFalse(PasswordHasher.verify("סיסמה-🔒-u".toCharArray(), stored))
    }

    @Test
    fun malformedStoredValuesNeverThrowAndNeverVerify() {
        val pw = "pw".toCharArray()
        assertFalse(PasswordHasher.verify(pw, ""))
        assertFalse(PasswordHasher.verify(pw, "garbage"))
        assertFalse(PasswordHasher.verify(pw, "pbkdf2-sha256:abc:AAAA:AAAA"))
        assertFalse(PasswordHasher.verify(pw, "pbkdf2-sha256:0:AAAA:AAAA"))
        assertFalse(PasswordHasher.verify(pw, "pbkdf2-sha256:1000:!!!:AAAA"))
        assertFalse(PasswordHasher.verify(pw, "pbkdf2-sha256:1000::"))
        assertFalse(PasswordHasher.verify(pw, "md5:1000:AAAA:AAAA"))
        assertFalse(PasswordHasher.verify(pw, "pbkdf2-sha256:99999999999:AAAA:AAAA"))
    }

    @Test
    fun tamperedHashIsRejected() {
        val stored = PasswordHasher.hash("pw".toCharArray(), fast)
        val parts = stored.split(":").toMutableList()
        parts[3] = parts[3].reversed()
        assertFalse(PasswordHasher.verify("pw".toCharArray(), parts.joinToString(":")))
    }
}
