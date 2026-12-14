package de.henni9000.workspace

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.Locale

enum class DeviceFileKind {
    IMAGE,
    TEXT,
    BINARY
}

data class QuickLocation(
    val id: String,
    val label: String,
    val path: String,
    val subtitle: String
)

data class DeviceFileEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val canRead: Boolean,
    val canWrite: Boolean,
    val kind: DeviceFileKind
)

class DeviceFileRepository(private val context: Context) {

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun quickLocations(workspacesRoot: File): List<QuickLocation> {
        val extRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        val extPath = extRoot?.absolutePath ?: "/storage/emulated/0"
        val downloads = File(extPath, "Download")
        val documents = File(extPath, "Documents")
        val list = mutableListOf<QuickLocation>()
        list.add(QuickLocation("storage", "Internal Storage", extPath, extPath))
        list.add(QuickLocation("downloads", "Downloads", downloads.absolutePath, "Shared downloads"))
        list.add(QuickLocation("documents", "Documents", documents.absolutePath, "Shared documents"))
        list.add(QuickLocation("workspaces", "PySlate Projects", workspacesRoot.absolutePath, "IDE local workspaces"))
        list.add(QuickLocation("app_files", "App Data", context.filesDir.absolutePath, "App runtime & venvs"))
        list.add(QuickLocation("root", "Filesystem Root", "/", "System & mount points"))
        return list
    }

    suspend fun listDirectory(
        dirPath: String,
        showHidden: Boolean = false,
        filterQuery: String = ""
    ): Result<List<DeviceFileEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val target = File(dirPath.ifBlank { "/" })
            if (!target.exists()) {
                throw IllegalStateException("Directory does not exist: $dirPath")
            }
            if (!target.isDirectory) {
                throw IllegalStateException("Not a directory: $dirPath")
            }
            if (!target.canRead()) {
                throw SecurityException("Permission denied or restricted directory: $dirPath")
            }
            val rawChildren = target.listFiles()
                ?: throw SecurityException(
                    if (dirPath.startsWith("/storage") && !hasAllFilesAccess()) {
                        "Storage access restricted. Grant 'All files access' or use SAF."
                    } else {
                        "Permission denied for $dirPath"
                    }
                )

