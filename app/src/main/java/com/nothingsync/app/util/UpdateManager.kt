package com.nothingsync.app.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.nothingsync.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long
)

sealed class UpdateUiState {
    data object Idle : UpdateUiState()
    data object Checking : UpdateUiState()
    data class UpToDate(val currentVersion: String) : UpdateUiState()
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateUiState()
    data class Downloading(
        val release: ReleaseInfo,
        val progress: Float,
        val downloadedMb: Float,
        val totalMb: Float
    ) : UpdateUiState()
    data class ReadyToInstall(val release: ReleaseInfo, val apkFile: File) : UpdateUiState()
    data class Error(val message: String) : UpdateUiState()
}

sealed class InstallLaunchResult {
    data object Launched : InstallLaunchResult()
    data object NeedsInstallPermission : InstallLaunchResult()
    data class Error(val message: String) : InstallLaunchResult()
}

/**
 * Zero-dependency GitHub Releases in-app updater.
 * Queries `https://api.github.com/repos/3B00D-0/NothingSync/releases/latest`,
 * downloads the signed APK into `cacheDir/updates/`, and launches Android's Package Installer
 * via FileProvider so upgrades install in-place without uninstalling or losing settings.
 */
object UpdateManager {

    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 25_000
    private const val MAX_REDIRECTS = 5

    val repoSlug: String
        get() = "${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}"

