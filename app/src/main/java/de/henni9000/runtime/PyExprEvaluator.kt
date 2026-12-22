package de.henni9000.runtime

import kotlinx.coroutines.runBlocking
import kotlin.math.floor
import kotlin.math.pow

/**
 * Token-driven expression evaluator, operator engine, unpacking/target assigner,
 * comprehension runner, f-string interpolator, and structural pattern matcher.
 */
internal class PyExprEvaluator(private val interp: PythonInterpreter) {

    private val exprTokenCache = HashMap<String, List<PyToken>>(256)
    private var exprDepth = 0

    private suspend inline fun <T> withExprDepth(line: Int, block: () -> T): T {
        if (++exprDepth > MAX_EXPR_DEPTH) {
            exprDepth--
            throw PyInterpreterException("RecursionError: maximum expression nesting depth exceeded", line, "RecursionError")
        }
        return try {
            block()
        } finally {
            exprDepth--
        }
    }

    suspend fun evalExpr(expr: String, scope: PyScope, line: Int): Any? {
        val trimmed = expr.trim()
        if (trimmed.isEmpty()) return null
        val tokens = if (trimmed.length <= 512) {
            exprTokenCache[trimmed] ?: PyLexer.tokenize(trimmed, line).also { toks ->
                if (exprTokenCache.size >= 2048) exprTokenCache.clear()
                exprTokenCache[trimmed] = toks
            }
        } else {
            PyLexer.tokenize(trimmed, line)
        }
        return evalExprTokens(tokens, scope, line)
    }

    suspend fun evalExprTokens(tokens: List<PyToken>, scope: PyScope, line: Int): Any? {
        if (tokens.isEmpty()) return null
        return ExprParser(tokens, scope, line).parseExprOrTuple()
    }

    suspend fun evalSingleTokens(tokens: List<PyToken>, scope: PyScope, line: Int): Any? {
        if (tokens.isEmpty()) return null
        return ExprParser(tokens, scope, line).parseLambda()
    }

