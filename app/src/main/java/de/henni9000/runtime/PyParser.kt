package de.henni9000.runtime

/**
 * Token-driven parser that turns Python-subset source text into a typed [PyAstStmt] tree.
 * Replaces fragile regex/line-prefix runtime matching with upfront structural parsing.
 */
object PyParser {

    private data class RawBlockNode(
        val line: Int,
        val indent: Int,
        val tokens: List<PyToken>,
        val children: MutableList<RawBlockNode> = mutableListOf()
    )

    private val COMPOUND_LEADING = setOf(
        "if", "elif", "else", "for", "while", "def", "class",
        "with", "try", "except", "finally"
    )

    private val AUG_ASSIGN_OPS = setOf(
        "//=", "**=", "<<=", ">>=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "@="
    )

    fun parse(source: String): List<PyAstStmt> {
        val logicalLines = PyLexer.splitLogicalLines(source)
        val root = mutableListOf<RawBlockNode>()
        val stack = mutableListOf<RawBlockNode>()

        fun attach(node: RawBlockNode) {
            if (stack.isEmpty()) root.add(node) else stack.last().children.add(node)
        }

        for (ll in logicalLines) {
            while (stack.isNotEmpty() && ll.indent <= stack.last().indent) {
                stack.removeAt(stack.lastIndex)
            }

            val toks = ll.tokens
            if (isCompoundHeaderCandidate(toks)) {
                val colonIdx = findHeaderColonIndex(toks)
                if (colonIdx != -1) {
                    val headerToks = toks.subList(0, colonIdx)
                    val inlineToks = toks.subList(colonIdx + 1, toks.size)
                    val headerNode = RawBlockNode(ll.lineNumber, ll.indent, headerToks)
                    attach(headerNode)
                    if (inlineToks.isEmpty()) {
                        stack.add(headerNode)
                    } else {
                        for (part in splitTopLevelSymbol(inlineToks, ";")) {
                            if (part.isNotEmpty()) {
                                headerNode.children.add(RawBlockNode(ll.lineNumber, ll.indent + 4, part))
                            }
                        }
                    }
                    continue
                }
            }

            for (part in splitTopLevelSymbol(toks, ";")) {
                if (part.isNotEmpty()) {
                    attach(RawBlockNode(ll.lineNumber, ll.indent, part))
                }
            }
        }

        return parseBlock(root)
    }

    private fun isCompoundHeaderCandidate(tokens: List<PyToken>): Boolean {
        val first = tokens.firstOrNull() ?: return false
        if (first.type != PyTokenType.IDENT) return false
        if (first.text in COMPOUND_LEADING) return true
        if (first.text == "async" && tokens.getOrNull(1)?.text == "def") return true
        if ((first.text == "match" || first.text == "case") &&
            findTopLevelSymbol(tokens, "=") == -1 &&
            findHeaderColonIndex(tokens) != -1
        ) {
            return true
        }
        return false
    }

    /**
     * Finds the trailing suite colon ':' of a compound header at bracket depth 0.
     * Note: inside `def f(x: int) -> int:`, the parameter annotation ':' is depth >= 1,
     * and the return arrow '-> int:' has ':' at depth 0 as the final colon.
     */
    private fun findHeaderColonIndex(tokens: List<PyToken>): Int {
        var depth = 0
        var lastTopColon = -1
        var sawArrow = false
        for (i in tokens.indices) {
            val t = tokens[i]
            if (t.type != PyTokenType.SYMBOL) continue
            when (t.text) {
                "(", "[", "{" -> depth++
                ")", "]", "}" -> depth = (depth - 1).coerceAtLeast(0)
                "->" -> if (depth == 0) sawArrow = true
                ":" -> if (depth == 0) {
                    lastTopColon = i
                    if (!sawArrow) {
                        // First top-level ':' ends headers like `if cond:`, `else:`, `match x:`
                        return i
                    }
                }
            }
        }
        return lastTopColon
    }

    private const val MAX_PARSE_DEPTH = 128

