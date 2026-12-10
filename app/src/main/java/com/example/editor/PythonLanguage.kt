package com.example.editor

import android.os.Bundle
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.lang.QuickQuoteHandler
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager
import io.github.rosemoe.sora.lang.analysis.SimpleAnalyzeManager
import io.github.rosemoe.sora.lang.completion.CompletionItemKind
import io.github.rosemoe.sora.lang.completion.CompletionPublisher
import io.github.rosemoe.sora.lang.completion.SimpleCompletionItem
import io.github.rosemoe.sora.lang.format.Formatter
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandleResult
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandler
import io.github.rosemoe.sora.lang.styling.CodeBlock
import io.github.rosemoe.sora.lang.styling.MappedSpans
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.TextStyle
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.ContentReference
import io.github.rosemoe.sora.widget.SymbolPairMatch
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme

/**
 * Sora Editor Language implementation for Python 3 featuring:
 * - Monochrome syntax highlighting (keywords, strings, comments, numbers, decorators, functions)
 * - Smart auto-indent & dedent NewlineHandler
 * - Bracket & quote auto-pairing
 * - Context-aware auto-completion (keywords, stdlib, local symbols)
 * - PEP 8 code formatting
 */
class PythonLanguage(
    private val autoIndentEnabled: () -> Boolean = { true },
    private val tabWidthProvider: () -> Int = { 4 },
    private val installedPackagesProvider: () -> List<String> = { emptyList() },
    private val boldKeywordsEnabled: () -> Boolean = { true },
    private val italicCommentsEnabled: () -> Boolean = { true }
) : Language {

    private val analyzer = PythonAnalyzeManager(boldKeywordsEnabled, italicCommentsEnabled)
    private val formatter = PythonFormatter(tabWidthProvider)
    private val symbolPairs = SymbolPairMatch.DefaultSymbolPairs()
    private val newlineHandlers: Array<NewlineHandler> = arrayOf(PythonNewlineHandler(autoIndentEnabled, tabWidthProvider))

    fun rerunAnalysis() {
        analyzer.rerun()
    }

    override fun getAnalyzeManager(): AnalyzeManager = analyzer

    override fun getInterruptionLevel(): Int = Language.INTERRUPTION_LEVEL_STRONG

    override fun requireAutoComplete(
        content: ContentReference,
        position: CharPosition,
        publisher: CompletionPublisher,
        extraArguments: Bundle
    ) {
        val lineStr = content.getLine(position.line).toString()
        val col = position.column.coerceAtMost(lineStr.length)
        val prefixStart = findWordStart(lineStr, col)
        val prefix = lineStr.substring(prefixStart, col)
        if (prefix.isEmpty()) return

        val lower = prefix.lowercase()
        val sourceText = content.reference.toString()

        PYTHON_KEYWORDS.filter { it.lowercase().startsWith(lower) }.forEach { kw ->
            publisher.addItem(
                SimpleCompletionItem(kw, "keyword", prefix.length, kw)
                    .kind(CompletionItemKind.Keyword)
            )
        }

        PYTHON_BUILTINS.filter { it.first.lowercase().startsWith(lower) }.forEach { (fn, sig) ->
            publisher.addItem(
                SimpleCompletionItem(fn, sig, prefix.length, "$fn()")
                    .kind(CompletionItemKind.Function)
            )
        }

        PYTHON_STDLIB_MODULES.filter { it.lowercase().startsWith(lower) }.forEach { mod ->
            publisher.addItem(
                SimpleCompletionItem(mod, "stdlib module", prefix.length, mod)
                    .kind(CompletionItemKind.Module)
            )
        }

        installedPackagesProvider().filter { it.lowercase().startsWith(lower) }.forEach { pkg ->
            publisher.addItem(
                SimpleCompletionItem(pkg, "installed package", prefix.length, pkg)
                    .kind(CompletionItemKind.Module)
            )
        }

        PythonDiagnosticsEngine.extractSymbols(sourceText)
            .filter { it.lowercase().startsWith(lower) && it != prefix }
            .forEach { sym ->
                publisher.addItem(
                    SimpleCompletionItem(sym, "local symbol", prefix.length, sym)
                        .kind(CompletionItemKind.Variable)
                )
            }
    }

    override fun getIndentAdvance(content: ContentReference, line: Int, column: Int): Int {
        if (!autoIndentEnabled()) return 0
        val lineText = content.getLine(line).toString().substring(0, column.coerceAtMost(content.getColumnCount(line))).trim()
        return if (lineText.endsWith(":")) tabWidthProvider() else 0
    }

    override fun useTab(): Boolean = false

    override fun getFormatter(): Formatter = formatter

    override fun getSymbolPairs(): SymbolPairMatch = symbolPairs

    override fun getNewlineHandlers(): Array<NewlineHandler> = newlineHandlers

    override fun getQuickQuoteHandler(): QuickQuoteHandler? = null

    override fun destroy() {
        analyzer.destroy()
    }

    private fun findWordStart(line: String, col: Int): Int {
        var idx = col
        while (idx > 0 && (line[idx - 1].isLetterOrDigit() || line[idx - 1] == '_')) {
            idx--
        }
        return idx
    }

    companion object {
        val PYTHON_KEYWORDS = setOf(
            "False", "None", "True", "and", "as", "assert", "async", "await",
            "break", "class", "continue", "def", "del", "elif", "else", "except",
            "finally", "for", "from", "global", "if", "import", "in", "is",
            "lambda", "nonlocal", "not", "or", "pass", "raise", "return", "try",
            "while", "with", "yield", "match", "case"
        )

        val PYTHON_BUILTINS = listOf(
            "print" to "print(*objects)",
            "len" to "len(s) -> int",
            "range" to "range(start, stop[, step])",
            "enumerate" to "enumerate(iterable)",
            "zip" to "zip(*iterables)",
            "sorted" to "sorted(iterable, key=None)",
            "sum" to "sum(iterable)",
            "min" to "min(iterable)",
            "max" to "max(iterable)",
            "map" to "map(func, iterable)",
            "filter" to "filter(func, iterable)",
            "isinstance" to "isinstance(obj, classinfo)",
            "open" to "open(file, mode='r')",
            "input" to "input(prompt='')",
            "int" to "int(x=0)",
            "float" to "float(x=0.0)",
            "str" to "str(object='')",
            "list" to "list(iterable=())",
            "dict" to "dict(**kwargs)",
            "set" to "set(iterable=())",
            "tuple" to "tuple(iterable=())",
            "type" to "type(object)",
            "abs" to "abs(x)",
            "round" to "round(number[, ndigits])",
            "any" to "any(iterable)",
            "all" to "all(iterable)"
        )

        val BUILTIN_NAMES: Set<String> = PYTHON_BUILTINS.map { it.first }.toSet()

        val PYTHON_STDLIB_MODULES = listOf(
            "PIL", "android", "asyncio", "bisect", "cmath", "collections", "contextlib",
            "copy", "csv", "dataclasses", "datetime", "decimal", "enum", "fractions",
            "functools", "glob", "hashlib", "heapq", "http", "io", "itertools", "json",
            "logging", "math", "os", "pathlib", "pprint", "pygame", "random", "re",
            "shutil", "socket", "sqlite3", "statistics", "struct", "subprocess", "sys",
            "time", "typing", "unittest", "urllib", "uuid"
        )
    }
}

