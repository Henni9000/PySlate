package de.henni9000.runtime

import java.io.ByteArrayOutputStream
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Base64
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource
import java.io.StringReader

/**
 * Additional niche Python standard library modules:
 * html.entities, xml.sax.saxutils, xml.dom.minidom, getopt, contextvars, builtins,
 * __future__, ast (literal_eval), plistlib, tarfile, filecmp, sched, zoneinfo,
 * timeit, token, copyreg, turtle, and tkinter.
 */
object PythonNicheModules2 {

    fun createModule(name: String, workspaceDir: File?, interp: PythonInterpreter): PyModule? {
        return when (name.lowercase()) {
            "html.entities" -> createHtmlEntitiesModule()
            "xml.sax" -> PyModule("xml.sax", linkedMapOf("saxutils" to createSaxUtilsModule()))
            "xml.sax.saxutils" -> createSaxUtilsModule()
            "xml.dom" -> PyModule("xml.dom", linkedMapOf("minidom" to createMinidomModule()))
            "xml.dom.minidom" -> createMinidomModule()
            "getopt" -> createGetoptModule()
            "contextvars" -> createContextVarsModule()
            "builtins" -> createBuiltinsModule(interp)
            "__future__" -> createFutureModule()
            "ast" -> createAstModule(interp)
            "plistlib" -> createPlistlibModule()
            "tarfile" -> createTarfileModule(workspaceDir, interp.sandboxedExtensionMode)
            "filecmp" -> createFilecmpModule(workspaceDir, interp.sandboxedExtensionMode)
            "sched" -> createSchedModule(interp)
            "zoneinfo" -> createZoneinfoModule()
            "timeit" -> createTimeitModule(interp)
            "token" -> createTokenModule()
            "copyreg" -> createCopyregModule()
            "turtle" -> PythonTurtleModule.createModule(interp)
            "tkinter", "tkinter.ttk", "tkinter.constants", "tkinter.messagebox" ->
                PythonTkinterModule.createModule(name, interp)
            else -> null
        }
    }

    // ── html.entities ────────────────────────────────────────────────────────
    private fun createHtmlEntitiesModule(): PyModule {
        val name2cp = linkedMapOf<Any?, Any?>(
            "amp" to 38L, "lt" to 60L, "gt" to 62L, "quot" to 34L, "apos" to 39L,
            "nbsp" to 160L, "copy" to 169L, "reg" to 174L, "trade" to 8482L,
            "euro" to 8364L, "pound" to 163L, "yen" to 165L, "deg" to 176L,
            "mdash" to 8212L, "ndash" to 8211L, "hellip" to 8230L, "hearts" to 9829L,
            "lambda" to 955L, "alpha" to 945L, "beta" to 946L, "pi" to 960L
        )
        val cp2name = linkedMapOf<Any?, Any?>()
        name2cp.forEach { (k, v) -> cp2name[v] = k }
        val html5 = linkedMapOf<Any?, Any?>()
        name2cp.forEach { (k, v) ->
            val ch = (v as Long).toInt().toChar().toString()
            html5["$k;"] = ch
            html5["$k"] = ch
        }
        return PyModule("html.entities", linkedMapOf(
            "name2codepoint" to name2cp,
            "codepoint2name" to cp2name,
            "html5" to html5
        ))
    }

    // ── xml.sax.saxutils ─────────────────────────────────────────────────────
    private fun createSaxUtilsModule(): PyModule {
        fun esc(s: String, entities: Map<*, *>?): String {
            var res = s.replace("&", "&amp;").replace(">", "&gt;").replace("<", "&lt;")
            entities?.forEach { (k, v) -> res = res.replace(k.toString(), v.toString()) }
            return res
        }
        fun unesc(s: String, entities: Map<*, *>?): String {
            var res = s
            entities?.forEach { (k, v) -> res = res.replace(v.toString(), k.toString()) }
            return res.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        }
        return PyModule("xml.sax.saxutils", linkedMapOf(
            "escape" to PyBuiltin("escape") { args, kwargs ->
                esc(args.firstOrNull()?.toString() ?: "", (kwargs["entities"] ?: args.getOrNull(1)) as? Map<*, *>)
            },
            "unescape" to PyBuiltin("unescape") { args, kwargs ->
                unesc(args.firstOrNull()?.toString() ?: "", (kwargs["entities"] ?: args.getOrNull(1)) as? Map<*, *>)
            },
            "quoteattr" to PyBuiltin("quoteattr") { args, kwargs ->
                val raw = esc(args.firstOrNull()?.toString() ?: "", (kwargs["entities"] ?: args.getOrNull(1)) as? Map<*, *>)
                    .replace("\n", "&#10;").replace("\r", "&#13;").replace("\t", "&#9;")
                when {
                    "\"" in raw && "'" !in raw -> "'$raw'"
                    "\"" in raw -> "\"" + raw.replace("\"", "&quot;") + "\""
                    else -> "\"$raw\""
                }
            }
        ))
    }

