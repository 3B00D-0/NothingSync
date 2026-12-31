package com.nothingsync.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.nothingsync.app.NothingSyncApp
import com.nothingsync.app.util.SmartGuardChecker

/**
 * Zero-idle-drain static BroadcastReceiver for incoming calls (Layer 1 of 3-layer call wake).
 *
 * Acquires a brief 5-second handoff PARTIAL_WAKE_LOCK before starting TorchSyncService so the CPU
 * never re-enters deep sleep while the screen is OFF before the foreground service takes over.
 */
class PhoneStateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return

        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        val app = NothingSyncApp.from(context)

        when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                triggerCallFlashSafely(context, source = "PhoneStateReceiver", isVoipCall = false)
            }

            TelephonyManager.EXTRA_STATE_OFFHOOK,
            TelephonyManager.EXTRA_STATE_IDLE -> {
                TorchSyncService.requestImmediateStop(context)
            }
        }
    }

    companion object {
        private const val TRIGGER_DEBOUNCE_MS = 1_500L

        @Volatile
        private var lastCallTriggerElapsed: Long = 0L

        /**
         * Unified, deduplicated entry point shared by:
         * 1. Static PhoneStateReceiver (PHONE_STATE broadcast)
         * 2. OS-bound GlyphNotificationListener's live PhoneStateListener (bypasses ColorOS screen-off freeze)
         * 3. GlyphNotificationListener's CATEGORY_CALL detector (covers GSM + Dual-SIM + WhatsApp/Telegram calls)
         */
        fun triggerCallFlashSafely(
            context: Context,
            source: String,
            isVoipCall: Boolean
        ) {
            val now = SystemClock.elapsedRealtime()
            val app = NothingSyncApp.from(context)
            val guards = app.preferencesStore.getSmartGuards()
            if (!guards.callSyncEnabled) {
                app.preferencesStore.recordLastTrigger("Call skipped: Call Sync toggle is OFF")
                return
            }
            if (SmartGuardChecker.isInQuietHours(guards)) {
                app.preferencesStore.recordLastTrigger("Call skipped: Quiet Hours active")
                return
            }

            // Deduplicate across all 3 redundant wake layers so one call starts TorchSyncService once
            if (TorchSyncService.isCallSyncActive() || (now - lastCallTriggerElapsed) < TRIGGER_DEBOUNCE_MS) {
                return
            }
            lastCallTriggerElapsed = now

            // Acquire immediate short handoff wake lock so screen-off deep sleep cannot delay service start
            acquireHandoffWakeLock(context)

            // Stop any live UI preview cleanly
            app.liveSyncPlayer.stop()

            val screenState = if (SmartGuardChecker.isScreenOn(context)) "Screen ON" else "Screen OFF"
            try {
                ContextCompat.startForegroundService(
                    context,
                    TorchSyncService.createCallSyncIntent(
                        context = context,
                        ringReceivedElapsed = now,
                        isVoipCall = isVoipCall,
                        triggerSource = "$source • $screenState"
                    )
                )
            } catch (e: Exception) {
                app.preferencesStore.recordLastTrigger("Call FGS blocked ($source): ${e.javaClass.simpleName}")
                app.torchController.forceOff()
            }
        }

        private fun acquireHandoffWakeLock(context: Context) {
            try {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                val wl = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "NothingSync::CallWakeHandoff"
                )
                wl.setReferenceCounted(false)
                wl.acquire(5_000L)
            } catch (_: Exception) {}
        }
    }
}
