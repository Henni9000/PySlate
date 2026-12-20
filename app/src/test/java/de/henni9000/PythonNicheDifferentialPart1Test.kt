package de.henni9000

import de.henni9000.runtime.PythonInterpreter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Niche differential parity suite (Part 1: tests n001–n050).
 * Every test runs identically against BOTH vanilla python3 and PySlate's Kotlin PythonInterpreter.
 */
class PythonNicheDifferentialPart1Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val python3Binary: String? by lazy {
        listOf("python3", "/usr/bin/python3", "/usr/local/bin/python3").firstOrNull { bin ->
            runCatching { ProcessBuilder(bin, "--version").redirectErrorStream(true).start().waitFor() == 0 }.getOrDefault(false)
        }
    }

    private fun runPySlate(source: String, workspace: File? = null): String = runBlocking {
        val lines = mutableListOf<String>()
        val interp = PythonInterpreter(
            workspaceDir = workspace,
            installedPackages = emptySet(),
            onPrint = { msg, _ -> lines.add(msg) }
        )
        interp.executeScript("niche_p1.py", source)
        lines.joinToString("\n")
    }

    private fun runCPython(source: String, workspace: File? = null): String? {
        val bin = python3Binary ?: return null
        val scriptFile = if (workspace != null) {
            File(workspace, "__cpython_p1__.py").apply { writeText(source, Charsets.UTF_8) }
        } else {
            tempFolder.newFile("__cpython_p1_${System.nanoTime()}.py").apply { writeText(source, Charsets.UTF_8) }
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

    private fun assertParity(script: String, workspace: File? = null) {
        val src = script.trimIndent()
        val expected = runCPython(src, workspace)
        val actual = runPySlate(src, workspace)
        if (expected != null) assertEquals("Parity mismatch", expected, actual)
    }

    @Test fun n001_graphlib_basic_static_order() = assertParity("""
        from graphlib import TopologicalSorter
        ts = TopologicalSorter({"D": {"B", "C"}, "C": {"A"}, "B": {"A"}})
        order = list(ts.static_order())
        print(order[0], order[-1], order.index("A") < order.index("B"), order.index("A") < order.index("C"))
    """)

    @Test fun n002_graphlib_incremental_ready_done() = assertParity("""
        from graphlib import TopologicalSorter
        ts = TopologicalSorter()
        ts.add("build", "compile")
        ts.add("compile", "lint")
        ts.prepare()
        seq = []
        while ts.is_active():
            ready = ts.get_ready()
            seq.append(list(ready))
            ts.done(*ready)
        print(seq)
    """)

    @Test fun n003_graphlib_cycle_error() = assertParity("""
        from graphlib import TopologicalSorter, CycleError
        ts = TopologicalSorter({"a": ["b"], "b": ["a"]})
        try:
            list(ts.static_order())
            print("NO_ERR")
        except CycleError:
            print("CYCLE")
    """)

    @Test fun n004_colorsys_rgb_hsv_roundtrip() = assertParity("""
        import colorsys
        h, s, v = colorsys.rgb_to_hsv(0.2, 0.4, 0.8)
        r, g, b = colorsys.hsv_to_rgb(h, s, v)
        print(round(h, 4), round(s, 4), round(v, 4), round(r, 4), round(g, 4), round(b, 4))
    """)

    @Test fun n005_colorsys_rgb_hls_roundtrip() = assertParity("""
        import colorsys
        h, l, s = colorsys.rgb_to_hls(1.0, 0.5, 0.0)
        r, g, b = colorsys.hls_to_rgb(h, l, s)
        print(round(h, 4), round(l, 4), round(s, 4), round(r, 4), round(g, 4), round(b, 4))
    """)

    @Test fun n006_colorsys_rgb_yiq_roundtrip() = assertParity("""
        import colorsys
        y, i, q = colorsys.rgb_to_yiq(0.5, 0.25, 0.75)
        r, g, b = colorsys.yiq_to_rgb(y, i, q)
        print(round(y, 4), round(r, 3), round(g, 3), round(b, 3))
    """)

    @Test fun n007_colorsys_grayscale_edge() = assertParity("""
        import colorsys
        print(colorsys.rgb_to_hsv(0.5, 0.5, 0.5))
        print(colorsys.rgb_to_hls(0.5, 0.5, 0.5))
    """)

    @Test fun n008_binascii_hex_roundtrip() = assertParity("""
        import binascii
        raw = b"PySlate\x00\xff"
        h = binascii.hexlify(raw)
        print(h, binascii.unhexlify(h) == raw)
    """)

    @Test fun n009_binascii_hexlify_sep() = assertParity("""
        import binascii
        print(binascii.hexlify(b"\xde\xad\xbe\xef", ":"))
    """)

    @Test fun n010_binascii_crc32_and_chained() = assertParity("""
        import binascii
        c1 = binascii.crc32(b"hello world")
        c2 = binascii.crc32(b" world", binascii.crc32(b"hello"))
        print(c1, c1 == c2)
    """)

    @Test fun n011_binascii_base64() = assertParity("""
        import binascii
        b = binascii.b2a_base64(b"hello", newline=False)
        print(b, binascii.a2b_base64(b))
    """)

    @Test fun n012_shlex_split_quotes_and_escapes() = assertParity("""
        import shlex
        print(shlex.split('cmd --name="Ada Lovelace" -f \'a b\' plain'))
    """)

    @Test fun n013_shlex_split_comments() = assertParity("""
        import shlex
        print(shlex.split("echo hi # ignore this", comments=True))
    """)

    @Test fun n014_shlex_quote_and_join() = assertParity("""
        import shlex
        print(shlex.quote("simple"), shlex.quote("two words"), shlex.quote("it's"))
        print(shlex.join(["ls", "-la", "my dir"]))
    """)

    @Test fun n015_configparser_read_string_and_types() = assertParity("""
        import configparser
        cp = configparser.ConfigParser()
        cp.read_string("[DEFAULT]\nretries = 3\n[app]\nhost = localhost\ndebug = yes\nratio = 0.25\n")
        print(cp.sections(), cp.get("app", "host"), cp.getint("app", "retries"))
        print(cp.getboolean("app", "debug"), cp.getfloat("app", "ratio"))
    """)

    @Test fun n016_configparser_getitem_and_fallback() = assertParity("""
        import configparser
        cp = configparser.ConfigParser()
        cp.read_string("[db]\nport = 5432\n")
        print("db" in cp, cp["db"]["port"], cp.get("db", "missing", fallback="none"))
    """)

    @Test fun n017_tomllib_tables_and_arrays() = assertParity("""
        import tomllib
        data = tomllib.loads('title = "TOML"\n[owner]\nname = "Ada"\nage = 36\n[nums]\narr = [1, 2, 3]\n')
        print(data["title"], data["owner"]["name"], data["owner"]["age"], data["nums"]["arr"])
    """)

    @Test fun n018_tomllib_array_of_tables_and_inline() = assertParity("""
        import tomllib
        src = 'pt = {x = 1, y = 2}\n[[items]]\nname = "a"\n[[items]]\nname = "b"\n'
        d = tomllib.loads(src)
        print(d["pt"]["x"], d["pt"]["y"], [i["name"] for i in d["items"]])
    """)

    @Test fun n019_tomllib_numeric_bases_and_bools() = assertParity("""
        import tomllib
        d = tomllib.loads("ok = true\nno = false\nhex = 0x1f\nbin = 0b1010\noct = 0o77\nbig = 1_000_000\n")
        print(d["ok"], d["no"], d["hex"], d["bin"], d["oct"], d["big"])
    """)

    @Test fun n020_quopri_roundtrip() = assertParity("""
        import quopri
        raw = b"hello=world 100%"
        enc = quopri.encodestring(raw)
        dec = quopri.decodestring(enc)
        print(enc, dec == raw)
    """)

    @Test fun n021_reprlib_truncates_long_list() = assertParity("""
        import reprlib
        print(reprlib.repr(list(range(20))))
        print(reprlib.repr((1, 2, 3, 4, 5, 6, 7, 8)))
    """)

    @Test fun n022_array_int_operations_and_bytes() = assertParity("""
        import array
        a = array.array("i", [1, 2, 3])
        a.append(4)
        a.extend([5])
        print(a.typecode, a.itemsize, len(a), a[0], a[-1], a.tolist())
        raw = a.tobytes()
        b = array.array("i")
        b.frombytes(raw)
        print(b.tolist())
    """)

    @Test fun n023_array_float_and_reverse_pop() = assertParity("""
        import array
        a = array.array("d", [1.5, 2.5, 3.5])
        a.reverse()
        top = a.pop()
        print(round(top, 2), a.tolist())
    """)

    @Test fun n024_calendar_leap_and_monthrange() = assertParity("""
        import calendar
        print(calendar.isleap(2000), calendar.isleap(1900), calendar.isleap(2024))
        print(calendar.leapdays(1999, 2025))
        first_day, num_days = calendar.monthrange(2024, 2)
        print((int(first_day), num_days), first_day == 3, first_day == calendar.THURSDAY, calendar.weekday(2025, 1, 1))
    """)

    @Test fun n025_calendar_names_and_monthcalendar() = assertParity("""
        import calendar
        print(calendar.month_name[1], calendar.month_abbr[12], calendar.day_name[0], calendar.day_abbr[6])
        mc = calendar.monthcalendar(2025, 2)
        print(len(mc), mc[0], mc[-1])
    """)

    @Test fun n026_posixpath_operations() = assertParity("""
        import posixpath
        print(posixpath.join("a", "b", "c.py"))
        print(posixpath.normpath("a/b/../c/./d"))
        print(posixpath.basename("/tmp/x/file.txt"), posixpath.dirname("/tmp/x/file.txt"))
        print(posixpath.splitext("/a/b.tar.gz"), posixpath.isabs("/a"), posixpath.isabs("a"))
    """)

    @Test fun n027_posixpath_commonprefix_and_commonpath() = assertParity("""
        import posixpath
        print(posixpath.commonprefix(["/usr/lib", "/usr/local"]))
        print(posixpath.commonpath(["/usr/lib/a", "/usr/local/b"]))
    """)

    @Test fun n028_ntpath_basics() = assertParity("""
        import ntpath
        print(ntpath.sep, ntpath.basename("C:\\dir\\file.py"))
        print(ntpath.splitext("C:\\dir\\file.py"))
    """)

    @Test fun n029_stat_filemode_and_checks() = assertParity("""
        import stat
        m_dir = stat.S_IFDIR | stat.S_IRUSR | stat.S_IWUSR | stat.S_IXUSR | stat.S_IRGRP | stat.S_IXGRP
        m_reg = stat.S_IFREG | stat.S_IRUSR | stat.S_IWUSR | stat.S_IROTH
        print(stat.S_ISDIR(m_dir), stat.S_ISREG(m_dir), stat.filemode(m_dir))
        print(stat.S_ISREG(m_reg), stat.S_ISLNK(m_reg), stat.filemode(m_reg))
    """)

    @Test fun n030_html_entities_lookups() = assertParity("""
        from html import entities
        print(entities.name2codepoint["amp"], entities.name2codepoint["copy"])
        print(entities.codepoint2name[60], entities.codepoint2name[62])
        print(entities.html5["euro;"], entities.html5["hearts;"])
    """)

    @Test fun n031_xml_sax_saxutils() = assertParity("""
        from xml.sax import saxutils
        s = '<tag a="1">x & y</tag>'
        e = saxutils.escape(s)
        print(e)
        print(saxutils.unescape(e) == s)
        print(saxutils.quoteattr('say "hi"'), saxutils.quoteattr("it's"))
    """)

    @Test fun n032_xml_dom_minidom_parseString() = assertParity("""
        from xml.dom import minidom
        doc = minidom.parseString('<book lang="en"><title>Dune</title><title>Messiah</title></book>')
        root = doc.documentElement
        titles = doc.getElementsByTagName("title")
        print(root.tagName, root.getAttribute("lang"), len(titles), titles[0].firstChild.nodeValue, titles[1].firstChild.nodeValue)
    """)

    @Test fun n033_getopt_short_and_long() = assertParity("""
        import getopt
        opts, args = getopt.getopt(["-a", "-b", "val", "--out=f.txt", "pos1"], "ab:", ["out="])
        print(opts, args)
    """)

    @Test fun n034_getopt_double_dash_terminator() = assertParity("""
        import getopt
        opts, args = getopt.getopt(["-v", "--", "-x", "y"], "vx")
        print(opts, args)
    """)

    @Test fun n035_contextvars_get_set_reset() = assertParity("""
        import contextvars
        var = contextvars.ContextVar("req_id", default="none")
        print(var.get())
        tok = var.set("abc-123")
        print(var.get())
        var.reset(tok)
        print(var.get())
    """)

    @Test fun n036_builtins_module_access() = assertParity("""
        import builtins
        print(builtins.len([1, 2, 3]), builtins.sum([4, 5, 6]), builtins.max(2, 9, 5))
    """)

    @Test fun n037_future_annotations_import() = assertParity("""
        from __future__ import annotations
        def f(x: int) -> str:
            return str(x * 2)
        print(f(21))
    """)

    @Test fun n038_ast_literal_eval_valid() = assertParity("""
        import ast
        d = ast.literal_eval("{'a': [1, 2, (3, 4)], 'b': True, 'c': None, 'n': -5}")
        print(d["a"], d["b"], d["c"], d["n"])
    """)

    @Test fun n039_ast_literal_eval_rejects_call() = assertParity("""
        import ast
        try:
            ast.literal_eval("len([1, 2])")
            print("ALLOWED")
        except ValueError:
            print("REJECTED")
    """)

    @Test fun n040_plistlib_roundtrip() = assertParity("""
        import plistlib
        obj = {"name": "PySlate", "ver": 2, "pi": 3.5, "ok": True, "tags": ["a", "b"]}
        raw = plistlib.dumps(obj)
        back = plistlib.loads(raw)
        print(back["name"], back["ver"], back["pi"], back["ok"], back["tags"])
    """)

    @Test fun n041_tarfile_in_memory_roundtrip() = assertParity("""
        import io, tarfile
        buf = io.BytesIO()
        with tarfile.open(fileobj=buf, mode="w") as tf:
            data = b"hello tar!"
            info = tarfile.TarInfo("greet.txt")
            info.size = len(data)
            tf.addfile(info, io.BytesIO(data))
        buf.seek(0)
        with tarfile.open(fileobj=buf, mode="r") as tf:
            print(tf.getnames(), tf.extractfile("greet.txt").read())
    """)

    @Test fun n042_filecmp_cmp() = assertParity("""
        import filecmp
        with open("a.txt", "w") as f:
            f.write("same")
        with open("b.txt", "w") as f:
            f.write("same")
        with open("c.txt", "w") as f:
            f.write("diff")
        print(filecmp.cmp("a.txt", "b.txt"), filecmp.cmp("a.txt", "c.txt"))
    """, workspace = tempFolder.newFolder("ws_filecmp"))

    @Test fun n043_sched_priority_ordering() = assertParity("""
        import sched
        log = []
        now = [0]
        s = sched.scheduler(timefunc=lambda: now[0], delayfunc=lambda t: now.__setitem__(0, now[0] + t))
        s.enterabs(2, 1, lambda x: log.append(x), ("late",))
        s.enterabs(1, 2, lambda x: log.append(x), ("mid-low",))
        s.enterabs(1, 1, lambda x: log.append(x), ("mid-high",))
        print(s.empty())
        s.run()
        print(s.empty(), log)
    """)

    @Test fun n044_zoneinfo_lookup_and_available() = assertParity("""
        from zoneinfo import ZoneInfo, available_timezones
        zi = ZoneInfo("UTC")
        tzs = available_timezones()
        print(zi.key, str(zi), "UTC" in tzs, "Europe/Berlin" in tzs)
    """)

    @Test fun n045_timeit_default_timer_and_run() = assertParity("""
        import timeit
        t = timeit.timeit(lambda: sum([1, 2, 3, 4]), number=5)
        print(t >= 0, isinstance(timeit.default_timer(), float))
    """)

    @Test fun n046_token_constants() = assertParity("""
        import token
        print(token.NAME, token.NUMBER, token.STRING, token.tok_name[token.NAME])
    """)

    @Test fun n047_copyreg_dispatch_table() = assertParity("""
        import copyreg
        print(isinstance(copyreg.dispatch_table, dict))
    """)

    @Test fun n048_turtle_geometry_parity() {
        val actual = runPySlate("""
            import turtle
            t = turtle.Turtle()
            t.forward(100)
            t.left(90)
            t.forward(50)
            print(round(t.xcor(), 3), round(t.ycor(), 3), round(t.heading(), 3))
            t.penup()
            print(t.isdown())
            t.pendown()
            print(t.isdown(), round(t.distance(0, 0), 3))
        """.trimIndent())
        assertEquals("100.0 50.0 90.0\nFalse\nTrue 111.803", actual)
    }

    @Test fun n049_string_template_and_capwords() = assertParity("""
        import string
        tpl = string.Template("Hello, ${'$'}{name}! Score=${'$'}score.")
        print(tpl.substitute(name="Ada", score=42))
        print(tpl.safe_substitute(name="Bob"))
        print(string.capwords("hello   python  world"))
    """)

    @Test fun n050_unicodedata_normalize_and_category() = assertParity("""
        import unicodedata
        nfc = unicodedata.normalize("NFC", "e\u0301")
        nfd = unicodedata.normalize("NFD", "\u00e9")
        print(len(nfc), len(nfd), unicodedata.category("A"), unicodedata.category("7"))
    """)
}
