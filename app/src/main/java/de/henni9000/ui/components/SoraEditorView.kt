package de.henni9000.ui.components

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import de.henni9000.R
import de.henni9000.editor.PySlateEditorScheme
import de.henni9000.editor.PythonLanguage
import de.henni9000.model.DiagnosticIssue
import de.henni9000.model.DiagnosticSeverity
import de.henni9000.model.EditorTab
import de.henni9000.model.IdeSettings
import de.henni9000.model.ToolbarActionType
import de.henni9000.ui.theme.SlateBg
import de.henni9000.ui.theme.SlateBorder
import de.henni9000.ui.theme.SlateDimGray
import de.henni9000.ui.theme.SlateMutedGray
import io.github.rosemoe.sora.event.ClickEvent
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticRegion
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticsContainer
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.SelectionMovement

/**
 * Checks whether an active physical/Bluetooth keyboard is currently attached and unhidden.
 * Unlike Sora's built-in KeyboardUtils (which misfires when config.keyboard != KEYBOARD_NOKEYS
 * even while hardKeyboardHidden == HARDKEYBOARDHIDDEN_YES), this requires the hardware keyboard
 * to actually be active/visible (HARDKEYBOARDHIDDEN_NO).
 */
fun isPhysicalKeyboardActive(configuration: Configuration): Boolean {
    return configuration.keyboard != Configuration.KEYBOARD_NOKEYS &&
        configuration.keyboard != Configuration.KEYBOARD_UNDEFINED &&
        configuration.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO
}

private data class AppliedEditorConfig(
    val isEditable: Boolean,
    val isSoftKeyboardEnabled: Boolean,
    val fontSizeSp: Int,
    val lineHeightScale: Float,
    val tabWidth: Int,
    val softWrap: Boolean,
    val showLineNumbers: Boolean,
    val ligaturesEnabled: Boolean,
    val highlightCurrentLine: Boolean,
    val autoCloseBrackets: Boolean,
    val showIndentGuides: Boolean,
    val nonPrintableFlags: Int
)

class EditorBridge {
    var editorRef: CodeEditor? = null
    var isReadOnly: Boolean = false
    internal var boundTabId: String? = null
    internal var lastSyncedOrReportedText: String? = null
    internal var hasPendingLocalEdit: Boolean = false
    private var suppressContentCallback = false
    private var manualSoftInputOverride: Boolean? = null
    private var pendingFlushAction: (() -> Unit)? = null

    internal fun setPendingFlushAction(action: (() -> Unit)?) {
        pendingFlushAction = action
    }

    fun flushPendingContentChange() {
        val action = pendingFlushAction ?: return
        pendingFlushAction = null
        action.invoke()
    }

    fun ensureFocus(editor: CodeEditor? = editorRef): CodeEditor? {
        val target = editor ?: return null
        if (!target.isFocused) {
            target.requestFocusFromTouch()
            target.requestFocus()
        }
        return target
    }

    private fun insertOrReplaceAtCursor(
        editor: CodeEditor,
        text: String,
        relativeCursorOffset: Int = text.length
    ) {
        if (editor.isEditable) {
            editor.insertText(text, relativeCursorOffset)
            return
        }
        val cursor = editor.cursor
        val baseIndex = cursor.left
        if (cursor.isSelected) {
            editor.text.replace(cursor.leftLine, cursor.leftColumn, cursor.rightLine, cursor.rightColumn, text)
        } else {
            editor.text.insert(cursor.leftLine, cursor.leftColumn, text)
        }
        val targetIndex = (baseIndex + relativeCursorOffset).coerceIn(0, editor.text.length)
        val pos = editor.text.indexer.getCharPosition(targetIndex)
        editor.setSelection(pos.line, pos.column, true)
    }

