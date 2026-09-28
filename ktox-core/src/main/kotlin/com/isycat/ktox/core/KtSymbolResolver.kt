package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtConstructor
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtUserType
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.psi.psiUtil.containingClassOrObject
import kotlin.reflect.KParameter
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.jvm.kotlinFunction

/**
 * A resolved callee parameter: its declared name and whether it declares a default value.
 * Available for SOURCE symbols (PSI) and for CLASSPATH symbols (Kotlin reflection metadata —
 * `@Metadata` keeps declared names and `isOptional`, which plain java reflection loses).
 */
data class ResolvedParamInfo(
    val name: String?,
    val hasDefault: Boolean,
    /** Whether the parameter is a `vararg`: a call lists its arguments one by one. */
    val isVararg: Boolean = false,
)

/**
 * The callee a CALL resolves to, as the FRONTEND bound it — see [KtoxAnalysis.resolvedCallee].
 * [isExtension] is how the receiver travels: an extension takes it as an argument, a member
 * dispatches on it, and languages that render the two differently must not decide by name.
 */
data class ResolvedCallee(
    val valueParameters: List<ResolvedParamInfo>,
    val isExtension: Boolean,
    /**
     * The FQN of the receiver the callee binds: an extension's receiver type, a member's declaring
     * class; null for a top-level function. Emitters route a call by it (which receiver's face,
     * member or extension) instead of guessing from the receiver's spelling.
     */
    val receiverFqn: String? = null,
    /** The SOURCE declaration the frontend bound, when it is one; null for a classpath callee. */
    val declaration: org.jetbrains.kotlin.psi.KtNamedFunction? = null,
    /**
     * The name(s) the bound MEMBER emits under, from its descriptor — source or classpath alike
     * ([KtoxAnalysis.memberEmissionOf]); null for a callee that is not a class member.
     */
    val memberEmission: MemberEmission? = null,
    /**
     * The table a STATIC callee is called on — the class whose companion declares it, or the
     * object itself ([KtoxAnalysis.staticOwnerOf]); null for anything else. A bare call to one
     * is qualified onto it.
     */
    val staticOwner: StaticOwner? = null,
    /**
     * The kind of declaration the callee is DECLARED in — what a bare `::name` reference names
     * ([KtExpressionTranspiler.resolveCallableReferenceKind]). Null when the frontend did not
     * bind the call.
     */
    val owner: CalleeOwner? = null,
    /**
     * The SOURCE class or object whose implicit `this` the call dispatches on — a bare call to a
     * member (its own or an inherited one) written inside that declaration, as the frontend bound
     * it. Null for an explicit receiver, an extension receiver, a static, a top-level callee, or a
     * receiver class with no source declaration. The emitters spell that receiver themselves
     * (`self:`, `this.`); which member it reaches, and under what name, is
     * [memberEmission]'s answer — never a walk over the enclosing class's supertypes by name.
     */
    val implicitReceiverClass: KtClassOrObject? = null,
    /**
     * The name a TOP-LEVEL function callee is emitted and called under — its `@NativeName`, else
     * its Kotlin name, from its own descriptor ([KtoxAnalysis.topLevelEmissionOf]); null for
     * every other callee. A source declaration's is the name its declaration emitter renders; a
     * classpath declaration's is read off its descriptor's annotations — never off the order a
     * reflected facade class lists same-named methods in.
     */
    val topLevelEmission: String? = null,
    /**
     * The free face a TOP-LEVEL EXTENSION callee emits under, from its own descriptor
     * ([KtoxAnalysis.extensionEmissionOf]) — the receiver base its name is prefixed with and the
     * overload suffix it carries; null for every other callee.
     */
    val extensionEmission: ExtensionEmission? = null,
    /**
     * The `@NativeName` the callee's own declaration carries — read off the source tree for a
     * source declaration, off the annotation for a classpath one — or null for an unannotated
     * callee. It is the route of an EXTENSION bound to the engine (the binding idiom names the
     * engine's member, and a call to one renames onto it); a member's and a top-level function's
     * own annotation is already inside [memberEmission] and [topLevelEmission].
     */
    val nativeName: String? = null,
    /**
     * Whether the callee overrides one of `Any`'s members — `toString`, `equals`, `hashCode` in
     * `Any`'s own signatures, by the overridden chain (a data class's synthesized `toString`
     * included). Their CALLS are the runtime's protocol in every target (`tostring(x)`, the
     * structural comparer), whatever class overrides them: the language lowering renders them.
     */
    val overridesAnyMember: Boolean = false,
) {
    /**
     * Whether the callee is reached BARE, with no receiver of any kind: a top-level function or a
     * local one. The enclosing declaration's same-named members have nothing to do with such a
     * call, whatever a by-name walk finds under the name.
     */
    val isFree: Boolean
        get() = !isExtension && (owner == CalleeOwner.PACKAGE || owner == CalleeOwner.LOCAL)

    /**
     * Whether the frontend bound the call to a MEMBER ktox emits — a class's, an object's, a
     * companion's, an enum's static — whose route is its descriptor's ([memberEmission],
     * [staticOwner], the receiver binding) and never a by-name pass. False for an extension, a
     * free callee and a member of a class the runtime owns, which keep their own routes.
     */
    val isBoundMember: Boolean
        get() = !isExtension && memberEmission != null

    /**
     * Whether the frontend bound the call to a declaration the PROGRAM emits or binds — a member
     * ktox emits ([isBoundMember]), a top-level or local function ([isFree]), an extension — in
     * source or on the classpath, as opposed to a member of a class the runtime owns (a Java
     * class's, whose calls the language lowering renders), an override of one of `Any`'s members
     * ([overridesAnyMember], called through the runtime's protocol) or a constructor. Such a
     * call is named and routed by this descriptor alone and enters no by-name pass; those serve
     * only a call the frontend did not bind, or bound to the runtime's own.
     */
    val isProgramDeclaration: Boolean
        get() = (isBoundMember && !overridesAnyMember) || isFree || isExtension
}

