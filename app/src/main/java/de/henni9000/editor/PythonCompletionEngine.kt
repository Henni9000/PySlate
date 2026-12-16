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
    val variables: Set<String>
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

        // Mode C: `<receiverChain>.<memberPrefix>` (works immediately after `.`!)
        val memberMatch = Regex("""([a-zA-Z_][a-zA-Z0-9_.]*)\.([a-zA-Z0-9_]*)$""").find(beforeCursor)
        if (memberMatch != null) {
            val receiverChain = memberMatch.groupValues[1]
            val memberPrefix = memberMatch.groupValues[2]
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

        // Variable assignments & type inference
        val assignRegex = Regex("""^\s*([a-zA-Z_]\w*)(?:\s*:\s*([a-zA-Z0-9_.\[\]]+))?\s*=\s*(.+)$""")
        val annOnlyRegex = Regex("""^\s*([a-zA-Z_]\w*)\s*:\s*([a-zA-Z0-9_.\[\]]+)\s*$""")
        for (line in lines) {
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
                    inferTypeFromRhs(rhs, moduleAliases, importedSymbols, variableTypes, classes)?.let { inferred ->
                        variableTypes[vName] = inferred
                    }
                }
            }
        }

        return ParsedSourceSymbols(
            moduleAliases = moduleAliases,
            importedSymbols = importedSymbols,
            functions = functions,
            classes = classes,
            variableTypes = variableTypes,
            variables = variables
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
        // 1. `self` or `cls` inside an enclosing class
        if (receiverChain == "self" || receiverChain == "cls") {
            val enclosing = findEnclosingClassName(lines, cursorLine)
            val clsInfo = enclosing?.let { symbols.classes[it] } ?: return emptyList()
            val out = mutableListOf<CompletionMemberSpec>()
            clsInfo.fields.forEach { f ->
                out.add(CompletionMemberSpec(f, "${clsInfo.name}.$f field", CompletionSuggestionKind.FIELD, "", ""))
            }
            out.addAll(clsInfo.methods.filter { it.name != "__init__" })
            return out
        }

        // 2. Direct module alias chain: `math`, `m`, `pygame.draw`, `os.path`, `utils`, `tinylib.mathx`
        val firstPart = receiverChain.substringBefore('.')
        val rest = receiverChain.substringAfter('.', "")
        val resolvedAliasBase = symbols.moduleAliases[firstPart]
        if (resolvedAliasBase != null) {
            val fullModule = if (rest.isEmpty()) resolvedAliasBase else "$resolvedAliasBase.$rest"
            val modMembers = resolveModuleMembers(fullModule, workspaceDir, sitePackagesDir)
            if (modMembers.isNotEmpty()) return modMembers
        }

        // 3. Direct stdlib/module name even if user hasn't added import yet (`android.`, `math.`, `json.`)
        val directModMembers = resolveModuleMembers(receiverChain, workspaceDir, sitePackagesDir)
        if (directModMembers.isNotEmpty()) return directModMembers

        // 4. Imported class/symbol (e.g. `from PIL import Image` -> `Image.new`, `from utils import Box` -> `Box.`)
        val importedSym = symbols.importedSymbols[receiverChain]
        if (importedSym != null) {
            val qualified = "${importedSym.first}.${importedSym.second}"
            val qMembers = resolveModuleMembers(qualified, workspaceDir, sitePackagesDir)
            if (qMembers.isNotEmpty()) return qMembers
            // Check if imported symbol is a class in an external workspace/site-packages module
            resolveExternalClassInfo(importedSym.first, importedSym.second, workspaceDir, sitePackagesDir)?.let { res ->
                return classToMemberSpecs(res.info, workspaceDir, sitePackagesDir, res.fileSymbols.classes, res.moduleContext)
            }
        }

        // 5. Class defined in current file (`User.`)
        symbols.classes[receiverChain]?.let { return classToMemberSpecs(it, workspaceDir, sitePackagesDir, symbols.classes, "") }

        // 6. Variable with inferred type (`text.`, `items.`, `mapping.`, `conn.`, `u.`, `draw.`, `client.`)
        val varType = symbols.variableTypes[receiverChain]
        if (varType != null) {
            PythonCompletionCatalog.TYPE_MEMBERS[varType]?.let { return it }
            PythonCompletionCatalog.MODULE_MEMBERS[varType]?.let { return it }
            symbols.classes[varType]?.let { return classToMemberSpecs(it, workspaceDir, sitePackagesDir, symbols.classes, "") }
            // Check local function return annotation (`varType` may be a function name)
            val localFnSig = symbols.functions.firstOrNull { it.name == varType }?.signature
            val localRet = localFnSig?.substringAfter("->", "")?.trim()?.substringBefore('[')?.trim()
            if (!localRet.isNullOrEmpty()) {
                PythonCompletionCatalog.TYPE_MEMBERS[localRet]?.let { return it }
                symbols.classes[localRet]?.let { return classToMemberSpecs(it, workspaceDir, sitePackagesDir, symbols.classes, "") }
            }
            if (varType.contains('.')) {
                val modName = varType.substringBeforeLast('.')
                val symName = varType.substringAfterLast('.')
                resolveExternalClassInfo(modName, symName, workspaceDir, sitePackagesDir)?.let { res ->
                    return classToMemberSpecs(res.info, workspaceDir, sitePackagesDir, res.fileSymbols.classes, res.moduleContext)
                }
                resolveExternalFunctionReturnClass(modName, symName, workspaceDir, sitePackagesDir)?.let { res ->
                    return classToMemberSpecs(res.info, workspaceDir, sitePackagesDir, res.fileSymbols.classes, res.moduleContext)
                }
            }
        }

        return emptyList()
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

    private fun inferTypeFromRhs(
        rhs: String,
        moduleAliases: Map<String, String>,
        importedSymbols: Map<String, Pair<String, String>>,
        varTypes: Map<String, String>,
        classes: Map<String, ParsedClassInfo>
    ): String? {
        val t = rhs.trim()
        return when {
            t.startsWith("\"") || t.startsWith("'") || t.startsWith("f\"") || t.startsWith("f'") || t.startsWith("r\"") || t.startsWith("r'") -> "str"
            t.startsWith("[") -> "list"
            t.startsWith("{") && (t == "{}" || t.contains(":")) -> "dict"
            t.startsWith("{") -> "set"
            t.startsWith("list(") -> "list"
            t.startsWith("dict(") -> "dict"
            t.startsWith("set(") -> "set"
            t.startsWith("str(") -> "str"
            t.startsWith("Counter(") || t.startsWith("collections.Counter(") -> "collections.Counter"
            t.startsWith("deque(") || t.startsWith("collections.deque(") -> "collections.deque"
            t.startsWith("StringIO(") || t.startsWith("io.StringIO(") -> "io.StringIO"
            t.startsWith("Path(") || t.startsWith("pathlib.Path(") -> "pathlib.Path"
            t.startsWith("sqlite3.connect(") -> "sqlite3.Connection"
            t.startsWith("pygame.display.set_mode(") || t.startsWith("pygame.Surface(") -> "pygame.Surface"
            t.startsWith("pygame.math.Vector2(") || t.startsWith("Vector2(") -> "pygame.math.Vector2"
            Regex("""^(?:np|numpy)\.(?:array|asarray|zeros|ones|full|empty|arange|linspace|eye|reshape|transpose)\s*\(""").containsMatchIn(t) -> "numpy.ndarray"
            t.startsWith("Image.new(") || t.startsWith("Image.open(") || t.startsWith("PIL.Image.new(") -> "PIL.Image.Image"
            t.startsWith("ImageDraw.Draw(") || t.startsWith("PIL.ImageDraw.Draw(") -> "PIL.ImageDraw.ImageDraw"
            t.startsWith("requests.get(") || t.startsWith("requests.post(") || t.startsWith("requests.put(") || t.startsWith("requests.delete(") -> "requests.Response"
            t.startsWith("re.compile(") -> "re.Pattern"
            t.startsWith("open(") -> "io.TextIOWrapper"
            t.startsWith("datetime.now(") || t.startsWith("datetime.utcnow(") -> "datetime.datetime"
            t.startsWith("json.loads(") -> "dict"
            t.startsWith("json.dumps(") -> "str"
            t.startsWith("os.listdir(") -> "list"
            t.contains(".split(") -> "list"
            t.endsWith(".json()") -> "dict"
            t.endsWith(".cursor()") -> {
                val base = t.removeSuffix(".cursor()").trim()
                if (varTypes[base] == "sqlite3.Connection") "sqlite3.Cursor" else null
            }
            else -> {
                val ctorCall = Regex("""^([a-zA-Z_][a-zA-Z0-9_.]*)\s*\(""").find(t)?.groupValues?.get(1)
                if (ctorCall != null) {
                    normalizeTypeName(ctorCall, moduleAliases, importedSymbols).takeIf {
                        it in classes || it in PythonCompletionCatalog.TYPE_MEMBERS || it.contains('.')
                    }
                } else null
            }
        }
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
