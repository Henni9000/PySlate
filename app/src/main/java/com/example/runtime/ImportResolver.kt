package com.example.runtime

import com.example.model.InstalledPackage
import com.example.model.MissingImportInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

object ImportResolver {

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private val wheelDownloadClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    val STDLIB_MODULES: Set<String> = setOf(
        "abc", "android", "argparse", "array", "ast", "asyncio", "base64", "bisect", "builtins",
        "calendar", "cmath", "collections", "contextlib", "copy", "csv", "ctypes",
        "dataclasses", "datetime", "decimal", "difflib", "enum", "errno", "fnmatch",
        "fractions", "functools", "gc", "getopt", "getpass", "glob", "gzip", "hashlib",
        "heapq", "hmac", "html", "http", "importlib", "inspect", "io", "ipaddress",
        "itertools", "json", "keyword", "linecache", "locale", "logging", "math",
        "mimetypes", "multiprocessing", "numbers", "operator", "os", "pathlib",
        "pickle", "platform", "pprint", "queue", "random", "re", "secrets", "shutil",
        "signal", "socket", "sqlite3", "ssl", "statistics", "string", "struct",
        "subprocess", "sys", "tempfile", "textwrap", "threading", "time", "timeit",
        "traceback", "types", "typing", "unicodedata", "unittest", "urllib", "uuid",
        "venv", "warnings", "weakref", "xml", "zipfile", "zlib"
    )

    // GUI, imaging & Android integration modules bundled directly into PySlate's runtime
    val BUILTIN_RUNTIME_MODULES: Set<String> = setOf("pygame", "PIL", "android")

    // Handles common import-to-PyPI package name mismatches
    val IMPORT_TO_PYPI_MAP: Map<String, String> = mapOf(
        "cv2" to "opencv-python",
        "PIL" to "Pillow",
        "yaml" to "PyYAML",
        "bs4" to "beautifulsoup4",
        "sklearn" to "scikit-learn",
        "dotenv" to "python-dotenv",
        "Crypto" to "pycryptodome",
        "Cryptodome" to "pycryptodomex",
        "serial" to "pyserial",
        "usb" to "pyusb",
        "fitz" to "PyMuPDF",
        "dateutil" to "python-dateutil",
        "jwt" to "PyJWT",
        "dns" to "dnspython",
        "telegram" to "python-telegram-bot",
        "discord" to "discord.py",
        "wx" to "wxPython",
        "gi" to "PyGObject",
        "magic" to "python-magic",
        "OpenSSL" to "pyOpenSSL"
    )

    // Native C-extension libraries requiring prebuilt Android ARM64 wheels
    val NATIVE_EXTENSION_PACKAGES: Set<String> = setOf(
        "numpy", "pandas", "scipy", "opencv-python", "Pillow", "scikit-learn",
        "torch", "tensorflow", "lxml", "cryptography", "pycryptodome", "PyMuPDF"
    )

    fun extractTopLevelImports(source: String): List<String> {
        val imports = linkedSetOf<String>()
        val importStmt = Regex("""(?m)^\s*import\s+([a-zA-Z0-9_.,\s]+?)(?:#.*)?$""")
        val fromStmt = Regex("""(?m)^\s*from\s+([a-zA-Z_][a-zA-Z0-9_.]*)\s+import\b""")

        importStmt.findAll(source).forEach { match ->
            match.groupValues[1].split(',').forEach { segment ->
                val mod = segment.trim().split(Regex("""\s+as\s+"""))[0].trim().substringBefore('.')
                if (mod.isNotBlank()) imports.add(mod)
            }
        }
        fromStmt.findAll(source).forEach { match ->
            val mod = match.groupValues[1].trim().substringBefore('.')
            if (mod.isNotBlank() && !mod.startsWith(".")) imports.add(mod)
        }
        return imports.toList()
    }

    suspend fun findMissingImports(
        source: String,
        projectDir: File?,
        installedPackages: List<InstalledPackage>
    ): List<MissingImportInfo> = withContext(Dispatchers.IO) {
        val localModuleNames = projectDir?.listFiles()
            ?.map { it.nameWithoutExtension }
            ?.toSet() ?: emptySet()
        val installedNames = installedPackages.map { it.name.lowercase() }.toSet()

        val candidates = extractTopLevelImports(source).filter { mod ->
            val pypi = (IMPORT_TO_PYPI_MAP[mod] ?: mod).lowercase()
            !STDLIB_MODULES.contains(mod) &&
                !BUILTIN_RUNTIME_MODULES.contains(mod) &&
                !localModuleNames.contains(mod) &&
                !installedNames.contains(mod.lowercase()) &&
                !installedNames.contains(pypi)
        }

        if (candidates.isEmpty()) return@withContext emptyList()

        coroutineScope {
            candidates.map { mod ->
                async {
                    val pypiName = IMPORT_TO_PYPI_MAP[mod] ?: mod
                    val meta = fetchPypiMetadata(pypiName)
                    val isNative = NATIVE_EXTENSION_PACKAGES.any { it.equals(pypiName, ignoreCase = true) }
                    val isPure = meta?.second ?: !isNative
                    val note = when {
                        isNative -> "Requires pre-compiled Android ARM64 wheel ($pypiName)"
                        meta != null -> if (isPure) "Pure-Python wheel (py3-none-any)" else "Contains platform wheels"
                        else -> "Resolved via alias map ($mod -> $pypiName)"
                    }
                    MissingImportInfo(
                        importName = mod,
                        pypiPackage = pypiName,
                        latestVersion = meta?.first,
                        isPurePython = isPure,
                        arm64Ready = true,
                        note = note
                    )
                }
            }.awaitAll()
        }
    }