    // ── xml.dom.minidom ──────────────────────────────────────────────────────
    private fun createMinidomModule(): PyModule {
        val nodeCls = PyClass("Node", emptyList(), linkedMapOf())
        fun wrapNode(node: org.w3c.dom.Node): PyInstance {
            val fields = linkedMapOf<String, Any?>(
                "nodeName" to node.nodeName,
                "nodeValue" to node.nodeValue,
                "tagName" to (node as? org.w3c.dom.Element)?.tagName,
                "getAttribute" to PyBuiltin("getAttribute") { args, _ ->
                    (node as? org.w3c.dom.Element)?.getAttribute(args.firstOrNull()?.toString() ?: "") ?: ""
                },
                "getElementsByTagName" to PyBuiltin("getElementsByTagName") { args, _ ->
                    val tag = args.firstOrNull()?.toString() ?: ""
                    val nl = when (node) {
                        is org.w3c.dom.Document -> node.getElementsByTagName(tag)
                        is org.w3c.dom.Element -> node.getElementsByTagName(tag)
                        else -> null
                    }
                    val out = mutableListOf<Any?>()
                    if (nl != null) for (i in 0 until nl.length) out.add(wrapNode(nl.item(i)))
                    out
                }
            )
            node.firstChild?.let { fields["firstChild"] = PyInstance(nodeCls, linkedMapOf("data" to it.nodeValue, "nodeValue" to it.nodeValue)) }
            if (node is org.w3c.dom.Document) {
                fields["documentElement"] = wrapNode(node.documentElement)
            }
            return PyInstance(nodeCls, fields)
        }
        return PyModule("xml.dom.minidom", linkedMapOf(
            "parseString" to PyBuiltin("parseString") { args, _ ->
                val raw = args.firstOrNull()?.toString() ?: ""
                val factory = DocumentBuilderFactory.newInstance().apply {
                    isExpandEntityReferences = false
                    runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                    runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                    runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                    runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
                    runCatching { setFeature("http://javax.xml.XMLConstants/feature/secure-processing", true) }
                }
                val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(raw)))
                wrapNode(doc)
            }
        ))
    }

    // ── getopt ───────────────────────────────────────────────────────────────
    private fun createGetoptModule(): PyModule {
        val errCls = PyClass("GetoptError", emptyList(), linkedMapOf(), builtinBases = listOf("Exception"))
        fun parseOpts(argv: List<String>, shortOpts: String, longOpts: List<String>): PyTuple {
            val opts = mutableListOf<Any?>()
            val rest = mutableListOf<Any?>()
            val shortNeedsArg = mutableSetOf<Char>()
            var si = 0
            while (si < shortOpts.length) {
                val c = shortOpts[si]
                if (si + 1 < shortOpts.length && shortOpts[si + 1] == ':') {
                    shortNeedsArg.add(c); si += 2
                } else si++
            }
            val longMap = longOpts.associate { l ->
                if (l.endsWith("=")) l.dropLast(1) to true else l to false
            }
            var i = 0
            while (i < argv.size) {
                val arg = argv[i]
                if (arg == "--") { rest.addAll(argv.subList(i + 1, argv.size)); break }
                if (arg.startsWith("--") && arg.length > 2) {
                    val eq = arg.indexOf('=')
                    val name = if (eq != -1) arg.substring(2, eq) else arg.substring(2)
                    val needsArg = longMap[name] ?: throw PyInterpreterException("GetoptError: option --$name not recognized", 0, "GetoptError")
                    val valStr = when {
                        eq != -1 && needsArg -> arg.substring(eq + 1)
                        eq != -1 -> throw PyInterpreterException("GetoptError: option --$name must not have an argument", 0, "GetoptError")
                        needsArg -> { i++; argv.getOrNull(i) ?: throw PyInterpreterException("GetoptError: option --$name requires argument", 0, "GetoptError") }
                        else -> ""
                    }
                    opts.add(PyTuple(listOf("--$name", valStr)))
                } else if (arg.startsWith("-") && arg.length > 1) {
                    var j = 1
                    while (j < arg.length) {
                        val c = arg[j]
                        if (c !in shortOpts.replace(":", "")) throw PyInterpreterException("GetoptError: option -$c not recognized", 0, "GetoptError")
                        if (c in shortNeedsArg) {
                            val valStr = if (j + 1 < arg.length) arg.substring(j + 1) else {
                                i++; argv.getOrNull(i) ?: throw PyInterpreterException("GetoptError: option -$c requires argument", 0, "GetoptError")
                            }
                            opts.add(PyTuple(listOf("-$c", valStr)))
                            break
                        } else {
                            opts.add(PyTuple(listOf("-$c", "")))
                        }
                        j++
                    }
                } else {
                    rest.addAll(argv.subList(i, argv.size))
                    break
                }
                i++
            }
            return PyTuple(listOf(opts, rest))
        }
        return PyModule("getopt", linkedMapOf(
            "GetoptError" to errCls,
            "getopt" to PyBuiltin("getopt") { args, _ ->
                val argv = (args.getOrNull(0) as? Iterable<*>)?.map { it?.toString() ?: "" } ?: emptyList()
                val shortOpts = args.getOrNull(1)?.toString() ?: ""
                val longOpts = (args.getOrNull(2) as? Iterable<*>)?.map { it?.toString() ?: "" } ?: emptyList()
                parseOpts(argv, shortOpts, longOpts)
            },
            "gnu_getopt" to PyBuiltin("gnu_getopt") { args, _ ->
                val argv = (args.getOrNull(0) as? Iterable<*>)?.map { it?.toString() ?: "" } ?: emptyList()
                val shortOpts = args.getOrNull(1)?.toString() ?: ""
                val longOpts = (args.getOrNull(2) as? Iterable<*>)?.map { it?.toString() ?: "" } ?: emptyList()
                parseOpts(argv, shortOpts, longOpts)
            }
        ))
    }

    // ── contextvars ──────────────────────────────────────────────────────────
    private fun createContextVarsModule(): PyModule {
        val cvCls = PyClass("ContextVar", emptyList(), linkedMapOf())
        val tokCls = PyClass("Token", emptyList(), linkedMapOf())
        cvCls.members["__call_override__"] = PyBuiltin("ContextVar") { args, kwargs ->
            val name = args.firstOrNull()?.toString() ?: ""
            val hasDefault = kwargs.containsKey("default") || args.size >= 2
            val defaultVal = if (kwargs.containsKey("default")) kwargs["default"] else args.getOrNull(1)
            val missing = Any()
            var current: Any? = if (hasDefault) defaultVal else missing
            PyInstance(cvCls, linkedMapOf(
                "name" to name,
                "get" to PyBuiltin("get") { gArgs, _ ->
                    if (current === missing) {
                        if (gArgs.isNotEmpty()) gArgs[0]
                        else throw PyInterpreterException("LookupError: <ContextVar name='$name'>", 0, "LookupError")
                    } else current
                },
                "set" to PyBuiltin("set") { sArgs, _ ->
                    val old = current
                    current = sArgs.firstOrNull()
                    PyInstance(tokCls, linkedMapOf(
                        "old_value" to if (old === missing) "MISSING" else old,
                        "_restore" to PyBuiltin("_restore") { _, _ -> current = old; null }
                    ))
                },
                "reset" to PyBuiltin("reset") { rArgs, _ ->
                    val tok = rArgs.firstOrNull() as? PyInstance
                    (tok?.fields?.get("_restore") as? PyBuiltin)?.invoke(emptyList(), emptyMap())
                    null
                }
            ))
        }
        return PyModule("contextvars", linkedMapOf(
            "ContextVar" to cvCls,
            "Token" to tokCls
        ))
    }

    // ── builtins ─────────────────────────────────────────────────────────────
    private fun createBuiltinsModule(interp: PythonInterpreter): PyModule {
        val members = linkedMapOf<String, Any?>("__name__" to "builtins")
        interp.globals.forEach { (k, v) -> if (k != "__name__") members[k] = v }
        return PyModule("builtins", members)
    }

    // ── __future__ ───────────────────────────────────────────────────────────
    private fun createFutureModule(): PyModule = PyModule("__future__", linkedMapOf(
        "annotations" to true, "division" to true, "print_function" to true,
        "unicode_literals" to true, "absolute_import" to true,
        "with_statement" to true, "generators" to true
    ))

    // ── ast ──────────────────────────────────────────────────────────────────
    private fun createAstModule(@Suppress("UNUSED_PARAMETER") interp: PythonInterpreter): PyModule {
        fun parseLiteral(raw: String): Any? {
            val tokens = PyLexer.tokenize(raw, 1)
            var idx = 0
            fun peek(): PyToken? = tokens.getOrNull(idx)
            fun next(): PyToken = tokens.getOrNull(idx++)
                ?: throw PyInterpreterException("ValueError: malformed node or string", 0, "ValueError")
            var depth = 0
            fun parseExpr(): Any? {
                if (++depth > 128) {
                    depth--
                    throw PyInterpreterException("RecursionError: maximum literal_eval nesting depth exceeded", 0, "RecursionError")
                }
                try {
                val tok = peek() ?: throw PyInterpreterException("ValueError: malformed node or string", 0, "ValueError")
                if (tok.type == PyTokenType.SYMBOL && (tok.text == "-" || tok.text == "+")) {
                    val op = next().text
                    val v = parseExpr()
                    return when (v) {
                        is Long -> if (op == "-") -v else v
                        is Double -> if (op == "-") -v else v
                        is PyComplex -> if (op == "-") PyComplex(-v.real, -v.imag) else v
                        else -> throw PyInterpreterException("ValueError: malformed node or string", 0, "ValueError")
                    }
                }
                val base: Any? = when (tok.type) {
                    PyTokenType.STRING -> { next(); tok.text }
                    PyTokenType.BYTES -> { next(); PyBytes(tok.text.toByteArray(Charsets.ISO_8859_1)) }
                    PyTokenType.NUMBER -> {
                        next()
                        val cleaned = tok.text.replace("_", "")
                        when {
                            cleaned.endsWith("j") || cleaned.endsWith("J") ->
                                PyComplex(0.0, cleaned.dropLast(1).toDouble())
                            cleaned.startsWith("0x", true) -> cleaned.substring(2).toLong(16)
                            cleaned.startsWith("0o", true) -> cleaned.substring(2).toLong(8)
                            cleaned.startsWith("0b", true) -> cleaned.substring(2).toLong(2)
                            cleaned.contains(".") || cleaned.contains("e", true) -> cleaned.toDouble()
                            else -> cleaned.toLongOrNull() ?: java.math.BigInteger(cleaned)
                        }
                    }
                    PyTokenType.IDENT -> when (next().text) {
                        "True" -> true
                        "False" -> false
                        "None" -> null
                        else -> throw PyInterpreterException("ValueError: malformed node or string", 0, "ValueError")
                    }
                    PyTokenType.SYMBOL -> when (next().text) {
                        "[" -> {
                            val list = mutableListOf<Any?>()
                            while (peek()?.let { !(it.type == PyTokenType.SYMBOL && it.text == "]") } == true) {
                                list.add(parseExpr())
                                if (peek()?.let { it.type == PyTokenType.SYMBOL && it.text == "," } == true) next()
                            }
                            if (next().text != "]") throw PyInterpreterException("ValueError: malformed node or string", 0, "ValueError")
                            list
                        }
                        "(" -> {
                            val items = mutableListOf<Any?>()
                            var hasComma = false
                            while (peek()?.let { !(it.type == PyTokenType.SYMBOL && it.text == ")") } == true) {
                                items.add(parseExpr())
                                if (peek()?.let { it.type == PyTokenType.SYMBOL && it.text == "," } == true) {
                                    hasComma = true; next()
                                }
                            }
                            if (next().text != ")") throw PyInterpreterException("ValueError: malformed node or string", 0, "ValueError")
                            if (items.size == 1 && !hasComma) items[0] else PyTuple(items)
                        }
                        "{" -> {
                            if (peek()?.let { it.type == PyTokenType.SYMBOL && it.text == "}" } == true) {
                                next(); return linkedMapOf<Any?, Any?>()
                            }
                            val first = parseExpr()
                            if (peek()?.let { it.type == PyTokenType.SYMBOL && it.text == ":" } == true) {
                                next()
                                val map = linkedMapOf<Any?, Any?>()
                                map[first] = parseExpr()
                                while (peek()?.let { it.type == PyTokenType.SYMBOL && it.text == "," } == true) {
                                    next()
                                    if (peek()?.let { it.type == PyTokenType.SYMBOL && it.text == "}" } == true) break
                                    val k = parseExpr()
                                    if (next().text != ":") throw PyInterpreterException("ValueError: malformed node or string", 0, "ValueError")
                                    map[k] = parseExpr()
                                }
                                if (next().text != "}") throw PyInterpreterException("ValueError: malformed node or string", 0, "ValueError")
                                map
                            } else {
                                val set = linkedSetOf<Any?>(first)
                                while (peek()?.let { it.type == PyTokenType.SYMBOL && it.text == "," } == true) {
                                    next()
                                    if (peek()?.let { it.type == PyTokenType.SYMBOL && it.text == "}" } == true) break
                                    set.add(parseExpr())
                                }
                                if (next().text != "}") throw PyInterpreterException("ValueError: malformed node or string", 0, "ValueError")
                                PySet(set)
                            }
                        }
                        else -> throw PyInterpreterException("ValueError: malformed node or string", 0, "ValueError")
                    }
                    else -> throw PyInterpreterException("ValueError: malformed node or string", 0, "ValueError")
                }
                return base
                } finally {
                    depth--
                }
            }
            val result = parseExpr()
            if (idx != tokens.size) {
                throw PyInterpreterException("ValueError: malformed node or string", 0, "ValueError")
            }
            return result
        }
        return PyModule("ast", linkedMapOf(
            "literal_eval" to PyBuiltin("literal_eval") { args, _ ->
                val raw = args.firstOrNull()?.toString()?.trim()
                    ?: throw PyInterpreterException("ValueError: malformed node or string", 0, "ValueError")
                parseLiteral(raw)
            }
        ))
    }

    // ── plistlib ─────────────────────────────────────────────────────────────
    private fun createPlistlibModule(): PyModule {
        fun escapeXml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        fun writeVal(
            v: Any?,
            sb: StringBuilder,
            indent: Int,
            seen: java.util.IdentityHashMap<Any, Boolean> = java.util.IdentityHashMap()
        ) {
            if (indent > 128) {
                throw PyInterpreterException("RecursionError: maximum plistlib nesting depth exceeded", 0, "RecursionError")
            }
            val pad = "\t".repeat(indent)
            when (v) {
                is Boolean -> sb.append("$pad<${if (v) "true" else "false"}/>\n")
                is Long, is Int -> sb.append("$pad<integer>$v</integer>\n")
                is Double, is Float -> sb.append("$pad<real>$v</real>\n")
                is String -> sb.append("$pad<string>${escapeXml(v)}</string>\n")
                is PyBytes -> sb.append("$pad<data>${Base64.getEncoder().encodeToString(v.bytes)}</data>\n")
                is List<*> -> {
                    if (seen.put(v, true) != null) {
                        throw PyInterpreterException("ValueError: Circular reference detected", 0, "ValueError")
                    }
                    try {
                        sb.append("$pad<array>\n")
                        v.forEach { writeVal(it, sb, indent + 1, seen) }
                        sb.append("$pad</array>\n")
                    } finally {
                        seen.remove(v)
                    }
                }
                is Map<*, *> -> {
                    if (seen.put(v, true) != null) {
                        throw PyInterpreterException("ValueError: Circular reference detected", 0, "ValueError")
                    }
                    try {
                        sb.append("$pad<dict>\n")
                        v.forEach { (k, mv) ->
                            sb.append("${pad}\t<key>${escapeXml(k.toString())}</key>\n")
                            writeVal(mv, sb, indent + 1, seen)
                        }
                        sb.append("$pad</dict>\n")
                    } finally {
                        seen.remove(v)
                    }
                }
            }
        }
        fun parseNode(el: org.w3c.dom.Element, depth: Int = 0): Any? {
            if (depth > 128) {
                throw PyInterpreterException("RecursionError: maximum plistlib nesting depth exceeded", 0, "RecursionError")
            }
            return when (el.tagName) {
                "true" -> true
                "false" -> false
                "integer" -> el.textContent.trim().toLong()
                "real" -> el.textContent.trim().toDouble()
                "string" -> el.textContent
                "data" -> PyBytes(Base64.getDecoder().decode(el.textContent.filter { !it.isWhitespace() }))
                "array" -> {
                    val out = mutableListOf<Any?>()
                    val nl = el.childNodes
                    for (i in 0 until nl.length) {
                        val c = nl.item(i)
                        if (c is org.w3c.dom.Element) out.add(parseNode(c, depth + 1))
                    }
                    out
                }
                "dict" -> {
                    val map = linkedMapOf<Any?, Any?>()
                    var lastKey: String? = null
                    val nl = el.childNodes
                    for (i in 0 until nl.length) {
                        val c = nl.item(i)
                        if (c is org.w3c.dom.Element) {
                            if (c.tagName == "key") lastKey = c.textContent
                            else if (lastKey != null) { map[lastKey] = parseNode(c, depth + 1); lastKey = null }
                        }
                    }
                    map
                }
                else -> el.textContent
            }
        }
        return PyModule("plistlib", linkedMapOf(
            "FMT_XML" to 1L,
            "dumps" to PyBuiltin("dumps") { args, _ ->
                val sb = StringBuilder()
                sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                sb.append("<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n")
                sb.append("<plist version=\"1.0\">\n")
                writeVal(args.firstOrNull(), sb, 0)
                sb.append("</plist>\n")
                PyBytes(sb.toString().toByteArray(Charsets.UTF_8))
            },
            "loads" to PyBuiltin("loads") { args, _ ->
                val raw = (args.firstOrNull() as? PyBytes)?.bytes?.toString(Charsets.UTF_8)
                    ?: args.firstOrNull()?.toString() ?: ""
                if (Regex("""<!\s*ENTITY\b""", RegexOption.IGNORE_CASE).containsMatchIn(raw)) {
                    throw PyInterpreterException("ValueError: XML ENTITY declarations are not allowed in plistlib", 0, "ValueError")
                }
                val factory = DocumentBuilderFactory.newInstance().apply {
                    isExpandEntityReferences = false
                    runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                    runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                    runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
                    runCatching { setFeature("http://javax.xml.XMLConstants/feature/secure-processing", true) }
                }
                val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(raw)))
                val nl = doc.documentElement.childNodes
                for (i in 0 until nl.length) {
                    val c = nl.item(i)
                    if (c is org.w3c.dom.Element) return@PyBuiltin parseNode(c)
                }
                null
            }
        ))
    }

    // ── tarfile (POSIX ustar pure Kotlin) ────────────────────────────────────
    private fun createTarfileModule(workspaceDir: File?, sandboxed: Boolean): PyModule {
        val tarCls = PyClass("TarFile", emptyList(), linkedMapOf())
        val infoCls = PyClass("TarInfo", emptyList(), linkedMapOf())
        infoCls.members["__call_override__"] = PyBuiltin("TarInfo") { args, _ ->
            PyInstance(infoCls, linkedMapOf("name" to (args.firstOrNull()?.toString() ?: ""), "size" to 0L))
        }
        fun buildTarBytes(entries: List<Pair<String, ByteArray>>): ByteArray {
            val out = ByteArrayOutputStream()
            for ((name, data) in entries) {
                val hdr = ByteArray(512)
                name.toByteArray(Charsets.UTF_8).copyInto(hdr, 0, 0, minOf(100, name.toByteArray(Charsets.UTF_8).size))
                "0000644\u0000".toByteArray(Charsets.US_ASCII).copyInto(hdr, 100)
                "0000000\u0000".toByteArray(Charsets.US_ASCII).copyInto(hdr, 108)
                "0000000\u0000".toByteArray(Charsets.US_ASCII).copyInto(hdr, 116)
                "%011o\u0000".format(Locale.ROOT, data.size).toByteArray(Charsets.US_ASCII).copyInto(hdr, 124)
                "00000000000\u0000".toByteArray(Charsets.US_ASCII).copyInto(hdr, 136)
                "        ".toByteArray(Charsets.US_ASCII).copyInto(hdr, 148)
                hdr[156] = '0'.code.toByte()
                "ustar\u000000".toByteArray(Charsets.US_ASCII).copyInto(hdr, 257)
                var sum = 0
                for (b in hdr) sum += b.toInt() and 0xFF
                "%06o\u0000 ".format(Locale.ROOT, sum).toByteArray(Charsets.US_ASCII).copyInto(hdr, 148)
                out.write(hdr)
                out.write(data)
                val pad = (512 - (data.size % 512)) % 512
                if (pad > 0) out.write(ByteArray(pad))
            }
            out.write(ByteArray(1024))
            return out.toByteArray()
        }
        fun parseTarBytes(bytes: ByteArray): LinkedHashMap<String, ByteArray> {
            val map = linkedMapOf<String, ByteArray>()
            val maxEntries = 2_000
            val maxTotalBytes = 32L * 1024L * 1024L
            var totalBytes = 0L
            var pos = 0L
            val limit = bytes.size.toLong()
            while (pos + 512L <= limit) {
                val pInt = pos.toInt()
                val name = bytes.copyOfRange(pInt, pInt + 100).takeWhile { it.toInt() != 0 }.toByteArray().toString(Charsets.UTF_8)
                if (name.isEmpty()) break
                if (map.size >= maxEntries) {
                    throw PyInterpreterException("MemoryError: tar archive exceeds $maxEntries entries", 0, "MemoryError")
                }
                val sizeStr = bytes.copyOfRange(pInt + 124, pInt + 136)
                    .takeWhile { it.toInt() != 0 && it.toInt() != 32 }
                    .toByteArray()
                    .toString(Charsets.US_ASCII)
                    .trim()
                val size = sizeStr.toLongOrNull(8) ?: 0L
                if (size < 0L || size > maxTotalBytes) {
                    throw PyInterpreterException("ValueError: invalid tar entry size", 0, "ValueError")
                }
                pos += 512L
                val remaining = limit - pos
                if (size > remaining) {
                    break
                }
                totalBytes += size
                if (totalBytes > maxTotalBytes) {
                    throw PyInterpreterException("MemoryError: tar archive exceeds 32 MB safety limit", 0, "MemoryError")
                }
                map[name] = bytes.copyOfRange(pos.toInt(), (pos + size).toInt())
                val pad = (512L - (size % 512L)) % 512L
                pos += size + pad
            }
            return map
        }
        return PyModule("tarfile", linkedMapOf(
            "TarInfo" to infoCls,
            "open" to PyBuiltin("open") { _, kwargs ->
                val mode = kwargs["mode"]?.toString() ?: "r"
                val fileObj = kwargs["fileobj"] as? PyInstance
                val entries = if (mode.startsWith("w")) linkedMapOf<String, ByteArray>() else {
                    val getVal = fileObj?.fields?.get("getvalue") as? PyBuiltin
                    val raw = getVal?.invoke(emptyList(), emptyMap())
                    val bytes = (raw as? PyBytes)?.bytes ?: ByteArray(0)
                    parseTarBytes(bytes)
                }
                val inst = PyInstance(tarCls)
                inst.fields.putAll(mapOf(
                    "addfile" to PyBuiltin("addfile") { aArgs, _ ->
                        val info = aArgs.getOrNull(0) as? PyInstance
                        val fName = info?.fields?.get("name")?.toString() ?: "file"
                        val fObj = aArgs.getOrNull(1) as? PyInstance
                        val readFn = fObj?.fields?.get("read") as? PyBuiltin
                        val raw = readFn?.invoke(emptyList(), emptyMap())
                        val bytes = (raw as? PyBytes)?.bytes ?: raw?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                        entries[fName] = bytes
                        null
                    },
                    "getnames" to PyBuiltin("getnames") { _, _ -> entries.keys.toMutableList<Any?>() },
                    "extractfile" to PyBuiltin("extractfile") { eArgs, _ ->
                        val name = eArgs.firstOrNull()?.toString() ?: ""
                        val data = entries[name] ?: return@PyBuiltin null
                        PyInstance(PyClass("ExFileObject", emptyList(), linkedMapOf()), linkedMapOf(
                            "read" to PyBuiltin("read") { _, _ -> PyBytes(data) }
                        ))
                    },
                    "close" to PyBuiltin("close") { _, _ ->
                        if (mode.startsWith("w") && fileObj != null) {
                            val tarBytes = buildTarBytes(entries.entries.map { it.key to it.value })
                            val writeFn = fileObj.fields["write"] as? PyBuiltin
                            writeFn?.invoke(listOf(PyBytes(tarBytes)), emptyMap())
                        }
                        null
                    },
                    "__enter__" to PyBuiltin("__enter__") { _, _ -> inst },
                    "__exit__" to PyBuiltin("__exit__") { _, _ ->
                        (inst.fields["close"] as? PyBuiltin)?.invoke(emptyList(), emptyMap())
                        false
                    }
                ))
                inst
            }
        ))
    }

    // ── filecmp ──────────────────────────────────────────────────────────────
    private fun createFilecmpModule(workspaceDir: File?, sandboxed: Boolean): PyModule = PyModule("filecmp", linkedMapOf(
        "cmp" to PyBuiltin("cmp") { args, _ ->
            val f1 = PythonStdlib.resolveFile(workspaceDir, args[0].toString(), sandboxed)
            val f2 = PythonStdlib.resolveFile(workspaceDir, args[1].toString(), sandboxed)
            if (!f1.exists() || !f2.exists() || !f1.isFile || !f2.isFile) return@PyBuiltin false
            if (f1.length() != f2.length()) return@PyBuiltin false
            val buf1 = ByteArray(8192)
            val buf2 = ByteArray(8192)
            f1.inputStream().use { s1 ->
                f2.inputStream().use { s2 ->
                    while (true) {
                        val n1 = s1.read(buf1)
                        val n2 = s2.read(buf2)
                        if (n1 != n2) return@PyBuiltin false
                        if (n1 <= 0) return@PyBuiltin true
                        for (i in 0 until n1) {
                            if (buf1[i] != buf2[i]) return@PyBuiltin false
                        }
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE")
            true
        }
    ))

    // ── sched ────────────────────────────────────────────────────────────────
    private fun createSchedModule(interp: PythonInterpreter): PyModule {
        val schedCls = PyClass("scheduler", emptyList(), linkedMapOf())
        data class Ev(val time: Double, val prio: Long, val seq: Long, val action: Any?, val args: List<Any?>, val kwargs: Map<String, Any?>)
        schedCls.members["__call_override__"] = PyBuiltin("scheduler") { _, _ ->
            val queue = mutableListOf<Ev>()
            var seq = 0L
            PyInstance(schedCls, linkedMapOf(
                "enterabs" to PyBuiltin("enterabs") { args, _ ->
                    val t = PythonStdlib.toDouble(args[0])
                    val p = PythonStdlib.toLong(args[1])
                    val action = args[2]
                    val argTuple = (args.getOrNull(3) as? List<*>) ?: emptyList<Any?>()
                    val kw = (args.getOrNull(4) as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()
                    val ev = Ev(t, p, seq++, action, argTuple, kw)
                    queue.add(ev)
                    ev
                },
                "enter" to PyBuiltin("enter") { args, _ ->
                    val delay = PythonStdlib.toDouble(args[0])
                    val p = PythonStdlib.toLong(args[1])
                    val action = args[2]
                    val argTuple = (args.getOrNull(3) as? List<*>) ?: emptyList<Any?>()
                    val kw = (args.getOrNull(4) as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()
                    val ev = Ev(delay, p, seq++, action, argTuple, kw)
                    queue.add(ev)
                    ev
                },
                "empty" to PyBuiltin("empty") { _, _ -> queue.isEmpty() },
                "run" to PyBuiltin("run") { _, _ ->
                    queue.sortWith(compareBy<Ev> { it.time }.thenBy { it.prio }.thenBy { it.seq })
                    val snapshot = queue.toList()
                    queue.clear()
                    for (ev in snapshot) {
                        interp.callCallable(ev.action, ev.args, ev.kwargs, 0)
                    }
                    null
                }
            ))
        }
        return PyModule("sched", linkedMapOf("scheduler" to schedCls))
    }

    // ── zoneinfo ─────────────────────────────────────────────────────────────
    private fun createZoneinfoModule(): PyModule {
        val ziCls = PyClass("ZoneInfo", emptyList(), linkedMapOf())
        ziCls.members["__call_override__"] = PyBuiltin("ZoneInfo") { args, _ ->
            val key = args.firstOrNull()?.toString() ?: throw PyInterpreterException("ZoneInfoNotFoundError: empty key", 0, "ValueError")
            val zoneId = runCatching { ZoneId.of(key) }.getOrElse {
                throw PyInterpreterException("ZoneInfoNotFoundError: No time zone found with key $key", 0, "KeyError")
            }
            PyInstance(ziCls, linkedMapOf(
                "key" to zoneId.id,
                "__str__" to PyBuiltin("__str__") { _, _ -> zoneId.id },
                "__repr__" to PyBuiltin("__repr__") { _, _ -> "zoneinfo.ZoneInfo(key='${zoneId.id}')" }
            ))
        }
        return PyModule("zoneinfo", linkedMapOf(
            "ZoneInfo" to ziCls,
            "available_timezones" to PyBuiltin("available_timezones") { _, _ ->
                PySet(LinkedHashSet<Any?>(ZoneId.getAvailableZoneIds()))
            }
        ))
    }

    // ── timeit ───────────────────────────────────────────────────────────────
    private fun createTimeitModule(interp: PythonInterpreter): PyModule = PyModule("timeit", linkedMapOf(
        "default_timer" to PyBuiltin("default_timer") { _, _ -> System.nanoTime() / 1_000_000_000.0 },
        "timeit" to PyBuiltin("timeit") { args, kwargs ->
            val stmt = kwargs["stmt"] ?: args.getOrNull(0)
            val num = (kwargs["number"] ?: args.getOrNull(3))?.let { PythonStdlib.toLong(it) } ?: 10L
            val t0 = System.nanoTime()
            repeat(num.coerceAtMost(10_000L).toInt()) {
                when (stmt) {
                    is String -> interp.execBlock(PyParser.parse(stmt), interp.activeScope, "<timeit>", "")
                    else -> interp.callCallable(stmt, emptyList(), emptyMap(), 0)
                }
            }
            (System.nanoTime() - t0) / 1_000_000_000.0
        }
    ))

    // ── token ────────────────────────────────────────────────────────────────
    private fun createTokenModule(): PyModule {
        val tokNames = linkedMapOf<Any?, Any?>(
            0L to "ENDMARKER", 1L to "NAME", 2L to "NUMBER", 3L to "STRING",
            4L to "NEWLINE", 5L to "INDENT", 6L to "DEDENT", 54L to "OP", 62L to "COMMENT"
        )
        return PyModule("token", linkedMapOf(
            "ENDMARKER" to 0L, "NAME" to 1L, "NUMBER" to 2L, "STRING" to 3L,
            "NEWLINE" to 4L, "INDENT" to 5L, "DEDENT" to 6L, "OP" to 54L,
            "COMMENT" to 62L, "tok_name" to tokNames
        ))
    }

    // ── copyreg ──────────────────────────────────────────────────────────────
    private fun createCopyregModule(): PyModule = PyModule("copyreg", linkedMapOf(
        "dispatch_table" to linkedMapOf<Any?, Any?>(),
        "pickle" to PyBuiltin("pickle") { _, _ -> null },
        "constructor" to PyBuiltin("constructor") { _, _ -> null }
    ))
}
