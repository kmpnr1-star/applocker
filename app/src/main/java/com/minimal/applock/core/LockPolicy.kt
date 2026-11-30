package com.minimal.applock.core

enum class Action {
    /** Nothing to do. */
    NONE,

    /** Show the lock screen for [Decision.pkg]. */
    LOCK,

    /** The user left the locked app for something unlocked: drop any lock cover. */
    RELEASE,
}

data class Decision(val action: Action, val pkg: String? = null) {
    companion object {
        val NONE = Decision(Action.NONE)
        val RELEASE = Decision(Action.RELEASE)
    }
}

/**
 * Pure state machine that decides what to do when a window comes to the foreground.
 * No Android classes: fully unit-testable. All calls happen on the main thread.
 *
 * State:
 *  - [unlockedPkg]: the one app the user has just unlocked. It stays unlocked only while it
 *    remains the foreground app; any other (non-ignored) foreground change ends that session.
 *  - [challengedPkg]: the app we are currently showing the password screen for.
 */
class LockPolicy {
    private var unlockedPkg: String? = null
    private var challengedPkg: String? = null

    /**
     * @param pkg           package of the window that just came to the foreground
     * @param isLocked      the user marked [pkg] as locked
     * @param isIgnored     [pkg] is system UI / keyboard / system dialog host: it neither
     *                      ends an unlocked session nor triggers a lock
     * @param isLockUi      the window is our own password screen
     * @param lockUiAlive   our password screen is currently alive (or was just launched)
     */
    fun onForeground(
        pkg: String,
        isLocked: Boolean,
        isIgnored: Boolean,
        isLockUi: Boolean,
        lockUiAlive: Boolean,
    ): Decision {
        if (isLockUi || isIgnored) return Decision.NONE
        if (pkg == unlockedPkg) return Decision.NONE

        // A different app is in front: the previously unlocked app is locked again.
        unlockedPkg = null

        if (!isLocked) {
            val hadChallenge = challengedPkg != null
            challengedPkg = null
            return if (hadChallenge) Decision.RELEASE else Decision.NONE
        }
        // Already showing the password screen for this very app: don't relaunch it.
        if (challengedPkg == pkg && lockUiAlive) return Decision.NONE

        challengedPkg = pkg
        return Decision(Action.LOCK, pkg)
    }

    /** Correct password entered for [pkg]. */
    fun onUnlocked(pkg: String) {
        unlockedPkg = pkg
        challengedPkg = null
    }

    /** User backed out of the password screen. */
    fun onLockCancelled() {
        challengedPkg = null
    }

    /** Recents opened, etc.: the unlocked app is no longer considered "in use". */
    fun endSession() {
        unlockedPkg = null
    }

    /**
     * Screen turned off. If an app was unlocked it must be locked again; returns that package
     * so the caller can put the password screen in front of it before the screen comes back on.
     */
    fun onScreenOff(): String? {
        val pkg = unlockedPkg ?: return null
        unlockedPkg = null
        challengedPkg = pkg
        return pkg
    }

    fun reset() {
        unlockedPkg = null
        challengedPkg = null
    }
}
