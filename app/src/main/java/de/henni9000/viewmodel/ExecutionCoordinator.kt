package de.henni9000.viewmodel

import android.content.Context
import de.henni9000.model.BottomPaneTab
import de.henni9000.model.DebugRunState
import de.henni9000.model.DebuggerState
import de.henni9000.model.EditorTab
import de.henni9000.model.MissingImportInfo
import de.henni9000.model.MissingImportPrompt
import de.henni9000.model.TerminalEntry
import de.henni9000.model.WorkspaceFileNode
import de.henni9000.runtime.DebugSessionController
import de.henni9000.runtime.DebugStepCommand
import de.henni9000.runtime.ImportResolver
import de.henni9000.runtime.PygameSession
import de.henni9000.runtime.PythonInterpreter
import de.henni9000.runtime.PythonRuntimeManager
import de.henni9000.service.PythonRunnerService
import de.henni9000.workspace.WorkspaceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class ExecutionCoordinator(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<IdeUiState>,
    private val workspaceRepo: WorkspaceRepository,
    private val runtimeManager: PythonRuntimeManager,
    private val debugController: DebugSessionController,
    private val pygameSession: PygameSession,
    private val onSelectTab: (Int) -> Unit,
    private val onScheduleTabAnalysis: (EditorTab, Boolean) -> Unit,
    private val onAutoCheckpoint: (EditorTab) -> Unit,
    private val onRefreshGit: () -> Unit,
    private val onRefreshConnectivity: () -> Unit
) {
    private var replInterpreter: PythonInterpreter? = null
    private var activeRunJob: Job? = null
    private var pendingInputDeferred: CompletableDeferred<String?>? = null
    private var activeInputPrompt: String = ""

    private suspend fun requestStdinLine(prompt: String): String? {
        pendingInputDeferred?.cancel()
        val deferred = CompletableDeferred<String?>()
        pendingInputDeferred = deferred
        activeInputPrompt = prompt
        uiState.update {
            it.copy(
                pendingInputPrompt = prompt,
                bottomPaneTab = BottomPaneTab.TERMINAL,
                isBottomPaneExpanded = true
            )
        }
        return try {
            deferred.await()
        } finally {
            if (pendingInputDeferred === deferred) {
                pendingInputDeferred = null
                activeInputPrompt = ""
                uiState.update { it.copy(pendingInputPrompt = null) }
            }
        }
    }

    fun submitStdinInput(line: String) {
        val deferred = pendingInputDeferred ?: return
        val prompt = activeInputPrompt
        appendTerminal("$prompt$line", isInputEcho = true)
        deferred.complete(line)
    }

    fun sendStdinEof() {
        val deferred = pendingInputDeferred ?: return
        appendTerminal("${activeInputPrompt}^D", isSystemInfo = true)
        deferred.complete(null)
    }

    fun resetReplInterpreter(
        projectDir: File?,
        pkgs: Set<String>,
        envId: String = uiState.value.activeEnvId
    ) {
        replInterpreter = PythonInterpreter(
            workspaceDir = projectDir,
            installedPackages = pkgs,
            onPrint = { msg, err -> appendTerminal(msg, isError = err) },
            pygameSession = pygameSession,
            sitePackagesDir = runtimeManager.sitePackagesDir(envId),
            appContext = appContext,
            onInputRequest = ::requestStdinLine
        )
    }

    fun runFileNode(node: WorkspaceFileNode) {
        if (node.isDirectory) return
        scope.launch {
            val existingIdx = uiState.value.openTabs.indexOfFirst { it.relativePath == node.relativePath }
            if (existingIdx != -1) {
                onSelectTab(existingIdx)
            } else {
                val contentRes = runCatching { workspaceRepo.readFile(node) }
                if (contentRes.isFailure) {
                    uiState.update {
                        it.copy(snackbarMessage = "Cannot run ${node.name}: ${contentRes.exceptionOrNull()?.message ?: "read error"}")
                    }
                    return@launch
                }
                val content = contentRes.getOrThrow()
                val tab = EditorTab(
                    id = node.relativePath,
                    name = node.name,
                    relativePath = node.relativePath,
                    absolutePath = node.absolutePath,
                    safUriString = node.safUriString,
                    content = content,
                    savedContent = content
                )
                uiState.update { state ->
                    val updated = state.openTabs + tab
                    state.copy(openTabs = updated, activeTabIndex = updated.lastIndex)
                }
                onScheduleTabAnalysis(tab, true)
            }
            runActiveScript(debug = false, background = false)
        }
    }

    fun runActiveScript(debug: Boolean = false, background: Boolean = false) {
        val state = uiState.value
        val tab = state.activeTab ?: run {
            uiState.update { it.copy(snackbarMessage = "Open a Python file to run") }
            return
        }
        scope.launch {
            if (!tab.isReadOnly) {
                runCatching { workspaceRepo.writeFile(tab.absolutePath, tab.safUriString, tab.content) }
                onAutoCheckpoint(tab)
            }
            val execWorkDir = if (tab.isExternalDeviceFile) {
                File(tab.absolutePath).parentFile ?: state.activeProjectDir
            } else {
                state.activeProjectDir
            }
            val envPkgs = state.activeEnv?.packages ?: emptyList()
            val missing = ImportResolver.findMissingImports(tab.content, execWorkDir, envPkgs)
            if (missing.isNotEmpty()) {
                if (state.settings.autoInstallMissingImports) {
                    installMissingImports(missing) {
                        executeResolvedScript(tab, debug, background)
                    }
                } else {
                    uiState.update {
                        it.copy(
                            missingImportPrompt = MissingImportPrompt(
                                scriptPath = tab.relativePath,
                                missingImports = missing,
                                runAsDebug = debug,
                                runInBackground = background
                            )
                        )
                    }
                }
            } else {
                executeResolvedScript(tab, debug, background)
            }
        }
    }

    fun confirmInstallMissingImports(prompt: MissingImportPrompt) {
        uiState.update { it.copy(missingImportPrompt = null) }
        val tab = uiState.value.activeTab ?: return
        scope.launch {
            installMissingImports(prompt.missingImports) {
                executeResolvedScript(tab, prompt.runAsDebug, prompt.runInBackground)
            }
        }
    }

    fun skipMissingImportsAndRun(prompt: MissingImportPrompt) {
        uiState.update { it.copy(missingImportPrompt = null) }
        val tab = uiState.value.activeTab ?: return
        executeResolvedScript(tab, prompt.runAsDebug, prompt.runInBackground)
    }

    fun dismissMissingImportPrompt() {
        uiState.update { it.copy(missingImportPrompt = null) }
    }

    private suspend fun installMissingImports(missing: List<MissingImportInfo>, onDone: () -> Unit) {
        onRefreshConnectivity()
        if (!uiState.value.isOnline) {
            appendTerminal("Auto-install blocked: Device is offline. Running script with existing packages.", isError = true)
            uiState.update { it.copy(snackbarMessage = "Offline: Could not download missing packages") }
            onDone()
            return
        }
        val envId = uiState.value.activeEnvId
        val spDir = runtimeManager.sitePackagesDir(envId)
        for (item in missing) {
            appendTerminal("pip install ${item.pypiPackage} (${item.note})...", isSystemInfo = true)
            val pkg = ImportResolver.fetchPypiPackageDetails(item.pypiPackage, spDir)
            if (pkg == null) {
                appendTerminal("ERROR: Failed to download '${item.pypiPackage}' from PyPI.", isError = true)
                continue
            }
            val updatedEnvs = runtimeManager.installPackage(envId, pkg)
            uiState.update { it.copy(environments = updatedEnvs) }
            appendTerminal("Installed ${pkg.name}==${pkg.version}", isSystemInfo = true)
        }
        onDone()
    }

    private fun snapshotWorkspaceFiles(root: File?): Map<String, Pair<Long, Long>> {
        if (root == null || !root.exists()) return emptyMap()
        return root.walkTopDown()
            .filter { f ->
                val rel = f.relativeTo(root).path
                f.isFile && !rel.startsWith(".git") && !rel.contains("__pycache__") && !rel.startsWith(".venv") && !rel.startsWith("venv")
            }
            .associate { it.relativeTo(root).path.replace('\\', '/') to (it.lastModified() to it.length()) }
    }

    private suspend fun syncFilesAfterExecution(dir: File?, beforeSnapshot: Map<String, Pair<Long, Long>>) {
        if (dir == null || uiState.value.isSafWorkspace) return
        val afterSnapshot = snapshotWorkspaceFiles(dir)
        val createdOrUpdated = afterSnapshot.filter { (path, meta) ->
            val prev = beforeSnapshot[path]
            prev == null || meta != prev
        }.keys.sorted()

        val tree = workspaceRepo.buildLocalTree(dir)
        val updatedActiveTab: EditorTab? = null
        var syncedActive: EditorTab? = updatedActiveTab
        uiState.update { cur ->
            val refreshedTabs = cur.openTabs.mapIndexed { idx, tab ->
                if (tab.relativePath in createdOrUpdated && !tab.isDirty) {
                    val file = File(tab.absolutePath)
                    if (file.exists() && file.isFile) {
                        val ext = file.extension.lowercase()
                        if (ext !in setOf("png", "jpg", "jpeg", "webp", "bmp")) {
                            val updatedText = runCatching { file.readText() }.getOrDefault(tab.content)
                            val updated = tab.copy(content = updatedText, savedContent = updatedText)
                            if (idx == cur.activeTabIndex) syncedActive = updated
                            updated
                        } else tab
                    } else tab
                } else tab
            }
            cur.copy(
                fileTree = tree,
                openTabs = refreshedTabs,
                snackbarMessage = if (createdOrUpdated.isNotEmpty()) {
                    "Generated/updated: ${createdOrUpdated.take(2).joinToString(", ")}"
                } else cur.snackbarMessage
            )
        }
        syncedActive?.let { onScheduleTabAnalysis(it, true) }
        if (createdOrUpdated.isNotEmpty()) {
            appendTerminal("Workspace output: ${createdOrUpdated.joinToString(", ")}", isSystemInfo = true)
        }
        onRefreshGit()
    }

    private fun executeResolvedScript(tab: EditorTab, debug: Boolean, background: Boolean) {
        val state = uiState.value
        val execWorkDir = if (tab.isExternalDeviceFile) {
            File(tab.absolutePath).parentFile ?: state.activeProjectDir
        } else {
            state.activeProjectDir
        }
        if (background) {
            PythonRunnerService.startScript(
                context = appContext,
                scriptName = tab.name,
                scriptContent = tab.content,
                workspacePath = execWorkDir?.absolutePath,
                maxRate = state.settings.watchdogMaxOutputLinesPerSec
            )
            appendTerminal("[Background] Dispatched ${tab.name} to Foreground Service", isSystemInfo = true)
            uiState.update { it.copy(bottomPaneTab = BottomPaneTab.TERMINAL, isBottomPaneExpanded = true) }
            return
        }

        activeRunJob?.cancel()
        pygameSession.reset()
        val bps = tab.breakpoints
        debugController.reset(debugMode = debug, initialBreakpoints = bps)
        val pkgSet = state.activeEnv?.packages?.map { it.name }?.toSet() ?: emptySet()
        val spDir = runtimeManager.sitePackagesDir(state.activeEnvId)
        val beforeSnapshot = snapshotWorkspaceFiles(state.activeProjectDir)

        activeRunJob = scope.launch {
            val myJob = currentCoroutineContext()[Job]
            uiState.update {
                it.copy(
                    isScriptRunning = true,
                    bottomPaneTab = if (debug) BottomPaneTab.DEBUGGER else BottomPaneTab.TERMINAL,
                    isBottomPaneExpanded = true,
                    debuggerState = if (debug) DebuggerState(runState = DebugRunState.RUNNING) else DebuggerState()
                )
            }
            appendTerminal("$ python3 ${tab.name}" + if (debug) " [debug]" else "", isSystemInfo = true)

            val nativeRan = if (!debug && !state.isSafWorkspace) {
                runtimeManager.runNativeProcessIfAvailable(File(tab.absolutePath)) { line, isErr ->
                    appendTerminal(line, isError = isErr)
                }
            } else false

            if (!nativeRan) {
                val interpreter = PythonInterpreter(
                    workspaceDir = execWorkDir,
                    installedPackages = pkgSet,
                    onPrint = { line, isErr -> appendTerminal(line, isError = isErr) },
                    controller = debugController,
                    onPaused = { snapshot ->
                        uiState.update { cur ->
                            cur.copy(
                                bottomPaneTab = BottomPaneTab.DEBUGGER,
                                isBottomPaneExpanded = true,
                                debuggerState = cur.debuggerState.copy(
                                    runState = DebugRunState.PAUSED,
                                    pausedFilePath = snapshot.fileName,
                                    pausedLine = snapshot.lineNumber,
                                    callStack = snapshot.callStack,
                                    locals = snapshot.locals,
                                    globals = snapshot.globals
                                )
                            )
                        }
                    },
                    pygameSession = pygameSession,
                    sitePackagesDir = spDir,
                    appContext = appContext,
                    onInputRequest = ::requestStdinLine
                )
                val rawArgs = state.settings.activeRunArgs.trim()
                if (rawArgs.isNotEmpty()) {
                    val parsedArgs = rawArgs.split(Regex("\\s+")).filter { it.isNotBlank() }
                    interpreter.setCustomArgv(tab.name, parsedArgs)
                }
                val rawEnv = state.settings.activeRunEnv.trim()
                if (rawEnv.isNotEmpty()) {
                    val envMap = mutableMapOf<String, String>()
                    rawEnv.lines().forEach { l ->
                        val eq = l.indexOf('=')
                        if (eq > 0) {
                            val k = l.substring(0, eq).trim()
                            val v = l.substring(eq + 1).trim()
                            if (k.isNotEmpty()) envMap[k] = v
                        }
                    }
                    interpreter.setCustomEnv(envMap)
                }
                replInterpreter = interpreter
                try {
                    withContext(Dispatchers.IO) {
                        interpreter.executeScript(tab.name, tab.content)
                    }
                    appendTerminal("Process finished with exit code 0", isSystemInfo = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: InterruptedException) {
                    appendTerminal("Execution stopped: ${e.message}", isSystemInfo = true)
                } catch (e: Exception) {
                    appendTerminal("Traceback: ${e.message ?: "Runtime error"}", isError = true)
                } finally {
                    if (!pygameSession.keepWindowOpenAfterExit) {
                        pygameSession.closeWindow()
                    }
                }
            }

            syncFilesAfterExecution(state.activeProjectDir, beforeSnapshot)
            if (activeRunJob === myJob) {
                uiState.update {
                    it.copy(
                        isScriptRunning = false,
                        debuggerState = it.debuggerState.copy(runState = DebugRunState.IDLE, pausedLine = null)
                    )
                }
            }
        }
    }

    fun stopScriptExecution() {
        pendingInputDeferred?.complete(null)
        pendingInputDeferred = null
        activeInputPrompt = ""
        pygameSession.requestQuit()
        pygameSession.closeWindow()
        debugController.sendCommand(DebugStepCommand.STOP)
        activeRunJob?.cancel()
        uiState.update {
            it.copy(
                isScriptRunning = false,
                pendingInputPrompt = null,
                debuggerState = DebuggerState(runState = DebugRunState.IDLE)
            )
        }
        appendTerminal("Execution stopped by user", isSystemInfo = true)
    }

    fun savePygameSnapshot() {
        val dir = uiState.value.activeProjectDir ?: return
        val surf = pygameSession.getCurrentSurfaceSnapshot() ?: return
        scope.launch(Dispatchers.IO) {
            val stamp = SimpleDateFormat("HHmmss", Locale.US).format(Date())
            val outFile = File(dir, "pygame_snapshot_$stamp.png")
            surf.saveToFile(outFile)
            val tree = workspaceRepo.buildLocalTree(dir)
            uiState.update {
                it.copy(
                    fileTree = tree,
                    snackbarMessage = "Saved ${outFile.name}"
                )
            }
        }
    }

    fun sendDebugCommand(command: DebugStepCommand) {
        if (command == DebugStepCommand.STOP) {
            stopScriptExecution()
        } else {
            uiState.update {
                it.copy(debuggerState = it.debuggerState.copy(runState = DebugRunState.RUNNING))
            }
            debugController.sendCommand(command)
        }
    }

    fun addWatchExpression(expr: String) {
        val clean = expr.trim()
        if (clean.isEmpty()) return
        val interp = replInterpreter ?: return
        val locals = uiState.value.debuggerState.locals
        scope.launch {
            val value = withContext(Dispatchers.IO) {
                interp.evaluateWatchExpression(clean, locals)
            }
            uiState.update { cur ->
                cur.copy(debuggerState = cur.debuggerState.copy(watches = cur.debuggerState.watches + (clean to value)))
            }
        }
    }

    fun submitReplCommand(command: String) {
        val clean = command.trim()
        if (clean.isEmpty()) return
        uiState.update {
            val history = (it.replCommandHistory.filter { h -> h != clean } + clean).takeLast(100)
            it.copy(replCommandHistory = history, replHistoryIndex = -1)
        }
        appendTerminal(">>> $clean", isInputEcho = true)
        scope.launch {
            val interp = replInterpreter ?: PythonInterpreter(
                workspaceDir = uiState.value.activeProjectDir,
                installedPackages = uiState.value.activeEnv?.packages?.map { it.name }?.toSet() ?: emptySet(),
                onPrint = { msg, err -> appendTerminal(msg, isError = err) },
                pygameSession = pygameSession,
                sitePackagesDir = runtimeManager.sitePackagesDir(uiState.value.activeEnvId),
                appContext = appContext,
                onInputRequest = ::requestStdinLine
            ).also { replInterpreter = it }
            try {
                val res = withContext(Dispatchers.IO) {
                    interp.evaluateReplLine(clean)
                }
                if (res != null) appendTerminal(res)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                appendTerminal("Error: ${e.message}", isError = true)
            }
        }
    }

    fun clearTerminal() {
        uiState.update { it.copy(terminalEntries = emptyList()) }
    }

    fun appendTerminal(
        text: String,
        isError: Boolean = false,
        isInputEcho: Boolean = false,
        isSystemInfo: Boolean = false
    ) {
        uiState.update { state ->
            val updated = (state.terminalEntries + TerminalEntry(
                text = text,
                isError = isError,
                isInputEcho = isInputEcho,
                isSystemInfo = isSystemInfo
            )).takeLast(300)
            state.copy(terminalEntries = updated)
        }
    }
}
