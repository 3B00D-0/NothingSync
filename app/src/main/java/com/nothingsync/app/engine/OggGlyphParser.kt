package com.nothingsync.app.engine

import com.nothingsync.app.data.FlashSegment
import com.nothingsync.app.data.Sensitivity
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.Inflater

/**
 * Mode A — Native Nothing .ogg Glyph Metadata Parser.
 *
 * Inspects Ogg Vorbis ("\x03vorbis") and Ogg Opus ("OpusTags") comment headers for the
 * Nothing OS `AUTHOR` tag, which stores a Base64 + zlib-compressed CSV of 60Hz LED zone
 * brightness frames (0..4095 per zone). Collapses all active zones into a single rear-LED
 * channel and enforces the 45ms hardware torch switch floor.
 */
object OggGlyphParser {

    private const val GLYPH_FRAME_RATE_HZ = 60.0
    private const val GLYPH_FRAME_MS = 1000.0 / GLYPH_FRAME_RATE_HZ
    private const val MAX_HEADER_BYTES = 1024 * 1024 // 1 MB cap for multi-page comment headers

    /**
     * Parses Glyph metadata from an OGG stream if present.
     * Returns null when the file is not OGG or has no valid Nothing `AUTHOR` Glyph payload.
     */
    fun parseGlyphTimeline(
        inputStream: InputStream,
        sensitivity: Sensitivity = Sensitivity.MEDIUM
    ): List<FlashSegment>? {
        val headerBytes = readUpTo(inputStream, MAX_HEADER_BYTES)
        return parseGlyphTimeline(headerBytes, sensitivity)
    }

    fun parseGlyphTimeline(
        oggBytes: ByteArray,
        sensitivity: Sensitivity = Sensitivity.MEDIUM
    ): List<FlashSegment>? {
        if (oggBytes.size < 32 || !hasOggMagic(oggBytes, 0)) return null

        val comments = extractVorbisComments(oggBytes)
        val authorTag = comments["AUTHOR"]?.trim().orEmpty()
        if (authorTag.isBlank()) return null

        val csv = decodeNothingAuthorPayload(authorTag) ?: return null
        val frameStates = parseGlyphCsvToFrames(csv, sensitivity.glyphBrightnessCutoff)
        if (frameStates.isEmpty()) return null

        val rawSegments = TimelineNormalizer.booleanFramesToSegments(frameStates, GLYPH_FRAME_MS)
        return TimelineNormalizer.enforceMinSwitchInterval(
            rawSegments = rawSegments,
            minIntervalMs = TimelineNormalizer.MIN_SWITCH_INTERVAL_MS
        )
    }

    /**
     * Extracts key-value Vorbis/Opus comments by reassembling Ogg packets across pages.
     * Multi-page reassembly is essential because Nothing's AUTHOR payload often spans 2-15 Ogg pages.
     */
    internal fun extractVorbisComments(data: ByteArray): Map<String, String> {
        val packets = reassembleInitialOggPackets(data, maxPackets = 3)
        for (packet in packets) {
            val headerOffset = when {
                startsWithAscii(packet, "OpusTags") -> 8
                packet.size >= 7 && packet[0] == 0x03.toByte() &&
                    startsWithAscii(packet, "vorbis", offset = 1) -> 7
                else -> -1
            }
            if (headerOffset >= 0) {
                return parseVorbisCommentBlock(packet, headerOffset)
            }
        }
        return emptyMap()
    }

    private fun reassembleInitialOggPackets(data: ByteArray, maxPackets: Int): List<ByteArray> {
        val packets = mutableListOf<ByteArray>()
        val currentPacket = ByteArrayOutputStream()
        var pos = 0

        while (pos + 27 <= data.size && packets.size < maxPackets) {
            if (!hasOggMagic(data, pos)) break

            val pageSegments = data[pos + 26].toInt() and 0xFF
            val segmentTableStart = pos + 27
            val bodyStart = segmentTableStart + pageSegments
            if (bodyStart > data.size) break

            var bodyCursor = bodyStart
            for (segIdx in 0 until pageSegments) {
                val segLen = data[segmentTableStart + segIdx].toInt() and 0xFF
                if (bodyCursor + segLen > data.size) {
                    return packets
                }
                if (segLen > 0) {
                    currentPacket.write(data, bodyCursor, segLen)
                    bodyCursor += segLen
                }
                // A segment length < 255 terminates the current Ogg packet
                if (segLen < 255) {
                    packets.add(currentPacket.toByteArray())
                    currentPacket.reset()
                    if (packets.size >= maxPackets) break
                }
            }
            pos = bodyCursor
        }
        return packets
    }

