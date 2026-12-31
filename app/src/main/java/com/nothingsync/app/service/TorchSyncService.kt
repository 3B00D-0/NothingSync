package com.nothingsync.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import com.nothingsync.app.MainActivity
import com.nothingsync.app.NothingSyncApp
import com.nothingsync.app.R
import com.nothingsync.app.data.FlashSegment
import com.nothingsync.app.engine.FlashSyncEngine
import com.nothingsync.app.util.OppoSetupHelper
import com.nothingsync.app.util.SmartGuardChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Short-lived ForegroundService that drives the Oppo F11 rear LED flash in exact rhythm
 * with the selected Nothing tone's cached millisecond timeline.
 *
 * Guarantees:
 * - Zero idle runtime: only runs during active ringing or a single notification alert, then calls stopSelf().
 * - Torch ALWAYS turns OFF inside try/finally blocks on call answer, call end, cancellation, or error.
 * - Acquires a bounded PARTIAL_WAKE_LOCK while screen is off and always releases it in finally/onDestroy.
 */
class TorchSyncService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var activeFlashJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel(this)
        // Acquire immediate brief wake lock so screen-off deep sleep never stalls startup on ColorOS/MIUI
        acquireBoundedWakeLock(10_000L)
        // Promote immediately on Android 8–15 (API 34+ shortService compliant)
        startForegroundCompat(buildNotification("Preparing Glyph flash sync..."))
    }

    override fun onTimeout(startId: Int) {
        // Android 14+ shortService timeout safety guard: guarantee LED OFF & clean shutdown
        stopAllAndFinish()
    }

    private fun startForegroundCompat(notification: Notification) {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
        } else {
            0
        }
        androidx.core.app.ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel(this)
        val action = intent?.action

        when (action) {
            ACTION_STOP_SYNC -> {
                stopAllAndFinish()
                return START_NOT_STICKY
            }

            ACTION_START_CALL_SYNC -> {
                val ringReceivedElapsed = intent.getLongExtra(
                    EXTRA_RING_RECEIVED_ELAPSED,
                    SystemClock.elapsedRealtime()
                )
                val isVoipCall = intent.getBooleanExtra(EXTRA_IS_VOIP_CALL, false)
                val triggerSource = intent.getStringExtra(EXTRA_TRIGGER_SOURCE) ?: "Incoming Call"
                startForegroundCompat(buildNotification("Incoming call • Glyph flash active"))
                startCallFlashLoop(ringReceivedElapsed, isVoipCall, triggerSource)
                return START_NOT_STICKY
            }

            ACTION_START_NOTIF_SYNC -> {
                if (isCallSyncRunning.get()) {
                    // Incoming call always takes priority over notification alerts
                    return START_NOT_STICKY
                }
                val bypassGuards = intent.getBooleanExtra(EXTRA_BYPASS_GUARDS, false)
                val sourceLabel = intent.getStringExtra(EXTRA_SOURCE_LABEL) ?: "Notification"
                startForegroundCompat(buildNotification("$sourceLabel • Glyph alert"))
                startNotificationFlashOnce(bypassGuards = bypassGuards, sourceLabel = sourceLabel)
                return START_NOT_STICKY
            }

            else -> {
                stopAllAndFinish()
                return START_NOT_STICKY
            }
        }
    }

    private fun startCallFlashLoop(
        ringReceivedElapsed: Long,
        isVoipCall: Boolean,
        triggerSource: String
    ) {
        val generation = runGeneration.incrementAndGet()
        activeFlashJob?.cancel()
        isCallSyncRunning.set(true)

        val app = NothingSyncApp.from(this)
        val torch = app.torchController

        activeFlashJob = serviceScope.launch {
            acquireBoundedWakeLock(MAX_CALL_DURATION_MS + 5_000L)
            try {
                val guards = app.preferencesStore.getSmartGuards()
                if (!guards.callSyncEnabled) {
                    app.preferencesStore.recordLastTrigger("Call skipped: Call Sync OFF")
                    return@launch
                }
                if (SmartGuardChecker.isInQuietHours(guards)) {
                    app.preferencesStore.recordLastTrigger("Call skipped: Quiet Hours active")
                    return@launch
                }
                if (SmartGuardChecker.isDeviceTooHotForFlash(this@TorchSyncService)) {
                    app.preferencesStore.recordLastTrigger("Call skipped: Battery >= 43°C thermal guard")
                    return@launch
                }
                if (guards.pocketModeEnabled && SmartGuardChecker.isPhoneInPocket(this@TorchSyncService, timeoutMs = 100L)) {
                    app.preferencesStore.recordLastTrigger("Call skipped: Pocket/Face-Down Guard ON")
                    return@launch
                }

                val toneId = app.preferencesStore.getSelectedCallToneId()
                val sensitivity = app.preferencesStore.getSensitivity()
                val segments = resolveSegmentsFast(app, toneId, sensitivity)

                // Deterministic real-call sync: subtract service startup & proximity check latency
                // so flash fires at the exact calibrated millisecond after incoming ring arrival.
                val targetStartDelayMs = app.preferencesStore.getSyncOffsetMs().toLong()
                val alreadyElapsed = SystemClock.elapsedRealtime() - ringReceivedElapsed
                val remainingDelay = targetStartDelayMs - alreadyElapsed
                if (remainingDelay > 0L) {
                    delay(remainingDelay)
                }

                app.preferencesStore.recordLastTrigger("Call flash LIVE ($triggerSource)")

                // Dual-SIM safe ringing watchdog: only use TelephonyManager/AudioManager to stop
                // if the system confirmed RINGING at least once (avoids SIM-2/VoIP false abort at t=0!)
                var observedSystemRinging = !isVoipCall && isSystemActivelyRinging()
                val serviceStartMs = SystemClock.elapsedRealtime()
                while (isActive && generation == runGeneration.get()) {
                    val elapsedTotal = SystemClock.elapsedRealtime() - serviceStartMs
                    if (elapsedTotal >= MAX_CALL_DURATION_MS) break
                    if (!isVoipCall) {
                        val ringingNow = isSystemActivelyRinging()
                        if (ringingNow) {
                            observedSystemRinging = true
                        } else if (observedSystemRinging) {
                            break
                        }
                    }

                    runTimelinePass(
                        torch = torch,
                        segments = segments,
                        maxPassDurationMs = MAX_CALL_DURATION_MS - elapsedTotal,
                        shouldContinue = {
                            isActive && generation == runGeneration.get()
                        }
                    )

                    // Brief rhythmic breath before looping if the tone didn't end with OFF
                    if (isActive && generation == runGeneration.get()) {
                        torch.setTorch(false)
                        if (!isVoipCall && observedSystemRinging && !isSystemActivelyRinging()) break
                        delay(80L)
                    }
                }
            } finally {
                // CRITICAL: Guarantee torch ALWAYS turns off on call end, answer, cancel, or error
                torch.forceOff()
                isCallSyncRunning.set(false)
                releaseWakeLock()
                if (generation == runGeneration.get()) {
                    stopSelfSafely()
                }
            }
        }
    }

    private fun startNotificationFlashOnce(bypassGuards: Boolean, sourceLabel: String) {
        val generation = runGeneration.incrementAndGet()
        activeFlashJob?.cancel()

        val app = NothingSyncApp.from(this)
        val torch = app.torchController
        val overlay = app.screenOverlayController

        activeFlashJob = serviceScope.launch {
            acquireBoundedWakeLock(MAX_NOTIF_DURATION_MS + 3_000L)
            var overlayActive = false
            var useTorch = false
            try {
                val guards = app.preferencesStore.getSmartGuards()
                val screenOn = SmartGuardChecker.isScreenOn(this@TorchSyncService)

                if (!bypassGuards) {
                    if (!guards.notifSyncEnabled) return@launch
                    if (SmartGuardChecker.isInQuietHours(guards)) return@launch
                }

                val allowFlashForMode = guards.notifOutputMode != com.nothingsync.app.data.NotifOutputMode.SCREEN_ONLY
                val allowScreenForMode = guards.notifOutputMode != com.nothingsync.app.data.NotifOutputMode.FLASH_ONLY

                val inPocket = !bypassGuards &&
                    guards.pocketModeEnabled &&
                    SmartGuardChecker.isPhoneInPocket(this@TorchSyncService)
                if (inPocket) return@launch

                useTorch = allowFlashForMode && (
                    bypassGuards || (
                        !(guards.screenOffOnlyNotifications && screenOn) &&
                            !SmartGuardChecker.isDeviceTooHotForFlash(this@TorchSyncService)
                        )
                    )

                var displayAwake = screenOn
                if (!bypassGuards && !useTorch && allowScreenForMode && overlay.canDrawOverlay() && !displayAwake) {
                    // ColorOS "Wake screen on notification" often powers the panel on ~80-150ms after onNotificationPosted
                    delay(180L)
                    displayAwake = SmartGuardChecker.isScreenOn(this@TorchSyncService)
                }

                val useScreen = allowScreenForMode && overlay.canDrawOverlay() && (bypassGuards || displayAwake)

                if (!useTorch && !useScreen) return@launch

                val toneId = app.preferencesStore.getSelectedNotifToneId()
                val sensitivity = app.preferencesStore.getSensitivity()
                val segments = resolveSegmentsFast(app, toneId, sensitivity)

                if (useScreen) {
                    overlayActive = overlay.show(guards.screenEffectStyle, guards.screenEffectColor)
                }

                runTimelinePass(
                    torch = if (useTorch) torch else null,
                    overlay = if (overlayActive) overlay else null,
                    segments = segments,
                    maxPassDurationMs = MAX_NOTIF_DURATION_MS,
                    shouldContinue = {
                        isActive && generation == runGeneration.get() && !isCallSyncRunning.get()
                    }
                )
            } finally {
                // CRITICAL: Guarantee torch turns OFF and overlay is ALWAYS removed cleanly
                if (useTorch) {
                    torch.forceOff()
                }
                if (overlayActive) {
                    overlay.hide()
                }
                releaseWakeLock()
                if (generation == runGeneration.get() && !isCallSyncRunning.get()) {
                    stopSelfSafely()
                }
            }
        }
    }

    private suspend fun resolveSegmentsFast(
        app: NothingSyncApp,
        toneId: String,
        sensitivity: com.nothingsync.app.data.Sensitivity
    ): List<FlashSegment> {
        app.flashSyncEngine.loadCachedTimelineFast(toneId, sensitivity)?.let { cached ->
            if (cached.segments.isNotEmpty()) return cached.segments
        }
        val tone = app.toneRepository.findToneById(toneId)
        if (tone != null) {
            val generated = app.flashSyncEngine.getOrGenerateTimeline(tone, sensitivity)
            if (generated.segments.isNotEmpty()) return generated.segments
        }
        return FlashSyncEngine.defaultFallbackSegments()
    }

    private suspend fun runTimelinePass(
        torch: com.nothingsync.app.engine.TorchController?,
        overlay: com.nothingsync.app.engine.ScreenBeatOverlayController? = null,
        segments: List<FlashSegment>,
        maxPassDurationMs: Long,
        shouldContinue: () -> Boolean
    ) {
        val passStart = SystemClock.elapsedRealtime()
        var cumulativeMs = 0L
        for (segment in segments) {
            if (!shouldContinue()) break
            if (SystemClock.elapsedRealtime() - passStart >= maxPassDurationMs) break

            cumulativeMs += segment.durationMs
            val targetElapsed = passStart + minOf(cumulativeMs, maxPassDurationMs)

            if (torch != null && segment.on && segment.durationMs > MAX_CONTINUOUS_ON_MS) {
                // Duty-cycle thermal breather: never let an unusually long ON block stay lit continuously
                var segmentOnStart = SystemClock.elapsedRealtime()
                torch.setTorch(true)
                overlay?.setBeat(true)
                while (shouldContinue()) {
                    val now = SystemClock.elapsedRealtime()
                    val remaining = targetElapsed - now
                    if (remaining <= 0L) break
                    if (now - segmentOnStart >= MAX_CONTINUOUS_ON_MS && remaining > 90L) {
                        torch.setTorch(false)
                        overlay?.setBeat(false)
                        delay(60L)
                        if (!shouldContinue()) break
                        torch.setTorch(true)
                        overlay?.setBeat(true)
                        segmentOnStart = SystemClock.elapsedRealtime()
                    } else {
                        delay(minOf(remaining, 35L))
                    }
                }
            } else {
                torch?.setTorch(segment.on)
                overlay?.setBeat(segment.on)
                while (shouldContinue()) {
                    val remaining = targetElapsed - SystemClock.elapsedRealtime()
                    if (remaining <= 0L) break
                    delay(minOf(remaining, 35L))
                }
            }
        }
    }

    /**
     * Dual-SIM & OEM safe ringing state check: checks BOTH TelephonyManager.callState AND
     * AudioManager.MODE_RINGTONE so SIM-2 rings on MediaTek phones are detected accurately.
     */
    @Suppress("DEPRECATION")
    private fun isSystemActivelyRinging(): Boolean {
        val tmRinging = if (OppoSetupHelper.hasReadPhoneState(this)) {
            try {
                val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                tm?.callState == TelephonyManager.CALL_STATE_RINGING
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
        val audioRinging = try {
            val am = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            am?.mode == android.media.AudioManager.MODE_RINGTONE
        } catch (_: Exception) {
            false
        }
        return tmRinging || audioRinging
    }

    private fun stopAllAndFinish() {
        runGeneration.incrementAndGet()
        isCallSyncRunning.set(false)
        activeFlashJob?.cancel()
        activeFlashJob = null
        try {
            val app = NothingSyncApp.from(this)
            app.torchController.forceOff()
            app.screenOverlayController.hide()
        } finally {
            releaseWakeLock()
            stopSelfSafely()
        }
    }

    private fun stopSelfSafely() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Exception) {}
        stopSelf()
    }

    private fun acquireBoundedWakeLock(timeoutMs: Long) {
        releaseWakeLock()
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "NothingSync::TorchSyncWakeLock"
            ).apply {
                setReferenceCounted(false)
                acquire(timeoutMs)
            }
        } catch (_: Exception) {}
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        } finally {
            wakeLock = null
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, TorchSyncService::class.java).apply {
            action = ACTION_STOP_SYNC
        }
        val stopPi = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_glyph_notify)
            .setContentTitle("NothingSync")
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(contentPi)
            .addAction(0, "Stop Flash", stopPi)
            .build()
    }

    override fun onDestroy() {
        runGeneration.incrementAndGet()
        isCallSyncRunning.set(false)
        activeFlashJob?.cancel()
        activeFlashJob = null
        try {
            val app = NothingSyncApp.from(this)
            app.torchController.forceOff()
            app.screenOverlayController.hide()
        } finally {
            releaseWakeLock()
            serviceScope.cancel()
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "nothingsync_torch_channel"
        private const val NOTIFICATION_ID = 7101

        const val ACTION_START_CALL_SYNC = "com.nothingsync.app.action.START_CALL_SYNC"
        const val ACTION_START_NOTIF_SYNC = "com.nothingsync.app.action.START_NOTIF_SYNC"
        const val ACTION_STOP_SYNC = "com.nothingsync.app.action.STOP_SYNC"

        private const val EXTRA_BYPASS_GUARDS = "extra_bypass_guards"
        private const val EXTRA_SOURCE_LABEL = "extra_source_label"
        private const val EXTRA_RING_RECEIVED_ELAPSED = "extra_ring_received_elapsed"
        private const val EXTRA_IS_VOIP_CALL = "extra_is_voip_call"
        private const val EXTRA_TRIGGER_SOURCE = "extra_trigger_source"

        private const val MAX_CALL_DURATION_MS = 60_000L
        private const val MAX_NOTIF_DURATION_MS = 5_000L
        private const val MAX_CONTINUOUS_ON_MS = 1_200L

        private val runGeneration = AtomicLong(0L)
        private val isCallSyncRunning = AtomicBoolean(false)

        fun isCallSyncActive(): Boolean = isCallSyncRunning.get()

        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "Glyph Flash Sync",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Shown briefly while rear LED flashes in sync with calls or notifications."
                        setSound(null, null)
                        enableLights(false)
                        enableVibration(false)
                        setShowBadge(false)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        fun createCallSyncIntent(
            context: Context,
            ringReceivedElapsed: Long = SystemClock.elapsedRealtime(),
            isVoipCall: Boolean = false,
            triggerSource: String = "Incoming Call"
        ): Intent = Intent(context, TorchSyncService::class.java).apply {
            action = ACTION_START_CALL_SYNC
            putExtra(EXTRA_RING_RECEIVED_ELAPSED, ringReceivedElapsed)
            putExtra(EXTRA_IS_VOIP_CALL, isVoipCall)
            putExtra(EXTRA_TRIGGER_SOURCE, triggerSource)
        }

        fun createNotifSyncIntent(
            context: Context,
            sourceLabel: String = "Notification",
            bypassGuards: Boolean = false
        ): Intent = Intent(context, TorchSyncService::class.java).apply {
            action = ACTION_START_NOTIF_SYNC
            putExtra(EXTRA_SOURCE_LABEL, sourceLabel)
            putExtra(EXTRA_BYPASS_GUARDS, bypassGuards)
        }

        /**
         * Immediately invalidates any active flash job, forces the rear torch OFF directly,
         * and stops TorchSyncService so the LED can never stay stuck on call answer/end.
         */
        fun requestImmediateStop(context: Context) {
            runGeneration.incrementAndGet()
            isCallSyncRunning.set(false)
            try {
                NothingSyncApp.from(context).torchController.forceOff()
            } catch (_: Exception) {}
            try {
                context.stopService(Intent(context, TorchSyncService::class.java))
            } catch (_: Exception) {}
        }
    }
}
