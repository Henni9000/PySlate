package de.henni9000.runtime

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.Inflater
import java.util.zip.ZipInputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object PythonExtraModules2 {

    private val secureRandom = SecureRandom()

    fun createModule(name: String, workspaceDir: File?, interp: PythonInterpreter): PyModule? {
        val lower = name.lowercase()
        return when (lower) {
            "html" -> PyModule("html", linkedMapOf(
                "escape" to PyBuiltin("escape") { args, _ ->
                    val s = args.firstOrNull()?.toString() ?: ""
                    s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
                },
                "unescape" to PyBuiltin("unescape") { args, _ ->
                    val s = args.firstOrNull()?.toString() ?: ""
                    s.replace("&quot;", "\"").replace("&gt;", ">").replace("&lt;", "<").replace("&amp;", "&")
                }
            ))

            "html.parser" -> {
                val parserCls = PyClass("HTMLParser", emptyList(), linkedMapOf(
                    "feed" to PyBuiltin("feed") { args, _ ->
                        val html = args.firstOrNull()?.toString() ?: ""
                        parseHtml(html)
                        null
                    },
                    "close" to PyBuiltin("close") { _, _ -> null },
                    "reset" to PyBuiltin("reset") { _, _ -> null }
                ))
                PyModule("html.parser", linkedMapOf("HTMLParser" to parserCls))
            }

            "http" -> {
                val statusCls = PyClass("HTTPStatus", emptyList(), linkedMapOf(
                    "OK" to 200L, "CREATED" to 201L, "BAD_REQUEST" to 400L,
                    "UNAUTHORIZED" to 401L, "FORBIDDEN" to 403L, "NOT_FOUND" to 404L,
                    "INTERNAL_SERVER_ERROR" to 500L
                ))
                PyModule("http", linkedMapOf("HTTPStatus" to statusCls))
            }

            "http.client" -> PyModule("http.client", linkedMapOf(
                "responses" to linkedMapOf<Any?, Any?>(
                    200L to "OK", 201L to "Created", 400L to "Bad Request",
                    401L to "Unauthorized", 403L to "Forbidden", 404L to "Not Found",
                    500L to "Internal Server Error"
                )
            ))

            "email", "email.utils" -> PyModule("email.utils", linkedMapOf(
                "formatdate" to PyBuiltin("formatdate") { _, _ ->
                    java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", java.util.Locale.US).apply {
                        timeZone = java.util.TimeZone.getTimeZone("GMT")
                    }.format(java.util.Date())
                },
                "parseaddr" to PyBuiltin("parseaddr") { args, _ ->
                    val addr = args.firstOrNull()?.toString() ?: ""
                    PyTuple(listOf("", addr))
                }
            ))

            "mimetypes" -> PyModule("mimetypes", linkedMapOf(
                "guess_type" to PyBuiltin("guess_type") { args, _ ->
                    val path = args.firstOrNull()?.toString() ?: ""
                    val ext = path.substringAfterLast('.', "").lowercase()
                    val mime = when (ext) {
                        "html", "htm" -> "text/html"
                        "txt", "py", "md" -> "text/plain"
                        "json" -> "application/json"
                        "png" -> "image/png"
                        "jpg", "jpeg" -> "image/jpeg"
                        "pdf" -> "application/pdf"
                        else -> "application/octet-stream"
                    }
                    PyTuple(listOf(mime, null))
                },
                "init" to PyBuiltin("init") { _, _ -> null }
            ))

            "fnmatch" -> PyModule("fnmatch", linkedMapOf(
                "fnmatch" to PyBuiltin("fnmatch") { args, _ ->
                    val nameStr = args.getOrNull(0)?.toString() ?: ""
                    val patStr = args.getOrNull(1)?.toString() ?: ""
                    val regex = patStr.replace(".", "\\.").replace("*", ".*").replace("?", ".")
                    Regex("^$regex$").matches(nameStr)
                },
                "fnmatchcase" to PyBuiltin("fnmatchcase") { args, _ ->
                    val nameStr = args.getOrNull(0)?.toString() ?: ""
                    val patStr = args.getOrNull(1)?.toString() ?: ""
                    val regex = patStr.replace(".", "\\.").replace("*", ".*").replace("?", ".")
                    Regex("^$regex$").matches(nameStr)
                },
                "filter" to PyBuiltin("filter") { args, _ ->
                    val names = PythonStdlib.toIterable(args.firstOrNull(), 0)
                    val patStr = args.getOrNull(1)?.toString() ?: ""
                    val regex = Regex("^" + patStr.replace(".", "\\.").replace("*", ".*").replace("?", ".") + "$")
                    names.filter { regex.matches(it.toString()) }.toMutableList()
                }
            ))

            "zlib" -> PyModule("zlib", linkedMapOf(
                "compress" to PyBuiltin("compress") { args, _ ->
                    val input = extractBytes(args.firstOrNull())
                    val deflater = Deflater()
                    deflater.setInput(input)
                    deflater.finish()
                    val baos = ByteArrayOutputStream()
                    val buf = ByteArray(1024)
                    while (!deflater.finished()) {
                        val count = deflater.deflate(buf)
                        baos.write(buf, 0, count)
                    }
                    deflater.end()
                    PyBytes(baos.toByteArray())
                },
                "decompress" to PyBuiltin("decompress") { args, _ ->
                    val input = extractBytes(args.firstOrNull())
                    val inflater = Inflater()
                    inflater.setInput(input)
                    val baos = ByteArrayOutputStream()
                    val buf = ByteArray(1024)
                    while (!inflater.finished() && inflater.remaining > 0) {
                        val count = inflater.inflate(buf)
                        if (count <= 0 && inflater.needsInput()) break
                        baos.write(buf, 0, count)
                    }
                    inflater.end()
                    PyBytes(baos.toByteArray())
                },
                "crc32" to PyBuiltin("crc32") { args, _ ->
                    val input = extractBytes(args.firstOrNull())
                    val crc = CRC32()
                    crc.update(input)
                    crc.value
                }
            ))

            "gzip" -> PyModule("gzip", linkedMapOf(
                "compress" to PyBuiltin("compress") { args, _ ->
                    val input = extractBytes(args.firstOrNull())
                    val baos = ByteArrayOutputStream()
                    GZIPOutputStream(baos).use { it.write(input) }
                    PyBytes(baos.toByteArray())
                },
                "decompress" to PyBuiltin("decompress") { args, _ ->
                    val input = extractBytes(args.firstOrNull())
                    val bais = ByteArrayInputStream(input)
                    val baos = ByteArrayOutputStream()
                    GZIPInputStream(bais).use { it.copyTo(baos) }
                    PyBytes(baos.toByteArray())
                }
            ))

            "zipfile" -> {
                val zipFileCls = PyClass("ZipFile", emptyList(), linkedMapOf())
                zipFileCls.members["__call_override__"] = PyBuiltin("ZipFile") { args, _ ->
                    val fileArg = args.firstOrNull()
                    val rawBytes = when (fileArg) {
                        is PyBytes -> fileArg.bytes
                        is String -> PythonStdlib.resolveFile(workspaceDir, fileArg, interp.sandboxedExtensionMode).readBytes()
                        else -> ByteArray(0)
                    }
                    val entries = mutableMapOf<String, ByteArray>()
                    ZipInputStream(ByteArrayInputStream(rawBytes)).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            if (!entry.isDirectory) {
                                entries[entry.name] = zis.readBytes()
                            }
                            entry = zis.nextEntry
                        }
                    }
                    PyInstance(zipFileCls, linkedMapOf(
                        "namelist" to PyBuiltin("namelist") { _, _ -> entries.keys.toMutableList() },
                        "read" to PyBuiltin("read") { rArgs, _ ->
                            val nameToRead = rArgs.firstOrNull()?.toString() ?: ""
                            PyBytes(entries[nameToRead] ?: ByteArray(0))
                        },
                        "close" to PyBuiltin("close") { _, _ -> null },
                        "__enter__" to PyBuiltin("__enter__") { _, _ -> this },
                        "__exit__" to PyBuiltin("__exit__") { _, _ -> null }
                    ))
                }
                PyModule("zipfile", linkedMapOf(
                    "ZipFile" to zipFileCls,
                    "is_zipfile" to PyBuiltin("is_zipfile") { args, _ ->
                        val f = PythonStdlib.resolveFile(workspaceDir, args.firstOrNull()?.toString() ?: "", interp.sandboxedExtensionMode)
                        f.exists() && f.length() >= 4 && f.inputStream().use {
                            val b = ByteArray(4)
                            it.read(b) == 4 && b[0] == 0x50.toByte() && b[1] == 0x4B.toByte()
                        }
                    }
                ))
            }

            "hmac" -> {
                val hmacCls = PyClass("HMAC", emptyList(), linkedMapOf())
                PyModule("hmac", linkedMapOf(
                    "new" to PyBuiltin("new") { args, kwargs ->
                        val key = extractBytes(args.getOrNull(0) ?: kwargs["key"])
                        val msg = extractBytes(args.getOrNull(1) ?: kwargs["msg"])
                        val digMod = (args.getOrNull(2) ?: kwargs["digestmod"] ?: "sha256").toString().lowercase().removePrefix("hashlib.")
                        val macAlg = when (digMod) {
                            "sha1" -> "HmacSHA1"
                            "md5" -> "HmacMD5"
                            "sha512" -> "HmacSHA512"
                            else -> "HmacSHA256"
                        }
                        val mac = Mac.getInstance(macAlg)
                        mac.init(SecretKeySpec(key, macAlg))
                        if (msg.isNotEmpty()) mac.update(msg)
                        val baos = ByteArrayOutputStream()
                        baos.write(msg)
                        PyInstance(hmacCls, linkedMapOf(
                            "update" to PyBuiltin("update") { uArgs, _ ->
                                if (uArgs.isNotEmpty()) baos.write(extractBytes(uArgs[0]))
                                null
                            },
                            "digest" to PyBuiltin("digest") { _, _ ->
                                val m = Mac.getInstance(macAlg).apply { init(SecretKeySpec(key, macAlg)) }
                                PyBytes(m.doFinal(baos.toByteArray()))
                            },
                            "hexdigest" to PyBuiltin("hexdigest") { _, _ ->
                                val m = Mac.getInstance(macAlg).apply { init(SecretKeySpec(key, macAlg)) }
                                m.doFinal(baos.toByteArray()).joinToString("") { "%02x".format(it) }
                            }
                        ))
                    }
                ))
            }

            "secrets" -> PyModule("secrets", linkedMapOf(
                "token_hex" to PyBuiltin("token_hex") { args, _ ->
                    val n = args.firstOrNull()?.let { PythonStdlib.toLong(it).toInt() } ?: 32
                    val bytes = ByteArray(n)
                    secureRandom.nextBytes(bytes)
                    bytes.joinToString("") { "%02x".format(it) }
                },
                "token_bytes" to PyBuiltin("token_bytes") { args, _ ->
                    val n = args.firstOrNull()?.let { PythonStdlib.toLong(it).toInt() } ?: 32
                    val bytes = ByteArray(n)
                    secureRandom.nextBytes(bytes)
                    PyBytes(bytes)
                },
                "token_urlsafe" to PyBuiltin("token_urlsafe") { args, _ ->
                    val n = args.firstOrNull()?.let { PythonStdlib.toLong(it).toInt() } ?: 32
                    val bytes = ByteArray(n)
                    secureRandom.nextBytes(bytes)
                    java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
                },
                "randbelow" to PyBuiltin("randbelow") { args, _ ->
                    val n = PythonStdlib.toLong(args.firstOrNull() ?: 1).coerceAtLeast(1)
                    secureRandom.nextInt(n.toInt()).toLong()
                },
                "choice" to PyBuiltin("choice") { args, _ ->
                    val seq = PythonStdlib.toIterable(args.firstOrNull(), 0).toList()
                    if (seq.isEmpty()) throw PyInterpreterException("IndexError: Cannot choose from empty sequence", 0, "IndexError")
                    seq[secureRandom.nextInt(seq.size)]
                }
            ))

            "unicodedata" -> PyModule("unicodedata", linkedMapOf(
                "category" to PyBuiltin("category") { args, _ ->
                    val ch = args.firstOrNull()?.toString()?.firstOrNull() ?: ' '
                    when (Character.getType(ch).toByte()) {
                        Character.UPPERCASE_LETTER -> "Lu"
                        Character.LOWERCASE_LETTER -> "Ll"
                        Character.DECIMAL_DIGIT_NUMBER -> "Nd"
                        Character.SPACE_SEPARATOR -> "Zs"
                        else -> "Lo"
                    }
                },
                "name" to PyBuiltin("name") { args, _ ->
                    val ch = args.firstOrNull()?.toString()?.firstOrNull() ?: ' '
                    Character.getName(ch.code) ?: "UNKNOWN"
                },
                "normalize" to PyBuiltin("normalize") { args, _ ->
                    val form = args.getOrNull(0)?.toString() ?: "NFC"
                    val text = args.getOrNull(1)?.toString() ?: ""
                    val jForm = when (form) {
                        "NFD" -> java.text.Normalizer.Form.NFD
                        "NFKD" -> java.text.Normalizer.Form.NFKD
                        "NFKC" -> java.text.Normalizer.Form.NFKC
                        else -> java.text.Normalizer.Form.NFC
                    }
                    java.text.Normalizer.normalize(text, jForm)
                }
            ))

            "locale" -> PyModule("locale", linkedMapOf(
                "getpreferredencoding" to PyBuiltin("getpreferredencoding") { _, _ -> "utf-8" },
                "setlocale" to PyBuiltin("setlocale") { _, _ -> "C" },
                "LC_ALL" to 0L
            ))

            "codecs" -> PyModule("codecs", linkedMapOf(
                "encode" to PyBuiltin("encode") { args, _ ->
                    val obj = args.firstOrNull()?.toString() ?: ""
                    val enc = args.getOrNull(1)?.toString() ?: "utf-8"
                    PyBytes(obj.toByteArray(charset(enc)))
                },
                "decode" to PyBuiltin("decode") { args, _ ->
                    val obj = extractBytes(args.firstOrNull())
                    val enc = args.getOrNull(1)?.toString() ?: "utf-8"
                    String(obj, charset(enc))
                }
            ))

            "numbers" -> PyModule("numbers", linkedMapOf(
                "Number" to PyClass("Number", emptyList(), linkedMapOf()),
                "Complex" to PyClass("Complex", emptyList(), linkedMapOf()),
                "Real" to PyClass("Real", emptyList(), linkedMapOf()),
                "Rational" to PyClass("Rational", emptyList(), linkedMapOf()),
                "Integral" to PyClass("Integral", emptyList(), linkedMapOf())
            ))

            "argparse" -> {
                val nsCls = PyClass("Namespace", emptyList(), linkedMapOf())
                val parserCls = PyClass("ArgumentParser", emptyList(), linkedMapOf())
                parserCls.members["__call_override__"] = PyBuiltin("ArgumentParser") { _, _ ->
                    val argsList = mutableListOf<String>()
                    val defaults = mutableMapOf<String, Any?>()
                    PyInstance(parserCls, linkedMapOf(
                        "add_argument" to PyBuiltin("add_argument") { aArgs, kwargs ->
                            val nameOpt = aArgs.firstOrNull()?.toString()?.removePrefix("--")?.removePrefix("-") ?: ""
                            val defaultVal = kwargs["default"]
                            if (nameOpt.isNotEmpty()) {
                                argsList.add(nameOpt)
                                defaults[nameOpt] = defaultVal
                            }
                            null
                        },
                        "parse_args" to PyBuiltin("parse_args") { pArgs, _ ->
                            val fields = linkedMapOf<String, Any?>()
                            fields.putAll(defaults)
                            PyInstance(nsCls, fields)
                        }
                    ))
                }
                PyModule("argparse", linkedMapOf("ArgumentParser" to parserCls, "Namespace" to nsCls))
            }

            "ipaddress" -> {
                val ipCls = PyClass("IPv4Address", emptyList(), linkedMapOf())
                PyModule("ipaddress", linkedMapOf(
                    "ip_address" to PyBuiltin("ip_address") { args, _ ->
                        val s = args.firstOrNull()?.toString() ?: "127.0.0.1"
                        PyInstance(ipCls, linkedMapOf(
                            "exploded" to s,
                            "compressed" to s,
                            "is_private" to (s.startsWith("192.168.") || s.startsWith("10.") || s.startsWith("172.")),
                            "is_loopback" to s.startsWith("127.")
                        ))
                    }
                ))
            }

            "pickle" -> PyModule("pickle", linkedMapOf(
                "dumps" to PyBuiltin("dumps") { args, _ ->
                    val jsonStr = PythonStdlib.formatPyStr(args.firstOrNull())
                    PyBytes(jsonStr.toByteArray(Charsets.UTF_8))
                },
                "loads" to PyBuiltin("loads") { args, _ ->
                    val b = extractBytes(args.firstOrNull())
                    String(b, Charsets.UTF_8)
                }
            ))

            "keyword" -> PyModule("keyword", linkedMapOf(
                "kwlist" to listOf("def", "class", "return", "if", "else", "elif", "for", "while", "import", "from", "as", "pass", "break", "continue", "in", "not", "and", "or", "is", "lambda", "yield", "with", "try", "except", "finally", "raise", "assert", "global", "nonlocal", "del", "async", "await", "match", "case"),
                "iskeyword" to PyBuiltin("iskeyword") { args, _ ->
                    val word = args.firstOrNull()?.toString() ?: ""
                    word in setOf("def", "class", "return", "if", "else", "elif", "for", "while", "import", "from", "as", "pass", "break", "continue", "in", "not", "and", "or", "is", "lambda", "yield", "with", "try", "except", "finally", "raise", "assert", "global", "nonlocal", "del", "async", "await", "match", "case")
                }
            ))

            "linecache" -> PyModule("linecache", linkedMapOf(
                "getline" to PyBuiltin("getline") { _, _ -> "" },
                "clearcache" to PyBuiltin("clearcache") { _, _ -> null },
                "checkcache" to PyBuiltin("checkcache") { _, _ -> null }
            ))

            "difflib" -> PyModule("difflib", linkedMapOf(
                "get_close_matches" to PyBuiltin("get_close_matches") { args, _ ->
                    val word = args.getOrNull(0)?.toString() ?: ""
                    val possibilities = PythonStdlib.toIterable(args.getOrNull(1), 0).map { it.toString() }
                    possibilities.filter { it.contains(word) || word.contains(it) }.take(3).toMutableList()
                }
            ))

            "xml", "xml.etree", "xml.etree.elementtree" -> {
                val elementCls = PyClass("Element", emptyList(), linkedMapOf())
                fun makeElement(tag: String, text: String = "", attrib: Map<String, Any?> = emptyMap()): PyInstance {
                    val children = mutableListOf<PyInstance>()
                    val attrMap = linkedMapOf<Any?, Any?>()
                    attrib.forEach { (k, v) -> attrMap[k] = v }
                    return PyInstance(elementCls, linkedMapOf(
                        "tag" to tag,
                        "text" to text,
                        "attrib" to attrMap,
                        "append" to PyBuiltin("append") { aArgs, _ ->
                            (aArgs.firstOrNull() as? PyInstance)?.let { children.add(it) }
                            null
                        },
                        "find" to PyBuiltin("find") { fArgs, _ ->
                            val childTag = fArgs.firstOrNull()?.toString() ?: ""
                            children.firstOrNull { it.fields["tag"] == childTag }
                        },
                        "findall" to PyBuiltin("findall") { fArgs, _ ->
                            val childTag = fArgs.firstOrNull()?.toString() ?: ""
                            children.filter { it.fields["tag"] == childTag }.toMutableList()
                        }
                    ))
                }
                elementCls.members["__call_override__"] = PyBuiltin("Element") { args, kwargs ->
                    makeElement(args.firstOrNull()?.toString() ?: "element", attrib = kwargs)
                }
                PyModule("xml.etree.ElementTree", linkedMapOf(
                    "Element" to elementCls,
                    "SubElement" to PyBuiltin("SubElement") { args, kwargs ->
                        val parent = args.getOrNull(0) as? PyInstance
                        val tag = args.getOrNull(1)?.toString() ?: "subelement"
                        val child = makeElement(tag, attrib = kwargs)
                        if (parent != null) {
                            (parent.fields["append"] as? PyBuiltin)?.let {
                                kotlinx.coroutines.runBlocking { it.invoke(listOf(child), emptyMap()) }
                            }
                        }
                        child
                    },
                    "fromstring" to PyBuiltin("fromstring") { args, _ ->
                        val xml = args.firstOrNull()?.toString() ?: ""
                        val tag = Regex("<([a-zA-Z0-9_:-]+)").find(xml)?.groupValues?.get(1) ?: "root"
                        val content = Regex(">([^<]*)<").find(xml)?.groupValues?.get(1) ?: ""
                        makeElement(tag, text = content)
                    },
                    "tostring" to PyBuiltin("tostring") { args, _ ->
                        val inst = args.firstOrNull() as? PyInstance
                        val tag = inst?.fields?.get("tag")?.toString() ?: "element"
                        val text = inst?.fields?.get("text")?.toString() ?: ""
                        "<$tag>$text</$tag>"
                    }
                ))
            }

            else -> null
        }
    }

    private fun extractBytes(v: Any?): ByteArray = when (v) {
        is PyBytes -> v.bytes
        is String -> v.toByteArray(Charsets.UTF_8)
        is Iterable<*> -> v.map { (PythonStdlib.toLong(it).toInt() and 0xFF).toByte() }.toByteArray()
        else -> ByteArray(0)
    }

    private fun parseHtml(html: String) {
        // minimal parser state drain
    }
}
