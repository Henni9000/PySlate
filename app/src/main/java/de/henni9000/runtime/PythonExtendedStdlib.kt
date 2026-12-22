package de.henni9000.runtime

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.sqlite.SQLiteDatabase
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigDecimal
import java.math.MathContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt

/**
 * Extended Python standard library modules + deep Android system integration module (`android`)
 * loaded on demand by [PythonStdlib.createStdlibModule] and [PythonStdlib.createPackageModule].
 */
object PythonExtendedStdlib {

    fun createModule(name: String, workspaceDir: File?, interp: PythonInterpreter): PyModule? {
        return when (name) {
            "collections" -> createCollectionsModule(interp)
            "itertools" -> createItertoolsModule(interp)
            "functools" -> createFunctoolsModule(interp)
            "dataclasses" -> createDataclassesModule(interp)
            "enum" -> createEnumModule()
            "contextlib" -> createContextlibModule(interp)
            "io" -> createIoModule()
            "heapq" -> createHeapqModule()
            "bisect" -> createBisectModule()
            "copy" -> createCopyModule()
            "pprint" -> createPprintModule(interp)
            "decimal" -> createDecimalModule()
            "fractions" -> createFractionsModule()
            "cmath" -> createCmathModule()
            "uuid" -> createUuidModule()
            "glob" -> createGlobModule(workspaceDir, interp.sandboxedExtensionMode)
            "shutil" -> createShutilModule(workspaceDir, interp.sandboxedExtensionMode)
            "struct" -> createStructModule()
            "sqlite3" -> createSqliteModule(workspaceDir, interp.sandboxedExtensionMode)
            "typing" -> createTypingModule()
            "abc" -> createAbcModule()
            "logging" -> createLoggingModule(interp)
            "textwrap" -> createTextwrapModule()
            "unittest" -> createUnittestModule(interp)
            "asyncio" -> createAsyncioModule(interp)
            "android" -> {
                if (interp.sandboxedExtensionMode) {
                    throw PyInterpreterException("PermissionError: module 'android' is disabled in sandboxed extension hooks", 0, "PermissionError")
                }
                createAndroidModule(interp)
            }
            else -> null
        }
    }

    private fun createAsyncioModule(interp: PythonInterpreter): PyModule {
        return PyModule("asyncio", linkedMapOf(
            "run" to PyBuiltin("run") { args, _ -> args.firstOrNull() },
            "sleep" to PyBuiltin("sleep") { args, _ ->
                val ms = (PythonStdlib.toDouble(args.firstOrNull()) * 1000).toLong().coerceIn(0, 5000)
                val remaining = interp.remainingTimeBudgetMs()
                if (remaining != null && ms > remaining) {
                    throw PyInterpreterException("TimeoutError: asyncio.sleep(${ms}ms) exceeds remaining execution time budget", 0, "TimeoutError")
                }
                kotlinx.coroutines.delay(ms)
                interp.checkExecutionLimits(0)
                null
            },
            "gather" to PyBuiltin("gather") { args, _ -> args.toMutableList() },
            "create_task" to PyBuiltin("create_task") { args, _ -> args.firstOrNull() }
        ))
    }

    fun createCollectionsModule(interp: PythonInterpreter): PyModule {
        val counterCls = PyClass("Counter", emptyList(), linkedMapOf())
        fun makeCounter(initial: Any?): PyInstance {
            val map = linkedMapOf<Any?, Any?>()
            when (initial) {
                is Map<*, *> -> initial.forEach { (k, v) -> map[k] = PythonStdlib.toLong(v) }
                is PyInstance -> {
                    @Suppress("UNCHECKED_CAST")
                    (initial.fields["_backing_map"] as? Map<Any?, Any?>)?.forEach { (k, v) ->
                        map[k] = PythonStdlib.toLong(v)
                    }
                }
                null -> Unit
                else -> {
                    for (item in PythonStdlib.toIterable(initial, 0)) {
                        map[item] = ((map[item] as? Number)?.toLong() ?: 0L) + 1L
                    }
                }
            }
            fun buildCounterFromMap(sourceMap: Map<Any?, Any?>): PyInstance = makeCounter(sourceMap)
            val backingMapField = map
            return PyInstance(
                counterCls,
                linkedMapOf(
                    "_backing_map" to map,
                    "__getitem__" to PyBuiltin("__getitem__") { args, _ -> map[args.firstOrNull()] ?: 0L },
                    "__setitem__" to PyBuiltin("__setitem__") { args, _ ->
                        map[args[0]] = PythonStdlib.toLong(args.getOrNull(1))
                        null
                    },
                    "__len__" to PyBuiltin("__len__") { _, _ -> map.size.toLong() },
                    "__str__" to PyBuiltin("__str__") { _, _ -> "Counter(${PythonStdlib.formatPyStr(map)})" },
                    "__add__" to PyBuiltin("__add__") { args, _ ->
                        val other = (args.firstOrNull() as? PyInstance)?.fields?.get("_backing_map") as? Map<*, *>
                            ?: (args.firstOrNull() as? Map<*, *>)
                            ?: emptyMap<Any?, Any?>()
                        val res = linkedMapOf<Any?, Any?>()
                        val keys = (map.keys + other.keys).distinct()
                        for (k in keys) {
                            val total = ((map[k] as? Number)?.toLong() ?: 0L) + ((other[k] as? Number)?.toLong() ?: 0L)
                            if (total > 0L) res[k] = total
                        }
                        buildCounterFromMap(res)
                    },
                    "__sub__" to PyBuiltin("__sub__") { args, _ ->
                        val other = (args.firstOrNull() as? PyInstance)?.fields?.get("_backing_map") as? Map<*, *>
                            ?: (args.firstOrNull() as? Map<*, *>)
                            ?: emptyMap<Any?, Any?>()
                        val res = linkedMapOf<Any?, Any?>()
                        val keys = (map.keys + other.keys).distinct()
                        for (k in keys) {
                            val total = ((map[k] as? Number)?.toLong() ?: 0L) - ((other[k] as? Number)?.toLong() ?: 0L)
                            if (total > 0L) res[k] = total
                        }
                        buildCounterFromMap(res)
                    },
                    "__and__" to PyBuiltin("__and__") { args, _ ->
                        val other = (args.firstOrNull() as? PyInstance)?.fields?.get("_backing_map") as? Map<*, *>
                            ?: (args.firstOrNull() as? Map<*, *>)
                            ?: emptyMap<Any?, Any?>()
                        val res = linkedMapOf<Any?, Any?>()
                        for (k in map.keys) {
                            val a = (map[k] as? Number)?.toLong() ?: 0L
                            val b = (other[k] as? Number)?.toLong() ?: 0L
                            val m = minOf(a, b)
                            if (m > 0L) res[k] = m
                        }
                        buildCounterFromMap(res)
                    },
                    "__or__" to PyBuiltin("__or__") { args, _ ->
                        val other = (args.firstOrNull() as? PyInstance)?.fields?.get("_backing_map") as? Map<*, *>
                            ?: (args.firstOrNull() as? Map<*, *>)
                            ?: emptyMap<Any?, Any?>()
                        val res = linkedMapOf<Any?, Any?>()
                        val keys = (map.keys + other.keys).distinct()
                        for (k in keys) {
                            val a = (map[k] as? Number)?.toLong() ?: 0L
                            val b = (other[k] as? Number)?.toLong() ?: 0L
                            val m = maxOf(a, b)
                            if (m > 0L) res[k] = m
                        }
                        buildCounterFromMap(res)
                    },
                    "most_common" to PyBuiltin("most_common") { args, _ ->
                        val n = args.firstOrNull()?.let { PythonStdlib.toLong(it).toInt() }
                        val sorted = map.entries
                            .sortedByDescending { PythonStdlib.toLong(it.value) }
                            .map { PyTuple(listOf(it.key, it.value)) }
                        (if (n != null) sorted.take(n.coerceAtLeast(0)) else sorted).toMutableList()
                    },
                    "elements" to PyBuiltin("elements") { _, _ ->
                        val out = mutableListOf<Any?>()
                        map.forEach { (k, v) ->
                            val cnt = PythonStdlib.toLong(v).toInt().coerceIn(0, 10_000)
                            repeat(cnt) { out.add(k) }
                        }
                        out
                    },
                    "total" to PyBuiltin("total") { _, _ ->
                        map.values.sumOf { PythonStdlib.toLong(it) }
                    },
                    "subtract" to PyBuiltin("subtract") { args, _ ->
                        val src = args.firstOrNull()
                        val otherMap = (src as? PyInstance)?.fields?.get("_backing_map") as? Map<*, *> ?: (src as? Map<*, *>)
                        if (otherMap != null) {
                            otherMap.forEach { (k, v) ->
                                map[k] = ((map[k] as? Number)?.toLong() ?: 0L) - PythonStdlib.toLong(v)
                            }
                        } else if (src != null) {
                            for (item in PythonStdlib.toIterable(src, 0)) {
                                map[item] = ((map[item] as? Number)?.toLong() ?: 0L) - 1L
                            }
                        }
                        null
                    },
                    "update" to PyBuiltin("update") { args, _ ->
                        val src = args.firstOrNull()
                        val otherMap = (src as? PyInstance)?.fields?.get("_backing_map") as? Map<*, *> ?: (src as? Map<*, *>)
                        if (otherMap != null) {
                            otherMap.forEach { (k, v) ->
                                map[k] = ((map[k] as? Number)?.toLong() ?: 0L) + PythonStdlib.toLong(v)
                            }
                        } else if (src != null) {
                            for (item in PythonStdlib.toIterable(src, 0)) {
                                map[item] = ((map[item] as? Number)?.toLong() ?: 0L) + 1L
                            }
                        }
                        null
                    },
                    "keys" to PyBuiltin("keys") { _, _ -> backingMapField.keys.toMutableList() },
                    "values" to PyBuiltin("values") { _, _ -> backingMapField.values.toMutableList() },
                    "items" to PyBuiltin("items") { _, _ -> backingMapField.entries.map { PyTuple(listOf(it.key, it.value)) }.toMutableList() },
                    "get" to PyBuiltin("get") { args, _ ->
                        val k = args.firstOrNull()
                        if (backingMapField.containsKey(k)) backingMapField[k] else args.getOrNull(1)
                    },
                    "clear" to PyBuiltin("clear") { _, _ -> backingMapField.clear(); null },
                    "copy" to PyBuiltin("copy") { _, _ -> makeCounter(backingMapField) }
                )
            )
        }

        val dequeCls = PyClass("deque", emptyList(), linkedMapOf())
        fun makeDeque(initial: Any?, maxlen: Int?): PyInstance {
            val list = mutableListOf<Any?>()
            if (initial != null) list.addAll(PythonStdlib.toIterable(initial, 0))
            if (maxlen != null && list.size > maxlen) {
                while (list.size > maxlen) list.removeAt(0)
            }
            fun trimMax() {
                if (maxlen != null && maxlen >= 0) {
                    while (list.size > maxlen) list.removeAt(0)
                }
            }
            return PyInstance(
                dequeCls,
                linkedMapOf(
                    "_backing_list" to list,
                    "append" to PyBuiltin("append") { args, _ ->
                        list.add(args.firstOrNull())
                        trimMax()
                        null
                    },
                    "appendleft" to PyBuiltin("appendleft") { args, _ ->
                        list.add(0, args.firstOrNull())
                        if (maxlen != null && maxlen >= 0) {
                            while (list.size > maxlen) list.removeAt(list.lastIndex)
                        }
                        null
                    },
                    "pop" to PyBuiltin("pop") { _, _ ->
                        if (list.isEmpty()) throw PyInterpreterException("IndexError: pop from an empty deque", 0, "IndexError")
                        list.removeAt(list.lastIndex)
                    },
                    "popleft" to PyBuiltin("popleft") { _, _ ->
                        if (list.isEmpty()) throw PyInterpreterException("IndexError: pop from an empty deque", 0, "IndexError")
                        list.removeAt(0)
                    },
                    "extend" to PyBuiltin("extend") { args, _ ->
                        args.firstOrNull()?.let { list.addAll(PythonStdlib.toIterable(it, 0)) }
                        trimMax()
                        null
                    },
                    "extendleft" to PyBuiltin("extendleft") { args, _ ->
                        args.firstOrNull()?.let { items ->
                            for (item in PythonStdlib.toIterable(items, 0)) {
                                list.add(0, item)
                            }
                        }
                        if (maxlen != null && maxlen >= 0) {
                            while (list.size > maxlen) list.removeAt(list.lastIndex)
                        }
                        null
                    },
                    "rotate" to PyBuiltin("rotate") { args, _ ->
                        if (list.isNotEmpty()) {
                            val n = args.firstOrNull()?.let { PythonStdlib.toLong(it).toInt() } ?: 1
                            val shift = ((n % list.size) + list.size) % list.size
                            repeat(shift) {
                                list.add(0, list.removeAt(list.lastIndex))
                            }
                        }
                        null
                    },
                    "maxlen" to maxlen?.toLong(),
                    "clear" to PyBuiltin("clear") { _, _ -> list.clear(); null },
                    "reverse" to PyBuiltin("reverse") { _, _ -> list.reverse(); null },
                    "count" to PyBuiltin("count") { args, _ -> list.count { PythonStdlib.pyEquals(it, args.firstOrNull(), interp) }.toLong() },
                    "index" to PyBuiltin("index") { args, _ ->
                        val needle = args.firstOrNull()
                        val start = args.getOrNull(1)?.let { s ->
                            val v = PythonStdlib.toLong(s).toInt()
                            if (v < 0) (list.size + v).coerceAtLeast(0) else v.coerceAtMost(list.size)
                        } ?: 0
                        val stop = args.getOrNull(2)?.let { e ->
                            val v = PythonStdlib.toLong(e).toInt()
                            if (v < 0) (list.size + v).coerceAtLeast(0) else v.coerceAtMost(list.size)
                        } ?: list.size
                        var found = -1
                        for (i in start until stop) {
                            if (PythonStdlib.pyEquals(list[i], needle, interp)) { found = i; break }
                        }
                        if (found == -1) throw PyInterpreterException("ValueError: ${PythonStdlib.formatPyRepr(needle)} is not in deque", 0, "ValueError")
                        found.toLong()
                    },
                    "remove" to PyBuiltin("remove") { args, _ ->
                        val needle = args.firstOrNull()
                        val idx = list.indexOfFirst { PythonStdlib.pyEquals(it, needle, interp) }
                        if (idx == -1) throw PyInterpreterException("ValueError: deque.remove(x): x not in deque", 0, "ValueError")
                        list.removeAt(idx)
                        null
                    },
                    "insert" to PyBuiltin("insert") { args, _ ->
                        if (maxlen != null && list.size >= maxlen) {
                            throw PyInterpreterException("IndexError: deque already at its maximum size", 0, "IndexError")
                        }
                        var idx = PythonStdlib.toLong(args.getOrNull(0)).toInt()
                        if (idx < 0) idx += list.size
                        idx = idx.coerceIn(0, list.size)
                        list.add(idx, args.getOrNull(1))
                        null
                    },
                    "copy" to PyBuiltin("copy") { _, _ -> makeDeque(list, maxlen) },
                    "__len__" to PyBuiltin("__len__") { _, _ -> list.size.toLong() },
                    "__getitem__" to PyBuiltin("__getitem__") { args, _ ->
                        var idx = PythonStdlib.toLong(args.firstOrNull()).toInt()
                        if (idx < 0) idx += list.size
                        list.getOrElse(idx) { throw PyInterpreterException("IndexError: deque index out of range", 0, "IndexError") }
                    },
                    "__setitem__" to PyBuiltin("__setitem__") { args, _ ->
                        var idx = PythonStdlib.toLong(args[0]).toInt()
                        if (idx < 0) idx += list.size
                        if (idx in list.indices) list[idx] = args.getOrNull(1)
                        else throw PyInterpreterException("IndexError: deque index out of range", 0, "IndexError")
                        null
                    },
                    "__str__" to PyBuiltin("__str__") { _, _ -> "deque(${PythonStdlib.formatPyStr(list)})" }
                )
            )
        }

        val ddCls = PyClass("defaultdict", emptyList(), linkedMapOf())
        fun makeDefaultDict(factory: Any?): PyInstance {
            val map = linkedMapOf<Any?, Any?>()
            return PyInstance(
                ddCls,
                linkedMapOf(
                    "_backing_map" to map,
                    "__getitem__" to PyBuiltin("__getitem__") { args, _ ->
                        val k = args.firstOrNull()
                        if (!map.containsKey(k)) {
                            map[k] = if (factory != null) interp.callCallable(factory, emptyList(), emptyMap(), 0) else null
                        }
                        map[k]
                    },
                    "__setitem__" to PyBuiltin("__setitem__") { args, _ ->
                        map[args[0]] = args.getOrNull(1)
                        null
                    },
                    "__len__" to PyBuiltin("__len__") { _, _ -> map.size.toLong() },
                    "get" to PyBuiltin("get") { args, _ ->
                        val k = args.firstOrNull()
                        if (map.containsKey(k)) map[k] else args.getOrNull(1)
                    },
                    "keys" to PyBuiltin("keys") { _, _ -> map.keys.toMutableList() },
                    "values" to PyBuiltin("values") { _, _ -> map.values.toMutableList() },
                    "items" to PyBuiltin("items") { _, _ -> map.entries.map { PyTuple(listOf(it.key, it.value)) }.toMutableList() },
                    "pop" to PyBuiltin("pop") { args, _ -> map.remove(args.firstOrNull()) ?: args.getOrNull(1) },
                    "clear" to PyBuiltin("clear") { _, _ -> map.clear(); null },
                    "__str__" to PyBuiltin("__str__") { _, _ -> "defaultdict(${PythonStdlib.formatPyStr(map)})" }
                )
            )
        }

        return PyModule("collections", linkedMapOf(
            "Counter" to PyBuiltin("Counter") { args, _ -> makeCounter(args.firstOrNull()) },
            "deque" to PyBuiltin("deque") { args, kwargs ->
                val maxlen = kwargs["maxlen"]?.let { PythonStdlib.toLong(it).toInt() }
                makeDeque(args.firstOrNull(), maxlen)
            },
            "defaultdict" to PyBuiltin("defaultdict") { args, _ ->
                makeDefaultDict(args.firstOrNull())
            },
            "OrderedDict" to PyBuiltin("OrderedDict") { args, kwargs ->
                val map = PyOrderedDict()
                val first = args.firstOrNull()
                when (first) {
                    is Map<*, *> -> first.forEach { (k, v) -> map[k] = v }
                    null -> {}
                    else -> for (entry in PythonStdlib.toIterable(first, 0, interp)) {
                        val pair = PythonStdlib.toIterable(entry, 0, interp).toList()
                        if (pair.size != 2) {
                            throw PyInterpreterException("ValueError: dictionary update sequence element has length ${pair.size}; 2 is required", 0, "ValueError")
                        }
                        map[pair[0]] = pair[1]
                    }
                }
                kwargs.forEach { (k, v) -> map[k] = v }
                map
            },
            "namedtuple" to PyBuiltin("namedtuple") { args, _ ->
                val typeName = args.getOrNull(0)?.toString() ?: "NamedTuple"
                val rawFields = args.getOrNull(1)
                val fieldNames = when (rawFields) {
                    is String -> rawFields.replace(",", " ").trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
                    else -> PythonStdlib.toIterable(rawFields, 0).map { it.toString() }
                }
                val ntCls = PyClass(typeName, emptyList(), linkedMapOf("_fields" to PyTuple(fieldNames)))
                PyBuiltin(typeName) { cArgs, cKwargs ->
                    val values = fieldNames.mapIndexed { idx, fname ->
                        cKwargs[fname] ?: cArgs.getOrElse(idx) {
                            throw PyInterpreterException("TypeError: $typeName() missing argument '$fname'", 0, "TypeError")
                        }
                    }
                    val fields = linkedMapOf<String, Any?>(
                        "_fields" to PyTuple(fieldNames),
                        "__len__" to PyBuiltin("__len__") { _, _ -> values.size.toLong() },
                        "__getitem__" to PyBuiltin("__getitem__") { iArgs, _ ->
                            val idx = PythonStdlib.toLong(iArgs.firstOrNull()).toInt()
                            values.getOrElse(idx) { throw PyInterpreterException("IndexError: tuple index out of range", 0, "IndexError") }
                        },
                        "__str__" to PyBuiltin("__str__") { _, _ ->
                            val pairs = fieldNames.zip(values).joinToString(", ") { "${it.first}=${PythonStdlib.formatPyRepr(it.second)}" }
                            "$typeName($pairs)"
                        },
                        "_asdict" to PyBuiltin("_asdict") { _, _ ->
                            linkedMapOf<Any?, Any?>().apply { fieldNames.zip(values).forEach { (k, v) -> put(k, v) } }
                        }
                    )
                    fieldNames.zip(values).forEach { (k, v) -> fields[k] = v }
                    PyInstance(ntCls, fields)
                }
            },
            "ChainMap" to run {
                val cmCls = PyClass("ChainMap", emptyList(), linkedMapOf())
                PyBuiltin("ChainMap") { args, _ ->
                    val maps = args.filterIsInstance<Map<*, *>>().toMutableList()
                    val combined = linkedMapOf<Any?, Any?>()
                    maps.reversed().forEach { m -> m.forEach { (k, v) -> combined[k] = v } }
                    PyInstance(cmCls, linkedMapOf(
                        "_backing_map" to combined,
                        "maps" to maps,
                        "get" to PyBuiltin("get") { gArgs, _ -> combined[gArgs.firstOrNull()] ?: gArgs.getOrNull(1) },
                        "keys" to PyBuiltin("keys") { _, _ -> combined.keys.toMutableList() },
                        "values" to PyBuiltin("values") { _, _ -> combined.values.toMutableList() }
                    ))
                }
            }
        ))
    }

