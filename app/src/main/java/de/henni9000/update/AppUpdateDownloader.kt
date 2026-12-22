package de.henni9000.update

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

sealed interface ApkInstallState {
    data object Idle : ApkInstallState

    data class Downloading(
        val versionTag: String,
        val bytesRead: Long,
        val totalBytes: Long
    ) : ApkInstallState {
        val progressFraction: Float?
            get() = if (totalBytes > 0L) (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
    }

    data class Verifying(
        val versionTag: String,
        val fileSizeBytes: Long
    ) : ApkInstallState

    data class NeedsInstallPermission(
        val versionTag: String,
        val apkFile: File
    ) : ApkInstallState

    data class LaunchingInstaller(
        val versionTag: String,
        val apkFile: File
    ) : ApkInstallState

    data class InstallerOpened(
        val versionTag: String,
        val apkFile: File
    ) : ApkInstallState

    data class SavedToDownloads(
        val versionTag: String,
        val fileName: String,
        val savedLocationLabel: String
    ) : ApkInstallState

    data class Failed(
        val versionTag: String,
        val message: String,
        val apkUrl: String? = null
    ) : ApkInstallState
}

interface ApkPackageInstaller {
    suspend fun downloadApkToCache(
        context: Context,
        apkUrl: String,
        versionTag: String,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): Result<File>

    fun isValidApkArchive(file: File): Boolean

    fun canRequestPackageInstalls(context: Context): Boolean

    fun launchApkInstaller(context: Context, apkFile: File): Boolean

    suspend fun saveApkToPublicDownloads(
        context: Context,
        sourceApkFile: File,
        versionTag: String
    ): Result<String>
}

/**
 * Handles in-app APK downloading (streaming into app cache via OkHttp),
 * package integrity verification, Android unknown-sources permission routing,
 * and FileProvider-backed Package Installer launching.
 */
object AppUpdateDownloader : ApkPackageInstaller {

    const val MAX_APK_DOWNLOAD_BYTES = 250L * 1024L * 1024L
    private const val MAX_REDIRECTS = 5

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    fun updateCacheDir(context: Context): File =
        File(context.cacheDir, "updates").apply { mkdirs() }

    fun sanitizedPublicApkFileName(versionTag: String): String = sanitizedApkFileName(versionTag)

    private fun sanitizedApkFileName(versionTag: String): String {
        val cleanTag = versionTag
            .removePrefix("v")
            .replace(Regex("""[^0-9A-Za-z._-]"""), "_")
            .replace(Regex("""\.{2,}"""), "_")
            .trim('_', '.')
            .ifBlank { "update" }
        return "PySlate-v$cleanTag.apk"
    }

    internal fun executeHttpsDownloadWithRedirects(initialUrl: String, versionTag: String): okhttp3.Response {
        var currentUrl = GitHubUpdateChecker.sanitizeHttpsUrl(initialUrl)
            ?: throw IllegalArgumentException("Only HTTPS APK URLs are allowed")
        repeat(MAX_REDIRECTS + 1) { hop ->
            val request = Request.Builder()
                .url(currentUrl)
                .header("Accept", "application/vnd.android.package-archive, application/octet-stream")
                .header("User-Agent", "PySlate-Updater/${versionTag}")
                .build()
            val response = httpClient.newCall(request).execute()
            val code = response.code
            if (code in 301..308 && code != 304 && code != 305) {
                val location = response.header("Location")
                response.close()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect missing Location header")
                }
                if (hop >= MAX_REDIRECTS) {
                    throw IllegalStateException("Too many redirects while downloading APK")
                }
                val resolved = runCatching { java.net.URI(currentUrl).resolve(location).toString() }.getOrNull()
                currentUrl = resolved?.let { GitHubUpdateChecker.sanitizeHttpsUrl(it) }
                    ?: throw SecurityException("Redirect to non-HTTPS or invalid URL blocked")
            } else {
                return response
            }
        }
        throw IllegalStateException("Too many redirects while downloading APK")
    }

