package com.nothingsync.app.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.nothingsync.app.service.GlyphNotificationListener

enum class OemFamily {
    OPPO_REALME,
    ONEPLUS,
    XIAOMI,
    SAMSUNG,
    VIVO,
    HUAWEI_HONOR,
    ASUS,
    STOCK_GENERIC
}

data class DeviceOemProfile(
    val family: OemFamily,
    val badgeShort: String,
    val osLabel: String,
    val deviceSummary: String,
    val autoLaunchTitle: String,
    val autoLaunchBadge: String,
    val autoLaunchDescription: String,
    val autoLaunchCheckLabel: String,
    val requiresOemAutoLaunch: Boolean,
    val recentsLockHint: String,
    val recommendedCallDelayMs: Int
)

data class OppoSetupStatus(
    val hasPhoneStatePermission: Boolean,
    val canWriteSystemSettings: Boolean,
    val isBatteryOptimizationIgnored: Boolean,
    val isNotificationAccessEnabled: Boolean,
    val isAutoLaunchConfirmed: Boolean,
    val hasPostNotificationsPermission: Boolean,
    val canDrawOverlays: Boolean,
    val hasRearFlashHardware: Boolean,
    val rearFlashCameraId: String?,
    val deviceProfile: DeviceOemProfile
) {
    val requiresPostNotifications: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    val requiredSteps: List<Boolean>
        get() = buildList {
            add(hasPhoneStatePermission)
            add(canWriteSystemSettings)
            add(isBatteryOptimizationIgnored)
            add(isNotificationAccessEnabled)
            if (requiresPostNotifications) {
                add(hasPostNotificationsPermission)
            }
            if (deviceProfile.requiresOemAutoLaunch) {
                add(isAutoLaunchConfirmed)
            }
        }

    val completedCount: Int
        get() = requiredSteps.count { it }

    val totalRequiredCount: Int
        get() = requiredSteps.size
}

/**
 * Live permission checks, OEM auto-detection, and crash-proof multi-brand background survival
 * launchers supporting Android 8.0 through Android 15+ (Oppo, Realme, OnePlus, Samsung, Xiaomi,
 * Redmi, POCO, Vivo, Huawei, Honor, Pixel, Motorola, Nothing, and Stock Android).
 */
object OppoSetupHelper {