private class PythonNewlineHandler(
    private val autoIndentEnabled: () -> Boolean,
    private val tabWidthProvider: () -> Int
) : NewlineHandler {
    override fun matchesRequirement(text: Content, position: CharPosition, style: Styles?): Boolean {
        return autoIndentEnabled()
    }

    override fun handleNewline(
        text: Content,
        position: CharPosition,
        style: Styles?,
        tabSize: Int
    ): NewlineHandleResult {
        val line = text.getLineString(position.line)
        val beforeCursor = line.substring(0, position.column.coerceAtMost(line.length))
        val indent = beforeCursor.takeWhile { it == ' ' }
        val trimmed = beforeCursor.trim()
        val extraIndent = if (trimmed.endsWith(":")) " ".repeat(tabWidthProvider()) else ""
        val dedent = if (
            trimmed == "pass" || trimmed == "break" || trimmed == "continue" ||
            trimmed.startsWith("return ") || trimmed == "return" ||
            trimmed.startsWith("raise ") || trimmed == "raise"
        ) {
            tabWidthProvider().coerceAtMost(indent.length)
        } else 0

        val nextIndent = indent.drop(dedent) + extraIndent
        return NewlineHandleResult("\n$nextIndent", 0)
    }
}

private class PythonFormatter(
    private val tabWidthProvider: () -> Int
) : Formatter {
    private var receiver: Formatter.FormatResultReceiver? = null

    override fun format(text: Content, cursorRange: io.github.rosemoe.sora.text.TextRange) {
        val formatted = PythonDiagnosticsEngine.formatPythonCode(text.toString(), tabWidthProvider())
        text.replace(0, text.length, formatted)
        receiver?.onFormatSucceed(formatted, cursorRange)
    }

    override fun formatRegion(
        text: Content,
        rangeToFormat: io.github.rosemoe.sora.text.TextRange,
        cursorRange: io.github.rosemoe.sora.text.TextRange
    ) {
        format(text, cursorRange)
    }

    override fun setReceiver(receiver: Formatter.FormatResultReceiver?) {
        this.receiver = receiver
    }

    override fun isRunning(): Boolean = false

    override fun destroy() {
        receiver = null
    }
}

