package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.BaseTranspilerWriter
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.NullSafeChain
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.extractNullSafeChain
import com.isycat.ktox.core.hasDestructuringLambdaArg
import com.isycat.ktox.core.isFirstArgRegex
import com.isycat.ktox.core.isListConstructor
import com.isycat.ktox.core.isMapConstructor
import com.isycat.ktox.core.kotlinLine
import com.isycat.ktox.core.resolveLocalVariableType
import com.isycat.ktox.lua.transpiler.LuaExpressionTranspiler.Companion.ITERABLE_FUNCTIONS
import com.isycat.ktox.lua.transpiler.LuaExpressionTranspiler.Companion.MAP_FUNCTIONS
import com.isycat.ktox.lua.transpiler.LuaExpressionTranspiler.Companion.SCOPE_FUNCTIONS
import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtBlockStringTemplateEntry
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtContinueExpression
import org.jetbrains.kotlin.psi.KtDoWhileExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtEscapeStringTemplateEntry
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtIsExpression
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtObjectLiteralExpression
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPostfixExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtSimpleNameStringTemplateEntry
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtWhenCondition
import org.jetbrains.kotlin.psi.KtWhenConditionInRange
import org.jetbrains.kotlin.psi.KtWhenConditionIsPattern
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.KtWhileExpression

/**
 * Converts Kotlin PSI expressions and statements to their Lua equivalents.
 *
 * All output is appended to the supplied [LuaWriter].  The [ownerClass] is the
 * simple name of the enclosing class (or `null` for top-level / static context)
 * so that `this`-references can be rendered as `self`.
 *
 * [replacements] maps Kotlin identifier names that are annotated with
 * `@ReplaceReferencesWithLiteral` to their replacement string values.
 * Any [KtNameReferenceExpression] whose name appears in this map is emitted
 * as a quoted Lua string literal instead of the bare identifier.
 */
