package com.nothingsync.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.nothingsync.app.NothingSyncApp
import com.nothingsync.app.util.SmartGuardChecker

/**
 * Zero-idle-drain static BroadcastReceiver for incoming calls on Oppo F11 (ColorOS 11).
 *
 * - EXTRA_STATE_RINGING: captures exact arrival timestamp and starts short-lived TorchSyncService.
 * - EXTRA_STATE_OFFHOOK (answered) / EXTRA_STATE_IDLE (ended): immediately cancels active sync,
 *   forces rear LED OFF as a double safety guarantee, and stops TorchSyncService.
 */
class PhoneStateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return

        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        val app = NothingSyncApp.from(context)

        when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                val ringReceivedElapsed = SystemClock.elapsedRealtime()
                val guards = app.preferencesStore.getSmartGuards()
                if (!guards.callSyncEnabled) return
                if (SmartGuardChecker.isInQuietHours(guards)) return

                // Stop any live UI preview so incoming call owns the torch cleanly
                app.liveSyncPlayer.stop()

                try {
                    ContextCompat.startForegroundService(
                        context,
                        TorchSyncService.createCallSyncIntent(context, ringReceivedElapsed)
                    )
                } catch (_: Exception) {
                    // Fail safely if OS refuses FGS start under extreme restriction
                    app.torchController.forceOff()
                }
            }

            TelephonyManager.EXTRA_STATE_OFFHOOK,
            TelephonyManager.EXTRA_STATE_IDLE -> {
                // Immediately cancel coroutine + unconditionally turn torch OFF + stop service
                TorchSyncService.requestImmediateStop(context)
            }
        }
    }
}
