package com.nothingsync.app.engine

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.SystemClock
import com.nothingsync.app.data.FlashTimeline
import com.nothingsync.app.data.ScreenEffectColor
import com.nothingsync.app.data.ScreenEffectStyle
import com.nothingsync.app.data.ToneItem
import com.nothingsync.app.data.ToneSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Live Sync Preview player for the Ringtones / Apps tabs.
 * Plays the selected audio via MediaPlayer while driving CameraManager.setTorchMode()
 * and/or the minimal ScreenBeatOverlayController in exact drift-corrected real time.
 */
class LiveSyncPlayer(
    private val context: Context,
    private val torchController: TorchController,
    private val screenOverlayController: ScreenBeatOverlayController
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var mediaPlayer: MediaPlayer? = null
    private var activeAfd: AssetFileDescriptor? = null
    private var flashJob: Job? = null

    private val _playingToneId = MutableStateFlow<String?>(null)
    val playingToneId: StateFlow<String?> = _playingToneId.asStateFlow()

    private val _playbackProgress = MutableStateFlow(0f)
    val playbackProgress: StateFlow<Float> = _playbackProgress.asStateFlow()

    fun play(
        tone: ToneItem,
        timeline: FlashTimeline,
        syncOffsetProvider: () -> Int = { 180 },
        useTorch: Boolean = true,
        screenEffect: Pair<ScreenEffectStyle, ScreenEffectColor>? = null,
        onError: (String) -> Unit = {}
    ) {
        // Only send stop/forceOff if a previous preview was actually active,
        // avoiding a back-to-back OFF->ON hardware toggle within 2ms on MediaTek HAL.
        if (mediaPlayer != null || flashJob != null || _playingToneId.value != null) {
            stop()
        }
        _playingToneId.value = tone.id
        _playbackProgress.value = 0f

        val player = MediaPlayer()
        var afd: AssetFileDescriptor? = null
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            when (tone.source) {
                ToneSource.ASSET -> {
                    afd = context.assets.openFd(tone.path)
                    player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                }
                ToneSource.IMPORTED_FILE -> {
                    player.setDataSource(tone.path)
                }
            }
            player.prepare()
            player.setOnCompletionListener {
                stop()
            }
            player.setOnErrorListener { _, _, _ ->
                stop()
                true
            }
            mediaPlayer = player
            activeAfd = afd

            val segments = timeline.segments
            val totalMs = timeline.totalDurationMs.coerceAtLeast(1L)
            val segmentEndMs = LongArray(segments.size)
            var acc = 0L
            for (i in segments.indices) {
                acc += segments[i].durationMs
                segmentEndMs[i] = acc
            }

            var overlayShown = false
            if (screenEffect != null) {
                overlayShown = screenOverlayController.show(screenEffect.first, screenEffect.second)
                if (!overlayShown && !useTorch) {
                    onError("Enable 'Display over other apps' permission to preview screen effects.")
                }
            }

            player.start()

            flashJob = scope.launch(Dispatchers.Default) {
                try {
                    var reportedTorchFailure = false
                    var currentlyOn = false
                    var lastSwitchElapsed = 0L
                    var continuousOnStart = 0L
                    var breatherUntilElapsed = 0L
                    // Anchor clock to MediaPlayer's actual AudioTrack playback head (eliminates MediaTek startup lead!)
                    var anchoredElapsed = -1L
                    var lastMpPos = -1L
                    val startWall = SystemClock.elapsedRealtime()

                    while (isActive) {
                        val now = SystemClock.elapsedRealtime()
                        val mpPos = try {
                            if (player.isPlaying) player.currentPosition.toLong() else -1L
                        } catch (_: Exception) {
                            -1L
                        }

                        val audioPosMs = when {
                            mpPos > 0L -> {
                                // Smoothly re-anchor whenever MediaPlayer advances a hardware audio frame
                                if (anchoredElapsed < 0L || mpPos != lastMpPos) {
                                    lastMpPos = mpPos
                                    anchoredElapsed = now - mpPos
                                }
                                (now - anchoredElapsed).coerceAtLeast(0L)
                            }
                            mpPos == 0L && (now - startWall) < 250L -> {
                                // Hardware AudioTrack is still priming buffer — wait until sound actually starts!
                                0L
                            }
                            else -> {
                                if (anchoredElapsed < 0L) anchoredElapsed = now
                                (now - anchoredElapsed).coerceAtLeast(0L)
                            }
                        }

                        val offsetMs = syncOffsetProvider().toLong()
                        val timelinePosMs = audioPosMs - offsetMs

                        if (timelinePosMs >= totalMs) {
                            break
                        }

                        _playbackProgress.value = (timelinePosMs.toFloat() / totalMs).coerceIn(0f, 1f)

                        var desiredOn = if (timelinePosMs < 0L || segments.isEmpty()) {
                            false
                        } else {
                            lookupStateAt(segments, segmentEndMs, timelinePosMs)
                        }

                        // Duty-cycle thermal breather if continuous ON exceeds 1.2s (torch safety)
                        if (useTorch) {
                            if (now < breatherUntilElapsed) {
                                desiredOn = false
                            } else if (currentlyOn && desiredOn && now - continuousOnStart >= MAX_PREVIEW_CONTINUOUS_ON_MS) {
                                desiredOn = false
                                breatherUntilElapsed = now + 60L
                            }
                        }

                        // Enforce hardware switch floor cleanly
                        if (desiredOn != currentlyOn && (lastSwitchElapsed == 0L || now - lastSwitchElapsed >= TimelineNormalizer.MIN_SWITCH_INTERVAL_MS)) {
                            var transitioned = true
                            if (useTorch) {
                                val ok = torchController.setTorch(desiredOn)
                                if (desiredOn && !ok && !reportedTorchFailure) {
                                    reportedTorchFailure = true
                                    onError("Camera flash busy or unavailable right now.")
                                }
                                transitioned = ok || !desiredOn
                            }
                            if (overlayShown) {
                                screenOverlayController.setBeat(desiredOn)
                            }
                            if (transitioned) {
                                currentlyOn = desiredOn
                                lastSwitchElapsed = SystemClock.elapsedRealtime()
                                if (desiredOn) {
                                    continuousOnStart = lastSwitchElapsed
                                }
                            }
                        }

                        delay(10L)
                    }
                } finally {
                    if (useTorch) {
                        torchController.forceOff()
                    }
                    if (overlayShown) {
                        screenOverlayController.hide()
                    }
                }
            }
        } catch (e: Exception) {
            try { player.release() } catch (_: Exception) {}
            try { afd?.close() } catch (_: Exception) {}
            stop()
            onError(e.message ?: "Unable to play tone")
        }
    }

    private fun lookupStateAt(
        segments: List<com.nothingsync.app.data.FlashSegment>,
        segmentEndMs: LongArray,
        positionMs: Long
    ): Boolean {
        var lo = 0
        var hi = segmentEndMs.lastIndex
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (positionMs < segmentEndMs[mid]) {
                hi = mid
            } else {
                lo = mid + 1
            }
        }
        return segments[lo].on
    }

    fun stop() {
        val hadActiveSession = flashJob != null || mediaPlayer != null || _playingToneId.value != null
        flashJob?.cancel()
        flashJob = null

        try {
            mediaPlayer?.apply {
                if (isPlaying) stop()
                reset()
                release()
            }
        } catch (_: Exception) {
        } finally {
            mediaPlayer = null
        }

        try { activeAfd?.close() } catch (_: Exception) {}
        activeAfd = null

        if (hadActiveSession || torchController.isTorchLit.value) {
            torchController.forceOff()
        }
        if (hadActiveSession || screenOverlayController.isOverlayActive.value) {
            screenOverlayController.hide()
        }
        _playingToneId.value = null
        _playbackProgress.value = 0f
    }

    /**
     * Quick 3-pulse hardware self-test for the Oppo Setup tab.
     */
    fun runQuickHardwarePulseTest() {
        stop()
        flashJob = scope.launch(Dispatchers.Default) {
            try {
                val pattern = listOf(
                    80L to true, 80L to false,
                    80L to true, 80L to false,
                    160L to true, 80L to false
                )
                for ((dur, on) in pattern) {
                    if (!isActive) break
                    torchController.setTorch(on)
                    delay(dur)
                }
            } finally {
                torchController.forceOff()
            }
        }
    }

    companion object {
        private const val MAX_PREVIEW_CONTINUOUS_ON_MS = 1_200L
    }
}
