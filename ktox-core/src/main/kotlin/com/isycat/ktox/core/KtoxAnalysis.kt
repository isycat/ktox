package com.isycat.ktox.core

import org.jetbrains.kotlin.com.intellij.openapi.project.Project
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.resolve.BindingContext
import org.jetbrains.kotlin.resolve.calls.util.getResolvedCall
import org.jetbrains.kotlin.resolve.descriptorUtil.fqNameSafe
import org.jetbrains.kotlin.types.KotlinType
import java.util.Collections
import java.util.WeakHashMap

/**
 * The COMPILER-BACKED type oracle. Types are never ambiguous in successfully compiled
 * Kotlin — the frontend has already proven every expression's type — so resolution
 * questions are answered here from real K1 analysis ([BindingContext]) rather than
 * re-derived with PSI-walking heuristics. The heuristic paths remain only as fallback
 * for PSI subtrees SYNTHESIZED or REWRITTEN by the lowering (those don't exist in the
 * analyzed tree, so the oracle answers null for them).
 *
 * Wiring: each [KotlinParser] registers an analysis provider for the PSI [Project] it
 * owns; analysis runs lazily over the parser's full parsed-file set (including
 * resolution-only sources of local project dependencies) on the first query, and is
 * re-computed only when new files are parsed afterwards. [prime] forces the analysis
 * BEFORE the lowering mutates a tree — the computed context stays keyed to the pristine
 * node identities.
 */
object KtoxAnalysis {
    /** The members every type has and no `by` clause forwards — see [delegatedMembersOf]. */
    private val ANY_MEMBERS = setOf("equals", "hashCode", "toString")

    // WEAK on both sides: the map key is the parser's Project, and a strongly-held provider
    // lambda captures the parser → environment → THAT SAME PROJECT, which would pin every
    // entry (and its recorded analysis) forever. The owning [KotlinParser] keeps the only
    // strong reference to its provider; when the parser goes away, the entry evicts.
    private val providers: MutableMap<Project, java.lang.ref.WeakReference<(KtElement) -> BindingContext?>> =
        Collections.synchronizedMap(WeakHashMap())

    /**
     * Called by [KotlinParser] to install its lazy analysis for the PSI project it owns.
     * The provider resolves the CONTAINING TOP-LEVEL DECLARATION of the passed element on
     * demand and returns the trace context. The caller MUST hold [provider] strongly for
     * as long as it wants the oracle wired (only a [java.lang.ref.WeakReference] is
     * retained here).
     */
    fun registerProvider(
        project: Project,
        provider: (KtElement) -> BindingContext?,
    ) {
        providers[project] = java.lang.ref.WeakReference(provider)
    }

    /** Called by [KotlinParser.close] to drop the analysis wiring promptly. */
    fun unregisterProvider(project: Project) {
        providers.remove(project)
    }

    /**
     * Force the analysis of [element]'s containing top-level declaration NOW. The lowering
     * calls this per declaration before mutating it: analysis of a half-rewritten
     * declaration would see non-compiling Kotlin, and a later lazy trigger would do
     * exactly that.
     */
    fun prime(element: KtElement) {
        providers[element.project]?.get()?.invoke(element)
    }

    private val batchPrimers: MutableMap<Project, java.lang.ref.WeakReference<(Collection<org.jetbrains.kotlin.psi.KtFile>) -> Unit>> =
        Collections.synchronizedMap(WeakHashMap())

    /** Registered by the parser alongside its provider — see [KotlinParser.primeAllDeclarations]. */
    fun registerBatchPrimer(
        project: Project,
        primer: (Collection<org.jetbrains.kotlin.psi.KtFile>) -> Unit,
    ) {
        batchPrimers[project] = java.lang.ref.WeakReference(primer)
    }

    /**
     * Force the analysis of EVERY top-level declaration of [files] in one batched analyzer
     * pass on the parser that owns them (files parse under one [KotlinParser]'s project; a
     * different transpiler instance can still prime them through this registry). The
     * per-declaration on-demand path pays full analyzer machinery per call — batching a
     * real project's 1000+ declarations is the difference between ~14s and one pass.
     */
    fun primeAll(files: Collection<org.jetbrains.kotlin.psi.KtFile>) {
        files.groupBy { it.project }.forEach { (project, group) ->
            val batch = batchPrimers[project]?.get()
            if (batch != null) {
                batch(group)
            } else {
                group.forEach { file -> file.declarations.forEach { prime(it) } }
            }
        }
    }

    /** The analysis context owning [expr]'s tree, or null when its parser never registered. */
    fun contextOf(expr: KtExpression): BindingContext? = providers[expr.project]?.get()?.invoke(expr)

    /**
     * The PROVEN type of [expr] as a Kotlin FQN string with `?` for nullable
     * (`com.isycat.pocket.shared.PlayerScore?`) and no type arguments — the SMART-CAST
     * (narrowed) type when the frontend recorded one, else the expression type. Null when
     * [expr] is not part of the analyzed tree (a lowering-synthesized node), the type is
     * an error type (didn't resolve against the analysis classpath), or analysis is
     * unavailable.
     */
    fun typeFqnOf(expr: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.typeFqnOf") {
            val context = contextOf(expr) ?: return@count null
            val type =
                context[BindingContext.SMARTCAST, expr]?.defaultType
                    ?: context.getType(expr)
                    ?: return@count null
            fqnOf(type)
        }

