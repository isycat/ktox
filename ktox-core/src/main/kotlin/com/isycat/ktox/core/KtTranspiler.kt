package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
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
 * Common supertype for [KtClassTranspiler] and [KtObjectTranspiler].
 *
 * Because `object` is semantically a singleton class, there is significant overlap in how both
 * are transpiled (body member traversal, `@NativeName` resolution, definition suppression, etc.).
 * Both [KtClassTranspiler] and [KtObjectTranspiler] extend this interface, so every class or
 * object transpiler IS-A [KtClassOrObjectTranspiler].
 *
 * A standalone transpiler that handles both element kinds without differentiating between them
 * can implement this interface directly alongside [KtElementTranspiler]`<KtClassOrObject>` and
 * override [transpileClassOrObject] to provide a single rendering path for both classes and
 * objects.
 *
 * Override selection: when an annotation carries multiple [KtTranspilerOverride] entries, ktox
 * prefers a [KtClassTranspiler] (score 3) over a standalone [KtClassOrObjectTranspiler] (score 2)
 * for `KtClass` elements, and a [KtObjectTranspiler] (score 3) over a standalone
 * [KtClassOrObjectTranspiler] (score 2) for `KtObjectDeclaration` elements.  A standalone
 * [KtClassOrObjectTranspiler] — one that is neither a [KtClassTranspiler] nor a
 * [KtObjectTranspiler] — acts as a lower-priority fallback that matches both kinds.
 */
interface KtClassOrObjectTranspiler {
    /**
     * Transpile [element] to the target language.
     *
     * The default implementation skips suppressed definitions, resolves `@NativeName`, then
     * delegates to [transpileClassOrObject] — suitable for standalone "handles-both"
     * implementations.  [KtClassTranspiler] and [KtObjectTranspiler] override this to bridge
     * to their element-specific [KtElementTranspiler] `transpile` method instead.
     */
    fun transpile(
        element: KtClassOrObject,
        context: TranspilerContext,
    ) {
        if (element.isDefinitionSuppressed()) return
        val name = element.nativeName() ?: element.name ?: return
        transpileClassOrObject(element, name, context)
    }

    /**
     * Transpile a class-or-object declaration.  Called by the default [transpile] after
     * suppression and `@NativeName` checks.
     *
     * **Standalone implementations must override this method.**  The default THROWS: a silent
     * no-op here shipped declarations that produced no output at all, with no error anywhere.
     * [KtClassTranspiler] and [KtObjectTranspiler] do not use this method — they override
     * [transpile] directly and delegate to their own element-specific dispatch.
     *
     * [name] is the already-resolved target-language name (honoring `@NativeName`).
     */
    fun transpileClassOrObject(
        element: KtClassOrObject,
        name: String,
        context: TranspilerContext,
    ): Unit =
        throw UnsupportedOperationException(
            "${this::class.qualifiedName} handles ${element.name} but overrides neither " +
                "transpile() nor transpileClassOrObject() — the declaration would silently emit nothing",
        )

    /**
     * Traverse and transpile all eligible body declarations of [element] using the registry.
     *
     * This is a core traversal utility shared by class and object transpilers: the decision that
     * [KtNamedFunction], [KtProperty], [KtObjectDeclaration], and nested [KtClass] members *need*
     * to be transpiled belongs to the core, not to individual language modules.
     */
    fun transpileBodyDeclarations(
        element: KtClassOrObject,
        context: TranspilerContext,
    ) {
        val members = element.body?.declarations.orEmpty()
        // A classifier the companion's own values are made of is declared before the companion, wherever the source
        // wrote it: `companion object { val DEFAULT = Nested(1) }` above `class Nested` ran `Nested:new(1)` while
        // `Nested` was still nothing. Kotlin initializes a class when it is first used, in no order of the source's.
        val early = members.filter { it is KtClassOrObject && companionValuesAreMadeOf(element, it) }
        (early + members.filterNot { it in early }).forEach { member ->
            when (member) {
                is KtNamedFunction,
                is KtProperty,
                is KtObjectDeclaration,
                is KtClass,
                -> context.transpileDefault(member)
            }
        }
    }

