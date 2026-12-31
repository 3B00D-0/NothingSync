package com.nothingsync.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight, synchronous SharedPreferences store shared across the Compose UI,
 * PhoneStateReceiver, TorchSyncService, and GlyphNotificationListener.
 */
class PreferencesStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _selectedCallToneId = MutableStateFlow(getSelectedCallToneId())
    val selectedCallToneId: StateFlow<String> = _selectedCallToneId.asStateFlow()

    private val _selectedNotifToneId = MutableStateFlow(getSelectedNotifToneId())
    val selectedNotifToneId: StateFlow<String> = _selectedNotifToneId.asStateFlow()

    private val _sensitivity = MutableStateFlow(getSensitivity())
    val sensitivity: StateFlow<Sensitivity> = _sensitivity.asStateFlow()

    private val _guards = MutableStateFlow(getSmartGuards())
    val guards: StateFlow<SmartGuardsConfig> = _guards.asStateFlow()

    private val _enabledNotifPackages = MutableStateFlow(getEnabledNotifPackages())
    val enabledNotifPackages: StateFlow<Set<String>> = _enabledNotifPackages.asStateFlow()

    private val _oppoAutoLaunchConfirmed = MutableStateFlow(isOppoAutoLaunchConfirmed())
    val oppoAutoLaunchConfirmed: StateFlow<Boolean> = _oppoAutoLaunchConfirmed.asStateFlow()

    private val _excludeFromRecents = MutableStateFlow(isExcludeFromRecentsEnabled())
    val excludeFromRecents: StateFlow<Boolean> = _excludeFromRecents.asStateFlow()

    private val _syncOffsetMs = MutableStateFlow(getSyncOffsetMs())
    val syncOffsetMs: StateFlow<Int> = _syncOffsetMs.asStateFlow()

    private val _lastTriggerDiagnostic = MutableStateFlow(getLastTriggerDiagnostic())
    val lastTriggerDiagnostic: StateFlow<String> = _lastTriggerDiagnostic.asStateFlow()

    fun getSelectedCallToneId(): String =
        prefs.getString(KEY_CALL_TONE_ID, DEFAULT_CALL_TONE_ID) ?: DEFAULT_CALL_TONE_ID

    fun setSelectedCallToneId(toneId: String) {
        prefs.edit().putString(KEY_CALL_TONE_ID, toneId).apply()
        _selectedCallToneId.value = toneId
    }

    fun getSelectedNotifToneId(): String =
        prefs.getString(KEY_NOTIF_TONE_ID, DEFAULT_NOTIF_TONE_ID) ?: DEFAULT_NOTIF_TONE_ID

    fun setSelectedNotifToneId(toneId: String) {
        prefs.edit().putString(KEY_NOTIF_TONE_ID, toneId).apply()
        _selectedNotifToneId.value = toneId
    }

    fun getSensitivity(): Sensitivity =
        Sensitivity.fromNameOrDefault(prefs.getString(KEY_SENSITIVITY, Sensitivity.MEDIUM.name))

    fun setSensitivity(sensitivity: Sensitivity) {
        prefs.edit().putString(KEY_SENSITIVITY, sensitivity.name).apply()
        _sensitivity.value = sensitivity
    }

    fun getSyncOffsetMs(): Int =
        prefs.getInt(KEY_SYNC_OFFSET_MS, DEFAULT_SYNC_OFFSET_MS)
            .coerceIn(MIN_SYNC_OFFSET_MS, MAX_SYNC_OFFSET_MS)

    fun setSyncOffsetMs(offsetMs: Int) {
        val clamped = offsetMs.coerceIn(MIN_SYNC_OFFSET_MS, MAX_SYNC_OFFSET_MS)
        prefs.edit().putInt(KEY_SYNC_OFFSET_MS, clamped).apply()
        _syncOffsetMs.value = clamped
    }

    fun getLastTriggerDiagnostic(): String =
        prefs.getString(KEY_LAST_TRIGGER_DIAG, "No triggers recorded yet") ?: "No triggers recorded yet"

    fun recordLastTrigger(message: String) {
        val cal = java.util.Calendar.getInstance()
        val hh = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val mm = cal.get(java.util.Calendar.MINUTE)
        val ss = cal.get(java.util.Calendar.SECOND)
        val stamped = "%02d:%02d:%02d • %s".format(hh, mm, ss, message)
        prefs.edit().putString(KEY_LAST_TRIGGER_DIAG, stamped).apply()
        _lastTriggerDiagnostic.value = stamped
    }

    fun isExcludeFromRecentsEnabled(): Boolean =
        prefs.getBoolean(KEY_EXCLUDE_FROM_RECENTS, true)

    fun setExcludeFromRecentsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_EXCLUDE_FROM_RECENTS, enabled).apply()
        _excludeFromRecents.value = enabled
    }

    fun getSmartGuards(): SmartGuardsConfig = SmartGuardsConfig(
        callSyncEnabled = prefs.getBoolean(KEY_CALL_SYNC_ENABLED, true),
        notifSyncEnabled = prefs.getBoolean(KEY_NOTIF_SYNC_ENABLED, true),
        notifOutputMode = NotifOutputMode.fromNameOrDefault(
            prefs.getString(KEY_NOTIF_OUTPUT_MODE, NotifOutputMode.FLASH_ONLY.name)
        ),
        screenEffectStyle = ScreenEffectStyle.fromNameOrDefault(
            prefs.getString(KEY_SCREEN_EFFECT_STYLE, ScreenEffectStyle.CAMERA_HALO.name)
        ),
        screenEffectColor = ScreenEffectColor.fromNameOrDefault(
            prefs.getString(KEY_SCREEN_EFFECT_COLOR, ScreenEffectColor.NOTHING_RED.name)
        ),
        // OFF by default so placing the phone face-down to see the rear LED flash is never blocked!
        pocketModeEnabled = prefs.getBoolean(KEY_POCKET_MODE_ENABLED, false),
        screenOffOnlyNotifications = prefs.getBoolean(KEY_SCREEN_OFF_ONLY_NOTIF, true),
        quietHoursEnabled = prefs.getBoolean(KEY_QUIET_HOURS_ENABLED, false),
        quietStartMinutes = prefs.getInt(KEY_QUIET_START_MIN, 23 * 60),
        quietEndMinutes = prefs.getInt(KEY_QUIET_END_MIN, 7 * 60)
    )

    fun updateSmartGuards(transform: (SmartGuardsConfig) -> SmartGuardsConfig) {
        val next = transform(getSmartGuards())
        prefs.edit()
            .putBoolean(KEY_CALL_SYNC_ENABLED, next.callSyncEnabled)
            .putBoolean(KEY_NOTIF_SYNC_ENABLED, next.notifSyncEnabled)
            .putString(KEY_NOTIF_OUTPUT_MODE, next.notifOutputMode.name)
            .putString(KEY_SCREEN_EFFECT_STYLE, next.screenEffectStyle.name)
            .putString(KEY_SCREEN_EFFECT_COLOR, next.screenEffectColor.name)
            .putBoolean(KEY_POCKET_MODE_ENABLED, next.pocketModeEnabled)
            .putBoolean(KEY_SCREEN_OFF_ONLY_NOTIF, next.screenOffOnlyNotifications)
            .putBoolean(KEY_QUIET_HOURS_ENABLED, next.quietHoursEnabled)
            .putInt(KEY_QUIET_START_MIN, next.quietStartMinutes)
            .putInt(KEY_QUIET_END_MIN, next.quietEndMinutes)
            .apply()
        _guards.value = next
    }

    fun getEnabledNotifPackages(): Set<String> {
        if (!prefs.contains(KEY_ENABLED_NOTIF_PACKAGES)) {
            return DEFAULT_RECOMMENDED_PACKAGES
        }
        return prefs.getStringSet(KEY_ENABLED_NOTIF_PACKAGES, emptySet())?.toSet() ?: emptySet()
    }

    fun setPackageEnabled(packageName: String, enabled: Boolean) {
        val current = getEnabledNotifPackages().toMutableSet()
        if (enabled) current.add(packageName) else current.remove(packageName)
        prefs.edit().putStringSet(KEY_ENABLED_NOTIF_PACKAGES, current).apply()
        _enabledNotifPackages.value = current.toSet()
    }

    fun isPackageEnabled(packageName: String): Boolean =
        getEnabledNotifPackages().contains(packageName)

    fun isOppoAutoLaunchConfirmed(): Boolean =
        prefs.getBoolean(KEY_OPPO_AUTOLAUNCH_CONFIRMED, false)

    fun setOppoAutoLaunchConfirmed(confirmed: Boolean) {
        prefs.edit().putBoolean(KEY_OPPO_AUTOLAUNCH_CONFIRMED, confirmed).apply()
        _oppoAutoLaunchConfirmed.value = confirmed
    }

    companion object {
        private const val PREFS_NAME = "nothingsync_prefs"

        private const val KEY_CALL_TONE_ID = "selected_call_tone_id"
        private const val KEY_NOTIF_TONE_ID = "selected_notif_tone_id"
        private const val KEY_SENSITIVITY = "sync_sensitivity"
        private const val KEY_SYNC_OFFSET_MS = "call_sync_offset_v2"
        private const val KEY_LAST_TRIGGER_DIAG = "last_trigger_diagnostic"
        private const val KEY_EXCLUDE_FROM_RECENTS = "exclude_from_recents"
        private const val KEY_CALL_SYNC_ENABLED = "call_sync_enabled"
        private const val KEY_NOTIF_SYNC_ENABLED = "notif_sync_enabled"
        private const val KEY_NOTIF_OUTPUT_MODE = "notif_output_mode"
        private const val KEY_SCREEN_EFFECT_STYLE = "screen_effect_style"
        private const val KEY_SCREEN_EFFECT_COLOR = "screen_effect_color"
        private const val KEY_POCKET_MODE_ENABLED = "pocket_mode_enabled_v2"
        private const val KEY_SCREEN_OFF_ONLY_NOTIF = "screen_off_only_notif"
        private const val KEY_QUIET_HOURS_ENABLED = "quiet_hours_enabled"
        private const val KEY_QUIET_START_MIN = "quiet_start_minutes"
        private const val KEY_QUIET_END_MIN = "quiet_end_minutes"
        private const val KEY_ENABLED_NOTIF_PACKAGES = "enabled_notif_packages"
        private const val KEY_OPPO_AUTOLAUNCH_CONFIRMED = "oppo_autolaunch_confirmed"

        /**
         * Bidirectional real-call sync timing:
         * - 0ms: phase-locked to incoming call arrival with automatic startup-latency seek compensation.
         * - Negative (-25..-1500ms): skips ahead into the timeline (use when flashlight lags behind ringtone).
         * - Positive (+25..+1500ms): delays start (use when flashlight starts ahead of ringtone).
         */
        const val DEFAULT_SYNC_OFFSET_MS = 0
        const val MIN_SYNC_OFFSET_MS = -1500
        const val MAX_SYNC_OFFSET_MS = 1500

        const val DEFAULT_CALL_TONE_ID = "asset:ringtones/studio_calls/01_nothing_pulse.ogg"
        const val DEFAULT_NOTIF_TONE_ID = "asset:ringtones/studio_notifications/01_crystal_drop.ogg"

        val DEFAULT_RECOMMENDED_PACKAGES = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "com.instagram.android",
            "com.facebook.orca",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.android.mms",
            "com.coloros.mms",
            "com.truecaller",
            "com.snapchat.android",
            "com.discord",
            "com.google.android.gm"
        )
    }
}
