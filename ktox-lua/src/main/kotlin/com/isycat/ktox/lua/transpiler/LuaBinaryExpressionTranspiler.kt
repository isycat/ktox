package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KotlinInfix
import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.asMemberPropertyAssignment
import com.isycat.ktox.core.isListConstructor
import com.isycat.ktox.core.isMapConstructor
import com.isycat.ktox.core.resolvesToCollectionType
import com.isycat.ktox.core.resolvesToListType
import com.isycat.ktox.core.resolvesToMapType
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.resolveArrayReceiverType
import com.isycat.ktox.core.resolveLocalVariableType
import com.isycat.ktox.core.operatorNativeName
import com.isycat.ktox.core.sourceCalleeName
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtThisExpression

/**
 * Lua-specific implementation for transpiling Kotlin binary expressions.
 * Handles arithmetic, comparison, logical, assignment, and custom operators.
 */
class LuaBinaryExpressionTranspiler : KtBinaryExpressionTranspiler {
    /**
     * Entry point for transpiling a binary expression as a statement.
     * Example: `a = b` -> `a = b`
     */
    override fun transpile(
        element: KtBinaryExpression,
        context: TranspilerContext,
    ) {
        context.writer.line(asExpression(element, context))
    }

    /**
     * Transpiles a binary expression and returns its Lua representation.
     * Example: `a + b` -> `a + b`
     */
    override fun asExpression(
        e: KtBinaryExpression,
        context: TranspilerContext,
    ): String {
        val expressionTranspiler = context.expressionTranspiler
        val luaTranspiler = expressionTranspiler as? LuaExpressionTranspiler
        val operatorOverloadClasses = luaTranspiler?.operatorOverloadClasses ?: emptyMap()
        val primitiveExtensionFunctions = luaTranspiler?.primitiveExtensionFunctions ?: emptyMap()
        val luaVersion = luaTranspiler?.fileTranspiler?.luaVersion ?: LuaVersion.LUA_5_1

        // Handle set operator overload if this is an assignment to an array access
        if (e.operationToken == KtTokens.EQ) {
            val leftExpr = e.left
            if (leftExpr is KtArrayAccessExpression) {
                val arrayExpr = leftExpr.arrayExpression
                val ownerClass = expressionTranspiler.getOwnerClass()
                val resolvedVarType = leftExpr.resolveArrayReceiverType(ownerClass)

                // Indexed store on a SINGLETON OBJECT declaring `operator fun set` (#160):
                // route through the operator with the DEF-side separator — a raw bracket
                // write lands on the object's own table while get/set read a backing field.
                expressionTranspiler.objectIndexOperatorTarget(arrayExpr, "set")?.let { obj ->
                    val sep = if (obj.superTypeListEntries.isEmpty()) "." else ":"
                    val indices =
                        leftExpr.indexExpressions.joinToString(", ") {
                            expressionTranspiler.asExpression(it, context)
                        }
                    val right = expressionTranspiler.asExpression(e.right, context)
                    return "${obj.name}${sep}set($indices, $right)"
                }

                if (resolvedVarType != null &&
                    "set" in (
                        operatorOverloadClasses[resolvedVarType]
                            ?: emptySet()
                    )
                ) {
                    val arr = expressionTranspiler.asExpression(arrayExpr, context)
                    val indices =
                        leftExpr.indexExpressions.joinToString(", ") {
                            expressionTranspiler.asExpression(
                                it,
                                context,
                            )
                        }
                    val right = expressionTranspiler.asExpression(e.right, context)
                    return "$arr:set($indices, $right)"
                }
            }
        }

        val left = expressionTranspiler.asExpression(e.left, context)
        val right = expressionTranspiler.asExpression(e.right, context)

        val op =
            when (e.operationToken) {
                KtTokens.PLUS -> {
                    // Kotlin uses `+` for both numeric addition and string concatenation, but
                    // Lua uses `..` for concatenation.  An operand is a string concatenation when
                    // it *produces* a String — not only a literal/template, but also a nested
                    // `+` whose chain contains a String (e.g. `("a" + n) + m`), a `.toString()`
                    // call, or a String-typed variable.  Checking the produced type (rather than
                    // just the literal syntactic form) keeps long concat chains from emitting a
                    // stray `+` that Lua would treat as arithmetic on a string.
                    if (luaTranspiler?.producesString(e.left) == true ||
                        luaTranspiler?.producesString(e.right) == true
                    ) {
                        return "$left .. $right"
                    }
                    // Handle collection/map addition via ktox helpers. Both the syntactic
                    // constructor shapes (listOf(...) + x) and TYPE-resolved operands
                    // (playerUnits + opponentUnits on List-typed properties) must route here —
                    // a raw `+` on tables is a Lua arithmetic error (#79).
                    when {
                        e.left.isMapConstructor || e.left?.resolvesToMapType() == true -> {
                            return "ktox_mapPlus($left, $right)"
                        }

                        e.left.isListConstructor || e.right.isListConstructor ||
                            e.left?.resolvesToListType() == true ||
                            e.right?.resolvesToListType() == true -> {
                            return "ktox_plus($left, $right)"
                        }
                    }
                    "+"
                }

                KtTokens.MINUS -> {
                    if (e.left.isListConstructor || e.left.isMapConstructor ||
                        e.left?.resolvesToListType() == true || e.left?.resolvesToMapType() == true
                    ) {
                        return "ktox_minus($left, $right)"
                    }
                    "-"
                }

                KtTokens.MUL -> {
                    "*"
                }

                KtTokens.DIV -> {
                    // Kotlin integer division truncates toward zero; Lua's `/` is always floating-point.
                    // When both operands are statically integer-typed, lower to ktox_idiv (truncating).
                    if (expressionTranspiler.producesInteger(e.left) &&
                        expressionTranspiler.producesInteger(e.right)
                    ) {
                        return "ktox_idiv($left, $right)"
                    }
                    "/"
                }

                KtTokens.PERC -> {
                    "%"
                }

                KtTokens.EQEQ -> {
                    return comparison(left, "==", right)
                }

                KtTokens.EXCLEQ -> {
                    return comparison(left, "~=", right)
                }

                KtTokens.LT -> {
                    return comparison(left, "<", right)
                }

                KtTokens.GT -> {
                    return comparison(left, ">", right)
                }

                KtTokens.LTEQ -> {
                    return comparison(left, "<=", right)
                }

                KtTokens.GTEQ -> {
                    return comparison(left, ">=", right)
                }

                KtTokens.ANDAND -> {
                    "and"
                }

                KtTokens.OROR -> {
                    "or"
                }

                KtTokens.EQ -> {
                    // Note: qualified-property assignments with a function setter are intercepted
                    // by the core's KtExpressionTranspiler.transpileBinary BEFORE this method is
                    // called, via the resolveQualifiedPropertyAccess / transpileQualifiedPropertyAssignment
                    // hooks implemented in LuaExpressionTranspiler. Only field-access assignments
                    // and bare member-property assignments (init blocks) reach here.

                    // Core utility: bare member property assignment (e.g. `name = "Potato"` in init
                    // block where `name` is a non-local member property of the owning class).
                    e.asMemberPropertyAssignment(expressionTranspiler.getOwnerClass())?.let { memberProp ->
                        val nativePropName = memberProp.declaredNativeName() ?: memberProp.name ?: left
                        return expressionTranspiler.transpileMemberPropertyAssignment(
                            nativePropName,
                            right,
                            context,
                        )
                    }
                    return "$left = $right"
                }

                KtTokens.PLUSEQ -> {
                    val methodName =
                        KotlinMetadata.COMPOUND_ASSIGN_MAP[e.operationReference.text]
                            ?: KotlinInfix.PLUS_ASSIGN
                    resolveCompoundAssignOverload(methodName, left, right, e.left, context, e)
                        ?.let { return it }
                    val rhs = e.right
                    return when {
                        rhs is KtBinaryExpression && rhs.operationReference.text == KotlinInfix.TO -> {
                            "$left = ktox_mapPlus($left, $right)"
                        }

                        rhs.isMapConstructor -> {
                            "$left = ktox_mapPlus($left, $right)"
                        }

                        rhs.isListConstructor -> {
                            "$left = ktox_plus($left, $right)"
                        }

                        // Statically-typed LIST receiver: classify element-append vs concat at
                        // COMPILE time. The runtime kind-sniffing helper MAP-MERGED a
                        // class-instance element into an EMPTY list - `battles += battle`
                        // merged the battle's FIELDS and the list stayed size 0 (#168).
                        e.left?.resolvesToListType() == true -> {
                            if (rhs != null && rhs.resolvesToCollectionType()) {
                                "$left = ktox_plus($left, $right)"
                            } else {
                                "$left = ktox_listAppend($left, $right)"
                            }
                        }

                        e.left?.resolvesToMapType() == true -> {
                            "$left = ktox_mapPlus($left, $right)"
                        }

                        else -> {
                            "$left = ktox_plusAssign($left, $right)"
                        }
                    }
                }

                KtTokens.MINUSEQ, KtTokens.MULTEQ, KtTokens.DIVEQ, KtTokens.PERCEQ -> {
                    val methodName = KotlinMetadata.COMPOUND_ASSIGN_MAP[e.operationReference.text]
                    if (methodName != null) {
                        resolveCompoundAssignOverload(methodName, left, right, e.left, context, e)
                            ?.let { return it }
                    }
                    return when (e.operationToken) {
                        KtTokens.MINUSEQ -> "$left = ktox_minusAssign($left, $right)"
                        KtTokens.MULTEQ -> "$left = $left * $right"
                        KtTokens.DIVEQ ->
                            if (expressionTranspiler.producesInteger(e.left) &&
                                expressionTranspiler.producesInteger(e.right)
                            ) {
                                "$left = ktox_idiv($left, $right)"
                            } else {
                                "$left = $left / $right"
                            }
                        KtTokens.PERCEQ -> "$left = $left % $right"
                        else -> "$left = $left ${e.operationReference.text.removeSuffix("=")} $right"
                    }
                }

                KtTokens.RANGE, KtTokens.RANGE_UNTIL -> {
                    val methodName =
                        KotlinMetadata.BINARY_OPERATOR_MAP[e.operationReference.text] ?: KotlinInfix.RANGE_TO
                    resolveCompoundAssignOverload(methodName, left, right, e.left, context, e)
                        ?.let { return it }
                    // Expression-position ranges are Iterables: `(0..5).map {…}` must see ALL six
                    // elements. For-loop headers and `x in a..b` never reach here (dedicated
                    // lowerings), so a pair-literal `{lo, hi}` shape is always wrong in this arm.
                    return if (methodName ==
                        KotlinInfix.RANGE_TO
                    ) {
                        "ktox_range($left, $right)"
                    } else {
                        "ktox_rangeUntil($left, $right)"
                    }
                }

                KtTokens.ELVIS -> {
                    // A JUMP RHS (`x ?: return` / `?: continue` / `?: break`) reaching
                    // EXPRESSION position (an argument, a nested operand) has no lua
                    // rendering — `ktox_elvis(x, return)` is a syntax error the engine
                    // only reports at load. Reject at transpile time with the rewrite
                    // (statement-position jump-elvis has its own dedicated lowering).
                    val rhs = e.right
                    // (`?: throw X` stays supported here — a throw lowers to an `error(...)`
                    // CALL, which is expression-legal lua.)
                    if (rhs is org.jetbrains.kotlin.psi.KtReturnExpression ||
                        rhs is org.jetbrains.kotlin.psi.KtContinueExpression ||
                        rhs is org.jetbrains.kotlin.psi.KtBreakExpression
                    ) {
                        throw com.isycat.ktox.core.KtoxUnsupportedException(
                            "Elvis with a jump RHS (`?: return`/`continue`/`break`) is only supported in " +
                                "STATEMENT position; here it is nested inside an expression (an argument or " +
                                "operand), which has no Lua rendering. Bind it first: " +
                                "`val v = x ?: return` then use `v`. At: ${e.text.take(120)}",
                        )
                    }
                    // Kotlin's `?:` evaluates the RHS ONLY when the LHS is null. A plain
                    // `ktox_elvis(l, r)` call evaluates r EAGERLY (lua argument semantics) —
                    // fatal when r has side effects (`x ?: error("missing")` threw always).
                    // A side-effect-free RHS keeps the cheap eager call.
                    return if (e.right?.let { hasCallOrSideEffect(it) } == true) {
                        "ktox_elvis_lazy($left, function() return $right end)"
                    } else {
                        "ktox_elvis($left, $right)"
                    }
                }

                KtTokens.IN_KEYWORD, KtTokens.NOT_IN -> {
                    val methodName =
                        KotlinMetadata.BINARY_OPERATOR_MAP[e.operationReference.text] ?: KotlinInfix.CONTAINS
                    val overload = resolveCompoundAssignOverload(methodName, right, left, e.right, context, e)
                    if (overload != null) {
                        return if (e.operationToken == KtTokens.NOT_IN) "not $overload" else overload
                    }
                    return transpileInExpression(
                        left,
                        e.right,
                        negated = e.operationToken == KtTokens.NOT_IN,
                        expressionTranspiler,
                        context,
                    )
                }

                else -> {
                    return when (val opText = e.operationReference.text) {
                        KotlinInfix.RANGE_UNTIL -> {
                            resolveCompoundAssignOverload(
                                KotlinInfix.RANGE_UNTIL,
                                left,
                                right,
                                e.left,
                                context,
                            )
                                ?: resolveCompoundAssignOverload(
                                    KotlinInfix.RANGE_UNTIL,
                                    left,
                                    right,
                                    e.right,
                                    context,
                                )
                                ?: "ktox_rangeUntil($left, $right)"
                        }

                        KotlinInfix.UNTIL -> {
                            "ktox_rangeUntil($left, $right)"
                        }

                        KotlinInfix.DOWN_TO -> {
                            "ktox_rangeDownTo($left, $right)"
                        }

                        KotlinInfix.STEP -> {
                            "$left, $right"
                        }

                        KotlinInfix.TO -> {
                            "{$left, $right}"
                        }

                        KotlinInfix.XOR -> {
                            if (producesIntegerOperand(e, expressionTranspiler)) {
                                bitwise(left, right, "~", "bit.bxor", luaVersion)
                            } else {
                                // Boolean xor: `a ~= b` is version-independent.
                                "$left ~= $right"
                            }
                        }

                        KotlinInfix.AND -> {
                            if (producesIntegerOperand(e, expressionTranspiler)) {
                                bitwise(left, right, "&", "bit.band", luaVersion)
                            } else {
                                "$left and $right"
                            }
                        }

                        KotlinInfix.OR -> {
                            if (producesIntegerOperand(e, expressionTranspiler)) {
                                bitwise(left, right, "|", "bit.bor", luaVersion)
                            } else {
                                "$left or $right"
                            }
                        }

                        KotlinInfix.SHL -> {
                            bitwise(left, right, "<<", "bit.lshift", luaVersion)
                        }

                        KotlinInfix.SHR -> {
                            // Kotlin `shr` is an arithmetic (sign-propagating) shift.
                            bitwise(left, right, ">>", "bit.arshift", luaVersion)
                        }

                        KotlinInfix.USHR -> {
                            // Kotlin `ushr` is a logical (zero-fill) shift.
                            bitwise(left, right, ">>", "bit.rshift", luaVersion)
                        }

                        KotlinInfix.ZIP -> {
                            "ktox_zip($left, $right)"
                        }

                        KotlinInfix.MATCHES -> {
                            "ktox_matches($left, $right)"
                        }

                        else -> {
                            // Check if this is a user-defined infix MEMBER function:
                            // `a infixFn b` should become `a:infixFn(b)` when `infixFn`
                            // is declared as a member of the receiver's class.
                            val varType =
                                when (e.left) {
                                    is KtNameReferenceExpression -> {
                                        (e.left as KtNameReferenceExpression).let {
                                            it.resolveLocalVariableType(it.getReferencedName())
                                        }
                                    }

                                    is KtThisExpression -> {
                                        "this"
                                    }

                                    else -> {
                                        null
                                    }
                                }
                            // The tree already carries the FINAL name (the lowering renames named
                            // infix callees); language-collected maps key on the SOURCE name (stamped).
                            val sourceOp = e.sourceCalleeName() ?: opText
                            if (varType != null &&
                                sourceOp in (operatorOverloadClasses[varType] ?: emptySet())
                            ) {
                                // Infix member method dispatch: a:method(b)
                                "$left:$opText($right)"
                            } else {
                                // Top-level infix function (possibly mapped to a Lua name)
                                // or unknown: fallback to free function call.
                                val nativeName = primitiveExtensionFunctions[sourceOp] ?: opText
                                "$nativeName($left, $right)"
                            }
                        }
                    }
                }
            }
        return "$left $op $right"
    }

