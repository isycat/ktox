package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty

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
    override fun transpile(
        element: KtClass,
        context: TranspilerContext,
    ) {
        when {
            element.isInterface() -> transpileInterfaceDeclaration(element, context)
            element.isEnum() -> transpileEnumClassDeclaration(element, context)
            else -> transpileClassDeclaration(element, context)
        }
    }

    /**
     * Transpile a standard class declaration.
     */
    fun transpileClassDeclaration(
        cls: KtClass,
        context: TranspilerContext,
    )

    /**
     * Transpile an interface declaration.
     */
    fun transpileInterfaceDeclaration(
        iface: KtClass,
        context: TranspilerContext,
    )

    /**
     * Transpile an enum class declaration.
     */
    fun transpileEnumClassDeclaration(
        enum: KtClass,
        context: TranspilerContext,
    )

    /**
     * Transpile a constructor call for a class that uses this transpiler.
     * Returns the target code for the call as an expression string.
     */
    fun transpileConstructorCall(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String

    /**
     * Traverse and transpile all eligible body declarations of [cls] using the registry.
     *
     * This is a core traversal utility: the decision that [KtNamedFunction], [KtProperty],
     * [KtObjectDeclaration], and nested [KtClass] members *need* to be transpiled belongs to
     * the core, not to individual language modules.  Language modules call this from
     * [transpileClassDeclaration] instead of duplicating the member-type filter and the
     * `context.transpileDefault(member)` loop.
     */
    fun transpileBodyDeclarations(
        cls: KtClass,
        context: TranspilerContext,
    ) {
        cls.body?.declarations?.forEach { member ->
            when (member) {
                is KtNamedFunction,
                is KtProperty,
                is KtObjectDeclaration,
                is KtClass,
                -> context.transpileDefault(member)
            }
        }
    }
}
