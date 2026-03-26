package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KotlinInfix
import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KotlinMetadata.BITWISE_AND_OR_TYPES
import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.asMemberPropertyAssignment
import com.isycat.ktox.core.isListConstructor
import com.isycat.ktox.core.isMapConstructor
import com.isycat.ktox.core.nativeName
import com.isycat.ktox.core.resolveArrayReceiverType
import com.isycat.ktox.core.resolveLocalVariableType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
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

        // Handle set operator overload if this is an assignment to an array access
        if (e.operationToken == KtTokens.EQ) {
            val leftExpr = e.left
            if (leftExpr is KtArrayAccessExpression) {
                val arrayExpr = leftExpr.arrayExpression
                val ownerClass = expressionTranspiler.getOwnerClass()
                val resolvedVarType = leftExpr.resolveArrayReceiverType(ownerClass)

                if (resolvedVarType != null && "set" in (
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
                    // Note: qualified-property assignments with a function setter are intercepted
                    // by the core's KtExpressionTranspiler.transpileBinary BEFORE this method is
                    // called, via the resolveQualifiedPropertyAccess / transpileQualifiedPropertyAssignment
                    // hooks implemented in LuaExpressionTranspiler. Only field-access assignments
                    // and bare member-property assignments (init blocks) reach here.

                    // Core utility: bare member property assignment (e.g. `name = "Potato"` in init
                    // block where `name` is a non-local member property of the owning class).
                    e.asMemberPropertyAssignment(expressionTranspiler.getOwnerClass())?.let { memberProp ->
                        val nativePropName = memberProp.nativeName() ?: memberProp.name ?: left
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
                    resolveCompoundAssignOverload(methodName, left, right, e.left, context)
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

                        else -> {
                            "$left = ktox_plusAssign($left, $right)"
                        }
                    }
                }

                KtTokens.MINUSEQ, KtTokens.MULTEQ, KtTokens.DIVEQ, KtTokens.PERCEQ -> {
                    val methodName = KotlinMetadata.COMPOUND_ASSIGN_MAP[e.operationReference.text]
                    if (methodName != null) {
                        resolveCompoundAssignOverload(methodName, left, right, e.left, context)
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
                    val methodName =
                        KotlinMetadata.BINARY_OPERATOR_MAP[e.operationReference.text] ?: KotlinInfix.RANGE_TO
                    resolveCompoundAssignOverload(methodName, left, right, e.left, context)
                        ?.let { return it }
                    return if (methodName ==
                        KotlinInfix.RANGE_TO
                    ) {
                        "{$left, $right}"
                    } else {
                        "ktox_rangeUntil($left, $right)"
                    }
                }

                KtTokens.ELVIS -> {
                    return "ktox_elvis($left, $right)"
                }

                KtTokens.IN_KEYWORD, KtTokens.NOT_IN -> {
                    val methodName =
                        KotlinMetadata.BINARY_OPERATOR_MAP[e.operationReference.text] ?: KotlinInfix.CONTAINS
                    val overload = resolveCompoundAssignOverload(methodName, right, left, e.right, context)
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
                            "$left ~ $right"
                        }

                        KotlinInfix.AND -> {
                            val leftType =
                                (e.left as? KtNameReferenceExpression)?.let {
                                    it.resolveLocalVariableType(it.getReferencedName())
                                }
                            if (leftType in BITWISE_AND_OR_TYPES) {
                                "$left & $right"
                            } else {
                                "$left and $right"
                            }
                        }

                        KotlinInfix.OR -> {
                            val leftType =
                                (e.left as? KtNameReferenceExpression)?.let {
                                    it.resolveLocalVariableType(it.getReferencedName())
                                }
                            if (leftType in BITWISE_AND_OR_TYPES) {
                                "$left | $right"
                            } else {
                                "$left or $right"
                            }
                        }

                        KotlinInfix.SHL -> {
                            "$left << $right"
                        }

                        KotlinInfix.SHR, KotlinInfix.USHR -> {
                            "$left >> $right"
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
                            if (varType != null &&
                                opText in (operatorOverloadClasses[varType] ?: emptySet())
                            ) {
                                // Infix member method dispatch: a:method(b)
                                val nativeName =
                                    expressionTranspiler.resolveCallNativeName(opText, e.left) ?: opText
                                "$left:$nativeName($right)"
                            } else {
                                // Top-level infix function (possibly mapped to a Lua name)
                                // or unknown: fallback to free function call.
                                val nativeName =
                                    expressionTranspiler.resolveCallNativeName(opText, null)
                                        ?: primitiveExtensionFunctions[opText]
                                        ?: opText
                                "$nativeName($left, $right)"
                            }
                        }
                    }
                }
            }
        return "$left $op $right"
    }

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
        val expressionTranspiler = context.expressionTranspiler
        val nativeName = expressionTranspiler.resolveCallNativeName(methodName, lhs) ?: methodName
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
