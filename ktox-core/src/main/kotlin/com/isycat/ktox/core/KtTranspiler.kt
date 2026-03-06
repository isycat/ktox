package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty

/**
 * Base interface for all specialized Kotlin-to-X element transpilers.
 *
 * @param T The specific type of [KtElement] this transpiler handles.
 */
interface KtElementTranspiler<T : KtElement> {
    /**
     * Transpiles [element] to the target language using [context].
     */
    fun transpile(
        element: T,
        context: TranspilerContext,
    )
}

/**
 * Specialized interface for Kotlin-to-X object transpilers.
 */
interface KtObjectTranspiler : KtElementTranspiler<KtObjectDeclaration>

/**
 * Specialized interface for Kotlin-to-X function transpilers.
 */
interface KtFunctionTranspiler : KtElementTranspiler<KtNamedFunction>

/**
 * Specialized interface for Kotlin-to-X property transpilers.
 */
interface KtPropertyTranspiler : KtElementTranspiler<KtProperty>

/**
 * Specialized interface for Kotlin-to-X anonymous initializer (`init {}` block) transpilers.
 */
interface KtAnonymousInitializerTranspiler : KtElementTranspiler<KtAnonymousInitializer>

/**
 * Default core implementation of [KtAnonymousInitializerTranspiler].
 *
 * Expands the `init {}` block's body inline by delegating each statement back to the
 * registry via [TranspilerContext.transpileDefault]. This is pure Kotlin semantics:
 * the statements in an `init {}` block are executed as part of construction.
 * Language-specific modules may register their own override via [KtFileTranspiler.transpilerDefaults]
 * if they need different behaviour, but in most cases this default is sufficient.
 */
object KtDefaultAnonymousInitializerTranspiler : KtAnonymousInitializerTranspiler {
    override fun transpile(
        element: KtAnonymousInitializer,
        context: TranspilerContext,
    ) {
        (element.body as? KtBlockExpression)
            ?.statements
            ?.forEach { context.transpileDefault(it) }
    }
}