    private fun createItertoolsModule(interp: PythonInterpreter): PyModule {
        val chainCls = PyClass("chain", emptyList(), linkedMapOf())
        fun chainFromIterators(iterables: List<Any?>): PyGenerator {
            val iterators = iterables.map { PythonStdlib.toIterable(it, 0, interp).iterator() }.iterator()
            return PyGenerator(object : Iterator<Any?> {
                var current: Iterator<Any?>? = null
                private fun advance(): Boolean {
                    while (current == null || !current!!.hasNext()) {
                        if (!iterators.hasNext()) return false
                        current = iterators.next()
                    }
                    return true
                }
                override fun hasNext(): Boolean = advance()
                override fun next(): Any? {
                    if (!advance()) throw NoSuchElementException("StopIteration")
                    return current!!.next()
                }
            })
        }
        chainCls.members["__call_override__"] = PyBuiltin("chain") { args, _ -> chainFromIterators(args) }
        chainCls.members["from_iterable"] = PyBuiltin("from_iterable") { args, _ ->
            val outer = PythonStdlib.toIterable(args.firstOrNull(), 0, interp).iterator()
            PyGenerator(object : Iterator<Any?> {
                var current: Iterator<Any?>? = null
                private fun advance(): Boolean {
                    while (current == null || !current!!.hasNext()) {
                        if (!outer.hasNext()) return false
                        current = PythonStdlib.toIterable(outer.next(), 0, interp).iterator()
                    }
                    return true
                }
                override fun hasNext(): Boolean = advance()
                override fun next(): Any? {
                    if (!advance()) throw NoSuchElementException("StopIteration")
                    return current!!.next()
                }
            })
        }
        return PyModule("itertools", linkedMapOf(
            "chain" to chainCls,
            "pairwise" to PyBuiltin("pairwise") { args, _ ->
                val it = PythonStdlib.toIterable(args.firstOrNull(), 0, interp).iterator()
                PyGenerator(object : Iterator<Any?> {
                    var hasPrev = it.hasNext()
                    var prev: Any? = if (hasPrev) it.next() else null
                    override fun hasNext(): Boolean = hasPrev && it.hasNext()
                    override fun next(): Any {
                        if (!hasNext()) throw NoSuchElementException("StopIteration")
                        val cur = it.next()
                        val pair = PyTuple(listOf(prev, cur))
                        prev = cur
                        return pair
                    }
                })
            },
            "compress" to PyBuiltin("compress") { args, _ ->
                val data = PythonStdlib.toIterable(args.getOrNull(0), 0, interp).iterator()
                val selectors = PythonStdlib.toIterable(args.getOrNull(1), 0, interp).iterator()
                PyGenerator(object : Iterator<Any?> {
                    var prepared = false
                    var hasNextItem = false
                    var cached: Any? = null
                    private fun advance() {
                        if (prepared) return
                        prepared = true
                        hasNextItem = false
                        while (data.hasNext() && selectors.hasNext()) {
                            val d = data.next()
                            val s = selectors.next()
                            if (PythonStdlib.isTruthy(s)) {
                                cached = d
                                hasNextItem = true
                                return
                            }
                        }
                    }
                    override fun hasNext(): Boolean { advance(); return hasNextItem }
                    override fun next(): Any? {
                        advance()
                        if (!hasNextItem) throw NoSuchElementException("StopIteration")
                        prepared = false
                        return cached
                    }
                })
            },
            "repeat" to PyBuiltin("repeat") { args, _ ->
                val v = args.firstOrNull()
                val times = args.getOrNull(1)?.let { PythonStdlib.toLong(it) }
                PyGenerator(object : Iterator<Any?> {
                    var remaining = times
                    override fun hasNext(): Boolean = remaining == null || remaining!! > 0L
                    override fun next(): Any? {
                        if (!hasNext()) throw NoSuchElementException("StopIteration")
                        remaining = remaining?.minus(1L)
                        return v
                    }
                })
            },
            "islice" to PyBuiltin("islice") { args, _ ->
                val iter = PythonStdlib.toIterable(args[0], 0, interp).iterator()
                val start: Long
                val stop: Long?
                val step: Long
                when (args.size) {
                    2 -> { start = 0L; stop = args[1]?.let { PythonStdlib.toLong(it) }; step = 1L }
                    3 -> { start = args[1]?.let { PythonStdlib.toLong(it) } ?: 0L; stop = args[2]?.let { PythonStdlib.toLong(it) }; step = 1L }
                    else -> {
                        start = args.getOrNull(1)?.let { PythonStdlib.toLong(it) } ?: 0L
                        stop = args.getOrNull(2)?.let { PythonStdlib.toLong(it) }
                        step = args.getOrNull(3)?.let { PythonStdlib.toLong(it) } ?: 1L
                    }
                }
                if (step <= 0L) throw PyInterpreterException("ValueError: Step for islice() must be a positive integer or None", 0, "ValueError")
                PyGenerator(object : Iterator<Any?> {
                    var index = 0L
                    var nextTarget = start
                    var prepared = false
                    var hasNextItem = false
                    var cached: Any? = null

                    private fun advance() {
                        if (prepared) return
                        prepared = true
                        hasNextItem = false
                        while (iter.hasNext()) {
                            interp.checkExecutionLimits(0)
                            if (stop != null && nextTarget >= stop) return
                            val item = iter.next()
                            val cur = index++
                            if (cur == nextTarget) {
                                nextTarget += step
                                cached = item
                                hasNextItem = true
                                return
                            }
                        }
                    }
                    override fun hasNext(): Boolean { advance(); return hasNextItem }
                    override fun next(): Any? {
                        advance()
                        if (!hasNextItem) throw NoSuchElementException("StopIteration")
                        prepared = false
                        return cached
                    }
                })
            },
            "count" to PyBuiltin("count") { args, _ ->
                val startD = if (args.getOrNull(0) is Double) (args[0] as Double) else null
                val stepD = if (args.getOrNull(1) is Double) (args[1] as Double) else null
                if (startD != null || stepD != null) {
                    var cur = startD ?: PythonStdlib.toDouble(args.getOrNull(0) ?: 0)
                    val step = stepD ?: PythonStdlib.toDouble(args.getOrNull(1) ?: 1)
                    PyGenerator(object : Iterator<Any?> {
                        override fun hasNext(): Boolean = true
                        override fun next(): Any { val v = cur; cur += step; return v }
                    })
                } else {
                    var cur = args.getOrNull(0)?.let { PythonStdlib.toLong(it) } ?: 0L
                    val step = args.getOrNull(1)?.let { PythonStdlib.toLong(it) } ?: 1L
                    PyGenerator(object : Iterator<Any?> {
                        override fun hasNext(): Boolean = true
                        override fun next(): Any { val v = cur; cur += step; return v }
                    })
                }
            },
            "cycle" to PyBuiltin("cycle") { args, _ ->
                val iter = PythonStdlib.toIterable(args.firstOrNull(), 0, interp).iterator()
                val saved = mutableListOf<Any?>()
                var draining = true
                var idx = 0
                PyGenerator(object : Iterator<Any?> {
                    override fun hasNext(): Boolean {
                        if (draining) {
                            if (iter.hasNext()) return true
                            draining = false
                        }
                        return saved.isNotEmpty()
                    }
                    override fun next(): Any? {
                        if (!hasNext()) throw NoSuchElementException("StopIteration")
                        if (draining) {
                            val item = iter.next()
                            saved.add(item)
                            return item
                        }
                        val item = saved[idx]
                        idx = (idx + 1) % saved.size
                        return item
                    }
                })
            },
            "accumulate" to PyBuiltin("accumulate") { args, _ ->
                val items = PythonStdlib.toIterable(args[0], 0).toList()
                val fn = args.getOrNull(1)
                val out = mutableListOf<Any?>()
                if (items.isNotEmpty()) {
                    var acc = items.first()
                    out.add(acc)
                    for (i in 1 until items.size) {
                        acc = if (fn != null) {
                            interp.callCallable(fn, listOf(acc, items[i]), emptyMap(), 0)
                        } else if (acc is Double || acc is Float || items[i] is Double || items[i] is Float) {
                            PythonStdlib.toDouble(acc) + PythonStdlib.toDouble(items[i])
                        } else {
                            PythonStdlib.toLong(acc) + PythonStdlib.toLong(items[i])
                        }
                        out.add(acc)
                    }
                }
                out
            },
            "product" to PyBuiltin("product") { args, kwargs ->
                val repeat = kwargs["repeat"]?.let { PythonStdlib.toLong(it).toInt().coerceIn(1, 6) } ?: 1
                val pools = if (repeat > 1 && args.size == 1) {
                    val single = PythonStdlib.toIterable(args[0], 0).toList()
                    List(repeat) { single }
                } else {
                    args.map { PythonStdlib.toIterable(it, 0).toList() }
                }
                var result: List<List<Any?>> = listOf(emptyList())
                for (pool in pools) {
                    val next = mutableListOf<List<Any?>>()
                    for (prefix in result) {
                        for (item in pool) {
                            next.add(prefix + item)
                            if (next.size >= 50_000) break
                        }
                        if (next.size >= 50_000) break
                    }
                    result = next
                }
                result.map { PyTuple(it) }.toMutableList()
            },
            "permutations" to PyBuiltin("permutations") { args, _ ->
                val pool = PythonStdlib.toIterable(args[0], 0).toList()
                val r = args.getOrNull(1)?.let { PythonStdlib.toLong(it).toInt() } ?: pool.size
                val out = mutableListOf<Any?>()
                if (r in 0..pool.size) {
                    val used = BooleanArray(pool.size)
                    val cur = mutableListOf<Any?>()
                    fun backtrack() {
                        if (out.size >= 50_000) return
                        if (cur.size == r) {
                            out.add(PyTuple(cur.toList()))
                            return
                        }
                        for (i in pool.indices) {
                            if (!used[i]) {
                                used[i] = true
                                cur.add(pool[i])
                                backtrack()
                                cur.removeAt(cur.lastIndex)
                                used[i] = false
                            }
                        }
                    }
                    backtrack()
                }
                out
            },
            "combinations" to PyBuiltin("combinations") { args, _ ->
                val pool = PythonStdlib.toIterable(args[0], 0).toList()
                val r = PythonStdlib.toLong(args[1]).toInt()
                val out = mutableListOf<Any?>()
                if (r in 0..pool.size) {
                    val cur = mutableListOf<Any?>()
                    fun backtrack(start: Int) {
                        if (out.size >= 50_000) return
                        if (cur.size == r) {
                            out.add(PyTuple(cur.toList()))
                            return
                        }
                        for (i in start until pool.size) {
                            cur.add(pool[i])
                            backtrack(i + 1)
                            cur.removeAt(cur.lastIndex)
                        }
                    }
                    backtrack(0)
                }
                out
            },
            "combinations_with_replacement" to PyBuiltin("combinations_with_replacement") { args, _ ->
                val pool = PythonStdlib.toIterable(args[0], 0).toList()
                val r = PythonStdlib.toLong(args[1]).toInt().coerceAtLeast(0)
                val out = mutableListOf<Any?>()
                val cur = mutableListOf<Any?>()
                fun backtrack(start: Int) {
                    if (out.size >= 50_000) return
                    if (cur.size == r) {
                        out.add(PyTuple(cur.toList()))
                        return
                    }
                    for (i in start until pool.size) {
                        cur.add(pool[i])
                        backtrack(i)
                        cur.removeAt(cur.lastIndex)
                    }
                }
                if (r == 0 || pool.isNotEmpty()) backtrack(0)
                out
            },
            "zip_longest" to PyBuiltin("zip_longest") { args, kwargs ->
                val fill = kwargs["fillvalue"]
                val iters = args.map { PythonStdlib.toIterable(it, 0, interp).iterator() }
                PyGenerator(object : Iterator<Any?> {
                    override fun hasNext(): Boolean = iters.any { it.hasNext() }
                    override fun next(): Any {
                        if (!hasNext()) throw NoSuchElementException("StopIteration")
                        return PyTuple(iters.map { if (it.hasNext()) it.next() else fill })
                    }
                })
            },
            "takewhile" to PyBuiltin("takewhile") { args, _ ->
                val fn = args[0]
                val iter = PythonStdlib.toIterable(args[1], 0, interp).iterator()
                PyGenerator(object : Iterator<Any?> {
                    var stopped = false
                    var prepared = false
                    var hasNextItem = false
                    var cached: Any? = null
                    private fun advance() {
                        if (prepared || stopped) return
                        prepared = true
                        hasNextItem = false
                        if (iter.hasNext()) {
                            val item = iter.next()
                            val keep = PythonStdlib.isTruthy(kotlinx.coroutines.runBlocking {
                                interp.callCallable(fn, listOf(item), emptyMap(), 0)
                            })
                            if (keep) {
                                cached = item
                                hasNextItem = true
                            } else {
                                stopped = true
                            }
                        } else {
                            stopped = true
                        }
                    }
                    override fun hasNext(): Boolean { advance(); return hasNextItem }
                    override fun next(): Any? {
                        advance()
                        if (!hasNextItem) throw NoSuchElementException("StopIteration")
                        prepared = false
                        return cached
                    }
                })
            },
            "dropwhile" to PyBuiltin("dropwhile") { args, _ ->
                val fn = args[0]
                val iter = PythonStdlib.toIterable(args[1], 0, interp).iterator()
                PyGenerator(object : Iterator<Any?> {
                    var dropping = true
                    var prepared = false
                    var hasNextItem = false
                    var cached: Any? = null
                    private fun advance() {
                        if (prepared) return
                        prepared = true
                        hasNextItem = false
                        while (iter.hasNext()) {
                            val item = iter.next()
                            if (dropping) {
                                val drop = PythonStdlib.isTruthy(kotlinx.coroutines.runBlocking {
                                    interp.callCallable(fn, listOf(item), emptyMap(), 0)
                                })
                                if (drop) continue
                                dropping = false
                            }
                            cached = item
                            hasNextItem = true
                            return
                        }
                    }
                    override fun hasNext(): Boolean { advance(); return hasNextItem }
                    override fun next(): Any? {
                        advance()
                        if (!hasNextItem) throw NoSuchElementException("StopIteration")
                        prepared = false
                        return cached
                    }
                })
            },
            "starmap" to PyBuiltin("starmap") { args, _ ->
                val fn = args[0]
                val iter = PythonStdlib.toIterable(args[1], 0, interp).iterator()
                PyGenerator(object : Iterator<Any?> {
                    override fun hasNext(): Boolean = iter.hasNext()
                    override fun next(): Any? {
                        if (!iter.hasNext()) throw NoSuchElementException("StopIteration")
                        val row = PythonStdlib.toIterable(iter.next(), 0, interp).toList()
                        return kotlinx.coroutines.runBlocking { interp.callCallable(fn, row, emptyMap(), 0) }
                    }
                })
            },
            "groupby" to PyBuiltin("groupby") { args, _ ->
                val items = PythonStdlib.toIterable(args[0], 0, interp).toList()
                val keyFn = args.getOrNull(1)
                val out = mutableListOf<PyTuple>()
                var curKey: Any? = Any()
                var curGroup = mutableListOf<Any?>()
                var started = false
                for (item in items) {
                    val k = if (keyFn != null) interp.callCallable(keyFn, listOf(item), emptyMap(), 0) else item
                    if (!started || !PythonStdlib.pyEquals(k, curKey, interp)) {
                        if (started) out.add(PyTuple(listOf(curKey, PyGenerator(curGroup))))
                        curKey = k
                        curGroup = mutableListOf(item)
                        started = true
                    } else {
                        curGroup.add(item)
                    }
                }
                if (started) out.add(PyTuple(listOf(curKey, PyGenerator(curGroup))))
                PyGenerator(out)
            }
        ))
    }