    fun applyToolbarAction(
        actionType: ToolbarActionType,
        textToInsert: String,
        tabWidth: Int,
        commentShortcutAtLineStart: Boolean = true
    ): Boolean {
        val editor = ensureFocus() ?: return false
        if (isReadOnly) return false
        val cursor = editor.cursor
        when (actionType) {
            ToolbarActionType.INSERT -> {
                if (textToInsert == "#" && commentShortcutAtLineStart) {
                    toggleLineStartComments(editor)
                } else {
                    insertOrReplaceAtCursor(editor, textToInsert, textToInsert.length)
                }
            }
            ToolbarActionType.PAIR -> {
                val left = textToInsert.take(1)
                val right = textToInsert.drop(1)
                if (cursor.isSelected) {
                    val selected = editor.text.subSequence(cursor.left, cursor.right).toString()
                    val wrapped = "$left$selected$right"
                    editor.text.replace(cursor.left, cursor.right, wrapped)
                } else {
                    insertOrReplaceAtCursor(editor, "$left$right", 1)
                }
            }
            ToolbarActionType.INDENT -> {
                val spaces = " ".repeat(tabWidth)
                insertOrReplaceAtCursor(editor, spaces, spaces.length)
            }
            ToolbarActionType.OUTDENT -> {
                val line = cursor.leftLine
                val lineStr = editor.text.getLineString(line)
                val leadingSpaces = lineStr.takeWhile { it == ' ' }.length
                val removeCount = leadingSpaces.coerceAtMost(tabWidth)
                if (removeCount > 0) {
                    editor.text.delete(line, 0, line, removeCount)
                }
            }
            ToolbarActionType.DUPLICATE_LINE -> {
                val line = cursor.leftLine
                val lineText = editor.text.getLineString(line)
                val lineLen = editor.text.getColumnCount(line)
                editor.text.insert(line, lineLen, "\n$lineText")
                val targetCol = cursor.leftColumn.coerceAtMost(lineText.length)
                editor.setSelection(line + 1, targetCol, true)
            }
            ToolbarActionType.DELETE_LINE -> {
                val line = cursor.leftLine
                val lineCount = editor.text.lineCount
                when {
                    lineCount <= 1 -> {
                        val len = editor.text.getColumnCount(0)
                        if (len > 0) editor.text.delete(0, 0, 0, len)
                    }
                    line < lineCount - 1 -> {
                        editor.text.delete(line, 0, line + 1, 0)
                    }
                    else -> {
                        val prevLen = editor.text.getColumnCount(line - 1)
                        val curLen = editor.text.getColumnCount(line)
                        editor.text.delete(line - 1, prevLen, line, curLen)
                    }
                }
            }
            ToolbarActionType.MOVE_LEFT -> editor.moveSelection(SelectionMovement.LEFT)
            ToolbarActionType.MOVE_RIGHT -> editor.moveSelection(SelectionMovement.RIGHT)
            ToolbarActionType.MOVE_UP -> editor.moveSelection(SelectionMovement.UP)
            ToolbarActionType.MOVE_DOWN -> editor.moveSelection(SelectionMovement.DOWN)
        }
        return true
    }

    private fun toggleLineStartComments(editor: CodeEditor) {
        val cursor = editor.cursor
        val startLine = cursor.leftLine
        val rawEndLine = cursor.rightLine
        val endLine = if (cursor.isSelected && cursor.rightColumn == 0 && rawEndLine > startLine) {
            rawEndLine - 1
        } else {
            rawEndLine
        }
        val lineIndices = (startLine..endLine).toList()
        val nonBlank = lineIndices.filter { editor.text.getLineString(it).isNotBlank() }
        val targetLines = nonBlank.ifEmpty { lineIndices }
        val shouldUncomment = targetLines.all { idx ->
            editor.text.getLineString(idx).startsWith("#")
        }

        if (shouldUncomment) {
            for (idx in targetLines) {
                val str = editor.text.getLineString(idx)
                val removeLen = when {
                    str.startsWith("# ") -> 2
                    str.startsWith("#") -> 1
                    else -> 0
                }
                if (removeLen > 0) {
                    editor.text.delete(idx, 0, idx, removeLen)
                }
            }
        } else {
            for (idx in targetLines) {
                editor.text.insert(idx, 0, "# ")
            }
        }
    }

