package de.henni9000.runtime

import de.henni9000.model.DebugFrame
import de.henni9000.model.DebugVariable
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import java.util.Locale

enum class DebugStepCommand {
    CONTINUE,
    STEP_OVER,
    STEP_INTO,
    STEP_OUT,
    STOP
}

data class DebugPauseSnapshot(
    val fileName: String,
    val lineNumber: Int,
    val callStack: List<DebugFrame>,
    val locals: List<DebugVariable>,
    val globals: List<DebugVariable>
)

class DebugSessionController {
    @Volatile
    var breakpoints: Set<Int> = emptySet()

    @Volatile
    var isDebugMode: Boolean = false

    @Volatile
    var stopRequested: Boolean = false

    @Volatile
    private var pendingResume: CompletableDeferred<DebugStepCommand>? = null
    @Volatile
    private var stepMode: DebugStepCommand = DebugStepCommand.CONTINUE
    @Volatile
    private var stepDepthTarget: Int = Int.MAX_VALUE

    fun reset(debugMode: Boolean, initialBreakpoints: Set<Int>) {
        val stale = pendingResume
        pendingResume = null
        stopRequested = false
        isDebugMode = debugMode
        breakpoints = initialBreakpoints
        stepMode = DebugStepCommand.CONTINUE
        stepDepthTarget = Int.MAX_VALUE
        stale?.complete(DebugStepCommand.STOP)
    }

    fun sendCommand(command: DebugStepCommand) {
        if (command == DebugStepCommand.STOP) {
            stopRequested = true
        }
        pendingResume?.complete(command)
    }

    suspend fun checkPause(
        fileName: String,
        lineNumber: Int,
        depth: Int,
        callStack: List<DebugFrame>,
        localsMap: Map<String, Any?>,
        globalsMap: Map<String, Any?>,
        onPaused: suspend (DebugPauseSnapshot) -> Unit
    ) {
        if (stopRequested) throw InterruptedException("Execution stopped by user")
        if (!isDebugMode) return

        val hitBreakpoint = breakpoints.contains(lineNumber)
        val shouldStepPause = when (stepMode) {
            DebugStepCommand.STEP_INTO -> true
            DebugStepCommand.STEP_OVER -> depth <= stepDepthTarget
            DebugStepCommand.STEP_OUT -> depth < stepDepthTarget
            DebugStepCommand.CONTINUE, DebugStepCommand.STOP -> false
        }
        if (!hitBreakpoint && !shouldStepPause) return

        val snapshot = DebugPauseSnapshot(
            fileName = fileName,
            lineNumber = lineNumber,
            callStack = callStack,
            locals = localsMap.entries
                .filter { !it.key.startsWith("__") }
                .map { DebugVariable(it.key, PythonStdlib.formatPyRepr(it.value), PythonStdlib.pyTypeName(it.value)) },
            globals = globalsMap.entries
                .filter { !it.key.startsWith("__") && it.value !is PyFunction && it.value !is PyBuiltin && it.value !is PyBuiltinType }
                .map { DebugVariable(it.key, PythonStdlib.formatPyRepr(it.value), PythonStdlib.pyTypeName(it.value)) }
        )
        onPaused(snapshot)

        val deferred = CompletableDeferred<DebugStepCommand>()
        pendingResume = deferred
        if (stopRequested) {
            pendingResume = null
            throw InterruptedException("Execution stopped by user")
        }
        val cmd = deferred.await()
        if (pendingResume === deferred) {
            pendingResume = null
        }
        when (cmd) {
            DebugStepCommand.CONTINUE -> {
                stepMode = DebugStepCommand.CONTINUE
                stepDepthTarget = Int.MAX_VALUE
            }
            DebugStepCommand.STEP_INTO -> {
                stepMode = DebugStepCommand.STEP_INTO
                stepDepthTarget = Int.MAX_VALUE
            }
            DebugStepCommand.STEP_OVER -> {
                stepMode = DebugStepCommand.STEP_OVER
                stepDepthTarget = depth
            }
            DebugStepCommand.STEP_OUT -> {
                stepMode = DebugStepCommand.STEP_OUT
                stepDepthTarget = depth
            }
            DebugStepCommand.STOP -> {
                stopRequested = true
                throw InterruptedException("Debugger terminated")
            }
        }
    }
}

