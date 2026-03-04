package com.isycat.ktox.core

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
