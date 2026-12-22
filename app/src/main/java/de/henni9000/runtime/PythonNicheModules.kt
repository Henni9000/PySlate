package de.henni9000.runtime

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Year
import java.util.Base64
import java.util.Locale
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.floor

/**
 * Niche Python standard library modules implemented with CPython-accurate semantics:
 * graphlib, colorsys, binascii, shlex, configparser, tomllib, quopri, reprlib,
 * array, calendar, posixpath, ntpath, and stat.
 */
object PythonNicheModules {

    fun createModule(name: String, workspaceDir: java.io.File?, interp: PythonInterpreter): PyModule? {
        return when (name.lowercase()) {
            "graphlib" -> createGraphlibModule()
            "colorsys" -> createColorsysModule()
            "binascii" -> createBinasciiModule()
            "shlex" -> createShlexModule()
            "configparser" -> createConfigparserModule()
            "tomllib" -> createTomllibModule()
            "quopri" -> createQuopriModule()
            "reprlib" -> createReprlibModule()
            "array" -> createArrayModule()
            "calendar" -> createCalendarModule()
            "posixpath" -> createPosixPathModule()
            "ntpath" -> createNtPathModule()
            "stat" -> createStatModule()
            else -> null
        }
    }

    // ── graphlib ─────────────────────────────────────────────────────────────
    private fun createGraphlibModule(): PyModule {
        val cycleErrCls = PyClass("CycleError", emptyList(), linkedMapOf(), builtinBases = listOf("ValueError", "Exception"))
        val sorterCls = PyClass("TopologicalSorter", emptyList(), linkedMapOf())
        sorterCls.members["__call_override__"] = PyBuiltin("TopologicalSorter") { args, _ ->
            val graph = linkedMapOf<Any?, MutableList<Any?>>()
            val inDegree = linkedMapOf<Any?, Int>()
            val preds = linkedMapOf<Any?, MutableSet<Any?>>()
            val succs = linkedMapOf<Any?, MutableSet<Any?>>()
            val doneNodes = linkedSetOf<Any?>()
            var prepared = false
            var outCount = 0

            fun ensureNode(n: Any?) {
                preds.getOrPut(n) { linkedSetOf() }
                succs.getOrPut(n) { linkedSetOf() }
            }

            fun addNode(node: Any?, predecessors: List<Any?>) {
                if (prepared) throw PyInterpreterException("ValueError: Nodes cannot be added after a call to prepare()", 0, "ValueError")
                ensureNode(node)
                for (p in predecessors) {
                    ensureNode(p)
                    preds[node]!!.add(p)
                    succs[p]!!.add(node)
                }
            }

            val initGraph = args.firstOrNull() as? Map<*, *>
            initGraph?.forEach { (k, v) ->
                val list = (v as? Iterable<*>)?.toList() ?: emptyList()
                addNode(k, list)
            }

            fun findCycle(): List<Any?>? {
                val color = mutableMapOf<Any?, Int>() // 0=unvisited, 1=visiting, 2=done
                val stack = mutableListOf<Any?>()
                fun dfs(u: Any?): List<Any?>? {
                    color[u] = 1
                    stack.add(u)
                    for (p in preds[u].orEmpty()) {
                        val c = color[p] ?: 0
                        if (c == 1) {
                            val idx = stack.indexOf(p)
                            return stack.subList(idx, stack.size).toList() + p
                        } else if (c == 0) {
                            dfs(p)?.let { return it }
                        }
                    }
                    stack.removeAt(stack.lastIndex)
                    color[u] = 2
                    return null
                }
                for (n in preds.keys) {
                    if ((color[n] ?: 0) == 0) dfs(n)?.let { return it }
                }
                return null
            }

            val readyQueue = ArrayDeque<Any?>()
            fun prepare() {
                if (prepared) return
                prepared = true
                inDegree.clear()
                readyQueue.clear()
                outCount = 0
                for ((n, pSet) in preds) {
                    inDegree[n] = pSet.size
                    if (pSet.isEmpty()) readyQueue.addLast(n)
                }
                if (readyQueue.isEmpty() && preds.isNotEmpty()) {
                    val cyc = findCycle() ?: emptyList()
                    throw PyInterpreterException("CycleError: nodes are in a cycle", 0, "CycleError")
                }
            }

            fun getReady(): PyTuple {
                if (!prepared) prepare()
                val batch = readyQueue.toList()
                readyQueue.clear()
                outCount += batch.size
                return PyTuple(batch)
            }

            fun markDone(nodes: List<Any?>) {
                for (n in nodes) {
                    if (!doneNodes.add(n)) continue
                    for (s in succs[n].orEmpty()) {
                        val rem = (inDegree[s] ?: 0) - 1
                        inDegree[s] = rem
                        if (rem == 0) readyQueue.addLast(s)
                    }
                }
            }

            PyInstance(sorterCls, linkedMapOf(
                "add" to PyBuiltin("add") { aArgs, _ ->
                    val node = aArgs.firstOrNull()
                    addNode(node, aArgs.drop(1))
                    null
                },
                "prepare" to PyBuiltin("prepare") { _, _ -> prepare(); null },
                "is_active" to PyBuiltin("is_active") { _, _ ->
                    if (!prepared) throw PyInterpreterException("ValueError: prepare() must be called first", 0, "ValueError")
                    readyQueue.isNotEmpty() || outCount < preds.size || doneNodes.size < preds.size
                },
                "get_ready" to PyBuiltin("get_ready") { _, _ -> getReady() },
                "done" to PyBuiltin("done") { dArgs, _ -> markDone(dArgs); null },
                "static_order" to PyBuiltin("static_order") { _, _ ->
                    prepare()
                    val result = mutableListOf<Any?>()
                    while (true) {
                        val batch = getReady()
                        if (batch.isEmpty()) break
                        result.addAll(batch)
                        markDone(batch)
                    }
                    if (result.size < preds.size) {
                        throw PyInterpreterException("CycleError: nodes are in a cycle", 0, "CycleError")
                    }
                    result
                }
            ))
        }
        return PyModule("graphlib", linkedMapOf(
            "__name__" to "graphlib",
            "CycleError" to cycleErrCls,
            "TopologicalSorter" to sorterCls
        ))
    }