    private fun parseBlock(nodes: List<RawBlockNode>, depth: Int = 0): List<PyAstStmt> {
        if (depth > MAX_PARSE_DEPTH) {
            throw PyInterpreterException(
                "RecursionError: maximum nesting depth exceeded while parsing",
                nodes.firstOrNull()?.line ?: 0,
                "RecursionError"
            )
        }
        val result = mutableListOf<PyAstStmt>()
        val pendingDecorators = mutableListOf<List<PyToken>>()
        var i = 0
        while (i < nodes.size) {
            val node = nodes[i]
            val toks = node.tokens
            if (toks.isEmpty()) {
                i++
                continue
            }
            val first = toks[0]

            if (first.text == "@") {
                pendingDecorators.add(toks.drop(1))
                i++
                continue
            }

            if (first.type == PyTokenType.IDENT) {
                when (first.text) {
                    "def", "async" -> if (first.text == "def" || toks.getOrNull(1)?.text == "def") {
                        result.add(parseFuncDef(node, pendingDecorators.toList(), depth + 1))
                        pendingDecorators.clear()
                        i++
                        continue
                    }
                    "class" -> {
                        result.add(parseClassDef(node, pendingDecorators.toList(), depth + 1))
                        pendingDecorators.clear()
                        i++
                        continue
                    }
                    "if" -> {
                        pendingDecorators.clear()
                        val branches = mutableListOf(IfBranch(node.line, toks.drop(1), parseBlock(node.children, depth + 1)))
                        var elseBody: List<PyAstStmt> = emptyList()
                        var j = i + 1
                        while (j < nodes.size) {
                            val next = nodes[j]
                            val head = next.tokens.firstOrNull()?.text
                            if (head == "elif") {
                                branches.add(IfBranch(next.line, next.tokens.drop(1), parseBlock(next.children, depth + 1)))
                                j++
                            } else if (head == "else" && next.tokens.size == 1) {
                                elseBody = parseBlock(next.children, depth + 1)
                                j++
                                break
                            } else {
                                break
                            }
                        }
                        result.add(IfStmt(node.line, branches, elseBody))
                        i = j
                        continue
                    }
                    "for" -> {
                        pendingDecorators.clear()
                        val header = toks.drop(1)
                        val inIdx = findTopLevelIdent(header, "in")
                        if (inIdx <= 0) throw PyInterpreterException("SyntaxError: invalid for loop syntax", node.line, "SyntaxError")
                        val target = parseTarget(header.subList(0, inIdx), node.line)
                        val iterToks = header.subList(inIdx + 1, header.size)
                        val body = parseBlock(node.children, depth + 1)
                        var elseBody: List<PyAstStmt> = emptyList()
                        var nextIdx = i + 1
                        if (nextIdx < nodes.size && nodes[nextIdx].tokens.let { it.size == 1 && it[0].text == "else" }) {
                            elseBody = parseBlock(nodes[nextIdx].children, depth + 1)
                            nextIdx++
                        }
                        result.add(ForStmt(node.line, target, iterToks, body, elseBody))
                        i = nextIdx
                        continue
                    }
                    "while" -> {
                        pendingDecorators.clear()
                        val condToks = toks.drop(1)
                        val body = parseBlock(node.children, depth + 1)
                        var elseBody: List<PyAstStmt> = emptyList()
                        var nextIdx = i + 1
                        if (nextIdx < nodes.size && nodes[nextIdx].tokens.let { it.size == 1 && it[0].text == "else" }) {
                            elseBody = parseBlock(nodes[nextIdx].children, depth + 1)
                            nextIdx++
                        }
                        result.add(WhileStmt(node.line, condToks, body, elseBody))
                        i = nextIdx
                        continue
                    }
                    "with" -> {
                        pendingDecorators.clear()
                        val spec = toks.drop(1)
                        val items = splitTopLevelSymbol(spec, ",").filter { it.isNotEmpty() }.map { itemToks ->
                            val asIdx = findTopLevelIdent(itemToks, "as")
                            if (asIdx != -1 && asIdx + 1 < itemToks.size) {
                                WithItem(
                                    itemToks.subList(0, asIdx),
                                    parseTarget(itemToks.subList(asIdx + 1, itemToks.size), node.line)
                                )
                            } else {
                                WithItem(itemToks, null)
                            }
                        }
                        result.add(WithStmt(node.line, items, parseBlock(node.children, depth + 1)))
                        i++
                        continue
                    }
                    "try" -> if (toks.size == 1) {
                        pendingDecorators.clear()
                        val tryBody = parseBlock(node.children, depth + 1)
                        val excepts = mutableListOf<ExceptClause>()
                        var elseBody: List<PyAstStmt> = emptyList()
                        var finallyBody: List<PyAstStmt> = emptyList()
                        var k = i + 1
                        while (k < nodes.size) {
                            val branch = nodes[k]
                            val bHead = branch.tokens.firstOrNull()?.text
                            when {
                                bHead == "except" -> {
                                    excepts.add(parseExceptClause(branch, depth + 1))
                                    k++
                                }
                                bHead == "else" && branch.tokens.size == 1 -> {
                                    elseBody = parseBlock(branch.children, depth + 1)
                                    k++
                                }
                                bHead == "finally" && branch.tokens.size == 1 -> {
                                    finallyBody = parseBlock(branch.children, depth + 1)
                                    k++
                                    break
                                }
                                else -> break
                            }
                        }
                        result.add(TryStmt(node.line, tryBody, excepts, elseBody, finallyBody))
                        i = k
                        continue
                    }
                    "match" -> if (node.children.isNotEmpty() && findTopLevelSymbol(toks, "=") == -1) {
                        pendingDecorators.clear()
                        val subjectToks = toks.drop(1)
                        val cases = node.children.mapNotNull { cNode ->
                            if (cNode.tokens.firstOrNull()?.text != "case") return@mapNotNull null
                            val cHeader = cNode.tokens.drop(1)
                            val ifIdx = findTopLevelIdent(cHeader, "if")
                            val patToks = if (ifIdx != -1) cHeader.subList(0, ifIdx) else cHeader
                            val guardToks = if (ifIdx != -1) cHeader.subList(ifIdx + 1, cHeader.size) else null
                            MatchCaseClause(
                                line = cNode.line,
                                pattern = parsePattern(patToks),
                                guardTokens = guardToks,
                                body = parseBlock(cNode.children, depth + 1)
                            )
                        }
                        result.add(MatchStmt(node.line, subjectToks, cases))
                        i++
                        continue
                    }
                }
            }

            pendingDecorators.clear()
            result.add(parseSimpleStmt(node.line, toks))
            i++
        }
        return result
    }