    override suspend fun downloadApkToCache(
        context: Context,
        apkUrl: String,
        versionTag: String,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val safeUrl = GitHubUpdateChecker.sanitizeHttpsUrl(apkUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Only HTTPS APK URLs are allowed"))

        val updatesDir = updateCacheDir(context)
        val targetName = sanitizedApkFileName(versionTag)
        val targetFile = File(updatesDir, targetName)
        val tempFile = File(updatesDir, "$targetName.part")

        runCatching {
            // Remove stale cached APKs from older updates so device cache stays clean
            updatesDir.listFiles()?.forEach { existing ->
                if (existing.name != targetName && existing.name != tempFile.name) {
                    existing.delete()
                }
            }
            if (tempFile.exists()) tempFile.delete()

            executeHttpsDownloadWithRedirects(safeUrl, versionTag).use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Download failed with HTTP ${response.code}")
                }
                val body = response.body ?: throw IllegalStateException("Empty download response")
                val totalBytes = body.contentLength()
                if (totalBytes > MAX_APK_DOWNLOAD_BYTES) {
                    throw IllegalStateException("APK exceeds maximum allowed size (${MAX_APK_DOWNLOAD_BYTES / (1024 * 1024)} MB)")
                }
                var totalRead = 0L
                var lastEmitTime = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            totalRead += read
                            if (totalRead > MAX_APK_DOWNLOAD_BYTES) {
                                throw IllegalStateException("APK download exceeded maximum allowed size (${MAX_APK_DOWNLOAD_BYTES / (1024 * 1024)} MB)")
                            }
                            output.write(buffer, 0, read)
                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= 45L || (totalBytes > 0L && totalRead >= totalBytes)) {
                                lastEmitTime = now
                                onProgress(totalRead, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }
                onProgress(totalRead, if (totalBytes > 0L) totalBytes else totalRead)
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            targetFile
        }.onFailure { err ->
            tempFile.delete()
            if (err is kotlinx.coroutines.CancellationException) throw err
        }
    }

    override fun isValidApkArchive(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 64L) return false
        return runCatching {
            file.inputStream().use { input ->
                val header = ByteArray(4)
                val read = input.read(header)
                read == 4 &&
                    header[0] == 0x50.toByte() && // 'P'
                    header[1] == 0x4B.toByte() && // 'K'
                    header[2] == 0x03.toByte() &&
                    header[3] == 0x04.toByte()
            }
        }.getOrDefault(false)
    }

    fun matchesInstalledPackageIfParseable(context: Context, file: File): Boolean {
        val archiveInfo = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
        }.getOrNull() ?: return true
        return archiveInfo.packageName == context.packageName
    }

    override fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun createUnknownSourcesSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    fun createInstallApkIntent(context: Context, apkFile: File): Intent? {
        if (!apkFile.exists()) return null
        return runCatching {
            val contentUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile
                )
            } else {
                Uri.fromFile(apkFile)
            }
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }.getOrNull()
    }

    override fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        val intent = createInstallApkIntent(context, apkFile) ?: return false
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    override suspend fun saveApkToPublicDownloads(
        context: Context,
        sourceApkFile: File,
        versionTag: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!sourceApkFile.exists() || !isValidApkArchive(sourceApkFile)) {
            return@withContext Result.failure(IllegalArgumentException("Downloaded file is not a valid APK package."))
        }
        val fileName = sanitizedApkFileName(versionTag)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create Downloads entry in MediaStore.")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceApkFile.inputStream().use { input ->
                            input.copyTo(out)
                        }
                        out.flush()
                    } ?: throw IllegalStateException("Could not open Downloads output stream.")
                    val finalizeValues = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    resolver.update(uri, finalizeValues, null, null)
                } catch (e: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
                "Downloads/$fileName"
            } else {
                @Suppress("DEPRECATION")
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (downloadsDir == null || (!downloadsDir.exists() && !downloadsDir.mkdirs()) || !downloadsDir.canWrite()) {
                    throw IllegalStateException("Public Downloads directory is not directly writable on this Android version.")
                }
                val destFile = File(downloadsDir, fileName)
                val downloadsCanon = downloadsDir.canonicalFile
                val destCanon = destFile.canonicalFile
                if (destCanon.parentFile != downloadsCanon) {
                    throw SecurityException("APK destination path escaped Downloads directory")
                }
                sourceApkFile.inputStream().use { input ->
                    FileOutputStream(destFile).use { out ->
                        input.copyTo(out)
                        out.flush()
                    }
                }
                "Downloads/$fileName"
            }
        }.onFailure { err ->
            if (err is kotlinx.coroutines.CancellationException) throw err
        }
    }

    /**
     * Legacy system [DownloadManager] helper retained for optional background downloads.
     */
    fun enqueueApkDownload(
        context: Context,
        apkUrl: String,
        versionTag: String
    ): Long? {
        val safeUrl = GitHubUpdateChecker.sanitizeHttpsUrl(apkUrl) ?: return null
        return runCatching {
            val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                ?: return null
            val fileName = sanitizedApkFileName(versionTag)

            val request = DownloadManager.Request(Uri.parse(safeUrl)).apply {
                setTitle("PySlate $versionTag")
                setDescription("Downloading PySlate APK update...")
                setMimeType("application/vnd.android.package-archive")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            downloadManager.enqueue(request)
        }.getOrNull()
    }

    fun openDownloadedApk(context: Context, downloadId: Long): Boolean {
        return runCatching {
            val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                ?: return false
            val uri = downloadManager.getUriForDownloadedFile(downloadId) ?: return false
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openBrowserUrl(context: Context, rawUrl: String): Boolean {
        val safeUrl = GitHubUpdateChecker.sanitizeHttpsUrl(rawUrl) ?: return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
