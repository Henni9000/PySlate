package de.henni9000

import de.henni9000.runtime.PythonInterpreter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PythonInterpreterParityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val python3Binary: String? by lazy {
        val candidates = listOf("python3", "/usr/bin/python3", "/usr/local/bin/python3")
        candidates.firstOrNull { bin ->
            runCatching {
                val proc = ProcessBuilder(bin, "--version")
                    .redirectErrorStream(true)
                    .start()
                proc.waitFor() == 0
            }.getOrDefault(false)
        }
    }

    private fun runPySlate(source: String, workspace: File? = null): String = runBlocking {
        val lines = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = workspace,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> lines.add(msg) }
        )
        interp.executeScript("parity_test.py", source)
        lines.joinToString("\n")
    }

    private fun runRealPython3(source: String, workspace: File? = null): String? {
        val bin = python3Binary ?: return null
        val scriptFile = if (workspace != null) {
            File(workspace, "__cpython_ip_${System.nanoTime()}.py")
        } else {
            File.createTempFile("pyslate_ip_", ".py")
        }
        return try {
            scriptFile.writeText(source, Charsets.UTF_8)
            val proc = ProcessBuilder(bin, "-W", "ignore", scriptFile.absolutePath).apply {
                environment()["PYTHONUTF8"] = "1"
                environment()["PYTHONIOENCODING"] = "utf-8"
                if (workspace != null) directory(workspace)
                redirectErrorStream(true)
            }.start()
            val out = proc.inputStream.bufferedReader(Charsets.UTF_8).readText().trimEnd('\r', '\n')
            val code = proc.waitFor()
            require(code == 0) { "CPython failed ($code): $out" }
            out
        } finally {
            scriptFile.delete()
        }
    }

    private fun assertMatchesCPython(script: String, expectedStdout: String) {
        val trimmedExpected = expectedStdout.trimIndent().trimEnd('\n')
        val cleanScript = script.trimIndent()
        val actualPySlate = try {
            runPySlate(cleanScript)
        } catch (t: Throwable) {
            val debugLines = de.henni9000.runtime.PyLexer.splitLogicalLines(cleanScript)
                .joinToString("\n") { ll -> "L${ll.lineNumber}: ${ll.tokens.joinToString(" | ") { "${it.type}:${it.text}" }}" }
            throw AssertionError("PySlate failed: ${t.message}\n--- Logical lines ---\n$debugLines", t)
        }
        assertEquals("PySlate output differed from expected CPython output", trimmedExpected, actualPySlate)
        val cpythonOut = runRealPython3(cleanScript)
        if (cpythonOut != null) {
            assertEquals("PySlate output differed from live python3 output", cpythonOut, actualPySlate)
        }
    }

    @Test
    fun arithmetic_modulo_divmod_and_exact_pow() {
        assertMatchesCPython(
            script = """
                print(7.5 % -3.0)
                print(-7.5 % 3.0)
                print(divmod(-7, 3))
                print(divmod(7.5, -3.0))
                print(2 ** 60)
                print(pow(2, 60))
                print(pow(2, 10, 1000))
                print(-True, +True, +False)
            """,
            expectedStdout = """
                -1.5
                1.5
                (-3, 2)
                (-3.0, -1.5)
                1152921504606846976
                1152921504606846976
                24
                -1 1 0
            """
        )
    }

    @Test
    fun round_uses_bankers_rounding_and_preserves_types() {
        assertMatchesCPython(
            script = """
                print(round(2.5), repr(round(2.5)))
                print(round(3.5), repr(round(3.5)))
                print(round(2.5, None))
                print(repr(round(1.234, 0)))
                print(repr(round(25, -1)), repr(round(35, -1)))
                print(repr(round(25.0, -1)), repr(round(35.0, -1)))
            """,
            expectedStdout = """
                2 2
                4 4
                2
                1.0
                20 40
                20.0 40.0
            """
        )
    }

    @Test
    fun numbers_floats_repr_int_bases_and_special_floats() {
        assertMatchesCPython(
            script = """
                print(repr(1e20), repr(1e-5), repr(1e-6))
                print(repr(1e15), repr(1e16), repr(1e-4))
                print(repr(-0.0), repr(float("inf")), repr(float("-INF")), repr(float("nan")))
                print(int("0xff", 16), int("-0xff", 0), int("0b1011", 2), int("0o77", 8))
                print(chr(0x1f600), ord(chr(0x1f600)))
            """,
            expectedStdout = """
                1e+20 1e-05 1e-06
                1000000000000000.0 1e+16 0.0001
                -0.0 inf -inf nan
                255 -255 11 63
                😀 128512
            """
        )
    }

    @Test
    fun equality_nan_bool_containers_and_ordering() {
        assertMatchesCPython(
            script = """
                print(True == 1, False == 0, 1 in [True])
                print({"a": 1} == {"a": 1.0})
                print({1, 2} == {1.0, 2})
                print(float("nan") == float("nan"))
                print([1, 2, 3].index(2.0), (True, 2).count(1))
                print((2, "a") > (10, "a"), [2, 1] > [10, 0])
            """,
            expectedStdout = """
                True True True
                True
                True
                False
                1 1
                False False
            """
        )
    }

    @Test
    fun strings_raw_escapes_and_methods() {
        assertMatchesCPython(
            script = """
                print(r"foo\\", len(r"foo\\"))
                print(repr("it's"), repr("a\"b'c"))
                print("".splitlines(), "a\nb\n".splitlines(), "a\nb\n".splitlines(True))
                print("  a  b  c ".split(None, 1))
                print("a-b-c".rsplit("-", 1))
                print("hello-world".title(), "1abc DEF".capitalize())
                print("aaabbb".replace("a", "x", 2))
                print("hi".center(6, "-"), "+42".zfill(5))
                print("a:b:c".partition(":"), "a:b:c".rpartition(":"))
                print("AbC".swapcase(), "abc".islower(), "ABC".isupper())
            """,
            expectedStdout = """
                foo\\ 5
                "it's" 'a"b\'c'
                [] ['a', 'b'] ['a\n', 'b\n']
                ['a', 'b  c ']
                ['a-b', 'c']
                Hello-World 1abc def
                xxabbb
                --hi-- +0042
                ('a', ':', 'b:c') ('a:b', ':', 'c')
                aBc True True
            """
        )
    }

    @Test
    fun fstrings_and_str_format_mini_language() {
        assertMatchesCPython(
            script = """
                s = "hi"
                x = 3.14159
                print(f"{s=}")
                print(f"{s=!s}")
                print(f"{x=:.2f}")
                print(f"{s=!r:>6}")
                print(f"{'abc'!r}", f"{'abc'!s}")
                print(f"{42:05}", f"{'hi':10}|", f"{42:5}|")
                print(f"{1234567:,}", f"{1234.5:,.2f}", f"{0.256:.1%}")
                print(f"{42:+d}", f"{42:05x}", f"{5:08b}")
                print("{1}-{0}-{name}".format("A", "B", name="C"))
                print("{:.2f} {:>5}".format(3.14159, "x"))
                print("{{escaped}} {}".format("ok"))
            """,
            expectedStdout = """
                s='hi'
                s=hi
                x=3.14
                s=  'hi'
                'abc' abc
                00042 hi        |    42|
                1,234,567 1,234.50 25.6%
                +42 0002a 00000101
                B-A-C
                3.14     x
                {escaped} ok
            """
        )
    }

    @Test
    fun default_arguments_lambdas_and_closures() {
        assertMatchesCPython(
            script = """
                def append_item(val, bucket=[]):
                    bucket.append(val)
                    return list(bucket)

                print(append_item(1))
                print(append_item(2))

                fns = [lambda i=i: i * 2 for i in range(4)]
                print([f() for f in fns])

                def kw_only(a, *, b=10, **rest):
                    return a + b, sorted(rest.keys())

                print(kw_only(5, b=20, x=1, y=2))
            """,
            expectedStdout = """
                [1]
                [1, 2]
                [0, 2, 4, 6]
                (25, ['x', 'y'])
            """
        )
    }

    @Test
    fun classes_classmethod_property_del_and_dunders() {
        assertMatchesCPython(
            script = """
                class CounterBase:
                    kind = "base"

                    def __init__(self, value):
                        self._v = value

                    @classmethod
                    def make(cls, value):
                        return cls(value * 2)

                    @property
                    def value(self):
                        return self._v

                    @value.setter
                    def value(self, v):
                        self._v = v

                class SubCounter(CounterBase):
                    def __add__(self, other):
                        return SubCounter(self._v + other._v)

                    def __str__(self):
                        return f"Sub({self._v})"

                c1 = SubCounter.make(5)
                c2 = SubCounter(3)
                print(c1.value, str(c1 + c2))
                c1.value = 42
                c1.temp = 99
                del c1.temp
                print(c1.value, hasattr(c1, "temp"))
                print(callable(SubCounter), callable(c1.make), callable(42))
            """,
            expectedStdout = """
                10 Sub(13)
                42 False
                True True False
            """
        )
    }

    @Test
    fun exceptions_bare_reraise_and_contextlib_suppress() {
        assertMatchesCPython(
            script = """
                from contextlib import suppress

                def inner():
                    try:
                        int("bad")
                    except ValueError:
                        raise

                try:
                    inner()
                except ValueError as err:
                    print(type(err).__name__ if hasattr(err, "__class__") else "ValueError")
                    print(repr(ValueError()), repr(ValueError("bad")))

                try:
                    raise ZeroDivisionError
                except ZeroDivisionError:
                    print("caught class raise")

                ran_after = False
                with suppress(KeyError):
                    d = {"a": 1}
                    _ = d["missing"]
                    ran_after = True
                print("after suppress", ran_after)
            """,
            expectedStdout = """
                ValueError
                ValueError() ValueError('bad')
                caught class raise
                after suppress False
            """
        )
    }

    @Test
    fun dicts_collections_and_list_insert_semantics() {
        assertMatchesCPython(
            script = """
                from collections import Counter, defaultdict

                d = {"a": None, "b": 2}
                print(d.get("a", 99), d.get("missing", 99))
                print({"a": 1, "b": 2} | {"b": 20, "c": 30})

                c = Counter("abracadabra")
                print(c.most_common(2), c.get("z", 0))

                dd = defaultdict(list)
                dd["x"].append(10)
                print(dd["x"], dd.get("missing", "none"))

                nums = [1, 2, 3]
                nums.insert(-1, 99)
                print(nums)
            """,
            expectedStdout = """
                None 99
                {'a': 1, 'b': 20, 'c': 30}
                [('a', 5), ('b', 2)] 0
                [10] none
                [1, 2, 99, 3]
            """
        )
    }

    @Test
    fun stdlib_json_math_re_statistics_hashlib_base64() {
        assertMatchesCPython(
            script = """
                import json, math, re, statistics, hashlib, base64

                print(json.dumps("hello"))
                print(json.dumps({"b": 1, "a": [True, None, 2.5]}, sort_keys=True))
                print(json.loads('{"k": "v\\n1", "n": 42}'))

                print(math.gcd(12, 18), math.lcm(12, 18), math.comb(6, 2), math.perm(5, 2))
                print(math.isclose(0.1 + 0.2, 0.3), math.hypot(3, 4))
                print(statistics.mean([1, 2, 3, 4]), statistics.mode([1, 2, 2, 3]))

                pat = re.compile(r"\d+")
                print(pat.findall("a12b34c"), re.fullmatch(r"\d+", "1234").group(0), re.fullmatch(r"\d+", "12a") is None)
                print(hashlib.sha512(b"abc").hexdigest()[:12])
                print(base64.urlsafe_b64encode(b"hi?").decode())
                print(base64.urlsafe_b64decode(b"aGk_").decode())
            """,
            expectedStdout = """
                "hello"
                {"a": [true, null, 2.5], "b": 1}
                {'k': 'v\n1', 'n': 42}
                6 36 15 20
                True 5.0
                2.5 2
                ['12', '34'] 1234 True
                ddaf35a19361
                aGk_
                hi?
            """
        )
    }

    @Test
    fun multilevel_dotted_import_preserves_intermediate_packages() {
        val ws = tempFolder.newFolder("pkg_ws")
        val pkgB = File(ws, "pkg/sub").apply { mkdirs() }
        File(ws, "pkg/__init__.py").writeText("TOP = 'pkg_ok'\n")
        File(pkgB, "__init__.py").writeText("SUB = 'sub_ok'\n")
        File(pkgB, "leaf.py").writeText("VALUE = 123\n")

        val script = """
            import pkg.sub.leaf
            print(pkg.TOP, pkg.sub.SUB, pkg.sub.leaf.VALUE)
        """.trimIndent()

        val actual = runPySlate(script, workspace = ws)
        assertEquals("pkg_ok sub_ok 123", actual)
        val cpython = runRealPython3(script, workspace = ws)
        if (cpython != null) {
            assertEquals(cpython, actual)
        }
    }

    @Test
    fun slicing_unpacking_comprehensions_and_generators() {
        assertMatchesCPython(
            script = """
                print("abcdef"[::-1], "abcdef"[1:5:2])
                print([10, 20, 30, 40, 50][-4:-1], [10, 20, 30, 40, 50][::-2])
                a, *mid, b = [1, 2, 3, 4, 5]
                print(a, mid, b)
                x, y = 10, 20
                x, y = y, x
                print(x, y)
                print([(i, j) for i in range(3) if i != 1 for j in range(2)])
                print({k: k * k for k in range(4) if k % 2 == 0})
                print(sum(n * n for n in range(5)))

                def gen(limit):
                    for n in range(limit):
                        yield n * 10

                g = gen(3)
                print(next(g), next(g), list(g))
            """,
            expectedStdout = """
                fedcba bd
                [20, 30, 40] [50, 30, 10]
                1 [2, 3, 4] 5
                20 10
                [(0, 0), (0, 1), (2, 0), (2, 1)]
                {0: 0, 2: 4}
                30
                0 10 [20]
            """
        )
    }

    @Test
    fun functional_builtins_and_iterables() {
        assertMatchesCPython(
            script = """
                print(list(enumerate(["a", "b"], start=1)))
                print(list(zip([1, 2, 3], ["x", "y"])))
                print(list(map(lambda v: v + 1, [1, 2, 3])))
                print(list(filter(lambda v: v % 2 == 0, range(6))))
                print(any([0, "", None, 5]), all([1, True, "ok"]), all([1, 0, 2]))
                print(sorted(["pear", "fig", "apple"], key=lambda s: (len(s), s), reverse=True))
                print(min([], default="empty"), max(["hi", "hello", "a"], key=len))
                print("a".center(4, "-"), "ab".center(5, "-"))
            """,
            expectedStdout = """
                [(1, 'a'), (2, 'b')]
                [(1, 'x'), (2, 'y')]
                [2, 3, 4]
                [0, 2, 4]
                True True False
                ['apple', 'pear', 'fig']
                empty hello
                -a-- --ab-
            """
        )
    }

    @Test
    fun control_flow_chained_comparisons_match_and_closures() {
        assertMatchesCPython(
            script = """
                found = False
                for n in range(5):
                    if n == 9:
                        found = True
                        break
                else:
                    found = "no_break"
                print(found)

                print(1 < 2 < 3, 1 < 3 < 2, 2 == 2 != 5, "x" not in "abc")

                def make_acc(start):
                    total = start
                    def add(v):
                        nonlocal total
                        total += v
                        return total
                    return add

                acc = make_acc(10)
                print(acc(3), acc(7))

                def classify(val):
                    match val:
                        case [0, x]:
                            return f"pair:{x}"
                        case {"kind": k}:
                            return f"map:{k}"
                        case 1 | 2:
                            return "small"
                        case _:
                            return "other"

                print(classify([0, 99]), classify({"kind": "ok"}), classify(2), classify(9))
            """,
            expectedStdout = """
                no_break
                True False True True
                13 20
                pair:99 map:ok small other
            """
        )
    }

    @Test
    fun inheritance_super_isinstance_and_punct_strings() {
        assertMatchesCPython(
            script = """
                class Animal:
                    def __init__(self, name):
                        self.name = name
                    def speak(self):
                        return f"{self.name}:..."

                class Dog(Animal):
                    def __init__(self, name, breed):
                        super().__init__(name)
                        self.breed = breed
                    def speak(self):
                        return super().speak() + "woof"

                d = Dog("Rex", "Lab")
                print(d.speak(), isinstance(d, Animal), issubclass(Dog, Animal))
                tokens = ["-", "+", "for", "(", ")", "=", ":"]
                dmap = {"=": 1, "if": 2, ":": 3}
                print(",".join(tokens), dmap["if"], ":" in dmap)
            """,
            expectedStdout = """
                Rex:...woof True True
                -,+,for,(,),=,: 2 True
            """
        )
    }
}