    private fun parseFuncDef(node: RawBlockNode, decorators: List<List<PyToken>>, depth: Int): FuncDefStmt {
        val toks = node.tokens
        val isAsync = toks.firstOrNull()?.text == "async"
        val defIdx = if (isAsync) 1 else 0
        val fnName = toks.getOrNull(defIdx + 1)?.text
            ?: throw PyInterpreterException("SyntaxError: expected function name", node.line, "SyntaxError")

        val openIdx = toks.indexOfFirst { it.text == "(" }
        val closeIdx = if (openIdx != -1) findMatchingDelimiter(toks, openIdx, "(", ")") else -1
        val paramToks = if (openIdx != -1 && closeIdx > openIdx) toks.subList(openIdx + 1, closeIdx) else emptyList()
        val params = parseParamDefs(paramToks)
        val body = parseBlock(node.children, depth)
        return FuncDefStmt(
            line = node.line,
            name = fnName,
            params = params,
            body = body,
            decorators = decorators,
            isAsync = isAsync,
            isGenerator = blockContainsYield(body)
        )
    }

    private fun parseClassDef(node: RawBlockNode, decorators: List<List<PyToken>>, depth: Int): ClassDefStmt {
        val toks = node.tokens
        val clsName = toks.getOrNull(1)?.text
            ?: throw PyInterpreterException("SyntaxError: expected class name", node.line, "SyntaxError")
        val openIdx = toks.indexOfFirst { it.text == "(" }
        val closeIdx = if (openIdx != -1) findMatchingDelimiter(toks, openIdx, "(", ")") else -1
        val baseExprs = if (openIdx != -1 && closeIdx > openIdx + 1) {
            splitTopLevelSymbol(toks.subList(openIdx + 1, closeIdx), ",").filter { it.isNotEmpty() }
        } else {
            emptyList()
        }
        return ClassDefStmt(
            line = node.line,
            name = clsName,
            baseExprs = baseExprs,
            body = parseBlock(node.children, depth),
            decorators = decorators
        )
    }

