package de.henni9000.model

import java.util.UUID

enum class SidebarSection(val label: String) {
    FILES("Files"),
    ENVIRONMENTS("Envs & Pip"),
    GIT("Git"),
    HISTORY("History"),
    EXTENSIONS("Extensions")
}

enum class BottomPaneTab(val label: String) {
    TERMINAL("Terminal / REPL"),
    DEBUGGER("Debugger"),
    PROBLEMS("Problems"),
    SEARCH("Search"),
    DEV_TOOLS("Dev Tools")
}

enum class SearchScope {
    CURRENT_FILE,
    WORKSPACE
}

enum class DiagnosticSeverity {
    ERROR,
    WARNING,
    INFO
}

data class DiagnosticIssue(
    val id: String = UUID.randomUUID().toString(),
    val filePath: String,
    val line: Int,
    val column: Int = 1,
    val message: String,
    val code: String = "PY001",
    val severity: DiagnosticSeverity = DiagnosticSeverity.WARNING
)

data class WorkspaceFileNode(
    val name: String,
    val relativePath: String,
    val absolutePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val isSafUri: Boolean = false,
    val safUriString: String? = null,
    val children: List<WorkspaceFileNode> = emptyList()
)

data class EditorTab(
    val id: String = relativePathHash(relativePath = ""),
    val name: String,
    val relativePath: String,
    val absolutePath: String,
    val safUriString: String? = null,
    val content: String,
    val savedContent: String,
    val cursorLine: Int = 1,
    val cursorColumn: Int = 1,
    val breakpoints: Set<Int> = emptySet(),
    val isReadOnly: Boolean = false,
    val isExternalDeviceFile: Boolean = false
) {
    val isDirty: Boolean get() = !isReadOnly && content != savedContent
}

private fun relativePathHash(relativePath: String): String =
    relativePath.ifBlank { UUID.randomUUID().toString() }

data class TerminalEntry(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val isError: Boolean = false,
    val isInputEcho: Boolean = false,
    val isSystemInfo: Boolean = false
)

data class DebugFrame(
    val functionName: String,
    val fileName: String,
    val lineNumber: Int
)

data class DebugVariable(
    val name: String,
    val valuePreview: String,
    val typeName: String
)

enum class DebugRunState {
    IDLE,
    RUNNING,
    PAUSED,
    FINISHED
}

data class DebuggerState(
    val runState: DebugRunState = DebugRunState.IDLE,
    val pausedFilePath: String? = null,
    val pausedLine: Int? = null,
    val callStack: List<DebugFrame> = emptyList(),
    val locals: List<DebugVariable> = emptyList(),
    val globals: List<DebugVariable> = emptyList(),
    val watches: Map<String, String> = emptyMap()
)

data class InstalledPackage(
    val name: String,
    val version: String,
    val summary: String,
    val isPurePython: Boolean = true,
    val arm64WheelSupported: Boolean = true
)

data class PackageReleaseItem(
    val version: String,
    val isPurePython: Boolean,
    val hasArm64Wheel: Boolean,
    val requiresPython: String? = null,
    val uploadDate: String = "",
    val isPreRelease: Boolean = false,
    val hasWheel: Boolean = isPurePython || hasArm64Wheel,
    val yanked: Boolean = false
)

enum class CompatibilityWarningKind {
    OFFLINE,
    NATIVE_BINARY_REQUIRED,
    PYTHON_VERSION_MISMATCH,
    DEPENDENCY_CONFLICT,
    UNKNOWN
}

data class PackageCompatibilityWarning(
    val kind: CompatibilityWarningKind,
    val title: String,
    val description: String
) {
    val detail: String get() = description
}

data class PythonEnvironment(
    val id: String,
    val name: String,
    val pythonVersion: String,
    val isDefault: Boolean = false,
    val packages: List<InstalledPackage> = emptyList()
)

enum class ExtensionSource { BUILTIN, COMMUNITY_GITHUB, LOCAL }
enum class ExtensionCapability { THEME, SNIPPETS, LINT_RULES, PYTHON_HOOK, TEMPLATES }

data class IdeExtension(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val enabled: Boolean,
    val author: String = "PySlate Community",
    val source: ExtensionSource = ExtensionSource.BUILTIN,
    val capabilities: List<ExtensionCapability> = listOf(ExtensionCapability.SNIPPETS),
    val permissions: List<String> = emptyList(),
    val repoUrl: String? = null,
    val hookScriptPath: String? = null,
    val isInstalled: Boolean = true
)

enum class CheckpointScope { FILE, PROJECT }

