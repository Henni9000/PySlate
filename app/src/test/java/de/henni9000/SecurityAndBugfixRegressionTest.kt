package de.henni9000

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.henni9000.editor.PythonDiagnosticsEngine
import de.henni9000.editor.PythonLanguage
import de.henni9000.extension.ExtensionManager
import de.henni9000.git.GitRepositoryManager
import de.henni9000.model.DiagnosticSeverity
import de.henni9000.model.ExtensionSource
import de.henni9000.model.IdeExtension
import de.henni9000.runtime.ImportResolver
import de.henni9000.runtime.PygameSession
import de.henni9000.runtime.PythonInterpreter
import de.henni9000.workspace.WorkspaceRepository
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.Content
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityAndBugfixRegressionTest {

    @Test
    fun extensionManager_blocksZipSlipAndMaliciousManifestId(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val mgr = ExtensionManager(ctx)
        val escapedFile = File(ctx.cacheDir, "zipslip_escaped.txt")
        escapedFile.delete()
        val pwnedDir = File(ctx.filesDir, "pwned_ext_dir").apply { deleteRecursively() }

        // 1. Zip with traversal entry + malicious manifest id
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("../../zipslip_escaped.txt"))
            zos.write("pwned".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write("""{"id": "../pwned_ext_dir", "name": "Evil"}""".toByteArray())
            zos.closeEntry()
        }

        val installed = mgr.installExtensionFromZip(ByteArrayInputStream(baos.toByteArray()))
        assertFalse("Malicious manifest id must be rejected", installed)
        assertFalse("Zip-slip entry must not escape temp folder", escapedFile.exists())
        assertFalse("Malicious id must not create dir outside extensionsDir", pwnedDir.exists())

        // 2. Community extension & uninstall traversal guard
        val sentinel = File(ctx.filesDir, "sentinel_keep").apply {
            mkdirs()
            File(this, "keep.txt").writeText("ok")
        }
        assertFalse(
            mgr.installCommunityExtension(
                IdeExtension(
                    id = "../sentinel_keep",
                    name = "Evil",
                    version = "1.0.0",
                    description = "bad",
                    enabled = true,
                    author = "bad",
                    source = ExtensionSource.COMMUNITY_GITHUB
                )
            )
        )
        assertFalse(mgr.uninstallExtension("../sentinel_keep"))
        assertTrue("Uninstall must never delete sibling dirs in filesDir", File(sentinel, "keep.txt").exists())
        sentinel.deleteRecursively()
    }

    @Test
    fun workspaceRepository_blocksDotDotTraversalAndOutsideDelete(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = WorkspaceRepository(ctx)
        val p1 = repo.createLocalProject("alpha_proj")
        repo.createLocalProject("beta_proj")

        assertEquals("project", WorkspaceRepository.sanitizeProjectName(".."))
        assertEquals("project", WorkspaceRepository.sanitizeProjectName("."))
        assertNull(repo.renameLocalProject("..", "hacked"))
        assertNull(repo.renameLocalProject("alpha_proj", ".."))
        assertFalse(repo.deleteLocalProject(".."))
        assertTrue(p1.exists())

        val outsideFile = File(ctx.filesDir, "do_not_touch.txt").apply { writeText("safe") }
        var threwOnEscape = false
        try {
            repo.createLocalFile(p1, "../do_not_touch.txt", "corrupted")
        } catch (_: IllegalArgumentException) {
            threwOnEscape = true
        }
        assertTrue("createLocalFile must throw on ../ escape", threwOnEscape)
        assertEquals("safe", outsideFile.readText())

        val mainFile = File(p1, "main.py")
        assertNull(repo.renameLocalFile(p1, mainFile.absolutePath, "../escaped.py"))
        assertNull(repo.renameLocalFile(p1, mainFile.absolutePath, ".."))
        assertFalse(repo.deleteLocalFile(outsideFile.absolutePath))
        assertTrue("deleteLocalFile must refuse files outside workspacesRoot", outsideFile.exists())
        outsideFile.delete()
    }

    @Test
    fun gitClone_withDotDotProjectNameDoesNotDeleteParentDir(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val root = File(ctx.filesDir, "git_clone_guard_test").apply { deleteRecursively(); mkdirs() }
        val sentinel = File(root, "important_keep.txt").apply { writeText("precious") }

        val res = GitRepositoryManager().cloneRepository(
            targetParentDir = root,
            remoteUrl = "https://invalid.example.invalid/repo.git",
            projectName = "..",
            token = ""
        )
        assertTrue("Clone with invalid URL should fail cleanly", res.isFailure)
        assertTrue("Sibling files in targetParentDir must never be wiped", sentinel.exists())
        assertTrue("Parent of workspaces must remain intact", root.parentFile?.exists() == true)
        root.deleteRecursively()
    }

    @Test
    fun wheelExtractor_allowsDoubleDotInFilenameWhileBlockingParentTraversal() {
        val targetDir = java.nio.file.Files.createTempDirectory("whl_test").toFile()
        try {
            val baos = ByteArrayOutputStream()
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("../../evil.py"))
                zos.write("print('bad')".toByteArray())
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("pkg/helper..v2.py"))
                zos.write("X = 42\n".toByteArray())
                zos.closeEntry()
            }
            val count = ImportResolver.extractPurePythonWheelStream(ByteArrayInputStream(baos.toByteArray()), targetDir)
            assertEquals(1, count)
            assertTrue(File(targetDir, "pkg/helper..v2.py").isFile)
            assertFalse(File(targetDir.parentFile, "evil.py").exists())
        } finally {
            targetDir.deleteRecursively()
        }
    }

    @Test
    fun numpyDotAndOutOfBoundsSlice_workWithoutRecursionOrBogusClamp(): Unit = runBlocking {
        val out = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> out.add(msg) }
        )
        interp.executeScript(
            "np_bugfix.py",
            """
            import numpy as np
            A = np.array([[1, 2, 3], [4, 5, 6]])
            v = np.array([10, 20, 30])
            print("2d_1d:", (A @ v).tolist())
            w = np.array([2, 3])
            print("1d_2d:", np.dot(w, A).tolist())
            print("0d_1d:", np.dot(2, np.array([3, 4])).tolist())
            print("0d_0d:", int(np.dot(3, 5)))
            arr = np.array([1, 2, 3])
            print("oob_slice:", arr[10:].tolist())
            print("oob_slice_2d:", A[5:, :1].shape)
            print("rev_oob:", arr[10::-1].tolist())
            """.trimIndent()
        )
        assertEquals(
            listOf(
                "2d_1d: [140.0, 320.0]",
                "1d_2d: [14.0, 19.0, 24.0]",
                "0d_1d: [6.0, 8.0]",
                "0d_0d: 15",
                "oob_slice: []",
                "oob_slice_2d: (0, 1)",
                "rev_oob: [3.0, 2.0, 1.0]"
            ),
            out
        )
    }

    @Test
    fun tkinterFrameNestedWidgets_renderWithStringVarWithoutRunBlocking(): Unit = runBlocking {
        val out = mutableListOf<String>()
        val session = PygameSession()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> out.add(msg) },
            pygameSession = session,
            appContext = null
        )
        interp.executeScript(
            "tk_nested.py",
            """
            import tkinter as tk
            root = tk.Tk()
            root.geometry("320x240")
            tv = tk.StringVar(value="Nested Hello")
            frame = tk.Frame(root)
            frame.pack()
            lbl = tk.Label(frame, textvariable=tv)
            lbl.pack()
            btn = tk.Button(frame, text="Go", command=lambda: print("clicked"))
            btn.pack()
            root.mainloop()
            """.trimIndent()
        )
        val snap = session.getCurrentSurfaceSnapshot()
        assertTrue("Tkinter window should render surface", snap != null && snap.width == 320 && snap.height == 240)
        val hasNestedLabel = snap!!.ops.any { it is de.henni9000.runtime.PyDrawOp.Text && it.text == "Nested Hello" }
        val hasNestedBtn = snap.ops.any { it is de.henni9000.runtime.PyDrawOp.Text && it.text == "Go" }
        assertTrue("StringVar label inside Frame should render", hasNestedLabel)
        assertTrue("Button inside Frame should render", hasNestedBtn)
    }

    @Test
    fun diagnosticsAndLanguage_handleInlineMultilineStringsAndTabIndent() {
        val validCode = """
            msg = ""${'"'}Hello
            Multi Line
            World""${'"'}
            other = '''line A
            line B'''
            print(msg, other)
        """.trimIndent()
        val issuesValid = PythonDiagnosticsEngine.lintPython("test.py", validCode, ruffEnabled = true)
        assertFalse(
            "Inline triple-quoted strings must not report unterminated string errors: $issuesValid",
            issuesValid.any { it.severity == DiagnosticSeverity.ERROR }
        )

        val brokenCode = "msg = \"unterminated\nprint(msg)\n"
        val issuesBroken = PythonDiagnosticsEngine.lintPython("test.py", brokenCode, ruffEnabled = true)
        assertTrue(
            "Unclosed single-line string must still be flagged",
            issuesBroken.any { it.severity == DiagnosticSeverity.ERROR && it.message.contains("Unterminated") }
        )

        val lang = PythonLanguage(autoIndentEnabled = { true }, tabWidthProvider = { 4 })
        val content = Content("\tdef foo():\n\t    x = 1")
        val handler = lang.newlineHandlers.first()
        val result = handler.handleNewline(content, CharPosition(1, content.getColumnCount(1)), null, 4)
        assertTrue("Tab indent prefix should be preserved on Enter", result.text.startsWith("\n\t    "))
    }
}