class PyScope(
    val locals: MutableMap<String, Any?> = linkedMapOf(),
    val parent: PyScope? = null,
    val globalNames: MutableSet<String> = mutableSetOf(),
    val nonlocalNames: MutableSet<String> = mutableSetOf(),
    var yieldSink: MutableList<Any?>? = null
) {
    fun root(): PyScope {
        var cur = this
        while (cur.parent != null) cur = cur.parent
        return cur
    }

    fun effectiveYieldSink(): MutableList<Any?>? {
        var cur: PyScope? = this
        while (cur != null) {
            if (cur.yieldSink != null) return cur.yieldSink
            cur = cur.parent
        }
        return null
    }

    private fun findEnclosingScopeWith(name: String): PyScope? {
        var cur = parent
        while (cur != null && cur.parent != null) {
            if (cur.locals.containsKey(name)) return cur
            cur = cur.parent
        }
        return if (parent != null && parent.locals.containsKey(name)) parent else null
    }

    fun contains(name: String): Boolean {
        if (name in globalNames) return root().locals.containsKey(name)
        if (name in nonlocalNames) return findEnclosingScopeWith(name) != null
        if (locals.containsKey(name)) return true
        return parent?.contains(name) == true
    }

    fun get(name: String): Any? {
        if (name in globalNames) return root().locals[name]
        if (name in nonlocalNames) return findEnclosingScopeWith(name)?.locals?.get(name)
        if (locals.containsKey(name)) return locals[name]
        return parent?.get(name)
    }

    fun set(name: String, value: Any?) {
        when {
            name in globalNames -> root().locals[name] = value
            name in nonlocalNames -> {
                val target = findEnclosingScopeWith(name)
                if (target != null) target.locals[name] = value else locals[name] = value
            }
            else -> locals[name] = value
        }
    }

    fun setLocal(name: String, value: Any?) {
        locals[name] = value
    }

    fun remove(name: String) {
        if (name in globalNames) {
            root().locals.remove(name)
        } else {
            locals.remove(name)
        }
    }

    fun snapshotAll(): Map<String, Any?> {
        val merged = linkedMapOf<String, Any?>()
        parent?.let { merged.putAll(it.snapshotAll()) }
        merged.putAll(locals)
        return merged
    }
}

data class PyTuple(val items: List<Any?>) : List<Any?> by items

data class PySet(val items: LinkedHashSet<Any?> = LinkedHashSet()) : MutableSet<Any?> by items

data class PyFrozenSet(val items: LinkedHashSet<Any?> = LinkedHashSet()) : Set<Any?> by items {
    override fun equals(other: Any?): Boolean = when (other) {
        is PyFrozenSet -> items == other.items
        is PySet -> items == other.items
        else -> false
    }
    override fun hashCode(): Int = items.hashCode()
}

data class PyBytes(val bytes: ByteArray) {
    override fun equals(other: Any?): Boolean = when (other) {
        is PyBytes -> bytes.contentEquals(other.bytes)
        is PyByteArray -> bytes.size == other.bytes.size && bytes.indices.all { bytes[it] == other.bytes[it] }
        else -> false
    }
    override fun hashCode(): Int = bytes.contentHashCode()
    override fun toString(): String = formatBytesRepr(bytes)

    companion object {
        fun formatBytesRepr(raw: ByteArray): String {
            var hasSingle = false
            var hasDouble = false
            for (b in raw) {
                val u = b.toInt() and 0xFF
                if (u == '\''.code) hasSingle = true
                else if (u == '"'.code) hasDouble = true
            }
            val quote = if (hasSingle && !hasDouble) '"' else '\''
            val sb = StringBuilder(raw.size + 4)
            sb.append('b').append(quote)
            for (b in raw) {
                val u = b.toInt() and 0xFF
                when (u) {
                    '\\'.code -> sb.append("\\\\")
                    '\t'.code -> sb.append("\\t")
                    '\n'.code -> sb.append("\\n")
                    '\r'.code -> sb.append("\\r")
                    quote.code -> sb.append('\\').append(quote)
                    in 0x20..0x7E -> sb.append(u.toChar())
                    else -> sb.append("\\x%02x".format(Locale.ROOT, u))
                }
            }
            sb.append(quote)
            return sb.toString()
        }
    }
}

class PyByteArray(val bytes: MutableList<Byte> = mutableListOf()) : Iterable<Long> {
    constructor(raw: ByteArray) : this(raw.toMutableList())

    fun toByteArray(): ByteArray = bytes.toByteArray()

    override fun iterator(): Iterator<Long> = object : Iterator<Long> {
        var idx = 0
        override fun hasNext(): Boolean = idx < bytes.size
        override fun next(): Long = (bytes[idx++].toInt() and 0xFF).toLong()
    }

    override fun equals(other: Any?): Boolean = when (other) {
        is PyByteArray -> bytes == other.bytes
        is PyBytes -> bytes.size == other.bytes.size && bytes.indices.all { bytes[it] == other.bytes[it] }
        else -> false
    }
    override fun hashCode(): Int = bytes.hashCode()
    override fun toString(): String = "bytearray(${PyBytes.formatBytesRepr(toByteArray())})"
}

