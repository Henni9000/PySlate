package de.henni9000.runtime

import de.henni9000.model.DebugFrame
import de.henni9000.model.DebugVariable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.io.File
import java.util.ArrayDeque

/**
 * On-device Python-subset interpreter executing parsed [PyAstStmt] trees with functions,
 * classes/inheritance, lambdas, comprehensions, generators, f-strings, context managers,
 * exceptions, stdlib/workspace imports, REPL, and step debugging.
 */
class PythonInterpreter(
    val workspaceDir: File?,
    private val installedPackages: Set<String>,
    private val onPrint: suspend (String, Boolean) -> Unit,
    private val controller: DebugSessionController = DebugSessionController(),
    private val onPaused: suspend (DebugPauseSnapshot) -> Unit = {},
    val pygameSession: PygameSession? = null,
    val sitePackagesDir: File? = null,
    val appContext: android.content.Context? = null,
    val sandboxedExtensionMode: Boolean = false,
    val maxExecutionTimeMs: Long? = null,
    private val onInputRequest: (suspend (String) -> String?)? = null,
    val grantedPermissions: Set<String> = emptySet()
) {
    private val executionDeadlineNanos: Long = maxExecutionTimeMs?.let {
        System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(it.coerceAtLeast(1L))
    } ?: 0L
    private val globalScope = PyScope().apply {
        setLocal("__name__", "__main__")
    }
    val globals: MutableMap<String, Any?>
        get() = globalScope.locals

    private val callStack = mutableListOf<DebugFrame>()
    private val moduleCache = linkedMapOf<String, PyModule>()
    private val queuedInputs = ArrayDeque<String>()
    private val activeExceptions = ArrayDeque<PyInterpreterException>()
    internal val activeMethodClassStack = mutableListOf<PyClass?>()
    private var stepCounter = 0
    internal var activeScope: PyScope = globalScope
    internal val evaluator = PyExprEvaluator(this)

    init {
        PythonStdlib.registerBuiltins(this, globalScope)
    }

    fun queueInput(line: String) {
        queuedInputs.addLast(line)
    }

    internal val hasInteractiveInput: Boolean
        get() = onInputRequest != null

    internal suspend fun emitPrint(text: String, isError: Boolean) {
        onPrint(text, isError)
    }

    internal suspend fun consumeInputLine(prompt: String = ""): String {
        if (queuedInputs.isNotEmpty()) {
            return queuedInputs.removeFirst().trimEnd('\r', '\n')
        }
        val callback = onInputRequest
        if (callback != null) {
            val line = callback(prompt)
                ?: throw PyInterpreterException("EOFError: EOF when reading a line", 0, "EOFError")
            return line.trimEnd('\r', '\n')
        }
        throw PyInterpreterException("EOFError: EOF when reading a line", 0, "EOFError")
    }

    internal fun remainingTimeBudgetMs(): Long? {
        if (executionDeadlineNanos <= 0L) return null
        val remainingNanos = executionDeadlineNanos - System.nanoTime()
        return java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(remainingNanos).coerceAtLeast(0L)
    }

    internal fun hasExtensionPermission(permission: String): Boolean =
        !sandboxedExtensionMode || permission.lowercase() in grantedPermissions

    internal fun checkExecutionLimits(line: Int) {
        if (controller.stopRequested) throw InterruptedException("Execution stopped")
        if (executionDeadlineNanos > 0L && System.nanoTime() >= executionDeadlineNanos) {
            throw PyInterpreterException(
                "TimeoutError: Execution exceeded ${maxExecutionTimeMs ?: 0L}ms time limit",
                line,
                "TimeoutError"
            )
        }
        val depthLimit = if (sandboxedExtensionMode) MAX_SANDBOX_CALL_DEPTH else MAX_CALL_DEPTH
        if (callStack.size > depthLimit) {
            throw PyInterpreterException(
                "RecursionError: maximum recursion depth exceeded",
                line,
                "RecursionError"
            )
        }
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
            @Suppress("UNCHECKED_CAST")
            val environ = osMod.members["environ"] as? MutableMap<Any?, Any?>
            if (environ != null) {
                envMap.forEach { (k, v) -> environ[k] = v }
            }
        }
    }

    suspend fun executeScript(fileName: String, source: String) {
        globalScope.setLocal("__name__", "__main__")
        val statements = PyParser.parse(source)
        callStack.clear()
        callStack.add(DebugFrame("<module>", fileName, 1))
        execBlock(statements, globalScope, fileName)
    }

    suspend fun invokePreSaveHook(filePath: String, content: String): String? {
        if (globalScope.locals["on_pre_save"] == null) return null
        globalScope.setLocal("__pyslate_hook_path", filePath)
        globalScope.setLocal("__pyslate_hook_content", content)
        val result = evaluator.evalExpr("on_pre_save(__pyslate_hook_path, __pyslate_hook_content)", globalScope, 1)
        return result as? String
    }

    suspend fun evaluateReplLine(line: String): String? {
        if (line.isBlank()) return null
        val stmts = PyParser.parse(line)
        if (stmts.size == 1 && stmts[0] is ExprStmt) {
            val value = evaluator.evalExprTokens((stmts[0] as ExprStmt).exprTokens, globalScope, 1)
            return if (value != null) PythonStdlib.formatPyRepr(value) else null
        }
        execBlock(stmts, globalScope, "<repl>")
        return null
    }

    fun evaluateWatchExpression(expr: String, localsSnapshot: List<DebugVariable>): String {
        val clean = expr.trim()
        if (clean.isEmpty()) return ""
        val scope = PyScope(LinkedHashMap(globalScope.locals))
        localsSnapshot.forEach { v -> scope.setLocal(v.name, parsePreviewHint(v.valuePreview)) }
        return runCatching {
            val res = runBlocking { evaluator.evalExpr(clean, scope, 1) }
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

    internal suspend fun evalExpr(expr: String, scope: PyScope, line: Int): Any? =
        evaluator.evalExpr(expr, scope, line)

    internal suspend fun execBlock(
        stmts: List<PyAstStmt>,
        scope: PyScope,
        fileName: String,
        currentPackage: String = ""
    ): PySignal? {
        val prevScope = activeScope
        activeScope = scope
        try {
            for (stmt in stmts) {
                if (++stepCounter % 500 == 0) yield()
                checkExecutionLimits(stmt.line)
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

                when (stmt) {
                    is PassStmt -> Unit
                    is BreakStmt -> return PySignal.Break
                    is ContinueStmt -> return PySignal.Continue
                    is YieldStmt -> {
                        val v = stmt.valueTokens?.let { evaluator.evalExprTokens(it, scope, stmt.line) }
                        scope.effectiveYieldSink()?.add(v)
                    }
                    is YieldFromStmt -> {
                        val iter = PythonStdlib.toIterable(evaluator.evalExprTokens(stmt.iterTokens, scope, stmt.line), stmt.line, this)
                        scope.effectiveYieldSink()?.let { sink -> for (item in iter) sink.add(item) }
                    }
                    is ReturnStmt -> {
                        val v = stmt.valueTokens?.let { evaluator.evalExprTokens(it, scope, stmt.line) }
                        return PySignal.Return(v)
                    }
                    is GlobalStmt -> scope.globalNames.addAll(stmt.names)
                    is NonlocalStmt -> scope.nonlocalNames.addAll(stmt.names)
                    is DelStmt -> for (t in stmt.targets) evaluator.deleteTarget(t, scope, stmt.line)
                    is RaiseStmt -> {
                        if (stmt.exprTokens == null) {
                            val active = activeExceptions.peekLast()
                                ?: throw PyInterpreterException("RuntimeError: No active exception to reraise", stmt.line, "RuntimeError")
                            throw active
                        }
                        val v = evaluator.evalExprTokens(stmt.exprTokens, scope, stmt.line)
                        when (v) {
                            is PyExceptionValue -> throw PyInterpreterException(v.message, stmt.line, v.typeName, v.pyClass)
                            is PyBuiltinType -> {
                                val exObj = v.factory(emptyList(), emptyMap())
                                if (exObj is PyExceptionValue) throw PyInterpreterException(exObj.message, stmt.line, exObj.typeName, exObj.pyClass)
                                throw PyInterpreterException(v.name, stmt.line, v.name)
                            }
                            is PyClass -> throw PyInterpreterException("", stmt.line, v.name, v)
                            is PyInstance -> {
                                val argsTuple = v.fields["args"] as? PyTuple
                                val msg = argsTuple?.items?.joinToString(", ") { PythonStdlib.formatPyStr(it) } ?: ""
                                throw PyInterpreterException(msg, stmt.line, v.pyClass.name, v.pyClass)
                            }
                            else -> throw PyInterpreterException(v?.toString() ?: "Exception raised", stmt.line, "Exception")
                        }
                    }
                    is AssertStmt -> {
                        if (!PythonStdlib.isTruthy(evaluator.evalExprTokens(stmt.condTokens, scope, stmt.line), this)) {
                            val msg = stmt.msgTokens?.let { evaluator.evalExprTokens(it, scope, stmt.line)?.toString() }
                                ?: stmt.condTokens.joinToString(" ") { it.text }
                            throw PyInterpreterException("AssertionError: $msg", stmt.line, "AssertionError")
                        }
                    }
                    is ImportStmt -> execImport(stmt, scope, currentPackage)
                    is FromImportStmt -> execFromImport(stmt, scope, currentPackage)
                    is FuncDefStmt -> execFuncDef(stmt, scope, currentPackage)
                    is ClassDefStmt -> execClassDef(stmt, scope, fileName, currentPackage)
                    is WithStmt -> {
                        val sig = execWith(stmt, scope, fileName, currentPackage)
                        if (sig != null) return sig
                    }
                    is MatchStmt -> {
                        val sig = execMatch(stmt, scope, fileName, currentPackage)
                        if (sig != null) return sig
                    }
                    is IfStmt -> {
                        var executed = false
                        for (branch in stmt.branches) {
                            if (PythonStdlib.isTruthy(evaluator.evalExprTokens(branch.condTokens, scope, branch.line), this)) {
                                executed = true
                                val sig = execBlock(branch.body, scope, fileName, currentPackage)
                                if (sig != null) return sig
                                break
                            }
                        }
                        if (!executed && stmt.elseBody.isNotEmpty()) {
                            val sig = execBlock(stmt.elseBody, scope, fileName, currentPackage)
                            if (sig != null) return sig
                        }
                    }
                    is ForStmt -> {
                        val iterable = PythonStdlib.toIterable(evaluator.evalExprTokens(stmt.iterTokens, scope, stmt.line), stmt.line, this)
                        var broke = false
                        for (item in iterable) {
                            checkExecutionLimits(stmt.line)
                            evaluator.assignTarget(stmt.target, item, scope, stmt.line)
                            val sig = execBlock(stmt.body, scope, fileName, currentPackage)
                            if (sig is PySignal.Break) { broke = true; break }
                            if (sig is PySignal.Return) return sig
                        }
                        if (!broke && stmt.elseBody.isNotEmpty()) {
                            val sig = execBlock(stmt.elseBody, scope, fileName, currentPackage)
                            if (sig != null) return sig
                        }
                    }
                    is WhileStmt -> {
                        var guard = 0
                        var broke = false
                        while (PythonStdlib.isTruthy(evaluator.evalExprTokens(stmt.condTokens, scope, stmt.line), this)) {
                            yield()
                            checkExecutionLimits(stmt.line)
                            if (pygameSession?.isWindowOpen != true && ++guard > 100_000) {
                                throw PyInterpreterException("Loop safety limit reached (100k iterations)", stmt.line)
                            }
                            val sig = execBlock(stmt.body, scope, fileName, currentPackage)
                            if (sig is PySignal.Break) { broke = true; break }
                            if (sig is PySignal.Return) return sig
                        }
                        if (!broke && stmt.elseBody.isNotEmpty()) {
                            val sig = execBlock(stmt.elseBody, scope, fileName, currentPackage)
                            if (sig != null) return sig
                        }
                    }
                    is TryStmt -> {
                        val sig = execTry(stmt, scope, fileName, currentPackage)
                        if (sig != null) return sig
                    }
                    is AugAssignStmt -> {
                        val cur = evaluator.evalTargetCurrentValue(stmt.target, scope, stmt.line)
                        val delta = evaluator.evalExprTokens(stmt.rhsTokens, scope, stmt.line)
                        val baseOp = stmt.op.removeSuffix("=")
                        val next = evaluator.applyBinary(baseOp, cur, delta, stmt.line)
                        evaluator.assignTarget(stmt.target, next, scope, stmt.line)
                    }
                    is AssignStmt -> {
                        if (stmt.annotation != null) {
                            @Suppress("UNCHECKED_CAST")
                            val annMap = scope.locals["__annotations__"] as? MutableMap<Any?, Any?>
                            annMap?.set(stmt.annotation.first, stmt.annotation.second)
                        }
                        val value = evaluator.evalExprTokens(stmt.rhsTokens, scope, stmt.line)
                        for (t in stmt.targets) {
                            evaluator.assignTarget(t, value, scope, stmt.line)
                        }
                    }
                    is AnnAssignStmt -> {
                        @Suppress("UNCHECKED_CAST")
                        val annMap = scope.locals["__annotations__"] as? MutableMap<Any?, Any?>
                        annMap?.set(stmt.fieldName, stmt.annotation)
                    }
                    is ExprStmt -> {
                        evaluator.evalExprTokens(stmt.exprTokens, scope, stmt.line)
                    }
                }
            }
            return null
        } finally {
            activeScope = prevScope
        }
    }

    private suspend fun execFuncDef(stmt: FuncDefStmt, scope: PyScope, currentPackage: String) {
        val decTexts = stmt.decorators.map { it.joinToString("") { t -> t.text } }
        val isStatic = "staticmethod" in decTexts
        val isClassMethod = "classmethod" in decTexts
        val hasPropertyDec = "property" in decTexts
        val setterDec = decTexts.firstOrNull { it.endsWith(".setter") }

        val evaluatedDefaults = linkedMapOf<String, Any?>()
        for (p in stmt.params) {
            if (p.defaultTokens != null) {
                evaluatedDefaults[p.name] = evaluator.evalExprTokens(p.defaultTokens, scope, stmt.line)
            }
        }

        val fnDoc = (stmt.body.firstOrNull() as? ExprStmt)?.exprTokens
            ?.takeIf { it.size == 1 && it[0].type == PyTokenType.STRING }
            ?.get(0)?.text
        val rawFn = PyFunction(
            name = stmt.name,
            params = stmt.params,
            body = stmt.body,
            closure = scope,
            exprBodyTokens = null,
            isStatic = isStatic,
            isClassMethod = isClassMethod,
            isGenerator = stmt.isGenerator,
            packageContext = currentPackage,
            evaluatedDefaults = evaluatedDefaults,
            doc = fnDoc
        )
        var fnObj: Any? = when {
            hasPropertyDec -> PyProperty(getter = rawFn)
            setterDec != null -> {
                val propName = setterDec.removeSuffix(".setter")
                val existing = scope.locals[propName] as? PyProperty
                if (existing != null) existing.copy(setter = rawFn) else PyProperty(getter = rawFn, setter = rawFn)
            }
            else -> rawFn
        }
        for (idx in stmt.decorators.indices.reversed()) {
            val decText = decTexts[idx]
            if (decText != "staticmethod" && decText != "classmethod" && decText != "property" && !decText.endsWith(".setter")) {
                val decFn = runCatching { evaluator.evalSingleTokens(stmt.decorators[idx], scope, stmt.line) }.getOrNull()
                if (decFn != null) fnObj = callCallable(decFn, listOf(fnObj), emptyMap(), stmt.line)
            }
        }
        val targetName = setterDec?.removeSuffix(".setter") ?: stmt.name
        scope.set(targetName, fnObj)
    }

    private suspend fun execClassDef(stmt: ClassDefStmt, scope: PyScope, fileName: String, currentPackage: String) {
        val bases = mutableListOf<PyClass>()
        val builtinBases = mutableListOf<String>()
        for (bToks in stmt.baseExprs) {
            val baseVal = runCatching { evaluator.evalSingleTokens(bToks, scope, stmt.line) }.getOrNull()
            when (baseVal) {
                is PyClass -> bases.add(baseVal)
                is PyBuiltinType -> builtinBases.add(baseVal.name)
            }
        }
        val classScope = PyScope(parent = scope)
        classScope.locals["__annotations__"] = linkedMapOf<Any?, Any?>()
        execBlock(stmt.body, classScope, fileName, currentPackage)
        val clsDoc = (stmt.body.firstOrNull() as? ExprStmt)?.exprTokens
            ?.takeIf { it.size == 1 && it[0].type == PyTokenType.STRING }
            ?.get(0)?.text
        val rawClass = PyClass(stmt.name, bases, classScope.locals, doc = clsDoc, builtinBases = builtinBases)
        // Stamp definingClass on every method/property declared directly in this class body for proper C3 MRO super()
        classScope.locals.values.forEach { member ->
            when (member) {
                is PyFunction -> member.definingClass = rawClass
                is PyProperty -> {
                    member.getter.definingClass = rawClass
                    member.setter?.definingClass = rawClass
                }
            }
        }
        val isEnumClass = isClassOrSubclass(rawClass, "Enum")
        val isIntEnumClass = isClassOrSubclass(rawClass, "IntEnum")
        if (isEnumClass) {
            val valueToMember = linkedMapOf<Any?, PyInstance>()
            val memberList = mutableListOf<PyInstance>()
            val memberKeys = classScope.locals.keys.toList()
            for (k in memberKeys) {
                if (k.startsWith("__") && k.endsWith("__")) continue
                val v = classScope.locals[k]
                if (v is PyFunction || v is PyBuiltin || v is PyProperty || v is PyClass) continue
                val fields = linkedMapOf<String, Any?>(
                    "name" to k,
                    "value" to v,
                    "_is_int_enum" to isIntEnumClass,
                    "__str__" to PyBuiltin("__str__") { _, _ -> if (isIntEnumClass) PythonStdlib.formatPyStr(v) else "${stmt.name}.$k" },
                    "__repr__" to PyBuiltin("__repr__") { _, _ -> "<${stmt.name}.$k: ${PythonStdlib.formatPyRepr(v)}>" }
                )
                lateinit var memberInst: PyInstance
                fields["__eq__"] = PyBuiltin("__eq__") { eqArgs, _ ->
                    val other = eqArgs.firstOrNull()
                    when {
                        other === memberInst -> true
                        isIntEnumClass && (other is Number || other is Boolean) -> PythonStdlib.pyEquals(v, other, this)
                        isIntEnumClass && other is PyInstance && other.fields["_is_int_enum"] == true ->
                            PythonStdlib.pyEquals(v, other.fields["value"], this)
                        else -> false
                    }
                }
                if (isIntEnumClass) {
                    fields["__add__"] = PyBuiltin("__add__") { a, _ -> PythonStdlib.toLong(v) + PythonStdlib.toLong(a.firstOrNull()) }
                    fields["__radd__"] = PyBuiltin("__radd__") { a, _ -> PythonStdlib.toLong(a.firstOrNull()) + PythonStdlib.toLong(v) }
                    fields["__sub__"] = PyBuiltin("__sub__") { a, _ -> PythonStdlib.toLong(v) - PythonStdlib.toLong(a.firstOrNull()) }
                    fields["__rsub__"] = PyBuiltin("__rsub__") { a, _ -> PythonStdlib.toLong(a.firstOrNull()) - PythonStdlib.toLong(v) }
                    fields["__mul__"] = PyBuiltin("__mul__") { a, _ -> PythonStdlib.toLong(v) * PythonStdlib.toLong(a.firstOrNull()) }
                    fields["__rmul__"] = PyBuiltin("__rmul__") { a, _ -> PythonStdlib.toLong(a.firstOrNull()) * PythonStdlib.toLong(v) }
                    fields["__int__"] = PyBuiltin("__int__") { _, _ -> PythonStdlib.toLong(v) }
                }
                memberInst = PyInstance(rawClass, fields)
                classScope.locals[k] = memberInst
                valueToMember[v] = memberInst
                memberList.add(memberInst)
            }
            rawClass.members["__members__"] = LinkedHashMap<Any?, Any?>().apply {
                memberList.forEach { m -> put(m.fields["name"], m) }
            }
            rawClass.members["__call_override__"] = PyBuiltin(stmt.name) { cArgs, _ ->
                val targetVal = cArgs.firstOrNull()
                if (targetVal is PyInstance && targetVal.pyClass === rawClass) return@PyBuiltin targetVal
                valueToMember[targetVal]
                    ?: valueToMember.entries.firstOrNull { PythonStdlib.pyEquals(it.key, targetVal, this) }?.value
                    ?: throw PyInterpreterException("ValueError: ${PythonStdlib.formatPyRepr(targetVal)} is not a valid ${stmt.name}", stmt.line, "ValueError")
            }
        }
        var clsObj: Any? = rawClass
        for (decToks in stmt.decorators.asReversed()) {
            val decFn = runCatching { evaluator.evalSingleTokens(decToks, scope, stmt.line) }.getOrNull()
            if (decFn != null) clsObj = callCallable(decFn, listOf(clsObj), emptyMap(), stmt.line)
        }
        scope.set(stmt.name, clsObj)
    }

    private suspend fun execWith(stmt: WithStmt, scope: PyScope, fileName: String, currentPackage: String): PySignal? {
        val managers = mutableListOf<Any?>()
        var bodySig: PySignal? = null
        var bodyEx: Throwable? = null
        var suppressed = false
        try {
            for (item in stmt.items) {
                val mgr = evaluator.evalExprTokens(item.contextExprTokens, scope, stmt.line)
                managers.add(mgr)
                val entered = runCatching {
                    val enterFn = resolveAttr(mgr, "__enter__", stmt.line)
                    callCallable(enterFn, emptyList(), emptyMap(), stmt.line)
                }.getOrElse { mgr }
                if (item.target != null) evaluator.assignTarget(item.target, entered, scope, stmt.line)
            }
            bodySig = execBlock(stmt.body, scope, fileName, currentPackage)
        } catch (t: Throwable) {
            if (t is InterruptedException || t is kotlinx.coroutines.CancellationException) throw t
            if (t is PyInterpreterException && (t.errorType == "TimeoutError" || t.errorType == "RecursionError")) throw t
            bodyEx = t
        } finally {
            val exArgs: List<Any?> = if (bodyEx != null) {
                val pyEx = bodyEx as? PyInterpreterException
                val errType = pyEx?.errorType ?: "RuntimeError"
                val errMsg = pyEx?.rawMessage ?: (bodyEx.message ?: "Error")
                listOf(errType, PyExceptionValue(errType, errMsg, pyEx?.errorClass), null)
            } else {
                listOf(null, null, null)
            }
            for (mgr in managers.asReversed()) {
                val exitRes = runCatching {
                    val exitFn = resolveAttr(mgr, "__exit__", stmt.line)
                    callCallable(exitFn, exArgs, emptyMap(), stmt.line)
                }.getOrNull()
                if (bodyEx != null && PythonStdlib.isTruthy(exitRes)) {
                    suppressed = true
                }
            }
        }
        if (bodyEx != null && !suppressed) throw bodyEx
        return bodySig
    }

    private suspend fun execMatch(stmt: MatchStmt, scope: PyScope, fileName: String, currentPackage: String): PySignal? {
        val subject = evaluator.evalExprTokens(stmt.subjectTokens, scope, stmt.line)
        for (caseClause in stmt.cases) {
            val bindings = linkedMapOf<String, Any?>()
            if (evaluator.matchPattern(caseClause.pattern, subject, bindings, scope, caseClause.line)) {
                val prevVals = bindings.mapValues { (k, _) -> scope.locals.containsKey(k) to scope.locals[k] }
                bindings.forEach { (k, v) -> scope.set(k, v) }
                val guardOk = if (caseClause.guardTokens != null) {
                    PythonStdlib.isTruthy(evaluator.evalExprTokens(caseClause.guardTokens, scope, caseClause.line))
                } else true
                if (guardOk) {
                    return execBlock(caseClause.body, scope, fileName, currentPackage)
                } else {
                    prevVals.forEach { (k, prev) ->
                        if (prev.first) scope.locals[k] = prev.second else scope.locals.remove(k)
                    }
                }
            }
        }
        return null
    }

    private suspend fun execTry(stmt: TryStmt, scope: PyScope, fileName: String, currentPackage: String): PySignal? {
        var sig: PySignal? = null
        var caught = false
        var pendingEx: Throwable? = null
        try {
            try {
                sig = execBlock(stmt.tryBody, scope, fileName, currentPackage)
            } catch (e: Exception) {
                if (e is InterruptedException || e is kotlinx.coroutines.CancellationException) throw e
                if (e is PyInterpreterException && (e.errorType == "TimeoutError" || e.errorType == "RecursionError")) throw e
                caught = true
                val pyEx = (e as? PyInterpreterException) ?: PyInterpreterException(e.message ?: "Error", stmt.line, "RuntimeError")
                val errType = pyEx.errorType
                val errMsg = pyEx.rawMessage
                val errCls = pyEx.errorClass
                var handled = false
                for (exClause in stmt.exceptClauses) {
                    if (matchesExceptClause(exClause.typeNames, errType, errCls, scope)) {
                        handled = true
                        if (exClause.alias != null) scope.set(exClause.alias, PyExceptionValue(errType, errMsg, errCls))
                        activeExceptions.addLast(pyEx)
                        try {
                            sig = execBlock(exClause.body, scope, fileName, currentPackage)
                        } finally {
                            activeExceptions.pollLast()
                        }
                        break
                    }
                }
                if (!handled) {
                    pendingEx = e
                }
            }
            if (!caught && sig == null && stmt.elseBody.isNotEmpty()) {
                sig = execBlock(stmt.elseBody, scope, fileName, currentPackage)
            }
        } catch (t: Throwable) {
            pendingEx = t
        }
        if (stmt.finallyBody.isNotEmpty()) {
            val fSig = execBlock(stmt.finallyBody, scope, fileName, currentPackage)
            if (fSig != null) return fSig
        }
        if (pendingEx != null) throw pendingEx
        return sig
    }

    internal fun isClassOrSubclass(cls: PyClass, targetName: String): Boolean {
        if (cls.name == targetName) return true
        if (cls.builtinBases.any { PythonStdlib.matchesExceptionTypeName(it, targetName) }) return true
        return cls.bases.any { isClassOrSubclass(it, targetName) }
    }

    internal fun isClassSubclassOf(cls: PyClass, targetCls: PyClass): Boolean {
        if (cls === targetCls) return true
        return cls.bases.any { isClassSubclassOf(it, targetCls) }
    }

    private fun matchesExceptClause(
        typeNames: List<String>,
        errType: String,
        errCls: PyClass?,
        scope: PyScope
    ): Boolean {
        if (typeNames.isEmpty()) return true
        return typeNames.any { t ->
            if (errCls != null) {
                val targetVal = runCatching { scope.get(t) }.getOrNull()
                if (targetVal is PyClass && isClassSubclassOf(errCls, targetVal)) return@any true
                if (isClassOrSubclass(errCls, t)) return@any true
            }
            PythonStdlib.matchesExceptionTypeName(errType, t)
        }
    }

    private suspend fun execImport(stmt: ImportStmt, scope: PyScope, currentPackage: String) {
        for (aliasEntry in stmt.aliases) {
            val modName = aliasEntry.modulePath
            if (aliasEntry.alias != null) {
                scope.set(aliasEntry.alias, loadModulePath(modName, stmt.line, currentPackage))
            } else {
                val topName = modName.substringBefore(".")
                loadModulePath(modName, stmt.line, currentPackage)
                val topMod = loadModule(topName, stmt.line)
                scope.set(topName, topMod)
            }
        }
    }

    private suspend fun execFromImport(stmt: FromImportStmt, scope: PyScope, currentPackage: String) {
        val resolvedModName = resolveRelativeModuleName(stmt.moduleSpec, currentPackage, stmt.line)
        val mod = loadModulePath(resolvedModName, stmt.line, currentPackage)
        for (item in stmt.items) {
            val targetName = item.alias ?: item.name
            if (item.name == "*") {
                val allAttr = mod.members["__all__"]
                if (allAttr is List<*> || allAttr is PyTuple) {
                    val names = if (allAttr is PyTuple) allAttr.items else allAttr
                    for (rawName in names) {
                        val name = rawName as? String ?: continue
                        val member = mod.members[name]
                            ?: runCatching { loadModulePath("$resolvedModName.$name", stmt.line, currentPackage) }.getOrNull()
                            ?: throw PyInterpreterException("AttributeError: module '$resolvedModName' has no attribute '$name'", stmt.line, "AttributeError")
                        scope.set(name, member)
                    }
                } else {
                    mod.members.forEach { (k, v) -> if (!k.startsWith("_")) scope.set(k, v) }
                }
            } else {
                val member = mod.members[item.name]
                    ?: runCatching { loadModulePath("$resolvedModName.${item.name}", stmt.line, currentPackage) }.getOrNull()
                    ?: throw PyInterpreterException("ImportError: cannot import name '${item.name}' from '$resolvedModName'", stmt.line, "ImportError")
                scope.set(targetName, member)
            }
        }
    }

    private fun resolveRelativeModuleName(spec: String, currentPackage: String, line: Int): String {
        val dots = spec.takeWhile { it == '.' }.length
        if (dots == 0) return spec
        val relTail = spec.drop(dots)
        val pkgParts = currentPackage.split(".").filter { it.isNotEmpty() }.toMutableList()
        val pops = dots - 1
        if (pops > pkgParts.size) throw PyInterpreterException("ImportError: attempted relative import beyond top-level package", line, "ImportError")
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

    internal suspend fun loadModulePath(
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
            cur = if (existing is PyModule) existing else loadModule(prefix, line).also { cur.members[part] = it }
            moduleCache[prefix] = cur
        }
        return cur
    }

    internal suspend fun loadModule(modName: String, line: Int): PyModule {
        moduleCache[modName]?.let { return it }
        val top = modName.substringBefore(".")
        if (sandboxedExtensionMode) {
            if (modName.contains(".") || top.lowercase() !in SANDBOX_ALLOWED_MODULES) {
                throw PyInterpreterException(
                    "PermissionError: module '$modName' is not in the sandbox allowlist",
                    line,
                    "PermissionError"
                )
            }
            PythonStdlib.createStdlibModule(top.lowercase(), workspaceDir, this)?.let {
                moduleCache[top] = it
                return it
            }
            PythonStdlib.createPackageModule(top.lowercase())?.let { pkgMod ->
                moduleCache[top] = pkgMod
                return pkgMod
            }
            throw PyInterpreterException(
                "PermissionError: module '$modName' is not in the sandbox allowlist",
                line,
                "PermissionError"
            )
        }
        PythonStdlib.createStdlibModule(modName, workspaceDir, this)?.let {
            moduleCache[modName] = it
            return it
        }

        val relPathParts = modName.split(".")
        val relJoined = relPathParts.joinToString("/")
        val searchRoots = listOfNotNull(workspaceDir, sitePackagesDir).filter { it.exists() }
        for (root in searchRoots) {
            val canonicalRoot = root.canonicalFile
            val rootPrefix = canonicalRoot.path.trimEnd(File.separatorChar) + File.separatorChar
            fun isConfinedToRoot(f: File): Boolean {
                val c = f.canonicalFile
                return c.path == canonicalRoot.path || c.path.startsWith(rootPrefix)
            }
            val initFile = File(canonicalRoot, "$relJoined/__init__.py")
            val pyFile = File(canonicalRoot, "$relJoined.py")
            val dirOnly = File(canonicalRoot, relJoined)
            when {
                initFile.exists() && initFile.isFile && isConfinedToRoot(initFile) -> {
                    val pkgMod = PyModule(modName, linkedMapOf("__name__" to modName, "__package__" to modName, "__file__" to initFile.absolutePath))
                    moduleCache[modName] = pkgMod
                    val modScope = PyScope(pkgMod.members).apply {
                        setLocal("__name__", modName)
                        setLocal("__package__", modName)
                        setLocal("__file__", initFile.absolutePath)
                    }
                    PythonStdlib.registerBuiltins(this, modScope)
                    execBlock(PyParser.parse(initFile.readText()), modScope, initFile.name, modName)
                    return pkgMod
                }
                pyFile.exists() && pyFile.isFile && isConfinedToRoot(pyFile) -> {
                    val parentPkg = relPathParts.dropLast(1).joinToString(".")
                    val pyMod = PyModule(modName, linkedMapOf("__name__" to modName, "__package__" to parentPkg, "__file__" to pyFile.absolutePath))
                    moduleCache[modName] = pyMod
                    val modScope = PyScope(pyMod.members).apply {
                        setLocal("__name__", modName)
                        setLocal("__package__", parentPkg)
                        setLocal("__file__", pyFile.absolutePath)
                    }
                    PythonStdlib.registerBuiltins(this, modScope)
                    execBlock(PyParser.parse(pyFile.readText()), modScope, pyFile.name, parentPkg)
                    return pyMod
                }
                dirOnly.exists() && dirOnly.isDirectory && isConfinedToRoot(dirOnly) -> {
                    return PyModule(modName, linkedMapOf("__name__" to modName, "__package__" to modName)).also { moduleCache[modName] = it }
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
            val parent = moduleCache[modName.substringBeforeLast(".")]
            val child = parent?.members?.get(modName.substringAfterLast("."))
            if (child is PyModule) {
                moduleCache[modName] = child
                return child
            }
        }
        throw PyInterpreterException("ModuleNotFoundError: No module named '$modName'", line, "ImportError")
    }

    internal suspend fun callCallable(
        target: Any?,
        posArgs: List<Any?>,
        kwArgs: Map<String, Any?>,
        line: Int
    ): Any? {
        checkExecutionLimits(line)
        return when (target) {
            is PyBuiltin -> target.invoke(posArgs, kwArgs)
            is PyBuiltinType -> target.factory(posArgs, kwArgs)
            is PyClass -> {
                target.members["__call_override__"]?.let { return callCallable(it, posArgs, kwArgs, line) }
                val inst = PyInstance(target)
                when (val initFn = lookupClassMember(target, "__init__")) {
                    is PyFunction -> callCallable(PyBoundMethod(inst, initFn), posArgs, kwArgs, line)
                    is PyBuiltin -> initFn.invoke(listOf(inst) + posArgs, kwArgs)
                    null -> {
                        if (isClassOrSubclass(target, "BaseException")) {
                            inst.fields["args"] = PyTuple(posArgs)
                        }
                    }
                }
                inst
            }
            is PyInstance -> {
                when (val callFn = target.fields["__call__"] ?: lookupClassMember(target.pyClass, "__call__")) {
                    is PyFunction -> callCallable(PyBoundMethod(target, callFn), posArgs, kwArgs, line)
                    is PyBuiltin -> callFn.invoke(listOf(target) + posArgs, kwArgs)
                    else -> throw PyInterpreterException("TypeError: '${target.pyClass.name}' object is not callable", line, "TypeError")
                }
            }
            is PyBoundMethod -> {
                val fullArgs = if (target.fn.isStatic) posArgs else listOf(target.instance) + posArgs
                callCallable(target.fn, fullArgs, kwArgs, line)
            }
            is PyBoundClassMethod -> {
                callCallable(target.fn, listOf(target.cls) + posArgs, kwArgs, line)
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
                                target.evaluatedDefaults.containsKey(param.name) -> target.evaluatedDefaults[param.name]
                                param.defaultTokens != null -> evaluator.evalExprTokens(param.defaultTokens, target.closure, line)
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
                        evaluator.evalSingleTokens(target.exprBodyTokens, fnScope, line)
                    } finally {
                        activeScope = prev
                    }
                }

                callStack.add(DebugFrame(target.name, callStack.lastOrNull()?.fileName ?: "<module>", line))
                activeMethodClassStack.add(target.definingClass)
                try {
                    val sig = execBlock(target.body, fnScope, callStack.last().fileName, target.packageContext)
                    when {
                        target.isGenerator -> PyGenerator(fnScope.yieldSink?.toList() ?: emptyList())
                        sig is PySignal.Return -> sig.value
                        else -> null
                    }
                } finally {
                    if (activeMethodClassStack.isNotEmpty()) activeMethodClassStack.removeAt(activeMethodClassStack.lastIndex)
                    if (callStack.isNotEmpty()) callStack.removeAt(callStack.lastIndex)
                }
            }
            else -> throw PyInterpreterException("TypeError: '${PythonStdlib.pyTypeName(target)}' object is not callable", line, "TypeError")
        }
    }

    internal fun computeMro(cls: PyClass): List<PyClass> {
        if (cls.bases.isEmpty()) return listOf(cls)
        val seqs = cls.bases.map { computeMro(it).toMutableList() }.toMutableList()
        seqs.add(cls.bases.toMutableList())
        val result = mutableListOf(cls)
        while (seqs.any { it.isNotEmpty() }) {
            seqs.removeAll { it.isEmpty() }
            val candidate = seqs.firstOrNull { seq ->
                val head = seq.first()
                seqs.none { other -> other !== seq && other.drop(1).any { it === head } }
            }?.first()
                ?: seqs.first().first() // fallback if inconsistent hierarchy
            if (result.none { it === candidate }) result.add(candidate)
            for (seq in seqs) {
                if (seq.isNotEmpty() && seq.first() === candidate) seq.removeAt(0)
            }
        }
        return result
    }

    internal fun lookupClassMember(cls: PyClass, name: String): Any? {
        for (c in computeMro(cls)) {
            c.members[name]?.let { return it }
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
            return formatPyReprAsync(v, line)
        }
        return PythonStdlib.formatPyStr(v)
    }

    internal suspend fun formatPyReprAsync(v: Any?, line: Int): String {
        if (v is PyInstance) {
            val instRepr = v.fields["__repr__"]
            val clsRepr = lookupClassMember(v.pyClass, "__repr__")
            when {
                instRepr is PyFunction -> return callCallable(PyBoundMethod(v, instRepr), emptyList(), emptyMap(), line)?.toString() ?: ""
                instRepr is PyBuiltin -> return instRepr.invoke(emptyList(), emptyMap())?.toString() ?: ""
                clsRepr is PyFunction -> return callCallable(PyBoundMethod(v, clsRepr), emptyList(), emptyMap(), line)?.toString() ?: ""
                clsRepr is PyBuiltin -> return clsRepr.invoke(if (clsRepr.isStatic) emptyList() else listOf(v), emptyMap())?.toString() ?: ""
            }
        }
        return PythonStdlib.formatPyRepr(v)
    }

    internal fun resolveAttr(target: Any?, attr: String, line: Int): Any? {
        if (target is PyModule) {
            target.members[attr]?.let { return it }
            if (attr == "__name__") return target.name
            throw PyInterpreterException("AttributeError: module '${target.name}' has no attribute '$attr'", line, "AttributeError")
        }
        if (target is PyClass) {
            val member = lookupClassMember(target, attr)
            if (member != null) {
                return if (member is PyFunction && member.isClassMethod) PyBoundClassMethod(target, member) else member
            }
            return when (attr) {
                "__name__" -> target.name
                "__bases__" -> PyTuple(target.bases)
                "__doc__" -> target.doc
                "__dict__" -> target.members
                else -> throw PyInterpreterException("AttributeError: type object '${target.name}' has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is PyBuiltinType) {
            return when (attr) {
                "__name__" -> target.name
                else -> PythonStdlib.getBuiltinTypeAttr(target.name, attr, this, line)
            }
        }
        if (target is PyBuiltin) {
            return when (attr) {
                "__name__" -> target.name
                else -> throw PyInterpreterException("AttributeError: 'builtin_function_or_method' object has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is PyFunction) {
            if (target.customAttrs.containsKey(attr)) return target.customAttrs[attr]
            return when (attr) {
                "__name__" -> target.name
                "__doc__" -> target.doc
                else -> throw PyInterpreterException("AttributeError: 'function' object has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is PySuper) {
            val searchOrder = if (target.mroAfter.isNotEmpty()) target.mroAfter else computeMro(target.targetClass)
            val m = searchOrder.firstNotNullOfOrNull { it.members[attr] }
                ?: throw PyInterpreterException("AttributeError: 'super' object has no attribute '$attr'", line, "AttributeError")
            return when (m) {
                is PyFunction -> if (m.isClassMethod) PyBoundClassMethod(target.instance.pyClass, m) else PyBoundMethod(target.instance, m)
                is PyBuiltin -> if (m.isStatic) m else PyBoundBuiltin(target.instance, m)
                is PyProperty -> runBlocking { callCallable(PyBoundMethod(target.instance, m.getter), emptyList(), emptyMap(), line) }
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
                    is PyFunction -> if (clsMember.isClassMethod) PyBoundClassMethod(target.pyClass, clsMember) else PyBoundMethod(target, clsMember)
                    is PyBuiltin -> if (clsMember.isStatic) clsMember else PyBoundBuiltin(target, clsMember)
                    else -> clsMember
                }
            }
            if (attr == "__class__") return target.pyClass
            if (attr == "__dict__") return target.fields
            throw PyInterpreterException("AttributeError: '${target.pyClass.name}' object has no attribute '$attr'", line, "AttributeError")
        }
        if (target is PyExceptionValue) {
            return when (attr) {
                "args" -> PyTuple(listOf(target.message))
                "__class__" -> target.pyClass ?: PyBuiltinType(target.typeName) { exArgs, _ ->
                    PyExceptionValue(target.typeName, exArgs.joinToString(", ") { PythonStdlib.formatPyStr(it) })
                }
                else -> throw PyInterpreterException("AttributeError: '${target.typeName}' object has no attribute '$attr'", line, "AttributeError")
            }
        }
        if (target is PyNdArray) {
            return PythonNumpyModule.resolveAttr(target, attr, line)
        }
        return PythonStdlib.getBuiltinMethod(target, attr, this, line)
    }

    private fun extractPair2(value: Any?, line: Int): Pair<Float, Float> {
        return when (value) {
            is PyInstance -> {
                val vx = value.fields["x"]; val vy = value.fields["y"]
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
                    "center" -> { val (cx, cy) = extractPair2(value, line); target.x = cx - target.w / 2f; target.y = cy - target.h / 2f }
                    "topleft" -> { val (px, py) = extractPair2(value, line); target.x = px; target.y = py }
                    "topright" -> { val (px, py) = extractPair2(value, line); target.x = px - target.w; target.y = py }
                    "bottomleft" -> { val (px, py) = extractPair2(value, line); target.x = px; target.y = py - target.h }
                    "bottomright" -> { val (px, py) = extractPair2(value, line); target.x = px - target.w; target.y = py - target.h }
                    "midtop" -> { val (px, py) = extractPair2(value, line); target.x = px - target.w / 2f; target.y = py }
                    "midbottom" -> { val (px, py) = extractPair2(value, line); target.x = px - target.w / 2f; target.y = py - target.h }
                    "midleft" -> { val (px, py) = extractPair2(value, line); target.x = px; target.y = py - target.h / 2f }
                    "midright" -> { val (px, py) = extractPair2(value, line); target.x = px - target.w; target.y = py - target.h / 2f }
                    "size" -> { val (sw, sh) = extractPair2(value, line); target.w = sw; target.h = sh }
                    else -> {
                        val f = PythonStdlib.toDouble(value).toFloat()
                        when (attr) {
                            "x", "left" -> target.x = f; "y", "top" -> target.y = f
                            "w", "width" -> target.w = f; "h", "height" -> target.h = f
                            "right" -> target.x = f - target.w; "bottom" -> target.y = f - target.h
                            "centerx" -> target.x = f - target.w / 2f; "centery" -> target.y = f - target.h / 2f
                            else -> throw PyInterpreterException("AttributeError: 'Rect' has no writable attribute '$attr'", line, "AttributeError")
                        }
                    }
                }
            }
            else -> throw PyInterpreterException("AttributeError: '${PythonStdlib.pyTypeName(target)}' object has no attribute '$attr'", line, "AttributeError")
        }
    }

    companion object {
        const val MAX_SANDBOX_CALL_DEPTH = 64
        const val MAX_CALL_DEPTH = 256

        val SANDBOX_ALLOWED_MODULES = setOf(
            "re",
            "json",
            "math",
            "cmath",
            "decimal",
            "fractions",
            "statistics",
            "string",
            "textwrap",
            "datetime",
            "time",
            "hashlib",
            "base64",
            "uuid",
            "collections",
            "itertools",
            "functools",
            "dataclasses",
            "enum",
            "contextlib",
            "io",
            "heapq",
            "bisect",
            "copy",
            "pprint",
            "struct",
            "typing",
            "abc",
            "csv",
            "yaml"
        )
        fun formatPyStr(v: Any?): String = PythonStdlib.formatPyStr(v)
        fun formatPyRepr(v: Any?): String = PythonStdlib.formatPyRepr(v)
        fun pyTypeName(v: Any?): String = PythonStdlib.pyTypeName(v)
    }
}
