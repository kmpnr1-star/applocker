package com.minimal.applock

import android.content.Context
import com.minimal.applock.core.AttemptLimiter
import com.minimal.applock.core.PasswordHasher

sealed class AttemptResult {
    object Success : AttemptResult()
    object Wrong : AttemptResult()
    data class Blocked(val remainingMs: Long) : AttemptResult()
}

/**
 * Persistent settings (private SharedPreferences, survives reboots):
 *  - salted password hash (never the password)
 *  - set of locked package names, mirrored in memory so the accessibility service
 *    never touches the disk when handling an event
 *  - brute-force counters
 */
class Store(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val limiter = AttemptLimiter(
        initialFailures = prefs.getInt(KEY_FAILS, 0),
        initialBlockedUntilMs = prefs.getLong(KEY_BLOCKED_UNTIL, 0L),
    )

    @Volatile
    var lockedPackages: Set<String> = prefs.getStringSet(KEY_LOCKED, null)?.toSet() ?: emptySet()
        private set

    val hasPassword: Boolean
        get() = prefs.getString(KEY_HASH, null) != null

    @Synchronized
    fun setLocked(pkg: String, locked: Boolean) {
        val next = if (locked) lockedPackages + pkg else lockedPackages - pkg
        lockedPackages = next
        // commit(), not apply(): a lock toggle must not be lost if the process dies right after.
        prefs.edit().putStringSet(KEY_LOCKED, HashSet(next)).commit()
    }

    @Synchronized
    fun setPassword(password: CharArray) {
        limiter.recordSuccess()
        prefs.edit()
            .putString(KEY_HASH, PasswordHasher.hash(password))
            .putInt(KEY_FAILS, 0)
            .putLong(KEY_BLOCKED_UNTIL, 0L)
            .commit()
    }

    /** Verifies a password guess, applying brute-force throttling. Blocking (PBKDF2): call off the UI thread. */
    @Synchronized
    fun attempt(password: CharArray): AttemptResult {
        val stored = prefs.getString(KEY_HASH, null) ?: return AttemptResult.Wrong
        val remaining = limiter.remainingMs()
        if (remaining > 0) return AttemptResult.Blocked(remaining)

        if (PasswordHasher.verify(password, stored)) {
            limiter.recordSuccess()
            persistLimiter()
            return AttemptResult.Success
        }
        limiter.recordFailure()
        persistLimiter()
        val after = limiter.remainingMs()
        return if (after > 0) AttemptResult.Blocked(after) else AttemptResult.Wrong
    }

    @Synchronized
    fun blockedRemainingMs(): Long = limiter.remainingMs()

    private fun persistLimiter() {
        prefs.edit()
            .putInt(KEY_FAILS, limiter.failures)
            .putLong(KEY_BLOCKED_UNTIL, limiter.blockedUntilMs)
            .commit()
    }

    companion object {
        const val MIN_PASSWORD_LENGTH = 4
        private const val FILE = "applock"
        private const val KEY_HASH = "pw_hash"
        private const val KEY_LOCKED = "locked"
        private const val KEY_FAILS = "fails"
        private const val KEY_BLOCKED_UNTIL = "blocked_until"
    }
}