/**
 * How a call reaches its IMPLICIT receiver, as the frontend bound it — see
 * [KtoxAnalysis.implicitReceiverBindingOf]. Stamped on every analyzed call
 * ([KtoxLoweringPass.IMPLICIT_RECEIVER_BINDING]) so the lowering spells the receiver Kotlin
 * chose, instead of asking by name which enclosing declaration happens to declare the callee.
 */
/**
 * The runtime DESCRIPTOR of a reified type argument, for a target that erases type arguments: a runtime [kind]
 * (`string`, `int`, `number`, `boolean`, `list`, `map`, `set`, `pair`, `triple`), a `class` or `interface` by its
 * emitted [name], or `param` - the caller's own reified parameter [name], passed on.
 */
data class ReifiedDescriptor(
    val kind: String,
    val name: String? = null,
)

/**
 * A standard library exception's construction (`IllegalStateException("x", cause)`), as core read it: the argument that is
 * its [message] and the one that is its [cause], either absent.
 */
data class ExceptionArguments(
    val message: org.jetbrains.kotlin.psi.KtExpression?,
    val cause: org.jetbrains.kotlin.psi.KtExpression?,
)

/** A reified type parameter of a call's callee and what the call gives it (see [KtoxAnalysis.reifiedTypeArgumentsOf]). */
data class ReifiedTypeArgument(
    val parameter: String,
    /** The argument's classifier's simple name, or null when analysis names none. */
    val simpleName: String?,
    /** Whether the argument is itself a type PARAMETER (the enclosing function's, passed on). */
    val typeParameter: Boolean,
)

