package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtExpression

/**
 * A value converted to a `fun interface` — a SAM conversion: a lambda, an anonymous function, a callable reference or
 * any other function value passed where the interface is expected, or the argument of the interface's SAM
 * constructor (`Command { … }`).
 *
 * Kotlin makes an OBJECT of it. The interface's one abstract [method] runs the function, and everything else a value
 * of the interface answers — the interface's other members, `is`, identity — is the object's. So a call through the
 * interface (`command.run(…)`) is an ordinary method call whether the value came from a lambda or from a class that
 * implements the interface. The lowering stamps each conversion ([KtoxLoweringPass.SAM_CONVERSION]); a language
 * renders the object ([KtExpressionTranspiler.samConversion]).
 */
data class SamConversion(
    /** The interface's FQN. */
    val interfaceFqn: String,
    /** The name the interface is emitted under. */
    val interfaceName: String,
    /** The name the abstract method is emitted and called under — the name its call sites spell. */
    val method: String,
    /** The abstract method's parameter count. */
    val parameterCount: Int,
    /**
     * The index of the method's vararg parameter when it is its last, or -1. The method takes those arguments
     * listed; the function takes them as ONE array, as its parameter's type says. A vararg that is not the last
     * parameter is packed into that array by every call, and is no vararg here.
     */
    val varargIndex: Int,
    /** The interface and every interface it extends that is emitted, by emitted name: the object's `is` answers. */
    val interfaces: List<String>,
    /** The interface's source declaration; null for a classpath interface. */
    val declaration: KtClass?,
    /**
     * Whether the interface (or one it extends) has members with a body besides `Any`'s: the object carries them
     * too, materialized as an implementor's are ([unprovidedInterfaceDefaults] of [declaration]). Only a source
     * interface can have them — core refuses a conversion to a classpath one that does.
     */
    val defaultMembers: Boolean,
    /** The interface's type arguments at the conversion (`Check<Int>`'s `Int`), rendered; empty for a plain one. */
    val typeArguments: List<String> = emptyList(),
)

/**
 * A `fun interface` value handed to a NATIVE callee — one whose definition ktox does not emit, so the engine or host
 * calls what it receives. A host calls a FUNCTION, so the value is handed over as its [method] bound to it
 * ([KtExpressionTranspiler.samHandoff]).
 */
data class SamHandoff(
    /** The name the interface's abstract method is emitted under. */
    val method: String,
)

/**
 * [rendered], the language's rendering of [e], as the value core decided it is: a named object's instance
 * ([KtoxLoweringPass.OBJECT_VALUE]), a native call's one value
 * ([KtoxLoweringPass.NATIVE_CALL_VALUE]), rounded to a Float ([KtoxLoweringPass.FLOAT_PRECISION]), converted to a
 * `fun interface` object ([KtoxLoweringPass.SAM_CONVERSION]), handed to a native as a function
 * ([KtoxLoweringPass.SAM_HANDOFF]), read out of a lateinit property checked ([KtoxLoweringPass.LATEINIT_READ]),
 * entering a slot typed by a supertype of its enum ([KtoxLoweringPass.ENUM_INTO_SUPERTYPE]), put into or taken out of
 * a container slot that can hold a null ([KtoxLoweringPass.NULL_SLOT_WRITE], [KtoxLoweringPass.NULL_SLOT_READ]), and
 * asked for a member where it may be an enum's entry ([KtoxLoweringPass.ENUM_ENTRY_RECEIVER]).
 *
 * Every expression-position rendering goes through this: [KtExpressionTranspiler.asExpression] does, and a language
 * that overrides it must too (LanguageModulesApplyCoreStampsTest holds them to it).
 */
