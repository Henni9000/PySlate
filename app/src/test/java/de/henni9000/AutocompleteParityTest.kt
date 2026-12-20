package de.henni9000

import de.henni9000.editor.CompletionSuggestionKind
import de.henni9000.editor.PythonCompletionCatalog
import de.henni9000.editor.PythonCompletionEngine
import de.henni9000.editor.PythonLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AutocompleteParityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val python3BinaryAndVersion: Pair<String, String>? by lazy {
        val candidates = listOf("python3", "/usr/bin/python3", "/usr/local/bin/python3")
        for (bin in candidates) {
            val ver = runCatching {
                val proc = ProcessBuilder(bin, "--version").apply {
                    environment()["PYTHONUTF8"] = "1"
                    environment()["PYTHONIOENCODING"] = "utf-8"
                    redirectErrorStream(true)
                }.start()
                val out = proc.inputStream.bufferedReader(Charsets.UTF_8).readText().trim()
                if (proc.waitFor() == 0) out else null
            }.getOrNull()
            if (ver != null) return@lazy bin to ver
        }
        null
    }

    private fun runPyJson(script: String): String {
        val (bin, _) = python3BinaryAndVersion ?: return ""
        val scriptFile = File.createTempFile("pyslate_ac_", ".py")
        return try {
            scriptFile.writeText(script, Charsets.UTF_8)
            val proc = ProcessBuilder(bin, "-W", "ignore", scriptFile.absolutePath).apply {
                environment()["PYTHONUTF8"] = "1"
                environment()["PYTHONIOENCODING"] = "utf-8"
                redirectErrorStream(true)
            }.start()
            val out = proc.inputStream.bufferedReader(Charsets.UTF_8).readText().trim()
            require(proc.waitFor() == 0) { "python3 ($bin) probe failed: $out" }
            out
        } finally {
            scriptFile.delete()
        }
    }

    private fun labelsAtEnd(code: String, sitePackages: File? = null): Set<String> {
        val normalized = code.trimIndent()
        val lines = normalized.lines()
        val lastLineIdx = lines.lastIndex
        val lastCol = lines[lastLineIdx].length
        return PythonCompletionEngine.computeCompletions(
            sourceText = normalized,
            lineIndex = lastLineIdx,
            column = lastCol,
            sitePackagesDir = sitePackages
        ).map { it.label }.toSet()
    }

    @Test
    fun catalog_matches_cpython_keywords_and_softkeywords() {
        val pyOut = runPyJson("import keyword; print('\\n'.join(keyword.kwlist + getattr(keyword, 'softkwlist', [])))")
        if (pyOut.isBlank()) return
        val expected = pyOut.lines().filter { it.isNotBlank() }.toSet()
        val catalogKw = PythonCompletionCatalog.KEYWORDS.toSet()
        val missingCatalog = expected - catalogKw
        val pyVersion = python3BinaryAndVersion?.second ?: "unknown"
        assertEquals("Missing keywords in PythonCompletionCatalog.KEYWORDS ($pyVersion): $missingCatalog", emptySet<String>(), missingCatalog)
        val langKw = PythonLanguage.PYTHON_KEYWORDS
        val missingLang = expected - langKw
        assertEquals("Missing keywords in PythonLanguage.PYTHON_KEYWORDS ($pyVersion): $missingLang", emptySet<String>(), missingLang)
    }

    @Test
    fun catalog_matches_all_cpython_builtins_and_exceptions() {
        val pyOut = runPyJson("import builtins; print('\\n'.join(n for n in dir(builtins) if not n.startswith('_')))")
        if (pyOut.isBlank()) return
        val expected = pyOut.lines().filter { it.isNotBlank() && it !in setOf("True", "False", "None") }.toSet()
        val actual = PythonCompletionCatalog.BUILTIN_FUNCTIONS.map { it.name }.toSet()
        val missing = expected - actual
        val pyVersion = python3BinaryAndVersion?.second ?: "unknown"
        assertEquals("Missing builtins in PythonCompletionCatalog.BUILTIN_FUNCTIONS ($pyVersion): $missing", emptySet<String>(), missing)
    }

    @Test
    fun catalog_matches_all_cpython_builtin_type_methods() {
        val pyOut = runPyJson(
            """
            import builtins
            for t in (str, bytes, bytearray, list, tuple, dict, set, frozenset, int, float, complex):
                ms = [m for m in dir(t) if not m.startswith('_')]
                print(t.__name__ + ':' + ','.join(ms))
            """.trimIndent()
        )
        if (pyOut.isBlank()) return
        val mismatches = mutableListOf<String>()
        for (line in pyOut.lines()) {
            if (!line.contains(':')) continue
            val (typeName, rawMembers) = line.split(':', limit = 2)
            val expected = rawMembers.split(',').filter { it.isNotBlank() }.toSet()
            val actual = (PythonCompletionCatalog.TYPE_MEMBERS[typeName] ?: emptyList()).map { it.name }.toSet()
            val missing = expected - actual
            if (missing.isNotEmpty()) {
                mismatches.add("$typeName missing: $missing")
            }
        }
        val pyVersion = python3BinaryAndVersion?.second ?: "unknown"
        assertEquals("Missing TYPE_MEMBERS vs CPython ($pyVersion): $mismatches", emptyList<String>(), mismatches)
    }

    @Test
    fun catalog_covers_all_implemented_stdlib_modules_and_submodules() {
        val requiredModules = listOf(
            "math", "cmath", "random", "time", "datetime", "json", "re", "os", "sys",
            "pathlib", "io", "collections", "itertools", "functools", "statistics", "string",
            "hashlib", "base64", "uuid", "urllib", "urllib.parse", "csv", "dataclasses",
            "enum", "copy", "heapq", "bisect", "textwrap", "logging", "unittest", "typing",
            "decimal", "fractions", "struct", "glob", "shutil", "abc", "contextlib", "pprint",
            "html", "html.parser", "http", "http.client", "email", "email.utils", "mimetypes",
            "fnmatch", "zlib", "gzip", "zipfile", "hmac", "secrets", "unicodedata", "locale",
            "codecs", "numbers", "argparse", "ipaddress", "pickle", "keyword", "linecache",
            "difflib", "xml", "xml.etree", "xml.etree.ElementTree", "collections.abc",
            "warnings", "types", "operator", "inspect", "importlib", "importlib.metadata",
            "importlib.util", "weakref", "platform", "errno", "threading", "queue",
            "traceback", "tempfile", "gc", "numpy", "pandas", "scipy", "matplotlib",
            "matplotlib.pyplot", "pygame", "pygame.gfxdraw"
        )
        val stdlibSet = PythonCompletionCatalog.STDLIB_MODULES.toSet()
        val missingStd = requiredModules.filterNot { it in stdlibSet }
        assertEquals("Missing modules in STDLIB_MODULES: $missingStd", emptyList<String>(), missingStd)

        val emptyMembers = requiredModules.filter { mod ->
            val src = "import $mod\n$mod."
            PythonCompletionEngine.computeCompletions(src, 1, mod.length + 1).isEmpty()
        }
        assertEquals("Modules with empty resolved members: $emptyMembers", emptyList<String>(), emptyMembers)
    }

    @Test
    fun completion_engine_infers_literals_chains_and_subscripts() {
        assertTrue(labelsAtEnd("\"hello\".").containsAll(listOf("upper", "casefold", "split", "encode")))
        assertTrue(labelsAtEnd("b\"hello\".").containsAll(listOf("decode", "hex", "split", "removeprefix")))
        assertTrue(labelsAtEnd("[1, 2, 3].").containsAll(listOf("append", "extend", "pop", "sort")))
        assertTrue(labelsAtEnd("{\"a\": 1}.").containsAll(listOf("get", "keys", "items", "popitem")))
        assertTrue(labelsAtEnd("{1, 2, 3}.").containsAll(listOf("add", "union", "issubset", "symmetric_difference")))
        assertTrue(labelsAtEnd("(1, 2).").containsAll(listOf("count", "index")))
        assertTrue(labelsAtEnd("(42).").containsAll(listOf("bit_length", "to_bytes", "as_integer_ratio", "is_integer")))
        assertTrue(
            labelsAtEnd(
                """
                s = " a,b "
                s.strip().
                """
            ).containsAll(listOf("split", "upper", "replace"))
        )
        assertTrue(
            labelsAtEnd(
                """
                parts = "a,b".split(",")
                parts[0].
                """
            ).containsAll(listOf("upper", "strip", "startswith"))
        )
        assertTrue(
            labelsAtEnd(
                """
                d = {"k": "val"}
                d.get("k", "").
                """
            ).containsAll(listOf("upper", "split"))
        )
    }

    @Test
    fun completion_engine_infers_with_for_except_return_types_and_inherited_self() {
        assertTrue(
            labelsAtEnd(
                """
                class Base:
                    def base_method(self):
                        pass

                class Child(Base):
                    def __init__(self, name):
                        self.name = name
                    def child_method(self):
                        self.
                """
            ).containsAll(listOf("name", "base_method", "child_method"))
        )

        assertTrue(
            labelsAtEnd(
                """
                class User:
                    def greet(self):
                        return "hi"

                def make_user() -> User:
                    return User()

                u = make_user()
                u.
                """
            ).contains("greet")
        )

        assertTrue(
            labelsAtEnd(
                """
                with open("data.txt") as f:
                    f.
                """
            ).containsAll(listOf("read", "readline", "readlines", "write", "close"))
        )

        assertTrue(
            labelsAtEnd(
                """
                words = ["hello", "world"]
                for w in words:
                    w.
                """
            ).containsAll(listOf("upper", "strip", "split"))
        )

        assertTrue(
            labelsAtEnd(
                """
                try:
                    x = int("bad")
                except ValueError as err:
                    err.
                """
            ).contains("args")
        )
    }

    @Test
    fun completion_engine_resolves_pyi_stubs_and_nested_packages() {
        val sp = tempFolder.newFolder("sp_pyi")
        val pkg = File(sp, "mylib").apply { mkdirs() }
        File(pkg, "__init__.pyi").writeText(
            """
            def fast_call(x: int) -> str: ...
            class Engine:
                def run_step(self) -> None: ...
            """.trimIndent()
        )
        assertTrue(labelsAtEnd("from mylib import ", sp).containsAll(listOf("fast_call", "Engine")))
        val engSuggs = PythonCompletionEngine.computeCompletions(
            "from mylib import Engine\ne = Engine()\ne.",
            2,
            2,
            sitePackagesDir = sp
        )
        assertTrue(engSuggs.any { it.label == "run_step" && it.kind == CompletionSuggestionKind.METHOD })
    }
}
