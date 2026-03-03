package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.BaseTranspilerWriter
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.NullSafeChain
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.extractNullSafeChain
import com.isycat.ktox.core.hasDestructuringLambdaArg
import com.isycat.ktox.core.isFirstArgRegex
import com.isycat.ktox.core.kotlinLine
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
         * Maps kotlin.math constant names to their ktox_math Lua equivalents.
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
         * operators, and by [LuaBinaryExpressionTranspiler.resolveCompoundAssignOverload] to dispatch them.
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
         * literals with key-value syntax `{\[key] = value, ...}`.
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

    /**
     * Returns the Kotlin class or object that owns this transpiler.
     */
    override fun getOwnerClass(): KtClassOrObject? = ownerClass

    /**
     * Returns the writer for the transpiler.
     */
    override fun getTranspilerWriter(): BaseTranspilerWriter = writer

    /**
     * Transpiles a `null` literal.
     * Example: `null` -> `nil`
     */
    override fun transpileNull(): String = "nil"

    /**
     * Transpiles any other expression that doesn't have a specialized method.
     */
    override fun transpileOther(
        e: KtExpression?,
        context: TranspilerContext,
    ): String {
        if (e == null) return "nil"
        val snippet =
            e.text
                .take(80)
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
        return "error(\"ktox: unsupported expression (${e::class.simpleName}): $snippet\")"
    }

    /**
     * Transpiles a local property declaration statement.
     * Example: `val x = 1` -> `local x = 1`
     */
    override fun transpileLocalProperty(
        property: KtProperty,
        context: TranspilerContext,
    ) {
        // Lua-specific implementation already exists, but now we're overriding the core method
        doTranspileLocalProperty(property, context)
    }

    /**
     * Transpiles an `if` expression.
     * Example: `if (a) b else c` -> `a and b or c` (as expression) or `if a then b else c end` (as statement)
     */
    override fun transpileIf(
        e: KtIfExpression,
        context: TranspilerContext,
        asStatement: Boolean,
    ): String {
        if (!asStatement) return transpileIfExpression(e, context)

        val cond = transpileExpression(e.condition, context)
        writer.beginBlock("if $cond then")
        e.then?.let { transpile(it, context) }
        val els = e.`else`
        if (els != null) {
            writer.dedent()
            if (els is KtIfExpression) {
                writer.line("elseif ${transpileExpression(els.condition, context)} then")
                writer.indent()
                els.then?.let { transpile(it, context) }
                val nested = els.`else`
                if (nested != null) {
                    writer.dedent()
                    writer.line("else")
                    writer.indent()
                    transpile(nested, context)
                }
            } else {
                writer.line("else")
                writer.indent()
                transpile(els, context)
            }
        }
        writer.endBlock()
        return ""
    }

    /**
     * Transpiles a `when` expression.
     * Example: `when(x) { 1 -> "one" }` -> `if x == 1 then "one" end`
     */
    override fun transpileWhen(
        e: KtWhenExpression,
        context: TranspilerContext,
        asStatement: Boolean,
    ): String {
        if (!asStatement) return transpileWhenExpression(e, context)
        transpileWhenInternal(e, context)
        return ""
    }

    private fun transpileWhenInternal(
        e: KtWhenExpression,
        context: TranspilerContext,
        asImplicitReturn: Boolean = false,
    ) {
        val subject = e.subjectExpression?.let { transpileExpression(it, context) }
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
                        transpileWhenCondition(cond, context, subject)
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
            entry.expression?.let {
                if (asImplicitReturn) {
                    transpileStatementAsImplicitReturn(it, context)
                } else {
                    transpile(it, context)
                }
            }
        }
        writer.endBlock()
    }

    /**
     * Transpiles a `while` loop statement.
     * Example: `while (x > 0) { ... }` -> `while x > 0 do ... end`
     */
    override fun transpileWhile(
        expression: KtWhileExpression,
        context: TranspilerContext,
    ) {
        val cond = transpileExpression(expression.condition, context)
        writer.beginBlock("while $cond do")
        expression.body?.let { transpile(it, context) }
        writer.endBlock()
    }

    /**
     * Transpiles a `do-while` loop statement.
     * Example: `do { ... } while (x > 0)` -> `repeat ... until not (x > 0)`
     */
    override fun transpileDoWhile(
        expression: KtDoWhileExpression,
        context: TranspilerContext,
    ) {
        writer.beginBlock("repeat")
        expression.body?.let { transpile(it, context) }
        writer.endBlock("until not (${transpileExpression(expression.condition, context)})")
    }

    /**
     * Transpiles a `for` loop statement.
     * Example: `for (i in 1..10) { ... }` -> `for i = 1, 10 do ... end`
     */
    override fun transpileFor(
        expression: KtForExpression,
        context: TranspilerContext,
    ) {
        val loopParam = expression.loopParameter
        val destr = loopParam?.destructuringDeclaration

        // Destructuring loop: for ((k, v) in map) → for k, v in pairs(map) do
        if (destr != null) {
            val params = destr.entries.joinToString(", ") { it.name ?: "_" }
            writer.beginBlock(
                "for $params in pairs(${transpileExpression(expression.loopRange, context)}) do",
            )
            expression.body?.let { transpile(it, context) }
            writer.endBlock()
            return
        }

        val param = loopParam?.name ?: "_"
        val range = expression.loopRange

        // Detect `step` wrapping: (coreRange) step n
        val (coreRange, stepExpression) =
            if (range is KtBinaryExpression &&
                range.operationReference.text == "step"
            ) {
                Pair(range.left, transpileExpression(range.right, context))
            } else {
                Pair(range, null)
            }

        if (coreRange is KtBinaryExpression) {
            val opRef = coreRange.operationReference.text
            when {
                coreRange.operationToken == KtTokens.RANGE || opRef == "rangeTo" -> {
                    val start = transpileExpression(coreRange.left, context)
                    val end = transpileExpression(coreRange.right, context)
                    if (stepExpression != null) {
                        writer.beginBlock("for $param = $start, $end, $stepExpression do")
                    } else {
                        writer.beginBlock("for $param = $start, $end do")
                    }
                }

                opRef == "until" -> {
                    val start = transpileExpression(coreRange.left, context)
                    val end = "${transpileExpression(coreRange.right, context)} - 1"
                    if (stepExpression != null) {
                        writer.beginBlock("for $param = $start, $end, $stepExpression do")
                    } else {
                        writer.beginBlock("for $param = $start, $end do")
                    }
                }

                opRef == "downTo" -> {
                    val start = transpileExpression(coreRange.left, context)
                    val end = transpileExpression(coreRange.right, context)
                    val step = if (stepExpression != null) "-$stepExpression" else "-1"
                    writer.beginBlock("for $param = $start, $end, $step do")
                }

                else -> {
                    writer.beginBlock("for _, $param in ipairs(${transpileExpression(range, context)}) do")
                }
            }
        } else {
            writer.beginBlock("for _, $param in ipairs(${transpileExpression(range, context)}) do")
        }
        expression.body?.let { transpile(it, context) }
        writer.endBlock()
    }

    /**
     * Transpiles a `break` statement.
     * Example: `break` -> `break`
     */
    override fun transpileBreak(
        expression: KtBreakExpression,
        context: TranspilerContext,
    ) {
        writer.line("break")
    }

    /**
     * Transpiles a `continue` statement.
     * Example: `continue` -> `-- continue (Lua uses goto continue)`
     */
    override fun transpileContinue(
        expression: KtContinueExpression,
        context: TranspilerContext,
    ) {
        writer.line("-- continue (Lua uses goto continue)")
    }

    /**
     * Transpiles a `try` statement.
     * Example: `try { ... } catch (e: Exception) { ... }` -> `local __ok, __err = pcall(function() ... end)`
     */
    override fun transpileTry(
        expression: KtTryExpression,
        context: TranspilerContext,
    ) {
        val hasCatch = expression.catchClauses.isNotEmpty()
        val hasFinally = expression.finallyBlock != null

        // Wrap the try-body in pcall so that Lua errors are catchable.
        writer.beginBlock("local __ok, __err = pcall(function()")
        transpile(expression.tryBlock, context)
        writer.endBlock("end)")

        if (hasCatch) {
            writer.beginBlock("if not __ok then")
            if (expression.catchClauses.size == 1) {
                val catch = expression.catchClauses[0]
                val param = catch.catchParameter?.name ?: "_"
                writer.line("local $param = __err")
                catch.catchBody?.let { transpile(it, context) }
            } else {
                // Multiple catch clauses – emit each with a comment; Lua has no typed
                // exceptions so all branches see the same __err value.
                for (catch in expression.catchClauses) {
                    val param = catch.catchParameter?.name ?: "_"
                    val typeName = catch.catchParameter?.typeReference?.text ?: "Exception"
                    writer.line("-- catch ($typeName)")
                    writer.line("local $param = __err")
                    catch.catchBody?.let { transpile(it, context) }
                }
            }
            writer.endBlock()
        }

        // finally block always runs.
        expression.finallyBlock?.let {
            transpile(it.finalExpression, context)
        }

        // If there is a finally but no catch, re-throw the original error after cleanup.
        if (hasFinally && !hasCatch) {
            writer.beginBlock("if not __ok then")
            writer.line("error(__err, 0)")
            writer.endBlock()
        }
    }

    /**
     * Transpiles a generic expression as a statement.
     * Example: `foo()` -> `foo()`
     */
    override fun transpileGenericStatement(
        expression: KtExpression,
        context: TranspilerContext,
    ) {
        val text = transpileExpression(expression, context)
        if (text.isNotEmpty()) writer.line(text)
    }

    /**
     * Transpiles a `this` expression.
     * Example: `this` -> `self`
     */
    override fun transpileThis(
        e: KtThisExpression,
        context: TranspilerContext,
    ): String = "self"

    /**
     * Transpiles a parenthesized expression.
     * Example: `(a + b)` -> `(a + b)`
     */
    override fun transpileParenthesized(
        e: KtParenthesizedExpression,
        context: TranspilerContext,
    ): String = "(${transpileExpression(e.expression, context)})"

    /**
     * Transpiles an object literal expression.
     * Example: `object : MyInterface { ... }` -> `{}`
     */
    override fun transpileObjectLiteral(
        e: KtObjectLiteralExpression,
        context: TranspilerContext,
    ): String = "{}"

    /**
     * Transpiles a return expression.
     * Example: `return x` -> `return x`
     */
    override fun transpileReturn(
        e: KtReturnExpression,
        context: TranspilerContext,
    ): String {
        val value = e.returnedExpression
        return if (value == null) {
            "return"
        } else {
            "return ${transpileExpression(value, context)}"
        }
    }

    /**
     * Transpiles a throw expression.
     * Example: `throw Error()` -> `error(Error())`
     */
    override fun transpileThrow(
        e: KtThrowExpression,
        context: TranspilerContext,
    ): String = "error(${transpileExpression(e.thrownExpression!!, context)})"

    /**
     * Transpiles a binary expression with type RHS (e.g., `as`, `as?`).
     * Example: `x as String` -> `x` (no-op cast)
     */
    override fun transpileBinaryWithTypeRHS(
        e: KtBinaryExpressionWithTypeRHS,
        context: TranspilerContext,
    ): String = transpileExpression(e.left, context)

    /**
     * Transpiles an annotated expression.
     * Example: `@Suppress("UNCHECKED_CAST") x` -> `x`
     */
    override fun transpileAnnotated(
        e: KtAnnotatedExpression,
        context: TranspilerContext,
    ): String = transpileExpression(e.baseExpression, context)

    /**
     * Transpiles a labeled expression.
     * Example: `loop@ for (i in 1..10)` -> `for i = 1, 10 do ... end`
     */
    override fun transpileLabeled(
        e: KtLabeledExpression,
        context: TranspilerContext,
    ): String = transpileExpression(e.baseExpression, context)

    /**
     * Transpiles a literal constant expression.
     * Example: `42` -> `42`, `"hello"` -> `"hello"`, `null` -> `nil`
     */
    override fun transpileConstant(
        constantExpression: KtConstantExpression,
        context: TranspilerContext,
    ): String =
        if (constantExpression.text ==
            "null"
        ) {
            "nil"
        } else {
            constantExpression.text
        }

    /**
     * Transpiles a string template expression.
     * Example: `"Hello, $name!"` -> `"Hello, " .. tostring(name) .. "!"`
     */
    override fun transpileStringTemplate(
        stringTemplate: KtStringTemplateExpression,
        context: TranspilerContext,
    ): String {
        if (stringTemplate.entries.isEmpty()) return "\"\""
        // If there are only literal entries, emit a quoted string directly.
        if (stringTemplate.entries.all { it is KtLiteralStringTemplateEntry }) {
            val raw = stringTemplate.entries.joinToString("") { it.text }
            return "\"${raw.escapeLua()}\""
        }
        // Otherwise build a concatenation, filtering out empty literal parts.
        val parts =
            stringTemplate.entries.mapNotNull { entry ->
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
                        "tostring(${transpileExpression(entry.expression, context)})"
                    }

                    else -> {
                        "\"${entry.text.escapeLua()}\""
                    }
                }
            }
        return if (parts.isEmpty()) "\"\"" else parts.joinToString(" .. ")
    }

    /**
     * Transpiles a name reference expression.
     * Example: `myVariable` -> `myVariable`
     */
    override fun transpileName(
        expression: KtNameReferenceExpression,
        context: TranspilerContext,
    ): String {
        val name = expression.getReferencedName()
        val literal = replacements[name]
        if (literal != null) return "\"$literal\""
        // Route stdlib constants (e.g. PI → ktox_math.PI, E → ktox_math.E).
        val stdlibConst = stdlibCallMappings[name]
        if (stdlibConst != null) return stdlibConst
        return name
    }

    /**
     * Transpiles a dot-qualified expression.
     * Example: `obj.method()` -> `obj:method()`
     */
    override fun transpileDot(
        e: KtDotQualifiedExpression,
        context: TranspilerContext,
    ): String {
        // Remap stdlib receiver names (e.g. Random → ktox_random, Uuid → ktox_uuid).
        val rawReceiver = (e.receiverExpression as? KtNameReferenceExpression)?.getReferencedName()
        val receiver =
            if (rawReceiver != null) {
                stdlibReceiverMappings[rawReceiver]
                    ?: transpileExpression(e.receiverExpression, context)
            } else {
                transpileExpression(e.receiverExpression, context)
            }
        val selector = e.selectorExpression ?: return receiver
        return when (selector) {
            is KtCallExpression -> {
                val funcName =
                    (selector.calleeExpression as? KtNameReferenceExpression)
                        ?.getReferencedName() ?: return "$receiver.${transpileExpression(selector, context)}"
                // Kotlin Pair constructor: a.to(b) → {a, b}
                if (funcName == "to") {
                    val args = transpileArgs(selector, context)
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
                        statements.dropLast(1).forEach { bodyTranspiler.transpile(it, context) }
                        statements.lastOrNull()?.let {
                            bodyTranspiler.transpileStatementAsImplicitReturn(
                                it,
                                context,
                            )
                        }
                        val body = bodyWriter.toString().trimEnd()
                        val indent = writer.indentOf(writer.currentIndent)
                        return "ktox_apply($receiver, function(self)\n$body\n${indent}end)"
                    }
                }
                // String.replace(Regex, replacement) → ktox_replaceRegex(s, pattern, replacement)
                if ((funcName == "replace" || funcName == "replaceFirst") && selector.isFirstArgRegex) {
                    return ktoxCall("replaceRegex", receiver, transpileArgs(selector, context))
                }
                if (isKtoxLibFunction(funcName)) {
                    val effectiveName =
                        MAP_ENTRY_ROUTING[funcName]
                            ?.takeIf { selector.hasDestructuringLambdaArg == true }
                            ?: funcName
                    return ktoxCall(effectiveName, receiver, transpileArgs(selector, context))
                }
                // Primitive extension function: emit as luaName(receiver, args)
                val extLuaName = extensionFunctions[funcName]
                if (extLuaName != null) {
                    val args = transpileArgs(selector, context)
                    return if (args.isEmpty()) "$extLuaName($receiver)" else "$extLuaName($receiver, $args)"
                }
                val args = transpileArgs(selector, context)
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
                "$receiver.${transpileExpression(selector, context)}"
            }
        }
    }

    /**
     * Transpiles a safe dot-qualified expression.
     * Example: `obj?.method()` -> `obj and obj:method()`
     */
    override fun transpileSafeDot(
        e: KtSafeQualifiedExpression,
        context: TranspilerContext,
    ): String {
        // Flat fallback for safe access used in an expression context (e.g. inside
        // an already-emitted do-block or as a return value). The full desugaring
        // only triggers at statement level via transpileLocalProperty /
        // transpileStatement.
        val rawReceiver = (e.receiverExpression as? KtNameReferenceExpression)?.getReferencedName()
        val receiver =
            if (rawReceiver != null) {
                stdlibReceiverMappings[rawReceiver]
                    ?: transpileExpression(e.receiverExpression, context)
            } else {
                transpileExpression(e.receiverExpression, context)
            }
        val selector = e.selectorExpression ?: return receiver
        return when (selector) {
            is KtCallExpression -> {
                val funcName =
                    (selector.calleeExpression as? KtNameReferenceExpression)
                        ?.getReferencedName()
                        ?: return "$receiver and $receiver.${transpileExpression(selector, context)}"
                // Kotlin Pair constructor: a?.to(b) → a ~= nil and {a, b} or nil
                if (funcName == "to") {
                    val args = transpileArgs(selector, context)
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
                        statements.dropLast(1).forEach { bodyTranspiler.transpile(it, context) }
                        statements.lastOrNull()?.let {
                            bodyTranspiler.transpileStatementAsImplicitReturn(
                                it,
                                context,
                            )
                        }
                        val body = bodyWriter.toString().trimEnd()
                        val indent = writer.indentOf(writer.currentIndent)
                        val call = "ktox_apply($receiver, function(self)\n$body\n${indent}end)"
                        return "$receiver ~= nil and $call or nil"
                    }
                }
                if (isKtoxLibFunction(funcName)) {
                    val effectiveName =
                        MAP_ENTRY_ROUTING[funcName]
                            ?.takeIf { selector.hasDestructuringLambdaArg }
                            ?: funcName
                    val call = ktoxCall(effectiveName, receiver, transpileArgs(selector, context))
                    return "$receiver ~= nil and $call or nil"
                }
                // Primitive extension function: emit as luaName(receiver, args)
                val extLuaName = extensionFunctions[funcName]
                if (extLuaName != null) {
                    val args = transpileArgs(selector, context)
                    val call =
                        if (args.isEmpty()) "$extLuaName($receiver)" else "$extLuaName($receiver, $args)"
                    return "$receiver ~= nil and $call or nil"
                }
                val args = transpileArgs(selector, context)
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
                "$receiver and $receiver.${transpileExpression(selector, context)}"
            }
        }
    }

    /**
     * Transpiles a function call expression.
     * Example: `PlotPoint(x, y)` -> `PlotPoint:new(x, y)`
     * Example: `add(a, b)` -> `add(a, b)`
     * Example: `min(a, b) -> ktox_math.min(a, b)`
     */
    override fun transpileCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val calleeRef = e.calleeExpression as? KtNameReferenceExpression
        val callee = calleeRef?.getReferencedName() ?: transpileExpression(e.calleeExpression, context)
        val args = transpileArgs(e, context)

        val chain = singleArgNullSafeChain(e)
        if (chain != null) {
            emitNullSafeBlock(chain, context) { finalVar ->
                if (chain.elvisDefault != null) {
                    writer.beginBlock("if $finalVar ~= nil then")
                    writer.line("$callee($finalVar)")
                    writer.dedent()
                    writer.line("else")
                    writer.indent()
                    writer.line("$callee(${transpileExpression(chain.elvisDefault, context)})")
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
            val receiverExpression = transpileExpression(e.valueArguments[0].getArgumentExpression(), context)
            val lambda =
                e.lambdaArguments.firstOrNull()?.getLambdaExpression()
                    ?: (e.valueArguments.getOrNull(1)?.getArgumentExpression() as? KtLambdaExpression)
            if (lambda != null) {
                val bodyWriter = LuaWriter(writer.currentIndent + 1)
                val bodyTranspiler = makeInner(bodyWriter)
                val statements = lambda.bodyExpression?.statements ?: emptyList()
                statements.dropLast(1).forEach { bodyTranspiler.transpile(it, context) }
                statements.lastOrNull()?.let {
                    bodyTranspiler.transpileStatementAsImplicitReturn(
                        it,
                        context,
                    )
                }
                val body = bodyWriter.toString().trimEnd()
                val indent = writer.indentOf(writer.currentIndent)
                return "(function(self)\n$body\n${indent}end)($receiverExpression)"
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
                    val argExpression = arg.getArgumentExpression()
                    if (argExpression is KtBinaryExpression &&
                        argExpression.operationReference.text == "to"
                    ) {
                        "[${
                            transpileExpression(
                                argExpression.left,
                                context,
                            )
                        }] = ${transpileExpression(argExpression.right, context)}"
                    } else {
                        transpileExpression(argExpression, context)
                    }
                }
            return "{$pairs}"
        }

        // Kotlin Regex("pattern") → transparent: just pass through the pattern string.
        // In Lua there is no Regex type; ktox_matches / string.match use Lua patterns.
        if (callee == "Regex" && e.valueArguments.size == 1) {
            return transpileExpression(e.valueArguments[0].getArgumentExpression(), context)
        }

        // Kotlin Pair(a, b) constructor → Lua 2-element table {a, b}
        if (callee == "Pair" && e.valueArguments.size == 2) {
            val a = transpileExpression(e.valueArguments[0].getArgumentExpression(), context)
            val b = transpileExpression(e.valueArguments[1].getArgumentExpression(), context)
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

    /**
     * Transpiles a prefix expression.
     * Example: `!flag` -> `not flag`
     */
    override fun transpilePrefix(
        e: KtPrefixExpression,
        context: TranspilerContext,
    ): String {
        val operand = transpileExpression(e.baseExpression, context)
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

    /**
     * Transpiles a postfix expression.
     * Example: `i++` -> `i = i + 1`
     */
    override fun transpilePostfix(
        e: KtPostfixExpression,
        context: TranspilerContext,
    ): String {
        val operand = transpileExpression(e.baseExpression, context)
        return when (e.operationToken) {
            KtTokens.PLUSPLUS -> "$operand = $operand + 1"

            KtTokens.MINUSMINUS -> "$operand = $operand - 1"

            KtTokens.EXCLEXCL -> operand

            // non-null assertion – no-op in Lua
            else -> "$operand${e.operationReference.text}"
        }
    }

    /**
     * Transpiles a lambda expression.
     * Example: `{ x -> x * 2 }` -> `function(x) return x * 2 end`
     */
    override fun transpileLambda(
        e: KtLambdaExpression,
        context: TranspilerContext,
    ): String {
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
                    // Destructuring entry: { (k, v) -> } → function(k, v)
                    // Lua's pairs() delivers key and value as separate arguments,
                    // so we expand the entries directly into the parameter list.
                    param.destructuringDeclaration
                        ?.entries
                        ?.joinToString(", ") { entry -> entry.name ?: "_" }
                        ?: (param.name ?: "_")
                }
            }
        // Start the body writer one level deeper than the current context so
        // that the body lines are properly indented when the lambda string is
        // embedded inside a writer.line() call.
        val bodyWriter = LuaWriter(writer.currentIndent + 1)
        val bodyTranspiler = makeInner(bodyWriter)
        val statements = e.bodyExpression?.statements ?: emptyList()
        // All statements except the last are transpiled normally.
        statements.dropLast(1).forEach { bodyTranspiler.transpile(it, context) }
        // The last statement is the implicit return value in Kotlin lambdas.
        statements.lastOrNull()?.let { bodyTranspiler.transpileStatementAsImplicitReturn(it, context) }
        val body = bodyWriter.toString().trimEnd()
        // The closing `end` must align with the statement that opened the lambda,
        // i.e. at writer.currentIndent (not writer.currentIndent + 1).
        return "function($params)\n$body\n${writer.indentOf(writer.currentIndent)}end"
    }

    /**
     * Transpiles an array access expression.
     * Example: ```arr[i]``` -> `arr[i]`
     */
    override fun transpileArrayAccess(
        e: KtArrayAccessExpression,
        context: TranspilerContext,
    ): String {
        val arr = transpileExpression(e.arrayExpression, context)
        val indices = e.indexExpressions.joinToString("][") { transpileExpression(it, context) }
        return "$arr[$indices]"
    }

    /**
     * Transpiles a block expression as an expression (e.g., inside another expression).
     * Example: `run { foo(); 42 }` -> `(function() foo(); return 42 end)()`
     */
    override fun transpileBlockExpression(
        e: KtBlockExpression,
        context: TranspilerContext,
    ): String {
        val statements = e.statements
        if (statements.size == 1) return transpileExpression(statements[0], context)
        val tmp = LuaWriter()
        makeInner(tmp).transpile(e, context)
        return "(function()\n${tmp.toString().trimEnd()}\nend)()"
    }

    /**
     * Transpiles an `is` check expression.
     * Example: `x is String` -> `type(x) == "string"`
     */
    override fun transpileIs(
        e: KtIsExpression,
        context: TranspilerContext,
    ): String {
        val operand = transpileExpression(e.leftHandSide, context)
        val typeName = e.typeReference?.text ?: "?"
        val luaType = KOTLIN_TYPE_TO_LUA_TYPE[typeName]
        val check =
            if (luaType != null) {
                "type($operand) == \"$luaType\""
            } else {
                "-- is $typeName check on $operand"
            }
        return if (e.isNegated) "not ($check)" else check
    }

    /**
     * Transpiles a collection literal expression.
     * Example: `[...]` (used in annotations) -> `{...}`
     */
    override fun transpileCollectionLiteral(
        e: KtCollectionLiteralExpression,
        context: TranspilerContext,
    ): String {
        val items = e.getInnerExpressions().joinToString(", ") { transpileExpression(it, context) }
        return "{$items}"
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

    private fun transpileIfExpression(
        e: KtIfExpression,
        context: TranspilerContext,
    ): String {
        // Inline ternary – best effort
        val cond = transpileExpression(e.condition, context)
        val then = singleExpression(e.then, context)
        val els = singleExpression(e.`else`, context)
        return "($cond and $then or $els)"
    }

    private fun singleExpression(
        e: KtExpression?,
        context: TranspilerContext,
    ): String {
        if (e == null) return "nil"
        if (e is KtBlockExpression) {
            val statement = e.statements
            if (statement.size == 1) return transpileExpression(statement[0], context)
        }
        return transpileExpression(e, context)
    }

    /**
     * Emit Lua for a single `when` condition.
     *
     * @param cond the PSI condition node
     * @param subject the transpiled subject expression (null for subject-less `when`)
     */
    private fun transpileWhenCondition(
        cond: KtWhenCondition,
        context: TranspilerContext,
        subject: String?,
    ): String =
        when (cond) {
            is KtWhenConditionWithExpression -> {
                if (subject != null) {
                    "$subject == ${transpileExpression(cond.expression, context)}"
                } else {
                    transpileExpression(cond.expression, context)
                }
            }

            is KtWhenConditionIsPattern -> {
                transpileIsCondition(cond, subject)
            }

            is KtWhenConditionInRange -> {
                transpileInRangeCondition(cond, context, subject)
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
        context: TranspilerContext,
        subject: String?,
    ): String {
        val target = subject ?: "it"
        val rangeExpression = cond.rangeExpression ?: return "true"

        // Manual fall-back as we removed the local helper
        val check =
            if (rangeExpression is KtBinaryExpression) {
                val opRef = rangeExpression.operationReference.text
                when {
                    rangeExpression.operationToken == KtTokens.RANGE || opRef == "rangeTo" -> {
                        val lo = transpileExpression(rangeExpression.left, context)
                        val hi = transpileExpression(rangeExpression.right, context)
                        "($target >= $lo and $target <= $hi)"
                    }

                    opRef == "until" -> {
                        val lo = transpileExpression(rangeExpression.left, context)
                        val hi = transpileExpression(rangeExpression.right, context)
                        "($target >= $lo and $target < $hi)"
                    }

                    opRef == "downTo" -> {
                        val lo = transpileExpression(rangeExpression.right, context)
                        val hi = transpileExpression(rangeExpression.left, context)
                        "($target >= $lo and $target <= $hi)"
                    }

                    else -> {
                        null
                    }
                }
            } else {
                null
            } ?: "ktox_contains(${transpileExpression(rangeExpression, context)}, $target)"

        return if (cond.isNegated) "not $check" else check
    }

    private fun transpileWhenExpression(
        e: KtWhenExpression,
        context: TranspilerContext,
    ): String {
        // A `when` expression used as a value is complex to inline; emit a
        // function-call block as best effort.
        return "(function()\n${buildWhenBlock(e, context)}\nend)()"
    }

    private fun buildWhenBlock(
        e: KtWhenExpression,
        context: TranspilerContext,
    ): String {
        val tmp = LuaWriter()
        val inner = makeInner(tmp)
        inner.transpileWhenInternal(e, context, asImplicitReturn = true)
        return tmp.toString().trimEnd()
    }

    private fun doTranspileLocalProperty(
        prop: KtProperty,
        context: TranspilerContext,
    ) {
        val name = prop.name ?: return
        val init = prop.initializer

        // Desugar null-safe chains into a do...end block.
        if (init != null) {
            val chain = init.extractNullSafeChain()
            if (chain != null) {
                writer.line("local $name")
                emitNullSafeBlock(chain, context) { finalVar ->
                    if (chain.elvisDefault != null) {
                        writer.beginBlock("if $finalVar ~= nil then")
                        writer.line("$name = $finalVar")
                        writer.dedent()
                        writer.line("else")
                        writer.indent()
                        writer.line("$name = ${transpileExpression(chain.elvisDefault, context)}")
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
                init != null -> transpileExpression(init, context)
                delegate != null -> transpileExpression(delegate.expression, context)
                else -> "nil"
            }
        writer.line("local $name = $value")
    }

    /**
     * Transpile [expression] as the last expression of a lambda body, treating it as
     * an implicit return when it produces a value.
     *
     * - Declarations (`val`/`var`) and pure control-flow (`while`, `for`, …)
     *   are transpiled normally — they do not produce a return value.
     * - `return` expressions are emitted unchanged (they already have `return`).
     * - Null-safe chains (possibly wrapped in `?:`) are desugared into a
     *   `do…end` block where the final step emits `return`.
     * - Everything else gets a `return` prefix.
     */
    private fun transpileStatementAsImplicitReturn(
        expression: KtExpression,
        context: TranspilerContext,
    ) {
        writer.sourceLineHint = expression.kotlinLine()
        when (expression) {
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
                transpile(expression, context)
                return
            }

            else -> {
                Unit
            }
        }

        // Null-safe chain → desugar into do…end block, with `return` at each exit.
        val chain = expression.extractNullSafeChain()
        if (chain != null) {
            emitNullSafeBlock(chain, context) { finalVar ->
                if (chain.elvisDefault != null) {
                    writer.beginBlock("if $finalVar ~= nil then")
                    writer.line("return $finalVar")
                    writer.dedent()
                    writer.line("else")
                    writer.indent()
                    writer.line("return ${transpileExpression(chain.elvisDefault, context)}")
                    writer.endBlock()
                } else {
                    writer.line("return $finalVar")
                }
            }
            return
        }

        // Regular value-producing expression.
        writer.line("return ${transpileExpression(expression, context)}")
    }

    private fun transpileArgs(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String =
        e.valueArguments.joinToString(", ") { arg ->
            transpileExpression(arg.getArgumentExpression(), context)
        }

    private fun transpileExpression(
        e: KtExpression?,
        context: TranspilerContext,
    ): String = asExpression(e, context)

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

    /**
     * Emit the `do...end` block for a null-safe chain, calling [onFinalVar]
     * with the name of the last `__tN` local so the caller can emit the
     * assignment or call.
     */
    private fun emitNullSafeBlock(
        chain: NullSafeChain,
        context: TranspilerContext,
        onFinalVar: (String) -> Unit,
    ) {
        writer.beginBlock("do")
        writer.line("local __t0 = ${transpileExpression(chain.root, context)}")
        for ((i, step) in chain.steps.withIndex()) {
            val prev = "__t$i"
            val next = "__t${i + 1}"
            val stepLua =
                when (step) {
                    is KtCallExpression -> {
                        val name =
                            (step.calleeExpression as? KtNameReferenceExpression)
                                ?.getReferencedName() ?: transpileExpression(step.calleeExpression, context)
                        val args = transpileArgs(step, context)
                        if (isKtoxLibFunction(name)) {
                            val effectiveName =
                                MAP_ENTRY_ROUTING[name]
                                    ?.takeIf { step.hasDestructuringLambdaArg }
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
                        "($prev ~= nil) and $prev.${transpileExpression(step, context)} or nil"
                    }
                }
            writer.line("local $next = $stepLua")
        }
        val finalVar = "__t${chain.steps.size}"
        onFinalVar(finalVar)
        writer.endBlock()
    }
}
