package com.nothingsync.app.util

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import com.nothingsync.app.data.ToneItem
import com.nothingsync.app.data.ToneRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

sealed class SystemToneResult {
    data class Success(val toneName: String, val isRingtone: Boolean) : SystemToneResult()
    data object NeedsWriteSettingsPermission : SystemToneResult()
    data class Error(val message: String) : SystemToneResult()
}

/**
 * Sets any bundled or imported tone as the phone's real System Ringtone or Notification Sound
 * using Android 11 Scoped MediaStore + RingtoneManager (with ACTION_MANAGE_WRITE_SETTINGS check).
 */
object SystemRingtoneHelper {

    suspend fun setAsSystemTone(
        context: Context,
        toneRepository: ToneRepository,
        tone: ToneItem,
        asRingtone: Boolean
    ): SystemToneResult = withContext(Dispatchers.IO) {
        if (!Settings.System.canWrite(context)) {
            return@withContext SystemToneResult.NeedsWriteSettingsPermission
        }

        try {
            val mimeType = when (tone.extension.lowercase()) {
                "mp3" -> "audio/mpeg"
                "wav" -> "audio/wav"
                else -> "audio/ogg"
            }
            val safeFileName = "NothingSync_${tone.fileName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_")}"
            val ringtoneType = if (asRingtone) {
                RingtoneManager.TYPE_RINGTONE
            } else {
                RingtoneManager.TYPE_NOTIFICATION
            }

            val contentUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                writeViaScopedMediaStore(
                    context = context,
                    toneRepository = toneRepository,
                    tone = tone,
                    displayName = safeFileName,
                    mimeType = mimeType,
                    asRingtone = asRingtone
                )
            } else {
                writeLegacyMediaStore(
                    context = context,
                    toneRepository = toneRepository,
                    tone = tone,
                    displayName = safeFileName,
                    mimeType = mimeType,
                    asRingtone = asRingtone
                )
            } ?: return@withContext SystemToneResult.Error("Could not register audio file in MediaStore.")

            RingtoneManager.setActualDefaultRingtoneUri(context, ringtoneType, contentUri)
            SystemToneResult.Success(tone.displayName, asRingtone)
        } catch (e: SecurityException) {
            SystemToneResult.NeedsWriteSettingsPermission
        } catch (e: Exception) {
            SystemToneResult.Error(e.message ?: "Failed to set system sound.")
        }
    }

    private fun writeViaScopedMediaStore(
        context: Context,
        toneRepository: ToneRepository,
        tone: ToneItem,
        displayName: String,
        mimeType: String,
        asRingtone: Boolean
    ): Uri? {
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val relativeDir = if (asRingtone) {
            Environment.DIRECTORY_RINGTONES + "/NothingSync"
        } else {
            Environment.DIRECTORY_NOTIFICATIONS + "/NothingSync"
        }

        // Reuse existing entry if already exported so MediaStore never accumulates duplicates
        findExistingMediaStoreUri(context, displayName, relativeDir)?.let { existingUri ->
            val update = ContentValues().apply {
                put(MediaStore.Audio.Media.TITLE, "Nothing • ${tone.displayName}")
                put(MediaStore.Audio.Media.IS_RINGTONE, asRingtone)
                put(MediaStore.Audio.Media.IS_NOTIFICATION, !asRingtone)
            }
            try {
                resolver.update(existingUri, update, null, null)
                return existingUri
            } catch (_: Exception) {
                // Fall through and create a fresh entry
            }
        }

        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Audio.Media.TITLE, "Nothing • ${tone.displayName}")
            put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
            put(MediaStore.Audio.Media.RELATIVE_PATH, relativeDir)
            put(MediaStore.Audio.Media.IS_RINGTONE, asRingtone)
            put(MediaStore.Audio.Media.IS_NOTIFICATION, !asRingtone)
            put(MediaStore.Audio.Media.IS_ALARM, false)
            put(MediaStore.Audio.Media.IS_MUSIC, false)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }

        val uri = resolver.insert(collection, values) ?: return null
        try {
            resolver.openOutputStream(uri)?.use { out ->
                toneRepository.openInputStream(tone).use { input ->
                    input.copyTo(out, bufferSize = 16 * 1024)
                }
            } ?: throw IllegalStateException("Cannot open MediaStore output stream")

            val publish = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            resolver.update(uri, publish, null, null)
            return uri
        } catch (e: Exception) {
            try { resolver.delete(uri, null, null) } catch (_: Exception) {}
            throw e
        }
    }

    private fun findExistingMediaStoreUri(
        context: Context,
        displayName: String,
        relativeDir: String
    ): Uri? {
        val projection = arrayOf(MediaStore.Audio.Media._ID)
        val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
        val args = arrayOf(displayName, "$relativeDir%")
        return try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(0)
                    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun writeLegacyMediaStore(
        context: Context,
        toneRepository: ToneRepository,
        tone: ToneItem,
        displayName: String,
        mimeType: String,
        asRingtone: Boolean
    ): Uri? {
        val dirType = if (asRingtone) Environment.DIRECTORY_RINGTONES else Environment.DIRECTORY_NOTIFICATIONS
        val targetDir = context.getExternalFilesDir(dirType) ?: context.filesDir
        targetDir.mkdirs()
        val outFile = File(targetDir, displayName)
        toneRepository.openInputStream(tone).use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output, bufferSize = 16 * 1024)
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DATA, outFile.absolutePath)
            put(MediaStore.MediaColumns.TITLE, "Nothing • ${tone.displayName}")
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.Audio.Media.IS_RINGTONE, asRingtone)
            put(MediaStore.Audio.Media.IS_NOTIFICATION, !asRingtone)
        }
        val uri = MediaStore.Audio.Media.getContentUriForPath(outFile.absolutePath) ?: return null
        context.contentResolver.delete(uri, "${MediaStore.MediaColumns.DATA}=?", arrayOf(outFile.absolutePath))
        return context.contentResolver.insert(uri, values)
    }
}
