package de.henni9000.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.henni9000.model.BottomPaneTab
import de.henni9000.model.DebugRunState
import de.henni9000.model.EditorTab
import de.henni9000.model.ToolbarActionType
import de.henni9000.model.WorkspaceFileNode
import de.henni9000.ui.components.AppUpdateDialog
import de.henni9000.ui.components.BinaryFileInspectDialog
import de.henni9000.ui.components.BottomToolPane
import de.henni9000.ui.components.CheckpointDiffDialog
import de.henni9000.ui.components.CodingToolbar
import de.henni9000.ui.components.CollapsedSideToolRail
import de.henni9000.ui.components.DeviceFileExplorerDialog
import de.henni9000.ui.components.DocsAndSnippetsDialog
import de.henni9000.ui.components.EditorBridge
import de.henni9000.ui.components.ImagePreviewDialog
import de.henni9000.ui.components.PackageVersionPickerDialog
import de.henni9000.ui.components.ProjectManagerDialog
import de.henni9000.ui.components.PygameWindowDialog
import de.henni9000.ui.components.RunConfigurationDialog
import de.henni9000.ui.components.SidebarDrawerContent
import de.henni9000.ui.components.SoraEditorView
import de.henni9000.ui.components.SymbolOutlineDialog
import de.henni9000.ui.theme.JetBrainsMonoFontFamily
import de.henni9000.ui.theme.SlateBg
import de.henni9000.ui.theme.SlateBorder
import de.henni9000.ui.theme.SlateDimGray
import de.henni9000.ui.theme.SlateLightGray
import de.henni9000.ui.theme.SlateMutedGray
import de.henni9000.ui.theme.SlateSurface
import de.henni9000.ui.theme.SlateSurfaceContainer
import de.henni9000.ui.theme.SlateSurfaceHigh
import de.henni9000.ui.theme.SlateWhite
import de.henni9000.update.AppUpdateDownloader
import de.henni9000.update.UpdateCheckResult
import de.henni9000.viewmodel.IdeUiState
import de.henni9000.viewmodel.IdeViewModel
import kotlinx.coroutines.launch

private enum class ActiveInputModal {
    NONE, NEW_FILE, NEW_FOLDER, NEW_PROJECT, RENAME_NODE, RENAME_PROJECT
}

