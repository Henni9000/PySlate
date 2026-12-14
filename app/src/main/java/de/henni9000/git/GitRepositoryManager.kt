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

    private val dateFormatter = SimpleDateFormat("MMM d, HH:mm", Locale.US)

    suspend fun loadState(projectDir: File): GitRepoState = withContext(Dispatchers.IO) {
        val gitDir = File(projectDir, ".git")
        if (!gitDir.exists()) {
            return@withContext GitRepoState(isInitialized = false)
        }
        return@withContext runCatching {
            Git.open(projectDir).use { git ->
                val repo = git.repository
                val branch = repo.branch ?: "main"
                val remoteUrl = repo.config.getString("remote", "origin", "url") ?: ""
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
                            File(projectDir, p).readLines().take(60).map { "+$it" }
                        }.getOrDefault(emptyList())
                        changes.add(GitFileChange(p, GitChangeType.UNTRACKED, false, listOf("--- /dev/null", "+++ b/$p") + preview))
                    }
                }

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
            val cleanName = projectName.trim()
                .ifBlank { remoteUrl.substringAfterLast('/').removeSuffix(".git") }
                .replace(Regex("""[^a-zA-Z0-9_\-.]"""), "_")
                .ifBlank { "cloned_repo" }
            val dest = File(targetParentDir, cleanName)
            if (dest.exists()) dest.deleteRecursively()
            val cmd = Git.cloneRepository()
                .setURI(remoteUrl.trim())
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
                val cmd = git.pull()
                if (token.isNotBlank()) {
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
                if (remoteUrl.isNotBlank()) {
                    val cfg = git.repository.config
                    cfg.setString("remote", "origin", "url", remoteUrl.trim())
                    cfg.save()
                }
                val cmd = git.push()
                if (token.isNotBlank()) {
                    cmd.setCredentialsProvider(UsernamePasswordCredentialsProvider(token.trim(), ""))
                }
                cmd.call()
            }
            loadState(projectDir).copy(statusMessage = "Pushed commits to remote")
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