data class ImplicitReceiverBinding(
    /**
     * The declaration whose `this` the implicit receiver is: the class or object the call is written
     * in (or an outer one), a receiver lambda's function literal, an extension function, or an
     * extension property. Null when the call has no implicit receiver at all — a top-level or local
     * callee, a callee reached through a local value, or a receiver the call spells.
     */
    val owner: org.jetbrains.kotlin.com.intellij.psi.PsiElement?,
    /** Whether that `this` is the one a bare `this` written at the call names — the innermost. */
    val innermost: Boolean,
    /** Whether the implicit receiver fills the callee's EXTENSION receiver (else its dispatch receiver). */
    val extension: Boolean,
    /**
     * Whether the call goes THROUGH a value the receiver holds — `cb(5)` on a function-typed
     * property — rather than to a member of the receiver's class.
     */
    val throughValue: Boolean,
    /**
     * Whether the value a [throughValue] call goes through is a LOCAL variable's or a parameter's
     * — `d(3)` on `val d = Doubler()` — as opposed to a property's. The emitters render a call
     * through a local by the local's own name and type ([KtoxLoweringPass.LOCAL_INVOKE]).
     */
    val valueIsLocal: Boolean = false,
    /**
     * The `@NativeName` the value's own declaration carries, when a [throughValue] call goes
     * through a property that names the engine's global — panorama's `DollarStatic` behind
     * `@NativeName("$") val panorama` — or null. The call is spelled on that name: the value IS
     * the engine's callable.
     */
    val valueNativeName: String? = null,
    /**
     * The implicit receiver's TYPE, as the frontend has it: what a `this` the lowering spells for the call stands for
     * (a receiver lambda's `StringBuilder`, an extension's receiver), or null where it has none to give.
     */
    val receiverTypeFqn: String? = null,
) {
    /** The class or object whose `this` the receiver is, when it is one. */
    val ownerClass: KtClassOrObject?
        get() = owner as? KtClassOrObject
}

/**
 * A `::name` reference the frontend bound to an EXTENSION PROPERTY, stamped on the reference
 * ([KtoxLoweringPass.REFERENCE_EXTENSION_PROPERTY]) so the emitters render the getter's free face
 * applied to the receiver — the way a bound extension FUNCTION reference renders — instead of the
 * member expansion a by-name walk produces. [freeName] is the getter core names for a class
 * receiver (`Base_p`); null for a receiver whose free face each language names itself.
 */
data class ExtensionPropertyReference(
    val name: String,
    val freeName: String?,
)

/**
 * The kind of declaration a callee is declared in: a package (a top-level function), a class (an
 * instance member), an object — named, anonymous or companion — or another callable (a local
 * function, reached bare like a top-level one).
 */
enum class CalleeOwner {
    PACKAGE,
    CLASS,
    OBJECT,
    LOCAL,
}

/**
 * Utility to resolve parameter names from Kotlin calls using PSI and classpath reflection.
 */
/**
 * The RECEIVER's simple name for a call that is the selector of `Receiver.call(...)`, else null.
 *
 * PSI hangs the receiver off the PARENT rather than the call, so a call expression on its own
 * cannot tell `ParticleUtil.destroy(...)` from a bare `destroy(...)`. Anything resolving a callee
 * by short name alone is one same-named function away from answering about the wrong one.
 *
 * Only a plain name is returned — an object or class the owner check below can match. A receiver
 * that is an expression has no name to compare and falls back to the old behaviour.
 */
private fun receiverOwnerName(call: KtCallExpression): String? {
    val parent = call.parent as? KtDotQualifiedExpression ?: return null
    if (parent.selectorExpression !== call) return null
    return (parent.receiverExpression as? KtNameReferenceExpression)?.getReferencedName()
}

/**
 * The function an UNQUALIFIED call inside a class/object body dispatches to, looked up through
 * the ENCLOSING type and its supertype chain (by name, depth-limited) — an inherited member is
 * invisible to the plain first-match lookup. Worse, [KtoxResolution.resolveSymbol] answers the
 * FIRST declaration of the simple name, which may be a same-named PROPERTY (questkit's ambient
 * `QuestDslContext.quest` beside `QuestEngine.quest`/`QuestContent.quest`): the parameter answer
 * then collapses to empty and every named/defaulted argument at the call site emits misaligned —
 * a trailing lambda lands in the first defaulted slot, silently.
 *
 * FUNCTIONS only, hierarchy owners preferred, a lone function candidate wins outright; anything
 * ambiguous returns null so the previous behaviour decides.
 */
