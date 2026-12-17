package de.henni9000.runtime

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.SecureRandom
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.Inflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object PythonExtraModules2 {

    private val secureRandom = SecureRandom()

    fun createModule(name: String, workspaceDir: File?, interp: PythonInterpreter): PyModule? {
        val lower = name.lowercase()
        return when (lower) {
            "html", "html.parser" -> {
                val parserCls = PyClass("HTMLParser", emptyList(), linkedMapOf(
                    "feed" to PyBuiltin("feed") { args, _ ->
                        val html = args.firstOrNull()?.toString() ?: ""
                        parseHtml(html)
                        null
                    },
                    "close" to PyBuiltin("close") { _, _ -> null },
                    "reset" to PyBuiltin("reset") { _, _ -> null }
                ))
                val parserMod = PyModule("html.parser", linkedMapOf("HTMLParser" to parserCls))
                val htmlMod = PyModule("html", linkedMapOf(
                    "parser" to parserMod,
                    "escape" to PyBuiltin("escape") { args, _ ->
                        val s = args.firstOrNull()?.toString() ?: ""
                        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
                    },
                    "unescape" to PyBuiltin("unescape") { args, _ ->
                        val s = args.firstOrNull()?.toString() ?: ""
                        s.replace("&quot;", "\"").replace("&gt;", ">").replace("&lt;", "<").replace("&amp;", "&")
                    }
                ))
                if (lower == "html.parser") parserMod else htmlMod
            }

            "http", "http.client" -> {
                val clientMod = PyModule("http.client", linkedMapOf(
                    "responses" to linkedMapOf<Any?, Any?>(
                        200L to "OK", 201L to "Created", 400L to "Bad Request",
                        401L to "Unauthorized", 403L to "Forbidden", 404L to "Not Found",
                        500L to "Internal Server Error"
                    )
                ))
                val statusCls = PyClass("HTTPStatus", emptyList(), linkedMapOf(
                    "OK" to 200L, "CREATED" to 201L, "BAD_REQUEST" to 400L,
                    "UNAUTHORIZED" to 401L, "FORBIDDEN" to 403L, "NOT_FOUND" to 404L,
                    "INTERNAL_SERVER_ERROR" to 500L
                ))
                val httpMod = PyModule("http", linkedMapOf("HTTPStatus" to statusCls, "client" to clientMod))
                if (lower == "http.client") clientMod else httpMod
            }

            "email", "email.utils" -> {
                val utilsMod = PyModule("email.utils", linkedMapOf(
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
                if (lower == "email.utils") utilsMod else PyModule("email", linkedMapOf("utils" to utilsMod))
            }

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
                val zipExtCls = PyClass("ZipExtFile", emptyList(), linkedMapOf())
                zipFileCls.members["__call_override__"] = PyBuiltin("ZipFile") { args, kwargs ->
                    val fileArg = args.firstOrNull()
                    val mode = (args.getOrNull(1) ?: kwargs["mode"] ?: "r").toString().lowercase()
                    val modeBase = mode.firstOrNull() ?: 'r'
                    val resolvedFile: File? = when (fileArg) {
                        is String -> PythonStdlib.resolveFile(workspaceDir, fileArg, interp.sandboxedExtensionMode)
                        else -> null
                    }
                    val entries = linkedMapOf<String, ByteArray>()
                    val initialBytes: ByteArray? = when {
                        fileArg is PyBytes -> fileArg.bytes
                        modeBase == 'r' -> {
                            val rf = resolvedFile
                                ?: throw PyInterpreterException("FileNotFoundError: No such file or directory: '$fileArg'", 0, "FileNotFoundError")
                            if (!rf.exists()) {
                                throw PyInterpreterException("FileNotFoundError: No such file or directory: '$fileArg'", 0, "FileNotFoundError")
                            }
                            rf.readBytes()
                        }
                        modeBase == 'x' -> {
                            if (resolvedFile != null && resolvedFile.exists()) {
                                throw PyInterpreterException("FileExistsError: File exists: '$fileArg'", 0, "FileExistsError")
                            }
                            null
                        }
                        modeBase == 'a' -> {
                            if (resolvedFile != null && resolvedFile.exists()) resolvedFile.readBytes() else null
                        }
                        else -> null
                    }
                    if (initialBytes != null && initialBytes.isNotEmpty()) {
                        ZipInputStream(ByteArrayInputStream(initialBytes)).use { zis ->
                            var entry = zis.nextEntry
                            while (entry != null) {
                                if (!entry.isDirectory) {
                                    entries[entry.name] = zis.readBytes()
                                }
                                entry = zis.nextEntry
                            }
                        }
                    }
                    var dirty = modeBase == 'w' || modeBase == 'x'
                    var closed = false
                    fun flushZip() {
                        if (!dirty || resolvedFile == null) return
                        resolvedFile.parentFile?.mkdirs()
                        ZipOutputStream(FileOutputStream(resolvedFile)).use { zos ->
                            for ((entryName, entryBytes) in entries) {
                                zos.putNextEntry(ZipEntry(entryName))
                                zos.write(entryBytes)
                                zos.closeEntry()
                            }
                        }
                        dirty = false
                    }
                    val zipInst = PyInstance(zipFileCls, linkedMapOf(
                        "namelist" to PyBuiltin("namelist") { _, _ -> entries.keys.toMutableList() },
                        "read" to PyBuiltin("read") { rArgs, _ ->
                            val nameToRead = rArgs.firstOrNull()?.toString() ?: ""
                            val bytes = entries[nameToRead]
                                ?: throw PyInterpreterException("KeyError: There is no item named '$nameToRead' in the archive", 0, "KeyError")
                            PyBytes(bytes)
                        },
                        "open" to PyBuiltin("open") { oArgs, _ ->
                            val nameToOpen = oArgs.firstOrNull()?.toString() ?: ""
                            val bytes = entries[nameToOpen]
                                ?: throw PyInterpreterException("KeyError: There is no item named '$nameToOpen' in the archive", 0, "KeyError")
                            val extInst = PyInstance(zipExtCls, linkedMapOf(
                                "read" to PyBuiltin("read") { _, _ -> PyBytes(bytes) },
                                "close" to PyBuiltin("close") { _, _ -> null },
                                "__exit__" to PyBuiltin("__exit__") { _, _ -> null }
                            ))
                            extInst.fields["__enter__"] = PyBuiltin("__enter__") { _, _ -> extInst }
                            extInst
                        },
                        "writestr" to PyBuiltin("writestr") { wArgs, wKwargs ->
                            val arcname = (wArgs.getOrNull(0) ?: wKwargs["zinfo_or_arcname"])?.toString()
                                ?: throw PyInterpreterException("TypeError: writestr() missing required argument 'zinfo_or_arcname'", 0, "TypeError")
                            val dataArg = wArgs.getOrNull(1) ?: wKwargs["data"]
                            val dataBytes = when (dataArg) {
                                is PyBytes -> dataArg.bytes
                                is String -> dataArg.toByteArray(Charsets.UTF_8)
                                null -> ByteArray(0)
                                else -> dataArg.toString().toByteArray(Charsets.UTF_8)
                            }
                            entries[arcname] = dataBytes
                            dirty = true
                            null
                        },
                        "write" to PyBuiltin("write") { wArgs, wKwargs ->
                            val srcPath = (wArgs.getOrNull(0) ?: wKwargs["filename"])?.toString()
                                ?: throw PyInterpreterException("TypeError: write() missing required argument 'filename'", 0, "TypeError")
                            val resolvedSrc = PythonStdlib.resolveFile(workspaceDir, srcPath, interp.sandboxedExtensionMode)
                            val arcname = (wArgs.getOrNull(1) ?: wKwargs["arcname"])?.toString() ?: resolvedSrc.name
                            entries[arcname] = resolvedSrc.readBytes()
                            dirty = true
                            null
                        },
                        "extractall" to PyBuiltin("extractall") { eArgs, eKwargs ->
                            val targetPath = (eArgs.getOrNull(0) ?: eKwargs["path"])?.toString() ?: "."
                            val destRoot = PythonStdlib.resolveFile(workspaceDir, targetPath, interp.sandboxedExtensionMode)
                            destRoot.mkdirs()
                            val canonicalRoot = destRoot.canonicalPath
                            for ((entryName, entryBytes) in entries) {
                                val outFile = File(destRoot, entryName).canonicalFile
                                if (outFile.path == canonicalRoot || outFile.path.startsWith(canonicalRoot + File.separator)) {
                                    outFile.parentFile?.mkdirs()
                                    outFile.writeBytes(entryBytes)
                                }
                            }
                            null
                        },
                        "close" to PyBuiltin("close") { _, _ ->
                            if (!closed) {
                                flushZip()
                                closed = true
                            }
                            null
                        },
                        "__exit__" to PyBuiltin("__exit__") { _, _ ->
                            if (!closed) {
                                flushZip()
                                closed = true
                            }
                            null
                        }
                    ))
                    zipInst.fields["__enter__"] = PyBuiltin("__enter__") { _, _ -> zipInst }
                    zipInst
                }
                PyModule("zipfile", linkedMapOf(
                    "ZipFile" to zipFileCls,
                    "ZIP_STORED" to 0L,
                    "ZIP_DEFLATED" to 8L,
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
                    val optionKeys = mutableListOf<String>()
                    val positionalKeys = mutableListOf<String>()
                    val defaults = mutableMapOf<String, Any?>()
                    val types = mutableMapOf<String, Any?>()
                    val actions = mutableMapOf<String, String>()
                    PyInstance(parserCls, linkedMapOf(
                        "add_argument" to PyBuiltin("add_argument") { aArgs, kwargs ->
                            val rawFlags = aArgs.mapNotNull { it?.toString() }
                            val isOption = rawFlags.any { it.startsWith("-") }
                            val dest = kwargs["dest"]?.toString()
                                ?: rawFlags.lastOrNull { it.startsWith("--") }?.removePrefix("--")?.replace('-', '_')
                                ?: rawFlags.lastOrNull()?.removePrefix("--")?.removePrefix("-")?.replace('-', '_')
                                ?: ""
                            if (dest.isNotEmpty()) {
                                val action = kwargs["action"]?.toString() ?: ""
                                if (action.isNotEmpty()) actions[dest] = action
                                if (kwargs.containsKey("default")) {
                                    defaults[dest] = kwargs["default"]
                                } else if (action == "store_true") {
                                    defaults[dest] = false
                                } else if (action == "store_false") {
                                    defaults[dest] = true
                                } else {
                                    defaults[dest] = null
                                }
                                kwargs["type"]?.let { types[dest] = it }
                                if (isOption) {
                                    for (flag in rawFlags) {
                                        val clean = flag.removePrefix("--").removePrefix("-").replace('-', '_')
                                        optionKeys.add("$clean->$dest")
                                    }
                                } else {
                                    positionalKeys.add(dest)
                                }
                            }
                            null
                        },
                        "parse_args" to PyBuiltin("parse_args") { pArgs, _ ->
                            val fields = linkedMapOf<String, Any?>()
                            fields.putAll(defaults)
                            val aliasMap = optionKeys.associate { entry ->
                                val parts = entry.split("->", limit = 2)
                                parts[0] to parts[1]
                            }
                            val rawArgv = pArgs.firstOrNull()?.let { PythonStdlib.toIterable(it, 0).map { a -> a.toString() } } ?: emptyList()
                            var idx = 0
                            var posIdx = 0
                            while (idx < rawArgv.size) {
                                val tok = rawArgv[idx]
                                if (tok.startsWith("-")) {
                                    val eqPos = tok.indexOf('=')
                                    val rawName = if (eqPos >= 0) tok.substring(0, eqPos) else tok
                                    val cleanKey = rawName.removePrefix("--").removePrefix("-").replace('-', '_')
                                    val dest = aliasMap[cleanKey] ?: cleanKey
                                    val action = actions[dest]
                                    if (action == "store_true") {
                                        fields[dest] = true
                                        idx++
                                        continue
                                    } else if (action == "store_false") {
                                        fields[dest] = false
                                        idx++
                                        continue
                                    }
                                    val rawVal = when {
                                        eqPos >= 0 -> tok.substring(eqPos + 1)
                                        idx + 1 < rawArgv.size -> {
                                            idx++
                                            rawArgv[idx]
                                        }
                                        else -> null
                                    }
                                    if (rawVal != null) {
                                        val conv = types[dest]
                                        fields[dest] = if (conv != null) interp.callCallable(conv, listOf(rawVal), emptyMap(), 0) else rawVal
                                    }
                                } else if (posIdx < positionalKeys.size) {
                                    val dest = positionalKeys[posIdx++]
                                    val conv = types[dest]
                                    fields[dest] = if (conv != null) interp.callCallable(conv, listOf(tok), emptyMap(), 0) else tok
                                }
                                idx++
                            }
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

            "keyword" -> {
                val kwList = listOf(
                    "False", "None", "True", "and", "as", "assert", "async", "await",
                    "break", "class", "continue", "def", "del", "elif", "else", "except",
                    "finally", "for", "from", "global", "if", "import", "in", "is",
                    "lambda", "nonlocal", "not", "or", "pass", "raise", "return",
                    "try", "while", "with", "yield"
                )
                val kwSet = kwList.toSet()
                val softList = listOf("_", "case", "match")
                val softSet = softList.toSet()
                PyModule("keyword", linkedMapOf(
                    "kwlist" to kwList.toMutableList(),
                    "softkwlist" to softList.toMutableList(),
                    "iskeyword" to PyBuiltin("iskeyword") { args, _ ->
                        val word = args.firstOrNull()?.toString() ?: ""
                        word in kwSet
                    },
                    "issoftkeyword" to PyBuiltin("issoftkeyword") { args, _ ->
                        val word = args.firstOrNull()?.toString() ?: ""
                        word in softSet
                    }
                ))
            }

            "linecache" -> PyModule("linecache", linkedMapOf(
                "getline" to PyBuiltin("getline") { _, _ -> "" },
                "clearcache" to PyBuiltin("clearcache") { _, _ -> null },
                "checkcache" to PyBuiltin("checkcache") { _, _ -> null }
            ))

            "difflib" -> {
                fun sequenceRatio(a: String, b: String): Double {
                    val total = a.length + b.length
                    if (total == 0) return 1.0
                    fun matchCount(aLo: Int, aHi: Int, bLo: Int, bHi: Int): Int {
                        var bestI = aLo
                        var bestJ = bLo
                        var bestSize = 0
                        var prevRow = IntArray(bHi - bLo + 1)
                        for (i in aLo until aHi) {
                            val curRow = IntArray(bHi - bLo + 1)
                            for (j in bLo until bHi) {
                                if (a[i] == b[j]) {
                                    val k = prevRow[j - bLo] + 1
                                    curRow[j - bLo + 1] = k
                                    if (k > bestSize) {
                                        bestSize = k
                                        bestI = i - k + 1
                                        bestJ = j - k + 1
                                    }
                                }
                            }
                            prevRow = curRow
                        }
                        if (bestSize == 0) return 0
                        return bestSize +
                            matchCount(aLo, bestI, bLo, bestJ) +
                            matchCount(bestI + bestSize, aHi, bestJ + bestSize, bHi)
                    }
                    val m = matchCount(0, a.length, 0, b.length)
                    return 2.0 * m / total.toDouble()
                }
                PyModule("difflib", linkedMapOf(
                    "get_close_matches" to PyBuiltin("get_close_matches") { args, kwargs ->
                        val word = args.getOrNull(0)?.toString() ?: ""
                        val possibilities = PythonStdlib.toIterable(args.getOrNull(1), 0).map { it.toString() }
                        val n = (kwargs["n"] ?: args.getOrNull(2))?.let { PythonStdlib.toLong(it).toInt() } ?: 3
                        val cutoff = (kwargs["cutoff"] ?: args.getOrNull(3))?.let { PythonStdlib.toDouble(it) } ?: 0.6
                        possibilities
                            .map { it to sequenceRatio(word, it) }
                            .filter { it.second >= cutoff }
                            .sortedByDescending { it.second }
                            .take(n.coerceAtLeast(0))
                            .map { it.first }
                            .toMutableList<Any?>()
                    }
                ))
            }

            "xml", "xml.etree", "xml.etree.elementtree" -> {
                val elementCls = PyClass("Element", emptyList(), linkedMapOf())
                fun makeElement(tag: String, text: String? = null, attrib: Map<String, Any?> = emptyMap()): PyInstance {
                    val children = mutableListOf<PyInstance>()
                    val attrMap = linkedMapOf<Any?, Any?>()
                    attrib.forEach { (k, v) -> attrMap[k] = v }
                    return PyInstance(elementCls, linkedMapOf(
                        "_children" to children,
                        "tag" to tag,
                        "text" to text,
                        "attrib" to attrMap,
                        "append" to PyBuiltin("append") { aArgs, _ ->
                            (aArgs.firstOrNull() as? PyInstance)?.let { children.add(it) }
                            null
                        },
                        "find" to PyBuiltin("find") { fArgs, _ ->
                            val path = fArgs.firstOrNull()?.toString() ?: ""
                            children.firstOrNull { it.fields["tag"] == path }
                        },
                        "findall" to PyBuiltin("findall") { fArgs, _ ->
                            val path = fArgs.firstOrNull()?.toString() ?: ""
                            children.filter { it.fields["tag"] == path }.toMutableList()
                        }
                    ))
                }
                fun parseXmlElementTree(raw: String): PyInstance {
                    var pos = 0
                    val len = raw.length
                    fun skipDecl() {
                        while (pos < len) {
                            while (pos < len && raw[pos].isWhitespace()) pos++
                            if (raw.startsWith("<?", pos)) {
                                val end = raw.indexOf("?>", pos + 2)
                                pos = if (end == -1) len else end + 2
                            } else if (raw.startsWith("<!--", pos)) {
                                val end = raw.indexOf("-->", pos + 4)
                                pos = if (end == -1) len else end + 3
                            } else break
                        }
                    }
                    fun parseNode(): PyInstance? {
                        skipDecl()
                        if (pos >= len || raw[pos] != '<') return null
                        if (raw.startsWith("</", pos)) return null
                        pos++ // skip '<'
                        val nameStart = pos
                        while (pos < len && !raw[pos].isWhitespace() && raw[pos] != '>' && raw[pos] != '/') pos++
                        val tag = raw.substring(nameStart, pos)
                        val attrs = linkedMapOf<String, Any?>()
                        while (pos < len) {
                            while (pos < len && raw[pos].isWhitespace()) pos++
                            if (pos >= len || raw[pos] == '>' || raw.startsWith("/>", pos)) break
                            val aStart = pos
                            while (pos < len && raw[pos] != '=' && !raw[pos].isWhitespace() && raw[pos] != '>') pos++
                            val attrName = raw.substring(aStart, pos).trim()
                            while (pos < len && (raw[pos].isWhitespace() || raw[pos] == '=')) pos++
                            val attrVal = if (pos < len && (raw[pos] == '"' || raw[pos] == '\'')) {
                                val q = raw[pos++]
                                val vStart = pos
                                while (pos < len && raw[pos] != q) pos++
                                val v = raw.substring(vStart, pos)
                                if (pos < len) pos++
                                v
                            } else {
                                val vStart = pos
                                while (pos < len && !raw[pos].isWhitespace() && raw[pos] != '>' && raw[pos] != '/') pos++
                                raw.substring(vStart, pos)
                            }
                            if (attrName.isNotEmpty()) attrs[attrName] = attrVal
                        }
                        if (raw.startsWith("/>", pos)) {
                            pos += 2
                            return makeElement(tag, null, attrs)
                        }
                        if (pos < len && raw[pos] == '>') pos++
                        val elem = makeElement(tag, null, attrs)
                        @Suppress("UNCHECKED_CAST")
                        val childList = elem.fields["_children"] as MutableList<PyInstance>
                        val textBuf = StringBuilder()
                        while (pos < len) {
                            if (raw.startsWith("</", pos)) {
                                val closeEnd = raw.indexOf('>', pos)
                                pos = if (closeEnd == -1) len else closeEnd + 1
                                break
                            } else if (raw[pos] == '<') {
                                if (raw.startsWith("<!--", pos)) {
                                    val cEnd = raw.indexOf("-->", pos + 4)
                                    pos = if (cEnd == -1) len else cEnd + 3
                                } else {
                                    val child = parseNode()
                                    if (child != null) childList.add(child) else pos++
                                }
                            } else {
                                val tStart = pos
                                while (pos < len && raw[pos] != '<') pos++
                                if (childList.isEmpty()) textBuf.append(raw, tStart, pos)
                            }
                        }
                        val t = textBuf.toString()
                        elem.fields["text"] = if (t.isNotEmpty()) t else null
                        return elem
                    }
                    return parseNode() ?: makeElement("root")
                }
                fun serializeXml(inst: PyInstance): String {
                    val tag = inst.fields["tag"]?.toString() ?: "element"
                    val attrib = inst.fields["attrib"] as? Map<*, *>
                    val attrStr = if (attrib.isNullOrEmpty()) "" else attrib.entries.joinToString("") { (k, v) -> " $k=\"$v\"" }
                    val text = inst.fields["text"]?.toString() ?: ""
                    @Suppress("UNCHECKED_CAST")
                    val children = inst.fields["_children"] as? List<PyInstance> ?: emptyList()
                    return if (text.isEmpty() && children.isEmpty()) {
                        "<$tag$attrStr />"
                    } else {
                        val inner = buildString {
                            append(text)
                            for (c in children) append(serializeXml(c))
                        }
                        "<$tag$attrStr>$inner</$tag>"
                    }
                }
                elementCls.members["__call_override__"] = PyBuiltin("Element") { args, kwargs ->
                    makeElement(args.firstOrNull()?.toString() ?: "element", attrib = kwargs)
                }
                val etMod = PyModule("xml.etree.ElementTree", linkedMapOf(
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
                        parseXmlElementTree(args.firstOrNull()?.toString() ?: "")
                    },
                    "tostring" to PyBuiltin("tostring") { args, kwargs ->
                        val inst = args.firstOrNull() as? PyInstance
                        val xmlStr = if (inst != null) serializeXml(inst) else ""
                        val enc = (kwargs["encoding"] ?: args.getOrNull(1))?.toString()
                        if (enc == "unicode") xmlStr else PyBytes(xmlStr.toByteArray(Charsets.UTF_8))
                    }
                ))
                val etreeMod = PyModule("xml.etree", linkedMapOf("ElementTree" to etMod))
                val xmlMod = PyModule("xml", linkedMapOf("etree" to etreeMod))
                when (lower) {
                    "xml" -> xmlMod
                    "xml.etree" -> etreeMod
                    else -> etMod
                }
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
