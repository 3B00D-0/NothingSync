package com.nothingsync.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Loads installed launchable apps on Android 11 (using QUERY_ALL_PACKAGES + launcher intent)
 * and floats popular messaging/social apps to the top for rapid toggling.
 */
class InstalledAppsRepository(private val context: Context) {

    suspend fun loadLaunchableApps(): List<InstalledAppItem> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val launcherIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val resolved = try {
            pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
        } catch (_: Exception) {
            emptyList()
        }

        val unique = LinkedHashMap<String, InstalledAppItem>()
        for (info in resolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == selfPkg || unique.containsKey(pkg)) continue
            val label = try {
                info.loadLabel(pm)?.toString()?.trim().orEmpty()
            } catch (_: Exception) {
                ""
            }.ifBlank { pkg.substringAfterLast('.') }

            unique[pkg] = InstalledAppItem(
                packageName = pkg,
                label = label,
                isRecommended = pkg in RECOMMENDED_PACKAGES
            )
        }

        unique.values.sortedWith(
            compareByDescending<InstalledAppItem> { it.isRecommended }
                .thenBy { RECOMMENDED_PRIORITY.indexOf(it.packageName).let { idx -> if (idx < 0) 999 else idx } }
                .thenBy { it.label.lowercase(Locale.ROOT) }
        )
    }

    companion object {
        private val RECOMMENDED_PRIORITY = listOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "com.google.android.apps.messaging",
            "com.coloros.mms",
            "com.android.mms",
            "com.instagram.android",
            "com.facebook.orca",
            "com.snapchat.android",
            "com.discord",
            "com.google.android.gm",
            "com.twitter.android",
            "com.viber.voip"
        )

        val RECOMMENDED_PACKAGES: Set<String> = RECOMMENDED_PRIORITY.toSet()
    }
}
