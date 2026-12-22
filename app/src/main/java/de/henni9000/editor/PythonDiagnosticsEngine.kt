package de.henni9000.editor

import de.henni9000.model.DiagnosticIssue
import de.henni9000.model.DiagnosticSeverity

data class PythonDocEntry(
    val symbol: String,
    val signature: String,
    val summary: String,
    val example: String
)

object PythonDiagnosticsEngine {

    private val HEADER_REGEX = Regex("""^(?:async\s+)?(def|class|if|elif|else|for|while|try|except|finally|with|match|case)\b.*""")
    private val BARE_EXCEPT_REGEX = Regex("""^except\s*:""")
    private val BOOL_NONE_CMP_REGEX = Regex("""(?<![=!<>])(==|!=)\s*(None|True|False)\b""")
    private val SIMPLE_IMPORT_REGEX = Regex("""^import\s+([a-zA-Z0-9_.,\s]+?)(?:#.*)?$""")
    private val FROM_IMPORT_REGEX = Regex("""^from\s+\S+\s+import\s+(.+?)(?:#.*)?$""")
    private val ALIAS_REGEX = Regex("""^.+\s+as\s+([a-zA-Z_]\w*)$""")
    private val VALID_IDENT_REGEX = Regex("""^[a-zA-Z_]\w*$""")
    private val WORD_TOKEN_REGEX = Regex("""\b[a-zA-Z_]\w*\b""")
    private val TOP_LEVEL_DEF_REGEX = Regex("""^(?:def |class |async def )""")
    private val EXTRACT_DEF_REGEX = Regex("""(?m)^\s*(?:async\s+)?(?:def|class)\s+([a-zA-Z_]\w*)""")
    private val EXTRACT_VAR_REGEX = Regex("""(?m)^([a-zA-Z_]\w*)\s*=""")
    private val EXTRACT_IMPORT_REGEX = Regex("""(?m)^(?:import|from\s+\S+\s+import)\s+([a-zA-Z_]\w*)""")
    private val DOCSTRING_REGEX = Regex("""^\s*\n\s*(?:\"\"\"([\s\S]*?)\"\"\"|'''([\s\S]*?)''')""")

    private val stdlibDocs: Map<String, PythonDocEntry> = mapOf(
        "print" to PythonDocEntry(
            "print",
            "print(*objects, sep=' ', end='\\n', file=sys.stdout, flush=False)",
            "Print objects to the text stream file, separated by sep and followed by end.",
            "print('Hello', 'PySlate', sep=' | ')"
        ),
        "len" to PythonDocEntry(
            "len",
            "len(s) -> int",
            "Return the number of items in a sequence or collection.",
            "count = len([1, 2, 3])"
        ),
        "range" to PythonDocEntry(
            "range",
            "range(start, stop[, step]) -> range",
            "Return an immutable sequence of integers from start (inclusive) to stop (exclusive).",
            "for i in range(0, 10, 2): print(i)"
        ),
        "enumerate" to PythonDocEntry(
            "enumerate",
            "enumerate(iterable, start=0) -> iterator",
            "Yield pairs containing a count and a value yielded by the iterable argument.",
            "for idx, item in enumerate(items): print(idx, item)"
        ),
        "zip" to PythonDocEntry(
            "zip",
            "zip(*iterables, strict=False) -> iterator",
            "Iterate over several iterables in parallel, producing tuples with an item from each one.",
            "pairs = list(zip(names, scores))"
        ),
        "sorted" to PythonDocEntry(
            "sorted",
            "sorted(iterable, *, key=None, reverse=False) -> list",
            "Return a new sorted list from the items in iterable.",
            "ranked = sorted(users, key=lambda u: u['score'], reverse=True)"
        ),
        "sum" to PythonDocEntry(
            "sum",
            "sum(iterable, /, start=0)",
            "Sum start and the items of an iterable from left to right and return the total.",
            "total = sum(x * x for x in range(5))"
        ),
        "map" to PythonDocEntry(
            "map",
            "map(function, iterable, ...) -> iterator",
            "Return an iterator that applies function to every item of iterable, yielding the results.",
            "doubled = list(map(lambda n: n * 2, nums))"
        ),
        "filter" to PythonDocEntry(
            "filter",
            "filter(function, iterable) -> iterator",
            "Construct an iterator from elements of iterable for which function returns true.",
            "evens = list(filter(lambda n: n % 2 == 0, nums))"
        ),
        "open" to PythonDocEntry(
            "open",
            "open(file, mode='r', encoding=None) -> file object",
            "Open file and return a corresponding file object within the workspace.",
            "with open('data.txt', 'r') as f: content = f.read()"
        ),
        "isinstance" to PythonDocEntry(
            "isinstance",
            "isinstance(object, classinfo) -> bool",
            "Return True if the object argument is an instance of classinfo or of a subclass thereof.",
            "if isinstance(val, (int, float)): process(val)"
        ),
        "json.loads" to PythonDocEntry(
            "json.loads",
            "json.loads(s) -> Any",
            "Deserialize a JSON string to a Python object.",
            "payload = json.loads('{\"ok\": true}')"
        ),
        "json.dumps" to PythonDocEntry(
            "json.dumps",
            "json.dumps(obj, *, indent=None) -> str",
            "Serialize obj to a JSON formatted string.",
            "text = json.dumps({'status': 'ready'}, indent=2)"
        ),
        "math.sqrt" to PythonDocEntry(
            "math.sqrt",
            "math.sqrt(x) -> float",
            "Return the square root of x.",
            "hyp = math.sqrt(a**2 + b**2)"
        ),
        "asyncio.run" to PythonDocEntry(
            "asyncio.run",
            "asyncio.run(coro) -> T",
            "Execute the coroutine and return the result, managing the asyncio event loop.",
            "asyncio.run(main())"
        )
    )

