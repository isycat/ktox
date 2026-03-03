package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.isListConstructor
import com.isycat.ktox.core.isMapConstructor
import com.isycat.ktox.core.resolveLocalVariableType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression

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
     * Emits the result of [asExpression] to the writer.
     */
    override fun transpile(
        element: KtBinaryExpression,
        context: TranspilerContext,
    ) {
        context.writer.line(asExpression(element, context))
    }

    /**
     * Transpiles a binary expression and returns its Lua representation.
     * Handles string concatenation, collection operators, and compound assignments.
     *
     * Kotlin: `a + b`
     * Lua: `a + b` (numeric) or `a .. b` (string)
     */
    override fun asExpression(
        e: KtBinaryExpression,
        context: TranspilerContext,
    ): String {
        val expressionTranspiler = context.getTranspiler(KtExpressionTranspiler::class)!!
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
                    resolveCompoundAssignOverload("plusAssign", left, right, e.left)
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

                KtTokens.ELVIS -> {
                    return "($left ~= nil and $left or $right)"
                }

                KtTokens.IN_KEYWORD -> {
                    return transpileInExpression(
                        left,
                        e.right,
                        negated = false,
                        expressionTranspiler,
                        context,
                    )
                }

                KtTokens.NOT_IN -> {
                    return transpileInExpression(left, e.right, negated = true, expressionTranspiler, context)
                }

                else -> {
                    return when (val opText = e.operationReference.text) {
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
            rangeExpression.operationToken == KtTokens.RANGE || opRef == "rangeTo" -> {
                val lo = expressionTranspiler.asExpression(rangeExpression.left, context)
                val hi = expressionTranspiler.asExpression(rangeExpression.right, context)
                "($target >= $lo and $target <= $hi)"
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