data class CodeCheckpoint(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val timestampEpoch: Long = System.currentTimeMillis(),
    val scope: CheckpointScope = CheckpointScope.FILE,
    val targetRelativePath: String? = null,
    val isManual: Boolean = false,
    val fileSnapshots: Map<String, String> = emptyMap(),
    val changeSummary: String = ""
) {
    val targetFileRelativePath: String? get() = targetRelativePath
    val timestampLabel: String
        get() = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
            .format(java.util.Date(timestampEpoch))
    val lineCount: Int
        get() = targetRelativePath?.let { fileSnapshots[it]?.lines()?.size }
            ?: fileSnapshots.values.sumOf { it.lines().size }
}

enum class SymbolKind { CLASS, FUNCTION, METHOD, VARIABLE }

data class DocumentSymbol(
    val name: String,
    val kind: SymbolKind,
    val line: Int,
    val column: Int,
    val signature: String,
    val children: List<DocumentSymbol> = emptyList()
) {
    val startLine: Int get() = line
    val startColumn: Int get() = column
}

data class RunConfiguration(
    val cliArguments: String = "",
    val environmentVariables: Map<String, String> = emptyMap()
)

data class MissingImportInfo(
    val importName: String,
    val pypiPackage: String,
    val latestVersion: String?,
    val isPurePython: Boolean,
    val arm64Ready: Boolean,
    val note: String
)

data class MissingImportPrompt(
    val scriptPath: String,
    val missingImports: List<MissingImportInfo>,
    val runAsDebug: Boolean,
    val runInBackground: Boolean
)

data class SearchMatch(
    val fileName: String,
    val relativePath: String,
    val absolutePath: String,
    val safUriString: String?,
    val lineNumber: Int,
    val linePreview: String,
    val startColumn: Int = 1,
    val endColumn: Int = 1,
    val matchedText: String = "",
    val id: String = "$relativePath:$lineNumber:$startColumn"
)

enum class GitChangeType {
    ADDED,
    MODIFIED,
    DELETED,
    UNTRACKED
}

data class GitFileChange(
    val path: String,
    val changeType: GitChangeType,
    val isStaged: Boolean,
    val diffLines: List<String> = emptyList()
)

data class GitCommitSummary(
    val shortHash: String,
    val message: String,
    val author: String,
    val timestampLabel: String
)

data class GitRepoState(
    val isInitialized: Boolean = false,
    val currentBranch: String = "main",
    val remoteUrl: String = "",
    val changes: List<GitFileChange> = emptyList(),
    val recentCommits: List<GitCommitSummary> = emptyList(),
    val selectedDiffPath: String? = null,
    val isBusy: Boolean = false,
    val statusMessage: String? = null
)

data class CodingToolbarKey(
    val id: String,
    val label: String,
    val insertText: String,
    val actionType: ToolbarActionType = ToolbarActionType.INSERT,
    val enabled: Boolean = true
)

enum class ToolbarActionType {
    INSERT,
    PAIR,
    INDENT,
    OUTDENT,
    MOVE_LEFT,
    MOVE_RIGHT,
    MOVE_UP,
    MOVE_DOWN,
    DUPLICATE_LINE,
    DELETE_LINE
}

data class SyntaxColorPalette(
    val id: String,
    val displayName: String,
    val backgroundHex: String = "#121214",
    val gutterBgHex: String = "#141417",
    val activeLineHex: String = "#1F1F24",
    val keywordHex: String,
    val stringHex: String,
    val numberHex: String,
    val functionHex: String,
    val builtinHex: String,
    val decoratorHex: String,
    val selfVarHex: String,
    val identifierHex: String,
    val operatorHex: String,
    val commentHex: String
) {
    fun toCustomSpec(): String = listOf(
        "bg=$backgroundHex",
        "kw=$keywordHex",
        "str=$stringHex",
        "num=$numberHex",
        "fn=$functionHex",
        "bi=$builtinHex",
        "dec=$decoratorHex",
        "self=$selfVarHex",
        "id=$identifierHex",
        "op=$operatorHex",
        "cmt=$commentHex"
    ).joinToString(",")

    companion object {
        fun fromCustomSpec(spec: String, fallback: SyntaxColorPalette = SYNTAX_PRESETS.first()): SyntaxColorPalette {
            if (spec.isBlank()) return fallback.copy(id = "custom", displayName = "Custom Palette")
            val pairs = spec.split(",")
                .mapNotNull { entry ->
                    val parts = entry.split("=")
                    if (parts.size == 2) parts[0].trim() to parts[1].trim() else null
                }
                .toMap()
            return fallback.copy(
                id = "custom",
                displayName = "Custom Palette",
                backgroundHex = pairs["bg"] ?: fallback.backgroundHex,
                keywordHex = pairs["kw"] ?: fallback.keywordHex,
                stringHex = pairs["str"] ?: fallback.stringHex,
                numberHex = pairs["num"] ?: fallback.numberHex,
                functionHex = pairs["fn"] ?: fallback.functionHex,
                builtinHex = pairs["bi"] ?: fallback.builtinHex,
                decoratorHex = pairs["dec"] ?: fallback.decoratorHex,
                selfVarHex = pairs["self"] ?: fallback.selfVarHex,
                identifierHex = pairs["id"] ?: fallback.identifierHex,
                operatorHex = pairs["op"] ?: fallback.operatorHex,
                commentHex = pairs["cmt"] ?: fallback.commentHex
            )
        }
    }
}

