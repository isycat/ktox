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
     * When `true`, members of a non-companion `object` emit CLASS-style (method shorthand
     * without object-literal commas). Override transpilers that wrap an object's members in a
     * class construct set this around their member delegation; the value is file-level state
     * (see [KtFileTranspiler.objectMembersEmitClassStyle]) so it survives the fresh-context
     * re-entry of `transpileDefault`. The default accessors make it a no-op for backends whose
     * member syntax does not differ.
     */
    var objectMembersEmitClassStyle: Boolean
        get() = false
        set(value) {}

    /**
     * Returns a transpiler instance for the given transpiler class.
     * Implementations should cache instances for efficiency.
     */
    fun <T : KtElementTranspiler<*>> getTranspiler(transpilerClass: KClass<T>): T?

    /**
     * Look up any annotation-driven [KtClassTranspiler] override registered on the
     * class named [callee] in the current source set.
     *
     * Used by [KtExpressionTranspiler.transpileCall] to delegate constructor call
     * transpilation to a specialized class transpiler (an engine-class annotation) before
     * falling back to [KtExpressionTranspiler.transpileConstructorCall].
     *
     * Returns the overriding [KtClassTranspiler], or `null` if none is registered.
     */
    fun findClassTranspilerOverride(callee: String): KtClassTranspiler?

    /**
     * The annotation-driven [KtObjectTranspiler] registered on [declaration] (on it or a supertype), or `null` when the
     * object is the language's own. Used where the program reads the object as a value
     * ([KtObjectTranspiler.transpileObjectValue]).
     */
    fun findObjectTranspilerOverride(declaration: org.jetbrains.kotlin.psi.KtObjectDeclaration): KtObjectTranspiler?

    /**
     * Create a new context that writes to [writer] and uses [expressionTranspiler].
     */
    fun makeInner(
        writer: TranspilerWriter,
        expressionTranspiler: KtExpressionTranspiler,
    ): TranspilerContext
}