    /**
     * The TYPE ARGUMENTS of [expr]'s type, as FQNs — `List<String>` answers ["kotlin.String"].
     *
     * [typeFqnOf] deliberately drops them (a raw FQN is what receiver routing keys on), but a
     * String-receiver collection op is told from its neighbours by its ELEMENT type and nothing
     * else: `"abcdef".chunked(2)` is a List<String> and `"abc".toList()` a List<Char>, and the two
     * have to be re-shaped differently (KTOX-ISSUES #235). Empty when the type has no arguments or
     * analysis is unavailable.
     */
    fun typeArgumentFqns(expr: KtExpression): List<String> =
        KtoxTiming.count("KtoxAnalysis.typeArgumentFqns") {
            val context = contextOf(expr) ?: return@count emptyList()
            val type = context.getType(expr) ?: return@count emptyList()
            type.arguments.map { fqnOf(it.type) ?: "?" }
        }

    /**
     * The parameters [call] SUPPLIES a value for, in declaration order, each mapped to the
     * [ValueArgument]s that fill it — several for a vararg, none for a parameter left to its default.
     *
     * The emitters render arguments positionally, so `indexOf(x, 2)` and `indexOf(x, true)` are
     * indistinguishable to them: both are "two arguments", and reading the second as a startIndex is
     * how `ignoreCase = true` became a search POSITION (KTOX-ISSUES #235). Overload resolution and
     * argument mapping are the frontend's job and it has already done both; this hands that answer
     * to the lowering, which stamps it for the emitters.
     *
     * Null — never an empty map — when [call] is outside the analyzed tree or unresolved, so a
     * caller cannot mistake "not analyzed" for "nothing supplied".
     */
    fun suppliedArguments(
        call: KtCallExpression,
    ): Map<String, List<org.jetbrains.kotlin.psi.ValueArgument>>? =
        KtoxTiming.count("KtoxAnalysis.suppliedArguments") {
            val context = contextOf(call) ?: return@count null
            val resolved = call.getResolvedCall(context) ?: return@count null
            val supplied = LinkedHashMap<String, List<org.jetbrains.kotlin.psi.ValueArgument>>()
            for (parameter in resolved.resultingDescriptor.valueParameters) {
                val argument = resolved.valueArguments[parameter] ?: continue
                if (argument is org.jetbrains.kotlin.resolve.calls.model.DefaultValueArgument) continue
                val arguments = argument.arguments
                if (arguments.isEmpty()) continue
                supplied[parameter.name.asString()] = arguments
            }
            supplied
        }

    /**
     * The function [call] ACTUALLY resolves to, as the frontend's own overload resolution bound it.
     *
     * Looking a callee up by NAME cannot answer this. `parent.addNewModifier(caster, null, "X")`
     * matches both the engine's native member and a same-named `KClass`-typed extension, and taking
     * whichever the module index yields first is not a near miss:
     *  - the extension declares no defaults, so the omitted trailing slot went unpadded and the
     *    engine counted three arguments where it wanted four;
     *  - a named argument found no parameter of that name, fell back to positional, and put the
     *    modifier's NAME in the CASTER slot (`AddNewModifier("PrestigeDiamondModifier")`);
     *  - and a language that renders an extension as a free function routed a MEMBER call into it.
     * Valid target code every time, the wrong call every time, and nothing anywhere to say so.
     * Overload resolution is the compiler's job and it has already done it (#210).
     *
     * Null when [call] is not part of the analyzed tree (a lowering-SYNTHESIZED node never was) or
     * analysis is unavailable — callers fall back to name-based resolution.
     */
    fun resolvedCallee(call: KtCallExpression): ResolvedCallee? =
        KtoxTiming.count("KtoxAnalysis.resolvedCallee") {
            val context = contextOf(call) ?: return@count null
            calleeOf(call.getResolvedCall(context)?.resultingDescriptor ?: return@count null)
        }

    /**
     * The frontend's callee of a NAMED-INFIX call (`a says b`), by [resolvedCallee]'s rule: the
     * operation reference is the call's callee, and it resolves like any other. A stdlib callee
     * (`Boolean.or`, `Int.shl`) answers null — those are the operators the emitters own.
     */
    fun resolvedInfixCallee(binary: org.jetbrains.kotlin.psi.KtBinaryExpression): ResolvedCallee? =
        KtoxTiming.count("KtoxAnalysis.resolvedInfixCallee") {
            val context = contextOf(binary) ?: return@count null
            calleeOf(binary.operationReference.getResolvedCall(context)?.resultingDescriptor ?: return@count null)
        }

    /**
     * The receiver type a lambda literal binds as its own `this` (`T.() -> R`), or null for a
     * plain lambda. The frontend types the literal from the parameter it is passed to (or the
     * declaration it initializes), so a user DSL block is told apart from an `it` lambda here.
     */
    fun lambdaReceiverFqn(lambda: org.jetbrains.kotlin.psi.KtLambdaExpression): String? =
        KtoxTiming.count("KtoxAnalysis.lambdaReceiverFqn") {
            val context = contextOf(lambda) ?: return@count null
            val literal = context[BindingContext.FUNCTION, lambda.functionLiteral] ?: return@count null
            literal.extensionReceiverParameter?.type?.let { fqnOf(it) }?.removeSuffix("?")
        }

    /**
     * Whether `value.fn(args)` INVOKES a function VALUE typed with a receiver (`fn: T.() -> R`),
     * the qualifier being the function's first argument: the frontend resolves such a call to
     * `kotlin.FunctionN.invoke` with the qualifier as that invoke's extension receiver. A method
     * call on the qualifier it is not, and rendered as one it was a nil method in lua and a
     * TypeError in JS.
     */
    fun invokesReceiverFunctionValue(call: KtCallExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.invokesReceiverFunctionValue") {
            val context = contextOf(call) ?: return@count false
            val resolved = call.getResolvedCall(context) ?: return@count false
            val descriptor = resolved.resultingDescriptor
            if (descriptor.name.asString() != "invoke") return@count false
            val owner = descriptor.containingDeclaration.fqNameSafe.asString()
            if (!owner.startsWith("kotlin.Function") && !owner.startsWith("kotlin.jvm.functions.")) return@count false
            resolved.extensionReceiver != null &&
                (call.parent as? org.jetbrains.kotlin.psi.KtQualifiedExpression)?.selectorExpression === call
        }

