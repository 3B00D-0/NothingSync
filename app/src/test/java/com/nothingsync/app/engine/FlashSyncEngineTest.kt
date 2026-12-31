package com.nothingsync.app.engine

import com.nothingsync.app.data.FlashSegment
import com.nothingsync.app.data.Sensitivity
import com.nothingsync.app.data.SmartGuardsConfig
import com.nothingsync.app.util.SmartGuardChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.Deflater

class FlashSyncEngineTest {

    @Test
    fun oggGlyphParser_decodesMultiPageOpusAuthorPayloadAndEnforces45msFloor() {
        // Build 90 frames (1.5 seconds at 60Hz):
        // frames 0..17 (~300ms): bright zone 2 (3000) -> ON
        // frames 18..29 (~200ms): dark -> OFF
        // frames 30..30 (16.7ms blip): bright (4095) -> expanded/safe >= 45ms
        // frames 31..59 (~483ms): dark -> OFF
        // frames 60..89 (~500ms): medium zone 0 (800) -> ON for MEDIUM/HIGH, OFF for LOW
        val csv = buildString {
            for (f in 0 until 90) {
                when (f) {
                    in 0..17 -> append("0,0,3000,0,0,\r\n")
                    30 -> append("0,4095,0,0,0,\r\n")
                    in 60..89 -> append("800,0,0,0,0,\r\n")
                    else -> append("0,0,0,0,0,\r\n")
                }
            }
        }
        val authorBase64 = compressToNothingAuthorTag(csv)
        val oggBytes = buildSyntheticOggStream(isOpus = true, authorTag = authorBase64)

        val medSegments = OggGlyphParser.parseGlyphTimeline(oggBytes, Sensitivity.MEDIUM)
        assertNotNull("Expected Mode A Glyph timeline from Opus AUTHOR tag", medSegments)
        assertTrue("Expected at least 3 segments", medSegments!!.size >= 3)
        assertTrue("Expected active ON pulses", medSegments.any { it.on })
        medSegments.forEach { seg ->
            assertTrue(
                "Segment violated 45ms Oppo hardware floor: $seg",
                seg.durationMs >= TimelineNormalizer.MIN_SWITCH_INTERVAL_MS
            )
        }

        // LOW sensitivity cutoff (1600) should exclude the 800-brightness tail
        val lowSegments = OggGlyphParser.parseGlyphTimeline(oggBytes, Sensitivity.LOW)!!
        val medOnMs = medSegments.filter { it.on }.sumOf { it.durationMs }
        val lowOnMs = lowSegments.filter { it.on }.sumOf { it.durationMs }
        assertTrue("Expected MEDIUM on-time ($medOnMs) > LOW on-time ($lowOnMs)", medOnMs > lowOnMs)
    }

    @Test
    fun oggGlyphParser_decodesVorbisHeaderAndReturnsNullWhenNoAuthorTag() {
        val csv = (0 until 60).joinToString("\n") { i ->
            if (i in 10..25) "4095,0,0,0,0," else "0,0,0,0,0,"
        }
        val withAuthor = buildSyntheticOggStream(
            isOpus = false,
            authorTag = compressToNothingAuthorTag(csv)
        )
        val parsed = OggGlyphParser.parseGlyphTimeline(withAuthor, Sensitivity.MEDIUM)
        assertNotNull(parsed)
        assertTrue(parsed!!.any { it.on })

        val withoutAuthor = buildSyntheticOggStream(isOpus = false, authorTag = null)
        assertNull(OggGlyphParser.parseGlyphTimeline(withoutAuthor, Sensitivity.MEDIUM))
    }

