package de.henni9000.extension

import android.content.Context
import android.net.Uri
import de.henni9000.model.ExtensionCapability
import de.henni9000.model.ExtensionSource
import de.henni9000.model.IdeExtension
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

class ExtensionManager(private val context: Context) {

    private val extensionsDir: File = File(context.filesDir, "extensions").apply { mkdirs() }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()

    private val defaultRegistryUrl = "https://raw.githubusercontent.com/Henni9000/PySlate/main/community-extensions/registry.json"

    fun getExtensionsDir(): File = extensionsDir

    private fun isSafeExtensionId(id: String): Boolean =
        id.matches(Regex("^[a-zA-Z0-9._-]+$")) &&
            id != "." &&
            id != ".." &&
            !id.contains("..") &&
            id.lowercase() !in BUILTIN_EXTENSION_IDS

    private fun resolveExtensionDir(id: String): File? {
        if (!isSafeExtensionId(id)) return null
        val rootCanon = runCatching { extensionsDir.canonicalFile }.getOrNull() ?: return null
        val target = File(extensionsDir, id)
        val targetCanon = runCatching { target.canonicalFile }.getOrNull() ?: return null
        return if (targetCanon.parentFile == rootCanon) target else null
    }

    suspend fun listInstalledExtensions(disabledIds: Set<String>): List<IdeExtension> = withContext(Dispatchers.IO) {
        val out = mutableListOf<IdeExtension>()

        // Builtin core extensions
        val builtins = listOf(
            IdeExtension(
                id = "ruff-lint",
                name = "Ruff Lint Engine",
                version = "0.9.4",
                description = "Real-time PEP 8 & unused-import diagnostics",
                enabled = "ruff-lint" !in disabledIds,
                author = "PySlate Team",
                source = ExtensionSource.BUILTIN,
                capabilities = listOf(ExtensionCapability.LINT_RULES)
            ),
            IdeExtension(
                id = "black-fmt",
                name = "Black Style Formatter",
                version = "25.1.0",
                description = "Opinionated 4-space Python code formatting",
                enabled = "black-fmt" !in disabledIds,
                author = "PySlate Team",
                source = ExtensionSource.BUILTIN,
                capabilities = listOf(ExtensionCapability.PYTHON_HOOK)
            ),
            IdeExtension(
                id = "pytest-runner",
                name = "PyTest Inline Runner",
                version = "8.3.4",
                description = "Detects test_*.py assertions and reports pass/fail",
                enabled = "pytest-runner" !in disabledIds,
                author = "PySlate Team",
                source = ExtensionSource.BUILTIN,
                capabilities = listOf(ExtensionCapability.PYTHON_HOOK)
            ),
            IdeExtension(
                id = "doc-hover",
                name = "Stdlib & AST Docstrings",
                version = "1.4.0",
                description = "Inline function signatures and docstring inspector",
                enabled = "doc-hover" !in disabledIds,
                author = "PySlate Team",
                source = ExtensionSource.BUILTIN,
                capabilities = listOf(ExtensionCapability.SNIPPETS)
            ),
            IdeExtension(
                id = "manifest-watch",
                name = "Manifest Inspector",
                version = "1.2.0",
                description = "Validates requirements.txt and pyproject.toml",
                enabled = "manifest-watch" !in disabledIds,
                author = "PySlate Team",
                source = ExtensionSource.BUILTIN,
                capabilities = listOf(ExtensionCapability.LINT_RULES)
            )
        )
        out.addAll(builtins)

        // Read local installed extensions from disk
        extensionsDir.listFiles()?.filter { it.isDirectory }?.forEach { extFolder ->
            val manifestFile = File(extFolder, "manifest.json")
            if (manifestFile.isFile) {
                runCatching {
                    val json = JSONObject(manifestFile.readText())
                    val id = json.optString("id", extFolder.name).trim()
                    if (!isSafeExtensionId(id) || id != extFolder.name) return@runCatching
                    val name = json.optString("name", id)
                    val version = json.optString("version", "1.0.0")
                    val desc = json.optString("description", "Community extension")
                    val author = json.optString("author", "Community Contributor")
                    val sourceStr = json.optString("source", "LOCAL")
                    val caps = parseCapabilities(json.optJSONArray("capabilities"))
                    val permissions = parseStringList(json.optJSONArray("permissions"))
                    val hookPath = File(extFolder, "hooks.py").takeIf { it.isFile }?.absolutePath

                    out.add(
                        IdeExtension(
                            id = id,
                            name = name,
                            version = version,
                            description = desc,
                            enabled = id !in disabledIds,
                            author = author,
                            source = if (sourceStr == "COMMUNITY_GITHUB") ExtensionSource.COMMUNITY_GITHUB else ExtensionSource.LOCAL,
                            capabilities = caps,
                            permissions = permissions,
                            hookScriptPath = hookPath,
                            isInstalled = true
                        )
                    )
                }
            }
        }
        out
    }

