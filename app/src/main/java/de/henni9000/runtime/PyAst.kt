package de.henni9000.runtime

/**
 * Typed target AST for assignments, unpacking, deletions, and for-loop targets.
 */
sealed interface PyTarget {
    data class Name(val name: String) : PyTarget
    data class Attr(val objTokens: List<PyToken>, val attr: String) : PyTarget
    data class Subscript(val objTokens: List<PyToken>, val keyTokens: List<PyToken>) : PyTarget
    data class Tuple(val items: List<PyTarget>) : PyTarget
    data class Starred(val inner: PyTarget) : PyTarget
}

/**
 * Typed Statement AST for PySlate's Python-subset interpreter.
 */
sealed interface PyAstStmt {
    val line: Int
}

data class PassStmt(override val line: Int) : PyAstStmt
data class BreakStmt(override val line: Int) : PyAstStmt
data class ContinueStmt(override val line: Int) : PyAstStmt
data class ReturnStmt(override val line: Int, val valueTokens: List<PyToken>?) : PyAstStmt
data class YieldStmt(override val line: Int, val valueTokens: List<PyToken>?) : PyAstStmt
data class YieldFromStmt(override val line: Int, val iterTokens: List<PyToken>) : PyAstStmt
data class GlobalStmt(override val line: Int, val names: List<String>) : PyAstStmt
data class NonlocalStmt(override val line: Int, val names: List<String>) : PyAstStmt
data class DelStmt(override val line: Int, val targets: List<PyTarget>) : PyAstStmt
data class RaiseStmt(override val line: Int, val exprTokens: List<PyToken>?) : PyAstStmt
data class AssertStmt(
    override val line: Int,
    val condTokens: List<PyToken>,
    val msgTokens: List<PyToken>?
) : PyAstStmt

data class ImportAlias(val modulePath: String, val alias: String?)
data class ImportStmt(override val line: Int, val aliases: List<ImportAlias>) : PyAstStmt
data class FromImportItem(val name: String, val alias: String?)
data class FromImportStmt(
    override val line: Int,
    val moduleSpec: String,
    val items: List<FromImportItem>
) : PyAstStmt

data class AugAssignStmt(
    override val line: Int,
    val target: PyTarget,
    val op: String,
    val rhsTokens: List<PyToken>
) : PyAstStmt

data class AssignStmt(
    override val line: Int,
    val targets: List<PyTarget>,
    val rhsTokens: List<PyToken>,
    val annotation: Pair<String, String>? = null
) : PyAstStmt

data class AnnAssignStmt(
    override val line: Int,
    val fieldName: String,
    val annotation: String
) : PyAstStmt

data class ExprStmt(
    override val line: Int,
    val exprTokens: List<PyToken>
) : PyAstStmt

data class IfBranch(val line: Int, val condTokens: List<PyToken>, val body: List<PyAstStmt>)
data class IfStmt(
    override val line: Int,
    val branches: List<IfBranch>,
    val elseBody: List<PyAstStmt>
) : PyAstStmt

data class ForStmt(
    override val line: Int,
    val target: PyTarget,
    val iterTokens: List<PyToken>,
    val body: List<PyAstStmt>,
    val elseBody: List<PyAstStmt>
) : PyAstStmt

data class WhileStmt(
    override val line: Int,
    val condTokens: List<PyToken>,
    val body: List<PyAstStmt>,
    val elseBody: List<PyAstStmt>
) : PyAstStmt

data class WithItem(val contextExprTokens: List<PyToken>, val target: PyTarget?)
data class WithStmt(
    override val line: Int,
    val items: List<WithItem>,
    val body: List<PyAstStmt>
) : PyAstStmt

data class ExceptClause(
    val line: Int,
    val typeNames: List<String>,
    val alias: String?,
    val body: List<PyAstStmt>
)

data class TryStmt(
    override val line: Int,
    val tryBody: List<PyAstStmt>,
    val exceptClauses: List<ExceptClause>,
    val elseBody: List<PyAstStmt>,
    val finallyBody: List<PyAstStmt>
) : PyAstStmt

sealed interface PyPattern {
    data object Wildcard : PyPattern
    data class Capture(val name: String) : PyPattern
    data class As(val inner: PyPattern, val alias: String) : PyPattern
    data class Or(val variants: List<PyPattern>) : PyPattern
    data class Sequence(val elements: List<PyPattern>, val starIndex: Int, val starName: String?) : PyPattern
    data class Mapping(val entries: List<Pair<List<PyToken>, PyPattern>>) : PyPattern
    data class Literal(val exprTokens: List<PyToken>) : PyPattern
}

data class MatchCaseClause(
    val line: Int,
    val pattern: PyPattern,
    val guardTokens: List<PyToken>?,
    val body: List<PyAstStmt>
)

data class MatchStmt(
    override val line: Int,
    val subjectTokens: List<PyToken>,
    val cases: List<MatchCaseClause>
) : PyAstStmt

data class FuncDefStmt(
    override val line: Int,
    val name: String,
    val params: List<PyParam>,
    val body: List<PyAstStmt>,
    val decorators: List<List<PyToken>>,
    val isAsync: Boolean,
    val isGenerator: Boolean
) : PyAstStmt

data class ClassDefStmt(
    override val line: Int,
    val name: String,
    val baseExprs: List<List<PyToken>>,
    val body: List<PyAstStmt>,
    val decorators: List<List<PyToken>>
) : PyAstStmt