    @Test
    fun pcmBeatExtractorNormalizer_detectsRhythmicPeaksAndEnforces45msInterval() {
        // 50 windows of 40ms (2.0 seconds total) with 3 distinct percussive beats
        val rms = FloatArray(50) { i ->
            when (i) {
                4, 5 -> 0.85f
                15 -> 0.72f       // Single 40ms transient (< 45ms!) must be expanded safely
                28, 29, 30 -> 0.90f
                else -> 0.01f     // Noise floor silence
            }
        }

        val segments = TimelineNormalizer.buildSegmentsFromRmsWindows(
            rmsValues = rms,
            windowMs = 40L,
            sensitivity = Sensitivity.MEDIUM,
            minIntervalMs = 45L
        )

        assertTrue("Expected multiple rhythmic segments", segments.size >= 5)
        assertEquals("Expected 3 distinct ON pulses", 3, segments.count { it.on })
        segments.forEach { seg ->
            assertTrue(
                "All segments must respect 45ms floor, got $seg",
                seg.durationMs >= 45L
            )
        }
        // Adjacent segments must strictly alternate ON / OFF
        for (i in 1 until segments.size) {
            assertTrue(segments[i].on != segments[i - 1].on)
        }
    }

    @Test
    fun timelineNormalizerV2_separatesConsecutiveBeatsAt20msWhileRespecting45msFloor() {
        // 80 windows of 20ms (1.6 seconds) with a continuous 0.35 synth bed and 3 sharp percussive hits
        val energy = FloatArray(80) { i ->
            when (i) {
                in 5..8 -> 0.92f
                in 24..27 -> 0.95f
                in 46..49 -> 0.96f
                in 3..65 -> 0.32f
                else -> 0.02f
            }
        }

        val segments = TimelineNormalizer.buildSegmentsFromRmsWindows(
            rmsValues = energy,
            windowMs = TimelineNormalizer.RMS_WINDOW_MS,
            sensitivity = Sensitivity.MEDIUM,
            minIntervalMs = TimelineNormalizer.MIN_SWITCH_INTERVAL_MS
        )

        val onCount = segments.count { it.on }
        assertTrue("Expected at least 3 articulated ON pulses over continuous pad, got $onCount ($segments)", onCount >= 3)
        segments.forEach { seg ->
            assertTrue("Expected >= 45ms hardware floor, got $seg", seg.durationMs >= 45L)
        }
    }

    @Test
    fun timelineNormalizerV4_radiateRapidStaccatoPulsesInsteadOfContinuousBeam() {
        // Simulate Nothing "Radiate" rapid staccato burst: 10 beats of 40ms separated by 20ms dips
        val energy = FloatArray(70) { 0.01f }
        for (beat in 0 until 10) {
            val base = 2 + beat * 3 // 60ms period (40ms beat + 20ms dip)
            energy[base] = 0.85f
            energy[base + 1] = 0.90f
            energy[base + 2] = 0.08f
        }
        val segments = TimelineNormalizer.buildSegmentsFromRmsWindows(
            rmsValues = energy,
            windowMs = TimelineNormalizer.RMS_WINDOW_MS,
            sensitivity = Sensitivity.MEDIUM,
            minIntervalMs = TimelineNormalizer.MIN_SWITCH_INTERVAL_MS
        )
        val onCount = segments.count { it.on }
        assertTrue("Expected rapid Radiate burst to blink multiple times instead of staying solid ON, got $onCount ($segments)", onCount >= 4)
        segments.forEach { seg ->
            assertTrue("All segments must obey >= 45ms floor, got $seg", seg.durationMs >= 45L)
        }
    }

    @Test
    fun oggGlyphParser_decodesBundledStudioToneModeAMetadata() {
        val studioFile = java.io.File("src/main/assets/ringtones/studio_calls/01_nothing_pulse.ogg")
        if (studioFile.exists()) {
            val parsed = OggGlyphParser.parseGlyphTimeline(studioFile.readBytes(), Sensitivity.MEDIUM)
            assertNotNull("Bundled Studio tone must contain valid Mode A AUTHOR Glyph metadata", parsed)
            assertTrue("Expected >= 15 exact Mode A Glyph pulses, got ${parsed!!.count { it.on }}", parsed.count { it.on } >= 15)
        }
    }