    private fun parseExceptClause(node: RawBlockNode, depth: Int): ExceptClause {
        val header = node.tokens.drop(1)
        val asIdx = findTopLevelIdent(header, "as")
        val typePart = if (asIdx != -1) header.subList(0, asIdx) else header
        val alias = if (asIdx != -1) header.getOrNull(asIdx + 1)?.text else null

        val unwrapped = stripOuterDelim(typePart, "(", ")")
        val typeNames = splitTopLevelSymbol(unwrapped, ",")
            .filter { it.isNotEmpty() }
            .map { tokensToCompactText(it) }
        return ExceptClause(node.line, typeNames, alias, parseBlock(node.children, depth))
    }

    private fun parseSimpleStmt(line: Int, toks: List<PyToken>): PyAstStmt {
        val first = toks[0]
        if (first.type == PyTokenType.IDENT) {
            when (first.text) {
                "pass" -> if (toks.size == 1) return PassStmt(line)
                "break" -> if (toks.size == 1) return BreakStmt(line)
                "continue" -> if (toks.size == 1) return ContinueStmt(line)
                "return" -> return ReturnStmt(line, if (toks.size > 1) toks.drop(1) else null)
                "yield" -> {
                    return if (toks.getOrNull(1)?.text == "from") {
                        YieldFromStmt(line, toks.drop(2))
                    } else {
                        YieldStmt(line, if (toks.size > 1) toks.drop(1) else null)
                    }
                }
                "global" -> return GlobalStmt(
                    line,
                    splitTopLevelSymbol(toks.drop(1), ",").mapNotNull { it.firstOrNull()?.text }
                )
                "nonlocal" -> return NonlocalStmt(
                    line,
                    splitTopLevelSymbol(toks.drop(1), ",").mapNotNull { it.firstOrNull()?.text }
                )
                "del" -> {
                    val targets = splitTopLevelSymbol(toks.drop(1), ",")
                        .filter { it.isNotEmpty() }
                        .map { parseTarget(it, line) }
                    return DelStmt(line, targets)
                }
                "raise" -> return RaiseStmt(line, if (toks.size > 1) toks.drop(1) else null)
                "assert" -> {
                    val parts = splitTopLevelSymbol(toks.drop(1), ",")
                    val condToks = parts.firstOrNull() ?: emptyList()
                    val msgToks = if (parts.size > 1) parts[1] else null
                    return AssertStmt(line, condToks, msgToks)
                }
                "import" -> return parseImportStmt(line, toks.drop(1))
                "from" -> return parseFromImportStmt(line, toks)
            }
        }

        // Augmented assignment (x += 1)
        val augIdx = findTopLevelMatching(toks) { it.text in AUG_ASSIGN_OPS }
        if (augIdx > 0) {
            val target = parseTarget(toks.subList(0, augIdx), line)
            val op = toks[augIdx].text
            val rhs = toks.subList(augIdx + 1, toks.size)
            return AugAssignStmt(line, target, op, rhs)
        }

        // Standard / chained / annotated assignment (a = b = expr or x: int = 1)
        val eqIndices = findAllTopLevelSymbol(toks, "=")
        if (eqIndices.isNotEmpty()) {
            val lastEq = eqIndices.last()
            val rhsToks = toks.subList(lastEq + 1, toks.size)
            val targets = mutableListOf<PyTarget>()
            var annotation: Pair<String, String>? = null
            for (tIdx in eqIndices.indices.reversed()) {
                val start = if (tIdx == 0) 0 else eqIndices[tIdx - 1] + 1
                val end = eqIndices[tIdx]
                val lhsToks = toks.subList(start, end)
                val colonIdx = findTopLevelSymbol(lhsToks, ":")
                if (colonIdx > 0 && lhsToks.subList(0, colonIdx).none { it.text == "[" || it.text == "." }) {
                    val nameToks = lhsToks.subList(0, colonIdx)
                    val annToks = lhsToks.subList(colonIdx + 1, lhsToks.size)
                    val nameText = nameToks.singleOrNull()?.text
                    if (nameText != null) {
                        annotation = nameText to tokensToReadableText(annToks)
                    }
                    targets.add(parseTarget(nameToks, line))
                } else {
                    targets.add(parseTarget(lhsToks, line))
                }
            }
            return AssignStmt(line, targets, rhsToks, annotation)
        }

        // Variable type annotation only: `x: int`
        val colonIdx = findTopLevelSymbol(toks, ":")
        if (colonIdx == 1 && toks[0].type == PyTokenType.IDENT) {
            return AnnAssignStmt(line, toks[0].text, tokensToReadableText(toks.subList(colonIdx + 1, toks.size)))
        }

        return ExprStmt(line, toks)
    }