    fun detectDeviceProfile(
        manufacturerRaw: String = Build.MANUFACTURER.orEmpty(),
        brandRaw: String = Build.BRAND.orEmpty(),
        modelRaw: String = Build.MODEL.orEmpty(),
        androidRelease: String = Build.VERSION.RELEASE.orEmpty(),
        sdkInt: Int = Build.VERSION.SDK_INT
    ): DeviceOemProfile {
        val m = manufacturerRaw.lowercase()
        val b = brandRaw.lowercase()
        val combined = "$m $b"
        val cleanModel = modelRaw.trim().ifBlank { "Android Device" }
        val cleanBrand = manufacturerRaw.trim().replaceFirstChar { it.uppercaseChar() }.ifBlank { "Android" }
        val displayModel = if (cleanModel.startsWith(cleanBrand, ignoreCase = true)) {
            cleanModel
        } else {
            "$cleanBrand $cleanModel"
        }
        val summary = "$displayModel • Android $androidRelease (API $sdkInt) • Zero Idle Drain"

        return when {
            combined.contains("oppo") || combined.contains("realme") -> {
                val isRealme = combined.contains("realme")
                DeviceOemProfile(
                    family = OemFamily.OPPO_REALME,
                    badgeShort = if (isRealme) "REALME" else "OPPO",
                    osLabel = if (isRealme) "REALME UI" else "COLOROS",
                    deviceSummary = summary,
                    autoLaunchTitle = if (isRealme) "Realme Auto-Launch" else "Oppo Auto-Launch",
                    autoLaunchBadge = if (isRealme) "REALME UI" else "COLOROS",
                    autoLaunchDescription = "Enable Auto-launch & Allow Background Activity in Startup Manager (safely falls back to App Info).",
                    autoLaunchCheckLabel = "Mark Auto-launch as enabled",
                    requiresOemAutoLaunch = true,
                    recentsLockHint = "Open Recent Apps -> tap the ⋮ menu (or pull down) on NothingSync -> select Lock so Clear All never kills it.",
                    recommendedCallDelayMs = 300
                )
            }

            combined.contains("oneplus") -> DeviceOemProfile(
                family = OemFamily.ONEPLUS,
                badgeShort = "ONEPLUS",
                osLabel = "OXYGENOS",
                deviceSummary = summary,
                autoLaunchTitle = "OnePlus Background Allow",
                autoLaunchBadge = "OXYGENOS",
                autoLaunchDescription = "Allow Auto-launch and set Battery Usage to Unrestricted / Don't Optimize so notifications stay live.",
                autoLaunchCheckLabel = "Mark OxygenOS background access enabled",
                requiresOemAutoLaunch = true,
                recentsLockHint = "Open Recent Apps -> tap ⋮ on NothingSync -> tap Lock so Close All keeps alerts alive.",
                recommendedCallDelayMs = 225
            )

            combined.contains("xiaomi") || combined.contains("redmi") || combined.contains("poco") -> DeviceOemProfile(
                family = OemFamily.XIAOMI,
                badgeShort = "XIAOMI",
                osLabel = "MIUI / HYPEROS",
                deviceSummary = summary,
                autoLaunchTitle = "MIUI / HyperOS AutoStart",
                autoLaunchBadge = "AUTOSTART",
                autoLaunchDescription = "Enable Autostart in Security Center and set Battery Saver to 'No restrictions' so MIUI never kills flash sync.",
                autoLaunchCheckLabel = "Mark MIUI / HyperOS Autostart enabled",
                requiresOemAutoLaunch = true,
                recentsLockHint = "Open Recent Apps -> long-press NothingSync -> tap the Lock icon so Cleaner never stops it.",
                recommendedCallDelayMs = 225
            )

            combined.contains("samsung") -> DeviceOemProfile(
                family = OemFamily.SAMSUNG,
                badgeShort = "SAMSUNG",
                osLabel = "ONE UI",
                deviceSummary = summary,
                autoLaunchTitle = "Samsung Never Sleeping",
                autoLaunchBadge = "ONE UI",
                autoLaunchDescription = "Set Battery to 'Unrestricted' in App Info (or add NothingSync to Never Auto Sleeping Apps in Device Care).",
                autoLaunchCheckLabel = "Mark Samsung Unrestricted battery enabled",
                requiresOemAutoLaunch = true,
                recentsLockHint = "Optional on One UI: Open Recents -> tap the NothingSync icon -> Keep Open for instant wake-ups.",
                recommendedCallDelayMs = 225
            )

            combined.contains("vivo") || combined.contains("iqoo") -> DeviceOemProfile(
                family = OemFamily.VIVO,
                badgeShort = "VIVO",
                osLabel = "FUNTOUCH / ORIGINOS",
                deviceSummary = summary,
                autoLaunchTitle = "Vivo Autostart & Background",
                autoLaunchBadge = "FUNTOUCH",
                autoLaunchDescription = "Enable Autostart and High Background Power Consumption so incoming alerts never get delayed.",
                autoLaunchCheckLabel = "Mark Vivo Autostart enabled",
                requiresOemAutoLaunch = true,
                recentsLockHint = "Open Recent Apps -> pull down or tap ⋮ on NothingSync -> Lock to protect from Clear All.",
                recommendedCallDelayMs = 250
            )

            combined.contains("huawei") || combined.contains("honor") -> DeviceOemProfile(
                family = OemFamily.HUAWEI_HONOR,
                badgeShort = if (combined.contains("honor")) "HONOR" else "HUAWEI",
                osLabel = if (combined.contains("honor")) "MAGICOS" else "EMUI",
                deviceSummary = summary,
                autoLaunchTitle = "App Launch (Manage Manually)",
                autoLaunchBadge = if (combined.contains("honor")) "MAGICOS" else "EMUI",
                autoLaunchDescription = "Switch NothingSync from Manage Automatically to Manage Manually -> enable Auto-launch & Run in background.",
                autoLaunchCheckLabel = "Mark Manual App Launch enabled",
                requiresOemAutoLaunch = true,
                recentsLockHint = "Open Recent Apps -> swipe down on the NothingSync card until the padlock icon appears.",
                recommendedCallDelayMs = 250
            )

            combined.contains("asus") -> DeviceOemProfile(
                family = OemFamily.ASUS,
                badgeShort = "ASUS",
                osLabel = "ZENUI",
                deviceSummary = summary,
                autoLaunchTitle = "Asus Auto-Start Manager",
                autoLaunchBadge = "ZENUI",
                autoLaunchDescription = "Allow NothingSync in Auto-Start Manager so calls and notifications stay reliable after reboot.",
                autoLaunchCheckLabel = "Mark Auto-Start enabled",
                requiresOemAutoLaunch = true,
                recentsLockHint = "Open Recent Apps -> tap the padlock icon on NothingSync to keep it pinned.",
                recommendedCallDelayMs = 200
            )

            else -> {
                val shortTag = when {
                    combined.contains("google") -> "PIXEL"
                    combined.contains("nothing") -> "NOTHING"
                    combined.contains("motorola") || combined.contains("moto") -> "MOTO"
                    combined.contains("sony") -> "SONY"
                    else -> "SETUP"
                }
                DeviceOemProfile(
                    family = OemFamily.STOCK_GENERIC,
                    badgeShort = shortTag,
                    osLabel = "ANDROID",
                    deviceSummary = summary,
                    autoLaunchTitle = "Background Battery Access",
                    autoLaunchBadge = "ANDROID",
                    autoLaunchDescription = "Confirm Battery is set to Unrestricted in App Info for instant background flash wake-ups.",
                    autoLaunchCheckLabel = "Background access confirmed",
                    requiresOemAutoLaunch = false,
                    recentsLockHint = "Anti-Swipe Protection keeps NothingSync safe automatically. You can also lock it in Recents if your launcher supports it.",
                    recommendedCallDelayMs = 150
                )
            }
        }
    }