data class PyComplex(val real: Double, val imag: Double) {
    override fun toString(): String {
        fun fmtPart(v: Double): String {
            if (v.isNaN()) return "nan"
            if (v.isInfinite()) return if (v < 0) "-inf" else "inf"
            val l = v.toLong()
            return if (v == l.toDouble() && kotlin.math.abs(v) < 1e16) {
                if (v == 0.0 && (1.0 / v) < 0) "-0" else l.toString()
            } else v.toString()
        }
        return if (real == 0.0 && (1.0 / real) > 0) {
            "${fmtPart(imag)}j"
        } else {
            val sign = if (imag < 0 || (imag == 0.0 && (1.0 / imag) < 0)) "" else "+"
            "(${fmtPart(real)}$sign${fmtPart(imag)}j)"
        }
    }
}

class PyRange(val start: Long, val stop: Long, val step: Long) : Iterable<Any?> {
    val sizeLong: Long = when {
        step > 0L && start < stop -> (stop - start - 1L) / step + 1L
        step < 0L && start > stop -> (start - stop - 1L) / (-step) + 1L
        else -> 0L
    }

    val isEmptyRange: Boolean get() = sizeLong == 0L

    fun getAt(rawIndex: Long, line: Int = 0): Long {
        val len = sizeLong
        val idx = if (rawIndex < 0L) len + rawIndex else rawIndex
        if (idx < 0L || idx >= len) {
            throw PyInterpreterException("IndexError: range object index out of range", line, "IndexError")
        }
        return start + idx * step
    }

    fun containsInt(v: Long): Boolean {
        if (isEmptyRange) return false
        return if (step > 0L) {
            v in start until stop && (v - start) % step == 0L
        } else {
            v in (stop + 1L)..start && (start - v) % (-step) == 0L
        }
    }

    fun indexOfInt(v: Long, line: Int = 0): Long {
        if (!containsInt(v)) {
            throw PyInterpreterException("ValueError: $v is not in range", line, "ValueError")
        }
        return (v - start) / step
    }

    fun sliceRange(startVal: Any?, stopVal: Any?, stepVal: Any?, line: Int = 0): PyRange {
        val len = sizeLong
        val sStep = (stepVal as? Number)?.toLong() ?: 1L
        if (sStep == 0L) throw PyInterpreterException("ValueError: slice step cannot be zero", line, "ValueError")
        val sIdx: Long
        val eIdx: Long
        if (sStep > 0L) {
            val rawS = (startVal as? Number)?.toLong()?.let { if (it < 0L) (len + it).coerceAtLeast(0L) else it } ?: 0L
            val rawE = (stopVal as? Number)?.toLong()?.let { if (it < 0L) (len + it).coerceAtLeast(0L) else it } ?: len
            sIdx = rawS.coerceIn(0L, len)
            eIdx = rawE.coerceIn(0L, len)
        } else {
            val rawS = (startVal as? Number)?.toLong()?.let { if (it < 0L) (len + it).coerceAtLeast(-1L) else it.coerceAtMost(len - 1L) } ?: (len - 1L)
            val rawE = (stopVal as? Number)?.toLong()?.let { if (it < 0L) (len + it).coerceAtLeast(-1L) else it } ?: -1L
            sIdx = rawS.coerceAtMost(len - 1L)
            eIdx = rawE.coerceAtLeast(-1L)
        }
        val newStart = start + sIdx * step
        val newStop = start + eIdx * step
        val newStep = step * sStep
        return PyRange(newStart, newStop, newStep)
    }

    override fun iterator(): Iterator<Any?> = object : Iterator<Any?> {
        var i = 0L
        override fun hasNext(): Boolean = i < sizeLong
        override fun next(): Long {
            val value = start + i * step
            i++
            return value
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PyRange) return false
        if (sizeLong != other.sizeLong) return false
        if (sizeLong == 0L) return true
        if (start != other.start) return false
        if (sizeLong == 1L) return true
        return step == other.step
    }

    override fun hashCode(): Int {
        if (sizeLong == 0L) return 0
        var h = sizeLong.hashCode()
        h = 31 * h + start.hashCode()
        if (sizeLong > 1L) h = 31 * h + step.hashCode()
        return h
    }

    override fun toString(): String = if (step == 1L) "range($start, $stop)" else "range($start, $stop, $step)"
}

data class PySlice(val start: Any?, val stop: Any?, val step: Any?)

object PyEllipsis {
    override fun toString(): String = "..."
}

class PyGenerator(private val sourceIter: Iterator<Any?>) : Iterable<Any?> {
    constructor(items: List<Any?>) : this(items.iterator())

    fun hasNext(): Boolean = sourceIter.hasNext()