class LuaExpressionTranspiler(
    private val writer: LuaWriter,
    private val ownerClass: KtClassOrObject?,
    private val replacements: Map<String, String> = emptyMap(),
    /**
     * Maps Kotlin extension function name → Lua name for **primitive-receiver**
     * extensions only (e.g. `"wordCount"` → `"string_wordCount"`).
     * Class-receiver extensions are NOT in this map; they fall through to the
     * normal colon-call dispatch path.
     */
    private val extensionFunctions: Map<String, String> = emptyMap(),
    /**
     * Names of top-level object declarations (singletons) and classes that own a
     * companion object.  Method calls on these receivers use `.` (dot) syntax
     * instead of `:` (colon) syntax because there is no implicit `self` argument.
     */
    private val staticReceivers: Set<String> = emptySet(),
    /**
     * Maps Kotlin extension property name → Lua getter-function name for
     * **primitive-receiver** extension properties only
     * (e.g. `"wordCount"` → `"string_wordCount"`).
     * Class-receiver extension properties are in [classExtensionProperties].
     */
    private val extensionProperties: Map<String, String> = emptyMap(),
    /**
     * Maps Kotlin extension property name → Lua method name for top-level extension
     * properties whose receiver is a user-defined (non-primitive) class.
     * Access `receiver.kotlinName` is routed to `receiver:luaName()` (colon getter
     * call), where `luaName` honours `@NativeName` when present.
     */
    private val classExtensionProperties: Map<String, String> = emptyMap(),
    /**
     * Maps class names in the current file to the set of compound-assignment
     * operator method names they define (e.g. `"Counter" → {"plusAssign", "minusAssign"}`).
     * When `obj OP= arg` is detected and `obj` resolves to one of these class types,
     * the transpiler emits `obj:METHOD(arg)` (in-place mutation) instead of the
     * default re-assignment pattern.
     */
    private val operatorOverloadClasses: Map<String, Set<String>> = emptyMap(),
    /**
     * Maps unqualified Kotlin stdlib function names (imported from kotlin.math, etc.)
     * to their Lua equivalents (e.g. `"sqrt"` → `"ktox_math.sqrt"`).
     * Populated by [LuaFileTranspiler] from the file's import directives.
     */
    private val stdlibCallMappings: Map<String, String> = emptyMap(),
    /**
     * Maps Kotlin stdlib receiver names to their Lua module equivalents
     * (e.g. `"Random"` → `"ktox_random"`, `"Uuid"` → `"ktox_uuid"`).
     * Populated by [LuaFileTranspiler] from the file's import directives.
     */
    private val stdlibReceiverMappings: Map<String, String> = emptyMap(),
    private val allFiles: List<KtFile> = emptyList(),
    private val fileTranspiler: LuaFileTranspiler? = null,
) : KtExpressionTranspiler {
    override fun transpile(
        element: KtExpression,
        context: TranspilerContext,
    ) {
        transpileStatement(element)
    }

    override fun transpileBlock(block: KtBlockExpression) {
        for (statement in block.statements) {
            transpileStatement(statement)
        }
    }

    private fun transpileArgs(e: KtCallExpression): String =
        e.valueArguments.joinToString(", ") { arg ->
            transpileExpression(arg.getArgumentExpression())
        }

    companion object {
        /** Kotlin scope functions mapped to `ktox_<name>` Lua helpers in ktox-lib.lua. */
        val SCOPE_FUNCTIONS: Set<String> = setOf("also", "let", "takeIf")

        /**
         * All function names exported by [kotlin.math].
         * When any of these appear in [stdlibCallMappings], the call is routed to
         * the mapped Lua name (e.g. `sqrt(x)` → `ktox_math.sqrt(x)`).
         */
        val KOTLIN_MATH_FUNCTIONS: Set<String> =
            setOf(
                "abs",
                "ceil",
                "floor",
                "round",
                "roundToInt",
                "roundToLong",
                "truncate",
                "sqrt",
                "pow",
                "hypot",
                "sign",
                "max",
                "min",
                "exp",
                "expm1",
                "ln",
                "log",
                "log2",
                "log10",
                "ln1p",
                "sin",
                "cos",
                "tan",
                "asin",
                "acos",
                "atan",
                "atan2",
                "sinh",
                "cosh",
                "tanh",
                "asinh",
                "acosh",
                "atanh",
                "nextDown",
                "nextUp",
                "nextTowards",
                "ulp",
                "withSign",
                "IEEErem",
                // Integer bit-operations (extension functions on Int/Long in kotlin.math)
                "countOneBits",
                "countLeadingZeroBits",
                "countTrailingZeroBits",
                "takeHighestOneBit",
                "takeLowestOneBit",
                "rotateLeft",
                "rotateRight",
            )

        /**
         * Maps kotlin.math constant names to their [ktox_math] Lua equivalents.
         */
        val KOTLIN_MATH_CONSTANTS: Map<String, String> =
            mapOf(
                "PI" to "ktox_math.PI",
                "E" to "ktox_math.E",
                "INF" to "ktox_math.INF",
                "NaN" to "ktox_math.NaN",
            )

        /**
         * The set of Kotlin compound-assignment operator method names.
         * Used by [LuaFileTranspiler] to collect which classes define any of these
         * operators, and by [resolveCompoundAssignOverload] to dispatch them.
         *
         * | Kotlin token | method name  |
         * |--------------|--------------|
         * | `+=`         | plusAssign   |
         * | `-=`         | minusAssign  |
         * | `*=`         | timesAssign  |
         * | `/=`         | divAssign    |
         * | `%=`         | remAssign    |
         */
        val COMPOUND_ASSIGN_METHOD_NAMES: Set<String> =
            setOf(
                "plusAssign",
                "minusAssign",
                "timesAssign",
                "divAssign",
                "remAssign",
            )

        /**
         * Kotlin collection / iterable functions mapped to `ktox_<name>` helpers
         * in ktox-lib.lua. Routed the same way as [SCOPE_FUNCTIONS]:
         * `receiver.fn(args)` → `ktox_fn(receiver, args)`.
         */
        val ITERABLE_FUNCTIONS: Set<String> =
            setOf(
                "forEach",
                "forEachIndexed",
                "map",
                "mapIndexed",
                "filter",
                "filterIndexed",
                "flatMap",
                "flatten",
                "fold",
                "reduce",
                "sum",
                "sumOf",
                "any",
                "all",
                "none",
                "count",
                "find",
                "first",
                "firstOrNull",
                "last",
                "lastOrNull",
                "minOrNull",
                "maxOrNull",
                "minByOrNull",
                "maxByOrNull",
                "distinct",
                "reversed",
                "sortedBy",
                "sortedByDescending",
                "groupBy",
                "associateBy",
                "zip",
                "contains",
                "toList",
                "plus",
                "minus",
                "take",
                "drop",
                "joinToString",
                "isNullOrEmpty",
                "matches",
            )

        /**
         * Kotlin collection / array constructor functions that are transpiled
         * directly to Lua table literals `{...}` because no equivalent global
         * function exists in Lua.
         *
         * `listOf(1, 2, 3)` → `{1, 2, 3}`
         * `emptyList()`     → `{}`
         */
        val LIST_CONSTRUCTORS: Set<String> =
            setOf(
                "listOf",
                "mutableListOf",
                "setOf",
                "mutableSetOf",
                "arrayOf",
                "arrayListOf",
                "emptyList",
                "emptySet",
                "emptyArray",
            )

        /**
         * Kotlin map constructor functions that are transpiled to Lua table
         * literals with key-value syntax `{[key] = value, ...}`.
         *
         * `mapOf("a" to 1, "b" to 2)` → `{["a"] = 1, ["b"] = 2}`
         * `emptyMap()`                 → `{}`
         */
        val MAP_CONSTRUCTORS: Set<String> =
            setOf(
                "mapOf",
                "mutableMapOf",
                "linkedMapOf",
                "emptyMap",
            )

        /**
         * Kotlin map functions mapped to `ktox_<name>` Lua helpers in ktox-lib.lua.
         * Routed the same way as [ITERABLE_FUNCTIONS]:
         * `receiver.fn(args)` → `ktox_fn(receiver, args)`.
         */
        val MAP_FUNCTIONS: Set<String> =
            setOf(
                "containsKey",
                "containsValue",
                "getOrDefault",
                "getOrElse",
                "mapValues",
                "mapKeys",
                "filterKeys",
                "filterValues",
                "toMap",
                "isEmpty",
                "isNotEmpty",
                "isNullOrEmpty",
                "getOrPut",
                "putAll",
            )

        /**
         * Kotlin String functions mapped to `ktox_<name>` Lua helpers in ktox-lib.lua.
         * Routed the same way as [ITERABLE_FUNCTIONS]:
         * `receiver.fn(args)` → `ktox_fn(receiver, args)`.
         *
         * Note: `isEmpty`, `isNotEmpty`, `isNullOrEmpty`, `contains`, `reversed`, and
         * `count` are already in [MAP_FUNCTIONS] / [ITERABLE_FUNCTIONS]; the ktox-lib
         * implementations of those functions handle string receivers transparently.
         */
        val STRING_FUNCTIONS: Set<String> =
            setOf(
                "uppercase",
                "toUpperCase",
                "lowercase",
                "toLowerCase",
                "trim",
                "trimStart",
                "trimEnd",
                "trimIndent",
                "trimMargin",
                "substring",
                "indexOf",
                "lastIndexOf",
                "startsWith",
                "endsWith",
                "replace",
                "replaceFirst",
                "split",
                "lines",
                "repeat",
                "padStart",
                "padEnd",
                "removePrefix",
                "removeSuffix",
                "toInt",
                "toIntOrNull",
                "toDouble",
                "toDoubleOrNull",
                "toFloat",
                "toFloatOrNull",
                "toLong",
                "toLongOrNull",
                "isBlank",
                "isNotBlank",
                "isNullOrBlank",
                "format",
            )

        /**
         * Maps [ITERABLE_FUNCTIONS] names to their map-entry-aware Lua helper names.
         *
         * When a call to one of these functions has a lambda with a **destructuring**
         * first parameter (e.g. `{ (k, v) -> … }`), the map variant is emitted so
         * that `pairs()` iteration is used rather than the numeric-sequence loop.
         *
         * Example: `scores.forEach { (k, v) -> … }` → `ktox_mapForEach(scores, function(k, v) … end)`
         */
        val MAP_ENTRY_ROUTING: Map<String, String> =
            mapOf(
                "forEach" to "mapForEach",
                "filter" to "mapFilter",
                "map" to "mapTransform",
                "flatMap" to "mapFlatMap",
                "any" to "mapAny",
                "all" to "mapAll",
                "none" to "mapNone",
                "count" to "mapCount",
            )

        /**
         * Property names that map to the Lua length operator `#receiver`.
         * Both `length` (String) and `size` (collection) lower to `#`.
         */
        val LENGTH_PROPERTIES: Set<String> = setOf("length", "size")

        /**
         * Property names that map to a built-in Lua table-access function
         * `ktox_PROP(receiver)`.  The Lua function name is the property name
         * itself, lower-cased (already lower-case for all entries here).
         */
        val KTOX_TABLE_PROPERTIES: Set<String> = setOf("keys", "values", "entries")

        /**
         * Maps Kotlin [Pair] property names to their zero-based Lua table index
         * (`first` → index 1, `second` → index 2).
         */
        val PAIR_INDEX_PROPERTIES: Map<String, Int> = mapOf("first" to 1, "second" to 2)

        /**
         * Maps Kotlin primitive type names (as they appear in `is` / `when is` checks)
         * to the Lua `type()` string they correspond to.
         *
         * Types absent from this map fall back to a `true --[[ is TYPE ]]` stub.
         * To add support for a new type mapping, add an entry here.
         */
        val KOTLIN_TYPE_TO_LUA_TYPE: Map<String, String> =
            mapOf(
                "String" to "string",
                "Int" to "number",
                "Long" to "number",
                "Short" to "number",
                "Byte" to "number",
                "Float" to "number",
                "Double" to "number",
                "Number" to "number",
                "Boolean" to "boolean",
            )
    }

    // -------------------------------------------------------------------------
    // ktox-lib dispatch helper
    // -------------------------------------------------------------------------

    /**
     * Emit a `ktox_<name>(receiver, args)` call, handling the case where [args]
     * is empty to avoid an invalid trailing comma: `ktox_sum(t, )`.
     */
    private fun ktoxCall(
        name: String,
        receiver: String,
        args: String,
    ): String = if (args.isEmpty()) "ktox_$name($receiver)" else "ktox_$name($receiver, $args)"

    /** True when [name] should be routed through a `ktox_<name>` helper. */
    private fun isKtoxLibFunction(name: String): Boolean =
        name in SCOPE_FUNCTIONS || name in ITERABLE_FUNCTIONS || name in MAP_FUNCTIONS ||
            name in STRING_FUNCTIONS

    /**
     * Create a new [LuaExpressionTranspiler] for a nested body (lambda / `with` block / etc.)
     * that writes to [bodyWriter] but inherits all other configuration from this instance.
     */
    private fun makeInner(bodyWriter: LuaWriter): LuaExpressionTranspiler =
        LuaExpressionTranspiler(
            bodyWriter,
            ownerClass,
            replacements,
            extensionFunctions,
            staticReceivers,
            extensionProperties,
            classExtensionProperties,
            operatorOverloadClasses,
            stdlibCallMappings,
            stdlibReceiverMappings,
            allFiles,
            fileTranspiler,
        )

    override fun getOwnerClass(): KtClassOrObject? = ownerClass

    /**
     * Emit the `do...end` block for a null-safe chain, calling [onFinalVar]
     * with the name of the last `__tN` local so the caller can emit the
     * assignment or call.
     */
    private fun emitNullSafeBlock(
        chain: NullSafeChain,
        onFinalVar: (String) -> Unit,
    ) {
        writer.beginBlock("do")
        writer.line("local __t0 = ${transpileExpression(chain.root)}")
        for ((i, step) in chain.steps.withIndex()) {
            val prev = "__t$i"
            val next = "__t${i + 1}"
            val stepLua =
                when (step) {
                    is KtCallExpression -> {
                        val name =
                            (step.calleeExpression as? KtNameReferenceExpression)
                                ?.getReferencedName() ?: transpileExpression(step.calleeExpression)
                        val args = transpileArgs(step)
                        if (isKtoxLibFunction(name)) {
                            val effectiveName =
                                MAP_ENTRY_ROUTING[name]
                                    ?.takeIf {
                                        (step as? KtCallExpression)?.hasDestructuringLambdaArg == true
                                    }
                                    ?: name
                            "($prev ~= nil) and ${ktoxCall(effectiveName, prev, args)} or nil"
                        } else {
                            "($prev ~= nil) and $prev:$name($args) or nil"
                        }
                    }

                    is KtNameReferenceExpression -> {
                        "($prev ~= nil) and $prev.${step.getReferencedName()} or nil"
                    }

                    else -> {
                        "($prev ~= nil) and $prev.${transpileExpression(step)} or nil"
                    }
                }
            writer.line("local $next = $stepLua")
        }
        val finalVar = "__t${chain.steps.size}"
        onFinalVar(finalVar)
        writer.endBlock()
    }

    // -------------------------------------------------------------------------
    // Statements
    // -------------------------------------------------------------------------

    override fun getTranspilerWriter(): BaseTranspilerWriter = writer

    override fun transpileNull(): String = "nil"

    override fun transpileOther(e: KtExpression?): String {
        if (e == null) return "nil"
        val snippet =
            e.text
                .take(80)
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
        return "error(\"ktox: unsupported expression (${e::class.simpleName}): $snippet\")"
    }

    override fun transpileLocalProperty(stmt: KtProperty) {
        // Lua-specific implementation already exists, but now we're overriding the core method
        doTranspileLocalProperty(stmt)
    }

    override fun transpileIf(
        e: KtIfExpression,
        asStatement: Boolean,
    ): String {
        if (!asStatement) return transpileIfExpr(e)

        val cond = transpileExpression(e.condition)
        writer.beginBlock("if $cond then")
        e.then?.let { transpileStatement(it) }
        val els = e.`else`
        if (els != null) {
            writer.dedent()
            if (els is KtIfExpression) {
                writer.line("elseif ${transpileExpression(els.condition)} then")
                writer.indent()
                els.then?.let { transpileStatement(it) }
                val nested = els.`else`
                if (nested != null) {
                    writer.dedent()
                    writer.line("else")
                    writer.indent()
                    transpileStatement(nested)
                }
            } else {
                writer.line("else")
                writer.indent()
                transpileStatement(els)
            }
        }
        writer.endBlock()
        return ""
    }

    override fun transpileWhen(
        e: KtWhenExpression,
        asStatement: Boolean,
    ): String {
        if (!asStatement) return transpileWhenExpr(e)

        val subject = e.subjectExpression?.let { transpileExpression(it) }
        var first = true
        for (entry in e.entries) {
            val conditions = entry.conditions
            if (entry.isElse || conditions.isEmpty()) {
                if (first) {
                    writer.beginBlock("do")
                    first = false
                } else {
                    writer.dedent()
                    writer.line("else")
                    writer.indent()
                }
            } else {
                val condStr =
                    conditions.joinToString(" or ") { cond ->
                        transpileWhenCondition(cond, subject)
                    }
                if (first) {
                    writer.beginBlock("if $condStr then")
                    first = false
                } else {
                    writer.dedent()
                    writer.line("elseif $condStr then")
                    writer.indent()
                }
            }
            entry.expression?.let { transpileStatement(it) }
        }
        writer.endBlock()
        return ""
    }

    override fun transpileWhile(stmt: KtWhileExpression) {
        val cond = transpileExpression(stmt.condition)
        writer.beginBlock("while $cond do")
        stmt.body?.let { transpileStatement(it) }
        writer.endBlock()
    }

    override fun transpileDoWhile(stmt: KtDoWhileExpression) {
        writer.beginBlock("repeat")
        stmt.body?.let { transpileStatement(it) }
        writer.endBlock("until not (${transpileExpression(stmt.condition)})")
    }

    override fun transpileFor(stmt: KtForExpression) {
        val loopParam = stmt.loopParameter
        val destr = loopParam?.destructuringDeclaration

        // Destructuring loop: for ((k, v) in map) → for k, v in pairs(map) do
        if (destr != null) {
            val params = destr.entries.joinToString(", ") { it.name ?: "_" }
            writer.beginBlock("for $params in pairs(${transpileExpression(stmt.loopRange)}) do")
            stmt.body?.let { transpileStatement(it) }
            writer.endBlock()
            return
        }

        val param = loopParam?.name ?: "_"
        val range = stmt.loopRange

        // Detect `step` wrapping: (coreRange) step n
        val (coreRange, stepExpr) =
            if (range is KtBinaryExpression &&
                range.operationReference.text == "step"
            ) {
                Pair(range.left, transpileExpression(range.right))
            } else {
                Pair(range, null)
            }

        if (coreRange is KtBinaryExpression) {
            val opRef = coreRange.operationReference.text
            when {
                coreRange.operationToken == KtTokens.RANGE || opRef == "rangeTo" -> {
                    val start = transpileExpression(coreRange.left)
                    val end = transpileExpression(coreRange.right)
                    if (stepExpr != null) {
                        writer.beginBlock("for $param = $start, $end, $stepExpr do")
                    } else {
                        writer.beginBlock("for $param = $start, $end do")
                    }
                }

                opRef == "until" -> {
                    val start = transpileExpression(coreRange.left)
                    val end = "${transpileExpression(coreRange.right)} - 1"
                    if (stepExpr != null) {
                        writer.beginBlock("for $param = $start, $end, $stepExpr do")
                    } else {
                        writer.beginBlock("for $param = $start, $end do")
                    }
                }

                opRef == "downTo" -> {
                    val start = transpileExpression(coreRange.left)
                    val end = transpileExpression(coreRange.right)
                    val step = if (stepExpr != null) "-$stepExpr" else "-1"
                    writer.beginBlock("for $param = $start, $end, $step do")
                }

                else -> {
                    writer.beginBlock("for _, $param in ipairs(${transpileExpression(range)}) do")
                }
            }
        } else {
            writer.beginBlock("for _, $param in ipairs(${transpileExpression(range)}) do")
        }
        stmt.body?.let { transpileStatement(it) }
        writer.endBlock()
    }

    override fun transpileBreak(stmt: KtBreakExpression) {
        writer.line("break")
    }

    override fun transpileContinue(stmt: KtContinueExpression) {
        writer.line("-- continue (Lua uses goto continue)")
    }

    override fun transpileTry(stmt: KtTryExpression) {
        val hasCatch = stmt.catchClauses.isNotEmpty()
        val hasFinally = stmt.finallyBlock != null

        // Wrap the try-body in pcall so that Lua errors are catchable.
        writer.beginBlock("local __ok, __err = pcall(function()")
        transpileStatement(stmt.tryBlock)
        writer.endBlock("end)")

        if (hasCatch) {
            writer.beginBlock("if not __ok then")
            if (stmt.catchClauses.size == 1) {
                val catch = stmt.catchClauses[0]
                val param = catch.catchParameter?.name ?: "_"
                writer.line("local $param = __err")
                catch.catchBody?.let { transpileStatement(it) }
            } else {
                // Multiple catch clauses – emit each with a comment; Lua has no typed
                // exceptions so all branches see the same __err value.
                for (catch in stmt.catchClauses) {
                    val param = catch.catchParameter?.name ?: "_"
                    val typeName = catch.catchParameter?.typeReference?.text ?: "Exception"
                    writer.line("-- catch ($typeName)")
                    writer.line("local $param = __err")
                    catch.catchBody?.let { transpileStatement(it) }
                }
            }
            writer.endBlock()
        }

        // finally block always runs.
        stmt.finallyBlock?.let {
            transpileStatement(it.finalExpression)
        }

        // If there is a finally but no catch, re-throw the original error after cleanup.
        if (hasFinally && !hasCatch) {
            writer.beginBlock("if not __ok then")
            writer.line("error(__err, 0)")
            writer.endBlock()
        }
    }

    override fun transpileGenericStatement(stmt: KtExpression) {
        val text = transpileExpression(stmt)
        if (text.isNotEmpty()) writer.line(text)
    }

    /**
     * If [call] has exactly one argument that is a null-safe chain (possibly
     * wrapped in `?:`), return the chain; otherwise return null.
     */
    private fun singleArgNullSafeChain(call: KtCallExpression): NullSafeChain? {
        val args = call.valueArguments
        if (args.size != 1) return null
        return args[0].getArgumentExpression().extractNullSafeChain()
    }

    // -------------------------------------------------------------------------
    // Expressions → String
    // -------------------------------------------------------------------------

    override fun transpileThis(e: KtThisExpression): String = "self"

    override fun transpileParenthesized(e: KtParenthesizedExpression): String = "(${transpileExpression(e.expression)})"

    override fun transpileObjectLiteral(e: KtObjectLiteralExpression): String = "{}"

    override fun transpileReturn(e: KtReturnExpression): String {
        val value = e.returnedExpression
        return if (value == null) {
            "return"
        } else {
            "return ${transpileExpression(value)}"
        }
    }

    override fun transpileThrow(e: KtThrowExpression): String = "error(${transpileExpression(e.thrownExpression!!)})"

    override fun transpileBinaryWithTypeRHS(e: KtBinaryExpressionWithTypeRHS): String = transpileExpression(e.left)

    override fun transpileAnnotated(e: KtAnnotatedExpression): String = transpileExpression(e.baseExpression)

    override fun transpileLabeled(e: KtLabeledExpression): String = transpileExpression(e.baseExpression)

    // -------------------------------------------------------------------------
    // Constant / literal
    // -------------------------------------------------------------------------

    // Note: KtTokens.NULL_KEYWORD / TRUE_KEYWORD / FALSE_KEYWORD do not match
    // the actual PSI node elementType (which is NULL / BOOLEAN_CONSTANT), so we
    // use text comparison instead. true/false happen to work via the else branch
    // (e.text), but null must be mapped explicitly to Lua's `nil`.
    override fun transpileConstant(e: KtConstantExpression): String = if (e.text == "null") "nil" else e.text

    // -------------------------------------------------------------------------
    // String template
    // -------------------------------------------------------------------------

    /** Escape a raw string value so it is safe to embed inside Lua double-quoted string literals. */

    override fun transpileStringTemplate(e: KtStringTemplateExpression): String {
        if (e.entries.isEmpty()) return "\"\""
        // If there are only literal entries, emit a quoted string directly.
        if (e.entries.all { it is KtLiteralStringTemplateEntry }) {
            val raw = e.entries.joinToString("") { it.text }
            return "\"${raw.escapeLua()}\""
        }
        // Otherwise build a concatenation, filtering out empty literal parts.
        val parts =
            e.entries.mapNotNull { entry ->
                when (entry) {
                    is KtLiteralStringTemplateEntry -> {
                        val escaped = entry.text.escapeLua()
                        if (escaped.isEmpty()) null else "\"$escaped\""
                    }

                    is KtEscapeStringTemplateEntry -> {
                        "\"${entry.unescapedValue.escapeLua()}\""
                    }

                    is KtSimpleNameStringTemplateEntry -> {
                        "tostring(${entry.expression?.text ?: "nil"})"
                    }

                    is KtBlockStringTemplateEntry -> {
                        "tostring(${transpileExpression(entry.expression)})"
                    }

                    else -> {
                        "\"${entry.text.escapeLua()}\""
                    }
                }
            }
        return if (parts.isEmpty()) "\"\"" else parts.joinToString(" .. ")
    }

    // -------------------------------------------------------------------------
    // Names / identifiers
    // -------------------------------------------------------------------------

    override fun transpileName(e: KtNameReferenceExpression): String {
        val name = e.getReferencedName()
        val literal = replacements[name]
        if (literal != null) return "\"$literal\""
        // Route stdlib constants (e.g. PI → ktox_math.PI, E → ktox_math.E).
        val stdlibConst = stdlibCallMappings[name]
        if (stdlibConst != null) return stdlibConst
        return name
    }

    // -------------------------------------------------------------------------
    // Qualified access  (a.b  or  a?.b)
    // -------------------------------------------------------------------------

    override fun transpileDot(e: KtDotQualifiedExpression): String {
        // Remap stdlib receiver names (e.g. Random → ktox_random, Uuid → ktox_uuid).
        val rawReceiver = (e.receiverExpression as? KtNameReferenceExpression)?.getReferencedName()
        val receiver =
            if (rawReceiver != null) {
                stdlibReceiverMappings[rawReceiver]
                    ?: transpileExpression(e.receiverExpression)
            } else {
                transpileExpression(e.receiverExpression)
            }
        val selector = e.selectorExpression ?: return receiver
        return when (selector) {
            is KtCallExpression -> {
                val funcName =
                    (selector.calleeExpression as? KtNameReferenceExpression)
                        ?.getReferencedName() ?: return "$receiver.${transpileExpression(selector)}"
                // Kotlin Pair constructor: a.to(b) → {a, b}
                if (funcName == "to") {
                    val args = transpileArgs(selector)
                    return "{$receiver, $args}"
                }
                // obj.apply { ... } → ktox_apply(obj, function(self) body end)
                if (funcName == "apply") {
                    val lambda =
                        selector.lambdaArguments.firstOrNull()?.getLambdaExpression()
                            ?: selector.valueArguments
                                .firstOrNull()
                                ?.getArgumentExpression() as? KtLambdaExpression
                    if (lambda != null) {
                        val bodyWriter = LuaWriter(writer.currentIndent + 1)
                        val bodyTranspiler = makeInner(bodyWriter)
                        val statements = lambda.bodyExpression?.statements ?: emptyList()
                        statements.dropLast(1).forEach { bodyTranspiler.transpileStatement(it) }
                        statements.lastOrNull()?.let { bodyTranspiler.transpileStatementAsImplicitReturn(it) }
                        val body = bodyWriter.toString().trimEnd()
                        val indent = writer.indentOf(writer.currentIndent)
                        return "ktox_apply($receiver, function(self)\n$body\n${indent}end)"
                    }
                }
                // String.replace(Regex, replacement) → ktox_replaceRegex(s, pattern, replacement)
                if ((funcName == "replace" || funcName == "replaceFirst") && isFirstArgRegex(selector)) {
                    return ktoxCall("replaceRegex", receiver, transpileArgs(selector))
                }
                if (isKtoxLibFunction(funcName)) {
                    val effectiveName =
                        MAP_ENTRY_ROUTING[funcName]
                            ?.takeIf { selector.hasDestructuringLambdaArg == true }
                            ?: funcName
                    return ktoxCall(effectiveName, receiver, transpileArgs(selector))
                }
                // Primitive extension function: emit as luaName(receiver, args)
                val extLuaName = extensionFunctions[funcName]
                if (extLuaName != null) {
                    val args = transpileArgs(selector)
                    return if (args.isEmpty()) "$extLuaName($receiver)" else "$extLuaName($receiver, $args)"
                }
                val args = transpileArgs(selector)
                // Static receivers (singletons / companion objects) use dot syntax.
                // Also use dot syntax when the receiver is a stdlib module (e.g.
                // ktox_random, ktox_time.Duration) — detected by a ktox_ prefix
                // or by the raw receiver name being in stdlibReceiverMappings.
                val isStdlibReceiver =
                    (rawReceiver != null && stdlibReceiverMappings.containsKey(rawReceiver)) ||
                        receiver.startsWith("ktox_")
                if (receiver in staticReceivers || isStdlibReceiver) {
                    "$receiver.$funcName($args)"
                } else {
                    "$receiver:$funcName($args)"
                }
            }

            is KtNameReferenceExpression -> {
                val propName = selector.getReferencedName()
                when {
                    propName in LENGTH_PROPERTIES -> {
                        "#$receiver"
                    }

                    propName in KTOX_TABLE_PROPERTIES -> {
                        "ktox_$propName($receiver)"
                    }

                    // Kotlin Pair.first / Pair.second → Lua numeric index [1] / [2]
                    PAIR_INDEX_PROPERTIES[propName] != null -> {
                        "$receiver[${PAIR_INDEX_PROPERTIES[propName]}]"
                    }

                    // Primitive extension property: receiver.propName → luaName(receiver)
                    extensionProperties[propName] != null -> {
                        "${extensionProperties[propName]}($receiver)"
                    }

                    // Class extension property: receiver.kotlinName → receiver:luaName()
                    classExtensionProperties[propName] != null -> {
                        "$receiver:${classExtensionProperties[propName]}()"
                    }

                    else -> {
                        "$receiver.$propName"
                    }
                }
            }

            else -> {
                "$receiver.${transpileExpression(selector)}"
            }
        }
    }

    override fun transpileSafeDot(e: KtSafeQualifiedExpression): String {
        // Flat fallback for safe access used in an expression context (e.g. inside
        // an already-emitted do-block or as a return value). The full desugaring
        // only triggers at statement level via transpileLocalProperty /
        // transpileStatement.
        val rawReceiver = (e.receiverExpression as? KtNameReferenceExpression)?.getReferencedName()
        val receiver =
            if (rawReceiver != null) {
                stdlibReceiverMappings[rawReceiver]
                    ?: transpileExpression(e.receiverExpression)
            } else {
                transpileExpression(e.receiverExpression)
            }
        val selector = e.selectorExpression ?: return receiver
        return when (selector) {
            is KtCallExpression -> {
                val funcName =
                    (selector.calleeExpression as? KtNameReferenceExpression)
                        ?.getReferencedName() ?: return "$receiver and $receiver.${transpileExpression(selector)}"
                // Kotlin Pair constructor: a?.to(b) → a ~= nil and {a, b} or nil
                if (funcName == "to") {
                    val args = transpileArgs(selector)
                    return "$receiver ~= nil and {$receiver, $args} or nil"
                }
                // obj?.apply { ... } → obj ~= nil and ktox_apply(obj, function(self) body end) or nil
                if (funcName == "apply") {
                    val lambda =
                        selector.lambdaArguments.firstOrNull()?.getLambdaExpression()
                            ?: selector.valueArguments
                                .firstOrNull()
                                ?.getArgumentExpression() as? KtLambdaExpression
                    if (lambda != null) {
                        val bodyWriter = LuaWriter(writer.currentIndent + 1)
                        val bodyTranspiler = makeInner(bodyWriter)
                        val statements = lambda.bodyExpression?.statements ?: emptyList()
                        statements.dropLast(1).forEach { bodyTranspiler.transpileStatement(it) }
                        statements.lastOrNull()?.let { bodyTranspiler.transpileStatementAsImplicitReturn(it) }
                        val body = bodyWriter.toString().trimEnd()
                        val indent = writer.indentOf(writer.currentIndent)
                        val call = "ktox_apply($receiver, function(self)\n$body\n${indent}end)"
                        return "$receiver ~= nil and $call or nil"
                    }
                }
                if (isKtoxLibFunction(funcName)) {
                    val effectiveName =
                        MAP_ENTRY_ROUTING[funcName]
                            ?.takeIf { (selector as? KtCallExpression)?.hasDestructuringLambdaArg == true }
                            ?: funcName
                    val call = ktoxCall(effectiveName, receiver, transpileArgs(selector))
                    return "$receiver ~= nil and $call or nil"
                }
                // Primitive extension function: emit as luaName(receiver, args)
                val extLuaName = extensionFunctions[funcName]
                if (extLuaName != null) {
                    val args = transpileArgs(selector)
                    val call =
                        if (args.isEmpty()) "$extLuaName($receiver)" else "$extLuaName($receiver, $args)"
                    return "$receiver ~= nil and $call or nil"
                }
                val args = transpileArgs(selector)
                // Static receivers (singletons / companion objects) use dot syntax.
                // Also use dot syntax for stdlib modules (ktox_ prefix or rawReceiver in mappings).
                val isStdlibReceiver =
                    (rawReceiver != null && stdlibReceiverMappings.containsKey(rawReceiver)) ||
                        receiver.startsWith("ktox_")
                if (receiver in staticReceivers || isStdlibReceiver) {
                    "$receiver ~= nil and $receiver.$funcName($args) or nil"
                } else {
                    "$receiver and $receiver:$funcName($args)"
                }
            }

            is KtNameReferenceExpression -> {
                "$receiver and $receiver.${selector.getReferencedName()}"
            }

            else -> {
                "$receiver and $receiver.${transpileExpression(selector)}"
            }
        }
    }

    // -------------------------------------------------------------------------
    // Function calls
    // -------------------------------------------------------------------------

    override fun transpileCall(e: KtCallExpression): String {
        val calleeRef = e.calleeExpression as? KtNameReferenceExpression
        val callee = calleeRef?.getReferencedName() ?: transpileExpression(e.calleeExpression)
        val args = transpileArgs(e)

        val chain = singleArgNullSafeChain(e)
        if (chain != null) {
            emitNullSafeBlock(chain) { finalVar ->
                if (chain.elvisDefault != null) {
                    writer.beginBlock("if $finalVar ~= nil then")
                    writer.line("$callee($finalVar)")
                    writer.dedent()
                    writer.line("else")
                    writer.indent()
                    writer.line("$callee(${transpileExpression(chain.elvisDefault)})")
                    writer.endBlock()
                } else {
                    writer.line("$callee($finalVar)")
                }
            }
            return ""
        }
        // A constructor call can be overridden if the class it's calling has an override.
        // Since we don't have a full TypeContext, we check if the callee name matches
        // an annotated class in the current file set.
        if (calleeRef != null && callee.firstOrNull()?.isUpperCase() == true) {
            val targetClass =
                allFiles
                    .flatMap { it.declarations }
                    .filterIsInstance<KtClass>()
                    .firstOrNull { it.name == callee }

            if (targetClass != null) {
                val override = fileTranspiler?.findTranspilerOverride(targetClass)
                if (override != null) {
                    val context = LuaFileTranspiler.LuaTranspilerContext(writer, this, fileTranspiler)
                    val transpiler =
                        context.getTranspiler(override.first) as? com.isycat.ktox.core.KtClassTranspiler
                    if (transpiler != null) {
                        return transpiler.transpileConstructorCall(e, context)
                    }
                }
            }
        }

        // with(receiver) { ... } → (function(self) body end)(receiver)
        if (callee == "with" && e.valueArguments.isNotEmpty()) {
            val receiverExpr = transpileExpression(e.valueArguments[0].getArgumentExpression())
            val lambda =
                e.lambdaArguments.firstOrNull()?.getLambdaExpression()
                    ?: (e.valueArguments.getOrNull(1)?.getArgumentExpression() as? KtLambdaExpression)
            if (lambda != null) {
                val bodyWriter = LuaWriter(writer.currentIndent + 1)
                val bodyTranspiler = makeInner(bodyWriter)
                val statements = lambda.bodyExpression?.statements ?: emptyList()
                statements.dropLast(1).forEach { bodyTranspiler.transpileStatement(it) }
                statements.lastOrNull()?.let { bodyTranspiler.transpileStatementAsImplicitReturn(it) }
                val body = bodyWriter.toString().trimEnd()
                val indent = writer.indentOf(writer.currentIndent)
                return "(function(self)\n$body\n${indent}end)($receiverExpr)"
            }
        }

        // Kotlin stdlib function call (e.g. sqrt(x) from import kotlin.math.*).
        val stdlibLua = stdlibCallMappings[callee]
        if (calleeRef != null && stdlibLua != null) {
            return if (args.isEmpty()) "$stdlibLua()" else "$stdlibLua($args)"
        }

        // Kotlin collection / array constructors → Lua table literal {args}.
        if (calleeRef != null && callee in LIST_CONSTRUCTORS) {
            return "{$args}"
        }

        // Kotlin map constructors → Lua table literal {[key] = value, ...}.
        // Each argument should be a `key to value` pair expression.
        if (calleeRef != null && callee in MAP_CONSTRUCTORS) {
            val pairs =
                e.valueArguments.joinToString(", ") { arg ->
                    val argExpr = arg.getArgumentExpression()
                    if (argExpr is KtBinaryExpression && argExpr.operationReference.text == "to") {
                        "[${transpileExpression(argExpr.left)}] = ${transpileExpression(argExpr.right)}"
                    } else {
                        transpileExpression(argExpr)
                    }
                }
            return "{$pairs}"
        }

        // Kotlin Regex("pattern") → transparent: just pass through the pattern string.
        // In Lua there is no Regex type; ktox_matches / string.match use Lua patterns.
        if (callee == "Regex" && e.valueArguments.size == 1) {
            return transpileExpression(e.valueArguments[0].getArgumentExpression())
        }

        // Kotlin Pair(a, b) constructor → Lua 2-element table {a, b}
        if (callee == "Pair" && e.valueArguments.size == 2) {
            val a = transpileExpression(e.valueArguments[0].getArgumentExpression())
            val b = transpileExpression(e.valueArguments[1].getArgumentExpression())
            return "{$a, $b}"
        }

        // Random(seed) constructor → ktox_random_new(seed) when kotlin.random is imported.
        if (callee == "Random" && stdlibReceiverMappings["Random"] == "ktox_random") {
            return "ktox_random_new($args)"
        }

        // kotlinx.datetime constructors: LocalDate(y,m,d), LocalDateTime(y,m,d,h,mi,s,ns),
        // LocalTime(h,mi,s,ns), DatePeriod(...), DateTimePeriod(...).
        val datetimeLua =
            when {
                stdlibReceiverMappings["LocalDate"] == "ktox_datetime.LocalDate" && callee == "LocalDate"
                -> "ktox_datetime.LocalDate.new"

                stdlibReceiverMappings["LocalDateTime"] == "ktox_datetime.LocalDateTime" &&
                    callee == "LocalDateTime" -> "ktox_datetime.LocalDateTime.new"

                stdlibReceiverMappings["LocalTime"] == "ktox_datetime.LocalTime" && callee == "LocalTime"
                -> "ktox_datetime.LocalTime.new"

                stdlibReceiverMappings["DatePeriod"] == "ktox_datetime.DatePeriod" && callee == "DatePeriod"
                -> "ktox_datetime.DatePeriod.new"

                stdlibReceiverMappings["DateTimePeriod"] == "ktox_datetime.DateTimePeriod" &&
                    callee == "DateTimePeriod" -> "ktox_datetime.DateTimePeriod.new"

                else -> null
            }
        if (datetimeLua != null) return "$datetimeLua($args)"

        // Detect constructor calls: an unqualified name with an upper-case first
        // letter that is NOT in the replacements map (those are string literals).
        // Calls with explicit type arguments (e.g. assertType<Foo>()) are excluded
        // since those are generic function calls, not constructors.
        val isConstructorCall =
            calleeRef != null &&
                callee.firstOrNull()?.isUpperCase() == true &&
                replacements[callee] == null &&
                e.typeArguments.isEmpty()

        return if (isConstructorCall) "$callee:new($args)" else "$callee($args)"
    }


    // -------------------------------------------------------------------------
    // Binary / unary operators
    // -------------------------------------------------------------------------

    override fun transpileBinary(e: KtBinaryExpression): String {
        val left = transpileExpression(e.left)
        val right = transpileExpression(e.right)
        val op =
            when (e.operationToken) {
                KtTokens.PLUS -> {
                    // Kotlin uses `+` for both numeric addition and string concatenation.
                    // Lua uses `..` for string concatenation; detect string operands by
                    // checking whether either PSI child is a string template literal.
                    if (e.left is KtStringTemplateExpression || e.right is KtStringTemplateExpression) {
                        return "$left .. $right"
                    }
                    // Kotlin's `+` on collections / maps calls the operator overload which
                    // we route to ktox helpers.  Detect list/map constructors on either side.
                    when {
                        e.left.isMapConstructor -> {
                            return "ktox_mapPlus($left, $right)"
                        }

                        e.left.isListConstructor || e.right.isListConstructor -> {
                            return "ktox_plus($left, $right)"
                        }
                    }
                    "+"
                }

                KtTokens.MINUS -> {
                    // Kotlin's `-` on collections routes to ktox_minus.
                    if (e.left.isListConstructor || e.left.isMapConstructor) {
                        return "ktox_minus($left, $right)"
                    }
                    "-"
                }

                KtTokens.MUL -> {
                    "*"
                }

                KtTokens.DIV -> {
                    "/"
                }

                KtTokens.PERC -> {
                    "%"
                }

                KtTokens.EQEQ -> {
                    "=="
                }

                KtTokens.EXCLEQ -> {
                    "~="
                }

                KtTokens.LT -> {
                    "<"
                }

                KtTokens.GT -> {
                    ">"
                }

                KtTokens.LTEQ -> {
                    "<="
                }

                KtTokens.GTEQ -> {
                    ">="
                }

                KtTokens.ANDAND -> {
                    "and"
                }

                KtTokens.OROR -> {
                    "or"
                }

                KtTokens.EQ -> {
                    // Assignment statement – handled by transpileStatement, but also
                    // appears in for initialisers etc.
                    return "$left = $right"
                }

                KtTokens.PLUSEQ -> {
                    // Check if the LHS resolves to a class with a custom plusAssign overload.
                    resolveCompoundAssignOverload("plusAssign", left, right, e.left)
                        ?.let { return it }
                    // Kotlin `+=` on collections / maps uses operator overloads that need
                    // ktox helpers.  Detect the operation kind at compile time when possible;
                    // fall back to a runtime-dispatching helper for ambiguous receivers.
                    val rhs = e.right
                    return when {
                        // map += "key" to value  (pair literal)
                        rhs is KtBinaryExpression && rhs.operationReference.text == "to" -> {
                            "$left = ktox_mapPlus($left, $right)"
                        }

                        // map += mapOf(...)
                        rhs.isMapConstructor -> {
                            "$left = ktox_mapPlus($left, $right)"
                        }

                        // list += listOf(...) / list += setOf(...)
                        rhs.isListConstructor -> {
                            "$left = ktox_plus($left, $right)"
                        }

                        // Ambiguous receiver: runtime dispatch handles numeric, list, and map cases
                        else -> {
                            "$left = ktox_plusAssign($left, $right)"
                        }
                    }
                }

                KtTokens.MINUSEQ -> {
                    resolveCompoundAssignOverload("minusAssign", left, right, e.left)
                        ?.let { return it }
                    return "$left = ktox_minusAssign($left, $right)"
                }

                KtTokens.MULTEQ -> {
                    resolveCompoundAssignOverload("timesAssign", left, right, e.left)
                        ?.let { return it }
                    return "$left = $left * $right"
                }

                KtTokens.DIVEQ -> {
                    resolveCompoundAssignOverload("divAssign", left, right, e.left)
                        ?.let { return it }
                    return "$left = $left / $right"
                }

                KtTokens.PERCEQ -> {
                    resolveCompoundAssignOverload("remAssign", left, right, e.left)
                        ?.let { return it }
                    return "$left = $left % $right"
                }

                KtTokens.RANGE -> {
                    return "{$left, $right}"
                }

                // simple range literal
                KtTokens.ELVIS -> {
                    return "($left ~= nil and $left or $right)"
                }

                KtTokens.IN_KEYWORD -> {
                    return transpileInExpr(left, e.right, negated = false)
                }

                KtTokens.NOT_IN -> {
                    return transpileInExpr(left, e.right, negated = true)
                }

                else -> {
                    val opText = e.operationReference.text
                    return when (opText) {
                        "to" -> {
                            "{$left, $right}"
                        }

                        // Kotlin Pair
                        "xor" -> {
                            "$left ~ $right"
                        }

                        // bitwise XOR (Lua 5.3+)
                        "and" -> {
                            "$left & $right"
                        }

                        // bitwise AND (Lua 5.3+)
                        "or" -> {
                            "$left | $right"
                        }

                        // bitwise OR (Lua 5.3+)
                        "shl" -> {
                            "$left << $right"
                        }

                        // left shift
                        "shr", "ushr" -> {
                            "$left >> $right"
                        }

                        // right shift
                        "zip" -> {
                            ktoxCall("zip", left, right)
                        }

                        // Kotlin zip → ktox_zip
                        "matches" -> {
                            "ktox_matches($left, $right)"
                        }

                        // String.matches(Regex)
                        else -> {
                            // Generic custom infix: look up renamed extension function name
                            val luaName = extensionFunctions[opText] ?: opText
                            "$luaName($left, $right)"
                        }
                    }
                }
            }
        return "$left $op $right"
    }


    /**
     * Checks whether [lhs] resolves to a class in [operatorOverloadClasses] that
     * defines `operator fun [methodName]`.  If so, returns the Lua colon-call
     * `"$left:$methodName($right)"` (in-place mutation); otherwise returns `null`.
     *
     * Used to route compound-assignment operators (`+=`, `-=`, `*=`, `/=`, `%=`)
     * to the appropriate class method when a user-defined operator overload exists.
     */
    private fun resolveCompoundAssignOverload(
        methodName: String,
        left: String,
        right: String,
        lhs: KtExpression?,
    ): String? {
        if (operatorOverloadClasses.isEmpty()) return null
        val ref = lhs as? KtNameReferenceExpression ?: return null
        val varType = ref.resolveLocalVariableType(ref.getReferencedName()) ?: return null
        if (methodName !in (operatorOverloadClasses[varType] ?: return null)) return null
        return "$left:$methodName($right)"
    }

    /**
     * so that `String.replace(Regex, replacement)` is routed to `ktox_replaceRegex`
     * instead of the plain-text `ktox_replace`.
     */
    private fun isFirstArgRegex(call: KtCallExpression): Boolean = call.isFirstArgRegex

    /**
     * Emit a Lua range-membership check for Kotlin's `x in range` / `x !in range`.
     *
     * Supports `..` / `rangeTo`, `until`, and `downTo` range expressions.
     * Falls back to `ktox_contains` for non-range right-hand sides (lists, maps, etc.).
     */
    private fun transpileInExpr(
        left: String,
        rangeExpr: KtExpression?,
        negated: Boolean,
    ): String {
        if (rangeExpr == null) return "true"
        val check =
            transpileBoundedRangeCheck(left, rangeExpr)
                ?: "ktox_contains(${transpileExpression(rangeExpr)}, $left)"
        return if (negated) "not $check" else check
    }

    /**
     * If [rangeExpr] is a bounded range expression (`..`/`rangeTo`, `until`, `downTo`),
     * returns the Lua membership check string for [target] (e.g. `"(x >= 1 and x <= 5)"`).
     * Returns `null` for any other expression (caller provides their own fallback).
     */
    private fun transpileBoundedRangeCheck(
        target: String,
        rangeExpr: KtExpression?,
    ): String? {
        if (rangeExpr !is KtBinaryExpression) return null
        val opRef = rangeExpr.operationReference.text
        return when {
            rangeExpr.operationToken == KtTokens.RANGE || opRef == "rangeTo" -> {
                val lo = transpileExpression(rangeExpr.left)
                val hi = transpileExpression(rangeExpr.right)
                "($target >= $lo and $target <= $hi)"
            }

            opRef == "until" -> {
                val lo = transpileExpression(rangeExpr.left)
                val hi = transpileExpression(rangeExpr.right)
                "($target >= $lo and $target < $hi)"
            }

            opRef == "downTo" -> {
                val lo = transpileExpression(rangeExpr.right)
                val hi = transpileExpression(rangeExpr.left)
                "($target >= $lo and $target <= $hi)"
            }

            else -> {
                null
            }
        }
    }

    override fun transpilePrefix(e: KtPrefixExpression): String {
        val operand = transpileExpression(e.baseExpression)
        return when (e.operationToken) {
            KtTokens.MINUS -> {
                "-$operand"
            }

            KtTokens.EXCL -> {
                "not $operand"
            }

            KtTokens.PLUSPLUS -> {
                // handled as statement
                "$operand = $operand + 1"
            }

            KtTokens.MINUSMINUS -> {
                "$operand = $operand - 1"
            }

            else -> {
                "${e.operationReference.text}$operand"
            }
        }
    }

    override fun transpilePostfix(e: KtPostfixExpression): String {
        val operand = transpileExpression(e.baseExpression)
        return when (e.operationToken) {
            KtTokens.PLUSPLUS -> "$operand = $operand + 1"

            KtTokens.MINUSMINUS -> "$operand = $operand - 1"

            KtTokens.EXCLEXCL -> operand

            // non-null assertion – no-op in Lua
            else -> "$operand${e.operationReference.text}"
        }
    }

    // -------------------------------------------------------------------------
    // If / when
    // -------------------------------------------------------------------------

    private fun transpileIfExpr(e: KtIfExpression): String {
        // Inline ternary – best effort
        val cond = transpileExpression(e.condition)
        val then = singleExpr(e.then)
        val els = singleExpr(e.`else`)
        return "($cond and $then or $els)"
    }

    private fun singleExpr(e: KtExpression?): String {
        if (e == null) return "nil"
        if (e is KtBlockExpression) {
            val stmts = e.statements
            if (stmts.size == 1) return transpileExpression(stmts[0])
        }
        return transpileExpression(e)
    }

    /**
     * Emit Lua for a single `when` condition.
     *
     * @param cond the PSI condition node
     * @param subject the transpiled subject expression (null for subject-less `when`)
     */
    private fun transpileWhenCondition(
        cond: KtWhenCondition,
        subject: String?,
    ): String =
        when (cond) {
            is KtWhenConditionWithExpression -> {
                if (subject != null) {
                    "$subject == ${transpileExpression(cond.expression)}"
                } else {
                    transpileExpression(cond.expression)
                }
            }

            is KtWhenConditionIsPattern -> {
                transpileIsCondition(cond, subject)
            }

            is KtWhenConditionInRange -> {
                transpileInRangeCondition(cond, subject)
            }

            else -> {
                "true"
            }
        }

    private fun transpileIsCondition(
        cond: KtWhenConditionIsPattern,
        subject: String?,
    ): String {
        val target = subject ?: "it"
        val typeName = cond.typeReference?.text ?: "?"
        val luaType = KOTLIN_TYPE_TO_LUA_TYPE[typeName]
        val check =
            if (luaType != null) {
                "type($target) == \"$luaType\""
            } else {
                "true --[[ is $typeName ]]"
            }
        return if (cond.isNegated) "not ($check)" else check
    }

    private fun transpileInRangeCondition(
        cond: KtWhenConditionInRange,
        subject: String?,
    ): String {
        val target = subject ?: "it"
        val rangeExpr = cond.rangeExpression ?: return "true"
        val check =
            transpileBoundedRangeCheck(target, rangeExpr)
                ?: "true --[[ in ${transpileExpression(rangeExpr)} ]]"
        return if (cond.isNegated) "not $check" else check
    }

    private fun transpileWhenExpr(e: KtWhenExpression): String {
        // A `when` expression used as a value is complex to inline; emit a
        // function-call block as best effort.
        return "(function()\n${buildWhenBlock(e)}\nend)()"
    }

    private fun buildWhenBlock(e: KtWhenExpression): String {
        val tmp = LuaWriter()
        val inner = makeInner(tmp)
        inner.transpileWhen(e, asStatement = false)
        return tmp.toString().trimEnd()
    }

    // -------------------------------------------------------------------------
    // Loops
    // -------------------------------------------------------------------------

    // -------------------------------------------------------------------------
    // Local variable declaration
    // -------------------------------------------------------------------------

    private fun doTranspileLocalProperty(prop: KtProperty) {
        val name = prop.name ?: return
        val init = prop.initializer

        // Desugar null-safe chains into a do...end block.
        if (init != null) {
            val chain = init.extractNullSafeChain()
            if (chain != null) {
                writer.line("local $name")
                emitNullSafeBlock(chain) { finalVar ->
                    if (chain.elvisDefault != null) {
                        writer.beginBlock("if $finalVar ~= nil then")
                        writer.line("$name = $finalVar")
                        writer.dedent()
                        writer.line("else")
                        writer.indent()
                        writer.line("$name = ${transpileExpression(chain.elvisDefault)}")
                        writer.endBlock()
                    } else {
                        writer.line("$name = $finalVar")
                    }
                }
                return
            }
        }

        val delegate = prop.delegate
        val value =
            when {
                init != null -> transpileExpression(init)
                delegate != null -> transpileExpression(delegate.expression)
                else -> "nil"
            }
        writer.line("local $name = $value")
    }

    // -------------------------------------------------------------------------
    // Lambda
    // -------------------------------------------------------------------------

    override fun transpileLambda(e: KtLambdaExpression): String {
        val params =
            if (e.valueParameters.isEmpty()) {
                // Kotlin implicit lambda parameter: 'it'. Detect whether the body
                // references the implicit 'it' name and inject it as a parameter.
                val usesIt =
                    PsiTreeUtil
                        .findChildrenOfType(
                            e.bodyExpression,
                            KtNameReferenceExpression::class.java,
                        ).any { ref -> ref.getReferencedName() == "it" }
                if (usesIt) "it" else ""
            } else {
                e.valueParameters.joinToString(", ") { param ->
                    val destr = param.destructuringDeclaration
                    if (destr != null) {
                        // Destructuring entry: { (k, v) -> } → function(k, v)
                        // Lua's pairs() delivers key and value as separate arguments,
                        // so we expand the entries directly into the parameter list.
                        destr.entries.joinToString(", ") { entry -> entry.name ?: "_" }
                    } else {
                        param.name ?: "_"
                    }
                }
            }
        // Start the body writer one level deeper than the current context so
        // that the body lines are properly indented when the lambda string is
        // embedded inside a writer.line() call.
        val bodyWriter = LuaWriter(writer.currentIndent + 1)
        val bodyTranspiler = makeInner(bodyWriter)
        val statements = e.bodyExpression?.statements ?: emptyList()
        // All statements except the last are transpiled normally.
        statements.dropLast(1).forEach { bodyTranspiler.transpileStatement(it) }
        // The last statement is the implicit return value in Kotlin lambdas.
        statements.lastOrNull()?.let { bodyTranspiler.transpileStatementAsImplicitReturn(it) }
        val body = bodyWriter.toString().trimEnd()
        // The closing `end` must align with the statement that opened the lambda,
        // i.e. at writer.currentIndent (not writer.currentIndent + 1).
        return "function($params)\n$body\n${writer.indentOf(writer.currentIndent)}end"
    }

    /**
     * Transpile [stmt] as the last expression of a lambda body, treating it as
     * an implicit return when it produces a value.
     *
     * - Declarations (`val`/`var`) and pure control-flow (`while`, `for`, …)
     *   are transpiled normally — they do not produce a return value.
     * - `return` expressions are emitted unchanged (they already have `return`).
     * - Null-safe chains (possibly wrapped in `?:`) are desugared into a
     *   `do…end` block where the final step emits `return`.
     * - Everything else gets a `return` prefix.
     */
    private fun transpileStatementAsImplicitReturn(stmt: KtExpression) {
        writer.sourceLineHint = stmt.kotlinLine()
        when (stmt) {
            // Already a return — delegate unchanged.
            is KtReturnExpression,
            // Declarations don't produce a value.
            is KtProperty,
            // Pure control-flow: no value to return.
            is KtWhileExpression, is KtDoWhileExpression, is KtForExpression,
            is KtBreakExpression, is KtContinueExpression,
            // These terminate, don't return a value.
            is KtThrowExpression, is KtTryExpression,
            // A bare block — delegate to normal statement handling.
            is KtBlockExpression,
            -> {
                transpileStatement(stmt)
                return
            }

            else -> {
                Unit
            }
        }

        // Null-safe chain → desugar into do…end block, with `return` at each exit.
        val chain = stmt.extractNullSafeChain()
        if (chain != null) {
            emitNullSafeBlock(chain) { finalVar ->
                if (chain.elvisDefault != null) {
                    writer.beginBlock("if $finalVar ~= nil then")
                    writer.line("return $finalVar")
                    writer.dedent()
                    writer.line("else")
                    writer.indent()
                    writer.line("return ${transpileExpression(chain.elvisDefault)}")
                    writer.endBlock()
                } else {
                    writer.line("return $finalVar")
                }
            }
            return
        }

        // Regular value-producing expression.
        writer.line("return ${transpileExpression(stmt)}")
    }

    // -------------------------------------------------------------------------
    // Array access
    // -------------------------------------------------------------------------

    override fun transpileArrayAccess(e: KtArrayAccessExpression): String {
        val arr = transpileExpression(e.arrayExpression)
        val indices = e.indexExpressions.joinToString("][") { transpileExpression(it) }
        return "$arr[$indices]"
    }

    // -------------------------------------------------------------------------
    // Block as expression
    // -------------------------------------------------------------------------

    override fun transpileBlockExpr(e: KtBlockExpression): String {
        val statements = e.statements
        if (statements.size == 1) return transpileExpression(statements[0])
        val tmp = LuaWriter()
        makeInner(tmp).transpileBlock(e)
        return "(function()\n${tmp.toString().trimEnd()}\nend)()"
    }

    // -------------------------------------------------------------------------
    // `is` check
    // -------------------------------------------------------------------------

    override fun transpileIs(e: KtIsExpression): String {
        val operand = transpileExpression(e.leftHandSide)
        val type = e.typeReference?.text ?: "?"
        val check = "-- is $type check on $operand"
        return if (e.isNegated) "not ($check)" else check
    }

    // -------------------------------------------------------------------------
    // Collection literal  [a, b, c]
    // -------------------------------------------------------------------------

    override fun transpileCollectionLiteral(e: KtCollectionLiteralExpression): String {
        val items = e.getInnerExpressions().joinToString(", ") { transpileExpression(it) }
        return "{$items}"
    }

    // -------------------------------------------------------------------------
    // Try / catch
    // -------------------------------------------------------------------------

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------
}
