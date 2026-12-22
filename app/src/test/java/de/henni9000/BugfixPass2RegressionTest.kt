package de.henni9000

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.henni9000.checkpoint.CodeCheckpointManager
import de.henni9000.model.CheckpointScope
import de.henni9000.model.InstalledPackage
import de.henni9000.model.PythonEnvironment
import de.henni9000.model.WorkspaceFileNode
import de.henni9000.runtime.DebugSessionController
import de.henni9000.runtime.PythonInterpreter
import de.henni9000.runtime.PythonRuntimeManager
import de.henni9000.update.GitHubUpdateChecker
import de.henni9000.workspace.WorkspaceRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BugfixPass2RegressionTest {

    @Test
    fun replaceInWorkspace_escapesLiteralSpecialCharsAndSupportsMultilineRegex(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = WorkspaceRepository(ctx)
        val projectDir = repo.createLocalProject("replace_test_proj")
        val target = File(projectDir, "main.py")
        target.writeText("def alpha():\n    x = TOKEN\ndef beta():\n    y = TOKEN\n")
        val node = WorkspaceFileNode(
            name = "main.py",
            relativePath = "main.py",
            absolutePath = target.absolutePath,
            isDirectory = false,
            sizeBytes = target.length()
        )

        val literalRes = repo.replaceInWorkspace(
            nodes = listOf(node),
            query = "TOKEN",
            replacement = "\$price\\1",
            useRegex = false,
            caseSensitive = true
        )
        assertEquals(1, literalRes.filesChanged)
        assertEquals(2, literalRes.matchesReplaced)
        assertTrue(target.readText().contains("\$price\\1"))

        val regexRes = repo.replaceInWorkspace(
            nodes = listOf(node),
            query = "^def ",
            replacement = "async def ",
            useRegex = true,
            caseSensitive = true
        )
        assertEquals(1, regexRes.filesChanged)
        assertEquals(2, regexRes.matchesReplaced)
        val finalText = target.readText()
        assertTrue(finalText.contains("async def alpha():"))
        assertTrue(finalText.contains("async def beta():"))
        projectDir.deleteRecursively()
    }

    @Test
    fun updateChecker_rejectsDotSegmentsInRepoSlug(): Unit = runBlocking {
        assertTrue(GitHubUpdateChecker.isValidRepoSlug("Henni9000/PySlate"))
        assertFalse(GitHubUpdateChecker.isValidRepoSlug("./PySlate"))
        assertFalse(GitHubUpdateChecker.isValidRepoSlug("../PySlate"))
        assertFalse(GitHubUpdateChecker.isValidRepoSlug("Henni9000/.."))
        assertFalse(GitHubUpdateChecker.isValidRepoSlug("Henni9000/."))
    }

    @Test
    fun checkpointManager_persistsNotesAndConfinesProjectDir(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val mgr = CodeCheckpointManager(ctx)
        val cp = mgr.createCheckpoint(
            projectName = "../escape_proj",
            label = "Manual",
            notes = "Before refactor",
            scope = CheckpointScope.FILE,
            targetFileRelativePath = "main.py",
            fileContent = "print(1)\n",
            isManual = true
        )
        assertTrue(cp.changeSummary.contains("Before refactor"))

        val reloaded = mgr.listCheckpoints("../escape_proj").first { it.id == cp.id }
        assertTrue(reloaded.changeSummary.contains("Before refactor"))

        val checkpointsRoot = File(ctx.filesDir, "checkpoints")
        val escapedDir = File(ctx.filesDir, "escape_proj")
        assertFalse(escapedDir.exists())
        assertTrue(checkpointsRoot.exists())
        mgr.deleteCheckpoint("../escape_proj", cp.id)
    }

    @Test
    fun debugController_resetReleasesStalePausedWaiter(): Unit = runBlocking {
        val ctrl = DebugSessionController()
        ctrl.reset(debugMode = true, initialBreakpoints = setOf(1))
        val pausedJob = async {
            runCatching {
                ctrl.checkPause(
                    fileName = "main.py",
                    lineNumber = 1,
                    depth = 0,
                    callStack = emptyList(),
                    localsMap = emptyMap(),
                    globalsMap = emptyMap(),
                    onPaused = {}
                )
            }
        }
        delay(50)
        ctrl.reset(debugMode = false, initialBreakpoints = emptySet())
        val result = withTimeout(2000L) { pausedJob.await() }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is InterruptedException)
    }

    @Test
    fun shutilAndGlob_handleMoveIntoDirSelfMoveAndRegexChars(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val tmpDir = File(ctx.cacheDir, "shutil_glob_test_${System.nanoTime()}").apply { mkdirs() }
        try {
            File(tmpDir, "data(1).txt").writeText("hello")
            File(tmpDir, "a+b.py").writeText("print(1)")
            File(tmpDir, "sub").mkdirs()

            val out = mutableListOf<String>()
            val interp = PythonInterpreter(
                workspaceDir = tmpDir,
                installedPackages = emptySet(),
                onPrint = { s, _ -> out.add(s) }
            )
            interp.executeScript(
                "shutil_glob.py",
                """
                import glob, shutil, os
                print("G1", glob.glob("data(1).txt"))
                print("G2", glob.glob("a+b.py"))
                shutil.move("data(1).txt", "data(1).txt")
                print("SELF", os.path.exists("data(1).txt"))
                shutil.move("data(1).txt", "sub")
                print("MOVED", os.path.exists("sub/data(1).txt"), os.path.exists("data(1).txt"))
                """.trimIndent()
            )
            val joined = out.joinToString("\n")
            assertTrue(joined, joined.contains("G1 ['data(1).txt']"))
            assertTrue(joined, joined.contains("G2 ['a+b.py']"))
            assertTrue(joined, joined.contains("SELF True"))
            assertTrue(joined, joined.contains("MOVED True False"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun zipfileExtractall_skipsDirectoryEntriesCleanly(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val tmpDir = File(ctx.cacheDir, "zipfile_test_${System.nanoTime()}").apply { mkdirs() }
        try {
            val zipFile = File(tmpDir, "sample.zip")
            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                zos.putNextEntry(ZipEntry("folder/"))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("folder/hello.txt"))
                zos.write("hi".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            val out = mutableListOf<String>()
            val interp = PythonInterpreter(
                workspaceDir = tmpDir,
                installedPackages = emptySet(),
                onPrint = { s, _ -> out.add(s) }
            )
            interp.executeScript(
                "zipfile_test.py",
                """
                import zipfile
                with zipfile.ZipFile("sample.zip", "r") as zf:
                    zf.extractall("out")
                with open("out/folder/hello.txt", "r") as f:
                    print(f.read())
                """.trimIndent()
            )
            assertEquals(listOf("hi"), out)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun posixpathCommonpath_matchesComponentLexicographicOrder(): Unit = runBlocking {
        val out = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { s, _ -> out.add(s) }
        )
        interp.executeScript(
            "commonpath_test.py",
            """
            import posixpath
            print(posixpath.commonpath(["a/b", "a/b/c", "a/b-d"]))
            """.trimIndent()
        )
        assertEquals(listOf("a"), out)
    }

    @Test
    fun numpy_fixesBroadcastingEmptyReshapeTransposeDetAndLinspace(): Unit = runBlocking {
        val out = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { s, _ -> out.add(s) }
        )
        interp.executeScript(
            "numpy_test.py",
            """
            import numpy as np
            a = np.array([[1, 2, 3], [4, 5, 6]])
            b = np.array([[10], [20]])
            print("BC", (a + b).tolist())
            r = np.reshape(np.arange(6), (2, -1))
            print("RS", r.shape)
            t3 = np.transpose(np.arange(8).reshape((2, 2, 2)))
            print("T3", t3.shape, t3[0, 1, 0])
            print("D1", np.linalg.det(np.array([[7]])))
            print("D3", round(np.linalg.det(np.array([[6, 1, 1], [4, -2, 5], [2, 8, 7]])), 4))
            print("LS0", len(np.linspace(0, 1, 0)))
            try:
                _ = np.array([1, 2]) + np.array([])
                print("EMPTY_OK")
            except ValueError:
                print("EMPTY_ERR")
            """.trimIndent()
        )
        val joined = out.joinToString("\n")
        assertTrue(joined, joined.contains("BC [[11.0, 12.0, 13.0], [24.0, 25.0, 26.0]]"))
        assertTrue(joined, joined.contains("RS (2, 3)"))
        assertTrue(joined, joined.contains("T3 (2, 2, 2)"))
        assertTrue(joined, joined.contains("D1 7.0"))
        assertTrue(joined, joined.contains("D3 -306.0"))
        assertTrue(joined, joined.contains("LS0 0"))
        assertTrue(joined, joined.contains("EMPTY_ERR"))
    }

    @Test
    fun runtimeManager_sanitizesEnvIdAndEscapesTsvFields(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val mgr = PythonRuntimeManager(ctx)
        val site = mgr.sitePackagesDir("..")
        val envsRoot = File(ctx.filesDir, "python_runtime/envs").canonicalFile
        assertTrue(site.canonicalPath.startsWith(envsRoot.path + File.separator))

        val original = mgr.loadEnvironments()
        try {
            val dirtyEnv = PythonEnvironment(
                id = "test-tsv",
                name = "env\tname\nline2",
                pythonVersion = "3.13\tbeta",
                isDefault = false,
                packages = listOf(
                    InstalledPackage("demo", "1.0.0", "line1\nline2\twith|sep;and", true, true)
                )
            )
            mgr.persistEnvironments(original + dirtyEnv)
            val loaded = mgr.loadEnvironments().firstOrNull { it.id == "test-tsv" }
            assertTrue(loaded != null)
            assertEquals("env name line2", loaded?.name)
            assertEquals("3.13 beta", loaded?.pythonVersion)
            assertEquals(1, loaded?.packages?.size)
            assertFalse(loaded?.packages?.first()?.summary?.contains("\n") ?: true)
        } finally {
            mgr.persistEnvironments(original)
        }
    }
}