    suspend fun fetchCommunityRegistry(customRegistryUrl: String? = null): List<IdeExtension> =
        fetchCommunityExtensionsRegistry(customRegistryUrl)

    suspend fun fetchCommunityExtensionsRegistry(customRegistryUrl: String? = null): List<IdeExtension> = withContext(Dispatchers.IO) {
        val targetUrl = customRegistryUrl?.trim()?.ifBlank { null } ?: defaultRegistryUrl
        if (!targetUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext getBundledCommunityRegistry()
        }
        val remoteList = runCatching {
            val req = Request.Builder().url(targetUrl).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                if (body.length > MAX_REGISTRY_JSON_CHARS) return@use null
                parseRegistryJson(body)
            }
        }.getOrNull()

        if (!remoteList.isNullOrEmpty()) {
            return@withContext remoteList
        }

        // Offline / fallback bundled catalog
        getBundledCommunityRegistry()
    }

    private fun parseRegistryJson(jsonStr: String): List<IdeExtension> {
        val array = JSONArray(jsonStr)
        val list = mutableListOf<IdeExtension>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val id = obj.optString("id")
            if (!isSafeExtensionId(id)) continue
            val installedFolder = resolveExtensionDir(id) ?: continue
            list.add(
                IdeExtension(
                    id = id,
                    name = obj.optString("name", id),
                    version = obj.optString("version", "1.0.0"),
                    description = obj.optString("description", "Extension from GitHub"),
                    enabled = true,
                    author = obj.optString("author", "Community"),
                    source = ExtensionSource.COMMUNITY_GITHUB,
                    capabilities = parseCapabilities(obj.optJSONArray("capabilities")),
                    permissions = parseStringList(obj.optJSONArray("permissions")),
                    repoUrl = obj.optString("repoUrl", "").takeIf { it.startsWith("https://", ignoreCase = true) },
                    isInstalled = installedFolder.isDirectory && File(installedFolder, "manifest.json").isFile
                )
            )
        }
        return list
    }

    private fun getBundledCommunityRegistry(): List<IdeExtension> {
        return listOf(
            IdeExtension(
                id = "theme-monokai-pro",
                name = "Monokai Pro Palette",
                version = "1.2.0",
                description = "Classic high-contrast dark syntax theme with vibrant accents",
                enabled = false,
                author = "Community Contributor",
                source = ExtensionSource.COMMUNITY_GITHUB,
                capabilities = listOf(ExtensionCapability.THEME),
                isInstalled = File(extensionsDir, "theme-monokai-pro").isDirectory
            ),
            IdeExtension(
                id = "python-snippets-pro",
                name = "Python Snippets Pro",
                version = "2.1.0",
                description = "Over 40 production templates for asyncio, requests, sqlite, dataclasses",
                enabled = false,
                author = "Community Contributor",
                source = ExtensionSource.COMMUNITY_GITHUB,
                capabilities = listOf(ExtensionCapability.SNIPPETS),
                isInstalled = File(extensionsDir, "python-snippets-pro").isDirectory
            ),
            IdeExtension(
                id = "clean-code-hooks",
                name = "Clean Code Auto-Hooks",
                version = "1.0.5",
                description = "Python hook that sorts imports and strips trailing whitespace on save",
                enabled = false,
                author = "Community Contributor",
                source = ExtensionSource.COMMUNITY_GITHUB,
                capabilities = listOf(ExtensionCapability.PYTHON_HOOK, ExtensionCapability.LINT_RULES),
                permissions = listOf("editor.read", "editor.write"),
                isInstalled = File(extensionsDir, "clean-code-hooks").isDirectory
            )
        )
    }

    suspend fun installCommunityExtension(ext: IdeExtension): Boolean = withContext(Dispatchers.IO) {
        val targetFolder = resolveExtensionDir(ext.id)?.apply { mkdirs() } ?: return@withContext false
        runCatching {
            // Write standard manifest
            val manifest = JSONObject().apply {
                put("id", ext.id)
                put("name", ext.name)
                put("version", ext.version)
                put("description", ext.description)
                put("author", ext.author)
                put("source", "COMMUNITY_GITHUB")
                put("capabilities", JSONArray(ext.capabilities.map { it.name }))
                put("permissions", JSONArray(ext.permissions))
            }
            File(targetFolder, "manifest.json").writeText(manifest.toString(2))

            // Seed appropriate extension payload based on capabilities
            if (ext.capabilities.contains(ExtensionCapability.SNIPPETS)) {
                File(targetFolder, "snippets.json").writeText(
                    """
                    [
                      {"trigger": "reqget", "title": "Requests GET", "summary": "Safe HTTP GET with timeout", "code": "resp = requests.get(url, timeout=5)\nif resp.status_code == 200:\n    data = resp.json()"},
                      {"trigger": "asyncmain", "title": "asyncio.run()", "summary": "Async event loop runner", "code": "import asyncio\n\nasync def main():\n    await asyncio.sleep(0.1)\n\nasyncio.run(main())"}
                    ]
                    """.trimIndent()
                )
            }
            if (ext.capabilities.contains(ExtensionCapability.PYTHON_HOOK)) {
                File(targetFolder, "hooks.py").writeText(
                    """
                    # PySlate Sandboxed Extension Python Hook
                    # Runs isolated without Android device permissions, network modules, or paths outside the active workspace.

                    def on_pre_save(file_path, content):
                        # Hook called right before a file is written
                        return content.rstrip() + "\n"
                    """.trimIndent()
                )
            }
            true
        }.getOrDefault(false)
    }

    suspend fun installFromZipUri(uri: Uri): Result<IdeExtension> = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Could not open ZIP stream")
            val installed = stream.use { installExtensionFromZipInternal(it) }
                ?: throw IllegalStateException("ZIP is missing a valid manifest.json")
            installed
        }
    }

    suspend fun installExtensionFromZip(zipStream: InputStream): Boolean = withContext(Dispatchers.IO) {
        installExtensionFromZipInternal(zipStream) != null
    }

    private fun installExtensionFromZipInternal(zipStream: InputStream): IdeExtension? {
        val tempFolder = File(context.cacheDir, "temp_ext_${System.nanoTime()}").apply { mkdirs() }
        return try {
            runCatching {
                var extId = "local_ext_" + System.currentTimeMillis()
                val tempCanonical = tempFolder.canonicalPath
                ZipInputStream(zipStream.buffered()).use { zis ->
                    var entryCount = 0
                    var totalBytes = 0L
                    val buf = ByteArray(8192)
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (++entryCount > MAX_ZIP_ENTRIES) {
                            throw SecurityException("Extension archive exceeds maximum entry count ($MAX_ZIP_ENTRIES)")
                        }
                        val name = entry.name.replace('\\', '/')
                        val hasDotDotSegment = name.split('/').any { it == ".." }
                        if (!entry.isDirectory && name.isNotBlank() && !name.startsWith("/") && !hasDotDotSegment) {
                            val out = File(tempFolder, name)
                            val outCanonical = out.canonicalPath
                            if (outCanonical.startsWith(tempCanonical + File.separator)) {
                                out.parentFile?.mkdirs()
                                var entryBytes = 0L
                                out.outputStream().use { fos ->
                                    while (true) {
                                        val read = zis.read(buf)
                                        if (read <= 0) break
                                        entryBytes += read
                                        totalBytes += read
                                        if (entryBytes > MAX_ZIP_SINGLE_ENTRY_BYTES || totalBytes > MAX_ZIP_TOTAL_BYTES) {
                                            throw SecurityException("Extension archive exceeds maximum extracted size limit")
                                        }
                                        fos.write(buf, 0, read)
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }

                val manifest = File(tempFolder, "manifest.json").takeIf { it.isFile }
                    ?: tempFolder.listFiles()?.firstOrNull { File(it, "manifest.json").isFile }?.let { File(it, "manifest.json") }

                if (manifest != null) {
                    val json = JSONObject(manifest.readText())
                    if (json.has("id")) {
                        extId = json.optString("id", "").trim()
                    }
                    val destDir = resolveExtensionDir(extId) ?: return@runCatching null
                    destDir.mkdirs()
                    manifest.parentFile?.copyRecursively(destDir, overwrite = true)
                    IdeExtension(
                        id = extId,
                        name = json.optString("name", extId),
                        version = json.optString("version", "1.0.0"),
                        description = json.optString("description", "Local sideloaded extension"),
                        enabled = true,
                        author = json.optString("author", "Local"),
                        source = ExtensionSource.LOCAL,
                        capabilities = parseCapabilities(json.optJSONArray("capabilities")),
                        permissions = parseStringList(json.optJSONArray("permissions")),
                        hookScriptPath = File(destDir, "hooks.py").takeIf { it.isFile }?.absolutePath,
                        isInstalled = true
                    )
                } else {
                    null
                }
            }.getOrNull()
        } finally {
            tempFolder.deleteRecursively()
        }
    }

    suspend fun uninstallExtension(id: String): Boolean = withContext(Dispatchers.IO) {
        val folder = resolveExtensionDir(id) ?: return@withContext false
        if (folder.isDirectory) {
            folder.deleteRecursively()
        } else false
    }

    suspend fun applyEnabledPreSaveHooks(
        enabledExtensionIds: Set<String>,
        filePath: String,
        content: String,
        workspaceDir: File? = null,
        timeoutMs: Long = HOOK_EXECUTION_TIMEOUT_MS
    ): String = withContext(Dispatchers.IO) {
        var current = content
        extensionsDir.listFiles()?.filter { it.isDirectory }?.forEach { folder ->
            val manifestFile = File(folder, "manifest.json")
            val hookFile = File(folder, "hooks.py")
            if (manifestFile.isFile && hookFile.isFile) {
                val manifestJson = runCatching { JSONObject(manifestFile.readText()) }.getOrNull() ?: return@forEach
                val id = manifestJson.optString("id", folder.name).trim()
                if (isSafeExtensionId(id) && id == folder.name && id in enabledExtensionIds) {
                    val permissions = parseStringList(manifestJson.optJSONArray("permissions"))
                        .map { it.trim().lowercase() }
                        .filter { it in SUPPORTED_PERMISSIONS }
                        .toSet()
                    val canReadEditor = "editor.read" in permissions || "editor.write" in permissions
                    val canWriteEditor = "editor.write" in permissions
                    if (!canReadEditor) return@forEach

                    val transformed = try {
                        kotlinx.coroutines.withTimeout(timeoutMs) {
                            val interp = de.henni9000.runtime.PythonInterpreter(
                                workspaceDir = workspaceDir,
                                installedPackages = emptySet(),
                                onPrint = { _, _ -> },
                                appContext = null,
                                sandboxedExtensionMode = true,
                                maxExecutionTimeMs = timeoutMs,
                                grantedPermissions = permissions
                            )
                            interp.executeScript("hooks.py", hookFile.readText())
                            interp.invokePreSaveHook(filePath, current)
                        }
                    } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                        null
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (transformed != null && canWriteEditor) {
                        current = transformed
                    }
                }
            }
        }
        current
    }

    suspend fun loadEnabledExtensionSnippets(enabledExtensionIds: Set<String>): List<Triple<String, String, String>> =
        withContext(Dispatchers.IO) {
            val out = mutableListOf<Triple<String, String, String>>()
            extensionsDir.listFiles()?.filter { it.isDirectory }?.forEach { folder ->
                val manifestFile = File(folder, "manifest.json")
                val snippetsFile = File(folder, "snippets.json")
                if (manifestFile.isFile && snippetsFile.isFile && snippetsFile.length() <= MAX_SNIPPETS_JSON_BYTES) {
                    val id = runCatching { JSONObject(manifestFile.readText()).optString("id", folder.name).trim() }.getOrDefault("")
                    if (isSafeExtensionId(id) && id == folder.name && id in enabledExtensionIds) {
                        runCatching {
                            val arr = JSONArray(snippetsFile.readText())
                            val limit = arr.length().coerceAtMost(MAX_SNIPPETS_PER_EXTENSION)
                            for (i in 0 until limit) {
                                val obj = arr.getJSONObject(i)
                                val trigger = obj.optString("trigger").take(80)
                                val title = obj.optString("title", trigger).take(120)
                                val code = obj.optString("code").take(8_000)
                                if (trigger.isNotBlank() && code.isNotBlank()) {
                                    out.add(Triple(trigger, title, code))
                                }
                            }
                        }
                    }
                }
            }
            out
        }

    private fun parseCapabilities(arr: JSONArray?): List<ExtensionCapability> {
        if (arr == null) return listOf(ExtensionCapability.SNIPPETS)
        val out = mutableListOf<ExtensionCapability>()
        for (i in 0 until arr.length()) {
            runCatching {
                out.add(ExtensionCapability.valueOf(arr.getString(i).uppercase()))
            }
        }
        return out.ifEmpty { listOf(ExtensionCapability.SNIPPETS) }
    }

    private fun parseStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            out.add(arr.getString(i))
        }
        return out
    }

    companion object {
        const val HOOK_EXECUTION_TIMEOUT_MS = 1_500L
        const val MAX_ZIP_ENTRIES = 500
        const val MAX_ZIP_SINGLE_ENTRY_BYTES = 2L * 1024L * 1024L
        const val MAX_ZIP_TOTAL_BYTES = 8L * 1024L * 1024L
        const val MAX_REGISTRY_JSON_CHARS = 1_000_000
        const val MAX_SNIPPETS_JSON_BYTES = 512L * 1024L
        const val MAX_SNIPPETS_PER_EXTENSION = 200
        val BUILTIN_EXTENSION_IDS = setOf(
            "ruff-lint",
            "black-fmt",
            "pytest-runner",
            "doc-hover",
            "manifest-watch"
        )
        val SUPPORTED_PERMISSIONS = setOf(
            "editor.read",
            "editor.write",
            "workspace.read",
            "workspace.write"
        )
    }
}
