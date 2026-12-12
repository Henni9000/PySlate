package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Redo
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.BottomPaneTab
import com.example.model.DebugRunState
import com.example.model.DebuggerState
import com.example.model.DiagnosticIssue
import com.example.model.DiagnosticSeverity
import com.example.model.SearchMatch
import com.example.model.TerminalEntry
import com.example.runtime.DebugStepCommand
import com.example.service.BackgroundRunStatus
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SlateBg
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateDimGray
import com.example.ui.theme.SlateLightGray
import com.example.ui.theme.SlateMutedGray
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceContainer
import com.example.ui.theme.SlateSurfaceHigh
import com.example.ui.theme.SlateWhite
import com.example.viewmodel.IdeUiState

@Composable
fun BottomToolPane(
    state: IdeUiState,
    backgroundStatus: BackgroundRunStatus,
    onSelectTab: (BottomPaneTab) -> Unit,
    onToggleExpanded: () -> Unit,
    onSubmitRepl: (String) -> Unit,
    onClearTerminal: () -> Unit,
    onStopBackground: () -> Unit,
    onDebugCommand: (DebugStepCommand) -> Unit,
    onAddWatch: (String) -> Unit,
    onJumpToLine: (Int, Int) -> Unit,
    onUpdateSearch: (String?, String?, Boolean?, Boolean?) -> Unit,
    onReplaceAll: () -> Unit,
    onOpenSearchMatch: (SearchMatch) -> Unit,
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
                .height(38.dp)
                .background(SlateSurface)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BottomPaneTab.entries.forEach { tab ->
                    val selected = state.bottomPaneTab == tab && state.isBottomPaneExpanded
                    val badge = when (tab) {
                        BottomPaneTab.PROBLEMS -> if (state.diagnostics.isNotEmpty()) " (${state.diagnostics.size})" else ""
                        BottomPaneTab.SEARCH -> if (state.searchResults.isNotEmpty()) " (${state.searchResults.size})" else ""
                        BottomPaneTab.DEBUGGER -> if (state.debuggerState.runState == DebugRunState.PAUSED) " · PAUSED" else ""
                        else -> ""
                    }
                    Column(
                        modifier = Modifier
                            .clickable { onSelectTab(tab) }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("bottom_tab_${tab.name.lowercase()}"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "${tab.label}$badge",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) SlateWhite else SlateMutedGray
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

            if (state.isBottomPaneExpanded && state.bottomPaneTab == BottomPaneTab.TERMINAL) {
                IconButton(
                    onClick = onClearTerminal,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ClearAll,
                        contentDescription = "Clear console",
                        tint = SlateMutedGray,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            IconButton(
                onClick = onToggleExpanded,
                modifier = Modifier
                    .size(36.dp)
                    .testTag("toggle_bottom_pane_button")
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
                    modifier = Modifier.size(18.dp)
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
                        backgroundStatus = backgroundStatus,
                        onSubmitRepl = onSubmitRepl,
                        onStopBackground = onStopBackground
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
                        results = state.searchResults,
                        onUpdateSearch = onUpdateSearch,
                        onReplaceAll = onReplaceAll,
                        onOpenMatch = onOpenSearchMatch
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
            }
            val icon = when (tab) {
                BottomPaneTab.TERMINAL -> Icons.Outlined.Terminal
                BottomPaneTab.DEBUGGER -> Icons.Outlined.BugReport
                BottomPaneTab.PROBLEMS -> Icons.Outlined.ErrorOutline
                BottomPaneTab.SEARCH -> Icons.Outlined.Search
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
    backgroundStatus: BackgroundRunStatus,
    onSubmitRepl: (String) -> Unit,
    onStopBackground: () -> Unit
) {
    var replInput by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val accent = MaterialTheme.colorScheme.primary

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
                    color = SlateWhite
                )
                Text(
                    "Stop",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent)
                        .clickable(onClick = onStopBackground)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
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
                Text(
                    text = entry.text,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = when {
                        entry.isError -> MaterialTheme.colorScheme.error
                        entry.isInputEcho -> SlateLightGray
                        entry.isSystemInfo -> SlateMutedGray
                        else -> SlateWhite
                    },
                    fontWeight = if (entry.isError) FontWeight.Medium else FontWeight.Normal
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

        // Compact sleek REPL input bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SlateSurfaceContainer)
                .padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = ">>>",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                color = accent
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (replInput.isEmpty()) {
                    Text(
                        text = "Python expression...",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = SlateDimGray
                    )
                }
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
                    keyboardActions = KeyboardActions(onSend = {
                        if (replInput.isNotBlank()) {
                            onSubmitRepl(replInput)
                            replInput = ""
                        }
                    }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("repl_input_field")
                )
            }
            IconButton(
                onClick = {
                    if (replInput.isNotBlank()) {
                        onSubmitRepl(replInput)
                        replInput = ""
                    }
                },
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (replInput.isNotBlank()) accent else SlateSurfaceHigh)
                    .testTag("repl_send_button")
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.Send,
                    contentDescription = "Evaluate REPL",
                    tint = if (replInput.isNotBlank()) MaterialTheme.colorScheme.onPrimary else SlateMutedGray,
                    modifier = Modifier.size(15.dp)
                )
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
            DebugControlButton(Icons.Outlined.Redo, "Step Over", enabled = paused, testTag = "debug_step_over_button") {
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
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Tap 'Ln X' in the editor bar to toggle a breakpoint, then tap Debug.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMutedGray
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
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("${v.name}: ${v.typeName}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = SlateLightGray)
                    Text(v.valuePreview, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = SlateWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        shape = RoundedCornerShape(8.dp)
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
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (enabled) accent else SlateSurfaceContainer)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = if (enabled) onAccent else SlateDimGray, modifier = Modifier.size(15.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = if (enabled) onAccent else SlateDimGray)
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
    results: List<SearchMatch>,
    onUpdateSearch: (String?, String?, Boolean?, Boolean?) -> Unit,
    onReplaceAll: () -> Unit,
    onOpenMatch: (SearchMatch) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { onUpdateSearch(it, null, null, null) },
                placeholder = { Text("Search...", style = MaterialTheme.typography.labelSmall) },
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("project_search_input"),
                colors = monochromeTextFieldColors()
            )
            OutlinedTextField(
                value = replace,
                onValueChange = { onUpdateSearch(null, it, null, null) },
                placeholder = { Text("Replace...", style = MaterialTheme.typography.labelSmall) },
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("project_replace_input"),
                colors = monochromeTextFieldColors()
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToggleChip(".*", useRegex) { onUpdateSearch(null, null, !useRegex, null) }
            ToggleChip("Aa", caseSensitive) { onUpdateSearch(null, null, null, !caseSensitive) }
            Spacer(Modifier.weight(1f))
            OutlinedButton(
                onClick = onReplaceAll,
                shape = RoundedCornerShape(7.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text("Replace All", style = MaterialTheme.typography.labelSmall, color = SlateWhite)
            }
        }
        Spacer(Modifier.height(6.dp))
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(results) { match ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(SlateSurfaceContainer)
                        .clickable { onOpenMatch(match) }
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${match.relativePath}:${match.lineNumber}", style = MaterialTheme.typography.labelSmall, color = SlateLightGray)
                        Text(match.linePreview, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = SlateMutedGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = if (selected) onAccent else SlateLightGray,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) accent else SlateSurfaceContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}