    /**
     * Whether a bare call `name(args)` is Kotlin's variable-as-function form on a PROPERTY —
     * `speaker { }` resolving to `invoke` on the class of the property `speaker` — as opposed
     * to a local or a parameter holding the value. The name is then a property READ, never a
     * function that happens to share it.
     */
    fun implicitInvokeOnProperty(call: KtCallExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.implicitInvokeOnProperty") {
            val context = contextOf(call) ?: return@count false
            val resolved =
                call.getResolvedCall(context)
                    as? org.jetbrains.kotlin.resolve.calls.model.VariableAsFunctionResolvedCall
                    ?: return@count false
            resolved.variableCall.resultingDescriptor is org.jetbrains.kotlin.descriptors.PropertyDescriptor
        }

    /**
     * The arguments a call supplies to a vararg parameter that is NOT the last parameter — Kotlin
     * fills it positionally and reaches what follows by name — with that parameter's name; null
     * for any other call. Neither target has a rest parameter anywhere but last, so the lowering
     * packs these into one array argument ([KtoxLoweringPass.packLeadingVararg]).
     */
    fun leadingVarargArguments(call: KtCallExpression): Pair<String, List<org.jetbrains.kotlin.psi.ValueArgument>>? =
        KtoxTiming.count("KtoxAnalysis.leadingVarargArguments") {
            val context = contextOf(call) ?: return@count null
            val resolved = call.getResolvedCall(context) ?: return@count null
            // A STDLIB callee is not the function that gets called (`split(vararg delimiters, ..)`
            // lowers to the runtime's own helper, which takes them positionally).
            if (resolved.resultingDescriptor.fqNameSafe.asString().startsWith("kotlin.")) return@count null
            val params = resolved.resultingDescriptor.valueParameters
            val vararg = params.firstOrNull { it.varargElementType != null } ?: return@count null
            if (vararg.index == params.size - 1) return@count null
            val supplied = resolved.valueArguments[vararg] ?: return@count null
            vararg.name.asString() to supplied.arguments
        }

    /**
     * A STDLIB callee is not the function that gets called. `s.startsWith(p)` is emitted as the
     * ktox runtime's own `ktox_startsWith(s, p)`, which has its own arity and its own parameter
     * names — so Kotlin's (`ignoreCase = false` and all) would pad an argument the target never
     * had. Overload ambiguity is a USER-code problem; leave the mappings alone.
     */
    private fun calleeOf(descriptor: org.jetbrains.kotlin.descriptors.CallableDescriptor): ResolvedCallee? {
        if (descriptor.fqNameSafe.asString().startsWith("kotlin.")) return null
        val extensionReceiver = descriptor.extensionReceiverParameter
        return ResolvedCallee(
            valueParameters =
                descriptor.valueParameters.map {
                    ResolvedParamInfo(
                        it.name.asString(),
                        generateSequence(it) { p -> p.overriddenDescriptors.firstOrNull() }
                            .any { p -> p.declaresDefaultValue() },
                    )
                },
            isExtension = extensionReceiver != null,
            receiverFqn =
                (extensionReceiver?.type ?: descriptor.dispatchReceiverParameter?.type)
                    ?.let { fqnOf(it) }
                    ?.removeSuffix("?"),
            declaration =
                org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(descriptor)
                    as? org.jetbrains.kotlin.psi.KtNamedFunction,
        )
    }

    /**
     * The EXTENSION RECEIVER TYPE of a bound `recv::member` callable reference, as a base FQN with
     * no nullability marker — or null when the frontend bound the reference to a MEMBER, when the
     * target is stdlib, or when analysis is unavailable.
     *
     * A reference carries no argument list, so the member-vs-extension classification a CALL site
     * makes has nothing to key on. `parent::hasModifier` names both the engine's `String` member and
     * ktox-dota-lib's `KClass` extension, and the expansion took the member — a colon call on a
     * handle with no such method, silent (#213). The frontend already chose; this asks which.
     */
    fun extensionReceiverFqnOfReference(e: org.jetbrains.kotlin.psi.KtCallableReferenceExpression): String? =
        KtoxTiming.count("KtoxAnalysis.extensionReceiverFqnOfReference") {
            val context = contextOf(e) ?: return@count null
            val descriptor =
                e.callableReference.getResolvedCall(context)?.resultingDescriptor
                    ?: context[BindingContext.REFERENCE_TARGET, e.callableReference]
                        as? org.jetbrains.kotlin.descriptors.CallableDescriptor
                    ?: return@count null
            // Same carve-out as [resolvedCallee]: a stdlib callable is not the function that gets
            // called — it is emitted as the ktox runtime's own helper, with its own face.
            if (descriptor.fqNameSafe.asString().startsWith("kotlin.")) return@count null
            val receiverType = descriptor.extensionReceiverParameter?.type ?: return@count null
            fqnOf(receiverType)?.removeSuffix("?")
        }