fun KtExpressionTranspiler.withValueStamps(
    e: KtExpression,
    rendered: String,
    context: TranspilerContext,
): String {
    e.getUserData(KtoxLoweringPass.NULL_BOUNDARY)?.let { nullBoundary(it, e, context) }
    // A named object read as a value is its instance, which the transpiler that declares it may give another face.
    val instance =
        e.getUserData(KtoxLoweringPass.OBJECT_VALUE)?.let { declaration ->
            context.findObjectTranspilerOverride(declaration)?.transpileObjectValue(rendered, declaration, context)
        } ?: rendered
    // Kotlin's Unit, read as a value: the object itself, or what an expression of type Unit answers once evaluated.
    val unitObject = if (e.getUserData(KtoxLoweringPass.UNIT_OBJECT) == true) unitObject(e, context) else instance
    val native = if (e.getUserData(KtoxLoweringPass.NATIVE_CALL_VALUE) == true) nativeCallValue(unitObject, e, context) else unitObject
    val single = if (e.getUserData(KtoxLoweringPass.UNIT_VALUE) == true) unitValue(native, e, context) else native
    // An ASSIGNMENT or a STEP carries the stamp for the value it STORES, which is inside the statement the language
    // writes for it, not around it — rounding here would wrap the assignment itself.
    val storesRatherThanAnswers =
        (
            e is org.jetbrains.kotlin.psi.KtBinaryExpression &&
                e.operationToken in org.jetbrains.kotlin.lexer.KtTokens.ALL_ASSIGNMENTS
        ) ||
            (
                e is org.jetbrains.kotlin.psi.KtUnaryExpression &&
                    (
                        e.operationToken == org.jetbrains.kotlin.lexer.KtTokens.PLUSPLUS ||
                            e.operationToken == org.jetbrains.kotlin.lexer.KtTokens.MINUSMINUS
                    )
            )
    // A lateinit property's read is checked: Kotlin throws for one before the property's first assignment.
    val assigned = e.getUserData(KtoxLoweringPass.LATEINIT_READ)?.let { transpileLateinitRead(single, it) } ?: single
    val rounded =
        if (!storesRatherThanAnswers && e.getUserData(KtoxLoweringPass.FLOAT_PRECISION) != null) {
            roundedToFloat(assigned, e, context)
        } else {
            assigned
        }
    val converted = e.getUserData(KtoxLoweringPass.SAM_CONVERSION)?.let { samConversion(rounded, it, e, context) } ?: rounded
    val handed = e.getUserData(KtoxLoweringPass.SAM_HANDOFF)?.let { samHandoff(converted, it, e, context) } ?: converted
    // An enum's value entering a slot typed by a supertype of the enum is what answers that supertype for the entry.
    val entered = e.getUserData(KtoxLoweringPass.ENUM_INTO_SUPERTYPE)?.let { enumIntoSupertype(handed, it, e, context) } ?: handed
    // A slot is the LAST thing a value passes through on its way in, and the first on its way out.
    val opened = if (e.getUserData(KtoxLoweringPass.NULL_SLOT_READ) == true) readFromASlot(entered, e, context) else entered
    val held = if (e.getUserData(KtoxLoweringPass.NULL_SLOT_WRITE) == true) heldInASlot(opened, e, context) else opened
    // And a member's receiver that may be an enum's entry is what answers for the entry.
    val answering = e.getUserData(KtoxLoweringPass.ENUM_ENTRY_RECEIVER)?.let { enumEntrySelf(held, it, e, context) } ?: held
    // A set a call or an operator answers is a set by its type, which a target that cannot tell by the value marks.
    val marked = if (e.getUserData(KtoxLoweringPass.SET_ANSWERED) == true) answeredSet(answering, e, context) else answering
    // A collection read through a type that does not say whether it is a list or a set is read as a list.
    return if (e.getUserData(KtoxLoweringPass.EITHER_COLLECTION_VALUE) == true) eitherCollectionAsList(marked, e, context) else marked
}

/** The SAM conversions and native handoffs among one call's arguments — see [KtoxAnalysis.samArgumentsOf]. */
data class SamArguments(
    val conversions: Map<KtExpression, SamConversion>,
    val handoffs: Map<KtExpression, SamHandoff>,
    /** Whether the call IS a SAM constructor (`Command { }`, `Comparator { a, b -> }`): its value is its one converted argument. */
    val constructorCall: Boolean = false,
)
