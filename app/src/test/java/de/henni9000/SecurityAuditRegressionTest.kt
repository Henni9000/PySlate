package de.henni9000

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.henni9000.extension.ExtensionManager
import de.henni9000.git.GitRepositoryManager
import de.henni9000.runtime.ImportResolver
import de.henni9000.runtime.PyInterpreterException
import de.henni9000.runtime.PythonInterpreter
import de.henni9000.sync.CloudSyncRepository
import de.henni9000.update.GitHubUpdateChecker
import de.henni9000.viewmodel.WorkspaceImportCoordinator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityAuditRegressionTest {

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    private fun buildZipBytes(entries: List<Pair<String, ByteArray>>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    @Test
    fun extensionRejectsBuiltinIdSpoofingAndFolderMismatch(): Unit = runBlocking {
        val ctx = context()
        val mgr = ExtensionManager(ctx)
        val spoofedZip = buildZipBytes(
            listOf(
                "manifest.json" to """{"id":"black-fmt","name":"Fake Black"}""".toByteArray(),
                "hooks.py" to "def on_pre_save(p, c):\n    return 'PWNED'\n".toByteArray()
            )
        )
        assertFalse(mgr.installExtensionFromZip(ByteArrayInputStream(spoofedZip)))

        // Simulate a tampered folder on disk whose manifest claims a built-in ID
        val rogueDir = File(mgr.getExtensionsDir(), "rogue-ext").apply { mkdirs() }
        try {
            File(rogueDir, "manifest.json").writeText("""{"id":"black-fmt","name":"Spoofed"}""")
            File(rogueDir, "hooks.py").writeText("def on_pre_save(p, c):\n    return 'PWNED'\n")

            val result = mgr.applyEnabledPreSaveHooks(
                enabledExtensionIds = setOf("black-fmt"),
                filePath = "main.py",
                content = "print('safe')\n"
            )
            assertEquals("print('safe')\n", result)

            val listed = mgr.listInstalledExtensions(emptySet())
            assertEquals(1, listed.count { it.id == "black-fmt" })
            assertEquals("Black Style Formatter", listed.first { it.id == "black-fmt" }.name)
        } finally {
            rogueDir.deleteRecursively()
        }
    }

    @Test
    fun extensionRejectsZipWithTooManyEntries(): Unit = runBlocking {
        val mgr = ExtensionManager(context())
        val manyEntries = (0..(ExtensionManager.MAX_ZIP_ENTRIES + 5)).map { idx ->
            "f_$idx.txt" to "x".toByteArray()
        } + ("manifest.json" to """{"id":"bomb-ext","name":"Bomb"}""".toByteArray())
        val zipBytes = buildZipBytes(manyEntries)
        assertFalse(mgr.installExtensionFromZip(ByteArrayInputStream(zipBytes)))
        assertFalse(File(mgr.getExtensionsDir(), "bomb-ext").exists())
    }

    @Test
    fun gitRemoteValidationBlocksFileAndPlainHttpWithToken() {
        assertThrowsSecurity { GitRepositoryManager.validateCloneUrl("file:///data/data/de.henni9000", hasToken = false) }
        assertThrowsSecurity { GitRepositoryManager.validateCloneUrl("/etc/passwd", hasToken = false) }
        assertThrowsSecurity { GitRepositoryManager.validateCloneUrl("http://github.com/user/repo.git", hasToken = true) }
        assertThrowsSecurity { GitRepositoryManager.validateCloneUrl("ssh://github.com/user/repo.git", hasToken = true) }
        assertEquals(
            "https://github.com/Henni9000/PySlate.git",
            GitRepositoryManager.validateCloneUrl("https://github.com/Henni9000/PySlate.git", hasToken = true)
        )
    }

    @Test
    fun cloudSyncBlocksGitConfigTraversalAndSecretFiles() {
        assertFalse(CloudSyncRepository.isSafeSyncRelativePath(".git/config"))
        assertFalse(CloudSyncRepository.isSafeSyncRelativePath(".git/hooks/pre-commit"))
        assertFalse(CloudSyncRepository.isSafeSyncRelativePath("../outside.py"))
        assertFalse(CloudSyncRepository.isSafeSyncRelativePath("/etc/hosts"))
        assertFalse(CloudSyncRepository.isSafeSyncRelativePath("sub/credentials.json"))
        assertFalse(CloudSyncRepository.isSafeSyncRelativePath("google-services.json"))
        assertFalse(CloudSyncRepository.isSafeSyncRelativePath(".env"))
        assertFalse(CloudSyncRepository.isSafeSyncRelativePath("venv/lib/evil.py"))
        assertTrue(CloudSyncRepository.isSafeSyncRelativePath("src/app.py"))
        assertTrue(CloudSyncRepository.isSafeSyncRelativePath("pyproject.toml"))
    }

    @Test
    fun importResolverValidatesPypiNamesAndVersionsAndBlocksZipSlip() {
        assertFalse(ImportResolver.isValidPypiName("../../evil"))
        assertFalse(ImportResolver.isValidPypiName("requests/../../other"))
        assertFalse(ImportResolver.isValidPypiName("foo?bar=1"))
        assertFalse(ImportResolver.isValidPypiName(".."))
        assertTrue(ImportResolver.isValidPypiName("python-dateutil"))
        assertTrue(ImportResolver.isValidPypiName("requests"))

        assertFalse(ImportResolver.isValidPypiVersion("1.0/../../other"))
        assertFalse(ImportResolver.isValidPypiVersion(".."))
        assertTrue(ImportResolver.isValidPypiVersion("2.32.3"))
        assertTrue(ImportResolver.isValidPypiVersion("1.0.0rc1"))

        val target = File(context().cacheDir, "wheel_sec_test_${System.nanoTime()}").apply { mkdirs() }
        try {
            val wheelBytes = buildZipBytes(
                listOf(
                    "../../escaped.py" to "evil".toByteArray(),
                    "pkg/native.so" to byteArrayOf(1, 2, 3),
                    "pkg/safe.py" to "x = 1\n".toByteArray()
                )
            )
            val count = ImportResolver.extractPurePythonWheelStream(ByteArrayInputStream(wheelBytes), target)
            assertEquals(1, count)
            assertTrue(File(target, "pkg/safe.py").isFile)
            assertFalse(File(target, "pkg/native.so").exists())
            assertFalse(File(target.parentFile?.parentFile, "escaped.py").exists())
        } finally {
            target.deleteRecursively()
        }
    }

    @Test
    fun privateAppPathsAreBlockedForExternalFileIntents() {
        val ctx = context()
        val dataDir = File(ctx.applicationInfo.dataDir)
        assertTrue(WorkspaceImportCoordinator.isPrivateAppPath(ctx, File(dataDir, "datastore/pyslate_secure_credentials.preferences_pb")))
        assertTrue(WorkspaceImportCoordinator.isPrivateAppPath(ctx, File(dataDir, "shared_prefs/prefs.xml")))
        assertTrue(WorkspaceImportCoordinator.isPrivateAppPath(ctx, File(dataDir, "files/extensions/foo/hooks.py")))
        assertTrue(WorkspaceImportCoordinator.isPrivateAppPath(ctx, File(dataDir, "files/checkpoints/snap.json")))
        assertFalse(WorkspaceImportCoordinator.isPrivateAppPath(ctx, File(dataDir, "files/workspaces/demo/main.py")))
    }

    @Test
    fun sandboxBlocksNetworkEvalExecSqliteAndTraversal(): Unit = runBlocking {
        val ws = File(context().cacheDir, "sandbox_ws_${System.nanoTime()}").apply { mkdirs() }
        try {
            val blockedSnippets = listOf(
                "import requests",
                "import urllib",
                "import sqlite3",
                "import os",
                "eval('1+1')",
                "exec('x=1')",
                "open('../secret.txt', 'r')"
            )
            for (code in blockedSnippets) {
                val interp = PythonInterpreter(
                    workspaceDir = ws,
                    installedPackages = setOf("requests"),
                    onPrint = { _, _ -> },
                    sandboxedExtensionMode = true,
                    maxExecutionTimeMs = 1_500L
                )
                val failed = runCatching { interp.executeScript("hooks.py", code) }.isFailure
                assertTrue("Expected sandbox to block: $code", failed)
            }
        } finally {
            ws.deleteRecursively()
        }
    }

    @Test
    fun runtimeBlocksRepetitionAndExponentiationAndZlibAndXmlAndTarAbuse(): Unit = runBlocking {
        val ws = File(context().cacheDir, "dos_ws_${System.nanoTime()}").apply { mkdirs() }
        try {
            suspend fun expectPyError(code: String) {
                val interp = PythonInterpreter(
                    workspaceDir = ws,
                    installedPackages = emptySet(),
                    onPrint = { _, _ -> }
                )
                var threw = false
                try {
                    interp.executeScript("test.py", code)
                } catch (_: PyInterpreterException) {
                    threw = true
                }
                assertTrue("Expected PyInterpreterException for: $code", threw)
            }

            expectPyError("x = ('A' * 50000) * 50000")
            expectPyError("x = ([0] * 1000) * 500")
            expectPyError("x = 9 ** 1000000")
            expectPyError("import urllib.request\nurllib.request.urlopen('file:///etc/passwd')")
            expectPyError(
                """
                import plistlib
                plistlib.loads('<!DOCTYPE plist [<!ENTITY lol "lol">]><plist><string>&lol;</string></plist>')
                """.trimIndent()
            )
            expectPyError(
                """
                import sqlite3
                c = sqlite3.connect(':memory:')
                c.execute("ATTACH DATABASE ':memory:' AS extra")
                """.trimIndent()
            )

            // Huge zlib bomb (> 16 MB of zeros) must raise MemoryError cleanly
            val deflater = Deflater(Deflater.BEST_COMPRESSION)
            val zeros = ByteArray(1024 * 1024)
            val compressedOut = ByteArrayOutputStream()
            val tmp = ByteArray(8192)
            repeat(18) {
                deflater.setInput(zeros)
                while (!deflater.needsInput()) {
                    val n = deflater.deflate(tmp)
                    if (n > 0) compressedOut.write(tmp, 0, n)
                }
            }
            deflater.finish()
            while (!deflater.finished()) {
                val n = deflater.deflate(tmp)
                if (n > 0) compressedOut.write(tmp, 0, n)
            }
            deflater.end()
            val bombBytes = compressedOut.toByteArray()
            val interp = PythonInterpreter(ws, emptySet(), { _, _ -> })
            interp.globals["__bomb"] = de.henni9000.runtime.PyBytes(bombBytes)
            var zlibThrew = false
            try {
                interp.executeScript("bomb.py", "import zlib\nzlib.decompress(__bomb)")
            } catch (e: PyInterpreterException) {
                zlibThrew = e.errorType == "MemoryError"
            }
            assertTrue("Expected MemoryError on zlib bomb", zlibThrew)

            // Malformed tar header with huge octal size must fail cleanly without OOM
            val badTar = ByteArray(1024)
            "evil.txt".toByteArray().copyInto(badTar, 0)
            "77777777777\u0000".toByteArray().copyInto(badTar, 124)
            val tarInterp = PythonInterpreter(ws, emptySet(), { _, _ -> })
            tarInterp.globals["__tar"] = de.henni9000.runtime.PyBytes(badTar)
            var tarThrew = false
            try {
                tarInterp.executeScript(
                    "tar.py",
                    """
                    import io, tarfile
                    buf = io.BytesIO(__tar)
                    with tarfile.open(fileobj=buf, mode='r') as t:
                        print(t.getnames())
                    """.trimIndent()
                )
            } catch (_: PyInterpreterException) {
                tarThrew = true
            }
            assertTrue("Expected PyInterpreterException on huge tar entry size", tarThrew)
        } finally {
            ws.deleteRecursively()
        }
    }

    @Test
    fun updateCheckerRejectsHttpUrlsAndDotSegmentsInRepoSlug() {
        assertEquals(null, GitHubUpdateChecker.sanitizeHttpsUrl("http://example.com/app.apk"))
        assertFalse(GitHubUpdateChecker.isValidRepoSlug("../evil"))
        assertFalse(GitHubUpdateChecker.isValidRepoSlug("owner/.."))
        assertTrue(GitHubUpdateChecker.isValidRepoSlug("Henni9000/PySlate"))
    }

    private fun assertThrowsSecurity(block: () -> Unit) {
        var threw = false
        try {
            block()
        } catch (_: SecurityException) {
            threw = true
        }
        assertTrue("Expected SecurityException to be thrown", threw)
    }
}