    /**
     * The ROOT declaration an `override` member overrides — the one with no `override` of its
     * own, reached through the frontend's overridden-descriptor chain — when that root is a
     * SOURCE function; null for a non-override, a root on the classpath, or no analysis.
     *
     * Which overloads a member has is a fact about the class that DECLARES it, so an override
     * emits under the root's name: the base's call sites reach the override only there. A
     * by-name walk of the supertype list cannot pair an override with its root among overloads
     * (`f(Int)` beside `f(String)`); the frontend already has.
     */
    fun overriddenSourceRoot(function: org.jetbrains.kotlin.psi.KtNamedFunction): org.jetbrains.kotlin.psi.KtNamedFunction? =
        KtoxTiming.count("KtoxAnalysis.overriddenSourceRoot") {
            if (!function.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD)) return@count null
            // A declaration the LOWERING wrote (a delegation forwarder) was never analyzed: the
            // lazy resolver has no descriptor for it and says so by throwing, not by answering null.
            if (function.getUserData(KtoxLoweringPass.SYNTHESIZED_DECLARATION) == true) return@count null
            val context = contextOf(function) ?: return@count null
            val descriptor =
                try {
                    context[BindingContext.FUNCTION, function]
                } catch (e: org.jetbrains.kotlin.resolve.lazy.NoDescriptorForDeclarationException) {
                    null
                } ?: return@count null
            // Level order over every overridden descriptor: the first root that maps back to a
            // source declaration answers, whichever supertype-list position it sits at.
            var frontier: List<org.jetbrains.kotlin.descriptors.FunctionDescriptor> = listOf(descriptor)
            var depth = 0
            while (frontier.isNotEmpty() && depth < MAX_OVERRIDE_WALK) {
                val next = mutableListOf<org.jetbrains.kotlin.descriptors.FunctionDescriptor>()
                for (candidate in frontier) {
                    val overridden = candidate.overriddenDescriptors
                    if (overridden.isEmpty()) {
                        if (candidate === descriptor) continue
                        val declaration =
                            org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(candidate.original)
                                as? org.jetbrains.kotlin.psi.KtNamedFunction
                        if (declaration != null && declaration !== function) return@count declaration
                    } else {
                        next += overridden
                    }
                }
                frontier = next
                depth++
            }
            null
        }

    private const val MAX_OVERRIDE_WALK = 32

    /**
     * Whether the left side of a `::` reference is a TYPE (`Npc::poke` — UNBOUND, the first call
     * argument IS the receiver) rather than an EXPRESSION (`npc::poke` — the receiver is bound).
     * Null when analysis is unavailable.
     *
     * The PSI cannot tell them apart: `Npc` and `npc` are both name references, and deciding by
     * looking the name up among SOURCE declarations calls every CLASSPATH type an expression — so
     * `SameNameNPC::poke` rendered the type NAME as the receiver value.
     */
    fun referenceLhsIsType(e: org.jetbrains.kotlin.psi.KtCallableReferenceExpression): Boolean? =
        KtoxTiming.count("KtoxAnalysis.referenceLhsIsType") {
            val context = contextOf(e) ?: return@count null
            val receiver = e.receiverExpression ?: return@count null
            val lhs = context[BindingContext.DOUBLE_COLON_LHS, receiver] ?: return@count null
            lhs is org.jetbrains.kotlin.types.expressions.DoubleColonLHS.Type
        }

    /**
     * The OUTER class of the companion object this reference's target belongs to, or null when the
     * target is not a companion member.
     *
     * Asked of the DESCRIPTOR rather than the receiver, because the receiver is spelled three ways for
     * the same static and none of them is decisive: `Card.Companion::isSet` is a dot-qualified
     * expression, `Card::isSet` is a type, `Companion::isSet` is an object name. The declaration the
     * frontend bound is the same in all three.
     *
     * A PLAIN object is deliberately not reported: `Obj::member` already has its own routing, which
     * refuses an instance-like object loudly (#152), and answering here would quietly take that over.
     */
    fun referenceStaticOwnerName(e: org.jetbrains.kotlin.psi.KtCallableReferenceExpression): String? =
        KtoxTiming.count("KtoxAnalysis.referenceStaticOwnerName") {
            val context = contextOf(e) ?: return@count null
            val descriptor =
                e.callableReference.getResolvedCall(context)?.resultingDescriptor
                    ?: context[BindingContext.REFERENCE_TARGET, e.callableReference]
                        as? org.jetbrains.kotlin.descriptors.CallableDescriptor
                    ?: return@count null
            val owner =
                descriptor.containingDeclaration as? org.jetbrains.kotlin.descriptors.ClassDescriptor
                    ?: return@count null
            if (!owner.isCompanionObject) return@count null
            (owner.containingDeclaration as? org.jetbrains.kotlin.descriptors.ClassDescriptor)?.name?.asString()
        }

    /**
     * Everything the lowering needs to REPLACE an unbound `Type::member` reference with the lambda
     * Kotlin defines it as — see [KtoxLoweringPass.rewriteUnboundMemberReferences].
     *
     * Deliberately NO `kotlin.*` carve-out, unlike [resolvedCallee] and
     * [extensionReceiverFqnOfReference]: those answer "what does this call site's own emission look
     * like", where a stdlib callable is not the function that gets called. This answers "what access
     * does this reference NAME", and the stdlib members are precisely the ones that must be lowered —
     * `String::isEmpty` has to become the read `it.isEmpty()` so the mapping fires (#253).
     *
     * [callArity] — how many arguments the call site passes, receiver included — is read from the
     * EXPECTED type, not from the reference's own. They differ exactly when Kotlin ADAPTS the
     * reference: `Card::tag` for `tag(prefix: String, loud: Boolean = false)` assigned to a
     * `(Card, String) -> String` is a `KFunction3` whose call site passes TWO arguments, and
     * synthesizing the third slot would hand the callee an explicit nil where Kotlin hands it the
     * declared default. A vararg collapses the same way (`(Card, String) -> Int` over
     * `all(vararg names: String)`). The reference's own type is the fallback, for the shapes where no
     * expected type was recorded; null when neither is a function/property type, which is the caller's
     * cue to leave the reference alone for the loud rejection.
     */
    fun referenceTargetOfReference(e: org.jetbrains.kotlin.psi.KtCallableReferenceExpression): ReferenceTarget? =
        KtoxTiming.count("KtoxAnalysis.referenceTargetOfReference") {
            val context = contextOf(e) ?: return@count null
            val descriptor =
                e.callableReference.getResolvedCall(context)?.resultingDescriptor
                    ?: context[BindingContext.REFERENCE_TARGET, e.callableReference]
                        as? org.jetbrains.kotlin.descriptors.CallableDescriptor
                    ?: return@count null
            val callArity =
                referenceCallArity(context[BindingContext.EXPECTED_EXPRESSION_TYPE, e])
                    ?: referenceCallArity(context.getType(e))
                    ?: return@count null
            val receiverParameter =
                descriptor.extensionReceiverParameter ?: descriptor.dispatchReceiverParameter
            val lhsType =
                e.receiverExpression
                    ?.let { context[BindingContext.DOUBLE_COLON_LHS, it] }
                    ?.let { it as? org.jetbrains.kotlin.types.expressions.DoubleColonLHS.Type }
                    ?.type
            ReferenceTarget(
                targetFqn = descriptor.fqNameSafe.asString(),
                callArity = callArity,
                isProperty = descriptor is org.jetbrains.kotlin.descriptors.PropertyDescriptor,
                // The LHS type is what the synthesized parameter IS (`String::isEmpty` takes a
                // String, though the extension it binds declares CharSequence); the declared
                // receiver stands in only when the frontend recorded no LHS type.
                receiverTypeFqn =
                    (lhsType ?: receiverParameter?.type)?.let { fqnOf(it) }?.removeSuffix("?"),
                // A VARARG slot takes an ELEMENT, not the array the descriptor declares it as — the
                // reference `(Card, String) -> Int` over `all(vararg names: String)` passes one String.
                valueParameterTypeFqns =
                    descriptor.valueParameters.map { param -> parameterTypeFqn(param.varargElementType ?: param.type) },
                varargElementTypeFqn =
                    descriptor.valueParameters
                        .lastOrNull()
                        ?.varargElementType
                        ?.let { parameterTypeFqn(it) },
                callee =
                    ResolvedCallee(
                        valueParameters =
                            descriptor.valueParameters.map {
                                ResolvedParamInfo(
                            it.name.asString(),
                            generateSequence(it) { p -> p.overriddenDescriptors.firstOrNull() }
                                .any { p -> p.declaresDefaultValue() },
                        )
                            },
                        isExtension = descriptor.extensionReceiverParameter != null,
                    ),
            )
        }

    /**
     * A synthesized parameter's declared type, or null when it is not a CLASS type — a type parameter
     * has no name a declaration could be written with, and guessing one would put a fabricated type in
     * the tree. An untyped slot is the honest answer there.
     */
    private fun parameterTypeFqn(type: KotlinType): String? =
        type
            .takeIf { it.constructor.declarationDescriptor is org.jetbrains.kotlin.descriptors.ClassDescriptor }
            ?.let { fqnOf(it) }

    /**
     * The number of arguments a callable-reference [type] is called with, receiver included — the
     * arity encoded in its `KFunction`/`KProperty` name. Null when [type] is neither.
     */
    private fun referenceCallArity(type: KotlinType?): Int? {
        val simple = type?.constructor?.declarationDescriptor?.name?.asString() ?: return null
        return REFERENCE_TYPE_ARITY.matchEntire(simple)?.groupValues?.get(1)?.toIntOrNull()
    }

    private val REFERENCE_TYPE_ARITY =
        Regex("K?(?:Suspend)?(?:Function|Property|MutableProperty)(\\d+)")

    /**
     * The RESOLVED type of a TYPE REFERENCE as a base FQN, typealiases EXPANDED
     * (`VectorWeak` → `kotlin.collections.List`). Compiled signatures erase aliases, so
     * anything that must agree with a JAR-FACE view of a declaration — extension free-face
     * naming, receiver routing — keys on this, never on the reference's source text (#127:
     * the lib emitted `VectorWeak_N_ext_*` definitions while consumers called the
     * classpath-derived `List_N_ext_*`).
     */
    fun typeFqnOfTypeReference(ref: org.jetbrains.kotlin.psi.KtTypeReference): String? =
        KtoxTiming.count("KtoxAnalysis.typeFqnOfTypeReference") {
            val context = providers[ref.project]?.get()?.invoke(ref) ?: return@count null
            val type = context[BindingContext.TYPE, ref] ?: return@count null
            fqnOf(type)
        }

    /**
     * The FQN of the type a DESTRUCTURING lambda parameter binds — the single element
     * `{ (a, b, c) -> … }` unpacks — or null when analysis cannot answer.
     *
     * A destructuring parameter has no name and no type reference, so nothing PSI-shaped names its
     * type: it is INFERRED, from the generic chain the lambda is an argument to. Only the frontend
     * knows it, and it recorded it on the parameter's descriptor.
     *
     * This is what decides whether an element is read POSITIONALLY or through `componentN()` —
     * see [KtoxLoweringPass.rewriteComponentNDestructuredLambda]. Null means "unknown", and the
     * caller must treat unknown as the conservative case, never as "not a tuple".
     */
    fun destructuredParameterTypeFqn(param: org.jetbrains.kotlin.psi.KtParameter): String? =
        KtoxTiming.count("KtoxAnalysis.destructuredParameterTypeFqn") {
            val context = providers[param.project]?.get()?.invoke(param) ?: return@count null
            val descriptor = context[BindingContext.VALUE_PARAMETER, param] ?: return@count null
            fqnOf(descriptor.type)
        }

    /**
     * The FQN of the ELEMENT type a `for` loop iterates — what `for ((a, b) in xs)` unpacks — or null
     * when analysis cannot answer.
     *
     * The loop twin of [destructuredParameterTypeFqn], and it has to ask a DIFFERENT question: a
     * destructuring loop parameter carries no descriptor of its own (only its entries do), so both
     * `VALUE_PARAMETER` and `VARIABLE` answer null and the destructuring gate would read "unknown" for
     * every loop — i.e. positional, whatever the element is.
     *
     * The frontend's own `next()` call on the range is the exact answer, and the only sound one: the
     * range's first TYPE ARGUMENT looks equivalent and is not — iterating a `Map<String, Offer>`
     * yields `Map.Entry`, not `String`, and reading the key type there would rewrite every entry loop
     * in the program into componentN calls on a two-element record.
     */
    fun loopElementTypeFqn(range: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.loopElementTypeFqn") {
            val context = contextOf(range) ?: return@count null
            val next =
                context[BindingContext.LOOP_RANGE_NEXT_RESOLVED_CALL, range]?.resultingDescriptor
                    ?: return@count null
            fqnOf(next.returnType ?: return@count null)
        }

    /**
     * The FQN of the single REIFIED type argument [call] was resolved with — `filterIsInstance<T>()`'s
     * `T` — or null when analysis cannot answer.
     *
     * A reified argument is the whole content of the call, and it is NOT always written down:
     * `filterIsInstanceTo(mutableListOf<Move>())` infers `R` from the DESTINATION's element type, so
     * the PSI type-argument list is empty and reading it answered "no classifier at all" — which the
     * lua runtime's own `cls == nil` arm then read as "keep everything" (pocket2 KTOX-ISSUES #237).
     * The frontend resolved it; this asks which.
     */
    fun reifiedTypeArgumentFqn(call: KtCallExpression): String? =
        KtoxTiming.count("KtoxAnalysis.reifiedTypeArgumentFqn") {
            val context = contextOf(call) ?: return@count null
            val resolved = call.getResolvedCall(context) ?: return@count null
            val reified =
                resolved.typeArguments.entries
                    .singleOrNull { it.key.isReified }
                    ?.value ?: return@count null
            fqnOf(reified)
        }

    /**
     * The DECLARED type of the parameter each of [call]'s arguments fills, by argument index, as an
     * FQN — null for a slot the frontend cannot name.
     *
     * Distinct from asking the ARGUMENT's own type, which answers what was passed rather than what
     * the callee expects. `"abc".fold("") { … }` passes a String into a slot declared `R`: reading
     * the argument said "a char sequence" and the String-surface lowering exploded the fold's SEED
     * into a table of characters, which the accumulator then tried to concatenate.
     *
     * The DECLARATION's type, not the resolved call's: a substituted `R` reads back as the String
     * that was inferred for it, which is the same wrong answer one step further along.
     */
    fun parameterTypeFqns(call: KtCallExpression): List<String?> =
        KtoxTiming.count("KtoxAnalysis.parameterTypeFqns") {
            val context = contextOf(call) ?: return@count emptyList()
            val resolved = call.getResolvedCall(context) ?: return@count emptyList()
            val byIndex = HashMap<Int, String?>()
            for ((parameter, argument) in resolved.valueArguments) {
                for (value in argument.arguments) {
                    val index = call.valueArguments.indexOf(value)
                    if (index >= 0) byIndex[index] = fqnOf(parameter.original.type)
                }
            }
            List(call.valueArguments.size) { byIndex[it] }
        }

    /**
     * The SIMPLE NAME of the class carrying the IMPLICIT `operator fun invoke` that [call]
     * resolves to — `d(3)` on a value whose class declares the operator, which Kotlin defines as
     * `d.invoke(3)` — or null when the call is not one.
     *
     * Asked of the frontend rather than of the callee's type, because the callee of `d(3)` is the
     * VALUE and the call resolves to the operator on its class: reading the name reference's own
     * type answers the function type Kotlin gives the call, not the class that carries it.
     *
     * The OWNER comes back (not a boolean) so the caller can ask WHOSE operator it is: only a
     * SOURCE class's invoke becomes a member call in the emission — a typings interface's
     * (`DollarStatic.invoke` behind panorama's `$`) names a native that IS callable, and the
     * member form was `$.invoke is not a function` in game.
     */
    fun operatorInvokeOwner(call: KtCallExpression): String? =
        KtoxTiming.count("KtoxAnalysis.operatorInvokeOwner") {
            // An explicit `d.invoke(3)` is already a method call and needs no rewriting.
            if ((call.calleeExpression as? org.jetbrains.kotlin.psi.KtNameReferenceExpression)
                    ?.getReferencedName() == "invoke"
            ) {
                return@count null
            }
            val context = contextOf(call) ?: return@count null
            val descriptor = call.getResolvedCall(context)?.resultingDescriptor ?: return@count null
            if (descriptor.name.asString() != "invoke") return@count null
            if ((descriptor as? org.jetbrains.kotlin.descriptors.FunctionDescriptor)?.isOperator != true) {
                return@count null
            }
            val owner =
                descriptor.containingDeclaration as? org.jetbrains.kotlin.descriptors.ClassDescriptor
                    ?: return@count null
            // A FUNCTION TYPE carries `invoke` too, and calling one is already a plain call in every
            // target — rewriting it to `.invoke(…)` is a member read on something that has none.
            val fqn = owner.fqNameSafe.asString()
            if (fqn.startsWith("kotlin.Function") ||
                fqn.startsWith("kotlin.jvm.functions.Function") ||
                fqn.startsWith("kotlin.reflect.KFunction")
            ) {
                return@count null
            }
            owner.name.asString()
        }

    /**
     * Every member a `class W(d: I) : I by d` clause has to FORWARD — the input to the lowering that
     * writes those forwarders into the class body (see [KtoxLoweringPass.lowerSupertypeDelegation]).
     *
     * Read off the supertype's MEMBER SCOPE, not off the interface's declarations, because that is
     * the only place the inherited half lives: `interface Loud : Greeter` contributes `greet` to a
     * `by` on `Loud` while declaring nothing, and a PSI walk over the interface body sees an empty
     * class. The scope answers for classpath interfaces too, which have no PSI at all here.
     *
     * `equals`/`hashCode`/`toString` are excluded: they are Any's, and Kotlin delegates no member of
     * Any — a delegating wrapper prints as itself, not as what it wraps.
     *
     * Null (not empty) when analysis cannot answer, which is the caller's cue to reject loudly
     * rather than emit a class whose delegated half silently does not exist.
     */
    fun delegatedMembersOf(entry: org.jetbrains.kotlin.psi.KtDelegatedSuperTypeEntry): List<DelegatedMember>? =
        KtoxTiming.count("KtoxAnalysis.delegatedMembersOf") {
            val typeReference = entry.typeReference ?: return@count null
            val context = contextOf(entry.delegateExpression ?: return@count null) ?: return@count null
            val type = context[BindingContext.TYPE, typeReference] ?: return@count null
            if (org.jetbrains.kotlin.types.error.ErrorUtils.containsErrorType(type)) return@count null
            type.memberScope
                .getContributedDescriptors(
                    org.jetbrains.kotlin.resolve.scopes.DescriptorKindFilter.CALLABLES,
                ).asSequence()
                .filterIsInstance<org.jetbrains.kotlin.descriptors.CallableMemberDescriptor>()
                .filter { it.visibility.isPublicAPI }
                .filterNot { it.name.asString() in ANY_MEMBERS }
                .mapNotNull { descriptorAsDelegatedMember(it) }
                // One entry per SIGNATURE: overloads of one arity are distinct members, and the
                // lowering has to see both to refuse forwarding them under one name.
                .distinctBy { member -> member.name + member.parameters.joinToString(",") { it.typeText } }
                .toList()
        }

    /**
     * WHICH `getValue`/`setValue` a delegated property actually calls, as the frontend bound it —
     * the input to [KtoxLoweringPass.lowerPropertyDelegation].
     *
     * The frontend is the only sound source. `by provider()` is `lazy`, a map, a `Delegates`
     * factory or a source class depending on nothing the delegate EXPRESSION's text can be asked
     * about, and the kinds lower into different shapes. [delegateTypeFqn] classifies;
     * [PropertyDelegateTarget.getValueIsSourceDeclared] separates a delegate this run can emit from
     * a compiled one it can only reject.
     *
     * Null (not a guess) when analysis cannot answer, the caller's cue to reject loudly rather than
     * emit a property whose delegate never runs.
     */
    fun propertyDelegateOf(property: org.jetbrains.kotlin.psi.KtProperty): PropertyDelegateTarget? =
        KtoxTiming.count("KtoxAnalysis.propertyDelegateOf") {
            val delegate = property.delegate?.expression ?: return@count null
            val context = contextOf(delegate) ?: return@count null
            val descriptor =
                context[BindingContext.VARIABLE, property]
                    as? org.jetbrains.kotlin.descriptors.VariableDescriptorWithAccessors
                    ?: return@count null
            val getter = descriptor.getter ?: return@count null
            val getValue =
                context[BindingContext.DELEGATED_PROPERTY_RESOLVED_CALL, getter]
                    ?.resultingDescriptor ?: return@count null
            val setValue =
                descriptor.setter
                    ?.let { context[BindingContext.DELEGATED_PROPERTY_RESOLVED_CALL, it] }
                    ?.resultingDescriptor
            // The delegate expression's own callee when it IS a direct call (bare or the selector
            // of a dot-qualified) — asked of the frontend, so import aliasing and the unqualified
            // `import ...Delegates.observable` form classify identically. A non-call answers null.
            val factoryCall =
                when (delegate) {
                    is KtCallExpression -> delegate
                    is org.jetbrains.kotlin.psi.KtDotQualifiedExpression ->
                        delegate.selectorExpression as? KtCallExpression
                    else -> null
                }
            // The frontend's `provideDelegate` binding, when the `by` expression is a PROVIDER
            // rather than the delegate itself. The getValue above is already resolved against
            // what the provider PROVIDES — but the holder must then store the provideDelegate
            // CALL's result, not the expression, or the accessor calls getValue on a type that
            // does not have one.
            val provideDelegate =
                context[BindingContext.PROVIDE_DELEGATE_RESOLVED_CALL, descriptor]
                    ?.resultingDescriptor
            PropertyDelegateTarget(
                delegateTypeFqn = context.getType(delegate)?.let { fqnOf(it) },
                getValueFqn = getValue.fqNameSafe.asString(),
                setValueFqn = setValue?.fqNameSafe?.asString(),
                getValueIsSourceDeclared =
                    org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(getValue)
                        is org.jetbrains.kotlin.psi.KtNamedFunction,
                valueTypeText = renderType(descriptor.type),
                factoryFqn =
                    factoryCall
                        ?.getResolvedCall(context)
                        ?.resultingDescriptor
                        ?.fqNameSafe
                        ?.asString(),
                provideDelegateFqn = provideDelegate?.fqNameSafe?.asString(),
                provideDelegateIsSourceDeclared =
                    org.jetbrains.kotlin.resolve.DescriptorToSourceUtils
                        .descriptorToDeclaration(provideDelegate ?: getValue)
                        is org.jetbrains.kotlin.psi.KtNamedFunction,
                providedTypeText = provideDelegate?.returnType?.let { renderType(it) },
                providedTypeFqn = provideDelegate?.returnType?.let { fqnOf(it) },
            )
        }

    private fun descriptorAsDelegatedMember(
        descriptor: org.jetbrains.kotlin.descriptors.CallableMemberDescriptor,
    ): DelegatedMember? {
        val returnType = descriptor.returnType ?: return null
        return DelegatedMember(
            name = descriptor.name.asString(),
            isProperty = descriptor is org.jetbrains.kotlin.descriptors.PropertyDescriptor,
            isMutable = (descriptor as? org.jetbrains.kotlin.descriptors.PropertyDescriptor)?.isVar == true,
            // A member with a receiver of its own (`fun Move.cost()` declared IN the interface)
            // forwards as `with(delegate) { … }`, not as a call on it — reported, not dropped, so
            // the lowering can reject it loudly.
            hasExtensionReceiver = descriptor.extensionReceiverParameter != null,
            typeText = renderType(returnType),
            parameters =
                descriptor.valueParameters.map { parameter ->
                    DelegatedParameter(
                        name = parameter.name.asString(),
                        typeText = renderType(parameter.type),
                        isVararg = parameter.varargElementType != null,
                    )
                },
            typeParameterNames = descriptor.typeParameters.map { it.name.asString() },
        )
    }

    /**
     * A type as the SIMPLE-named source text a forwarder declares it with — `List<Move>?`, `T`.
     *
     * Simple, not qualified, for the reason [ReferenceTarget] gives: a synthesized subtree is not
     * analyzable, so its declared types are what every downstream consumer reads, and every one of
     * them normalizes a declared type to its simple name. Type ARGUMENTS are kept because the
     * collection routing tells `List<String>` from `List<Char>` by nothing else.
     */
    private fun renderType(type: KotlinType): String {
        val name = type.constructor.declarationDescriptor?.name?.takeUnless { it.isSpecial }?.asString() ?: "Any"
        val arguments =
            if (type.arguments.isEmpty()) {
                ""
            } else {
                type.arguments.joinToString(", ", "<", ">") {
                    if (it.isStarProjection) "*" else renderType(it.type)
                }
            }
        return name + arguments + if (type.isMarkedNullable) "?" else ""
    }

    private fun fqnOf(type: KotlinType): String? {
        val descriptor = type.constructor.declarationDescriptor ?: return null
        if (descriptor.name.isSpecial) return null
        val fqn = descriptor.fqNameSafe.asString()
        if (fqn.isEmpty() || fqn.contains('<')) return null
        return if (type.isMarkedNullable) "$fqn?" else fqn
    }
}

