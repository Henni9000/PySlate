package de.henni9000.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SubdirectoryArrowRight
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.henni9000.model.BottomPaneTab
import de.henni9000.model.DebugRunState
import de.henni9000.model.DebuggerState
import de.henni9000.model.DiagnosticIssue
import de.henni9000.model.DiagnosticSeverity
import de.henni9000.model.SearchMatch
import de.henni9000.model.SearchScope
import de.henni9000.model.TerminalEntry
import de.henni9000.runtime.DebugStepCommand
import de.henni9000.service.BackgroundRunStatus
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
import de.henni9000.viewmodel.IdeUiState

@Composable
fun BottomToolPane(
    state: IdeUiState,
    backgroundStatus: BackgroundRunStatus,
    onSelectTab: (BottomPaneTab) -> Unit,
    onToggleExpanded: () -> Unit,
    onSubmitRepl: (String) -> Unit,
    onSubmitStdinInput: (String) -> Unit = {},
    onSendStdinEof: () -> Unit = {},
    onClearTerminal: () -> Unit,
    onStopBackground: () -> Unit,
    onDebugCommand: (DebugStepCommand) -> Unit,
    onAddWatch: (String) -> Unit,
    onJumpToLine: (Int, Int) -> Unit,
    onUpdateSearch: (String?, String?, Boolean?, Boolean?, Boolean?, SearchScope?) -> Unit,
    onToggleReplaceRow: () -> Unit,
    onStepSearchMatch: (Boolean) -> Unit,
    onReplaceSingle: () -> Unit,
    onReplaceAll: () -> Unit,
    onOpenSearchMatch: (SearchMatch) -> Unit,
    onTerminalLineClick: (String) -> Unit = {},
    onNavigateReplHistory: (Boolean) -> String? = { null },
    onRegexPatternChange: (String) -> Unit = {},
    onRegexInputChange: (String) -> Unit = {},
    onJsonInputChange: (String) -> Unit = {},
    onFormatJson: () -> Unit = {},
    modifier: Modifier = Modifier,
    isSidePane: Boolean = false
) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(SlateBg)
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)

        // Minimalist flat tab bar header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .background(SlateSurface)
                .padding(horizontal = if (isSidePane) 2.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(if (isSidePane) 0.dp else 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BottomPaneTab.entries.forEach { tab ->
                    val selected = state.bottomPaneTab == tab && state.isBottomPaneExpanded
                    val compactTitle = when (tab) {
                        BottomPaneTab.TERMINAL -> "REPL"
                        BottomPaneTab.DEBUGGER -> "Debug"
                        BottomPaneTab.PROBLEMS -> "Problems"
                        BottomPaneTab.SEARCH -> "Search"
                        BottomPaneTab.DEV_TOOLS -> "Tools"
                    }
                    val badge = when (tab) {
                        BottomPaneTab.PROBLEMS -> if (state.diagnostics.isNotEmpty()) " (${state.diagnostics.size})" else ""
                        BottomPaneTab.SEARCH -> if (state.searchResults.isNotEmpty()) " (${state.searchResults.size})" else ""
                        BottomPaneTab.DEBUGGER -> if (state.debuggerState.runState == DebugRunState.PAUSED) " · PAUSED" else ""
                        else -> ""
                    }
                    Column(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onSelectTab(tab) }
                            .padding(horizontal = if (isSidePane) 3.dp else 8.dp, vertical = 10.dp)
                            .testTag("bottom_tab_${tab.name.lowercase()}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "$compactTitle$badge",
                            style = if (isSidePane) {
                                MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp)
                            } else {
                                MaterialTheme.typography.labelSmall
                            },
                            color = if (selected) SlateWhite else SlateMutedGray,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .width(20.dp)
                                .height(2.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(if (selected) accent else SlateSurface)
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(20.dp)
                    .background(SlateBorder.copy(alpha = 0.7f))
            )

            if (state.isBottomPaneExpanded && state.bottomPaneTab == BottomPaneTab.TERMINAL) {
                IconButton(
                    onClick = onClearTerminal,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ClearAll,
                        contentDescription = "Clear console",
                        tint = SlateMutedGray,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            IconButton(
                onClick = onToggleExpanded,
                modifier = Modifier.size(48.dp).testTag("toggle_bottom_pane_button")
            ) {
                Icon(
                    imageVector = when {
                        isSidePane && state.isBottomPaneExpanded -> Icons.Outlined.ChevronRight
                        isSidePane && !state.isBottomPaneExpanded -> Icons.Outlined.ChevronLeft
                        state.isBottomPaneExpanded -> Icons.Outlined.ExpandMore
                        else -> Icons.Outlined.ExpandLess
                    },
                    contentDescription = if (state.isBottomPaneExpanded) "Collapse output pane" else "Expand output pane",
                    tint = SlateMutedGray,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        if (state.isBottomPaneExpanded) {
            HorizontalDivider(thickness = 0.5.dp, color = SlateBorder.copy(alpha = 0.6f))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                when (state.bottomPaneTab) {
                    BottomPaneTab.TERMINAL -> TerminalReplPane(
                        entries = state.terminalEntries,
                        pendingInputPrompt = state.pendingInputPrompt,
                        backgroundStatus = backgroundStatus,
                        onSubmitRepl = onSubmitRepl,
                        onSubmitStdinInput = onSubmitStdinInput,
                        onSendStdinEof = onSendStdinEof,
                        onStopBackground = onStopBackground,
                        onTerminalLineClick = onTerminalLineClick,
                        onNavigateReplHistory = onNavigateReplHistory
                    )
                    BottomPaneTab.DEBUGGER -> DebuggerPane(
                        debugger = state.debuggerState,
                        onCommand = onDebugCommand,
                        onAddWatch = onAddWatch
                    )
                    BottomPaneTab.PROBLEMS -> ProblemsPane(
                        diagnostics = state.diagnostics,
                        onJumpToLine = onJumpToLine
                    )
                    BottomPaneTab.SEARCH -> SearchReplacePane(
                        query = state.searchQuery,
                        replace = state.replaceQuery,
                        useRegex = state.searchUseRegex,
                        caseSensitive = state.searchCaseSensitive,
                        wholeWord = state.searchWholeWord,
                        scope = state.searchScope,
                        isReplaceExpanded = state.isReplaceRowExpanded,
                        activeMatchIndex = state.activeSearchMatchIndex,
                        results = state.searchResults,
                        onUpdateSearch = onUpdateSearch,
                        onToggleReplaceRow = onToggleReplaceRow,
                        onStepMatch = onStepSearchMatch,
                        onReplaceSingle = onReplaceSingle,
                        onReplaceAll = onReplaceAll,
                        onOpenMatch = onOpenSearchMatch
                    )
                    BottomPaneTab.DEV_TOOLS -> DevToolsPane(
                        state = state,
                        onRegexPatternChange = onRegexPatternChange,
                        onRegexInputChange = onRegexInputChange,
                        onJsonInputChange = onJsonInputChange,
                        onFormatJson = onFormatJson
                    )
                }
            }
        }
    }
}

@Composable
fun CollapsedSideToolRail(
    activeTab: BottomPaneTab,
    diagnosticsCount: Int,
    searchCount: Int,
    isDebuggerPaused: Boolean,
    isScriptRunning: Boolean,
    onExpand: () -> Unit,
    onSelectTab: (BottomPaneTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier = modifier
            .width(48.dp)
            .fillMaxHeight()
            .background(SlateSurface)
            .padding(vertical = 6.dp)
            .testTag("collapsed_side_tool_rail"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        IconButton(
            onClick = onExpand,
            modifier = Modifier
                .size(48.dp)
                .testTag("toggle_bottom_pane_button")
        ) {
            Icon(
                imageVector = Icons.Outlined.ChevronLeft,
                contentDescription = "Expand output pane",
                tint = SlateWhite,
                modifier = Modifier.size(20.dp)
            )
        }

        HorizontalDivider(thickness = 0.5.dp, color = SlateBorder)

        BottomPaneTab.entries.forEach { tab ->
            val isLastActive = activeTab == tab
            val hasBadge = when (tab) {
                BottomPaneTab.TERMINAL -> isScriptRunning
                BottomPaneTab.DEBUGGER -> isDebuggerPaused
                BottomPaneTab.PROBLEMS -> diagnosticsCount > 0
                BottomPaneTab.SEARCH -> searchCount > 0
                BottomPaneTab.DEV_TOOLS -> false
            }
            val icon = when (tab) {
                BottomPaneTab.TERMINAL -> Icons.Outlined.Terminal
                BottomPaneTab.DEBUGGER -> Icons.Outlined.BugReport
                BottomPaneTab.PROBLEMS -> Icons.Outlined.ErrorOutline
                BottomPaneTab.SEARCH -> Icons.Outlined.Search
                BottomPaneTab.DEV_TOOLS -> Icons.Outlined.Build
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelectTab(tab) }
                    .testTag("bottom_tab_${tab.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (isLastActive) accent.copy(alpha = 0.14f) else SlateSurfaceContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = "Open ${tab.label}",
                        tint = if (isLastActive) accent else SlateLightGray,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (hasBadge) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 7.dp, end = 7.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                if (tab == BottomPaneTab.PROBLEMS) MaterialTheme.colorScheme.error else accent
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun TerminalReplPane(
    entries: List<TerminalEntry>,
    pendingInputPrompt: String?,
    backgroundStatus: BackgroundRunStatus,
    onSubmitRepl: (String) -> Unit,
    onSubmitStdinInput: (String) -> Unit,
    onSendStdinEof: () -> Unit,
    onStopBackground: () -> Unit,
    onTerminalLineClick: (String) -> Unit,
    onNavigateReplHistory: (Boolean) -> String?
) {
    var replInput by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val accent = MaterialTheme.colorScheme.primary
    val tracebackRegex = remember { Regex("""File\s+"([^"]+)",\s+line\s+(\d+)""") }

    LaunchedEffect(entries.size) {
        if (entries.isNotEmpty()) {
            listState.animateScrollToItem(entries.lastIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (backgroundStatus.isRunning) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SlateSurfaceHigh)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Running in BG: ${backgroundStatus.scriptName} (${backgroundStatus.elapsedSeconds}s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onStopBackground),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Text(
                        "Stop",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(accent)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(entries, key = { it.id }) { entry ->
                val isTracebackLink = tracebackRegex.containsMatchIn(entry.text)
                Text(
                    text = entry.text,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        textDecoration = if (isTracebackLink) TextDecoration.Underline else TextDecoration.None
                    ),
                    color = when {
                        isTracebackLink -> accent
                        entry.isError -> MaterialTheme.colorScheme.error
                        entry.isInputEcho -> SlateLightGray
                        entry.isSystemInfo -> SlateMutedGray
                        else -> SlateWhite
                    },
                    fontWeight = if (entry.isError || isTracebackLink) FontWeight.Medium else FontWeight.Normal,
                    modifier = if (isTracebackLink) {
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { onTerminalLineClick(entry.text) }
                            .padding(vertical = 1.dp)
                    } else Modifier
                )
            }
            if (backgroundStatus.outputLines.isNotEmpty()) {
                items(backgroundStatus.outputLines.takeLast(20)) { bgLine ->
                    Text(
                        text = bgLine,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = SlateLightGray
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        val activePrompt = pendingInputPrompt
        val isWaitingForInput = activePrompt != null
        val promptLabel = if (activePrompt != null) {
            activePrompt.takeIf { it.isNotEmpty() }?.trimEnd() ?: ">"
        } else {
            ">>>"
        }
        val submitAction = {
            if (isWaitingForInput) {
                onSubmitStdinInput(replInput)
                replInput = ""
            } else if (replInput.isNotBlank()) {
                onSubmitRepl(replInput)
                replInput = ""
            }
        }

        // Compact sleek REPL / interactive stdin input bar with history stepping
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SlateSurfaceContainer)
                .then(
                    if (isWaitingForInput) {
                        Modifier.padding(1.dp).clip(RoundedCornerShape(7.dp)).background(SlateSurfaceHigh)
                    } else Modifier
                )
                .padding(start = 10.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = promptLabel,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (isWaitingForInput) Modifier.widthIn(max = 160.dp) else Modifier
            )
            Spacer(Modifier.width(4.dp))
            BasicTextField(
                value = replInput,
                onValueChange = { replInput = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    color = SlateWhite
                ),
                cursorBrush = SolidColor(accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submitAction() }),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (replInput.isEmpty()) {
                            Text(
                                text = if (isWaitingForInput) "Type input and press Enter..." else "Python expression...",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = if (isWaitingForInput) SlateLightGray else SlateDimGray,
                                maxLines = 1
                            )
                        }
                        innerTextField()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .testTag("repl_input_field")
            )
            if (isWaitingForInput) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onSendStdinEof)
                        .testTag("stdin_eof_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "EOF",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = SlateMutedGray
                    )
                }
            } else {
                IconButton(
                    onClick = {
                        onNavigateReplHistory(true)?.let { replInput = it }
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Previous command", tint = SlateMutedGray, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = {
                        onNavigateReplHistory(false)?.let { replInput = it }
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Next command", tint = SlateMutedGray, modifier = Modifier.size(18.dp))
                }
            }
            IconButton(
                onClick = { submitAction() },
                modifier = Modifier.size(48.dp).testTag("repl_send_button")
            ) {
                val canSend = isWaitingForInput || replInput.isNotBlank()
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (canSend) accent else SlateSurfaceHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.Send,
                        contentDescription = if (isWaitingForInput) "Submit input" else "Evaluate REPL",
                        tint = if (canSend) MaterialTheme.colorScheme.onPrimary else SlateMutedGray,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DebuggerPane(
    debugger: DebuggerState,
    onCommand: (DebugStepCommand) -> Unit,
    onAddWatch: (String) -> Unit
) {
    var watchExpr by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val paused = debugger.runState == DebugRunState.PAUSED
            DebugControlButton(Icons.Outlined.PlayArrow, "Continue", enabled = paused, testTag = "debug_continue_button") {
                onCommand(DebugStepCommand.CONTINUE)
            }
            DebugControlButton(Icons.AutoMirrored.Outlined.Redo, "Step Over", enabled = paused, testTag = "debug_step_over_button") {
                onCommand(DebugStepCommand.STEP_OVER)
            }
            DebugControlButton(Icons.Outlined.SubdirectoryArrowRight, "Step Into", enabled = paused, testTag = "debug_step_into_button") {
                onCommand(DebugStepCommand.STEP_INTO)
            }
            DebugControlButton(Icons.Outlined.Stop, "Stop", enabled = debugger.runState != DebugRunState.IDLE, testTag = "debug_stop_button") {
                onCommand(DebugStepCommand.STOP)
            }
        }

        Spacer(Modifier.height(8.dp))

        if (debugger.runState == DebugRunState.IDLE) {
            Box(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "Tap 'Ln X:Y' above the editor to toggle a breakpoint, then tap Debug.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMutedGray,
                    textAlign = TextAlign.Center
                )
            }
            return
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item {
                Text(
                    text = if (debugger.pausedLine != null) "Paused at ${debugger.pausedFilePath}:${debugger.pausedLine}" else "Running...",
                    style = MaterialTheme.typography.labelLarge,
                    color = SlateWhite
                )
            }

            if (debugger.callStack.isNotEmpty()) {
                item {
                    Text("Call Stack", style = MaterialTheme.typography.labelSmall, color = SlateMutedGray)
                    debugger.callStack.reversed().forEach { frame ->
                        Text(
                            text = "${frame.functionName} (${frame.fileName}:${frame.lineNumber})",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = SlateLightGray
                        )
                    }
                }
            }

            item {
                HorizontalDivider(color = SlateBorder)
                Spacer(Modifier.height(4.dp))
                Text("Locals (${debugger.locals.size})", style = MaterialTheme.typography.labelSmall, color = SlateMutedGray)
            }

            items(debugger.locals, key = { it.name }) { v ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(SlateSurfaceContainer)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${v.name}: ${v.typeName}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = SlateLightGray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
                    )
                    Text(
                        v.valuePreview,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = SlateWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = watchExpr,
                        onValueChange = { watchExpr = it },
                        placeholder = { Text("Watch expression", style = MaterialTheme.typography.labelSmall) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = monochromeTextFieldColors()
                    )
                    Button(
                        onClick = {
                            if (watchExpr.isNotBlank()) {
                                onAddWatch(watchExpr)
                                watchExpr = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Watch")
                    }
                }
                debugger.watches.forEach { (expr, valStr) ->
                    Text(
                        "$expr = $valStr",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = SlateWhite
                    )
                }
            }
        }
    }
}

@Composable
private fun DebugControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .height(34.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(if (enabled) accent else SlateSurfaceContainer)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = label, tint = if (enabled) onAccent else SlateDimGray, modifier = Modifier.size(15.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = if (enabled) onAccent else SlateDimGray)
        }
    }
}

@Composable
private fun ProblemsPane(
    diagnostics: List<DiagnosticIssue>,
    onJumpToLine: (Int, Int) -> Unit
) {
    if (diagnostics.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No issues in current file.", style = MaterialTheme.typography.bodySmall, color = SlateMutedGray)
        }
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(diagnostics, key = { it.id }) { issue ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(SlateSurfaceContainer)
                    .clickable { onJumpToLine(issue.line, issue.column) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "[${issue.code}] ${issue.message}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (issue.severity == DiagnosticSeverity.ERROR) SlateWhite else SlateLightGray
                    )
                    Text(
                        text = "${issue.filePath} · Ln ${issue.line}:${issue.column}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMutedGray
                    )
                }
                Text(
                    text = issue.severity.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (issue.severity == DiagnosticSeverity.ERROR) MaterialTheme.colorScheme.error else SlateLightGray
                )
            }
        }
    }
}

@Composable
private fun SearchReplacePane(
    query: String,
    replace: String,
    useRegex: Boolean,
    caseSensitive: Boolean,
    wholeWord: Boolean,
    scope: SearchScope,
    isReplaceExpanded: Boolean,
    activeMatchIndex: Int,
    results: List<SearchMatch>,
    onUpdateSearch: (String?, String?, Boolean?, Boolean?, Boolean?, SearchScope?) -> Unit,
    onToggleReplaceRow: () -> Unit,
    onStepMatch: (Boolean) -> Unit,
    onReplaceSingle: () -> Unit,
    onReplaceAll: () -> Unit,
    onOpenMatch: (SearchMatch) -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Column(modifier = Modifier.fillMaxSize()) {
        // Row 1: Compact Search Input + Match Flags + Counter + Next/Prev + Expand Replace
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onToggleReplaceRow,
                modifier = Modifier.size(48.dp).testTag("toggle_replace_row_button")
            ) {
                Icon(
                    imageVector = if (isReplaceExpanded) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight,
                    contentDescription = "Toggle replace row",
                    tint = SlateLightGray,
                    modifier = Modifier.size(18.dp)
                )
            }

            BasicTextField(
                value = query,
                onValueChange = { onUpdateSearch(it, null, null, null, null, null) },
                singleLine = true,
                textStyle = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    color = SlateWhite
                ),
                cursorBrush = SolidColor(accent),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(SlateSurfaceContainer)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                "Search...",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = SlateDimGray
                            )
                        }
                        innerTextField()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("project_search_input")
            )
        }

        // Row 1b: Scrollable regex/case/word flags, scope toggle, match counter & navigation arrows
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ToggleChip("Aa", caseSensitive) { onUpdateSearch(null, null, null, !caseSensitive, null, null) }
                ToggleChip("\\b", wholeWord) { onUpdateSearch(null, null, null, null, !wholeWord, null) }
                ToggleChip(".*", useRegex) { onUpdateSearch(null, null, !useRegex, null, null, null) }
                ToggleChip(
                    label = if (scope == SearchScope.CURRENT_FILE) "File" else "Project",
                    selected = scope == SearchScope.CURRENT_FILE
                ) {
                    val nextScope = if (scope == SearchScope.CURRENT_FILE) SearchScope.WORKSPACE else SearchScope.CURRENT_FILE
                    onUpdateSearch(null, null, null, null, null, nextScope)
                }
            }
            val counterText = if (results.isEmpty()) "0/0" else "${activeMatchIndex + 1}/${results.size}"
            Text(
                text = counterText,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = if (results.isNotEmpty()) accent else SlateDimGray,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            IconButton(
                onClick = { onStepMatch(false) },
                enabled = results.isNotEmpty(),
                modifier = Modifier.size(48.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(SlateSurfaceContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Previous match", tint = if (results.isNotEmpty()) SlateWhite else SlateDimGray, modifier = Modifier.size(16.dp))
                }
            }
            IconButton(
                onClick = { onStepMatch(true) },
                enabled = results.isNotEmpty(),
                modifier = Modifier.size(48.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(SlateSurfaceContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Next match", tint = if (results.isNotEmpty()) SlateWhite else SlateDimGray, modifier = Modifier.size(16.dp))
                }
            }
        }

        // Row 2: Collapsible Replace Input & Micro Actions
        if (isReplaceExpanded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.width(48.dp))
                BasicTextField(
                    value = replace,
                    onValueChange = { onUpdateSearch(null, it, null, null, null, null) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        color = SlateWhite
                    ),
                    cursorBrush = SolidColor(accent),
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SlateSurfaceContainer)
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (replace.isEmpty()) {
                                Text(
                                    "Replace with...",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = SlateDimGray
                                )
                            }
                            innerTextField()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .testTag("project_replace_input")
                )

                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = results.isNotEmpty()) { onReplaceSingle() }
                        .padding(horizontal = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(SlateSurfaceHigh)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Replace",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (results.isNotEmpty()) SlateWhite else SlateDimGray
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = results.isNotEmpty()) { onReplaceAll() }
                        .padding(horizontal = 2.dp)
                        .testTag("replace_all_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (results.isNotEmpty()) accent else SlateSurfaceContainer)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "All",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (results.isNotEmpty()) MaterialTheme.colorScheme.onPrimary else SlateDimGray
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        if (results.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (query.isBlank()) "Enter a query to search files." else "No matches found.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateDimGray
                )
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(results.indices.toList(), key = { results[it].id }) { index ->
                    val match = results[index]
                    val isCurrent = index == activeMatchIndex
                    val previewAnnotated = remember(match.linePreview, match.startColumn, match.endColumn, accent) {
                        buildAnnotatedString {
                            val start = (match.startColumn - 1).coerceIn(0, match.linePreview.length)
                            val end = (match.endColumn - 1).coerceIn(start, match.linePreview.length)
                            append(match.linePreview.substring(0, start))
                            withStyle(SpanStyle(color = SlateBg, background = accent, fontWeight = FontWeight.Bold)) {
                                append(match.linePreview.substring(start, end))
                            }
                            append(match.linePreview.substring(end))
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isCurrent) accent.copy(alpha = 0.14f) else SlateSurfaceContainer)
                            .clickable { onOpenMatch(match) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = match.relativePath,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isCurrent) SlateWhite else SlateLightGray,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Ln ${match.lineNumber}:${match.startColumn}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = accent
                                )
                            }
                            Text(
                                text = previewAnnotated,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = SlateMutedGray,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DevToolsPane(
    state: IdeUiState,
    onRegexPatternChange: (String) -> Unit,
    onRegexInputChange: (String) -> Unit,
    onJsonInputChange: (String) -> Unit,
    onFormatJson: () -> Unit
) {
    var toolTab by remember { mutableIntStateOf(0) } // 0 = Regex Tester, 1 = JSON Formatter
    val accent = MaterialTheme.colorScheme.primary
    val clipboard = LocalClipboardManager.current

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToggleChip("Regex Tester", toolTab == 0) { toolTab = 0 }
            ToggleChip("JSON Formatter", toolTab == 1) { toolTab = 1 }
        }
        Spacer(Modifier.height(6.dp))

        if (toolTab == 0) {
            // Regex Tester
            BasicTextField(
                value = state.regexTesterPattern,
                onValueChange = onRegexPatternChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, color = SlateWhite),
                cursorBrush = SolidColor(accent),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(SlateSurfaceContainer)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (state.regexTesterPattern.isEmpty()) {
                            Text("Regex pattern (e.g. def\\s+(\\w+))", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = SlateDimGray)
                        }
                        innerTextField()
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
            )
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(SlateSurfaceContainer)
                    .padding(8.dp)
            ) {
                if (state.regexTesterInput.isEmpty()) {
                    Text("Test text...", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = SlateDimGray)
                }
                BasicTextField(
                    value = state.regexTesterInput,
                    onValueChange = onRegexInputChange,
                    textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, color = SlateLightGray),
                    cursorBrush = SolidColor(accent),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                )
            }
            Spacer(Modifier.height(4.dp))
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (state.regexTesterMatches.isEmpty()) {
                    item {
                        Text("No matches yet.", style = MaterialTheme.typography.labelSmall, color = SlateDimGray)
                    }
                } else {
                    items(state.regexTesterMatches) { m ->
                        Text(
                            text = m,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = if (m.startsWith("Regex Error")) MaterialTheme.colorScheme.error else accent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp))
                                .background(SlateSurfaceContainer)
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        } else {
            // JSON Formatter
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = state.jsonFormatterInput,
                    onValueChange = onJsonInputChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, color = SlateWhite),
                    cursorBrush = SolidColor(accent),
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SlateSurfaceContainer)
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (state.jsonFormatterInput.isEmpty()) {
                                Text("Paste raw JSON...", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = SlateDimGray)
                            }
                            innerTextField()
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onFormatJson() },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(accent)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Format", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Medium)
                    }
                }
                if (state.jsonFormatterOutput.isNotEmpty()) {
                    IconButton(
                        onClick = { clipboard.setText(AnnotatedString(state.jsonFormatterOutput)) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SlateSurfaceContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy JSON", tint = SlateWhite, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            LazyColumn(modifier = Modifier.weight(1f)) {
                item {
                    val err = state.jsonFormatterError
                    if (err != null) {
                        Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    } else if (state.jsonFormatterOutput.isNotEmpty()) {
                        Text(
                            text = state.jsonFormatterOutput,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = SlateLightGray
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 1.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp),
            color = if (selected) onAccent else SlateLightGray,
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(if (selected) accent else SlateSurfaceContainer)
                .padding(horizontal = 8.dp, vertical = 5.dp)
        )
    }
}
