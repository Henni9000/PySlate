package de.henni9000.runtime

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
            if (items.isEmpty()) throw PyInterpreterException("ValueError: min() arg is an empty sequence", 0, "ValueError")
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
            if (items.isEmpty()) throw PyInterpreterException("ValueError: max() arg is an empty sequence", 0, "ValueError")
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
                var base = Math.floorMod(a.toLong(), m)
                var expVal = b.toLong()
                var res = 1L
                while (expVal > 0) {
                    if ((expVal and 1L) == 1L) res = Math.floorMod(res * base, m)
                    base = Math.floorMod(base * base, m)
                    expVal = expVal shr 1
                }
                res
            } else if (a is Double || a is Float || b is Double || b is Float || (b is Number && b.toLong() < 0)) {
                toDouble(a).pow(toDouble(b))
            } else {
                toDouble(a).pow(toDouble(b)).toLong()
            }
        })

        scope.setLocal("divmod", PyBuiltin("divmod") { args, _ ->
            val a = args.getOrNull(0)
            val b = args.getOrNull(1)
            if (a is Double || b is Double) {
                val da = toDouble(a)
                val db = toDouble(b)
                if (db == 0.0) throw PyInterpreterException("ZeroDivisionError: float divmod()", 0, "ZeroDivisionError")
                val q = floor(da / db)
                PyTuple(listOf(q, da - q * db))
            } else {
                val la = toLong(a)
                val lb = toLong(b)
                if (lb == 0L) throw PyInterpreterException("ZeroDivisionError: integer division or modulo by zero", 0, "ZeroDivisionError")
                PyTuple(listOf(Math.floorDiv(la, lb), Math.floorMod(la, lb)))
            }
        })

        scope.setLocal("round", PyBuiltin("round") { args, _ ->
            val num = toDouble(args.firstOrNull())
            val digits = if (args.size > 1) toLong(args[1]).toInt() else 0
            if (args.size <= 1) round(num).toLong()
            else if (digits <= 0) {
                val factor = 10.0.pow(-digits)
                round(num / factor) * factor
            } else {
                val factor = 10.0.pow(digits)
                round(num * factor) / factor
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
                x is String -> {
                    val clean = x.trim().replace("_", "")
                    if (base != null) clean.toLong(base)
                    else clean.toLongOrNull() ?: throw PyInterpreterException("ValueError: invalid literal for int(): '$x'", 0, "ValueError")
                }
                else -> 0L
            }
        })

        scope.setLocal("float", PyBuiltinType("float") { args, _ ->
            when (val x = args.firstOrNull()) {
                null -> 0.0
                is Number -> x.toDouble()
                is Boolean -> if (x) 1.0 else 0.0
                is String -> x.trim().replace("_", "").toDoubleOrNull()
                    ?: throw PyInterpreterException("ValueError: could not convert string to float: '$x'", 0, "ValueError")
                else -> toDouble(x)
            }
        })

        scope.setLocal("str", PyBuiltinType("str") { args, _ ->
            if (args.isEmpty()) "" else interp.formatPyStrAsync(args[0], 0)
        })

        scope.setLocal("repr", PyBuiltin("repr") { args, _ ->
            formatPyRepr(args.firstOrNull())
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
            "<class '${pyTypeName(args.firstOrNull())}'>"
        })

        scope.setLocal("isinstance", PyBuiltin("isinstance") { args, _ ->
            val obj = args.getOrNull(0)
            val clsArg = args.getOrNull(1)
            val targets = if (clsArg is PyTuple) clsArg.items else listOf(clsArg)
            targets.any { t -> matchesType(obj, t) }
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
            val x = args.firstOrNull()
            x is PyFunction || x is PyBuiltin || x is PyBoundBuiltin || x is PyBuiltinType || x is PyClass || x is PyBoundMethod
        })

        scope.setLocal("chr", PyBuiltin("chr") { args, _ ->
            toLong(args.firstOrNull()).toInt().toChar().toString()
        })

        scope.setLocal("ord", PyBuiltin("ord") { args, _ ->
            val s = args.firstOrNull()?.toString() ?: ""
            if (s.length != 1) throw PyInterpreterException("TypeError: ord() expected a character", 0, "TypeError")
            s[0].code.toLong()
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

    private fun matchesType(obj: Any?, targetType: Any?): Boolean {
        if (targetType is PyClass) {
            if (obj !is PyInstance) return false
            var cur: PyClass? = obj.pyClass
            val queue = ArrayDeque<PyClass>()
            if (cur != null) queue.add(cur)
            while (queue.isNotEmpty()) {
                val c = queue.removeFirst()
                if (c === targetType || c.name == targetType.name) return true
                queue.addAll(c.bases)
            }
            return false
        }
        if (targetType is PyBuiltinType) {
            return when (targetType.name) {
                "int" -> obj is Long || obj is Int || obj is Boolean
                "float" -> obj is Double || obj is Float
                "str" -> obj is String
                "bool" -> obj is Boolean
                "list" -> obj is MutableList<*>
                "tuple" -> obj is PyTuple
                "dict" -> obj is Map<*, *>
                "set" -> obj is PySet
                else -> false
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
                    var a = abs(toLong(args.getOrNull(0)))
                    var b = abs(toLong(args.getOrNull(1)))
                    while (b != 0L) {
                        val t = b; b = a % b; a = t
                    }
                    a
                }
            ))

            "json" -> PyModule("json", linkedMapOf(
                "dumps" to PyBuiltin("dumps") { args, kwargs ->
                    val indent = (kwargs["indent"] as? Number)?.toInt()
                    toJsonText(args.firstOrNull(), indent)
                },
                "loads" to PyBuiltin("loads") { args, _ ->
                    parseJsonText(args.firstOrNull()?.toString() ?: "null")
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
                "sha256" to PyBuiltin("sha256") { args, _ -> hashInstance("SHA-256", args.firstOrNull()) }
            ))

            "base64" -> PyModule("base64", linkedMapOf(
                "b64encode" to PyBuiltin("b64encode") { args, _ ->
                    val raw = args.firstOrNull()?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    Base64.getEncoder().encodeToString(raw)
                },
                "b64decode" to PyBuiltin("b64decode") { args, _ ->
                    val raw = args.firstOrNull()?.toString() ?: ""
                    String(Base64.getDecoder().decode(raw), Charsets.UTF_8)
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

            else -> PythonExtendedStdlib.createModule(name, workspaceDir, interp)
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
        return PyModule("re", linkedMapOf(
            "IGNORECASE" to 2L,
            "I" to 2L,
            "MULTILINE" to 8L,
            "M" to 8L,
            "DOTALL" to 16L,
            "S" to 16L,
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
        val bytes = input?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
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
                "count" -> PyBuiltin("count") { args, _ -> target.items.count { it == args.firstOrNull() }.toLong() }
                "index" -> PyBuiltin("index") { args, _ ->
                    val idx = target.items.indexOf(args.firstOrNull())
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
                    val idx = toLong(args[0]).toInt().coerceIn(0, mut.size)
                    mut.add(idx, args[1])
                    null
                }
                "remove" -> PyBuiltin("remove") { args, _ ->
                    if (!mut.remove(args.firstOrNull())) throw PyInterpreterException("ValueError: list.remove(x): x not in list", line, "ValueError")
                    null
                }
                "pop" -> PyBuiltin("pop") { args, _ ->
                    if (mut.isEmpty()) throw PyInterpreterException("IndexError: pop from empty list", line, "IndexError")
                    if (args.isEmpty()) mut.removeAt(mut.lastIndex)
                    else {
                        var idx = toLong(args[0]).toInt()
                        if (idx < 0) idx += mut.size
                        mut.removeAt(idx)
                    }
                }
                "clear" -> PyBuiltin("clear") { _, _ -> mut.clear(); null }
                "index" -> PyBuiltin("index") { args, _ ->
                    val idx = mut.indexOf(args.firstOrNull())
                    if (idx == -1) throw PyInterpreterException("ValueError: item is not in list", line, "ValueError")
                    idx.toLong()
                }
                "count" -> PyBuiltin("count") { args, _ -> mut.count { it == args.firstOrNull() }.toLong() }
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
                "get" -> PyBuiltin("get") { args, _ -> map[args.firstOrNull()] ?: args.getOrNull(1) }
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
                "title" -> PyBuiltin("title") { _, _ ->
                    target.split(" ").joinToString(" ") { w -> w.lowercase().replaceFirstChar { it.uppercase() } }
                }
                "capitalize" -> PyBuiltin("capitalize") { _, _ -> target.lowercase().replaceFirstChar { it.uppercase() } }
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
                "split" -> PyBuiltin("split") { args, _ ->
                    val sep = args.firstOrNull()?.toString()
                    val maxSplit = args.getOrNull(1)?.let { toLong(it).toInt() }
                    when {
                        sep == null -> target.trim().let { if (it.isEmpty()) mutableListOf() else it.split(Regex("""\s+""")).toMutableList() }
                        maxSplit != null -> target.split(sep, limit = maxSplit + 1).toMutableList()
                        else -> target.split(sep).toMutableList()
                    }
                }
                "splitlines" -> PyBuiltin("splitlines") { _, _ -> target.lines().toMutableList() }
                "join" -> PyBuiltin("join") { args, _ ->
                    toIterable(args.firstOrNull(), line).joinToString(target) { formatPyStr(it) }
                }
                "replace" -> PyBuiltin("replace") { args, _ ->
                    target.replace(args[0].toString(), args[1].toString())
                }
                "find" -> PyBuiltin("find") { args, _ ->
                    val start = args.getOrNull(1)?.let { toLong(it).toInt() } ?: 0
                    target.indexOf(args[0].toString(), start).toLong()
                }
                "rfind" -> PyBuiltin("rfind") { args, _ -> target.lastIndexOf(args[0].toString()).toLong() }
                "count" -> PyBuiltin("count") { args, _ ->
                    val sub = args[0].toString()
                    if (sub.isEmpty()) (target.length + 1).toLong()
                    else {
                        var count = 0L; var idx = 0
                        while (true) {
                            idx = target.indexOf(sub, idx)
                            if (idx == -1) break
                            count++; idx += sub.length
                        }
                        count
                    }
                }
                "startswith" -> PyBuiltin("startswith") { args, _ -> target.startsWith(args[0].toString()) }
                "endswith" -> PyBuiltin("endswith") { args, _ -> target.endsWith(args[0].toString()) }
                "isdigit" -> PyBuiltin("isdigit") { _, _ -> target.isNotEmpty() && target.all { it.isDigit() } }
                "isalpha" -> PyBuiltin("isalpha") { _, _ -> target.isNotEmpty() && target.all { it.isLetter() } }
                "isalnum" -> PyBuiltin("isalnum") { _, _ -> target.isNotEmpty() && target.all { it.isLetterOrDigit() } }
                "isspace" -> PyBuiltin("isspace") { _, _ -> target.isNotEmpty() && target.all { it.isWhitespace() } }
                "zfill" -> PyBuiltin("zfill") { args, _ -> target.padStart(toLong(args[0]).toInt(), '0') }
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
                "removeprefix" -> PyBuiltin("removeprefix") { args, _ -> target.removePrefix(args[0].toString()) }
                "removesuffix" -> PyBuiltin("removesuffix") { args, _ -> target.removeSuffix(args[0].toString()) }
                "format" -> PyBuiltin("format") { args, kwargs ->
                    var res: String = target
                    args.forEachIndexed { idx, v -> res = res.replace("{$idx}", formatPyStr(v)) }
                    kwargs.forEach { (k, v) -> res = res.replace("{$k}", formatPyStr(v)) }
                    var autoIdx = 0
                    while (res.contains("{}") && autoIdx < args.size) {
                        res = res.replaceFirst("{}", formatPyStr(args[autoIdx++]))
                    }
                    res
                }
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

    fun formatSpec(value: Any?, spec: String): String {
        if (spec.isEmpty()) return formatPyStr(value)
        val cleanSpec = spec.trim()
        // Check alignment (<, >, ^)
        val alignMatch = Regex("""^(.?)([<>^])(\d+)$""").find(cleanSpec)
        if (alignMatch != null) {
            val fill = alignMatch.groupValues[1].firstOrNull() ?: ' '
            val dir = alignMatch.groupValues[2]
            val width = alignMatch.groupValues[3].toIntOrNull() ?: 0
            val s = formatPyStr(value)
            if (s.length >= width) return s
            val pad = width - s.length
            return when (dir) {
                "<" -> s + fill.toString().repeat(pad)
                ">" -> fill.toString().repeat(pad) + s
                "^" -> {
                    val left = pad / 2
                    fill.toString().repeat(left) + s + fill.toString().repeat(pad - left)
                }
                else -> s
            }
        }
        if (cleanSpec.endsWith("%")) {
            val prec = cleanSpec.substringAfter(".", "6").removeSuffix("%").toIntOrNull() ?: 6
            return String.format(Locale.US, "%.${prec}f%%", toDouble(value) * 100.0)
        }
        if (cleanSpec.endsWith("f")) {
            val body = cleanSpec.removeSuffix("f")
            val prec = body.substringAfter(".", "6").toIntOrNull() ?: 6
            val comma = body.contains(",")
            val pattern = if (comma) "%,.${prec}f" else "%.${prec}f"
            return String.format(Locale.US, pattern, toDouble(value))
        }
        if (cleanSpec.endsWith("d")) {
            val body = cleanSpec.removeSuffix("d")
            val comma = body.contains(",")
            val n = toLong(value)
            return when {
                comma -> String.format(Locale.US, "%,d", n)
                body.startsWith("0") && body.length > 1 -> String.format(Locale.US, "%0${body.drop(1).toIntOrNull() ?: 1}d", n)
                body.toIntOrNull() != null -> String.format(Locale.US, "%${body}d", n)
                else -> n.toString()
            }
        }
        if (cleanSpec == ",") {
            return if (value is Double || value is Float) String.format(Locale.US, "%,f", toDouble(value))
            else String.format(Locale.US, "%,d", toLong(value))
        }
        if (cleanSpec == "x") return toLong(value).toString(16)
        if (cleanSpec == "X") return toLong(value).toString(16).uppercase()
        if (cleanSpec == "b") return toLong(value).toString(2)
        if (cleanSpec == "o") return toLong(value).toString(8)
        return formatPyStr(value)
    }

    fun toJsonText(value: Any?, indent: Int?): String {
        val obj = toJsonCompat(value)
        return when (obj) {
            is JSONObject -> if (indent != null) obj.toString(indent) else obj.toString()
            is JSONArray -> if (indent != null) obj.toString(indent) else obj.toString()
            else -> formatPyRepr(value)
        }
    }

    private fun toJsonCompat(value: Any?): Any? = when (value) {
        is Map<*, *> -> JSONObject().apply { value.forEach { (k, v) -> put(k.toString(), toJsonCompat(v)) } }
        is Iterable<*> -> JSONArray().apply { value.forEach { put(toJsonCompat(it)) } }
        null -> JSONObject.NULL
        else -> value
    }

    fun parseJsonText(raw: String): Any? {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("{") -> jsonObjToMap(JSONObject(trimmed))
            trimmed.startsWith("[") -> jsonArrToList(JSONArray(trimmed))
            trimmed == "true" -> true
            trimmed == "false" -> false
            trimmed == "null" -> null
            else -> trimmed.toLongOrNull() ?: trimmed.toDoubleOrNull() ?: trimmed.removeSurrounding("\"")
        }
    }

    private fun jsonObjToMap(obj: JSONObject): MutableMap<Any?, Any?> {
        val map = linkedMapOf<Any?, Any?>()
        obj.keys().forEach { key ->
            map[key] = when (val v = obj.get(key)) {
                is JSONObject -> jsonObjToMap(v)
                is JSONArray -> jsonArrToList(v)
                JSONObject.NULL -> null
                is Int -> v.toLong()
                else -> v
            }
        }
        return map
    }

    private fun jsonArrToList(arr: JSONArray): MutableList<Any?> {
        return (0 until arr.length()).map { idx ->
            when (val v = arr.get(idx)) {
                is JSONObject -> jsonObjToMap(v)
                is JSONArray -> jsonArrToList(v)
                JSONObject.NULL -> null
                is Int -> v.toLong()
                else -> v
            }
        }.toMutableList()
    }

    fun isTruthy(v: Any?): Boolean = when (v) {
        null -> false
        is Boolean -> v
        is Number -> v.toDouble() != 0.0
        is String -> v.isNotEmpty()
        is Collection<*> -> v.isNotEmpty()
        is Map<*, *> -> v.isNotEmpty()
        is PyGenerator -> true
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

    fun containsValue(container: Any?, needle: Any?): Boolean = when (container) {
        is Iterable<*> -> container.contains(needle)
        is Map<*, *> -> container.containsKey(needle)
        is String -> container.contains(needle?.toString() ?: "")
        is PyInstance -> {
            val bList = container.fields["_backing_list"] as? Iterable<*>
            val bMap = container.fields["_backing_map"] as? Map<*, *>
            when {
                bList != null -> bList.contains(needle)
                bMap != null -> bMap.containsKey(needle)
                else -> false
            }
        }
        else -> false
    }

    fun compareValues(a: Any?, b: Any?): Int {
        if (a is Number && b is Number) return a.toDouble().compareTo(b.toDouble())
        if (a is Boolean && b is Number) return (if (a) 1.0 else 0.0).compareTo(b.toDouble())
        if (a is Number && b is Boolean) return a.toDouble().compareTo(if (b) 1.0 else 0.0)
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

    fun formatPyStr(v: Any?): String = when (v) {
        null -> "None"
        true -> "True"
        false -> "False"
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
        is String -> "'$v'"
        else -> formatPyStr(v)
    }

    fun pyTypeName(v: Any?): String = when (v) {
        null -> "NoneType"
        is Boolean -> "bool"
        is Long, is Int -> "int"
        is Double, is Float -> "float"
        is String -> "str"
        is PyTuple -> "tuple"
        is PySet -> "set"
        is PyGenerator -> "generator"
        is List<*> -> "list"
        is Map<*, *> -> "dict"
        is PyFunction, is PyBoundMethod -> "function"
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