/**
 * What an unbound `Type::member` reference NAMES, as the frontend bound it — the input to the
 * lowering that replaces the reference with a synthesized lambda (see
 * [KtoxAnalysis.referenceTargetOfReference]).
 *
 * [receiverTypeFqn] and [valueParameterTypeFqns] are written into the synthesized lambda as DECLARED
 * parameter types: the subtree is not analyzable, so the frontend's answers have to travel in the
 * tree itself for the name-based passes (`@NativeName` resolution, accessor rewriting, stdlib
 * classification, extension routing) to classify it exactly as they classify a hand-written
 * `{ it: T -> it.member() }`.
 */
data class ReferenceTarget(
    val targetFqn: String,
    val callArity: Int,
    val isProperty: Boolean,
    val receiverTypeFqn: String?,
    val valueParameterTypeFqns: List<String?>,
    /** The element type of a TRAILING vararg parameter — the type of every slot past the declared ones. */
    val varargElementTypeFqn: String?,
    val callee: ResolvedCallee,
)

/**
 * One member a `by` clause has to forward, as the frontend sees it on the delegated supertype —
 * see [KtoxAnalysis.delegatedMembersOf].
 */
data class DelegatedMember(
    val name: String,
    val isProperty: Boolean,
    /** A `var` property: the forwarder needs a setter as well as a getter. */
    val isMutable: Boolean,
    val hasExtensionReceiver: Boolean,
    val typeText: String,
    val parameters: List<DelegatedParameter>,
    val typeParameterNames: List<String>,
)