    // ── colorsys ─────────────────────────────────────────────────────────────
    private fun createColorsysModule(): PyModule {
        val ONE_THIRD = 1.0 / 3.0
        val ONE_SIXTH = 1.0 / 6.0
        val TWO_THIRD = 2.0 / 3.0
        fun vFn(m1: Double, m2: Double, hueInput: Double): Double {
            val hue = ((hueInput % 1.0) + 1.0) % 1.0
            if (hue < ONE_SIXTH) return m1 + (m2 - m1) * hue * 6.0
            if (hue < 0.5) return m2
            if (hue < TWO_THIRD) return m1 + (m2 - m1) * (TWO_THIRD - hue) * 6.0
            return m1
        }
        return PyModule("colorsys", linkedMapOf(
            "rgb_to_yiq" to PyBuiltin("rgb_to_yiq") { args, _ ->
                val r = PythonStdlib.toDouble(args[0]); val g = PythonStdlib.toDouble(args[1]); val b = PythonStdlib.toDouble(args[2])
                PyTuple(listOf(0.30 * r + 0.59 * g + 0.11 * b, 0.74 * (r - (0.30 * r + 0.59 * g + 0.11 * b)) - 0.27 * (b - (0.30 * r + 0.59 * g + 0.11 * b)), 0.48 * (r - (0.30 * r + 0.59 * g + 0.11 * b)) + 0.41 * (b - (0.30 * r + 0.59 * g + 0.11 * b))))
            },
            "yiq_to_rgb" to PyBuiltin("yiq_to_rgb") { args, _ ->
                val y = PythonStdlib.toDouble(args[0]); val i = PythonStdlib.toDouble(args[1]); val q = PythonStdlib.toDouble(args[2])
                val r = (y + 0.9468822170900693 * i + 0.6235565819861433 * q).coerceIn(0.0, 1.0)
                val g = (y - 0.27478764629897834 * i - 0.6356910791873801 * q).coerceIn(0.0, 1.0)
                val b = (y - 1.1085450346420322 * i + 1.7090069284064666 * q).coerceIn(0.0, 1.0)
                PyTuple(listOf(r, g, b))
            },
            "rgb_to_hls" to PyBuiltin("rgb_to_hls") { args, _ ->
                val r = PythonStdlib.toDouble(args[0]); val g = PythonStdlib.toDouble(args[1]); val b = PythonStdlib.toDouble(args[2])
                val maxc = maxOf(r, g, b); val minc = minOf(r, g, b)
                val sumc = maxc + minc; val rangec = maxc - minc
                val l = sumc / 2.0
                if (minc == maxc) return@PyBuiltin PyTuple(listOf(0.0, l, 0.0))
                val s = if (l <= 0.5) rangec / sumc else rangec / (2.0 - sumc)
                val rc = (maxc - r) / rangec; val gc = (maxc - g) / rangec; val bc = (maxc - b) / rangec
                val h = when {
                    r == maxc -> bc - gc
                    g == maxc -> 2.0 + rc - bc
                    else -> 4.0 + gc - rc
                }
                val hNorm = (((h / 6.0) % 1.0) + 1.0) % 1.0
                PyTuple(listOf(hNorm, l, s))
            },
            "hls_to_rgb" to PyBuiltin("hls_to_rgb") { args, _ ->
                val h = PythonStdlib.toDouble(args[0]); val l = PythonStdlib.toDouble(args[1]); val s = PythonStdlib.toDouble(args[2])
                if (s == 0.0) return@PyBuiltin PyTuple(listOf(l, l, l))
                val m2 = if (l <= 0.5) l * (1.0 + s) else l + s - (l * s)
                val m1 = 2.0 * l - m2
                PyTuple(listOf(vFn(m1, m2, h + ONE_THIRD), vFn(m1, m2, h), vFn(m1, m2, h - ONE_THIRD)))
            },
            "rgb_to_hsv" to PyBuiltin("rgb_to_hsv") { args, _ ->
                val r = PythonStdlib.toDouble(args[0]); val g = PythonStdlib.toDouble(args[1]); val b = PythonStdlib.toDouble(args[2])
                val maxc = maxOf(r, g, b); val minc = minOf(r, g, b)
                val rangec = maxc - minc
                if (minc == maxc) return@PyBuiltin PyTuple(listOf(0.0, 0.0, maxc))
                val s = rangec / maxc
                val rc = (maxc - r) / rangec; val gc = (maxc - g) / rangec; val bc = (maxc - b) / rangec
                val h = when {
                    r == maxc -> bc - gc
                    g == maxc -> 2.0 + rc - bc
                    else -> 4.0 + gc - rc
                }
                val hNorm = (((h / 6.0) % 1.0) + 1.0) % 1.0
                PyTuple(listOf(hNorm, s, maxc))
            },
            "hsv_to_rgb" to PyBuiltin("hsv_to_rgb") { args, _ ->
                val h = PythonStdlib.toDouble(args[0]); val s = PythonStdlib.toDouble(args[1]); val v = PythonStdlib.toDouble(args[2])
                if (s == 0.0) return@PyBuiltin PyTuple(listOf(v, v, v))
                val i = floor(h * 6.0).toInt()
                val f = (h * 6.0) - i
                val p = v * (1.0 - s)
                val q = v * (1.0 - s * f)
                val t = v * (1.0 - s * (1.0 - f))
                when (((i % 6) + 6) % 6) {
                    0 -> PyTuple(listOf(v, t, p))
                    1 -> PyTuple(listOf(q, v, p))
                    2 -> PyTuple(listOf(p, v, t))
                    3 -> PyTuple(listOf(p, q, v))
                    4 -> PyTuple(listOf(t, p, v))
                    else -> PyTuple(listOf(v, p, q))
                }
            }
        ))
    }

    // ── binascii ─────────────────────────────────────────────────────────────
    private fun createBinasciiModule(): PyModule {
        val errCls = PyClass("Error", emptyList(), linkedMapOf(), builtinBases = listOf("ValueError", "Exception"))
        fun toBytes(v: Any?): ByteArray = when (v) {
            is PyBytes -> v.bytes
            is PyByteArray -> v.toByteArray()
            is String -> v.toByteArray(Charsets.ISO_8859_1)
            else -> ByteArray(0)
        }
        fun hexlify(args: List<Any?>, kwargs: Map<String, Any?>): PyBytes {
            val bytes = toBytes(args.firstOrNull())
            val sep = (kwargs["sep"] ?: args.getOrNull(1))?.let {
                when (it) { is PyBytes -> it.bytes.toString(Charsets.ISO_8859_1); else -> it.toString() }
            }
            val hex = bytes.joinToString(sep ?: "") { "%02x".format(Locale.ROOT, it.toInt() and 0xFF) }
            return PyBytes(hex.toByteArray(Charsets.US_ASCII))
        }
        fun unhexlify(args: List<Any?>): PyBytes {
            val raw = toBytes(args.firstOrNull()).toString(Charsets.ISO_8859_1).trim()
            if (raw.length % 2 != 0) throw PyInterpreterException("Error: Odd-length string", 0, "Error")
            val out = ByteArray(raw.length / 2)
            for (i in out.indices) {
                val b = raw.substring(i * 2, i * 2 + 2).toIntOrNull(16)
                    ?: throw PyInterpreterException("Error: Non-hexadecimal digit found", 0, "Error")
                out[i] = b.toByte()
            }
            return PyBytes(out)
        }
        return PyModule("binascii", linkedMapOf(
            "Error" to errCls,
            "hexlify" to PyBuiltin("hexlify") { args, kwargs -> hexlify(args, kwargs) },
            "b2a_hex" to PyBuiltin("b2a_hex") { args, kwargs -> hexlify(args, kwargs) },
            "unhexlify" to PyBuiltin("unhexlify") { args, _ -> unhexlify(args) },
            "a2b_hex" to PyBuiltin("a2b_hex") { args, _ -> unhexlify(args) },
            "crc32" to PyBuiltin("crc32") { args, _ ->
                val data = toBytes(args.firstOrNull())
                val crc = CRC32()
                val init = args.getOrNull(1)?.let { PythonStdlib.toLong(it) } ?: 0L
                if (init == 0L) {
                    crc.update(data)
                    crc.value and 0xFFFFFFFFL
                } else {
                    var c = (init.inv()) and 0xFFFFFFFFL
                    for (b in data) {
                        c = c xor (b.toLong() and 0xFFL)
                        repeat(8) {
                            c = if ((c and 1L) != 0L) (c ushr 1) xor 0xEDB88320L else (c ushr 1)
                        }
                    }
                    (c.inv()) and 0xFFFFFFFFL
                }
            },
            "b2a_base64" to PyBuiltin("b2a_base64") { args, kwargs ->
                val nl = kwargs["newline"]?.let { PythonStdlib.isTruthy(it) } ?: true
                val enc = Base64.getEncoder().encodeToString(toBytes(args.firstOrNull())) + if (nl) "\n" else ""
                PyBytes(enc.toByteArray(Charsets.US_ASCII))
            },
            "a2b_base64" to PyBuiltin("a2b_base64") { args, _ ->
                val cleaned = toBytes(args.firstOrNull()).toString(Charsets.US_ASCII).filter { !it.isWhitespace() }
                PyBytes(Base64.getDecoder().decode(cleaned))
            }
        ))
    }