    private fun parseVorbisCommentBlock(packet: ByteArray, startOffset: Int): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        if (startOffset + 8 > packet.size) return result

        val buf = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(startOffset)

        val vendorLength = buf.int
        if (vendorLength < 0 || buf.position() + vendorLength + 4 > packet.size) return result
        buf.position(buf.position() + vendorLength)

        val userCommentCount = buf.int
        if (userCommentCount < 0 || userCommentCount > 10_000) return result

        for (i in 0 until userCommentCount) {
            if (buf.remaining() < 4) break
            val commentLen = buf.int
            if (commentLen < 0 || commentLen > buf.remaining()) break
            val entryBytes = ByteArray(commentLen)
            buf.get(entryBytes)
            val entry = String(entryBytes, Charsets.UTF_8)
            val eqIdx = entry.indexOf('=')
            if (eqIdx > 0) {
                val key = entry.substring(0, eqIdx).uppercase()
                val value = entry.substring(eqIdx + 1)
                result[key] = value
            }
        }
        return result
    }

    internal fun decodeNothingAuthorPayload(rawBase64: String): String? {
        val cleaned = rawBase64
            .replace("\r", "")
            .replace("\n", "")
            .replace(" ", "")
            .replace('-', '+')
            .replace('_', '/')
            .trim()
        if (cleaned.length < 8) return null

        val padRemainder = cleaned.length % 4
        val padded = if (padRemainder == 0) cleaned else cleaned + "=".repeat(4 - padRemainder)

        val compressed = try {
            Base64.getDecoder().decode(padded)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (compressed.isEmpty()) return null

        // Try standard zlib wrapper first, then raw deflate fallback
        val text = inflateBytes(compressed, nowrap = false)
            ?: inflateBytes(compressed, nowrap = true)
            ?: return null

        // Quick sanity check that decompressed content resembles numeric CSV rows
        return if (text.any { it.isDigit() } && (text.contains(',') || text.contains('\n'))) {
            text
        } else {
            null
        }
    }

    private fun inflateBytes(input: ByteArray, nowrap: Boolean): String? {
        val inflater = Inflater(nowrap)
        return try {
            inflater.setInput(input)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var totalWritten = 0
            val maxUncompressed = 8 * 1024 * 1024 // 8 MB safety cap
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    totalWritten += count
                    if (totalWritten > maxUncompressed) return null
                    out.write(buffer, 0, count)
                }
            }
            if (totalWritten == 0) null else out.toString(Charsets.UTF_8.name())
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    internal fun parseGlyphCsvToFrames(csv: String, brightnessCutoff: Int): BooleanArray {
        val lines = csv.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (lines.isEmpty()) return BooleanArray(0)

        val states = BooleanArray(lines.size)
        var parsedAnyNumber = false

        for (idx in lines.indices) {
            val line = lines[idx]
            var maxBrightness = 0
            var cursor = 0
            val len = line.length
            while (cursor < len) {
                var comma = line.indexOf(',', cursor)
                if (comma < 0) comma = len
                val token = line.substring(cursor, comma).trim()
                if (token.isNotEmpty()) {
                    val value = token.toIntOrNull()
                    if (value != null) {
                        parsedAnyNumber = true
                        if (value > maxBrightness) maxBrightness = value
                    }
                }
                cursor = comma + 1
            }
            states[idx] = maxBrightness >= brightnessCutoff
        }

        return if (parsedAnyNumber) states else BooleanArray(0)
    }

    private fun hasOggMagic(data: ByteArray, offset: Int): Boolean =
        offset + 4 <= data.size &&
            data[offset] == 'O'.code.toByte() &&
            data[offset + 1] == 'g'.code.toByte() &&
            data[offset + 2] == 'g'.code.toByte() &&
            data[offset + 3] == 'S'.code.toByte()

    private fun startsWithAscii(bytes: ByteArray, ascii: String, offset: Int = 0): Boolean {
        if (offset + ascii.length > bytes.size) return false
        for (i in ascii.indices) {
            if (bytes[offset + i] != ascii[i].code.toByte()) return false
        }
        return true
    }

    private fun readUpTo(stream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val n = stream.read(buf, 0, toRead)
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }
}
