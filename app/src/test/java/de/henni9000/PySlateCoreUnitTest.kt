package de.henni9000

import de.henni9000.editor.PythonDiagnosticsEngine
import de.henni9000.model.DiagnosticSeverity
import de.henni9000.runtime.ImportResolver
import de.henni9000.runtime.PythonInterpreter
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
            val mainSrc = de.henni9000.workspace.WorkspaceRepository.starterMainPy()
            val utilsSrc = de.henni9000.workspace.WorkspaceRepository.starterUtilsPy()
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
        val base = de.henni9000.model.SYNTAX_PRESETS.first()
        val edited = base.copy(keywordHex = "#FF00AA", stringHex = "#00FF88")
        val spec = edited.toCustomSpec()
        val parsed = de.henni9000.model.SyntaxColorPalette.fromCustomSpec(spec, base)
        assertEquals("custom", parsed.id)
        assertEquals("#FF00AA", parsed.keywordHex)
        assertEquals("#00FF88", parsed.stringHex)
        assertEquals(0xFF38BDF8.toInt(), de.henni9000.model.parseHexColorInt("#38BDF8"))
    }

    @Test
    fun pythonInterpreter_handlesComplexLanguageFeatures() = runBlocking {
        val output = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> output.add(msg) }
        )

        val script = """
            # 1. nonlocal closure & keyword-only params
            def make_acc(start, *, step=1):
                val = start
                def inc(delta=None):
                    nonlocal val
                    val += (step if delta is None else delta)
                    return val
                return inc

            acc = make_acc(10, step=3)
            print("nonlocal:", acc(), acc(2))

            # 2. yield / yield from / generator expression / next()
            def gen_range(n):
                for i in range(n):
                    yield i * 2

            def gen_combo():
                yield from gen_range(3)
                yield 99

            g = gen_combo()
            first = next(g)
            rest = list(g)
            gen_expr_sum = sum(x * x for x in range(1, 5))
            print("gen:", first, rest, gen_expr_sum)

            # 3. @property & @prop.setter + dunders
            class Box:
                def __init__(self, v):
                    self._v = v
                    self.items = [v, v * 2]
                @property
                def val(self):
                    return self._v
                @val.setter
                def val(self, nv):
                    self._v = nv * 10
                def __add__(self, other):
                    return Box(self._v + other._v)
                def __getitem__(self, idx):
                    return self.items[idx]
                def __setitem__(self, idx, nv):
                    self.items[idx] = nv
                def __call__(self, mul):
                    return self._v * mul
                def __eq__(self, other):
                    return self._v == other._v

            b1 = Box(2)
            b1.val = 5
            b2 = Box(50)
            b3 = b1 + b2
            b3[0] = 777
            print("prop_dunder:", b1.val, b1 == b2, b3.val, b3[0], b1(3))

            # 4. match / case pattern matching & walrus operator
            def handle(cmd):
                match cmd:
                    case ["move", x, y] if x > 0:
                        return f"move:{x},{y}"
                    case ["tag", *tags]:
                        return f"tags:{len(tags)}"
                    case {"type": "ping" | "pong", "id": pid}:
                        return f"net:{pid}"
                    case _:
                        return "other"

            if (n := len([1, 2, 3])) == 3:
                print("match:", handle(["move", 4, 5]), handle(["tag", "a", "b"]), handle({"type": "pong", "id": 7}), n)

            # 5. Exception hierarchy (LookupError -> KeyError, ArithmeticError -> ZeroDivisionError)
            caught = []
            try:
                d = {"a": 1}
                _ = d["missing"]
            except LookupError:
                caught.append("lookup")
            try:
                _ = 10 / 0
            except ArithmeticError:
                caught.append("arith")
            print("err:", caught)

            # 6. Custom iterable class (__iter__ + __next__)
            class Countdown:
                def __init__(self, n):
                    self.n = n
                def __iter__(self):
                    return self
                def __next__(self):
                    if self.n <= 0:
                        raise StopIteration("done")
                    cur = self.n
                    self.n -= 1
                    return cur

            print("iter_cls:", [x for x in Countdown(3)])
        """.trimIndent()

        interp.executeScript("complex_features.py", script)
        assertEquals(
            listOf(
                "nonlocal: 13 15",
                "gen: 0 [2, 4, 99] 30",
                "prop_dunder: 50 True 100 777 150",
                "match: move:4,5 tags:2 net:7 3",
                "err: ['lookup', 'arith']",
                "iter_cls: [3, 2, 1]"
            ),
            output
        )
    }

    @Test
    fun pythonInterpreter_handlesNestedRelativeCircularImportsAndSitePackages() = runBlocking {
        val wsDir = java.nio.file.Files.createTempDirectory("pyslate_ws_pkg_").toFile()
        val spDir = java.nio.file.Files.createTempDirectory("pyslate_sp_pkg_").toFile()
        try {
            // Nested package with relative imports inside workspace
            val pkgSub = java.io.File(wsDir, "mypkg/sub").apply { mkdirs() }
            java.io.File(wsDir, "mypkg/__init__.py").writeText("PKG_SCALE = 10\n")
            java.io.File(pkgSub, "__init__.py").writeText("")
            java.io.File(pkgSub, "helper.py").writeText(
                """
                from .. import PKG_SCALE
                def scaled(x):
                    return x * PKG_SCALE
                """.trimIndent()
            )

            // Circular imports A <-> B
            java.io.File(wsDir, "circ_a.py").writeText(
                """
                VAL_A = 4
                import circ_b
                def get_sum():
                    return VAL_A + circ_b.VAL_B
                """.trimIndent()
            )
            java.io.File(wsDir, "circ_b.py").writeText(
                """
                VAL_B = 8
                import circ_a
                """.trimIndent()
            )

            // External pure-Python package inside site-packages
            val extPkg = java.io.File(spDir, "tinylib").apply { mkdirs() }
            java.io.File(extPkg, "__init__.py").writeText("VERSION = '1.2.3'\n")
            java.io.File(extPkg, "mathx.py").writeText("def triple(n):\n    return n * 3\n")

            val output = mutableListOf<String>()
            val interp = PythonInterpreter(
                workspaceDir = wsDir,
                installedPackages = setOf("tinylib"),
                onPrint = { msg, _ -> output.add(msg) },
                sitePackagesDir = spDir
            )
            val mainScript = """
                from mypkg.sub.helper import scaled
                import circ_a
                import tinylib
                from tinylib.mathx import triple

                print(scaled(5), circ_a.get_sum(), tinylib.VERSION, triple(7))
            """.trimIndent()

            interp.executeScript("main.py", mainScript)
            assertEquals(listOf("50 12 1.2.3 21"), output)
        } finally {
            wsDir.deleteRecursively()
            spDir.deleteRecursively()
        }
    }

    @Test
    fun pythonStdlib_enrichedModulesWorkCleanly() = runBlocking {
        val output = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = setOf("yaml"),
            onPrint = { msg, _ -> output.add(msg) }
        )

        val script = """
            from collections import Counter, deque, defaultdict, namedtuple
            import itertools
            import functools
            from dataclasses import dataclass, asdict
            from io import StringIO
            import heapq
            import bisect
            from typing import List, Optional
            import yaml

            c = Counter("banana")
            dq = deque([2, 3])
            dq.appendleft(1)
            dd = defaultdict(list)
            dd["k"].append(99)
            Point = namedtuple("Point", ["x", "y"])
            pt = Point(3, 4)

            prod = list(itertools.product([1, 2], ["a"]))
            perms = list(itertools.permutations([1, 2], 2))
            tot = functools.reduce(lambda a, b: a + b, [1, 2, 3, 4])

            @functools.lru_cache(maxsize=8)
            def fib(n):
                return n if n < 2 else fib(n - 1) + fib(n - 2)

            @dataclass
            class User:
                name: str
                score: int = 10

            u = User("Ada", 42)
            buf = StringIO()
            buf.write("hi")
            h = [5, 1, 3]
            heapq.heapify(h)
            top = heapq.heappop(h)
            arr = [10, 20, 40]
            bisect.insort(arr, 30)
            hints: List[int] = [1, 2]
            parsed = yaml.safe_load("name: PySlate\nflag: true\nnums: [1, 2]")

            print(
                c.most_common(1)[0][0],
                dq.popleft(),
                dd["k"][0],
                pt.x + pt.y,
                len(prod),
                len(perms),
                tot,
                fib(8),
                asdict(u)["score"],
                buf.getvalue(),
                top,
                arr,
                parsed["name"],
                parsed["flag"],
                len(hints)
            )
        """.trimIndent()

        interp.executeScript("enriched.py", script)
        assertEquals(
            listOf("a 1 99 7 2 2 10 21 42 hi 1 [10, 20, 30, 40] PySlate True 2"),
            output
        )
    }

    @Test
    fun importResolver_extractPurePythonWheelSafelySkipsTraversalAndBinaries() {
        val tempDir = java.nio.file.Files.createTempDirectory("pyslate_whl_").toFile()
        try {
            val baos = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("coolpkg/__init__.py"))
                zos.write("ANSWER = 42\n".toByteArray())
                zos.closeEntry()

                zos.putNextEntry(java.util.zip.ZipEntry("coolpkg/native.so"))
                zos.write(byteArrayOf(0x7F, 0x45, 0x4C, 0x46))
                zos.closeEntry()

                zos.putNextEntry(java.util.zip.ZipEntry("../outside.py"))
                zos.write("print('bad')\n".toByteArray())
                zos.closeEntry()

                zos.putNextEntry(java.util.zip.ZipEntry("coolpkg-1.0.dist-info/METADATA"))
                zos.write("Name: coolpkg\n".toByteArray())
                zos.closeEntry()
            }

            val count = ImportResolver.extractPurePythonWheelStream(baos.toByteArray().inputStream(), tempDir)
            assertEquals(1, count)
            assertTrue(java.io.File(tempDir, "coolpkg/__init__.py").exists())
            assertTrue(!java.io.File(tempDir, "coolpkg/native.so").exists())
            assertTrue(!java.io.File(tempDir.parentFile, "outside.py").exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun pygameScaling_preservesExactAspectRatioAcrossPhonesAndTablets() {
        val cases = listOf(
            // Portrait phone 380x420 box with 640x480 game
            listOf(640, 480, 380f, 420f),
            // Landscape tablet 920x520 box with 800x600 game
            listOf(800, 600, 920f, 520f),
            // Tall mobile portrait game 300x700 inside tablet 920x520
            listOf(300, 700, 920f, 520f),
            // Ultra-wide 1200x200 inside 500x400
            listOf(1200, 200, 500f, 400f),
            // Square 512x512 inside 1080x640
            listOf(512, 512, 1080f, 640f)
        )
        for (c in cases) {
            val cw = c[0] as Int
            val ch = c[1] as Int
            val mw = c[2] as Float
            val mh = c[3] as Float
            val (fw, fh) = de.henni9000.ui.components.computeFittedCanvasSize(cw, ch, mw, mh)
            assertTrue("Width must fit container ($fw <= $mw)", fw <= mw + 0.01f)
            assertTrue("Height must fit container ($fh <= $mh)", fh <= mh + 0.01f)
            assertTrue("Width & height positive", fw > 0f && fh > 0f)
            val expectedRatio = cw.toFloat() / ch.toFloat()
            val actualRatio = fw / fh
            assertEquals("Aspect ratio must remain exact ($cw x $ch)", expectedRatio, actualRatio, 0.002f)
        }
    }

    @Test
    fun diagnosticsEngine_acceptsMatchCaseAndDetectsAndroidAutoImport() {
        val modern = """
            def route(val):
                match val:
                    case 1:
                        return "one"
                    case _:
                        return "many"

            def notify_user():
                android.toast("Ready")
        """.trimIndent()
        val issues = PythonDiagnosticsEngine.lintPython("app.py", modern, ruffEnabled = true)
        assertTrue(issues.none { it.severity == DiagnosticSeverity.ERROR })

        val missing = PythonDiagnosticsEngine.detectMissingAutoImports(modern)
        assertTrue(missing.contains("android"))
    }

    @Test
    fun completionEngine_resolvesImportsAliasesDefinedFunctionsSelfFieldsAndSitePackages() {
        val wsDir = java.nio.file.Files.createTempDirectory("pyslate_comp_ws_").toFile()
        val spDir = java.nio.file.Files.createTempDirectory("pyslate_comp_sp_").toFile()
        try {
            java.io.File(wsDir, "helpers.py").writeText(
                """
                DEFAULT_SCALE = 2
                def format_score(pts: int) -> str:
                    return f"{pts}"
                class Box:
                    def size(self) -> int:
                        return 1
                """.trimIndent()
            )
            val extPkg = java.io.File(spDir, "tinylib").apply { mkdirs() }
            java.io.File(extPkg, "__init__.py").writeText("VERSION = '1.0'\ndef ping() -> str:\n    return 'pong'\n")
            java.io.File(extPkg, "submod.py").writeText("def fast_add(a, b):\n    return a + b\n")

            val src = """
                import math
                import json as js
                from collections import Counter
                import helpers
                import tinylib

                def compute_bonus(level: int) -> int:
                    return level * 10

                class Tracker:
                    def __init__(self, initial):
                        self.total = initial

                    def bump(self):
                        self.
                        return self.total

                msg = "alpha beta"
                tracker = Tracker(5)
                math.
                js.
                helpers.
                tinylib.
                tracker.
                msg.spl
                comp
            """.trimIndent()

            val lines = src.lines()

            // 1. Direct stdlib member completion after `.`
            val mathLine = lines.indexOfFirst { it.trim() == "math." }
            val mathItems = de.henni9000.editor.PythonCompletionEngine.computeCompletions(
                src, mathLine, lines[mathLine].length, listOf("tinylib"), wsDir, spDir
            )
            assertTrue(mathItems.any { it.label == "sqrt" })
            assertTrue(mathItems.any { it.label == "pi" })

            // 2. Module alias `import json as js`
            val jsLine = lines.indexOfFirst { it.trim() == "js." }
            val jsItems = de.henni9000.editor.PythonCompletionEngine.computeCompletions(
                src, jsLine, lines[jsLine].length, listOf("tinylib"), wsDir, spDir
            )
            assertTrue(jsItems.any { it.label == "dumps" })
            assertTrue(jsItems.any { it.label == "loads" })

            // 3. `self.` inside class completes fields & methods
            val selfLine = lines.indexOfFirst { it.trim() == "self." }
            val selfItems = de.henni9000.editor.PythonCompletionEngine.computeCompletions(
                src, selfLine, lines[selfLine].length, listOf("tinylib"), wsDir, spDir
            )
            assertTrue(selfItems.any { it.label == "total" })
            assertTrue(selfItems.any { it.label == "bump" })

            // 4. Local workspace .py module members
            val helperLine = lines.indexOfFirst { it.trim() == "helpers." }
            val helperItems = de.henni9000.editor.PythonCompletionEngine.computeCompletions(
                src, helperLine, lines[helperLine].length, listOf("tinylib"), wsDir, spDir
            )
            assertTrue(helperItems.any { it.label == "format_score" })
            assertTrue(helperItems.any { it.label == "DEFAULT_SCALE" })

            // 5. Installed site-packages symbols and submodules
            val tinyLine = lines.indexOfFirst { it.trim() == "tinylib." }
            val tinyItems = de.henni9000.editor.PythonCompletionEngine.computeCompletions(
                src, tinyLine, lines[tinyLine].length, listOf("tinylib"), wsDir, spDir
            )
            assertTrue(tinyItems.any { it.label == "ping" })
            assertTrue(tinyItems.any { it.label == "submod" })

            // 6. Variable inferred from local class (`tracker = Tracker(5)`)
            val trLine = lines.indexOfFirst { it.trim() == "tracker." }
            val trItems = de.henni9000.editor.PythonCompletionEngine.computeCompletions(
                src, trLine, lines[trLine].length, listOf("tinylib"), wsDir, spDir
            )
            assertTrue(trItems.any { it.label == "bump" })
            assertTrue(trItems.any { it.label == "total" })

            // 7. Inferred str variable methods (`msg.spl`)
            val msgLine = lines.indexOfFirst { it.trim() == "msg.spl" }
            val msgItems = de.henni9000.editor.PythonCompletionEngine.computeCompletions(
                src, msgLine, lines[msgLine].length, listOf("tinylib"), wsDir, spDir
            )
            assertTrue(msgItems.any { it.label == "split" })

            // 8. Locally defined function (`compute_bonus`)
            val compLine = lines.indexOfFirst { it.trim() == "comp" }
            val compItems = de.henni9000.editor.PythonCompletionEngine.computeCompletions(
                src, compLine, lines[compLine].length, listOf("tinylib"), wsDir, spDir
            )
            assertTrue(compItems.any { it.label == "compute_bonus" })

            // 9. `from collections import Co` & `from helpers import for`
            val fromStd = de.henni9000.editor.PythonCompletionEngine.computeCompletions(
                "from collections import Co", 0, "from collections import Co".length, emptyList(), wsDir, spDir
            )
            assertTrue(fromStd.any { it.label == "Counter" })

            val fromWs = de.henni9000.editor.PythonCompletionEngine.computeCompletions(
                "from helpers import for", 0, "from helpers import for".length, emptyList(), wsDir, spDir
            )
            assertTrue(fromWs.any { it.label == "format_score" })
        } finally {
            wsDir.deleteRecursively()
            spDir.deleteRecursively()
        }
    }

    @Test
    fun docsCatalog_filtersCategoriesAndMatchesQueries() {
        val all = de.henni9000.editor.PythonDocsCatalog.search("", de.henni9000.editor.DocCategory.ALL)
        assertTrue(all.size >= 25)

        val androidItems = de.henni9000.editor.PythonDocsCatalog.search("toast", de.henni9000.editor.DocCategory.ANDROID_GUI)
        assertEquals(1, androidItems.size)
        assertEquals("android.toast", androidItems.first().title)

        val builtinOnly = de.henni9000.editor.PythonDocsCatalog.search("toast", de.henni9000.editor.DocCategory.BUILTINS)
        assertTrue(builtinOnly.isEmpty())

        val snippetMatches = de.henni9000.editor.PythonDocsCatalog.search("dataclass", de.henni9000.editor.DocCategory.SNIPPETS)
        assertTrue(snippetMatches.any { it.snippetCode.contains("@dataclass") })
    }

    @Test
    fun appVersion_parsesAndOrdersPreOneZeroSemVerAccurately() {
        val alpha = de.henni9000.update.AppVersion.parseOrNull("v0.2.0-alpha.1")!!
        val beta = de.henni9000.update.AppVersion.parseOrNull("v0.2.0-beta.2")!!
        val v020 = de.henni9000.update.AppVersion.parseOrNull("0.2.0", versionCode = 2)!!
        val v020Build3 = de.henni9000.update.AppVersion.parseOrNull("v0.2.0+build3")!!
        val v021 = de.henni9000.update.AppVersion.parseOrNull("v0.2.1")!!
        val v0100 = de.henni9000.update.AppVersion.parseOrNull("v0.10.0")!!
        val v100 = de.henni9000.update.AppVersion.parseOrNull("1.0.0")!!

        assertTrue(v020.isPreOneZero)
        assertTrue(!v100.isPreOneZero)
        assertTrue(alpha < beta)
        assertTrue(beta < v020)
        assertTrue(v020 < v021)
        assertTrue(v021 < v0100)
        assertTrue(v0100 < v100)
        assertTrue(v021.isNewerThan(v020))
        assertTrue(v020Build3.isNewerThan(v020))
        assertTrue(!v020.isNewerThan(v021))
    }

    @Test
    fun completionEngine_parsesPyiStubsChainedTypesAndDocumentSymbols() {
        val spDir = java.nio.file.Files.createTempDirectory("pyslate_pyi_sp_").toFile()
        try {
            val stubPkg = java.io.File(spDir, "myclient").apply { mkdirs() }
            java.io.File(stubPkg, "__init__.pyi").writeText(
                """
                DEFAULT_TIMEOUT = 10
                class ApiClient:
                    def fetch_user(self, uid: int) -> dict: ...
                    def health(self) -> str: ...
                def connect(url: str) -> ApiClient: ...
                """.trimIndent()
            )

            val code = """
                import requests
                import myclient

                class Service:
                    def run(self):
                        pass

                def helper(arg):
                    return arg

                resp = requests.get("https://example.com")
                client = myclient.connect("https://api.local")
                resp.
                client.
                myclient.
            """.trimIndent()
            val lines = code.lines()

            // 1. Chained requests.Response methods
            val respLine = lines.indexOfFirst { it.trim() == "resp." }
            val respItems = de.henni9000.editor.PythonCompletionEngine.computeCompletions(
                code, respLine, lines[respLine].length, listOf("requests", "myclient"), null, spDir
            )
            assertTrue(respItems.any { it.label == "json" })
            assertTrue(respItems.any { it.label == "status_code" })

            // 2. .pyi stub top-level & return-type inference (`client = myclient.connect(...)`)
            val myclientLine = lines.indexOfFirst { it.trim() == "myclient." }
            val pkgItems = de.henni9000.editor.PythonCompletionEngine.computeCompletions(
                code, myclientLine, lines[myclientLine].length, listOf("myclient"), null, spDir
            )
            assertTrue(pkgItems.any { it.label == "connect" })
            assertTrue(pkgItems.any { it.label == "DEFAULT_TIMEOUT" })

            val clientLine = lines.indexOfFirst { it.trim() == "client." }
            val clientItems = de.henni9000.editor.PythonCompletionEngine.computeCompletions(
                code, clientLine, lines[clientLine].length, listOf("myclient"), null, spDir
            )
            assertTrue(clientItems.any { it.label == "fetch_user" })
            assertTrue(clientItems.any { it.label == "health" })

            // 3. Symbol Outline extraction
            val symbols = de.henni9000.editor.PythonCompletionEngine.parseDocumentSymbols(code)
            assertTrue(symbols.any { it.name == "Service" && it.kind == de.henni9000.model.SymbolKind.CLASS })
            assertTrue(symbols.any { it.name == "run" && it.kind == de.henni9000.model.SymbolKind.METHOD })
            assertTrue(symbols.any { it.name == "helper" && it.kind == de.henni9000.model.SymbolKind.FUNCTION })
        } finally {
            spDir.deleteRecursively()
        }
    }

    @Test
    fun pythonInterpreter_injectsCustomArgvAndEnviron() = runBlocking {
        val output = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> output.add(msg) }
        )
        interp.setCustomArgv("cli.py", listOf("--mode", "fast"))
        interp.setCustomEnv(mapOf("PYSLATE_ENV" to "staging"))

        val script = """
            import sys
            import os
            print(sys.argv[0], sys.argv[1], sys.argv[2], os.environ.get("PYSLATE_ENV"))
        """.trimIndent()
        interp.executeScript("cli.py", script)
        assertEquals(listOf("cli.py --mode fast staging"), output)
    }

    @Test
    fun appVersion_parsesEpochsAndDetectsManualReinstallBoundary() {
        val legacy = de.henni9000.update.AppVersion.parseOrNull("v0.5.0")!!
        val v060a = de.henni9000.update.AppVersion.parseOrNull("v0.6.0_a")!!
        val v061a = de.henni9000.update.AppVersion.parseOrNull("0.6.1_a")!!
        val v070b = de.henni9000.update.AppVersion.parseOrNull("v0.7.0_b")!!

        assertEquals("0.6.0_a", v060a.formatted)
        assertEquals("v0.6.0_a", v060a.formattedTag)
        assertEquals("a", v060a.normalizedEpoch)
        assertTrue(v060a.isNewerThan(legacy))
        assertTrue(v061a.isNewerThan(v060a))
        assertTrue(v070b.isNewerThan(v061a))

        // Cross-epoch requires manual Downloads-folder reinstall; same-epoch upgrades in-place
        assertTrue(v060a.requiresManualReinstallFrom(legacy))
        assertTrue(!v061a.requiresManualReinstallFrom(v060a))
        assertTrue(v070b.requiresManualReinstallFrom(v061a))
    }

    @Test
    fun updateChecker_parsesUpdateNoticeEpochSections() {
        val rawNotice = """
            # PySlate Update Notice
            <!-- UPDATE_NOTICE_START -->
            ## Epoch `_a` (v0.6.0_a+) — Private Signing
            **Manual Reinstall Required:** Download to Downloads and reinstall.
            ## Epoch `_b` (v0.7.0_b+) — Engine Overhaul
            Download `_b` APK to Downloads before uninstalling `_a`.
            <!-- UPDATE_NOTICE_END -->
        """.trimIndent()

        val parsedA = de.henni9000.update.GitHubUpdateChecker.parseUpdateNotice(rawNotice, "a")!!
        val parsedB = de.henni9000.update.GitHubUpdateChecker.parseUpdateNotice(rawNotice, "b")!!
        assertTrue(parsedA.contains("Manual Reinstall Required"))
        assertTrue(!parsedA.contains("Engine Overhaul"))
        assertTrue(parsedB.contains("uninstall"))
    }
}
