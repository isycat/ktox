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
        inline: Inline,
    ): String

    /**
     * Renders the when subject and returns the expression branch conditions compare against.
     *
     * A subject VARIABLE (`when (val x = f())`) is a declaration, not an expression: it
     * renders as an ordinary local through the language's statement path, and the when
     * reads the bound name. Emitters must source their subject here — handing the raw
     * subjectExpression (a KtProperty in the bound form) to asExpression dies as an
     * unsupported construct. Call it with the context whose writer owns the when body
     * (the IIFE's inner context on the expression path) so the binding lands in scope.
     *
     * The binding is emitted in the enclosing emitted scope while Kotlin scopes it to the
     * when — a later same-name local in the same Kotlin block is legal Kotlin but collides
     * loudly at load/compile time in JS/C++.
     */
    fun transpileSubject(
        e: KtWhenExpression,
        context: TranspilerContext,
    ): String? {
        val subjectVariable = e.subjectVariable
        if (subjectVariable != null) {
            context.expressionTranspiler.transpileLocalProperty(subjectVariable, context)
            return checkNotNull(subjectVariable.name) { "when subject variable has no name" }
        }
        return e.subjectExpression?.let { context.expressionTranspiler.asExpression(it, context) }
    }
}