    /**
     * Renders a comparison, parenthesizing any operand that itself renders as a top-level
     * `and`/`or` chain (safe-call chains, inline-if forms: `guard and value or nil`). Lua's
     * comparison operators bind TIGHTER than `and`/`or`, so the unparenthesized
     * `chain or nil == nil` parses as `chain or (nil == nil)` — an always-true guard (#90).
     */
    private fun comparison(
        left: String,
        op: String,
        right: String,
    ): String = "${parenthesizeAndOrChain(left)} $op ${parenthesizeAndOrChain(right)}"

    private fun parenthesizeAndOrChain(operand: String): String =
        if (hasTopLevelAndOr(operand)) "($operand)" else operand

    /**
     * Whether the rendered lua in [s] contains an ` and `/` or ` keyword OUTSIDE all brackets
     * and string literals — i.e. one that would compete with an adjacent comparison operator.
     */
    private fun hasTopLevelAndOr(s: String): Boolean {
        var depth = 0
        var i = 0
        while (i < s.length) {
            when (val c = s[i]) {
                '(', '{', '[' -> depth++
                ')', '}', ']' -> depth--
                '"', '\'' -> {
                    i++
                    while (i < s.length && s[i] != c) {
                        if (s[i] == '\\') i++
                        i++
                    }
                }
            }
            if (depth == 0 && (s.startsWith(" and ", i) || s.startsWith(" or ", i))) return true
            i++
        }
        return false
    }

