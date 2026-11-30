package com.minimal.applock

import android.app.Application
import com.minimal.applock.core.LockPolicy

class AppLockApp : Application() {
    lateinit var store: Store
        private set

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
    }
}

/** Process-wide state shared by the accessibility service and the lock screen (same process). */
object LockRuntime {
    val policy = LockPolicy()

    /** True while [LockActivity] exists. Written/read on the main thread (volatile for safety). */
    @Volatile
    var lockUiAlive = false

    /** Set by the service so the lock screen can remove the instant "cover" once it is visible. */
    var coverHider: (() -> Unit)? = null
}