    // ── shlex ────────────────────────────────────────────────────────────────
    private fun createShlexModule(): PyModule {
        val unsafeRegex = Regex("""[^\w@%+=:,./-]""")
        fun quote(s: String): String {
            if (s.isEmpty()) return "''"
            return if (!unsafeRegex.containsMatchIn(s)) s else "'" + s.replace("'", "'\"'\"'") + "'"
        }
        fun split(s: String, comments: Boolean = false): MutableList<Any?> {
            val out = mutableListOf<Any?>()
            var i = 0
            val len = s.length
            while (i < len) {
                while (i < len && s[i].isWhitespace()) i++
                if (i >= len) break
                if (comments && s[i] == '#') {
                    while (i < len && s[i] != '\n') i++
                    continue
                }
                val sb = StringBuilder()
                var hasToken = false
                while (i < len && !s[i].isWhitespace()) {
                    val c = s[i]
                    if (comments && c == '#') break
                    when (c) {
                        '\'' -> {
                            hasToken = true; i++
                            while (i < len && s[i] != '\'') sb.append(s[i++])
                            if (i >= len) throw PyInterpreterException("ValueError: No closing quotation", 0, "ValueError")
                            i++
                        }
                        '"' -> {
                            hasToken = true; i++
                            while (i < len && s[i] != '"') {
                                if (s[i] == '\\' && i + 1 < len && s[i + 1] in charArrayOf('"', '\\', '$', '`', '\n')) {
                                    i++; if (s[i] != '\n') sb.append(s[i]); i++
                                } else sb.append(s[i++])
                            }
                            if (i >= len) throw PyInterpreterException("ValueError: No closing quotation", 0, "ValueError")
                            i++
                        }
                        '\\' -> {
                            hasToken = true; i++
                            if (i >= len) throw PyInterpreterException("ValueError: No escaped character", 0, "ValueError")
                            if (s[i] != '\n') sb.append(s[i]); i++
                        }
                        else -> { hasToken = true; sb.append(s[i++]) }
                    }
                }
                if (hasToken) out.add(sb.toString())
            }
            return out
        }
        return PyModule("shlex", linkedMapOf(
            "quote" to PyBuiltin("quote") { args, _ -> quote(args.firstOrNull()?.toString() ?: "") },
            "split" to PyBuiltin("split") { args, kwargs ->
                val comments = (kwargs["comments"] ?: args.getOrNull(1))?.let { PythonStdlib.isTruthy(it) } ?: false
                split(args.firstOrNull()?.toString() ?: "", comments)
            },
            "join" to PyBuiltin("join") { args, _ ->
                val items = (args.firstOrNull() as? Iterable<*>)?.map { quote(it?.toString() ?: "") } ?: emptyList()
                items.joinToString(" ")
            }
        ))
    }