    private inner class ExprParser(
        private val tokens: List<PyToken>,
        private val scope: PyScope,
        private val line: Int
    ) {
        private var pos = 0

        private fun peek(offset: Int = 0): PyToken? = tokens.getOrNull(pos + offset)
        private fun consume(): PyToken = tokens[pos++]
        private fun isOpOrKw(tok: PyToken?, text: String): Boolean =
            tok != null && (tok.type == PyTokenType.SYMBOL || tok.type == PyTokenType.IDENT) && tok.text == text
        private fun isSym(tok: PyToken?, text: String): Boolean =
            tok != null && tok.type == PyTokenType.SYMBOL && tok.text == text
        private fun isKw(tok: PyToken?, text: String): Boolean =
            tok != null && tok.type == PyTokenType.IDENT && tok.text == text
        private fun match(text: String): Boolean {
            if (isOpOrKw(peek(), text)) {
                pos++
                return true
            }
            return false
        }

        suspend fun parseExprOrTuple(): Any? {
            val first = parseLambda()
            if (isSym(peek(), ",")) {
                val items = mutableListOf(first)
                while (match(",")) {
                    if (peek() == null) break
                    items.add(parseLambda())
                }
                return PyTuple(items)
            }
            return first
        }

        suspend fun parseLambda(): Any? = withExprDepth(line) {
            if (peek()?.type == PyTokenType.IDENT && peek()?.text == "lambda") {
                consume()
                val paramTokens = collectUntilTopLevel(listOf(":"))
                if (!match(":")) throw PyInterpreterException("SyntaxError: expected ':' in lambda", line, "SyntaxError")
                val params = PyParser.parseParamDefs(paramTokens)
                val evaluatedDefaults = linkedMapOf<String, Any?>()
                for (p in params) {
                    if (p.defaultTokens != null) {
                        evaluatedDefaults[p.name] = evalExprTokens(p.defaultTokens, scope, line)
                    }
                }
                val bodyTokens = mutableListOf<PyToken>()
                var depth = 0
                while (peek() != null) {
                    val t = peek()!!
                    if (depth == 0 && t.type == PyTokenType.SYMBOL && t.text in listOf(",", ")", "]", "}")) break
                    if (t.type == PyTokenType.SYMBOL && t.text in listOf("(", "[", "{")) depth++
                    if (t.type == PyTokenType.SYMBOL && t.text in listOf(")", "]", "}")) {
                        if (depth == 0) break
                        depth--
                    }
                    bodyTokens.add(consume())
                }
                return PyFunction("<lambda>", params, emptyList(), scope, exprBodyTokens = bodyTokens, evaluatedDefaults = evaluatedDefaults)
            }
            if (peek()?.type == PyTokenType.IDENT && isSym(peek(1), ":=")) {
                val targetName = consume().text
                consume() // :=
                val assigned = parseLambda()
                scope.set(targetName, assigned)
                return assigned
            }
            parseTernary()
        }

        private fun skipExpressionUntil(stopWords: Set<String>) {
            var depth = 0
            var inLambdaParams = false
            while (peek() != null) {
                val t = peek()!!
                if (depth == 0 && (t.type == PyTokenType.SYMBOL || t.type == PyTokenType.IDENT)) {
                    if (t.type == PyTokenType.IDENT && t.text == "lambda") {
                        inLambdaParams = true
                    } else if (t.type == PyTokenType.SYMBOL && t.text == ":" && inLambdaParams) {
                        inLambdaParams = false
                        consume()
                        continue
                    } else if (t.text in stopWords) {
                        break
                    }
                }
                if (t.type == PyTokenType.SYMBOL && t.text in listOf("(", "[", "{")) depth++
                else if (t.type == PyTokenType.SYMBOL && t.text in listOf(")", "]", "}")) {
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
                if (depth == 0 && (t.type == PyTokenType.SYMBOL || t.type == PyTokenType.IDENT)) {
                    if (t.type == PyTokenType.IDENT && t.text == "if") {
                        hasTopLevelIf = true
                        break
                    }
                    if (t.text in listOf(",", ")", "]", "}", "for", "else", ":", "=", ":=")) break
                }
                if (t.type == PyTokenType.SYMBOL && t.text in listOf("(", "[", "{")) depth++
                else if (t.type == PyTokenType.SYMBOL && t.text in listOf(")", "]", "}")) {
                    if (depth == 0) break
                    depth--
                }
                scanPos++
            }
            if (!hasTopLevelIf) return parseOr()
            val trueTokens = collectUntilTopLevel(listOf("if"))
            if (!match("if")) throw PyInterpreterException("SyntaxError: expected 'if' in conditional expression", line, "SyntaxError")
            val cond = parseOr()
            if (!match("else")) throw PyInterpreterException("SyntaxError: expected 'else' in conditional expression", line, "SyntaxError")
            return if (PythonStdlib.isTruthy(cond, interp)) {
                skipExpressionUntil(setOf(",", ")", "]", "}", "for", "=", ":=", ":"))
                ExprParser(trueTokens, scope, line).parseOr()
            } else {
                parseLambda()
            }
        }

        suspend fun parseOr(): Any? {
            var left = parseAnd()
            while (match("or")) {
                if (PythonStdlib.isTruthy(left, interp)) {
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
                if (!PythonStdlib.isTruthy(left, interp)) {
                    skipExpressionUntil(setOf("and", "or", "if", "else", "for", ",", ")", "]", "}", ":", "=", ":="))
                } else {
                    left = parseNot()
                }
            }
            return left
        }

        suspend fun parseNot(): Any? {
            if (match("not")) return withExprDepth(line) { !PythonStdlib.isTruthy(parseNot(), interp) }
            return parseComparison()
        }

        suspend fun parseComparison(): Any? {
            var left = parseBitOr()
            val compOps = setOf("==", "!=", "<", "<=", ">", ">=", "in", "is")
            var hasChain = false
            var chainResult = true
            while (true) {
                val tok = peek()
                val op = if (tok != null && (tok.type == PyTokenType.SYMBOL || tok.type == PyTokenType.IDENT)) tok.text else null
                if (op in compOps) {
                    consume()
                    val negated = op == "is" && match("not")
                    val right = parseBitOr()
                    val stepRes = when (op) {
                        "==" -> pyEquals(left, right)
                        "!=" -> !pyEquals(left, right)
                        "<", "<=", ">", ">=" -> PythonStdlib.compareRelation(op, left, right, interp, line)
                        "in" -> PythonStdlib.containsValue(right, left, interp)
                        "is" -> {
                            val eq = left === right || (left == null && right == null) ||
                                (left is Boolean && right is Boolean && left == right) ||
                                (left is Long && right is Long && left == right)
                            if (negated) !eq else eq
                        }
                        else -> false
                    }
                    hasChain = true
                    chainResult = chainResult && stepRes
                    left = right
                } else if (op == "not" && isKw(peek(1), "in")) {
                    consume(); consume()
                    val right = parseBitOr()
                    hasChain = true
                    chainResult = chainResult && !PythonStdlib.containsValue(right, left, interp)
                    left = right
                } else break
            }
            return if (hasChain) chainResult else left
        }

        suspend fun parseBitOr(): Any? {
            var left = parseBitXor()
            while (match("|")) {
                left = applyBinary("|", left, parseBitXor(), line)
            }
            return left
        }

        suspend fun parseBitXor(): Any? {
            var left = parseBitAnd()
            while (match("^")) {
                left = applyBinary("^", left, parseBitAnd(), line)
            }
            return left
        }

        suspend fun parseBitAnd(): Any? {
            var left = parseShift()
            while (match("&")) {
                left = applyBinary("&", left, parseShift(), line)
            }
            return left
        }

        suspend fun parseShift(): Any? {
            var left = parseAddSub()
            while (isSym(peek(), "<<") || isSym(peek(), ">>")) {
                val op = consume().text
                left = applyBinary(op, left, parseAddSub(), line)
            }
            return left
        }

        suspend fun parseAddSub(): Any? {
            var left = parseMulDiv()
            while (isSym(peek(), "+") || isSym(peek(), "-")) {
                val op = consume().text
                val right = parseMulDiv()
                left = applyBinary(op, left, right, line)
            }
            return left
        }

        suspend fun parseMulDiv(): Any? {
            var left = parseUnary()
            while (peek()?.let { it.type == PyTokenType.SYMBOL && it.text in listOf("*", "/", "//", "%", "@") } == true) {
                val op = consume().text
                val right = parseUnary()
                left = applyBinary(op, left, right, line)
            }
            return left
        }

        suspend fun parseUnary(): Any? = withExprDepth(line) {
            when {
                match("-") -> {
                    val v = parseUnary()
                    when (v) {
                        is Long -> -v
                        is Int -> -v.toLong()
                        is PyComplex -> PyComplex(-v.real, -v.imag)
                        is Number -> -v.toDouble()
                        is Boolean -> if (v) -1L else 0L
                        is PyInstance -> {
                            val negFn = v.fields["__neg__"] ?: interp.lookupClassMember(v.pyClass, "__neg__")
                            when (negFn) {
                                is PyFunction -> interp.callCallable(PyBoundMethod(v, negFn), emptyList(), emptyMap(), line)
                                is PyBuiltin -> negFn.invoke(if (negFn.isStatic) emptyList() else listOf(v), emptyMap())
                                else -> throw PyInterpreterException("TypeError: bad operand type for unary -: '${v.pyClass.name}'", line, "TypeError")
                            }
                        }
                        else -> throw PyInterpreterException("TypeError: bad operand type for unary -: '${PythonStdlib.pyTypeName(v)}'", line, "TypeError")
                    }
                }
                match("+") -> {
                    val v = parseUnary()
                    when (v) {
                        is Long, is Double, is Int, is PyComplex -> v
                        is Number -> v.toDouble()
                        is Boolean -> if (v) 1L else 0L
                        is PyInstance -> {
                            val posFn = v.fields["__pos__"] ?: interp.lookupClassMember(v.pyClass, "__pos__")
                            when (posFn) {
                                is PyFunction -> interp.callCallable(PyBoundMethod(v, posFn), emptyList(), emptyMap(), line)
                                is PyBuiltin -> posFn.invoke(if (posFn.isStatic) emptyList() else listOf(v), emptyMap())
                                else -> throw PyInterpreterException("TypeError: bad operand type for unary +: '${v.pyClass.name}'", line, "TypeError")
                            }
                        }
                        else -> throw PyInterpreterException("TypeError: bad operand type for unary +: '${PythonStdlib.pyTypeName(v)}'", line, "TypeError")
                    }
                }
                match("~") -> {
                    val v = parseUnary()
                    when (v) {
                        is Long -> v.inv()
                        is Int -> v.toLong().inv()
                        is Boolean -> if (v) -2L else -1L
                        is PyInstance -> {
                            val invFn = v.fields["__invert__"] ?: interp.lookupClassMember(v.pyClass, "__invert__")
                            when (invFn) {
                                is PyFunction -> interp.callCallable(PyBoundMethod(v, invFn), emptyList(), emptyMap(), line)
                                is PyBuiltin -> invFn.invoke(if (invFn.isStatic) emptyList() else listOf(v), emptyMap())
                                else -> throw PyInterpreterException("TypeError: bad operand type for unary ~: '${v.pyClass.name}'", line, "TypeError")
                            }
                        }
                        else -> throw PyInterpreterException("TypeError: bad operand type for unary ~: '${PythonStdlib.pyTypeName(v)}'", line, "TypeError")
                    }
                }
                match("await") -> parseUnary()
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
                        cur = interp.resolveAttr(cur, attrTok.text, line)
                    }
                    match("(") -> {
                        val posArgs = mutableListOf<Any?>()
                        val kwArgs = linkedMapOf<String, Any?>()
                        while (peek() != null && !isSym(peek(), ")")) {
                            if (match("**")) {
                                val mapVal = parseLambda()
                                if (mapVal is Map<*, *>) mapVal.forEach { (k, v) -> kwArgs[k.toString()] = v }
                            } else if (match("*")) {
                                posArgs.addAll(PythonStdlib.toIterable(parseLambda(), line, interp))
                            } else if (peek()?.type == PyTokenType.IDENT && isSym(peek(1), "=")) {
                                val k = consume().text
                                consume()
                                kwArgs[k] = parseLambda()
                            } else {
                                if (posArgs.isEmpty() && kwArgs.isEmpty()) {
                                    val saveArgPos = pos
                                    val genExprTokens = collectUntilTopLevel(listOf("for", ",", ")"))
                                    if (isKw(peek(), "for")) {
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
                        cur = interp.callCallable(cur, posArgs, kwArgs, line)
                    }
                    match("[") -> {
                        val subItems = mutableListOf<Any?>()
                        var isSingleSlice = false
                        var singleSliceObj: PySlice? = null
                        var sawComma = false
                        while (true) {
                            if (isSym(peek(), "]")) break
                            val firstExpr = if (isSym(peek(), ":")) null else parseLambda()
                            if (match(":")) {
                                val secondExpr = if (isSym(peek(), "]") || isSym(peek(), ",") || isSym(peek(), ":")) null else parseLambda()
                                val stepExpr = if (match(":")) {
                                    if (isSym(peek(), "]") || isSym(peek(), ",")) null else parseLambda()
                                } else null
                                val sl = PySlice(firstExpr, secondExpr, stepExpr)
                                subItems.add(sl)
                                singleSliceObj = sl
                                isSingleSlice = !sawComma && subItems.size == 1
                            } else {
                                subItems.add(firstExpr)
                            }
                            if (match(",")) {
                                sawComma = true
                                isSingleSlice = false
                            } else {
                                break
                            }
                        }
                        if (!match("]")) throw PyInterpreterException("SyntaxError: expected ']'", line, "SyntaxError")
                        cur = when {
                            !sawComma && isSingleSlice && singleSliceObj != null ->
                                sliceValue(cur, singleSliceObj.start, singleSliceObj.stop, singleSliceObj.step, line)
                            !sawComma && subItems.size == 1 ->
                                indexValue(cur, subItems[0], line)
                            else ->
                                indexValue(cur, PyTuple(subItems), line)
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
                PyTokenType.BYTES -> {
                    consume()
                    PyBytes(ByteArray(tok.text.length) { i -> (tok.text[i].code and 0xFF).toByte() })
                }
                PyTokenType.STRING -> {
                    consume()
                    var s = tok.text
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
                        "..." -> PyEllipsis
                        else -> if (scope.contains(tok.text)) scope.get(tok.text)
                        else throw PyInterpreterException("NameError: name '${tok.text}' is not defined", line, "NameError")
                    }
                }
                PyTokenType.SYMBOL -> when (tok.text) {
                    "(" -> {
                        consume()
                        if (match(")")) return PyTuple(emptyList())
                        val savePos = pos
                        val firstTokens = collectUntilTopLevel(listOf("for", ",", ")"))
                        if (isKw(peek(), "for")) {
                            val out = evalComprehension(listOf(firstTokens), scope, line, closing = ")")
                            match(")")
                            return PyGenerator(out.toList())
                        }
                        pos = savePos
                        val first = parseLambda()
                        if (match(",")) {
                            val tuple = mutableListOf(first)
                            while (peek() != null && !isSym(peek(), ")")) {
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
                        if (isKw(peek(), "for")) {
                            val out = evalComprehension(listOf(firstExprTokens), scope, line, closing = "]")
                            match("]")
                            return out
                        }
                        pos = savePos
                        val list = mutableListOf<Any?>()
                        while (peek() != null && !isSym(peek(), "]")) {
                            if (match("*")) list.addAll(PythonStdlib.toIterable(parseLambda(), line, interp))
                            else list.add(parseLambda())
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
                        when {
                            isSym(peek(), ":") || keyOrElemTokens.firstOrNull()?.let { it.type == PyTokenType.SYMBOL && it.text == "**" } == true -> {
                                if (isSym(peek(), ":")) {
                                    consume()
                                    val valTokens = collectUntilTopLevel(listOf("for", ",", "}"))
                                    if (isKw(peek(), "for")) {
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
                                }
                                pos = savePos
                                val map = linkedMapOf<Any?, Any?>()
                                while (peek() != null && !isSym(peek(), "}")) {
                                    if (match("**")) {
                                        val merged = parseLambda()
                                        if (merged is Map<*, *>) merged.forEach { (k, v) -> map[k] = v }
                                    } else {
                                        val k = parseLambda()
                                        if (!match(":")) throw PyInterpreterException("SyntaxError: expected ':' in dict literal", line, "SyntaxError")
                                        map[k] = parseLambda()
                                    }
                                    if (!match(",")) break
                                }
                                if (!match("}")) throw PyInterpreterException("SyntaxError: expected '}'", line, "SyntaxError")
                                map
                            }
                            isKw(peek(), "for") -> {
                                val items = evalComprehension(listOf(keyOrElemTokens), scope, line, closing = "}")
                                match("}")
                                PySet(LinkedHashSet(items))
                            }
                            else -> {
                                pos = savePos
                                val set = PySet()
                                while (peek() != null && !isSym(peek(), "}")) {
                                    if (match("*")) set.items.addAll(PythonStdlib.toIterable(parseLambda(), line, interp))
                                    else set.items.add(parseLambda())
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

        private suspend fun evalComprehension(
            exprParts: List<List<PyToken>>,
            outerScope: PyScope,
            line: Int,
            closing: String
        ): MutableList<Any?> {
            data class CompClause(val target: PyTarget, val iterTokens: List<PyToken>, val condTokensList: List<List<PyToken>>)
            val clauses = mutableListOf<CompClause>()
            while (match("for")) {
                val targetToks = collectUntilTopLevel(listOf("in"))
                if (!match("in")) throw PyInterpreterException("SyntaxError: expected 'in' in comprehension", line, "SyntaxError")
                val iterToks = collectUntilTopLevel(listOf("if", "for", closing))
                val conds = mutableListOf<List<PyToken>>()
                while (match("if")) {
                    conds.add(collectUntilTopLevel(listOf("if", "for", closing)))
                }
                clauses.add(CompClause(PyParser.parseTarget(targetToks, line), iterToks, conds))
            }

            val results = mutableListOf<Any?>()
            suspend fun runClause(idx: Int, curScope: PyScope) {
                if (idx >= clauses.size) {
                    if (exprParts.size == 1) {
                        results.add(ExprParser(exprParts[0], curScope, line).parseLambda())
                    } else {
                        results.add(exprParts.map { ExprParser(it, curScope, line).parseLambda() })
                    }
                    return
                }
                val c = clauses[idx]
                val iterVal = PythonStdlib.toIterable(ExprParser(c.iterTokens, curScope, line).parseTernary(), line, interp)
                val clauseScope = PyScope(parent = curScope)
                for (item in iterVal) {
                    interp.checkExecutionLimits(line)
                    assignTargetLocal(c.target, item, clauseScope, line)
                    val keep = c.condTokensList.all { condToks ->
                        PythonStdlib.isTruthy(ExprParser(condToks, clauseScope, line).parseTernary(), interp)
                    }
                    if (keep) runClause(idx + 1, clauseScope)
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
                if (depth == 0 && (t.type == PyTokenType.SYMBOL || t.type == PyTokenType.IDENT) && t.text in stopWords) break
                if (t.type == PyTokenType.SYMBOL && t.text in listOf("(", "[", "{")) depth++
                if (t.type == PyTokenType.SYMBOL && t.text in listOf(")", "]", "}")) {
                    if (depth == 0) break
                    depth--
                }
                collected.add(consume())
            }
            return collected
        }
    }

    private suspend fun evalTargetSubscriptKey(keyTokens: List<PyToken>, scope: PyScope, line: Int): Any? {
        val colonCount = countTopLevelSymbol(keyTokens, ":")
        if (colonCount > 0 && countTopLevelSymbol(keyTokens, ",") == 0) {
            val parts = splitTopLevelSymbol(keyTokens, ":")
            val start = if (parts.getOrNull(0).isNullOrEmpty()) null else evalExprTokens(parts[0], scope, line)
            val stop = if (parts.getOrNull(1).isNullOrEmpty()) null else evalExprTokens(parts[1], scope, line)
            val step = if (parts.size > 2 && !parts[2].isNullOrEmpty()) evalExprTokens(parts[2], scope, line) else null
            return PySlice(start, stop, step)
        }
        return evalExprTokens(keyTokens, scope, line)
    }

    private fun countTopLevelSymbol(tokens: List<PyToken>, sym: String): Int {
        var depth = 0
        var count = 0
        for (t in tokens) {
            if (t.type == PyTokenType.SYMBOL) {
                when (t.text) {
                    "(", "[", "{" -> depth++
                    ")", "]", "}" -> depth = (depth - 1).coerceAtLeast(0)
                    sym -> if (depth == 0) count++
                }
            }
        }
        return count
    }

    private fun splitTopLevelSymbol(tokens: List<PyToken>, sym: String): List<List<PyToken>> {
        val out = mutableListOf<List<PyToken>>()
        var depth = 0
        var start = 0
        for (i in tokens.indices) {
            val t = tokens[i]
            if (t.type == PyTokenType.SYMBOL) {
                when (t.text) {
                    "(", "[", "{" -> depth++
                    ")", "]", "}" -> depth = (depth - 1).coerceAtLeast(0)
                    sym -> if (depth == 0) { out.add(tokens.subList(start, i)); start = i + 1 }
                }
            }
        }
        out.add(tokens.subList(start, tokens.size))
        return out
    }

    suspend fun evalTargetCurrentValue(target: PyTarget, scope: PyScope, line: Int): Any? {
        return when (target) {
            is PyTarget.Name -> if (scope.contains(target.name)) scope.get(target.name)
            else throw PyInterpreterException("NameError: name '${target.name}' is not defined", line, "NameError")
            is PyTarget.Attr -> interp.resolveAttr(evalExprTokens(target.objTokens, scope, line), target.attr, line)
            is PyTarget.Subscript -> {
                val container = evalExprTokens(target.objTokens, scope, line)
                val key = evalTargetSubscriptKey(target.keyTokens, scope, line)
                if (key is PySlice) sliceValue(container, key.start, key.stop, key.step, line)
                else indexValue(container, key, line)
            }
            else -> throw PyInterpreterException("SyntaxError: invalid target for augmented assignment", line, "SyntaxError")
        }
    }

    suspend fun assignTarget(target: PyTarget, value: Any?, scope: PyScope, line: Int) {
        when (target) {
            is PyTarget.Name -> if (target.name != "_") scope.set(target.name, value)
            is PyTarget.Attr -> {
                val obj = evalExprTokens(target.objTokens, scope, line)
                interp.assignAttr(obj, target.attr, value, line)
            }
            is PyTarget.Subscript -> {
                val container = evalExprTokens(target.objTokens, scope, line)
                val key = evalTargetSubscriptKey(target.keyTokens, scope, line)
                when (container) {
                    is MutableMap<*, *> -> {
                        @Suppress("UNCHECKED_CAST")
                        (container as MutableMap<Any?, Any?>)[key] = value
                    }
                    is MutableList<*> -> {
                        @Suppress("UNCHECKED_CAST")
                        val list = container as MutableList<Any?>
                        if (key is PySlice) {
                            assignListSlice(list, key, value, line)
                        } else {
                            var idx = PythonStdlib.toLong(key).toInt()
                            if (idx < 0) idx += list.size
                            if (idx in list.indices) list[idx] = value
                            else throw PyInterpreterException("IndexError: list assignment index out of range", line, "IndexError")
                        }
                    }
                    is PyByteArray -> {
                        if (key is PySlice) {
                            val rep = PythonStdlib.toIterable(value, line, interp).map { (PythonStdlib.toLong(it).toInt() and 0xFF).toByte() }
                            val asObj = container.bytes.map { it as Any? }.toMutableList()
                            assignListSlice(asObj, key, rep, line)
                            container.bytes.clear()
                            asObj.forEach { container.bytes.add((((it as? Number)?.toInt() ?: 0) and 0xFF).toByte()) }
                        } else {
                            var idx = PythonStdlib.toLong(key).toInt()
                            if (idx < 0) idx += container.bytes.size
                            if (idx !in container.bytes.indices) throw PyInterpreterException("IndexError: bytearray index out of range", line, "IndexError")
                            val byteVal = PythonStdlib.toLong(value).toInt()
                            if (byteVal !in 0..255) throw PyInterpreterException("ValueError: byte must be in range(0, 256)", line, "ValueError")
                            container.bytes[idx] = byteVal.toByte()
                        }
                    }
                    is PyInstance -> {
                        val setItemFn = container.fields["__setitem__"] ?: interp.lookupClassMember(container.pyClass, "__setitem__")
                        when (setItemFn) {
                            is PyFunction -> interp.callCallable(PyBoundMethod(container, setItemFn), listOf(key, value), emptyMap(), line)
                            is PyBuiltin -> interp.callCallable(PyBoundBuiltin(container, setItemFn), listOf(key, value), emptyMap(), line)
                            else -> throw PyInterpreterException("TypeError: '${container.pyClass.name}' object does not support item assignment", line, "TypeError")
                        }
                    }
                    is PyNdArray -> {
                        if (container.ndim <= 1) {
                            var idx = PythonStdlib.toLong(key).toInt()
                            if (idx < 0) idx += container.data.size
                            if (idx !in container.data.indices) throw PyInterpreterException("IndexError: index $idx is out of bounds", line, "IndexError")
                            container.data[idx] = PythonStdlib.toDouble(value)
                        } else {
                            throw PyInterpreterException("TypeError: multi-dimensional item assignment not supported", line, "TypeError")
                        }
                    }
                    else -> throw PyInterpreterException("TypeError: '${PythonStdlib.pyTypeName(container)}' object does not support item assignment", line, "TypeError")
                }
            }
            is PyTarget.Tuple -> {
                val items = PythonStdlib.toIterable(value, line, interp).toList()
                val starIdx = target.items.indexOfFirst { it is PyTarget.Starred }
                if (starIdx == -1) {
                    if (items.size < target.items.size) {
                        throw PyInterpreterException("ValueError: not enough values to unpack (expected ${target.items.size}, got ${items.size})", line, "ValueError")
                    }
                    if (items.size > target.items.size) {
                        throw PyInterpreterException("ValueError: too many values to unpack (expected ${target.items.size})", line, "ValueError")
                    }
                    target.items.forEachIndexed { idx, part ->
                        assignTarget(part, items[idx], scope, line)
                    }
                } else {
                    val beforeCount = starIdx
                    val afterCount = target.items.size - 1 - starIdx
                    if (items.size < beforeCount + afterCount) {
                        throw PyInterpreterException("ValueError: not enough values to unpack (expected at least ${beforeCount + afterCount}, got ${items.size})", line, "ValueError")
                    }
                    for (k in 0 until beforeCount) assignTarget(target.items[k], items[k], scope, line)
                    val starEnd = items.size - afterCount
                    val starred = target.items[starIdx] as PyTarget.Starred
                    assignTarget(starred.inner, items.subList(beforeCount, starEnd).toMutableList(), scope, line)
                    for (k in 0 until afterCount) assignTarget(target.items[starIdx + 1 + k], items[starEnd + k], scope, line)
                }
            }
            is PyTarget.Starred -> assignTarget(target.inner, value, scope, line)
        }
    }

    private fun assignListSlice(list: MutableList<Any?>, slice: PySlice, value: Any?, line: Int) {
        val step = (slice.step as? Number)?.toInt() ?: 1
        if (step == 0) throw PyInterpreterException("ValueError: slice step cannot be zero", line, "ValueError")
        val replacement = PythonStdlib.toIterable(value, line, interp).toList()
        if (slice.step == null || step == 1) {
            val len = list.size
            val rawStart = (slice.start as? Number)?.toInt()?.let { if (it < 0) (len + it).coerceAtLeast(0) else it } ?: 0
            val rawStop = (slice.stop as? Number)?.toInt()?.let { if (it < 0) (len + it).coerceAtLeast(0) else it } ?: len
            val s = rawStart.coerceIn(0, len)
            val e = rawStop.coerceIn(s, len)
            list.subList(s, e).clear()
            list.addAll(s, replacement)
        } else {
            val idxs = sliceIndices(list.size, slice.start, slice.stop, step)
            if (replacement.size != idxs.size) {
                throw PyInterpreterException("ValueError: attempt to assign sequence of size ${replacement.size} to extended slice of size ${idxs.size}", line, "ValueError")
            }
            for (k in idxs.indices) {
                list[idxs[k]] = replacement[k]
            }
        }
    }

    private fun assignTargetLocal(target: PyTarget, value: Any?, scope: PyScope, line: Int) {
        when (target) {
            is PyTarget.Name -> if (target.name != "_") scope.setLocal(target.name, value)
            is PyTarget.Tuple -> {
                val items = PythonStdlib.toIterable(value, line, interp).toList()
                val starIdx = target.items.indexOfFirst { it is PyTarget.Starred }
                if (starIdx == -1) {
                    if (items.size < target.items.size) {
                        throw PyInterpreterException("ValueError: not enough values to unpack (expected ${target.items.size}, got ${items.size})", line, "ValueError")
                    }
                    if (items.size > target.items.size) {
                        throw PyInterpreterException("ValueError: too many values to unpack (expected ${target.items.size})", line, "ValueError")
                    }
                    target.items.forEachIndexed { idx, part -> assignTargetLocal(part, items[idx], scope, line) }
                } else {
                    val beforeCount = starIdx
                    val afterCount = target.items.size - 1 - starIdx
                    if (items.size < beforeCount + afterCount) {
                        throw PyInterpreterException("ValueError: not enough values to unpack", line, "ValueError")
                    }
                    for (k in 0 until beforeCount) assignTargetLocal(target.items[k], items[k], scope, line)
                    val starEnd = items.size - afterCount
                    val starred = target.items[starIdx] as PyTarget.Starred
                    assignTargetLocal(starred.inner, items.subList(beforeCount, starEnd).toMutableList(), scope, line)
                    for (k in 0 until afterCount) assignTargetLocal(target.items[starIdx + 1 + k], items[starEnd + k], scope, line)
                }
            }
            is PyTarget.Starred -> assignTargetLocal(target.inner, value, scope, line)
            else -> runBlocking { assignTarget(target, value, scope, line) }
        }
    }

    suspend fun deleteTarget(target: PyTarget, scope: PyScope, line: Int) {
        when (target) {
            is PyTarget.Name -> {
                if (!scope.contains(target.name)) {
                    throw PyInterpreterException("NameError: name '${target.name}' is not defined", line, "NameError")
                }
                scope.remove(target.name)
            }
            is PyTarget.Attr -> {
                val obj = evalExprTokens(target.objTokens, scope, line)
                if (obj is PyInstance) {
                    if (!obj.fields.containsKey(target.attr)) {
                        throw PyInterpreterException("AttributeError: '${obj.pyClass.name}' object has no attribute '${target.attr}'", line, "AttributeError")
                    }
                    obj.fields.remove(target.attr)
                }
            }
            is PyTarget.Subscript -> {
                val container = evalExprTokens(target.objTokens, scope, line)
                val key = evalTargetSubscriptKey(target.keyTokens, scope, line)
                when (container) {
                    is MutableMap<*, *> -> {
                        if (!container.containsKey(key)) throw PyInterpreterException("KeyError: $key", line, "KeyError")
                        container.remove(key)
                    }
                    is MutableList<*> -> {
                        if (key is PySlice) {
                            val step = (key.step as? Number)?.toInt() ?: 1
                            if (step == 0) throw PyInterpreterException("ValueError: slice step cannot be zero", line, "ValueError")
                            val idxs = sliceIndices(container.size, key.start, key.stop, step).sortedDescending()
                            idxs.forEach { container.removeAt(it) }
                        } else {
                            var idx = PythonStdlib.toLong(key).toInt()
                            if (idx < 0) idx += container.size
                            if (idx !in container.indices) throw PyInterpreterException("IndexError: list assignment index out of range", line, "IndexError")
                            container.removeAt(idx)
                        }
                    }
                    is PyByteArray -> {
                        if (key is PySlice) {
                            val step = (key.step as? Number)?.toInt() ?: 1
                            if (step == 0) throw PyInterpreterException("ValueError: slice step cannot be zero", line, "ValueError")
                            val idxs = sliceIndices(container.bytes.size, key.start, key.stop, step).sortedDescending()
                            idxs.forEach { container.bytes.removeAt(it) }
                        } else {
                            var idx = PythonStdlib.toLong(key).toInt()
                            if (idx < 0) idx += container.bytes.size
                            if (idx !in container.bytes.indices) throw PyInterpreterException("IndexError: bytearray index out of range", line, "IndexError")
                            container.bytes.removeAt(idx)
                        }
                    }
                    is PyInstance -> {
                        val delFn = container.fields["__delitem__"] ?: interp.lookupClassMember(container.pyClass, "__delitem__")
                        when (delFn) {
                            is PyFunction -> interp.callCallable(PyBoundMethod(container, delFn), listOf(key), emptyMap(), line)
                            is PyBuiltin -> interp.callCallable(PyBoundBuiltin(container, delFn), listOf(key), emptyMap(), line)
                            else -> throw PyInterpreterException("TypeError: '${container.pyClass.name}' object does not support item deletion", line, "TypeError")
                        }
                    }
                }
            }
            is PyTarget.Tuple -> target.items.forEach { deleteTarget(it, scope, line) }
            is PyTarget.Starred -> deleteTarget(target.inner, scope, line)
        }
    }

    suspend fun matchPattern(
        pattern: PyPattern,
        subject: Any?,
        bindings: MutableMap<String, Any?>,
        scope: PyScope,
        line: Int
    ): Boolean {
        return when (pattern) {
            PyPattern.Wildcard -> true
            is PyPattern.Capture -> {
                bindings[pattern.name] = subject
                true
            }
            is PyPattern.As -> {
                if (!matchPattern(pattern.inner, subject, bindings, scope, line)) return false
                if (pattern.alias != "_") bindings[pattern.alias] = subject
                true
            }
            is PyPattern.Or -> {
                for (variant in pattern.variants) {
                    val sub = linkedMapOf<String, Any?>()
                    if (matchPattern(variant, subject, sub, scope, line)) {
                        bindings.putAll(sub)
                        return true
                    }
                }
                false
            }
            is PyPattern.Sequence -> {
                if (subject !is List<*>) return false
                val pats = pattern.elements
                if (pattern.starIndex == -1) {
                    if (subject.size != pats.size) return false
                    pats.indices.all { idx -> matchPattern(pats[idx], subject[idx], bindings, scope, line) }
                } else {
                    val before = pattern.starIndex
                    val after = pats.size - 1 - before
                    if (subject.size < before + after) return false
                    for (k in 0 until before) {
                        if (!matchPattern(pats[k], subject[k], bindings, scope, line)) return false
                    }
                    val starEnd = subject.size - after
                    val sName = pattern.starName
                    if (!sName.isNullOrEmpty() && sName != "_") {
                        bindings[sName] = subject.subList(before, starEnd).toMutableList()
                    }
                    for (k in 0 until after) {
                        if (!matchPattern(pats[before + 1 + k], subject[starEnd + k], bindings, scope, line)) return false
                    }
                    true
                }
            }
            is PyPattern.Mapping -> {
                if (subject !is Map<*, *>) return false
                for ((kToks, vPat) in pattern.entries) {
                    val key = evalExprTokens(kToks, scope, line)
                    if (!subject.containsKey(key)) return false
                    if (!matchPattern(vPat, subject[key], bindings, scope, line)) return false
                }
                true
            }
            is PyPattern.Literal -> {
                val lit = runCatching { evalExprTokens(pattern.exprTokens, scope, line) }.getOrNull()
                pyEquals(subject, lit)
            }
        }
    }

    fun applyBinary(op: String, left: Any?, right: Any?, line: Int): Any? {
        if (left is PyNdArray || right is PyNdArray) {
            PythonNumpyModule.applyBinary(op, left, right, line)?.let { return it }
        }
        if (op == "%" && left is String) {
            return PythonStdlib.printfFormat(left, right, line)
        }
        if (op == "+" && left is PyBytes && right is PyBytes) return PyBytes(left.bytes + right.bytes)
        if (op == "+" && left is PyByteArray && right is PyByteArray) return PyByteArray(left.toByteArray() + right.toByteArray())
        if (op == "+" && left is PyByteArray && right is PyBytes) return PyByteArray(left.toByteArray() + right.bytes)
        if (op == "*" && left is PyBytes && right is Number) {
            val count = right.toInt().coerceAtLeast(0)
            if (left.bytes.isNotEmpty() && count.toLong() * left.bytes.size.toLong() > 5_000_000L) {
                throw PyInterpreterException("MemoryError: bytes repetition exceeds 5 MB safety limit", line, "MemoryError")
            }
            val baos = java.io.ByteArrayOutputStream(left.bytes.size * count)
            repeat(count) { baos.write(left.bytes) }
            return PyBytes(baos.toByteArray())
        }
        if (op == "*" && left is Number && right is PyBytes) {
            val count = left.toInt().coerceAtLeast(0)
            if (right.bytes.isNotEmpty() && count.toLong() * right.bytes.size.toLong() > 5_000_000L) {
                throw PyInterpreterException("MemoryError: bytes repetition exceeds 5 MB safety limit", line, "MemoryError")
            }
            val baos = java.io.ByteArrayOutputStream(right.bytes.size * count)
            repeat(count) { baos.write(right.bytes) }
            return PyBytes(baos.toByteArray())
        }
        if (op == "+" && left is String && right is String) return left + right
        if (op == "+" && left is PyTuple && right is PyTuple) return PyTuple(left.items + right.items)
        if (op == "+" && left is List<*> && right is List<*>) return (left + right).toMutableList()
        if (op == "*" && left is String && right is Number) {
            val count = right.toInt().coerceAtLeast(0)
            if (left.isNotEmpty() && count.toLong() * left.length.toLong() > 5_000_000L) {
                throw PyInterpreterException("MemoryError: string repetition exceeds 5M character safety limit", line, "MemoryError")
            }
            return left.repeat(count)
        }
        if (op == "*" && left is Number && right is String) {
            val count = left.toInt().coerceAtLeast(0)
            if (right.isNotEmpty() && count.toLong() * right.length.toLong() > 5_000_000L) {
                throw PyInterpreterException("MemoryError: string repetition exceeds 5M character safety limit", line, "MemoryError")
            }
            return right.repeat(count)
        }
        if (op == "*" && left is PyTuple && right is Number) {
            val count = right.toInt().coerceAtLeast(0)
            if (left.items.isNotEmpty() && count.toLong() * left.items.size.toLong() > 200_000L) {
                throw PyInterpreterException("MemoryError: tuple repetition exceeds 200k element safety limit", line, "MemoryError")
            }
            val out = mutableListOf<Any?>()
            repeat(count) { out.addAll(left.items) }
            return PyTuple(out)
        }
        if (op == "*" && left is Number && right is PyTuple) {
            val count = left.toInt().coerceAtLeast(0)
            if (right.items.isNotEmpty() && count.toLong() * right.items.size.toLong() > 200_000L) {
                throw PyInterpreterException("MemoryError: tuple repetition exceeds 200k element safety limit", line, "MemoryError")
            }
            val out = mutableListOf<Any?>()
            repeat(count) { out.addAll(right.items) }
            return PyTuple(out)
        }
        if (op == "*" && left is List<*> && right is Number) {
            val count = right.toInt().coerceAtLeast(0)
            if (left.isNotEmpty() && count.toLong() * left.size.toLong() > 200_000L) {
                throw PyInterpreterException("MemoryError: list repetition exceeds 200k element safety limit", line, "MemoryError")
            }
            val out = mutableListOf<Any?>()
            repeat(count) { out.addAll(left) }
            return out
        }
        if (op == "*" && left is Number && right is List<*>) {
            val count = left.toInt().coerceAtLeast(0)
            if (right.isNotEmpty() && count.toLong() * right.size.toLong() > 200_000L) {
                throw PyInterpreterException("MemoryError: list repetition exceeds 200k element safety limit", line, "MemoryError")
            }
            val out = mutableListOf<Any?>()
            repeat(count) { out.addAll(right) }
            return out
        }
        if (op == "/" && left is PyInstance && left.pyClass.name == "Path") {
            val joinFn = left.fields["joinpath"] as? PyBuiltin
            if (joinFn != null) return runBlocking { joinFn.invoke(listOf(right?.toString() ?: ""), emptyMap()) }
        }
        if (left is PyInstance) {
            val dunderName = when (op) {
                "+" -> "__add__"; "-" -> "__sub__"; "*" -> "__mul__"
                "/" -> "__truediv__"; "//" -> "__floordiv__"; "%" -> "__mod__"; "**" -> "__pow__"
                "@" -> "__matmul__"; "&" -> "__and__"; "|" -> "__or__"; "^" -> "__xor__"
                "<<" -> "__lshift__"; ">>" -> "__rshift__"
                else -> null
            }
            if (dunderName != null) {
                val instFn = left.fields[dunderName]
                val clsFn = interp.lookupClassMember(left.pyClass, dunderName)
                when {
                    instFn is PyFunction -> return runBlocking { interp.callCallable(PyBoundMethod(left, instFn), listOf(right), emptyMap(), line) }
                    instFn is PyBuiltin -> return runBlocking { instFn.invoke(listOf(right), emptyMap()) }
                    clsFn is PyFunction -> return runBlocking { interp.callCallable(PyBoundMethod(left, clsFn), listOf(right), emptyMap(), line) }
                    clsFn is PyBuiltin -> return runBlocking { clsFn.invoke(if (clsFn.isStatic) listOf(right) else listOf(left, right), emptyMap()) }
                }
            }
        }
        if (right is PyInstance) {
            val rdunder = when (op) {
                "+" -> "__radd__"; "-" -> "__rsub__"; "*" -> "__rmul__"
                "/" -> "__rtruediv__"; "//" -> "__rfloordiv__"; "%" -> "__rmod__"; "**" -> "__rpow__"
                "@" -> "__rmatmul__"; "&" -> "__rand__"; "|" -> "__ror__"; "^" -> "__rxor__"
                else -> null
            }
            if (rdunder != null) {
                val instFn = right.fields[rdunder]
                val clsFn = interp.lookupClassMember(right.pyClass, rdunder)
                when {
                    instFn is PyFunction -> return runBlocking { interp.callCallable(PyBoundMethod(right, instFn), listOf(left), emptyMap(), line) }
                    instFn is PyBuiltin -> return runBlocking { instFn.invoke(listOf(left), emptyMap()) }
                    clsFn is PyFunction -> return runBlocking { interp.callCallable(PyBoundMethod(right, clsFn), listOf(left), emptyMap(), line) }
                    clsFn is PyBuiltin -> return runBlocking { clsFn.invoke(if (clsFn.isStatic) listOf(left) else listOf(right, left), emptyMap()) }
                }
            }
        }
        // Set / FrozenSet set operations
        if ((left is PySet || left is PyFrozenSet) && (right is PySet || right is PyFrozenSet)) {
            val lItems = if (left is PySet) left.items else (left as PyFrozenSet).items
            val rItems = if (right is PySet) right.items else (right as PyFrozenSet).items
            val resItems: LinkedHashSet<Any?>? = when (op) {
                "|" -> LinkedHashSet(lItems + rItems)
                "&" -> LinkedHashSet(lItems.filter { it in rItems })
                "-" -> LinkedHashSet(lItems.filterNot { it in rItems })
                "^" -> LinkedHashSet(lItems.filterNot { it in rItems } + rItems.filterNot { it in lItems })
                else -> null
            }
            if (resItems != null) {
                return if (left is PyFrozenSet) PyFrozenSet(resItems) else PySet(resItems)
            }
        }
        if (op == "|" && left is Map<*, *> && right is Map<*, *>) {
            return linkedMapOf<Any?, Any?>().apply {
                left.forEach { (k, v) -> put(k, v) }
                right.forEach { (k, v) -> put(k, v) }
            }
        }
        // Complex arithmetic
        if (left is PyComplex || right is PyComplex) {
            val c1 = toComplex(left)
            val c2 = toComplex(right)
            return when (op) {
                "+" -> PyComplex(c1.real + c2.real, c1.imag + c2.imag)
                "-" -> PyComplex(c1.real - c2.real, c1.imag - c2.imag)
                "*" -> PyComplex(c1.real * c2.real - c1.imag * c2.imag, c1.real * c2.imag + c1.imag * c2.real)
                "/" -> {
                    val denom = c2.real * c2.real + c2.imag * c2.imag
                    if (denom == 0.0) throw PyInterpreterException("ZeroDivisionError: complex division by zero", line, "ZeroDivisionError")
                    PyComplex((c1.real * c2.real + c1.imag * c2.imag) / denom, (c1.imag * c2.real - c1.real * c2.imag) / denom)
                }
                "**" -> {
                    val r = kotlin.math.hypot(c1.real, c1.imag)
                    if (r == 0.0) return if (c2.real == 0.0 && c2.imag == 0.0) PyComplex(1.0, 0.0) else PyComplex(0.0, 0.0)
                    val theta = kotlin.math.atan2(c1.imag, c1.real)
                    val logR = kotlin.math.ln(r)
                    val a = c2.real * logR - c2.imag * theta
                    val b = c2.imag * logR + c2.real * theta
                    val expA = kotlin.math.exp(a)
                    PyComplex(expA * kotlin.math.cos(b), expA * kotlin.math.sin(b))
                }
                else -> throw PyInterpreterException("TypeError: unsupported operand type(s) for $op: 'complex'", line, "TypeError")
            }
        }
        if (op in listOf("|", "^", "&", "<<", ">>")) {
            val a = PythonStdlib.toLong(left)
            val b = PythonStdlib.toLong(right)
            if (op == "<<" || op == ">>") {
                if (b < 0L) throw PyInterpreterException("ValueError: negative shift count", line, "ValueError")
                return when (op) {
                    "<<" -> if (b >= 64L) 0L else a shl b.toInt()
                    else -> if (b >= 64L) (if (a < 0L) -1L else 0L) else a shr b.toInt()
                }
            }
            return when (op) {
                "|" -> a or b
                "^" -> a xor b
                else -> a and b
            }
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
                "%" -> if (b == 0.0) throw PyInterpreterException("ZeroDivisionError: float modulo", line, "ZeroDivisionError") else {
                    val r = a % b
                    if (r != 0.0 && ((r < 0.0) != (b < 0.0))) r + b else r
                }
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
                "**" -> if (b < 0L) a.toDouble().pow(b.toDouble()) else PythonStdlib.intPowAny(a, b)
                else -> 0L
            }
        }
    }

    private fun toComplex(v: Any?): PyComplex = when (v) {
        is PyComplex -> v
        is Long -> PyComplex(v.toDouble(), 0.0)
        is Int -> PyComplex(v.toDouble(), 0.0)
        is Number -> PyComplex(v.toDouble(), 0.0)
        is Boolean -> PyComplex(if (v) 1.0 else 0.0, 0.0)
        else -> throw PyInterpreterException("TypeError: expected numeric value, got ${PythonStdlib.pyTypeName(v)}", 0, "TypeError")
    }

    private suspend fun interpolateFString(raw: String, scope: PyScope, line: Int): String = withExprDepth(line) {
        val sb = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '{') {
                if (i + 1 < raw.length && raw[i + 1] == '{') {
                    sb.append('{'); i += 2; continue
                }
                val end = findMatchingClosingBrace(raw, i)
                if (end == -1) {
                    sb.append(raw.substring(i))
                    break
                }
                val inner = raw.substring(i + 1, end)
                val colonIdx = if (inner.trimStart().startsWith("lambda ")) -1 else findTopLevelCharColon(inner)
                val lhs = if (colonIdx != -1) inner.substring(0, colonIdx) else inner
                val specPart = if (colonIdx != -1) inner.substring(colonIdx + 1) else null

                var work = lhs
                var conv: Char? = null
                val trimmedRight = work.trimEnd()
                if (trimmedRight.length >= 2) {
                    val tail2 = trimmedRight.takeLast(2)
                    if (tail2 == "!r" || tail2 == "!s" || tail2 == "!a") {
                        conv = tail2[1]
                        work = trimmedRight.dropLast(2)
                    }
                }
                val eqTrimmed = work.trimEnd()
                val hasDebugEq = eqTrimmed.endsWith("=") &&
                    !eqTrimmed.endsWith("==") && !eqTrimmed.endsWith("!=") &&
                    !eqTrimmed.endsWith("<=") && !eqTrimmed.endsWith(">=") &&
                    !eqTrimmed.endsWith(":=")
                val debugPrefix: String?
                val exprCode: String
                if (hasDebugEq) {
                    val eqPos = work.lastIndexOf('=')
                    debugPrefix = lhs.substring(0, eqPos + 1) + lhs.substring(eqPos + 1).takeWhile { it == ' ' }
                    exprCode = work.substring(0, eqPos)
                } else {
                    debugPrefix = null
                    exprCode = work
                }

                val valResult = evalExpr(exprCode, scope, line)
                val converted: Any? = when (conv) {
                    'r' -> interp.formatPyReprAsync(valResult, line)
                    's' -> interp.formatPyStrAsync(valResult, line)
                    'a' -> PythonStdlib.formatPyAscii(valResult)
                    else -> if (hasDebugEq && specPart == null) interp.formatPyReprAsync(valResult, line) else valResult
                }
                val formatted = if (specPart != null) {
                    PythonStdlib.formatSpec(converted, specPart)
                } else if (converted is String && (conv != null || hasDebugEq)) {
                    converted
                } else {
                    interp.formatPyStrAsync(converted, line)
                }
                if (debugPrefix != null) sb.append(debugPrefix)
                sb.append(formatted)
                i = end + 1
            } else if (ch == '}' && i + 1 < raw.length && raw[i + 1] == '}') {
                sb.append('}'); i += 2
            } else {
                sb.append(ch); i++
            }
        }
        sb.toString()
    }

    private fun findMatchingClosingBrace(raw: String, openIdx: Int): Int {
        var depth = 0; var inS = false; var inD = false; var i = openIdx
        while (i < raw.length) {
            val c = raw[i]
            if ((inS || inD) && c == '\\') { i += 2; continue }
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

    private fun findTopLevelCharColon(line: String): Int {
        var depth = 0; var inS = false; var inD = false; var i = 0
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

    private fun indexValue(container: Any?, key: Any?, line: Int): Any? {
        if (key is PySlice) {
            return sliceValue(container, key.start, key.stop, key.step, line)
        }
        return when (container) {
            is PyNdArray -> PythonNumpyModule.indexArray(container, key, line)
            is PyRange -> container.getAt(PythonStdlib.toLong(key), line)
            is PyBytes -> {
                var idx = PythonStdlib.toLong(key).toInt()
                if (idx < 0) idx += container.bytes.size
                if (idx !in container.bytes.indices) throw PyInterpreterException("IndexError: index out of range", line, "IndexError")
                (container.bytes[idx].toInt() and 0xFF).toLong()
            }
            is PyByteArray -> {
                var idx = PythonStdlib.toLong(key).toInt()
                if (idx < 0) idx += container.bytes.size
                if (idx !in container.bytes.indices) throw PyInterpreterException("IndexError: bytearray index out of range", line, "IndexError")
                (container.bytes[idx].toInt() and 0xFF).toLong()
            }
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
                val clsFn = interp.lookupClassMember(container.pyClass, "__getitem__")
                when {
                    instFn is PyFunction -> runBlocking { interp.callCallable(PyBoundMethod(container, instFn), listOf(key), emptyMap(), line) }
                    instFn is PyBuiltin -> runBlocking { instFn.invoke(listOf(key), emptyMap()) }
                    clsFn is PyFunction -> runBlocking { interp.callCallable(PyBoundMethod(container, clsFn), listOf(key), emptyMap(), line) }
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
            is PyNdArray -> PythonNumpyModule.sliceArray(container, startVal, stopVal, stepVal, line)
            is PyRange -> container.sliceRange(startVal, stopVal, stepVal, line)
            is PyBytes -> {
                val idxs = sliceIndices(container.bytes.size, startVal, stopVal, step)
                PyBytes(ByteArray(idxs.size) { container.bytes[idxs[it]] })
            }
            is PyByteArray -> {
                val idxs = sliceIndices(container.bytes.size, startVal, stopVal, step)
                PyByteArray(ByteArray(idxs.size) { container.bytes[idxs[it]] })
            }
            is List<*> -> {
                val out = sliceIndices(container.size, startVal, stopVal, step).map { container[it] }
                if (container is PyTuple) PyTuple(out) else out.toMutableList()
            }
            is String -> sliceIndices(container.length, startVal, stopVal, step).map { container[it] }.joinToString("")
            is PyInstance -> {
                val sl = PySlice(startVal, stopVal, stepVal)
                val instFn = container.fields["__getitem__"]
                val clsFn = interp.lookupClassMember(container.pyClass, "__getitem__")
                when {
                    instFn is PyFunction -> runBlocking { interp.callCallable(PyBoundMethod(container, instFn), listOf(sl), emptyMap(), line) }
                    instFn is PyBuiltin -> runBlocking { instFn.invoke(listOf(sl), emptyMap()) }
                    clsFn is PyFunction -> runBlocking { interp.callCallable(PyBoundMethod(container, clsFn), listOf(sl), emptyMap(), line) }
                    clsFn is PyBuiltin -> runBlocking { clsFn.invoke(if (clsFn.isStatic) listOf(sl) else listOf(container, sl), emptyMap()) }
                    else -> throw PyInterpreterException("TypeError: '${container.pyClass.name}' object is not subscriptable", line, "TypeError")
                }
            }
            else -> throw PyInterpreterException("TypeError: '${PythonStdlib.pyTypeName(container)}' object is not subscriptable", line, "TypeError")
        }
    }

    private fun sliceIndices(len: Int, startVal: Any?, stopVal: Any?, step: Int): List<Int> {
        val out = mutableListOf<Int>()
        if (step > 0) {
            val s = (startVal as? Number)?.toInt()?.let { if (it < 0) (len + it).coerceAtLeast(0) else it } ?: 0
            val e = (stopVal as? Number)?.toInt()?.let { if (it < 0) (len + it).coerceAtLeast(0) else it } ?: len
            var i = s.coerceIn(0, len)
            val bound = e.coerceIn(0, len)
            while (i < bound) { out.add(i); i += step }
        } else {
            val s = (startVal as? Number)?.toInt()?.let { if (it < 0) len + it else it.coerceAtMost(len - 1) } ?: (len - 1)
            val e = (stopVal as? Number)?.toInt()?.let { if (it < 0) len + it else it } ?: -1
            var i = s.coerceAtMost(len - 1)
            while (i > e && i >= 0) { out.add(i); i += step }
        }
        return out
    }

    private fun pyEquals(left: Any?, right: Any?): Boolean = PythonStdlib.pyEquals(left, right, interp)

    private fun parseNumberLiteral(text: String): Any {
        val clean = text.replace("_", "")
        if (clean.endsWith("j", ignoreCase = true)) {
            val imag = clean.dropLast(1).toDoubleOrNull() ?: 0.0
            return PyComplex(0.0, imag)
        }
        if (clean.startsWith("0x", ignoreCase = true)) return clean.drop(2).toLong(16)
        if (clean.startsWith("0b", ignoreCase = true)) return clean.drop(2).toLong(2)
        if (clean.startsWith("0o", ignoreCase = true)) return clean.drop(2).toLong(8)
        return if (clean.contains(".") || clean.contains("e", ignoreCase = true)) clean.toDouble() else clean.toLong()
    }

    companion object {
        private const val MAX_EXPR_DEPTH = 128
    }
}
