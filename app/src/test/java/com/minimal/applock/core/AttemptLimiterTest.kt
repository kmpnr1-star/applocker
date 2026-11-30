package com.minimal.applock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttemptLimiterTest {
    private var clock = 1_000_000L
    private fun limiter(failures: Int = 0, until: Long = 0L) = AttemptLimiter(failures, until) { clock }

    @Test
    fun firstFiveFailuresAreFree() {
        val l = limiter()
        repeat(AttemptLimiter.FREE_ATTEMPTS - 1) { l.recordFailure() }
        assertEquals(0L, l.remainingMs())
    }

    @Test
    fun fifthFailureBlocksForThirtySeconds() {
        val l = limiter()
        repeat(AttemptLimiter.FREE_ATTEMPTS) { l.recordFailure() }
        assertEquals(30_000L, l.remainingMs())
        clock += 29_999
        assertEquals(1L, l.remainingMs())
        clock += 1
        assertEquals(0L, l.remainingMs())
    }

    @Test
    fun blockDoublesAndIsCapped() {
        val l = limiter()
        repeat(AttemptLimiter.FREE_ATTEMPTS) { l.recordFailure() }
        l.recordFailure()
        assertEquals(60_000L, l.remainingMs())
        l.recordFailure()
        assertEquals(120_000L, l.remainingMs())
        repeat(30) { l.recordFailure() }
        assertEquals(AttemptLimiter.MAX_BLOCK_MS, l.remainingMs())
    }

    @Test
    fun successResetsEverything() {
        val l = limiter()
        repeat(8) { l.recordFailure() }
        assertTrue(l.remainingMs() > 0)
        l.recordSuccess()
        assertEquals(0, l.failures)
        assertEquals(0L, l.remainingMs())
    }

    @Test
    fun stateRestoredFromPersistedValuesStillBlocks() {
        val l = limiter(failures = 7, until = clock + 45_000)
        assertEquals(45_000L, l.remainingMs())
    }

    @Test
    fun clockMovedBackwardsCannotExtendBlockBeyondCap() {
        val l = limiter(failures = 7, until = clock + 10L * 24 * 3600 * 1000)
        assertEquals(AttemptLimiter.MAX_BLOCK_MS, l.remainingMs())
    }
}
