package de.henni9000.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import de.henni9000.editor.PythonDiagnosticsEngine
import de.henni9000.git.GitRepositoryManager
import de.henni9000.model.EditorTab
import de.henni9000.model.SettingsDataStore
import de.henni9000.model.WorkspaceFileNode
import de.henni9000.workspace.DeviceFileKind
import de.henni9000.workspace.DeviceFileRepository
import de.henni9000.workspace.ImportResult
import de.henni9000.workspace.WorkspaceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

internal class WorkspaceImportCoordinator(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<IdeUiState>,
    private val settingsStore: SettingsDataStore,
    private val workspaceRepo: WorkspaceRepository,
    private val deviceFileRepo: DeviceFileRepository,
    private val gitManager: GitRepositoryManager,
    private val isExtensionEnabled: (String) -> Boolean,
    private val onSelectTab: (Int) -> Unit,
    private val onScheduleTabAnalysis: (EditorTab, Boolean) -> Unit,
    private val onRefreshGit: () -> Unit,
    private val onResetRepl: (File?, Set<String>) -> Unit,
    private val onCancelAutoSave: () -> Unit = {}
) {
    fun createShareActiveFileIntent(): Intent? {
        val tab = uiState.value.activeTab ?: return null
        val file = File(tab.absolutePath)
        if (!file.exists()) return null
        return runCatching { deviceFileRepo.createExternalOpenIntent(file) }.getOrNull()
    }

    fun openDeviceFile(file: File, forceText: Boolean = false) {
        if (!file.exists()) {
            uiState.update { it.copy(snackbarMessage = "File not found: ${file.name}") }
            return
        }
        if (file.isDirectory) return
        if (!forceText) {
            val kind = deviceFileRepo.classifyFile(file)
            if (kind == DeviceFileKind.IMAGE) {
                uiState.update { it.copy(previewImageFile = file, showDeviceExplorer = false) }
                return
            }
            if (kind == DeviceFileKind.BINARY) {
                uiState.update { it.copy(binaryInspectFile = file) }
                return
            }
        }
        val existingIdx = uiState.value.openTabs.indexOfFirst { it.absolutePath == file.absolutePath }
        if (existingIdx != -1) {
            onSelectTab(existingIdx)
            uiState.update { it.copy(showDeviceExplorer = false, binaryInspectFile = null) }
            return
        }
        scope.launch {
            val result = deviceFileRepo.readTextPreview(file)
            result.onSuccess { (text, truncated) ->
                val canWrite = file.canWrite() && !truncated && !forceText
                val tab = EditorTab(
                    id = "device:${file.absolutePath}",
                    name = file.name,
                    relativePath = file.absolutePath,
                    absolutePath = file.absolutePath,
                    content = text,
                    savedContent = text,
                    isReadOnly = !canWrite,
                    isExternalDeviceFile = true
                )
                uiState.update { state ->
                    val updated = state.openTabs + tab
                    val diags = if (state.settings.realTimeLinting) {
                        PythonDiagnosticsEngine.lintPython(tab.name, tab.content, isExtensionEnabled("ruff-lint"))
                    } else emptyList()
                    val autoImps = if (tab.name.endsWith(".py", true)) {
                        PythonDiagnosticsEngine.detectMissingAutoImports(tab.content)
                    } else emptyList()
                    state.copy(
                        openTabs = updated,
                        activeTabIndex = updated.lastIndex,
                        diagnostics = diags,
                        missingAutoImports = autoImps,
                        showDeviceExplorer = false,
                        binaryInspectFile = null,
                        snackbarMessage = when {
                            truncated -> "Opened ${file.name} (read-only preview: >512 KB)"
                            forceText -> "Opened ${file.name} (text preview)"
                            !file.canWrite() -> "Opened ${file.name} (read-only)"
                            else -> "Opened ${file.absolutePath}"
                        }
                    )
                }
            }.onFailure { e ->
                uiState.update { it.copy(snackbarMessage = "Cannot open ${file.name}: ${e.message ?: "permission denied"}") }
            }
        }
    }

    fun openExternalUri(uri: Uri, displayNameHint: String? = null) {
        scope.launch {
            runCatching {
                val scheme = uri.scheme?.lowercase()
                if (scheme == "file") {
                    val path = uri.path ?: throw IllegalArgumentException("Missing file path")
                    val f = File(path)
                    if (isPrivateAppPath(appContext, f)) {
                        uiState.update { it.copy(snackbarMessage = "Blocked access to private app data") }
                        return@launch
                    }
                    if (f.exists()) {
                        openDeviceFile(f)
                        return@launch
                    }
                }
                val resolvedName = displayNameHint
                    ?: queryUriDisplayName(uri)
                    ?: uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null }
                    ?: "external_script.py"
                val safeName = resolvedName
                    .substringAfterLast('/')
                    .substringAfterLast('\\')
                    .replace(Regex("""[\u0000-\u001F<>:"|?*]"""), "_")
                    .replace(Regex("""\.{2,}"""), "_")
                    .trim('.', ' ')
                    .ifBlank { "external_script.py" }
                val maxBytes = 2 * 1024 * 1024
                val readResult = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        val baos = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        var truncated = false
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            val toWrite = r.coerceAtMost(maxBytes - total)
                            if (toWrite > 0) {
                                baos.write(buf, 0, toWrite)
                                total += toWrite
                            }
                            if (total >= maxBytes) {
                                truncated = true
                                break
                            }
                        }
                        baos.toByteArray() to truncated
                    } ?: throw IllegalStateException("Unable to read URI")
                }

                val (bytes, truncated) = readResult
                if (bytes.take(4096).any { it == 0.toByte() }) {
                    uiState.update { it.copy(snackbarMessage = "$safeName appears to be a binary file") }
                    return@launch
                }

                val textContent = bytes.toString(Charsets.UTF_8)
                val tabId = "uri:$uri"
                val existingIdx = uiState.value.openTabs.indexOfFirst { it.id == tabId }
                if (existingIdx != -1) {
                    onSelectTab(existingIdx)
                    return@launch
                }
                val importsDir = File(workspaceRepo.workspacesRoot, "imported_files").apply { mkdirs() }
                val localCopy = File(importsDir, safeName).canonicalFile
                val importsCanon = importsDir.canonicalFile
                require(localCopy.parentFile == importsCanon) { "Unsafe imported file name" }
                withContext(Dispatchers.IO) {
                    localCopy.writeText(textContent)
                }

                val tab = EditorTab(
                    id = tabId,
                    name = safeName,
                    relativePath = safeName,
                    absolutePath = localCopy.absolutePath,
                    safUriString = if (scheme == "content" && !truncated) uri.toString() else null,
                    content = textContent,
                    savedContent = textContent,
                    isReadOnly = truncated,
                    isExternalDeviceFile = true
                )
                uiState.update { state ->
                    val updated = state.openTabs + tab
                    state.copy(
                        openTabs = updated,
                        activeTabIndex = updated.lastIndex,
                        snackbarMessage = if (truncated) "Opened $safeName (2 MB read-only preview)" else "Opened $safeName in PySlate"
                    )
                }
                onScheduleTabAnalysis(tab, true)
            }.onFailure { e ->
                uiState.update { it.copy(snackbarMessage = "Failed to open external file: ${e.message ?: "unsupported URI"}") }
            }
        }
    }

    fun openSharedCodeText(sharedText: String, subject: String? = null) {
        if (sharedText.isBlank()) return
        val baseName = (subject ?: "shared_snippet")
            .trim()
            .replace(Regex("""[^a-zA-Z0-9_\-.]"""), "_")
            .replace(Regex("""\.{2,}"""), "_")
            .trim('_', '.')
            .ifBlank { "shared_snippet" }
            .let { if (it.endsWith(".py", ignoreCase = true)) it else "$it.py" }
        val id = "shared:${System.currentTimeMillis()}"
        scope.launch {
            val localFile = withContext(Dispatchers.IO) {
                val importsDir = File(workspaceRepo.workspacesRoot, "imported_files").apply { mkdirs() }
                val importsCanon = importsDir.canonicalFile
                val target = File(importsDir, baseName).canonicalFile
                require(target.parentFile == importsCanon) { "Unsafe shared file name" }
                target.apply { writeText(sharedText) }
            }
            val tab = EditorTab(
                id = id,
                name = baseName,
                relativePath = baseName,
                absolutePath = localFile.absolutePath,
                content = sharedText,
                savedContent = sharedText,
                isExternalDeviceFile = true
            )
            uiState.update { state ->
                val updated = state.openTabs + tab
                state.copy(
                    openTabs = updated,
                    activeTabIndex = updated.lastIndex,
                    snackbarMessage = "Opened shared snippet as $baseName"
                )
            }
        }
    }

    private fun queryUriDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    fun openFileNode(node: WorkspaceFileNode, targetLine: Int? = null) {
        if (node.isDirectory) return
        val ext = node.name.substringAfterLast('.', "").lowercase()
        if (!node.isSafUri && ext in setOf("png", "jpg", "jpeg", "webp", "bmp")) {
            uiState.update { it.copy(previewImageFile = File(node.absolutePath)) }
            return
        }
        val existingIdx = uiState.value.openTabs.indexOfFirst { it.relativePath == node.relativePath }
        if (existingIdx != -1) {
            uiState.update { state ->
                val tabs = state.openTabs.toMutableList()
                if (targetLine != null) {
                    tabs[existingIdx] = tabs[existingIdx].copy(cursorLine = targetLine, cursorColumn = 1)
                }
                state.copy(openTabs = tabs, activeTabIndex = existingIdx)
            }
            uiState.value.activeTab?.let { onScheduleTabAnalysis(it, true) }
            return
        }

        scope.launch {
            val contentRes = runCatching { workspaceRepo.readFile(node) }
            if (contentRes.isFailure) {
                uiState.update {
                    it.copy(snackbarMessage = "Cannot open ${node.name}: ${contentRes.exceptionOrNull()?.message ?: "read error"}")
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
                savedContent = content,
                cursorLine = targetLine ?: 1
            )
            uiState.update { state ->
                val updated = state.openTabs + tab
                state.copy(
                    openTabs = updated,
                    activeTabIndex = updated.lastIndex
                )
            }
            onScheduleTabAnalysis(tab, true)
        }
    }

    fun openFileByPath(relativePath: String, targetLine: Int? = null, safUriString: String? = null) {
        val node = findFileNodeByPath(uiState.value.fileTree, relativePath)
        if (node != null) {
            openFileNode(node, targetLine)
        } else {
            val projectDir = uiState.value.activeProjectDir
            val file = projectDir?.let { WorkspaceRepository.resolveWithin(it, relativePath) }
            if (file != null && file.exists()) {
                val safeRel = file.relativeTo(projectDir).path.replace('\\', '/')
                val tempNode = WorkspaceFileNode(
                    name = file.name,
                    relativePath = safeRel,
                    absolutePath = file.absolutePath,
                    isDirectory = file.isDirectory,
                    sizeBytes = file.length(),
                    safUriString = safUriString
                )
                openFileNode(tempNode, targetLine)
            }
        }
    }

    private fun findFileNodeByPath(nodes: List<WorkspaceFileNode>, relPath: String): WorkspaceFileNode? {
        for (node in nodes) {
            if (node.relativePath == relPath) return node
            if (node.isDirectory) {
                val found = findFileNodeByPath(node.children, relPath)
                if (found != null) return found
            }
        }
        return null
    }

    fun createFileFromTemplate(templateId: String) {
        val state = uiState.value
        if (state.isSafWorkspace) {
            uiState.update { it.copy(snackbarMessage = "Templates are supported in local workspaces") }
            return
        }
        val dir = state.activeProjectDir ?: return
        if (templateId == "pygame_boids") {
            scope.launch {
                val (node, _) = workspaceRepo.createPygameBoidsStarter(dir)
                val tree = workspaceRepo.buildLocalTree(dir)
                val summaries = workspaceRepo.listProjectSummaries()
                uiState.update {
                    it.copy(
                        fileTree = tree,
                        projectSummaries = summaries,
                        localProjects = summaries.map { s -> s.name },
                        snackbarMessage = "Created Pygame Boids demo + textures/ assets"
                    )
                }
                openFileNode(node)
                onRefreshGit()
            }
            return
        }
        val (baseName, code) = templateContentFor(templateId)

        scope.launch {
            var candidate = baseName
            var idx = 1
            while (File(dir, candidate).exists()) {
                val stem = baseName.substringBeforeLast('.')
                val ext = baseName.substringAfterLast('.')
                candidate = "${stem}_${idx++}.$ext"
            }
            val node = workspaceRepo.createLocalFile(dir, candidate, code)
            val tree = workspaceRepo.buildLocalTree(dir)
            uiState.update { it.copy(fileTree = tree, snackbarMessage = "Created template $candidate") }
            openFileNode(node)
            onRefreshGit()
        }
    }

    fun createNewFile(relativePath: String) {
        val clean = relativePath.trim().trimStart('/')
        if (clean.isBlank()) {
            uiState.update { it.copy(snackbarMessage = "Enter a valid file name") }
            return
        }
        val state = uiState.value
        if (state.isSafWorkspace) {
            uiState.update { it.copy(snackbarMessage = "Create files inside local workspaces or pick a subfolder") }
            return
        }
        val dir = state.activeProjectDir ?: return
        scope.launch {
            runCatching {
                val initial = if (clean.endsWith(".py", ignoreCase = true)) "\"\"\"${clean.substringAfterLast('/')}\"\"\"\n\n" else ""
                val node = workspaceRepo.createLocalFile(dir, clean, initial)
                val tree = workspaceRepo.buildLocalTree(dir)
                node to tree
            }.onSuccess { (node, tree) ->
                uiState.update { it.copy(fileTree = tree, snackbarMessage = "Created ${node.name}") }
                openFileNode(node)
                onRefreshGit()
            }.onFailure { e ->
                uiState.update { it.copy(snackbarMessage = "Could not create file: ${e.message ?: "error"}") }
            }
        }
    }

    fun createNewFolder(relativePath: String) {
        val clean = relativePath.trim().trimStart('/')
        if (clean.isBlank()) {
            uiState.update { it.copy(snackbarMessage = "Enter a valid folder name") }
            return
        }
        val dir = uiState.value.activeProjectDir ?: return
        scope.launch {
            runCatching {
                workspaceRepo.createLocalFolder(dir, clean)
                workspaceRepo.buildLocalTree(dir)
            }.onSuccess { tree ->
                uiState.update { it.copy(fileTree = tree) }
            }.onFailure { e ->
                uiState.update { it.copy(snackbarMessage = "Could not create folder: ${e.message ?: "error"}") }
            }
        }
    }

    fun renameFile(node: WorkspaceFileNode, newName: String) {
        val dir = uiState.value.activeProjectDir ?: return
        if (node.isSafUri) return
        scope.launch {
            runCatching {
                workspaceRepo.renameLocalFile(dir, node.absolutePath, newName)
            }.onSuccess { renamed ->
                if (renamed != null) {
                    val tree = workspaceRepo.buildLocalTree(dir)
                    val oldAbsPrefix = node.absolutePath.trimEnd(File.separatorChar) + File.separatorChar
                    val newAbsBase = renamed.absolutePath.trimEnd(File.separatorChar)
                    val oldRelPrefix = node.relativePath.trimEnd('/') + "/"
                    val newRelBase = renamed.relativePath.trimEnd('/')
                    uiState.update { cur ->
                        val tabs = cur.openTabs.map { tab ->
                            when {
                                tab.absolutePath == node.absolutePath -> tab.copy(
                                    id = renamed.relativePath,
                                    name = renamed.name,
                                    relativePath = renamed.relativePath,
                                    absolutePath = renamed.absolutePath
                                )
                                tab.absolutePath.startsWith(oldAbsPrefix) -> {
                                    val subAbs = tab.absolutePath.removePrefix(oldAbsPrefix)
                                    val nextAbs = "$newAbsBase${File.separator}$subAbs"
                                    val nextRel = if (tab.relativePath.startsWith(oldRelPrefix)) {
                                        "$newRelBase/${tab.relativePath.removePrefix(oldRelPrefix)}"
                                    } else {
                                        runCatching { File(nextAbs).relativeTo(dir).path.replace('\\', '/') }
                                            .getOrDefault(tab.relativePath)
                                    }
                                    tab.copy(
                                        id = nextRel,
                                        relativePath = nextRel,
                                        absolutePath = nextAbs
                                    )
                                }
                                else -> tab
                            }
                        }
                        cur.copy(fileTree = tree, openTabs = tabs, snackbarMessage = "Renamed to ${renamed.name}")
                    }
                    onRefreshGit()
                } else {
                    uiState.update { it.copy(snackbarMessage = "Rename failed: invalid or existing name") }
                }
            }.onFailure { e ->
                uiState.update { it.copy(snackbarMessage = "Rename failed: ${e.message ?: "error"}") }
            }
        }
    }

    fun deleteFile(node: WorkspaceFileNode) {
        val dir = uiState.value.activeProjectDir ?: return
        if (node.isSafUri) return
        onCancelAutoSave()
        scope.launch {
            runCatching {
                workspaceRepo.deleteLocalFile(node.absolutePath)
            }.onSuccess { deleted ->
                if (deleted) {
                    val tree = workspaceRepo.buildLocalTree(dir)
                    val deletedPrefix = node.absolutePath.trimEnd(File.separatorChar) + File.separatorChar
                    var nextActiveTab: EditorTab? = null
                    var activeChanged = false
                    uiState.update { cur ->
                        val prevActiveId = cur.activeTab?.id
                        val tabs = cur.openTabs.filterNot {
                            it.absolutePath == node.absolutePath || it.absolutePath.startsWith(deletedPrefix)
                        }
                        val nextActiveIdx = prevActiveId?.let { id -> tabs.indexOfFirst { it.id == id } }
                            ?.takeIf { it >= 0 }
                            ?: cur.activeTabIndex.coerceAtMost((tabs.lastIndex).coerceAtLeast(0))
                        val newActive = tabs.getOrNull(nextActiveIdx)
                        activeChanged = newActive?.id != prevActiveId
                        nextActiveTab = newActive
                        cur.copy(
                            fileTree = tree,
                            openTabs = tabs,
                            activeTabIndex = nextActiveIdx,
                            snackbarMessage = "Deleted ${node.name}"
                        )
                    }
                    if (activeChanged) {
                        nextActiveTab?.let { onScheduleTabAnalysis(it, true) }
                    }
                    onRefreshGit()
                }
            }.onFailure { e ->
                uiState.update { it.copy(snackbarMessage = "Delete failed: ${e.message ?: "error"}") }
            }
        }
    }

    fun switchOrCreateProject(name: String) {
        scope.launch {
            runCatching {
                val dir = workspaceRepo.createLocalProject(name)
                switchToProjectDir(dir, "Switched to ${dir.name}")
            }.onFailure { e ->
                uiState.update { it.copy(snackbarMessage = "Could not switch project: ${e.message ?: "error"}") }
            }
        }
    }

    private suspend fun switchToProjectDir(
        dir: File,
        bannerMessage: String,
        preferredEntry: WorkspaceFileNode? = null
    ) {
        onCancelAutoSave()
        val summaries = workspaceRepo.listProjectSummaries()
        val projects = summaries.map { it.name }
        val tree = workspaceRepo.buildLocalTree(dir)
        val git = gitManager.loadState(dir)
        uiState.update {
            it.copy(
                localProjects = projects,
                projectSummaries = summaries,
                activeProjectName = dir.name,
                activeProjectDir = dir,
                isSafWorkspace = false,
                safTreeUriString = null,
                fileTree = tree,
                openTabs = emptyList(),
                activeTabIndex = 0,
                gitState = git,
                snackbarMessage = bannerMessage
            )
        }
        val entry = preferredEntry ?: pickTreeEntryNode(tree)
        entry?.let { openFileNode(it) }
        onResetRepl(dir, uiState.value.activeEnv?.packages?.map { it.name }?.toSet() ?: emptySet())
    }

    private fun pickTreeEntryNode(nodes: List<WorkspaceFileNode>): WorkspaceFileNode? {
        val allFiles = mutableListOf<WorkspaceFileNode>()
        fun collect(list: List<WorkspaceFileNode>) {
            for (n in list) {
                if (n.isDirectory) collect(n.children) else allFiles.add(n)
            }
        }
        collect(nodes)
        return allFiles.firstOrNull { it.relativePath == "main.py" }
            ?: allFiles.firstOrNull { it.relativePath == "app.py" }
            ?: allFiles.firstOrNull { it.name.endsWith(".py", ignoreCase = true) }
            ?: allFiles.firstOrNull()
    }

    fun renameProject(oldName: String, newName: String) {
        if (uiState.value.activeProjectName == oldName) onCancelAutoSave()
        scope.launch {
            val renamedDir = workspaceRepo.renameLocalProject(oldName, newName)
            if (renamedDir == null) {
                uiState.update { it.copy(snackbarMessage = "Could not rename project (name empty or already exists)") }
                return@launch
            }
            val summaries = workspaceRepo.listProjectSummaries()
            val wasActive = uiState.value.activeProjectName == oldName && !uiState.value.isSafWorkspace
            if (wasActive) {
                switchToProjectDir(renamedDir, "Renamed project to ${renamedDir.name}")
            } else {
                uiState.update {
                    it.copy(
                        localProjects = summaries.map { s -> s.name },
                        projectSummaries = summaries,
                        snackbarMessage = "Renamed $oldName to ${renamedDir.name}"
                    )
                }
            }
        }
    }

    fun deleteProject(name: String) {
        if (uiState.value.activeProjectName == name) onCancelAutoSave()
        scope.launch {
            val deleted = workspaceRepo.deleteLocalProject(name)
            if (!deleted) {
                uiState.update { it.copy(snackbarMessage = "Cannot delete the only remaining workspace") }
                return@launch
            }
            val summaries = workspaceRepo.listProjectSummaries()
            val wasActive = uiState.value.activeProjectName == name && !uiState.value.isSafWorkspace
            if (wasActive) {
                val nextDir = summaries.firstOrNull()?.let { File(it.path) } ?: workspaceRepo.ensureStarterProject()
                switchToProjectDir(nextDir, "Deleted $name · switched to ${nextDir.name}")
            } else {
                uiState.update {
                    it.copy(
                        localProjects = summaries.map { s -> s.name },
                        projectSummaries = summaries,
                        snackbarMessage = "Deleted workspace $name"
                    )
                }
            }
        }
    }

    fun importSafFiles(uris: List<Uri>, targetRelativeDir: String = "") {
        if (uris.isEmpty()) return
        val state = uiState.value
        val dir = state.activeProjectDir ?: return
        if (state.isSafWorkspace) {
            uiState.update { it.copy(snackbarMessage = "Switch to a local workspace to import files into it") }
            return
        }
        scope.launch {
            runCatching {
                workspaceRepo.importSafDocuments(dir, uris, targetRelativeDir)
            }.onSuccess { result ->
                refreshAfterImport(dir, result, "files")
            }.onFailure { e ->
                uiState.update { it.copy(snackbarMessage = "Import failed: ${e.message ?: "unreadable files"}") }
            }
        }
    }

    fun importSafFolder(treeUri: Uri, targetRelativeDir: String = "") {
        val state = uiState.value
        val dir = state.activeProjectDir ?: return
        if (state.isSafWorkspace) {
            uiState.update { it.copy(snackbarMessage = "Switch to a local workspace to import folders into it") }
            return
        }
        scope.launch {
            runCatching {
                workspaceRepo.importSafFolder(dir, treeUri, targetRelativeDir, preserveRootFolderName = true)
            }.onSuccess { result ->
                refreshAfterImport(dir, result, "folder")
            }.onFailure { e ->
                uiState.update { it.copy(snackbarMessage = "Folder import failed: ${e.message ?: "permission error"}") }
            }
        }
    }

    fun importSafFolderAsProject(treeUri: Uri) {
        scope.launch {
            runCatching {
                workspaceRepo.importSafFolderAsNewProject(treeUri)
            }.onSuccess { (projectDir, result) ->
                val warnNote = if (result.warnings.isNotEmpty()) " (${result.warnings.size} skipped)" else ""
                switchToProjectDir(
                    dir = projectDir,
                    bannerMessage = "Imported project '${projectDir.name}' (${result.importedFiles} files)$warnNote",
                    preferredEntry = result.firstEntryFile
                )
            }.onFailure { e ->
                uiState.update { it.copy(snackbarMessage = "Project import failed: ${e.message ?: "error"}") }
            }
        }
    }

    fun importSafZip(zipUri: Uri, asNewProject: Boolean, targetRelativeDir: String = "") {
        val state = uiState.value
        if (!asNewProject && state.isSafWorkspace) {
            uiState.update { it.copy(snackbarMessage = "Switch to a local workspace or import ZIP as a new project") }
            return
        }
        scope.launch {
            runCatching {
                workspaceRepo.importZipUri(
                    targetDir = if (asNewProject) null else state.activeProjectDir,
                    zipUri = zipUri,
                    asNewProject = asNewProject,
                    targetSubdir = targetRelativeDir
                )
            }.onSuccess { (projectDir, result) ->
                if (asNewProject) {
                    switchToProjectDir(
                        dir = projectDir,
                        bannerMessage = "Imported ZIP '${projectDir.name}' (${result.importedFiles} files)",
                        preferredEntry = result.firstEntryFile
                    )
                } else {
                    refreshAfterImport(projectDir, result, "ZIP")
                }
            }.onFailure { e ->
                uiState.update { it.copy(snackbarMessage = "ZIP import failed: ${e.message ?: "invalid archive"}") }
            }
        }
    }

    fun importDeviceFileOrFolder(source: File, asNewProject: Boolean = false, targetRelativeDir: String = "") {
        val state = uiState.value
        if (!asNewProject && state.isSafWorkspace) {
            uiState.update { it.copy(snackbarMessage = "Switch to a local workspace or import as a new project") }
            return
        }
        scope.launch {
            if (asNewProject && source.isDirectory) {
                runCatching {
                    workspaceRepo.importDeviceDirectoryAsNewProject(source)
                }.onSuccess { (projectDir, result) ->
                    uiState.update { it.copy(showDeviceExplorer = false) }
                    switchToProjectDir(
                        dir = projectDir,
                        bannerMessage = "Imported '${projectDir.name}' (${result.importedFiles} files)",
                        preferredEntry = result.firstEntryFile
                    )
                }.onFailure { e ->
                    uiState.update { it.copy(snackbarMessage = "Import failed: ${e.message ?: "error"}") }
                }
            } else {
                val dir = state.activeProjectDir ?: return@launch
                runCatching {
                    workspaceRepo.importDeviceEntry(dir, source, targetRelativeDir, preserveFolderName = true)
                }.onSuccess { result ->
                    refreshAfterImport(dir, result, if (source.isDirectory) "folder" else source.name)
                }.onFailure { e ->
                    uiState.update { it.copy(snackbarMessage = "Import failed: ${e.message ?: "permission denied"}") }
                }
            }
        }
    }

    private suspend fun refreshAfterImport(dir: File, result: ImportResult, label: String) {
        val tree = workspaceRepo.buildLocalTree(dir)
        val summaries = workspaceRepo.listProjectSummaries()
        val msg = buildString {
            append("Imported ${result.importedFiles} file(s)")
            if (result.createdFolders > 0) append(" & ${result.createdFolders} folder(s)")
            append(" ($label)")
            if (result.warnings.isNotEmpty()) append(" · ${result.warnings.size} warning(s)")
        }
        uiState.update {
            it.copy(
                fileTree = tree,
                projectSummaries = summaries,
                localProjects = summaries.map { s -> s.name },
                snackbarMessage = msg
            )
        }
        result.firstEntryFile?.let { entry ->
            val ext = entry.name.substringAfterLast('.', "").lowercase()
            if (ext !in setOf("png", "jpg", "jpeg", "webp", "bmp", "gif")) {
                openFileNode(entry)
            }
        }
        onRefreshGit()
    }

    fun openSafFolder(uri: Uri) {
        scope.launch {
            runCatching {
                val nodes = workspaceRepo.listSafTree(uri)
                settingsStore.saveSafTreeUri(uri.toString())
                nodes
            }.onSuccess { nodes ->
                uiState.update {
                    it.copy(
                        isSafWorkspace = true,
                        safTreeUriString = uri.toString(),
                        activeProjectName = uri.lastPathSegment?.substringAfterLast(':') ?: "External SAF",
                        fileTree = nodes,
                        openTabs = emptyList(),
                        activeTabIndex = 0,
                        snackbarMessage = "Opened external SAF workspace"
                    )
                }
                nodes.firstOrNull { !it.isDirectory }?.let { openFileNode(it) }
            }.onFailure { e ->
                uiState.update {
                    it.copy(snackbarMessage = "Unable to open external folder: ${e.message ?: "permission denied"}")
                }
            }
        }
    }

    private fun templateContentFor(templateId: String): Pair<String, String> = when (templateId) {
        "pygame_demo" -> "pygame_bounce.py" to """
            |import pygame
            |import random
            |
            |pygame.init()
            |WIDTH, HEIGHT = 480, 640
            |screen = pygame.display.set_mode((WIDTH, HEIGHT))
            |pygame.display.set_caption("PySlate Pygame Bounce")
            |clock = pygame.time.Clock()
            |font = pygame.font.SysFont("sans", 24, bold=True)
            |
            |ball = pygame.Rect(215, 180, 36, 36)
            |vx, vy = 5, 6
            |paddle = pygame.Rect(170, 560, 140, 18)
            |score = 0
            |running = True
            |
            |while running:
            |    for event in pygame.event.get():
            |        if event.type == pygame.QUIT:
            |            running = False
            |        elif event.type == pygame.MOUSEMOTION or event.type == pygame.MOUSEBUTTONDOWN:
            |            mx, my = event.pos
            |            paddle.centerx = mx
            |            paddle.clamp_ip(pygame.Rect(0, 0, WIDTH, HEIGHT))
            |
            |    keys = pygame.key.get_pressed()
            |    if keys[pygame.K_LEFT]:
            |        paddle.x -= 8
            |    if keys[pygame.K_RIGHT]:
            |        paddle.x += 8
            |    paddle.clamp_ip(pygame.Rect(0, 0, WIDTH, HEIGHT))
            |
            |    ball.x += vx
            |    ball.y += vy
            |    if ball.left <= 0 or ball.right >= WIDTH:
            |        vx = -vx
            |    if ball.top <= 0:
            |        vy = -vy
            |    if ball.colliderect(paddle) and vy > 0:
            |        vy = -vy
            |        score += 1
            |    if ball.bottom >= HEIGHT:
            |        ball.x, ball.y = random.randint(60, 400), 120
            |        score = 0
            |
            |    screen.fill((14, 16, 22))
            |    pygame.draw.circle(screen, (96, 165, 250), (ball.centerx, ball.centery), 18)
            |    pygame.draw.rect(screen, (52, 211, 153), paddle, border_radius=8)
            |    label = font.render(f"Score: {score}", True, (240, 244, 248))
            |    screen.blit(label, (16, 16))
            |    pygame.display.flip()
            |    clock.tick(60)
            |
            |pygame.quit()
            |
        """.trimMargin()
        "pillow_art" -> "generate_poster.py" to """
            |from PIL import Image, ImageDraw
            |
            |img = Image.new("RGB", (600, 400), (18, 22, 30))
            |draw = ImageDraw.Draw(img)
            |draw.rectangle([28, 28, 572, 372], outline=(96, 165, 250), width=4)
            |draw.ellipse([180, 90, 420, 310], fill=(37, 99, 235), outline=(147, 197, 253), width=3)
            |draw.text((210, 185), "PySlate Art", fill=(255, 255, 255))
            |img.save("generated_poster.png")
            |print("Saved generated_poster.png — open it in Files!")
            |
        """.trimMargin()
        else -> "csv_export.py" to """
            |import csv
            |from pathlib import Path
            |
            |out = Path("output/report.csv")
            |out.parent.mkdir(parents=True)
            |with open(str(out), "w") as f:
            |    w = csv.writer(f)
            |    w.writerow(["module", "status", "score"])
            |    w.writerow(["core", "ok", 98])
            |    w.writerow(["runtime", "ok", 100])
            |
            |print("Generated:", out)
            |print(out.read_text())
            |
        """.trimMargin()
    }

    companion object {
        private val PRIVATE_APP_SUBDIRS = listOf(
            "datastore",
            "shared_prefs",
            "databases",
            "no_backup",
            "code_cache",
            "files/extensions",
            "files/checkpoints",
            "files/python_runtime",
            "cache/temp_ext_"
        )

        fun isPrivateAppPath(context: Context, candidate: File): Boolean {
            val targetCanon = runCatching { candidate.canonicalPath }.getOrNull() ?: return true
            val dataDirCanon = runCatching { File(context.applicationInfo.dataDir).canonicalPath }.getOrNull()
                ?: return false
            val dataPrefix = dataDirCanon.trimEnd(File.separatorChar) + File.separatorChar
            if (!targetCanon.startsWith(dataPrefix)) return false
            val relative = targetCanon.removePrefix(dataPrefix).replace('\\', '/')
            return PRIVATE_APP_SUBDIRS.any { blocked ->
                if (blocked.endsWith("_")) relative.startsWith(blocked)
                else relative == blocked || relative.startsWith("$blocked/")
            }
        }
    }
}
