package com.nothingsync.app.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import com.nothingsync.app.util.OppoSetupHelper

/**
 * Static BroadcastReceiver that revives NotificationListener binding and re-arms the
 * persistent JobScheduler guardian after:
 * - Device reboot (BOOT_COMPLETED / LOCKED_BOOT_COMPLETED / QUICKBOOT_POWERON)
 * - In-place app update (MY_PACKAGE_REPLACED)
 * - Accidental swipe-away from Recent Apps (delayed 2.5s ACTION_REBIND_LISTENER alarm)
 */
class SurvivalBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                // Immediately reclaim ~27MB by deleting the update APK right after Android installs it
                com.nothingsync.app.util.UpdateManager.cleanupStaleUpdateFiles(context, forceDeleteAll = true)
                ListenerGuardianJobService.schedule(context)
                tryRebindNotificationListener(context)
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            ACTION_QUICKBOOT_POWERON,
            ACTION_HTC_QUICKBOOT,
            ACTION_REBIND_LISTENER -> {
                ListenerGuardianJobService.schedule(context)
                tryRebindNotificationListener(context)
            }
        }
    }

    companion object {
        const val ACTION_REBIND_LISTENER = "com.nothingsync.app.action.REBIND_LISTENER"
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
        private const val ACTION_HTC_QUICKBOOT = "com.htc.intent.action.QUICKBOOT_POWERON"

        fun tryRebindNotificationListener(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
            try {
                if (OppoSetupHelper.isNotificationListenerEnabled(context)) {
                    NotificationListenerService.requestRebind(
                        ComponentName(context, GlyphNotificationListener::class.java)
                    )
                }
            } catch (_: Exception) {}
        }

        /**
         * Schedules a single lightweight alarm 2.5 seconds after swipe-away so ColorOS finishes
         * its task cleanup and Android immediately rebinds GlyphNotificationListener.
         */
        fun schedulePostSwipeRebind(context: Context) {
            try {
                val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val intent = Intent(context, SurvivalBootReceiver::class.java).apply {
                    this.action = ACTION_REBIND_LISTENER
                }
                val pi = PendingIntent.getBroadcast(
                    context,
                    7110,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                alarm.set(
                    AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + 2_500L,
                    pi
                )
            } catch (_: Exception) {}
        }
    }
}