private fun resolveEnclosingHierarchyFunction(
    call: KtCallExpression,
    name: String,
    fileTranspiler: KtFileTranspiler,
): KtNamedDeclaration? {
    val functions = fileTranspiler.resolveSymbols(name).filterIsInstance<KtNamedFunction>()
    if (functions.isEmpty()) return null
    val enclosing = call.getStrictParentOfType<KtClassOrObject>()
    if (enclosing != null) {
        val ownerNames = mutableSetOf<String>()
        var frontier = listOf(enclosing)
        var depth = 0
        while (frontier.isNotEmpty() && depth < 6) {
            val next = mutableListOf<KtClassOrObject>()
            for (cls in frontier) {
                val clsName = cls.name ?: continue
                if (!ownerNames.add(clsName)) continue
                for (entry in cls.superTypeListEntries) {
                    val superName = (entry.typeReference?.typeElement as? KtUserType)?.referencedName ?: continue
                    (fileTranspiler.resolveSymbol(superName) as? KtClassOrObject)?.let { next.add(it) }
                }
            }
            frontier = next
            depth++
        }
        functions.firstOrNull { it.containingClassOrObject?.name in ownerNames }?.let { return it }
    }
    return functions.singleOrNull()
}

object KtSymbolResolver {
    /**
     * Resolves the parameter names for the function or constructor called by [call].
     * Returns a list of parameter names, which may contain nulls if names are not available.
     */
    fun resolveParameterNames(
        call: KtCallExpression,
        fileTranspiler: KtFileTranspiler,
    ): List<String?> = resolveParameterInfo(call, fileTranspiler).map { it.name }

