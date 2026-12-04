package com.example.myassistant.skills

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import java.util.Locale

internal fun findLaunchableApps(context: Context, requested: String): List<ApplicationInfo> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val entries = pm.queryIntentActivities(intent, 0).distinctBy { it.activityInfo.packageName }
        .filter { it.activityInfo.packageName != context.packageName }
    val name = requested.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
    if (name.isEmpty()) return emptyList()
    fun labels(entry: android.content.pm.ResolveInfo): List<String> = listOf(
        entry.loadLabel(pm).toString(),
        entry.activityInfo.applicationInfo.loadLabel(pm).toString(),
    ).map { it.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit) }
    val exact = entries.filter { name in labels(it) || it.activityInfo.packageName.equals(requested, ignoreCase = true) }
    val matches = exact.ifEmpty { entries.filter { entry -> name.length >= 3 && labels(entry).any { name in it } } }
    return matches.map { it.activityInfo.applicationInfo }
}
