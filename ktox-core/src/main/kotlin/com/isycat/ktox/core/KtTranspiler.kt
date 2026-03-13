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
 *
 * Provides a core default [transpile] implementation that handles the Kotlin-semantic
 * decision for companion objects: their members are always expanded inline into the
 * enclosing scope, regardless of target language.  Non-companion objects are delegated
 * to [transpileObjectDeclaration], which language modules must implement.
 *
 * The core [transpileObjectMembers] utility iterates and dispatches each body declaration
 * via [TranspilerContext.transpileDefault].  Language modules call this from within their
 * [transpileObjectDeclaration] implementation to avoid duplicating AST traversal logic.
 */
interface KtObjectTranspiler : KtElementTranspiler<KtObjectDeclaration> {
    /**
     * Core dispatch: companion objects expand their members into the parent scope
     * (pure Kotlin semantics — identical for every target language); non-companion
     * objects are forwarded to [transpileObjectDeclaration].
     */
    override fun transpile(
        element: KtObjectDeclaration,
        context: TranspilerContext,
    ) {
        if (element.isCompanion()) {
            // Kotlin semantics: companion object members belong to the enclosing class scope.
            transpileObjectMembers(element, context)
        } else {
            transpileObjectDeclaration(element, context)
        }
    }

    /**
     * Transpile a non-companion object (singleton) declaration.
     * Language modules provide the target-specific rendering here (e.g. Lua table,
     * C++ singleton struct).  Use [transpileObjectMembers] to traverse the body.
     */
    fun transpileObjectDeclaration(
        element: KtObjectDeclaration,
        context: TranspilerContext,
    )

    /**
     * Traverse and transpile all body declarations of [element] using the registry.
     *
     * This is a core traversal utility: the decision that body members *need* to be
     * transpiled belongs to the core, not to individual language modules.  Language
     * modules call this within [transpileObjectDeclaration] rather than duplicating the
     * `body.declarations.forEach { context.transpileDefault(it) }` loop.
     */
    fun transpileObjectMembers(
        element: KtObjectDeclaration,
        context: TranspilerContext,
    ) {
        element.body?.declarations?.forEach { context.transpileDefault(it) }
    }
}

/**
 * Specialized interface for Kotlin-to-X function transpilers.
 *
 * Provides a core default [transpile] that handles the Kotlin-semantic decision:
 * if a function is annotated with `@ReplaceReferencesWithLiteral` it should NOT be
 * emitted as a declaration (references to it are inlined at every call site).
 * This check is identical for every target language and therefore lives here in core.
 *
 * Language modules implement [transpileNamedFunction] and receive only functions that
 * genuinely need to be emitted.
 */
interface KtFunctionTranspiler : KtElementTranspiler<KtNamedFunction> {
    /**
     * Core dispatch: skip `@ReplaceReferencesWithLiteral`-annotated functions
     * (Kotlin semantics — the same in every target language) then delegate to
     * [transpileNamedFunction] for target-specific rendering.
     */
    override fun transpile(
        element: KtNamedFunction,
        context: TranspilerContext,
    ) {
        if (element.replaceReferencesWithLiteral() != null) return
        transpileNamedFunction(element, context)
    }

    /**
     * Transpile a named function to the target language.
     *
     * The `@ReplaceReferencesWithLiteral` skip has already been handled by the
     * core [transpile]; implement only the target-specific rendering here.
     */
    fun transpileNamedFunction(
        element: KtNamedFunction,
        context: TranspilerContext,
    )
}

/**
 * Specialized interface for Kotlin-to-X property transpilers.
 *
 * Provides a core default [transpile] that handles the Kotlin-semantic decision:
 * if a property is annotated with `@ReplaceReferencesWithLiteral` it should NOT be
 * emitted as a declaration (references to it are inlined at every call site).
 * This check is identical for every target language and therefore lives here in core.
 *
 * Language modules implement [transpileProperty] and receive only properties that
 * genuinely need to be emitted.
 */
interface KtPropertyTranspiler : KtElementTranspiler<KtProperty> {
    /**
     * Core dispatch: skip `@ReplaceReferencesWithLiteral`-annotated properties
     * (Kotlin semantics — the same in every target language) then delegate to
     * [transpileProperty] for target-specific rendering.
     */
    override fun transpile(
        element: KtProperty,
        context: TranspilerContext,
    ) {
        if (element.replaceReferencesWithLiteral() != null) return
        transpileProperty(element, context)
    }

    /**
     * Transpile a property declaration to the target language.
     *
     * The `@ReplaceReferencesWithLiteral` skip has already been handled by the
     * core [transpile]; implement only the target-specific rendering here.
     */
    fun transpileProperty(
        element: KtProperty,
        context: TranspilerContext,
    )
}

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