    private fun parseImportStmt(line: Int, specToks: List<PyToken>): ImportStmt {
        val aliases = splitTopLevelSymbol(specToks, ",").filter { it.isNotEmpty() }.map { part ->
            val asIdx = findTopLevelIdent(part, "as")
            if (asIdx != -1 && asIdx + 1 < part.size) {
                ImportAlias(tokensToCompactText(part.subList(0, asIdx)), part[asIdx + 1].text)
            } else {
                ImportAlias(tokensToCompactText(part), null)
            }
        }
        return ImportStmt(line, aliases)
    }

    private fun parseFromImportStmt(line: Int, toks: List<PyToken>): FromImportStmt {
        val importIdx = findTopLevelIdent(toks, "import")
        if (importIdx <= 1 || importIdx + 1 >= toks.size) {
            throw PyInterpreterException("SyntaxError: invalid from-import syntax", line, "SyntaxError")
        }
        val modSpec = tokensToCompactText(toks.subList(1, importIdx))
        val itemsToks = stripOuterDelim(toks.subList(importIdx + 1, toks.size), "(", ")")
        val items = splitTopLevelSymbol(itemsToks, ",").filter { it.isNotEmpty() }.map { part ->
            val asIdx = findTopLevelIdent(part, "as")
            if (asIdx != -1 && asIdx + 1 < part.size) {
                FromImportItem(tokensToCompactText(part.subList(0, asIdx)), part[asIdx + 1].text)
            } else {
                FromImportItem(tokensToCompactText(part), null)
            }
        }
        return FromImportStmt(line, modSpec, items)
    }

    fun parseTarget(tokens: List<PyToken>, line: Int): PyTarget {
        val clean = stripOuterDelim(tokens, "(", ")")
        if (clean.isEmpty()) throw PyInterpreterException("SyntaxError: empty assignment target", line, "SyntaxError")

        // Unwrap list-style unpacking `[a, b]`
        val unwrapped = if (clean.size >= 2 && clean.first().text == "[" &&
            findMatchingDelimiter(clean, 0, "[", "]") == clean.lastIndex
        ) {
            clean.subList(1, clean.lastIndex)
        } else {
            clean
        }

        val commaParts = splitTopLevelSymbol(unwrapped, ",")
        if (commaParts.size > 1) {
            return PyTarget.Tuple(commaParts.filter { it.isNotEmpty() }.map { parseTarget(it, line) })
        }

        val single = commaParts.firstOrNull() ?: unwrapped
        if (single.isEmpty()) throw PyInterpreterException("SyntaxError: invalid target", line, "SyntaxError")

        if (single.first().text == "*") {
            return PyTarget.Starred(parseTarget(single.drop(1), line))
        }

        // Trailing subscript `base[idx]`
        if (single.last().text == "]") {
            val openIdx = findMatchingOpeningBefore(single, single.lastIndex, "[", "]")
            if (openIdx > 0) {
                return PyTarget.Subscript(
                    objTokens = single.subList(0, openIdx),
                    keyTokens = single.subList(openIdx + 1, single.lastIndex)
                )
            }
        }

        // Trailing attribute `base.attr`
        val lastDot = findTopLevelLastSymbol(single, ".")
        if (lastDot > 0 && lastDot + 1 < single.size) {
            return PyTarget.Attr(
                objTokens = single.subList(0, lastDot),
                attr = single[lastDot + 1].text
            )
        }

        return PyTarget.Name(single.first().text)
    }