private class PythonAnalyzeManager(
    private val boldKeywordsEnabled: () -> Boolean,
    private val italicCommentsEnabled: () -> Boolean
) : SimpleAnalyzeManager<Unit>() {

    override fun analyze(text: StringBuilder, delegate: Delegate<Unit>): Styles {
        val styles = Styles()
        val spans = MappedSpans.Builder()
        val lines = text.toString().split('\n')

        var inTripleQuote: String? = null
        val blockStack = ArrayDeque<Pair<Int, Int>>() // indent to startLine

        for (lineIdx in lines.indices) {
            val line = lines[lineIdx]
            val trimmed = line.trim()

            // Track basic indentation blocks for visual guide lines
            if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                val indent = line.takeWhile { it == ' ' }.length
                while (blockStack.isNotEmpty() && indent <= blockStack.last().first) {
                    val (_, startLine) = blockStack.removeLast()
                    if (lineIdx - startLine > 1) {
                        val block = CodeBlock().apply {
                            this.startLine = startLine
                            this.endLine = lineIdx - 1
                            this.startColumn = 0
                            this.endColumn = lines[lineIdx - 1].length
                        }
                        styles.addCodeBlock(block)
                    }
                }
                if (trimmed.endsWith(":")) {
                    blockStack.addLast(indent to lineIdx)
                }
            }

            if (line.isEmpty()) {
                spans.addNormalIfNull()
                continue
            }

            var i = 0
            if (inTripleQuote != null) {
                val closeIdx = line.indexOf(inTripleQuote!!)
                if (closeIdx == -1) {
                    spans.addIfNeeded(lineIdx, 0, TextStyle.makeStyle(EditorColorScheme.LITERAL))
                    continue
                } else {
                    val end = closeIdx + 3
                    spans.addIfNeeded(lineIdx, 0, TextStyle.makeStyle(EditorColorScheme.LITERAL))
                    i = end
                    inTripleQuote = null
                }
            }

            while (i < line.length) {
                val ch = line[i]
                // Comment
                if (ch == '#') {
                    spans.addIfNeeded(
                        lineIdx,
                        i,
                        TextStyle.makeStyle(EditorColorScheme.COMMENT, 0, false, italicCommentsEnabled(), false)
                    )
                    break
                }

                // Triple-quoted strings
                if ((line.startsWith("\"\"\"", i) || line.startsWith("'''", i))) {
                    val delim = line.substring(i, i + 3)
                    spans.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.LITERAL))
                    val nextClose = line.indexOf(delim, i + 3)
                    if (nextClose == -1) {
                        inTripleQuote = delim
                        break
                    } else {
                        i = nextClose + 3
                        continue
                    }
                }

                // String literals (including f/r/b prefix)
                val isPrefixedString = (ch == 'f' || ch == 'r' || ch == 'b' || ch == 'u' || ch == 'F' || ch == 'R') &&
                    i + 1 < line.length && (line[i + 1] == '"' || line[i + 1] == '\'')
                if (ch == '"' || ch == '\'' || isPrefixedString) {
                    val quoteChar = if (isPrefixedString) line[i + 1] else ch
                    spans.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.LITERAL))
                    i += if (isPrefixedString) 2 else 1
                    var escaped = false
                    while (i < line.length) {
                        val sc = line[i]
                        if (escaped) {
                            escaped = false
                        } else if (sc == '\\') {
                            escaped = true
                        } else if (sc == quoteChar) {
                            i++
                            break
                        }
                        i++
                    }
                    continue
                }

                // Decorator
                if (ch == '@') {
                    spans.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.ANNOTATION))
                    i++
                    while (i < line.length && (line[i].isLetterOrDigit() || line[i] == '_' || line[i] == '.')) {
                        i++
                    }
                    continue
                }

                // Numbers -> distinct ATTRIBUTE_VALUE color token
                if (ch.isDigit()) {
                    spans.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.ATTRIBUTE_VALUE))
                    while (i < line.length && (line[i].isLetterOrDigit() || line[i] == '.' || line[i] == '_')) {
                        i++
                    }
                    continue
                }

                // Identifiers, constants, builtins, and keywords
                if (ch.isLetter() || ch == '_') {
                    val start = i
                    while (i < line.length && (line[i].isLetterOrDigit() || line[i] == '_')) {
                        i++
                    }
                    val word = line.substring(start, i)
                    val boldKw = boldKeywordsEnabled()
                    val style = when {
                        word == "True" || word == "False" || word == "None" || word == "self" || word == "cls" ->
                            TextStyle.makeStyle(EditorColorScheme.IDENTIFIER_VAR, 0, boldKw, true, false)
                        PythonLanguage.PYTHON_KEYWORDS.contains(word) ->
                            TextStyle.makeStyle(EditorColorScheme.KEYWORD, 0, boldKw, false, false)
                        PythonLanguage.BUILTIN_NAMES.contains(word) ->
                            TextStyle.makeStyle(EditorColorScheme.ATTRIBUTE_NAME)
                        i < line.length && line[i] == '(' ->
                            TextStyle.makeStyle(EditorColorScheme.FUNCTION_NAME, 0, true, false, false)
                        word.firstOrNull()?.isUpperCase() == true ->
                            TextStyle.makeStyle(EditorColorScheme.ATTRIBUTE_NAME, 0, true, false, false)
                        else ->
                            TextStyle.makeStyle(EditorColorScheme.IDENTIFIER_NAME)
                    }
                    spans.addIfNeeded(lineIdx, start, style)
                    continue
                }

                // Operators & punctuation
                if (!ch.isWhitespace()) {
                    spans.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.OPERATOR))
                } else {
                    spans.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL))
                }
                i++
            }
        }

        while (blockStack.isNotEmpty()) {
            val (_, startLine) = blockStack.removeLast()
            val endLine = lines.lastIndex
            if (endLine - startLine > 1) {
                styles.addCodeBlock(
                    CodeBlock().apply {
                        this.startLine = startLine
                        this.endLine = endLine
                        this.startColumn = 0
                        this.endColumn = lines[endLine].length
                    }
                )
            }
        }

        styles.spans = spans.build()
        styles.finishBuilding()
        return styles
    }
}
