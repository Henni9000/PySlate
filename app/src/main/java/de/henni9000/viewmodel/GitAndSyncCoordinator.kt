package de.henni9000.viewmodel

import de.henni9000.git.GitRepositoryManager
import de.henni9000.model.ConflictResolutionChoice
import de.henni9000.model.SettingsDataStore
import de.henni9000.model.SyncConflict
import de.henni9000.sync.CloudSyncRepository
import de.henni9000.workspace.WorkspaceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class GitAndSyncCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<IdeUiState>,
    private val settingsStore: SettingsDataStore,
    private val workspaceRepo: WorkspaceRepository,
    private val gitManager: GitRepositoryManager,
    initialUserId: String?,
    initialSyncRepository: CloudSyncRepository?
) {
    private var currentUserId: String? = initialUserId
    private var syncRepository: CloudSyncRepository? = initialSyncRepository
    private var cloudProjectsJob: Job? = null

    fun startInitialCloudObservationIfSignedIn() {
        if (currentUserId != null && syncRepository != null) {
            observeCloudProjects()
        }
    }

    fun setAuthSession(userId: String?, syncRepo: CloudSyncRepository?) {
        if (currentUserId == userId && syncRepository === syncRepo) return
        currentUserId = userId
        syncRepository = syncRepo
        cloudProjectsJob?.cancel()
        cloudProjectsJob = null
        if (userId != null && syncRepo != null) {
            uiState.update {
                it.copy(syncState = it.syncState.copy(errorMessage = null))
            }
            observeCloudProjects()
        } else {
            uiState.update {
                it.copy(
                    cloudProjects = emptyList(),
                    syncState = it.syncState.copy(errorMessage = null, isSyncing = false)
                )
            }
        }
    }

    private fun observeCloudProjects() {
        val repo = syncRepository ?: return
        cloudProjectsJob?.cancel()
        cloudProjectsJob = scope.launch {
            repo.observeCloudProjects()
                .catch { error ->
                    uiState.update {
                        it.copy(syncState = it.syncState.copy(errorMessage = error.message ?: "Cloud projects unavailable"))
                    }
                }
                .collect { projects ->
                    uiState.update { it.copy(cloudProjects = projects) }
                }
        }
    }

    fun refreshGitStatus() {
        val dir = uiState.value.activeProjectDir ?: return
        if (uiState.value.isSafWorkspace) return
        scope.launch {
            uiState.update { it.copy(gitState = gitManager.loadState(dir)) }
        }
    }

    fun initGitRepo() {
        val dir = uiState.value.activeProjectDir ?: return
        scope.launch {
            uiState.update { it.copy(gitState = it.gitState.copy(isBusy = true)) }
            val res = gitManager.initRepository(dir)
            res.onSuccess { git -> uiState.update { it.copy(gitState = git, fileTree = workspaceRepo.buildLocalTree(dir)) } }
            res.onFailure { e -> uiState.update { it.copy(gitState = it.gitState.copy(isBusy = false, statusMessage = e.message)) } }
        }
    }

    fun cloneGitRepo(remoteUrl: String, folderName: String) {
        scope.launch {
            uiState.update { it.copy(gitState = it.gitState.copy(isBusy = true)) }
            val res = gitManager.cloneRepository(workspaceRepo.workspacesRoot, remoteUrl, folderName, uiState.value.gitToken)
            res.onSuccess { clonedDir ->
                val summaries = workspaceRepo.listProjectSummaries()
                val projects = summaries.map { it.name }
                val tree = workspaceRepo.buildLocalTree(clonedDir)
                val git = gitManager.loadState(clonedDir)
                uiState.update {
                    it.copy(
                        localProjects = projects,
                        projectSummaries = summaries,
                        activeProjectName = clonedDir.name,
                        activeProjectDir = clonedDir,
                        isSafWorkspace = false,
                        fileTree = tree,
                        openTabs = emptyList(),
                        gitState = git.copy(statusMessage = "Cloned ${clonedDir.name}"),
                        snackbarMessage = "Cloned ${clonedDir.name}"
                    )
                }
            }
            res.onFailure { e ->
                uiState.update { it.copy(gitState = it.gitState.copy(isBusy = false, statusMessage = "Clone failed: ${e.localizedMessage}")) }
            }
        }
    }

    fun selectGitDiff(path: String) {
        uiState.update { it.copy(gitState = it.gitState.copy(selectedDiffPath = path)) }
    }

    fun commitGitChanges(message: String) {
        val dir = uiState.value.activeProjectDir ?: return
        val settings = uiState.value.settings
        scope.launch {
            uiState.update { it.copy(gitState = it.gitState.copy(isBusy = true)) }
            val res = gitManager.stageAndCommit(dir, message, settings.gitUserName, settings.gitUserEmail)
            res.onSuccess { git -> uiState.update { it.copy(gitState = git, snackbarMessage = "Committed changes") } }
            res.onFailure { e -> uiState.update { it.copy(gitState = it.gitState.copy(isBusy = false, statusMessage = e.message)) } }
        }
    }

    fun pullGitChanges() {
        val dir = uiState.value.activeProjectDir ?: return
        scope.launch {
            uiState.update { it.copy(gitState = it.gitState.copy(isBusy = true)) }
            val res = gitManager.pull(dir, uiState.value.gitToken)
            res.onSuccess { git ->
                val tree = workspaceRepo.buildLocalTree(dir)
                val updatedTabs = reloadUnmodifiedOpenTabs(dir, uiState.value.openTabs)
                uiState.update { it.copy(gitState = git, fileTree = tree, openTabs = updatedTabs, snackbarMessage = "Pulled remote updates") }
            }
            res.onFailure { e ->
                uiState.update { it.copy(gitState = it.gitState.copy(isBusy = false, statusMessage = "Pull failed: ${e.localizedMessage}")) }
            }
        }
    }

    fun pushGitChanges(remoteUrl: String) {
        val dir = uiState.value.activeProjectDir ?: return
        scope.launch {
            uiState.update { it.copy(gitState = it.gitState.copy(isBusy = true)) }
            val res = gitManager.push(dir, remoteUrl, uiState.value.gitToken)
            res.onSuccess { git -> uiState.update { it.copy(gitState = git, snackbarMessage = "Pushed to origin") } }
            res.onFailure { e ->
                uiState.update { it.copy(gitState = it.gitState.copy(isBusy = false, statusMessage = "Push failed: ${e.localizedMessage}")) }
            }
        }
    }

    fun syncNowWithCloud() {
        val repo = syncRepository
        val dir = uiState.value.activeProjectDir
        if (currentUserId == null || repo == null) {
            uiState.update { it.copy(syncState = it.syncState.copy(errorMessage = "Sign in with Google to sync projects")) }
            return
        }
        if (dir == null || uiState.value.isSafWorkspace) {
            uiState.update { it.copy(syncState = it.syncState.copy(errorMessage = "Cloud sync requires a local PySlate workspace")) }
            return
        }
        scope.launch {
            uiState.update { it.copy(syncState = it.syncState.copy(isSyncing = true, errorMessage = null, statusMessage = "Syncing source & settings...")) }
            val settingsRes = repo.pushSettings(uiState.value.settings)
            val syncRes = repo.syncProject(
                projectDir = dir,
                gitRemoteUrl = de.henni9000.git.GitRepositoryManager.stripUrlCredentials(uiState.value.gitState.remoteUrl),
                pythonVersion = uiState.value.activeEnv?.pythonVersion ?: "Python subset"
            )
            if (settingsRes.isFailure) {
                uiState.update {
                    it.copy(syncState = it.syncState.copy(isSyncing = false, errorMessage = settingsRes.exceptionOrNull()?.localizedMessage ?: "Settings sync failed"))
                }
                return@launch
            }
            syncRes.onSuccess { summary ->
                val timeLabel = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
                val tree = workspaceRepo.buildLocalTree(dir)
                val updatedTabs = reloadUnmodifiedOpenTabs(dir, uiState.value.openTabs)
                uiState.update {
                    it.copy(
                        fileTree = tree,
                        openTabs = updatedTabs,
                        syncState = it.syncState.copy(
                            isSyncing = false,
                            lastSyncedLabel = "Synced at $timeLabel",
                            syncedFilesCount = summary.syncedFiles,
                            excludedCount = summary.excludedFiles,
                            conflicts = summary.conflicts,
                            statusMessage = "Synced ${summary.syncedFiles} files (excluded ${summary.excludedFiles} venv/cache/binaries)"
                        )
                    )
                }
            }.onFailure { e ->
                uiState.update {
                    it.copy(syncState = it.syncState.copy(isSyncing = false, errorMessage = e.localizedMessage ?: "Project sync failed"))
                }
            }
        }
    }

    fun pullSettingsFromCloud() {
        val repo = syncRepository ?: return
        scope.launch {
            uiState.update { it.copy(syncState = it.syncState.copy(isSyncing = true, errorMessage = null)) }
            val res = repo.pullSettings(uiState.value.settings)
            res.onSuccess { pulled ->
                if (pulled != null) {
                    settingsStore.saveSettings(pulled)
                    uiState.update {
                        it.copy(
                            settings = pulled,
                            syncState = it.syncState.copy(isSyncing = false, statusMessage = "Restored settings from cloud")
                        )
                    }
                } else {
                    uiState.update {
                        it.copy(syncState = it.syncState.copy(isSyncing = false, statusMessage = "No cloud settings profile found yet"))
                    }
                }
            }.onFailure { e ->
                uiState.update {
                    it.copy(syncState = it.syncState.copy(isSyncing = false, errorMessage = e.localizedMessage ?: "Failed to restore settings"))
                }
            }
        }
    }

    fun resolveSyncConflict(conflict: SyncConflict, choice: ConflictResolutionChoice) {
        val repo = syncRepository ?: return
        val dir = uiState.value.activeProjectDir ?: return
        scope.launch {
            val res = repo.resolveConflict(dir, conflict, choice)
            res.onSuccess {
                val tree = workspaceRepo.buildLocalTree(dir)
                val forceReloadPaths = if (choice == ConflictResolutionChoice.KEEP_CLOUD) setOf(conflict.relativePath) else emptySet()
                val updatedTabs = reloadUnmodifiedOpenTabs(dir, uiState.value.openTabs, forceReloadPaths)
                uiState.update { cur ->
                    cur.copy(
                        fileTree = tree,
                        openTabs = updatedTabs,
                        syncState = cur.syncState.copy(
                            conflicts = cur.syncState.conflicts.filterNot { it.relativePath == conflict.relativePath },
                            statusMessage = "Resolved ${conflict.relativePath}"
                        )
                    )
                }
            }.onFailure { e ->
                uiState.update { cur ->
                    cur.copy(syncState = cur.syncState.copy(errorMessage = e.localizedMessage ?: "Conflict resolution failed"))
                }
            }
        }
    }

    private suspend fun reloadUnmodifiedOpenTabs(
        projectDir: File,
        tabs: List<de.henni9000.model.EditorTab>,
        forcePaths: Set<String> = emptySet()
    ): List<de.henni9000.model.EditorTab> = withContext(Dispatchers.IO) {
        val projCanon = runCatching { projectDir.canonicalPath }.getOrNull() ?: return@withContext tabs
        tabs.map { tab ->
            if (tab.isExternalDeviceFile || tab.safUriString != null) return@map tab
            val force = tab.relativePath in forcePaths
            if (tab.isDirty && !force) return@map tab
            val file = File(tab.absolutePath)
            val canon = runCatching { file.canonicalPath }.getOrNull() ?: return@map tab
            if (!canon.startsWith(projCanon + File.separator) || !file.isFile) return@map tab
            val ext = file.extension.lowercase()
            if (ext in setOf("png", "jpg", "jpeg", "webp", "bmp", "gif")) return@map tab
            val diskText = runCatching { file.readText() }.getOrNull() ?: return@map tab
            if (diskText != tab.content || diskText != tab.savedContent) {
                tab.copy(content = diskText, savedContent = diskText)
            } else tab
        }
    }
}
