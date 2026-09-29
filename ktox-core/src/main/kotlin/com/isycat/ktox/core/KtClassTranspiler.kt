package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtInitializerList
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry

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
        if (element.isDefinitionSuppressed()) {
            // A suppressed interface emits no table — but a member it gives a DEFAULT BODY exists
            // nowhere in the target unless something emits it, and reads of it are lowered to a
            // free call (see KtoxResolution.externInterfaceDefaultAccess). That call needs a callee.
            if (element.isInterface()) transpileExternInterfaceDefaults(element, context)
            return
        }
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
        element.checkNoSecondaryConstructors()
        element.checkNotInner()
        when {
            element.isInterface() -> {
                transpileInterfaceDeclaration(element, name, context)
                // A classifier declared in an interface is declared, like every classifier, as a declaration of its
                // own: the interface's emission holds no body to carry it, and it was emitted nowhere.
                transpileClassifiersDeclaredIn(element, context)
                // And its companion, whose members are the interface's statics.
                element.companionObjects.forEach { transpileInterfaceCompanion(element, it, context) }
            }
            element.isEnum() -> {
                element.checkEnumMembersLowerable()
                element.checkNoInterfaceDefaultsOnEnum {
                    context.expressionTranspiler.resolveSourceSymbol(it) as? KtClassOrObject
                }
                transpileEnumClassDeclaration(element, name, context)
            }
            else -> {
                transpileClassDeclaration(element, name, context)
                // And one declared in a value class, which is erased to the value it holds and emits no body either.
                if (element.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.VALUE_KEYWORD)) {
                    transpileClassifiersDeclaredIn(element, context)
                }
            }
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
     * Transpile the classifiers declared in [owner], an interface or a value class ([classifiersDeclaredIn]), neither
     * of which emits a body that would carry them: each as a declaration of its own, after [owner]'s. A language that
     * declares every classifier of a file itself, wherever it is nested, emits nothing here.
     */
    fun transpileClassifiersDeclaredIn(
        owner: KtClass,
        context: TranspilerContext,
    ) = owner.classifiersDeclaredIn().forEach { context.transpileDefault(it) }

    /**
     * Transpile the companion object of [iface]: its members are reached through the interface's name
     * (`Contract.make(3)`), as a class's companion's are through the class's. Called after
     * [transpileInterfaceDeclaration]. A language whose interface declaration is what holds them places them there
     * and emits nothing here.
     */
    fun transpileInterfaceCompanion(
        iface: KtClass,
        companion: KtObjectDeclaration,
        context: TranspilerContext,
    ) = context.transpileDefault(companion)

    /**
     * Emit the default-bodied members of an EXTERN interface as free functions taking the receiver
     * as their argument — the only home they can have.
     *
     * WHICH members those are is core's ([externInterfaceDefaultMembers]); the name they emit under
     * is core's too ([externInterfaceDefaultFreeName]), so a call site and its callee cannot drift.
     * A language that has not implemented this emits nothing, exactly as a suppressed interface
     * always did.
     */
    fun transpileExternInterfaceDefaults(
        iface: KtClass,
        context: TranspilerContext,
    ) = Unit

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

/**
 * An enum's companion `val`/`var` declarations, in declaration order — its STATICS.
 *
 * Core classification, because every target renders the same set: a constant hung on the enum's
 * own table/object beside `values()`. Language modules must emit these AFTER `values()`, since a
 * static's initializer routinely reads it (`val MAX = values().size`).
 *
 * The enum emitters used to walk the companion for [KtNamedFunction] only, so a companion
 * PROPERTY vanished without a word — nil in Lua, and an illegal `static X = …` inside JS's
 * frozen object literal (KTOX-ISSUES #195).
 */
/**
 * Whether this object declaration is an ENUM's companion — the one companion whose properties
 * are NOT the emitting class's to render, because the enum emitter places them itself (an enum
 * is an object/table, not a class body, so a class-style static declaration is a syntax error
 * there).
 */
fun KtObjectDeclaration.isEnumCompanion(): Boolean =
    isCompanion() && (parent?.parent as? KtClass)?.isEnum() == true