    suspend fun checkForUpdate(): Result<ReleaseInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val apiUrl = "https://api.github.com/repos/$repoSlug/releases/latest"
            val conn = openHttpConnection(apiUrl, acceptHeader = "application/vnd.github+json")
            try {
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    return@runCatching null
                }
                if (code !in 200..299) {
                    throw IllegalStateException("GitHub API returned HTTP $code")
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = JSONObject(body)
                val tagName = json.optString("tag_name").trim()
                if (tagName.isBlank()) return@runCatching null

                val remoteVersion = tagName.removePrefix("v").removePrefix("V")
                if (compareSemVer(remoteVersion, BuildConfig.VERSION_NAME) <= 0) {
                    return@runCatching null
                }

                val releaseBody = json.optString("body").trim()
                val preferUniversal = BuildConfig.IS_UNIVERSAL
                val assets = json.optJSONArray("assets")
                val apkAssets = mutableListOf<JSONObject>()
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val item = assets.optJSONObject(i) ?: continue
                        val name = item.optString("name")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkAssets.add(item)
                        }
                    }
                }

                val matchedAsset = if (preferUniversal) {
                    apkAssets.firstOrNull { it.optString("name").contains("universal", ignoreCase = true) }
                        ?: apkAssets.firstOrNull()
                } else {
                    apkAssets.firstOrNull { it.optString("name").contains("oppo", ignoreCase = true) }
                        ?: apkAssets.firstOrNull { !it.optString("name").contains("universal", ignoreCase = true) }
                        ?: apkAssets.firstOrNull()
                }

                val downloadUrl: String
                val fileName: String
                val sizeBytes: Long
                if (matchedAsset != null) {
                    downloadUrl = matchedAsset.getString("browser_download_url")
                    fileName = matchedAsset.optString("name").ifBlank { "NothingSync-$tagName.apk" }
                    sizeBytes = matchedAsset.optLong("size", 0L)
                } else {
                    val bodyApkUrl = extractApkUrlFromBody(releaseBody, preferUniversal = preferUniversal)
                        ?: if (preferUniversal) {
                            "https://raw.githubusercontent.com/$repoSlug/releases/NothingSync-$tagName-Universal.apk"
                        } else {
                            "https://raw.githubusercontent.com/$repoSlug/releases/NothingSync-$tagName-OppoF11.apk"
                        }
                    downloadUrl = bodyApkUrl
                    fileName = bodyApkUrl.substringAfterLast('/').ifBlank { "NothingSync-$tagName.apk" }
                    sizeBytes = 0L
                }

                ReleaseInfo(
                    tagName = tagName,
                    versionName = remoteVersion,
                    title = json.optString("name").ifBlank { "NothingSync $tagName" },
                    releaseNotes = releaseBody,
                    apkDownloadUrl = downloadUrl,
                    apkFileName = fileName,
                    apkSizeBytes = sizeBytes
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun downloadUpdateApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (progress: Float, downloadedMb: Float, totalMb: Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Clean previous cached APKs so cache never grows unbounded
            updatesDir.listFiles()?.forEach { it.delete() }

            val safeName = release.apkFileName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
            val tempFile = File(updatesDir, "$safeName.part")
            val finalFile = File(updatesDir, safeName)

            val conn = openHttpConnection(
                urlString = release.apkDownloadUrl,
                acceptHeader = "application/octet-stream"
            )
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Download failed (HTTP $code)")
                }
                val contentLength = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
                val totalMb = if (contentLength > 0L) contentLength / (1024f * 1024f) else 0f

                var downloaded = 0L
                var lastEmitBytes = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (downloaded - lastEmitBytes >= 128 * 1024L || downloaded == contentLength) {
                                lastEmitBytes = downloaded
                                val pct = if (contentLength > 0L) {
                                    (downloaded.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                onProgress(pct, downloaded / (1024f * 1024f), totalMb)
                            }
                        }
                    }
                }

                if (tempFile.length() < 100_000L) {
                    tempFile.delete()
                    throw IllegalStateException("Downloaded APK appears incomplete.")
                }
                if (finalFile.exists()) finalFile.delete()
                if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                }
                onProgress(1f, finalFile.length() / (1024f * 1024f), maxOf(totalMb, finalFile.length() / (1024f * 1024f)))
                finalFile
            } catch (e: Exception) {
                try { tempFile.delete() } catch (_: Exception) {}
                throw e
            } finally {
                conn.disconnect()
            }
        }
    }

    /**
     * Automatically reclaims disk space by deleting already-installed update APKs, stale APKs
     * (> 24h old), and leftover `.part` temp files from `cacheDir/updates/`.
     * Called right after `ACTION_MY_PACKAGE_REPLACED` and on app startup.
     */
    fun cleanupStaleUpdateFiles(
        context: Context,
        forceDeleteAll: Boolean = false,
        currentVersionName: String = BuildConfig.VERSION_NAME
    ): Int {
        val updatesDir = File(context.cacheDir, "updates")
        if (!updatesDir.exists()) return 0
        val nowMs = System.currentTimeMillis()
        var deletedCount = 0
        updatesDir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val shouldDelete = forceDeleteAll || shouldDeleteCachedUpdateFile(
                fileName = file.name,
                lastModifiedMs = file.lastModified(),
                nowMs = nowMs,
                currentVersionName = currentVersionName
            )
            if (shouldDelete && file.delete()) {
                deletedCount++
            }
        }
        return deletedCount
    }

    internal fun shouldDeleteCachedUpdateFile(
        fileName: String,
        lastModifiedMs: Long,
        nowMs: Long,
        currentVersionName: String
    ): Boolean {
        if (fileName.endsWith(".part", ignoreCase = true)) return true
        if (!fileName.endsWith(".apk", ignoreCase = true)) return true
        val maxAgeMs = 24L * 60L * 60L * 1000L
        if (nowMs - lastModifiedMs >= maxAgeMs) return true
        val versionMatch = Regex("""v?(\d+\.\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(fileName)
        val fileVersion = versionMatch?.groupValues?.getOrNull(1) ?: return true
        // Delete immediately once we are already running this version or newer
        return compareSemVer(fileVersion, currentVersionName) <= 0
    }

    fun launchApkInstaller(context: Context, apkFile: File): InstallLaunchResult {
        if (!apkFile.exists()) {
            return InstallLaunchResult.Error("Update file missing — tap Update again.")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            return try {
                val permIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(permIntent)
                InstallLaunchResult.NeedsInstallPermission
            } catch (e: Exception) {
                InstallLaunchResult.Error("Enable 'Install unknown apps' for NothingSync in Settings.")
            }
        }

        return try {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            InstallLaunchResult.Launched
        } catch (e: Exception) {
            InstallLaunchResult.Error(e.message ?: "Unable to launch Android installer.")
        }
    }

    /**
     * Extracts a trusted GitHub APK download URL from release notes when no binary asset is attached.
     * Restricts strictly to this repository on github.com / raw.githubusercontent.com and prefers
     * the URL matching the current app edition (Universal vs Oppo F11).
     */
    fun extractApkUrlFromBody(
        body: String,
        expectedRepoSlug: String = repoSlug,
        preferUniversal: Boolean = BuildConfig.IS_UNIVERSAL
    ): String? {
        val pattern = Regex(
            """https://(?:raw\.githubusercontent\.com|github\.com)/${Regex.escape(expectedRepoSlug)}/[^\s)"'>]+\.apk""",
            RegexOption.IGNORE_CASE
        )
        val matches = pattern.findAll(body).map { it.value }.toList()
        if (matches.isEmpty()) return null
        return if (preferUniversal) {
            matches.firstOrNull { it.contains("universal", ignoreCase = true) }
                ?: matches.first()
        } else {
            matches.firstOrNull { it.contains("oppo", ignoreCase = true) }
                ?: matches.firstOrNull { !it.contains("universal", ignoreCase = true) }
                ?: matches.first()
        }
    }

    /**
     * Compares dotted semantic versions like "1.2.0" vs "1.1.0" or "v1.10.0" vs "v1.2.0".
     * Returns > 0 if remote > current, 0 if equal, < 0 if remote < current.
     */
    fun compareSemVer(remote: String, current: String): Int {
        val rParts = parseVersionParts(remote)
        val cParts = parseVersionParts(current)
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val rv = rParts.getOrElse(i) { 0 }
            val cv = cParts.getOrElse(i) { 0 }
            if (rv != cv) return rv.compareTo(cv)
        }
        return 0
    }

    private fun parseVersionParts(version: String): List<Int> =
        version.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .split('.')
            .map { it.toIntOrNull() ?: 0 }

    private fun openHttpConnection(urlString: String, acceptHeader: String): HttpURLConnection {
        var currentUrl = urlString
        repeat(MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Accept", acceptHeader)
                setRequestProperty("User-Agent", "NothingSync/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val nextLocation = conn.getHeaderField("Location")
                conn.disconnect()
                if (nextLocation.isNullOrBlank()) {
                    throw IllegalStateException("Redirect missing Location header")
                }
                currentUrl = nextLocation
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects while contacting GitHub")
    }
}
