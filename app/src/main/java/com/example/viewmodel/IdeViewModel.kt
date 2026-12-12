package com.example.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.editor.PythonDiagnosticsEngine
import com.example.editor.PythonDocEntry
import com.example.git.GitRepositoryManager
import com.example.model.BottomPaneTab
import com.example.model.CloudProject
import com.example.model.ConflictResolutionChoice
import com.example.model.DEFAULT_TOOLBAR_KEYS
import com.example.model.DebugRunState
import com.example.model.DebuggerState
import com.example.model.DiagnosticIssue
import com.example.model.EditorTab
import com.example.model.GitRepoState
import com.example.model.IdeExtension
import com.example.model.IdeSettings
import com.example.model.MissingImportInfo
import com.example.model.MissingImportPrompt
import com.example.model.PythonEnvironment
import com.example.model.SearchMatch
import com.example.model.SettingsDataStore
import com.example.model.SidebarSection
import com.example.model.SyncConflict
import com.example.model.SyncState
import com.example.model.TerminalEntry
import com.example.model.WorkspaceFileNode
import com.example.runtime.DebugSessionController
import com.example.runtime.DebugStepCommand
import com.example.runtime.ImportResolver
import com.example.runtime.PygameFrameState
import com.example.runtime.PygameSession
import com.example.runtime.PythonInterpreter
import com.example.runtime.PythonRuntimeManager
import com.example.BuildConfig
import com.example.service.BackgroundRunStatus
import com.example.service.PythonRunnerService
import com.example.sync.CloudSyncRepository
import com.example.update.AppVersion
import com.example.update.GitHubUpdateChecker
import com.example.update.UpdateCheckResult
import com.example.update.UpdateCheckService
import com.example.workspace.ImportResult
import com.example.workspace.ProjectSummary
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class IdeUiState(
    val isInitialized: Boolean = false,
    val runtimeBanner: String = "Initializing Python 3.13.2...",
    val localProjects: List<String> = emptyList(),
    val projectSummaries: List<ProjectSummary> = emptyList(),
    val activeProjectName: String = "pyslate_starter",
    val activeProjectDir: File? = null,
    val isSafWorkspace: Boolean = false,
    val safTreeUriString: String? = null,
    val fileTree: List<WorkspaceFileNode> = emptyList(),
    val openTabs: List<EditorTab> = emptyList(),
    val activeTabIndex: Int = 0,
    val diagnostics: List<DiagnosticIssue> = emptyList(),
    val terminalEntries: List<TerminalEntry> = listOf(
        TerminalEntry(text = "PySlate Python 3.13.2 REPL ready. Type expressions below or tap Run.", isSystemInfo = true)
    ),
    val isScriptRunning: Boolean = false,
    val debuggerState: DebuggerState = DebuggerState(),
    val environments: List<PythonEnvironment> = emptyList(),
    val activeEnvId: String = "base-py313",
    val extensions: List<IdeExtension> = defaultExtensions(),
    val gitState: GitRepoState = GitRepoState(),
    val settings: IdeSettings = IdeSettings(),
    val gitToken: String = "",
    val sidebarSection: SidebarSection = SidebarSection.FILES,
    val bottomPaneTab: BottomPaneTab = BottomPaneTab.TERMINAL,
    val isBottomPaneExpanded: Boolean = true,
    val zenMode: Boolean = false,
    val showSettingsScreen: Boolean = false,
    val showSyncSheet: Boolean = false,
    val showCommandPalette: Boolean = false,
    val missingImportPrompt: MissingImportPrompt? = null,
    val missingAutoImports: List<String> = emptyList(),
    val quickDocEntry: PythonDocEntry? = null,
    val previewImageFile: File? = null,
    val searchQuery: String = "",
    val replaceQuery: String = "",
    val searchUseRegex: Boolean = false,
    val searchCaseSensitive: Boolean = false,
    val searchWholeWord: Boolean = false,
    val searchScope: com.example.model.SearchScope = com.example.model.SearchScope.WORKSPACE,
    val searchResults: List<SearchMatch> = emptyList(),
    val activeSearchMatchIndex: Int = 0,
    val isReplaceRowExpanded: Boolean = false,
    val codeCheckpoints: List<com.example.model.CodeCheckpoint> = emptyList(),
    val selectedCheckpointForDiff: com.example.model.CodeCheckpoint? = null,
    val checkpointDiffLines: List<com.example.checkpoint.DiffLine> = emptyList(),
    val showCheckpointDiffDialog: Boolean = false,
    val isOnline: Boolean = true,
    val packageVersionResults: List<com.example.model.PackageReleaseItem> = emptyList(),
    val packageCompatibilityWarnings: List<com.example.model.PackageCompatibilityWarning> = emptyList(),
    val isCheckingPackageVersions: Boolean = false,
    val selectedPackageForVersionInstall: String? = null,
    val showPackageVersionDialog: Boolean = false,
    val communityExtensions: List<com.example.model.IdeExtension> = emptyList(),
    val isFetchingExtensions: Boolean = false,
    val selectedExtensionTab: Int = 0,
    val activeDocumentSymbols: List<com.example.model.DocumentSymbol> = emptyList(),
    val showSymbolOutlineDialog: Boolean = false,
    val showRunConfigDialog: Boolean = false,
    val replCommandHistory: List<String> = emptyList(),
    val replHistoryIndex: Int = -1,
    val regexTesterPattern: String = "",
    val regexTesterInput: String = "",
    val regexTesterMatches: List<String> = emptyList(),
    val jsonFormatterInput: String = "",
    val jsonFormatterOutput: String = "",
    val jsonFormatterError: String? = null,
    val syncState: SyncState = SyncState(),
    val cloudProjects: List<CloudProject> = emptyList(),
    val snackbarMessage: String? = null,
    val activeSidebarExpandedOnTablet: Boolean = true,
    val showDeviceExplorer: Boolean = false,
    val binaryInspectFile: File? = null,
    val sitePackagesDir: File? = null,
    val showDocsHub: Boolean = false,
    val docsHubInitialQuery: String = "",
    val appVersion: AppVersion = AppVersion.parseOrDefault(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
    val updateState: UpdateCheckResult = UpdateCheckResult.Idle,
    val showUpdateDialog: Boolean = false,
    val apkInstallState: com.example.update.ApkInstallState = com.example.update.ApkInstallState.Idle
) {
    val activeTab: EditorTab? get() = openTabs.getOrNull(activeTabIndex)
    val activeEnv: PythonEnvironment? get() = environments.firstOrNull { it.id == activeEnvId } ?: environments.firstOrNull()
}

private fun defaultExtensions(): List<IdeExtension> = listOf(
    IdeExtension("ruff-lint", "Ruff Lint Engine", "0.9.4", "Real-time PEP 8 & unused-import diagnostics", true),
    IdeExtension("black-fmt", "Black Style Formatter", "25.1.0", "Opinionated 4-space Python code formatting", true),
    IdeExtension("pytest-runner", "PyTest Inline Runner", "8.3.4", "Detects test_*.py assertions and reports pass/fail", true),
    IdeExtension("doc-hover", "Stdlib & AST Docstrings", "1.4.0", "Inline function signatures and docstring inspector", true),
    IdeExtension("manifest-watch", "Manifest Inspector", "1.2.0", "Validates requirements.txt and pyproject.toml", true)
)

class IdeViewModel(
    private val appContext: Context,
    initialUserId: String?,
    private val settingsStore: SettingsDataStore,
    private val workspaceRepo: com.example.workspace.WorkspaceRepository,
    private val runtimeManager: PythonRuntimeManager,
    private val gitManager: GitRepositoryManager,
    initialSyncRepository: CloudSyncRepository?,
    private val updateService: UpdateCheckService = GitHubUpdateChecker(),
    private val apkInstaller: com.example.update.ApkPackageInstaller = com.example.update.AppUpdateDownloader
) : ViewModel() {

    val deviceFileRepo = com.example.workspace.DeviceFileRepository(appContext)
    val checkpointManager = com.example.checkpoint.CodeCheckpointManager(appContext)
    val extensionManager = com.example.extension.ExtensionManager(appContext)
    private var currentUserId: String? = initialUserId
    private var syncRepository: CloudSyncRepository? = initialSyncRepository
    private var apkDownloadJob: Job? = null
    private var searchJob: Job? = null

    private val _uiState = MutableStateFlow(IdeUiState())
    val uiState: StateFlow<IdeUiState> = _uiState.asStateFlow()

    val backgroundStatus: StateFlow<BackgroundRunStatus> = PythonRunnerService.status
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), BackgroundRunStatus())

    private val debugController = DebugSessionController()
    private val pygameSession = PygameSession()
    val pygameFrameState: StateFlow<PygameFrameState> = pygameSession.frameState

    private var replInterpreter: PythonInterpreter? = null
    private var activeRunJob: Job? = null
    private var autoSaveJob: Job? = null
    private var lintJob: Job? = null
    private var cloudProjectsJob: Job? = null

    init {
        bootstrap()
        observePreferences()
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
            _uiState.update {
                it.copy(syncState = it.syncState.copy(errorMessage = null))
            }
            observeCloudProjects()
        } else {
            _uiState.update {
                it.copy(
                    cloudProjects = emptyList(),
                    syncState = it.syncState.copy(errorMessage = null, isSyncing = false)
                )
            }
        }
    }

    private fun bootstrap() {
        viewModelScope.launch {
            try {
                val (banner, envs) = runtimeManager.bootstrapRuntime()
                settingsStore.markRuntimeBootstrapped()
                val projectDir = workspaceRepo.ensureStarterProject()
                val summaries = workspaceRepo.listProjectSummaries()
                val projectNames = summaries.map { it.name }
                val tree = workspaceRepo.buildLocalTree(projectDir)
                val git = gitManager.loadState(projectDir)
                val savedSettings = settingsStore.settingsFlow.first()
                val activeEnv = settingsStore.activeEnvIdFlow.first()

                val starterNode = tree.firstOrNull { it.name == "main.py" } ?: tree.firstOrNull { !it.isDirectory }
                val initialTabs = if (starterNode != null) {
                    val content = workspaceRepo.readFile(starterNode)
                    listOf(
                        EditorTab(
                            id = starterNode.relativePath,
                            name = starterNode.name,
                            relativePath = starterNode.relativePath,
                            absolutePath = starterNode.absolutePath,
                            content = content,
                            savedContent = content
                        )
                    )
                } else emptyList()

                val initialDiags = initialTabs.firstOrNull()?.let {
                    PythonDiagnosticsEngine.lintPython(it.relativePath, it.content, isExtensionEnabled("ruff-lint"))
                } ?: emptyList()
                val initialAutoImports = initialTabs.firstOrNull()?.let {
                    if (it.name.endsWith(".py", true)) PythonDiagnosticsEngine.detectMissingAutoImports(it.content) else emptyList()
                } ?: emptyList()

                _uiState.update { cur ->
                    // Preserve any file opened early via external intent before bootstrap finished
                    val mergedTabs = if (cur.openTabs.isEmpty()) initialTabs else cur.openTabs
                    val activeIdx = if (cur.openTabs.isEmpty()) 0 else cur.activeTabIndex.coerceIn(0, (mergedTabs.lastIndex).coerceAtLeast(0))
                    val activeTab = mergedTabs.getOrNull(activeIdx)
                    cur.copy(
                        isInitialized = true,
                        runtimeBanner = banner,
                        localProjects = projectNames,
                        projectSummaries = summaries,
                        activeProjectName = projectDir.name,
                        activeProjectDir = projectDir,
                        fileTree = tree,
                        openTabs = mergedTabs,
                        activeTabIndex = activeIdx,
                        diagnostics = if (cur.openTabs.isEmpty()) initialDiags else activeTab?.let {
                            PythonDiagnosticsEngine.lintPython(it.relativePath, it.content, isExtensionEnabled("ruff-lint"))
                        } ?: emptyList(),
                        missingAutoImports = if (cur.openTabs.isEmpty()) initialAutoImports else activeTab?.let {
                            if (it.name.endsWith(".py", true)) PythonDiagnosticsEngine.detectMissingAutoImports(it.content) else emptyList()
                        } ?: emptyList(),
                        environments = envs,
                        activeEnvId = activeEnv,
                        sitePackagesDir = runtimeManager.sitePackagesDir(activeEnv),
                        gitState = git,
                        zenMode = savedSettings.zenModeByDefault
                    )
                }
                resetReplInterpreter(
                    projectDir,
                    envs.firstOrNull { it.id == activeEnv }?.packages?.map { it.name }?.toSet() ?: emptySet(),
                    activeEnv
                )
                loadCheckpoints()
                refreshExtensions()
                refreshConnectivity()
                refreshDocumentSymbols()
                if (savedSettings.autoCheckUpdates) {
                    viewModelScope.launch {
                        checkForAppUpdates(manual = false)
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isInitialized = true,
                        runtimeBanner = "Ready (recovered from init warning: ${e.message ?: "check logs"})"
                    )
                }
            }
        }
    }

    private fun observePreferences() {
        viewModelScope.launch {
            settingsStore.settingsFlow.collect { s ->
                _uiState.update { it.copy(settings = s) }
            }
        }
        viewModelScope.launch {
            settingsStore.gitTokenFlow.collect { token ->
                _uiState.update { it.copy(gitToken = token) }
            }
        }
        viewModelScope.launch {
            settingsStore.disabledExtensionsFlow.collect { disabled ->
                _uiState.update { state ->
                    state.copy(extensions = state.extensions.map { ext -> ext.copy(enabled = ext.id !in disabled) })
                }
            }
        }
    }

    private fun observeCloudProjects() {
        val repo = syncRepository ?: return
        cloudProjectsJob?.cancel()
        cloudProjectsJob = viewModelScope.launch {
            repo.observeCloudProjects()
                .catch { error ->
                    _uiState.update {
                        it.copy(syncState = it.syncState.copy(errorMessage = error.message ?: "Cloud projects unavailable"))
                    }
                }
                .collect { projects ->
                    _uiState.update { it.copy(cloudProjects = projects) }
                }
        }
    }

    private fun resetReplInterpreter(
        projectDir: File?,
        pkgs: Set<String>,
        envId: String = _uiState.value.activeEnvId
    ) {
        replInterpreter = PythonInterpreter(
            workspaceDir = projectDir,
            installedPackages = pkgs,
            onPrint = { msg, err -> appendTerminal(msg, isError = err) },
            pygameSession = pygameSession,
            sitePackagesDir = runtimeManager.sitePackagesDir(envId),
            appContext = appContext
        )
    }

    fun selectSidebarSection(section: SidebarSection) {
        _uiState.update { it.copy(sidebarSection = section, activeSidebarExpandedOnTablet = true) }
    }

    fun toggleTabletSidebar() {
        _uiState.update { it.copy(activeSidebarExpandedOnTablet = !it.activeSidebarExpandedOnTablet) }
    }

    fun selectBottomPaneTab(tab: BottomPaneTab) {
        _uiState.update { it.copy(bottomPaneTab = tab, isBottomPaneExpanded = true) }
    }

    fun toggleBottomPaneExpanded() {
        _uiState.update { it.copy(isBottomPaneExpanded = !it.isBottomPaneExpanded) }
    }

    fun toggleZenMode() {
        _uiState.update { it.copy(zenMode = !it.zenMode) }
    }

    fun setShowSettings(show: Boolean) {
        _uiState.update { it.copy(showSettingsScreen = show) }
    }

    fun setShowSyncSheet(show: Boolean) {
        _uiState.update { it.copy(showSyncSheet = show) }
    }

    fun setShowCommandPalette(show: Boolean) {
        _uiState.update { it.copy(showCommandPalette = show) }
    }

    fun setShowDeviceExplorer(show: Boolean) {
        _uiState.update { it.copy(showDeviceExplorer = show) }
    }

    fun openDocsHub(initialQuery: String = "") {
        _uiState.update { it.copy(showDocsHub = true, docsHubInitialQuery = initialQuery, quickDocEntry = null) }
    }

    fun dismissDocsHub() {
        _uiState.update { it.copy(showDocsHub = false) }
    }

    fun dismissBinaryInspect() {
        _uiState.update { it.copy(binaryInspectFile = null) }
    }

    fun checkForAppUpdates(manual: Boolean = true) {
        val snapshot = _uiState.value
        val currentVersion = snapshot.appVersion
        val repoSlug = snapshot.settings.updateRepoSlug.ifBlank { BuildConfig.DEFAULT_UPDATE_REPO }
        val includePre = snapshot.settings.includePreReleaseUpdates

        viewModelScope.launch {
            if (manual) {
                _uiState.update { it.copy(updateState = UpdateCheckResult.Checking) }
            }
            val result = updateService.checkForUpdates(
                repoSlug = repoSlug,
                currentVersion = currentVersion,
                includePreReleases = includePre
            )
            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _uiState.update {
                        it.copy(
                            updateState = result,
                            showUpdateDialog = it.showUpdateDialog || manual,
                            snackbarMessage = if (!manual) "PySlate ${result.release.version.formattedTag} available · Tap version to update" else it.snackbarMessage
                        )
                    }
                }
                is UpdateCheckResult.UpToDate -> {
                    _uiState.update {
                        it.copy(
                            updateState = result,
                            snackbarMessage = if (manual) "PySlate ${currentVersion.formattedTag} is up to date" else it.snackbarMessage
                        )
                    }
                }
                is UpdateCheckResult.Failed -> {
                    _uiState.update {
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
        if (_uiState.value.updateState is UpdateCheckResult.UpdateAvailable) {
            _uiState.update { it.copy(showUpdateDialog = true) }
        } else {
            checkForAppUpdates(manual = true)
        }
    }

    fun dismissUpdateDialog() {
        _uiState.update { it.copy(showUpdateDialog = false) }
    }

    fun startDirectApkUpdate(context: Context, apkUrl: String, versionTag: String) {
        apkDownloadJob?.cancel()
        apkDownloadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    showUpdateDialog = true,
                    apkInstallState = com.example.update.ApkInstallState.Downloading(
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
                    _uiState.update { cur ->
                        if (cur.apkInstallState is com.example.update.ApkInstallState.Downloading) {
                            cur.copy(
                                apkInstallState = com.example.update.ApkInstallState.Downloading(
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
                    _uiState.update {
                        it.copy(
                            apkInstallState = com.example.update.ApkInstallState.Verifying(
                                versionTag = versionTag,
                                fileSizeBytes = apkFile.length()
                            )
                        )
                    }
                    delay(420L)
                    if (!apkInstaller.isValidApkArchive(apkFile)) {
                        apkFile.delete()
                        _uiState.update {
                            it.copy(
                                apkInstallState = com.example.update.ApkInstallState.Failed(
                                    versionTag = versionTag,
                                    message = "Downloaded file is not a valid Android APK package.",
                                    apkUrl = apkUrl
                                )
                            )
                        }
                        return@launch
                    }

                    proceedWithVerifiedApkInstall(context, versionTag, apkFile)
                },
                onFailure = { err ->
                    if (err is kotlinx.coroutines.CancellationException) throw err
                    _uiState.update {
                        it.copy(
                            apkInstallState = com.example.update.ApkInstallState.Failed(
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

    private suspend fun proceedWithVerifiedApkInstall(
        context: Context,
        versionTag: String,
        apkFile: File
    ) {
        if (!apkInstaller.canRequestPackageInstalls(context)) {
            _uiState.update {
                it.copy(
                    apkInstallState = com.example.update.ApkInstallState.NeedsInstallPermission(
                        versionTag = versionTag,
                        apkFile = apkFile
                    )
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                apkInstallState = com.example.update.ApkInstallState.LaunchingInstaller(
                    versionTag = versionTag,
                    apkFile = apkFile
                )
            )
        }
        delay(320L)
        val launched = apkInstaller.launchApkInstaller(context, apkFile)
        if (launched) {
            _uiState.update {
                it.copy(
                    apkInstallState = com.example.update.ApkInstallState.InstallerOpened(
                        versionTag = versionTag,
                        apkFile = apkFile
                    )
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    apkInstallState = com.example.update.ApkInstallState.Failed(
                        versionTag = versionTag,
                        message = "Android package installer could not be launched on this device.",
                        apkUrl = null
                    )
                )
            }
        }
    }

    fun onUnknownSourcesSettingsReturned(context: Context) {
        val pending = (_uiState.value.apkInstallState as? com.example.update.ApkInstallState.NeedsInstallPermission)
            ?: return
        if (apkInstaller.canRequestPackageInstalls(context)) {
            viewModelScope.launch {
                proceedWithVerifiedApkInstall(context, pending.versionTag, pending.apkFile)
            }
        } else {
            _uiState.update {
                it.copy(
                    snackbarMessage = "Enable 'Allow from this source' to install PySlate ${pending.versionTag}"
                )
            }
        }
    }

    fun retryInstallPendingApk(context: Context) {
        val current = _uiState.value.apkInstallState
        val (tag, file) = when (current) {
            is com.example.update.ApkInstallState.NeedsInstallPermission -> current.versionTag to current.apkFile
            is com.example.update.ApkInstallState.InstallerOpened -> current.versionTag to current.apkFile
            is com.example.update.ApkInstallState.LaunchingInstaller -> current.versionTag to current.apkFile
            else -> return
        }
        viewModelScope.launch {
            proceedWithVerifiedApkInstall(context, tag, file)
        }
    }

    fun cancelApkUpdateDownload() {
        apkDownloadJob?.cancel()
        apkDownloadJob = null
        _uiState.update { it.copy(apkInstallState = com.example.update.ApkInstallState.Idle) }
    }

    fun resetApkInstallState() {
        if (apkDownloadJob?.isActive != true) {
            _uiState.update { it.copy(apkInstallState = com.example.update.ApkInstallState.Idle) }
        }
    }

    fun enqueueApkUpdateDownload(context: Context, apkUrl: String, versionTag: String): Long? {
        return com.example.update.AppUpdateDownloader.enqueueApkDownload(context, apkUrl, versionTag)
    }

    fun createOpenUpdateIntent(rawUrl: String): android.content.Intent? {
        val safeUrl = GitHubUpdateChecker.sanitizeHttpsUrl(rawUrl) ?: return null
        return android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun showInfoSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    val workspacesRoot: File get() = workspaceRepo.workspacesRoot

    fun createShareActiveFileIntent(): android.content.Intent? {
        val tab = _uiState.value.activeTab ?: return null
        val file = File(tab.absolutePath)
        if (!file.exists()) return null
        return runCatching { deviceFileRepo.createExternalOpenIntent(file) }.getOrNull()
    }

    fun openDeviceFile(file: File, forceText: Boolean = false) {
        if (!file.exists()) {
            _uiState.update { it.copy(snackbarMessage = "File not found: ${file.name}") }
            return
        }
        if (file.isDirectory) return
        if (!forceText) {
            val kind = deviceFileRepo.classifyFile(file)
            if (kind == com.example.workspace.DeviceFileKind.IMAGE) {
                _uiState.update { it.copy(previewImageFile = file, showDeviceExplorer = false) }
                return
            }
            if (kind == com.example.workspace.DeviceFileKind.BINARY) {
                _uiState.update { it.copy(binaryInspectFile = file) }
                return
            }
        }
        val existingIdx = _uiState.value.openTabs.indexOfFirst { it.absolutePath == file.absolutePath }
        if (existingIdx != -1) {
            selectTab(existingIdx)
            _uiState.update { it.copy(showDeviceExplorer = false, binaryInspectFile = null) }
            return
        }
        viewModelScope.launch {
            val result = deviceFileRepo.readTextPreview(file)
            result.onSuccess { (text, truncated) ->
                val canWrite = file.canWrite() && !truncated && !forceText
                val tab = EditorTab(
                    id = "device:${file.absolutePath}",
                    name = file.name,
                    relativePath = file.absolutePath,
                    absolutePath = file.absolutePath,
                    content = text,
                    savedContent = text,
                    isReadOnly = !canWrite,
                    isExternalDeviceFile = true
                )
                _uiState.update { state ->
                    val updated = state.openTabs + tab
                    val diags = if (state.settings.realTimeLinting) {
                        PythonDiagnosticsEngine.lintPython(tab.name, tab.content, isExtensionEnabled("ruff-lint"))
                    } else emptyList()
                    val autoImps = if (tab.name.endsWith(".py", true)) {
                        PythonDiagnosticsEngine.detectMissingAutoImports(tab.content)
                    } else emptyList()
                    state.copy(
                        openTabs = updated,
                        activeTabIndex = updated.lastIndex,
                        diagnostics = diags,
                        missingAutoImports = autoImps,
                        showDeviceExplorer = false,
                        binaryInspectFile = null,
                        snackbarMessage = when {
                            truncated -> "Opened ${file.name} (read-only preview: >512 KB)"
                            forceText -> "Opened ${file.name} (text preview)"
                            !file.canWrite() -> "Opened ${file.name} (read-only)"
                            else -> "Opened ${file.absolutePath}"
                        }
                    )
                }
            }.onFailure { e ->
                _uiState.update { it.copy(snackbarMessage = "Cannot open ${file.name}: ${e.message ?: "permission denied"}") }
            }
        }
    }

    fun openExternalUri(uri: Uri, displayNameHint: String? = null) {
        viewModelScope.launch {
            runCatching {
                val scheme = uri.scheme?.lowercase()
                if (scheme == "file") {
                    val path = uri.path ?: throw IllegalArgumentException("Missing file path")
                    val f = File(path)
                    if (f.exists()) {
                        openDeviceFile(f)
                        return@launch
                    }
                }
                val resolvedName = displayNameHint
                    ?: queryUriDisplayName(uri)
                    ?: uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null }
                    ?: "external_script.py"
                val safeName = resolvedName.substringAfterLast('/').ifBlank { "external_script.py" }
                val maxBytes = 2 * 1024 * 1024
                val readResult = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        val baos = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        var truncated = false
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            val toWrite = r.coerceAtMost(maxBytes - total)
                            if (toWrite > 0) {
                                baos.write(buf, 0, toWrite)
                                total += toWrite
                            }
                            if (total >= maxBytes) {
                                truncated = true
                                break
                            }
                        }
                        baos.toByteArray() to truncated
                    } ?: throw IllegalStateException("Unable to read URI")
                }

                val (bytes, truncated) = readResult
                if (bytes.take(4096).any { it == 0.toByte() }) {
                    _uiState.update { it.copy(snackbarMessage = "$safeName appears to be a binary file") }
                    return@launch
                }

                // Save a working copy inside workspace if it's a Python or editable text script, keeping SAF URI if writable
                val textContent = bytes.toString(Charsets.UTF_8)
                val tabId = "uri:${uri}"
                val existingIdx = _uiState.value.openTabs.indexOfFirst { it.id == tabId }
                if (existingIdx != -1) {
                    selectTab(existingIdx)
                    return@launch
                }
                val importsDir = File(workspaceRepo.workspacesRoot, "imported_files").apply { mkdirs() }
                val localCopy = File(importsDir, safeName)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    localCopy.writeText(textContent)
                }

                val tab = EditorTab(
                    id = tabId,
                    name = safeName,
                    relativePath = safeName,
                    absolutePath = localCopy.absolutePath,
                    safUriString = if (scheme == "content" && !truncated) uri.toString() else null,
                    content = textContent,
                    savedContent = textContent,
                    isReadOnly = truncated,
                    isExternalDeviceFile = true
                )
                _uiState.update { state ->
                    val updated = state.openTabs + tab
                    state.copy(
                        openTabs = updated,
                        activeTabIndex = updated.lastIndex,
                        snackbarMessage = if (truncated) "Opened $safeName (2 MB read-only preview)" else "Opened $safeName in PySlate"
                    )
                }
                scheduleTabAnalysis(tab, immediate = true)
            }.onFailure { e ->
                _uiState.update { it.copy(snackbarMessage = "Failed to open external file: ${e.message ?: "unsupported URI"}") }
            }
        }
    }

    fun openSharedCodeText(sharedText: String, subject: String? = null) {
        if (sharedText.isBlank()) return
        val baseName = (subject ?: "shared_snippet")
            .replace(Regex("""[^a-zA-Z0-9_\-.]"""), "_")
            .let { if (it.endsWith(".py")) it else "$it.py" }
        val id = "shared:${System.currentTimeMillis()}"
        val importsDir = File(workspaceRepo.workspacesRoot, "imported_files").apply { mkdirs() }
        val localFile = File(importsDir, baseName)
        localFile.writeText(sharedText)
        val tab = EditorTab(
            id = id,
            name = baseName,
            relativePath = baseName,
            absolutePath = localFile.absolutePath,
            content = sharedText,
            savedContent = sharedText,
            isExternalDeviceFile = true
        )
        _uiState.update { state ->
            val updated = state.openTabs + tab
            state.copy(
                openTabs = updated,
                activeTabIndex = updated.lastIndex,
                snackbarMessage = "Opened shared snippet as $baseName"
            )
        }
    }

    fun handleAppShortcutAction(action: String?) {
        when (action) {
            "com.example.action.NEW_SCRIPT" -> {
                val stamp = SimpleDateFormat("HHmmss", Locale.US).format(Date())
                createNewFile("script_$stamp.py")
            }
            "com.example.action.DEVICE_EXPLORER" -> {
                setShowDeviceExplorer(true)
            }
            "com.example.action.OPEN_REPL" -> {
                selectBottomPaneTab(BottomPaneTab.TERMINAL)
            }
        }
    }

    private fun queryUriDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    fun openFileNode(node: WorkspaceFileNode, targetLine: Int? = null) {
        if (node.isDirectory) return
        val ext = node.name.substringAfterLast('.', "").lowercase()
        if (!node.isSafUri && ext in setOf("png", "jpg", "jpeg", "webp", "bmp")) {
            _uiState.update { it.copy(previewImageFile = File(node.absolutePath)) }
            return
        }
        val existingIdx = _uiState.value.openTabs.indexOfFirst { it.relativePath == node.relativePath }
        if (existingIdx != -1) {
            _uiState.update { state ->
                val tabs = state.openTabs.toMutableList()
                if (targetLine != null) {
                    tabs[existingIdx] = tabs[existingIdx].copy(cursorLine = targetLine, cursorColumn = 1)
                }
                state.copy(openTabs = tabs, activeTabIndex = existingIdx)
            }
            _uiState.value.activeTab?.let { scheduleTabAnalysis(it, immediate = true) }
            return
        }

        viewModelScope.launch {
            val contentRes = runCatching { workspaceRepo.readFile(node) }
            if (contentRes.isFailure) {
                _uiState.update {
                    it.copy(snackbarMessage = "Cannot open ${node.name}: ${contentRes.exceptionOrNull()?.message ?: "read error"}")
                }
                return@launch
            }
            val content = contentRes.getOrThrow()
            val tab = EditorTab(
                id = node.relativePath,
                name = node.name,
                relativePath = node.relativePath,
                absolutePath = node.absolutePath,
                safUriString = node.safUriString,
                content = content,
                savedContent = content,
                cursorLine = targetLine ?: 1
            )
            _uiState.update { state ->
                val updated = state.openTabs + tab
                state.copy(
                    openTabs = updated,
                    activeTabIndex = updated.lastIndex
                )
            }
            scheduleTabAnalysis(tab, immediate = true)
        }
    }

    fun dismissImagePreview() {
        _uiState.update { it.copy(previewImageFile = null) }
    }

    fun selectTab(index: Int) {
        var selectedTab: EditorTab? = null
        _uiState.update { state ->
            if (index !in state.openTabs.indices) return@update state
            selectedTab = state.openTabs[index]
            state.copy(activeTabIndex = index)
        }
        selectedTab?.let { scheduleTabAnalysis(it, immediate = true) }
    }

    fun closeTab(index: Int) {
        var nextTab: EditorTab? = null
        _uiState.update { state ->
            if (index !in state.openTabs.indices) return@update state
            val updated = state.openTabs.toMutableList().apply { removeAt(index) }
            val nextIdx = (index.coerceAtMost(updated.lastIndex)).coerceAtLeast(0)
            nextTab = updated.getOrNull(nextIdx)
            state.copy(
                openTabs = updated,
                activeTabIndex = nextIdx,
                diagnostics = if (nextTab == null) emptyList() else state.diagnostics,
                missingAutoImports = if (nextTab == null) emptyList() else state.missingAutoImports
            )
        }
        nextTab?.let { scheduleTabAnalysis(it, immediate = true) }
    }

    private fun scheduleTabAnalysis(tab: EditorTab, immediate: Boolean) {
        val state = _uiState.value
        val realTimeLinting = state.settings.realTimeLinting
        val ruffEnabled = isExtensionEnabled("ruff-lint")
        val targetTabId = tab.id
        val targetPath = tab.relativePath
        val targetName = tab.name
        val snapshotContent = tab.content

        lintJob?.cancel()
        lintJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            if (!immediate) {
                delay(240L)
            }
            val diags = if (realTimeLinting) {
                PythonDiagnosticsEngine.lintPython(targetPath, snapshotContent, ruffEnabled)
            } else emptyList()
            val autoImps = if (targetName.endsWith(".py", ignoreCase = true)) {
                PythonDiagnosticsEngine.detectMissingAutoImports(snapshotContent)
            } else emptyList()
            val docSymbols = if (targetName.endsWith(".py", ignoreCase = true)) {
                com.example.editor.PythonCompletionEngine.parseDocumentSymbols(snapshotContent)
            } else emptyList()

            _uiState.update { cur ->
                val active = cur.activeTab
                if (active == null || active.id != targetTabId || active.content != snapshotContent) {
                    cur
                } else {
                    cur.copy(
                        diagnostics = diags,
                        missingAutoImports = autoImps,
                        activeDocumentSymbols = docSymbols
                    )
                }
            }
        }
    }

    fun onActiveContentChanged(newContent: String) {
        val state = _uiState.value
        val idx = state.activeTabIndex
        val tab = state.openTabs.getOrNull(idx) ?: return
        if (tab.isReadOnly || tab.content == newContent) return

        val updatedTab = tab.copy(content = newContent)
        val updatedTabs = state.openTabs.toMutableList()
        updatedTabs[idx] = updatedTab
        _uiState.update { it.copy(openTabs = updatedTabs) }
        scheduleTabAnalysis(updatedTab, immediate = false)

        if (state.settings.autoSaveEnabled && !tab.isReadOnly) {
            autoSaveJob?.cancel()
            autoSaveJob = viewModelScope.launch {
                kotlinx.coroutines.delay(900L)
                runCatching {
                    workspaceRepo.writeFile(tab.absolutePath, tab.safUriString, newContent)
                }.onSuccess {
                    _uiState.update { cur ->
                        val currentTabs = cur.openTabs.toMutableList()
                        val matchIdx = currentTabs.indexOfFirst { it.id == tab.id }
                        if (matchIdx != -1 && currentTabs[matchIdx].content == newContent) {
                            currentTabs[matchIdx] = currentTabs[matchIdx].copy(savedContent = newContent)
                        }
                        cur.copy(openTabs = currentTabs)
                    }
                }
            }
        }
    }

    fun onCursorMoved(line: Int, column: Int) {
        val state = _uiState.value
        val idx = state.activeTabIndex
        val tab = state.openTabs.getOrNull(idx) ?: return
        if (tab.cursorLine == line && tab.cursorColumn == column) return
        val updatedTabs = state.openTabs.toMutableList()
        updatedTabs[idx] = tab.copy(cursorLine = line, cursorColumn = column)
        _uiState.update { it.copy(openTabs = updatedTabs) }
    }

    fun toggleBreakpoint(line: Int) {
        val state = _uiState.value
        val idx = state.activeTabIndex
        val tab = state.openTabs.getOrNull(idx) ?: return
        val nextBps = if (line in tab.breakpoints) tab.breakpoints - line else tab.breakpoints + line
        val updatedTabs = state.openTabs.toMutableList()
        updatedTabs[idx] = tab.copy(breakpoints = nextBps)
        debugController.breakpoints = nextBps
        _uiState.update { it.copy(openTabs = updatedTabs) }
    }

    fun saveActiveFile(onComplete: (() -> Unit)? = null) {
        val state = _uiState.value
        val idx = state.activeTabIndex
        val tab = state.openTabs.getOrNull(idx) ?: run {
            _uiState.update { it.copy(snackbarMessage = "Open a file first") }
            return
        }
        if (tab.isReadOnly) {
            _uiState.update { it.copy(snackbarMessage = "${tab.name} is read-only") }
            return
        }
        viewModelScope.launch {
            var contentToSave = tab.content
            if (state.settings.formatOnSave && isExtensionEnabled("black-fmt") && tab.name.endsWith(".py")) {
                contentToSave = PythonDiagnosticsEngine.formatPythonCode(contentToSave, state.settings.tabWidth)
            }
            if (tab.name.endsWith(".py")) {
                val enabledIds = state.extensions.filter { it.enabled }.map { it.id }.toSet()
                contentToSave = extensionManager.applyEnabledPreSaveHooks(enabledIds, tab.relativePath, contentToSave)
            }
            val writeRes = runCatching {
                workspaceRepo.writeFile(tab.absolutePath, tab.safUriString, contentToSave)
            }
            if (writeRes.isFailure) {
                _uiState.update {
                    it.copy(snackbarMessage = "Could not save ${tab.name}: ${writeRes.exceptionOrNull()?.message ?: "permission denied"}")
                }
                return@launch
            }
            _uiState.update { cur ->
                val tabs = cur.openTabs.toMutableList()
                if (idx in tabs.indices) {
                    tabs[idx] = tabs[idx].copy(content = contentToSave, savedContent = contentToSave)
                }
                cur.copy(openTabs = tabs, snackbarMessage = "Saved ${tab.name}")
            }
            if (!tab.isExternalDeviceFile) {
                refreshGitStatus()
            }
            triggerAutoCheckpoint(tab.copy(content = contentToSave))
            refreshDocumentSymbols()
            onComplete?.invoke()
        }
    }

    fun formatActiveFile() {
        val state = _uiState.value
        val tab = state.activeTab ?: run {
            _uiState.update { it.copy(snackbarMessage = "Open a file to format") }
            return
        }
        if (tab.isReadOnly) {
            _uiState.update { it.copy(snackbarMessage = "${tab.name} is read-only") }
            return
        }
        val formatted = PythonDiagnosticsEngine.formatPythonCode(tab.content, state.settings.tabWidth)
        onActiveContentChanged(formatted)
        _uiState.update { it.copy(snackbarMessage = "Formatted ${tab.name} (PEP 8)") }
    }

    fun autoAddMissingImports() {
        val tab = _uiState.value.activeTab ?: run {
            _uiState.update { it.copy(snackbarMessage = "Open a Python file first") }
            return
        }
        if (tab.isReadOnly) return
        val (updated, added) = PythonDiagnosticsEngine.applyAutoImports(tab.content)
        if (added.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "All detected stdlib imports are already present") }
        } else {
            onActiveContentChanged(updated)
            _uiState.update { it.copy(snackbarMessage = "Added: ${added.joinToString(", ") { "import $it" }}") }
        }
    }

    fun refreshWorkspaceFiles() {
        val state = _uiState.value
        val dir = state.activeProjectDir ?: return
        if (state.isSafWorkspace) return
        viewModelScope.launch {
            val tree = workspaceRepo.buildLocalTree(dir)
            _uiState.update { it.copy(fileTree = tree, snackbarMessage = "Refreshed workspace files") }
        }
    }

    fun createFileFromTemplate(templateId: String) {
        val state = _uiState.value
        if (state.isSafWorkspace) {
            _uiState.update { it.copy(snackbarMessage = "Templates are supported in local workspaces") }
            return
        }
        val dir = state.activeProjectDir ?: return
        if (templateId == "pygame_boids") {
            viewModelScope.launch {
                val (node, _) = workspaceRepo.createPygameBoidsStarter(dir)
                val tree = workspaceRepo.buildLocalTree(dir)
                val summaries = workspaceRepo.listProjectSummaries()
                _uiState.update {
                    it.copy(
                        fileTree = tree,
                        projectSummaries = summaries,
                        localProjects = summaries.map { s -> s.name },
                        snackbarMessage = "Created Pygame Boids demo + textures/ assets"
                    )
                }
                openFileNode(node)
                refreshGitStatus()
            }
            return
        }
        val (baseName, code) = when (templateId) {
            "pygame_demo" -> "pygame_bounce.py" to """
                |import pygame
                |import random
                |
                |pygame.init()
                |WIDTH, HEIGHT = 480, 640
                |screen = pygame.display.set_mode((WIDTH, HEIGHT))
                |pygame.display.set_caption("PySlate Pygame Bounce")
                |clock = pygame.time.Clock()
                |font = pygame.font.SysFont("sans", 24, bold=True)
                |
                |ball = pygame.Rect(215, 180, 36, 36)
                |vx, vy = 5, 6
                |paddle = pygame.Rect(170, 560, 140, 18)
                |score = 0
                |running = True
                |
                |while running:
                |    for event in pygame.event.get():
                |        if event.type == pygame.QUIT:
                |            running = False
                |        elif event.type == pygame.MOUSEMOTION or event.type == pygame.MOUSEBUTTONDOWN:
                |            mx, my = event.pos
                |            paddle.centerx = mx
                |            paddle.clamp_ip(pygame.Rect(0, 0, WIDTH, HEIGHT))
                |
                |    keys = pygame.key.get_pressed()
                |    if keys[pygame.K_LEFT]:
                |        paddle.x -= 8
                |    if keys[pygame.K_RIGHT]:
                |        paddle.x += 8
                |    paddle.clamp_ip(pygame.Rect(0, 0, WIDTH, HEIGHT))
                |
                |    ball.x += vx
                |    ball.y += vy
                |    if ball.left <= 0 or ball.right >= WIDTH:
                |        vx = -vx
                |    if ball.top <= 0:
                |        vy = -vy
                |    if ball.colliderect(paddle) and vy > 0:
                |        vy = -vy
                |        score += 1
                |    if ball.bottom >= HEIGHT:
                |        ball.x, ball.y = random.randint(60, 400), 120
                |        score = 0
                |
                |    screen.fill((14, 16, 22))
                |    pygame.draw.circle(screen, (96, 165, 250), (ball.centerx, ball.centery), 18)
                |    pygame.draw.rect(screen, (52, 211, 153), paddle, border_radius=8)
                |    label = font.render(f"Score: {score}", True, (240, 244, 248))
                |    screen.blit(label, (16, 16))
                |    pygame.display.flip()
                |    clock.tick(60)
                |
                |pygame.quit()
                |
            """.trimMargin()
            "pillow_art" -> "generate_poster.py" to """
                |from PIL import Image, ImageDraw
                |
                |img = Image.new("RGB", (600, 400), (18, 22, 30))
                |draw = ImageDraw.Draw(img)
                |draw.rectangle([28, 28, 572, 372], outline=(96, 165, 250), width=4)
                |draw.ellipse([180, 90, 420, 310], fill=(37, 99, 235), outline=(147, 197, 253), width=3)
                |draw.text((210, 185), "PySlate Art", fill=(255, 255, 255))
                |img.save("generated_poster.png")
                |print("Saved generated_poster.png — open it in Files!")
                |
            """.trimMargin()
            else -> "csv_export.py" to """
                |import csv
                |from pathlib import Path
                |
                |out = Path("output/report.csv")
                |out.parent.mkdir(parents=True)
                |with open(str(out), "w") as f:
                |    w = csv.writer(f)
                |    w.writerow(["module", "status", "score"])
                |    w.writerow(["core", "ok", 98])
                |    w.writerow(["runtime", "ok", 100])
                |
                |print("Generated:", out)
                |print(out.read_text())
                |
            """.trimMargin()
        }

        viewModelScope.launch {
            var candidate = baseName
            var idx = 1
            while (File(dir, candidate).exists()) {
                val stem = baseName.substringBeforeLast('.')
                val ext = baseName.substringAfterLast('.')
                candidate = "${stem}_${idx++}.$ext"
            }
            val node = workspaceRepo.createLocalFile(dir, candidate, code)
            val tree = workspaceRepo.buildLocalTree(dir)
            _uiState.update { it.copy(fileTree = tree, snackbarMessage = "Created template $candidate") }
            openFileNode(node)
            refreshGitStatus()
        }
    }

    fun inspectSymbolDocs(symbol: String) {
        val clean = symbol.trim()
        if (clean.isEmpty()) {
            openDocsHub("")
            return
        }
        val source = _uiState.value.activeTab?.content ?: ""
        val doc = PythonDiagnosticsEngine.getSymbolDocumentation(clean, source)
        if (doc != null) {
            _uiState.update { it.copy(quickDocEntry = doc) }
        } else {
            openDocsHub(clean)
        }
    }

    fun dismissQuickDoc() {
        _uiState.update { it.copy(quickDocEntry = null) }
    }

    fun createNewFile(relativePath: String) {
        val clean = relativePath.trim().trimStart('/')
        if (clean.isBlank()) {
            _uiState.update { it.copy(snackbarMessage = "Enter a valid file name") }
            return
        }
        val state = _uiState.value
        if (state.isSafWorkspace) {
            _uiState.update { it.copy(snackbarMessage = "Create files inside local workspaces or pick a subfolder") }
            return
        }
        val dir = state.activeProjectDir ?: return
        viewModelScope.launch {
            runCatching {
                val initial = if (clean.endsWith(".py")) "\"\"\"${clean.substringAfterLast('/')}\"\"\"\n\n" else ""
                val node = workspaceRepo.createLocalFile(dir, clean, initial)
                val tree = workspaceRepo.buildLocalTree(dir)
                node to tree
            }.onSuccess { (node, tree) ->
                _uiState.update { it.copy(fileTree = tree, snackbarMessage = "Created ${node.name}") }
                openFileNode(node)
                refreshGitStatus()
            }.onFailure { e ->
                _uiState.update { it.copy(snackbarMessage = "Could not create file: ${e.message ?: "error"}") }
            }
        }
    }

    fun createNewFolder(relativePath: String) {
        val clean = relativePath.trim().trimStart('/')
        if (clean.isBlank()) {
            _uiState.update { it.copy(snackbarMessage = "Enter a valid folder name") }
            return
        }
        val dir = _uiState.value.activeProjectDir ?: return
        viewModelScope.launch {
            runCatching {
                workspaceRepo.createLocalFolder(dir, clean)
                workspaceRepo.buildLocalTree(dir)
            }.onSuccess { tree ->
                _uiState.update { it.copy(fileTree = tree) }
            }.onFailure { e ->
                _uiState.update { it.copy(snackbarMessage = "Could not create folder: ${e.message ?: "error"}") }
            }
        }
    }

    fun renameFile(node: WorkspaceFileNode, newName: String) {
        val dir = _uiState.value.activeProjectDir ?: return
        if (node.isSafUri) return
        viewModelScope.launch {
            runCatching {
                workspaceRepo.renameLocalFile(dir, node.absolutePath, newName)
            }.onSuccess { renamed ->
                if (renamed != null) {
                    val tree = workspaceRepo.buildLocalTree(dir)
                    _uiState.update { cur ->
                        val tabs = cur.openTabs.map { tab ->
                            if (tab.absolutePath == node.absolutePath) {
                                tab.copy(
                                    id = renamed.relativePath,
                                    name = renamed.name,
                                    relativePath = renamed.relativePath,
                                    absolutePath = renamed.absolutePath
                                )
                            } else tab
                        }
                        cur.copy(fileTree = tree, openTabs = tabs, snackbarMessage = "Renamed to ${renamed.name}")
                    }
                    refreshGitStatus()
                }
            }.onFailure { e ->
                _uiState.update { it.copy(snackbarMessage = "Rename failed: ${e.message ?: "error"}") }
            }
        }
    }

    fun deleteFile(node: WorkspaceFileNode) {
        val dir = _uiState.value.activeProjectDir ?: return
        if (node.isSafUri) return
        viewModelScope.launch {
            runCatching {
                workspaceRepo.deleteLocalFile(node.absolutePath)
            }.onSuccess { deleted ->
                if (deleted) {
                    val tree = workspaceRepo.buildLocalTree(dir)
                    _uiState.update { cur ->
                        val tabs = cur.openTabs.filterNot { it.absolutePath == node.absolutePath }
                        cur.copy(
                            fileTree = tree,
                            openTabs = tabs,
                            activeTabIndex = cur.activeTabIndex.coerceAtMost((tabs.lastIndex).coerceAtLeast(0)),
                            snackbarMessage = "Deleted ${node.name}"
                        )
                    }
                    refreshGitStatus()
                }
            }.onFailure { e ->
                _uiState.update { it.copy(snackbarMessage = "Delete failed: ${e.message ?: "error"}") }
            }
        }
    }

    fun switchOrCreateProject(name: String) {
        viewModelScope.launch {
            runCatching {
                val dir = workspaceRepo.createLocalProject(name)
                switchToProjectDir(dir, "Switched to ${dir.name}")
            }.onFailure { e ->
                _uiState.update { it.copy(snackbarMessage = "Could not switch project: ${e.message ?: "error"}") }
            }
        }
    }

    private suspend fun switchToProjectDir(
        dir: File,
        bannerMessage: String,
        preferredEntry: WorkspaceFileNode? = null
    ) {
        val summaries = workspaceRepo.listProjectSummaries()
        val projects = summaries.map { it.name }
        val tree = workspaceRepo.buildLocalTree(dir)
        val git = gitManager.loadState(dir)
        _uiState.update {
            it.copy(
                localProjects = projects,
                projectSummaries = summaries,
                activeProjectName = dir.name,
                activeProjectDir = dir,
                isSafWorkspace = false,
                safTreeUriString = null,
                fileTree = tree,
                openTabs = emptyList(),
                activeTabIndex = 0,
                gitState = git,
                snackbarMessage = bannerMessage
            )
        }
        val entry = preferredEntry ?: pickTreeEntryNode(tree)
        entry?.let { openFileNode(it) }
        resetReplInterpreter(dir, _uiState.value.activeEnv?.packages?.map { it.name }?.toSet() ?: emptySet())
    }

    private fun pickTreeEntryNode(nodes: List<WorkspaceFileNode>): WorkspaceFileNode? {
        val allFiles = mutableListOf<WorkspaceFileNode>()
        fun collect(list: List<WorkspaceFileNode>) {
            for (n in list) {
                if (n.isDirectory) collect(n.children) else allFiles.add(n)
            }
        }
        collect(nodes)
        return allFiles.firstOrNull { it.relativePath == "main.py" }
            ?: allFiles.firstOrNull { it.relativePath == "app.py" }
            ?: allFiles.firstOrNull { it.name.endsWith(".py", ignoreCase = true) }
            ?: allFiles.firstOrNull()
    }

    fun renameProject(oldName: String, newName: String) {
        viewModelScope.launch {
            val renamedDir = workspaceRepo.renameLocalProject(oldName, newName)
            if (renamedDir == null) {
                _uiState.update { it.copy(snackbarMessage = "Could not rename project (name empty or already exists)") }
                return@launch
            }
            val summaries = workspaceRepo.listProjectSummaries()
            val wasActive = _uiState.value.activeProjectName == oldName && !_uiState.value.isSafWorkspace
            if (wasActive) {
                switchToProjectDir(renamedDir, "Renamed project to ${renamedDir.name}")
            } else {
                _uiState.update {
                    it.copy(
                        localProjects = summaries.map { s -> s.name },
                        projectSummaries = summaries,
                        snackbarMessage = "Renamed $oldName to ${renamedDir.name}"
                    )
                }
            }
        }
    }

    fun deleteProject(name: String) {
        viewModelScope.launch {
            val deleted = workspaceRepo.deleteLocalProject(name)
            if (!deleted) {
                _uiState.update { it.copy(snackbarMessage = "Cannot delete the only remaining workspace") }
                return@launch
            }
            val summaries = workspaceRepo.listProjectSummaries()
            val wasActive = _uiState.value.activeProjectName == name && !_uiState.value.isSafWorkspace
            if (wasActive) {
                val nextDir = summaries.firstOrNull()?.let { File(it.path) } ?: workspaceRepo.ensureStarterProject()
                switchToProjectDir(nextDir, "Deleted $name · switched to ${nextDir.name}")
            } else {
                _uiState.update {
                    it.copy(
                        localProjects = summaries.map { s -> s.name },
                        projectSummaries = summaries,
                        snackbarMessage = "Deleted workspace $name"
                    )
                }
            }
        }
    }

    fun importSafFiles(uris: List<Uri>, targetRelativeDir: String = "") {
        if (uris.isEmpty()) return
        val state = _uiState.value
        val dir = state.activeProjectDir ?: return
        if (state.isSafWorkspace) {
            _uiState.update { it.copy(snackbarMessage = "Switch to a local workspace to import files into it") }
            return
        }
        viewModelScope.launch {
            runCatching {
                workspaceRepo.importSafDocuments(dir, uris, targetRelativeDir)
            }.onSuccess { result ->
                refreshAfterImport(dir, result, "files")
            }.onFailure { e ->
                _uiState.update { it.copy(snackbarMessage = "Import failed: ${e.message ?: "unreadable files"}") }
            }
        }
    }

    fun importSafFolder(treeUri: Uri, targetRelativeDir: String = "") {
        val state = _uiState.value
        val dir = state.activeProjectDir ?: return
        if (state.isSafWorkspace) {
            _uiState.update { it.copy(snackbarMessage = "Switch to a local workspace to import folders into it") }
            return
        }
        viewModelScope.launch {
            runCatching {
                workspaceRepo.importSafFolder(dir, treeUri, targetRelativeDir, preserveRootFolderName = true)
            }.onSuccess { result ->
                refreshAfterImport(dir, result, "folder")
            }.onFailure { e ->
                _uiState.update { it.copy(snackbarMessage = "Folder import failed: ${e.message ?: "permission error"}") }
            }
        }
    }

    fun importSafFolderAsProject(treeUri: Uri) {
        viewModelScope.launch {
            runCatching {
                workspaceRepo.importSafFolderAsNewProject(treeUri)
            }.onSuccess { (projectDir, result) ->
                val warnNote = if (result.warnings.isNotEmpty()) " (${result.warnings.size} skipped)" else ""
                switchToProjectDir(
                    dir = projectDir,
                    bannerMessage = "Imported project '${projectDir.name}' (${result.importedFiles} files)$warnNote",
                    preferredEntry = result.firstEntryFile
                )
            }.onFailure { e ->
                _uiState.update { it.copy(snackbarMessage = "Project import failed: ${e.message ?: "error"}") }
            }
        }
    }

    fun importSafZip(zipUri: Uri, asNewProject: Boolean, targetRelativeDir: String = "") {
        val state = _uiState.value
        if (!asNewProject && state.isSafWorkspace) {
            _uiState.update { it.copy(snackbarMessage = "Switch to a local workspace or import ZIP as a new project") }
            return
        }
        viewModelScope.launch {
            runCatching {
                workspaceRepo.importZipUri(
                    targetDir = if (asNewProject) null else state.activeProjectDir,
                    zipUri = zipUri,
                    asNewProject = asNewProject,
                    targetSubdir = targetRelativeDir
                )
            }.onSuccess { (projectDir, result) ->
                if (asNewProject) {
                    switchToProjectDir(
                        dir = projectDir,
                        bannerMessage = "Imported ZIP '${projectDir.name}' (${result.importedFiles} files)",
                        preferredEntry = result.firstEntryFile
                    )
                } else {
                    refreshAfterImport(projectDir, result, "ZIP")
                }
            }.onFailure { e ->
                _uiState.update { it.copy(snackbarMessage = "ZIP import failed: ${e.message ?: "invalid archive"}") }
            }
        }
    }

    fun importDeviceFileOrFolder(source: File, asNewProject: Boolean = false, targetRelativeDir: String = "") {
        val state = _uiState.value
        if (!asNewProject && state.isSafWorkspace) {
            _uiState.update { it.copy(snackbarMessage = "Switch to a local workspace or import as a new project") }
            return
        }
        viewModelScope.launch {
            if (asNewProject && source.isDirectory) {
                runCatching {
                    workspaceRepo.importDeviceDirectoryAsNewProject(source)
                }.onSuccess { (projectDir, result) ->
                    _uiState.update { it.copy(showDeviceExplorer = false) }
                    switchToProjectDir(
                        dir = projectDir,
                        bannerMessage = "Imported '${projectDir.name}' (${result.importedFiles} files)",
                        preferredEntry = result.firstEntryFile
                    )
                }.onFailure { e ->
                    _uiState.update { it.copy(snackbarMessage = "Import failed: ${e.message ?: "error"}") }
                }
            } else {
                val dir = state.activeProjectDir ?: return@launch
                runCatching {
                    workspaceRepo.importDeviceEntry(dir, source, targetRelativeDir, preserveFolderName = true)
                }.onSuccess { result ->
                    refreshAfterImport(dir, result, if (source.isDirectory) "folder" else source.name)
                }.onFailure { e ->
                    _uiState.update { it.copy(snackbarMessage = "Import failed: ${e.message ?: "permission denied"}") }
                }
            }
        }
    }

    private suspend fun refreshAfterImport(dir: File, result: ImportResult, label: String) {
        val tree = workspaceRepo.buildLocalTree(dir)
        val summaries = workspaceRepo.listProjectSummaries()
        val msg = buildString {
            append("Imported ${result.importedFiles} file(s)")
            if (result.createdFolders > 0) append(" & ${result.createdFolders} folder(s)")
            append(" ($label)")
            if (result.warnings.isNotEmpty()) append(" · ${result.warnings.size} warning(s)")
        }
        _uiState.update {
            it.copy(
                fileTree = tree,
                projectSummaries = summaries,
                localProjects = summaries.map { s -> s.name },
                snackbarMessage = msg
            )
        }
        result.firstEntryFile?.let { entry ->
            val ext = entry.name.substringAfterLast('.', "").lowercase()
            if (ext !in setOf("png", "jpg", "jpeg", "webp", "bmp", "gif")) {
                openFileNode(entry)
            }
        }
        refreshGitStatus()
    }

    fun runFileNode(node: WorkspaceFileNode) {
        if (node.isDirectory) return
        viewModelScope.launch {
            val existingIdx = _uiState.value.openTabs.indexOfFirst { it.relativePath == node.relativePath }
            if (existingIdx != -1) {
                selectTab(existingIdx)
            } else {
                val contentRes = runCatching { workspaceRepo.readFile(node) }
                if (contentRes.isFailure) {
                    _uiState.update {
                        it.copy(snackbarMessage = "Cannot run ${node.name}: ${contentRes.exceptionOrNull()?.message ?: "read error"}")
                    }
                    return@launch
                }
                val content = contentRes.getOrThrow()
                val tab = EditorTab(
                    id = node.relativePath,
                    name = node.name,
                    relativePath = node.relativePath,
                    absolutePath = node.absolutePath,
                    safUriString = node.safUriString,
                    content = content,
                    savedContent = content
                )
                _uiState.update { state ->
                    val updated = state.openTabs + tab
                    state.copy(
                        openTabs = updated,
                        activeTabIndex = updated.lastIndex
                    )
                }
                scheduleTabAnalysis(tab, immediate = true)
            }
            runActiveScript(debug = false, background = false)
        }
    }

    fun openSafFolder(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val nodes = workspaceRepo.listSafTree(uri)
                settingsStore.saveSafTreeUri(uri.toString())
                nodes
            }.onSuccess { nodes ->
                _uiState.update {
                    it.copy(
                        isSafWorkspace = true,
                        safTreeUriString = uri.toString(),
                        activeProjectName = uri.lastPathSegment?.substringAfterLast(':') ?: "External SAF",
                        fileTree = nodes,
                        openTabs = emptyList(),
                        activeTabIndex = 0,
                        snackbarMessage = "Opened external SAF workspace"
                    )
                }
                nodes.firstOrNull { !it.isDirectory }?.let { openFileNode(it) }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(snackbarMessage = "Unable to open external folder: ${e.message ?: "permission denied"}")
                }
            }
        }
    }

    fun runActiveScript(debug: Boolean = false, background: Boolean = false) {
        val state = _uiState.value
        val tab = state.activeTab ?: run {
            _uiState.update { it.copy(snackbarMessage = "Open a Python file to run") }
            return
        }
        viewModelScope.launch {
            // Save first if editable
            if (!tab.isReadOnly) {
                runCatching { workspaceRepo.writeFile(tab.absolutePath, tab.safUriString, tab.content) }
                triggerAutoCheckpoint(tab)
            }
            val execWorkDir = if (tab.isExternalDeviceFile) {
                File(tab.absolutePath).parentFile ?: state.activeProjectDir
            } else {
                state.activeProjectDir
            }
            val envPkgs = state.activeEnv?.packages ?: emptyList()
            val missing = ImportResolver.findMissingImports(tab.content, execWorkDir, envPkgs)
            if (missing.isNotEmpty()) {
                if (state.settings.autoInstallMissingImports) {
                    installMissingImports(missing) {
                        executeResolvedScript(tab, debug, background)
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            missingImportPrompt = MissingImportPrompt(
                                scriptPath = tab.relativePath,
                                missingImports = missing,
                                runAsDebug = debug,
                                runInBackground = background
                            )
                        )
                    }
                }
            } else {
                executeResolvedScript(tab, debug, background)
            }
        }
    }

    fun confirmInstallMissingImports(prompt: MissingImportPrompt) {
        _uiState.update { it.copy(missingImportPrompt = null) }
        val tab = _uiState.value.activeTab ?: return
        viewModelScope.launch {
            installMissingImports(prompt.missingImports) {
                executeResolvedScript(tab, prompt.runAsDebug, prompt.runInBackground)
            }
        }
    }

    fun skipMissingImportsAndRun(prompt: MissingImportPrompt) {
        _uiState.update { it.copy(missingImportPrompt = null) }
        val tab = _uiState.value.activeTab ?: return
        executeResolvedScript(tab, prompt.runAsDebug, prompt.runInBackground)
    }

    fun dismissMissingImportPrompt() {
        _uiState.update { it.copy(missingImportPrompt = null) }
    }

    private suspend fun installMissingImports(missing: List<MissingImportInfo>, onDone: () -> Unit) {
        refreshConnectivity()
        if (!_uiState.value.isOnline) {
            appendTerminal("Auto-install blocked: Device is offline. Running script with existing packages.", isError = true)
            _uiState.update { it.copy(snackbarMessage = "Offline: Could not download missing packages") }
            onDone()
            return
        }
        val envId = _uiState.value.activeEnvId
        val spDir = runtimeManager.sitePackagesDir(envId)
        for (item in missing) {
            appendTerminal("pip install ${item.pypiPackage} (${item.note})...", isSystemInfo = true)
            val pkg = ImportResolver.fetchPypiPackageDetails(item.pypiPackage, spDir)
            if (pkg == null) {
                appendTerminal("ERROR: Failed to download '${item.pypiPackage}' from PyPI.", isError = true)
                continue
            }
            val updatedEnvs = runtimeManager.installPackage(envId, pkg)
            _uiState.update { it.copy(environments = updatedEnvs) }
            appendTerminal("Installed ${pkg.name}==${pkg.version}", isSystemInfo = true)
        }
        onDone()
    }

    private fun snapshotWorkspaceFiles(root: File?): Map<String, Long> {
        if (root == null || !root.exists()) return emptyMap()
        return root.walkTopDown()
            .filter { f ->
                val rel = f.relativeTo(root).path
                f.isFile && !rel.startsWith(".git") && !rel.contains("__pycache__") && !rel.startsWith(".venv") && !rel.startsWith("venv")
            }
            .associate { it.relativeTo(root).path.replace('\\', '/') to it.lastModified() }
    }

    private suspend fun syncFilesAfterExecution(dir: File?, beforeSnapshot: Map<String, Long>) {
        if (dir == null || _uiState.value.isSafWorkspace) return
        val afterSnapshot = snapshotWorkspaceFiles(dir)
        val createdOrUpdated = afterSnapshot.filter { (path, mtime) ->
            val prev = beforeSnapshot[path]
            prev == null || mtime > prev
        }.keys.sorted()

        val tree = workspaceRepo.buildLocalTree(dir)
        _uiState.update { cur ->
            val refreshedTabs = cur.openTabs.map { tab ->
                if (tab.relativePath in createdOrUpdated && !tab.isDirty) {
                    val file = File(tab.absolutePath)
                    if (file.exists() && file.isFile) {
                        val ext = file.extension.lowercase()
                        if (ext !in setOf("png", "jpg", "jpeg", "webp", "bmp")) {
                            val updatedText = runCatching { file.readText() }.getOrDefault(tab.content)
                            tab.copy(content = updatedText, savedContent = updatedText)
                        } else tab
                    } else tab
                } else tab
            }
            cur.copy(
                fileTree = tree,
                openTabs = refreshedTabs,
                snackbarMessage = if (createdOrUpdated.isNotEmpty()) {
                    "Generated/updated: ${createdOrUpdated.take(2).joinToString(", ")}"
                } else cur.snackbarMessage
            )
        }
        if (createdOrUpdated.isNotEmpty()) {
            appendTerminal("Workspace output: ${createdOrUpdated.joinToString(", ")}", isSystemInfo = true)
        }
        refreshGitStatus()
    }

    private fun executeResolvedScript(tab: EditorTab, debug: Boolean, background: Boolean) {
        val state = _uiState.value
        val execWorkDir = if (tab.isExternalDeviceFile) {
            File(tab.absolutePath).parentFile ?: state.activeProjectDir
        } else {
            state.activeProjectDir
        }
        if (background) {
            PythonRunnerService.startScript(
                context = appContext,
                scriptName = tab.name,
                scriptContent = tab.content,
                workspacePath = execWorkDir?.absolutePath,
                maxRate = state.settings.watchdogMaxOutputLinesPerSec
            )
            appendTerminal("[Background] Dispatched ${tab.name} to Foreground Service", isSystemInfo = true)
            _uiState.update { it.copy(bottomPaneTab = BottomPaneTab.TERMINAL, isBottomPaneExpanded = true) }
            return
        }

        activeRunJob?.cancel()
        pygameSession.reset()
        val bps = tab.breakpoints
        debugController.reset(debugMode = debug, initialBreakpoints = bps)
        val pkgSet = state.activeEnv?.packages?.map { it.name }?.toSet() ?: emptySet()
        val spDir = runtimeManager.sitePackagesDir(state.activeEnvId)
        val beforeSnapshot = snapshotWorkspaceFiles(state.activeProjectDir)

        activeRunJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScriptRunning = true,
                    bottomPaneTab = if (debug) BottomPaneTab.DEBUGGER else BottomPaneTab.TERMINAL,
                    isBottomPaneExpanded = true,
                    debuggerState = if (debug) DebuggerState(runState = DebugRunState.RUNNING) else DebuggerState()
                )
            }
            appendTerminal("$ python3 ${tab.name}" + if (debug) " [debug]" else "", isSystemInfo = true)

            val nativeRan = if (!debug && !state.isSafWorkspace) {
                runtimeManager.runNativeProcessIfAvailable(File(tab.absolutePath)) { line, isErr ->
                    appendTerminal(line, isError = isErr)
                }
            } else false

            if (!nativeRan) {
                val interpreter = PythonInterpreter(
                    workspaceDir = execWorkDir,
                    installedPackages = pkgSet,
                    onPrint = { line, isErr -> appendTerminal(line, isError = isErr) },
                    controller = debugController,
                    onPaused = { snapshot ->
                        _uiState.update { cur ->
                            cur.copy(
                                bottomPaneTab = BottomPaneTab.DEBUGGER,
                                isBottomPaneExpanded = true,
                                debuggerState = cur.debuggerState.copy(
                                    runState = DebugRunState.PAUSED,
                                    pausedFilePath = snapshot.fileName,
                                    pausedLine = snapshot.lineNumber,
                                    callStack = snapshot.callStack,
                                    locals = snapshot.locals,
                                    globals = snapshot.globals
                                )
                            )
                        }
                    },
                    pygameSession = pygameSession,
                    sitePackagesDir = spDir,
                    appContext = appContext
                )
                // Inject Run Configuration CLI arguments and environment variables
                val rawArgs = state.settings.activeRunArgs.trim()
                if (rawArgs.isNotEmpty()) {
                    val parsedArgs = rawArgs.split(Regex("\\s+")).filter { it.isNotBlank() }
                    interpreter.setCustomArgv(tab.name, parsedArgs)
                }
                val rawEnv = state.settings.activeRunEnv.trim()
                if (rawEnv.isNotEmpty()) {
                    val envMap = mutableMapOf<String, String>()
                    rawEnv.lines().forEach { l ->
                        val eq = l.indexOf('=')
                        if (eq > 0) {
                            val k = l.substring(0, eq).trim()
                            val v = l.substring(eq + 1).trim()
                            if (k.isNotEmpty()) envMap[k] = v
                        }
                    }
                    interpreter.setCustomEnv(envMap)
                }
                replInterpreter = interpreter
                try {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        interpreter.executeScript(tab.name, tab.content)
                    }
                    appendTerminal("Process finished with exit code 0", isSystemInfo = true)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: InterruptedException) {
                    appendTerminal("Execution stopped: ${e.message}", isSystemInfo = true)
                } catch (e: Exception) {
                    appendTerminal("Traceback: ${e.message ?: "Runtime error"}", isError = true)
                } finally {
                    pygameSession.closeWindow()
                }
            }

            syncFilesAfterExecution(state.activeProjectDir, beforeSnapshot)
            _uiState.update {
                it.copy(
                    isScriptRunning = false,
                    debuggerState = it.debuggerState.copy(runState = DebugRunState.IDLE, pausedLine = null)
                )
            }
        }
    }

    fun stopScriptExecution() {
        pygameSession.requestQuit()
        pygameSession.closeWindow()
        debugController.sendCommand(DebugStepCommand.STOP)
        activeRunJob?.cancel()
        _uiState.update {
            it.copy(
                isScriptRunning = false,
                debuggerState = DebuggerState(runState = DebugRunState.IDLE)
            )
        }
        appendTerminal("Execution stopped by user", isSystemInfo = true)
    }

    fun sendPygameTouch(type: Long, x: Float, y: Float) {
        pygameSession.enqueueTouchEvent(type, x, y)
    }

    fun sendPygameKey(keyCode: Long, isDown: Boolean) {
        pygameSession.enqueueKeyEvent(keyCode, isDown)
    }

    fun closePygameWindow() {
        pygameSession.requestQuit()
        pygameSession.closeWindow()
    }

    fun savePygameSnapshot() {
        val dir = _uiState.value.activeProjectDir ?: return
        val surf = pygameSession.getCurrentSurfaceSnapshot() ?: return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val stamp = SimpleDateFormat("HHmmss", Locale.US).format(Date())
            val outFile = File(dir, "pygame_snapshot_$stamp.png")
            surf.saveToFile(outFile)
            val tree = workspaceRepo.buildLocalTree(dir)
            _uiState.update {
                it.copy(
                    fileTree = tree,
                    snackbarMessage = "Saved ${outFile.name}"
                )
            }
        }
    }

    fun sendDebugCommand(command: DebugStepCommand) {
        if (command == DebugStepCommand.STOP) {
            stopScriptExecution()
        } else {
            _uiState.update {
                it.copy(debuggerState = it.debuggerState.copy(runState = DebugRunState.RUNNING))
            }
            debugController.sendCommand(command)
        }
    }

    fun addWatchExpression(expr: String) {
        val clean = expr.trim()
        if (clean.isEmpty()) return
        val interp = replInterpreter ?: return
        val value = interp.evaluateWatchExpression(clean, _uiState.value.debuggerState.locals)
        _uiState.update { cur ->
            cur.copy(debuggerState = cur.debuggerState.copy(watches = cur.debuggerState.watches + (clean to value)))
        }
    }

    fun stopBackgroundScript() {
        PythonRunnerService.stopScript(appContext)
    }

    fun submitReplCommand(command: String) {
        val clean = command.trim()
        if (clean.isEmpty()) return
        _uiState.update {
            val history = (it.replCommandHistory.filter { h -> h != clean } + clean).takeLast(100)
            it.copy(replCommandHistory = history, replHistoryIndex = -1)
        }
        appendTerminal(">>> $clean", isInputEcho = true)
        viewModelScope.launch {
            val interp = replInterpreter ?: PythonInterpreter(
                workspaceDir = _uiState.value.activeProjectDir,
                installedPackages = _uiState.value.activeEnv?.packages?.map { it.name }?.toSet() ?: emptySet(),
                onPrint = { msg, err -> appendTerminal(msg, isError = err) },
                pygameSession = pygameSession,
                sitePackagesDir = runtimeManager.sitePackagesDir(_uiState.value.activeEnvId),
                appContext = appContext
            ).also { replInterpreter = it }
            try {
                val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    interp.evaluateReplLine(clean)
                }
                if (res != null) appendTerminal(res)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                appendTerminal("Error: ${e.message}", isError = true)
            }
        }
    }

    fun clearTerminal() {
        _uiState.update { it.copy(terminalEntries = emptyList()) }
    }

    private fun appendTerminal(text: String, isError: Boolean = false, isInputEcho: Boolean = false, isSystemInfo: Boolean = false) {
        _uiState.update { state ->
            val updated = (state.terminalEntries + TerminalEntry(text = text, isError = isError, isInputEcho = isInputEcho, isSystemInfo = isSystemInfo)).takeLast(300)
            state.copy(terminalEntries = updated)
        }
    }

    // Environments & Packages
    fun switchEnvironment(envId: String) {
        viewModelScope.launch {
            settingsStore.saveActiveEnvId(envId)
            val pkgs = _uiState.value.environments.firstOrNull { it.id == envId }?.packages?.map { it.name }?.toSet() ?: emptySet()
            val spDir = runtimeManager.sitePackagesDir(envId)
            _uiState.update { it.copy(activeEnvId = envId, sitePackagesDir = spDir, snackbarMessage = "Activated environment $envId") }
            resetReplInterpreter(_uiState.value.activeProjectDir, pkgs, envId)
        }
    }

    fun createVirtualEnv(name: String) {
        viewModelScope.launch {
            val envs = runtimeManager.createVirtualEnv(name)
            val newest = envs.lastOrNull()?.id ?: _uiState.value.activeEnvId
            settingsStore.saveActiveEnvId(newest)
            val spDir = runtimeManager.sitePackagesDir(newest)
            _uiState.update { it.copy(environments = envs, activeEnvId = newest, sitePackagesDir = spDir, snackbarMessage = "Created venv '$name'") }
            resetReplInterpreter(_uiState.value.activeProjectDir, emptySet(), newest)
        }
    }

    fun installPackageByName(packageName: String) {
        val clean = packageName.trim()
        if (clean.isBlank()) return
        refreshConnectivity()
        if (!_uiState.value.isOnline) {
            _uiState.update { it.copy(snackbarMessage = "Installation blocked: No internet connection") }
            appendTerminal("ERROR: Cannot install '$clean' — device is offline.", isError = true)
            return
        }
        if (clean.contains("==")) {
            val parts = clean.split("==", limit = 2)
            val pkgName = parts[0].trim()
            val ver = parts[1].trim()
            if (pkgName.isNotEmpty() && ver.isNotEmpty()) {
                val resolvedName = ImportResolver.IMPORT_TO_PYPI_MAP[pkgName] ?: pkgName
                installSelectedPackageVersion(resolvedName, ver)
                return
            }
        }
        viewModelScope.launch {
            val envId = _uiState.value.activeEnvId
            val spDir = runtimeManager.sitePackagesDir(envId)
            val resolvedName = ImportResolver.IMPORT_TO_PYPI_MAP[clean] ?: clean
            _uiState.update { it.copy(snackbarMessage = "Resolving $resolvedName on PyPI...") }
            appendTerminal("pip install $resolvedName...", isSystemInfo = true)
            val pkg = ImportResolver.fetchPypiPackageDetails(resolvedName, spDir)
            if (pkg == null) {
                appendTerminal("ERROR: Could not find or download '$resolvedName' from PyPI.", isError = true)
                _uiState.update { it.copy(snackbarMessage = "Failed to install '$resolvedName' from PyPI") }
                return@launch
            }
            val envs = runtimeManager.installPackage(envId, pkg)
            _uiState.update { it.copy(environments = envs, snackbarMessage = "Installed ${pkg.name}==${pkg.version}") }
            appendTerminal("Successfully installed ${pkg.name}==${pkg.version}", isSystemInfo = true)
            val pkgs = envs.firstOrNull { it.id == envId }?.packages?.map { it.name }?.toSet() ?: emptySet()
            resetReplInterpreter(_uiState.value.activeProjectDir, pkgs, envId)
        }
    }

    fun uninstallPackage(pkgName: String) {
        viewModelScope.launch {
            val envs = runtimeManager.uninstallPackage(_uiState.value.activeEnvId, pkgName)
            _uiState.update { it.copy(environments = envs, snackbarMessage = "Removed $pkgName") }
        }
    }

    fun exportRequirementsTxt() {
        val dir = _uiState.value.activeProjectDir ?: return
        val pkgs = _uiState.value.activeEnv?.packages?.filter { it.name != "pip" && it.name != "setuptools" } ?: emptyList()
        viewModelScope.launch {
            val content = pkgs.joinToString("\n") { "${it.name}==${it.version}" } + "\n"
            workspaceRepo.createLocalFile(dir, "requirements.txt", "")
            workspaceRepo.writeFile(File(dir, "requirements.txt").absolutePath, null, content)
            _uiState.update { it.copy(fileTree = workspaceRepo.buildLocalTree(dir), snackbarMessage = "Exported requirements.txt") }
        }
    }

    fun toggleExtension(id: String) {
        viewModelScope.launch {
            val updated = _uiState.value.extensions.map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
            val disabledIds = updated.filterNot { it.enabled }.map { it.id }.toSet()
            settingsStore.saveDisabledExtensions(disabledIds)
            _uiState.update { it.copy(extensions = updated) }
        }
    }

    private fun isExtensionEnabled(id: String): Boolean =
        _uiState.value.extensions.firstOrNull { it.id == id }?.enabled ?: true

    // Search & Replace
    fun updateSearchParams(
        query: String? = null,
        replace: String? = null,
        regex: Boolean? = null,
        caseSensitive: Boolean? = null,
        wholeWord: Boolean? = null,
        scope: com.example.model.SearchScope? = null
    ) {
        _uiState.update {
            it.copy(
                searchQuery = query ?: it.searchQuery,
                replaceQuery = replace ?: it.replaceQuery,
                searchUseRegex = regex ?: it.searchUseRegex,
                searchCaseSensitive = caseSensitive ?: it.searchCaseSensitive,
                searchWholeWord = wholeWord ?: it.searchWholeWord,
                searchScope = scope ?: it.searchScope
            )
        }
        runProjectSearch()
    }

    fun toggleReplaceRow() {
        _uiState.update { it.copy(isReplaceRowExpanded = !it.isReplaceRowExpanded) }
    }

    fun stepSearchMatch(forward: Boolean) {
        val matches = _uiState.value.searchResults
        if (matches.isEmpty()) return
        val cur = _uiState.value.activeSearchMatchIndex
        val next = if (forward) {
            (cur + 1) % matches.size
        } else {
            if (cur - 1 < 0) matches.size - 1 else cur - 1
        }
        _uiState.update { it.copy(activeSearchMatchIndex = next) }
        val targetMatch = matches.getOrNull(next) ?: return
        jumpToSearchMatch(targetMatch)
    }

    fun jumpToSearchMatch(match: SearchMatch) {
        openFileByPath(match.relativePath, match.lineNumber, match.safUriString)
        _uiState.update { cur ->
            val idx = cur.openTabs.indexOfFirst { it.relativePath == match.relativePath }
            if (idx != -1) {
                val tabs = cur.openTabs.toMutableList()
                tabs[idx] = tabs[idx].copy(cursorLine = match.lineNumber, cursorColumn = match.startColumn)
                cur.copy(openTabs = tabs, activeTabIndex = idx)
            } else cur
        }
    }

    fun runProjectSearch() {
        searchJob?.cancel()
        val state = _uiState.value
        if (state.searchQuery.isBlank()) {
            _uiState.update { it.copy(searchResults = emptyList(), activeSearchMatchIndex = 0) }
            return
        }
        val openTabsMap = state.openTabs.associate { it.relativePath to it.content }
        val targetRelative = if (state.searchScope == com.example.model.SearchScope.CURRENT_FILE) {
            state.activeTab?.relativePath
        } else null

        searchJob = viewModelScope.launch {
            delay(150L)
            val results = workspaceRepo.searchInWorkspace(
                nodes = state.fileTree,
                query = state.searchQuery,
                useRegex = state.searchUseRegex,
                caseSensitive = state.searchCaseSensitive,
                wholeWord = state.searchWholeWord,
                scope = state.searchScope,
                targetRelativePath = targetRelative,
                openTabsMap = openTabsMap
            )
            _uiState.update {
                it.copy(
                    searchResults = results,
                    activeSearchMatchIndex = if (results.isNotEmpty()) it.activeSearchMatchIndex.coerceIn(0, results.lastIndex) else 0
                )
            }
        }
    }

    fun replaceSingleMatch() {
        val state = _uiState.value
        val matches = state.searchResults
        val idx = state.activeSearchMatchIndex
        val match = matches.getOrNull(idx) ?: return
        val tab = state.openTabs.firstOrNull { it.relativePath == match.relativePath }
        viewModelScope.launch {
            val originalContent = tab?.content ?: runCatching {
                if (match.safUriString != null) {
                    appContext.contentResolver.openInputStream(Uri.parse(match.safUriString))?.bufferedReader()?.use { it.readText() } ?: ""
                } else {
                    File(match.absolutePath).readText()
                }
            }.getOrDefault("")

            val lines = originalContent.lines().toMutableList()
            val lineIdx = match.lineNumber - 1
            if (lineIdx in lines.indices) {
                val lineStr = lines[lineIdx]
                val startCol = (match.startColumn - 1).coerceIn(0, lineStr.length)
                val endCol = (match.endColumn - 1).coerceIn(startCol, lineStr.length)
                val newLineStr = lineStr.substring(0, startCol) + state.replaceQuery + lineStr.substring(endCol)
                lines[lineIdx] = newLineStr
                val newContent = lines.joinToString("\n")

                if (tab != null) {
                    _uiState.update { cur ->
                        val tabs = cur.openTabs.map {
                            if (it.relativePath == tab.relativePath) {
                                it.copy(content = newContent, savedContent = newContent)
                            } else it
                        }
                        cur.copy(openTabs = tabs)
                    }
                    workspaceRepo.writeFile(tab.absolutePath, tab.safUriString, newContent)
                } else {
                    workspaceRepo.writeFile(match.absolutePath, match.safUriString, newContent)
                }
                _uiState.update { it.copy(snackbarMessage = "Replaced match in ${match.fileName}") }
                runProjectSearch()
            }
        }
    }

    fun replaceAllInProject() {
        val state = _uiState.value
        val openTabsMap = state.openTabs.associate { it.relativePath to it.content }
        val targetRelative = if (state.searchScope == com.example.model.SearchScope.CURRENT_FILE) {
            state.activeTab?.relativePath
        } else null

        viewModelScope.launch {
            val res = workspaceRepo.replaceInWorkspace(
                nodes = state.fileTree,
                query = state.searchQuery,
                replacement = state.replaceQuery,
                useRegex = state.searchUseRegex,
                caseSensitive = state.searchCaseSensitive,
                wholeWord = state.searchWholeWord,
                scope = state.searchScope,
                targetRelativePath = targetRelative,
                openTabsMap = openTabsMap
            )
            val updatedTabs = state.openTabs.map { tab ->
                val newContent = res.updatedOpenTabContents[tab.relativePath]
                if (newContent != null) {
                    tab.copy(content = newContent, savedContent = newContent)
                } else tab
            }
            val tree = state.activeProjectDir?.let { workspaceRepo.buildLocalTree(it) } ?: state.fileTree
            _uiState.update {
                it.copy(
                    fileTree = tree,
                    openTabs = updatedTabs,
                    snackbarMessage = "Replaced ${res.matchesReplaced} match(es) across ${res.filesChanged} file(s)"
                )
            }
            runProjectSearch()
        }
    }

    // Checkpoint Management
    fun loadCheckpoints() {
        val projectName = _uiState.value.activeProjectName
        viewModelScope.launch {
            val list = checkpointManager.listCheckpoints(projectName)
            _uiState.update { it.copy(codeCheckpoints = list) }
        }
    }

    fun createManualCheckpoint(label: String, notes: String = "") {
        val state = _uiState.value
        val tab = state.activeTab ?: run {
            _uiState.update { it.copy(snackbarMessage = "No active file to checkpoint") }
            return
        }
        val projectName = state.activeProjectName
        viewModelScope.launch {
            val cp = checkpointManager.createCheckpoint(
                projectName = projectName,
                label = label.ifBlank { "Checkpoint: ${tab.name}" },
                notes = notes,
                scope = com.example.model.CheckpointScope.FILE,
                targetFileRelativePath = tab.relativePath,
                fileContent = tab.content,
                isManual = true
            )
            loadCheckpoints()
            _uiState.update { it.copy(snackbarMessage = "Created checkpoint '${cp.label}'") }
        }
    }

    fun restoreCheckpoint(checkpoint: com.example.model.CodeCheckpoint) {
        val projectName = _uiState.value.activeProjectName
        viewModelScope.launch {
            val content = checkpointManager.getSnapshotContent(projectName, checkpoint.id) ?: run {
                _uiState.update { it.copy(snackbarMessage = "Checkpoint snapshot data not found") }
                return@launch
            }
            val relPath = checkpoint.targetFileRelativePath ?: return@launch
            val tab = _uiState.value.openTabs.firstOrNull { it.relativePath == relPath }
            if (tab != null) {
                runCatching { workspaceRepo.writeFile(tab.absolutePath, tab.safUriString, content) }
                _uiState.update { cur ->
                    val tabs = cur.openTabs.map {
                        if (it.relativePath == relPath) it.copy(content = content, savedContent = content) else it
                    }
                    cur.copy(openTabs = tabs)
                }
            } else {
                val file = _uiState.value.activeProjectDir?.let { File(it, relPath) }
                file?.parentFile?.mkdirs()
                file?.writeText(content)
                openFileByPath(relPath, null)
            }
            refreshDocumentSymbols()
            _uiState.update {
                it.copy(
                    showCheckpointDiffDialog = false,
                    selectedCheckpointForDiff = null,
                    snackbarMessage = "Restored checkpoint '${checkpoint.label}'"
                )
            }
        }
    }

    fun deleteCheckpoint(checkpoint: com.example.model.CodeCheckpoint) {
        val projectName = _uiState.value.activeProjectName
        viewModelScope.launch {
            checkpointManager.deleteCheckpoint(projectName, checkpoint.id)
            loadCheckpoints()
            _uiState.update { it.copy(snackbarMessage = "Deleted checkpoint") }
        }
    }

    fun previewCheckpointDiff(checkpoint: com.example.model.CodeCheckpoint) {
        val projectName = _uiState.value.activeProjectName
        viewModelScope.launch {
            val snapshotContent = checkpointManager.getSnapshotContent(projectName, checkpoint.id) ?: ""
            val relPath = checkpoint.targetFileRelativePath ?: ""
            val curContent = _uiState.value.openTabs.firstOrNull { it.relativePath == relPath }?.content
                ?: runCatching {
                    _uiState.value.activeProjectDir?.let { File(it, relPath).readText() } ?: ""
                }.getOrDefault("")

            val diffLines = checkpointManager.computeDiff(snapshotContent, curContent)
            _uiState.update {
                it.copy(
                    selectedCheckpointForDiff = checkpoint,
                    checkpointDiffLines = diffLines,
                    showCheckpointDiffDialog = true
                )
            }
        }
    }

    fun closeCheckpointDiffDialog() {
        _uiState.update {
            it.copy(showCheckpointDiffDialog = false, selectedCheckpointForDiff = null, checkpointDiffLines = emptyList())
        }
    }

    private fun triggerAutoCheckpoint(tab: EditorTab) {
        if (!_uiState.value.settings.enableCodeCheckpoints) return
        val projectName = _uiState.value.activeProjectName
        val maxRetention = _uiState.value.settings.maxCheckpointsPerFile
        viewModelScope.launch {
            checkpointManager.createCheckpoint(
                projectName = projectName,
                label = "Auto ${tab.name}",
                notes = "Auto snapshot",
                scope = com.example.model.CheckpointScope.FILE,
                targetFileRelativePath = tab.relativePath,
                fileContent = tab.content,
                isManual = false,
                maxRetention = maxRetention
            )
            loadCheckpoints()
        }
    }

    // Package Versioning & Connectivity Guard
    fun refreshConnectivity() {
        val online = ImportResolver.checkConnectivity(appContext)
        _uiState.update { it.copy(isOnline = online) }
    }

    fun inspectPackageVersions(packageName: String) {
        refreshConnectivity()
        if (!_uiState.value.isOnline) {
            _uiState.update {
                it.copy(
                    snackbarMessage = "Cannot fetch versions: Device is offline",
                    packageCompatibilityWarnings = listOf(
                        com.example.model.PackageCompatibilityWarning(
                            kind = com.example.model.CompatibilityWarningKind.OFFLINE,
                            title = "No Internet Connection",
                            description = "Cannot verify or download packages from PyPI without an active network connection."
                        )
                    ),
                    showPackageVersionDialog = true,
                    selectedPackageForVersionInstall = packageName,
                    packageVersionResults = emptyList()
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isCheckingPackageVersions = true,
                    selectedPackageForVersionInstall = packageName,
                    showPackageVersionDialog = true,
                    packageVersionResults = emptyList(),
                    packageCompatibilityWarnings = emptyList()
                )
            }
            val releases = ImportResolver.fetchPackageReleases(packageName)
            val currentEnvPackages = _uiState.value.activeEnv?.packages ?: emptyList()
            val latestVersion = releases.firstOrNull()?.version ?: ""
            val warnings = ImportResolver.analyzePackageCompatibility(
                context = appContext,
                packageName = packageName,
                version = latestVersion,
                installedPackages = currentEnvPackages
            )

            _uiState.update {
                it.copy(
                    isCheckingPackageVersions = false,
                    packageVersionResults = releases,
                    packageCompatibilityWarnings = warnings
                )
            }
        }
    }

    fun installSelectedPackageVersion(packageName: String, version: String) {
        refreshConnectivity()
        if (!_uiState.value.isOnline) {
            _uiState.update { it.copy(snackbarMessage = "Installation blocked: No internet connection") }
            return
        }
        val envId = _uiState.value.activeEnvId
        val spDir = runtimeManager.sitePackagesDir(envId)
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    showPackageVersionDialog = false,
                    snackbarMessage = "Installing $packageName==$version..."
                )
            }
            appendTerminal("pip install $packageName==$version...", isSystemInfo = true)
            val installed = ImportResolver.installSpecificPackageVersion(
                packageName = packageName,
                version = version,
                sitePackagesDir = spDir
            )
            if (installed != null) {
                val envs = runtimeManager.installPackage(envId, installed)
                appendTerminal("Successfully installed ${installed.name}==${installed.version}", isSystemInfo = true)
                _uiState.update {
                    it.copy(
                        environments = envs,
                        snackbarMessage = "Installed ${installed.name}==${installed.version}"
                    )
                }
                val pkgs = envs.firstOrNull { it.id == envId }?.packages?.map { it.name }?.toSet() ?: emptySet()
                resetReplInterpreter(_uiState.value.activeProjectDir, pkgs, envId)
            } else {
                appendTerminal("Installation failed: Could not download $packageName==$version from PyPI", isError = true)
                _uiState.update { it.copy(snackbarMessage = "Failed to install $packageName==$version") }
            }
        }
    }

    private fun refreshEnvironments() {
        viewModelScope.launch {
            val envs = runtimeManager.loadEnvironments()
            _uiState.update { it.copy(environments = envs) }
        }
    }

    fun closePackageVersionDialog() {
        _uiState.update {
            it.copy(
                showPackageVersionDialog = false,
                selectedPackageForVersionInstall = null,
                packageVersionResults = emptyList(),
                packageCompatibilityWarnings = emptyList()
            )
        }
    }

    // Community Extensions & Sideloading
    fun setSelectedExtensionTab(tabIndex: Int) {
        _uiState.update { it.copy(selectedExtensionTab = tabIndex) }
        if (tabIndex == 1 && _uiState.value.communityExtensions.isEmpty()) {
            fetchCommunityExtensions()
        }
    }

    fun fetchCommunityExtensions() {
        viewModelScope.launch {
            _uiState.update { it.copy(isFetchingExtensions = true) }
            val list = extensionManager.fetchCommunityRegistry()
            _uiState.update {
                it.copy(
                    isFetchingExtensions = false,
                    communityExtensions = list
                )
            }
        }
    }

    fun installExtensionFromCommunity(ext: com.example.model.IdeExtension) {
        viewModelScope.launch {
            _uiState.update { it.copy(snackbarMessage = "Installing extension ${ext.name}...") }
            val ok = extensionManager.installCommunityExtension(ext)
            if (ok) {
                refreshExtensions()
                fetchCommunityExtensions()
                _uiState.update { it.copy(snackbarMessage = "Installed ${ext.name}") }
                appendTerminal("Extension ${ext.name} installed.", isSystemInfo = true)
            } else {
                _uiState.update { it.copy(snackbarMessage = "Failed to install ${ext.name}") }
            }
        }
    }

    fun installExtensionFromZipUri(uri: Uri) {
        viewModelScope.launch {
            val res = extensionManager.installFromZipUri(uri)
            res.onSuccess { installed ->
                refreshExtensions()
                _uiState.update { it.copy(snackbarMessage = "Installed ${installed.name} from ZIP") }
                appendTerminal("Extension ${installed.name} sideloaded from ZIP.", isSystemInfo = true)
            }
            res.onFailure { e ->
                _uiState.update { it.copy(snackbarMessage = "Sideload failed: ${e.message}") }
            }
        }
    }

    fun uninstallCustomExtension(extId: String) {
        viewModelScope.launch {
            val success = extensionManager.uninstallExtension(extId)
            if (success) {
                refreshExtensions()
                _uiState.update { it.copy(snackbarMessage = "Uninstalled extension") }
            }
        }
    }

    fun refreshExtensions() {
        viewModelScope.launch {
            val disabled = _uiState.value.extensions.filter { !it.enabled }.map { it.id }.toSet()
            val list = extensionManager.listInstalledExtensions(disabled)
            _uiState.update { it.copy(extensions = list) }
        }
    }

    // Developer QoL Suite
    fun refreshDocumentSymbols() {
        val tab = _uiState.value.activeTab ?: return
        if (!tab.name.endsWith(".py", ignoreCase = true)) {
            _uiState.update { it.copy(activeDocumentSymbols = emptyList()) }
            return
        }
        val symbols = com.example.editor.PythonCompletionEngine.parseDocumentSymbols(tab.content)
        _uiState.update { it.copy(activeDocumentSymbols = symbols) }
    }

    fun toggleSymbolOutline(show: Boolean? = null) {
        val next = show ?: !_uiState.value.showSymbolOutlineDialog
        if (next) refreshDocumentSymbols()
        _uiState.update { it.copy(showSymbolOutlineDialog = next) }
    }

    fun jumpToDocumentSymbol(symbol: com.example.model.DocumentSymbol) {
        _uiState.update { cur ->
            val tab = cur.activeTab ?: return@update cur
            val idx = cur.activeTabIndex
            val tabs = cur.openTabs.toMutableList()
            tabs[idx] = tabs[idx].copy(cursorLine = symbol.startLine, cursorColumn = symbol.startColumn)
            cur.copy(openTabs = tabs, showSymbolOutlineDialog = false)
        }
    }

    fun toggleRunConfig(show: Boolean? = null) {
        val next = show ?: !_uiState.value.showRunConfigDialog
        _uiState.update { it.copy(showRunConfigDialog = next) }
    }

    fun saveRunConfig(args: String, env: String) {
        viewModelScope.launch {
            settingsStore.setActiveRunArgs(args)
            settingsStore.setActiveRunEnv(env)
            _uiState.update {
                it.copy(
                    showRunConfigDialog = false,
                    settings = it.settings.copy(activeRunArgs = args, activeRunEnv = env),
                    snackbarMessage = "Saved Run Configuration"
                )
            }
        }
    }

    fun navigateReplHistory(up: Boolean): String? {
        val history = _uiState.value.replCommandHistory
        if (history.isEmpty()) return null
        val curIdx = _uiState.value.replHistoryIndex
        val newIdx = if (up) {
            if (curIdx == -1) history.lastIndex else (curIdx - 1).coerceAtLeast(0)
        } else {
            if (curIdx == -1 || curIdx >= history.lastIndex) -1 else curIdx + 1
        }
        _uiState.update { it.copy(replHistoryIndex = newIdx) }
        return if (newIdx in history.indices) history[newIdx] else ""
    }

    fun setRegexTesterPattern(pattern: String) {
        _uiState.update { it.copy(regexTesterPattern = pattern) }
        executeRegexTest()
    }

    fun setRegexTesterInput(input: String) {
        _uiState.update { it.copy(regexTesterInput = input) }
        executeRegexTest()
    }

    private fun executeRegexTest() {
        val pattern = _uiState.value.regexTesterPattern
        val text = _uiState.value.regexTesterInput
        if (pattern.isBlank()) {
            _uiState.update { it.copy(regexTesterMatches = emptyList()) }
            return
        }
        val matches = runCatching {
            val r = Regex(pattern)
            r.findAll(text).map { m ->
                "Match [${m.range.first}..${m.range.last}]: '${m.value}'" +
                    (if (m.groups.size > 1) " (groups: ${m.groupValues.drop(1).joinToString(", ")})" else "")
            }.toList()
        }.getOrElse { listOf("Regex Error: ${it.message}") }
        _uiState.update { it.copy(regexTesterMatches = matches) }
    }

    fun setJsonFormatterInput(input: String) {
        _uiState.update { it.copy(jsonFormatterInput = input) }
    }

    fun formatJson() {
        val raw = _uiState.value.jsonFormatterInput.trim()
        if (raw.isBlank()) {
            _uiState.update { it.copy(jsonFormatterOutput = "", jsonFormatterError = null) }
            return
        }
        try {
            val formatted = if (raw.startsWith("[")) {
                org.json.JSONArray(raw).toString(2)
            } else {
                org.json.JSONObject(raw).toString(2)
            }
            _uiState.update { it.copy(jsonFormatterOutput = formatted, jsonFormatterError = null) }
        } catch (e: Exception) {
            _uiState.update { it.copy(jsonFormatterError = "Invalid JSON: ${e.message}") }
        }
    }

    fun handleTerminalLineClick(lineText: String) {
        val regex = Regex("""File\s+"([^"]+)",\s+line\s+(\d+)""")
        val m = regex.find(lineText)
        if (m != null) {
            val filePart = m.groupValues[1]
            val lineNum = m.groupValues[2].toIntOrNull() ?: 1
            val fileName = filePart.substringAfterLast('/')
            val relPath = _uiState.value.fileTree.let { findFileNodeByName(it, fileName) }?.relativePath ?: fileName
            openFileByPath(relPath, lineNum)
        }
    }

    private fun findFileNodeByName(nodes: List<WorkspaceFileNode>, name: String): WorkspaceFileNode? {
        for (node in nodes) {
            if (node.name == name && !node.isDirectory) return node
            if (node.isDirectory) {
                val found = findFileNodeByName(node.children, name)
                if (found != null) return found
            }
        }
        return null
    }

    fun openFileByPath(relativePath: String, targetLine: Int? = null, safUriString: String? = null) {
        val node = findFileNodeByPath(_uiState.value.fileTree, relativePath)
        if (node != null) {
            openFileNode(node, targetLine)
        } else {
            val projectDir = _uiState.value.activeProjectDir
            val file = projectDir?.let { File(it, relativePath) }
            if (file != null && file.exists()) {
                val tempNode = WorkspaceFileNode(
                    name = file.name,
                    relativePath = relativePath,
                    absolutePath = file.absolutePath,
                    isDirectory = file.isDirectory,
                    sizeBytes = file.length(),
                    safUriString = safUriString
                )
                openFileNode(tempNode, targetLine)
            }
        }
    }

    private fun findFileNodeByPath(nodes: List<WorkspaceFileNode>, relPath: String): WorkspaceFileNode? {
        for (node in nodes) {
            if (node.relativePath == relPath) return node
            if (node.isDirectory) {
                val found = findFileNodeByPath(node.children, relPath)
                if (found != null) return found
            }
        }
        return null
    }

    // Git Operations
    fun refreshGitStatus() {
        val dir = _uiState.value.activeProjectDir ?: return
        if (_uiState.value.isSafWorkspace) return
        viewModelScope.launch {
            _uiState.update { it.copy(gitState = gitManager.loadState(dir)) }
        }
    }

    fun initGitRepo() {
        val dir = _uiState.value.activeProjectDir ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(gitState = it.gitState.copy(isBusy = true)) }
            val res = gitManager.initRepository(dir)
            res.onSuccess { git -> _uiState.update { it.copy(gitState = git, fileTree = workspaceRepo.buildLocalTree(dir)) } }
            res.onFailure { e -> _uiState.update { it.copy(gitState = it.gitState.copy(isBusy = false, statusMessage = e.message)) } }
        }
    }

    fun cloneGitRepo(remoteUrl: String, folderName: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(gitState = it.gitState.copy(isBusy = true)) }
            val res = gitManager.cloneRepository(workspaceRepo.workspacesRoot, remoteUrl, folderName, _uiState.value.gitToken)
            res.onSuccess { clonedDir ->
                val summaries = workspaceRepo.listProjectSummaries()
                val projects = summaries.map { it.name }
                val tree = workspaceRepo.buildLocalTree(clonedDir)
                val git = gitManager.loadState(clonedDir)
                _uiState.update {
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
                _uiState.update { it.copy(gitState = it.gitState.copy(isBusy = false, statusMessage = "Clone failed: ${e.localizedMessage}")) }
            }
        }
    }

    fun selectGitDiff(path: String) {
        _uiState.update { it.copy(gitState = it.gitState.copy(selectedDiffPath = path)) }
    }

    fun commitGitChanges(message: String) {
        val dir = _uiState.value.activeProjectDir ?: return
        val settings = _uiState.value.settings
        viewModelScope.launch {
            _uiState.update { it.copy(gitState = it.gitState.copy(isBusy = true)) }
            val res = gitManager.stageAndCommit(dir, message, settings.gitUserName, settings.gitUserEmail)
            res.onSuccess { git -> _uiState.update { it.copy(gitState = git, snackbarMessage = "Committed changes") } }
            res.onFailure { e -> _uiState.update { it.copy(gitState = it.gitState.copy(isBusy = false, statusMessage = e.message)) } }
        }
    }

    fun pullGitChanges() {
        val dir = _uiState.value.activeProjectDir ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(gitState = it.gitState.copy(isBusy = true)) }
            val res = gitManager.pull(dir, _uiState.value.gitToken)
            res.onSuccess { git ->
                _uiState.update { it.copy(gitState = git, fileTree = workspaceRepo.buildLocalTree(dir), snackbarMessage = "Pulled remote updates") }
            }
            res.onFailure { e -> _uiState.update { it.copy(gitState = it.gitState.copy(isBusy = false, statusMessage = "Pull failed: ${e.localizedMessage}")) } }
        }
    }

    fun pushGitChanges(remoteUrl: String) {
        val dir = _uiState.value.activeProjectDir ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(gitState = it.gitState.copy(isBusy = true)) }
            val res = gitManager.push(dir, remoteUrl, _uiState.value.gitToken)
            res.onSuccess { git -> _uiState.update { it.copy(gitState = git, snackbarMessage = "Pushed to origin") } }
            res.onFailure { e -> _uiState.update { it.copy(gitState = it.gitState.copy(isBusy = false, statusMessage = "Push failed: ${e.localizedMessage}")) } }
        }
    }

    // Settings
    fun updateSettings(transform: (IdeSettings) -> IdeSettings) {
        val next = transform(_uiState.value.settings)
        _uiState.update { it.copy(settings = next) }
        viewModelScope.launch {
            settingsStore.saveSettings(next)
        }
    }

    fun updateGitToken(token: String) {
        _uiState.update { it.copy(gitToken = token) }
        viewModelScope.launch {
            settingsStore.saveGitToken(token)
        }
    }

    fun resetToolbarKeysToDefault() {
        updateSettings { it.copy(toolbarKeyIds = DEFAULT_TOOLBAR_KEYS.map { k -> k.id }) }
    }

    // Firebase Cloud Sync (only active when signed in)
    fun syncNowWithCloud() {
        val repo = syncRepository
        val dir = _uiState.value.activeProjectDir
        if (currentUserId == null || repo == null) {
            _uiState.update { it.copy(syncState = it.syncState.copy(errorMessage = "Sign in with Google to sync projects")) }
            return
        }
        if (dir == null || _uiState.value.isSafWorkspace) {
            _uiState.update { it.copy(syncState = it.syncState.copy(errorMessage = "Cloud sync requires a local PySlate workspace")) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(syncState = it.syncState.copy(isSyncing = true, errorMessage = null, statusMessage = "Syncing source & settings...")) }
            val settingsRes = repo.pushSettings(_uiState.value.settings)
            val syncRes = repo.syncProject(
                projectDir = dir,
                gitRemoteUrl = _uiState.value.gitState.remoteUrl,
                pythonVersion = _uiState.value.activeEnv?.pythonVersion ?: "3.13.2"
            )
            if (settingsRes.isFailure) {
                _uiState.update {
                    it.copy(syncState = it.syncState.copy(isSyncing = false, errorMessage = settingsRes.exceptionOrNull()?.localizedMessage ?: "Settings sync failed"))
                }
                return@launch
            }
            syncRes.onSuccess { summary ->
                val timeLabel = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
                val tree = workspaceRepo.buildLocalTree(dir)
                _uiState.update {
                    it.copy(
                        fileTree = tree,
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
                _uiState.update {
                    it.copy(syncState = it.syncState.copy(isSyncing = false, errorMessage = e.localizedMessage ?: "Project sync failed"))
                }
            }
        }
    }

    fun pullSettingsFromCloud() {
        val repo = syncRepository ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(syncState = it.syncState.copy(isSyncing = true, errorMessage = null)) }
            val res = repo.pullSettings(_uiState.value.settings)
            res.onSuccess { pulled ->
                if (pulled != null) {
                    settingsStore.saveSettings(pulled)
                    _uiState.update {
                        it.copy(
                            settings = pulled,
                            syncState = it.syncState.copy(isSyncing = false, statusMessage = "Restored settings from cloud")
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(syncState = it.syncState.copy(isSyncing = false, statusMessage = "No cloud settings profile found yet"))
                    }
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(syncState = it.syncState.copy(isSyncing = false, errorMessage = e.localizedMessage ?: "Failed to restore settings"))
                }
            }
        }
    }

    fun resolveSyncConflict(conflict: SyncConflict, choice: ConflictResolutionChoice) {
        val repo = syncRepository ?: return
        val dir = _uiState.value.activeProjectDir ?: return
        viewModelScope.launch {
            val res = repo.resolveConflict(dir, conflict, choice)
            res.onSuccess {
                val tree = workspaceRepo.buildLocalTree(dir)
                _uiState.update { cur ->
                    cur.copy(
                        fileTree = tree,
                        syncState = cur.syncState.copy(
                            conflicts = cur.syncState.conflicts.filterNot { it.relativePath == conflict.relativePath },
                            statusMessage = "Resolved ${conflict.relativePath}"
                        )
                    )
                }
            }.onFailure { e ->
                _uiState.update { cur ->
                    cur.copy(syncState = cur.syncState.copy(errorMessage = e.localizedMessage ?: "Conflict resolution failed"))
                }
            }
        }
    }
}
