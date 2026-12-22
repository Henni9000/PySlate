package de.henni9000.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.henni9000.checkpoint.CodeCheckpointManager
import de.henni9000.editor.PythonCompletionEngine
import de.henni9000.editor.PythonDiagnosticsEngine
import de.henni9000.extension.ExtensionManager
import de.henni9000.git.GitRepositoryManager
import de.henni9000.model.BottomPaneTab
import de.henni9000.model.CodeCheckpoint
import de.henni9000.model.ConflictResolutionChoice
import de.henni9000.model.DEFAULT_TOOLBAR_KEYS
import de.henni9000.model.DocumentSymbol
import de.henni9000.model.EditorTab
import de.henni9000.model.IdeExtension
import de.henni9000.model.IdeSettings
import de.henni9000.model.MissingImportPrompt
import de.henni9000.model.SearchMatch
import de.henni9000.model.SearchScope
import de.henni9000.model.SettingsDataStore
import de.henni9000.model.SidebarSection
import de.henni9000.model.SyncConflict
import de.henni9000.model.WorkspaceFileNode
import de.henni9000.runtime.DebugSessionController
import de.henni9000.runtime.DebugStepCommand
import de.henni9000.runtime.PygameFrameState
import de.henni9000.runtime.PygameSession
import de.henni9000.runtime.PythonRuntimeManager
import de.henni9000.service.BackgroundRunStatus
import de.henni9000.service.PythonRunnerService
import de.henni9000.sync.CloudSyncRepository
import de.henni9000.update.ApkPackageInstaller
import de.henni9000.update.AppUpdateDownloader
import de.henni9000.update.GitHubUpdateChecker
import de.henni9000.update.UpdateCheckService
import de.henni9000.workspace.DeviceFileRepository
import de.henni9000.workspace.WorkspaceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class IdeViewModel(
    private val appContext: Context,
    initialUserId: String?,
    private val settingsStore: SettingsDataStore,
    private val workspaceRepo: WorkspaceRepository,
    private val runtimeManager: PythonRuntimeManager,
    private val gitManager: GitRepositoryManager,
    initialSyncRepository: CloudSyncRepository?,
    updateService: UpdateCheckService = GitHubUpdateChecker(),
    apkInstaller: ApkPackageInstaller = AppUpdateDownloader
) : ViewModel() {

    val deviceFileRepo = DeviceFileRepository(appContext)
    val checkpointManager = CodeCheckpointManager(appContext)
    val extensionManager = ExtensionManager(appContext)

    private val _uiState = MutableStateFlow(IdeUiState())
    val uiState: StateFlow<IdeUiState> = _uiState.asStateFlow()

    val backgroundStatus: StateFlow<BackgroundRunStatus> = PythonRunnerService.status
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), BackgroundRunStatus())

    private val debugController = DebugSessionController()
    private val pygameSession = PygameSession()
    val pygameFrameState: StateFlow<PygameFrameState> = pygameSession.frameState

    private var autoSaveJob: Job? = null
    private var lintJob: Job? = null

    private val updateCoordinator: AppUpdateCoordinator = AppUpdateCoordinator(
        scope = viewModelScope,
        uiState = _uiState,
        updateService = updateService,
        apkInstaller = apkInstaller
    )

    private val gitAndSyncCoordinator: GitAndSyncCoordinator = GitAndSyncCoordinator(
        scope = viewModelScope,
        uiState = _uiState,
        settingsStore = settingsStore,
        workspaceRepo = workspaceRepo,
        gitManager = gitManager,
        initialUserId = initialUserId,
        initialSyncRepository = initialSyncRepository
    )

    private val executionCoordinator: ExecutionCoordinator = ExecutionCoordinator(
        appContext = appContext,
        scope = viewModelScope,
        uiState = _uiState,
        workspaceRepo = workspaceRepo,
        runtimeManager = runtimeManager,
        debugController = debugController,
        pygameSession = pygameSession,
        onSelectTab = ::selectTab,
        onScheduleTabAnalysis = ::scheduleTabAnalysis,
        onAutoCheckpoint = { tab -> searchAndCheckpointCoordinator.triggerAutoCheckpoint(tab) },
        onRefreshGit = ::refreshGitStatus,
        onRefreshConnectivity = { packageAndExtensionCoordinator.refreshConnectivity() }
    )

    private val packageAndExtensionCoordinator: PackageAndExtensionCoordinator = PackageAndExtensionCoordinator(
        appContext = appContext,
        scope = viewModelScope,
        uiState = _uiState,
        settingsStore = settingsStore,
        workspaceRepo = workspaceRepo,
        runtimeManager = runtimeManager,
        extensionManager = extensionManager,
        appendTerminal = { msg, err, echo, sys -> executionCoordinator.appendTerminal(msg, err, echo, sys) },
        resetRepl = { dir, pkgs, envId -> executionCoordinator.resetReplInterpreter(dir, pkgs, envId) }
    )

    private val workspaceCoordinator: WorkspaceImportCoordinator = WorkspaceImportCoordinator(
        appContext = appContext,
        scope = viewModelScope,
        uiState = _uiState,
        settingsStore = settingsStore,
        workspaceRepo = workspaceRepo,
        deviceFileRepo = deviceFileRepo,
        gitManager = gitManager,
        isExtensionEnabled = { id -> packageAndExtensionCoordinator.isExtensionEnabled(id) },
        onSelectTab = ::selectTab,
        onScheduleTabAnalysis = ::scheduleTabAnalysis,
        onRefreshGit = ::refreshGitStatus,
        onResetRepl = { dir, pkgs -> executionCoordinator.resetReplInterpreter(dir, pkgs) },
        onCancelAutoSave = { autoSaveJob?.cancel() }
    )

    private val searchAndCheckpointCoordinator: SearchAndCheckpointCoordinator = SearchAndCheckpointCoordinator(
        appContext = appContext,
        scope = viewModelScope,
        uiState = _uiState,
        workspaceRepo = workspaceRepo,
        checkpointManager = checkpointManager,
        openFileByPath = { rel, line, saf -> workspaceCoordinator.openFileByPath(rel, line, saf) },
        refreshDocumentSymbols = ::refreshDocumentSymbols,
        onCancelAutoSave = { autoSaveJob?.cancel() }
    )

    init {
        bootstrap()
        observePreferences()
        gitAndSyncCoordinator.startInitialCloudObservationIfSignedIn()
    }

    fun setAuthSession(userId: String?, syncRepo: CloudSyncRepository?) =
        gitAndSyncCoordinator.setAuthSession(userId, syncRepo)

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

                val ruffOn = packageAndExtensionCoordinator.isExtensionEnabled("ruff-lint")
                val initialDiags = initialTabs.firstOrNull()?.let {
                    PythonDiagnosticsEngine.lintPython(it.relativePath, it.content, ruffOn)
                } ?: emptyList()
                val initialAutoImports = initialTabs.firstOrNull()?.let {
                    if (it.name.endsWith(".py", true)) PythonDiagnosticsEngine.detectMissingAutoImports(it.content) else emptyList()
                } ?: emptyList()

                _uiState.update { cur ->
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
                            PythonDiagnosticsEngine.lintPython(it.relativePath, it.content, ruffOn)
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
                executionCoordinator.resetReplInterpreter(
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
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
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
            settingsStore.migrateLegacyGitTokenIfNeeded()
        }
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

    fun dismissImagePreview() {
        _uiState.update { it.copy(previewImageFile = null) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun showInfoSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    val workspacesRoot: File get() = workspaceRepo.workspacesRoot

    // App Updates
    fun checkForAppUpdates(manual: Boolean = true) = updateCoordinator.checkForAppUpdates(manual)
    fun openUpdateDialog() = updateCoordinator.openUpdateDialog()
    fun dismissUpdateDialog() = updateCoordinator.dismissUpdateDialog()
    fun startDirectApkUpdate(context: Context, apkUrl: String, versionTag: String) =
        updateCoordinator.startDirectApkUpdate(context, apkUrl, versionTag)
    fun startSaveApkToDownloads(context: Context, apkUrl: String, versionTag: String) =
        updateCoordinator.startSaveApkToDownloads(context, apkUrl, versionTag)
    fun onUnknownSourcesSettingsReturned(context: Context) = updateCoordinator.onUnknownSourcesSettingsReturned(context)
    fun retryInstallPendingApk(context: Context) = updateCoordinator.retryInstallPendingApk(context)
    fun cancelApkUpdateDownload() = updateCoordinator.cancelApkUpdateDownload()
    fun resetApkInstallState() = updateCoordinator.resetApkInstallState()
    fun enqueueApkUpdateDownload(context: Context, apkUrl: String, versionTag: String): Long? =
        updateCoordinator.enqueueApkUpdateDownload(context, apkUrl, versionTag)
    fun createOpenUpdateIntent(rawUrl: String): Intent? = updateCoordinator.createOpenUpdateIntent(rawUrl)

    // Workspace & Imports
    fun createShareActiveFileIntent(): Intent? = workspaceCoordinator.createShareActiveFileIntent()
    fun openDeviceFile(file: File, forceText: Boolean = false) = workspaceCoordinator.openDeviceFile(file, forceText)
    fun openExternalUri(uri: Uri, displayNameHint: String? = null) = workspaceCoordinator.openExternalUri(uri, displayNameHint)
    fun openSharedCodeText(sharedText: String, subject: String? = null) = workspaceCoordinator.openSharedCodeText(sharedText, subject)
    fun openFileNode(node: WorkspaceFileNode, targetLine: Int? = null) = workspaceCoordinator.openFileNode(node, targetLine)
    fun openFileByPath(relativePath: String, targetLine: Int? = null, safUriString: String? = null) =
        workspaceCoordinator.openFileByPath(relativePath, targetLine, safUriString)
    fun createFileFromTemplate(templateId: String) = workspaceCoordinator.createFileFromTemplate(templateId)
    fun createNewFile(relativePath: String) = workspaceCoordinator.createNewFile(relativePath)
    fun createNewFolder(relativePath: String) = workspaceCoordinator.createNewFolder(relativePath)
    fun renameFile(node: WorkspaceFileNode, newName: String) = workspaceCoordinator.renameFile(node, newName)
    fun deleteFile(node: WorkspaceFileNode) = workspaceCoordinator.deleteFile(node)
    fun switchOrCreateProject(name: String) = workspaceCoordinator.switchOrCreateProject(name)
    fun renameProject(oldName: String, newName: String) = workspaceCoordinator.renameProject(oldName, newName)
    fun deleteProject(name: String) = workspaceCoordinator.deleteProject(name)
    fun importSafFiles(uris: List<Uri>, targetRelativeDir: String = "") = workspaceCoordinator.importSafFiles(uris, targetRelativeDir)
    fun importSafFolder(treeUri: Uri, targetRelativeDir: String = "") = workspaceCoordinator.importSafFolder(treeUri, targetRelativeDir)
    fun importSafFolderAsProject(treeUri: Uri) = workspaceCoordinator.importSafFolderAsProject(treeUri)
    fun importSafZip(zipUri: Uri, asNewProject: Boolean, targetRelativeDir: String = "") =
        workspaceCoordinator.importSafZip(zipUri, asNewProject, targetRelativeDir)
    fun importDeviceFileOrFolder(source: File, asNewProject: Boolean = false, targetRelativeDir: String = "") =
        workspaceCoordinator.importDeviceFileOrFolder(source, asNewProject, targetRelativeDir)
    fun openSafFolder(uri: Uri) = workspaceCoordinator.openSafFolder(uri)

    fun handleAppShortcutAction(action: String?) {
        when (action) {
            "de.henni9000.action.NEW_SCRIPT" -> {
                val stamp = SimpleDateFormat("HHmmss", Locale.US).format(Date())
                createNewFile("script_$stamp.py")
            }
            "de.henni9000.action.DEVICE_EXPLORER" -> setShowDeviceExplorer(true)
            "de.henni9000.action.OPEN_REPL" -> selectBottomPaneTab(BottomPaneTab.TERMINAL)
        }
    }

    // Editor & Analysis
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
        var closedActive = false
        _uiState.update { state ->
            if (index !in state.openTabs.indices) return@update state
            if (index == state.activeTabIndex) closedActive = true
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
        if (closedActive) autoSaveJob?.cancel()
        nextTab?.let { scheduleTabAnalysis(it, immediate = true) }
    }

    private fun scheduleTabAnalysis(tab: EditorTab, immediate: Boolean) {
        val state = _uiState.value
        val realTimeLinting = state.settings.realTimeLinting
        val ruffEnabled = packageAndExtensionCoordinator.isExtensionEnabled("ruff-lint")
        val targetTabId = tab.id
        val targetPath = tab.relativePath
        val targetName = tab.name
        val snapshotContent = tab.content

        lintJob?.cancel()
        lintJob = viewModelScope.launch(Dispatchers.Default) {
            if (!immediate) delay(240L)
            val diags = if (realTimeLinting) {
                PythonDiagnosticsEngine.lintPython(targetPath, snapshotContent, ruffEnabled)
            } else emptyList()
            val autoImps = if (targetName.endsWith(".py", ignoreCase = true)) {
                PythonDiagnosticsEngine.detectMissingAutoImports(snapshotContent)
            } else emptyList()
            val docSymbols = if (targetName.endsWith(".py", ignoreCase = true)) {
                PythonCompletionEngine.parseDocumentSymbols(snapshotContent)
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
                delay(900L)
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
        autoSaveJob?.cancel()
        viewModelScope.launch {
            var contentToSave = tab.content
            if (state.settings.formatOnSave && packageAndExtensionCoordinator.isExtensionEnabled("black-fmt") && tab.name.endsWith(".py", ignoreCase = true)) {
                contentToSave = PythonDiagnosticsEngine.formatPythonCode(contentToSave, state.settings.tabWidth)
            }
            if (tab.name.endsWith(".py", ignoreCase = true)) {
                val enabledIds = state.extensions.filter { it.enabled }.map { it.id }.toSet()
                val scopedWorkspace = if (tab.isExternalDeviceFile || state.isSafWorkspace) null else state.activeProjectDir
                contentToSave = extensionManager.applyEnabledPreSaveHooks(
                    enabledExtensionIds = enabledIds,
                    filePath = tab.relativePath,
                    content = contentToSave,
                    workspaceDir = scopedWorkspace
                )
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
                val matchIdx = tabs.indexOfFirst { it.id == tab.id }
                if (matchIdx != -1) {
                    tabs[matchIdx] = tabs[matchIdx].copy(content = contentToSave, savedContent = contentToSave)
                }
                cur.copy(openTabs = tabs, snackbarMessage = "Saved ${tab.name}")
            }
            if (!tab.isExternalDeviceFile) {
                refreshGitStatus()
            }
            searchAndCheckpointCoordinator.triggerAutoCheckpoint(tab.copy(content = contentToSave))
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

    // Execution, Debugger, Pygame & REPL
    fun runFileNode(node: WorkspaceFileNode) = executionCoordinator.runFileNode(node)
    fun runActiveScript(debug: Boolean = false, background: Boolean = false) = executionCoordinator.runActiveScript(debug, background)
    fun confirmInstallMissingImports(prompt: MissingImportPrompt) = executionCoordinator.confirmInstallMissingImports(prompt)
    fun skipMissingImportsAndRun(prompt: MissingImportPrompt) = executionCoordinator.skipMissingImportsAndRun(prompt)
    fun dismissMissingImportPrompt() = executionCoordinator.dismissMissingImportPrompt()
    fun stopScriptExecution() = executionCoordinator.stopScriptExecution()
    fun sendPygameTouch(type: Long, x: Float, y: Float) = pygameSession.enqueueTouchEvent(type, x, y)
    fun sendPygameKey(keyCode: Long, isDown: Boolean) = pygameSession.enqueueKeyEvent(keyCode, isDown)
    fun closePygameWindow() {
        pygameSession.requestQuit()
        pygameSession.closeWindow()
    }
    fun savePygameSnapshot() = executionCoordinator.savePygameSnapshot()
    fun sendDebugCommand(command: DebugStepCommand) = executionCoordinator.sendDebugCommand(command)
    fun addWatchExpression(expr: String) = executionCoordinator.addWatchExpression(expr)
    fun stopBackgroundScript() = PythonRunnerService.stopScript(appContext)
    fun submitReplCommand(command: String) = executionCoordinator.submitReplCommand(command)
    fun submitStdinInput(line: String) = executionCoordinator.submitStdinInput(line)
    fun sendStdinEof() = executionCoordinator.sendStdinEof()
    fun clearTerminal() = executionCoordinator.clearTerminal()

    // Environments, Packages & Extensions
    fun switchEnvironment(envId: String) = packageAndExtensionCoordinator.switchEnvironment(envId)
    fun createVirtualEnv(name: String) = packageAndExtensionCoordinator.createVirtualEnv(name)
    fun installPackageByName(packageName: String) = packageAndExtensionCoordinator.installPackageByName(packageName)
    fun uninstallPackage(pkgName: String) = packageAndExtensionCoordinator.uninstallPackage(pkgName)
    fun exportRequirementsTxt() = packageAndExtensionCoordinator.exportRequirementsTxt()
    fun toggleExtension(id: String) = packageAndExtensionCoordinator.toggleExtension(id)
    fun refreshConnectivity() = packageAndExtensionCoordinator.refreshConnectivity()
    fun inspectPackageVersions(packageName: String) = packageAndExtensionCoordinator.inspectPackageVersions(packageName)
    fun installSelectedPackageVersion(packageName: String, version: String) =
        packageAndExtensionCoordinator.installSelectedPackageVersion(packageName, version)
    fun closePackageVersionDialog() = packageAndExtensionCoordinator.closePackageVersionDialog()
    fun setSelectedExtensionTab(tabIndex: Int) = packageAndExtensionCoordinator.setSelectedExtensionTab(tabIndex)
    fun fetchCommunityExtensions() = packageAndExtensionCoordinator.fetchCommunityExtensions()
    fun installExtensionFromCommunity(ext: IdeExtension) = packageAndExtensionCoordinator.installExtensionFromCommunity(ext)
    fun installExtensionFromZipUri(uri: Uri) = packageAndExtensionCoordinator.installExtensionFromZipUri(uri)
    fun uninstallCustomExtension(extId: String) = packageAndExtensionCoordinator.uninstallCustomExtension(extId)
    fun refreshExtensions() = packageAndExtensionCoordinator.refreshExtensions()

    // Search & Checkpoints
    fun updateSearchParams(
        query: String? = null,
        replace: String? = null,
        regex: Boolean? = null,
        caseSensitive: Boolean? = null,
        wholeWord: Boolean? = null,
        scope: SearchScope? = null
    ) = searchAndCheckpointCoordinator.updateSearchParams(query, replace, regex, caseSensitive, wholeWord, scope)

    fun toggleReplaceRow() = searchAndCheckpointCoordinator.toggleReplaceRow()
    fun stepSearchMatch(forward: Boolean) = searchAndCheckpointCoordinator.stepSearchMatch(forward)
    fun jumpToSearchMatch(match: SearchMatch) = searchAndCheckpointCoordinator.jumpToSearchMatch(match)
    fun runProjectSearch() = searchAndCheckpointCoordinator.runProjectSearch()
    fun replaceSingleMatch() = searchAndCheckpointCoordinator.replaceSingleMatch()
    fun replaceAllInProject() = searchAndCheckpointCoordinator.replaceAllInProject()
    fun loadCheckpoints() = searchAndCheckpointCoordinator.loadCheckpoints()
    fun createManualCheckpoint(label: String, notes: String = "") = searchAndCheckpointCoordinator.createManualCheckpoint(label, notes)
    fun restoreCheckpoint(checkpoint: CodeCheckpoint) = searchAndCheckpointCoordinator.restoreCheckpoint(checkpoint)
    fun deleteCheckpoint(checkpoint: CodeCheckpoint) = searchAndCheckpointCoordinator.deleteCheckpoint(checkpoint)
    fun previewCheckpointDiff(checkpoint: CodeCheckpoint) = searchAndCheckpointCoordinator.previewCheckpointDiff(checkpoint)
    fun closeCheckpointDiffDialog() = searchAndCheckpointCoordinator.closeCheckpointDiffDialog()

    // Developer QoL Suite
    fun refreshDocumentSymbols() {
        val tab = _uiState.value.activeTab ?: return
        if (!tab.name.endsWith(".py", ignoreCase = true)) {
            _uiState.update { it.copy(activeDocumentSymbols = emptyList()) }
            return
        }
        val symbols = PythonCompletionEngine.parseDocumentSymbols(tab.content)
        _uiState.update { it.copy(activeDocumentSymbols = symbols) }
    }

    fun toggleSymbolOutline(show: Boolean? = null) {
        val next = show ?: !_uiState.value.showSymbolOutlineDialog
        if (next) refreshDocumentSymbols()
        _uiState.update { it.copy(showSymbolOutlineDialog = next) }
    }

    fun jumpToDocumentSymbol(symbol: DocumentSymbol) {
        _uiState.update { cur ->
            val idx = cur.activeTabIndex
            if (idx !in cur.openTabs.indices) return@update cur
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
            val relPath = findFileNodeByName(_uiState.value.fileTree, fileName)?.relativePath ?: fileName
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

    // Git Operations & Cloud Sync
    fun refreshGitStatus() = gitAndSyncCoordinator.refreshGitStatus()
    fun initGitRepo() = gitAndSyncCoordinator.initGitRepo()
    fun cloneGitRepo(remoteUrl: String, folderName: String) = gitAndSyncCoordinator.cloneGitRepo(remoteUrl, folderName)
    fun selectGitDiff(path: String) = gitAndSyncCoordinator.selectGitDiff(path)
    fun commitGitChanges(message: String) = gitAndSyncCoordinator.commitGitChanges(message)
    fun pullGitChanges() = gitAndSyncCoordinator.pullGitChanges()
    fun pushGitChanges(remoteUrl: String) = gitAndSyncCoordinator.pushGitChanges(remoteUrl)
    fun syncNowWithCloud() = gitAndSyncCoordinator.syncNowWithCloud()
    fun pullSettingsFromCloud() = gitAndSyncCoordinator.pullSettingsFromCloud()
    fun resolveSyncConflict(conflict: SyncConflict, choice: ConflictResolutionChoice) =
        gitAndSyncCoordinator.resolveSyncConflict(conflict, choice)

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

    internal fun disposeForTest() {
        autoSaveJob?.cancel()
        lintJob?.cancel()
        pygameSession.closeWindow()
        viewModelScope.cancel()
    }
}
