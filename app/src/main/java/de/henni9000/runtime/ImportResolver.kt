package de.henni9000.runtime

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import de.henni9000.model.CompatibilityWarningKind
import de.henni9000.model.InstalledPackage
import de.henni9000.model.MissingImportInfo
import de.henni9000.model.PackageCompatibilityWarning
import de.henni9000.model.PackageReleaseItem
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
        .followSslRedirects(false)
        .build()

    private val wheelDownloadClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()

    private const val MAX_WHEEL_ENTRIES = 4_000
    private const val MAX_WHEEL_SINGLE_FILE_BYTES = 16L * 1024L * 1024L
    private const val MAX_WHEEL_TOTAL_BYTES = 64L * 1024L * 1024L
    private val PYPI_NAME_REGEX = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]*$")
    private val PYPI_VERSION_REGEX = Regex("^[a-zA-Z0-9][a-zA-Z0-9._+!-]*$")

    fun isValidPypiName(name: String): Boolean {
        val clean = name.trim()
        return clean.isNotEmpty() &&
            clean.length <= 128 &&
            !clean.contains("..") &&
            PYPI_NAME_REGEX.matches(clean)
    }

    fun isValidPypiVersion(version: String): Boolean {
        val clean = version.trim()
        return clean.isNotEmpty() &&
            clean.length <= 64 &&
            !clean.contains("..") &&
            PYPI_VERSION_REGEX.matches(clean)
    }

    val STDLIB_MODULES: Set<String> = setOf(
        "__future__", "abc", "android", "argparse", "array", "ast", "asyncio", "base64",
        "binascii", "bisect", "builtins", "calendar", "cmath", "collections", "colorsys",
        "configparser", "contextlib", "contextvars", "copy", "copyreg", "csv", "ctypes",
        "dataclasses", "datetime", "decimal", "difflib", "email", "enum", "errno", "filecmp",
        "fnmatch", "fractions", "functools", "gc", "getopt", "getpass", "glob", "graphlib",
        "gzip", "hashlib", "heapq", "hmac", "html", "http", "importlib", "inspect", "io",
        "ipaddress", "itertools", "json", "keyword", "linecache", "locale", "logging", "math",
        "mimetypes", "multiprocessing", "ntpath", "numbers", "operator", "os", "pathlib",
        "pickle", "platform", "plistlib", "posixpath", "pprint", "queue", "quopri", "random",
        "re", "reprlib", "sched", "secrets", "shlex", "shutil", "signal", "socket", "sqlite3",
        "ssl", "stat", "statistics", "string", "struct", "subprocess", "sys", "tarfile",
        "tempfile", "textwrap", "threading", "time", "timeit", "tkinter", "token", "tokenize",
        "tomllib", "traceback", "turtle", "types", "typing", "unicodedata", "unittest",
        "urllib", "uuid", "venv", "warnings", "weakref", "xml", "zipfile", "zlib", "zoneinfo"
    )

    // GUI, imaging & plotting modules bundled directly into PySlate's runtime
    val BUILTIN_RUNTIME_MODULES: Set<String> = setOf("pygame", "PIL", "matplotlib", "android", "turtle", "tkinter")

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
        val logicalLines = runCatching { PyLexer.splitLogicalLines(source) }.getOrNull() ?: return emptyList()
        for (line in logicalLines) {
            val allTokens = line.tokens
            if (allTokens.isEmpty()) continue
            var start = 0
            while (start < allTokens.size) {
                var end = start
                while (end < allTokens.size && !(allTokens[end].type == PyTokenType.SYMBOL && allTokens[end].text == ";")) {
                    end++
                }
                val tokens = allTokens.subList(start, end)
                start = end + 1
                if (tokens.isEmpty()) continue
                val first = tokens[0]
                if (first.type != PyTokenType.IDENT) continue
                when (first.text) {
                    "import" -> {
                        var i = 1
                        while (i < tokens.size) {
                            val pathParts = mutableListOf<String>()
                            while (i < tokens.size && tokens[i].type == PyTokenType.IDENT) {
                                pathParts.add(tokens[i].text)
                                i++
                                if (i < tokens.size && tokens[i].type == PyTokenType.SYMBOL && tokens[i].text == ".") {
                                    i++
                                } else {
                                    break
                                }
                            }
                            if (pathParts.isNotEmpty() && pathParts[0].isNotBlank()) {
                                imports.add(pathParts[0])
                            }
                            // Skip optional "as alias"
                            if (i < tokens.size && tokens[i].type == PyTokenType.IDENT && tokens[i].text == "as") {
                                i += 2
                            }
                            if (i < tokens.size && tokens[i].type == PyTokenType.SYMBOL && tokens[i].text == ",") {
                                i++
                            } else {
                                break
                            }
                        }
                    }
                    "from" -> {
                        val i = 1
                        if (i < tokens.size && tokens[i].type == PyTokenType.SYMBOL && tokens[i].text == ".") continue
                        if (i < tokens.size && tokens[i].type == PyTokenType.IDENT && tokens[i].text == "...") continue
                        if (i < tokens.size && tokens[i].type == PyTokenType.IDENT) {
                            val topMod = tokens[i].text
                            if (topMod.isNotBlank()) {
                                var j = i + 1
                                while (j + 1 < tokens.size && tokens[j].type == PyTokenType.SYMBOL && tokens[j].text == "." && tokens[j + 1].type == PyTokenType.IDENT) {
                                    j += 2
                                }
                                if (j < tokens.size && tokens[j].type == PyTokenType.IDENT && tokens[j].text == "import") {
                                    imports.add(topMod)
                                }
                            }
                        }
                    }
                }
            }
        }
        return imports.toList()
    }

    suspend fun findMissingImports(
        source: String,
        projectDir: File?,
        installedPackages: List<InstalledPackage>
    ): List<MissingImportInfo> = withContext(Dispatchers.IO) {
        val localModuleNames = projectDir?.listFiles()
            ?.filter { it.isDirectory || it.extension == "py" }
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
        if (!isValidPypiName(clean)) return@withContext null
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
        var totalEntries = 0
        var totalBytes = 0L
        val buf = ByteArray(8192)
        ZipInputStream(zipStream.buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (++totalEntries > MAX_WHEEL_ENTRIES) {
                    throw SecurityException("Wheel exceeds maximum entry count ($MAX_WHEEL_ENTRIES)")
                }
                val entryName = entry.name.replace('\\', '/')
                val topDir = entryName.substringBefore('/')
                val ext = entryName.substringAfterLast('.', "").lowercase()
                val shouldSkip = entry.isDirectory ||
                    entryName.isBlank() ||
                    entryName.startsWith("/") ||
                    entryName.split('/').any { it == ".." } ||
                    topDir.endsWith(".dist-info") ||
                    topDir.endsWith(".data") ||
                    entryName.contains("__pycache__") ||
                    ext !in allowedExtensions
                if (!shouldSkip) {
                    val outFile = File(targetDir, entryName)
                    val outCanonical = outFile.canonicalPath
                    if (outCanonical.startsWith(rootCanonical + File.separator)) {
                        outFile.parentFile?.mkdirs()
                        var singleBytes = 0L
                        outFile.outputStream().use { out ->
                            while (true) {
                                val read = zis.read(buf)
                                if (read <= 0) break
                                singleBytes += read
                                totalBytes += read
                                if (singleBytes > MAX_WHEEL_SINGLE_FILE_BYTES || totalBytes > MAX_WHEEL_TOTAL_BYTES) {
                                    throw SecurityException("Wheel exceeds maximum extracted size limit")
                                }
                                out.write(buf, 0, read)
                            }
                        }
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
        if (!wheelUrl.startsWith("https://", ignoreCase = true)) return
        val req = Request.Builder().url(wheelUrl).build()
        wheelDownloadClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return
            val stream = resp.body?.byteStream() ?: return
            extractPurePythonWheelStream(stream, sitePackagesDir)
        }
    }

    fun checkConnectivity(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
    }

    suspend fun fetchPackageReleases(packageName: String): List<PackageReleaseItem> = withContext(Dispatchers.IO) {
        val clean = packageName.trim()
        if (!isValidPypiName(clean)) return@withContext emptyList()
        val url = "https://pypi.org/pypi/$clean/json"
        return@withContext runCatching {
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList<PackageReleaseItem>()
                val body = resp.body?.string() ?: return@use emptyList()
                val json = JSONObject(body)
                val releasesObj = json.optJSONObject("releases") ?: return@use emptyList()
                val list = mutableListOf<PackageReleaseItem>()
                val keys = releasesObj.keys()
                while (keys.hasNext()) {
                    val ver = keys.next()
                    val filesArr = releasesObj.optJSONArray(ver)
                    var hasPure = false
                    var hasArm64 = false
                    var hasAnyWheel = false
                    var allYanked = filesArr != null && filesArr.length() > 0
                    var reqPy: String? = null
                    var uploadDate = ""
                    if (filesArr != null) {
                        for (i in 0 until filesArr.length()) {
                            val f = filesArr.getJSONObject(i)
                            val fname = f.optString("filename", "")
                            if (fname.endsWith(".whl")) {
                                hasAnyWheel = true
                            }
                            if (fname.contains("none-any.whl")) {
                                hasPure = true
                            }
                            if (fname.contains("aarch64") || fname.contains("arm64") || fname.contains("linux")) {
                                hasArm64 = true
                            }
                            if (reqPy == null) {
                                reqPy = f.optString("requires_python", "").takeIf { it.isNotBlank() }
                            }
                            if (!f.optBoolean("yanked", false)) {
                                allYanked = false
                            }
                            if (uploadDate.isEmpty()) {
                                uploadDate = f.optString("upload_time", "").take(10)
                            }
                        }
                    }
                    val isPre = ver.contains("a") || ver.contains("b") || ver.contains("rc") || ver.contains("dev")
                    list.add(
                        PackageReleaseItem(
                            version = ver,
                            isPurePython = hasPure,
                            hasArm64Wheel = hasArm64,
                            requiresPython = reqPy,
                            uploadDate = uploadDate,
                            isPreRelease = isPre,
                            hasWheel = hasAnyWheel || hasPure || hasArm64,
                            yanked = allYanked
                        )
                    )
                }
                list.sortedWith(VersionComparator.reversed())
            }
        }.getOrDefault(emptyList())
    }

    suspend fun analyzePackageCompatibility(
        context: Context,
        packageName: String,
        version: String,
        installedPackages: List<InstalledPackage>
    ): List<PackageCompatibilityWarning> = withContext(Dispatchers.IO) {
        val warnings = mutableListOf<PackageCompatibilityWarning>()
        if (!checkConnectivity(context)) {
            warnings.add(
                PackageCompatibilityWarning(
                    kind = CompatibilityWarningKind.OFFLINE,
                    title = "Offline Mode",
                    description = "No internet connection detected. PyPI downloads are blocked until reconnected."
                )
            )
            return@withContext warnings
        }

        val isNative = NATIVE_EXTENSION_PACKAGES.any { it.equals(packageName, ignoreCase = true) }
        if (isNative) {
            warnings.add(
                PackageCompatibilityWarning(
                    kind = CompatibilityWarningKind.NATIVE_BINARY_REQUIRED,
                    title = "Native C-Extension",
                    description = "$packageName contains compiled C/C++ code. Pure-Python submodules or ARM64 prebuilds will be used."
                )
            )
        }

        val alreadyInstalled = installedPackages.firstOrNull { it.name.equals(packageName, ignoreCase = true) }
        if (alreadyInstalled != null && alreadyInstalled.version != version) {
            warnings.add(
                PackageCompatibilityWarning(
                    kind = CompatibilityWarningKind.DEPENDENCY_CONFLICT,
                    title = "Version Replacement",
                    description = "Currently installed version is ${alreadyInstalled.version}. Installing $version will replace it."
                )
            )
        }

        warnings
    }

    suspend fun installSpecificPackageVersion(
        packageName: String,
        version: String,
        sitePackagesDir: File
    ): InstalledPackage? = withContext(Dispatchers.IO) {
        val clean = packageName.trim()
        if (!isValidPypiName(clean)) return@withContext null
        val cleanVer = version.trim()
        val url = if (cleanVer.isNotBlank() && cleanVer != "latest") {
            if (!isValidPypiVersion(cleanVer)) return@withContext null
            "https://pypi.org/pypi/$clean/$cleanVer/json"
        } else {
            "https://pypi.org/pypi/$clean/json"
        }

        return@withContext runCatching {
            val req = Request.Builder().url(url).build()
            val parsed = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                val json = JSONObject(body)
                val info = json.getJSONObject("info")
                val resolvedVer = info.optString("version", cleanVer)
                val summary = info.optString("summary", "Python package from PyPI").take(140)
                val urls = json.optJSONArray("urls")
                var purePython = !NATIVE_EXTENSION_PACKAGES.any { it.equals(clean, ignoreCase = true) }
                var chosenWheelUrl: String? = null
                if (urls != null) {
                    for (i in 0 until urls.length()) {
                        val obj = urls.getJSONObject(i)
                        val fileName = obj.optString("filename", "")
                        if (fileName.contains("none-any.whl")) {
                            purePython = true
                            chosenWheelUrl = obj.optString("url", "")
                            break
                        }
                    }
                    if (chosenWheelUrl == null && urls.length() > 0) {
                        for (i in 0 until urls.length()) {
                            val obj = urls.getJSONObject(i)
                            val fileName = obj.optString("filename", "")
                            if (fileName.endsWith(".whl")) {
                                chosenWheelUrl = obj.optString("url", "")
                                break
                            }
                        }
                    }
                }
                val requiresDist = parseStringList(info.optJSONArray("requires_dist"))
                Triple(
                    InstalledPackage(
                        name = info.optString("name", clean),
                        version = resolvedVer,
                        summary = summary,
                        isPurePython = purePython,
                        arm64WheelSupported = true
                    ),
                    chosenWheelUrl,
                    requiresDist
                )
            } ?: return@runCatching null

            val (pkgInfo, wheelUrl, requiresDist) = parsed
            if (!wheelUrl.isNullOrBlank() && wheelUrl.startsWith("https://", ignoreCase = true)) {
                sitePackagesDir.mkdirs()
                downloadAndExtractWheel(wheelUrl, sitePackagesDir)
            }

            // Auto-resolve pure-python core dependencies if not yet present
            requiresDist.take(5).forEach { distSpec ->
                val depName = distSpec.split(Regex("[^a-zA-Z0-9_-]"))[0].trim()
                if (isValidPypiName(depName) && !STDLIB_MODULES.contains(depName) && !BUILTIN_RUNTIME_MODULES.contains(depName)) {
                    val siteCanon = sitePackagesDir.canonicalPath
                    val depFolder = File(sitePackagesDir, depName)
                    val depPy = File(sitePackagesDir, "$depName.py")
                    if (depFolder.canonicalPath.startsWith(siteCanon + File.separator) &&
                        !depFolder.isDirectory && !depPy.isFile
                    ) {
                        runCatching { fetchPypiPackageDetails(depName, sitePackagesDir) }
                    }
                }
            }

            pkgInfo
        }.getOrNull()
    }

    private fun parseStringList(arr: org.json.JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "")
            if (s.isNotBlank()) out.add(s)
        }
        return out
    }

    private val VersionComparator = Comparator<PackageReleaseItem> { a, b ->
        val partsA = a.version.split('.').mapNotNull { it.takeWhile { c -> c.isDigit() }.toIntOrNull() }
        val partsB = b.version.split('.').mapNotNull { it.takeWhile { c -> c.isDigit() }.toIntOrNull() }
        for (i in 0 until maxOf(partsA.size, partsB.size)) {
            val numA = partsA.getOrElse(i) { 0 }
            val numB = partsB.getOrElse(i) { 0 }
            if (numA != numB) return@Comparator numA.compareTo(numB)
        }
        a.version.compareTo(b.version)
    }

    private fun fetchPypiMetadata(packageName: String): Pair<String, Boolean>? {
        val clean = packageName.trim()
        if (!isValidPypiName(clean)) return null
        return runCatching {
            val req = Request.Builder().url("https://pypi.org/pypi/$clean/json").build()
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

    data class DistInfo(val name: String, val version: String)

    fun normalizeDistName(name: String): String {
        return name.lowercase().replace(Regex("[-_.]+"), "-")
    }

    fun scanInstalledDistMetadata(sitePackagesDir: File?): List<DistInfo> {
        if (sitePackagesDir == null || !sitePackagesDir.exists()) return emptyList()
        val results = mutableListOf<DistInfo>()
        sitePackagesDir.listFiles()?.forEach { file ->
            if (file.isDirectory && file.name.endsWith(".dist-info")) {
                val base = file.name.removeSuffix(".dist-info")
                val parts = base.split('-')
                val name = parts.firstOrNull() ?: base
                val version = parts.getOrNull(1) ?: "1.0.0"
                results.add(DistInfo(name, version))
            }
        }
        return results
    }

    fun scanSitePackagesTopLevelModules(sitePackagesDir: File?): Set<String> {
        if (sitePackagesDir == null || !sitePackagesDir.exists()) return emptySet()
        val mods = mutableSetOf<String>()
        sitePackagesDir.listFiles()?.forEach { file ->
            if (file.isDirectory) {
                if (!file.name.endsWith(".dist-info") && !file.name.endsWith(".data") && !file.name.startsWith("__")) {
                    mods.add(file.name)
                }
            } else if (file.isFile && file.name.endsWith(".py")) {
                mods.add(file.name.removeSuffix(".py"))
            }
        }
        return mods
    }

    fun evaluatePep508Marker(marker: String): Boolean {
        val clean = marker.trim()
        if (clean.contains("python_version")) return true
        if (clean.contains("os_name == 'posix'") || clean.contains("sys_platform == 'linux'")) return true
        if (clean.contains("os_name == 'nt'") || clean.contains("sys_platform == 'win32'")) return false
        return true
    }
}
