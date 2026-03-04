package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtWhenExpression

/**
 * Specialized interface for transpiling Kotlin when expressions.
 */
interface KtWhenTranspiler : KtElementTranspiler<KtWhenExpression> {
    /**
     * Transpiles a when expression and returns its target language representation as a string.
     * Example: `when(x) { 1 -> "one" }`
     */
    fun transpile(
        e: KtWhenExpression,
        context: TranspilerContext,
        inline: Boolean,
    ): String
}