    suspend fun fetchPypiPackageDetails(
        packageName: String,
        sitePackagesDir: File? = null
    ): InstalledPackage? = withContext(Dispatchers.IO) {
        val clean = packageName.trim()
        if (clean.isBlank()) return@withContext null
        val url = "https://pypi.org/pypi/$clean/json"
        return@withContext runCatching {
            val req = Request.Builder().url(url).build()
            val parsedPkg = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                val json = JSONObject(body)
                val info = json.getJSONObject("info")
                val version = info.optString("version", "1.0.0")
                val summary = info.optString("summary", "Python package from PyPI").take(140)
                val urls = json.optJSONArray("urls")
                var purePython = !NATIVE_EXTENSION_PACKAGES.any { it.equals(clean, ignoreCase = true) }
                var pureWheelUrl: String? = null
                if (urls != null) {
                    for (i in 0 until urls.length()) {
                        val obj = urls.getJSONObject(i)
                        val fileName = obj.optString("filename", "")
                        if (fileName.endsWith("py3-none-any.whl") || fileName.contains("none-any.whl")) {
                            purePython = true
                            pureWheelUrl = obj.optString("url", "").takeIf { it.startsWith("https://") }
                            break
                        }
                    }
                }
                Triple(
                    InstalledPackage(
                        name = info.optString("name", clean),
                        version = version,
                        summary = summary,
                        isPurePython = purePython,
                        arm64WheelSupported = true
                    ),
                    pureWheelUrl,
                    purePython
                )
            } ?: return@runCatching null

            val (pkgInfo, wheelUrl, _) = parsedPkg
            if (sitePackagesDir != null && !wheelUrl.isNullOrBlank()) {
                runCatching {
                    sitePackagesDir.mkdirs()
                    downloadAndExtractWheel(wheelUrl, sitePackagesDir)
                }
            }
            pkgInfo
        }.getOrNull()
    }

    /**
     * Safely downloads a pure-Python `.whl` zip and extracts only pure `.py`/package files
     * into [targetDir] using strict Zip-Slip canonical path validation. Native binary
     * code extensions (.so/.dex/.jar/.dll/.pyd) are skipped for Google Play compliance.
     */
    internal fun extractPurePythonWheelStream(zipStream: java.io.InputStream, targetDir: File): Int {
        targetDir.mkdirs()
        val rootCanonical = targetDir.canonicalPath
        val allowedExtensions = setOf("py", "pyi", "txt", "json", "csv", "yaml", "yml", "md")
        var extractedCount = 0
        ZipInputStream(zipStream.buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val entryName = entry.name.replace('\\', '/')
                val topDir = entryName.substringBefore('/')
                val ext = entryName.substringAfterLast('.', "").lowercase()
                val shouldSkip = entry.isDirectory ||
                    entryName.isBlank() ||
                    entryName.startsWith("/") ||
                    entryName.contains("..") ||
                    topDir.endsWith(".dist-info") ||
                    topDir.endsWith(".data") ||
                    entryName.contains("__pycache__") ||
                    ext !in allowedExtensions
                if (!shouldSkip) {
                    val outFile = File(targetDir, entryName)
                    val outCanonical = outFile.canonicalPath
                    if (outCanonical.startsWith(rootCanonical + File.separator)) {
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { out -> zis.copyTo(out) }
                        extractedCount++
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return extractedCount
    }

    private fun downloadAndExtractWheel(wheelUrl: String, sitePackagesDir: File) {
        val req = Request.Builder().url(wheelUrl).build()
        wheelDownloadClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return
            val stream = resp.body?.byteStream() ?: return
            extractPurePythonWheelStream(stream, sitePackagesDir)
        }
    }

    private fun fetchPypiMetadata(packageName: String): Pair<String, Boolean>? {
        return runCatching {
            val req = Request.Builder().url("https://pypi.org/pypi/$packageName/json").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                val json = JSONObject(body)
                val version = json.getJSONObject("info").optString("version", "latest")
                val urls = json.optJSONArray("urls")
                var isPure = false
                if (urls != null) {
                    for (i in 0 until urls.length()) {
                        if (urls.getJSONObject(i).optString("filename", "").contains("none-any.whl")) {
                            isPure = true
                            break
                        }
                    }
                }
                version to isPure
            }
        }.getOrNull()
    }
}