    private fun createFunctoolsModule(interp: PythonInterpreter): PyModule {
        fun makeLruWrapper(): PyBuiltin = PyBuiltin("lru_cache") { args, _ ->
            fun wrapTarget(fn: Any?): PyBuiltin {
                val cache = linkedMapOf<List<Any?>, Any?>()
                return PyBuiltin("cached_fn") { callArgs, callKw ->
                    val key = callArgs + callKw.entries.map { it.key to it.value }
                    if (cache.containsKey(key)) return@PyBuiltin cache[key]
                    val res = interp.callCallable(fn, callArgs, callKw, 0)
                    cache[key] = res
                    res
                }
            }
            val first = args.firstOrNull()
            if (first is PyFunction || first is PyBuiltin || first is PyBoundMethod) {
                wrapTarget(first)
            } else {
                PyBuiltin("decorator") { dArgs, _ -> wrapTarget(dArgs.firstOrNull()) }
            }
        }

        return PyModule("functools", linkedMapOf(
            "reduce" to PyBuiltin("reduce") { args, _ ->
                val fn = args[0]
                val items = PythonStdlib.toIterable(args[1], 0).toList()
                val hasInit = args.size >= 3
                if (items.isEmpty() && !hasInit) {
                    throw PyInterpreterException("TypeError: reduce() of empty iterable with no initial value", 0, "TypeError")
                }
                var acc = if (hasInit) args[2] else items.first()
                val startIdx = if (hasInit) 0 else 1
                for (i in startIdx until items.size) {
                    acc = interp.callCallable(fn, listOf(acc, items[i]), emptyMap(), 0)
                }
                acc
            },
            "partial" to PyBuiltin("partial") { args, kwargs ->
                val fn = args[0]
                val boundPos = args.drop(1)
                PyBuiltin("partial") { callPos, callKw ->
                    val mergedKw = linkedMapOf<String, Any?>().apply {
                        putAll(kwargs)
                        putAll(callKw)
                    }
                    interp.callCallable(fn, boundPos + callPos, mergedKw, 0)
                }
            },
            "lru_cache" to makeLruWrapper(),
            "cache" to makeLruWrapper(),
            "wraps" to PyBuiltin("wraps") { args, _ ->
                val wrapped = args.firstOrNull()
                PyBuiltin("wraps_decorator") { dArgs, _ ->
                    val wrapper = dArgs.firstOrNull()
                    if (wrapper is PyFunction && wrapped != null) {
                        when (wrapped) {
                            is PyFunction -> {
                                wrapper.customAttrs["__name__"] = wrapped.customAttrs["__name__"] ?: wrapped.name
                                wrapper.customAttrs["__doc__"] = wrapped.customAttrs["__doc__"] ?: wrapped.doc
                            }
                            is PyBuiltin -> {
                                wrapper.customAttrs["__name__"] = wrapped.name
                            }
                        }
                        wrapper.customAttrs["__wrapped__"] = wrapped
                    }
                    wrapper
                }
            },
            "cmp_to_key" to PyBuiltin("cmp_to_key") { cArgs, _ ->
                val mycmp = cArgs.firstOrNull()
                val keyCls = PyClass("K", emptyList(), linkedMapOf())
                PyBuiltin("key_wrapper") { kArgs, _ ->
                    val obj = kArgs.firstOrNull()
                    fun cmpWith(other: Any?): Long {
                        val otherObj = (other as? PyInstance)?.fields?.get("obj")
                        val res = kotlinx.coroutines.runBlocking {
                            interp.callCallable(mycmp, listOf(obj, otherObj), emptyMap(), 0)
                        }
                        return PythonStdlib.toLong(res)
                    }
                    PyInstance(keyCls, linkedMapOf(
                        "obj" to obj,
                        "__lt__" to PyBuiltin("__lt__") { oArgs, _ -> cmpWith(oArgs.firstOrNull()) < 0L },
                        "__gt__" to PyBuiltin("__gt__") { oArgs, _ -> cmpWith(oArgs.firstOrNull()) > 0L },
                        "__eq__" to PyBuiltin("__eq__") { oArgs, _ -> cmpWith(oArgs.firstOrNull()) == 0L },
                        "__le__" to PyBuiltin("__le__") { oArgs, _ -> cmpWith(oArgs.firstOrNull()) <= 0L },
                        "__ge__" to PyBuiltin("__ge__") { oArgs, _ -> cmpWith(oArgs.firstOrNull()) >= 0L },
                        "__ne__" to PyBuiltin("__ne__") { oArgs, _ -> cmpWith(oArgs.firstOrNull()) != 0L }
                    ))
                }
            }
        ))
    }

    private data class DataclassFieldSpec(
        val hasDefault: Boolean,
        val defaultValue: Any?,
        val defaultFactory: Any?
    )