    @Test
    fun enforceMinSwitchInterval_eliminatesSub45msGlitches() {
        val glitchy = listOf(
            FlashSegment(true, 15L),
            FlashSegment(false, 20L),
            FlashSegment(true, 120L),
            FlashSegment(false, 18L),
            FlashSegment(true, 100L),
            FlashSegment(false, 200L)
        )
        val safe = TimelineNormalizer.enforceMinSwitchInterval(glitchy, minIntervalMs = 45L)
        assertTrue(safe.isNotEmpty())
        safe.forEach { assertTrue("Expected >= 45ms, got $it", it.durationMs >= 45L) }
    }

    @Test
    fun smartGuardChecker_handlesOvernightAndDaytimeQuietHours() {
        val overnight = SmartGuardsConfig(
            quietHoursEnabled = true,
            quietStartMinutes = 23 * 60, // 23:00
            quietEndMinutes = 7 * 60     // 07:00
        )
        assertTrue(SmartGuardChecker.isInQuietHours(overnight, 23 * 60 + 30))
        assertTrue(SmartGuardChecker.isInQuietHours(overnight, 2 * 60))
        assertFalse(SmartGuardChecker.isInQuietHours(overnight, 7 * 60))
        assertFalse(SmartGuardChecker.isInQuietHours(overnight, 14 * 60))

        val daytime = SmartGuardsConfig(
            quietHoursEnabled = true,
            quietStartMinutes = 13 * 60,
            quietEndMinutes = 15 * 60
        )
        assertTrue(SmartGuardChecker.isInQuietHours(daytime, 14 * 60))
        assertFalse(SmartGuardChecker.isInQuietHours(daytime, 16 * 60))
    }

    @Test
    fun updateManager_comparesSemanticVersionsAccurately() {
        assertTrue(com.nothingsync.app.util.UpdateManager.compareSemVer("v1.2.0", "1.1.0") > 0)
        assertTrue(com.nothingsync.app.util.UpdateManager.compareSemVer("1.10.0", "1.2.0") > 0)
        assertEquals(0, com.nothingsync.app.util.UpdateManager.compareSemVer("v1.1.0", "1.1.0"))
        assertTrue(com.nothingsync.app.util.UpdateManager.compareSemVer("1.0.9", "1.1.0") < 0)

        val multiReleaseBody = """
            - [Universal](https://raw.githubusercontent.com/3B00D-0/NothingSync/releases/NothingSync-v1.2.0-Universal.apk)
            - [Oppo F11](https://raw.githubusercontent.com/3B00D-0/NothingSync/releases/NothingSync-v1.2.0-OppoF11.apk)
        """.trimIndent()
        assertEquals(
            "https://raw.githubusercontent.com/3B00D-0/NothingSync/releases/NothingSync-v1.2.0-Universal.apk",
            com.nothingsync.app.util.UpdateManager.extractApkUrlFromBody(
                multiReleaseBody,
                expectedRepoSlug = "3B00D-0/NothingSync",
                preferUniversal = true
            )
        )
        assertEquals(
            "https://raw.githubusercontent.com/3B00D-0/NothingSync/releases/NothingSync-v1.2.0-OppoF11.apk",
            com.nothingsync.app.util.UpdateManager.extractApkUrlFromBody(
                multiReleaseBody,
                expectedRepoSlug = "3B00D-0/NothingSync",
                preferUniversal = false
            )
        )
        val untrusted = com.nothingsync.app.util.UpdateManager.extractApkUrlFromBody(
            "Download: https://evil.example.com/NothingSync-v1.2.0-Universal.apk",
            expectedRepoSlug = "3B00D-0/NothingSync",
            preferUniversal = true
        )
        assertNull(untrusted)
    }