    /**
     * Emit an integer bitwise operation honoring the target [LuaVersion]: a native operator
     * (e.g. `a & b`) for [LuaVersion.LUA_5_3], or the LuaJIT/LuaBitOp `bit` library function
     * (e.g. `bit.band(a, b)`) for [LuaVersion.LUA_5_1] — the latter being the only form that
     * loads under an embedded 5.1 runtime.
     */
    /**
     * Whether [expr] is or contains any CALL (function, constructor, qualified) — the
     * conservative "may have side effects" test that forces the lazy elvis form.
     */
    private fun hasCallOrSideEffect(expr: org.jetbrains.kotlin.psi.KtExpression): Boolean =
        expr is KtCallExpression ||
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .findChildOfType(expr, KtCallExpression::class.java) != null

    private fun bitwise(
        left: String,
        right: String,
        op53: String,
        bitFn: String,
        version: LuaVersion,
    ): String =
        if (version == LuaVersion.LUA_5_3) {
            "$left $op53 $right"
        } else {
            "$bitFn($left, $right)"
        }

    /**
     * True when `and`/`or`/`xor` is the integer-bitwise overload rather than the Boolean logical one.
     * Kotlin defines these infix operators only on matching integer types (and on Boolean), so a single
     * integer-typed operand is enough to disambiguate — and [KtExpressionTranspiler.producesInteger]
     * classifies any expression (call result, qualified/const access, typed or inferred local), not just
     * bare name references, so `ability.behaviorFlags() and MASK` lowers correctly without a type hint.
     */
    private fun producesIntegerOperand(
        e: KtBinaryExpression,
        expressionTranspiler: KtExpressionTranspiler,
    ): Boolean = expressionTranspiler.producesInteger(e.left) || expressionTranspiler.producesInteger(e.right)

