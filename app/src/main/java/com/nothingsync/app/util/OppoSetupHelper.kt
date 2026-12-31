package com.nothingsync.app.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.nothingsync.app.service.GlyphNotificationListener

data class OppoSetupStatus(
    val hasPhoneStatePermission: Boolean,
    val canWriteSystemSettings: Boolean,
    val isBatteryOptimizationIgnored: Boolean,
    val isNotificationAccessEnabled: Boolean,
    val isAutoLaunchConfirmed: Boolean,
    val canDrawOverlays: Boolean,
    val hasRearFlashHardware: Boolean,
    val rearFlashCameraId: String?
) {
    val completedCount: Int
        get() = listOf(
            hasPhoneStatePermission,
            canWriteSystemSettings,
            isBatteryOptimizationIgnored,
            isNotificationAccessEnabled,
            isAutoLaunchConfirmed
        ).count { it }

    val totalRequiredCount: Int get() = 5
}

/**
 * Live permission checks and crash-proof ColorOS 11 / Oppo F11 system settings launchers.
 */
object OppoSetupHelper {

    fun checkStatus(
        context: Context,
        autoLaunchConfirmed: Boolean,
        rearFlashCameraId: String?
    ): OppoSetupStatus {
        return OppoSetupStatus(
            hasPhoneStatePermission = hasReadPhoneState(context),
            canWriteSystemSettings = Settings.System.canWrite(context),
            isBatteryOptimizationIgnored = isIgnoringBatteryOptimizations(context),
            isNotificationAccessEnabled = isNotificationListenerEnabled(context),
            isAutoLaunchConfirmed = autoLaunchConfirmed,
            canDrawOverlays = Settings.canDrawOverlays(context),
            hasRearFlashHardware = rearFlashCameraId != null,
            rearFlashCameraId = rearFlashCameraId
        )
    }

    fun hasReadPhoneState(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabledFlat = try {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        } catch (_: Exception) {
            null
        } ?: return false

        val expected = ComponentName(context, GlyphNotificationListener::class.java)
        return enabledFlat.split(':').any { raw ->
            val parsed = ComponentName.unflattenFromString(raw.trim())
            parsed == expected ||
                (parsed?.packageName == expected.packageName &&
                    parsed.className == expected.className)
        }
    }

    fun openWriteSettings(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivitySafely(context, intent)
    }

    fun openOverlayPermissionSettings(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivitySafely(context, intent)
    }

    @SuppressLint("BatteryLife")
    fun openBatteryOptimizationSettings(context: Context) {
        val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStartActivity(context, directIntent)) return

        val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStartActivity(context, listIntent)) return

        openAppDetailsSettings(context)
    }

    fun openNotificationListenerSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivitySafely(context, intent)
    }

    /**
     * Opens Oppo / ColorOS 11 Auto-launch / Startup Manager with verified safe fallback
     * to ACTION_APPLICATION_DETAILS_SETTINGS so it never crashes on any ROM variant.
     */
    fun openOppoAutoLaunchSettings(context: Context): String {
        val colorOsCandidates = listOf(
            ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.startup.StartupAppListActivity"
            ),
            ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.startupapp.StartupAppListActivity"
            ),
            ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.startupmanager.StartupAppListActivity"
            ),
            ComponentName(
                "com.oppo.safe",
                "com.oppo.safe.permission.startup.StartupAppListActivity"
            ),
            ComponentName(
                "com.oplus.battery",
                "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"
            )
        )

        for (component in colorOsCandidates) {
            val intent = Intent().apply {
                this.component = component
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryStartActivity(context, intent)) {
                return "Opened ColorOS Startup Manager — enable Auto-launch for NothingSync."
            }
        }

        openAppDetailsSettings(context)
        return "Opened App Info — go to Battery Usage -> Allow Auto-launch & Background Activity."
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        tryStartActivity(context, intent)
    }

    private fun startActivitySafely(context: Context, intent: Intent) {
        if (!tryStartActivity(context, intent)) {
            openAppDetailsSettings(context)
        }
    }

    private fun tryStartActivity(context: Context, intent: Intent): Boolean {
        return try {
            val resolved = intent.resolveActivity(context.packageManager)
            if (resolved != null) {
                context.startActivity(intent)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }
}