    /**
     * Resolves the full parameter list (names + default-value presence) for the function or
     * constructor called by [call]. Source symbols resolve via PSI; classpath symbols resolve via
     * Kotlin reflection so that named arguments and omitted defaulted slots lower correctly for
     * classes consumed from jars (the only real ktox environment) — see [ResolvedParamInfo].
     */
    fun resolveParameterInfo(
        call: KtCallExpression,
        fileTranspiler: KtFileTranspiler,
    ): List<ResolvedParamInfo> {
        // The FRONTEND's own answer, stamped before the lowering renamed the callee (#210).
        // Choosing between same-named overloads is overload resolution, and the name lookup below
        // cannot do it — `parent.addNewModifier(...)` matches the engine's native member AND a
        // KClass-typed extension of that name, and it takes whichever the module index yields.
        call.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.let { return it.valueParameters }
        // A call THROUGH a function value takes the function type's parameters, which declare no defaults, and has no
        // declaration to find by name: the `invoke` a name lookup found was whichever program class declares one, and
        // its defaulted parameters padded the call with nils (`cb(sig, nil, nil, nil)`), a trailing lambda after them.
        if (call.getUserData(KtoxLoweringPass.FUNCTION_VALUE_INVOKE) == true || KtoxAnalysis.invokesFunctionValue(call)) {
            return emptyList()
        }
        // Resolve the function/constructor to get its parameter list.
        val resolved =
            when (val callee = call.calleeExpression) {
                is KtNameReferenceExpression -> {
                    // The SOURCE callee (lowering stamp) — parameter lists live on the source symbol.
                    val name = call.sourceCalleeName() ?: callee.getReferencedName()
                    // QUALIFIED FIRST. In `Foo.bar(...)` this call's own callee is the bare `bar`;
                    // the receiver sits on the PARENT dot-qualified expression, so resolving the
                    // short name alone matches any `bar` in the module. That is not a near miss:
                    // the parameter list it returns belongs to another function, named arguments
                    // are bound by INDEX against it, and the result is silently wrong code.
                    // `ParticleUtil.destroy(p, immediate = true)` found a one-parameter
                    // `Particle.destroy(immediate)`, wrote `true` into slot 0 over the particle,
                    // and emitted `destroy(true)`. Valid Kotlin, wrong Lua, nothing to say so.
                    // Matched by OWNER rather than by a dotted string: the index is keyed on simple
                    // names across the whole source set, so this is the only form that answers
                    // when the receiver's declaration lives in another file — which is the normal
                    // case and the one a single-file repro will not show you.
                    receiverOwnerName(call)
                        ?.let { owner ->
                            fileTranspiler.resolveSymbols(name).firstOrNull { it.containingClassOrObject?.name == owner }
                        }
                        ?: resolveEnclosingHierarchyFunction(call, name, fileTranspiler)
                        ?: fileTranspiler.resolveSymbol(name)
                }

                is KtDotQualifiedExpression -> {
                    val name = (callee.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()
                    // Try to resolve the full expression (a qualified engine call), falling back to
                    // the short name (a qualified name might be an import).
                    fileTranspiler.resolveSymbol(callee.text)
                        ?: name?.let { fileTranspiler.resolveSymbol(it) }
                }

                else -> {
                    null
                }
            }

        return when (resolved) {
            is KtNamedFunction -> resolved.valueParameters.map { ResolvedParamInfo(it.name, it.hasDefaultValue()) }
            is KtClass ->
                resolved.primaryConstructorParameters.map {
                    ResolvedParamInfo(it.name, it.hasDefaultValue())
                }
            is KtConstructor<*> -> resolved.valueParameters.map { ResolvedParamInfo(it.name, it.hasDefaultValue()) }
            null -> resolveViaClasspath(call, fileTranspiler)
            else -> emptyList()
        }
    }

    /**
     * The callee's PSI parameter list when the callee is a SOURCE symbol (null for classpath
     * symbols) — for backends that need the actual default-value EXPRESSIONS, e.g. C++ call
     * sites materializing skipped defaulted slots inline (C++ cannot skip middle arguments).
     */
    fun resolvePsiParameters(
        call: KtCallExpression,
        fileTranspiler: KtFileTranspiler,
    ): List<KtParameter>? {
        val resolved =
            when (val callee = call.calleeExpression) {
                is KtNameReferenceExpression ->
                    fileTranspiler.resolveSymbol(call.sourceCalleeName() ?: callee.getReferencedName())
                is KtDotQualifiedExpression -> {
                    val name = (callee.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()
                    fileTranspiler.resolveSymbol(callee.text) ?: name?.let { fileTranspiler.resolveSymbol(it) }
                }
                else -> null
            }
        // A classpath MOCK (createKtClassMock / createKtFunctionMock) carries synthetic `= null`
        // defaults that record default-PRESENCE only, never the real value. Callers that render the
        // default literal (C++ inline materialization) must not see them — return null so they fall
        // back to value-initialization. Default-presence for such callees comes from
        // [resolveParameterInfo]'s ResolvedParamInfo.hasDefault (Kotlin metadata), not from here.
        if (resolved?.getUserData(KtoxResolution.CLASSPATH_ORIGIN) != null) return null
        return when (resolved) {
            is KtNamedFunction -> resolved.valueParameters
            is KtClass -> resolved.primaryConstructorParameters
            is KtConstructor<*> -> resolved.valueParameters
            else -> null
        }
    }

    /**
     * Parameters of a member function called on a CLASSPATH receiver, or null when the call is not
     * one (no receiver, an untypable receiver, or a type that is not on the classpath).
     *
     * Typed by the compiler rather than by the callee's name: a bare name matches any member of
     * that name anywhere, which is how a named argument once bound against the wrong function
     * entirely (#207). The receiver's type is the only thing that identifies WHICH member this is.
     */
    private fun classpathMemberParams(call: KtCallExpression): List<ResolvedParamInfo>? {
        val qualified = call.parent as? KtDotQualifiedExpression ?: return null
        if (qualified.selectorExpression !== call) return null
        // The SOURCE name, not the emitted one: core rewrites a qualified callee to its native
        // name BEFORE emission, so by now this reads `ApplyDataDrivenModifier` while the Kotlin
        // member it has to be matched against is `applyDataDrivenModifier`.
        val name =
            call.sourceCalleeName()
                ?: (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
                ?: return null
        val receiverFqn = KtoxAnalysis.typeFqnOf(qualified.receiverExpression) ?: return null
        val cls = forName(receiverFqn) ?: return null
        // getMethods() covers inherited and interface-declared members, which is where the engine
        // APIs actually live (BaseNPC's are spread across a supertype chain).
        val method = cls.methods.firstOrNull { it.name == name } ?: return null
        return functionParams(method)
    }

    private fun resolveViaClasspath(
        call: KtCallExpression,
        fileTranspiler: KtFileTranspiler,
    ): List<ResolvedParamInfo> {
        // A MEMBER function on a classpath type — which is every engine API there is. Neither
        // branch below can find one: the callee NAME is not a class and not a top-level facade, so
        // resolution returned nothing and the caller saw a function with no parameters at all.
        //
        // That is invisible for most things and wrong for defaults: with no parameter list there is
        // nothing to pad against, so an omitted trailing default was dropped from the native call
        // and the engine got fewer arguments than the Kotlin said it did (KTOX-ISSUES #208).
        //
        // The RECEIVER is the way in — ask the compiler what type it is, load that class, and read
        // the real defaults out of Kotlin metadata.
        classpathMemberParams(call)?.let { return it }

        val calleeText = call.sourceCalleeName() ?: call.calleeExpression?.text ?: return emptyList()
        val fqn = fileTranspiler.resolveFqn(calleeText, fileTranspiler.file) ?: return emptyList()
        val simpleName = fqn.substringAfterLast('.')

        // A class constructor (loaded through the project-classpath loader, not the plugin's own).
        forName(fqn)?.let { cls ->
            constructorParams(cls)?.let { return it }
        }

        // A top-level function on its file facade (…Kt class).
        val pkg = fqn.substringBeforeLast('.')
        val facade = forName("$pkg.${simpleName.replaceFirstChar { it.uppercase() }}Kt") ?: return emptyList()
        val method = facade.methods.find { it.name == simpleName } ?: return emptyList()
        return functionParams(method)
    }

    /**
     * The primary constructor's parameters via Kotlin metadata (declared names + `isOptional`),
     * falling back to java reflection (synthetic `argN` names keep the reorderer's positional
     * fallback working; defaults are unknowable there).
     */
    private fun constructorParams(cls: Class<*>): List<ResolvedParamInfo>? {
        try {
            cls.kotlin.primaryConstructor?.let { ctor ->
                return ctor.parameters
                    .filter { it.kind == KParameter.Kind.VALUE }
                    .map { ResolvedParamInfo(it.name, it.isOptional) }
            }
        } catch (t: Throwable) {
            // Not a Kotlin class / unsupported metadata — fall through to java reflection.
        }
        // Known limitation (docs/known-limitations.md): a non-Kotlin (plain Java) class has no
        // @Metadata, so java reflection yields `arg0, arg1, …` (unless compiled with -parameters).
        // Named arguments then match nothing and collapse positionally.
        return cls.constructors
            .firstOrNull()
            ?.parameters
            ?.map { ResolvedParamInfo(it.name, hasDefault = false) }
    }

    /** [constructorParams]' equivalent for a top-level function's facade method. */
    private fun functionParams(method: java.lang.reflect.Method): List<ResolvedParamInfo> {
        try {
            method.kotlinFunction?.let { fn ->
                return fn.parameters
                    .filter { it.kind == KParameter.Kind.VALUE }
                    .map { ResolvedParamInfo(it.name, it.isOptional) }
            }
        } catch (_: Throwable) {
            // Not a Kotlin function / unsupported metadata — fall through to java reflection.
        }
        return method.parameters.map { ResolvedParamInfo(it.name, hasDefault = false) }
    }
}