    /**
     * Checks whether [lhs] resolves to a class in operatorOverloadClasses that
     * defines `operator fun [methodName]`.
     */
    fun resolveCompoundAssignOverload(
        methodName: String,
        left: String,
        right: String,
        lhs: KtExpression?,
        context: TranspilerContext,
        bin: KtBinaryExpression? = null,
    ): String? {
        val operatorOverloadClasses =
            (
                context.getTranspiler(
                    KtExpressionTranspiler::class,
                ) as? LuaExpressionTranspiler
            )?.operatorOverloadClasses
                ?: emptyMap()
        if (operatorOverloadClasses.isEmpty()) return null
        val varType =
            if (lhs is KtNameReferenceExpression) {
                lhs.resolveLocalVariableType(lhs.getReferencedName())
            } else if (lhs is KtThisExpression) {
                "this"
            } else {
                null
            }
        if (varType == null) return null
        val ops = operatorOverloadClasses[varType] ?: emptySet()
        if (methodName !in ops) return null
        // The FINAL method name travels as a lowering stamp (token operators have no tree
        // identifier); un-renamed operators use the source method name.
        val nativeName = bin?.operatorNativeName() ?: methodName
        return "$left:$nativeName($right)"
    }

    /**
     * Emit a Lua range-membership check for Kotlin's `x in range` / `x !in range`.
     */
    private fun transpileInExpression(
        left: String,
        rangeExpression: KtExpression?,
        negated: Boolean,
        expressionTranspiler: KtExpressionTranspiler,
        context: TranspilerContext,
    ): String {
        if (rangeExpression == null) return "true"
        val check =
            transpileBoundedRangeCheck(left, rangeExpression, expressionTranspiler, context)
                ?: "ktox_contains(${expressionTranspiler.asExpression(rangeExpression, context)}, $left)"
        return if (negated) "not $check" else check
    }

