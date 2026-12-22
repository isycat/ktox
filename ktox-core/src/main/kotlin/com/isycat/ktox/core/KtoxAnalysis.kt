package com.isycat.ktox.core

import org.jetbrains.kotlin.builtins.KotlinBuiltIns
import org.jetbrains.kotlin.builtins.functions.FunctionClassDescriptor
import org.jetbrains.kotlin.builtins.getReceiverTypeFromFunctionType
import org.jetbrains.kotlin.builtins.getReturnTypeFromFunctionType
import org.jetbrains.kotlin.builtins.getValueParameterTypesFromFunctionType
import org.jetbrains.kotlin.builtins.isBuiltinFunctionalType
import org.jetbrains.kotlin.builtins.isBuiltinFunctionalTypeOrSubtype
import org.jetbrains.kotlin.com.intellij.openapi.project.Project
import org.jetbrains.kotlin.com.intellij.openapi.vfs.VfsUtilCore
import org.jetbrains.kotlin.descriptors.CallableDescriptor
import org.jetbrains.kotlin.descriptors.CallableMemberDescriptor
import org.jetbrains.kotlin.descriptors.ClassDescriptor
import org.jetbrains.kotlin.descriptors.findClassAcrossModuleDependencies
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.descriptors.DeclarationDescriptor
import org.jetbrains.kotlin.descriptors.FunctionDescriptor
import org.jetbrains.kotlin.descriptors.ModuleDescriptor
import org.jetbrains.kotlin.descriptors.PackageFragmentDescriptor
import org.jetbrains.kotlin.load.java.descriptors.JavaClassDescriptor
import org.jetbrains.kotlin.load.kotlin.JvmPackagePartSource
import org.jetbrains.kotlin.load.kotlin.KotlinJvmBinarySourceElement
import org.jetbrains.kotlin.load.kotlin.VirtualFileFinder
import org.jetbrains.kotlin.load.kotlin.VirtualFileKotlinClass
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.psiUtil.containingClassOrObject
import org.jetbrains.kotlin.resolve.BindingContext
import org.jetbrains.kotlin.resolve.calls.util.getResolvedCall
import org.jetbrains.kotlin.resolve.calls.util.getParentResolvedCall
import org.jetbrains.kotlin.resolve.descriptorUtil.classId
import org.jetbrains.kotlin.resolve.isInlineClassType
import org.jetbrains.kotlin.resolve.unsubstitutedUnderlyingType
import org.jetbrains.kotlin.resolve.descriptorUtil.fqNameSafe
import org.jetbrains.kotlin.resolve.descriptorUtil.getSuperClassNotAny
import org.jetbrains.kotlin.resolve.descriptorUtil.module
import org.jetbrains.kotlin.serialization.deserialization.descriptors.DeserializedMemberDescriptor
import org.jetbrains.kotlin.types.KotlinType
import org.jetbrains.kotlin.types.typeUtil.builtIns
import java.util.Optional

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

/** What [resolvedCallMemo] keeps on a node: the context it was asked under, and the call (null kept as [NO_RESOLVED_CALL]). */
private class ResolvedCallMemo(
    val context: BindingContext,
    val call: Any,
)

private val NO_RESOLVED_CALL = Any()

private val RESOLVED_CALL_MEMO: org.jetbrains.kotlin.com.intellij.openapi.util.Key<ResolvedCallMemo> =
    org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolvedCallMemo")

/**
 * The frontend's resolved call for this element under [context], asked of the trace ONCE: every fact the lowering stamps
 * about a call (its callee, its SAM arguments, whether it is native, invokes a value, packs a vararg, ...) fetched the same
 * resolved call again through the synchronized trace - ten times a call, a million and a half times a module. The memo is
 * the node's, keyed by the context's identity: a tree analyzed again under a new context is asked again.
 */
private fun org.jetbrains.kotlin.psi.KtElement.resolvedCallMemo(context: BindingContext): org.jetbrains.kotlin.resolve.calls.model.ResolvedCall<out CallableDescriptor>? {
    if (KtoxTiming.enabled) KtoxTiming.add("KtoxAnalysis.resolvedCallMemo", 0)
    getUserData(RESOLVED_CALL_MEMO)?.let { memo ->
        if (memo.context === context) {
            @Suppress("UNCHECKED_CAST")
            return if (memo.call === NO_RESOLVED_CALL) null else memo.call as org.jetbrains.kotlin.resolve.calls.model.ResolvedCall<out CallableDescriptor>
        }
    }
    val resolved = KtoxTiming.count("KtoxAnalysis.resolvedCallMemo.miss") { getResolvedCall(context) }
    putUserData(RESOLVED_CALL_MEMO, ResolvedCallMemo(context, resolved ?: NO_RESOLVED_CALL))
    return resolved
}

object KtoxAnalysis {
    // WEAK on both sides: the map key is the parser's Project, and a strongly-held provider
    // lambda captures the parser → environment → THAT SAME PROJECT, which would pin every
    // entry (and its recorded analysis) forever. The owning [KotlinParser] keeps the only
    // strong reference to its provider; when the parser goes away, the entry evicts.
    private val providers: MutableMap<Project, java.lang.ref.WeakReference<(KtElement) -> BindingContext?>> =
        KtoxRunState.programMemo()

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
        KtoxRunState.programMemo()

    /** Registered by the parser alongside its provider — see [KotlinParser.primeAllDeclarations]. */
    fun registerBatchPrimer(
        project: Project,
        primer: (Collection<org.jetbrains.kotlin.psi.KtFile>) -> Unit,
    ) {
        batchPrimers[project] = java.lang.ref.WeakReference(primer)
    }

    private val describers: MutableMap<Project, java.lang.ref.WeakReference<(org.jetbrains.kotlin.psi.KtDeclaration) -> Unit>> =
        KtoxRunState.programMemo()

    /** Registered by the parser alongside its provider — see [describe]. */
    fun registerDescriber(
        project: Project,
        describer: (org.jetbrains.kotlin.psi.KtDeclaration) -> Unit,
    ) {
        describers[project] = java.lang.ref.WeakReference(describer)
    }

    /**
     * Has the frontend read the signature of the top-level [declaration] NOW, as it has to before the declaration is taken
     * out of its file: its package's scope lists the declaration whatever becomes of the file, reads it at the first call
     * of that name anywhere in the package, and cannot read one that is in no file.
     */
    fun describe(declaration: org.jetbrains.kotlin.psi.KtDeclaration) {
        describers[declaration.project]?.get()?.invoke(declaration)
    }

    private val emittedClasspathDeclarations: MutableMap<Project, Set<String>> =
        KtoxRunState.programMemo()

    /**
     * Registered by [KotlinParser] for the project it owns: every declaration FQN a ktox LIBRARY
     * on its classpath emitted, read off the symbol indices the libraries' archives carry
     * ([KtoxLibrarySources.readEmittedDeclarations]).
     *
     * This is what a consumer's frontend cannot derive from a descriptor. A compiled Kotlin class
     * with a getter-backed property and a supertype list is the same shape whether ktox EMITTED it
     * (its emitted table answers `getX()` and carries an interface list) or it merely TYPES a
     * foreign object (`com.isycat.ktox.panorama.dsl.Panel` over the engine's own panel, whose
     * fields answer to no accessor at all). The library's own build wrote the answer next to its
     * transpiled output; the faces below read it, and a declaration with no record keeps the
     * by-name route, which reads a property as a field and names no foreign interface.
     */
    fun registerEmittedDeclarations(
        project: Project,
        fqns: Set<String>,
    ) {
        emittedClasspathDeclarations[project] = fqns
    }

    /**
     * Whether the library that compiled [descriptor] EMITTED it — its archive's record names the
     * top-level declaration it belongs to ([registerEmittedDeclarations]). False for every
     * declaration of a jar that emitted nothing, and false when no record was registered at all.
     */
    private fun isEmittedByKtox(
        descriptor: DeclarationDescriptor,
        project: Project,
    ): Boolean {
        val emitted = emittedClasspathDeclarations[project] ?: return false
        if (emitted.isEmpty()) return false
        val topLevel = topLevelDeclarationOf(descriptor) ?: return false
        return topLevel.fqNameSafe.asString() in emitted
    }