    private fun createDataclassesModule(interp: PythonInterpreter): PyModule {
        val dcBuiltin = PyBuiltin("dataclass") { args, _ ->
            fun decorateClass(clsObj: Any?): Any? {
                val pyCls = clsObj as? PyClass ?: return clsObj
                if (!pyCls.members.containsKey("__init__")) {
                    val fieldSpecs = linkedMapOf<String, Pair<Boolean, Any?>>()
                    val annMap = pyCls.members["__annotations__"] as? Map<*, *>
                    annMap?.keys?.forEach { kObj ->
                        val k = kObj?.toString() ?: return@forEach
                        if (!k.startsWith("__")) {
                            fieldSpecs[k] = pyCls.members.containsKey(k) to pyCls.members[k]
                        }
                    }
                    pyCls.members.entries.forEach { (k, v) ->
                        if (!k.startsWith("__") && v !is PyFunction && v !is PyBuiltin && !fieldSpecs.containsKey(k)) {
                            fieldSpecs[k] = true to v
                        }
                    }
                    val orderedFields = fieldSpecs.entries.map { it.key to it.value }
                    pyCls.members["__init__"] = PyBuiltin("__init__") { iArgs, iKwargs ->
                        val inst = iArgs.firstOrNull() as? PyInstance ?: return@PyBuiltin null
                        val userPos = iArgs.drop(1)
                        orderedFields.forEachIndexed { idx, (k, spec) ->
                            val (hasDefault, rawDefVal) = spec
                            inst.fields[k] = when {
                                iKwargs.containsKey(k) -> iKwargs[k]
                                idx < userPos.size -> userPos[idx]
                                rawDefVal is DataclassFieldSpec -> when {
                                    rawDefVal.defaultFactory != null -> interp.callCallable(rawDefVal.defaultFactory, emptyList(), emptyMap(), 0)
                                    rawDefVal.hasDefault -> rawDefVal.defaultValue
                                    else -> throw PyInterpreterException("TypeError: ${pyCls.name}.__init__() missing 1 required positional argument: '$k'", 0, "TypeError")
                                }
                                hasDefault -> rawDefVal
                                else -> throw PyInterpreterException("TypeError: ${pyCls.name}.__init__() missing 1 required positional argument: '$k'", 0, "TypeError")
                            }
                        }
                        iKwargs.forEach { (k, v) -> if (!inst.fields.containsKey(k)) inst.fields[k] = v }
                        null
                    }
                    if (!pyCls.members.containsKey("__str__")) {
                        pyCls.members["__str__"] = PyBuiltin("__str__") { sArgs, _ ->
                            val inst = sArgs.firstOrNull() as? PyInstance ?: return@PyBuiltin ""
                            val pairs = inst.fields.entries
                                .filter { !it.key.startsWith("__") }
                                .joinToString(", ") { "${it.key}=${PythonStdlib.formatPyRepr(it.value)}" }
                            "${pyCls.name}($pairs)"
                        }
                    }
                    if (!pyCls.members.containsKey("__eq__")) {
                        val fieldNames = orderedFields.map { it.first }
                        pyCls.members["__eq__"] = PyBuiltin("__eq__") { eqArgs, _ ->
                            val self = eqArgs.getOrNull(0) as? PyInstance ?: return@PyBuiltin false
                            val other = eqArgs.getOrNull(1) as? PyInstance ?: return@PyBuiltin false
                            if (self.pyClass !== other.pyClass) return@PyBuiltin false
                            fieldNames.all { fname ->
                                PythonStdlib.pyEquals(self.fields[fname], other.fields[fname], interp)
                            }
                        }
                    }
                }
                return pyCls
            }
            val first = args.firstOrNull()
            if (first is PyClass) decorateClass(first)
            else PyBuiltin("dataclass_deco") { dArgs, _ -> decorateClass(dArgs.firstOrNull()) }
        }
        return PyModule("dataclasses", linkedMapOf(
            "dataclass" to dcBuiltin,
            "field" to PyBuiltin("field") { _, kwargs ->
                DataclassFieldSpec(
                    hasDefault = kwargs.containsKey("default"),
                    defaultValue = kwargs["default"],
                    defaultFactory = kwargs["default_factory"]
                )
            },
            "asdict" to PyBuiltin("asdict") { args, _ ->
                val inst = args.firstOrNull() as? PyInstance
                linkedMapOf<Any?, Any?>().apply {
                    inst?.fields?.forEach { (k, v) -> if (!k.startsWith("__")) put(k, v) }
                }
            },
            "astuple" to PyBuiltin("astuple") { args, _ ->
                val inst = args.firstOrNull() as? PyInstance
                PyTuple(inst?.fields?.entries?.filter { !it.key.startsWith("__") }?.map { it.value } ?: emptyList())
            },
            "is_dataclass" to PyBuiltin("is_dataclass") { args, _ ->
                val o = args.firstOrNull()
                o is PyInstance || o is PyClass
            },
            "fields" to PyBuiltin("fields") { args, _ ->
                val o = args.firstOrNull()
                val fieldsMap = (o as? PyInstance)?.fields ?: (o as? PyClass)?.members ?: emptyMap<String, Any?>()
                fieldsMap.keys.filter { !it.startsWith("__") }.map {
                    PyInstance(PyClass("Field", emptyList(), linkedMapOf()), linkedMapOf("name" to it))
                }.toMutableList()
            },
            "replace" to PyBuiltin("replace") { args, kwargs ->
                val inst = args.firstOrNull() as? PyInstance ?: return@PyBuiltin null
                val newFields = linkedMapOf<String, Any?>()
                newFields.putAll(inst.fields)
                newFields.putAll(kwargs)
                PyInstance(inst.pyClass, newFields)
            },
            "MISSING" to PyClass("MISSING", emptyList(), linkedMapOf())
        ))
    }

    private fun createEnumModule(): PyModule {
        val enumCls = PyClass("Enum", emptyList(), linkedMapOf())
        val intEnumCls = PyClass("IntEnum", listOf(enumCls), linkedMapOf())
        var autoCounter = 1L
        return PyModule("enum", linkedMapOf(
            "Enum" to enumCls,
            "IntEnum" to intEnumCls,
            "auto" to PyBuiltin("auto") { _, _ -> autoCounter++ }
        ))
    }

    private fun createContextlibModule(interp: PythonInterpreter): PyModule {
        val suppressCls = PyClass("suppress", emptyList(), linkedMapOf())
        return PyModule("contextlib", linkedMapOf(
            "suppress" to PyBuiltin("suppress") { _, _ ->
                PyInstance(suppressCls, linkedMapOf(
                    "__enter__" to PyBuiltin("__enter__") { _, _ -> null },
                    "__exit__" to PyBuiltin("__exit__") { _, _ -> true }
                ))
            },
            "nullcontext" to PyBuiltin("nullcontext") { args, _ ->
                val enterRes = args.firstOrNull()
                PyInstance(suppressCls, linkedMapOf(
                    "__enter__" to PyBuiltin("__enter__") { _, _ -> enterRes },
                    "__exit__" to PyBuiltin("__exit__") { _, _ -> false }
                ))
            },
            "closing" to PyBuiltin("closing") { args, _ ->
                val thing = args.firstOrNull()
                PyInstance(suppressCls, linkedMapOf(
                    "__enter__" to PyBuiltin("__enter__") { _, _ -> thing },
                    "__exit__" to PyBuiltin("__exit__") { _, _ ->
                        val closeFn = when (thing) {
                            is PyInstance -> thing.fields["close"] ?: thing.pyClass.members["close"]
                            is PyModule -> thing.members["close"]
                            else -> null
                        }
                        if (closeFn != null) {
                            val callArgs = if (closeFn is PyFunction && thing is PyInstance) listOf(thing) else emptyList()
                            interp.callCallable(closeFn, callArgs, emptyMap(), 0)
                        }
                        false
                    }
                ))
            },
            "contextmanager" to PyBuiltin("contextmanager") { args, _ ->
                val fn = args.firstOrNull()
                PyBuiltin("cm_factory") { cArgs, cKw ->
                    val gen = interp.callCallable(fn, cArgs, cKw, 0) as? PyGenerator
                    PyInstance(suppressCls, linkedMapOf(
                        "__enter__" to PyBuiltin("__enter__") { _, _ -> gen?.nextOrNull()?.second },
                        "__exit__" to PyBuiltin("__exit__") { _, _ -> gen?.nextOrNull(); false }
                    ))
                }
            }
        ))
    }

    private fun createIoModule(): PyModule {
        val sioCls = PyClass("StringIO", emptyList(), linkedMapOf())
        val bioCls = PyClass("BytesIO", emptyList(), linkedMapOf())
        return PyModule("io", linkedMapOf(
            "StringIO" to PyBuiltin("StringIO") { args, _ ->
                val sb = StringBuilder(args.firstOrNull()?.toString() ?: "")
                var pos = 0
                PyInstance(sioCls, linkedMapOf(
                    "write" to PyBuiltin("write") { wArgs, _ ->
                        val s = wArgs.firstOrNull()?.toString() ?: ""
                        if (pos >= sb.length) {
                            sb.append(s)
                            pos = sb.length
                        } else {
                            val end = (pos + s.length).coerceAtMost(sb.length)
                            sb.replace(pos, end, s.substring(0, (end - pos).coerceAtMost(s.length)))
                            if (pos + s.length > sb.length) sb.append(s.substring(end - pos))
                            pos += s.length
                        }
                        s.length.toLong()
                    },
                    "getvalue" to PyBuiltin("getvalue") { _, _ -> sb.toString() },
                    "tell" to PyBuiltin("tell") { _, _ -> pos.toLong() },
                    "read" to PyBuiltin("read") { rArgs, _ ->
                        val size = rArgs.firstOrNull()?.let { PythonStdlib.toLong(it).toInt() } ?: -1
                        val rest = when {
                            pos >= sb.length -> ""
                            size < 0 -> sb.substring(pos).also { pos = sb.length }
                            else -> {
                                val end = (pos + size).coerceAtMost(sb.length)
                                sb.substring(pos, end).also { pos = end }
                            }
                        }
                        rest
                    },
                    "readline" to PyBuiltin("readline") { _, _ ->
                        if (pos >= sb.length) return@PyBuiltin ""
                        val nlIdx = sb.indexOf("\n", pos)
                        val end = if (nlIdx == -1) sb.length else nlIdx + 1
                        sb.substring(pos, end).also { pos = end }
                    },
                    "readlines" to PyBuiltin("readlines") { _, _ ->
                        val out = mutableListOf<Any?>()
                        while (pos < sb.length) {
                            val nlIdx = sb.indexOf("\n", pos)
                            val end = if (nlIdx == -1) sb.length else nlIdx + 1
                            out.add(sb.substring(pos, end))
                            pos = end
                        }
                        out
                    },
                    "seek" to PyBuiltin("seek") { sArgs, _ ->
                        pos = PythonStdlib.toLong(sArgs.firstOrNull()).toInt().coerceIn(0, sb.length)
                        pos.toLong()
                    },
                    "close" to PyBuiltin("close") { _, _ -> null },
                    "__enter__" to PyBuiltin("__enter__") { _, _ -> null },
                    "__exit__" to PyBuiltin("__exit__") { _, _ -> false }
                ))
            },
            "BytesIO" to PyBuiltin("BytesIO") { args, _ ->
                val buf = mutableListOf<Byte>()
                val initArg = args.firstOrNull()
                val initBytes = when (initArg) {
                    is PyBytes -> initArg.bytes
                    is PyByteArray -> initArg.toByteArray()
                    null -> ByteArray(0)
                    else -> initArg.toString().toByteArray(Charsets.UTF_8)
                }
                initBytes.forEach { buf.add(it) }
                var pos = 0
                PyInstance(bioCls, linkedMapOf(
                    "write" to PyBuiltin("write") { wArgs, _ ->
                        val raw = when (val a = wArgs.firstOrNull()) {
                            is PyBytes -> a.bytes
                            is PyByteArray -> a.toByteArray()
                            null -> ByteArray(0)
                            else -> a.toString().toByteArray(Charsets.UTF_8)
                        }
                        for (b in raw) {
                            if (pos < buf.size) buf[pos] = b else buf.add(b)
                            pos++
                        }
                        raw.size.toLong()
                    },
                    "read" to PyBuiltin("read") { rArgs, _ ->
                        val size = rArgs.firstOrNull()?.let { PythonStdlib.toLong(it).toInt() } ?: -1
                        if (pos >= buf.size) return@PyBuiltin PyBytes(ByteArray(0))
                        val end = if (size < 0) buf.size else (pos + size).coerceAtMost(buf.size)
                        val out = buf.subList(pos, end).toByteArray()
                        pos = end
                        PyBytes(out)
                    },
                    "readline" to PyBuiltin("readline") { _, _ ->
                        if (pos >= buf.size) return@PyBuiltin PyBytes(ByteArray(0))
                        var end = pos
                        while (end < buf.size) {
                            val b = buf[end++]
                            if (b == '\n'.code.toByte()) break
                        }
                        val out = buf.subList(pos, end).toByteArray()
                        pos = end
                        PyBytes(out)
                    },
                    "seek" to PyBuiltin("seek") { sArgs, _ ->
                        pos = PythonStdlib.toLong(sArgs.firstOrNull()).toInt().coerceAtLeast(0)
                        pos.toLong()
                    },
                    "tell" to PyBuiltin("tell") { _, _ -> pos.toLong() },
                    "getvalue" to PyBuiltin("getvalue") { _, _ -> PyBytes(buf.toByteArray()) },
                    "close" to PyBuiltin("close") { _, _ -> null }
                ))
            }
        ))
    }

    private fun createHeapqModule(): PyModule {
        return PyModule("heapq", linkedMapOf(
            "heapify" to PyBuiltin("heapify") { args, _ ->
                @Suppress("UNCHECKED_CAST")
                val list = args.firstOrNull() as? MutableList<Any?> ?: return@PyBuiltin null
                list.sortWith { a, b -> PythonStdlib.compareValues(a, b) }
                null
            },
            "heappush" to PyBuiltin("heappush") { args, _ ->
                @Suppress("UNCHECKED_CAST")
                val list = args[0] as? MutableList<Any?> ?: return@PyBuiltin null
                list.add(args[1])
                list.sortWith { a, b -> PythonStdlib.compareValues(a, b) }
                null
            },
            "heappop" to PyBuiltin("heappop") { args, _ ->
                @Suppress("UNCHECKED_CAST")
                val list = args[0] as? MutableList<Any?> ?: throw PyInterpreterException("IndexError: pop from empty heap", 0, "IndexError")
                if (list.isEmpty()) throw PyInterpreterException("IndexError: index out of range", 0, "IndexError")
                list.removeAt(0)
            },
            "heappushpop" to PyBuiltin("heappushpop") { args, _ ->
                @Suppress("UNCHECKED_CAST")
                val list = args[0] as? MutableList<Any?> ?: return@PyBuiltin args.getOrNull(1)
                val item = args[1]
                if (list.isNotEmpty() && PythonStdlib.compareValues(list[0], item) < 0) {
                    val out = list[0]
                    list[0] = item
                    list.sortWith { a, b -> PythonStdlib.compareValues(a, b) }
                    out
                } else item
            },
            "heapreplace" to PyBuiltin("heapreplace") { args, _ ->
                @Suppress("UNCHECKED_CAST")
                val list = args[0] as? MutableList<Any?> ?: throw PyInterpreterException("IndexError: index out of range", 0, "IndexError")
                if (list.isEmpty()) throw PyInterpreterException("IndexError: index out of range", 0, "IndexError")
                val out = list[0]
                list[0] = args[1]
                list.sortWith { a, b -> PythonStdlib.compareValues(a, b) }
                out
            },
            "nlargest" to PyBuiltin("nlargest") { args, _ ->
                val n = PythonStdlib.toLong(args[0]).toInt().coerceAtLeast(0)
                PythonStdlib.toIterable(args[1], 0).sortedWith { a, b -> PythonStdlib.compareValues(b, a) }.take(n).toMutableList()
            },
            "nsmallest" to PyBuiltin("nsmallest") { args, _ ->
                val n = PythonStdlib.toLong(args[0]).toInt().coerceAtLeast(0)
                PythonStdlib.toIterable(args[1], 0).sortedWith { a, b -> PythonStdlib.compareValues(a, b) }.take(n).toMutableList()
            }
        ))
    }

