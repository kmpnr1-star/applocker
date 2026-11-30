package com.minimal.applock

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.util.concurrent.Executors

/**
 * Settings UI. Every time the user comes back to it a password is required: it never stays
 * unlocked once it leaves the foreground.
 */
class MainActivity : Activity() {

    private lateinit var store: Store
    private var authenticated = false
    private val executor = Executors.newSingleThreadExecutor()
    private var banner: LinearLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        store = (application as AppLockApp).store
    }

    override fun onStart() {
        super.onStart()
        render()
    }

    override fun onResume() {
        super.onResume()
        updateBanner()
    }

    override fun onStop() {
        super.onStop()
        authenticated = false
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }

    private fun render() {
        when {
            !store.hasPassword -> setContentView(scrolling(PasswordForm(this, store, requireCurrent = false, onDone = {
                authenticated = true
                render()
            })))
            !authenticated -> setContentView(scrolling(PasswordPrompt(this, store, "AppLock") {
                authenticated = true
                render()
            }))
            else -> showList()
        }
    }

    private fun scrolling(content: View): View = ScrollView(this).apply {
        setBackgroundColor(COLOR_BG)
        fitsSystemWindows = true
        addView(content)
    }

    private fun showChangePassword() {
        setContentView(scrolling(PasswordForm(this, store, requireCurrent = true, onDone = { render() }, onCancel = { render() })))
    }

    private fun showList() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(COLOR_BG)
            fitsSystemWindows = true
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(8), dp(4))
            addView(text("AppLock", 22f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(Button(context).apply {
                text = "Change password"
                isAllCaps = false
                setOnClickListener { showChangePassword() }
            })
        }
        val bannerBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        banner = bannerBox
        val list = ListView(this).apply {
            divider = null
            setBackgroundColor(COLOR_BG)
        }
        root.addView(top)
        root.addView(bannerBox)
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        updateBanner()

        val loading = text("Loading apps…", 14f, COLOR_DIM)
        bannerBox.addView(loading)
        val pm = packageManager
        executor.execute {
            val apps = AppRepository.load(pm, packageName)
            runOnUiThread {
                if (isDestroyed || !authenticated) return@runOnUiThread
                bannerBox.removeView(loading)
                list.adapter = AppAdapter(this, store, apps)
            }
        }
    }

    private fun isServiceEnabled(): Boolean {
        val am = getSystemService(AccessibilityManager::class.java) ?: return false
        return am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo.serviceInfo.packageName == packageName }
    }

    private fun updateBanner() {
        val box = banner ?: return
        box.removeAllViews()
        if (isServiceEnabled()) {
            box.addView(text("Protection is ON", 14f, 0xFF7CE38B.toInt()))
            return
        }
        box.addView(text("Protection is OFF: locked apps are NOT protected until you enable the AppLock accessibility service.", 14f, COLOR_WARN))
        box.addView(text("If the switch is greyed out (sideloaded app, Android 13+): Settings > Apps > AppLock > ⋮ > Allow restricted settings.", 12f, COLOR_DIM))
        box.addView(Button(this).apply {
            text = "Open accessibility settings"
            isAllCaps = false
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
    }
}

private class AppAdapter(
    private val context: Context,
    private val store: Store,
    private val items: List<AppEntry>,
) : BaseAdapter() {

    override fun getCount() = items.size
    override fun getItem(position: Int) = items[position]
    override fun getItemId(position: Int) = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val row = (convertView as? Row) ?: Row(context)
        val item = items[position]
        row.bind(item, store.lockedPackages.contains(item.pkg)) { checked -> store.setLocked(item.pkg, checked) }
        return row
    }

    private class Row(context: Context) : LinearLayout(context) {
        private val icon = ImageView(context)
        private val label = context.text("", 16f)
        private val toggle = Switch(context)

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(16), context.dp(8), context.dp(16), context.dp(8))
            addView(icon, LayoutParams(context.dp(40), context.dp(40)))
            addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(16) })
            addView(toggle)
            setOnClickListener { toggle.toggle() }
        }

        fun bind(item: AppEntry, locked: Boolean, onToggle: (Boolean) -> Unit) {
            icon.setImageDrawable(item.icon)
            label.text = item.label
            toggle.setOnCheckedChangeListener(null)
            toggle.isChecked = locked
            toggle.setOnCheckedChangeListener { _, checked -> onToggle(checked) }
        }
    }
}