@Composable
fun IdeWorkspaceScreen(
    viewModel: IdeViewModel,
    userEmail: String?,
    isSigningIn: Boolean = false,
    authErrorMessage: String? = null,
    onGoogleSignInClicked: () -> Unit,
    onSignOutClicked: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val bgStatus by viewModel.backgroundStatus.collectAsStateWithLifecycle()
    val pygameFrame by viewModel.pygameFrameState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val editorBridge = remember { EditorBridge() }

    var activeModal by remember { mutableStateOf(ActiveInputModal.NONE) }
    var nodeToRename by remember { mutableStateOf<WorkspaceFileNode?>(null) }
    var projectToRename by remember { mutableStateOf<String?>(null) }
    var pendingCreatePrefix by remember { mutableStateOf("") }
    var pendingImportTargetDir by remember { mutableStateOf("") }
    var pendingZipAsNewProject by remember { mutableStateOf(false) }
    var showProjectManager by remember { mutableStateOf(false) }

    val safLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            viewModel.openSafFolder(uri)
        }
    }

    val importFilesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importSafFiles(uris, pendingImportTargetDir)
        }
    }

    val importFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            viewModel.importSafFolder(uri, pendingImportTargetDir)
        }
    }

    val importProjectFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            viewModel.importSafFolderAsProject(uri)
        }
    }

    val importZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.importSafZip(uri, asNewProject = pendingZipAsNewProject, targetRelativeDir = pendingImportTargetDir)
        }
    }

    val importExtensionZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.installExtensionFromZipUri(uri)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.runActiveScript(debug = false, background = true)
    }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.onUnknownSourcesSettingsReturned(context)
    }

    fun safeLaunch(block: () -> Unit) {
        runCatching(block).onFailure {
            viewModel.showInfoSnackbar("No compatible file or folder picker app is available on this device.")
        }
    }

    fun launchBackgroundExecution() {
        editorBridge.flushPendingContentChange()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                viewModel.runActiveScript(debug = false, background = true)
            } else {
                safeLaunch { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
        } else {
            viewModel.runActiveScript(debug = false, background = true)
        }
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    if (state.zenMode) {
        BackHandler { viewModel.toggleZenMode() }
    }

    val paletteCommands = remember(state.activeTab, userEmail, state.settings.commentShortcutAtLineStart, state.settings.tabWidth) {
        listOf(
            PaletteCommand("run", "Run Active Script", "Ctrl+R") {
                editorBridge.flushPendingContentChange()
                viewModel.runActiveScript()
            },
            PaletteCommand("debug", "Debug with Breakpoints", "F5") {
                editorBridge.flushPendingContentChange()
                viewModel.runActiveScript(debug = true)
            },
            PaletteCommand("bg", "Run in Background Service", "") { launchBackgroundExecution() },
            PaletteCommand("save", "Save Active File", "Ctrl+S") {
                editorBridge.flushPendingContentChange()
                viewModel.saveActiveFile()
            },
            PaletteCommand("devicefiles", "Browse Device Files Anywhere", "") { viewModel.setShowDeviceExplorer(true) },
            PaletteCommand("share", "Share / Open With External App", "") {
                editorBridge.flushPendingContentChange()
                viewModel.createShareActiveFileIntent()?.let { runCatching { context.startActivity(it) } }
            },
            PaletteCommand("autoimport", "Auto-Add Missing Imports", "") {
                editorBridge.flushPendingContentChange()
                viewModel.autoAddMissingImports()
            },
            PaletteCommand("format", "Format Code (PEP 8)", "") {
                editorBridge.flushPendingContentChange()
                viewModel.formatActiveFile()
            },
            PaletteCommand("comment", "Toggle Line Comment (#)", "") {
                editorBridge.applyToolbarAction(
                    ToolbarActionType.INSERT,
                    "#",
                    state.settings.tabWidth,
                    state.settings.commentShortcutAtLineStart
                )
            },
            PaletteCommand("dup", "Duplicate Current Line", "") {
                editorBridge.applyToolbarAction(ToolbarActionType.DUPLICATE_LINE, "", state.settings.tabWidth)
            },
            PaletteCommand("delline", "Delete Current Line", "") {
                editorBridge.applyToolbarAction(ToolbarActionType.DELETE_LINE, "", state.settings.tabWidth)
            },
            PaletteCommand("search", "Project Search & Replace", "Ctrl+F") {
                viewModel.selectBottomPaneTab(BottomPaneTab.SEARCH)
            },
            PaletteCommand("outline", "Document Symbol Outline", "") {
                viewModel.toggleSymbolOutline(true)
            },
            PaletteCommand("runconfig", "Configure Run Args & Env", "") {
                viewModel.toggleRunConfig(true)
            },
            PaletteCommand("devtools", "Open Regex & JSON Dev Tools", "") {
                viewModel.selectBottomPaneTab(BottomPaneTab.DEV_TOOLS)
            },
            PaletteCommand("checkpoint", "Save Manual Code Checkpoint", "") {
                viewModel.createManualCheckpoint("Manual (${state.activeTab?.name ?: "snapshot"})")
            },
            PaletteCommand("tpl_boids", "New Pygame Boids Sprites Demo", "") { viewModel.createFileFromTemplate("pygame_boids") },
            PaletteCommand("tpl_pygame", "New Pygame Bounce Demo", "") { viewModel.createFileFromTemplate("pygame_demo") },
            PaletteCommand("tpl_pillow", "New Pillow Art Template", "") { viewModel.createFileFromTemplate("pillow_art") },
            PaletteCommand("import_files", "Import Files into Project...", "") {
                pendingImportTargetDir = ""
                safeLaunch { importFilesLauncher.launch(arrayOf("*/*")) }
            },
            PaletteCommand("import_folder", "Import Folder (e.g. textures/)...", "") {
                pendingImportTargetDir = ""
                safeLaunch { importFolderLauncher.launch(null) }
            },
            PaletteCommand("import_zip", "Import ZIP as New Project...", "") {
                pendingImportTargetDir = ""
                pendingZipAsNewProject = true
                safeLaunch { importZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")) }
            },
            PaletteCommand("manage_projects", "Manage Projects...", "") { showProjectManager = true },
            PaletteCommand("refresh", "Refresh Workspace Files", "") { viewModel.refreshWorkspaceFiles() },
            PaletteCommand("docs", "Docs & Code Snippets Hub", "") { viewModel.openDocsHub("") },
            PaletteCommand("zen", "Toggle Zen Mode", "") { viewModel.toggleZenMode() },
            PaletteCommand("sync", "Open Cloud Sync Center", "") { viewModel.setShowSyncSheet(true) },
            PaletteCommand("updates", "Check for App Updates (${state.appVersion.formattedTag})", "") { viewModel.openUpdateDialog() },
            PaletteCommand("settings", "Open IDE Settings", "") { viewModel.setShowSettings(true) },
            PaletteCommand("newfile", "Create New File", "") {
                pendingCreatePrefix = ""
                activeModal = ActiveInputModal.NEW_FILE
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBg)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when {
                        event.isCtrlPressed && event.key == Key.S -> {
                            editorBridge.flushPendingContentChange()
                            viewModel.saveActiveFile()
                            true
                        }
                        event.isCtrlPressed && event.key == Key.R -> {
                            editorBridge.flushPendingContentChange()
                            viewModel.runActiveScript()
                            true
                        }
                        event.isCtrlPressed && event.key == Key.P -> {
                            viewModel.setShowCommandPalette(true); true
                        }
                        event.isCtrlPressed && event.key == Key.F -> {
                            viewModel.selectBottomPaneTab(BottomPaneTab.SEARCH); true
                        }
                        event.key == Key.F5 -> {
                            viewModel.runActiveScript(debug = true); true
                        }
                        else -> false
                    }
                } else false
            }
    ) {
        val isWideScreen = maxWidth >= 720.dp

        @Composable
        fun renderSidebar(onNodeOpened: () -> Unit) {
            SidebarDrawerContent(
                state = state,
                onSelectSection = viewModel::selectSidebarSection,
                onOpenFile = { node ->
                    editorBridge.flushPendingContentChange()
                    viewModel.openFileNode(node)
                    onNodeOpened()
                },
                onRunFileNode = { node ->
                    editorBridge.flushPendingContentChange()
                    viewModel.runFileNode(node)
                    onNodeOpened()
                },
                onRequestNewFile = { targetDir ->
                    pendingCreatePrefix = if (targetDir.isNotBlank()) "${targetDir.trimEnd('/')}/" else ""
                    activeModal = ActiveInputModal.NEW_FILE
                },
                onRequestNewFolder = { targetDir ->
                    pendingCreatePrefix = if (targetDir.isNotBlank()) "${targetDir.trimEnd('/')}/" else ""
                    activeModal = ActiveInputModal.NEW_FOLDER
                },
                onRequestNewProject = { activeModal = ActiveInputModal.NEW_PROJECT },
                onRequestManageProjects = { showProjectManager = true },
                onRequestImportFiles = { targetDir ->
                    pendingImportTargetDir = targetDir
                    safeLaunch { importFilesLauncher.launch(arrayOf("*/*")) }
                },
                onRequestImportFolder = { targetDir ->
                    pendingImportTargetDir = targetDir
                    safeLaunch { importFolderLauncher.launch(null) }
                },
                onRequestImportZip = { asNewProject ->
                    pendingImportTargetDir = ""
                    pendingZipAsNewProject = asNewProject
                    safeLaunch { importZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")) }
                },
                onRequestImportFolderAsProject = {
                    safeLaunch { importProjectFolderLauncher.launch(null) }
                },
                onRefreshFiles = viewModel::refreshWorkspaceFiles,
                onCreateTemplate = viewModel::createFileFromTemplate,
                onSwitchProject = viewModel::switchOrCreateProject,
                onOpenSafFolder = { safeLaunch { safLauncher.launch(null) } },
                onOpenDeviceExplorer = {
                    viewModel.setShowDeviceExplorer(true)
                    onNodeOpened()
                },
                onRequestRenameNode = { node ->
                    nodeToRename = node
                    activeModal = ActiveInputModal.RENAME_NODE
                },
                onDeleteNode = viewModel::deleteFile,
                onSwitchEnvironment = viewModel::switchEnvironment,
                onCreateVenv = viewModel::createVirtualEnv,
                onInstallPackage = viewModel::installPackageByName,
                onInspectPackageVersions = viewModel::inspectPackageVersions,
                onRefreshConnectivity = viewModel::refreshConnectivity,
                onUninstallPackage = viewModel::uninstallPackage,
                onExportRequirements = viewModel::exportRequirementsTxt,
                onInitGit = viewModel::initGitRepo,
                onCloneGit = viewModel::cloneGitRepo,
                onRefreshGit = viewModel::refreshGitStatus,
                onCommitGit = viewModel::commitGitChanges,
                onPullGit = viewModel::pullGitChanges,
                onPushGit = viewModel::pushGitChanges,
                onSelectGitDiff = viewModel::selectGitDiff,
                onCreateCheckpoint = { label -> viewModel.createManualCheckpoint(label) },
                onPreviewCheckpointDiff = viewModel::previewCheckpointDiff,
                onRestoreCheckpoint = viewModel::restoreCheckpoint,
                onDeleteCheckpoint = viewModel::deleteCheckpoint,
                onOpenSettings = { viewModel.setShowSettings(true); onNodeOpened() },
                onToggleExtension = viewModel::toggleExtension,
                onSelectExtensionTab = viewModel::setSelectedExtensionTab,
                onFetchCommunityExtensions = viewModel::fetchCommunityExtensions,
                onInstallCommunityExtension = viewModel::installExtensionFromCommunity,
                onUninstallCustomExtension = viewModel::uninstallCustomExtension,
                onSideloadExtensionZip = {
                    safeLaunch {
                        importExtensionZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*"))
                    }
                }
            )
        }

        @Composable
        fun WorkspaceBody(onMenuClick: () -> Unit) {
            Scaffold(
                containerColor = SlateBg,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    if (!state.zenMode) {
                        IdeTopBar(
                            state = state,
                            isSignedIn = userEmail != null,
                            onMenuClick = onMenuClick,
                            onRun = {
                                editorBridge.flushPendingContentChange()
                                viewModel.runActiveScript(debug = false, background = false)
                            },
                            onStop = viewModel::stopScriptExecution,
                            onDebug = {
                                editorBridge.flushPendingContentChange()
                                viewModel.runActiveScript(debug = true, background = false)
                            },
                            onToggleTerminal = {
                                if (state.isBottomPaneExpanded && state.bottomPaneTab == BottomPaneTab.TERMINAL) {
                                    viewModel.toggleBottomPaneExpanded()
                                } else {
                                    viewModel.selectBottomPaneTab(BottomPaneTab.TERMINAL)
                                }
                            },
                            onRunBackground = { launchBackgroundExecution() },
                            onCommandPalette = { viewModel.setShowCommandPalette(true) },
                            onOpenSymbolOutline = { viewModel.toggleSymbolOutline(true) },
                            onOpenRunConfig = { viewModel.toggleRunConfig(true) },
                            onOpenDocsHub = { viewModel.openDocsHub("") },
                            onOpenDeviceExplorer = { viewModel.setShowDeviceExplorer(true) },
                            onShareFile = {
                                editorBridge.flushPendingContentChange()
                                val intent = viewModel.createShareActiveFileIntent()
                                if (intent != null) {
                                    runCatching { context.startActivity(intent) }
                                } else {
                                    viewModel.showInfoSnackbar("Save or select a local file to share")
                                }
                            },
                            onToggleZen = viewModel::toggleZenMode,
                            onOpenSync = { viewModel.setShowSyncSheet(true) },
                            onCheckUpdates = viewModel::openUpdateDialog,
                            onOpenSettings = { viewModel.setShowSettings(true) }
                        )
                    }
                },
                bottomBar = {
                    CodingToolbar(
                        toolbarKeyIds = state.settings.toolbarKeyIds,
                        tabWidth = state.settings.tabWidth,
                        onAction = { action, insert ->
                            val applied = editorBridge.applyToolbarAction(
                                action,
                                insert,
                                state.settings.tabWidth,
                                state.settings.commentShortcutAtLineStart
                            )
                            if (!applied) {
                                viewModel.showInfoSnackbar(
                                    if (state.activeTab == null) "Open a file to use coding shortcuts"
                                    else "File is read-only"
                                )
                            }
                        },
                        onToggleKeyboard = { isImeVisible ->
                            editorBridge.toggleSoftKeyboard(isImeVisible)
                        },
                        onOpenCustomize = { viewModel.setShowSettings(true) }
                    )
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (isWideScreen && !state.zenMode && state.activeSidebarExpandedOnTablet) {
                        Box(
                            modifier = Modifier
                                .width(256.dp)
                                .fillMaxHeight()
                        ) {
                            renderSidebar(onNodeOpened = {})
                        }
                        VerticalDivider(thickness = 0.5.dp, color = SlateBorder)
                    }

                    if (isWideScreen && !state.zenMode) {
                        // Tablet / Foldable split-view: Editor on left, BottomToolPane on right
                        Column(modifier = Modifier.weight(1.12f).fillMaxHeight()) {
                            EditorTabStrip(
                                tabs = state.openTabs,
                                activeIndex = state.activeTabIndex,
                                onSelectTab = { idx ->
                                    editorBridge.flushPendingContentChange()
                                    viewModel.selectTab(idx)
                                },
                                onCloseTab = { idx ->
                                    editorBridge.flushPendingContentChange()
                                    viewModel.closeTab(idx)
                                }
                            )
                            EditorBreadcrumbBar(
                                tab = state.activeTab,
                                hasRunArgs = state.settings.activeRunArgs.isNotBlank() || state.settings.activeRunEnv.isNotBlank(),
                                onOpenSymbolOutline = { viewModel.toggleSymbolOutline(true) },
                                onOpenRunConfig = { viewModel.toggleRunConfig(true) }
                            )
                            ActiveEditorArea(
                                state = state,
                                editorBridge = editorBridge,
                                viewModel = viewModel,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        VerticalDivider(thickness = 0.5.dp, color = SlateBorder)
                        if (state.isBottomPaneExpanded) {
                            Box(
                                modifier = Modifier
                                    .weight(1.0f)
                                    .fillMaxHeight()
                            ) {
                                BottomToolPane(
                                    state = state,
                                    backgroundStatus = bgStatus,
                                    onSelectTab = viewModel::selectBottomPaneTab,
                                    onToggleExpanded = viewModel::toggleBottomPaneExpanded,
                                    onSubmitRepl = viewModel::submitReplCommand,
                                    onSubmitStdinInput = viewModel::submitStdinInput,
                                    onSendStdinEof = viewModel::sendStdinEof,
                                    onClearTerminal = viewModel::clearTerminal,
                                    onStopBackground = viewModel::stopBackgroundScript,
                                    onDebugCommand = viewModel::sendDebugCommand,
                                    onAddWatch = viewModel::addWatchExpression,
                                    onJumpToLine = { line, col -> editorBridge.jumpToLine(line, col) },
                                    onUpdateSearch = viewModel::updateSearchParams,
                                    onToggleReplaceRow = viewModel::toggleReplaceRow,
                                    onStepSearchMatch = viewModel::stepSearchMatch,
                                    onReplaceSingle = viewModel::replaceSingleMatch,
                                    onReplaceAll = viewModel::replaceAllInProject,
                                    onOpenSearchMatch = { match ->
                                        viewModel.jumpToSearchMatch(match)
                                        editorBridge.jumpToLine(match.lineNumber, match.startColumn)
                                    },
                                    onTerminalLineClick = viewModel::handleTerminalLineClick,
                                    onNavigateReplHistory = viewModel::navigateReplHistory,
                                    onRegexPatternChange = viewModel::setRegexTesterPattern,
                                    onRegexInputChange = viewModel::setRegexTesterInput,
                                    onJsonInputChange = viewModel::setJsonFormatterInput,
                                    onFormatJson = viewModel::formatJson,
                                    modifier = Modifier.fillMaxSize(),
                                    isSidePane = true
                                )
                            }
                        } else {
                            CollapsedSideToolRail(
                                activeTab = state.bottomPaneTab,
                                diagnosticsCount = state.diagnostics.size,
                                searchCount = state.searchResults.size,
                                isDebuggerPaused = state.debuggerState.runState == DebugRunState.PAUSED,
                                isScriptRunning = state.isScriptRunning,
                                onExpand = viewModel::toggleBottomPaneExpanded,
                                onSelectTab = viewModel::selectBottomPaneTab
                            )
                        }
                    } else {
                        // Phone / Zen vertical layout
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (state.zenMode) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .statusBarsPadding()
                                        .background(SlateBg)
                                        .padding(horizontal = 12.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = state.activeTab?.relativePath ?: state.activeProjectName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = SlateLightGray,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (state.isScriptRunning) {
                                            IconButton(onClick = viewModel::stopScriptExecution, modifier = Modifier.size(48.dp)) {
                                                Icon(Icons.Outlined.Stop, contentDescription = "Stop script", tint = SlateWhite, modifier = Modifier.size(20.dp))
                                            }
                                        } else {
                                            IconButton(onClick = { viewModel.runActiveScript() }, modifier = Modifier.size(48.dp)) {
                                                Icon(Icons.Outlined.PlayArrow, contentDescription = "Run script", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                            }
                                        }
                                        IconButton(onClick = viewModel::toggleZenMode, modifier = Modifier.size(48.dp)) {
                                            Icon(Icons.Outlined.FullscreenExit, contentDescription = "Exit Zen mode", tint = SlateMutedGray, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                }
                            } else {
                                EditorTabStrip(
                                    tabs = state.openTabs,
                                    activeIndex = state.activeTabIndex,
                                    onSelectTab = { idx ->
                                        editorBridge.flushPendingContentChange()
                                        viewModel.selectTab(idx)
                                    },
                                    onCloseTab = { idx ->
                                        editorBridge.flushPendingContentChange()
                                        viewModel.closeTab(idx)
                                    }
                                )
                                EditorBreadcrumbBar(
                                    tab = state.activeTab,
                                    hasRunArgs = state.settings.activeRunArgs.isNotBlank() || state.settings.activeRunEnv.isNotBlank(),
                                    onOpenSymbolOutline = { viewModel.toggleSymbolOutline(true) },
                                    onOpenRunConfig = { viewModel.toggleRunConfig(true) }
                                )
                            }

                            ActiveEditorArea(
                                state = state,
                                editorBridge = editorBridge,
                                viewModel = viewModel,
                                modifier = Modifier
                                    .weight(if (!state.zenMode && state.isBottomPaneExpanded) 0.58f else 1f)
                                    .fillMaxWidth()
                            )

                            if (!state.zenMode) {
                                BottomToolPane(
                                    state = state,
                                    backgroundStatus = bgStatus,
                                    onSelectTab = viewModel::selectBottomPaneTab,
                                    onToggleExpanded = viewModel::toggleBottomPaneExpanded,
                                    onSubmitRepl = viewModel::submitReplCommand,
                                    onSubmitStdinInput = viewModel::submitStdinInput,
                                    onSendStdinEof = viewModel::sendStdinEof,
                                    onClearTerminal = viewModel::clearTerminal,
                                    onStopBackground = viewModel::stopBackgroundScript,
                                    onDebugCommand = viewModel::sendDebugCommand,
                                    onAddWatch = viewModel::addWatchExpression,
                                    onJumpToLine = { line, col -> editorBridge.jumpToLine(line, col) },
                                    onUpdateSearch = viewModel::updateSearchParams,
                                    onToggleReplaceRow = viewModel::toggleReplaceRow,
                                    onStepSearchMatch = viewModel::stepSearchMatch,
                                    onReplaceSingle = viewModel::replaceSingleMatch,
                                    onReplaceAll = viewModel::replaceAllInProject,
                                    onOpenSearchMatch = { match ->
                                        viewModel.jumpToSearchMatch(match)
                                        editorBridge.jumpToLine(match.lineNumber, match.startColumn)
                                    },
                                    onTerminalLineClick = viewModel::handleTerminalLineClick,
                                    onNavigateReplHistory = viewModel::navigateReplHistory,
                                    onRegexPatternChange = viewModel::setRegexTesterPattern,
                                    onRegexInputChange = viewModel::setRegexTesterInput,
                                    onJsonInputChange = viewModel::setJsonFormatterInput,
                                    onFormatJson = viewModel::formatJson,
                                    modifier = if (state.isBottomPaneExpanded) {
                                        Modifier.weight(0.42f).fillMaxWidth()
                                    } else {
                                        Modifier.wrapContentHeight().fillMaxWidth()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isWideScreen) {
            WorkspaceBody(onMenuClick = viewModel::toggleTabletSidebar)
        } else {
            if (drawerState.isOpen) {
                BackHandler { scope.launch { drawerState.close() } }
            }
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = !state.zenMode && (drawerState.isOpen || drawerState.isAnimationRunning),
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = SlateSurface,
                        modifier = Modifier
                            .width(310.dp)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) {
                        renderSidebar(onNodeOpened = { scope.launch { drawerState.close() } })
                    }
                }
            ) {
                WorkspaceBody(onMenuClick = { scope.launch { drawerState.open() } })
            }
        }
    }

    if (state.showSettingsScreen) {
        BackHandler { viewModel.setShowSettings(false) }
        SettingsScreen(
            settings = state.settings,
            gitToken = state.gitToken,
            currentVersion = state.appVersion,
            updateState = state.updateState,
            onUpdateSettings = viewModel::updateSettings,
            onUpdateGitToken = viewModel::updateGitToken,
            onResetToolbarKeys = viewModel::resetToolbarKeysToDefault,
            onCheckUpdates = { viewModel.checkForAppUpdates(manual = true) },
            onOpenUpdateUrl = { url ->
                if (url.endsWith(".apk", ignoreCase = true)) {
                    val targetTag = (state.updateState as? UpdateCheckResult.UpdateAvailable)
                        ?.release?.version?.formattedTag
                        ?: state.appVersion.formattedTag
                    viewModel.startDirectApkUpdate(context, url, targetTag)
                    return@SettingsScreen
                }
                val intent = viewModel.createOpenUpdateIntent(url)
                if (intent != null) {
                    runCatching { context.startActivity(intent) }
                } else {
                    viewModel.showInfoSnackbar("Invalid release URL")
                }
            },
            onClose = { viewModel.setShowSettings(false) }
        )
    }
    }

    // Modals & Dialogs
    if (state.showSyncSheet) {
        SyncCenterDialog(
            userEmail = userEmail,
            syncState = state.syncState,
            cloudProjects = state.cloudProjects,
            isSigningIn = isSigningIn,
            authErrorMessage = authErrorMessage,
            onSignInClicked = onGoogleSignInClicked,
            onSignOutClicked = onSignOutClicked,
            onSyncNow = viewModel::syncNowWithCloud,
            onRestoreSettings = viewModel::pullSettingsFromCloud,
            onResolveConflict = viewModel::resolveSyncConflict,
            onClose = { viewModel.setShowSyncSheet(false) }
        )
    }

    if (state.showCommandPalette) {
        CommandPaletteModal(
            commands = paletteCommands,
            onJumpToLine = { line -> editorBridge.jumpToLine(line, 1) },
            onDismiss = { viewModel.setShowCommandPalette(false) }
        )
    }

    if (pygameFrame.isOpen) {
        PygameWindowDialog(
            frameState = pygameFrame,
            onTouchEvent = viewModel::sendPygameTouch,
            onKeyEvent = viewModel::sendPygameKey,
            onSaveSnapshot = viewModel::savePygameSnapshot,
            onCloseWindow = viewModel::closePygameWindow
        )
    }

    state.previewImageFile?.let { imgFile ->
        ImagePreviewDialog(
            imageFile = imgFile,
            onDismiss = viewModel::dismissImagePreview
        )
    }

    state.missingImportPrompt?.let { prompt ->
        MissingImportDialog(
            prompt = prompt,
            onInstallAndRun = { viewModel.confirmInstallMissingImports(prompt) },
            onSkipAndRun = { viewModel.skipMissingImportsAndRun(prompt) },
            onDismiss = viewModel::dismissMissingImportPrompt
        )
    }

    if (state.showDeviceExplorer) {
        DeviceFileExplorerDialog(
            deviceFileRepo = viewModel.deviceFileRepo,
            workspacesRoot = viewModel.workspacesRoot,
            onOpenDeviceFile = { file -> viewModel.openDeviceFile(file) },
            onImportDeviceEntry = { file, asNewProject ->
                viewModel.importDeviceFileOrFolder(file, asNewProject = asNewProject)
            },
            onOpenSafDocumentUri = { uri -> viewModel.openExternalUri(uri) },
            onDismiss = { viewModel.setShowDeviceExplorer(false) }
        )
    }

    if (showProjectManager) {
        ProjectManagerDialog(
            state = state,
            onSwitchProject = viewModel::switchOrCreateProject,
            onRenameProject = { oldName ->
                projectToRename = oldName
                activeModal = ActiveInputModal.RENAME_PROJECT
            },
            onDeleteProject = viewModel::deleteProject,
            onNewProject = { activeModal = ActiveInputModal.NEW_PROJECT },
            onImportFolderAsProject = { safeLaunch { importProjectFolderLauncher.launch(null) } },
            onImportZipAsProject = {
                pendingImportTargetDir = ""
                pendingZipAsNewProject = true
                safeLaunch { importZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")) }
            },
            onOpenSafFolder = { safeLaunch { safLauncher.launch(null) } },
            onDismiss = { showProjectManager = false }
        )
    }

    state.binaryInspectFile?.let { binFile ->
        BinaryFileInspectDialog(
            file = binFile,
            deviceFileRepo = viewModel.deviceFileRepo,
            onForceOpenAsText = { viewModel.openDeviceFile(binFile, forceText = true) },
            onDismiss = viewModel::dismissBinaryInspect
        )
    }

    state.quickDocEntry?.let { doc ->
        QuickDocDialog(
            doc = doc,
            onInsertExample = if (state.activeTab != null && state.activeTab?.isReadOnly == false) {
                { exampleCode -> editorBridge.insertSnippet(exampleCode) }
            } else null,
            onOpenDocsHub = { viewModel.openDocsHub(doc.symbol) },
            onDismiss = viewModel::dismissQuickDoc
        )
    }

    if (state.showDocsHub) {
        DocsAndSnippetsDialog(
            initialQuery = state.docsHubInitialQuery,
            hasActiveEditableTab = state.activeTab != null && state.activeTab?.isReadOnly == false,
            onInsertSnippet = { code ->
                if (!editorBridge.insertSnippet(code)) {
                    viewModel.showInfoSnackbar("Open an editable file to insert snippet")
                }
            },
            onDismiss = viewModel::dismissDocsHub
        )
    }

    val availableUpdate = state.updateState as? UpdateCheckResult.UpdateAvailable
    if (state.showUpdateDialog && availableUpdate != null) {
        AppUpdateDialog(
            currentVersion = availableUpdate.currentVersion,
            release = availableUpdate.release,
            installState = state.apkInstallState,
            onInstallApk = { url, tag ->
                viewModel.startDirectApkUpdate(context, url, tag)
            },
            onSaveToDownloads = { url, tag ->
                viewModel.startSaveApkToDownloads(context, url, tag)
            },
            onRequestInstallPermission = {
                runCatching {
                    unknownSourcesLauncher.launch(AppUpdateDownloader.createUnknownSourcesSettingsIntent(context))
                }.onFailure {
                    viewModel.showInfoSnackbar("Unable to open install permission settings")
                }
            },
            onRetryInstall = {
                viewModel.retryInstallPendingApk(context)
            },
            onCancelDownload = viewModel::cancelApkUpdateDownload,
            onOpenReleasePage = { url ->
                val intent = viewModel.createOpenUpdateIntent(url)
                if (intent != null) {
                    runCatching { context.startActivity(intent) }
                }
            },
            onDismiss = {
                viewModel.dismissUpdateDialog()
                viewModel.resetApkInstallState()
            }
        )
    }

    val diffCp = state.selectedCheckpointForDiff
    if (state.showCheckpointDiffDialog && diffCp != null) {
        CheckpointDiffDialog(
            checkpoint = diffCp,
            diffLines = state.checkpointDiffLines,
            onRestore = { viewModel.restoreCheckpoint(diffCp) },
            onDismiss = viewModel::closeCheckpointDiffDialog
        )
    }

    val pkgToInspect = state.selectedPackageForVersionInstall
    if (state.showPackageVersionDialog && pkgToInspect != null) {
        PackageVersionPickerDialog(
            packageName = pkgToInspect,
            isLoading = state.isCheckingPackageVersions,
            releases = state.packageVersionResults,
            warnings = state.packageCompatibilityWarnings,
            onInstallVersion = { version -> viewModel.installSelectedPackageVersion(pkgToInspect, version) },
            onDismiss = viewModel::closePackageVersionDialog
        )
    }

    if (state.showSymbolOutlineDialog) {
        SymbolOutlineDialog(
            fileName = state.activeTab?.name ?: "File",
            symbols = state.activeDocumentSymbols,
            onSelectSymbol = { sym ->
                viewModel.jumpToDocumentSymbol(sym)
                editorBridge.jumpToLine(sym.startLine, sym.startColumn)
            },
            onDismiss = { viewModel.toggleSymbolOutline(false) }
        )
    }

    if (state.showRunConfigDialog) {
        RunConfigurationDialog(
            initialArgs = state.settings.activeRunArgs,
            initialEnv = state.settings.activeRunEnv,
            onSave = viewModel::saveRunConfig,
            onDismiss = { viewModel.toggleRunConfig(false) }
        )
    }

    when (activeModal) {
        ActiveInputModal.NEW_FILE -> TextInputDialog(
            title = "New File",
            placeholder = "e.g. app.py or utils/helpers.py",
            initialValue = pendingCreatePrefix,
            confirmLabel = "Create",
            onConfirm = { path ->
                viewModel.createNewFile(path)
                pendingCreatePrefix = ""
                activeModal = ActiveInputModal.NONE
            },
            onDismiss = {
                pendingCreatePrefix = ""
                activeModal = ActiveInputModal.NONE
            }
        )
        ActiveInputModal.NEW_FOLDER -> TextInputDialog(
            title = "New Folder",
            placeholder = "e.g. textures or core/models",
            initialValue = pendingCreatePrefix,
            confirmLabel = "Create",
            onConfirm = { path ->
                viewModel.createNewFolder(path)
                pendingCreatePrefix = ""
                activeModal = ActiveInputModal.NONE
            },
            onDismiss = {
                pendingCreatePrefix = ""
                activeModal = ActiveInputModal.NONE
            }
        )
        ActiveInputModal.NEW_PROJECT -> TextInputDialog(
            title = "New Python Project",
            placeholder = "e.g. boids_simulation",
            confirmLabel = "Create",
            onConfirm = { name ->
                viewModel.switchOrCreateProject(name)
                activeModal = ActiveInputModal.NONE
            },
            onDismiss = { activeModal = ActiveInputModal.NONE }
        )
        ActiveInputModal.RENAME_NODE -> nodeToRename?.let { node ->
            TextInputDialog(
                title = "Rename ${node.name}",
                placeholder = "New file or folder name",
                initialValue = node.name,
                confirmLabel = "Rename",
                onConfirm = { newName ->
                    viewModel.renameFile(node, newName)
                    activeModal = ActiveInputModal.NONE
                },
                onDismiss = { activeModal = ActiveInputModal.NONE }
            )
        }
        ActiveInputModal.RENAME_PROJECT -> projectToRename?.let { oldName ->
            TextInputDialog(
                title = "Rename Project $oldName",
                placeholder = "New project name",
                initialValue = oldName,
                confirmLabel = "Rename",
                onConfirm = { newName ->
                    viewModel.renameProject(oldName, newName)
                    projectToRename = null
                    activeModal = ActiveInputModal.NONE
                },
                onDismiss = {
                    projectToRename = null
                    activeModal = ActiveInputModal.NONE
                }
            )
        }
        ActiveInputModal.NONE -> Unit
    }
}

@Composable
private fun ActiveEditorArea(
    state: IdeUiState,
    editorBridge: EditorBridge,
    viewModel: IdeViewModel,
    modifier: Modifier = Modifier
) {
    val activeTab = state.activeTab
    if (activeTab == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(SlateBg)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Terminal, contentDescription = null, tint = SlateMutedGray, modifier = Modifier.size(34.dp))
                Text(state.runtimeBanner, style = MaterialTheme.typography.bodyMedium, color = SlateLightGray)
                Text("Open or create a Python file from the sidebar.", style = MaterialTheme.typography.bodySmall, color = SlateMutedGray)
            }
        }
    } else {
        SoraEditorView(
            tab = activeTab,
            settings = state.settings,
            diagnostics = state.diagnostics,
            missingAutoImports = state.missingAutoImports,
            pausedLine = state.debuggerState.pausedLine,
            installedPackageNames = state.activeEnv?.packages?.map { it.name } ?: emptyList(),
            workspaceDir = state.activeProjectDir,
            sitePackagesDir = state.sitePackagesDir,
            bridge = editorBridge,
            onContentChange = viewModel::onActiveContentChanged,
            onCursorMoved = viewModel::onCursorMoved,
            onToggleBreakpoint = viewModel::toggleBreakpoint,
            onInspectDocs = viewModel::inspectSymbolDocs,
            onAutoAddImports = {
                editorBridge.flushPendingContentChange()
                viewModel.autoAddMissingImports()
            },
            onFormatCode = {
                editorBridge.flushPendingContentChange()
                viewModel.formatActiveFile()
            },
            onSaveFile = {
                editorBridge.flushPendingContentChange()
                viewModel.saveActiveFile()
            },
            modifier = modifier
        )
    }
}

@Composable
private fun IdeTopBar(
    state: IdeUiState,
    isSignedIn: Boolean,
    onMenuClick: () -> Unit,
    onRun: () -> Unit,
    onStop: () -> Unit,
    onDebug: () -> Unit,
    onToggleTerminal: () -> Unit,
    onRunBackground: () -> Unit,
    onCommandPalette: () -> Unit,
    onOpenSymbolOutline: () -> Unit,
    onOpenRunConfig: () -> Unit,
    onOpenDocsHub: () -> Unit,
    onOpenDeviceExplorer: () -> Unit,
    onShareFile: () -> Unit,
    onToggleZen: () -> Unit,
    onOpenSync: () -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var overflowExpanded by remember { mutableStateOf(false) }
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SlateSurface)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onMenuClick,
                modifier = Modifier.size(48.dp).testTag("workspace_drawer_button")
            ) {
                Icon(Icons.Outlined.Menu, contentDescription = "Toggle sidebar", tint = SlateLightGray)
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                Text(
                    text = state.activeProjectName,
                    style = MaterialTheme.typography.titleSmall,
                    color = SlateWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val envLabel = state.activeEnv?.name ?: "py-subset"
                val branchLabel = if (state.gitState.isInitialized) " · ${state.gitState.currentBranch}" else ""
                Text(
                    text = "$envLabel$branchLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateDimGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Clean Primary Run / Stop pill inside 48dp touch box
                if (state.isScriptRunning) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .clickable(onClick = onStop)
                            .testTag("stop_script_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(SlateSurfaceHigh)
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Outlined.Stop, contentDescription = "Stop Python script", tint = SlateWhite, modifier = Modifier.size(17.dp))
                            Text("Stop", style = MaterialTheme.typography.labelLarge, color = SlateWhite)
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .clickable(onClick = onRun)
                            .testTag("run_script_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(accent)
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = "Run Python script", tint = onAccent, modifier = Modifier.size(17.dp))
                            Text("Run", style = MaterialTheme.typography.labelLarge, color = onAccent)
                        }
                    }
                }

                IconButton(
                    onClick = onDebug,
                    modifier = Modifier.size(48.dp).testTag("debug_script_button")
                ) {
                    Icon(Icons.Outlined.BugReport, contentDescription = "Debug script", tint = SlateLightGray, modifier = Modifier.size(20.dp))
                }

                IconButton(
                    onClick = onToggleTerminal,
                    modifier = Modifier.size(48.dp).testTag("topbar_toggle_terminal_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Terminal,
                        contentDescription = if (state.isBottomPaneExpanded && state.bottomPaneTab == BottomPaneTab.TERMINAL) "Hide terminal" else "Show terminal",
                        tint = if (state.isBottomPaneExpanded) accent else SlateLightGray,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Box {
                    IconButton(
                        onClick = { overflowExpanded = true },
                        modifier = Modifier.size(48.dp).testTag("top_overflow_menu_button")
                    ) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            val hasUpdate = state.updateState is UpdateCheckResult.UpdateAvailable
                            Icon(Icons.Outlined.MoreVert, contentDescription = "More actions", tint = SlateLightGray, modifier = Modifier.size(20.dp))
                            if (isSignedIn || hasUpdate) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(accent)
                                )
                            }
                        }
                    }

                    DropdownMenu(
                        expanded = overflowExpanded,
                        onDismissRequest = { overflowExpanded = false },
                        containerColor = SlateSurfaceContainer
                    ) {
                        DropdownMenuItem(
                            text = { Text("Command Palette", color = SlateWhite) },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = SlateLightGray) },
                            onClick = { overflowExpanded = false; onCommandPalette() },
                            modifier = Modifier.testTag("command_palette_button")
                        )
                        DropdownMenuItem(
                            text = { Text("Symbol Outline", color = SlateWhite) },
                            leadingIcon = { Icon(Icons.Outlined.AccountTree, contentDescription = null, tint = SlateLightGray) },
                            onClick = { overflowExpanded = false; onOpenSymbolOutline() },
                            modifier = Modifier.testTag("overflow_symbol_outline_button")
                        )
                        DropdownMenuItem(
                            text = { Text("Run Configuration...", color = SlateWhite) },
                            leadingIcon = { Icon(Icons.Outlined.Tune, contentDescription = null, tint = SlateLightGray) },
                            onClick = { overflowExpanded = false; onOpenRunConfig() },
                            modifier = Modifier.testTag("overflow_run_config_button")
                        )
                        DropdownMenuItem(
                            text = { Text("Docs & Code Snippets", color = SlateWhite) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = null, tint = SlateLightGray) },
                            onClick = { overflowExpanded = false; onOpenDocsHub() },
                            modifier = Modifier.testTag("overflow_docs_hub_button")
                        )
                        DropdownMenuItem(
                            text = { Text("Device File Explorer", color = SlateWhite) },
                            leadingIcon = { Icon(Icons.Outlined.PhoneAndroid, contentDescription = null, tint = SlateLightGray) },
                            onClick = { overflowExpanded = false; onOpenDeviceExplorer() },
                            modifier = Modifier.testTag("overflow_device_explorer_button")
                        )
                        DropdownMenuItem(
                            text = { Text("Open / Share File...", color = SlateWhite) },
                            leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null, tint = SlateLightGray) },
                            onClick = { overflowExpanded = false; onShareFile() },
                            modifier = Modifier.testTag("share_file_button")
                        )
                        DropdownMenuItem(
                            text = { Text("Run in Background", color = SlateWhite) },
                            leadingIcon = { Icon(Icons.Outlined.RocketLaunch, contentDescription = null, tint = SlateLightGray) },
                            onClick = { overflowExpanded = false; onRunBackground() },
                            modifier = Modifier.testTag("run_background_button")
                        )
                        DropdownMenuItem(
                            text = { Text("Zen Mode", color = SlateWhite) },
                            leadingIcon = { Icon(Icons.Outlined.Fullscreen, contentDescription = null, tint = SlateLightGray) },
                            onClick = { overflowExpanded = false; onToggleZen() },
                            modifier = Modifier.testTag("zen_mode_button")
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (isSignedIn) "Cloud Sync · Connected" else "Cloud Sync",
                                    color = if (isSignedIn) accent else SlateWhite
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.CloudSync,
                                    contentDescription = null,
                                    tint = if (isSignedIn) accent else SlateLightGray
                                )
                            },
                            onClick = { overflowExpanded = false; onOpenSync() },
                            modifier = Modifier.testTag("cloud_sync_button")
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
                        val availableRel = (state.updateState as? UpdateCheckResult.UpdateAvailable)?.release
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (availableRel != null) {
                                        "Update Available (${availableRel.version.formattedTag})"
                                    } else {
                                        "Check for Updates · ${state.appVersion.formattedTag}"
                                    },
                                    color = if (availableRel != null) accent else SlateWhite
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.SystemUpdateAlt,
                                    contentDescription = null,
                                    tint = if (availableRel != null) accent else SlateLightGray
                                )
                            },
                            onClick = { overflowExpanded = false; onCheckUpdates() },
                            modifier = Modifier.testTag("overflow_check_updates_button")
                        )
                        DropdownMenuItem(
                            text = { Text("Settings", color = SlateWhite) },
                            leadingIcon = { Icon(Icons.Outlined.Settings, contentDescription = null, tint = SlateLightGray) },
                            onClick = { overflowExpanded = false; onOpenSettings() },
                            modifier = Modifier.testTag("settings_button")
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
    }
}

