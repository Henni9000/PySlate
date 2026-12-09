package com.example

import com.example.editor.PythonDiagnosticsEngine
import com.example.model.DiagnosticSeverity
import com.example.runtime.ImportResolver
import com.example.runtime.PythonInterpreter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PySlateCoreUnitTest {

    @Test
    fun extractImports_resolvesAliasesAndIgnoresRelative() {
        val code = """
            import math, json as js
            import cv2
            from PIL import Image
            from .local_helper import util
            import yaml
        """.trimIndent()

        val mods = ImportResolver.extractTopLevelImports(code)
        assertEquals(setOf("math", "json", "cv2", "PIL", "yaml"), mods.toSet())
        assertEquals("opencv-python", ImportResolver.IMPORT_TO_PYPI_MAP["cv2"])
        assertEquals("Pillow", ImportResolver.IMPORT_TO_PYPI_MAP["PIL"])
        assertEquals("PyYAML", ImportResolver.IMPORT_TO_PYPI_MAP["yaml"])
    }

    @Test
    fun diagnosticsEngine_detectsSyntaxAndUnusedImports() {
        val broken = """
            import os
            def compute(x)
                return x * 2
        """.trimIndent()

        val issues = PythonDiagnosticsEngine.lintPython("main.py", broken, ruffEnabled = true)
        assertTrue(issues.any { it.severity == DiagnosticSeverity.ERROR })
        assertTrue(issues.any { it.message.contains("os") })
    }

    @Test
    fun diagnosticsEngine_formatsPythonCode() {
        val messy = "def hello():   \n\tprint('hi')   \n"
        val formatted = PythonDiagnosticsEngine.formatPythonCode(messy, tabWidth = 4)
        assertTrue(formatted.contains("    print('hi')"))
        assertTrue(formatted.endsWith("\n"))
    }

    @Test
    fun pythonInterpreter_executesFunctionsAndComprehensions() = runBlocking {
        val output = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> output.add(msg) }
        )

        val script = """
            import math
            def square(n):
                return n * n
            nums = [square(i) for i in range(1, 5)]
            print("sum=", sum(nums), "sqrt16=", int(math.sqrt(16)))
        """.trimIndent()

        interp.executeScript("test.py", script)
        assertEquals(listOf("sum= 30 sqrt16= 4"), output)
    }

    @Test
    fun starterWorkspace_executesMainAndUtilsCleanly() = runBlocking {
        val tempDir = java.nio.file.Files.createTempDirectory("pyslate_starter_test").toFile()
        try {
            val mainSrc = com.example.workspace.WorkspaceRepository.starterMainPy()
            val utilsSrc = com.example.workspace.WorkspaceRepository.starterUtilsPy()
            assertTrue(!mainSrc.contains("\\\""))
            assertTrue(!utilsSrc.contains("\\\""))
            java.io.File(tempDir, "main.py").writeText(mainSrc)
            java.io.File(tempDir, "utils.py").writeText(utilsSrc)

            val output = mutableListOf<String>()
            val interp = PythonInterpreter(
                workspaceDir = tempDir,
                installedPackages = emptySet(),
                onPrint = { msg, _ -> output.add(msg) }
            )
            interp.executeScript("main.py", mainSrc)
            val joined = output.joinToString("\n")
            assertTrue("Expected report title in output, got: $joined", joined.contains("=== Fibonacci Summary ==="))
            assertTrue("Expected count: 8 in output, got: $joined", joined.contains("count: 8"))
            assertTrue("Expected total: 33 in output, got: $joined", joined.contains("total: 33"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun pythonInterpreter_handlesClassesLambdasComprehensionsAndFStrings() = runBlocking {
        val tempDir = java.nio.file.Files.createTempDirectory("pyslate_py_test").toFile()
        try {
            val output = mutableListOf<String>()
            val interp = PythonInterpreter(
                workspaceDir = tempDir,
                installedPackages = emptySet(),
                onPrint = { msg, _ -> output.add(msg) }
            )

            val script = """
                class Animal:
                    def __init__(self, name):
                        self.name = name
                    def speak(self):
                        return f"{self.name} speaks"

                class Dog(Animal):
                    def __init__(self, name, score):
                        super().__init__(name)
                        self.score = score
                    def speak(self):
                        return f"{super().speak()}!"
                    def __str__(self):
                        return f"Dog({self.name})"

                d = Dog("Rex", 9.456)
                print(d.speak(), f"{d.score:.2f}", f"{7:03d}")
                print("a += 1")
                if True: print("inline_ok")

                a, b = 10, 20
                head, *tail = [1, 2, 3, 4]
                x = y = 5
                print(a + b, tail, x + y, [1, 2, 3][::-1])

                pairs = [("b", 2), ("a", 1), ("c", 3)]
                sorted_pairs = sorted(pairs, key=lambda p: p[1])
                doubled = list(map(lambda v: v * 2, filter(lambda v: v > 1, [1, 2, 3])))
                sq_map = {k: v * 10 for k, v in pairs}
                uniq = {1, 2, 2, 3}
                print(sorted_pairs[0][0], doubled, sq_map["b"], len(uniq))

                multi = '''hello
                world'''
                print(multi.replace("\n", "|").strip().split("|")[-1].strip())

                with open("note.txt", "w") as f:
                    f.write("pyslate_io")
                with open("note.txt", "r") as f:
                    print(f.read())

                count = 0
                def bump():
                    global count
                    count += 1
                bump()
                print("count:", count)
            """.trimIndent()

            interp.executeScript("advanced.py", script)
            assertEquals(
                listOf(
                    "Rex speaks! 9.46 007",
                    "a += 1",
                    "inline_ok",
                    "30 [2, 3, 4] 10 [3, 2, 1]",
                    "a [4, 6] 20 3",
                    "world",
                    "pyslate_io",
                    "count: 1"
                ),
                output
            )
            assertEquals("14", interp.evaluateWatchExpression("count + 13", emptyList()))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun pythonInterpreter_handlesExceptionsStdlibAndControlFlow() = runBlocking {
        val output = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> output.add(msg) }
        )

        val script = """
            import re
            from collections import Counter
            from datetime import datetime

            events = []
            try:
                raise ValueError("bad input")
            except ValueError as e:
                events.append(f"caught:{e}")
            finally:
                events.append("finally")

            nums = []
            for i in range(6):
                if i % 2 == 0:
                    continue
                nums.append(i)

            found = re.findall(r"\d+", "v12_py34")
            counts = Counter("banana")
            dt = datetime(2026, 5, 9)
            print(events, nums, found, counts["a"], dt.strftime("%Y-%m-%d"), isinstance(nums, list))
        """.trimIndent()

        interp.executeScript("stdlib.py", script)
        assertEquals(
            listOf("['caught:bad input', 'finally'] [1, 3, 5] ['12', '34'] 3 2026-05-09 True"),
            output
        )
    }

    @Test
    fun syntaxPalette_customSpecRoundTripAndAccentParsing() {
        val base = com.example.model.SYNTAX_PRESETS.first()
        val edited = base.copy(keywordHex = "#FF00AA", stringHex = "#00FF88")
        val spec = edited.toCustomSpec()
        val parsed = com.example.model.SyntaxColorPalette.fromCustomSpec(spec, base)
        assertEquals("custom", parsed.id)
        assertEquals("#FF00AA", parsed.keywordHex)
        assertEquals("#00FF88", parsed.stringHex)
        assertEquals(0xFF38BDF8.toInt(), com.example.model.parseHexColorInt("#38BDF8"))
    }
}