    private fun findActivityWindow(ctx: Context): android.view.Window? {
        var cur: Context? = ctx
        while (cur is android.content.ContextWrapper) {
            if (cur is android.app.Activity) return cur.window
            cur = cur.baseContext
        }
        return (cur as? android.app.Activity)?.window
    }

    fun showSoftKeyboard(editor: CodeEditor? = editorRef) {
        val target = editor ?: return
        target.isDisableSoftKbdIfHardKbdAvailable = false
        target.isSoftKeyboardEnabled = true
        target.post {
            if (!target.isFocused) {
                target.requestFocusFromTouch()
                target.requestFocus()
            }
            target.showSoftInput()
            val imm = target.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            val shown = imm?.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT) ?: false
            if (!shown) {
                findActivityWindow(target.context)?.let { win ->
                    WindowCompat.getInsetsController(win, target).show(WindowInsetsCompat.Type.ime())
                }
            }
        }
    }

    fun hideSoftKeyboard(editor: CodeEditor? = editorRef) {
        val target = editor ?: return
        target.hideSoftInput()
        val imm = target.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(target.windowToken, 0)
        findActivityWindow(target.context)?.let { win ->
            WindowCompat.getInsetsController(win, target).hide(WindowInsetsCompat.Type.ime())
        }
    }

    fun toggleSoftKeyboard(isImeVisible: Boolean) {
        val editor = editorRef ?: return
        if (isImeVisible) {
            manualSoftInputOverride = null
            hideSoftKeyboard(editor)
        } else {
            manualSoftInputOverride = true
            showSoftKeyboard(editor)
        }
    }

    fun clearManualSoftInputOverride() {
        manualSoftInputOverride = null
    }

    fun shouldEnableSoftKeyboard(hardwareKeyboardActive: Boolean): Boolean {
        return manualSoftInputOverride ?: !hardwareKeyboardActive
    }

    fun undo() {
        ensureFocus()?.undo()
    }

    fun redo() {
        ensureFocus()?.redo()
    }

    fun jumpToLine(lineOneBased: Int, columnOneBased: Int = 1) {
        val editor = ensureFocus() ?: return
        val maxLine = (editor.lineCount - 1).coerceAtLeast(0)
        val line = (lineOneBased - 1).coerceIn(0, maxLine)
        val col = (columnOneBased - 1).coerceIn(0, editor.text.getColumnCount(line))
        editor.setSelection(line, col, true)
    }

    fun selectRange(startLineOneBased: Int, startColOneBased: Int, endLineOneBased: Int, endColOneBased: Int) {
        val editor = ensureFocus() ?: return
        val maxLine = (editor.lineCount - 1).coerceAtLeast(0)
        val sLine = (startLineOneBased - 1).coerceIn(0, maxLine)
        val sCol = (startColOneBased - 1).coerceIn(0, editor.text.getColumnCount(sLine))
        val eLine = (endLineOneBased - 1).coerceIn(0, maxLine)
        val eCol = (endColOneBased - 1).coerceIn(0, editor.text.getColumnCount(eLine))
        runCatching {
            editor.setSelectionRegion(sLine, sCol, eLine, eCol)
        }.onFailure {
            editor.setSelection(sLine, sCol, true)
        }
    }

    fun replaceCurrentSelection(replacementText: String): Boolean {
        val editor = ensureFocus() ?: return false
        if (isReadOnly) return false
        val cursor = editor.cursor
        if (!cursor.isSelected) return false
        editor.text.replace(cursor.leftLine, cursor.leftColumn, cursor.rightLine, cursor.rightColumn, replacementText)
        val newCol = cursor.leftColumn + replacementText.length
        editor.setSelection(cursor.leftLine, newCol, true)
        return true
    }

    fun forceSetText(newText: String) {
        val editor = editorRef ?: return
        suppressContentCallback = true
        try {
            editor.setText(newText)
            lastSyncedOrReportedText = newText
            hasPendingLocalEdit = false
        } finally {
            suppressContentCallback = false
        }
    }

    fun wordUnderCursor(): String {
        val editor = editorRef ?: return ""
        val line = editor.cursor.leftLine
        val col = editor.cursor.leftColumn
        val text = editor.text.getLineString(line)
        if (text.isEmpty()) return ""
        var start = col.coerceIn(0, text.length)
        var end = start
        while (start > 0 && (text[start - 1].isLetterOrDigit() || text[start - 1] == '_' || text[start - 1] == '.')) start--
        while (end < text.length && (text[end].isLetterOrDigit() || text[end] == '_')) end++
        return if (end > start) text.substring(start, end) else ""
    }

    fun insertSnippet(snippetText: String): Boolean {
        val editor = ensureFocus() ?: return false
        if (isReadOnly) return false
        val line = editor.cursor.leftLine
        val currentLineStr = editor.text.getLineString(line)
        val baseIndent = currentLineStr.takeWhile { it == ' ' || it == '\t' }
        val normalized = snippetText.replace("\r\n", "\n")
        val indented = if (baseIndent.isNotEmpty() && normalized.contains("\n")) {
            normalized.lines().mapIndexed { idx, l ->
                if (idx == 0) l else "$baseIndent$l"
            }.joinToString("\n")
        } else {
            normalized
        }
        insertOrReplaceAtCursor(editor, indented, indented.length)
        return true
    }

    fun syncTextFromState(newText: String) {
        syncTextFromState(boundTabId ?: "", newText)
    }

    fun syncTextFromState(tabId: String, newText: String) {
        val switchedTab = boundTabId != tabId
        if (!switchedTab && (hasPendingLocalEdit || lastSyncedOrReportedText == newText)) return
        val editor = editorRef ?: return
        boundTabId = tabId
        hasPendingLocalEdit = false
        if (switchedTab) {
            pendingFlushAction = null
        }
        if (editor.text.toString() == newText) {
            lastSyncedOrReportedText = newText
            return
        }
        suppressContentCallback = true
        try {
            editor.setText(newText)
            lastSyncedOrReportedText = newText
        } finally {
            suppressContentCallback = false
        }
    }

    fun isCallbackSuppressed(): Boolean = suppressContentCallback
}