    fun parseParamDefs(tokens: List<PyToken>): List<PyParam> {
        if (tokens.isEmpty()) return emptyList()
        var sawStarSeparator = false
        return splitTopLevelSymbol(tokens, ",").mapNotNull { seg ->
            if (seg.isEmpty()) return@mapNotNull null
            val firstText = seg[0].text
            when {
                seg.size == 1 && firstText == "/" -> null
                seg.size == 1 && firstText == "*" -> {
                    sawStarSeparator = true
                    null
                }
                firstText == "**" -> {
                    val name = seg.getOrNull(1)?.text ?: return@mapNotNull null
                    PyParam(name, null, isKwArgs = true)
                }
                firstText == "*" -> {
                    sawStarSeparator = true
                    val name = seg.getOrNull(1)?.text ?: return@mapNotNull null
                    PyParam(name, null, isVarArgs = true)
                }
                else -> {
                    val eqIdx = findTopLevelSymbol(seg, "=")
                    val leftPart = if (eqIdx != -1) seg.subList(0, eqIdx) else seg
                    val defaultToks = if (eqIdx != -1) seg.subList(eqIdx + 1, seg.size) else null
                    val name = leftPart.firstOrNull { it.type == PyTokenType.IDENT }?.text ?: seg[0].text
                    PyParam(name, defaultToks, isKwOnly = sawStarSeparator)
                }
            }
        }
    }

    fun parsePattern(tokens: List<PyToken>): PyPattern {
        if (tokens.size == 1 && tokens[0].text == "_") return PyPattern.Wildcard

        val asIdx = findTopLevelIdent(tokens, "as")
        if (asIdx > 0 && asIdx + 1 < tokens.size) {
            return PyPattern.As(parsePattern(tokens.subList(0, asIdx)), tokens[asIdx + 1].text)
        }

        val orParts = splitTopLevelSymbol(tokens, "|")
        if (orParts.size > 1) {
            return PyPattern.Or(orParts.map { parsePattern(it) })
        }

        if (tokens.size >= 2 &&
            ((tokens.first().text == "[" && tokens.last().text == "]") ||
                (tokens.first().text == "(" && tokens.last().text == ")"))
        ) {
            val inner = tokens.subList(1, tokens.lastIndex)
            if (inner.isEmpty()) return PyPattern.Sequence(emptyList(), -1, null)
            val elemGroups = splitTopLevelSymbol(inner, ",").filter { it.isNotEmpty() }
            val starIdx = elemGroups.indexOfFirst { it.firstOrNull()?.text == "*" }
            var starName: String? = null
            val patterns = elemGroups.mapIndexed { idx, grp ->
                if (idx == starIdx) {
                    starName = grp.getOrNull(1)?.text
                    PyPattern.Wildcard
                } else {
                    parsePattern(grp)
                }
            }
            return PyPattern.Sequence(patterns, starIdx, starName)
        }

        if (tokens.size >= 2 && tokens.first().text == "{" && tokens.last().text == "}") {
            val inner = tokens.subList(1, tokens.lastIndex)
            if (inner.isEmpty()) return PyPattern.Mapping(emptyList())
            val entries = splitTopLevelSymbol(inner, ",").filter { it.isNotEmpty() }.mapNotNull { entry ->
                val colon = findTopLevelSymbol(entry, ":")
                if (colon <= 0) return@mapNotNull null
                entry.subList(0, colon) to parsePattern(entry.subList(colon + 1, entry.size))
            }
            return PyPattern.Mapping(entries)
        }

        if (tokens.size == 1) {
            val t = tokens[0]
            return if (t.type == PyTokenType.IDENT && t.text !in setOf("True", "False", "None")) {
                PyPattern.Capture(t.text)
            } else {
                PyPattern.Literal(tokens)
            }
        }
        return PyPattern.Literal(tokens)
    }

    private fun blockContainsYield(stmts: List<PyAstStmt>): Boolean {
        for (s in stmts) {
            when (s) {
                is YieldStmt, is YieldFromStmt -> return true
                is FuncDefStmt, is ClassDefStmt -> continue
                is IfStmt -> if (s.branches.any { blockContainsYield(it.body) } || blockContainsYield(s.elseBody)) return true
                is ForStmt -> if (blockContainsYield(s.body) || blockContainsYield(s.elseBody)) return true
                is WhileStmt -> if (blockContainsYield(s.body) || blockContainsYield(s.elseBody)) return true
                is WithStmt -> if (blockContainsYield(s.body)) return true
                is TryStmt -> if (blockContainsYield(s.tryBody) || s.exceptClauses.any { blockContainsYield(it.body) } || blockContainsYield(s.elseBody) || blockContainsYield(s.finallyBody)) return true
                is MatchStmt -> if (s.cases.any { blockContainsYield(it.body) }) return true
                else -> Unit
            }
        }
        return false
    }