    private fun createBisectModule(): PyModule {
        fun bisectLeft(list: List<Any?>, x: Any?, lo: Int = 0, hi: Int = list.size): Int {
            var l = lo.coerceIn(0, list.size)
            var r = hi.coerceIn(l, list.size)
            while (l < r) {
                val mid = (l + r) ushr 1
                if (PythonStdlib.compareValues(list[mid], x) < 0) l = mid + 1 else r = mid
            }
            return l
        }
        fun bisectRight(list: List<Any?>, x: Any?, lo: Int = 0, hi: Int = list.size): Int {
            var l = lo.coerceIn(0, list.size)
            var r = hi.coerceIn(l, list.size)
            while (l < r) {
                val mid = (l + r) ushr 1
                if (PythonStdlib.compareValues(x, list[mid]) < 0) r = mid else l = mid + 1
            }
            return l
        }
        return PyModule("bisect", linkedMapOf(
            "bisect_left" to PyBuiltin("bisect_left") { args, _ ->
                @Suppress("UNCHECKED_CAST")
                val list = (args[0] as? List<Any?>) ?: PythonStdlib.toIterable(args[0], 0).toList()
                bisectLeft(list, args[1]).toLong()
            },
            "bisect_right" to PyBuiltin("bisect_right") { args, _ ->
                val list = (args[0] as? List<*>) ?: PythonStdlib.toIterable(args[0], 0).toList()
                bisectRight(list, args[1]).toLong()
            },
            "bisect" to PyBuiltin("bisect") { args, _ ->
                val list = (args[0] as? List<*>) ?: PythonStdlib.toIterable(args[0], 0).toList()
                bisectRight(list, args[1]).toLong()
            },
            "insort_left" to PyBuiltin("insort_left") { args, _ ->
                @Suppress("UNCHECKED_CAST")
                val list = args[0] as? MutableList<Any?> ?: return@PyBuiltin null
                val pos = bisectLeft(list, args[1])
                list.add(pos, args[1])
                null
            },
            "insort_right" to PyBuiltin("insort_right") { args, _ ->
                @Suppress("UNCHECKED_CAST")
                val list = args[0] as? MutableList<Any?> ?: return@PyBuiltin null
                val pos = bisectRight(list, args[1])
                list.add(pos, args[1])
                null
            },
            "insort" to PyBuiltin("insort") { args, _ ->
                @Suppress("UNCHECKED_CAST")
                val list = args[0] as? MutableList<Any?> ?: return@PyBuiltin null
                val pos = bisectRight(list, args[1])
                list.add(pos, args[1])
                null
            }
        ))
    }

    private fun createCopyModule(): PyModule {
        fun deepCopyValue(v: Any?): Any? = when (v) {
            is MutableList<*> -> v.map { deepCopyValue(it) }.toMutableList()
            is PyTuple -> PyTuple(v.items.map { deepCopyValue(it) })
            is PySet -> PySet(LinkedHashSet(v.items.map { deepCopyValue(it) }))
            is Map<*, *> -> linkedMapOf<Any?, Any?>().apply {
                v.forEach { (k, valItem) -> put(deepCopyValue(k), deepCopyValue(valItem)) }
            }
            is PyInstance -> PyInstance(v.pyClass, LinkedHashMap(v.fields.mapValues { deepCopyValue(it.value) }))
            else -> v
        }
        return PyModule("copy", linkedMapOf(
            "copy" to PyBuiltin("copy") { args, _ ->
                when (val v = args.firstOrNull()) {
                    is MutableList<*> -> v.toMutableList()
                    is Map<*, *> -> LinkedHashMap(v)
                    is PySet -> PySet(LinkedHashSet(v.items))
                    else -> v
                }
            },
            "deepcopy" to PyBuiltin("deepcopy") { args, _ -> deepCopyValue(args.firstOrNull()) }
        ))
    }

    private fun createPprintModule(interp: PythonInterpreter): PyModule {
        return PyModule("pprint", linkedMapOf(
            "pformat" to PyBuiltin("pformat") { args, _ -> PythonStdlib.formatPyRepr(args.firstOrNull()) },
            "pprint" to PyBuiltin("pprint") { args, _ ->
                interp.emitPrint(PythonStdlib.formatPyRepr(args.firstOrNull()), false)
                null
            }
        ))
    }

    private fun createDecimalModule(): PyModule {
        val decCls = PyClass("Decimal", emptyList(), linkedMapOf())
        fun toBigDecimalOrNull(v: Any?): BigDecimal? = when (v) {
            is PyInstance -> v.fields["_bd"] as? BigDecimal
            is Long -> BigDecimal.valueOf(v)
            is Int -> BigDecimal.valueOf(v.toLong())
            is Boolean -> if (v) BigDecimal.ONE else BigDecimal.ZERO
            is Double -> if (v.isFinite()) BigDecimal(v) else null
            is Float -> if (v.isFinite()) BigDecimal(v.toDouble()) else null
            is String -> v.trim().toBigDecimalOrNull()
            else -> null
        }
        fun coerceDecimal(v: Any?): BigDecimal = when (v) {
            is PyInstance -> (v.fields["_bd"] as? BigDecimal)
                ?: throw PyInterpreterException("TypeError: unsupported operand type for Decimal", 0, "TypeError")
            is Long -> BigDecimal.valueOf(v)
            is Int -> BigDecimal.valueOf(v.toLong())
            is Boolean -> if (v) BigDecimal.ONE else BigDecimal.ZERO
            is String -> v.trim().toBigDecimalOrNull()
                ?: throw PyInterpreterException("ValueError: Invalid literal for Decimal: '$v'", 0, "ValueError")
            else -> throw PyInterpreterException("TypeError: conversion from ${PythonStdlib.pyTypeName(v)} to Decimal is not supported", 0, "TypeError")
        }
        fun makeDecimal(bd: BigDecimal): PyInstance = PyInstance(
            decCls,
            linkedMapOf(
                "_bd" to bd,
                "__str__" to PyBuiltin("__str__") { _, _ -> bd.toPlainString() },
                "__repr__" to PyBuiltin("__repr__") { _, _ -> "Decimal('${bd.toPlainString()}')" },
                "__bool__" to PyBuiltin("__bool__") { _, _ -> bd.compareTo(BigDecimal.ZERO) != 0 },
                "__int__" to PyBuiltin("__int__") { _, _ -> bd.toLong() },
                "__float__" to PyBuiltin("__float__") { _, _ -> bd.toDouble() },
                "__neg__" to PyBuiltin("__neg__") { _, _ -> makeDecimal(bd.negate()) },
                "__pos__" to PyBuiltin("__pos__") { _, _ -> makeDecimal(bd) },
                "__abs__" to PyBuiltin("__abs__") { _, _ -> makeDecimal(bd.abs()) },
                "__add__" to PyBuiltin("__add__") { args, _ -> makeDecimal(bd.add(coerceDecimal(args[0]), MathContext.DECIMAL128)) },
                "__radd__" to PyBuiltin("__radd__") { args, _ -> makeDecimal(coerceDecimal(args[0]).add(bd, MathContext.DECIMAL128)) },
                "__sub__" to PyBuiltin("__sub__") { args, _ -> makeDecimal(bd.subtract(coerceDecimal(args[0]), MathContext.DECIMAL128)) },
                "__rsub__" to PyBuiltin("__rsub__") { args, _ -> makeDecimal(coerceDecimal(args[0]).subtract(bd, MathContext.DECIMAL128)) },
                "__mul__" to PyBuiltin("__mul__") { args, _ -> makeDecimal(bd.multiply(coerceDecimal(args[0]), MathContext.DECIMAL128)) },
                "__rmul__" to PyBuiltin("__rmul__") { args, _ -> makeDecimal(coerceDecimal(args[0]).multiply(bd, MathContext.DECIMAL128)) },
                "__truediv__" to PyBuiltin("__truediv__") { args, _ ->
                    val other = coerceDecimal(args[0])
                    if (other.compareTo(BigDecimal.ZERO) == 0) throw PyInterpreterException("ZeroDivisionError: division by zero", 0, "ZeroDivisionError")
                    makeDecimal(bd.divide(other, MathContext.DECIMAL128))
                },
                "__floordiv__" to PyBuiltin("__floordiv__") { args, _ ->
                    val other = coerceDecimal(args[0])
                    if (other.compareTo(BigDecimal.ZERO) == 0) throw PyInterpreterException("ZeroDivisionError: division by zero", 0, "ZeroDivisionError")
                    makeDecimal(bd.divideToIntegralValue(other, MathContext.DECIMAL128))
                },
                "__mod__" to PyBuiltin("__mod__") { args, _ ->
                    val other = coerceDecimal(args[0])
                    if (other.compareTo(BigDecimal.ZERO) == 0) throw PyInterpreterException("ZeroDivisionError: division by zero", 0, "ZeroDivisionError")
                    makeDecimal(bd.remainder(other, MathContext.DECIMAL128))
                },
                "__eq__" to PyBuiltin("__eq__") { args, _ ->
                    val other = toBigDecimalOrNull(args.firstOrNull()) ?: return@PyBuiltin false
                    bd.compareTo(other) == 0
                },
                "__ne__" to PyBuiltin("__ne__") { args, _ ->
                    val other = toBigDecimalOrNull(args.firstOrNull()) ?: return@PyBuiltin true
                    bd.compareTo(other) != 0
                },
                "__lt__" to PyBuiltin("__lt__") { args, _ ->
                    val other = toBigDecimalOrNull(args.firstOrNull())
                        ?: throw PyInterpreterException("TypeError: '<' not supported between Decimal and ${PythonStdlib.pyTypeName(args.firstOrNull())}", 0, "TypeError")
                    bd.compareTo(other) < 0
                },
                "__le__" to PyBuiltin("__le__") { args, _ ->
                    val other = toBigDecimalOrNull(args.firstOrNull())
                        ?: throw PyInterpreterException("TypeError: '<=' not supported between Decimal and ${PythonStdlib.pyTypeName(args.firstOrNull())}", 0, "TypeError")
                    bd.compareTo(other) <= 0
                },
                "__gt__" to PyBuiltin("__gt__") { args, _ ->
                    val other = toBigDecimalOrNull(args.firstOrNull())
                        ?: throw PyInterpreterException("TypeError: '>' not supported between Decimal and ${PythonStdlib.pyTypeName(args.firstOrNull())}", 0, "TypeError")
                    bd.compareTo(other) > 0
                },
                "__ge__" to PyBuiltin("__ge__") { args, _ ->
                    val other = toBigDecimalOrNull(args.firstOrNull())
                        ?: throw PyInterpreterException("TypeError: '>=' not supported between Decimal and ${PythonStdlib.pyTypeName(args.firstOrNull())}", 0, "TypeError")
                    bd.compareTo(other) >= 0
                },
                "normalize" to PyBuiltin("normalize") { _, _ -> makeDecimal(bd.stripTrailingZeros()) },
                "quantize" to PyBuiltin("quantize") { args, _ ->
                    val exp = coerceDecimal(args.firstOrNull() ?: "1")
                    makeDecimal(bd.setScale(exp.scale(), java.math.RoundingMode.HALF_EVEN))
                }
            )
        )
        return PyModule("decimal", linkedMapOf(
            "Decimal" to PyBuiltin("Decimal") { args, _ ->
                val v = args.firstOrNull()
                val bd = when (v) {
                    null -> BigDecimal.ZERO
                    is PyInstance -> (v.fields["_bd"] as? BigDecimal) ?: BigDecimal(v.toString())
                    is Double -> BigDecimal(v)
                    is Float -> BigDecimal(v.toDouble())
                    is Long -> BigDecimal.valueOf(v)
                    is Int -> BigDecimal.valueOf(v.toLong())
                    else -> BigDecimal(v.toString().trim())
                }
                makeDecimal(bd)
            },
            "getcontext" to PyBuiltin("getcontext") { _, _ -> linkedMapOf<Any?, Any?>("prec" to 28L) }
        ))
    }

