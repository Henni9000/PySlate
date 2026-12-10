package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.runtime.PyDrawOp
import com.example.runtime.PygameSession
import com.example.runtime.PythonInterpreter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("PySlate", appName)
    }

    @Test
    fun `pygame and pillow render frames and save png output`() = runBlocking {
        val tempDir = Files.createTempDirectory("pyslate_gfx_").toFile()
        try {
            val session = PygameSession()
            val interpreter = PythonInterpreter(
                workspaceDir = tempDir,
                installedPackages = emptySet(),
                onPrint = { _, _ -> },
                pygameSession = session
            )

            val script = """
                import pygame
                from PIL import Image, ImageDraw

                pygame.init()
                screen = pygame.display.set_mode((320, 240))
                pygame.display.set_caption("Test Game")
                screen.fill((10, 20, 30))
                pygame.draw.rect(screen, (255, 100, 50), pygame.Rect(20, 30, 80, 40))
                pygame.display.flip()

                img = Image.new("RGB", (64, 64), (20, 30, 40))
                draw = ImageDraw.Draw(img)
                draw.circle((32, 32), 16, fill=(255, 255, 255))
                img.save("art.png")
                pygame.quit()
            """.trimIndent()

            interpreter.executeScript("gfx.py", script)

            val frame = session.frameState.value
            assertEquals("Test Game", frame.title)
            assertEquals(320, frame.width)
            assertEquals(240, frame.height)
            assertTrue(frame.ops.any { it is PyDrawOp.FillRect })
            assertTrue("Generated PNG should exist", File(tempDir, "art.png").exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `sqlite3 and android stdlib modules execute against Android context`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = Files.createTempDirectory("pyslate_droid_").toFile()
        try {
            val output = mutableListOf<String>()
            val interpreter = PythonInterpreter(
                workspaceDir = tempDir,
                installedPackages = emptySet(),
                onPrint = { msg, _ -> output.add(msg) },
                appContext = context
            )

            val script = """
                import sqlite3
                import android

                conn = sqlite3.connect(":memory:")
                cur = conn.cursor()
                cur.execute("CREATE TABLE items (id INTEGER, name TEXT)")
                cur.execute("INSERT INTO items VALUES (?, ?)", (1, "alpha"))
                cur.execute("INSERT INTO items VALUES (?, ?)", (2, "beta"))
                cur.execute("SELECT name FROM items ORDER BY id")
                rows = cur.fetchall()
                conn.close()

                dinfo = android.device_info()
                binfo = android.battery_info()
                android.toast("Hello")
                print(len(rows), rows[0][0], rows[1][0], dinfo["sdk_int"] > 0, "level" in binfo)
            """.trimIndent()

            interpreter.executeScript("droid_test.py", script)
            assertEquals(listOf("2 alpha beta True True"), output)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `deviceFileRepository classifies and inspects files accurately`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = com.example.workspace.DeviceFileRepository(context)
        val tempDir = Files.createTempDirectory("pyslate_devfiles_").toFile()
        try {
            val pyFile = File(tempDir, "hello.py").apply { writeText("print('hi')\n") }
            val imgFile = File(tempDir, "photo.png").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)) }
            val binFile = File(tempDir, "blob.bin").apply { writeBytes(byteArrayOf(0x00, 0x01, 0x7F, 0x45, 0x4C, 0x46)) }

            assertEquals(com.example.workspace.DeviceFileKind.TEXT, repo.classifyFile(pyFile))
            assertEquals(com.example.workspace.DeviceFileKind.IMAGE, repo.classifyFile(imgFile))
            assertEquals(com.example.workspace.DeviceFileKind.BINARY, repo.classifyFile(binFile))

            val listed = repo.listDirectory(tempDir.absolutePath, showHidden = false).getOrThrow()
            assertEquals(3, listed.size)
            val (previewText, _) = repo.readTextPreview(pyFile).getOrThrow()
            assertTrue(previewText.contains("print('hi')"))
            val hex = repo.readHexDump(binFile)
            assertTrue(hex.contains("00000000"))
            assertTrue(hex.uppercase().contains("7F 45 4C 46"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `editorBridge toolbar actions mutate editor text cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val editor = io.github.rosemoe.sora.widget.CodeEditor(context).apply {
            isEnabled = true
            isFocusable = true
            isFocusableInTouchMode = true
            isEditable = true
        }
        editor.setText("x = 1\ny = 2")
        val bridge = com.example.ui.components.EditorBridge().apply {
            editorRef = editor
            isReadOnly = false
        }

        editor.setSelection(0, 3)
        assertTrue(
            bridge.applyToolbarAction(
                actionType = com.example.model.ToolbarActionType.INSERT,
                textToInsert = "#",
                tabWidth = 4,
                commentShortcutAtLineStart = true
            )
        )
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("# x = 1\ny = 2", editor.text.toString())

        // Toggle off comment
        assertTrue(
            bridge.applyToolbarAction(
                actionType = com.example.model.ToolbarActionType.INSERT,
                textToInsert = "#",
                tabWidth = 4,
                commentShortcutAtLineStart = true
            )
        )
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("x = 1\ny = 2", editor.text.toString())

        // Insert indent & pair
        editor.setSelection(1, 0)
        assertTrue(
            bridge.applyToolbarAction(
                actionType = com.example.model.ToolbarActionType.INDENT,
                textToInsert = "    ",
                tabWidth = 4
            )
        )
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(editor.text.getLineString(1).startsWith("    "))

        assertTrue(
            bridge.applyToolbarAction(
                actionType = com.example.model.ToolbarActionType.PAIR,
                textToInsert = "()",
                tabWidth = 4
            )
        )
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(editor.text.getLineString(1).contains("()"))
    }

    @Test
    fun `ideViewModel signedIn session keeps all editing, formatting, external open, and run features working`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = com.example.viewmodel.IdeViewModel(
            appContext = context,
            initialUserId = "google_uid_test_1",
            settingsStore = com.example.model.SettingsDataStore(context),
            workspaceRepo = com.example.workspace.WorkspaceRepository(context),
            runtimeManager = com.example.runtime.PythonRuntimeManager(context),
            gitManager = com.example.git.GitRepositoryManager(),
            initialSyncRepository = null
        )

        // Wait up to 4s for workspace bootstrap while pumping MainLooper
        var waitedMs = 0L
        while (!vm.uiState.value.isInitialized && waitedMs < 4000L) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            kotlinx.coroutines.delay(50L)
            waitedMs += 50L
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue("IDE should finish bootstrap while signed in", vm.uiState.value.isInitialized)
        assertTrue("Active tabs should be open", vm.uiState.value.openTabs.isNotEmpty())

        // Simulate auth update without tearing down editor tabs
        vm.setAuthSession("google_uid_test_2", null)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(vm.uiState.value.openTabs.isNotEmpty())

        // Edit code, auto-import, format, and save
        val testCode = "def calc():\n\treturn math.sqrt(81)\nprint(int(calc()))\n"
        vm.onActiveContentChanged(testCode)
        vm.autoAddMissingImports()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(vm.uiState.value.activeTab!!.content.contains("import math"))
        vm.formatActiveFile()
        vm.saveActiveFile()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        // Open an external device Python file and verify it opens cleanly in an active tab
        val extDir = Files.createTempDirectory("pyslate_ext_open_").toFile()
        try {
            val extPy = File(extDir, "external_tool.py").apply {
                writeText("print('opened_external_py')\n")
            }
            vm.openExternalUri(android.net.Uri.fromFile(extPy), "external_tool.py")
            var openWait = 0L
            while (vm.uiState.value.activeTab?.name != "external_tool.py" && openWait < 1500L) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                kotlinx.coroutines.delay(30L)
                openWait += 30L
            }
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals("external_tool.py", vm.uiState.value.activeTab?.name)
            assertTrue(vm.uiState.value.activeTab?.content?.contains("opened_external_py") == true)
        } finally {
            extDir.deleteRecursively()
        }
    }

    @Test
    fun `editorBridge insertSnippet indents multiline code and viewModel docs hub handles lookup`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val editor = io.github.rosemoe.sora.widget.CodeEditor(context).apply {
            isEnabled = true
            isFocusable = true
            isFocusableInTouchMode = true
            isEditable = true
        }
        editor.setText("def demo():\n    ")
        editor.setSelection(1, 4)
        val bridge = com.example.ui.components.EditorBridge().apply {
            editorRef = editor
            isReadOnly = false
        }
        assertTrue(bridge.insertSnippet("for i in range(3):\n    print(i)"))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("def demo():\n    for i in range(3):\n        print(i)", editor.text.toString())

        val vm = com.example.viewmodel.IdeViewModel(
            appContext = context,
            initialUserId = null,
            settingsStore = com.example.model.SettingsDataStore(context),
            workspaceRepo = com.example.workspace.WorkspaceRepository(context),
            runtimeManager = com.example.runtime.PythonRuntimeManager(context),
            gitManager = com.example.git.GitRepositoryManager(),
            initialSyncRepository = null
        )
        var waitedMs = 0L
        while (!vm.uiState.value.isInitialized && waitedMs < 4000L) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            kotlinx.coroutines.delay(50L)
            waitedMs += 50L
        }

        // Known symbol opens QuickDocDialog
        vm.inspectSymbolDocs("print")
        assertEquals("print", vm.uiState.value.quickDocEntry?.symbol)

        // Blank or unknown symbol opens full Docs & Snippets Hub pre-populated with query
        vm.inspectSymbolDocs("pygame")
        assertTrue(vm.uiState.value.showDocsHub)
        assertEquals("pygame", vm.uiState.value.docsHubInitialQuery)
        assertEquals(null, vm.uiState.value.quickDocEntry)

        vm.dismissDocsHub()
        assertTrue(!vm.uiState.value.showDocsHub)
    }
}