    /**
     * The TOP-LEVEL declaration [descriptor] belongs to — the outermost class of a nested one, a
     * top-level callable itself — the granularity a symbol index records. Null when the walk
     * reaches no package fragment (a local declaration).
     */
    private fun topLevelDeclarationOf(descriptor: DeclarationDescriptor): DeclarationDescriptor? {
        var current: DeclarationDescriptor = descriptor
        while (true) {
            val parent = current.containingDeclaration ?: return null
            if (parent is PackageFragmentDescriptor) return current
            current = parent
        }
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
     * The package [expr] NAMES — `com.acme.shared` in `com.acme.shared.LIMIT`, as a whole chain or as
     * its last segment — or null when it names anything else, is not part of the analyzed tree, or
     * analysis is unavailable.
     */
    fun packageNamedBy(expr: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.packageNamedBy") {
            val context = contextOf(expr) ?: return@count null
            val reference =
                when (expr) {
                    is org.jetbrains.kotlin.psi.KtSimpleNameExpression -> expr
                    is org.jetbrains.kotlin.psi.KtDotQualifiedExpression -> expr.selectorExpression as? org.jetbrains.kotlin.psi.KtSimpleNameExpression
                    else -> null
                } ?: return@count null
            (context[BindingContext.REFERENCE_TARGET, reference] as? org.jetbrains.kotlin.descriptors.PackageViewDescriptor)?.fqName?.asString()
                ?: (context[BindingContext.QUALIFIER, expr] as? org.jetbrains.kotlin.resolve.scopes.receivers.PackageQualifier)?.descriptor?.fqName?.asString()
        }

    /**
     * Whether [reference] resolves to a declaration of the program's SOURCES — this module's or a
     * resolution-only dependency's — rather than one read from a classpath binary (the standard
     * library, the JDK, an engine binding). False when unanalyzed.
     */
    fun resolvesToSourceDeclaration(reference: org.jetbrains.kotlin.psi.KtSimpleNameExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.resolvesToSourceDeclaration") {
            val context = contextOf(reference) ?: return@count false
            val target = context[BindingContext.REFERENCE_TARGET, reference] ?: return@count false
            (target as? org.jetbrains.kotlin.descriptors.DeclarationDescriptorWithSource)?.source is org.jetbrains.kotlin.resolve.source.KotlinSourceElement
        }

    /**
     * The simple name of the ENUM [expr]'s type is, or null when it is not an enum. The frontend's own classifier
     * answers it, which is the only thing that knows a source enum from any other class.
     */
    fun enumTypeName(expr: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.enumTypeName") {
            val descriptor = typeOf(expr)?.constructor?.declarationDescriptor as? ClassDescriptor ?: return@count null
            if (descriptor.kind != ClassKind.ENUM_CLASS) return@count null
            descriptor.name.asString().takeUnless { descriptor.name.isSpecial }
        }

    /**
     * The PROVEN type of [expr] as a Kotlin FQN string with `?` for nullable
     * (`com.isycat.pocket.shared.PlayerScore?`) and no type arguments — the SMART-CAST
     * (narrowed) type when the frontend recorded one, else the expression type. Null when
     * [expr] is not part of the analyzed tree (a lowering-synthesized node), the type is
     * an error type (didn't resolve against the analysis classpath), or analysis is
     * unavailable.
     */
    /**
     * The type FQN of a name the lowering SYNTHESIZED to stand for an expression the frontend did analyze: a hoisted
     * temporary (`val __ktox_pre0 = note("a")`) is read through a name no binding context has ever seen, and an emitter
     * that decides by type (C++'s `->` for a reference) would otherwise have nothing to go on. [typeFqnOf] answers it.
     */
    val SYNTHESIZED_TYPE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
        org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.analysis.synthesizedType")

    /**
     * The type a value typed as a VALUE CLASS erases to at run time - its underlying type's FQN, nullable where the use
     * is - or null where the type is no value class. `value class Flag(val on: Boolean)` is a Boolean in every target.
     */
    fun valueClassErasureOf(expr: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.valueClassErasureOf") {
            val context = contextOf(expr) ?: return@count null
            val type = smartCastTypeOf(context, expr) ?: context.getType(expr) ?: return@count null
            if (!type.isInlineClassType()) return@count null
            val underlying = type.unsubstitutedUnderlyingType() ?: return@count null
            fqnOf(underlying)?.let { if (type.isMarkedNullable) "$it?" else it }
        }

    /** Whether the frontend types [expr] by a TYPE PARAMETER (`T`), which says nothing of the value's own class. */
    fun isTypeParameterTyped(expr: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isTypeParameterTyped") {
            val context = contextOf(expr) ?: return@count false
            val type = smartCastTypeOf(context, expr) ?: context.getType(expr) ?: return@count false
            type.constructor.declarationDescriptor is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor
        }

    fun typeFqnOf(expr: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.typeFqnOf") {
            expr.getUserData(SYNTHESIZED_TYPE)?.let { return@count it }
            val type =
                contextOf(expr)?.let { context ->
                    smartCastTypeOf(context, expr) ?: context.getType(expr)
                }
            // A string literal or template is a String by its SPELLING — no analysis says otherwise, and a lowering
            // that writes one (`"No enum constant X." + name`) would otherwise leave its type unknown, which reads as
            // "not a String" at every decision that asks: C++ added the literal's pointer instead of joining strings.
            if (type == null) {
                return@count if (expr is org.jetbrains.kotlin.psi.KtStringTemplateExpression) "kotlin.String" else null
            }
            fqnOf(type)
        }

    /**
     * The type a STATICALLY typed target can name for [expr]'s value: its own ([typeFqnOf]), or the supertype an object
     * expression's value is known by, its own class having no name.
     */
    fun nameableTypeOf(expr: KtExpression): String? = typeFqnOf(expr) ?: anonymousObjectSupertypeFqnOf(expr)

    /**
     * The supertype an object EXPRESSION's value is known by, where [expr] is one or answers one (`a.run { object :
     * Named { } }`): its own type is anonymous, and has no name for [typeFqnOf] to give. Null for any other type, and
     * for an object expression that extends nothing.
     */
    private fun anonymousObjectSupertypeFqnOf(expr: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.anonymousObjectSupertypeFqnOf") {
            val type = typeOf(expr) ?: return@count null
            val anonymous = type.constructor.declarationDescriptor as? ClassDescriptor ?: return@count null
            if (!org.jetbrains.kotlin.resolve.DescriptorUtils.isAnonymousObject(anonymous)) return@count null
            type.constructor.supertypes
                .firstOrNull { !KotlinBuiltIns.isAnyOrNullableAny(it) }
                ?.let { fqnOf(it) }
                ?.let { if (type.isMarkedNullable) "$it?" else it }
        }

    /**
     * The type [expr] is SMART CAST to here, or null when it is not narrowed at this position.
     *
     * Kotlin narrows a reference for the rest of a branch — `is Box -> shape.side` reads a Box's member off something
     * DECLARED a Shape. A dynamic target never notices; a statically typed one has to name the narrower type, or the
     * member is not there ([KtoxLoweringPass.SMART_CAST_TYPE] is where core hands this over).
     */
    /**
     * The type the frontend smart-cast [expr] to, whatever shape it recorded it in: a single cast, or one per call
     * that needed it - an `if` branch's is recorded for the `if` itself and again for the call the branch is an
     * argument of, with no default type - taken when they all agree. `if (x == null) "-" else x` read no smart cast
     * at all through the default type alone.
     */
    private fun smartCastTypeOf(
        context: BindingContext,
        expr: KtExpression,
    ): KotlinType? {
        val casts = context[BindingContext.SMARTCAST, expr] ?: return null
        casts.defaultType?.let { return it }
        val multiple = casts as? org.jetbrains.kotlin.resolve.calls.smartcasts.MultipleSmartCasts ?: return null
        return multiple.map.values.distinct().singleOrNull()
    }

    /**
     * The primary-constructor property names of the DATA CLASS [expr]'s type is, in declaration order, or null when
     * the type is not a source data class. Its `copy` takes exactly these, each defaulting to the receiver's own value
     * ([KtoxLoweringPass.DATA_CLASS_COPY]).
     */
    fun dataClassPropertyNames(expr: KtExpression): List<String>? =
        KtoxTiming.count("KtoxAnalysis.dataClassPropertyNames") {
            val descriptor = typeOf(expr)?.constructor?.declarationDescriptor as? ClassDescriptor ?: return@count null
            if (!descriptor.isData) return@count null
            val source = sourceOf(descriptor) as? org.jetbrains.kotlin.psi.KtClass ?: return@count null
            source.primaryConstructorParameters.mapNotNull { it.name }
        }

    fun smartCastFqnOf(expr: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.smartCastFqnOf") {
            val context = contextOf(expr) ?: return@count null
            // The SMARTCAST slice is written only where there IS one, and `getType` already answers the narrowed
            // type at such a position — so comparing the two says nothing, and asking for a difference found none.
            val narrowed = smartCastTypeOf(context, expr) ?: return@count null
            fqnOf(narrowed)
        }

    /** [smartCastFqnOf]'s type in type-reference shape, arguments included (`List<*>`, `Box<Int>?`), or null. */
    fun smartCastTypeTextOf(expr: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.smartCastTypeTextOf") {
            val context = contextOf(expr) ?: return@count null
            val narrowed = smartCastTypeOf(context, expr) ?: return@count null
            if (narrowed.constructor.declarationDescriptor?.name?.isSpecial != false) return@count null
            renderType(narrowed)
        }

    /**
     * Whether Kotlin's smart cast of [reference] here DROPS ITS NULL: the reference is declared nullable and read
     * where the non-null value is wanted (`if (x == null) "-" else x`, `return x` after a null check, `x.length`
     * after one). A dynamic target reads the same value either way; a statically typed one holds a nullable in a
     * different shape and has to take the value out of it ([KtoxLoweringPass.SMART_CAST_DROPS_NULL]).
     */
    /**
     * Whether [expression] is never null: Kotlin types it as nothing nullable - no `?`, no type parameter that may stand
     * for a nullable type, no platform type - or smart-casts the reference it is to such a type. False without analysis.
     */
    fun neverNull(expression: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.neverNull") {
            if (expression is org.jetbrains.kotlin.psi.KtNameReferenceExpression && smartCastDropsNull(expression)) return@count true
            val context = contextOf(expression) ?: return@count false
            val type = context.getType(expression) ?: return@count false
            type.unwrap() !is org.jetbrains.kotlin.types.FlexibleType && !org.jetbrains.kotlin.types.TypeUtils.isNullableType(type)
        }

    fun smartCastDropsNull(reference: org.jetbrains.kotlin.psi.KtNameReferenceExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.smartCastDropsNull") {
            val context = contextOf(reference) ?: return@count false
            val target = context[BindingContext.REFERENCE_TARGET, reference] as? CallableDescriptor ?: return@count false
            if (target.returnType?.isMarkedNullable != true) return@count false
            smartCastsToNonNull(context, reference) || unrecordedReceiverSmartCast(context, reference)
        }

    /**
     * A null-dropping smart cast the frontend applied but did not record: a nullable value as the receiver of a MEMBER
     * whose dispatch receiver is not nullable (`other.size` after `if (other == null) return`), which Kotlin accepts
     * only with the cast - the SMARTCAST slice stays empty for an `Array<out Int>?` (its projection) where a List's is
     * written, and the accepted call, without an unsafe-call diagnostic, says the same. And a nullable value as an
     * ARGUMENT to a PLATFORM-typed parameter (`comparator.compare(a, b)` with `a: T?` after `if (a == null)`: the
     * JDK's Comparator takes a `T!`), which Kotlin accepts with no cast at all, where its data flow knows the value is
     * there: the targets' own Comparator takes a T, and the value is the one Kotlin would hand it.
     */
    private fun unrecordedReceiverSmartCast(
        context: BindingContext,
        expr: KtExpression,
    ): Boolean {
        val argument = expr.parent as? org.jetbrains.kotlin.psi.KtValueArgument
        if (argument != null && argument.getArgumentExpression() === expr) {
            val call = argument.parent?.parent as? KtCallExpression ?: return false
            val resolved = call.resolvedCallMemo(context) ?: return false
            val match = resolved.getArgumentMapping(argument) as? org.jetbrains.kotlin.resolve.calls.model.ArgumentMatch ?: return false
            val parameterType = (match.valueParameter.varargElementType ?: match.valueParameter.type).unwrap()
            // A platform type (`T!`, `(T..T?)`): one whose lower bound is not nullable takes the value Kotlin knows is
            // there. A Kotlin-declared parameter has its own nullability, and a nullable argument to a non-null one is a
            // recorded cast or an error, never this.
            if (parameterType !is org.jetbrains.kotlin.types.FlexibleType) return false
            if (org.jetbrains.kotlin.types.TypeUtils.isNullableType(parameterType.lowerBound)) return false
            return dataFlowKnowsNotNull(context, expr)
        }
        // A `for` loop's range: its iterator() is the member the loop calls on the value, accepted the same way.
        val loop = (expr.parent as? org.jetbrains.kotlin.psi.KtContainerNode)?.parent as? org.jetbrains.kotlin.psi.KtForExpression
        if (loop != null && loop.loopRange === expr) {
            val iterator = context[BindingContext.LOOP_RANGE_ITERATOR_RESOLVED_CALL, expr] ?: return false
            if (iterator.resultingDescriptor.dispatchReceiverParameter?.type?.isMarkedNullable != false) return false
            return context.diagnostics.forElement(expr).none { it.factory.name == "UNSAFE_CALL" || it.factory.name == "ITERATOR_ON_NULLABLE" }
        }
        val qualified = expr.parent as? org.jetbrains.kotlin.psi.KtDotQualifiedExpression ?: return false
        if (qualified.receiverExpression !== expr) return false
        val selector = qualified.selectorExpression ?: return false
        val callee = (selector as? KtCallExpression)?.calleeExpression ?: selector
        val reference = callee as? org.jetbrains.kotlin.psi.KtReferenceExpression ?: return false
        val target = context[BindingContext.REFERENCE_TARGET, reference] as? CallableDescriptor ?: return false
        val dispatch = target.dispatchReceiverParameter ?: return false
        if (dispatch.type.isMarkedNullable) return false
        return listOf(expr, reference, qualified).none { element ->
            context.diagnostics.forElement(element).any { it.factory.name == "UNSAFE_CALL" || it.factory.name == "UNSAFE_IMPLICIT_INVOKE_CALL" }
        }
    }

    /**
     * Whether the frontend's DATA FLOW at [expr] (a name) knows its value is not null - what a smart cast records where
     * a cast is needed, and what stays unrecorded where none is (a platform-typed parameter takes the nullable as it
     * is). The value is asked as the frontend asks it (a stable variable's), with the data flow in effect at [expr].
     */
    private fun dataFlowKnowsNotNull(
        context: BindingContext,
        expr: KtExpression,
    ): Boolean {
        val reference = expr as? org.jetbrains.kotlin.psi.KtNameReferenceExpression ?: return false
        val target = context[BindingContext.REFERENCE_TARGET, reference] ?: return false
        val module = org.jetbrains.kotlin.resolve.DescriptorUtils.getContainingModule(target)
        val type = context.getType(expr) ?: return false
        val info = context[BindingContext.EXPRESSION_TYPE_INFO, expr]?.dataFlowInfo ?: return false
        val value =
            org.jetbrains.kotlin.resolve.calls.smartcasts.DataFlowValueFactoryImpl(org.jetbrains.kotlin.config.LanguageVersionSettingsImpl.DEFAULT)
                .createDataFlowValue(expr, type, context, module)
        return value.isStable && !info.getStableNullability(value).canBeNull()
    }

    /**
     * Whether a smart cast recorded at [expr] narrows it to a non-null type. EVERY recorded type is asked: the frontend
     * records several for an `Array<out Int>?` (its projection and not), which the one-type lookup declines, and the
     * read after the null check went unwrapped.
     */
    private fun smartCastsToNonNull(
        context: BindingContext,
        expr: KtExpression,
    ): Boolean {
        val casts = context[BindingContext.SMARTCAST, expr] ?: return false
        casts.defaultType?.let { return !it.isMarkedNullable }
        val multiple = casts as? org.jetbrains.kotlin.resolve.calls.smartcasts.MultipleSmartCasts ?: return false
        return multiple.map.values.any { !it.isMarkedNullable }
    }

    /**
     * Whether Kotlin's smart cast of a `this` here DROPS ITS NULL: the receiver is declared nullable and read where it
     * is known to be there (`fun String?.f() = if (this == null) "" else this`), as [smartCastDropsNull] says of a name.
     */
    fun thisSmartCastDropsNull(expression: org.jetbrains.kotlin.psi.KtThisExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.thisSmartCastDropsNull") {
            val context = contextOf(expression) ?: return@count false
            // The receiver as declared: the type a receiver read takes is the narrowed one.
            val owner = context[BindingContext.REFERENCE_TARGET, expression.instanceReference] as? CallableDescriptor
            if (owner?.extensionReceiverParameter?.type?.isMarkedNullable != true) return@count false
            smartCastsToNonNull(context, expression) || unrecordedReceiverSmartCast(context, expression)
        }

    /**
     * The implicit receiver a bare call or read takes ([callee] is its name) when Kotlin smart casts it from a NULLABLE
     * type to its non-null one here (`fun String?.f() = if (this != null) length else 0`): the declaration whose `this`
     * it is, whether it is the innermost `this`, and the type it is narrowed to. Null when no such cast is recorded.
     */
    fun nullDroppingImplicitReceiverOf(
        callee: KtExpression,
    ): Triple<org.jetbrains.kotlin.com.intellij.psi.PsiElement, Boolean, String>? =
        KtoxTiming.count("KtoxAnalysis.nullDroppingImplicitReceiverOf") {
            val context = contextOf(callee) ?: return@count null
            val casts = context[BindingContext.IMPLICIT_RECEIVER_SMARTCAST, callee]
            if (casts != null) {
                val (receiver, narrowed) = casts.receiverTypes.entries.singleOrNull() ?: return@count null
                if (!receiver.type.isMarkedNullable || narrowed.isMarkedNullable) return@count null
                val owner = thisOwnerDeclarationOf(receiver) ?: return@count null
                return@count Triple(owner, owner === innermostThisOwnerOf(callee, context), renderType(narrowed))
            }
            // Applied but not recorded (an `Array<out Int>?` receiver, as [unrecordedReceiverSmartCast] says of a name):
            // the member's dispatch receiver is the nullable `this` the call takes implicitly, accepted without a
            // diagnostic.
            val call = (callee.parent as? KtCallExpression)?.takeIf { it.calleeExpression === callee } ?: callee
            val resolved = (call as? KtElement)?.resolvedCallMemo(context) ?: return@count null
            val dispatch = resolved.dispatchReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ExtensionReceiver ?: return@count null
            if (!dispatch.type.isMarkedNullable) return@count null
            if (resolved.resultingDescriptor.dispatchReceiverParameter?.type?.isMarkedNullable != false) return@count null
            if (context.diagnostics.forElement(callee).any { it.factory.name == "UNSAFE_CALL" }) return@count null
            val owner = thisOwnerDeclarationOf(dispatch) ?: return@count null
            Triple(owner, owner === innermostThisOwnerOf(callee, context), renderType(org.jetbrains.kotlin.types.TypeUtils.makeNotNullable(dispatch.type)))
        }

    /**
     * The operands a standard-library read at [site] takes as CHARACTERS, where the operand is typed a CharSequence
     * other than String - a StringBuilder, a program's own CharSequence, a value typed CharSequence - which a target
     * may hold as an object of its own rather than its string ([KtoxLoweringPass] reads them through `toString()`).
     * The site is a call, a property read, an index read, a `for` loop's range or an `in` test; what it reads is the
     * receiver of a function or property CharSequence declares (a member reached through a CharSequence-typed value, or
     * an extension on CharSequence: `cs.length`, `sb.trim()`, `c in cs`, `cs[i]`), and every argument it takes as a
     * CharSequence parameter (`"abc".contains(sb)`). A receiver Kotlin takes implicitly is answered as the declaration
     * whose `this` it is, with whether that is the innermost `this`. Null for a call into the program or the
     * Kotlin-written runtime, which reads its CharSequence itself, and for a site that reads none.
     */
    fun charSequenceTextReadsOf(site: KtExpression): CharSequenceTextReads? =
        KtoxTiming.count("KtoxAnalysis.charSequenceTextReadsOf") {
            val context = contextOf(site) ?: return@count null
            val resolved =
                when (site) {
                    is org.jetbrains.kotlin.psi.KtArrayAccessExpression -> context[BindingContext.INDEXED_LVALUE_GET, site]
                    is org.jetbrains.kotlin.psi.KtForExpression ->
                        site.loopRange?.let { context[BindingContext.LOOP_RANGE_ITERATOR_RESOLVED_CALL, it] }
                    is org.jetbrains.kotlin.psi.KtBinaryExpression -> site.operationReference.resolvedCallMemo(context)
                    else -> site.resolvedCallMemo(context)
                } ?: return@count null
            if (resolved is org.jetbrains.kotlin.resolve.calls.model.VariableAsFunctionResolvedCall) return@count null
            val descriptor = resolved.resultingDescriptor
            val receiverParameter = descriptor.extensionReceiverParameter ?: descriptor.dispatchReceiverParameter
            val readsReceiver = receiverParameter != null && isCharSequenceClass(receiverParameter.type)
            if (!readsReceiver && descriptor.valueParameters.none { isCharSequenceClass(it.varargElementType ?: it.type) }) {
                return@count null
            }
            if (org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(descriptor.original) != null) {
                return@count null
            }
            var receiver: KtExpression? = null
            var implicitOwner: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = null
            var innermost = false
            if (readsReceiver) {
                val value = if (descriptor.extensionReceiverParameter != null) resolved.extensionReceiver else resolved.dispatchReceiver
                when (value) {
                    is org.jetbrains.kotlin.resolve.scopes.receivers.ExpressionReceiver ->
                        if (holdsTextObject(context, value.expression)) receiver = value.expression
                    is org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver ->
                        if (fqnOf(value.type)?.removeSuffix("?") != "kotlin.String") {
                            thisOwnerDeclarationOf(value)?.let { owner ->
                                implicitOwner = owner
                                innermost = owner === innermostThisOwnerOf(site, context)
                            }
                        }
                    else -> {}
                }
            }
            val arguments =
                resolved.valueArguments.flatMap { (parameter, argument) ->
                    if (!isCharSequenceClass(parameter.varargElementType ?: parameter.type)) return@flatMap emptyList()
                    argument.arguments.mapNotNull { it.getArgumentExpression() }.filter { holdsTextObject(context, it) }
                }
            if (receiver == null && implicitOwner == null && arguments.isEmpty()) return@count null
            CharSequenceTextReads(receiver, implicitOwner, innermost, arguments)
        }

    /** What [charSequenceTextReadsOf] answers: the explicit receiver, or the implicit one's owner, and the arguments. */
    data class CharSequenceTextReads(
        val receiver: KtExpression?,
        val implicitOwner: org.jetbrains.kotlin.com.intellij.psi.PsiElement?,
        val innermost: Boolean,
        val arguments: List<KtExpression>,
    )

    /** Whether [type] is CharSequence itself, as Kotlin or Java names it. */
    private fun isCharSequenceClass(type: KotlinType): Boolean {
        val fqn = (type.constructor.declarationDescriptor as? ClassDescriptor)?.fqNameSafe?.asString()
        return fqn == "kotlin.CharSequence" || fqn == "java.lang.CharSequence"
    }

    /** Whether [expression] is typed (or smart cast) a CharSequence that is not a String. */
    private fun holdsTextObject(
        context: BindingContext,
        expression: KtExpression,
    ): Boolean {
        val type = smartCastTypeOf(context, expression) ?: context.getType(expression) ?: return false
        if (fqnOf(type)?.removeSuffix("?") == "kotlin.String") return false
        return isCharSequenceClass(type) || org.jetbrains.kotlin.types.TypeUtils.getAllSupertypes(type).any { isCharSequenceClass(it) }
    }

    /**
     * Whether [access] indexes a StringBuilder: a read is its own `get` and a write its `set`, which every target's
     * builder carries.
     */
    fun isStringBuilderIndex(access: org.jetbrains.kotlin.psi.KtArrayAccessExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isStringBuilderIndex") {
            val context = contextOf(access) ?: return@count false
            val type = access.arrayExpression?.let { smartCastTypeOf(context, it) ?: context.getType(it) } ?: return@count false
            fqnOf(type)?.removeSuffix("?") in STRING_BUILDER_FQNS
        }

    private val STRING_BUILDER_FQNS = setOf("java.lang.StringBuilder", "kotlin.text.StringBuilder")

    /**
     * Whether [expr]'s value can be `false` at run time: its type is Boolean, or a type a Boolean is assignable to
     * (`Any`, `Comparable<Boolean>`, a type parameter whose bounds admit one). Null without analysis.
     */
    fun canHoldFalse(expr: KtExpression): Boolean? =
        KtoxTiming.count("KtoxAnalysis.canHoldFalse") {
            val type = typeOf(expr) ?: return@count null
            // An unresolved type says nothing, so it is not ruled out.
            if (org.jetbrains.kotlin.types.error.ErrorUtils.containsErrorType(type)) return@count true
            val boolean = type.builtIns.booleanType
            val checker = org.jetbrains.kotlin.types.checker.KotlinTypeChecker.DEFAULT
            val admits = { bound: KotlinType -> checker.isSubtypeOf(boolean, org.jetbrains.kotlin.types.TypeUtils.makeNullable(bound)) }
            val parameter = org.jetbrains.kotlin.types.TypeUtils.getTypeParameterDescriptorOrNull(type)
            if (parameter != null) parameter.upperBounds.all(admits) else admits(type)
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
    /**
     * The type arguments [call] resolves with, in the callee's own declaration order, or null when the callee has
     * none or the frontend cannot say.
     *
     * Kotlin INFERS these; the source usually writes nothing. A statically typed target has its own inference and it
     * is not Kotlin's — C++ cannot deduce `T` in `fun <T> attempt(block: () -> T)` from a lambda at all, because a
     * lambda is not a `std::function` until something converts it. The frontend already decided what T is, so the
     * call can be written with it.
     */
    fun resolvedTypeArgumentsOf(call: KtCallExpression): List<String>? =
        KtoxTiming.count("KtoxAnalysis.resolvedTypeArgumentsOf") {
            val context = contextOf(call) ?: return@count null
            val resolved = call.resolvedCallMemo(context) ?: return@count null
            // Keyed by the CANDIDATE's own type parameters: the resulting descriptor is the SUBSTITUTED one, whose
            // parameters are not the keys this map was built with, so asking it found nothing at all.
            val parameters = resolved.candidateDescriptor.typeParameters
            if (parameters.isEmpty()) return@count null
            parameters.map { parameter ->
                val argument = resolved.typeArguments[parameter] ?: return@count null
                // In type-reference shape, its own arguments kept: `MutableList<Int>` is a list of Ints, and the bare
                // `MutableList` a target wrote for it named no type at all. A type Kotlin cannot denote renders as
                // [renderType] spells every type with an undenotable part - an intersection is the class among its
                // members, else Any: `mapTo(mutableListOf("start"))` fills a `MutableList<Comparable<*> & Serializable>`,
                // which C++ wrote as a bare `MutableList`, and `flatMapTo(mutableListOf()) { listOf(it, it.length) }`
                // answers an intersection itself, which left the call with no type arguments and a `{}` deducing none.
                renderType(argument)
            }
        }

    /**
     * Whether [parameter]'s default reads the scope of [function], the function it belongs to: another of its
     * parameters, `this`, or anything reached through a receiver the function has - a member of its class, a member of
     * its extension receiver. Kotlin evaluates a default in the callee, where those are; a call site has none of them.
     */
    fun defaultReadsCalleeScope(
        parameter: org.jetbrains.kotlin.psi.KtParameter,
        function: org.jetbrains.kotlin.psi.KtNamedFunction,
    ): Boolean =
        KtoxTiming.count("KtoxAnalysis.defaultReadsCalleeScope") {
            val default = parameter.defaultValue ?: return@count false
            val context = contextOf(default) ?: return@count false
            val nodes = org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.findChildrenOfType(default, KtElement::class.java) + default
            if (nodes.any { it is org.jetbrains.kotlin.psi.KtThisExpression }) return@count true
            val parameters = function.valueParameters.toSet()
            nodes.filterIsInstance<org.jetbrains.kotlin.psi.KtSimpleNameExpression>().any { reference ->
                val target = context[BindingContext.REFERENCE_TARGET, reference]
                val readsParameter =
                    target is org.jetbrains.kotlin.descriptors.ValueParameterDescriptor &&
                        org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(target) in parameters
                val call = reference.resolvedCallMemo(context)
                readsParameter ||
                    call?.dispatchReceiver is org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver ||
                    call?.extensionReceiver is org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver
            }
        }

    /** Whether every classifier in [type], its arguments' included, has a name a declaration could spell. */
    private fun isDenotable(type: KotlinType): Boolean {
        val descriptor = type.constructor.declarationDescriptor ?: return false
        if (descriptor.name.isSpecial) return false
        return type.arguments.all { it.isStarProjection || isDenotable(it.type) }
    }

    fun suppliedArguments(
        call: KtCallExpression,
    ): Map<String, List<org.jetbrains.kotlin.psi.ValueArgument>>? =
        KtoxTiming.count("KtoxAnalysis.suppliedArguments") {
            val context = contextOf(call) ?: return@count null
            val resolved = call.resolvedCallMemo(context) ?: return@count null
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
     * The parenthesized arguments of [call] in the DECLARED order of the parameters they fill, or null where that
     * order is no positional spelling of the call: a supplied parameter after one the call left to its default (the
     * default is the callee's to spell), a vararg fed by several arguments or by name, or a call the frontend did
     * not bind. A trailing lambda is the last parameter's wherever it is written, and is left out.
     */
    fun argumentsInDeclaredOrder(call: KtCallExpression): List<KtValueArgument>? =
        KtoxTiming.count("KtoxAnalysis.argumentsInDeclaredOrder") {
            val context = contextOf(call) ?: return@count null
            val resolved = call.resolvedCallMemo(context) ?: return@count null
            val parenthesized = call.valueArgumentList?.arguments ?: return@count null
            val ordered = ArrayList<KtValueArgument>()
            var omitted = false
            for (parameter in resolved.resultingDescriptor.valueParameters) {
                val bound = resolved.valueArguments[parameter]
                val arguments = bound?.arguments.orEmpty()
                if (bound == null || bound is org.jetbrains.kotlin.resolve.calls.model.DefaultValueArgument || arguments.isEmpty()) {
                    omitted = true
                    continue
                }
                val written = arguments.filterIsInstance<KtValueArgument>().filter { it in parenthesized }
                // The trailing lambda fills a parameter without standing in the parentheses.
                if (written.isEmpty()) continue
                if (omitted || written.size != 1 || parameter.varargElementType != null) return@count null
                ordered += written.single()
            }
            if (ordered.size != parenthesized.size) return@count null
            ordered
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
     *
     * Any call element: a call expression, a class's super-type call (`: Bag(1, *extra)`) and a secondary
     * constructor's delegation (`: this(n, 0)`) are each bound to one constructor the same way.
     */
    fun resolvedCallee(call: org.jetbrains.kotlin.psi.KtCallElement): ResolvedCallee? =
        KtoxTiming.count("KtoxAnalysis.resolvedCallee") {
            val context = providers[call.project]?.get()?.invoke(call) ?: return@count null
            val resolved = call.resolvedCallMemo(context) ?: return@count null
            calleeOf(resolved.resultingDescriptor, call, implicitReceiverClassOf(resolved))
        }

    /**
     * The qualified name of a STATIC callee [call] is bound to - a class's function that dispatches on no instance
     * (`java.lang.Double.parseDouble`): `<the class's FQN>.<the name>`; null for a member, an extension or a top-level
     * function. A ResolvedCallee's receiverFqn is the instance's, which a static has none of.
     */
    fun staticCalleeFqn(call: KtCallExpression): String? =
        KtoxTiming.count("KtoxAnalysis.staticCalleeFqn") {
            val context = contextOf(call) ?: return@count null
            val descriptor = call.resolvedCallMemo(context)?.resultingDescriptor ?: return@count null
            if (descriptor.dispatchReceiverParameter != null || descriptor.extensionReceiverParameter != null) return@count null
            val owner = descriptor.containingDeclaration as? org.jetbrains.kotlin.descriptors.ClassDescriptor ?: return@count null
            org.jetbrains.kotlin.resolve.DescriptorUtils.getFqNameSafe(owner).asString() + "." + descriptor.name.asString()
        }

    /**
     * The SOURCE declaration of the class whose implicit `this` [resolved] dispatches on — see
     * [ResolvedCallee.implicitReceiverClass]. A receiver the call spells, an extension's receiver
     * parameter and a call through a function value are not one.
     */
    private fun implicitReceiverClassOf(resolved: org.jetbrains.kotlin.resolve.calls.model.ResolvedCall<*>): KtClassOrObject? {
        val receiver =
            resolved.dispatchReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitClassReceiver
                ?: return null
        return sourceOf(receiver.classDescriptor) as? KtClassOrObject
    }

    /**
     * How [call] reaches its IMPLICIT receiver — see [ImplicitReceiverBinding]. The receiver the
     * frontend chose is one of the `this`es in scope at the call, and which one is the whole
     * question a bare call's emission turns on: the enclosing class's own (the emitters' `self:` /
     * `this.`), a receiver lambda's or an extension declaration's (the lowering spells it `this.`
     * and the emitters bind it by depth), an outer one, or none at all. A call THROUGH a value the
     * receiver holds (`cb(5)` on a function-typed property) answers for the property's receiver,
     * flagged [ImplicitReceiverBinding.throughValue]. Null outside the analyzed tree.
     */
    fun implicitReceiverBindingOf(call: KtCallExpression): ImplicitReceiverBinding? =
        KtoxTiming.count("KtoxAnalysis.implicitReceiverBindingOf") {
            val context = contextOf(call) ?: return@count null
            val resolved = call.resolvedCallMemo(context) ?: return@count null
            val variableAsFunction = resolved as? org.jetbrains.kotlin.resolve.calls.model.VariableAsFunctionResolvedCall
            // A receiver function value called bare (`fn()` on a `Ctx.() -> R` inside `fun Ctx.dsl`)
            // takes the innermost `this` as the value's receiver — the invoke's implicit extension
            // receiver, not the variable's.
            val valueReceiver =
                variableAsFunction?.functionCall?.extensionReceiver
                    as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver
            val receiverCall = variableAsFunction?.variableCall ?: resolved
            val extension = valueReceiver != null || receiverCall.resultingDescriptor.extensionReceiverParameter != null
            val receiver = valueReceiver ?: if (extension) receiverCall.extensionReceiver else receiverCall.dispatchReceiver
            // A local's or a parameter's value, as opposed to a property's: the variable the call
            // goes through is a variable descriptor that is not a property.
            val variable = variableAsFunction?.variableCall?.resultingDescriptor
            val valueIsLocal =
                variable is org.jetbrains.kotlin.descriptors.VariableDescriptor &&
                    variable !is org.jetbrains.kotlin.descriptors.PropertyDescriptor
            val valueNativeName = variable?.let { nativeNameOf(it) }
            val implicit =
                receiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver
                    ?: return@count ImplicitReceiverBinding(
                        owner = null,
                        innermost = false,
                        extension = extension,
                        throughValue = variableAsFunction != null,
                        valueIsLocal = valueIsLocal,
                        valueNativeName = valueNativeName,
                    )
            val owner = thisOwnerDeclarationOf(implicit)
            ImplicitReceiverBinding(
                owner = owner,
                innermost = owner != null && owner === innermostThisOwnerOf(call, context),
                extension = extension,
                throughValue = variableAsFunction != null,
                valueIsLocal = valueIsLocal,
                valueNativeName = valueNativeName,
                receiverTypeFqn = fqnOf(implicit.type),
            )
        }

    /**
     * The type FQN of the implicit receiver a bare read or call [expression] goes through — the extension receiver it
     * fills when that is implicit, else its implicit dispatch receiver — or null when it has neither, or without
     * analysis.
     */
    fun implicitReceiverTypeFqnOf(expression: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.implicitReceiverTypeFqnOf") {
            val context = contextOf(expression) ?: return@count null
            val resolved = expression.resolvedCallMemo(context) ?: return@count null
            val receiver =
                resolved.extensionReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver
                    ?: resolved.dispatchReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver
                    ?: return@count null
            fqnOf(receiver.type)
        }

    /**
     * The declaration whose implicit `this` a bare property read or a bare call resolves against as its DISPATCH
     * receiver, paired with whether that `this` is the innermost one at [expression] (the one a bare `this` there
     * names). Null when [expression] has no implicit dispatch receiver: an explicit receiver, an extension receiver, a
     * call through a function value, a local, a static, or no analysis.
     */
    fun implicitDispatchReceiverOf(
        expression: KtExpression,
    ): Pair<org.jetbrains.kotlin.com.intellij.psi.PsiElement, Boolean>? =
        KtoxTiming.count("KtoxAnalysis.implicitDispatchReceiverOf") {
            val context = contextOf(expression) ?: return@count null
            val resolved = expression.resolvedCallMemo(context) ?: return@count null
            if (resolved is org.jetbrains.kotlin.resolve.calls.model.VariableAsFunctionResolvedCall) return@count null
            if (resolved.resultingDescriptor.extensionReceiverParameter != null) return@count null
            val implicit =
                resolved.dispatchReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver
                    ?: return@count null
            val owner = thisOwnerDeclarationOf(implicit) ?: return@count null
            owner to (owner === innermostThisOwnerOf(expression, context))
        }

    /** Whether the object [literal] makes has a property or a function named [name], its own or inherited. */
    fun objectLiteralHasMember(
        literal: org.jetbrains.kotlin.psi.KtObjectLiteralExpression,
        name: String,
    ): Boolean =
        KtoxTiming.count("KtoxAnalysis.objectLiteralHasMember") {
            val made = contextOf(literal)?.get(BindingContext.CLASS, literal.objectDeclaration) ?: return@count false
            val identifier = org.jetbrains.kotlin.name.Name.identifier(name)
            val from = org.jetbrains.kotlin.incremental.components.NoLookupLocation.FROM_BACKEND
            made.unsubstitutedMemberScope.getContributedVariables(identifier, from).isNotEmpty() ||
                made.unsubstitutedMemberScope.getContributedFunctions(identifier, from).isNotEmpty()
        }

    /** The `this` a bare read or call takes implicitly, or a `this` written with a label names - see [receiverReachedBy]. */
    data class ReceiverReach(
        /** The declaration whose `this` it is: a class or object, a receiver lambda's literal, an extension function or property. */
        val owner: org.jetbrains.kotlin.com.intellij.psi.PsiElement,
        /** Whether a bare `this` written in the same place names it. */
        val innermost: Boolean,
        /** Whether it is taken as a receiver the emitters spell for no class's own member: an extension's, a called value's. */
        val throughExtensionOrValue: Boolean,
        /** The receiver's type, or null where it has none to name. */
        val typeFqn: String?,
        /** That type in type-reference shape, its arguments with it (`MutableList<String>`), where the frontend gave one. */
        val typeText: String? = null,
    )

    /**
     * Whose `this` [expression] reaches: the receiver a bare name or call takes implicitly - the extension receiver it
     * fills where the callee is an extension, else its dispatch receiver, and for a function value called bare the
     * receiver the value itself is read through, a bare `::name` as a call of what it names - or the one a `this@label` names. Null where it takes none (a local, a
     * top-level callee, an explicit receiver), where a receiver function value takes it as its own, and without analysis.
     */
    fun receiverReachedBy(expression: KtExpression): ReceiverReach? =
        KtoxTiming.count("KtoxAnalysis.receiverReachedBy") {
            val context = contextOf(expression) ?: return@count null
            if (expression is org.jetbrains.kotlin.psi.KtThisExpression) {
                val named = context[BindingContext.REFERENCE_TARGET, expression.instanceReference] ?: return@count null
                val declaration = org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(named) ?: return@count null
                val owner = (declaration as? org.jetbrains.kotlin.psi.KtPropertyAccessor)?.property ?: declaration
                return@count ReceiverReach(owner, owner === innermostThisOwnerOf(expression, context), false, typeFqnOf(expression), context.getType(expression)?.let { renderType(it) })
            }
            val reference = expression as? org.jetbrains.kotlin.psi.KtCallableReferenceExpression
            if (reference?.receiverExpression != null) return@count null
            val resolved = (reference?.callableReference ?: expression).resolvedCallMemo(context) ?: return@count null
            val value = resolved as? org.jetbrains.kotlin.resolve.calls.model.VariableAsFunctionResolvedCall
            if (value?.functionCall?.extensionReceiver is org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver) return@count null
            val call = value?.variableCall ?: resolved
            val extension = call.resultingDescriptor.extensionReceiverParameter != null
            val receiver =
                (if (extension) call.extensionReceiver else call.dispatchReceiver)
                    as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver ?: return@count null
            val owner = thisOwnerDeclarationOf(receiver) ?: return@count null
            ReceiverReach(
                owner,
                owner === innermostThisOwnerOf(expression, context),
                extension || value != null,
                fqnOf(receiver.type),
                renderType(receiver.type),
            )
        }

    /**
     * The declaration whose `this` [receiver] is, as the node [innermostThisOwnerOf] answers with:
     * a class or object, a receiver lambda's function literal, an extension function, an extension
     * property (an accessor's receiver is its property's). Null for a receiver with no source.
     */
    private fun thisOwnerDeclarationOf(
        receiver: org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver,
    ): org.jetbrains.kotlin.com.intellij.psi.PsiElement? {
        val declaration =
            org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(receiver.declarationDescriptor)
                ?: return null
        return (declaration as? org.jetbrains.kotlin.psi.KtPropertyAccessor)?.property ?: declaration
    }

    /**
     * The name a TOP-LEVEL function is emitted and called under, from its descriptor alone — the
     * same answer for a source declaration (its `@NativeName`, else the file-scoped name its
     * emitter renders) and for one compiled onto the classpath (its annotation, else its Kotlin
     * name). Null for anything that is not a top-level function, and for one whose references a
     * literal replaces. The declaration side stamps this same answer ([topLevelEmission]), so the
     * two cannot name different functions.
     *
     * OVERLOADS — two functions of one package that would emit one name, each with a body ktox
     * writes — carry their parameter types in the name ([overloadSuffixAmong]), as an extension's
     * and a member's do: `generateSequence(seed, next)` and `generateSequence(seedFunction, next)`
     * are two functions in Kotlin, and a dynamic target has one slot per name. They were refused as
     * colliding, or, split across two files of a package, silently overwrote each other at load. A
     * function a `@NativeName` names, an engine binding and a function no ktox library emitted keep
     * their names exactly: the name is someone else's.
     *
     * The runtime library's own top-level functions ([KtoxKotlinRuntime.LIBRARY_PACKAGE]) are
     * emitted under reserved names (`ktox_sequenceOf`): every target puts a top-level function in
     * one scope with the program's, and a program's own `sequence` or `emptySequence` - a local
     * among them - would otherwise be the one called.
     */
    private fun topLevelEmissionOf(
        descriptor: CallableDescriptor,
        project: Project,
    ): String? {
        if (descriptor !is FunctionDescriptor || descriptor is org.jetbrains.kotlin.descriptors.ConstructorDescriptor) return null
        val fragment = descriptor.containingDeclaration as? PackageFragmentDescriptor ?: return null
        if (descriptor.extensionReceiverParameter != null) return null
        if (isLiteralReplaced(descriptor)) return null
        val base = topLevelBaseNameOf(descriptor)
        val reserved = if (fragment.fqName.asString() == KtoxKotlinRuntime.LIBRARY_PACKAGE) "ktox_" else ""
        if (!emitsOwnTopLevelBody(descriptor, project)) return reserved + base
        val peers =
            fragment
                .getMemberScope()
                .getContributedFunctions(descriptor.name, org.jetbrains.kotlin.incremental.components.NoLookupLocation.FROM_BACKEND)
                .filter { peer ->
                    // Whether it is a live declaration ktox writes is asked first: a removed one answers no more.
                    peer.extensionReceiverParameter == null &&
                        emitsOwnTopLevelBody(peer, project) &&
                        !isLiteralReplaced(peer) &&
                        topLevelBaseNameOf(peer) == base
                }.map { it.original }
                .distinct()
        return reserved + base + overloadSuffixAmong(descriptor.original, peers)
    }

    /** A top-level function's name before any overload suffix: its `@NativeName` (or file-scoped name), else its Kotlin name. */
    private fun topLevelBaseNameOf(descriptor: FunctionDescriptor): String {
        (sourceOf(descriptor) as? org.jetbrains.kotlin.psi.KtNamedFunction)?.takeIf { it.parent is org.jetbrains.kotlin.psi.KtFile }?.let {
            return it.declaredNativeName() ?: it.name.orEmpty()
        }
        return nativeNameOf(descriptor) ?: descriptor.name.asString()
    }

    /**
     * Whether ktox writes a body for this top-level function under a name of ktox's own choosing: a source
     * function with a body, no `@NativeName` and no engine binding, or one a ktox library emitted without an
     * annotation. Only those take an overload suffix.
     */
    private fun emitsOwnTopLevelBody(
        descriptor: FunctionDescriptor,
        project: Project,
    ): Boolean {
        (sourceOf(descriptor) as? org.jetbrains.kotlin.psi.KtNamedFunction)?.let { source ->
            // A declaration taken out of its file - a runtime function nothing reached ([KtoxKotlinRuntime.settle]) - is
            // still in the package's scope, and is no function at all.
            if (source.parent !is org.jetbrains.kotlin.psi.KtFile) return false
            return source.hasBody() && !source.isExternalBinding() && source.nativeName() == null && !source.isDefinitionSuppressed()
        }
        return isEmittedByKtox(descriptor, project) && nativeNameOf(descriptor) == null
    }

    /**
     * The name a TOP-LEVEL source function is emitted under ([topLevelEmissionOf]), for its declaration emitter;
     * null for anything else, or without analysis.
     */
    fun topLevelEmission(function: org.jetbrains.kotlin.psi.KtNamedFunction): String? =
        KtoxTiming.count("KtoxAnalysis.topLevelEmission") {
            if (function.parent !is org.jetbrains.kotlin.psi.KtFile || function.receiverTypeReference != null) return@count null
            topLevelEmissionOf(functionDescriptorOf(function) ?: return@count null, function.project)
        }

    /**
     * Whether [call] INVOKES a function VALUE — resolves to the `invoke` a function type declares
     * ([isFunctionTypeInvoke]), spelled `fn(x)`, `x.fn()` or `fn.invoke(x)` alike — as opposed to
     * a program class's `operator fun invoke` or any other member named `invoke`. The value's
     * declared type may be a `Function`, a `KFunction` or a `SuspendFunction`: the frontend
     * resolves every one of them to the function class's own member.
     */
    fun invokesFunctionValue(call: KtCallExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.invokesFunctionValue") {
            val context = contextOf(call) ?: return@count false
            val descriptor = call.resolvedCallMemo(context)?.resultingDescriptor ?: return@count false
            isFunctionTypeInvoke(descriptor)
        }

    /**
     * Whether a TYPE REFERENCE names a `KProperty` or `KMutableProperty` — the reflective handle a
     * delegate's `getValue`/`setValue` declares its property parameter as, unnumbered or numbered
     * — by the compiler's own classification of the resolved type. Null without analysis.
     */
    fun isKPropertyTypeReference(ref: org.jetbrains.kotlin.psi.KtTypeReference): Boolean? =
        KtoxTiming.count("KtoxAnalysis.isKPropertyTypeReference") {
            val context = providers[ref.project]?.get()?.invoke(ref) ?: return@count null
            val type = context[BindingContext.TYPE, ref] ?: return@count null
            org.jetbrains.kotlin.builtins.ReflectionTypes.hasKPropertyTypeFqName(type) ||
                org.jetbrains.kotlin.builtins.ReflectionTypes.hasKMutablePropertyTypeFqName(type) ||
                org.jetbrains.kotlin.builtins.ReflectionTypes.isNumberedKPropertyOrKMutablePropertyType(type)
        }

    /**
     * The type the frontend gave the [index]th parameter of a LAMBDA literal — inferred from the
     * parameter it is passed to, whatever generic signature that parameter has — as a base FQN with
     * no nullability marker. Null for a parameter it could not name (a type parameter), or without
     * analysis.
     */
    fun lambdaParameterTypeFqn(
        literal: org.jetbrains.kotlin.psi.KtFunctionLiteral,
        index: Int,
    ): String? =
        KtoxTiming.count("KtoxAnalysis.lambdaParameterTypeFqn") {
            val context = providers[literal.project]?.get()?.invoke(literal) ?: return@count null
            val function = context[BindingContext.FUNCTION, literal] ?: return@count null
            val parameter = function.valueParameters.getOrNull(index) ?: return@count null
            fqnOf(parameter.type)?.removeSuffix("?")
        }

    /**
     * The EXTENSION PROPERTY a `::name` reference binds — bare through a receiver in scope, or
     * `recv::name` — as its SOURCE declaration; null for a member or top-level property, a
     * function, a classpath extension property (no declaration to name a free face from), or no
     * analysis. A property reference is a read of the property's getter, and an extension
     * property's getter is the free face its declaration emits, receiver first.
     */
    fun extensionPropertyOfReference(e: org.jetbrains.kotlin.psi.KtCallableReferenceExpression): org.jetbrains.kotlin.psi.KtProperty? =
        KtoxTiming.count("KtoxAnalysis.extensionPropertyOfReference") {
            val context = contextOf(e) ?: return@count null
            val descriptor =
                e.callableReference.resolvedCallMemo(context)?.resultingDescriptor
                    ?: context[BindingContext.REFERENCE_TARGET, e.callableReference] as? CallableDescriptor
                    ?: return@count null
            if (descriptor !is org.jetbrains.kotlin.descriptors.PropertyDescriptor) return@count null
            if (descriptor.extensionReceiverParameter == null) return@count null
            if (isStandardLibrary(descriptor, e.project)) return@count null
            org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(descriptor.original)
                as? org.jetbrains.kotlin.psi.KtProperty
        }

    /**
     * Whether the frontend bound [call] to a STANDARD LIBRARY function ([isStandardLibrary]) — the
     * callee a language lowering owns, whatever same-named declaration a by-name walk turns up for
     * the site. A call THROUGH a value (`fn(3)` on a function-typed local or property, resolved to
     * the function type's `invoke`) is not one: the value is the program's, and a walk's claim on
     * the name stands for it.
     */
    fun resolvesToStandardLibrary(call: KtCallExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.resolvesToStandardLibrary") {
            val context = contextOf(call) ?: return@count false
            isStandardLibraryCall(call.resolvedCallMemo(context) ?: return@count false, call.project)
        }

    /**
     * The package of the TOP-LEVEL function the frontend bound [call] to (declared in a package, taking no extension
     * receiver), or null for any other callee.
     */
    fun topLevelFunctionPackageOf(call: KtCallExpression): String? =
        KtoxTiming.count("KtoxAnalysis.topLevelFunctionPackageOf") {
            val context = contextOf(call) ?: return@count null
            val descriptor = call.resolvedCallMemo(context)?.resultingDescriptor ?: return@count null
            if (descriptor.extensionReceiverParameter != null) return@count null
            (descriptor.containingDeclaration as? org.jetbrains.kotlin.descriptors.PackageFragmentDescriptor)?.fqName?.asString()
        }

    /** [resolvesToStandardLibrary] for a NAMED-INFIX call (`a step b`, `a until b`), by [resolvedInfixCallee]'s rule. */
    fun infixResolvesToStandardLibrary(binary: org.jetbrains.kotlin.psi.KtBinaryExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.infixResolvesToStandardLibrary") {
            val context = contextOf(binary) ?: return@count false
            isStandardLibraryCall(binary.operationReference.resolvedCallMemo(context) ?: return@count false, binary.project)
        }

    private fun isStandardLibraryCall(
        resolved: org.jetbrains.kotlin.resolve.calls.model.ResolvedCall<*>,
        project: Project,
    ): Boolean {
        if (resolved is org.jetbrains.kotlin.resolve.calls.model.VariableAsFunctionResolvedCall) return false
        return isStandardLibrary(unwrapImportedFromObject(resolved.resultingDescriptor), project)
    }

    /**
     * Whether [expr]'s type is one the STANDARD LIBRARY owns outright — so that no user declaration
     * can put a member on it, and a call on it is the stdlib's whatever else in the module shares
     * the name: a built-in scalar, `String` or `CharSequence`; or a runtime-owned class
     * ([isRuntimeOwned]) of the collection family — the built-ins' `Iterable`, `Map`, `Iterator`
     * and `Map.Entry` and everything under them, the JDK's `ArrayList` and `HashMap` behind their
     * aliases included — or one the standard library declares in its sequences package. Keyed on
     * the type's classifier, never on its spelling: a program class named `String`, or one
     * implementing `Iterable`, is the program's.
     */
    fun isStandardLibraryOwnedReceiver(expr: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isStandardLibraryOwnedReceiver") {
            // A node a lowering wrote has the type it was stamped with, and no other.
            val type = typeOf(expr) ?: return@count expr.getUserData(SYNTHESIZED_TYPE)?.let { namesStandardLibraryOwned(it) } == true
            if (KotlinBuiltIns.isPrimitiveTypeOrNullablePrimitiveType(type) ||
                KotlinBuiltIns.isStringOrNullableString(type) ||
                KotlinBuiltIns.isCharSequenceOrNullableCharSequence(type)
            ) {
                return@count true
            }
            val classifier = type.constructor.declarationDescriptor as? ClassDescriptor ?: return@count false
            if (!isRuntimeOwned(classifier, expr.project)) return@count false
            val builtIns = classifier.module.builtIns
            val collectionRoots = listOf(builtIns.iterable, builtIns.map, builtIns.iterator, builtIns.mapEntry)
            collectionRoots.any { org.jetbrains.kotlin.resolve.DescriptorUtils.isSubclass(classifier, it) } ||
                (classifier.containingDeclaration as? PackageFragmentDescriptor)?.fqName ==
                org.jetbrains.kotlin.name.StandardClassIds.BASE_SEQUENCES_PACKAGE
        }

    /** [isStandardLibraryOwnedReceiver] for a type known by its name alone: a scalar, a text, a collection or a sequence. */
    private fun namesStandardLibraryOwned(fqn: String): Boolean {
        val name = org.jetbrains.kotlin.name.FqName(fqn.removeSuffix("?").substringBefore('<'))
        return name.toUnsafe() in org.jetbrains.kotlin.builtins.StandardNames.FqNames.fqNameToPrimitiveType ||
            name.asString() == "kotlin.String" || name.asString() == "kotlin.CharSequence" ||
            name.parent() == org.jetbrains.kotlin.name.StandardClassIds.BASE_COLLECTIONS_PACKAGE ||
            name.parent() == org.jetbrains.kotlin.name.StandardClassIds.BASE_SEQUENCES_PACKAGE
    }

    /** Whether [loop] walks a value whose `iterator()` the PROGRAM declares (a class's operator, or an extension). */
    fun loopIteratesProgramIterator(loop: org.jetbrains.kotlin.psi.KtForExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.loopIteratesProgramIterator") {
            val range = loop.loopRange ?: return@count false
            val context = contextOf(range) ?: return@count false
            val descriptor = context[BindingContext.LOOP_RANGE_ITERATOR_RESOLVED_CALL, range]?.resultingDescriptor ?: return@count false
            sourceOf(descriptor) is org.jetbrains.kotlin.psi.KtNamedFunction
        }

    /**
     * Whether [loop] walks an ITERATOR itself: its `iterator()` is the standard library's `Iterator<T>.iterator()`,
     * which answers the iterator it is called on - a program's own Iterator class, or what a collection's `iterator()`
     * answered.
     */
    fun loopIteratesAnIterator(loop: org.jetbrains.kotlin.psi.KtForExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.loopIteratesAnIterator") {
            val range = loop.loopRange ?: return@count false
            val context = contextOf(range) ?: return@count false
            val descriptor = context[BindingContext.LOOP_RANGE_ITERATOR_RESOLVED_CALL, range]?.resultingDescriptor ?: return@count false
            if (descriptor.fqNameSafe.asString() != "kotlin.collections.iterator") return@count false
            val receiver = descriptor.original.extensionReceiverParameter?.type?.constructor?.declarationDescriptor as? ClassDescriptor
            receiver?.fqNameSafe?.asString() == "kotlin.collections.Iterator"
        }

    /**
     * Whether [loop]'s range is typed as Kotlin's `Iterable` or `Collection` interface, or a type parameter bounded by
     * one: a value that may be a program's own class implementing it as much as a target's own collection.
     */
    fun loopRangeIsAnIterableInterface(loop: org.jetbrains.kotlin.psi.KtForExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.loopRangeIsAnIterableInterface") {
            val type = loop.loopRange?.let { typeOf(it) } ?: return@count false
            fun named(t: KotlinType) = (t.constructor.declarationDescriptor as? ClassDescriptor)?.fqNameSafe?.asString() in ITERABLE_INTERFACES
            when (val classifier = type.constructor.declarationDescriptor) {
                is ClassDescriptor -> named(type)
                is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor -> classifier.upperBounds.any { named(it) }
                else -> false
            }
        }

    private val ITERABLE_INTERFACES =
        setOf(
            "kotlin.collections.Iterable", "kotlin.collections.MutableIterable", "kotlin.collections.Collection",
            "kotlin.collections.MutableCollection",
        )

    /**
     * What Kotlin iteration the PROGRAM class or object [cls] implements: `Iterator`, `Iterable` (an Iterable or a
     * Sequence, which both answer `iterator()`), or null.
     */
    fun kotlinIterationOf(cls: KtClassOrObject): String? =
        KtoxTiming.count("KtoxAnalysis.kotlinIterationOf") {
            val descriptor = classDescriptorOfDeclaration(cls) ?: return@count null
            val names =
                org.jetbrains.kotlin.types.TypeUtils
                    .getAllSupertypes(descriptor.defaultType)
                    .mapNotNullTo(HashSet()) { (it.constructor.declarationDescriptor as? ClassDescriptor)?.fqNameSafe?.asString() }
            when {
                "kotlin.collections.Iterator" in names -> "Iterator"
                "kotlin.collections.Iterable" in names || "kotlin.sequences.Sequence" in names -> "Iterable"
                else -> null
            }
        }

    /** Whether the `in` / `!in` [binary] resolves to a `contains` the PROGRAM declares (a class's operator, or an extension). */
    fun containsIsProgramDeclaration(binary: org.jetbrains.kotlin.psi.KtBinaryExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.containsIsProgramDeclaration") {
            val context = contextOf(binary) ?: return@count false
            val descriptor = binary.operationReference.resolvedCallMemo(context)?.resultingDescriptor ?: return@count false
            sourceOf(descriptor) is org.jetbrains.kotlin.psi.KtNamedFunction
        }

    /** Whether the `++` / `--` [unary] is bound to an `inc` / `dec` the PROGRAM declares. */
    fun stepIsProgramDeclaration(unary: org.jetbrains.kotlin.psi.KtUnaryExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.stepIsProgramDeclaration") {
            val context = contextOf(unary) ?: return@count false
            val descriptor = unary.operationReference.resolvedCallMemo(context)?.resultingDescriptor ?: return@count false
            sourceOf(descriptor) is org.jetbrains.kotlin.psi.KtNamedFunction
        }

    /**
     * Whether [call] is bound to an extension on a TYPE PARAMETER receiver - a scope function (`T.apply`, `T.let`),
     * a lowering on any receiver - as opposed to an extension on a concrete type (`CharSequence.isEmpty`,
     * `StringBuilder.clear`), which a runtime class answers as its own member.
     */
    fun calleeIsGenericExtension(call: org.jetbrains.kotlin.psi.KtCallExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.calleeIsGenericExtension") {
            val context = contextOf(call) ?: return@count false
            // The ORIGINAL declaration's receiver: the resolved call's is substituted (`T.apply` on a StringBuilder
            // reads as `StringBuilder.apply`), which named every scope function a runtime class's member.
            val receiver = call.resolvedCallMemo(context)?.resultingDescriptor?.original?.extensionReceiverParameter ?: return@count false
            receiver.type.constructor.declarationDescriptor is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor
        }

    /**
     * The name of the MEMBER operator function the PROGRAM declares that the prefix [unary] is bound to (`not`,
     * `unaryMinus`, `unaryPlus`), or null for an operator of the language's own, the standard library's, or an extension.
     */
    fun programMemberUnaryOperatorOf(unary: org.jetbrains.kotlin.psi.KtUnaryExpression): String? =
        KtoxTiming.count("KtoxAnalysis.programMemberUnaryOperatorOf") {
            val context = contextOf(unary) ?: return@count null
            val descriptor = unary.operationReference.resolvedCallMemo(context)?.resultingDescriptor ?: return@count null
            if (sourceOf(descriptor) !is org.jetbrains.kotlin.psi.KtNamedFunction) return@count null
            // A MEMBER only: an extension operator is a free function, called as every other extension is.
            if (descriptor.dispatchReceiverParameter == null || descriptor.extensionReceiverParameter != null) return@count null
            descriptor.name.asString()
        }

    /**
     * The Kotlin name of the operator function the PROGRAM declares that [binary] is bound to (`plusAssign`, `plus`,
     * `contains`...), or null for an operator of the language's own or the standard library's.
     */
    fun programOperatorNameOf(binary: org.jetbrains.kotlin.psi.KtBinaryExpression): String? =
        KtoxTiming.count("KtoxAnalysis.programOperatorNameOf") {
            val context = contextOf(binary) ?: return@count null
            val descriptor = binary.operationReference.resolvedCallMemo(context)?.resultingDescriptor ?: return@count null
            if (sourceOf(descriptor) !is org.jetbrains.kotlin.psi.KtNamedFunction) return@count null
            descriptor.name.asString()
        }

    /** Whether [call] constructs `kotlin.Any` itself, as the frontend bound it. */
    fun constructsAny(call: KtCallExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.constructsAny") {
            val context = contextOf(call) ?: return@count false
            val constructor =
                call.resolvedCallMemo(context)?.resultingDescriptor as? org.jetbrains.kotlin.descriptors.ConstructorDescriptor
                    ?: return@count false
            constructor.constructedClass.fqNameSafe.asString() == "kotlin.Any"
        }

    /**
     * Whether [call] CONSTRUCTS a class the runtime owns ([isRuntimeOwned]) — a stdlib class, or the
     * JDK's behind a Kotlin alias (`HashMap()`, whose constructor the frontend reaches through the
     * alias's own) — as opposed to a program or library class. Null when the frontend bound no
     * constructor, or analysis is unavailable.
     */
    fun constructsRuntimeOwnedClass(call: KtCallExpression): Boolean? =
        KtoxTiming.count("KtoxAnalysis.constructsRuntimeOwnedClass") {
            val context = contextOf(call) ?: return@count null
            val descriptor = call.resolvedCallMemo(context)?.resultingDescriptor ?: return@count null
            val constructor =
                (descriptor as? org.jetbrains.kotlin.descriptors.impl.TypeAliasConstructorDescriptor)
                    ?.underlyingConstructorDescriptor
                    ?: descriptor as? org.jetbrains.kotlin.descriptors.ConstructorDescriptor
                    ?: return@count null
            isRuntimeOwned(constructor.constructedClass, call.project)
        }

    /**
     * Whether the classifier a TYPE REFERENCE names is a class the runtime owns ([isRuntimeOwned])
     * — a built-in, a stdlib class, a JDK class behind its alias. Null when the reference names no
     * class (a type parameter), or analysis is unavailable.
     */
    fun isRuntimeOwnedType(ref: org.jetbrains.kotlin.psi.KtTypeReference): Boolean? =
        KtoxTiming.count("KtoxAnalysis.isRuntimeOwnedType") {
            val context = providers[ref.project]?.get()?.invoke(ref) ?: return@count null
            val type = context[BindingContext.TYPE, ref] ?: return@count null
            val classifier = type.constructor.declarationDescriptor as? ClassDescriptor ?: return@count null
            isRuntimeOwned(classifier, ref.project)
        }

    /**
     * The DECLARED type of the variable, parameter or property [ref] names - before any smart cast at this position,
     * which [typeFqnOf] answers with. Null when [ref] names no variable, or analysis is unavailable.
     */
    fun declaredTypeFqnOf(ref: org.jetbrains.kotlin.psi.KtNameReferenceExpression): String? =
        KtoxTiming.count("KtoxAnalysis.declaredTypeFqnOf") {
            val context = contextOf(ref) ?: return@count null
            val target =
                context[BindingContext.REFERENCE_TARGET, ref] as? org.jetbrains.kotlin.descriptors.VariableDescriptor
                    ?: return@count null
            fqnOf(target.type)
        }

    /** Whether the variable [ref] names is DECLARED by a type parameter (`x: T`, `x: T?`), whatever it is narrowed to here. */
    fun declaredTypeIsTypeParameter(ref: org.jetbrains.kotlin.psi.KtNameReferenceExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.declaredTypeIsTypeParameter") {
            val context = contextOf(ref) ?: return@count false
            val target =
                context[BindingContext.REFERENCE_TARGET, ref] as? org.jetbrains.kotlin.descriptors.VariableDescriptor
                    ?: return@count false
            target.type.constructor.declarationDescriptor is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor
        }

    /**
     * The declared type of the variable [ref] names, in type-reference shape with its type arguments
     * (`MutableList<String>`), as [expressionTypeText] spells a type; null when [ref] names no variable.
     */
    fun declaredTypeTextOf(ref: org.jetbrains.kotlin.psi.KtNameReferenceExpression): String? =
        KtoxTiming.count("KtoxAnalysis.declaredTypeTextOf") {
            val context = contextOf(ref) ?: return@count null
            val target =
                context[BindingContext.REFERENCE_TARGET, ref] as? org.jetbrains.kotlin.descriptors.VariableDescriptor
                    ?: return@count null
            renderType(target.type)
        }

    /** The type the frontend gave [property], declared or inferred, in type-reference shape; null without analysis. */
    fun propertyTypeText(property: org.jetbrains.kotlin.psi.KtProperty): String? =
        KtoxTiming.count("KtoxAnalysis.propertyTypeText") {
            val context = contextOf(property) ?: return@count null
            val descriptor = context[BindingContext.VARIABLE, property] ?: return@count null
            renderType(descriptor.type)
        }

    /** The frontend's type of [expr], the smart-cast one where it narrowed the expression. */
    private fun typeOf(expr: KtExpression): KotlinType? {
        val context = contextOf(expr) ?: return null
        return smartCastTypeOf(context, expr) ?: context.getType(expr)
    }

    /**
     * Whether [descriptor] is the `invoke` of a FUNCTION TYPE — the member the frontend resolves
     * `fn(x)` and `x.fn()` to on a `(A) -> R` or `A.() -> R` value — declared by the built-ins'
     * fictitious function classes ([FunctionClassDescriptor]: `Function1`, `SuspendFunction1`, the
     * reflective `KFunction1`). Not a program class's `operator fun invoke`, and not another member
     * a function class inherits from `Any`.
     */
    private fun isFunctionTypeInvoke(descriptor: CallableDescriptor): Boolean {
        // A `KFunction1` value's `invoke` is the fake override its interface inherits from the
        // function class: the member it overrides is the one that says what it is.
        val real =
            (descriptor as? CallableMemberDescriptor)?.let { org.jetbrains.kotlin.resolve.DescriptorUtils.unwrapFakeOverride(it) }
                ?: descriptor
        return real.name == org.jetbrains.kotlin.util.OperatorNameConventions.INVOKE &&
            real.containingDeclaration is FunctionClassDescriptor
    }

    /**
     * The frontend's callee of a NAMED-INFIX call (`a says b`), by [resolvedCallee]'s rule: the
     * operation reference is the call's callee, and it resolves like any other. A stdlib callee
     * (`Boolean.or`, `Int.shl`) answers null — those are the operators the emitters own.
     */
    /**
     * The name of the single parameter the operator of [binary] resolved to (`element` for `xs += x`'s
     * `plusAssign(element: T)`, `elements` for its `Iterable` overload), or null when it has not exactly one or analysis
     * cannot answer. [resolvedInfixCallee] answers named infix calls only.
     */
    /**
     * The type of the receiver a bare call or read [expression] takes IMPLICITLY from the innermost `this`, where what
     * it reaches is the standard library's and the receiver is a container that is no list: a set, a map, a sequence,
     * or a collection read through `Iterable` or `Collection`. Null for anything else - a written receiver, a `this`
     * further out, a list or an array (which every target reads as it reads an unqualified call), a program's own
     * function.
     *
     * A target chooses how to read such a container by the receiver it is shown, and an implicit one shows nothing:
     * `fun Set<Int>.doubled() = map { it * 2 }` called an array's `map` on a JS Set.
     */
    fun implicitContainerReceiverTypeOf(expression: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.implicitContainerReceiverTypeOf") {
            val context = contextOf(expression) ?: return@count null
            val resolved = expression.resolvedCallMemo(context) ?: return@count null
            if (resolved is org.jetbrains.kotlin.resolve.calls.model.VariableAsFunctionResolvedCall) return@count null
            if (!resolved.resultingDescriptor.original.fqNameSafe.asString().startsWith("kotlin.")) return@count null
            val receiver =
                resolved.extensionReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver
                    ?: resolved.dispatchReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver
                    ?: return@count null
            if (thisOwnerDeclarationOf(receiver) !== innermostThisOwnerOf(expression, context)) return@count null
            val fqn = fqnOf(receiver.type)?.removeSuffix("?") ?: return@count null
            val container =
                fqn == "kotlin.sequences.Sequence" ||
                    (fqn.startsWith("kotlin.collections.") && !fqn.endsWith("List") && !fqn.endsWith("Iterator")) ||
                    (fqn.startsWith("java.util.") && (fqn.endsWith("Set") || fqn.endsWith("Map")))
            fqn.takeIf { container }
        }

    /** [operatorParameterName] for the NAMED spelling of an operator: the one parameter `xs.plus(4)` resolved to. */
    fun singleParameterName(call: KtCallExpression): String? =
        KtoxTiming.count("KtoxAnalysis.singleParameterName") {
            val context = contextOf(call) ?: return@count null
            call.resolvedCallMemo(context)?.resultingDescriptor?.valueParameters?.singleOrNull()?.name?.asString()
        }

    /** Whether the frontend types [expr] as a container of the standard library: a collection, a map, an array, a sequence. */
    fun isContainerTyped(expr: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isContainerTyped") {
            val fqn = typeOf(expr)?.let { fqnOf(it) }?.removeSuffix("?") ?: return@count false
            fqn.startsWith("kotlin.collections.") || fqn == "kotlin.sequences.Sequence" || fqn == "kotlin.Array" ||
                (fqn.startsWith("kotlin.") && fqn.endsWith("Array")) || fqn.startsWith("java.util.")
        }

    /**
     * Whether [binary] is a `+` or a `-` (or their assignments) of a list, a map or a sequence that takes a SET as the
     * elements it adds or removes: `xs - setOf(3)`. The operator walks what it is handed, and a target whose set is no
     * list walks it as the list of its elements. A set that is one ELEMENT (`listOfSets + setOf(1)`, which the
     * frontend bound to the parameter `element`) is not walked.
     */
    fun takesSetAsElements(binary: org.jetbrains.kotlin.psi.KtBinaryExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.takesSetAsElements") {
            val token = binary.operationToken
            val walks =
                token == org.jetbrains.kotlin.lexer.KtTokens.PLUS || token == org.jetbrains.kotlin.lexer.KtTokens.MINUS ||
                    token == org.jetbrains.kotlin.lexer.KtTokens.PLUSEQ || token == org.jetbrains.kotlin.lexer.KtTokens.MINUSEQ
            if (!walks) return@count false
            val left = binary.left ?: return@count false
            val right = binary.right ?: return@count false
            if (!isSetTyped(right) || isSetTyped(left) || !isContainerTyped(left)) return@count false
            operatorParameterName(binary)?.let { it == "elements" || it == "keys" } ?: true
        }

    /** The `+` and `-` of the standard library's collections and sequences, which answer a new container. */
    private val COLLECTION_OPERATORS: Set<String> =
        setOf("kotlin.collections.plus", "kotlin.collections.minus", "kotlin.sequences.plus", "kotlin.sequences.minus")

    /**
     * The parameter the frontend bound the right operand of [binary] to, where [binary] is a `+` or a `-` of the
     * standard library's collections or sequences, or the `+=` or `-=` that assigns what one answers (`element`,
     * `elements`, `key`, `keys`, `pair`, `pairs`, `map`); null for any other operator, and for one the frontend did
     * not bind.
     */
    fun collectionOperatorOperand(binary: org.jetbrains.kotlin.psi.KtBinaryExpression): String? =
        KtoxTiming.count("KtoxAnalysis.collectionOperatorOperand") {
            val token = binary.operationToken
            val walks =
                token == org.jetbrains.kotlin.lexer.KtTokens.PLUS || token == org.jetbrains.kotlin.lexer.KtTokens.MINUS ||
                    token == org.jetbrains.kotlin.lexer.KtTokens.PLUSEQ || token == org.jetbrains.kotlin.lexer.KtTokens.MINUSEQ
            if (!walks) return@count null
            val fqn = resolvedCallableFqn(binary.operationReference) ?: return@count null
            // `plusAssign` and `minusAssign` change the collection they are called on: they are the mutation core lowers.
            // A sequence's `+` and `-` (kotlin.sequences) answer a sequence, and name their operand the same way.
            if (fqn !in COLLECTION_OPERATORS) return@count null
            operatorParameterName(binary)
        }

    /**
     * The simple name of the type the extension [reference] is bound to is declared ON - `Set` for
     * `operator fun <T> Set<T>.plus(element: T)`, `Iterable`, `Map` - or null for what is no extension, or is bound
     * to nothing. It names the overload's family where the value's own type says more (a `MutableList` is handed to
     * `Collection<T>.plus`) or less (an elvis in parentheses).
     */
    fun extensionReceiverName(reference: org.jetbrains.kotlin.psi.KtSimpleNameExpression): String? =
        KtoxTiming.count("KtoxAnalysis.extensionReceiverName") {
            val context = contextOf(reference) ?: return@count null
            val resolved = reference.resolvedCallMemo(context) ?: return@count null
            resolved.resultingDescriptor.original.extensionReceiverParameter
                ?.type
                ?.constructor
                ?.declarationDescriptor
                ?.name
                ?.asString()
        }

    /**
     * The argument [call] hands to the parameter named [parameter] of the function the frontend bound it to, or null
     * where it hands none (the parameter has a default, or a vararg got nothing) or the call is bound to nothing.
     * The overload decides, not the position: `sortedSetOf(comparator, 3, 1)` and `sortedSetOf(3, 1)` both start
     * with an argument, and only the first one's is a `comparator`.
     */
    fun argumentBoundTo(
        call: KtCallExpression,
        parameter: String,
    ): KtExpression? =
        KtoxTiming.count("KtoxAnalysis.argumentBoundTo") {
            val context = contextOf(call) ?: return@count null
            val resolved = call.resolvedCallMemo(context) ?: return@count null
            resolved.valueArguments.entries
                .firstOrNull { it.key.name.asString() == parameter }
                ?.value
                ?.arguments
                ?.singleOrNull()
                ?.getArgumentExpression()
        }

    /**
     * Whether the value of [expr] may be a collection or an array when the program runs: its type names one, or
     * rules none out (`Any`, a type parameter, a type the frontend did not give).
     */
    fun mayBeACollection(expr: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.mayBeACollection") {
            val type = typeOf(expr) ?: return@count true
            val named = type.constructor.declarationDescriptor as? ClassDescriptor ?: return@count true
            named.fqNameSafe.asString() == "kotlin.Any" || isContainerTyped(expr)
        }

    fun operatorParameterName(binary: org.jetbrains.kotlin.psi.KtBinaryExpression): String? =
        KtoxTiming.count("KtoxAnalysis.operatorParameterName") {
            val context = contextOf(binary) ?: return@count null
            binary.operationReference.resolvedCallMemo(context)?.resultingDescriptor?.valueParameters?.singleOrNull()?.name?.asString()
        }

    /**
     * The callee record of the PROGRAM extension operator [element] is bound to - `a + b` to `operator fun V.plus`,
     * `-v` to `operator fun V.unaryMinus`, `a[i]` to `operator fun V.get` (or `set`, as an assignment's target), `v(1)`
     * to `operator fun V.invoke` - or null when the operator is a member's, the language's, a library's, or analysis
     * cannot answer.
     */
    fun programExtensionOperatorCallee(element: org.jetbrains.kotlin.psi.KtExpression): ResolvedCallee? =
        KtoxTiming.count("KtoxAnalysis.programExtensionOperatorCallee") {
            val context = contextOf(element) ?: return@count null
            val resolved =
                when (element) {
                    is org.jetbrains.kotlin.psi.KtOperationExpression -> element.operationReference.resolvedCallMemo(context)
                    is org.jetbrains.kotlin.psi.KtArrayAccessExpression -> {
                        val assigned =
                            (element.parent as? org.jetbrains.kotlin.psi.KtBinaryExpression)?.let {
                                it.left === element && it.operationToken == org.jetbrains.kotlin.lexer.KtTokens.EQ
                            } == true
                        context[if (assigned) BindingContext.INDEXED_LVALUE_SET else BindingContext.INDEXED_LVALUE_GET, element]
                    }
                    is KtCallExpression ->
                        (element.resolvedCallMemo(context) as? org.jetbrains.kotlin.resolve.calls.model.VariableAsFunctionResolvedCall)
                            ?.functionCall
                    else -> null
                } ?: return@count null
            val descriptor = resolved.resultingDescriptor
            val declaration = sourceOf(descriptor) as? org.jetbrains.kotlin.psi.KtNamedFunction
            if (declaration == null) {
                // A ktox LIBRARY's extension operator - the runtime library's `Sequence.minus` among them - is the call it
                // names, as a program's own is: its face is the one the library emitted.
                val function = descriptor as? FunctionDescriptor ?: return@count null
                if (!function.isOperator || function.extensionReceiverParameter == null) return@count null
                if (function.containingDeclaration !is PackageFragmentDescriptor) return@count null
                if (!isEmittedByKtox(function, element.project)) return@count null
                return@count calleeOf(descriptor, element)
            }
            // An ENUM's member operator is a function taking the entry, as an extension is: an entry is a bare value.
            if (!isProgramEnumMember(declaration) &&
                (declaration.receiverTypeReference == null || declaration.parent !is org.jetbrains.kotlin.psi.KtFile)
            ) {
                return@count null
            }
            if (!declaration.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OPERATOR_KEYWORD)) return@count null
            calleeOf(descriptor, element)
        }

    /** Whether [declaration] is a member function of an enum the program declares and ktox emits. */
    private fun isProgramEnumMember(declaration: org.jetbrains.kotlin.psi.KtNamedFunction): Boolean {
        if (declaration.receiverTypeReference != null) return false
        val enum = (declaration.parent as? org.jetbrains.kotlin.psi.KtClassBody)?.parent as? org.jetbrains.kotlin.psi.KtClass ?: return false
        return enum.isEnum() && !enum.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.EXTERNAL_KEYWORD) && !enum.isDefinitionSuppressed()
    }

    /**
     * The callee record of the enum member INFIX function [binary] names - `a beats b` with `infix fun beats` declared
     * in a program enum - or null for any other binary expression.
     */
    fun programEnumInfixCallee(binary: org.jetbrains.kotlin.psi.KtBinaryExpression): ResolvedCallee? =
        KtoxTiming.count("KtoxAnalysis.programEnumInfixCallee") {
            if (binary.operationToken != org.jetbrains.kotlin.lexer.KtTokens.IDENTIFIER) return@count null
            val context = contextOf(binary) ?: return@count null
            val descriptor = binary.operationReference.resolvedCallMemo(context)?.resultingDescriptor ?: return@count null
            val declaration = sourceOf(descriptor) as? org.jetbrains.kotlin.psi.KtNamedFunction ?: return@count null
            if (!isProgramEnumMember(declaration)) return@count null
            calleeOf(descriptor, binary)
        }

    /**
     * The callee record of the PROGRAM member `operator fun get` / `set` an indexed access is bound to - `g[1, 0]` to
     * `Grid.get(x, y)`, `g[1, 0] = 5` (as a plain assignment's target) to `Grid.set` - or null for an index of the
     * language's own, a collection's, a library's, an extension's ([programExtensionOperatorCallee]), an engine binding
     * (`external`, `@NativeName` on the member or its class), or when analysis cannot answer.
     */
    fun programMemberIndexOperatorCallee(access: org.jetbrains.kotlin.psi.KtArrayAccessExpression): ResolvedCallee? =
        KtoxTiming.count("KtoxAnalysis.programMemberIndexOperatorCallee") {
            val context = contextOf(access) ?: return@count null
            val assigned =
                (access.parent as? org.jetbrains.kotlin.psi.KtBinaryExpression)?.let {
                    it.left === access && it.operationToken == org.jetbrains.kotlin.lexer.KtTokens.EQ
                } == true
            val resolved =
                context[if (assigned) BindingContext.INDEXED_LVALUE_SET else BindingContext.INDEXED_LVALUE_GET, access]
                    ?: return@count null
            val descriptor = resolved.resultingDescriptor
            if (descriptor.dispatchReceiverParameter == null || descriptor.extensionReceiverParameter != null) return@count null
            val declaration = sourceOf(descriptor) as? org.jetbrains.kotlin.psi.KtNamedFunction ?: return@count null
            if (!declaration.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OPERATOR_KEYWORD)) return@count null
            val owner = declaration.containingClassOrObject ?: return@count null
            if (owner.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.EXTERNAL_KEYWORD) ||
                declaration.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.EXTERNAL_KEYWORD)
            ) {
                return@count null
            }
            if (declaration.nativeName() != null || owner.nativeName() != null) return@count null
            calleeOf(descriptor, access)
        }

