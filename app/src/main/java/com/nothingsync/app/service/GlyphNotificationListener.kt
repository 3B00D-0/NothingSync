package com.nothingsync.app.service

import android.app.Notification
import android.content.ComponentName
import android.os.Build
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import com.nothingsync.app.NothingSyncApp
import com.nothingsync.app.util.SmartGuardChecker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * OS-bound NotificationListenerService that survives ColorOS 11's aggressive background killer.
 *
 * Triggered automatically by Android whenever a notification arrives from a user-enabled app
 * (e.g., WhatsApp, Telegram, SMS, Instagram). Respects Smart Guards (Screen-Off Only, Quiet Hours,
 * and Pocket Mode via TorchSyncService) and debounces rapid burst messages.
 */
class GlyphNotificationListener : NotificationListenerService() {

    private val lastTriggerByPackage = ConcurrentHashMap<String, Long>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isServiceBound.value = true
        ListenerGuardianJobService.schedule(this)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _isServiceBound.value = false
        ListenerGuardianJobService.schedule(this)
        SurvivalBootReceiver.schedulePostSwipeRebind(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                requestRebind(ComponentName(this, GlyphNotificationListener::class.java))
            } catch (_: Exception) {}
        }
    }

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        super.onTaskRemoved(rootIntent)
        // Survive accidental swipe-away from Recent Apps on ColorOS 11
        ListenerGuardianJobService.schedule(this)
        SurvivalBootReceiver.tryRebindNotificationListener(this)
        SurvivalBootReceiver.schedulePostSwipeRebind(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return

        // Never self-trigger on NothingSync's own foreground notification
        if (pkg == packageName) return

        // Ignore ongoing notifications (media players, download bars, foreground services) & group summaries
        if (sbn.isOngoing) return
        val flags = sbn.notification?.flags ?: 0
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((flags and Notification.FLAG_FOREGROUND_SERVICE) != 0) return
        if ((flags and Notification.FLAG_LOCAL_ONLY) != 0 && sbn.notification.category == Notification.CATEGORY_SERVICE) {
            return
        }

        // Incoming call sync always takes priority
        if (TorchSyncService.isCallSyncActive()) return

        val app = NothingSyncApp.from(this)
        val guards = app.preferencesStore.getSmartGuards()
        if (!guards.notifSyncEnabled) return
        if (!app.preferencesStore.isPackageEnabled(pkg)) return

        // Fast pre-checks BEFORE even waking TorchSyncService (saves battery & thermals on ColorOS 11)
        if (SmartGuardChecker.isInQuietHours(guards)) return

        val screenOn = SmartGuardChecker.isScreenOn(this)
        val wantsFlash = when (guards.notifOutputMode) {
            com.nothingsync.app.data.NotifOutputMode.FLASH_ONLY ->
                !(guards.screenOffOnlyNotifications && screenOn) && !SmartGuardChecker.isDeviceTooHotForFlash(this)
            com.nothingsync.app.data.NotifOutputMode.SCREEN_ONLY -> false
            com.nothingsync.app.data.NotifOutputMode.BOTH ->
                !(guards.screenOffOnlyNotifications && screenOn) && !SmartGuardChecker.isDeviceTooHotForFlash(this)
        }
        val wantsScreen = when (guards.notifOutputMode) {
            com.nothingsync.app.data.NotifOutputMode.FLASH_ONLY -> false
            com.nothingsync.app.data.NotifOutputMode.SCREEN_ONLY,
            com.nothingsync.app.data.NotifOutputMode.BOTH ->
                app.screenOverlayController.canDrawOverlay()
        }
        if (!wantsFlash && !wantsScreen) return

        // Global cooldown (2s across all apps) + per-app cooldown (3s) so rapid spam never overworks the LED/overlay
        val now = SystemClock.elapsedRealtime()
        if (now - lastGlobalTriggerMs < GLOBAL_COOLDOWN_MS) return
        val lastFired = lastTriggerByPackage[pkg] ?: 0L
        if (now - lastFired < PACKAGE_COOLDOWN_MS) return
        lastTriggerByPackage[pkg] = now
        lastGlobalTriggerMs = now

        val appLabel = resolveAppLabel(pkg)
        try {
            ContextCompat.startForegroundService(
                this,
                TorchSyncService.createNotifSyncIntent(
                    context = this,
                    sourceLabel = appLabel,
                    bypassGuards = false
                )
            )
        } catch (_: Exception) {
            app.torchController.forceOff()
            app.screenOverlayController.hide()
        }
    }

    private fun resolveAppLabel(packageName: String): String {
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            packageName.substringAfterLast('.')
        }
    }

    companion object {
        private const val GLOBAL_COOLDOWN_MS = 2_000L
        private const val PACKAGE_COOLDOWN_MS = 3_000L

        @Volatile
        private var lastGlobalTriggerMs: Long = 0L

        private val _isServiceBound = MutableStateFlow(false)
        val isServiceBound: StateFlow<Boolean> = _isServiceBound.asStateFlow()
    }
}
