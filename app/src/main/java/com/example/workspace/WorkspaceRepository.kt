package com.example.workspace

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import com.example.model.SearchMatch
import com.example.model.WorkspaceFileNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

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
                |requires-python = ">=3.13"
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
                |or open any external project folder via **Open SAF Folder**.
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
    }

    suspend fun listLocalProjects(): List<File> = withContext(Dispatchers.IO) {
        workspacesRoot.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name.lowercase() } ?: emptyList()
    }

    suspend fun createLocalProject(name: String): File = withContext(Dispatchers.IO) {
        val cleanName = name.trim().replace(Regex("""[^a-zA-Z0-9_\-.]"""), "_").ifBlank { "new_project" }
        val dir = File(workspacesRoot, cleanName)
        dir.mkdirs()
        val main = File(dir, "main.py")
        if (!main.exists()) {
            main.writeText("def main():\n    print(\"Hello from $cleanName\")\n\n\nif __name__ == \"__main__\":\n    main()\n")
        }
        val reqs = File(dir, "requirements.txt")
        if (!reqs.exists()) {
            reqs.writeText("# Add PyPI dependencies here\n")
        }
        dir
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
            val cleanRel = relativePath.trim().trimStart('/')
            val target = File(projectDir, cleanRel)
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
        val cleanRel = relativePath.trim().trimStart('/')
        File(projectDir, cleanRel).mkdirs()
    }

    suspend fun renameLocalFile(projectDir: File, oldAbsolutePath: String, newName: String): WorkspaceFileNode? =
        withContext(Dispatchers.IO) {
            val oldFile = File(oldAbsolutePath)
            if (!oldFile.exists()) return@withContext null
            val cleanName = newName.trim()
            if (cleanName.isBlank()) return@withContext null
            val target = File(oldFile.parentFile, cleanName)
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
        val file = File(absolutePath)
        if (!file.exists()) return@withContext false
        file.deleteRecursively()
    }

    suspend fun listSafTree(treeUri: Uri): List<WorkspaceFileNode> = withContext(Dispatchers.IO) {
        val docId = android.provider.DocumentsContract.getTreeDocumentId(treeUri)
        querySafChildren(treeUri, docId, "")
    }

    private fun querySafChildren(treeUri: Uri, parentDocId: String, prefix: String): List<WorkspaceFileNode> {
        val childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val nodes = mutableListOf<WorkspaceFileNode>()
        val projection = arrayOf(
            android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
            android.provider.DocumentsContract.Document.COLUMN_SIZE
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndexOrThrow(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndexOrThrow(android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndexOrThrow(android.provider.DocumentsContract.Document.COLUMN_SIZE)
            while (cursor.moveToNext()) {
                val docId = cursor.getString(idIdx)
                val name = cursor.getString(nameIdx) ?: continue
                if (name == "__pycache__" || name == ".git" || name == "venv") continue
                val mime = cursor.getString(mimeIdx) ?: ""
                val size = cursor.getLong(sizeIdx)
                val isDir = mime == android.provider.DocumentsContract.Document.MIME_TYPE_DIR
                val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                val docUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                nodes.add(
                    WorkspaceFileNode(
                        name = name,
                        relativePath = rel,
                        absolutePath = rel,
                        isDirectory = isDir,
                        sizeBytes = size,
                        isSafUri = true,
                        safUriString = docUri.toString(),
                        children = if (isDir) querySafChildren(treeUri, docId, rel) else emptyList()
                    )
                )
            }
        }
        return nodes.sortedWith(compareBy<WorkspaceFileNode> { !it.isDirectory }.thenBy { it.name.lowercase() })
    }

    suspend fun searchInWorkspace(
        nodes: List<WorkspaceFileNode>,
        query: String,
        useRegex: Boolean,
        caseSensitive: Boolean
    ): List<SearchMatch> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
        val regex = try {
            if (useRegex) Regex(query, options) else Regex(Regex.escape(query), options)
        } catch (_: Exception) {
            return@withContext emptyList()
        }

        val matches = mutableListOf<SearchMatch>()
        fun visit(list: List<WorkspaceFileNode>) {
            for (node in list) {
                if (node.isDirectory) {
                    visit(node.children)
                } else if (isSearchableTextFile(node.name)) {
                    val content = runCatching {
                        if (node.isSafUri && node.safUriString != null) {
                            context.contentResolver.openInputStream(node.safUriString.toUri())?.bufferedReader()?.use { it.readText() } ?: ""
                        } else {
                            File(node.absolutePath).readText()
                        }
                    }.getOrDefault("")
                    content.lines().forEachIndexed { idx, line ->
                        if (regex.containsMatchIn(line)) {
                            matches.add(
                                SearchMatch(
                                    fileName = node.name,
                                    relativePath = node.relativePath,
                                    absolutePath = node.absolutePath,
                                    safUriString = node.safUriString,
                                    lineNumber = idx + 1,
                                    linePreview = line.trim().take(120)
                                )
                            )
                        }
                    }
                }
            }
        }
        visit(nodes)
        matches.take(300)
    }

    suspend fun replaceInWorkspace(
        nodes: List<WorkspaceFileNode>,
        query: String,
        replacement: String,
        useRegex: Boolean,
        caseSensitive: Boolean
    ): Int = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext 0
        val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
        val regex = runCatching {
            if (useRegex) Regex(query, options) else Regex(Regex.escape(query), options)
        }.getOrNull() ?: return@withContext 0

        var replacedFiles = 0
        fun visit(list: List<WorkspaceFileNode>) {
            for (node in list) {
                if (node.isDirectory) {
                    visit(node.children)
                } else if (isSearchableTextFile(node.name)) {
                    val original = runCatching {
                        if (node.isSafUri && node.safUriString != null) {
                            context.contentResolver.openInputStream(node.safUriString.toUri())?.bufferedReader()?.use { it.readText() } ?: ""
                        } else {
                            File(node.absolutePath).readText()
                        }
                    }.getOrDefault("")
                    if (regex.containsMatchIn(original)) {
                        val updated = regex.replace(original, replacement)
                        runCatching {
                            if (node.isSafUri && node.safUriString != null) {
                                context.contentResolver.openOutputStream(node.safUriString.toUri(), "wt")?.bufferedWriter()?.use {
                                    it.write(updated)
                                }
                            } else {
                                File(node.absolutePath).writeText(updated)
                            }
                            replacedFiles++
                        }
                    }
                }
            }
        }
        visit(nodes)
        replacedFiles
    }

    private fun isSearchableTextFile(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".py") || lower.endsWith(".pyi") || lower.endsWith(".txt") ||
            lower.endsWith(".toml") || lower.endsWith(".md") || lower.endsWith(".json") ||
            lower.endsWith(".yaml") || lower.endsWith(".yml") || lower.endsWith(".ini")
    }
}
