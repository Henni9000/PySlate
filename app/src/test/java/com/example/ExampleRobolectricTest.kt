package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.runtime.PyDrawOp
import com.example.runtime.PygameSession
import com.example.runtime.PythonInterpreter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    @Test
    fun `ideViewModel exposes pre-1_0 version and handles version-based update check`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(BuildConfig.VERSION_NAME.isNotBlank())
        assertTrue(BuildConfig.VERSION_CODE >= 1)
        val parsedBuildVersion = com.example.update.AppVersion.parseOrNull(
            BuildConfig.VERSION_NAME,
            BuildConfig.VERSION_CODE
        )
        assertNotNull(parsedBuildVersion)

        val fakeUpdater = object : com.example.update.UpdateCheckService {
            override suspend fun checkForUpdates(
                repoSlug: String,
                currentVersion: com.example.update.AppVersion,
                includePreReleases: Boolean
            ): com.example.update.UpdateCheckResult {
                val newer = com.example.update.AppVersion(
                    major = currentVersion.major,
                    minor = currentVersion.minor + 1,
                    patch = 0,
                    versionCode = (currentVersion.versionCode ?: 1) + 100
                )
                return com.example.update.UpdateCheckResult.UpdateAvailable(
                    currentVersion = currentVersion,
                    release = com.example.update.AppReleaseInfo(
                        version = newer,
                        rawTag = newer.formattedTag,
                        releaseName = "PySlate ${newer.formattedTag}",
                        changelog = "Added new modules.",
                        htmlUrl = "https://github.com/henni9000/pyslate/releases/tag/${newer.formattedTag}",
                        apkDownloadUrl = "https://github.com/henni9000/pyslate/releases/download/${newer.formattedTag}/pyslate-${newer.formattedTag}.apk",
                        isPreRelease = newer.isPreOneZero,
                        publishedAt = "2026-12-10"
                    )
                )
            }
        }

        val vm = com.example.viewmodel.IdeViewModel(
            appContext = context,
            initialUserId = null,
            settingsStore = com.example.model.SettingsDataStore(context),
            workspaceRepo = com.example.workspace.WorkspaceRepository(context),
            runtimeManager = com.example.runtime.PythonRuntimeManager(context),
            gitManager = com.example.git.GitRepositoryManager(),
            initialSyncRepository = null,
            updateService = fakeUpdater
        )
        var waitedMs = 0L
        while (!vm.uiState.value.isInitialized && waitedMs < 4000L) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            kotlinx.coroutines.delay(50L)
            waitedMs += 50L
        }

        assertEquals(parsedBuildVersion!!.formattedTag, vm.uiState.value.appVersion.formattedTag)
        assertEquals(BuildConfig.VERSION_CODE, vm.uiState.value.appVersion.versionCode)

        vm.checkForAppUpdates(manual = true)
        var checkWait = 0L
        while (vm.uiState.value.updateState !is com.example.update.UpdateCheckResult.UpdateAvailable && checkWait < 1500L) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            kotlinx.coroutines.delay(30L)
            checkWait += 30L
        }

        assertTrue(vm.uiState.value.updateState is com.example.update.UpdateCheckResult.UpdateAvailable)
        assertTrue(vm.uiState.value.showUpdateDialog)

        val validIntent = vm.createOpenUpdateIntent("https://github.com/henni9000/pyslate/releases/tag/v0.3.0")
        assertEquals(android.content.Intent.ACTION_VIEW, validIntent?.action)
        assertEquals(null, vm.createOpenUpdateIntent("http://insecure.example.com/app.apk"))

        vm.dismissUpdateDialog()
        assertTrue(!vm.uiState.value.showUpdateDialog)
    }

    @Test
    fun `githubUpdateChecker parses releases and detects newer pre-1_0 versions`() {
        val current = com.example.update.AppVersion(0, 2, 0, versionCode = 2)
        val payload = """
            [
              {
                "tag_name": "v0.9.0",
                "name": "Draft v0.9.0",
                "draft": true,
                "prerelease": true,
                "html_url": "https://github.com/henni9000/pyslate/releases/tag/v0.9.0",
                "assets": []
              },
              {
                "tag_name": "v0.3.0-beta.1",
                "name": "PySlate v0.3.0-beta.1",
                "draft": false,
                "prerelease": true,
                "body": "Improved runtime and docs.\nversionCode: 300",
                "published_at": "2026-12-10T10:00:00Z",
                "html_url": "https://github.com/henni9000/pyslate/releases/tag/v0.3.0-beta.1",
                "assets": [
                  {
                    "name": "pyslate-v0.3.0-beta.1-build300.apk",
                    "browser_download_url": "https://github.com/henni9000/pyslate/releases/download/v0.3.0-beta.1/pyslate-v0.3.0-beta.1-build300.apk"
                  }
                ]
              },
              {
                "tag_name": "v0.1.0",
                "name": "PySlate v0.1.0",
                "draft": false,
                "prerelease": true,
                "html_url": "https://github.com/henni9000/pyslate/releases/tag/v0.1.0",
                "assets": []
              }
            ]
        """.trimIndent()

        val withPre = com.example.update.GitHubUpdateChecker.evaluateReleasesPayload(
            jsonPayload = payload,
            currentVersion = current,
            includePreReleases = true
        )
        assertTrue(withPre is com.example.update.UpdateCheckResult.UpdateAvailable)
        val available = withPre as com.example.update.UpdateCheckResult.UpdateAvailable
        assertEquals("v0.3.0-beta.1", available.release.version.formattedTag)
        assertEquals(300, available.release.version.versionCode)
        assertTrue(available.release.apkDownloadUrl?.endsWith(".apk") == true)

        val stableOnly = com.example.update.GitHubUpdateChecker.evaluateReleasesPayload(
            jsonPayload = payload,
            currentVersion = current,
            includePreReleases = false
        )
        assertTrue(stableOnly is com.example.update.UpdateCheckResult.UpToDate)

        assertEquals(null, com.example.update.GitHubUpdateChecker.sanitizeHttpsUrl("http://example.com/a.apk"))
        assertEquals(null, com.example.update.GitHubUpdateChecker.sanitizeHttpsUrl("javascript:alert(1)"))
    }

    @Test
    fun `appUpdateDownloader enqueues safely and background auto-check is non-modal`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testUrl = "https://github.com/henni9000/pyslate/releases/download/v0.3.0/pyslate-v0.3.0.apk"
        val downloadId = com.example.update.AppUpdateDownloader.enqueueApkDownload(
            context = context,
            apkUrl = testUrl,
            versionTag = "v0.3.0"
        )
        assertNotNull(downloadId)
        assertTrue(downloadId!! >= 0)

        // Insecure URLs should be rejected
        val insecureId = com.example.update.AppUpdateDownloader.enqueueApkDownload(
            context = context,
            apkUrl = "http://insecure.site/pyslate.apk",
            versionTag = "v0.3.0"
        )
        assertEquals(null, insecureId)

        assertTrue(com.example.update.AppUpdateDownloader.openBrowserUrl(context, "https://github.com/henni9000/pyslate"))
        assertFalse(com.example.update.AppUpdateDownloader.openBrowserUrl(context, "http://insecure.org"))

        // Test background auto-check vs manual update check
        val dummyRelease = com.example.update.AppReleaseInfo(
            version = com.example.update.AppVersion(0, 3, 0),
            rawTag = "v0.3.0",
            releaseName = "PySlate v0.3.0",
            changelog = "Changelog",
            htmlUrl = "https://github.com/henni9000/pyslate/releases/tag/v0.3.0",
            apkDownloadUrl = testUrl,
            isPreRelease = true,
            publishedAt = "2026-12-10"
        )
        val mockService = object : com.example.update.UpdateCheckService {
            override suspend fun checkForUpdates(
                repoSlug: String,
                currentVersion: com.example.update.AppVersion,
                includePreReleases: Boolean
            ): com.example.update.UpdateCheckResult =
                com.example.update.UpdateCheckResult.UpdateAvailable(currentVersion, dummyRelease)
        }

        val vm = com.example.viewmodel.IdeViewModel(
            appContext = context,
            initialUserId = null,
            settingsStore = com.example.model.SettingsDataStore(context),
            workspaceRepo = com.example.workspace.WorkspaceRepository(context),
            runtimeManager = com.example.runtime.PythonRuntimeManager(context),
            gitManager = com.example.git.GitRepositoryManager(),
            initialSyncRepository = null,
            updateService = mockService
        )

        // Background auto-check: manual = false
        vm.checkForAppUpdates(manual = false)
        var wait = 0L
        while (vm.uiState.value.updateState !is com.example.update.UpdateCheckResult.UpdateAvailable && wait < 1500L) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            kotlinx.coroutines.delay(20L)
            wait += 20L
        }

        assertTrue(vm.uiState.value.updateState is com.example.update.UpdateCheckResult.UpdateAvailable)
        // Background check must NOT pop up the modal dialog automatically
        assertFalse(vm.uiState.value.showUpdateDialog)
        assertTrue(vm.uiState.value.snackbarMessage?.contains("v0.3.0") == true)

        // When user explicitly opens dialog or triggers manual check
        vm.openUpdateDialog()
        assertTrue(vm.uiState.value.showUpdateDialog)
    }
}
