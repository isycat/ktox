package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.asMemberPropertyAssignment
import com.isycat.ktox.core.nativeName
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression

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
        val jsOp =
            when (op) {
                "==" -> "==="
                "!=" -> "!=="
                "===" -> "==="
                "!==" -> "!=="
                else -> op
            }

        val left = e.left?.let { expr.asExpression(it, context) } ?: ""

        // Elvis operator: `a ?: b` → `a ?? b` (nullish coalescing)
        if (e.operationToken == KtTokens.ELVIS) {
            return "$left ?? $right"
        }

        // `in` operator: `x in collection` → `collection.includes(x)` or `collection.has(x)`
        if (op == "in") {
            return "$right.includes($left)"
        }
        if (op == "!in") {
            return "!$right.includes($left)"
        }

        // Member property assignment: bare `name = rhs` inside a class body
        e.asMemberPropertyAssignment(expr.getOwnerClass())?.let { memberProp ->
            val nativePropName = memberProp.nativeName() ?: memberProp.name ?: left
            return expr.transpileMemberPropertyAssignment(nativePropName, right, context)
        }

        // Range constructors: produce iterable arrays via helper functions.
        when (op) {
            "..", "rangeTo" -> return "ktox_rangeTo($left, $right)"
            "..<", "rangeUntil" -> return "ktox_rangeUntil($left, $right)"
            "until" -> return "ktox_rangeUntil($left, $right)"
            "downTo" -> return "ktox_rangeDownTo($left, $right)"
        }

        return "$left $jsOp $right"
    }
}