    /**
     * What [cls]'s `toString()` answers when no class in its hierarchy overrides `Any`'s: its JVM name (`pkg.Outer$Inner`),
     * which is the JVM's answer before the `@` and the identity hash. Null when a `toString` in the hierarchy says
     * otherwise (a declared one, a data class's, an enum's, an exception's), for a local or anonymous class, or when
     * analysis cannot answer.
     */
    fun defaultToStringName(cls: KtClassOrObject): String? =
        KtoxTiming.count("KtoxAnalysis.defaultToStringName") {
            val context = contextOf(cls) ?: return@count null
            val descriptor = context[BindingContext.CLASS, cls] ?: return@count null
            val toString =
                descriptor.unsubstitutedMemberScope
                    .getContributedFunctions(
                        org.jetbrains.kotlin.name.Name.identifier("toString"),
                        org.jetbrains.kotlin.incremental.components.NoLookupLocation.FROM_BACKEND,
                    ).firstOrNull { it.valueParameters.isEmpty() && it.extensionReceiverParameter == null }
                    ?: return@count null
            fun declaredOnlyByAny(function: org.jetbrains.kotlin.descriptors.FunctionDescriptor): Boolean =
                if (function.kind == org.jetbrains.kotlin.descriptors.CallableMemberDescriptor.Kind.FAKE_OVERRIDE) {
                    function.overriddenDescriptors.all {
                        it.modality == org.jetbrains.kotlin.descriptors.Modality.ABSTRACT || declaredOnlyByAny(it)
                    }
                } else {
                    (function.containingDeclaration as? ClassDescriptor)?.fqNameSafe?.asString() == "kotlin.Any"
                }
            if (!declaredOnlyByAny(toString)) return@count null
            // A class extending one the HOST provides (an engine or panorama class ktox does not emit) keeps the host
            // object's own string form: a default here would hide it. A ktox LIBRARY's class, from a jar, is ktox's own.
            val superclasses =
                generateSequence(descriptor.getSuperClassNotAny()) { it.getSuperClassNotAny() }
            if (superclasses.any { sourceOf(it) == null && !isEmittedByKtox(it, cls.project) }) return@count null
            val classes = generateSequence(descriptor as org.jetbrains.kotlin.descriptors.DeclarationDescriptor) { it.containingDeclaration }
            val chain = classes.takeWhile { it is ClassDescriptor }.toList().reversed()
            val pkg = classes.firstOrNull { it !is ClassDescriptor } as? org.jetbrains.kotlin.descriptors.PackageFragmentDescriptor
                ?: return@count null
            val prefix = pkg.fqName.asString().let { if (it.isEmpty()) "" else "$it." }
            prefix + chain.joinToString("${'$'}") { it.name.asString() }
        }

    /** Whether the frontend holds [function] for an operator: declared `operator`, or overriding one. Null when unanalyzed. */
    fun isOperatorFunction(function: org.jetbrains.kotlin.psi.KtNamedFunction): Boolean? =
        KtoxTiming.count("KtoxAnalysis.isOperatorFunction") {
            val context = contextOf(function) ?: return@count null
            (context[BindingContext.FUNCTION, function] ?: return@count null).isOperator
        }