    @Test
    fun deviceOemDetector_profilesMajorAndroidBrandsAccurately() {
        val oppo = com.nothingsync.app.util.OppoSetupHelper.detectDeviceProfile("OPPO", "OPPO", "CPH1911", "11", 30)
        assertEquals(com.nothingsync.app.util.OemFamily.OPPO_REALME, oppo.family)
        assertTrue(oppo.requiresOemAutoLaunch)
        assertEquals(300, oppo.recommendedCallDelayMs)

        val samsung = com.nothingsync.app.util.OppoSetupHelper.detectDeviceProfile("samsung", "samsung", "SM-S928B", "14", 34)
        assertEquals(com.nothingsync.app.util.OemFamily.SAMSUNG, samsung.family)
        assertEquals("SAMSUNG", samsung.badgeShort)

        val xiaomi = com.nothingsync.app.util.OppoSetupHelper.detectDeviceProfile("Xiaomi", "Redmi", "Redmi Note 13", "14", 34)
        assertEquals(com.nothingsync.app.util.OemFamily.XIAOMI, xiaomi.family)

        val pixel = com.nothingsync.app.util.OppoSetupHelper.detectDeviceProfile("Google", "google", "Pixel 8", "15", 35)
        assertEquals(com.nothingsync.app.util.OemFamily.STOCK_GENERIC, pixel.family)
        assertEquals("PIXEL", pixel.badgeShort)
        assertFalse(pixel.requiresOemAutoLaunch)
    }

    @Test
    fun torchSyncPhaseClock_compensatesStartupLatencyAndNegativeSkipAhead() {
        val ringAt = 10_000L
        val dur = 5_000L

        // Case 1: 0ms offset, service woke 420ms late -> immediately seeks to 420ms (no lag!)
        assertEquals(
            420L,
            com.nothingsync.app.service.TorchSyncService.computePhasePositionMs(
                nowElapsed = ringAt + 420L,
                cycleAnchorElapsed = ringAt + 0L,
                totalDurationMs = dur
            )
        )

        // Case 2: Negative -500ms offset (pull earlier), service woke 200ms after ring -> jumps to 700ms!
        assertEquals(
            700L,
            com.nothingsync.app.service.TorchSyncService.computePhasePositionMs(
                nowElapsed = ringAt + 200L,
                cycleAnchorElapsed = ringAt - 500L,
                totalDurationMs = dur
            )
        )

        // Case 3: Positive +300ms offset, service woke at +100ms -> returns -200ms (waits 200ms)
        assertEquals(
            -200L,
            com.nothingsync.app.service.TorchSyncService.computePhasePositionMs(
                nowElapsed = ringAt + 100L,
                cycleAnchorElapsed = ringAt + 300L,
                totalDurationMs = dur
            )
        )

        // Case 4: Exact zero-drift wrap on Loop #3 (t = 10_250ms into 5_000ms track -> 250ms)
        assertEquals(
            250L,
            com.nothingsync.app.service.TorchSyncService.computePhasePositionMs(
                nowElapsed = ringAt + 10_250L,
                cycleAnchorElapsed = ringAt,
                totalDurationMs = dur
            )
        )
    }

    @Test
    fun updateManager_cleansInstalledAndPartialApksWhileKeepingFreshPendingUpgrade() {
        val now = 1_700_000_000_000L
        // Already installed version -> MUST delete immediately
        assertTrue(
            com.nothingsync.app.util.UpdateManager.shouldDeleteCachedUpdateFile(
                fileName = "NothingSync-v1.2.1-OppoF11.apk",
                lastModifiedMs = now - 60_000L,
                nowMs = now,
                currentVersionName = "1.2.1"
            )
        )
        // Older version -> MUST delete immediately
        assertTrue(
            com.nothingsync.app.util.UpdateManager.shouldDeleteCachedUpdateFile(
                fileName = "NothingSync-v1.2.0-Universal.apk",
                lastModifiedMs = now - 60_000L,
                nowMs = now,
                currentVersionName = "1.2.1"
            )
        )
        // Interrupted .part download -> MUST delete immediately
        assertTrue(
            com.nothingsync.app.util.UpdateManager.shouldDeleteCachedUpdateFile(
                fileName = "NothingSync-v1.3.0-Universal.apk.part",
                lastModifiedMs = now - 60_000L,
                nowMs = now,
                currentVersionName = "1.2.1"
            )
        )
        // Freshly downloaded newer pending upgrade (< 24h) -> keep until user finishes installing
        assertFalse(
            com.nothingsync.app.util.UpdateManager.shouldDeleteCachedUpdateFile(
                fileName = "NothingSync-v1.3.0-OppoF11.apk",
                lastModifiedMs = now - 60_000L,
                nowMs = now,
                currentVersionName = "1.2.1"
            )
        )
        // Pending upgrade abandoned > 24h -> reclaim disk space
        assertTrue(
            com.nothingsync.app.util.UpdateManager.shouldDeleteCachedUpdateFile(
                fileName = "NothingSync-v1.3.0-OppoF11.apk",
                lastModifiedMs = now - 25L * 60L * 60L * 1000L,
                nowMs = now,
                currentVersionName = "1.2.1"
            )
        )
    }

