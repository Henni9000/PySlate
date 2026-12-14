package de.henni9000.checkpoint

import android.content.Context
import de.henni9000.model.CheckpointScope
import de.henni9000.model.CodeCheckpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class CodeCheckpointManager(private val context: Context) {

    private val checkpointsRoot: File = File(context.filesDir, "checkpoints").apply { mkdirs() }

    private fun getProjectDir(projectName: String): File {
        val safeName = projectName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "default" }
        return File(checkpointsRoot, safeName).apply { mkdirs() }
    }

    private fun getIndexFile(projectName: String): File =
        File(getProjectDir(projectName), "checkpoints_index.json")

    private fun computeHash(content: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(content.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }

    suspend fun listCheckpoints(projectName: String): List<CodeCheckpoint> = withContext(Dispatchers.IO) {
        val indexFile = getIndexFile(projectName)
        if (!indexFile.isFile) return@withContext emptyList()
        runCatching {
            val jsonStr = indexFile.readText()
            val array = JSONArray(jsonStr)
            val list = mutableListOf<CodeCheckpoint>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val snapshotsMap = mutableMapOf<String, String>()
                val snapsObj = obj.optJSONObject("fileSnapshots")
                if (snapsObj != null) {
                    val keys = snapsObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        snapshotsMap[k] = snapsObj.optString(k, "")
                    }
                }
                list.add(
                    CodeCheckpoint(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        label = obj.optString("label", "Checkpoint"),
                        timestampEpoch = obj.optLong("timestampEpoch", System.currentTimeMillis()),
                        scope = if (obj.optString("scope") == "PROJECT") CheckpointScope.PROJECT else CheckpointScope.FILE,
                        targetRelativePath = obj.optString("targetRelativePath").takeIf { it.isNotBlank() },
                        isManual = obj.optBoolean("isManual", false),
                        fileSnapshots = snapshotsMap,
                        changeSummary = obj.optString("changeSummary", "")
                    )
                )
            }
            list.sortedByDescending { it.timestampEpoch }
        }.getOrDefault(emptyList())
    }

    suspend fun saveCheckpoint(
        projectName: String,
        label: String,
        scope: CheckpointScope,
        targetRelativePath: String?,
        isManual: Boolean,
        fileSnapshots: Map<String, String>,
        maxPerFile: Int = 40
    ): CodeCheckpoint = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString().take(12)
        val now = System.currentTimeMillis()
        val timeLabel = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(now))
        val finalLabel = if (label.isBlank()) {
            if (scope == CheckpointScope.FILE && targetRelativePath != null) {
                "${if (isManual) "Checkpoint" else "Auto"}: ${targetRelativePath.substringAfterLast('/')} ($timeLabel)"
            } else {
                "Project snapshot ($timeLabel)"
            }
        } else label

        val totalLines = fileSnapshots.values.sumOf { it.lines().size }
        val summary = if (scope == CheckpointScope.FILE) {
            "${targetRelativePath?.substringAfterLast('/') ?: "file"} · $totalLines lines"
        } else {
            "${fileSnapshots.size} files · $totalLines total lines"
        }

        val newCp = CodeCheckpoint(
            id = id,
            label = finalLabel,
            timestampEpoch = now,
            scope = scope,
            targetRelativePath = targetRelativePath,
            isManual = isManual,
            fileSnapshots = fileSnapshots,
            changeSummary = summary
        )

        val existing = listCheckpoints(projectName).toMutableList()

        // Deduplication: if an automatic checkpoint for the same file has the exact same content hash, don't duplicate
        if (!isManual && targetRelativePath != null) {
            val lastSameFile = existing.firstOrNull { it.targetRelativePath == targetRelativePath }
            if (lastSameFile != null) {
                val lastHash = computeHash(lastSameFile.fileSnapshots[targetRelativePath].orEmpty())
                val newHash = computeHash(fileSnapshots[targetRelativePath].orEmpty())
                if (lastHash == newHash) {
                    return@withContext lastSameFile
                }
            }
        }

        existing.add(0, newCp)

        // Prune automatic checkpoints if exceeding limit per file
        val manualList = existing.filter { it.isManual }
        val autoList = existing.filterNot { it.isManual }
        val prunedAuto = autoList.take(maxPerFile.coerceIn(10, 100))
        val combined = (manualList + prunedAuto).sortedByDescending { it.timestampEpoch }

        saveIndex(projectName, combined)
        newCp
    }

    private fun saveIndex(projectName: String, checkpoints: List<CodeCheckpoint>) {
        val array = JSONArray()
        checkpoints.forEach { cp ->
            val obj = JSONObject()
            obj.put("id", cp.id)
            obj.put("label", cp.label)
            obj.put("timestampEpoch", cp.timestampEpoch)
            obj.put("scope", cp.scope.name)
            obj.put("targetRelativePath", cp.targetRelativePath ?: "")
            obj.put("isManual", cp.isManual)
            obj.put("changeSummary", cp.changeSummary)
            val snapsObj = JSONObject()
            cp.fileSnapshots.forEach { (k, v) -> snapsObj.put(k, v) }
            obj.put("fileSnapshots", snapsObj)
            array.put(obj)
        }
        val file = getIndexFile(projectName)
        file.writeText(array.toString(2))
    }

    suspend fun createCheckpoint(
        projectName: String,
        label: String,
        notes: String = "",
        scope: CheckpointScope = CheckpointScope.FILE,
        targetFileRelativePath: String?,
        fileContent: String,
        isManual: Boolean = false,
        maxRetention: Int = 40
    ): CodeCheckpoint {
        val key = targetFileRelativePath ?: "file.py"
        val snapshots = mapOf(key to fileContent)
        val cp = saveCheckpoint(
            projectName = projectName,
            label = label,
            scope = scope,
            targetRelativePath = targetFileRelativePath,
            isManual = isManual,
            fileSnapshots = snapshots,
            maxPerFile = maxRetention
        )
        return if (notes.isNotBlank()) cp.copy(changeSummary = "${cp.changeSummary} · $notes") else cp
    }

    suspend fun getSnapshotContent(projectName: String, checkpointId: String): String? {
        val cp = listCheckpoints(projectName).firstOrNull { it.id == checkpointId } ?: return null
        val target = cp.targetRelativePath
        return if (target != null) {
            cp.fileSnapshots[target] ?: cp.fileSnapshots.values.firstOrNull()
        } else {
            cp.fileSnapshots.values.firstOrNull()
        }
    }

    suspend fun deleteCheckpoint(projectName: String, checkpointId: String) = withContext(Dispatchers.IO) {
        val list = listCheckpoints(projectName).filterNot { it.id == checkpointId }
        saveIndex(projectName, list)
    }

    suspend fun clearAutomaticCheckpoints(projectName: String) = withContext(Dispatchers.IO) {
        val list = listCheckpoints(projectName).filter { it.isManual }
        saveIndex(projectName, list)
    }

    /**
     * Computes a unified line-by-line diff between original (checkpoint) and current content.
     */
    fun computeDiff(original: String, current: String): List<DiffLine> {
        val origLines = original.lines()
        val currLines = current.lines()
        val out = mutableListOf<DiffLine>()

        val max = maxOf(origLines.size, currLines.size)
        var i = 0
        var j = 0
        while (i < origLines.size || j < currLines.size) {
            val oLine = origLines.getOrNull(i)
            val cLine = currLines.getOrNull(j)
            when {
                oLine == cLine && oLine != null -> {
                    out.add(DiffLine(type = DiffType.SAME, text = "  $oLine", lineIndex = j + 1))
                    i++
                    j++
                }
                oLine != null && (cLine == null || !currLines.subList(j, currLines.size).contains(oLine)) -> {
                    out.add(DiffLine(type = DiffType.DELETED, text = "- $oLine", lineIndex = i + 1))
                    i++
                }
                cLine != null -> {
                    out.add(DiffLine(type = DiffType.ADDED, text = "+ $cLine", lineIndex = j + 1))
                    j++
                }
                else -> break
            }
            if (out.size > 800) break
        }
        return out
    }
}

enum class DiffType { SAME, ADDED, DELETED }
data class DiffLine(val type: DiffType, val text: String, val lineIndex: Int)