    // ── configparser ─────────────────────────────────────────────────────────
    private fun createConfigparserModule(): PyModule {
        val noSecErr = PyClass("NoSectionError", emptyList(), linkedMapOf(), builtinBases = listOf("Exception"))
        val noOptErr = PyClass("NoOptionError", emptyList(), linkedMapOf(), builtinBases = listOf("Exception"))
        val cpCls = PyClass("ConfigParser", emptyList(), linkedMapOf())
        cpCls.members["__call_override__"] = PyBuiltin("ConfigParser") { _, _ ->
            val sections = linkedMapOf<String, MutableMap<String, String>>()
            val defaults = linkedMapOf<String, String>()
            val secCls = PyClass("SectionProxy", emptyList(), linkedMapOf())

            fun getRaw(sec: String, opt: String): String {
                val key = opt.lowercase()
                if (sec == "DEFAULT") {
                    return defaults[key] ?: throw PyInterpreterException("NoOptionError: No option '$opt' in section: '$sec'", 0, "NoOptionError")
                }
                val sMap = sections[sec] ?: throw PyInterpreterException("NoSectionError: No section: '$sec'", 0, "NoSectionError")
                return sMap[key] ?: defaults[key] ?: throw PyInterpreterException("NoOptionError: No option '$opt' in section: '$sec'", 0, "NoOptionError")
            }

            fun readString(raw: String) {
                var curSec: String? = null
                for (line in raw.lines()) {
                    val t = line.trim()
                    if (t.isEmpty() || t.startsWith("#") || t.startsWith(";")) continue
                    if (t.startsWith("[") && t.endsWith("]")) {
                        val name = t.substring(1, t.length - 1).trim()
                        curSec = name
                        if (name != "DEFAULT") sections.getOrPut(name) { linkedMapOf() }
                    } else if (curSec != null) {
                        val sep = listOf('=', ':').map { t.indexOf(it) }.filter { it > 0 }.minOrNull() ?: continue
                        val k = t.substring(0, sep).trim().lowercase()
                        val v = t.substring(sep + 1).trim()
                        if (curSec == "DEFAULT") defaults[k] = v
                        else sections.getOrPut(curSec) { linkedMapOf() }[k] = v
                    }
                }
            }

            fun parseBool(v: String): Boolean = when (v.lowercase()) {
                "1", "yes", "true", "on" -> true
                "0", "no", "false", "off" -> false
                else -> throw PyInterpreterException("ValueError: Not a boolean: $v", 0, "ValueError")
            }

            PyInstance(cpCls, linkedMapOf(
                "read_string" to PyBuiltin("read_string") { args, _ -> readString(args.firstOrNull()?.toString() ?: ""); null },
                "sections" to PyBuiltin("sections") { _, _ -> sections.keys.toMutableList<Any?>() },
                "has_section" to PyBuiltin("has_section") { args, _ -> sections.containsKey(args.firstOrNull()?.toString()) },
                "add_section" to PyBuiltin("add_section") { args, _ ->
                    val s = args.firstOrNull()?.toString() ?: ""
                    if (s == "DEFAULT") throw PyInterpreterException("ValueError: Invalid section name: 'DEFAULT'", 0, "ValueError")
                    sections.getOrPut(s) { linkedMapOf() }
                    null
                },
                "remove_section" to PyBuiltin("remove_section") { args, _ -> sections.remove(args.firstOrNull()?.toString()) != null },
                "has_option" to PyBuiltin("has_option") { args, _ ->
                    val s = args.getOrNull(0)?.toString() ?: ""
                    val o = args.getOrNull(1)?.toString()?.lowercase() ?: ""
                    if (s == "DEFAULT") defaults.containsKey(o) else (sections[s]?.containsKey(o) == true || defaults.containsKey(o))
                },
                "options" to PyBuiltin("options") { args, _ ->
                    val s = args.firstOrNull()?.toString() ?: ""
                    val keys = linkedSetOf<String>()
                    sections[s]?.keys?.let { keys.addAll(it) }
                    keys.addAll(defaults.keys)
                    keys.toMutableList<Any?>()
                },
                "get" to PyBuiltin("get") { args, kwargs ->
                    val s = args.getOrNull(0)?.toString() ?: ""
                    val o = args.getOrNull(1)?.toString() ?: ""
                    try { getRaw(s, o) } catch (e: PyInterpreterException) {
                        if (kwargs.containsKey("fallback")) kwargs["fallback"] else throw e
                    }
                },
                "getint" to PyBuiltin("getint") { args, kwargs ->
                    val s = args.getOrNull(0)?.toString() ?: ""
                    val o = args.getOrNull(1)?.toString() ?: ""
                    try { getRaw(s, o).toLong() } catch (e: PyInterpreterException) {
                        if (kwargs.containsKey("fallback")) kwargs["fallback"] else throw e
                    }
                },
                "getfloat" to PyBuiltin("getfloat") { args, kwargs ->
                    val s = args.getOrNull(0)?.toString() ?: ""
                    val o = args.getOrNull(1)?.toString() ?: ""
                    try { getRaw(s, o).toDouble() } catch (e: PyInterpreterException) {
                        if (kwargs.containsKey("fallback")) kwargs["fallback"] else throw e
                    }
                },
                "getboolean" to PyBuiltin("getboolean") { args, kwargs ->
                    val s = args.getOrNull(0)?.toString() ?: ""
                    val o = args.getOrNull(1)?.toString() ?: ""
                    try { parseBool(getRaw(s, o)) } catch (e: PyInterpreterException) {
                        if (kwargs.containsKey("fallback")) kwargs["fallback"] else throw e
                    }
                },
                "set" to PyBuiltin("set") { args, _ ->
                    val s = args.getOrNull(0)?.toString() ?: ""
                    val o = args.getOrNull(1)?.toString()?.lowercase() ?: ""
                    val v = args.getOrNull(2)?.toString() ?: ""
                    if (s == "DEFAULT") defaults[o] = v
                    else sections[s]?.set(o, v) ?: throw PyInterpreterException("NoSectionError: No section: '$s'", 0, "NoSectionError")
                    null
                },
                "defaults" to PyBuiltin("defaults") { _, _ -> LinkedHashMap<Any?, Any?>(defaults) },
                "__contains__" to PyBuiltin("__contains__") { args, _ ->
                    val k = args.firstOrNull()?.toString() ?: ""
                    k == "DEFAULT" || sections.containsKey(k)
                },
                "__getitem__" to PyBuiltin("__getitem__") { args, _ ->
                    val sec = args.firstOrNull()?.toString() ?: ""
                    if (sec != "DEFAULT" && !sections.containsKey(sec)) {
                        throw PyInterpreterException("KeyError: '$sec'", 0, "KeyError")
                    }
                    PyInstance(secCls, linkedMapOf(
                        "__getitem__" to PyBuiltin("__getitem__") { gArgs, _ -> getRaw(sec, gArgs.firstOrNull()?.toString() ?: "") },
                        "get" to PyBuiltin("get") { gArgs, _ ->
                            val k = gArgs.getOrNull(0)?.toString() ?: ""
                            try { getRaw(sec, k) } catch (_: PyInterpreterException) { gArgs.getOrNull(1) }
                        },
                        "getint" to PyBuiltin("getint") { gArgs, _ -> getRaw(sec, gArgs[0].toString()).toLong() },
                        "getfloat" to PyBuiltin("getfloat") { gArgs, _ -> getRaw(sec, gArgs[0].toString()).toDouble() },
                        "getboolean" to PyBuiltin("getboolean") { gArgs, _ -> parseBool(getRaw(sec, gArgs[0].toString())) }
                    ))
                }
            ))
        }
        return PyModule("configparser", linkedMapOf(
            "ConfigParser" to cpCls,
            "RawConfigParser" to cpCls,
            "SafeConfigParser" to cpCls,
            "NoSectionError" to noSecErr,
            "NoOptionError" to noOptErr
        ))
    }