    private fun splitTopLevelSymbol(tokens: List<PyToken>, symbol: String): List<List<PyToken>> {
        val parts = mutableListOf<List<PyToken>>()
        var depth = 0
        var start = 0
        for (i in tokens.indices) {
            val t = tokens[i]
            if (t.type == PyTokenType.SYMBOL) {
                when (t.text) {
                    "(", "[", "{" -> depth++
                    ")", "]", "}" -> depth = (depth - 1).coerceAtLeast(0)
                    symbol -> if (depth == 0) {
                        parts.add(tokens.subList(start, i))
                        start = i + 1
                    }
                }
            }
        }
        parts.add(tokens.subList(start, tokens.size))
        return parts
    }

    private fun findTopLevelMatching(tokens: List<PyToken>, pred: (PyToken) -> Boolean): Int {
        var depth = 0
        for (i in tokens.indices) {
            val t = tokens[i]
            if (t.type == PyTokenType.SYMBOL && t.text in listOf("(", "[", "{")) {
                depth++
            } else if (t.type == PyTokenType.SYMBOL && t.text in listOf(")", "]", "}")) {
                depth = (depth - 1).coerceAtLeast(0)
            } else if (depth == 0 && pred(t)) {
                return i
            }
        }
        return -1
    }

    private fun findTopLevelSymbol(tokens: List<PyToken>, symbol: String): Int =
        findTopLevelMatching(tokens) { it.type == PyTokenType.SYMBOL && it.text == symbol }

    private fun findTopLevelIdent(tokens: List<PyToken>, ident: String): Int =
        findTopLevelMatching(tokens) { it.type == PyTokenType.IDENT && it.text == ident }

    private fun findAllTopLevelSymbol(tokens: List<PyToken>, symbol: String): List<Int> {
        val out = mutableListOf<Int>()
        var depth = 0
        for (i in tokens.indices) {
            val t = tokens[i]
            if (t.type == PyTokenType.SYMBOL) {
                when (t.text) {
                    "(", "[", "{" -> depth++
                    ")", "]", "}" -> depth = (depth - 1).coerceAtLeast(0)
                    symbol -> if (depth == 0) out.add(i)
                }
            }
        }
        return out
    }

    private fun findTopLevelLastSymbol(tokens: List<PyToken>, symbol: String): Int {
        var depth = 0
        for (i in tokens.lastIndex downTo 0) {
            val t = tokens[i]
            if (t.type == PyTokenType.SYMBOL) {
                when (t.text) {
                    ")", "]", "}" -> depth++
                    "(", "[", "{" -> depth = (depth - 1).coerceAtLeast(0)
                    symbol -> if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun findMatchingDelimiter(tokens: List<PyToken>, openIdx: Int, open: String, close: String): Int {
        var depth = 0
        for (i in openIdx until tokens.size) {
            val t = tokens[i]
            if (t.type == PyTokenType.SYMBOL) {
                when (t.text) {
                    open -> depth++
                    close -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
        }
        return -1
    }

    private fun findMatchingOpeningBefore(tokens: List<PyToken>, closeIdx: Int, open: String, close: String): Int {
        var depth = 0
        for (i in closeIdx downTo 0) {
            val t = tokens[i]
            if (t.type == PyTokenType.SYMBOL) {
                when (t.text) {
                    close -> depth++
                    open -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
        }
        return -1
    }

    private fun stripOuterDelim(tokens: List<PyToken>, open: String, close: String): List<PyToken> {
        var cur = tokens
        while (cur.size >= 2 && cur.first().type == PyTokenType.SYMBOL && cur.first().text == open &&
            findMatchingDelimiter(cur, 0, open, close) == cur.lastIndex
        ) {
            cur = cur.subList(1, cur.lastIndex)
        }
        return cur
    }

    private fun tokensToCompactText(tokens: List<PyToken>): String = tokens.joinToString("") { it.text }
    private fun tokensToReadableText(tokens: List<PyToken>): String = tokens.joinToString(" ") { it.text }
}
