package de.henni9000.runtime

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.SecureRandom
import java.util.Locale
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
                        val raw = args.firstOrNull()?.toString()?.trim() ?: ""
                        val lt = raw.indexOf('<')
                        val gt = raw.indexOf('>')
                        if (lt >= 0 && gt > lt) {
                            val name = raw.substring(0, lt).trim().trim('"')
                            val addr = raw.substring(lt + 1, gt).trim()
                            PyTuple(listOf(name, addr))
                        } else {
                            PyTuple(listOf("", raw))
                        }
                    },
                    "formataddr" to PyBuiltin("formataddr") { args, _ ->
                        val pair = PythonStdlib.toIterable(args.firstOrNull(), 0).toList()
                        val name = pair.getOrNull(0)?.toString() ?: ""
                        val addr = pair.getOrNull(1)?.toString() ?: ""
                        if (name.isEmpty()) addr else "$name <$addr>"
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

            "fnmatch" -> {
                fun globToRegex(pat: String): Regex {
                    val sb = StringBuilder("^")
                    var i = 0
                    val n = pat.length
                    while (i < n) {
                        val c = pat[i++]
                        when (c) {
                            '*' -> {
                                while (i < n && pat[i] == '*') i++
                                sb.append(".*")
                            }
                            '?' -> sb.append('.')
                            '[' -> {
                                var j = i
                                if (j < n && pat[j] == '!') j++
                                if (j < n && pat[j] == ']') j++
                                while (j < n && pat[j] != ']') j++
                                if (j >= n) {
                                    sb.append("\\[")
                                } else {
                                    var stuff = pat.substring(i, j).replace("\\", "\\\\")
                                    if (stuff.startsWith("!")) stuff = "^" + stuff.substring(1)
                                    else if (stuff.startsWith("^")) stuff = "\\" + stuff
                                    sb.append('[').append(stuff).append(']')
                                    i = j + 1
                                }
                            }
                            '\\', '.', '+', '(', ')', '{', '}', '^', '$', '|' -> sb.append('\\').append(c)
                            else -> sb.append(c)
                        }
                    }
                    sb.append('$')
                    return Regex(sb.toString(), RegexOption.DOT_MATCHES_ALL)
                }
                PyModule("fnmatch", linkedMapOf(
                    "fnmatch" to PyBuiltin("fnmatch") { args, _ ->
                        val nameStr = args.getOrNull(0)?.toString() ?: ""
                        val patStr = args.getOrNull(1)?.toString() ?: ""
                        globToRegex(patStr).matches(nameStr)
                    },
                    "fnmatchcase" to PyBuiltin("fnmatchcase") { args, _ ->
                        val nameStr = args.getOrNull(0)?.toString() ?: ""
                        val patStr = args.getOrNull(1)?.toString() ?: ""
                        globToRegex(patStr).matches(nameStr)
                    },
                    "filter" to PyBuiltin("filter") { args, _ ->
                        val names = PythonStdlib.toIterable(args.firstOrNull(), 0)
                        val patStr = args.getOrNull(1)?.toString() ?: ""
                        val regex = globToRegex(patStr)
                        names.filter { regex.matches(it.toString()) }.toMutableList()
                    }
                ))
            }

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
                    val maxOutBytes = 16 * 1024 * 1024
                    val inflater = Inflater()
                    try {
                        inflater.setInput(input)
                        val baos = ByteArrayOutputStream()
                        val buf = ByteArray(4096)
                        var total = 0
                        while (!inflater.finished() && inflater.remaining > 0) {
                            val count = inflater.inflate(buf)
                            if (count <= 0 && inflater.needsInput()) break
                            total += count
                            if (total > maxOutBytes) {
                                throw PyInterpreterException("MemoryError: zlib.decompress output exceeds 16 MB limit", 0, "MemoryError")
                            }
                            baos.write(buf, 0, count)
                        }
                        PyBytes(baos.toByteArray())
                    } finally {
                        inflater.end()
                    }
                },
                "crc32" to PyBuiltin("crc32") { args, _ ->
                    val input = extractBytes(args.firstOrNull())
                    val crc = CRC32()
                    crc.update(input)
                    crc.value
                },
                "adler32" to PyBuiltin("adler32") { args, _ ->
                    val input = extractBytes(args.firstOrNull())
                    val adler = java.util.zip.Adler32()
                    adler.update(input)
                    adler.value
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
                    val maxOutBytes = 16 * 1024 * 1024
                    val bais = ByteArrayInputStream(input)
                    val baos = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    GZIPInputStream(bais).use { gz ->
                        while (true) {
                            val read = gz.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > maxOutBytes) {
                                throw PyInterpreterException("MemoryError: gzip.decompress output exceeds 16 MB limit", 0, "MemoryError")
                            }
                            baos.write(buf, 0, read)
                        }
                    }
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
                    val bytesIoObj = if (fileArg is PyInstance && fileArg.fields.containsKey("getvalue") && fileArg.fields.containsKey("write")) fileArg else null
                    val resolvedFile: File? = when (fileArg) {
                        is String -> PythonStdlib.resolveFile(workspaceDir, fileArg, interp.sandboxedExtensionMode)
                        else -> null
                    }
                    val entries = linkedMapOf<String, ByteArray>()
                    val initialBytes: ByteArray? = when {
                        fileArg is PyBytes -> fileArg.bytes
                        bytesIoObj != null -> {
                            if (modeBase == 'r' || modeBase == 'a') {
                                val gv = interp.callCallable(bytesIoObj.fields["getvalue"], emptyList(), emptyMap(), 0)
                                (gv as? PyBytes)?.bytes?.takeIf { it.isNotEmpty() }
                            } else null
                        }
                        modeBase == 'r' -> {
                            val rf = resolvedFile
                                ?: throw PyInterpreterException("FileNotFoundError: No such file or directory: '$fileArg'", 0, "FileNotFoundError")
                            if (!rf.exists()) {
                                throw PyInterpreterException("FileNotFoundError: No such file or directory: '$fileArg'", 0, "FileNotFoundError")
                            }
                            if (rf.length() > 32L * 1024L * 1024L) {
                                throw PyInterpreterException("MemoryError: zip file exceeds 32 MB limit", 0, "MemoryError")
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
                            if (resolvedFile != null && resolvedFile.exists()) {
                                if (resolvedFile.length() > 32L * 1024L * 1024L) {
                                    throw PyInterpreterException("MemoryError: zip file exceeds 32 MB limit", 0, "MemoryError")
                                }
                                resolvedFile.readBytes()
                            } else null
                        }
                        else -> null
                    }
                    if (initialBytes != null && initialBytes.isNotEmpty()) {
                        val maxZipEntries = 2_000
                        val maxSingleBytes = 16L * 1024L * 1024L
                        val maxTotalBytes = 32L * 1024L * 1024L
                        var entryCount = 0
                        var totalBytes = 0L
                        val buf = ByteArray(8192)
                        ZipInputStream(ByteArrayInputStream(initialBytes)).use { zis ->
                            var entry = zis.nextEntry
                            while (entry != null) {
                                if (++entryCount > maxZipEntries) {
                                    throw PyInterpreterException("MemoryError: zip archive exceeds $maxZipEntries entries", 0, "MemoryError")
                                }
                                if (!entry.isDirectory) {
                                    val baos = ByteArrayOutputStream()
                                    var singleBytes = 0L
                                    while (true) {
                                        val read = zis.read(buf)
                                        if (read <= 0) break
                                        singleBytes += read
                                        totalBytes += read
                                        if (singleBytes > maxSingleBytes || totalBytes > maxTotalBytes) {
                                            throw PyInterpreterException("MemoryError: zip archive exceeds extracted size limit", 0, "MemoryError")
                                        }
                                        baos.write(buf, 0, read)
                                    }
                                    entries[entry.name] = baos.toByteArray()
                                }
                                entry = zis.nextEntry
                            }
                        }
                    }
                    var dirty = modeBase == 'w' || modeBase == 'x'
                    var closed = false
                    suspend fun flushZip() {
                        if (!dirty) return
                        if (bytesIoObj != null) {
                            val baos = ByteArrayOutputStream()
                            ZipOutputStream(baos).use { zos ->
                                for ((entryName, entryBytes) in entries) {
                                    zos.putNextEntry(ZipEntry(entryName))
                                    zos.write(entryBytes)
                                    zos.closeEntry()
                                }
                            }
                            bytesIoObj.fields["seek"]?.let { interp.callCallable(it, listOf(0L), emptyMap(), 0) }
                            bytesIoObj.fields["write"]?.let { interp.callCallable(it, listOf(PyBytes(baos.toByteArray())), emptyMap(), 0) }
                            dirty = false
                            return
                        }
                        if (resolvedFile == null) return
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
                            if (!resolvedSrc.exists()) {
                                throw PyInterpreterException("FileNotFoundError: No such file or directory: '$srcPath'", 0, "FileNotFoundError")
                            }
                            if (resolvedSrc.length() > 16L * 1024L * 1024L) {
                                throw PyInterpreterException("MemoryError: file exceeds 16 MB zip entry limit", 0, "MemoryError")
                            }
                            val arcname = (wArgs.getOrNull(1) ?: wKwargs["arcname"])?.toString() ?: resolvedSrc.name
                            val newTotal = entries.values.sumOf { it.size.toLong() } - (entries[arcname]?.size?.toLong() ?: 0L) + resolvedSrc.length()
                            if (newTotal > 32L * 1024L * 1024L) {
                                throw PyInterpreterException("MemoryError: zip archive exceeds 32 MB total limit", 0, "MemoryError")
                            }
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
                                val normalized = entryName.replace('\\', '/')
                                val outFile = File(destRoot, normalized).canonicalFile
                                if (outFile.path.startsWith(canonicalRoot + File.separator)) {
                                    if (normalized.endsWith("/")) {
                                        outFile.mkdirs()
                                    } else {
                                        outFile.parentFile?.mkdirs()
                                        outFile.writeBytes(entryBytes)
                                    }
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
                                m.doFinal(baos.toByteArray()).joinToString("") { "%02x".format(Locale.ROOT, it) }
                            }
                        ))
                    },
                    "compare_digest" to PyBuiltin("compare_digest") { args, _ ->
                        val a = extractBytes(args.getOrNull(0))
                        val b = extractBytes(args.getOrNull(1))
                        java.security.MessageDigest.isEqual(a, b)
                    }
                ))
            }

            "secrets" -> PyModule("secrets", linkedMapOf(
                "token_hex" to PyBuiltin("token_hex") { args, _ ->
                    val n = args.firstOrNull()?.let { PythonStdlib.toLong(it).toInt() } ?: 32
                    val bytes = ByteArray(n)
                    secureRandom.nextBytes(bytes)
                    bytes.joinToString("") { "%02x".format(Locale.ROOT, it) }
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
                },
                "compare_digest" to PyBuiltin("compare_digest") { args, _ ->
                    val a = extractBytes(args.getOrNull(0))
                    val b = extractBytes(args.getOrNull(1))
                    java.security.MessageDigest.isEqual(a, b)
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

            "codecs" -> {
                fun rot13(s: String): String = buildString(s.length) {
                    for (c in s) {
                        append(when (c) {
                            in 'a'..'z' -> ('a' + (c - 'a' + 13) % 26)
                            in 'A'..'Z' -> ('A' + (c - 'A' + 13) % 26)
                            else -> c
                        })
                    }
                }
                PyModule("codecs", linkedMapOf(
                    "encode" to PyBuiltin("encode") { args, _ ->
                        val enc = (args.getOrNull(1)?.toString() ?: "utf-8").lowercase().replace("-", "_")
                        when (enc) {
                            "rot_13", "rot13" -> rot13(args.firstOrNull()?.toString() ?: "")
                            "hex", "hex_codec" -> PyBytes(extractBytes(args.firstOrNull()).joinToString("") { "%02x".format(Locale.ROOT, it) }.toByteArray(Charsets.US_ASCII))
                            "base64", "base64_codec" -> PyBytes(java.util.Base64.getEncoder().encode(extractBytes(args.firstOrNull())))
                            else -> PyBytes((args.firstOrNull()?.toString() ?: "").toByteArray(charset(args.getOrNull(1)?.toString() ?: "utf-8")))
                        }
                    },
                    "decode" to PyBuiltin("decode") { args, _ ->
                        val enc = (args.getOrNull(1)?.toString() ?: "utf-8").lowercase().replace("-", "_")
                        when (enc) {
                            "rot_13", "rot13" -> rot13(args.firstOrNull()?.toString() ?: "")
                            "hex", "hex_codec" -> {
                                val s = String(extractBytes(args.firstOrNull()), Charsets.US_ASCII)
                                PyBytes(ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() })
                            }
                            "base64", "base64_codec" -> PyBytes(java.util.Base64.getDecoder().decode(extractBytes(args.firstOrNull())))
                            else -> String(extractBytes(args.firstOrNull()), charset(args.getOrNull(1)?.toString() ?: "utf-8"))
                        }
                    }
                ))
            }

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
                val ipv4Cls = PyClass("IPv4Address", emptyList(), linkedMapOf())
                val ipv6Cls = PyClass("IPv6Address", emptyList(), linkedMapOf())
                val net4Cls = PyClass("IPv4Network", emptyList(), linkedMapOf())
                fun parseIpv4Int(s: String): Long {
                    val parts = s.trim().split('.')
                    if (parts.size != 4) throw PyInterpreterException("ValueError: '$s' does not appear to be an IPv4 address", 0, "ValueError")
                    var acc = 0L
                    for (p in parts) {
                        val oct = p.toLongOrNull() ?: throw PyInterpreterException("ValueError: '$s' invalid octet", 0, "ValueError")
                        if (oct !in 0L..255L) throw PyInterpreterException("ValueError: '$s' octet out of range", 0, "ValueError")
                        acc = (acc shl 8) or oct
                    }
                    return acc
                }
                fun intToIpv4(v: Long): String = "${(v ushr 24) and 0xFF}.${(v ushr 16) and 0xFF}.${(v ushr 8) and 0xFF}.${v and 0xFF}"
                fun makeIpv4(s: String): PyInstance {
                    val intVal = parseIpv4Int(s)
                    val norm = intToIpv4(intVal)
                    val b0 = ((intVal ushr 24) and 0xFF).toInt()
                    val b1 = ((intVal ushr 16) and 0xFF).toInt()
                    val isPriv = b0 == 10 || (b0 == 172 && b1 in 16..31) || (b0 == 192 && b1 == 168) || b0 == 127
                    return PyInstance(ipv4Cls, linkedMapOf(
                        "exploded" to norm,
                        "compressed" to norm,
                        "version" to 4L,
                        "_int" to intVal,
                        "is_private" to isPriv,
                        "is_loopback" to (b0 == 127),
                        "__str__" to PyBuiltin("__str__") { _, _ -> norm },
                        "__repr__" to PyBuiltin("__repr__") { _, _ -> "IPv4Address('$norm')" },
                        "__eq__" to PyBuiltin("__eq__") { a, _ -> (a.firstOrNull() as? PyInstance)?.fields?.get("_int") == intVal }
                    ))
                }
                fun makeIpv6(s: String): PyInstance {
                    val trimmed = s.trim()
                    val addr = runCatching { java.net.InetAddress.getByName(trimmed) }.getOrNull()
                    val bytes = addr?.address ?: throw PyInterpreterException("ValueError: '$trimmed' does not appear to be an IPv6 address", 0, "ValueError")
                    val isLoopback = bytes.dropLast(1).all { it == 0.toByte() } && bytes.last() == 1.toByte()
                    val isPrivate = isLoopback || (bytes[0].toInt() and 0xFE) == 0xFC || (bytes[0].toInt() and 0xFF == 0xFE && (bytes[1].toInt() and 0xC0) == 0x80)
                    val exploded = (0 until 8).joinToString(":") { i ->
                        "%02x%02x".format(Locale.ROOT, bytes[i * 2], bytes[i * 2 + 1])
                    }
                    val compressed = if (bytes.all { it == 0.toByte() }) "::" else if (isLoopback) "::1" else trimmed
                    return PyInstance(ipv6Cls, linkedMapOf(
                        "exploded" to exploded,
                        "compressed" to compressed,
                        "version" to 6L,
                        "is_private" to isPrivate,
                        "is_loopback" to isLoopback,
                        "__str__" to PyBuiltin("__str__") { _, _ -> compressed },
                        "__repr__" to PyBuiltin("__repr__") { _, _ -> "IPv6Address('$compressed')" }
                    ))
                }
                fun makeNet4(s: String): PyInstance {
                    val slash = s.indexOf('/')
                    val ipPart = if (slash >= 0) s.substring(0, slash) else s
                    val prefix = if (slash >= 0) s.substring(slash + 1).toInt() else 32
                    val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
                    val netInt = parseIpv4Int(ipPart) and mask
                    val netStr = "${intToIpv4(netInt)}/$prefix"
                    val numAddr = 1L shl (32 - prefix)
                    val netAddrObj = makeIpv4(intToIpv4(netInt))
                    return PyInstance(net4Cls, linkedMapOf(
                        "network_address" to netAddrObj,
                        "prefixlen" to prefix.toLong(),
                        "num_addresses" to numAddr,
                        "version" to 4L,
                        "__contains__" to PyBuiltin("__contains__") { a, _ ->
                            val item = a.firstOrNull()
                            val itemInt = when (item) {
                                is PyInstance -> item.fields["_int"] as? Long
                                is String -> runCatching { parseIpv4Int(item) }.getOrNull()
                                else -> null
                            } ?: return@PyBuiltin false
                            (itemInt and mask) == netInt
                        },
                        "__str__" to PyBuiltin("__str__") { _, _ -> netStr },
                        "__repr__" to PyBuiltin("__repr__") { _, _ -> "IPv4Network('$netStr')" }
                    ))
                }
                ipv4Cls.members["__call_override__"] = PyBuiltin("IPv4Address") { args, _ -> makeIpv4(args.firstOrNull()?.toString() ?: "0.0.0.0") }
                ipv6Cls.members["__call_override__"] = PyBuiltin("IPv6Address") { args, _ -> makeIpv6(args.firstOrNull()?.toString() ?: "::") }
                net4Cls.members["__call_override__"] = PyBuiltin("IPv4Network") { args, _ -> makeNet4(args.firstOrNull()?.toString() ?: "0.0.0.0/0") }
                PyModule("ipaddress", linkedMapOf(
                    "IPv4Address" to ipv4Cls,
                    "IPv6Address" to ipv6Cls,
                    "IPv4Network" to net4Cls,
                    "ip_address" to PyBuiltin("ip_address") { args, _ ->
                        val s = args.firstOrNull()?.toString() ?: "127.0.0.1"
                        if (':' in s) makeIpv6(s) else makeIpv4(s)
                    },
                    "ip_network" to PyBuiltin("ip_network") { args, _ ->
                        makeNet4(args.firstOrNull()?.toString() ?: "0.0.0.0/0")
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
                val softList = listOf("_", "case", "match", "type")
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
                    if (a == b) return 1.0
                    if (a.length > 4_000 || b.length > 4_000 || a.length.toLong() * b.length.toLong() > 250_000L) {
                        val bCounts = HashMap<Char, Int>()
                        for (c in b) bCounts[c] = (bCounts[c] ?: 0) + 1
                        var matches = 0
                        for (c in a) {
                            val rem = bCounts[c] ?: 0
                            if (rem > 0) {
                                matches++
                                bCounts[c] = rem - 1
                            }
                        }
                        return 2.0 * matches / total.toDouble()
                    }
                    var prevRow = IntArray(b.length + 1)
                    var curRow = IntArray(b.length + 1)
                    fun matchCount(aLo: Int, aHi: Int, bLo: Int, bHi: Int, depth: Int): Int {
                        if (depth > 128 || aLo >= aHi || bLo >= bHi) return 0
                        val width = bHi - bLo + 1
                        var bestI = aLo
                        var bestJ = bLo
                        var bestSize = 0
                        java.util.Arrays.fill(prevRow, 0, width, 0)
                        for (i in aLo until aHi) {
                            curRow[0] = 0
                            for (j in bLo until bHi) {
                                val col = j - bLo + 1
                                if (a[i] == b[j]) {
                                    val k = prevRow[col - 1] + 1
                                    curRow[col] = k
                                    if (k > bestSize) {
                                        bestSize = k
                                        bestI = i - k + 1
                                        bestJ = j - k + 1
                                    }
                                } else {
                                    curRow[col] = 0
                                }
                            }
                            val tmp = prevRow
                            prevRow = curRow
                            curRow = tmp
                        }
                        if (bestSize == 0) return 0
                        return bestSize +
                            matchCount(aLo, bestI, bLo, bestJ, depth + 1) +
                            matchCount(bestI + bestSize, aHi, bestJ + bestSize, bHi, depth + 1)
                    }
                    val m = matchCount(0, a.length, 0, b.length, 0)
                    return 2.0 * m / total.toDouble()
                }
                val smCls = PyClass("SequenceMatcher", emptyList(), linkedMapOf())
                smCls.members["__call_override__"] = PyBuiltin("SequenceMatcher") { args, kwargs ->
                    var a = (kwargs["a"] ?: args.getOrNull(1))?.toString() ?: ""
                    var b = (kwargs["b"] ?: args.getOrNull(2))?.toString() ?: ""
                    PyInstance(smCls, linkedMapOf(
                        "ratio" to PyBuiltin("ratio") { _, _ -> sequenceRatio(a, b) },
                        "quick_ratio" to PyBuiltin("quick_ratio") { _, _ -> sequenceRatio(a, b) },
                        "set_seqs" to PyBuiltin("set_seqs") { sArgs, _ ->
                            a = sArgs.getOrNull(0)?.toString() ?: ""
                            b = sArgs.getOrNull(1)?.toString() ?: ""
                            null
                        }
                    ))
                }
                PyModule("difflib", linkedMapOf(
                    "SequenceMatcher" to smCls,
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
                        },
                        "__iter__" to PyBuiltin("__iter__") { _, _ -> children.toList() },
                        "__len__" to PyBuiltin("__len__") { _, _ -> children.size.toLong() },
                        "__bool__" to PyBuiltin("__bool__") { _, _ -> children.isNotEmpty() },
                        "__getitem__" to PyBuiltin("__getitem__") { gArgs, _ ->
                            when (val key = gArgs.firstOrNull()) {
                                is PySlice -> {
                                    val start = key.start?.let { PythonStdlib.toLong(it) }
                                    val stop = key.stop?.let { PythonStdlib.toLong(it) }
                                    val step = key.step?.let { PythonStdlib.toLong(it) } ?: 1L
                                    if (step == 0L) {
                                        throw PyInterpreterException("ValueError: slice step cannot be zero", 0, "ValueError")
                                    }
                                    val size = children.size.toLong()
                                    val out = mutableListOf<Any?>()
                                    if (step > 0L) {
                                        var idx = (start ?: 0L).let { if (it < 0L) it + size else it }.coerceIn(0L, size)
                                        val end = (stop ?: size).let { if (it < 0L) it + size else it }.coerceIn(0L, size)
                                        while (idx < end) {
                                            out.add(children[idx.toInt()])
                                            idx += step
                                        }
                                    } else {
                                        var idx = if (start == null) size - 1L else (if (start < 0L) start + size else start).coerceIn(-1L, size - 1L)
                                        val end = if (stop == null) -1L else (if (stop < 0L) stop + size else stop).coerceIn(-1L, size - 1L)
                                        while (idx > end) {
                                            out.add(children[idx.toInt()])
                                            idx += step
                                        }
                                    }
                                    out
                                }
                                else -> {
                                    var idx = PythonStdlib.toLong(key).toInt()
                                    if (idx < 0) idx += children.size
                                    children.getOrElse(idx) {
                                        throw PyInterpreterException("IndexError: child index out of range", 0, "IndexError")
                                    }
                                }
                            }
                        }
                    ))
                }
                fun escapeXmlText(s: String): String =
                    s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                fun escapeXmlAttr(s: String): String =
                    escapeXmlText(s).replace("\"", "&quot;")
                fun parseXmlElementTree(raw: String): PyInstance {
                    if (Regex("""<!\s*ENTITY\b""", RegexOption.IGNORE_CASE).containsMatchIn(raw)) {
                        throw PyInterpreterException("ValueError: XML ENTITY declarations are not allowed", 0, "ValueError")
                    }
                    val maxDepth = 128
                    val maxNodes = 10_000
                    var nodeCount = 0
                    var pos = 0
                    val len = raw.length
                    fun skipDecl() {
                        while (pos < len) {
                            while (pos < len && raw[pos].isWhitespace()) pos++
                            when {
                                raw.startsWith("<?", pos) -> {
                                    val end = raw.indexOf("?>", pos + 2)
                                    pos = if (end == -1) len else end + 2
                                }
                                raw.startsWith("<!--", pos) -> {
                                    val end = raw.indexOf("-->", pos + 4)
                                    pos = if (end == -1) len else end + 3
                                }
                                raw.startsWith("<!DOCTYPE", pos, ignoreCase = true) -> {
                                    var bracketDepth = 0
                                    pos += 9
                                    while (pos < len) {
                                        val ch = raw[pos++]
                                        if (ch == '[') bracketDepth++
                                        else if (ch == ']') bracketDepth = (bracketDepth - 1).coerceAtLeast(0)
                                        else if (ch == '>' && bracketDepth == 0) break
                                    }
                                }
                                else -> break
                            }
                        }
                    }
                    fun parseNode(depth: Int): PyInstance? {
                        if (depth > maxDepth) {
                            throw PyInterpreterException("RecursionError: maximum XML nesting depth exceeded", 0, "RecursionError")
                        }
                        skipDecl()
                        if (pos >= len || raw[pos] != '<') return null
                        if (raw.startsWith("</", pos)) return null
                        if (++nodeCount > maxNodes) {
                            throw PyInterpreterException("MemoryError: XML document exceeds maximum element count ($maxNodes)", 0, "MemoryError")
                        }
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
                                    val child = parseNode(depth + 1)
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
                    return parseNode(0) ?: makeElement("root")
                }
                fun serializeXml(
                    inst: PyInstance,
                    depth: Int = 0,
                    seen: java.util.IdentityHashMap<PyInstance, Boolean> = java.util.IdentityHashMap()
                ): String {
                    if (depth > 128) {
                        throw PyInterpreterException("RecursionError: maximum XML serialization depth exceeded", 0, "RecursionError")
                    }
                    if (seen.put(inst, true) != null) {
                        throw PyInterpreterException("ValueError: Circular reference detected in XML tree", 0, "ValueError")
                    }
                    try {
                        val tag = inst.fields["tag"]?.toString() ?: "element"
                        val attrib = inst.fields["attrib"] as? Map<*, *>
                        val attrStr = if (attrib.isNullOrEmpty()) "" else attrib.entries.joinToString("") { (k, v) ->
                            " $k=\"${escapeXmlAttr(v?.toString() ?: "")}\""
                        }
                        val text = inst.fields["text"]?.toString() ?: ""
                        @Suppress("UNCHECKED_CAST")
                        val children = inst.fields["_children"] as? List<PyInstance> ?: emptyList()
                        return if (text.isEmpty() && children.isEmpty()) {
                            "<$tag$attrStr />"
                        } else {
                            val inner = buildString {
                                append(escapeXmlText(text))
                                for (c in children) append(serializeXml(c, depth + 1, seen))
                            }
                            "<$tag$attrStr>$inner</$tag>"
                        }
                    } finally {
                        seen.remove(inst)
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
