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
     * Resolves the target-language name from `@NativeName` (if present) **before** delegating
     * to the language-specific method, so language modules never need to inspect `@NativeName`.
     */
    override fun transpile(
        element: KtClass,
        context: TranspilerContext,
    ) {
        // ktox-core resolves @NativeName BEFORE calling language module methods.
        val name = element.nativeName() ?: element.name ?: return
        when {
            element.isInterface() -> transpileInterfaceDeclaration(element, name, context)
            element.isEnum() -> transpileEnumClassDeclaration(element, name, context)
            else -> transpileClassDeclaration(element, name, context)
        }
    }

    /**
     * Transpile a standard class declaration.
     *
     * [name] is the already-resolved target-language name (honoring `@NativeName`).
     * Language modules must not call `nativeName()` / `resolveNativeName()` on [cls]
     * for the class name itself — use [name] directly.
     */
    fun transpileClassDeclaration(
        cls: KtClass,
        name: String,
        context: TranspilerContext,
    )

    /**
     * Transpile an interface declaration.
     *
     * [name] is the already-resolved target-language name (honoring `@NativeName`).
     */
    fun transpileInterfaceDeclaration(
        iface: KtClass,
        name: String,
        context: TranspilerContext,
    )

    /**
     * Transpile an enum class declaration.
     *
     * [name] is the already-resolved target-language name (honoring `@NativeName`).
     */
    fun transpileEnumClassDeclaration(
        enum: KtClass,
        name: String,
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
