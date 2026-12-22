package de.henni9000.viewmodel

import android.content.Context
import android.net.Uri
import de.henni9000.checkpoint.CodeCheckpointManager
import de.henni9000.model.CheckpointScope
import de.henni9000.model.CodeCheckpoint
import de.henni9000.model.EditorTab
import de.henni9000.model.SearchMatch
import de.henni9000.model.SearchScope
import de.henni9000.workspace.WorkspaceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class SearchAndCheckpointCoordinator(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<IdeUiState>,
    private val workspaceRepo: WorkspaceRepository,
    private val checkpointManager: CodeCheckpointManager,
    private val openFileByPath: (String, Int?, String?) -> Unit,
    private val refreshDocumentSymbols: () -> Unit,
    private val onCancelAutoSave: () -> Unit = {}
) {
    private var searchJob: Job? = null

    fun updateSearchParams(
        query: String? = null,
        replace: String? = null,
        regex: Boolean? = null,
        caseSensitive: Boolean? = null,
        wholeWord: Boolean? = null,
        searchScope: SearchScope? = null
    ) {
        uiState.update {
            it.copy(
                searchQuery = query ?: it.searchQuery,
                replaceQuery = replace ?: it.replaceQuery,
                searchUseRegex = regex ?: it.searchUseRegex,
                searchCaseSensitive = caseSensitive ?: it.searchCaseSensitive,
                searchWholeWord = wholeWord ?: it.searchWholeWord,
                searchScope = searchScope ?: it.searchScope
            )
        }
        runProjectSearch()
    }

    fun toggleReplaceRow() {
        uiState.update { it.copy(isReplaceRowExpanded = !it.isReplaceRowExpanded) }
    }

    fun stepSearchMatch(forward: Boolean) {
        val matches = uiState.value.searchResults
        if (matches.isEmpty()) return
        val cur = uiState.value.activeSearchMatchIndex
        val next = if (forward) {
            (cur + 1) % matches.size
        } else {
            if (cur - 1 < 0) matches.size - 1 else cur - 1
        }
        uiState.update { it.copy(activeSearchMatchIndex = next) }
        val targetMatch = matches.getOrNull(next) ?: return
        jumpToSearchMatch(targetMatch)
    }

    fun jumpToSearchMatch(match: SearchMatch) {
        openFileByPath(match.relativePath, match.lineNumber, match.safUriString)
        uiState.update { cur ->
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
        val state = uiState.value
        if (state.searchQuery.isBlank()) {
            uiState.update { it.copy(searchResults = emptyList(), activeSearchMatchIndex = 0) }
            return
        }
        val openTabsMap = state.openTabs.associate { it.relativePath to it.content }
        val targetRelative = if (state.searchScope == SearchScope.CURRENT_FILE) {
            state.activeTab?.relativePath
        } else null

        searchJob = scope.launch {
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
            uiState.update {
                it.copy(
                    searchResults = results,
                    activeSearchMatchIndex = if (results.isNotEmpty()) it.activeSearchMatchIndex.coerceIn(0, results.lastIndex) else 0
                )
            }
        }
    }

    fun replaceSingleMatch() {
        val state = uiState.value
        val matches = state.searchResults
        val idx = state.activeSearchMatchIndex
        val match = matches.getOrNull(idx) ?: return
        val tab = state.openTabs.firstOrNull { it.relativePath == match.relativePath }
        scope.launch {
            val originalContent = tab?.content ?: withContext(Dispatchers.IO) {
                runCatching {
                    if (match.safUriString != null) {
                        appContext.contentResolver.openInputStream(Uri.parse(match.safUriString))?.bufferedReader()?.use { it.readText() } ?: ""
                    } else {
                        val target = File(match.absolutePath)
                        val projectRoot = state.activeProjectDir?.let { dir -> runCatching { dir.canonicalPath }.getOrNull() }
                        val targetCanon = runCatching { target.canonicalPath }.getOrNull()
                        if (projectRoot != null && (targetCanon == null || !targetCanon.startsWith(projectRoot + File.separator))) {
                            return@runCatching null
                        }
                        if (!target.isFile || target.length() > 5L * 1024L * 1024L) {
                            return@runCatching null
                        }
                        target.readText()
                    }
                }.getOrNull()
            } ?: return@launch

            val lineSeparator = if (originalContent.contains("\r\n")) "\r\n" else "\n"
            val lines = originalContent.lines().toMutableList()
            val lineIdx = match.lineNumber - 1
            if (lineIdx in lines.indices) {
                val lineStr = lines[lineIdx]
                val startCol = (match.startColumn - 1).coerceIn(0, lineStr.length)
                val endCol = (match.endColumn - 1).coerceIn(startCol, lineStr.length)
                val newLineStr = lineStr.substring(0, startCol) + state.replaceQuery + lineStr.substring(endCol)
                lines[lineIdx] = newLineStr
                val newContent = lines.joinToString(lineSeparator)

                if (tab != null) {
                    onCancelAutoSave()
                    uiState.update { cur ->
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
                uiState.update { it.copy(snackbarMessage = "Replaced match in ${match.fileName}") }
                runProjectSearch()
            }
        }
    }

    fun replaceAllInProject() {
        val state = uiState.value
        val openTabsMap = state.openTabs.associate { it.relativePath to it.content }
        val targetRelative = if (state.searchScope == SearchScope.CURRENT_FILE) {
            state.activeTab?.relativePath
        } else null

        scope.launch {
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
            if (res.updatedOpenTabContents.isNotEmpty()) {
                onCancelAutoSave()
            }
            val updatedTabs = state.openTabs.map { tab ->
                val newContent = res.updatedOpenTabContents[tab.relativePath]
                if (newContent != null) {
                    tab.copy(content = newContent, savedContent = newContent)
                } else tab
            }
            val tree = state.activeProjectDir?.let { workspaceRepo.buildLocalTree(it) } ?: state.fileTree
            uiState.update {
                it.copy(
                    fileTree = tree,
                    openTabs = updatedTabs,
                    snackbarMessage = "Replaced ${res.matchesReplaced} match(es) across ${res.filesChanged} file(s)"
                )
            }
            runProjectSearch()
        }
    }

    fun loadCheckpoints() {
        val projectName = uiState.value.activeProjectName
        scope.launch {
            val list = checkpointManager.listCheckpoints(projectName)
            uiState.update { it.copy(codeCheckpoints = list) }
        }
    }

    fun createManualCheckpoint(label: String, notes: String = "") {
        val state = uiState.value
        val tab = state.activeTab ?: run {
            uiState.update { it.copy(snackbarMessage = "No active file to checkpoint") }
            return
        }
        val projectName = state.activeProjectName
        scope.launch {
            val cp = checkpointManager.createCheckpoint(
                projectName = projectName,
                label = label.ifBlank { "Checkpoint: ${tab.name}" },
                notes = notes,
                scope = CheckpointScope.FILE,
                targetFileRelativePath = tab.relativePath,
                fileContent = tab.content,
                isManual = true
            )
            loadCheckpoints()
            uiState.update { it.copy(snackbarMessage = "Created checkpoint '${cp.label}'") }
        }
    }

    fun restoreCheckpoint(checkpoint: CodeCheckpoint) {
        val projectName = uiState.value.activeProjectName
        scope.launch {
            val content = checkpointManager.getSnapshotContent(projectName, checkpoint.id) ?: run {
                uiState.update { it.copy(snackbarMessage = "Checkpoint snapshot data not found") }
                return@launch
            }
            val relPath = checkpoint.targetFileRelativePath ?: return@launch
            val tab = uiState.value.openTabs.firstOrNull { it.relativePath == relPath }
            if (tab != null) {
                onCancelAutoSave()
                runCatching { workspaceRepo.writeFile(tab.absolutePath, tab.safUriString, content) }
                uiState.update { cur ->
                    val tabs = cur.openTabs.map {
                        if (it.relativePath == relPath) it.copy(content = content, savedContent = content) else it
                    }
                    cur.copy(openTabs = tabs)
                }
            } else {
                val file = uiState.value.activeProjectDir?.let { WorkspaceRepository.resolveWithin(it, relPath) } ?: return@launch
                withContext(Dispatchers.IO) {
                    file.parentFile?.mkdirs()
                    file.writeText(content)
                }
                openFileByPath(relPath, null, null)
            }
            refreshDocumentSymbols()
            uiState.update {
                it.copy(
                    showCheckpointDiffDialog = false,
                    selectedCheckpointForDiff = null,
                    snackbarMessage = "Restored checkpoint '${checkpoint.label}'"
                )
            }
        }
    }

    fun deleteCheckpoint(checkpoint: CodeCheckpoint) {
        val projectName = uiState.value.activeProjectName
        scope.launch {
            checkpointManager.deleteCheckpoint(projectName, checkpoint.id)
            loadCheckpoints()
            uiState.update { it.copy(snackbarMessage = "Deleted checkpoint") }
        }
    }

    fun previewCheckpointDiff(checkpoint: CodeCheckpoint) {
        val projectName = uiState.value.activeProjectName
        scope.launch {
            val snapshotContent = checkpointManager.getSnapshotContent(projectName, checkpoint.id) ?: ""
            val relPath = checkpoint.targetFileRelativePath ?: ""
            val curContent = uiState.value.openTabs.firstOrNull { it.relativePath == relPath }?.content
                ?: withContext(Dispatchers.IO) {
                    runCatching {
                        uiState.value.activeProjectDir?.let {
                            WorkspaceRepository.resolveWithin(it, relPath)?.readText()
                        } ?: ""
                    }.getOrDefault("")
                }

            val diffLines = checkpointManager.computeDiff(snapshotContent, curContent)
            uiState.update {
                it.copy(
                    selectedCheckpointForDiff = checkpoint,
                    checkpointDiffLines = diffLines,
                    showCheckpointDiffDialog = true
                )
            }
        }
    }

    fun closeCheckpointDiffDialog() {
        uiState.update {
            it.copy(showCheckpointDiffDialog = false, selectedCheckpointForDiff = null, checkpointDiffLines = emptyList())
        }
    }

    fun triggerAutoCheckpoint(tab: EditorTab) {
        if (!uiState.value.settings.enableCodeCheckpoints) return
        val projectName = uiState.value.activeProjectName
        val maxRetention = uiState.value.settings.maxCheckpointsPerFile
        scope.launch {
            checkpointManager.createCheckpoint(
                projectName = projectName,
                label = "Auto ${tab.name}",
                notes = "Auto snapshot",
                scope = CheckpointScope.FILE,
                targetFileRelativePath = tab.relativePath,
                fileContent = tab.content,
                isManual = false,
                maxRetention = maxRetention
            )
            loadCheckpoints()
        }
    }
}
