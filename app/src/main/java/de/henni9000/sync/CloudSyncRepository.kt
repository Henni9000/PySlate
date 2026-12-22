package de.henni9000.sync

import android.content.Context
import de.henni9000.R
import de.henni9000.model.CloudProject
import de.henni9000.model.CloudProjectFile
import de.henni9000.model.CloudUserSettings
import de.henni9000.model.ConflictResolutionChoice
import de.henni9000.model.IdeSettings
import de.henni9000.model.SyncConflict
import de.henni9000.model.toFirestoreCreateMap
import de.henni9000.model.toFirestoreUpdateMap
import de.henni9000.git.GitRepositoryManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

data class SyncSummary(
    val syncedFiles: Int,
    val excludedFiles: Int,
    val conflicts: List<SyncConflict>
)

class CloudSyncRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Google Sign-In required before accessing Firestore sync.")
    }

    fun observeCloudProjects(): Flow<List<CloudProject>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/projects"
        emitAll(
            db.collection("users").document(uid).collection("projects")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudProject::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun pushSettings(settings: IdeSettings): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/settings/preferences"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("settings").document("preferences")
            docPath = docRef.path
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(settings.toFirestoreUpdateMap()).await()
            } else {
                docRef.set(settings.toFirestoreCreateMap(uid)).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun pullSettings(current: IdeSettings): Result<IdeSettings?> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/settings/preferences"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("settings").document("preferences")
            docPath = docRef.path
            val snap = docRef.get().await()
            if (!snap.exists()) return Result.success(null)
            val remote = snap.toObject(
                CloudUserSettings::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: return Result.success(null)
            Result.success(
                current.copy(
                    fontSizeSp = remote.fontSizeSp.toInt().coerceIn(10, 24),
                    tabWidth = remote.tabWidth.toInt().coerceIn(2, 8),
                    softWrap = remote.softWrap,
                    showLineNumbers = remote.showLineNumbers,
                    showIndentGuides = remote.showIndentGuides,
                    showWhitespace = remote.showWhitespace,
                    boldKeywords = remote.boldKeywords,
                    italicComments = remote.italicComments,
                    autoIndent = remote.autoIndent,
                    autoCloseBrackets = remote.autoCloseBrackets,
                    autoSaveEnabled = remote.autoSaveEnabled,
                    formatOnSave = remote.formatOnSave,
                    realTimeLinting = remote.realTimeLinting,
                    ligaturesEnabled = remote.ligaturesEnabled,
                    autoInstallMissingImports = remote.autoInstallMissingImports,
                    syntaxThemeId = remote.syntaxThemeId.ifBlank { current.syntaxThemeId },
                    customSyntaxSpec = remote.customSyntaxSpec,
                    accentColorHex = remote.accentColorHex.ifBlank { current.accentColorHex },
                    toolbarKeyIds = if (remote.toolbarKeyIds.isNotEmpty()) remote.toolbarKeyIds else current.toolbarKeyIds
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docPath)
            Result.failure(e)
        }
    }

    suspend fun syncProject(
        projectDir: File,
        gitRemoteUrl: String,
        pythonVersion: String
    ): Result<SyncSummary> = withContext(Dispatchers.IO) {
        val projectId = sanitizeId(projectDir.name)
        var activePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/projects/$projectId"
        try {
            val uid = requireUserId()
            val projectRef = db.collection("users").document(uid)
                .collection("projects").document(projectId)
            activePath = projectRef.path

            val safeRemoteUrl = GitRepositoryManager.stripUrlCredentials(gitRemoteUrl).take(300)
            val (eligibleFiles, excludedCount) = collectSyncableFiles(projectDir)
            val projectSnap = projectRef.get().await()
            if (projectSnap.exists()) {
                projectRef.update(
                    mapOf(
                        "name" to projectDir.name.take(80),
                        "pythonVersion" to pythonVersion.take(24),
                        "gitRemoteUrl" to safeRemoteUrl,
                        "fileCount" to eligibleFiles.size.toLong(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                projectRef.set(
                    mapOf(
                        "userId" to uid,
                        "name" to projectDir.name.take(80),
                        "pythonVersion" to pythonVersion.take(24),
                        "gitRemoteUrl" to safeRemoteUrl,
                        "fileCount" to eligibleFiles.size.toLong(),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            val filesCollection = projectRef.collection("files")
            activePath = filesCollection.path
            val remoteDocs = filesCollection.get().await()
                .toObjects(CloudProjectFile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .associateBy { it.relativePath }

            val conflicts = mutableListOf<SyncConflict>()
            var syncedCount = 0

            // Upload local changes & detect conflicts
            for (file in eligibleFiles) {
                if (file.length() > MAX_SYNC_FILE_BYTES) continue
                val rel = file.relativeTo(projectDir).path.replace('\\', '/')
                val content = file.readText()
                if (content.length > MAX_SYNC_FILE_CHARS) continue
                val localHash = sha256(content)
                val remote = remoteDocs[rel]
                val fileDocId = sanitizeId(rel)
                val fileDocRef = filesCollection.document(fileDocId)

                if (remote == null) {
                    fileDocRef.set(
                        mapOf(
                            "userId" to uid,
                            "projectId" to projectId,
                            "relativePath" to rel,
                            "content" to content,
                            "sha256Hash" to localHash,
                            "isManifest" to isManifestFile(file.name),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    syncedCount++
                } else if (remote.sha256Hash != localHash) {
                    val localMod = file.lastModified()
                    val remoteMod = remote.updatedAt?.toDate()?.time ?: 0L
                    if (remoteMod > localMod + 2000L && remote.content.isNotEmpty()) {
                        conflicts.add(
                            SyncConflict(
                                relativePath = rel,
                                localContent = content,
                                cloudContent = remote.content,
                                localHash = localHash,
                                cloudHash = remote.sha256Hash
                            )
                        )
                    } else {
                        fileDocRef.update(
                            mapOf(
                                "content" to content,
                                "sha256Hash" to localHash,
                                "isManifest" to isManifestFile(file.name),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                        syncedCount++
                    }
                } else {
                    syncedCount++
                }
            }

            // Pull cloud-only files down to local project
            val localRelPaths = eligibleFiles.map { it.relativeTo(projectDir).path.replace('\\', '/') }.toSet()
            val projectCanon = projectDir.canonicalPath
            for ((rel, remoteFile) in remoteDocs) {
                if (rel !in localRelPaths && remoteFile.relativePath.isNotBlank()) {
                    if (!isSafeSyncRelativePath(rel)) continue
                    if (remoteFile.content.length > MAX_SYNC_FILE_CHARS) continue
                    val target = File(projectDir, rel)
                    val targetCanon = runCatching { target.canonicalPath }.getOrNull() ?: continue
                    if (!targetCanon.startsWith(projectCanon + File.separator)) continue
                    target.parentFile?.mkdirs()
                    target.writeText(remoteFile.content)
                    syncedCount++
                }
            }

            Result.success(SyncSummary(syncedCount, excludedCount, conflicts))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, activePath)
            Result.failure(e)
        }
    }

    suspend fun resolveConflict(
        projectDir: File,
        conflict: SyncConflict,
        choice: ConflictResolutionChoice
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val projectId = sanitizeId(projectDir.name)
        val fileDocId = sanitizeId(conflict.relativePath)
        var activePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/projects/$projectId/files/$fileDocId"
        try {
            val uid = requireUserId()
            val fileRef = db.collection("users").document(uid)
                .collection("projects").document(projectId)
                .collection("files").document(fileDocId)
            activePath = fileRef.path

            if (!isSafeSyncRelativePath(conflict.relativePath)) {
                return@withContext Result.failure(SecurityException("Disallowed sync file path: ${conflict.relativePath}"))
            }
            val projectCanon = projectDir.canonicalPath
            val localFile = File(projectDir, conflict.relativePath)
            val localCanon = runCatching { localFile.canonicalPath }.getOrNull()
            if (localCanon == null || !localCanon.startsWith(projectCanon + File.separator)) {
                return@withContext Result.failure(SecurityException("Invalid conflict file path: ${conflict.relativePath}"))
            }
            when (choice) {
                ConflictResolutionChoice.KEEP_LOCAL -> {
                    fileRef.update(
                        mapOf(
                            "content" to conflict.localContent,
                            "sha256Hash" to conflict.localHash,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
                ConflictResolutionChoice.KEEP_CLOUD -> {
                    if (conflict.cloudContent.length > MAX_SYNC_FILE_CHARS) {
                        return@withContext Result.failure(IllegalArgumentException("Cloud file exceeds maximum sync size"))
                    }
                    localFile.parentFile?.mkdirs()
                    localFile.writeText(conflict.cloudContent)
                }
                ConflictResolutionChoice.KEEP_BOTH -> {
                    if (conflict.cloudContent.length > MAX_SYNC_FILE_CHARS) {
                        return@withContext Result.failure(IllegalArgumentException("Cloud file exceeds maximum sync size"))
                    }
                    localFile.parentFile?.mkdirs()
                    val conflictCopy = File(
                        localFile.parentFile,
                        "${localFile.nameWithoutExtension}_cloud_copy.${localFile.extension.ifBlank { "py" }}"
                    )
                    val copyCanon = runCatching { conflictCopy.canonicalPath }.getOrNull()
                    if (copyCanon == null || !copyCanon.startsWith(projectCanon + File.separator)) {
                        return@withContext Result.failure(SecurityException("Invalid conflict copy path"))
                    }
                    conflictCopy.writeText(conflict.cloudContent)
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, activePath)
            Result.failure(e)
        }
    }

    private fun collectSyncableFiles(projectDir: File): Pair<List<File>, Int> {
        val included = mutableListOf<File>()
        var excluded = 0
        projectDir.walkTopDown()
            .onEnter { dir ->
                val name = dir.name
                val skip = name == "venv" || name == ".venv" || name == "__pycache__" ||
                    name == ".git" || name == ".pytest_cache" || name == "build" || name == "dist"
                if (skip) excluded++
                !skip
            }
            .forEach { file ->
                if (file.isFile) {
                    if (included.size < MAX_SYNC_FILES && isSyncableExtension(file.name)) {
                        included.add(file)
                    } else {
                        excluded++
                    }
                }
            }
        return included to excluded
    }

    private fun isSyncableExtension(name: String): Boolean {
        val lower = name.lowercase()
        if (isSensitiveSyncFilename(lower)) return false
        if (lower.endsWith(".pyc") || lower.endsWith(".pyo") || lower.endsWith(".so") ||
            lower.endsWith(".whl") || lower.endsWith(".zip") || lower.endsWith(".tar.gz")
        ) return false
        return lower.endsWith(".py") || lower.endsWith(".pyi") || lower == "requirements.txt" ||
            lower == "pyproject.toml" || lower.endsWith(".json") || lower.endsWith(".yaml") ||
            lower.endsWith(".yml") || lower.endsWith(".md") || lower.endsWith(".txt") ||
            lower == ".gitignore"
    }

    private fun isManifestFile(name: String): Boolean {
        val lower = name.lowercase()
        return lower == "requirements.txt" || lower == "pyproject.toml"
    }

    private fun sanitizeId(raw: String): String =
        raw.replace(Regex("""[^a-zA-Z0-9_\-]"""), "_").take(120).ifBlank { "item" }

    private fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_SYNC_FILES = 5_000
        private const val MAX_SYNC_FILE_CHARS = 250_000
        private const val MAX_SYNC_FILE_BYTES = 512L * 1024L

        private val BLOCKED_SYNC_SEGMENTS = setOf(
            ".git", "venv", ".venv", "__pycache__", ".pytest_cache", "..", "."
        )
        private val EXCLUDED_SENSITIVE_FILENAMES = setOf(
            "google-services.json",
            "credentials.json",
            "service-account.json",
            ".env"
        )
        private val EXCLUDED_SENSITIVE_SUFFIXES = listOf(
            ".keystore", ".jks", ".pem", ".p12", ".pfx", ".key"
        )

        private fun isSensitiveSyncFilename(lowerName: String): Boolean {
            return lowerName in EXCLUDED_SENSITIVE_FILENAMES ||
                lowerName.startsWith(".env.") ||
                EXCLUDED_SENSITIVE_SUFFIXES.any { lowerName.endsWith(it) }
        }

        fun isSafeSyncRelativePath(rawPath: String): Boolean {
            val norm = rawPath.replace('\\', '/').trim()
            if (norm.isBlank() || norm.startsWith("/") || norm.contains('\u0000')) return false
            val segments = norm.split('/')
            if (segments.any { it.isBlank() || it in BLOCKED_SYNC_SEGMENTS }) return false
            val fileName = segments.last().lowercase()
            return !isSensitiveSyncFilename(fileName)
        }
    }
}
