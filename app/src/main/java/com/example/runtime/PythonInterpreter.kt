package com.example.runtime

import com.example.model.DebugFrame
import com.example.model.DebugVariable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.io.File
import java.util.ArrayDeque
import kotlin.math.floor
import kotlin.math.pow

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
    val defaultExpr: String?,
    val isVarArgs: Boolean = false,
    val isKwArgs: Boolean = false,
    val isKwOnly: Boolean = false
)

enum class PyTokenType { IDENT, NUMBER, STRING, FSTRING, SYMBOL }
data class PyToken(val type: PyTokenType, val text: String)

data class PyFunction(
    val name: String,
    val params: List<PyParam>,
    val body: List<PyStmt>,
    val closure: PyScope,
    val exprBodyTokens: List<PyToken>? = null,
    val isStatic: Boolean = false,
    val isClassMethod: Boolean = false,
    val isGenerator: Boolean = false,
    val packageContext: String = ""
)

data class PyProperty(
    val getter: PyFunction,
    val setter: PyFunction? = null
)

data class PyClass(
    val name: String,
    val bases: List<PyClass>,
    val members: MutableMap<String, Any?>
)

data class PyInstance(
    val pyClass: PyClass,
    val fields: MutableMap<String, Any?> = linkedMapOf()
)

data class PyBoundMethod(
    val instance: PyInstance,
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
)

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

data class PyStmt(
    val line: Int,
    val indent: Int,
    val raw: String,
    val children: MutableList<PyStmt> = mutableListOf()
)

class PyInterpreterException(
    val rawMessage: String,
    val line: Int,
    val errorType: String = "RuntimeError"
) : RuntimeException(if (line > 0) "Line $line: $rawMessage" else rawMessage)

/**
 * On-device Python 3 interpreter supporting functions, classes/inheritance, lambdas,
 * comprehensions, generators, f-strings with format specs, context managers, exceptions,
 * stdlib modules, local workspace imports, REPL, and step debugging.
 */