    private fun createFractionsModule(): PyModule {
        fun gcdLong(a: Long, b: Long): Long {
            var x = kotlin.math.abs(a)
            var y = kotlin.math.abs(b)
            while (y != 0L) {
                val t = y; y = x % y; x = t
            }
            return if (x == 0L) 1L else x
        }
        val fracCls = PyClass("Fraction", emptyList(), linkedMapOf())
        fun extractFracParts(v: Any?): Pair<Long, Long>? = when (v) {
            is PyInstance -> {
                val num = (v.fields["numerator"] as? Number)?.toLong()
                val den = (v.fields["denominator"] as? Number)?.toLong()
                if (num != null && den != null) num to den else null
            }
            is Long -> v to 1L
            is Int -> v.toLong() to 1L
            is Boolean -> (if (v) 1L else 0L) to 1L
            else -> null
        }
        fun makeFrac(num: Long, den: Long): PyInstance {
            if (den == 0L) throw PyInterpreterException("ZeroDivisionError: Fraction($num, 0)", 0, "ZeroDivisionError")
            val sign = if (den < 0) -1L else 1L
            val g = gcdLong(num, den)
            val n = (num * sign) / g
            val d = kotlin.math.abs(den) / g
            return PyInstance(
                fracCls,
                linkedMapOf(
                    "numerator" to n,
                    "denominator" to d,
                    "__str__" to PyBuiltin("__str__") { _, _ -> if (d == 1L) "$n" else "$n/$d" },
                    "__repr__" to PyBuiltin("__repr__") { _, _ -> "Fraction($n, $d)" },
                    "__bool__" to PyBuiltin("__bool__") { _, _ -> n != 0L },
                    "__int__" to PyBuiltin("__int__") { _, _ -> n / d },
                    "__float__" to PyBuiltin("__float__") { _, _ -> n.toDouble() / d.toDouble() },
                    "__neg__" to PyBuiltin("__neg__") { _, _ -> makeFrac(-n, d) },
                    "__pos__" to PyBuiltin("__pos__") { _, _ -> makeFrac(n, d) },
                    "__abs__" to PyBuiltin("__abs__") { _, _ -> makeFrac(kotlin.math.abs(n), d) },
                    "__add__" to PyBuiltin("__add__") { args, _ ->
                        val (on, od) = extractFracParts(args[0]) ?: (PythonStdlib.toLong(args[0]) to 1L)
                        makeFrac(n * od + on * d, d * od)
                    },
                    "__radd__" to PyBuiltin("__radd__") { args, _ ->
                        val (on, od) = extractFracParts(args[0]) ?: (PythonStdlib.toLong(args[0]) to 1L)
                        makeFrac(on * d + n * od, d * od)
                    },
                    "__sub__" to PyBuiltin("__sub__") { args, _ ->
                        val (on, od) = extractFracParts(args[0]) ?: (PythonStdlib.toLong(args[0]) to 1L)
                        makeFrac(n * od - on * d, d * od)
                    },
                    "__rsub__" to PyBuiltin("__rsub__") { args, _ ->
                        val (on, od) = extractFracParts(args[0]) ?: (PythonStdlib.toLong(args[0]) to 1L)
                        makeFrac(on * d - n * od, d * od)
                    },
                    "__mul__" to PyBuiltin("__mul__") { args, _ ->
                        val (on, od) = extractFracParts(args[0]) ?: (PythonStdlib.toLong(args[0]) to 1L)
                        makeFrac(n * on, d * od)
                    },
                    "__rmul__" to PyBuiltin("__rmul__") { args, _ ->
                        val (on, od) = extractFracParts(args[0]) ?: (PythonStdlib.toLong(args[0]) to 1L)
                        makeFrac(on * n, d * od)
                    },
                    "__truediv__" to PyBuiltin("__truediv__") { args, _ ->
                        val (on, od) = extractFracParts(args[0]) ?: (PythonStdlib.toLong(args[0]) to 1L)
                        makeFrac(n * od, d * on)
                    },
                    "__eq__" to PyBuiltin("__eq__") { args, _ ->
                        val other = args.firstOrNull()
                        if (other is Double || other is Float) {
                            (n.toDouble() / d.toDouble()) == (other as Number).toDouble()
                        } else {
                            val (on, od) = extractFracParts(other) ?: return@PyBuiltin false
                            n * od == on * d
                        }
                    },
                    "__lt__" to PyBuiltin("__lt__") { args, _ ->
                        val (on, od) = extractFracParts(args.firstOrNull()) ?: return@PyBuiltin false
                        n * od < on * d
                    },
                    "__le__" to PyBuiltin("__le__") { args, _ ->
                        val (on, od) = extractFracParts(args.firstOrNull()) ?: return@PyBuiltin false
                        n * od <= on * d
                    },
                    "__gt__" to PyBuiltin("__gt__") { args, _ ->
                        val (on, od) = extractFracParts(args.firstOrNull()) ?: return@PyBuiltin false
                        n * od > on * d
                    },
                    "__ge__" to PyBuiltin("__ge__") { args, _ ->
                        val (on, od) = extractFracParts(args.firstOrNull()) ?: return@PyBuiltin false
                        n * od >= on * d
                    },
                    "limit_denominator" to PyBuiltin("limit_denominator") { args, kwargs ->
                        val maxDen = (kwargs["max_denominator"] ?: args.firstOrNull())?.let { PythonStdlib.toLong(it) } ?: 1_000_000L
                        if (d <= maxDen) return@PyBuiltin makeFrac(n, d)
                        var p0 = 0L; var q0 = 1L; var p1 = 1L; var q1 = 0L
                        var curN = kotlin.math.abs(n); var curD = d
                        while (true) {
                            val a = curN / curD
                            val q2 = q0 + a * q1
                            if (q2 > maxDen) break
                            val p2 = p0 + a * p1
                            p0 = p1; q0 = q1; p1 = p2; q1 = q2
                            val rem = curN - a * curD
                            if (rem == 0L) break
                            curN = curD; curD = rem
                        }
                        val k = (maxDen - q0) / q1
                        val b1N = p0 + k * p1; val b1D = q0 + k * q1
                        val absVal = kotlin.math.abs(n).toDouble() / d.toDouble()
                        val err1 = kotlin.math.abs(b1N.toDouble() / b1D.toDouble() - absVal)
                        val err2 = kotlin.math.abs(p1.toDouble() / q1.toDouble() - absVal)
                        val sign = if (n < 0L) -1L else 1L
                        if (err2 <= err1) makeFrac(sign * p1, q1) else makeFrac(sign * b1N, b1D)
                    }
                )
            )
        }
        return PyModule("fractions", linkedMapOf(
            "Fraction" to PyBuiltin("Fraction") { args, _ ->
                if (args.size == 1 && args[0] is String) {
                    val s = (args[0] as String).trim()
                    if ('/' in s) {
                        val (ns, ds) = s.split('/', limit = 2)
                        makeFrac(ns.trim().toLong(), ds.trim().toLong())
                    } else if ('.' in s) {
                        val neg = s.startsWith("-")
                        val clean = s.removePrefix("-").removePrefix("+")
                        val (intP, fracP) = clean.split('.', limit = 2)
                        val den = Math.pow(10.0, fracP.length.toDouble()).toLong()
                        val num = ((intP.ifEmpty { "0" } + fracP).toLong()) * (if (neg) -1L else 1L)
                        makeFrac(num, den)
                    } else {
                        makeFrac(s.toLong(), 1L)
                    }
                } else {
                    val a = PythonStdlib.toLong(args.getOrNull(0) ?: 0L)
                    val b = args.getOrNull(1)?.let { PythonStdlib.toLong(it) } ?: 1L
                    makeFrac(a, b)
                }
            }
        ))
    }

    private fun createCmathModule(): PyModule {
        fun extractComplexParts(v: Any?): Pair<Double, Double> = when (v) {
            is PyComplex -> v.real to v.imag
            is PyInstance -> {
                val re = (v.fields["real"] as? Number)?.toDouble() ?: 0.0
                val im = (v.fields["imag"] as? Number)?.toDouble() ?: 0.0
                re to im
            }
            else -> PythonStdlib.toDouble(v) to 0.0
        }
        return PyModule("cmath", linkedMapOf(
            "pi" to PI,
            "e" to kotlin.math.E,
            "tau" to 2.0 * PI,
            "inf" to Double.POSITIVE_INFINITY,
            "nan" to Double.NaN,
            "infj" to PyComplex(0.0, Double.POSITIVE_INFINITY),
            "nanj" to PyComplex(0.0, Double.NaN),
            "sqrt" to PyBuiltin("sqrt") { args, _ ->
                val (a, b) = extractComplexParts(args.firstOrNull())
                val r = hypot(a, b)
                val u = sqrt((r + a) / 2.0)
                val v = (if (b < 0) -1.0 else 1.0) * sqrt(((r - a) / 2.0).coerceAtLeast(0.0))
                PyComplex(u, v)
            },
            "phase" to PyBuiltin("phase") { args, _ ->
                val (re, im) = extractComplexParts(args.firstOrNull())
                atan2(im, re)
            },
            "polar" to PyBuiltin("polar") { args, _ ->
                val (re, im) = extractComplexParts(args.firstOrNull())
                PyTuple(listOf(hypot(re, im), atan2(im, re)))
            },
            "rect" to PyBuiltin("rect") { args, _ ->
                val r = PythonStdlib.toDouble(args.getOrNull(0))
                val phi = PythonStdlib.toDouble(args.getOrNull(1))
                PyComplex(r * cos(phi), r * sin(phi))
            },
            "exp" to PyBuiltin("exp") { args, _ ->
                val (re, im) = extractComplexParts(args.firstOrNull())
                val ex = exp(re)
                PyComplex(ex * cos(im), ex * sin(im))
            },
            "log" to PyBuiltin("log") { args, _ ->
                val (re, im) = extractComplexParts(args.firstOrNull())
                val base = args.getOrNull(1)?.let { ln(PythonStdlib.toDouble(it)) }
                val lre = ln(hypot(re, im))
                val lim = atan2(im, re)
                if (base != null) {
                    PyComplex(lre / base, lim / base)
                } else {
                    PyComplex(lre, lim)
                }
            },
            "sin" to PyBuiltin("sin") { args, _ ->
                val (x, y) = extractComplexParts(args.firstOrNull())
                PyComplex(sin(x) * cosh(y), cos(x) * sinh(y))
            },
            "cos" to PyBuiltin("cos") { args, _ ->
                val (x, y) = extractComplexParts(args.firstOrNull())
                PyComplex(cos(x) * cosh(y), -sin(x) * sinh(y))
            }
        ))
    }

