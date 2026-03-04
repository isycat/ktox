package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.isListConstructor
import com.isycat.ktox.core.isMapConstructor
import com.isycat.ktox.core.resolveLocalVariableType
import com.isycat.ktox.core.KotlinMetadata
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.*
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtThisExpression

/**
 * Lua-specific implementation for transpiling Kotlin binary expressions.
 * Handles arithmetic, comparison, logical, assignment, and custom operators.
 */
class LuaBinaryExpressionTranspiler(
    private val extensionFunctions: Map<String, String>,
    private val operatorOverloadClasses: Map<String, Set<String>>,
) : KtBinaryExpressionTranspiler {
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
        val expressionTranspiler = context.getTranspiler(KtExpressionTranspiler::class)!!
        
        // Handle set operator overload if this is an assignment to an array access
        if (e.operationToken == KtTokens.EQ) {
            val leftExpr = e.left
            if (leftExpr is KtArrayAccessExpression) {
                val arrayExpr = leftExpr.arrayExpression
                val varType = (arrayExpr as? KtNameReferenceExpression)?.let { ref ->
                    ref.resolveLocalVariableType(ref.getReferencedName())
                } ?: (arrayExpr as? KtThisExpression)?.let { "this" }
                
                // Also check property on 'this'
                val resolvedVarType = varType ?: if (arrayExpr is KtNameReferenceExpression) {
                    val ownerClass = (expressionTranspiler as? LuaExpressionTranspiler)?.getOwnerClass()
                    val thisType = ownerClass?.name
                    if (thisType != null) {
                        ownerClass.declarations.filterIsInstance<KtProperty>()
                            .find { it.name == arrayExpr.getReferencedName() }
                            ?.let { prop ->
                                val typeText = prop.typeReference?.text ?: (prop.initializer as? KtCallExpression)?.calleeExpression?.text
                                typeText?.substringBefore("<")?.substringBefore("?")?.trim()
                            }
                    } else null
                } else null

                if (resolvedVarType != null && "set" in (operatorOverloadClasses[resolvedVarType] ?: emptySet())) {
                    val arr = expressionTranspiler.asExpression(arrayExpr, context)
                    val indices = leftExpr.indexExpressions.joinToString(", ") { expressionTranspiler.asExpression(it, context) }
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
                    // Kotlin uses `+` for both numeric addition and string concatenation.
                    // Lua uses `..` for string concatenation.
                    if (e.left is KtStringTemplateExpression || e.right is KtStringTemplateExpression) {
                        return "$left .. $right"
                    }
                    // Handle collection/map addition via ktox helpers.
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
                    return "$left = $right"
                }

                KtTokens.PLUSEQ -> {
                    val methodName = KotlinMetadata.COMPOUND_ASSIGN_MAP[e.operationReference.text] ?: "plusAssign"
                    resolveCompoundAssignOverload(methodName, left, right, e.left)
                        ?.let { return it }
                    val rhs = e.right
                    return when {
                        rhs is KtBinaryExpression && rhs.operationReference.text == "to" -> {
                            "$left = ktox_mapPlus($left, $right)"
                        }

                        rhs.isMapConstructor -> {
                            "$left = ktox_mapPlus($left, $right)"
                        }

                        rhs.isListConstructor -> {
                            "$left = ktox_plus($left, $right)"
                        }

                        else -> {
                            "$left = ktox_plusAssign($left, $right)"
                        }
                    }
                }

                KtTokens.MINUSEQ, KtTokens.MULTEQ, KtTokens.DIVEQ, KtTokens.PERCEQ -> {
                    val methodName = KotlinMetadata.COMPOUND_ASSIGN_MAP[e.operationReference.text]
                    if (methodName != null) {
                        resolveCompoundAssignOverload(methodName, left, right, e.left)
                            ?.let { return it }
                    }
                    return when (e.operationToken) {
                        KtTokens.MINUSEQ -> "$left = ktox_minusAssign($left, $right)"
                        KtTokens.MULTEQ -> "$left = $left * $right"
                        KtTokens.DIVEQ -> "$left = $left / $right"
                        KtTokens.PERCEQ -> "$left = $left % $right"
                        else -> "$left = $left ${e.operationReference.text.removeSuffix("=")} $right"
                    }
                }

                KtTokens.RANGE, KtTokens.RANGE_UNTIL -> {
                    val methodName = KotlinMetadata.BINARY_OPERATOR_MAP[e.operationReference.text] ?: "rangeTo"
                    resolveCompoundAssignOverload(methodName, left, right, e.left)
                        ?.let { return it }
                    return if (methodName == "rangeTo") "{$left, $right}" else "ktox_rangeUntil($left, $right)"
                }

                KtTokens.ELVIS -> {
                    return "($left ~= nil and $left or $right)"
                }

                KtTokens.IN_KEYWORD, KtTokens.NOT_IN -> {
                    val methodName = KotlinMetadata.BINARY_OPERATOR_MAP[e.operationReference.text] ?: "contains"
                    val overload = resolveCompoundAssignOverload(methodName, right, left, e.right)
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
                        "rangeUntil" -> {
                            resolveCompoundAssignOverload("rangeUntil", left, right, e.left)
                                ?: resolveCompoundAssignOverload("rangeUntil", left, right, e.right)
                                ?: "ktox_rangeUntil($left, $right)"
                        }

                        "step" -> {
                            "$left, $right"
                        }

                        "to" -> {
                            "{$left, $right}"
                        }

                        "xor" -> {
                            "$left ~ $right"
                        }

                        "and" -> {
                            "$left & $right"
                        }

                        "or" -> {
                            "$left | $right"
                        }

                        "shl" -> {
                            "$left << $right"
                        }

                        "shr", "ushr" -> {
                            "$left >> $right"
                        }

                        "zip" -> {
                            "ktox_zip($left, $right)"
                        }

                        "matches" -> {
                            "ktox_matches($left, $right)"
                        }

                        else -> {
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
     * defines `operator fun [methodName]`.
     */
    fun resolveCompoundAssignOverload(
        methodName: String,
        left: String,
        right: String,
        lhs: KtExpression?,
    ): String? {
        if (operatorOverloadClasses.isEmpty()) return null
        val varType = if (lhs is KtNameReferenceExpression) {
            lhs.resolveLocalVariableType(lhs.getReferencedName())
        } else if (lhs is KtThisExpression) {
            "this"
        } else {
            null
        }
        if (varType == null) return null
        val ops = operatorOverloadClasses[varType] ?: emptySet()
        if (methodName !in ops) return null
        return "$left:$methodName($right)"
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
            rangeExpression.operationToken == KtTokens.RANGE || rangeExpression.operationToken == KtTokens.RANGE_UNTIL || opRef == "rangeTo" || opRef == "rangeUntil" -> {
                val lo = expressionTranspiler.asExpression(rangeExpression.left, context)
                val hi = expressionTranspiler.asExpression(rangeExpression.right, context)
                if (rangeExpression.operationToken == KtTokens.RANGE_UNTIL || opRef == "rangeUntil") {
                    "($target >= $lo and $target < $hi)"
                } else {
                    "($target >= $lo and $target <= $hi)"
                }
            }

            opRef == "until" -> {
                val lo = expressionTranspiler.asExpression(rangeExpression.left, context)
                val hi = expressionTranspiler.asExpression(rangeExpression.right, context)
                "($target >= $lo and $target < $hi)"
            }

            opRef == "downTo" -> {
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
