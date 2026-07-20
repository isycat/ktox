package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.asMemberPropertyAssignment
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.isListConstructor
import com.isycat.ktox.core.isMapConstructor
import com.isycat.ktox.core.resolvesToListType
import com.isycat.ktox.core.resolvesToMapType
import com.isycat.ktox.core.resolvesToSetType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtThrowExpression

/**
 * Transpiles Kotlin binary expressions into JavaScript.
 *
 * This class owns **only rendering decisions** — how to represent each operator in JavaScript.
 * It does not decide *whether* to transpile an element.
 */
class JsBinaryExpressionTranspiler : KtBinaryExpressionTranspiler {
    override fun transpile(
        element: KtBinaryExpression,
        context: TranspilerContext,
    ) {
        val result = asExpression(element, context)
        if (result.isNotEmpty()) context.writer.line("$result;")
    }

    override fun asExpression(
        e: KtBinaryExpression,
        context: TranspilerContext,
    ): String {
        val expr = context.expressionTranspiler as? JsExpressionTranspiler ?: return e.text
        val op = e.operationReference.text
        val right = e.right?.let { expr.asExpression(it, context) } ?: ""

        // Kotlin's `==` is structural equality → JS `===`
        // Kotlin's `!=` → `!==`
        // Kotlin's `===` (referential) → JS `===`
        // EXCEPT null comparisons: Kotlin has no `undefined`, and panorama engine APIs return
        // it constantly — a STRICT `=== null` silently passed `undefined` through every null
        // guard (KTOX-ISSUES #51). Loose `== null` matches null AND undefined, which is
        // exactly what a Kotlin null-check must mean here.
        val nullComparison =
            e.left?.text == "null" || e.right?.text == "null"
        val jsOp =
            when {
                nullComparison && op == "==" -> "=="
                nullComparison && op == "!=" -> "!="
                op == "==" -> "==="
                op == "!=" -> "!=="
                op == "===" -> "==="
                op == "!==" -> "!=="
                else -> op
            }

        val left = e.left?.let { expr.asExpression(it, context) } ?: ""

        // Named bitwise / non-short-circuit infix operators (Kotlin `and`/`or`/`xor`/`shl`/`shr`/`ushr`).
        // JS has no such keywords, so map to the symbolic operators — parenthesised, since JS bitwise
        // precedence is lower than comparison (unlike Kotlin's infix). `and`/`or` are bitwise on integer
        // operands and logical on anything else (Boolean), mirroring the lua transpiler.
        when (op) {
            "and" -> return if (integerOperand(e, expr)) "($left & $right)" else "($left && $right)"
            "or" -> return if (integerOperand(e, expr)) "($left | $right)" else "($left || $right)"
            "xor" -> return "($left ^ $right)"
            "shl" -> return "($left << $right)"
            "shr" -> return "($left >> $right)"
            "ushr" -> return "($left >>> $right)"
        }

        // Elvis operator: `a ?: b`.
        // On ES2020 targets emit nullish coalescing (`a ?? b`); `a ?: throw X` wraps the throw
        // (a statement, not an expression) in an IIFE. On older V8 targets
        // (useOptionalChaining = false) `??` is unsupported, so emit an ES2017-safe
        // IIFE that evaluates the left side once and falls back via a `== null` check.
        if (e.operationToken == KtTokens.ELVIS) {
            if (expr.useOptionalChaining) {
                return if (e.right is KtThrowExpression) {
                    "$left ?? (() => { $right; })()"
                } else {
                    "$left ?? $right"
                }
            }
            return if (e.right is KtThrowExpression) {
                "((__elvis) => { if (__elvis == null) { $right; } return __elvis; })($left)"
            } else {
                "((__elvis) => __elvis != null ? __elvis : $right)($left)"
            }
        }

        // `in` / `!in`: membership. A Set uses `.has()` (JS Sets have no `.includes` — it would return
        // undefined, making `!in` always true); a List/Array uses `.includes()`. `e.right` is the collection.
        if (op == "in" || op == "!in") {
            val method = if (e.right?.resolvesToSetType() == true) "has" else "includes"
            val test = "$right.$method($left)"
            return if (op == "!in") "!$test" else test
        }

        // Member property assignment: bare `name = rhs` inside a class body
        e.asMemberPropertyAssignment(expr.getOwnerClass())?.let { memberProp ->
            val nativePropName = memberProp.declaredNativeName() ?: memberProp.name ?: left
            return expr.transpileMemberPropertyAssignment(nativePropName, right, context)
        }

        // Range constructors: produce iterable arrays via helper functions.
        when (op) {
            "..", "rangeTo" -> return "ktox_rangeTo($left, $right)"
            "..<", "rangeUntil" -> return "ktox_rangeUntil($left, $right)"
            "until" -> return "ktox_rangeUntil($left, $right)"
            "downTo" -> return "ktox_rangeDownTo($left, $right)"
        }

        // Infix `to`: a Pair is a two-element array in this backend (`.first`/`.second` read
        // `[0]`/`[1]`), so `a to b` is `[a, b]`. Without this the keyword survived VERBATIM
        // wherever a pair was built outside a map constructor — `m + ("a" to 1)`,
        // `listOf(a to b)` — which is a JS SyntaxError, not a silent mis-evaluation.
        if (op == "to") return "[$left, $right]"

        // Collection `+` / `-` / `+=`. Kotlin overloads these on List and Map, but JS applies its
        // NUMERIC/STRING operators to arrays and Maps — `a + b` on two arrays silently produces a
        // comma-joined STRING, and on two Maps `"[object Map][object Map]"`. Neither throws, so the
        // wrongness surfaces far downstream (the Lua backend hit the same class of bug in #79).
        // Both the syntactic constructor shapes (`listOf(...) + x`) and TYPE-resolved operands
        // (`cards + card` on a List-typed property) must route here.
        collectionOperator(e, left, right)?.let { return it }

        // Integer division: Kotlin truncates toward zero, but JS `/` is always floating-point. When both
        // operands are statically integer-typed, truncate (Math.trunc matches Kotlin's toward-zero result).
        if (expr.producesInteger(e.left) && expr.producesInteger(e.right)) {
            if (e.operationToken == KtTokens.DIV) return "Math.trunc($left / $right)"
            if (e.operationToken == KtTokens.DIVEQ) return "$left = Math.trunc($left / $right)"
        }

        return "$left $jsOp $right"
    }

