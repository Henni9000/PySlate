package de.henni9000.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import de.henni9000.BuildConfig
import de.henni9000.update.ApkInstallState
import de.henni9000.update.ApkPackageInstaller
import de.henni9000.update.AppUpdateDownloader
import de.henni9000.update.GitHubUpdateChecker
import de.henni9000.update.UpdateCheckResult
import de.henni9000.update.UpdateCheckService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

internal class AppUpdateCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<IdeUiState>,
    private val updateService: UpdateCheckService,
    private val apkInstaller: ApkPackageInstaller
) {
    private var apkDownloadJob: Job? = null

    fun checkForAppUpdates(manual: Boolean = true) {
        val snapshot = uiState.value
        val currentVersion = snapshot.appVersion
        val repoSlug = snapshot.settings.updateRepoSlug.ifBlank { BuildConfig.DEFAULT_UPDATE_REPO }
        val includePre = snapshot.settings.includePreReleaseUpdates

        scope.launch {
            if (manual) {
                uiState.update { it.copy(updateState = UpdateCheckResult.Checking) }
            }
            val result = updateService.checkForUpdates(
                repoSlug = repoSlug,
                currentVersion = currentVersion,
                includePreReleases = includePre
            )
            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    uiState.update {
                        it.copy(
                            updateState = result,
                            showUpdateDialog = it.showUpdateDialog || manual,
                            snackbarMessage = if (!manual) {
                                "PySlate ${result.release.version.formattedTag} available · Tap version to update"
                            } else {
                                it.snackbarMessage
                            }
                        )
                    }
                }
                is UpdateCheckResult.UpToDate -> {
                    uiState.update {
                        it.copy(
                            updateState = result,
                            snackbarMessage = if (manual) {
                                "PySlate ${currentVersion.formattedTag} is up to date"
                            } else {
                                it.snackbarMessage
                            }
                        )
                    }
                }
                is UpdateCheckResult.Failed -> {
                    uiState.update {
                        it.copy(
                            updateState = if (manual) result else UpdateCheckResult.Idle,
                            snackbarMessage = if (manual) result.message else it.snackbarMessage
                        )
                    }
                }
                else -> Unit
            }
        }
    }

    fun openUpdateDialog() {
        if (uiState.value.updateState is UpdateCheckResult.UpdateAvailable) {
            uiState.update { it.copy(showUpdateDialog = true) }
        } else {
            checkForAppUpdates(manual = true)
        }
    }

    fun dismissUpdateDialog() {
        uiState.update { it.copy(showUpdateDialog = false) }
    }

    fun startDirectApkUpdate(context: Context, apkUrl: String, versionTag: String) {
        val available = uiState.value.updateState as? UpdateCheckResult.UpdateAvailable
        if (available != null && available.release.version.requiresManualReinstallFrom(available.currentVersion)) {
            startSaveApkToDownloads(context, apkUrl, versionTag)
            return
        }
        apkDownloadJob?.cancel()
        apkDownloadJob = scope.launch {
            uiState.update {
                it.copy(
                    showUpdateDialog = true,
                    apkInstallState = ApkInstallState.Downloading(
                        versionTag = versionTag,
                        bytesRead = 0L,
                        totalBytes = -1L
                    )
                )
            }

            val downloadResult = apkInstaller.downloadApkToCache(
                context = context,
                apkUrl = apkUrl,
                versionTag = versionTag,
                onProgress = { read, total ->
                    uiState.update { cur ->
                        if (cur.apkInstallState is ApkInstallState.Downloading) {
                            cur.copy(
                                apkInstallState = ApkInstallState.Downloading(
                                    versionTag = versionTag,
                                    bytesRead = read,
                                    totalBytes = total
                                )
                            )
                        } else cur
                    }
                }
            )

            downloadResult.fold(
                onSuccess = { apkFile ->
                    uiState.update {
                        it.copy(
                            apkInstallState = ApkInstallState.Verifying(
                                versionTag = versionTag,
                                fileSizeBytes = apkFile.length()
                            )
                        )
                    }
                    delay(420L)
                    if (!apkInstaller.isValidApkArchive(apkFile) ||
                        !AppUpdateDownloader.matchesInstalledPackageIfParseable(context, apkFile)
                    ) {
                        apkFile.delete()
                        uiState.update {
                            it.copy(
                                apkInstallState = ApkInstallState.Failed(
                                    versionTag = versionTag,
                                    message = "Downloaded file is not a valid PySlate APK package.",
                                    apkUrl = apkUrl
                                )
                            )
                        }
                        return@launch
                    }

                    proceedWithVerifiedApkInstall(context, versionTag, apkFile)
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    uiState.update {
                        it.copy(
                            apkInstallState = ApkInstallState.Failed(
                                versionTag = versionTag,
                                message = err.localizedMessage ?: "Failed to download APK update.",
                                apkUrl = apkUrl
                            )
                        )
                    }
                }
            )
        }
    }

    fun startSaveApkToDownloads(context: Context, apkUrl: String, versionTag: String) {
        apkDownloadJob?.cancel()
        apkDownloadJob = scope.launch {
            uiState.update {
                it.copy(
                    showUpdateDialog = true,
                    apkInstallState = ApkInstallState.Downloading(
                        versionTag = versionTag,
                        bytesRead = 0L,
                        totalBytes = -1L
                    )
                )
            }

            val downloadResult = apkInstaller.downloadApkToCache(
                context = context,
                apkUrl = apkUrl,
                versionTag = versionTag,
                onProgress = { read, total ->
                    uiState.update { cur ->
                        if (cur.apkInstallState is ApkInstallState.Downloading) {
                            cur.copy(
                                apkInstallState = ApkInstallState.Downloading(
                                    versionTag = versionTag,
                                    bytesRead = read,
                                    totalBytes = total
                                )
                            )
                        } else cur
                    }
                }
            )

            downloadResult.fold(
                onSuccess = { apkFile ->
                    uiState.update {
                        it.copy(
                            apkInstallState = ApkInstallState.Verifying(
                                versionTag = versionTag,
                                fileSizeBytes = apkFile.length()
                            )
                        )
                    }
                    delay(350L)
                    if (!apkInstaller.isValidApkArchive(apkFile)) {
                        apkFile.delete()
                        uiState.update {
                            it.copy(
                                apkInstallState = ApkInstallState.Failed(
                                    versionTag = versionTag,
                                    message = "Downloaded file is not a valid Android APK package.",
                                    apkUrl = apkUrl
                                )
                            )
                        }
                        return@launch
                    }

                    val saveRes = apkInstaller.saveApkToPublicDownloads(context, apkFile, versionTag)
                    apkFile.delete()
                    saveRes.fold(
                        onSuccess = { savedLabel ->
                            val cleanName = savedLabel.substringAfterLast('/')
                            uiState.update {
                                it.copy(
                                    apkInstallState = ApkInstallState.SavedToDownloads(
                                        versionTag = versionTag,
                                        fileName = cleanName,
                                        savedLocationLabel = savedLabel
                                    ),
                                    snackbarMessage = "Saved $cleanName to Downloads — uninstall older PySlate first before installing."
                                )
                            }
                        },
                        onFailure = { err ->
                            if (err is CancellationException) throw err
                            val enqueuedId = enqueueApkUpdateDownload(context, apkUrl, versionTag)
                            if (enqueuedId != null) {
                                val fallbackName = AppUpdateDownloader.sanitizedPublicApkFileName(versionTag)
                                uiState.update {
                                    it.copy(
                                        apkInstallState = ApkInstallState.SavedToDownloads(
                                            versionTag = versionTag,
                                            fileName = fallbackName,
                                            savedLocationLabel = "Downloads/$fallbackName"
                                        ),
                                        snackbarMessage = "Downloading $fallbackName via Android DownloadManager into Downloads."
                                    )
                                }
                            } else {
                                uiState.update {
                                    it.copy(
                                        apkInstallState = ApkInstallState.Failed(
                                            versionTag = versionTag,
                                            message = err.localizedMessage ?: "Could not save APK into Downloads folder.",
                                            apkUrl = apkUrl
                                        )
                                    )
                                }
                            }
                        }
                    )
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    uiState.update {
                        it.copy(
                            apkInstallState = ApkInstallState.Failed(
                                versionTag = versionTag,
                                message = err.localizedMessage ?: "Failed to download APK.",
                                apkUrl = apkUrl
                            )
                        )
                    }
                }
            )
        }
    }

    private suspend fun proceedWithVerifiedApkInstall(
        context: Context,
        versionTag: String,
        apkFile: File
    ) {
        if (!apkInstaller.canRequestPackageInstalls(context)) {
            uiState.update {
                it.copy(
                    apkInstallState = ApkInstallState.NeedsInstallPermission(
                        versionTag = versionTag,
                        apkFile = apkFile
                    )
                )
            }
            return
        }

        uiState.update {
            it.copy(
                apkInstallState = ApkInstallState.LaunchingInstaller(
                    versionTag = versionTag,
                    apkFile = apkFile
                )
            )
        }
        delay(320L)
        val launched = apkInstaller.launchApkInstaller(context, apkFile)
        if (launched) {
            uiState.update {
                it.copy(
                    apkInstallState = ApkInstallState.InstallerOpened(
                        versionTag = versionTag,
                        apkFile = apkFile
                    )
                )
            }
        } else {
            uiState.update {
                it.copy(
                    apkInstallState = ApkInstallState.Failed(
                        versionTag = versionTag,
                        message = "Android package installer could not be launched on this device.",
                        apkUrl = null
                    )
                )
            }
        }
    }

    fun onUnknownSourcesSettingsReturned(context: Context) {
        val pending = (uiState.value.apkInstallState as? ApkInstallState.NeedsInstallPermission) ?: return
        if (apkInstaller.canRequestPackageInstalls(context)) {
            scope.launch {
                proceedWithVerifiedApkInstall(context, pending.versionTag, pending.apkFile)
            }
        } else {
            uiState.update {
                it.copy(
                    snackbarMessage = "Enable 'Allow from this source' to install PySlate ${pending.versionTag}"
                )
            }
        }
    }

    fun retryInstallPendingApk(context: Context) {
        val current = uiState.value.apkInstallState
        val (tag, file) = when (current) {
            is ApkInstallState.NeedsInstallPermission -> current.versionTag to current.apkFile
            is ApkInstallState.InstallerOpened -> current.versionTag to current.apkFile
            is ApkInstallState.LaunchingInstaller -> current.versionTag to current.apkFile
            else -> return
        }
        scope.launch {
            proceedWithVerifiedApkInstall(context, tag, file)
        }
    }

    fun cancelApkUpdateDownload() {
        apkDownloadJob?.cancel()
        apkDownloadJob = null
        uiState.update { it.copy(apkInstallState = ApkInstallState.Idle) }
    }

    fun resetApkInstallState() {
        if (apkDownloadJob?.isActive != true) {
            uiState.update { it.copy(apkInstallState = ApkInstallState.Idle) }
        }
    }

    fun enqueueApkUpdateDownload(context: Context, apkUrl: String, versionTag: String): Long? =
        AppUpdateDownloader.enqueueApkDownload(context, apkUrl, versionTag)

    fun createOpenUpdateIntent(rawUrl: String): Intent? {
        val safeUrl = GitHubUpdateChecker.sanitizeHttpsUrl(rawUrl) ?: return null
        return Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
