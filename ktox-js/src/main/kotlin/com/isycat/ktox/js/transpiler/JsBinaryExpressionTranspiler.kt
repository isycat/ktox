package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.asMemberPropertyAssignment
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.resolvesToSetType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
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

        // Integer division: Kotlin truncates toward zero, but JS `/` is always floating-point. When both
        // operands are statically integer-typed, truncate (Math.trunc matches Kotlin's toward-zero result).
        if (expr.producesInteger(e.left) && expr.producesInteger(e.right)) {
            if (e.operationToken == KtTokens.DIV) return "Math.trunc($left / $right)"
            if (e.operationToken == KtTokens.DIVEQ) return "$left = Math.trunc($left / $right)"
        }

        return "$left $jsOp $right"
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
