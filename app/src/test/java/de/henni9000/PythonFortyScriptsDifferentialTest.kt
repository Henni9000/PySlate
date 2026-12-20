package de.henni9000

import de.henni9000.runtime.PythonInterpreter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 40 real-world differential parity scripts executed against BOTH vanilla CPython 3
 * and PySlate's custom Kotlin PythonInterpreter, asserting byte-for-byte stdout equality.
 */
class PythonFortyScriptsDifferentialTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val python3Binary: String? by lazy {
        listOf("python3", "/usr/bin/python3", "/usr/local/bin/python3").firstOrNull { bin ->
            runCatching {
                ProcessBuilder(bin, "--version").redirectErrorStream(true).start().waitFor() == 0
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
        interp.executeScript("diff_script.py", source)
        lines.joinToString("\n")
    }

    private fun runCPython(source: String, workspace: File? = null): String? {
        val bin = python3Binary ?: return null
        val scriptFile = if (workspace != null) {
            File(workspace, "__cpython_runner__.py").apply { writeText(source, Charsets.UTF_8) }
        } else {
            tempFolder.newFile("__cpython_runner_${System.nanoTime()}.py").apply { writeText(source, Charsets.UTF_8) }
        }
        return try {
            val proc = ProcessBuilder(bin, "-W", "ignore", scriptFile.absolutePath).apply {
                environment()["PYTHONUTF8"] = "1"
                environment()["PYTHONIOENCODING"] = "utf-8"
                if (workspace != null) directory(workspace)
                redirectErrorStream(true)
            }.start()
            val out = proc.inputStream.bufferedReader(Charsets.UTF_8).readText().trimEnd('\r', '\n')
            val code = proc.waitFor()
            require(code == 0) { "Vanilla python3 failed (exit $code):\n$out" }
            out
        } finally {
            scriptFile.delete()
        }
    }

    private fun assertExactParity(script: String, workspace: File? = null, trimIndent: Boolean = true) {
        val src = if (trimIndent) script.trimIndent() else script
        val expected = runCPython(src, workspace)
        val actual = runPySlate(src, workspace)
        if (expected != null) {
            assertEquals("Output mismatch between PySlate and vanilla Python 3", expected, actual)
        }
    }

    // 01: BOM, CRLF, whitespace-only blank lines, trailing spaces/tabs
    @Test
    fun s01_bom_crlf_and_phantom_whitespace() {
        val raw = "\uFEFFdef greet(name):   \r\n" +
            "    \r\n" +
            "    msg = \"hi \" + name  \t \r\n" +
            "   \t  \r\n" +
            "    return msg\r\n" +
            "print(greet(\"PySlate\"))   \r\n" +
            "\r\n" +
            "print(1 + 2)  \r\n"
        assertExactParity(raw, workspace = tempFolder.newFolder("ws_bom"), trimIndent = false)
    }

    // 02: Comments, '#' inside strings, semicolons, backslash continuation
    @Test
    fun s02_comments_hashes_semicolons_and_line_continuation() {
        assertExactParity(
            """
            # leading comment
            a = 1; b = 2; c = a + b  # trailing comment
            s = "color: #ff00aa # not a comment"  # real comment
            t = 'single # hash with \'quote\''
            total = 10 + 20 + \
                30 + \
                40
            print(a, b, c, s, t, total)
            if True: x = 7; y = x * 2; print(x, y)
            """
        )
    }

    // 03: Triple-quoted strings, raw strings, adjacent string concat, multiline brackets
    @Test
    fun s03_triple_raw_adjacent_strings_and_multiline_literals() {
        assertExactParity(
            "doc = \"\"\"line1\n" +
                "line2 with 'single' and \"double\"\n" +
                "line3\"\"\"\n" +
                "r1 = r\"a\\nb\\tc\"\n" +
                "r2 = r\"path\\to\\dir\"\n" +
                "adj = \"hel\" \"lo\" ' ' \"world\"\n" +
                "data = {\n" +
                "    # key one\n" +
                "    \"nums\": [\n" +
                "        1,  # first\n" +
                "        2,\n" +
                "        3,\n" +
                "    ],\n" +
                "    \"label\": (\n" +
                "        \"alpha\" \"-\"\n" +
                "        \"beta\"\n" +
                "    ),\n" +
                "}\n" +
                "print(len(doc.splitlines()), doc.splitlines()[1])\n" +
                "print(r1, r2, adj)\n" +
                "print(data[\"nums\"], data[\"label\"])\n",
            trimIndent = false
        )
    }

    // 04: F-strings with expressions, braces, format specs, conversions, debug '='
    @Test
    fun s04_fstrings_specs_conversions_and_braces() {
        assertExactParity(
            """
            name = "Ada"
            n = 42
            pi = 3.1415926
            big = 1234567
            print(f"hello {name.upper()}!")
            print(f"braces: {{{n}}} -> {n:05d} {n:#x} {n:b}")
            print(f"pi={pi:.3f} pct={0.256:.1%} big={big:,}")
            print(f"conv: {name!r} {name!s}")
            print(f"align: [{name:<6}] [{name:>6}] [{name:^6}]")
            print(f"nested: {sum(i * i for i in range(5))}")
            x = 7
            y = "ok"
            print(f"{x=} {y=}")
            """
        )
    }

    // 05: Unicode strings, accented letters, escaping, casefold
    @Test
    fun s05_unicode_and_escapes() {
        assertExactParity(
            """
            s = "Café Straße 日本語"
            print(len(s), s[0], s[3], s[-1])
            print("Straße".casefold(), "café".upper(), "ÜBER".lower())
            print("a\tb\nc\\d\"e'f".replace("\n", "|"))
            print(ord("A"), chr(65), ord("é"), chr(233))
            print(len("\u00e9"), "\u00e9" == "é")
            print(ascii("café"))
            """
        )
    }

    // 06: Arithmetic, negative divmod/mod/floordiv, banker's rounding, big ints, complex
    @Test
    fun s06_arithmetic_rounding_bigints_and_complex() {
        assertExactParity(
            """
            print(-7 // 2, 7 // -2, -7 % 2, 7 % -2)
            print(divmod(-13, 5), divmod(13, -5))
            print(round(0.5), round(1.5), round(2.5), round(3.5), round(4.5))
            print(round(1234, -2), round(3.14159, 2), round(2.675, 0))
            print(pow(2, 100))
            print(pow(3, 17, 1000))
            c = complex(3, -4)
            print(c, c.real, c.imag, c.conjugate(), abs(c))
            print((1 + 2j) * (3 - 4j))
            """
        )
    }

    // 07: Bitwise ops, shifts, int(s, base), bool-as-int math
    @Test
    fun s07_bitwise_bases_and_bool_arithmetic() {
        assertExactParity(
            """
            print(0b1010 & 0b1100, 0b1010 | 0b0101, 0b1010 ^ 0b1111, ~0, ~5)
            print(1 << 10, 1024 >> 3)
            print(int("ff", 16), int("10110", 2), int("77", 8), int("0x1a", 0))
            print(bin(42), oct(42), hex(42), bin(-5), hex(-255))
            print(True + True, True * 10, False == 0, True == 1, -True, +False)
            print((255).bit_length(), (255).bit_count(), (256).to_bytes(2, "big"))
            print(int.from_bytes(b"\x01\x00", "big"))
            """
        )
    }

    // 08: Chained comparisons, short-circuit logic, identity, membership, ternary
    @Test
    fun s08_comparisons_short_circuit_and_ternary() {
        assertExactParity(
            """
            print(1 < 2 < 3, 1 < 3 < 2, 10 >= 10 > 5 >= 5)
            calls = []
            def track(name, val):
                calls.append(name)
                return val
            print(track("a", 0) or track("b", "fallback") or track("c", "never"))
            print(track("d", 1) and track("e", 0) and track("f", "never"))
            print(calls)
            print([] or [1], "" or "x", [1] and [2], 0 and 99)
            print(None is None, None is not False, "ab" in "abc", "z" not in "abc")
            for n in (-3, 0, 5):
                print("neg" if n < 0 else ("zero" if n == 0 else "pos"))
            """
        )
    }

    // 09: String slicing, split/rsplit/splitlines/partition/rpartition
    @Test
    fun s09_string_slicing_and_splitting() {
        assertExactParity(
            """
            s = "abcdefghij"
            print(s[::2], s[::-1], s[2:8:2], s[8:2:-1], s[-100:3], s[7:100])
            print("  a   b\tc\n".split())
            print("a,,b,".split(","))
            print("a,b,c,d".split(",", 2))
            print("a,b,c,d".rsplit(",", 2))
            print("line1\nline2\r\nline3\rline4".splitlines())
            print("line1\nline2\n".splitlines(True))
            print("a=b=c".partition("="), "a=b=c".rpartition("="))
            print("abc".partition("="), "abc".rpartition("="))
            """
        )
    }

    // 10: String predicates, padding, prefixes/suffixes, expandtabs, case transforms
    @Test
    fun s10_string_predicates_and_transforms() {
        assertExactParity(
            """
            for w in ["abc", "123", "abc123", "   ", "Hello World", "hello_1", "1bad", ""]:
                print(w, w.isalpha(), w.isdigit(), w.isalnum(), w.isspace(), w.istitle(), w.isidentifier())
            print("42".zfill(5), "-42".zfill(5), "+7".zfill(4))
            print("hi".center(7, "-"), "hi".ljust(5, "."), "hi".rjust(5, "."))
            print("unhappy".removeprefix("un"), "test.py".removesuffix(".py"))
            print("hello".removeprefix("xx"), "hello".removesuffix("xx"))
            print("a\tb\tcd".expandtabs(4))
            print("hElLo wOrLd".swapcase(), "hElLo wOrLd".capitalize(), "hElLo wOrLd".title())
            print("abc".startswith(("x", "ab")), "foo.py".endswith((".txt", ".py")))
            print("banana".count("na"), "banana".find("na"), "banana".rfind("na"))
            print("aaaa".replace("aa", "b"), "aaaa".replace("aa", "b", 1))
            """
        )
    }

    // 11: String formatting: %, .format(), .format_map(), maketrans/translate
    @Test
    fun s11_string_formatting_and_translate() {
        assertExactParity(
            """
            print("%s=%d (%.2f)" % ("score", 95, 3.14159))
            print("%(k)s: %(v)04d" % {"k": "id", "v": 7})
            print("100%% done for %s" % "me")
            print("{1} + {0} = {res}".format(2, 3, res=5))
            print("{:.2f} | {:05d} | {:,}".format(1.5, 12, 1000000))
            print("{:<5}|{:-^7}|{:>5}".format("a", "b", "c"))
            print("{user[name]}:{user[age]}".format(user={"name": "Bo", "age": 22}))
            print("{x}-{y}".format_map({"x": "P", "y": "Y"}))
            tbl = str.maketrans("aeiou", "12345", "!")
            print("hello world!".translate(tbl))
            print("abca".translate(str.maketrans({"a": "X", "b": None})))
            """
        )
    }

    // 12: Lists: mutation, slice assign/delete, sorting stability, copying
    @Test
    fun s12_lists_slicing_and_sorting() {
        assertExactParity(
            """
            xs = [1, 2, 3, 4, 5]
            xs[1:4] = [20, 30]
            print(xs)
            xs[2:2] = [25]
            print(xs)
            del xs[1:3]
            print(xs)
            ys = [0, 1, 2, 3, 4, 5]
            ys[::2] = [10, 20, 30]
            print(ys)
            items = [("b", 2), ("a", 2), ("c", 1), ("d", 1)]
            items.sort(key=lambda t: t[1])
            print(items)
            items.sort(key=lambda t: t[1], reverse=True)
            print(items)
            a = [1, 2]
            b = a.copy()
            b.append(3)
            print(a, b, a * 2, [0] * 3)
            print(xs.pop(), xs.pop(0), xs)
            """
        )
    }

    // 13: Tuples and advanced unpacking
    @Test
    fun s13_tuples_and_unpacking() {
        assertExactParity(
            """
            t = (42,)
            print(type(t).__name__, len(t), t[0])
            a, (b, *c), d = [1, [2, 3, 4, 5], 6]
            print(a, b, c, d)
            x, y = 10, 20
            x, y = y, x
            print(x, y)
            *head, tail = range(5)
            print(head, tail)
            first, *mid, last = "abcdef"
            print(first, mid, last)
            merged = [*[1, 2], 3, *(4, 5)]
            print(merged)
            p = (1, 2, 1, 3, 1)
            print(p.count(1), p.index(3))
            """
        )
    }

    // 14: Dicts: order, methods, merge operators, unpacking
    @Test
    fun s14_dicts_methods_and_merging() {
        assertExactParity(
            """
            d = {"b": 2, "a": 1, "c": 3}
            print(list(d.keys()), list(d.values()), list(d.items()))
            print(d.get("missing"), d.get("missing", -1))
            print(d.setdefault("d", 4), d.setdefault("a", 99))
            print(d.pop("b"), d.pop("nope", "none"))
            print(d.popitem(), list(d.items()))
            d1 = {"x": 1, "y": 2}
            d2 = {"y": 20, "z": 30}
            print(d1 | d2)
            print({**d1, "w": 4, **d2})
            d1 |= d2
            print(d1)
            print(dict.fromkeys(["k1", "k2"], 0))
            print(dict([("p", 1), ("q", 2)]))
            """
        )
    }

    // 15: Sets and frozensets algebra
    @Test
    fun s15_sets_and_frozensets() {
        assertExactParity(
            """
            a = {1, 2, 3, 4}
            b = {3, 4, 5, 6}
            print(sorted(a | b), sorted(a & b), sorted(a - b), sorted(a ^ b))
            print({1, 2} < {1, 2, 3}, {1, 2} <= {1, 2}, {1, 2, 3} > {2}, {1, 2} >= {1, 2})
            print(a.isdisjoint({7, 8}), a.issubset({1, 2, 3, 4, 5}), a.issuperset({2, 3}))
            s = {1, 2}
            s.add(3)
            s.discard(99)
            s.remove(1)
            s |= {4, 5}
            s &= {2, 3, 4}
            s -= {3}
            s ^= {2, 9}
            print(sorted(s))
            fs = frozenset([1, 2, 2, 3])
            d = {fs: "key"}
            print(sorted(fs), d[frozenset([3, 2, 1])])
            """
        )
    }

    // 16: Bytes and bytearray
    @Test
    fun s16_bytes_and_bytearray() {
        assertExactParity(
            """
            b = b"hello"
            print(repr(b), len(b), b[0], b[-1], list(b[:3]))
            print(b.hex(), b.hex(":"), repr(bytes.fromhex("48 69")))
            print("café".encode("utf-8").decode("utf-8"))
            print(repr(b"a,b,c".replace(b",", b"-")))
            print(repr(b"  hi  ".strip()), b"foo".upper().decode())
            ba = bytearray(b"abc")
            ba.append(100)
            ba.extend(b"ef")
            ba.insert(1, 88)
            print(ba.pop(), ba.decode())
            ba.remove(88)
            ba.reverse()
            print(ba.decode())
            """
        )
    }

    // 17: Comprehensions and generator expressions
    @Test
    fun s17_comprehensions_and_genexpr() {
        assertExactParity(
            """
            print([x * x for x in range(6) if x % 2 == 0])
            print([(i, j) for i in range(3) for j in range(3) if i < j])
            print({k: k * k for k in range(4)})
            print(sorted({ch for ch in "mississippi"}))
            print(sum(x * x for x in range(1, 6)))
            print(any(x > 4 for x in [1, 2, 5]), all(x > 0 for x in [1, 2, 3]))
            print("-".join(str(x) for x in [10, 20, 30]))
            matrix = [[1, 2], [3, 4], [5, 6]]
            print([v for row in matrix for v in row])
            print([[r * 3 + c for c in range(3)] for r in range(2)])
            """
        )
    }

    // 18: Control flow: if/elif/else, for-else, while-else, break/continue
    @Test
    fun s18_control_flow_and_loop_else() {
        assertExactParity(
            """
            out = []
            for n in range(2, 12):
                for d in range(2, n):
                    if n % d == 0:
                        break
                else:
                    out.append(n)
            print("primes:", out)

            i = 0
            while i < 5:
                i += 1
                if i == 2:
                    continue
                print("w", i)
            else:
                print("while_done")

            j = 0
            while j < 5:
                if j == 2:
                    break
                j += 1
            else:
                print("should_not_print")
            print("j", j)
            """
        )
    }

    // 19: Walrus operator :=
    @Test
    fun s19_walrus_operator() {
        assertExactParity(
            """
            data = ["alpha", "hi", "banana", "ok", "cherry"]
            long_words = [upper for w in data if len(upper := w.upper()) >= 5]
            print(long_words)
            if (n := len(long_words)) > 2:
                print("count:", n)
            it = iter([1, 2, 3, 0, 4])
            acc = []
            while (val := next(it)) != 0:
                acc.append(val)
            print(acc)
            """
        )
    }

    // 20: Pattern matching (match / case)
    @Test
    fun s20_match_case_patterns() {
        assertExactParity(
            """
            def describe(x):
                match x:
                    case 0:
                        return "zero"
                    case 1 | 2:
                        return "small"
                    case (a, b) if a == b:
                        return f"pair_eq:{a}"
                    case (a, b):
                        return f"pair:{a},{b}"
                    case [first, *rest]:
                        return f"list:{first}:{len(rest)}"
                    case {"cmd": cmd, "val": v}:
                        return f"cmd:{cmd}={v}"
                    case _:
                        return "other"
            samples = [0, 2, (5, 5), (3, 4), [10, 20, 30], {"cmd": "go", "val": 9}, "z"]
            for s in samples:
                print(describe(s))
            """
        )
    }

    // 21: Exceptions: try/except/else/finally, custom hierarchy, raise/re-raise
    @Test
    fun s21_exceptions_hierarchy_and_finally() {
        assertExactParity(
            """
            class AppError(Exception):
                pass
            class SubError(AppError):
                pass

            def test_case(mode):
                log = []
                try:
                    log.append("try")
                    if mode == "sub":
                        raise SubError("boom")
                    elif mode == "val":
                        int("xyz")
                    elif mode == "zero":
                        _ = 1 / 0
                except AppError as e:
                    log.append(f"app:{e}")
                except (ValueError, ZeroDivisionError) as e:
                    log.append(f"builtin:{type(e).__name__}")
                else:
                    log.append("else")
                finally:
                    log.append("finally")
                return log

            for m in ["ok", "sub", "val", "zero"]:
                print(m, test_case(m))
            """
        )
    }

    // 22: Functions: defaults (mutable default identity), *args, **kwargs, kw-only, pos-only
    @Test
    fun s22_function_signatures_and_call_unpacking() {
        assertExactParity(
            """
            def append_item(x, bucket=[]):
                bucket.append(x)
                return bucket
            print(append_item(1))
            print(append_item(2))

            def complex_sig(a, b=10, /, c=20, *args, d=30, **kwargs):
                return (a, b, c, args, d, sorted(kwargs.items()))

            print(complex_sig(1, 2, 3, 4, 5, d=9, x="hi", y=True))
            print(complex_sig(1, c=7))
            nums = [2, 3, 4]
            extra = {"d": 8, "z": 99}
            print(complex_sig(1, *nums, **extra))
            """
        )
    }

    // 23: Closures, nonlocal, global, late binding vs default capture, recursion
    @Test
    fun s23_closures_nonlocal_global_and_recursion() {
        assertExactParity(
            """
            g = 100
            def bump_global(n):
                global g
                g += n
                return g
            print(bump_global(5), g)

            def make_counter(start=0):
                count = start
                def inc(step=1):
                    nonlocal count
                    count += step
                    return count
                return inc
            c1 = make_counter(10)
            c2 = make_counter(0)
            print(c1(), c1(5), c2(), c1())

            fns_late = [lambda: i for i in range(3)]
            fns_bound = [lambda i=i: i for i in range(3)]
            print([f() for f in fns_late], [f() for f in fns_bound])

            def fib(n):
                return n if n < 2 else fib(n - 1) + fib(n - 2)
            print([fib(k) for k in range(8)])
            """
        )
    }

    // 24: Decorators: simple, parameterized, stacked, wraps, lru_cache
    @Test
    fun s24_decorators_and_lru_cache() {
        assertExactParity(
            """
            import functools

            def tag(name):
                def decorator(fn):
                    @functools.wraps(fn)
                    def wrapper(*args, **kwargs):
                        return f"{name}({fn(*args, **kwargs)})"
                    return wrapper
                return decorator

            @tag("outer")
            @tag("inner")
            def greet(who):
                return f"hi {who}"

            print(greet("Sam"), greet.__name__)

            calls = 0
            @functools.lru_cache(maxsize=None)
            def fib(n):
                nonlocal_or_global = n
                global calls
                calls += 1
                return nonlocal_or_global if nonlocal_or_global < 2 else fib(n - 1) + fib(n - 2)

            print(fib(10), calls)
            """
        )
    }

    // 25: Generators: yield, yield from, next default, recursive flatten
    @Test
    fun s25_generators_and_yield_from() {
        assertExactParity(
            """
            def flatten(tree):
                for item in tree:
                    if isinstance(item, list):
                        yield from flatten(item)
                    else:
                        yield item

            print(list(flatten([1, [2, [3, 4], 5], [], 6])))

            def countdown(n):
                while n > 0:
                    yield n
                    n -= 1
            g = countdown(2)
            print(next(g), next(g), next(g, "done"))

            def delegator():
                yield "start"
                yield from range(3)
                yield "end"
            print(list(delegator()))
            """
        )
    }

    // 26: Lambdas, map, filter, zip(strict), enumerate, min/max key/default, sum
    @Test
    fun s26_functional_builtins() {
        assertExactParity(
            """
            print(list(map(lambda x, y: x + y, [1, 2, 3], [10, 20, 30])))
            print(list(filter(None, [0, 1, "", "a", [], [2], False, True])))
            print(list(zip([1, 2, 3], ["a", "b"])))
            print(list(zip([1, 2], ["a", "b"], strict=True)))
            try:
                list(zip([1, 2], ["a"], strict=True))
                print("NO_ERR")
            except ValueError:
                print("STRICT_ERR")
            print(list(enumerate("xyz", start=1)))
            print(list(reversed((1, 2, 3))))
            words = ["pear", "fig", "apple", "kiwi"]
            print(min(words, key=len), max(words, key=len))
            print(min([], default="empty"), max([], default=-1))
            print(sum([1, 2, 3], start=100))
            print(sorted(words, key=lambda w: (len(w), w)))
            """
        )
    }

    // 27: OOP: inheritance, multiple inheritance, super, @property, @staticmethod, @classmethod
    @Test
    fun s27_oop_inheritance_property_classmethod() {
        assertExactParity(
            """
            class Animal:
                species = "unknown"
                def __init__(self, name):
                    self._name = name
                @property
                def name(self):
                    return self._name
                @name.setter
                def name(self, val):
                    self._name = val.strip()
                def speak(self):
                    return "..."
                @staticmethod
                def is_alive():
                    return True
                @classmethod
                def kind(cls):
                    return cls.species

            class Dog(Animal):
                species = "canine"
                def speak(self):
                    return f"{super().name} says woof"

            class A:
                def who(self):
                    return "A"
            class B(A):
                def who(self):
                    return "B->" + super().who()
            class C(A):
                def who(self):
                    return "C->" + super().who()
            class D(B, C):
                def who(self):
                    return "D->" + super().who()

            d = Dog("Rex")
            d.name = "  Max  "
            print(d.name, d.speak(), Dog.kind(), Dog.is_alive())
            print(D().who())
            """
        )
    }

    // 28: Dunder methods: __str__, __repr__, __len__, __eq__, __lt__, __add__, __mul__, __getitem__, __call__, __bool__
    @Test
    fun s28_dunder_methods_protocol() {
        assertExactParity(
            """
            class Vec:
                def __init__(self, *items):
                    self.items = list(items)
                def __str__(self):
                    return f"Vec{tuple(self.items)}"
                def __repr__(self):
                    return f"Vec({self.items})"
                def __len__(self):
                    return len(self.items)
                def __bool__(self):
                    return any(self.items)
                def __eq__(self, other):
                    return isinstance(other, Vec) and self.items == other.items
                def __lt__(self, other):
                    return sum(self.items) < sum(other.items)
                def __add__(self, other):
                    return Vec(*[a + b for a, b in zip(self.items, other.items)])
                def __mul__(self, k):
                    return Vec(*[a * k for a in self.items])
                def __getitem__(self, i):
                    return self.items[i]
                def __setitem__(self, i, v):
                    self.items[i] = v
                def __contains__(self, v):
                    return v in self.items
                def __iter__(self):
                    return iter(self.items)
                def __call__(self, offset):
                    return Vec(*[a + offset for a in self.items])

            v1 = Vec(1, 2)
            v2 = Vec(3, 4)
            v3 = v1 + v2
            v3[0] = 10
            print(str(v1), repr(v2), len(v1), bool(Vec(0, 0)), bool(v1))
            print(v1 == Vec(1, 2), v1 < v2, v3, v1 * 3, v1(5))
            print(2 in v1, 9 in v1, list(v3), v2[1])
            """
        )
    }

    // 29: Context managers: custom __enter__/__exit__ & contextlib.suppress
    @Test
    fun s29_context_managers() {
        assertExactParity(
            """
            import contextlib

            log = []
            class CM:
                def __init__(self, tag, swallow=False):
                    self.tag = tag
                    self.swallow = swallow
                def __enter__(self):
                    log.append(f"enter:{self.tag}")
                    return self.tag
                def __exit__(self, exc_type, exc_val, exc_tb):
                    log.append(f"exit:{self.tag}:{exc_type is not None}")
                    return self.swallow

            with CM("a") as val:
                log.append(f"body:{val}")
            with CM("b", swallow=True):
                log.append("before_err")
                raise ValueError("oops")
            with contextlib.suppress(KeyError, ValueError):
                _ = {}["missing"]
                log.append("never")
            log.append("after")
            print(log)
            """
        )
    }

    // 30: dataclasses & Enum / IntEnum
    @Test
    fun s30_dataclasses_and_enums() {
        assertExactParity(
            """
            from dataclasses import dataclass, field, asdict, astuple
            from enum import Enum, IntEnum

            @dataclass
            class Item:
                name: str
                price: float = 0.0
                tags: list = field(default_factory=list)

            a = Item("Book", 12.5, ["read"])
            b = Item("Book", 12.5, ["read"])
            c = Item("Pen")
            print(a == b, a == c, asdict(a), astuple(c))
            c.tags.append("blue")
            print(a.tags, c.tags)

            class Color(Enum):
                RED = 1
                GREEN = 2

            class Code(IntEnum):
                OK = 200
                ERR = 500

            print(Color.RED.name, Color.RED.value, Color(2) is Color.GREEN)
            print(Code.OK + 1, Code.OK == 200)
            """
        )
    }

    // 31: Stdlib imports: multi-import, alias, parenthesized from-import, function-local, submodules
    @Test
    fun s31_stdlib_import_forms() {
        assertExactParity(
            """
            import math as m, json
            from fractions import (
                Fraction as F,
            )
            import urllib.parse
            import xml.etree.ElementTree as ET
            from collections.abc import Iterable, Mapping

            def compute(x):
                import statistics
                return statistics.mean([x, x + 2, x + 4])

            print(round(m.sqrt(25)), json.dumps([1, 2]))
            print(F(1, 2) + F(1, 3))
            print(urllib.parse.quote("hello world"), urllib.parse.unquote("hello%20world"))
            root = ET.fromstring("<doc><title>Py</title></doc>")
            print(root.find("title").text)
            print(compute(10))
            print(isinstance([], Iterable), isinstance({}, Mapping))
            """
        )
    }

    // 32: Local workspace module, package, submodule, and relative imports
    @Test
    fun s32_workspace_local_and_relative_imports() {
        val ws = tempFolder.newFolder("ws_imports")
        File(ws, "helper.py").writeText(
            """
            VALUE = 7
            def double(x):
                return x * 2
            """.trimIndent()
        )
        val pkg = File(ws, "mypkg").apply { mkdirs() }
        File(pkg, "__init__.py").writeText(
            """
            from .core import add
            from .sub.util import shout
            PKG_NAME = "mypkg"
            """.trimIndent()
        )
        File(pkg, "core.py").writeText(
            """
            def add(a, b):
                return a + b
            """.trimIndent()
        )
        val sub = File(pkg, "sub").apply { mkdirs() }
        File(sub, "__init__.py").writeText("")
        File(sub, "util.py").writeText(
            """
            from ..core import add
            def shout(s):
                return f"{s.upper()}({add(2, 3)})"
            """.trimIndent()
        )
        assertExactParity(
            """
            import helper
            from helper import double as dbl
            import mypkg
            from mypkg.sub.util import shout

            print(helper.VALUE, dbl(helper.VALUE))
            print(mypkg.PKG_NAME, mypkg.add(10, 20), mypkg.shout("hi"), shout("ok"))
            """,
            workspace = ws
        )
    }

    // 33: math, cmath, statistics, decimal, fractions
    @Test
    fun s33_numeric_stdlib_modules() {
        assertExactParity(
            """
            import math, cmath, statistics
            from decimal import Decimal
            from fractions import Fraction

            print(math.gcd(48, 18), math.lcm(12, 18), math.isqrt(50), math.comb(6, 2), math.perm(5, 3))
            print(math.floor(-2.3), math.ceil(-2.3), math.trunc(-2.7), math.factorial(5))
            print(round(math.hypot(3, 4), 5), round(math.degrees(math.pi / 2), 5))
            print(math.isclose(0.1 + 0.2, 0.3), math.isnan(float("nan")), math.isinf(float("inf")))
            print(round(abs(cmath.sqrt(-4)), 5))
            print(statistics.mean([2, 4, 6]), statistics.median([1, 5, 2, 4]), statistics.mode(["a", "b", "a"]))
            print(Decimal("0.1") + Decimal("0.2"), Decimal("10.50") * Decimal("2"))
            f = Fraction(6, 8)
            print(f.numerator, f.denominator, f + Fraction(1, 2))
            """
        )
    }

    // 34: random (seeded) & collections
    @Test
    fun s34_random_and_collections() {
        assertExactParity(
            """
            from collections import Counter, defaultdict, OrderedDict, deque, namedtuple

            c = Counter("abracadabra")
            print(c["a"], c["z"], c.most_common(2))
            print(sorted((Counter("aab") + Counter("abb")).items()))
            dd = defaultdict(list)
            for k, v in [("a", 1), ("b", 2), ("a", 3)]:
                dd[k].append(v)
            print(sorted(dd.items()))
            od = OrderedDict([("x", 1), ("y", 2), ("z", 3)])
            od.move_to_end("x")
            print(list(od.items()))
            dq = deque([1, 2, 3], maxlen=3)
            dq.append(4)
            dq.appendleft(0)
            print(list(dq))
            Point = namedtuple("Point", ["x", "y"])
            p = Point(3, 4)
            print(p.x, p.y, p[0], p._asdict())
            """
        )
    }

    // 35: itertools & functools
    @Test
    fun s35_itertools_and_functools() {
        assertExactParity(
            """
            import itertools, functools

            print(list(itertools.chain([1, 2], (3, 4))))
            print(list(itertools.islice(itertools.count(10, 2), 4)))
            print(list(itertools.accumulate([1, 2, 3, 4])))
            print(list(itertools.product([1, 2], ["a", "b"])))
            print(list(itertools.combinations([1, 2, 3], 2)))
            print(list(itertools.permutations([1, 2], 2)))
            print(list(itertools.zip_longest([1, 2], ["a"], fillvalue=None)))
            print([(k, list(g)) for k, g in itertools.groupby("aaabbc")])
            print(list(itertools.repeat("x", 3)))
            print(list(itertools.starmap(pow, [(2, 3), (3, 2)])))
            print(functools.reduce(lambda a, b: a * b, [1, 2, 3, 4, 5]))
            add5 = functools.partial(lambda a, b: a + b, 5)
            print(add5(7))
            print(sorted([-3, 1, -2, 4], key=functools.cmp_to_key(lambda a, b: abs(a) - abs(b))))
            """
        )
    }

    // 36: re module (flags, groups, sub with function, compile, split)
    @Test
    fun s36_regex_module() {
        assertExactParity(
            """
            import re

            print(re.findall(r"\d+", "a1 b22 c333"))
            print(re.split(r"[,;\s]+", "a, b;c  d"))
            print(re.sub(r"\d+", lambda m: str(int(m.group(0)) * 2), "x=3 y=7"))
            print(re.sub(r"a", "A", "banana", count=2))
            p = re.compile(r"(?P<user>\w+)@(?P<host>[\w.]+)", re.I)
            m = p.search("Mail: ADA@Example.COM!")
            print(m.group(0), m.group("user"), m.group("host"), m.span())
            print(bool(re.match(r"py", "python")), bool(re.match(r"th", "python")))
            print(bool(re.fullmatch(r"\d+", "1234")), bool(re.fullmatch(r"\d+", "123a")))
            print(re.escape("a.b+c?"))
            """
        )
    }

    // 37: json & csv
    @Test
    fun s37_json_and_csv() {
        assertExactParity(
            """
            import json, csv, io

            obj = {"b": [1, True, None, "café"], "a": {"x": 2}}
            s = json.dumps(obj, sort_keys=True)
            print(s)
            print(json.loads(s)["a"]["x"], json.loads(s)["b"][3])
            print(json.dumps({"k": "café"}, ensure_ascii=False))

            buf = io.StringIO()
            w = csv.writer(buf)
            w.writerow(["name", "note"])
            w.writerow(["Ada", "a, b"])
            rows = list(csv.reader(io.StringIO(buf.getvalue())))
            print(rows)

            dbuf = io.StringIO()
            dw = csv.DictWriter(dbuf, fieldnames=["id", "name"])
            dw.writeheader()
            dw.writerow({"id": "1", "name": "Bob"})
            print(list(csv.DictReader(io.StringIO(dbuf.getvalue()))))
            """
        )
    }

    // 38: datetime, io.StringIO, io.BytesIO
    @Test
    fun s38_datetime_and_io() {
        assertExactParity(
            """
            import datetime, io

            d = datetime.date(2025, 3, 15)
            dt = datetime.datetime(2025, 3, 15, 14, 30, 45)
            delta = datetime.timedelta(days=5, hours=2)
            print(d.isoformat(), d.weekday(), d.year, d.month, d.day)
            print((dt + delta).isoformat())
            print(dt.strftime("%Y/%m/%d %H:%M"))
            parsed = datetime.datetime.strptime("2025-07-04 08:15", "%Y-%m-%d %H:%M")
            print(parsed.isoformat())
            print((parsed - dt).days)

            sio = io.StringIO("hello\nworld\n")
            print(sio.readline().strip(), sio.read().strip())
            sio.write("!")
            print(sio.getvalue().replace("\n", "|"))

            bio = io.BytesIO(b"abcd")
            print(bio.read(2), bio.tell(), bio.read())
            bio.seek(0)
            bio.write(b"XY")
            print(bio.getvalue())
            """
        )
    }

    // 39: hashlib, base64, hmac, zlib, gzip, html, textwrap, heapq, bisect, operator
    @Test
    fun s39_crypto_compression_html_textwrap_heapq_bisect_operator() {
        assertExactParity(
            """
            import hashlib, base64, hmac, zlib, gzip, html, textwrap, heapq, bisect, operator

            print(hashlib.md5(b"abc").hexdigest())
            print(hashlib.sha256(b"hello").hexdigest())
            print(hmac.new(b"secret", b"data", "sha256").hexdigest())
            enc = base64.b64encode(b"PySlate!")
            print(enc, base64.b64decode(enc))
            print(zlib.decompress(zlib.compress(b"repeat repeat repeat")))
            print(gzip.decompress(gzip.compress(b"gzip payload")))
            print(html.escape("<a href=\"x\">a&b</a>"))
            print(html.unescape("&lt;tag&gt;&amp;&quot;"))
            print(textwrap.dedent("    one\n      two"))
            print(textwrap.wrap("the quick brown fox jumps", width=10))
            h = [5, 1, 8, 3]
            heapq.heapify(h)
            heapq.heappush(h, 2)
            print(heapq.heappop(h), heapq.heappop(h), heapq.nsmallest(2, [9, 1, 5, 2]))
            print(bisect.bisect_left([1, 2, 2, 4], 2), bisect.bisect_right([1, 2, 2, 4], 2))
            print(operator.add(3, 4), operator.itemgetter(1)([10, 20, 30]))
            """
        )
    }

    // 40: Reflection, copy, eval/exec, fnmatch, difflib, pathlib, xml, keyword
    @Test
    fun s40_reflection_copy_eval_fnmatch_difflib_pathlib_xml() {
        assertExactParity(
            """
            import copy, fnmatch, difflib, keyword
            from pathlib import Path
            import xml.etree.ElementTree as ET

            class Box:
                def __init__(self, v):
                    self.v = v

            b = Box(10)
            print(hasattr(b, "v"), getattr(b, "v"), getattr(b, "missing", -1))
            setattr(b, "w", 20)
            print(b.w)
            delattr(b, "w")
            print(hasattr(b, "w"))
            print(isinstance(True, int), isinstance(1, (str, int)), issubclass(bool, int))
            print(callable(Box), callable(b), callable(42))

            orig = {"a": [1, 2]}
            shallow = copy.copy(orig)
            deep = copy.deepcopy(orig)
            orig["a"].append(3)
            print(shallow["a"], deep["a"])

            print(eval("2 + 3 * 4"))
            ns = {"x": 5}
            exec("y = x * x + 1", ns)
            print(ns["y"])

            print(fnmatch.fnmatch("main.py", "*.py"), fnmatch.filter(["a.py", "b.md", "c.py"], "*.py"))
            print(difflib.get_close_matches("appel", ["ape", "apple", "peach", "puppy"]))
            print(keyword.iskeyword("async"), keyword.iskeyword("hello"))
            p = Path("dir/sub/file.tar.gz")
            print(p.name, p.stem, p.suffix, p.parent.as_posix())
            root = ET.fromstring("<root id='1'><a>hi</a><b>bye</b></root>")
            print(root.tag, root.attrib["id"], [ch.text for ch in root])
            print(len(root), root[0].text, root[-1].text, [c.tag for c in root[::-1]])
            """
        )
    }

    @Test
    fun regression_zero_width_chars_and_nbsp_outside_strings() {
        val code = "\uFEFFx\u200B =\u00A010\u200C\ny\u200D = \u2060x + 5\nprint(x,\u00A0y, len(\"a\u200Bb\"))\n"
        val out = runPySlate(code)
        assertEquals("10 15 3", out)
    }

    @Test
    fun regression_wildcard_import_respects_all_and_private_names() {
        val ws = tempFolder.newFolder("ws_wildcard")
        File(ws, "pubmod.py").writeText(
            """
            __all__ = ["PUB"]
            PUB = 42
            HIDDEN = 99
            _PRIV = 7
            """.trimIndent()
        )
        File(ws, "noall.py").writeText(
            """
            VISIBLE = 11
            _SECRET = 22
            """.trimIndent()
        )
        assertExactParity(
            """
            from pubmod import *
            from noall import *
            print("PUB" in globals(), "HIDDEN" in globals(), "_PRIV" in globals(), PUB)
            print("VISIBLE" in globals(), "_SECRET" in globals(), VISIBLE)
            """,
            workspace = ws
        )
    }

    @Test
    fun regression_import_resolver_ignores_strings_comments_and_parses_forms() {
        val tq = "\"\"\""
        val code = """
            # import fake_comment_pkg
            doc = $tq
            import fake_docstring_pkg
            from another_fake import something
            $tq
            import alpha as a, beta.sub
            import gamma; from delta.core import (
                one,
                two,
            )
            from . import local_rel
            from ..parent import rel2
            msg = "from not_a_mod import x"
            print(doc, msg)
        """.trimIndent()
        assertEquals(listOf("alpha", "beta", "gamma", "delta"), de.henni9000.runtime.ImportResolver.extractTopLevelImports(code))
    }

    @Test
    fun regression_bigint_equality_precision() {
        assertExactParity(
            """
            a = 2 ** 100
            b = a + 1
            print(a == a, a == b, a == (2 ** 100))
            """
        )
    }
}
