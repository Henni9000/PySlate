package de.henni9000.viewmodel

import de.henni9000.BuildConfig
import de.henni9000.checkpoint.DiffLine
import de.henni9000.editor.PythonDocEntry
import de.henni9000.model.BottomPaneTab
import de.henni9000.model.CloudProject
import de.henni9000.model.CodeCheckpoint
import de.henni9000.model.DebuggerState
import de.henni9000.model.DiagnosticIssue
import de.henni9000.model.DocumentSymbol
import de.henni9000.model.EditorTab
import de.henni9000.model.GitRepoState
import de.henni9000.model.IdeExtension
import de.henni9000.model.IdeSettings
import de.henni9000.model.MissingImportPrompt
import de.henni9000.model.PackageCompatibilityWarning
import de.henni9000.model.PackageReleaseItem
import de.henni9000.model.PythonEnvironment
import de.henni9000.model.SearchMatch
import de.henni9000.model.SearchScope
import de.henni9000.model.SidebarSection
import de.henni9000.model.SyncState
import de.henni9000.model.TerminalEntry
import de.henni9000.model.WorkspaceFileNode
import de.henni9000.update.ApkInstallState
import de.henni9000.update.AppVersion
import de.henni9000.update.UpdateCheckResult
import de.henni9000.workspace.ProjectSummary
import java.io.File

data class IdeUiState(
    val isInitialized: Boolean = false,
    val runtimeBanner: String = "Initializing Python subset runtime...",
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
        TerminalEntry(
            text = "PySlate Python-subset REPL ready. Type expressions below or tap Run.",
            isSystemInfo = true
        )
    ),
    val isScriptRunning: Boolean = false,
    val pendingInputPrompt: String? = null,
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
    val searchScope: SearchScope = SearchScope.WORKSPACE,
    val searchResults: List<SearchMatch> = emptyList(),
    val activeSearchMatchIndex: Int = 0,
    val isReplaceRowExpanded: Boolean = false,
    val codeCheckpoints: List<CodeCheckpoint> = emptyList(),
    val selectedCheckpointForDiff: CodeCheckpoint? = null,
    val checkpointDiffLines: List<DiffLine> = emptyList(),
    val showCheckpointDiffDialog: Boolean = false,
    val isOnline: Boolean = true,
    val packageVersionResults: List<PackageReleaseItem> = emptyList(),
    val packageCompatibilityWarnings: List<PackageCompatibilityWarning> = emptyList(),
    val isCheckingPackageVersions: Boolean = false,
    val selectedPackageForVersionInstall: String? = null,
    val showPackageVersionDialog: Boolean = false,
    val communityExtensions: List<IdeExtension> = emptyList(),
    val isFetchingExtensions: Boolean = false,
    val selectedExtensionTab: Int = 0,
    val activeDocumentSymbols: List<DocumentSymbol> = emptyList(),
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
    val apkInstallState: ApkInstallState = ApkInstallState.Idle
) {
    val activeTab: EditorTab? get() = openTabs.getOrNull(activeTabIndex)
    val activeEnv: PythonEnvironment? get() = environments.firstOrNull { it.id == activeEnvId } ?: environments.firstOrNull()
}

internal fun defaultExtensions(): List<IdeExtension> = listOf(
    IdeExtension("ruff-lint", "Ruff Lint Engine", "0.9.4", "Real-time PEP 8 & unused-import diagnostics", true),
    IdeExtension("black-fmt", "Black Style Formatter", "25.1.0", "Opinionated 4-space Python code formatting", true),
    IdeExtension("pytest-runner", "PyTest Inline Runner", "8.3.4", "Detects test_*.py assertions and reports pass/fail", true),
    IdeExtension("doc-hover", "Stdlib & AST Docstrings", "1.4.0", "Inline function signatures and docstring inspector", true),
    IdeExtension("manifest-watch", "Manifest Inspector", "1.2.0", "Validates requirements.txt and pyproject.toml", true)
)
