package com.example.viewmodel

import com.example.BuildConfig
import com.example.checkpoint.DiffLine
import com.example.editor.PythonDocEntry
import com.example.model.BottomPaneTab
import com.example.model.CloudProject
import com.example.model.CodeCheckpoint
import com.example.model.DebuggerState
import com.example.model.DiagnosticIssue
import com.example.model.DocumentSymbol
import com.example.model.EditorTab
import com.example.model.GitRepoState
import com.example.model.IdeExtension
import com.example.model.IdeSettings
import com.example.model.MissingImportPrompt
import com.example.model.PackageCompatibilityWarning
import com.example.model.PackageReleaseItem
import com.example.model.PythonEnvironment
import com.example.model.SearchMatch
import com.example.model.SearchScope
import com.example.model.SidebarSection
import com.example.model.SyncState
import com.example.model.TerminalEntry
import com.example.model.WorkspaceFileNode
import com.example.update.ApkInstallState
import com.example.update.AppVersion
import com.example.update.UpdateCheckResult
import com.example.workspace.ProjectSummary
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
