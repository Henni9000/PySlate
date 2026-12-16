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
            .build()
    }

    fun registerBuiltins(interp: PythonInterpreter, scope: PyScope) {
        scope.setLocal("print", PyBuiltin("print") { args, kwargs ->
            val sep = kwargs["sep"]?.let { formatPyStr(it) } ?: " "
            val end = kwargs["end"]?.let { formatPyStr(it) } ?: "\n"
            val text = args.joinToString(sep) { formatPyStr(it) }
            val rendered = if (end == "\n") text else "$text$end"
            interp.emitPrint(rendered, false)
            null
        })

        scope.setLocal("input", PyBuiltin("input") { args, _ ->
            val prompt = args.firstOrNull()?.let { formatPyStr(it) }
            if (!prompt.isNullOrEmpty()) {
                interp.emitPrint(prompt, false)
            }
            interp.consumeInputLine()
        })

        scope.setLocal("len", PyBuiltin("len") { args, _ ->
            when (val x = args.firstOrNull()) {
                is String -> x.length.toLong()
                is PyBytes -> x.bytes.size.toLong()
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
                        else -> PyGenerator(toIterable(x, 0, interp).toList())
                    }
                }
                else -> PyGenerator(toIterable(x, 0, interp).toList())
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

        scope.setLocal("range", PyBuiltin("range") { args, _ ->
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
            val list = mutableListOf<Long>()
            var cur = start
            while ((step > 0 && cur < stop) || (step < 0 && cur > stop)) {
                list.add(cur)
                cur += step
                if (list.size > 100_000) break
            }
            list
        })

        scope.setLocal("sum", PyBuiltin("sum") { args, _ ->
            val items = toIterable(args.firstOrNull(), 0)
            val startVal = args.getOrNull(1)
            var totalD = if (startVal is Double || startVal is Float) startVal.toDouble() else (startVal as? Number)?.toDouble() ?: 0.0
            var anyDouble = startVal is Double || startVal is Float
            var totalL = (startVal as? Number)?.toLong() ?: 0L
            for (it in items) {
                if (it is Double || it is Float) {
                    anyDouble = true
                    totalD += (it as Number).toDouble()
                } else if (it is Number) {
                    totalD += it.toDouble()
                    totalL += it.toLong()
                } else if (it is Boolean) {
                    val v = if (it) 1L else 0L
                    totalD += v
                    totalL += v
                }
            }
            if (anyDouble) totalD else totalL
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
                else -> 0L
            }
        })

        scope.setLocal("pow", PyBuiltin("pow") { args, _ ->
            val a = args.getOrNull(0)
            val b = args.getOrNull(1)
            val mod = args.getOrNull(2)
            if (mod != null && a is Number && b is Number && mod is Number) {
                val m = mod.toLong()
                if (m == 0L) throw PyInterpreterException("ValueError: pow() 3rd argument cannot be 0", 0, "ValueError")
                var base = Math.floorMod(a.toLong(), m)
                var expVal = b.toLong()
                var res = Math.floorMod(1L, m)
                while (expVal > 0) {
                    if ((expVal and 1L) == 1L) res = Math.floorMod(res * base, m)
                    base = Math.floorMod(base * base, m)
                    expVal = expVal shr 1
                }
                res
            } else if (a is Double || a is Float || b is Double || b is Float || toLong(b) < 0L) {
                toDouble(a).pow(toDouble(b))
            } else {
                intPow(toLong(a), toLong(b))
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

        scope.setLocal("round", PyBuiltin("round") { args, _ ->
            val rawNum = args.firstOrNull()
            val num = toDouble(rawNum)
            if (num.isNaN() || num.isInfinite()) {
                throw PyInterpreterException("ValueError: cannot round NaN or infinity", 0, "ValueError")
            }
            val digitsArg = args.getOrNull(1)
            if (args.size <= 1 || digitsArg == null) {
                BigDecimal.valueOf(num).setScale(0, RoundingMode.HALF_EVEN).toLong()
            } else {
                val digits = toLong(digitsArg).toInt()
                val rounded = BigDecimal.valueOf(num).setScale(digits, RoundingMode.HALF_EVEN).toDouble()
                if (rawNum is Long || rawNum is Int || rawNum is Boolean) rounded.toLong()
                else if (rounded == -0.0 && num >= 0.0) 0.0 else rounded
            }
        })

        scope.setLocal("enumerate", PyBuiltin("enumerate") { args, kwargs ->
            val start = (kwargs["start"] ?: args.getOrNull(1))?.let { toLong(it) } ?: 0L
            val items = toIterable(args.firstOrNull(), 0).toList()
            items.mapIndexed { idx, v -> PyTuple(listOf(start + idx, v)) }.toMutableList()
        })

        scope.setLocal("zip", PyBuiltin("zip") { args, _ ->
            val lists = args.map { toIterable(it, 0).toList() }
            val minLen = lists.minOfOrNull { it.size } ?: 0
            (0 until minLen).map { i -> PyTuple(lists.map { it[i] }) }.toMutableList()
        })

        scope.setLocal("map", PyBuiltin("map") { args, _ ->
            val fn = args.firstOrNull() ?: throw PyInterpreterException("TypeError: map() requires a callable", 0, "TypeError")
            val iterables = args.drop(1).map { toIterable(it, 0).toList() }
            val minLen = iterables.minOfOrNull { it.size } ?: 0
            val out = mutableListOf<Any?>()
            for (i in 0 until minLen) {
                interp.checkExecutionLimits(0)
                val callArgs = iterables.map { it[i] }
                out.add(interp.callCallable(fn, callArgs, emptyMap(), 0))
            }
            out
        })

        scope.setLocal("filter", PyBuiltin("filter") { args, _ ->
            val fn = args.firstOrNull()
            val items = toIterable(args.getOrNull(1), 0)
            val out = mutableListOf<Any?>()
            for (item in items) {
                interp.checkExecutionLimits(0)
                val keep = if (fn == null) isTruthy(item) else isTruthy(interp.callCallable(fn, listOf(item), emptyMap(), 0))
                if (keep) out.add(item)
            }
            out
        })

        scope.setLocal("reversed", PyBuiltin("reversed") { args, _ ->
            when (val x = args.firstOrNull()) {
                is String -> x.reversed().map { it.toString() }.toMutableList()
                else -> toIterable(x, 0).toList().reversed().toMutableList()
            }
        })

        scope.setLocal("sorted", PyBuiltin("sorted") { args, kwargs ->
            val reverse = isTruthy(kwargs["reverse"])
            val keyFn = kwargs["key"]
            val items = toIterable(args.firstOrNull(), 0).toList()
            val sortedList = if (keyFn != null) {
                val keyed = items.map { it to interp.callCallable(keyFn, listOf(it), emptyMap(), 0) }.toMutableList()
                keyed.sortWith { a, b ->
                    val cmp = compareValues(a.second, b.second)
                    if (reverse) -cmp else cmp
                }
                keyed.map { it.first }.toMutableList()
            } else {
                items.toMutableList().apply {
                    sortWith { a, b ->
                        val cmp = compareValues(a, b)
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
                else -> 0L
            }
        })

        scope.setLocal("float", PyBuiltinType("float") { args, _ ->
            when (val x = args.firstOrNull()) {
                null -> 0.0
                is Number -> x.toDouble()
                is Boolean -> if (x) 1.0 else 0.0
                is String -> parsePyFloat(x)
                else -> toDouble(x)
            }
        })

        scope.setLocal("str", PyBuiltinType("str") { args, _ ->
            if (args.isEmpty()) "" else interp.formatPyStrAsync(args[0], 0)
        })

        scope.setLocal("repr", PyBuiltin("repr") { args, _ ->
            formatPyRepr(args.firstOrNull())
        })

        scope.setLocal("ascii", PyBuiltin("ascii") { args, _ ->
            formatPyAscii(args.firstOrNull())
        })

        scope.setLocal("format", PyBuiltin("format") { args, _ ->
            val value = args.getOrNull(0)
            val spec = args.getOrNull(1)?.toString() ?: ""
            if (spec.isEmpty()) formatPyStr(value) else formatSpec(value, spec)
        })

        scope.setLocal("bool", PyBuiltinType("bool") { args, _ ->
            isTruthy(args.firstOrNull())
        })

        scope.setLocal("list", PyBuiltinType("list") { args, _ ->
            if (args.isEmpty()) mutableListOf<Any?>()
            else toIterable(args[0], 0).toMutableList()
        })

        scope.setLocal("tuple", PyBuiltinType("tuple") { args, _ ->
            if (args.isEmpty()) PyTuple(emptyList())
            else PyTuple(toIterable(args[0], 0).toList())
        })

        scope.setLocal("set", PyBuiltinType("set") { args, _ ->
            if (args.isEmpty()) PySet()
            else PySet(LinkedHashSet(toIterable(args[0], 0).toList()))
        })

        scope.setLocal("object", PyClass("object", emptyList(), linkedMapOf()))

        scope.setLocal("bytes", PyBuiltinType("bytes") { args, _ ->
            val arg = args.firstOrNull()
            when (arg) {
                is PyBytes -> arg
                is String -> PyBytes(arg.toByteArray(Charsets.UTF_8))
                is Iterable<*> -> PyBytes(arg.map { (toLong(it).toInt() and 0xFF).toByte() }.toByteArray())
                else -> PyBytes(ByteArray(0))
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
            toIterable(args.firstOrNull(), 0).any { isTruthy(it) }
        })

        scope.setLocal("all", PyBuiltin("all") { args, _ ->
            toIterable(args.firstOrNull(), 0).all { isTruthy(it) }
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
            val curCls = explicitCls ?: selfObj.pyClass
            val base = curCls.bases.firstOrNull()
                ?: PyClass("object", emptyList(), linkedMapOf())
            PySuper(base, selfObj)
        })

        scope.setLocal("__import__", PyBuiltin("__import__") { args, _ ->
            val modName = args.firstOrNull()?.toString()?.trim().orEmpty()
            if (modName.isEmpty()) {
                throw PyInterpreterException("ValueError: Empty module name", 0, "ValueError")
            }
            interp.loadModule(modName, 0)
        })

        scope.setLocal("eval", PyBuiltin("eval") { _, _ ->
            if (interp.sandboxedExtensionMode) {
                throw PyInterpreterException("PermissionError: eval() is disabled in sandbox mode", 0, "PermissionError")
            }
            throw PyInterpreterException("NotImplementedError: eval()", 0, "NotImplementedError")
        })

        scope.setLocal("exec", PyBuiltin("exec") { _, _ ->
            if (interp.sandboxedExtensionMode) {
                throw PyInterpreterException("PermissionError: exec() is disabled in sandbox mode", 0, "PermissionError")
            }
            throw PyInterpreterException("NotImplementedError: exec()", 0, "NotImplementedError")
        })

        val exceptionNames = listOf(
            "Exception", "BaseException", "ValueError", "TypeError", "KeyError",
            "IndexError", "LookupError", "RuntimeError", "ArithmeticError",
            "ZeroDivisionError", "OverflowError", "FloatingPointError", "AssertionError",
            "AttributeError", "OSError", "IOError", "FileNotFoundError", "PermissionError",
            "NameError", "ImportError", "ModuleNotFoundError", "StopIteration",
            "NotImplementedError", "TimeoutError", "RecursionError"
        )
        exceptionNames.forEach { exName ->
            scope.setLocal(exName, PyBuiltinType(exName) { args, _ ->
                PyExceptionValue(exName, args.joinToString(", ") { formatPyStr(it) })
            })
        }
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
        if (subCls is PyBuiltinType && targetType is PyBuiltinType) {
            return subCls.name == targetType.name || (subCls.name == "bool" && targetType.name == "int")
        }
        return false
    }

    private fun matchesType(obj: Any?, targetType: Any?): Boolean {
        if (targetType is PyClass) {
            if (targetType.name == "object") return true
            if (obj !is PyInstance) return false
            return isSubclassOf(obj.pyClass, targetType)
        }
        if (targetType is PyBuiltinType) {
            return when (targetType.name) {
                "int" -> obj is Long || obj is Int || obj is Boolean
                "float" -> obj is Double || obj is Float
                "str" -> obj is String
                "bytes" -> obj is PyBytes
                "bool" -> obj is Boolean
                "list" -> obj is MutableList<*>
                "tuple" -> obj is PyTuple
                "dict" -> obj is Map<*, *>
                "set" -> obj is PySet
                else -> obj is PyExceptionValue && obj.typeName == targetType.name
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
                    toIterable(args.firstOrNull(), 0).sumOf { toDouble(it) }
                }
            ))

            "json" -> PyModule("json", linkedMapOf(
                "dumps" to PyBuiltin("dumps") { args, kwargs ->
                    val indent = (kwargs["indent"] as? Number)?.toInt()
                    val sortKeys = isTruthy(kwargs["sort_keys"])
                    val sepTuple = kwargs["separators"] as? List<*>
                    val itemSep = sepTuple?.getOrNull(0)?.toString() ?: ", "
                    val keySep = sepTuple?.getOrNull(1)?.toString() ?: ": "
                    toJsonText(args.firstOrNull(), indent, sortKeys, itemSep, keySep)
                },
                "loads" to PyBuiltin("loads") { args, _ ->
                    parseJsonText(args.firstOrNull()?.toString() ?: "null")
                },
                "dump" to PyBuiltin("dump") { args, kwargs ->
                    val obj = args.getOrNull(0)
                    val fp = args.getOrNull(1)
                    val indent = (kwargs["indent"] as? Number)?.toInt()
                    val sortKeys = isTruthy(kwargs["sort_keys"])
                    val text = toJsonText(obj, indent, sortKeys)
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
            "re" -> createReModule()
            "string" -> PyModule("string", linkedMapOf(
                "ascii_lowercase" to "abcdefghijklmnopqrstuvwxyz",
                "ascii_uppercase" to "ABCDEFGHIJKLMNOPQRSTUVWXYZ",
                "ascii_letters" to "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ",
                "digits" to "0123456789",
                "hexdigits" to "0123456789abcdefABCDEF",
                "punctuation" to "!\"#\$%&'()*+,-./:;<=>?@[\\]^_`{|}~",
                "whitespace" to " \t\n\r"
            ))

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
                        else -> arg?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    }
                    Base64.getEncoder().encodeToString(raw)
                },
                "b64decode" to PyBuiltin("b64decode") { args, _ ->
                    val raw = when (val arg = args.firstOrNull()) {
                        is PyBytes -> arg.bytes
                        else -> arg?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    }
                    String(Base64.getDecoder().decode(raw), Charsets.UTF_8)
                },
                "urlsafe_b64encode" to PyBuiltin("urlsafe_b64encode") { args, _ ->
                    val raw = when (val arg = args.firstOrNull()) {
                        is PyBytes -> arg.bytes
                        else -> arg?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    }
                    Base64.getUrlEncoder().encodeToString(raw)
                },
                "urlsafe_b64decode" to PyBuiltin("urlsafe_b64decode") { args, _ ->
                    val raw = when (val arg = args.firstOrNull()) {
                        is PyBytes -> arg.bytes
                        else -> arg?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    }
                    String(Base64.getUrlDecoder().decode(raw), Charsets.UTF_8)
                }
            ))

            "sys" -> PyModule("sys", linkedMapOf(
                "version" to "3.x-subset (PySlate Kotlin Engine, Android)",
                "platform" to "android",
                "argv" to mutableListOf(workspaceDir?.let { File(it, "main.py").name } ?: "script.py"),
                "path" to mutableListOf(workspaceDir?.absolutePath ?: "."),
                "exit" to PyBuiltin("exit") { args, _ ->
                    val code = args.firstOrNull()?.toString() ?: "0"
                    throw InterruptedException("sys.exit($code)")
                }
            ))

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
                    val nums = toIterable(args.firstOrNull(), 0).map { toDouble(it) }
                    if (nums.isEmpty()) 0.0 else nums.sum() / nums.size
                },
                "median" to PyBuiltin("median") { args, _ ->
                    val nums = toIterable(args.firstOrNull(), 0).map { toDouble(it) }.sorted()
                    if (nums.isEmpty()) 0.0
                    else if (nums.size % 2 == 1) nums[nums.size / 2]
                    else (nums[nums.size / 2 - 1] + nums[nums.size / 2]) / 2.0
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
                        val url = args.firstOrNull()?.toString() ?: ""
                        val req = Request.Builder().url(url).build()
                        val body = httpClient.newCall(req).execute().use { it.body?.string() ?: "" }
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
                    "urlencode" to PyBuiltin("urlencode") { args, _ ->
                        val map = args.firstOrNull() as? Map<*, *> ?: emptyMap<Any?, Any?>()
                        map.entries.joinToString("&") { (k, v) ->
                            "${java.net.URLEncoder.encode(k.toString(), "UTF-8")}=${java.net.URLEncoder.encode(v.toString(), "UTF-8")}"
                        }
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
        val url = (args.firstOrNull() ?: kwargs["url"])?.toString()
            ?: throw PyInterpreterException("TypeError: URL required", 0, "TypeError")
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
            val text = resp.body?.string() ?: ""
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
        fun makeDatetimeInstance(cal: Calendar): PyInstance {
            val fields = linkedMapOf<String, Any?>(
                "year" to cal.get(Calendar.YEAR).toLong(),
                "month" to (cal.get(Calendar.MONTH) + 1).toLong(),
                "day" to cal.get(Calendar.DAY_OF_MONTH).toLong(),
                "hour" to cal.get(Calendar.HOUR_OF_DAY).toLong(),
                "minute" to cal.get(Calendar.MINUTE).toLong(),
                "second" to cal.get(Calendar.SECOND).toLong(),
                "isoformat" to PyBuiltin("isoformat") { _, _ ->
                    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(cal.time)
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
                    SimpleDateFormat(javaFmt, Locale.US).format(cal.time)
                },
                "__str__" to PyBuiltin("__str__") { _, _ ->
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(cal.time)
                }
            )
            return PyInstance(dtClass, fields)
        }
        dtClass.members["now"] = PyBuiltin("now", isStatic = true) { _, _ -> makeDatetimeInstance(Calendar.getInstance()) }
        dtClass.members["today"] = PyBuiltin("today", isStatic = true) { _, _ -> makeDatetimeInstance(Calendar.getInstance()) }
        dtClass.members["__call_override__"] = PyBuiltin("datetime") { args, _ ->
            val cal = Calendar.getInstance().apply {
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
        return PyModule("datetime", linkedMapOf(
            "datetime" to dtClass,
            "date" to PyModule("date", linkedMapOf(
                "today" to PyBuiltin("today") { _, _ ->
                    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                }
            ))
        ))
    }

    private fun createReModule(): PyModule {
        val matchCls = PyClass("Match", emptyList(), linkedMapOf())
        val patternCls = PyClass("Pattern", emptyList(), linkedMapOf())
        fun toMatchObj(m: MatchResult?): PyInstance? {
            if (m == null) return null
            return PyInstance(matchCls, linkedMapOf(
                "group" to PyBuiltin("group") { args, _ ->
                    val idx = args.firstOrNull()?.let { toLong(it).toInt() } ?: 0
                    m.groupValues.getOrNull(idx) ?: ""
                },
                "groups" to PyBuiltin("groups") { _, _ ->
                    PyTuple(m.groupValues.drop(1))
                },
                "start" to PyBuiltin("start") { _, _ -> m.range.first.toLong() },
                "end" to PyBuiltin("end") { _, _ -> (m.range.last + 1).toLong() },
                "span" to PyBuiltin("span") { _, _ -> PyTuple(listOf(m.range.first.toLong(), (m.range.last + 1).toLong())) }
            ))
        }
        fun buildRegex(pattern: String, flags: Long): Regex {
            val opts = mutableSetOf<RegexOption>()
            if ((flags and 2L) != 0L) opts.add(RegexOption.IGNORE_CASE)
            if ((flags and 8L) != 0L) opts.add(RegexOption.MULTILINE)
            if ((flags and 16L) != 0L) opts.add(RegexOption.DOT_MATCHES_ALL)
            return Regex(pattern, opts)
        }
        fun makePattern(pat: String, flags: Long): PyInstance {
            val regex = buildRegex(pat, flags)
            return PyInstance(patternCls, linkedMapOf(
                "pattern" to pat,
                "flags" to flags,
                "search" to PyBuiltin("search") { args, _ -> toMatchObj(regex.find(args[0].toString())) },
                "match" to PyBuiltin("match") { args, _ -> toMatchObj(regex.matchAt(args[0].toString(), 0)) },
                "fullmatch" to PyBuiltin("fullmatch") { args, _ -> toMatchObj(regex.matchEntire(args[0].toString())) },
                "findall" to PyBuiltin("findall") { args, _ ->
                    regex.findAll(args[0].toString()).map { m ->
                        if (m.groupValues.size > 1) {
                            if (m.groupValues.size == 2) m.groupValues[1] else PyTuple(m.groupValues.drop(1))
                        } else m.value
                    }.toMutableList()
                },
                "sub" to PyBuiltin("sub") { args, _ -> regex.replace(args[1].toString(), args[0].toString()) },
                "split" to PyBuiltin("split") { args, _ -> regex.split(args[0].toString()).toMutableList() }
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
                toMatchObj(buildRegex(pat, flags).find(text))
            },
            "match" to PyBuiltin("match") { args, kwargs ->
                val pat = args[0].toString()
                val text = args[1].toString()
                val flags = (kwargs["flags"] ?: args.getOrNull(2))?.let { toLong(it) } ?: 0L
                toMatchObj(buildRegex(pat, flags).matchAt(text, 0))
            },
            "fullmatch" to PyBuiltin("fullmatch") { args, kwargs ->
                val pat = args[0].toString()
                val text = args[1].toString()
                val flags = (kwargs["flags"] ?: args.getOrNull(2))?.let { toLong(it) } ?: 0L
                toMatchObj(buildRegex(pat, flags).matchEntire(text))
            },
            "findall" to PyBuiltin("findall") { args, kwargs ->
                val pat = args[0].toString()
                val text = args[1].toString()
                val flags = (kwargs["flags"] ?: args.getOrNull(2))?.let { toLong(it) } ?: 0L
                buildRegex(pat, flags).findAll(text).map { m ->
                    if (m.groupValues.size > 1) {
                        if (m.groupValues.size == 2) m.groupValues[1] else PyTuple(m.groupValues.drop(1))
                    } else m.value
                }.toMutableList()
            },
            "sub" to PyBuiltin("sub") { args, kwargs ->
                val pat = args[0].toString()
                val repl = args[1].toString()
                val text = args[2].toString()
                val flags = (kwargs["flags"] ?: args.getOrNull(3))?.let { toLong(it) } ?: 0L
                buildRegex(pat, flags).replace(text, repl)
            },
            "split" to PyBuiltin("split") { args, kwargs ->
                val pat = args[0].toString()
                val text = args[1].toString()
                val flags = (kwargs["flags"] ?: args.getOrNull(2))?.let { toLong(it) } ?: 0L
                buildRegex(pat, flags).split(text).toMutableList()
            }
        ))
    }

    private fun createCsvModule(): PyModule {
        val writerCls = PyClass("csv_writer", emptyList(), linkedMapOf())
        return PyModule("csv", linkedMapOf(
            "reader" to PyBuiltin("reader") { args, kwargs ->
                val src = args.firstOrNull()
                val delim = kwargs["delimiter"]?.toString()?.firstOrNull() ?: ','
                val lines = when (src) {
                    is PyFile -> src.readLines()
                    is Iterable<*> -> src.map { it?.toString() ?: "" }
                    else -> emptyList()
                }
                lines.map { line ->
                    line.trimEnd('\r', '\n').split(delim).toMutableList<Any?>()
                }.toMutableList()
            },
            "writer" to PyBuiltin("writer") { args, kwargs ->
                val targetFile = args.firstOrNull() as? PyFile
                val delim = kwargs["delimiter"]?.toString() ?: ","
                PyInstance(writerCls, linkedMapOf(
                    "writerow" to PyBuiltin("writerow") { rArgs, _ ->
                        val row = toIterable(rArgs.firstOrNull(), 0).joinToString(delim) { formatPyStr(it) }
                        targetFile?.writeText("$row\n")
                        null
                    },
                    "writerows" to PyBuiltin("writerows") { rArgs, _ ->
                        toIterable(rArgs.firstOrNull(), 0).forEach { rowObj ->
                            val row = toIterable(rowObj, 0).joinToString(delim) { formatPyStr(it) }
                            targetFile?.writeText("$row\n")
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
                "__str__" to PyBuiltin("__str__") { _, _ -> file.path }
            )
            fields["_lazy_parent"] = PyLazyProperty {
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
            return PyInstance(pathCls, fields)
        }
        pathCls.members["__call_override__"] = PyBuiltin("Path") { args, _ ->
            val joined = if (args.isEmpty()) "." else args.joinToString("/") { it.toString().trimEnd('/') }
            makePathInstance(joined)
        }
        return PyModule("pathlib", linkedMapOf("Path" to pathCls))
    }

    private fun hashInstance(alg: String, input: Any?): PyInstance {
        val bytes = when (input) {
            is PyBytes -> input.bytes
            else -> input?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
        }
        val digest = MessageDigest.getInstance(alg).digest(bytes)
        val hex = digest.joinToString("") { "%02x".format(it) }
        val cls = PyClass("Hash", emptyList(), linkedMapOf())
        return PyInstance(cls, linkedMapOf(
            "hexdigest" to PyBuiltin("hexdigest") { _, _ -> hex }
        ))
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
        }
        return canonicalTarget
    }

    fun getBuiltinMethod(target: Any?, attr: String, interp: PythonInterpreter, line: Int): Any? {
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
                "add" -> PyBuiltin("add") { args, _ -> target.items.add(args.firstOrNull()); null }
                "remove" -> PyBuiltin("remove") { args, _ ->
                    if (!target.items.remove(args.firstOrNull())) throw PyInterpreterException("KeyError", line, "KeyError")
                    null
                }
                "discard" -> PyBuiltin("discard") { args, _ -> target.items.remove(args.firstOrNull()); null }
                "clear" -> PyBuiltin("clear") { _, _ -> target.items.clear(); null }
                "union" -> PyBuiltin("union") { args, _ ->
                    val out = LinkedHashSet(target.items)
                    args.forEach { out.addAll(toIterable(it, line)) }
                    PySet(out)
                }
                "intersection" -> PyBuiltin("intersection") { args, _ ->
                    val other = toIterable(args.firstOrNull(), line).toSet()
                    PySet(LinkedHashSet(target.items.filter { it in other }))
                }
                "difference" -> PyBuiltin("difference") { args, _ ->
                    val other = toIterable(args.firstOrNull(), line).toSet()
                    PySet(LinkedHashSet(target.items.filterNot { it in other }))
                }
                "copy" -> PyBuiltin("copy") { _, _ -> PySet(LinkedHashSet(target.items)) }
                else -> throw PyInterpreterException("AttributeError: 'set' has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is MutableList<*>) {
            @Suppress("UNCHECKED_CAST")
            val mut = target as MutableList<Any?>
            return when (attr) {
                "append" -> PyBuiltin("append") { args, _ -> mut.add(args.firstOrNull()); null }
                "extend" -> PyBuiltin("extend") { args, _ -> mut.addAll(toIterable(args.firstOrNull(), line)); null }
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
                            val cmp = compareValues(a.second, b.second)
                            if (reverse) -cmp else cmp
                        }
                        mut.clear()
                        mut.addAll(keyed.map { it.first })
                    } else {
                        mut.sortWith { a, b ->
                            val cmp = compareValues(a, b)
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
                "update" -> PyBuiltin("update") { args, kwargs ->
                    (args.firstOrNull() as? Map<*, *>)?.forEach { (k, v) -> map[k] = v }
                    kwargs.forEach { (k, v) -> map[k] = v }
                    null
                }
                "setdefault" -> PyBuiltin("setdefault") { args, _ ->
                    val k = args.firstOrNull()
                    if (!map.containsKey(k)) map[k] = args.getOrNull(1)
                    map[k]
                }
                "clear" -> PyBuiltin("clear") { _, _ -> map.clear(); null }
                "copy" -> PyBuiltin("copy") { _, _ -> LinkedHashMap(map) }
                else -> throw PyInterpreterException("AttributeError: 'dict' has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is String) {
            return when (attr) {
                "upper" -> PyBuiltin("upper") { _, _ -> target.uppercase() }
                "lower" -> PyBuiltin("lower") { _, _ -> target.lowercase() }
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
                    toIterable(args.firstOrNull(), line).joinToString(target) { formatPyStr(it) }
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
                    if (p is PyTuple) p.items.any { target.startsWith(it.toString()) } else target.startsWith(p.toString())
                }
                "endswith" -> PyBuiltin("endswith") { args, _ ->
                    val p = args[0]
                    if (p is PyTuple) p.items.any { target.endsWith(it.toString()) } else target.endsWith(p.toString())
                }
                "isdigit" -> PyBuiltin("isdigit") { _, _ -> target.isNotEmpty() && target.all { it.isDigit() } }
                "isalpha" -> PyBuiltin("isalpha") { _, _ -> target.isNotEmpty() && target.all { it.isLetter() } }
                "isalnum" -> PyBuiltin("isalnum") { _, _ -> target.isNotEmpty() && target.all { it.isLetterOrDigit() } }
                "isspace" -> PyBuiltin("isspace") { _, _ -> target.isNotEmpty() && target.all { it.isWhitespace() } }
                "islower" -> PyBuiltin("islower") { _, _ -> target.any { it.isLetter() } && target.none { it.isUpperCase() } }
                "isupper" -> PyBuiltin("isupper") { _, _ -> target.any { it.isLetter() } && target.none { it.isLowerCase() } }
                "zfill" -> PyBuiltin("zfill") { args, _ ->
                    val w = toLong(args[0]).toInt()
                    if (target.length >= w) target
                    else if (target.startsWith("+") || target.startsWith("-")) {
                        target[0] + target.substring(1).padStart(w - 1, '0')
                    } else target.padStart(w, '0')
                }
                "center" -> PyBuiltin("center") { args, _ ->
                    val w = toLong(args[0]).toInt()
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
                    val w = toLong(args[0]).toInt()
                    val fill = args.getOrNull(1)?.toString()?.firstOrNull() ?: ' '
                    target.padEnd(w, fill)
                }
                "rjust" -> PyBuiltin("rjust") { args, _ ->
                    val w = toLong(args[0]).toInt()
                    val fill = args.getOrNull(1)?.toString()?.firstOrNull() ?: ' '
                    target.padStart(w, fill)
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
                "encode" -> PyBuiltin("encode") { _, _ -> target }
                "decode" -> PyBuiltin("decode") { _, _ -> target }
                "format" -> PyBuiltin("format") { args, kwargs -> pyStrFormat(target, args, kwargs) }
                else -> throw PyInterpreterException("AttributeError: 'str' has no attribute '$attr'", line, "AttributeError")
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
        val width = m.groupValues[6].toIntOrNull()
        val grouping = m.groupValues[7]
        val prec = m.groupValues[8].toIntOrNull()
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
                if (grouping == ",") addGroupingToNumeric(formatted) else formatted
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
                if (grouping == ",") addGroupingToNumeric(formatted) else formatted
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
                    if (grouping == ",") addGroupingToNumeric(formatted) else formatted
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
                    val grouped = if (grouping == "," && effectiveType in listOf("d", "")) addGroupingToNumeric(digits) else digits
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

    private fun addGroupingToNumeric(s: String): String {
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
            if (i > 0 && (intPart.length - i) % 3 == 0) sb.append(',')
            sb.append(intPart[i])
        }
        return sb.toString() + tail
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

                val value: Any? = when {
                    fieldKey.isEmpty() -> args.getOrNull(autoIdx++)
                    fieldKey.toIntOrNull() != null -> args.getOrNull(fieldKey.toInt())
                    else -> kwargs[fieldKey]
                }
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
        depth: Int = 0
    ): String {
        return when (value) {
            null -> "null"
            is Boolean -> if (value) "true" else "false"
            is Long, is Int -> value.toString()
            is Number -> formatPyDouble(value.toDouble())
            is String -> quoteJsonString(value)
            is Map<*, *> -> {
                if (value.isEmpty()) return "{}"
                val entries = if (sortKeys) value.entries.sortedBy { it.key.toString() } else value.entries.toList()
                if (indent != null) {
                    val pad = " ".repeat((depth + 1) * indent)
                    val closePad = " ".repeat(depth * indent)
                    val body = entries.joinToString(",\n") { (k, v) ->
                        "$pad${quoteJsonString(k.toString())}$keySep${toJsonText(v, indent, sortKeys, itemSep, keySep, depth + 1)}"
                    }
                    "{\n$body\n$closePad}"
                } else {
                    entries.joinToString(itemSep, prefix = "{", postfix = "}") { (k, v) ->
                        "${quoteJsonString(k.toString())}$keySep${toJsonText(v, null, sortKeys, itemSep, keySep, depth + 1)}"
                    }
                }
            }
            is Iterable<*> -> {
                val list = value.toList()
                if (list.isEmpty()) return "[]"
                if (indent != null) {
                    val pad = " ".repeat((depth + 1) * indent)
                    val closePad = " ".repeat(depth * indent)
                    val body = list.joinToString(",\n") { item ->
                        "$pad${toJsonText(item, indent, sortKeys, itemSep, keySep, depth + 1)}"
                    }
                    "[\n$body\n$closePad]"
                } else {
                    list.joinToString(itemSep, prefix = "[", postfix = "]") { item ->
                        toJsonText(item, null, sortKeys, itemSep, keySep, depth + 1)
                    }
                }
            }
            else -> quoteJsonString(formatPyStr(value))
        }
    }

    private fun quoteJsonString(s: String): String {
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
                else -> if (c.code < 0x20) sb.append("\\u%04x".format(c.code)) else sb.append(c)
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

        fun parseValue(): Any? {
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
                        list.add(parseValue())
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
                        map[k] = parseValue()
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

        val result = parseValue()
        skipWs()
        if (pos != len) fail("Extra data after JSON value")
        return result
    }

    fun isTruthy(v: Any?): Boolean = when (v) {
        null -> false
        is Boolean -> v
        is Number -> v.toDouble() != 0.0
        is String -> v.isNotEmpty()
        is PyBytes -> v.bytes.isNotEmpty()
        is PyNdArray -> v.size > 0
        is Collection<*> -> v.isNotEmpty()
        is Map<*, *> -> v.isNotEmpty()
        is PyGenerator -> true
        is PySet -> v.items.isNotEmpty()
        is PyInstance -> {
            val bList = v.fields["_backing_list"] as? Collection<*>
            val bMap = v.fields["_backing_map"] as? Map<*, *>
            when {
                bList != null -> bList.isNotEmpty()
                bMap != null -> bMap.isNotEmpty()
                else -> true
            }
        }
        else -> true
    }

    fun toIterable(v: Any?, line: Int, interp: PythonInterpreter? = null): Iterable<Any?> = when (v) {
        is PyGenerator -> v
        is PyFile -> v.readLines()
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

    fun pyEquals(left: Any?, right: Any?, interp: PythonInterpreter? = null): Boolean {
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
        val ld = asNumericDouble(left)
        val rd = asNumericDouble(right)
        if (ld != null && rd != null) {
            if (ld.isNaN() || rd.isNaN()) return false
            if (left is Long && right is Long) return left == right
            if (left is Boolean && right is Boolean) return left == right
            return ld == rd
        }
        if (left is List<*> && right is List<*> && (left is PyTuple) == (right is PyTuple)) {
            if (left.size != right.size) return false
            return left.indices.all { pyEquals(left[it], right[it], interp) }
        }
        if (left is PySet && right is PySet) {
            return left.items.size == right.items.size && left.items.all { item -> right.items.any { pyEquals(item, it, interp) } }
        }
        if (left is Map<*, *> && right is Map<*, *>) {
            if (left.size != right.size) return false
            return left.entries.all { (k, v) ->
                val matchEntry = right.entries.firstOrNull { pyEquals(k, it.key, interp) }
                matchEntry != null && pyEquals(v, matchEntry.value, interp)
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

    fun containsValue(container: Any?, needle: Any?): Boolean = when (container) {
        is Iterable<*> -> container.any { pyEquals(it, needle) }
        is Map<*, *> -> container.keys.any { pyEquals(it, needle) }
        is String -> container.contains(needle?.toString() ?: "")
        is PyBytes -> when (needle) {
            is Number -> needle.toLong() in 0..255 && container.bytes.contains((needle.toInt() and 0xFF).toByte())
            is PyBytes -> String(container.bytes, Charsets.ISO_8859_1).contains(String(needle.bytes, Charsets.ISO_8859_1))
            else -> false
        }
        is PyNdArray -> PythonNumpyModule.contains(container, needle)
        is PyInstance -> {
            val bList = container.fields["_backing_list"] as? Iterable<*>
            val bMap = container.fields["_backing_map"] as? Map<*, *>
            when {
                bList != null -> bList.any { pyEquals(it, needle) }
                bMap != null -> bMap.keys.any { pyEquals(it, needle) }
                else -> false
            }
        }
        else -> false
    }

    fun compareValues(a: Any?, b: Any?): Int {
        val da = asNumericDouble(a)
        val db = asNumericDouble(b)
        if (da != null && db != null) return da.compareTo(db)
        if (a is List<*> && b is List<*> && (a is PyTuple) == (b is PyTuple)) {
            val minLen = minOf(a.size, b.size)
            for (i in 0 until minLen) {
                val c = compareValues(a[i], b[i])
                if (c != 0) return c
            }
            return a.size.compareTo(b.size)
        }
        return formatPyStr(a).compareTo(formatPyStr(b))
    }

    fun toDouble(v: Any?): Double = when (v) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull() ?: 0.0
        is Boolean -> if (v) 1.0 else 0.0
        else -> 0.0
    }

    fun toLong(v: Any?): Long = when (v) {
        is Number -> v.toLong()
        is String -> v.toLongOrNull() ?: 0L
        is Boolean -> if (v) 1L else 0L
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

    fun formatPyStr(v: Any?): String = when (v) {
        null -> "None"
        true -> "True"
        false -> "False"
        is Double -> formatPyDouble(v)
        is Float -> formatPyDouble(v.toDouble())
        is PyGenerator -> v.toString()
        is PyTuple -> if (v.items.size == 1) "(${formatPyRepr(v.items[0])},)" else "(${v.items.joinToString(", ") { formatPyRepr(it) }})"
        is PySet -> if (v.items.isEmpty()) "set()" else "{${v.items.joinToString(", ") { formatPyRepr(it) }}}"
        is List<*> -> "[${v.joinToString(", ") { formatPyRepr(it) }}]"
        is Map<*, *> -> "{${v.entries.joinToString(", ") { "${formatPyRepr(it.key)}: ${formatPyRepr(it.value)}" }}}"
        is PyInstance -> {
            val pathStr = if (v.pyClass.name == "Path") (v.fields["_path_str"] ?: v.fields["_path"])?.toString() else null
            val instStr = v.fields["__str__"]
            val clsStr = v.pyClass.members["__str__"]
            pathStr ?: when {
                instStr is PyBuiltin -> kotlinx.coroutines.runBlocking { instStr.invoke(emptyList(), emptyMap())?.toString() ?: "" }
                clsStr is PyBuiltin -> kotlinx.coroutines.runBlocking { clsStr.invoke(if (clsStr.isStatic) emptyList() else listOf(v), emptyMap())?.toString() ?: "" }
                else -> "<${v.pyClass.name} object>"
            }
        }
        is PyExceptionValue -> v.message
        else -> v.toString()
    }

    fun formatPyRepr(v: Any?): String = when (v) {
        is String -> formatPyStringRepr(v)
        is PyExceptionValue -> "${v.typeName}(${if (v.message.isEmpty()) "" else formatPyRepr(v.message)})"
        else -> formatPyStr(v)
    }

    fun formatPyAscii(v: Any?): String {
        val raw = formatPyRepr(v)
        val sb = StringBuilder(raw.length)
        for (c in raw) {
            val cp = c.code
            when {
                cp in 0x20..0x7E -> sb.append(c)
                cp <= 0xFF -> sb.append("\\x%02x".format(cp))
                else -> sb.append("\\u%04x".format(cp))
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
                c.code < 0x20 || c.code == 0x7F -> sb.append("\\x%02x".format(c.code))
                else -> sb.append(c)
            }
        }
        sb.append(quote)
        return sb.toString()
    }

    fun pyTypeName(v: Any?): String = when (v) {
        null -> "NoneType"
        is Boolean -> "bool"
        is Long, is Int -> "int"
        is Double, is Float -> "float"
        is String -> "str"
        is PyBytes -> "bytes"
        is PyNdArray -> "numpy.ndarray"
        is PyEllipsis -> "ellipsis"
        is PySlice -> "slice"
        is PyExceptionValue -> v.typeName
        is PyTuple -> "tuple"
        is PySet -> "set"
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
