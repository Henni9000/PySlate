package de.henni9000

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.henni9000.runtime.PyInterpreterException
import de.henni9000.runtime.PySurfaceData
import de.henni9000.runtime.PythonInterpreter
import de.henni9000.sync.CloudSyncRepository
import de.henni9000.update.GitHubUpdateChecker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityAuditPass3Test {

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    private suspend fun expectPyError(
        code: String,
        expectedTypes: Set<String>? = null,
        ws: File? = null,
        sandboxed: Boolean = false,
        globals: Map<String, Any?> = emptyMap()
    ) {
        val interp = PythonInterpreter(
            workspaceDir = ws,
            installedPackages = emptySet(),
            onPrint = { _, _ -> },
            sandboxedExtensionMode = sandboxed
        )
        globals.forEach { (k, v) -> interp.globals[k] = v }
        var caught: PyInterpreterException? = null
        try {
            interp.executeScript("test.py", code)
        } catch (e: PyInterpreterException) {
            caught = e
        }
        assertNotNull("Expected PyInterpreterException ($expectedTypes) for: $code", caught)
        if (expectedTypes != null) {
            assertTrue(
                "Unexpected error type '${caught?.errorType}' (${caught?.message}) for: $code (expected one of $expectedTypes)",
                caught?.errorType in expectedTypes
            )
        }
    }

    private suspend fun runPyOutput(
        code: String,
        ws: File? = null,
        sandboxed: Boolean = false
    ): String {
        val out = StringBuilder()
        val interp = PythonInterpreter(
            workspaceDir = ws,
            installedPackages = emptySet(),
            onPrint = { text, isErr -> if (!isErr) out.appendLine(text) },
            sandboxedExtensionMode = sandboxed
        )
        interp.executeScript("test.py", code)
        return out.toString().trim()
    }

    @Test
    fun gzipDecompressRejectsExpansionBomb(): Unit = runBlocking {
        val baos = ByteArrayOutputStream()
        val zeros = ByteArray(64 * 1024)
        GZIPOutputStream(baos).use { gz ->
            repeat(320) { gz.write(zeros) } // 20 MB uncompressed
        }
        val bombBytes = de.henni9000.runtime.PyBytes(baos.toByteArray())
        expectPyError(
            code = "import gzip\ngzip.decompress(__bomb)",
            expectedTypes = setOf("MemoryError"),
            globals = mapOf("__bomb" to bombBytes)
        )
    }

    @Test
    fun zipFileRejectsOversizedDiskArchive(): Unit = runBlocking {
        val ws = File(context().cacheDir, "zip_cap_${System.nanoTime()}").apply { mkdirs() }
        try {
            val hugeZip = File(ws, "huge.zip")
            RandomAccessFile(hugeZip, "rw").use { it.setLength(33L * 1024L * 1024L) }
            expectPyError(
                code = "import zipfile\nzipfile.ZipFile('huge.zip', 'r')",
                expectedTypes = setOf("MemoryError"),
                ws = ws
            )
        } finally {
            ws.deleteRecursively()
        }
    }

    @Test
    fun fnmatchHandlesRegexMetacharactersAndWildcardsSafely(): Unit = runBlocking {
        val output = runPyOutput(
            """
            import fnmatch
            print(fnmatch.fnmatch("a(b", "a(b"))
            print(fnmatch.fnmatch("a+b", "a+b"))
            print(fnmatch.fnmatch("ab", "a+b"))
            print(fnmatch.fnmatch("file1.py", "file[0-9].py"))
            print(fnmatch.fnmatch("filea.py", "file[!0-9].py"))
            print(fnmatch.fnmatch("aaaaab", "**********b"))
            print(fnmatch.fnmatch("bad(", "bad("))
            """.trimIndent()
        )
        assertEquals(
            listOf("True", "True", "False", "True", "True", "True", "True").joinToString("\n"),
            output
        )
    }

    @Test
    fun xmlElementTreeBlocksEntitiesDeepNestingAndEscapesOutput(): Unit = runBlocking {
        expectPyError(
            code = """
                import xml.etree.ElementTree as ET
                ET.fromstring('<!DOCTYPE x [<!ENTITY a "boom">]><x>&a;</x>')
            """.trimIndent(),
            expectedTypes = setOf("ValueError")
        )
        expectPyError(
            code = """
                import xml.etree.ElementTree as ET
                ET.fromstring('<a>' * 200 + '</a>' * 200)
            """.trimIndent(),
            expectedTypes = setOf("RecursionError")
        )
        val escaped = runPyOutput(
            """
            import xml.etree.ElementTree as ET
            el = ET.fromstring('<!DOCTYPE note><note attr="safe">hello</note>')
            el.attrib["k"] = 'a"b<c>&d'
            el.text = '<script>&test</script>'
            print(ET.tostring(el, encoding='unicode'))
            """.trimIndent()
        )
        assertTrue("Expected escaped attr quotes, got: $escaped", escaped.contains("a&quot;b&lt;c&gt;&amp;d"))
        assertTrue("Expected escaped text, got: $escaped", escaped.contains("&lt;script&gt;&amp;test&lt;/script&gt;"))

        expectPyError(
            code = """
                import xml.etree.ElementTree as ET
                a = ET.Element('a')
                a.append(a)
                ET.tostring(a, encoding='unicode')
            """.trimIndent(),
            expectedTypes = setOf("ValueError")
        )
    }

    @Test
    fun difflibSequenceRatioHandlesLargeInputsSafely(): Unit = runBlocking {
        val ratio = runPyOutput(
            """
            import difflib
            a = 'x' * 5000
            b = 'x' * 4900 + 'y' * 100
            r = difflib.SequenceMatcher(None, a, b).ratio()
            print(r > 0.9)
            """.trimIndent()
        )
        assertEquals("True", ratio)
    }

    @Test
    fun expressionEvaluatorRejectsDeeplyNestedExpressions(): Unit = runBlocking {
        expectPyError(
            code = "(" .repeat(200) + "1" + ")".repeat(200),
            expectedTypes = setOf("RecursionError")
        )
        expectPyError(
            code = "not ".repeat(200) + "True",
            expectedTypes = setOf("RecursionError")
        )
        expectPyError(
            code = "-".repeat(200) + "1",
            expectedTypes = setOf("RecursionError")
        )
    }

    @Test
    fun numpyGuardsAgainstOverflowInfiniteLoopsAndHugeAllocations(): Unit = runBlocking {
        expectPyError(
            code = "import numpy as np\nnp.zeros((100000, 100000))",
            expectedTypes = setOf("MemoryError")
        )
        expectPyError(
            code = "import numpy as np\nnp.arange(0, 1, 1e-18)",
            expectedTypes = setOf("MemoryError", "ValueError")
        )
        expectPyError(
            code = "import numpy as np\nnp.arange(0, 1000000000, 1)",
            expectedTypes = setOf("MemoryError")
        )
        expectPyError(
            code = "import numpy as np\nnp.linspace(0, 1, 1000000000)",
            expectedTypes = setOf("MemoryError")
        )
        expectPyError(
            code = "import numpy as np\nnp.eye(50000)",
            expectedTypes = setOf("MemoryError")
        )
    }

    @Test
    fun astLiteralEvalAndPlistlibRejectDeepNestingAndCycles(): Unit = runBlocking {
        expectPyError(
            code = "import ast\nast.literal_eval(" + "\"" + "[".repeat(200) + "]".repeat(200) + "\"" + ")",
            expectedTypes = setOf("RecursionError")
        )
        expectPyError(
            code = """
                import plistlib
                a = []
                a.append(a)
                plistlib.dumps(a)
            """.trimIndent(),
            expectedTypes = setOf("ValueError")
        )
    }

    @Test
    fun filecmpCmpStreamsAndComparesCorrectly(): Unit = runBlocking {
        val ws = File(context().cacheDir, "filecmp_${System.nanoTime()}").apply { mkdirs() }
        try {
            File(ws, "a.bin").writeBytes(ByteArray(20_000) { (it % 251).toByte() })
            File(ws, "b.bin").writeBytes(ByteArray(20_000) { (it % 251).toByte() })
            File(ws, "c.bin").writeBytes(ByteArray(20_000) { ((it + 1) % 251).toByte() })
            val out = runPyOutput(
                """
                import filecmp
                print(filecmp.cmp('a.bin', 'b.bin'))
                print(filecmp.cmp('a.bin', 'c.bin'))
                """.trimIndent(),
                ws = ws
            )
            assertEquals("True\nFalse", out)
        } finally {
            ws.deleteRecursively()
        }
    }

    @Test
    fun structRaisesCleanValueErrorOnShortBufferAndOversizedFormat(): Unit = runBlocking {
        expectPyError(
            code = "import struct\nstruct.unpack('ii', b'abc')",
            expectedTypes = setOf("ValueError")
        )
        expectPyError(
            code = "import struct\nstruct.calcsize('i' * 2000)",
            expectedTypes = setOf("ValueError")
        )
    }

    @Test
    fun tempfileRejectsMissingWorkspaceInSandbox(): Unit = runBlocking {
        expectPyError(
            code = "import tempfile\ntempfile.mkdtemp()",
            expectedTypes = setOf("PermissionError"),
            ws = null,
            sandboxed = true
        )
    }

    @Test
    fun appUpdateCheckerSanitizesHttpsUrlsStrictly() {
        assertNull(GitHubUpdateChecker.sanitizeHttpsUrl("https://github.com@evil.example/app.apk"))
        assertNull(GitHubUpdateChecker.sanitizeHttpsUrl("http://github.com/owner/repo/releases/app.apk"))
        assertNull(GitHubUpdateChecker.sanitizeHttpsUrl("https:///no-host/app.apk"))
        assertNull(GitHubUpdateChecker.sanitizeHttpsUrl("https://github.com/owner/repo\napp.apk"))
        assertEquals(
            "https://github.com/Henni9000/PySlate/releases/download/v1.0.0/app.apk",
            GitHubUpdateChecker.sanitizeHttpsUrl("https://github.com/Henni9000/PySlate/releases/download/v1.0.0/app.apk")
        )
    }

    @Test
    fun cloudSyncBlocksEnvVariantsAndKeyFiles() {
        assertFalse(CloudSyncRepository.isSafeSyncRelativePath(".env"))
        assertFalse(CloudSyncRepository.isSafeSyncRelativePath(".env.local"))
        assertFalse(CloudSyncRepository.isSafeSyncRelativePath("config/.env.production"))
        assertFalse(CloudSyncRepository.isSafeSyncRelativePath("certs/signing.pfx"))
        assertFalse(CloudSyncRepository.isSafeSyncRelativePath("certs/private.key"))
        assertTrue(CloudSyncRepository.isSafeSyncRelativePath("src/main.py"))
    }

    @Test
    fun turtleCircleClampsSteps(): Unit = runBlocking {
        val session = de.henni9000.runtime.PygameSession()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { _, _ -> },
            pygameSession = session
        )
        interp.executeScript(
            "turtle_cap.py",
            """
            import turtle
            turtle.circle(50, 360, 10000000)
            turtle.done()
            """.trimIndent()
        )
        val opCount = session.frameState.value.ops.size
        assertTrue("Expected clamped turtle circle ops <= 1050, got $opCount", opCount in 1..1050)
    }
}