val SYNTAX_PRESETS: List<SyntaxColorPalette> = listOf(
    SyntaxColorPalette(
        id = "vivid_dark",
        displayName = "PySlate Vivid",
        backgroundHex = "#121214",
        gutterBgHex = "#141417",
        activeLineHex = "#1F1F24",
        keywordHex = "#F472B6",
        stringHex = "#FBBF24",
        numberHex = "#34D399",
        functionHex = "#38BDF8",
        builtinHex = "#67E8F9",
        decoratorHex = "#C084FC",
        selfVarHex = "#FB7185",
        identifierHex = "#F4F4F5",
        operatorHex = "#94A3B8",
        commentHex = "#71717A"
    ),
    SyntaxColorPalette(
        id = "tokyo_night",
        displayName = "Tokyo Night",
        backgroundHex = "#13151E",
        gutterBgHex = "#151822",
        activeLineHex = "#1E2230",
        keywordHex = "#BB9AF7",
        stringHex = "#9ECE6A",
        numberHex = "#FF9E64",
        functionHex = "#7AA2F7",
        builtinHex = "#2AC3DE",
        decoratorHex = "#F7768E",
        selfVarHex = "#E0AF68",
        identifierHex = "#C0CAF5",
        operatorHex = "#89DDFF",
        commentHex = "#565F89"
    ),
    SyntaxColorPalette(
        id = "dracula",
        displayName = "Dracula",
        backgroundHex = "#181922",
        gutterBgHex = "#1B1C26",
        activeLineHex = "#242636",
        keywordHex = "#FF79C6",
        stringHex = "#F1FA8C",
        numberHex = "#BD93F9",
        functionHex = "#50FA7B",
        builtinHex = "#8BE9FD",
        decoratorHex = "#FFB86C",
        selfVarHex = "#FF5555",
        identifierHex = "#F8F8F2",
        operatorHex = "#FF79C6",
        commentHex = "#6272A4"
    ),
    SyntaxColorPalette(
        id = "gruvbox_dark",
        displayName = "Gruvbox",
        backgroundHex = "#1A1918",
        gutterBgHex = "#1E1C1A",
        activeLineHex = "#292623",
        keywordHex = "#FB4934",
        stringHex = "#B8BB26",
        numberHex = "#D3869B",
        functionHex = "#FABD2F",
        builtinHex = "#8EC07C",
        decoratorHex = "#FE8019",
        selfVarHex = "#83A598",
        identifierHex = "#EBDBB2",
        operatorHex = "#A89984",
        commentHex = "#928374"
    ),
    SyntaxColorPalette(
        id = "solarized_dark",
        displayName = "Solarized",
        backgroundHex = "#0D1E24",
        gutterBgHex = "#0F242B",
        activeLineHex = "#15303A",
        keywordHex = "#859900",
        stringHex = "#2AA198",
        numberHex = "#D33682",
        functionHex = "#268BD2",
        builtinHex = "#B58900",
        decoratorHex = "#CB4B16",
        selfVarHex = "#6C71C4",
        identifierHex = "#93A1A1",
        operatorHex = "#839496",
        commentHex = "#586E75"
    ),
    SyntaxColorPalette(
        id = "monochrome",
        displayName = "Monochrome",
        backgroundHex = "#121214",
        gutterBgHex = "#141417",
        activeLineHex = "#1F1F24",
        keywordHex = "#FFFFFF",
        stringHex = "#D4D4D8",
        numberHex = "#E4E4E7",
        functionHex = "#F4F4F5",
        builtinHex = "#D4D4D8",
        decoratorHex = "#B4B4BC",
        selfVarHex = "#E4E4E7",
        identifierHex = "#E4E4E7",
        operatorHex = "#A1A1AA",
        commentHex = "#71717A"
    )
)

data class AccentPreset(
    val name: String,
    val hex: String
)

val ACCENT_SWATCHES: List<AccentPreset> = listOf(
    AccentPreset("Cyan", "#38BDF8"),
    AccentPreset("Mint", "#34D399"),
    AccentPreset("Violet", "#A78BFA"),
    AccentPreset("Amber", "#FBBF24"),
    AccentPreset("Rose", "#FB7185"),
    AccentPreset("Coral", "#FB923C"),
    AccentPreset("White", "#FFFFFF")
)

