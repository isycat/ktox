package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtElement

/**
 * A target-agnostic interface for emitting code from a transpiler.
 */
interface TranspilerWriter {
    /** The current source line being transpiled. Used for source mapping. */
    var sourceLineHint: Int?

    /** Emit a line of code. If [text] is empty, emits a newline. */
    fun line(text: String = "")

    /**
     * Start a code block with the given header.
     * The writer should handle indentation increase.
     */
    fun beginBlock(header: String)

    /**
     * End a code block with the given footer.
     * The writer should handle indentation decrease.
     */
    fun endBlock(footer: String)

    /** Manual indentation control. */
    fun indent()
    fun dedent()
}

/**
 * Provides access to the transpilation environment and utilities.
 */
interface TranspilerContext {
    val writer: TranspilerWriter

    /**
     * Lower an arbitrary Kotlin element into its target language representation.
     */
    fun expr(element: org.jetbrains.kotlin.psi.KtElement?): String

    /**
     * Transpiles an arbitrary [KtElement] using default logic.
     */
    fun transpileDefault(element: org.jetbrains.kotlin.psi.KtElement)

    /**
     * Returns a transpiler instance for the given transpiler class.
     * Implementations should cache instances for efficiency.
     */
    fun <T : KtElementTranspiler<*>> getTranspiler(transpilerClass: kotlin.reflect.KClass<T>): T?
}

/**
 * Base interface for all specialized Kotlin-to-X element transpilers.
 *
 * @param T The specific type of [KtElement] this transpiler handles.
 */
interface KtElementTranspiler<T : KtElement> {

    /**
     * Transpile the given [element].
     * Emits code directly to the [context]'s writer.
     */
    fun transpile(element: T, context: TranspilerContext)
}

/**
 * Specialized interface for Kotlin-to-X class transpilers.
 *
 * Extends [KtElementTranspiler] for [KtClass] elements, and adds support
 * for overriding constructor call sites for the class.
 */
interface KtClassTranspiler : KtElementTranspiler<KtClass> {

    /**
     * Transpile a class declaration.
     * Delegates to [transpileClassDeclaration].
     */
    override fun transpile(element: KtClass, context: TranspilerContext) {
        when {
            element.isInterface() -> transpileInterfaceDeclaration(element, context)
            element.isEnum() -> transpileEnumClassDeclaration(element, context)
            else -> transpileClassDeclaration(element, context)
        }
    }

    /**
     * Transpile a standard class declaration.
     */
    fun transpileClassDeclaration(cls: KtClass, context: TranspilerContext)

    /**
     * Transpile an interface declaration.
     */
    fun transpileInterfaceDeclaration(iface: KtClass, context: TranspilerContext)

    /**
     * Transpile an enum class declaration.
     */
    fun transpileEnumClassDeclaration(enum: KtClass, context: TranspilerContext)

    /**
     * Transpile a constructor call for a class that uses this transpiler.
     * Returns the target code for the call as an expression string.
     */
    fun transpileConstructorCall(call: KtCallExpression, context: TranspilerContext): String
}