    fun getSymbolDocumentation(symbol: String, sourceCode: String = ""): PythonDocEntry? {
        val clean = symbol.trim()
        stdlibDocs[clean]?.let { return it }
        val shortName = clean.substringAfterLast('.')
        stdlibDocs[shortName]?.let { return it }

        // Look up user-defined function or class docstring inside current source
        val defRegex = Regex("""(?m)^\s*(?:async\s+)?def\s+${Regex.escape(shortName)}\s*\(([^)]*)\)\s*(?:->\s*([^:]+))?:""")
        val defMatch = defRegex.find(sourceCode)
        if (defMatch != null) {
            val params = defMatch.groupValues[1].trim()
            val ret = defMatch.groupValues[2].trim().ifBlank { "Any" }
            val afterHeader = sourceCode.substring(defMatch.range.last + 1)
            val doc = extractLeadingDocstring(afterHeader) ?: "User-defined function in current file."
            return PythonDocEntry(
                symbol = shortName,
                signature = "def $shortName($params) -> $ret",
                summary = doc,
                example = "$shortName(...)"
            )
        }

        val classRegex = Regex("""(?m)^\s*class\s+${Regex.escape(shortName)}(?:\(([^)]*)\))?\s*:""")
        val classMatch = classRegex.find(sourceCode)
        if (classMatch != null) {
            val bases = classMatch.groupValues[1].trim()
            val afterHeader = sourceCode.substring(classMatch.range.last + 1)
            val doc = extractLeadingDocstring(afterHeader) ?: "User-defined class in current file."
            return PythonDocEntry(
                symbol = shortName,
                signature = if (bases.isEmpty()) "class $shortName" else "class $shortName($bases)",
                summary = doc,
                example = "instance = $shortName()"
            )
        }
        return null
    }

    private fun extractLeadingDocstring(afterColon: String): String? {
        val match = DOCSTRING_REGEX.find(afterColon) ?: return null
        return (match.groupValues[1].ifBlank { match.groupValues[2] }).trim()
    }