    fun nextOrNull(): Pair<Boolean, Any?> {
        return if (sourceIter.hasNext()) {
            true to sourceIter.next()
        } else {
            false to null
        }
    }

    fun remainingToList(): MutableList<Any?> {
        val rest = mutableListOf<Any?>()
        while (sourceIter.hasNext()) {
            rest.add(sourceIter.next())
        }
        return rest
    }

    override fun iterator(): Iterator<Any?> = object : Iterator<Any?> {
        override fun hasNext(): Boolean = sourceIter.hasNext()
        override fun next(): Any? {
            if (!sourceIter.hasNext()) throw NoSuchElementException("StopIteration")
            return sourceIter.next()
        }
    }

    override fun toString(): String = "<generator object at 0x${System.identityHashCode(this).toString(16)}>"
}

sealed interface PySignal {
    data class Return(val value: Any?) : PySignal
    data object Break : PySignal
    data object Continue : PySignal
}

data class PyParam(
    val name: String,
    val defaultTokens: List<PyToken>?,
    val isVarArgs: Boolean = false,
    val isKwArgs: Boolean = false,
    val isKwOnly: Boolean = false
)

data class PyFunction(
    val name: String,
    val params: List<PyParam>,
    val body: List<PyAstStmt>,
    val closure: PyScope,
    val exprBodyTokens: List<PyToken>? = null,
    val isStatic: Boolean = false,
    val isClassMethod: Boolean = false,
    val isGenerator: Boolean = false,
    val packageContext: String = "",
    val evaluatedDefaults: Map<String, Any?> = emptyMap(),
    val doc: String? = null,
    var definingClass: PyClass? = null,
    val customAttrs: MutableMap<String, Any?> = linkedMapOf()
)

data class PyProperty(
    val getter: PyFunction,
    val setter: PyFunction? = null
)

data class PyClass(
    val name: String,
    val bases: List<PyClass>,
    val members: MutableMap<String, Any?>,
    val doc: String? = null,
    val builtinBases: List<String> = emptyList()
) {
    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)
    override fun toString(): String = "<class '$name'>"
}

data class PyInstance(
    val pyClass: PyClass,
    val fields: MutableMap<String, Any?> = linkedMapOf()
) {
    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)
    override fun toString(): String = "<${pyClass.name} object at 0x${System.identityHashCode(this).toString(16)}>"
}

data class PyBoundMethod(
    val instance: PyInstance,
    val fn: PyFunction
)

data class PyBoundClassMethod(
    val cls: PyClass,
    val fn: PyFunction
)

data class PyBoundBuiltin(
    val instance: PyInstance,
    val fn: PyBuiltin
)

data class PySuper(
    val targetClass: PyClass,
    val instance: PyInstance,
    val mroAfter: List<PyClass> = emptyList()
)

class PyOrderedDict : LinkedHashMap<Any?, Any?>()

data class PyBuiltin(
    val name: String,
    val isStatic: Boolean = false,
    val invoke: suspend (List<Any?>, Map<String, Any?>) -> Any?
)

data class PyBuiltinType(
    val name: String,
    val factory: suspend (List<Any?>, Map<String, Any?>) -> Any?
) {
    override fun toString(): String = "<class '$name'>"
}

class PyLazyProperty(
    val getter: () -> Any?
)

data class PyExceptionValue(
    val typeName: String,
    val message: String,
    val pyClass: PyClass? = null
)

data class PyModule(
    val name: String,
    val members: MutableMap<String, Any?>
)

class PyFile(val file: File, val mode: String) {
    private var writeAppending = mode.contains("a")
    private var cachedLines: List<String>? = null
    private var lineIndex = 0
    var closed = false

    fun readAll(): String {
        if (!file.exists()) return ""
        return file.readText()
    }

    fun readLines(): MutableList<String> {
        if (!file.exists()) return mutableListOf()
        return file.readLines().map { "$it\n" }.toMutableList()
    }

    fun readLine(): String {
        if (cachedLines == null) {
            cachedLines = if (file.exists()) file.readLines().map { "$it\n" } else emptyList()
        }
        val list = cachedLines ?: emptyList()
        return if (lineIndex < list.size) list[lineIndex++] else ""
    }

    fun writeText(text: String): Long {
        file.parentFile?.mkdirs()
        if (writeAppending) {
            file.appendText(text)
        } else {
            file.writeText(text)
            writeAppending = true
        }
        return text.length.toLong()
    }

    fun close() {
        closed = true
    }
}

class PyInterpreterException(
    val rawMessage: String,
    val line: Int,
    val errorType: String = "RuntimeError",
    val errorClass: PyClass? = null
) : RuntimeException(if (line > 0) "Line $line: $rawMessage" else rawMessage)