    // ── tomllib (Python 3.11+) ───────────────────────────────────────────────
    private fun createTomllibModule(): PyModule {
        val errCls = PyClass("TOMLDecodeError", emptyList(), linkedMapOf(), builtinBases = listOf("ValueError", "Exception"))
        fun stripTomlComment(line: String): String {
            var inDouble = false; var inSingle = false; var i = 0
            while (i < line.length) {
                val c = line[i]
                if (inDouble) {
                    if (c == '\\') i++
                    else if (c == '"') inDouble = false
                } else if (inSingle) {
                    if (c == '\'') inSingle = false
                } else {
                    when (c) {
                        '"' -> inDouble = true
                        '\'' -> inSingle = true
                        '#' -> return line.substring(0, i)
                    }
                }
                i++
            }
            return line
        }
        fun splitTopLevel(src: String, delim: Char): List<String> {
            val out = mutableListOf<String>()
            var inDouble = false; var inSingle = false; var depth = 0; var start = 0; var i = 0
            while (i < src.length) {
                val c = src[i]
                if (inDouble) { if (c == '\\') i++ else if (c == '"') inDouble = false }
                else if (inSingle) { if (c == '\'') inSingle = false }
                else when (c) {
                    '"' -> inDouble = true
                    '\'' -> inSingle = true
                    '[', '{' -> depth++
                    ']', '}' -> depth--
                    delim -> if (depth == 0) { out.add(src.substring(start, i)); start = i + 1 }
                }
                i++
            }
            if (start <= src.length) out.add(src.substring(start))
            return out
        }
        fun parseTomlValue(rawVal: String): Any? {
            val v = rawVal.trim()
            return when {
                v == "true" -> true
                v == "false" -> false
                v.startsWith("\"") && v.endsWith("\"") && v.length >= 2 -> {
                    v.substring(1, v.length - 1)
                        .replace("\\n", "\n").replace("\\t", "\t").replace("\\r", "\r")
                        .replace("\\\"", "\"").replace("\\\\", "\\")
                }
                v.startsWith("'") && v.endsWith("'") && v.length >= 2 -> v.substring(1, v.length - 1)
                v.startsWith("[") && v.endsWith("]") -> {
                    val inner = v.substring(1, v.length - 1).trim()
                    if (inner.isEmpty()) mutableListOf<Any?>()
                    else splitTopLevel(inner, ',').map { it.trim() }.filter { it.isNotEmpty() }.map { parseTomlValue(it) }.toMutableList()
                }
                v.startsWith("{") && v.endsWith("}") -> {
                    val map = linkedMapOf<Any?, Any?>()
                    val inner = v.substring(1, v.length - 1).trim()
                    if (inner.isNotEmpty()) {
                        for (pair in splitTopLevel(inner, ',')) {
                            val p = pair.trim()
                            if (p.isEmpty()) continue
                            val eq = p.indexOf('=')
                            if (eq <= 0) throw PyInterpreterException("TOMLDecodeError: Invalid inline table entry '$p'", 0, "TOMLDecodeError")
                            val k = p.substring(0, eq).trim().trim('"', '\'')
                            map[k] = parseTomlValue(p.substring(eq + 1))
                        }
                    }
                    map
                }
                v.startsWith("0x") -> v.substring(2).replace("_", "").toLong(16)
                v.startsWith("0o") -> v.substring(2).replace("_", "").toLong(8)
                v.startsWith("0b") -> v.substring(2).replace("_", "").toLong(2)
                else -> {
                    val cleaned = v.replace("_", "")
                    cleaned.toLongOrNull() ?: cleaned.toDoubleOrNull()
                        ?: throw PyInterpreterException("TOMLDecodeError: Invalid TOML value '$v'", 0, "TOMLDecodeError")
                }
            }
        }
        @Suppress("UNCHECKED_CAST")
        fun parseToml(src: String): MutableMap<Any?, Any?> {
            val root = linkedMapOf<Any?, Any?>()
            var target: MutableMap<Any?, Any?> = root
            for (rawLine in src.lines()) {
                val line = stripTomlComment(rawLine).trim()
                if (line.isEmpty()) continue
                if (line.startsWith("[[") && line.endsWith("]]")) {
                    val parts = line.substring(2, line.length - 2).split('.').map { it.trim().trim('"', '\'') }
                    var cur: MutableMap<Any?, Any?> = root
                    for (p in parts.dropLast(1)) {
                        cur = cur.getOrPut(p) { linkedMapOf<Any?, Any?>() } as MutableMap<Any?, Any?>
                    }
                    val arr = cur.getOrPut(parts.last()) { mutableListOf<Any?>() } as MutableList<Any?>
                    val nextMap = linkedMapOf<Any?, Any?>()
                    arr.add(nextMap)
                    target = nextMap
                } else if (line.startsWith("[") && line.endsWith("]")) {
                    val parts = line.substring(1, line.length - 1).split('.').map { it.trim().trim('"', '\'') }
                    var cur: MutableMap<Any?, Any?> = root
                    for (p in parts) {
                        val existing = cur[p]
                        cur = when (existing) {
                            is MutableMap<*, *> -> existing as MutableMap<Any?, Any?>
                            is MutableList<*> -> existing.last() as MutableMap<Any?, Any?>
                            else -> linkedMapOf<Any?, Any?>().also { cur[p] = it }
                        }
                    }
                    target = cur
                } else {
                    val eq = line.indexOf('=')
                    if (eq <= 0) throw PyInterpreterException("TOMLDecodeError: Invalid statement '$line'", 0, "TOMLDecodeError")
                    val keyParts = line.substring(0, eq).trim().split('.').map { it.trim().trim('"', '\'') }
                    var cur = target
                    for (p in keyParts.dropLast(1)) {
                        cur = cur.getOrPut(p) { linkedMapOf<Any?, Any?>() } as MutableMap<Any?, Any?>
                    }
                    cur[keyParts.last()] = parseTomlValue(line.substring(eq + 1))
                }
            }
            return root
        }
        return PyModule("tomllib", linkedMapOf(
            "TOMLDecodeError" to errCls,
            "loads" to PyBuiltin("loads") { args, _ -> parseToml(args.firstOrNull()?.toString() ?: "") },
            "load" to PyBuiltin("load") { args, _ ->
                val fp = args.firstOrNull() as? PyInstance
                val readFn = fp?.fields?.get("read") as? PyBuiltin
                val raw = readFn?.let { it.invoke(emptyList(), emptyMap()) }
                val txt = when (raw) { is PyBytes -> raw.bytes.toString(Charsets.UTF_8); else -> raw?.toString() ?: "" }
                parseToml(txt)
            }
        ))
    }

    // ── quopri ───────────────────────────────────────────────────────────────
    private fun createQuopriModule(): PyModule {
        fun encodeBytes(data: ByteArray): ByteArray {
            val out = StringBuilder()
            for (b in data) {
                val u = b.toInt() and 0xFF
                if (u in 33..126 && u != 61) out.append(u.toChar())
                else if (u == 32 || u == 9 || u == 10 || u == 13) out.append(u.toChar())
                else out.append("=%02X".format(Locale.ROOT, u))
            }
            return out.toString().toByteArray(Charsets.US_ASCII)
        }
        fun decodeBytes(data: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            var i = 0
            while (i < data.size) {
                val c = data[i].toInt() and 0xFF
                if (c == '='.code && i + 1 < data.size) {
                    if (data[i + 1].toInt().toChar() == '\n') { i += 2; continue }
                    if (i + 2 < data.size) {
                        val hex = "${data[i + 1].toInt().toChar()}${data[i + 2].toInt().toChar()}"
                        val v = hex.toIntOrNull(16)
                        if (v != null) { out.write(v); i += 3; continue }
                    }
                }
                out.write(c); i++
            }
            return out.toByteArray()
        }
        return PyModule("quopri", linkedMapOf(
            "encodestring" to PyBuiltin("encodestring") { args, _ ->
                val raw = (args.firstOrNull() as? PyBytes)?.bytes ?: (args.firstOrNull()?.toString()?.toByteArray() ?: ByteArray(0))
                PyBytes(encodeBytes(raw))
            },
            "decodestring" to PyBuiltin("decodestring") { args, _ ->
                val raw = (args.firstOrNull() as? PyBytes)?.bytes ?: (args.firstOrNull()?.toString()?.toByteArray() ?: ByteArray(0))
                PyBytes(decodeBytes(raw))
            }
        ))
    }

