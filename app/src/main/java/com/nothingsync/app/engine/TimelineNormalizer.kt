package com.nothingsync.app.engine

import com.nothingsync.app.data.FlashSegment
import com.nothingsync.app.data.Sensitivity
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin signal processing and timeline normalization logic.
 * Enforces the Oppo F11 hardware safety floor (minimum 45ms between torch state transitions)
 * so the Camera2 torch HAL never lags, drops toggles, or locks up.
 */
object TimelineNormalizer {

    const val MIN_SWITCH_INTERVAL_MS = 45L
    const val RMS_WINDOW_MS = 40L

    /**
     * Converts an array of per-window RMS amplitudes (0f..1f, typically 40ms windows)
     * into rhythmic ON/OFF flash segments using an adaptive local+global threshold
     * combined with transient onset detection.
     */
    fun buildSegmentsFromRmsWindows(
        rmsValues: FloatArray,
        windowMs: Long = RMS_WINDOW_MS,
        sensitivity: Sensitivity = Sensitivity.MEDIUM,
        minIntervalMs: Long = MIN_SWITCH_INTERVAL_MS
    ): List<FlashSegment> {
        if (rmsValues.isEmpty()) return emptyList()

        val maxRms = rmsValues.maxOrNull() ?: 0f
        if (maxRms <= 0.002f) {
            // Virtually silent audio
            return listOf(FlashSegment(on = false, durationMs = max(minIntervalMs, rmsValues.size * windowMs)))
        }

        // Dynamic noise floor: keeps silent pauses cleanly dark
        val noiseFloor = max(0.012f, maxRms * 0.085f)

        // Compute mean RMS across non-silent frames
        var activeSum = 0.0
        var activeCount = 0
        for (v in rmsValues) {
            if (v >= noiseFloor) {
                activeSum += v
                activeCount++
            }
        }
        val globalActiveMean = if (activeCount > 0) (activeSum / activeCount).toFloat() else maxRms * 0.5f

        // Local sliding window radius (~600ms total span for 40ms windows -> radius = 7)
        val radius = max(3, (300L / max(1L, windowMs)).toInt())
        val rawStates = BooleanArray(rmsValues.size)

        var consecutiveOn = 0
        val maxSustainedWindows = max(4, (320L / max(1L, windowMs)).toInt())

        for (i in rmsValues.indices) {
            val current = rmsValues[i]
            if (current < noiseFloor) {
                rawStates[i] = false
                consecutiveOn = 0
                continue
            }

            // Compute local active neighborhood mean
            val from = max(0, i - radius)
            val to = min(rmsValues.lastIndex, i + radius)
            var localSum = 0.0
            var localCount = 0
            for (j in from..to) {
                if (rmsValues[j] >= noiseFloor * 0.7f) {
                    localSum += rmsValues[j]
                    localCount++
                }
            }
            val localMean = if (localCount > 0) (localSum / localCount).toFloat() else globalActiveMean

            // Blend local envelope with global mean so quiet intros still pulse & loud drops stay rhythmic
            val baseline = localMean * 0.65f + globalActiveMean * 0.35f
            val adaptiveThreshold = max(noiseFloor * 1.15f, baseline * sensitivity.rmsThresholdMultiplier)

            val prev = if (i > 0) rmsValues[i - 1] else 0f
            val onsetDelta = current - prev
            val onsetThreshold = max(noiseFloor * 0.75f, baseline * sensitivity.onsetMultiplier)

            var isOn = current >= adaptiveThreshold ||
                (current >= noiseFloor * 1.4f && onsetDelta >= onsetThreshold)

            // Prevent long continuous drones from keeping the LED stuck solid without rhythmic breathing
            if (isOn) {
                consecutiveOn++
                if (consecutiveOn > maxSustainedWindows && current < localMean * 1.18f && onsetDelta <= 0f) {
                    isOn = false
                    consecutiveOn = 0
                }
            } else {
                consecutiveOn = 0
            }

            rawStates[i] = isOn
        }

        // Guarantee short notification tones that have audible sound get at least one crisp flash
        if (rawStates.none { it }) {
            var peakIndex = 0
            var peakVal = -1f
            for (i in rmsValues.indices) {
                if (rmsValues[i] > peakVal) {
                    peakVal = rmsValues[i]
                    peakIndex = i
                }
            }
            if (peakVal >= noiseFloor * 0.5f) {
                rawStates[peakIndex] = true
                if (peakIndex + 1 < rawStates.size) {
                    rawStates[peakIndex + 1] = true
                }
            }
        }

        // Convert boolean window states to raw segments
        val rawSegments = booleanFramesToSegments(rawStates, windowMs.toDouble())
        return enforceMinSwitchInterval(rawSegments, minIntervalMs)
    }