    private fun createUuidModule(): PyModule {
        val uuidCls = PyClass("UUID", emptyList(), linkedMapOf())
        fun wrapUuid(u: UUID): PyInstance = PyInstance(
            uuidCls,
            linkedMapOf(
                "hex" to u.toString().replace("-", ""),
                "int" to u.mostSignificantBits,
                "bytes" to PyBytes(java.nio.ByteBuffer.allocate(16).putLong(u.mostSignificantBits).putLong(u.leastSignificantBits).array()),
                "__str__" to PyBuiltin("__str__") { _, _ -> u.toString() },
                "__repr__" to PyBuiltin("__repr__") { _, _ -> "UUID('$u')" },
                "__eq__" to PyBuiltin("__eq__") { a, _ ->
                    val other = a.firstOrNull() as? PyInstance
                    other?.pyClass === uuidCls && other.fields["hex"] == u.toString().replace("-", "")
                }
            )
        )
        fun uuid5(ns: UUID, name: String): UUID {
            val md = java.security.MessageDigest.getInstance("SHA-1")
            val nsBytes = java.nio.ByteBuffer.allocate(16).putLong(ns.mostSignificantBits).putLong(ns.leastSignificantBits).array()
            md.update(nsBytes)
            md.update(name.toByteArray(Charsets.UTF_8))
            val hash = md.digest()
            hash[6] = ((hash[6].toInt() and 0x0F) or 0x50).toByte()
            hash[8] = ((hash[8].toInt() and 0x3F) or 0x80).toByte()
            val bb = java.nio.ByteBuffer.wrap(hash, 0, 16)
            return UUID(bb.long, bb.long)
        }
        return PyModule("uuid", linkedMapOf(
            "NAMESPACE_DNS" to wrapUuid(UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8")),
            "NAMESPACE_URL" to wrapUuid(UUID.fromString("6ba7b811-9dad-11d1-80b4-00c04fd430c8")),
            "NAMESPACE_OID" to wrapUuid(UUID.fromString("6ba7b812-9dad-11d1-80b4-00c04fd430c8")),
            "NAMESPACE_X500" to wrapUuid(UUID.fromString("6ba7b814-9dad-11d1-80b4-00c04fd430c8")),
            "uuid4" to PyBuiltin("uuid4") { _, _ -> wrapUuid(UUID.randomUUID()) },
            "uuid1" to PyBuiltin("uuid1") { _, _ -> wrapUuid(UUID.randomUUID()) },
            "uuid5" to PyBuiltin("uuid5") { args, _ ->
                val nsInst = args.getOrNull(0) as? PyInstance
                val nsUuid = nsInst?.let { UUID.fromString(it.fields["__str__"]?.let { fn ->
                    val h = it.fields["hex"].toString()
                    "${h.substring(0,8)}-${h.substring(8,12)}-${h.substring(12,16)}-${h.substring(16,20)}-${h.substring(20)}"
                } ?: "6ba7b810-9dad-11d1-80b4-00c04fd430c8") }
                    ?: UUID.fromString(args.getOrNull(0)?.toString() ?: "6ba7b810-9dad-11d1-80b4-00c04fd430c8")
                wrapUuid(uuid5(nsUuid, args.getOrNull(1)?.toString() ?: ""))
            },
            "UUID" to PyBuiltin("UUID") { args, _ -> wrapUuid(UUID.fromString(args.first().toString())) }
        ))
    }

    private fun createGlobModule(workspaceDir: File?, sandboxed: Boolean = false): PyModule {
        fun globMatch(patternRaw: String): MutableList<String> {
            val base = if (sandboxed) {
                workspaceDir?.canonicalFile
                    ?: throw PyInterpreterException("PermissionError: filesystem access is disabled in sandboxed extension hooks", 0, "PermissionError")
            } else {
                workspaceDir ?: File(".")
            }
            val basePrefix = base.canonicalPath.trimEnd(File.separatorChar) + File.separatorChar
            val cleanPat = patternRaw.trim()
            val regexStr = buildString {
                var i = 0
                while (i < cleanPat.length) {
                    val ch = cleanPat[i]
                    when {
                        cleanPat.startsWith("**/", i) -> { append(".*"); i += 3 }
                        ch == '*' -> { append("[^/]*"); i++ }
                        ch == '?' -> { append('.'); i++ }
                        ch in ".+()[]{}^$|\\" -> { append('\\'); append(ch); i++ }
                        else -> { append(ch); i++ }
                    }
                }
            }
            val rx = Regex("^$regexStr$")
            val matches = mutableListOf<String>()
            base.walkTopDown().maxDepth(6).forEach { f ->
                if (f.isFile) {
                    if (sandboxed) {
                        val canon = f.canonicalPath
                        if (canon != base.canonicalPath && !canon.startsWith(basePrefix)) return@forEach
                    }
                    val rel = runCatching { f.relativeTo(base).path.replace('\\', '/') }.getOrDefault(f.name)
                    if (sandboxed && PythonStdlib.isSensitiveWorkspaceRelativePath(rel)) return@forEach
                    if (rx.matches(rel) || rx.matches(f.name)) {
                        matches.add(rel)
                    }
                }
            }
            return matches.sorted().toMutableList()
        }
        return PyModule("glob", linkedMapOf(
            "glob" to PyBuiltin("glob") { args, _ -> globMatch(args.firstOrNull()?.toString() ?: "*") },
            "iglob" to PyBuiltin("iglob") { args, _ -> globMatch(args.firstOrNull()?.toString() ?: "*") }
        ))
    }

    private fun createShutilModule(workspaceDir: File?, sandboxed: Boolean = false): PyModule {
        fun res(p: String): File = PythonStdlib.resolveFile(workspaceDir, p, sandboxed)
        return PyModule("shutil", linkedMapOf(
            "copy" to PyBuiltin("copy") { args, _ ->
                val src = res(args[0].toString())
                val dstRaw = res(args[1].toString())
                val dst = if (dstRaw.isDirectory) File(dstRaw, src.name) else dstRaw
                src.copyTo(dst, overwrite = true)
                dst.absolutePath
            },
            "copyfile" to PyBuiltin("copyfile") { args, _ ->
                val src = res(args[0].toString())
                val dst = res(args[1].toString())
                src.copyTo(dst, overwrite = true)
                dst.absolutePath
            },
            "copytree" to PyBuiltin("copytree") { args, _ ->
                val src = res(args[0].toString())
                val dst = res(args[1].toString())
                val srcCanon = src.canonicalFile
                val dstCanon = dst.canonicalFile
                if (dstCanon == srcCanon || dstCanon.path.startsWith(srcCanon.path + File.separator)) {
                    throw PyInterpreterException("ValueError: Cannot copy directory '${src.path}' into itself", 0, "ValueError")
                }
                src.copyRecursively(dst, overwrite = true)
                dst.absolutePath
            },
            "rmtree" to PyBuiltin("rmtree") { args, _ ->
                res(args[0].toString()).deleteRecursively()
                null
            },
            "move" to PyBuiltin("move") { args, _ ->
                val src = res(args[0].toString())
                if (!src.exists()) {
                    throw PyInterpreterException("FileNotFoundError: No such file or directory: '${args[0]}'", 0, "FileNotFoundError")
                }
                val dstRaw = res(args[1].toString())
                val dst = if (dstRaw.isDirectory && src.canonicalFile != dstRaw.canonicalFile) {
                    File(dstRaw, src.name)
                } else {
                    dstRaw
                }
                val srcCanon = src.canonicalFile
                val dstCanon = dst.canonicalFile
                if (srcCanon == dstCanon) {
                    return@PyBuiltin dst.absolutePath
                }
                if (src.isDirectory && dstCanon.path.startsWith(srcCanon.path + File.separator)) {
                    throw PyInterpreterException("Error: Cannot move a directory '${src.path}' into itself '${dst.path}'", 0, "OSError")
                }
                dst.parentFile?.mkdirs()
                if (!src.renameTo(dst)) {
                    val copied = src.copyRecursively(dst, overwrite = true)
                    if (copied) {
                        src.deleteRecursively()
                    } else {
                        throw PyInterpreterException("OSError: Failed to move '${src.path}' to '${dst.path}'", 0, "OSError")
                    }
                }
                dst.absolutePath
            },
            "which" to PyBuiltin("which") { args, _ ->
                if (args.firstOrNull()?.toString()?.contains("python") == true) "/system/bin/pyslate-python3" else null
            }
        ))
    }

    private fun createStructModule(): PyModule {
        val maxStructFmtLen = 1_000
        fun checkFmt(fmt: String) {
            if (fmt.length > maxStructFmtLen) {
                throw PyInterpreterException("ValueError: struct format string exceeds $maxStructFmtLen characters", 0, "ValueError")
            }
        }
        fun calcSizeBytes(fmt: String): Long {
            checkFmt(fmt)
            var size = 0L
            for (c in fmt) {
                size += when (c) {
                    'b', 'B', 'c', '?' -> 1L
                    'h', 'H' -> 2L
                    'i', 'I', 'f' -> 4L
                    'q', 'Q', 'd' -> 8L
                    else -> 0L
                }
            }
            return size
        }
        return PyModule("struct", linkedMapOf(
            "calcsize" to PyBuiltin("calcsize") { args, _ ->
                calcSizeBytes(args.firstOrNull()?.toString() ?: "")
            },
            "pack" to PyBuiltin("pack") { args, _ ->
                val fmt = args.firstOrNull()?.toString() ?: ""
                val needed = calcSizeBytes(fmt)
                if (needed > 16L * 1024L * 1024L) {
                    throw PyInterpreterException("MemoryError: struct pack output exceeds size limit", 0, "MemoryError")
                }
                val order = if (fmt.startsWith("<")) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
                val codes = fmt.filter { it !in setOf('<', '>', '!', '@', '=') }
                val vals = args.drop(1)
                val cap = needed.toInt()
                val buf = ByteBuffer.allocate(cap).order(order)
                codes.forEachIndexed { idx, code ->
                    val v = vals.getOrNull(idx)
                    when (code) {
                        'b', 'B' -> buf.put(PythonStdlib.toLong(v).toByte())
                        'c' -> buf.put((v?.toString()?.firstOrNull()?.code ?: 0).toByte())
                        '?' -> buf.put(if (PythonStdlib.isTruthy(v)) 1.toByte() else 0.toByte())
                        'h', 'H' -> buf.putShort(PythonStdlib.toLong(v).toShort())
                        'i', 'I' -> buf.putInt(PythonStdlib.toLong(v).toInt())
                        'q', 'Q' -> buf.putLong(PythonStdlib.toLong(v))
                        'f' -> buf.putFloat(PythonStdlib.toDouble(v).toFloat())
                        'd' -> buf.putDouble(PythonStdlib.toDouble(v))
                    }
                }
                String(buf.array(), Charsets.ISO_8859_1)
            },
            "unpack" to PyBuiltin("unpack") { args, _ ->
                val fmt = args.getOrNull(0)?.toString() ?: ""
                val needed = calcSizeBytes(fmt)
                val rawArg = args.getOrNull(1)
                val raw = when (rawArg) {
                    is PyBytes -> rawArg.bytes
                    is PyByteArray -> rawArg.toByteArray()
                    else -> rawArg?.toString()?.toByteArray(Charsets.ISO_8859_1) ?: ByteArray(0)
                }
                if (raw.size.toLong() < needed) {
                    throw PyInterpreterException("ValueError: unpack requires a buffer of $needed bytes (got ${raw.size})", 0, "ValueError")
                }
                val order = if (fmt.startsWith("<")) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
                val codes = fmt.filter { it !in setOf('<', '>', '!', '@', '=') }
                val buf = ByteBuffer.wrap(raw).order(order)
                val out = mutableListOf<Any?>()
                for (code in codes) {
                    val item: Any = when (code) {
                        'b' -> buf.get().toLong()
                        'B' -> (buf.get().toInt() and 0xFF).toLong()
                        'c' -> PyBytes(byteArrayOf(buf.get()))
                        '?' -> buf.get().toInt() != 0
                        'h' -> buf.short.toLong()
                        'H' -> (buf.short.toInt() and 0xFFFF).toLong()
                        'i', 'I' -> buf.int.toLong()
                        'q', 'Q' -> buf.long
                        'f' -> buf.float.toDouble()
                        'd' -> buf.double
                        else -> continue
                    }
                    out.add(item)
                }
                PyTuple(out)
            }
        ))
    }

    private fun createSqliteModule(workspaceDir: File?, sandboxed: Boolean = false): PyModule {
        val connCls = PyClass("Connection", emptyList(), linkedMapOf())
        val curCls = PyClass("Cursor", emptyList(), linkedMapOf())
        return PyModule("sqlite3", linkedMapOf(
            "connect" to PyBuiltin("connect") { args, _ ->
                val target = args.firstOrNull()?.toString() ?: ":memory:"
                val db = if (target == ":memory:") {
                    SQLiteDatabase.create(null)
                } else {
                    val f = PythonStdlib.resolveFile(workspaceDir, target, sandboxed)
                    f.parentFile?.mkdirs()
                    SQLiteDatabase.openOrCreateDatabase(f, null)
                }

                fun makeCursor(): PyInstance {
                    var rows = mutableListOf<PyTuple>()
                    var rowIdx = 0
                    lateinit var cursorInst: PyInstance
                    fun runSql(sql: String, bindArgs: List<Any?>) {
                        val trimmed = sql.trim()
                        val bindStrings = bindArgs.map { it?.toString() }.toTypedArray()
                        val stripped = trimmed
                            .replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), " ")
                            .replace(Regex("""--[^\n\r]*"""), " ")
                            .replace(Regex("""\s+"""), " ")
                            .trim()
                        val upper = stripped.uppercase()
                        if (upper.startsWith("ATTACH ") ||
                            upper == "ATTACH" ||
                            upper.startsWith("DETACH ") ||
                            upper == "DETACH" ||
                            Regex("""\bATTACH\s+DATABASE\b""").containsMatchIn(upper) ||
                            Regex("""\bDETACH\s+DATABASE\b""").containsMatchIn(upper) ||
                            Regex("""\bLOAD_EXTENSION\s*\(""").containsMatchIn(upper) ||
                            Regex("""\bVACUUM\s+INTO\b""").containsMatchIn(upper)
                        ) {
                            throw PyInterpreterException(
                                "PermissionError: ATTACH/DETACH/load_extension/VACUUM INTO SQL operations are disabled",
                                0,
                                "PermissionError"
                            )
                        }
                        if (upper.startsWith("SELECT") || upper.startsWith("PRAGMA")) {
                            val newRows = mutableListOf<PyTuple>()
                            db.rawQuery(trimmed, bindStrings).use { c ->
                                val colCount = c.columnCount
                                while (c.moveToNext()) {
                                    val tupleVals = (0 until colCount).map { idx ->
                                        when (c.getType(idx)) {
                                            android.database.Cursor.FIELD_TYPE_NULL -> null
                                            android.database.Cursor.FIELD_TYPE_INTEGER -> c.getLong(idx)
                                            android.database.Cursor.FIELD_TYPE_FLOAT -> c.getDouble(idx)
                                            else -> c.getString(idx)
                                        }
                                    }
                                    newRows.add(PyTuple(tupleVals))
                                }
                            }
                            rows = newRows
                            rowIdx = 0
                        } else {
                            db.execSQL(trimmed, bindArgs.toTypedArray())
                            rows = mutableListOf()
                            rowIdx = 0
                        }
                    }
                    cursorInst = PyInstance(
                        curCls,
                        linkedMapOf(
                            "execute" to PyBuiltin("execute") { eArgs, _ ->
                                val sql = eArgs.getOrNull(0)?.toString() ?: ""
                                val params = eArgs.getOrNull(1)?.let { PythonStdlib.toIterable(it, 0).toList() } ?: emptyList()
                                runSql(sql, params)
                                cursorInst
                            },
                            "executemany" to PyBuiltin("executemany") { eArgs, _ ->
                                val sql = eArgs.getOrNull(0)?.toString() ?: ""
                                val seq = PythonStdlib.toIterable(eArgs.getOrNull(1), 0)
                                seq.forEach { row ->
                                    runSql(sql, PythonStdlib.toIterable(row, 0).toList())
                                }
                                cursorInst
                            },
                            "fetchone" to PyBuiltin("fetchone") { _, _ ->
                                if (rowIdx < rows.size) rows[rowIdx++] else null
                            },
                            "fetchall" to PyBuiltin("fetchall") { _, _ ->
                                val rest = if (rowIdx < rows.size) rows.subList(rowIdx, rows.size).toMutableList() else mutableListOf()
                                rowIdx = rows.size
                                rest
                            },
                            "fetchmany" to PyBuiltin("fetchmany") { mArgs, _ ->
                                val size = mArgs.firstOrNull()?.let { PythonStdlib.toLong(it).toInt() } ?: 1
                                val end = (rowIdx + size).coerceAtMost(rows.size)
                                val chunk = rows.subList(rowIdx, end).toMutableList()
                                rowIdx = end
                                chunk
                            },
                            "close" to PyBuiltin("close") { _, _ -> null }
                        )
                    )
                    return cursorInst
                }

                lateinit var connInst: PyInstance
                connInst = PyInstance(
                    connCls,
                    linkedMapOf(
                        "cursor" to PyBuiltin("cursor") { _, _ -> makeCursor() },
                        "execute" to PyBuiltin("execute") { eArgs, _ ->
                            val c = makeCursor()
                            val execFn = c.fields["execute"] as PyBuiltin
                            runBlocking { execFn.invoke(eArgs, emptyMap()) }
                        },
                        "commit" to PyBuiltin("commit") { _, _ -> null },
                        "close" to PyBuiltin("close") { _, _ -> runCatching { db.close() }; null },
                        "__enter__" to PyBuiltin("__enter__") { _, _ -> connInst },
                        "__exit__" to PyBuiltin("__exit__") { _, _ -> runCatching { db.close() }; false }
                    )
                )
                connInst
            }
        ))
    }

    private fun createTypingModule(): PyModule {
        val typeHintCls = PyClass("_SpecialForm", emptyList(), linkedMapOf())
        fun makeTypeHint(name: String): PyInstance {
            lateinit var hint: PyInstance
            hint = PyInstance(
                typeHintCls,
                linkedMapOf(
                    "__getitem__" to PyBuiltin("__getitem__") { _, _ -> hint },
                    "__call__" to PyBuiltin("__call__") { _, _ -> hint },
                    "__str__" to PyBuiltin("__str__") { _, _ -> "typing.$name" }
                )
            )
            return hint
        }
        val names = listOf(
            "Any", "Optional", "List", "Dict", "Tuple", "Set", "FrozenSet",
            "Union", "Callable", "Iterable", "Iterator", "Generator",
            "Sequence", "Mapping", "MutableMapping", "Literal", "Final",
            "ClassVar", "Annotated", "Type", "Self", "Never", "NoReturn",
            "Concatenate", "ParamSpec"
        )
        val members = linkedMapOf<String, Any?>()
        names.forEach { n -> members[n] = makeTypeHint(n) }
        members["TypeVar"] = PyBuiltin("TypeVar") { args, _ -> makeTypeHint(args.firstOrNull()?.toString() ?: "T") }
        members["Generic"] = PyClass("Generic", emptyList(), linkedMapOf("__getitem__" to PyBuiltin("__getitem__") { _, _ ->
            PyClass("Generic", emptyList(), linkedMapOf())
        }))
        members["Protocol"] = PyClass("Protocol", emptyList(), linkedMapOf())
        members["overload"] = PyBuiltin("overload") { args, _ -> args.firstOrNull() }
        members["cast"] = PyBuiltin("cast") { args, _ -> args.getOrNull(1) }
        members["TYPE_CHECKING"] = false
        members["TypedDict"] = PyBuiltin("TypedDict") { args, _ ->
            val name = args.firstOrNull()?.toString() ?: "TypedDict"
            PyClass(name, emptyList(), linkedMapOf())
        }
        members["NamedTuple"] = PyBuiltin("NamedTuple") { args, _ ->
            val name = args.firstOrNull()?.toString() ?: "NamedTuple"
            PyClass(name, emptyList(), linkedMapOf())
        }
        members["get_origin"] = PyBuiltin("get_origin") { _, _ -> null }
        members["get_args"] = PyBuiltin("get_args") { _, _ -> PyTuple(emptyList()) }
        return PyModule("typing", members)
    }

    private fun createAbcModule(): PyModule {
        val abcCls = PyClass("ABC", emptyList(), linkedMapOf())
        val abcMetaCls = PyClass("ABCMeta", emptyList(), linkedMapOf())
        return PyModule("abc", linkedMapOf(
            "ABC" to abcCls,
            "ABCMeta" to abcMetaCls,
            "abstractmethod" to PyBuiltin("abstractmethod") { args, _ -> args.firstOrNull() }
        ))
    }

    private fun createLoggingModule(interp: PythonInterpreter): PyModule {
        val loggerCls = PyClass("Logger", emptyList(), linkedMapOf())
        val defaultLogger = PyInstance(
            loggerCls,
            linkedMapOf(
                "debug" to PyBuiltin("debug") { args, _ -> interp.emitPrint("DEBUG: ${args.firstOrNull() ?: ""}", false); null },
                "info" to PyBuiltin("info") { args, _ -> interp.emitPrint("INFO: ${args.firstOrNull() ?: ""}", false); null },
                "warning" to PyBuiltin("warning") { args, _ -> interp.emitPrint("WARNING: ${args.firstOrNull() ?: ""}", false); null },
                "error" to PyBuiltin("error") { args, _ -> interp.emitPrint("ERROR: ${args.firstOrNull() ?: ""}", true); null }
            )
        )
        return PyModule("logging", linkedMapOf(
            "DEBUG" to 10L,
            "INFO" to 20L,
            "WARNING" to 30L,
            "ERROR" to 40L,
            "basicConfig" to PyBuiltin("basicConfig") { _, _ -> null },
            "getLogger" to PyBuiltin("getLogger") { _, _ -> defaultLogger },
            "info" to PyBuiltin("info") { args, _ -> interp.emitPrint("INFO: ${args.firstOrNull() ?: ""}", false); null },
            "warning" to PyBuiltin("warning") { args, _ -> interp.emitPrint("WARNING: ${args.firstOrNull() ?: ""}", false); null },
            "error" to PyBuiltin("error") { args, _ -> interp.emitPrint("ERROR: ${args.firstOrNull() ?: ""}", true); null }
        ))
    }

    private fun createTextwrapModule(): PyModule {
        fun wrapLines(text: String, width: Int): MutableList<Any?> {
            val w = width.coerceAtLeast(1)
            val normalized = text.trim().replace(Regex("""\s+"""), " ")
            if (normalized.isEmpty()) return mutableListOf()
            val words = normalized.split(" ")
            val lines = mutableListOf<Any?>()
            val cur = StringBuilder()
            for (word in words) {
                if (cur.isEmpty()) {
                    cur.append(word)
                } else if (cur.length + 1 + word.length <= w) {
                    cur.append(' ').append(word)
                } else {
                    lines.add(cur.toString())
                    cur.clear()
                    cur.append(word)
                }
            }
            if (cur.isNotEmpty()) lines.add(cur.toString())
            return lines
        }
        return PyModule("textwrap", linkedMapOf(
            "dedent" to PyBuiltin("dedent") { args, _ -> (args.firstOrNull()?.toString() ?: "").trimIndent() },
            "indent" to PyBuiltin("indent") { args, _ ->
                val text = args.getOrNull(0)?.toString() ?: ""
                val prefix = args.getOrNull(1)?.toString() ?: ""
                text.lines().joinToString("\n") { if (it.isBlank()) it else "$prefix$it" }
            },
            "wrap" to PyBuiltin("wrap") { args, kwargs ->
                val text = args.getOrNull(0)?.toString() ?: ""
                val width = (kwargs["width"] ?: args.getOrNull(1))?.let { PythonStdlib.toLong(it).toInt() } ?: 70
                wrapLines(text, width)
            },
            "fill" to PyBuiltin("fill") { args, kwargs ->
                val text = args.getOrNull(0)?.toString() ?: ""
                val width = (kwargs["width"] ?: args.getOrNull(1))?.let { PythonStdlib.toLong(it).toInt() } ?: 70
                wrapLines(text, width).joinToString("\n")
            },
            "shorten" to PyBuiltin("shorten") { args, kwargs ->
                val text = (args.getOrNull(0)?.toString() ?: "").trim().replace(Regex("\\s+"), " ")
                val width = (kwargs["width"] ?: args.getOrNull(1))?.let { PythonStdlib.toLong(it).toInt() } ?: 40
                val placeholder = (kwargs["placeholder"] ?: " [...]").toString()
                if (text.length <= width) return@PyBuiltin text
                val words = text.split(" ")
                val sb = StringBuilder()
                for (w in words) {
                    val candidateLen = if (sb.isEmpty()) w.length else sb.length + 1 + w.length
                    if (candidateLen + placeholder.length <= width) {
                        if (sb.isNotEmpty()) sb.append(' ')
                        sb.append(w)
                    } else break
                }
                if (sb.isEmpty()) placeholder.trimStart() else sb.toString() + placeholder
            }
        ))
    }

    private fun createUnittestModule(interp: PythonInterpreter): PyModule {
        val testCaseCls = PyClass(
            "TestCase",
            emptyList(),
            linkedMapOf(
                "assertEqual" to PyBuiltin("assertEqual") { args, _ ->
                    val a = args.getOrNull(1)
                    val b = args.getOrNull(2)
                    if (a != b) throw PyInterpreterException("AssertionError: $a != $b", 0, "AssertionError")
                    null
                },
                "assertNotEqual" to PyBuiltin("assertNotEqual") { args, _ ->
                    val a = args.getOrNull(1)
                    val b = args.getOrNull(2)
                    if (a == b) throw PyInterpreterException("AssertionError: $a == $b", 0, "AssertionError")
                    null
                },
                "assertTrue" to PyBuiltin("assertTrue") { args, _ ->
                    if (!PythonStdlib.isTruthy(args.getOrNull(1))) {
                        throw PyInterpreterException("AssertionError: False is not true", 0, "AssertionError")
                    }
                    null
                },
                "assertFalse" to PyBuiltin("assertFalse") { args, _ ->
                    if (PythonStdlib.isTruthy(args.getOrNull(1))) {
                        throw PyInterpreterException("AssertionError: True is not false", 0, "AssertionError")
                    }
                    null
                },
                "assertIn" to PyBuiltin("assertIn") { args, _ ->
                    if (!PythonStdlib.containsValue(args.getOrNull(2), args.getOrNull(1))) {
                        throw PyInterpreterException("AssertionError: ${args.getOrNull(1)} not found in ${args.getOrNull(2)}", 0, "AssertionError")
                    }
                    null
                },
                "assertIsNone" to PyBuiltin("assertIsNone") { args, _ ->
                    if (args.getOrNull(1) != null) throw PyInterpreterException("AssertionError: expected None", 0, "AssertionError")
                    null
                }
            )
        )
        return PyModule("unittest", linkedMapOf(
            "TestCase" to testCaseCls,
            "main" to PyBuiltin("main") { _, _ ->
                var passed = 0
                var failed = 0
                interp.globals.values.filterIsInstance<PyClass>().filter { testCaseCls in it.bases }.forEach { cls ->
                    val inst = interp.callCallable(cls, emptyList(), emptyMap(), 0) as? PyInstance ?: return@forEach
                    cls.members.entries.filter { it.key.startsWith("test") && it.value is PyFunction }.forEach { (mName, fn) ->
                        runCatching {
                            runBlocking { interp.callCallable(PyBoundMethod(inst, fn as PyFunction), emptyList(), emptyMap(), 0) }
                        }.onSuccess {
                            passed++
                            interp.emitPrint("OK: ${cls.name}.$mName", false)
                        }.onFailure { err ->
                            failed++
                            interp.emitPrint("FAIL: ${cls.name}.$mName -> ${err.message}", true)
                        }
                    }
                }
                interp.emitPrint("Ran ${passed + failed} test(s) (passed=$passed, failed=$failed)", failed > 0)
                null
            }
        ))
    }

    /**
     * Deep Android system integration module (`import android`) connecting Python scripts
     * cleanly to Android notifications, clipboard, vibration, toast, share sheet, battery, and device info.
     */
    private fun createAndroidModule(interp: PythonInterpreter): PyModule {
        if (interp.sandboxedExtensionMode) {
            throw PyInterpreterException("PermissionError: module 'android' is disabled in sandboxed extension hooks", 0, "PermissionError")
        }
        val ctx = interp.appContext
        return PyModule("android", linkedMapOf(
            "toast" to PyBuiltin("toast") { args, kwargs ->
                val msg = args.firstOrNull()?.let { PythonStdlib.formatPyStr(it) } ?: ""
                val isLong = PythonStdlib.isTruthy(kwargs["long"] ?: args.getOrNull(1))
                if (ctx != null) {
                    runCatching {
                        Handler(Looper.getMainLooper()).post {
                            Toast.makeText(ctx, msg, if (isLong) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    interp.emitPrint("[android.toast] $msg", false)
                }
                null
            },
            "notify" to PyBuiltin("notify") { args, kwargs ->
                val title = (args.getOrNull(0) ?: kwargs["title"])?.toString() ?: "PySlate"
                val body = (args.getOrNull(1) ?: kwargs["body"])?.toString() ?: ""
                val channelId = kwargs["channel_id"]?.toString() ?: "pyslate_user_alerts"
                if (ctx != null) {
                    val sent = runCatching {
                        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            val ch = NotificationChannel(channelId, "PySlate Script Alerts", NotificationManager.IMPORTANCE_DEFAULT)
                            nm.createNotificationChannel(ch)
                        }
                        val notif = NotificationCompat.Builder(ctx, channelId)
                            .setSmallIcon(android.R.drawable.ic_dialog_info)
                            .setContentTitle(title)
                            .setContentText(body)
                            .setAutoCancel(true)
                            .build()
                        nm.notify((System.currentTimeMillis() % 100000L).toInt(), notif)
                        true
                    }.getOrDefault(false)
                    sent
                } else {
                    interp.emitPrint("[android.notify] $title: $body", false)
                    false
                }
            },
            "vibrate" to PyBuiltin("vibrate") { args, _ ->
                val ms = args.firstOrNull()?.let { PythonStdlib.toLong(it) }?.coerceIn(10L, 2000L) ?: 120L
                if (ctx != null) {
                    runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val vm = ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                            vm?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
                        } else {
                            @Suppress("DEPRECATION")
                            val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                v?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
                            } else {
                                @Suppress("DEPRECATION")
                                v?.vibrate(ms)
                            }
                        }
                        true
                    }.getOrDefault(false)
                } else {
                    false
                }
            },
            "set_clipboard" to PyBuiltin("set_clipboard") { args, _ ->
                val txt = args.firstOrNull()?.let { PythonStdlib.formatPyStr(it) } ?: ""
                if (ctx != null) {
                    runCatching {
                        Handler(Looper.getMainLooper()).post {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("PySlate", txt))
                        }
                        true
                    }.getOrDefault(false)
                } else false
            },
            "get_clipboard" to PyBuiltin("get_clipboard") { _, _ ->
                if (ctx != null) {
                    runCatching {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() ?: ""
                    }.getOrDefault("")
                } else ""
            },
            "battery_info" to PyBuiltin("battery_info") { _, _ ->
                val info = linkedMapOf<Any?, Any?>("level" to 100L, "charging" to false, "scale" to 100L)
                if (ctx != null) {
                    runCatching {
                        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                        val intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
                        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
                        val pct = if (level >= 0 && scale > 0) ((level * 100L) / scale) else 100L
                        info["level"] = pct
                        info["scale"] = scale.toLong()
                        info["charging"] = charging
                    }
                }
                info
            },
            "device_info" to PyBuiltin("device_info") { _, _ ->
                linkedMapOf<Any?, Any?>(
                    "model" to (Build.MODEL ?: "Android"),
                    "manufacturer" to (Build.MANUFACTURER ?: "Generic"),
                    "brand" to (Build.BRAND ?: "Android"),
                    "device" to (Build.DEVICE ?: "generic"),
                    "sdk_int" to Build.VERSION.SDK_INT.toLong(),
                    "release" to (Build.VERSION.RELEASE ?: "unknown"),
                    "package_name" to (ctx?.packageName ?: "de.henni9000")
                )
            },
            "share_text" to PyBuiltin("share_text") { args, kwargs ->
                val txt = args.firstOrNull()?.let { PythonStdlib.formatPyStr(it) } ?: ""
                val title = (kwargs["title"] ?: args.getOrNull(1))?.toString() ?: "Share from PySlate"
                if (ctx != null) {
                    runCatching {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, txt)
                        }
                        val chooser = Intent.createChooser(send, title).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        ctx.startActivity(chooser)
                        true
                    }.getOrDefault(false)
                } else false
            }
        ))
    }

    fun parseSimpleYaml(text: String): Any? {
        val lines = text.replace("\r\n", "\n").lines()
            .filter { it.trim().isNotEmpty() && !it.trim().startsWith("#") }
        if (lines.isEmpty()) return null
        fun parseScalar(raw: String): Any? {
            val s = raw.trim()
            if (s == "true" || s == "True") return true
            if (s == "false" || s == "False") return false
            if (s == "null" || s == "~") return null
            s.toLongOrNull()?.let { return it }
            s.toDoubleOrNull()?.let { return it }
            if ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'"))) {
                return s.substring(1, s.length - 1)
            }
            if (s.startsWith("[") && s.endsWith("]")) {
                val inner = s.substring(1, s.length - 1).trim()
                if (inner.isEmpty()) return mutableListOf<Any?>()
                return inner.split(",").map { parseScalar(it) }.toMutableList()
            }
            return s
        }
        val firstTrim = lines.first().trim()
        if (firstTrim.startsWith("- ")) {
            return lines.map { parseScalar(it.trim().removePrefix("- ")) }.toMutableList()
        }
        val root = linkedMapOf<Any?, Any?>()
        var currentKey: String? = null
        for (line in lines) {
            val indent = line.takeWhile { it == ' ' }.length
            val t = line.trim()
            if (indent > 0 && t.startsWith("- ") && currentKey != null) {
                @Suppress("UNCHECKED_CAST")
                val list = (root[currentKey] as? MutableList<Any?>) ?: mutableListOf<Any?>().also { root[currentKey] = it }
                list.add(parseScalar(t.removePrefix("- ")))
            } else if (t.contains(":")) {
                val k = t.substringBefore(":").trim()
                val v = t.substringAfter(":").trim()
                currentKey = k
                root[k] = if (v.isEmpty()) linkedMapOf<Any?, Any?>() else parseScalar(v)
            }
        }
        return root
    }
}