    // ── reprlib ──────────────────────────────────────────────────────────────
    private fun createReprlibModule(): PyModule {
        fun safeRepr(v: Any?, maxList: Int = 6, maxString: Int = 30, level: Int = 3): String {
            return when (v) {
                is String -> {
                    val q = PythonStdlib.formatPyRepr(v)
                    if (v.length > maxString) {
                        val i = maxOf(0, (maxString - 3) / 2)
                        val j = maxOf(0, maxString - 3 - i)
                        PythonStdlib.formatPyRepr(v.substring(0, i) + "..." + v.substring(v.length - j)).replace("...", "...")
                    } else q
                }
                is PyTuple -> if (level <= 0) "(...)" else {
                    val pieces = v.items.take(maxList).map { safeRepr(it, maxList, maxString, level - 1) }.toMutableList()
                    if (v.items.size > maxList) pieces.add("...")
                    if (v.items.size == 1) "(${pieces[0]},)" else "(${pieces.joinToString(", ")})"
                }
                is List<*> -> if (level <= 0) "[...]" else {
                    val pieces = v.take(maxList).map { safeRepr(it, maxList, maxString, level - 1) }.toMutableList()
                    if (v.size > maxList) pieces.add("...")
                    "[${pieces.joinToString(", ")}]"
                }
                else -> PythonStdlib.formatPyRepr(v)
            }
        }
        return PyModule("reprlib", linkedMapOf(
            "repr" to PyBuiltin("repr") { args, _ -> safeRepr(args.firstOrNull()) },
            "recursive_repr" to PyBuiltin("recursive_repr") { _, _ -> PyBuiltin("identity") { fArgs, _ -> fArgs.firstOrNull() } }
        ))
    }

    // ── array ────────────────────────────────────────────────────────────────
    private fun createArrayModule(): PyModule {
        val arrCls = PyClass("array", emptyList(), linkedMapOf())
        fun itemSizeOf(tc: String): Int = when (tc) {
            "b", "B" -> 1
            "h", "H" -> 2
            "i", "I", "f" -> 4
            "l", "L", "q", "Q", "d" -> 8
            else -> 4
        }
        fun isFloatCode(tc: String) = tc == "f" || tc == "d"
        fun packItem(tc: String, buf: ByteBuffer, v: Any?) {
            when (tc) {
                "b", "B" -> buf.put(PythonStdlib.toLong(v).toByte())
                "h", "H" -> buf.putShort(PythonStdlib.toLong(v).toShort())
                "i", "I" -> buf.putInt(PythonStdlib.toLong(v).toInt())
                "l", "L", "q", "Q" -> buf.putLong(PythonStdlib.toLong(v))
                "f" -> buf.putFloat(PythonStdlib.toDouble(v).toFloat())
                "d" -> buf.putDouble(PythonStdlib.toDouble(v))
            }
        }
        fun unpackItem(tc: String, buf: ByteBuffer): Any = when (tc) {
            "b" -> buf.get().toLong()
            "B" -> (buf.get().toInt() and 0xFF).toLong()
            "h" -> buf.short.toLong()
            "H" -> (buf.short.toInt() and 0xFFFF).toLong()
            "i" -> buf.int.toLong()
            "I" -> buf.int.toLong() and 0xFFFFFFFFL
            "l", "q" -> buf.long
            "L", "Q" -> buf.long
            "f" -> buf.float.toDouble()
            "d" -> buf.double
            else -> buf.int.toLong()
        }
        arrCls.members["__call_override__"] = PyBuiltin("array") { args, _ ->
            val tc = args.getOrNull(0)?.toString() ?: throw PyInterpreterException("TypeError: array() missing typecode", 0, "TypeError")
            val isize = itemSizeOf(tc)
            val data = mutableListOf<Any?>()
            fun norm(v: Any?): Any = if (isFloatCode(tc)) PythonStdlib.toDouble(v) else PythonStdlib.toLong(v)
            (args.getOrNull(1) as? Iterable<*>)?.forEach { data.add(norm(it)) }
            PyInstance(arrCls, linkedMapOf(
                "typecode" to tc,
                "itemsize" to isize.toLong(),
                "append" to PyBuiltin("append") { aArgs, _ -> data.add(norm(aArgs.firstOrNull())); null },
                "extend" to PyBuiltin("extend") { eArgs, _ -> (eArgs.firstOrNull() as? Iterable<*>)?.forEach { data.add(norm(it)) }; null },
                "pop" to PyBuiltin("pop") { pArgs, _ ->
                    val idx = pArgs.firstOrNull()?.let { PythonStdlib.toLong(it).toInt() } ?: data.lastIndex
                    val n = if (idx < 0) data.size + idx else idx
                    data.removeAt(n)
                },
                "reverse" to PyBuiltin("reverse") { _, _ -> data.reverse(); null },
                "tolist" to PyBuiltin("tolist") { _, _ -> data.toMutableList() },
                "tobytes" to PyBuiltin("tobytes") { _, _ ->
                    val buf = ByteBuffer.allocate(data.size * isize).order(ByteOrder.nativeOrder())
                    data.forEach { packItem(tc, buf, it) }
                    PyBytes(buf.array())
                },
                "frombytes" to PyBuiltin("frombytes") { fArgs, _ ->
                    val raw = (fArgs.firstOrNull() as? PyBytes)?.bytes ?: ByteArray(0)
                    val buf = ByteBuffer.wrap(raw).order(ByteOrder.nativeOrder())
                    while (buf.remaining() >= isize) data.add(unpackItem(tc, buf))
                    null
                },
                "__len__" to PyBuiltin("__len__") { _, _ -> data.size.toLong() },
                "__iter__" to PyBuiltin("__iter__") { _, _ -> data.toList() },
                "__getitem__" to PyBuiltin("__getitem__") { gArgs, _ ->
                    var idx = PythonStdlib.toLong(gArgs.firstOrNull()).toInt()
                    if (idx < 0) idx += data.size
                    data[idx]
                },
                "__str__" to PyBuiltin("__str__") { _, _ ->
                    "array('$tc', ${PythonStdlib.formatPyStr(data)})"
                }
            ))
        }
        return PyModule("array", linkedMapOf("array" to arrCls))
    }