            val query = filterQuery.trim().lowercase(Locale.ROOT)
            rawChildren
                .asSequence()
                .filter { file -> showHidden || !file.name.startsWith(".") }
                .filter { file -> query.isEmpty() || file.name.lowercase(Locale.ROOT).contains(query) }
                .mapNotNull { file ->
                    runCatching {
                        val isDir = file.isDirectory
                        val isRegular = file.isFile
                        DeviceFileEntry(
                            name = file.name,
                            path = file.absolutePath,
                            isDirectory = isDir,
                            sizeBytes = if (isRegular) file.length() else 0L,
                            lastModified = file.lastModified(),
                            canRead = file.canRead(),
                            canWrite = file.canWrite(),
                            kind = if (isDir) DeviceFileKind.TEXT else classifyFile(file)
                        )
                    }.getOrNull()
                }
                .distinctBy { it.path }
                .sortedWith(compareBy<DeviceFileEntry> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
                .toList()
        }
    }

    fun classifyFile(file: File): DeviceFileKind {
        val ext = file.extension.lowercase(Locale.ROOT)
        if (ext in IMAGE_EXTENSIONS) return DeviceFileKind.IMAGE
        if (ext in KNOWN_TEXT_EXTENSIONS || file.name.lowercase(Locale.ROOT) in KNOWN_TEXT_NAMES) {
            return DeviceFileKind.TEXT
        }
        if (ext in KNOWN_BINARY_EXTENSIONS) return DeviceFileKind.BINARY
        val isRegularFile = runCatching { file.exists() && file.isFile && file.canRead() }.getOrDefault(false)
        if (!isRegularFile) {
            return DeviceFileKind.BINARY
        }
        val len = runCatching { file.length() }.getOrDefault(0L)
        if (len <= 0L) {
            return DeviceFileKind.TEXT
        }
        return runCatching {
            val sampleSize = len.coerceAtMost(2048L).toInt()
            val buf = ByteArray(sampleSize)
            val read = FileInputStream(file).use { it.read(buf) }
            if (read <= 0) return@runCatching DeviceFileKind.TEXT
            var binaryBytes = 0
            for (i in 0 until read) {
                val b = buf[i].toInt() and 0xFF
                if (b == 0) return@runCatching DeviceFileKind.BINARY
                if (b < 0x09 || (b in 0x0E..0x1F && b != 0x1B)) {
                    binaryBytes++
                }
            }
            if (binaryBytes > read * 0.15) DeviceFileKind.BINARY else DeviceFileKind.TEXT
        }.getOrDefault(DeviceFileKind.BINARY)
    }

    suspend fun readTextPreview(file: File, maxBytes: Int = 512 * 1024): Result<Pair<String, Boolean>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!file.exists() || !file.isFile) {
                    throw IllegalStateException("Not a readable regular file: ${file.name}")
                }
                if (!file.canRead()) {
                    throw SecurityException("Permission denied: ${file.name}")
                }
                val totalLen = file.length()
                val truncated = totalLen > maxBytes
                val toRead = totalLen.coerceAtMost(maxBytes.toLong()).toInt()
                if (toRead <= 0) return@runCatching "" to false
                val buf = ByteArray(toRead)
                val actual = FileInputStream(file).use { stream ->
                    var offset = 0
                    while (offset < toRead) {
                        val n = stream.read(buf, offset, toRead - offset)
                        if (n <= 0) break
                        offset += n
                    }
                    offset
                }
                val text = String(buf, 0, actual, Charsets.UTF_8)
                text to truncated
            }
        }

    suspend fun readHexDump(file: File, maxBytes: Int = 2048): String = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists() || !file.isFile || !file.canRead()) {
                return@runCatching "<unreadable or special device file>"
            }
            val toRead = file.length().coerceAtMost(maxBytes.toLong()).toInt()
            if (toRead <= 0) return@runCatching "<empty file>"
            val buf = ByteArray(toRead)
            val actual = FileInputStream(file).use { it.read(buf) }
            if (actual <= 0) return@runCatching "<unreadable or empty>"
            buildString {
                var offset = 0
                while (offset < actual) {
                    append(String.format(Locale.US, "%08X  ", offset))
                    val rowLen = (actual - offset).coerceAtMost(16)
                    for (i in 0 until 16) {
                        if (i < rowLen) {
                            append(String.format(Locale.US, "%02X ", buf[offset + i].toInt() and 0xFF))
                        } else {
                            append("   ")
                        }
                        if (i == 7) append(" ")
                    }
                    append(" |")
                    for (i in 0 until rowLen) {
                        val c = buf[offset + i].toInt() and 0xFF
                        append(if (c in 0x20..0x7E) c.toChar() else '.')
                    }
                    append("|\n")
                    offset += 16
                }
                if (file.length() > actual) {
                    append("\n... showing first $actual of ${file.length()} bytes")
                }
            }
        }.getOrElse { e -> "Unable to inspect file: ${e.message ?: "permission denied"}" }
    }

    fun getUriForFile(file: File): Uri {
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun guessMimeType(file: File): String {
        val ext = file.extension.lowercase(Locale.ROOT)
        if (ext == "py" || ext == "pyw" || ext == "pyi") return "text/x-python"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if (classifyFile(file) == DeviceFileKind.TEXT) "text/plain" else "*/*"
    }

    fun createExternalOpenIntent(file: File): Intent {
        val uri = getUriForFile(file)
        val mime = guessMimeType(file)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(viewIntent, "Open ${file.name}")
    }

    companion object {
        private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif")
        private val KNOWN_BINARY_EXTENSIONS = setOf(
            "so", "apk", "aab", "dex", "jar", "zip", "tar", "gz", "xz", "7z", "whl",
            "pdf", "mp3", "mp4", "mkv", "wav", "ogg", "ttf", "otf", "woff", "woff2",
            "pyc", "db", "sqlite", "bin", "exe", "o"
        )
        private val KNOWN_TEXT_EXTENSIONS = setOf(
            "py", "pyw", "pyi", "txt", "md", "markdown", "json", "yaml", "yml", "toml",
            "ini", "cfg", "conf", "env", "csv", "tsv", "xml", "html", "htm", "css",
            "js", "ts", "jsx", "tsx", "kt", "kts", "java", "c", "h", "cpp", "hpp",
            "rs", "go", "sh", "bash", "zsh", "sql", "log", "properties", "gradle", "rst"
        )
        private val KNOWN_TEXT_NAMES = setOf(
            "makefile", "dockerfile", "readme", "license", ".gitignore", ".env",
            "requirements.txt", "pyproject.toml", "procfile", "hosts"
        )
    }
}
