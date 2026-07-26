package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty

/**
 * Specialized interface for Kotlin-to-X class transpilers.
 *
 * Extends [KtClassOrObjectTranspiler] (the shared supertype for class and object transpilers)
 * and [KtElementTranspiler] for [KtClass] elements, and adds support for overriding
 * constructor call sites for the class.
 */
interface KtClassTranspiler : KtElementTranspiler<KtClass>, KtClassOrObjectTranspiler {
    /**
     * Transpile a class declaration.
     * Resolves the target-language name from `@NativeName` (if present) **before** delegating
     * to the language-specific method, so language modules never need to inspect `@NativeName`.
     *
     * When `@NativeName` is present with `transpileBehavior = NONE` (the default), the class
     * definition is suppressed entirely — the native class is assumed to already exist in the
     * target environment.  References to the class (e.g. constructor calls) still use the
     * native name.
     */
    override fun transpile(
        element: KtClass,
        context: TranspilerContext,
    ) {
        // ktox-core resolves @NativeName BEFORE calling language module methods.
        if (element.isDefinitionSuppressed()) return
        val name = element.nativeName() ?: element.name ?: return
        // Classes, enums AND interfaces emit FLAT globals — nested/private scoping is erased, so a
        // second declaration with the same name ANYWHERE in the source set silently clobbers the
        // first at require time (KTOX-ISSUES #12). Interfaces joined the global namespace with #175
        // (a file-local interface table is invisible to cross-file `is` checks), so the same rule
        // applies to them. Reject loudly until declarations get real lexical scoping.
        element
            .findEmittedClassNameCollision(name) { context.expressionTranspiler.resolveSourceSymbols(it) }
            ?.let { other ->
                throw KtoxUnsupportedException.forCollidingClassNames(element, name, other)
            }
        when {
            element.isInterface() -> transpileInterfaceDeclaration(element, name, context)
            element.isEnum() -> transpileEnumClassDeclaration(element, name, context)
            else -> transpileClassDeclaration(element, name, context)
        }
    }

    /**
     * Bridge from [KtClassOrObjectTranspiler] to [KtElementTranspiler]`<KtClass>`.
     * Invoked when this transpiler is used as an annotation override for a [KtClass] element
     * via the shared [KtClassOrObjectTranspiler] interface.
     */
    override fun transpile(
        element: KtClassOrObject,
        context: TranspilerContext,
    ) {
        if (element is KtClass) transpile(element, context)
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
     *
     * Delegates to the [KtClassOrObjectTranspiler] overload which accepts [KtClassOrObject].
     * The explicit upcast is required to select that overload; without it the Kotlin compiler
     * would resolve to this same method (more specific) and recurse infinitely.
     */
    fun transpileBodyDeclarations(
        cls: KtClass,
        context: TranspilerContext,
    ) {
        transpileBodyDeclarations(cls as KtClassOrObject, context)
    }

    // ─── Constructor parameter initialization ────────────────────────────────

    /**
     * Core helper: iterates all `val`/`var` primary constructor parameters, resolves each
     * parameter's `@set:NativeName` access via [resolvePropertyAccess], then delegates to
     * [transpileConstructorParamInit] for each one.
     *
     * Language modules call this from within the constructor body block of their
     * [transpileClassDeclaration].  The NativeName decision belongs to core; the
     * target-language syntax belongs to the language module's override.
     */
    fun transpileConstructorParamInits(
        cls: KtClass,
        context: TranspilerContext,
    ) {
        for (param in cls.primaryConstructorParameters) {
            if (!param.hasValOrVar()) continue
            val paramName = param.name ?: "_"
            val access = resolvePropertyAccess(param, paramName, null, isSetter = true, null)
            transpileConstructorParamInit(param, access, paramName, context)
        }
    }

    /**
     * Emit the initialization of one `val`/`var` constructor parameter inside the constructor body.
     *
     * Core calls this with [access] already resolved: when [PropertyAccessInfo.isFunctionCall]
     * is `true`, a `@set:NativeName` setter call must be emitted; when `false`, a direct
     * field assignment must be emitted. [PropertyAccessInfo.name] is the setter method name
     * or the (possibly `@NativeName`-renamed) field name.
     *
     * Language modules override this to emit the appropriate target-language statement.
     * The default no-op implementation is safe for transpilers that do not emit constructors
     * (e.g. an engine-class transpiler registered via `@KtTranspilerOverride`).
     */
    fun transpileConstructorParamInit(
        param: KtParameter,
        access: PropertyAccessInfo,
        paramName: String,
        context: TranspilerContext,
    ) { /* no-op — override in language modules that emit constructors */ }

    /**
     * Returns `true` when this `val`/`var` constructor parameter should have a backing
     * field declaration in the class body.
     *
     * Returns `false` when `@set:NativeName` makes the setter a function call, meaning
     * the native API owns storage and no target-language field should be declared.
     *
     * Languages without explicit class-body field declarations (JS, Lua) may ignore this.
     * Statically-typed targets (C++) call this before emitting field declarations and
     * constructor init-list entries.
     */
    fun shouldEmitConstructorParamBackingField(param: KtParameter): Boolean {
        val paramName = param.name ?: "_"
        return !resolvePropertyAccess(param, paramName, null, isSetter = true, null).isFunctionCall
    }
}