    /**
     * If [rangeExpression] is a bounded range expression (`..`/`rangeTo`, `until`, `downTo`),
     * returns the Lua membership check string for [target].
     */
    private fun transpileBoundedRangeCheck(
        target: String,
        rangeExpression: KtExpression?,
        expressionTranspiler: KtExpressionTranspiler,
        context: TranspilerContext,
    ): String? {
        if (rangeExpression !is KtBinaryExpression) return null
        val opRef = rangeExpression.operationReference.text
        return when {
            rangeExpression.operationToken == KtTokens.RANGE ||
                rangeExpression.operationToken == KtTokens.RANGE_UNTIL ||
                opRef == KotlinInfix.RANGE_TO ||
                opRef == KotlinInfix.RANGE_UNTIL -> {
                val lo = expressionTranspiler.asExpression(rangeExpression.left, context)
                val hi = expressionTranspiler.asExpression(rangeExpression.right, context)
                if (rangeExpression.operationToken == KtTokens.RANGE_UNTIL ||
                    opRef == KotlinInfix.RANGE_UNTIL
                ) {
                    "($target >= $lo and $target < $hi)"
                } else {
                    "($target >= $lo and $target <= $hi)"
                }
            }

            opRef == KotlinInfix.UNTIL -> {
                val lo = expressionTranspiler.asExpression(rangeExpression.left, context)
                val hi = expressionTranspiler.asExpression(rangeExpression.right, context)
                "($target >= $lo and $target < $hi)"
            }

            opRef == KotlinInfix.DOWN_TO -> {
                val lo = expressionTranspiler.asExpression(rangeExpression.right, context)
                val hi = expressionTranspiler.asExpression(rangeExpression.left, context)
                "($target >= $lo and $target <= $hi)"
            }

            else -> {
                null
            }
        }
    }
}
