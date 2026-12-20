package de.henni9000

import de.henni9000.runtime.PythonInterpreter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PythonLanguageParityTest {

    private val python3Binary: String? by lazy {
        listOf("python3", "/usr/bin/python3", "/usr/local/bin/python3").firstOrNull { bin ->
            runCatching {
                ProcessBuilder(bin, "--version").redirectErrorStream(true).start().waitFor() == 0
            }.getOrDefault(false)
        }
    }

    private fun runPySlate(source: String): String = runBlocking {
        val lines = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = null,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> lines.add(msg) }
        )
        interp.executeScript("lang_parity.py", source.trimIndent())
        lines.joinToString("\n")
    }

    private fun runRealPython3(source: String): String? {
        val bin = python3Binary ?: return null
        val scriptFile = java.io.File.createTempFile("pyslate_lp_", ".py")
        return try {
            scriptFile.writeText(source.trimIndent(), Charsets.UTF_8)
            val proc = ProcessBuilder(bin, "-W", "ignore", scriptFile.absolutePath).apply {
                environment()["PYTHONUTF8"] = "1"
                environment()["PYTHONIOENCODING"] = "utf-8"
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

    private fun assertMatchesCPython(script: String) {
        val expected = runRealPython3(script)
        val actual = runPySlate(script)
        if (expected != null) {
            assertEquals("PySlate output differed from CPython 3", expected, actual)
        }
    }

    @Test
    fun unpacking_errors_and_starred_targets() {
        assertMatchesCPython(
            """
            a, *b, c = [1, 2, 3, 4, 5]
            print(a, b, c)
            x, *y = [10]
            print(x, y)
            for msg_case in [(1,), (1, 2, 3), (1, 2)]:
                try:
                    p, q = msg_case
                    print("ok", p, q)
                except ValueError as e:
                    print("ValueError", "many" if "many" in str(e) else "enough")
            res = []
            for u, v in [(1, 2), (3, 4)]:
                res.append((u, v))
            print(res)
            """
        )
    }

    @Test
    fun slice_assignment_and_slice_deletion() {
        assertMatchesCPython(
            """
            xs = [1, 2, 3, 4, 5]
            xs[1:4] = [20, 30]
            print(xs)
            xs[1:1] = [15, 16]
            print(xs)
            del xs[1:3]
            print(xs)
            ys = [0, 1, 2, 3, 4, 5]
            ys[::2] = [10, 20, 30]
            print(ys)
            del ys[1::2]
            print(ys)
            """
        )
    }

    @Test
    fun printf_string_formatting_and_fstrings() {
        assertMatchesCPython(
            """
            print("hello %s!" % "world")
            print("%s=%d %.2f %04d" % ("x", 7, 3.14159, 42))
            print("%% %s" % "ok")
            print("%(k)s:%(n)d" % {"k": "age", "n": 9})
            name = "Py"
            n = -42
            val = 1234567.89
            print(f"{n:05d} {val:,.2f} {1000000:_d} {'hi':^7}")
            print(f"{True:d} {name!r}")
            """
        )
    }

    @Test
    fun set_operators_and_incompatible_comparisons() {
        assertMatchesCPython(
            """
            a = {1, 2, 3}
            b = {2, 3, 4}
            print(sorted(a ^ b), sorted(a | b), sorted(a & b), sorted(a - b))
            print({1, 2} < {1, 2, 3}, {1, 2} <= {1, 2}, {1, 2, 3} > {2}, {1, 2} >= {1, 3})
            try:
                _ = 1 < "a"
                print("NO_ERROR")
            except TypeError:
                print("TypeError")
            try:
                _ = 1 << -1
                print("NO_ERROR")
            except ValueError:
                print("ValueError")
            print(1 is True, None is None, [1] is [1])
            """
        )
    }

    @Test
    fun unary_operators_and_matmul_augassign() {
        assertMatchesCPython(
            """
            print(+True, -True, +False, -False, ~0, ~5, ~(-1))
            try:
                _ = +"abc"
                print("NO_ERROR")
            except TypeError:
                print("TypeError")

            class Mat:
                def __init__(self, v):
                    self.v = v
                def __matmul__(self, other):
                    return Mat(self.v * other.v + 1)

            m = Mat(3)
            m @= Mat(4)
            print(m.v)
            """
        )
    }

    @Test
    fun exceptions_hierarchy_finally_return_and_with_targets() {
        assertMatchesCPython(
            """
            class AppError(Exception):
                pass
            class SubError(AppError):
                pass

            def test_finally():
                try:
                    raise ValueError("boom")
                finally:
                    return "overridden"

            print(test_finally())

            try:
                raise SubError("sub")
            except AppError as e:
                print("caught_app", isinstance(e, Exception), isinstance(e, SubError))

            try:
                d = {"a": 1}
                _ = d["missing"]
            except LookupError:
                print("caught_lookup")

            class PairCM:
                def __enter__(self):
                    return (10, 20)
                def __exit__(self, exc_type, exc_val, exc_tb):
                    return False

            with PairCM() as (left, right):
                print(left + right)
            """
        )
    }

    @Test
    fun class_dunders_repr_str_ordering_abs_bool_len_contains() {
        assertMatchesCPython(
            """
            class Box:
                def __init__(self, items):
                    self.items = list(items)
                def __repr__(self):
                    return f"Box({self.items!r})"
                def __len__(self):
                    return len(self.items)
                def __contains__(self, x):
                    return x in self.items
                def __lt__(self, other):
                    return len(self.items) < len(other.items)
                def __abs__(self):
                    return len(self.items) * 10

            b1 = Box([1, 2])
            b2 = Box([1, 2, 3])
            print(str(b1), repr(b1), bool(b1), bool(Box([])), len(b1))
            print(2 in b1, 9 in b1, b1 < b2, b2 < b1, abs(b1))

            class Greeter:
                def __init__(self, name):
                    self.name = name
                @staticmethod
                def tag():
                    return "G"
                @classmethod
                def create(cls, n):
                    return cls(n.upper())
                @property
                def label(self):
                    return f"[{self.name}]"

            g = Greeter.create("ada")
            print(g.tag(), g.label)
            """
        )
    }

    @Test
    fun comprehensions_generators_closures_and_match() {
        assertMatchesCPython(
            """
            matrix = [[1, 2], [3, 4], [5]]
            flat = [x * 10 for row in matrix if len(row) > 1 for x in row]
            print(flat)

            g = (x * x for x in range(4))
            print(next(g), next(g), list(g), list(g))

            def multi_gen():
                yield 1
                yield from (10, 20)
                yield 2
            print(list(multi_gen()))

            x = "outer"
            vals = [x for x in range(3)]
            print(x, vals)
            """
        )
    }
}
