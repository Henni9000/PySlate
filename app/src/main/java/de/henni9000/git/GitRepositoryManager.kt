package de.henni9000.git

import de.henni9000.model.GitChangeType
import de.henni9000.model.GitCommitSummary
import de.henni9000.model.GitFileChange
import de.henni9000.model.GitRepoState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import org.eclipse.jgit.treewalk.CanonicalTreeParser
import org.eclipse.jgit.treewalk.FileTreeIterator
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class GitRepositoryManager {

    suspend fun loadState(projectDir: File): GitRepoState = withContext(Dispatchers.IO) {
        val gitDir = File(projectDir, ".git")
        if (!gitDir.exists()) {
            return@withContext GitRepoState(isInitialized = false)
        }
        return@withContext runCatching {
            Git.open(projectDir).use { git ->
                val repo = git.repository
                val branch = repo.branch ?: "main"
                val rawRemoteUrl = repo.config.getString("remote", "origin", "url") ?: ""
                val remoteUrl = stripUrlCredentials(rawRemoteUrl)
                val status = git.status().call()

                val changes = mutableListOf<GitFileChange>()
                val stagedSet = (status.added + status.changed + status.removed).toSet()

                status.added.forEach { p ->
                    changes.add(GitFileChange(p, GitChangeType.ADDED, true, computeDiffLines(git, p)))
                }
                status.changed.forEach { p ->
                    changes.add(GitFileChange(p, GitChangeType.MODIFIED, true, computeDiffLines(git, p)))
                }
                status.removed.forEach { p ->
                    changes.add(GitFileChange(p, GitChangeType.DELETED, true, listOf("--- a/$p", "+++ /dev/null")))
                }
                status.modified.forEach { p ->
                    if (p !in stagedSet) {
                        changes.add(GitFileChange(p, GitChangeType.MODIFIED, false, computeDiffLines(git, p)))
                    }
                }
                status.missing.forEach { p ->
                    if (p !in stagedSet) {
                        changes.add(GitFileChange(p, GitChangeType.DELETED, false, listOf("--- a/$p", "+++ /dev/null")))
                    }
                }
                status.untracked.forEach { p ->
                    if (!p.startsWith("__pycache__") && !p.startsWith("venv/") && !p.startsWith(".venv/")) {
                        val preview = runCatching {
                            val f = File(projectDir, p)
                            if (f.isFile && f.length() <= 512 * 1024L) {
                                f.readLines().take(60).map { "+$it" }
                            } else emptyList()
                        }.getOrDefault(emptyList())
                        changes.add(GitFileChange(p, GitChangeType.UNTRACKED, false, listOf("--- /dev/null", "+++ b/$p") + preview))
                    }
                }

                val dateFormatter = SimpleDateFormat("MMM d, HH:mm", Locale.US)
                val commits = runCatching {
                    git.log().setMaxCount(12).call().map { rev ->
                        GitCommitSummary(
                            shortHash = rev.id.abbreviate(7).name(),
                            message = rev.shortMessage,
                            author = rev.authorIdent.name,
                            timestampLabel = dateFormatter.format(Date(rev.commitTime.toLong() * 1000L))
                        )
                    }
                }.getOrDefault(emptyList())

                GitRepoState(
                    isInitialized = true,
                    currentBranch = branch,
                    remoteUrl = remoteUrl,
                    changes = changes.sortedBy { it.path },
                    recentCommits = commits,
                    selectedDiffPath = changes.firstOrNull()?.path
                )
            }
        }.getOrElse { e ->
            GitRepoState(
                isInitialized = true,
                statusMessage = "Git error: ${e.localizedMessage ?: "Failed to read repository"}"
            )
        }
    }

    suspend fun initRepository(projectDir: File): Result<GitRepoState> = withContext(Dispatchers.IO) {
        runCatching {
            val ignoreFile = File(projectDir, ".gitignore")
            if (!ignoreFile.exists()) {
                ignoreFile.writeText(
                    """
                    |__pycache__/
                    |*.py[cod]
                    |venv/
                    |.venv/
                    |*.so
                    |.DS_Store
                    |
                    """.trimMargin()
                )
            }
            Git.init().setDirectory(projectDir).call().close()
            loadState(projectDir).copy(statusMessage = "Initialized Git repository")
        }
    }

    suspend fun cloneRepository(
        targetParentDir: File,
        remoteUrl: String,
        projectName: String,
        token: String
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = validateCloneUrl(remoteUrl, hasToken = token.isNotBlank())
            val rawName = projectName.trim()
                .ifBlank { cleanUrl.substringAfterLast('/').removeSuffix(".git") }
            val cleanName = rawName
                .replace(Regex("""[^a-zA-Z0-9_\-.]"""), "_")
                .replace(Regex("""\.{2,}"""), "_")
                .trim('_', '.')
                .ifBlank { "cloned_repo" }
            require(cleanName != "." && cleanName != "..") { "Invalid repository directory name" }
            targetParentDir.mkdirs()
            val parentCanon = targetParentDir.canonicalFile
            val dest = File(targetParentDir, cleanName)
            require(dest.canonicalFile.parentFile == parentCanon) { "Repository destination escaped workspaces root" }
            if (dest.exists()) dest.deleteRecursively()
            val cmd = Git.cloneRepository()
                .setURI(cleanUrl)
                .setDirectory(dest)
            if (token.isNotBlank()) {
                cmd.setCredentialsProvider(UsernamePasswordCredentialsProvider(token.trim(), ""))
            }
            cmd.call().close()
            dest
        }
    }

    suspend fun stageAndCommit(
        projectDir: File,
        message: String,
        authorName: String,
        authorEmail: String
    ): Result<GitRepoState> = withContext(Dispatchers.IO) {
        runCatching {
            require(message.isNotBlank()) { "Commit message cannot be empty" }
            Git.open(projectDir).use { git ->
                git.add().addFilepattern(".").call()
                git.add().setUpdate(true).addFilepattern(".").call()
                git.commit()
                    .setMessage(message.trim())
                    .setAuthor(authorName.ifBlank { "PySlate User" }, authorEmail.ifBlank { "dev@pyslate.local" })
                    .call()
            }
            loadState(projectDir).copy(statusMessage = "Committed changes")
        }
    }

    suspend fun pull(projectDir: File, token: String): Result<GitRepoState> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(projectDir).use { git ->
                val remoteUrl = git.repository.config.getString("remote", "origin", "url").orEmpty()
                if (remoteUrl.isNotBlank()) {
                    validateCloneUrl(remoteUrl, hasToken = token.isNotBlank())
                }
                val cmd = git.pull()
                if (token.isNotBlank() && isHttpsRemote(remoteUrl)) {
                    cmd.setCredentialsProvider(UsernamePasswordCredentialsProvider(token.trim(), ""))
                }
                cmd.call()
            }
            loadState(projectDir).copy(statusMessage = "Pulled latest changes")
        }
    }

    suspend fun push(projectDir: File, remoteUrl: String, token: String): Result<GitRepoState> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(projectDir).use { git ->
                val effectiveUrl = if (remoteUrl.isNotBlank()) {
                    val validated = validateCloneUrl(remoteUrl, hasToken = token.isNotBlank())
                    val cfg = git.repository.config
                    cfg.setString("remote", "origin", "url", validated)
                    cfg.save()
                    validated
                } else {
                    git.repository.config.getString("remote", "origin", "url").orEmpty().also { existing ->
                        if (existing.isNotBlank()) validateCloneUrl(existing, hasToken = token.isNotBlank())
                    }
                }
                val cmd = git.push()
                if (token.isNotBlank() && isHttpsRemote(effectiveUrl)) {
                    cmd.setCredentialsProvider(UsernamePasswordCredentialsProvider(token.trim(), ""))
                }
                cmd.call()
            }
            loadState(projectDir).copy(statusMessage = "Pushed commits to remote")
        }
    }

    companion object {
        fun isHttpsRemote(url: String): Boolean =
            url.trim().startsWith("https://", ignoreCase = true)

        fun validateCloneUrl(rawUrl: String, hasToken: Boolean): String {
            val trimmed = rawUrl.trim()
            require(trimmed.isNotBlank()) { "Repository URL cannot be empty" }
            val scheme = trimmed.substringBefore("://", "").lowercase(Locale.ROOT)
            if (scheme == "file" || trimmed.startsWith("/") || trimmed.startsWith("file:", ignoreCase = true)) {
                throw SecurityException("Local file:// Git remotes are not allowed")
            }
            if (scheme != "https" && scheme != "ssh" && scheme != "git") {
                throw SecurityException("Unsupported Git remote scheme. Use https:// for secure access.")
            }
            if (hasToken && scheme != "https") {
                throw SecurityException("Git access tokens may only be sent over https:// remotes")
            }
            return trimmed
        }

        fun stripUrlCredentials(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty() || !trimmed.contains("@")) return trimmed
            val schemeIdx = trimmed.indexOf("://")
            if (schemeIdx <= 0) return trimmed
            return runCatching {
                val uri = java.net.URI(trimmed)
                if (uri.rawUserInfo == null) trimmed
                else java.net.URI(
                    uri.scheme,
                    null,
                    uri.host,
                    uri.port,
                    uri.path,
                    uri.query,
                    uri.fragment
                ).toASCIIString()
            }.getOrElse {
                val prefix = trimmed.substring(0, schemeIdx + 3)
                val rest = trimmed.substring(schemeIdx + 3)
                val slashIdx = rest.indexOf('/')
                val authority = if (slashIdx >= 0) rest.substring(0, slashIdx) else rest
                val tail = if (slashIdx >= 0) rest.substring(slashIdx) else ""
                val atIdx = authority.lastIndexOf('@')
                if (atIdx >= 0) prefix + authority.substring(atIdx + 1) + tail else trimmed
            }
        }
    }

    private fun computeDiffLines(git: Git, relativePath: String): List<String> {
        return runCatching {
            val repo = git.repository
            val headId: ObjectId? = repo.resolve("HEAD^{tree}")
            val out = ByteArrayOutputStream()
            DiffFormatter(out).use { df ->
                df.setRepository(repo)
                val oldIter = CanonicalTreeParser()
                if (headId != null) {
                    repo.newObjectReader().use { reader ->
                        oldIter.reset(reader, RevWalk(repo).parseTree(headId))
                    }
                }
                val newIter = FileTreeIterator(repo)
                val entries = df.scan(oldIter, newIter).filter {
                    it.newPath == relativePath || it.oldPath == relativePath
                }
                entries.forEach { df.format(it) }
            }
            out.toString("UTF-8").lines().take(120)
        }.getOrDefault(emptyList())
    }
}