    // ── calendar ─────────────────────────────────────────────────────────────
    private fun createCalendarModule(): PyModule {
        val monthNames = mutableListOf<Any?>(
            "", "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December"
        )
        val monthAbbr = mutableListOf<Any?>("", "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        val dayNames = mutableListOf<Any?>("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
        val dayAbbr = mutableListOf<Any?>("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        fun isLeap(y: Long) = Year.isLeap(y)
        fun pyWeekday(y: Int, m: Int, d: Int): Long = (LocalDate.of(y, m, d).dayOfWeek.value - 1).toLong()
        val dayCls = PyClass("Day", emptyList(), linkedMapOf())
        val daySpecNames = listOf("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY")
        val dayMembers = mutableListOf<PyInstance>()
        val dayByValue = linkedMapOf<Long, PyInstance>()
        daySpecNames.forEachIndexed { idx, enumName ->
            val v = idx.toLong()
            lateinit var inst: PyInstance
            val fields = linkedMapOf<String, Any?>(
                "name" to enumName,
                "value" to v,
                "_is_int_enum" to true,
                "__str__" to PyBuiltin("__str__") { _, _ -> v.toString() },
                "__repr__" to PyBuiltin("__repr__") { _, _ -> "calendar.$enumName" },
                "__int__" to PyBuiltin("__int__") { _, _ -> v },
                "__add__" to PyBuiltin("__add__") { a, _ -> v + PythonStdlib.toLong(a.firstOrNull()) },
                "__radd__" to PyBuiltin("__radd__") { a, _ -> PythonStdlib.toLong(a.firstOrNull()) + v },
                "__sub__" to PyBuiltin("__sub__") { a, _ -> v - PythonStdlib.toLong(a.firstOrNull()) },
                "__rsub__" to PyBuiltin("__rsub__") { a, _ -> PythonStdlib.toLong(a.firstOrNull()) - v },
                "__mul__" to PyBuiltin("__mul__") { a, _ -> v * PythonStdlib.toLong(a.firstOrNull()) },
                "__rmul__" to PyBuiltin("__rmul__") { a, _ -> PythonStdlib.toLong(a.firstOrNull()) * v }
            )
            fields["__eq__"] = PyBuiltin("__eq__") { eqArgs, _ ->
                val other = eqArgs.firstOrNull()
                when {
                    other === inst -> true
                    other is Number || other is Boolean -> PythonStdlib.pyEquals(v, other, null)
                    other is PyInstance && other.fields["_is_int_enum"] == true ->
                        PythonStdlib.pyEquals(v, other.fields["value"], null)
                    else -> false
                }
            }
            inst = PyInstance(dayCls, fields)
            dayCls.members[enumName] = inst
            dayMembers.add(inst)
            dayByValue[v] = inst
        }
        dayCls.members["__members__"] = LinkedHashMap<Any?, Any?>().apply {
            daySpecNames.forEachIndexed { idx, enumName -> put(enumName, dayMembers[idx]) }
        }
        dayCls.members["__call_override__"] = PyBuiltin("Day") { cArgs, _ ->
            val raw = cArgs.firstOrNull()
            if (raw is PyInstance && raw.pyClass === dayCls) return@PyBuiltin raw
            val num = PythonStdlib.toLong(raw)
            dayByValue[num] ?: throw PyInterpreterException("ValueError: $raw is not a valid Day", 0, "ValueError")
        }
        return PyModule("calendar", linkedMapOf(
            "Day" to dayCls,
            "MONDAY" to dayMembers[0], "TUESDAY" to dayMembers[1], "WEDNESDAY" to dayMembers[2],
            "THURSDAY" to dayMembers[3], "FRIDAY" to dayMembers[4], "SATURDAY" to dayMembers[5],
            "SUNDAY" to dayMembers[6],
            "month_name" to monthNames, "month_abbr" to monthAbbr,
            "day_name" to dayNames, "day_abbr" to dayAbbr,
            "isleap" to PyBuiltin("isleap") { args, _ -> isLeap(PythonStdlib.toLong(args[0])) },
            "leapdays" to PyBuiltin("leapdays") { args, _ ->
                val y1 = PythonStdlib.toLong(args[0]) - 1
                val y2 = PythonStdlib.toLong(args[1]) - 1
                (y2 / 4 - y1 / 4) - (y2 / 100 - y1 / 100) + (y2 / 400 - y1 / 400)
            },
            "weekday" to PyBuiltin("weekday") { args, _ ->
                pyWeekday(PythonStdlib.toLong(args[0]).toInt(), PythonStdlib.toLong(args[1]).toInt(), PythonStdlib.toLong(args[2]).toInt())
            },
            "monthrange" to PyBuiltin("monthrange") { args, _ ->
                val y = PythonStdlib.toLong(args[0]).toInt()
                val m = PythonStdlib.toLong(args[1]).toInt()
                val first = LocalDate.of(y, m, 1)
                val dow = first.dayOfWeek.value - 1
                PyTuple(listOf(dayMembers[dow], first.lengthOfMonth().toLong()))
            },
            "monthcalendar" to PyBuiltin("monthcalendar") { args, _ ->
                val y = PythonStdlib.toLong(args[0]).toInt()
                val m = PythonStdlib.toLong(args[1]).toInt()
                val first = LocalDate.of(y, m, 1)
                val startDow = first.dayOfWeek.value - 1
                val days = first.lengthOfMonth()
                val weeks = mutableListOf<Any?>()
                var cur = MutableList<Any?>(7) { 0L }
                var col = startDow
                for (d in 1..days) {
                    cur[col] = d.toLong()
                    col++
                    if (col == 7) { weeks.add(cur); cur = MutableList(7) { 0L }; col = 0 }
                }
                if (col > 0) weeks.add(cur)
                weeks
            }
        ))
    }

    // ── posixpath & ntpath ───────────────────────────────────────────────────
    private fun createPosixPathModule(): PyModule {
        fun normPath(path: String): String {
            if (path.isEmpty()) return "."
            val initialSlashes = if (path.startsWith("/")) { if (path.startsWith("//") && !path.startsWith("///")) 2 else 1 } else 0
            val comps = path.split('/').toMutableList()
            val newComps = mutableListOf<String>()
            for (comp in comps) {
                if (comp.isEmpty() || comp == ".") continue
                if (comp != ".." || (initialSlashes == 0 && newComps.isEmpty()) || (newComps.isNotEmpty() && newComps.last() == "..")) {
                    newComps.add(comp)
                } else if (newComps.isNotEmpty()) {
                    newComps.removeAt(newComps.lastIndex)
                }
            }
            val joined = "/".repeat(initialSlashes) + newComps.joinToString("/")
            return joined.ifEmpty { "." }
        }
        fun splitExt(p: String): PyTuple {
            val sepIdx = p.lastIndexOf('/')
            val dotIdx = p.lastIndexOf('.')
            if (dotIdx > sepIdx) {
                var filenameIdx = sepIdx + 1
                while (filenameIdx < dotIdx) {
                    if (p[filenameIdx] != '.') return PyTuple(listOf(p.substring(0, dotIdx), p.substring(dotIdx)))
                    filenameIdx++
                }
            }
            return PyTuple(listOf(p, ""))
        }
        return PyModule("posixpath", linkedMapOf(
            "sep" to "/",
            "join" to PyBuiltin("join") { args, _ ->
                var path = args.firstOrNull()?.toString() ?: ""
                for (b in args.drop(1).map { it?.toString() ?: "" }) {
                    path = when {
                        b.startsWith("/") -> b
                        path.isEmpty() || path.endsWith("/") -> path + b
                        else -> "$path/$b"
                    }
                }
                path
            },
            "basename" to PyBuiltin("basename") { args, _ ->
                val p = args.firstOrNull()?.toString() ?: ""
                val i = p.lastIndexOf('/')
                if (i == -1) p else p.substring(i + 1)
            },
            "dirname" to PyBuiltin("dirname") { args, _ ->
                val p = args.firstOrNull()?.toString() ?: ""
                val i = p.lastIndexOf('/')
                if (i == -1) "" else p.substring(0, i).ifEmpty { "/" }.trimEnd('/').ifEmpty { "/" }
            },
            "split" to PyBuiltin("split") { args, _ ->
                val p = args.firstOrNull()?.toString() ?: ""
                val i = p.lastIndexOf('/')
                if (i == -1) PyTuple(listOf("", p))
                else PyTuple(listOf(p.substring(0, i).trimEnd('/').ifEmpty { "/" }, p.substring(i + 1)))
            },
            "splitext" to PyBuiltin("splitext") { args, _ -> splitExt(args.firstOrNull()?.toString() ?: "") },
            "normpath" to PyBuiltin("normpath") { args, _ -> normPath(args.firstOrNull()?.toString() ?: "") },
            "isabs" to PyBuiltin("isabs") { args, _ -> (args.firstOrNull()?.toString() ?: "").startsWith("/") },
            "commonprefix" to PyBuiltin("commonprefix") { args, _ ->
                val list = (args.firstOrNull() as? Iterable<*>)?.map { it?.toString() ?: "" } ?: emptyList()
                if (list.isEmpty()) "" else {
                    val s1 = list.minOrNull()!!; val s2 = list.maxOrNull()!!
                    var k = 0
                    while (k < s1.length && k < s2.length && s1[k] == s2[k]) k++
                    s1.substring(0, k)
                }
            },
            "commonpath" to PyBuiltin("commonpath") { args, _ ->
                val paths = (args.firstOrNull() as? Iterable<*>)?.map { it?.toString() ?: "" } ?: emptyList()
                if (paths.isEmpty()) throw PyInterpreterException("ValueError: commonpath() arg is an empty sequence", 0, "ValueError")
                val abs = paths[0].startsWith("/")
                if (paths.any { it.startsWith("/") != abs }) throw PyInterpreterException("ValueError: Can't mix absolute and relative paths", 0, "ValueError")
                val splitList = paths.map { it.split('/').filter { c -> c.isNotEmpty() && c != "." } }
                val comp = Comparator<List<String>> { a, b ->
                    val minLen = minOf(a.size, b.size)
                    for (idx in 0 until minLen) {
                        val c = a[idx].compareTo(b[idx])
                        if (c != 0) return@Comparator c
                    }
                    a.size.compareTo(b.size)
                }
                val s1 = splitList.minWith(comp)
                val s2 = splitList.maxWith(comp)
                var k = 0
                while (k < s1.size && k < s2.size && s1[k] == s2[k]) k++
                val prefix = if (abs) "/" else ""
                prefix + s1.take(k).joinToString("/")
            }
        ))
    }

    private fun createNtPathModule(): PyModule {
        return PyModule("ntpath", linkedMapOf(
            "sep" to "\\",
            "splitext" to PyBuiltin("splitext") { args, _ ->
                val p = args.firstOrNull()?.toString() ?: ""
                val sepIdx = maxOf(p.lastIndexOf('\\'), p.lastIndexOf('/'))
                val dotIdx = p.lastIndexOf('.')
                if (dotIdx > sepIdx && dotIdx > sepIdx + 1) PyTuple(listOf(p.substring(0, dotIdx), p.substring(dotIdx)))
                else PyTuple(listOf(p, ""))
            },
            "basename" to PyBuiltin("basename") { args, _ ->
                val p = args.firstOrNull()?.toString() ?: ""
                val i = maxOf(p.lastIndexOf('\\'), p.lastIndexOf('/'))
                if (i == -1) p else p.substring(i + 1)
            },
            "join" to PyBuiltin("join") { args, _ ->
                args.map { it?.toString() ?: "" }.filter { it.isNotEmpty() }.joinToString("\\")
            }
        ))
    }

    // ── stat ─────────────────────────────────────────────────────────────────
    private fun createStatModule(): PyModule {
        val S_IFMT = 0b1111_0000_0000_0000L
        val S_IFDIR = 0x4000L
        val S_IFREG = 0x8000L
        val S_IFLNK = 0xA000L
        fun modeBit(mode: Long, bit: Long, ch: Char) = if ((mode and bit) != 0L) ch else '-'
        return PyModule("stat", linkedMapOf(
            "S_IFMT" to PyBuiltin("S_IFMT") { args, _ -> PythonStdlib.toLong(args[0]) and S_IFMT },
            "S_IMODE" to PyBuiltin("S_IMODE") { args, _ -> PythonStdlib.toLong(args[0]) and 0x0FFFL },
            "S_IFDIR" to S_IFDIR, "S_IFREG" to S_IFREG, "S_IFLNK" to S_IFLNK,
            "S_IRUSR" to 0x100L, "S_IWUSR" to 0x080L, "S_IXUSR" to 0x040L,
            "S_IRGRP" to 0x020L, "S_IWGRP" to 0x010L, "S_IXGRP" to 0x008L,
            "S_IROTH" to 0x004L, "S_IWOTH" to 0x002L, "S_IXOTH" to 0x001L,
            "S_ISDIR" to PyBuiltin("S_ISDIR") { args, _ -> (PythonStdlib.toLong(args[0]) and S_IFMT) == S_IFDIR },
            "S_ISREG" to PyBuiltin("S_ISREG") { args, _ -> (PythonStdlib.toLong(args[0]) and S_IFMT) == S_IFREG },
            "S_ISLNK" to PyBuiltin("S_ISLNK") { args, _ -> (PythonStdlib.toLong(args[0]) and S_IFMT) == S_IFLNK },
            "filemode" to PyBuiltin("filemode") { args, _ ->
                val m = PythonStdlib.toLong(args[0])
                val ftype = when (m and S_IFMT) { S_IFDIR -> 'd'; S_IFLNK -> 'l'; S_IFREG -> '-'; else -> '?' }
                buildString {
                    append(ftype)
                    append(modeBit(m, 0x100L, 'r')); append(modeBit(m, 0x080L, 'w')); append(modeBit(m, 0x040L, 'x'))
                    append(modeBit(m, 0x020L, 'r')); append(modeBit(m, 0x010L, 'w')); append(modeBit(m, 0x008L, 'x'))
                    append(modeBit(m, 0x004L, 'r')); append(modeBit(m, 0x002L, 'w')); append(modeBit(m, 0x001L, 'x'))
                }
            }
        ))
    }
}