fun KtClass.enumCompanionProperties(): List<KtProperty> =
    body
        ?.declarations
        ?.filterIsInstance<KtObjectDeclaration>()
        ?.firstOrNull { it.isCompanion() }
        ?.declarations
        ?.filterIsInstance<KtProperty>()
        ?: emptyList()

/**
 * The expression giving [entry] its value for the constructor parameter at [paramIndex] — the argument
 * the entry passes, by NAME or by position, and otherwise the parameter's own DEFAULT.
 *
 * The default is the point. An entry that leaves a parameter out still HAS that value, and dropping it
 * from the value-keyed sidecar made every read of it answer nil: a defaulted `val implemented: Boolean
 * = true` read as nil on every entry that did not restate it, silently, on every target (pocket2
 * KTOX-ISSUES #249).
 *
 * By NAME before position, because a named argument at an entry need not sit in its parameter's slot,
 * and indexing positionally past one reads a different parameter's value.
 */
fun enumEntryArgument(
    entry: KtEnumEntry,
    param: KtParameter,
    paramIndex: Int,
): KtExpression? {
    val arguments =
        org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
            .getChildOfType(entry, KtInitializerList::class.java)
            ?.children
            ?.filterIsInstance<KtSuperTypeCallEntry>()
            ?.firstOrNull()
            ?.valueArgumentList
            ?.arguments
            ?: emptyList()
    val paramName = param.name
    arguments
        .firstOrNull { it.getArgumentName()?.asName?.identifier == paramName }
        ?.getArgumentExpression()
        ?.let { return it }
    // Positional reading stops at the first NAMED argument, as Kotlin's own does.
    arguments
        .takeWhile { it.getArgumentName() == null }
        .getOrNull(paramIndex)
        ?.getArgumentExpression()
        ?.let { return it }
    return param.defaultValue
}

/**
 * The body declarations of this class/object that emit as FLAT SIBLINGS of it rather than as
 * members of it.
 *
 * Nested scoping has no runtime in either dynamic target: a nested classifier emits under its bare
 * name, which is exactly why the lowering rewrites `Outer.Nested` references to `Nested`
 * ([KtoxLoweringPass.flattenNestedClassifierQualifier]). WHICH declarations those are is a Kotlin
 * question, answered once here; WHERE the sibling goes is the target's own — a lua class is a
 * sequence of assignments and takes one mid-body, while a JS class body is a BLOCK that holds no
 * declaration form, so it has to leave the braces first.
 *
 * The exclusions mirror the lowering's, so core keeps ONE answer:
 *  - an ENUM ENTRY is a [KtClass] in PSI and belongs to the enum emitter — dispatching one here
 *    renders it as a broken class;
 *  - a COMPANION is not itself a sibling (its functions and properties belong to the enclosing
 *    scope), but its CLASSIFIERS are — they cannot live inside the enclosing construct any more
 *    than a directly-nested one can, so they surface here as the outer declaration's own;
 *  - a nested INTERFACE is not one: interfaces emit no referenceable binding in JS and the
 *    lowering declines to flatten references to them.
 *
 * A nested ANNOTATION class is deliberately NOT excluded: a top-level one emits as a plain (empty)
 * class on every target, and a nested one follows the same rule as a flat sibling.
 */
fun KtClassOrObject.nestedClassifiers(): List<KtClassOrObject> =
    body
        ?.declarations
        .orEmpty()
        .filterIsInstance<KtClassOrObject>()
        .filterNot { it is KtEnumEntry }
        .flatMap { decl ->
            if ((decl as? KtObjectDeclaration)?.isCompanion() == true) {
                decl.declarations
                    .filterIsInstance<KtClassOrObject>()
                    .filterNot { it is KtEnumEntry }
            } else {
                listOf(decl)
            }
        }.filterNot { (it as? KtClass)?.isInterface() == true }

/**
 * The classifiers declared in this interface or value class, its companion's among them: classes, objects and
 * interfaces, each emitted as a declaration of its own ([KtClassTranspiler.transpile]). Neither an interface nor a
 * value class emits a body that would carry them.
 */
