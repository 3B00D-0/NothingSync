package com.nothingsync.app.engine

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Hardware-safe Camera2 LED Torch controller designed for Oppo F11 (ColorOS 11 / API 30).
 *
 * - Finds the rear camera ID with flash hardware (`LENS_FACING_BACK` + `FLASH_INFO_AVAILABLE`).
 * - Tracks live torch availability via `CameraManager.TorchCallback` (handles camera-in-use safely).
 * - Deduplicates redundant ON/OFF writes and guarantees `forceOff()` ALWAYS writes `false` safely.
 */
class TorchController(context: Context) {

    private val appContext = context.applicationContext
    private val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val lock = Any()

    @Volatile
    private var cachedCameraId: String? = null

    @Volatile
    private var lastRequestedState: Boolean = false

    private val _isTorchLit = MutableStateFlow(false)
    val isTorchLit: StateFlow<Boolean> = _isTorchLit.asStateFlow()

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeUnavailable(cameraId: String) {
            if (cameraId == cachedCameraId) {
                synchronized(lock) {
                    lastRequestedState = false
                }
                _isTorchLit.value = false
            }
        }

        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            // Do NOT overwrite lastRequestedState here: delayed async HAL callbacks from a prior
            // pulse can arrive after the next rapid toggle and cause missed flashes on MediaTek HAL.
            if (cameraId == cachedCameraId && !enabled && !lastRequestedState) {
                _isTorchLit.value = false
            }
        }
    }

    init {
        cachedCameraId = findRearFlashCameraId()
        try {
            cameraManager.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
        } catch (_: Exception) {
            // Device may lack camera service in virtualized test environments
        }
    }

    fun getFlashCameraId(): String? {
        cachedCameraId?.let { return it }
        val resolved = findRearFlashCameraId()
        cachedCameraId = resolved
        return resolved
    }

    fun hasFlashHardware(): Boolean = getFlashCameraId() != null

    /**
     * Sets torch mode safely. Returns false if hardware is unavailable or busy (e.g., Camera app open).
     */
    fun setTorch(enabled: Boolean): Boolean {
        synchronized(lock) {
            val id = getFlashCameraId() ?: return false
            if (enabled == lastRequestedState) return true

            return try {
                cameraManager.setTorchMode(id, enabled)
                lastRequestedState = enabled
                _isTorchLit.value = enabled
                true
            } catch (_: Exception) {
                lastRequestedState = false
                _isTorchLit.value = false
                false
            }
        }
    }

    /**
     * Unconditionally forces the rear camera LED OFF regardless of cached state.
     * Must always be invoked inside `try / finally` blocks on call end, stop, or error.
     */
    fun forceOff() {
        synchronized(lock) {
            val id = getFlashCameraId()
            lastRequestedState = false
            _isTorchLit.value = false
            if (id != null) {
                try {
                    cameraManager.setTorchMode(id, false)
                } catch (_: Exception) {
                    // Camera may be closed/busy; LED is already off or owned by camera app
                }
            }
        }
    }

    private fun findRearFlashCameraId(): String? {
        return try {
            var fallbackId: String? = null
            for (id in cameraManager.cameraIdList) {
                val chars = cameraManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                if (!hasFlash) continue
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                    return id
                }
                if (fallbackId == null) fallbackId = id
            }
            fallbackId
        } catch (_: Exception) {
            null
        }
    }
}