    private fun compressToNothingAuthorTag(csv: String): String {
        val input = csv.toByteArray(Charsets.UTF_8)
        val deflater = Deflater()
        deflater.setInput(input)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            out.write(buf, 0, n)
        }
        deflater.end()
        return Base64.getEncoder().encodeToString(out.toByteArray())
    }

    private fun buildSyntheticOggStream(isOpus: Boolean, authorTag: String?): ByteArray {
        val out = ByteArrayOutputStream()

        // Packet 0: Identification header
        val idPacket = if (isOpus) {
            "OpusHead\u0001\u0002\u0000\u0000\u0080\u00bb\u0000\u0000\u0000\u0000\u0000".toByteArray(Charsets.ISO_8859_1)
        } else {
            byteArrayOf(0x01) + "vorbis".toByteArray(Charsets.US_ASCII) + ByteArray(23)
        }
        writeOggPagesForPacket(out, idPacket)

        // Packet 1: Vorbis/Opus comment block
        val commentBuf = ByteArrayOutputStream()
        if (isOpus) {
            commentBuf.write("OpusTags".toByteArray(Charsets.US_ASCII))
        } else {
            commentBuf.write(0x03)
            commentBuf.write("vorbis".toByteArray(Charsets.US_ASCII))
        }
        val vendor = "NothingSyncTest".toByteArray(Charsets.UTF_8)
        commentBuf.write(leInt(vendor.size))
        commentBuf.write(vendor)

        val entries = mutableListOf("TITLE=Synthetic Glyph")
        if (authorTag != null) entries.add("AUTHOR=$authorTag")

        commentBuf.write(leInt(entries.size))
        for (entry in entries) {
            val bytes = entry.toByteArray(Charsets.UTF_8)
            commentBuf.write(leInt(bytes.size))
            commentBuf.write(bytes)
        }
        writeOggPagesForPacket(out, commentBuf.toByteArray())
        return out.toByteArray()
    }

    private fun writeOggPagesForPacket(out: ByteArrayOutputStream, packet: ByteArray) {
        // Split across multiple Ogg pages if > 255 bytes to verify multi-page reassembly
        val maxPageBody = 255
        var offset = 0
        while (offset < packet.size || offset == 0) {
            val remaining = packet.size - offset
            val chunkLen = minOf(remaining, maxPageBody)
            val isLastChunk = offset + chunkLen >= packet.size
            val lacing = if (chunkLen == 255 && isLastChunk) {
                byteArrayOf(255.toByte(), 0.toByte())
            } else {
                byteArrayOf(chunkLen.toByte())
            }
            out.write("OggS".toByteArray(Charsets.US_ASCII))
            out.write(ByteArray(22)) // header fields (version, flags, granule, serial, seq, crc)
            out.write(lacing.size)
            out.write(lacing)
            out.write(packet, offset, chunkLen)
            offset += chunkLen
            if (isLastChunk) break
        }
    }

    private fun leInt(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()
}