    fun lintPython(filePath: String, source: String, ruffEnabled: Boolean = true): List<DiagnosticIssue> {
        if (!filePath.endsWith(".py", ignoreCase = true) && !filePath.endsWith(".pyi", ignoreCase = true)) {
            return emptyList()
        }
        val issues = mutableListOf<DiagnosticIssue>()
        val lines = source.lines()

        // 1. Bracket balance & quote balance check
        val stack = ArrayDeque<Pair<Char, Int>>()
        var inTripleQuote: String? = null

        lines.forEachIndexed { idx, rawLine ->
            val lineNum = idx + 1
            val trimmed = rawLine.trim()
            val startedInTriple = inTripleQuote != null

            // Character-level scan for triple-quoted strings, single-line strings, comments, and brackets
            var inSingle = false
            var inDouble = false
            var escaped = false
            var hasCodeOutsideStrings = false
            var cIdx = 0
            while (cIdx < rawLine.length) {
                val ch = rawLine[cIdx]
                val activeTriple = inTripleQuote
                if (activeTriple != null) {
                    if (escaped) {
                        escaped = false
                        cIdx++
                        continue
                    }
                    if (ch == '\\') {
                        escaped = true
                        cIdx++
                        continue
                    }
                    if (rawLine.startsWith(activeTriple, cIdx)) {
                        inTripleQuote = null
                        cIdx += 3
                        continue
                    }
                    cIdx++
                    continue
                }

                if (inSingle || inDouble) {
                    if (escaped) {
                        escaped = false
                        cIdx++
                        continue
                    }
                    if (ch == '\\') {
                        escaped = true
                        cIdx++
                        continue
                    }
                    if ((ch == '\'' && inSingle) || (ch == '"' && inDouble)) {
                        inSingle = false
                        inDouble = false
                    }
                    cIdx++
                    continue
                }

                if (ch == '#') break
                if (rawLine.startsWith("\"\"\"", cIdx)) {
                    hasCodeOutsideStrings = true
                    inTripleQuote = "\"\"\""
                    cIdx += 3
                    continue
                }
                if (rawLine.startsWith("'''", cIdx)) {
                    hasCodeOutsideStrings = true
                    inTripleQuote = "'''"
                    cIdx += 3
                    continue
                }
                if (ch == '\'') {
                    hasCodeOutsideStrings = true
                    inSingle = true
                    cIdx++
                    continue
                }
                if (ch == '"') {
                    hasCodeOutsideStrings = true
                    inDouble = true
                    cIdx++
                    continue
                }
                if (!ch.isWhitespace()) {
                    hasCodeOutsideStrings = true
                }
                when (ch) {
                    '(', '[', '{' -> stack.addLast(ch to lineNum)
                    ')', ']', '}' -> {
                        val expectedOpen = when (ch) {
                            ')' -> '('
                            ']' -> '['
                            else -> '{'
                        }
                        if (stack.isEmpty() || stack.last().first != expectedOpen) {
                            issues.add(
                                DiagnosticIssue(
                                    filePath = filePath,
                                    line = lineNum,
                                    column = cIdx + 1,
                                    message = "Unmatched closing '$ch'",
                                    code = "E999",
                                    severity = DiagnosticSeverity.ERROR
                                )
                            )
                        } else {
                            stack.removeLast()
                        }
                    }
                }
                cIdx++
            }

            if ((inSingle || inDouble) && !escaped) {
                issues.add(
                    DiagnosticIssue(
                        filePath = filePath,
                        line = lineNum,
                        column = rawLine.length.coerceAtLeast(1),
                        message = "Unterminated string literal",
                        code = "E999",
                        severity = DiagnosticSeverity.ERROR
                    )
                )
            }

            val isPureTripleBodyLine = startedInTriple && !hasCodeOutsideStrings
            if (isPureTripleBodyLine) {
                return@forEachIndexed
            }

            // Mixed tabs and spaces
            if (rawLine.startsWith("\t") || (rawLine.takeWhile { it == ' ' || it == '\t' }.contains('\t'))) {
                issues.add(
                    DiagnosticIssue(
                        filePath = filePath,
                        line = lineNum,
                        column = 1,
                        message = "Tab indentation detected (PEP 8 recommends 4 spaces)",
                        code = "W191",
                        severity = DiagnosticSeverity.WARNING
                    )
                )
            }

            // Missing colon on block header
            val codeWithoutComment = stripCommentOutsideQuotes(trimmed)
            val headerMatch = HEADER_REGEX.matches(codeWithoutComment)
            if (headerMatch && !codeWithoutComment.endsWith(":") && !codeWithoutComment.endsWith("\\") && !hasOpenBracketOnLine(codeWithoutComment)) {
                issues.add(
                    DiagnosticIssue(
                        filePath = filePath,
                        line = lineNum,
                        column = rawLine.length.coerceAtLeast(1),
                        message = "Expected ':' at end of block header",
                        code = "E999",
                        severity = DiagnosticSeverity.ERROR
                    )
                )
            }

            if (ruffEnabled) {
                if (BARE_EXCEPT_REGEX.matches(codeWithoutComment)) {
                    issues.add(
                        DiagnosticIssue(
                            filePath = filePath,
                            line = lineNum,
                            column = 1,
                            message = "Bare 'except:' catches BaseException; specify Exception",
                            code = "E722",
                            severity = DiagnosticSeverity.WARNING
                        )
                    )
                }
                if (BOOL_NONE_CMP_REGEX.containsMatchIn(codeWithoutComment)) {
                    issues.add(
                        DiagnosticIssue(
                            filePath = filePath,
                            line = lineNum,
                            column = 1,
                            message = "Use 'is' or 'is not' when comparing to None/True/False",
                            code = "E711",
                            severity = DiagnosticSeverity.INFO
                        )
                    )
                }
                if (rawLine.length > 100) {
                    issues.add(
                        DiagnosticIssue(
                            filePath = filePath,
                            line = lineNum,
                            column = 101,
                            message = "Line exceeds 100 characters (${rawLine.length})",
                            code = "E501",
                            severity = DiagnosticSeverity.INFO
                        )
                    )
                }
            }
        }

        while (stack.isNotEmpty()) {
            val (openChar, openLine) = stack.removeLast()
            issues.add(
                DiagnosticIssue(
                    filePath = filePath,
                    line = openLine,
                    column = 1,
                    message = "Unclosed '$openChar'",
                    code = "E999",
                    severity = DiagnosticSeverity.ERROR
                )
            )
        }

        // Unused import hints (Ruff F401 style) supporting comma lists, aliases, and relative imports
        if (ruffEnabled) {
            val importedByLine = mutableListOf<Pair<Int, List<String>>>()
            lines.forEachIndexed { idx, line ->
                val trimmed = line.trim()
                if (!trimmed.startsWith("import ") && !trimmed.startsWith("from ")) return@forEachIndexed
                val importedSymbols = mutableListOf<String>()
                SIMPLE_IMPORT_REGEX.find(trimmed)?.let { m ->
                    m.groupValues[1].split(",").forEach { seg ->
                        val s = seg.trim()
                        val aliasMatch = ALIAS_REGEX.find(s)
                        val sym = aliasMatch?.groupValues?.get(1) ?: s.substringBefore(".").trim()
                        if (sym.isNotBlank() && VALID_IDENT_REGEX.matches(sym)) importedSymbols.add(sym)
                    }
                }
                FROM_IMPORT_REGEX.find(trimmed)?.let { m ->
                    val body = m.groupValues[1].trim().removeSurrounding("(", ")")
                    if (!body.startsWith("*") && !body.endsWith("(")) {
                        body.split(",").forEach { seg ->
                            val s = seg.trim()
                            val aliasMatch = ALIAS_REGEX.find(s)
                            val sym = aliasMatch?.groupValues?.get(1) ?: s
                            if (sym.isNotBlank() && VALID_IDENT_REGEX.matches(sym)) importedSymbols.add(sym)
                        }
                    }
                }
                val visibleSymbols = importedSymbols.filter { !it.startsWith("_") }
                if (visibleSymbols.isNotEmpty()) {
                    importedByLine.add(idx to visibleSymbols)
                }
            }
            if (importedByLine.isNotEmpty()) {
                val symbolLineMask = HashMap<String, Int>(256)
                lines.forEachIndexed { idx, line ->
                    WORD_TOKEN_REGEX.findAll(line).forEach { match ->
                        val word = match.value
                        val prev = symbolLineMask[word]
                        if (prev == null) {
                            symbolLineMask[word] = idx
                        } else if (prev != idx) {
                            symbolLineMask[word] = -1
                        }
                    }
                }
                importedByLine.forEach { (idx, symbols) ->
                    symbols.forEach { symbol ->
                        val seen = symbolLineMask[symbol]
                        val usedElsewhere = seen == -1 || (seen != null && seen != idx)
                        if (!usedElsewhere) {
                            issues.add(
                                DiagnosticIssue(
                                    filePath = filePath,
                                    line = idx + 1,
                                    column = 1,
                                    message = "'$symbol' imported but unused",
                                    code = "F401",
                                    severity = DiagnosticSeverity.WARNING
                                )
                            )
                        }
                    }
                }
            }
        }

        return issues.sortedWith(compareBy({ it.severity.ordinal }, { it.line }))
    }

