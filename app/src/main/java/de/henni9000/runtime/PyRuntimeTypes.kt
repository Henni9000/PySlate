package de.henni9000.runtime

import de.henni9000.model.DebugFrame
import de.henni9000.model.DebugVariable
import kotlinx.coroutines.CompletableDeferred
import java.io.File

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

    private var pendingResume: CompletableDeferred<DebugStepCommand>? = null
    private var stepMode: DebugStepCommand = DebugStepCommand.CONTINUE
    private var stepDepthTarget: Int = Int.MAX_VALUE

    fun reset(debugMode: Boolean, initialBreakpoints: Set<Int>) {
        isDebugMode = debugMode
        breakpoints = initialBreakpoints
        stopRequested = false
        stepMode = DebugStepCommand.CONTINUE
        stepDepthTarget = Int.MAX_VALUE
        pendingResume = null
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
        val cmd = deferred.await()
        pendingResume = null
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

data class PyBytes(val bytes: ByteArray) {
    override fun equals(other: Any?): Boolean = other is PyBytes && bytes.contentEquals(other.bytes)
    override fun hashCode(): Int = bytes.contentHashCode()
    override fun toString(): String = "b'" + bytes.joinToString("") { "\\x%02x".format(it) } + "'"
}

data class PySlice(val start: Any?, val stop: Any?, val step: Any?)

object PyEllipsis {
    override fun toString(): String = "..."
}

class PyGenerator(private val items: List<Any?>) : Iterable<Any?> {
    private var cursor = 0

    fun hasNext(): Boolean = cursor < items.size

    fun nextOrNull(): Pair<Boolean, Any?> {
        return if (cursor < items.size) {
            true to items[cursor++]
        } else {
            false to null
        }
    }

    fun remainingToList(): MutableList<Any?> {
        val rest = if (cursor < items.size) items.subList(cursor, items.size).toMutableList() else mutableListOf()
        cursor = items.size
        return rest
    }

    override fun iterator(): Iterator<Any?> = object : Iterator<Any?> {
        override fun hasNext(): Boolean = this@PyGenerator.hasNext()
        override fun next(): Any? {
            val (ok, v) = nextOrNull()
            if (!ok) throw NoSuchElementException("StopIteration")
            return v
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
    val doc: String? = null
)

data class PyProperty(
    val getter: PyFunction,
    val setter: PyFunction? = null
)

data class PyClass(
    val name: String,
    val bases: List<PyClass>,
    val members: MutableMap<String, Any?>,
    val doc: String? = null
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
    val instance: PyInstance
)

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
    val message: String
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
    val errorType: String = "RuntimeError"
) : RuntimeException(if (line > 0) "Line $line: $rawMessage" else rawMessage)