    /** Whether an initializer of [owner]'s companion names [nested], a classifier declared beside the companion. */
    private fun companionValuesAreMadeOf(
        owner: KtClassOrObject,
        nested: KtClassOrObject,
    ): Boolean {
        if (nested is org.jetbrains.kotlin.psi.KtEnumEntry || (nested as? KtObjectDeclaration)?.isCompanion() == true) return false
        val name = nested.name ?: return false
        return owner.companionObjects
            .flatMap { it.declarations.filterIsInstance<KtProperty>() }
            .mapNotNull { it.initializer }
            .any { initializer ->
                (listOf(initializer) + org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.findChildrenOfType(initializer, org.jetbrains.kotlin.psi.KtNameReferenceExpression::class.java))
                    .filterIsInstance<org.jetbrains.kotlin.psi.KtNameReferenceExpression>()
                    .any { reference ->
                        reference.getReferencedName() == name &&
                            when (val bound = KtoxAnalysis.declarationOfReference(reference)) {
                                null -> true
                                is org.jetbrains.kotlin.psi.KtConstructor<*> -> bound.getContainingClassOrObject() === nested
                                else -> bound === nested
                            }
                    }
            }
    }
}

/**
 * Specialized interface for Kotlin-to-X object transpilers.
 *
 * Extends [KtClassOrObjectTranspiler] (the shared supertype for class and object transpilers)
 * and [KtElementTranspiler] for [KtObjectDeclaration] elements.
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
interface KtObjectTranspiler : KtElementTranspiler<KtObjectDeclaration>, KtClassOrObjectTranspiler {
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
     * Bridge from [KtClassOrObjectTranspiler] to [KtElementTranspiler]`<KtObjectDeclaration>`.
     * Invoked when this transpiler is used as an annotation override for a [KtObjectDeclaration]
     * element via the shared [KtClassOrObjectTranspiler] interface.
     */
    override fun transpile(
        element: KtClassOrObject,
        context: TranspilerContext,
    ) {
        if (element is KtObjectDeclaration) transpile(element, context)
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
     * The instance of [element], an object this transpiler declares, where the program reads it as a VALUE
     * ([KtoxLoweringPass.OBJECT_VALUE]): handed to a slot, compared, held. [rendered] is the object's name as the
     * language writes it. The default is unchanged: an object's name is its instance.
     */
    fun transpileObjectValue(
        rendered: String,
        element: KtObjectDeclaration,
        context: TranspilerContext,
    ): String = rendered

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
 * Language modules implement [transpileNamedFunction] and receive the already-resolved
 * target-language name, so they never need to inspect `@NativeName` themselves.
 */
interface KtFunctionTranspiler : KtElementTranspiler<KtNamedFunction> {
    /**
     * Core dispatch:
     * 1. Skip `@ReplaceReferencesWithLiteral`-annotated functions.
     * 2. Skip `@NativeName`-annotated functions whose `transpileBehavior` is `NONE` (the default):
     *    the native symbol is assumed to already exist in the target environment, so no definition
     *    should be emitted.  References to such functions are still transpiled using the native name.
     * 3. Resolve `@NativeName` and pass the result as [name] to [transpileNamedFunction],
     *    so language modules never need to call `nativeName()` on the element themselves.
     */
    override fun transpile(
        element: KtNamedFunction,
        context: TranspilerContext,
    ) {
        if (element.replaceReferencesWithLiteral() != null) return
        if (element.isDefinitionSuppressed()) return
        // Bindings (`external fun`, `externalSource()` bodies) never emit — an unannotated
        // extern used to emit an empty stub that clobbered the real global (KTOX-ISSUES #42).
        // An explicit TranspileBehavior.NORMAL is the user's request to emit anyway.
        if (element.isExternalBinding() && !element.hasExplicitNormalBehavior()) return
        // The name is [emittedFunctionName]'s — the one rule the member-bound call sites read too.
        // A MEMBER's is the frontend's answer (its root's `@NativeName` or Kotlin name, plus its
        // overload suffix); an `override` of an engine hook (`override fun onSpellStart()`) reaches
        // the engine name (OnSpellStart) through its root. Everything else reads the STAMP, not a
        // fresh annotation: it holds the annotation's value where there is one and core's own
        // naming where there is not — a file-private top-level name is scoped to its own file
        // (#222); an unlowered tree falls through to the annotation inside declaredNativeName.
        val name =
            element.emittedFunctionName { context.expressionTranspiler.resolveSourceSymbol(it) as? KtClassOrObject }
        // Dynamic targets have ONE slot per name and scope: two bodied overloads silently
        // overwrite each other at load time — reject loudly (KTOX-ISSUES #9). Languages with
        // real overloading (C++) opt out via supportsOverloadedDefinitions.
        // An EXTENSION carries its receiver in the emitted name, and its overloads carry their
        // parameter types too, so two of them are two different functions and collide with nothing.
        // A MEMBER's overloads carry their parameter types the same way ([memberOverloadSuffix]),
        // and an override's aliases take slots of their own.
        val emitted =
            element.declaredExtensionFreeName()
                ?: if (element.receiverTypeReference != null) {
                    (element.declaredNativeName() ?: element.name ?: "") + element.declaredExtensionOverloadSuffix()
                } else {
                    name
                }
        val aliases = element.memberAliases()
        if (!supportsOverloadedDefinitions() && element.hasBody()) {
            for (candidate in listOf(emitted) + aliases) {
                element.findEmittedNameCollision(candidate)?.let { other ->
                    throw KtoxUnsupportedException.forCollidingOverloads(element, candidate, other)
                }
            }
        }
        transpileNamedFunction(element, name, context)
        // An override whose roots emit under different names is reachable through every one of
        // them: the base's call sites spell the base's name, and a nil there is silent.
        if (element.hasBody()) {
            for (alias in aliases) transpileMemberAlias(element, name, alias, context)
        }
    }

    /**
     * Emit [alias] as a further name for the member [element] already emitted under [name] —
     * a forwarder in the same table. The default emits the definition again under [alias]; a
     * language module renders its own forwarder.
     */
    fun transpileMemberAlias(
        element: KtNamedFunction,
        name: String,
        alias: String,
        context: TranspilerContext,
    ) {
        transpileNamedFunction(element, alias, context)
    }

    /**
     * Whether the target language supports multiple definitions sharing one name in one scope
     * (real overloading). `false` for dynamic targets (Lua/JS — one slot per name, silent
     * overwrite); C++ overrides to `true`.
     */
    fun supportsOverloadedDefinitions(): Boolean = false

    /**
     * Transpile a named function to the target language.
     *
     * The `@ReplaceReferencesWithLiteral` skip has already been handled by the core [transpile].
     * [name] is the already-resolved target-language name (honoring `@NativeName`);
     * language modules must use [name] directly and must not call `nativeName()` or
     * `resolveMethodName()` on [element] for the function name.
     */
    fun transpileNamedFunction(
        element: KtNamedFunction,
        name: String,
        context: TranspilerContext,
    )
}

/**
 * Specialized interface for Kotlin-to-X property transpilers.
 *
 * Provides a core default [transpile] that handles Kotlin-semantic decisions:
 * - if a property is annotated with `@ReplaceReferencesWithLiteral` it should NOT be
 *   emitted as a declaration (references to it are inlined at every call site).
 * - if a property has `@get:NativeName`, core calls [transpileNativeGetter] so the
 *   language module emits the appropriate getter without needing to inspect the annotation.
 * - if a property has `@set:NativeName`, core calls [transpileNativeSetter] so the
 *   language module emits the appropriate setter without needing to inspect the annotation.
 *
 * All of these checks are identical for every target language and therefore live here in core.
 *
 * Language modules implement [transpileProperty] and receive only properties that
 * genuinely need to be emitted.
 */
interface KtPropertyTranspiler : KtElementTranspiler<KtProperty> {
    /**
     * Core dispatch:
     * 1. Skip `@ReplaceReferencesWithLiteral`-annotated properties.
     * 2. Resolve `@get:NativeName` / `@set:NativeName` and call [transpileNativeGetter] /
     *    [transpileNativeSetter] **before** the main [transpileProperty] call, so language
     *    modules never need to inspect `@NativeName` themselves.
     * 3. Delegate to [transpileProperty] for target-specific rendering.
     */
    override fun transpile(
        element: KtProperty,
        context: TranspilerContext,
    ) {
        if (element.replaceReferencesWithLiteral() != null) return

        // Core is responsible for converting @get/@set:NativeName into method calls.
        // Language modules implement the hooks below and never need to query @NativeName.
        // An `override` of an engine getter/setter property (e.g. `override val isHidden`) carries no own
        // accessor @NativeName, so consult the overridden supertype accessor (following source-defined
        // intermediate bases) → `IsHidden`, not `getIsHidden`.
        val resolveSource: (String) -> KtClassOrObject? =
            { context.expressionTranspiler.resolveSourceSymbol(it) as? KtClassOrObject }
        val nativeGetName = element.nativeName("get") ?: element.resolveInheritedAccessorNativeName("get", resolveSource)
        val nativeSetName = element.nativeName("set") ?: element.resolveInheritedAccessorNativeName("set", resolveSource)

        // A BINDING never emits a DEFINITION, in any target: `external val` or an `externalSource()`
        // getter names a member something outside the transpiled sources already provides, and a
        // definition REPLACES the real one — in lua this emitted
        // `function C:GetParent() return externalSource() end` on every class that narrowed an engine
        // property, calling a global that does not exist, and every modifier died the moment anything
        // read its parent. Same rule the function path has held since #42 — decided here, once, not
        // per language.
        //
        // BEFORE the accessor hooks, not after: those hooks ARE definition emission
        // (`function C:GetParent() … end`), so a guard behind them suppressed only the plain-name
        // twin and shipped the native-named stub — the one that actually shadows the engine member.
        // Nothing is lost by skipping them: the USE-site rename a binding exists for (#27) is the
        // LOWERING's, resolved from the annotation at every call site, and it never consulted these.
        if (element.isExternalBinding() && !element.hasExplicitNormalBehavior()) return

        if (nativeGetName != null) {
            transpileNativeGetter(element, nativeGetName, context)
        }
        if (nativeSetName != null && element.isVar) {
            transpileNativeSetter(element, nativeSetName, context)
        }

        transpileProperty(element, nativeGetName, nativeSetName, context)
    }

    /**
     * Called by core when a property carries `@get:NativeName("name")`.
     *
     * [name] is the already-resolved native getter name (the annotation value).
     * Language modules override this to emit the appropriate getter method or accessor.
     * The default implementation is a no-op; language modules that do not need to emit
     * a dedicated getter for `@get:NativeName` can leave it unimplemented.
     */
    fun transpileNativeGetter(
        element: KtProperty,
        name: String,
        context: TranspilerContext,
    ) {}

    /**
     * Called by core when a `var` property carries `@set:NativeName("name")`.
     *
     * [name] is the already-resolved native setter name (the annotation value).
     * Language modules override this to emit the appropriate setter method or accessor.
     * The default implementation is a no-op; language modules that do not need to emit
     * a dedicated setter for `@set:NativeName` can leave it unimplemented.
     */
    fun transpileNativeSetter(
        element: KtProperty,
        name: String,
        context: TranspilerContext,
    ) {}

    /**
     * Transpile a property declaration to the target language.
     *
     * The `@ReplaceReferencesWithLiteral` skip and `@get:NativeName` / `@set:NativeName`
     * hooks have already been handled by the core [transpile].  [nativeGetName] and
     * [nativeSetName] are passed through so language modules can avoid generating duplicate
     * default accessors for properties whose native accessors were already emitted by
     * [transpileNativeGetter] / [transpileNativeSetter].
     *
     * @param nativeGetName Non-null when `@get:NativeName` was present and [transpileNativeGetter]
     *   was already called; language modules should suppress any default getter stub in this case.
     * @param nativeSetName Non-null when `@set:NativeName` was present and [transpileNativeSetter]
     *   was already called; language modules should suppress any default setter stub in this case.
     */
    fun transpileProperty(
        element: KtProperty,
        nativeGetName: String?,
        nativeSetName: String?,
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
 * Expands the `init {}` block's body inline by transpiling each statement through
 * [TranspilerContext.expressionTranspiler] so the current context — including
 * [KtExpressionTranspiler.getOwnerClass] — is preserved for every statement.
 * This is essential for bare member-property assignments such as `name = "Potato"`
 * inside an init block to be correctly dispatched by language modules
 * (e.g. via [KtExpressionTranspiler.transpileMemberPropertyAssignment]).
 *
 * Using [TranspilerContext.transpileDefault] would create a fresh context per
 * statement, losing the `ownerClass` information that language modules rely on.
 *
 * Language-specific modules may register their own override via
 * [KtFileTranspiler.transpilerDefaults] if they need different behaviour.
 */
object KtDefaultAnonymousInitializerTranspiler : KtAnonymousInitializerTranspiler {
    override fun transpile(
        element: KtAnonymousInitializer,
        context: TranspilerContext,
    ) {
        (element.body as? KtBlockExpression)
            ?.statements
            ?.forEach { context.expressionTranspiler.transpile(it, context) }
    }
}
