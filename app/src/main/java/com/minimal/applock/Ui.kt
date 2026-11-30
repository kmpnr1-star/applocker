package com.minimal.applock

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors

// Plain programmatic UI: no layouts, no AppCompat/Material, minimal APK size.

internal val COLOR_BG = 0xFF121212.toInt()
internal val COLOR_TEXT = 0xFFFFFFFF.toInt()
internal val COLOR_DIM = 0xFFB0B0B0.toInt()
internal val COLOR_ERROR = 0xFFFF6B6B.toInt()
internal val COLOR_WARN = 0xFFFFC857.toInt()

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

internal fun Context.text(
    value: String,
    sizeSp: Float = 16f,
    color: Int = COLOR_TEXT,
    gravity: Int = Gravity.START,
): TextView = TextView(this).apply {
    text = value
    textSize = sizeSp
    setTextColor(color)
    this.gravity = gravity
}

internal fun Context.passwordField(hintText: String): EditText = EditText(this).apply {
    hint = hintText
    setHintTextColor(COLOR_DIM)
    setTextColor(COLOR_TEXT)
    inputType = InputType.TYPE_CLASS_TEXT or
        InputType.TYPE_TEXT_VARIATION_PASSWORD or
        InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
    maxLines = 1
}

internal fun EditText.takeChars(): CharArray {
    val chars = CharArray(length())
    text.getChars(0, length(), chars, 0)
    text.clear()
    return chars
}

private fun View.showKeyboard() {
    post {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java)?.showSoftInput(this, 0)
    }
}

/** "Enter password" box. Verification (PBKDF2) runs on a background thread. */
internal class PasswordPrompt(
    context: Context,
    private val store: Store,
    titleText: String,
    private val onSuccess: () -> Unit,
) : LinearLayout(context) {

    private val input = context.passwordField("Password")
    private val message = context.text("", 14f, COLOR_ERROR, Gravity.CENTER)
    private val button = Button(context).apply { text = "Unlock" }
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private var busy = false
    private var countdown: Runnable? = null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(context.dp(24), context.dp(48), context.dp(24), context.dp(24))
        addView(context.text(titleText, 22f, gravity = Gravity.CENTER))
        addView(input, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(24) })
        addView(message, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(8) })
        addView(button, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(8) })

        button.setOnClickListener { submit() }
        input.imeOptions = EditorInfo.IME_ACTION_DONE
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) submit()
            true
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        input.showKeyboard()
        val remaining = store.blockedRemainingMs()
        if (remaining > 0) startCountdown(remaining)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacksAndMessages(null)
        executor.shutdown()
    }

    private fun submit() {
        if (busy || !isAttachedToWindow || input.length() == 0) return
        busy = true
        button.isEnabled = false
        val chars = input.takeChars()
        executor.execute {
            val result = store.attempt(chars)
            java.util.Arrays.fill(chars, '\u0000')
            handler.post { onResult(result) }
        }
    }

    private fun onResult(result: AttemptResult) {
        busy = false
        if (!isAttachedToWindow) return
        when (result) {
            AttemptResult.Success -> onSuccess()
            AttemptResult.Wrong -> {
                message.text = "Wrong password"
                button.isEnabled = true
            }
            is AttemptResult.Blocked -> startCountdown(result.remainingMs)
        }
    }

    private fun startCountdown(remainingMs: Long) {
        val until = SystemClock.elapsedRealtime() + remainingMs
        button.isEnabled = false
        input.isEnabled = false
        val tick = object : Runnable {
            override fun run() {
                val left = until - SystemClock.elapsedRealtime()
                if (left <= 0) {
                    message.text = ""
                    button.isEnabled = true
                    input.isEnabled = true
                    input.showKeyboard()
                } else {
                    message.text = "Too many attempts. Try again in ${(left + 999) / 1000} s"
                    handler.postDelayed(this, 500)
                }
            }
        }
        countdown?.let { handler.removeCallbacks(it) }
        countdown = tick
        tick.run()
    }
}

/** Create-password form (first run) or change-password form (asks for the current one too). */
internal class PasswordForm(
    context: Context,
    private val store: Store,
    private val requireCurrent: Boolean,
    private val onDone: () -> Unit,
    private val onCancel: (() -> Unit)? = null,
) : LinearLayout(context) {

    private val current = context.passwordField("Current password")
    private val first = context.passwordField("New password (min ${Store.MIN_PASSWORD_LENGTH} characters)")
    private val second = context.passwordField("Repeat new password")
    private val message = context.text("", 14f, COLOR_ERROR, Gravity.CENTER)
    private val save = Button(context).apply { text = "Save" }
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private var busy = false

    init {
        orientation = VERTICAL
        setPadding(context.dp(24), context.dp(48), context.dp(24), context.dp(24))
        val title = if (requireCurrent) "Change password" else "Create a password"
        addView(context.text(title, 22f, gravity = Gravity.CENTER))
        if (!requireCurrent) {
            addView(context.text("This password protects locked apps and these settings. It cannot be recovered; if you forget it, you must clear the app's data.", 13f, COLOR_DIM), lp(12))
        }
        if (requireCurrent) addView(current, lp(24))
        addView(first, lp(if (requireCurrent) 8 else 24))
        addView(second, lp(8))
        addView(message, lp(8))
        addView(save, lp(8))
        if (onCancel != null) {
            addView(Button(context).apply { text = "Cancel"; setOnClickListener { onCancel.invoke() } }, lp(4))
        }
        save.setOnClickListener { submit() }
    }

    private fun lp(topDp: Int) =
        LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(topDp) }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacksAndMessages(null)
        executor.shutdown()
    }

    private fun submit() {
        if (busy || !isAttachedToWindow) return
        val old = if (requireCurrent) current.takeChars() else CharArray(0)
        val a = first.takeChars()
        val b = second.takeChars()
        if (a.size < Store.MIN_PASSWORD_LENGTH) return fail("Password must be at least ${Store.MIN_PASSWORD_LENGTH} characters", old, a, b)
        if (!a.contentEquals(b)) return fail("Passwords do not match", old, a, b)

        busy = true
        save.isEnabled = false
        executor.execute {
            var error: String? = null
            if (requireCurrent) {
                error = when (val r = store.attempt(old)) {
                    AttemptResult.Success -> null
                    AttemptResult.Wrong -> "Current password is wrong"
                    is AttemptResult.Blocked -> "Too many attempts. Try again in ${(r.remainingMs + 999) / 1000} s"
                }
            }
            if (error == null) store.setPassword(a)
            wipe(old, a, b)
            handler.post {
                busy = false
                if (!isAttachedToWindow) return@post
                if (error == null) onDone() else { message.text = error; save.isEnabled = true }
            }
        }
    }

    private fun fail(text: String, vararg secrets: CharArray) {
        wipe(*secrets)
        message.text = text
    }

    private fun wipe(vararg secrets: CharArray) = secrets.forEach { java.util.Arrays.fill(it, '\u0000') }
}
