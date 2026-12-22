package de.henni9000

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.henni9000.runtime.PyDrawOp
import de.henni9000.runtime.PygameSession
import de.henni9000.runtime.PythonInterpreter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newTestSettingsStore(context: Context): de.henni9000.model.SettingsDataStore =
        de.henni9000.model.SettingsDataStore(context, tempFolder.newFolder())

    private val noopUpdateService = object : de.henni9000.update.UpdateCheckService {
        override suspend fun checkForUpdates(
            repoSlug: String,
            currentVersion: de.henni9000.update.AppVersion,
            includePreReleases: Boolean
        ): de.henni9000.update.UpdateCheckResult =
            de.henni9000.update.UpdateCheckResult.UpToDate(currentVersion, null)
    }

    private suspend fun awaitUntil(
        timeoutMs: Long = 8_000L,
        stepMs: Long = 25L,
        condition: () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val mainLooperShadow = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        while (!condition() && System.currentTimeMillis() < deadline) {
            mainLooperShadow.idleFor(stepMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            kotlinx.coroutines.delay(15L)
        }
        mainLooperShadow.idle()
    }

    private fun createMeasuredEditor(context: Context): io.github.rosemoe.sora.widget.CodeEditor =
        io.github.rosemoe.sora.widget.CodeEditor(context).apply {
            isEnabled = true
            isFocusable = true
            isFocusableInTouchMode = true
            isEditable = true
            measure(
                android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(600, android.view.View.MeasureSpec.EXACTLY)
            )
            layout(0, 0, 800, 600)
        }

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
        val repo = de.henni9000.workspace.DeviceFileRepository(context)
        val tempDir = Files.createTempDirectory("pyslate_devfiles_").toFile()
        try {
            val pyFile = File(tempDir, "hello.py").apply { writeText("print('hi')\n") }
            val imgFile = File(tempDir, "photo.png").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)) }
            val binFile = File(tempDir, "blob.bin").apply { writeBytes(byteArrayOf(0x00, 0x01, 0x7F, 0x45, 0x4C, 0x46)) }

            assertEquals(de.henni9000.workspace.DeviceFileKind.TEXT, repo.classifyFile(pyFile))
            assertEquals(de.henni9000.workspace.DeviceFileKind.IMAGE, repo.classifyFile(imgFile))
            assertEquals(de.henni9000.workspace.DeviceFileKind.BINARY, repo.classifyFile(binFile))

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
            measure(
                android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(600, android.view.View.MeasureSpec.EXACTLY)
            )
            layout(0, 0, 800, 600)
        }
        editor.setText("x = 1\ny = 2")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val bridge = de.henni9000.ui.components.EditorBridge().apply {
            editorRef = editor
            isReadOnly = false
        }

        editor.setSelection(0, 3)
        assertTrue(
            bridge.applyToolbarAction(
                actionType = de.henni9000.model.ToolbarActionType.INSERT,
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
                actionType = de.henni9000.model.ToolbarActionType.INSERT,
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
                actionType = de.henni9000.model.ToolbarActionType.INDENT,
                textToInsert = "    ",
                tabWidth = 4
            )
        )
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(editor.text.getLineString(1).startsWith("    "))

        assertTrue(
            bridge.applyToolbarAction(
                actionType = de.henni9000.model.ToolbarActionType.PAIR,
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
        val vm = de.henni9000.viewmodel.IdeViewModel(
            appContext = context,
            initialUserId = "google_uid_test_1",
            settingsStore = newTestSettingsStore(context),
            workspaceRepo = de.henni9000.workspace.WorkspaceRepository(context),
            runtimeManager = de.henni9000.runtime.PythonRuntimeManager(context),
            gitManager = de.henni9000.git.GitRepositoryManager(),
            initialSyncRepository = null,
            updateService = noopUpdateService
        )
        try {
            // Wait for workspace bootstrap while pumping MainLooper
            awaitUntil(timeoutMs = 20_000L) { vm.uiState.value.isInitialized }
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
                awaitUntil(timeoutMs = 5_000L) { vm.uiState.value.activeTab?.name == "external_tool.py" }
                assertEquals("external_tool.py", vm.uiState.value.activeTab?.name)
                assertTrue(vm.uiState.value.activeTab?.content?.contains("opened_external_py") == true)
            } finally {
                extDir.deleteRecursively()
            }
        } finally {
            vm.disposeForTest()
        }
    }

    @Test
    fun `editorBridge insertSnippet indents multiline code and viewModel docs hub handles lookup`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val editor = createMeasuredEditor(context)
        editor.setText("def demo():\n    ")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        editor.setSelection(1, 4)
        val bridge = de.henni9000.ui.components.EditorBridge().apply {
            editorRef = editor
            isReadOnly = false
        }
        assertTrue(bridge.insertSnippet("for i in range(3):\n    print(i)"))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("def demo():\n    for i in range(3):\n        print(i)", editor.text.toString())

        val vm = de.henni9000.viewmodel.IdeViewModel(
            appContext = context,
            initialUserId = null,
            settingsStore = newTestSettingsStore(context),
            workspaceRepo = de.henni9000.workspace.WorkspaceRepository(context),
            runtimeManager = de.henni9000.runtime.PythonRuntimeManager(context),
            gitManager = de.henni9000.git.GitRepositoryManager(),
            initialSyncRepository = null,
            updateService = noopUpdateService
        )
        try {
            awaitUntil(timeoutMs = 20_000L) { vm.uiState.value.isInitialized }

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
        } finally {
            vm.disposeForTest()
        }
    }

    @Test
    fun `ideViewModel exposes pre-1_0 version and handles version-based update check`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(BuildConfig.VERSION_NAME.isNotBlank())
        assertTrue(BuildConfig.VERSION_CODE >= 1)
        val parsedBuildVersion = de.henni9000.update.AppVersion.parseOrNull(
            BuildConfig.VERSION_NAME,
            BuildConfig.VERSION_CODE
        )
        assertNotNull(parsedBuildVersion)

        val fakeUpdater = object : de.henni9000.update.UpdateCheckService {
            override suspend fun checkForUpdates(
                repoSlug: String,
                currentVersion: de.henni9000.update.AppVersion,
                includePreReleases: Boolean
            ): de.henni9000.update.UpdateCheckResult {
                val newer = de.henni9000.update.AppVersion(
                    major = currentVersion.major,
                    minor = currentVersion.minor + 1,
                    patch = 0,
                    versionCode = (currentVersion.versionCode ?: 1) + 100,
                    epoch = currentVersion.epoch
                )
                return de.henni9000.update.UpdateCheckResult.UpdateAvailable(
                    currentVersion = currentVersion,
                    release = de.henni9000.update.AppReleaseInfo(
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

        val vm = de.henni9000.viewmodel.IdeViewModel(
            appContext = context,
            initialUserId = null,
            settingsStore = newTestSettingsStore(context),
            workspaceRepo = de.henni9000.workspace.WorkspaceRepository(context),
            runtimeManager = de.henni9000.runtime.PythonRuntimeManager(context),
            gitManager = de.henni9000.git.GitRepositoryManager(),
            initialSyncRepository = null,
            updateService = fakeUpdater
        )
        try {
            awaitUntil(timeoutMs = 20_000L) { vm.uiState.value.isInitialized }

            assertEquals(parsedBuildVersion!!.formattedTag, vm.uiState.value.appVersion.formattedTag)
            assertEquals(BuildConfig.VERSION_CODE, vm.uiState.value.appVersion.versionCode)

            vm.checkForAppUpdates(manual = true)
            awaitUntil(timeoutMs = 5_000L) {
                vm.uiState.value.updateState is de.henni9000.update.UpdateCheckResult.UpdateAvailable
            }

            assertTrue(vm.uiState.value.updateState is de.henni9000.update.UpdateCheckResult.UpdateAvailable)
            assertTrue(vm.uiState.value.showUpdateDialog)

            val validIntent = vm.createOpenUpdateIntent("https://github.com/henni9000/pyslate/releases/tag/v0.3.0")
            assertEquals(android.content.Intent.ACTION_VIEW, validIntent?.action)
            assertEquals(null, vm.createOpenUpdateIntent("http://insecure.example.com/app.apk"))

            vm.dismissUpdateDialog()
            assertTrue(!vm.uiState.value.showUpdateDialog)
        } finally {
            vm.disposeForTest()
        }
    }

    @Test
    fun `githubUpdateChecker parses releases and detects newer pre-1_0 versions`() {
        val current = de.henni9000.update.AppVersion(0, 2, 0, versionCode = 2)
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

        val withPre = de.henni9000.update.GitHubUpdateChecker.evaluateReleasesPayload(
            jsonPayload = payload,
            currentVersion = current,
            includePreReleases = true
        )
        assertTrue(withPre is de.henni9000.update.UpdateCheckResult.UpdateAvailable)
        val available = withPre as de.henni9000.update.UpdateCheckResult.UpdateAvailable
        assertEquals("v0.3.0-beta.1", available.release.version.formattedTag)
        assertEquals(300, available.release.version.versionCode)
        assertTrue(available.release.apkDownloadUrl?.endsWith(".apk") == true)

        val stableOnly = de.henni9000.update.GitHubUpdateChecker.evaluateReleasesPayload(
            jsonPayload = payload,
            currentVersion = current,
            includePreReleases = false
        )
        assertTrue(stableOnly is de.henni9000.update.UpdateCheckResult.UpToDate)

        assertEquals(null, de.henni9000.update.GitHubUpdateChecker.sanitizeHttpsUrl("http://example.com/a.apk"))
        assertEquals(null, de.henni9000.update.GitHubUpdateChecker.sanitizeHttpsUrl("javascript:alert(1)"))
    }

    @Test
    fun `appUpdateDownloader enqueues safely and background auto-check is non-modal`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testUrl = "https://github.com/henni9000/pyslate/releases/download/v0.3.0/pyslate-v0.3.0.apk"
        val downloadId = de.henni9000.update.AppUpdateDownloader.enqueueApkDownload(
            context = context,
            apkUrl = testUrl,
            versionTag = "v0.3.0"
        )
        assertNotNull(downloadId)
        assertTrue(downloadId!! >= 0)

        // Insecure URLs should be rejected
        val insecureId = de.henni9000.update.AppUpdateDownloader.enqueueApkDownload(
            context = context,
            apkUrl = "http://insecure.site/pyslate.apk",
            versionTag = "v0.3.0"
        )
        assertEquals(null, insecureId)

        assertTrue(de.henni9000.update.AppUpdateDownloader.openBrowserUrl(context, "https://github.com/henni9000/pyslate"))
        assertFalse(de.henni9000.update.AppUpdateDownloader.openBrowserUrl(context, "http://insecure.org"))

        // Test background auto-check vs manual update check
        val dummyRelease = de.henni9000.update.AppReleaseInfo(
            version = de.henni9000.update.AppVersion(0, 3, 0),
            rawTag = "v0.3.0",
            releaseName = "PySlate v0.3.0",
            changelog = "Changelog",
            htmlUrl = "https://github.com/henni9000/pyslate/releases/tag/v0.3.0",
            apkDownloadUrl = testUrl,
            isPreRelease = true,
            publishedAt = "2026-12-10"
        )
        val mockService = object : de.henni9000.update.UpdateCheckService {
            override suspend fun checkForUpdates(
                repoSlug: String,
                currentVersion: de.henni9000.update.AppVersion,
                includePreReleases: Boolean
            ): de.henni9000.update.UpdateCheckResult =
                de.henni9000.update.UpdateCheckResult.UpdateAvailable(currentVersion, dummyRelease)
        }

        val vm = de.henni9000.viewmodel.IdeViewModel(
            appContext = context,
            initialUserId = null,
            settingsStore = newTestSettingsStore(context),
            workspaceRepo = de.henni9000.workspace.WorkspaceRepository(context),
            runtimeManager = de.henni9000.runtime.PythonRuntimeManager(context),
            gitManager = de.henni9000.git.GitRepositoryManager(),
            initialSyncRepository = null,
            updateService = mockService
        )
        try {
            awaitUntil(timeoutMs = 20_000L) { vm.uiState.value.isInitialized }

            // Background auto-check: manual = false
            vm.checkForAppUpdates(manual = false)
            awaitUntil(timeoutMs = 5_000L) {
                vm.uiState.value.updateState is de.henni9000.update.UpdateCheckResult.UpdateAvailable
            }

            assertTrue(vm.uiState.value.updateState is de.henni9000.update.UpdateCheckResult.UpdateAvailable)
            // Background check must NOT pop up the modal dialog automatically
            assertFalse(vm.uiState.value.showUpdateDialog)
            assertTrue(vm.uiState.value.snackbarMessage?.contains("v0.3.0") == true)

            // When user explicitly opens dialog or triggers manual check
            vm.openUpdateDialog()
            assertTrue(vm.uiState.value.showUpdateDialog)
        } finally {
            vm.disposeForTest()
        }
    }

    @Test
    fun `pygame runs multi-file Boids sprite simulation with Vector2, rotozoom, gfxdraw, and Color from_hex`() = runBlocking {
        val tempDir = Files.createTempDirectory("pyslate_boids_test_").toFile()
        try {
            val texturesDir = File(tempDir, "textures").apply { mkdirs() }
            val boidBmp = android.graphics.Bitmap.createBitmap(32, 32, android.graphics.Bitmap.Config.ARGB_8888).apply {
                val c = android.graphics.Canvas(this)
                c.drawColor(android.graphics.Color.argb(0, 0, 0, 0))
                val p = android.graphics.Paint().apply { color = android.graphics.Color.WHITE }
                c.drawRect(8f, 8f, 24f, 24f, p)
            }
            java.io.FileOutputStream(File(texturesDir, "boid.png")).use { fos ->
                boidBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos)
            }
            boidBmp.recycle()

            val iconBmp = android.graphics.Bitmap.createBitmap(24, 24, android.graphics.Bitmap.Config.ARGB_8888).apply {
                eraseColor(android.graphics.Color.CYAN)
            }
            java.io.FileOutputStream(File(texturesDir, "icon.png")).use { fos ->
                iconBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos)
            }
            iconBmp.recycle()

            val session = PygameSession()
            val errors = mutableListOf<String>()
            val interpreter = PythonInterpreter(
                workspaceDir = tempDir,
                installedPackages = emptySet(),
                onPrint = { msg, isErr -> if (isErr) errors.add(msg) },
                pygameSession = session
            )

            // Uses the exact constructs from the user's Boids project (Sprite inheritance, super(), Vector2.distance_to,
            // Vector2 != (0, 0), rect.center += ..., rotozoom, gfxdraw.circle, Color.from_hex, Font(None, 25), display.set_icon)
            val boidsScript = """
                import math
                import pygame
                import pygame.gfxdraw
                from os.path import join
                from random import randint

                class Boid(pygame.sprite.Sprite):
                    def __init__(self, groups):
                        super().__init__(groups)
                        self.surf = pygame.image.load(join("textures", "boid.png")).convert_alpha()
                        self.rect = self.surf.get_frect(center = (randint(0, screen_width), randint(0, screen_height)))
                        self.angle = randint(0, 360)
                        self.acceleration = (pygame.math.Vector2(math.sin(math.radians(self.angle)), math.cos(math.radians(self.angle))))
                        self.velocity = pygame.math.Vector2()
                        self.separation = pygame.math.Vector2()
                        self.alignment = pygame.math.Vector2()
                        self.cohesion = pygame.math.Vector2()
                        self.guidance = pygame.math.Vector2()
                        self.max_speed = 10
                        self.turning_speed = 0.7
                        self.view_distance = 50
                        self.wrapscreen = True

                    def update(self, delta_time):
                        index_counter = 0
                        average_position = pygame.math.Vector2(0)
                        average_velocity = pygame.math.Vector2(0)
                        average_distance = pygame.math.Vector2(0)
                        for boid in all_sprites:
                            distance = pygame.math.Vector2.distance_to(pygame.math.Vector2(self.rect.x, self.rect.y), (boid.rect.x, boid.rect.y))
                            if distance <= self.view_distance and boid != self and distance != 0:
                                index_counter += 1
                                average_position += boid.rect.center
                                average_velocity += boid.velocity
                                average_distance += pygame.math.Vector2(boid.rect.x - self.rect.x, boid.rect.y - self.rect.y) / -distance
                            if index_counter != 0 and distance != 0:
                                self.cohesion = (average_position / index_counter) - self.rect.center
                                self.alignment = (average_velocity / index_counter) - self.velocity
                                self.separation = (average_distance / index_counter)
                            if self.cohesion != (0, 0) and self.alignment != (0, 0) and self.separation != (0, 0) and distance != 0:
                                self.cohesion.clamp_magnitude_ip(self.turning_speed)
                                self.alignment.clamp_magnitude_ip(self.turning_speed)

                        if debug_draw:
                            pygame.gfxdraw.circle(screen, int(self.rect.center[0]), int(self.rect.center[1]), self.view_distance, (255, 0, 0))

                        if mouse_guidance:
                            self.guidance = pygame.math.Vector2(pygame.mouse.get_pos()[0] - self.rect.x, pygame.mouse.get_pos()[1] - self.rect.y)
                            self.guidance.clamp_magnitude_ip(self.turning_speed * 4)
                            self.alignment = pygame.math.Vector2(0)
                            self.cohesion = pygame.math.Vector2(0)
                            self.separation = pygame.math.Vector2(0)
                        else:
                            self.guidance = pygame.math.Vector2(0)
                        self.acceleration += (self.separation + self.alignment + self.cohesion) / 3 + self.velocity + self.guidance
                        self.acceleration.clamp_magnitude_ip(self.max_speed)
                        self.velocity += self.acceleration
                        self.velocity.clamp_magnitude_ip(self.max_speed)

                        self.rect.center += self.velocity * 25 * delta_time
                        self.angle = math.degrees(math.atan2(-self.velocity.x, -self.velocity.y))
                        self.image = pygame.transform.rotozoom(self.surf, self.angle - 45, 1)

                        if self.wrapscreen:
                            if self.rect.x > screen_width:
                                self.rect.x -= screen_width
                            elif self.rect.x < 0:
                                self.rect.x += screen_width
                            if self.rect.y > screen_height:
                                self.rect.y -= screen_height
                            elif self.rect.y < 0:
                                self.rect.y += screen_height

                pygame.init()
                screen_width, screen_height = 1280, 720
                screen = pygame.display.set_mode((screen_width, screen_height), pygame.RESIZABLE)
                debug_draw = True
                mouse_guidance = False
                font = pygame.font.Font(None, 25)
                pygame.display.set_caption("Boids Simulation")
                pygame.display.set_icon(pygame.image.load(join("textures", "icon.png")).convert_alpha())
                clock = pygame.time.Clock()
                framerate = pygame.display.get_current_refresh_rate()
                running = True

                all_sprites = pygame.sprite.Group()
                boid_count = 16
                for boids in range(boid_count):
                    Boid(all_sprites)

                frame_i = 0
                while running:
                    delta_time = clock.tick(framerate) / 1000
                    for event in pygame.event.get():
                        if event.type == pygame.QUIT:
                            running = False
                        if event.type == pygame.VIDEORESIZE:
                            screen_width = event.w
                            screen_height = event.h
                            screen = pygame.display.set_mode((screen_width, screen_height), pygame.RESIZABLE)
                        if event.type == pygame.KEYDOWN and event.key == pygame.K_SPACE:
                            debug_draw = not debug_draw
                        if pygame.mouse.get_pressed()[0]:
                            mouse_guidance = True
                        else:
                            mouse_guidance = False

                    debug_fps_surf = font.render("FPS: " + str(round(clock.get_fps(), 0)), True, "magenta")
                    debug_frametime = font.render("ms/Frame: " + str(round(clock.get_time(), 10)), True, "magenta")
                    background_color = pygame.Color.from_hex("#4b6584")
                    screen.fill(background_color)

                    all_sprites.update(delta_time)
                    all_sprites.draw(screen)
                    if debug_draw:
                        screen.blit(debug_fps_surf, (0, 0))
                        screen.blit(debug_frametime, (0, 15))
                    pygame.display.update()
                    frame_i += 1
                    if frame_i >= 3:
                        running = False

                pygame.quit()
            """.trimIndent()

            interpreter.executeScript("main.py", boidsScript)
            assertTrue("Expected no stderr output, got: $errors", errors.isEmpty())

            val frame = session.frameState.value
            assertEquals("Boids Simulation", frame.title)
            assertEquals(1280, frame.width)
            assertEquals(720, frame.height)
            assertNotNull("Display icon bitmap should be loaded", frame.iconBitmap)
            assertTrue("Expected 3+ rendered frames", frame.frameCount >= 3L)
            assertTrue("Expected rotated sprite bitmaps", frame.ops.count { it is PyDrawOp.DrawBitmap } == 16)
            assertTrue("Expected debug gfxdraw circles", frame.ops.any { it is PyDrawOp.Circle })
            assertTrue("Expected HUD text renders", frame.ops.count { it is PyDrawOp.Text } >= 2)

            val rendered = session.getCurrentSurfaceSnapshot()?.renderToBitmap()
            assertNotNull(rendered)
            assertEquals(1280, rendered!!.width)
            assertEquals(720, rendered.height)
            assertEquals(android.graphics.Color.parseColor("#4b6584"), rendered.getPixel(1279, 719))
            rendered.recycle()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `workspaceRepository supports folder import, zip project import, ZipSlip guard, project management, and boids starter`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = de.henni9000.workspace.WorkspaceRepository(context)
        repo.workspacesRoot.listFiles()?.forEach { it.deleteRecursively() }

        val starter = repo.ensureStarterProject()
        assertTrue(File(starter, "main.py").exists())

        // 1. Create Boids starter inside a project and verify multi-file layout + png assets
        val boidsProj = repo.createLocalProject("boids_demo", populateStarter = false)
        val (boidsEntry, boidsRes) = repo.createPygameBoidsStarter(boidsProj)
        assertEquals("main.py", boidsEntry.relativePath)
        assertEquals(3, boidsRes.importedFiles)
        assertTrue(File(boidsProj, "textures/boid.png").exists())
        assertTrue(File(boidsProj, "textures/icon.png").exists())

        // 2. Import nested external folder (preserving root folder name & skipping __pycache__)
        val externalSrc = Files.createTempDirectory("pyslate_ext_src_").toFile()
        try {
            val texturesSrc = File(externalSrc, "assets_pack").apply { mkdirs() }
            File(texturesSrc, "hero.png").writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
            File(texturesSrc, "sub").apply { mkdirs() }
            File(texturesSrc, "sub/config.json").writeText("{\"speed\": 10}\n")
            File(texturesSrc, "__pycache__").apply { mkdirs() }
            File(texturesSrc, "__pycache__/skip.pyc").writeText("ignored")

            val importRes = repo.importDeviceEntry(boidsProj, texturesSrc, targetSubdir = "", preserveFolderName = true)
            assertEquals(2, importRes.importedFiles)
            assertTrue(File(boidsProj, "assets_pack/hero.png").exists())
            assertTrue(File(boidsProj, "assets_pack/sub/config.json").exists())
            assertFalse(File(boidsProj, "assets_pack/__pycache__").exists())
        } finally {
            externalSrc.deleteRecursively()
        }

        // 3. Import ZIP archive as new project (strips top wrapper folder & blocks ZipSlip)
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("space-shooter-main/main.py"))
            zos.write("print('space')\n".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(java.util.zip.ZipEntry("space-shooter-main/textures/ship.png"))
            zos.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
            zos.closeEntry()
            zos.putNextEntry(java.util.zip.ZipEntry("../../escape.txt"))
            zos.write("blocked".toByteArray())
            zos.closeEntry()
        }
        val (zipProjDir, zipRes) = repo.importZipBytes(
            targetDir = repo.workspacesRoot,
            zipBytes = baos.toByteArray(),
            projectNameHint = "fallback_name",
            asNewProject = true
        )
        assertEquals("space-shooter-main", zipProjDir.name)
        assertEquals(2, zipRes.importedFiles)
        assertEquals("main.py", zipRes.firstEntryFile?.relativePath)
        assertTrue(File(zipProjDir, "main.py").exists())
        assertTrue(File(zipProjDir, "textures/ship.png").exists())
        assertTrue(zipRes.warnings.isNotEmpty())
        assertFalse(File(repo.workspacesRoot.parentFile, "escape.txt").exists())

        // 4. Summaries, Rename, and Delete guard
        val summaries = repo.listProjectSummaries()
        assertTrue(summaries.any { it.name == "boids_demo" && it.fileCount >= 5 && it.entryScript == "main.py" })
        assertTrue(summaries.any { it.name == "space-shooter-main" })

        val renamed = repo.renameLocalProject("space-shooter-main", "space_shooter_v2")
        assertNotNull(renamed)
        assertTrue(File(renamed!!, "main.py").exists())
        assertTrue(repo.deleteLocalProject("space_shooter_v2"))
        assertTrue(repo.deleteLocalProject("boids_demo"))
        // Cannot delete the last remaining project
        assertFalse(repo.deleteLocalProject("pyslate_starter"))
    }

    @Test
    fun `appUpdateDownloader validates APK header, builds FileProvider install intent, and routes unknown-sources settings`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cacheUpdates = de.henni9000.update.AppUpdateDownloader.updateCacheDir(context)
        val validApk = File(cacheUpdates, "PySlate-v0.4.0-test.apk")
        val invalidApk = File(cacheUpdates, "PySlate-invalid.apk")
        val tinyFile = File(cacheUpdates, "PySlate-tiny.apk")

        try {
            val zipBytes = ByteArray(128).apply {
                this[0] = 0x50 // P
                this[1] = 0x4B // K
                this[2] = 0x03
                this[3] = 0x04
            }
            validApk.writeBytes(zipBytes)
            assertTrue(de.henni9000.update.AppUpdateDownloader.isValidApkArchive(validApk))

            invalidApk.writeBytes("<html><body>Not an APK</body></html>".repeat(4).toByteArray())
            assertFalse(de.henni9000.update.AppUpdateDownloader.isValidApkArchive(invalidApk))

            tinyFile.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04))
            assertFalse(de.henni9000.update.AppUpdateDownloader.isValidApkArchive(tinyFile))

            val installIntent = de.henni9000.update.AppUpdateDownloader.createInstallApkIntent(context, validApk)
            assertNotNull(installIntent)
            assertEquals(android.content.Intent.ACTION_VIEW, installIntent!!.action)
            assertEquals("application/vnd.android.package-archive", installIntent.type)
            assertEquals("content", installIntent.data?.scheme)
            assertEquals("${context.packageName}.fileprovider", installIntent.data?.authority)
            assertTrue((installIntent.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

            val settingsIntent = de.henni9000.update.AppUpdateDownloader.createUnknownSourcesSettingsIntent(context)
            assertEquals(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, settingsIntent.action)
            assertEquals(context.packageName, settingsIntent.data?.schemeSpecificPart)

            val httpReject = de.henni9000.update.AppUpdateDownloader.downloadApkToCache(
                context = context,
                apkUrl = "http://insecure.example.com/app.apk",
                versionTag = "v0.4.0",
                onProgress = { _, _ -> }
            )
            assertTrue(httpReject.isFailure)
        } finally {
            validApk.delete()
            invalidApk.delete()
            tinyFile.delete()
        }
    }

    @Test
    fun `ideViewModel handles direct APK download, permission resume, failure on invalid archive, and cancellation`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempApk = File.createTempFile("pyslate_fake_update_", ".apk", context.cacheDir)
        tempApk.writeBytes(ByteArray(128).apply {
            this[0] = 0x50
            this[1] = 0x4B
            this[2] = 0x03
            this[3] = 0x04
        })

        try {
            var canInstall = false
            var isArchiveValid = true
            var launchedInstallerCount = 0
            var hangDownload = false

            val fakeInstaller = object : de.henni9000.update.ApkPackageInstaller {
                override suspend fun downloadApkToCache(
                    context: Context,
                    apkUrl: String,
                    versionTag: String,
                    onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
                ): Result<File> {
                    onProgress(256_000L, 1_024_000L)
                    if (hangDownload) {
                        kotlinx.coroutines.delay(5_000L)
                    }
                    onProgress(1_024_000L, 1_024_000L)
                    return Result.success(tempApk)
                }

                override fun isValidApkArchive(file: File): Boolean = isArchiveValid

                override fun canRequestPackageInstalls(context: Context): Boolean = canInstall

                override fun launchApkInstaller(context: Context, apkFile: File): Boolean {
                    launchedInstallerCount += 1
                    return true
                }

                override suspend fun saveApkToPublicDownloads(
                    context: Context,
                    sourceApkFile: File,
                    versionTag: String
                ): Result<String> = Result.success("Downloads/PySlate-$versionTag.apk")
            }

            val fastUpdateService = object : de.henni9000.update.UpdateCheckService {
                override suspend fun checkForUpdates(
                    repoSlug: String,
                    currentVersion: de.henni9000.update.AppVersion,
                    includePreReleases: Boolean
                ): de.henni9000.update.UpdateCheckResult =
                    de.henni9000.update.UpdateCheckResult.UpToDate(currentVersion, null)
            }

            val vm = de.henni9000.viewmodel.IdeViewModel(
                appContext = context,
                initialUserId = null,
                settingsStore = newTestSettingsStore(context),
                workspaceRepo = de.henni9000.workspace.WorkspaceRepository(context),
                runtimeManager = de.henni9000.runtime.PythonRuntimeManager(context),
                gitManager = de.henni9000.git.GitRepositoryManager(),
                initialSyncRepository = null,
                updateService = fastUpdateService,
                apkInstaller = fakeInstaller
            )
            try {
                awaitUntil(timeoutMs = 20_000L) { vm.uiState.value.isInitialized }
                assertTrue(vm.uiState.value.isInitialized)

                // 1. Download succeeds, verification passes, permission is missing -> NeedsInstallPermission
                val apkUrl = "https://github.com/henni9000/pyslate/releases/download/v0.4.0/pyslate-v0.4.0.apk"
                vm.startDirectApkUpdate(context, apkUrl, "v0.4.0")
                awaitUntil(timeoutMs = 8_000L) {
                    vm.uiState.value.apkInstallState is de.henni9000.update.ApkInstallState.NeedsInstallPermission
                }
                assertTrue(vm.uiState.value.showUpdateDialog)
                assertTrue(vm.uiState.value.apkInstallState is de.henni9000.update.ApkInstallState.NeedsInstallPermission)
                assertEquals(0, launchedInstallerCount)

                // 2. User grants unknown-sources permission and returns -> installer launches automatically
                canInstall = true
                vm.onUnknownSourcesSettingsReturned(context)
                awaitUntil(timeoutMs = 8_000L) {
                    vm.uiState.value.apkInstallState is de.henni9000.update.ApkInstallState.InstallerOpened
                }
                assertTrue(vm.uiState.value.apkInstallState is de.henni9000.update.ApkInstallState.InstallerOpened)
                assertEquals(1, launchedInstallerCount)

                // 3. Corrupted archive transitions cleanly to Failed
                isArchiveValid = false
                vm.startDirectApkUpdate(context, apkUrl, "v0.4.0")
                awaitUntil(timeoutMs = 8_000L) {
                    vm.uiState.value.apkInstallState is de.henni9000.update.ApkInstallState.Failed
                }
                assertTrue(vm.uiState.value.apkInstallState is de.henni9000.update.ApkInstallState.Failed)

                // 4. Cancel in-flight download resets state to Idle
                hangDownload = true
                vm.startDirectApkUpdate(context, apkUrl, "v0.4.0")
                awaitUntil(timeoutMs = 5_000L) {
                    vm.uiState.value.apkInstallState is de.henni9000.update.ApkInstallState.Downloading
                }
                assertTrue(vm.uiState.value.apkInstallState is de.henni9000.update.ApkInstallState.Downloading)
                vm.cancelApkUpdateDownload()
                assertTrue(vm.uiState.value.apkInstallState is de.henni9000.update.ApkInstallState.Idle)
            } finally {
                vm.disposeForTest()
            }
        } finally {
            tempApk.delete()
        }
    }

    @Test
    fun `ideViewModel routes cross-epoch update to SavedToDownloads without launching installer`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempApk = File.createTempFile("pyslate_epoch_update_", ".apk", context.cacheDir)
        tempApk.writeBytes(ByteArray(128).apply {
            this[0] = 0x50
            this[1] = 0x4B
            this[2] = 0x03
            this[3] = 0x04
        })

        try {
            var launchedInstallerCount = 0
            var savedDownloadsCount = 0
            val fakeInstaller = object : de.henni9000.update.ApkPackageInstaller {
                override suspend fun downloadApkToCache(
                    context: Context,
                    apkUrl: String,
                    versionTag: String,
                    onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
                ): Result<File> {
                    onProgress(512_000L, 512_000L)
                    return Result.success(tempApk)
                }

                override fun isValidApkArchive(file: File): Boolean = true
                override fun canRequestPackageInstalls(context: Context): Boolean = true
                override fun launchApkInstaller(context: Context, apkFile: File): Boolean {
                    launchedInstallerCount += 1
                    return true
                }

                override suspend fun saveApkToPublicDownloads(
                    context: Context,
                    sourceApkFile: File,
                    versionTag: String
                ): Result<String> {
                    savedDownloadsCount += 1
                    return Result.success("Downloads/PySlate-$versionTag.apk")
                }
            }

            val epochReleaseService = object : de.henni9000.update.UpdateCheckService {
                override suspend fun checkForUpdates(
                    repoSlug: String,
                    currentVersion: de.henni9000.update.AppVersion,
                    includePreReleases: Boolean
                ): de.henni9000.update.UpdateCheckResult {
                    val nextEpoch = de.henni9000.update.AppVersion(0, 7, 0, epoch = "b")
                    return de.henni9000.update.UpdateCheckResult.UpdateAvailable(
                        currentVersion = de.henni9000.update.AppVersion(0, 6, 0, epoch = "a"),
                        release = de.henni9000.update.AppReleaseInfo(
                            version = nextEpoch,
                            rawTag = "v0.7.0_b",
                            releaseName = "v0.7.0_b",
                            changelog = "Breaking epoch b",
                            htmlUrl = "https://github.com/henni9000/pyslate/releases/tag/v0.7.0_b",
                            apkDownloadUrl = "https://github.com/henni9000/pyslate/releases/download/v0.7.0_b/pyslate-v0.7.0_b.apk",
                            isPreRelease = true,
                            publishedAt = "2026-12-13",
                            updateNotice = "Manual reinstall required."
                        )
                    )
                }
            }

            val vm = de.henni9000.viewmodel.IdeViewModel(
                appContext = context,
                initialUserId = null,
                settingsStore = newTestSettingsStore(context),
                workspaceRepo = de.henni9000.workspace.WorkspaceRepository(context),
                runtimeManager = de.henni9000.runtime.PythonRuntimeManager(context),
                gitManager = de.henni9000.git.GitRepositoryManager(),
                initialSyncRepository = null,
                updateService = epochReleaseService,
                apkInstaller = fakeInstaller
            )
            try {
                awaitUntil(timeoutMs = 20_000L) { vm.uiState.value.isInitialized }
                assertTrue(vm.uiState.value.isInitialized)

                vm.checkForAppUpdates(manual = true)
                awaitUntil(timeoutMs = 5_000L) {
                    vm.uiState.value.updateState is de.henni9000.update.UpdateCheckResult.UpdateAvailable
                }
                assertTrue(vm.uiState.value.updateState is de.henni9000.update.UpdateCheckResult.UpdateAvailable)

                // Even if startDirectApkUpdate is triggered, cross-epoch guard routes to Downloads-only
                vm.startDirectApkUpdate(
                    context,
                    "https://github.com/henni9000/pyslate/releases/download/v0.7.0_b/pyslate-v0.7.0_b.apk",
                    "v0.7.0_b"
                )
                awaitUntil(timeoutMs = 8_000L) {
                    vm.uiState.value.apkInstallState is de.henni9000.update.ApkInstallState.SavedToDownloads
                }

                val savedState = vm.uiState.value.apkInstallState as? de.henni9000.update.ApkInstallState.SavedToDownloads
                assertTrue(savedState != null)
                assertEquals("PySlate-v0.7.0_b.apk", savedState?.fileName)
                assertEquals(1, savedDownloadsCount)
                assertEquals(0, launchedInstallerCount)

                val releaseJson = """
                    [
                      {
                        "tag_name": "v0.6.0_a",
                        "name": "v0.6.0_a",
                        "prerelease": true,
                        "draft": false,
                        "html_url": "https://github.com/henni9000/pyslate/releases/tag/v0.6.0_a",
                        "published_at": "2026-12-13T12:00:00Z",
                        "body": "Private signing transition",
                        "assets": [
                          {
                            "name": "pyslate-v0.6.0_a-build600.apk",
                            "browser_download_url": "https://github.com/henni9000/pyslate/releases/download/v0.6.0_a/pyslate-v0.6.0_a-build600.apk"
                          },
                          {
                            "name": "UPDATE_NOTICE.md",
                            "browser_download_url": "https://github.com/henni9000/pyslate/releases/download/v0.6.0_a/UPDATE_NOTICE.md"
                          }
                        ]
                      }
                    ]
                """.trimIndent()
                val parsedReleases = de.henni9000.update.GitHubUpdateChecker.parseReleasesJson(releaseJson, includePreReleases = true)
                assertEquals(1, parsedReleases.size)
                assertEquals("a", parsedReleases.first().version.normalizedEpoch)
                assertEquals(
                    "https://github.com/henni9000/pyslate/releases/download/v0.6.0_a/UPDATE_NOTICE.md",
                    parsedReleases.first().noticeAssetUrl
                )
            } finally {
                vm.disposeForTest()
            }
        } finally {
            tempApk.delete()
        }
    }

    @Test
    fun `workspace and deviceFileRepository guard against self-nested copy, non-zip payloads, and non-regular files`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = de.henni9000.workspace.WorkspaceRepository(context)
        val devRepo = de.henni9000.workspace.DeviceFileRepository(context)

        val tempDir = Files.createTempDirectory("pyslate_safety_").toFile()
        try {
            // 1. DeviceFileRepository safely refuses non-regular files / directories
            assertEquals(de.henni9000.workspace.DeviceFileKind.BINARY, devRepo.classifyFile(tempDir))
            assertTrue(devRepo.readTextPreview(tempDir).isFailure)
            assertEquals("<unreadable or special device file>", devRepo.readHexDump(tempDir))

            // 2. Copying an ancestor folder into itself or subfolder is cleanly blocked
            val projDir = repo.createLocalProject("self_nest_proj", populateStarter = true)
            val subDest = File(projDir, "nested").apply { mkdirs() }
            val selfRes = repo.importDeviceEntry(subDest, projDir, preserveFolderName = false)
            assertEquals(0, selfRes.importedFiles)
            assertTrue(selfRes.warnings.any { it.contains("Cannot copy folder") })

            // 3. Invalid ZIP payload fails with clear message rather than crashing
            val badZipRes = runCatching {
                repo.importZipBytes(repo.workspacesRoot, "not a zip archive".toByteArray(), "bad_zip", asNewProject = true)
            }
            assertTrue(badZipRes.isFailure)
            repo.deleteLocalProject("self_nest_proj")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `editorBridge debounce flush preserves edits across tabs without clobbering`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val editor = createMeasuredEditor(context)
        val flushed = mutableListOf<String>()
        val bridge = de.henni9000.ui.components.EditorBridge().apply {
            editorRef = editor
            isReadOnly = false
        }

        // Initial sync sets text for tab A
        bridge.syncTextFromState("a.py", "x = 1")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("x = 1", editor.text.toString())

        // Simulate pending local edit that hasn't flushed to ViewModel yet
        editor.setText("x = 42")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        bridge.hasPendingLocalEdit = true
        bridge.setPendingFlushAction {
            val txt = editor.text.toString()
            bridge.hasPendingLocalEdit = false
            bridge.lastSyncedOrReportedText = txt
            flushed.add(txt)
        }

        // Stale ViewModel state re-emission for same tab must NOT clobber newer typing
        bridge.syncTextFromState("a.py", "x = 1")
        assertEquals("x = 42", editor.text.toString())

        // Flushing pushes the pending edit immediately before Run/Save/Tab switch
        bridge.flushPendingContentChange()
        assertEquals(listOf("x = 42"), flushed)
        assertFalse(bridge.hasPendingLocalEdit)

        // Switching to tab B loads tab B cleanly
        bridge.syncTextFromState("b.py", "y = 99")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("b.py", bridge.boundTabId)
        assertEquals("y = 99", editor.text.toString())
    }

    @Test
    fun `pythonDiagnosticsEngine precompiled lint detects syntax, style, and unused imports`() {
        val sample = """
            import os
            import math
            def broken(x)
                return math.sqrt(x)
            try:
                pass
            except:
                if x == None:
                    pass
        """.trimIndent()

        val issues = de.henni9000.editor.PythonDiagnosticsEngine.lintPython("demo.py", sample, ruffEnabled = true)
        assertTrue(issues.any { it.code == "E999" && it.line == 3 })
        assertTrue(issues.any { it.code == "E722" && it.line == 7 })
        assertTrue(issues.any { it.code == "E711" && it.line == 8 })
        assertTrue(issues.any { it.code == "F401" && it.message.contains("'os'") })
        assertFalse(issues.any { it.code == "F401" && it.message.contains("'math'") })

        val missing = de.henni9000.editor.PythonDiagnosticsEngine.detectMissingAutoImports("print(json.dumps({'ok': True}))")
        assertEquals(listOf("json"), missing)
    }

    @Test
    fun `ideViewModel toggles bottom pane cleanly without losing collapsed rail state`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = de.henni9000.viewmodel.IdeViewModel(
            appContext = context,
            initialUserId = null,
            settingsStore = newTestSettingsStore(context),
            workspaceRepo = de.henni9000.workspace.WorkspaceRepository(context),
            runtimeManager = de.henni9000.runtime.PythonRuntimeManager(context),
            gitManager = de.henni9000.git.GitRepositoryManager(),
            initialSyncRepository = null,
            updateService = noopUpdateService
        )
        try {
            awaitUntil(timeoutMs = 20_000L) { vm.uiState.value.isInitialized }
            assertTrue(vm.uiState.value.isBottomPaneExpanded)
            vm.toggleBottomPaneExpanded()
            assertFalse(vm.uiState.value.isBottomPaneExpanded)
            vm.selectBottomPaneTab(de.henni9000.model.BottomPaneTab.TERMINAL)
            assertTrue(vm.uiState.value.isBottomPaneExpanded)
            assertEquals(de.henni9000.model.BottomPaneTab.TERMINAL, vm.uiState.value.bottomPaneTab)
        } finally {
            vm.disposeForTest()
        }
    }

    @Test
    fun `workspaceRepository live search and replace syncs open tabs, wholeWord, regex, and scope`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = de.henni9000.workspace.WorkspaceRepository(context)
        val projDir = repo.createLocalProject("search_pro_test", populateStarter = false)
        try {
            File(projDir, "a.py").writeText("score = 10\nscoreboard = 99\n")
            File(projDir, "b.py").writeText("score = 20\n")
            val tree = repo.buildLocalTree(projDir)

            // Unsaved in-memory tab edit should take precedence over disk
            val openTabsMap = mapOf("a.py" to "score = 42\nscoreboard = 99\nscore_total = score * 2\n")

            // 1. Whole-word search in current file ignores scoreboard and score_total
            val fileMatches = repo.searchInWorkspace(
                nodes = tree,
                query = "score",
                useRegex = false,
                caseSensitive = true,
                wholeWord = true,
                scope = de.henni9000.model.SearchScope.CURRENT_FILE,
                targetRelativePath = "a.py",
                openTabsMap = openTabsMap
            )
            assertEquals(2, fileMatches.size) // line 1 "score", line 3 "score" (not score_total or scoreboard)
            assertTrue(fileMatches.all { it.relativePath == "a.py" && it.matchedText == "score" })
            assertEquals(1, fileMatches.first().lineNumber)
            assertEquals(1, fileMatches.first().startColumn)

            // 2. Workspace-wide replace writes disk AND returns updatedOpenTabContents
            val repRes = repo.replaceInWorkspace(
                nodes = tree,
                query = "score",
                replacement = "points",
                useRegex = false,
                caseSensitive = true,
                wholeWord = true,
                scope = de.henni9000.model.SearchScope.WORKSPACE,
                openTabsMap = openTabsMap
            )
            assertEquals(2, repRes.filesChanged)
            assertEquals(3, repRes.matchesReplaced)
            assertTrue(repRes.updatedOpenTabContents["a.py"]?.contains("points = 42") == true)
            assertTrue(repRes.updatedOpenTabContents["a.py"]?.contains("scoreboard = 99") == true)
            assertEquals("points = 20\n", File(projDir, "b.py").readText())
        } finally {
            repo.deleteLocalProject("search_pro_test")
        }
    }

    @Test
    fun `codeCheckpointManager deduplicates auto snapshots, enforces retention, and computes diffs`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mgr = de.henni9000.checkpoint.CodeCheckpointManager(context)
        val projectName = "cp_test_${System.currentTimeMillis()}"

        val cp1 = mgr.createCheckpoint(
            projectName = projectName,
            label = "Auto main.py",
            targetFileRelativePath = "main.py",
            fileContent = "x = 1\ny = 2\n",
            isManual = false
        )
        // Identical auto checkpoint is deduplicated
        val cp1Dup = mgr.createCheckpoint(
            projectName = projectName,
            label = "Auto main.py",
            targetFileRelativePath = "main.py",
            fileContent = "x = 1\ny = 2\n",
            isManual = false
        )
        assertEquals(cp1.id, cp1Dup.id)

        // Manual checkpoint is never deduplicated or pruned with auto list
        val cpManual = mgr.createCheckpoint(
            projectName = projectName,
            label = "Before refactor",
            targetFileRelativePath = "main.py",
            fileContent = "x = 10\ny = 2\nz = 3\n",
            isManual = true
        )
        val all = mgr.listCheckpoints(projectName)
        assertEquals(2, all.size)
        assertEquals("x = 10\ny = 2\nz = 3\n", mgr.getSnapshotContent(projectName, cpManual.id))

        val diff = mgr.computeDiff("x = 1\ny = 2", "x = 10\ny = 2\nz = 3")
        assertTrue(diff.any { it.type == de.henni9000.checkpoint.DiffType.DELETED && it.text.contains("x = 1") })
        assertTrue(diff.any { it.type == de.henni9000.checkpoint.DiffType.ADDED && it.text.contains("z = 3") })
        assertTrue(diff.any { it.type == de.henni9000.checkpoint.DiffType.SAME && it.text.contains("y = 2") })

        mgr.deleteCheckpoint(projectName, cp1.id)
        mgr.deleteCheckpoint(projectName, cpManual.id)
    }

    @Test
    fun `importResolver offline connectivity guard blocks downloads cleanly without fake packages`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val shadowCm = org.robolectric.Shadows.shadowOf(cm)
        shadowCm.setDefaultNetworkActive(false)
        @Suppress("DEPRECATION")
        shadowCm.setActiveNetworkInfo(null)

        assertFalse(de.henni9000.runtime.ImportResolver.checkConnectivity(context))
        val warnings = de.henni9000.runtime.ImportResolver.analyzePackageCompatibility(
            context = context,
            packageName = "numpy",
            version = "2.1.0",
            installedPackages = emptyList()
        )
        assertTrue(warnings.any { it.kind == de.henni9000.model.CompatibilityWarningKind.OFFLINE })

        val vm = de.henni9000.viewmodel.IdeViewModel(
            appContext = context,
            initialUserId = null,
            settingsStore = newTestSettingsStore(context),
            workspaceRepo = de.henni9000.workspace.WorkspaceRepository(context),
            runtimeManager = de.henni9000.runtime.PythonRuntimeManager(context),
            gitManager = de.henni9000.git.GitRepositoryManager(),
            initialSyncRepository = null,
            updateService = noopUpdateService
        )
        try {
            awaitUntil(timeoutMs = 20_000L) { vm.uiState.value.isInitialized }
            vm.refreshConnectivity()
            assertFalse(vm.uiState.value.isOnline)
            val beforePkgCount = vm.uiState.value.activeEnv?.packages?.size ?: 0
            vm.installPackageByName("requests")
            assertTrue(vm.uiState.value.snackbarMessage?.contains("No internet") == true)
            assertEquals(beforePkgCount, vm.uiState.value.activeEnv?.packages?.size ?: 0)
        } finally {
            vm.disposeForTest()
        }
    }

    @Test
    fun `extensionManager sideloads ZIP extension and executes python pre_save hook`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val extMgr = de.henni9000.extension.ExtensionManager(context)
        val extId = "test_banner_hook"
        try {
            val baos = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("$extId/manifest.json"))
                zos.write(
                    """
                    {
                      "id": "$extId",
                      "name": "Banner Hook",
                      "version": "1.0.0",
                      "description": "Adds header comment on save",
                      "capabilities": ["PYTHON_HOOK", "SNIPPETS"],
                      "permissions": ["editor.read", "editor.write"]
                    }
                    """.trimIndent().toByteArray()
                )
                zos.closeEntry()

                zos.putNextEntry(java.util.zip.ZipEntry("$extId/hooks.py"))
                zos.write(
                    """
                    def on_pre_save(file_path, content):
                        return "# saved: " + file_path + "\n" + content
                    """.trimIndent().toByteArray()
                )
                zos.closeEntry()

                zos.putNextEntry(java.util.zip.ZipEntry("$extId/snippets.json"))
                zos.write("""[{"trigger":"hdr","title":"Header","code":"# header\n"}]""".toByteArray())
                zos.closeEntry()
            }

            assertTrue(extMgr.installExtensionFromZip(baos.toByteArray().inputStream()))
            val listed = extMgr.listInstalledExtensions(emptySet())
            assertTrue(listed.any { it.id == extId && it.source == de.henni9000.model.ExtensionSource.LOCAL })

            val transformed = extMgr.applyEnabledPreSaveHooks(setOf(extId), "app.py", "print(1)\n")
            assertEquals("# saved: app.py\nprint(1)\n", transformed)

            val snippets = extMgr.loadEnabledExtensionSnippets(setOf(extId))
            assertTrue(snippets.any { it.first == "hdr" })
        } finally {
            extMgr.uninstallExtension(extId)
        }
    }

    @Test
    fun `extensionManager sandbox blocks android network modules and outside workspace paths`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val extMgr = de.henni9000.extension.ExtensionManager(context)
        val workspaceDir = Files.createTempDirectory("pyslate_ext_ws_").toFile()
        val outsideDir = Files.createTempDirectory("pyslate_ext_out_").toFile()
        val secretOutsideFile = File(outsideDir, "secret.txt").apply { writeText("TOP_SECRET_VALUE") }
        File(workspaceDir, "note.txt").writeText("inside-ok")
        runCatching {
            Files.createSymbolicLink(File(workspaceDir, "escape_link.txt").toPath(), secretOutsideFile.toPath())
        }

        val extId = "test_sandbox_probe"
        try {
            val baos = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("$extId/manifest.json"))
                zos.write(
                    """
                    {
                      "id": "$extId",
                      "name": "Sandbox Probe",
                      "version": "1.0.0",
                      "description": "Verifies hook confinement",
                      "capabilities": ["PYTHON_HOOK"],
                      "permissions": ["editor.read", "editor.write", "workspace.read"]
                    }
                    """.trimIndent().toByteArray()
                )
                zos.closeEntry()

                zos.putNextEntry(java.util.zip.ZipEntry("$extId/hooks.py"))
                zos.write(
                    """
                    import re
                    import json

                    def on_pre_save(file_path, content):
                        results = []
                        for mod in ("android", "requests", "urllib", "urllib.request", "socket", "ssl", "http", "os", "sys", "pathlib", "sqlite3", "shutil", "glob", "pygame", "PIL", "logging", "local_helper"):
                            try:
                                __import__(mod)
                                results.append(mod + ":ALLOWED")
                            except PermissionError:
                                results.append(mod + ":BLOCKED")
                            except Exception as e:
                                results.append(mod + ":OTHER:" + str(e))

                        try:
                            with open("${secretOutsideFile.absolutePath.replace("\\", "/")}", "r") as f:
                                results.append("abs:" + f.read())
                        except PermissionError:
                            results.append("abs:BLOCKED")

                        try:
                            with open("../${outsideDir.name}/secret.txt", "r") as f:
                                results.append("rel:" + f.read())
                        except PermissionError:
                            results.append("rel:BLOCKED")

                        try:
                            with open("escape_link.txt", "r") as f:
                                results.append("sym:" + f.read())
                        except PermissionError:
                            results.append("sym:BLOCKED")

                        try:
                            with open("../${workspaceDir.name}_evil/sibling.txt", "r") as f:
                                results.append("sib:" + f.read())
                        except PermissionError:
                            results.append("sib:BLOCKED")

                        with open("note.txt", "r") as f:
                            results.append("ws:" + f.read().strip())

                        results.append("allow_re:" + str(bool(re.match(r"^[a-z]+$", "abc"))))
                        results.append("allow_json:" + json.dumps({"ok": 1}))
                        return "|".join(results)
                    """.trimIndent().toByteArray()
                )
                zos.closeEntry()
            }

            File(workspaceDir, "local_helper.py").writeText("SECRET_IN_WS = 42\n")
            val siblingPrefixDir = File(workspaceDir.parentFile, workspaceDir.name + "_evil").apply { mkdirs() }
            File(siblingPrefixDir, "sibling.txt").writeText("SIBLING_LEAK")
            try {
                assertTrue(extMgr.installExtensionFromZip(baos.toByteArray().inputStream()))
                val out = extMgr.applyEnabledPreSaveHooks(
                    enabledExtensionIds = setOf(extId),
                    filePath = "main.py",
                    content = "pass",
                    workspaceDir = workspaceDir
                )
                for (blockedMod in listOf("android", "requests", "urllib", "urllib.request", "socket", "ssl", "http", "os", "sys", "pathlib", "sqlite3", "shutil", "glob", "pygame", "PIL", "logging", "local_helper")) {
                    assertTrue("$blockedMod should fail with PermissionError: $out", out.contains("$blockedMod:BLOCKED"))
                }
                assertTrue("absolute outside read must be blocked: $out", out.contains("abs:BLOCKED"))
                assertTrue("traversal outside read must be blocked: $out", out.contains("rel:BLOCKED"))
                assertTrue("symlink escape read must be blocked: $out", out.contains("sym:BLOCKED"))
                assertTrue("sibling-prefix read must be blocked: $out", out.contains("sib:BLOCKED"))
                assertFalse("sibling secret leaked into hook output", out.contains("SIBLING_LEAK"))
                assertTrue("inside workspace read should work: $out", out.contains("ws:inside-ok"))
                assertTrue("allowlisted re should work: $out", out.contains("allow_re:True"))
                assertTrue("allowlisted json should work: $out", out.contains("allow_json:{\"ok\": 1}"))
                assertFalse("outside secret leaked into hook output", out.contains("TOP_SECRET_VALUE"))
            } finally {
                File(workspaceDir.parentFile, workspaceDir.name + "_evil").deleteRecursively()
            }
        } finally {
            extMgr.uninstallExtension(extId)
            workspaceDir.deleteRecursively()
            outsideDir.deleteRecursively()
        }
    }

    @Test
    fun `extensionManager sandbox enforces interpreter timeout recursion cap and no-workspace confinement`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val extMgr = de.henni9000.extension.ExtensionManager(context)
        val cases = listOf(
            "loop_hook" to """
                def on_pre_save(file_path, content):
                    while True:
                        pass
                    return "SHOULD_NOT_RETURN"
            """.trimIndent(),
            "try_except_evasion_hook" to """
                def on_pre_save(file_path, content):
                    while True:
                        try:
                            while True:
                                pass
                        except Exception:
                            pass
                    return "EVADED"
            """.trimIndent(),
            "sleep_hook" to """
                import time
                def on_pre_save(file_path, content):
                    time.sleep(60)
                    return "SLEPT"
            """.trimIndent(),
            "recursion_hook" to """
                def dive(n):
                    return dive(n + 1)
                def on_pre_save(file_path, content):
                    return str(dive(0))
            """.trimIndent(),
            "no_workspace_open_hook" to """
                def on_pre_save(file_path, content):
                    with open("note.txt", "r") as f:
                        return f.read()
            """.trimIndent()
        )

        for ((extId, hookSource) in cases) {
            try {
                val baos = java.io.ByteArrayOutputStream()
                java.util.zip.ZipOutputStream(baos).use { zos ->
                    zos.putNextEntry(java.util.zip.ZipEntry("$extId/manifest.json"))
                    zos.write(
                        """
                        {
                          "id": "$extId",
                          "name": "$extId",
                          "version": "1.0.0",
                          "description": "Timeout and confinement probe",
                          "capabilities": ["PYTHON_HOOK"],
                          "permissions": ["editor.read", "editor.write", "workspace.read"]
                        }
                        """.trimIndent().toByteArray()
                    )
                    zos.closeEntry()
                    zos.putNextEntry(java.util.zip.ZipEntry("$extId/hooks.py"))
                    zos.write(hookSource.toByteArray())
                    zos.closeEntry()
                }
                assertTrue(extMgr.installExtensionFromZip(baos.toByteArray().inputStream()))
                val startMs = System.currentTimeMillis()
                val original = "print('safe')\n"
                val result = extMgr.applyEnabledPreSaveHooks(
                    enabledExtensionIds = setOf(extId),
                    filePath = "main.py",
                    content = original,
                    workspaceDir = null,
                    timeoutMs = 150L
                )
                val elapsed = System.currentTimeMillis() - startMs
                assertEquals("Original content must be preserved when $extId aborts", original, result)
                assertTrue("Hook $extId took too long (${elapsed}ms)", elapsed < 5_000L)
            } finally {
                extMgr.uninstallExtension(extId)
            }
        }
    }

    @Test
    fun `backup rules exclude encrypted credentials while preserving regular preferences`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun collectExcludes(xmlResId: Int): List<String> {
            val paths = mutableListOf<String>()
            val parser = context.resources.getXml(xmlResId)
            var event = parser.eventType
            while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (event == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "exclude") {
                    parser.getAttributeValue(null, "path")?.let { paths.add(it) }
                }
                event = parser.next()
            }
            return paths
        }

        val fullBackupExcludes = collectExcludes(R.xml.backup_rules)
        val extractionExcludes = collectExcludes(R.xml.data_extraction_rules)

        assertTrue(fullBackupExcludes.contains("datastore/pyslate_secure_credentials.preferences_pb"))
        assertFalse(fullBackupExcludes.contains("datastore/pyslate_preferences.preferences_pb"))
        assertEquals(2, extractionExcludes.count { it == "datastore/pyslate_secure_credentials.preferences_pb" })
        assertFalse(extractionExcludes.contains("datastore/pyslate_preferences.preferences_pb"))
    }

    @Test
    fun `gitTokenCipher and settingsDataStore encrypt PAT and wipe legacy plaintext`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = newTestSettingsStore(context)
        val secretPat = "ghp_ExampleSecretToken987654"

        store.saveGitToken(secretPat)
        val roundTripped = store.gitTokenFlow.first()
        assertEquals(secretPat, roundTripped)

        // Verify raw DataStore entry is encrypted ciphertext and never contains plaintext PAT
        val rawStored = store.readRawEncryptedToken()
        assertNotNull("Encrypted credentials entry should exist", rawStored)
        assertTrue(
            "Stored entry must have enc:v1: prefix",
            de.henni9000.model.GitTokenCipher.isEncryptedPayload(rawStored!!)
        )
        assertFalse("Plaintext PAT must never be stored raw", rawStored.contains(secretPat))
        assertEquals(null, store.readRawLegacyToken())

        // Verify legacy plaintext git_pat_token migration encrypts and removes legacy key
        store.saveGitToken("")
        val legacyPat = "ghp_LegacyPlaintextToken123"
        store.writeRawLegacyTokenForTest(legacyPat)
        store.migrateLegacyGitTokenIfNeeded()
        assertEquals(legacyPat, store.gitTokenFlow.first())
        assertEquals(null, store.readRawLegacyToken())
        val migratedRaw = store.readRawEncryptedToken()
        assertNotNull(migratedRaw)
        assertTrue(de.henni9000.model.GitTokenCipher.isEncryptedPayload(migratedRaw!!))
        assertFalse(migratedRaw.contains(legacyPat))

        // Verify direct cipher round-trip & clear
        val encrypted = de.henni9000.model.GitTokenCipher.encrypt(secretPat)
        assertTrue(de.henni9000.model.GitTokenCipher.isEncryptedPayload(encrypted))
        assertEquals(secretPat, de.henni9000.model.GitTokenCipher.decrypt(encrypted))
        store.saveGitToken("")
        assertEquals("", store.gitTokenFlow.first())
        assertEquals(null, store.readRawEncryptedToken())
    }
}
