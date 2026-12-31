package com.nothingsync.app.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.nothingsync.app.NothingSyncApp
import com.nothingsync.app.data.NotifOutputMode
import com.nothingsync.app.data.SmartGuardsConfig
import com.nothingsync.app.engine.FlashSyncEngine
import com.nothingsync.app.util.OppoSetupHelper
import com.nothingsync.app.util.SmartGuardChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * OS-bound NotificationListenerService that survives ColorOS / MIUI / One UI aggressive killing.
 *
 * Also serves as Layers 2 & 3 of NothingSync's screen-off Incoming Call reliability engine:
 * - Layer 2: Registers a zero-drain PhoneStateListener while bound by system_server so incoming
 *   calls still wake the flashlight even when ColorOS suppresses manifest broadcasts while locked!
 * - Layer 3: Detects incoming CATEGORY_CALL notifications (Dialer, InCallUI, WhatsApp, Telegram,
 *   Messenger) and stops immediately in onNotificationRemoved() when answered/dismissed.
 */
class GlyphNotificationListener : NotificationListenerService() {

    private val lastTriggerByPackage = ConcurrentHashMap<String, Long>()
    private val fallbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var fallbackJob: Job? = null

    @Volatile
    private var activeCallNotifKey: String? = null

    @Suppress("DEPRECATION")
    private var livePhoneStateListener: PhoneStateListener? = null

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isServiceBound.value = true
        ListenerGuardianJobService.schedule(this)
        registerLiveCallStateListener()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _isServiceBound.value = false
        unregisterLiveCallStateListener()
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
        // Survive accidental swipe-away from Recent Apps on ColorOS / MIUI
        ListenerGuardianJobService.schedule(this)
        SurvivalBootReceiver.tryRebindNotificationListener(this)
        SurvivalBootReceiver.schedulePostSwipeRebind(this)
    }

    @Suppress("DEPRECATION")
    private fun registerLiveCallStateListener() {
        unregisterLiveCallStateListener()
        if (!OppoSetupHelper.hasReadPhoneState(this)) return
        try {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                    when (state) {
                        TelephonyManager.CALL_STATE_RINGING -> {
                            PhoneStateReceiver.triggerCallFlashSafely(
                                context = this@GlyphNotificationListener,
                                source = "OS-Bound Listener",
                                isVoipCall = false
                            )
                        }
                        TelephonyManager.CALL_STATE_OFFHOOK,
                        TelephonyManager.CALL_STATE_IDLE -> {
                            if (activeCallNotifKey == null) {
                                TorchSyncService.requestImmediateStop(this@GlyphNotificationListener)
                            }
                        }
                    }
                }
            }
            tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            livePhoneStateListener = listener
        } catch (_: Exception) {
            livePhoneStateListener = null
        }
    }

    @Suppress("DEPRECATION")
    private fun unregisterLiveCallStateListener() {
        val listener = livePhoneStateListener ?: return
        livePhoneStateListener = null
        try {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            tm?.listen(listener, PhoneStateListener.LISTEN_NONE)
        } catch (_: Exception) {}
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.key != null && sbn.key == activeCallNotifKey) {
            activeCallNotifKey = null
            TorchSyncService.requestImmediateStop(this)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return

        // Never self-trigger on NothingSync's own foreground notification
        if (pkg == packageName) return

        val notification = sbn.notification ?: return
        val app = NothingSyncApp.from(this)
        val guards = app.preferencesStore.getSmartGuards()

        // LAYER 3 INCOMING CALL DETECTION:
        // Detects system dialer / ColorOS InCallUI / WhatsApp / Telegram incoming ring notifications
        // even when screen is off or manifest broadcasts are delayed!
        val isIncomingCallNotif = notification.category == Notification.CATEGORY_CALL &&
            notification.fullScreenIntent != null
        if (isIncomingCallNotif) {
            if (guards.callSyncEnabled) {
                val isDialerPkg = pkg.contains("dialer", ignoreCase = true) ||
                    pkg.contains("incallui", ignoreCase = true) ||
                    pkg.contains("telecom", ignoreCase = true) ||
                    pkg.contains("phone", ignoreCase = true)
                activeCallNotifKey = sbn.key
                PhoneStateReceiver.triggerCallFlashSafely(
                    context = this,
                    source = if (isDialerPkg) "CallNotif(Dialer)" else "CallNotif(${resolveAppLabel(pkg)})",
                    isVoipCall = !isDialerPkg
                )
            }
            return
        }

        // Ignore ongoing notifications (media players, download bars, foreground services) & group summaries
        if (sbn.isOngoing) return
        val flags = notification.flags
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((flags and Notification.FLAG_FOREGROUND_SERVICE) != 0) return
        if ((flags and Notification.FLAG_LOCAL_ONLY) != 0 && notification.category == Notification.CATEGORY_SERVICE) {
            return
        }

        // Incoming call sync always takes priority
        if (TorchSyncService.isCallSyncActive()) return

        if (!guards.notifSyncEnabled) return
        if (!app.preferencesStore.isPackageEnabled(pkg)) return

        // Fast pre-checks BEFORE even waking TorchSyncService (saves battery & thermals)
        if (SmartGuardChecker.isInQuietHours(guards)) return

        val screenOn = SmartGuardChecker.isScreenOn(this)
        val wantsFlash = when (guards.notifOutputMode) {
            NotifOutputMode.FLASH_ONLY ->
                !(guards.screenOffOnlyNotifications && screenOn) && !SmartGuardChecker.isDeviceTooHotForFlash(this)
            NotifOutputMode.SCREEN_ONLY -> false
            NotifOutputMode.BOTH ->
                !(guards.screenOffOnlyNotifications && screenOn) && !SmartGuardChecker.isDeviceTooHotForFlash(this)
        }
        val wantsScreen = when (guards.notifOutputMode) {
            NotifOutputMode.FLASH_ONLY -> false
            NotifOutputMode.SCREEN_ONLY,
            NotifOutputMode.BOTH ->
                app.screenOverlayController.canDrawOverlay()
        }
        if (!wantsFlash && !wantsScreen) return

        // Global cooldown (2s across all apps) + per-app cooldown (3s) so rapid spam never overworks LED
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
            app.preferencesStore.recordLastTrigger("Notif alert LIVE ($appLabel)")
        } catch (_: Exception) {
            // Android 12-15 fallback if OS blocks background FGS start before battery exemption:
            runDirectFallbackNotificationAlert(app, guards, appLabel)
        }
    }

    private fun runDirectFallbackNotificationAlert(
        app: NothingSyncApp,
        guards: SmartGuardsConfig,
        appLabel: String
    ) {
        fallbackJob?.cancel()
        fallbackJob = fallbackScope.launch {
            var useTorch = false
            var overlayActive = false
            try {
                if (guards.pocketModeEnabled && SmartGuardChecker.isPhoneInPocket(this@GlyphNotificationListener)) {
                    return@launch
                }
                val screenOn = SmartGuardChecker.isScreenOn(this@GlyphNotificationListener)
                val allowFlash = guards.notifOutputMode != NotifOutputMode.SCREEN_ONLY
                val allowScreen = guards.notifOutputMode != NotifOutputMode.FLASH_ONLY

                useTorch = allowFlash &&
                    !(guards.screenOffOnlyNotifications && screenOn) &&
                    !SmartGuardChecker.isDeviceTooHotForFlash(this@GlyphNotificationListener)

                var displayAwake = screenOn
                if (!useTorch && allowScreen && app.screenOverlayController.canDrawOverlay() && !displayAwake) {
                    delay(180L)
                    displayAwake = SmartGuardChecker.isScreenOn(this@GlyphNotificationListener)
                }
                val useScreen = allowScreen && app.screenOverlayController.canDrawOverlay() && displayAwake
                if (!useTorch && !useScreen) return@launch

                val toneId = app.preferencesStore.getSelectedNotifToneId()
                val sens = app.preferencesStore.getSensitivity()
                val segments = app.flashSyncEngine.loadCachedTimelineFast(toneId, sens)?.segments
                    ?.takeIf { it.isNotEmpty() }
                    ?: FlashSyncEngine.defaultFallbackSegments()

                if (useScreen) {
                    overlayActive = app.screenOverlayController.show(guards.screenEffectStyle, guards.screenEffectColor)
                }
                app.preferencesStore.recordLastTrigger("Notif direct LIVE ($appLabel)")

                val startMs = SystemClock.elapsedRealtime()
                var acc = 0L
                for (seg in segments) {
                    if (TorchSyncService.isCallSyncActive()) break
                    if (SystemClock.elapsedRealtime() - startMs >= 5_000L) break
                    acc += seg.durationMs
                    val target = startMs + minOf(acc, 5_000L)
                    if (useTorch) app.torchController.setTorch(seg.on)
                    if (overlayActive) app.screenOverlayController.setBeat(seg.on)
                    while (SystemClock.elapsedRealtime() < target && !TorchSyncService.isCallSyncActive()) {
                        delay(minOf(target - SystemClock.elapsedRealtime(), 30L).coerceAtLeast(1L))
                    }
                }
            } finally {
                if (useTorch) app.torchController.forceOff()
                if (overlayActive) app.screenOverlayController.hide()
            }
        }
    }

    override fun onDestroy() {
        unregisterLiveCallStateListener()
        fallbackJob?.cancel()
        fallbackScope.cancel()
        try {
            val app = NothingSyncApp.from(this)
            app.torchController.forceOff()
            app.screenOverlayController.hide()
        } catch (_: Exception) {}
        super.onDestroy()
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
