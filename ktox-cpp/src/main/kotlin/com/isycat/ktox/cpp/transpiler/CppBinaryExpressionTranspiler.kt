package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtBinaryExpression

class CppBinaryExpressionTranspiler : KtBinaryExpressionTranspiler {

    override fun transpile(element: KtBinaryExpression, context: TranspilerContext) {
        context.writer.line("${asExpression(element, context)};")
    }

    override fun asExpression(e: KtBinaryExpression, context: TranspilerContext): String {
        val expr = context.expressionTranspiler as? CppExpressionTranspiler ?: return e.text
        val left = e.left?.let { expr.asExpression(it, context) } ?: ""
        val right = e.right?.let { expr.asExpression(it, context) } ?: ""
        val op = e.operationReference.text
        return when (op) {
            "==", "!=" -> "$left $op $right"
            "===", "!==" -> "$left ${if (op == "===") "==" else "!="} $right"
            "&&", "||" -> "$left $op $right"
            "+", "-", "*", "/", "%" -> "$left $op $right"
            "<", ">", "<=", ">=" -> "$left $op $right"
            "=", "+=", "-=", "*=", "/=", "%=" -> "$left $op $right"
            ".." -> "ktox::range($left, $right)"
            "..<" -> "ktox::range_until($left, $right)"
            "to" -> "std::make_pair($left, $right)"
            "in" -> "ktox::contains($right, $left)"
            "!in" -> "!ktox::contains($right, $left)"
            "and" -> "$left & $right"
            "or" -> "$left | $right"
            "xor" -> "$left ^ $right"
            "shl" -> "$left << $right"
            "shr" -> "$left >> $right"
            "ushr" -> "static_cast<uint64_t>($left) >> $right"
            else -> "$left $op $right"
        }
    }
}
