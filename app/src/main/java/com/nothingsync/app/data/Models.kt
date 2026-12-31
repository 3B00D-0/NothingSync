package com.nothingsync.app.data

enum class ToneCategory(val label: String) {
    CALLS("RINGTONES"),
    NOTIFICATIONS("NOTIFS"),
    ALARMS("ALARMS"),
    UI("UI"),
    IMPORTED("IMPORTED")
}

enum class ToneSource {
    ASSET,
    IMPORTED_FILE
}

data class ToneItem(
    val id: String,
    val displayName: String,
    val fileName: String,
    val extension: String,
    val category: ToneCategory,
    val source: ToneSource,
    /** Relative path inside assets (e.g. "ringtones/calls/01_crossing.ogg") or absolute file path for imported files. */
    val path: String,
    val durationMs: Long = 0L
)

enum class SyncMode(val badge: String, val description: String) {
    GLYPH_METADATA("GLYPH", "Native Nothing OGG metadata"),
    PCM_BEAT_PEAK("PCM", "40ms RMS adaptive beat sync")
}

enum class Sensitivity(
    val label: String,
    val shortLabel: String,
    /** Multiplier against adaptive local/global RMS threshold (higher = stricter, fewer flashes). */
    val rmsThresholdMultiplier: Float,
    /** Multiplier for transient onset detection. */
    val onsetMultiplier: Float,
    /** Brightness threshold (0..4095) when collapsing Nothing Glyph zones into single LED channel. */
    val glyphBrightnessCutoff: Int
) {
    LOW(
        label = "Low",
        shortLabel = "LOW",
        rmsThresholdMultiplier = 1.42f,
        onsetMultiplier = 0.72f,
        glyphBrightnessCutoff = 1600
    ),
    MEDIUM(
        label = "Medium",
        shortLabel = "MED",
        rmsThresholdMultiplier = 1.08f,
        onsetMultiplier = 0.45f,
        glyphBrightnessCutoff = 550
    ),
    HIGH(
        label = "High",
        shortLabel = "HIGH",
        rmsThresholdMultiplier = 0.78f,
        onsetMultiplier = 0.25f,
        glyphBrightnessCutoff = 160
    );

    companion object {
        fun fromIndex(index: Int): Sensitivity = entries.getOrElse(index) { MEDIUM }
        fun fromNameOrDefault(name: String?): Sensitivity =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: MEDIUM
    }
}

data class FlashSegment(
    val on: Boolean,
    val durationMs: Long
)

data class FlashTimeline(
    val toneId: String,
    val mode: SyncMode,
    val sensitivity: Sensitivity,
    val totalDurationMs: Long,
    val segments: List<FlashSegment>
) {
    val activePulseCount: Int
        get() = segments.count { it.on }
}

enum class NotifOutputMode(val shortLabel: String, val label: String) {
    FLASH_ONLY("FLASH", "Flashlight Only"),
    SCREEN_ONLY("SCREEN", "Screen Only (No Flash)"),
    BOTH("BOTH", "Flash + Screen");

    companion object {
        fun fromNameOrDefault(name: String?): NotifOutputMode =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: FLASH_ONLY
    }
}

enum class ScreenEffectStyle(
    val shortLabel: String,
    val zoneLabel: String,
    val description: String
) {
    CAMERA_HALO("NOTCH HALO", "TOP", "Slim glowing arc hugging the top notch"),
    TOP_DOT_BAR("TOP DOTS", "TOP", "4dp Nothing dot-matrix strip along the top edge"),
    GLYPH_PILL("MINI PILL", "TOP", "Compact 5-dot Glyph pill tucked under the notch"),
    EDGE_LINE("SIDE LINES", "EDGE", "Hairline 2.5dp left & right edge glow"),
    CORNER_ARCS("CORNERS", "EDGE", "Ultra-clean glowing arcs on the 4 corners only"),
    EDGE_DOTS("EDGE DOTS", "EDGE", "Minimalist dot-matrix pulses along both side bezels");

    val isFullScreenBounds: Boolean
        get() = zoneLabel == "EDGE"

    companion object {
        fun fromNameOrDefault(name: String?): ScreenEffectStyle =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: CAMERA_HALO
    }
}

enum class ScreenEffectColor(
    val label: String,
    val primaryArgb: Int,
    val secondaryArgb: Int
) {
    NOTHING_RED("RED", 0xFFD71921.toInt(), 0xFFFF4D55.toInt()),
    PURE_WHITE("WHITE", 0xFFFFFFFF.toInt(), 0xFFD4D4D8.toInt()),
    RED_WHITE("DUO", 0xFFFFFFFF.toInt(), 0xFFD71921.toInt());

    companion object {
        fun fromNameOrDefault(name: String?): ScreenEffectColor =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: NOTHING_RED
    }
}

data class SmartGuardsConfig(
    val callSyncEnabled: Boolean = true,
    val notifSyncEnabled: Boolean = true,
    val notifOutputMode: NotifOutputMode = NotifOutputMode.FLASH_ONLY,
    val screenEffectStyle: ScreenEffectStyle = ScreenEffectStyle.CAMERA_HALO,
    val screenEffectColor: ScreenEffectColor = ScreenEffectColor.NOTHING_RED,
    val pocketModeEnabled: Boolean = true,
    val screenOffOnlyNotifications: Boolean = true,
    val quietHoursEnabled: Boolean = false,
    val quietStartMinutes: Int = 23 * 60, // 23:00
    val quietEndMinutes: Int = 7 * 60     // 07:00
) {
    val quietStartHour: Int get() = quietStartMinutes / 60
    val quietStartMinute: Int get() = quietStartMinutes % 60
    val quietEndHour: Int get() = quietEndMinutes / 60
    val quietEndMinute: Int get() = quietEndMinutes % 60

    fun formatStartTime(): String = String.format("%02d:%02d", quietStartHour, quietStartMinute)
    fun formatEndTime(): String = String.format("%02d:%02d", quietEndHour, quietEndMinute)
}

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val isRecommended: Boolean
)
