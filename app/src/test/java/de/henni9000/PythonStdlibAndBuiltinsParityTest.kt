package de.henni9000

import de.henni9000.runtime.PythonInterpreter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PythonStdlibAndBuiltinsParityTest {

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
        interp.executeScript("stdlib_parity.py", source.trimIndent())
        lines.joinToString("\n")
    }

    private fun runRealPython3(source: String): String? {
        val bin = python3Binary ?: return null
        val scriptFile = java.io.File.createTempFile("pyslate_sp_", ".py")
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
    fun core_builtins_lazy_iterators_range_and_sum() {
        assertMatchesCPython(
            """
            r = range(2, 20, 3)
            print(r, repr(r), len(r), r[0], r[-1], 8 in r, 9 in r, r.index(11), r.count(11), r.start, r.stop, r.step)
            print(r[1:4], list(r[1:4]), list(reversed(range(5))))
            print(range(0, 10**9)[-1])

            z = zip([1, 2], ["a", "b"])
            e = enumerate(["x", "y"], start=5)
            m = map(lambda n: n * 2, [3, 4])
            f = filter(lambda n: n > 2, [1, 3, 5])
            rv = reversed([10, 20, 30])
            print(next(z), list(z))
            print(next(e), list(e))
            print(next(m), list(m))
            print(next(f), list(f))
            print(next(rv), list(rv))

            try:
                list(zip([1, 2], [3], strict=True))
                print("NO_ERROR")
            except ValueError:
                print("strict_ValueError")

            print(sum([1, 2, 3], 10), sum([1, 2], start=5))
            print(oct(255), bin(10), hex(255), abs(True), abs(False))
            """
        )
    }

    @Test
    fun dir_vars_slice_globals_locals_delattr_and_types() {
        assertMatchesCPython(
            """
            class Point:
                def __init__(self, x, y):
                    self.x = x
                    self.y = y
            p = Point(3, 4)
            print(sorted(vars(p).items()))
            delattr(p, "y")
            print(hasattr(p, "y"), sorted(vars(p).items()))
            d = dir(p)
            print("x" in d)

            s = slice(1, 6, 2)
            print(s.start, s.stop, s.step, [10, 20, 30, 40, 50, 60][s])

            def f(a):
                b = a + 1
                return sorted(locals().items())
            print(f(5))
            print("Point" in globals())
            """
        )
    }

    @Test
    fun str_complete_methods_and_bytes_methods() {
        assertMatchesCPython(
            """
            print("Straße".casefold())
            print("a\tb".expandtabs(4))
            print("{name}:{num}".format_map({"name": "Py", "num": 3}))
            print("abc".isascii(), "é".isascii())
            print("123".isdecimal(), "²".isdecimal(), "²".isnumeric(), "hello".isidentifier(), "1abc".isidentifier())
            print("abc".isprintable(), "a\nb".isprintable())
            print("Hello World".istitle(), "Hello world".istitle())
            print("a".center(5, "*"), "a".center(4, "*"), "ab".center(5, "*"))
            table = str.maketrans("ae", "43", "!")
            print("hello!".translate(table))

            b = b"hello world"
            print(repr(b), str(b), b[0], b[-1], list(b[:3]))
            print(repr(b"a b".upper()), repr(b"A B".lower()), repr(b"hello".capitalize()), repr(b"a-b".title()))
            print(b.count(b"l"), b.find(b"world"), b.rfind(b"o"), b.index(b"wo"), b.rindex(b"o"))
            print(b.isalnum(), b"abc".isalpha(), b"123".isdigit(), b"abc".islower(), b"ABC".isupper(), b" ".isspace())
            print(repr(b"hi".center(5, b"-")), repr(b"hi".ljust(4, b".")), repr(b"hi".rjust(4, b".")), repr(b"42".zfill(5)))
            print(repr(b"un-wrap".removeprefix(b"un-")), repr(b"file.py".removesuffix(b".py")))
            print(b"a,b,c".rsplit(b",", 1))
            print(b"a=b=c".partition(b"="), b"a=b=c".rpartition(b"="))
            print(b"a\nb\r\nc".splitlines())
            print(repr(bytes.fromhex("68 65 6c 6c 6f")))
            print(repr("hi".encode()))
            """
        )
    }

    @Test
    fun dict_set_frozenset_bytearray_int_float_complex_methods() {
        assertMatchesCPython(
            """
            d = dict.fromkeys(["a", "b"], 0)
            print(d)
            d.update([("c", 3), ("d", 4)])
            print(d.popitem(), sorted(d.items()))
            d |= {"e": 5}
            print(sorted(d.items()))

            s1 = {1, 2, 3}
            s2 = {2, 3, 4}
            print(s1.isdisjoint({4, 5}), s1.issubset({1, 2, 3, 4}), s1.issuperset({1, 2}))
            print(sorted(s1.symmetric_difference(s2)))
            s1.update([4, 5])
            s1.intersection_update([2, 3, 4, 5])
            s1.difference_update([5])
            s1.symmetric_difference_update([4, 9])
            print(sorted(s1))

            fs = frozenset([1, 2, 3])
            print(len(fs), 2 in fs, fs.issubset({1, 2, 3, 4}), sorted(fs | {4}))

            ba = bytearray(b"abc")
            ba.append(100)
            ba.extend(b"e")
            print(len(ba), ba.decode())

            print((7).bit_length(), (7).bit_count(), (2.0).is_integer(), (2.5).is_integer(), (2.5).as_integer_ratio())
            c = complex(3, 4)
            print(c.real, c.imag, c.conjugate(), abs(c))
            """
        )
    }

    @Test
    fun stdlib_modules_parity_collections_itertools_functools_re_datetime_json() {
        assertMatchesCPython(
            """
            import math, cmath, statistics, json, re, datetime, collections, itertools, functools, string
            from decimal import Decimal
            from fractions import Fraction

            print(round(math.comb(10, 3)), math.perm(5, 2), math.isqrt(26), math.factorial(6))
            print(round(abs(cmath.exp(0j)), 5), round(cmath.phase(-1 + 0j), 5))
            print(Decimal("0.1") + Decimal("0.2") == Decimal("0.3"))
            print(Fraction(1, 3) + Fraction(1, 6))
            print(statistics.median([1, 3, 2, 4]), statistics.mode(["a", "b", "a"]))
            print(json.dumps({"b": 1, "a": [True, None]}, sort_keys=True))

            m = re.search(r"(?P<word>[a-z]+)-(\d+)", "id: item-42!")
            print(m.group(0), m.group(1), m.group("word"), m.groups(), m.groupdict())
            print(re.sub(r"\d+", "X", "a1b22c", count=1))

            c1 = collections.Counter("aabbb")
            c2 = collections.Counter("ab")
            print(sorted((c1 + c2).items()), sorted((c1 - c2).items()), c1.most_common(1))
            dq = collections.deque([1, 2, 3], maxlen=3)
            dq.append(4)
            print(list(dq), dq.index(3))

            print(list(itertools.combinations_with_replacement([1, 2], 2)))
            print(list(itertools.zip_longest([1, 2], ["a"], fillvalue=0)))
            print(list(itertools.takewhile(lambda x: x < 4, [1, 3, 5, 2])))
            print(list(itertools.dropwhile(lambda x: x < 4, [1, 3, 5, 2])))
            print(list(itertools.starmap(pow, [(2, 3), (3, 2)])))
            print([(k, list(g)) for k, g in itertools.groupby("aaabbc")])

            print(sorted([-2, 1, -3, 2], key=functools.cmp_to_key(lambda a, b: abs(a) - abs(b))))
            print(string.ascii_lowercase[:5], string.digits)
            dt = datetime.datetime(2025, 1, 15, 10, 30, 0)
            print((dt + datetime.timedelta(days=2, hours=3)).isoformat())
            """
        )
    }

    @Test
    fun stdlib_extra_modules_parity_operator_csv_textwrap_hmac_zlib_xml() {
        assertMatchesCPython(
            """
            import operator, csv, io, textwrap, hashlib, base64, hmac, zlib, gzip, html, fnmatch, difflib, keyword
            import xml.etree.ElementTree as ET

            print(operator.add(15, 25), operator.add("a", "b"), operator.mul([1], 3), operator.floordiv(-7, 2))
            print(list(csv.reader(io.StringIO('a,"b,c"\n1,2'))))
            buf = io.StringIO()
            w = csv.DictWriter(buf, fieldnames=["name", "age"])
            w.writeheader()
            w.writerow({"name": "Ada", "age": 30})
            rows = list(csv.DictReader(io.StringIO(buf.getvalue())))
            print(rows)

            print(textwrap.dedent("    hi\n      there"))
            print(textwrap.wrap("hello world python", width=11))
            print(hashlib.sha256(b"abc").hexdigest())
            h = hashlib.sha256(b"ab")
            h.update(b"c")
            print(h.hexdigest())
            print(base64.b64encode(b"hi").decode(), base64.b64decode(b"aGk=").decode())
            print(hmac.new(b"k", b"msg", "sha256").hexdigest())
            print(zlib.decompress(zlib.compress(b"hello")).decode(), zlib.crc32(b"hello"))
            print(gzip.decompress(gzip.compress(b"hello")).decode())
            print(html.escape("<a&\"b\">"), html.unescape("&lt;a&amp;&quot;b&quot;&gt;"))
            print(fnmatch.fnmatch("test.py", "*.py"), fnmatch.filter(["a.py", "b.txt"], "*.py"))
            print(difflib.get_close_matches("appel", ["ape", "apple", "peach", "puppy"]))
            print("def" in keyword.kwlist, keyword.iskeyword("class"))
            root = ET.fromstring("<root><item>val</item></root>")
            print(root.tag, root.find("item").text)
            """
        )
    }

    @Test
    fun python_314_core_type_methods_runtime() {
        val out = runPySlate(
            """
            print(float.from_number(3), float.from_number(2.5), float.from_number(True))
            try:
                float.from_number("3.5")
                print("FLOAT_STR_NO_ERROR")
            except TypeError:
                print("FLOAT_STR_TYPEERROR")
            try:
                float.from_number(1 + 2j)
                print("FLOAT_CPLX_NO_ERROR")
            except TypeError:
                print("FLOAT_CPLX_TYPEERROR")

            print(complex.from_number(3), complex.from_number(2.5), complex.from_number(1 + 2j), complex.from_number(False))
            try:
                complex.from_number("1+2j")
                print("CPLX_STR_NO_ERROR")
            except TypeError:
                print("CPLX_STR_TYPEERROR")

            ba = bytearray(b"abc")
            ba.resize(5)
            print(len(ba), list(ba))
            ba.resize(2)
            print(len(ba), ba.decode())
            try:
                ba.resize(-1)
                print("RESIZE_NEG_NO_ERROR")
            except ValueError:
                print("RESIZE_NEG_VALUEERROR")

            import calendar
            mr = calendar.monthrange(2024, 2)
            print(repr(mr), mr[0] == calendar.THURSDAY, int(mr[0]), calendar.weekday(2025, 1, 1))
            """
        )
        assertEquals(
            listOf(
                "3.0 2.5 1.0",
                "FLOAT_STR_TYPEERROR",
                "FLOAT_CPLX_TYPEERROR",
                "(3+0j) (2.5+0j) (1+2j) 0j",
                "CPLX_STR_TYPEERROR",
                "5 [97, 98, 99, 0, 0]",
                "2 ab",
                "RESIZE_NEG_VALUEERROR",
                "(calendar.THURSDAY, 29) True 3 2"
            ).joinToString("\n"),
            out
        )
    }
}
