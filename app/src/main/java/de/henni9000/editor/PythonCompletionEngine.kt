package de.henni9000.editor

import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class CompletionSuggestion(
    val label: String,
    val description: String,
    val insertText: String,
    val prefixLength: Int,
    val kind: CompletionSuggestionKind,
    val priority: Int = 50
)

data class ParsedClassInfo(
    val name: String,
    val bases: String,
    val startLine: Int,
    val docstring: String?,
    val methods: List<CompletionMemberSpec>,
    val fields: Set<String>
)

data class ResolvedClass(
    val info: ParsedClassInfo,
    val moduleContext: String,
    val fileSymbols: ParsedSourceSymbols
)

data class ParsedSourceSymbols(
    val moduleAliases: Map<String, String>,
    val importedSymbols: Map<String, Pair<String, String>>, // alias -> (module, memberName)
    val functions: List<CompletionMemberSpec>,
    val classes: Map<String, ParsedClassInfo>,
    val variableTypes: Map<String, String>, // varName -> typeOrModulePath
    val variables: Set<String>,
    val elementTypes: Map<String, String> = emptyMap(), // varName -> element/value type for containers
    val functionReturnTypes: Map<String, String> = emptyMap() // fnName -> return type
)

object PythonCompletionEngine {

    private val parsedFileCache = object : java.util.LinkedHashMap<String, Pair<Long, ParsedSourceSymbols>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, ParsedSourceSymbols>>?): Boolean = size > 64
    }

    private fun getOrParseFileSymbols(file: File): ParsedSourceSymbols? {
        if (!file.isFile || file.length() > 512_000L) return null
        val path = file.canonicalPath
        val modTime = file.lastModified()
        synchronized(parsedFileCache) {
            val cached = parsedFileCache[path]
            if (cached != null && cached.first == modTime) return cached.second
        }
        val text = runCatching { file.readText() }.getOrNull() ?: return null
        val parsed = parseSourceSymbols(text)
        synchronized(parsedFileCache) {
            parsedFileCache[path] = modTime to parsed
        }
        return parsed
    }

    private fun joinLogicalImportLines(lines: List<String>): List<String> {
        val result = mutableListOf<String>()
        var inParens = false
        val current = StringBuilder()
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                if (!inParens) continue
            }
            if (!inParens) {
                if ((trimmed.startsWith("from ") || trimmed.startsWith("import ")) && trimmed.contains("(") && !trimmed.contains(")")) {
                    inParens = true
                    current.append(line.substringBefore("#").trim()).append(" ")
                } else {
                    result.add(line)
                }
            } else {
                current.append(line.substringBefore("#").trim()).append(" ")
                if (line.contains(")")) {
                    inParens = false
                    result.add(current.toString())
                    current.clear()
                }
            }
        }
        return result
    }

    fun computeCompletions(
        sourceText: String,
        lineIndex: Int,
        column: Int,
        installedPackages: List<String> = emptyList(),
        workspaceDir: File? = null,
        sitePackagesDir: File? = null
    ): List<CompletionSuggestion> {
        val lines = sourceText.replace("\r\n", "\n").split('\n')
        val lineStr = lines.getOrElse(lineIndex) { "" }
        val col = column.coerceIn(0, lineStr.length)
        val beforeCursor = lineStr.substring(0, col)

        val symbols = parseSourceSymbols(sourceText)
        val workspaceModules = listWorkspaceModules(workspaceDir)
        val siteModules = listSitePackagesModules(sitePackagesDir)
        val allKnownModules = linkedSetOf<String>().apply {
            addAll(PythonCompletionCatalog.STDLIB_MODULES)
            addAll(workspaceModules)
            addAll(siteModules)
            installedPackages.forEach { pkg ->
                val clean = pkg.trim()
                if (clean.isNotEmpty()) {
                    add(clean)
                    val aliasKey = de.henni9000.runtime.ImportResolver.IMPORT_TO_PYPI_MAP.entries
                        .firstOrNull { it.value.equals(clean, ignoreCase = true) }?.key
                    if (aliasKey != null) add(aliasKey)
                }
            }
        }

        // Mode A: `from <module> import <prefix>`
        val fromImportMatch = Regex("""^\s*from\s+([a-zA-Z_][a-zA-Z0-9_.]*)\s+import\s+(?:.*,\s*)?([a-zA-Z0-9_]*)$""").find(beforeCursor)
        if (fromImportMatch != null) {
            val modulePath = fromImportMatch.groupValues[1]
            val prefix = fromImportMatch.groupValues[2]
            val lower = prefix.lowercase()
            val members = resolveModuleMembers(modulePath, workspaceDir, sitePackagesDir)
            return members
                .filter { prefix.isEmpty() || it.name.lowercase().startsWith(lower) }
                .distinctBy { it.name }
                .map { m ->
                    CompletionSuggestion(
                        label = m.name,
                        description = "from $modulePath · ${m.signature}",
                        insertText = m.name,
                        prefixLength = prefix.length,
                        kind = m.kind,
                        priority = 10
                    )
                }
        }

        // Mode B: `import <prefix>` or `from <prefix>`
        val importPrefixMatch = Regex("""^\s*(?:import|from)\s+(?:.*,\s*)?([a-zA-Z0-9_.]*)$""").find(beforeCursor)
        if (importPrefixMatch != null && !beforeCursor.contains(" import ")) {
            val rawTyped = importPrefixMatch.groupValues[1]
            val prefix = rawTyped.substringAfterLast('.')
            val lower = prefix.lowercase()
            if (rawTyped.contains('.')) {
                val parentMod = rawTyped.substringBeforeLast('.')
                val subMembers = resolveModuleMembers(parentMod, workspaceDir, sitePackagesDir)
                    .filter { it.kind == CompletionSuggestionKind.MODULE }
                return subMembers
                    .filter { prefix.isEmpty() || it.name.lowercase().startsWith(lower) }
                    .map { m ->
                        CompletionSuggestion(
                            label = m.name,
                            description = "$parentMod.${m.name} module",
                            insertText = m.name,
                            prefixLength = prefix.length,
                            kind = CompletionSuggestionKind.MODULE,
                            priority = 10
                        )
                    }
            }
            return allKnownModules
                .filter { prefix.isEmpty() || it.lowercase().startsWith(lower) }
                .sorted()
                .map { mod ->
                    val tag = when {
                        mod in workspaceModules -> "workspace module"
                        mod in siteModules || installedPackages.any { it.equals(mod, true) } -> "installed package"
                        else -> "stdlib module"
                    }
                    CompletionSuggestion(
                        label = mod,
                        description = tag,
                        insertText = mod,
                        prefixLength = prefix.length,
                        kind = CompletionSuggestionKind.MODULE,
                        priority = 15
                    )
                }
        }

        // Mode C: `<receiverExpr>.<memberPrefix>` (identifiers, literals, subscripts, and call chains)
        val dotCtx = extractDotCompletionContext(beforeCursor)
        if (dotCtx != null) {
            val (receiverChain, memberPrefix) = dotCtx
            val lower = memberPrefix.lowercase()
            val resolved = resolveMemberChain(
                receiverChain = receiverChain,
                symbols = symbols,
                lines = lines,
                cursorLine = lineIndex,
                workspaceDir = workspaceDir,
                sitePackagesDir = sitePackagesDir
            )
            return resolved
                .filter { memberPrefix.isEmpty() || it.name.lowercase().startsWith(lower) }
                .distinctBy { it.name }
                .map { m ->
                    CompletionSuggestion(
                        label = m.name,
                        description = m.signature.ifBlank { m.docSummary.ifBlank { "member" } },
                        insertText = m.name + m.insertSuffix,
                        prefixLength = memberPrefix.length,
                        kind = m.kind,
                        priority = 5
                    )
                }
        }

        // Mode D: Normal identifier prefix
        val wordStart = findWordStart(lineStr, col)
        val prefix = lineStr.substring(wordStart, col)
        if (prefix.isEmpty()) return emptyList()
        val lower = prefix.lowercase()

        val out = mutableListOf<CompletionSuggestion>()
        val seenLabels = hashSetOf<String>()

        fun addUnique(item: CompletionSuggestion) {
            if (seenLabels.add("${item.label}:${item.kind}")) {
                out.add(item)
            }
        }

        // 1. User-defined functions in active file
        symbols.functions
            .filter { it.name.lowercase().startsWith(lower) && it.name != prefix }
            .forEach { fn ->
                addUnique(
                    CompletionSuggestion(
                        label = fn.name,
                        description = fn.signature,
                        insertText = fn.name + fn.insertSuffix,
                        prefixLength = prefix.length,
                        kind = CompletionSuggestionKind.FUNCTION,
                        priority = 10
                    )
                )
            }

        // 2. User-defined classes in active file
        symbols.classes.values
            .filter { it.name.lowercase().startsWith(lower) && it.name != prefix }
            .forEach { cls ->
                val initSig = cls.methods.firstOrNull { it.name == "__init__" }?.signature
                val desc = initSig ?: if (cls.bases.isNotBlank()) "class ${cls.name}(${cls.bases})" else "class ${cls.name}"
                addUnique(
                    CompletionSuggestion(
                        label = cls.name,
                        description = desc,
                        insertText = "${cls.name}()",
                        prefixLength = prefix.length,
                        kind = CompletionSuggestionKind.CLASS,
                        priority = 12
                    )
                )
            }

        // 3. Imported symbols via `from mod import Sym` & module aliases (`import math as m`)
        symbols.importedSymbols.forEach { (alias, pair) ->
            if (alias.lowercase().startsWith(lower) && alias != prefix) {
                val (modPath, memberName) = pair
                val resolvedMember = resolveModuleMembers(modPath, workspaceDir, sitePackagesDir)
                    .firstOrNull { it.name == memberName }
                val insert = alias + (resolvedMember?.insertSuffix ?: "")
                addUnique(
                    CompletionSuggestion(
                        label = alias,
                        description = resolvedMember?.signature ?: "from $modPath import $memberName",
                        insertText = insert,
                        prefixLength = prefix.length,
                        kind = resolvedMember?.kind ?: CompletionSuggestionKind.VARIABLE,
                        priority = 14
                    )
                )
            }
        }
        symbols.moduleAliases.forEach { (alias, modPath) ->
            if (alias.lowercase().startsWith(lower) && alias != prefix) {
                addUnique(
                    CompletionSuggestion(
                        label = alias,
                        description = if (alias == modPath) "imported module" else "alias for $modPath",
                        insertText = alias,
                        prefixLength = prefix.length,
                        kind = CompletionSuggestionKind.MODULE,
                        priority = 16
                    )
                )
            }
        }

        // 4. Local variables & parameters
        symbols.variables
            .filter { it.lowercase().startsWith(lower) && it != prefix }
            .forEach { v ->
                val inferred = symbols.variableTypes[v]
                addUnique(
                    CompletionSuggestion(
                        label = v,
                        description = if (inferred != null) "var: $inferred" else "local variable",
                        insertText = v,
                        prefixLength = prefix.length,
                        kind = CompletionSuggestionKind.VARIABLE,
                        priority = 18
                    )
                )
            }

        // 5. Snippets (only when typing at statement indentation)
        if (beforeCursor.trim() == prefix) {
            PythonCompletionCatalog.CODE_SNIPPETS
                .filter { it.trigger.startsWith(lower) }
                .forEach { snip ->
                    val indent = beforeCursor.takeWhile { it == ' ' }
                    val indentedCode = snip.code.lines().mapIndexed { idx, l ->
                        if (idx == 0) l else "$indent$l"
                    }.joinToString("\n")
                    addUnique(
                        CompletionSuggestion(
                            label = "${snip.title} (snippet)",
                            description = snip.summary,
                            insertText = indentedCode,
                            prefixLength = prefix.length,
                            kind = CompletionSuggestionKind.SNIPPET,
                            priority = 22
                        )
                    )
                }
        }

        // 5b. Auto-importable stdlib symbols
        PythonCompletionCatalog.AUTO_IMPORTABLE_SYMBOLS.forEach { (sym, mod) ->
            if (sym.lowercase().startsWith(lower) && sym != prefix && !symbols.importedSymbols.containsKey(sym) && !symbols.functions.any { it.name == sym } && !symbols.classes.containsKey(sym)) {
                addUnique(
                    CompletionSuggestion(
                        label = sym,
                        description = "auto-import from $mod",
                        insertText = sym,
                        prefixLength = prefix.length,
                        kind = if (sym.first().isUpperCase()) CompletionSuggestionKind.CLASS else CompletionSuggestionKind.FUNCTION,
                        priority = 23
                    )
                )
            }
        }

        // 6. Python Builtins
        PythonCompletionCatalog.BUILTIN_FUNCTIONS
            .filter { it.name.lowercase().startsWith(lower) }
            .forEach { fn ->
                addUnique(
                    CompletionSuggestion(
                        label = fn.name,
                        description = fn.signature,
                        insertText = fn.name + fn.insertSuffix,
                        prefixLength = prefix.length,
                        kind = fn.kind,
                        priority = 25
                    )
                )
            }

        // 7. Keywords
        PythonCompletionCatalog.KEYWORDS
            .filter { it.lowercase().startsWith(lower) }
            .forEach { kw ->
                addUnique(
                    CompletionSuggestion(
                        label = kw,
                        description = "keyword",
                        insertText = kw,
                        prefixLength = prefix.length,
                        kind = CompletionSuggestionKind.KEYWORD,
                        priority = 30
                    )
                )
            }

        // 8. Installed & Stdlib module names
        allKnownModules
            .filter { it.lowercase().startsWith(lower) }
            .forEach { mod ->
                val tag = if (mod in workspaceModules) "workspace module" else "module"
                addUnique(
                    CompletionSuggestion(
                        label = mod,
                        description = tag,
                        insertText = mod,
                        prefixLength = prefix.length,
                        kind = CompletionSuggestionKind.MODULE,
                        priority = 35
                    )
                )
            }

        return out.sortedBy { it.priority }
    }

    fun parseSourceSymbols(source: String): ParsedSourceSymbols {
        val moduleAliases = linkedMapOf<String, String>()
        val importedSymbols = linkedMapOf<String, Pair<String, String>>()
        val functions = mutableListOf<CompletionMemberSpec>()
        val classes = linkedMapOf<String, ParsedClassInfo>()
        val variableTypes = linkedMapOf<String, String>()
        val variables = linkedSetOf<String>()

        val lines = source.replace("\r\n", "\n").split('\n')

        // Imports
        val importRegex = Regex("""^\s*import\s+([a-zA-Z0-9_.,\s]+?)(?:#.*)?$""")
        val fromRegex = Regex("""^\s*from\s+([.a-zA-Z0-9_]+)\s+import\s+(.+?)(?:#.*)?$""")
        val logicalLines = joinLogicalImportLines(lines)
        for (line in logicalLines) {
            importRegex.find(line)?.let { m ->
                m.groupValues[1].split(',').forEach { seg ->
                    val s = seg.trim()
                    if (s.isNotEmpty()) {
                        val asMatch = Regex("""^([a-zA-Z0-9_.]+)\s+as\s+([a-zA-Z_]\w*)$""").find(s)
                        if (asMatch != null) {
                            moduleAliases[asMatch.groupValues[2]] = asMatch.groupValues[1]
                        } else {
                            moduleAliases[s] = s
                            if (s.contains('.')) {
                                moduleAliases.putIfAbsent(s.substringBefore('.'), s.substringBefore('.'))
                            }
                        }
                    }
                }
            }
            fromRegex.find(line)?.let { m ->
                val modPath = m.groupValues[1]
                val body = m.groupValues[2].trim().removeSurrounding("(", ")")
                if (body.startsWith("*")) {
                    importedSymbols["*"] = modPath to "*"
                } else {
                    body.split(',').forEach { seg ->
                        val s = seg.trim()
                        if (s.isNotEmpty()) {
                            val asMatch = Regex("""^([a-zA-Z_]\w*)\s+as\s+([a-zA-Z_]\w*)$""").find(s)
                            val orig = asMatch?.groupValues?.get(1) ?: s
                            val alias = asMatch?.groupValues?.get(2) ?: s
                            if (Regex("""^[a-zA-Z_]\w*$""").matches(alias)) {
                                importedSymbols[alias] = modPath to orig
                            }
                        }
                    }
                }
            }
        }

        // Pass 1: Classes + methods + self.fields + top-level defs
        val classHeaderRegex = Regex("""^(\s*)class\s+([a-zA-Z_]\w*)(?:\(([^)]*)\))?\s*:""")
        val defHeaderRegex = Regex("""^(\s*)(?:async\s+)?def\s+([a-zA-Z_]\w*)\s*\(([^)]*)\)\s*(?:->\s*([^:]+))?\s*:""")
        val selfAttrRegex = Regex("""self\.([a-zA-Z_]\w*)\s*(?::[^=]+)?=""")

        var currentClass: ParsedClassInfo? = null
        var currentClassIndent = -1
        val classMethodsMap = linkedMapOf<String, MutableList<CompletionMemberSpec>>()
        val classFieldsMap = linkedMapOf<String, LinkedHashSet<String>>()

        for (i in lines.indices) {
            val raw = lines[i]
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val indent = raw.takeWhile { it == ' ' }.length

            if (currentClass != null && indent <= currentClassIndent && !trimmed.startsWith("@")) {
                currentClass = null
                currentClassIndent = -1
            }

            val clsMatch = classHeaderRegex.find(raw)
            if (clsMatch != null) {
                val cName = clsMatch.groupValues[2]
                val bases = clsMatch.groupValues[3].trim()
                val doc = extractDocstringAfter(lines, i)
                val info = ParsedClassInfo(cName, bases, i, doc, emptyList(), emptySet())
                classes[cName] = info
                classMethodsMap[cName] = mutableListOf()
                classFieldsMap[cName] = linkedSetOf()
                currentClass = info
                currentClassIndent = clsMatch.groupValues[1].length
                continue
            }

            val defMatch = defHeaderRegex.find(raw)
            if (defMatch != null) {
                val dIndent = defMatch.groupValues[1].length
                val dName = defMatch.groupValues[2]
                val dParams = defMatch.groupValues[3].trim()
                val dRet = defMatch.groupValues[4].trim()
                val sig = buildString {
                    append("$dName($dParams)")
                    if (dRet.isNotEmpty()) append(" -> $dRet")
                }
                val doc = extractDocstringAfter(lines, i) ?: ""
                val isProperty = i > 0 && lines.subList(0, i).lastOrNull { it.trim().isNotEmpty() }?.trim() == "@property"
                if (currentClass != null && dIndent > currentClassIndent) {
                    val cleanParams = dParams.removePrefix("self").removePrefix(",").trim()
                    val mSpec = CompletionMemberSpec(
                        name = dName,
                        signature = "${currentClass.name}.$dName" + if (isProperty) "" else "($cleanParams)" + if (dRet.isNotEmpty()) " -> $dRet" else "",
                        kind = if (isProperty) CompletionSuggestionKind.FIELD else CompletionSuggestionKind.METHOD,
                        docSummary = doc,
                        insertSuffix = if (isProperty) "" else "()"
                    )
                    classMethodsMap[currentClass.name]?.add(mSpec)
                } else {
                    functions.add(
                        CompletionMemberSpec(
                            name = dName,
                            signature = "def $sig",
                            kind = CompletionSuggestionKind.FUNCTION,
                            docSummary = doc,
                            insertSuffix = "()"
                        )
                    )
                }
                // Extract parameter names & type annotations
                dParams.split(',').forEach { p ->
                    val cleanP = p.trim().trimStart('*').substringBefore('=').trim()
                    val pName = cleanP.substringBefore(':').trim()
                    val pType = cleanP.substringAfter(':', "").trim()
                    if (pName.isNotEmpty() && pName != "self" && pName != "cls" && Regex("""^[a-zA-Z_]\w*$""").matches(pName)) {
                        variables.add(pName)
                        if (pType.isNotEmpty()) {
                            variableTypes[pName] = normalizeTypeName(pType, moduleAliases, importedSymbols)
                        }
                    }
                }
                continue
            }

            if (currentClass != null && indent > currentClassIndent) {
                selfAttrRegex.findAll(trimmed).forEach { am ->
                    classFieldsMap[currentClass.name]?.add(am.groupValues[1])
                }
                // Class-level annotated attribute (`name: str` / `score: int = 10`)
                if (indent == currentClassIndent + 4 || indent <= currentClassIndent + 4) {
                    val classFieldMatch = Regex("""^([a-zA-Z_]\w*)\s*(?::[^=]+)?(?:=.*)?$""").find(trimmed)
                    if (classFieldMatch != null && !trimmed.startsWith("return") && !trimmed.startsWith("if ") && !trimmed.startsWith("for ")) {
                        classFieldsMap[currentClass.name]?.add(classFieldMatch.groupValues[1])
                    }
                }
            }
        }

        classes.keys.toList().forEach { cName ->
            val old = classes[cName] ?: return@forEach
            classes[cName] = old.copy(
                methods = classMethodsMap[cName].orEmpty(),
                fields = classFieldsMap[cName].orEmpty()
            )
        }

        // Variable assignments, control-flow bindings, & type inference
        val functionReturnTypes = linkedMapOf<String, String>()
        functions.forEach { fn ->
            val ret = fn.signature.substringAfter("->", "").trim().substringBefore('[').trim()
            if (ret.isNotEmpty()) {
                functionReturnTypes[fn.name] = normalizeTypeName(ret, moduleAliases, importedSymbols)
            }
        }
        val elementTypes = linkedMapOf<String, String>()

        val assignRegex = Regex("""^\s*([a-zA-Z_]\w*)(?:\s*:\s*([a-zA-Z0-9_.\[\]]+))?\s*=\s*(.+)$""")
        val annOnlyRegex = Regex("""^\s*([a-zA-Z_]\w*)\s*:\s*([a-zA-Z0-9_.\[\]]+)\s*$""")
        val withAsRegex = Regex("""^\s*(?:async\s+)?with\s+(.+?)\s+as\s+([a-zA-Z_]\w*)\s*:""")
        val forInRegex = Regex("""^\s*(?:async\s+)?for\s+([a-zA-Z_]\w*)\s+in\s+(.+?)\s*:""")
        val exceptAsRegex = Regex("""^\s*except\s+(.+?)\s+as\s+([a-zA-Z_]\w*)\s*:""")

        for (line in lines) {
            withAsRegex.find(line)?.let { wm ->
                val expr = wm.groupValues[1].trim()
                val vName = wm.groupValues[2]
                variables.add(vName)
                val (inferredType, inferredElem) = inferTypeAndElementFromExpr(
                    expr = expr,
                    moduleAliases = moduleAliases,
                    importedSymbols = importedSymbols,
                    varTypes = variableTypes,
                    elemTypes = elementTypes,
                    classes = classes,
                    functionReturnTypes = functionReturnTypes
                )
                if (inferredType != null) variableTypes[vName] = inferredType
                if (inferredElem != null) elementTypes[vName] = inferredElem
            }
            exceptAsRegex.find(line)?.let { em ->
                val excExpr = em.groupValues[1].trim()
                val vName = em.groupValues[2]
                variables.add(vName)
                variableTypes[vName] = if (excExpr in classes) excExpr else "BaseException"
            }
            forInRegex.find(line)?.let { fm ->
                val vName = fm.groupValues[1]
                val iterExpr = fm.groupValues[2].trim()
                variables.add(vName)
                val elemType = inferIterableElementType(
                    iterExpr = iterExpr,
                    moduleAliases = moduleAliases,
                    importedSymbols = importedSymbols,
                    varTypes = variableTypes,
                    elemTypes = elementTypes,
                    classes = classes,
                    functionReturnTypes = functionReturnTypes
                )
                if (elemType != null) variableTypes[vName] = elemType
            }
            val annMatch = annOnlyRegex.find(line)
            if (annMatch != null) {
                val vName = annMatch.groupValues[1]
                variables.add(vName)
                variableTypes[vName] = normalizeTypeName(annMatch.groupValues[2], moduleAliases, importedSymbols)
                continue
            }
            val assignMatch = assignRegex.find(line)
            if (assignMatch != null) {
                val vName = assignMatch.groupValues[1]
                val annType = assignMatch.groupValues[2].trim()
                val rhs = assignMatch.groupValues[3].trim()
                variables.add(vName)
                if (annType.isNotEmpty()) {
                    variableTypes[vName] = normalizeTypeName(annType, moduleAliases, importedSymbols)
                } else {
                    val (inferred, elem) = inferTypeAndElementFromExpr(
                        expr = rhs,
                        moduleAliases = moduleAliases,
                        importedSymbols = importedSymbols,
                        varTypes = variableTypes,
                        elemTypes = elementTypes,
                        classes = classes,
                        functionReturnTypes = functionReturnTypes
                    )
                    if (inferred != null) variableTypes[vName] = inferred
                    if (elem != null) elementTypes[vName] = elem
                }
            }
        }

        return ParsedSourceSymbols(
            moduleAliases = moduleAliases,
            importedSymbols = importedSymbols,
            functions = functions,
            classes = classes,
            variableTypes = variableTypes,
            variables = variables,
            elementTypes = elementTypes,
            functionReturnTypes = functionReturnTypes
        )
    }

    private fun resolveMemberChain(
        receiverChain: String,
        symbols: ParsedSourceSymbols,
        lines: List<String>,
        cursorLine: Int,
        workspaceDir: File?,
        sitePackagesDir: File?
    ): List<CompletionMemberSpec> {
        // 1. `self` or `cls` inside an enclosing class (including inherited members)
        if (receiverChain == "self" || receiverChain == "cls") {
            val enclosing = findEnclosingClassName(lines, cursorLine)
            val clsInfo = enclosing?.let { symbols.classes[it] } ?: return emptyList()
            return classToMemberSpecs(clsInfo, workspaceDir, sitePackagesDir, symbols.classes, "")
        }

        // 2. Direct module alias chain: `math`, `m`, `pygame.draw`, `os.path`, `utils`, `tinylib.mathx`
        if (Regex("""^[a-zA-Z_][a-zA-Z0-9_.]*$""").matches(receiverChain)) {
            val firstPart = receiverChain.substringBefore('.')
            val rest = receiverChain.substringAfter('.', "")
            val resolvedAliasBase = symbols.moduleAliases[firstPart]
            if (resolvedAliasBase != null) {
                val fullModule = if (rest.isEmpty()) resolvedAliasBase else "$resolvedAliasBase.$rest"
                val modMembers = resolveModuleMembers(fullModule, workspaceDir, sitePackagesDir)
                if (modMembers.isNotEmpty()) return modMembers
            }

            // 3. Direct stdlib/module name (`android.`, `math.`, `json.`)
            val directModMembers = resolveModuleMembers(receiverChain, workspaceDir, sitePackagesDir)
            if (directModMembers.isNotEmpty()) return directModMembers

            // 4. Imported class/symbol (e.g. `from PIL import Image` -> `Image.new`, `from utils import Box` -> `Box.`)
            val importedSym = symbols.importedSymbols[receiverChain]
            if (importedSym != null) {
                val qualified = "${importedSym.first}.${importedSym.second}"
                val qMembers = resolveModuleMembers(qualified, workspaceDir, sitePackagesDir)
                if (qMembers.isNotEmpty()) return qMembers
                resolveExternalClassInfo(importedSym.first, importedSym.second, workspaceDir, sitePackagesDir)?.let { res ->
                    return classToMemberSpecs(res.info, workspaceDir, sitePackagesDir, res.fileSymbols.classes, res.moduleContext)
                }
            }

            // 5. Class defined in current file (`User.`)
            symbols.classes[receiverChain]?.let {
                return classToMemberSpecs(it, workspaceDir, sitePackagesDir, symbols.classes, "")
            }

            // 6. Variable with inferred type (`text.`, `items.`, `mapping.`, `conn.`, `u.`, `draw.`, `client.`)
            val varType = symbols.variableTypes[receiverChain]
            if (varType != null) {
                resolveTypeToMembers(varType, symbols, workspaceDir, sitePackagesDir)?.let { return it }
            }
        }

        // 7. Arbitrary expression receiver: literals (`"hi".`, `[1].`, `(42).`), subscripts (`parts[0].`), calls (`s.strip().`, `d.get("k", "").`)
        val (exprType, _) = inferTypeAndElementFromExpr(
            expr = receiverChain,
            moduleAliases = symbols.moduleAliases,
            importedSymbols = symbols.importedSymbols,
            varTypes = symbols.variableTypes,
            elemTypes = symbols.elementTypes,
            classes = symbols.classes,
            functionReturnTypes = symbols.functionReturnTypes
        )
        if (exprType != null) {
            resolveTypeToMembers(exprType, symbols, workspaceDir, sitePackagesDir)?.let { return it }
        }

        return emptyList()
    }

    private fun resolveTypeToMembers(
        typeName: String,
        symbols: ParsedSourceSymbols,
        workspaceDir: File?,
        sitePackagesDir: File?
    ): List<CompletionMemberSpec>? {
        PythonCompletionCatalog.TYPE_MEMBERS[typeName]?.let { return it }
        PythonCompletionCatalog.MODULE_MEMBERS[typeName]?.let { return it }
        symbols.classes[typeName]?.let { return classToMemberSpecs(it, workspaceDir, sitePackagesDir, symbols.classes, "") }
        symbols.functionReturnTypes[typeName]?.let { ret ->
            PythonCompletionCatalog.TYPE_MEMBERS[ret]?.let { return it }
            symbols.classes[ret]?.let { return classToMemberSpecs(it, workspaceDir, sitePackagesDir, symbols.classes, "") }
        }
        if (typeName.contains('.')) {
            val modName = typeName.substringBeforeLast('.')
            val symName = typeName.substringAfterLast('.')
            resolveExternalClassInfo(modName, symName, workspaceDir, sitePackagesDir)?.let { res ->
                return classToMemberSpecs(res.info, workspaceDir, sitePackagesDir, res.fileSymbols.classes, res.moduleContext)
            }
            resolveExternalFunctionReturnClass(modName, symName, workspaceDir, sitePackagesDir)?.let { res ->
                return classToMemberSpecs(res.info, workspaceDir, sitePackagesDir, res.fileSymbols.classes, res.moduleContext)
            }
        }
        return null
    }

    private fun classToMemberSpecs(
        cls: ParsedClassInfo,
        workspaceDir: File? = null,
        sitePackagesDir: File? = null,
        siblingClasses: Map<String, ParsedClassInfo> = emptyMap(),
        moduleContext: String = ""
    ): List<CompletionMemberSpec> {
        val out = mutableListOf<CompletionMemberSpec>()
        cls.fields.forEach { f ->
            out.add(CompletionMemberSpec(f, "${cls.name}.$f", CompletionSuggestionKind.FIELD, "", ""))
        }
        out.addAll(cls.methods.filter { it.name != "__init__" })
        if (cls.bases.isNotEmpty()) {
            cls.bases.split(',').forEach { base ->
                val baseClean = base.trim()
                if (baseClean.isNotEmpty()) {
                    val directSibling = siblingClasses[baseClean]
                    if (directSibling != null) {
                        out.addAll(classToMemberSpecs(directSibling, workspaceDir, sitePackagesDir, siblingClasses, moduleContext).filter { m -> out.none { it.name == m.name } })
                    } else {
                        val baseMod = if (baseClean.contains('.')) baseClean.substringBeforeLast('.') else moduleContext
                        val baseName = baseClean.substringAfterLast('.')
                        val res = resolveExternalClassInfo(baseMod, baseName, workspaceDir, sitePackagesDir)
                        if (res != null) {
                            out.addAll(classToMemberSpecs(res.info, workspaceDir, sitePackagesDir, res.fileSymbols.classes, res.moduleContext).filter { m -> out.none { it.name == m.name } })
                        }
                    }
                }
            }
        }
        return out
    }

    private val runtimeModuleMemberCache = ConcurrentHashMap<String, List<CompletionMemberSpec>>()

    private fun introspectRuntimeModuleMembers(modulePath: String, workspaceDir: File?): List<CompletionMemberSpec> {
        runtimeModuleMemberCache[modulePath]?.let { return it }

        val out = mutableListOf<CompletionMemberSpec>()
        val interp = de.henni9000.runtime.PythonInterpreter(
            workspaceDir = workspaceDir,
            installedPackages = emptySet(),
            onPrint = { _, _ -> }
        )
        val mod = try {
            when {
                modulePath == "numpy" || modulePath.startsWith("numpy.") -> de.henni9000.runtime.PythonNumpyModule.createModule(modulePath, interp)
                else -> de.henni9000.runtime.PythonExtraModules.createModule(modulePath, workspaceDir, interp)
                    ?: de.henni9000.runtime.PythonExtendedStdlib.createModule(modulePath, workspaceDir, interp)
                    ?: de.henni9000.runtime.PythonStdlib.createPackageModule(modulePath)
                    ?: de.henni9000.runtime.PythonStdlib.createStdlibModule(modulePath, workspaceDir, interp)
            }
        } catch (_: Throwable) {
            null
        }
        if (mod == null) {
            runtimeModuleMemberCache[modulePath] = emptyList()
            return emptyList()
        }

        mod.members.forEach { (name, value) ->
            if (name.startsWith("__") && name.endsWith("__") && name != "__init__") return@forEach
            val kind = when (value) {
                is de.henni9000.runtime.PyFunction -> CompletionSuggestionKind.FUNCTION
                is de.henni9000.runtime.PyBuiltin -> CompletionSuggestionKind.FUNCTION
                is de.henni9000.runtime.PyClass, is de.henni9000.runtime.PyBuiltinType -> CompletionSuggestionKind.CLASS
                is de.henni9000.runtime.PyModule -> CompletionSuggestionKind.MODULE
                else -> CompletionSuggestionKind.FIELD
            }
            val sig = when (value) {
                is de.henni9000.runtime.PyFunction -> "def $name(${value.params.joinToString(", ")})"
                is de.henni9000.runtime.PyClass -> "class $name"
                is de.henni9000.runtime.PyModule -> "$name module"
                else -> "$modulePath.$name"
            }
            val suffix = if (kind == CompletionSuggestionKind.FUNCTION || kind == CompletionSuggestionKind.CLASS) "()" else ""
            out.add(CompletionMemberSpec(name, sig, kind, "", suffix))
        }
        val immutable = out.toList()
        runtimeModuleMemberCache[modulePath] = immutable
        return immutable
    }

    fun resolveModuleMembers(
        modulePath: String,
        workspaceDir: File?,
        sitePackagesDir: File?,
        visited: MutableSet<String> = mutableSetOf()
    ): List<CompletionMemberSpec> {
        if (!visited.add(modulePath)) return emptyList()
        val out = mutableListOf<CompletionMemberSpec>()
        PythonCompletionCatalog.MODULE_MEMBERS[modulePath]?.let { out.addAll(it) }

        val runtimeMembers = introspectRuntimeModuleMembers(modulePath, workspaceDir)
        if (runtimeMembers.isNotEmpty()) {
            out.addAll(runtimeMembers)
        }

        // Check workspaceDir and sitePackagesDir for `.py` / `.pyi` files and subpackages
        for (root in listOfNotNull(workspaceDir, sitePackagesDir)) {
            val relPath = modulePath.replace('.', '/')
            val pyiFile = File(root, "$relPath.pyi")
            val pyFile = File(root, "$relPath.py")
            val pkgDir = File(root, relPath)
            val initPyiFile = File(pkgDir, "__init__.pyi")
            val initFile = File(pkgDir, "__init__.py")
            val fileToInspect = when {
                pyiFile.isFile -> pyiFile
                pyFile.isFile -> pyFile
                initPyiFile.isFile -> initPyiFile
                initFile.isFile -> initFile
                else -> null
            }
            if (fileToInspect != null) {
                val syms = getOrParseFileSymbols(fileToInspect)
                if (syms != null) {
                    out.addAll(syms.functions)
                    syms.classes.values.forEach { cls ->
                        out.add(
                            CompletionMemberSpec(
                                name = cls.name,
                                signature = "class ${cls.name}(${cls.bases})",
                                kind = CompletionSuggestionKind.CLASS,
                                docSummary = cls.docstring ?: "",
                                insertSuffix = "()"
                            )
                        )
                    }
                    syms.variables.forEach { v ->
                        out.add(CompletionMemberSpec(v, "$modulePath.$v", CompletionSuggestionKind.FIELD, "", ""))
                    }
                    syms.importedSymbols.forEach { (alias, pair) ->
                        val importedMod = if (pair.first.startsWith(".")) {
                            val dots = pair.first.takeWhile { it == '.' }.length
                            val segs = modulePath.split('.').dropLast((dots - 1).coerceAtLeast(0))
                            val tail = pair.first.dropWhile { it == '.' }
                            (segs + if (tail.isNotEmpty()) listOf(tail) else emptyList()).filter { it.isNotEmpty() }.joinToString(".")
                        } else pair.first
                        if (alias == "*") {
                            out.addAll(resolveModuleMembers(importedMod, workspaceDir, sitePackagesDir, visited))
                        } else {
                            out.add(CompletionMemberSpec(alias, "from $importedMod import ${pair.second}", CompletionSuggestionKind.VARIABLE, "", ""))
                        }
                    }
                }
            }
            if (pkgDir.isDirectory) {
                pkgDir.listFiles()?.forEach { child ->
                    if (child.name == "__pycache__" || child.name.startsWith(".")) return@forEach
                    if (child.isFile && (child.extension == "py" || child.extension == "pyi") && !child.name.startsWith("__init__")) {
                        out.add(CompletionMemberSpec(child.nameWithoutExtension, "$modulePath submodule", CompletionSuggestionKind.MODULE, "", ""))
                    } else if (child.isDirectory && (File(child, "__init__.py").isFile || File(child, "__init__.pyi").isFile)) {
                        out.add(CompletionMemberSpec(child.name, "$modulePath subpackage", CompletionSuggestionKind.MODULE, "", ""))
                    }
                }
            }
        }
        return out.distinctBy { it.name }
    }

    private fun resolveExternalClassInfo(
        modulePath: String,
        className: String,
        workspaceDir: File?,
        sitePackagesDir: File?,
        visited: MutableSet<String> = mutableSetOf()
    ): ResolvedClass? {
        val key = "$modulePath:$className"
        if (!visited.add(key)) return null
        for (root in listOfNotNull(workspaceDir, sitePackagesDir)) {
            val rel = modulePath.replace('.', '/')
            val candidate = File(root, "$rel.pyi").takeIf { it.isFile }
                ?: File(root, "$rel.py").takeIf { it.isFile }
                ?: File(root, "$rel/__init__.pyi").takeIf { it.isFile }
                ?: File(root, "$rel/__init__.py").takeIf { it.isFile }
            if (candidate != null) {
                val parsed = getOrParseFileSymbols(candidate)
                if (parsed != null) {
                    val direct = parsed.classes[className]
                    if (direct != null) {
                        return ResolvedClass(direct, modulePath, parsed)
                    }
                    val imported = parsed.importedSymbols[className]
                    if (imported != null) {
                        val dots = imported.first.takeWhile { it == '.' }.length
                        val segs = modulePath.split('.').dropLast((dots - 1).coerceAtLeast(0))
                        val tail = imported.first.dropWhile { it == '.' }
                        val importedMod = (segs + if (tail.isNotEmpty()) listOf(tail) else emptyList()).filter { it.isNotEmpty() }.joinToString(".")
                        resolveExternalClassInfo(importedMod, imported.second, workspaceDir, sitePackagesDir, visited)?.let { return it }
                    }
                }
            }
        }
        return null
    }

    private fun resolveExternalFunctionReturnClass(
        modulePath: String,
        functionName: String,
        workspaceDir: File?,
        sitePackagesDir: File?
    ): ResolvedClass? {
        for (root in listOfNotNull(workspaceDir, sitePackagesDir)) {
            val rel = modulePath.replace('.', '/')
            val candidate = File(root, "$rel.pyi").takeIf { it.isFile }
                ?: File(root, "$rel.py").takeIf { it.isFile }
                ?: File(root, "$rel/__init__.pyi").takeIf { it.isFile }
                ?: File(root, "$rel/__init__.py").takeIf { it.isFile }
            if (candidate != null) {
                val parsed = getOrParseFileSymbols(candidate) ?: continue
                val fnSig = parsed.functions.firstOrNull { it.name == functionName }?.signature ?: continue
                val retType = fnSig.substringAfter("->", "").trim().substringBefore('[').trim()
                if (retType.isNotEmpty()) {
                    parsed.classes[retType]?.let { return ResolvedClass(it, modulePath, parsed) }
                    val imported = parsed.importedSymbols[retType]
                    if (imported != null) {
                        resolveExternalClassInfo(imported.first, imported.second, workspaceDir, sitePackagesDir)?.let { return it }
                    }
                }
            }
        }
        return null
    }

    private fun listWorkspaceModules(workspaceDir: File?): List<String> {
        if (workspaceDir == null || !workspaceDir.isDirectory) return emptyList()
        val out = mutableListOf<String>()
        workspaceDir.listFiles()?.forEach { f ->
            if (f.name.startsWith(".") || f.name == "__pycache__" || f.name == ".venv") return@forEach
            if (f.isFile && f.extension == "py") {
                out.add(f.nameWithoutExtension)
            } else if (f.isDirectory && File(f, "__init__.py").isFile) {
                out.add(f.name)
            }
        }
        return out
    }

    private fun listSitePackagesModules(sitePackagesDir: File?): List<String> {
        if (sitePackagesDir == null || !sitePackagesDir.isDirectory) return emptyList()
        val out = linkedSetOf<String>()
        out.addAll(de.henni9000.runtime.ImportResolver.scanSitePackagesTopLevelModules(sitePackagesDir))
        sitePackagesDir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".dist-info") || f.name == "__pycache__" || f.name.startsWith(".")) return@forEach
            if (f.isFile && f.extension == "py") {
                out.add(f.nameWithoutExtension)
            } else if (f.isDirectory) {
                out.add(f.name)
            }
        }
        return out.toList()
    }

    private fun extractDotCompletionContext(beforeCursor: String): Pair<String, String>? {
        if (isInsideCommentOrUnclosedString(beforeCursor)) return null
        var idx = beforeCursor.length - 1
        while (idx >= 0 && (beforeCursor[idx].isLetterOrDigit() || beforeCursor[idx] == '_')) {
            idx--
        }
        if (idx < 1 || beforeCursor[idx] != '.') return null
        val memberPrefix = beforeCursor.substring(idx + 1)
        var pos = idx - 1
        if (pos < 0) return null

        // Do not trigger dot completion on bare numeric literals like `3.` or `1.5`
        if (beforeCursor[pos].isDigit()) {
            var k = pos
            while (k >= 0 && (beforeCursor[k].isDigit() || beforeCursor[k] == '_')) k--
            if (k < 0 || (!beforeCursor[k].isLetter() && beforeCursor[k] != ')' && beforeCursor[k] != ']')) {
                return null
            }
        }

        while (pos >= 0) {
            val ch = beforeCursor[pos]
            when {
                ch == ')' || ch == ']' || ch == '}' -> {
                    val openCh = when (ch) {
                        ')' -> '('
                        ']' -> '['
                        else -> '{'
                    }
                    val openPos = findMatchingOpenBackward(beforeCursor, pos, openCh, ch) ?: break
                    pos = openPos - 1
                }
                ch == '"' || ch == '\'' -> {
                    val quoteStart = findOpeningQuoteBackward(beforeCursor, pos, ch) ?: break
                    pos = quoteStart - 1
                    // Include string literal prefix (`b`, `r`, `f`, `u`, `rb`, `br`, `rf`, `fr`)
                    while (pos >= 0 && beforeCursor[pos].lowercaseChar() in charArrayOf('b', 'r', 'f', 'u')) {
                        val beforePref = pos - 1
                        if (beforePref >= 0 && (beforeCursor[beforePref].isLetterOrDigit() || beforeCursor[beforePref] == '_')) {
                            // If preceded by non-prefix identifier char, stop walking prefix if >2 chars
                            if (pos < quoteStart - 2) break
                        }
                        pos--
                    }
                    break
                }
                ch.isLetterOrDigit() || ch == '_' -> {
                    while (pos >= 0 && (beforeCursor[pos].isLetterOrDigit() || beforeCursor[pos] == '_')) {
                        pos--
                    }
                    if (pos >= 0 && beforeCursor[pos] == '.') {
                        pos--
                    } else {
                        break
                    }
                }
                ch == '.' -> pos--
                else -> break
            }
        }

        val receiverExpr = beforeCursor.substring(pos + 1, idx).trim()
        if (receiverExpr.isEmpty()) return null
        return receiverExpr to memberPrefix
    }

    private fun isInsideCommentOrUnclosedString(text: String): Boolean {
        var inQuote: Char? = null
        var escaped = false
        for (ch in text) {
            if (inQuote != null) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == inQuote) {
                    inQuote = null
                }
            } else {
                if (ch == '#') return true
                if (ch == '"' || ch == '\'') inQuote = ch
            }
        }
        return inQuote != null
    }

    private fun findMatchingOpenBackward(text: String, closePos: Int, openCh: Char, closeCh: Char): Int? {
        var depth = 0
        var i = closePos
        var inQuote: Char? = null
        while (i >= 0) {
            val ch = text[i]
            if (inQuote != null) {
                if (ch == inQuote && !isEscapedBack(text, i)) {
                    inQuote = null
                }
            } else {
                if (ch == '"' || ch == '\'') {
                    inQuote = ch
                } else if (ch == closeCh) {
                    depth++
                } else if (ch == openCh) {
                    depth--
                    if (depth == 0) return i
                }
            }
            i--
        }
        return null
    }

    private fun findOpeningQuoteBackward(text: String, closePos: Int, quoteCh: Char): Int? {
        var i = closePos - 1
        while (i >= 0) {
            if (text[i] == quoteCh && !isEscapedBack(text, i)) {
                return i
            }
            i--
        }
        return null
    }

    private fun isEscapedBack(text: String, idx: Int): Boolean {
        var slashes = 0
        var k = idx - 1
        while (k >= 0 && text[k] == '\\') {
            slashes++
            k--
        }
        return slashes % 2 == 1
    }

    private fun inferIterableElementType(
        iterExpr: String,
        moduleAliases: Map<String, String>,
        importedSymbols: Map<String, Pair<String, String>>,
        varTypes: Map<String, String>,
        elemTypes: Map<String, String>,
        classes: Map<String, ParsedClassInfo>,
        functionReturnTypes: Map<String, String>
    ): String? {
        val t = iterExpr.trim()
        elemTypes[t]?.let { return it }
        if (t.startsWith("range(")) return "int"
        val (containerType, elemType) = inferTypeAndElementFromExpr(
            expr = t,
            moduleAliases = moduleAliases,
            importedSymbols = importedSymbols,
            varTypes = varTypes,
            elemTypes = elemTypes,
            classes = classes,
            functionReturnTypes = functionReturnTypes
        )
        if (elemType != null) return elemType
        return when (containerType) {
            "str", "io.TextIOWrapper" -> "str"
            "bytes", "bytearray" -> "int"
            else -> null
        }
    }

    private fun inferTypeAndElementFromExpr(
        expr: String,
        moduleAliases: Map<String, String>,
        importedSymbols: Map<String, Pair<String, String>>,
        varTypes: Map<String, String>,
        elemTypes: Map<String, String>,
        classes: Map<String, ParsedClassInfo>,
        functionReturnTypes: Map<String, String>
    ): Pair<String?, String?> {
        val t = expr.trim()
        if (t.isEmpty()) return null to null

        // Direct identifier lookup
        if (Regex("""^[a-zA-Z_]\w*$""").matches(t)) {
            if (t == "True" || t == "False") return "bool" to null
            varTypes[t]?.let { vt -> return vt to elemTypes[t] }
            return null to null
        }

        // Bytes literals: b"...", b'...', rb"...", br"..."
        if (Regex("""^(?:rb|br|b)["']""").containsMatchIn(t.lowercase())) {
            return "bytes" to null
        }
        // String literals: "...", '...', f"...", r"...", u"...", rf"...", fr"..."
        if (Regex("""^(?:rf|fr|f|r|u)?["']""").containsMatchIn(t.lowercase())) {
            return "str" to null
        }

        // Numeric literals
        if (Regex("""^[+-]?(?:\d+(?:_\d+)*|0[xXbBoO][0-9a-fA-F_]+)$""").matches(t)) return "int" to null
        if (Regex("""^[+-]?(?:\d+\.\d*|\.\d+)(?:[eE][+-]?\d+)?$""").matches(t)) return "float" to null
        if (Regex("""^[+-]?(?:\d+(?:\.\d*)?|\.\d+)?[jJ]$""").matches(t)) return "complex" to null

        // Parenthesized expr or tuple literal
        if (t.startsWith("(") && t.endsWith(")") && findMatchingOpenBackward(t, t.length - 1, '(', ')') == 0) {
            val inner = t.substring(1, t.length - 1).trim()
            if (inner.isEmpty()) return "tuple" to null
            val topParts = splitTopLevelArgs(inner)
            if (topParts.size > 1 || inner.endsWith(",")) {
                val elem = inferTypeAndElementFromExpr(topParts.first(), moduleAliases, importedSymbols, varTypes, elemTypes, classes, functionReturnTypes).first
                return "tuple" to elem
            }
            return inferTypeAndElementFromExpr(inner, moduleAliases, importedSymbols, varTypes, elemTypes, classes, functionReturnTypes)
        }

        // List literal `[...]`
        if (t.startsWith("[") && t.endsWith("]") && findMatchingOpenBackward(t, t.length - 1, '[', ']') == 0) {
            val inner = t.substring(1, t.length - 1).trim()
            val elem = if (inner.isNotEmpty()) {
                val firstItem = splitTopLevelArgs(inner).firstOrNull().orEmpty()
                inferTypeAndElementFromExpr(firstItem, moduleAliases, importedSymbols, varTypes, elemTypes, classes, functionReturnTypes).first
            } else null
            return "list" to elem
        }

        // Dict or Set literal `{...}`
        if (t.startsWith("{") && t.endsWith("}") && findMatchingOpenBackward(t, t.length - 1, '{', '}') == 0) {
            val inner = t.substring(1, t.length - 1).trim()
            if (inner.isEmpty()) return "dict" to null
            val firstEntry = splitTopLevelArgs(inner).firstOrNull().orEmpty()
            val colonIdx = findTopLevelChar(firstEntry, ':')
            return if (colonIdx >= 0) {
                val valExpr = firstEntry.substring(colonIdx + 1).trim()
                val valType = inferTypeAndElementFromExpr(valExpr, moduleAliases, importedSymbols, varTypes, elemTypes, classes, functionReturnTypes).first
                "dict" to valType
            } else {
                val elem = inferTypeAndElementFromExpr(firstEntry, moduleAliases, importedSymbols, varTypes, elemTypes, classes, functionReturnTypes).first
                "set" to elem
            }
        }

        // Subscript expression `base[index]`
        if (t.endsWith("]")) {
            val openIdx = findMatchingOpenBackward(t, t.length - 1, '[', ']')
            if (openIdx != null && openIdx > 0) {
                val baseExpr = t.substring(0, openIdx).trim()
                val indexExpr = t.substring(openIdx + 1, t.length - 1).trim()
                val (baseType, baseElem) = inferTypeAndElementFromExpr(
                    baseExpr, moduleAliases, importedSymbols, varTypes, elemTypes, classes, functionReturnTypes
                )
                val isSlice = findTopLevelChar(indexExpr, ':') >= 0
                if (isSlice) return baseType to baseElem
                if (baseElem != null) return baseElem to null
                return when (baseType) {
                    "str" -> "str" to null
                    "bytes", "bytearray" -> "int" to null
                    "numpy.ndarray" -> "numpy.ndarray" to null
                    else -> null to null
                }
            }
        }

        // Known full-expression constructors / stdlib factories
        when {
            t.startsWith("list(") -> return "list" to null
            t.startsWith("dict(") -> return "dict" to null
            t.startsWith("set(") -> return "set" to null
            t.startsWith("frozenset(") -> return "frozenset" to null
            t.startsWith("tuple(") -> return "tuple" to null
            t.startsWith("str(") -> return "str" to null
            t.startsWith("bytes(") -> return "bytes" to null
            t.startsWith("bytearray(") -> return "bytearray" to null
            t.startsWith("int(") -> return "int" to null
            t.startsWith("float(") -> return "float" to null
            t.startsWith("complex(") -> return "complex" to null
            t.startsWith("bool(") -> return "bool" to null
            t.startsWith("range(") -> return "range" to "int"
            t.startsWith("slice(") -> return "slice" to null
            t.startsWith("Counter(") || t.startsWith("collections.Counter(") -> return "collections.Counter" to null
            t.startsWith("deque(") || t.startsWith("collections.deque(") -> return "collections.deque" to null
            t.startsWith("StringIO(") || t.startsWith("io.StringIO(") -> return "io.StringIO" to null
            t.startsWith("Path(") || t.startsWith("pathlib.Path(") -> return "pathlib.Path" to null
            t.startsWith("sqlite3.connect(") -> return "sqlite3.Connection" to null
            t.startsWith("pygame.display.set_mode(") || t.startsWith("pygame.Surface(") -> return "pygame.Surface" to null
            t.startsWith("pygame.math.Vector2(") || t.startsWith("Vector2(") -> return "pygame.math.Vector2" to null
            Regex("""^(?:np|numpy)\.(?:array|asarray|zeros|ones|full|empty|arange|linspace|eye|reshape|transpose)\s*\(""").containsMatchIn(t) ->
                return "numpy.ndarray" to null
            t.startsWith("Image.new(") || t.startsWith("Image.open(") || t.startsWith("PIL.Image.new(") -> return "PIL.Image.Image" to null
            t.startsWith("ImageDraw.Draw(") || t.startsWith("PIL.ImageDraw.Draw(") -> return "PIL.ImageDraw.ImageDraw" to null
            t.startsWith("requests.get(") || t.startsWith("requests.post(") || t.startsWith("requests.put(") || t.startsWith("requests.delete(") -> return "requests.Response" to null
            t.startsWith("re.compile(") -> return "re.Pattern" to null
            t.startsWith("open(") -> return "io.TextIOWrapper" to null
            t.startsWith("datetime.now(") || t.startsWith("datetime.utcnow(") -> return "datetime.datetime" to null
            t.startsWith("json.loads(") -> return "dict" to null
            t.startsWith("json.dumps(") -> return "str" to null
            t.startsWith("os.listdir(") -> return "list" to "str"
        }

        // Method or function call `expr(args)`
        if (t.endsWith(")")) {
            val openIdx = findMatchingOpenBackward(t, t.length - 1, '(', ')')
            if (openIdx != null && openIdx > 0) {
                val callableExpr = t.substring(0, openIdx).trim()
                val argsStr = t.substring(openIdx + 1, t.length - 1).trim()
                val lastDot = findTopLevelDot(callableExpr)
                if (lastDot > 0) {
                    val recvExpr = callableExpr.substring(0, lastDot).trim()
                    val methodName = callableExpr.substring(lastDot + 1).trim()
                    val (recvType, recvElem) = inferTypeAndElementFromExpr(
                        recvExpr, moduleAliases, importedSymbols, varTypes, elemTypes, classes, functionReturnTypes
                    )
                    if (recvType != null) {
                        resolveMethodCallReturnType(
                            recvType = recvType,
                            recvElem = recvElem,
                            methodName = methodName,
                            argsStr = argsStr,
                            moduleAliases = moduleAliases,
                            importedSymbols = importedSymbols,
                            varTypes = varTypes,
                            elemTypes = elemTypes,
                            classes = classes,
                            functionReturnTypes = functionReturnTypes
                        )?.let { return it }
                    }
                    // Module-qualified constructor/factory like `sqlite3.connect(...)` or `mymod.Engine()`
                    val normalizedQualified = normalizeTypeName(callableExpr, moduleAliases, importedSymbols)
                    if (normalizedQualified in classes || normalizedQualified in PythonCompletionCatalog.TYPE_MEMBERS || normalizedQualified.contains('.')) {
                        return normalizedQualified to null
                    }
                } else {
                    functionReturnTypes[callableExpr]?.let { return it to null }
                    if (callableExpr in classes) return callableExpr to null
                    val normalized = normalizeTypeName(callableExpr, moduleAliases, importedSymbols)
                    if (normalized in classes || normalized in PythonCompletionCatalog.TYPE_MEMBERS || normalized.contains('.')) {
                        return normalized to null
                    }
                }
            }
        }

        // Dotted attribute access without parens (`p.parent`, `resp.text`, `self.field`)
        val attrDot = findTopLevelDot(t)
        if (attrDot > 0) {
            val recvExpr = t.substring(0, attrDot).trim()
            val attrName = t.substring(attrDot + 1).trim()
            val (recvType, _) = inferTypeAndElementFromExpr(
                recvExpr, moduleAliases, importedSymbols, varTypes, elemTypes, classes, functionReturnTypes
            )
            when (recvType) {
                "pathlib.Path" -> when (attrName) {
                    "parent" -> return "pathlib.Path" to null
                    "name", "stem", "suffix" -> return "str" to null
                }
                "requests.Response" -> when (attrName) {
                    "text", "url" -> return "str" to null
                    "content" -> return "bytes" to null
                    "headers" -> return "dict" to "str"
                    "status_code" -> return "int" to null
                    "ok" -> return "bool" to null
                }
                "numpy.ndarray" -> if (attrName == "T") return "numpy.ndarray" to null
            }
        }

        return null to null
    }

    private fun resolveMethodCallReturnType(
        recvType: String,
        recvElem: String?,
        methodName: String,
        argsStr: String,
        moduleAliases: Map<String, String>,
        importedSymbols: Map<String, Pair<String, String>>,
        varTypes: Map<String, String>,
        elemTypes: Map<String, String>,
        classes: Map<String, ParsedClassInfo>,
        functionReturnTypes: Map<String, String>
    ): Pair<String?, String?>? {
        return when (recvType) {
            "str" -> when (methodName) {
                "split", "rsplit", "splitlines" -> "list" to "str"
                "partition", "rpartition" -> "tuple" to "str"
                "encode" -> "bytes" to null
                "strip", "lstrip", "rstrip", "lower", "upper", "title", "capitalize",
                "casefold", "swapcase", "replace", "format", "format_map", "join",
                "center", "ljust", "rjust", "zfill", "removeprefix", "removesuffix",
                "translate", "expandtabs" -> "str" to null
                "startswith", "endswith", "isalnum", "isalpha", "isascii", "isdecimal",
                "isdigit", "isidentifier", "islower", "isnumeric", "isprintable",
                "isspace", "istitle", "isupper" -> "bool" to null
                "find", "rfind", "index", "rindex", "count" -> "int" to null
                else -> null
            }
            "bytes", "bytearray" -> when (methodName) {
                "decode", "hex" -> "str" to null
                "split", "rsplit", "splitlines" -> "list" to recvType
                "partition", "rpartition" -> "tuple" to recvType
                "strip", "lstrip", "rstrip", "lower", "upper", "title", "capitalize",
                "swapcase", "replace", "join", "center", "ljust", "rjust", "zfill",
                "removeprefix", "removesuffix", "translate", "expandtabs", "copy", "fromhex" -> recvType to null
                "startswith", "endswith", "isalnum", "isalpha", "isascii", "isdigit",
                "islower", "isspace", "istitle", "isupper" -> "bool" to null
                "find", "rfind", "index", "rindex", "count" -> "int" to null
                else -> null
            }
            "dict" -> when (methodName) {
                "get", "pop", "setdefault" -> {
                    val args = splitTopLevelArgs(argsStr)
                    if (args.size >= 2) {
                        val defaultType = inferTypeAndElementFromExpr(
                            args[1], moduleAliases, importedSymbols, varTypes, elemTypes, classes, functionReturnTypes
                        )
                        if (defaultType.first != null) defaultType else (recvElem to null)
                    } else {
                        recvElem to null
                    }
                }
                "copy" -> "dict" to recvElem
                else -> null
            }
            "list" -> when (methodName) {
                "copy" -> "list" to recvElem
                "pop" -> recvElem to null
                "index", "count" -> "int" to null
                else -> null
            }
            "set", "frozenset" -> when (methodName) {
                "copy", "union", "intersection", "difference", "symmetric_difference" -> recvType to recvElem
                else -> null
            }
            "sqlite3.Connection" -> if (methodName == "cursor") "sqlite3.Cursor" to null else null
            "requests.Response" -> if (methodName == "json") "dict" to null else null
            "PIL.Image.Image" -> if (methodName in setOf("resize", "crop", "rotate", "convert", "copy")) "PIL.Image.Image" to null else null
            "pygame.Surface" -> if (methodName == "convert_alpha") "pygame.Surface" to null else null
            "pygame.math.Vector2" -> if (methodName in setOf("clamp_magnitude", "normalize")) "pygame.math.Vector2" to null else null
            else -> {
                val clsMethod = classes[recvType]?.methods?.firstOrNull { it.name == methodName }
                val ret = clsMethod?.signature?.substringAfter("->", "")?.trim()?.substringBefore('[')?.trim()
                if (!ret.isNullOrEmpty()) {
                    normalizeTypeName(ret, moduleAliases, importedSymbols) to null
                } else null
            }
        }
    }

    private fun splitTopLevelArgs(text: String): List<String> {
        val out = mutableListOf<String>()
        if (text.isBlank()) return out
        var paren = 0
        var bracket = 0
        var brace = 0
        var inQuote: Char? = null
        var escaped = false
        var start = 0
        for (i in text.indices) {
            val ch = text[i]
            if (inQuote != null) {
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == inQuote) inQuote = null
                continue
            }
            when (ch) {
                '"', '\'' -> inQuote = ch
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                '[' -> bracket++
                ']' -> if (bracket > 0) bracket--
                '{' -> brace++
                '}' -> if (brace > 0) brace--
                ',' -> if (paren == 0 && bracket == 0 && brace == 0) {
                    out.add(text.substring(start, i).trim())
                    start = i + 1
                }
            }
        }
        out.add(text.substring(start).trim())
        return out.filter { it.isNotEmpty() }
    }

    private fun findTopLevelChar(text: String, target: Char): Int {
        var paren = 0
        var bracket = 0
        var brace = 0
        var inQuote: Char? = null
        var escaped = false
        for (i in text.indices) {
            val ch = text[i]
            if (inQuote != null) {
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == inQuote) inQuote = null
                continue
            }
            when (ch) {
                '"', '\'' -> inQuote = ch
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                '[' -> bracket++
                ']' -> if (bracket > 0) bracket--
                '{' -> brace++
                '}' -> if (brace > 0) brace--
                else -> if (ch == target && paren == 0 && bracket == 0 && brace == 0) return i
            }
        }
        return -1
    }

    private fun findTopLevelDot(text: String): Int {
        var paren = 0
        var bracket = 0
        var brace = 0
        var inQuote: Char? = null
        for (i in text.length - 1 downTo 0) {
            val ch = text[i]
            if (inQuote != null) {
                if (ch == inQuote && !isEscapedBack(text, i)) inQuote = null
                continue
            }
            when (ch) {
                '"', '\'' -> inQuote = ch
                ')' -> paren++
                '(' -> if (paren > 0) paren--
                ']' -> bracket++
                '[' -> if (bracket > 0) bracket--
                '}' -> brace++
                '{' -> if (brace > 0) brace--
                '.' -> if (paren == 0 && bracket == 0 && brace == 0) return i
            }
        }
        return -1
    }

    private fun normalizeTypeName(
        raw: String,
        moduleAliases: Map<String, String>,
        importedSymbols: Map<String, Pair<String, String>>
    ): String {
        val base = raw.substringBefore('[').trim()
        if (base == "Path") return "pathlib.Path"
        if (base == "StringIO") return "io.StringIO"
        if (base == "Counter") return "collections.Counter"
        if (base == "deque") return "collections.deque"
        val head = base.substringBefore('.')
        val tail = base.substringAfter('.', "")
        val mod = moduleAliases[head]
        if (mod != null) {
            return if (tail.isEmpty()) mod else "$mod.$tail"
        }
        importedSymbols[base]?.let { (m, sym) -> return "$m.$sym" }
        return base
    }

    private fun findEnclosingClassName(lines: List<String>, cursorLine: Int): String? {
        if (lines.isEmpty()) return null
        val cur = cursorLine.coerceIn(0, lines.lastIndex)
        val curIndent = lines[cur].takeWhile { it == ' ' }.length
        val classRegex = Regex("""^(\s*)class\s+([a-zA-Z_]\w*)""")
        for (i in cur downTo 0) {
            val m = classRegex.find(lines[i]) ?: continue
            val cIndent = m.groupValues[1].length
            if (cIndent < curIndent || i == cur) {
                return m.groupValues[2]
            }
        }
        return null
    }

    private fun extractDocstringAfter(lines: List<String>, headerIdx: Int): String? {
        val next = lines.getOrNull(headerIdx + 1)?.trim() ?: return null
        if (next.startsWith("\"\"\"") || next.startsWith("'''")) {
            val delim = next.take(3)
            val rest = next.drop(3)
            val endSame = rest.indexOf(delim)
            if (endSame != -1) return rest.substring(0, endSame).trim()
            return rest.trim()
        }
        return null
    }

    private fun findWordStart(line: String, col: Int): Int {
        var idx = col
        while (idx > 0 && (line[idx - 1].isLetterOrDigit() || line[idx - 1] == '_')) {
            idx--
        }
        return idx
    }

    fun parseDocumentSymbols(sourceText: String): List<de.henni9000.model.DocumentSymbol> {
        val symbols = parseSourceSymbols(sourceText)
        val out = mutableListOf<de.henni9000.model.DocumentSymbol>()
        val lines = sourceText.replace("\r\n", "\n").split('\n')

        // Classes & their methods (flattened in order for SymbolOutlineDialog & breadcrumbs)
        symbols.classes.values.forEach { cls ->
            val methodSymbols = cls.methods.map { m ->
                val methodLineIdx = (cls.startLine until lines.size).firstOrNull { idx ->
                    val trimmed = lines[idx].trimStart()
                    trimmed.startsWith("def ${m.name}(") || trimmed.startsWith("async def ${m.name}(")
                } ?: cls.startLine
                de.henni9000.model.DocumentSymbol(
                    name = m.name,
                    kind = de.henni9000.model.SymbolKind.METHOD,
                    line = methodLineIdx + 1,
                    column = 5,
                    signature = m.signature
                )
            }
            out.add(
                de.henni9000.model.DocumentSymbol(
                    name = cls.name,
                    kind = de.henni9000.model.SymbolKind.CLASS,
                    line = cls.startLine + 1,
                    column = 1,
                    signature = "class ${cls.name}(${cls.bases})",
                    children = methodSymbols
                )
            )
            out.addAll(methodSymbols)
        }

        // Top-level Functions
        symbols.functions.forEach { fn ->
            val lineIdx = lines.indexOfFirst {
                val t = it.trimStart()
                t.startsWith("def ${fn.name}(") || t.startsWith("async def ${fn.name}(")
            }
            out.add(
                de.henni9000.model.DocumentSymbol(
                    name = fn.name,
                    kind = de.henni9000.model.SymbolKind.FUNCTION,
                    line = if (lineIdx >= 0) lineIdx + 1 else 1,
                    column = 1,
                    signature = fn.signature
                )
            )
        }
        return out.sortedBy { it.line }
    }
}
