package com.nothingsync.app.data

import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.nothingsync.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class NothingWallpaper(
    val id: String,
    val title: String,
    val series: String,
    val category: String,
    val resolution: String,
    val sizeKb: Int,
    val thumbUrl: String,
    val fullUrl: String,
    val fileName: String
)

enum class WallpaperTarget(val label: String) {
    HOME("HOME SCREEN"),
    LOCK("LOCK SCREEN"),
    BOTH("HOME & LOCK")
}

/**
 * Fetches the full-resolution Nothing OS wallpaper catalog on demand from GitHub Raw
 * (`3B00D-0/NothingSync/main/wallpapers/manifest.json`) so the APK stays lean while users
 * download only the full-resolution wallpapers they choose.
 */
class WallpaperRepository(private val context: Context) {

    private val thumbsDir: File
        get() = File(context.cacheDir, "wallpapers/thumbs").apply { mkdirs() }

    private val fullDir: File
        get() = File(context.filesDir, "wallpapers/full").apply { mkdirs() }

    private val baseRawUrl: String
        get() = "https://raw.githubusercontent.com/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}/main/wallpapers"

    suspend fun fetchCatalog(): Result<List<NothingWallpaper>> = withContext(Dispatchers.IO) {
        runCatching {
            val manifestUrl = "$baseRawUrl/manifest.json"
            val conn = openConnection(manifestUrl)
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("GitHub wallpaper catalog returned HTTP $code")
                }
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                parseManifest(text)
            } finally {
                conn.disconnect()
            }
        }
    }

    fun getDownloadedFile(wallpaper: NothingWallpaper): File =
        File(fullDir, wallpaper.fileName)

    fun isDownloaded(wallpaper: NothingWallpaper): Boolean {
        val f = getDownloadedFile(wallpaper)
        return f.exists() && f.length() > 10_000L
    }

    suspend fun loadThumbnailBitmap(wallpaper: NothingWallpaper): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val cacheFile = File(thumbsDir, "thumb_${wallpaper.fileName}")
            if (!cacheFile.exists() || cacheFile.length() < 1024L) {
                downloadToFile(wallpaper.thumbUrl, cacheFile) { _, _ -> }
            }
            BitmapFactory.decodeFile(cacheFile.absolutePath)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun downloadFullResolution(
        wallpaper: NothingWallpaper,
        onProgress: (Float) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val target = getDownloadedFile(wallpaper)
            if (target.exists() && target.length() > 20_000L) {
                onProgress(1f)
                return@runCatching target
            }
            val tmp = File(fullDir, "${wallpaper.fileName}.part")
            downloadToFile(wallpaper.fullUrl, tmp) { read, total ->
                val pct = if (total > 0L) (read.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                onProgress(pct)
            }
            if (tmp.length() < 20_000L) {
                tmp.delete()
                throw IllegalStateException("Downloaded wallpaper file was incomplete.")
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            onProgress(1f)
            target
        }
    }

    suspend fun applyWallpaper(
        wallpaperFile: File,
        target: WallpaperTarget
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val wm = WallpaperManager.getInstance(context)
            val flags = when (target) {
                WallpaperTarget.HOME -> WallpaperManager.FLAG_SYSTEM
                WallpaperTarget.LOCK -> WallpaperManager.FLAG_LOCK
                WallpaperTarget.BOTH -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
            }
            wallpaperFile.inputStream().use { stream ->
                wm.setStream(stream, null, true, flags)
            }
            Unit
        }
    }

    suspend fun saveToGallery(
        wallpaper: NothingWallpaper,
        wallpaperFile: File
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = "NothingSync_${wallpaper.fileName}"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NothingSync")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create Gallery entry.")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        wallpaperFile.inputStream().use { input -> input.copyTo(out) }
                    } ?: throw IllegalStateException("Unable to write to Gallery.")
                    val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                } catch (e: Exception) {
                    try { resolver.delete(uri, null, null) } catch (_: Exception) {}
                    throw e
                }
                "Pictures/NothingSync/$displayName"
            } else {
                val dir = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir,
                    "NothingSync"
                ).apply { mkdirs() }
                val out = File(dir, displayName)
                wallpaperFile.copyTo(out, overwrite = true)
                out.absolutePath
            }
        }
    }

    private fun parseManifest(jsonText: String): List<NothingWallpaper> {
        val root = JSONObject(jsonText)
        val arr: JSONArray = root.getJSONArray("wallpapers")
        val list = ArrayList<NothingWallpaper>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val file = obj.getString("file")
            val thumb = obj.optString("thumb").ifBlank { "thumbs/thumb_$file" }
            list.add(
                NothingWallpaper(
                    id = obj.getString("id"),
                    title = obj.getString("title"),
                    series = obj.optString("series", "Nothing OS"),
                    category = obj.optString("category", "DARK"),
                    resolution = obj.optString("resolution", "1080×1920"),
                    sizeKb = obj.optInt("sizeKb", 0),
                    thumbUrl = "$baseRawUrl/$thumb",
                    fullUrl = "$baseRawUrl/full/$file",
                    fileName = file
                )
            )
        }
        return list
    }

    private fun downloadToFile(
        urlString: String,
        target: File,
        onBytes: (Long, Long) -> Unit
    ) {
        val conn = openConnection(urlString)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code downloading image")
            }
            val total = conn.contentLengthLong
            var readTotal = 0L
            conn.inputStream.use { input ->
                FileOutputStream(target).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        readTotal += n
                        onBytes(readTotal, total)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(urlString: String): HttpURLConnection {
        var current = urlString
        repeat(4) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 25_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "NothingSync/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Missing redirect location")
                current = loc
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects")
    }
}