@Composable
fun SoraEditorView(
    tab: EditorTab,
    settings: IdeSettings,
    diagnostics: List<DiagnosticIssue>,
    missingAutoImports: List<String> = emptyList(),
    pausedLine: Int?,
    installedPackageNames: List<String>,
    workspaceDir: java.io.File? = null,
    sitePackagesDir: java.io.File? = null,
    bridge: EditorBridge,
    onContentChange: (String) -> Unit,
    onCursorMoved: (Int, Int) -> Unit,
    onToggleBreakpoint: (Int) -> Unit,
    onInspectDocs: (String) -> Unit,
    onAutoAddImports: () -> Unit = {},
    onFormatCode: () -> Unit,
    onSaveFile: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val hardwareKeyboardActive = remember(configuration) { isPhysicalKeyboardActive(configuration) }
    val latestHardwareKeyboardActive by rememberUpdatedState(hardwareKeyboardActive)

    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val latestTabId by rememberUpdatedState(tab.id)
    val latestOnContentChange by rememberUpdatedState(onContentChange)
    val latestOnCursorMoved by rememberUpdatedState(onCursorMoved)
    val latestSettings by rememberUpdatedState(settings)
    val latestPackages by rememberUpdatedState(installedPackageNames)
    val latestWorkspaceDir by rememberUpdatedState(workspaceDir)
    val latestSitePackagesDir by rememberUpdatedState(sitePackagesDir)

    val monoTypeface = remember(context) {
        ResourcesCompat.getFont(context, R.font.jetbrains_mono) ?: Typeface.MONOSPACE
    }

    val pythonLanguage = remember {
        PythonLanguage(
            autoIndentEnabled = { latestSettings.autoIndent },
            tabWidthProvider = { latestSettings.tabWidth },
            installedPackagesProvider = { latestPackages },
            workspaceDirProvider = { latestWorkspaceDir },
            sitePackagesDirProvider = { latestSitePackagesDir },
            boldKeywordsEnabled = { latestSettings.boldKeywords },
            italicCommentsEnabled = { latestSettings.italicComments }
        )
    }

    val editorScheme = remember {
        PySlateEditorScheme(
            palette = settings.resolveSyntaxPalette(),
            accentColorHex = settings.accentColorHex
        )
    }

    var editorInstance by remember { mutableStateOf<CodeEditor?>(null) }
    var pendingContentRunnable by remember { mutableStateOf<Runnable?>(null) }
    var pendingCursorRunnable by remember { mutableStateOf<Runnable?>(null) }
    var appliedConfig by remember { mutableStateOf<AppliedEditorConfig?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            val owned = editorInstance
            pendingContentRunnable?.let { owned?.removeCallbacks(it) }
            pendingCursorRunnable?.let { owned?.removeCallbacks(it) }
            bridge.flushPendingContentChange()
            bridge.setPendingFlushAction(null)
            owned?.setEditorLanguage(EmptyLanguage())
            owned?.release()
            if (owned != null && bridge.editorRef === owned) {
                bridge.editorRef = null
            }
        }
    }

    // Reset manual override when hardware keyboard connection state flips
    LaunchedEffect(hardwareKeyboardActive) {
        bridge.clearManualSoftInputOverride()
        editorInstance?.let { ed ->
            ed.isDisableSoftKbdIfHardKbdAvailable = false
            ed.isSoftKeyboardEnabled = !hardwareKeyboardActive
            if (hardwareKeyboardActive) {
                bridge.hideSoftKeyboard(ed)
            }
        }
    }

    LaunchedEffect(
        settings.syntaxThemeId,
        settings.customSyntaxSpec,
        settings.accentColorHex,
        settings.boldKeywords,
        settings.italicComments
    ) {
        val palette = settings.resolveSyntaxPalette()
        editorScheme.applyPalette(palette, settings.accentColorHex)
        editorInstance?.let { ed ->
            ed.colorScheme = editorScheme
            pythonLanguage.rerunAnalysis()
            ed.invalidate()
        }
    }

    LaunchedEffect(tab.id) {
        editorInstance?.let { ed ->
            pendingContentRunnable?.let { ed.removeCallbacks(it) }
            pendingCursorRunnable?.let { ed.removeCallbacks(it) }
        }
    }

    LaunchedEffect(tab.id, tab.content) {
        bridge.syncTextFromState(tab.id, tab.content)
    }

    LaunchedEffect(tab.id, tab.cursorLine) {
        val editor = editorInstance ?: return@LaunchedEffect
        if (tab.cursorLine > 0 && editor.cursor.leftLine + 1 != tab.cursorLine) {
            bridge.jumpToLine(tab.cursorLine, tab.cursorColumn)
        }
    }

    LaunchedEffect(pausedLine) {
        if (pausedLine != null) {
            bridge.jumpToLine(pausedLine, 1)
        }
    }

    LaunchedEffect(diagnostics, tab.id) {
        val editor = editorInstance ?: return@LaunchedEffect
        val text = editor.text
        val container = DiagnosticsContainer()
        diagnostics.forEach { issue ->
            val lineIdx = (issue.line - 1).coerceIn(0, (text.lineCount - 1).coerceAtLeast(0))
            val startIdx = text.getCharIndex(lineIdx, 0)
            val lineLen = text.getColumnCount(lineIdx)
            val endIdx = (startIdx + lineLen.coerceAtLeast(1)).coerceAtMost(text.length)
            if (endIdx > startIdx) {
                val sev = when (issue.severity) {
                    DiagnosticSeverity.ERROR -> DiagnosticRegion.SEVERITY_ERROR
                    DiagnosticSeverity.WARNING -> DiagnosticRegion.SEVERITY_WARNING
                    DiagnosticSeverity.INFO -> DiagnosticRegion.SEVERITY_TYPO
                }
                container.addDiagnostic(DiagnosticRegion(startIdx, endIdx, sev))
            }
        }
        editor.diagnostics = container
    }

    Column(modifier = modifier.fillMaxSize().background(SlateBg)) {
        // Minimalist borderless editor utility bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .background(SlateBg)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.padding(end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val isBp = tab.cursorLine in tab.breakpoints
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onToggleBreakpoint(tab.cursorLine) }
                        .testTag("toggle_breakpoint_chip"),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isBp) accent.copy(alpha = 0.16f) else SlateBg)
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (isBp) accent else SlateDimGray)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isBp) "BP ${tab.cursorLine}" else "Ln ${tab.cursorLine}:${tab.cursorColumn}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isBp) accent else SlateMutedGray,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                if (pausedLine != null) {
                    Text(
                        text = "PAUSED :$pausedLine",
                        style = MaterialTheme.typography.labelSmall,
                        color = onAccent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(accent)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                } else if (tab.breakpoints.isNotEmpty()) {
                    Text(
                        text = "${tab.breakpoints.size} bp",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateDimGray
                    )
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (missingAutoImports.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onAutoAddImports)
                            .padding(horizontal = 2.dp)
                            .testTag("auto_import_chip"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(accent.copy(alpha = 0.16f))
                                .padding(horizontal = 7.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Outlined.AutoFixHigh, contentDescription = "Add missing imports", tint = accent, modifier = Modifier.size(13.dp))
                            Text(
                                text = "+import (${missingAutoImports.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = accent
                            )
                        }
                    }
                }
                EditorActionIcon(
                    icon = Icons.AutoMirrored.Outlined.Undo,
                    contentDescription = "Undo",
                    testTag = "undo_code_button",
                    onClick = { bridge.undo() }
                )
                EditorActionIcon(
                    icon = Icons.AutoMirrored.Outlined.Redo,
                    contentDescription = "Redo",
                    testTag = "redo_code_button",
                    onClick = { bridge.redo() }
                )
                EditorActionIcon(
                    icon = Icons.AutoMirrored.Outlined.MenuBook,
                    contentDescription = "Quick docs",
                    testTag = "inspect_docs_button",
                    onClick = { onInspectDocs(bridge.wordUnderCursor()) }
                )
                EditorActionIcon(
                    icon = Icons.AutoMirrored.Outlined.FormatAlignLeft,
                    contentDescription = "Format code",
                    testTag = "format_code_button",
                    onClick = onFormatCode
                )
                EditorActionIcon(
                    icon = Icons.Outlined.Save,
                    contentDescription = if (tab.isDirty) "Save file (unsaved changes)" else "Saved",
                    highlighted = tab.isDirty,
                    testTag = "save_file_button",
                    onClick = onSaveFile
                )
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = SlateBorder.copy(alpha = 0.7f))

        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("sora_code_editor"),
            factory = { ctx ->
                CodeEditor(ctx).apply {
                    val softKbdEnabled = !tab.isReadOnly && bridge.shouldEnableSoftKeyboard(latestHardwareKeyboardActive)
                    val nonPrintableFlags = if (settings.showWhitespace) {
                        CodeEditor.FLAG_DRAW_WHITESPACE_LEADING or
                            CodeEditor.FLAG_DRAW_WHITESPACE_INNER or
                            CodeEditor.FLAG_DRAW_WHITESPACE_TRAILING
                    } else {
                        0
                    }

                    isFocusable = true
                    isFocusableInTouchMode = true
                    isEditable = !tab.isReadOnly
                    // Bypass Sora's KeyboardUtils check which misfires when hardKeyboardHidden == YES
                    isDisableSoftKbdIfHardKbdAvailable = false
                    isSoftKeyboardEnabled = softKbdEnabled

                    colorScheme = editorScheme
                    setEditorLanguage(pythonLanguage)
                    typefaceText = monoTypeface
                    typefaceLineNumber = monoTypeface
                    setTextSize(settings.fontSizeSp.toFloat())
                    setLineSpacing(0f, settings.lineHeightScale)
                    tabWidth = settings.tabWidth
                    isWordwrap = settings.softWrap
                    isLineNumberEnabled = settings.showLineNumbers
                    isLigatureEnabled = settings.ligaturesEnabled
                    isHighlightCurrentLine = settings.highlightCurrentLine
                    isHighlightBracketPair = true
                    props.symbolPairAutoCompletion = settings.autoCloseBrackets
                    props.drawSideBlockLine = settings.showIndentGuides
                    this.nonPrintablePaintingFlags = nonPrintableFlags
                    getComponent(io.github.rosemoe.sora.widget.component.EditorAutoCompletion::class.java).isEnabled = true
                    isScalable = true
                    setPinLineNumber(true)
                    setText(tab.content)

                    bridge.boundTabId = tab.id
                    bridge.lastSyncedOrReportedText = tab.content
                    bridge.hasPendingLocalEdit = false
                    bridge.isReadOnly = tab.isReadOnly
                    bridge.editorRef = this
                    appliedConfig = AppliedEditorConfig(
                        isEditable = !tab.isReadOnly,
                        isSoftKeyboardEnabled = softKbdEnabled,
                        fontSizeSp = settings.fontSizeSp,
                        lineHeightScale = settings.lineHeightScale,
                        tabWidth = settings.tabWidth,
                        softWrap = settings.softWrap,
                        showLineNumbers = settings.showLineNumbers,
                        ligaturesEnabled = settings.ligaturesEnabled,
                        highlightCurrentLine = settings.highlightCurrentLine,
                        autoCloseBrackets = settings.autoCloseBrackets,
                        showIndentGuides = settings.showIndentGuides,
                        nonPrintableFlags = nonPrintableFlags
                    )
                    editorInstance = this

                    subscribeEvent(ContentChangeEvent::class.java) { event, _ ->
                        if (!bridge.isCallbackSuppressed()) {
                            val scheduledTabId = latestTabId
                            val flushBlock: () -> Unit = {
                                pendingContentRunnable?.let { removeCallbacks(it) }
                                pendingContentRunnable = null
                                bridge.hasPendingLocalEdit = false
                                bridge.setPendingFlushAction(null)
                                if (bridge.boundTabId == scheduledTabId && latestTabId == scheduledTabId) {
                                    val updatedText = text.toString()
                                    bridge.lastSyncedOrReportedText = updatedText
                                    latestOnContentChange(updatedText)
                                }
                            }
                            bridge.hasPendingLocalEdit = true
                            bridge.setPendingFlushAction(flushBlock)
                            pendingContentRunnable?.let { removeCallbacks(it) }
                            val runnable = Runnable { flushBlock() }
                            pendingContentRunnable = runnable
                            postDelayed(runnable, 120L)

                            if (event.action == ContentChangeEvent.ACTION_INSERT &&
                                event.changedText.length == 1 &&
                                event.changedText[0] == '.'
                            ) {
                                post {
                                    runCatching {
                                        getComponent(io.github.rosemoe.sora.widget.component.EditorAutoCompletion::class.java)
                                            .requireCompletion()
                                    }
                                }
                            }
                        }
                    }

                    subscribeEvent(SelectionChangeEvent::class.java) { event, _ ->
                        val targetLine = event.left.line + 1
                        val targetCol = event.left.column + 1
                        pendingCursorRunnable?.let { removeCallbacks(it) }
                        val runnable = Runnable {
                            pendingCursorRunnable = null
                            latestOnCursorMoved(targetLine, targetCol)
                        }
                        pendingCursorRunnable = runnable
                        postDelayed(runnable, 120L)
                    }

                    subscribeEvent(ClickEvent::class.java) { _, _ ->
                        val enableSoftKbd = isEditable && bridge.shouldEnableSoftKeyboard(latestHardwareKeyboardActive)
                        if (isDisableSoftKbdIfHardKbdAvailable) {
                            isDisableSoftKbdIfHardKbdAvailable = false
                        }
                        if (isSoftKeyboardEnabled != enableSoftKbd) {
                            isSoftKeyboardEnabled = enableSoftKbd
                        }
                        if (enableSoftKbd) {
                            val imeVisible = ViewCompat.getRootWindowInsets(this)
                                ?.isVisible(WindowInsetsCompat.Type.ime()) == true
                            if (!isFocused || !imeVisible) {
                                bridge.showSoftKeyboard(this)
                            }
                        }
                    }
                }
            },
            update = { editor ->
                if (bridge.editorRef !== editor) {
                    bridge.editorRef = editor
                }
                bridge.isReadOnly = tab.isReadOnly

                val desiredFlags = if (settings.showWhitespace) {
                    CodeEditor.FLAG_DRAW_WHITESPACE_LEADING or
                        CodeEditor.FLAG_DRAW_WHITESPACE_INNER or
                        CodeEditor.FLAG_DRAW_WHITESPACE_TRAILING
                } else {
                    0
                }
                val desired = AppliedEditorConfig(
                    isEditable = !tab.isReadOnly,
                    isSoftKeyboardEnabled = !tab.isReadOnly && bridge.shouldEnableSoftKeyboard(latestHardwareKeyboardActive),
                    fontSizeSp = settings.fontSizeSp,
                    lineHeightScale = settings.lineHeightScale,
                    tabWidth = settings.tabWidth,
                    softWrap = settings.softWrap,
                    showLineNumbers = settings.showLineNumbers,
                    ligaturesEnabled = settings.ligaturesEnabled,
                    highlightCurrentLine = settings.highlightCurrentLine,
                    autoCloseBrackets = settings.autoCloseBrackets,
                    showIndentGuides = settings.showIndentGuides,
                    nonPrintableFlags = desiredFlags
                )

                val prev = appliedConfig
                if (prev != desired) {
                    if (prev == null || prev.isEditable != desired.isEditable) {
                        editor.isEditable = desired.isEditable
                    }
                    if (editor.isDisableSoftKbdIfHardKbdAvailable) {
                        editor.isDisableSoftKbdIfHardKbdAvailable = false
                    }
                    if (prev == null || prev.isSoftKeyboardEnabled != desired.isSoftKeyboardEnabled) {
                        editor.isSoftKeyboardEnabled = desired.isSoftKeyboardEnabled
                    }
                    if (prev == null || prev.fontSizeSp != desired.fontSizeSp) {
                        editor.setTextSize(desired.fontSizeSp.toFloat())
                    }
                    if (prev == null || prev.lineHeightScale != desired.lineHeightScale) {
                        editor.setLineSpacing(0f, desired.lineHeightScale)
                    }
                    if (prev == null || prev.tabWidth != desired.tabWidth) {
                        editor.tabWidth = desired.tabWidth
                    }
                    if (prev == null || prev.softWrap != desired.softWrap) {
                        editor.isWordwrap = desired.softWrap
                    }
                    if (prev == null || prev.showLineNumbers != desired.showLineNumbers) {
                        editor.isLineNumberEnabled = desired.showLineNumbers
                    }
                    if (prev == null || prev.ligaturesEnabled != desired.ligaturesEnabled) {
                        editor.isLigatureEnabled = desired.ligaturesEnabled
                    }
                    if (prev == null || prev.highlightCurrentLine != desired.highlightCurrentLine) {
                        editor.isHighlightCurrentLine = desired.highlightCurrentLine
                    }
                    if (prev == null || prev.autoCloseBrackets != desired.autoCloseBrackets) {
                        editor.props.symbolPairAutoCompletion = desired.autoCloseBrackets
                    }
                    if (prev == null || prev.showIndentGuides != desired.showIndentGuides) {
                        editor.props.drawSideBlockLine = desired.showIndentGuides
                    }
                    if (prev == null || prev.nonPrintableFlags != desired.nonPrintableFlags) {
                        editor.nonPrintablePaintingFlags = desired.nonPrintableFlags
                    }
                    appliedConfig = desired
                }
            }
        )
    }
}

@Composable
private fun EditorActionIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    testTag: String,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(48.dp)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (highlighted) accent else SlateMutedGray,
                modifier = Modifier.size(18.dp)
            )
            if (highlighted) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
            }
        }
    }
}
