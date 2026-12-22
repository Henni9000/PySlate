package de.henni9000.workspace

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.net.toUri
import de.henni9000.model.SearchMatch
import de.henni9000.model.SearchScope
import de.henni9000.model.WorkspaceFileNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

data class ProjectSummary(
    val name: String,
    val path: String,
    val fileCount: Int,
    val folderCount: Int,
    val entryScript: String?,
    val lastModified: Long
)

data class ImportResult(
    val importedFiles: Int,
    val createdFolders: Int,
    val firstEntryFile: WorkspaceFileNode? = null,
    val warnings: List<String> = emptyList()
)

data class ReplaceResult(
    val filesChanged: Int,
    val matchesReplaced: Int,
    val updatedOpenTabContents: Map<String, String> = emptyMap()
)

class WorkspaceRepository(private val context: Context) {

    val workspacesRoot: File = File(context.filesDir, "workspaces").apply { mkdirs() }

    fun getDefaultProjectDir(): File = File(workspacesRoot, "pyslate_starter")

    suspend fun ensureStarterProject(): File = withContext(Dispatchers.IO) {
        val projectDir = getDefaultProjectDir()
        val mainFile = File(projectDir, "main.py")
        val utilsFile = File(projectDir, "utils.py")

        if (!projectDir.exists() || (projectDir.listFiles()?.isEmpty() != false)) {
            projectDir.mkdirs()
            mainFile.writeText(starterMainPy())
            utilsFile.writeText(starterUtilsPy())
            File(projectDir, "requirements.txt").writeText(
                """
                |# Pure Python & ARM64 compatible dependencies
                |# Add packages here or install from Envs & Pip sidebar
                |requests>=2.32.0
                |
                """.trimMargin()
            )
            File(projectDir, "pyproject.toml").writeText(
                """
                |[project]
                |name = "pyslate-starter"
                |version = "0.1.0"
                |requires-python = ">=3.10"
                |dependencies = ["requests>=2.32.0"]
                |
                |[tool.ruff]
                |line-length = 100
                |
                """.trimMargin()
            )
            File(projectDir, "README.md").writeText(
                """
                |# PySlate Starter Project
                |
                |Tap **Run** to execute `main.py`, tap line numbers to set breakpoints for **Debug**,
                |or import files, folders (`textures/`), and ZIP projects from the **Files** sidebar.
                |
                """.trimMargin()
            )
        } else {
            // Self-heal starter files if an earlier build wrote literal \"\"\" quotes to disk
            healEscapedTripleQuotes(mainFile)
            healEscapedTripleQuotes(utilsFile)
        }
        projectDir
    }

    private fun healEscapedTripleQuotes(file: File) {
        if (!file.exists() || !file.isFile) return
        val content = runCatching { file.readText() }.getOrNull() ?: return
        val brokenQuote = "\\\"\\\"\\\""
        if (content.contains(brokenQuote)) {
            file.writeText(content.replace(brokenQuote, "\"\"\""))
        }
    }

    companion object {
        const val MAX_SEARCHABLE_FILE_BYTES = 5L * 1024L * 1024L

        fun starterMainPy(): String {
            val q = "\"\"\""
            return """
                |${q}PySlate Starter Workspace${q}
                |import math
                |from utils import format_report, fibonacci
                |
                |
                |def analyze_series(count: int) -> dict:
                |    ${q}Compute Fibonacci metrics and return a summary dict.${q}
                |    seq = fibonacci(count)
                |    total = sum(seq)
                |    mean = total / len(seq) if seq else 0.0
                |    return {
                |        "count": len(seq),
                |        "values": seq,
                |        "total": total,
                |        "sqrt_total": round(math.sqrt(total), 4),
                |        "mean": round(mean, 2),
                |    }
                |
                |
                |if __name__ == "__main__":
                |    summary = analyze_series(8)
                |    print(format_report("Fibonacci Summary", summary))
                |
            """.trimMargin()
        }

        fun starterUtilsPy(): String {
            val q = "\"\"\""
            return """
                |${q}Helper utilities for PySlate starter project.${q}
                |
                |
                |def fibonacci(n: int) -> list:
                |    ${q}Generate the first n Fibonacci numbers.${q}
                |    if n <= 0:
                |        return []
                |    seq = [0, 1]
                |    while len(seq) < n:
                |        seq.append(seq[-1] + seq[-2])
                |    return seq[:n]
                |
                |
                |def format_report(title: str, data: dict) -> str:
                |    ${q}Format dictionary metrics as a clean report.${q}
                |    lines = [f"=== {title} ==="]
                |    for key, value in data.items():
                |        lines.append(f"  {key}: {value}")
                |    return "\n".join(lines)
                |
            """.trimMargin()
        }

        fun sanitizeProjectName(raw: String, fallback: String = "project"): String {
            val cleaned = raw.trim()
                .replace(Regex("""[^a-zA-Z0-9_\-.]"""), "_")
                .replace(Regex("""\.{2,}"""), "_")
                .trim('_', '.')
            return if (cleaned.isBlank() || cleaned == "." || cleaned == "..") fallback else cleaned
        }

        internal fun resolveWithin(baseDir: File, relativePath: String): File? {
            val cleanRel = relativePath.trim().trimStart('/', '\\')
            if (cleanRel.isBlank()) return null
            val baseCanon = runCatching { baseDir.canonicalPath }.getOrNull() ?: return null
            val target = File(baseDir, cleanRel)
            val targetCanon = runCatching { target.canonicalPath }.getOrNull() ?: return null
            return if (targetCanon.startsWith(baseCanon + File.separator)) target else null
        }
    }

    suspend fun listLocalProjects(): List<File> = withContext(Dispatchers.IO) {
        workspacesRoot.listFiles()
            ?.filter { it.isDirectory && it.name != "imported_files" }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
    }

