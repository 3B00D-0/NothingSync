package com.nothingsync.app.engine

import android.content.Context
import com.nothingsync.app.data.FlashSegment
import com.nothingsync.app.data.FlashTimeline
import com.nothingsync.app.data.Sensitivity
import com.nothingsync.app.data.SyncMode
import com.nothingsync.app.data.ToneItem
import com.nothingsync.app.data.ToneRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Dual-Mode Audio-to-Flash Sync Engine (Zero Mic Usage).
 *
 * 1. Mode A: Native Nothing .ogg Glyph Metadata Parser (Vorbis/Opus AUTHOR tag)
 * 2. Mode B: Universal PCM Beat/Peak Extractor via MediaExtractor + MediaCodec
 *
 * Generates and caches millisecond ON/OFF timelines as JSON inside `filesDir/timelines/`
 * so incoming calls and notifications start flashing in < 2ms with zero audio decoding overhead.
 */
class FlashSyncEngine(
    private val context: Context,
    private val toneRepository: ToneRepository
) {
    private val pcmExtractor = PcmBeatExtractor(context)
    private val memoryCache = ConcurrentHashMap<String, FlashTimeline>()

    private val timelinesDir: File
        get() = File(context.filesDir, TIMELINES_DIR).apply { mkdirs() }

    /**
     * Loads a cached timeline from memory or disk JSON synchronously for ultra-fast
     * startup inside TorchSyncService when an incoming call or notification arrives.
     */
    fun loadCachedTimelineFast(toneId: String, sensitivity: Sensitivity): FlashTimeline? {
        val cacheKey = cacheKey(toneId, sensitivity)
        memoryCache[cacheKey]?.let { return it }

        val file = cacheFile(toneId, sensitivity)
        if (!file.exists()) return null

        val parsed = readTimelineJson(file) ?: return null
        memoryCache[cacheKey] = parsed
        return parsed
    }

    /**
     * Returns the cached timeline or generates and persists a fresh one on background threads.
     */
    suspend fun getOrGenerateTimeline(
        tone: ToneItem,
        sensitivity: Sensitivity,
        forceRegenerate: Boolean = false
    ): FlashTimeline = withContext(Dispatchers.Default) {
        val key = cacheKey(tone.id, sensitivity)
        if (!forceRegenerate) {
            memoryCache[key]?.let { return@withContext it }
            val diskFile = cacheFile(tone.id, sensitivity)
            if (diskFile.exists()) {
                readTimelineJson(diskFile)?.let { cached ->
                    memoryCache[key] = cached
                    return@withContext cached
                }
            }
        }

        val generated = generateFreshTimeline(tone, sensitivity)
        memoryCache[key] = generated
        withContext(Dispatchers.IO) {
            writeTimelineJson(cacheFile(tone.id, sensitivity), generated)
        }
        generated
    }

    /**
     * Removes cached timelines for a deleted imported tone.
     */
    fun clearCacheForTone(toneId: String) {
        Sensitivity.entries.forEach { sens ->
            memoryCache.remove(cacheKey(toneId, sens))
            cacheFile(toneId, sens).delete()
        }
    }

    private fun generateFreshTimeline(
        tone: ToneItem,
        sensitivity: Sensitivity
    ): FlashTimeline {
        // Mode A: Native Nothing .ogg Glyph Metadata Parser
        if (tone.extension.equals("ogg", ignoreCase = true)) {
            val glyphSegments = try {
                toneRepository.openInputStream(tone).use { stream ->
                    OggGlyphParser.parseGlyphTimeline(stream, sensitivity)
                }
            } catch (_: Exception) {
                null
            }
            if (!glyphSegments.isNullOrEmpty()) {
                return FlashTimeline(
                    toneId = tone.id,
                    mode = SyncMode.GLYPH_METADATA,
                    sensitivity = sensitivity,
                    totalDurationMs = glyphSegments.sumOf { it.durationMs },
                    segments = glyphSegments
                )
            }
        }

        // Mode B: Universal PCM Beat/Peak Extractor
        val pcmSegments = pcmExtractor.extractSegments(tone, sensitivity)
        if (pcmSegments.isNotEmpty()) {
            return FlashTimeline(
                toneId = tone.id,
                mode = SyncMode.PCM_BEAT_PEAK,
                sensitivity = sensitivity,
                totalDurationMs = pcmSegments.sumOf { it.durationMs },
                segments = pcmSegments
            )
        }

        // Ultimate safety fallback if a corrupted file fails decoding
        val fallback = defaultFallbackSegments()
        return FlashTimeline(
            toneId = tone.id,
            mode = SyncMode.PCM_BEAT_PEAK,
            sensitivity = sensitivity,
            totalDurationMs = fallback.sumOf { it.durationMs },
            segments = fallback
        )
    }

    private fun writeTimelineJson(file: File, timeline: FlashTimeline) {
        try {
            val root = JSONObject().apply {
                put("schemaVersion", SCHEMA_VERSION)
                put("toneId", timeline.toneId)
                put("mode", timeline.mode.name)
                put("sensitivity", timeline.sensitivity.name)
                put("totalDurationMs", timeline.totalDurationMs)
                val segArray = JSONArray()
                for (seg in timeline.segments) {
                    segArray.put(
                        JSONObject().apply {
                            put("on", seg.on)
                            put("durationMs", seg.durationMs)
                        }
                    )
                }
                put("segments", segArray)
            }
            file.writeText(root.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
            // Non-fatal: timeline remains in memoryCache
        }
    }

    private fun readTimelineJson(file: File): FlashTimeline? {
        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            if (root.optInt("schemaVersion", -1) != SCHEMA_VERSION) return null
            val toneId = root.getString("toneId")
            val mode = SyncMode.valueOf(root.getString("mode"))
            val sensitivity = Sensitivity.fromNameOrDefault(root.getString("sensitivity"))
            val segArray = root.getJSONArray("segments")
            val segments = ArrayList<FlashSegment>(segArray.length())
            for (i in 0 until segArray.length()) {
                val obj = segArray.getJSONObject(i)
                val dur = obj.getLong("durationMs")
                if (dur > 0L) {
                    segments.add(FlashSegment(on = obj.getBoolean("on"), durationMs = dur))
                }
            }
            if (segments.isEmpty()) return null
            FlashTimeline(
                toneId = toneId,
                mode = mode,
                sensitivity = sensitivity,
                totalDurationMs = segments.sumOf { it.durationMs },
                segments = segments
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun cacheKey(toneId: String, sensitivity: Sensitivity): String =
        "${toneId}|${sensitivity.name}"

    private fun cacheFile(toneId: String, sensitivity: Sensitivity): File {
        val hash = sha256Short(toneId)
        return File(timelinesDir, "${hash}_${sensitivity.name.lowercase()}.json")
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TIMELINES_DIR = "timelines"
        private const val SCHEMA_VERSION = 3

        fun defaultFallbackSegments(): List<FlashSegment> = listOf(
            FlashSegment(on = true, durationMs = 110L),
            FlashSegment(on = false, durationMs = 90L),
            FlashSegment(on = true, durationMs = 110L),
            FlashSegment(on = false, durationMs = 280L),
            FlashSegment(on = true, durationMs = 180L),
            FlashSegment(on = false, durationMs = 430L)
        )
    }
}
