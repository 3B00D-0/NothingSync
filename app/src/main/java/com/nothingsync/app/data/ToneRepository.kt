package com.nothingsync.app.data

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Discovers bundled Nothing OS audio assets from assets/ringtones/
 * and manages user-imported .mp3 / .ogg files stored in internal filesDir/imported_tones/.
 */
class ToneRepository(private val context: Context) {

    private val importedDir: File
        get() = File(context.filesDir, IMPORTED_DIR_NAME).apply { mkdirs() }

    private val durationCache = ConcurrentHashMap<String, Long>()

    suspend fun loadAllTones(): List<ToneItem> = withContext(Dispatchers.IO) {
        val result = mutableListOf<ToneItem>()

        // 1. Discover bundled assets under assets/ringtones/
        scanAssetFolder(ASSET_ROOT, result)

        // 2. Discover imported tones in filesDir/imported_tones/
        importedDir.listFiles()
            ?.filter { it.isFile && isSupportedAudioFile(it.name) }
            ?.sortedBy { it.name.lowercase(Locale.ROOT) }
            ?.forEach { file ->
                val ext = file.extension.lowercase(Locale.ROOT)
                val id = "file:${file.name}"
                result.add(
                    ToneItem(
                        id = id,
                        displayName = formatDisplayName(file.name),
                        fileName = file.name,
                        extension = ext,
                        category = ToneCategory.IMPORTED,
                        source = ToneSource.IMPORTED_FILE,
                        path = file.absolutePath,
                        durationMs = durationCache[id] ?: 0L
                    )
                )
            }

        result.sortedWith(
            compareBy<ToneItem> { it.category.ordinal }
                .thenBy { if (it.path.contains("/studio_")) 0 else 1 }
                .thenBy { it.fileName.lowercase(Locale.ROOT) }
        )
    }

    private fun scanAssetFolder(assetPath: String, out: MutableList<ToneItem>) {
        val entries = try {
            context.assets.list(assetPath) ?: emptyArray()
        } catch (_: Exception) {
            emptyArray()
        }

        for (entry in entries) {
            val childPath = "$assetPath/$entry"
            if (isSupportedAudioFile(entry)) {
                val category = inferCategoryFromAssetPath(assetPath)
                val ext = entry.substringAfterLast('.', "").lowercase(Locale.ROOT)
                val id = "asset:$childPath"
                val baseName = formatDisplayName(entry)
                val displayName = if (assetPath.lowercase(Locale.ROOT).contains("/studio_")) {
                    "Studio • $baseName"
                } else {
                    baseName
                }
                out.add(
                    ToneItem(
                        id = id,
                        displayName = displayName,
                        fileName = entry,
                        extension = ext,
                        category = category,
                        source = ToneSource.ASSET,
                        path = childPath,
                        durationMs = durationCache[id] ?: 0L
                    )
                )
            } else {
                // Recurse into subfolders (studio_calls, studio_notifications, calls, notifications, alarms, ui)
                val subEntries = try {
                    context.assets.list(childPath)
                } catch (_: Exception) {
                    null
                }
                if (!subEntries.isNullOrEmpty()) {
                    scanAssetFolder(childPath, out)
                }
            }
        }
    }

    suspend fun findToneById(toneId: String): ToneItem? {
        val all = loadAllTones()
        return all.firstOrNull { it.id == toneId }
            ?: all.firstOrNull { it.category == ToneCategory.CALLS }
            ?: all.firstOrNull()
    }

    suspend fun resolveDurationMs(tone: ToneItem): Long = withContext(Dispatchers.IO) {
        durationCache[tone.id]?.let { return@withContext it }
        val retriever = MediaMetadataRetriever()
        var afd: AssetFileDescriptor? = null
        try {
            when (tone.source) {
                ToneSource.ASSET -> {
                    afd = context.assets.openFd(tone.path)
                    retriever.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                }
                ToneSource.IMPORTED_FILE -> {
                    retriever.setDataSource(tone.path)
                }
            }
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            if (ms > 0L) {
                durationCache[tone.id] = ms
            }
            ms
        } catch (_: Exception) {
            0L
        } finally {
            try { retriever.release() } catch (_: Exception) {}
            try { afd?.close() } catch (_: Exception) {}
        }
    }

