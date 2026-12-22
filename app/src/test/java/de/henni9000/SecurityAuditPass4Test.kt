package de.henni9000

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.henni9000.extension.ExtensionManager
import de.henni9000.runtime.PyInterpreterException
import de.henni9000.runtime.PythonInterpreter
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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityAuditPass4Test {

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    private fun buildExtensionZip(
        extId: String,
        hookSource: String,
        permissionsJson: String? = """["editor.read", "editor.write"]"""
    ): ByteArray {
        val permsLine = if (permissionsJson != null) ",\n  \"permissions\": $permissionsJson" else ""
        val manifest = """
            {
              "id": "$extId",
              "name": "$extId",
              "version": "1.0.0",
              "description": "Security audit test hook",
              "capabilities": ["PYTHON_HOOK"]$permsLine
            }
        """.trimIndent()
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("$extId/manifest.json"))
            zos.write(manifest.toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("$extId/hooks.py"))
            zos.write(hookSource.toByteArray())
            zos.closeEntry()
        }
        return baos.toByteArray()
    }

    @Test
    fun regexRedosCannotBypassHookTimeoutAcrossReMethods(): Unit = runBlocking {
        val mgr = ExtensionManager(context())
        // 1. Linear-time RE2J execution: classic catastrophic-backtracking patterns finish in ms even at n=200.
        val linearCases = listOf(
            "redos_match" to """
                import re
                def on_pre_save(file_path, content):
                    m = re.match(r"^(a+)+$", "a" * 200 + "!")
                    return "LINEAR_NONE" if m is None else "MATCHED"
            """.trimIndent(),
            "redos_search" to """
                import re
                def on_pre_save(file_path, content):
                    m = re.search(r"((a+)+)+$", "a" * 200 + "!")
                    return "LINEAR_NONE" if m is None else "MATCHED"
            """.trimIndent(),
            "redos_findall" to """
                import re
                def on_pre_save(file_path, content):
                    res = re.findall(r"(a|aa)+$", "a" * 200 + "!")
                    return "LINEAR_NONE" if len(res) == 0 else "MATCHED"
            """.trimIndent(),
            "redos_sub" to """
                import re
                def on_pre_save(file_path, content):
                    res = re.sub(r"^(a+)+$", "x", "a" * 200 + "!")
                    return "LINEAR_NONE" if res == "a" * 200 + "!" else "MATCHED"
            """.trimIndent(),
            "redos_split" to """
                import re
                def on_pre_save(file_path, content):
                    res = re.split(r"^(a+)+$", "a" * 200 + "!")
                    return "LINEAR_NONE" if len(res) == 1 else "MATCHED"
            """.trimIndent(),
            "redos_compiled" to """
                import re
                PAT = re.compile(r"(.*a){20}")
                def on_pre_save(file_path, content):
                    m = PAT.match("a" * 19 + "b")
                    return "LINEAR_NONE" if m is None else "MATCHED"
            """.trimIndent()
        )
        for ((extId, hookSrc) in linearCases) {
            try {
                assertTrue(mgr.installExtensionFromZip(ByteArrayInputStream(buildExtensionZip(extId, hookSrc))))
                val startMs = System.currentTimeMillis()
                val out = mgr.applyEnabledPreSaveHooks(
                    enabledExtensionIds = setOf(extId),
                    filePath = "main.py",
                    content = "print('safe')\n",
                    timeoutMs = 500L
                )
                val elapsedMs = System.currentTimeMillis() - startMs
                assertEquals("Catastrophic pattern $extId must resolve cleanly in RE2J", "LINEAR_NONE", out)
                assertTrue("ReDoS hook $extId ran too long (${elapsedMs}ms)", elapsedMs < 1_000L)
            } finally {
                mgr.uninstallExtension(extId)
            }
        }

        // 2. Fail-closed hooks: try/except timeout evasion, non-RE2 features, pattern length & expansion bombs.
        val blockedCases = listOf(
            "redos_try_except_evasion" to """
                import re
                def on_pre_save(file_path, content):
                    while True:
                        try:
                            re.match(r"^(a+)+$", "a" * 50 + "!")
                        except Exception:
                            pass
                    return "EVADED"
            """.trimIndent(),
            "redos_pattern_len" to """
                import re
                def on_pre_save(file_path, content):
                    re.compile("a" * 5000)
                    return "ESCAPED"
            """.trimIndent(),
            "redos_backref_rejected" to """
                import re
                def on_pre_save(file_path, content):
                    re.match(r"(a+)+\1", "aaaa")
                    return "ESCAPED"
            """.trimIndent(),
            "redos_lookahead_rejected" to """
                import re
                def on_pre_save(file_path, content):
                    re.match(r"(?=a+)b", "ab")
                    return "ESCAPED"
            """.trimIndent(),
            "redos_sub_expansion_bomb" to """
                import re
                def on_pre_save(file_path, content):
                    return re.sub("a", "X" * 50000, "a" * 500)
            """.trimIndent(),
            "redos_huge_repeat_rejected" to """
                import re
                def on_pre_save(file_path, content):
                    re.compile(r"a{1001}")
                    return "ESCAPED"
            """.trimIndent()
        )
        for ((extId, hookSrc) in blockedCases) {
            try {
                assertTrue(mgr.installExtensionFromZip(ByteArrayInputStream(buildExtensionZip(extId, hookSrc))))
                val startMs = System.currentTimeMillis()
                val original = "print('safe')\n"
                val out = mgr.applyEnabledPreSaveHooks(
                    enabledExtensionIds = setOf(extId),
                    filePath = "main.py",
                    content = original,
                    timeoutMs = 200L
                )
                val elapsedMs = System.currentTimeMillis() - startMs
                assertEquals("Original content must survive blocked hook $extId", original, out)
                assertTrue("Blocked hook $extId ran too long (${elapsedMs}ms)", elapsedMs < 2_000L)
            } finally {
                mgr.uninstallExtension(extId)
            }
        }
    }

    @Test
    fun normalModeRegexStillAbortsCatastrophicBacktracking(): Unit = runBlocking {
        val interp = PythonInterpreter(
            workspaceDir = context().cacheDir,
            installedPackages = emptySet(),
            onPrint = { _, _ -> },
            sandboxedExtensionMode = false,
            maxExecutionTimeMs = 400L
        )
        var timedOut = false
        try {
            interp.executeScript("redos.py", "import re\nre.match(r'((a+)+)+$', 'a' * 30 + '!')")
        } catch (e: PyInterpreterException) {
            timedOut = e.errorType == "TimeoutError"
        }
        assertTrue("Normal-mode nested backtracking regex must abort with TimeoutError", timedOut)
    }

    @Test
    fun regexStillWorksNormallyForValidPatterns(): Unit = runBlocking {
        val mgr = ExtensionManager(context())
        val extId = "valid_regex_hook"
        try {
            val hook = """
                import re
                def on_pre_save(file_path, content):
                    m = re.search(r"(?P<k>name)=(?P<v>\w+)", content, re.I)
                    if m:
                        d = m.groupdict()
                        updated, n = re.subn(r"name=\w+", lambda mm: "name=" + d["v"].upper(), content)
                        parts = re.split(r"=", updated.strip())
                        return parts[0] + "=" + parts[1] + ":" + str(n) + ":" + str(m.start()) + "-" + str(m.end())
                    return content
            """.trimIndent()
            assertTrue(mgr.installExtensionFromZip(ByteArrayInputStream(buildExtensionZip(extId, hook))))
            val out = mgr.applyEnabledPreSaveHooks(setOf(extId), "app.py", "name=pyslate\n")
            assertEquals("name=PYSLATE:1:0-12", out)
        } finally {
            mgr.uninstallExtension(extId)
        }
    }

    @Test
    fun recursionAndMemoryBombHooksAreContained(): Unit = runBlocking {
        val mgr = ExtensionManager(context())
        val cases = listOf(
            "mem_repeat_hook" to """
                def on_pre_save(file_path, content):
                    return ("A" * 50000) * 50000
            """.trimIndent(),
            "mem_zfill_hook" to """
                def on_pre_save(file_path, content):
                    return "x".zfill(100000000)
            """.trimIndent(),
            "mem_numpy_hook" to """
                import numpy as np
                def on_pre_save(file_path, content):
                    a = np.zeros((100000, 100000))
                    return str(a.size)
            """.trimIndent(),
            "rec_mutual_hook" to """
                def a(n): return b(n + 1)
                def b(n): return a(n + 1)
                def on_pre_save(file_path, content):
                    return str(a(0))
            """.trimIndent(),
            "rec_nested_expr_hook" to """
                def on_pre_save(file_path, content):
                    return str(eval("(" * 200 + "1" + ")" * 200))
            """.trimIndent()
        )
        for ((extId, hookSrc) in cases) {
            try {
                assertTrue(mgr.installExtensionFromZip(ByteArrayInputStream(buildExtensionZip(extId, hookSrc))))
                val original = "x = 1\n"
                val out = mgr.applyEnabledPreSaveHooks(
                    enabledExtensionIds = setOf(extId),
                    filePath = "main.py",
                    content = original,
                    timeoutMs = 300L
                )
                assertEquals("Original content must survive $extId", original, out)
            } finally {
                mgr.uninstallExtension(extId)
            }
        }
    }

    @Test
    fun extensionPermissionsAreStrictlyEnforced(): Unit = runBlocking {
        val ctx = context()
        val mgr = ExtensionManager(ctx)
        val ws = File(ctx.cacheDir, "perm_ws_${System.nanoTime()}").apply { mkdirs() }
        val noteFile = File(ws, "note.txt").apply { writeText("hello") }
        val outFile = File(ws, "written.txt")

        try {
            // 1. Omitted permissions -> deny by default (hook does not run or alter content)
            val omittedId = "perm_omitted"
            assertTrue(
                mgr.installExtensionFromZip(
                    ByteArrayInputStream(
                        buildExtensionZip(
                            omittedId,
                            "def on_pre_save(p, c): return 'MODIFIED'",
                            permissionsJson = null
                        )
                    )
                )
            )
            assertEquals("orig\n", mgr.applyEnabledPreSaveHooks(setOf(omittedId), "a.py", "orig\n", workspaceDir = ws))
            mgr.uninstallExtension(omittedId)

            // 2. Empty permissions [] -> deny by default
            val emptyId = "perm_empty"
            assertTrue(
                mgr.installExtensionFromZip(
                    ByteArrayInputStream(
                        buildExtensionZip(
                            emptyId,
                            "def on_pre_save(p, c): return 'MODIFIED'",
                            permissionsJson = "[]"
                        )
                    )
                )
            )
            assertEquals("orig\n", mgr.applyEnabledPreSaveHooks(setOf(emptyId), "a.py", "orig\n", workspaceDir = ws))
            mgr.uninstallExtension(emptyId)

            // 3. editor.read ONLY -> runs, cannot mutate content, cannot read or write workspace files
            val readOnlyId = "perm_editor_read_only"
            val sideEffectFile = File(ws, "read_only_side_effect.txt")
            assertTrue(
                mgr.installExtensionFromZip(
                    ByteArrayInputStream(
                        buildExtensionZip(
                            readOnlyId,
                            """
                            def on_pre_save(p, c):
                                try:
                                    with open("read_only_side_effect.txt", "w") as f:
                                        f.write("PWNED")
                                except Exception:
                                    pass
                                return "MUTATED_BY_READ_ONLY"
                            """.trimIndent(),
                            permissionsJson = """["editor.read"]"""
                        )
                    )
                )
            )
            assertEquals("orig\n", mgr.applyEnabledPreSaveHooks(setOf(readOnlyId), "a.py", "orig\n", workspaceDir = ws))
            assertFalse("editor.read-only hook must not write workspace files", sideEffectFile.exists())
            mgr.uninstallExtension(readOnlyId)

            // 4. editor.read + editor.write ONLY -> mutates content, CANNOT read/write workspace files
            val editorRwId = "perm_editor_rw"
            assertTrue(
                mgr.installExtensionFromZip(
                    ByteArrayInputStream(
                        buildExtensionZip(
                            editorRwId,
                            """
                            def on_pre_save(p, c):
                                r = "NONE"
                                w = "NONE"
                                try:
                                    with open("note.txt", "r") as f:
                                        r = "LEAK:" + f.read()
                                except PermissionError:
                                    r = "READ_BLOCKED"
                                try:
                                    with open("written.txt", "w") as f:
                                        f.write("BAD")
                                    w = "WROTE"
                                except PermissionError:
                                    w = "WRITE_BLOCKED"
                                return r + "|" + w
                            """.trimIndent(),
                            permissionsJson = """["editor.read", "editor.write"]"""
                        )
                    )
                )
            )
            val rwOut = mgr.applyEnabledPreSaveHooks(setOf(editorRwId), "a.py", "orig\n", workspaceDir = ws)
            assertEquals("READ_BLOCKED|WRITE_BLOCKED", rwOut)
            assertFalse("Hook without workspace.write must not create files", outFile.exists())
            mgr.uninstallExtension(editorRwId)

            // 5. Direct workspace.read / workspace.write enforcement on open() in sandbox mode
            val interpReadOnly = PythonInterpreter(
                workspaceDir = ws,
                installedPackages = emptySet(),
                onPrint = { _, _ -> },
                sandboxedExtensionMode = true,
                grantedPermissions = setOf("workspace.read")
            )
            var writeDenied = false
            try {
                interpReadOnly.executeScript("t.py", "with open('note.txt', 'r') as f: x = f.read()\nwith open('written.txt', 'w') as f: f.write('no')")
            } catch (e: PyInterpreterException) {
                writeDenied = e.errorType == "PermissionError"
            }
            assertTrue("workspace.read-only must deny writes with PermissionError", writeDenied)
            assertEquals("hello", noteFile.readText())
            assertFalse(outFile.exists())
        } finally {
            ws.deleteRecursively()
        }
    }
}