@Composable
private fun EditorTabStrip(
    tabs: List<EditorTab>,
    activeIndex: Int,
    onSelectTab: (Int) -> Unit,
    onCloseTab: (Int) -> Unit
) {
    if (tabs.isEmpty()) return
    val accent = MaterialTheme.colorScheme.primary
    Column(modifier = Modifier.fillMaxWidth().background(SlateSurface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { idx, tab ->
                val selected = idx == activeIndex
                Column(
                    modifier = Modifier
                        .background(if (selected) SlateBg else SlateSurface)
                        .clickable { onSelectTab(idx) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (tab.isDirty) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(accent)
                            )
                        }
                        Text(
                            text = tab.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) SlateWhite else SlateMutedGray,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        IconButton(
                            onClick = { onCloseTab(idx) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Close ${tab.name}",
                                tint = if (selected) SlateMutedGray else SlateDimGray,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(if (selected) accent else SlateSurface)
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)
    }
}

@Composable
private fun EditorBreadcrumbBar(
    tab: EditorTab?,
    hasRunArgs: Boolean,
    onOpenSymbolOutline: () -> Unit,
    onOpenRunConfig: () -> Unit
) {
    if (tab == null) return
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .background(SlateBg)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clickable(onClick = onOpenSymbolOutline),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(Icons.Outlined.AccountTree, contentDescription = "Symbol outline", tint = accent, modifier = Modifier.size(13.dp))
            Text(
                text = "${tab.relativePath} · Outline",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = SlateMutedGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onOpenRunConfig),
            contentAlignment = Alignment.CenterEnd
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    Icons.Outlined.Tune,
                    contentDescription = "Run config",
                    tint = if (hasRunArgs) accent else SlateDimGray,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = if (hasRunArgs) "Args" else "Config",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasRunArgs) accent else SlateDimGray
                )
            }
        }
    }
    HorizontalDivider(thickness = 0.5.dp, color = SlateBorder.copy(alpha = 0.5f))
}