    /**
     * Converts a fixed-rate boolean frame array into coalesced FlashSegments without rounding drift.
     */
    fun booleanFramesToSegments(frames: BooleanArray, frameDurationMs: Double): List<FlashSegment> {
        if (frames.isEmpty()) return emptyList()
        val result = mutableListOf<FlashSegment>()
        var runStart = 0
        var runState = frames[0]

        for (i in 1..frames.size) {
            if (i == frames.size || frames[i] != runState) {
                val startMs = Math.round(runStart * frameDurationMs)
                val endMs = Math.round(i * frameDurationMs)
                val dur = max(1L, endMs - startMs)
                result.add(FlashSegment(on = runState, durationMs = dur))
                if (i < frames.size) {
                    runStart = i
                    runState = frames[i]
                }
            }
        }
        return result
    }

    /**
     * Enforces a strict minimum switch interval (default 45ms) between ON/OFF state transitions
     * while preserving rhythmic accuracy and overall audio timeline alignment.
     */
    fun enforceMinSwitchInterval(
        rawSegments: List<FlashSegment>,
        minIntervalMs: Long = MIN_SWITCH_INTERVAL_MS
    ): List<FlashSegment> {
        if (rawSegments.isEmpty()) return emptyList()

        val list = coalesce(rawSegments).toMutableList()
        if (list.size == 1) {
            val only = list[0]
            return if (only.durationMs < minIntervalMs) {
                listOf(only.copy(durationMs = minIntervalMs))
            } else {
                list
            }
        }

        // Pass 1: Preserve short ON transients by expanding them to minIntervalMs when neighboring OFF
        // has enough slack; otherwise absorb short OFF micro-gaps into ON so rapid double-clicks feel crisp.
        var i = 0
        while (i < list.size) {
            val seg = list[i]
            if (seg.durationMs < minIntervalMs) {
                val deficit = minIntervalMs - seg.durationMs
                if (seg.on) {
                    val next = list.getOrNull(i + 1)
                    val prev = list.getOrNull(i - 1)
                    when {
                        next != null && !next.on && next.durationMs >= minIntervalMs + deficit -> {
                            list[i] = seg.copy(durationMs = minIntervalMs)
                            list[i + 1] = next.copy(durationMs = next.durationMs - deficit)
                        }
                        prev != null && !prev.on && prev.durationMs >= minIntervalMs + deficit -> {
                            list[i - 1] = prev.copy(durationMs = prev.durationMs - deficit)
                            list[i] = seg.copy(durationMs = minIntervalMs)
                        }
                        else -> {
                            // Merge into neighbor to avoid violating hardware switch interval
                            mergeShortSegmentAt(list, i)
                            i = max(0, i - 1)
                            continue
                        }
                    }
                } else {
                    // Short OFF gap (<45ms) between ON pulses: merge into surrounding ON pulse
                    mergeShortSegmentAt(list, i)
                    i = max(0, i - 1)
                    continue
                }
            }
            i++
        }

        // Pass 2: Final strict guarantee that no segment remains below minIntervalMs
        var stabilized = coalesce(list).toMutableList()
        var changed = true
        while (changed && stabilized.size > 1) {
            changed = false
            val badIdx = stabilized.indexOfFirst { it.durationMs < minIntervalMs }
            if (badIdx >= 0) {
                mergeShortSegmentAt(stabilized, badIdx)
                stabilized = coalesce(stabilized).toMutableList()
                changed = true
            }
        }

        if (stabilized.size == 1 && stabilized[0].durationMs < minIntervalMs) {
            stabilized[0] = stabilized[0].copy(durationMs = minIntervalMs)
        }
        return stabilized
    }

    private fun mergeShortSegmentAt(list: MutableList<FlashSegment>, index: Int) {
        if (list.size <= 1) return
        val removed = list.removeAt(index)
        when {
            index > 0 && index < list.size -> {
                // Both neighbors have the opposite state of `removed`, so merge both + removed into one segment
                val left = list[index - 1]
                val right = list.removeAt(index)
                list[index - 1] = left.copy(durationMs = left.durationMs + removed.durationMs + right.durationMs)
            }
            index > 0 -> {
                val left = list[index - 1]
                list[index - 1] = left.copy(durationMs = left.durationMs + removed.durationMs)
            }
            else -> {
                val right = list[0]
                list[0] = right.copy(durationMs = removed.durationMs + right.durationMs)
            }
        }
    }

    private fun coalesce(segments: List<FlashSegment>): List<FlashSegment> {
        val out = mutableListOf<FlashSegment>()
        for (seg in segments) {
            if (seg.durationMs <= 0L) continue
            val last = out.lastOrNull()
            if (last != null && last.on == seg.on) {
                out[out.lastIndex] = last.copy(durationMs = last.durationMs + seg.durationMs)
            } else {
                out.add(seg)
            }
        }
        return out
    }
}