fun KtClass.classifiersDeclaredIn(): List<KtClassOrObject> =
    body
        ?.declarations
        .orEmpty()
        .filterIsInstance<KtClassOrObject>()
        .filterNot { it is KtEnumEntry }
        .flatMap { declared ->
            if ((declared as? KtObjectDeclaration)?.isCompanion() == true) {
                declared.declarations.filterIsInstance<KtClassOrObject>().filterNot { it is KtEnumEntry }
            } else {
                listOf(declared)
            }
        }

/**
 * Rejects an enum that TAKES an interface default, which no target can carry.
 *
 * An entry is a bare wire value at runtime, so a default-bodied interface member has nowhere to
 * materialize — the same reason [checkEnumMembersLowerable] rejects body members. Where a class
 * or object materializes the default, an enum silently shipped a nil / `not a function` at every
 * interface-typed call site.
 */
fun KtClass.checkNoInterfaceDefaultsOnEnum(resolveClass: (String) -> KtClassOrObject?) {
    unprovidedInterfaceDefaults(resolveClass).firstOrNull()?.let { member ->
        throw KtoxUnsupportedException(
            "enum '${name}' takes default-bodied member '${member.emittedName}' from interface " +
                "'${member.declaringInterface.name}' (${containingKtFile.name}) — an entry is a bare wire " +
                "value at runtime, so an interface default has nowhere to materialize — and overriding " +
                "it is unlowerable too (enum body members). Dispatch in a `when` or an extension " +
                "function instead.",
        )
    }
}

/**
 * Rejects an `inner` class, whose outer receiver no target captures.
 *
 * Nothing in the suite reads `INNER_KEYWORD`: an inner class emits as a flat sibling like any
 * nested one, so the outer instance is never captured, never passed, and never reachable. A read of
 * an outer member from inside it emits as a BARE name — which then resolves to whatever global
 * happens to share it. `val n = 99; class Outer(val n: Int) { inner class In { fun get() = n } }`
 * answered 99 where Kotlin answers 7, with nothing raised.
 *
 * Loud until the outer receiver is threaded through construction. A constructor parameter holding
 * the outer instance is the shape that already works.
 */
fun KtClass.checkNotInner() {
    if (!hasModifier(org.jetbrains.kotlin.lexer.KtTokens.INNER_KEYWORD)) return
    throw KtoxUnsupportedException(
        "class '${name}' is INNER (${containingKtFile.name}) — no target captures an outer receiver, " +
            "so a read of an outer member from inside it emits as a bare name and resolves to " +
            "whatever global shares it. Take the outer instance as a constructor parameter instead.",
    )
}

/**
 * Rejects a SECONDARY constructor the lowering left in place (KtoxLoweringPass.lowerSecondaryConstructors turns the
 * ones beside an explicit primary constructor of a top-level class into factories).
 *
 * Every backend renders exactly one construction entry point — `X:new(...)` in lua, `constructor` in
 * JS — and the call site names the class, not which constructor it resolved to. A secondary one was
 * therefore emitted nowhere: `class P(val a: Int, val b: Int) { constructor(a: Int) : this(a, 99) }`
 * built with `P(5)` gave a `b` of undefined in JS and nil in lua, both silently.
 */
fun KtClass.checkNoSecondaryConstructors() {
    secondaryConstructors.firstOrNull()?.let { constructor ->
        throw KtoxUnsupportedException(
            "class '${name}' declares a SECONDARY constructor (${containingKtFile.name}) beside no explicit " +
                "primary one, or nested in another declaration — only a top-level class with a primary " +
                "constructor has its secondary constructors lowered to factories. Give the class a primary " +
                "constructor (with default arguments where a secondary one filled them) and delegate to it.",
        )
    }
}

/**
 * Rejects the enum members no target can lower, BEFORE any of them is silently dropped.
 *
 * An entry is a bare wire value at runtime (a Lua string, a JS string), not an object, so there
 * is nothing to hang a per-entry accessor on: declared constructor `val`s work only because they
 * are lowered to value-keyed sidecar tables built at declaration time. A property declared in the
 * enum BODY — `val tier: Int get() = ordinal + 1` — has a getter that must run per entry, and a
 * companion property with no initializer is the same problem one level up.
 *
 * Loud, because the alternative is what shipped: the member disappears and every read of it is a
 * nil that looks exactly like a legitimate one.
 */
