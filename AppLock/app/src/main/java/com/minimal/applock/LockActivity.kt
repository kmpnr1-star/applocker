package com.minimal.applock

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.PowerManager
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView

/** Full-screen password screen shown in front of a locked app. */
class LockActivity : Activity() {

    private var target: String = ""
    private var unlocked = false
    private var heading: android.widget.TextView? = null
    private var icon: ImageView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // No screenshots, and a blank thumbnail in the recents list.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        LockRuntime.lockUiAlive = true
        target = intent.getStringExtra(EXTRA_TARGET).orEmpty()

        val store = (application as AppLockApp).store
        val prompt = PasswordPrompt(this, store, "AppLock") { onUnlockSucceeded() }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(40), dp(24), 0)
        }
        icon = ImageView(this)
        heading = text("", 16f, COLOR_DIM, Gravity.CENTER)
        header.addView(icon, LinearLayout.LayoutParams(dp(56), dp(56)))
        header.addView(heading)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header)
            addView(prompt)
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(COLOR_BG)
            isFillViewport = true
            fitsSystemWindows = true
            addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        setContentView(scroll)
        showTarget()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        target = intent.getStringExtra(EXTRA_TARGET).orEmpty()
        showTarget()
    }

    private fun showTarget() {
        var label: CharSequence = target
        var drawable: Drawable? = null
        try {
            val info = packageManager.getApplicationInfo(target, 0)
            label = packageManager.getApplicationLabel(info)
            drawable = packageManager.getApplicationIcon(info)
        } catch (e: Exception) {
            // Package not visible/removed: fall back to the package name.
        }
        heading?.text = "$label is locked"
        icon?.setImageDrawable(drawable)
    }

    override fun onResume() {
        super.onResume()
        LockRuntime.lockUiAlive = true
        // We are now on screen: the instant black cover is no longer needed.
        LockRuntime.coverHider?.invoke()
    }

    override fun onStop() {
        super.onStop()
        // Left without unlocking (Home, Recents, another app): disappear, so a stale lock
        // screen is never revived. Not when the screen merely turned off: the lock screen
        // must still be there when the user wakes the phone.
        val interactive = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        if (!unlocked && !isChangingConfigurations && interactive) finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        LockRuntime.lockUiAlive = false
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onBackPressed() {
        // Back must not reveal the locked app: go to the home screen instead.
        LockRuntime.policy.onLockCancelled()
        startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        finish()
    }

    private fun onUnlockSucceeded() {
        unlocked = true
        LockRuntime.policy.onUnlocked(target)
        finish()
    }

    companion object {
        const val EXTRA_TARGET = "target"
    }
}
