package de.henni9000

import de.henni9000.editor.CompletionSuggestionKind
import de.henni9000.editor.PythonCompletionEngine
import de.henni9000.runtime.ImportResolver
import de.henni9000.runtime.PyInterpreterException
import de.henni9000.runtime.PythonInterpreter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UniversalLibrarySupportTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun runScript(
        source: String,
        workspace: File? = null,
        sitePackages: File? = null,
        sandboxed: Boolean = false
    ): String = runBlocking {
        val lines = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = workspace,
            sitePackagesDir = sitePackages,
            installedPackages = emptySet(),
            sandboxedExtensionMode = sandboxed,
            onPrint = { msg, _ -> lines.add(msg) }
        )
        interp.executeScript("test_script.py", source.trimIndent())
        lines.joinToString("\n")
    }

    @Test
    fun testDistInfoScanningAndPep508Markers() {
        val spDir = tempFolder.newFolder("site-packages")
        val distInfo = File(spDir, "requests-2.31.0.dist-info").apply { mkdirs() }
        File(distInfo, "METADATA").writeText("Name: requests\nVersion: 2.31.0\nSummary: Python HTTP for Humans.\n")
        File(distInfo, "top_level.txt").writeText("requests\n")

        val installed = ImportResolver.scanInstalledDistMetadata(spDir)
        assertEquals(1, installed.size)
        assertEquals("requests", installed[0].name)
        assertEquals("2.31.0", installed[0].version)

        File(spDir, "requests").mkdirs()
        val topLevels = ImportResolver.scanSitePackagesTopLevelModules(spDir)
        assertTrue(topLevels.contains("requests"))

        // PEP 508 markers
        assertTrue(ImportResolver.evaluatePep508Marker("python_version >= '3.8'"))
        assertTrue(ImportResolver.evaluatePep508Marker("os_name == 'posix'"))
        assertFalse(ImportResolver.evaluatePep508Marker("os_name == 'nt'"))
    }

    @Test
    fun testPurePythonMultiFileLibraryExecution() {
        val spDir = tempFolder.newFolder("sp_lib")
        val pkgDir = File(spDir, "tinylib").apply { mkdirs() }
        File(pkgDir, "__init__.py").writeText(
            """
            from .core import Item, multiply
            __all__ = ["Item", "multiply"]
            """.trimIndent()
        )
        File(pkgDir, "core.py").writeText(
            """
            class Item:
                def __init__(self, name, factor):
                    self.name = name
                    self.factor = factor
                
                @property
                def code(self):
                    return self.name.upper()

                def scale(self, x):
                    return x * self.factor

            def multiply(a, b):
                return a * b
            """.trimIndent()
        )

        val output = runScript(
            """
            import tinylib
            item = tinylib.Item("gold", 5)
            print(item.code)
            print(item.scale(3))
            print(tinylib.multiply(4, 7))
            """,
            sitePackages = spDir
        )

        val lines = output.lines()
        assertEquals("GOLD", lines[0])
        assertEquals("15", lines[1])
        assertEquals("28", lines[2])
    }

    @Test
    fun testPythonSyntaxBytesAndNewBuiltins() {
        val output = runScript(
            """
            b = b"hello world"
            print(b.decode())
            print(b.hex())
            print(b.startswith(b"hello"))
            parts = b.split()
            print(len(parts))
            print(parts[0].decode())
            print(...)
            print(ascii("café"))
            print(format(42, "d"))
            print(type(b).__name__)
            """
        )
        val lines = output.lines()
        assertEquals("hello world", lines[0])
        assertEquals("68656c6c6f20776f726c64", lines[1])
        assertEquals("True", lines[2])
        assertEquals("2", lines[3])
        assertEquals("hello", lines[4])
        assertEquals("Ellipsis", lines[5])
        assertEquals("'caf\\xe9'", lines[6])
        assertEquals("42", lines[7])
        assertEquals("bytes", lines[8])
    }

    @Test
    fun testDynamicClassCreationAndMetaclassKwargs() {
        val output = runScript(
            """
            Dynamic = type("Dynamic", (object,), {"x": 100, "hello": lambda self: "world"})
            d = Dynamic()
            print(d.x)
            print(d.hello())
            """
        )
        val lines = output.lines()
        assertEquals("100", lines[0])
        assertEquals("world", lines[1])
    }

    @Test
    fun testNumpyArrayOperationsAndMatmul() {
        val output = runScript(
            """
            import numpy as np
            a = np.array([1, 2, 3, 4])
            print(a.shape)
            print(a.mean())
            print(np.sum(a))
            
            b = a * 2
            print(b.tolist())
            
            m1 = np.array([[1, 2], [3, 4]])
            m2 = np.array([[2, 0], [1, 2]])
            m3 = m1 @ m2
            print(m3.tolist())
            """
        )
        val lines = output.lines()
        assertEquals("(4,)", lines[0])
        assertEquals("2.5", lines[1])
        assertEquals("10.0", lines[2])
        assertEquals("[2.0, 4.0, 6.0, 8.0]", lines[3])
        assertEquals("[[4.0, 4.0], [10.0, 8.0]]", lines[4])
    }

    @Test
    fun testExtraModulesStdlibSupport() {
        val spDir = tempFolder.newFolder("sp_extra")
        val distInfo = File(spDir, "pip-24.0.dist-info").apply { mkdirs() }
        File(distInfo, "METADATA").writeText("Name: pip\nVersion: 24.0\n")

        val output = runScript(
            """
            import types
            import operator
            import importlib.metadata
            import zlib
            import gzip
            import xml.etree.ElementTree as ET

            ns = types.SimpleNamespace(x=10, y="abc")
            print(ns.x, ns.y)
            print(operator.add(15, 25))
            
            v = importlib.metadata.version("pip")
            print("pip version:", v)

            compressed = zlib.compress(b"hello compression")
            decompressed = zlib.decompress(compressed)
            print(decompressed.decode())

            gz = gzip.compress(b"hello gzip")
            print(gzip.decompress(gz).decode())

            root = ET.fromstring("<root><item>val</item></root>")
            print(ET.tostring(root))
            """,
            sitePackages = spDir
        )
        val lines = output.lines()
        assertEquals("10 abc", lines[0])
        assertEquals("40", lines[1])
        assertEquals("pip version: 24.0", lines[2])
        assertEquals("hello compression", lines[3])
        assertEquals("hello gzip", lines[4])
        assertTrue(lines[5].contains("<root>"))
    }

    @Test
    fun testUniversalAutocompleteEngine() {
        val spDir = tempFolder.newFolder("sp_auto")
        val pkgDir = File(spDir, "superpkg").apply { mkdirs() }
        File(pkgDir, "__init__.py").writeText(
            """
            from .client import APIClient, connect
            from .models import Item
            """.trimIndent()
        )
        File(pkgDir, "client.py").writeText(
            """
            class APIClient:
                def query(self, q):
                    pass
                def execute(self, cmd):
                    pass

            def connect(url):
                pass
            """.trimIndent()
        )
        File(pkgDir, "models.py").writeText(
            """
            class BaseItem:
                def get_id(self):
                    return 1

            class Item(BaseItem):
                def __init__(self, title):
                    self.title = title

                @property
                def full_title(self):
                    return self.title
            """.trimIndent()
        )

        // Test 1: from superpkg import ...
        val code1 = "from superpkg import "
        val suggs1 = PythonCompletionEngine.computeCompletions(code1, 0, code1.length, sitePackagesDir = spDir)
        val names1 = suggs1.map { it.label }
        assertTrue(names1.contains("APIClient"))
        assertTrue(names1.contains("Item"))
        assertTrue(names1.contains("connect"))

        // Test 2: numpy member completions
        val code2 = "import numpy as np\nnp."
        val suggs2 = PythonCompletionEngine.computeCompletions(code2, 1, 3, sitePackagesDir = spDir)
        val names2 = suggs2.map { it.label }
        assertTrue(names2.contains("array"))
        assertTrue(names2.contains("zeros"))
        assertTrue(names2.contains("mean"))
        assertTrue(names2.contains("random"))

        // Test 3: Multiline import parsing
        val code3 = """
            from superpkg import (
                APIClient,
                Item
            )
            c = APIClient()
            c.
        """.trimIndent()
        val suggs3 = PythonCompletionEngine.computeCompletions(code3, 5, 2, sitePackagesDir = spDir)
        val names3 = suggs3.map { it.label }
        assertTrue(names3.contains("query"))
        assertTrue(names3.contains("execute"))

        // Test 4: Base class inheritance & property completion
        val code4 = """
            from superpkg import Item
            it = Item("book")
            it.
        """.trimIndent()
        val suggs4 = PythonCompletionEngine.computeCompletions(code4, 2, 3, sitePackagesDir = spDir)
        val fullTitleSug = suggs4.firstOrNull { it.label == "full_title" }
        assertNotNull(fullTitleSug)
        assertEquals(CompletionSuggestionKind.FIELD, fullTitleSug?.kind)
        assertEquals("full_title", fullTitleSug?.insertText) // no () suffix for @property!

        val getIdSug = suggs4.firstOrNull { it.label == "get_id" }
        assertNotNull(getIdSug) // Inherited from BaseItem!
    }

    @Test
    fun testSandboxIsolationRemainsSecure() {
        val wsDir = tempFolder.newFolder("workspace")

        // 1. eval blocked in sandbox
        try {
            runScript("eval('1 + 1')", workspace = wsDir, sandboxed = true)
            fail("Expected PermissionError on eval in sandboxed mode")
        } catch (e: PyInterpreterException) {
            assertEquals("PermissionError", e.errorType)
        }

        // 2. exec blocked in sandbox
        try {
            runScript("exec('x = 10')", workspace = wsDir, sandboxed = true)
            fail("Expected PermissionError on exec in sandboxed mode")
        } catch (e: PyInterpreterException) {
            assertEquals("PermissionError", e.errorType)
        }

        // 3. android module blocked in sandbox
        try {
            runScript("import android", workspace = wsDir, sandboxed = true)
            fail("Expected PermissionError on android module in sandboxed mode")
        } catch (e: PyInterpreterException) {
            assertEquals("PermissionError", e.errorType)
        }

        // 4. Filesystem path escape blocked in sandbox
        try {
            runScript("import os; os.listdir('/etc')", workspace = wsDir, sandboxed = true)
            fail("Expected PermissionError on filesystem traversal in sandboxed mode")
        } catch (e: PyInterpreterException) {
            assertEquals("PermissionError", e.errorType)
        }
    }

    @Test
    fun testZipfileContextManagerArgparseAndNumpyMultiDimIndexing() {
        val wsDir = tempFolder.newFolder("ws_regressions")
        val output = runScript(
            """
            import zipfile
            import argparse
            import numpy as np

            with zipfile.ZipFile("archive.zip", "w") as zf:
                zf.writestr("hello.txt", "world!")

            with zipfile.ZipFile("archive.zip", "r") as zf_read:
                print(zf_read.namelist())
                print(zf_read.read("hello.txt").decode())

            parser = argparse.ArgumentParser()
            parser.add_argument("--count", type=int, default=1)
            parser.add_argument("--verbose", action="store_true")
            args = parser.parse_args(["--count", "7", "--verbose"])
            print(args.count + 3, args.verbose)

            m = np.array([[10, 20, 30], [40, 50, 60]])
            print(m[0, 1], m[-1, -1])
            print(m[1, :2].tolist())
            print(m[:, 0].tolist())
            a = np.array([1, 2, 3, 4])
            print(a[::-1].tolist())
            """,
            workspace = wsDir
        )
        val lines = output.lines()
        assertEquals("['hello.txt']", lines[0])
        assertEquals("world!", lines[1])
        assertEquals("10 True", lines[2])
        assertEquals("20.0 60.0", lines[3])
        assertEquals("[40.0, 50.0]", lines[4])
        assertEquals("[10.0, 40.0]", lines[5])
        assertEquals("[4.0, 3.0, 2.0, 1.0]", lines[6])
    }

    @Test
    fun testMatplotlibAndPygameAutocompleteSuggestions() {
        // Verify completion suggestions for matplotlib.pyplot alias, pygame.gfxdraw, and Vector2
        val plotCode = "import matplotlib.pyplot as graph\ngraph."
        val plotLabels = PythonCompletionEngine.computeCompletions(plotCode, 1, 6).map { it.label }
        assertTrue(plotLabels.contains("plot"))
        assertTrue(plotLabels.contains("show"))
        assertTrue(plotLabels.contains("title"))

        val gfxCode = "import pygame.gfxdraw\npygame.gfxdraw."
        val gfxLabels = PythonCompletionEngine.computeCompletions(gfxCode, 1, 15).map { it.label }
        assertTrue(gfxLabels.contains("circle"))

        val vecCode = "import pygame\nv = pygame.math.Vector2(1, 2)\nv."
        val vecLabels = PythonCompletionEngine.computeCompletions(vecCode, 2, 2).map { it.label }
        assertTrue(vecLabels.contains("distance_to"))
        assertTrue(vecLabels.contains("clamp_magnitude_ip"))
    }
}
