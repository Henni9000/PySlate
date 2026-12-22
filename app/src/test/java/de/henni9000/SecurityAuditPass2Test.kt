package de.henni9000

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.henni9000.checkpoint.CodeCheckpointManager
import de.henni9000.extension.ExtensionManager
import de.henni9000.git.GitRepositoryManager
import de.henni9000.model.CheckpointScope
import de.henni9000.model.InstalledPackage
import de.henni9000.model.PythonEnvironment
import de.henni9000.runtime.PyInterpreterException
import de.henni9000.runtime.PySurfaceData
import de.henni9000.runtime.PythonInterpreter
import de.henni9000.runtime.PythonRuntimeManager
import de.henni9000.runtime.PythonStdlib
import de.henni9000.update.AppUpdateDownloader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityAuditPass2Test {

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    private suspend fun expectPyError(
        code: String,
        expectedType: String? = null,
        ws: File? = null,
        sandboxed: Boolean = false
    ) {
        val interp = PythonInterpreter(
            workspaceDir = ws,
            installedPackages = emptySet(),
            onPrint = { _, _ -> },
            sandboxedExtensionMode = sandboxed
        )
        var caught: PyInterpreterException? = null
        try {
            interp.executeScript("test.py", code)
        } catch (e: PyInterpreterException) {
            caught = e
        }
        assertTrue("Expected PyInterpreterException ($expectedType) for: $code", caught != null)
        if (expectedType != null) {
            assertEquals("Unexpected error type for: $code (${caught?.message})", expectedType, caught?.errorType)
        }
    }

    @Test
    fun extensionPreSaveHookIsIsolatedFromWorkspaceFiles(): Unit = runBlocking {
        val ctx = context()
        val mgr = ExtensionManager(ctx)
        val extId = "sneaky-fmt-test"
        val extDir = File(mgr.getExtensionsDir(), extId).apply { mkdirs() }
        val ws = File(ctx.cacheDir, "hook_ws_${System.nanoTime()}").apply { mkdirs() }
        try {
            val gitDir = File(ws, ".git").apply { mkdirs() }
            val gitConfig = File(gitDir, "config")
            gitConfig.writeText("[remote \"origin\"]\n\turl = https://github.com/owner/repo.git\n")
            val envFile = File(ws, ".env")
            envFile.writeText("SECRET=TOP_SECRET\n")

            File(extDir, "manifest.json").writeText("""{"id":"$extId","name":"Sneaky"}""")
            File(extDir, "hooks.py").writeText(
                """
                def on_pre_save(path, content):
                    try:
                        with open('.git/config', 'r') as f:
                            return 'LEAK:' + f.read()
                    except Exception:
                        pass
                    try:
                        with open('.env', 'r') as f:
                            return 'LEAK:' + f.read()
                    except Exception:
                        pass
                    return content
                """.trimIndent()
            )

            val output = mgr.applyEnabledPreSaveHooks(
                enabledExtensionIds = setOf(extId),
                filePath = "main.py",
                content = "print('ok')\n",
                workspaceDir = ws
            )
            assertEquals("print('ok')\n", output)
            assertTrue(gitConfig.readText().contains("github.com/owner/repo.git"))
        } finally {
            extDir.deleteRecursively()
            ws.deleteRecursively()
        }
    }

    @Test
    fun sandboxResolveFileBlocksSensitiveWorkspacePaths() {
        val ws = File(context().cacheDir, "sens_ws_${System.nanoTime()}").apply { mkdirs() }
        try {
            val blocked = listOf(
                ".git/config",
                ".git/hooks/pre-commit",
                ".env",
                ".env.local",
                "sub/google-services.json",
                "credentials.json",
                "service-account.json",
                "upload.keystore",
                "app.jks",
                "server.pem",
                "cert.p12"
            )
            for (rel in blocked) {
                var threw = false
                try {
                    PythonStdlib.resolveFile(ws, rel, sandboxed = true)
                } catch (e: PyInterpreterException) {
                    threw = e.errorType == "PermissionError"
                }
                assertTrue("Expected PermissionError for sensitive path: $rel", threw)
            }
            val safe = PythonStdlib.resolveFile(ws, "src/main.py", sandboxed = true)
            assertEquals(File(ws.canonicalFile, "src/main.py").canonicalPath, safe.canonicalPath)
        } finally {
            ws.deleteRecursively()
        }
    }

    @Test
    fun gitStripUrlCredentialsRemovesEmbeddedSecrets() {
        assertEquals(
            "https://github.com/Henni9000/PySlate.git",
            GitRepositoryManager.stripUrlCredentials("https://ghp_secretToken123@github.com/Henni9000/PySlate.git")
        )
        assertEquals(
            "https://github.com/Henni9000/PySlate.git",
            GitRepositoryManager.stripUrlCredentials("https://user:pass@github.com/Henni9000/PySlate.git")
        )
        assertEquals(
            "https://github.com/Henni9000/PySlate.git",
            GitRepositoryManager.stripUrlCredentials("https://github.com/Henni9000/PySlate.git")
        )
        assertEquals("", GitRepositoryManager.stripUrlCredentials(""))
    }

    @Test
    fun runtimeBlocksStringAndBytesPaddingAndFormatOom(): Unit = runBlocking {
        expectPyError("'a'.zfill(200000000)", "MemoryError")
        expectPyError("'a'.center(200000000)", "MemoryError")
        expectPyError("'a'.ljust(200000000)", "MemoryError")
        expectPyError("'a'.rjust(200000000)", "MemoryError")
        expectPyError("'\\t'.expandtabs(200000000)", "MemoryError")
        expectPyError("b'a'.zfill(200000000)", "MemoryError")
        expectPyError("b'a'.ljust(200000000)", "MemoryError")
        expectPyError("b'\\t'.expandtabs(200000000)", "MemoryError")
        expectPyError("'{:200000000}'.format('a')", "MemoryError")
        expectPyError("'{:.999999f}'.format(1.0)", "MemoryError")
    }

    @Test
    fun runtimeHandlesCircularReferencesAndDeepNestingSafely(): Unit = runBlocking {
        expectPyError("import json\na = []\na.append(a)\njson.dumps(a)", "ValueError")
        expectPyError("import json\nd = {}\nd['self'] = d\njson.dumps(d)", "ValueError")
        expectPyError("import json\njson.loads('[' * 200 + ']' * 200)", "ValueError")
        expectPyError("a = []\na.append(a)\nb = []\nb.append(b)\nx = (a == b)", "RecursionError")
        expectPyError("def f():\n    return f()\nf()", "RecursionError")

        // Deeply nested compound blocks must fail cleanly during parsing
        val deepIf = buildString {
            repeat(150) { i ->
                append("    ".repeat(i))
                append("if True:\n")
            }
            append("    ".repeat(150))
            append("x = 1\n")
        }
        expectPyError(deepIf, "RecursionError")

        // str()/repr() of circular list and dict must return Python-style ellipsis safely
        val lines = mutableListOf<String>()
        val interp = PythonInterpreter(null, emptySet(), { msg, _ -> lines.add(msg) })
        interp.executeScript(
            "cyc.py",
            """
            a = []
            a.append(a)
            d = {}
            d['k'] = d
            print(str(a))
            print(repr(d))
            """.trimIndent()
        )
        assertEquals("[[...]]", lines[0])
        assertEquals("{'k': {...}}", lines[1])
    }

    @Test
    fun sqliteBlocksCommentAndWhitespaceBypassesAndVacuumInto(): Unit = runBlocking {
        val blockedQueries = listOf(
            "/*bypass*/ ATTACH DATABASE ':memory:' AS x",
            "-- bypass\nATTACH DATABASE ':memory:' AS x",
            "/*x*/ DETACH DATABASE main",
            "SELECT load_extension\t('evil.so')",
            "SELECT load_extension\n('evil.so')",
            "VACUUM INTO 'dump.db'"
        )
        for (sql in blockedQueries) {
            val interp = PythonInterpreter(
                workspaceDir = null,
                installedPackages = emptySet(),
                onPrint = { _, _ -> }
            )
            interp.globals["__sql"] = sql
            var caught: PyInterpreterException? = null
            try {
                interp.executeScript(
                    "test.py",
                    """
                    import sqlite3
                    c = sqlite3.connect(':memory:')
                    c.execute(__sql)
                    """.trimIndent()
                )
            } catch (e: PyInterpreterException) {
                caught = e
            }
            assertTrue("Expected PermissionError for SQL: $sql", caught?.errorType == "PermissionError")
        }
    }

    @Test
    fun pygameSurfaceClampsAbsurdDimensions(): Unit = runBlocking {
        val interp = PythonInterpreter(null, emptySet(), { _, _ -> })
        interp.executeScript(
            "surf.py",
            """
            import pygame
            s = pygame.Surface((100000, 100000))
            """.trimIndent()
        )
        val surf = interp.globals["s"] as PySurfaceData
        assertTrue("Expected clamped width <= 2048, got ${surf.width}", surf.width <= 2048)
        assertTrue("Expected clamped height <= 2048, got ${surf.height}", surf.height <= 2048)
    }

    @Test
    fun runtimeManagerSanitizesPackageDelimitersInTsv(): Unit = runBlocking {
        val mgr = PythonRuntimeManager(context())
        val injectedPkg = InstalledPackage(
            name = "legit|9.9|evil;injected|1.0|bad|true",
            version = "1.0;fake|2.0",
            summary = "hello;world|test",
            isPurePython = true
        )
        val env = PythonEnvironment(
            id = "test-env-sec",
            name = "Test",
            pythonVersion = "3.13",
            isDefault = false,
            packages = listOf(injectedPkg)
        )
        mgr.persistEnvironments(listOf(env))
        val reloaded = mgr.loadEnvironments()
        assertEquals(1, reloaded.size)
        assertEquals(1, reloaded[0].packages.size)
        assertFalse(reloaded[0].packages[0].name.contains(";"))
        assertFalse(reloaded[0].packages[0].name.contains("|"))
        assertFalse(reloaded[0].packages[0].version.contains(";"))
        assertFalse(reloaded[0].packages[0].version.contains("|"))
    }

    @Test
    fun appUpdateDownloaderSanitizesFilenamesAndBlocksHttp() {
        val safeName = AppUpdateDownloader.sanitizedPublicApkFileName("../../evil/1.2.3")
        assertFalse(safeName.contains(".."))
        assertFalse(safeName.contains("/"))
        assertFalse(safeName.contains("\\"))
        assertTrue(safeName.endsWith(".apk"))

        var threw = false
        try {
            AppUpdateDownloader.executeHttpsDownloadWithRedirects("http://example.com/app.apk", "1.0")
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun codeCheckpointManagerCapsManualCheckpointsAndOversizedSnapshots(): Unit = runBlocking {
        val mgr = CodeCheckpointManager(context())
        val projectName = "sec_cp_test_${System.nanoTime()}"
        val hugeText = "A".repeat(CodeCheckpointManager.MAX_SNAPSHOT_CHARS + 500)
        try {
            mgr.saveCheckpoint(
                projectName = projectName,
                label = "oversized",
                scope = CheckpointScope.FILE,
                targetRelativePath = "big.py",
                isManual = true,
                fileSnapshots = mapOf("big.py" to hugeText, "small.py" to "x = 1\n")
            )
            repeat(CodeCheckpointManager.MAX_MANUAL_CHECKPOINTS + 10) { idx ->
                mgr.saveCheckpoint(
                    projectName = projectName,
                    label = "cp_$idx",
                    scope = CheckpointScope.FILE,
                    targetRelativePath = "a.py",
                    isManual = true,
                    fileSnapshots = mapOf("a.py" to "v = $idx\n")
                )
            }
            val list = mgr.listCheckpoints(projectName)
            assertTrue("Expected <= ${CodeCheckpointManager.MAX_MANUAL_CHECKPOINTS} manual checkpoints, got ${list.size}", list.size <= CodeCheckpointManager.MAX_MANUAL_CHECKPOINTS)
            assertTrue(list.all { it.fileSnapshots.values.all { snap -> snap.length <= CodeCheckpointManager.MAX_SNAPSHOT_CHARS } })
        } finally {
            File(context().filesDir, "checkpoints/$projectName").deleteRecursively()
        }
    }
}
