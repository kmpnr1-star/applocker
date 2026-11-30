package com.minimal.applock

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build

data class AppEntry(val pkg: String, val label: String, val icon: Drawable)

object AppRepository {
    /** All apps that have a launcher icon (what the user sees in the app drawer), except AppLock itself. Blocking. */
    @Suppress("DEPRECATION")
    fun load(pm: PackageManager, ownPackage: String): List<AppEntry> {
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val infos = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(query, PackageManager.ResolveInfoFlags.of(0))
        } else {
            pm.queryIntentActivities(query, 0)
        }
        return infos
            .asSequence()
            .map { it.activityInfo.packageName to it }
            .filter { (pkg, _) -> pkg != ownPackage }
            .distinctBy { (pkg, _) -> pkg }
            .map { (pkg, info) -> AppEntry(pkg, info.loadLabel(pm).toString(), info.loadIcon(pm)) }
            .sortedBy { it.label.lowercase() }
            .toList()
    }
}
