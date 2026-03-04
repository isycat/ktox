package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtElement
import kotlin.reflect.KClass

/**
 * Provides access to the transpilation environment and utilities.
 */
interface TranspilerContext {
    val writer: TranspilerWriter
    val expressionTranspiler: KtExpressionTranspiler

    /**
     * Whether a `fun main()` was encountered during transpilation.
     */
    val hasMain: Boolean

    /**
     * Lower an arbitrary Kotlin element into its target language representation.
     */
    fun expression(element: KtElement?): String

    /**
     * Transpiles an arbitrary [KtElement] using the file transpiler's registry.
     */
    fun transpileDefault(element: KtElement)

    /**
     * Returns a transpiler instance for the given transpiler class.
     * Implementations should cache instances for efficiency.
     */
    fun <T : KtElementTranspiler<*>> getTranspiler(transpilerClass: KClass<T>): T?

    /**
     * Create a new context that writes to [writer] and uses [expressionTranspiler].
     */
    fun makeInner(
        writer: TranspilerWriter,
        expressionTranspiler: KtExpressionTranspiler,
    ): TranspilerContext
}
