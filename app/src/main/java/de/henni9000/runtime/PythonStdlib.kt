package de.henni9000.runtime

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

object PythonStdlib {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followSslRedirects(false)
            .build()
    }

    private const val MAX_HTTP_RESPONSE_BYTES = 10L * 1024L * 1024L
    private const val MAX_INT_POW_RESULT_BITS = 100_000L

    private fun validateHttpUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            throw PyInterpreterException("ValueError: unsupported URL scheme (only http/https allowed)", 0, "ValueError")
        }
        return trimmed
    }

    private fun readBoundedBody(resp: okhttp3.Response): String {
        val body = resp.body ?: return ""
        val contentLen = body.contentLength()
        if (contentLen > MAX_HTTP_RESPONSE_BYTES) {
            throw PyInterpreterException("MemoryError: HTTP response exceeds 10 MB safety limit", 0, "MemoryError")
        }
        val stream = body.byteStream()
        val baos = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            total += read
            if (total > MAX_HTTP_RESPONSE_BYTES) {
                throw PyInterpreterException("MemoryError: HTTP response exceeds 10 MB safety limit", 0, "MemoryError")
            }
            baos.write(buf, 0, read)
        }
        return baos.toString(Charsets.UTF_8.name())
    }

    fun registerBuiltins(interp: PythonInterpreter, scope: PyScope) {
        scope.setLocal("print", PyBuiltin("print") { args, kwargs ->
            val sep = kwargs["sep"]?.let { interp.formatPyStrAsync(it, 0) } ?: " "
            val end = kwargs["end"]?.let { interp.formatPyStrAsync(it, 0) } ?: "\n"
            val parts = args.map { interp.formatPyStrAsync(it, 0) }
            val text = parts.joinToString(sep)
            val rendered = if (end == "\n") text else "$text$end"
            interp.emitPrint(rendered, false)
            null
        })

        scope.setLocal("input", PyBuiltin("input") { args, _ ->
            if (args.size > 1) {
                throw PyInterpreterException(
                    "TypeError: input expected at most 1 argument, got ${args.size}",
                    0,
                    "TypeError"
                )
            }
            val prompt = args.firstOrNull()?.let { interp.formatPyStrAsync(it, 0) } ?: ""
            if (prompt.isNotEmpty() && !interp.hasInteractiveInput) {
                interp.emitPrint(prompt, false)
            }
            interp.consumeInputLine(prompt)
        })

        scope.setLocal("len", PyBuiltin("len") { args, _ ->
            when (val x = args.firstOrNull()) {
                is String -> x.length.toLong()
                is PyBytes -> x.bytes.size.toLong()
                is PyByteArray -> x.bytes.size.toLong()
                is PyRange -> x.sizeLong
                is PyNdArray -> (x.shape.firstOrNull() ?: 0).toLong()
                is Collection<*> -> x.size.toLong()
                is Map<*, *> -> x.size.toLong()
                is PyInstance -> {
                    val bList = x.fields["_backing_list"] as? Collection<*>
                    val bMap = x.fields["_backing_map"] as? Map<*, *>
                    val instLen = x.fields["__len__"]
                    val clsLen = interp.lookupClassMember(x.pyClass, "__len__")
                    when {
                        instLen is PyFunction -> toLong(interp.callCallable(PyBoundMethod(x, instLen), emptyList(), emptyMap(), 0))
                        instLen is PyBuiltin -> toLong(instLen.invoke(emptyList(), emptyMap()))
                        clsLen is PyFunction -> toLong(interp.callCallable(PyBoundMethod(x, clsLen), emptyList(), emptyMap(), 0))
                        clsLen is PyBuiltin -> toLong(clsLen.invoke(if (clsLen.isStatic) emptyList() else listOf(x), emptyMap()))
                        bList != null -> bList.size.toLong()
                        bMap != null -> bMap.size.toLong()
                        else -> throw PyInterpreterException("TypeError: object of type '${x.pyClass.name}' has no len()", 0, "TypeError")
                    }
                }
                else -> throw PyInterpreterException("TypeError: object of type '${pyTypeName(x)}' has no len()", 0, "TypeError")
            }
        })

        scope.setLocal("iter", PyBuiltin("iter") { args, _ ->
            val x = args.firstOrNull()
            when (x) {
                is PyGenerator -> x
                is PyInstance -> {
                    val instIter = x.fields["__iter__"]
                    val clsIter = interp.lookupClassMember(x.pyClass, "__iter__")
                    when {
                        instIter is PyFunction -> interp.callCallable(PyBoundMethod(x, instIter), emptyList(), emptyMap(), 0)
                        instIter is PyBuiltin -> instIter.invoke(emptyList(), emptyMap())
                        clsIter is PyFunction -> interp.callCallable(PyBoundMethod(x, clsIter), emptyList(), emptyMap(), 0)
                        clsIter is PyBuiltin -> clsIter.invoke(if (clsIter.isStatic) emptyList() else listOf(x), emptyMap())
                        else -> PyGenerator(toIterable(x, 0, interp).iterator())
                    }
                }
                else -> PyGenerator(toIterable(x, 0, interp).iterator())
            }
        })

        scope.setLocal("next", PyBuiltin("next") { args, _ ->
            val it = args.firstOrNull()
            val hasDefault = args.size >= 2
            when (it) {
                is PyGenerator -> {
                    val (ok, v) = it.nextOrNull()
                    if (ok) v
                    else if (hasDefault) args[1]
                    else throw PyInterpreterException("StopIteration", 0, "StopIteration")
                }
                is PyInstance -> {
                    val instNext = it.fields["__next__"]
                    val clsNext = interp.lookupClassMember(it.pyClass, "__next__")
                    when {
                        instNext is PyFunction -> interp.callCallable(PyBoundMethod(it, instNext), emptyList(), emptyMap(), 0)
                        instNext is PyBuiltin -> instNext.invoke(emptyList(), emptyMap())
                        clsNext is PyFunction -> interp.callCallable(PyBoundMethod(it, clsNext), emptyList(), emptyMap(), 0)
                        clsNext is PyBuiltin -> clsNext.invoke(if (clsNext.isStatic) emptyList() else listOf(it), emptyMap())
                        else -> throw PyInterpreterException("TypeError: '${it.pyClass.name}' object is not an iterator", 0, "TypeError")
                    }
                }
                else -> throw PyInterpreterException("TypeError: '${pyTypeName(it)}' object is not an iterator", 0, "TypeError")
            }
        })

        scope.setLocal("range", PyBuiltinType("range") { args, _ ->
            val start: Long
            val stop: Long
            val step: Long
            when (args.size) {
                1 -> { start = 0L; stop = toLong(args[0]); step = 1L }
                2 -> { start = toLong(args[0]); stop = toLong(args[1]); step = 1L }
                3 -> { start = toLong(args[0]); stop = toLong(args[1]); step = toLong(args[2]) }
                else -> throw PyInterpreterException("TypeError: range expected 1 to 3 arguments", 0, "TypeError")
            }
            if (step == 0L) throw PyInterpreterException("ValueError: range() arg 3 must not be zero", 0, "ValueError")
            PyRange(start, stop, step)
        })

        scope.setLocal("sum", PyBuiltin("sum") { args, kwargs ->
            val items = toIterable(args.firstOrNull(), 0, interp)
            val startVal = kwargs["start"] ?: args.getOrNull(1)
            if (startVal is String || startVal is PyBytes || startVal is PyByteArray) {
                throw PyInterpreterException("TypeError: sum() can't sum strings [use ''.join(seq) instead]", 0, "TypeError")
            }
            var acc: Any? = startVal ?: 0L
            for (it in items) {
                acc = when {
                    acc is PyComplex || it is PyComplex -> {
                        val ac = if (acc is PyComplex) acc else PyComplex(toDouble(acc), 0.0)
                        val bc = if (it is PyComplex) it else PyComplex(toDouble(it), 0.0)
                        PyComplex(ac.real + bc.real, ac.imag + bc.imag)
                    }
                    acc is Double || acc is Float || it is Double || it is Float -> toDouble(acc) + toDouble(it)
                    (acc is Number || acc is Boolean) && (it is Number || it is Boolean) -> toLong(acc) + toLong(it)
                    acc is PyInstance -> {
                        val m = acc.fields["__add__"] ?: interp.lookupClassMember(acc.pyClass, "__add__")
                        if (m != null) interp.callCallable(if (m is PyFunction) PyBoundMethod(acc, m) else m, listOf(it), emptyMap(), 0)
                        else throw PyInterpreterException("TypeError: unsupported operand type(s) for +: '${pyTypeName(acc)}' and '${pyTypeName(it)}'", 0, "TypeError")
                    }
                    else -> throw PyInterpreterException("TypeError: unsupported operand type(s) for +: '${pyTypeName(acc)}' and '${pyTypeName(it)}'", 0, "TypeError")
                }
            }
            acc
        })

        scope.setLocal("min", PyBuiltin("min") { args, kwargs ->
            val keyFn = kwargs["key"]
            val items = if (args.size == 1) toIterable(args[0], 0).toList() else args
            if (items.isEmpty()) {
                if (kwargs.containsKey("default")) return@PyBuiltin kwargs["default"]
                throw PyInterpreterException("ValueError: min() arg is an empty sequence", 0, "ValueError")
            }
            if (keyFn == null) {
                items.minWith { a, b -> compareValues(a, b) }
            } else {
                var best = items.first()
                var bestKey = interp.callCallable(keyFn, listOf(best), emptyMap(), 0)
                for (i in 1 until items.size) {
                    val candidate = items[i]
                    val k = interp.callCallable(keyFn, listOf(candidate), emptyMap(), 0)
                    if (compareValues(k, bestKey) < 0) {
                        best = candidate
                        bestKey = k
                    }
                }
                best
            }
        })

        scope.setLocal("max", PyBuiltin("max") { args, kwargs ->
            val keyFn = kwargs["key"]
            val items = if (args.size == 1) toIterable(args[0], 0).toList() else args
            if (items.isEmpty()) {
                if (kwargs.containsKey("default")) return@PyBuiltin kwargs["default"]
                throw PyInterpreterException("ValueError: max() arg is an empty sequence", 0, "ValueError")
            }
            if (keyFn == null) {
                items.maxWith { a, b -> compareValues(a, b) }
            } else {
                var best = items.first()
                var bestKey = interp.callCallable(keyFn, listOf(best), emptyMap(), 0)
                for (i in 1 until items.size) {
                    val candidate = items[i]
                    val k = interp.callCallable(keyFn, listOf(candidate), emptyMap(), 0)
                    if (compareValues(k, bestKey) > 0) {
                        best = candidate
                        bestKey = k
                    }
                }
                best
            }
        })

        scope.setLocal("abs", PyBuiltin("abs") { args, _ ->
            when (val x = args.firstOrNull()) {
                is Long -> abs(x)
                is Int -> abs(x).toLong()
                is Number -> abs(x.toDouble())
                is Boolean -> if (x) 1L else 0L
                is PyComplex -> kotlin.math.hypot(x.real, x.imag)
                is PyInstance -> {
                    val instAbs = x.fields["__abs__"]
                    val clsAbs = interp.lookupClassMember(x.pyClass, "__abs__")
                    when {
                        instAbs is PyFunction -> interp.callCallable(PyBoundMethod(x, instAbs), emptyList(), emptyMap(), 0)
                        instAbs is PyBuiltin -> instAbs.invoke(emptyList(), emptyMap())
                        clsAbs is PyFunction -> interp.callCallable(PyBoundMethod(x, clsAbs), emptyList(), emptyMap(), 0)
                        clsAbs is PyBuiltin -> clsAbs.invoke(if (clsAbs.isStatic) emptyList() else listOf(x), emptyMap())
                        else -> throw PyInterpreterException("TypeError: bad operand type for abs(): '${x.pyClass.name}'", 0, "TypeError")
                    }
                }
                else -> throw PyInterpreterException("TypeError: bad operand type for abs(): '${pyTypeName(x)}'", 0, "TypeError")
            }
        })

        scope.setLocal("pow", PyBuiltin("pow") { args, _ ->
            val a = args.getOrNull(0)
            val b = args.getOrNull(1)
            val mod = args.getOrNull(2)
            if (mod != null && (a is Long || a is Int || a is Boolean || a is java.math.BigInteger) &&
                (b is Long || b is Int || b is Boolean || b is java.math.BigInteger) &&
                (mod is Long || mod is Int || mod is Boolean || mod is java.math.BigInteger)
            ) {
                val bigM = toBigInteger(mod)
                if (bigM == java.math.BigInteger.ZERO) {
                    throw PyInterpreterException("ValueError: pow() 3rd argument cannot be 0", 0, "ValueError")
                }
                val bigA = toBigInteger(a)
                val bigB = toBigInteger(b)
                val res = bigA.modPow(bigB, bigM.abs())
                val adjusted = if (bigM < java.math.BigInteger.ZERO && res != java.math.BigInteger.ZERO) res + bigM else res
                narrowBigInt(adjusted)
            } else if (a is Double || a is Float || b is Double || b is Float || toLong(b) < 0L) {
                toDouble(a).pow(toDouble(b))
            } else {
                intPowAny(toBigInteger(a), toLong(b))
            }
        })

        scope.setLocal("divmod", PyBuiltin("divmod") { args, _ ->
            val a = args.getOrNull(0)
            val b = args.getOrNull(1)
            if (a is Double || a is Float || b is Double || b is Float) {
                val da = toDouble(a)
                val db = toDouble(b)
                if (db == 0.0) throw PyInterpreterException("ZeroDivisionError: float divmod()", 0, "ZeroDivisionError")
                val q = floor(da / db)
                val rawR = da % db
                val r = if (rawR != 0.0 && ((rawR < 0.0) != (db < 0.0))) rawR + db else rawR
                PyTuple(listOf(if (q == -0.0) 0.0 else q, if (r == 0.0 && db > 0.0) 0.0 else r))
            } else {
                val la = toLong(a)
                val lb = toLong(b)
                if (lb == 0L) throw PyInterpreterException("ZeroDivisionError: integer division or modulo by zero", 0, "ZeroDivisionError")
                PyTuple(listOf(Math.floorDiv(la, lb), Math.floorMod(la, lb)))
            }
        })

        scope.setLocal("round", PyBuiltin("round") { args, kwargs ->
            val rawNum = kwargs["number"] ?: args.firstOrNull()
            val digitsArg = kwargs["ndigits"] ?: args.getOrNull(1)
            if (rawNum is PyInstance) {
                val rFn = rawNum.fields["__round__"] ?: interp.lookupClassMember(rawNum.pyClass, "__round__")
                if (rFn != null) {
                    val rArgs = if (digitsArg != null) listOf(digitsArg) else emptyList()
                    return@PyBuiltin interp.callCallable(if (rFn is PyFunction) PyBoundMethod(rawNum, rFn) else rFn, rArgs, emptyMap(), 0)
                }
            }
            val num = toDouble(rawNum)
            if (num.isNaN() || num.isInfinite()) {
                throw PyInterpreterException("ValueError: cannot round NaN or infinity", 0, "ValueError")
            }
            if (digitsArg == null) {
                if (rawNum is Long || rawNum is Int || rawNum is Boolean) toLong(rawNum)
                else BigDecimal(num).setScale(0, RoundingMode.HALF_EVEN).toLong()
            } else {
                val digits = toLong(digitsArg).toInt()
                if (rawNum is Long || rawNum is Int || rawNum is Boolean) {
                    BigDecimal.valueOf(toLong(rawNum)).setScale(digits, RoundingMode.HALF_EVEN).toLong()
                } else {
                    val rounded = BigDecimal(num).setScale(digits, RoundingMode.HALF_EVEN).toDouble()
                    if (rounded == -0.0 && num >= 0.0) 0.0 else rounded
                }
            }
        })

        scope.setLocal("enumerate", PyBuiltinType("enumerate") { args, kwargs ->
            val start = (kwargs["start"] ?: args.getOrNull(1))?.let { toLong(it) } ?: 0L
            val iter = toIterable(args.firstOrNull(), 0, interp).iterator()
            var idx = start
            PyGenerator(object : Iterator<Any?> {
                override fun hasNext(): Boolean = iter.hasNext()
                override fun next(): Any? = PyTuple(listOf(idx++, iter.next()))
            })
        })

        scope.setLocal("zip", PyBuiltinType("zip") { args, kwargs ->
            val strict = isTruthy(kwargs["strict"])
            if (args.isEmpty()) {
                PyGenerator(emptyList())
            } else {
                val iters = args.map { toIterable(it, 0, interp).iterator() }
                PyGenerator(object : Iterator<Any?> {
                    override fun hasNext(): Boolean = if (strict) iters.any { it.hasNext() } else iters.all { it.hasNext() }
                    override fun next(): Any? {
                        if (strict && !iters.all { it.hasNext() }) {
                            throw PyInterpreterException("ValueError: zip() argument has different length under strict=True", 0, "ValueError")
                        }
                        return PyTuple(iters.map { it.next() })
                    }
                })
            }
        })

        scope.setLocal("map", PyBuiltinType("map") { args, _ ->
            val fn = args.firstOrNull() ?: throw PyInterpreterException("TypeError: map() requires a callable", 0, "TypeError")
            val iters = args.drop(1).map { toIterable(it, 0, interp).iterator() }
            if (iters.isEmpty()) {
                PyGenerator(emptyList())
            } else {
                PyGenerator(object : Iterator<Any?> {
                    override fun hasNext(): Boolean = iters.all { it.hasNext() }
                    override fun next(): Any? {
                        interp.checkExecutionLimits(0)
                        val callArgs = iters.map { it.next() }
                        return kotlinx.coroutines.runBlocking { interp.callCallable(fn, callArgs, emptyMap(), 0) }
                    }
                })
            }
        })

        scope.setLocal("filter", PyBuiltinType("filter") { args, _ ->
            val fn = args.firstOrNull()
            val iter = toIterable(args.getOrNull(1), 0, interp).iterator()
            PyGenerator(object : Iterator<Any?> {
                var prepared = false
                var hasNextCached = false
                var nextCached: Any? = null

                private fun advance() {
                    if (prepared) return
                    prepared = true
                    hasNextCached = false
                    while (iter.hasNext()) {
                        interp.checkExecutionLimits(0)
                        val candidate = iter.next()
                        val keep = if (fn == null) isTruthy(candidate) else {
                            isTruthy(kotlinx.coroutines.runBlocking { interp.callCallable(fn, listOf(candidate), emptyMap(), 0) })
                        }
                        if (keep) {
                            nextCached = candidate
                            hasNextCached = true
                            return
                        }
                    }
                }

                override fun hasNext(): Boolean {
                    advance()
                    return hasNextCached
                }

                override fun next(): Any? {
                    advance()
                    if (!hasNextCached) throw NoSuchElementException("StopIteration")
                    prepared = false
                    return nextCached
                }
            })
        })

        scope.setLocal("reversed", PyBuiltinType("reversed") { args, _ ->
            when (val x = args.firstOrNull()) {
                is PyRange -> {
                    if (x.isEmptyRange) PyGenerator(emptyList())
                    else {
                        val lastVal = x.start + (x.sizeLong - 1L) * x.step
                        val revStop = x.start - x.step
                        PyGenerator(PyRange(lastVal, revStop, -x.step).iterator())
                    }
                }
                is String -> PyGenerator(object : Iterator<Any?> {
                    var i = x.length - 1
                    override fun hasNext(): Boolean = i >= 0
                    override fun next(): Any = x[i--].toString()
                })
                is PyBytes -> PyGenerator(object : Iterator<Any?> {
                    var i = x.bytes.size - 1
                    override fun hasNext(): Boolean = i >= 0
                    override fun next(): Any = (x.bytes[i--].toInt() and 0xFF).toLong()
                })
                is PyByteArray -> PyGenerator(object : Iterator<Any?> {
                    var i = x.bytes.size - 1
                    override fun hasNext(): Boolean = i >= 0
                    override fun next(): Any = (x.bytes[i--].toInt() and 0xFF).toLong()
                })
                is List<*> -> PyGenerator(x.asReversed().iterator())
                is PyInstance -> {
                    val revFn = x.fields["__reversed__"] ?: interp.lookupClassMember(x.pyClass, "__reversed__")
                    if (revFn != null) {
                        val res = interp.callCallable(if (revFn is PyFunction) PyBoundMethod(x, revFn) else revFn, emptyList(), emptyMap(), 0)
                        if (res is PyGenerator) res else PyGenerator(toIterable(res, 0, interp).iterator())
                    } else {
                        PyGenerator(toIterable(x, 0, interp).toList().asReversed().iterator())
                    }
                }
                else -> PyGenerator(toIterable(x, 0, interp).toList().asReversed().iterator())
            }
        })

        scope.setLocal("sorted", PyBuiltin("sorted") { args, kwargs ->
            val reverse = isTruthy(kwargs["reverse"])
            val keyFn = kwargs["key"]
            val items = toIterable(args.firstOrNull(), 0, interp).toList()
            val sortedList = if (keyFn != null) {
                val keyed = items.map { it to interp.callCallable(keyFn, listOf(it), emptyMap(), 0) }.toMutableList()
                keyed.sortWith { a, b ->
                    val cmp = compareForSort(a.second, b.second, interp, 0)
                    if (reverse) -cmp else cmp
                }
                keyed.map { it.first }.toMutableList()
            } else {
                items.toMutableList().apply {
                    sortWith { a, b ->
                        val cmp = compareForSort(a, b, interp, 0)
                        if (reverse) -cmp else cmp
                    }
                }
            }
            sortedList
        })

        scope.setLocal("int", PyBuiltinType("int") { args, _ ->
            val x = args.firstOrNull()
            val base = args.getOrNull(1)?.let { toLong(it).toInt() }
            when {
                x == null -> 0L
                x is Number -> x.toLong()
                x is Boolean -> if (x) 1L else 0L
                x is String -> parsePyInt(x, base)
                x is PyBytes -> parsePyInt(String(x.bytes, Charsets.ISO_8859_1), base)
                x is PyByteArray -> parsePyInt(String(x.toByteArray(), Charsets.ISO_8859_1), base)
                x is PyInstance -> {
                    val intFn = x.fields["__int__"] ?: x.pyClass.members["__int__"]
                    if (intFn != null) {
                        val res = interp.callCallable(intFn, if (intFn is PyFunction) listOf(x) else emptyList(), emptyMap(), 0)
                        toLong(res)
                    } else {
                        throw PyInterpreterException("TypeError: int() argument must be a string, a bytes-like object or a real number, not '${x.pyClass.name}'", 0, "TypeError")
                    }
                }
                else -> 0L
            }
        })

        scope.setLocal("float", PyBuiltinType("float") { args, _ ->
            when (val x = args.firstOrNull()) {
                null -> 0.0
                is Number -> x.toDouble()
                is Boolean -> if (x) 1.0 else 0.0
                is String -> parsePyFloat(x)
                is PyBytes -> parsePyFloat(String(x.bytes, Charsets.ISO_8859_1))
                else -> toDouble(x)
            }
        })

        scope.setLocal("complex", PyBuiltinType("complex") { args, _ ->
            when (args.size) {
                0 -> PyComplex(0.0, 0.0)
                1 -> when (val a = args[0]) {
                    is PyComplex -> a
                    is Number -> PyComplex(a.toDouble(), 0.0)
                    is Boolean -> PyComplex(if (a) 1.0 else 0.0, 0.0)
                    is String -> parsePyComplex(a)
                    else -> throw PyInterpreterException("TypeError: complex() argument must be a string or a number", 0, "TypeError")
                }
                else -> {
                    val re = when (val a = args[0]) {
                        is PyComplex -> a
                        is Number -> PyComplex(a.toDouble(), 0.0)
                        is Boolean -> PyComplex(if (a) 1.0 else 0.0, 0.0)
                        is String -> throw PyInterpreterException("TypeError: complex() can't take second arg if first is a string", 0, "TypeError")
                        else -> throw PyInterpreterException("TypeError: complex() first argument must be a number", 0, "TypeError")
                    }
                    val im = when (val b = args[1]) {
                        is PyComplex -> b
                        is Number -> PyComplex(b.toDouble(), 0.0)
                        is Boolean -> PyComplex(if (b) 1.0 else 0.0, 0.0)
                        is String -> throw PyInterpreterException("TypeError: complex() second arg can't be a string", 0, "TypeError")
                        else -> throw PyInterpreterException("TypeError: complex() second argument must be a number", 0, "TypeError")
                    }
                    PyComplex(re.real - im.imag, re.imag + im.real)
                }
            }
        })

        scope.setLocal("str", PyBuiltinType("str") { args, _ ->
            if (args.isEmpty()) "" else interp.formatPyStrAsync(args[0], 0)
        })

        scope.setLocal("repr", PyBuiltin("repr") { args, _ ->
            interp.formatPyReprAsync(args.firstOrNull(), 0)
        })

        scope.setLocal("ascii", PyBuiltin("ascii") { args, _ ->
            formatPyAscii(interp.formatPyReprAsync(args.firstOrNull(), 0), alreadyRepr = true)
        })

        scope.setLocal("format", PyBuiltin("format") { args, _ ->
            val value = args.getOrNull(0)
            val spec = args.getOrNull(1)?.toString() ?: ""
            if (spec.isEmpty()) interp.formatPyStrAsync(value, 0) else formatSpec(value, spec)
        })

        scope.setLocal("bool", PyBuiltinType("bool") { args, _ ->
            isTruthy(args.firstOrNull(), interp)
        })

        scope.setLocal("list", PyBuiltinType("list") { args, _ ->
            if (args.isEmpty()) mutableListOf<Any?>()
            else toIterable(args[0], 0, interp).toMutableList()
        })

        scope.setLocal("tuple", PyBuiltinType("tuple") { args, _ ->
            if (args.isEmpty()) PyTuple(emptyList())
            else PyTuple(toIterable(args[0], 0, interp).toList())
        })

        scope.setLocal("set", PyBuiltinType("set") { args, _ ->
            if (args.isEmpty()) PySet()
            else PySet(LinkedHashSet(toIterable(args[0], 0, interp).toList()))
        })

        scope.setLocal("frozenset", PyBuiltinType("frozenset") { args, _ ->
            if (args.isEmpty()) PyFrozenSet()
            else PyFrozenSet(LinkedHashSet(toIterable(args[0], 0, interp).toList()))
        })

        scope.setLocal("slice", PyBuiltinType("slice") { args, _ ->
            when (args.size) {
                1 -> PySlice(null, args[0], null)
                2 -> PySlice(args[0], args[1], null)
                3 -> PySlice(args[0], args[1], args[2])
                else -> throw PyInterpreterException("TypeError: slice expected 1 to 3 arguments", 0, "TypeError")
            }
        })

        scope.setLocal("object", PyClass("object", emptyList(), linkedMapOf()))

        scope.setLocal("bytes", PyBuiltinType("bytes") { args, _ ->
            val arg = args.firstOrNull()
            when (arg) {
                null -> PyBytes(ByteArray(0))
                is PyBytes -> PyBytes(arg.bytes.copyOf())
                is PyByteArray -> PyBytes(arg.toByteArray())
                is Number -> PyBytes(ByteArray(arg.toInt().coerceAtLeast(0)))
                is String -> {
                    val enc = args.getOrNull(1)?.toString() ?: "utf-8"
                    PyBytes(arg.toByteArray(charset(enc)))
                }
                is Iterable<*> -> PyBytes(arg.map { (toLong(it).toInt() and 0xFF).toByte() }.toByteArray())
                else -> PyBytes(toIterable(arg, 0, interp).map { (toLong(it).toInt() and 0xFF).toByte() }.toByteArray())
            }
        })

        scope.setLocal("bytearray", PyBuiltinType("bytearray") { args, _ ->
            val arg = args.firstOrNull()
            when (arg) {
                null -> PyByteArray()
                is PyByteArray -> PyByteArray(arg.bytes.toMutableList())
                is PyBytes -> PyByteArray(arg.bytes.copyOf())
                is Number -> PyByteArray(ByteArray(arg.toInt().coerceAtLeast(0)))
                is String -> {
                    val enc = args.getOrNull(1)?.toString() ?: "utf-8"
                    PyByteArray(arg.toByteArray(charset(enc)))
                }
                is Iterable<*> -> PyByteArray(arg.map { (toLong(it).toInt() and 0xFF).toByte() }.toMutableList())
                else -> PyByteArray(toIterable(arg, 0, interp).map { (toLong(it).toInt() and 0xFF).toByte() }.toMutableList())
            }
        })

        scope.setLocal("dict", PyBuiltinType("dict") { args, kwargs ->
            val out = linkedMapOf<Any?, Any?>()
            val first = args.firstOrNull()
            when (first) {
                is Map<*, *> -> first.forEach { (k, v) -> out[k] = v }
                is Iterable<*> -> first.forEach { entry ->
                    val pair = (entry as? List<*>) ?: emptyList<Any?>()
                    if (pair.size >= 2) out[pair[0]] = pair[1]
                }
            }
            kwargs.forEach { (k, v) -> out[k] = v }
            out
        })

        scope.setLocal("type", PyBuiltin("type") { args, _ ->
            when (args.size) {
                1 -> {
                    when (val obj = args[0]) {
                        is PyInstance -> obj.pyClass
                        is PyExceptionValue -> PyBuiltinType(obj.typeName) { exArgs, _ ->
                            PyExceptionValue(obj.typeName, exArgs.joinToString(", ") { formatPyStr(it) })
                        }
                        else -> {
                            val tName = pyTypeName(obj)
                            (interp.globals[tName] as? PyBuiltinType) ?: PyBuiltinType(tName) { _, _ -> null }
                        }
                    }
                }
                3 -> {
                    val clsName = args[0]?.toString() ?: ""
                    val bases = toIterable(args[1], 0, interp).filterIsInstance<PyClass>()
                    val dictRaw = args[2] as? Map<*, *> ?: emptyMap<Any?, Any?>()
                    val members = linkedMapOf<String, Any?>()
                    dictRaw.forEach { (k, v) -> if (k != null) members[k.toString()] = v }
                    PyClass(clsName, bases, members)
                }
                else -> throw PyInterpreterException("TypeError: type() takes 1 or 3 arguments", 0, "TypeError")
            }
        })

        scope.setLocal("isinstance", PyBuiltin("isinstance") { args, _ ->
            val obj = args.getOrNull(0)
            val clsArg = args.getOrNull(1)
            val targets = if (clsArg is PyTuple) clsArg.items else listOf(clsArg)
            targets.any { t -> matchesType(obj, t) }
        })

        scope.setLocal("issubclass", PyBuiltin("issubclass") { args, _ ->
            val subCls = args.getOrNull(0)
            val clsArg = args.getOrNull(1)
            val targets = if (clsArg is PyTuple) clsArg.items else listOf(clsArg)
            targets.any { t -> isSubclassOf(subCls, t) }
        })

        scope.setLocal("hasattr", PyBuiltin("hasattr") { args, _ ->
            val obj = args.getOrNull(0)
            val name = args.getOrNull(1)?.toString() ?: ""
            runCatching { interp.resolveAttr(obj, name, 0) }.isSuccess
        })

        scope.setLocal("getattr", PyBuiltin("getattr") { args, _ ->
            val obj = args.getOrNull(0)
            val name = args.getOrNull(1)?.toString() ?: ""
            runCatching { interp.resolveAttr(obj, name, 0) }.getOrElse {
                if (args.size >= 3) args[2]
                else throw PyInterpreterException("AttributeError: '${pyTypeName(obj)}' has no attribute '$name'", 0, "AttributeError")
            }
        })

        scope.setLocal("setattr", PyBuiltin("setattr") { args, _ ->
            val obj = args.getOrNull(0)
            val name = args.getOrNull(1)?.toString() ?: ""
            val value = args.getOrNull(2)
            interp.assignAttr(obj, name, value, 0)
            null
        })

        scope.setLocal("delattr", PyBuiltin("delattr") { args, _ ->
            val obj = args.getOrNull(0)
            val name = args.getOrNull(1)?.toString() ?: ""
            when (obj) {
                is PyInstance -> {
                    if (!obj.fields.containsKey(name)) {
                        throw PyInterpreterException("AttributeError: '${obj.pyClass.name}' object has no attribute '$name'", 0, "AttributeError")
                    }
                    obj.fields.remove(name)
                }
                is PyClass -> if (obj.members.remove(name) == null) {
                    throw PyInterpreterException("AttributeError: type object '${obj.name}' has no attribute '$name'", 0, "AttributeError")
                }
                is PyModule -> if (obj.members.remove(name) == null) {
                    throw PyInterpreterException("AttributeError: module '${obj.name}' has no attribute '$name'", 0, "AttributeError")
                }
                else -> throw PyInterpreterException("AttributeError: '${pyTypeName(obj)}' object has no attribute '$name'", 0, "AttributeError")
            }
            null
        })

        scope.setLocal("dir", PyBuiltin("dir") { args, _ ->
            if (args.isEmpty()) {
                interp.activeScope.locals.keys.sorted().toMutableList()
            } else {
                val names = linkedSetOf<String>()
                when (val obj = args[0]) {
                    is PyModule -> names.addAll(obj.members.keys)
                    is PyClass -> {
                        val q = ArrayDeque<PyClass>()
                        q.add(obj)
                        while (q.isNotEmpty()) {
                            val c = q.removeFirst()
                            names.addAll(c.members.keys)
                            q.addAll(c.bases)
                        }
                    }
                    is PyInstance -> {
                        names.addAll(obj.fields.keys.filterNot { it.startsWith("_lazy_") || it.startsWith("_backing_") })
                        val q = ArrayDeque<PyClass>()
                        q.add(obj.pyClass)
                        while (q.isNotEmpty()) {
                            val c = q.removeFirst()
                            names.addAll(c.members.keys)
                            q.addAll(c.bases)
                        }
                    }
                    is String -> names.addAll(STR_DIR_NAMES)
                    is PyBytes -> names.addAll(BYTES_DIR_NAMES)
                    is PyByteArray -> names.addAll(BYTEARRAY_DIR_NAMES)
                    is MutableList<*> -> names.addAll(LIST_DIR_NAMES)
                    is PyTuple -> names.addAll(TUPLE_DIR_NAMES)
                    is Map<*, *> -> names.addAll(DICT_DIR_NAMES)
                    is PySet -> names.addAll(SET_DIR_NAMES)
                    is PyFrozenSet -> names.addAll(FROZENSET_DIR_NAMES)
                    is PyRange -> names.addAll(listOf("start", "stop", "step", "index", "count"))
                    is PyComplex -> names.addAll(listOf("real", "imag", "conjugate", "from_number"))
                }
                names.sorted().toMutableList()
            }
        })

        scope.setLocal("vars", PyBuiltin("vars") { args, _ ->
            if (args.isEmpty()) {
                LinkedHashMap(interp.activeScope.locals)
            } else {
                when (val obj = args[0]) {
                    is PyInstance -> {
                        val out = linkedMapOf<Any?, Any?>()
                        obj.fields.forEach { (k, v) ->
                            if (!k.startsWith("_lazy_") && !k.startsWith("_backing_")) out[k] = v
                        }
                        out
                    }
                    is PyClass -> LinkedHashMap<Any?, Any?>(obj.members)
                    is PyModule -> LinkedHashMap<Any?, Any?>(obj.members)
                    else -> throw PyInterpreterException("TypeError: vars() argument must have __dict__ attribute", 0, "TypeError")
                }
            }
        })

        scope.setLocal("globals", PyBuiltin("globals") { _, _ ->
            LinkedHashMap<Any?, Any?>(interp.globals)
        })

        scope.setLocal("locals", PyBuiltin("locals") { _, _ ->
            LinkedHashMap<Any?, Any?>(interp.activeScope.locals)
        })

        scope.setLocal("property", PyBuiltin("property") { args, _ ->
            val getter = args.firstOrNull() as? PyFunction
            if (getter != null) PyProperty(getter = getter) else args.firstOrNull()
        })

        scope.setLocal("staticmethod", PyBuiltin("staticmethod") { args, _ ->
            val fn = args.firstOrNull()
            if (fn is PyFunction) fn.copy(isStatic = true) else fn
        })

        scope.setLocal("classmethod", PyBuiltin("classmethod") { args, _ ->
            val fn = args.firstOrNull()
            if (fn is PyFunction) fn.copy(isClassMethod = true) else fn
        })

        scope.setLocal("callable", PyBuiltin("callable") { args, _ ->
            when (val x = args.firstOrNull()) {
                is PyFunction, is PyBuiltin, is PyBoundBuiltin, is PyBuiltinType, is PyClass, is PyBoundMethod, is PyBoundClassMethod -> true
                is PyInstance -> x.fields.containsKey("__call__") || interp.lookupClassMember(x.pyClass, "__call__") != null
                else -> false
            }
        })

        scope.setLocal("chr", PyBuiltin("chr") { args, _ ->
            val cp = toLong(args.firstOrNull()).toInt()
            if (cp < 0 || cp > 0x10FFFF) throw PyInterpreterException("ValueError: chr() arg not in range(0x110000)", 0, "ValueError")
            String(Character.toChars(cp))
        })

        scope.setLocal("ord", PyBuiltin("ord") { args, _ ->
            val s = args.firstOrNull() as? String
                ?: throw PyInterpreterException("TypeError: ord() expected string of length 1", 0, "TypeError")
            if (s.codePointCount(0, s.length) != 1) {
                throw PyInterpreterException("TypeError: ord() expected a character, but string of length ${s.length} found", 0, "TypeError")
            }
            s.codePointAt(0).toLong()
        })

        scope.setLocal("hex", PyBuiltin("hex") { args, _ ->
            val n = toLong(args.firstOrNull())
            if (n < 0) "-0x${(-n).toString(16)}" else "0x${n.toString(16)}"
        })

        scope.setLocal("bin", PyBuiltin("bin") { args, _ ->
            val n = toLong(args.firstOrNull())
            if (n < 0) "-0b${(-n).toString(2)}" else "0b${n.toString(2)}"
        })

        scope.setLocal("oct", PyBuiltin("oct") { args, _ ->
            val n = toLong(args.firstOrNull())
            if (n < 0) "-0o${(-n).toString(8)}" else "0o${n.toString(8)}"
        })

        scope.setLocal("any", PyBuiltin("any") { args, _ ->
            toIterable(args.firstOrNull(), 0, interp).any { isTruthy(it, interp) }
        })

        scope.setLocal("all", PyBuiltin("all") { args, _ ->
            toIterable(args.firstOrNull(), 0, interp).all { isTruthy(it, interp) }
        })

        scope.setLocal("id", PyBuiltin("id") { args, _ ->
            System.identityHashCode(args.firstOrNull()).toLong()
        })

        scope.setLocal("hash", PyBuiltin("hash") { args, _ ->
            (args.firstOrNull()?.hashCode() ?: 0).toLong()
        })

        scope.setLocal("open", PyBuiltin("open") { args, kwargs ->
            val rawArg = args.firstOrNull()
                ?: throw PyInterpreterException("TypeError: open() missing required argument 'file'", 0, "TypeError")
            val pathArg = if (rawArg is PyInstance) {
                (rawArg.fields["_path_str"] ?: rawArg.fields["_path"])?.toString()
                    ?: interp.formatPyStrAsync(rawArg, 0)
            } else {
                rawArg.toString()
            }
            val mode = (args.getOrNull(1) ?: kwargs["mode"])?.toString() ?: "r"
            if (interp.sandboxedExtensionMode) {
                val wantsWrite = mode.any { it == 'w' || it == 'a' || it == 'x' || it == '+' }
                val wantsRead = mode.contains('r') || mode.contains('+')
                if (wantsWrite && !interp.hasExtensionPermission("workspace.write")) {
                    throw PyInterpreterException("PermissionError: Extension lacks 'workspace.write' permission", 0, "PermissionError")
                }
                if (wantsRead && !interp.hasExtensionPermission("workspace.read")) {
                    throw PyInterpreterException("PermissionError: Extension lacks 'workspace.read' permission", 0, "PermissionError")
                }
            }
            val resolvedFile = resolveFile(interp.workspaceDir, pathArg, interp.sandboxedExtensionMode)
            if (mode.startsWith("r") && !resolvedFile.exists()) {
                throw PyInterpreterException("FileNotFoundError: No such file or directory: '$pathArg'", 0, "FileNotFoundError")
            }
            PyFile(resolvedFile, mode)
        })

        scope.setLocal("super", PyBuiltin("super") { args, _ ->
            val explicitCls = args.getOrNull(0) as? PyClass
            val selfObj = (args.getOrNull(1) ?: interp.activeScope.get("self")) as? PyInstance
                ?: throw PyInterpreterException("RuntimeError: super(): no arguments / self not found", 0, "RuntimeError")
            val curCls = explicitCls ?: interp.activeMethodClassStack.lastOrNull() ?: selfObj.pyClass
            val mro = interp.computeMro(selfObj.pyClass)
            val curIdx = mro.indexOfFirst { it === curCls }
            val mroAfter = if (curIdx != -1) mro.drop(curIdx + 1) else curCls.bases
            val base = mroAfter.firstOrNull() ?: PyClass("object", emptyList(), linkedMapOf())
            PySuper(base, selfObj, mroAfter = mroAfter)
        })

        scope.setLocal("__import__", PyBuiltin("__import__") { args, _ ->
            val modName = args.firstOrNull()?.toString()?.trim().orEmpty()
            if (modName.isEmpty()) {
                throw PyInterpreterException("ValueError: Empty module name", 0, "ValueError")
            }
            interp.loadModulePath(modName, 0)
        })

        scope.setLocal("eval", PyBuiltin("eval") { args, _ ->
            if (interp.sandboxedExtensionMode) {
                throw PyInterpreterException("PermissionError: eval() is disabled in sandbox mode", 0, "PermissionError")
            }
            val src = args.getOrNull(0)?.toString()
                ?: throw PyInterpreterException("TypeError: eval() arg 1 must be a string", 0, "TypeError")
            val customGlobals = args.getOrNull(1) as? MutableMap<*, *>
            val customLocals = args.getOrNull(2) as? MutableMap<*, *>
            val evalScope = if (customGlobals != null || customLocals != null) {
                @Suppress("UNCHECKED_CAST")
                val gScope = if (customGlobals != null) {
                    PyScope(locals = customGlobals as MutableMap<String, Any?>, parent = null)
                } else {
                    interp.activeScope.root()
                }
                if (customLocals != null && customLocals !== customGlobals) {
                    @Suppress("UNCHECKED_CAST")
                    PyScope(locals = customLocals as MutableMap<String, Any?>, parent = gScope)
                } else gScope
            } else {
                interp.activeScope
            }
            val lines = PyLexer.splitLogicalLines(src)
            if (lines.isEmpty()) throw PyInterpreterException("SyntaxError: invalid syntax in eval()", 0, "SyntaxError")
            val tokens = lines.flatMap { it.tokens }
            interp.evaluator.evalExprTokens(tokens, evalScope, 0)
        })

        scope.setLocal("exec", PyBuiltin("exec") { args, _ ->
            if (interp.sandboxedExtensionMode) {
                throw PyInterpreterException("PermissionError: exec() is disabled in sandbox mode", 0, "PermissionError")
            }
            val src = args.getOrNull(0)?.toString()
                ?: throw PyInterpreterException("TypeError: exec() arg 1 must be a string", 0, "TypeError")
            val customGlobals = args.getOrNull(1) as? MutableMap<*, *>
            val customLocals = args.getOrNull(2) as? MutableMap<*, *>
            val execScope = if (customGlobals != null || customLocals != null) {
                @Suppress("UNCHECKED_CAST")
                val gScope = if (customGlobals != null) {
                    PyScope(locals = customGlobals as MutableMap<String, Any?>, parent = interp.activeScope.root())
                } else {
                    interp.activeScope
                }
                if (customLocals != null && customLocals !== customGlobals) {
                    @Suppress("UNCHECKED_CAST")
                    PyScope(locals = customLocals as MutableMap<String, Any?>, parent = gScope)
                } else gScope
            } else {
                interp.activeScope
            }
            val stmts = PyParser.parse(src)
            interp.execBlock(stmts, execScope, "<string>", "")
            null
        })

        scope.setLocal("Ellipsis", PyEllipsis)

        val exceptionNames = listOf(
            "BaseException", "Exception", "ArithmeticError", "BufferError", "LookupError",
            "AssertionError", "AttributeError", "EOFError", "FloatingPointError", "GeneratorExit",
            "ImportError", "ModuleNotFoundError", "IndexError", "KeyError", "KeyboardInterrupt",
            "MemoryError", "NameError", "NotImplementedError", "OSError", "IOError", "EnvironmentError",
            "OverflowError", "RecursionError", "ReferenceError", "RuntimeError", "StopIteration",
            "StopAsyncIteration", "SyntaxError", "IndentationError", "TabError", "SystemError",
            "SystemExit", "TypeError", "UnboundLocalError", "UnicodeError", "UnicodeDecodeError",
            "UnicodeEncodeError", "UnicodeTranslateError", "ValueError", "ZeroDivisionError",
            "BlockingIOError", "ChildProcessError", "ConnectionError", "BrokenPipeError",
            "ConnectionAbortedError", "ConnectionRefusedError", "ConnectionResetError",
            "FileExistsError", "FileNotFoundError", "InterruptedError", "IsADirectoryError",
            "NotADirectoryError", "PermissionError", "ProcessLookupError", "TimeoutError",
            "Warning", "UserWarning", "DeprecationWarning", "PendingDeprecationWarning",
            "SyntaxWarning", "RuntimeWarning", "FutureWarning", "ImportWarning",
            "UnicodeWarning", "BytesWarning", "EncodingWarning", "ResourceWarning"
        )
        exceptionNames.forEach { exName ->
            scope.setLocal(exName, PyBuiltinType(exName) { args, _ ->
                PyExceptionValue(exName, args.joinToString(", ") { formatPyStr(it) })
            })
        }
    }

    private val EXCEPTION_PARENTS = mapOf(
        "Exception" to "BaseException",
        "GeneratorExit" to "BaseException",
        "KeyboardInterrupt" to "BaseException",
        "SystemExit" to "BaseException",
        "ArithmeticError" to "Exception",
        "AssertionError" to "Exception",
        "AttributeError" to "Exception",
        "BufferError" to "Exception",
        "EOFError" to "Exception",
        "ImportError" to "Exception",
        "LookupError" to "Exception",
        "MemoryError" to "Exception",
        "NameError" to "Exception",
        "OSError" to "Exception",
        "IOError" to "OSError",
        "EnvironmentError" to "OSError",
        "ReferenceError" to "Exception",
        "RuntimeError" to "Exception",
        "StopIteration" to "Exception",
        "StopAsyncIteration" to "Exception",
        "SyntaxError" to "Exception",
        "SystemError" to "Exception",
        "TypeError" to "Exception",
        "ValueError" to "Exception",
        "Warning" to "Exception",
        "FloatingPointError" to "ArithmeticError",
        "OverflowError" to "ArithmeticError",
        "ZeroDivisionError" to "ArithmeticError",
        "ModuleNotFoundError" to "ImportError",
        "IndexError" to "LookupError",
        "KeyError" to "LookupError",
        "UnboundLocalError" to "NameError",
        "BlockingIOError" to "OSError",
        "ChildProcessError" to "OSError",
        "ConnectionError" to "OSError",
        "BrokenPipeError" to "ConnectionError",
        "ConnectionAbortedError" to "ConnectionError",
        "ConnectionRefusedError" to "ConnectionError",
        "ConnectionResetError" to "ConnectionError",
        "FileExistsError" to "OSError",
        "FileNotFoundError" to "OSError",
        "InterruptedError" to "OSError",
        "IsADirectoryError" to "OSError",
        "NotADirectoryError" to "OSError",
        "PermissionError" to "OSError",
        "ProcessLookupError" to "OSError",
        "TimeoutError" to "OSError",
        "NotImplementedError" to "RuntimeError",
        "RecursionError" to "RuntimeError",
        "IndentationError" to "SyntaxError",
        "TabError" to "IndentationError",
        "UnicodeError" to "ValueError",
        "UnicodeDecodeError" to "UnicodeError",
        "UnicodeEncodeError" to "UnicodeError",
        "UnicodeTranslateError" to "UnicodeError",
        "JSONDecodeError" to "ValueError",
        "StatisticsError" to "ValueError",
        "PackageNotFoundError" to "Exception",
        "UserWarning" to "Warning",
        "DeprecationWarning" to "Warning",
        "PendingDeprecationWarning" to "Warning",
        "SyntaxWarning" to "Warning",
        "RuntimeWarning" to "Warning",
        "FutureWarning" to "Warning",
        "ImportWarning" to "Warning",
        "UnicodeWarning" to "Warning",
        "BytesWarning" to "Warning",
        "EncodingWarning" to "Warning",
        "ResourceWarning" to "Warning"
    )

    fun matchesExceptionTypeName(errType: String, targetType: String): Boolean {
        if (errType == targetType) return true
        val normErr = when (errType) {
            "IOError", "EnvironmentError" -> "OSError"
            else -> errType
        }
        val normTarget = when (targetType) {
            "IOError", "EnvironmentError" -> "OSError"
            else -> targetType
        }
        var cur: String? = normErr
        var guard = 0
        while (cur != null && guard++ < 16) {
            if (cur == normTarget) return true
            cur = EXCEPTION_PARENTS[cur]
        }
        return false
    }

    private fun isSubclassOf(subCls: Any?, targetType: Any?): Boolean {
        if (subCls is PyClass && targetType is PyClass) {
            val queue = ArrayDeque<PyClass>()
            queue.add(subCls)
            while (queue.isNotEmpty()) {
                val c = queue.removeFirst()
                if (c === targetType || c.name == targetType.name) return true
                queue.addAll(c.bases)
            }
            return false
        }
        if (subCls is PyClass && targetType is PyBuiltinType) {
            val queue = ArrayDeque<PyClass>()
            queue.add(subCls)
            while (queue.isNotEmpty()) {
                val c = queue.removeFirst()
                if (c.builtinBases.any { b -> b == targetType.name || matchesExceptionTypeName(b, targetType.name) }) {
                    return true
                }
                queue.addAll(c.bases)
            }
            return false
        }
        if (subCls is PyBuiltinType && targetType is PyBuiltinType) {
            return subCls.name == targetType.name ||
                (subCls.name == "bool" && targetType.name == "int") ||
                matchesExceptionTypeName(subCls.name, targetType.name)
        }
        return false
    }

    private fun matchesType(obj: Any?, targetType: Any?): Boolean {
        if (targetType is PyClass) {
            if (targetType.name == "object") return true
            when (targetType.name) {
                "Iterable" -> return obj is String || obj is List<*> || obj is Map<*, *> || obj is PySet ||
                    obj is PyFrozenSet || obj is PyRange || obj is PyBytes || obj is PyByteArray || obj is PyGenerator ||
                    (obj is PyInstance && (obj.fields.containsKey("__iter__") || obj.pyClass.members.containsKey("__iter__")))
                "Iterator" -> return obj is PyGenerator ||
                    (obj is PyInstance && (obj.fields.containsKey("__next__") || obj.pyClass.members.containsKey("__next__")))
                "Sequence" -> return obj is String || obj is List<*> || obj is PyTuple || obj is PyRange || obj is PyBytes || obj is PyByteArray
                "MutableSequence" -> return obj is MutableList<*> || obj is PyByteArray
                "Mapping" -> return obj is Map<*, *>
                "MutableMapping" -> return obj is MutableMap<*, *>
                "Set" -> return obj is PySet || obj is PyFrozenSet
                "MutableSet" -> return obj is PySet
                "Collection" -> return obj is String || obj is List<*> || obj is Map<*, *> || obj is PySet ||
                    obj is PyFrozenSet || obj is PyRange || obj is PyBytes || obj is PyByteArray
                "Sized" -> return obj is String || obj is List<*> || obj is Map<*, *> || obj is PySet ||
                    obj is PyFrozenSet || obj is PyRange || obj is PyBytes || obj is PyByteArray ||
                    (obj is PyInstance && (obj.fields.containsKey("__len__") || obj.pyClass.members.containsKey("__len__")))
                "Container" -> return obj is String || obj is List<*> || obj is Map<*, *> || obj is PySet ||
                    obj is PyFrozenSet || obj is PyRange || obj is PyBytes || obj is PyByteArray ||
                    (obj is PyInstance && (obj.fields.containsKey("__contains__") || obj.pyClass.members.containsKey("__contains__")))
                "Callable" -> return obj is PyFunction || obj is PyBuiltin || obj is PyBuiltinType || obj is PyClass ||
                    obj is PyBoundMethod || obj is PyBoundClassMethod || obj is PyBoundBuiltin ||
                    (obj is PyInstance && (obj.fields.containsKey("__call__") || obj.pyClass.members.containsKey("__call__")))
                "Hashable" -> return obj == null || obj is Boolean || obj is Number || obj is String ||
                    obj is PyBytes || obj is PyFrozenSet || obj is PyRange || obj is PyComplex ||
                    (obj is PyTuple && obj.items.all { matchesType(it, targetType) })
                "ByteString" -> return obj is PyBytes || obj is PyByteArray
                "Number" -> return obj is Long || obj is Int || obj is Double || obj is Float || obj is Boolean || obj is PyComplex || obj is java.math.BigInteger
                "Complex" -> return obj is Long || obj is Int || obj is Double || obj is Float || obj is Boolean || obj is PyComplex || obj is java.math.BigInteger
                "Real" -> return obj is Long || obj is Int || obj is Double || obj is Float || obj is Boolean || obj is java.math.BigInteger
                "Rational" -> return obj is Long || obj is Int || obj is Boolean || obj is java.math.BigInteger || (obj is PyInstance && obj.pyClass.name == "Fraction")
                "Integral" -> return obj is Long || obj is Int || obj is Boolean || obj is java.math.BigInteger
            }
            if (obj is PyExceptionValue && obj.pyClass != null) {
                return isSubclassOf(obj.pyClass, targetType)
            }
            if (obj !is PyInstance) return false
            return isSubclassOf(obj.pyClass, targetType)
        }
        if (targetType is PyBuiltinType) {
            return when (targetType.name) {
                "int" -> obj is Long || obj is Int || obj is Boolean
                "float" -> obj is Double || obj is Float
                "complex" -> obj is PyComplex
                "str" -> obj is String
                "bytes" -> obj is PyBytes
                "bytearray" -> obj is PyByteArray
                "bool" -> obj is Boolean
                "list" -> obj is MutableList<*>
                "tuple" -> obj is PyTuple
                "dict" -> obj is Map<*, *>
                "set" -> obj is PySet
                "frozenset" -> obj is PyFrozenSet
                "range" -> obj is PyRange
                "slice" -> obj is PySlice
                else -> if (obj is PyExceptionValue) {
                    (obj.pyClass != null && isSubclassOf(obj.pyClass, targetType)) ||
                        matchesExceptionTypeName(obj.typeName, targetType.name)
                } else false
            }
        }
        return false
    }

    fun createStdlibModule(name: String, workspaceDir: File?, interp: PythonInterpreter): PyModule? {
        return when (name) {
            "math" -> PyModule("math", linkedMapOf(
                "pi" to PI,
                "e" to kotlin.math.E,
                "tau" to 2.0 * PI,
                "inf" to Double.POSITIVE_INFINITY,
                "nan" to Double.NaN,
                "sqrt" to PyBuiltin("sqrt") { args, _ -> sqrt(toDouble(args.firstOrNull())) },
                "sin" to PyBuiltin("sin") { args, _ -> sin(toDouble(args.firstOrNull())) },
                "cos" to PyBuiltin("cos") { args, _ -> cos(toDouble(args.firstOrNull())) },
                "tan" to PyBuiltin("tan") { args, _ -> tan(toDouble(args.firstOrNull())) },
                "asin" to PyBuiltin("asin") { args, _ -> asin(toDouble(args.firstOrNull())) },
                "acos" to PyBuiltin("acos") { args, _ -> acos(toDouble(args.firstOrNull())) },
                "atan" to PyBuiltin("atan") { args, _ -> atan(toDouble(args.firstOrNull())) },
                "atan2" to PyBuiltin("atan2") { args, _ -> atan2(toDouble(args[0]), toDouble(args[1])) },
                "floor" to PyBuiltin("floor") { args, _ -> floor(toDouble(args.firstOrNull())).toLong() },
                "ceil" to PyBuiltin("ceil") { args, _ -> ceil(toDouble(args.firstOrNull())).toLong() },
                "trunc" to PyBuiltin("trunc") { args, _ -> toDouble(args.firstOrNull()).toLong() },
                "fabs" to PyBuiltin("fabs") { args, _ -> abs(toDouble(args.firstOrNull())) },
                "pow" to PyBuiltin("pow") { args, _ -> toDouble(args[0]).pow(toDouble(args[1])) },
                "exp" to PyBuiltin("exp") { args, _ -> exp(toDouble(args.firstOrNull())) },
                "log" to PyBuiltin("log") { args, _ ->
                    val v = ln(toDouble(args[0]))
                    if (args.size > 1) v / ln(toDouble(args[1])) else v
                },
                "log2" to PyBuiltin("log2") { args, _ -> log2(toDouble(args.firstOrNull())) },
                "log10" to PyBuiltin("log10") { args, _ -> log10(toDouble(args.firstOrNull())) },
                "radians" to PyBuiltin("radians") { args, _ -> Math.toRadians(toDouble(args.firstOrNull())) },
                "degrees" to PyBuiltin("degrees") { args, _ -> Math.toDegrees(toDouble(args.firstOrNull())) },
                "isnan" to PyBuiltin("isnan") { args, _ -> toDouble(args.firstOrNull()).isNaN() },
                "isinf" to PyBuiltin("isinf") { args, _ -> toDouble(args.firstOrNull()).isInfinite() },
                "factorial" to PyBuiltin("factorial") { args, _ ->
                    val n = toLong(args.firstOrNull()).coerceIn(0, 20)
                    var res = 1L
                    for (k in 2..n) res *= k
                    res
                },
                "gcd" to PyBuiltin("gcd") { args, _ ->
                    var acc = 0L
                    for (arg in args) {
                        var a = abs(acc)
                        var b = abs(toLong(arg))
                        while (b != 0L) {
                            val t = b; b = a % b; a = t
                        }
                        acc = a
                    }
                    acc
                },
                "lcm" to PyBuiltin("lcm") { args, _ ->
                    if (args.isEmpty()) 1L
                    else {
                        var acc = abs(toLong(args[0]))
                        for (idx in 1 until args.size) {
                            val b = abs(toLong(args[idx]))
                            if (acc == 0L || b == 0L) {
                                acc = 0L
                            } else {
                                var ga = acc; var gb = b
                                while (gb != 0L) { val t = gb; gb = ga % gb; ga = t }
                                acc = (acc / ga) * b
                            }
                        }
                        acc
                    }
                },
                "comb" to PyBuiltin("comb") { args, _ ->
                    val n = toLong(args.getOrNull(0))
                    val k = toLong(args.getOrNull(1))
                    if (n < 0 || k < 0) throw PyInterpreterException("ValueError: n and k must be non-negative", 0, "ValueError")
                    if (k > n) 0L else {
                        val kk = minOf(k, n - k)
                        var res = 1L
                        for (i in 1..kk) {
                            res = res * (n - kk + i) / i
                        }
                        res
                    }
                },
                "perm" to PyBuiltin("perm") { args, _ ->
                    val n = toLong(args.getOrNull(0))
                    val k = args.getOrNull(1)?.let { toLong(it) } ?: n
                    if (n < 0 || k < 0) throw PyInterpreterException("ValueError: n and k must be non-negative", 0, "ValueError")
                    if (k > n) 0L else {
                        var res = 1L
                        for (i in 0 until k.toInt()) res *= (n - i)
                        res
                    }
                },
                "hypot" to PyBuiltin("hypot") { args, _ ->
                    var sq = 0.0
                    for (arg in args) {
                        val v = toDouble(arg)
                        sq += v * v
                    }
                    sqrt(sq)
                },
                "isclose" to PyBuiltin("isclose") { args, kwargs ->
                    val a = toDouble(args.getOrNull(0))
                    val b = toDouble(args.getOrNull(1))
                    val relTol = kwargs["rel_tol"]?.let { toDouble(it) } ?: 1e-9
                    val absTol = kwargs["abs_tol"]?.let { toDouble(it) } ?: 0.0
                    a == b || abs(a - b) <= maxOf(relTol * maxOf(abs(a), abs(b)), absTol)
                },
                "copysign" to PyBuiltin("copysign") { args, _ ->
                    Math.copySign(toDouble(args.getOrNull(0)), toDouble(args.getOrNull(1)))
                },
                "fsum" to PyBuiltin("fsum") { args, _ ->
                    toIterable(args.firstOrNull(), 0, interp).sumOf { toDouble(it) }
                },
                "isqrt" to PyBuiltin("isqrt") { args, _ ->
                    val n = toLong(args.firstOrNull())
                    if (n < 0L) throw PyInterpreterException("ValueError: isqrt() argument must be nonnegative", 0, "ValueError")
                    if (n < 2L) n else {
                        var low = 1L
                        var high = minOf(n, 3037000499L)
                        while (low <= high) {
                            val mid = (low + high) ushr 1
                            val sq = mid * mid
                            if (sq == n) return@PyBuiltin mid
                            if (sq < n) low = mid + 1L else high = mid - 1L
                        }
                        high
                    }
                },
                "cbrt" to PyBuiltin("cbrt") { args, _ -> Math.cbrt(toDouble(args.firstOrNull())) },
                "isfinite" to PyBuiltin("isfinite") { args, _ -> toDouble(args.firstOrNull()).isFinite() },
                "remainder" to PyBuiltin("remainder") { args, _ ->
                    Math.IEEEremainder(toDouble(args.getOrNull(0)), toDouble(args.getOrNull(1)))
                },
                "dist" to PyBuiltin("dist") { args, _ ->
                    val p = toIterable(args.getOrNull(0), 0, interp).map { toDouble(it) }
                    val q = toIterable(args.getOrNull(1), 0, interp).map { toDouble(it) }
                    if (p.size != q.size) throw PyInterpreterException("ValueError: both points must have the same number of dimensions", 0, "ValueError")
                    var sq = 0.0
                    for (i in p.indices) {
                        val d = p[i] - q[i]
                        sq += d * d
                    }
                    sqrt(sq)
                },
                "prod" to PyBuiltin("prod") { args, kwargs ->
                    val items = toIterable(args.getOrNull(0), 0, interp).toList()
                    var acc: Any? = kwargs["start"] ?: 1L
                    for (item in items) {
                        acc = PythonStdlib.run {
                            if (acc is Double || item is Double) toDouble(acc) * toDouble(item)
                            else toLong(acc) * toLong(item)
                        }
                    }
                    acc
                }
            ))

            "json" -> PyModule("json", linkedMapOf(
                "dumps" to PyBuiltin("dumps") { args, kwargs ->
                    val indent = (kwargs["indent"] as? Number)?.toInt()
                    val sortKeys = isTruthy(kwargs["sort_keys"])
                    val ensureAscii = if (kwargs.containsKey("ensure_ascii")) isTruthy(kwargs["ensure_ascii"]) else true
                    val sepTuple = kwargs["separators"] as? List<*>
                    val itemSep = sepTuple?.getOrNull(0)?.toString() ?: ", "
                    val keySep = sepTuple?.getOrNull(1)?.toString() ?: ": "
                    toJsonText(args.firstOrNull(), indent, sortKeys, itemSep, keySep, 0, ensureAscii)
                },
                "loads" to PyBuiltin("loads") { args, _ ->
                    parseJsonText(args.firstOrNull()?.toString() ?: "null")
                },
                "dump" to PyBuiltin("dump") { args, kwargs ->
                    val obj = args.getOrNull(0)
                    val fp = args.getOrNull(1)
                    val indent = (kwargs["indent"] as? Number)?.toInt()
                    val sortKeys = isTruthy(kwargs["sort_keys"])
                    val ensureAscii = if (kwargs.containsKey("ensure_ascii")) isTruthy(kwargs["ensure_ascii"]) else true
                    val text = toJsonText(obj, indent, sortKeys, ensureAscii = ensureAscii)
                    when (fp) {
                        is PyFile -> fp.writeText(text)
                        is PyInstance -> {
                            val wFn = fp.fields["write"] ?: interp.lookupClassMember(fp.pyClass, "write")
                            if (wFn != null) interp.callCallable(wFn, listOf(text), emptyMap(), 0)
                        }
                    }
                    null
                },
                "load" to PyBuiltin("load") { args, _ ->
                    val raw = when (val fp = args.firstOrNull()) {
                        is PyFile -> fp.readAll()
                        is PyInstance -> {
                            val rFn = fp.fields["read"] ?: interp.lookupClassMember(fp.pyClass, "read")
                            if (rFn != null) interp.callCallable(rFn, emptyList(), emptyMap(), 0)?.toString() ?: "null" else "null"
                        }
                        else -> "null"
                    }
                    parseJsonText(raw)
                }
            ))

            "random" -> PyModule("random", linkedMapOf(
                "randint" to PyBuiltin("randint") { args, _ ->
                    val a = toLong(args[0]); val b = toLong(args[1])
                    (a..b).random()
                },
                "randrange" to PyBuiltin("randrange") { args, _ ->
                    val a = if (args.size == 1) 0L else toLong(args[0])
                    val b = if (args.size == 1) toLong(args[0]) else toLong(args[1])
                    (a until b).random()
                },
                "random" to PyBuiltin("random") { _, _ -> kotlin.random.Random.nextDouble() },
                "uniform" to PyBuiltin("uniform") { args, _ ->
                    val a = toDouble(args[0]); val b = toDouble(args[1])
                    a + kotlin.random.Random.nextDouble() * (b - a)
                },
                "choice" to PyBuiltin("choice") { args, _ ->
                    val list = toIterable(args.firstOrNull(), 0).toList()
                    if (list.isEmpty()) throw PyInterpreterException("IndexError: Cannot choose from an empty sequence", 0, "IndexError")
                    list.random()
                },
                "sample" to PyBuiltin("sample") { args, _ ->
                    val list = toIterable(args[0], 0).toList()
                    val k = toLong(args[1]).toInt().coerceIn(0, list.size)
                    list.shuffled().take(k).toMutableList()
                },
                "shuffle" to PyBuiltin("shuffle") { args, _ ->
                    @Suppress("UNCHECKED_CAST")
                    (args.firstOrNull() as? MutableList<Any?>)?.shuffle()
                    null
                },
                "seed" to PyBuiltin("seed") { _, _ -> null }
            ))

            "time" -> PyModule("time", linkedMapOf(
                "time" to PyBuiltin("time") { _, _ -> System.currentTimeMillis() / 1000.0 },
                "monotonic" to PyBuiltin("monotonic") { _, _ -> System.nanoTime() / 1_000_000_000.0 },
                "perf_counter" to PyBuiltin("perf_counter") { _, _ -> System.nanoTime() / 1_000_000_000.0 },
                "sleep" to PyBuiltin("sleep") { args, _ ->
                    val ms = (toDouble(args.firstOrNull()) * 1000).toLong().coerceIn(0, 5000)
                    val remaining = interp.remainingTimeBudgetMs()
                    if (remaining != null && ms > remaining) {
                        throw PyInterpreterException(
                            "TimeoutError: time.sleep(${ms}ms) exceeds remaining execution time budget",
                            0,
                            "TimeoutError"
                        )
                    }
                    kotlinx.coroutines.delay(ms)
                    interp.checkExecutionLimits(0)
                    null
                }
            ))

            "datetime" -> createDatetimeModule()
            "re" -> createReModule(interp)
            "string" -> {
                val templateCls = PyClass("Template", emptyList(), linkedMapOf())
                val tplRegex = Regex("""\$(\$|(?:\{([_A-Za-z][_A-Za-z0-9]*)\})|([_A-Za-z][_A-Za-z0-9]*))""")
                templateCls.members["__call_override__"] = PyBuiltin("Template") { args, _ ->
                    val tplStr = args.firstOrNull()?.toString() ?: ""
                    fun render(mArgs: List<Any?>, mKwargs: Map<String, Any?>, safe: Boolean): String {
                        val mapping = LinkedHashMap<String, Any?>()
                        (mArgs.firstOrNull() as? Map<*, *>)?.forEach { (k, v) -> mapping[k.toString()] = v }
                        mKwargs.forEach { (k, v) -> mapping[k] = v }
                        return tplRegex.replace(tplStr) { m ->
                            val raw = m.groupValues[1]
                            if (raw == "$") "$"
                            else {
                                val key = m.groupValues[2].ifEmpty { m.groupValues[3] }
                                if (mapping.containsKey(key)) formatPyStr(mapping[key])
                                else if (safe) m.value
                                else throw PyInterpreterException("KeyError: '$key'", 0, "KeyError")
                            }
                        }
                    }
                    PyInstance(templateCls, linkedMapOf(
                        "template" to tplStr,
                        "substitute" to PyBuiltin("substitute") { mArgs, mKwargs -> render(mArgs, mKwargs, safe = false) },
                        "safe_substitute" to PyBuiltin("safe_substitute") { mArgs, mKwargs -> render(mArgs, mKwargs, safe = true) }
                    ))
                }
                PyModule("string", linkedMapOf(
                    "ascii_lowercase" to "abcdefghijklmnopqrstuvwxyz",
                    "ascii_uppercase" to "ABCDEFGHIJKLMNOPQRSTUVWXYZ",
                    "ascii_letters" to "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ",
                    "digits" to "0123456789",
                    "hexdigits" to "0123456789abcdefABCDEF",
                    "punctuation" to "!\"#\$%&'()*+,-./:;<=>?@[\\]^_`{|}~",
                    "whitespace" to " \t\n\r",
                    "Template" to templateCls,
                    "capwords" to PyBuiltin("capwords") { args, _ ->
                        val s = args.firstOrNull()?.toString() ?: ""
                        val sep = args.getOrNull(1)?.toString()
                        val parts = if (sep == null) s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() } else s.split(sep)
                        parts.joinToString(sep ?: " ") { w ->
                            if (w.isEmpty()) w else w[0].uppercaseChar() + w.substring(1).lowercase()
                        }
                    }
                ))
            }

            "hashlib" -> PyModule("hashlib", linkedMapOf(
                "md5" to PyBuiltin("md5") { args, _ -> hashInstance("MD5", args.firstOrNull()) },
                "sha1" to PyBuiltin("sha1") { args, _ -> hashInstance("SHA-1", args.firstOrNull()) },
                "sha256" to PyBuiltin("sha256") { args, _ -> hashInstance("SHA-256", args.firstOrNull()) },
                "sha512" to PyBuiltin("sha512") { args, _ -> hashInstance("SHA-512", args.firstOrNull()) }
            ))

            "base64" -> PyModule("base64", linkedMapOf(
                "b64encode" to PyBuiltin("b64encode") { args, _ ->
                    val raw = when (val arg = args.firstOrNull()) {
                        is PyBytes -> arg.bytes
                        is PyByteArray -> arg.toByteArray()
                        else -> arg?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    }
                    PyBytes(Base64.getEncoder().encode(raw))
                },
                "b64decode" to PyBuiltin("b64decode") { args, _ ->
                    val raw = when (val arg = args.firstOrNull()) {
                        is PyBytes -> arg.bytes
                        is PyByteArray -> arg.toByteArray()
                        else -> arg?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    }
                    PyBytes(Base64.getDecoder().decode(raw))
                },
                "urlsafe_b64encode" to PyBuiltin("urlsafe_b64encode") { args, _ ->
                    val raw = when (val arg = args.firstOrNull()) {
                        is PyBytes -> arg.bytes
                        is PyByteArray -> arg.toByteArray()
                        else -> arg?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    }
                    PyBytes(Base64.getUrlEncoder().encode(raw))
                },
                "urlsafe_b64decode" to PyBuiltin("urlsafe_b64decode") { args, _ ->
                    val raw = when (val arg = args.firstOrNull()) {
                        is PyBytes -> arg.bytes
                        is PyByteArray -> arg.toByteArray()
                        else -> arg?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    }
                    PyBytes(Base64.getUrlDecoder().decode(raw))
                },
                "b16encode" to PyBuiltin("b16encode") { args, _ ->
                    val raw = when (val arg = args.firstOrNull()) {
                        is PyBytes -> arg.bytes
                        is PyByteArray -> arg.toByteArray()
                        else -> arg?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    }
                    PyBytes(raw.joinToString("") { "%02X".format(Locale.ROOT, it) }.toByteArray(Charsets.US_ASCII))
                },
                "b16decode" to PyBuiltin("b16decode") { args, kwargs ->
                    val casefold = isTruthy(kwargs["casefold"] ?: args.getOrNull(1))
                    val rawStr = when (val arg = args.firstOrNull()) {
                        is PyBytes -> String(arg.bytes, Charsets.US_ASCII)
                        is PyByteArray -> String(arg.toByteArray(), Charsets.US_ASCII)
                        else -> arg?.toString() ?: ""
                    }.let { if (casefold) it.uppercase(Locale.ROOT) else it }
                    val out = ByteArray(rawStr.length / 2) { i ->
                        rawStr.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                    }
                    PyBytes(out)
                },
                "b32encode" to PyBuiltin("b32encode") { args, _ ->
                    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
                    val raw = when (val arg = args.firstOrNull()) {
                        is PyBytes -> arg.bytes
                        is PyByteArray -> arg.toByteArray()
                        else -> arg?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    }
                    val sb = StringBuilder()
                    var i = 0
                    while (i < raw.size) {
                        val b0 = raw[i].toInt() and 0xFF
                        val b1 = if (i + 1 < raw.size) raw[i + 1].toInt() and 0xFF else 0
                        val b2 = if (i + 2 < raw.size) raw[i + 2].toInt() and 0xFF else 0
                        val b3 = if (i + 3 < raw.size) raw[i + 3].toInt() and 0xFF else 0
                        val b4 = if (i + 4 < raw.size) raw[i + 4].toInt() and 0xFF else 0
                        val rem = raw.size - i
                        sb.append(alphabet[(b0 ushr 3) and 0x1F])
                        sb.append(alphabet[((b0 shl 2) or (b1 ushr 6)) and 0x1F])
                        sb.append(if (rem >= 2) alphabet[(b1 ushr 1) and 0x1F] else '=')
                        sb.append(if (rem >= 2) alphabet[((b1 shl 4) or (b2 ushr 4)) and 0x1F] else '=')
                        sb.append(if (rem >= 3) alphabet[((b2 shl 1) or (b3 ushr 7)) and 0x1F] else '=')
                        sb.append(if (rem >= 4) alphabet[(b3 ushr 2) and 0x1F] else '=')
                        sb.append(if (rem >= 4) alphabet[((b3 shl 3) or (b4 ushr 5)) and 0x1F] else '=')
                        sb.append(if (rem >= 5) alphabet[b4 and 0x1F] else '=')
                        i += 5
                    }
                    PyBytes(sb.toString().toByteArray(Charsets.US_ASCII))
                },
                "b32decode" to PyBuiltin("b32decode") { args, kwargs ->
                    val casefold = isTruthy(kwargs["casefold"] ?: args.getOrNull(1))
                    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
                    val rawStr = when (val arg = args.firstOrNull()) {
                        is PyBytes -> String(arg.bytes, Charsets.US_ASCII)
                        is PyByteArray -> String(arg.toByteArray(), Charsets.US_ASCII)
                        else -> arg?.toString() ?: ""
                    }.let { if (casefold) it.uppercase() else it }.trimEnd('=')
                    val out = java.io.ByteArrayOutputStream()
                    var buffer = 0
                    var bitsLeft = 0
                    for (c in rawStr) {
                        val idx = alphabet.indexOf(c)
                        if (idx < 0) continue
                        buffer = (buffer shl 5) or idx
                        bitsLeft += 5
                        if (bitsLeft >= 8) {
                            bitsLeft -= 8
                            out.write((buffer ushr bitsLeft) and 0xFF)
                        }
                    }
                    PyBytes(out.toByteArray())
                }
            ))

            "sys" -> {
                val stdinObj = PyInstance(PyClass("TextIOWrapper", emptyList(), linkedMapOf()), linkedMapOf(
                    "readline" to PyBuiltin("readline") { args, _ ->
                        val size = args.firstOrNull()?.let { toLong(it).toInt() } ?: -1
                        val line = runCatching { interp.consumeInputLine("") }.getOrElse { return@PyBuiltin "" }
                        val full = "$line\n"
                        if (size in 0 until full.length) full.substring(0, size) else full
                    },
                    "read" to PyBuiltin("read") { _, _ ->
                        val lines = mutableListOf<String>()
                        while (true) {
                            val next = runCatching { interp.consumeInputLine("") }.getOrNull() ?: break
                            lines.add("$next\n")
                        }
                        lines.joinToString("")
                    },
                    "readlines" to PyBuiltin("readlines") { _, _ ->
                        val lines = mutableListOf<Any?>()
                        while (true) {
                            val next = runCatching { interp.consumeInputLine("") }.getOrNull() ?: break
                            lines.add("$next\n")
                        }
                        lines
                    },
                    "isatty" to PyBuiltin("isatty") { _, _ -> interp.hasInteractiveInput }
                ))
                val stdoutObj = PyInstance(PyClass("TextIOWrapper", emptyList(), linkedMapOf()), linkedMapOf(
                    "write" to PyBuiltin("write") { args, _ ->
                        val s = args.firstOrNull()?.toString() ?: ""
                        if (s.isNotEmpty()) interp.emitPrint(s.removeSuffix("\n"), false)
                        s.length.toLong()
                    },
                    "flush" to PyBuiltin("flush") { _, _ -> null },
                    "isatty" to PyBuiltin("isatty") { _, _ -> interp.hasInteractiveInput }
                ))
                val stderrObj = PyInstance(PyClass("TextIOWrapper", emptyList(), linkedMapOf()), linkedMapOf(
                    "write" to PyBuiltin("write") { args, _ ->
                        val s = args.firstOrNull()?.toString() ?: ""
                        if (s.isNotEmpty()) interp.emitPrint(s.removeSuffix("\n"), true)
                        s.length.toLong()
                    },
                    "flush" to PyBuiltin("flush") { _, _ -> null },
                    "isatty" to PyBuiltin("isatty") { _, _ -> false }
                ))
                PyModule("sys", linkedMapOf(
                    "version" to "3.11-subset (PySlate Kotlin Engine, Android)",
                    "platform" to "android",
                    "byteorder" to if (java.nio.ByteOrder.nativeOrder() == java.nio.ByteOrder.LITTLE_ENDIAN) "little" else "big",
                    "maxsize" to Long.MAX_VALUE,
                    "stdin" to stdinObj,
                    "stdout" to stdoutObj,
                    "stderr" to stderrObj,
                    "argv" to mutableListOf(workspaceDir?.let { File(it, "main.py").name } ?: "script.py"),
                    "path" to mutableListOf(workspaceDir?.absolutePath ?: "."),
                    "exit" to PyBuiltin("exit") { args, _ ->
                        val code = args.firstOrNull()?.toString() ?: "0"
                        throw InterruptedException("sys.exit($code)")
                    }
                ))
            }

            "os" -> {
                val sandboxed = interp.sandboxedExtensionMode
                val pathMod = PyModule("os.path", linkedMapOf(
                    "join" to PyBuiltin("join") { args, _ ->
                        var acc = ""
                        for (arg in args) {
                            val s = arg?.toString() ?: ""
                            when {
                                s.startsWith("/") -> acc = s
                                acc.isEmpty() -> acc = s
                                s.isNotEmpty() -> acc = acc.trimEnd('/') + "/" + s
                            }
                        }
                        acc
                    },
                    "exists" to PyBuiltin("exists") { args, _ ->
                        resolveFile(workspaceDir, args.firstOrNull()?.toString() ?: "", sandboxed).exists()
                    },
                    "isfile" to PyBuiltin("isfile") { args, _ ->
                        resolveFile(workspaceDir, args.firstOrNull()?.toString() ?: "", sandboxed).isFile
                    },
                    "isdir" to PyBuiltin("isdir") { args, _ ->
                        resolveFile(workspaceDir, args.firstOrNull()?.toString() ?: "", sandboxed).isDirectory
                    },
                    "basename" to PyBuiltin("basename") { args, _ ->
                        File(args.firstOrNull()?.toString() ?: "").name
                    },
                    "dirname" to PyBuiltin("dirname") { args, _ ->
                        File(args.firstOrNull()?.toString() ?: "").parent ?: ""
                    },
                    "splitext" to PyBuiltin("splitext") { args, _ ->
                        val p = args.firstOrNull()?.toString() ?: ""
                        val dot = p.lastIndexOf('.')
                        if (dot <= 0) PyTuple(listOf(p, "")) else PyTuple(listOf(p.substring(0, dot), p.substring(dot)))
                    }
                ))
                PyModule("os", linkedMapOf(
                    "name" to "posix",
                    "sep" to "/",
                    "path" to pathMod,
                    "environ" to linkedMapOf<Any?, Any?>("HOME" to (workspaceDir?.absolutePath ?: "/"), "PYTHONUNBUFFERED" to "1"),
                    "getcwd" to PyBuiltin("getcwd") { _, _ -> workspaceDir?.absolutePath ?: "/" },
                    "listdir" to PyBuiltin("listdir") { args, _ ->
                        val dir = if (args.isEmpty()) {
                            resolveFile(workspaceDir, ".", sandboxed)
                        } else {
                            resolveFile(workspaceDir, args[0].toString(), sandboxed)
                        }
                        dir.list()?.toMutableList() ?: mutableListOf<String>()
                    },
                    "makedirs" to PyBuiltin("makedirs") { args, _ ->
                        resolveFile(workspaceDir, args.firstOrNull()?.toString() ?: "", sandboxed).mkdirs()
                        null
                    },
                    "remove" to PyBuiltin("remove") { args, _ ->
                        resolveFile(workspaceDir, args.firstOrNull()?.toString() ?: "", sandboxed).delete()
                        null
                    }
                ))
            }

            "statistics" -> PyModule("statistics", linkedMapOf(
                "mean" to PyBuiltin("mean") { args, _ ->
                    val raw = toIterable(args.firstOrNull(), 0).toList()
                    if (raw.isEmpty()) throw PyInterpreterException("StatisticsError: mean requires at least one data point", 0, "ValueError")
                    if (raw.all { it is Long || it is Int || it is Boolean }) {
                        val sum = raw.sumOf { toLong(it) }
                        val n = raw.size.toLong()
                        if (sum % n == 0L) sum / n else sum.toDouble() / n.toDouble()
                    } else {
                        raw.sumOf { toDouble(it) } / raw.size
                    }
                },
                "median" to PyBuiltin("median") { args, _ ->
                    val raw = toIterable(args.firstOrNull(), 0).toList()
                    if (raw.isEmpty()) throw PyInterpreterException("StatisticsError: no median for empty data", 0, "ValueError")
                    val allInts = raw.all { it is Long || it is Int || it is Boolean }
                    val sorted = raw.map { toDouble(it) }.sorted()
                    val mid = sorted.size / 2
                    val res = if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
                    if (allInts && sorted.size % 2 == 1) res.toLong() else res
                },
                "variance" to PyBuiltin("variance") { args, _ ->
                    val nums = toIterable(args.firstOrNull(), 0).map { toDouble(it) }
                    if (nums.size < 2) 0.0
                    else {
                        val m = nums.average()
                        nums.sumOf { (it - m) * (it - m) } / (nums.size - 1)
                    }
                },
                "stdev" to PyBuiltin("stdev") { args, _ ->
                    val nums = toIterable(args.firstOrNull(), 0).map { toDouble(it) }
                    if (nums.size < 2) 0.0
                    else {
                        val m = nums.average()
                        sqrt(nums.sumOf { (it - m) * (it - m) } / (nums.size - 1))
                    }
                },
                "mode" to PyBuiltin("mode") { args, _ ->
                    val items = toIterable(args.firstOrNull(), 0).toList()
                    if (items.isEmpty()) throw PyInterpreterException("StatisticsError: no mode for empty data", 0, "ValueError")
                    val counts = linkedMapOf<Any?, Int>()
                    items.forEach { counts[it] = (counts[it] ?: 0) + 1 }
                    counts.maxByOrNull { it.value }?.key
                }
            ))

            "urllib" -> {
                if (interp.sandboxedExtensionMode) {
                    throw PyInterpreterException("PermissionError: module 'urllib' is disabled in sandboxed extension hooks", 0, "PermissionError")
                }
                val requestMod = PyModule("urllib.request", linkedMapOf(
                    "urlopen" to PyBuiltin("urlopen") { args, _ ->
                        val url = validateHttpUrl(args.firstOrNull()?.toString() ?: "")
                        val req = Request.Builder().url(url).build()
                        val body = httpClient.newCall(req).execute().use { readBoundedBody(it) }
                        val cls = PyClass("HTTPResponse", emptyList(), linkedMapOf())
                        PyInstance(cls, linkedMapOf(
                            "read" to PyBuiltin("read") { _, _ -> body }
                        ))
                    }
                ))
                val parseMod = PyModule("urllib.parse", linkedMapOf(
                    "quote" to PyBuiltin("quote") { args, _ ->
                        java.net.URLEncoder.encode(args.firstOrNull()?.toString() ?: "", "UTF-8").replace("+", "%20")
                    },
                    "unquote" to PyBuiltin("unquote") { args, _ ->
                        java.net.URLDecoder.decode(args.firstOrNull()?.toString() ?: "", "UTF-8")
                    },
                    "quote_plus" to PyBuiltin("quote_plus") { args, _ ->
                        java.net.URLEncoder.encode(args.firstOrNull()?.toString() ?: "", "UTF-8")
                    },
                    "unquote_plus" to PyBuiltin("unquote_plus") { args, _ ->
                        java.net.URLDecoder.decode(args.firstOrNull()?.toString() ?: "", "UTF-8")
                    },
                    "urlencode" to PyBuiltin("urlencode") { args, _ ->
                        val map = args.firstOrNull() as? Map<*, *> ?: emptyMap<Any?, Any?>()
                        map.entries.joinToString("&") { (k, v) ->
                            "${java.net.URLEncoder.encode(k.toString(), "UTF-8")}=${java.net.URLEncoder.encode(v.toString(), "UTF-8")}"
                        }
                    },
                    "urljoin" to PyBuiltin("urljoin") { args, _ ->
                        val base = args.getOrNull(0)?.toString() ?: ""
                        val ref = args.getOrNull(1)?.toString() ?: ""
                        runCatching { java.net.URI(base).resolve(ref).toString() }.getOrDefault(ref)
                    },
                    "parse_qs" to PyBuiltin("parse_qs") { args, kwargs ->
                        val qs = args.firstOrNull()?.toString() ?: ""
                        val keepBlank = isTruthy(kwargs["keep_blank_values"] ?: args.getOrNull(1))
                        val out = linkedMapOf<Any?, Any?>()
                        if (qs.isNotEmpty()) {
                            for (pair in qs.split('&')) {
                                if (pair.isEmpty()) continue
                                val eq = pair.indexOf('=')
                                val k = java.net.URLDecoder.decode(if (eq >= 0) pair.substring(0, eq) else pair, "UTF-8")
                                val v = java.net.URLDecoder.decode(if (eq >= 0) pair.substring(eq + 1) else "", "UTF-8")
                                if (v.isEmpty() && !keepBlank) continue
                                @Suppress("UNCHECKED_CAST")
                                val list = out.getOrPut(k) { mutableListOf<Any?>() } as MutableList<Any?>
                                list.add(v)
                            }
                        }
                        out
                    },
                    "parse_qsl" to PyBuiltin("parse_qsl") { args, kwargs ->
                        val qs = args.firstOrNull()?.toString() ?: ""
                        val keepBlank = isTruthy(kwargs["keep_blank_values"] ?: args.getOrNull(1))
                        val out = mutableListOf<Any?>()
                        if (qs.isNotEmpty()) {
                            for (pair in qs.split('&')) {
                                if (pair.isEmpty()) continue
                                val eq = pair.indexOf('=')
                                val k = java.net.URLDecoder.decode(if (eq >= 0) pair.substring(0, eq) else pair, "UTF-8")
                                val v = java.net.URLDecoder.decode(if (eq >= 0) pair.substring(eq + 1) else "", "UTF-8")
                                if (v.isEmpty() && !keepBlank) continue
                                out.add(PyTuple(listOf(k, v)))
                            }
                        }
                        out
                    },
                    "urlparse" to PyBuiltin("urlparse") { args, _ ->
                        val uri = java.net.URI(args.firstOrNull()?.toString() ?: "")
                        val cls = PyClass("ParseResult", emptyList(), linkedMapOf())
                        PyInstance(cls, linkedMapOf(
                            "scheme" to (uri.scheme ?: ""),
                            "netloc" to (uri.authority ?: ""),
                            "path" to (uri.path ?: ""),
                            "query" to (uri.query ?: ""),
                            "fragment" to (uri.fragment ?: "")
                        ))
                    }
                ))
                PyModule("urllib", linkedMapOf("request" to requestMod, "parse" to parseMod))
            }

            "csv" -> createCsvModule()
            "pathlib" -> createPathlibModule(workspaceDir, interp.sandboxedExtensionMode)
            "pygame" -> (interp.pygameSession ?: PygameSession()).buildPygameModule(workspaceDir, interp)
            "PIL" -> (interp.pygameSession ?: PygameSession()).buildPilModule(workspaceDir, interp.sandboxedExtensionMode)
            "matplotlib" -> (interp.pygameSession ?: PygameSession()).buildMatplotlibModule(workspaceDir, interp)

            else -> PythonExtendedStdlib.createModule(name, workspaceDir, interp)
                ?: PythonExtraModules.createModule(name, workspaceDir, interp)
                ?: PythonNicheModules.createModule(name, workspaceDir, interp)
                ?: PythonNicheModules2.createModule(name, workspaceDir, interp)
                ?: PythonNumpyModule.createModule(name, interp)
        }
    }

    fun createPackageModule(name: String): PyModule? {
        return when (name.lowercase()) {
            "requests" -> PyModule("requests", linkedMapOf(
                "__version__" to "2.32.3",
                "get" to PyBuiltin("get") { args, kwargs -> performHttp("GET", args, kwargs) },
                "post" to PyBuiltin("post") { args, kwargs -> performHttp("POST", args, kwargs) },
                "put" to PyBuiltin("put") { args, kwargs -> performHttp("PUT", args, kwargs) },
                "delete" to PyBuiltin("delete") { args, kwargs -> performHttp("DELETE", args, kwargs) }
            ))
            "yaml", "pyyaml" -> PyModule("yaml", linkedMapOf(
                "safe_load" to PyBuiltin("safe_load") { args, _ ->
                    PythonExtendedStdlib.parseSimpleYaml(args.firstOrNull()?.toString() ?: "")
                },
                "load" to PyBuiltin("load") { args, _ ->
                    PythonExtendedStdlib.parseSimpleYaml(args.firstOrNull()?.toString() ?: "")
                },
                "safe_dump" to PyBuiltin("safe_dump") { args, _ ->
                    toJsonText(args.firstOrNull(), 2)
                },
                "dump" to PyBuiltin("dump") { args, _ ->
                    toJsonText(args.firstOrNull(), 2)
                }
            ))
            else -> null
        }
    }

    private fun performHttp(method: String, args: List<Any?>, kwargs: Map<String, Any?>): PyInstance {
        val rawUrl = (args.firstOrNull() ?: kwargs["url"])?.toString()
            ?: throw PyInterpreterException("TypeError: URL required", 0, "TypeError")
        val url = validateHttpUrl(rawUrl)
        val builder = Request.Builder().url(url)
        @Suppress("UNCHECKED_CAST")
        (kwargs["headers"] as? Map<Any?, Any?>)?.forEach { (k, v) ->
            builder.addHeader(k.toString(), v.toString())
        }
        if (method == "POST" || method == "PUT") {
            val jsonArg = kwargs["json"]
            val dataArg = kwargs["data"]
            val bodyStr = when {
                jsonArg != null -> toJsonText(jsonArg, null)
                dataArg != null -> dataArg.toString()
                else -> ""
            }
            val mime = if (jsonArg != null) "application/json; charset=utf-8" else "text/plain; charset=utf-8"
            builder.method(method, bodyStr.toRequestBody(mime.toMediaType()))
        } else {
            builder.method(method, null)
        }
        return httpClient.newCall(builder.build()).execute().use { resp ->
            val text = readBoundedBody(resp)
            val headersMap = linkedMapOf<Any?, Any?>()
            resp.headers.names().forEach { h -> headersMap[h] = resp.headers[h] }
            val cls = PyClass("Response", emptyList(), linkedMapOf())
            PyInstance(cls, linkedMapOf(
                "status_code" to resp.code.toLong(),
                "ok" to resp.isSuccessful,
                "text" to text,
                "headers" to headersMap,
                "url" to resp.request.url.toString(),
                "json" to PyBuiltin("json") { _, _ -> parseJsonText(text) }
            ))
        }
    }

    private fun createDatetimeModule(): PyModule {
        val dtClass = PyClass("datetime", emptyList(), linkedMapOf())
        val tdClass = PyClass("timedelta", emptyList(), linkedMapOf())
        val utcTz = java.util.TimeZone.getTimeZone("UTC")

        fun makeTimedeltaInstance(totalMicros: Long): PyInstance {
            val totalSecs = Math.floorDiv(totalMicros, 1_000_000L)
            val micros = Math.floorMod(totalMicros, 1_000_000L)
            val days = Math.floorDiv(totalSecs, 86_400L)
            val secs = Math.floorMod(totalSecs, 86_400L)
            return PyInstance(tdClass, linkedMapOf(
                "_total_micros" to totalMicros,
                "days" to days,
                "seconds" to secs,
                "microseconds" to micros,
                "total_seconds" to PyBuiltin("total_seconds") { _, _ -> totalMicros / 1_000_000.0 },
                "__add__" to PyBuiltin("__add__") { args, _ ->
                    val o = args.firstOrNull() as? PyInstance
                    val om = (o?.fields?.get("_total_micros") as? Number)?.toLong() ?: 0L
                    makeTimedeltaInstance(totalMicros + om)
                },
                "__sub__" to PyBuiltin("__sub__") { args, _ ->
                    val o = args.firstOrNull() as? PyInstance
                    val om = (o?.fields?.get("_total_micros") as? Number)?.toLong() ?: 0L
                    makeTimedeltaInstance(totalMicros - om)
                },
                "__str__" to PyBuiltin("__str__") { _, _ ->
                    val hh = secs / 3600L
                    val mm = (secs % 3600L) / 60L
                    val ss = secs % 60L
                    val base = "$hh:${mm.toString().padStart(2, '0')}:${ss.toString().padStart(2, '0')}"
                    if (days != 0L) "$days day${if (abs(days) == 1L) "" else "s"}, $base" else base
                }
            ))
        }

        fun makeDatetimeInstance(cal: Calendar): PyInstance {
            val tz = cal.timeZone
            fun fmtPattern(pat: String): String = SimpleDateFormat(pat, Locale.US).apply { timeZone = tz }.format(cal.time)
            val fields = linkedMapOf<String, Any?>(
                "_epoch_ms" to cal.timeInMillis,
                "year" to cal.get(Calendar.YEAR).toLong(),
                "month" to (cal.get(Calendar.MONTH) + 1).toLong(),
                "day" to cal.get(Calendar.DAY_OF_MONTH).toLong(),
                "hour" to cal.get(Calendar.HOUR_OF_DAY).toLong(),
                "minute" to cal.get(Calendar.MINUTE).toLong(),
                "second" to cal.get(Calendar.SECOND).toLong(),
                "microsecond" to 0L,
                "isoformat" to PyBuiltin("isoformat") { args, kwargs ->
                    val sep = (kwargs["sep"] ?: args.firstOrNull())?.toString() ?: "T"
                    fmtPattern("yyyy-MM-dd'${sep}'HH:mm:ss")
                },
                "strftime" to PyBuiltin("strftime") { args, _ ->
                    val pyFmt = args.firstOrNull()?.toString() ?: "%Y-%m-%d %H:%M:%S"
                    val javaFmt = pyFmt
                        .replace("%Y", "yyyy")
                        .replace("%m", "MM")
                        .replace("%d", "dd")
                        .replace("%H", "HH")
                        .replace("%M", "mm")
                        .replace("%S", "ss")
                    fmtPattern(javaFmt)
                },
                "weekday" to PyBuiltin("weekday") { _, _ ->
                    // Calendar: SUNDAY=1, MONDAY=2 ... SATURDAY=7 -> Python: Monday=0 ... Sunday=6
                    ((cal.get(Calendar.DAY_OF_WEEK) + 5) % 7).toLong()
                },
                "isoweekday" to PyBuiltin("isoweekday") { _, _ ->
                    (((cal.get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1).toLong()
                },
                "__add__" to PyBuiltin("__add__") { args, _ ->
                    val td = args.firstOrNull() as? PyInstance
                    val tdMicros = (td?.fields?.get("_total_micros") as? Number)?.toLong()
                        ?: throw PyInterpreterException("TypeError: unsupported operand type(s) for +: 'datetime' and '${pyTypeName(args.firstOrNull())}'", 0, "TypeError")
                    val nextCal = (cal.clone() as Calendar).apply {
                        timeInMillis = cal.timeInMillis + tdMicros / 1000L
                    }
                    makeDatetimeInstance(nextCal)
                },
                "__sub__" to PyBuiltin("__sub__") { args, _ ->
                    val other = args.firstOrNull() as? PyInstance
                    when {
                        other?.fields?.containsKey("_total_micros") == true -> {
                            val tdMicros = (other.fields["_total_micros"] as Number).toLong()
                            val nextCal = (cal.clone() as Calendar).apply {
                                timeInMillis = cal.timeInMillis - tdMicros / 1000L
                            }
                            makeDatetimeInstance(nextCal)
                        }
                        other?.fields?.containsKey("_epoch_ms") == true -> {
                            val otherMs = (other.fields["_epoch_ms"] as Number).toLong()
                            makeTimedeltaInstance((cal.timeInMillis - otherMs) * 1000L)
                        }
                        else -> throw PyInterpreterException("TypeError: unsupported operand type(s) for -", 0, "TypeError")
                    }
                },
                "__str__" to PyBuiltin("__str__") { _, _ ->
                    fmtPattern("yyyy-MM-dd HH:mm:ss")
                }
            )
            return PyInstance(dtClass, fields)
        }

        val dateClass = PyClass("date", emptyList(), linkedMapOf())
        fun makeDateInstance(cal: Calendar): PyInstance {
            val tz = cal.timeZone
            fun fmtPattern(pat: String): String = SimpleDateFormat(pat, Locale.US).apply { timeZone = tz }.format(cal.time)
            return PyInstance(dateClass, linkedMapOf(
                "_epoch_ms" to cal.timeInMillis,
                "year" to cal.get(Calendar.YEAR).toLong(),
                "month" to (cal.get(Calendar.MONTH) + 1).toLong(),
                "day" to cal.get(Calendar.DAY_OF_MONTH).toLong(),
                "isoformat" to PyBuiltin("isoformat") { _, _ -> fmtPattern("yyyy-MM-dd") },
                "weekday" to PyBuiltin("weekday") { _, _ -> ((cal.get(Calendar.DAY_OF_WEEK) + 5) % 7).toLong() },
                "isoweekday" to PyBuiltin("isoweekday") { _, _ -> (((cal.get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1).toLong() },
                "strftime" to PyBuiltin("strftime") { args, _ ->
                    val pyFmt = args.firstOrNull()?.toString() ?: "%Y-%m-%d"
                    val javaFmt = pyFmt
                        .replace("%Y", "yyyy")
                        .replace("%m", "MM")
                        .replace("%d", "dd")
                        .replace("%H", "HH")
                        .replace("%M", "mm")
                        .replace("%S", "ss")
                    fmtPattern(javaFmt)
                },
                "__add__" to PyBuiltin("__add__") { args, _ ->
                    val td = args.firstOrNull() as? PyInstance
                    val tdMicros = (td?.fields?.get("_total_micros") as? Number)?.toLong() ?: 0L
                    val days = Math.floorDiv(tdMicros, 86_400_000_000L)
                    val nextCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, days.toInt()) }
                    makeDateInstance(nextCal)
                },
                "__sub__" to PyBuiltin("__sub__") { args, _ ->
                    val other = args.firstOrNull() as? PyInstance
                    when {
                        other?.fields?.containsKey("_total_micros") == true -> {
                            val tdMicros = (other.fields["_total_micros"] as Number).toLong()
                            val days = Math.floorDiv(tdMicros, 86_400_000_000L)
                            val nextCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -days.toInt()) }
                            makeDateInstance(nextCal)
                        }
                        other?.fields?.containsKey("_epoch_ms") == true -> {
                            val otherMs = (other.fields["_epoch_ms"] as Number).toLong()
                            makeTimedeltaInstance((cal.timeInMillis - otherMs) * 1000L)
                        }
                        else -> throw PyInterpreterException("TypeError: unsupported operand type(s) for -", 0, "TypeError")
                    }
                },
                "__str__" to PyBuiltin("__str__") { _, _ -> fmtPattern("yyyy-MM-dd") }
            ))
        }
        dateClass.members["today"] = PyBuiltin("today", isStatic = true) { _, _ ->
            val now = Calendar.getInstance()
            val clean = Calendar.getInstance(utcTz).apply {
                clear()
                set(now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH))
            }
            makeDateInstance(clean)
        }
        dateClass.members["__call_override__"] = PyBuiltin("date") { args, _ ->
            val cal = Calendar.getInstance(utcTz).apply {
                clear()
                set(
                    toLong(args.getOrNull(0)).toInt(),
                    (toLong(args.getOrNull(1)).toInt() - 1).coerceAtLeast(0),
                    toLong(args.getOrNull(2)).toInt().coerceAtLeast(1)
                )
            }
            makeDateInstance(cal)
        }

        dtClass.members["now"] = PyBuiltin("now", isStatic = true) { _, _ -> makeDatetimeInstance(Calendar.getInstance()) }
        dtClass.members["today"] = PyBuiltin("today", isStatic = true) { _, _ -> makeDatetimeInstance(Calendar.getInstance()) }
        dtClass.members["strptime"] = PyBuiltin("strptime", isStatic = true) { args, _ ->
            val raw = args.getOrNull(0)?.toString() ?: ""
            val pyFmt = args.getOrNull(1)?.toString() ?: "%Y-%m-%d %H:%M:%S"
            val javaFmt = pyFmt
                .replace("%Y", "yyyy")
                .replace("%m", "MM")
                .replace("%d", "dd")
                .replace("%H", "HH")
                .replace("%M", "mm")
                .replace("%S", "ss")
            val sdf = SimpleDateFormat(javaFmt, Locale.US).apply {
                timeZone = utcTz
                isLenient = false
            }
            val parsedDate = runCatching { sdf.parse(raw) }.getOrNull()
                ?: throw PyInterpreterException("ValueError: time data '$raw' does not match format '$pyFmt'", 0, "ValueError")
            val cal = Calendar.getInstance(utcTz).apply { time = parsedDate }
            makeDatetimeInstance(cal)
        }
        dtClass.members["__call_override__"] = PyBuiltin("datetime") { args, _ ->
            val cal = Calendar.getInstance(utcTz).apply {
                clear()
                set(
                    toLong(args.getOrNull(0)).toInt(),
                    (toLong(args.getOrNull(1)).toInt() - 1).coerceAtLeast(0),
                    toLong(args.getOrNull(2)).toInt().coerceAtLeast(1),
                    args.getOrNull(3)?.let { toLong(it).toInt() } ?: 0,
                    args.getOrNull(4)?.let { toLong(it).toInt() } ?: 0,
                    args.getOrNull(5)?.let { toLong(it).toInt() } ?: 0
                )
            }
            makeDatetimeInstance(cal)
        }
        tdClass.members["__call_override__"] = PyBuiltin("timedelta") { args, kwargs ->
            val days = (kwargs["days"] ?: args.getOrNull(0))?.let { toDouble(it) } ?: 0.0
            val seconds = (kwargs["seconds"] ?: args.getOrNull(1))?.let { toDouble(it) } ?: 0.0
            val microseconds = (kwargs["microseconds"] ?: args.getOrNull(2))?.let { toDouble(it) } ?: 0.0
            val milliseconds = (kwargs["milliseconds"] ?: args.getOrNull(3))?.let { toDouble(it) } ?: 0.0
            val minutes = (kwargs["minutes"] ?: args.getOrNull(4))?.let { toDouble(it) } ?: 0.0
            val hours = (kwargs["hours"] ?: args.getOrNull(5))?.let { toDouble(it) } ?: 0.0
            val weeks = (kwargs["weeks"] ?: args.getOrNull(6))?.let { toDouble(it) } ?: 0.0
            val totalSecs = (((weeks * 7.0 + days) * 24.0 + hours) * 60.0 + minutes) * 60.0 + seconds
            val totalMicros = round(totalSecs * 1_000_000.0 + milliseconds * 1_000.0 + microseconds).toLong()
            makeTimedeltaInstance(totalMicros)
        }
        return PyModule("datetime", linkedMapOf(
            "datetime" to dtClass,
            "timedelta" to tdClass,
            "date" to dateClass
        ))
    }

    private fun translatePythonRegex(pyPattern: String): Pair<String, List<String?>> {
        val sb = StringBuilder(pyPattern.length + 16)
        val groupNames = mutableListOf<String?>()
        var i = 0
        var inClass = false
        while (i < pyPattern.length) {
            val c = pyPattern[i]
            if (c == '\\' && i + 1 < pyPattern.length) {
                sb.append(c).append(pyPattern[i + 1])
                i += 2
                continue
            }
            if (c == '[' && !inClass) {
                inClass = true
                sb.append(c); i++; continue
            }
            if (c == ']' && inClass) {
                inClass = false
                sb.append(c); i++; continue
            }
            if (!inClass && c == '(') {
                if (i + 1 < pyPattern.length && pyPattern[i + 1] == '?') {
                    if (pyPattern.startsWith("(?P<", i)) {
                        val closeAngle = pyPattern.indexOf('>', i + 4)
                        if (closeAngle != -1) {
                            val name = pyPattern.substring(i + 4, closeAngle)
                            groupNames.add(name)
                            sb.append("(?<").append(name).append('>')
                            i = closeAngle + 1
                            continue
                        }
                    } else if (pyPattern.startsWith("(?P=", i)) {
                        val closeParen = pyPattern.indexOf(')', i + 4)
                        if (closeParen != -1) {
                            val name = pyPattern.substring(i + 4, closeParen)
                            sb.append("\\k<").append(name).append('>')
                            i = closeParen + 1
                            continue
                        }
                    }
                    sb.append(c); i++; continue
                } else {
                    groupNames.add(null)
                    sb.append(c); i++; continue
                }
            }
            sb.append(c); i++
        }
        return sb.toString() to groupNames
    }

    private class RegexOpBudget(val deadlineNanos: Long, val maxOps: Long) {
        var ops: Long = 0L
        fun check() {
            val cur = ++ops
            if (cur > maxOps || ((cur and 63L) == 0L && System.nanoTime() >= deadlineNanos)) {
                throw PyInterpreterException(
                    "TimeoutError: regex execution exceeded time or backtracking limit",
                    0,
                    "TimeoutError"
                )
            }
        }
    }

    private class DeadlineCharSequence(
        private val delegate: CharSequence,
        private val budget: RegexOpBudget
    ) : CharSequence {
        override val length: Int
            get() = delegate.length

        override fun get(index: Int): Char {
            budget.check()
            return delegate[index]
        }

        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence {
            budget.check()
            return DeadlineCharSequence(delegate.subSequence(startIndex, endIndex), budget)
        }

        override fun toString(): String = delegate.toString()
    }

    private data class PyRegexMatch(
        val start: Int,
        val endExclusive: Int,
        val groups: List<String?>
    ) {
        val value: String get() = groups[0] ?: ""
    }

    private interface CompiledPyRegex {
        val groupNames: List<String?>
        fun findFirst(text: String, budget: RegexOpBudget): PyRegexMatch?
        fun matchAtStart(text: String, budget: RegexOpBudget): PyRegexMatch?
        fun matchEntire(text: String, budget: RegexOpBudget): PyRegexMatch?
        fun findAll(text: String, budget: RegexOpBudget, maxMatches: Int): List<PyRegexMatch>
    }

    private fun createReModule(interp: PythonInterpreter): PyModule {
        val matchCls = PyClass("Match", emptyList(), linkedMapOf())
        val patternCls = PyClass("Pattern", emptyList(), linkedMapOf())
        val maxPatternLen = 2_000
        val maxMatches = if (interp.sandboxedExtensionMode) 200_000 else 1_000_000
        val maxSubResultLen = if (interp.sandboxedExtensionMode) 10_000_000 else 50_000_000

        fun newBudget(): RegexOpBudget {
            val scriptRemainingMs = interp.remainingTimeBudgetMs()
            val regexCapMs = if (interp.sandboxedExtensionMode) 500L else 2_000L
            val effectiveMs = if (scriptRemainingMs != null) minOf(scriptRemainingMs, regexCapMs) else regexCapMs
            if (effectiveMs <= 0L) {
                throw PyInterpreterException("TimeoutError: regex execution exceeded time limit", 0, "TimeoutError")
            }
            val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(effectiveMs)
            val maxOps = if (interp.sandboxedExtensionMode) 1_000_000L else 20_000_000L
            return RegexOpBudget(deadlineNanos, maxOps)
        }

        fun checkDeadlineAfter(budget: RegexOpBudget) {
            if (System.nanoTime() >= budget.deadlineNanos) {
                throw PyInterpreterException(
                    "TimeoutError: regex execution exceeded time limit",
                    0,
                    "TimeoutError"
                )
            }
        }

        fun wrapInput(text: String, budget: RegexOpBudget): CharSequence = DeadlineCharSequence(text, budget)

        fun toMatchObj(m: PyRegexMatch?, groupNames: List<String?>): PyInstance? {
            if (m == null) return null
            val groupVals = m.groups
            return PyInstance(matchCls, linkedMapOf(
                "group" to PyBuiltin("group") { args, _ ->
                    val arg = args.firstOrNull()
                    val idx = when (arg) {
                        null -> 0
                        is String -> {
                            val nameIdx = groupNames.indexOf(arg)
                            if (nameIdx == -1) throw PyInterpreterException("IndexError: no such group '$arg'", 0, "IndexError")
                            nameIdx + 1
                        }
                        else -> toLong(arg).toInt()
                    }
                    if (idx < 0 || idx >= groupVals.size) {
                        throw PyInterpreterException("IndexError: no such group", 0, "IndexError")
                    }
                    groupVals[idx]
                },
                "groups" to PyBuiltin("groups") { _, _ ->
                    PyTuple(groupVals.drop(1))
                },
                "groupdict" to PyBuiltin("groupdict") { args, _ ->
                    val defaultVal = args.firstOrNull()
                    val out = linkedMapOf<Any?, Any?>()
                    groupNames.forEachIndexed { i, gName ->
                        if (gName != null) {
                            out[gName] = groupVals.getOrNull(i + 1) ?: defaultVal
                        }
                    }
                    out
                },
                "start" to PyBuiltin("start") { _, _ -> m.start.toLong() },
                "end" to PyBuiltin("end") { _, _ -> m.endExclusive.toLong() },
                "span" to PyBuiltin("span") { _, _ -> PyTuple(listOf(m.start.toLong(), m.endExclusive.toLong())) }
            ))
        }

        fun buildRegex(pattern: String, flags: Long): CompiledPyRegex {
            if (pattern.length > maxPatternLen) {
                throw PyInterpreterException("ValueError: regex pattern exceeds maximum length ($maxPatternLen)", 0, "ValueError")
            }
            val (translated, groupNames) = translatePythonRegex(pattern)
            if (interp.sandboxedExtensionMode) {
                // Use Google RE2J (non-backtracking linear-time automaton) for sandboxed hooks so
                // catastrophic backtracking cannot bypass hook timeouts on either JVM or Android ART/ICU.
                // Unsupported features (e.g. backreferences, lookarounds) fail closed with ValueError.
                var re2Flags = 0
                if ((flags and 2L) != 0L) re2Flags = re2Flags or com.google.re2j.Pattern.CASE_INSENSITIVE
                if ((flags and 8L) != 0L) re2Flags = re2Flags or com.google.re2j.Pattern.MULTILINE
                if ((flags and 16L) != 0L) re2Flags = re2Flags or com.google.re2j.Pattern.DOTALL
                val re2Pattern = try {
                    com.google.re2j.Pattern.compile(pattern, re2Flags)
                } catch (e: com.google.re2j.PatternSyntaxException) {
                    throw PyInterpreterException(
                        "ValueError: invalid or unsupported regex in sandboxed mode: ${e.description}",
                        0,
                        "ValueError"
                    )
                }
                fun re2Match(matcher: com.google.re2j.Matcher): PyRegexMatch {
                    val groups = List(matcher.groupCount() + 1) { idx -> matcher.group(idx) }
                    return PyRegexMatch(matcher.start(), matcher.end(), groups)
                }
                return object : CompiledPyRegex {
                    override val groupNames: List<String?> = groupNames
                    override fun findFirst(text: String, budget: RegexOpBudget): PyRegexMatch? {
                        val matcher = re2Pattern.matcher(text)
                        val found = matcher.find()
                        checkDeadlineAfter(budget)
                        return if (found) re2Match(matcher) else null
                    }
                    override fun matchAtStart(text: String, budget: RegexOpBudget): PyRegexMatch? {
                        val matcher = re2Pattern.matcher(text)
                        val matched = matcher.lookingAt()
                        checkDeadlineAfter(budget)
                        return if (matched) re2Match(matcher) else null
                    }
                    override fun matchEntire(text: String, budget: RegexOpBudget): PyRegexMatch? {
                        val matcher = re2Pattern.matcher(text)
                        val matched = matcher.matches()
                        checkDeadlineAfter(budget)
                        return if (matched) re2Match(matcher) else null
                    }
                    override fun findAll(text: String, budget: RegexOpBudget, maxMatches: Int): List<PyRegexMatch> {
                        val matcher = re2Pattern.matcher(text)
                        val out = mutableListOf<PyRegexMatch>()
                        while (matcher.find()) {
                            budget.check()
                            if (out.size >= maxMatches) {
                                throw PyInterpreterException(
                                    "MemoryError: regex match count exceeded limit ($maxMatches)",
                                    0,
                                    "MemoryError"
                                )
                            }
                            out.add(re2Match(matcher))
                        }
                        checkDeadlineAfter(budget)
                        return out
                    }
                }
            }

            val opts = mutableSetOf<RegexOption>()
            if ((flags and 2L) != 0L) opts.add(RegexOption.IGNORE_CASE)
            if ((flags and 8L) != 0L) opts.add(RegexOption.MULTILINE)
            if ((flags and 16L) != 0L) opts.add(RegexOption.DOT_MATCHES_ALL)
            val rx = try {
                Regex(translated, opts)
            } catch (e: java.util.regex.PatternSyntaxException) {
                throw PyInterpreterException("ValueError: invalid regex pattern: ${e.description}", 0, "ValueError")
            }
            fun jvmMatch(m: MatchResult): PyRegexMatch {
                val groups = List(m.groups.size) { idx -> m.groups[idx]?.value }
                return PyRegexMatch(m.range.first, m.range.last + 1, groups)
            }
            return object : CompiledPyRegex {
                override val groupNames: List<String?> = groupNames
                override fun findFirst(text: String, budget: RegexOpBudget): PyRegexMatch? {
                    val m = rx.find(wrapInput(text, budget))
                    checkDeadlineAfter(budget)
                    return m?.let(::jvmMatch)
                }
                override fun matchAtStart(text: String, budget: RegexOpBudget): PyRegexMatch? {
                    val m = rx.matchAt(wrapInput(text, budget), 0)
                    checkDeadlineAfter(budget)
                    return m?.let(::jvmMatch)
                }
                override fun matchEntire(text: String, budget: RegexOpBudget): PyRegexMatch? {
                    val m = rx.matchEntire(wrapInput(text, budget))
                    checkDeadlineAfter(budget)
                    return m?.let(::jvmMatch)
                }
                override fun findAll(text: String, budget: RegexOpBudget, maxMatches: Int): List<PyRegexMatch> {
                    val out = mutableListOf<PyRegexMatch>()
                    for (m in rx.findAll(wrapInput(text, budget))) {
                        budget.check()
                        if (out.size >= maxMatches) {
                            throw PyInterpreterException(
                                "MemoryError: regex match count exceeded limit ($maxMatches)",
                                0,
                                "MemoryError"
                            )
                        }
                        out.add(jvmMatch(m))
                    }
                    checkDeadlineAfter(budget)
                    return out
                }
            }
        }

        fun formatFindAllItem(m: PyRegexMatch): Any {
            return if (m.groups.size > 1) {
                if (m.groups.size == 2) m.groups[1] ?: ""
                else PyTuple(m.groups.drop(1).map { it ?: "" })
            } else {
                m.value
            }
        }

        fun regexSplitGuarded(regex: CompiledPyRegex, text: String): MutableList<String> {
            val matches = regex.findAll(text, newBudget(), maxMatches)
            if (matches.isEmpty()) return mutableListOf(text)
            val out = mutableListOf<String>()
            var last = 0
            for (m in matches) {
                out.add(text.substring(last, m.start))
                last = m.endExclusive
            }
            out.add(text.substring(last))
            return out
        }

        fun appendGuarded(sb: StringBuilder, text: CharSequence, start: Int = 0, end: Int = text.length) {
            val addLen = end - start
            if (addLen < 0 || sb.length.toLong() + addLen.toLong() > maxSubResultLen.toLong()) {
                throw PyInterpreterException(
                    "MemoryError: regex substitution result exceeds maximum length ($maxSubResultLen)",
                    0,
                    "MemoryError"
                )
            }
            sb.append(text, start, end)
        }

        suspend fun regexSubCount(regex: CompiledPyRegex, repl: Any?, text: String, count: Int): Pair<String, Long> {
            val isCallable = repl is PyFunction || repl is PyBuiltin || repl is PyBoundMethod || repl is PyBoundBuiltin || repl is PyClass
            val matches = regex.findAll(text, newBudget(), maxMatches)
            val sb = StringBuilder()
            val literalRepl = if (isCallable) "" else (repl?.toString() ?: "")
            var last = 0
            var done = 0
            for (m in matches) {
                if (count > 0 && done >= count) break
                appendGuarded(sb, text, last, m.start)
                if (isCallable) {
                    val matchObj = toMatchObj(m, regex.groupNames)
                    val piece = interp.callCallable(repl, listOf(matchObj), emptyMap(), 0)?.toString() ?: ""
                    appendGuarded(sb, piece)
                } else {
                    appendGuarded(sb, literalRepl)
                }
                last = m.endExclusive
                done++
            }
            appendGuarded(sb, text, last, text.length)
            return sb.toString() to done.toLong()
        }

        fun makePattern(pat: String, flags: Long): PyInstance {
            val rx = buildRegex(pat, flags)
            return PyInstance(patternCls, linkedMapOf(
                "pattern" to pat,
                "flags" to flags,
                "search" to PyBuiltin("search") { args, _ ->
                    toMatchObj(rx.findFirst(args[0].toString(), newBudget()), rx.groupNames)
                },
                "match" to PyBuiltin("match") { args, _ ->
                    toMatchObj(rx.matchAtStart(args[0].toString(), newBudget()), rx.groupNames)
                },
                "fullmatch" to PyBuiltin("fullmatch") { args, _ ->
                    toMatchObj(rx.matchEntire(args[0].toString(), newBudget()), rx.groupNames)
                },
                "findall" to PyBuiltin("findall") { args, _ ->
                    rx.findAll(args[0].toString(), newBudget(), maxMatches).map(::formatFindAllItem).toMutableList()
                },
                "finditer" to PyBuiltin("finditer") { args, _ ->
                    PyGenerator(rx.findAll(args[0].toString(), newBudget(), maxMatches).map { m -> toMatchObj(m, rx.groupNames) })
                },
                "sub" to PyBuiltin("sub") { args, kwargs ->
                    val repl = args[0]
                    val text = args[1].toString()
                    val count = (kwargs["count"] ?: args.getOrNull(2))?.let { toLong(it).toInt() } ?: 0
                    regexSubCount(rx, repl, text, count).first
                },
                "subn" to PyBuiltin("subn") { args, kwargs ->
                    val repl = args[0]
                    val text = args[1].toString()
                    val count = (kwargs["count"] ?: args.getOrNull(2))?.let { toLong(it).toInt() } ?: 0
                    val (res, n) = regexSubCount(rx, repl, text, count)
                    PyTuple(listOf(res, n))
                },
                "split" to PyBuiltin("split") { args, _ -> regexSplitGuarded(rx, args[0].toString()) }
            ))
        }
        return PyModule("re", linkedMapOf(
            "IGNORECASE" to 2L,
            "I" to 2L,
            "MULTILINE" to 8L,
            "M" to 8L,
            "DOTALL" to 16L,
            "S" to 16L,
            "compile" to PyBuiltin("compile") { args, kwargs ->
                val pat = args[0].toString()
                val flags = (kwargs["flags"] ?: args.getOrNull(1))?.let { toLong(it) } ?: 0L
                makePattern(pat, flags)
            },
            "search" to PyBuiltin("search") { args, kwargs ->
                val pat = args[0].toString()
                val text = args[1].toString()
                val flags = (kwargs["flags"] ?: args.getOrNull(2))?.let { toLong(it) } ?: 0L
                val rx = buildRegex(pat, flags)
                toMatchObj(rx.findFirst(text, newBudget()), rx.groupNames)
            },
            "match" to PyBuiltin("match") { args, kwargs ->
                val pat = args[0].toString()
                val text = args[1].toString()
                val flags = (kwargs["flags"] ?: args.getOrNull(2))?.let { toLong(it) } ?: 0L
                val rx = buildRegex(pat, flags)
                toMatchObj(rx.matchAtStart(text, newBudget()), rx.groupNames)
            },
            "fullmatch" to PyBuiltin("fullmatch") { args, kwargs ->
                val pat = args[0].toString()
                val text = args[1].toString()
                val flags = (kwargs["flags"] ?: args.getOrNull(2))?.let { toLong(it) } ?: 0L
                val rx = buildRegex(pat, flags)
                toMatchObj(rx.matchEntire(text, newBudget()), rx.groupNames)
            },
            "findall" to PyBuiltin("findall") { args, kwargs ->
                val pat = args[0].toString()
                val text = args[1].toString()
                val flags = (kwargs["flags"] ?: args.getOrNull(2))?.let { toLong(it) } ?: 0L
                val rx = buildRegex(pat, flags)
                rx.findAll(text, newBudget(), maxMatches).map(::formatFindAllItem).toMutableList()
            },
            "finditer" to PyBuiltin("finditer") { args, kwargs ->
                val pat = args[0].toString()
                val text = args[1].toString()
                val flags = (kwargs["flags"] ?: args.getOrNull(2))?.let { toLong(it) } ?: 0L
                val rx = buildRegex(pat, flags)
                PyGenerator(rx.findAll(text, newBudget(), maxMatches).map { m -> toMatchObj(m, rx.groupNames) })
            },
            "sub" to PyBuiltin("sub") { args, kwargs ->
                val pat = args[0].toString()
                val repl = args[1]
                val text = args[2].toString()
                val count = (kwargs["count"] ?: args.getOrNull(3))?.let { toLong(it).toInt() } ?: 0
                val flags = (kwargs["flags"] ?: args.getOrNull(4))?.let { toLong(it) } ?: 0L
                val rx = buildRegex(pat, flags)
                regexSubCount(rx, repl, text, count).first
            },
            "subn" to PyBuiltin("subn") { args, kwargs ->
                val pat = args[0].toString()
                val repl = args[1]
                val text = args[2].toString()
                val count = (kwargs["count"] ?: args.getOrNull(3))?.let { toLong(it).toInt() } ?: 0
                val flags = (kwargs["flags"] ?: args.getOrNull(4))?.let { toLong(it) } ?: 0L
                val rx = buildRegex(pat, flags)
                val (res, n) = regexSubCount(rx, repl, text, count)
                PyTuple(listOf(res, n))
            },
            "split" to PyBuiltin("split") { args, kwargs ->
                val pat = args[0].toString()
                val text = args[1].toString()
                val flags = (kwargs["flags"] ?: args.getOrNull(2))?.let { toLong(it) } ?: 0L
                regexSplitGuarded(buildRegex(pat, flags), text)
            },
            "escape" to PyBuiltin("escape") { args, _ ->
                val pattern = args.firstOrNull()?.toString() ?: ""
                val special = "()[]{}?*+-|^$\\.&~# \t\n\r\u000B\u000C"
                buildString(pattern.length * 2) {
                    for (c in pattern) {
                        if (c in special) append('\\')
                        append(c)
                    }
                }
            }
        ))
    }

    private fun createCsvModule(): PyModule {
        val writerCls = PyClass("csv_writer", emptyList(), linkedMapOf())
        val dictReaderCls = PyClass("DictReader", emptyList(), linkedMapOf())
        val dictWriterCls = PyClass("DictWriter", emptyList(), linkedMapOf())

        fun parseCsvRow(line: String, delim: Char): MutableList<Any?> {
            val out = mutableListOf<Any?>()
            val cur = StringBuilder()
            var inQuotes = false
            var i = 0
            while (i < line.length) {
                val c = line[i]
                if (inQuotes) {
                    if (c == '"') {
                        if (i + 1 < line.length && line[i + 1] == '"') {
                            cur.append('"')
                            i += 2
                            continue
                        } else {
                            inQuotes = false
                        }
                    } else {
                        cur.append(c)
                    }
                } else {
                    when {
                        c == '"' -> inQuotes = true
                        c == delim -> {
                            out.add(cur.toString())
                            cur.clear()
                        }
                        else -> cur.append(c)
                    }
                }
                i++
            }
            out.add(cur.toString())
            return out
        }

        fun formatCsvField(raw: String, delim: Char): String {
            return if (raw.contains(delim) || raw.contains('"') || raw.contains('\n') || raw.contains('\r')) {
                "\"" + raw.replace("\"", "\"\"") + "\""
            } else raw
        }

        fun extractLines(src: Any?): List<String> = when (src) {
            is PyFile -> src.readLines()
            is PyInstance -> {
                val rl = src.fields["readlines"] as? PyBuiltin
                val rd = src.fields["read"] as? PyBuiltin
                when {
                    rl != null -> {
                        @Suppress("UNCHECKED_CAST")
                        (kotlinx.coroutines.runBlocking { rl.invoke(emptyList(), emptyMap()) } as? List<*>)
                            ?.map { it?.toString() ?: "" } ?: emptyList()
                    }
                    rd != null -> {
                        val txt = kotlinx.coroutines.runBlocking { rd.invoke(emptyList(), emptyMap()) }?.toString() ?: ""
                        if (txt.isEmpty()) emptyList() else txt.trimEnd('\r', '\n').split(Regex("\r?\n"))
                    }
                    else -> emptyList()
                }
            }
            is Iterable<*> -> src.map { it?.toString() ?: "" }
            else -> emptyList()
        }

        fun writeCsvLine(target: Any?, lineText: String) {
            when (target) {
                is PyFile -> target.writeText(lineText)
                is PyInstance -> {
                    val wFn = target.fields["write"] as? PyBuiltin
                    if (wFn != null) {
                        kotlinx.coroutines.runBlocking { wFn.invoke(listOf(lineText), emptyMap()) }
                    }
                }
            }
        }

        return PyModule("csv", linkedMapOf(
            "reader" to PyBuiltin("reader") { args, kwargs ->
                val src = args.firstOrNull()
                val delim = kwargs["delimiter"]?.toString()?.firstOrNull() ?: ','
                extractLines(src).map { line ->
                    parseCsvRow(line.trimEnd('\r', '\n'), delim)
                }.toMutableList()
            },
            "writer" to PyBuiltin("writer") { args, kwargs ->
                val targetObj = args.firstOrNull()
                val delim = kwargs["delimiter"]?.toString()?.firstOrNull() ?: ','
                PyInstance(writerCls, linkedMapOf(
                    "writerow" to PyBuiltin("writerow") { rArgs, _ ->
                        val row = toIterable(rArgs.firstOrNull(), 0).joinToString(delim.toString()) { formatCsvField(formatPyStr(it), delim) }
                        writeCsvLine(targetObj, "$row\n")
                        null
                    },
                    "writerows" to PyBuiltin("writerows") { rArgs, _ ->
                        toIterable(rArgs.firstOrNull(), 0).forEach { rowObj ->
                            val row = toIterable(rowObj, 0).joinToString(delim.toString()) { formatCsvField(formatPyStr(it), delim) }
                            writeCsvLine(targetObj, "$row\n")
                        }
                        null
                    }
                ))
            },
            "DictReader" to PyBuiltin("DictReader") { args, kwargs ->
                val src = args.firstOrNull()
                val delim = (kwargs["delimiter"] ?: args.getOrNull(2))?.toString()?.firstOrNull() ?: ','
                val explicitFields = (kwargs["fieldnames"] ?: args.getOrNull(1))?.let { toIterable(it, 0).map { f -> f.toString() } }
                val rawLines = extractLines(src).filter { it.isNotBlank() }.map { parseCsvRow(it.trimEnd('\r', '\n'), delim) }
                val headers = explicitFields ?: rawLines.firstOrNull()?.map { it?.toString() ?: "" } ?: emptyList()
                val dataStart = if (explicitFields == null && rawLines.isNotEmpty()) 1 else 0
                val rows = mutableListOf<Any?>()
                for (i in dataStart until rawLines.size) {
                    val vals = rawLines[i]
                    val rowMap = linkedMapOf<Any?, Any?>()
                    headers.forEachIndexed { idx, h ->
                        rowMap[h] = vals.getOrNull(idx)
                    }
                    rows.add(rowMap)
                }
                PyInstance(dictReaderCls, linkedMapOf(
                    "fieldnames" to headers.toMutableList(),
                    "_backing_list" to rows
                ))
            },
            "DictWriter" to PyBuiltin("DictWriter") { args, kwargs ->
                val targetObj = args.getOrNull(0)
                val fieldnamesRaw = kwargs["fieldnames"] ?: args.getOrNull(1)
                val fieldnames = if (fieldnamesRaw != null) toIterable(fieldnamesRaw, 0).map { it.toString() } else emptyList()
                val delim = kwargs["delimiter"]?.toString()?.firstOrNull() ?: ','
                val restval = kwargs["restval"] ?: ""
                PyInstance(dictWriterCls, linkedMapOf(
                    "fieldnames" to fieldnames.toMutableList(),
                    "writeheader" to PyBuiltin("writeheader") { _, _ ->
                        val headerRow = fieldnames.joinToString(delim.toString()) { formatCsvField(it, delim) }
                        writeCsvLine(targetObj, "$headerRow\n")
                        null
                    },
                    "writerow" to PyBuiltin("writerow") { rArgs, _ ->
                        val rowDict = rArgs.firstOrNull() as? Map<*, *> ?: emptyMap<Any?, Any?>()
                        val rowLine = fieldnames.joinToString(delim.toString()) { fname ->
                            val v = if (rowDict.containsKey(fname)) rowDict[fname] else restval
                            formatCsvField(if (v == null) "" else formatPyStr(v), delim)
                        }
                        writeCsvLine(targetObj, "$rowLine\n")
                        null
                    },
                    "writerows" to PyBuiltin("writerows") { rArgs, _ ->
                        toIterable(rArgs.firstOrNull(), 0).forEach { item ->
                            val rowDict = item as? Map<*, *> ?: emptyMap<Any?, Any?>()
                            val rowLine = fieldnames.joinToString(delim.toString()) { fname ->
                                val v = if (rowDict.containsKey(fname)) rowDict[fname] else restval
                                formatCsvField(if (v == null) "" else formatPyStr(v), delim)
                            }
                            writeCsvLine(targetObj, "$rowLine\n")
                        }
                        null
                    }
                ))
            }
        ))
    }

    private fun createPathlibModule(workspaceDir: File?, sandboxed: Boolean = false): PyModule {
        val pathCls = PyClass("Path", emptyList(), linkedMapOf())
        fun makePathInstance(rawPath: String): PyInstance {
            val file = resolveFile(workspaceDir, rawPath, sandboxed)
            val fields = linkedMapOf<String, Any?>(
                "_path" to rawPath,
                "_path_str" to file.path,
                "name" to file.name,
                "stem" to file.nameWithoutExtension,
                "suffix" to if (file.extension.isNotEmpty()) ".${file.extension}" else "",
                "exists" to PyBuiltin("exists") { _, _ -> file.exists() },
                "is_file" to PyBuiltin("is_file") { _, _ -> file.isFile },
                "is_dir" to PyBuiltin("is_dir") { _, _ -> file.isDirectory },
                "mkdir" to PyBuiltin("mkdir") { _, kwargs ->
                    val parents = isTruthy(kwargs["parents"])
                    if (parents) file.mkdirs() else file.mkdir()
                    null
                },
                "read_text" to PyBuiltin("read_text") { _, _ ->
                    if (!file.exists()) throw PyInterpreterException("FileNotFoundError: '${file.name}'", 0, "FileNotFoundError")
                    file.readText()
                },
                "write_text" to PyBuiltin("write_text") { wArgs, _ ->
                    val text = wArgs.firstOrNull()?.toString() ?: ""
                    file.parentFile?.mkdirs()
                    file.writeText(text)
                    text.length.toLong()
                },
                "unlink" to PyBuiltin("unlink") { _, _ ->
                    file.delete()
                    null
                },
                "joinpath" to PyBuiltin("joinpath") { jArgs, _ ->
                    val joined = (listOf(rawPath.trimEnd('/')) + jArgs.map { it.toString().trim('/') }).joinToString("/")
                    makePathInstance(joined)
                },
                "as_posix" to PyBuiltin("as_posix") { _, _ -> rawPath.replace('\\', '/') },
                "__str__" to PyBuiltin("__str__") { _, _ -> rawPath }
            )
            fields["_lazy_parent"] = PyLazyProperty {
                val isRel = !File(rawPath).isAbsolute
                if (isRel) {
                    val clean = rawPath.replace('\\', '/').trimEnd('/')
                    val lastSlash = clean.lastIndexOf('/')
                    val parentRel = if (lastSlash <= 0) "." else clean.substring(0, lastSlash)
                    makePathInstance(parentRel)
                } else {
                    val canonFile = file.canonicalFile
                    val p = canonFile.parentFile
                    if (p == null || p == canonFile) {
                        makePathInstance(canonFile.path)
                    } else {
                        val wsCanon = workspaceDir?.canonicalFile
                        val rel = if (wsCanon != null && p.path.startsWith(wsCanon.path + File.separator)) {
                            p.relativeTo(wsCanon).path
                        } else if (wsCanon != null && p == wsCanon) {
                            "."
                        } else if (sandboxed) {
                            "."
                        } else {
                            p.path
                        }
                        makePathInstance(rel)
                    }
                }
            }
            return PyInstance(pathCls, fields)
        }
        pathCls.members["__call_override__"] = PyBuiltin("Path") { args, _ ->
            val joined = if (args.isEmpty()) "." else args.joinToString("/") { it.toString().trimEnd('/') }
            makePathInstance(joined)
        }
        return PyModule("pathlib", linkedMapOf("Path" to pathCls))
    }

    private fun hashInstance(alg: String, input: Any?): PyInstance {
        val buf = java.io.ByteArrayOutputStream()
        fun appendData(v: Any?) {
            val bytes = when (v) {
                is PyBytes -> v.bytes
                is PyByteArray -> v.toByteArray()
                null -> ByteArray(0)
                else -> v.toString().toByteArray(Charsets.UTF_8)
            }
            buf.write(bytes)
        }
        if (input != null) appendData(input)
        val cls = PyClass("Hash", emptyList(), linkedMapOf())
        return PyInstance(cls, linkedMapOf(
            "update" to PyBuiltin("update") { uArgs, _ ->
                if (uArgs.isNotEmpty()) appendData(uArgs[0])
                null
            },
            "digest" to PyBuiltin("digest") { _, _ ->
                PyBytes(MessageDigest.getInstance(alg).digest(buf.toByteArray()))
            },
            "hexdigest" to PyBuiltin("hexdigest") { _, _ ->
                MessageDigest.getInstance(alg).digest(buf.toByteArray()).joinToString("") { "%02x".format(Locale.ROOT, it) }
            }
        ))
    }

    private const val MAX_STRING_OUTPUT_LEN = 5_000_000
    private const val MAX_FORMAT_PRECISION = 1_000
    private const val MAX_JSON_DEPTH = 128
    private const val MAX_EQUALITY_DEPTH = 128

    private fun requireSafeWidth(w: Long, line: Int = 0): Int {
        if (w > MAX_STRING_OUTPUT_LEN.toLong()) {
            throw PyInterpreterException("MemoryError: requested width $w exceeds safety limit", line, "MemoryError")
        }
        return w.coerceAtLeast(0L).toInt()
    }

    fun isSensitiveWorkspaceRelativePath(relPath: String): Boolean {
        val norm = relPath.replace('\\', '/').trimStart('/')
        if (norm.isEmpty()) return false
        val segments = norm.split('/').filter { it.isNotEmpty() }
        if (segments.any { it.equals(".git", ignoreCase = true) }) return true
        val fileName = segments.last().lowercase(Locale.ROOT)
        if (fileName == ".env" || fileName.startsWith(".env.")) return true
        if (fileName in setOf("google-services.json", "credentials.json", "service-account.json")) return true
        return fileName.endsWith(".keystore") ||
            fileName.endsWith(".jks") ||
            fileName.endsWith(".pem") ||
            fileName.endsWith(".p12") ||
            fileName.endsWith(".pfx")
    }

    fun resolveFile(workspaceDir: File?, path: String, sandboxed: Boolean = false): File {
        if (workspaceDir == null) {
            if (sandboxed) {
                throw PyInterpreterException(
                    "PermissionError: filesystem access is disabled in sandboxed extension hooks",
                    0,
                    "PermissionError"
                )
            }
            return File(path)
        }
        val canonicalRoot = workspaceDir.canonicalFile
        val f = File(path)
        val candidate = if (f.isAbsolute) f else File(canonicalRoot, path)
        val canonicalTarget = candidate.canonicalFile
        if (sandboxed) {
            val rootPath = canonicalRoot.path.trimEnd(File.separatorChar)
            val targetPath = canonicalTarget.path
            val isInside = targetPath == rootPath || targetPath.startsWith(rootPath + File.separatorChar)
            if (!isInside) {
                throw PyInterpreterException(
                    "PermissionError: path '$path' escapes workspace boundary",
                    0,
                    "PermissionError"
                )
            }
            val relPath = if (targetPath == rootPath) "" else targetPath.substring(rootPath.length + 1)
            if (isSensitiveWorkspaceRelativePath(relPath)) {
                throw PyInterpreterException(
                    "PermissionError: access to sensitive path '$relPath' is disabled in sandboxed extension hooks",
                    0,
                    "PermissionError"
                )
            }
        }
        return canonicalTarget
    }

    private val STR_DIR_NAMES = listOf(
        "capitalize", "casefold", "center", "count", "encode", "endswith", "expandtabs",
        "find", "format", "format_map", "index", "isalnum", "isalpha", "isascii",
        "isdecimal", "isdigit", "isidentifier", "islower", "isnumeric", "isprintable",
        "isspace", "istitle", "isupper", "join", "ljust", "lower", "lstrip", "maketrans",
        "partition", "removeprefix", "removesuffix", "replace", "rfind", "rindex",
        "rjust", "rpartition", "rsplit", "rstrip", "split", "splitlines", "startswith",
        "strip", "swapcase", "title", "translate", "upper", "zfill"
    )
    private val BYTES_DIR_NAMES = listOf(
        "capitalize", "center", "count", "decode", "endswith", "expandtabs", "find",
        "fromhex", "hex", "index", "isalnum", "isalpha", "isascii", "isdigit", "islower",
        "isspace", "istitle", "isupper", "join", "ljust", "lower", "lstrip", "maketrans",
        "partition", "removeprefix", "removesuffix", "replace", "rfind", "rindex",
        "rjust", "rpartition", "rsplit", "rstrip", "split", "splitlines", "startswith",
        "strip", "swapcase", "title", "translate", "upper", "zfill"
    )
    private val BYTEARRAY_DIR_NAMES = (BYTES_DIR_NAMES + listOf(
        "append", "clear", "copy", "extend", "insert", "pop", "remove", "resize", "reverse"
    )).sorted()
    private val LIST_DIR_NAMES = listOf(
        "append", "clear", "copy", "count", "extend", "index", "insert", "pop", "remove", "reverse", "sort"
    )
    private val TUPLE_DIR_NAMES = listOf("count", "index")
    private val DICT_DIR_NAMES = listOf(
        "clear", "copy", "fromkeys", "get", "items", "keys", "pop", "popitem", "setdefault", "update", "values"
    )
    private val SET_DIR_NAMES = listOf(
        "add", "clear", "copy", "difference", "difference_update", "discard",
        "intersection", "intersection_update", "isdisjoint", "issubset", "issuperset",
        "pop", "remove", "symmetric_difference", "symmetric_difference_update", "union", "update"
    )
    private val FROZENSET_DIR_NAMES = listOf(
        "copy", "difference", "intersection", "isdisjoint", "issubset", "issuperset", "symmetric_difference", "union"
    )

    private fun buildMaketransMap(args: List<Any?>, line: Int): LinkedHashMap<Any?, Any?> {
        val out = linkedMapOf<Any?, Any?>()
        when (args.size) {
            1 -> {
                val m = args[0] as? Map<*, *>
                    ?: throw PyInterpreterException("TypeError: if you give only one argument to maketrans it must be a dict", line, "TypeError")
                for ((k, v) in m) {
                    val code = when (k) {
                        is String -> {
                            if (k.length != 1) throw PyInterpreterException("ValueError: string keys in translate table must be of length 1", line, "ValueError")
                            k[0].code.toLong()
                        }
                        is Number -> k.toLong()
                        else -> throw PyInterpreterException("TypeError: keys in translate table must be strings or integers", line, "TypeError")
                    }
                    out[code] = v
                }
            }
            2, 3 -> {
                val x = args[0]?.toString() ?: ""
                val y = args[1]?.toString() ?: ""
                if (x.length != y.length) {
                    throw PyInterpreterException("ValueError: the first two maketrans arguments must have equal length", line, "ValueError")
                }
                for (i in x.indices) {
                    out[x[i].code.toLong()] = y[i].code.toLong()
                }
                val z = args.getOrNull(2)?.toString()
                if (z != null) {
                    for (c in z) out[c.code.toLong()] = null
                }
            }
            else -> throw PyInterpreterException("TypeError: maketrans() takes 1 to 3 positional arguments", line, "TypeError")
        }
        return out
    }

    private fun buildBytesMaketrans(args: List<Any?>, line: Int): PyBytes {
        val from = extractRawBytes(args.getOrNull(0), line)
        val to = extractRawBytes(args.getOrNull(1), line)
        if (from.size != to.size) {
            throw PyInterpreterException("ValueError: maketrans arguments must have same length", line, "ValueError")
        }
        val table = ByteArray(256) { it.toByte() }
        for (i in from.indices) {
            table[from[i].toInt() and 0xFF] = to[i]
        }
        return PyBytes(table)
    }

    private fun extractRawBytes(v: Any?, line: Int): ByteArray = when (v) {
        is PyBytes -> v.bytes
        is PyByteArray -> v.toByteArray()
        else -> throw PyInterpreterException("TypeError: a bytes-like object is required, not '${pyTypeName(v)}'", line, "TypeError")
    }

    private fun parseHexBytes(raw: String, line: Int): ByteArray {
        val clean = raw.filterNot { it.isWhitespace() }
        if (clean.length % 2 != 0) {
            throw PyInterpreterException("ValueError: non-hexadecimal number found in fromhex() arg", line, "ValueError")
        }
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            val hi = clean[i * 2].digitToIntOrNull(16)
            val lo = clean[i * 2 + 1].digitToIntOrNull(16)
            if (hi == null || lo == null) {
                throw PyInterpreterException("ValueError: non-hexadecimal number found in fromhex() arg", line, "ValueError")
            }
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    fun getBuiltinTypeAttr(typeName: String, attr: String, interp: PythonInterpreter, line: Int): Any? {
        return when (typeName) {
            "str" -> when (attr) {
                "maketrans" -> PyBuiltin("maketrans") { args, _ -> buildMaketransMap(args, line) }
                else -> throw PyInterpreterException("AttributeError: type object 'str' has no attribute '$attr'", line, "AttributeError")
            }
            "bytes" -> when (attr) {
                "fromhex" -> PyBuiltin("fromhex") { args, _ -> PyBytes(parseHexBytes(args.firstOrNull()?.toString() ?: "", line)) }
                "maketrans" -> PyBuiltin("maketrans") { args, _ -> buildBytesMaketrans(args, line) }
                else -> throw PyInterpreterException("AttributeError: type object 'bytes' has no attribute '$attr'", line, "AttributeError")
            }
            "bytearray" -> when (attr) {
                "fromhex" -> PyBuiltin("fromhex") { args, _ -> PyByteArray(parseHexBytes(args.firstOrNull()?.toString() ?: "", line)) }
                "maketrans" -> PyBuiltin("maketrans") { args, _ -> buildBytesMaketrans(args, line) }
                else -> throw PyInterpreterException("AttributeError: type object 'bytearray' has no attribute '$attr'", line, "AttributeError")
            }
            "dict" -> when (attr) {
                "fromkeys" -> PyBuiltin("fromkeys") { args, _ ->
                    val keys = toIterable(args.firstOrNull(), line, interp)
                    val value = args.getOrNull(1)
                    val out = linkedMapOf<Any?, Any?>()
                    for (k in keys) out[k] = value
                    out
                }
                else -> throw PyInterpreterException("AttributeError: type object 'dict' has no attribute '$attr'", line, "AttributeError")
            }
            "int" -> when (attr) {
                "from_bytes" -> PyBuiltin("from_bytes") { args, kwargs ->
                    val raw = extractRawBytes(args.firstOrNull(), line)
                    val byteorder = (kwargs["byteorder"] ?: args.getOrNull(1) ?: "big").toString()
                    val signed = isTruthy(kwargs["signed"] ?: args.getOrNull(2))
                    val ordered = when (byteorder) {
                        "big" -> raw
                        "little" -> raw.reversedArray()
                        else -> throw PyInterpreterException("ValueError: byteorder must be either 'little' or 'big'", line, "ValueError")
                    }
                    if (ordered.isEmpty()) 0L
                    else {
                        val isNeg = signed && (ordered[0].toInt() and 0x80) != 0
                        var acc = if (isNeg) -1L else 0L
                        for (b in ordered) {
                            acc = (acc shl 8) or (b.toInt() and 0xFF).toLong()
                        }
                        acc
                    }
                }
                else -> throw PyInterpreterException("AttributeError: type object 'int' has no attribute '$attr'", line, "AttributeError")
            }
            "float" -> when (attr) {
                "fromhex" -> PyBuiltin("fromhex") { args, _ ->
                    val s = (args.firstOrNull()?.toString() ?: "").trim()
                    when (s.lowercase(Locale.US)) {
                        "inf", "+inf", "infinity", "+infinity" -> Double.POSITIVE_INFINITY
                        "-inf", "-infinity" -> Double.NEGATIVE_INFINITY
                        "nan", "+nan", "-nan" -> Double.NaN
                        else -> {
                            val normalized = if ('p' in s || 'P' in s) s else "${s}p0"
                            runCatching { java.lang.Double.parseDouble(normalized) }.getOrElse {
                                throw PyInterpreterException("ValueError: invalid hexadecimal floating-point string", line, "ValueError")
                            }
                        }
                    }
                }
                "from_number" -> PyBuiltin("from_number") { args, kwargs ->
                    if (kwargs.isNotEmpty()) {
                        throw PyInterpreterException("TypeError: float.from_number() takes no keyword arguments", line, "TypeError")
                    }
                    if (args.size != 1) {
                        throw PyInterpreterException("TypeError: float.from_number() takes exactly one argument (${args.size} given)", line, "TypeError")
                    }
                    when (val x = args[0]) {
                        is Double -> x
                        is Float -> x.toDouble()
                        is Long -> x.toDouble()
                        is Int -> x.toDouble()
                        is Boolean -> if (x) 1.0 else 0.0
                        else -> throw PyInterpreterException("TypeError: must be real number, not ${pyTypeName(x)}", line, "TypeError")
                    }
                }
                else -> throw PyInterpreterException("AttributeError: type object 'float' has no attribute '$attr'", line, "AttributeError")
            }
            "complex" -> when (attr) {
                "from_number" -> PyBuiltin("from_number") { args, kwargs ->
                    if (kwargs.isNotEmpty()) {
                        throw PyInterpreterException("TypeError: complex.from_number() takes no keyword arguments", line, "TypeError")
                    }
                    if (args.size != 1) {
                        throw PyInterpreterException("TypeError: complex.from_number() takes exactly one argument (${args.size} given)", line, "TypeError")
                    }
                    when (val x = args[0]) {
                        is PyComplex -> x
                        is Double -> PyComplex(x, 0.0)
                        is Float -> PyComplex(x.toDouble(), 0.0)
                        is Long -> PyComplex(x.toDouble(), 0.0)
                        is Int -> PyComplex(x.toDouble(), 0.0)
                        is Boolean -> PyComplex(if (x) 1.0 else 0.0, 0.0)
                        else -> throw PyInterpreterException("TypeError: must be real number or complex, not ${pyTypeName(x)}", line, "TypeError")
                    }
                }
                else -> throw PyInterpreterException("AttributeError: type object 'complex' has no attribute '$attr'", line, "AttributeError")
            }
            else -> throw PyInterpreterException("AttributeError: type object '$typeName' has no attribute '$attr'", line, "AttributeError")
        }
    }

    private fun normalizeBytesMethodResult(raw: ByteArray, asByteArray: Boolean): Any =
        if (asByteArray) PyByteArray(raw) else PyBytes(raw)

    private fun resolveBytesLikeMethod(
        rawBytes: ByteArray,
        mutableTarget: PyByteArray?,
        attr: String,
        interp: PythonInterpreter,
        line: Int
    ): Any? {
        val asByteArray = mutableTarget != null
        val typeLabel = if (asByteArray) "bytearray" else "bytes"
        val latin = String(rawBytes, Charsets.ISO_8859_1)

        fun argToByteString(v: Any?): String = String(extractRawBytes(v, line), Charsets.ISO_8859_1)

        if (mutableTarget != null) {
            when (attr) {
                "append" -> return PyBuiltin("append") { args, _ ->
                    val n = toLong(args.firstOrNull())
                    if (n !in 0L..255L) throw PyInterpreterException("ValueError: byte must be in range(0, 256)", line, "ValueError")
                    mutableTarget.bytes.add((n.toInt() and 0xFF).toByte())
                    null
                }
                "clear" -> return PyBuiltin("clear") { _, _ -> mutableTarget.bytes.clear(); null }
                "copy" -> return PyBuiltin("copy") { _, _ -> PyByteArray(mutableTarget.bytes.toMutableList()) }
                "extend" -> return PyBuiltin("extend") { args, _ ->
                    val src = args.firstOrNull()
                    when (src) {
                        is PyBytes -> src.bytes.forEach { mutableTarget.bytes.add(it) }
                        is PyByteArray -> mutableTarget.bytes.addAll(src.bytes.toList())
                        else -> toIterable(src, line, interp).forEach { item ->
                            val n = toLong(item)
                            if (n !in 0L..255L) throw PyInterpreterException("ValueError: byte must be in range(0, 256)", line, "ValueError")
                            mutableTarget.bytes.add((n.toInt() and 0xFF).toByte())
                        }
                    }
                    null
                }
                "insert" -> return PyBuiltin("insert") { args, _ ->
                    var idx = toLong(args.getOrNull(0)).toInt()
                    if (idx < 0) idx += mutableTarget.bytes.size
                    idx = idx.coerceIn(0, mutableTarget.bytes.size)
                    val n = toLong(args.getOrNull(1))
                    if (n !in 0L..255L) throw PyInterpreterException("ValueError: byte must be in range(0, 256)", line, "ValueError")
                    mutableTarget.bytes.add(idx, (n.toInt() and 0xFF).toByte())
                    null
                }
                "pop" -> return PyBuiltin("pop") { args, _ ->
                    if (mutableTarget.bytes.isEmpty()) throw PyInterpreterException("IndexError: pop from empty bytearray", line, "IndexError")
                    val idx = if (args.isEmpty()) mutableTarget.bytes.lastIndex else {
                        var raw = toLong(args[0]).toInt()
                        if (raw < 0) raw += mutableTarget.bytes.size
                        if (raw !in mutableTarget.bytes.indices) throw PyInterpreterException("IndexError: pop index out of range", line, "IndexError")
                        raw
                    }
                    (mutableTarget.bytes.removeAt(idx).toInt() and 0xFF).toLong()
                }
                "remove" -> return PyBuiltin("remove") { args, _ ->
                    val n = toLong(args.firstOrNull())
                    if (n !in 0L..255L) throw PyInterpreterException("ValueError: value not found in bytearray", line, "ValueError")
                    val targetByte = (n.toInt() and 0xFF).toByte()
                    val idx = mutableTarget.bytes.indexOf(targetByte)
                    if (idx == -1) throw PyInterpreterException("ValueError: value not found in bytearray", line, "ValueError")
                    mutableTarget.bytes.removeAt(idx)
                    null
                }
                "resize" -> return PyBuiltin("resize") { args, kwargs ->
                    if (kwargs.isNotEmpty()) {
                        throw PyInterpreterException("TypeError: bytearray.resize() takes no keyword arguments", line, "TypeError")
                    }
                    if (args.size != 1) {
                        throw PyInterpreterException("TypeError: bytearray.resize() takes exactly one argument (${args.size} given)", line, "TypeError")
                    }
                    val sizeArg = args[0]
                    val newSizeLong = when (sizeArg) {
                        is Long -> sizeArg
                        is Int -> sizeArg.toLong()
                        is Boolean -> if (sizeArg) 1L else 0L
                        else -> throw PyInterpreterException("TypeError: '${pyTypeName(sizeArg)}' object cannot be interpreted as an integer", line, "TypeError")
                    }
                    if (newSizeLong < 0L) {
                        throw PyInterpreterException("ValueError: negative size value $newSizeLong", line, "ValueError")
                    }
                    if (newSizeLong > Int.MAX_VALUE.toLong()) {
                        throw PyInterpreterException("OverflowError: cannot resize bytearray to $newSizeLong", line, "OverflowError")
                    }
                    val newSize = newSizeLong.toInt()
                    val current = mutableTarget.bytes.size
                    if (newSize < current) {
                        mutableTarget.bytes.subList(newSize, current).clear()
                    } else if (newSize > current) {
                        repeat(newSize - current) { mutableTarget.bytes.add(0.toByte()) }
                    }
                    null
                }
                "reverse" -> return PyBuiltin("reverse") { _, _ -> mutableTarget.bytes.reverse(); null }
            }
        }

        return when (attr) {
            "decode" -> PyBuiltin("decode") { args, kwargs ->
                val enc = (kwargs["encoding"] ?: args.getOrNull(0) ?: "utf-8").toString()
                val errors = (kwargs["errors"] ?: args.getOrNull(1) ?: "strict").toString()
                val cs = runCatching { charset(enc) }.getOrElse {
                    throw PyInterpreterException("LookupError: unknown encoding: $enc", line, "LookupError")
                }
                when (errors) {
                    "ignore", "replace" -> {
                        val decoder = cs.newDecoder()
                            .onMalformedInput(if (errors == "ignore") java.nio.charset.CodingErrorAction.IGNORE else java.nio.charset.CodingErrorAction.REPLACE)
                            .onUnmappableCharacter(if (errors == "ignore") java.nio.charset.CodingErrorAction.IGNORE else java.nio.charset.CodingErrorAction.REPLACE)
                        decoder.decode(java.nio.ByteBuffer.wrap(rawBytes)).toString()
                    }
                    else -> {
                        val decoder = cs.newDecoder()
                            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                        runCatching { decoder.decode(java.nio.ByteBuffer.wrap(rawBytes)).toString() }.getOrElse {
                            throw PyInterpreterException("UnicodeDecodeError: '${cs.name()}' codec can't decode bytes", line, "ValueError")
                        }
                    }
                }
            }
            "hex" -> PyBuiltin("hex") { args, _ ->
                val sep = args.getOrNull(0)?.toString()
                val bpe = args.getOrNull(1)?.let { toLong(it).toInt() } ?: 1
                if (sep == null) {
                    rawBytes.joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xFF) }
                } else {
                    val chunks = mutableListOf<String>()
                    var i = 0
                    while (i < rawBytes.size) {
                        val end = (i + bpe.coerceAtLeast(1)).coerceAtMost(rawBytes.size)
                        chunks.add((i until end).joinToString("") { "%02x".format(Locale.ROOT, rawBytes[it].toInt() and 0xFF) })
                        i = end
                    }
                    chunks.joinToString(sep)
                }
            }
            "fromhex" -> PyBuiltin("fromhex") { args, _ ->
                normalizeBytesMethodResult(parseHexBytes(args.firstOrNull()?.toString() ?: "", line), asByteArray)
            }
            "maketrans" -> PyBuiltin("maketrans") { args, _ -> buildBytesMaketrans(args, line) }
            "upper" -> PyBuiltin("upper") { _, _ ->
                val out = ByteArray(rawBytes.size) { i ->
                    val b = rawBytes[i].toInt() and 0xFF
                    if (b in 'a'.code..'z'.code) (b - 32).toByte() else rawBytes[i]
                }
                normalizeBytesMethodResult(out, asByteArray)
            }
            "lower" -> PyBuiltin("lower") { _, _ ->
                val out = ByteArray(rawBytes.size) { i ->
                    val b = rawBytes[i].toInt() and 0xFF
                    if (b in 'A'.code..'Z'.code) (b + 32).toByte() else rawBytes[i]
                }
                normalizeBytesMethodResult(out, asByteArray)
            }
            "capitalize" -> PyBuiltin("capitalize") { _, _ ->
                val out = ByteArray(rawBytes.size) { i ->
                    val b = rawBytes[i].toInt() and 0xFF
                    when {
                        i == 0 && b in 'a'.code..'z'.code -> (b - 32).toByte()
                        i > 0 && b in 'A'.code..'Z'.code -> (b + 32).toByte()
                        else -> rawBytes[i]
                    }
                }
                normalizeBytesMethodResult(out, asByteArray)
            }
            "swapcase" -> PyBuiltin("swapcase") { _, _ ->
                val out = ByteArray(rawBytes.size) { i ->
                    val b = rawBytes[i].toInt() and 0xFF
                    when {
                        b in 'a'.code..'z'.code -> (b - 32).toByte()
                        b in 'A'.code..'Z'.code -> (b + 32).toByte()
                        else -> rawBytes[i]
                    }
                }
                normalizeBytesMethodResult(out, asByteArray)
            }
            "title" -> PyBuiltin("title") { _, _ ->
                val out = ByteArray(rawBytes.size)
                var capNext = true
                for (i in rawBytes.indices) {
                    val b = rawBytes[i].toInt() and 0xFF
                    if (b in 'a'.code..'z'.code || b in 'A'.code..'Z'.code) {
                        val lower = if (b in 'A'.code..'Z'.code) b + 32 else b
                        out[i] = (if (capNext) lower - 32 else lower).toByte()
                        capNext = false
                    } else {
                        out[i] = rawBytes[i]
                        capNext = true
                    }
                }
                normalizeBytesMethodResult(out, asByteArray)
            }
            "strip" -> PyBuiltin("strip") { args, _ ->
                val stripSet = args.firstOrNull()?.let { arg ->
                    extractRawBytes(arg, line).map { it.toInt() and 0xFF }.toSet()
                }
                val isSpace = { b: Int -> if (stripSet != null) b in stripSet else b in listOf(0x20, 0x09, 0x0A, 0x0D, 0x0B, 0x0C) }
                var s = 0
                var e = rawBytes.size
                while (s < e && isSpace(rawBytes[s].toInt() and 0xFF)) s++
                while (e > s && isSpace(rawBytes[e - 1].toInt() and 0xFF)) e--
                normalizeBytesMethodResult(rawBytes.copyOfRange(s, e), asByteArray)
            }
            "lstrip" -> PyBuiltin("lstrip") { args, _ ->
                val stripSet = args.firstOrNull()?.let { arg -> extractRawBytes(arg, line).map { it.toInt() and 0xFF }.toSet() }
                val isSpace = { b: Int -> if (stripSet != null) b in stripSet else b in listOf(0x20, 0x09, 0x0A, 0x0D, 0x0B, 0x0C) }
                var s = 0
                while (s < rawBytes.size && isSpace(rawBytes[s].toInt() and 0xFF)) s++
                normalizeBytesMethodResult(rawBytes.copyOfRange(s, rawBytes.size), asByteArray)
            }
            "rstrip" -> PyBuiltin("rstrip") { args, _ ->
                val stripSet = args.firstOrNull()?.let { arg -> extractRawBytes(arg, line).map { it.toInt() and 0xFF }.toSet() }
                val isSpace = { b: Int -> if (stripSet != null) b in stripSet else b in listOf(0x20, 0x09, 0x0A, 0x0D, 0x0B, 0x0C) }
                var e = rawBytes.size
                while (e > 0 && isSpace(rawBytes[e - 1].toInt() and 0xFF)) e--
                normalizeBytesMethodResult(rawBytes.copyOfRange(0, e), asByteArray)
            }
            "split" -> PyBuiltin("split") { args, kwargs ->
                val sepArg = kwargs["sep"] ?: args.getOrNull(0)
                val maxSplit = (kwargs["maxsplit"] ?: args.getOrNull(1))?.let { toLong(it).toInt() } ?: -1
                val sepStr = sepArg?.let { argToByteString(it) }
                pySplit(latin, sepStr, maxSplit).map { chunk ->
                    normalizeBytesMethodResult((chunk as String).toByteArray(Charsets.ISO_8859_1), asByteArray)
                }.toMutableList<Any?>()
            }
            "rsplit" -> PyBuiltin("rsplit") { args, kwargs ->
                val sepArg = kwargs["sep"] ?: args.getOrNull(0)
                val maxSplit = (kwargs["maxsplit"] ?: args.getOrNull(1))?.let { toLong(it).toInt() } ?: -1
                val sepStr = sepArg?.let { argToByteString(it) }
                pyRSplit(latin, sepStr, maxSplit).map { chunk ->
                    normalizeBytesMethodResult((chunk as String).toByteArray(Charsets.ISO_8859_1), asByteArray)
                }.toMutableList<Any?>()
            }
            "splitlines" -> PyBuiltin("splitlines") { args, kwargs ->
                val keepEnds = isTruthy(kwargs["keepends"] ?: args.firstOrNull())
                pySplitLines(latin, keepEnds).map { chunk ->
                    normalizeBytesMethodResult((chunk as String).toByteArray(Charsets.ISO_8859_1), asByteArray)
                }.toMutableList<Any?>()
            }
            "join" -> PyBuiltin("join") { args, _ ->
                val out = java.io.ByteArrayOutputStream()
                var first = true
                for (item in toIterable(args.firstOrNull(), line, interp)) {
                    if (!first) out.write(rawBytes)
                    first = false
                    out.write(extractRawBytes(item, line))
                }
                normalizeBytesMethodResult(out.toByteArray(), asByteArray)
            }
            "replace" -> PyBuiltin("replace") { args, _ ->
                val old = argToByteString(args.getOrNull(0))
                val newStr = argToByteString(args.getOrNull(1))
                val count = args.getOrNull(2)?.let { toLong(it).toInt() } ?: -1
                normalizeBytesMethodResult(pyReplace(latin, old, newStr, count).toByteArray(Charsets.ISO_8859_1), asByteArray)
            }
            "find" -> PyBuiltin("find") { args, _ ->
                val sub = when (val a = args.getOrNull(0)) {
                    is Number -> byteArrayOf((a.toInt() and 0xFF).toByte()).toString(Charsets.ISO_8859_1)
                    else -> argToByteString(a)
                }
                val start = args.getOrNull(1)?.let { normalizeSliceBound(toLong(it).toInt(), latin.length) } ?: 0
                val end = args.getOrNull(2)?.let { normalizeSliceBound(toLong(it).toInt(), latin.length) } ?: latin.length
                if (start > end) -1L else latin.substring(start, end).indexOf(sub).let { if (it == -1) -1L else (start + it).toLong() }
            }
            "rfind" -> PyBuiltin("rfind") { args, _ ->
                val sub = when (val a = args.getOrNull(0)) {
                    is Number -> byteArrayOf((a.toInt() and 0xFF).toByte()).toString(Charsets.ISO_8859_1)
                    else -> argToByteString(a)
                }
                val start = args.getOrNull(1)?.let { normalizeSliceBound(toLong(it).toInt(), latin.length) } ?: 0
                val end = args.getOrNull(2)?.let { normalizeSliceBound(toLong(it).toInt(), latin.length) } ?: latin.length
                if (start > end) -1L else latin.substring(start, end).lastIndexOf(sub).let { if (it == -1) -1L else (start + it).toLong() }
            }
            "index" -> PyBuiltin("index") { args, _ ->
                val sub = when (val a = args.getOrNull(0)) {
                    is Number -> byteArrayOf((a.toInt() and 0xFF).toByte()).toString(Charsets.ISO_8859_1)
                    else -> argToByteString(a)
                }
                val start = args.getOrNull(1)?.let { normalizeSliceBound(toLong(it).toInt(), latin.length) } ?: 0
                val end = args.getOrNull(2)?.let { normalizeSliceBound(toLong(it).toInt(), latin.length) } ?: latin.length
                val rel = if (start <= end) latin.substring(start, end).indexOf(sub) else -1
                if (rel == -1) throw PyInterpreterException("ValueError: subsection not found", line, "ValueError")
                (start + rel).toLong()
            }
            "rindex" -> PyBuiltin("rindex") { args, _ ->
                val sub = when (val a = args.getOrNull(0)) {
                    is Number -> byteArrayOf((a.toInt() and 0xFF).toByte()).toString(Charsets.ISO_8859_1)
                    else -> argToByteString(a)
                }
                val start = args.getOrNull(1)?.let { normalizeSliceBound(toLong(it).toInt(), latin.length) } ?: 0
                val end = args.getOrNull(2)?.let { normalizeSliceBound(toLong(it).toInt(), latin.length) } ?: latin.length
                val rel = if (start <= end) latin.substring(start, end).lastIndexOf(sub) else -1
                if (rel == -1) throw PyInterpreterException("ValueError: subsection not found", line, "ValueError")
                (start + rel).toLong()
            }
            "count" -> PyBuiltin("count") { args, _ ->
                val sub = when (val a = args.getOrNull(0)) {
                    is Number -> byteArrayOf((a.toInt() and 0xFF).toByte()).toString(Charsets.ISO_8859_1)
                    else -> argToByteString(a)
                }
                val start = args.getOrNull(1)?.let { normalizeSliceBound(toLong(it).toInt(), latin.length) } ?: 0
                val end = args.getOrNull(2)?.let { normalizeSliceBound(toLong(it).toInt(), latin.length) } ?: latin.length
                if (start > end) 0L else {
                    val slice = latin.substring(start, end)
                    if (sub.isEmpty()) (slice.length + 1).toLong()
                    else {
                        var c = 0L; var idx = 0
                        while (true) {
                            idx = slice.indexOf(sub, idx)
                            if (idx == -1) break
                            c++; idx += sub.length
                        }
                        c
                    }
                }
            }
            "startswith" -> PyBuiltin("startswith") { args, _ ->
                val p = args.getOrNull(0)
                if (p is PyTuple) p.items.any { latin.startsWith(argToByteString(it)) } else latin.startsWith(argToByteString(p))
            }
            "endswith" -> PyBuiltin("endswith") { args, _ ->
                val p = args.getOrNull(0)
                if (p is PyTuple) p.items.any { latin.endsWith(argToByteString(it)) } else latin.endsWith(argToByteString(p))
            }
            "isdigit" -> PyBuiltin("isdigit") { _, _ -> rawBytes.isNotEmpty() && rawBytes.all { (it.toInt() and 0xFF) in '0'.code..'9'.code } }
            "isalpha" -> PyBuiltin("isalpha") { _, _ -> rawBytes.isNotEmpty() && rawBytes.all { val u = it.toInt() and 0xFF; u in 'a'.code..'z'.code || u in 'A'.code..'Z'.code } }
            "isalnum" -> PyBuiltin("isalnum") { _, _ -> rawBytes.isNotEmpty() && rawBytes.all { val u = it.toInt() and 0xFF; u in 'a'.code..'z'.code || u in 'A'.code..'Z'.code || u in '0'.code..'9'.code } }
            "isascii" -> PyBuiltin("isascii") { _, _ -> rawBytes.all { (it.toInt() and 0xFF) < 128 } }
            "isspace" -> PyBuiltin("isspace") { _, _ -> rawBytes.isNotEmpty() && rawBytes.all { (it.toInt() and 0xFF) in listOf(0x20, 0x09, 0x0A, 0x0D, 0x0B, 0x0C) } }
            "islower" -> PyBuiltin("islower") { _, _ ->
                val hasLetter = rawBytes.any { val u = it.toInt() and 0xFF; u in 'a'.code..'z'.code || u in 'A'.code..'Z'.code }
                hasLetter && rawBytes.none { (it.toInt() and 0xFF) in 'A'.code..'Z'.code }
            }
            "isupper" -> PyBuiltin("isupper") { _, _ ->
                val hasLetter = rawBytes.any { val u = it.toInt() and 0xFF; u in 'a'.code..'z'.code || u in 'A'.code..'Z'.code }
                hasLetter && rawBytes.none { (it.toInt() and 0xFF) in 'a'.code..'z'.code }
            }
            "istitle" -> PyBuiltin("istitle") { _, _ ->
                var hasCased = false
                var prevCased = false
                var ok = true
                for (b in rawBytes) {
                    val u = b.toInt() and 0xFF
                    when {
                        u in 'A'.code..'Z'.code -> {
                            hasCased = true
                            if (prevCased) { ok = false; break }
                            prevCased = true
                        }
                        u in 'a'.code..'z'.code -> {
                            hasCased = true
                            if (!prevCased) { ok = false; break }
                            prevCased = true
                        }
                        else -> prevCased = false
                    }
                }
                hasCased && ok
            }
            "zfill" -> PyBuiltin("zfill") { args, _ ->
                val w = requireSafeWidth(toLong(args.firstOrNull()), line)
                val res = if (latin.length >= w) latin else if (latin.startsWith("+") || latin.startsWith("-")) {
                    latin[0] + latin.substring(1).padStart(w - 1, '0')
                } else latin.padStart(w, '0')
                normalizeBytesMethodResult(res.toByteArray(Charsets.ISO_8859_1), asByteArray)
            }
            "center" -> PyBuiltin("center") { args, _ ->
                val w = requireSafeWidth(toLong(args.firstOrNull()), line)
                val fillByte = args.getOrNull(1)?.let { extractRawBytes(it, line).firstOrNull()?.toInt()?.and(0xFF)?.toChar() } ?: ' '
                val res = if (latin.length >= w) latin else {
                    val pad = w - latin.length
                    val left = pad / 2 + if (pad % 2 == 1 && w % 2 == 1) 1 else 0
                    val r = pad - left
                    fillByte.toString().repeat(left) + latin + fillByte.toString().repeat(r)
                }
                normalizeBytesMethodResult(res.toByteArray(Charsets.ISO_8859_1), asByteArray)
            }
            "ljust" -> PyBuiltin("ljust") { args, _ ->
                val w = requireSafeWidth(toLong(args.firstOrNull()), line)
                val fillByte = args.getOrNull(1)?.let { extractRawBytes(it, line).firstOrNull()?.toInt()?.and(0xFF)?.toChar() } ?: ' '
                normalizeBytesMethodResult(latin.padEnd(w, fillByte).toByteArray(Charsets.ISO_8859_1), asByteArray)
            }
            "rjust" -> PyBuiltin("rjust") { args, _ ->
                val w = requireSafeWidth(toLong(args.firstOrNull()), line)
                val fillByte = args.getOrNull(1)?.let { extractRawBytes(it, line).firstOrNull()?.toInt()?.and(0xFF)?.toChar() } ?: ' '
                normalizeBytesMethodResult(latin.padStart(w, fillByte).toByteArray(Charsets.ISO_8859_1), asByteArray)
            }
            "expandtabs" -> PyBuiltin("expandtabs") { args, kwargs ->
                val tabsize = requireSafeWidth((kwargs["tabsize"] ?: args.firstOrNull())?.let { toLong(it) } ?: 8L, line)
                val expanded = expandTabsString(latin, tabsize, line)
                normalizeBytesMethodResult(expanded.toByteArray(Charsets.ISO_8859_1), asByteArray)
            }
            "partition" -> PyBuiltin("partition") { args, _ ->
                val sep = argToByteString(args.firstOrNull())
                val idx = latin.indexOf(sep)
                if (idx == -1) PyTuple(listOf(normalizeBytesMethodResult(rawBytes.copyOf(), asByteArray), normalizeBytesMethodResult(ByteArray(0), asByteArray), normalizeBytesMethodResult(ByteArray(0), asByteArray)))
                else PyTuple(listOf(
                    normalizeBytesMethodResult(rawBytes.copyOfRange(0, idx), asByteArray),
                    normalizeBytesMethodResult(rawBytes.copyOfRange(idx, idx + sep.length), asByteArray),
                    normalizeBytesMethodResult(rawBytes.copyOfRange(idx + sep.length, rawBytes.size), asByteArray)
                ))
            }
            "rpartition" -> PyBuiltin("rpartition") { args, _ ->
                val sep = argToByteString(args.firstOrNull())
                val idx = latin.lastIndexOf(sep)
                if (idx == -1) PyTuple(listOf(normalizeBytesMethodResult(ByteArray(0), asByteArray), normalizeBytesMethodResult(ByteArray(0), asByteArray), normalizeBytesMethodResult(rawBytes.copyOf(), asByteArray)))
                else PyTuple(listOf(
                    normalizeBytesMethodResult(rawBytes.copyOfRange(0, idx), asByteArray),
                    normalizeBytesMethodResult(rawBytes.copyOfRange(idx, idx + sep.length), asByteArray),
                    normalizeBytesMethodResult(rawBytes.copyOfRange(idx + sep.length, rawBytes.size), asByteArray)
                ))
            }
            "removeprefix" -> PyBuiltin("removeprefix") { args, _ ->
                val prefix = argToByteString(args.firstOrNull())
                normalizeBytesMethodResult(latin.removePrefix(prefix).toByteArray(Charsets.ISO_8859_1), asByteArray)
            }
            "removesuffix" -> PyBuiltin("removesuffix") { args, _ ->
                val suffix = argToByteString(args.firstOrNull())
                normalizeBytesMethodResult(latin.removeSuffix(suffix).toByteArray(Charsets.ISO_8859_1), asByteArray)
            }
            "translate" -> PyBuiltin("translate") { args, kwargs ->
                val tableArg = args.getOrNull(0)
                val deleteArg = kwargs["delete"] ?: args.getOrNull(1)
                val deleteSet = deleteArg?.let { extractRawBytes(it, line).map { b -> b.toInt() and 0xFF }.toSet() } ?: emptySet()
                val table = if (tableArg != null) extractRawBytes(tableArg, line) else null
                val out = java.io.ByteArrayOutputStream()
                for (b in rawBytes) {
                    val u = b.toInt() and 0xFF
                    if (u in deleteSet) continue
                    out.write(if (table != null && table.size == 256) (table[u].toInt() and 0xFF) else u)
                }
                normalizeBytesMethodResult(out.toByteArray(), asByteArray)
            }
            else -> throw PyInterpreterException("AttributeError: '$typeLabel' object has no attribute '$attr'", line, "AttributeError")
        }
    }

    private fun expandTabsString(s: String, tabsize: Int, line: Int = 0): String {
        val ts = tabsize.coerceAtLeast(0)
        val sb = StringBuilder(s.length)
        var col = 0
        for (c in s) {
            when (c) {
                '\t' -> {
                    val spaces = if (ts == 0) 0 else ts - (col % ts)
                    if (sb.length.toLong() + spaces.toLong() > MAX_STRING_OUTPUT_LEN.toLong()) {
                        throw PyInterpreterException("MemoryError: expandtabs output exceeds safety limit", line, "MemoryError")
                    }
                    repeat(spaces) { sb.append(' ') }
                    col += spaces
                }
                '\n', '\r' -> {
                    if (sb.length >= MAX_STRING_OUTPUT_LEN) {
                        throw PyInterpreterException("MemoryError: expandtabs output exceeds safety limit", line, "MemoryError")
                    }
                    sb.append(c)
                    col = 0
                }
                else -> {
                    if (sb.length >= MAX_STRING_OUTPUT_LEN) {
                        throw PyInterpreterException("MemoryError: expandtabs output exceeds safety limit", line, "MemoryError")
                    }
                    sb.append(c)
                    col++
                }
            }
        }
        return sb.toString()
    }

    fun getBuiltinMethod(target: Any?, attr: String, interp: PythonInterpreter, line: Int): Any? {
        if (target is PyBytes) {
            return resolveBytesLikeMethod(target.bytes, null, attr, interp, line)
        }
        if (target is PyByteArray) {
            return resolveBytesLikeMethod(target.toByteArray(), target, attr, interp, line)
        }
        if (target is PyRange) {
            return when (attr) {
                "start" -> target.start
                "stop" -> target.stop
                "step" -> target.step
                "count" -> PyBuiltin("count") { args, _ ->
                    val n = (args.firstOrNull() as? Number)?.toLong() ?: if (args.firstOrNull() is Boolean) (if (args[0] == true) 1L else 0L) else null
                    if (n != null && target.containsInt(n)) 1L else 0L
                }
                "index" -> PyBuiltin("index") { args, _ ->
                    val n = (args.firstOrNull() as? Number)?.toLong()
                        ?: throw PyInterpreterException("ValueError: ${formatPyRepr(args.firstOrNull())} is not in range", line, "ValueError")
                    target.indexOfInt(n, line)
                }
                else -> throw PyInterpreterException("AttributeError: 'range' object has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is PySlice) {
            return when (attr) {
                "start" -> target.start
                "stop" -> target.stop
                "step" -> target.step
                "indices" -> PyBuiltin("indices") { args, _ ->
                    val length = toLong(args.firstOrNull()).coerceAtLeast(0L)
                    val step = (target.step as? Number)?.toLong() ?: 1L
                    if (step == 0L) throw PyInterpreterException("ValueError: slice step cannot be zero", line, "ValueError")
                    val start: Long
                    val stop: Long
                    if (step > 0L) {
                        val sRaw = (target.start as? Number)?.toLong()
                        start = if (sRaw == null) 0L else (if (sRaw < 0L) (length + sRaw).coerceAtLeast(0L) else sRaw.coerceAtMost(length))
                        val eRaw = (target.stop as? Number)?.toLong()
                        stop = if (eRaw == null) length else (if (eRaw < 0L) (length + eRaw).coerceAtLeast(0L) else eRaw.coerceAtMost(length))
                    } else {
                        val sRaw = (target.start as? Number)?.toLong()
                        start = if (sRaw == null) length - 1L else (if (sRaw < 0L) (length + sRaw).coerceAtLeast(-1L) else sRaw.coerceAtMost(length - 1L))
                        val eRaw = (target.stop as? Number)?.toLong()
                        stop = if (eRaw == null) -1L else (if (eRaw < 0L) (length + eRaw).coerceAtLeast(-1L) else eRaw.coerceAtMost(length - 1L))
                    }
                    PyTuple(listOf(start, stop, step))
                }
                else -> throw PyInterpreterException("AttributeError: 'slice' object has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is PyComplex) {
            return when (attr) {
                "real" -> target.real
                "imag" -> target.imag
                "conjugate" -> PyBuiltin("conjugate") { _, _ ->
                    PyComplex(target.real, if (target.imag == 0.0) target.imag else -target.imag)
                }
                "from_number" -> getBuiltinTypeAttr("complex", "from_number", interp, line)
                else -> throw PyInterpreterException("AttributeError: 'complex' object has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is Long || target is Int || target is Boolean) {
            val n = when (target) {
                is Boolean -> if (target) 1L else 0L
                is Number -> target.toLong()
                else -> 0L
            }
            return when (attr) {
                "real", "numerator" -> n
                "imag" -> 0L
                "denominator" -> 1L
                "conjugate" -> PyBuiltin("conjugate") { _, _ -> n }
                "bit_length" -> PyBuiltin("bit_length") { _, _ ->
                    val absVal = if (n == Long.MIN_VALUE) java.math.BigInteger.valueOf(n).abs() else java.math.BigInteger.valueOf(abs(n))
                    absVal.bitLength().toLong()
                }
                "bit_count" -> PyBuiltin("bit_count") { _, _ ->
                    java.lang.Long.bitCount(if (n < 0) -n else n).toLong()
                }
                "as_integer_ratio" -> PyBuiltin("as_integer_ratio") { _, _ -> PyTuple(listOf(n, 1L)) }
                "is_integer" -> PyBuiltin("is_integer") { _, _ -> true }
                "to_bytes" -> PyBuiltin("to_bytes") { args, kwargs ->
                    val length = (kwargs["length"] ?: args.getOrNull(0))?.let { toLong(it).toInt() } ?: 1
                    val byteorder = (kwargs["byteorder"] ?: args.getOrNull(1) ?: "big").toString()
                    val signed = isTruthy(kwargs["signed"] ?: args.getOrNull(2))
                    if (!signed && n < 0L) throw PyInterpreterException("OverflowError: can't convert negative int to unsigned", line, "OverflowError")
                    val bi = java.math.BigInteger.valueOf(n)
                    val raw = ByteArray(length)
                    val fillByte: Byte = if (n < 0L) (-1).toByte() else 0
                    for (i in 0 until length) raw[i] = fillByte
                    val shiftCount = minOf(length, 8)
                    for (i in 0 until shiftCount) {
                        val b = ((n ushr (i * 8)) and 0xFFL).toByte()
                        if (byteorder == "little") raw[i] = b else raw[length - 1 - i] = b
                    }
                    if (byteorder != "big" && byteorder != "little") {
                        throw PyInterpreterException("ValueError: byteorder must be either 'little' or 'big'", line, "ValueError")
                    }
                    if (!signed && n != 0L && (bi.bitLength() + 7) / 8 > length) {
                        throw PyInterpreterException("OverflowError: int too big to convert", line, "OverflowError")
                    }
                    PyBytes(raw)
                }
                "from_bytes" -> getBuiltinTypeAttr("int", "from_bytes", interp, line)
                else -> throw PyInterpreterException("AttributeError: '${pyTypeName(target)}' object has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is Double || target is Float) {
            val d = toDouble(target)
            return when (attr) {
                "real" -> d
                "imag" -> 0.0
                "conjugate" -> PyBuiltin("conjugate") { _, _ -> d }
                "is_integer" -> PyBuiltin("is_integer") { _, _ -> d.isFinite() && d == kotlin.math.floor(d) }
                "as_integer_ratio" -> PyBuiltin("as_integer_ratio") { _, _ ->
                    if (!d.isFinite()) throw PyInterpreterException("OverflowError: cannot convert Infinity/NaN to integer ratio", line, "OverflowError")
                    if (d == 0.0) PyTuple(listOf(0L, 1L))
                    else {
                        val bits = java.lang.Double.doubleToRawLongBits(d)
                        val neg = (bits ushr 63) != 0L
                        var exp = ((bits ushr 52) and 0x7FFL).toInt() - 1023 - 52
                        var mant = (bits and 0x000F_FFFF_FFFF_FFFFL) or (1L shl 52)
                        while ((mant and 1L) == 0L && exp < 0) {
                            mant = mant ushr 1
                            exp++
                        }
                        if (neg) mant = -mant
                        val num = if (exp > 0) mant shl exp else mant
                        val den = if (exp < 0) 1L shl (-exp) else 1L
                        PyTuple(listOf(num, den))
                    }
                }
                "hex" -> PyBuiltin("hex") { _, _ -> java.lang.Double.toHexString(d) }
                "fromhex" -> getBuiltinTypeAttr("float", "fromhex", interp, line)
                "from_number" -> getBuiltinTypeAttr("float", "from_number", interp, line)
                else -> throw PyInterpreterException("AttributeError: 'float' object has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is PyTuple) {
            return when (attr) {
                "count" -> PyBuiltin("count") { args, _ -> target.items.count { pyEquals(it, args.firstOrNull(), interp) }.toLong() }
                "index" -> PyBuiltin("index") { args, _ ->
                    val needle = args.firstOrNull()
                    val idx = target.items.indexOfFirst { pyEquals(it, needle, interp) }
                    if (idx == -1) throw PyInterpreterException("ValueError: tuple.index(x): x not in tuple", line, "ValueError")
                    idx.toLong()
                }
                else -> throw PyInterpreterException("AttributeError: 'tuple' has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is PySet) {
            return when (attr) {
                "add" -> PyBuiltin("add") { args, _ ->
                    val x = args.firstOrNull()
                    if (target.items.none { pyEquals(it, x, interp) }) target.items.add(x)
                    null
                }
                "remove" -> PyBuiltin("remove") { args, _ ->
                    val x = args.firstOrNull()
                    val match = target.items.firstOrNull { pyEquals(it, x, interp) }
                        ?: throw PyInterpreterException("KeyError: ${formatPyRepr(x)}", line, "KeyError")
                    target.items.remove(match)
                    null
                }
                "discard" -> PyBuiltin("discard") { args, _ ->
                    val x = args.firstOrNull()
                    val match = target.items.firstOrNull { pyEquals(it, x, interp) }
                    if (match != null) target.items.remove(match)
                    null
                }
                "pop" -> PyBuiltin("pop") { _, _ ->
                    val first = target.items.firstOrNull()
                        ?: throw PyInterpreterException("KeyError: 'pop from an empty set'", line, "KeyError")
                    target.items.remove(first)
                    first
                }
                "clear" -> PyBuiltin("clear") { _, _ -> target.items.clear(); null }
                "copy" -> PyBuiltin("copy") { _, _ -> PySet(LinkedHashSet(target.items)) }
                "union" -> PyBuiltin("union") { args, _ ->
                    val out = LinkedHashSet(target.items)
                    args.forEach { arg ->
                        for (item in toIterable(arg, line, interp)) {
                            if (out.none { pyEquals(it, item, interp) }) out.add(item)
                        }
                    }
                    PySet(out)
                }
                "update" -> PyBuiltin("update") { args, _ ->
                    args.forEach { arg ->
                        for (item in toIterable(arg, line, interp)) {
                            if (target.items.none { pyEquals(it, item, interp) }) target.items.add(item)
                        }
                    }
                    null
                }
                "intersection" -> PyBuiltin("intersection") { args, _ ->
                    var current = target.items.toList()
                    for (arg in args) {
                        val other = toIterable(arg, line, interp).toList()
                        current = current.filter { item -> other.any { pyEquals(item, it, interp) } }
                    }
                    PySet(LinkedHashSet(current))
                }
                "intersection_update" -> PyBuiltin("intersection_update") { args, _ ->
                    var current = target.items.toList()
                    for (arg in args) {
                        val other = toIterable(arg, line, interp).toList()
                        current = current.filter { item -> other.any { pyEquals(item, it, interp) } }
                    }
                    target.items.clear()
                    target.items.addAll(current)
                    null
                }
                "difference" -> PyBuiltin("difference") { args, _ ->
                    val exclude = args.flatMap { toIterable(it, line, interp) }
                    PySet(LinkedHashSet(target.items.filter { item -> exclude.none { pyEquals(item, it, interp) } }))
                }
                "difference_update" -> PyBuiltin("difference_update") { args, _ ->
                    val exclude = args.flatMap { toIterable(it, line, interp) }
                    val kept = target.items.filter { item -> exclude.none { pyEquals(item, it, interp) } }
                    target.items.clear()
                    target.items.addAll(kept)
                    null
                }
                "symmetric_difference" -> PyBuiltin("symmetric_difference") { args, _ ->
                    val other = toIterable(args.firstOrNull(), line, interp).toList()
                    val out = LinkedHashSet<Any?>()
                    target.items.filter { item -> other.none { pyEquals(item, it, interp) } }.forEach { out.add(it) }
                    other.filter { item -> target.items.none { pyEquals(item, it, interp) } }.forEach {
                        if (out.none { e -> pyEquals(e, it, interp) }) out.add(it)
                    }
                    PySet(out)
                }
                "symmetric_difference_update" -> PyBuiltin("symmetric_difference_update") { args, _ ->
                    val other = toIterable(args.firstOrNull(), line, interp).toList()
                    val next = LinkedHashSet<Any?>()
                    target.items.filter { item -> other.none { pyEquals(item, it, interp) } }.forEach { next.add(it) }
                    other.filter { item -> target.items.none { pyEquals(item, it, interp) } }.forEach {
                        if (next.none { e -> pyEquals(e, it, interp) }) next.add(it)
                    }
                    target.items.clear()
                    target.items.addAll(next)
                    null
                }
                "isdisjoint" -> PyBuiltin("isdisjoint") { args, _ ->
                    val other = toIterable(args.firstOrNull(), line, interp).toList()
                    target.items.none { item -> other.any { pyEquals(item, it, interp) } }
                }
                "issubset" -> PyBuiltin("issubset") { args, _ ->
                    val other = toIterable(args.firstOrNull(), line, interp).toList()
                    target.items.all { item -> other.any { pyEquals(item, it, interp) } }
                }
                "issuperset" -> PyBuiltin("issuperset") { args, _ ->
                    val other = toIterable(args.firstOrNull(), line, interp).toList()
                    other.all { item -> target.items.any { pyEquals(item, it, interp) } }
                }
                else -> throw PyInterpreterException("AttributeError: 'set' has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is PyFrozenSet) {
            return when (attr) {
                "copy" -> PyBuiltin("copy") { _, _ -> target }
                "union" -> PyBuiltin("union") { args, _ ->
                    val out = LinkedHashSet(target.items)
                    args.forEach { arg ->
                        for (item in toIterable(arg, line, interp)) {
                            if (out.none { pyEquals(it, item, interp) }) out.add(item)
                        }
                    }
                    PyFrozenSet(out)
                }
                "intersection" -> PyBuiltin("intersection") { args, _ ->
                    var current = target.items.toList()
                    for (arg in args) {
                        val other = toIterable(arg, line, interp).toList()
                        current = current.filter { item -> other.any { pyEquals(item, it, interp) } }
                    }
                    PyFrozenSet(LinkedHashSet(current))
                }
                "difference" -> PyBuiltin("difference") { args, _ ->
                    val exclude = args.flatMap { toIterable(it, line, interp) }
                    PyFrozenSet(LinkedHashSet(target.items.filter { item -> exclude.none { pyEquals(item, it, interp) } }))
                }
                "symmetric_difference" -> PyBuiltin("symmetric_difference") { args, _ ->
                    val other = toIterable(args.firstOrNull(), line, interp).toList()
                    val out = LinkedHashSet<Any?>()
                    target.items.filter { item -> other.none { pyEquals(item, it, interp) } }.forEach { out.add(it) }
                    other.filter { item -> target.items.none { pyEquals(item, it, interp) } }.forEach {
                        if (out.none { e -> pyEquals(e, it, interp) }) out.add(it)
                    }
                    PyFrozenSet(out)
                }
                "isdisjoint" -> PyBuiltin("isdisjoint") { args, _ ->
                    val other = toIterable(args.firstOrNull(), line, interp).toList()
                    target.items.none { item -> other.any { pyEquals(item, it, interp) } }
                }
                "issubset" -> PyBuiltin("issubset") { args, _ ->
                    val other = toIterable(args.firstOrNull(), line, interp).toList()
                    target.items.all { item -> other.any { pyEquals(item, it, interp) } }
                }
                "issuperset" -> PyBuiltin("issuperset") { args, _ ->
                    val other = toIterable(args.firstOrNull(), line, interp).toList()
                    other.all { item -> target.items.any { pyEquals(item, it, interp) } }
                }
                else -> throw PyInterpreterException("AttributeError: 'frozenset' has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is MutableList<*>) {
            @Suppress("UNCHECKED_CAST")
            val mut = target as MutableList<Any?>
            return when (attr) {
                "append" -> PyBuiltin("append") { args, _ -> mut.add(args.firstOrNull()); null }
                "extend" -> PyBuiltin("extend") { args, _ -> mut.addAll(toIterable(args.firstOrNull(), line, interp)); null }
                "insert" -> PyBuiltin("insert") { args, _ ->
                    var idx = toLong(args[0]).toInt()
                    if (idx < 0) idx += mut.size
                    idx = idx.coerceIn(0, mut.size)
                    mut.add(idx, args[1])
                    null
                }
                "remove" -> PyBuiltin("remove") { args, _ ->
                    val needle = args.firstOrNull()
                    val idx = mut.indexOfFirst { pyEquals(it, needle, interp) }
                    if (idx == -1) throw PyInterpreterException("ValueError: list.remove(x): x not in list", line, "ValueError")
                    mut.removeAt(idx)
                    null
                }
                "pop" -> PyBuiltin("pop") { args, _ ->
                    if (mut.isEmpty()) throw PyInterpreterException("IndexError: pop from empty list", line, "IndexError")
                    if (args.isEmpty()) mut.removeAt(mut.lastIndex)
                    else {
                        var idx = toLong(args[0]).toInt()
                        if (idx < 0) idx += mut.size
                        if (idx !in mut.indices) throw PyInterpreterException("IndexError: pop index out of range", line, "IndexError")
                        mut.removeAt(idx)
                    }
                }
                "clear" -> PyBuiltin("clear") { _, _ -> mut.clear(); null }
                "index" -> PyBuiltin("index") { args, _ ->
                    val needle = args.firstOrNull()
                    val start = args.getOrNull(1)?.let { toLong(it).toInt().let { s -> if (s < 0) (mut.size + s).coerceAtLeast(0) else s } } ?: 0
                    val end = args.getOrNull(2)?.let { toLong(it).toInt().let { e -> if (e < 0) (mut.size + e).coerceAtLeast(0) else e } } ?: mut.size
                    var found = -1
                    for (i in start.coerceIn(0, mut.size) until end.coerceIn(0, mut.size)) {
                        if (pyEquals(mut[i], needle, interp)) { found = i; break }
                    }
                    if (found == -1) throw PyInterpreterException("ValueError: item is not in list", line, "ValueError")
                    found.toLong()
                }
                "count" -> PyBuiltin("count") { args, _ ->
                    val needle = args.firstOrNull()
                    mut.count { pyEquals(it, needle, interp) }.toLong()
                }
                "reverse" -> PyBuiltin("reverse") { _, _ -> mut.reverse(); null }
                "copy" -> PyBuiltin("copy") { _, _ -> mut.toMutableList() }
                "sort" -> PyBuiltin("sort") { _, kwargs ->
                    val reverse = isTruthy(kwargs["reverse"])
                    val keyFn = kwargs["key"]
                    if (keyFn != null) {
                        val keyed = mut.map { it to interp.callCallable(keyFn, listOf(it), emptyMap(), line) }.toMutableList()
                        keyed.sortWith { a, b ->
                            val cmp = compareForSort(a.second, b.second, interp, line)
                            if (reverse) -cmp else cmp
                        }
                        mut.clear()
                        mut.addAll(keyed.map { it.first })
                    } else {
                        mut.sortWith { a, b ->
                            val cmp = compareForSort(a, b, interp, line)
                            if (reverse) -cmp else cmp
                        }
                    }
                    null
                }
                else -> throw PyInterpreterException("AttributeError: 'list' has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is Map<*, *>) {
            @Suppress("UNCHECKED_CAST")
            val map = target as MutableMap<Any?, Any?>
            return when (attr) {
                "items" -> PyBuiltin("items") { _, _ -> map.entries.map { PyTuple(listOf(it.key, it.value)) }.toMutableList() }
                "keys" -> PyBuiltin("keys") { _, _ -> map.keys.toMutableList() }
                "values" -> PyBuiltin("values") { _, _ -> map.values.toMutableList() }
                "get" -> PyBuiltin("get") { args, _ ->
                    val k = args.firstOrNull()
                    if (map.containsKey(k)) map[k] else args.getOrNull(1)
                }
                "pop" -> PyBuiltin("pop") { args, _ ->
                    val k = args.firstOrNull()
                    if (map.containsKey(k)) map.remove(k)
                    else if (args.size > 1) args[1]
                    else throw PyInterpreterException("KeyError: $k", line, "KeyError")
                }
                "popitem" -> PyBuiltin("popitem") { _, _ ->
                    val lastEntry = map.entries.lastOrNull()
                        ?: throw PyInterpreterException("KeyError: 'popitem(): dictionary is empty'", line, "KeyError")
                    val k = lastEntry.key
                    val v = lastEntry.value
                    map.remove(k)
                    PyTuple(listOf(k, v))
                }
                "update" -> PyBuiltin("update") { args, kwargs ->
                    val first = args.firstOrNull()
                    when (first) {
                        is Map<*, *> -> first.forEach { (k, v) -> map[k] = v }
                        null -> {}
                        else -> for (entry in toIterable(first, line, interp)) {
                            val pair = toIterable(entry, line, interp).toList()
                            if (pair.size != 2) {
                                throw PyInterpreterException("ValueError: dictionary update sequence element has length ${pair.size}; 2 is required", line, "ValueError")
                            }
                            map[pair[0]] = pair[1]
                        }
                    }
                    kwargs.forEach { (k, v) -> map[k] = v }
                    null
                }
                "setdefault" -> PyBuiltin("setdefault") { args, _ ->
                    val k = args.firstOrNull()
                    if (!map.containsKey(k)) map[k] = args.getOrNull(1)
                    map[k]
                }
                "fromkeys" -> getBuiltinTypeAttr("dict", "fromkeys", interp, line)
                "clear" -> PyBuiltin("clear") { _, _ -> map.clear(); null }
                "copy" -> PyBuiltin("copy") { _, _ -> if (map is PyOrderedDict) PyOrderedDict().apply { putAll(map) } else LinkedHashMap(map) }
                "move_to_end" -> {
                    if (map !is PyOrderedDict) {
                        throw PyInterpreterException("AttributeError: 'dict' has no attribute 'move_to_end'", line, "AttributeError")
                    }
                    PyBuiltin("move_to_end") { args, kwargs ->
                        val key = args.firstOrNull()
                        if (!map.containsKey(key)) throw PyInterpreterException("KeyError: ${formatPyRepr(key)}", line, "KeyError")
                        val last = if (kwargs.containsKey("last")) isTruthy(kwargs["last"]) else if (args.size > 1) isTruthy(args[1]) else true
                        val value = map.remove(key)
                        if (last) {
                            map[key] = value
                        } else {
                            val existing = map.entries.map { it.key to it.value }
                            map.clear()
                            map[key] = value
                            existing.forEach { (k, v) -> map[k] = v }
                        }
                        null
                    }
                }
                else -> throw PyInterpreterException("AttributeError: 'dict' has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is String) {
            return when (attr) {
                "upper" -> PyBuiltin("upper") { _, _ -> target.uppercase() }
                "lower" -> PyBuiltin("lower") { _, _ -> target.lowercase() }
                "casefold" -> PyBuiltin("casefold") { _, _ -> target.lowercase(Locale.ROOT).replace("ß", "ss") }
                "title" -> PyBuiltin("title") { _, _ -> pyTitle(target) }
                "capitalize" -> PyBuiltin("capitalize") { _, _ -> target.lowercase().replaceFirstChar { it.uppercase() } }
                "swapcase" -> PyBuiltin("swapcase") { _, _ ->
                    buildString(target.length) {
                        for (c in target) append(when { c.isUpperCase() -> c.lowercaseChar(); c.isLowerCase() -> c.uppercaseChar(); else -> c })
                    }
                }
                "strip" -> PyBuiltin("strip") { args, _ ->
                    val chars = args.firstOrNull()?.toString()?.toCharArray()
                    if (chars == null) target.trim() else target.trim(*chars)
                }
                "lstrip" -> PyBuiltin("lstrip") { args, _ ->
                    val chars = args.firstOrNull()?.toString()?.toCharArray()
                    if (chars == null) target.trimStart() else target.trimStart(*chars)
                }
                "rstrip" -> PyBuiltin("rstrip") { args, _ ->
                    val chars = args.firstOrNull()?.toString()?.toCharArray()
                    if (chars == null) target.trimEnd() else target.trimEnd(*chars)
                }
                "split" -> PyBuiltin("split") { args, kwargs ->
                    val sep = (kwargs["sep"] ?: args.getOrNull(0))?.toString()
                    val maxSplit = (kwargs["maxsplit"] ?: args.getOrNull(1))?.let { toLong(it).toInt() } ?: -1
                    pySplit(target, sep, maxSplit)
                }
                "rsplit" -> PyBuiltin("rsplit") { args, kwargs ->
                    val sep = (kwargs["sep"] ?: args.getOrNull(0))?.toString()
                    val maxSplit = (kwargs["maxsplit"] ?: args.getOrNull(1))?.let { toLong(it).toInt() } ?: -1
                    pyRSplit(target, sep, maxSplit)
                }
                "splitlines" -> PyBuiltin("splitlines") { args, kwargs ->
                    val keepEnds = isTruthy(kwargs["keepends"] ?: args.firstOrNull())
                    pySplitLines(target, keepEnds)
                }
                "join" -> PyBuiltin("join") { args, _ ->
                    val parts = toIterable(args.firstOrNull(), line, interp).map { item ->
                        if (item !is String) {
                            throw PyInterpreterException("TypeError: sequence item: expected str instance, ${pyTypeName(item)} found", line, "TypeError")
                        }
                        item
                    }
                    parts.joinToString(target)
                }
                "replace" -> PyBuiltin("replace") { args, _ ->
                    val old = args[0].toString()
                    val newStr = args[1].toString()
                    val count = args.getOrNull(2)?.let { toLong(it).toInt() } ?: -1
                    pyReplace(target, old, newStr, count)
                }
                "find" -> PyBuiltin("find") { args, _ ->
                    val sub = args[0].toString()
                    val start = args.getOrNull(1)?.let { normalizeSliceBound(toLong(it).toInt(), target.length) } ?: 0
                    val end = args.getOrNull(2)?.let { normalizeSliceBound(toLong(it).toInt(), target.length) } ?: target.length
                    if (start > end) -1L
                    else {
                        val subStr = target.substring(start, end)
                        val rel = subStr.indexOf(sub)
                        if (rel == -1) -1L else (start + rel).toLong()
                    }
                }
                "rfind" -> PyBuiltin("rfind") { args, _ ->
                    val sub = args[0].toString()
                    val start = args.getOrNull(1)?.let { normalizeSliceBound(toLong(it).toInt(), target.length) } ?: 0
                    val end = args.getOrNull(2)?.let { normalizeSliceBound(toLong(it).toInt(), target.length) } ?: target.length
                    if (start > end) -1L
                    else {
                        val subStr = target.substring(start, end)
                        val rel = subStr.lastIndexOf(sub)
                        if (rel == -1) -1L else (start + rel).toLong()
                    }
                }
                "index" -> PyBuiltin("index") { args, _ ->
                    val sub = args[0].toString()
                    val start = args.getOrNull(1)?.let { normalizeSliceBound(toLong(it).toInt(), target.length) } ?: 0
                    val end = args.getOrNull(2)?.let { normalizeSliceBound(toLong(it).toInt(), target.length) } ?: target.length
                    val rel = if (start <= end) target.substring(start, end).indexOf(sub) else -1
                    if (rel == -1) throw PyInterpreterException("ValueError: substring not found", line, "ValueError")
                    (start + rel).toLong()
                }
                "rindex" -> PyBuiltin("rindex") { args, _ ->
                    val sub = args[0].toString()
                    val start = args.getOrNull(1)?.let { normalizeSliceBound(toLong(it).toInt(), target.length) } ?: 0
                    val end = args.getOrNull(2)?.let { normalizeSliceBound(toLong(it).toInt(), target.length) } ?: target.length
                    val rel = if (start <= end) target.substring(start, end).lastIndexOf(sub) else -1
                    if (rel == -1) throw PyInterpreterException("ValueError: substring not found", line, "ValueError")
                    (start + rel).toLong()
                }
                "count" -> PyBuiltin("count") { args, _ ->
                    val sub = args[0].toString()
                    val start = args.getOrNull(1)?.let { normalizeSliceBound(toLong(it).toInt(), target.length) } ?: 0
                    val end = args.getOrNull(2)?.let { normalizeSliceBound(toLong(it).toInt(), target.length) } ?: target.length
                    if (start > end) 0L
                    else {
                        val slice = target.substring(start, end)
                        if (sub.isEmpty()) (slice.length + 1).toLong()
                        else {
                            var count = 0L; var idx = 0
                            while (true) {
                                idx = slice.indexOf(sub, idx)
                                if (idx == -1) break
                                count++; idx += sub.length
                            }
                            count
                        }
                    }
                }
                "startswith" -> PyBuiltin("startswith") { args, _ ->
                    val p = args[0]
                    val start = args.getOrNull(1)?.let { normalizeSliceBound(toLong(it).toInt(), target.length) } ?: 0
                    val end = args.getOrNull(2)?.let { normalizeSliceBound(toLong(it).toInt(), target.length) } ?: target.length
                    if (start > end) false else {
                        val sub = target.substring(start, end)
                        if (p is PyTuple) p.items.any { sub.startsWith(it.toString()) } else sub.startsWith(p.toString())
                    }
                }
                "endswith" -> PyBuiltin("endswith") { args, _ ->
                    val p = args[0]
                    val start = args.getOrNull(1)?.let { normalizeSliceBound(toLong(it).toInt(), target.length) } ?: 0
                    val end = args.getOrNull(2)?.let { normalizeSliceBound(toLong(it).toInt(), target.length) } ?: target.length
                    if (start > end) false else {
                        val sub = target.substring(start, end)
                        if (p is PyTuple) p.items.any { sub.endsWith(it.toString()) } else sub.endsWith(p.toString())
                    }
                }
                "isdecimal" -> PyBuiltin("isdecimal") { _, _ -> target.isNotEmpty() && target.all { Character.getType(it) == Character.DECIMAL_DIGIT_NUMBER.toInt() } }
                "isdigit" -> PyBuiltin("isdigit") { _, _ ->
                    target.isNotEmpty() && target.all {
                        it.isDigit() || it in '\u00B2'..'\u00B3' || it == '\u00B9' || it in '\u2070'..'\u2079' || it in '\u2080'..'\u2089'
                    }
                }
                "isnumeric" -> PyBuiltin("isnumeric") { _, _ ->
                    target.isNotEmpty() && target.all {
                        it.isDigit() || when (Character.getType(it)) {
                            Character.DECIMAL_DIGIT_NUMBER.toInt(),
                            Character.LETTER_NUMBER.toInt(),
                            Character.OTHER_NUMBER.toInt() -> true
                            else -> false
                        }
                    }
                }
                "isalpha" -> PyBuiltin("isalpha") { _, _ -> target.isNotEmpty() && target.all { it.isLetter() } }
                "isalnum" -> PyBuiltin("isalnum") { _, _ -> target.isNotEmpty() && target.all { it.isLetterOrDigit() } }
                "isascii" -> PyBuiltin("isascii") { _, _ -> target.all { it.code < 128 } }
                "isspace" -> PyBuiltin("isspace") { _, _ -> target.isNotEmpty() && target.all { it.isWhitespace() } }
                "islower" -> PyBuiltin("islower") { _, _ -> target.any { it.isLetter() } && target.none { it.isUpperCase() } }
                "isupper" -> PyBuiltin("isupper") { _, _ -> target.any { it.isLetter() } && target.none { it.isLowerCase() } }
                "istitle" -> PyBuiltin("istitle") { _, _ ->
                    var hasCased = false
                    var prevCased = false
                    var ok = true
                    for (c in target) {
                        when {
                            c.isUpperCase() || c.isTitleCase() -> {
                                hasCased = true
                                if (prevCased) { ok = false; break }
                                prevCased = true
                            }
                            c.isLowerCase() -> {
                                hasCased = true
                                if (!prevCased) { ok = false; break }
                                prevCased = true
                            }
                            else -> prevCased = false
                        }
                    }
                    hasCased && ok
                }
                "isidentifier" -> PyBuiltin("isidentifier") { _, _ ->
                    target.isNotEmpty() && (target[0] == '_' || target[0].isLetter()) &&
                        target.all { it == '_' || it.isLetterOrDigit() }
                }
                "isprintable" -> PyBuiltin("isprintable") { _, _ ->
                    target.all { c ->
                        when (Character.getType(c)) {
                            Character.CONTROL.toInt(),
                            Character.FORMAT.toInt(),
                            Character.SURROGATE.toInt(),
                            Character.PRIVATE_USE.toInt(),
                            Character.UNASSIGNED.toInt(),
                            Character.LINE_SEPARATOR.toInt(),
                            Character.PARAGRAPH_SEPARATOR.toInt() -> false
                            Character.SPACE_SEPARATOR.toInt() -> c == ' '
                            else -> true
                        }
                    }
                }
                "zfill" -> PyBuiltin("zfill") { args, _ ->
                    val w = requireSafeWidth(toLong(args[0]), line)
                    if (target.length >= w) target
                    else if (target.startsWith("+") || target.startsWith("-")) {
                        target[0] + target.substring(1).padStart(w - 1, '0')
                    } else target.padStart(w, '0')
                }
                "center" -> PyBuiltin("center") { args, _ ->
                    val w = requireSafeWidth(toLong(args[0]), line)
                    val fill = args.getOrNull(1)?.toString()?.firstOrNull() ?: ' '
                    if (target.length >= w) target
                    else {
                        val pad = w - target.length
                        val left = pad / 2 + if (pad % 2 == 1 && w % 2 == 1) 1 else 0
                        val r = pad - left
                        fill.toString().repeat(left) + target + fill.toString().repeat(r)
                    }
                }
                "ljust" -> PyBuiltin("ljust") { args, _ ->
                    val w = requireSafeWidth(toLong(args[0]), line)
                    val fill = args.getOrNull(1)?.toString()?.firstOrNull() ?: ' '
                    target.padEnd(w, fill)
                }
                "rjust" -> PyBuiltin("rjust") { args, _ ->
                    val w = requireSafeWidth(toLong(args[0]), line)
                    val fill = args.getOrNull(1)?.toString()?.firstOrNull() ?: ' '
                    target.padStart(w, fill)
                }
                "expandtabs" -> PyBuiltin("expandtabs") { args, kwargs ->
                    val tabsize = requireSafeWidth((kwargs["tabsize"] ?: args.firstOrNull())?.let { toLong(it) } ?: 8L, line)
                    expandTabsString(target, tabsize, line)
                }
                "partition" -> PyBuiltin("partition") { args, _ ->
                    val sep = args[0].toString()
                    val idx = target.indexOf(sep)
                    if (idx == -1) PyTuple(listOf(target, "", ""))
                    else PyTuple(listOf(target.substring(0, idx), sep, target.substring(idx + sep.length)))
                }
                "rpartition" -> PyBuiltin("rpartition") { args, _ ->
                    val sep = args[0].toString()
                    val idx = target.lastIndexOf(sep)
                    if (idx == -1) PyTuple(listOf("", "", target))
                    else PyTuple(listOf(target.substring(0, idx), sep, target.substring(idx + sep.length)))
                }
                "removeprefix" -> PyBuiltin("removeprefix") { args, _ -> target.removePrefix(args[0].toString()) }
                "removesuffix" -> PyBuiltin("removesuffix") { args, _ -> target.removeSuffix(args[0].toString()) }
                "maketrans" -> getBuiltinTypeAttr("str", "maketrans", interp, line)
                "translate" -> PyBuiltin("translate") { args, _ ->
                    val table = args.firstOrNull() as? Map<*, *>
                        ?: throw PyInterpreterException("TypeError: translate() takes a mapping", line, "TypeError")
                    buildString(target.length) {
                        for (c in target) {
                            val key = c.code.toLong()
                            if (table.containsKey(key)) {
                                when (val mapped = table[key]) {
                                    null -> Unit
                                    is Number -> append(mapped.toInt().toChar())
                                    is String -> append(mapped)
                                }
                            } else {
                                append(c)
                            }
                        }
                    }
                }
                "encode" -> PyBuiltin("encode") { args, kwargs ->
                    val enc = (kwargs["encoding"] ?: args.getOrNull(0) ?: "utf-8").toString()
                    val cs = runCatching { charset(enc) }.getOrElse {
                        throw PyInterpreterException("LookupError: unknown encoding: $enc", line, "LookupError")
                    }
                    PyBytes(target.toByteArray(cs))
                }
                "format" -> PyBuiltin("format") { args, kwargs -> pyStrFormat(target, args, kwargs) }
                "format_map" -> PyBuiltin("format_map") { args, _ ->
                    val rawMap = args.firstOrNull() as? Map<*, *>
                        ?: throw PyInterpreterException("TypeError: format_map() argument must be a mapping", line, "TypeError")
                    val strMap = linkedMapOf<String, Any?>()
                    rawMap.forEach { (k, v) -> if (k != null) strMap[k.toString()] = v }
                    pyStrFormat(target, emptyList(), strMap)
                }
                else -> throw PyInterpreterException("AttributeError: 'str' object has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is PyFile) {
            return when (attr) {
                "read" -> PyBuiltin("read") { _, _ -> target.readAll() }
                "readline" -> PyBuiltin("readline") { _, _ -> target.readLine() }
                "readlines" -> PyBuiltin("readlines") { _, _ -> target.readLines() }
                "write" -> PyBuiltin("write") { args, _ -> target.writeText(args.firstOrNull()?.toString() ?: "") }
                "writelines" -> PyBuiltin("writelines") { args, _ ->
                    toIterable(args.firstOrNull(), line).forEach { target.writeText(it.toString()) }
                    null
                }
                "close" -> PyBuiltin("close") { _, _ -> target.close(); null }
                "__enter__" -> PyBuiltin("__enter__") { _, _ -> target }
                "__exit__" -> PyBuiltin("__exit__") { _, _ -> target.close(); false }
                else -> throw PyInterpreterException("AttributeError: 'TextIOWrapper' has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is PySurfaceData) {
            fun extractVecOrPair(arg: Any?): Pair<Float, Float>? = when (arg) {
                is PyInstance -> {
                    val vx = arg.fields["x"]
                    val vy = arg.fields["y"]
                    if (vx != null && vy != null) toDouble(vx).toFloat() to toDouble(vy).toFloat()
                    else null
                }
                is List<*> -> toDouble(arg.getOrNull(0)).toFloat() to toDouble(arg.getOrNull(1)).toFloat()
                else -> null
            }
            fun buildSurfaceRect(kwargs: Map<String, Any?>): PyRectData {
                val rect = PyRectData(0f, 0f, target.width.toFloat(), target.height.toFloat())
                kwargs["width"]?.let { rect.w = toDouble(it).toFloat() }
                kwargs["height"]?.let { rect.h = toDouble(it).toFloat() }
                extractVecOrPair(kwargs["size"])?.let { (w, h) -> rect.w = w; rect.h = h }
                kwargs["x"]?.let { rect.x = toDouble(it).toFloat() }
                kwargs["y"]?.let { rect.y = toDouble(it).toFloat() }
                kwargs["left"]?.let { rect.x = toDouble(it).toFloat() }
                kwargs["top"]?.let { rect.y = toDouble(it).toFloat() }
                kwargs["right"]?.let { rect.x = toDouble(it).toFloat() - rect.w }
                kwargs["bottom"]?.let { rect.y = toDouble(it).toFloat() - rect.h }
                kwargs["centerx"]?.let { rect.x = toDouble(it).toFloat() - rect.w / 2f }
                kwargs["centery"]?.let { rect.y = toDouble(it).toFloat() - rect.h / 2f }
                extractVecOrPair(kwargs["center"])?.let { (cx, cy) ->
                    rect.x = cx - rect.w / 2f
                    rect.y = cy - rect.h / 2f
                }
                extractVecOrPair(kwargs["topleft"])?.let { (px, py) -> rect.x = px; rect.y = py }
                extractVecOrPair(kwargs["topright"])?.let { (px, py) -> rect.x = px - rect.w; rect.y = py }
                extractVecOrPair(kwargs["bottomleft"])?.let { (px, py) -> rect.x = px; rect.y = py - rect.h }
                extractVecOrPair(kwargs["bottomright"])?.let { (px, py) -> rect.x = px - rect.w; rect.y = py - rect.h }
                extractVecOrPair(kwargs["midtop"])?.let { (px, py) -> rect.x = px - rect.w / 2f; rect.y = py }
                extractVecOrPair(kwargs["midbottom"])?.let { (px, py) -> rect.x = px - rect.w / 2f; rect.y = py - rect.h }
                extractVecOrPair(kwargs["midleft"])?.let { (px, py) -> rect.x = px; rect.y = py - rect.h / 2f }
                extractVecOrPair(kwargs["midright"])?.let { (px, py) -> rect.x = px - rect.w; rect.y = py - rect.h / 2f }
                return rect
            }
            return when (attr) {
                "fill" -> PyBuiltin("fill") { args, _ ->
                    target.clearWithColor(parsePyColor(args.firstOrNull()))
                    null
                }
                "blit" -> PyBuiltin("blit") { args, _ ->
                    val src = args.getOrNull(0) as? PySurfaceData
                        ?: throw PyInterpreterException("TypeError: source must be Surface", line, "TypeError")
                    val dest = args.getOrNull(1)
                    val (dx, dy) = when (dest) {
                        is PyRectData -> dest.x to dest.y
                        else -> extractVecOrPair(dest) ?: (0f to 0f)
                    }
                    target.blitFrom(src, dx, dy)
                    PyRectData(dx, dy, src.width.toFloat(), src.height.toFloat())
                }
                "convert" -> PyBuiltin("convert") { _, _ -> target }
                "convert_alpha" -> PyBuiltin("convert_alpha") { _, _ -> target }
                "copy" -> PyBuiltin("copy") { _, _ -> target.copySurface() }
                "set_alpha" -> PyBuiltin("set_alpha") { _, _ -> null }
                "set_colorkey" -> PyBuiltin("set_colorkey") { _, _ -> null }
                "get_width" -> PyBuiltin("get_width") { _, _ -> target.width.toLong() }
                "get_height" -> PyBuiltin("get_height") { _, _ -> target.height.toLong() }
                "get_size" -> PyBuiltin("get_size") { _, _ -> PyTuple(listOf(target.width.toLong(), target.height.toLong())) }
                "get_rect" -> PyBuiltin("get_rect") { _, kwargs -> buildSurfaceRect(kwargs) }
                "get_frect" -> PyBuiltin("get_frect") { _, kwargs -> buildSurfaceRect(kwargs) }
                "save" -> PyBuiltin("save") { args, _ ->
                    val path = args.firstOrNull()?.toString() ?: "image.png"
                    target.saveToFile(resolveFile(interp.workspaceDir, path, interp.sandboxedExtensionMode))
                    null
                }
                "show" -> PyBuiltin("show") { args, kwargs ->
                    val title = (kwargs["title"] ?: args.firstOrNull())?.toString() ?: "PIL Image"
                    interp.pygameSession?.showStaticSurface(target.copySurface(), title, sourceLabel = "PIL Image")
                    null
                }
                "width" -> target.width.toLong()
                "height" -> target.height.toLong()
                "size" -> PyTuple(listOf(target.width.toLong(), target.height.toLong()))
                else -> throw PyInterpreterException("AttributeError: 'Surface' has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is PyRectData) {
            return when (attr) {
                "x" -> target.x.toDouble()
                "y" -> target.y.toDouble()
                "w", "width" -> target.w.toDouble()
                "h", "height" -> target.h.toDouble()
                "left" -> target.left.toDouble()
                "top" -> target.top.toDouble()
                "right" -> target.right.toDouble()
                "bottom" -> target.bottom.toDouble()
                "centerx" -> target.centerx.toDouble()
                "centery" -> target.centery.toDouble()
                "center" -> PyTuple(listOf(target.centerx.toDouble(), target.centery.toDouble()))
                "topleft" -> PyTuple(listOf(target.x.toDouble(), target.y.toDouble()))
                "topright" -> PyTuple(listOf(target.right.toDouble(), target.top.toDouble()))
                "bottomleft" -> PyTuple(listOf(target.left.toDouble(), target.bottom.toDouble()))
                "bottomright" -> PyTuple(listOf(target.right.toDouble(), target.bottom.toDouble()))
                "midtop" -> PyTuple(listOf(target.centerx.toDouble(), target.top.toDouble()))
                "midbottom" -> PyTuple(listOf(target.centerx.toDouble(), target.bottom.toDouble()))
                "midleft" -> PyTuple(listOf(target.left.toDouble(), target.centery.toDouble()))
                "midright" -> PyTuple(listOf(target.right.toDouble(), target.centery.toDouble()))
                "size" -> PyTuple(listOf(target.w.toDouble(), target.h.toDouble()))
                "copy" -> PyBuiltin("copy") { _, _ -> target.copyRect() }
                "colliderect" -> PyBuiltin("colliderect") { args, _ ->
                    val other = args.firstOrNull() as? PyRectData ?: return@PyBuiltin false
                    target.collidesWith(other)
                }
                "collidepoint" -> PyBuiltin("collidepoint") { args, _ ->
                    val pt = args.firstOrNull() as? List<*>
                    val px = if (pt != null) toDouble(pt.getOrNull(0)).toFloat() else toDouble(args.getOrNull(0)).toFloat()
                    val py = if (pt != null) toDouble(pt.getOrNull(1)).toFloat() else toDouble(args.getOrNull(1)).toFloat()
                    target.containsPoint(px, py)
                }
                "move" -> PyBuiltin("move") { args, _ ->
                    PyRectData(
                        target.x + toDouble(args.getOrNull(0)).toFloat(),
                        target.y + toDouble(args.getOrNull(1)).toFloat(),
                        target.w,
                        target.h
                    )
                }
                "move_ip" -> PyBuiltin("move_ip") { args, _ ->
                    target.x += toDouble(args.getOrNull(0)).toFloat()
                    target.y += toDouble(args.getOrNull(1)).toFloat()
                    null
                }
                "inflate" -> PyBuiltin("inflate") { args, _ ->
                    val dw = toDouble(args.getOrNull(0)).toFloat()
                    val dh = toDouble(args.getOrNull(1)).toFloat()
                    PyRectData(target.x - dw / 2f, target.y - dh / 2f, (target.w + dw).coerceAtLeast(0f), (target.h + dh).coerceAtLeast(0f))
                }
                "inflate_ip" -> PyBuiltin("inflate_ip") { args, _ ->
                    val dw = toDouble(args.getOrNull(0)).toFloat()
                    val dh = toDouble(args.getOrNull(1)).toFloat()
                    target.x -= dw / 2f
                    target.y -= dh / 2f
                    target.w = (target.w + dw).coerceAtLeast(0f)
                    target.h = (target.h + dh).coerceAtLeast(0f)
                    null
                }
                "clamp_ip" -> PyBuiltin("clamp_ip") { args, _ ->
                    val bounds = args.firstOrNull() as? PyRectData ?: return@PyBuiltin null
                    if (target.w <= bounds.w) {
                        target.x = target.x.coerceIn(bounds.x, bounds.x + bounds.w - target.w)
                    }
                    if (target.h <= bounds.h) {
                        target.y = target.y.coerceIn(bounds.y, bounds.y + bounds.h - target.h)
                    }
                    null
                }
                else -> throw PyInterpreterException("AttributeError: 'Rect' has no attribute '$attr'", line, "AttributeError")
            }
        }
        throw PyInterpreterException("AttributeError: '${pyTypeName(target)}' has no attribute '$attr'", line, "AttributeError")
    }

    private val FORMAT_SPEC_REGEX = Regex(
        """^(?:(.)?([<>^=]))?([+\- ])?(#)?(0)?(\d+)?([,_])?(?:\.(\d+))?([bcdeEfFgGnosxX%])?$"""
    )

    fun formatSpec(value: Any?, spec: String): String {
        if (spec.isEmpty()) return formatPyStr(value)
        val m = FORMAT_SPEC_REGEX.matchEntire(spec)
        if (m == null) {
            return formatPyStr(value)
        }
        val fillGroup = m.groupValues[1]
        val alignGroup = m.groupValues[2]
        val signGroup = m.groupValues[3]
        val altForm = m.groupValues[4].isNotEmpty()
        val zeroPad = m.groupValues[5].isNotEmpty()
        val widthRaw = m.groupValues[6]
        val width = if (widthRaw.isNotEmpty()) {
            val parsedLong = widthRaw.toLongOrNull() ?: Long.MAX_VALUE
            requireSafeWidth(parsedLong)
        } else null
        val grouping = m.groupValues[7]
        val precRaw = m.groupValues[8]
        val prec = if (precRaw.isNotEmpty()) {
            val parsedLong = precRaw.toLongOrNull() ?: Long.MAX_VALUE
            if (parsedLong > MAX_FORMAT_PRECISION.toLong()) {
                throw PyInterpreterException("MemoryError: format precision $parsedLong exceeds safety limit", 0, "MemoryError")
            }
            parsedLong.coerceAtLeast(0L).toInt()
        } else null
        val typeChar = m.groupValues[9]

        val isNumericInput = value is Number || value is Boolean
        val effectiveType = typeChar.ifEmpty {
            if (!isNumericInput) "s" else ""
        }

        var signStr = ""
        val rawBody: String = when {
            effectiveType == "s" || (!isNumericInput && effectiveType.isEmpty()) -> {
                val base = formatPyStr(value)
                if (prec != null && base.length > prec) base.substring(0, prec) else base
            }
            effectiveType == "%" -> {
                val p = prec ?: 6
                val d = toDouble(value) * 100.0
                val absD = abs(d)
                signStr = formatNumSign(d < 0 || (d == 0.0 && 1.0 / d == Double.NEGATIVE_INFINITY), signGroup)
                val formatted = String.format(Locale.US, "%.${p}f%%", absD)
                if (grouping == "," || grouping == "_") addGroupingToNumeric(formatted, grouping[0]) else formatted
            }
            effectiveType in listOf("f", "F") -> {
                val p = prec ?: 6
                val d = toDouble(value)
                val isNeg = d < 0 || (d == 0.0 && 1.0 / d == Double.NEGATIVE_INFINITY)
                signStr = formatNumSign(isNeg, signGroup)
                val formatted = when {
                    d.isNaN() -> if (effectiveType == "F") "NAN" else "nan"
                    d.isInfinite() -> if (effectiveType == "F") "INF" else "inf"
                    else -> String.format(Locale.US, "%.${p}f", abs(d))
                }
                if (grouping == "," || grouping == "_") addGroupingToNumeric(formatted, grouping[0]) else formatted
            }
            effectiveType in listOf("e", "E") -> {
                val p = prec ?: 6
                val d = toDouble(value)
                val isNeg = d < 0 || (d == 0.0 && 1.0 / d == Double.NEGATIVE_INFINITY)
                signStr = formatNumSign(isNeg, signGroup)
                val formatted = String.format(Locale.US, "%.${p}e", abs(d))
                if (effectiveType == "E") formatted.uppercase(Locale.US) else formatted
            }
            effectiveType in listOf("g", "G") -> {
                val p = (prec ?: 6).coerceAtLeast(1)
                val d = toDouble(value)
                val isNeg = d < 0 || (d == 0.0 && 1.0 / d == Double.NEGATIVE_INFINITY)
                signStr = formatNumSign(isNeg, signGroup)
                val formatted = formatPyDouble(abs(d))
                if (effectiveType == "G") formatted.uppercase(Locale.US) else formatted
            }
            effectiveType in listOf("d", "x", "X", "b", "o", "") -> {
                if (value is Double || value is Float) {
                    val d = toDouble(value)
                    val isNeg = d < 0 || (d == 0.0 && 1.0 / d == Double.NEGATIVE_INFINITY)
                    signStr = formatNumSign(isNeg, signGroup)
                    val formatted = formatPyDouble(abs(d))
                    if (grouping == "," || grouping == "_") addGroupingToNumeric(formatted, grouping[0]) else formatted
                } else {
                    val n = toLong(value)
                    val isNeg = n < 0L
                    signStr = formatNumSign(isNeg, signGroup)
                    val absN = if (n == Long.MIN_VALUE) n else abs(n)
                    val prefix = when {
                        !altForm -> ""
                        effectiveType == "x" -> "0x"
                        effectiveType == "X" -> "0X"
                        effectiveType == "b" -> "0b"
                        effectiveType == "o" -> "0o"
                        else -> ""
                    }
                    val digits = when (effectiveType) {
                        "x" -> absN.toString(16)
                        "X" -> absN.toString(16).uppercase(Locale.US)
                        "b" -> absN.toString(2)
                        "o" -> absN.toString(8)
                        else -> absN.toString(10)
                    }
                    val grouped = when {
                        (grouping == "," || grouping == "_") && effectiveType in listOf("d", "") ->
                            addGroupingToNumeric(digits, grouping[0], 3)
                        grouping == "_" && effectiveType in listOf("x", "X", "b", "o") ->
                            addGroupingToNumeric(digits, '_', 4)
                        else -> digits
                    }
                    prefix + grouped
                }
            }
            else -> formatPyStr(value)
        }

        val combined = signStr + rawBody
        if (width == null || combined.length >= width) return combined

        val align = when {
            alignGroup.isNotEmpty() -> alignGroup
            zeroPad -> "="
            isNumericInput && effectiveType != "s" -> ">"
            else -> "<"
        }
        val fillChar = when {
            fillGroup.isNotEmpty() -> fillGroup[0]
            zeroPad -> '0'
            else -> ' '
        }
        val pad = width - combined.length
        return when (align) {
            "<" -> combined + fillChar.toString().repeat(pad)
            ">" -> fillChar.toString().repeat(pad) + combined
            "^" -> {
                val left = pad / 2
                fillChar.toString().repeat(left) + combined + fillChar.toString().repeat(pad - left)
            }
            "=" -> signStr + fillChar.toString().repeat(pad) + rawBody
            else -> combined
        }
    }

    private fun formatNumSign(isNeg: Boolean, signFlag: String): String = when {
        isNeg -> "-"
        signFlag == "+" -> "+"
        signFlag == " " -> " "
        else -> ""
    }

    private fun addGroupingToNumeric(s: String, sep: Char = ',', groupSize: Int = 3): String {
        val dotIdx = s.indexOf('.')
        val pctIdx = s.indexOf('%')
        val intEnd = when {
            dotIdx != -1 -> dotIdx
            pctIdx != -1 -> pctIdx
            else -> s.length
        }
        val intPart = s.substring(0, intEnd)
        val tail = s.substring(intEnd)
        val sb = StringBuilder()
        for (i in intPart.indices) {
            if (i > 0 && (intPart.length - i) % groupSize == 0) sb.append(sep)
            sb.append(intPart[i])
        }
        return sb.toString() + tail
    }

    fun printfFormat(template: String, arg: Any?, line: Int): String {
        val sb = StringBuilder()
        var i = 0
        var argIdx = 0
        var usedMapping = false
        val argList: List<Any?>? = if (arg is PyTuple) arg.items else null
        val argMap: Map<*, *>? = arg as? Map<*, *>

        fun nextPosArg(): Any? {
            return if (argList != null) {
                if (argIdx >= argList.size) throw PyInterpreterException("TypeError: not enough arguments for format string", line, "TypeError")
                argList[argIdx++]
            } else {
                if (argIdx > 0) throw PyInterpreterException("TypeError: not enough arguments for format string", line, "TypeError")
                argIdx++
                arg
            }
        }

        while (i < template.length) {
            val ch = template[i]
            if (ch != '%') {
                sb.append(ch)
                i++
                continue
            }
            if (i + 1 < template.length && template[i + 1] == '%') {
                sb.append('%')
                i += 2
                continue
            }
            var j = i + 1
            var mapKey: String? = null
            if (j < template.length && template[j] == '(') {
                val close = template.indexOf(')', j + 1)
                if (close == -1) throw PyInterpreterException("ValueError: incomplete format key", line, "ValueError")
                mapKey = template.substring(j + 1, close)
                usedMapping = true
                j = close + 1
            }
            val flags = StringBuilder()
            while (j < template.length && template[j] in charArrayOf('#', '0', '-', ' ', '+')) {
                flags.append(template[j])
                j++
            }
            var widthVal: Int? = null
            if (j < template.length && template[j] == '*') {
                widthVal = toLong(nextPosArg()).toInt()
                j++
            } else {
                val wStart = j
                while (j < template.length && template[j].isDigit()) j++
                if (j > wStart) widthVal = template.substring(wStart, j).toInt()
            }
            var precVal: Int? = null
            if (j < template.length && template[j] == '.') {
                j++
                if (j < template.length && template[j] == '*') {
                    precVal = toLong(nextPosArg()).toInt()
                    j++
                } else {
                    val pStart = j
                    while (j < template.length && template[j].isDigit()) j++
                    precVal = if (j > pStart) template.substring(pStart, j).toInt() else 0
                }
            }
            if (j < template.length && template[j] in charArrayOf('h', 'l', 'L')) j++
            if (j >= template.length) throw PyInterpreterException("ValueError: incomplete format", line, "ValueError")
            val conv = template[j]
            i = j + 1

            val value = if (mapKey != null) {
                if (argMap == null) throw PyInterpreterException("TypeError: format requires a mapping", line, "TypeError")
                if (!argMap.containsKey(mapKey)) throw PyInterpreterException("KeyError: '$mapKey'", line, "KeyError")
                argMap[mapKey]
            } else {
                nextPosArg()
            }

            val leftAlign = '-' in flags || (widthVal != null && widthVal < 0)
            val effectiveWidth = widthVal?.let { kotlin.math.abs(it) }
            val zeroPad = '0' in flags && !leftAlign
            val altForm = '#' in flags
            val plusFlag = '+' in flags
            val spaceFlag = ' ' in flags

            val rawFormatted = when (conv) {
                's' -> formatPyStr(value).let { if (precVal != null && it.length > precVal) it.substring(0, precVal) else it }
                'r' -> formatPyRepr(value).let { if (precVal != null && it.length > precVal) it.substring(0, precVal) else it }
                'a' -> formatPyAscii(value).let { if (precVal != null && it.length > precVal) it.substring(0, precVal) else it }
                'c' -> when (value) {
                    is String -> if (value.length == 1) value else throw PyInterpreterException("TypeError: %c requires int or char", line, "TypeError")
                    is Number -> value.toInt().toChar().toString()
                    else -> throw PyInterpreterException("TypeError: %c requires int or char", line, "TypeError")
                }
                'd', 'i', 'u' -> {
                    val n = toLong(value)
                    val neg = n < 0L
                    val absDigits = abs(n).toString()
                    val minDigits = if (precVal != null) absDigits.padStart(precVal, '0') else absDigits
                    val sign = when {
                        neg -> "-"
                        plusFlag -> "+"
                        spaceFlag -> " "
                        else -> ""
                    }
                    sign + minDigits
                }
                'o', 'x', 'X' -> {
                    val n = toLong(value)
                    val neg = n < 0L
                    val absN = abs(n)
                    val base = if (conv == 'o') 8 else 16
                    var digits = absN.toString(base)
                    if (conv == 'X') digits = digits.uppercase(Locale.US)
                    if (precVal != null) digits = digits.padStart(precVal, '0')
                    val prefix = when {
                        !altForm -> ""
                        conv == 'o' -> if (digits.startsWith("0")) "" else "0o"
                        conv == 'x' -> if (n == 0L) "" else "0x"
                        conv == 'X' -> if (n == 0L) "" else "0X"
                        else -> ""
                    }
                    val sign = when {
                        neg -> "-"
                        plusFlag -> "+"
                        spaceFlag -> " "
                        else -> ""
                    }
                    sign + prefix + digits
                }
                'f', 'F', 'e', 'E', 'g', 'G' -> {
                    val p = precVal ?: 6
                    val d = toDouble(value)
                    val neg = d < 0 || (d == 0.0 && 1.0 / d == Double.NEGATIVE_INFINITY)
                    val sign = when {
                        neg -> "-"
                        plusFlag -> "+"
                        spaceFlag -> " "
                        else -> ""
                    }
                    val body = when {
                        d.isNaN() -> if (conv.isUpperCase()) "NAN" else "nan"
                        d.isInfinite() -> if (conv.isUpperCase()) "INF" else "inf"
                        conv in listOf('f', 'F') -> String.format(Locale.US, "%.${p}f", abs(d))
                        conv in listOf('e', 'E') -> String.format(Locale.US, "%.${p}e", abs(d)).let { if (conv == 'E') it.uppercase(Locale.US) else it }
                        else -> String.format(Locale.US, "%.${p}g", abs(d)).let { if (conv == 'G') it.uppercase(Locale.US) else it }
                    }
                    sign + body
                }
                else -> throw PyInterpreterException("ValueError: unsupported format character '$conv'", line, "ValueError")
            }

            if (effectiveWidth != null && rawFormatted.length < effectiveWidth) {
                val pad = effectiveWidth - rawFormatted.length
                if (leftAlign) {
                    sb.append(rawFormatted).append(" ".repeat(pad))
                } else if (zeroPad && conv in listOf('d', 'i', 'u', 'o', 'x', 'X', 'f', 'F', 'e', 'E', 'g', 'G')) {
                    val splitAt = when {
                        rawFormatted.startsWith("+0x", true) || rawFormatted.startsWith("-0x", true) || rawFormatted.startsWith(" 0x", true) -> 3
                        rawFormatted.startsWith("+0o") || rawFormatted.startsWith("-0o") || rawFormatted.startsWith(" 0o") -> 3
                        rawFormatted.startsWith("0x", true) || rawFormatted.startsWith("0o") -> 2
                        rawFormatted.startsWith("-") || rawFormatted.startsWith("+") || rawFormatted.startsWith(" ") -> 1
                        else -> 0
                    }
                    sb.append(rawFormatted.substring(0, splitAt)).append("0".repeat(pad)).append(rawFormatted.substring(splitAt))
                } else {
                    sb.append(" ".repeat(pad)).append(rawFormatted)
                }
            } else {
                sb.append(rawFormatted)
            }
        }
        if (!usedMapping && argList != null && argIdx < argList.size) {
            throw PyInterpreterException("TypeError: not all arguments converted during string formatting", line, "TypeError")
        }
        return sb.toString()
    }

    private fun pyStrFormat(template: String, args: List<Any?>, kwargs: Map<String, Any?>): String {
        val sb = StringBuilder()
        var i = 0
        var autoIdx = 0
        while (i < template.length) {
            val c = template[i]
            if (c == '{') {
                if (i + 1 < template.length && template[i + 1] == '{') {
                    sb.append('{'); i += 2; continue
                }
                val close = template.indexOf('}', i + 1)
                if (close == -1) {
                    sb.append(template.substring(i)); break
                }
                val fieldRaw = template.substring(i + 1, close)
                val colonIdx = fieldRaw.indexOf(':')
                val leftPart = if (colonIdx != -1) fieldRaw.substring(0, colonIdx) else fieldRaw
                val specPart = if (colonIdx != -1) fieldRaw.substring(colonIdx + 1) else null
                val bangIdx = leftPart.indexOf('!')
                val fieldKey = if (bangIdx != -1) leftPart.substring(0, bangIdx) else leftPart
                val conv = if (bangIdx != -1 && bangIdx + 1 < leftPart.length) leftPart[bangIdx + 1] else null

                val value: Any? = resolveFormatField(fieldKey, args, kwargs, { autoIdx++ })
                val converted: Any? = when (conv) {
                    'r' -> formatPyRepr(value)
                    's' -> formatPyStr(value)
                    'a' -> formatPyAscii(value)
                    else -> value
                }
                val formatted = if (specPart != null) formatSpec(converted, specPart) else {
                    if (converted is String && conv != null) converted else formatPyStr(converted)
                }
                sb.append(formatted)
                i = close + 1
            } else if (c == '}' && i + 1 < template.length && template[i + 1] == '}') {
                sb.append('}'); i += 2
            } else {
                sb.append(c); i++
            }
        }
        return sb.toString()
    }

    private fun parsePyInt(raw: String, base: Int?): Long {
        val s = raw.trim()
        if (s.isEmpty()) throw PyInterpreterException("ValueError: invalid literal for int(): '$raw'", 0, "ValueError")
        val neg = s.startsWith("-")
        val body = if (neg || s.startsWith("+")) s.substring(1) else s
        val clean = body.replace("_", "")
        if (base == null) {
            val signed = if (neg) "-$clean" else clean
            return signed.toLongOrNull()
                ?: throw PyInterpreterException("ValueError: invalid literal for int() with base 10: '$raw'", 0, "ValueError")
        }
        if (base != 0 && (base < 2 || base > 36)) {
            throw PyInterpreterException("ValueError: int() base must be >= 2 and <= 36, or 0", 0, "ValueError")
        }
        val (radix, digits) = when {
            (clean.startsWith("0x", true)) && (base == 0 || base == 16) -> 16 to clean.drop(2)
            (clean.startsWith("0b", true)) && (base == 0 || base == 2) -> 2 to clean.drop(2)
            (clean.startsWith("0o", true)) && (base == 0 || base == 8) -> 8 to clean.drop(2)
            else -> (if (base == 0) 10 else base) to clean
        }
        if (digits.isEmpty()) throw PyInterpreterException("ValueError: invalid literal for int(): '$raw'", 0, "ValueError")
        val signedDigits = if (neg) "-$digits" else digits
        return signedDigits.toLongOrNull(radix)
            ?: throw PyInterpreterException("ValueError: invalid literal for int() with base $radix: '$raw'", 0, "ValueError")
    }

    private fun parsePyFloat(raw: String): Double {
        val clean = raw.trim().replace("_", "")
        return when (clean.lowercase(Locale.US)) {
            "inf", "+inf", "infinity", "+infinity" -> Double.POSITIVE_INFINITY
            "-inf", "-infinity" -> Double.NEGATIVE_INFINITY
            "nan", "+nan", "-nan" -> Double.NaN
            else -> clean.toDoubleOrNull()
                ?: throw PyInterpreterException("ValueError: could not convert string to float: '$raw'", 0, "ValueError")
        }
    }

    private fun resolveFormatField(
        rawKey: String,
        args: List<Any?>,
        kwargs: Map<String, Any?>,
        nextAutoIdx: () -> Int
    ): Any? {
        if (rawKey.isEmpty()) return args.getOrNull(nextAutoIdx())
        val firstDelim = rawKey.indexOfFirst { it == '.' || it == '[' }
        val rootKey = if (firstDelim == -1) rawKey else rawKey.substring(0, firstDelim)
        var current: Any? = when {
            rootKey.isEmpty() -> args.getOrNull(nextAutoIdx())
            rootKey.toIntOrNull() != null -> args.getOrNull(rootKey.toInt())
            else -> kwargs[rootKey]
        }
        var p = if (firstDelim == -1) rawKey.length else firstDelim
        while (p < rawKey.length && current != null) {
            when (rawKey[p]) {
                '.' -> {
                    val start = p + 1
                    var end = start
                    while (end < rawKey.length && rawKey[end] != '.' && rawKey[end] != '[') end++
                    val attr = rawKey.substring(start, end)
                    current = when (current) {
                        is PyInstance -> current.fields[attr]
                        is Map<*, *> -> current[attr]
                        else -> null
                    }
                    p = end
                }
                '[' -> {
                    val close = rawKey.indexOf(']', p + 1)
                    if (close == -1) break
                    val idxKey = rawKey.substring(p + 1, close)
                    current = when (current) {
                        is Map<*, *> -> current[idxKey] ?: idxKey.toLongOrNull()?.let { current[it] }
                        is PyTuple -> idxKey.toIntOrNull()?.let { current.items.getOrNull(it) }
                        is List<*> -> idxKey.toIntOrNull()?.let { current.getOrNull(it) }
                        is String -> idxKey.toIntOrNull()?.let { current.getOrNull(it)?.toString() }
                        else -> null
                    }
                    p = close + 1
                }
                else -> p++
            }
        }
        return current
    }

    private fun toBigInteger(v: Any?): java.math.BigInteger = when (v) {
        is java.math.BigInteger -> v
        is Long -> java.math.BigInteger.valueOf(v)
        is Int -> java.math.BigInteger.valueOf(v.toLong())
        is Boolean -> if (v) java.math.BigInteger.ONE else java.math.BigInteger.ZERO
        else -> java.math.BigInteger.valueOf(toLong(v))
    }

    private fun narrowBigInt(bi: java.math.BigInteger): Any =
        if (bi >= java.math.BigInteger.valueOf(Long.MIN_VALUE) && bi <= java.math.BigInteger.valueOf(Long.MAX_VALUE)) {
            bi.toLong()
        } else {
            bi
        }

    fun intPowAny(base: java.math.BigInteger, exp: Long): Any {
        if (exp == 0L) return 1L
        if (exp < 0L) throw PyInterpreterException("ValueError: negative exponent in integer power", 0, "ValueError")
        if (base == java.math.BigInteger.ZERO) return 0L
        if (base == java.math.BigInteger.ONE) return 1L
        if (base == java.math.BigInteger.valueOf(-1L)) return if ((exp and 1L) == 0L) 1L else -1L
        val bitEstimate = base.abs().bitLength().toLong()
        if (exp > Int.MAX_VALUE.toLong() || (bitEstimate > 1L && exp > MAX_INT_POW_RESULT_BITS / bitEstimate)) {
            throw PyInterpreterException("OverflowError: integer exponentiation exceeds safety limit", 0, "OverflowError")
        }
        return narrowBigInt(base.pow(exp.toInt()))
    }

    fun intPowAny(base: Long, exp: Long): Any = intPowAny(java.math.BigInteger.valueOf(base), exp)

    fun intPow(base: Long, exp: Long): Long {
        if (exp == 0L) return 1L
        var b = base
        var e = exp
        var res = 1L
        while (e > 0L) {
            if ((e and 1L) == 1L) res *= b
            e = e shr 1
            if (e > 0L) b *= b
        }
        return res
    }

    private fun normalizeSliceBound(idx: Int, len: Int): Int {
        val adj = if (idx < 0) idx + len else idx
        return adj.coerceIn(0, len)
    }

    private fun pyTitle(s: String): String {
        val sb = StringBuilder(s.length)
        var capNext = true
        for (c in s) {
            if (c.isLetter()) {
                sb.append(if (capNext) c.uppercaseChar() else c.lowercaseChar())
                capNext = false
            } else {
                sb.append(c)
                capNext = true
            }
        }
        return sb.toString()
    }

    private fun pyReplace(s: String, old: String, newStr: String, count: Int): String {
        if (count == 0) return s
        if (old.isEmpty()) {
            val sb = StringBuilder()
            var rem = if (count < 0) Int.MAX_VALUE else count
            if (rem > 0) { sb.append(newStr); rem-- }
            for (c in s) {
                sb.append(c)
                if (rem > 0) { sb.append(newStr); rem-- }
            }
            return sb.toString()
        }
        if (count < 0) return s.replace(old, newStr)
        val sb = StringBuilder()
        var idx = 0
        var replaced = 0
        while (replaced < count) {
            val hit = s.indexOf(old, idx)
            if (hit == -1) break
            sb.append(s, idx, hit).append(newStr)
            idx = hit + old.length
            replaced++
        }
        sb.append(s, idx, s.length)
        return sb.toString()
    }

    private fun pySplit(s: String, sep: String?, maxSplit: Int): MutableList<Any?> {
        if (sep == null) {
            val out = mutableListOf<Any?>()
            var i = 0
            val n = s.length
            while (i < n && s[i].isWhitespace()) i++
            if (i >= n) return out
            var splits = 0
            while (i < n) {
                if (maxSplit >= 0 && splits >= maxSplit) {
                    out.add(s.substring(i))
                    break
                }
                val start = i
                while (i < n && !s[i].isWhitespace()) i++
                out.add(s.substring(start, i))
                splits++
                while (i < n && s[i].isWhitespace()) i++
            }
            return out
        }
        if (sep.isEmpty()) throw PyInterpreterException("ValueError: empty separator", 0, "ValueError")
        if (maxSplit == 0) return mutableListOf(s)
        val out = mutableListOf<Any?>()
        var idx = 0
        var splits = 0
        while (maxSplit < 0 || splits < maxSplit) {
            val hit = s.indexOf(sep, idx)
            if (hit == -1) break
            out.add(s.substring(idx, hit))
            idx = hit + sep.length
            splits++
        }
        out.add(s.substring(idx))
        return out
    }

    private fun pyRSplit(s: String, sep: String?, maxSplit: Int): MutableList<Any?> {
        if (maxSplit < 0) return pySplit(s, sep, -1)
        if (sep == null) {
            val all = pySplit(s, null, -1)
            if (maxSplit == 0) return s.trim().let { if (it.isEmpty()) mutableListOf() else mutableListOf(it) }
            if (all.size <= maxSplit + 1) return all
            val out = mutableListOf<Any?>()
            val tail = mutableListOf<String>()
            var pos = s.length
            while (pos > 0 && s[pos - 1].isWhitespace()) pos--
            var splits = 0
            while (pos > 0 && splits < maxSplit) {
                val end = pos
                while (pos > 0 && !s[pos - 1].isWhitespace()) pos--
                tail.add(0, s.substring(pos, end))
                splits++
                while (pos > 0 && s[pos - 1].isWhitespace()) pos--
            }
            if (pos > 0) {
                val trimmedHead = s.substring(0, pos).trimStart()
                if (trimmedHead.isNotEmpty()) out.add(trimmedHead)
            }
            out.addAll(tail)
            return out
        }
        if (sep.isEmpty()) throw PyInterpreterException("ValueError: empty separator", 0, "ValueError")
        val tail = mutableListOf<String>()
        var end = s.length
        var splits = 0
        while (splits < maxSplit) {
            val hit = s.lastIndexOf(sep, end - sep.length)
            if (hit == -1 || end < sep.length) break
            tail.add(0, s.substring(hit + sep.length, end))
            end = hit
            splits++
        }
        val out = mutableListOf<Any?>(s.substring(0, end))
        out.addAll(tail)
        return out
    }

    private fun pySplitLines(s: String, keepEnds: Boolean): MutableList<Any?> {
        val out = mutableListOf<Any?>()
        var i = 0
        var lineStart = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\r' || c == '\n') {
                val eolLen = if (c == '\r' && i + 1 < s.length && s[i + 1] == '\n') 2 else 1
                val endIdx = if (keepEnds) i + eolLen else i
                out.add(s.substring(lineStart, endIdx))
                i += eolLen
                lineStart = i
            } else {
                i++
            }
        }
        if (lineStart < s.length) {
            out.add(s.substring(lineStart))
        }
        return out
    }

    fun toJsonText(
        value: Any?,
        indent: Int?,
        sortKeys: Boolean = false,
        itemSep: String = ", ",
        keySep: String = ": ",
        depth: Int = 0,
        ensureAscii: Boolean = true,
        seen: java.util.IdentityHashMap<Any, Boolean> = java.util.IdentityHashMap()
    ): String {
        if (depth > MAX_JSON_DEPTH) {
            throw PyInterpreterException("ValueError: Maximum JSON serialization depth exceeded", 0, "ValueError")
        }
        val safeIndent = indent?.coerceIn(0, 64)
        return when (value) {
            null -> "null"
            is Boolean -> if (value) "true" else "false"
            is Long, is Int, is java.math.BigInteger -> value.toString()
            is Number -> formatPyDouble(value.toDouble())
            is String -> quoteJsonString(value, ensureAscii)
            is Map<*, *> -> {
                if (value.isEmpty()) return "{}"
                if (seen.put(value, true) != null) {
                    throw PyInterpreterException("ValueError: Circular reference detected", 0, "ValueError")
                }
                try {
                    val entries = if (sortKeys) value.entries.sortedBy { it.key.toString() } else value.entries.toList()
                    if (safeIndent != null) {
                        val pad = " ".repeat((depth + 1) * safeIndent)
                        val closePad = " ".repeat(depth * safeIndent)
                        val body = entries.joinToString(",\n") { (k, v) ->
                            "$pad${quoteJsonString(k.toString(), ensureAscii)}$keySep${toJsonText(v, safeIndent, sortKeys, itemSep, keySep, depth + 1, ensureAscii, seen)}"
                        }
                        "{\n$body\n$closePad}"
                    } else {
                        entries.joinToString(itemSep, prefix = "{", postfix = "}") { (k, v) ->
                            "${quoteJsonString(k.toString(), ensureAscii)}$keySep${toJsonText(v, null, sortKeys, itemSep, keySep, depth + 1, ensureAscii, seen)}"
                        }
                    }
                } finally {
                    seen.remove(value)
                }
            }
            is Iterable<*> -> {
                if (seen.put(value, true) != null) {
                    throw PyInterpreterException("ValueError: Circular reference detected", 0, "ValueError")
                }
                try {
                    val list = value.toList()
                    if (list.isEmpty()) return "[]"
                    if (safeIndent != null) {
                        val pad = " ".repeat((depth + 1) * safeIndent)
                        val closePad = " ".repeat(depth * safeIndent)
                        val body = list.joinToString(",\n") { item ->
                            "$pad${toJsonText(item, safeIndent, sortKeys, itemSep, keySep, depth + 1, ensureAscii, seen)}"
                        }
                        "[\n$body\n$closePad]"
                    } else {
                        list.joinToString(itemSep, prefix = "[", postfix = "]") { item ->
                            toJsonText(item, null, sortKeys, itemSep, keySep, depth + 1, ensureAscii, seen)
                        }
                    }
                } finally {
                    seen.remove(value)
                }
            }
            else -> quoteJsonString(formatPyStr(value), ensureAscii)
        }
    }

    private fun quoteJsonString(s: String, ensureAscii: Boolean = true): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> when {
                    c.code < 0x20 -> sb.append("\\u%04x".format(Locale.ROOT, c.code))
                    ensureAscii && c.code > 0x7F -> sb.append("\\u%04x".format(Locale.ROOT, c.code))
                    else -> sb.append(c)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    fun parseJsonText(raw: String): Any? {
        val len = raw.length
        var pos = 0

        fun skipWs() {
            while (pos < len && raw[pos] in charArrayOf(' ', '\t', '\r', '\n')) pos++
        }

        fun fail(msg: String): Nothing =
            throw PyInterpreterException("JSONDecodeError: $msg (char $pos)", 0, "ValueError")

        fun parseString(): String {
            if (pos >= len || raw[pos] != '"') fail("Expecting '\"'")
            pos++
            val sb = StringBuilder()
            while (pos < len) {
                val c = raw[pos++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (pos >= len) fail("Unterminated escape")
                        when (val esc = raw[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > len) fail("Invalid \\uXXXX escape")
                                val code = raw.substring(pos, pos + 4).toIntOrNull(16)
                                    ?: fail("Invalid \\uXXXX hex escape")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> fail("Invalid \\escape: '\\$esc'")
                        }
                    }
                    c.code < 0x20 -> fail("Invalid control character in JSON string")
                    else -> sb.append(c)
                }
            }
            fail("Unterminated string")
        }

        fun parseNumber(): Any {
            val start = pos
            if (pos < len && raw[pos] == '-') pos++
            if (pos >= len) fail("Expecting number")
            if (raw[pos] == '0') {
                pos++
            } else if (raw[pos] in '1'..'9') {
                while (pos < len && raw[pos] in '0'..'9') pos++
            } else {
                fail("Invalid number")
            }
            var isFloat = false
            if (pos < len && raw[pos] == '.') {
                isFloat = true
                pos++
                if (pos >= len || raw[pos] !in '0'..'9') fail("Invalid fraction in number")
                while (pos < len && raw[pos] in '0'..'9') pos++
            }
            if (pos < len && (raw[pos] == 'e' || raw[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < len && (raw[pos] == '+' || raw[pos] == '-')) pos++
                if (pos >= len || raw[pos] !in '0'..'9') fail("Invalid exponent in number")
                while (pos < len && raw[pos] in '0'..'9') pos++
            }
            val numStr = raw.substring(start, pos)
            return if (isFloat) {
                numStr.toDoubleOrNull() ?: fail("Invalid float '$numStr'")
            } else {
                numStr.toLongOrNull() ?: numStr.toDoubleOrNull() ?: fail("Invalid integer '$numStr'")
            }
        }

        fun parseValue(depth: Int = 0): Any? {
            if (depth > MAX_JSON_DEPTH) {
                fail("Maximum JSON nesting depth exceeded")
            }
            skipWs()
            if (pos >= len) fail("Expecting value")
            return when (raw[pos]) {
                'n' -> {
                    if (raw.startsWith("null", pos)) { pos += 4; null } else fail("Expecting 'null'")
                }
                't' -> {
                    if (raw.startsWith("true", pos)) { pos += 4; true } else fail("Expecting 'true'")
                }
                'f' -> {
                    if (raw.startsWith("false", pos)) { pos += 5; false } else fail("Expecting 'false'")
                }
                '"' -> parseString()
                '[' -> {
                    pos++
                    val list = mutableListOf<Any?>()
                    skipWs()
                    if (pos < len && raw[pos] == ']') { pos++; return list }
                    while (true) {
                        list.add(parseValue(depth + 1))
                        skipWs()
                        if (pos < len && raw[pos] == ',') { pos++; continue }
                        if (pos < len && raw[pos] == ']') { pos++; break }
                        fail("Expecting ',' or ']'")
                    }
                    list
                }
                '{' -> {
                    pos++
                    val map = linkedMapOf<Any?, Any?>()
                    skipWs()
                    if (pos < len && raw[pos] == '}') { pos++; return map }
                    while (true) {
                        skipWs()
                        val k = parseString()
                        skipWs()
                        if (pos >= len || raw[pos] != ':') fail("Expecting ':'")
                        pos++
                        map[k] = parseValue(depth + 1)
                        skipWs()
                        if (pos < len && raw[pos] == ',') { pos++; continue }
                        if (pos < len && raw[pos] == '}') { pos++; break }
                        fail("Expecting ',' or '}'")
                    }
                    map
                }
                '-', in '0'..'9' -> parseNumber()
                else -> fail("Unexpected character '${raw[pos]}'")
            }
        }

        val result = parseValue(0)
        skipWs()
        if (pos != len) fail("Extra data after JSON value")
        return result
    }

    fun parsePyComplex(raw: String): PyComplex {
        var s = raw.trim().replace(" ", "")
        if (s.startsWith("(") && s.endsWith(")") && s.length >= 2) {
            s = s.substring(1, s.length - 1).trim()
        }
        if (s.isEmpty()) throw PyInterpreterException("ValueError: complex() arg is a malformed string", 0, "ValueError")
        if (!s.endsWith("j", ignoreCase = true)) {
            val re = parsePyFloat(s)
            return PyComplex(re, 0.0)
        }
        val body = s.dropLast(1)
        if (body.isEmpty() || body == "+") return PyComplex(0.0, 1.0)
        if (body == "-") return PyComplex(0.0, -1.0)
        // Find split between real and imaginary parts (+/- not preceded by e/E at index > 0)
        var splitIdx = -1
        for (k in body.length - 1 downTo 1) {
            val c = body[k]
            if ((c == '+' || c == '-') && body[k - 1] !in listOf('e', 'E')) {
                splitIdx = k
                break
            }
        }
        return if (splitIdx == -1) {
            PyComplex(0.0, parsePyFloat(body))
        } else {
            val rePart = body.substring(0, splitIdx)
            val imPart = body.substring(splitIdx)
            val imVal = when (imPart) {
                "+" -> 1.0
                "-" -> -1.0
                else -> parsePyFloat(imPart)
            }
            PyComplex(parsePyFloat(rePart), imVal)
        }
    }

    fun isTruthy(v: Any?, interp: PythonInterpreter? = null): Boolean = when (v) {
        null -> false
        is Boolean -> v
        is Number -> v.toDouble() != 0.0
        is PyComplex -> v.real != 0.0 || v.imag != 0.0
        is String -> v.isNotEmpty()
        is PyBytes -> v.bytes.isNotEmpty()
        is PyByteArray -> v.bytes.isNotEmpty()
        is PyRange -> !v.isEmptyRange
        is PyNdArray -> v.size > 0
        is PyFrozenSet -> v.items.isNotEmpty()
        is PySet -> v.items.isNotEmpty()
        is Collection<*> -> v.isNotEmpty()
        is Map<*, *> -> v.isNotEmpty()
        is PyGenerator -> true
        is PyInstance -> {
            val bList = v.fields["_backing_list"] as? Collection<*>
            val bMap = v.fields["_backing_map"] as? Map<*, *>
            when {
                bList != null -> bList.isNotEmpty()
                bMap != null -> bMap.isNotEmpty()
                interp != null -> {
                    val instBool = v.fields["__bool__"]
                    val clsBool = interp.lookupClassMember(v.pyClass, "__bool__")
                    val boolRes: Any? = when {
                        instBool is PyFunction -> kotlinx.coroutines.runBlocking { interp.callCallable(PyBoundMethod(v, instBool), emptyList(), emptyMap(), 0) }
                        instBool is PyBuiltin -> kotlinx.coroutines.runBlocking { instBool.invoke(emptyList(), emptyMap()) }
                        clsBool is PyFunction -> kotlinx.coroutines.runBlocking { interp.callCallable(PyBoundMethod(v, clsBool), emptyList(), emptyMap(), 0) }
                        clsBool is PyBuiltin -> kotlinx.coroutines.runBlocking { clsBool.invoke(if (clsBool.isStatic) emptyList() else listOf(v), emptyMap()) }
                        else -> Unit
                    }
                    if (boolRes !== Unit) {
                        boolRes as? Boolean ?: throw PyInterpreterException(
                            "TypeError: __bool__ should return bool, returned ${pyTypeName(boolRes)}",
                            0,
                            "TypeError"
                        )
                    } else {
                        val instLen = v.fields["__len__"]
                        val clsLen = interp.lookupClassMember(v.pyClass, "__len__")
                        val lenRes: Any? = when {
                            instLen is PyFunction -> kotlinx.coroutines.runBlocking { interp.callCallable(PyBoundMethod(v, instLen), emptyList(), emptyMap(), 0) }
                            instLen is PyBuiltin -> kotlinx.coroutines.runBlocking { instLen.invoke(emptyList(), emptyMap()) }
                            clsLen is PyFunction -> kotlinx.coroutines.runBlocking { interp.callCallable(PyBoundMethod(v, clsLen), emptyList(), emptyMap(), 0) }
                            clsLen is PyBuiltin -> kotlinx.coroutines.runBlocking { clsLen.invoke(if (clsLen.isStatic) emptyList() else listOf(v), emptyMap()) }
                            else -> Unit
                        }
                        if (lenRes !== Unit) {
                            val lenVal = toLong(lenRes)
                            if (lenVal < 0L) throw PyInterpreterException("ValueError: __len__() should return >= 0", 0, "ValueError")
                            lenVal != 0L
                        } else {
                            true
                        }
                    }
                }
                else -> true
            }
        }
        else -> true
    }

    fun toIterable(v: Any?, line: Int, interp: PythonInterpreter? = null): Iterable<Any?> = when (v) {
        is PyGenerator -> v
        is PyFile -> v.readLines()
        is PyRange -> v
        is PyByteArray -> v
        is PyFrozenSet -> v
        is Iterable<*> -> v
        is String -> v.map { it.toString() }
        is PyBytes -> v.bytes.map { (it.toInt() and 0xFF).toLong() }
        is PyNdArray -> PythonNumpyModule.iterate(v)
        is Map<*, *> -> v.keys
        is PyInstance -> {
            val bList = v.fields["_backing_list"] as? Iterable<*>
            val bMap = v.fields["_backing_map"] as? Map<*, *>
            when {
                bList != null -> bList
                bMap != null -> bMap.keys
                else -> {
                    val instIter = v.fields["__iter__"]
                    val clsIter = interp?.lookupClassMember(v.pyClass, "__iter__")
                    when {
                        instIter is PyFunction && interp != null -> {
                            val res = kotlinx.coroutines.runBlocking {
                                interp.callCallable(PyBoundMethod(v, instIter), emptyList(), emptyMap(), line)
                            }
                            if (res === v) drainNextIterator(v, line, interp) else toIterable(res, line, interp)
                        }
                        instIter is PyBuiltin -> {
                            val res = kotlinx.coroutines.runBlocking { instIter.invoke(emptyList(), emptyMap()) }
                            if (res === v) drainNextIterator(v, line, interp) else toIterable(res, line, interp)
                        }
                        clsIter is PyFunction -> {
                            val res = kotlinx.coroutines.runBlocking {
                                interp.callCallable(PyBoundMethod(v, clsIter), emptyList(), emptyMap(), line)
                            }
                            if (res === v) drainNextIterator(v, line, interp) else toIterable(res, line, interp)
                        }
                        clsIter is PyBuiltin -> {
                            val res = kotlinx.coroutines.runBlocking {
                                clsIter.invoke(if (clsIter.isStatic) emptyList() else listOf(v), emptyMap())
                            }
                            if (res === v) drainNextIterator(v, line, interp) else toIterable(res, line, interp)
                        }
                        else -> throw PyInterpreterException("TypeError: '${pyTypeName(v)}' object is not iterable", line, "TypeError")
                    }
                }
            }
        }
        else -> throw PyInterpreterException("TypeError: '${pyTypeName(v)}' object is not iterable", line, "TypeError")
    }

    private fun drainNextIterator(v: PyInstance, line: Int, interp: PythonInterpreter?): Iterable<Any?> {
        val nextFn = v.fields["__next__"] ?: interp?.lookupClassMember(v.pyClass, "__next__")
        val items = mutableListOf<Any?>()
        if (nextFn is PyFunction && interp != null) {
            for (guard in 0 until 50_000) {
                try {
                    items.add(kotlinx.coroutines.runBlocking {
                        interp.callCallable(PyBoundMethod(v, nextFn), emptyList(), emptyMap(), line)
                    })
                } catch (e: PyInterpreterException) {
                    if (e.errorType == "StopIteration") break else throw e
                }
            }
        } else if (nextFn is PyBuiltin) {
            for (guard in 0 until 50_000) {
                try {
                    items.add(kotlinx.coroutines.runBlocking {
                        nextFn.invoke(if (nextFn.isStatic) emptyList() else listOf(v), emptyMap())
                    })
                } catch (e: PyInterpreterException) {
                    if (e.errorType == "StopIteration") break else throw e
                }
            }
        }
        return items
    }

    fun pyEquals(left: Any?, right: Any?, interp: PythonInterpreter? = null, depth: Int = 0): Boolean {
        if (depth > MAX_EQUALITY_DEPTH) {
            throw PyInterpreterException("RecursionError: maximum recursion depth exceeded in comparison", 0, "RecursionError")
        }
        if (left === right) return true
        if (left == null || right == null) return left == null && right == null
        if (left is PyInstance && interp != null) {
            val instEq = left.fields["__eq__"]
            val clsEq = interp.lookupClassMember(left.pyClass, "__eq__")
            when {
                instEq is PyFunction -> return isTruthy(kotlinx.coroutines.runBlocking { interp.callCallable(PyBoundMethod(left, instEq), listOf(right), emptyMap(), 0) })
                instEq is PyBuiltin -> return isTruthy(kotlinx.coroutines.runBlocking { instEq.invoke(listOf(right), emptyMap()) })
                clsEq is PyFunction -> return isTruthy(kotlinx.coroutines.runBlocking { interp.callCallable(PyBoundMethod(left, clsEq), listOf(right), emptyMap(), 0) })
                clsEq is PyBuiltin -> return isTruthy(kotlinx.coroutines.runBlocking { clsEq.invoke(if (clsEq.isStatic) listOf(right) else listOf(left, right), emptyMap()) })
            }
        }
        if (right is PyInstance && interp != null) {
            val instEq = right.fields["__eq__"]
            val clsEq = interp.lookupClassMember(right.pyClass, "__eq__")
            when {
                instEq is PyFunction -> return isTruthy(kotlinx.coroutines.runBlocking { interp.callCallable(PyBoundMethod(right, instEq), listOf(left), emptyMap(), 0) })
                instEq is PyBuiltin -> return isTruthy(kotlinx.coroutines.runBlocking { instEq.invoke(listOf(left), emptyMap()) })
                clsEq is PyFunction -> return isTruthy(kotlinx.coroutines.runBlocking { interp.callCallable(PyBoundMethod(right, clsEq), listOf(left), emptyMap(), 0) })
                clsEq is PyBuiltin -> return isTruthy(kotlinx.coroutines.runBlocking { clsEq.invoke(if (clsEq.isStatic) listOf(left) else listOf(right, left), emptyMap()) })
            }
        }
        if (left is PyComplex || right is PyComplex) {
            val lc = when (left) {
                is PyComplex -> left
                is Number -> PyComplex(left.toDouble(), 0.0)
                is Boolean -> PyComplex(if (left) 1.0 else 0.0, 0.0)
                else -> return false
            }
            val rc = when (right) {
                is PyComplex -> right
                is Number -> PyComplex(right.toDouble(), 0.0)
                is Boolean -> PyComplex(if (right) 1.0 else 0.0, 0.0)
                else -> return false
            }
            return lc.real == rc.real && lc.imag == rc.imag
        }
        if ((left is java.math.BigInteger || right is java.math.BigInteger) &&
            (left is Long || left is Int || left is Boolean || left is java.math.BigInteger) &&
            (right is Long || right is Int || right is Boolean || right is java.math.BigInteger)
        ) {
            return toBigInteger(left) == toBigInteger(right)
        }
        val ld = asNumericDouble(left)
        val rd = asNumericDouble(right)
        if (ld != null && rd != null) {
            if (ld.isNaN() || rd.isNaN()) return false
            if (left is Long && right is Long) return left == right
            if (left is Boolean && right is Boolean) return left == right
            return ld == rd
        }
        if ((left is PyBytes || left is PyByteArray) && (right is PyBytes || right is PyByteArray)) {
            val lb = if (left is PyBytes) left.bytes else (left as PyByteArray).toByteArray()
            val rb = if (right is PyBytes) right.bytes else (right as PyByteArray).toByteArray()
            return lb.contentEquals(rb)
        }
        if (left is List<*> && right is List<*> && (left is PyTuple) == (right is PyTuple)) {
            if (left.size != right.size) return false
            return left.indices.all { pyEquals(left[it], right[it], interp, depth + 1) }
        }
        val lSetItems = when (left) {
            is PySet -> left.items
            is PyFrozenSet -> left.items
            else -> null
        }
        val rSetItems = when (right) {
            is PySet -> right.items
            is PyFrozenSet -> right.items
            else -> null
        }
        if (lSetItems != null && rSetItems != null) {
            return lSetItems.size == rSetItems.size && lSetItems.all { item -> rSetItems.any { pyEquals(item, it, interp, depth + 1) } }
        }
        if (left is Map<*, *> && right is Map<*, *>) {
            if (left.size != right.size) return false
            return left.entries.all { (k, v) ->
                val matchEntry = right.entries.firstOrNull { pyEquals(k, it.key, interp, depth + 1) }
                matchEntry != null && pyEquals(v, matchEntry.value, interp, depth + 1)
            }
        }
        if (left is PyNdArray && right is PyNdArray) {
            return PythonNumpyModule.arraysEqual(left, right)
        }
        return left == right
    }

    private fun asNumericDouble(v: Any?): Double? = when (v) {
        is Boolean -> if (v) 1.0 else 0.0
        is Number -> v.toDouble()
        else -> null
    }

    fun containsValue(container: Any?, needle: Any?, interp: PythonInterpreter? = null): Boolean = when (container) {
        is PyRange -> when (needle) {
            is Long -> container.containsInt(needle)
            is Int -> container.containsInt(needle.toLong())
            is Boolean -> container.containsInt(if (needle) 1L else 0L)
            is Double -> needle.isFinite() && needle == kotlin.math.floor(needle) && container.containsInt(needle.toLong())
            else -> false
        }
        is Iterable<*> -> container.any { pyEquals(it, needle, interp) }
        is Map<*, *> -> container.keys.any { pyEquals(it, needle, interp) }
        is String -> container.contains(needle?.toString() ?: "")
        is PyBytes -> when (needle) {
            is Number -> needle.toLong() in 0..255 && container.bytes.contains((needle.toInt() and 0xFF).toByte())
            is PyBytes -> String(container.bytes, Charsets.ISO_8859_1).contains(String(needle.bytes, Charsets.ISO_8859_1))
            is PyByteArray -> String(container.bytes, Charsets.ISO_8859_1).contains(String(needle.toByteArray(), Charsets.ISO_8859_1))
            else -> false
        }
        is PyByteArray -> when (needle) {
            is Number -> needle.toLong() in 0..255 && container.bytes.contains((needle.toInt() and 0xFF).toByte())
            is PyBytes -> String(container.toByteArray(), Charsets.ISO_8859_1).contains(String(needle.bytes, Charsets.ISO_8859_1))
            is PyByteArray -> String(container.toByteArray(), Charsets.ISO_8859_1).contains(String(needle.toByteArray(), Charsets.ISO_8859_1))
            else -> false
        }
        is PyNdArray -> PythonNumpyModule.contains(container, needle)
        is PyInstance -> {
            val instContains = container.fields["__contains__"]
            val clsContains = interp?.lookupClassMember(container.pyClass, "__contains__")
            val customRes: Any? = when {
                interp != null && instContains is PyFunction -> kotlinx.coroutines.runBlocking {
                    interp.callCallable(PyBoundMethod(container, instContains), listOf(needle), emptyMap(), 0)
                }
                instContains is PyBuiltin -> kotlinx.coroutines.runBlocking { instContains.invoke(listOf(needle), emptyMap()) }
                interp != null && clsContains is PyFunction -> kotlinx.coroutines.runBlocking {
                    interp.callCallable(PyBoundMethod(container, clsContains), listOf(needle), emptyMap(), 0)
                }
                clsContains is PyBuiltin -> kotlinx.coroutines.runBlocking {
                    clsContains.invoke(if (clsContains.isStatic) listOf(needle) else listOf(container, needle), emptyMap())
                }
                else -> Unit
            }
            if (customRes !== Unit) {
                isTruthy(customRes, interp)
            } else {
                val bList = container.fields["_backing_list"] as? Iterable<*>
                val bMap = container.fields["_backing_map"] as? Map<*, *>
                when {
                    bList != null -> bList.any { pyEquals(it, needle, interp) }
                    bMap != null -> bMap.keys.any { pyEquals(it, needle, interp) }
                    interp != null && (container.fields.containsKey("__iter__") || interp.lookupClassMember(container.pyClass, "__iter__") != null) ->
                        toIterable(container, 0, interp).any { pyEquals(it, needle, interp) }
                    else -> false
                }
            }
        }
        else -> false
    }

    fun compareRelation(
        op: String,
        left: Any?,
        right: Any?,
        interp: PythonInterpreter? = null,
        line: Int = 0
    ): Boolean {
        if (left is PyInstance && interp != null) {
            val dunder = when (op) {
                "<" -> "__lt__"
                "<=" -> "__le__"
                ">" -> "__gt__"
                ">=" -> "__ge__"
                else -> ""
            }
            val instFn = left.fields[dunder]
            val clsFn = interp.lookupClassMember(left.pyClass, dunder)
            val res: Any? = when {
                instFn is PyFunction -> kotlinx.coroutines.runBlocking { interp.callCallable(PyBoundMethod(left, instFn), listOf(right), emptyMap(), line) }
                instFn is PyBuiltin -> kotlinx.coroutines.runBlocking { instFn.invoke(listOf(right), emptyMap()) }
                clsFn is PyFunction -> kotlinx.coroutines.runBlocking { interp.callCallable(PyBoundMethod(left, clsFn), listOf(right), emptyMap(), line) }
                clsFn is PyBuiltin -> kotlinx.coroutines.runBlocking { clsFn.invoke(if (clsFn.isStatic) listOf(right) else listOf(left, right), emptyMap()) }
                else -> Unit
            }
            if (res !== Unit) return isTruthy(res, interp)
        }
        if (right is PyInstance && interp != null) {
            val rdunder = when (op) {
                "<" -> "__gt__"
                "<=" -> "__ge__"
                ">" -> "__lt__"
                ">=" -> "__le__"
                else -> ""
            }
            val instFn = right.fields[rdunder]
            val clsFn = interp.lookupClassMember(right.pyClass, rdunder)
            val res: Any? = when {
                instFn is PyFunction -> kotlinx.coroutines.runBlocking { interp.callCallable(PyBoundMethod(right, instFn), listOf(left), emptyMap(), line) }
                instFn is PyBuiltin -> kotlinx.coroutines.runBlocking { instFn.invoke(listOf(left), emptyMap()) }
                clsFn is PyFunction -> kotlinx.coroutines.runBlocking { interp.callCallable(PyBoundMethod(right, clsFn), listOf(left), emptyMap(), line) }
                clsFn is PyBuiltin -> kotlinx.coroutines.runBlocking { clsFn.invoke(if (clsFn.isStatic) listOf(left) else listOf(right, left), emptyMap()) }
                else -> Unit
            }
            if (res !== Unit) return isTruthy(res, interp)
        }
        val lSet = when (left) {
            is PySet -> left.items
            is PyFrozenSet -> left.items
            else -> null
        }
        val rSet = when (right) {
            is PySet -> right.items
            is PyFrozenSet -> right.items
            else -> null
        }
        if (lSet != null && rSet != null) {
            return when (op) {
                "<=" -> lSet.all { a -> rSet.any { b -> pyEquals(a, b, interp) } }
                "<" -> lSet.size < rSet.size && lSet.all { a -> rSet.any { b -> pyEquals(a, b, interp) } }
                ">=" -> rSet.all { b -> lSet.any { a -> pyEquals(a, b, interp) } }
                ">" -> lSet.size > rSet.size && rSet.all { b -> lSet.any { a -> pyEquals(a, b, interp) } }
                else -> false
            }
        }
        val dl = asNumericDouble(left)
        val dr = asNumericDouble(right)
        if (dl != null && dr != null) {
            if (dl.isNaN() || dr.isNaN()) return false
        }
        val cmp = compareValues(left, right)
        return when (op) {
            "<" -> cmp < 0
            "<=" -> cmp <= 0
            ">" -> cmp > 0
            ">=" -> cmp >= 0
            else -> false
        }
    }

    private fun compareForSort(a: Any?, b: Any?, interp: PythonInterpreter, line: Int): Int {
        if (a is PyInstance || b is PyInstance) {
            return when {
                compareRelation("<", a, b, interp, line) -> -1
                compareRelation("<", b, a, interp, line) -> 1
                else -> 0
            }
        }
        return compareValues(a, b)
    }

    fun compareValues(a: Any?, b: Any?): Int {
        val da = asNumericDouble(a)
        val db = asNumericDouble(b)
        if (da != null && db != null) return da.compareTo(db)
        if (a is String && b is String) return a.compareTo(b)
        if ((a is PyBytes || a is PyByteArray) && (b is PyBytes || b is PyByteArray)) {
            val ab = if (a is PyBytes) a.bytes else (a as PyByteArray).toByteArray()
            val bb = if (b is PyBytes) b.bytes else (b as PyByteArray).toByteArray()
            val minLen = minOf(ab.size, bb.size)
            for (i in 0 until minLen) {
                val c = (ab[i].toInt() and 0xFF).compareTo(bb[i].toInt() and 0xFF)
                if (c != 0) return c
            }
            return ab.size.compareTo(bb.size)
        }
        if (a is List<*> && b is List<*> && (a is PyTuple) == (b is PyTuple)) {
            val minLen = minOf(a.size, b.size)
            for (i in 0 until minLen) {
                val c = compareValues(a[i], b[i])
                if (c != 0) return c
            }
            return a.size.compareTo(b.size)
        }
        throw PyInterpreterException(
            "TypeError: '<' not supported between instances of '${pyTypeName(a)}' and '${pyTypeName(b)}'",
            0,
            "TypeError"
        )
    }

    fun toDouble(v: Any?): Double = when {
        v is Number -> v.toDouble()
        v is String -> v.toDoubleOrNull() ?: 0.0
        v is Boolean -> if (v) 1.0 else 0.0
        v is PyInstance && v.fields["_is_int_enum"] == true -> toDouble(v.fields["value"])
        else -> 0.0
    }

    fun toLong(v: Any?): Long = when {
        v is Number -> v.toLong()
        v is String -> v.toLongOrNull() ?: 0L
        v is Boolean -> if (v) 1L else 0L
        v is PyInstance && v.fields["_is_int_enum"] == true -> toLong(v.fields["value"])
        else -> 0L
    }

    fun formatPyDouble(d: Double): String {
        if (d.isNaN()) return "nan"
        if (d == Double.POSITIVE_INFINITY) return "inf"
        if (d == Double.NEGATIVE_INFINITY) return "-inf"
        if (d == 0.0) return if (1.0 / d == Double.NEGATIVE_INFINITY) "-0.0" else "0.0"
        val absD = abs(d)
        if (absD >= 1e-4 && absD < 1e16) {
            val bd = BigDecimal(java.lang.Double.toString(d)).stripTrailingZeros().toPlainString()
            return if ('.' in bd) bd else "$bd.0"
        }
        val raw = java.lang.Double.toString(d)
        val eIdx = raw.indexOf('E')
        if (eIdx == -1) return raw
        val mant = raw.substring(0, eIdx).let { m -> if (m.endsWith(".0")) m.dropLast(2) else m }
        val expNum = raw.substring(eIdx + 1).toInt()
        val expSign = if (expNum >= 0) "+" else "-"
        val expDigits = abs(expNum).toString().padStart(2, '0')
        return "${mant}e$expSign$expDigits"
    }

    fun formatPyStr(
        v: Any?,
        seen: java.util.IdentityHashMap<Any, Boolean> = java.util.IdentityHashMap()
    ): String = when (v) {
        null -> "None"
        true -> "True"
        false -> "False"
        is Double -> formatPyDouble(v)
        is Float -> formatPyDouble(v.toDouble())
        is PyComplex -> v.toString()
        is PyRange -> v.toString()
        is PySlice -> "slice(${formatPyRepr(v.start, seen)}, ${formatPyRepr(v.stop, seen)}, ${formatPyRepr(v.step, seen)})"
        is PyEllipsis -> "Ellipsis"
        is PyGenerator -> v.toString()
        is PyBytes -> v.toString()
        is PyByteArray -> v.toString()
        is PyTuple -> {
            if (seen.put(v, true) != null) "(...)" else try {
                if (v.items.size == 1) "(${formatPyRepr(v.items[0], seen)},)" else "(${v.items.joinToString(", ") { formatPyRepr(it, seen) }})"
            } finally { seen.remove(v) }
        }
        is PySet -> {
            if (seen.put(v, true) != null) "set(...)" else try {
                if (v.items.isEmpty()) "set()" else "{${v.items.joinToString(", ") { formatPyRepr(it, seen) }}}"
            } finally { seen.remove(v) }
        }
        is PyFrozenSet -> {
            if (seen.put(v, true) != null) "frozenset(...)" else try {
                if (v.items.isEmpty()) "frozenset()" else "frozenset({${v.items.joinToString(", ") { formatPyRepr(it, seen) }}})"
            } finally { seen.remove(v) }
        }
        is List<*> -> {
            if (seen.put(v, true) != null) "[...]" else try {
                "[${v.joinToString(", ") { formatPyRepr(it, seen) }}]"
            } finally { seen.remove(v) }
        }
        is Map<*, *> -> {
            if (seen.put(v, true) != null) "{...}" else try {
                "{${v.entries.joinToString(", ") { "${formatPyRepr(it.key, seen)}: ${formatPyRepr(it.value, seen)}" }}}"
            } finally { seen.remove(v) }
        }
        is PyInstance -> {
            val pathStr = if (v.pyClass.name == "Path") (v.fields["_path_str"] ?: v.fields["_path"])?.toString() else null
            val instStr = v.fields["__str__"]
            val clsStr = v.pyClass.members["__str__"]
            val exArgs = v.fields["args"] as? PyTuple
            pathStr ?: when {
                instStr is PyBuiltin -> kotlinx.coroutines.runBlocking { instStr.invoke(emptyList(), emptyMap())?.toString() ?: "" }
                clsStr is PyBuiltin -> kotlinx.coroutines.runBlocking { clsStr.invoke(if (clsStr.isStatic) emptyList() else listOf(v), emptyMap())?.toString() ?: "" }
                exArgs != null -> when (exArgs.items.size) {
                    0 -> ""
                    1 -> formatPyStr(exArgs.items[0], seen)
                    else -> formatPyStr(exArgs, seen)
                }
                else -> "<${v.pyClass.name} object>"
            }
        }
        is PyExceptionValue -> v.message
        else -> v.toString()
    }

    fun formatPyRepr(
        v: Any?,
        seen: java.util.IdentityHashMap<Any, Boolean> = java.util.IdentityHashMap()
    ): String = when (v) {
        is String -> formatPyStringRepr(v)
        is PyExceptionValue -> "${v.typeName}(${if (v.message.isEmpty()) "" else formatPyRepr(v.message, seen)})"
        is PyInstance -> {
            val instRepr = v.fields["__repr__"]
            val clsRepr = v.pyClass.members["__repr__"]
            val exArgs = v.fields["args"] as? PyTuple
            when {
                instRepr is PyBuiltin -> kotlinx.coroutines.runBlocking { instRepr.invoke(emptyList(), emptyMap())?.toString() ?: "" }
                clsRepr is PyBuiltin -> kotlinx.coroutines.runBlocking { clsRepr.invoke(if (clsRepr.isStatic) emptyList() else listOf(v), emptyMap())?.toString() ?: "" }
                exArgs != null -> "${v.pyClass.name}(${exArgs.items.joinToString(", ") { formatPyRepr(it, seen) }})"
                else -> formatPyStr(v, seen)
            }
        }
        else -> formatPyStr(v, seen)
    }

    fun formatPyAscii(v: Any?, alreadyRepr: Boolean = false): String {
        val raw = if (alreadyRepr && v is String) v else formatPyRepr(v)
        val sb = StringBuilder(raw.length)
        for (c in raw) {
            val cp = c.code
            when {
                cp in 0x20..0x7E -> sb.append(c)
                cp <= 0xFF -> sb.append("\\x%02x".format(Locale.ROOT, cp))
                else -> sb.append("\\u%04x".format(Locale.ROOT, cp))
            }
        }
        return sb.toString()
    }

    private fun formatPyStringRepr(s: String): String {
        val hasSingle = '\'' in s
        val hasDouble = '"' in s
        val quote = if (hasSingle && !hasDouble) '"' else '\''
        val sb = StringBuilder(s.length + 2)
        sb.append(quote)
        for (c in s) {
            when {
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c == quote -> sb.append('\\').append(quote)
                c.code < 0x20 || c.code == 0x7F -> sb.append("\\x%02x".format(Locale.ROOT, c.code))
                else -> sb.append(c)
            }
        }
        sb.append(quote)
        return sb.toString()
    }

    fun pyTypeName(v: Any?): String = when (v) {
        null -> "NoneType"
        is Boolean -> "bool"
        is Long, is Int, is java.math.BigInteger -> "int"
        is Double, is Float -> "float"
        is PyComplex -> "complex"
        is String -> "str"
        is PyBytes -> "bytes"
        is PyByteArray -> "bytearray"
        is PyRange -> "range"
        is PyNdArray -> "numpy.ndarray"
        is PyEllipsis -> "ellipsis"
        is PySlice -> "slice"
        is PyExceptionValue -> v.typeName
        is PyTuple -> "tuple"
        is PySet -> "set"
        is PyFrozenSet -> "frozenset"
        is PyGenerator -> "generator"
        is List<*> -> "list"
        is Map<*, *> -> "dict"
        is PyFunction, is PyBoundMethod, is PyBoundClassMethod -> "function"
        is PyBuiltin -> "builtin_function_or_method"
        is PyBuiltinType, is PyClass -> "type"
        is PyInstance -> v.pyClass.name
        is PyModule -> "module"
        is PyFile -> "TextIOWrapper"
        is PySurfaceData -> "Surface"
        is PyRectData -> "Rect"
        else -> "object"
    }
}