class PythonInterpreter(
    val workspaceDir: File?,
    private val installedPackages: Set<String>,
    private val onPrint: suspend (String, Boolean) -> Unit,
    private val controller: DebugSessionController = DebugSessionController(),
    private val onPaused: suspend (DebugPauseSnapshot) -> Unit = {},
    val pygameSession: PygameSession? = null,
    val sitePackagesDir: File? = null,
    val appContext: android.content.Context? = null
) {
    private val globalScope = PyScope().apply {
        setLocal("__name__", "__main__")
    }
    val globals: MutableMap<String, Any?>
        get() = globalScope.locals

    private val callStack = mutableListOf<DebugFrame>()
    private val moduleCache = linkedMapOf<String, PyModule>()
    private val exprTokenCache = HashMap<String, List<PyToken>>(256)
    private val queuedInputs = ArrayDeque<String>()
    private var stepCounter = 0
    internal var activeScope: PyScope = globalScope

    init {
        PythonStdlib.registerBuiltins(this, globalScope)
    }

    fun queueInput(line: String) {
        queuedInputs.addLast(line)
    }

    internal suspend fun emitPrint(text: String, isError: Boolean) {
        onPrint(text, isError)
    }

    internal fun consumeInputLine(): String {
        return if (queuedInputs.isNotEmpty()) queuedInputs.removeFirst() else ""
    }

    fun setCustomArgv(scriptName: String, args: List<String>) {
        val sysMod = moduleCache["sys"] ?: PythonStdlib.createStdlibModule("sys", workspaceDir, this)?.also { moduleCache["sys"] = it }
        if (sysMod != null) {
            val argvList = mutableListOf<Any?>(scriptName)
            argvList.addAll(args)
            sysMod.members["argv"] = argvList
        }
    }

    fun setCustomEnv(envMap: Map<String, String>) {
        val osMod = moduleCache["os"] ?: PythonStdlib.createStdlibModule("os", workspaceDir, this)?.also { moduleCache["os"] = it }
        if (osMod != null) {
            val environ = osMod.members["environ"] as? MutableMap<Any?, Any?>
            if (environ != null) {
                envMap.forEach { (k, v) -> environ[k] = v }
            }
        }
    }

    suspend fun executeScript(fileName: String, source: String) {
        globalScope.setLocal("__name__", "__main__")
        val statements = parseBlockTree(source)
        callStack.clear()
        callStack.add(DebugFrame("<module>", fileName, 1))
        execBlock(statements, globalScope, fileName)
    }

    suspend fun invokePreSaveHook(filePath: String, content: String): String? {
        if (globalScope.locals["on_pre_save"] == null) return null
        globalScope.setLocal("__pyslate_hook_path", filePath)
        globalScope.setLocal("__pyslate_hook_content", content)
        val result = evalExpr("on_pre_save(__pyslate_hook_path, __pyslate_hook_content)", globalScope, 1)
        return result as? String
    }

    suspend fun evaluateReplLine(line: String): String? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null
        val stmts = parseBlockTree(line)
        if (stmts.size == 1 && stmts[0].children.isEmpty() && !isStatementLine(trimmed) &&
            !isAssignment(trimmed) && isAugmentedAssignment(trimmed) == null
        ) {
            val value = evalExpr(trimmed, globalScope, 1)
            return if (value != null) PythonStdlib.formatPyRepr(value) else null
        }
        execBlock(stmts, globalScope, "<repl>")
        return null
    }

    fun evaluateWatchExpression(expr: String, localsSnapshot: List<DebugVariable>): String {
        val clean = expr.trim()
        if (clean.isEmpty()) return ""
        val scope = PyScope(LinkedHashMap(globalScope.locals))
        localsSnapshot.forEach { v ->
            scope.setLocal(v.name, parsePreviewHint(v.valuePreview))
        }
        return runCatching {
            val res = runBlocking { evalExpr(clean, scope, 1) }
            PythonStdlib.formatPyRepr(res)
        }.getOrElse { e -> "<error: ${e.message}>" }
    }

    private fun parsePreviewHint(preview: String): Any? {
        preview.toLongOrNull()?.let { return it }
        preview.toDoubleOrNull()?.let { return it }
        if (preview == "True") return true
        if (preview == "False") return false
        if (preview == "None") return null
        return preview.removeSurrounding("'").removeSurrounding("\"")
    }

    private fun parseBlockTree(source: String): List<PyStmt> {
        val rawLines = source.replace("\r\n", "\n").replace("\r", "\n").lines()
        val logicalLines = mutableListOf<Pair<Int, String>>()

        var inTriple: String? = null
        var singleQuote: Char? = null
        var bracketDepth = 0
        var startLineNo = 1
        val sb = StringBuilder()

        for (idx in rawLines.indices) {
            val line = rawLines[idx]
            if (sb.isEmpty()) {
                startLineNo = idx + 1
            }

            var j = 0
            while (j < line.length) {
                val c = line[j]
                if (inTriple != null) {
                    if (line.startsWith(inTriple, j)) {
                        sb.append(inTriple)
                        inTriple = null
                        j += 3
                    } else if (c == '\\' && j + 1 < line.length) {
                        sb.append(c).append(line[j + 1])
                        j += 2
                    } else {
                        sb.append(c)
                        j++
                    }
                } else if (singleQuote != null) {
                    if (c == '\\' && j + 1 < line.length) {
                        sb.append(c).append(line[j + 1])
                        j += 2
                    } else if (c == singleQuote) {
                        sb.append(c)
                        singleQuote = null
                        j++
                    } else {
                        sb.append(c)
                        j++
                    }
                } else {
                    if (c == '#') {
                        break // strip trailing comment outside quotes
                    } else if (line.startsWith("\"\"\"", j) || line.startsWith("'''", j)) {
                        inTriple = line.substring(j, j + 3)
                        sb.append(inTriple)
                        j += 3
                    } else if (c == '"' || c == '\'') {
                        singleQuote = c
                        sb.append(c)
                        j++
                    } else {
                        if (c == '(' || c == '[' || c == '{') bracketDepth++
                        else if (c == ')' || c == ']' || c == '}') bracketDepth = (bracketDepth - 1).coerceAtLeast(0)
                        sb.append(c)
                        j++
                    }
                }
            }

            val explicitCont = inTriple == null && singleQuote == null && hasOddTrailingBackslash(sb)
            if (explicitCont) {
                sb.deleteCharAt(sb.length - 1)
                sb.append(' ')
                continue
            }

            if (inTriple != null) {
                sb.append('\n')
                continue
            }
            if (bracketDepth > 0) {
                sb.append(' ')
                continue
            }

            val accumulated = sb.toString()
            sb.clear()
            singleQuote = null
            bracketDepth = 0
            if (accumulated.isNotBlank()) {
                logicalLines.add(startLineNo to accumulated)
            }
        }

        if (sb.isNotEmpty() && sb.toString().isNotBlank()) {
            logicalLines.add(startLineNo to sb.toString())
        }

        val root = mutableListOf<PyStmt>()
        val stack = mutableListOf<PyStmt>()

        fun attachStmt(stmt: PyStmt) {
            if (stack.isEmpty()) root.add(stmt) else stack.last().children.add(stmt)
        }

        for ((lineNo, text) in logicalLines) {
            val indent = text.takeWhile { it == ' ' || it == '\t' }.replace("\t", "    ").length
            val trimmed = text.trim()
            if (trimmed.isEmpty()) continue

            while (stack.isNotEmpty() && indent <= stack.last().indent) {
                stack.removeAt(stack.lastIndex)
            }

            if (isCompoundHeaderCandidate(trimmed)) {
                val colonIdx = findTopLevelColon(trimmed)
                if (colonIdx != -1) {
                    val headerPart = trimmed.substring(0, colonIdx + 1).trim()
                    val inlineBody = trimmed.substring(colonIdx + 1).trim()
                    val headerStmt = PyStmt(lineNo, indent, headerPart)
                    attachStmt(headerStmt)
                    if (inlineBody.isEmpty()) {
                        stack.add(headerStmt)
                    } else {
                        for (part in splitTopLevelSemicolons(inlineBody)) {
                            headerStmt.children.add(PyStmt(lineNo, indent + 4, part))
                        }
                    }
                    continue
                }
            }

            for (part in splitTopLevelSemicolons(trimmed)) {
                attachStmt(PyStmt(lineNo, indent, part))
            }
        }
        return root
    }

    private fun hasOddTrailingBackslash(sb: CharSequence): Boolean {
        var count = 0
        var i = sb.length - 1
        while (i >= 0 && sb[i] == '\\') {
            count++
            i--
        }
        return count % 2 == 1
    }

    private fun isCompoundHeaderCandidate(trimmed: String): Boolean {
        return Regex("""^(if|elif|else|for|while|def|async\s+def|class|with|try|except|finally|match|case)\b""").containsMatchIn(trimmed)
    }

    private fun blockContainsYield(stmts: List<PyStmt>): Boolean {
        for (s in stmts) {
            val r = s.raw
            if (r == "yield" || r.startsWith("yield ")) return true
            if (r.startsWith("def ") || r.startsWith("async def ") || r.startsWith("class ")) continue
            if (blockContainsYield(s.children)) return true
        }
        return false
    }

    private suspend fun execBlock(
        stmts: List<PyStmt>,
        scope: PyScope,
        fileName: String,
        currentPackage: String = ""
    ): PySignal? {
        val prevScope = activeScope
        activeScope = scope
        try {
            val pendingDecorators = mutableListOf<String>()
            var i = 0
        while (i < stmts.size) {
            if (++stepCounter % 500 == 0) yield()
            if (controller.stopRequested) throw InterruptedException("Execution stopped")

            val stmt = stmts[i]
            if (controller.isDebugMode) {
                controller.checkPause(
                    fileName = fileName,
                    lineNumber = stmt.line,
                    depth = callStack.size,
                    callStack = callStack.toList(),
                    localsMap = scope.locals,
                    globalsMap = globals,
                    onPaused = onPaused
                )
            }

            val raw = stmt.raw
            when {
                raw.startsWith("@") -> {
                    pendingDecorators.add(raw.removePrefix("@").trim())
                }
                raw == "pass" -> Unit
                raw == "break" -> return PySignal.Break
                raw == "continue" -> return PySignal.Continue
                raw == "yield" -> {
                    scope.effectiveYieldSink()?.add(null)
                }
                raw.startsWith("yield from ") -> {
                    val expr = raw.removePrefix("yield from ").trim()
                    val iter = PythonStdlib.toIterable(evalExpr(expr, scope, stmt.line), stmt.line, this)
                    scope.effectiveYieldSink()?.let { sink ->
                        for (item in iter) sink.add(item)
                    }
                }
                raw.startsWith("yield ") -> {
                    val expr = raw.removePrefix("yield ").trim()
                    val value = evalExpr(expr, scope, stmt.line)
                    scope.effectiveYieldSink()?.add(value)
                }
                raw == "return" -> return PySignal.Return(null)
                raw.startsWith("return ") -> {
                    val expr = raw.removePrefix("return ").trim()
                    return PySignal.Return(evalExpr(expr, scope, stmt.line))
                }
                raw.startsWith("global ") -> {
                    raw.removePrefix("global ").split(",").forEach { name ->
                        val clean = name.trim()
                        if (clean.isNotEmpty()) scope.globalNames.add(clean)
                    }
                }
                raw.startsWith("nonlocal ") -> {
                    raw.removePrefix("nonlocal ").split(",").forEach { name ->
                        val clean = name.trim()
                        if (clean.isNotEmpty()) scope.nonlocalNames.add(clean)
                    }
                }
                raw.startsWith("del ") -> {
                    val targets = splitTopLevelCommas(raw.removePrefix("del ").trim())
                    for (t in targets) deleteLhs(t, scope, stmt.line)
                }
                raw == "raise" -> throw PyInterpreterException("RuntimeError: active exception re-raised", stmt.line, "RuntimeError")
                raw.startsWith("raise ") -> {
                    val expr = raw.removePrefix("raise ").trim()
                    val v = evalExpr(expr, scope, stmt.line)
                    if (v is PyExceptionValue) {
                        throw PyInterpreterException(v.message, stmt.line, v.typeName)
                    } else {
                        throw PyInterpreterException(v?.toString() ?: "Exception raised", stmt.line, "Exception")
                    }
                }
                raw.startsWith("import ") -> execImport(raw.removePrefix("import ").trim(), scope, stmt.line, currentPackage)
                raw.startsWith("from ") -> execFromImport(raw, scope, stmt.line, currentPackage)
                raw.startsWith("def ") || raw.startsWith("async def ") -> {
                    val clean = raw.removePrefix("async ").trim()
                    val header = clean.removePrefix("def ").removeSuffix(":").trim()
                    val fnName = header.substringBefore("(").trim()
                    val openIdx = header.indexOf("(")
                    val closeIdx = header.lastIndexOf(")")
                    val paramsRaw = if (openIdx != -1 && closeIdx > openIdx) header.substring(openIdx + 1, closeIdx) else ""
                    val params = parseParamDefs(paramsRaw)
                    val isStatic = pendingDecorators.any { it == "staticmethod" }
                    val isClassMethod = pendingDecorators.any { it == "classmethod" }
                    val hasPropertyDec = pendingDecorators.any { it == "property" }
                    val setterDec = pendingDecorators.firstOrNull { it.endsWith(".setter") }
                    val isGen = blockContainsYield(stmt.children)
                    val rawFn = PyFunction(
                        name = fnName,
                        params = params,
                        body = stmt.children,
                        closure = scope,
                        exprBodyTokens = null,
                        isStatic = isStatic,
                        isClassMethod = isClassMethod,
                        isGenerator = isGen,
                        packageContext = currentPackage
                    )
                    var fnObj: Any? = if (hasPropertyDec) {
                        PyProperty(getter = rawFn)
                    } else if (setterDec != null) {
                        val propName = setterDec.removeSuffix(".setter").trim()
                        val existing = scope.locals[propName] as? PyProperty
                        if (existing != null) existing.copy(setter = rawFn) else PyProperty(getter = rawFn, setter = rawFn)
                    } else {
                        rawFn
                    }
                    for (dec in pendingDecorators.asReversed()) {
                        if (dec != "staticmethod" && dec != "classmethod" && dec != "property" && !dec.endsWith(".setter")) {
                            val decFn = runCatching { evalExpr(dec, scope, stmt.line) }.getOrNull()
                            if (decFn != null) {
                                fnObj = callCallable(decFn, listOf(fnObj), emptyMap(), stmt.line)
                            }
                        }
                    }
                    pendingDecorators.clear()
                    val targetName = setterDec?.removeSuffix(".setter")?.trim() ?: fnName
                    scope.set(targetName, fnObj)
                }
                raw.startsWith("class ") && raw.endsWith(":") -> {
                    val header = raw.removePrefix("class ").removeSuffix(":").trim()
                    val clsName = header.substringBefore("(").trim()
                    val bases = mutableListOf<PyClass>()
                    if (header.contains("(") && header.contains(")")) {
                        val basesRaw = header.substringAfter("(").substringBeforeLast(")")
                        for (b in splitTopLevelCommas(basesRaw)) {
                            val baseVal = runCatching { evalExpr(b, scope, stmt.line) }.getOrNull()
                            if (baseVal is PyClass) bases.add(baseVal)
                        }
                    }
                    val classScope = PyScope(parent = scope)
                    classScope.locals["__annotations__"] = linkedMapOf<Any?, Any?>()
                    execBlock(stmt.children, classScope, fileName, currentPackage)
                    var clsObj: Any? = PyClass(clsName, bases, classScope.locals)
                    for (dec in pendingDecorators.asReversed()) {
                        val decFn = runCatching { evalExpr(dec, scope, stmt.line) }.getOrNull()
                        if (decFn != null) {
                            clsObj = callCallable(decFn, listOf(clsObj), emptyMap(), stmt.line)
                        }
                    }
                    pendingDecorators.clear()
                    scope.set(clsName, clsObj)
                }
                raw.startsWith("with ") && raw.endsWith(":") -> {
                    val spec = raw.removePrefix("with ").removeSuffix(":").trim()
                    val items = splitTopLevelCommas(spec)
                    val managers = mutableListOf<Any?>()
                    try {
                        for (item in items) {
                            val asMatch = Regex("""^(.+?)\s+as\s+([a-zA-Z_]\w*)$""").find(item.trim())
                            val mgrExpr = asMatch?.groupValues?.get(1)?.trim() ?: item.trim()
                            val varName = asMatch?.groupValues?.get(2)?.trim()
                            val mgr = evalExpr(mgrExpr, scope, stmt.line)
                            managers.add(mgr)
                            val entered = runCatching {
                                val enterFn = resolveAttr(mgr, "__enter__", stmt.line)
                                callCallable(enterFn, emptyList(), emptyMap(), stmt.line)
                            }.getOrElse { mgr }
                            if (varName != null) {
                                scope.set(varName, entered)
                            }
                        }
                        val sig = execBlock(stmt.children, scope, fileName, currentPackage)
                        if (sig != null) return sig
                    } finally {
                        for (mgr in managers.asReversed()) {
                            runCatching {
                                val exitFn = resolveAttr(mgr, "__exit__", stmt.line)
                                callCallable(exitFn, listOf(null, null, null), emptyMap(), stmt.line)
                            }
                        }
                    }
                }
                raw.startsWith("match ") && raw.endsWith(":") -> {
                    val subjectExpr = raw.removePrefix("match ").removeSuffix(":").trim()
                    val subject = evalExpr(subjectExpr, scope, stmt.line)
                    for (caseStmt in stmt.children) {
                        val caseRaw = caseStmt.raw
                        if (!caseRaw.startsWith("case ") || !caseRaw.endsWith(":")) continue
                        val caseBodyHeader = caseRaw.removePrefix("case ").removeSuffix(":").trim()
                        val ifIdx = findTopLevelWord(caseBodyHeader, "if")
                        val patternPart = if (ifIdx != -1) caseBodyHeader.substring(0, ifIdx).trim() else caseBodyHeader
                        val guardPart = if (ifIdx != -1) caseBodyHeader.substring(ifIdx + 2).trim() else null
                        val bindings = linkedMapOf<String, Any?>()
                        if (matchPattern(patternPart, subject, bindings, scope, caseStmt.line)) {
                            val prevVals = bindings.mapValues { (k, _) -> scope.locals.containsKey(k) to scope.locals[k] }
                            bindings.forEach { (k, v) -> scope.set(k, v) }
                            val guardOk = if (guardPart != null) {
                                PythonStdlib.isTruthy(evalExpr(guardPart, scope, caseStmt.line))
                            } else true
                            if (guardOk) {
                                val sig = execBlock(caseStmt.children, scope, fileName, currentPackage)
                                if (sig != null) return sig
                                break
                            } else {
                                prevVals.forEach { (k, prev) ->
                                    if (prev.first) scope.locals[k] = prev.second else scope.locals.remove(k)
                                }
                            }
                        }
                    }
                }
                raw.startsWith("if ") && raw.endsWith(":") -> {
                    var executed = false
                    val cond = PythonStdlib.isTruthy(evalExpr(raw.removePrefix("if ").removeSuffix(":").trim(), scope, stmt.line))
                    if (cond) {
                        executed = true
                        val sig = execBlock(stmt.children, scope, fileName, currentPackage)
                        if (sig != null) return sig
                    }
                    var j = i + 1
                    while (j < stmts.size && (stmts[j].raw.startsWith("elif ") || Regex("""^else\s*:""").containsMatchIn(stmts[j].raw))) {
                        val branch = stmts[j]
                        if (!executed) {
                            if (branch.raw.startsWith("elif ")) {
                                val elifCond = PythonStdlib.isTruthy(evalExpr(branch.raw.removePrefix("elif ").removeSuffix(":").trim(), scope, branch.line))
                                if (elifCond) {
                                    executed = true
                                    val sig = execBlock(branch.children, scope, fileName, currentPackage)
                                    if (sig != null) return sig
                                }
                            } else {
                                executed = true
                                val sig = execBlock(branch.children, scope, fileName, currentPackage)
                                if (sig != null) return sig
                            }
                        }
                        j++
                    }
                    i = j - 1
                }
                raw.startsWith("for ") && raw.endsWith(":") -> {
                    val header = raw.removePrefix("for ").removeSuffix(":").trim()
                    val inIdx = findTopLevelWord(header, "in")
                    if (inIdx == -1) throw PyInterpreterException("SyntaxError: invalid for loop syntax", stmt.line, "SyntaxError")
                    val targetStr = header.substring(0, inIdx).trim()
                    val iterExpr = header.substring(inIdx + 2).trim()
                    val iterable = PythonStdlib.toIterable(evalExpr(iterExpr, scope, stmt.line), stmt.line, this)
                    var broke = false
                    for (item in iterable) {
                        assignUnpacked(targetStr, item, scope, stmt.line)
                        val sig = execBlock(stmt.children, scope, fileName, currentPackage)
                        if (sig is PySignal.Break) { broke = true; break }
                        if (sig is PySignal.Return) return sig
                    }
                    if (i + 1 < stmts.size && Regex("""^else\s*:""").containsMatchIn(stmts[i + 1].raw)) {
                        if (!broke) {
                            val sig = execBlock(stmts[i + 1].children, scope, fileName, currentPackage)
                            if (sig != null) return sig
                        }
                        i++
                    }
                }
                raw.startsWith("while ") && raw.endsWith(":") -> {
                    val condExpr = raw.removePrefix("while ").removeSuffix(":").trim()
                    var guard = 0
                    var broke = false
                    while (PythonStdlib.isTruthy(evalExpr(condExpr, scope, stmt.line))) {
                        yield()
                        if (controller.stopRequested) throw InterruptedException("Execution stopped")
                        if (pygameSession?.isWindowOpen != true && ++guard > 100_000) {
                            throw PyInterpreterException("Loop safety limit reached (100k iterations)", stmt.line)
                        }
                        val sig = execBlock(stmt.children, scope, fileName, currentPackage)
                        if (sig is PySignal.Break) { broke = true; break }
                        if (sig is PySignal.Return) return sig
                    }
                    if (i + 1 < stmts.size && Regex("""^else\s*:""").containsMatchIn(stmts[i + 1].raw)) {
                        if (!broke) {
                            val sig = execBlock(stmts[i + 1].children, scope, fileName, currentPackage)
                            if (sig != null) return sig
                        }
                        i++
                    }
                }
                Regex("""^try\s*:""").containsMatchIn(raw) -> {
                    var k = i + 1
                    val exceptStmts = mutableListOf<PyStmt>()
                    var elseStmt: PyStmt? = null
                    var finallyStmt: PyStmt? = null
                    while (k < stmts.size) {
                        val r = stmts[k].raw
                        when {
                            r.startsWith("except") -> exceptStmts.add(stmts[k])
                            Regex("""^else\s*:""").containsMatchIn(r) -> elseStmt = stmts[k]
                            Regex("""^finally\s*:""").containsMatchIn(r) -> finallyStmt = stmts[k]
                            else -> break
                        }
                        k++
                    }
                    var sig: PySignal? = null
                    var caught = false
                    try {
                        try {
                            sig = execBlock(stmt.children, scope, fileName, currentPackage)
                        } catch (e: Exception) {
                            if (e is InterruptedException) throw e
                            caught = true
                            val errType = (e as? PyInterpreterException)?.errorType ?: "RuntimeError"
                            val errMsg = (e as? PyInterpreterException)?.rawMessage ?: (e.message ?: "Error")
                            var handled = false
                            for (exStmt in exceptStmts) {
                                if (matchesExceptClause(exStmt.raw, errType)) {
                                    handled = true
                                    val asMatch = Regex("""except\s+.*?\bas\s+([a-zA-Z_]\w*)\s*:""").find(exStmt.raw)
                                    if (asMatch != null) {
                                        scope.set(asMatch.groupValues[1], PyExceptionValue(errType, errMsg))
                                    }
                                    sig = execBlock(exStmt.children, scope, fileName, currentPackage)
                                    break
                                }
                            }
                            if (!handled) throw e
                        }
                        if (!caught && sig == null && elseStmt != null) {
                            sig = execBlock(elseStmt.children, scope, fileName, currentPackage)
                        }
                    } finally {
                        if (finallyStmt != null) {
                            val fSig = execBlock(finallyStmt.children, scope, fileName, currentPackage)
                            if (fSig != null) sig = fSig
                        }
                    }
                    if (sig != null) return sig
                    i = k - 1
                }
                raw.startsWith("assert ") -> {
                    val body = raw.removePrefix("assert ").trim()
                    val parts = splitTopLevelCommas(body)
                    val expr = parts.firstOrNull() ?: body
                    if (!PythonStdlib.isTruthy(evalExpr(expr, scope, stmt.line))) {
                        val msg = if (parts.size > 1) evalExpr(parts[1], scope, stmt.line)?.toString() else expr
                        throw PyInterpreterException("AssertionError: $msg", stmt.line, "AssertionError")
                    }
                }
                isAugmentedAssignment(raw) != null -> {
                    val (lhs, op, rhs) = isAugmentedAssignment(raw)!!
                    val cur = evalExpr(lhs, scope, stmt.line)
                    val delta = evalExpr(rhs, scope, stmt.line)
                    val baseOp = op.removeSuffix("=")
                    val next = applyBinary(baseOp, cur, delta, stmt.line)
                    assignLhs(lhs, next, scope, stmt.line)
                }
                isAssignment(raw) -> {
                    val eqIndices = findAllAssignmentEquals(raw)
                    val lastEq = eqIndices.last()
                    val rhs = raw.substring(lastEq + 1).trim()
                    val value = evalExpr(rhs, scope, stmt.line)
                    for (tIdx in eqIndices.indices.reversed()) {
                        val start = if (tIdx == 0) 0 else eqIndices[tIdx - 1] + 1
                        val end = eqIndices[tIdx]
                        val lhs = raw.substring(start, end).trim()
                        assignLhs(lhs, value, scope, stmt.line)
                    }
                }
                isTypeAnnotationOnly(raw) -> {
                    val colonIdx = findTopLevelColon(raw)
                    if (colonIdx > 0) {
                        val fieldName = raw.substring(0, colonIdx).trim()
                        val annText = raw.substring(colonIdx + 1).trim()
                        @Suppress("UNCHECKED_CAST")
                        val annMap = scope.locals["__annotations__"] as? MutableMap<Any?, Any?>
                        annMap?.set(fieldName, annText)
                    }
                }
                else -> {
                    evalExpr(raw, scope, stmt.line)
                }
            }
            i++
        }
        return null
        } finally {
            activeScope = prevScope
        }
    }

    private fun matchesExceptClause(rawHeader: String, errType: String): Boolean {
        val spec = rawHeader.removePrefix("except").substringBefore(" as ").substringBefore(":").trim()
        if (spec.isEmpty() || spec == "Exception" || spec == "BaseException") return true
        val cleaned = spec.removeSurrounding("(", ")")
        return cleaned.split(",").any { name ->
            when (val t = name.trim()) {
                errType, "Exception", "BaseException" -> true
                "LookupError" -> errType in setOf("KeyError", "IndexError")
                "ArithmeticError" -> errType in setOf("ZeroDivisionError", "OverflowError", "FloatingPointError")
                "OSError", "IOError" -> errType in setOf("FileNotFoundError", "PermissionError", "IsADirectoryError")
                "ImportError" -> errType in setOf("ImportError", "ModuleNotFoundError")
                "ModuleNotFoundError" -> errType == "ImportError"
                else -> false
            }
        }
    }

    private suspend fun matchPattern(
        patternRaw: String,
        subject: Any?,
        bindings: MutableMap<String, Any?>,
        scope: PyScope,
        line: Int
    ): Boolean {
        val p = patternRaw.trim()
        if (p == "_") return true

        // Handle `pattern as alias`
        val asIdx = findTopLevelWord(p, "as")
        if (asIdx != -1) {
            val innerPat = p.substring(0, asIdx).trim()
            val alias = p.substring(asIdx + 2).trim()
            if (!matchPattern(innerPat, subject, bindings, scope, line)) return false
            if (alias != "_") bindings[alias] = subject
            return true
        }

        // Handle OR patterns `a | b`
        val orParts = splitTopLevelChar(p, '|')
        if (orParts.size > 1) {
            for (part in orParts) {
                val sub = linkedMapOf<String, Any?>()
                if (matchPattern(part, subject, sub, scope, line)) {
                    bindings.putAll(sub)
                    return true
                }
            }
            return false
        }

        // Sequence pattern `[...]` or `(...)`
        if ((p.startsWith("[") && p.endsWith("]")) || (p.startsWith("(") && p.endsWith(")"))) {
            if (subject !is List<*>) return false
            val inner = p.substring(1, p.length - 1).trim()
            if (inner.isEmpty()) return subject.isEmpty()
            val elemPats = splitTopLevelCommas(inner)
            val starIdx = elemPats.indexOfFirst { it.trim().startsWith("*") }
            if (starIdx == -1) {
                if (subject.size != elemPats.size) return false
                return elemPats.indices.all { idx -> matchPattern(elemPats[idx], subject[idx], bindings, scope, line) }
            } else {
                val before = starIdx
                val after = elemPats.size - 1 - starIdx
                if (subject.size < before + after) return false
                for (k in 0 until before) {
                    if (!matchPattern(elemPats[k], subject[k], bindings, scope, line)) return false
                }
                val starName = elemPats[starIdx].trim().removePrefix("*").trim()
                val starEnd = subject.size - after
                if (starName != "_" && starName.isNotEmpty()) {
                    bindings[starName] = subject.subList(before, starEnd).toMutableList()
                }
                for (k in 0 until after) {
                    if (!matchPattern(elemPats[starIdx + 1 + k], subject[starEnd + k], bindings, scope, line)) return false
                }
                return true
            }
        }

        // Mapping pattern `{"k": pat}`
        if (p.startsWith("{") && p.endsWith("}")) {
            if (subject !is Map<*, *>) return false
            val inner = p.substring(1, p.length - 1).trim()
            if (inner.isEmpty()) return true
            for (entry in splitTopLevelCommas(inner)) {
                val colon = findTopLevelColon(entry)
                if (colon == -1) return false
                val kExpr = entry.substring(0, colon).trim()
                val vPat = entry.substring(colon + 1).trim()
                val key = evalExpr(kExpr, scope, line)
                if (!subject.containsKey(key)) return false
                if (!matchPattern(vPat, subject[key], bindings, scope, line)) return false
            }
            return true
        }

        // Literal (True, False, None, numbers, quoted strings) or dotted constant (`Color.RED`)
        if (p in setOf("True", "False", "None") ||
            p.startsWith("'") || p.startsWith("\"") ||
            p.firstOrNull()?.let { it.isDigit() || it == '-' } == true ||
            (p.contains(".") && !p.contains(" "))
        ) {
            val lit = runCatching { evalExpr(p, scope, line) }.getOrNull()
            return pyEquals(subject, lit)
        }

        // Capture identifier
        if (Regex("""^[a-zA-Z_]\w*$""").matches(p)) {
            bindings[p] = subject
            return true
        }
        return false
    }

    private suspend fun execImport(
        spec: String,
        scope: PyScope,
        line: Int,
        currentPackage: String = ""
    ) {
        for (part in splitTopLevelCommas(spec)) {
            val trimmed = part.trim()
            if (trimmed.isEmpty()) continue
            val asMatch = Regex("""^(.+?)\s+as\s+([a-zA-Z_]\w*)$""").find(trimmed)
            if (asMatch != null) {
                val modName = asMatch.groupValues[1].trim()
                val alias = asMatch.groupValues[2].trim()
                scope.set(alias, loadModulePath(modName, line, currentPackage))
            } else {
                val topName = trimmed.substringBefore(".")
                val mod = loadModulePath(trimmed, line, currentPackage)
                val topMod = loadModule(topName, line)
                if (trimmed.contains(".")) {
                    val sub = trimmed.substringAfter(".")
                    topMod.members[sub.substringBefore(".")] = mod
                }
                scope.set(topName, topMod)
            }
        }
    }

    private suspend fun execFromImport(
        raw: String,
        scope: PyScope,
        line: Int,
        currentPackage: String = ""
    ) {
        val match = Regex("""^from\s+(\S+)\s+import\s+(.+)$""").find(raw)
            ?: throw PyInterpreterException("SyntaxError: invalid from-import syntax", line, "SyntaxError")
        val rawModSpec = match.groupValues[1].trim()
        val resolvedModName = resolveRelativeModuleName(rawModSpec, currentPackage, line)
        val items = match.groupValues[2].trim().removeSurrounding("(", ")")
        val mod = loadModulePath(resolvedModName, line, currentPackage)
        for (item in splitTopLevelCommas(items)) {
            val clean = item.trim()
            if (clean.isBlank()) continue
            val asMatch = Regex("""^(.+?)\s+as\s+([a-zA-Z_]\w*)$""").find(clean)
            val name = asMatch?.groupValues?.get(1)?.trim() ?: clean
            val alias = asMatch?.groupValues?.get(2)?.trim() ?: clean
            if (name == "*") {
                mod.members.forEach { (k, v) -> if (!k.startsWith("__")) scope.set(k, v) }
            } else {
                val member = mod.members[name]
                    ?: runCatching { loadModulePath("$resolvedModName.$name", line, currentPackage) }.getOrNull()
                    ?: throw PyInterpreterException("ImportError: cannot import name '$name' from '$resolvedModName'", line, "ImportError")
                scope.set(alias, member)
            }
        }
    }

    private fun resolveRelativeModuleName(spec: String, currentPackage: String, line: Int): String {
        val dots = spec.takeWhile { it == '.' }.length
        if (dots == 0) return spec
        val relTail = spec.drop(dots)
        val pkgParts = currentPackage.split(".").filter { it.isNotEmpty() }.toMutableList()
        val pops = dots - 1
        if (pops > pkgParts.size) {
            throw PyInterpreterException("ImportError: attempted relative import beyond top-level package", line, "ImportError")
        }
        repeat(pops) { pkgParts.removeAt(pkgParts.lastIndex) }
        val base = pkgParts.joinToString(".")
        return when {
            base.isEmpty() -> relTail.ifEmpty {
                throw PyInterpreterException("ImportError: attempted relative import with no known parent package", line, "ImportError")
            }
            relTail.isEmpty() -> base
            else -> "$base.$relTail"
        }
    }

    private suspend fun loadModulePath(
        modPath: String,
        line: Int,
        @Suppress("UNUSED_PARAMETER") currentPackage: String = ""
    ): PyModule {
        moduleCache[modPath]?.let { return it }
        val parts = modPath.split(".").filter { it.isNotEmpty() }
        if (parts.isEmpty()) throw PyInterpreterException("ImportError: empty module name", line, "ImportError")
        var cur = loadModule(parts[0], line)
        var prefix = parts[0]
        for (idx in 1 until parts.size) {
            val part = parts[idx]
            prefix = "$prefix.$part"
            val existing = cur.members[part]
            cur = if (existing is PyModule) {
                existing
            } else {
                val subMod = loadModule(prefix, line)
                cur.members[part] = subMod
                subMod
            }
        }
        return cur
    }

    private suspend fun loadModule(modName: String, line: Int): PyModule {
        moduleCache[modName]?.let { return it }

        val top = modName.substringBefore(".")
        if (!modName.contains(".")) {
            PythonStdlib.createStdlibModule(top, workspaceDir, this)?.let {
                moduleCache[top] = it
                return it
            }
        }

        // Search local workspace directory and active env site-packages for .py files and package folders (__init__.py)
        val relPathParts = modName.split(".")
        val relJoined = relPathParts.joinToString("/")
        val searchRoots = listOfNotNull(workspaceDir, sitePackagesDir).filter { it.exists() }
        for (root in searchRoots) {
            val initFile = File(root, "$relJoined/__init__.py")
            val pyFile = File(root, "$relJoined.py")
            val dirOnly = File(root, relJoined)
            when {
                initFile.exists() && initFile.isFile -> {
                    val pkgMod = PyModule(modName, linkedMapOf("__name__" to modName, "__package__" to modName, "__file__" to initFile.absolutePath))
                    moduleCache[modName] = pkgMod // pre-register for circular import safety
                    val modScope = PyScope(pkgMod.members).apply {
                        setLocal("__name__", modName)
                        setLocal("__package__", modName)
                        setLocal("__file__", initFile.absolutePath)
                    }
                    PythonStdlib.registerBuiltins(this, modScope)
                    val stmts = parseBlockTree(initFile.readText())
                    execBlock(stmts, modScope, initFile.name, modName)
                    return pkgMod
                }
                pyFile.exists() && pyFile.isFile -> {
                    val parentPkg = relPathParts.dropLast(1).joinToString(".")
                    val pyMod = PyModule(modName, linkedMapOf("__name__" to modName, "__package__" to parentPkg, "__file__" to pyFile.absolutePath))
                    moduleCache[modName] = pyMod // pre-register for circular import safety
                    val modScope = PyScope(pyMod.members).apply {
                        setLocal("__name__", modName)
                        setLocal("__package__", parentPkg)
                        setLocal("__file__", pyFile.absolutePath)
                    }
                    PythonStdlib.registerBuiltins(this, modScope)
                    val stmts = parseBlockTree(pyFile.readText())
                    execBlock(stmts, modScope, pyFile.name, parentPkg)
                    return pyMod
                }
                dirOnly.exists() && dirOnly.isDirectory -> {
                    val nsMod = PyModule(modName, linkedMapOf("__name__" to modName, "__package__" to modName))
                    moduleCache[modName] = nsMod
                    return nsMod
                }
            }
        }

        if (!modName.contains(".")) {
            val pypiAlias = ImportResolver.IMPORT_TO_PYPI_MAP[top] ?: top
            val isInstalled = installedPackages.any { it.equals(top, true) || it.equals(pypiAlias, true) }
            PythonStdlib.createPackageModule(top)?.let { pkgMod ->
                if (isInstalled || top.equals("requests", ignoreCase = true) || top.equals("yaml", ignoreCase = true)) {
                    moduleCache[top] = pkgMod
                    return pkgMod
                }
            }
            if (isInstalled) {
                return PyModule(top, linkedMapOf("__version__" to "installed")).also { moduleCache[top] = it }
            }
        } else {
            // Submodule inside an already-resolved stdlib or package module (e.g. urllib.parse, os.path)
            val parent = moduleCache[modName.substringBeforeLast(".")]
            val leaf = modName.substringAfterLast(".")
            val child = parent?.members?.get(leaf)
            if (child is PyModule) {
                moduleCache[modName] = child
                return child
            }
        }
        throw PyInterpreterException("ModuleNotFoundError: No module named '$modName'", line, "ImportError")
    }

    internal suspend fun evalExpr(expr: String, scope: PyScope, line: Int): Any? {
        val trimmed = expr.trim()
        if (trimmed.isEmpty()) return null
        val tokens = if (trimmed.length <= 512) {
            exprTokenCache[trimmed] ?: tokenize(trimmed).also { toks ->
                if (exprTokenCache.size >= 2048) exprTokenCache.clear()
                exprTokenCache[trimmed] = toks
            }
        } else {
            tokenize(trimmed)
        }
        if (tokens.isEmpty()) return null
        val parser = ExprParser(tokens, scope, line)
        return parser.parseExprOrTuple()
    }

    internal fun lookupClassMember(cls: PyClass, name: String): Any? {
        cls.members[name]?.let { return it }
        for (base in cls.bases) {
            lookupClassMember(base, name)?.let { return it }
        }
        return null
    }

    internal suspend fun formatPyStrAsync(v: Any?, line: Int): String {
        if (v is PyInstance) {
            val instStr = v.fields["__str__"]
            val clsStr = lookupClassMember(v.pyClass, "__str__")
            when {
                instStr is PyFunction -> return callCallable(PyBoundMethod(v, instStr), emptyList(), emptyMap(), line)?.toString() ?: ""
                instStr is PyBuiltin -> return instStr.invoke(emptyList(), emptyMap())?.toString() ?: ""
                clsStr is PyFunction -> return callCallable(PyBoundMethod(v, clsStr), emptyList(), emptyMap(), line)?.toString() ?: ""
                clsStr is PyBuiltin -> return clsStr.invoke(if (clsStr.isStatic) emptyList() else listOf(v), emptyMap())?.toString() ?: ""
            }
        }
        return PythonStdlib.formatPyStr(v)
    }

    private inner class ExprParser(
        private val tokens: List<PyToken>,
        private val scope: PyScope,
        private val line: Int
    ) {
        private var pos = 0

        private fun peek(offset: Int = 0): PyToken? = tokens.getOrNull(pos + offset)
        private fun consume(): PyToken = tokens[pos++]
        private fun match(text: String): Boolean {
            if (peek()?.text == text) {
                pos++
                return true
            }
            return false
        }

        suspend fun parseExprOrTuple(): Any? {
            val first = parseLambda()
            if (peek()?.text == ",") {
                val items = mutableListOf(first)
                while (match(",")) {
                    if (peek() == null) break
                    items.add(parseLambda())
                }
                return PyTuple(items)
            }
            return first
        }

        suspend fun parseLambda(): Any? {
            if (peek()?.type == PyTokenType.IDENT && peek()?.text == "lambda") {
                consume()
                val paramTokens = collectUntilTopLevel(listOf(":"))
                if (!match(":")) throw PyInterpreterException("SyntaxError: expected ':' in lambda", line, "SyntaxError")
                val rawParams = paramTokens.joinToString(" ") { it.text }.replace(" = ", "=").replace(" , ", ",")
                val params = parseParamDefs(rawParams)
                val bodyTokens = mutableListOf<PyToken>()
                var depth = 0
                while (peek() != null) {
                    val t = peek()!!
                    if (depth == 0 && t.text in listOf(",", ")", "]", "}", "for", "if", "else")) {
                        // inside list/call arg, stop at outer delimiter; ternary `if` inside lambda handled if balanced
                        if (t.text in listOf(",", ")", "]", "}")) break
                    }
                    if (t.text in listOf("(", "[", "{")) depth++
                    if (t.text in listOf(")", "]", "}")) {
                        if (depth == 0) break
                        depth--
                    }
                    bodyTokens.add(consume())
                }
                return PyFunction("<lambda>", params, emptyList(), scope, exprBodyTokens = bodyTokens)
            }
            if (peek()?.type == PyTokenType.IDENT && peek(1)?.text == ":=") {
                val targetName = consume().text
                consume() // :=
                val assigned = parseLambda()
                scope.set(targetName, assigned)
                return assigned
            }
            return parseTernary()
        }

        private fun skipExpressionUntil(stopWords: Set<String>) {
            var depth = 0
            var inLambdaParams = false
            while (peek() != null) {
                val t = peek()!!
                if (depth == 0) {
                    if (t.text == "lambda") {
                        inLambdaParams = true
                    } else if (t.text == ":" && inLambdaParams) {
                        inLambdaParams = false
                        consume()
                        continue
                    } else if (t.text in stopWords) {
                        break
                    }
                }
                if (t.text in listOf("(", "[", "{")) depth++
                else if (t.text in listOf(")", "]", "}")) {
                    if (depth == 0) break
                    depth--
                }
                consume()
            }
        }

        suspend fun parseTernary(): Any? {
            var scanPos = pos
            var depth = 0
            var hasTopLevelIf = false
            while (scanPos < tokens.size) {
                val t = tokens[scanPos]
                if (depth == 0) {
                    if (t.text == "if") {
                        hasTopLevelIf = true
                        break
                    }
                    if (t.text in listOf(",", ")", "]", "}", "for", "else", ":", "=", ":=")) {
                        break
                    }
                }
                if (t.text in listOf("(", "[", "{")) depth++
                else if (t.text in listOf(")", "]", "}")) {
                    if (depth == 0) break
                    depth--
                }
                scanPos++
            }
            if (!hasTopLevelIf) {
                return parseOr()
            }
            val trueTokens = collectUntilTopLevel(listOf("if"))
            if (!match("if")) {
                throw PyInterpreterException("SyntaxError: expected 'if' in conditional expression", line, "SyntaxError")
            }
            val cond = parseOr()
            if (!match("else")) {
                throw PyInterpreterException("SyntaxError: expected 'else' in conditional expression", line, "SyntaxError")
            }
            return if (PythonStdlib.isTruthy(cond)) {
                skipExpressionUntil(setOf(",", ")", "]", "}", "for", "=", ":=", ":"))
                ExprParser(trueTokens, scope, line).parseOr()
            } else {
                parseLambda()
            }
        }

        suspend fun parseOr(): Any? {
            var left = parseAnd()
            while (match("or")) {
                if (PythonStdlib.isTruthy(left)) {
                    skipExpressionUntil(setOf("or", "if", "else", "for", ",", ")", "]", "}", ":", "=", ":="))
                } else {
                    left = parseAnd()
                }
            }
            return left
        }

        suspend fun parseAnd(): Any? {
            var left = parseNot()
            while (match("and")) {
                if (!PythonStdlib.isTruthy(left)) {
                    skipExpressionUntil(setOf("and", "or", "if", "else", "for", ",", ")", "]", "}", ":", "=", ":="))
                } else {
                    left = parseNot()
                }
            }
            return left
        }

        suspend fun parseNot(): Any? {
            if (match("not")) return !PythonStdlib.isTruthy(parseNot())
            return parseComparison()
        }

        suspend fun parseComparison(): Any? {
            var left = parseBitOr()
            val compOps = setOf("==", "!=", "<", "<=", ">", ">=", "in", "is")
            var hasChain = false
            var chainResult = true
            while (true) {
                val op = peek()?.text
                if (op in compOps) {
                    consume()
                    val negated = op == "is" && match("not")
                    val right = parseBitOr()
                    val stepRes = when (op) {
                        "==" -> pyEquals(left, right)
                        "!=" -> !pyEquals(left, right)
                        "<" -> PythonStdlib.compareValues(left, right) < 0
                        "<=" -> PythonStdlib.compareValues(left, right) <= 0
                        ">" -> PythonStdlib.compareValues(left, right) > 0
                        ">=" -> PythonStdlib.compareValues(left, right) >= 0
                        "in" -> PythonStdlib.containsValue(right, left)
                        "is" -> {
                            val eq = left === right || (left == null && right == null) ||
                                (left is Boolean && left == right) ||
                                (left is Long && right is Long && left == right)
                            if (negated) !eq else eq
                        }
                        else -> false
                    }
                    hasChain = true
                    chainResult = chainResult && stepRes
                    left = right
                } else if (op == "not" && peek(1)?.text == "in") {
                    consume(); consume()
                    val right = parseBitOr()
                    hasChain = true
                    chainResult = chainResult && !PythonStdlib.containsValue(right, left)
                    left = right
                } else break
            }
            return if (hasChain) chainResult else left
        }

        suspend fun parseBitOr(): Any? {
            var left = parseBitXor()
            while (match("|")) {
                val right = parseBitXor()
                left = if (left is PySet && right is PySet) PySet(LinkedHashSet(left.items + right.items))
                else PythonStdlib.toLong(left) or PythonStdlib.toLong(right)
            }
            return left
        }

        suspend fun parseBitXor(): Any? {
            var left = parseBitAnd()
            while (match("^")) {
                val right = parseBitAnd()
                left = PythonStdlib.toLong(left) xor PythonStdlib.toLong(right)
            }
            return left
        }

        suspend fun parseBitAnd(): Any? {
            var left = parseShift()
            while (match("&")) {
                val right = parseShift()
                left = if (left is PySet && right is PySet) PySet(LinkedHashSet(left.items.filter { it in right.items }))
                else PythonStdlib.toLong(left) and PythonStdlib.toLong(right)
            }
            return left
        }

        suspend fun parseShift(): Any? {
            var left = parseAddSub()
            while (peek()?.text == "<<" || peek()?.text == ">>") {
                val op = consume().text
                val right = PythonStdlib.toLong(parseAddSub()).toInt()
                left = if (op == "<<") PythonStdlib.toLong(left) shl right else PythonStdlib.toLong(left) shr right
            }
            return left
        }

        suspend fun parseAddSub(): Any? {
            var left = parseMulDiv()
            while (peek()?.text == "+" || peek()?.text == "-") {
                val op = consume().text
                val right = parseMulDiv()
                left = applyBinary(op, left, right, line)
            }
            return left
        }

        suspend fun parseMulDiv(): Any? {
            var left = parseUnary()
            while (peek()?.text in listOf("*", "/", "//", "%")) {
                val op = consume().text
                val right = parseUnary()
                left = applyBinary(op, left, right, line)
            }
            return left
        }

        suspend fun parseUnary(): Any? {
            return when {
                match("-") -> {
                    val v = parseUnary()
                    when (v) {
                        is Long -> -v
                        is Int -> -v.toLong()
                        is Number -> -v.toDouble()
                        is Boolean -> if (v) -1L else 0L
                        is PyInstance -> {
                            val negFn = v.fields["__neg__"] ?: lookupClassMember(v.pyClass, "__neg__")
                            when (negFn) {
                                is PyFunction -> callCallable(PyBoundMethod(v, negFn), emptyList(), emptyMap(), line)
                                is PyBuiltin -> negFn.invoke(if (negFn.isStatic) emptyList() else listOf(v), emptyMap())
                                else -> throw PyInterpreterException("TypeError: bad operand type for unary -: '${v.pyClass.name}'", line, "TypeError")
                            }
                        }
                        else -> throw PyInterpreterException("TypeError: bad operand type for unary -: '${PythonStdlib.pyTypeName(v)}'", line, "TypeError")
                    }
                }
                match("+") -> {
                    val v = parseUnary()
                    if (v is PyInstance) {
                        val posFn = v.fields["__pos__"] ?: lookupClassMember(v.pyClass, "__pos__")
                        when (posFn) {
                            is PyFunction -> callCallable(PyBoundMethod(v, posFn), emptyList(), emptyMap(), line)
                            is PyBuiltin -> posFn.invoke(if (posFn.isStatic) emptyList() else listOf(v), emptyMap())
                            else -> v
                        }
                    } else v
                }
                match("~") -> PythonStdlib.toLong(parseUnary()).inv()
                else -> parsePower()
            }
        }

        suspend fun parsePower(): Any? {
            val base = parsePostfix()
            if (match("**")) {
                val exp = parseUnary()
                return applyBinary("**", base, exp, line)
            }
            return base
        }

        suspend fun parsePostfix(): Any? {
            var cur = parsePrimary()
            while (true) {
                when {
                    match(".") -> {
                        val attrTok = peek() ?: throw PyInterpreterException("SyntaxError: expected attribute name", line, "SyntaxError")
                        consume()
                        cur = resolveAttr(cur, attrTok.text, line)
                    }
                    match("(") -> {
                        val posArgs = mutableListOf<Any?>()
                        val kwArgs = linkedMapOf<String, Any?>()
                        while (peek() != null && peek()?.text != ")") {
                            if (match("**")) {
                                val mapVal = parseLambda()
                                if (mapVal is Map<*, *>) {
                                    mapVal.forEach { (k, v) -> kwArgs[k.toString()] = v }
                                }
                            } else if (match("*")) {
                                val iterVal = parseLambda()
                                posArgs.addAll(PythonStdlib.toIterable(iterVal, line, this@PythonInterpreter))
                            } else if (peek()?.type == PyTokenType.IDENT && peek(1)?.text == "=") {
                                val k = consume().text
                                consume() // '='
                                kwArgs[k] = parseLambda()
                            } else {
                                if (posArgs.isEmpty() && kwArgs.isEmpty()) {
                                    val saveArgPos = pos
                                    val genExprTokens = collectUntilTopLevel(listOf("for", ",", ")"))
                                    if (peek()?.text == "for") {
                                        val genItems = evalComprehension(listOf(genExprTokens), scope, line, closing = ")")
                                        posArgs.add(PyGenerator(genItems.toList()))
                                        break
                                    }
                                    pos = saveArgPos
                                }
                                posArgs.add(parseLambda())
                            }
                            if (!match(",")) break
                        }
                        if (!match(")")) throw PyInterpreterException("SyntaxError: expected ')'", line, "SyntaxError")
                        cur = callCallable(cur, posArgs, kwArgs, line)
                    }
                    match("[") -> {
                        val firstExpr = if (peek()?.text == ":") null else parseLambda()
                        if (match(":")) {
                            val secondExpr = if (peek()?.text == "]" || peek()?.text == ":") null else parseLambda()
                            val stepExpr = if (match(":")) {
                                if (peek()?.text == "]") null else parseLambda()
                            } else null
                            if (!match("]")) throw PyInterpreterException("SyntaxError: expected ']'", line, "SyntaxError")
                            cur = sliceValue(cur, firstExpr, secondExpr, stepExpr, line)
                        } else {
                            if (!match("]")) throw PyInterpreterException("SyntaxError: expected ']'", line, "SyntaxError")
                            cur = indexValue(cur, firstExpr, line)
                        }
                    }
                    else -> break
                }
            }
            return cur
        }

        suspend fun parsePrimary(): Any? {
            val tok = peek() ?: throw PyInterpreterException("SyntaxError: unexpected end of expression", line, "SyntaxError")
            return when (tok.type) {
                PyTokenType.NUMBER -> {
                    consume()
                    parseNumberLiteral(tok.text)
                }
                PyTokenType.STRING -> {
                    consume()
                    var s = tok.text
                    // Adjacent string literal concatenation ("hello " "world")
                    while (peek()?.type == PyTokenType.STRING || peek()?.type == PyTokenType.FSTRING) {
                        val next = consume()
                        s += if (next.type == PyTokenType.FSTRING) interpolateFString(next.text, scope, line) else next.text
                    }
                    s
                }
                PyTokenType.FSTRING -> {
                    consume()
                    var s = interpolateFString(tok.text, scope, line)
                    while (peek()?.type == PyTokenType.STRING || peek()?.type == PyTokenType.FSTRING) {
                        val next = consume()
                        s += if (next.type == PyTokenType.FSTRING) interpolateFString(next.text, scope, line) else next.text
                    }
                    s
                }
                PyTokenType.IDENT -> {
                    consume()
                    when (tok.text) {
                        "True" -> true
                        "False" -> false
                        "None" -> null
                        else -> if (scope.contains(tok.text)) scope.get(tok.text)
                        else throw PyInterpreterException("NameError: name '${tok.text}' is not defined", line, "NameError")
                    }
                }
                PyTokenType.SYMBOL -> {
                    when (tok.text) {
                        "(" -> {
                            consume()
                            if (match(")")) return PyTuple(emptyList())
                            val savePos = pos
                            val firstTokens = collectUntilTopLevel(listOf("for", ",", ")"))
                            if (peek()?.text == "for") {
                                val out = evalComprehension(listOf(firstTokens), scope, line, closing = ")")
                                match(")")
                                return PyGenerator(out.toList())
                            }
                            pos = savePos
                            val first = parseLambda()
                            if (match(",")) {
                                val tuple = mutableListOf(first)
                                while (peek() != null && peek()?.text != ")") {
                                    tuple.add(parseLambda())
                                    if (!match(",")) break
                                }
                                if (!match(")")) throw PyInterpreterException("SyntaxError: expected ')'", line, "SyntaxError")
                                PyTuple(tuple)
                            } else {
                                if (!match(")")) throw PyInterpreterException("SyntaxError: expected ')'", line, "SyntaxError")
                                first
                            }
                        }
                        "[" -> {
                            consume()
                            if (match("]")) return mutableListOf<Any?>()
                            val savePos = pos
                            val firstExprTokens = collectUntilTopLevel(listOf("for", ",", "]"))
                            if (peek()?.text == "for") {
                                val out = evalComprehension(listOf(firstExprTokens), scope, line, closing = "]")
                                match("]")
                                return out
                            }
                            pos = savePos
                            val list = mutableListOf<Any?>()
                            while (peek() != null && peek()?.text != "]") {
                                if (match("*")) {
                                    list.addAll(PythonStdlib.toIterable(parseLambda(), line))
                                } else {
                                    list.add(parseLambda())
                                }
                                if (!match(",")) break
                            }
                            if (!match("]")) throw PyInterpreterException("SyntaxError: expected ']'", line, "SyntaxError")
                            list
                        }
                        "{" -> {
                            consume()
                            if (match("}")) return linkedMapOf<Any?, Any?>()
                            val savePos = pos
                            val keyOrElemTokens = collectUntilTopLevel(listOf(":", "for", ",", "}"))
                            when (peek()?.text) {
                                ":" -> {
                                    consume() // ':'
                                    val valTokens = collectUntilTopLevel(listOf("for", ",", "}"))
                                    if (peek()?.text == "for") {
                                        val pairs = evalComprehension(listOf(keyOrElemTokens, valTokens), scope, line, closing = "}")
                                        match("}")
                                        val map = linkedMapOf<Any?, Any?>()
                                        for (p in pairs) {
                                            @Suppress("UNCHECKED_CAST")
                                            val row = p as List<Any?>
                                            map[row[0]] = row[1]
                                        }
                                        return map
                                    }
                                    pos = savePos
                                    val map = linkedMapOf<Any?, Any?>()
                                    while (peek() != null && peek()?.text != "}") {
                                        if (match("**")) {
                                            val merged = parseLambda()
                                            if (merged is Map<*, *>) merged.forEach { (k, v) -> map[k] = v }
                                        } else {
                                            val k = parseLambda()
                                            if (!match(":")) throw PyInterpreterException("SyntaxError: expected ':' in dict literal", line, "SyntaxError")
                                            val v = parseLambda()
                                            map[k] = v
                                        }
                                        if (!match(",")) break
                                    }
                                    if (!match("}")) throw PyInterpreterException("SyntaxError: expected '}'", line, "SyntaxError")
                                    map
                                }
                                "for" -> {
                                    val items = evalComprehension(listOf(keyOrElemTokens), scope, line, closing = "}")
                                    match("}")
                                    PySet(LinkedHashSet(items))
                                }
                                else -> {
                                    pos = savePos
                                    val set = PySet()
                                    while (peek() != null && peek()?.text != "}") {
                                        if (match("*")) {
                                            set.items.addAll(PythonStdlib.toIterable(parseLambda(), line))
                                        } else {
                                            set.items.add(parseLambda())
                                        }
                                        if (!match(",")) break
                                    }
                                    if (!match("}")) throw PyInterpreterException("SyntaxError: expected '}'", line, "SyntaxError")
                                    set
                                }
                            }
                        }
                        else -> throw PyInterpreterException("SyntaxError: unexpected token '${tok.text}'", line, "SyntaxError")
                    }
                }
            }
        }

        private suspend fun evalComprehension(
            exprParts: List<List<PyToken>>,
            outerScope: PyScope,
            line: Int,
            closing: String
        ): MutableList<Any?> {
            // Supports chained `for <targets> in <iter> (if <cond>)?` clauses
            data class CompClause(
                val targetNames: String,
                val iterTokens: List<PyToken>,
                val condTokens: List<PyToken>?
            )
            val clauses = mutableListOf<CompClause>()
            while (match("for")) {
                val targetToks = collectUntilTopLevel(listOf("in"))
                if (!match("in")) throw PyInterpreterException("SyntaxError: expected 'in' in comprehension", line, "SyntaxError")
                val iterToks = collectUntilTopLevel(listOf("if", "for", closing))
                val condToks = if (match("if")) collectUntilTopLevel(listOf("for", closing)) else null
                val targetStr = targetToks.joinToString(" ") { it.text }.replace(" , ", ",")
                clauses.add(CompClause(targetStr, iterToks, condToks))
            }

            val results = mutableListOf<Any?>()
            suspend fun runClause(idx: Int, curScope: PyScope) {
                if (idx >= clauses.size) {
                    if (exprParts.size == 1) {
                        results.add(ExprParser(exprParts[0], curScope, line).parseLambda())
                    } else {
                        val evaluated = exprParts.map { ExprParser(it, curScope, line).parseLambda() }
                        results.add(evaluated)
                    }
                    return
                }
                val c = clauses[idx]
                val iterVal = PythonStdlib.toIterable(ExprParser(c.iterTokens, curScope, line).parseTernary(), line, this@PythonInterpreter)
                for (item in iterVal) {
                    val stepScope = PyScope(parent = curScope)
                    assignUnpackedLocal(c.targetNames, item, stepScope, line)
                    val keep = if (c.condTokens != null) {
                        PythonStdlib.isTruthy(ExprParser(c.condTokens, stepScope, line).parseTernary())
                    } else true
                    if (keep) runClause(idx + 1, stepScope)
                }
            }
            runClause(0, outerScope)
            return results
        }

        private fun collectUntilTopLevel(stopWords: List<String>): List<PyToken> {
            val collected = mutableListOf<PyToken>()
            var depth = 0
            while (peek() != null) {
                val t = peek()!!
                if (depth == 0 && t.text in stopWords) break
                if (t.text in listOf("(", "[", "{")) depth++
                if (t.text in listOf(")", "]", "}")) {
                    if (depth == 0) break
                    depth--
                }
                collected.add(consume())
            }
            return collected
        }
    }

    internal suspend fun callCallable(
        target: Any?,
        posArgs: List<Any?>,
        kwArgs: Map<String, Any?>,
        line: Int
    ): Any? {
        return when (target) {
            is PyBuiltin -> target.invoke(posArgs, kwArgs)
            is PyBuiltinType -> target.factory(posArgs, kwArgs)
            is PyClass -> {
                val override = target.members["__call_override__"]
                if (override != null) return callCallable(override, posArgs, kwArgs, line)
                val inst = PyInstance(target)
                val initFn = lookupClassMember(target, "__init__")
                if (initFn is PyFunction) {
                    callCallable(PyBoundMethod(inst, initFn), posArgs, kwArgs, line)
                } else if (initFn is PyBuiltin) {
                    initFn.invoke(listOf(inst) + posArgs, kwArgs)
                }
                inst
            }
            is PyInstance -> {
                val callFn = target.fields["__call__"] ?: lookupClassMember(target.pyClass, "__call__")
                when (callFn) {
                    is PyFunction -> callCallable(PyBoundMethod(target, callFn), posArgs, kwArgs, line)
                    is PyBuiltin -> callFn.invoke(listOf(target) + posArgs, kwArgs)
                    else -> throw PyInterpreterException("TypeError: '${target.pyClass.name}' object is not callable", line, "TypeError")
                }
            }
            is PyBoundMethod -> {
                val fullArgs = if (target.fn.isStatic) posArgs else listOf(target.instance) + posArgs
                callCallable(target.fn, fullArgs, kwArgs, line)
            }
            is PyBoundBuiltin -> {
                val fullArgs = if (target.fn.isStatic) posArgs else listOf(target.instance) + posArgs
                target.fn.invoke(fullArgs, kwArgs)
            }
            is PyFunction -> {
                val fnScope = PyScope(
                    parent = target.closure,
                    yieldSink = if (target.isGenerator) mutableListOf() else null
                )
                val usedKw = mutableSetOf<String>()
                var posIdx = 0
                for (param in target.params) {
                    when {
                        param.isVarArgs -> {
                            val rest = if (posIdx < posArgs.size) posArgs.subList(posIdx, posArgs.size) else emptyList()
                            posIdx = posArgs.size
                            fnScope.setLocal(param.name, PyTuple(rest.toList()))
                        }
                        param.isKwArgs -> {
                            val extra = linkedMapOf<Any?, Any?>()
                            kwArgs.forEach { (k, v) -> if (k !in usedKw) extra[k] = v }
                            fnScope.setLocal(param.name, extra)
                        }
                        else -> {
                            val valArg = when {
                                kwArgs.containsKey(param.name) -> {
                                    usedKw.add(param.name)
                                    kwArgs[param.name]
                                }
                                !param.isKwOnly && posIdx < posArgs.size -> posArgs[posIdx++]
                                param.defaultExpr != null -> evalExpr(param.defaultExpr, target.closure, line)
                                else -> null
                            }
                            fnScope.setLocal(param.name, valArg)
                        }
                    }
                }

                if (target.exprBodyTokens != null) {
                    val prev = activeScope
                    activeScope = fnScope
                    return try {
                        ExprParser(target.exprBodyTokens, fnScope, line).parseLambda()
                    } finally {
                        activeScope = prev
                    }
                }

                callStack.add(DebugFrame(target.name, callStack.lastOrNull()?.fileName ?: "<module>", line))
                try {
                    val sig = execBlock(target.body, fnScope, callStack.last().fileName, target.packageContext)
                    if (target.isGenerator) {
                        PyGenerator(fnScope.yieldSink?.toList() ?: emptyList())
                    } else if (sig is PySignal.Return) {
                        sig.value
                    } else null
                } finally {
                    if (callStack.isNotEmpty()) callStack.removeAt(callStack.lastIndex)
                }
            }
            else -> throw PyInterpreterException("TypeError: '${PythonStdlib.pyTypeName(target)}' object is not callable", line, "TypeError")
        }
    }

    internal fun resolveAttr(target: Any?, attr: String, line: Int): Any? {
        if (target is PyModule) {
            return target.members[attr]
                ?: throw PyInterpreterException("AttributeError: module '${target.name}' has no attribute '$attr'", line, "AttributeError")
        }
        if (target is PyClass) {
            return lookupClassMember(target, attr)
                ?: throw PyInterpreterException("AttributeError: type object '${target.name}' has no attribute '$attr'", line, "AttributeError")
        }
        if (target is PySuper) {
            val m = lookupClassMember(target.targetClass, attr)
                ?: throw PyInterpreterException("AttributeError: 'super' object has no attribute '$attr'", line, "AttributeError")
            return when (m) {
                is PyFunction -> PyBoundMethod(target.instance, m)
                is PyBuiltin -> if (m.isStatic) m else PyBoundBuiltin(target.instance, m)
                else -> m
            }
        }
        if (target is PyInstance) {
            if (target.fields.containsKey(attr)) return target.fields[attr]
            val lazyProp = target.fields["_lazy_$attr"] as? PyLazyProperty
            if (lazyProp != null) return lazyProp.getter()
            val clsMember = lookupClassMember(target.pyClass, attr)
            if (clsMember is PyProperty) {
                return runBlocking { callCallable(PyBoundMethod(target, clsMember.getter), emptyList(), emptyMap(), line) }
            }
            if (clsMember != null) {
                return when (clsMember) {
                    is PyFunction -> PyBoundMethod(target, clsMember)
                    is PyBuiltin -> if (clsMember.isStatic) clsMember else PyBoundBuiltin(target, clsMember)
                    else -> clsMember
                }
            }
            throw PyInterpreterException("AttributeError: '${target.pyClass.name}' object has no attribute '$attr'", line, "AttributeError")
        }
        if (target is PyExceptionValue) {
            return when (attr) {
                "args" -> PyTuple(listOf(target.message))
                else -> throw PyInterpreterException("AttributeError: '${target.typeName}' object has no attribute '$attr'", line, "AttributeError")
            }
        }
        return PythonStdlib.getBuiltinMethod(target, attr, this, line)
    }

    private fun extractPair2(value: Any?, line: Int): Pair<Float, Float> {
        return when (value) {
            is PyInstance -> {
                val vx = value.fields["x"]
                val vy = value.fields["y"]
                if (vx != null && vy != null) {
                    PythonStdlib.toDouble(vx).toFloat() to PythonStdlib.toDouble(vy).toFloat()
                } else {
                    val items = PythonStdlib.toIterable(value, line, this).toList()
                    if (items.size < 2) throw PyInterpreterException("TypeError: expected 2-element coordinate", line, "TypeError")
                    PythonStdlib.toDouble(items[0]).toFloat() to PythonStdlib.toDouble(items[1]).toFloat()
                }
            }
            is List<*> -> {
                if (value.size < 2) throw PyInterpreterException("TypeError: expected 2-element coordinate", line, "TypeError")
                PythonStdlib.toDouble(value[0]).toFloat() to PythonStdlib.toDouble(value[1]).toFloat()
            }
            else -> throw PyInterpreterException("TypeError: expected 2-element coordinate", line, "TypeError")
        }
    }

    internal fun assignAttr(target: Any?, attr: String, value: Any?, line: Int) {
        when (target) {
            is PyInstance -> {
                val clsProp = lookupClassMember(target.pyClass, attr) as? PyProperty
                if (clsProp != null) {
                    val setter = clsProp.setter
                        ?: throw PyInterpreterException("AttributeError: property '$attr' of '${target.pyClass.name}' object has no setter", line, "AttributeError")
                    runBlocking { callCallable(PyBoundMethod(target, setter), listOf(value), emptyMap(), line) }
                } else {
                    target.fields[attr] = value
                }
            }
            is PyClass -> target.members[attr] = value
            is PyModule -> target.members[attr] = value
            is PyRectData -> {
                when (attr) {
                    "center" -> {
                        val (cx, cy) = extractPair2(value, line)
                        target.x = cx - target.w / 2f
                        target.y = cy - target.h / 2f
                    }
                    "topleft" -> {
                        val (px, py) = extractPair2(value, line)
                        target.x = px
                        target.y = py
                    }
                    "topright" -> {
                        val (px, py) = extractPair2(value, line)
                        target.x = px - target.w
                        target.y = py
                    }
                    "bottomleft" -> {
                        val (px, py) = extractPair2(value, line)
                        target.x = px
                        target.y = py - target.h
                    }
                    "bottomright" -> {
                        val (px, py) = extractPair2(value, line)
                        target.x = px - target.w
                        target.y = py - target.h
                    }
                    "midtop" -> {
                        val (px, py) = extractPair2(value, line)
                        target.x = px - target.w / 2f
                        target.y = py
                    }
                    "midbottom" -> {
                        val (px, py) = extractPair2(value, line)
                        target.x = px - target.w / 2f
                        target.y = py - target.h
                    }
                    "midleft" -> {
                        val (px, py) = extractPair2(value, line)
                        target.x = px
                        target.y = py - target.h / 2f
                    }
                    "midright" -> {
                        val (px, py) = extractPair2(value, line)
                        target.x = px - target.w
                        target.y = py - target.h / 2f
                    }
                    "size" -> {
                        val (sw, sh) = extractPair2(value, line)
                        target.w = sw
                        target.h = sh
                    }
                    else -> {
                        val f = PythonStdlib.toDouble(value).toFloat()
                        when (attr) {
                            "x", "left" -> target.x = f
                            "y", "top" -> target.y = f
                            "w", "width" -> target.w = f
                            "h", "height" -> target.h = f
                            "right" -> target.x = f - target.w
                            "bottom" -> target.y = f - target.h
                            "centerx" -> target.x = f - target.w / 2f
                            "centery" -> target.y = f - target.h / 2f
                            else -> throw PyInterpreterException("AttributeError: 'Rect' has no writable attribute '$attr'", line, "AttributeError")
                        }
                    }
                }
            }
            else -> throw PyInterpreterException("AttributeError: '${PythonStdlib.pyTypeName(target)}' object has no attribute '$attr'", line, "AttributeError")
        }
    }

    private suspend fun interpolateFString(raw: String, scope: PyScope, line: Int): String {
        val sb = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '{') {
                if (i + 1 < raw.length && raw[i + 1] == '{') {
                    sb.append('{')
                    i += 2
                    continue
                }
                val end = findMatchingClosingBrace(raw, i)
                if (end == -1) {
                    sb.append(raw.substring(i))
                    break
                }
                val inner = raw.substring(i + 1, end)
                val colonIdx = if (inner.trimStart().startsWith("lambda ")) -1 else findTopLevelColon(inner)
                val rawExprPart = if (colonIdx != -1) inner.substring(0, colonIdx) else inner
                val specPart = if (colonIdx != -1) inner.substring(colonIdx + 1) else null

                if (specPart == null && rawExprPart.endsWith("=") &&
                    !rawExprPart.endsWith("==") && !rawExprPart.endsWith("!=") &&
                    !rawExprPart.endsWith("<=") && !rawExprPart.endsWith(">=")
                ) {
                    val expr = rawExprPart.dropLast(1)
                    val valResult = evalExpr(expr, scope, line)
                    sb.append(expr).append('=').append(PythonStdlib.formatPyRepr(valResult))
                } else {
                    val valResult = evalExpr(rawExprPart, scope, line)
                    val formatted = if (specPart != null) {
                        PythonStdlib.formatSpec(valResult, specPart)
                    } else {
                        formatPyStrAsync(valResult, line)
                    }
                    sb.append(formatted)
                }
                i = end + 1
            } else if (ch == '}' && i + 1 < raw.length && raw[i + 1] == '}') {
                sb.append('}')
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    private fun findMatchingClosingBrace(raw: String, openIdx: Int): Int {
        var depth = 0
        var inS = false
        var inD = false
        var i = openIdx
        while (i < raw.length) {
            val c = raw[i]
            if ((inS || inD) && c == '\\') {
                i += 2
                continue
            }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                if (c == '{') depth++
                else if (c == '}') {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private suspend fun assignUnpacked(targetRaw: String, value: Any?, scope: PyScope, line: Int) {
        val clean = stripOuterMatchingParens(targetRaw.trim())
        val parts = splitTopLevelCommas(clean)
        if (parts.size == 1 && !parts[0].startsWith("*")) {
            assignSingleTarget(parts[0], value, scope, line)
            return
        }
        val items = PythonStdlib.toIterable(value, line, this).toList()
        val starIdx = parts.indexOfFirst { it.trim().startsWith("*") }
        if (starIdx == -1) {
            parts.forEachIndexed { idx, part ->
                val v = items.getOrElse(idx) {
                    throw PyInterpreterException("ValueError: not enough values to unpack", line, "ValueError")
                }
                assignUnpacked(part, v, scope, line)
            }
        } else {
            val beforeCount = starIdx
            val afterCount = parts.size - 1 - starIdx
            for (k in 0 until beforeCount) {
                assignUnpacked(parts[k], items.getOrNull(k), scope, line)
            }
            val starEnd = (items.size - afterCount).coerceAtLeast(beforeCount)
            val starName = parts[starIdx].trim().removePrefix("*").trim()
            assignUnpacked(starName, items.subList(beforeCount, starEnd).toMutableList(), scope, line)
            for (k in 0 until afterCount) {
                assignUnpacked(parts[starIdx + 1 + k], items.getOrNull(starEnd + k), scope, line)
            }
        }
    }

    private fun assignUnpackedLocal(targetRaw: String, value: Any?, scope: PyScope, line: Int) {
        val clean = stripOuterMatchingParens(targetRaw.trim())
        val parts = splitTopLevelCommas(clean)
        if (parts.size == 1) {
            scope.setLocal(parts[0].trim(), value)
            return
        }
        val items = PythonStdlib.toIterable(value, line, this).toList()
        parts.forEachIndexed { idx, part ->
            assignUnpackedLocal(part, items.getOrNull(idx), scope, line)
        }
    }

    private suspend fun assignLhs(lhs: String, value: Any?, scope: PyScope, line: Int) {
        val trimmed = lhs.trim()
        // Strip variable type annotations like `x: int` on simple targets and record in __annotations__
        val colonIdx = findTopLevelColon(trimmed)
        val cleanLhs = if (colonIdx != -1 && !trimmed.substring(0, colonIdx).contains("[") && !trimmed.substring(0, colonIdx).contains(".")) {
            val targetName = trimmed.substring(0, colonIdx).trim()
            val annText = trimmed.substring(colonIdx + 1).trim()
            @Suppress("UNCHECKED_CAST")
            val annMap = scope.locals["__annotations__"] as? MutableMap<Any?, Any?>
            if (annMap != null && Regex("""^[a-zA-Z_]\w*$""").matches(targetName)) {
                annMap[targetName] = annText
            }
            targetName
        } else {
            trimmed
        }
        assignUnpacked(cleanLhs, value, scope, line)
    }

    private suspend fun assignSingleTarget(target: String, value: Any?, scope: PyScope, line: Int) {
        val clean = target.trim()
        if (clean == "_") return
        if (clean.endsWith("]") && clean.contains("[")) {
            val bracketIdx = findMatchingOpeningBracket(clean)
            if (bracketIdx > 0) {
                val baseExpr = clean.substring(0, bracketIdx).trim()
                val keyExpr = clean.substring(bracketIdx + 1, clean.length - 1).trim()
                val container = evalExpr(baseExpr, scope, line)
                val key = evalExpr(keyExpr, scope, line)
                when (container) {
                    is MutableMap<*, *> -> {
                        @Suppress("UNCHECKED_CAST")
                        (container as MutableMap<Any?, Any?>)[key] = value
                    }
                    is MutableList<*> -> {
                        @Suppress("UNCHECKED_CAST")
                        val list = container as MutableList<Any?>
                        var idx = PythonStdlib.toLong(key).toInt()
                        if (idx < 0) idx += list.size
                        if (idx in list.indices) list[idx] = value
                        else throw PyInterpreterException("IndexError: list assignment index out of range", line, "IndexError")
                    }
                    is PyInstance -> {
                        val setItemFn = container.fields["__setitem__"] ?: lookupClassMember(container.pyClass, "__setitem__")
                        when (setItemFn) {
                            is PyFunction -> callCallable(PyBoundMethod(container, setItemFn), listOf(key, value), emptyMap(), line)
                            is PyBuiltin -> callCallable(PyBoundBuiltin(container, setItemFn), listOf(key, value), emptyMap(), line)
                            else -> throw PyInterpreterException("TypeError: '${container.pyClass.name}' object does not support item assignment", line, "TypeError")
                        }
                    }
                    else -> throw PyInterpreterException("TypeError: '${PythonStdlib.pyTypeName(container)}' object does not support item assignment", line, "TypeError")
                }
                return
            }
        }
        val dotIdx = findTopLevelLastDot(clean)
        if (dotIdx > 0) {
            val baseExpr = clean.substring(0, dotIdx).trim()
            val attr = clean.substring(dotIdx + 1).trim()
            val obj = evalExpr(baseExpr, scope, line)
            assignAttr(obj, attr, value, line)
            return
        }
        scope.set(clean, value)
    }

    private suspend fun deleteLhs(target: String, scope: PyScope, line: Int) {
        val clean = target.trim()
        if (clean.endsWith("]") && clean.contains("[")) {
            val bracketIdx = findMatchingOpeningBracket(clean)
            if (bracketIdx > 0) {
                val container = evalExpr(clean.substring(0, bracketIdx).trim(), scope, line)
                val key = evalExpr(clean.substring(bracketIdx + 1, clean.length - 1).trim(), scope, line)
                if (container is MutableMap<*, *>) container.remove(key)
                else if (container is MutableList<*>) {
                    var idx = PythonStdlib.toLong(key).toInt()
                    if (idx < 0) idx += container.size
                    if (idx in container.indices) container.removeAt(idx)
                }
                return
            }
        }
        scope.remove(clean)
    }

    private fun indexValue(container: Any?, key: Any?, line: Int): Any? {
        return when (container) {
            is List<*> -> {
                var idx = PythonStdlib.toLong(key).toInt()
                if (idx < 0) idx += container.size
                container.getOrElse(idx) { throw PyInterpreterException("IndexError: list index out of range", line, "IndexError") }
            }
            is String -> {
                var idx = PythonStdlib.toLong(key).toInt()
                if (idx < 0) idx += container.length
                container.getOrNull(idx)?.toString() ?: throw PyInterpreterException("IndexError: string index out of range", line, "IndexError")
            }
            is Map<*, *> -> {
                if (!container.containsKey(key)) throw PyInterpreterException("KeyError: $key", line, "KeyError")
                container[key]
            }
            is PyInstance -> {
                val instFn = container.fields["__getitem__"]
                val clsFn = lookupClassMember(container.pyClass, "__getitem__")
                when {
                    instFn is PyFunction -> runBlocking { callCallable(PyBoundMethod(container, instFn), listOf(key), emptyMap(), line) }
                    instFn is PyBuiltin -> runBlocking { instFn.invoke(listOf(key), emptyMap()) }
                    clsFn is PyFunction -> runBlocking { callCallable(PyBoundMethod(container, clsFn), listOf(key), emptyMap(), line) }
                    clsFn is PyBuiltin -> runBlocking { clsFn.invoke(if (clsFn.isStatic) listOf(key) else listOf(container, key), emptyMap()) }
                    else -> throw PyInterpreterException("TypeError: '${container.pyClass.name}' object is not subscriptable", line, "TypeError")
                }
            }
            else -> throw PyInterpreterException("TypeError: '${PythonStdlib.pyTypeName(container)}' object is not subscriptable", line, "TypeError")
        }
    }

    private fun sliceValue(container: Any?, startVal: Any?, stopVal: Any?, stepVal: Any?, line: Int): Any? {
        val step = (stepVal as? Number)?.toInt() ?: 1
        if (step == 0) throw PyInterpreterException("ValueError: slice step cannot be zero", line, "ValueError")
        return when (container) {
            is List<*> -> {
                val len = container.size
                val out = sliceIndices(len, startVal, stopVal, step).map { container[it] }
                if (container is PyTuple) PyTuple(out) else out.toMutableList()
            }
            is String -> {
                val len = container.length
                sliceIndices(len, startVal, stopVal, step).map { container[it] }.joinToString("")
            }
            else -> container
        }
    }

    private fun sliceIndices(len: Int, startVal: Any?, stopVal: Any?, step: Int): List<Int> {
        val out = mutableListOf<Int>()
        if (step > 0) {
            val s = (startVal as? Number)?.toInt()?.let { if (it < 0) (len + it).coerceAtLeast(0) else it } ?: 0
            val e = (stopVal as? Number)?.toInt()?.let { if (it < 0) (len + it).coerceAtLeast(0) else it } ?: len
            var i = s.coerceIn(0, len)
            val bound = e.coerceIn(0, len)
            while (i < bound) {
                out.add(i)
                i += step
            }
        } else {
            val s = (startVal as? Number)?.toInt()?.let { if (it < 0) len + it else it.coerceAtMost(len - 1) } ?: (len - 1)
            val e = (stopVal as? Number)?.toInt()?.let { if (it < 0) len + it else it } ?: -1
            var i = s.coerceAtMost(len - 1)
            while (i > e && i >= 0) {
                out.add(i)
                i += step
            }
        }
        return out
    }

    private fun pyEquals(left: Any?, right: Any?): Boolean {
        if (left == right) return true
        if (left is PyInstance) {
            val instEq = left.fields["__eq__"]
            val clsEq = lookupClassMember(left.pyClass, "__eq__")
            when {
                instEq is PyFunction -> return PythonStdlib.isTruthy(runBlocking { callCallable(PyBoundMethod(left, instEq), listOf(right), emptyMap(), 0) })
                instEq is PyBuiltin -> return PythonStdlib.isTruthy(runBlocking { instEq.invoke(listOf(right), emptyMap()) })
                clsEq is PyFunction -> return PythonStdlib.isTruthy(runBlocking { callCallable(PyBoundMethod(left, clsEq), listOf(right), emptyMap(), 0) })
                clsEq is PyBuiltin -> return PythonStdlib.isTruthy(runBlocking { clsEq.invoke(if (clsEq.isStatic) listOf(right) else listOf(left, right), emptyMap()) })
            }
        }
        if (right is PyInstance) {
            val instEq = right.fields["__eq__"]
            val clsEq = lookupClassMember(right.pyClass, "__eq__")
            when {
                instEq is PyFunction -> return PythonStdlib.isTruthy(runBlocking { callCallable(PyBoundMethod(right, instEq), listOf(left), emptyMap(), 0) })
                instEq is PyBuiltin -> return PythonStdlib.isTruthy(runBlocking { instEq.invoke(listOf(left), emptyMap()) })
                clsEq is PyFunction -> return PythonStdlib.isTruthy(runBlocking { callCallable(PyBoundMethod(right, clsEq), listOf(left), emptyMap(), 0) })
                clsEq is PyBuiltin -> return PythonStdlib.isTruthy(runBlocking { clsEq.invoke(if (clsEq.isStatic) listOf(left) else listOf(right, left), emptyMap()) })
            }
        }
        if (left is Number && right is Number) return left.toDouble() == right.toDouble()
        if (left is List<*> && right is List<*> && (left is PyTuple) == (right is PyTuple)) {
            if (left.size != right.size) return false
            return left.indices.all { pyEquals(left[it], right[it]) }
        }
        return false
    }

    private fun applyBinary(op: String, left: Any?, right: Any?, line: Int): Any? {
        if (op == "+" && left is String && right is String) return left + right
        if (op == "+" && left is PyTuple && right is PyTuple) return PyTuple(left.items + right.items)
        if (op == "+" && left is List<*> && right is List<*>) return (left + right).toMutableList()
        if (op == "*" && left is String && right is Number) return left.repeat(right.toInt().coerceIn(0, 50_000))
        if (op == "*" && left is Number && right is String) return right.repeat(left.toInt().coerceIn(0, 50_000))
        if (op == "*" && left is PyTuple && right is Number) {
            val out = mutableListOf<Any?>()
            repeat(right.toInt().coerceIn(0, 50_000)) { out.addAll(left.items) }
            return PyTuple(out)
        }
        if (op == "*" && left is List<*> && right is Number) {
            val out = mutableListOf<Any?>()
            repeat(right.toInt().coerceIn(0, 50_000)) { out.addAll(left) }
            return out
        }
        if (op == "/" && left is PyInstance && left.pyClass.name == "Path") {
            val joinFn = left.fields["joinpath"] as? PyBuiltin
            if (joinFn != null) {
                return runBlocking { joinFn.invoke(listOf(right?.toString() ?: ""), emptyMap()) }
            }
        }
        if (left is PyInstance) {
            val dunderName = when (op) {
                "+" -> "__add__"
                "-" -> "__sub__"
                "*" -> "__mul__"
                "/" -> "__truediv__"
                "//" -> "__floordiv__"
                "%" -> "__mod__"
                "**" -> "__pow__"
                else -> null
            }
            if (dunderName != null) {
                val instFn = left.fields[dunderName]
                val clsFn = lookupClassMember(left.pyClass, dunderName)
                when {
                    instFn is PyFunction -> return runBlocking { callCallable(PyBoundMethod(left, instFn), listOf(right), emptyMap(), line) }
                    instFn is PyBuiltin -> return runBlocking { instFn.invoke(listOf(right), emptyMap()) }
                    clsFn is PyFunction -> return runBlocking { callCallable(PyBoundMethod(left, clsFn), listOf(right), emptyMap(), line) }
                    clsFn is PyBuiltin -> return runBlocking { clsFn.invoke(if (clsFn.isStatic) listOf(right) else listOf(left, right), emptyMap()) }
                }
            }
        }
        if (right is PyInstance) {
            val rdunder = when (op) {
                "+" -> "__radd__"
                "-" -> "__rsub__"
                "*" -> "__rmul__"
                "/" -> "__rtruediv__"
                "//" -> "__rfloordiv__"
                "%" -> "__rmod__"
                else -> null
            }
            if (rdunder != null) {
                val instFn = right.fields[rdunder]
                val clsFn = lookupClassMember(right.pyClass, rdunder)
                when {
                    instFn is PyFunction -> return runBlocking { callCallable(PyBoundMethod(right, instFn), listOf(left), emptyMap(), line) }
                    instFn is PyBuiltin -> return runBlocking { instFn.invoke(listOf(left), emptyMap()) }
                    clsFn is PyFunction -> return runBlocking { callCallable(PyBoundMethod(right, clsFn), listOf(left), emptyMap(), line) }
                    clsFn is PyBuiltin -> return runBlocking { clsFn.invoke(if (clsFn.isStatic) listOf(left) else listOf(right, left), emptyMap()) }
                }
            }
        }
        if (op == "-" && left is PySet && right is PySet) {
            return PySet(LinkedHashSet(left.items.filterNot { it in right.items }))
        }
        val aDouble = left is Double || left is Float || right is Double || right is Float || op == "/"
        return if (aDouble) {
            val a = PythonStdlib.toDouble(left)
            val b = PythonStdlib.toDouble(right)
            when (op) {
                "+" -> a + b
                "-" -> a - b
                "*" -> a * b
                "/" -> if (b == 0.0) throw PyInterpreterException("ZeroDivisionError: float division by zero", line, "ZeroDivisionError") else a / b
                "//" -> if (b == 0.0) throw PyInterpreterException("ZeroDivisionError: float floor division by zero", line, "ZeroDivisionError") else floor(a / b)
                "%" -> if (b == 0.0) throw PyInterpreterException("ZeroDivisionError: float modulo", line, "ZeroDivisionError") else ((a % b) + b) % b
                "**" -> a.pow(b)
                else -> 0.0
            }
        } else {
            val a = PythonStdlib.toLong(left)
            val b = PythonStdlib.toLong(right)
            when (op) {
                "+" -> a + b
                "-" -> a - b
                "*" -> a * b
                "//" -> if (b == 0L) throw PyInterpreterException("ZeroDivisionError: integer division or modulo by zero", line, "ZeroDivisionError") else Math.floorDiv(a, b)
                "%" -> if (b == 0L) throw PyInterpreterException("ZeroDivisionError: integer division or modulo by zero", line, "ZeroDivisionError") else Math.floorMod(a, b)
                "**" -> if (b < 0L) a.toDouble().pow(b.toDouble()) else a.toDouble().pow(b.toDouble()).toLong()
                else -> 0L
            }
        }
    }

    private fun parseNumberLiteral(text: String): Any {
        val clean = text.replace("_", "")
        if (clean.startsWith("0x", ignoreCase = true)) return clean.drop(2).toLong(16)
        if (clean.startsWith("0b", ignoreCase = true)) return clean.drop(2).toLong(2)
        if (clean.startsWith("0o", ignoreCase = true)) return clean.drop(2).toLong(8)
        return if (clean.contains(".") || clean.contains("e", ignoreCase = true)) {
            clean.toDouble()
        } else {
            clean.toLong()
        }
    }

    private fun tokenize(input: String): List<PyToken> {
        val out = mutableListOf<PyToken>()
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c.isWhitespace()) { i++; continue }

            // Check string prefixes (f, r, b, u, fr, rf, etc.)
            var prefixLen = 0
            var isF = false
            var isRaw = false
            if ((c == 'f' || c == 'F' || c == 'r' || c == 'R' || c == 'b' || c == 'B' || c == 'u' || c == 'U')) {
                val c1 = input.getOrNull(i + 1)
                val c2 = input.getOrNull(i + 2)
                if (c1 == '"' || c1 == '\'') {
                    prefixLen = 1
                    isF = c == 'f' || c == 'F'
                    isRaw = c == 'r' || c == 'R'
                } else if (c1 != null && (c1.lowercaseChar() in listOf('f', 'r', 'b')) && (c2 == '"' || c2 == '\'')) {
                    prefixLen = 2
                    isF = c.lowercaseChar() == 'f' || c1.lowercaseChar() == 'f'
                    isRaw = c.lowercaseChar() == 'r' || c1.lowercaseChar() == 'r'
                }
            }

            val quoteStart = i + prefixLen
            val quoteChar = input.getOrNull(quoteStart)
            if (quoteChar == '"' || quoteChar == '\'') {
                val triple = quoteChar.toString().repeat(3)
                val isTriple = input.startsWith(triple, quoteStart)
                i = quoteStart + if (isTriple) 3 else 1
                val sb = StringBuilder()
                while (i < input.length) {
                    if (isTriple) {
                        if (input.startsWith(triple, i)) {
                            i += 3
                            break
                        }
                    } else if (input[i] == quoteChar) {
                        i++
                        break
                    }
                    if (!isRaw && input[i] == '\\' && i + 1 < input.length) {
                        val next = input[i + 1]
                        sb.append(
                            when (next) {
                                'n' -> '\n'
                                't' -> '\t'
                                'r' -> '\r'
                                '0' -> '\u0000'
                                '\\' -> '\\'
                                '\'' -> '\''
                                '"' -> '"'
                                else -> "\\$next"
                            }
                        )
                        i += 2
                    } else if (isRaw && input[i] == '\\' && i + 1 < input.length && input[i + 1] == quoteChar) {
                        sb.append('\\').append(quoteChar)
                        i += 2
                    } else {
                        sb.append(input[i])
                        i++
                    }
                }
                out.add(PyToken(if (isF) PyTokenType.FSTRING else PyTokenType.STRING, sb.toString()))
                continue
            }

            // Number literal (hex, bin, oct, int, float, scientific, leading dot float)
            if (c.isDigit() || (c == '.' && input.getOrNull(i + 1)?.isDigit() == true)) {
                val start = i
                if (c == '0' && input.getOrNull(i + 1)?.lowercaseChar() in listOf('x', 'b', 'o')) {
                    i += 2
                    while (i < input.length && (input[i].isLetterOrDigit() || input[i] == '_')) i++
                } else {
                    while (i < input.length && (input[i].isDigit() || input[i] == '_')) i++
                    if (i < input.length && input[i] == '.' && input.getOrNull(i + 1)?.isDigit() == true) {
                        i++
                        while (i < input.length && (input[i].isDigit() || input[i] == '_')) i++
                    } else if (i < input.length && input[i] == '.' && input.getOrNull(i + 1)?.isLetter() != true) {
                        i++
                    }
                    if (i < input.length && (input[i] == 'e' || input[i] == 'E')) {
                        val nextCh = input.getOrNull(i + 1)
                        val hasSign = nextCh == '+' || nextCh == '-'
                        val digitAfter = if (hasSign) input.getOrNull(i + 2)?.isDigit() == true else nextCh?.isDigit() == true
                        if (digitAfter) {
                            i += if (hasSign) 2 else 1
                            while (i < input.length && (input[i].isDigit() || input[i] == '_')) i++
                        }
                    }
                }
                out.add(PyToken(PyTokenType.NUMBER, input.substring(start, i)))
                continue
            }

            if (c.isLetter() || c == '_') {
                val start = i
                while (i < input.length && (input[i].isLetterOrDigit() || input[i] == '_')) i++
                out.add(PyToken(PyTokenType.IDENT, input.substring(start, i)))
                continue
            }

            val two = if (i + 1 < input.length) input.substring(i, i + 2) else ""
            if (two in listOf("==", "!=", "<=", ">=", "//", "**", "<<", ">>", "->", ":=")) {
                out.add(PyToken(PyTokenType.SYMBOL, two))
                i += 2
            } else {
                out.add(PyToken(PyTokenType.SYMBOL, c.toString()))
                i++
            }
        }
        return out
    }

    private fun parseParamDefs(raw: String): List<PyParam> {
        if (raw.isBlank()) return emptyList()
        var sawStarSeparator = false
        return splitTopLevelCommas(raw).mapNotNull { seg ->
            val clean = seg.trim()
            if (clean.isEmpty() || clean == "/") {
                null
            } else if (clean == "*") {
                sawStarSeparator = true
                null
            } else if (clean.startsWith("**")) {
                PyParam(clean.removePrefix("**").substringBefore(":").trim(), null, isKwArgs = true)
            } else if (clean.startsWith("*")) {
                sawStarSeparator = true
                PyParam(clean.removePrefix("*").substringBefore(":").trim(), null, isVarArgs = true)
            } else {
                val eqIdx = findAssignmentEquals(clean)
                val leftPart = if (eqIdx != -1) clean.substring(0, eqIdx).trim() else clean
                val defaultPart = if (eqIdx != -1) clean.substring(eqIdx + 1).trim() else null
                val namePart = leftPart.substringBefore(":").trim()
                PyParam(namePart, defaultPart, isKwOnly = sawStarSeparator)
            }
        }
    }

    private fun isStatementLine(line: String): Boolean =
        Regex("""^(def|async\s+def|class|if|for|while|with|try|import|from|return|pass|break|continue|raise|assert|global|nonlocal|del|yield|match|case)\b""").containsMatchIn(line)

    private fun isTypeAnnotationOnly(raw: String): Boolean {
        if (findAssignmentEquals(raw) != -1) return false
        val colonIdx = findTopLevelColon(raw)
        if (colonIdx <= 0) return false
        val lhs = raw.substring(0, colonIdx).trim()
        return Regex("""^[a-zA-Z_]\w*$""").matches(lhs)
    }

    private fun isAssignment(line: String): Boolean = findAssignmentEquals(line) != -1

    private fun isAugmentedAssignment(line: String): Triple<String, String, String>? {
        val ops = listOf("//=", "**=", "+=", "-=", "*=", "/=", "%=")
        var depth = 0
        var inS = false
        var inD = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if ((inS || inD) && c == '\\') {
                i += 2
                continue
            }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    else -> if (depth == 0) {
                        for (op in ops) {
                            if (line.startsWith(op, i) && i > 0) {
                                return Triple(
                                    line.substring(0, i).trim(),
                                    op,
                                    line.substring(i + op.length).trim()
                                )
                            }
                        }
                    }
                }
            }
            i++
        }
        return null
    }

    private fun findAssignmentEquals(line: String): Int {
        return findAllAssignmentEquals(line).firstOrNull() ?: -1
    }

    private fun findAllAssignmentEquals(line: String): List<Int> {
        val result = mutableListOf<Int>()
        var depth = 0
        var inS = false
        var inD = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if ((inS || inD) && c == '\\') {
                i += 2
                continue
            }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    '=' -> if (depth == 0) {
                        val prev = line.getOrNull(i - 1)
                        val next = line.getOrNull(i + 1)
                        if (prev !in listOf('=', '!', '<', '>', '+', '-', '*', '/', '%', ':') && next != '=') {
                            result.add(i)
                        }
                    }
                }
            }
            i++
        }
        return result
    }

    private fun findTopLevelColon(line: String): Int {
        var depth = 0
        var inS = false
        var inD = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if ((inS || inD) && c == '\\') { i += 2; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    ':' -> if (depth == 0 && line.getOrNull(i + 1) != '=') return i
                }
            }
            i++
        }
        return -1
    }

    private fun findTopLevelWord(line: String, word: String): Int {
        var depth = 0
        var inS = false
        var inD = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if ((inS || inD) && c == '\\') { i += 2; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    else -> if (depth == 0 && line.startsWith(word, i)) {
                        val prevOk = i == 0 || line[i - 1].isWhitespace() || line[i - 1] in listOf(')', ']')
                        val nextChar = line.getOrNull(i + word.length)
                        val nextOk = nextChar == null || nextChar.isWhitespace() || nextChar in listOf('(', '[', '{')
                        if (prevOk && nextOk) return i
                    }
                }
            }
            i++
        }
        return -1
    }

    private fun splitTopLevelCommas(text: String): List<String> = splitTopLevelChar(text, ',')

    private fun splitTopLevelSemicolons(text: String): List<String> =
        splitTopLevelChar(text, ';').map { it.trim() }.filter { it.isNotEmpty() }

    private fun splitTopLevelChar(text: String, delim: Char): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        var inS = false
        var inD = false
        var start = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if ((inS || inD) && c == '\\') { i += 2; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    delim -> if (depth == 0) {
                        parts.add(text.substring(start, i).trim())
                        start = i + 1
                    }
                }
            }
            i++
        }
        val tail = text.substring(start).trim()
        if (tail.isNotEmpty() || parts.isEmpty()) {
            parts.add(tail)
        }
        return parts
    }

    private fun stripOuterMatchingParens(text: String): String {
        var cur = text.trim()
        while (cur.startsWith("(") && cur.endsWith(")")) {
            var depth = 0
            var inS = false
            var inD = false
            var matchedAtEnd = true
            var i = 0
            while (i < cur.length) {
                val c = cur[i]
                if ((inS || inD) && c == '\\') { i += 2; continue }
                if (c == '\'' && !inD) inS = !inS
                else if (c == '"' && !inS) inD = !inD
                else if (!inS && !inD) {
                    if (c == '(') depth++
                    else if (c == ')') {
                        depth--
                        if (depth == 0 && i < cur.length - 1) {
                            matchedAtEnd = false
                            break
                        }
                    }
                }
                i++
            }
            if (!matchedAtEnd) break
            cur = cur.substring(1, cur.length - 1).trim()
        }
        return cur
    }

    private fun findMatchingOpeningBracket(text: String): Int {
        var depth = 0
        var inS = false
        var inD = false
        for (i in text.length - 1 downTo 0) {
            val c = text[i]
            val prevEscaped = i > 0 && text[i - 1] == '\\'
            if (c == '\'' && !inD && !prevEscaped) inS = !inS
            else if (c == '"' && !inS && !prevEscaped) inD = !inD
            else if (!inS && !inD) {
                if (c == ']') depth++
                else if (c == '[') {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun findTopLevelLastDot(text: String): Int {
        var depth = 0
        var inS = false
        var inD = false
        for (i in text.length - 1 downTo 0) {
            val c = text[i]
            val prevEscaped = i > 0 && text[i - 1] == '\\'
            if (c == '\'' && !inD && !prevEscaped) inS = !inS
            else if (c == '"' && !inS && !prevEscaped) inD = !inD
            else if (!inS && !inD) {
                if (c in listOf(')', ']', '}')) depth++
                else if (c in listOf('(', '[', '{')) depth--
                else if (c == '.' && depth == 0) return i
            }
        }
        return -1
    }

    companion object {
        fun formatPyStr(v: Any?): String = PythonStdlib.formatPyStr(v)
        fun formatPyRepr(v: Any?): String = PythonStdlib.formatPyRepr(v)
        fun pyTypeName(v: Any?): String = PythonStdlib.pyTypeName(v)
    }
}
