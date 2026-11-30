package com.minimal.applock

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.TextView
import com.minimal.applock.core.Action

/**
 * Foreground detection + lock enforcement.
 *
 * Event-driven only (no polling, no timers while idle): the system delivers a
 * TYPE_WINDOW_STATE_CHANGED event whenever a window comes to the front. Handling an event is a
 * hash-set lookup in memory.
 *
 * When a locked app appears:
 *  1. an opaque full-screen overlay (TYPE_ACCESSIBILITY_OVERLAY, needs no extra permission) is
 *     added immediately, so the app's content is never visible while the password screen starts;
 *  2. [LockActivity] is started; once it is resumed it removes the overlay;
 *  3. a watchdog re-launches the activity if it did not come up (fail closed: overlay stays).
 */
class AppLockService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var cover: Cover
    private lateinit var store: Store

    private var imePackages: Set<String> = emptySet()
    private var imeRefreshedAt = 0L
    private var lastLaunchAt = 0L
    private var watchdogRuns = 0

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) onScreenOff()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        store = (application as AppLockApp).store
        cover = Cover(this)
        LockRuntime.coverHider = { cover.hide() }
        LockRuntime.policy.reset()
        refreshImePackages()
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenOffReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenOffReceiver, filter)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString().orEmpty()

        // Recents screen (a launcher or SystemUI window): leaving the app, even if the same app is reopened next.
        if (cls.contains("Recents", ignoreCase = true)) {
            LockRuntime.policy.endSession()
            return
        }

        val decision = LockRuntime.policy.onForeground(
            pkg = pkg,
            isLocked = store.lockedPackages.contains(pkg),
            isIgnored = isIgnored(pkg),
            isLockUi = pkg == packageName && cls == LockActivity::class.java.name,
            lockUiAlive = LockRuntime.lockUiAlive || SystemClock.uptimeMillis() - lastLaunchAt < LAUNCH_DEBOUNCE_MS,
        )
        when (decision.action) {
            Action.LOCK -> showLock(decision.pkg ?: return)
            Action.RELEASE -> {
                cover.hide()
                handler.removeCallbacksAndMessages(null)
            }
            Action.NONE -> Unit
        }
    }

    private fun showLock(target: String) {
        watchdogRuns = 0
        cover.show()
        launchLockActivity(target)
        scheduleWatchdog(target)
    }

    private fun launchLockActivity(target: String) {
        lastLaunchAt = SystemClock.uptimeMillis()
        try {
            startActivity(
                Intent(this, LockActivity::class.java)
                    .putExtra(LockActivity.EXTRA_TARGET, target)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION or
                            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
                    ),
            )
        } catch (e: Exception) {
            // The watchdog retries; the cover keeps the app hidden meanwhile.
        }
    }

    private fun scheduleWatchdog(target: String) {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed(object : Runnable {
            override fun run() {
                if (!cover.isShown) return
                if (!LockRuntime.lockUiAlive && watchdogRuns++ < WATCHDOG_MAX_RUNS) {
                    launchLockActivity(target)
                    handler.postDelayed(this, WATCHDOG_INTERVAL_MS)
                }
            }
        }, WATCHDOG_INTERVAL_MS)
    }

    private fun onScreenOff() {
        // An unlocked app must be locked again when the phone is used next: put the
        // password screen in front of it now, while the screen is off.
        val pkg = LockRuntime.policy.onScreenOff() ?: return
        launchLockActivity(pkg)
    }

    private fun isIgnored(pkg: String): Boolean {
        if (pkg in ALWAYS_IGNORED) return true
        val now = SystemClock.uptimeMillis()
        if (now - imeRefreshedAt > IME_REFRESH_MS) refreshImePackages()
        return pkg in imePackages
    }

    private fun refreshImePackages() {
        imeRefreshedAt = SystemClock.uptimeMillis()
        imePackages = try {
            getSystemService(InputMethodManager::class.java)
                ?.enabledInputMethodList
                ?.mapTo(HashSet()) { it.packageName }
                ?: emptySet()
        } catch (e: Exception) {
            imePackages
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        handler.removeCallbacksAndMessages(null)
        LockRuntime.coverHider = null
        if (::cover.isInitialized) cover.hide()
        try {
            unregisterReceiver(screenOffReceiver)
        } catch (e: IllegalArgumentException) {
            // already unregistered
        }
    }

    /** Instant opaque full-screen window, added by the accessibility service itself. */
    private class Cover(private val service: AccessibilityService) {
        private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        private var view: View? = null

        val isShown: Boolean get() = view != null

        fun show() {
            if (view != null) return
            val v = FrameLayout(service).apply {
                setBackgroundColor(0xFF000000.toInt())
                isClickable = true // swallow touches
                addView(
                    TextView(service).apply {
                        text = "Locked"
                        setTextColor(0xFF808080.toInt())
                        textSize = 18f
                        gravity = Gravity.CENTER
                    },
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_SECURE,
                PixelFormat.OPAQUE,
            )
            if (Build.VERSION.SDK_INT >= 28) {
                params.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            try {
                windowManager.addView(v, params)
                view = v
            } catch (e: Exception) {
                // Could not add the overlay; LockActivity alone still protects.
            }
        }

        fun hide() {
            val v = view ?: return
            view = null
            try {
                windowManager.removeView(v)
            } catch (e: Exception) {
                // already gone
            }
        }
    }

    companion object {
        private const val LAUNCH_DEBOUNCE_MS = 500L
        private const val WATCHDOG_INTERVAL_MS = 700L
        private const val WATCHDOG_MAX_RUNS = 10
        private const val IME_REFRESH_MS = 60_000L

        /** Windows of these packages (notification shade, system dialogs host) never change lock state. */
        private val ALWAYS_IGNORED = setOf("com.android.systemui", "android")
    }
}
