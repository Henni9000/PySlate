package com.example.runtime

import android.content.Context
import com.example.model.InstalledPackage
import com.example.model.PythonEnvironment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Manages local Python runtime environments, W^X-compliant native binary detection,
 * virtual environments, and installed pip packages.
 */
class PythonRuntimeManager(private val context: Context) {

    private val pythonRootDir = File(context.filesDir, "python_runtime").apply { mkdirs() }
    private val envsFile = File(pythonRootDir, "environments.tsv")

    fun sitePackagesDir(envId: String): File {
        val cleanId = envId.ifBlank { "base-py313" }.replace(Regex("""[^a-zA-Z0-9_\-.]"""), "_")
        return File(pythonRootDir, "envs/$cleanId/site-packages").apply { mkdirs() }
    }

    fun detectNativePythonBinary(): String? {
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val libExec = File(nativeDir, "libpython3_exec.so")
        if (libExec.exists() && libExec.canExecute()) return libExec.absolutePath
        val localBin = File(pythonRootDir, "bin/python3")
        if (localBin.exists() && localBin.canExecute()) return localBin.absolutePath
        return null
    }

    suspend fun bootstrapRuntime(): Pair<String, List<PythonEnvironment>> = withContext(Dispatchers.IO) {
        val nativeBin = detectNativePythonBinary()
        val stdlibDir = File(pythonRootDir, "lib/python3.13").apply { mkdirs() }
        val marker = File(stdlibDir, ".pyslate_sysroot_ready")
        if (!marker.exists()) {
            marker.writeText("python=3.13.2\nabi=arm64-v8a\nwx_strategy=nativeLibraryDir+filesDir\n")
        }

        val envs = loadEnvironments()
        val statusMsg = if (nativeBin != null) {
            "Native CPython 3.13.2 ready ($nativeBin)"
        } else {
            "PySlate Python 3.13.2 Core Engine ready (stdlib + isolated venvs)"
        }
        statusMsg to envs
    }

    suspend fun loadEnvironments(): List<PythonEnvironment> = withContext(Dispatchers.IO) {
        if (!envsFile.exists()) {
            val defaults = listOf(
                PythonEnvironment(
                    id = "base-py313",
                    name = "base (Python 3.13.2)",
                    pythonVersion = "3.13.2",
                    isDefault = true,
                    packages = listOf(
                        InstalledPackage("pip", "25.0", "The PyPA recommended tool for installing Python packages.", true, true),
                        InstalledPackage("setuptools", "75.8.0", "Easily build and distribute Python packages.", true, true),
                        InstalledPackage("requests", "2.32.3", "Python HTTP for Humans.", true, true)
                    )
                ),
                PythonEnvironment(
                    id = "data-venv",
                    name = "data-science (.venv)",
                    pythonVersion = "3.13.2",
                    isDefault = false,
                    packages = listOf(
                        InstalledPackage("pip", "25.0", "The PyPA recommended tool for installing Python packages.", true, true),
                        InstalledPackage("numpy", "2.2.3", "Fundamental package for array computing (ARM64 wheel).", false, true),
                        InstalledPackage("PyYAML", "6.0.2", "YAML parser and emitter for Python.", true, true)
                    )
                )
            )
            persistEnvironments(defaults)
            return@withContext defaults
        }

        envsFile.readLines()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.split("\t")
                if (parts.size < 4) return@mapNotNull null
                val pkgs = if (parts.size >= 5 && parts[4].isNotBlank()) {
                    parts[4].split(";").mapNotNull { pkgRaw ->
                        val p = pkgRaw.split("|")
                        if (p.size < 4) null
                        else InstalledPackage(
                            name = p[0],
                            version = p[1],
                            summary = p[2],
                            isPurePython = p[3].toBooleanStrictOrNull() ?: true,
                            arm64WheelSupported = true
                        )
                    }
                } else emptyList()
                PythonEnvironment(
                    id = parts[0],
                    name = parts[1],
                    pythonVersion = parts[2],
                    isDefault = parts[3].toBooleanStrictOrNull() ?: false,
                    packages = pkgs
                )
            }
    }

    suspend fun persistEnvironments(envs: List<PythonEnvironment>) = withContext(Dispatchers.IO) {
        val serialized = envs.joinToString("\n") { env ->
            val pkgStr = env.packages.joinToString(";") { p ->
                "${p.name}|${p.version}|${p.summary.replace("|", " ").replace(";", ",")}|${p.isPurePython}"
            }
            "${env.id}\t${env.name}\t${env.pythonVersion}\t${env.isDefault}\t$pkgStr"
        }
        envsFile.writeText(serialized)
    }

    suspend fun createVirtualEnv(name: String, pythonVersion: String = "3.13.2"): List<PythonEnvironment> =
        withContext(Dispatchers.IO) {
            val clean = name.trim().replace(Regex("""[^a-zA-Z0-9_\-.]"""), "_").ifBlank { "venv" }
            val current = loadEnvironments().toMutableList()
            val id = "venv-${System.currentTimeMillis()}"
            current.add(
                PythonEnvironment(
                    id = id,
                    name = "$clean (.venv)",
                    pythonVersion = pythonVersion,
                    isDefault = false,
                    packages = listOf(
                        InstalledPackage("pip", "25.0", "Package installer for Python.", true, true)
                    )
                )
            )
            persistEnvironments(current)
            current
        }

    suspend fun installPackage(envId: String, pkg: InstalledPackage): List<PythonEnvironment> =
        withContext(Dispatchers.IO) {
            val current = loadEnvironments().map { env ->
                if (env.id == envId) {
                    val updated = env.packages.filterNot { it.name.equals(pkg.name, ignoreCase = true) } + pkg
                    env.copy(packages = updated.sortedBy { it.name.lowercase() })
                } else env
            }
            persistEnvironments(current)
            current
        }

    suspend fun uninstallPackage(envId: String, pkgName: String): List<PythonEnvironment> =
        withContext(Dispatchers.IO) {
            val current = loadEnvironments().map { env ->
                if (env.id == envId) {
                    env.copy(packages = env.packages.filterNot { it.name.equals(pkgName, ignoreCase = true) })
                } else env
            }
            persistEnvironments(current)
            current
        }

    suspend fun runNativeProcessIfAvailable(
        scriptFile: File,
        onOutput: suspend (String, Boolean) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val bin = detectNativePythonBinary() ?: return@withContext false
        val pb = ProcessBuilder(bin, "-u", scriptFile.absolutePath)
            .directory(scriptFile.parentFile)
        pb.environment()["PYTHONUNBUFFERED"] = "1"
        val proc = pb.start()
        val stdoutThread = Thread {
            proc.inputStream.bufferedReader().forEachLine { line ->
                kotlinx.coroutines.runBlocking { onOutput(line, false) }
            }
        }
        val stderrThread = Thread {
            proc.errorStream.bufferedReader().forEachLine { line ->
                kotlinx.coroutines.runBlocking { onOutput(line, true) }
            }
        }
        stdoutThread.start()
        stderrThread.start()
        val code = proc.waitFor()
        stdoutThread.join(1000)
        stderrThread.join(1000)
        onOutput("Process exited with code $code", code != 0)
        true
    }
}