    fun resolvedInfixCallee(binary: org.jetbrains.kotlin.psi.KtBinaryExpression): ResolvedCallee? =
        KtoxTiming.count("KtoxAnalysis.resolvedInfixCallee") {
            val context = contextOf(binary) ?: return@count null
            calleeOf(
                binary.operationReference.resolvedCallMemo(context)?.resultingDescriptor ?: return@count null,
                binary,
            )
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
     * The SOURCE declaration the simple name [ref] resolves to, as the frontend bound it — a local, a parameter, a
     * property (for one declared in a primary constructor, that constructor's `val`/`var` parameter) — or null when it
     * resolves to nothing in source, was never analyzed, or without analysis.
     */
    fun declarationOfReference(ref: org.jetbrains.kotlin.psi.KtSimpleNameExpression): org.jetbrains.kotlin.com.intellij.psi.PsiElement? =
        KtoxTiming.count("KtoxAnalysis.declarationOfReference") {
            val context = contextOf(ref) ?: return@count null
            val descriptor = context[BindingContext.REFERENCE_TARGET, ref] ?: return@count null
            org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(descriptor)
        }

    /**
     * The fully qualified name of the TOP-LEVEL declaration a CLASSPATH reference reaches - the function itself, or the
     * class a member or a nested declaration belongs to - by the reference the frontend bound, or the call it resolved
     * an operator to. Null for a reference to a source declaration, to nothing, or without analysis.
     */
    fun classpathTopLevelTargetFqn(ref: org.jetbrains.kotlin.psi.KtSimpleNameExpression): String? =
        KtoxTiming.count("KtoxAnalysis.classpathTopLevelTargetFqn") {
            val context = contextOf(ref) ?: return@count null
            val target =
                context[BindingContext.REFERENCE_TARGET, ref]
                    ?: ref.resolvedCallMemo(context)?.resultingDescriptor
                    ?: return@count null
            if (sourceOf(target) != null) return@count null
            topLevelDeclarationOf(target.original)?.fqNameSafe?.asString()?.takeIf { it.isNotEmpty() }
        }

    /**
     * The qualified name of the CLASS or OBJECT the frontend bound [ref] to (`Registry` in `Registry.get(k)`, an enum's or
     * a companion's own name), or null for a reference to anything else, or without analysis. Such a reference has no
     * TYPE to answer: the resolver's by-name walk reached the class last, after every local, property and supertype
     * question, three hundred thousand times a module.
     */
    fun classifierFqnOfReference(ref: org.jetbrains.kotlin.psi.KtSimpleNameExpression): String? =
        KtoxTiming.count("KtoxAnalysis.classifierFqnOfReference") {
            val context = contextOf(ref) ?: return@count null
            val target = context[BindingContext.REFERENCE_TARGET, ref] as? ClassDescriptor ?: return@count null
            target.fqNameSafe.asString().takeIf { it.isNotEmpty() }
        }

    /**
     * Whether the frontend bound [ref] to a LOCAL declaration: true for a local variable, a destructuring entry, a loop
     * variable or a parameter (a lambda's, a function's, a secondary constructor's, a catch's, a setter's); false for a
     * member, a top-level declaration, a class, a type parameter or a package; null where the binding tells nothing the
     * scope walk does not decide - a primary constructor's parameter, which an initializer reads as the parameter and a
     * member as the property - or without analysis.
     */
    fun bindsToLocalDeclaration(ref: org.jetbrains.kotlin.psi.KtSimpleNameExpression): Boolean? =
        KtoxTiming.count("KtoxAnalysis.bindsToLocalDeclaration") {
            val context = contextOf(ref) ?: return@count null
            when (val target = context[BindingContext.REFERENCE_TARGET, ref] ?: return@count null) {
                is org.jetbrains.kotlin.descriptors.impl.LocalVariableDescriptor -> true
                is org.jetbrains.kotlin.descriptors.ValueParameterDescriptor ->
                    if ((target.containingDeclaration as? org.jetbrains.kotlin.descriptors.ConstructorDescriptor)?.isPrimary == true) null else true
                is org.jetbrains.kotlin.descriptors.PropertyDescriptor ->
                    if (org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(target) is org.jetbrains.kotlin.psi.KtParameter) null else false
                is org.jetbrains.kotlin.descriptors.FunctionDescriptor,
                is ClassDescriptor,
                is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor,
                is org.jetbrains.kotlin.descriptors.PackageViewDescriptor,
                -> false
                else -> null
            }
        }

    /** The lateinit property [ref] names, or null when it names none (or analysis is unavailable). */
    fun lateinitPropertyOf(ref: org.jetbrains.kotlin.psi.KtSimpleNameExpression): org.jetbrains.kotlin.psi.KtProperty? =
        KtoxTiming.count("KtoxAnalysis.lateinitPropertyOf") {
            val context = contextOf(ref) ?: return@count null
            val descriptor = context[BindingContext.REFERENCE_TARGET, ref] as? org.jetbrains.kotlin.descriptors.PropertyDescriptor ?: return@count null
            if (!descriptor.isLateInit) return@count null
            org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(descriptor) as? org.jetbrains.kotlin.psi.KtProperty
        }

    /** The Kotlin name of the lateinit property [ref] refers to, wherever it is declared; null for anything else. */
    fun lateinitPropertyNameOf(ref: org.jetbrains.kotlin.psi.KtSimpleNameExpression): String? =
        KtoxTiming.count("KtoxAnalysis.lateinitPropertyNameOf") {
            val context = contextOf(ref) ?: return@count null
            val descriptor = context[BindingContext.REFERENCE_TARGET, ref] as? org.jetbrains.kotlin.descriptors.PropertyDescriptor ?: return@count null
            if (!descriptor.isLateInit) return@count null
            descriptor.name.asString()
        }

    /**
     * The ENUM whose companion declares the callable [ref] is bound to (`Color.byHex`, `Color.DEFAULT`, a bare `MAX`
     * inside the companion), or null.
     */
    fun enumCompanionMemberOwnerOf(ref: org.jetbrains.kotlin.psi.KtSimpleNameExpression): String? =
        KtoxTiming.count("KtoxAnalysis.enumCompanionMemberOwnerOf") {
            val context = contextOf(ref) ?: return@count null
            val descriptor =
                context[BindingContext.REFERENCE_TARGET, ref] as? org.jetbrains.kotlin.descriptors.CallableMemberDescriptor
                    ?: return@count null
            val companion = descriptor.containingDeclaration as? ClassDescriptor ?: return@count null
            if (!companion.isCompanionObject) return@count null
            val owner = companion.containingDeclaration as? ClassDescriptor ?: return@count null
            if (owner.kind != org.jetbrains.kotlin.descriptors.ClassKind.ENUM_CLASS) return@count null
            owner.name.asString()
        }

    /** The function the PROGRAM declares that [binary]'s operator is bound to, or null. */
    fun programOperatorDeclarationOf(binary: org.jetbrains.kotlin.psi.KtBinaryExpression): org.jetbrains.kotlin.psi.KtNamedFunction? =
        KtoxTiming.count("KtoxAnalysis.programOperatorDeclarationOf") {
            val context = contextOf(binary) ?: return@count null
            val descriptor = binary.operationReference.resolvedCallMemo(context)?.resultingDescriptor ?: return@count null
            sourceOf(descriptor) as? org.jetbrains.kotlin.psi.KtNamedFunction
        }

    /** The function the PROGRAM declares that [unary]'s operator is bound to, or null. */
    fun programUnaryDeclarationOf(unary: org.jetbrains.kotlin.psi.KtUnaryExpression): org.jetbrains.kotlin.psi.KtNamedFunction? =
        KtoxTiming.count("KtoxAnalysis.programUnaryDeclarationOf") {
            val context = contextOf(unary) ?: return@count null
            val descriptor = unary.operationReference.resolvedCallMemo(context)?.resultingDescriptor ?: return@count null
            sourceOf(descriptor) as? org.jetbrains.kotlin.psi.KtNamedFunction
        }

    /**
     * Whether the frontend says [expression]'s VALUE is used — the last statement of a lambda that answers something,
     * an if-branch whose `if` is a value — as opposed to a statement whose value is thrown away. Null for a node it
     * never analyzed, or without analysis.
     */
    fun isUsedAsExpression(expression: KtExpression): Boolean? =
        KtoxTiming.count("KtoxAnalysis.isUsedAsExpression") {
            val context = contextOf(expression) ?: return@count null
            context[BindingContext.USED_AS_EXPRESSION, expression]
        }

    /**
     * How many value parameters the frontend gave a LAMBDA literal, counting Kotlin's implicit `it` — so a lambda that
     * declares none takes 1 where it is passed as `(T) -> R` and 0 where it is passed as `() -> R`, whatever its body
     * says. A receiver is not a value parameter. Null for a literal it never analyzed, or without analysis.
     */
    fun lambdaParameterCount(lambda: org.jetbrains.kotlin.psi.KtLambdaExpression): Int? =
        KtoxTiming.count("KtoxAnalysis.lambdaParameterCount") {
            val context = contextOf(lambda) ?: return@count null
            context[BindingContext.FUNCTION, lambda.functionLiteral]?.valueParameters?.size
        }

    /**
     * Whether [reference] names the implicit parameter of [lambda] itself: false where the frontend bound it to
     * anything else (a local, a parameter of a lambda around it), null where it bound it to nothing.
     */
    fun isImplicitParameterOf(
        reference: org.jetbrains.kotlin.psi.KtNameReferenceExpression,
        lambda: org.jetbrains.kotlin.psi.KtLambdaExpression,
    ): Boolean? =
        KtoxTiming.count("KtoxAnalysis.isImplicitParameterOf") {
            val context = contextOf(reference) ?: return@count null
            val target = context[BindingContext.REFERENCE_TARGET, reference] ?: return@count null
            val own = context[BindingContext.FUNCTION, lambda.functionLiteral] ?: return@count null
            target is org.jetbrains.kotlin.descriptors.ValueParameterDescriptor && target.containingDeclaration == own
        }

    /**
     * Whether the frontend typed [function] — a lambda literal, or a named or anonymous function — as
     * returning `Unit`; null for a node it never analyzed (a lowering-synthesized one) or without analysis.
     */
    fun returnsUnit(function: org.jetbrains.kotlin.psi.KtFunction): Boolean? =
        KtoxTiming.count("KtoxAnalysis.returnsUnit") {
            val context = contextOf(function) ?: return@count null
            val descriptor = context[BindingContext.FUNCTION, function] ?: return@count null
            descriptor.returnType?.let { KotlinBuiltIns.isUnit(it) }
        }

    /**
     * The type [function] — a function, a property accessor or a lambda literal — answers, as the
     * simple-named source text a declaration spells it with; null when it answers `Unit`, or for a node
     * the frontend never analyzed, or without analysis.
     */
    fun returnValueTypeText(function: org.jetbrains.kotlin.psi.KtDeclarationWithBody): String? =
        KtoxTiming.count("KtoxAnalysis.returnValueTypeText") {
            val context = contextOf(function) ?: return@count null
            val descriptor =
                context[BindingContext.FUNCTION, function]
                    ?: context[BindingContext.DECLARATION_TO_DESCRIPTOR, function] as? FunctionDescriptor
                    ?: return@count null
            val type = descriptor.returnType ?: return@count null
            if (KotlinBuiltIns.isUnit(type)) null else renderType(type)
        }

    /**
     * The type the frontend gave [expression], as the simple-named source text a declaration spells it
     * with; null for `Unit` or `Nothing`, for a node it never analyzed, or without analysis.
     */
    /**
     * The return type of [fn] as the frontend has it - declared or inferred - in type-reference shape (simple
     * names); null for Unit, Nothing, or no analysis.
     */
    fun functionReturnTypeText(fn: org.jetbrains.kotlin.psi.KtNamedFunction): String? =
        KtoxTiming.count("KtoxAnalysis.functionReturnTypeText") {
            val context = contextOf(fn) ?: return@count null
            // A function the frontend never saw (one a lowering wrote) has no descriptor; the lookup throws for it.
            val descriptor =
                try {
                    context[BindingContext.FUNCTION, fn]
                } catch (e: org.jetbrains.kotlin.resolve.lazy.NoDescriptorForDeclarationException) {
                    null
                } ?: return@count null
            val type = descriptor.returnType ?: return@count null
            if (KotlinBuiltIns.isUnit(type) || KotlinBuiltIns.isNothing(type)) null else renderType(type)
        }

    /**
     * What a collection operator [answer] is, in type-reference shape, where Kotlin WIDENED its element type past the
     * [left] operand's: `listOf(setOf(1)) + setOf(3)` binds `plus(elements)` with T = Any, so the set's elements join
     * the sets in a List<Any>. Null where the answer holds the left operand's own elements.
     */
    fun widenedOperatorType(
        answer: KtExpression,
        left: KtExpression,
    ): String? {
        val answered = expressionTypeText(answer) ?: return null
        val own = expressionTypeText(left) ?: return null
        fun elementOf(type: String) = type.removeSuffix("?").substringAfter('<', "").substringBeforeLast('>', "")
        return answered.takeIf { elementOf(it).isNotEmpty() && elementOf(own).isNotEmpty() && elementOf(it) != elementOf(own) }
    }

    fun expressionTypeText(expression: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.expressionTypeText") {
            // A lowering that WROTE this expression stamped the type it answers ([SYNTHESIZED_TYPE]); the frontend
            // never saw the node, and an emitter that must name the type (C++ pins a lambda's return type) has
            // nothing else to go on. The stamp holds an FQN; this answers in type-reference shape, as it always has.
            expression.getUserData(SYNTHESIZED_TYPE)?.let { stamped ->
                // A qualified expression a lowering wrote around a MOVED call (`this.copyOf(n)` for a bare call in an
                // extension body) is typed by the frontend through its selector, arguments and all (`Array<T?>`); the
                // stamp names the classifier alone, which a target that builds the type cannot use.
                (expression as? org.jetbrains.kotlin.psi.KtQualifiedExpression)?.selectorExpression?.let { selector ->
                    contextOf(selector)?.getType(selector)?.let { type ->
                        return@count if (KotlinBuiltIns.isUnit(type) || KotlinBuiltIns.isNothing(type)) null else renderType(type)
                    }
                }
                val nullable = if (stamped.endsWith("?")) "?" else ""
                val fqn = stamped.removeSuffix("?")
                if (fqn == "kotlin.Unit" || fqn == "kotlin.Nothing") return@count null
                return@count fqn.substringAfterLast('.') + nullable
            }
            val context = contextOf(expression) ?: return@count null
            val inferred = context.getType(expression) ?: return@count null
            // A type Kotlin cannot DENOTE (`listOf(Square(..), Tri(..))` is a list of `Shape & Colored`) is spelled as
            // the type the expression is expected to have, where it has one that is denotable.
            val type =
                if (containsIntersection(inferred)) {
                    context[BindingContext.EXPECTED_EXPRESSION_TYPE, expression]
                        ?.takeUnless { org.jetbrains.kotlin.types.TypeUtils.noExpectedType(it) || containsIntersection(it) }
                        ?: inferred
                } else {
                    inferred
                }
            if (KotlinBuiltIns.isUnit(type) || KotlinBuiltIns.isNothing(type)) null else renderType(type)
        }

    /** Whether the frontend typed [expression] `Nothing`: it never completes. False without analysis. */
    fun isNothing(expression: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isNothing") {
            val type = contextOf(expression)?.getType(expression) ?: return@count false
            KotlinBuiltIns.isNothing(type)
        }

    /**
     * The String the frontend evaluated [expression] to as a compile-time constant (a `const val`, or a template of
     * constants, which is what an annotation argument may be), or null when it is no constant String, was never
     * analyzed, or analysis is unavailable.
     */
    fun constantStringOf(expression: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.constantStringOf") {
            val context = contextOf(expression) ?: return@count null
            context[BindingContext.COMPILE_TIME_VALUE, expression]
                ?.getValue(org.jetbrains.kotlin.types.TypeUtils.NO_EXPECTED_TYPE) as? String
        }

    /**
     * What the labelled jump [jump] (`return@label`, `break@label`, `continue@label`) leaves, as the
     * frontend resolved its label: a lambda, a function or a loop. Null for an unlabelled jump, a node it
     * never analyzed, or without analysis.
     */
    fun labelTargetOf(jump: org.jetbrains.kotlin.psi.KtExpressionWithLabel): org.jetbrains.kotlin.com.intellij.psi.PsiElement? =
        KtoxTiming.count("KtoxAnalysis.labelTargetOf") {
            val label = jump.getTargetLabel() ?: return@count null
            val context = contextOf(label) ?: return@count null
            context[BindingContext.LABEL_TARGET, label]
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
            val resolved = call.resolvedCallMemo(context) ?: return@count false
            if (!isFunctionTypeInvoke(resolved.resultingDescriptor)) return@count false
            val receiver = resolved.extensionReceiver ?: return@count false
            // The qualifier spelled, or Kotlin's implicit one: `fn()` inside `fun Ctx.dsl(fn: Ctx.()
            // -> R)` passes the extension's own receiver, which the lowering then spells `this.`.
            (call.parent as? org.jetbrains.kotlin.psi.KtQualifiedExpression)?.selectorExpression === call ||
                receiver is org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver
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
                call.resolvedCallMemo(context)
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
    fun leadingVarargArguments(call: KtCallExpression): LeadingVararg? =
        KtoxTiming.count("KtoxAnalysis.leadingVarargArguments") {
            val context = contextOf(call) ?: return@count null
            val resolved = call.resolvedCallMemo(context) ?: return@count null
            // A STDLIB callee is not the function that gets called (`split(vararg delimiters, ..)`
            // lowers to the runtime's own helper, which takes them positionally).
            if (isStandardLibrary(resolved.resultingDescriptor, call.project)) return@count null
            val params = resolved.resultingDescriptor.valueParameters
            val vararg = params.firstOrNull { it.varargElementType != null } ?: return@count null
            if (vararg.index == params.size - 1) return@count null
            val supplied = resolved.valueArguments[vararg] ?: return@count null
            LeadingVararg(vararg.name.asString(), supplied.arguments, fqnOf(vararg.type))
        }

    /**
     * A vararg parameter that is not the last, and what the call supplied it ([leadingVarargArguments]): the
     * parameter's name, its arguments in source order, and the FQN of the array the parameter is (`kotlin.IntArray`
     * for `vararg xs: Int`, `kotlin.Array` for a reference element), which is the type of the array they are packed
     * into.
     */
    data class LeadingVararg(
        val name: String,
        val supplied: List<org.jetbrains.kotlin.psi.ValueArgument>,
        val arrayType: String?,
    )

    /** kotlin.Comparator, and the Java interface it aliases on the JVM. */
    val COMPARATOR_FQNS: Set<String> = setOf("kotlin.Comparator", "java.util.Comparator")

    /**
     * The conversion of a function value to Kotlin's Comparator: the runtime's comparator VALUE (which carries thenBy
     * and reversed), `compare` its one method. Not a `fun interface` of the program's - kotlin.Comparator is Java's on
     * the JVM - so [samArgumentsOf] answers this record for it.
     */
    val COMPARATOR_CONVERSION: SamConversion =
        SamConversion("kotlin.Comparator", "Comparator", "compare", 2, -1, listOf("Comparator"), null, false)

    /**
     * The SAM conversions and native handoffs among the arguments of [call] — a call, a constructor call or a SAM
     * constructor (`Command { … }`) — or of a named infix [call] (a binary expression), as the frontend bound them.
     *
     * An argument is CONVERTED ([SamConversion]) when its parameter is a `fun interface` and the argument is a
     * function value — a lambda, an anonymous function, a callable reference or a function-typed value; a SAM
     * constructor converts its one argument. An argument of a `fun interface` parameter of a NATIVE callee — one ktox
     * emits no definition for ([namesItself]), outside the standard library — is HANDED OFF ([SamHandoff]), converted
     * or not. Null without analysis.
     */
    fun samArgumentsOf(call: KtElement): SamArguments? =
        KtoxTiming.count("KtoxAnalysis.samArgumentsOf") {
            val context = contextOf(call as? KtExpression ?: return@count null) ?: return@count null
            val resolvedElement =
                (call as? org.jetbrains.kotlin.psi.KtBinaryExpression)?.operationReference ?: call
            val resolved = resolvedElement.resolvedCallMemo(context) ?: return@count null
            val descriptor = resolved.resultingDescriptor
            val conversions = LinkedHashMap<KtExpression, SamConversion>()
            val handoffs = LinkedHashMap<KtExpression, SamHandoff>()
            // `Comparator { a, b -> }`: kotlin.Comparator is a typealias of Java's on the JVM, and its SAM constructor
            // resolves to a plain synthetic function named Comparator answering java.util.Comparator - not a
            // SamConstructorDescriptor. The one argument converts to the runtime's comparator value. First: written
            // with its type argument (`Comparator<Emp> { .. }`) it is a substituted copy whose ORIGINAL is one, and the
            // generic fun interface rule below took it for a program interface.
            if (descriptor.name.asString() == "Comparator" &&
                descriptor.returnType?.let { fqnOf(it) }?.removeSuffix("?") in COMPARATOR_FQNS
            ) {
                val argument = (call as? KtCallExpression)?.valueArguments?.singleOrNull()?.getArgumentExpression()
                // With the type it compares (`Comparator<String>`'s String, or the one Kotlin inferred): a target whose
                // function deduces its parameters from each call (C++) takes them as that type.
                val compared = descriptor.returnType?.arguments.orEmpty().map { if (it.isStarProjection) "Any?" else renderType(it.type) }
                if (argument != null) conversions[argument] = COMPARATOR_CONVERSION.copy(typeArguments = compared)
                return@count SamArguments(conversions, handoffs, constructorCall = conversions.isNotEmpty())
            }
            // A GENERIC fun interface's constructor (`Check<Int> { .. }`) resolves to a SUBSTITUTED copy, which is no
            // SamConstructorDescriptor: its original is. It left the lambda bare, and `isEven.test(it)` called a method a
            // function has not got.
            if (descriptor is org.jetbrains.kotlin.resolve.sam.SamConstructorDescriptor ||
                descriptor.original is org.jetbrains.kotlin.resolve.sam.SamConstructorDescriptor
            ) {
                val returnType = descriptor.returnType
                val funInterface = returnType?.let { funInterfaceOf(it) }
                val argument =
                    (call as? KtCallExpression)?.valueArguments?.singleOrNull()?.getArgumentExpression()
                if (funInterface != null && argument != null) {
                    conversions[argument] = samConversionOf(funInterface, call.project, argument, returnType)
                }
                return@count SamArguments(conversions, handoffs, constructorCall = conversions.isNotEmpty())
            }
            val native =
                descriptor is CallableMemberDescriptor &&
                    !isStandardLibrary(descriptor, call.project) &&
                    !namesItself(descriptor.original as CallableMemberDescriptor, call.project)
            for ((parameter, argument) in resolved.valueArguments) {
                val funInterface = funInterfaceOf(parameter.varargElementType ?: parameter.type) ?: continue
                for (valueArgument in argument.arguments) {
                    // A spread array holds values that are already the interface's.
                    if (valueArgument.getSpreadElement() != null) continue
                    val expression = valueArgument.getArgumentExpression() ?: continue
                    if (isFunctionValue(expression, context)) {
                        conversions[expression] = samConversionOf(funInterface, call.project, expression, parameter.varargElementType ?: parameter.type)
                    }
                    if (native) handoffs[expression] = SamHandoff(samMethodNameOf(funInterface, call.project))
                }
            }
            SamArguments(conversions, handoffs)
        }

    /**
     * Whether [call] calls a NATIVE function — one ktox emits no definition for ([namesItself]), outside the standard
     * library — so its value is the host's, and a host may answer more than one value where Kotlin's call has one.
     * False for a call through a function value and for a constructor, and without analysis.
     */
    fun callsNative(call: KtCallExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.callsNative") {
            val context = contextOf(call) ?: return@count false
            val resolved = call.resolvedCallMemo(context) ?: return@count false
            if (resolved is org.jetbrains.kotlin.resolve.calls.model.VariableAsFunctionResolvedCall) return@count false
            val descriptor = resolved.resultingDescriptor
            // The verdict is the declaration's, asked once per declaration: a module's thirty thousand native calls
            // reach a few hundred of them.
            callsNativeByDeclaration.getOrPut(descriptor.original) {
                descriptor is CallableMemberDescriptor &&
                    descriptor !is org.jetbrains.kotlin.descriptors.ConstructorDescriptor &&
                    !isStandardLibrary(descriptor, call.project) &&
                    !namesItself(descriptor.original as CallableMemberDescriptor, call.project)
            }
        }

    private val callsNativeByDeclaration: MutableMap<CallableDescriptor, Boolean> =
        KtoxRunState.programMemo()

    /** The `fun interface` [type] names, or null for any other type. */
    private fun funInterfaceOf(type: KotlinType): ClassDescriptor? =
        (type.constructor.declarationDescriptor as? ClassDescriptor)?.takeIf { it.isFun }

    /** Whether [expression] is a function VALUE — what a SAM conversion converts — rather than an object. */
    private fun isFunctionValue(
        expression: KtExpression,
        context: BindingContext,
    ): Boolean {
        val unlabelled = org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(expression)
        if (unlabelled is org.jetbrains.kotlin.psi.KtLambdaExpression ||
            unlabelled is org.jetbrains.kotlin.psi.KtNamedFunction ||
            unlabelled is org.jetbrains.kotlin.psi.KtCallableReferenceExpression
        ) {
            return true
        }
        val type = context.getType(expression) ?: return false
        return type.isBuiltinFunctionalTypeOrSubtype && funInterfaceOf(type) == null
    }

    private fun samMethodOf(funInterface: ClassDescriptor): FunctionDescriptor =
        org.jetbrains.kotlin.resolve.sam.getSingleAbstractMethodOrNull(funInterface)
            ?: error("fun interface ${funInterface.fqNameSafe} has no single abstract method")

    private fun samMethodNameOf(
        funInterface: ClassDescriptor,
        project: Project,
    ): String {
        val method = samMethodOf(funInterface)
        return memberEmissionOf(method, project)?.name ?: nativeNameOf(method) ?: method.name.asString()
    }

    private fun samConversionOf(
        funInterface: ClassDescriptor,
        project: Project,
        at: KtExpression,
        type: KotlinType? = null,
    ): SamConversion {
        val method = samMethodOf(funInterface)
        // A vararg that is not the method's last parameter is packed into one array by every call of the method
        // (KtoxLoweringPass.packLeadingVararg), which is what the function takes it as: nothing is listed, and the
        // conversion has no vararg to gather.
        val varargIndex =
            method.valueParameters.indexOfFirst { it.varargElementType != null }.takeIf { it == method.valueParameters.lastIndex } ?: -1
        val interfaces = LinkedHashSet<String>()
        val seen = HashSet<ClassDescriptor>()

        fun visit(owner: ClassDescriptor) {
            if (!seen.add(owner) || owner.kind != ClassKind.INTERFACE || isRuntimeOwned(owner, project)) return
            if (sourceOf(owner) != null || isEmittedByKtox(owner, project)) interfaces.add(nativeNameOf(owner) ?: owner.name.asString())
            for (supertype in owner.typeConstructor.supertypes) {
                (supertype.constructor.declarationDescriptor as? ClassDescriptor)?.let { visit(it) }
            }
        }
        visit(funInterface)
        val declaration =
            org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(funInterface)
                as? org.jetbrains.kotlin.psi.KtClass
        val defaultMembers =
            funInterface.unsubstitutedMemberScope
                .getContributedDescriptors(org.jetbrains.kotlin.resolve.scopes.DescriptorKindFilter.CALLABLES)
                .filterIsInstance<CallableMemberDescriptor>()
                .any { it.modality != org.jetbrains.kotlin.descriptors.Modality.ABSTRACT && !overridesAnyMember(it) }
        if (defaultMembers && declaration == null) {
            throw KtoxUnsupportedException.forSamConversion(
                at,
                "${funInterface.fqNameSafe} has members with a body, and a classpath interface's bodies are not " +
                    "here for the object to have",
            )
        }
        return SamConversion(
            interfaceFqn = funInterface.fqNameSafe.asString(),
            interfaceName = nativeNameOf(funInterface) ?: funInterface.name.asString(),
            method = samMethodNameOf(funInterface, project),
            parameterCount = method.valueParameters.size,
            varargIndex = varargIndex,
            interfaces = interfaces.toList(),
            declaration = declaration,
            typeArguments = type?.arguments.orEmpty().map { if (it.isStarProjection) "Any?" else renderType(it.type) },
            defaultMembers = defaultMembers,
        )
    }

    /**
     * A STDLIB callee is not the function that gets called. `s.startsWith(p)` is emitted as the
     * ktox runtime's own `ktox_startsWith(s, p)`, which has its own arity and its own parameter
     * names — so Kotlin's (`ignoreCase = false` and all) would pad an argument the target never
     * had. Overload ambiguity is a USER-code problem; leave the mappings alone.
     */
    private fun calleeOf(
        callee: CallableDescriptor,
        at: org.jetbrains.kotlin.psi.KtElement,
        implicitReceiverClass: KtClassOrObject? = null,
    ): ResolvedCallee? {
        val project = at.project
        // Once per descriptor and implicit receiver class: a resolved callee is ten facts read off the declaration,
        // and a module's calls reach the same few thousand declarations (pocket2: 17.5k asks a module). The memo is
        // the asking FILE's (its user data), not this object's or the project's: a resolved callee holds PSI, which
        // reaches the descriptor it is keyed by, so a weak-keyed map here never let go of a session, and the project
        // outlives every test of a suite that keeps one analysis environment (ktox.keepAnalysisEnvironment) - each
        // ran a module's suite out of heap. The file dies with its batch.
        val file = at.containingKtFile
        val memo =
            file.getUserData(RESOLVED_CALLEE_MEMO)
                ?: synchronized(file) {
                    file.getUserData(RESOLVED_CALLEE_MEMO)
                        ?: java.util.concurrent.ConcurrentHashMap<CallableDescriptor, java.util.concurrent.ConcurrentHashMap<Any, java.util.Optional<ResolvedCallee>>>()
                            .also { file.putUserData(RESOLVED_CALLEE_MEMO, it) }
                }
        val byReceiver = memo.getOrPut(callee) { java.util.concurrent.ConcurrentHashMap() }
        return byReceiver
            .getOrPut(implicitReceiverClass ?: NO_IMPLICIT_RECEIVER_CLASS) {
                KtoxTiming.count("KtoxAnalysis.calleeOf.miss") {
                    java.util.Optional.ofNullable(calleeOfUncached(callee, project, implicitReceiverClass))
                }
            }
            .orElse(null)
    }

    /** On the asking file: [calleeOf]'s answers by descriptor and implicit receiver class. */
    private val RESOLVED_CALLEE_MEMO: org.jetbrains.kotlin.com.intellij.openapi.util.Key<
        java.util.concurrent.ConcurrentHashMap<CallableDescriptor, java.util.concurrent.ConcurrentHashMap<Any, java.util.Optional<ResolvedCallee>>>,
    > =
        org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.analysis.resolvedCalleeMemo")

    private val NO_IMPLICIT_RECEIVER_CLASS = Any()

    private fun calleeOfUncached(
        callee: CallableDescriptor,
        project: Project,
        implicitReceiverClass: KtClassOrObject?,
    ): ResolvedCallee? {
        val descriptor = unwrapImportedFromObject(callee)
        if (isStandardLibrary(descriptor, project)) return null
        // A member extension is called as the member it is lowered to: its extension receiver is its first argument.
        val memberExtension = (descriptor as? FunctionDescriptor)?.let { memberExtensionNameOf(it, project) } != null
        val extensionReceiver = descriptor.extensionReceiverParameter.takeUnless { memberExtension }
        return ResolvedCallee(
            implicitReceiverClass = implicitReceiverClass,
            valueParameters =
                (if (memberExtension) listOf(ResolvedParamInfo(MEMBER_EXTENSION_RECEIVER, false)) else emptyList()) +
                    descriptor.valueParameters.map {
                        ResolvedParamInfo(
                            it.name.asString(),
                            generateSequence(it) { p -> p.overriddenDescriptors.firstOrNull() }
                                .any { p -> p.declaresDefaultValue() },
                            isVararg = it.varargElementType != null,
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
            memberEmission = (descriptor as? FunctionDescriptor)?.let { memberEmissionOf(it, project) },
            staticOwner = staticOwnerOf(descriptor, project),
            owner = ownerOf(descriptor),
            topLevelEmission = topLevelEmissionOf(descriptor, project),
            extensionEmission = extensionEmissionOf(descriptor, project),
            nativeName = nativeNameOf(descriptor),
            overridesAnyMember = (descriptor as? CallableMemberDescriptor)?.let { overridesAnyMember(it) } == true,
        )
    }

    /**
     * The free face a TOP-LEVEL EXTENSION function emits under, from its descriptor: the receiver
     * base its emitted name is prefixed with — the receiver classifier's simple name, a type
     * parameter through its bound, a typealias as it was written — and the overload suffix it
     * carries when another extension of the same name and receiver base shares its package. Null
     * for a member, a constructor, a local function, a literal-replaced function and a
     * non-extension.
     *
     * The suffix is the declaration side's rule ([KtoxResolution.extensionOverloadSuffix]) asked
     * of the package the descriptor is declared in — the closed world a classpath declaration
     * has. The declaration side counts its whole source set, so an overload set of one name and
     * receiver split across the packages of one library is named per package here.
     */
    private fun extensionEmissionOf(
        descriptor: CallableDescriptor,
        project: Project,
    ): ExtensionEmission? {
        if (descriptor !is FunctionDescriptor || descriptor is org.jetbrains.kotlin.descriptors.ConstructorDescriptor) return null
        val fragment = descriptor.containingDeclaration as? PackageFragmentDescriptor ?: return null
        // A CLASSPATH extension carries a ktox face only if a ktox library emitted one for it;
        // an extension a jar declares over a foreign object is the runtime's own function under
        // its own name, and the by-name maps route it.
        if (sourceOf(descriptor) == null && !isEmittedByKtox(descriptor, project)) return null
        // The DECLARATION's receiver: a call's descriptor is substituted (`T := Leaf` on a
        // `fun <T : Wide> T.bound()`), and the face was named from the type as declared.
        val receiver = descriptor.original.extensionReceiverParameter ?: return null
        if (isLiteralReplaced(descriptor)) return null
        val base = receiverBaseNameOf(receiver.type) ?: return null
        val peers =
            fragment
                .getMemberScope()
                .getContributedFunctions(descriptor.name, org.jetbrains.kotlin.incremental.components.NoLookupLocation.FROM_BACKEND)
                .filter { peer -> peer.extensionReceiverParameter?.type?.let { receiverBaseNameOf(it) } == base }
                .distinctBy { it.original }
        return ExtensionEmission(
            name = descriptor.name.asString(),
            receiverBase = base,
            receiverClassifier = receiverClassifierNameOf(receiver.type) ?: base,
            receiverPrefix = receiverPrefixOf(receiver.type, base),
            suffix = overloadSuffixAmong(descriptor.original, peers.map { it.original }),
        )
    }

    /**
     * The simple name of the CLASSIFIER an extension's receiver type expands to — a typealias
     * through its expansion, a type parameter through its upper bound — the base a language that
     * names its free faces after the resolved type (JS) prefixes with. Null for a receiver that
     * names no classifier.
     */
    private fun receiverClassifierNameOf(type: KotlinType): String? =
        when (val classifier = type.constructor.declarationDescriptor) {
            is ClassDescriptor -> classifier.name.takeUnless { it.isSpecial }?.asString()
            is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor ->
                classifier.upperBounds.firstOrNull()?.let { receiverClassifierNameOf(it) }
            else -> null
        }

    /**
     * The prefix the declaration side names a CLASS receiver's free face with
     * ([KtCallableDeclaration.extensionFreeReceiverPrefix]): the receiver class's own `@NativeName`
     * — a source class's or a compiled one's — else [base], the receiver as it was written. Null
     * for a receiver the LANGUAGE names itself, a built-in scalar or collection type, whose prefix
     * each emitter composes from [base] (lua's `string_`, JS's `String_N_ext_`).
     */
    private fun receiverPrefixOf(
        type: KotlinType,
        base: String,
    ): String? {
        if (base in KotlinMetadata.KOTLIN_BUILTIN_TYPES) return null
        val classifier =
            when (val declared = type.constructor.declarationDescriptor) {
                is ClassDescriptor -> declared
                is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor ->
                    declared.upperBounds.firstOrNull()?.constructor?.declarationDescriptor as? ClassDescriptor
                else -> null
            }
        return classifier?.let { nativeNameOf(it) } ?: base
    }

    /**
     * The simple name an extension's receiver TYPE is prefixed with — what the declaration reads
     * off its receiver type reference: a typealias as written, a type parameter through its
     * upper bound, else the classifier's own name. Null for a receiver that names no classifier.
     */
    private fun receiverBaseNameOf(type: KotlinType): String? {
        (type as? org.jetbrains.kotlin.types.AbbreviatedType)
            ?.abbreviation
            ?.constructor
            ?.declarationDescriptor
            ?.name
            ?.takeUnless { it.isSpecial }
            ?.let { return it.asString() }
        return when (val classifier = type.constructor.declarationDescriptor) {
            is ClassDescriptor -> classifier.name.takeUnless { it.isSpecial }?.asString()
            is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor ->
                classifier.upperBounds.firstOrNull()?.let { receiverBaseNameOf(it) }
            else -> null
        }
    }

    /** The kind of declaration [descriptor] is declared in — see [CalleeOwner]. */
    private fun ownerOf(descriptor: CallableDescriptor): CalleeOwner? =
        when (val container = descriptor.containingDeclaration) {
            is PackageFragmentDescriptor -> CalleeOwner.PACKAGE
            is ClassDescriptor -> if (container.kind == ClassKind.OBJECT) CalleeOwner.OBJECT else CalleeOwner.CLASS
            is CallableDescriptor -> CalleeOwner.LOCAL
            else -> null
        }

    /**
     * Whether [descriptor] is the STANDARD LIBRARY's: a built-in (declared by a `.kotlin_builtins`
     * package fragment — `kotlin.Any`, the collection interfaces, `kotlin.String`), or a
     * declaration compiled into the same archive the frontend loads the built-ins' own class files
     * from (`kotlin.random.Random`, `kotlin.text.Regex`, the `kotlin.text.substring` extensions).
     * The standard library is the library that implements the built-ins, and that is what tells
     * its compiled classes from any other Kotlin library on the classpath: a jar's classes carry
     * no module marker the frontend keeps, and a name prefix is a spelling, not a fact.
     *
     * A standard-library callable is not the function that gets called — the ktox runtime's own
     * helper is (`ktox_startsWith`, `ktox_removeKey`), with its own face and arity — so nothing
     * that names or shapes a call reads the frontend's answer for one.
     */
    /**
     * The name of the standard library's sequence function [call] is bound to, in a file of a target that takes the
     * runtime library ([KtoxKotlinRuntime.libraryRoots]), where every such call is the library's: an extension on a
     * `Sequence`, or a top-level function of `kotlin.sequences` other than the `sequence { }` and `iterator { }`
     * builders core lowers itself. Null for anything else, and for a file of a target that does not take the library.
     */
    fun unwrittenSequenceFunction(call: org.jetbrains.kotlin.psi.KtCallExpression): String? =
        KtoxTiming.count("KtoxAnalysis.unwrittenSequenceFunction") {
            if (!call.containingKtFile.takesRuntimeLibrary()) return@count null
            val context = contextOf(call) ?: return@count null
            val descriptor = call.resolvedCallMemo(context)?.resultingDescriptor as? FunctionDescriptor ?: return@count null
            if (!isStandardLibrary(descriptor, call.project)) return@count null
            val receiver = descriptor.extensionReceiverParameter?.type?.constructor?.declarationDescriptor as? ClassDescriptor
            val onSequence = receiver?.fqNameSafe == org.jetbrains.kotlin.name.FqName("kotlin.sequences.Sequence")
            val topLevel =
                descriptor.extensionReceiverParameter == null &&
                    (descriptor.containingDeclaration as? PackageFragmentDescriptor)?.fqName ==
                    org.jetbrains.kotlin.name.StandardClassIds.BASE_SEQUENCES_PACKAGE &&
                    descriptor.name.asString() !in SEQUENCE_BUILDERS
            if (onSequence || topLevel) descriptor.name.asString() else null
        }

    /**
     * The FQN of the standard library declaration [reference] is bound to, where it is one the runtime library declares
     * in its place ([KtoxKotlinRuntime.REDIRECTED]: the class, or a member of it or its companion) and [reference]'s file
     * takes the library. The parser binds what a program writes to the library's; what it still binds to the standard
     * library's (reached some other way) is a declaration no target has.
     */
    fun unredirectedStandardName(reference: org.jetbrains.kotlin.psi.KtNameReferenceExpression): String? =
        KtoxTiming.count("KtoxAnalysis.unredirectedStandardName") {
            if (!reference.containingKtFile.takesRuntimeLibrary()) return@count null
            val context = contextOf(reference) ?: return@count null
            val target = context[BindingContext.REFERENCE_TARGET, reference] ?: return@count null
            val fqn = org.jetbrains.kotlin.resolve.DescriptorUtils.getFqName(target).asString()
            val redirected =
                KtoxKotlinRuntime.REDIRECTED.any { (pkg, names) -> names.any { fqn == "$pkg.$it" || fqn.startsWith("$pkg.$it.") } }
            if (redirected) fqn else null
        }

    /** The builders of `kotlin.sequences`, which core lowers onto each target's own suspension. */
    private val SEQUENCE_BUILDERS = setOf("sequence", "iterator")

    private fun isStandardLibrary(
        descriptor: DeclarationDescriptor,
        project: Project,
    ): Boolean {
        if (KotlinBuiltIns.isBuiltIn(descriptor)) return true
        // Once per declaration (weakly; the value is a Boolean): the archive walk ran for every call of a standard-library
        // function, from three askers (the native verdict, the stdlib verdict, the sequence check).
        return standardLibraryByDeclaration.getOrPut(descriptor.original) {
            val archive = binaryArchiveOf(descriptor) ?: return@getOrPut false
            archive == standardLibraryArchiveOf(project, descriptor.module)
        }
    }

    private val standardLibraryByDeclaration: MutableMap<DeclarationDescriptor, Boolean> =
        KtoxRunState.programMemo()

    /**
     * A class ktox emits no definition for, whose members keep the runtime's names whatever their
     * overloads: a Java class (the JDK's `HashMap` behind the Kotlin alias, `StringBuilder`) and
     * the standard library's. Their calls are the language lowering's — `remove` is
     * `ktox_removeKey`, never `remove_K`.
     */
    /** Whether the frontend types [expr] as a FUNCTION (`(Int) -> Int`, a KFunction). */
    fun isFunctionTyped(expr: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isFunctionTyped") {
            typeOf(expr)?.isBuiltinFunctionalTypeOrSubtype == true
        }

    /** Whether the frontend types [expr] as a `Comparator`. */
    fun isComparatorTyped(expr: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isComparatorTyped") {
            val fqn = typeOf(expr)?.let { fqnOf(it) }?.removeSuffix("?")?.substringBefore('<') ?: return@count false
            fqn == "kotlin.Comparator" || fqn == "java.util.Comparator"
        }

    private fun isRuntimeOwned(
        owner: ClassDescriptor,
        project: Project,
    ): Boolean = owner is JavaClassDescriptor || isStandardLibrary(owner, project)

    /**
     * Whether [descriptor] is a MEMBER of one of the standard library's property-delegate
     * interfaces — `kotlin.properties.ReadOnlyProperty` and `ReadWriteProperty`, the classes the
     * `Delegates` factories build — told by the interfaces' own descriptors, resolved in the
     * declaring module, and the subclass relation. An extension `getValue` (`Lazy`'s) is not one,
     * whatever archive it comes from.
     */
    private fun isStandardPropertyDelegateMember(
        descriptor: CallableDescriptor,
        project: Project,
    ): Boolean {
        val owner = descriptor.containingDeclaration as? ClassDescriptor ?: return false
        if (!isStandardLibrary(owner, project)) return false
        return STANDARD_PROPERTY_DELEGATE_IDS.any { id ->
            val face = owner.module.findClassAcrossModuleDependencies(id) ?: return@any false
            org.jetbrains.kotlin.resolve.DescriptorUtils.isSubclass(owner, face)
        }
    }

    private val STANDARD_PROPERTY_DELEGATE_IDS =
        listOf("ReadOnlyProperty", "ReadWriteProperty").map {
            org.jetbrains.kotlin.name.ClassId(org.jetbrains.kotlin.name.FqName("kotlin.properties"), org.jetbrains.kotlin.name.Name.identifier(it))
        }

    /**
     * The path of the archive [descriptor] was deserialized from — a class's own binary, a
     * top-level declaration's or typealias's package part — or null for a source declaration, a
     * Java class (the Java class finder's, never the standard library's) and a class loaded from
     * a directory root.
     */
    private fun binaryArchiveOf(descriptor: DeclarationDescriptor): String? {
        var current: DeclarationDescriptor? = descriptor
        while (current != null && current !is PackageFragmentDescriptor) {
            if (current is ClassDescriptor) {
                val cls = current
                return classArchives.getOrPut(cls) { Optional.ofNullable(classArchiveOf(cls)) }.orElse(null)
            }
            val binary = (current as? DeserializedMemberDescriptor)?.let { (it.containerSource as? JvmPackagePartSource)?.knownJvmBinaryClass }
            (binary as? VirtualFileKotlinClass)?.file?.let { file ->
                return VfsUtilCore.getVirtualFileForJar(file)?.path
            }
            current = current.containingDeclaration
        }
        return null
    }

    /** [binaryArchiveOf] for a class: its own binary's archive, else - with no binary of its own - its container's. */
    private fun classArchiveOf(cls: ClassDescriptor): String? {
        val binary = (cls.source as? KotlinJvmBinarySourceElement)?.binaryClass
        (binary as? VirtualFileKotlinClass)?.file?.let { file ->
            return VfsUtilCore.getVirtualFileForJar(file)?.path
        }
        return cls.containingDeclaration.takeIf { it !is PackageFragmentDescriptor }?.let { binaryArchiveOf(it) }
    }

    /**
     * Each class's archive ([classArchiveOf]), asked once: a member's archive is its class's, and stamping a module's
     * members asked it of every inherited member of every class - pocket2's engine classes carry hundreds - building
     * the jar's path each time. Under the user's profile, where a consumer's mavenLocal is, that was 9 of the lua
     * module's 50 seconds.
     */
    private val classArchives: MutableMap<ClassDescriptor, Optional<String>> = KtoxRunState.programMemo()

    private val standardLibraryArchives: MutableMap<Project, Optional<String>> =
        KtoxRunState.programMemo()

    /**
     * The archive [project]'s analysis loads the built-ins' class files from — the compiled class
     * of the built-in `Unit`, asked of the same class finder that resolved every classpath
     * declaration. Null when the built-ins come from no archive at all.
     */
    private fun standardLibraryArchiveOf(
        project: Project,
        module: ModuleDescriptor,
    ): String? =
        standardLibraryArchives
            .getOrPut(project) {
                Optional.ofNullable(
                    module.builtIns.unit.classId
                        ?.let { VirtualFileFinder.SERVICE.getInstance(project, null).findVirtualFileWithHeader(it) }
                        ?.let { VfsUtilCore.getVirtualFileForJar(it) }
                        ?.path,
                )
            }.orElse(null)

    /**
     * A member imported by name from an object (`import Util.removeThing`) reaches the frontend
     * as a wrapper that presents it as a top-level function; the member it wraps is the
     * declaration the object's scope holds.
     */
    private fun unwrapImportedFromObject(
        descriptor: org.jetbrains.kotlin.descriptors.CallableDescriptor,
    ): org.jetbrains.kotlin.descriptors.CallableDescriptor =
        (descriptor as? org.jetbrains.kotlin.resolve.ImportedFromObjectCallableDescriptor<*>)?.callableFromObject
            ?: descriptor

    /**
     * Whether [owner] is the HOST's: declared extern (`external`, or a class-level `@NativeName` that suppresses its
     * definition), or a classpath class ktox did not emit (an engine's singleton a library models) - in a library or in
     * the program. Its members are the host's methods, called on the object.
     */
    private fun isHostOwner(
        owner: ClassDescriptor,
        project: Project,
    ): Boolean = owner.isExternal || isDefinitionSuppressedClass(owner) || (sourceOf(owner) == null && !isEmittedByKtox(owner, project))

    /**
     * The table a STATIC member's call is qualified onto: the class whose COMPANION declares
     * [descriptor], or the named OBJECT that declares it — null for an instance member, a
     * top-level function, or an anonymous object's member.
     */
    private fun staticOwnerOf(
        descriptor: CallableDescriptor,
        project: Project,
    ): StaticOwner? {
        val owner = descriptor.containingDeclaration as? ClassDescriptor ?: return null
        // An enum's synthesized statics (`values()`, `valueOf(name)`) dispatch on no instance:
        // they are the enum table's, from its own body and from a nested declaration alike.
        if (owner.kind == ClassKind.ENUM_CLASS && descriptor.dispatchReceiverParameter == null) {
            return StaticOwner(
                owner.name.asString(),
                isCompanion = false,
                instanceLike = false,
                declaration = sourceOf(owner) as? KtClassOrObject,
            )
        }
        if (owner.isCompanionObject) {
            val outer = owner.containingDeclaration as? ClassDescriptor ?: return null
            return StaticOwner(
                outer.name.asString(),
                isCompanion = true,
                instanceLike = false,
                declaration = sourceOf(outer) as? KtClassOrObject,
                hostMade = isHostOwner(outer, project),
            )
        }
        if (owner.kind != ClassKind.OBJECT || owner.name.isSpecial) return null
        // An object that extends something is an INSTANCE of it (#152): its members dispatch colon.
        val instanceLike = owner.typeConstructor.supertypes.any { !KotlinBuiltIns.isAnyOrNullableAny(it) }
        return StaticOwner(
            owner.name.asString(),
            isCompanion = false,
            instanceLike = instanceLike,
            declaration = sourceOf(owner) as? KtClassOrObject,
            hostMade = isHostOwner(owner, project),
        )
    }

    /**
     * The frontend's callee of a `::` REFERENCE — a bound `recv::member`, a bare `::member` — by
     * [resolvedCallee]'s rule, functions only: a property reference is an accessor, not a call.
     */
    fun resolvedReferenceCallee(e: org.jetbrains.kotlin.psi.KtCallableReferenceExpression): ResolvedCallee? =
        KtoxTiming.count("KtoxAnalysis.resolvedReferenceCallee") {
            val context = contextOf(e) ?: return@count null
            val descriptor =
                e.callableReference.resolvedCallMemo(context)?.resultingDescriptor
                    ?: context[BindingContext.REFERENCE_TARGET, e.callableReference]
                        as? org.jetbrains.kotlin.descriptors.FunctionDescriptor
                    ?: return@count null
            if (descriptor !is FunctionDescriptor) return@count null
            calleeOf(descriptor, e)
        }

    /**
     * Whether a bare `::name` the frontend bound to an EXTENSION takes, as that extension's
     * receiver, the `this` innermost at the reference — the enclosing class's own instance when it
     * is of the receiver type, or the receiver of the enclosing extension body or receiver lambda —
     * so that `this::name` spells the binding Kotlin made. Kotlin binds such a reference only
     * through a receiver in scope (`::f` to `Int.f` with no `Int` receiver is unresolved), and
     * the value is the BOUND function: the receiver is fixed, not a parameter.
     *
     * False for a binding through an OUTER receiver — an outer class's `this`, an enclosing
     * receiver block's — which `this` would not name. Null for a reference that is not a bare one
     * bound to an extension, or without analysis.
     */
    fun bareExtensionReferenceBindsInnermostThis(e: org.jetbrains.kotlin.psi.KtCallableReferenceExpression): Boolean? =
        KtoxTiming.count("KtoxAnalysis.bareExtensionReferenceBindsInnermostThis") {
            if (e.receiverExpression != null) return@count null
            val context = contextOf(e) ?: return@count null
            val resolved = e.callableReference.resolvedCallMemo(context) ?: return@count null
            if (resolved.resultingDescriptor.extensionReceiverParameter == null) return@count null
            val receiver =
                resolved.extensionReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver
                    ?: return@count null
            val bound =
                org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(receiver.declarationDescriptor)
                    ?: return@count false
            bound === innermostThisOwnerOf(e, context)
        }

    /**
     * The declaration whose receiver a `this` written at [e] names: the nearest enclosing lambda,
     * function or property WITH a receiver of its own, else the nearest enclosing class or object.
     */
    private fun innermostThisOwnerOf(
        e: KtElement,
        context: BindingContext,
    ): org.jetbrains.kotlin.com.intellij.psi.PsiElement? {
        var current: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = e.parent
        while (current != null) {
            when (current) {
                is org.jetbrains.kotlin.psi.KtFunctionLiteral ->
                    if (context[BindingContext.FUNCTION, current]?.extensionReceiverParameter != null) return current
                is org.jetbrains.kotlin.psi.KtNamedFunction -> if (current.receiverTypeReference != null) return current
                is org.jetbrains.kotlin.psi.KtProperty -> if (current.receiverTypeReference != null) return current
                is KtClassOrObject -> return current
            }
            current = current.parent
        }
        return null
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
                e.callableReference.resolvedCallMemo(context)?.resultingDescriptor
                    ?: context[BindingContext.REFERENCE_TARGET, e.callableReference]
                        as? org.jetbrains.kotlin.descriptors.CallableDescriptor
                    ?: return@count null
            // Same carve-out as [resolvedCallee]: a stdlib callable is not the function that gets
            // called — it is emitted as the ktox runtime's own helper, with its own face.
            if (isStandardLibrary(descriptor, e.project)) return@count null
            val receiverType = descriptor.extensionReceiverParameter?.type ?: return@count null
            fqnOf(receiverType)?.removeSuffix("?")
        }

    /**
     * The name(s) a class MEMBER function is emitted and called under, from the frontend's
     * descriptor alone — null for anything that is not a plain member (a top-level or local
     * function, a constructor, a member with a receiver of its own).
     *
     * ONE rule for every side: the declaration emitter, every call face (dotted, bare, named
     * infix, callable reference, the companion face), an interface default copied into an
     * implementor, and a consumer whose callee exists on the classpath only (a library module the
     * consumer compiles against, with no source declaration to hand back). A library and its
     * consumer agree because both read the same descriptor facts:
     *  - an OVERRIDE emits under its ROOTS' names — the declarations with no `override` of their
     *    own, reached through the overridden-descriptor chain. Which overloads a member has is a
     *    fact about the class that DECLARES it, so the base's call sites reach the override only
     *    there. Roots that emit under different names (`interface A { f(Int); f(String) }` beside
     *    `interface B { f(Int) }`) give the override ALIASES: the emitters define every name;
     *  - a ROOT's name is its `@NativeName`, else its Kotlin name, plus its parameter types
     *    ([parameterSuffixOf]) when another function of the same emitted base shares its SLOT
     *    SPACE — the declaring class's member scope, inherited members included, and its
     *    companion's (a companion's statics land on the class table beside the instance methods).
     *    Only a member whose name is its own is suffixed ([namesItself]): an `external` binding,
     *    a member of an extern (definition-suppressed) type, a literal-replaced function and a
     *    `@NativeName` member short of NORMAL keep the engine's name — and still occupy the slot
     *    they name;
     *  - [MemberEmission.overloaded] says whether the Kotlin name is shared in that slot space —
     *    the case where a by-name callee pick is wrong and the frontend's answer must route;
     *  - a member of a class ktox emits NO definition for — a Java class, the standard library's
     *    ([isRuntimeOwned]) — has no emission at all: its name is the runtime's, and the language
     *    lowering renders its calls (`HashMap.remove` is `ktox_removeKey`, whatever `remove`'s
     *    overloads), the way it did before any member carried a descriptor's name.
     */
    fun memberEmissionOf(
        callee: FunctionDescriptor,
        project: Project,
    ): MemberEmission? =
        KtoxTiming.count("KtoxAnalysis.memberEmissionOf") {
            // Once per declaration: the emission is the declaration's, and the lowering asks it for every call and
            // every reference of a member (pocket2: 76k asks). A member EXTENSION's name reads its receiver type as
            // substituted at the call, so it is kept per descriptor instance; every other member's answer is read
            // off its original, and a call's substituted copy shares it.
            val descriptor = unwrapImportedFromObject(callee) as? FunctionDescriptor ?: return@count null
            val key = if (descriptor.extensionReceiverParameter != null) descriptor else descriptor.original
            memberEmissionByDescriptor
                .getOrPut(key) { java.util.Optional.ofNullable(memberEmissionOfUncached(descriptor, project)) }
                .orElse(null)
        }

    private val memberEmissionByDescriptor: MutableMap<FunctionDescriptor, java.util.Optional<MemberEmission>> =
        KtoxRunState.programMemo()

    private fun memberEmissionOfUncached(
        callee: FunctionDescriptor,
        project: Project,
    ): MemberEmission? =
        KtoxTiming.count("KtoxAnalysis.memberEmissionOf.miss") {
            val descriptor = unwrapImportedFromObject(callee) as? FunctionDescriptor ?: return@count null
            if (descriptor is org.jetbrains.kotlin.descriptors.ConstructorDescriptor) return@count null
            if (descriptor.extensionReceiverParameter != null) {
                // A MEMBER EXTENSION is a member that takes its extension receiver as its first argument
                // ([KtoxLoweringPass.lowerMemberExtensions]), under a name that says which receiver.
                val name = memberExtensionNameOf(descriptor, project) ?: return@count null
                return@count MemberEmission(
                    kotlinName = descriptor.name.asString(),
                    name = name,
                    suffix = "",
                    aliases = emptyList(),
                    overloaded = true,
                )
            }
            val original = descriptor.original
            if (original.containingDeclaration !is ClassDescriptor) return@count null
            val real = org.jetbrains.kotlin.resolve.DescriptorUtils.unwrapFakeOverride(original)
            val realOwner = real.containingDeclaration as? ClassDescriptor ?: return@count null
            if (isRuntimeOwned(realOwner, project)) return@count null
            val rootNames = rootsOf(original).map { rootEmissionOf(it, project) }
            // An override that names ITSELF (`@NativeName("FindEngine") override fun find`) is that
            // name — a binding nearer the receiver's type than the root's — and its roots' names
            // are the aliases the base's call sites reach it through.
            val ownName = if (real.overriddenDescriptors.isEmpty()) null else nativeNameOf(real)
            val primary = if (ownName != null) ownName to "" else rootNames.first()
            val furtherRoots = if (ownName != null) rootNames else rootNames.drop(1)
            val kotlinName = original.name.asString()
            MemberEmission(
                kotlinName = kotlinName,
                name = primary.first,
                suffix = primary.second,
                aliases = furtherRoots.map { it.first }.distinct().filter { it != primary.first },
                overloaded = overloadedIn(realOwner, real, kotlinName),
            )
        }

    /**
     * Whether another function of [owner]'s slot space shares [real]'s Kotlin name — once per real
     * declaration, under the same weak-key discipline as [rootEmissionOf].
     */
    private fun overloadedIn(
        owner: ClassDescriptor,
        real: CallableMemberDescriptor,
        kotlinName: String,
    ): Boolean =
        overloadedNames.getOrPut(real.original) {
            slotSpaceOf(owner).any { slot -> slot.original !== real.original && slot.name.asString() == kotlinName }
        }

    private val overloadedNames: MutableMap<CallableMemberDescriptor, Boolean> =
        KtoxRunState.programMemo()

    /**
     * [memberEmissionOf] for a SOURCE declaration — null for a non-member, a declaration the
     * lowering synthesized (never analyzed), or no analysis.
     */
    fun memberEmission(function: org.jetbrains.kotlin.psi.KtNamedFunction): MemberEmission? =
        KtoxTiming.count("KtoxAnalysis.memberEmission") {
            if (function.parent !is org.jetbrains.kotlin.psi.KtClassBody) return@count null
            memberEmissionOf(functionDescriptorOf(function) ?: return@count null, function.project)
        }

    /**
     * Whether [function] is one of `Any`'s members — `equals`, `hashCode`, `toString` in `Any`'s own
     * signatures, declared or overridden — by the overridden chain: a member whose root is
     * declared in `Any`. A same-named OVERLOAD (`toString(prefix: String)`) is an ordinary member
     * of its interface, materialized and forwarded like any other. False for a non-member, a
     * declaration the lowering synthesized, or no analysis.
     */
    fun overridesAnyMember(function: org.jetbrains.kotlin.psi.KtNamedFunction): Boolean =
        KtoxTiming.count("KtoxAnalysis.overridesAnyMember") {
            overridesAnyMember(functionDescriptorOf(function) ?: return@count false)
        }

    /**
     * Whether [function] is an OPERATOR by its descriptor — the keyword on its own declaration or
     * on one it overrides (an override of `operator fun invoke` need not repeat the modifier). The
     * class emitters write an operator's metamethod (lua's `__call`, `__add`) from this; the PSI
     * keyword alone misses the inherited case. Null for a declaration the lowering synthesized or
     * when analysis is unavailable.
     */
    fun isOperator(function: org.jetbrains.kotlin.psi.KtNamedFunction): Boolean? =
        KtoxTiming.count("KtoxAnalysis.isOperator") {
            functionDescriptorOf(function)?.isOperator
        }

    /**
     * The emitted names of every INTERFACE [cls] implements, transitively — through the interfaces'
     * own supertypes and the superclass chain, source and classpath alike — for the membership
     * list a runtime `is` check consults. A class's supertype closure is the frontend's; a
     * source-only walk over the supertype list drops every classpath interface, and a class
     * written to satisfy a library's `interface Hook` never satisfies the library's `x is Hook`.
     * The runtime's own interfaces (`Comparable`, a JDK interface) contribute nothing: no
     * transpiled `is` check names them. Null for a class the lowering synthesized or when analysis
     * is unavailable.
     */
    fun implementedInterfaceNames(cls: KtClassOrObject): List<String>? =
        KtoxTiming.count("KtoxAnalysis.implementedInterfaceNames") {
            if (cls.getUserData(KtoxLoweringPass.SYNTHESIZED_DECLARATION) == true) return@count null
            val context = contextOf(cls) ?: return@count null
            val descriptor =
                try {
                    context[BindingContext.CLASS, cls]
                } catch (e: org.jetbrains.kotlin.resolve.lazy.NoDescriptorForDeclarationException) {
                    null
                } ?: return@count null
            val names = LinkedHashSet<String>()
            val seen = HashSet<ClassDescriptor>()
            fun visit(owner: ClassDescriptor) {
                for (supertype in owner.typeConstructor.supertypes) {
                    val superClass = supertype.constructor.declarationDescriptor as? ClassDescriptor ?: continue
                    if (!seen.add(superClass)) continue
                    if (isRuntimeOwned(superClass, cls.project)) {
                        // The standard library's interfaces a runtime check answers by membership, by their qualified
                        // names: `Sequence` is no program's, and `Iterable` is a list's as well as a class's.
                        val fqn = superClass.fqNameSafe.asString()
                        if (fqn in KotlinMetadata.STANDARD_INTERFACE_CHECKS) names.add(fqn)
                        visit(superClass)
                        continue
                    }
                    // A supertype the program does not declare counts only when the library that
                    // compiled it EMITTED it: an interface that merely types a foreign object
                    // (a layout DSL's element face, a dota extern) has no emitted table for any
                    // `is` check to consult, and naming it here writes a membership for nothing.
                    val emitted = sourceOf(superClass) != null || isEmittedByKtox(superClass, cls.project)
                    if (emitted && superClass.kind == ClassKind.INTERFACE) {
                        names.add(nativeNameOf(superClass) ?: superClass.name.asString())
                    }
                    visit(superClass)
                }
            }
            visit(descriptor)
            names.toList()
        }

    /**
     * Whether a BARE property read [ref] dispatches on the innermost `this` in scope at it — the
     * receiver a `this.` respelling names — rather than an outer class's or an enclosing block's.
     * Null when the frontend did not bind the read, or bound it to no implicit receiver.
     */
    fun bareReadBindsInnermostThis(ref: org.jetbrains.kotlin.psi.KtNameReferenceExpression): Boolean? =
        KtoxTiming.count("KtoxAnalysis.bareReadBindsInnermostThis") {
            val context = contextOf(ref) ?: return@count null
            val resolved = ref.resolvedCallMemo(context) ?: return@count null
            val receiver =
                (resolved.dispatchReceiver ?: resolved.extensionReceiver)
                    as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver ?: return@count null
            val owner = thisOwnerDeclarationOf(receiver) ?: return@count null
            owner === innermostThisOwnerOf(ref, context)
        }

    /**
     * Whether a BARE property read [ref] reads through the innermost `this` of a RECEIVER DECLARATION, as the frontend
     * bound it: an extension function's or property's receiver, or a receiver lambda's. Such a read names no variable
     * of its own, so written bare it reads a global. A read through a class's or an object's `this` is not one: the
     * emitters render a member of the declaration they emit on their own receiver. Null when the frontend did not bind
     * the read.
     */
    fun bareReadBindsReceiverDeclaration(ref: org.jetbrains.kotlin.psi.KtNameReferenceExpression): Boolean? =
        KtoxTiming.count("KtoxAnalysis.bareReadBindsReceiverDeclaration") {
            val context = contextOf(ref) ?: return@count null
            val resolved = ref.resolvedCallMemo(context) ?: return@count null
            val receiver =
                (resolved.extensionReceiver ?: resolved.dispatchReceiver)
                    as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver ?: return@count false
            val owner = thisOwnerDeclarationOf(receiver) ?: return@count false
            owner !is KtClassOrObject && owner === innermostThisOwnerOf(ref, context)
        }

    /** Where a reference in analyzed code points: the target's own source, and the top-level declaration it belongs to. */
    data class SourceReferenceTarget(
        val topLevel: org.jetbrains.kotlin.psi.KtDeclaration,
        val source: org.jetbrains.kotlin.com.intellij.psi.PsiElement?,
    )

    /**
     * The source declarations the references in [code] resolve to, as the frontend bound them, each with the top-level
     * declaration it belongs to. Empty outside the analyzed tree; a classpath target has no source and is left out.
     */
    fun referenceTargetsIn(code: KtElement): List<SourceReferenceTarget> =
        KtoxTiming.count("KtoxAnalysis.referenceTargetsIn") {
            val context = providers[code.project]?.get()?.invoke(code) ?: return@count emptyList()
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .collectElementsOfType(code, org.jetbrains.kotlin.psi.KtReferenceExpression::class.java)
                .mapNotNull { reference ->
                    val descriptor = context[BindingContext.REFERENCE_TARGET, reference] ?: return@mapNotNull null
                    val topLevel = topLevelDeclarationOf(descriptor) ?: return@mapNotNull null
                    val topLevelSource =
                        org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(topLevel)
                            as? org.jetbrains.kotlin.psi.KtDeclaration ?: return@mapNotNull null
                    SourceReferenceTarget(
                        topLevelSource,
                        org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(descriptor.original),
                    )
                }
        }

    /**
     * The accessor faces of the CLASSPATH program property [ref] reads or writes — see
     * [BoundProperty] — or null when the reference is not one: a SOURCE declaration's (its own
     * declaration is on the tree, the by-declaration route's), a top-level or extension property
     * (each has a free face of its own), a member of a class the runtime owns or of an extern
     * (definition-suppressed) face, an engine binding (`external`, or `@NativeName` on the
     * property or an accessor — the classpath rename route reads those), or a reference the
     * frontend did not bind.
     *
     * What the library's own emitter wrote for the property is a fact of its descriptor: an
     * ACCESSOR for a getter with a body (a non-default getter) and for a delegated one (`by lazy`
     * included); a FIELD for the rest. A write reads the setter the same way. An ABSTRACT
     * property is neither here: whether its reads are accessor calls is the implementor rule's
     * ([KtProperty.isAbstractMember] — an interface nobody in the program implements is a typed
     * shape over foreign data, read as fields), a fact of the program and not of the descriptor,
     * so it keeps the by-name route.
     */
    fun boundPropertyOf(ref: org.jetbrains.kotlin.psi.KtNameReferenceExpression): BoundProperty? =
        KtoxTiming.count("KtoxAnalysis.boundPropertyOf") {
            val context = contextOf(ref) ?: return@count null
            val target =
                context[BindingContext.REFERENCE_TARGET, ref] as? org.jetbrains.kotlin.descriptors.PropertyDescriptor
                    ?: return@count null
            if (sourceOf(target) != null) return@count null
            if (target.extensionReceiverParameter != null) return@count null
            val owner = target.containingDeclaration as? ClassDescriptor ?: return@count null
            if (isRuntimeOwned(owner, ref.project) || isDefinitionSuppressedClass(owner)) return@count null
            if (!isEmittedByKtox(owner, ref.project)) return@count null
            if (target.isExternal || nativeNameOf(target) != null) return@count null
            val getter = target.getter
            val setter = target.setter
            if (getter?.let { nativeNameOf(it) } != null || setter?.let { nativeNameOf(it) } != null) return@count null
            if (target.modality == org.jetbrains.kotlin.descriptors.Modality.ABSTRACT) return@count null
            val capitalized = target.name.asString().replaceFirstChar { it.uppercaseChar() }
            BoundProperty(
                getter = if (target.isDelegated || getter?.isDefault == false) "get$capitalized" else null,
                setter = if (target.isVar && (target.isDelegated || setter?.isDefault == false)) "set$capitalized" else null,
            )
        }

    /**
     * The free getter's facts of a CLASSPATH extension property a ktox library emitted on a BUILT-IN receiver (`val
     * String.quoted`), as [extensionEmissionOf] gives a function's: each language names that receiver's prefix itself.
     * Null for any other property [ref] reads - a class receiver's getter is composed by the resolution's own route.
     */
    fun classpathExtensionPropertyOf(ref: org.jetbrains.kotlin.psi.KtNameReferenceExpression): ExtensionEmission? =
        KtoxTiming.count("KtoxAnalysis.classpathExtensionPropertyOf") {
            val context = contextOf(ref) ?: return@count null
            val target =
                context[BindingContext.REFERENCE_TARGET, ref] as? org.jetbrains.kotlin.descriptors.PropertyDescriptor
                    ?: return@count null
            val receiver = target.original.extensionReceiverParameter ?: return@count null
            if (sourceOf(target) != null || target.containingDeclaration !is PackageFragmentDescriptor) return@count null
            if (!isEmittedByKtox(target, ref.project)) return@count null
            if (nativeNameOf(target) != null || target.getter?.let { nativeNameOf(it) } != null) return@count null
            val base = receiverBaseNameOf(receiver.type) ?: return@count null
            if (receiverPrefixOf(receiver.type, base) != null) return@count null
            ExtensionEmission(target.name.asString(), base, receiverClassifierNameOf(receiver.type) ?: base, null, "")
        }

    /**
     * Whether [call] spells a class name and the frontend bound it to the class's COMPANION `operator fun invoke`
     * (`Money(3)` beside a private constructor): the class name is the companion there, not a construction.
     */
    fun companionInvokeThroughClass(call: KtCallExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.companionInvokeThroughClass") {
            val callee = call.calleeExpression as? org.jetbrains.kotlin.psi.KtNameReferenceExpression ?: return@count false
            val context = contextOf(call) ?: return@count false
            val descriptor = call.resolvedCallMemo(context)?.resultingDescriptor as? FunctionDescriptor ?: return@count false
            if (descriptor.name != org.jetbrains.kotlin.util.OperatorNameConventions.INVOKE || !descriptor.isOperator) return@count false
            val owner = descriptor.containingDeclaration as? ClassDescriptor ?: return@count false
            if (!owner.isCompanionObject) return@count false
            context[BindingContext.REFERENCE_TARGET, callee] is ClassDescriptor
        }

    /**
     * Whether the frontend bound the property reference [ref] to a MEMBER — a property of a class,
     * with no extension receiver — rather than to an extension property. Null when it bound [ref] to
     * no property at all: a lowering-synthesized node, or analysis unavailable.
     */
    fun bindsMemberProperty(ref: org.jetbrains.kotlin.psi.KtSimpleNameExpression): Boolean? =
        KtoxTiming.count("KtoxAnalysis.bindsMemberProperty") {
            val context = contextOf(ref) ?: return@count null
            val target =
                context[BindingContext.REFERENCE_TARGET, ref] as? org.jetbrains.kotlin.descriptors.PropertyDescriptor
                    ?: return@count null
            target.extensionReceiverParameter == null && target.containingDeclaration is ClassDescriptor
        }

    private fun overridesAnyMember(descriptor: CallableMemberDescriptor): Boolean =
        rootsOf(descriptor).any { root -> (root.containingDeclaration as? ClassDescriptor)?.let(KotlinBuiltIns::isAny) == true }

    /**
     * The emission of every member [cls] INHERITS without declaring (the frontend's fake
     * overrides), keyed by the SOURCE declaration each one resolves to — the interface default an
     * implementor has to materialize under exactly the name and aliases its own member carries,
     * roots in every supertype included. Empty without analysis.
     */
    fun inheritedMemberEmissions(
        cls: org.jetbrains.kotlin.psi.KtClassOrObject,
    ): Map<org.jetbrains.kotlin.psi.KtNamedFunction, MemberEmission> =
        KtoxTiming.count("KtoxAnalysis.inheritedMemberEmissions") {
            if (cls.getUserData(KtoxLoweringPass.SYNTHESIZED_DECLARATION) == true) return@count emptyMap()
            val context = contextOf(cls) ?: return@count emptyMap()
            val classDescriptor =
                try {
                    context[BindingContext.CLASS, cls]
                } catch (e: org.jetbrains.kotlin.resolve.lazy.NoDescriptorForDeclarationException) {
                    null
                } ?: return@count emptyMap()
            val result = java.util.IdentityHashMap<org.jetbrains.kotlin.psi.KtNamedFunction, MemberEmission>()
            for (member in memberFunctionsOf(classDescriptor)) {
                if (member.kind != org.jetbrains.kotlin.descriptors.CallableMemberDescriptor.Kind.FAKE_OVERRIDE) continue
                val real = org.jetbrains.kotlin.resolve.DescriptorUtils.unwrapFakeOverride(member)
                val declaration =
                    org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(real.original)
                        as? org.jetbrains.kotlin.psi.KtNamedFunction ?: continue
                memberEmissionOf(member, cls.project)?.let { result[declaration] = it }
            }
            result
        }

    /**
     * Two DIFFERENT members of [cls] that emit one name — each a root uncontested where it is
     * declared, brought together by [cls]'s supertypes (`interface A { fun f(x: Int) }` beside
     * `interface B { fun f(s: String) }`), or an alias of one landing on another's name — described
     * for the refusal, or null when every name is one member's. Any's members are one member
     * wherever they appear.
     */
    fun memberEmissionCollisionOf(cls: org.jetbrains.kotlin.psi.KtClassOrObject): String? =
        KtoxTiming.count("KtoxAnalysis.memberEmissionCollisionOf") {
            if (cls.getUserData(KtoxLoweringPass.SYNTHESIZED_DECLARATION) == true) return@count null
            val context = contextOf(cls) ?: return@count null
            val classDescriptor =
                try {
                    context[BindingContext.CLASS, cls]
                } catch (e: org.jetbrains.kotlin.resolve.lazy.NoDescriptorForDeclarationException) {
                    null
                } ?: return@count null
            val owners = java.util.HashMap<String, org.jetbrains.kotlin.descriptors.CallableMemberDescriptor>()
            for (slot in slotSpaceOf(classDescriptor)) {
                val real = org.jetbrains.kotlin.resolve.DescriptorUtils.unwrapFakeOverride(slot).original
                // Bindings name the engine's members: two of them under one name are one engine
                // function, and a member beside a binding is either suffixed (a contested root)
                // or an override of it (a definition is what an override means). Two definitions
                // under one native name are the declaration emitter's loud refusal.
                if (!namesItself(real, cls.project)) continue
                val rootOwner = primaryRootOf(real).containingDeclaration as? ClassDescriptor
                if (rootOwner != null && KotlinBuiltIns.isAny(rootOwner)) continue
                val emission = memberEmissionOf(slot, cls.project) ?: continue
                for (name in listOf(emission.name) + emission.aliases) {
                    val other = owners.putIfAbsent(name, real) ?: continue
                    if (other === real) continue
                    return@count "'$name' is ${describe(other)} and ${describe(real)}"
                }
            }
            null
        }

    private fun describe(descriptor: org.jetbrains.kotlin.descriptors.CallableMemberDescriptor): String =
        "`${org.jetbrains.kotlin.renderer.DescriptorRenderer.SHORT_NAMES_IN_TYPES.render(descriptor)}` " +
            "from ${descriptor.containingDeclaration.name.asString()}"

    private fun functionDescriptorOf(
        function: org.jetbrains.kotlin.psi.KtNamedFunction,
    ): org.jetbrains.kotlin.descriptors.FunctionDescriptor? {
        // A declaration the LOWERING wrote (a delegation forwarder) was never analyzed: the lazy
        // resolver has no descriptor for it and says so by throwing, not by answering null.
        if (function.getUserData(KtoxLoweringPass.SYNTHESIZED_DECLARATION) == true) return null
        val context = contextOf(function) ?: return null
        return try {
            context[BindingContext.FUNCTION, function]
        } catch (e: org.jetbrains.kotlin.resolve.lazy.NoDescriptorForDeclarationException) {
            null
        }
    }

    /**
     * The first of [rootsOf] — the root that names an override — without the walk's bookkeeping,
     * for the slot scans that ask it of every member of a class.
     */
    private fun primaryRootOf(
        descriptor: org.jetbrains.kotlin.descriptors.CallableMemberDescriptor,
    ): org.jetbrains.kotlin.descriptors.CallableMemberDescriptor {
        var frontier: List<org.jetbrains.kotlin.descriptors.CallableMemberDescriptor> = listOf(descriptor.original)
        var depth = 0
        while (depth < MAX_OVERRIDE_WALK) {
            val next = ArrayList<org.jetbrains.kotlin.descriptors.CallableMemberDescriptor>()
            for (candidate in frontier) {
                val overridden = candidate.overriddenDescriptors
                if (overridden.isEmpty()) return candidate
                for (parent in overridden) next += parent.original
            }
            frontier = next
            depth++
        }
        return descriptor.original
    }

    /**
     * The declarations with no `override` of their own that [descriptor] ultimately overrides, in
     * level order over the overridden-descriptor chain — [descriptor] itself when it overrides
     * nothing. A fake override (an inherited member, as the frontend lists it in a subclass's
     * scope) walks up like any other.
     */
    private fun rootsOf(
        descriptor: org.jetbrains.kotlin.descriptors.CallableMemberDescriptor,
    ): List<org.jetbrains.kotlin.descriptors.CallableMemberDescriptor> {
        val roots = mutableListOf<org.jetbrains.kotlin.descriptors.CallableMemberDescriptor>()
        val seen =
            java.util.Collections.newSetFromMap(
                java.util.IdentityHashMap<org.jetbrains.kotlin.descriptors.CallableMemberDescriptor, Boolean>(),
            )
        var frontier = listOf(descriptor.original)
        var depth = 0
        while (frontier.isNotEmpty() && depth < MAX_OVERRIDE_WALK) {
            val next = mutableListOf<org.jetbrains.kotlin.descriptors.CallableMemberDescriptor>()
            for (candidate in frontier) {
                if (!seen.add(candidate)) continue
                val overridden = candidate.overriddenDescriptors
                if (overridden.isEmpty()) {
                    roots += candidate
                } else {
                    next += overridden.map { it.original }
                }
            }
            frontier = next
            depth++
        }
        return roots.ifEmpty { listOf(descriptor.original) }
    }

    /**
     * A ROOT's emitted name and the overload suffix inside it (empty when uncontested) — computed
     * once per root for as long as the root's analysis session lives. Every slot of every class
     * asks it of the same roots, and each answer rescans the root's owner's slot space: computed
     * per call, a module of a thousand classes paid the square of its member count (13 s of
     * pocket2's lowering, 2026-10-03). The memo holds its key WEAKLY and its value names no
     * descriptor, so it pins no session ([slotSpaceOf] says why that matters), and a session's
     * descriptors are its own (identity equality), so a rebuilt session never reads a stale one.
     * Synchronized: emission workers read it.
     */
    private fun rootEmissionOf(
        root: CallableMemberDescriptor,
        project: Project,
    ): Pair<String, String> = rootEmissions.getOrPut(root) { computeRootEmissionOf(root, project) }

    private val rootEmissions: MutableMap<CallableMemberDescriptor, Pair<String, String>> =
        KtoxRunState.programMemo()

    private fun computeRootEmissionOf(
        root: CallableMemberDescriptor,
        project: Project,
    ): Pair<String, String> {
        val base = emittedBaseOf(root)
        val owner = root.containingDeclaration as? ClassDescriptor ?: return base to ""
        if (!namesItself(root, project)) return base to ""
        val contested =
            slotSpaceOf(owner).any { slot ->
                slot.original !== root.original && emittedBaseOf(primaryRootOf(slot)) == base
            }
        if (!contested) return base to ""
        val suffix = parameterSuffixOf(root)
        return (base + suffix) to suffix
    }

    /**
     * Every function that lands on [owner]'s emitted table: its own member scope (inherited members
     * as the frontend's fake overrides), its companion's, and — for a companion — the class it
     * belongs to. Member extensions are left out: they emit and route as extensions.
     *
     * Computed per call, never cached here: a cache keyed by the class descriptor would hold, in
     * its values, the descriptors that hold that key, and pin every analysis session for the
     * process's life. The member scope itself is the frontend's memoized one.
     */
    private fun slotSpaceOf(
        owner: org.jetbrains.kotlin.descriptors.ClassDescriptor,
    ): List<org.jetbrains.kotlin.descriptors.FunctionDescriptor> {
        val scopes = mutableListOf(owner)
        owner.companionObjectDescriptor?.let { scopes += it }
        if (owner.isCompanionObject) {
            (owner.containingDeclaration as? org.jetbrains.kotlin.descriptors.ClassDescriptor)?.let { scopes += it }
        }
        return scopes.flatMap { scope -> memberFunctionsOf(scope) }
    }

    private fun memberFunctionsOf(
        owner: org.jetbrains.kotlin.descriptors.ClassDescriptor,
    ): List<org.jetbrains.kotlin.descriptors.FunctionDescriptor> =
        owner.unsubstitutedMemberScope
            .getContributedDescriptors(org.jetbrains.kotlin.resolve.scopes.DescriptorKindFilter.FUNCTIONS) { true }
            .filterIsInstance<org.jetbrains.kotlin.descriptors.FunctionDescriptor>()
            .filter { it !is org.jetbrains.kotlin.descriptors.ConstructorDescriptor && it.extensionReceiverParameter == null }

    /** A member's base name before any overload suffix: its `@NativeName`, else its Kotlin name. */
    private fun emittedBaseOf(descriptor: org.jetbrains.kotlin.descriptors.CallableMemberDescriptor): String =
        nativeNameOf(descriptor) ?: descriptor.name.asString()

    /**
     * Whether [descriptor]'s emitted name is its own to choose — the only members an overload
     * suffix is written into. A BINDING keeps the engine's name whatever its overloads: an
     * `external` function, a member of an extern (definition-suppressed) type, a literal-replaced
     * function, and a `@NativeName` member short of `TranspileBehavior.NORMAL` — the annotation
     * names the engine's member, and two members naming one engine member are that member,
     * dispatched by the engine (a panel's `BLoadLayoutSnippet` over a String and a KClass). Only
     * NORMAL asks for a definition under the native name, and takes a suffix like any other. The
     * runtime's own members ([isRuntimeOwned]) are bindings of the same kind: a root in
     * `MutableList` or `java.util.ArrayList` names what the runtime calls it.
     */
    private fun namesItself(
        descriptor: CallableMemberDescriptor,
        project: Project,
    ): Boolean =
        // Once per declaration (weakly; the value is a Boolean): asked for every slot of every class's slot space and
        // for every native call, and each ask read the annotations again.
        namesItselfByDeclaration.getOrPut(descriptor.original) {
            if (descriptor.isExternal) return@getOrPut false
            if (isLiteralReplaced(descriptor)) return@getOrPut false
            val owner = descriptor.containingDeclaration as? ClassDescriptor
            if (owner != null && (isRuntimeOwned(owner, project) || isDefinitionSuppressedClass(owner))) return@getOrPut false
            if (nativeNameOf(descriptor) == null) return@getOrPut true
            hasNormalBehavior(descriptor)
        }

    private val namesItselfByDeclaration: MutableMap<CallableMemberDescriptor, Boolean> =
        KtoxRunState.programMemo()

    /**
     * The SOURCE declaration [descriptor] was resolved from, when it is one — its annotations are
     * read off the tree, the way the declaration emitter reads them, so the two cannot disagree
     * on a value the frontend resolved differently (or not at all). A classpath declaration has
     * only its descriptor's. A declaration of another KIND is not the descriptor's own: a data
     * class's synthesized `toString` points its source at the CLASS, whose `@NativeName` names
     * the class, not the member.
     */
    /**
     * The FACTORY a lowered SECONDARY constructor answers to (KtoxLoweringPass.lowerSecondaryConstructors), named from
     * the descriptor on both sides - the declaration's and each call site's - so a call in another file, lowered
     * before or after the class's own, spells the same name: the class, `__ktox_new`, then each parameter's type
     * (`Pt__ktox_new_Int`; a vararg is marked `V`, a nullable type `N`).
     */
    private fun secondaryConstructorFactoryName(constructor: org.jetbrains.kotlin.descriptors.ClassConstructorDescriptor): String {
        val renderer = org.jetbrains.kotlin.renderer.DescriptorRenderer.SHORT_NAMES_IN_TYPES
        val types =
            constructor.valueParameters.joinToString("") { parameter ->
                val vararg = parameter.varargElementType
                val spelled =
                    renderer
                        .renderType(vararg ?: parameter.type)
                        .replace("?", "N")
                        .replace(Regex("[^A-Za-z0-9]+"), "_")
                        .trim('_')
                "_" + (if (vararg != null) "V" else "") + spelled
            }
        return "${constructor.constructedClass.name.asString()}__ktox_new$types"
    }

    /**
     * Whether [constructor] is a SECONDARY one the lowering turns into a factory: its class is a top-level SOURCE
     * class with an explicit primary constructor.
     */
    private fun lowersToFactory(constructor: org.jetbrains.kotlin.descriptors.ClassConstructorDescriptor): Boolean {
        if (constructor.isPrimary) return false
        val cls = sourceOf(constructor.constructedClass) as? org.jetbrains.kotlin.psi.KtClass ?: return false
        // An enum's entries are not constructed by a call: its constructors run for them where the enum is declared.
        if (cls.isEnum()) return false
        return cls.parent is org.jetbrains.kotlin.psi.KtFile && cls.hasExplicitPrimaryConstructor()
    }

    /**
     * How an enum's entry is constructed, as the frontend bound its constructor call: the SECONDARY constructor it goes
     * through ([secondary], null for the primary), and what it gives each parameter of that constructor, in the
     * parameters' order ([arguments], null where it takes the parameter's default).
     */
    class EnumEntryArguments(
        val secondary: org.jetbrains.kotlin.psi.KtSecondaryConstructor?,
        val arguments: List<KtExpression?>,
    )

    /**
     * [EnumEntryArguments] for [entry]; null when the frontend did not bind its constructor call, or the constructor
     * takes a vararg (whose arguments are a list, not one expression).
     */
    fun enumEntryArgumentsOf(entry: org.jetbrains.kotlin.psi.KtEnumEntry): EnumEntryArguments? {
        val call =
            entry.initializerList?.initializers?.filterIsInstance<org.jetbrains.kotlin.psi.KtSuperTypeCallEntry>()?.firstOrNull()
                ?: return EnumEntryArguments(null, emptyList())
        return constructorArgumentsOf(call)
    }

    /** [EnumEntryArguments] for any call of a constructor: an entry's, or a constructor's delegation to another. */
    fun constructorArgumentsOf(call: org.jetbrains.kotlin.psi.KtCallElement): EnumEntryArguments? =
        KtoxTiming.count("KtoxAnalysis.constructorArgumentsOf") {
            val context = providers[call.project]?.get()?.invoke(call) ?: return@count null
            val resolved = call.resolvedCallMemo(context) ?: return@count null
            val constructor = resolved.resultingDescriptor as? org.jetbrains.kotlin.descriptors.ClassConstructorDescriptor ?: return@count null
            val arguments =
                constructor.valueParameters.map { parameter ->
                    when (val given = resolved.valueArguments[parameter]) {
                        is org.jetbrains.kotlin.resolve.calls.model.ExpressionValueArgument -> given.valueArgument?.getArgumentExpression()
                        is org.jetbrains.kotlin.resolve.calls.model.VarargValueArgument -> return@count null
                        else -> null
                    }
                }
            EnumEntryArguments(
                secondary =
                    org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(constructor)
                        as? org.jetbrains.kotlin.psi.KtSecondaryConstructor,
                arguments = arguments,
            )
        }

    /**
     * The factory name of the secondary constructor [call] - a construction, or a `this(...)` delegation - resolves
     * to; null when it resolves to a primary constructor, to one no lowering touches, or outside the analyzed tree.
     */
    fun resolvedSecondaryConstructorFactory(call: org.jetbrains.kotlin.psi.KtCallElement): String? =
        KtoxTiming.count("KtoxAnalysis.resolvedSecondaryConstructorFactory") {
            val context = providers[call.project]?.get()?.invoke(call) ?: return@count null
            val descriptor = call.resolvedCallMemo(context)?.resultingDescriptor ?: return@count null
            val constructor =
                (descriptor as? org.jetbrains.kotlin.descriptors.impl.TypeAliasConstructorDescriptor)
                    ?.underlyingConstructorDescriptor
                    ?: descriptor as? org.jetbrains.kotlin.descriptors.ClassConstructorDescriptor
                    ?: return@count null
            if (!lowersToFactory(constructor)) return@count null
            secondaryConstructorFactoryName(constructor)
        }

    /**
     * The factory name [constructor] lowers to - the name [resolvedSecondaryConstructorFactory] answers for a call
     * that reaches it - or null when the frontend has no descriptor for it.
     */
    fun secondaryConstructorFactory(constructor: org.jetbrains.kotlin.psi.KtSecondaryConstructor): String? =
        KtoxTiming.count("KtoxAnalysis.secondaryConstructorFactory") {
            val context = providers[constructor.project]?.get()?.invoke(constructor) ?: return@count null
            val descriptor =
                context[BindingContext.CONSTRUCTOR, constructor] as? org.jetbrains.kotlin.descriptors.ClassConstructorDescriptor
                    ?: return@count null
            if (!lowersToFactory(descriptor)) return@count null
            secondaryConstructorFactoryName(descriptor)
        }

    /** The parameter a lowered member extension takes its extension receiver as. */
    const val MEMBER_EXTENSION_RECEIVER = "__ktox_receiver"

    /**
     * The name a MEMBER EXTENSION - a function or a property declared in a class with a receiver of its own, `fun
     * String.wrapped()` in `class Wrapper` - is emitted and called under once it is the member taking that receiver as
     * its first argument: its Kotlin name and the receiver's classifier (`wrapped__String`), and its parameter types
     * where the class declares another of the name on the same receiver. From the descriptor alone, so a declaration
     * and a call in another file, or a library and its consumer, spell one name. Null for anything that is not a member
     * extension of a class ktox emits.
     */
    private fun memberExtensionNameOf(
        callable: CallableDescriptor,
        project: Project,
    ): String? {
        val descriptor = (callable as? CallableMemberDescriptor)?.let { org.jetbrains.kotlin.resolve.DescriptorUtils.unwrapFakeOverride(it) } ?: return null
        val receiver = descriptor.extensionReceiverParameter ?: return null
        val owner = descriptor.containingDeclaration as? ClassDescriptor ?: return null
        if (descriptor.dispatchReceiverParameter == null) return null
        if (descriptor.isExternal || isRuntimeOwned(owner, project) || isDefinitionSuppressedClass(owner)) return null
        if (nativeNameOf(descriptor) != null) return null
        // A class on the classpath that ktox emitted nothing for - a DSL a build evaluates, a host's binding - declares
        // what something else gives a meaning to, and its uses stay as they are written (ktox-dota's layout DSL reads
        // `Label() bind ::title` itself).
        if (sourceOf(owner) == null && !isEmittedByKtox(owner, project)) return null
        val root = generateSequence(descriptor.original) { it.overriddenDescriptors.firstOrNull()?.original }.last()
        fun classifierOf(type: KotlinType): String =
            type.constructor.declarationDescriptor?.name?.asString()?.filter { it.isLetterOrDigit() || it == '_' }.orEmpty()
        val on = classifierOf(receiver.type)
        val name = root.name.asString()
        val rootOwner = root.containingDeclaration as? ClassDescriptor ?: owner
        val peers =
            rootOwner.unsubstitutedMemberScope
                .getContributedDescriptors(org.jetbrains.kotlin.resolve.scopes.DescriptorKindFilter.CALLABLES) { it.asString() == name }
                .filterIsInstance<CallableMemberDescriptor>()
                .filter { peer ->
                    peer.original !== root && peer is FunctionDescriptor == (root is FunctionDescriptor) &&
                        peer.extensionReceiverParameter?.let { classifierOf(it.type) } == on
                }
        val suffix = if (peers.isEmpty() || root !is FunctionDescriptor) "" else parameterSuffixOf(root)
        return "${name}__$on$suffix"
    }

    /**
     * A use of a member extension, as the frontend bound it: the [declaration] it reaches and the [name] it is lowered
     * under ([memberExtensionNameOf]), the declaration whose `this` is its DISPATCH receiver ([dispatchOwner]; always an
     * implicit one - Kotlin has no spelling for it), and the declaration whose `this` is its EXTENSION receiver where
     * that is implicit too ([extensionOwner], null when the receiver is written).
     */
    class MemberExtensionUse(
        val name: String,
        val isProperty: Boolean,
        val dispatchOwner: org.jetbrains.kotlin.com.intellij.psi.PsiElement,
        val extensionOwner: org.jetbrains.kotlin.com.intellij.psi.PsiElement?,
        /** The extension receiver's type, as a lowering that writes the receiver stamps it. */
        val receiverTypeFqn: String?,
    )

    /** What [expression] - a call, or a name read or written - uses when it uses a member extension; null otherwise. */
    fun memberExtensionUseOf(expression: KtExpression): MemberExtensionUse? =
        KtoxTiming.count("KtoxAnalysis.memberExtensionUseOf") {
            val context = contextOf(expression) ?: return@count null
            val resolved = expression.resolvedCallMemo(context) ?: return@count null
            if (resolved is org.jetbrains.kotlin.resolve.calls.model.VariableAsFunctionResolvedCall) return@count null
            val descriptor = resolved.resultingDescriptor
            if (descriptor.extensionReceiverParameter == null || descriptor.dispatchReceiverParameter == null) return@count null
            val name = memberExtensionNameOf(descriptor, expression.project) ?: return@count null
            val dispatch =
                (resolved.dispatchReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver)
                    ?.let { thisOwnerDeclarationOf(it) }
                    ?: return@count null
            val extension = resolved.extensionReceiver
            MemberExtensionUse(
                name = name,
                isProperty = descriptor is org.jetbrains.kotlin.descriptors.PropertyDescriptor,
                dispatchOwner = dispatch,
                extensionOwner =
                    (extension as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver)?.let { thisOwnerDeclarationOf(it) },
                receiverTypeFqn = extension?.type?.let { fqnOf(it) },
            )
        }

    /** The name the member extension [declaration] is lowered under ([memberExtensionNameOf]); null for any other declaration. */
    fun memberExtensionName(declaration: org.jetbrains.kotlin.psi.KtCallableDeclaration): String? =
        KtoxTiming.count("KtoxAnalysis.memberExtensionName") {
            if (declaration.getUserData(KtoxLoweringPass.SYNTHESIZED_DECLARATION) == true) return@count null
            val context = contextOf(declaration) ?: return@count null
            val descriptor =
                try {
                    context[BindingContext.DECLARATION_TO_DESCRIPTOR, declaration] as? CallableDescriptor
                } catch (e: org.jetbrains.kotlin.resolve.lazy.NoDescriptorForDeclarationException) {
                    null
                } ?: return@count null
            memberExtensionNameOf(descriptor, declaration.project)
        }

    /** The declaration whose receiver the `this` written as [expression] names: a class, a function, a lambda. */
    fun thisTargetOf(expression: org.jetbrains.kotlin.psi.KtThisExpression): org.jetbrains.kotlin.com.intellij.psi.PsiElement? =
        KtoxTiming.count("KtoxAnalysis.thisTargetOf") {
            // A `this` a lowering wrote was never analyzed: it names what the lowering says it names.
            if (expression.getUserData(SYNTHESIZED_TYPE) != null) return@count null
            val context = contextOf(expression) ?: return@count null
            val target = context[BindingContext.REFERENCE_TARGET, expression.instanceReference] ?: return@count null
            val declaration = org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(target) ?: return@count null
            (declaration as? org.jetbrains.kotlin.psi.KtPropertyAccessor)?.property ?: declaration
        }

    /**
     * The declarations whose `this` a bare read or call [expression] takes as its implicit receivers: its dispatch
     * receiver's and its extension receiver's, each null where the receiver is written or there is none.
     */
    fun implicitReceiverOwnersOf(
        expression: KtExpression,
    ): Pair<org.jetbrains.kotlin.com.intellij.psi.PsiElement?, org.jetbrains.kotlin.com.intellij.psi.PsiElement?>? =
        KtoxTiming.count("KtoxAnalysis.implicitReceiverOwnersOf") {
            val context = contextOf(expression) ?: return@count null
            val resolved = expression.resolvedCallMemo(context) ?: return@count null
            val reached =
                (resolved as? org.jetbrains.kotlin.resolve.calls.model.VariableAsFunctionResolvedCall)?.variableCall ?: resolved
            val dispatch =
                (reached.dispatchReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver)?.let { thisOwnerDeclarationOf(it) }
            val extension =
                (reached.extensionReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver)?.let { thisOwnerDeclarationOf(it) }
            if (dispatch == null && extension == null) null else dispatch to extension
        }

    /**
     * The OUTER class (fqn) of the INNER class [call] constructs - the frontend's binding, so `outer.Inner(2)` in another
     * file answers too - or null for any other call.
     */
    fun innerClassOuterFqn(call: KtCallExpression): String? =
        KtoxTiming.count("KtoxAnalysis.innerClassOuterFqn") {
            val context = contextOf(call) ?: return@count null
            val descriptor = call.resolvedCallMemo(context)?.resultingDescriptor ?: return@count null
            val constructor =
                (descriptor as? org.jetbrains.kotlin.descriptors.impl.TypeAliasConstructorDescriptor)?.underlyingConstructorDescriptor
                    ?: descriptor as? org.jetbrains.kotlin.descriptors.ClassConstructorDescriptor
                    ?: return@count null
            val inner = constructor.constructedClass
            if (!inner.isInner) return@count null
            val outer = inner.containingDeclaration as? ClassDescriptor ?: return@count null
            outer.fqNameSafe.asString()
        }

    /**
     * What [expr] is an entry of, where its type names no enum: the REIFIED type parameter it is typed as, whose
     * descriptor is the enum itself (its name), or the empty string where the type says no more than that the value is
     * an entry (`Enum<*>`, a type parameter bounded by `Enum` that is not reified). Null for every other type, a
     * concrete enum's among them.
     */
    fun erasedEnumOf(expr: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.erasedEnumOf") {
            val type = typeOf(expr) ?: return@count null
            val classifier = type.constructor.declarationDescriptor ?: return@count null
            fun isEnumItself(descriptor: DeclarationDescriptor?): Boolean =
                (descriptor as? ClassDescriptor)?.fqNameSafe?.asString() == "kotlin.Enum"
            when (classifier) {
                is ClassDescriptor -> if (isEnumItself(classifier)) "" else null
                is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor -> {
                    if (classifier.upperBounds.none { isEnumItself(it.constructor.declarationDescriptor) }) return@count null
                    if (classifier.isReified) classifier.name.asString() else ""
                }
                else -> null
            }
        }

    /**
     * The emitted name of the ENUM [ref] names, when its entries are ones ktox declares - a program's own enum, or a
     * library's that ktox emitted - and null for every other type. An engine's enum is not one: its values are the
     * engine's, and nothing ktox wrote says which they are.
     */
    fun emittedEnumOfTypeReference(ref: org.jetbrains.kotlin.psi.KtTypeReference): String? =
        KtoxTiming.count("KtoxAnalysis.emittedEnumOfTypeReference") {
            val context = providers[ref.project]?.get()?.invoke(ref) ?: return@count null
            val type = context[BindingContext.TYPE, ref] ?: return@count null
            val descriptor = type.constructor.declarationDescriptor as? ClassDescriptor ?: return@count null
            emittedEnumName(descriptor, ref.project)
        }

    private fun emittedEnumName(
        descriptor: ClassDescriptor,
        project: Project,
    ): String? {
        if (descriptor.kind != ClassKind.ENUM_CLASS) return null
        if (descriptor.isExternal || isDefinitionSuppressedClass(descriptor)) return null
        if (sourceOf(descriptor) == null && !isEmittedByKtox(descriptor, project)) return null
        return nativeNameOf(descriptor) ?: descriptor.name.asString().takeUnless { descriptor.name.isSpecial }
    }

    /**
     * The name the TARGET RUNTIME gives the class [ref] names, when that class is the runtime's own: a library class
     * whose class-level `@NativeName` suppresses its definition, which ktox does not emit (an engine's class - dota's
     * `BaseNPC` is the engine's `CDOTA_BaseNPC`). The annotation says the class exists in the runtime under that name,
     * and every reference to it uses the name, a check against the class among them. Null for every other type: a
     * program's own class, one ktox emitted, an enum (whose entries are values, not instances), a data class (whose
     * values are plain records ktox builds as literals, [KtoxLoweringPass.EXTERNAL_DATA_LITERAL] - an event's payload,
     * whose class-level name is the event's), a runtime-owned type.
     */
    fun nativeClassOfTypeReference(ref: org.jetbrains.kotlin.psi.KtTypeReference): String? =
        KtoxTiming.count("KtoxAnalysis.nativeClassOfTypeReference") {
            val context = providers[ref.project]?.get()?.invoke(ref) ?: return@count null
            val type = context[BindingContext.TYPE, ref] ?: return@count null
            val descriptor = type.constructor.declarationDescriptor as? ClassDescriptor ?: return@count null
            nativeClassName(descriptor, ref.project)
        }

    /** [nativeClassOfTypeReference] for the REIFIED type argument the frontend resolved [call] with. */
    fun nativeClassOfReifiedArgument(call: KtCallExpression): String? =
        KtoxTiming.count("KtoxAnalysis.nativeClassOfReifiedArgument") {
            val context = contextOf(call) ?: return@count null
            val resolved = call.resolvedCallMemo(context) ?: return@count null
            val reified = resolved.typeArguments.entries.singleOrNull { it.key.isReified }?.value ?: return@count null
            val descriptor = reified.constructor.declarationDescriptor as? ClassDescriptor ?: return@count null
            nativeClassName(descriptor, call.project)
        }

    private fun nativeClassName(
        descriptor: ClassDescriptor,
        project: Project,
    ): String? {
        if (descriptor.kind == ClassKind.ENUM_CLASS || descriptor.kind == ClassKind.ENUM_ENTRY || descriptor.isData) return null
        if (sourceOf(descriptor) != null || isRuntimeOwned(descriptor, project)) return null
        if (!isDefinitionSuppressedClass(descriptor) || isEmittedByKtox(descriptor, project)) return null
        return nativeNameOf(descriptor)
    }

    /**
     * Which of [enums] a value of [type] can be an entry of: the enums that are subtypes of it, when it is an INTERFACE a
     * program or a library declares, or a type parameter bounded by one. Every other type answers none - a class has no
     * enum beneath it, and `Any`, `Comparable` and `Enum` are the runtime's own, whose members the runtime answers.
     */
    private fun enumsBeneath(
        type: KotlinType,
        enums: List<org.jetbrains.kotlin.psi.KtClass>,
        project: Project,
    ): List<org.jetbrains.kotlin.psi.KtClass> {
        val classifier = type.constructor.declarationDescriptor ?: return emptyList()
        val faces =
            when (classifier) {
                is ClassDescriptor -> listOf(classifier)
                is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor ->
                    classifier.upperBounds.mapNotNull { it.constructor.declarationDescriptor as? ClassDescriptor }
                else -> emptyList()
            }.filter { it.kind == ClassKind.INTERFACE && !isRuntimeOwned(it, project) }
        if (faces.isEmpty()) return emptyList()
        return enums.filter { enum ->
            val descriptor = classDescriptorOfDeclaration(enum) ?: return@filter false
            faces.all { face -> org.jetbrains.kotlin.resolve.DescriptorUtils.isSubclass(descriptor, face) }
        }
    }

    private fun classDescriptorOfDeclaration(cls: KtClassOrObject): ClassDescriptor? {
        if (cls.getUserData(KtoxLoweringPass.SYNTHESIZED_DECLARATION) == true) return null
        val context = contextOf(cls) ?: return null
        return try {
            context[BindingContext.CLASS, cls]
        } catch (e: org.jetbrains.kotlin.resolve.lazy.NoDescriptorForDeclarationException) {
            null
        }
    }

    /** The enums, among [enums], that implement the interface [iface]: whose entries its default bodies run for. */
    fun enumsBeneathClass(
        iface: org.jetbrains.kotlin.psi.KtClass,
        enums: List<org.jetbrains.kotlin.psi.KtClass>,
    ): List<org.jetbrains.kotlin.psi.KtClass> =
        KtoxTiming.count("KtoxAnalysis.enumsBeneathClass") {
            if (enums.isEmpty()) return@count emptyList()
            val face = classDescriptorOfDeclaration(iface) ?: return@count emptyList()
            enums.filter { enum ->
                val descriptor = classDescriptorOfDeclaration(enum) ?: return@filter false
                org.jetbrains.kotlin.resolve.DescriptorUtils.isSubclass(descriptor, face)
            }
        }

    /** [enumsBeneath] the type [ref] names: the enums whose entries a check against it must also answer for. */
    fun enumsBeneathTypeReference(
        ref: org.jetbrains.kotlin.psi.KtTypeReference,
        enums: List<org.jetbrains.kotlin.psi.KtClass>,
    ): List<org.jetbrains.kotlin.psi.KtClass> =
        KtoxTiming.count("KtoxAnalysis.enumsBeneathTypeReference") {
            if (enums.isEmpty()) return@count emptyList()
            val context = providers[ref.project]?.get()?.invoke(ref) ?: return@count emptyList()
            val type = context[BindingContext.TYPE, ref] ?: return@count emptyList()
            enumsBeneath(type, enums, ref.project)
        }

    /**
     * The enums, among [enums], whose entry the RECEIVER of [selector] can be, when [selector] - the call or the name
     * after the dot - reaches a MEMBER the receiver's type declares. An extension takes its receiver as an argument and
     * dispatches on nothing, and answers none.
     */
    /**
     * The expressions under [declaration] whose value is an entry of one of [enums] and that stand where the frontend
     * expects an INTERFACE the enum implements ([KtoxLoweringPass.ENUM_INTO_SUPERTYPE]), each with the enum's and the
     * interface's emitted names and whether the value may be null. The frontend records an expected type for a value
     * entering a typed slot - an argument, an initializer, a return, an assignment, a branch, a lambda's result - and
     * none for a receiver. Empty without analysis.
     */
    fun enumValuesEnteringSupertypes(
        declaration: org.jetbrains.kotlin.psi.KtDeclaration,
        enums: List<org.jetbrains.kotlin.psi.KtClass>,
    ): List<Pair<KtExpression, EnumIntoSupertype>> =
        KtoxTiming.count("KtoxAnalysis.enumValuesEnteringSupertypes") {
            if (enums.isEmpty()) return@count emptyList()
            val context = contextOf(declaration) ?: return@count emptyList()
            val byDescriptor = HashMap<ClassDescriptor, org.jetbrains.kotlin.psi.KtClass>()
            for (enum in enums) classDescriptorOfDeclaration(enum)?.let { byDescriptor[it] = enum }
            if (byDescriptor.isEmpty()) return@count emptyList()
            val found = ArrayList<Pair<KtExpression, EnumIntoSupertype>>()
            for (expression in declaration.collectDescendantsOfType<KtExpression>()) {
                val type = context.getType(expression) ?: continue
                val enumDescriptor = type.constructor.declarationDescriptor as? ClassDescriptor ?: continue
                val enum = byDescriptor[enumDescriptor] ?: continue
                val expected = context[BindingContext.EXPECTED_EXPRESSION_TYPE, expression] ?: continue
                if (org.jetbrains.kotlin.types.TypeUtils.noExpectedType(expected)) continue
                val face = expected.constructor.declarationDescriptor as? ClassDescriptor ?: continue
                if (face.kind != ClassKind.INTERFACE || isRuntimeOwned(face, declaration.project)) continue
                if (!org.jetbrains.kotlin.resolve.DescriptorUtils.isSubclass(enumDescriptor, face)) continue
                val faceName = emittedNameOfClassifier(face) ?: continue
                val enumName = enum.nativeName() ?: enum.name ?: continue
                found += expression to EnumIntoSupertype(enumName, faceName, type.isMarkedNullable)
            }
            found
        }

    /**
     * The places under [declaration] where a named OBJECT declared in source is read as a VALUE
     * ([KtoxLoweringPass.OBJECT_VALUE]), each with the object's declaration: its name (or a qualified `a.b.Name`) as an
     * argument, an initializer, an operand, a branch, a return, an extension's receiver. The receiver of a member of its
     * own is not one - the object answers its members itself - unless the member is one `Any` declares (`equals`,
     * `hashCode`, `toString`), which is asked of the value; nor is a type, the qualifier of a nested name, `Name::class`
     * or a callable reference. Empty without analysis.
     */
    fun objectValuesIn(
        declaration: org.jetbrains.kotlin.psi.KtDeclaration,
    ): List<Pair<KtExpression, org.jetbrains.kotlin.psi.KtObjectDeclaration>> =
        KtoxTiming.count("KtoxAnalysis.objectValuesIn") {
            val context = contextOf(declaration) ?: return@count emptyList()
            val found = ArrayList<Pair<KtExpression, org.jetbrains.kotlin.psi.KtObjectDeclaration>>()
            for (ref in declaration.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtNameReferenceExpression>()) {
                val target = context[BindingContext.REFERENCE_TARGET, ref] as? ClassDescriptor ?: continue
                if (target.kind != ClassKind.OBJECT || target.isCompanionObject) continue
                val objectDeclaration =
                    org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(target)
                        as? org.jetbrains.kotlin.psi.KtObjectDeclaration ?: continue
                if (objectDeclaration.isCompanion() || objectDeclaration.isObjectLiteral()) continue
                if (org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(
                        ref,
                        org.jetbrains.kotlin.psi.KtTypeReference::class.java,
                        org.jetbrains.kotlin.psi.KtImportDirective::class.java,
                        org.jetbrains.kotlin.psi.KtPackageDirective::class.java,
                    ) != null
                ) {
                    continue
                }
                val parent = ref.parent
                val value: KtExpression =
                    if (parent is org.jetbrains.kotlin.psi.KtQualifiedExpression && parent.selectorExpression === ref) parent else ref
                if (isObjectValuePosition(value, context)) found += value to objectDeclaration
            }
            found
        }

    private fun isObjectValuePosition(
        value: KtExpression,
        context: BindingContext,
    ): Boolean =
        when (val parent = value.parent) {
            is org.jetbrains.kotlin.psi.KtDoubleColonExpression -> parent.receiverExpression !== value
            is KtCallExpression -> parent.calleeExpression !== value
            is org.jetbrains.kotlin.psi.KtQualifiedExpression ->
                if (parent.receiverExpression !== value) {
                    true
                } else {
                    val call = parent.selectorExpression?.getResolvedCall(context)
                    when (call?.explicitReceiverKind) {
                        org.jetbrains.kotlin.resolve.calls.tasks.ExplicitReceiverKind.EXTENSION_RECEIVER,
                        org.jetbrains.kotlin.resolve.calls.tasks.ExplicitReceiverKind.BOTH_RECEIVERS,
                        -> true
                        org.jetbrains.kotlin.resolve.calls.tasks.ExplicitReceiverKind.DISPATCH_RECEIVER -> {
                            val member = call.resultingDescriptor as? org.jetbrains.kotlin.descriptors.CallableMemberDescriptor
                            val owner = member?.let { primaryRootOf(it).containingDeclaration as? ClassDescriptor }
                            owner != null && KotlinBuiltIns.isAny(owner)
                        }
                        else -> false
                    }
                }
            else -> true
        }

    /**
     * The emitted names of every INTERFACE [enum] implements that ktox emits - the ones it names, then theirs - and
     * none of the standard library's (`Comparable`, which every enum is). Empty without analysis.
     */
    fun emittedInterfacesOfEnum(enum: org.jetbrains.kotlin.psi.KtClass): List<String> =
        KtoxTiming.count("KtoxAnalysis.emittedInterfacesOfEnum") {
            val descriptor = classDescriptorOfDeclaration(enum) ?: return@count emptyList()
            val out = LinkedHashSet<String>()
            val queue = ArrayDeque(descriptor.typeConstructor.supertypes.toList())
            while (queue.isNotEmpty()) {
                val face = queue.removeFirst().constructor.declarationDescriptor as? ClassDescriptor ?: continue
                if (face.kind != ClassKind.INTERFACE || isRuntimeOwned(face, enum.project)) continue
                if (out.add(emittedNameOfClassifier(face) ?: continue)) queue.addAll(face.typeConstructor.supertypes)
            }
            out.toList()
        }

    /** The name a classifier ktox declares is emitted under: its `@NativeName`, else its own. */
    private fun emittedNameOfClassifier(classifier: ClassDescriptor): String? {
        val declaration =
            org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(classifier) as? KtClassOrObject
        return declaration?.let { it.nativeName() ?: it.name } ?: classifier.name.asString()
    }

    fun enumsAMemberReceiverCanBe(
        receiver: KtExpression,
        selector: KtExpression,
        enums: List<org.jetbrains.kotlin.psi.KtClass>,
    ): List<org.jetbrains.kotlin.psi.KtClass> =
        KtoxTiming.count("KtoxAnalysis.enumsAMemberReceiverCanBe") {
            if (enums.isEmpty()) return@count emptyList()
            val context = contextOf(selector) ?: return@count emptyList()
            val resolved = selector.resolvedCallMemo(context) ?: return@count emptyList()
            // A call through a value the receiver holds (`x.callback(3)`) reads a member before it calls one.
            val reached =
                (resolved as? org.jetbrains.kotlin.resolve.calls.model.VariableAsFunctionResolvedCall)?.variableCall
                    ?: resolved
            val descriptor = reached.resultingDescriptor
            if (descriptor.extensionReceiverParameter != null || descriptor.dispatchReceiverParameter == null) {
                return@count emptyList()
            }
            val type = typeOf(receiver) ?: return@count emptyList()
            enumsBeneath(type, enums, receiver.project)
        }

    /** The interfaces a collection is read through that do not say whether it is a list or a set. */
    private val EITHER_COLLECTIONS =
        setOf(
            "kotlin.collections.Iterable",
            "kotlin.collections.MutableIterable",
            "kotlin.collections.Collection",
            "kotlin.collections.MutableCollection",
        )

    /**
     * Whether a value of [type] is a collection that may be a list or a set for all the type says: `Iterable`,
     * `Collection` and their mutable twins, and a type parameter bounded by one of them and by nothing that says more.
     */
    private fun isEitherCollection(type: KotlinType): Boolean =
        when (val classifier = type.constructor.declarationDescriptor) {
            is ClassDescriptor -> classifier.fqNameSafe.asString() in EITHER_COLLECTIONS
            is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor ->
                classifier.upperBounds.any { isEitherCollection(it) } &&
                    classifier.upperBounds.all { bound ->
                        isEitherCollection(bound) || bound.constructor.declarationDescriptor?.let { !isCollectionInterface(it) } != false
                    }
            else -> false
        }

    /**
     * Whether [type] is a CLASS - not one of the standard library's own - that implements `Iterable`: the program's own,
     * or a library's (the runtime library's `asIterable()` view). Its values are objects that answer `iterator()`, never
     * the list a target's native collection functions walk by index.
     */
    private fun isClassIterable(type: KotlinType): Boolean {
        val classifier = type.constructor.declarationDescriptor as? ClassDescriptor ?: return false
        if (classifier.kind == ClassKind.INTERFACE) return false
        if (classifier.fqNameSafe.asString().let { it.startsWith("kotlin.") || it.startsWith("java.") }) return false
        return isCollectionInterface(classifier)
    }

    private fun isCollectionInterface(descriptor: org.jetbrains.kotlin.descriptors.ClassifierDescriptor): Boolean =
        (descriptor as? ClassDescriptor)?.let { owner ->
            (listOf(owner.defaultType) + org.jetbrains.kotlin.types.TypeUtils.getAllSupertypes(owner.defaultType)).any {
                (it.constructor.declarationDescriptor as? ClassDescriptor)?.fqNameSafe?.asString() == "kotlin.collections.Iterable"
            }
        } ?: false

    /**
     * The MEMBER of a collection interface that [selector] - a call, a name read after a dot or alone, or the `in` of
     * a containment test - reaches through a receiver that may be a list or a set for all its type says
     * ([isEitherCollection]): `add` on a `MutableCollection<T>`, `size` on a `Collection<T>`. Null for a member reached
     * through a type that says which it is, for a program's own class, and for an extension, which takes its receiver
     * as an argument and dispatches on nothing.
     *
     * A member is what the value's own class answers, so the call is dispatched where it runs; a target whose list and
     * set are one shape writes the list's, and one whose are two asks the value.
     */
    fun eitherCollectionMemberOf(selector: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.eitherCollectionMemberOf") {
            val context = contextOf(selector) ?: return@count null
            val resolved = selector.resolvedCallMemo(context) ?: return@count null
            if (resolved is org.jetbrains.kotlin.resolve.calls.model.VariableAsFunctionResolvedCall) return@count null
            val descriptor = resolved.resultingDescriptor as? CallableMemberDescriptor ?: return@count null
            if (descriptor.extensionReceiverParameter != null || descriptor.dispatchReceiverParameter == null) return@count null
            val declaredIn =
                org.jetbrains.kotlin.resolve.DescriptorUtils.unwrapFakeOverride(descriptor).containingDeclaration as? ClassDescriptor
                    ?: return@count null
            if (declaredIn.fqNameSafe.asString() !in EITHER_COLLECTIONS) return@count null
            val receiver = resolved.dispatchReceiver?.type ?: return@count null
            if (!isEitherCollection(receiver)) return@count null
            descriptor.name.asString()
        }

    /**
     * Whether [expression]'s type does not say what the value is, so that only the value can say what it is equal
     * to: `Any`, a type parameter, or a collection read through an interface that is neither a list's nor a set's
     * ([isEitherCollection]). A list held as `Any` is equal to a list of the same elements, and nothing in the type
     * says it is a list.
     */
    fun isOfNoSayingType(expression: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isOfNoSayingType") {
            val type = typeOf(expression) ?: return@count false
            when (val classifier = type.constructor.declarationDescriptor) {
                is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor -> true
                is ClassDescriptor -> KotlinBuiltIns.isAny(classifier) || isEitherCollection(type)
                else -> false
            }
        }

    /**
     * Whether `==` on a value of [expression]'s type is the VALUE's own `equals`, which the type does not name: what
     * [isOfNoSayingType] answers, and an interface or a class open to subclasses - a data class implementing a sealed
     * interface is equal by its properties and an object expression by its override, whatever type the comparison reads
     * them through. A type naming its own equality (a data class, an `equals` override) is the class comparer's, asked
     * first; a final class without one, an enum, an object, a function type and the HOST's types ([isHostType]) are
     * equal only to themselves.
     */
    fun equalityIsTheValuesOwn(expression: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.equalityIsTheValuesOwn") {
            typeOf(expression)?.let { asksTheValueForEquality(it, expression.project) } ?: false
        }

    /**
     * [equalityIsTheValuesOwn] asked of the ELEMENT type of [expression]'s type - its type argument [index], a list's or a
     * set's element and a map's key at 0 - for an element that is not itself a collection, whose contents decide
     * ([resolveElementDeepEqualityHelper]). `listOf<Event>(Click(1)).contains(Click(1))` is true in Kotlin.
     */
    fun elementEqualityIsTheValuesOwn(
        expression: KtExpression,
        index: Int = 0,
    ): Boolean =
        KtoxTiming.count("KtoxAnalysis.elementEqualityIsTheValuesOwn") {
            val argument = typeOf(expression)?.arguments?.getOrNull(index) ?: return@count false
            if (argument.isStarProjection) return@count false
            val element = argument.type
            if (isEitherCollection(element) || isMapType(element) || isCollectionTyped(element)) return@count false
            asksTheValueForEquality(element, expression.project)
        }

    private fun isCollectionTyped(type: KotlinType): Boolean =
        type.constructor.declarationDescriptor?.let { isCollectionInterface(it) } == true

    private fun asksTheValueForEquality(
        type: KotlinType,
        project: Project,
    ): Boolean =
        when (val classifier = type.constructor.declarationDescriptor) {
            is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor -> true
            is ClassDescriptor ->
                when {
                    KotlinBuiltIns.isAny(classifier) || isEitherCollection(type) -> true
                    type.isBuiltinFunctionalTypeOrSubtype || classifier is FunctionClassDescriptor -> false
                    classifier.kind == ClassKind.INTERFACE ->
                        !isCollectionInterface(classifier) && !isMapType(type) && !isHostType(classifier, project)
                    classifier.kind == ClassKind.CLASS ->
                        (classifier.modality != org.jetbrains.kotlin.descriptors.Modality.FINAL || declaresLibraryEquality(classifier, project)) &&
                            !isHostType(classifier, project)
                    else -> false
                }
            else -> false
        }

    /**
     * Whether [descriptor] is a class of a library ktox emitted (the runtime library's Uuid, another module's data class)
     * that declares an equality of its own: a data class, or an `equals` override in its chain. Its comparer is the
     * class's, which a program's own source does not name, so the value is asked for it. The runtime's own types (a
     * String, a number) keep the target's equality.
     */
    private fun declaresLibraryEquality(
        descriptor: ClassDescriptor,
        project: Project,
    ): Boolean {
        if (sourceOf(descriptor) != null || isRuntimeOwned(descriptor, project) || !isEmittedByKtox(descriptor, project)) return false
        if (descriptor.isData) return true
        val equals =
            descriptor.unsubstitutedMemberScope
                .getContributedFunctions(
                    org.jetbrains.kotlin.name.Name.identifier("equals"),
                    org.jetbrains.kotlin.incremental.components.NoLookupLocation.FROM_BACKEND,
                ).firstOrNull { it.valueParameters.size == 1 && KotlinBuiltIns.isNullableAny(it.valueParameters[0].type) } ?: return false
        val declaredIn = org.jetbrains.kotlin.resolve.DescriptorUtils.unwrapFakeOverride(equals).containingDeclaration as? ClassDescriptor
        return declaredIn != null && !KotlinBuiltIns.isAny(declaredIn)
    }

    /**
     * Whether [descriptor] is a type the HOST makes the values of - an engine's class (dota's `BaseNPC`, the engine's
     * `CDOTA_BaseNPC`), declared extern by a library and never emitted by ktox. Its values are the host's objects, each
     * equal only to itself; a program class under one declares no equality of its own (core refuses one that does).
     */
    private fun isHostType(
        descriptor: ClassDescriptor,
        project: Project,
    ): Boolean {
        if (sourceOf(descriptor) != null || isRuntimeOwned(descriptor, project) || isEmittedByKtox(descriptor, project)) return false
        return descriptor.isExternal || isDefinitionSuppressedClass(descriptor)
    }

    /**
     * A HOST type ([isHostType]) among [cls]'s supertypes, as its FQN, or null when it has none. A host type's values are
     * compared as the host's objects, by identity, wherever a comparison reads them through it.
     */
    fun hostSupertypeOf(cls: KtClassOrObject): String? =
        KtoxTiming.count("KtoxAnalysis.hostSupertypeOf") {
            val descriptor = classDescriptorOfDeclaration(cls) ?: return@count null
            org.jetbrains.kotlin.types.TypeUtils
                .getAllSupertypes(descriptor.defaultType)
                .mapNotNull { it.constructor.declarationDescriptor as? ClassDescriptor }
                .firstOrNull { isHostType(it, cls.project) }
                ?.fqNameSafe
                ?.asString()
        }

    /** Whether [expression]'s type is a SET's: `Set`, `MutableSet`, or a class that is one (`HashSet`, `LinkedHashSet`). */
    fun isSetTyped(expression: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isSetTyped") { typeOf(expression)?.let { isSetType(it) } ?: false }

    private fun isSetType(type: KotlinType): Boolean =
        (listOf(type) + org.jetbrains.kotlin.types.TypeUtils.getAllSupertypes(type)).any {
            (it.constructor.declarationDescriptor as? ClassDescriptor)?.fqNameSafe?.asString() == "kotlin.collections.Set"
        }

    /** Whether [expression]'s type is a `Map`: the built-in, a class under it, or a type parameter bounded by one. */
    fun isMapTyped(expression: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isMapTyped") { typeOf(expression)?.let { isMapType(it) } ?: false }

    /** Whether [expression]'s type is one a collection is CHANGED through: `MutableIterable`, `MutableCollection`. */
    fun isMutableCollection(expression: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isMutableCollection") {
            val type = typeOf(expression) ?: return@count false
            (listOf(type) + org.jetbrains.kotlin.types.TypeUtils.getAllSupertypes(type)).any {
                (it.constructor.declarationDescriptor as? ClassDescriptor)?.fqNameSafe?.asString() == "kotlin.collections.MutableIterable"
            }
        }

    /** Whether [expression]'s type says a collection and not whether it is a list or a set ([isEitherCollection]). */
    fun isEitherCollection(expression: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isEitherCollection") { typeOf(expression)?.let { isEitherCollection(it) } ?: false }

    /**
     * The expressions [selector]'s call hands to the STANDARD LIBRARY to READ as a collection - its extension receiver
     * and its arguments, where the callee declares the position `Iterable` or `Collection` - whose own type does not
     * say whether they are a list or a set. The callee walks what it is given, so each is handed over as the list of
     * its elements, in the order it answers them.
     *
     * A position the callee declares mutable, or as a type parameter, is one it writes to or answers back
     * (`toCollection`'s destination, `also`'s receiver), and keeps the value it was given.
     *
     * A SET handed as an argument to a call on what is no set is walked the same way: `list.removeAll(setOf(1))`
     * asks the list's own question of each element, and a target whose set is no list has no such question to ask.
     */
    fun eitherCollectionsReadBy(selector: KtExpression): List<KtExpression> =
        KtoxTiming.count("KtoxAnalysis.eitherCollectionsReadBy") {
            val context = contextOf(selector) ?: return@count emptyList()
            val resolved = selector.resolvedCallMemo(context) ?: return@count emptyList()
            val descriptor = resolved.resultingDescriptor.original
            if (!descriptor.fqNameSafe.asString().startsWith("kotlin.")) return@count emptyList()

            fun reads(declared: KotlinType?): Boolean =
                (declared?.constructor?.declarationDescriptor as? ClassDescriptor)?.fqNameSafe?.asString().let {
                    it == "kotlin.collections.Iterable" || it == "kotlin.collections.Collection"
                }

            // A value whose type does not say it is a list or a set - and one of a class of its own that is Iterable (a
            // program's, a sequence's asIterable()), which no native list function can read as its array.
            fun either(expression: KtExpression?): KtExpression? =
                expression?.takeIf { e -> typeOf(e)?.let { isEitherCollection(it) || isClassIterable(it) } == true }
            val onASet = (resolved.dispatchReceiver ?: resolved.extensionReceiver)?.type?.let { isSetType(it) } == true

            fun setGiven(expression: KtExpression?): KtExpression? =
                expression?.takeIf { e -> !onASet && typeOf(e)?.let { isSetType(it) } == true }
            val read = mutableListOf<KtExpression>()
            if (reads(descriptor.extensionReceiverParameter?.type)) {
                val receiver = resolved.extensionReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ExpressionReceiver
                either(receiver?.expression)?.let { read += it }
            }
            for ((parameter, argument) in resolved.valueArguments) {
                if (!reads(parameter.original.type)) continue
                for (given in argument.arguments) {
                    val expression = given.getArgumentExpression()
                    (either(expression) ?: setGiven(expression))?.let { read += it }
                }
            }
            read
        }

    /**
     * How an extension of the STANDARD LIBRARY that [selector] calls takes a receiver it was given IMPLICITLY, where
     * that receiver's type does not say whether it is a list or a set: "read" ([eitherCollectionsReadBy]), "walked"
     * ([eitherCollectionWalkedBy]) or "changed" ([eitherCollectionChangedBy]); null for any other call. The `this` a
     * lowering wrote for it is what takes the stamp.
     */
    fun eitherImplicitReceiverOf(selector: KtExpression): String? =
        KtoxTiming.count("KtoxAnalysis.eitherImplicitReceiverOf") {
            val context = contextOf(selector) ?: return@count null
            val resolved = selector.resolvedCallMemo(context) ?: return@count null
            val descriptor = resolved.resultingDescriptor.original
            if (!descriptor.fqNameSafe.asString().startsWith("kotlin.")) return@count null
            val given =
                resolved.extensionReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ImplicitReceiver ?: return@count null
            if (!isEitherCollection(given.type)) return@count null
            val declared = descriptor.extensionReceiverParameter?.type?.constructor?.declarationDescriptor ?: return@count null
            when (declared) {
                is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor -> {
                    val bounds = declared.upperBounds.mapNotNull { (it.constructor.declarationDescriptor as? ClassDescriptor)?.fqNameSafe?.asString() }
                    "walked".takeIf { bounds.any { it == "kotlin.collections.Iterable" || it == "kotlin.collections.Collection" } }
                }
                is ClassDescriptor ->
                    when (declared.fqNameSafe.asString()) {
                        "kotlin.collections.Iterable", "kotlin.collections.Collection" -> "read"
                        "kotlin.collections.MutableIterable", "kotlin.collections.MutableCollection" -> "changed"
                        else -> null
                    }
                else -> null
            }
        }

    /**
     * The receiver [selector]'s call hands to an extension of the STANDARD LIBRARY that walks it and ANSWERS IT BACK -
     * one declared on a type parameter bounded by `Iterable` or `Collection`: `onEach`, `onEachIndexed`, `ifEmpty` -
     * where the receiver's own type does not say whether it is a list or a set. Null for any other call.
     */
    fun eitherCollectionWalkedBy(selector: KtExpression): KtExpression? =
        KtoxTiming.count("KtoxAnalysis.eitherCollectionWalkedBy") {
            val context = contextOf(selector) ?: return@count null
            val resolved = selector.resolvedCallMemo(context) ?: return@count null
            val descriptor = resolved.resultingDescriptor.original
            if (!descriptor.fqNameSafe.asString().startsWith("kotlin.collections.")) return@count null
            val declared =
                descriptor.extensionReceiverParameter?.type?.constructor?.declarationDescriptor
                    as? org.jetbrains.kotlin.descriptors.TypeParameterDescriptor
                    ?: return@count null
            val bounds = declared.upperBounds.mapNotNull { (it.constructor.declarationDescriptor as? ClassDescriptor)?.fqNameSafe?.asString() }
            if (bounds.none { it == "kotlin.collections.Iterable" || it == "kotlin.collections.Collection" }) return@count null
            val receiver =
                (resolved.extensionReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ExpressionReceiver)?.expression
                    ?: return@count null
            receiver.takeIf { typeOf(it)?.let { type -> isEitherCollection(type) } == true }
        }

    /**
     * The receiver [selector]'s call hands to an extension of the STANDARD LIBRARY that CHANGES it - one declared on
     * `MutableCollection` or `MutableIterable`: `addAll(elements)`, `removeAll { }`, `retainAll { }` - where the
     * receiver's own type does not say whether it is a list or a set. Null for any other call.
     */
    fun eitherCollectionChangedBy(selector: KtExpression): KtExpression? =
        KtoxTiming.count("KtoxAnalysis.eitherCollectionChangedBy") {
            val context = contextOf(selector) ?: return@count null
            val resolved = selector.resolvedCallMemo(context) ?: return@count null
            val descriptor = resolved.resultingDescriptor.original
            if (!descriptor.fqNameSafe.asString().startsWith("kotlin.")) return@count null
            val declared =
                (descriptor.extensionReceiverParameter?.type?.constructor?.declarationDescriptor as? ClassDescriptor)
                    ?.fqNameSafe
                    ?.asString()
            if (declared != "kotlin.collections.MutableCollection" && declared != "kotlin.collections.MutableIterable") return@count null
            val receiver =
                (resolved.extensionReceiver as? org.jetbrains.kotlin.resolve.scopes.receivers.ExpressionReceiver)?.expression
                    ?: return@count null
            receiver.takeIf { typeOf(it)?.let { type -> isEitherCollection(type) } == true }
        }

    private fun sourceOf(descriptor: org.jetbrains.kotlin.descriptors.DeclarationDescriptor): org.jetbrains.kotlin.psi.KtAnnotated? {
        val declaration = org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(descriptor.original)
        return when (descriptor) {
            is org.jetbrains.kotlin.descriptors.FunctionDescriptor -> declaration as? org.jetbrains.kotlin.psi.KtNamedFunction
            is org.jetbrains.kotlin.descriptors.ClassDescriptor -> declaration as? org.jetbrains.kotlin.psi.KtClassOrObject
            else -> declaration as? org.jetbrains.kotlin.psi.KtAnnotated
        }
    }

    /** An EXTERN type: `@NativeName` on the class with the definition suppressed (not NORMAL). */
    private fun isDefinitionSuppressedClass(owner: org.jetbrains.kotlin.descriptors.ClassDescriptor): Boolean {
        sourceOf(owner)?.let { return it.isDefinitionSuppressed() }
        val annotation = owner.annotations.findAnnotation(NATIVE_NAME_FQN) ?: return false
        return transpileBehaviorOf(annotation) != "NORMAL"
    }

    private fun isLiteralReplaced(descriptor: org.jetbrains.kotlin.descriptors.DeclarationDescriptor): Boolean {
        sourceOf(descriptor)?.let { return it.replaceReferencesWithLiteral() != null }
        return descriptor.annotations.hasAnnotation(REPLACE_REFERENCES_WITH_LITERAL_FQN)
    }

    private fun hasNormalBehavior(descriptor: org.jetbrains.kotlin.descriptors.DeclarationDescriptor): Boolean {
        sourceOf(descriptor)?.let { return it.hasExplicitNormalBehavior() }
        val annotation = descriptor.annotations.findAnnotation(NATIVE_NAME_FQN) ?: return false
        return transpileBehaviorOf(annotation) == "NORMAL"
    }

    private fun nativeNameOf(descriptor: org.jetbrains.kotlin.descriptors.DeclarationDescriptor): String? {
        sourceOf(descriptor)?.let { return it.nativeName() }
        val annotation = descriptor.annotations.findAnnotation(NATIVE_NAME_FQN) ?: return null
        val value =
            annotation.allValueArguments[org.jetbrains.kotlin.name.Name.identifier("value")]
                as? org.jetbrains.kotlin.resolve.constants.StringValue ?: return null
        return value.value.trim().takeIf { it.isNotEmpty() }
    }

    private fun transpileBehaviorOf(annotation: org.jetbrains.kotlin.descriptors.annotations.AnnotationDescriptor): String? =
        (
            annotation.allValueArguments[org.jetbrains.kotlin.name.Name.identifier("transpileBehavior")]
                as? org.jetbrains.kotlin.resolve.constants.EnumValue
        )?.enumEntryName?.asString()

    /**
     * A member's parameter types as a name-safe suffix — `(index: Int)` → `_Int`, `(vararg
     * choices: Choice)` → `_VarargChoice`, `(text: () -> String)` → `_Fn0` — the spelling the
     * extension free face uses ([KtNamedFunction.parameterTypeSuffix]), so overloads read alike
     * on both faces. Empty for a member with no parameters.
     */
    private fun parameterSuffixOf(
        descriptor: org.jetbrains.kotlin.descriptors.CallableMemberDescriptor,
        withFunctionResults: Boolean = false,
    ): String =
        descriptor.valueParameters.joinToString("") { parameter ->
            val elementType = parameter.varargElementType
            val simple = (if (elementType != null) "Vararg" else "") + typeSuffixNameOf(elementType ?: parameter.type, withFunctionResults)
            if (simple.isEmpty()) "_" else "_$simple"
        }

    /**
     * The suffix [descriptor] carries among [peers], the declarations that would emit its name — itself included:
     * none when it is alone, its parameter types otherwise, and what each function parameter answers as well where
     * two of them read alike without it (`flatMap((T) -> Sequence<R>)` beside `flatMap((T) -> Iterable<R>)`). The
     * declaration side's rule ([KtoxResolution.extensionOverloadSuffix]), asked of descriptors.
     */
    private fun overloadSuffixAmong(
        descriptor: org.jetbrains.kotlin.descriptors.CallableMemberDescriptor,
        peers: List<org.jetbrains.kotlin.descriptors.CallableMemberDescriptor>,
    ): String {
        if (peers.size < 2) return ""
        val suffix = parameterSuffixOf(descriptor)
        val alike = peers.count { parameterSuffixOf(it) == suffix } > 1
        if (!alike) return suffix
        val withResults = parameterSuffixOf(descriptor, withFunctionResults = true)
        val stillAlike = peers.count { parameterSuffixOf(it, withFunctionResults = true) == withResults } > 1
        return if (stillAlike) receiverArgumentsSuffixOf(descriptor) + withResults else withResults
    }

    /** [KtNamedFunction.receiverArgumentsSuffix], asked of a descriptor. */
    private fun receiverArgumentsSuffixOf(descriptor: org.jetbrains.kotlin.descriptors.CallableMemberDescriptor): String =
        descriptor.extensionReceiverParameter
            ?.type
            ?.arguments
            .orEmpty()
            .joinToString("") { argument -> "_Of" + if (argument.isStarProjection) "" else typeSuffixNameOf(argument.type) }

    private fun typeSuffixNameOf(
        type: KotlinType,
        withFunctionResults: Boolean = false,
    ): String {
        // A typealias reads as the alias it was written with, the way the source text does.
        (type as? org.jetbrains.kotlin.types.AbbreviatedType)
            ?.abbreviation
            ?.constructor
            ?.declarationDescriptor
            ?.name
            ?.takeUnless { it.isSpecial }
            ?.let { return it.asString().filter { c -> c.isLetterOrDigit() || c == '_' } }
        if (type.isBuiltinFunctionalType) {
            val receiver = type.getReceiverTypeFromFunctionType()
            val parameters = type.getValueParameterTypesFromFunctionType()
            val result = if (withFunctionResults) typeSuffixNameOf(type.getReturnTypeFromFunctionType()) else ""
            return "Fn" + parameters.size + (if (receiver != null) "R" else "") + result
        }
        val name = type.constructor.declarationDescriptor?.name?.takeUnless { it.isSpecial }?.asString().orEmpty()
        return name.filter { it.isLetterOrDigit() || it == '_' }
    }

    private const val MAX_OVERRIDE_WALK = 32
    private val NATIVE_NAME_FQN = org.jetbrains.kotlin.name.FqName("com.isycat.ktox.annotations.NativeName")
    private val REPLACE_REFERENCES_WITH_LITERAL_FQN =
        org.jetbrains.kotlin.name.FqName("com.isycat.ktox.annotations.ReplaceReferencesWithLiteral")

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
                e.callableReference.resolvedCallMemo(context)?.resultingDescriptor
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
     * The type a PROPERTY reference reads where its value is a FUNCTION - `b::n`, `Cfg::scale`, `::made`, `::n` in a
     * class, each a `() -> T` that reads the property where it is called - by the frontend's binding. Null when the
     * reference names no property, names an EXTENSION property (whose getter's free face the emitters reach already),
     * is UNBOUND (`Type::prop`, [KtoxLoweringPass.rewriteUnboundMemberReferences]'s), or flows into a slot typed by
     * `kotlin.reflect`: a KProperty the program hands on as one (the layout DSL's `bind ::content`) stays the
     * reference it is. Null without analysis.
     */
    fun propertyReadOfReference(e: org.jetbrains.kotlin.psi.KtCallableReferenceExpression): PropertyReferenceRead? =
        KtoxTiming.count("KtoxAnalysis.propertyReadOfReference") {
            val context = contextOf(e) ?: return@count null
            val property =
                (
                    e.callableReference.resolvedCallMemo(context)?.resultingDescriptor
                        ?: context[BindingContext.REFERENCE_TARGET, e.callableReference]
                ) as? org.jetbrains.kotlin.descriptors.PropertyDescriptor ?: return@count null
            if (property.extensionReceiverParameter != null) return@count null
            val receiver = e.receiverExpression
            if (receiver != null &&
                context[BindingContext.DOUBLE_COLON_LHS, receiver] !is org.jetbrains.kotlin.types.expressions.DoubleColonLHS.Expression
            ) {
                return@count null
            }
            val slot = referenceSlotTypeOf(e, context)?.constructor?.declarationDescriptor
            if (slot != null && org.jetbrains.kotlin.resolve.DescriptorUtils.getFqName(slot).asString().startsWith("kotlin.reflect.")) {
                return@count null
            }
            PropertyReferenceRead(fqnOf(property.type))
        }

    /**
     * The type of the slot [e] fills: the type the frontend expected there, else the declared type of the property it
     * initializes, else the UNSUBSTITUTED type of the parameter it is an argument of (a callable reference argument is
     * resolved after its call, and its expected type is not always recorded). Null where nothing declares one.
     */
    private fun referenceSlotTypeOf(
        e: KtExpression,
        context: BindingContext,
        declaredFirst: Boolean = false,
    ): KotlinType? {
        if (!declaredFirst) context[BindingContext.EXPECTED_EXPRESSION_TYPE, e]?.let { return it }
        var outer: KtExpression = e
        while (outer.parent is org.jetbrains.kotlin.psi.KtParenthesizedExpression) outer = outer.parent as KtExpression
        val parent = outer.parent
        if (parent is org.jetbrains.kotlin.psi.KtProperty && parent.initializer === outer) {
            return parent.typeReference?.let { context[BindingContext.TYPE, it] }
        }
        val call = outer.getParentResolvedCall(context, true) ?: return null
        for ((parameter, argument) in call.valueArguments) {
            val fills =
                argument.arguments.any { valueArgument ->
                    org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(valueArgument.getArgumentExpression() ?: return@any false) === e
                }
            if (fills) return parameter.original.type
        }
        return if (declaredFirst) context[BindingContext.EXPECTED_EXPRESSION_TYPE, e] else null
    }

    /**
     * Whether [e] is a reference BOUND to a receiver the program computes - `mk()::twice`, `holder.box::n` - whose
     * value is the one the receiver had when the reference was made, and must be held from then: Kotlin evaluates a
     * bound reference's receiver once, where the reference stands. False for a receiver reading it again answers the
     * same ([isStableValue]), an unbound `Type::member`, and a reference flowing into a `kotlin.reflect` slot. False
     * without analysis.
     */
    fun referenceHoldsReceiver(e: org.jetbrains.kotlin.psi.KtCallableReferenceExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.referenceHoldsReceiver") {
            val receiver = e.receiverExpression ?: return@count false
            val context = contextOf(e) ?: return@count false
            if (context[BindingContext.DOUBLE_COLON_LHS, receiver] !is org.jetbrains.kotlin.types.expressions.DoubleColonLHS.Expression) {
                return@count false
            }
            val slot = referenceSlotTypeOf(e, context)?.constructor?.declarationDescriptor
            if (slot != null && org.jetbrains.kotlin.resolve.DescriptorUtils.getFqName(slot).asString().startsWith("kotlin.reflect.")) {
                return@count false
            }
            !isStableValue(receiver)
        }

    /**
     * Whether [property] answers the same at every read of one receiver: a `val`, not delegated, with no getter of its
     * own and no override that could have one (final), and no extension. A `var` or a `lateinit` may be reassigned.
     */
    private fun isFixedProperty(property: org.jetbrains.kotlin.descriptors.PropertyDescriptor): Boolean =
        !property.isVar &&
            !property.isDelegated &&
            property.extensionReceiverParameter == null &&
            property.modality == org.jetbrains.kotlin.descriptors.Modality.FINAL &&
            (property.getter?.isDefault ?: true)

    /**
     * Kotlin's own spelling of a java.util.Comparator combinator [call] binds, or null: `thenComparing` taking a
     * Comparator is `thenComparator` (which chains on a comparer, a lambda's or a value's alike), taking a key function
     * is `thenBy`, and so are `thenComparingInt` / `Long` / `Double`. The two-argument `thenComparing(key, comparator)`
     * and every other member answer null. Null without analysis.
     */
    fun kotlinComparatorCombinatorOf(call: KtCallExpression): String? =
        KtoxTiming.count("KtoxAnalysis.kotlinComparatorCombinatorOf") {
            val context = contextOf(call) ?: return@count null
            val descriptor = call.resolvedCallMemo(context)?.resultingDescriptor ?: return@count null
            val owner = (descriptor.containingDeclaration as? ClassDescriptor)?.fqNameSafe?.asString()
            if (owner != "java.util.Comparator") return@count null
            val parameter = descriptor.valueParameters.singleOrNull() ?: return@count null
            when (descriptor.name.asString()) {
                "thenComparing" ->
                    when (parameter.type.constructor.declarationDescriptor?.fqNameSafe?.asString()) {
                        "java.util.Comparator", "kotlin.Comparator" -> "thenComparator"
                        "java.util.function.Function" -> "thenBy"
                        else -> null
                    }
                "thenComparingInt", "thenComparingLong", "thenComparingDouble" -> "thenBy"
                else -> null
            }
        }

    /**
     * What a `java.util.TreeMap` / `java.util.TreeSet` constructor call builds, by the constructor the frontend bound:
     * a sorted map or set, empty, ordered by a comparator, or a copy - ordered naturally, or by the source's own
     * comparator where the overload taking a SORTED source was bound. Null for any other call, and without analysis.
     */
    fun sortedConstructionOf(call: KtCallExpression): SortedConstruction? =
        KtoxTiming.count("KtoxAnalysis.sortedConstructionOf") {
            val context = contextOf(call) ?: return@count null
            val constructor =
                call.resolvedCallMemo(context)?.resultingDescriptor as? org.jetbrains.kotlin.descriptors.ConstructorDescriptor
                    ?: return@count null
            val kind =
                when (constructor.constructedClass.fqNameSafe.asString()) {
                    "java.util.TreeMap" -> SortedConstruction.Kind.MAP
                    "java.util.TreeSet" -> SortedConstruction.Kind.SET
                    else -> return@count null
                }
            val parameters = constructor.valueParameters
            val argument =
                when {
                    parameters.isEmpty() -> SortedConstruction.Argument.NONE
                    parameters.size > 1 -> return@count null
                    else ->
                        when (parameters.single().type.constructor.declarationDescriptor?.fqNameSafe?.asString()) {
                            "java.util.Comparator", "kotlin.Comparator" -> SortedConstruction.Argument.COMPARATOR
                            "java.util.SortedMap", "java.util.SortedSet" -> SortedConstruction.Argument.SORTED_COPY
                            else -> SortedConstruction.Argument.COPY
                        }
                }
            SortedConstruction(kind, argument)
        }

    /**
     * Whether [reference] names Kotlin's `Unit` object itself. False without analysis.
     */
    fun isUnitObject(reference: org.jetbrains.kotlin.psi.KtSimpleNameExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isUnitObject") {
            val context = contextOf(reference) ?: return@count false
            val target =
                when (val bound = context[BindingContext.REFERENCE_TARGET, reference]) {
                    is org.jetbrains.kotlin.resolve.calls.util.FakeCallableDescriptorForObject -> bound.classDescriptor
                    else -> bound
                }
            target is ClassDescriptor && KotlinBuiltIns.isUnit(target.defaultType)
        }

    /**
     * Whether what [lambda] answers is a VALUE its caller holds: the function type of the slot it fills - the
     * parameter's own, unsubstituted (`map`'s `(T) -> R`), else the type it was expected to have - answers something
     * other than Unit, and the call it is passed to is itself read ([isValueRead]). False where the slot's function
     * answers Unit (`forEach`'s action), where the call's value nothing reads (`x?.let { log() }` as a statement, or as
     * the branch of a lambda that is one), and without analysis.
     */
    fun lambdaResultIsRead(lambda: org.jetbrains.kotlin.psi.KtLambdaExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.lambdaResultIsRead") {
            val context = contextOf(lambda) ?: return@count false
            val slot = referenceSlotTypeOf(lambda, context, declaredFirst = true) ?: return@count false
            if (!slot.isBuiltinFunctionalType || KotlinBuiltIns.isUnit(slot.getReturnTypeFromFunctionType())) return@count false
            var argument: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = lambda.parent
            if (argument is org.jetbrains.kotlin.psi.KtLabeledExpression) argument = argument.parent
            val call =
                when (argument) {
                    is org.jetbrains.kotlin.psi.KtLambdaArgument -> argument.parent as? KtCallExpression
                    is KtValueArgument -> argument.parent?.parent as? KtCallExpression
                    else -> return@count true
                } ?: return@count true
            valueRead(call, context, 0)
        }

    /**
     * Whether the value of [expression] is READ where it ends up: followed up through what only forwards it - its
     * parentheses or label, the safe or plain call it is the selector of, an elvis's right side, an `if`'s or a
     * `when`'s branch, a block's last statement, a `try`'s body - to what takes it (a local's initializer, an argument,
     * an operand, a receiver, a template's entry, an elvis's tested left side, a value-answering function's return or
     * expression body, a lambda's result its caller reads) or drops it (a statement, a block body's last statement, a
     * loop's body). The frontend's own flag says "used" for a lambda's last expression whatever the lambda's call is,
     * which is not transitive: `x?.let { when (m) { A -> y?.let { log() } } }` as a statement reads nothing. Where no
     * rule applies, the frontend's flag answers. False without analysis.
     */
    fun isValueRead(expression: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isValueRead") {
            valueRead(expression, contextOf(expression) ?: return@count false, 0)
        }

    private fun valueRead(
        expression: KtExpression,
        context: BindingContext,
        depth: Int,
    ): Boolean {
        if (depth > 64) return context[BindingContext.USED_AS_EXPRESSION, expression] == true
        return when (val parent = expression.parent) {
            is org.jetbrains.kotlin.psi.KtParenthesizedExpression, is org.jetbrains.kotlin.psi.KtLabeledExpression,
            is org.jetbrains.kotlin.psi.KtAnnotatedExpression,
            -> valueRead(parent as KtExpression, context, depth + 1)
            is org.jetbrains.kotlin.psi.KtQualifiedExpression ->
                parent.selectorExpression !== expression || valueRead(parent, context, depth + 1)
            is org.jetbrains.kotlin.psi.KtBinaryExpression ->
                when (parent.operationToken) {
                    org.jetbrains.kotlin.lexer.KtTokens.ELVIS -> parent.left === expression || valueRead(parent, context, depth + 1)
                    org.jetbrains.kotlin.lexer.KtTokens.EQ -> parent.right === expression
                    else -> true
                }
            is org.jetbrains.kotlin.psi.KtProperty -> parent.initializer === expression
            is KtValueArgument, is org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression,
            is org.jetbrains.kotlin.psi.KtIsExpression, is org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS,
            is org.jetbrains.kotlin.psi.KtThrowExpression,
            -> true
            is org.jetbrains.kotlin.psi.KtWhenEntry -> valueRead(parent.parent as KtExpression, context, depth + 1)
            is org.jetbrains.kotlin.psi.KtContainerNodeForControlStructureBody -> {
                val construct = parent.parent
                construct is org.jetbrains.kotlin.psi.KtIfExpression && valueRead(construct, context, depth + 1)
            }
            is org.jetbrains.kotlin.psi.KtBlockExpression -> {
                if (parent.statements.lastOrNull() !== expression) return false
                when (val holder = parent.parent) {
                    is org.jetbrains.kotlin.psi.KtFunctionLiteral ->
                        (holder.parent as? org.jetbrains.kotlin.psi.KtLambdaExpression)?.let { lambdaResultIsRead(it) } ?: false
                    is org.jetbrains.kotlin.psi.KtDeclarationWithBody -> false
                    is org.jetbrains.kotlin.psi.KtContainerNodeForControlStructureBody -> {
                        val construct = holder.parent
                        construct is org.jetbrains.kotlin.psi.KtIfExpression && valueRead(construct, context, depth + 1)
                    }
                    is org.jetbrains.kotlin.psi.KtWhenEntry -> valueRead(holder.parent as KtExpression, context, depth + 1)
                    is org.jetbrains.kotlin.psi.KtTryExpression -> valueRead(holder, context, depth + 1)
                    is org.jetbrains.kotlin.psi.KtCatchClause -> (holder.parent as? KtExpression)?.let { valueRead(it, context, depth + 1) } ?: false
                    is org.jetbrains.kotlin.psi.KtFinallySection -> false
                    else -> context[BindingContext.USED_AS_EXPRESSION, expression] == true
                }
            }
            is org.jetbrains.kotlin.psi.KtReturnExpression ->
                parent.getLabelName() != null ||
                    org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                        .getParentOfType(parent, org.jetbrains.kotlin.psi.KtNamedFunction::class.java, org.jetbrains.kotlin.psi.KtPropertyAccessor::class.java)
                        ?.let { answersAValue(it as org.jetbrains.kotlin.psi.KtDeclarationWithBody) } != false
            is org.jetbrains.kotlin.psi.KtDeclarationWithBody ->
                parent is org.jetbrains.kotlin.psi.KtFunctionLiteral || answersAValue(parent) != false
            else -> context[BindingContext.USED_AS_EXPRESSION, expression] == true
        }
    }

    /**
     * Whether [declaration] - a function or a property accessor - answers something other than Unit: what it returns
     * is a value its caller reads. Null without analysis.
     */
    fun answersAValue(declaration: org.jetbrains.kotlin.psi.KtDeclarationWithBody): Boolean? =
        KtoxTiming.count("KtoxAnalysis.answersAValue") {
            val context = contextOf(declaration) ?: return@count null
            val descriptor =
                try {
                    context[BindingContext.DECLARATION_TO_DESCRIPTOR, declaration] as? CallableDescriptor
                } catch (e: org.jetbrains.kotlin.resolve.lazy.NoDescriptorForDeclarationException) {
                    null
                } ?: return@count null
            val returns = descriptor.returnType ?: return@count null
            !KotlinBuiltIns.isUnit(returns)
        }

    /**
     * Whether reading [expr] again later answers what reading it now does: `this`, a function's or a lambda's
     * parameter, a `val` local, an object or an enum's entry, however qualified (`Suit.SPADES`), and a final `val`
     * property with no getter of its own read through such a value ([isFixedProperty]). A reference bound to such a
     * value may read it where it is called; any other receiver - a call, a `var`, a `lateinit` - is the value it had
     * when the reference was made, and must be held from then. False without analysis.
     */
    fun isStableValue(expr: KtExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isStableValue") {
            when (val value = org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(expr)) {
                is org.jetbrains.kotlin.psi.KtThisExpression -> true
                is org.jetbrains.kotlin.psi.KtNameReferenceExpression -> {
                    val context = contextOf(value) ?: return@count false
                    when (val target = context[BindingContext.REFERENCE_TARGET, value]) {
                        is org.jetbrains.kotlin.descriptors.ValueParameterDescriptor -> true
                        is org.jetbrains.kotlin.descriptors.impl.LocalVariableDescriptor -> !target.isVar
                        is ClassDescriptor -> true
                        is org.jetbrains.kotlin.resolve.calls.util.FakeCallableDescriptorForObject -> true
                        is org.jetbrains.kotlin.descriptors.PackageViewDescriptor -> true
                        is org.jetbrains.kotlin.descriptors.PropertyDescriptor -> isFixedProperty(target)
                        else -> false
                    }
                }
                // `Suit.SPADES`, `com.acme.Registry`: an object or an entry, named through what holds it.
                is org.jetbrains.kotlin.psi.KtDotQualifiedExpression -> {
                    val selector = value.selectorExpression as? org.jetbrains.kotlin.psi.KtNameReferenceExpression ?: return@count false
                    val context = contextOf(selector) ?: return@count false
                    val named = context[BindingContext.REFERENCE_TARGET, selector]
                    val fixed =
                        named is ClassDescriptor ||
                            named is org.jetbrains.kotlin.resolve.calls.util.FakeCallableDescriptorForObject ||
                            (named is org.jetbrains.kotlin.descriptors.PropertyDescriptor && isFixedProperty(named))
                    fixed && isStableValue(value.receiverExpression)
                }
                else -> false
            }
        }

    /**
     * Everything the lowering needs to REPLACE an unbound `Type::member` reference with the lambda
     * Kotlin defines it as — see [KtoxLoweringPass.rewriteUnboundMemberReferences].
     *
     * Deliberately answered for the standard library too, unlike [resolvedCallee] and
     * [extensionReceiverFqnOfReference]: those answer "what does this call site's own emission look
     * like", where a stdlib callable is not the function that gets called. This answers "what access
     * does this reference NAME", and the stdlib members are precisely the ones that must be lowered —
     * `String::isEmpty` has to become the read `it.isEmpty()` so the mapping fires (#253). Which of
     * the two a target is travels as [ReferenceTarget.standardLibrary], so the synthesized call
     * carries the callee only when its face is the callee's.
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
                e.callableReference.resolvedCallMemo(context)?.resultingDescriptor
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
                standardLibrary = isStandardLibrary(descriptor, e.project),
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
                        // The source declaration, as a call's callee carries it: what the unbound reference's
                        // synthesized call is routed by (an enum member lowered to a function taking the entry).
                        declaration =
                            org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(descriptor)
                                as? org.jetbrains.kotlin.psi.KtNamedFunction,
                        memberEmission =
                            (unwrapImportedFromObject(descriptor) as? FunctionDescriptor)
                                ?.let { memberEmissionOf(it, e.project) },
                        staticOwner = staticOwnerOf(unwrapImportedFromObject(descriptor), e.project),
                        owner = ownerOf(unwrapImportedFromObject(descriptor)),
                    ),
                isConstructor = descriptor is org.jetbrains.kotlin.descriptors.ConstructorDescriptor,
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
     * [ref]'s type as a TREE, the way [typeShapeOf] answers an expression's — for a decision about a DECLARED type,
     * which a data class's property makes before any value of it exists.
     */
    fun typeShapeOfTypeReference(ref: org.jetbrains.kotlin.psi.KtTypeReference): TypeShape? =
        KtoxTiming.count("KtoxAnalysis.typeShapeOfTypeReference") {
            val context = providers[ref.project]?.get()?.invoke(ref) ?: return@count null
            val type = context[BindingContext.TYPE, ref] ?: return@count null
            shapeOf(type)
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
    /**
     * Whether a `vararg` parameter's elements may be null - an element type that is nullable, or a type parameter
     * that may stand for one (`sequenceOf(vararg elements: T)`). Null without analysis.
     */
    fun varargMayHoldNull(param: org.jetbrains.kotlin.psi.KtParameter): Boolean? =
        KtoxTiming.count("KtoxAnalysis.varargMayHoldNull") {
            val context = providers[param.project]?.get()?.invoke(param) ?: return@count null
            val descriptor =
                context[BindingContext.VALUE_PARAMETER, param] as? org.jetbrains.kotlin.descriptors.ValueParameterDescriptor
                    ?: return@count null
            val element = descriptor.varargElementType ?: return@count false
            org.jetbrains.kotlin.types.TypeUtils.isNullableType(element)
        }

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

    /** Each REIFIED type parameter of [call]'s callee, in declaration order, with the type the call gives it. */
    /**
     * Whether [call] is to a CLASSPATH function with reified type parameters that a ktox library emitted - the runtime
     * library's `filterIsInstance<R>()` - which takes its type arguments' descriptors as a program's own reified
     * function does. False for the standard library's own, and without analysis.
     */
    fun callsReifiedFunctionKtoxEmitted(call: KtCallExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.callsReifiedFunctionKtoxEmitted") {
            val context = contextOf(call) ?: return@count false
            val descriptor = call.resolvedCallMemo(context)?.candidateDescriptor ?: return@count false
            descriptor.typeParameters.any { it.isReified } && sourceOf(descriptor) == null && isEmittedByKtox(descriptor, call.project)
        }

    fun reifiedTypeArgumentsOf(call: KtCallExpression): List<ReifiedTypeArgument>? =
        KtoxTiming.count("KtoxAnalysis.reifiedTypeArgumentsOf") {
            val context = contextOf(call) ?: return@count null
            val resolved = call.resolvedCallMemo(context) ?: return@count null
            val reified = resolved.candidateDescriptor.typeParameters.filter { it.isReified }
            if (reified.isEmpty()) return@count null
            reified.map { parameter ->
                val classifier = resolved.typeArguments[parameter]?.constructor?.declarationDescriptor
                ReifiedTypeArgument(
                    parameter.name.asString(),
                    classifier?.name?.takeUnless { it.isSpecial }?.asString(),
                    classifier is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor,
                )
            }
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
            val resolved = call.resolvedCallMemo(context) ?: return@count null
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
            val resolved = call.resolvedCallMemo(context) ?: return@count emptyList()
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
                    ?.getReferencedName() == org.jetbrains.kotlin.util.OperatorNameConventions.INVOKE.asString()
            ) {
                return@count null
            }
            val context = contextOf(call) ?: return@count null
            val descriptor = call.resolvedCallMemo(context)?.resultingDescriptor ?: return@count null
            if (descriptor.name != org.jetbrains.kotlin.util.OperatorNameConventions.INVOKE) return@count null
            if ((descriptor as? org.jetbrains.kotlin.descriptors.FunctionDescriptor)?.isOperator != true) {
                return@count null
            }
            val owner =
                descriptor.containingDeclaration as? org.jetbrains.kotlin.descriptors.ClassDescriptor
                    ?: return@count null
            // A FUNCTION TYPE carries `invoke` too, and calling one is already a plain call in every
            // target — rewriting it to `.invoke(…)` is a member read on something that has none.
            if (owner is FunctionClassDescriptor) return@count null
            owner.name.asString()
        }

    /**
     * Whether a call spelled `value(args)` — bare on a property or a local, or `recv.value(args)`
     * — is a MEMBER call of the program's own `operator fun invoke`: the value's class is one ktox
     * emits, so its transpiled table carries the method (and lua's `__call`). False for a
     * function type's invoke (a plain call in every target), for an explicit `.invoke(...)`
     * (already a method call), and for a value the ENGINE calls — an extern (definition-suppressed)
     * class or interface such as panorama's `DollarStatic` behind `$`, a class the runtime owns,
     * an `external` or literal-replaced invoke. Told by the descriptors, for a source class and a
     * classpath one alike: a library's handle class is as much a member call from its jar as from
     * its sources.
     */
    fun operatorInvokeIsMemberCall(call: KtCallExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.operatorInvokeIsMemberCall") {
            if ((call.calleeExpression as? org.jetbrains.kotlin.psi.KtNameReferenceExpression)
                    ?.getReferencedName() == org.jetbrains.kotlin.util.OperatorNameConventions.INVOKE.asString()
            ) {
                return@count false
            }
            val context = contextOf(call) ?: return@count false
            val resolved = call.resolvedCallMemo(context) ?: return@count false
            val descriptor = resolved.resultingDescriptor as? FunctionDescriptor ?: return@count false
            if (descriptor.name != org.jetbrains.kotlin.util.OperatorNameConventions.INVOKE || !descriptor.isOperator) {
                return@count false
            }
            val owner = descriptor.containingDeclaration as? ClassDescriptor ?: return@count false
            if (owner is FunctionClassDescriptor) return@count false
            if (isRuntimeOwned(owner, call.project) || isDefinitionSuppressedClass(owner)) return@count false
            if (descriptor.isExternal || isLiteralReplaced(descriptor)) return@count false
            // A value the ENGINE supplies — an `external` variable, an `externalSource()` binding,
            // a classpath `@NativeName` val (panorama's `$` typed by an interface's invoke) — is
            // the engine's callable whatever its declared type's invoke is.
            val variable =
                (resolved as? org.jetbrains.kotlin.resolve.calls.model.VariableAsFunctionResolvedCall)
                    ?.variableCall
                    ?.resultingDescriptor
            variable == null || !isEngineBinding(variable)
        }

    /**
     * Whether a VARIABLE's value comes from the engine rather than from a Kotlin expression: a
     * source declaration that is `external` or bound to `externalSource()`, or a classpath
     * declaration that is `external` or carries `@NativeName` — the binding idiom's marker, all a
     * compiled property keeps of it.
     */
    private fun isEngineBinding(variable: CallableDescriptor): Boolean {
        sourceOf(variable)?.let { return (it as? org.jetbrains.kotlin.psi.KtProperty)?.isExternalBinding() == true }
        return (variable as? org.jetbrains.kotlin.descriptors.MemberDescriptor)?.isExternal == true ||
            nativeNameOf(variable) != null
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
     * `Any`'s members ([overridesAnyMember]) are excluded: Kotlin delegates none of them — a
     * delegating wrapper prints as itself, not as what it wraps. A same-named overload the
     * supertype declares (`toString(prefix: String)`) is forwarded like any other member.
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
                .filterIsInstance<CallableMemberDescriptor>()
                .filter { it.visibility.isPublicAPI }
                .filterNot { overridesAnyMember(it) }
                .mapNotNull { descriptorAsDelegatedMember(it, entry.project) }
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
                getValueIsStandardPropertyDelegate = isStandardPropertyDelegateMember(getValue, property.project),
                delegateIsMap = context.getType(delegate)?.let { isMapType(it) } == true,
                valueTypeText = renderType(descriptor.type),
                factory =
                    factoryCall
                        ?.resolvedCallMemo(context)
                        ?.resultingDescriptor
                        ?.let { delegatesFactoryOf(it, property.project) },
                provideDelegateFqn = provideDelegate?.fqNameSafe?.asString(),
                provideDelegateIsSourceDeclared =
                    org.jetbrains.kotlin.resolve.DescriptorToSourceUtils
                        .descriptorToDeclaration(provideDelegate ?: getValue)
                        is org.jetbrains.kotlin.psi.KtNamedFunction,
                providedTypeText = provideDelegate?.returnType?.let { renderType(it) },
                providedTypeFqn = provideDelegate?.returnType?.let { fqnOf(it) },
            )
        }

    /**
     * Whether [reference] - the `in` of `key in map`, or the name in `map.contains(key)` - is bound to the standard
     * library's `contains` of a MAP, which asks for a KEY (`operator fun <K, V> Map<out K, V>.contains(key: K)`). A
     * collection's `contains` has the same name and asks for an element.
     */
    fun isMapKeyTest(reference: org.jetbrains.kotlin.psi.KtSimpleNameExpression): Boolean =
        KtoxTiming.count("KtoxAnalysis.isMapKeyTest") {
            val context = contextOf(reference) ?: return@count false
            val resolved = reference.resolvedCallMemo(context) ?: return@count false
            val descriptor = resolved.resultingDescriptor.original
            if (descriptor.fqNameSafe.asString() != "kotlin.collections.contains") return@count false
            descriptor.extensionReceiverParameter?.type?.let { isMapType(it) } == true
        }

    /**
     * Whether [type] is a `kotlin.collections.Map` — the built-in itself, any class under it (a
     * `MutableMap`, the JDK's `HashMap` behind its alias, a program class implementing it), or a
     * type parameter bounded by one — by the built-in's own descriptor and the subclass relation,
     * never by the type's spelling.
     */
    private fun isMapType(type: KotlinType): Boolean {
        val map = type.builtIns.map
        fun underMap(candidate: KotlinType): Boolean =
            (candidate.constructor.declarationDescriptor as? ClassDescriptor)
                ?.let { org.jetbrains.kotlin.resolve.DescriptorUtils.isSubclass(it, map) } == true
        return underMap(type) || org.jetbrains.kotlin.types.TypeUtils.getAllSupertypes(type).any(::underMap)
    }

    /**
     * Which `kotlin.properties.Delegates` factory [descriptor] is — `observable`, `vetoable`,
     * `notNull` — told by the standard library's own `Delegates` object (resolved in the
     * declaring module) owning the member; null for any other callable, a program's own
     * `Delegates.observable` included.
     */
    private fun delegatesFactoryOf(
        descriptor: CallableDescriptor,
        project: Project,
    ): DelegatesFactory? {
        val callee = unwrapImportedFromObject(descriptor).original
        val owner = callee.containingDeclaration as? ClassDescriptor ?: return null
        if (!isStandardLibrary(owner, project)) return null
        val delegates = owner.module.findClassAcrossModuleDependencies(DELEGATES_ID) ?: return null
        if (!org.jetbrains.kotlin.resolve.DescriptorUtils.isSubclass(owner, delegates)) return null
        return when (callee.name.asString()) {
            "observable" -> DelegatesFactory.OBSERVABLE
            "vetoable" -> DelegatesFactory.VETOABLE
            "notNull" -> DelegatesFactory.NOT_NULL
            else -> null
        }
    }

    private val DELEGATES_ID =
        org.jetbrains.kotlin.name.ClassId(
            org.jetbrains.kotlin.name.FqName("kotlin.properties"),
            org.jetbrains.kotlin.name.Name.identifier("Delegates"),
        )

    private fun descriptorAsDelegatedMember(
        descriptor: CallableMemberDescriptor,
        project: Project,
    ): DelegatedMember? {
        val returnType = descriptor.returnType ?: return null
        return DelegatedMember(
            name = descriptor.name.asString(),
            isProperty = descriptor is org.jetbrains.kotlin.descriptors.PropertyDescriptor,
            isMutable = (descriptor as? org.jetbrains.kotlin.descriptors.PropertyDescriptor)?.isVar == true,
            // The supertype's slot space, `Any`'s members included: a forwarder is synthesized under
            // the plain name, and `toString(prefix)` beside `toString()` is the emitted class's own
            // `toString` answering a call it was never meant for.
            overloaded = (descriptor as? FunctionDescriptor)?.let { memberEmissionOf(it, project) }?.overloaded == true,
            emission = (descriptor as? FunctionDescriptor)?.let { memberEmissionOf(it, project) },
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

    /** Whether [type], or any type argument in it, is an intersection (a type Kotlin infers but cannot spell). */
    private fun containsIntersection(type: KotlinType): Boolean =
        type.constructor is org.jetbrains.kotlin.types.IntersectionTypeConstructor ||
            type.arguments.any { !it.isStarProjection && containsIntersection(it.type) }

    /**
     * A type as the SIMPLE-named source text a forwarder declares it with — `List<Move>?`, `T`.
     *
     * Simple, not qualified, for the reason [ReferenceTarget] gives: a synthesized subtree is not
     * analyzable, so its declared types are what every downstream consumer reads, and every one of
     * them normalizes a declared type to its simple name. Type ARGUMENTS are kept because the
     * collection routing tells `List<String>` from `List<Char>` by nothing else.
     */
    private fun renderType(type: KotlinType): String {
        // An intersection spells as one of its members every value of it converts to: the CLASS among them where there
        // is one (`Shape & Colored` is a Shape), else an interface that is no platform's own (`Named & Colored`). One of
        // the platform's interfaces alone (`Comparable<*> & Serializable`, what `listOf(1, "a")` infers) is an Any: a
        // static target has no runtime type by those names, and an Any is what the values are.
        (type.constructor as? org.jetbrains.kotlin.types.IntersectionTypeConstructor)?.let { intersection ->
            val members = intersection.supertypes
            val member =
                members.firstOrNull {
                    (it.constructor.declarationDescriptor as? ClassDescriptor)?.kind == org.jetbrains.kotlin.descriptors.ClassKind.CLASS
                } ?: members.firstOrNull { !isPlatformType(it) }
            val nullable = if (type.isMarkedNullable || members.all { it.isMarkedNullable }) "?" else ""
            return (member?.let { renderType(it).removeSuffix("?") } ?: "Any") + nullable
        }
        val descriptor = type.constructor.declarationDescriptor
        // A map's entry keeps its owner's name, `Map.Entry`: alone, `Entry` names no type a target maps (a program's own
        // nested class is named flat, as the targets hoist it).
        val name =
            when (descriptor?.fqNameSafe?.asString()) {
                "kotlin.collections.Map.Entry" -> "Map.Entry"
                "kotlin.collections.MutableMap.MutableEntry" -> "MutableMap.MutableEntry"
                else -> descriptor?.name?.takeUnless { it.isSpecial }?.asString() ?: "Any"
            }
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

    /** Whether [type]'s classifier is the platform's own (`kotlin.Comparable`, `java.io.Serializable`). */
    private fun isPlatformType(type: KotlinType): Boolean {
        val fqn = type.constructor.declarationDescriptor?.fqNameSafe?.asString() ?: return true
        return fqn.startsWith("kotlin.") || fqn.startsWith("java.")
    }

    private fun fqnOf(type: KotlinType): String? {
        val descriptor = type.constructor.declarationDescriptor ?: return null
        if (descriptor.name.isSpecial) return null
        // A type parameter bounded by a standard CONTAINER (`C : MutableCollection<in T>`) names values that are one:
        // what is read of them and done to them is the container's, and the bound is the type every decision asks for.
        // Any other type parameter answers its own name, since erasure leaves nothing else.
        if (descriptor is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor) {
            val container =
                descriptor.upperBounds.firstNotNullOfOrNull { bound ->
                    (bound.constructor.declarationDescriptor as? ClassDescriptor)
                        ?.fqNameSafe
                        ?.asString()
                        ?.takeIf { it.startsWith("kotlin.collections.") || it == "kotlin.sequences.Sequence" || it == "kotlin.Array" }
                }
            if (container != null) return if (type.isMarkedNullable) "$container?" else container
        }
        val fqn = descriptor.fqNameSafe.asString()
        if (fqn.isEmpty() || fqn.contains('<')) return null
        return if (type.isMarkedNullable) "$fqn?" else fqn
    }

    /**
     * [expr]'s type as a TREE — the classifier, whether it is nullable, and every type argument the same way.
     *
     * [typeFqnOf] answers the classifier alone, which is all receiver routing needs; a decision about the VALUES a type
     * holds needs the arguments too, because `List<DOTATeam>` and `List<String>` print differently and only the argument
     * says which is which. A star projection and a type the classpath does not resolve answer null in [TypeShape.arguments];
     * a type parameter answers its own name with [TypeShape.isTypeParameter] set, since erasure leaves nothing else.
     */
    fun typeShapeOf(expr: KtExpression): TypeShape? =
        KtoxTiming.count("KtoxAnalysis.typeShapeOf") {
            // A lowering that writes an expression stamps what it answers ([SYNTHESIZED_TYPE]); the frontend never saw
            // the node, and the next rewrite has to know its type as much as an emitter does.
            expr.getUserData(SYNTHESIZED_TYPE)?.let { stamped ->
                return@count TypeShape(stamped.removeSuffix("?"), nullable = stamped.endsWith("?"))
            }
            typeOf(expr)?.let { shapeOf(it) }
        }

    /**
     * Whether a container-typed [expr] holds values that can be NULL — the element of a List, Set, Array or
     * Iterable, the VALUE of a Map. Null when analysis cannot say, and false for anything that is not one of those.
     *
     * A target whose collection cannot represent a null needs to know which collections have to: a lua table has no
     * nil slot at all, so a `List<T?>` is stored with a sentinel and read back through it, while a `List<T>` stays
     * exactly what it was. Kotlin's own `Map.get` answers `V?` whatever the map holds, so the question is the
     * RECEIVER's value type and never the read's own.
     */
    fun heldValueIsNullable(expr: KtExpression): Boolean? =
        KtoxTiming.count("KtoxAnalysis.heldValueIsNullable") {
            val shape = typeShapeOf(expr) ?: return@count null
            if (shape.fqn != "kotlin.Array" && !shape.fqn.startsWith("kotlin.collections.")) return@count false
            // The value a container holds is its LAST type argument in every one of them: T of List<T> and Array<T>,
            // V of Map<K, V>.
            (shape.arguments.lastOrNull() ?: return@count null).nullable
        }

    /**
     * Whether the value [expr]'s container holds MAY BE NULL: its last type argument is nullable, a star, or a type
     * parameter whose bound admits a null - `List<T>` in `fun <T> f(xs: List<T>)` holds whatever the caller's list
     * holds, nulls included. [heldValueIsNullable] answers for a type MARKED nullable only. Null when unknown.
     */
    fun heldValueMayBeNull(expr: KtExpression): Boolean? =
        KtoxTiming.count("KtoxAnalysis.heldValueMayBeNull") {
            if (expr.getUserData(SYNTHESIZED_TYPE) != null) return@count heldValueIsNullable(expr)
            val type = typeOf(expr) ?: return@count null
            val shape = shapeOf(type) ?: return@count null
            if (shape.fqn != "kotlin.Array" && !shape.fqn.startsWith("kotlin.collections.")) return@count false
            val held = type.arguments.lastOrNull() ?: return@count null
            held.isStarProjection || org.jetbrains.kotlin.types.TypeUtils.isNullableType(held.type)
        }

    private fun shapeOf(type: KotlinType): TypeShape? {
        // An intersection (`listOf(1, "a", null)` holds `{Comparable<*>? & Serializable?}`) names no classifier: to a
        // container's reader it is an Any, nullable when every member is (the intersection itself is not marked).
        // "Unknown" left lua's null in such a list unboxed.
        if (type.constructor is org.jetbrains.kotlin.types.IntersectionTypeConstructor) {
            return TypeShape(
                fqn = "kotlin.Any",
                nullable = org.jetbrains.kotlin.types.TypeUtils.isNullableType(type),
                arguments = emptyList(),
                isTypeParameter = false,
                isEnum = false,
                sourceDeclared = false,
            )
        }
        val descriptor = type.constructor.declarationDescriptor ?: return null
        if (descriptor.name.isSpecial) return null
        val isTypeParameter = descriptor is org.jetbrains.kotlin.descriptors.TypeParameterDescriptor
        val fqn = if (isTypeParameter) descriptor.name.asString() else descriptor.fqNameSafe.asString()
        if (fqn.isEmpty() || fqn.contains('<')) return null
        return TypeShape(
            fqn = fqn,
            nullable = type.isMarkedNullable,
            arguments = type.arguments.map { if (it.isStarProjection) null else shapeOf(it.type) },
            isTypeParameter = isTypeParameter,
            isEnum = (descriptor as? ClassDescriptor)?.kind == ClassKind.ENUM_CLASS,
            sourceDeclared =
                isTypeParameter ||
                    org.jetbrains.kotlin.resolve.DescriptorToSourceUtils.descriptorToDeclaration(descriptor) != null,
        )
    }

    /**
     * The FQN of the callable [reference] resolves to, as the declaration it ultimately comes from names it:
     * `kotlin.Enum.name` for the `name` of any enum (the enum's own member is a fake override of it),
     * `kotlin.io.println`, `kotlin.collections.joinToString`.
     *
     * A lowering that must know it is looking at ONE specific standard-library or built-in member cannot ask by name:
     * a program's own `name` property, `toString()` on any class and an extension called `entries` all spell the same.
     * Null when [reference] is outside the analyzed tree, or resolves to something other than a callable.
     */
    fun resolvedCallableFqn(reference: org.jetbrains.kotlin.psi.KtSimpleNameExpression): String? =
        KtoxTiming.count("KtoxAnalysis.resolvedCallableFqn") {
            val context = contextOf(reference) ?: return@count null
            val target = context[BindingContext.REFERENCE_TARGET, reference] as? CallableDescriptor ?: return@count null
            val declared =
                (target as? org.jetbrains.kotlin.descriptors.CallableMemberDescriptor)
                    ?.let { org.jetbrains.kotlin.resolve.DescriptorUtils.unwrapFakeOverride(it) }
                    ?: target
            declared.fqNameSafe.asString().takeIf { it.isNotEmpty() }
        }
}

/**
 * A type as [KtoxAnalysis.typeShapeOf] answers it: the classifier's FQN (or a type parameter's name), whether the type
 * is nullable, and its type arguments, each the same shape (null for a star projection or an unresolved argument).
 */
data class TypeShape(
    val fqn: String,
    val nullable: Boolean,
    val arguments: List<TypeShape?> = emptyList(),
    val isTypeParameter: Boolean = false,
    /**
     * Whether the classifier is declared in the SOURCES being transpiled, rather than on the classpath. What such a
     * type does — its `toString` included — is ktox's to emit and a lowering's to change; a classpath type's is not.
     */
    val sourceDeclared: Boolean = true,
    /**
     * Whether the classifier is an ENUM. Kotlin prints one by its entry's NAME, whatever value the target holds for
     * the entry, and only the frontend's classifier tells an enum from any other class.
     */
    val isEnum: Boolean = false,
)

/**
 * The name(s) a class MEMBER function is emitted and called under — see
 * [KtoxAnalysis.memberEmissionOf] for the rule. Stamped on the declaration
 * ([KtoxLoweringPass.DECLARED_MEMBER_EMISSION]) and carried by every [ResolvedCallee] the
 * frontend binds to a member, so the declaration and every call face spell one name.
 */
data class MemberEmission(
    /** The Kotlin name the member was declared with. */
    val kotlinName: String,
    /** The emitted name: the root's `@NativeName` or Kotlin name, plus [suffix]. */
    val name: String,
    /** The overload suffix inside [name] (`_Int`), empty for an uncontested base name. */
    val suffix: String,
    /** The other roots' emitted names an override answers to as well — each distinct from [name]. */
    val aliases: List<String>,
    /** Whether another function of the same Kotlin name shares the member's slot space. */
    val overloaded: Boolean,
) {
    /** Whether a call face has to take [name] over the by-name route: the slot is contested or renamed. */
    val routesByFrontend: Boolean
        get() = overloaded || name != kotlinName || aliases.isNotEmpty()
}

/**
 * The free face a TOP-LEVEL EXTENSION function emits under — see
 * [KtoxAnalysis.extensionEmissionOf]. Carried by every [ResolvedCallee] the frontend binds to
 * one, so a call to a classpath extension is routed by the same facts its declaration emitted
 * under, with no dependence on a marker the library's source file carried: [name] is the Kotlin
 * name the face is built on, [receiverBase] the receiver as it was written (a typealias as
 * written — what lua prefixes with, and what tells a built-in receiver, whose prefix is each
 * language's own), [receiverClassifier] the classifier it expands to (what JS prefixes with),
 * [receiverPrefix] the class prefix the declaration side composed for a class receiver (the
 * receiver class's `@NativeName`, else [receiverBase]; null for a built-in receiver), and
 * [suffix] the overload suffix (`_Int`) it carries beside a same-named peer on the same
 * receiver, empty for a lone one.
 */
data class ExtensionEmission(
    val name: String,
    val receiverBase: String,
    val receiverClassifier: String,
    val receiverPrefix: String?,
    val suffix: String,
)

/**
 * The ACCESSOR faces of a CLASSPATH program property, from its descriptor — see
 * [KtoxAnalysis.boundPropertyOf]: [getter] is the name a READ calls (`getLabel`) when the
 * library emitted an accessor for it — a non-default getter or a delegate — and null when the
 * read is the field; [setter] the same for a WRITE. Stamped on the selector a
 * bare read is respelled onto ([KtoxLoweringPass.RESOLVED_PROPERTY]), since that node is
 * synthesized and the binding cannot be asked of it.
 */
data class BoundProperty(
    val getter: String?,
    val setter: String?,
)

/**
 * The table a STATIC member is called on — see [KtoxAnalysis.staticOwnerOf]. [name] is the class
 * whose companion declares the member, or the object itself; [instanceLike] marks an object with
 * supertypes, whose members dispatch colon (#152) and cannot take the dotted stamp.
 * [declaration] is that class's or object's SOURCE declaration — the identity a "called from
 * inside the object itself" question compares against, since two objects can share a simple name
 * (`Outer.Util` beside `Util`) — or null for a classpath owner.
 */
data class StaticOwner(
    val name: String,
    val isCompanion: Boolean,
    val instanceLike: Boolean,
    val declaration: KtClassOrObject? = null,
    /** Whether the owner is the HOST's (an engine's object: [KtoxAnalysis.isHostOwner]): its members are its methods. */
    val hostMade: Boolean = false,
)

/** What a `TreeMap` / `TreeSet` construction builds ([KtoxAnalysis.sortedConstructionOf]). */
data class SortedConstruction(
    val kind: Kind,
    val argument: Argument,
) {
    enum class Kind { MAP, SET }

    /** Its one argument: none, the comparator it orders by, a source copied in natural order, or a SORTED source
     * whose own comparator orders the copy. */
    enum class Argument { NONE, COMPARATOR, COPY, SORTED_COPY }
}

/** What a property reference reads where its value is a function: the property's type ([KtoxAnalysis.propertyReadOfReference]). */
data class PropertyReferenceRead(
    val typeFqn: String?,
)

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
    /**
     * Whether the target is the standard library's ([KtoxAnalysis.isStandardLibrary]) — lowered
     * to the runtime's own helper, whose face is not the Kotlin declaration's, so the synthesized
     * call carries no [callee] stamp.
     */
    val standardLibrary: Boolean,
    val callArity: Int,
    val isProperty: Boolean,
    val receiverTypeFqn: String?,
    val valueParameterTypeFqns: List<String?>,
    /** The element type of a TRAILING vararg parameter — the type of every slot past the declared ones. */
    val varargElementTypeFqn: String?,
    val callee: ResolvedCallee,
    /** Whether the reference names a CONSTRUCTOR (`::Pt`): a call of it builds an instance of [targetFqn]'s class. */
    val isConstructor: Boolean = false,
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
    /** Whether another function of the supertype's slot space shares the name ([MemberEmission.overloaded]). */
    val overloaded: Boolean,
    val hasExtensionReceiver: Boolean,
    val typeText: String,
    val parameters: List<DelegatedParameter>,
    val typeParameterNames: List<String>,
    /** The name(s) a function member is emitted and called under; null for a property. */
    val emission: MemberEmission? = null,
)

/** A `kotlin.properties.Delegates` factory, told by its descriptor — see [KtoxAnalysis.propertyDelegateOf]. */
enum class DelegatesFactory {
    OBSERVABLE,
    VETOABLE,
    NOT_NULL,
}

/** See [KtoxAnalysis.propertyDelegateOf]. */
data class PropertyDelegateTarget(
    /** The delegate EXPRESSION's type — the classifier that picks the lowering arm. */
    val delegateTypeFqn: String?,
    val getValueFqn: String,
    val setValueFqn: String?,
    /** Whether the bound `getValue` is a declaration THIS source set emits — anything else is compiled code no target carries. */
    val getValueIsSourceDeclared: Boolean,
    /**
     * Whether the bound `getValue` is a member of one of the standard library's property-delegate
     * interfaces — `ReadOnlyProperty`, `ReadWriteProperty`, what the `Delegates` factories build
     * ([KtoxAnalysis.isStandardPropertyDelegateMember]). Only the three direct factories inline;
     * every other such delegate is refused, loudly, as one whose instance identity no
     * per-property lowering carries.
     */
    val getValueIsStandardPropertyDelegate: Boolean = false,
    /**
     * Whether the delegate EXPRESSION's type is a `Map` — the built-in, any class under it, a type
     * parameter bounded by one ([KtoxAnalysis.isMapType]) — the classifier of the map-backed arm.
     */
    val delegateIsMap: Boolean = false,
    /**
     * The property's own type as the SIMPLE-named source text the synthesized members are DECLARED
     * with — the [KtoxAnalysis.renderType] convention the delegation forwarders use, and
     * load-bearing twice over: `val x by Const("a")` writes no type down at all (downstream
     * consumers read the declared type), and the holder's declared type is the only thing keeping a
     * custom delegate's `getValue` off the stdlib map routing.
     */
    val valueTypeText: String,
    /**
     * The `kotlin.properties.Delegates` factory the delegate EXPRESSION calls DIRECTLY (`by
     * Delegates.observable(...)`, bare, dot-qualified or import-aliased — the descriptor's own
     * identity, [KtoxAnalysis.delegatesFactoryOf]) — the classifier for the factory inlinings,
     * which are only sound on a direct call: the call's instance is anonymous and unnameable, so
     * no second property can share its state. Null for any other shape (a stored delegate, a SAM
     * literal, a non-call expression, a program's own factory).
     */
    val factory: DelegatesFactory?,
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