    suspend fun listProjectSummaries(): List<ProjectSummary> = withContext(Dispatchers.IO) {
        listLocalProjects().map { dir ->
            var files = 0
            var dirs = 0
            var latestMod = dir.lastModified()
            var hasMain = false
            var hasApp = false
            var firstPy: String? = null

            dir.walkTopDown()
                .onEnter { sub ->
                    sub.name !in setOf("__pycache__", ".git", ".venv", "venv")
                }
                .forEach { entry ->
                    if (entry != dir) {
                        if (entry.lastModified() > latestMod) {
                            latestMod = entry.lastModified()
                        }
                        if (entry.isDirectory) {
                            dirs++
                        } else if (entry.isFile) {
                            files++
                            val rel = entry.relativeTo(dir).path.replace('\\', '/')
                            if (rel == "main.py") hasMain = true
                            else if (rel == "app.py") hasApp = true
                            else if (firstPy == null && rel.endsWith(".py", ignoreCase = true)) {
                                firstPy = rel
                            }
                        }
                    }
                }

            val entry = when {
                hasMain -> "main.py"
                hasApp -> "app.py"
                else -> firstPy
            }
            ProjectSummary(
                name = dir.name,
                path = dir.absolutePath,
                fileCount = files,
                folderCount = dirs,
                entryScript = entry,
                lastModified = latestMod
            )
        }
    }

    suspend fun createLocalProject(name: String, populateStarter: Boolean = true): File = withContext(Dispatchers.IO) {
        val cleanName = sanitizeProjectName(name, "new_project")
        val dir = File(workspacesRoot, cleanName)
        dir.mkdirs()
        if (populateStarter) {
            val main = File(dir, "main.py")
            if (!main.exists()) {
                main.writeText("def main():\n    print(\"Hello from $cleanName\")\n\n\nif __name__ == \"__main__\":\n    main()\n")
            }
            val reqs = File(dir, "requirements.txt")
            if (!reqs.exists()) {
                reqs.writeText("# Add PyPI dependencies here\n")
            }
        }
        dir
    }

    private fun allocateUniqueProjectDir(desiredName: String): File {
        val base = sanitizeProjectName(desiredName, "imported_project")
        var candidate = File(workspacesRoot, base)
        var index = 2
        while (candidate.exists()) {
            candidate = File(workspacesRoot, "${base}_$index")
            index++
        }
        candidate.mkdirs()
        return candidate
    }

    suspend fun renameLocalProject(oldName: String, newName: String): File? = withContext(Dispatchers.IO) {
        if (oldName.isBlank() || oldName == "." || oldName == ".." || oldName.contains('/') || oldName.contains('\\')) {
            return@withContext null
        }
        val cleanNew = sanitizeProjectName(newName, "")
        if (cleanNew.isBlank() || cleanNew == "imported_files") return@withContext null
        val rootCanon = runCatching { workspacesRoot.canonicalFile }.getOrNull() ?: return@withContext null
        val oldDir = File(workspacesRoot, oldName)
        if (runCatching { oldDir.canonicalFile.parentFile }.getOrNull() != rootCanon) return@withContext null
        if (!oldDir.exists() || !oldDir.isDirectory) return@withContext null
        if (oldName == cleanNew) return@withContext oldDir
        val newDir = File(workspacesRoot, cleanNew)
        if (runCatching { newDir.canonicalFile.parentFile }.getOrNull() != rootCanon) return@withContext null
        if (newDir.exists()) return@withContext null
        if (oldDir.renameTo(newDir)) newDir else null
    }

    suspend fun deleteLocalProject(name: String): Boolean = withContext(Dispatchers.IO) {
        if (name.isBlank() || name == "." || name == ".." || name.contains('/') || name.contains('\\')) {
            return@withContext false
        }
        val projects = listLocalProjects()
        if (projects.size <= 1) return@withContext false
        val rootCanon = runCatching { workspacesRoot.canonicalFile }.getOrNull() ?: return@withContext false
        val target = File(workspacesRoot, name)
        if (runCatching { target.canonicalFile.parentFile }.getOrNull() != rootCanon) return@withContext false
        if (!target.exists() || !target.isDirectory) return@withContext false
        target.deleteRecursively()
    }

    suspend fun buildLocalTree(projectDir: File): List<WorkspaceFileNode> = withContext(Dispatchers.IO) {
        if (!projectDir.exists()) return@withContext emptyList()
        buildDirNodes(projectDir, projectDir)
    }

    private fun buildDirNodes(root: File, current: File): List<WorkspaceFileNode> {
        val entries = current.listFiles()
            ?.filter { it.name != "__pycache__" && it.name != ".git" && it.name != ".venv" && it.name != "venv" }
            ?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
            ?: return emptyList()

        return entries.map { file ->
            val rel = file.relativeTo(root).path.replace('\\', '/')
            WorkspaceFileNode(
                name = file.name,
                relativePath = rel,
                absolutePath = file.absolutePath,
                isDirectory = file.isDirectory,
                sizeBytes = if (file.isFile) file.length() else 0L,
                isSafUri = false,
                children = if (file.isDirectory) buildDirNodes(root, file) else emptyList()
            )
        }
    }

    private fun toFileNode(projectDir: File, file: File): WorkspaceFileNode {
        return WorkspaceFileNode(
            name = file.name,
            relativePath = file.relativeTo(projectDir).path.replace('\\', '/'),
            absolutePath = file.absolutePath,
            isDirectory = file.isDirectory,
            sizeBytes = if (file.isFile) file.length() else 0L
        )
    }

    private fun resolveSafeTargetDir(projectDir: File, targetSubdir: String): File {
        val cleanSub = targetSubdir.trim().replace('\\', '/').trim('/')
        if (cleanSub.isBlank()) {
            projectDir.mkdirs()
            return projectDir
        }
        val dest = File(projectDir, cleanSub)
        val canonRoot = projectDir.canonicalFile
        val canonDest = dest.canonicalFile
        require(canonDest.path == canonRoot.path || canonDest.path.startsWith(canonRoot.path + File.separator)) {
            "Unsafe target path"
        }
        dest.mkdirs()
        return dest
    }

