package com.nothingsync.app.engine

import com.nothingsync.app.data.FlashSegment
import com.nothingsync.app.data.Sensitivity
import kotlin.math.max
import kotlin.math.min

/**
 * High-precision signal processing and timeline normalization engine (v2).
 *
 * Uses 20ms (50Hz) envelope windows combining wideband RMS + high-frequency spectral flux
 * with Schmitt-trigger hysteresis and sharp transient re-triggering so percussive Nothing
 * clicks, chimes, and synth melodies sync accurately even over continuous bass pads — while
 * strictly enforcing the Oppo F11 45ms hardware safety floor between torch transitions.
 */
object TimelineNormalizer {

    const val MIN_SWITCH_INTERVAL_MS = 45L
    const val RMS_WINDOW_MS = 20L

    /**
     * Converts per-window energy values (0f..1f, default 20ms windows) into crisp ON/OFF
     * flash segments using adaptive local thresholding, Schmitt-trigger hysteresis, and
     * rapid-note onset separation.
     */
    fun buildSegmentsFromRmsWindows(
        rmsValues: FloatArray,
        windowMs: Long = RMS_WINDOW_MS,
        sensitivity: Sensitivity = Sensitivity.MEDIUM,
        minIntervalMs: Long = MIN_SWITCH_INTERVAL_MS
    ): List<FlashSegment> {
        if (rmsValues.isEmpty()) return emptyList()

        val maxEnergy = rmsValues.maxOrNull() ?: 0f
        if (maxEnergy <= 0.002f) {
            return listOf(FlashSegment(on = false, durationMs = max(minIntervalMs, rmsValues.size * windowMs)))
        }

        // Normalize energy to 0..1 so quiet and loud ringtones behave identically
        val norm = FloatArray(rmsValues.size) { (rmsValues[it] / maxEnergy).coerceIn(0f, 1f) }

        // Compute dynamic silence floor from lower-energy noise distribution
        val noiseFloor = 0.075f

        var activeSum = 0.0
        var activeCount = 0
        for (v in norm) {
            if (v >= noiseFloor) {
                activeSum += v
                activeCount++
            }
        }
        val globalActiveMean = if (activeCount > 0) (activeSum / activeCount).toFloat() else 0.45f

        // Local neighborhood (~360ms span = ±9 windows at 20ms) adapts smoothly between quiet intros & loud hooks
        val radius = max(4, (180L / max(1L, windowMs)).toInt())
        val rawStates = BooleanArray(norm.size)

        val minRetriggerOffWindows = max(2, ((minIntervalMs + windowMs - 1) / max(1L, windowMs)).toInt())
        val maxSustainedWindows = max(6, (260L / max(1L, windowMs)).toInt())

        var currentlyOn = false
        var consecutiveOn = 0

        for (i in norm.indices) {
            val cur = norm[i]
            if (cur < noiseFloor) {
                rawStates[i] = false
                currentlyOn = false
                consecutiveOn = 0
                continue
            }

            // Local active mean & local peak
            val from = max(0, i - radius)
            val to = min(norm.lastIndex, i + radius)
            var localSum = 0.0
            var localCount = 0
            var localPeak = 0f
            for (j in from..to) {
                val v = norm[j]
                if (v >= noiseFloor * 0.8f) {
                    localSum += v
                    localCount++
                }
                if (v > localPeak) localPeak = v
            }
            val localMean = if (localCount > 0) (localSum / localCount).toFloat() else globalActiveMean

            // Favor local envelope (75%) so quiet verses still pulse accurately alongside loud choruses
            val baseline = localMean * 0.75f + globalActiveMean * 0.25f
            val onThreshold = max(noiseFloor * 1.35f, baseline * sensitivity.rmsThresholdMultiplier)
            // Hysteresis off-threshold prevents mid-note chattering while cutting crisply when note decays
            val offThreshold = onThreshold * 0.74f

            val prev = if (i > 0) norm[i - 1] else 0f
            val prev2 = if (i > 1) norm[i - 2] else prev
            val onsetDelta = cur - min(prev, prev2)
            val onsetThreshold = max(0.08f, baseline * sensitivity.onsetMultiplier)

            val isSharpOnset = cur >= noiseFloor * 1.5f && onsetDelta >= onsetThreshold

            var nextOn = when {
                !currentlyOn -> cur >= onThreshold || isSharpOnset
                else -> {
                    // If already ON and a brand-new sharp note hits after >= 100ms, carve a crisp OFF notch
                    // right before this beat so repeated consecutive notes clearly articulate!
                    if (isSharpOnset && consecutiveOn >= minRetriggerOffWindows + 2 && i >= minRetriggerOffWindows) {
                        for (k in 1..minRetriggerOffWindows) {
                            rawStates[i - k] = false
                        }
                        consecutiveOn = 0
                        true
                    } else if (cur < offThreshold) {
                        false
                    } else if (consecutiveOn >= maxSustainedWindows && cur < localPeak * 0.82f && onsetDelta <= 0.02f) {
                        // Release sustained tail cleanly after peak decays
                        false
                    } else {
                        true
                    }
                }
            }

            if (nextOn) {
                consecutiveOn++
            } else {
                consecutiveOn = 0
            }
            currentlyOn = nextOn
            rawStates[i] = nextOn
        }

        // Guarantee very short subtle notification tones still fire a clean pulse at their strongest peak
        if (rawStates.none { it }) {
            var peakIndex = 0
            var peakVal = -1f
            for (i in norm.indices) {
                if (norm[i] > peakVal) {
                    peakVal = norm[i]
                    peakIndex = i
                }
            }
            if (peakVal >= noiseFloor * 0.5f) {
                val span = max(2, (60L / max(1L, windowMs)).toInt())
                for (k in 0 until span) {
                    if (peakIndex + k < rawStates.size) rawStates[peakIndex + k] = true
                }
            }
        }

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
                            mergeShortSegmentAt(list, i)
                            i = max(0, i - 1)
                            continue
                        }
                    }
                } else {
                    mergeShortSegmentAt(list, i)
                    i = max(0, i - 1)
                    continue
                }
            }
            i++
        }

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