fun KtClass.checkEnumMembersLowerable() {
    body
        ?.declarations
        ?.filterIsInstance<KtProperty>()
        ?.firstOrNull()
        ?.let { prop ->
            throw KtoxUnsupportedException(
                "enum '${name}' declares property '${prop.name}' in its BODY (${containingKtFile.name}) — enum " +
                    "entries are bare wire values at runtime, so only CONSTRUCTOR properties can be lowered " +
                    "(they become value-keyed sidecars). Move it to a companion constant or a function.",
            )
        }
    enumCompanionProperties()
        .firstOrNull { it.initializer == null }
        ?.let { prop ->
            throw KtoxUnsupportedException(
                "enum '${name}' companion property '${prop.name}' (${containingKtFile.name}) has no initializer " +
                    "— an accessor-backed static has nowhere to live on an enum table. Give it an initializer " +
                    "or make it a companion function.",
            )
        }
    // A MEMBER function has an entry as its receiver, and an entry is a bare value: there is no
    // table to dispatch on. The lowering moves an ordinary member out as a function taking the entry
    // (KtoxLoweringPass.lowerEnumMemberFunctions); what is still here is a kind it leaves in place.
    body
        ?.declarations
        ?.filterIsInstance<KtNamedFunction>()
        ?.firstOrNull()
        ?.let { function ->
            throw KtoxUnsupportedException(
                "enum '${name}' declares member function '${function.name}()' (${containingKtFile.name}) that " +
                    "cannot be lowered to a function taking the entry: an override, an operator or infix " +
                    "function, a member extension, or one without a body. An entry is a bare wire value at " +
                    "runtime, so there is no receiver to dispatch it on. Make it a companion function taking " +
                    "the entry, or an extension function.",
            )
        }
    // A per-entry BODY is the same problem one level down: the override has nowhere to live, and
    // `Op.ADD.apply(…)` called a nil.
    enumEntries()
        .firstOrNull { it.body != null }
        ?.let { entry ->
            throw KtoxUnsupportedException(
                "enum '${name}' entry '${entry.name}' declares a BODY (${containingKtFile.name}) — an entry is a " +
                    "bare wire value at runtime and carries no per-entry members. Give the enum a constructor " +
                    "property holding what differs, or dispatch in a `when`.",
            )
        }
    checkEnumEntriesDistinguishable()
}

/**
 * Rejects two entries whose FIRST constructor argument is written the same.
 *
 * An entry with constructor properties IS its first one at runtime — that value is what crosses the
 * wire and what every sidecar table is keyed by — so two entries sharing it are one value. Both
 * collapsed onto the last: `A(1, "a")` and `B(1, "b")` answered "b" for A.label, 1 for both
 * ordinals and "B" for both names, with nothing raised anywhere.
 *
 * Compared as written, never evaluated: two spellings of one constant read as distinct here and
 * collapse at runtime, which is the direction that keeps this check from inventing errors.
 */
private fun KtClass.checkEnumEntriesDistinguishable() {
    if (primaryConstructorParameters.isEmpty()) return
    val firstParameter = primaryConstructorParameters.first()
    val seen = mutableMapOf<String, String>()
    for (entry in enumEntries()) {
        val argument = enumEntryArgument(entry, firstParameter, 0)?.text?.trim() ?: continue
        val previous = seen.put(argument, entry.name ?: "?")
        if (previous != null) {
            throw KtoxUnsupportedException(
                "enum '${name}' entries '$previous' and '${entry.name}' both pass $argument as " +
                    "'${firstParameter.name}' (${containingKtFile.name}) — an entry IS its first constructor " +
                    "value at runtime, so the two are one value and every read of either answers the last. " +
                    "Give them distinct values, or move the shared one out of the first slot.",
            )
        }
    }
}

/** This enum's entries, in declaration order. */
private fun KtClass.enumEntries(): List<KtEnumEntry> =
    body?.declarations?.filterIsInstance<KtEnumEntry>().orEmpty()