    private fun sanitizeFileSegment(rawName: String, fallback: String = "imported_file"): String {
        val clean = rawName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("""[\u0000-\u001F<>:"|?*]"""), "_")
            .trim()
        return if (clean.isBlank() || clean == "." || clean == "..") fallback else clean
    }

    private fun pickPreferredEntry(projectDir: File, importedFiles: List<File>): WorkspaceFileNode? {
        val main = importedFiles.firstOrNull { it.name == "main.py" }
            ?: importedFiles.firstOrNull { it.name == "app.py" }
            ?: importedFiles.firstOrNull { it.name.endsWith(".py", ignoreCase = true) }
            ?: importedFiles.firstOrNull {
                val ext = it.extension.lowercase()
                ext !in setOf("png", "jpg", "jpeg", "webp", "bmp", "gif", "zip")
            }
            ?: importedFiles.firstOrNull()
        return main?.let { toFileNode(projectDir, it) }
    }

    private fun queryUriDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private fun queryTreeDocDisplayName(treeUri: Uri, docId: String): String? {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        return runCatching {
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
            ?: treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
                ?.takeIf { it.isNotBlank() }
    }

    suspend fun importSafDocuments(
        projectDir: File,
        uris: List<Uri>,
        targetSubdir: String = ""
    ): ImportResult = withContext(Dispatchers.IO) {
        val destDir = resolveSafeTargetDir(projectDir, targetSubdir)
        val imported = mutableListOf<File>()
        val warnings = mutableListOf<String>()

        for (uri in uris) {
            val rawName = queryUriDisplayName(uri)
                ?: uri.lastPathSegment?.substringAfterLast('/')
                ?: "file_${System.currentTimeMillis()}"
            val safeName = sanitizeFileSegment(rawName)
            val destFile = File(destDir, safeName)
            val copied = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                } ?: error("Unreadable URI stream")
            }
            if (copied.isSuccess) {
                imported.add(destFile)
            } else {
                destFile.delete()
                warnings.add("Skipped $safeName: ${copied.exceptionOrNull()?.message ?: "read error"}")
            }
        }

        ImportResult(
            importedFiles = imported.size,
            createdFolders = 0,
            firstEntryFile = pickPreferredEntry(projectDir, imported),
            warnings = warnings
        )
    }

    suspend fun importSafFolder(
        projectDir: File,
        treeUri: Uri,
        targetSubdir: String = "",
        preserveRootFolderName: Boolean = true
    ): ImportResult = withContext(Dispatchers.IO) {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val folderName = sanitizeFileSegment(
            queryTreeDocDisplayName(treeUri, rootDocId) ?: "imported_folder",
            "imported_folder"
        )
        val baseDir = resolveSafeTargetDir(projectDir, targetSubdir)
        val targetRoot = if (preserveRootFolderName) {
            File(baseDir, folderName).apply { mkdirs() }
        } else {
            baseDir
        }

        val imported = mutableListOf<File>()
        var createdDirs = if (preserveRootFolderName) 1 else 0
        val warnings = mutableListOf<String>()

        val maxDepth = 24
        val maxFiles = 5_000
        val maxTotalBytes = 256L * 1024L * 1024L
        var totalBytesCopied = 0L
        val targetRootCanon = runCatching { targetRoot.canonicalFile }.getOrNull()

        fun copyChildren(parentDocId: String, destFolder: File, depth: Int) {
            if (depth > maxDepth || imported.size >= maxFiles || totalBytesCopied >= maxTotalBytes) {
                warnings.add("Stopped SAF import: safety limit reached")
                return
            }
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            val queryRes = runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    if (idIdx < 0 || nameIdx < 0) {
                        warnings.add("Skipped unreadable SAF folder: missing required document columns")
                        return@use
                    }
                    while (cursor.moveToNext()) {
                        if (imported.size >= maxFiles || totalBytesCopied >= maxTotalBytes) {
                            warnings.add("Stopped SAF import: safety limit reached")
                            break
                        }
                        val docId = runCatching { cursor.getString(idIdx) }.getOrNull() ?: continue
                        val rawName = runCatching { cursor.getString(nameIdx) }.getOrNull() ?: continue
                        if (rawName in setOf("__pycache__", ".git", "venv", ".venv", ".DS_Store")) continue
                        val safeName = sanitizeFileSegment(rawName)
                        val mime = if (mimeIdx >= 0) runCatching { cursor.getString(mimeIdx) }.getOrNull() ?: "" else ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            val sub = File(destFolder, safeName)
                            val subCanon = runCatching { sub.canonicalFile }.getOrNull()
                            if (targetRootCanon != null && (subCanon == null || !subCanon.path.startsWith(targetRootCanon.path + File.separator))) {
                                warnings.add("Skipped unsafe folder $safeName")
                                continue
                            }
                            if (!sub.exists()) createdDirs++
                            sub.mkdirs()
                            copyChildren(docId, sub, depth + 1)
                        } else {
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            val outFile = File(destFolder, safeName)
                            val outCanon = runCatching { outFile.canonicalFile }.getOrNull()
                            if (targetRootCanon != null && (outCanon == null || !outCanon.path.startsWith(targetRootCanon.path + File.separator))) {
                                warnings.add("Skipped unsafe file $safeName")
                                continue
                            }
                            val res = runCatching {
                                context.contentResolver.openInputStream(docUri)?.use { input ->
                                    FileOutputStream(outFile).use { output ->
                                        val buf = ByteArray(8192)
                                        var fileBytes = 0L
                                        while (true) {
                                            val n = input.read(buf)
                                            if (n == -1) break
                                            fileBytes += n
                                            if (totalBytesCopied + fileBytes > maxTotalBytes) {
                                                throw IllegalStateException("Archive exceeds 256 MB import limit")
                                            }
                                            output.write(buf, 0, n)
                                        }
                                        totalBytesCopied += fileBytes
                                    }
                                } ?: error("Stream unavailable")
                            }
                            if (res.isSuccess) {
                                imported.add(outFile)
                            } else {
                                outFile.delete()
                                warnings.add("Failed $safeName")
                            }
                        }
                    }
                }
            }
            if (queryRes.isFailure) {
                warnings.add("Skipped folder: ${queryRes.exceptionOrNull()?.message ?: "provider error"}")
            }
        }

        copyChildren(rootDocId, targetRoot, 0)
        ImportResult(
            importedFiles = imported.size,
            createdFolders = createdDirs,
            firstEntryFile = pickPreferredEntry(projectDir, imported),
            warnings = warnings
        )
    }

    suspend fun importSafFolderAsNewProject(treeUri: Uri): Pair<File, ImportResult> = withContext(Dispatchers.IO) {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rawFolderName = queryTreeDocDisplayName(treeUri, rootDocId) ?: "imported_project"
        val projectDir = allocateUniqueProjectDir(rawFolderName)
        val result = importSafFolder(
            projectDir = projectDir,
            treeUri = treeUri,
            targetSubdir = "",
            preserveRootFolderName = false
        )
        projectDir to result
    }

    suspend fun importZipUri(
        targetDir: File?,
        zipUri: Uri,
        asNewProject: Boolean,
        targetSubdir: String = ""
    ): Pair<File, ImportResult> = withContext(Dispatchers.IO) {
        val rawName = queryUriDisplayName(zipUri) ?: zipUri.lastPathSegment?.substringAfterLast('/') ?: "project.zip"
        val projectHint = rawName.substringBeforeLast('.').ifBlank { "zip_project" }
        val tmpZip = File.createTempFile("pyslate_zip_import_", ".zip", context.cacheDir)
        try {
            val copiedBytes = context.contentResolver.openInputStream(zipUri)?.use { input ->
                FileOutputStream(tmpZip).use { output ->
                    input.copyTo(output)
                }
            } ?: throw IllegalStateException("Unable to open ZIP archive")
            if (copiedBytes <= 0L) {
                throw IllegalStateException("Selected ZIP archive is empty")
            }
            val destBase = targetDir ?: workspacesRoot
            importZipFile(destBase, tmpZip, projectHint, asNewProject, targetSubdir)
        } finally {
            tmpZip.delete()
        }
    }

    suspend fun importZipBytes(
        targetDir: File,
        zipBytes: ByteArray,
        projectNameHint: String,
        asNewProject: Boolean,
        targetSubdir: String = ""
    ): Pair<File, ImportResult> = withContext(Dispatchers.IO) {
        if (zipBytes.isEmpty()) {
            throw IllegalStateException("ZIP archive is empty")
        }
        val tmpZip = File.createTempFile("pyslate_zip_bytes_", ".zip", context.cacheDir)
        try {
            tmpZip.writeBytes(zipBytes)
            importZipFile(targetDir, tmpZip, projectNameHint, asNewProject, targetSubdir)
        } finally {
            tmpZip.delete()
        }
    }

    private suspend fun importZipFile(
        targetDir: File,
        zipFile: File,
        projectNameHint: String,
        asNewProject: Boolean,
        targetSubdir: String = ""
    ): Pair<File, ImportResult> = withContext(Dispatchers.IO) {
        val header = ByteArray(4)
        val headerRead = zipFile.inputStream().use { it.read(header) }
        val looksLikeZip = headerRead >= 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
        if (!looksLikeZip) {
            throw IllegalStateException("Selected file is not a valid ZIP archive")
        }

        // First scan entry names with bounded buffer to see if the ZIP wraps everything in a single root folder
        val entryNames = mutableListOf<String>()
        var rawEntryCount = 0
        val maxZipEntries = 5_000
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            while (true) {
                val entry = runCatching { zis.nextEntry }.getOrNull() ?: break
                if (++rawEntryCount > maxZipEntries) {
                    throw IllegalStateException("ZIP archive exceeds maximum entry limit ($maxZipEntries)")
                }
                val norm = entry.name.replace('\\', '/').trimStart('/')
                val isTraversal = norm.split('/').any { it == ".." }
                if (norm.isNotBlank() && !norm.startsWith("__MACOSX/") && !isTraversal) {
                    entryNames.add(norm)
                }
                runCatching { zis.closeEntry() }
            }
        }
        if (rawEntryCount == 0) {
            throw IllegalStateException("ZIP archive contains no readable entries")
        }

        val topSegments = entryNames.mapNotNull { name ->
            val seg = name.substringBefore('/')
            seg.takeIf { it.isNotBlank() }
        }.toSet()
        val stripPrefix: String? = if (asNewProject && topSegments.size == 1 && entryNames.any { '/' in it }) {
            topSegments.first() + "/"
        } else null

        val destProjectDir = if (asNewProject) {
            val chosenName = stripPrefix?.removeSuffix("/") ?: projectNameHint
            allocateUniqueProjectDir(chosenName)
        } else {
            targetDir.apply { mkdirs() }
        }
        val destFolder = if (asNewProject) destProjectDir else resolveSafeTargetDir(destProjectDir, targetSubdir)
        val canonDest = destFolder.canonicalFile

        val imported = mutableListOf<File>()
        val createdFolders = mutableSetOf<String>()
        val warnings = mutableListOf<String>()
        val maxSingleEntryBytes = 64L * 1024L * 1024L
        val maxTotalArchiveBytes = 256L * 1024L * 1024L
        var totalExtractedBytes = 0L
        var extractedEntryCount = 0

        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            while (true) {
                val entry = runCatching { zis.nextEntry }.getOrNull() ?: break
                if (++extractedEntryCount > maxZipEntries) {
                    warnings.add("Stopped extraction: archive exceeds $maxZipEntries entries")
                    break
                }
                var relName = entry.name.replace('\\', '/').trimStart('/')
                if (stripPrefix != null && relName.startsWith(stripPrefix)) {
                    relName = relName.removePrefix(stripPrefix)
                }
                relName = relName.trimEnd('/')
                if (relName.isBlank() ||
                    relName.startsWith("__MACOSX") ||
                    relName.contains("__pycache__") ||
                    relName.startsWith(".git/") ||
                    relName == ".git"
                ) {
                    runCatching { zis.closeEntry() }
                    continue
                }

                val outTarget = File(destFolder, relName)
                val canonOut = runCatching { outTarget.canonicalFile }.getOrNull()
                if (canonOut == null ||
                    (canonOut.path != canonDest.path && !canonOut.path.startsWith(canonDest.path + File.separator))
                ) {
                    warnings.add("Blocked unsafe ZIP path: ${entry.name}")
                    runCatching { zis.closeEntry() }
                    continue
                }

                if (entry.isDirectory) {
                    if (outTarget.mkdirs()) createdFolders.add(outTarget.absolutePath)
                } else {
                    val copyRes = runCatching {
                        outTarget.parentFile?.let { parent ->
                            if (parent.mkdirs()) createdFolders.add(parent.absolutePath)
                        }
                        FileOutputStream(outTarget).use { fos ->
                            val buf = ByteArray(8192)
                            var written = 0L
                            while (true) {
                                val read = zis.read(buf)
                                if (read <= 0) break
                                written += read
                                totalExtractedBytes += read
                                if (written > maxSingleEntryBytes) {
                                    error("Entry exceeds 64 MB limit")
                                }
                                if (totalExtractedBytes > maxTotalArchiveBytes) {
                                    error("Archive exceeds 256 MB extracted size limit")
                                }
                                fos.write(buf, 0, read)
                            }
                        }
                    }
                    if (copyRes.isSuccess) {
                        imported.add(outTarget)
                    } else {
                        outTarget.delete()
                        warnings.add("Skipped ${entry.name}: ${copyRes.exceptionOrNull()?.message ?: "extract error"}")
                    }
                }
                runCatching { zis.closeEntry() }
            }
        }

        destProjectDir to ImportResult(
            importedFiles = imported.size,
            createdFolders = createdFolders.size,
            firstEntryFile = pickPreferredEntry(destProjectDir, imported),
            warnings = warnings
        )
    }

    suspend fun importDeviceEntry(
        projectDir: File,
        source: File,
        targetSubdir: String = "",
        preserveFolderName: Boolean = true
    ): ImportResult = withContext(Dispatchers.IO) {
        if (!source.exists()) {
            return@withContext ImportResult(0, 0, null, listOf("Source does not exist: ${source.name}"))
        }
        if (!source.canRead()) {
            return@withContext ImportResult(0, 0, null, listOf("Permission denied reading: ${source.name}"))
        }
        val destFolder = resolveSafeTargetDir(projectDir, targetSubdir)
        val imported = mutableListOf<File>()
        var foldersCreated = 0
        val warnings = mutableListOf<String>()

        if (source.isFile) {
            val outFile = File(destFolder, sanitizeFileSegment(source.name))
            val copyRes = runCatching {
                if (source.canonicalFile != outFile.canonicalFile) {
                    source.copyTo(outFile, overwrite = true)
                }
            }
            if (copyRes.isSuccess) {
                imported.add(outFile)
            } else {
                warnings.add("Skipped ${source.name}: ${copyRes.exceptionOrNull()?.message ?: "copy error"}")
            }
        } else if (source.isDirectory) {
            val targetRoot = if (preserveFolderName) {
                File(destFolder, sanitizeFileSegment(source.name, "folder")).apply {
                    if (!exists()) foldersCreated++
                    mkdirs()
                }
            } else {
                destFolder
            }
            val canonSrc = runCatching { source.canonicalFile }.getOrElse { source }
            val canonDst = runCatching { targetRoot.canonicalFile }.getOrElse { targetRoot }
            if (canonSrc == canonDst || canonDst.path.startsWith(canonSrc.path + File.separator)) {
                return@withContext ImportResult(
                    0,
                    0,
                    null,
                    listOf("Cannot copy folder into itself or a subfolder")
                )
            }
            val visitedDirs = HashSet<String>()
            fun copyDir(srcDir: File, dstDir: File) {
                val canonCur = runCatching { srcDir.canonicalPath }.getOrElse { srcDir.absolutePath }
                if (!visitedDirs.add(canonCur)) return
                val children = runCatching { srcDir.listFiles() }.getOrNull() ?: run {
                    warnings.add("Unreadable folder: ${srcDir.name}")
                    return
                }
                for (child in children) {
                    if (child.name in setOf("__pycache__", ".git", ".venv", "venv")) continue
                    val out = File(dstDir, sanitizeFileSegment(child.name))
                    if (child.isDirectory) {
                        if (!child.canRead()) {
                            warnings.add("Skipped unreadable folder ${child.name}")
                            continue
                        }
                        if (!out.exists()) foldersCreated++
                        out.mkdirs()
                        copyDir(child, out)
                    } else if (child.isFile) {
                        runCatching { child.copyTo(out, overwrite = true) }
                            .onSuccess { imported.add(out) }
                            .onFailure { warnings.add("Skipped ${child.name}: ${it.message}") }
                    }
                }
            }
            copyDir(source, targetRoot)
        }

        ImportResult(
            importedFiles = imported.size,
            createdFolders = foldersCreated,
            firstEntryFile = pickPreferredEntry(projectDir, imported),
            warnings = warnings
        )
    }

    suspend fun importDeviceDirectoryAsNewProject(sourceDir: File): Pair<File, ImportResult> = withContext(Dispatchers.IO) {
        val projectDir = allocateUniqueProjectDir(sourceDir.name)
        val result = importDeviceEntry(
            projectDir = projectDir,
            source = sourceDir,
            targetSubdir = "",
            preserveFolderName = false
        )
        projectDir to result
    }

    suspend fun createPygameBoidsStarter(projectDir: File): Pair<WorkspaceFileNode, ImportResult> =
        withContext(Dispatchers.IO) {
            projectDir.mkdirs()
            val texturesDir = File(projectDir, "textures").apply { mkdirs() }
            val boidPng = File(texturesDir, "boid.png")
            val iconPng = File(texturesDir, "icon.png")

            // Generate crisp transparent directional boid sprite (36x36) angled at +45 deg to match `angle - 45`
            if (!boidPng.exists()) {
                val bmp = Bitmap.createBitmap(36, 36, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(255, 224, 242, 254)
                    style = Paint.Style.FILL
                }
                val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(255, 56, 189, 248)
                    style = Paint.Style.STROKE
                    strokeWidth = 2.2f
                }
                val arrow = Path().apply {
                    moveTo(30f, 6f)
                    lineTo(14f, 29f)
                    lineTo(15f, 20f)
                    lineTo(6f, 21f)
                    close()
                }
                canvas.drawPath(arrow, fill)
                canvas.drawPath(arrow, stroke)
                FileOutputStream(boidPng).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                bmp.recycle()
            }

            if (!iconPng.exists()) {
                val bmp = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#4b6584")
                    style = Paint.Style.FILL
                }
                val fg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    style = Paint.Style.FILL
                }
                canvas.drawCircle(24f, 24f, 22f, bg)
                val tri = Path().apply {
                    moveTo(24f, 10f)
                    lineTo(35f, 34f)
                    lineTo(24f, 28f)
                    lineTo(13f, 34f)
                    close()
                }
                canvas.drawPath(tri, fg)
                FileOutputStream(iconPng).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                bmp.recycle()
            }

            val targetScriptName = if (!File(projectDir, "main.py").exists()) "main.py" else {
                var idx = 1
                var candidate = "boids_sim.py"
                while (File(projectDir, candidate).exists()) {
                    candidate = "boids_sim_${idx++}.py"
                }
                candidate
            }

            val scriptCode = """
                |import math
                |import pygame
                |import pygame.gfxdraw
                |from os.path import join
                |from random import randint
                |
                |class Boid(pygame.sprite.Sprite):
                |    def __init__(self, groups):
                |        super().__init__(groups)
                |        self.surf = pygame.image.load(join("textures", "boid.png")).convert_alpha()
                |        self.rect = self.surf.get_frect(center=(randint(0, screen_width), randint(0, screen_height)))
                |        self.angle = randint(0, 360)
                |        self.acceleration = pygame.math.Vector2(math.sin(math.radians(self.angle)), math.cos(math.radians(self.angle)))
                |        self.velocity = pygame.math.Vector2()
                |        self.separation = pygame.math.Vector2()
                |        self.alignment = pygame.math.Vector2()
                |        self.cohesion = pygame.math.Vector2()
                |        self.guidance = pygame.math.Vector2()
                |        self.max_speed = 10
                |        self.turning_speed = 0.7
                |        self.view_distance = 55
                |        self.wrapscreen = True
                |
                |    def update(self, delta_time):
                |        index_counter = 0
                |        average_position = pygame.math.Vector2(0)
                |        average_velocity = pygame.math.Vector2(0)
                |        average_distance = pygame.math.Vector2(0)
                |        for boid in all_sprites:
                |            distance = pygame.math.Vector2.distance_to(pygame.math.Vector2(self.rect.x, self.rect.y), (boid.rect.x, boid.rect.y))
                |            if distance <= self.view_distance and boid != self and distance != 0:
                |                index_counter += 1
                |                average_position += boid.rect.center
                |                average_velocity += boid.velocity
                |                average_distance += pygame.math.Vector2(boid.rect.x - self.rect.x, boid.rect.y - self.rect.y) / -distance
                |            if index_counter != 0 and distance != 0:
                |                self.cohesion = (average_position / index_counter) - self.rect.center
                |                self.alignment = (average_velocity / index_counter) - self.velocity
                |                self.separation = average_distance / index_counter
                |            if self.cohesion != (0, 0) and self.alignment != (0, 0) and self.separation != (0, 0) and distance != 0:
                |                self.cohesion.clamp_magnitude_ip(self.turning_speed)
                |                self.alignment.clamp_magnitude_ip(self.turning_speed)
                |
                |        if debug_draw:
                |            pygame.gfxdraw.circle(screen, int(self.rect.center[0]), int(self.rect.center[1]), self.view_distance, (255, 0, 0))
                |
                |        if mouse_guidance:
                |            self.guidance = pygame.math.Vector2(pygame.mouse.get_pos()[0] - self.rect.x, pygame.mouse.get_pos()[1] - self.rect.y)
                |            self.guidance.clamp_magnitude_ip(self.turning_speed * 4)
                |            self.alignment = pygame.math.Vector2(0)
                |            self.cohesion = pygame.math.Vector2(0)
                |            self.separation = pygame.math.Vector2(0)
                |        else:
                |            self.guidance = pygame.math.Vector2(0)
                |
                |        self.acceleration += (self.separation + self.alignment + self.cohesion) / 3 + self.velocity + self.guidance
                |        self.acceleration.clamp_magnitude_ip(self.max_speed)
                |        self.velocity += self.acceleration
                |        self.velocity.clamp_magnitude_ip(self.max_speed)
                |
                |        self.rect.center += self.velocity * 25 * delta_time
                |        self.angle = math.degrees(math.atan2(-self.velocity.x, -self.velocity.y))
                |        self.image = pygame.transform.rotozoom(self.surf, self.angle - 45, 1)
                |
                |        if self.wrapscreen:
                |            if self.rect.x > screen_width:
                |                self.rect.x -= screen_width
                |            elif self.rect.x < 0:
                |                self.rect.x += screen_width
                |            if self.rect.y > screen_height:
                |                self.rect.y -= screen_height
                |            elif self.rect.y < 0:
                |                self.rect.y += screen_height
                |
                |pygame.init()
                |screen_width, screen_height = 960, 540
                |screen = pygame.display.set_mode((screen_width, screen_height), pygame.RESIZABLE)
                |debug_draw = False
                |mouse_guidance = False
                |font = pygame.font.Font(None, 25)
                |pygame.display.set_caption("Boids Simulation")
                |pygame.display.set_icon(pygame.image.load(join("textures", "icon.png")).convert_alpha())
                |clock = pygame.time.Clock()
                |framerate = pygame.display.get_current_refresh_rate()
                |running = True
                |
                |all_sprites = pygame.sprite.Group()
                |for _ in range(32):
                |    Boid(all_sprites)
                |
                |while running:
                |    delta_time = clock.tick(framerate) / 1000
                |    for event in pygame.event.get():
                |        if event.type == pygame.QUIT:
                |            running = False
                |        if event.type == pygame.VIDEORESIZE:
                |            screen_width = event.w
                |            screen_height = event.h
                |            screen = pygame.display.set_mode((screen_width, screen_height), pygame.RESIZABLE)
                |        if event.type == pygame.KEYDOWN and event.key == pygame.K_SPACE:
                |            debug_draw = not debug_draw
                |        if pygame.mouse.get_pressed()[0]:
                |            mouse_guidance = True
                |        else:
                |            mouse_guidance = False
                |
                |    debug_fps_surf = font.render("FPS: " + str(round(clock.get_fps(), 0)), True, "magenta")
                |    background_color = pygame.Color.from_hex("#4b6584")
                |    screen.fill(background_color)
                |    all_sprites.update(delta_time)
                |    all_sprites.draw(screen)
                |    if debug_draw:
                |        screen.blit(debug_fps_surf, (8, 8))
                |    pygame.display.update()
                |
                |pygame.quit()
                |
            """.trimMargin()

            val scriptFile = File(projectDir, targetScriptName)
            scriptFile.writeText(scriptCode)
            val node = toFileNode(projectDir, scriptFile)
            node to ImportResult(importedFiles = 3, createdFolders = 1, firstEntryFile = node)
        }

    suspend fun readFile(node: WorkspaceFileNode): String = withContext(Dispatchers.IO) {
        if (node.isSafUri && node.safUriString != null) {
            context.contentResolver.openInputStream(node.safUriString.toUri())?.bufferedReader()?.use { it.readText() } ?: ""
        } else {
            val file = File(node.absolutePath)
            if (file.exists() && file.isFile) file.readText() else ""
        }
    }

    suspend fun writeFile(absolutePath: String, safUriString: String?, content: String) = withContext(Dispatchers.IO) {
        if (safUriString != null) {
            context.contentResolver.openOutputStream(safUriString.toUri(), "wt")?.bufferedWriter()?.use {
                it.write(content)
            }
        } else {
            val file = File(absolutePath)
            file.parentFile?.mkdirs()
            file.writeText(content)
        }
    }

    suspend fun createLocalFile(projectDir: File, relativePath: String, initialContent: String = ""): WorkspaceFileNode =
        withContext(Dispatchers.IO) {
            val target = resolveWithin(projectDir, relativePath)
                ?: throw IllegalArgumentException("Invalid file path: $relativePath")
            target.parentFile?.mkdirs()
            if (!target.exists()) {
                target.writeText(initialContent)
            }
            WorkspaceFileNode(
                name = target.name,
                relativePath = target.relativeTo(projectDir).path.replace('\\', '/'),
                absolutePath = target.absolutePath,
                isDirectory = false,
                sizeBytes = target.length()
            )
        }

    suspend fun createLocalFolder(projectDir: File, relativePath: String) = withContext(Dispatchers.IO) {
        val target = resolveWithin(projectDir, relativePath)
            ?: throw IllegalArgumentException("Invalid folder path: $relativePath")
        target.mkdirs()
    }

    suspend fun renameLocalFile(projectDir: File, oldAbsolutePath: String, newName: String): WorkspaceFileNode? =
        withContext(Dispatchers.IO) {
            val projCanon = runCatching { projectDir.canonicalPath }.getOrNull() ?: return@withContext null
            val oldFile = File(oldAbsolutePath)
            val oldCanon = runCatching { oldFile.canonicalPath }.getOrNull() ?: return@withContext null
            if (!oldCanon.startsWith(projCanon + File.separator) || !oldFile.exists()) return@withContext null
            val cleanName = newName.trim()
            if (cleanName.isBlank() || cleanName == "." || cleanName == ".." || cleanName.contains('/') || cleanName.contains('\\')) {
                return@withContext null
            }
            val parent = oldFile.parentFile ?: return@withContext null
            val target = File(parent, cleanName)
            val targetCanon = runCatching { target.canonicalPath }.getOrNull() ?: return@withContext null
            if (!targetCanon.startsWith(projCanon + File.separator)) return@withContext null
            if (oldFile.renameTo(target)) {
                WorkspaceFileNode(
                    name = target.name,
                    relativePath = target.relativeTo(projectDir).path.replace('\\', '/'),
                    absolutePath = target.absolutePath,
                    isDirectory = target.isDirectory,
                    sizeBytes = if (target.isFile) target.length() else 0L
                )
            } else null
        }

    suspend fun deleteLocalFile(absolutePath: String): Boolean = withContext(Dispatchers.IO) {
        val rootCanon = runCatching { workspacesRoot.canonicalPath }.getOrNull() ?: return@withContext false
        val file = File(absolutePath)
        val fileCanon = runCatching { file.canonicalPath }.getOrNull() ?: return@withContext false
        if (!fileCanon.startsWith(rootCanon + File.separator)) return@withContext false
        if (!file.exists()) return@withContext false
        file.deleteRecursively()
    }

    suspend fun listSafTree(treeUri: Uri): List<WorkspaceFileNode> = withContext(Dispatchers.IO) {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        querySafChildren(treeUri, docId, "")
    }

    private fun querySafChildren(
        treeUri: Uri,
        parentDocId: String,
        prefix: String,
        depth: Int = 0
    ): List<WorkspaceFileNode> {
        if (depth > 20) return emptyList()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val nodes = mutableListOf<WorkspaceFileNode>()
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                if (idIdx < 0 || nameIdx < 0) return@use
                while (cursor.moveToNext()) {
                    val docId = runCatching { cursor.getString(idIdx) }.getOrNull() ?: continue
                    val name = runCatching { cursor.getString(nameIdx) }.getOrNull() ?: continue
                    if (name == "__pycache__" || name == ".git" || name == "venv" || name == ".venv") continue
                    val mime = if (mimeIdx >= 0) runCatching { cursor.getString(mimeIdx) }.getOrNull() ?: "" else ""
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        runCatching { cursor.getLong(sizeIdx) }.getOrDefault(0L)
                    } else 0L
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    nodes.add(
                        WorkspaceFileNode(
                            name = name,
                            relativePath = rel,
                            absolutePath = rel,
                            isDirectory = isDir,
                            sizeBytes = size,
                            isSafUri = true,
                            safUriString = docUri.toString(),
                            children = if (isDir) querySafChildren(treeUri, docId, rel, depth + 1) else emptyList()
                        )
                    )
                }
            }
        }
        return nodes.sortedWith(compareBy<WorkspaceFileNode> { !it.isDirectory }.thenBy { it.name.lowercase() })
    }

    suspend fun searchInWorkspace(
        nodes: List<WorkspaceFileNode>,
        query: String,
        useRegex: Boolean,
        caseSensitive: Boolean,
        wholeWord: Boolean = false,
        scope: SearchScope = SearchScope.WORKSPACE,
        targetRelativePath: String? = null,
        openTabsMap: Map<String, String> = emptyMap()
    ): List<SearchMatch> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
        val regex = try {
            val basePattern = if (useRegex) query else Regex.escape(query)
            val finalPattern = if (wholeWord) "\\b$basePattern\\b" else basePattern
            Regex(finalPattern, options)
        } catch (_: Exception) {
            return@withContext emptyList()
        }

        val matches = mutableListOf<SearchMatch>()
        val visitedRelPaths = mutableSetOf<String>()

        fun scanContent(
            fileName: String,
            relPath: String,
            absPath: String,
            safUri: String?,
            content: String
        ) {
            content.lines().forEachIndexed { lineIdx, lineStr ->
                regex.findAll(lineStr).forEach { m ->
                    val lineNum = lineIdx + 1
                    val sCol = m.range.first + 1
                    val eCol = m.range.last + 2
                    matches.add(
                        SearchMatch(
                            fileName = fileName,
                            relativePath = relPath,
                            absolutePath = absPath,
                            safUriString = safUri,
                            lineNumber = lineNum,
                            startColumn = sCol,
                            endColumn = eCol,
                            matchedText = m.value,
                            linePreview = lineStr.take(160),
                            id = "$relPath:$lineNum:$sCol:${matches.size}"
                        )
                    )
                }
            }
        }

        fun visit(list: List<WorkspaceFileNode>) {
            for (node in list) {
                if (node.isDirectory) {
                    visit(node.children)
                } else if (scope == SearchScope.WORKSPACE || node.relativePath == targetRelativePath) {
                    if (isSearchableTextFile(node.name) && node.sizeBytes <= MAX_SEARCHABLE_FILE_BYTES) {
                        visitedRelPaths.add(node.relativePath)
                        val content = openTabsMap[node.relativePath] ?: runCatching {
                            if (node.isSafUri && node.safUriString != null) {
                                context.contentResolver.openInputStream(node.safUriString.toUri())?.bufferedReader()?.use { it.readText() } ?: ""
                            } else {
                                val f = File(node.absolutePath)
                                if (f.length() <= MAX_SEARCHABLE_FILE_BYTES) f.readText() else ""
                            }
                        }.getOrDefault("")
                        scanContent(node.name, node.relativePath, node.absolutePath, node.safUriString, content)
                    }
                }
            }
        }
        visit(nodes)
        if (scope == SearchScope.CURRENT_FILE && targetRelativePath != null && targetRelativePath !in visitedRelPaths) {
            openTabsMap[targetRelativePath]?.let { content ->
                val fName = targetRelativePath.substringAfterLast('/')
                scanContent(fName, targetRelativePath, targetRelativePath, null, content)
            }
        }
        matches.take(600)
    }

    suspend fun replaceInWorkspace(
        nodes: List<WorkspaceFileNode>,
        query: String,
        replacement: String,
        useRegex: Boolean,
        caseSensitive: Boolean,
        wholeWord: Boolean = false,
        scope: SearchScope = SearchScope.WORKSPACE,
        targetRelativePath: String? = null,
        openTabsMap: Map<String, String> = emptyMap()
    ): ReplaceResult = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext ReplaceResult(0, 0)
        val options = buildSet {
            if (!caseSensitive) add(RegexOption.IGNORE_CASE)
            if (useRegex) add(RegexOption.MULTILINE)
        }
        val regex = try {
            val basePattern = if (useRegex) query else Regex.escape(query)
            val finalPattern = if (wholeWord) "\\b$basePattern\\b" else basePattern
            Regex(finalPattern, options)
        } catch (_: Exception) {
            return@withContext ReplaceResult(0, 0)
        }
        val safeReplacement = if (useRegex) replacement else Regex.escapeReplacement(replacement)

        var filesChanged = 0
        var totalReplaced = 0
        val updatedTabs = mutableMapOf<String, String>()
        val visitedRelPaths = mutableSetOf<String>()

        fun visit(list: List<WorkspaceFileNode>) {
            for (node in list) {
                if (node.isDirectory) {
                    visit(node.children)
                } else if (scope == SearchScope.WORKSPACE || node.relativePath == targetRelativePath) {
                    if (isSearchableTextFile(node.name) && node.sizeBytes <= MAX_SEARCHABLE_FILE_BYTES) {
                        visitedRelPaths.add(node.relativePath)
                        val original = openTabsMap[node.relativePath] ?: runCatching {
                            if (node.isSafUri && node.safUriString != null) {
                                context.contentResolver.openInputStream(node.safUriString.toUri())?.bufferedReader()?.use { it.readText() } ?: ""
                            } else {
                                val f = File(node.absolutePath)
                                if (f.length() <= MAX_SEARCHABLE_FILE_BYTES) f.readText() else ""
                            }
                        }.getOrDefault("")

                        val matchCount = regex.findAll(original).count()
                        if (matchCount > 0) {
                            val updated = regex.replace(original, safeReplacement)
                            totalReplaced += matchCount
                            filesChanged++
                            if (openTabsMap.containsKey(node.relativePath)) {
                                updatedTabs[node.relativePath] = updated
                            }
                            // Also write through to disk or SAF
                            runCatching {
                                if (node.isSafUri && node.safUriString != null) {
                                    context.contentResolver.openOutputStream(node.safUriString.toUri(), "wt")?.bufferedWriter()?.use {
                                        it.write(updated)
                                    }
                                } else {
                                    File(node.absolutePath).writeText(updated)
                                }
                            }
                        }
                    }
                }
            }
        }
        visit(nodes)
        if (scope == SearchScope.CURRENT_FILE && targetRelativePath != null && targetRelativePath !in visitedRelPaths) {
            openTabsMap[targetRelativePath]?.let { original ->
                val matchCount = regex.findAll(original).count()
                if (matchCount > 0) {
                    val updated = regex.replace(original, safeReplacement)
                    totalReplaced += matchCount
                    filesChanged++
                    updatedTabs[targetRelativePath] = updated
                }
            }
        }
        ReplaceResult(filesChanged, totalReplaced, updatedTabs)
    }

    private fun isSearchableTextFile(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".py") || lower.endsWith(".pyi") || lower.endsWith(".pyw") ||
            lower.endsWith(".txt") || lower.endsWith(".toml") || lower.endsWith(".md") ||
            lower.endsWith(".json") || lower.endsWith(".yaml") || lower.endsWith(".yml") ||
            lower.endsWith(".ini") || lower.endsWith(".cfg") || lower.endsWith(".sh") ||
            lower.endsWith(".html") || lower.endsWith(".css") || lower.endsWith(".xml") ||
            lower.endsWith(".csv") || lower.endsWith(".tsv") || lower.endsWith(".log") ||
            lower.endsWith(".sql") || lower.endsWith(".env") || lower.endsWith(".bash")
    }
}
