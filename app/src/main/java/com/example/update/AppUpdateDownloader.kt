package com.example.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment

/**
 * Handles APK downloads using the Android system [DownloadManager]
 * and provides safe intent helpers for installing or viewing releases.
 */
object AppUpdateDownloader {

    /**
     * Enqueues an APK download via the Android [DownloadManager].
     * The download is stored in the public Downloads directory with system notifications.
     * Returns the download ID if queued successfully, or null if DownloadManager fails.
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
            val cleanTag = versionTag.removePrefix("v").replace(Regex("""[^0-9A-Za-z._-]"""), "_")
            val fileName = "PySlate-v$cleanTag.apk"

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

    /**
     * Queries [DownloadManager] for the completed file URI and opens the Android Package Installer.
     */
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

    /**
     * Opens any safe HTTPS release URL in the system browser or default handler.
     */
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
