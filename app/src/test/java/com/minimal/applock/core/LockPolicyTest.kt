package com.minimal.applock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LockPolicyTest {
    private val locked = setOf("bank", "chat", "photos")
    private val ignored = setOf("systemui", "keyboard")
    private val p = LockPolicy()

    /** Simulates "window of [pkg] came to the foreground". */
    private fun open(pkg: String, lockUiAlive: Boolean = false, lockUi: Boolean = false) =
        p.onForeground(
            pkg = pkg,
            isLocked = pkg in locked,
            isIgnored = pkg in ignored,
            isLockUi = lockUi,
            lockUiAlive = lockUiAlive,
        )

    private fun lock(pkg: String) = Decision(Action.LOCK, pkg)

    @Test
    fun openingLockedAppLocksIt() {
        assertEquals(lock("bank"), open("bank"))
    }

    @Test
    fun openingUnlockedAppDoesNothing() {
        assertEquals(Decision.NONE, open("maps"))
    }

    @Test
    fun afterUnlockSameAppEventsAreIgnored() {
        open("bank")
        p.onUnlocked("bank")
        assertEquals(Decision.NONE, open("bank"))
        assertEquals(Decision.NONE, open("bank"))
    }

    @Test
    fun leavingToHomeRelocksTheApp() {
        open("bank")
        p.onUnlocked("bank")
        assertEquals(Decision.NONE, open("launcher"))
        assertEquals(lock("bank"), open("bank"))
    }

    @Test
    fun notificationShadeAndKeyboardDoNotEndTheSession() {
        open("bank")
        p.onUnlocked("bank")
        assertEquals(Decision.NONE, open("systemui"))
        assertEquals(Decision.NONE, open("keyboard"))
        assertEquals(Decision.NONE, open("bank"))
    }

    @Test
    fun ignoredWindowsNeverTriggerALock() {
        assertEquals(Decision.NONE, open("systemui"))
    }

    @Test
    fun ownLockScreenWindowIsIgnored() {
        open("bank")
        assertEquals(Decision.NONE, open("applock", lockUi = true, lockUiAlive = true))
    }

    @Test
    fun switchingFromUnlockedAppToAnotherLockedAppLocksTheNewOne() {
        open("bank")
        p.onUnlocked("bank")
        assertEquals(lock("chat"), open("chat"))
    }

    @Test
    fun switchingBackToPreviouslyUnlockedAppLocksItAgain() {
        open("bank")
        p.onUnlocked("bank")
        open("chat")
        p.onUnlocked("chat")
        assertEquals(lock("bank"), open("bank"))
    }

    @Test
    fun rapidSwitchingBetweenLockedAppsAlwaysChallengesTheLatest() {
        assertEquals(lock("bank"), open("bank"))
        assertEquals(lock("chat"), open("chat", lockUiAlive = true))
        assertEquals(lock("photos"), open("photos", lockUiAlive = true))
        assertEquals(lock("bank"), open("bank", lockUiAlive = true))
    }

    @Test
    fun repeatedEventsForChallengedAppDoNotRelaunchWhileLockScreenIsAlive() {
        assertEquals(lock("bank"), open("bank"))
        assertEquals(Decision.NONE, open("bank", lockUiAlive = true))
        assertEquals(Decision.NONE, open("bank", lockUiAlive = true))
    }

    @Test
    fun deadLockScreenIsRelaunchedWhenAppIsSeenAgain() {
        assertEquals(lock("bank"), open("bank"))
        // lock screen was killed / dismissed without unlocking, app shows up again
        assertEquals(lock("bank"), open("bank", lockUiAlive = false))
    }

    @Test
    fun leavingChallengedAppForUnlockedAppReleasesTheCover() {
        open("bank")
        assertEquals(Decision.RELEASE, open("launcher"))
        assertEquals(Decision.NONE, open("launcher")) // only once
    }

    @Test
    fun cancellingLockScreenThenReopeningLocksAgain() {
        open("bank")
        p.onLockCancelled()
        assertEquals(lock("bank"), open("bank", lockUiAlive = true))
    }

    @Test
    fun recentsEndsTheSession() {
        open("bank")
        p.onUnlocked("bank")
        p.endSession()
        assertEquals(lock("bank"), open("bank"))
    }

    @Test
    fun screenOffRelocksUnlockedAppAndReportsIt() {
        open("bank")
        p.onUnlocked("bank")
        assertEquals("bank", p.onScreenOff())
        // lock screen is in front now; the app's own events don't relaunch it
        assertEquals(Decision.NONE, open("bank", lockUiAlive = true))
    }

    @Test
    fun screenOffWithoutUnlockedAppDoesNothing() {
        assertNull(p.onScreenOff())
        open("bank")
        assertNull(p.onScreenOff()) // only challenged, never unlocked
    }

    @Test
    fun afterScreenOffEachSecondScreenOffIsNoop() {
        open("bank")
        p.onUnlocked("bank")
        p.onScreenOff()
        assertNull(p.onScreenOff())
    }

    @Test
    fun unlockingOneAppDoesNotUnlockAnother() {
        open("bank")
        p.onUnlocked("bank")
        assertEquals(lock("photos"), open("photos"))
    }

    @Test
    fun resetForgetsEverything() {
        open("bank")
        p.onUnlocked("bank")
        p.reset()
        assertEquals(lock("bank"), open("bank"))
    }
}
