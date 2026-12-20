package de.henni9000.ui.inspect

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import de.henni9000.git.GitRepositoryManager
import de.henni9000.model.BottomPaneTab
import de.henni9000.model.CodeCheckpoint
import de.henni9000.model.DebugFrame
import de.henni9000.model.DebugRunState
import de.henni9000.model.DebugVariable
import de.henni9000.model.DebuggerState
import de.henni9000.model.DiagnosticIssue
import de.henni9000.model.DiagnosticSeverity
import de.henni9000.model.GitChangeType
import de.henni9000.model.GitCommitSummary
import de.henni9000.model.GitFileChange
import de.henni9000.model.GitRepoState
import de.henni9000.model.IdeSettings
import de.henni9000.model.SearchMatch
import de.henni9000.model.SidebarSection
import de.henni9000.model.TerminalEntry
import de.henni9000.runtime.PyDrawOp
import de.henni9000.runtime.PygameFrameState
import de.henni9000.runtime.PythonRuntimeManager
import de.henni9000.service.BackgroundRunStatus
import de.henni9000.ui.components.AppUpdateDialog
import de.henni9000.ui.components.BottomToolPane
import de.henni9000.ui.components.DocsAndSnippetsDialog
import de.henni9000.ui.components.PygameWindowDialog
import de.henni9000.ui.components.SidebarDrawerContent
import de.henni9000.ui.screens.IdeWorkspaceScreen
import de.henni9000.ui.screens.SettingsScreen
import de.henni9000.ui.screens.WelcomeGateScreen
import de.henni9000.ui.theme.PySlateTheme
import de.henni9000.update.ApkInstallState
import de.henni9000.update.AppReleaseInfo
import de.henni9000.update.AppVersion
import de.henni9000.update.UpdateCheckResult
import de.henni9000.update.UpdateCheckService
import de.henni9000.viewmodel.IdeUiState
import de.henni9000.viewmodel.IdeViewModel
import de.henni9000.workspace.WorkspaceRepository
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class UiSnapshotAuditTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val composeRule = createComposeRule()

    private val noopUpdateService = object : UpdateCheckService {
        override suspend fun checkForUpdates(
            repoSlug: String,
            currentVersion: AppVersion,
            includePreReleases: Boolean
        ): UpdateCheckResult = UpdateCheckResult.UpToDate(currentVersion, null)
    }

    private fun awaitVmInit(vm: IdeViewModel) {
        val deadline = System.currentTimeMillis() + 30_000L
        while (!vm.uiState.value.isInitialized && System.currentTimeMillis() < deadline) {
            composeRule.waitForIdle()
            Thread.sleep(20L)
        }
        composeRule.waitForIdle()
    }

    private fun sampleRelease(epoch: String = "b"): AppReleaseInfo {
        val targetVersion = AppVersion(0, 7, 0, versionCode = 700, epoch = epoch)
        return AppReleaseInfo(
            version = targetVersion,
            rawTag = targetVersion.formattedTag,
            releaseName = "PySlate ${targetVersion.formattedTag}",
            changelog = "Improved debugger watch expressions, updated visual theme contrast, and added update notices.",
            htmlUrl = "https://github.com/henni9000/pyslate/releases/tag/${targetVersion.formattedTag}",
            apkDownloadUrl = "https://github.com/henni9000/pyslate/releases/download/${targetVersion.formattedTag}/pyslate-${targetVersion.formattedTag}.apk",
            isPreRelease = true,
            publishedAt = "2026-12-14",
            updateNotice = "Security epoch _$epoch update: save the APK to Downloads, uninstall older PySlate, then install cleanly."
        )
    }

    @Test
    fun `capture phone UI snapshots and audit layouts`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val density = context.resources.displayMetrics.density
        val results = mutableListOf<UiSnapshotResult>()

        val vm = IdeViewModel(
            appContext = context,
            initialUserId = "audit_user_1",
            settingsStore = de.henni9000.model.SettingsDataStore(context, tempFolder.newFolder("ds_phone")),
            workspaceRepo = WorkspaceRepository(context),
            runtimeManager = PythonRuntimeManager(context),
            gitManager = GitRepositoryManager(),
            initialSyncRepository = null,
            updateService = noopUpdateService
        )
        try {
            awaitVmInit(vm)
        vm.onActiveContentChanged(
            """
            import math
            
            def compute_orbit(radius: float, steps: int = 8):
                for i in range(steps):
                    angle = (2 * math.pi * i) / steps
                    print(f"step={i}: x={math.cos(angle) * radius:.2f}")
            
            compute_orbit(12.5)
            """.trimIndent()
        )
        vm.submitReplCommand("print('PySlate ready!')")
        composeRule.waitForIdle()

        val currentVer = AppVersion(0, 6, 0, versionCode = 600, epoch = "a")
        val availableUpdate = UpdateCheckResult.UpdateAvailable(currentVer, sampleRelease("b"))

        val debugUiState = IdeUiState(
            isInitialized = true,
            isBottomPaneExpanded = true,
            bottomPaneTab = BottomPaneTab.DEBUGGER,
            diagnostics = listOf(
                DiagnosticIssue(filePath = "main.py", line = 12, column = 5, message = "'os' imported but unused", code = "F401", severity = DiagnosticSeverity.WARNING),
                DiagnosticIssue(filePath = "main.py", line = 27, column = 1, message = "SyntaxError: expected ':'", code = "E999", severity = DiagnosticSeverity.ERROR)
            ),
            searchResults = listOf(
                SearchMatch(
                    fileName = "main.py",
                    relativePath = "main.py",
                    absolutePath = "/tmp/main.py",
                    safUriString = null,
                    lineNumber = 4,
                    linePreview = "    orbit_step = 1",
                    startColumn = 5,
                    endColumn = 10,
                    matchedText = "orbit"
                )
            ),
            debuggerState = DebuggerState(
                runState = DebugRunState.PAUSED,
                pausedFilePath = "main.py",
                pausedLine = 6,
                locals = listOf(
                    DebugVariable("radius", "12.5", "float"),
                    DebugVariable("i", "3", "int"),
                    DebugVariable("angle", "2.356", "float")
                ),
                callStack = listOf(
                    DebugFrame("compute_orbit", "main.py", 6),
                    DebugFrame("<module>", "main.py", 9)
                ),
                watches = mapOf("radius * 2" to "25.0")
            ),
            terminalEntries = listOf(
                TerminalEntry(text = "step=0: x=12.50")
            )
        )

        val gitAndHistoryState = vm.uiState.value.copy(
            sidebarSection = SidebarSection.GIT,
            gitState = GitRepoState(
                isInitialized = true,
                currentBranch = "main",
                remoteUrl = "https://github.com/henni9000/pyslate-demo.git",
                changes = listOf(
                    GitFileChange("main.py", GitChangeType.MODIFIED, isStaged = false, diffLines = listOf("@@ -1,2 +1,3 @@", "+import math")),
                    GitFileChange("utils.py", GitChangeType.ADDED, isStaged = true)
                ),
                recentCommits = listOf(
                    GitCommitSummary("a1b2c3d", "Fix orbit step math", "Developer", "2m ago"),
                    GitCommitSummary("d4e5f6a", "Initial starter", "Developer", "1h ago")
                ),
                selectedDiffPath = "main.py"
            ),
            codeCheckpoints = listOf(
                CodeCheckpoint(
                    label = "Before orbit refactor",
                    targetRelativePath = "main.py",
                    isManual = true,
                    fileSnapshots = mapOf("main.py" to "print('old')\n"),
                    changeSummary = "+8 lines"
                )
            )
        )

        var activeScreen by mutableIntStateOf(0)

        composeRule.setContent {
            PySlateTheme {
                when (activeScreen) {
                    0 -> WelcomeGateScreen(
                        authErrorMessage = null,
                        onGoogleSignInClicked = {},
                        onContinueLocalClicked = {}
                    )
                    1 -> IdeWorkspaceScreen(
                        viewModel = vm,
                        userEmail = "developer@example.com",
                        onGoogleSignInClicked = {},
                        onSignOutClicked = {}
                    )
                    2 -> Box(modifier = Modifier.width(300.dp).height(820.dp)) {
                        SidebarDrawerContent(
                            state = vm.uiState.value,
                            onSelectSection = {},
                            onOpenFile = {},
                            onRunFileNode = {},
                            onRequestNewFile = {},
                            onRequestNewFolder = {},
                            onRequestNewProject = {},
                            onRequestManageProjects = {},
                            onRequestImportFiles = {},
                            onRequestImportFolder = {},
                            onRequestImportZip = {},
                            onRequestImportFolderAsProject = {},
                            onRefreshFiles = {},
                            onCreateTemplate = {},
                            onSwitchProject = {},
                            onOpenSafFolder = {},
                            onOpenDeviceExplorer = {},
                            onRequestRenameNode = {},
                            onDeleteNode = {},
                            onSwitchEnvironment = {},
                            onCreateVenv = {},
                            onInstallPackage = {},
                            onUninstallPackage = {},
                            onExportRequirements = {},
                            onInitGit = {},
                            onCloneGit = { _, _ -> },
                            onRefreshGit = {},
                            onCommitGit = {},
                            onPullGit = {},
                            onPushGit = {},
                            onSelectGitDiff = {},
                            onToggleExtension = {}
                        )
                    }
                    3 -> Box(modifier = Modifier.width(300.dp).height(820.dp)) {
                        SidebarDrawerContent(
                            state = vm.uiState.value.copy(sidebarSection = SidebarSection.ENVIRONMENTS),
                            onSelectSection = {},
                            onOpenFile = {},
                            onRunFileNode = {},
                            onRequestNewFile = {},
                            onRequestNewFolder = {},
                            onRequestNewProject = {},
                            onRequestManageProjects = {},
                            onRequestImportFiles = {},
                            onRequestImportFolder = {},
                            onRequestImportZip = {},
                            onRequestImportFolderAsProject = {},
                            onRefreshFiles = {},
                            onCreateTemplate = {},
                            onSwitchProject = {},
                            onOpenSafFolder = {},
                            onOpenDeviceExplorer = {},
                            onRequestRenameNode = {},
                            onDeleteNode = {},
                            onSwitchEnvironment = {},
                            onCreateVenv = {},
                            onInstallPackage = {},
                            onUninstallPackage = {},
                            onExportRequirements = {},
                            onInitGit = {},
                            onCloneGit = { _, _ -> },
                            onRefreshGit = {},
                            onCommitGit = {},
                            onPullGit = {},
                            onPushGit = {},
                            onSelectGitDiff = {},
                            onToggleExtension = {}
                        )
                    }
                    4 -> Box(modifier = Modifier.width(300.dp).height(820.dp)) {
                        SidebarDrawerContent(
                            state = gitAndHistoryState,
                            onSelectSection = {},
                            onOpenFile = {},
                            onRunFileNode = {},
                            onRequestNewFile = {},
                            onRequestNewFolder = {},
                            onRequestNewProject = {},
                            onRequestManageProjects = {},
                            onRequestImportFiles = {},
                            onRequestImportFolder = {},
                            onRequestImportZip = {},
                            onRequestImportFolderAsProject = {},
                            onRefreshFiles = {},
                            onCreateTemplate = {},
                            onSwitchProject = {},
                            onOpenSafFolder = {},
                            onOpenDeviceExplorer = {},
                            onRequestRenameNode = {},
                            onDeleteNode = {},
                            onSwitchEnvironment = {},
                            onCreateVenv = {},
                            onInstallPackage = {},
                            onUninstallPackage = {},
                            onExportRequirements = {},
                            onInitGit = {},
                            onCloneGit = { _, _ -> },
                            onRefreshGit = {},
                            onCommitGit = {},
                            onPullGit = {},
                            onPushGit = {},
                            onSelectGitDiff = {},
                            onToggleExtension = {}
                        )
                    }
                    5 -> Box(modifier = Modifier.width(300.dp).height(820.dp)) {
                        SidebarDrawerContent(
                            state = vm.uiState.value.copy(sidebarSection = SidebarSection.EXTENSIONS),
                            onSelectSection = {},
                            onOpenFile = {},
                            onRunFileNode = {},
                            onRequestNewFile = {},
                            onRequestNewFolder = {},
                            onRequestNewProject = {},
                            onRequestManageProjects = {},
                            onRequestImportFiles = {},
                            onRequestImportFolder = {},
                            onRequestImportZip = {},
                            onRequestImportFolderAsProject = {},
                            onRefreshFiles = {},
                            onCreateTemplate = {},
                            onSwitchProject = {},
                            onOpenSafFolder = {},
                            onOpenDeviceExplorer = {},
                            onRequestRenameNode = {},
                            onDeleteNode = {},
                            onSwitchEnvironment = {},
                            onCreateVenv = {},
                            onInstallPackage = {},
                            onUninstallPackage = {},
                            onExportRequirements = {},
                            onInitGit = {},
                            onCloneGit = { _, _ -> },
                            onRefreshGit = {},
                            onCommitGit = {},
                            onPullGit = {},
                            onPushGit = {},
                            onSelectGitDiff = {},
                            onToggleExtension = {}
                        )
                    }
                    6 -> SettingsScreen(
                        settings = IdeSettings(),
                        gitToken = "",
                        currentVersion = currentVer,
                        updateState = availableUpdate,
                        onUpdateSettings = {},
                        onUpdateGitToken = {},
                        onResetToolbarKeys = {},
                        onCheckUpdates = {},
                        onOpenUpdateUrl = {},
                        onClose = {}
                    )
                    7 -> Box(modifier = Modifier.fillMaxSize()) {
                        AppUpdateDialog(
                            currentVersion = currentVer,
                            release = sampleRelease("b"),
                            installState = ApkInstallState.Idle,
                            onInstallApk = { _, _ -> },
                            onSaveToDownloads = { _, _ -> },
                            onRequestInstallPermission = {},
                            onRetryInstall = {},
                            onCancelDownload = {},
                            onOpenReleasePage = {},
                            onDismiss = {}
                        )
                    }
                    8 -> Box(modifier = Modifier.fillMaxSize()) {
                        DocsAndSnippetsDialog(
                            initialQuery = "",
                            hasActiveEditableTab = true,
                            onInsertSnippet = {},
                            onDismiss = {}
                        )
                    }
                    9 -> Box(modifier = Modifier.fillMaxSize()) {
                        BottomToolPane(
                            state = debugUiState,
                            backgroundStatus = BackgroundRunStatus(),
                            onSelectTab = {},
                            onToggleExpanded = {},
                            onSubmitRepl = {},
                            onClearTerminal = {},
                            onStopBackground = {},
                            onDebugCommand = {},
                            onAddWatch = {},
                            onJumpToLine = { _, _ -> },
                            onUpdateSearch = { _, _, _, _, _, _ -> },
                            onToggleReplaceRow = {},
                            onStepSearchMatch = {},
                            onReplaceSingle = {},
                            onReplaceAll = {},
                            onOpenSearchMatch = {},
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    10 -> Box(modifier = Modifier.fillMaxSize()) {
                        PygameWindowDialog(
                            frameState = PygameFrameState(
                                isOpen = true,
                                title = "Boids Demo",
                                width = 640,
                                height = 400,
                                bgColorArgb = 0xFF1A2433.toInt(),
                                ops = listOf(
                                    PyDrawOp.Circle(240f, 180f, 38f, 0xFF38BDF8.toInt()),
                                    PyDrawOp.FillRect(360f, 130f, 90f, 90f, 0xFF34D399.toInt()),
                                    PyDrawOp.Text(20f, 36f, "FPS: 60", 22f, 0xFFFFFFFF.toInt())
                                ),
                                fps = 60f,
                                frameCount = 42L
                            ),
                            onTouchEvent = { _, _, _ -> },
                            onKeyEvent = { _, _ -> },
                            onSaveSnapshot = {},
                            onCloseWindow = {}
                        )
                    }
                }
            }
        }

        val captures = listOf(
            Triple(0, "01_welcome_gate_phone", false),
            Triple(1, "02_ide_workspace_phone", false),
            Triple(2, "03_sidebar_files", false),
            Triple(3, "04_sidebar_environments", false),
            Triple(4, "05_sidebar_git", false),
            Triple(5, "06_sidebar_extensions", false),
            Triple(6, "07_settings_appearance", false),
            Triple(7, "08_app_update_dialog", true),
            Triple(8, "10_docs_snippets_dialog", true),
            Triple(9, "11_bottom_pane_debugger", false),
            Triple(10, "12_pygame_window_dialog", true)
        )

        captures.forEach { (idx, name, isDialogWindow) ->
            activeScreen = idx
            composeRule.waitForIdle()
            val targetNode = if (isDialogWindow) composeRule.onNode(isDialog()) else composeRule.onRoot()
            results += UiSnapshotInspector.captureAndAudit(name, targetNode, density)
        }

        val reportFile = UiSnapshotInspector.writeAuditReport(results, fileName = "audit_report_phone.md")
        assertTrue("All snapshots should be saved", results.all { it.pngFile.exists() && it.pngFile.length() > 500L })
        assertTrue("Audit report should exist", reportFile.exists())
        } finally {
            vm.disposeForTest()
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1024dp-h768dp-xhdpi")
    fun `capture tablet workspace snapshot`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val density = context.resources.displayMetrics.density
        val vm = IdeViewModel(
            appContext = context,
            initialUserId = "audit_tablet_1",
            settingsStore = de.henni9000.model.SettingsDataStore(context, tempFolder.newFolder("ds_tablet")),
            workspaceRepo = WorkspaceRepository(context),
            runtimeManager = PythonRuntimeManager(context),
            gitManager = GitRepositoryManager(),
            initialSyncRepository = null,
            updateService = noopUpdateService
        )
        try {
            awaitVmInit(vm)

            composeRule.setContent {
                PySlateTheme {
                    IdeWorkspaceScreen(
                        viewModel = vm,
                        userEmail = "tablet@example.com",
                        onGoogleSignInClicked = {},
                        onSignOutClicked = {}
                    )
                }
            }
            composeRule.waitForIdle()
            val tabletResult = UiSnapshotInspector.captureAndAudit(
                "09_ide_workspace_tablet",
                composeRule.onRoot(),
                density
            )
            val tabletReport = UiSnapshotInspector.writeAuditReport(
                listOf(tabletResult),
                fileName = "audit_report_tablet.md"
            )
            assertTrue(tabletResult.pngFile.exists() && tabletResult.pngFile.length() > 500L)
            assertTrue(tabletReport.exists())
        } finally {
            vm.disposeForTest()
        }
    }
}