    /**
     * Imports a user-selected audio file from Android SAF (ACTION_OPEN_DOCUMENT)
     * into app-private internal storage so background services can always access it.
     */
    suspend fun importFromUri(uri: Uri): Result<ToneItem> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val originalName = queryDisplayName(uri) ?: "imported_${System.currentTimeMillis()}.ogg"
            val mimeType = resolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
            val ext = resolveAudioExtension(originalName, mimeType)
                ?: throw IllegalArgumentException("Unsupported audio format. Please select an .mp3 or .ogg file.")

            val baseName = originalName
                .substringBeforeLast('.')
                .replace(Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF ]"), "_")
                .trim()
                .ifBlank { "custom_tone" }

            var targetFile = File(importedDir, "$baseName.$ext")
            var suffix = 1
            while (targetFile.exists()) {
                targetFile = File(importedDir, "${baseName}_$suffix.$ext")
                suffix++
            }

            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output, bufferSize = 16 * 1024)
                }
            } ?: throw IllegalStateException("Unable to read selected file.")

            if (targetFile.length() == 0L) {
                targetFile.delete()
                throw IllegalStateException("Imported file is empty.")
            }

            val id = "file:${targetFile.name}"
            val item = ToneItem(
                id = id,
                displayName = formatDisplayName(targetFile.name),
                fileName = targetFile.name,
                extension = ext,
                category = ToneCategory.IMPORTED,
                source = ToneSource.IMPORTED_FILE,
                path = targetFile.absolutePath
            )
            val duration = resolveDurationMs(item)
            item.copy(durationMs = duration)
        }
    }

    suspend fun deleteImportedTone(tone: ToneItem): Boolean = withContext(Dispatchers.IO) {
        if (tone.source != ToneSource.IMPORTED_FILE) return@withContext false
        durationCache.remove(tone.id)
        File(tone.path).delete()
    }

    fun openInputStream(tone: ToneItem): InputStream = when (tone.source) {
        ToneSource.ASSET -> context.assets.open(tone.path)
        ToneSource.IMPORTED_FILE -> File(tone.path).inputStream()
    }

    fun openAssetFdOrNull(tone: ToneItem): AssetFileDescriptor? = when (tone.source) {
        ToneSource.ASSET -> context.assets.openFd(tone.path)
        ToneSource.IMPORTED_FILE -> null
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveAudioExtension(fileName: String, mimeType: String): String? {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext in SUPPORTED_EXTENSIONS) return ext
        return when {
            mimeType.contains("ogg") || mimeType.contains("opus") -> "ogg"
            mimeType.contains("mpeg") || mimeType.contains("mp3") -> "mp3"
            mimeType.contains("wav") -> "wav"
            else -> null
        }
    }

    private fun inferCategoryFromAssetPath(assetFolder: String): ToneCategory {
        val lower = assetFolder.lowercase(Locale.ROOT)
        return when {
            lower.endsWith("/notifications") || lower.endsWith("/studio_notifications") -> ToneCategory.NOTIFICATIONS
            lower.endsWith("/alarms") -> ToneCategory.ALARMS
            lower.endsWith("/ui") -> ToneCategory.UI
            else -> ToneCategory.CALLS
        }
    }

    companion object {
        private const val ASSET_ROOT = "ringtones"
        private const val IMPORTED_DIR_NAME = "imported_tones"
        private val SUPPORTED_EXTENSIONS = setOf("ogg", "mp3", "wav")

        fun isSupportedAudioFile(name: String): Boolean {
            val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return ext in SUPPORTED_EXTENSIONS
        }

        fun formatDisplayName(fileName: String): String {
            val withoutExt = fileName.substringBeforeLast('.')
            val withoutIndexPrefix = withoutExt.replace(Regex("^\\d+[_\\-\\s]+"), "")
            // Split camelCase and underscores for clean Nothing-style labels
            val spaced = withoutIndexPrefix
                .replace(Regex("([a-z])([A-Z])"), "$1 $2")
                .replace('_', ' ')
                .replace('-', ' ')
                .replace(Regex("\\s+"), " ")
                .trim()
            if (spaced.isBlank()) return withoutExt
            return spaced.split(' ').joinToString(" ") { word ->
                word.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
                }
            }
        }
    }
}
