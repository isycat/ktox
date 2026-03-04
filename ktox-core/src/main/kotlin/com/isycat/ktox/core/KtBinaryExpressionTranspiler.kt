package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtBinaryExpression

/**
 * Specialized interface for transpiling Kotlin binary expressions.
 */
interface KtBinaryExpressionTranspiler : KtElementTranspiler<KtBinaryExpression> {
    /**
     * Transpiles a binary expression and returns its target language representation as a string.
     * Example: `a + b`
     */
    fun asExpression(
        e: KtBinaryExpression,
        context: TranspilerContext,
    ): String
}