    fun formatPythonCode(source: String, tabWidth: Int = 4): String {
        val spaces = " ".repeat(tabWidth.coerceIn(2, 8))
        val rawLines = source.replace("\r\n", "\n").lines()
        val formatted = mutableListOf<String>()
        var blankRun = 0

        for (rawLine in rawLines) {
            val normalizedIndent = buildString {
                var i = 0
                while (i < rawLine.length && (rawLine[i] == ' ' || rawLine[i] == '\t')) {
                    if (rawLine[i] == '\t') append(spaces) else append(' ')
                    i++
                }
                append(rawLine.substring(i).trimEnd())
            }
            if (normalizedIndent.isBlank()) {
                blankRun++
                if (blankRun <= 2) formatted.add("")
            } else {
                blankRun = 0
                val isTopLevelDef = TOP_LEVEL_DEF_REGEX.containsMatchIn(normalizedIndent)
                if (isTopLevelDef && formatted.isNotEmpty() && formatted.last().isNotBlank()) {
                    // PEP 8: ensure clean separation before top-level definitions
                    formatted.add("")
                }
                formatted.add(normalizedIndent)
            }
        }
        while (formatted.isNotEmpty() && formatted.last().isBlank()) {
            formatted.removeAt(formatted.lastIndex)
        }
        return if (formatted.isEmpty()) "" else formatted.joinToString("\n") + "\n"
    }

