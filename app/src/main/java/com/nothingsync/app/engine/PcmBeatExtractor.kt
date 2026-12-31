package com.nothingsync.app.engine

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.nothingsync.app.data.FlashSegment
import com.nothingsync.app.data.Sensitivity
import com.nothingsync.app.data.ToneItem
import com.nothingsync.app.data.ToneSource
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Mode B — Universal PCM Beat/Peak Extractor (Zero Microphone Usage).
 *
 * Decodes any .mp3 / .ogg / .wav asset or file once using Android's MediaExtractor + MediaCodec
 * into 16-bit PCM, computes RMS amplitude in streaming 40ms windows (low memory footprint),
 * and produces hardware-safe (>= 45ms switch interval) ON/OFF flash segments.
 */
class PcmBeatExtractor(private val context: Context) {

    fun extractSegments(
        tone: ToneItem,
        sensitivity: Sensitivity
    ): List<FlashSegment> {
        val extractor = MediaExtractor()
        var afd: AssetFileDescriptor? = null
        var codec: MediaCodec? = null

        try {
            when (tone.source) {
                ToneSource.ASSET -> {
                    afd = context.assets.openFd(tone.path)
                    extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                }
                ToneSource.IMPORTED_FILE -> {
                    extractor.setDataSource(tone.path)
                }
            }

            val audioTrackIndex = findAudioTrackIndex(extractor)
            if (audioTrackIndex < 0) return emptyList()

            extractor.selectTrack(audioTrackIndex)
            val inputFormat = extractor.getTrackFormat(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return emptyList()

            var sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                44100
            }
            var channelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                1
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val windowMs = TimelineNormalizer.RMS_WINDOW_MS
            var framesPerWindow = ((sampleRate * windowMs) / 1000L).toInt().coerceAtLeast(1)

            val rmsList = ArrayList<Float>(2048)
            var sumSq = 0.0
            var hfSumSq = 0.0
            var prevMono = 0.0
            var framesInCurrentWindow = 0
            var channelAccum = 0.0
            var channelIdx = 0

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var eosStallCount = 0
            val timeoutUs = 10_000L

            // Hard safety cap: decode at most 180 seconds so huge imported MP3s stay fast and bounded
            val maxWindows = (180_000L / windowMs).toInt()

            while (!outputDone && rmsList.size < maxWindows) {
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(timeoutUs)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                        if (inputBuffer != null) {
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime
                                codec.queueInputBuffer(inputIndex, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
                when {
                    outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputDone) {
                            eosStallCount++
                            if (eosStallCount >= 80) outputDone = true
                        }
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        eosStallCount = 0
                        val outFormat = codec.outputFormat
                        if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            framesPerWindow = ((sampleRate * windowMs) / 1000L).toInt().coerceAtLeast(1)
                        }
                        if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                    }
                    outputIndex >= 0 -> {
                        eosStallCount = 0
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && bufferInfo.size > 0) {
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            val shortBuf = outputBuffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val sampleCount = shortBuf.remaining()
                            for (i in 0 until sampleCount) {
                                val normalized = shortBuf.get().toDouble() / 32768.0
                                channelAccum += normalized
                                channelIdx++
                                if (channelIdx >= channelCount) {
                                    val mono = channelAccum / channelCount
                                    val diff = mono - prevMono
                                    prevMono = mono
                                    sumSq += mono * mono
                                    hfSumSq += diff * diff
                                    framesInCurrentWindow++
                                    channelAccum = 0.0
                                    channelIdx = 0

                                    if (framesInCurrentWindow >= framesPerWindow) {
                                        val rms = sqrt(sumSq / framesInCurrentWindow).toFloat()
                                        val hfRms = sqrt(hfSumSq / framesInCurrentWindow).toFloat()
                                        // Blend wideband RMS (58%) with high-frequency transient energy (42%)
                                        // so crisp Nothing electronic clicks & synth plucks stand out cleanly over bass pads
                                        rmsList.add(rms * 0.58f + hfRms * 0.42f)
                                        sumSq = 0.0
                                        hfSumSq = 0.0
                                        framesInCurrentWindow = 0
                                        if (rmsList.size >= maxWindows) break
                                    }
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            // Flush partial trailing window if significant
            if (framesInCurrentWindow > framesPerWindow / 4 && rmsList.size < maxWindows) {
                val rms = sqrt(sumSq / framesInCurrentWindow).toFloat()
                val hfRms = sqrt(hfSumSq / framesInCurrentWindow).toFloat()
                rmsList.add(rms * 0.58f + hfRms * 0.42f)
            }

            if (rmsList.isEmpty()) return emptyList()

            val rmsArray = FloatArray(rmsList.size) { rmsList[it] }
            return TimelineNormalizer.buildSegmentsFromRmsWindows(
                rmsValues = rmsArray,
                windowMs = windowMs,
                sensitivity = sensitivity,
                minIntervalMs = TimelineNormalizer.MIN_SWITCH_INTERVAL_MS
            )
        } catch (_: Exception) {
            return emptyList()
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
            try { afd?.close() } catch (_: Exception) {}
        }
    }

    private fun findAudioTrackIndex(extractor: MediaExtractor): Int {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return -1
    }
}