/** See [KtoxAnalysis.propertyDelegateOf]. */
data class PropertyDelegateTarget(
    /** The delegate EXPRESSION's type — the classifier that picks the lowering arm. */
    val delegateTypeFqn: String?,
    val getValueFqn: String,
    val setValueFqn: String?,
    /** Whether the bound `getValue` is a declaration THIS source set emits — anything else is compiled code no target carries. */
    val getValueIsSourceDeclared: Boolean,
    /**
     * The property's own type as the SIMPLE-named source text the synthesized members are DECLARED
     * with — the [KtoxAnalysis.renderType] convention the delegation forwarders use, and
     * load-bearing twice over: `val x by Const("a")` writes no type down at all (downstream
     * consumers read the declared type), and the holder's declared type is the only thing keeping a
     * custom delegate's `getValue` off the stdlib map routing.
     */
    val valueTypeText: String,
    /**
     * The fully-qualified callee of the delegate EXPRESSION when it is a direct call (`by
     * Delegates.observable(...)`, bare or dot-qualified) — the classifier for the Delegates
     * factory inlinings, which are only sound on a direct call: the call's instance is anonymous
     * and unnameable, so no second property can share its state. Null for any other shape
     * (a stored delegate, a SAM literal, a non-call expression).
     */
    val factoryFqn: String?,
    /**
     * The `provideDelegate` the frontend bound when the `by` expression is a PROVIDER — null for a
     * plain delegate. When set, [getValueFqn] is already resolved against what the provider
     * PROVIDES, and the holder must store the provideDelegate CALL's result rather than the
     * expression itself.
     */
    val provideDelegateFqn: String? = null,
    /** Whether the bound `provideDelegate` is a declaration this source set emits. True when there is none. */
    val provideDelegateIsSourceDeclared: Boolean = true,
    /** The provided delegate's type, [KtoxAnalysis.renderType]-rendered — the holder's declared type. */
    val providedTypeText: String? = null,
    /** The provided delegate's type FQN, or null when it is not a nameable class. */
    val providedTypeFqn: String? = null,
)

/** A forwarded member's parameter, named and typed as the forwarder redeclares it. */
data class DelegatedParameter(
    val name: String,
    val typeText: String,
    val isVararg: Boolean,
)
