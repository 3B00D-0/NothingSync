package com.nothingsync.app.util

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.PowerManager
import com.nothingsync.app.data.SmartGuardsConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar
import kotlin.coroutines.resume

/**
 * Smart Guard evaluators for Pocket Mode (proximity), Quiet Hours (DND),
 * Screen-Off Only, and Thermal Protection (battery >= 43.0°C).
 */
object SmartGuardChecker {

    /** 43.0°C in tenths of a degree Celsius (BatteryManager.EXTRA_TEMPERATURE units). */
    const val THERMAL_CUTOFF_TENTHS_C = 430

    /**
     * Pure time-window check supporting both daytime windows (e.g. 13:00-15:00)
     * and overnight windows spanning midnight (e.g. 23:00-07:00).
     */
    fun isInQuietHours(
        config: SmartGuardsConfig,
        nowMinutesOfDay: Int = currentMinutesOfDay()
    ): Boolean {
        if (!config.quietHoursEnabled) return false
        val start = config.quietStartMinutes.coerceIn(0, 1439)
        val end = config.quietEndMinutes.coerceIn(0, 1439)
        if (start == end) return false

        return if (start < end) {
            nowMinutesOfDay in start until end
        } else {
            // Overnight window crossing midnight
            nowMinutesOfDay >= start || nowMinutesOfDay < end
        }
    }

    fun currentMinutesOfDay(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    fun isScreenOn(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isInteractive
    }

    /**
     * Zero-permission hardware thermal guard: skips flashing if device chassis/battery
     * temperature reaches or exceeds 43.0°C (e.g. charging in hot weather or heavy gaming).
     */
    fun isDeviceTooHotForFlash(
        context: Context,
        cutoffTenthsC: Int = THERMAL_CUTOFF_TENTHS_C
    ): Boolean {
        return try {
            val batteryIntent = context.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            ) ?: return false
            val tempTenthsC = batteryIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
            tempTenthsC >= cutoffTenthsC
        } catch (_: Exception) {
            false
        }
    }

    /**
     * One-shot non-blocking proximity sensor check for Pocket Mode.
     * Registers Sensor.TYPE_PROXIMITY briefly (~160ms max), reads one sample, and immediately
     * unregisters so idle sensor power consumption is strictly zero.
     */
    suspend fun isPhoneInPocket(context: Context, timeoutMs: Long = 160L): Boolean {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return false
        val proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
            ?: return false

        val reading = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Boolean> { cont ->
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        val distance = event.values.firstOrNull() ?: proximitySensor.maximumRange
                        val maxRange = proximitySensor.maximumRange
                        val isNear = distance < maxRange && distance < 5.0f
                        sensorManager.unregisterListener(this)
                        if (cont.isActive) cont.resume(isNear)
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }

                cont.invokeOnCancellation {
                    try {
                        sensorManager.unregisterListener(listener)
                    } catch (_: Exception) {}
                }

                val registered = try {
                    sensorManager.registerListener(
                        listener,
                        proximitySensor,
                        SensorManager.SENSOR_DELAY_FASTEST
                    )
                } catch (_: Exception) {
                    false
                }
                if (!registered && cont.isActive) {
                    cont.resume(false)
                }
            }
        }
        return reading ?: false
    }
}
