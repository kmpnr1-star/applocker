package com.minimal.applock.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Salted, iterated password hashing (PBKDF2-HMAC-SHA256, random 128-bit salt per password).
 *
 * Stored format:  pbkdf2-sha256:<iterations>:<base64 salt>:<base64 hash>
 * The iteration count is stored with the hash so it can be raised later without breaking old hashes.
 */
object PasswordHasher {
    const val DEFAULT_ITERATIONS = 150_000
    private const val MAX_ITERATIONS = 10_000_000
    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val TAG = "pbkdf2-sha256"
    private const val SEP = ":"

    private val random = SecureRandom()

    fun hash(password: CharArray, iterations: Int = DEFAULT_ITERATIONS): String {
        require(iterations in 1..MAX_ITERATIONS) { "iterations out of range" }
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val key = derive(password, salt, iterations, KEY_BITS)
        return listOf(TAG, iterations.toString(), encode(salt), encode(key)).joinToString(SEP)
    }

    /** Returns false (never throws) for a wrong password or a malformed stored value. */
    fun verify(password: CharArray, stored: String): Boolean {
        val parts = stored.split(SEP)
        if (parts.size != 4 || parts[0] != TAG) return false
        val iterations = parts[1].toIntOrNull() ?: return false
        if (iterations !in 1..MAX_ITERATIONS) return false
        val salt = decode(parts[2]) ?: return false
        val expected = decode(parts[3]) ?: return false
        if (salt.isEmpty() || expected.isEmpty()) return false
        val actual = derive(password, salt, iterations, expected.size * 8)
        // Constant-time comparison.
        return MessageDigest.isEqual(expected, actual)
    }

    private fun derive(password: CharArray, salt: ByteArray, iterations: Int, bits: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, bits)
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun decode(text: String): ByteArray? =
        try {
            Base64.getDecoder().decode(text)
        } catch (e: IllegalArgumentException) {
            null
        }
}
