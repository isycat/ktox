package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.asMemberPropertyAssignment
import com.isycat.ktox.core.nativeName
import com.isycat.ktox.core.resolvePropertyAccess
import com.isycat.ktox.core.resolveNativeName
import com.isycat.ktox.core.resolveNativeNameFromClasspath
import com.isycat.ktox.core.resolveLocalVariableType
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtThisExpression

class CppBinaryExpressionTranspiler : KtBinaryExpressionTranspiler {

    override fun transpile(element: KtBinaryExpression, context: TranspilerContext) {
        context.writer.line("${asExpression(element, context)};")
    }

    override fun asExpression(e: KtBinaryExpression, context: TranspilerContext): String {
        val expr = context.expressionTranspiler as? CppExpressionTranspiler ?: return e.text
        val op = e.operationReference.text
        val right = e.right?.let { expr.asExpression(it, context) } ?: ""

        // Handle assignment to a property that has an explicit setter.
        // `receiver.prop = value` → `receiver.setProp(value)`
        if (op == "=") {
            val lhsExpr = e.left
            if (lhsExpr is KtDotQualifiedExpression) {
                val selector = lhsExpr.selectorExpression
                if (selector is KtNameReferenceExpression) {
                    val propName = selector.getReferencedName()
                    val receiverExpr = lhsExpr.receiverExpression
                    val receiverType = (receiverExpr as? KtNameReferenceExpression)?.let {
                        receiverExpr.resolveLocalVariableType(it.getReferencedName())
                    } ?: (receiverExpr as? KtThisExpression)?.let {
                        expr.getOwnerClass()?.name
                    }
                    val receiverFqn = if (receiverType != null) {
                        expr.fileTranspilerRef.let { ft ->
                            val imports = ft.file.importDirectives
                            val imported = imports.find { it.importedFqName?.shortName()?.asString() == receiverType }
                            imported?.importedFqName?.asString() ?: if (ft.file.packageFqName.asString().isNotEmpty()) "${ft.file.packageFqName.asString()}.$receiverType" else receiverType
                        } ?: receiverType
                    } else null

                    val resolved = expr.resolveSourceSymbol(propName)
                    val access = resolvePropertyAccess(resolved, propName, receiverFqn, isSetter = true)
                    
                    val sep = if (receiverExpr is KtThisExpression || receiverExpr.text == "this") "->" else "."
                    
                    if (access.isFunctionCall) {
                        val receiverStr = expr.asExpression(receiverExpr, context)
                        return "$receiverStr$sep${access.name}($right)"
                    }
                    
                    if (propName in expr.fileTranspilerRef.settablePropertyNames) {
                        val receiverStr = expr.asExpression(receiverExpr, context)
                        val setterName = "set${propName.replaceFirstChar { it.uppercaseChar() }}"
                        return "$receiverStr$sep$setterName($right)"
                    }
                }
            }
            // Core utility: bare member property assignment in class body (e.g. `name = v` in an
            // init block where `name` is a non-local member property of the owning class).
            e.asMemberPropertyAssignment(expr.getOwnerClass())?.let { memberProp ->
                val nativePropName = memberProp.nativeName() ?: memberProp.name
                    ?: e.left?.let { expr.asExpression(it, context) } ?: ""
                return expr.transpileMemberPropertyAssignment(nativePropName, right, context)
            }
        }

        val left = e.left?.let { expr.asExpression(it, context) } ?: ""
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
                // Elvis operator: a ?: b → value_or() for std::optional (the C++ representation
                // of Kotlin nullable types). Non-optional pointer handling is not implemented.
                "$left.value_or($right)"
            }
            else -> {
                // For alphabetic operators: check if this is a user-defined infix function.
                // Non-alphabetic operators not in the explicit cases above fall through to
                // standard infix notation to avoid invalid C++ function-call syntax.
                if (op.any { it.isLetter() || it == '_' }) {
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
                        // Top-level infix function: a infixFn b → infixFn(a, b)
                        "$op($left, $right)"
                    }
                } else {
                    // Unknown symbol operator → standard infix notation
                    "$left $op $right"
                }
            }
        }
    }
}