    fun extractSymbols(source: String): List<String> {
        val symbols = linkedSetOf<String>()
        EXTRACT_DEF_REGEX.findAll(source).forEach { symbols.add(it.groupValues[1]) }
        EXTRACT_VAR_REGEX.findAll(source).forEach { symbols.add(it.groupValues[1]) }
        EXTRACT_IMPORT_REGEX.findAll(source).forEach { symbols.add(it.groupValues[1]) }
        return symbols.toList()
    }

    private fun stripCommentOutsideQuotes(line: String): String {
        var inS = false
        var inD = false
        var esc = false
        for (i in line.indices) {
            val c = line[i]
            if (esc) { esc = false; continue }
            if (c == '\\') { esc = true; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (c == '#' && !inS && !inD) return line.substring(0, i).trimEnd()
        }
        return line
    }

    private fun hasOpenBracketOnLine(line: String): Boolean {
        var balance = 0
        for (c in line) {
            when (c) {
                '(', '[', '{' -> balance++
                ')', ']', '}' -> balance--
            }
        }
        return balance > 0
    }

    private val autoImportCandidates = listOf(
        "android", "math", "json", "random", "re", "datetime", "os", "time", "sys",
        "hashlib", "base64", "collections", "itertools", "functools", "dataclasses",
        "enum", "statistics", "csv", "pathlib", "sqlite3", "pygame"
    )

    private val autoImportRegexes: Map<String, Regex> = autoImportCandidates.associateWith { mod ->
        Regex("""(?<![.\w])${Regex.escape(mod)}\s*\.""")
    }

    fun detectMissingAutoImports(source: String): List<String> {
        val codeOnly = source.lines()
            .filterNot { it.trimStart().startsWith("#") }
            .joinToString("\n")
        val existingImports = de.henni9000.runtime.ImportResolver.extractTopLevelImports(source).toSet()
        return autoImportCandidates.filter { mod ->
            mod !in existingImports && (autoImportRegexes[mod]?.containsMatchIn(codeOnly) == true)
        }
    }

    fun applyAutoImports(source: String): Pair<String, List<String>> {
        val missing = detectMissingAutoImports(source)
        if (missing.isEmpty()) return source to emptyList()
        val lines = source.lines().toMutableList()
        var insertAt = 0
        // Skip leading docstring or comments/shebang
        while (insertAt < lines.size) {
            val t = lines[insertAt].trim()
            if (t.isEmpty() || t.startsWith("#")) {
                insertAt++
                continue
            }
            if (t.startsWith("\"\"\"") || t.startsWith("'''")) {
                val delim = t.take(3)
                val sameLineEnd = t.indexOf(delim, 3) != -1
                insertAt++
                if (!sameLineEnd) {
                    while (insertAt < lines.size && !lines[insertAt].contains(delim)) {
                        insertAt++
                    }
                    if (insertAt < lines.size) insertAt++
                }
                continue
            }
            if (t.startsWith("import ") || t.startsWith("from ")) {
                insertAt++
                continue
            }
            break
        }
        val importsBlock = missing.sorted().map { "import $it" }
        lines.addAll(insertAt, importsBlock)
        return lines.joinToString("\n") to missing.sorted()
    }
}