    /**
     * Renders `+`, `-` and `+=` when an operand is a List or a Map, or null when neither is —
     * leaving plain numeric/string operands to the default path.
     *
     * `Array.prototype.concat` matches Kotlin's `plus` exactly for both overloads: an array
     * argument is spliced in element-wise (`List + List`), anything else is appended as one
     * element (`List + element`). Map merge goes through the entry spread, where a duplicate key
     * from the right operand wins — again matching Kotlin. `minus` has no JS counterpart, so it
     * renders as an arrow-IIFE that binds each operand ONCE (the operands may be calls, and
     * naive inlining would evaluate them per element).
     */
    private fun collectionOperator(
        e: KtBinaryExpression,
        left: String,
        right: String,
    ): String? {
        val leftIsMap = e.left.isMapConstructor || e.left?.resolvesToMapType() == true
        val leftIsList = e.left.isListConstructor || e.left?.resolvesToListType() == true
        val rightIsList = e.right.isListConstructor || e.right?.resolvesToListType() == true
        if (!leftIsMap && !leftIsList && !rightIsList) return null

        // A `k to v` right operand is a single Pair — already rendered as one `[k, v]` entry, so
        // it drops in as-is. Any other Map-side operand is itself a sequence of entries and must
        // be spread. Parentheses are common here (`m + ("a" to 1)`), hence the deparenthesize.
        val deparenthesizedRight = KtPsiUtil.deparenthesize(e.right)
        val rightIsPair =
            deparenthesizedRight is KtBinaryExpression && deparenthesizedRight.operationReference.text == "to"
        val mapRight = if (rightIsPair) right else "...$right"

        return when (e.operationToken) {
            KtTokens.PLUS ->
                if (leftIsMap) "new Map([...$left, $mapRight])" else "$left.concat($right)"

            KtTokens.PLUSEQ ->
                if (leftIsMap) "$left = new Map([...$left, $mapRight])" else "$left = $left.concat($right)"

            KtTokens.MINUS -> minusExpr(left, right, leftIsMap, rightIsList)

            KtTokens.MINUSEQ -> "$left = ${minusExpr(left, right, leftIsMap, rightIsList)}"

            else -> null
        }
    }

    /**
     * Kotlin's `minus` removes ALL occurrences when the right operand is a collection, but only
     * the FIRST when it is a single element — hence the two shapes. The Map form drops the given
     * key(s) and rebuilds, since a JS Map is mutable and `minus` must not touch the original.
     */
    private fun minusExpr(
        left: String,
        right: String,
        leftIsMap: Boolean,
        rightIsList: Boolean,
    ): String =
        when {
            leftIsMap && rightIsList ->
                "((__m, __k) => new Map([...__m].filter(([__e]) => !__k.includes(__e))))($left, $right)"

            leftIsMap ->
                "((__m, __k) => new Map([...__m].filter(([__e]) => __e !== __k)))($left, $right)"

            rightIsList ->
                "((__a, __b) => __a.filter((__e) => !__b.includes(__e)))($left, $right)"

            else ->
                "((__a, __b) => { const __i = __a.indexOf(__b); " +
                    "return __i < 0 ? __a.slice() : __a.slice(0, __i).concat(__a.slice(__i + 1)); })($left, $right)"
        }

    /**
     * Whether `and`/`or` is the integer-bitwise overload (→ `&`/`|`) rather than the Boolean logical one
     * (→ `&&`/`||`). Kotlin defines these only on matching integer types (and on Boolean), so a single
     * integer-typed operand disambiguates — and [JsExpressionTranspiler.producesInteger] classifies any
     * expression (call result, qualified/const access, typed or inferred local), not just bare names.
     */
    private fun integerOperand(
        e: KtBinaryExpression,
        expr: JsExpressionTranspiler,
    ): Boolean = expr.producesInteger(e.left) || expr.producesInteger(e.right)
}
