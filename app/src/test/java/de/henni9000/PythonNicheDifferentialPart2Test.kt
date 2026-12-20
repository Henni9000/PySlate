package de.henni9000

import de.henni9000.runtime.PythonInterpreter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Niche differential parity suite (Part 2: tests n051–n100).
 * Every test runs identically against BOTH vanilla python3 and PySlate's Kotlin PythonInterpreter.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PythonNicheDifferentialPart2Test {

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
        interp.executeScript("niche_p2.py", source)
        lines.joinToString("\n")
    }

    private fun runCPython(source: String, workspace: File? = null): String? {
        val bin = python3Binary ?: return null
        val scriptFile = if (workspace != null) {
            File(workspace, "__cpython_p2__.py").apply { writeText(source, Charsets.UTF_8) }
        } else {
            tempFolder.newFile("__cpython_p2_${System.nanoTime()}.py").apply { writeText(source, Charsets.UTF_8) }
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

    @Test fun n051_decimal_precision_and_quantize() = assertParity("""
        from decimal import Decimal
        print(Decimal("0.1") + Decimal("0.2") == Decimal("0.3"))
        print(Decimal("10") / Decimal("4"))
        print(str(Decimal("3.14159").quantize(Decimal("0.01"))))
    """)

    @Test fun n052_fractions_arithmetic_and_limit() = assertParity("""
        from fractions import Fraction
        a = Fraction(3, 4)
        b = Fraction(5, 6)
        print(a + b, a * b, a / b, Fraction("0.333333").limit_denominator(10))
    """)

    @Test fun n053_cmath_polar_rect_phase() = assertParity("""
        import cmath
        z = cmath.rect(2.0, cmath.pi / 2)
        r, phi = cmath.polar(z)
        print(round(z.real, 5), round(z.imag, 5), round(r, 5), round(phi, 5))
    """)

    @Test fun n054_struct_pack_unpack_endian() = assertParity("""
        import struct
        buf = struct.pack(">HI", 0x1234, 0x01020304)
        print(struct.calcsize(">HI"), struct.unpack(">HI", buf))
    """)

    @Test fun n055_struct_little_endian_floats() = assertParity("""
        import struct
        buf = struct.pack("<fd", 1.5, 2.25)
        print(struct.unpack("<fd", buf))
    """)

    @Test fun n056_ipaddress_ipv4_network_membership() = assertParity("""
        import ipaddress
        net = ipaddress.ip_network("192.168.1.0/24")
        ip = ipaddress.ip_address("192.168.1.42")
        print(ip in net, ip.is_private, net.num_addresses, str(net.network_address))
    """)

    @Test fun n057_ipaddress_ipv6_basics() = assertParity("""
        import ipaddress
        ip = ipaddress.ip_address("::1")
        print(ip.version, ip.is_loopback, str(ip))
    """)

    @Test fun n058_uuid_uuid5_deterministic() = assertParity("""
        import uuid
        u1 = uuid.uuid5(uuid.NAMESPACE_DNS, "example.com")
        u2 = uuid.uuid5(uuid.NAMESPACE_DNS, "example.com")
        print(str(u1), u1 == u2, len(str(uuid.uuid4())))
    """)

    @Test fun n059_urllib_parse_urlparse_join_qs() = assertParity("""
        from urllib.parse import urlparse, urljoin, urlencode, parse_qs
        p = urlparse("https://example.com:8443/a/b?x=1&y=2#top")
        print(p.scheme, p.netloc, p.path, p.query, p.fragment)
        print(urljoin("https://example.com/dir/page.html", "../next"))
        print(parse_qs(urlencode({"k": "hello world", "n": "7"})))
    """)

    @Test fun n060_urllib_parse_quote_plus() = assertParity("""
        from urllib.parse import quote_plus, unquote_plus
        enc = quote_plus("a b/c?d")
        print(enc, unquote_plus(enc))
    """)

    @Test fun n061_email_utils_addr_parsing() = assertParity("""
        from email.utils import parseaddr, formataddr
        name, addr = parseaddr("Ada Lovelace <ada@example.org>")
        print(name, addr, formataddr((name, addr)))
    """)

    @Test fun n062_mimetypes_guess_type() = assertParity("""
        import mimetypes
        print(mimetypes.guess_type("index.html")[0])
        print(mimetypes.guess_type("data.json")[0])
        print(mimetypes.guess_type("photo.png")[0])
    """)

    @Test fun n063_hmac_sha1_and_compare_digest() = assertParity("""
        import hmac
        d1 = hmac.new(b"k", b"msg", "sha1").hexdigest()
        d2 = hmac.new(b"k", b"msg", "sha1").hexdigest()
        print(d1, hmac.compare_digest(d1, d2), hmac.compare_digest(d1, "wrong"))
    """)

    @Test fun n064_hashlib_sha1_sha512() = assertParity("""
        import hashlib
        print(hashlib.sha1(b"abc").hexdigest())
        print(hashlib.sha512(b"abc").hexdigest()[:32])
    """)

    @Test fun n065_base64_b16_b32_urlsafe() = assertParity("""
        import base64
        raw = b"PySlate?"
        print(base64.b16encode(raw), base64.b16decode(base64.b16encode(raw)) == raw)
        print(base64.b32encode(raw), base64.b32decode(base64.b32encode(raw)) == raw)
        u = base64.urlsafe_b64encode(b"\xfb\xff\xfe")
        print(u, base64.urlsafe_b64decode(u) == b"\xfb\xff\xfe")
    """)

    @Test fun n066_codecs_rot13_and_encode() = assertParity("""
        import codecs
        print(codecs.encode("Hello World", "rot_13"))
        print(codecs.decode("Uryyb Jbeyq", "rot_13"))
    """)

    @Test fun n067_secrets_tokens_and_compare() = assertParity("""
        import secrets
        h = secrets.token_hex(8)
        b = secrets.token_bytes(6)
        u = secrets.token_urlsafe(9)
        print(len(h), len(b), len(u) > 0, secrets.compare_digest("ab", "ab"))
    """)

    @Test fun n068_difflib_sequence_matcher_and_ratio() = assertParity("""
        import difflib
        sm = difflib.SequenceMatcher(None, "abcdef", "abxdef")
        print(round(sm.ratio(), 4))
    """)

    @Test fun n069_fnmatch_case_and_filter() = assertParity("""
        import fnmatch
        print(fnmatch.fnmatch("FOO.PY", "*.py"), fnmatch.fnmatchcase("FOO.PY", "*.py"))
        print(fnmatch.filter(["a.txt", "b.py", "c.py"], "*.py"))
    """)

    @Test fun n070_itertools_pairwise_accumulate_product() = assertParity("""
        import itertools
        print(list(itertools.pairwise([1, 2, 3, 4])))
        print(list(itertools.accumulate([1, 2, 3, 4])))
        print(list(itertools.product([1, 2], ["a", "b"])))
    """)

    @Test fun n071_itertools_permutations_combinations() = assertParity("""
        import itertools
        print(list(itertools.combinations([1, 2, 3], 2)))
        print(list(itertools.permutations([1, 2, 3], 2)))
    """)

    @Test fun n072_itertools_islice_compress_dropwhile_takewhile() = assertParity("""
        import itertools
        print(list(itertools.islice(range(20), 2, 10, 2)))
        print(list(itertools.compress("ABCDE", [1, 0, 1, 0, 1])))
        print(list(itertools.takewhile(lambda x: x < 4, [1, 2, 5, 1])))
        print(list(itertools.dropwhile(lambda x: x < 4, [1, 2, 5, 1])))
    """)

    @Test fun n073_itertools_zip_longest_and_chain() = assertParity("""
        import itertools
        print(list(itertools.zip_longest([1, 2], ["a", "b", "c"], fillvalue="-")))
        print(list(itertools.chain.from_iterable([[1, 2], [3], [4, 5]])))
    """)

    @Test fun n074_functools_reduce_partial_cmp_to_key() = assertParity("""
        import functools
        print(functools.reduce(lambda a, b: a + b, [1, 2, 3, 4, 5]))
        add10 = functools.partial(lambda x, y: x + y, 10)
        print(add10(7))
        cmp_desc = lambda a, b: b - a
        print(sorted([3, 1, 4, 2], key=functools.cmp_to_key(cmp_desc)))
    """)

    @Test fun n075_operator_getters_and_methodcaller() = assertParity("""
        import operator
        print(operator.itemgetter(0, 2)(["a", "b", "c"]))
        print(operator.methodcaller("upper")("pyslate"))
        print(operator.mul(6, 7), operator.floordiv(17, 5), operator.mod(17, 5))
    """)

    @Test fun n076_collections_counter_most_common() = assertParity("""
        from collections import Counter
        c = Counter("abracadabra")
        print(c["a"], c["z"], c.most_common(2))
    """)

    @Test fun n077_collections_deque_maxlen_and_rotate() = assertParity("""
        from collections import deque
        d = deque([1, 2, 3, 4], maxlen=4)
        d.append(5)
        d.rotate(1)
        print(list(d), d.popleft(), d.pop())
    """)

    @Test fun n078_collections_defaultdict_and_namedtuple() = assertParity("""
        from collections import defaultdict, namedtuple
        dd = defaultdict(list)
        dd["a"].append(1)
        dd["a"].append(2)
        Point = namedtuple("Point", ["x", "y"])
        p = Point(3, 4)
        print(dd["a"], p.x, p.y, p[0] + p[1])
    """)

    @Test fun n079_heapq_pushpop_replace_nlargest() = assertParity("""
        import heapq
        h = [2, 5, 8]
        heapq.heapify(h)
        print(heapq.heappushpop(h, 4), heapq.heapreplace(h, 1), heapq.nlargest(2, [9, 1, 7, 3]))
    """)

    @Test fun n080_bisect_insort() = assertParity("""
        import bisect
        arr = [10, 20, 30, 40]
        bisect.insort_left(arr, 25)
        bisect.insort_right(arr, 20)
        print(arr)
    """)

    @Test fun n081_sqlite3_memory_crud() = assertParity("""
        import sqlite3
        conn = sqlite3.connect(":memory:")
        cur = conn.cursor()
        cur.execute("CREATE TABLE users (id INTEGER PRIMARY KEY, name TEXT)")
        cur.execute("INSERT INTO users (name) VALUES (?)", ("Ada",))
        cur.execute("INSERT INTO users (name) VALUES (?)", ("Bob",))
        conn.commit()
        cur.execute("SELECT id, name FROM users ORDER BY id")
        print(cur.fetchall())
        conn.close()
    """)

    @Test fun n082_zipfile_bytesio_roundtrip() = assertParity("""
        import io, zipfile
        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w") as zf:
            zf.writestr("a.txt", "alpha")
            zf.writestr("b.txt", "beta")
        buf.seek(0)
        with zipfile.ZipFile(buf, "r") as zf:
            print(sorted(zf.namelist()), zf.read("a.txt"), zf.read("b.txt"))
    """)

    @Test fun n083_argparse_parse_args() = assertParity("""
        import argparse
        p = argparse.ArgumentParser()
        p.add_argument("--count", type=int, default=1)
        p.add_argument("--flag", action="store_true")
        p.add_argument("name")
        ns = p.parse_args(["--count", "3", "--flag", "demo"])
        print(ns.count, ns.flag, ns.name)
    """)

    @Test fun n084_queue_fifo_lifo_priority() = assertParity("""
        import queue
        q = queue.Queue()
        q.put("a"); q.put("b")
        lq = queue.LifoQueue()
        lq.put(1); lq.put(2)
        print(q.get(), q.get(), q.empty(), lq.get(), lq.get())
    """)

    @Test fun n085_types_simple_namespace() = assertParity("""
        from types import SimpleNamespace
        ns = SimpleNamespace(a=1, b="two")
        ns.c = True
        print(ns.a, ns.b, ns.c)
    """)

    @Test fun n086_numbers_abc_checks() = assertParity("""
        import numbers
        print(isinstance(42, numbers.Integral), isinstance(3.14, numbers.Real), isinstance(1+2j, numbers.Complex))
    """)

    @Test fun n087_inspect_doc_and_predicates() = assertParity("""
        import inspect
        def sample(a, b=2):
            "Sample doc"
            return a + b
        print(inspect.isfunction(sample), inspect.getdoc(sample))
    """)

    @Test fun n088_platform_and_errno() = assertParity("""
        import platform, errno
        print(isinstance(platform.python_version(), str), errno.ENOENT > 0, errno.EACCES > 0)
    """)

    @Test fun n089_keyword_softkwlist_and_iskeyword() = assertParity("""
        import keyword
        print(keyword.iskeyword("def"), keyword.iskeyword("match"), keyword.iskeyword("foo"))
        print("match" in keyword.softkwlist)
    """)

    @Test fun n090_textwrap_indent_and_shorten() = assertParity("""
        import textwrap
        print(textwrap.indent("a\nb", "> "))
        print(textwrap.shorten("Hello   world   from   PySlate", width=15, placeholder="..."))
    """)

    @Test fun n091_contextlib_nullcontext_and_closing() = assertParity("""
        import contextlib
        log = []
        class Res:
            def close(self):
                log.append("closed")
        with contextlib.nullcontext(7) as v:
            log.append(v)
        with contextlib.closing(Res()) as r:
            log.append("open")
        print(log)
    """)

    @Test fun n092_zlib_adler32_and_crc32() = assertParity("""
        import zlib
        print(zlib.crc32(b"PySlate"), zlib.adler32(b"PySlate"))
    """)

    @Test fun n093_sys_byteorder_and_maxsize() = assertParity("""
        import sys
        print(sys.byteorder in ("little", "big"), sys.maxsize > 1000000)
    """)

    @Test fun n094_re_subn_and_finditer() = assertParity("""
        import re
        txt, count = re.subn(r"\d+", "#", "a1b22c333")
        spans = [(m.group(), m.start(), m.end()) for m in re.finditer(r"\d+", "a1b22")]
        print(txt, count, spans)
    """)

    @Test fun n095_statistics_median_and_stdev() = assertParity("""
        import statistics
        print(statistics.median([1, 3, 5]), statistics.median([1, 2, 3, 4]))
        print(round(statistics.stdev([2, 4, 4, 4, 5, 5, 7, 9]), 4))
    """)

    @Test fun n096_math_comb_perm_isqrt_gcd_lcm() = assertParity("""
        import math
        print(math.comb(10, 3), math.perm(5, 3), math.isqrt(26), math.gcd(24, 36), math.lcm(4, 6))
    """)

    @Test fun n097_math_fsum_hypot_atan2() = assertParity("""
        import math
        print(round(math.fsum([0.1] * 10), 6), round(math.hypot(3, 4), 4), round(math.atan2(1, 1), 4))
    """)

    @Test fun n098_json_sort_keys_separators() = assertParity("""
        import json
        print(json.dumps({"b": 2, "a": 1}, sort_keys=True, separators=(",", ":")))
    """)

    @Test fun n099_csv_dict_reader_and_writer() = assertParity("""
        import csv, io
        buf = io.StringIO()
        w = csv.DictWriter(buf, fieldnames=["k", "v"])
        w.writeheader()
        w.writerow({"k": "a", "v": "1"})
        w.writerow({"k": "b", "v": "2"})
        buf.seek(0)
        rows = list(csv.DictReader(buf))
        print([(r["k"], r["v"]) for r in rows])
    """)

    @Test fun n100_abc_and_enum_and_warnings() = assertParity("""
        import abc, warnings
        from enum import IntEnum
        class Status(IntEnum):
            OK = 200
            NOT_FOUND = 404
        warnings.simplefilter("ignore")
        warnings.warn("test warning")
        print(Status.OK.name, int(Status.OK), Status.NOT_FOUND == 404, hasattr(abc, "ABC"))
    """)
}