    fun checkStatus(
        context: Context,
        autoLaunchConfirmed: Boolean,
        rearFlashCameraId: String?
    ): OppoSetupStatus {
        val profile = detectDeviceProfile()
        return OppoSetupStatus(
            hasPhoneStatePermission = hasReadPhoneState(context),
            canWriteSystemSettings = Settings.System.canWrite(context),
            isBatteryOptimizationIgnored = isIgnoringBatteryOptimizations(context),
            isNotificationAccessEnabled = isNotificationListenerEnabled(context),
            isAutoLaunchConfirmed = autoLaunchConfirmed || !profile.requiresOemAutoLaunch,
            hasPostNotificationsPermission = hasPostNotificationsPermission(context),
            canDrawOverlays = Settings.canDrawOverlays(context),
            hasRearFlashHardware = rearFlashCameraId != null,
            rearFlashCameraId = rearFlashCameraId,
            deviceProfile = profile
        )
    }

    fun hasReadPhoneState(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    fun hasPostNotificationsPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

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

    fun openAppNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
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
     * Opens the detected manufacturer's Auto-Launch / Background Manager (ColorOS, MIUI/HyperOS,
     * One UI, OxygenOS, FuntouchOS, EMUI/MagicOS, ZenUI) with guaranteed safe fallback to
     * ACTION_APPLICATION_DETAILS_SETTINGS so it never crashes on any phone.
     */
    fun openOppoAutoLaunchSettings(context: Context): String {
        val profile = detectDeviceProfile()
        val candidates: List<Pair<ComponentName, String>> = when (profile.family) {
            OemFamily.OPPO_REALME -> listOf(
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity") to
                    "Opened ColorOS Startup Manager — enable Auto-launch for NothingSync.",
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity") to
                    "Opened ColorOS Startup Manager — enable Auto-launch for NothingSync.",
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startupmanager.StartupAppListActivity") to
                    "Opened ColorOS Startup Manager — enable Auto-launch for NothingSync.",
                ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity") to
                    "Opened Oppo Startup Manager — enable Auto-launch for NothingSync.",
                ComponentName("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity") to
                    "Opened Battery Manager — allow Background Activity & Auto-launch for NothingSync."
            )

            OemFamily.ONEPLUS -> listOf(
                ComponentName("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity") to
                    "Opened OnePlus Auto-Launch — allow NothingSync.",
                ComponentName("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity") to
                    "Opened OxygenOS Battery Manager — allow Background Activity for NothingSync."
            )

            OemFamily.XIAOMI -> listOf(
                ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity") to
                    "Opened MIUI / HyperOS Autostart — enable NothingSync.",
                ComponentName("com.miui.securitycenter", "com.miui.powercenter.PowerSettings") to
                    "Opened Xiaomi Power Settings — set NothingSync Battery Saver to No Restrictions."
            )

            OemFamily.SAMSUNG -> listOf(
                ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity") to
                    "Opened Samsung Battery — add NothingSync to Never Auto Sleeping Apps.",
                ComponentName("com.samsung.android.sm", "com.samsung.android.sm.battery.ui.BatteryActivity") to
                    "Opened Samsung Battery — set NothingSync to Unrestricted."
            )

            OemFamily.VIVO -> listOf(
                ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity") to
                    "Opened Vivo Autostart — allow NothingSync.",
                ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity") to
                    "Opened Vivo Background Startup Manager — allow NothingSync."
            )

            OemFamily.HUAWEI_HONOR -> listOf(
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity") to
                    "Opened App Launch — set NothingSync to Manage Manually (Auto-launch + Background).",
                ComponentName("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity") to
                    "Opened Honor App Launch — set NothingSync to Manage Manually."
            )

            OemFamily.ASUS -> listOf(
                ComponentName("com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity") to
                    "Opened Asus Auto-Start Manager — allow NothingSync."
            )

            OemFamily.STOCK_GENERIC -> emptyList()
        }

        for ((component, message) in candidates) {
            val intent = Intent().apply {
                this.component = component
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryStartActivity(context, intent)) {
                return message
            }
        }

        openAppDetailsSettings(context)
        return "Opened App Info — go to Battery -> select Unrestricted / Allow Background Activity."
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
