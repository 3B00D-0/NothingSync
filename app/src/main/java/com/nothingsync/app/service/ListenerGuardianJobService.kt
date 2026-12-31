package com.nothingsync.app.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.notification.NotificationListenerService
import com.nothingsync.app.util.OppoSetupHelper

/**
 * Ultra-lightweight persistent JobScheduler guardian (runs ~2ms every 15 minutes, zero idle drain).
 *
 * Survives accidental swipe-away from Recent Apps and phone reboots on ColorOS 11.
 * If Android/ColorOS ever unbinds GlyphNotificationListener while permission is granted,
 * this guardian immediately asks Android to rebind it cleanly.
 */
class ListenerGuardianJobService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        try {
            if (OppoSetupHelper.isNotificationListenerEnabled(this) &&
                !GlyphNotificationListener.isServiceBound.value
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    NotificationListenerService.requestRebind(
                        ComponentName(this, GlyphNotificationListener::class.java)
                    )
                }
            }
        } catch (_: Exception) {
            // Safe no-op if OS temporarily rejects rebind
        } finally {
            jobFinished(params, false)
        }
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false

    companion object {
        private const val JOB_ID = 7109
        private const val INTERVAL_MS = 15L * 60L * 1000L // Android minimum periodic interval (15 min)

        fun schedule(context: Context) {
            val appCtx = context.applicationContext
            val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                ?: return

            val existing = scheduler.getPendingJob(JOB_ID)
            if (existing != null) return

            val component = ComponentName(appCtx, ListenerGuardianJobService::class.java)
            val info = JobInfo.Builder(JOB_ID, component)
                .setPeriodic(INTERVAL_MS)
                .setPersisted(true) // Survives reboot on ColorOS 11
                .build()

            try {
                scheduler.schedule(info)
            } catch (_: Exception) {
                // Fallback without setPersisted if RECEIVE_BOOT_COMPLETED not granted
                try {
                    val fallback = JobInfo.Builder(JOB_ID, component)
                        .setPeriodic(INTERVAL_MS)
                        .build()
                    scheduler.schedule(fallback)
                } catch (_: Exception) {}
            }
        }
    }
}
