package de.henni9000.runtime

enum class PyTokenType {
    IDENT,
    NUMBER,
    STRING,
    FSTRING,
    BYTES,
    SYMBOL
}

data class PyToken(
    val type: PyTokenType,
    val text: String,
    val line: Int = 1,
    val column: Int = 1
)

data class PyLogicalLine(
    val lineNumber: Int,
    val indent: Int,
    val tokens: List<PyToken>
)

/**
 * Lexical scanner for PySlate's Python subset.
 * Handles logical line joining (backslash and open delimiters), triple-quoted strings,
 * comment stripping outside literals, string prefixes (f/r/b/u), numeric bases/exponents,
 * and multi-character Python operators.
 */
object PyLexer {

    private val THREE_CHAR_OPS = setOf("//=", "**=", "<<=", ">>=")
    private val TWO_CHAR_OPS = setOf(
        "==", "!=", "<=", ">=", "//", "**", "<<", ">>", "->", ":=",
        "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "@="
    )
    private val ZERO_WIDTH_CHARS = setOf('\uFEFF', '\u200B', '\u200C', '\u200D', '\u2060')

    fun splitLogicalLines(source: String): List<PyLogicalLine> {
        val rawLines = source.removePrefix("\uFEFF").replace("\r\n", "\n").replace("\r", "\n").lines()
        val logicalLines = mutableListOf<PyLogicalLine>()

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
                        break // strip comment outside quotes
                    } else if (line.startsWith("\"\"\"", j) || line.startsWith("'''", j)) {
                        inTriple = line.substring(j, j + 3)
                        sb.append(inTriple)
                        j += 3
                    } else if (c == '"' || c == '\'') {
                        singleQuote = c
                        sb.append(c)
                        j++
                    } else if (c in ZERO_WIDTH_CHARS) {
                        j++
                    } else if (c == '\u00A0') {
                        sb.append(' ')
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
                val indent = accumulated.takeWhile { it == ' ' || it == '\t' }.replace("\t", "    ").length
                val tokens = tokenize(accumulated.trim(), startLineNo)
                if (tokens.isNotEmpty()) {
                    logicalLines.add(PyLogicalLine(startLineNo, indent, tokens))
                }
            }
        }

        if (sb.isNotEmpty() && sb.toString().isNotBlank()) {
            val accumulated = sb.toString()
            val indent = accumulated.takeWhile { it == ' ' || it == '\t' }.replace("\t", "    ").length
            val tokens = tokenize(accumulated.trim(), startLineNo)
            if (tokens.isNotEmpty()) {
                logicalLines.add(PyLogicalLine(startLineNo, indent, tokens))
            }
        }

        return logicalLines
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

    fun tokenize(input: String, lineNumber: Int = 1): List<PyToken> {
        val out = mutableListOf<PyToken>()
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c.isWhitespace() || c == '\u00A0' || c in ZERO_WIDTH_CHARS) {
                i++
                continue
            }

            // String prefixes (f, r, b, u, fr, rf, rb, br)
            var prefixLen = 0
            var isF = false
            var isRaw = false
            var isBytes = false
            if (c.lowercaseChar() in listOf('f', 'r', 'b', 'u')) {
                val c1 = input.getOrNull(i + 1)
                val c2 = input.getOrNull(i + 2)
                if (c1 == '"' || c1 == '\'') {
                    prefixLen = 1
                    isF = c.lowercaseChar() == 'f'
                    isRaw = c.lowercaseChar() == 'r'
                    isBytes = c.lowercaseChar() == 'b'
                } else if (c1 != null && c1.lowercaseChar() in listOf('f', 'r', 'b') && (c2 == '"' || c2 == '\'')) {
                    prefixLen = 2
                    isF = c.lowercaseChar() == 'f' || c1.lowercaseChar() == 'f'
                    isRaw = c.lowercaseChar() == 'r' || c1.lowercaseChar() == 'r'
                    isBytes = c.lowercaseChar() == 'b' || c1.lowercaseChar() == 'b'
                }
            }

            val tokenCol = i + 1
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
                        when (next) {
                            '\n' -> i += 2
                            'a' -> { sb.append('\u0007'); i += 2 }
                            'b' -> { sb.append('\b'); i += 2 }
                            'f' -> { sb.append('\u000C'); i += 2 }
                            'n' -> { sb.append('\n'); i += 2 }
                            'r' -> { sb.append('\r'); i += 2 }
                            't' -> { sb.append('\t'); i += 2 }
                            'v' -> { sb.append('\u000B'); i += 2 }
                            '0', '1', '2', '3', '4', '5', '6', '7' -> {
                                var octEnd = i + 2
                                var digits = 1
                                while (digits < 3 && octEnd < input.length && input[octEnd] in '0'..'7') {
                                    octEnd++
                                    digits++
                                }
                                val octVal = input.substring(i + 1, octEnd).toInt(8)
                                sb.append((octVal and 0xFF).toChar())
                                i = octEnd
                            }
                            '\\' -> { sb.append('\\'); i += 2 }
                            '\'' -> { sb.append('\''); i += 2 }
                            '"' -> { sb.append('"'); i += 2 }
                            'x' -> {
                                if (i + 3 < input.length) {
                                    val hex = input.substring(i + 2, i + 4)
                                    val cp = hex.toIntOrNull(16)
                                    if (cp != null) { sb.append(cp.toChar()); i += 4 } else { sb.append("\\x"); i += 2 }
                                } else { sb.append("\\x"); i += 2 }
                            }
                            'u' -> {
                                if (i + 5 < input.length) {
                                    val hex = input.substring(i + 2, i + 6)
                                    val cp = hex.toIntOrNull(16)
                                    if (cp != null) { sb.append(cp.toChar()); i += 6 } else { sb.append("\\u"); i += 2 }
                                } else { sb.append("\\u"); i += 2 }
                            }
                            'U' -> {
                                if (i + 9 < input.length) {
                                    val hex = input.substring(i + 2, i + 10)
                                    val cp = hex.toIntOrNull(16)
                                    if (cp != null && Character.isValidCodePoint(cp)) {
                                        sb.append(String(Character.toChars(cp))); i += 10
                                    } else {
                                        sb.append("\\U"); i += 2
                                    }
                                } else { sb.append("\\U"); i += 2 }
                            }
                            else -> { sb.append('\\').append(next); i += 2 }
                        }
                    } else if (isRaw && input[i] == '\\' && i + 1 < input.length) {
                        sb.append('\\').append(input[i + 1])
                        i += 2
                    } else {
                        sb.append(input[i])
                        i++
                    }
                }
                val tokType = when {
                    isF -> PyTokenType.FSTRING
                    isBytes -> PyTokenType.BYTES
                    else -> PyTokenType.STRING
                }
                out.add(PyToken(tokType, sb.toString(), lineNumber, tokenCol))
                continue
            }

            // Number literals (hex, bin, oct, int, float, scientific, leading-dot float)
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
                    if (i < input.length && (input[i] == 'j' || input[i] == 'J')) {
                        i++
                    }
                }
                out.add(PyToken(PyTokenType.NUMBER, input.substring(start, i), lineNumber, tokenCol))
                continue
            }

            if (c.isLetter() || c == '_') {
                val start = i
                while (i < input.length && (input[i].isLetterOrDigit() || input[i] == '_')) i++
                out.add(PyToken(PyTokenType.IDENT, input.substring(start, i), lineNumber, tokenCol))
                continue
            }

            val three = if (i + 2 < input.length) input.substring(i, i + 3) else ""
            if (three == "...") {
                out.add(PyToken(PyTokenType.IDENT, "...", lineNumber, tokenCol))
                i += 3
                continue
            }
            if (three in THREE_CHAR_OPS) {
                out.add(PyToken(PyTokenType.SYMBOL, three, lineNumber, tokenCol))
                i += 3
                continue
            }

            val two = if (i + 1 < input.length) input.substring(i, i + 2) else ""
            if (two in TWO_CHAR_OPS) {
                out.add(PyToken(PyTokenType.SYMBOL, two, lineNumber, tokenCol))
                i += 2
            } else {
                out.add(PyToken(PyTokenType.SYMBOL, c.toString(), lineNumber, tokenCol))
                i++
            }
        }
        return out
    }
}