fun parseHexColorInt(hex: String, fallback: Int = 0xFF38BDF8.toInt()): Int {
    return try {
        val clean = hex.trim().removePrefix("#")
        when (clean.length) {
            6 -> (0xFF000000L or clean.toLong(16)).toInt()
            8 -> clean.toLong(16).toInt()
            else -> fallback
        }
    } catch (_: Exception) {
        fallback
    }
}

data class IdeSettings(
    val fontSizeSp: Int = 14,
    val tabWidth: Int = 4,
    val lineHeightScale: Float = 1.35f,
    val softWrap: Boolean = false,
    val showLineNumbers: Boolean = true,
    val highlightCurrentLine: Boolean = true,
    val showIndentGuides: Boolean = true,
    val showWhitespace: Boolean = false,
    val boldKeywords: Boolean = true,
    val italicComments: Boolean = true,
    val autoIndent: Boolean = true,
    val autoCloseBrackets: Boolean = true,
    val commentShortcutAtLineStart: Boolean = true,
    val autoSaveEnabled: Boolean = false,
    val formatOnSave: Boolean = false,
    val realTimeLinting: Boolean = true,
    val ligaturesEnabled: Boolean = true,
    val zenModeByDefault: Boolean = false,
    val autoInstallMissingImports: Boolean = false,
    val watchdogMaxOutputLinesPerSec: Int = 500,
    val syntaxThemeId: String = "vivid_dark",
    val customSyntaxSpec: String = "",
    val accentColorHex: String = "#38BDF8",
    val gitUserName: String = "PySlate Developer",
    val gitUserEmail: String = "dev@pyslate.local",
    val toolbarKeyIds: List<String> = DEFAULT_TOOLBAR_KEYS.map { it.id },
    val updateRepoSlug: String = de.henni9000.BuildConfig.DEFAULT_UPDATE_REPO,
    val includePreReleaseUpdates: Boolean = true,
    val autoCheckUpdates: Boolean = true,
    val enableCodeCheckpoints: Boolean = false,
    val maxCheckpointsPerFile: Int = 40,
    val activeRunArgs: String = "",
    val activeRunEnv: String = ""
) {
    fun resolveSyntaxPalette(): SyntaxColorPalette {
        if (syntaxThemeId == "custom") {
            return SyntaxColorPalette.fromCustomSpec(customSyntaxSpec, SYNTAX_PRESETS.first())
        }
        return SYNTAX_PRESETS.firstOrNull { it.id == syntaxThemeId } ?: SYNTAX_PRESETS.first()
    }
}

val DEFAULT_TOOLBAR_KEYS: List<CodingToolbarKey> = listOf(
    CodingToolbarKey("tab", "TAB", "    ", ToolbarActionType.INDENT),
    CodingToolbarKey("outdent", "<-|", "", ToolbarActionType.OUTDENT),
    CodingToolbarKey("hash", "#", "#", ToolbarActionType.INSERT),
    CodingToolbarKey("parens", "()", "()", ToolbarActionType.PAIR),
    CodingToolbarKey("brackets", "[]", "[]", ToolbarActionType.PAIR),
    CodingToolbarKey("braces", "{}", "{}", ToolbarActionType.PAIR),
    CodingToolbarKey("colon", ":", ":", ToolbarActionType.INSERT),
    CodingToolbarKey("underscore", "_", "_", ToolbarActionType.INSERT),
    CodingToolbarKey("dquote", "\"\"", "\"\"", ToolbarActionType.PAIR),
    CodingToolbarKey("squote", "''", "''", ToolbarActionType.PAIR),
    CodingToolbarKey("equals", "=", "=", ToolbarActionType.INSERT),
    CodingToolbarKey("arrow", "->", " -> ", ToolbarActionType.INSERT),
    CodingToolbarKey("dup", "DUP", "", ToolbarActionType.DUPLICATE_LINE),
    CodingToolbarKey("del_line", "DEL", "", ToolbarActionType.DELETE_LINE),
    CodingToolbarKey("left", "<", "", ToolbarActionType.MOVE_LEFT),
    CodingToolbarKey("right", ">", "", ToolbarActionType.MOVE_RIGHT),
    CodingToolbarKey("up", "^", "", ToolbarActionType.MOVE_UP),
    CodingToolbarKey("down", "v", "", ToolbarActionType.MOVE_DOWN)
)

data class SyncConflict(
    val relativePath: String,
    val localContent: String,
    val cloudContent: String,
    val localHash: String,
    val cloudHash: String
)

enum class ConflictResolutionChoice {
    KEEP_LOCAL,
    KEEP_CLOUD,
    KEEP_BOTH
}

data class SyncState(
    val isSyncing: Boolean = false,
    val lastSyncedLabel: String = "Not synced yet",
    val syncedFilesCount: Int = 0,
    val excludedCount: Int = 0,
    val conflicts: List<SyncConflict> = emptyList(),
    val statusMessage: String? = null,
    val errorMessage: String? = null
)
