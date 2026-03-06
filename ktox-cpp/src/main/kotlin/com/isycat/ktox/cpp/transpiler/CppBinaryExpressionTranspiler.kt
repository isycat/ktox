package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.resolveLocalVariableType
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtThisExpression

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
            "?:" -> {
                // Elvis operator: a ?: b → std::optional → value_or, or ternary for pointer/value
                // For std::optional (nullable types): left.value_or(right)
                "$left.value_or($right)"
            }
            else -> {
                // Check for user-defined infix functions (member or top-level)
                val fileTranspiler = expr.fileTranspilerRef
                val operatorOverloadClasses = fileTranspiler?.operatorOverloadClasses ?: emptyMap()
                val varType = when (val lhs = e.left) {
                    is KtNameReferenceExpression -> lhs.resolveLocalVariableType(lhs.getReferencedName())
                    is KtThisExpression -> "this"
                    else -> null
                }
                if (varType != null && op in (operatorOverloadClasses[varType] ?: emptySet())) {
                    // User-defined infix member function: a infixFn b → a.infixFn(b)
                    "$left.$op($right)"
                } else {
                    // Top-level infix function or unknown operator
                    "$op($left, $right)"
                }
            }
        }
    }
}
