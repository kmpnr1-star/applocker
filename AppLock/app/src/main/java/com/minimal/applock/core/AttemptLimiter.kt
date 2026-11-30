package com.minimal.applock.core

/**
 * Brute-force throttling. The first [FREE_ATTEMPTS] wrong guesses are free; every further
 * wrong guess blocks input for 30 s, doubling each time, capped at 15 min.
 * State is plain numbers so the caller can persist it across restarts.
 */
class AttemptLimiter(
    initialFailures: Int = 0,
    initialBlockedUntilMs: Long = 0L,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    var failures: Int = initialFailures
        private set
    var blockedUntilMs: Long = initialBlockedUntilMs
        private set

    /** Milliseconds until input is allowed again (0 = allowed now). */
    fun remainingMs(): Long = (blockedUntilMs - now()).coerceIn(0L, MAX_BLOCK_MS)

    fun recordFailure() {
        failures++
        val over = failures - FREE_ATTEMPTS
        if (over >= 0) {
            val delay = minOf(BASE_BLOCK_MS shl over.coerceAtMost(10), MAX_BLOCK_MS)
            blockedUntilMs = now() + delay
        }
    }

    fun recordSuccess() {
        failures = 0
        blockedUntilMs = 0L
    }

    companion object {
        const val FREE_ATTEMPTS = 5
        const val BASE_BLOCK_MS = 30_000L
        const val MAX_BLOCK_MS = 15 * 60_000L
    }
}
