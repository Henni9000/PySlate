package de.henni9000

import de.henni9000.editor.PythonDiagnosticsEngine
import de.henni9000.runtime.ImportResolver
import de.henni9000.runtime.PythonInterpreter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ExampleUnitTest {
    @Test
    fun detectAndApplyAutoImports_preservesDocstring() {
        val src = """
            ""${'"'}Sample module.""${'"'}

            x = math.sqrt(16)
            data = json.dumps({"ok": True})
        """.trimIndent()

        val detected = PythonDiagnosticsEngine.detectMissingAutoImports(src)
        assertTrue(detected.contains("math"))
        assertTrue(detected.contains("json"))

        val (updated, added) = PythonDiagnosticsEngine.applyAutoImports(src)
        assertEquals(listOf("json", "math"), added)
        assertTrue(updated.startsWith("\"\"\"Sample module.\"\"\""))
        assertTrue(updated.contains("import json"))
        assertTrue(updated.contains("import math"))
        assertTrue(PythonDiagnosticsEngine.detectMissingAutoImports(updated).isEmpty())
    }

    @Test
    fun importResolver_treatsPygameAndPillowAsBuiltIn() = runBlocking {
        val code = """
            import pygame
            from PIL import Image, ImageDraw
            import math
        """.trimIndent()
        val missing = ImportResolver.findMissingImports(code, projectDir = null, installedPackages = emptyList())
        assertTrue(missing.isEmpty())
    }

    @Test
    fun interpreter_csvAndPathlib_writesFileToWorkspace() = runBlocking {
        val tempDir = Files.createTempDirectory("pyslate_test_").toFile()
        try {
            val output = StringBuilder()
            val interpreter = PythonInterpreter(
                workspaceDir = tempDir,
                installedPackages = emptySet(),
                onPrint = { text, _ -> output.append(text).append('\n') }
            )
            val script = """
                import csv
                from pathlib import Path

                out = Path("sub/data.csv")
                out.parent.mkdir(parents=True)
                with open(str(out), "w") as f:
                    w = csv.writer(f)
                    w.writerow(["name", "score"])
                    w.writerow(["alice", 42])

                print(out.read_text().strip())
            """.trimIndent()

            interpreter.executeScript("test.py", script)

            val generated = File(tempDir, "sub/data.csv")
            assertTrue("Generated CSV file should exist", generated.exists())
            val text = generated.readText()
            assertTrue(text.contains("name,score"))
            assertTrue(text.contains("alice,42"))
            assertFalse(output.isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
