package com.isycat.ktox.core

import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassLiteralExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiFactory
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtSuperExpression
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtUnaryExpression
import org.jetbrains.kotlin.psi.psiUtil.containingClassOrObject
import org.jetbrains.kotlin.psi.typeRefHelpers.setReceiverTypeReference
import kotlin.reflect.full.memberProperties
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.jvm.javaField

/**
 * The PSI LOWERING pass — rewritten-PSI-as-IR. Core resolves `@NativeName` (via [KtoxResolution],
 * emission-free) and REWRITES the tree before any language module sees it, so the source name no longer
 * exists downstream: a language module cannot get the wrong name because it isn't there. Language modules
 * render; they never resolve ("a language module should never know something by two names").
 *
 * Increment 2 (current): DOT/SAFE-CALL CALLEE renames — `recv.func(args)` whose callee resolves to an
 * explicit `@NativeName` (receiver-scoped, overload-aware) gets its callee identifier physically replaced
 * with the final name. Only USE sites are rewritten, never declarations (declarations keep their
 * annotations for other files' resolution).
 *
 * Hostile names: a final name that isn't a plain identifier is emitted as a BACKTICK-quoted identifier
 * (`` `$foo` `` — `getReferencedName()` strips the ticks). Dotted (`ktox_math.min`) and call-form
 * (`"GetFoo()"`) names cannot be identifier leaves at all — they are left to the structural-rewrite
 * increment and continue to flow through core's resolved-name pass-through in the meantime.
 *
 * Still ahead (see the design mandate): accessor→call structure rewrite, bare-call/constructor renames,
 * enum/value-class/identity classification tags, stdlib/scope-function tags.
 */
/**
 * A member of a supertype that an ENUM answers for its entries ([KtoxLoweringPass.ENUM_ENTRY_MEMBERS]): the [names] a
 * call through the supertype reaches it under (its emission's, and every alias), and the [function] that answers, which
 * takes the entry - the enum's own member, moved out of the enum.
 */
/**
 * How an enum whose entries are CONSTRUCTED is built ([KtoxLoweringPass.ENUM_CONSTRUCTION]): the properties it [stored]
 * for each entry - its constructor's and its body's alike, each a value-keyed table the enum's emission declares empty -
 * and, for each entry in the order they are declared, the function that constructs it and what the entry gives it.
 */
class EnumConstruction(
    val stored: List<String>,
    val entries: List<EnumEntryConstruction>,
)

/**
 * One entry's construction: the [initializer] - a function taking the entry, then the parameters of the constructor the
 * entry is built through - and the [arguments] the entry gives those parameters, in their order, null where it takes
 * the parameter's default.
 */
class EnumEntryConstruction(
    val entry: String,
    val initializer: KtNamedFunction,
    val arguments: List<KtExpression?>,
)

class EnumEntryMember(
    val names: List<String>,
    /** The enum's own function, moved out of the enum. */
    val function: KtNamedFunction? = null,
    /** A default the enum takes from an interface, which the enum's emission declares a function for. */
    val inherited: EnumInheritedDefault? = null,
    /** The function an own getter property is read through (`Kind_weight`), which takes the entry. */
    val getter: String? = null,
    /** The property the enum stores that the member reads, out of the enum's value-keyed table of it. */
    val constructorProperty: String? = null,
    /** Whether the member WRITES [constructorProperty] - a `var`'s setter, given the value - rather than reads it. */
    val writes: Boolean = false,
)

/**
 * An interface's DEFAULT that an enum takes: the enum answers it with a function of its own taking the entry, which
 * runs the interface's. [interfaceName] and [member] are the emitted names of the interface and of the member on it;
 * [enumName], [kotlinName] and [suffix] are what a language composes the function's name from, exactly as it composes
 * the name of the enum's own members ([freeName] is the composed name for a language that takes core's).
 */
class EnumInheritedDefault(
    val interfaceName: String,
    val member: String,
    val enumName: String,
    val kotlinName: String,
    val suffix: String,
    val freeName: String,
    /** Whether the member is a property's getter, which takes no argument. */
    val isGetter: Boolean,
)

/** An enclosing local or parameter an object literal reads: its name, whether it is a `var`, and its type's Kotlin spelling. */
data class CapturedLocal(
    val name: String,
    val isVar: Boolean,
    val type: String,
)

/**
 * The enum [this] is a getter-only BODY property of - `val gravity: Double get() = ...`, no storage - whether
 * [KtoxLoweringPass] has moved it out as an extension on the enum yet or not; null for any other property.
 */
internal fun KtProperty.enumOfGetterProperty(): KtClass? {
    getUserData(KtoxLoweringPass.ENUM_GETTER_PROPERTY)?.let { return it }
    val enum = (parent as? org.jetbrains.kotlin.psi.KtClassBody)?.parent as? KtClass ?: return null
    if (!enum.isEnum()) return null
    val lowerable =
        !isVar &&
            initializer == null &&
            delegate == null &&
            receiverTypeReference == null &&
            getter?.bodyExpression != null &&
            !hasModifier(org.jetbrains.kotlin.lexer.KtTokens.ABSTRACT_KEYWORD)
    return enum.takeIf { lowerable }
}

class KtoxLoweringPass(
    private val resolution: KtoxResolution,
    /**
     * Whether an FQN has a transpiled artifact anywhere in the program (its own module or a
     * classpath jar bundling transpiled output) — the language transpiler's symbol index
     * answers it. Such a classifier has runtime identity; one without is opaque to every
     * runtime check (see [warnUncheckedOpaqueSafeCast]).
     */
    private val hasEmittedSymbol: (String) -> Boolean = { false },
    /**
     * The words the target this tree is lowered FOR reserves — what a top-level function or property renames for
     * (a local renames for every target's, [KotlinMetadata.RESERVED_LOCAL_NAMES]). The language's file transpiler
     * names its own set; the union is only a default.
     */
    private val reservedTopLevelNames: Set<String> = KotlinMetadata.RESERVED_LOCAL_NAMES,
    /**
     * The words the target reserves for a MEMBER's name - what a program member (a function, a property, a constructor
     * `val`) declared with one respells for (`name_`). Empty for a target that can name a member anything (lua spells a
     * reserved one with brackets, JS allows any property name); C++ names its keywords.
     */
    private val reservedMemberNames: Set<String> = emptySet(),
) {
    companion object {
        /**
         * The binary operators whose RIGHT operand runs only when the left says so — the boundary
         * [hoistExpressionJumpElvis] refuses to lift a jump elvis across.
         */
        private val CONDITIONAL_RIGHT_OPERANDS =
            setOf(
                org.jetbrains.kotlin.lexer.KtTokens.ANDAND,
                org.jetbrains.kotlin.lexer.KtTokens.OROR,
                org.jetbrains.kotlin.lexer.KtTokens.ELVIS,
            )

        /** Kotlin's synthetic enum-statics property, lowered to the `values()` call (#209). */
        private const val ENUM_ENTRIES = "entries"

        /**
         * The parameters [rewriteUnboundMemberReferences] synthesizes for a `Type::member` lambda:
         * the receiver the call site supplies as its first argument, then one per remaining slot.
         */
        private const val UNBOUND_RECEIVER = "__ktox_r"
        private const val UNBOUND_ARG = "__ktox_a"

        /**
         * The statement [spliceBodyPlaceholder] replaces with a Delegates callback's MOVED body,
         * and the expression the vetoable gate replaces — placeholders in synthesized accessor
         * templates, never in an emitted tree.
         */
        private const val BODY_PLACEHOLDER = "__ktox_body"
        private const val GATE_PLACEHOLDER = "__ktox_gate"

        /**
         * The callee's SOURCE name, stamped on a [KtCallExpression] when the lowering renames its callee
         * to the final target name. CORE-INTERNAL resolution metadata: classpath/JVM type inference must
         * keep keying on the source name (the JVM method is `getHero`, not `GetHero`). Language modules
         * never read this — they see only the final name in the tree.
         */
        val SOURCE_CALLEE_NAME: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.source.calleeName")

        /**
         * The callee this call RESOLVES to — the frontend's own overload-resolution answer, stamped
         * on every call BEFORE the lowering renames anything (afterwards the callee no longer names
         * a function the binding context can be asked about).
         *
         * Read ahead of every name-based callee lookup, none of which can choose between same-named
         * overloads: they took whichever the module index yielded first (#210).
         */
        val RESOLVED_CALLEE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<ResolvedCallee> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.callee")

        /**
         * What a WILDCARD import (`import pkg.*`) brings into this file: every top-level declaration of that package
         * the file references, as the frontend bound them — on the import directive, each with the declaring file's
         * name. A wildcard names no file, and a target that loads modules by name has to know which of the
         * package's files the import stands for; asked of the import alone there is no answer, and a module reached
         * only through the wildcard loaded only when something else had required it.
         */
        val WILDCARD_IMPORT_TARGETS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<List<WildcardImportTarget>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.wildcardImportTargets")

        /**
         * The enum a top-level extension function was a MEMBER of before [lowerEnumMemberFunctions] moved it out.
         * Its free face was named when it left the enum, from the member's own emission, so a call site in any
         * file, lowered before or after the enum's, names the same function.
         */
        val ENUM_MEMBER_OWNER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<KtClass> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.enumMember.owner")

        /**
         * Whether the frontend bound this call — or named-infix operation — to a STANDARD LIBRARY
         * function ([KtoxAnalysis.resolvesToStandardLibrary]), stamped in the same pre-pass as
         * [RESOLVED_CALLEE], which carries nothing for such a callee. The lowering IS that function,
         * so nothing a by-name walk turns up for the site — a same-named extension of the user's on a
         * receiver the walk could not tell apart, the compiled `kotlin.ranges` or `kotlin.math`
         * declaration an explicit import reaches, a non-invokable member of the name — is a claim
         * against it.
         */
        val STANDARD_LIBRARY_CALLEE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.standardLibraryCallee")

        /**
         * On a [STANDARD_LIBRARY_CALLEE] call bound to a TOP-LEVEL function (declared in a package, taking no extension
         * receiver, so no receiver explicit or implicit is part of it): that package, `kotlin.io` for `println`,
         * `kotlin.math` for `sqrt`. A target whose runtime provides each package in a scope of its own reaches it there.
         */
        val STANDARD_LIBRARY_TOP_LEVEL: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.standardLibraryTopLevel")

        /**
         * The accessor faces of the CLASSPATH program property a bare read or write was bound to
         * ([KtoxAnalysis.boundPropertyOf]), carried onto the selector the lowering respells it on
         * (`this.name`): that node is synthesized, so the binding cannot be asked of it, and the
         * qualified-access resolution ([KtoxResolution.resolveMemberPropertyAccess]) reads the
         * stamp where it reads the binding for a selector the source spelled.
         */
        val RESOLVED_PROPERTY: org.jetbrains.kotlin.com.intellij.openapi.util.Key<BoundProperty> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.property")

        /**
         * How this call reaches its IMPLICIT receiver ([KtoxAnalysis.implicitReceiverBindingOf]),
         * stamped in the same pre-pass as [RESOLVED_CALLEE] and for the same reason. The lowering
         * spells the receiver Kotlin chose — `this.` for a receiver lambda's or an extension's own,
         * nothing for the enclosing class's (the emitters' `self:`) or for a callee with none —
         * where it used to ask by name which declaration in scope happens to declare the callee.
         */
        val IMPLICIT_RECEIVER_BINDING: org.jetbrains.kotlin.com.intellij.openapi.util.Key<ImplicitReceiverBinding> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.implicitReceiverBinding")

        /**
         * The declaration whose `this` a SYNTHESIZED this-expression names — the OUTER class or
         * object the lowering spelled a bare member call's receiver as (`this@Outer.name(...)`,
         * the owner of [IMPLICIT_RECEIVER_BINDING]), by identity. The emitters render it as their
         * own receiver when the declaration they emit IS that one, else as the alias the enclosing
         * object expression captured it under ([CAPTURED_OUTER_THIS]).
         */
        val THIS_TARGET: org.jetbrains.kotlin.com.intellij.openapi.util.Key<KtClassOrObject> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.thisTarget")

        /**
         * The outer declarations whose `this` an OBJECT EXPRESSION's members reach through
         * ([THIS_TARGET]), stamped on the literal: its emission captures each one where the object
         * is created — an upvalue of the outer receiver, named [KtExpressionTranspiler.outerThisAlias]
         * — for the members' bodies to call through, where the object's own receiver has taken
         * the language's `self`/`this`.
         */
        val CAPTURED_OUTER_THIS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<List<KtClassOrObject>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.capturedOuterThis")

        /**
         * The OUTER class of a lowered inner class (the type of its `__ktox_outer` parameter), on the class. A target
         * that reads a translation unit in order declares the outer ahead of the inner class and defines the inner
         * class's members after the outer, which they dereference.
         */
        val INNER_CLASS_OUTER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.innerClassOuter")

        /**
         * `Regex(pattern[, option])` and `pattern.toRegex([option])`, on the call: the runtime's Regex value. The value
         * is the options as flags ("" for none): `i` IGNORE_CASE, `m` MULTILINE, `s` DOT_MATCHES_ALL, `L` LITERAL -
         * the ones every target's engine has; any other RegexOption is refused.
         */
        val REGEX_VALUE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.regexValue")

        /**
         * A call of kotlin.random's `Random(seed)`, on the call: a seeded Random, which every target's runtime answers
         * with Kotlin's XorWow sequence for the seed. A program's own `Random(...)` is not stamped.
         */
        val SEEDED_RANDOM: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.seededRandom")

        /**
         * A bare `Random` naming kotlin.random's default Random (`val r: Random = Random`, `xs.shuffled(Random)`,
         * `Random.nextInt()`), on the reference: the target's default Random object, which answers what a seeded one does.
         * lua and JS route a call on it (`Random.nextInt()`) before they render the receiver.
         */
        val DEFAULT_RANDOM: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.defaultRandom")

        /**
         * An expression the frontend types as a Sequence, on it: the receiver of a lazy chain step. A target that keeps
         * a sequence as an object of its own (lua's KtoxSequence) calls that object's methods on it, where its list
         * helpers walk an array part the object does not have.
         */
        val SEQUENCE_VALUE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.sequenceValue")

        /**
         * A `data object` that declares no toString of its own, on the declaration: the name it prints, as Kotlin
         * generates it (`Tick`). The emitters give the object that toString.
         */
        val DATA_OBJECT_NAME: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.dataObjectName")

        /**
         * The EXTENSION PROPERTY a `::name` reference binds
         * ([KtoxAnalysis.extensionPropertyOfReference]), stamped in the same pre-pass as
         * [RESOLVED_CALLEE]: a property reference is a read of the getter, and an extension
         * property's getter is a free face the emitters render receiver first — the member
         * expansion (`self:p(...)`) is a nil method.
         */
        val REFERENCE_EXTENSION_PROPERTY: org.jetbrains.kotlin.com.intellij.openapi.util.Key<ExtensionPropertyReference> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.referenceExtensionProperty")

        /**
         * The EXTENSION RECEIVER TYPE FQN a bound `recv::member` reference RESOLVES to — present
         * only when the frontend bound the reference to an extension, stamped in the same pre-pass
         * and for the same reason as [RESOLVED_CALLEE].
         *
         * A reference has no argument list, so the `::class`-argument gate that keeps a
         * member-colliding extension off a MEMBER call site has nothing to read; the expansion took
         * the member every time (#213).
         */
        val REFERENCE_EXTENSION_RECEIVER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.referenceExtensionReceiver")

        /**
         * The class whose STRUCTURAL comparer decides an `==`/`!=`, stamped in the same pre-pass as
         * [RESOLVED_CALLEE] and for the same reason: the answer is a question about the operands'
         * declared TYPES, and the lowerings below rewrite operands into synthesized locals the binding
         * context knows nothing about.
         *
         * A destructured lambda parameter is the shape that found this — `.filter { (_, a, b) -> a != b }`
         * over a list of Triples lost both operands' types to the componentN rewrite, so a hand-written
         * `equals` was emitted and never called, and the comparison fell back to identity: two snapshots
         * of one unchanged wire value compared UNEQUAL, and the shop rebuilt every card on every push.
         */
        val STRUCTURAL_EQUALITY_CLASS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.structuralEqualityClass")

        /**
         * On an `==`/`!=` whose operands' types do not say what the values are - `Any`, a type parameter, a
         * collection read through `Collection` or `Iterable` ([resolveComparesValuesOfNoSayingType]), stamped in the
         * same pre-pass as [STRUCTURAL_EQUALITY_CLASS]. The value's own `equals` decides, so the target asks the
         * values: two lists are equal by their elements, two sets by their members, two instances by their class's
         * comparer.
         */
        val EQUALITY_OF_ANY: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.equalityOfAny")

        /**
         * On a `+`, `-`, `+=` or `-=` of a collection of the standard library: the PARAMETER the frontend bound the
         * right operand to - `element`, `elements`, `key`, `keys`, `pair`, `pairs`, `map` - which names the overload.
         * The operator does not: `listOfSets + setOf(3)` adds ONE element that is a set, `xs + setOf(3)` adds the
         * elements of one, and a target that read the overload off the operand's type took the first apart
         * ([takesElements] reads it). Carried over by a lowering that writes the operator for a named call.
         */
        val OPERATOR_OPERAND: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.operatorOperand")

        /**
         * Beside [OPERATOR_OPERAND] where the operand is ONE element: whether that element may be a collection or an
         * array when the program runs - its type names one, or rules none out (`Any`, a type parameter). A target
         * whose own way of adding an element takes a collection apart (JS's `concat`) keeps that way for the elements
         * that cannot be one.
         */
        /**
         * Beside [OPERATOR_OPERAND]: what the operator answers, in type-reference shape, where Kotlin WIDENED the element
         * type past the left operand's ([KtoxAnalysis.widenedOperatorType]) - `listOf(setOf(1)) + setOf(3)` is a
         * List<Any>. A statically typed target builds that type, not the left operand's.
         */
        val OPERATOR_RESULT_TYPE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.operatorResultType")

        val OPERAND_MAY_BE_COLLECTION: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.operandMayBeCollection")

        /**
         * Beside [OPERATOR_OPERAND]: the RECEIVER the operator's overload is declared on, by its simple name - `Set`
         * (whose `+` answers a set), `Map`, `Sequence`, and `Iterable`, `Collection`, `Array` and the primitive
         * arrays (whose `+` answers a list or an array). With it a target needs no opinion of its own about what the
         * left operand is, nor about whether a String on either side makes the `+` a concatenation:
         * `names + name` adds a String to a list.
         */
        val OPERATOR_RECEIVER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.operatorReceiver")

        /**
         * Whether an `==`/`!=` compares operands that may be NULL, stamped in the same pre-pass as
         * [STRUCTURAL_EQUALITY_CLASS] and for the same reason — see [comparesNullableOperands] for the
         * rule and for what a language without a Kotlin-shaped `==` has to render instead.
         */
        /**
         * CHAR ARITHMETIC, classified from the operand types: "charPlus" (`Char + Int` → Char),
         * "charMinus" (`Char - Int` → Char), "charDiff" (`Char - Char` → Int) or "charRange" (`Char..Char`, a
         * CharRange) on a binary; "inc" or "dec" on a Char's `++`/`--`.
         *
         * A Char is a one-character string in both targets, so the operator itself cannot run on it:
         * lua raised "attempt to perform arithmetic on string", and JS answered NaN for a difference
         * and "a1" for a sum — the second silently, and `c++` turned the Char into NaN the same way. Which of
         * the kinds it is depends on the operand types, which is a resolution question; how each target spells
         * the answer is not.
         */
        val CHAR_ARITHMETIC: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.charArithmetic")

        /**
         * A function value converted to a `fun interface` object — see [SamConversion]. On the converted argument
         * expression, as the frontend bound the call ([KtoxAnalysis.samArgumentsOf]).
         */
        val SAM_CONVERSION: org.jetbrains.kotlin.com.intellij.openapi.util.Key<SamConversion> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.samConversion")

        /**
         * The TYPE a `when` answers, as Kotlin type-reference text — on the `when` expression, for a target that has
         * to NAME it. C++ writes a value-position `when` as a lambda called in place, and what its branches deduce is
         * not what Kotlin says it answers: every branch of a String `when` is a literal, whose C++ type is
         * `const char*` (`"NONE" + ","` does not compile), and branches of differing spellings deduce apart outright.
         */
        val WHEN_VALUE_TYPE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.whenValueType")

        /**
         * A value whose string form is a FLOATING one's — `"" + 1.0`, `x.toString()` on a Double, a template holding
         * one. Kotlin writes a whole-valued Double as "1.0" and lua and JS write "1", so a target that writes numbers
         * its own way needs to know which values are floating; only the static type says so.
         */
        val FLOATING_STRING_FORM: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.floatingStringForm")

        /**
         * A **Long** value at a string form's site ([FLOATING_STRING_FORM]'s sites): Kotlin writes every digit of it. A
         * target whose numbers are doubles and whose own printer rounds to fewer digits (LuaJIT writes 9007199254740990
         * as `9.007199254741e+15`) needs to know which values are Longs; only the static type says so.
         */
        val LONG_STRING_FORM: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.longStringForm")

        /**
         * A NULLABLE value at a string form's site ([FLOATING_STRING_FORM]'s sites): Kotlin prints its null as "null". A
         * target whose runtime answers an absent value its own way (JS's `Map.get` answers `undefined`, which `+`
         * writes as "undefined") prints it through its own printer.
         */
        val NULLABLE_STRING_FORM: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.nullableStringForm")

        /**
         * A value whose TYPE does not say what it is - an `Any`, a type parameter, a collection read through
         * `Collection` or `Iterable` - at a string form's site ([FLOATING_STRING_FORM]'s sites). Kotlin prints it with
         * the value's own `toString`: a list held as `Any` prints `[1, 2]`. A target whose own conversion of a value
         * is not Kotlin's (JS writes an array `1,2` and a Set `[object Set]`) prints it through its runtime's printer.
         */
        val ANY_STRING_FORM: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.anyStringForm")

        /**
         * On the call a property READ was rewritten to (`o.move` → `o.getMove()`, the member's custom getter): it is that
         * member's accessor, whatever else in the program is named like it. An extension function spelled like the
         * accessor (`fun Unit2.getMove(i: Int)`) took the call by name - `Unit2_getMove(o)`, a nil call at runtime
         * (pocket2 MoveSlotPicks, 2026-09-28).
         */
        val MEMBER_ACCESSOR_CALL: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.memberAccessorCall")

        /**
         * On a class no `toString` in its hierarchy overrides: what its `toString()` answers, its JVM name
         * ([KtoxAnalysis.defaultToStringName]). A target whose own default prints something else (JS's "[object Object]")
         * writes this one.
         */
        val DEFAULT_TO_STRING: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.defaultToString")

        /**
         * On a `contains` / `indexOf` / `lastIndexOf` call, or an `in` / `!in`, over a list or a set whose elements are
         * themselves collections: the runtime's deep comparer that decides element equality
         * ([resolveElementDeepEqualityHelper], `deepEquals` or `deepEqualsUnordered`). A collection's equality is its
         * contents; an identity search answers false for `listOf(listOf(1)).contains(listOf(1))`.
         *
         * Also on the VALUE whose elements any equality-deciding operation compares - the receiver and the result of
         * `remove`, `minus`, `distinct`, `toSet`, a set's `add` and their kin, both operands of `-`, `+`, `in`, `union`,
         * `intersect` and `subtract`, a `when`'s `in` range, a set built by `setOf(...)` - so a target that compares
         * elements wherever it holds such a value reads it there.
         */
        val ELEMENT_DEEP_EQUALITY: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.elementDeepEquality")

        /**
         * A value that is a Kotlin **Float** and must be ROUNDED to one — on the arithmetic that produces it, and on
         * the assignment that stores it.
         *
         * Kotlin's Float is IEEE binary32 and rounds after every operation: `1.0f / 3` is 0.33333334 and
         * `0.1f + 0.2f` is 0.3 exactly. A target whose only number is a double computes the same expression in double
         * precision and answers 0.3333333333333333 and 0.30000000000000004 — a different number, and silent. Only the
         * static type says a value is a Float, so core says which expressions those are and each target rounds with
         * its own helper (C++ has real floats and needs none).
         */
        val FLOAT_PRECISION: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.floatPrecision")

        /**
         * A property whose INITIALIZER reads a plain constructor parameter — on the property.
         *
         * Kotlin lets one: the parameter is in scope for every initializer. A target that initializes its fields
         * where the parameter is NOT in scope has to do this one somewhere else — C++'s default member initializer
         * runs outside the constructor, so `class Wrap(n: Int) { val label = "w" + n }` named an undeclared `n`, and
         * so did every `by` delegate built from a parameter.
         */
        /**
         * A `by lazy` property with no declared type, on the property: the type of the value its lambda answers
         * (`List<String>`), which a target that spells a lazy slot's type (C++'s `std::optional<T>`) names it with. A
         * deduced `auto` there does not compile.
         */
        /**
         * A MEMBER respelled for a word the target reserves ([renameSelfCollisions]), on the declaration: the Kotlin name
         * it was declared with, which is what the program sees where a name is printed (a data class's toString).
         */
        val ORIGINAL_NAME: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.originalName")

        /**
         * A val core made lazy ([lowerDeferredLoadTimeVals]), on the property. Its NAME is still its module's face - hand-
         * written code, the engine and KV read a top-level val or a companion's static by name - so a target keeps the
         * name holding the value (lua once loading settles, JS through an accessor), while the program reads the getter.
         */
        val DEFERRED_LOAD_TIME_VAL: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.deferredLoadTimeVal")

        val LAZY_VALUE_TYPE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.lazyValueType")

        val INITIALIZER_READS_CONSTRUCTOR_PARAMETER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.initializerReadsCtorParameter")

        /**
         * The TYPE ARGUMENTS a generic call resolves with, comma-separated in the callee's declaration order — on
         * the call.
         *
         * Kotlin infers them and the source writes nothing. A statically typed target has its own inference, and it
         * is not Kotlin's: C++ cannot deduce `T` in `fun <T> attempt(block: () -> T)` from a lambda at all. The
         * frontend already decided, so the call is written with what it decided.
         */
        /**
         * On a parameter whose DEFAULT reads its function's own scope ([KtoxAnalysis.defaultReadsCalleeScope]): another
         * parameter, the receiver, a member of the class. Kotlin evaluates a default in the callee; a target that
         * writes defaults at the call site cannot evaluate this one there, and has the callee evaluate it. Only a
         * function nothing overrides: an override takes its defaults from the declaration it overrides.
         */
        val DEFAULT_IN_CALLEE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.default.inCallee")

        /**
         * On a destructuring declaration whose value is a LIST or an array: read by position as every positional value
         * is, but through Kotlin's componentN of a list, which reads its K-th element and throws IndexOutOfBoundsException
         * for a list shorter than that. A pair's, a triple's or an entry's arity is its type's, and never short.
         */
        val DESTRUCTURED_LIST: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.destructured.list")

        val RESOLVED_TYPE_ARGUMENTS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<List<String>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.typeArguments")

        /**
         * The return type the frontend inferred for a class member function declared WITHOUT one (`override fun
         * sound() = "woof"`), in type-reference shape - on the function. A target whose virtual member must spell its
         * type reads it: C++'s `auto` cannot be virtual, and an override's type must match the base's.
         */
        val INFERRED_RETURN_TYPE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.inferredReturnType")

        /**
         * The RECEIVER type (FQN) of a lambda literal typed `T.() -> R` that a PROGRAM function or constructor takes
         * (`html { tag("h1", "x") }` against `fun html(block: Html.() -> Unit)`) - on the lambda. Its body's bare
         * members are the receiver's; a target whose lambda has no receiver of its own (C++) binds it as the first
         * parameter. A lambda a stdlib call takes (apply, with, buildString) is that call's lowering.
         */
        val LAMBDA_RECEIVER_TYPE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.lambdaReceiverType")

        /**
         * The type a reference is SMART CAST to here, by simple name — on the reference.
         *
         * `when (shape) { is Box -> shape.side }` reads a Box's member off something DECLARED a Shape. A dynamic
         * target never notices; C++ reads `shape->side` on the base and does not compile. Which references are
         * narrowed, and to what, is the frontend's answer and nobody else's.
         */
        val SMART_CAST_TYPE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.smartCastType")

        /**
         * A DATA CLASS's `copy` call, with the class's property names in declaration order - on the call. A
         * statically typed target with no named arguments fills each slot from the argument that names it
         * (C++'s copy takes every property as an optional); the frontend is what says the receiver is a data
         * class and which properties it has.
         */
        val DATA_CLASS_COPY: org.jetbrains.kotlin.com.intellij.openapi.util.Key<List<String>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.dataClassCopy")

        /**
         * Whether the smart cast on this reference DROPS ITS NULL ([SMART_CAST_TYPE] names what it narrows to):
         * declared nullable, read where the non-null value is wanted — `if (x == null) "-" else x`, `return x`
         * after a null check. A dynamic target reads the same value either way; C++ holds a nullable in an optional
         * and takes the value out of it here, a pointer as it is.
         */
        val SMART_CAST_DROPS_NULL: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.smartCastDropsNull")

        /**
         * The interface DEFAULT members a class must MATERIALIZE ([unprovidedInterfaceDefaults]) - on the class.
         * Which members a class owes is a resolution question (which interfaces it implements, which of their
         * defaults it or an ancestor provides), answered here once; a target that renders them reads the list.
         */
        val OWED_INTERFACE_DEFAULTS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<List<InterfaceDefaultMember>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.owedInterfaceDefaults")

        /**
         * The operand of an `is`, the value of an `as`/`as?`, or the subject of a `when` is typed `Any` (or `Any?`):
         * a statically typed target holds such a value in its type-erased box, and asks the box what it holds rather
         * than casting the box. A dynamic target needs it too, for a range check: `x in 1..9` on a String subject is
         * an error in lua, false in Kotlin.
         */
        val ANY_VALUE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.anyValue")

        /**
         * A range's or progression's `first` / `last` / `step` read (`indices.last`), and a ClosedRange's `start` /
         * `endInclusive`, on the qualified expression: the only receivers with these as PROPERTIES (a Pair's `first`
         * is a field, a list's `last` a call).
         */
        val RANGE_BOUND_READ: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.rangeBoundRead")

        /**
         * A list's, an array's or a string's `get(i)` call ([stampNamedIndexedGets]): the bound-checked indexed read,
         * which throws IndexOutOfBoundsException past the end. A map's `get` is not one.
         */
        val INDEXED_GET_CALL: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.indexedGetCall")

        /**
         * A `when` branch's `in a..b` whose range is INTEGRAL (Int, Long, Short, Byte bounds) - on the condition. An
         * `Any` subject holding 2.5 is not in `1..9` (Kotlin's Iterable contains answers false), and a target with one
         * number type must ask for a whole number as well as the bounds.
         */
        val INTEGRAL_RANGE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.integralRange")

        /**
         * An ENUM's companion member - on each declaration in the companion's body, and on every reference the
         * frontend bound to one (`Color.byHex(h)`, `Color.DEFAULT`, a bare `MAX` inside the companion): the enum's
         * name. A C++ enum is an enumerator list with no statics, so its companion's members are free faces beside it
         * (`Color_byHex`); lua and JS keep them on the enum's table.
         */
        val ENUM_COMPANION_MEMBER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.enumCompanionMember")

        /**
         * A bare `maxOf(a, b, …)` / `minOf` (kotlin.comparisons') over values that are not numbers or Chars - a
         * Comparable class, a String - on the call: "maxOf" / "minOf". Every target orders these through its
         * three-way compare, where its math max took numbers.
         */
        val COMPARABLE_MINMAX: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.comparableMinMax")

        /**
         * `v in a..b` / `v !in a..b` where the bounds are not numbers or Chars - a Comparable class, a String - on the
         * binary: Kotlin's ClosedRange.contains, `a <= v && v <= b` by compareTo, with `v` evaluated once. A target's
         * range is a numeric progression.
         */
        /**
         * `v in a..b` / `v !in ...` over a range of numbers or Chars written in place, on the binary: the range's kind -
         * `closed` (`..`, `rangeTo`), `until` (`until`, `..<`) or `downTo` - which the targets render as the two
         * comparisons it is. The value is a plain name or a constant here (core moves any other into a `let` first),
         * so it may be written twice. JS built the range as an array: a Double range asked whether 1.5 was one of its
         * integers, and a Long one allocated ten billion elements.
         */
        val RANGE_MEMBERSHIP: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.rangeMembership")

        /**
         * A standard library exception constructed (`IllegalArgumentException("sign")`, a `cause` beside it), on the call:
         * which argument is its message and which its cause, by the declared parameter types. The value is built where
         * it is constructed, as Kotlin builds it - lua lowered only a direct `throw X(..)`, so a cause built as an
         * argument indexed a nil global - and both erased targets dropped the cause.
         */
        val STDLIB_EXCEPTION_ARGUMENTS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<ExceptionArguments> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.stdlibExceptionArguments")

        /**
         * An `is` or a when-branch `is` against a standard library exception type, on the check (or condition): the
         * type's name. A dynamic target has no class to test such a value against - it holds the exception's name and
         * its supertype chain ([KotlinMetadata.EXCEPTION_SUPERTYPES]) - so `e is NoSuchElementException` was a test
         * against an undefined name: a ReferenceError in JS and false in lua, whatever `e` was.
         */
        val STDLIB_EXCEPTION_CHECK: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.stdlibExceptionCheck")

        /**
         * A `for` whose range is typed as Kotlin's `Iterable` or `Collection` interface (or a type parameter bounded by
         * one), on the loop: the value may be a program's own class implementing it as well as a target's collection,
         * so the loop asks the value how it is walked. A target that walks its arrays by index walked such a class's
         * empty array part, and the loop ran no times.
         */
        val ITERATION_DISPATCH: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.iterationDispatch")

        /**
         * What Kotlin iteration a PROGRAM class or object implements, on its declaration: `Iterator`, or `Iterable` (an
         * Iterable or a Sequence) - what a target that walks its own collections natively gives such a class to be
         * walked the same way.
         */
        val KOTLIN_ITERATION: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kotlinIteration")

        /**
         * An `is` or a when-branch `is` against a program VALUE class, on the check (or condition): the runtime kind of its
         * underlying value - an Int-backed one the whole-number kind, as its `as?` already was. `2.5 is Meters` answered
         * true on the number type alone.
         */
        val VALUE_CLASS_KIND: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.valueClassKind")

        /**
         * A call on a Kotlin GROUPING (`items.groupingBy { it.key }.fold(0) { .. }`), on the call: the type it answers
         * (`Map<String, Int>`), empty when analysis cannot say. A target whose runtime Grouping is a value with members
         * (C++) calls the member, every argument in its place - the collection routes of the same names (`fold`,
         * `reduce`) took it for a list's - and names the answer where a lambda cannot (`aggregate`'s accumulator).
         */
        val GROUPING_MEMBER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.groupingMember")

        /**
         * A check against an ENUM whose entries ktox declares - an `is`, a `when` branch's `is`, an `as?` - on the check:
         * the enum's emitted name. An entry is a bare value at runtime, which no class check finds (lua answered false for
         * every entry, JS threw on an `instanceof` of a plain object): the check is whether the value is one of the
         * enum's entries.
         */
        val ENUM_TYPE_CHECK: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.enumTypeCheck")

        /**
         * A check against an INTERFACE that program enums implement, on the check: those enums' emitted names. An entry
         * of one is a value of the interface as much as an instance of an implementing class is, and the class check
         * finds only the second.
         */
        val ENUM_IMPLEMENTORS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<List<String>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.enumImplementors")

        /**
         * On the RECEIVER of a member call or read, typed as an interface program enums implement: those enums' emitted
         * names. The value may be an entry, which is a bare value with no member on it, so the receiver is rendered as
         * what ANSWERS for it ([KtExpressionTranspiler.enumEntrySelf]): an instance as it is, an entry as the enum's
         * own answer for it ([ENUM_ENTRY_MEMBERS]).
         */
        val ENUM_ENTRY_RECEIVER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<List<String>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.enumEntryReceiver")

        /**
         * On an ENUM that overrides members of its supertypes: those members ([EnumEntryMember]), each the function that
         * answers and the names a call through the supertype reaches it under. The enum's emission declares, for each
         * entry, what answers them for it.
         */
        val ENUM_ENTRY_MEMBERS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<List<EnumEntryMember>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.enumEntryMembers")

        /**
         * On an enum whose entries are CONSTRUCTED ([lowerEnumConstruction]): what it stores for them, and the function
         * that constructs each ([EnumConstruction]). Its emission declares the tables and runs the functions.
         */
        val ENUM_CONSTRUCTION: org.jetbrains.kotlin.com.intellij.openapi.util.Key<EnumConstruction> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.enumConstruction")

        /** The statics every enum has, which no entry dispatches. */
        private val ENUM_STATICS = setOf("entries", "values", "valueOf")

        /**
         * On the call in the lambda a member reference is lowered to (`String::plus` is `{ r, a -> r.plus(a) }`): the
         * callable the reference named, as the frontend bound it. The lambda was never analyzed, so a lowering that asks
         * what a call is bound to ([KtoxAnalysis.resolvedCallableFqn]) reads it here.
         */
        val REFERENCE_TARGET_FQN: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.referenceTargetFqn")

        /** On a file: the functions written into it that read an entry of whichever enum has it ([erasedEnumRead]), by member. */
        private val ERASED_ENUM_READS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Map<String, String>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.erasedEnumReads")

        /**
         * On a check against an enum ([ENUM_TYPE_CHECK]) that the file itself never names: the enum may not be loaded
         * where the check runs, and a value is no entry of an enum that is not there.
         */
        val ENUM_MAY_BE_ABSENT: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.enumMayBeAbsent")

        /** On a computed property of an enum's companion whose accessors are functions by now ([lowerEnumCompanionAccessors]). */
        private val ENUM_COMPANION_ACCESSOR: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.enumCompanionAccessor")

        /** On the call a read of an entry's own getter became ([hoistEnumEntryMembers]): the getter, until its function is made. */
        private val ENUM_HOISTED_GETTER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<KtProperty> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.enumHoistedGetter")

        /** On a property moved into an enum's body out of an entry's: the entry, which alone has it. */
        val ENUM_ENTRY_ONLY: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.enumEntryOnly")

        /** On an enum whose taken defaults are recorded ([stampDefaultsAnEnumTakes]), which is done once. */
        private val ENUM_DEFAULTS_STAMPED: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.enumDefaultsStamped")

        /** An enum getter property moved out as an extension ([lowerEnumGetterProperties]), on the property: its enum. */
        val ENUM_GETTER_PROPERTY: org.jetbrains.kotlin.com.intellij.openapi.util.Key<KtClass> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.enumGetterProperty")

        val COMPARABLE_RANGE_CHECK: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.comparableRangeCheck")

        /**
         * A SAM CONSTRUCTOR call (`Command { }`, `Comparator { a, b -> }`), on the call: its value is its one converted
         * argument ([SAM_CONVERSION] on it), and [lowerSamConstructorCalls] replaces the call with that argument.
         */
        val SAM_CONSTRUCTOR_CALL: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.samConstructorCall")

        /**
         * A smart-cast reference ([SMART_CAST_TYPE]) whose DECLARED type is `Any`/`Any?`: the narrowing takes the
         * value out of the box (C++'s anyAs), where a narrowing between classes converts the reference.
         */
        val SMART_CAST_FROM_ANY: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.smartCast.fromAny")

        /**
         * An elvis whose RIGHT side is itself nullable (`a ?: b` where b is a `T?`): the whole is a `T?`, and a target
         * that renders the elvis as an optional's value_or cannot hand it an optional.
         */
        /**
         * An elvis whose right side CALLS anything, on the binary: Kotlin evaluates it only when the left is null, so it
         * is evaluated there and nowhere else (C++'s value_or evaluated it every time).
         */
        val ELVIS_LAZY_FALLBACK: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.elvis.lazyFallback")

        /**
         * An elvis Kotlin types as `Any` though its left side's value is not one (`missing ?: run { "ran" }` - an Int? and a
         * String): the whole is an Any, and a statically typed target boxes both sides.
         */
        val ELVIS_TO_ANY: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.elvis.toAny")

        /**
         * A smart cast of a variable declared as a program INTERFACE, on the reference: a target where an interface is a
         * virtual base (C++) narrows it through a dynamic cast, which a static one cannot do.
         */
        val SMART_CAST_VIA_INTERFACE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.smartCast.viaInterface")

        val ELVIS_NULLABLE_FALLBACK: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.elvis.nullableFallback")

        /**
         * The receiver of a Comparator MEMBER call (`cmp.reversed()`, `.thenBy`) is typed `Comparator`: the call is the
         * comparator's, not the same-named list operation. `compareBy { }.reversed()` reversed a LIST in lua and JS.
         */
        val COMPARATOR_VALUE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.comparatorValue")

        /**
         * A value argument typed as a FUNCTION (`xs.map(f)`, `xs.filter(::pred)`): where a target's route expects a
         * lambda literal, this argument stands in for one.
         */
        val FUNCTION_TYPED_ARGUMENT: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.functionTypedArgument")


        /**
         * A NUMBER converted to another number — `1.9.toInt()`, `wide.toFloat()` — on the CALL, naming the type it
         * answers.
         *
         * The same name reads a STRING in Kotlin (`"12".toInt()` parses), and a target that decides by the name
         * alone renders the parse for both: C++ emitted `std::stof(wide)` for a Double receiver, which does not even
         * compile, and the whole family did the same. Which one a call is depends on the RECEIVER's type, so core
         * answers it once.
         */
        val NUMERIC_CONVERSION: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.numericConversion")

        /**
         * The TYPE a converted number was, on the same call as [NUMERIC_CONVERSION] (`Long`, `Double`, `Int` ...).
         * Kotlin's conversions differ by it: `aLong.toInt()` keeps the low 32 bits (3000000000L is -1294967296),
         * `aDouble.toInt()` truncates and SATURATES (1e10 is 2147483647, NaN is 0). A double-only target has one
         * number for both and answered 3000000000 for the first, 10000000000 for the second, silently.
         */
        val NUMERIC_CONVERSION_FROM: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.numericConversionFrom")

        /**
         * A call of one of `kotlin.math`'s RECEIVER extensions - `x.roundToInt()`, `x.pow(y)` - on the call, naming the
         * function, and a read of one of its extension PROPERTIES - `x.absoluteValue`, `x.sign`, `x.ulp` - on the read. The same names are ordinary member names anywhere else (a program's
         * `fun Vec.pow(n)`), so which calls are Kotlin's is the frontend's answer, and a target that rendered them by
         * name hijacked the program's; one that did not render them at all wrote `x.roundToInt()` on a double.
         */
        val MATH_EXTENSION: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.mathExtension")

        /**
         * A BARE call the frontend bound to one of `kotlin.math`'s top-level functions - `round(x)`, `abs(x)`,
         * `sqrt(x)` - on the call, naming the function. A target whose own `round` rounds differently (C's is half
         * away from zero, Kotlin's half to even) renders the one Kotlin means; a program's own `round(x)` is not
         * stamped and stays its own.
         */
        val MATH_FUNCTION: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.mathFunction")

        /**
         * A `%` whose operands are FLOATING (Double or Float) - on the binary, `true`. C++'s `%` takes integers only
         * (`std::fmod` is the floating one); lua's and JS's `%` take either.
         */
        val FLOATING_REMAINDER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.floatingRemainder")

        /**
         * A Float LITERAL, as the decimal a double-only target must write for it.
         *
         * `0.1f` is 0.100000001490116119384765625, and a target that writes `0.1` holds
         * 0.1000000000000000055511151231257827 instead — the literal itself was already a different number before any
         * arithmetic touched it. The value is the shortest decimal that names the Float's own value as a double.
         */
        val FLOAT_LITERAL_VALUE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.floatLiteralValue")

        /**
         * A value going INTO a container slot that can hold a null — on the value.
         *
         * A lua table has no nil slot: the slot is simply absent, `#` stops at it and `pairs` never sees the key, so
         * every `List<T?>`, `Array<T?>` and `Map<K, V?>` silently LOST its nulls. Which collections have to hold one
         * is the static type of what holds it, so core says it once and lua writes the sentinel; JS and C++ hold a
         * real null and ignore both stamps.
         */
        val NULL_SLOT_WRITE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.nullSlotWrite")

        /**
         * A read of a container slot that can hold a null — on the read, or on a loop parameter bound to one. The
         * other half of [NULL_SLOT_WRITE]: what a slot holds is not what Kotlin code reads out of it.
         */
        val NULL_SLOT_READ: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.nullSlotRead")

        /**
         * A place where a collection that can hold a null meets code ktox does not emit — on the expression, naming
         * which way the boundary is crossed. A target whose collection holds a real null has no such boundary; one
         * that stores a SENTINEL for a null ([NULL_SLOT_WRITE]) has three, and only it warns:
         *
         * - `"asserts"`: a cast says a table holds nulls (`params as Map<String, Float?>`). If the table is the
         *   engine's it holds none - an absent slot is not an element - so its size, its iteration and every
         *   `filterNotNull` over it are blind to what the cast claims is there.
         * - `"seeks"`: `filterNotNull`/`filterNotNullTo`/`requireNoNulls` on a table that came in through such a cast
         *   or straight from a native call, looking for a null the engine never stored.
         * - `"hands"`: a collection that can hold a null is handed to a native call; a null in it crosses as the
         *   sentinel, which the receiver cannot read as a missing value.
         */
        val NULL_BOUNDARY: org.jetbrains.kotlin.com.intellij.openapi.util.Key<NullBoundary> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.nullBoundary")

        /** The calls that look for nulls ALREADY IN a collection's slots, rather than producing or dropping their own. */
        val NULL_SEEKING_CALLS: Set<String> = setOf("filterNotNull", "filterNotNullTo", "requireNoNulls")

        /**
         * An operation on Kotlin **Int**s whose result must WRAP at 32 bits — on the expression, naming the operation
         * (`add`, `sub`, `mul`, `div`, `neg`, `inc`, `dec`; whether a step's value is read is [STEP_VALUE_READ]).
         *
         * Kotlin's Int is 32 bits and its arithmetic wraps: `Int.MAX_VALUE + 1` is -2147483648 and `100000 * 100000`
         * is 1410065408. A target computing in doubles holds the un-wrapped result exactly (up to 2^53) and answers a
         * plausible number Kotlin never produces - silently, in lua and panorama alike - while C++'s int32_t
         * overflow is undefined behaviour that happened to wrap. Only the static type says an operation is an Int's,
         * so core says which they are and each target wraps in its own way. A multiplication is named apart from the
         * rest: its exact product can exceed 2^53, so a double-only target has to multiply in halves rather than
         * wrap a product it already rounded.
         */
        val INT_ARITHMETIC: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.intArithmetic")

        /**
         * A Long's `/`, `%`, `/=` or `%=` ("div" / "rem"), on the operation: its divisor is checked, since Kotlin throws
         * ArithmeticException on zero where a double-only target answers Infinity or NaN and C++ traps; the Long is
         * not wrapped ([INT_ARITHMETIC] says why).
         */
        val LONG_DIVISION: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.longDivision")

        /**
         * A **Long**'s bitwise operation - `and`, `or`, `xor`, `shl`, `shr` or `ushr` - on the infix binary, naming it.
         * lua's and JS's bit operators are 32-bit: `1L shl 40` answered 256 there and `x and mask` dropped the high
         * word, silently, while C++ shifted with the Int's 32-bit helper. Only the static type says the operands are
         * a Long's, so core says it; each target computes on the 64 bits a Long is (in lua and JS, for every value a
         * number holds exactly - documented).
         */
        val LONG_BITWISE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.longBitwise")

        /**
         * A `sum()` or `sumOf { }` the frontend bound to Kotlin's collections whose answer is an Int, on the call: the
         * sum WRAPS at 32 bits as every Int addition does (`listOf(Int.MAX_VALUE, 1).sum()` is Int.MIN_VALUE), where a
         * double-only target's runtime answered 2147483648, silently, and C++ overflowed an int32_t (undefined).
         */
        val INT_SUM: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.intSum")

        /**
         * A `++`/`--` whose VALUE is read where it stands — on the step, `true`.
         *
         * `c++` answers the old value and `++c` the new, and a target that writes a step out as the statement
         * `c = c + 1` has to answer the right one wherever something reads it: an initializer, an argument, an operand,
         * a return value, a lambda's answer, the branch of an `if` or `when` that is a value. Where nothing reads it —
         * a statement of a block, a loop body, the tail of a lambda the frontend typed Unit — the statement is the
         * whole of it, and a value form there is at best waste and at worst (lua) a load error. Decided by POSITION,
         * not by the frontend's used-as-expression answer, which counts the last statement of every block; the one
         * thing the frontend is asked is whether a lambda answers anything ([KtoxAnalysis.returnsUnit]).
         */
        val STEP_VALUE_READ: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.stepValueRead")

        /**
         * A reference a LOWERING wrote to a value nothing can change — a lifted `val` temp, a `let` parameter —
         * on the reference, `true`. The frontend never bound it, so nothing else says it is free to read twice; left
         * unsaid, the effectful-target lift copied it into yet another temp, and a target that reads a temp's type
         * by name lost the receiver's class behind it.
         */
        val FREE_READ: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.freeRead")

        /**
         * A setter CALL the accessor rewrite wrote for an assignment — `recv.SetHp(v)` for `recv.hp = v`,
         * `recv.SetHp(recv.GetHp() + v)` for `recv.hp += v` — on the call, `true`. An assignment is a statement in
         * Kotlin and has no value; the call that stands for it must not be `return`ed where it ends a lambda.
         */
        val ASSIGNMENT_CALL: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.assignmentCall")

        /**
         * A qualified access `recv.name` whose RECEIVER's own class declares `name` as a PLAIN property - a
         * constructor `val`/`var`, or a property with no accessor body, no delegate and no `@NativeName` - on the
         * qualified expression, `true`. A field in every target, whatever else in the file shares the name: C++ routed
         * every write of a name some class in the file gave a setter body through that class's `setName()`, by the
         * name alone, and `h.hp += 10` on an `H(var hp: Int)` beside a `Tank` with a bodied `hp` setter called a
         * method H has not got.
         */
        val PLAIN_MEMBER_ACCESS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.plainMemberAccess")

        /**
         * A read of a MAP ENTRY's `key` or `value` — on the read, naming which one. A target that holds an entry as
         * something with other member names (C++'s std::pair, whose members are first and second) needs to be told
         * which read this is rather than deciding from the member's spelling.
         */
        val MAP_ENTRY_MEMBER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.mapEntryMember")

        /**
         * The ENUM whose identity a `name` or `ordinal` read answers, by simple name — on the read. A target whose
         * enum value knows neither (C++'s enumerators) needs the enum named to reach what the enum's own emission
         * carries; asking the frontend again per language is how one language's answer drifts from another's.
         */
        val ENUM_IDENTITY_READ: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.enumIdentityRead")

        /**
         * A read of an enum's CONSTRUCTOR property (`op.symbol`) - the enum's name, on the qualified expression. A
         * target whose enum is a bare enumerator (C++) answers it from a value-keyed sidecar, `Op_symbol(op)`.
         */
        val ENUM_PROPERTY_READ: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.enumPropertyRead")

        /**
         * A read of a numeric type's CONSTANT — `Int.MAX_VALUE`, `Double.NaN`, `Float.SIZE_BITS`. The constant is a
         * member of a type no target has, so the read emitted verbatim and named nothing: an index into a nil global
         * in lua, an undefined name in JS, an unknown type in C++. Core says WHICH value it is
         * ([KotlinMetadata.NUMERIC_TYPE_CONSTANTS]); [KtExpressionTranspiler.numericTypeConstant] writes it.
         */
        val NUMERIC_CONSTANT: org.jetbrains.kotlin.com.intellij.openapi.util.Key<NumericTypeConstant> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.numericConstant")

        /**
         * The value of a NATIVE call ([KtoxAnalysis.callsNative]) — on the call, or on the qualified expression whose
         * selector it is. Kotlin's call has ONE value; a host may answer several, and a language whose host passes
         * them all on (lua, as a last argument or a return) keeps the first ([KtExpressionTranspiler.nativeCallValue]).
         */
        val NATIVE_CALL_VALUE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.nativeCallValue")

        /** A `fun interface` value handed to a native callee — see [SamHandoff]. On the argument expression. */
        val SAM_HANDOFF: org.jetbrains.kotlin.com.intellij.openapi.util.Key<SamHandoff> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.samHandoff")

        val NULLABLE_EQUALITY: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.nullableEquality")

        /**
         * Whether a `::` reference's left side is a TYPE (`Npc::poke`) rather than an EXPRESSION
         * (`npc::poke`) — the frontend's answer, stamped in the same pre-pass as [RESOLVED_CALLEE].
         *
         * Absent when analysis was unavailable; core then falls back to its source-symbol lookup,
         * which cannot see a CLASSPATH type and so read one as a receiver VALUE.
         */
        val REFERENCE_LHS_IS_TYPE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.referenceLhsIsType")

        /**
         * The class a `::` reference to a COMPANION member must be qualified with — the frontend's
         * answer, stamped in the same pre-pass and for the same reason as [RESOLVED_CALLEE].
         *
         * Three spellings name one static (`X.Companion::m`, `X::m`, `Companion::m`) and only the
         * frontend knows that; the receiver's SHAPE differs in all three. See
         * [KtCallableReferenceExpression.referenceStaticOwner] for what each emitted before this.
         */
        val REFERENCE_STATIC_OWNER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.referenceStaticOwner")

        /**
         * A DOTTED `@NativeName` target for a BARE call (`@NativeName("Timers.CreateTimer")`): the
         * callee identifier cannot be rewritten in the tree (a name reference cannot hold a dot), so
         * the final dotted callee is stamped here and language emitters render `A.b(args)` directly
         * (pocket2 KTOX-ISSUES #35: the call site silently kept the Kotlin name — a nil global).
         */
        val DOTTED_NATIVE_CALLEE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.dotted.nativeCallee")

        /**
         * The Kotlin PRIMITIVE-KIND of an `as?` safe-cast target ("number" / "string" / "boolean"),
         * stamped when the target type has a runtime-checkable primitive representation. Languages
         * render their own type guard (lua `type()`, JS `typeof`) — Kotlin `as?` must yield null on
         * mismatch, not silently pass the value through (pocket2 KTOX-ISSUES #10).
         */
        val SAFE_CAST_PRIMITIVE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.safeCast.primitive")

        /**
         * The FINAL (native) class name of an `as?` safe-cast target that is a transpiled SOURCE
         * class — a runtime identity exists, so languages render an instance guard. Externs and
         * generic containers get no stamp and keep the type-only cast.
         */
        val SAFE_CAST_CLASS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.safeCast.class")

        /**
         * The FINAL (native) name of an `as?` safe-cast target that is a transpiled SOURCE
         * INTERFACE. Interface membership is a per-LANGUAGE capability: lua records the
         * transitive interface closure on every implementor, so a marker check is exact; a
         * language without that record renders the type-only pass-through instead. Kept apart
         * from [SAFE_CAST_CLASS] so no emitter mistakes an interface for a real class table.
         */
        val SAFE_CAST_INTERFACE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.safeCast.interface")

        /**
         * A `++` / `--` the frontend bound to an `inc` / `dec` the PROGRAM declares (a class's `operator fun inc`) -
         * "inc" or "dec" on the unary: `v = v.inc()`, not a numeric step. JS stepped the object to NaN, silently
         * until the next member call; C++ did not compile.
         */
        val USER_STEP: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.userStep")

        /**
         * A prefix `!` / `-` / `+` the frontend bound to a MEMBER operator the program declares (`operator fun not()` on
         * a class), on the prefix expression: the member's name (`not`, `unaryMinus`, `unaryPlus`). The call is the
         * member's, `box.not()`; lua's `not` of the object was false for every one, silently.
         */
        val USER_UNARY_OPERATOR: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.userUnaryOperator")

        /**
         * A compound assignment (`+=`, `-=`, `*=`, `/=`, `%=`) the frontend bound to an operator the PROGRAM declares -
         * the operator's name on the binary: "plusAssign" (`bag += x` is `bag.plusAssign(x)`) or "plus" (`v += w` on a
         * class declaring only `plus` is `v = v.plus(w)`). JS's `+=` on an object concatenated strings, silently.
         */
        val USER_ASSIGN_OPERATOR: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.userAssignOperator")

        /**
         * An `in` / `!in` the frontend bound to a `contains` the PROGRAM declares (a class's `operator fun contains`,
         * or an extension): the call, not a collection membership. `p in grid` was JS's `includes` and C++'s
         * ktox::contains on the object.
         */
        val USER_CONTAINS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.userContains")

        /**
         * The primitive KIND ("number" / "string" / "boolean") of a plain `as` cast's target - the answer
         * [SAFE_CAST_PRIMITIVE] gives an `as?`. A plain cast THROWS on a mismatch (ClassCastException;
         * NullPointerException for a null into a non-null type) where the safe one answers null: `x as Int` on a
         * String rendered as the value itself in lua and JS, and the exception Kotlin throws never came. A cast to a
         * CLASS is not stamped: a program class's value may carry no runtime class identity (see classifySafeCast).
         * [CHECKED_CAST_NULLABLE] says the target admits null.
         */
        val CHECKED_CAST_PRIMITIVE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.checkedCast.primitive")
        val CHECKED_CAST_NULLABLE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.checkedCast.nullable")

        /**
         * `this::x.isInitialized` / `obj::x.isInitialized` on a lateinit property - on the qualified expression, the
         * property's emitted field name. Each target renders its own storage test; a callable reference rendered as a
         * bound lambda had no such member. [LATEINIT_PROPERTY] marks every lateinit property, for a target that must
         * hold one in an optional slot to answer, and [LATEINIT_READ] every READ of one - the property's Kotlin name,
         * on the read expression: a bare reference, or the qualified expression whose selector it is - which each
         * target renders checked: Kotlin throws UninitializedPropertyAccessException for a read before the first
         * assignment, and the targets answered their missing value.
         */
        val LATEINIT_CHECK: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.lateinit.check")
        val LATEINIT_PROPERTY: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.lateinit.property")
        val LATEINIT_READ: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.lateinit.read")

        /**
         * The runtime KIND ("number" / "string" / "boolean") that answers `filterIsInstance<T>()` when
         * `T` is a primitive — or a value class over one, whose instances ARE the underlying value.
         * Nothing else can answer it: a String and an Int are not class-shaped at runtime at all.
         */
        val INSTANCE_FILTER_KIND: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.instanceFilter.kind")

        /**
         * The enclosing locals and parameters an object literal READS ([CapturedLocal] each), on the literal. A target
         * whose object literal is a class of its own (C++) takes them as members; a captured `var` is a BOXED local
         * ([BOXED_LOCAL], its type's simple Kotlin spelling, on the declaration; [BOXED_LOCAL_REF] on every reference),
         * so the literal's copy and the function's reads name one variable, as Kotlin's closure does.
         */
        val OBJECT_LITERAL_CAPTURES: org.jetbrains.kotlin.com.intellij.openapi.util.Key<List<CapturedLocal>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.objectLiteral.captures")
        val BOXED_LOCAL: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.boxedLocal")
        val BOXED_LOCAL_REF: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.boxedLocalRef")

        /**
         * A read the frontend bound to the PROGRAM's extension property (`"education".vowels`, `list.second`), on the
         * qualified expression: the declaration, whose free getter a target that names it by the receiver renders.
         */
        val EXTENSION_PROPERTY_READ: org.jetbrains.kotlin.com.intellij.openapi.util.Key<KtProperty> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.extensionPropertyRead")

        /**
         * On a `vararg` parameter whose elements may be null - a nullable element type, or a type parameter that may
         * stand for one. A target that gathers a vararg's arguments into a collection of its own holds those nulls as
         * a collection holds them; gathered as they arrive, a lua table ends at its first nil
         * (`sequenceOf(1, null, 2)` held one element).
         */
        val VARARG_HOLDS_NULLS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.varargHoldsNulls")

        /** A program's `inline fun <reified T>`, on the declaration: its reified type parameters' names, in order. */
        val REIFIED_PARAMETERS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<List<String>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.reifiedParameters")

        /**
         * A call of such a function, on the call: the runtime descriptor of each reified type argument, in the
         * callee's order - what a target that erases type arguments passes as leading hidden arguments.
         */
        val REIFIED_ARGUMENTS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<List<ReifiedDescriptor>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.reifiedArguments")

        /**
         * An `is T`, a when-branch `is T` or an `as? T` against a REIFIED type parameter of the enclosing function, on
         * the expression (or condition): the parameter's name - its descriptor is that function's hidden parameter.
         */
        val REIFIED_TYPE_CHECK: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.reifiedTypeCheck")

        /** `filterIsInstance<T>()` against a reified T of the enclosing function, on the call: T's name. */
        val INSTANCE_FILTER_REIFIED: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.instanceFilter.reified")

        /**
         * On a plain `override` property of an object literal, true when the interface property it answers is
         * read through its accessor ([isAbstractMember]): the literal carries that accessor beside the field, as a
         * class's override field does, or the read was a nil call.
         */
        val LITERAL_ACCESSOR: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.literalAccessor")

        /**
         * An object literal whose value keeps its OWN type, as Kotlin types it: the initializer of a local declared
         * without a type. The local reads the literal's own members (`counter.calls`), which its supertype does not
         * have; a target that hands a literal out as its supertype (C++) hands this one out as itself.
         */
        /**
         * On an object expression one of whose property initializers reads the object itself - a sibling property
         * (`object { val a = 1; val b = a + 1 }`), a member it inherits, its `this`: the object is BUILT IN ORDER, each
         * property written onto it in turn with the object as the receiver, as Kotlin initializes it. A literal's
         * entries cannot see each other, so the read resolved somewhere else entirely.
         */
        val OBJECT_LITERAL_BUILT_IN_ORDER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.objectLiteralBuiltInOrder")

        val OBJECT_LITERAL_OWN_TYPE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.objectLiteral.ownType")

        /**
         * The FINAL name of the runtime class RECORD that answers `filterIsInstance<T>()` — the emitted
         * table/prototype of a source class or interface, or a name the HOST is expected to carry.
         * Languages render a REFERENCE to it and let their own instance check walk the chain, exactly
         * as `is` does.
         *
         * The reified argument used to reach lua as a QUOTED STRING that the runtime compared against
         * the instance's own registered class name — a subtype question answered by name equality, so
         * a subclass never matched its supertype, an interface never matched its implementor, and the
         * exact class never matched either (class tables register no name). Only a primitive `T` was
         * ever right (pocket2 KTOX-ISSUES #237).
         */
        val INSTANCE_FILTER_TABLE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.instanceFilter.table")

        /**
         * CLASSIFICATION tag: this qualified call invokes a FUNCTION-TYPED PROPERTY of the receiver
         * (`h.cb(5)` where `cb: (Int) -> Int`), not a method. Colon-call languages must emit a
         * DOT call — `h:cb(5)` is sugar for `h.cb(h, 5)`, silently shifting every real argument
         * by one (pocket2 KTOX-ISSUES #11).
         */
        val FUNCTION_PROPERTY_CALL: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.functionPropertyCall")

        /**
         * CLASSIFICATION tag: this qualified call is an EXPLICIT `.invoke(...)` on a
         * FUNCTION-TYPED receiver — the receiver IS the callable, so languages render a
         * direct call `receiver(args)` (#153; a method-form emission is a nil method in
         * lua and undefined in js). An operator-invoke class stays untagged and keeps
         * its method dispatch.
         */
        /**
         * The callee of a bare `d(3)` is a VALUE whose class declares `operator fun invoke` — an
         * implicit invoke, not a function.
         *
         * Distinct from [FUNCTION_VALUE_INVOKE], whose callee IS callable: here the value is an
         * object, and a target that renders the call as-is says "d is not a function". lua answers
         * it with a `__call` metamethod and needs nothing; a language without one has to become the
         * method call at the site, which is what Kotlin defines the shape to be.
         */
        val OPERATOR_INVOKE_CALL: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.operatorInvokeCall")

        val FUNCTION_VALUE_INVOKE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.functionValueInvoke")

        /**
         * Stamped, on the pristine tree, on EVERY call that invokes a function value
         * ([KtoxAnalysis.invokesFunctionValue]) in any spelling: `fn(x)`, `x.fn()`, `fn.invoke(x)` and a call on another
         * call's result, `make()(x)`. The frontend binds such a call to the function type's own `invoke`, a standard
         * library member, and a plain call is exactly what it is in every target.
         */
        val INVOKES_FUNCTION_VALUE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.invokesFunctionValue")

        /**
         * Stamped on `value.fn(args)` where `fn` is a function VALUE typed with a receiver
         * (`fn: T.() -> R`): the qualifier is the function's FIRST ARGUMENT, not a method
         * receiver — `fn(value, args)` in every emitter. The frontend decides
         * ([KtoxAnalysis.invokesReceiverFunctionValue]).
         */
        val RECEIVER_FUNCTION_VALUE_CALL: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.receiverFunctionValueCall")

        /**
         * Stamped on a lambda LITERAL that binds a receiver of its own (`T.() -> R`): the
         * receiver's FQN. The emitters bind it as the lambda's leading `self` parameter, and the
         * implicit-this passes qualify the receiver's members inside it exactly as inside an
         * `apply` block ([ThisRebinding.ReceiverLambda]).
         */
        val RECEIVER_LAMBDA: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.receiverLambda")

        /**
         * Stamped on a call the extension-overload arbitration decided: the receiver base name of
         * the extension it selected. An emitter whose free-face naming is its own (JS) composes
         * the callee from this, the source name and [CALL_EXTENSION_OVERLOAD_SUFFIX] instead of
         * shipping core's spelling.
         */
        val CALL_EXTENSION_RECEIVER_BASE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.extensionReceiverBase")

        /**
         * CLASSIFICATION tag: this qualified "call" is a FREE getter for an extension property on a
         * NATIVE-class receiver (`u.valid` → `CDOTA_BaseNPC_valid(u)`). The receiver is the
         * function's ARGUMENT, not a dispatch target — host class tables may never exist as globals
         * in the running VM, so the method form could never resolve (pocket2 KTOX-ISSUES #86).
         */
        val FREE_FUNCTION_CALL: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.freeFunctionCall")

        /**
         * The RESOLVED type FQN of a rewritten accessor expression (`recv.GetHealth()`), stamped at
         * lowering time because the source property name — the key type inference would have used — no
         * longer exists in the tree. Checked FIRST by receiver-type / initializer-type inference.
         *
         * Also carried by a SYNTHESIZED expression that never had a source name to key on at all —
         * the parameter references of [rewriteUnboundMemberReferences]' lambda — for the same reason:
         * the frontend proved the type, and nothing in the rewritten tree can re-derive it.
         */
        val RETURN_TYPE_FQN: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.returnTypeFqn")

        /**
         * CLASSIFICATION tag: this qualified expression is an ENUM-CONSTANT access. Core resolves both
         * native names ONCE at lowering; emission formats per language convention (bare vs
         * class-qualified) without re-resolving. first = enum class native name (null when none),
         * second = entry native name.
         */
        val ENUM_ENTRY: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Pair<String?, String>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.enumEntry")

        /**
         * CLASSIFICATION tag: this qualified expression is a `.value` read off an enum entry,
         * resolved to the entry's numeric literal. Emission emits the literal verbatim.
         */
        val ENUM_VALUE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.enumValue")

        /**
         * CLASSIFICATION tag: this qualified expression is the IDENTITY of its receiver (value-class
         * underlying read, bare-global-enum `.value`). Emission emits just the receiver.
         */
        val IDENTITY: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.identity")

        /**
         * CLASSIFICATION tag: this call is a Kotlin stdlib SCOPE FUNCTION (let/also/apply/run/takeIf/
         * takeUnless/with), classified at lowering: the name matches AND no user symbol shadows it for
         * this receiver. Languages check the tag (via [isScopeFunctionCall]) instead of raw name
         * equality — a user-defined `fun let(...)` no longer gets hijacked by name.
         */
        val SCOPE_FUNCTION: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.scopeFunction")

        /**
         * Stamped on an EXTENSION declaration (function or property) whose receiver names something
         * a FREE face can be built from: the prefix that face is named with (`fun Unit.heal()` →
         * `CEngineUnit`, `val ShopItem.asOffer` → `ShopItem`). Resolved ONCE at lowering by
         * [extensionFreeReceiverPrefix]; languages render the stamp, never resolve.
         */
        val DECLARED_RECEIVER_PREFIX: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.declaredReceiverPrefix")

        /**
         * Stamped on a top-level extension FUNCTION: the complete FREE-face name it emits under,
         * parameter types included when the program declares overloads of it
         * (`PocketUnit_getMove_Int`). Resolved ONCE at lowering by
         * [KtoxResolution.extensionFreeName]; languages render the stamp, never resolve.
         */
        val DECLARED_EXTENSION_FREE_NAME: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.declaredExtensionFreeName")

        /**
         * Stamped on a top-level extension FUNCTION that has OVERLOADS: the parameter-type suffix
         * (`_Int`) its emitted name needs to stay distinct from them. Separate from
         * [DECLARED_EXTENSION_FREE_NAME] because a PRIMITIVE receiver's prefix is each language's own
         * (`string_`), so only the suffix can be decided here.
         */
        val DECLARED_EXTENSION_OVERLOAD_SUFFIX: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.declaredExtensionOverloadSuffix")

        /**
         * Stamped on a CALL to an overloaded extension whose free-face prefix belongs to the
         * language (a primitive receiver): the suffix of the overload the arguments selected, for the
         * language to append to the name it routes.
         */
        val CALL_EXTENSION_OVERLOAD_SUFFIX: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.callExtensionOverloadSuffix")

        /**
         * Stamped on every MEMBER function: the name(s) it emits under, as the frontend's
         * descriptor answers ([KtoxAnalysis.memberEmissionOf]) — recorded in the pre-pass, while
         * the declaration is still a node analysis can be asked about. Every reader of a member's
         * emitted name takes this stamp ([KtNamedFunction.memberEmission]).
         */
        val DECLARED_MEMBER_EMISSION: org.jetbrains.kotlin.com.intellij.openapi.util.Key<MemberEmission> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.declaredMemberEmission")

        /**
         * Stamped on a top-level SOURCE extension function: the whole free name its call sites are rewritten to
         * ([KtoxResolution.extensionFreeNameOf]: receiver prefix, `@NativeName` or source name, overload suffix), so a
         * declaration emitter names the declaration exactly as its calls name it. Absent for an external binding, whose
         * call is the engine's member, and for a receiver core builds no prefix for (a primitive's is each language's own).
         */
        val EXTENSION_FREE_NAME: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.extensionFreeName")

        /**
         * Stamped on every MEMBER function in the same pre-pass: whether it is one of `Any`'s
         * members by the frontend's overridden chain ([KtoxAnalysis.overridesAnyMember]) — the
         * members no interface default materializes and no `by` clause forwards. Read through
         * [KtNamedFunction.overridesAnyMember].
         */
        val OVERRIDES_ANY_MEMBER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.overridesAnyMember")

        /**
         * Stamped on every class and object: the emission of each member it INHERITS without
         * declaring, keyed by the source declaration it resolves to
         * ([KtoxAnalysis.inheritedMemberEmissions]) — what an interface default is materialized
         * under. Recorded in the same pre-pass, for the same reason.
         */
        val INHERITED_MEMBER_EMISSIONS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Map<KtNamedFunction, MemberEmission>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.inheritedMemberEmissions")

        /**
         * CLASSIFICATION tag: this bare call's callee is a LOCAL VARIABLE holding a value (a function
         * value or an `operator invoke` receiver), not a declared function — `val p = Panel(); p("x")`.
         * Languages route it through their invoke emission instead of a plain function call.
         */
        val LOCAL_INVOKE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.localInvoke")

        /**
         * CLASSIFICATION tag, on the SELECTOR of a safe call: its result can be `false` —
         * `x?.isAlive()`, `x?.flag`, `f?.invoke()`, or a result typed `Any` or `T` a Boolean may fill
         * ([stampSafeResultsThatCanBeFalse]). Lua's `recv ~= nil and call or nil` idiom degrades a
         * `false` result to `nil`; a tagged selector routes through the false-preserving
         * `ktox_safe_result` helper instead. Only stamped when the type admits a Boolean, so the
         * common case keeps the cheap idiom.
         */
        val BOOLEAN_RESULT: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.booleanResult")

        /**
         * Stamped on a TOKEN-operator binary (`a += b`, `x in xs`, `a..b`) whose synthesized operator
         * method (`plusAssign`, `contains`, `rangeTo`, …) carries a `@NativeName` on the receiver's
         * type: the FINAL method name. The token form has no identifier in the tree to rename, so the
         * name travels as a stamp; languages render it, never resolve.
         */
        val OPERATOR_NATIVE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.operatorNative")

        /**
         * A declaration's OWN effective native name (its trimmed `@NativeName` value), resolved
         * once by the lowering. Declaration emitters read these via [declaredNativeName] instead of
         * touching the annotation API - language modules never see `@NativeName`.
         */
        val DECLARED_NATIVE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.declaredNative")

        /** The `@get:NativeName` value of a property declaration (see [DECLARED_NATIVE]). */
        val DECLARED_GET_NATIVE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.declaredGetNative")

        /** The `@set:NativeName` value of a property declaration (see [DECLARED_NATIVE]). */
        val DECLARED_SET_NATIVE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.declaredSetNative")
        /** Stamped on the FILE when the lowering has processed it (distinguishes classified-absent from unlowered). */
        val LOWERED: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.lowered")

        /**
         * The MATH OP a numeric-coercion call lowers to — "min" (`coerceAtMost`), "max"
         * (`coerceAtLeast`) or "clamp" (`coerceIn`) — stamped on the selector call once core has
         * settled which OVERLOAD the call site means and normalized its arguments to plain bounds.
         *
         * The lowering used to be a name-based branch in each backend, sitting on ONE of the four
         * paths that render a call: the DIRECT dot form lowered and the safe-call forms did not, so
         * `args.getOrNull(2)?.toIntOrNull()?.coerceAtLeast(1)` emitted `__t1:coerceAtLeast(1)` —
         * indexing a lua number, thrown the first time a player passed the argument (#238). The
         * overload choice is core's alone: only core holds the PSI to unpack `coerceIn(1..9)` into
         * two bounds, and only core can see that a `String` receiver means the `Comparable` overload,
         * which no target can render as a math op.
         */
        val COERCE_LOWERING: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.coerceLowering")

        /**
         * The (start, end, exclusivity, step, direction) decomposition of a `for` loop over a NUMERIC
         * range, stamped on the [org.jetbrains.kotlin.psi.KtForExpression]. Languages render one
         * counted-loop shape from it and never inspect the range's PSI.
         *
         * Each backend used to decompose the range itself, which is why ktox-lua handled `step` and
         * ktox-js — which referenced `KotlinInfix.STEP` nowhere at all — emitted
         * `for (const i of ktox_rangeUntil(0, n) step 2)`: a file that does not parse, so every
         * function in it was lost (#238). `..<` was a second casualty of the same duplication: lua
         * matched only the `until` spelling and fell through to iterating a materialized range.
         */
        val NUMERIC_RANGE_LOOP: org.jetbrains.kotlin.com.intellij.openapi.util.Key<NumericRangeLoop> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.numericRangeLoop")

        /**
         * A stepped range (`a..b step n`, `a downTo b step n`) used as a VALUE - on the `step` binary. A `for` over
         * one is the counted loop core decomposes; anywhere else the value is every step-th value of the range, which
         * each target's runtime builds from the range it steps. It used to be refused.
         */
        val STEPPED_RANGE_VALUE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.steppedRangeValue")

        /**
         * Stamped on a LOOP that a `break@label` / `continue@label` leaves from inside a loop nested in
         * it. Every target's plain `break`/`continue` leaves the innermost loop, so such a jump needs a
         * name for its loop — a JS statement label, a lua or C++ `goto` label — and the Kotlin label
         * cannot be that name: Kotlin lets a nested loop repeat it.
         */
        val LOOP_JUMP_TARGET: org.jetbrains.kotlin.com.intellij.openapi.util.Key<LoopJumpTarget> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.jump.loopTarget")

        /**
         * Stamped on a `break` / `continue` that leaves a loop OTHER than the innermost one around it:
         * the [LoopJumpTarget.id] of the loop it leaves. Absent, the jump is the plain innermost one.
         */
        val OUTER_LOOP_JUMP: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Int> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.jump.outerLoop")

        /**
         * Stamped on a labelled `return@label`: the lambda literal
         * ([org.jetbrains.kotlin.psi.KtFunctionLiteral]) or the function it returns from, as the frontend
         * resolved the label. An emitter that writes a lambda's body in place, with no function of its
         * own, cannot let such a return through: it would leave the enclosing function instead.
         */
        val RETURN_TARGET: org.jetbrains.kotlin.com.intellij.openapi.util.Key<PsiElement> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.jump.returnTarget")

        /**
         * Stamped on a `return`, `break` or `continue` that leaves one or more LAMBDAS on its way to what
         * it leaves. Kotlin inlines those lambdas, so the jump leaves the function, lambda or loop around
         * them; every target writes a lambda as a function of its own, which a plain jump cannot leave. The
         * jump is thrown instead, carrying the token of the body it leaves ([NON_LOCAL_EXIT_TARGET]).
         */
        val NON_LOCAL_EXIT: org.jetbrains.kotlin.com.intellij.openapi.util.Key<NonLocalExit> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.jump.nonLocalExit")

        /**
         * Stamped on the function, lambda or loop that non-local exits leave, and on the one catch clause of
         * the try the lowering wraps its body in: a fresh token per run of that body, and a clause that takes
         * exactly the exits carrying it and performs their jump.
         */
        val NON_LOCAL_EXIT_TARGET: org.jetbrains.kotlin.com.intellij.openapi.util.Key<NonLocalExitTarget> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.jump.nonLocalExitTarget")

        /**
         * Stamped on a try a non-local exit can pass through — one between an exit and what it leaves, or
         * any try in an inline function, which a caller's exit reaches: its catch clauses let the exit go on.
         */
        val PASSES_NON_LOCAL_EXITS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.jump.passesNonLocalExits")

        /**
         * On the THEN branch of an `if` used as a value, where the frontend types that branch as neither nullable nor
         * Boolean: its value is never null and never false. A target whose compact conditional is unsound for those
         * two (lua's `c and a or b` takes the else for a nil or false `a`) writes the compact form where this says it
         * may, and a function called in place otherwise; it asked a syntactic whitelist before (literals, templates,
         * list and map constructions), and `val status = if (layers > 1) TOXIC else POISON` built a closure on every
         * pass (pocket2, 83 locals of the shape).
         */
        val VALUE_NEVER_NULL_OR_FALSE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.valueNeverNullOrFalse")

        /**
         * Stamped on an `if`, `when` or `try` whose branches the lowering made deliver its value themselves
         * (statementizeValueControlFlow): a statement wherever it stands, a lambda's last one included.
         */
        val STATEMENTIZED: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.jump.statementized")

        /**
         * CLASSIFICATION tag: resolution found NO user or native member for this qualified access —
         * the languages MAY apply their name-based stdlib lowerings (`size` → `#recv`/`.length`, Pair
         * indices, …). Absent on a LOWERED tree = a user member claims the name; the language must emit
         * a plain member access instead of a stdlib guess (fixes the `val size` shadow-hijack class).
         */
        /**
         * A member call or a property read on a RUNTIME CLASS's value - a StringBuilder's `append`, `length` - which
         * every target renders as the plain member it is (`sb:append(x)`, `sb.length`), never through a name-based
         * stdlib lowering: `sb.isEmpty()` measured a table's array part in lua and `sb.clear()` set a JS array's
         * length. Such a call is bound to the standard library and carries no [STDLIB_ELIGIBLE], which would
         * otherwise make it a refused "unlowered" call.
         */
        val RUNTIME_CLASS_MEMBER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.runtimeClassMember")

        /**
         * The receiver of a stdlib member call is a SET - on the receiver expression. A target whose set is an array
         * table at run time (lua) cannot tell a set from a list by the value, and Kotlin's set semantics (a hash that
         * is the sum of the members, an add that keeps one of each) are the type's, which the frontend names.
         */
        val SET_TYPED_VALUE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.setTypedValue")

        /**
         * On an expression the standard library READS as a collection - the receiver of `size`, `contains` or `map`,
         * the argument of `containsAll` - whose type is `Iterable`, `Collection` or a mutable twin and so does not say
         * whether the value is a list or a set. What reads it walks a list, so a target whose list and set are two
         * shapes hands over the list of its elements ([KtExpressionTranspiler.eitherCollectionAsList]); one whose are
         * the same shape hands over the value.
         */
        val EITHER_COLLECTION_VALUE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.eitherCollectionValue")

        /**
         * On the receiver of a member that CHANGES a collection - `add`, `addAll`, `remove`, `removeAll`, `retainAll`,
         * `clear`, and `iterator`, whose answer removes - reached through a type that does not say whether the value
         * is a list or a set. The member is the value's own class's, so the target asks the value which it is.
         */
        val EITHER_COLLECTION_TARGET: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.eitherCollectionTarget")

        /**
         * On the receiver of a standard library extension that walks the collection and ANSWERS IT BACK (`onEach`,
         * `ifEmpty`), where its type does not say whether it is a list or a set: walked as the list of its elements,
         * and answered as the value it is.
         */
        val EITHER_COLLECTION_WALKED: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.eitherCollectionWalked")

        /**
         * On a call, an operator or a read of the standard library's that answers a SET (`setOf(1)`, `xs.toSet()`,
         * `a union b`, `s - 1`, `map.keys`), and on a call of the program's own that does: the value is a set by its
         * type. A target whose set is the array its list is cannot tell by the value, and marks what is answered here
         * ([KtExpressionTranspiler.answeredSet]), so that a value held as `Any` or as a `Collection` still says which
         * it is.
         */
        /**
         * On the argument a sorted collection's factory or conversion (`sortedSetOf`, `sortedMapOf`, `toSortedSet`,
         * `toSortedMap`) hands to its `comparator` parameter, by the overload the frontend bound: `sortedSetOf(cmp, 3,
         * 1)` and `sortedSetOf(3, 1)` both start with an argument, and only the first one's orders the set. A target
         * renders the stamped argument as the comparer and the rest as the elements.
         */
        val COMPARATOR_ARGUMENT: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.resolved.comparatorArgument")

        /** The calls whose `comparator` argument [COMPARATOR_ARGUMENT] marks. */
        val SORTED_COLLECTION_FACTORIES: Set<String> = setOf("sortedSetOf", "sortedMapOf", "toSortedSet", "toSortedMap")

        /**
         * On the tail statement of a `?.let` / `?.also` lambda that [inlineSafeScopeCalls] made an `if` of: its value
         * was the lambda's and is dropped now, whatever the frontend recorded of the lambda's tail.
         */
        val SCOPE_TAIL_DROPPED: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.lowered.scopeTailDropped")

        val SET_ANSWERED: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.setAnswered")

        /**
         * A `sequence { }` / `iterator { }` builder call ([stampSequenceBuilders]): "sequence" or "iterator", what the
         * frontend bound. Its block runs lazily, a step to each value the walk asks for, which each target renders as
         * the suspension it has: a coroutine in lua, a generator in JS.
         */
        val SEQUENCE_BUILDER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.sequenceBuilder")

        /** The block of a [SEQUENCE_BUILDER] call. */
        val SEQUENCE_BUILDER_BLOCK: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.sequenceBuilderBlock")

        /** A builder's `yield(v)` / `yieldAll(xs)` ([stampSequenceBuilders]): "yield" or "yieldAll". */
        val SEQUENCE_YIELD: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.sequenceYield")

        /**
         * A builder's yield that lies inside a function of its own within the block - a lambda the lowering could not
         * write as the loop it inlines to ([lowerYieldingInlineLambdas]): a target whose suspension is lexical (a JS
         * generator) has no way to yield from there.
         */
        val SEQUENCE_YIELD_NESTED: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.sequenceYieldNested")

        /**
         * An expression of type Unit whose value the program reads - a local's initializer, an argument, an operand, a
         * receiver, a template's entry, what a function answering a value returns, a lambda's result its caller holds
         * ([stampUnitValues]): evaluated, it answers Kotlin's Unit object, which a target whose Unit is "nothing" makes.
         */
        val UNIT_VALUE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.unitValue")

        /**
         * A `java.util.TreeMap` / `TreeSet` construction ([stampSortedConstructions]): what it builds, by the overload the
         * frontend bound - a comparator, a copy in natural order, a copy keeping a sorted source's comparator.
         */
        val SORTED_CONSTRUCTION: org.jetbrains.kotlin.com.intellij.openapi.util.Key<SortedConstruction> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.sortedConstruction")

        /** The `Unit` object itself, read as a value ([stampUnitValues]): the target's Unit object. */
        val UNIT_OBJECT: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.unitObject")

        /** The members of a collection interface that change the collection, or answer what does. */
        private val COLLECTION_MUTATORS = setOf("add", "addAll", "remove", "removeAll", "retainAll", "clear")

        /** The members of the collection interfaces, which [stampEitherCollections] asks the frontend about. */
        private val COLLECTION_MEMBERS = COLLECTION_MUTATORS + setOf("size", "isEmpty", "contains", "containsAll", "iterator")

        /**
         * The receiver of a stdlib member call is a MAP - on the receiver expression. What `m.iterator()` walks (the
         * entries) and what its `remove` reaches (the map) are the type's, which the frontend names.
         */
        val MAP_TYPED_VALUE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.mapTypedValue")

        val STDLIB_ELIGIBLE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.stdlibEligible")

        /**
         * CLASSIFICATION tag: this call is a member of a class the PROGRAM declares, settled by the
         * lowering itself — no name-based classification may touch it.
         *
         * The tag exists because a call the lowering SYNTHESIZES has no type to resolve. The
         * destructuring rewrite builds `__ktox_d.componentK()` from an element it has already typed
         * as a program class, but the synthesized receiver is a fresh parameter the binding context
         * knows nothing about, so the name-based pass saw an untyped receiver calling `component1` —
         * a name [KotlinMetadata.MAP_MEMBERS] registers for `Map.Entry` — stamped it
         * [STDLIB_ELIGIBLE], and lua's unlowered-member guard failed the BUILD on the most ordinary
         * data class there is. `component3` is not in that registry, so the same destructuring
         * failed at arities 1 and 2 and compiled at 3.
         */
        val DECLARED_MEMBER_CALL: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.declaredMemberCall")

        /**
         * The property's emitted STORAGE name, stamped on the `this.<name>` node the lowering
         * synthesizes for Kotlin's `field` keyword ([rewriteBackingFieldReference]).
         *
         * Whether an identifier IS `field` is a question only core can answer — it is a soft keyword,
         * so a string LITERAL, a lambda PARAMETER and a METHOD of that name all read the same to a
         * text pass, and all three used to be rewritten by one (pocket2 KTOX-ISSUES #244, #251).
         * The stamp is the other half: the synthesized node LOOKS like an ordinary member read, so
         * every pass that would route a property access through its own accessor is fenced off it —
         * the lowering's read/write/inc-dec rewrites skip a stamped node, and
         * [KtExpressionTranspiler.resolveQualifiedPropertyAccess] answers STORAGE for one, which is
         * where every emission-side write shape asks. Without that fence a getter reading `field`
         * becomes `self:getStrength()` inside `Weather:getStrength` — unbounded recursion where a
         * field read was written.
         *
         * The NAME is the storage each backend already used: the dynamic targets carry it on the
         * instance (`self.quantity`), C++ in a slot of its own beside the accessors
         * (`__quantity_field`), rendered through [KtExpressionTranspiler.transpileBackingFieldAccess].
         */
        val BACKING_FIELD_REF: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.backingFieldRef")

        /**
         * Stamped on a [org.jetbrains.kotlin.psi.KtPropertyAccessor] whose body reads or writes the
         * backing field (see [BACKING_FIELD_REF]) — the answer to "does this property need storage
         * behind its accessors?", which C++ asks to decide whether to declare one.
         *
         * It used to ask a `Regex("\\bfield\\b")` over the accessor's SOURCE text, so `get() = "field"`
         * and `get() = field(3)` both allocated a slot for a property that has none.
         */
        val ACCESSOR_USES_BACKING_FIELD: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.accessorUsesBackingField")

        /**
         * CLASSIFICATION tag: a constructor call of a CLASSPATH Kotlin data class with no declaration
         * in this source set (a typed value shape from a types jar, e.g. an engine-event payload).
         * [ExternalDataLiteral.keys] holds the literal key per argument, in argument order (named
         * arguments already resolved to their param's key). Whether the class reaches the emitted
         * program is a LANGUAGE fact (each language's symbol index knows its transpiled artifacts):
         * with no artifact, `new X(...)` / `X:new(...)` would crash, so dynamic-object languages
         * render a native literal; with one (e.g. a `:shared` module jar bundling its transpiled
         * output), ordinary construction stands.
         */
        val EXTERNAL_DATA_LITERAL: org.jetbrains.kotlin.com.intellij.openapi.util.Key<ExternalDataLiteral> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.kind.externalDataLiteral")

        /** The Kotlin scope functions the lowering classifies. */
        private val SCOPE_FUNCTIONS =
            setOf("let", "also", "apply", "run", "takeIf", "takeUnless", "with")

        /**
         * Names the language modules dispatch on for NAME-BASED stdlib CALL lowerings (collection/map/
         * string helpers, scope functions, Pair `to`, `toString`, math int extensions, …). The lowering
         * classifies selector calls with these names as [STDLIB_ELIGIBLE] when NO user symbol claims
         * them for the receiver; the language stdlib branches are gated on the tag (via
         * [isStdlibEligibleCall]) so a user member merely sharing a stdlib name is never hijacked.
         */
        private val STDLIB_CALL_NAMES: Set<String> =
            SCOPE_FUNCTIONS +
                KotlinMetadata.ITERABLE_FUNCTIONS +
                // The FULL mutable surface, not just the routed subset: a mutator core does not
                // classify never reaches the emitters' stdlib branches at all, so it slipped
                // straight out as a verbatim method call on a native array/table — clean output,
                // missing method at runtime (#220/#221). Emitters lower it or reject it by name.
                KotlinMetadata.MUTABLE_COLLECTION_MEMBERS +
                // The FULL map surface for the same reason: a map member core does not classify
                // never reaches the emitters' stdlib branches, so it slipped out as a verbatim
                // member call on a JS Map / lua table that has no such method.
                KotlinMetadata.MAP_MEMBERS +
                KotlinMetadata.SET_ALGEBRA_FUNCTIONS +
                KotlinMetadata.GROUPING_FUNCTIONS +
                KotlinMetadata.COMPARATOR_MEMBERS +
                KotlinMetadata.TUPLE_COMPONENT_FUNCTIONS.keys +
                KotlinMetadata.STRING_FUNCTIONS +
                // The Char surface was in NO dispatch set, so `c.isDigit()` was never classified at
                // all — not stdlib-eligible, so no emitter branch and no reject guard, and the call
                // went out as a verbatim member on the one-character string a Char lowers to. The
                // registry existed; nothing consulted it (#235).
                KotlinMetadata.CHAR_FUNCTIONS +
                KotlinMetadata.KOTLIN_MATH_INT_EXTENSION_FUNCTIONS +
                setOf(
                    "to", "toString", "get", "set", "size", "length", "put", "iterator",
                    "keys", "values", "entries", "contains", "zip", "matches",
                    "absoluteValue", "coerceIn", "coerceAtMost", "coerceAtLeast",
                    "println", "print",
                )

        /**
         * Receiver types the STDLIB owns outright: a member call on one of these is the stdlib's,
         * whatever else in the module happens to share the name, because no user declaration can
         * add a member to them. The collections have their own (structural) check —
         * `resolvesToCollectionType` — since their receivers are frequently untypeable.
         */
        private val STDLIB_OWNED_RECEIVER_TYPES: Set<String> =
            setOf("String", "CharSequence", "Char", "Int", "Long", "Short", "Byte", "Float", "Double", "Boolean")

        /**
         * FQN prefixes of the types NO target emits as an object of its own — a value of one of
         * these is a native array/table/scalar by the time a callback receives it, so no member
         * a Kotlin signature promises on it exists to be called.
         */
        private val STDLIB_TYPE_PACKAGES: List<String> = listOf("kotlin.", "java.", "javax.", "kotlinx.")

        /**
         * Names the language modules dispatch on for NAME-BASED stdlib BARE-call lowerings
         * (collection/map/sequence constructors, scalar min/max, kotlin.math, println/print, bare
         * scope functions). Classified separately from [STDLIB_CALL_NAMES] because bare calls have
         * different claim rules — a top-level user function CAN be a bare-call target.
         */
        private val STDLIB_BARE_NAMES: Set<String> =
            SCOPE_FUNCTIONS +
                KotlinMetadata.RESULT_FUNCTIONS +
                KotlinMetadata.SCALAR_MINMAX_FUNCTIONS.keys +
                KotlinMetadata.KOTLIN_MATH_FUNCTIONS +
                KotlinMetadata.LIST_CONSTRUCTORS +
                KotlinMetadata.NOT_NULL_LIST_CONSTRUCTORS +
                KotlinMetadata.NOT_NULL_SET_CONSTRUCTORS +
                KotlinMetadata.SEQUENCE_CONSTRUCTORS +
                KotlinMetadata.MAP_CONSTRUCTORS +
                KotlinMetadata.COLLECTION_CLASS_CONSTRUCTORS.keys +
                // `error`/`TODO` throw in Kotlin, and a bound call is lowered to that throw
                // ([lowerThrowingStandardCalls]). Classified here as well, so an emitter can still answer a call
                // the frontend did not bind; a user function named `error` still claims the call as ever.
                setOf("println", "print", "repeat", "error", "TODO") +
                // The precondition family. None of these were classified, so they emitted as bare
                // calls to functions that do not exist — and both targets have a `require` of their
                // OWN: in Lua it is the module loader, so `require(x > 0)` with the precondition
                // SATISFIED aborts the caller with "string expected, got boolean"; in a CommonJS
                // context JS `require(true)` throws MODULE_NOT_FOUND either way.
                setOf("require", "requireNotNull", "check", "checkNotNull") +
                // The comparator factories, and the length-driven array factory. None were
                // classified, so `xs.sortedWith(compareBy { … })` and `arrayOfNulls<Int>(3)` emitted
                // bare calls to globals that exist in NEITHER runtime — while `sortedWith` itself was
                // lowered and correct, which left the whole comparator surface unreachable.
                KotlinMetadata.COMPARATOR_FACTORIES +
                setOf(KotlinMetadata.ARRAY_OF_NULLS) +
                // The SIZED collection factories. They look like class constructors and are FUNCTIONS,
                // so without classification both emitters reached their constructor default:
                // `new Array(3, fn)` is the TWO-element array [3, fn] in JS and `Array:new(3, fn)`
                // indexes a nil global in lua.
                KotlinMetadata.SIZED_COLLECTION_FACTORIES.keys

        /**
         * The range operators' CALL spelling mapped to the INFIX spelling that means the same thing.
         * `a.until(b)` and `a until b` are one function; only the infix form was ever lowered, so the
         * call form emitted a method call on a number — a lua SYNTAX error for `until` (a lua keyword)
         * and a TypeError in JS (#238).
         */
        private val RANGE_OPERATOR_SPELLINGS: Map<String, String> =
            mapOf(
                KotlinInfix.UNTIL to KotlinInfix.UNTIL,
                KotlinInfix.DOWN_TO to KotlinInfix.DOWN_TO,
                KotlinInfix.STEP to KotlinInfix.STEP,
                KotlinInfix.RANGE_TO to "..",
                KotlinInfix.RANGE_UNTIL to "..<",
            )

        /** Compound-assignment tokens mapped to their binary operator. */
        private val COMPOUND_OPS =
            mapOf(
                org.jetbrains.kotlin.lexer.KtTokens.PLUSEQ to "+",
                org.jetbrains.kotlin.lexer.KtTokens.MINUSEQ to "-",
                org.jetbrains.kotlin.lexer.KtTokens.MULTEQ to "*",
                org.jetbrains.kotlin.lexer.KtTokens.DIVEQ to "/",
                org.jetbrains.kotlin.lexer.KtTokens.PERCEQ to "%",
            )

        /**
         * Stamped on every declaration the lowering SYNTHESIZES. No descriptor exists for one —
         * K1 analyzed the file before the lowering mutated it — so the on-demand analysis path
         * must answer from the existing trace instead of analyzing it (which fails the build:
         * "Descriptor wasn't found for declaration").
         */
        val SYNTHESIZED_DECLARATION: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.synthesized.declaration")

        /** The operator names [lowerKPropertyParameters] scopes its retype to. */
        private val DELEGATE_OPERATOR_NAMES = setOf("getValue", "setValue", "provideDelegate")

        /** The KProperty family by simple name — the retype's fallback test when analysis is unavailable. */
        private val KPROPERTY_SIMPLE_NAMES =
            setOf(
                "KProperty", "KProperty0", "KProperty1", "KProperty2",
                "KMutableProperty", "KMutableProperty0", "KMutableProperty1", "KMutableProperty2",
            )

        /** Assignment/compound-assignment tokens — a qualified LHS keeps the emission write hooks. */
        private val ASSIGNMENT_TOKENS =
            org.jetbrains.kotlin.com.intellij.psi.tree.TokenSet.create(
                org.jetbrains.kotlin.lexer.KtTokens.EQ,
                org.jetbrains.kotlin.lexer.KtTokens.PLUSEQ,
                org.jetbrains.kotlin.lexer.KtTokens.MINUSEQ,
                org.jetbrains.kotlin.lexer.KtTokens.MULTEQ,
                org.jetbrains.kotlin.lexer.KtTokens.DIVEQ,
                org.jetbrains.kotlin.lexer.KtTokens.PERCEQ,
            )
    }

    private val factory by lazy { KtPsiFactory(resolution.file.project, markGenerated = false) }

    /** Distinguishes the locals [hoistExpressionJumpElvis] introduces within one file. */
    private var expressionElvisCounter = 0

    /** Source-class lookup for the extension-receiver native classifier (#151). */
    private val sourceClassResolver: (String) -> org.jetbrains.kotlin.psi.KtClassOrObject? = { simple ->
        resolution.resolveSymbols(simple).filterIsInstance<org.jetbrains.kotlin.psi.KtClassOrObject>().firstOrNull()
    }

    /** Monotonic suffix for synthesized hoist locals (unique per lowering pass / file). */
    private var hoistCounter = 0

    /**
     * Hoists a COMPLEX receiver into a synthesized local (`val __ktox_recvN = <receiver>`) inserted
     * before the statement [anchor] is in, replacing the receiver in place with a reference to
     * the local. Rewrites that must mention the receiver twice (compound writes, inc/dec) keep
     * Kotlin's evaluate-ONCE receiver semantics this way. The statement is reached through nodes
     * that always evaluate [anchor] ([liftStep]); an effectful receiver was already lifted by
     * [lowerEffectfulCompoundTargets], so what arrives here is a path of reads, whose one mention
     * ahead of the statement is the same program. Returns the replacement name reference, or null
     * when there is no statement to insert before (a braceless branch, a short-circuit operand).
     */
    private fun hoistReceiver(
        anchor: KtExpression,
        receiverExpr: KtExpression,
        owner: KtClassOrObject?,
    ): KtExpression? {
        var statement: PsiElement = anchor
        var parent: PsiElement = anchor.parent ?: return null
        while (parent !is org.jetbrains.kotlin.psi.KtBlockExpression) {
            if (liftStep(parent, statement) != LiftStep.THROUGH) return null
            statement = parent
            parent = parent.parent ?: return null
        }
        val block: org.jetbrains.kotlin.psi.KtBlockExpression = parent
        val name = "__ktox_recv${hoistCounter++}"
        val property = factory.createProperty("val $name = __ktox_e")
        val init = property.initializer ?: return null
        val nameRef = factory.createExpression(name)
        val receiverNode = receiverExpr.node
        receiverExpr.parent.node.replaceChild(receiverNode, nameRef.node)
        init.parent.node.replaceChild(init.node, receiverNode)
        block.node.addChild(property.node, statement.node)
        block.node.addChild(factory.createNewLine().node, statement.node)
        // The walker's child snapshot was taken before this insertion — lower the hoisted
        // subtree explicitly (the moved receiver may itself need rewriting).
        var effective: PsiElement = property
        var previous: PsiElement? = null
        while (previous !== effective) {
            previous = effective
            effective = dispatchNode(effective, owner)
        }
        lowerChildren(effective, owner)
        return nameRef
    }

    /**
     * Runs one pass of [lower] under its own timing counter (`-Dktox.timing=true`, printed with the task's
     * cumulative counters): which pass a slow file pays for is measured, never guessed.
     */
    private inline fun pass(
        name: String,
        block: () -> Unit,
    ) = KtoxTiming.count("pass.$name", block)

    fun lower(file: KtFile) {
        // Per-declaration oracle priming: each top-level declaration's K1 analysis must run
        // BEFORE this pass mutates it (analysis of half-rewritten Kotlin sees broken code).
        // Priming here — not whole-module up front — keeps analysis cost proportional to the
        // declarations actually transpiled (incremental builds analyze only the changed file).
        pass("prime") { for (declaration in file.declarations) KtoxAnalysis.prime(declaration) }
        // Before anything stamps: every rewrite below sees the imported spelling, and the nodes this
        // moves keep the frontend's bindings.
        pass("flattenPackageQualifiers") { flattenPackageQualifiers(file) }
        pass("flattenNestedTypeQualifiers") { flattenNestedTypeQualifiers(file) }
        // And before anything resolves a callee by name: a SECONDARY constructor is a factory function from here on,
        // and every call that reached the constructor reaches the factory.
        pass("lowerSecondaryConstructors") { lowerSecondaryConstructors(file) }
        // And before anything reads a receiver: a nullable receiver Kotlin knows is there is the value it holds,
        pass("writeNullDroppingReceivers") { writeNullDroppingReceivers(file) }
        // a CharSequence that is no String is read by its characters where the standard library reads them,
        pass("readCharSequencesAsText") { readCharSequencesAsText(file) }
        // and a container that is no list is read by the receiver it shows.
        pass("writeImplicitContainerReceivers") { writeImplicitContainerReceivers(file) }
        pass("loopMapsByTheirEntries") { loopMapsByTheirEntries(file) }
        // A member extension is the member taking its extension receiver as its first argument.
        pass("lowerMemberExtensions") { lowerMemberExtensions(file) }
        // An object expression's member reads and writes an enclosing class's member through the captured outer instance.
        pass("lowerObjectExpressionOuterReads") { lowerObjectExpressionOuterReads(file) }
        // And one whose property initializers read the object itself is built in order.
        pass("stampObjectLiteralsBuiltInOrder") { stampObjectLiteralsBuiltInOrder(file) }
        // An INNER class takes its outer instance as a constructor parameter, and reads its outer's members through it.
        pass("lowerInnerClasses") { lowerInnerClasses(file) }
        // A VALUE class's members are free functions over the underlying value the class erases to.
        pass("lowerValueClassMembers") { lowerValueClassMembers(file) }
        // An `object : Comparator<T> { compare }` is the comparator value `Comparator<T> { a, b -> }` is.
        pass("lowerComparatorObjects") { lowerComparatorObjects(file) }
        // A mutable collection's `+=` / `-=` is the mutation it is - on the pristine tree, before any pass rebuilds the
        // assignment and leaves an operator the frontend never saw.
        pass("lowerCollectionCompoundAssignments") { lowerCollectionCompoundAssignments(file) }
        // And `key in map` is the map's test of a KEY, which the frontend can still say here.
        pass("lowerMapKeyTests") { lowerMapKeyTests(file) }
        pass("lowerStandardLibraryEquals") { lowerStandardLibraryEquals(file) }
        // An operator bound to an EXTENSION operator the program declares is the call of that extension - on the pristine
        // tree too, while the frontend can still say which operator function each one is.
        pass("stampDefaultToStrings") { stampDefaultToStrings(file) }
        pass("stampElementDeepEqualities") { stampElementDeepEqualities(file) }
        pass("lowerUnitStatements") { lowerUnitStatements(file) }
        pass("stampUnitValues") { stampUnitValues(file) }
        pass("stampSortedConstructions") { stampSortedConstructions(file) }
        pass("lowerExtensionOperators") { lowerExtensionOperators(file) }
        pass("lowerMemberIndexOperators") { lowerMemberIndexOperators(file) }
        // A val evaluated at load that reads another declaration waits for its first read, as Kotlin's objects do.
        pass("lowerDeferredLoadTimeVals") { lowerDeferredLoadTimeVals(file) }
        // And what each untyped `by lazy` answers, while its value is still a node the frontend typed.
        pass("stampLazyValueTypes") { stampLazyValueTypes(file) }
        // And before anything STAMPS a name: a reserved-word local or top-level declaration is respelled here, so
        // every stamp taken from a declaration or a reference below carries the spelling the emitters write.
        pass("renameSelfCollisions") { renameSelfCollisions(file) }
        // And a local its own block reads something else by, before the local is declared.
        pass("renameLocalsDeclaredAfterAUseOfTheirName") { renameLocalsDeclaredAfterAUseOfTheirName(file) }
        // `String.format(f, a)` is `f.format(a)`: one spelling for the member every target renders.
        pass("lowerStringCompanionFormat") { lowerStringCompanionFormat(file) }
        // And a String member's IntRange overload its two-Int one: `s.substring(1..2)` is `s.substring(1, 3)`.
        pass("lowerStringRangeOverloads") { lowerStringRangeOverloads(file) }
        // A `for` over a program's own `operator fun iterator()` is a while over hasNext/next.
        pass("lowerProgramIteratorLoops") { lowerProgramIteratorLoops(file) }
        // And what the loops left walk and the classes that are walked (ITERATION_DISPATCH, KOTLIN_ITERATION).
        pass("stampIteration") { stampIteration(file) }
        // A `tailrec` function is the loop Kotlin compiles it to.
        pass("lowerTailrecFunctions") { lowerTailrecFunctions(file) }
        pass("stampResolvedTargets") { stampResolvedTargets(file) }
        pass("lowerJdkComparatorCombinators") { lowerJdkComparatorCombinators(file) }
        pass("stampSequenceBuilders") { stampSequenceBuilders(file) }
        pass("lowerYieldingInlineLambdas") { lowerYieldingInlineLambdas(file) }
        // A SAM constructor call is its one converted argument.
        pass("lowerSamConstructorCalls") { lowerSamConstructorCalls(file) }
        pass("stampSafeResultsThatCanBeFalse") { stampSafeResultsThatCanBeFalse(file) }
        // Which same-file declarations each top-level declaration's load-time code reads: only the pristine tree has the
        // bindings that answer it.
        pass("KtoxLoadOrder.stamp") { KtoxLoadOrder.stamp(file) }
        // What each wildcard import stands for, while every reference still carries its binding.
        pass("stampWildcardImports") { stampWildcardImports(file) }
        pass("stampReturnTargets") { stampReturnTargets(file) }
        // A data object's generated toString.
        pass("stampDataObjects") { stampDataObjects(file) }
        // Reified type parameters, their arguments and the checks against them.
        pass("stampReifiedTypes") { stampReifiedTypes(file) }
        // Which vararg parameters may receive a null, while their declarations still carry their bindings.
        pass("stampNullableVarargs") { stampNullableVarargs(file) }
        // A standard library exception's message and cause, and the checks against value classes.
        pass("stampStdlibExceptionConstructions") { stampStdlibExceptionConstructions(file) }
        pass("stampValueClassChecks") { stampValueClassChecks(file) }
        // And the checks against an enum, and the receivers that may hold an entry of one.
        pass("stampEnumTypeChecks") { stampEnumTypeChecks(file) }
        pass("stampEnumEntryReceivers") { stampEnumEntryReceivers(file) }
        pass("stampEitherCollections") { stampEitherCollections(file) }
        pass("stampSetsAnswered") { stampSetsAnswered(file) }
        pass("stampComparatorArguments") { stampComparatorArguments(file) }
        pass("stampGroupingMembers") { stampGroupingMembers(file) }
        pass("stampMemberEmissions") { stampMemberEmissions(file) }
        // A PRE-pass for the same reason as the stamping above: the frontend is the only source for
        // the synthesized lambda's arity and receiver type, and it can only be asked about the
        // pristine reference node.
        pass("bindBareExtensionReferences") { bindBareExtensionReferences(file) }
        // A constructor reference (`::Pt`) is the lambda calling the constructor.
        pass("rewriteConstructorReferences") { rewriteConstructorReferences(file) }
        pass("rewriteUnboundMemberReferences") { rewriteUnboundMemberReferences(file) }
        // And a reference bound to an enum's entry, whose members are functions taking the entry.
        pass("rewriteBoundEnumMemberReferences") { rewriteBoundEnumMemberReferences(file) }
        pass("lowerPropertyReferences") { lowerPropertyReferences(file) }
        // After that rewrite, which can leave a lambda where a reference was called: `C::f.invoke(c, 3)`.
        pass("parenthesizeLambdaCallees") { parenthesizeLambdaCallees(file) }
        // And `x.inc()` / `x.dec()` on a number - Kotlin's `x + 1` / `x - 1`, which a `Int::inc` reference leaves too -
        // before the arithmetic stamps read the operands.
        pass("lowerNamedIncDec") { lowerNamedIncDec(file) }
        // An enum's getter-only body property is a member function, and each read of it that function's free call.
        pass("lowerEnumGetterProperties") { lowerEnumGetterProperties(file) }
        // And its companion's, the accessor every read of it calls.
        pass("lowerEnumCompanionAccessors") { lowerEnumCompanionAccessors(file) }
        // An enum member the ENTRIES override is one member switching on the entry, before the members leave the enum.
        pass("lowerEnumEntryBodies") { lowerEnumEntryBodies(file) }
        // What an enum stores for its entries, and what its initializers and constructors do, runs where it is declared.
        pass("lowerEnumConstruction") { lowerEnumConstruction(file) }
        // A default an enum takes runs for a bare entry: the members its body reaches are reached through `this`.
        pass("lowerDefaultsEnumsTake") { lowerDefaultsEnumsTake(file) }
        // After the stamps it reads: which members a body's bare names reach, and each member's emitted name.
        pass("lowerEnumMemberFunctions") { lowerEnumMemberFunctions(file) }
        // Before any rewrite moves a call: the receiver's own type is what says a `compareTo` compares numbers.
        pass("lowerNumericCompareTo") { lowerNumericCompareTo(file) }
        // And a Double's / Float's isNaN / isInfinite / isFinite, core's rules as well.
        pass("lowerNumberPredicates") { lowerNumberPredicates(file) }
        // kotlin.math's PI and E: the doubles they are.
        pass("lowerMathConstants") { lowerMathConstants(file) }
        // `Char(code)`: the conversion every target renders.
        pass("lowerCharFromCode") { lowerCharFromCode(file) }
        // And what says an ordering compares ENUM values, which order by ordinal in every target.
        pass("lowerEnumComparisons") { lowerEnumComparisons(file) }
        // A local `by lazy` is its lambda, a cached value and a getter every read calls.
        pass("lowerLocalLazyProperties") { lowerLocalLazyProperties(file) }
        // `buildString { }` is `StringBuilder().apply { }.toString()`, which every target renders piecewise.
        pass("lowerBuildString") { lowerBuildString(file) }
        // And `buildList { }` / `buildSet { }` / `buildMap { }` the mutable collection the block fills.
        pass("lowerBuildCollections") { lowerBuildCollections(file) }
        // And `xs.joinTo(buffer, ...)` the buffer's append of `xs.joinToString(...)`.
        pass("lowerJoinTo") { lowerJoinTo(file) }
        // And `v in a..b` over numbers or Chars the comparisons it is.
        pass("lowerRangeMembership") { lowerRangeMembership(file) }
        // And `enumValueOf<E>(..)` / `enumValues<E>()` / `enumEntries<E>()` over a concrete enum its own members.
        pass("lowerReifiedEnumFunctions") { lowerReifiedEnumFunctions(file) }
        // And the NAMED forms of the numeric operators (`a.rem(b)`, `a.and(b)`, `a.inv()`, `a.mod(b)`), which only
        // Kotlin spells as calls.
        pass("lowerNamedNumericOperators") { lowerNamedNumericOperators(file) }
        // `(a until b).step(n)` is `a until b step n`: one spelling for the targets to render.
        pass("lowerNamedStep") { lowerNamedStep(file) }
        pass("lowerRangeConstructors") { lowerRangeConstructors(file) }
        // And `s.plus(x)` on a String and `a.to(b)`, Kotlin's own, the `+` and the `to` they name.
        pass("lowerNamedPlusAndTo") { lowerNamedPlusAndTo(file) }
        // And a text's line sequence the sequence of its lines.
        pass("lowerLineSequence") { lowerLineSequence(file) }
        pass("lowerCharSequenceIterator") { lowerCharSequenceIterator(file) }
        pass("lowerTupleCopies") { lowerTupleCopies(file) }
        // Alongside it, and for the same reason: what `Int.MAX_VALUE` and `Double.NaN` ARE is core's to say.
        pass("stampNumericTypeConstants") { stampNumericTypeConstants(file) }
        // And which values print as FLOATING ones, which only the static type says.
        pass("stampFloatingStringForms") { stampFloatingStringForms(file) }
        // And which steps (`c++`, `--c`) have their VALUE read, which is a question about where they stand.
        pass("stampStepValues") { stampStepValues(file) }
        // And which of those are FLOATS, whose every operation rounds to 24 bits where a double-only target would
        // keep 53 — the same question about the static type, asked while the tree still carries it.
        pass("stampFloatPrecision") { stampFloatPrecision(file) }
        // And which are INTS, whose every `+ - * /` wraps at 32 bits where a double-only target would not.
        pass("stampIntArithmetic") { stampIntArithmetic(file) }
        // And which `toInt`/`toFloat` calls CONVERT a number rather than parse a string, which is the receiver's
        // type and nothing else.
        pass("stampNumericConversions") { stampNumericConversions(file) }
        // And which containers can hold a NULL, for a target whose own container cannot represent one.
        pass("stampNullableSlots") { stampNullableSlots(file) }
        // And where such a container meets code ktox does not emit, which is where that target is blind.
        pass("stampNullBoundaries") { stampNullBoundaries(file) }
        // And which references Kotlin NARROWED here, which only the frontend knows and only about its own tree.
        pass("stampSmartCasts") { stampSmartCasts(file) }
        // And a range's first / last / step read.
        pass("stampRangeBoundReads") { stampRangeBoundReads(file) }
        pass("stampNamedIndexedGets") { stampNamedIndexedGets(file) }
        pass("stampValuesNeverNullOrFalse") { stampValuesNeverNullOrFalse(file) }
        // And an enum's companion members, and every reference bound to one.
        pass("stampEnumCompanionMembers") { stampEnumCompanionMembers(file) }
        // And the range checks and maxOf / minOf over Comparables that are not numbers.
        pass("stampComparableRangeChecks") { stampComparableRangeChecks(file) }
        pass("stampComparableMinMax") { stampComparableMinMax(file) }
        // And what Kotlin INFERRED a generic call's type arguments to be, since a statically typed target's own
        // inference is not Kotlin's.
        pass("stampResolvedTypeArguments") { stampResolvedTypeArguments(file) }
        // And which defaults read their function's own scope, which only the callee can evaluate.
        pass("stampCalleeScopeDefaults") { stampCalleeScopeDefaults(file) }
        // And which arguments are FUNCTION values, and which receivers are Comparators: the same question, for the emitters.
        pass("stampValueKinds") { stampValueKinds(file) }
        // And, while the frontend can still say which argument fills which slot: a call whose NAMED arguments are
        // written out of their declared order evaluates them where they are WRITTEN, not where they land.
        pass("lowerOutOfOrderNamedArguments") { lowerOutOfOrderNamedArguments(file) }
        // A standard-library call's named arguments in their declared order, which is the only order the emitters
        // know for them.
        pass("orderStandardLibraryArguments") { orderStandardLibraryArguments(file) }
        // A compound assignment or step through a SAFE call is that statement inside `?.let`, which every target
        // renders; written as an assignment to the safe read, none of them loaded.
        pass("lowerSafeCompoundTargets") { lowerSafeCompoundTargets(file) }
        // And a compound assignment's TARGET runs its effect once, whatever `target = target op value` a language
        // writes for it.
        pass("lowerEffectfulCompoundTargets") { lowerEffectfulCompoundTargets(file) }
        // Which qualified accesses reach a PLAIN property of the receiver's own class - after the lifts above, whose
        // temps carry the receiver's type.
        pass("stampPlainMemberAccesses") { stampPlainMemberAccesses(file) }
        // Which `in` memberships the frontend bound to a program's own `contains`.
        pass("stampUserContains") { stampUserContains(file) }
        pass("stampUserSteps") { stampUserSteps(file) }
        // And every Regex built: the runtime's Regex value, with its options as flags.
        pass("stampRegexValues") { stampRegexValues(file) }
        pass("stampSeededRandoms") { stampSeededRandoms(file) }
        // And every receiver the frontend types as a Sequence.
        pass("stampSequenceValues") { stampSequenceValues(file) }
        // Which `copy` calls are a data class's, and in what order its properties come.
        pass("stampDataClassCopies") { stampDataClassCopies(file) }
        // Which enclosing locals each object literal reads, and which of them are boxed for it.
        pass("stampObjectLiteralCaptures") { stampObjectLiteralCaptures(file) }
        // An entry's name and ordinal read where no enum in particular is named: asked of the program's enums.
        pass("lowerErasedEnumReads") { lowerErasedEnumReads(file) }
        // Which reads answer an ENUM's identity, which only the frontend's classifier knows.
        pass("stampEnumIdentityReads") { stampEnumIdentityReads(file) }
        // Right after the stamps it reads, and before everything that handles a jump in a value position: what it
        // writes is a `throw`.
        pass("lowerThrowingStandardCalls") { lowerThrowingStandardCalls(file) }
        // What a NATIVE enum's value cannot know about itself (its name, its ordinal, its enum's entries, Kotlin's
        // order) is decided here, from the declaration on the classpath, while the tree still has the frontend's
        // types — and written as the `when` a person would write, which every target already renders. AFTER the
        // throwing calls, whose message template is a string conversion like any other.
        pass("KtoxNativeEnumLowering") {
            KtoxNativeEnumLowering(
                file,
                factory,
                programEnum = { fqn ->
                    resolution.resolveSymbols(fqn.substringAfterLast('.')).filterIsInstance<KtClass>().firstOrNull {
                        it.isEnum() && it.fqName?.asString() == fqn
                    }
                },
                ownToStringOf = { ownToStringOf(it) },
                erasedEnumString = { erasedEnumRead(file, "toString") },
            ).lower()
        }
        // Again, because that pass WRITES `name` reads of its own (an enum prints by its entry's name), and a target
        // that needs the enum named reads the stamp rather than asking.
        pass("stampEnumIdentityReads") { stampEnumIdentityReads(file) }
        // A PRE-pass because what it writes are ordinary members: every rewrite below, the `self`
        // rename included, has to see the forwarders as the hand-written overrides they stand in for.
        pass("lowerSupertypeDelegation") { lowerSupertypeDelegation(file) }
        // BEFORE the delegate lowering that synthesizes the getValue/setValue CALLS: those call
        // sites pass a plain string, so the operator bodies have to already read one.
        pass("lowerKPropertyParameters") { lowerKPropertyParameters(file) }
        // A top-level property whose accessors keep a value is a storage property and its accessors over it.
        pass("lowerTopLevelBackingFields") { lowerTopLevelBackingFields(file) }
        // A PRE-pass for lowerSupertypeDelegation's reason — what it writes are ordinary members,
        // and every rewrite below (the `self` rename included) has to see them as hand-written.
        pass("lowerPropertyDelegation") { lowerPropertyDelegation(file) }
        // A Kotlin local/param literally named `self` shadows Lua's method receiver
        // (#106): pre-pass rename to `self_` before any other rewrite sees the tree.
        // A PRE-pass, before the one below: the `if` it writes for a `?.let` a jump leaves is a statement from then on.
        pass("inlineSafeScopeCalls") { inlineSafeScopeCalls(file) }
        // A PRE-pass: it turns value positions into statements, which every rewrite below then sees as the
        // ordinary statements they are.
        pass("statementizeValueControlFlow") { statementizeValueControlFlow(file) }
        // A PRE-pass for the same reason: an expression body a jump cannot stay in becomes a block.
        pass("blockBodiesForJumps") { blockBodiesForJumps(file) }
        // A PRE-pass, unlike its lambda twin, because it replaces ONE statement with several: the
        // walker's child snapshot predates the insertion, so rewriting mid-walk would leave both the
        // moved initializer and the new locals unlowered.
        pass("rewriteComponentNDestructuringStatements") { rewriteComponentNDestructuringStatements(file) }
        pass("lowerChildren") { lowerChildren(file, owner = null) }
        pass("stampOuterLoopJumps") { stampOuterLoopJumps(file) }
        pass("lowerNonLocalExits") { lowerNonLocalExits(file) }
        // LAST: what each `when` answers, the ones the lowerings above wrote included.
        pass("stampWhenValueTypes") { stampWhenValueTypes(file) }
        // And which property initializers read a constructor's own parameter — after every lowering that WRITES a
        // property, the `by` delegate among them.
        pass("stampConstructorParameterInitializers") { stampConstructorParameterInitializers(file) }
        file.putUserData(LOWERED, true)
        // LAST, after every rewrite: which interface DEFAULTS each class still owes - a delegating class's synthesized
        // forwarders and every other lowered member count as provided.
        pass("stampOwedInterfaceDefaults") { stampOwedInterfaceDefaults(file) }
    }

    /**
     * Lowers every `return`, `break` and `continue` in [file] that leaves a lambda on its way to what it
     * leaves. Kotlin inlines such lambdas, so the jump leaves the function, lambda or loop around them;
     * every target writes a lambda as a function of its own, which a plain jump cannot leave. The jump is
     * stamped [NON_LOCAL_EXIT] for the emitters to throw, and the body it leaves is wrapped here in a try
     * whose one catch clause ([NON_LOCAL_EXIT_TARGET]) takes exactly those exits and performs the jump.
     * Every try an exit can pass through is marked [PASSES_NON_LOCAL_EXITS]. The last pass, so the wraps
     * describe the tree the emitters render.
     *
     * A non-local return used to be refused outright (pocket2 KTOX-ISSUES #191, #242), which left valid
     * Kotlin untranslatable in every target; a non-local `break` or `continue` did not load at all.
     */
    private fun lowerNonLocalExits(file: KtFile) {
        for (function in file.collectDescendantsOfType<KtNamedFunction>()) {
            if (!function.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.INLINE_KEYWORD)) continue
            // A caller's exit passes through the inline function's own tries on its way out.
            for (tryExpression in function.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtTryExpression>()) {
                tryExpression.putUserData(PASSES_NON_LOCAL_EXITS, true)
            }
        }
        val exits = mutableListOf<Pair<org.jetbrains.kotlin.psi.KtExpressionWithLabel, PsiElement>>()
        for (jump in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtExpressionWithLabel>()) {
            if (jump !is org.jetbrains.kotlin.psi.KtReturnExpression &&
                jump !is org.jetbrains.kotlin.psi.KtBreakExpression &&
                jump !is org.jetbrains.kotlin.psi.KtContinueExpression
            ) {
                continue
            }
            val target = nonLocalTargetOf(jump) ?: continue
            exits.add(jump to target)
            var passed: PsiElement? = jump.parent
            while (passed != null && passed !== target) {
                if (passed is org.jetbrains.kotlin.psi.KtTryExpression) passed.putUserData(PASSES_NON_LOCAL_EXITS, true)
                passed = passed.parent
            }
        }
        if (exits.isEmpty()) return
        // Ids in document order, so a file emits the same token names however its jumps were found.
        val targets = exits.map { it.second }.distinct().sortedBy { it.textRange.startOffset }
        for ((id, target) in targets.withIndex()) {
            val reaching = exits.filter { it.second === target }.map { it.first }
            val kinds = reaching.map { jumpKindOf(it) }.toSet()
            val valueType = if (JumpKind.RETURN in kinds) exitValueTypeText(target) else null
            target.putUserData(NON_LOCAL_EXIT_TARGET, NonLocalExitTarget(id, kinds, valueType))
            for (jump in reaching) jump.putUserData(NON_LOCAL_EXIT, NonLocalExit(id, jumpKindOf(jump), valueType))
        }
        for (target in targets) wrapInExitCatch(target, checkNotNull(target.getUserData(NON_LOCAL_EXIT_TARGET)))
    }

    private fun jumpKindOf(jump: org.jetbrains.kotlin.psi.KtExpressionWithLabel): JumpKind =
        when (jump) {
            is org.jetbrains.kotlin.psi.KtBreakExpression -> JumpKind.BREAK
            is org.jetbrains.kotlin.psi.KtContinueExpression -> JumpKind.CONTINUE
            else -> JumpKind.RETURN
        }

    /**
     * What [jump] leaves — a function, a property accessor, a lambda or a loop — when a lambda lies between
     * the two; null when none does, or when the target cannot be resolved.
     */
    private fun nonLocalTargetOf(jump: org.jetbrains.kotlin.psi.KtExpressionWithLabel): PsiElement? =
        jumpTargetAndCrossing(jump)?.takeIf { it.second }?.first

    /**
     * What [jump] leaves, and whether a lambda lies between the two; null when it cannot be resolved. A
     * return's recorded [RETURN_TARGET] decides, labelled or not: the lowering records one on the returns
     * it writes for a lambda's result.
     */
    private fun jumpTargetAndCrossing(jump: org.jetbrains.kotlin.psi.KtExpressionWithLabel): Pair<PsiElement, Boolean>? {
        val label = jump.getLabelName()
        val isReturn = jump is org.jetbrains.kotlin.psi.KtReturnExpression
        val resolved = if (isReturn) jump.getUserData(RETURN_TARGET) else null
        var crossesLambda = false
        var current: PsiElement? = jump.parent
        while (current != null) {
            when (current) {
                is org.jetbrains.kotlin.psi.KtFunctionLiteral -> {
                    val named =
                        isReturn &&
                            (current === resolved || (resolved == null && label != null && lambdaAnswersTo(current, label)))
                    if (named) return current to crossesLambda
                    crossesLambda = true
                }
                is KtNamedFunction, is org.jetbrains.kotlin.psi.KtPropertyAccessor, is org.jetbrains.kotlin.psi.KtSecondaryConstructor -> {
                    if (!isReturn) return null
                    val named =
                        current === resolved ||
                            (resolved == null && (label == null || (current as? KtNamedFunction)?.name == label))
                    return if (named) current to crossesLambda else null
                }
                is org.jetbrains.kotlin.psi.KtLoopExpression ->
                    if (!isReturn) {
                        val body = current.body
                        val holdsJump =
                            body != null && org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.isAncestor(body, jump, false)
                        val named =
                            label == null || (current.parent as? org.jetbrains.kotlin.psi.KtLabeledExpression)?.getLabelName() == label
                        if (holdsJump && named) return current to crossesLambda
                    }
                is KtClassOrObject, is KtFile -> return null
            }
            current = current.parent
        }
        return null
    }

    /**
     * Rewrites an `if`, `when` or `try` whose VALUE a statement uses — a local's initializer, a `return`'s
     * operand, an expression body, a lambda's result — as a statement, with the value delivered where each
     * branch ends: `val x = if (c) a else { log(); return }` becomes `var x: T` followed by
     * `if (c) x = a else { log(); return }`.
     *
     * Every target writes such a value as a function of its own called in place, and a `return`, `break` or
     * `continue` inside it left only that function: a return answered the value while the enclosing function
     * went on, and a break or continue did not load. An `if` or `when` is rewritten when a jump inside it
     * leaves it; a `try` always is, since neither JS nor C++ has a `try` that yields a value. Subtrees MOVE,
     * never re-parsed.
     */
    private fun statementizeValueControlFlow(file: KtFile) {
        // Document order, outer first: a rewrite delivers the tails of the constructs nested in its own
        // tails, which are statements by the time the walk reaches them.
        val constructs =
            file
                .collectDescendantsOfType<KtExpression> {
                    it is org.jetbrains.kotlin.psi.KtIfExpression ||
                        it is org.jetbrains.kotlin.psi.KtWhenExpression ||
                        it is org.jetbrains.kotlin.psi.KtTryExpression
                }.sortedBy { it.textRange.startOffset }
        for (construct in constructs) {
            if (construct.getUserData(STATEMENTIZED) == true) continue
            if (construct !is org.jetbrains.kotlin.psi.KtTryExpression && !hasJumpLeaving(construct) && !isAnswered(construct)) continue
            // A `when` with no `else` is exhaustive to the frontend (an enum, a sealed type) and answered at run time
            // by a value its entries do not name (a wire value): the expression form throws Kotlin's
            // NoWhenBranchMatchedException there, which the statement would fall through. The else is written before
            // the branches deliver their value, so every target renders the throw as a branch of its own; the
            // closure every target made of such a `when` was what kept pocket2's 99 `return when (weather) { ... }`
            // a function called in place. A when STATEMENT with no else (a jump leaves it) matches nothing on purpose.
            if (construct is org.jetbrains.kotlin.psi.KtWhenExpression && construct.elseExpression == null &&
                KtoxAnalysis.isUsedAsExpression(construct) == true
            ) {
                writeLoudElse(construct)
            }
            statementize(construct)
        }
    }

    /**
     * Appends `else -> throw NoWhenBranchMatchedException("NoWhenBranchMatched: " + subject)` to [whenExpression]:
     * the throw Kotlin's expression form makes where no entry matches. The subject goes into the message where
     * reading it again has no effect (a name, a member read); a call's does not.
     */
    private fun writeLoudElse(whenExpression: org.jetbrains.kotlin.psi.KtWhenExpression) {
        val subject = whenExpression.subjectExpression
        val named = subject != null && subject !is KtProperty && subject.collectDescendantsOfType<KtCallExpression>().isEmpty()
        val message = if (named) "\"NoWhenBranchMatched: \" + ${subject!!.text}" else "\"NoWhenBranchMatched\""
        val entry = factory.createWhenEntry("else -> throw NoWhenBranchMatchedException($message)")
        val closing = whenExpression.closeBrace ?: return
        whenExpression.addBefore(factory.createNewLine(), closing)
        val inserted = whenExpression.addBefore(entry, closing) as org.jetbrains.kotlin.psi.KtWhenEntry
        whenExpression.addBefore(factory.createNewLine(), closing)
        if (!named) return
        // The written read of the subject is a node the frontend never typed, and a target that joins text to a
        // value by the value's type leaves one it cannot type bare: lua's `..` takes a string or a number, and a
        // sealed class's instance — a table — raised "attempt to concatenate a table value" where the emitter's own
        // else had printed it. The read carries the subject's type, as every written node must
        // ([KtoxAnalysis.SYNTHESIZED_TYPE]); stamped on the INSERTED entry, since what addBefore inserts is a copy.
        val written =
            ((inserted.expression as? org.jetbrains.kotlin.psi.KtThrowExpression)?.thrownExpression as? KtCallExpression)
                ?.valueArguments
                ?.firstOrNull()
                ?.getArgumentExpression() as? KtBinaryExpression
        written?.right?.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, KtoxAnalysis.typeFqnOf(subject!!) ?: "kotlin.Any")
    }

    /**
     * Whether [construct], an `if` or a `when`, is what a function or an accessor ANSWERS - its expression body, or
     * the operand of a `return` - where a jump-free one is rewritten too: every target writes a value-position `if`
     * that is not a plain conditional as a function of its own called in place, and `val T.valid: T? get() = if
     * (isValidEntity(this.dota)) this else null` built and called a closure on every read (pocket2, ~760 per AI
     * decision). Returned from each branch, it is the `if` statement it means in every target.
     */
    private fun isAnswered(construct: KtExpression): Boolean {
        val parent = construct.parent
        return when {
            parent is org.jetbrains.kotlin.psi.KtReturnExpression && parent.returnedExpression === construct ->
                parent.parent is KtBlockExpression ||
                    parent.parent is org.jetbrains.kotlin.psi.KtContainerNodeForControlStructureBody ||
                    parent.parent is org.jetbrains.kotlin.psi.KtWhenEntry
            parent is org.jetbrains.kotlin.psi.KtDeclarationWithBody && parent !is org.jetbrains.kotlin.psi.KtFunctionLiteral &&
                parent.bodyExpression === construct ->
                when (parent) {
                    is KtNamedFunction -> !parent.isExternalBinding()
                    is org.jetbrains.kotlin.psi.KtPropertyAccessor -> !parent.property.isExternalBinding()
                    else -> false
                }
            else -> false
        }
    }

    /**
     * `recv?.let { … }` and `recv?.also { … }` as a STATEMENT become the `if` they mean: `if (recv != null) { … }`,
     * the lambda's parameter read as `recv` where that is a `val` local or a parameter the body declares nothing
     * named after, and as a local the receiver is bound to first everywhere else. Kotlin inlines `let`, so the body
     * is the statements it holds; every target writes the lambda as a function of its own - a closure made on every
     * pass (pocket2 spells the shape 430 times) - and a jump out of one ([lowerNonLocalExits]) costs a throw and a
     * catch around everything it leaves: every hit of `known[key]?.let { return it }` threw, and the miss beside it
     * paid the catch (pocket2, ~930 pcalls per AI decision). Not where the call's value is used, not where a
     * labelled jump answers to the lambda itself (`return@let`), which no `if` has a place for, not where a jump
     * cannot be resolved, and not where the lambda's tail has no statement form. The statements MOVE, and the
     * parameter's references keep their nodes under the new name.
     */
    private fun inlineSafeScopeCalls(file: KtFile) {
        var fresh = 0
        // Outermost first: the inner `?.let` that ENDS an outer one's lambda is that lambda's value to the frontend,
        // and only once the outer is an `if` is it the statement it has become ([SCOPE_TAIL_DROPPED]).
        val calls = file.collectDescendantsOfType<KtSafeQualifiedExpression>().sortedBy { it.textRange.startOffset }
        for (safe in calls) {
            if (!safe.isValid) continue
            val call = safe.selectorExpression as? KtCallExpression ?: continue
            if (!(call.isScopeFunctionCall("let") || call.isScopeFunctionCall("also"))) continue
            val block = safe.parent as? KtBlockExpression ?: continue
            if (call.valueArguments.size != 1) continue
            val lambda =
                call.lambdaArguments.singleOrNull()?.getLambdaExpression()
                    ?: call.valueArguments.single().getArgumentExpression() as? org.jetbrains.kotlin.psi.KtLambdaExpression
                    ?: continue
            if (lambda.valueParameters.size > 1) continue
            val parameter = lambda.valueParameters.singleOrNull()
            if (parameter?.destructuringDeclaration != null) continue
            val literal = lambda.functionLiteral
            val body = literal.bodyExpression ?: continue
            if (KtoxAnalysis.isUsedAsExpression(safe) != false && safe.getUserData(SCOPE_TAIL_DROPPED) != true) continue
            val jumps =
                body.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtExpressionWithLabel>().filter {
                    it is org.jetbrains.kotlin.psi.KtReturnExpression ||
                        it is org.jetbrains.kotlin.psi.KtBreakExpression ||
                        it is org.jetbrains.kotlin.psi.KtContinueExpression
                }
            val targets = jumps.map { jumpTargetAndCrossing(it)?.first }
            if (targets.any { it == null || it === literal }) continue
            // The lambda's tail is its VALUE, which the statement drops: a plain read (`it`, a literal) goes; a call, a
            // jump, a declaration or a control structure is the statement it already is; anything else (an
            // arithmetic, a property read) has no statement form in every target, so the lambda stays.
            val tail = body.statements.lastOrNull()
            val tailIsAStatement =
                tail == null || tail is KtCallExpression || tail is KtProperty || tail is org.jetbrains.kotlin.psi.KtDeclaration ||
                    tail is org.jetbrains.kotlin.psi.KtExpressionWithLabel || tail is org.jetbrains.kotlin.psi.KtThrowExpression ||
                    tail is org.jetbrains.kotlin.psi.KtIfExpression || tail is org.jetbrains.kotlin.psi.KtWhenExpression ||
                    tail is org.jetbrains.kotlin.psi.KtLoopExpression || tail is org.jetbrains.kotlin.psi.KtTryExpression ||
                    (tail is KtQualifiedExpression && tail.selectorExpression is KtCallExpression) ||
                    (tail is KtBinaryExpression && tail.operationToken in ASSIGNMENT_TOKENS)
            val tailIsAPlainRead =
                tail is KtNameReferenceExpression || tail is org.jetbrains.kotlin.psi.KtThisExpression ||
                    tail is org.jetbrains.kotlin.psi.KtConstantExpression
            if (!tailIsAStatement && !tailIsAPlainRead) continue
            val receiver = safe.receiverExpression
            val paramName = parameter?.name ?: "it"
            val plain =
                (receiver as? KtNameReferenceExpression)?.takeIf { ref ->
                    val declaredInBody =
                        body.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtNamedDeclaration>().any { it.name == ref.getReferencedName() }
                    !declaredInBody &&
                        when (val declaration = KtoxAnalysis.declarationOfReference(ref)) {
                            is KtProperty -> declaration.isLocal && !declaration.isVar
                            is org.jetbrains.kotlin.psi.KtParameter -> !declaration.isMutable
                            else -> false
                        }
                }
            // Every read spelled like the parameter must be one the frontend can place: a read it cannot (a tree it
            // never analyzed, a reference nothing binds) would keep the parameter's name and read something else.
            val reads = body.collectDescendantsOfType<KtNameReferenceExpression>().filter { it.getReferencedName() == paramName }
            val placed = reads.map { KtoxAnalysis.isImplicitParameterOf(it, lambda) }
            if (placed.any { it == null }) continue
            val bound = plain?.getReferencedName() ?: "__held${fresh++}"
            for ((ref, isParameter) in reads.zip(placed)) {
                if (isParameter == true) {
                    ref.getReferencedNameElement().replace(factory.createNameIdentifier(bound))
                    // The parameter was the receiver with its null dropped; read under the receiver's name it is the
                    // narrowing a null check makes, which a target holding a nullable in an optional takes out of it.
                    ref.putUserData(SMART_CAST_DROPS_NULL, true)
                }
            }
            // The tail's value was the lambda's; as a statement of the `if` it is dropped, which its own inlining
            // may read.
            if (tail != null && !tailIsAPlainRead) tail.putUserData(SCOPE_TAIL_DROPPED, true)
            val written = factory.createExpression("if ($bound != null) {\n}") as org.jetbrains.kotlin.psi.KtIfExpression
            val then = written.then as KtBlockExpression
            val closing = checkNotNull(then.rBrace)
            for (statement in body.statements) {
                if (statement === tail && tailIsAPlainRead) continue
                insertMoved(then, statement, closing)
                then.node.addChild(factory.createNewLine().node, closing.node)
            }
            if (plain == null) {
                val holder = factory.createProperty("val $bound = __ktox_e")
                moveInto(checkNotNull(holder.initializer), receiver)
                insertMoved(block, holder, safe)
                block.node.addChild(factory.createNewLine().node, safe.node)
            }
            moveInto(safe, written)
        }
    }

    /** Whether a `return`, `break` or `continue` inside [construct] leaves it. */
    private fun hasJumpLeaving(construct: KtExpression): Boolean =
        construct.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtExpressionWithLabel>().any { jump ->
            val isJump =
                jump is org.jetbrains.kotlin.psi.KtReturnExpression ||
                    jump is org.jetbrains.kotlin.psi.KtBreakExpression ||
                    jump is org.jetbrains.kotlin.psi.KtContinueExpression
            val target = if (isJump) jumpTargetAndCrossing(jump)?.first else null
            target != null && !org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.isAncestor(construct, target, false)
        }

    private fun statementize(construct: KtExpression) {
        val parent = construct.parent
        when {
            parent is KtProperty && parent.initializer === construct && parent.parent is KtBlockExpression ->
                declareThenAssign(parent, construct)
            parent is org.jetbrains.kotlin.psi.KtReturnExpression && parent.returnedExpression === construct &&
                (
                    parent.parent is KtBlockExpression ||
                        parent.parent is org.jetbrains.kotlin.psi.KtContainerNodeForControlStructureBody ||
                        parent.parent is org.jetbrains.kotlin.psi.KtWhenEntry
                ) ->
                returnFromBranches(parent, construct)
            parent is org.jetbrains.kotlin.psi.KtDeclarationWithBody && parent !is org.jetbrains.kotlin.psi.KtFunctionLiteral &&
                parent.bodyExpression === construct -> {
                val block = blockBodyFor(parent) ?: return
                returnFromBranches(block.statements.single() as org.jetbrains.kotlin.psi.KtReturnExpression, construct)
            }
            parent is KtBlockExpression && parent.statements.lastOrNull() === construct &&
                parent.parent is org.jetbrains.kotlin.psi.KtFunctionLiteral && construct.isValueTail() ->
                lambdaResultFromBranches(parent.parent as org.jetbrains.kotlin.psi.KtFunctionLiteral, construct)
        }
    }

    /** `val x = E` → `var x: T` (a C++ `const` needs its value where it is declared), then E assigning `x`. */
    private fun declareThenAssign(
        property: KtProperty,
        construct: KtExpression,
    ) {
        val name = property.nameIdentifier?.text ?: return
        val typeText = property.typeReference?.text ?: KtoxAnalysis.expressionTypeText(construct) ?: return
        val block = property.parent as KtBlockExpression
        val constructNode = construct.node
        property.node.removeChild(constructNode)
        property.equalsToken?.let { property.node.removeChild(it.node) }
        if (property.typeReference == null) property.setTypeReference(factory.createType(typeText))
        if (!property.isVar) property.valOrVarKeyword.replace(factory.createVarKeyword())
        val anchor = property.node.treeNext
        block.node.addChild(factory.createNewLine().node, anchor)
        block.node.addChild(constructNode, anchor)
        deliverTails(construct) {
            val assignment = factory.createExpression("$name = __ktox_value") as KtBinaryExpression
            assignment to checkNotNull(assignment.right)
        }
    }

    /** `return@l E` → E returning `@l` from each branch; the returns keep the original's recorded target. */
    private fun returnFromBranches(
        ret: org.jetbrains.kotlin.psi.KtReturnExpression,
        construct: KtExpression,
    ) {
        val label = ret.getLabelName()
        val target = ret.getUserData(RETURN_TARGET)
        val constructNode = construct.node
        ret.node.removeChild(constructNode)
        ret.node.treeParent.replaceChild(ret.node, constructNode)
        deliverTails(construct) {
            val branchReturn =
                factory.createExpression(if (label != null) "return@$label __ktox_value" else "return __ktox_value")
                    as org.jetbrains.kotlin.psi.KtReturnExpression
            target?.let { branchReturn.putUserData(RETURN_TARGET, it) }
            branchReturn to checkNotNull(branchReturn.returnedExpression)
        }
    }

    /**
     * A lambda's result: each branch returns it from the lambda, the returns recorded as leaving [literal].
     * A lambda the frontend typed `Unit` has no result to return — its last statement just stops being a value.
     */
    private fun lambdaResultFromBranches(
        literal: org.jetbrains.kotlin.psi.KtFunctionLiteral,
        construct: KtExpression,
    ) {
        when (KtoxAnalysis.returnsUnit(literal)) {
            true -> construct.putUserData(STATEMENTIZED, true)
            false ->
                deliverTails(construct) {
                    val branchReturn = factory.createExpression("return __ktox_value") as org.jetbrains.kotlin.psi.KtReturnExpression
                    branchReturn.putUserData(RETURN_TARGET, literal)
                    branchReturn to checkNotNull(branchReturn.returnedExpression)
                }
            null -> Unit
        }
    }

    /**
     * Delivers each value [construct] produces where a branch ends through [skeleton] — a fresh expression
     * and the slot the value moves into. Jumps, declarations and other statements that end a branch stay.
     */
    private fun deliverTails(
        construct: KtExpression,
        skeleton: () -> Pair<KtExpression, KtExpression>,
    ) {
        construct.putUserData(STATEMENTIZED, true)
        when (construct) {
            is org.jetbrains.kotlin.psi.KtIfExpression -> {
                construct.then?.let { deliverTail(it, skeleton) }
                construct.`else`?.let { deliverTail(it, skeleton) }
            }
            is org.jetbrains.kotlin.psi.KtWhenExpression ->
                construct.entries.forEach { entry -> entry.expression?.let { deliverTail(it, skeleton) } }
            is org.jetbrains.kotlin.psi.KtTryExpression -> {
                deliverTail(construct.tryBlock, skeleton)
                construct.catchClauses.forEach { clause -> clause.catchBody?.let { deliverTail(it, skeleton) } }
            }
        }
    }

    private fun deliverTail(
        branch: KtExpression,
        skeleton: () -> Pair<KtExpression, KtExpression>,
    ) {
        val tail = (if (branch is KtBlockExpression) branch.statements.lastOrNull() else branch) ?: return
        val value = org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(tail)
        if (value is org.jetbrains.kotlin.psi.KtIfExpression ||
            value is org.jetbrains.kotlin.psi.KtWhenExpression ||
            value is org.jetbrains.kotlin.psi.KtTryExpression
        ) {
            if (value !== tail) {
                val valueNode = value.node
                valueNode.treeParent.removeChild(valueNode)
                tail.node.treeParent.replaceChild(tail.node, valueNode)
            }
            deliverTails(value, skeleton)
            return
        }
        // A `Nothing` tail (`error("…")`) never completes, so there is no value to deliver.
        if (!value.isValueTail() || KtoxAnalysis.isNothing(value)) return
        val (expression, slot) = skeleton()
        tail.node.treeParent.replaceChild(tail.node, expression.node)
        val valueNode = value.node
        valueNode.treeParent?.removeChild(valueNode)
        slot.node.treeParent.replaceChild(slot.node, valueNode)
    }

    /**
     * Gives a function or accessor a block body where its expression body cannot stay one.
     *
     * A body that never completes — a `throw`, a `return`, a call typed `Nothing` — becomes the statement it is.
     * Every target writes an expression body as `return <body>`: `return throw …` is not JS, and C++ cannot return
     * what a `throw` or a `Nothing` call leaves unless the function returns nothing.
     *
     * A body a `return` leaves from inside (`= maxOf(a ?: return -1, b)`) becomes `{ return <body> }`, so the
     * jump has a block to be hoisted into ([hoistExpressionJumpElvis]); with none, it stayed where no target
     * renders it. A return inside a lambda is left to [lowerNonLocalExits].
     *
     * A binding keeps its body: `= externalSource()` is the marker its emitters read, not a call.
     */
    private fun blockBodiesForJumps(file: KtFile) {
        for (declaration in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtDeclarationWithBody>()) {
            if (declaration is org.jetbrains.kotlin.psi.KtFunctionLiteral || declaration.hasBlockBody()) continue
            val bound =
                when (declaration) {
                    is KtNamedFunction -> declaration.isExternalBinding()
                    is org.jetbrains.kotlin.psi.KtPropertyAccessor -> declaration.property.isExternalBinding()
                    else -> false
                }
            if (bound) continue
            val body = declaration.bodyExpression?.let { org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(it) } ?: continue
            when {
                !body.isValueTail() || KtoxAnalysis.isNothing(body) -> blockBodyFor(declaration, returning = false)
                returnsFromInside(declaration, body) -> blockBodyFor(declaration)
            }
        }
    }

    /** Whether a `return` inside [body], and not inside a lambda there, leaves [declaration]. */
    private fun returnsFromInside(
        declaration: org.jetbrains.kotlin.psi.KtDeclarationWithBody,
        body: KtExpression,
    ): Boolean =
        body.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtReturnExpression>().any { ret ->
            jumpTargetAndCrossing(ret)?.let { (target, crossesLambda) -> target === declaration && !crossesLambda } == true
        }

    /** Whether `return@[label]` names [literal]'s lambda: by its own label, or else by the call it is passed to. */
    private fun lambdaAnswersTo(
        literal: org.jetbrains.kotlin.psi.KtFunctionLiteral,
        label: String,
    ): Boolean {
        val lambda = literal.parent as? org.jetbrains.kotlin.psi.KtLambdaExpression ?: return false
        (lambda.parent as? org.jetbrains.kotlin.psi.KtLabeledExpression)?.let { return it.getLabelName() == label }
        val call = org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(lambda, KtCallExpression::class.java) ?: return false
        val passed =
            call.lambdaArguments.any { it.getLambdaExpression() === lambda } ||
                call.valueArguments.any { it.getArgumentExpression() === lambda }
        return passed && call.calleeExpression?.text == label
    }

    /** The type a returning exit to [target] carries: as [target] declares it, else as the frontend typed it. */
    private fun exitValueTypeText(target: PsiElement): String? {
        val declared =
            when (target) {
                is KtNamedFunction -> target.typeReference?.text
                is org.jetbrains.kotlin.psi.KtPropertyAccessor -> target.property.typeReference?.text?.takeIf { target.isGetter }
                else -> null
            }
        if (declared != null) return declared.takeUnless { it.trim() == "Unit" }
        return (target as? org.jetbrains.kotlin.psi.KtDeclarationWithBody)?.let { KtoxAnalysis.returnValueTypeText(it) }
    }

    /**
     * Moves [target]'s body into a `try` whose one catch clause carries [info], the clause every emitter
     * renders as the landing of the exits that leave [target]. Statements MOVE, never re-parsed.
     */
    private fun wrapInExitCatch(
        target: PsiElement,
        info: NonLocalExitTarget,
    ) {
        val body: KtBlockExpression =
            when (target) {
                is org.jetbrains.kotlin.psi.KtFunctionLiteral -> target.bodyExpression
                is org.jetbrains.kotlin.psi.KtDeclarationWithBody -> target.bodyBlockExpression ?: blockBodyFor(target)
                is org.jetbrains.kotlin.psi.KtLoopExpression -> target.body as? KtBlockExpression ?: bracedLoopBodyFor(target)
                else -> null
            } ?: return
        val wrap = factory.createExpression("try {\n} catch (__ktox_exit: Throwable) {\n}") as org.jetbrains.kotlin.psi.KtTryExpression
        wrap.catchClauses.single().putUserData(NON_LOCAL_EXIT_TARGET, info)
        val tryBlock = wrap.tryBlock
        for (statement in body.statements) {
            val node = statement.node
            node.treeParent.removeChild(node)
            tryBlock.node.addChild(node, tryBlock.rBrace?.node)
            tryBlock.node.addChild(factory.createNewLine().node, tryBlock.rBrace?.node)
        }
        body.node.addChild(wrap.node, body.rBrace?.node)
    }

    /**
     * Turns [function]'s expression body (`= expr`) into a block holding the expression, moved: `{ return expr }`,
     * or `{ expr }` (its parentheses dropped) when not [returning].
     */
    private fun blockBodyFor(
        function: org.jetbrains.kotlin.psi.KtDeclarationWithBody,
        returning: Boolean = true,
    ): KtBlockExpression? {
        val expression = function.bodyExpression ?: return null
        val equals = function.equalsToken ?: return null
        val block = factory.createBlock(if (returning) "return __ktox_value" else "__ktox_value")
        val placeholder =
            if (returning) {
                (block.statements.single() as org.jetbrains.kotlin.psi.KtReturnExpression).returnedExpression ?: return null
            } else {
                block.statements.single()
            }
        val moved = if (returning) expression else org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(expression)
        val expressionNode = expression.node
        expressionNode.treeParent.replaceChild(expressionNode, block.node)
        val movedNode = moved.node
        if (moved !== expression) movedNode.treeParent.removeChild(movedNode)
        placeholder.node.treeParent.replaceChild(placeholder.node, movedNode)
        equals.node.treeParent.removeChild(equals.node)
        return block
    }

    /**
     * Stamps every `when` with the type it answers ([WHEN_VALUE_TYPE]), so a target that must NAME that type reads
     * core's answer instead of asking its own. A `when` the frontend never saw carries what the lowering that wrote
     * it stamped ([KtoxAnalysis.SYNTHESIZED_TYPE]), which [KtoxAnalysis.expressionTypeText] answers with.
     */
    private fun stampWhenValueTypes(file: KtFile) {
        for (expression in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtWhenExpression>()) {
            if (!expression.isValid) continue
            KtoxAnalysis.expressionTypeText(expression)?.let { expression.putUserData(WHEN_VALUE_TYPE, it) }
        }
    }

    /**
     * Stamps every value whose string form is a FLOATING one's ([FLOATING_STRING_FORM]), every Long's
     * ([LONG_STRING_FORM]) and every nullable one's ([NULLABLE_STRING_FORM]).
     *
     * Kotlin writes a Double by Java's rule: a whole-valued one keeps its fraction ("1.0", "2.0"), and a magnitude
     * outside [1e-3, 1e7) goes to exponent form. lua and JS write a number their own way, and both write 1.0 as "1",
     * so `"" + 1.0`, `"${'$'}{x}"` and `x.toString()` all answered a value Kotlin does not print. Only the static type
     * says a value is floating, so core says it here and each language writes the form with its own helper.
     *
     * The sites are the ones a string form comes from: a string template's holes, the operands of a `+` whose left
     * side is a String, and a `toString()` on a floating receiver.
     */
    private fun stampFloatingStringForms(file: KtFile) {
        fun stamp(expression: KtExpression?) {
            val target = expression ?: return
            val written = KtoxAnalysis.typeFqnOf(target) ?: return
            if (written.endsWith("?")) {
                target.putUserData(NULLABLE_STRING_FORM, true)
                org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(target).putUserData(NULLABLE_STRING_FORM, true)
            }
            // A value whose type does not say what it is prints as what it is: a list held as Any prints as a list.
            if (KtoxAnalysis.isOfNoSayingType(target)) {
                target.putUserData(ANY_STRING_FORM, true)
                org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(target).putUserData(ANY_STRING_FORM, true)
            }
            val fqn = written.removeSuffix("?")
            if (fqn == "kotlin.Long") {
                target.putUserData(LONG_STRING_FORM, true)
                org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(target).putUserData(LONG_STRING_FORM, true)
                return
            }
            if (fqn != "kotlin.Double" && fqn != "kotlin.Float") return
            val simple = fqn.substringAfterLast('.')
            target.putUserData(FLOATING_STRING_FORM, simple)
            // A target reads the value through the parentheses it is written in (`"" + (a / b)`), so the stamp goes
            // on what it will look at as well as on what the source wrote.
            org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(target).putUserData(FLOATING_STRING_FORM, simple)
        }
        for (entry in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression>()) {
            if (entry.isValid) stamp(entry.expression)
        }
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid) continue
            if (binary.operationReference.getReferencedNameElementType() != org.jetbrains.kotlin.lexer.KtTokens.PLUS) continue
            val left = binary.left ?: continue
            // A `+` chain builds its string from the left, so the left operand is a String by the second term on.
            if (KtoxAnalysis.typeFqnOf(left)?.removeSuffix("?") != "kotlin.String") continue
            stamp(binary.right)
        }
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            if (call.valueArguments.isNotEmpty()) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() != "toString") continue
            stamp(qualified.receiverExpression)
        }
    }

    /** The operators whose Float result Kotlin rounds back to a Float. */
    private val FLOAT_ROUNDING_OPERATORS: Set<org.jetbrains.kotlin.com.intellij.psi.tree.IElementType> =
        setOf(
            org.jetbrains.kotlin.lexer.KtTokens.PLUS,
            org.jetbrains.kotlin.lexer.KtTokens.MINUS,
            org.jetbrains.kotlin.lexer.KtTokens.MUL,
            org.jetbrains.kotlin.lexer.KtTokens.DIV,
            org.jetbrains.kotlin.lexer.KtTokens.PERC,
        )

    /** Their assigning spellings, whose rounded value is the one STORED, so the left side's type is what says. */
    private val FLOAT_ROUNDING_ASSIGNMENTS: Set<org.jetbrains.kotlin.com.intellij.psi.tree.IElementType> =
        setOf(
            org.jetbrains.kotlin.lexer.KtTokens.PLUSEQ,
            org.jetbrains.kotlin.lexer.KtTokens.MINUSEQ,
            org.jetbrains.kotlin.lexer.KtTokens.MULTEQ,
            org.jetbrains.kotlin.lexer.KtTokens.DIVEQ,
            org.jetbrains.kotlin.lexer.KtTokens.PERCEQ,
        )

    /**
     * Stamps every value that is a Kotlin **Float** ([FLOAT_PRECISION]) and every Float LITERAL with the decimal a
     * double-only target must write ([FLOAT_LITERAL_VALUE]).
     *
     * Kotlin's Float is IEEE binary32: it rounds to 24 significant bits after every operation, so `1.0f / 3` is
     * 0.33333334 and `0.1f + 0.2f` is 0.3 exactly. Lua and JS have only doubles and computed the same expressions in
     * double precision — 0.3333333333333333 and 0.30000000000000004. Neither threw; both were simply a different
     * number from the one the same Kotlin answers.
     *
     * The sites are the ones that PRODUCE a Float. A plain read of one does not: whatever produced the value rounded
     * it already. That keeps the rounding where Kotlin's own is, one per operation, rather than on every mention.
     */
    private fun stampFloatPrecision(file: KtFile) {
        fun isFloat(expression: KtExpression?): Boolean =
            expression != null && KtoxAnalysis.typeFqnOf(expression)?.removeSuffix("?") == "kotlin.Float"
        // A literal is a different number before any arithmetic touches it, so it carries its own value.
        for (constant in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtConstantExpression>()) {
            if (!constant.isValid) continue
            val text = constant.text
            if (!text.endsWith("f") && !text.endsWith("F")) continue
            val value = text.dropLast(1).replace("_", "").toFloatOrNull() ?: continue
            // The Float's own value, named as the shortest decimal that is that same number as a double.
            constant.putUserData(FLOAT_LITERAL_VALUE, value.toDouble().toString())
        }
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid) continue
            val producesAFloat =
                when (binary.operationToken) {
                    in FLOAT_ROUNDING_OPERATORS -> isFloat(binary)
                    // An assignment answers Unit; the value it STORES is what has to be a Float.
                    in FLOAT_ROUNDING_ASSIGNMENTS -> isFloat(binary.left)
                    else -> false
                }
            if (producesAFloat) binary.putUserData(FLOAT_PRECISION, "Float")
        }
        // A `%` of two floating operands: C++ spells it std::fmod (core's FLOATING_REMAINDER).
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid || binary.operationToken != org.jetbrains.kotlin.lexer.KtTokens.PERC) continue
            val fqn = KtoxAnalysis.typeFqnOf(binary)?.removeSuffix("?")
            if (fqn == "kotlin.Double" || fqn == "kotlin.Float") binary.putUserData(FLOATING_REMAINDER, true)
        }
        // A step on a Float rounds what it stores, as its compound assignment does: `f++` at 2^24 stays at 2^24.
        for (unary in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtUnaryExpression>()) {
            if (!unary.isValid || !unary.isStep()) continue
            if (isFloat(unary.baseExpression)) unary.putUserData(FLOAT_PRECISION, "Float")
        }
        // `x.toFloat()` narrows a wider value, and the narrowing IS the rounding.
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            if (call.sourceCalleeName() != "toFloat" || call.valueArguments.isNotEmpty()) continue
            if (!isFloat(qualified)) continue
            qualified.putUserData(FLOAT_PRECISION, "Float")
        }
    }

    /**
     * Stamps every wildcard import with the top-level declarations of its package this file references
     * ([WILDCARD_IMPORT_TARGETS]). A member reached through a classifier counts for the classifier's file.
     */
    private fun stampWildcardImports(file: KtFile) {
        val wildcards = file.importDirectives.filter { it.isAllUnder && it.importedFqName != null }
        if (wildcards.isEmpty()) return
        val byPackage = HashMap<String, LinkedHashMap<String, WildcardImportTarget>>()
        for (ref in file.collectDescendantsOfType<KtNameReferenceExpression>()) {
            val declaration = KtoxAnalysis.declarationOfReference(ref) ?: continue
            val declaringFile = declaration.containingFile as? KtFile ?: continue
            if (declaringFile === file) continue
            val pkg = declaringFile.packageFqName.asString()
            val topLevel =
                generateSequence<PsiElement>(declaration) { it.parent }
                    .filterIsInstance<KtNamedDeclaration>()
                    .lastOrNull { it.parent is KtFile } ?: continue
            val name = topLevel.name ?: continue
            val fqn = if (pkg.isEmpty()) name else "$pkg.$name"
            byPackage
                .getOrPut(pkg) { LinkedHashMap() }
                .putIfAbsent(fqn, WildcardImportTarget(fqn, declaringFile.name.substringAfterLast('/').substringAfterLast('\\').removeSuffix(".kt")))
        }
        for (import in wildcards) {
            val pkg = checkNotNull(import.importedFqName).asString()
            import.putUserData(WILDCARD_IMPORT_TARGETS, byPackage[pkg]?.values?.toList().orEmpty())
        }
    }

    /**
     * Stamps every value going INTO a container slot that can hold a null ([NULL_SLOT_WRITE]) and every read of one
     * ([NULL_SLOT_READ]).
     *
     * A lua table cannot hold a nil. The slot is simply ABSENT: `#` stops at it, `pairs` never sees the key and the
     * next insert takes its place — so `listOf("a", null, "b")` had ONE element, `mutableListOf<String?>()` stored
     * nothing for an added null, and a map entry with a null value was not in the map at all. Nothing threw anywhere.
     *
     * Which containers have to hold a null is the STATIC type of the container, and only that: Kotlin's own `Map.get`
     * answers `V?` whatever the map holds, so a read's own type would have every map read boxed. The runtime helpers
     * need no stamp — they see the values they are given — so these are exactly the places the emitted code touches a
     * table itself: a collection LITERAL, an indexed read and write, and the variable a `for` binds.
     *
     * A container of a type parameter's values holds whatever the caller's holds ([KtoxAnalysis.heldValueMayBeNull]):
     * `for (x in xs)` over `List<T>` handed lua's null sentinel on as a value, so a generic function's `x == null` was
     * false for a null and the Kotlin-written `mapNotNullTo` threw on one.
     */
    private fun stampNullableSlots(file: KtFile) {
        fun holdsNulls(container: KtExpression?): Boolean =
            container != null && KtoxAnalysis.heldValueMayBeNull(container) == true

        fun canBeNull(value: KtExpression?): Boolean =
            value != null && (value is org.jetbrains.kotlin.psi.KtConstantExpression && value.text == "null" || KtoxAnalysis.typeShapeOf(value)?.nullable == true)

        // A collection built from the elements written out: `listOf("a", null, "b")`, `arrayOf(a, b)`.
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            if (call.sourceCalleeName() !in KotlinMetadata.LIST_CONSTRUCTORS) continue
            if (KtoxAnalysis.heldValueMayBeNull(call) != true) continue
            for (argument in call.valueArguments) {
                val value = argument.getArgumentExpression() ?: continue
                if (canBeNull(value)) value.putUserData(NULL_SLOT_WRITE, true)
            }
        }
        // An indexed read, and the value an indexed write stores.
        for (access in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtArrayAccessExpression>()) {
            if (!access.isValid) continue
            if (!holdsNulls(access.arrayExpression)) continue
            val assignment =
                (access.parent as? KtBinaryExpression)
                    ?.takeIf { it.operationToken == org.jetbrains.kotlin.lexer.KtTokens.EQ && it.left === access }
            if (assignment == null) {
                access.putUserData(NULL_SLOT_READ, true)
            } else if (canBeNull(assignment.right)) {
                assignment.right?.putUserData(NULL_SLOT_WRITE, true)
            }
        }
        // The variable a `for` binds walks the slots themselves. A DESTRUCTURED one over a map walks both halves,
        // and a map's KEY can be null as much as its value can.
        for (loop in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtForExpression>()) {
            if (!loop.isValid) continue
            val range = loop.loopRange ?: continue
            val destructured = loop.loopParameter?.destructuringDeclaration
            if (destructured != null) {
                val shape = KtoxAnalysis.typeShapeOf(range) ?: continue
                if (shape.fqn != "kotlin.collections.Map" && shape.fqn != "kotlin.collections.MutableMap") continue
                for ((index, entry) in destructured.entries.withIndex()) {
                    if (shape.arguments.getOrNull(index)?.nullable == true) entry.putUserData(NULL_SLOT_READ, true)
                }
                continue
            }
            if (holdsNulls(range)) loop.loopParameter?.putUserData(NULL_SLOT_READ, true)
        }
    }

    /**
     * Stamps every place a collection that can hold a null meets code ktox does not emit ([NULL_BOUNDARY]).
     *
     * A target that stores a sentinel for a null ([NULL_SLOT_WRITE]) is complete inside the emitted program and
     * blind at its edge: a table the ENGINE built has no null slots at all (an absent slot is not an element), and a
     * table handed TO the engine carries the sentinel where the engine expects nothing. Neither is detectable at run
     * time - both look like a perfectly good table - so the places are named here, from the types, and the target
     * that has the boundary warns at them ([KtExpressionTranspiler.nullBoundary]).
     *
     * A cast under `@Suppress("UNCHECKED_CAST")` is accepted as deliberate, the way an opaque `as?` is: the author
     * is saying the table is ktox's own, and a null in ktox's own table is a value it stores and reads back.
     */
    private fun stampNullBoundaries(file: KtFile) {
        fun unparenthesized(e: KtExpression?): KtExpression? =
            generateSequence(e) { (it as? org.jetbrains.kotlin.psi.KtParenthesizedExpression)?.expression }.last()

        fun holdsNulls(e: KtExpression?): Boolean = e != null && KtoxAnalysis.heldValueIsNullable(e) == true

        fun typeText(e: KtExpression): String = KtoxAnalysis.expressionTypeText(e) ?: "a collection that can hold a null"

        // A cast that INTRODUCES the nullability: the operand was not a container that can hold a null, the result is.
        fun assertsNullsIn(e: KtExpression?): Boolean {
            val cast = unparenthesized(e) as? org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS ?: return false
            return holdsNulls(cast) && !holdsNulls(cast.left) && !isUncheckedCastSuppressed(cast)
        }

        fun isNativeCall(e: KtExpression?): Boolean {
            val call =
                when (val bare = unparenthesized(e)) {
                    is KtCallExpression -> bare
                    is KtQualifiedExpression -> bare.selectorExpression as? KtCallExpression
                    else -> null
                } ?: return false
            return KtoxAnalysis.callsNative(call)
        }

        for (cast in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS>()) {
            if (!cast.isValid) continue
            if (assertsNullsIn(cast)) cast.putUserData(NULL_BOUNDARY, NullBoundary("asserts", typeText(cast)))
        }
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            val name = call.sourceCalleeName()
            if (name in NULL_SEEKING_CALLS) {
                // The stamp goes on the QUALIFIED expression: that is the node a target renders as a value, where the
                // call alone is its selector and never passes through the value stamps by itself.
                val qualified = (call.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression === call } ?: continue
                val receiver = qualified.receiverExpression
                if (assertsNullsIn(receiver) || isNativeCall(receiver)) {
                    qualified.putUserData(NULL_BOUNDARY, NullBoundary("seeks", typeText(qualified)))
                }
                continue
            }
            if (!KtoxAnalysis.callsNative(call)) continue
            for (argument in call.valueArguments) {
                val value = argument.getArgumentExpression() ?: continue
                if (holdsNulls(value)) value.putUserData(NULL_BOUNDARY, NullBoundary("hands", typeText(value)))
            }
        }
    }

    private val INT_WRAPPING_OPERATORS: Map<org.jetbrains.kotlin.com.intellij.psi.tree.IElementType, String> =
        mapOf(
            org.jetbrains.kotlin.lexer.KtTokens.PLUS to "add",
            org.jetbrains.kotlin.lexer.KtTokens.MINUS to "sub",
            org.jetbrains.kotlin.lexer.KtTokens.MUL to "mul",
            org.jetbrains.kotlin.lexer.KtTokens.DIV to "div",
            org.jetbrains.kotlin.lexer.KtTokens.PERC to "rem",
        )

    private val INT_WRAPPING_ASSIGNMENTS: Map<org.jetbrains.kotlin.com.intellij.psi.tree.IElementType, String> =
        mapOf(
            org.jetbrains.kotlin.lexer.KtTokens.PLUSEQ to "add",
            org.jetbrains.kotlin.lexer.KtTokens.MINUSEQ to "sub",
            org.jetbrains.kotlin.lexer.KtTokens.MULTEQ to "mul",
            org.jetbrains.kotlin.lexer.KtTokens.DIVEQ to "div",
            org.jetbrains.kotlin.lexer.KtTokens.PERCEQ to "rem",
        )

    private val INT_SUM_FUNCTIONS: Set<String> = setOf("sum", "sumOf")

    private val LONG_DIVISIONS: Map<org.jetbrains.kotlin.com.intellij.psi.tree.IElementType, String> =
        mapOf(
            org.jetbrains.kotlin.lexer.KtTokens.DIV to "div",
            org.jetbrains.kotlin.lexer.KtTokens.PERC to "rem",
            org.jetbrains.kotlin.lexer.KtTokens.DIVEQ to "div",
            org.jetbrains.kotlin.lexer.KtTokens.PERCEQ to "rem",
        )

    /**
     * Stamps every operation on Kotlin **Int**s whose result must wrap at 32 bits ([INT_ARITHMETIC]).
     *
     * The sites are the ones that PRODUCE an Int from Ints: `+ - * / %` and their compound assignments, unary minus,
     * and `++`/`--`. A plain read does not (whatever produced the value wrapped it), and a negated LITERAL is a
     * number the source already names. `%` cannot leave the range, but is stamped ("rem") for what every division
     * owes: Kotlin throws ArithmeticException on a zero divisor, where a double-only target answers Infinity, 0 or
     * NaN and C++ traps, and `Int.MIN_VALUE % -1` is 0 where C++'s `%` is undefined. Like [stampFloatPrecision], this
     * keeps the wrapping where Kotlin's own is - one per operation - rather than on every mention. A Long is
     * deliberately not wrapped: a target whose only number is a double cannot hold one past 2^53 at all
     * (docs/known-limitations.md), and wrapping at 64 bits would only dress that up; its `/` and `%` are stamped
     * [LONG_DIVISION] for the same divisor check.
     */
    private fun stampIntArithmetic(file: KtFile) {
        fun isInt(expression: KtExpression?): Boolean =
            expression != null && KtoxAnalysis.typeFqnOf(expression)?.removeSuffix("?") == "kotlin.Int"
        // A collection's sum answering an Int wraps too ([INT_SUM]).
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() !in INT_SUM_FUNCTIONS || !isInt(call)) continue
            val bound = KtoxAnalysis.resolvedCallableFqn(callee) ?: continue
            if (bound.startsWith("kotlin.collections.") || bound.startsWith("kotlin.sequences.")) {
                call.putUserData(INT_SUM, true)
            }
        }
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid) continue
            val kind =
                INT_WRAPPING_OPERATORS[binary.operationToken]?.takeIf { isInt(binary) }
                    // An assignment answers Unit; the value it STORES is what has to be an Int.
                    ?: INT_WRAPPING_ASSIGNMENTS[binary.operationToken]?.takeIf { isInt(binary.left) }
            if (kind != null) {
                binary.putUserData(INT_ARITHMETIC, kind)
                continue
            }
            // A Long's named bitwise infix (`a and b`, `v shl 40`): the operation, by its name.
            val infixName = binary.operationReference.getReferencedName()
            if (binary.operationToken == org.jetbrains.kotlin.lexer.KtTokens.IDENTIFIER && infixName in LONG_BITWISE_OPERATIONS &&
                KtoxAnalysis.typeFqnOf(binary)?.removeSuffix("?") == "kotlin.Long"
            ) {
                binary.putUserData(LONG_BITWISE, infixName)
                continue
            }
            val longKind = LONG_DIVISIONS[binary.operationToken] ?: continue
            val judged = if (binary.operationToken in org.jetbrains.kotlin.lexer.KtTokens.ALL_ASSIGNMENTS) binary.left else binary
            if (judged != null && KtoxAnalysis.typeFqnOf(judged)?.removeSuffix("?") == "kotlin.Long") {
                binary.putUserData(LONG_DIVISION, longKind)
            }
        }
        for (unary in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtUnaryExpression>()) {
            if (!unary.isValid) continue
            val operand = unary.baseExpression ?: continue
            val kind =
                when (unary.operationToken) {
                    org.jetbrains.kotlin.lexer.KtTokens.MINUS ->
                        if (unary is org.jetbrains.kotlin.psi.KtPrefixExpression &&
                            operand !is org.jetbrains.kotlin.psi.KtConstantExpression && isInt(unary)
                        ) {
                            "neg"
                        } else {
                            null
                        }
                    org.jetbrains.kotlin.lexer.KtTokens.PLUSPLUS -> "inc".takeIf { isInt(operand) }
                    org.jetbrains.kotlin.lexer.KtTokens.MINUSMINUS -> "dec".takeIf { isInt(operand) }
                    else -> null
                } ?: continue
            unary.putUserData(INT_ARITHMETIC, kind)
        }
    }

    private val LONG_BITWISE_OPERATIONS: Set<String> = setOf("and", "or", "xor", "shl", "shr", "ushr")

    /** Stamps [COMPARATOR_VALUE] receivers and [FUNCTION_TYPED_ARGUMENT] arguments - questions about the frontend's types. */
    private fun stampValueKinds(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            for (argument in call.valueArguments) {
                val expression = argument.getArgumentExpression() ?: continue
                if (expression is org.jetbrains.kotlin.psi.KtLambdaExpression || argument is org.jetbrains.kotlin.psi.KtLambdaArgument) continue
                if (KtoxAnalysis.isFunctionTyped(expression)) expression.putUserData(FUNCTION_TYPED_ARGUMENT, true)
            }
            val name = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: continue
            if (name !in KotlinMetadata.COMPARATOR_MEMBERS) continue
            val receiver = (call.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression === call }?.receiverExpression ?: continue
            if (KtoxAnalysis.isComparatorTyped(receiver)) receiver.putUserData(COMPARATOR_VALUE, true)
        }
    }

    /** Stamps every `recv.name` whose receiver's class declares `name` as a plain property ([PLAIN_MEMBER_ACCESS]). */
    private fun stampPlainMemberAccesses(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val name = (qualified.selectorExpression as? KtNameReferenceExpression)?.getReferencedName() ?: continue
            val owner = org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(qualified, KtClassOrObject::class.java)
            if (resolution.receiverDeclaresPlainProperty(qualified.receiverExpression, name, owner)) {
                qualified.putUserData(PLAIN_MEMBER_ACCESS, true)
            }
        }
    }

    /** Stamps every `in` / `!in` the frontend bound to a program's own `contains` ([USER_CONTAINS]). */
    private fun stampUserContains(file: KtFile) {
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid) continue
            val text = binary.operationReference.text
            if ((text == "in" || text == "!in") && KtoxAnalysis.containsIsProgramDeclaration(binary)) binary.putUserData(USER_CONTAINS, true)
        }
    }

    /**
     * Stamps every `++` / `--` the frontend bound to an `inc` / `dec` the program declares ([USER_STEP]), and every
     * compound assignment it bound to an operator the program declares ([USER_ASSIGN_OPERATOR]).
     */
    private fun stampUserSteps(file: KtFile) {
        for (unary in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtUnaryExpression>()) {
            if (!unary.isValid || !unary.isStep()) continue
            if (KtoxAnalysis.stepIsProgramDeclaration(unary)) {
                unary.putUserData(USER_STEP, if (unary.operationToken == org.jetbrains.kotlin.lexer.KtTokens.PLUSPLUS) "inc" else "dec")
            }
        }
        for (prefix in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtPrefixExpression>()) {
            if (!prefix.isValid || prefix.isStep()) continue
            KtoxAnalysis.programMemberUnaryOperatorOf(prefix)?.let { prefix.putUserData(USER_UNARY_OPERATOR, it) }
        }
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid) continue
            val token = binary.operationToken
            if (token !in org.jetbrains.kotlin.lexer.KtTokens.ALL_ASSIGNMENTS || token == org.jetbrains.kotlin.lexer.KtTokens.EQ) continue
            KtoxAnalysis.programOperatorNameOf(binary)?.let { binary.putUserData(USER_ASSIGN_OPERATOR, it) }
        }
    }

    /** Whether [this] is a `++` or a `--`. */
    private fun org.jetbrains.kotlin.psi.KtUnaryExpression.isStep(): Boolean =
        operationToken == org.jetbrains.kotlin.lexer.KtTokens.PLUSPLUS ||
            operationToken == org.jetbrains.kotlin.lexer.KtTokens.MINUSMINUS

    /**
     * Stamps every object literal with the enclosing locals and parameters it reads ([OBJECT_LITERAL_CAPTURES]), a
     * captured `var` as a boxed local ([BOXED_LOCAL], every reference [BOXED_LOCAL_REF]), and a literal a local holds
     * without a declared type as keeping its own type ([OBJECT_LITERAL_OWN_TYPE]).
     */
    /** Stamps each plain override property of [literal] whose interface property is accessor-read ([LITERAL_ACCESSOR]). */
    private fun stampLiteralAccessors(literal: org.jetbrains.kotlin.psi.KtObjectLiteralExpression) {
        val declaration = literal.objectDeclaration
        val supertypes =
            declaration.superTypeListEntries.mapNotNull { entry ->
                entry.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim()?.substringAfterLast('.')
                    ?.let { name -> resolution.resolveSymbols(name).filterIsInstance<org.jetbrains.kotlin.psi.KtClass>().firstOrNull() }
            }
        for (property in declaration.body?.properties.orEmpty()) {
            if (property.getter?.bodyExpression != null || !property.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD)) continue
            val accessorRead =
                supertypes.any { owner ->
                    owner.body?.properties.orEmpty().any { it.name == property.name && it.isAbstractMember() }
                }
            if (accessorRead) property.putUserData(LITERAL_ACCESSOR, true)
        }
    }

    private fun stampObjectLiteralCaptures(file: KtFile) {
        val boxed = mutableSetOf<PsiElement>()
        for (literal in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtObjectLiteralExpression>()) {
            if (!literal.isValid) continue
            val holder = (literal.parent as? KtProperty)?.takeIf { it.isLocal && it.typeReference == null && it.initializer === literal }
            if (holder != null) literal.putUserData(OBJECT_LITERAL_OWN_TYPE, true)
            stampLiteralAccessors(literal)
            val captures = linkedMapOf<String, CapturedLocal>()
            for (reference in literal.collectDescendantsOfType<KtNameReferenceExpression>()) {
                if ((reference.parent as? KtQualifiedExpression)?.selectorExpression === reference) continue
                val target = KtoxAnalysis.declarationOfReference(reference) ?: continue
                val local: org.jetbrains.kotlin.psi.KtNamedDeclaration =
                    (target as? KtProperty)?.takeIf { it.isLocal }
                        ?: (target as? org.jetbrains.kotlin.psi.KtParameter)?.takeIf { it.ownerFunction is KtNamedFunction || it.ownerFunction is org.jetbrains.kotlin.psi.KtFunctionLiteral }
                        ?: continue
                if (org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.isAncestor(literal, local, false)) continue
                val name = local.name ?: continue
                if (name in captures) continue
                val type = KtoxAnalysis.declaredTypeFqnOf(reference)?.replace(Regex("\\b[a-z][A-Za-z0-9_]*\\."), "") ?: continue
                val isVar = (local as? KtProperty)?.isVar == true
                captures[name] = CapturedLocal(name, isVar, type)
                if (isVar) {
                    local.putUserData(BOXED_LOCAL, type)
                    boxed.add(local)
                }
            }
            if (captures.isNotEmpty()) literal.putUserData(OBJECT_LITERAL_CAPTURES, captures.values.toList())
        }
        if (boxed.isEmpty()) return
        for (reference in file.collectDescendantsOfType<KtNameReferenceExpression>()) {
            if (!reference.isValid) continue
            if (KtoxAnalysis.declarationOfReference(reference) in boxed) reference.putUserData(BOXED_LOCAL_REF, true)
        }
    }

    /** Stamps every `++`/`--` whose value is read where it stands ([STEP_VALUE_READ]) — see [valueIsRead]. */
    private fun stampStepValues(file: KtFile) {
        for (unary in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtUnaryExpression>()) {
            if (!unary.isValid || !unary.isStep()) continue
            if (valueIsRead(unary)) unary.putUserData(STEP_VALUE_READ, true)
        }
    }

    /**
     * Whether [expression]'s value is read where it STANDS.
     *
     * A statement of a block is not — unless it is the last statement of a lambda that answers something (the
     * frontend's used-as-expression answer counts the last statement of every block, so it is not asked; whether the
     * lambda answers anything, [KtoxAnalysis.returnsUnit], is). The last statement of a braced branch, an `if` branch,
     * a `when` branch, a `try` block and a `catch` block are read exactly when the construct's own value is. A loop
     * body's, a function body's, an init block's and a `finally`'s never are. Anywhere else — an initializer, an
     * argument, an operand, a return value, a condition, a receiver — it is.
     */
    private fun valueIsRead(expression: KtExpression): Boolean =
        when (val parent = expression.parent) {
            is KtBlockExpression ->
                parent.statements.lastOrNull() === expression &&
                    when (val holder = parent.parent) {
                        is org.jetbrains.kotlin.psi.KtFunctionLiteral -> KtoxAnalysis.returnsUnit(holder) != true
                        is org.jetbrains.kotlin.psi.KtContainerNodeForControlStructureBody,
                        is org.jetbrains.kotlin.psi.KtWhenEntry,
                        is org.jetbrains.kotlin.psi.KtTryExpression,
                        is org.jetbrains.kotlin.psi.KtCatchClause,
                        -> valueIsRead(parent)
                        else -> false
                    }
            is org.jetbrains.kotlin.psi.KtContainerNodeForControlStructureBody ->
                when (val structure = parent.parent) {
                    is org.jetbrains.kotlin.psi.KtIfExpression -> structure.`else` != null && valueIsRead(structure)
                    else -> false
                }
            is org.jetbrains.kotlin.psi.KtWhenEntry ->
                (parent.parent as? org.jetbrains.kotlin.psi.KtWhenExpression)?.let { valueIsRead(it) } == true
            is org.jetbrains.kotlin.psi.KtTryExpression -> valueIsRead(parent)
            is org.jetbrains.kotlin.psi.KtCatchClause ->
                (parent.parent as? org.jetbrains.kotlin.psi.KtTryExpression)?.let { valueIsRead(it) } == true
            is org.jetbrains.kotlin.psi.KtFinallySection -> false
            is org.jetbrains.kotlin.psi.KtParenthesizedExpression,
            is org.jetbrains.kotlin.psi.KtLabeledExpression,
            is org.jetbrains.kotlin.psi.KtAnnotatedExpression,
            -> valueIsRead(parent)
            else -> true
        }

    /**
     * What [original] - a compound assignment or a step - was stamped with as an operation, carried onto [synthesized],
     * the operation a rewrite wrote to compute the value it stores. The frontend never typed the synthesized node, so
     * nothing else would stamp it: an accessor-backed Int (`h.hp += 5`, `h.hp++`, written as `SetHp(GetHp() + 5)`) went
     * unwrapped, and an accessor-backed list's `items += "a"` was a number's `+`. An Int's wrap ([INT_ARITHMETIC]) and a
     * Float's rounding ([FLOAT_PRECISION]) go over, a step's becoming the addition or subtraction it is; so do a Long's
     * division, a floating remainder, a Char's arithmetic and the collection overload the frontend bound
     * ([OPERATOR_OPERAND] and what goes beside it). The value stored is of the type the target is.
     */
    private fun carryOperatorStamps(
        original: KtExpression,
        synthesized: KtExpression,
    ) {
        original.getUserData(INT_ARITHMETIC)?.let { kind ->
            synthesized.putUserData(
                INT_ARITHMETIC,
                when (kind) {
                    "inc" -> "add"
                    "dec" -> "sub"
                    else -> kind
                },
            )
        }
        original.getUserData(FLOAT_PRECISION)?.let { synthesized.putUserData(FLOAT_PRECISION, it) }
        original.getUserData(LONG_DIVISION)?.let { synthesized.putUserData(LONG_DIVISION, it) }
        original.getUserData(OPERATOR_OPERAND)?.let { synthesized.putUserData(OPERATOR_OPERAND, it) }
        original.getUserData(OPERATOR_RECEIVER)?.let { synthesized.putUserData(OPERATOR_RECEIVER, it) }
        original.getUserData(OPERATOR_RESULT_TYPE)?.let { synthesized.putUserData(OPERATOR_RESULT_TYPE, it) }
        original.getUserData(OPERAND_MAY_BE_COLLECTION)?.let { synthesized.putUserData(OPERAND_MAY_BE_COLLECTION, it) }
        val target =
            when (original) {
                is KtBinaryExpression -> original.left
                is KtUnaryExpression -> original.baseExpression
                else -> null
            }
        val type = target?.let { KtoxAnalysis.typeFqnOf(it) }?.removeSuffix("?")
        // An assignment (a step re-expressed as `+= 1`) answers nothing; an operation answers what the target holds.
        val assigns = (synthesized as? KtBinaryExpression)?.operationToken in org.jetbrains.kotlin.lexer.KtTokens.ALL_ASSIGNMENTS
        if (!assigns) type?.let { synthesized.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
        // A Char's `c += 2` and `c++` are the Char plus an Int; a floating `%=` is the floating remainder.
        val charStep =
            when (val kind = original.getUserData(CHAR_ARITHMETIC)) {
                "inc" -> "charPlus"
                "dec" -> "charMinus"
                else -> kind
            }
        val charCompound =
            (original as? KtBinaryExpression)?.takeIf {
                type == "kotlin.Char" && it.right?.let { right -> KtoxAnalysis.typeFqnOf(right)?.removeSuffix("?") } == "kotlin.Int"
            }?.let {
                when (it.operationToken) {
                    org.jetbrains.kotlin.lexer.KtTokens.PLUSEQ -> "charPlus"
                    org.jetbrains.kotlin.lexer.KtTokens.MINUSEQ -> "charMinus"
                    else -> null
                }
            }
        (charStep ?: charCompound)?.let { synthesized.putUserData(CHAR_ARITHMETIC, it) }
        if ((original as? KtBinaryExpression)?.operationToken == org.jetbrains.kotlin.lexer.KtTokens.PERCEQ &&
            (type == "kotlin.Double" || type == "kotlin.Float")
        ) {
            synthesized.putUserData(FLOATING_REMAINDER, true)
        }
    }

    /** The read of [target] a rewrite wrote, given the type the frontend gave [target]. */
    private fun typedLike(
        read: KtExpression,
        target: KtExpression?,
    ) {
        target?.let { KtoxAnalysis.typeFqnOf(it) }?.removeSuffix("?")?.let { read.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
    }

    /**
     * Stamps every property whose initializer reads a PLAIN constructor parameter
     * ([INITIALIZER_READS_CONSTRUCTOR_PARAMETER]).
     *
     * Kotlin allows it — the parameter is in scope for every initializer — and a `val`/`var` parameter is a member
     * every target can read anywhere, so only the plain ones are the question. A target that initializes its fields
     * outside the constructor cannot reach them there.
     *
     * Read off the SOURCE rather than the frontend: this runs after the lowerings, so a property a lowering WROTE (a
     * `by` delegate is one) is covered too, and those are nodes the frontend never saw. A lambda parameter of the
     * same name inside an initializer stamps it needlessly, which costs the target only the move it would make
     * anyway.
     */
    private fun stampConstructorParameterInitializers(file: KtFile) {
        for (klass in file.collectDescendantsOfType<KtClass>()) {
            if (!klass.isValid) continue
            val plainParameters =
                klass.primaryConstructorParameters
                    .filterNot { it.hasValOrVar() }
                    .mapNotNull { it.name }
                    .toSet()
            if (plainParameters.isEmpty()) continue
            for (property in klass.body?.properties.orEmpty()) {
                val initializer = property.initializer ?: continue
                val reads =
                    initializer
                        .collectDescendantsOfType<KtNameReferenceExpression>()
                        .any { it.getReferencedName() in plainParameters }
                if (reads) property.putUserData(INITIALIZER_READS_CONSTRUCTOR_PARAMETER, true)
            }
        }
    }

    /** Stamps every parameter whose default only its function can evaluate ([DEFAULT_IN_CALLEE]). */
    private fun stampCalleeScopeDefaults(file: KtFile) {
        for (function in file.collectDescendantsOfType<KtNamedFunction>()) {
            val parameters = function.valueParameters.filter { it.defaultValue != null && !it.isVarArg }
            if (parameters.isEmpty()) continue
            // An override takes its defaults from what it overrides, and its signature has to be that one's: only a
            // function nothing overrides evaluates its own.
            val owner = function.containingClassOrObject
            if (function.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OPEN_KEYWORD) ||
                function.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.ABSTRACT_KEYWORD) ||
                function.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD) ||
                (owner as? KtClass)?.isInterface() == true
            ) {
                continue
            }
            for (parameter in parameters) {
                if (KtoxAnalysis.defaultReadsCalleeScope(parameter, function)) parameter.putUserData(DEFAULT_IN_CALLEE, true)
            }
        }
    }

    /**
     * Stamps every GENERIC call with the type arguments it resolves with ([RESOLVED_TYPE_ARGUMENTS]).
     *
     * A call to a source declaration only: the stdlib and the host's own surface are lowered by name into each
     * target's own shapes, where Kotlin's type arguments mean nothing.
     */
    private fun stampResolvedTypeArguments(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid || call.typeArguments.isNotEmpty()) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            // A SOURCE function only. The stdlib and the host's surface are lowered by name into each target's own
            // shapes, where Kotlin's type arguments mean nothing and writing them would only get in the way.
            // ...except an EMPTY collection constructor (`mutableListOf()` as a getOrPut default), whose element type a
            // statically typed target can take from nowhere else: it rendered a `{}` no lambda could answer with.
            val emptyCollection =
                call.valueArguments.isEmpty() &&
                    (callee.getReferencedName() in KotlinMetadata.LIST_CONSTRUCTORS ||
                        callee.getReferencedName() in KotlinMetadata.SET_CONSTRUCTORS ||
                        callee.getReferencedName() in KotlinMetadata.MAP_CONSTRUCTORS)
            if (!emptyCollection && KtoxAnalysis.declarationOfReference(callee) !is org.jetbrains.kotlin.psi.KtNamedFunction) continue
            // In type-reference shape (simple names, as every other type a stamp carries: emission is flat, and a
            // package qualifier is a Kotlin spelling no target writes), each argument with its own arguments.
            val arguments = KtoxAnalysis.resolvedTypeArgumentsOf(call) ?: continue
            call.putUserData(RESOLVED_TYPE_ARGUMENTS, arguments)
        }
    }

    /**
     * Stamps an ENUM's companion members ([ENUM_COMPANION_MEMBER], the enum's name): each declaration in the
     * companion's body, and every reference the frontend bound to one - `Color.byHex(h)`, `Color.DEFAULT`, a bare
     * `MAX` inside the companion. A C++ enum has no statics; its companion's members are free faces beside it.
     */
    private fun stampEnumCompanionMembers(file: KtFile) {
        for (enum in file.collectDescendantsOfType<KtClass> { it.isEnum() }) {
            val name = enum.name ?: continue
            for (companion in enum.companionObjects) {
                for (member in companion.declarations) {
                    if (member is KtNamedFunction || member is KtProperty) member.putUserData(ENUM_COMPANION_MEMBER, name)
                }
            }
        }
        for (reference in file.collectDescendantsOfType<KtNameReferenceExpression>()) {
            if (!reference.isValid) continue
            val enumName = KtoxAnalysis.enumCompanionMemberOwnerOf(reference) ?: continue
            reference.putUserData(ENUM_COMPANION_MEMBER, enumName)
        }
    }

    /**
     * Stamps the NAMED spelling of an indexed read on a list, an array or a string - `xs.get(2)`, bound to
     * `kotlin.collections.List.get`, `kotlin.Array.get`, a primitive array's or `kotlin.CharSequence.get` -
     * ([INDEXED_GET_CALL]): the bound-checked read `xs[2]` is, which throws IndexOutOfBoundsException past the end. lua
     * called a member `get` a table has not got (nil); a map's `get` is the map's own and is not stamped.
     */
    private fun stampNamedIndexedGets(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() != "get") continue
            if (call.lambdaArguments.isNotEmpty() || call.valueArguments.size != 1) continue
            if (KtoxAnalysis.resolvedCallableFqn(callee) !in INDEXED_GET_MEMBERS) continue
            call.putUserData(INDEXED_GET_CALL, true)
        }
    }

    private val INDEXED_GET_MEMBERS: Set<String> =
        setOf("kotlin.collections.List.get", "kotlin.collections.MutableList.get", "kotlin.Array.get", "kotlin.CharSequence.get", "kotlin.String.get") +
            KotlinMetadata.PRIMITIVE_ARRAY_ELEMENT_TYPES.keys.map { "kotlin.$it.get" }

    /**
     * Stamps the THEN branch of every `if` used as a value whose type is neither nullable nor Boolean
     * ([VALUE_NEVER_NULL_OR_FALSE]): the frontend's type, which is what the question is about. A block branch is
     * stamped on its single statement, the expression the branch is.
     */
    private fun stampValuesNeverNullOrFalse(file: KtFile) {
        for (ifExpression in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtIfExpression>()) {
            if (!ifExpression.isValid || ifExpression.`else` == null) continue
            if (KtoxAnalysis.isUsedAsExpression(ifExpression) == false) continue
            val then = ifExpression.then ?: continue
            val value = if (then is KtBlockExpression) then.statements.singleOrNull() ?: continue else then
            // A value class is its underlying value at run time: `value class Flag(val on: Boolean)` may be false.
            val type = KtoxAnalysis.valueClassErasureOf(value) ?: KtoxAnalysis.typeFqnOf(value) ?: continue
            // A type parameter may be given Boolean; `Any` may hold one.
            if (type.endsWith("?") || type.substringBefore('<') in VALUES_THAT_MAY_BE_FALSE_OR_ABSENT) continue
            if (KtoxAnalysis.isTypeParameterTyped(value)) continue
            // A NATIVE call's value is the host's, whatever its declared type says: a host answers nil where it likes.
            val call = (value as? KtCallExpression) ?: ((value as? KtQualifiedExpression)?.selectorExpression as? KtCallExpression)
            if (call != null && KtoxAnalysis.callsNative(call)) continue
            value.putUserData(VALUE_NEVER_NULL_OR_FALSE, true)
        }
    }

    private val VALUES_THAT_MAY_BE_FALSE_OR_ABSENT: Set<String> = setOf("kotlin.Boolean", "kotlin.Unit", "kotlin.Nothing", "kotlin.Any")

    /** Stamps a range's or progression's `first` / `last` / `step` read ([RANGE_BOUND_READ]). */
    private fun stampRangeBoundReads(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val selector = qualified.selectorExpression as? KtNameReferenceExpression ?: continue
            if (selector.getReferencedName() !in RANGE_BOUND_NAMES) continue
            val receiverType = KtoxAnalysis.typeFqnOf(qualified.receiverExpression) ?: continue
            if (!receiverType.startsWith("kotlin.ranges.")) continue
            qualified.putUserData(RANGE_BOUND_READ, true)
        }
    }

    /** A progression's `first`, `last` and `step`, and the ClosedRange faces of the two bounds, `start` and `endInclusive`. */
    private val RANGE_BOUND_NAMES: Set<String> = setOf("first", "last", "step", "start", "endInclusive")

    /**
     * Stamps every reference Kotlin SMART CASTS with the type it is narrowed to here ([SMART_CAST_TYPE]).
     *
     * `is Box -> shape.side` reads a Box's member off something declared a Shape. lua and JS never notice; C++ reads
     * the member on the base type and does not compile. The frontend is the only thing that knows a reference is
     * narrowed, and it only knows while the tree is the one it analyzed.
     */
    private fun stampSmartCasts(file: KtFile) {
        for (reference in file.collectDescendantsOfType<KtNameReferenceExpression>()) {
            if (!reference.isValid) continue
            // In type-reference shape, arguments included: `is List<*>` narrows to `List<*>`, and a target that maps
            // the type has to see the star (C++ maps it to its nullable Any).
            val narrowed = KtoxAnalysis.smartCastTypeTextOf(reference) ?: continue
            reference.putUserData(SMART_CAST_TYPE, narrowed.removeSuffix("?"))
            if (KtoxAnalysis.smartCastDropsNull(reference)) reference.putUserData(SMART_CAST_DROPS_NULL, true)
            val declared = KtoxAnalysis.declaredTypeFqnOf(reference)?.removeSuffix("?")
            if (declared == "kotlin.Any") {
                reference.putUserData(SMART_CAST_FROM_ANY, true)
            }
            if (declared != null && resolution.resolveSymbols(declared.substringAfterLast('.')).any { it is KtClass && it.isInterface() }) {
                reference.putUserData(SMART_CAST_VIA_INTERFACE, true)
            }
        }
        // A nullable receiver's `this`, read where Kotlin knows it is there ([writeNullDroppingReceivers]).
        for (written in file.collectDescendantsOfType<KtThisExpression>()) {
            if (!written.isValid || !KtoxAnalysis.thisSmartCastDropsNull(written)) continue
            written.putUserData(SMART_CAST_DROPS_NULL, true)
        }
        stampAnyValues(file)
        stampLateinitChecks(file)
        stampInferredReturnTypes(file)
        stampLambdaReceivers(file)
    }

    /**
     * Stamps `Regex(pattern[, option])` and `pattern.toRegex([option])` ([REGEX_VALUE]): the runtime's Regex value,
     * the options as flags. The option is read as written (`RegexOption.IGNORE_CASE`, `setOf(RegexOption.…)`): a
     * RegexOption no target's engine has is refused here, where the frontend can still say what was written.
     */
    private fun stampRegexValues(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val name = callee.getReferencedName()
            if (name != "Regex" && name != "toRegex") continue
            val bound = KtoxAnalysis.resolvedCallableFqn(callee) ?: continue
            val optionIndex =
                when {
                    name == "Regex" && bound == "kotlin.text.Regex.<init>" -> 1
                    name == "toRegex" && bound == "kotlin.text.toRegex" -> 0
                    else -> continue
                }
            val option = call.valueArguments.getOrNull(optionIndex)?.getArgumentExpression()
            call.putUserData(REGEX_VALUE, option?.let { regexFlagsOf(call, it) } ?: "")
        }
    }

    /**
     * Stamps every call of kotlin.random's `Random(seed)` ([SEEDED_RANDOM]), as the frontend bound it, and every bare
     * `Random` naming the default Random as a value ([DEFAULT_RANDOM]).
     */
    private fun stampSeededRandoms(file: KtFile) {
        // `Random.Default` is the default Random the bare `Random` names: written as it (the receiver moves, its binding
        // with it), so every target meets one spelling. JS refused `Random.Default.nextInt(3)` at transpile.
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val receiver = qualified.receiverExpression as? KtNameReferenceExpression ?: continue
            val selector = qualified.selectorExpression as? KtNameReferenceExpression ?: continue
            if (receiver.getReferencedName() != "Random" || selector.getReferencedName() != "Default") continue
            if (KtoxAnalysis.typeFqnOf(qualified)?.removeSuffix("?") != "kotlin.random.Random.Default") continue
            // `Random` there is the class's name, which the frontend gave no value type: the written default is stamped.
            val node = receiver.node
            node.treeParent.removeChild(node)
            qualified.node.treeParent.replaceChild(qualified.node, node)
            receiver.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.random.Random.Default")
            receiver.putUserData(DEFAULT_RANDOM, true)
        }
        for (name in file.collectDescendantsOfType<KtNameReferenceExpression>()) {
            if (!name.isValid || name.getReferencedName() != "Random") continue
            val parent = name.parent
            if (parent is KtCallExpression && parent.calleeExpression === name) {
                if (KtoxAnalysis.resolvedCallableFqn(name) == "kotlin.random.Random") parent.putUserData(SEEDED_RANDOM, true)
                continue
            }
            if (KtoxAnalysis.typeFqnOf(name)?.removeSuffix("?") == "kotlin.random.Random.Default") name.putUserData(DEFAULT_RANDOM, true)
        }
    }

    private val REGEX_OPTION_FLAGS: Map<String, String> =
        mapOf("IGNORE_CASE" to "i", "MULTILINE" to "m", "DOT_MATCHES_ALL" to "s", "LITERAL" to "L")

    private fun regexFlagsOf(
        call: KtCallExpression,
        option: KtExpression,
    ): String {
        val names = Regex("RegexOption\\.([A-Z_]+)").findAll(option.text).map { it.groupValues[1] }.toList()
        if (names.isEmpty()) {
            throw KtoxUnsupportedException(
                "ktox: a Regex option that is not written as a RegexOption entry (`${option.text}`, ${call.containingKtFile.name} line " +
                    "${call.kotlinLine()}) - write `RegexOption.IGNORE_CASE` or `setOf(RegexOption.…)`.",
            )
        }
        return names.joinToString("") { name ->
            REGEX_OPTION_FLAGS[name] ?: throw KtoxUnsupportedException(
                "ktox: RegexOption.$name (${call.containingKtFile.name} line ${call.kotlinLine()}) has no engine in any target; IGNORE_CASE, " +
                    "MULTILINE, DOT_MATCHES_ALL and LITERAL do.",
            )
        }
    }

    /** Stamps every qualified expression's receiver the frontend types as a Sequence ([SEQUENCE_VALUE]). */
    private fun stampSequenceValues(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val receiver = qualified.receiverExpression
            val type = KtoxAnalysis.typeFqnOf(receiver)?.substringBefore('<')?.removeSuffix("?") ?: continue
            if (type == "kotlin.sequences.Sequence") receiver.putUserData(SEQUENCE_VALUE, true)
        }
    }

    /**
     * Stamps every lateinit property ([LATEINIT_PROPERTY]), `this::x.isInitialized` / `obj::x.isInitialized` on one
     * ([LATEINIT_CHECK]) and every read of one ([LATEINIT_READ]), which the targets check before they answer it.
     */
    private fun stampLateinitChecks(file: KtFile) {
        for (property in file.collectDescendantsOfType<KtProperty>()) {
            if (property.isValid && property.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.LATEINIT_KEYWORD)) {
                property.putUserData(LATEINIT_PROPERTY, true)
            }
        }
        for (qualified in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            if ((qualified.selectorExpression as? KtNameReferenceExpression)?.getReferencedName() != "isInitialized") continue
            val reference = qualified.receiverExpression as? org.jetbrains.kotlin.psi.KtCallableReferenceExpression ?: continue
            val property = KtoxAnalysis.lateinitPropertyOf(reference.callableReference) ?: continue
            qualified.putUserData(LATEINIT_CHECK, property.declaredNativeName() ?: property.name ?: continue)
        }
        // Every READ of a lateinit property: the reference, or the qualified expression it is the selector of. A write
        // target, a callable reference (`::x`) and a safe call's selector (`h?.x`, which answers null for a null `h`)
        // are not reads.
        for (reference in file.collectDescendantsOfType<KtNameReferenceExpression>()) {
            if (!reference.isValid) continue
            if (reference.parent is org.jetbrains.kotlin.psi.KtCallableReferenceExpression) continue
            val name = KtoxAnalysis.lateinitPropertyNameOf(reference) ?: continue
            val read: KtExpression =
                (reference.parent as? org.jetbrains.kotlin.psi.KtDotQualifiedExpression)?.takeIf { it.selectorExpression === reference }
                    ?: reference
            if ((read.parent as? org.jetbrains.kotlin.psi.KtSafeQualifiedExpression)?.selectorExpression === read) continue
            if (isWriteTarget(read)) continue
            read.putUserData(LATEINIT_READ, name)
        }
    }

    /** Whether [e] is written rather than read: the left side of an assignment, or the operand of `++` / `--`. */
    private fun isWriteTarget(e: KtExpression): Boolean {
        val parent = e.parent
        return (
            parent is KtBinaryExpression && parent.left === e &&
                parent.operationToken in org.jetbrains.kotlin.lexer.KtTokens.ALL_ASSIGNMENTS
        ) ||
            (parent is org.jetbrains.kotlin.psi.KtUnaryExpression && parent.isStep())
    }

    /**
     * Stamps every class member function declared without a return type with the type the frontend inferred for it
     * ([INFERRED_RETURN_TYPE]) - see the key.
     */
    private fun stampInferredReturnTypes(file: KtFile) {
        for (function in file.collectDescendantsOfType<KtNamedFunction>()) {
            // A top-level function too: C++ declares one ahead of its definition, and a prototype spells its type.
            if (!function.isValid || function.typeReference != null || function.isLocal) continue
            if (function.bodyExpression == null) continue
            // A function a lowering WROTE (a secondary constructor's init member) has no descriptor to ask.
            if (function.getUserData(SYNTHESIZED_DECLARATION) == true) continue
            KtoxAnalysis.functionReturnTypeText(function)?.let { function.putUserData(INFERRED_RETURN_TYPE, it) }
        }
    }

    /** Stamps every receiver-typed lambda a program declaration takes with its receiver ([LAMBDA_RECEIVER_TYPE]). */
    private fun stampLambdaReceivers(file: KtFile) {
        for (lambda in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtLambdaExpression>()) {
            if (!lambda.isValid) continue
            val call =
                (lambda.parent as? org.jetbrains.kotlin.psi.KtLambdaArgument)?.parent as? KtCallExpression
                    ?: ((lambda.parent as? org.jetbrains.kotlin.psi.KtValueArgument)?.parent?.parent as? KtCallExpression)
            if (call != null && !boundToProgramDeclaration(call)) continue
            KtoxAnalysis.lambdaReceiverFqn(lambda)?.let { lambda.putUserData(LAMBDA_RECEIVER_TYPE, it) }
        }
    }

    /** Stamps the `is` operands, cast values, `when` subjects and elvis expressions described at [ANY_VALUE] and [ELVIS_NULLABLE_FALLBACK]. */
    private fun stampAnyValues(file: KtFile) {
        fun isAny(e: KtExpression?): Boolean = e != null && KtoxAnalysis.typeFqnOf(e)?.removeSuffix("?") == "kotlin.Any"
        for (e in file.collectDescendantsOfType<KtExpression>()) {
            if (!e.isValid) continue
            when (e) {
                is org.jetbrains.kotlin.psi.KtIsExpression -> if (isAny(e.leftHandSide)) e.leftHandSide.putUserData(ANY_VALUE, true)
                is org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS -> if (isAny(e.left)) e.left.putUserData(ANY_VALUE, true)
                is org.jetbrains.kotlin.psi.KtWhenExpression -> {
                    e.subjectExpression?.let { if (isAny(it)) it.putUserData(ANY_VALUE, true) }
                    // Which `in a..b` branches range over an integral type.
                    for (entry in e.entries) {
                        for (condition in entry.conditions) {
                            val range = (condition as? org.jetbrains.kotlin.psi.KtWhenConditionInRange)?.rangeExpression as? KtBinaryExpression ?: continue
                            val bound = KtoxAnalysis.typeFqnOf(range.left ?: continue)?.removeSuffix("?") ?: continue
                            if (bound in INTEGRAL_FQNS) condition.putUserData(INTEGRAL_RANGE, true)
                        }
                    }
                }
                is KtBinaryExpression ->
                    if (e.operationReference.text == "?:") {
                        stampElvisEvaluation(e)
                        if (e.right?.let { KtoxAnalysis.typeFqnOf(it) }?.endsWith("?") == true) e.putUserData(ELVIS_NULLABLE_FALLBACK, true)
                    }
                else -> {}
            }
        }
    }

    /** Stamps what evaluating an elvis takes ([ELVIS_LAZY_FALLBACK], [ELVIS_TO_ANY]). */
    private fun stampElvisEvaluation(e: KtBinaryExpression) {
        val right = e.right ?: return
        if (right is KtCallExpression || right.collectDescendantsOfType<KtCallExpression>().isNotEmpty()) {
            e.putUserData(ELVIS_LAZY_FALLBACK, true)
        }
        // The shape reader, not the FQN one: an intersection (`Int? ?: String` is `{Comparable<*> & Serializable}`) names
        // no class, and the shape reader answers it as the Any it is.
        val whole = KtoxAnalysis.typeShapeOf(e)?.fqn
        val left = e.left?.let { KtoxAnalysis.typeShapeOf(it)?.fqn }
        if (whole == "kotlin.Any" && left != null && left != "kotlin.Any") e.putUserData(ELVIS_TO_ANY, true)
    }

    private val MAP_ENTRY_MEMBERS: Set<String> = setOf("key", "value")

    private val MAP_ENTRY_TYPE_FQNS: Set<String> =
        setOf("kotlin.collections.Map.Entry", "kotlin.collections.MutableMap.MutableEntry")

    private val INTEGRAL_FQNS: Set<String> = setOf("kotlin.Int", "kotlin.Long", "kotlin.Short", "kotlin.Byte")

    /**
     * Stamps every `entry.key` / `entry.value` read whose receiver the frontend types as a Map.Entry
     * ([MAP_ENTRY_MEMBER]): a target whose entries are pairs (C++: std::pair, first and second) spells the members
     * from the stamp. The native-enum lowering stamped only the reads IT wrote, so `map.entries.joinToString { it.key }`
     * went out as `it.key` on a pair and did not compile.
     */
    /**
     * Rewrites a call THROUGH a map entry's key or value (`entry.value(3)`, the value a function) to the
     * `(entry.value)(3)` Kotlin reads it as: the entry's member read, which every target renders ([MAP_ENTRY_MEMBER]),
     * then called. C++ called a member `value` a std::pair has not got.
     */
    private fun lowerEntryValueCalls(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>().reversed()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val member = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: continue
            if (member !in MAP_ENTRY_MEMBERS) continue
            val receiverFqn = KtoxAnalysis.typeFqnOf(qualified.receiverExpression)?.removeSuffix("?") ?: continue
            if (receiverFqn !in MAP_ENTRY_TYPE_FQNS) continue
            val answered = KtoxAnalysis.typeFqnOf(qualified)
            val rewritten = factory.createExpression("(__ktox_r.$member)()") as KtCallExpression
            val read = (rewritten.calleeExpression as org.jetbrains.kotlin.psi.KtParenthesizedExpression).expression as KtDotQualifiedExpression
            val receiverNode = qualified.receiverExpression.node
            receiverNode.treeParent.removeChild(receiverNode)
            read.receiverExpression.node.let { it.treeParent.replaceChild(it, receiverNode) }
            val arguments = call.valueArgumentList
            if (arguments != null) {
                val argumentsNode = arguments.node
                argumentsNode.treeParent.removeChild(argumentsNode)
                rewritten.valueArgumentList!!.node.let { it.treeParent.replaceChild(it, argumentsNode) }
            }
            for (lambda in call.lambdaArguments) {
                val lambdaNode = lambda.node
                lambdaNode.treeParent.removeChild(lambdaNode)
                rewritten.node.addChild(lambdaNode, null)
            }
            read.putUserData(MAP_ENTRY_MEMBER, member)
            rewritten.putUserData(INVOKES_FUNCTION_VALUE, true)
            answered?.let { rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            qualified.node.treeParent.replaceChild(qualified.node, rewritten.node)
        }
    }

    private fun stampMapEntryMembers(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val member = (qualified.selectorExpression as? KtNameReferenceExpression)?.getReferencedName() ?: continue
            if (member !in MAP_ENTRY_MEMBERS) continue
            val receiverFqn = KtoxAnalysis.typeFqnOf(qualified.receiverExpression)?.removeSuffix("?") ?: continue
            if (receiverFqn in MAP_ENTRY_TYPE_FQNS) qualified.putUserData(MAP_ENTRY_MEMBER, member)
        }
    }

    /**
     * Stamps a NUMBER's conversion to another number with the type it answers ([NUMERIC_CONVERSION]).
     *
     * `toInt`, `toFloat` and their siblings read a STRING in Kotlin as well as a number, and the two are nothing
     * alike: one parses, one converts. A target that decides by the name renders the parse for both, which in C++ is
     * `std::stof(aDouble)` — it does not compile, and the whole family did it. The receiver's type is what says
     * which, so core says it once for every target.
     */
    private fun stampNumericConversions(file: KtFile) {
        lowerEntryValueCalls(file)
        stampMapEntryMembers(file)
        // A bare kotlin.math call the frontend bound ([MATH_FUNCTION]).
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            if ((call.parent as? KtQualifiedExpression)?.selectorExpression == call) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val bound = KtoxAnalysis.resolvedCallableFqn(callee) ?: continue
            if (bound.startsWith("kotlin.math.") && bound.substringAfterLast('.') == callee.getReferencedName()) {
                call.putUserData(MATH_FUNCTION, callee.getReferencedName())
            }
        }
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            // A kotlin.math extension PROPERTY the frontend bound (`x.ulp`, `x.sign`, `x.absoluteValue`), on the read:
            // lua read it as a field of a number, which does not exist.
            (qualified.selectorExpression as? KtNameReferenceExpression)?.let { name ->
                val bound = KtoxAnalysis.resolvedCallableFqn(name)
                if (bound != null && bound.startsWith("kotlin.math.") && bound.substringAfterLast('.') == name.getReferencedName()) {
                    qualified.putUserData(MATH_EXTENSION, name.getReferencedName())
                }
            }
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            // A kotlin.math receiver extension the frontend bound ([MATH_EXTENSION]).
            (call.calleeExpression as? KtNameReferenceExpression)?.let { callee ->
                val bound = KtoxAnalysis.resolvedCallableFqn(callee)
                if (bound != null && bound.startsWith("kotlin.math.") && bound.substringAfterLast('.') == callee.getReferencedName()) {
                    call.putUserData(MATH_EXTENSION, callee.getReferencedName())
                }
            }
            if (call.valueArguments.isNotEmpty()) continue
            val answers = KotlinMetadata.NUMERIC_CONVERSIONS[call.sourceCalleeName()] ?: continue
            val receiverFqn = KtoxAnalysis.typeFqnOf(qualified.receiverExpression)?.removeSuffix("?") ?: continue
            if (receiverFqn !in KotlinMetadata.NUMERIC_TYPE_FQNS) continue
            call.putUserData(NUMERIC_CONVERSION, answers)
            call.putUserData(NUMERIC_CONVERSION_FROM, receiverFqn.substringAfterLast('.'))
        }
    }

    /** Stamps every data class `copy` call with the class's property order ([DATA_CLASS_COPY]). */
    private fun stampDataClassCopies(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            if ((call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() != KotlinInfix.COPY) continue
            val names = KtoxAnalysis.dataClassPropertyNames(qualified.receiverExpression) ?: continue
            call.putUserData(DATA_CLASS_COPY, names)
        }
    }

    /**
     * An entry's `name` or `ordinal` read through a type that names no enum - `entry.name` on an `Enum<*>`, on a `T :
     * Enum<T>` - has no enum to ask: an entry is a bare value, and the read was a member of a string (nil in lua,
     * undefined in JS). Through a REIFIED `T` the enum is the descriptor the function was given, and the read is
     * stamped with it ([ENUM_IDENTITY_READ]). Through any other, it is the call of a function this writes into the
     * file, which asks each enum of the program whether the value is its entry:
     *
     *     fun __ktox_enumName(entry: Any?): String { if (entry is Suit) return entry.name; ...; throw ... }
     *
     * The first enum that has the value answers, in the order the program declares them: two enums that share a value
     * (two entries named `NONE`) share a name there, and the ordinal of the first.
     */
    private fun lowerErasedEnumReads(file: KtFile) {
        val written = mutableMapOf<String, String>()
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val selector = qualified.selectorExpression as? KtNameReferenceExpression ?: continue
            val member = selector.getReferencedName()
            if (member != "name" && member != "ordinal") continue
            if (KtoxAnalysis.resolvedCallableFqn(selector) != "kotlin.Enum.$member") continue
            val receiver = qualified.receiverExpression
            val erased = KtoxAnalysis.erasedEnumOf(receiver) ?: continue
            if (erased.isNotEmpty()) {
                qualified.putUserData(ENUM_IDENTITY_READ, erased)
                continue
            }
            val function = written.getOrPut(member) { erasedEnumRead(file, member) }
            if (!qualified.isValid) continue
            val answers = if (member == "name") "kotlin.String" else "kotlin.Int"
            val safe = qualified is KtSafeQualifiedExpression
            val rewritten = factory.createExpression(if (safe) "__ktox_recv?.let { __ktox_entry -> $function(__ktox_entry) }" else "$function(__ktox_recv)")
            val slot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_recv" }.single()
            moveInto(slot, receiver)
            if (safe) ((rewritten as KtQualifiedExpression).selectorExpression as? KtCallExpression)?.putUserData(STDLIB_ELIGIBLE, true)
            rewritten.collectDescendantsOfType<KtCallExpression> { (it.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() == function }
                .forEach { it.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, answers) }
            rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, if (safe) "$answers?" else answers)
            qualified.node.treeParent.replaceChild(qualified.node, rewritten.node)
        }
    }

    /**
     * Writes into [file] the function that reads [member] - `name`, `ordinal`, or `toString`, its string form - of an
     * entry of whichever enum of the program has it, and answers the function's name. An enum prints an entry by its
     * own `toString` where it declares one, and by the entry's name otherwise; a value that is no entry prints as itself.
     */
    private fun erasedEnumRead(
        file: KtFile,
        member: String,
    ): String {
        file.getUserData(ERASED_ENUM_READS)?.get(member)?.let { return it }
        val name = "__ktox_enum${member.replaceFirstChar { it.uppercaseChar() }}"
        val enums = resolution.programEnums.filter { it.name != null }
        val printers = enums.map { enum -> if (member == "toString") ownToStringOf(enum) else null }
        val checks =
            enums.indices.joinToString("") { index ->
                val read = if (member == "toString") (if (printers[index] != null) "toString()" else "name") else member
                "    if (entry is __ktox_E$index) return (entry as __ktox_E$index).$read\n"
            }
        val otherwise =
            if (member == "toString") "    return entry.toString()\n" else "    throw IllegalStateException(\"not an entry of an enum of this program\")\n"
        val function = factory.createFunction("fun $name(entry: Any?): ${if (member == "ordinal") "Int" else "String"} {\n$checks$otherwise}")
        for ((index, enum) in enums.withIndex()) {
            val emitted = enum.nativeName() ?: enum.name!!
            val fqn = enum.fqName?.asString() ?: enum.name!!
            for (check in function.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtIsExpression> { it.typeReference?.text == "__ktox_E$index" }) {
                check.putUserData(ENUM_TYPE_CHECK, emitted)
                check.putUserData(ENUM_MAY_BE_ABSENT, true)
                val read = (check.parent.parent as org.jetbrains.kotlin.psi.KtIfExpression).then!!.collectDescendantsOfType<KtDotQualifiedExpression>().single()
                read.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, if (member == "ordinal") "kotlin.Int" else "kotlin.String")
                val printer = printers[index]
                if (printer != null) {
                    (read.selectorExpression as KtCallExpression).putUserData(
                        RESOLVED_CALLEE,
                        ResolvedCallee(
                            valueParameters = emptyList(),
                            isExtension = false,
                            receiverFqn = fqn,
                            declaration = printer,
                            memberEmission = MemberEmission("toString", "toString", "", emptyList(), false),
                            overridesAnyMember = true,
                        ),
                    )
                } else {
                    read.putUserData(ENUM_IDENTITY_READ, enum.name)
                }
                // The cast is the value: only its type was ever the question.
                val cast = read.receiverExpression
                val value = factory.createExpression("entry")
                value.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, fqn)
                cast.node.treeParent.replaceChild(cast.node, value.node)
            }
        }
        val anchor = file.declarations.firstOrNull()
        if (anchor != null) {
            insertMoved(file, function, anchor)
            file.addAfter(factory.createNewLine(2), function)
        } else {
            insertMoved(file, function, null)
        }
        registerSynthesized(null, function)
        file.putUserData(ERASED_ENUM_READS, file.getUserData(ERASED_ENUM_READS).orEmpty() + (member to name))
        return name
    }

    /** The `toString` the program enum [enum] declares for itself, in its body or moved out of it already; null when it declares none. */
    private fun ownToStringOf(enum: KtClass): KtNamedFunction? =
        enum.body?.declarations.orEmpty().filterIsInstance<KtNamedFunction>().firstOrNull {
            it.name == "toString" && it.valueParameters.isEmpty() && it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD)
        }
            ?: enum.containingKtFile.declarations.filterIsInstance<KtNamedFunction>().firstOrNull {
                it.name == "toString" && it.valueParameters.isEmpty() && it.getUserData(ENUM_MEMBER_OWNER) === enum
            }

    /**
     * Stamps every `name` and `ordinal` read on an ENUM value with the enum's simple name ([ENUM_IDENTITY_READ]).
     *
     * A C++ enumerator knows neither, so the enum's emission carries them and the read calls into that - but which
     * reads those are is a question about the program, and core answers it once for every target.
     */
    private fun stampEnumIdentityReads(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val selector = qualified.selectorExpression as? KtNameReferenceExpression ?: continue
            val member = selector.getReferencedName()
            val receiver = qualified.receiverExpression
            // The frontend's type, or the type a lowering gave a receiver it wrote (the enum member lowering's `this`, the
            // parameter of the lambda a member reference is).
            // Stamped already, by what knew more than the receiver's type says ([lowerErasedEnumReads]).
            if (qualified.getUserData(ENUM_IDENTITY_READ) != null) continue
            val enumName =
                KtoxAnalysis.enumTypeName(receiver)
                    ?: (receiver.getUserData(KtoxAnalysis.SYNTHESIZED_TYPE) ?: receiver.getUserData(RETURN_TYPE_FQN))
                        ?.removeSuffix("?")
                        ?.substringAfterLast('.')
                        ?.takeIf { simple -> resolution.resolveSymbols(simple).any { (it as? KtClass)?.isEnum() == true } }
                    ?: continue
            if (member == "name" || member == "ordinal") {
                qualified.putUserData(ENUM_IDENTITY_READ, enumName)
                continue
            }
            // A CONSTRUCTOR property of the enum, or one its body stores ([ENUM_PROPERTY_READ]).
            val enum = resolution.resolveSymbols(enumName).filterIsInstance<KtClass>().firstOrNull { it.isEnum() } ?: continue
            if (enum.primaryConstructorParameters.any { it.hasValOrVar() && it.name == member } || member in storedEnumProperties(enum)) {
                qualified.putUserData(ENUM_PROPERTY_READ, enumName)
            }
        }
    }

    /**
     * A SECONDARY constructor is a FACTORY. For
     *
     *     class Pt(val x: Int, val y: Int) { constructor(v: Int) : this(v, v) { body } }
     *
     * `Pt(3)` is `Pt__ktox_new_Int(3)`: a top-level function that builds through the constructor the delegation names
     * (the primary, or another secondary's factory), runs the body as the MEMBER `__ktox_init_Int` (with the class's
     * own access to its members) and answers the instance. Every target renders one construction entry point, so a
     * secondary constructor was refused outright.
     *
     * The factory is named from the frontend's descriptor on both sides ([KtoxAnalysis.secondaryConstructorFactory],
     * [KtoxAnalysis.resolvedSecondaryConstructorFactory]), so a call in another file spells the same name whichever
     * file lowers first. The delegation's arguments and the body move by node, bindings with them. The class keeps its
     * primary constructor and loses the secondary ones. A class without an explicit primary constructor, or nested in
     * another declaration, stays refused ([checkNoSecondaryConstructors]).
     */
    private fun lowerSecondaryConstructors(file: KtFile) {
        // Call sites and delegations FIRST, across the whole file: which constructor each resolves to is the
        // frontend's answer about the pristine tree, and the rewrite below removes the declarations it points at.
        val delegationTargets = mutableMapOf<org.jetbrains.kotlin.psi.KtSecondaryConstructor, String>()
        for (cls in file.collectDescendantsOfType<KtClass>()) {
            for (ctor in cls.secondaryConstructors) {
                val delegation = ctor.getDelegationCall()
                if (delegation.isImplicit || !delegation.isCallToThis) continue
                KtoxAnalysis.resolvedSecondaryConstructorFactory(delegation)?.let { delegationTargets[ctor] = it }
            }
        }
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val factoryName = KtoxAnalysis.resolvedSecondaryConstructorFactory(call) ?: continue
            callee.node.treeParent.replaceChild(callee.node, factory.createExpression(factoryName).node)
        }
        for (cls in file.collectDescendantsOfType<KtClass>()) {
            if (!cls.isValid || cls.secondaryConstructors.isEmpty()) continue
            if (cls.parent !is KtFile || !cls.hasExplicitPrimaryConstructor()) continue
            // An enum's constructors run for its entries where it is declared ([lowerEnumConstruction]).
            if (cls.isEnum()) continue
            val name = cls.name ?: continue
            val classBody = cls.body ?: continue
            val typeParams = cls.typeParameterList?.text?.let { "$it " }.orEmpty()
            val typeArgs = cls.typeParameters.takeIf { it.isNotEmpty() }?.joinToString(", ", "<", ">") { it.name ?: "T" }.orEmpty()
            val lowered = mutableListOf<org.jetbrains.kotlin.psi.KtSecondaryConstructor>()
            // Every factory goes before the SAME anchor, so they keep the order they are taken in - and a factory
            // another delegates to comes first, since a C++ function is not callable before its declaration.
            val anchor = cls.nextSibling
            val factoryNames = cls.secondaryConstructors.associateWith { KtoxAnalysis.secondaryConstructorFactory(it) }
            val ordered = mutableListOf<org.jetbrains.kotlin.psi.KtSecondaryConstructor>()
            val pending = cls.secondaryConstructors.toMutableList()
            while (pending.isNotEmpty()) {
                val next =
                    pending.firstOrNull { ctor -> pending.none { other -> other !== ctor && delegationTargets[ctor] == factoryNames[other] } }
                        ?: pending.first()
                pending.remove(next)
                ordered.add(next)
            }
            for (ctor in ordered) {
                val factoryName = factoryNames[ctor] ?: continue
                val delegation = ctor.getDelegationCall()
                if (!delegation.isImplicit && !delegation.isCallToThis) continue
                val target = delegationTargets[ctor] ?: (name + typeArgs)
                val paramList = ctor.valueParameters.joinToString(", ") { it.text }
                val paramNames = ctor.valueParameters.joinToString(", ") { it.name ?: "_" }
                val initName = "__ktox_init" + factoryName.substringAfter("__ktox_new")
                val body = ctor.bodyExpression as? KtBlockExpression
                val placeholders =
                    delegation.valueArguments.mapIndexed { index, argument ->
                        (argument.getArgumentName()?.asName?.asString()?.let { "$it = " } ?: "") + "__ktox_a$index"
                    }
                val function =
                    factory.createFunction(
                        "fun $typeParams$factoryName($paramList): $name$typeArgs {\n" +
                            "    val __self = $target(${placeholders.joinToString(", ")})\n" +
                            (if (body != null) "    __self.$initName($paramNames)\n" else "") +
                            "    return __self\n}",
                    )
                val builtCall =
                    ((function.bodyExpression as KtBlockExpression).statements.first() as KtProperty).initializer as KtCallExpression
                val slots = builtCall.valueArguments.map { it.getArgumentExpression()!! }
                delegation.valueArguments.forEachIndexed { index, argument ->
                    val expression = argument.getArgumentExpression() ?: return@forEachIndexed
                    expression.node.treeParent.removeChild(expression.node)
                    slots[index].node.treeParent.replaceChild(slots[index].node, expression.node)
                }
                if (body != null) {
                    val member = factory.createFunction("fun $initName($paramList) {\n}")
                    val memberBody = member.bodyBlockExpression!!
                    body.node.treeParent.removeChild(body.node)
                    memberBody.node.treeParent.replaceChild(memberBody.node, body.node)
                    insertMoved(classBody, member, classBody.rBrace)
                    classBody.addBefore(factory.createNewLine(2), member)
                    registerSynthesized(cls.fqName?.asString(), member)
                }
                insertMoved(file, function, anchor)
                file.addBefore(factory.createNewLine(2), function)
                registerSynthesized(null, function)
                lowered.add(ctor)
            }
            for (ctor in lowered) ctor.delete()
        }
    }

    /**
     * A value class's MEMBER functions, getter properties and operators, as free functions over the underlying value.
     * A value class erases to its single underlying value in every target (its construction and its underlying read
     * are identity), so `d.show()` on a Meters that IS a double called a member the number does not have (nil in
     * lua, a TypeError in JS), and `a + b` on two of them added the numbers, or did not compile. Each member becomes
     * `V__name(__ktox_self: V, ...)` at the top level, its body moved by node: a bare read of the underlying property
     * goes through `__ktox_self`, a bare call of another member becomes the free call, `this` is `__ktox_self`.
     * Every use the frontend bound to such a member - `d.show()`, `m.km`, `a + b`, `a < b`, `-a` - becomes the free
     * call with the receiver first, in whichever file it sits. Two members under one name stay refused.
     */
    private fun lowerValueClassMembers(file: KtFile) {
        fun freeName(member: KtNamedDeclaration): String? {
            val owner = member.containingClassOrObject as? KtClass ?: return null
            if (!owner.isValueClass()) return null
            return "${owner.name}__${member.name}"
        }
        fun isLoweredMember(declaration: PsiElement?): Boolean =
            when (declaration) {
                is KtNamedFunction -> freeName(declaration) != null && declaration.receiverTypeReference == null
                is KtProperty -> freeName(declaration) != null && declaration.getter != null && !declaration.isLocal
                else -> false
            }
        fun rewriteCall(target: KtExpression, name: String, receiver: KtExpression, arguments: List<org.jetbrains.kotlin.psi.KtValueArgument>) {
            val placeholders =
                listOf("__ktox_r") +
                    arguments.mapIndexed { index, argument ->
                        (argument.getArgumentName()?.asName?.asString()?.let { "$it = " } ?: "") + "__ktox_a$index"
                    }
            val rewritten = factory.createExpression("$name(${placeholders.joinToString(", ")})") as KtCallExpression
            KtoxAnalysis.typeFqnOf(target)?.let { rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            val slots = rewritten.valueArguments.map { it.getArgumentExpression()!! }
            val receiverNode = receiver.node
            receiverNode.treeParent.removeChild(receiverNode)
            slots[0].node.treeParent.replaceChild(slots[0].node, receiverNode)
            arguments.forEachIndexed { index, argument ->
                val expression = argument.getArgumentExpression() ?: return@forEachIndexed
                expression.node.treeParent.removeChild(expression.node)
                slots[index + 1].node.treeParent.replaceChild(slots[index + 1].node, expression.node)
            }
            target.node.treeParent.replaceChild(target.node, rewritten.node)
        }

        // 1. Every USE the frontend bound to a value class's member, in this file: rewritten before the members move,
        //    while the frontend's bindings still name them.
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>().reversed()) {
            if (!qualified.isValid) continue
            when (val selector = qualified.selectorExpression) {
                is KtCallExpression -> {
                    val callee = selector.calleeExpression as? KtNameReferenceExpression ?: continue
                    val declaration = KtoxAnalysis.declarationOfReference(callee) as? KtNamedFunction ?: continue
                    if (!isLoweredMember(declaration)) continue
                    rewriteCall(qualified, freeName(declaration)!!, qualified.receiverExpression, selector.valueArguments)
                }
                is KtNameReferenceExpression -> {
                    val declaration = KtoxAnalysis.declarationOfReference(selector) as? KtProperty ?: continue
                    if (!isLoweredMember(declaration)) continue
                    rewriteCall(qualified, freeName(declaration)!!, qualified.receiverExpression, emptyList())
                }
                else -> continue
            }
        }
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>().reversed()) {
            if (!binary.isValid) continue
            val declaration = KtoxAnalysis.programOperatorDeclarationOf(binary) ?: continue
            if (!isLoweredMember(declaration)) continue
            val left = binary.left ?: continue
            val right = binary.right ?: continue
            val name = freeName(declaration)!!
            val type = KtoxAnalysis.typeFqnOf(binary) ?: "kotlin.Any"
            val op = binary.operationReference.text
            val text =
                when {
                    declaration.name == "compareTo" && op in setOf("<", ">", "<=", ">=") -> "($name(__ktox_l, __ktox_r) $op 0)"
                    declaration.name == "contains" && op == "!in" -> "!$name(__ktox_r, __ktox_l)"
                    declaration.name == "contains" && op == "in" -> "$name(__ktox_r, __ktox_l)"
                    else -> "$name(__ktox_l, __ktox_r)"
                }
            replaceWithMovedOperands(binary, text, left, right, type)
        }
        for (unary in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtPrefixExpression>().reversed()) {
            if (!unary.isValid) continue
            val declaration = KtoxAnalysis.programUnaryDeclarationOf(unary) ?: continue
            if (!isLoweredMember(declaration)) continue
            val base = unary.baseExpression ?: continue
            rewriteCall(unary, freeName(declaration)!!, base, emptyList())
        }

        // 2. The members of every value class THIS file declares move out as free functions.
        for (cls in file.collectDescendantsOfType<KtClass> { it.isValueClass() }) {
            if (!cls.isValid) continue
            val body = cls.body ?: continue
            val className = cls.name ?: continue
            val underlying = cls.primaryConstructor?.valueParameters?.singleOrNull { it.hasValOrVar() } ?: continue
            val members =
                body.declarations.filter { isLoweredMember(it) }.filterIsInstance<KtNamedDeclaration>()
            val names = members.mapNotNull { it.name }
            names.groupBy { it }.filter { it.value.size > 1 }.keys.firstOrNull()?.let {
                throw KtoxUnsupportedException(
                    "ktox: value class '$className' declares '$it' more than once (${file.name}) - its members become free " +
                        "functions over the underlying value, one per name. Give the overloads distinct names.",
                )
            }
            for (member in members) {
                val name = "${className}__${member.name}"
                val bodyBlock: KtBlockExpression?
                val bodyExpression: KtExpression?
                val params: String
                val declaredType: String?
                when (member) {
                    is KtNamedFunction -> {
                        bodyBlock = member.bodyBlockExpression
                        bodyExpression = if (bodyBlock == null) member.bodyExpression else null
                        params = member.valueParameters.joinToString("") { ", " + it.text }
                        declaredType = member.typeReference?.text
                    }
                    is KtProperty -> {
                        val getter = member.getter!!
                        bodyBlock = getter.bodyBlockExpression
                        bodyExpression = if (bodyBlock == null) getter.bodyExpression else null
                        params = ""
                        declaredType = member.typeReference?.text
                    }
                    else -> continue
                }
                val header = "fun $name(__ktox_self: $className$params)" + (declaredType?.let { ": $it" } ?: "")
                val function =
                    if (bodyBlock != null) {
                        factory.createFunction("$header {\n}")
                    } else {
                        factory.createFunction("$header = __ktox_body")
                    }
                // Inside the body: the underlying property and the class's other members through `__ktox_self`.
                val moved: KtExpression = bodyBlock ?: bodyExpression ?: continue
                for (reference in moved.collectDescendantsOfType<KtNameReferenceExpression>().reversed()) {
                    if (!reference.isValid) continue
                    if ((reference.parent as? KtQualifiedExpression)?.selectorExpression === reference) continue
                    val target = KtoxAnalysis.declarationOfReference(reference) ?: continue
                    when {
                        target === underlying -> qualifyMoved(reference, "__ktox_self")
                        (reference.parent as? KtCallExpression)?.calleeExpression === reference && isLoweredMember(target) -> {
                            val call = reference.parent as KtCallExpression
                            val self = factory.createExpression("__ktox_self")
                            self.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, cls.fqName?.asString())
                            // The receiver slot takes a fresh `__ktox_self`: attach it to the tree first, then move it.
                            call.node.treeParent.addChild(self.node, call.node)
                            rewriteCall(call, freeName(target as KtNamedDeclaration)!!, self, call.valueArguments)
                        }
                        isLoweredMember(target) && target is KtProperty -> {
                            val self = factory.createExpression("__ktox_self")
                            self.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, cls.fqName?.asString())
                            reference.node.treeParent.addChild(self.node, reference.node)
                            rewriteCall(reference, freeName(target as KtNamedDeclaration)!!, self, emptyList())
                        }
                    }
                }
                for (thisRef in moved.collectDescendantsOfType<KtThisExpression>().reversed()) {
                    if (!thisRef.isValid) continue
                    val self = factory.createExpression("__ktox_self")
                    self.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, cls.fqName?.asString())
                    thisRef.node.treeParent.replaceChild(thisRef.node, self.node)
                }
                if (bodyBlock != null) {
                    val built = function.bodyBlockExpression!!
                    bodyBlock.node.treeParent.removeChild(bodyBlock.node)
                    built.node.treeParent.replaceChild(built.node, bodyBlock.node)
                } else {
                    val slot = function.bodyExpression!!
                    bodyExpression!!.node.treeParent.removeChild(bodyExpression.node)
                    slot.node.treeParent.replaceChild(slot.node, bodyExpression.node)
                }
                insertMoved(file, function, cls)
                file.addBefore(factory.createNewLine(2), function)
                registerSynthesized(null, function)
                member.delete()
            }
        }
    }

    /**
     * An INNER class takes its outer instance as a constructor parameter. For
     *
     *     class Outer(val tag: String) { inner class Inner(val n: Int) { fun label() = tag + n } }
     *
     * `Inner` becomes `class Inner(val __ktox_outer: Outer, val n: Int)`: inside it a read or call that reaches
     * Outer's member through the implicit outer `this` is spelled `__ktox_outer.x`, and `this@Outer` is
     * `__ktox_outer`; `Inner(7)` inside Outer is `Inner(this, 7)` (`Inner(__ktox_outer, 7)` inside Inner itself), and
     * `outer.Inner(7)` outside it `Inner(outer, 7)`. Every target then emits a plain nested class. No target captures
     * an outer receiver, so an inner class was refused outright.
     *
     * Constructions are rewritten in every file, from the frontend's binding. An inner class of an inner class reaches
     * the outermost one through each outer in turn: `__ktox_outer.__ktox_outer.x` ([outerInstanceSteps]).
     */
    private fun lowerInnerClasses(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            val outerFqn = KtoxAnalysis.innerClassOuterFqn(call) ?: continue
            val list = call.valueArgumentList ?: continue
            val qualified = (call.parent as? org.jetbrains.kotlin.psi.KtDotQualifiedExpression)?.takeIf { it.selectorExpression === call }
            // By node, and PARSED rather than built by pattern: the PSI list helpers and the pattern builders reformat
            // through a code-style manager this environment has none of.
            val placeholder = (factory.createExpression("__ktox_f(__ktox_outer_arg)") as KtCallExpression).valueArguments.single()
            val first = list.arguments.firstOrNull()
            if (first == null) {
                list.node.addChild(placeholder.node, list.rightParenthesis!!.node)
            } else {
                list.node.addChild(placeholder.node, first.node)
                list.node.addChild(factory.createComma().node, first.node)
                list.node.addChild(factory.createWhiteSpace().node, first.node)
            }
            val slot = placeholder.getArgumentExpression()!!
            if (qualified != null) {
                // `outer.Inner(7)`: the receiver moves into the first argument, and the call takes the receiver's place.
                val receiverNode = qualified.receiverExpression.node
                qualified.node.removeChild(receiverNode)
                slot.node.treeParent.replaceChild(slot.node, receiverNode)
                val callNode = call.node
                qualified.node.removeChild(callNode)
                qualified.node.treeParent.replaceChild(qualified.node, callNode)
            } else {
                // `Inner(7)` from inside Outer: the outer instance is `this`; from inside the inner class itself, the
                // parameter that holds it.
                val enclosing = org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(call, KtClass::class.java)
                val steps = enclosing?.let { outerInstanceSteps(it, outerFqn) }.orEmpty()
                val outerRef = factory.createExpression(if (steps.isEmpty()) "this" else outerInstancePath(steps))
                outerRef.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, outerFqn)
                stampOuterInstancePath(outerRef, steps)
                slot.node.treeParent.replaceChild(slot.node, outerRef.node)
            }
        }
        for (cls in file.collectDescendantsOfType<KtClass> { it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.INNER_KEYWORD) }) {
            if (!cls.isValid) continue
            val outer = cls.containingClassOrObject as? KtClass ?: continue
            val outerName = outer.name ?: continue
            val outerFqn = outer.fqName?.asString() ?: outerName
            val outerType = outerName + outer.typeParameters.takeIf { it.isNotEmpty() }?.joinToString(", ", "<", ">") { it.name ?: "T" }.orEmpty()
            val body = cls.body
            if (body != null) {
                val calls =
                    body.collectDescendantsOfType<KtCallExpression> { (it.parent as? KtQualifiedExpression)?.selectorExpression !== it }
                val names =
                    body.collectDescendantsOfType<KtNameReferenceExpression> { ref ->
                        val parent = ref.parent
                        (parent as? KtQualifiedExpression)?.selectorExpression !== ref &&
                            (parent as? KtCallExpression)?.calleeExpression !== ref &&
                            parent !is org.jetbrains.kotlin.psi.KtValueArgumentName &&
                            parent !is org.jetbrains.kotlin.psi.KtUserType &&
                            parent !is org.jetbrains.kotlin.psi.KtCallableReferenceExpression &&
                            // The `this` of a `this` expression is no name of the program's.
                            parent !is org.jetbrains.kotlin.psi.KtInstanceExpressionWithLabel
                    }
                for (expression in calls + names) {
                    if (!expression.isValid) continue
                    // An inner class nested in this one spells its own path, one step longer.
                    if (org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(expression, KtClass::class.java) !== cls) continue
                    // An inner class's construction took its outer instance as an argument, above.
                    if (expression is KtCallExpression && KtoxAnalysis.innerClassOuterFqn(expression) != null) continue
                    val owner = KtoxAnalysis.implicitDispatchReceiverOf(expression)?.first as? KtClassOrObject ?: continue
                    if (owner === cls || !org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.isAncestor(owner, cls, true)) continue
                    val receiver = outerInstanceAt(expression, owner) ?: continue
                    qualifyMovedOn(expression, receiver)
                }
                for (thisExpression in body.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtThisExpression> { it.getLabelName() != null }) {
                    if (!thisExpression.isValid) continue
                    if (org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(thisExpression, KtClass::class.java) !== cls) continue
                    val label = thisExpression.getLabelName()
                    val labelled =
                        generateSequence(cls.containingClassOrObject) { it.containingClassOrObject }.firstOrNull { it.name == label } ?: continue
                    val replacement = outerInstanceAt(thisExpression, labelled) ?: continue
                    thisExpression.node.treeParent.replaceChild(thisExpression.node, replacement.node)
                }
            }
            val constructor =
                cls.primaryConstructor ?: run {
                    val created = factory.createClass("class __ktox_C()").primaryConstructor!!
                    val after = (cls.typeParameterList ?: cls.nameIdentifier)!!.node
                    cls.node.addChild(created.node, after.treeNext)
                    created
                }
            val parameters = constructor.valueParameterList!!
            val parameter = factory.createClass("class __ktox_C(val __ktox_outer: $outerType)").primaryConstructor!!.valueParameters.single()
            val firstParameter = parameters.parameters.firstOrNull()
            if (firstParameter == null) {
                parameters.node.addChild(parameter.node, parameters.rightParenthesis!!.node)
            } else {
                parameters.node.addChild(parameter.node, firstParameter.node)
                parameters.node.addChild(factory.createComma().node, firstParameter.node)
                parameters.node.addChild(factory.createWhiteSpace().node, firstParameter.node)
            }
            cls.removeModifier(org.jetbrains.kotlin.lexer.KtTokens.INNER_KEYWORD)
            cls.putUserData(INNER_CLASS_OUTER, outerName)
        }
    }

    /**
     * The classes code in [from] goes through to reach the instance of the class [outerFqn] names, nearest first, each
     * by its FQN: none in that class itself, its outer for an inner class of it, the outer and the outer's outer two
     * levels in. Null when [from] is not in that class through inner classes alone.
     */
    private fun outerInstanceSteps(
        from: KtClass,
        outerFqn: String,
    ): List<String>? {
        val steps = mutableListOf<String>()
        var current: KtClassOrObject = from
        while (current.fqName?.asString() != outerFqn) {
            val inner =
                current is KtClass &&
                    (current.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.INNER_KEYWORD) || current.getUserData(INNER_CLASS_OUTER) != null)
            if (!inner) return null
            current = current.containingClassOrObject ?: return null
            steps += current.fqName?.asString() ?: return null
        }
        return steps
    }

    /** The read of the outer instance [steps] away: one `__ktox_outer` for each. */
    private fun outerInstancePath(steps: List<String>): String = steps.joinToString(".") { "__ktox_outer" }

    /**
     * How code at [at] spells the instance of [target], a class or object it is written in: `this` in a member of
     * [target] itself, and one `__ktox_outer` for each inner class between them ([outerInstanceSteps]). Inside an object
     * expression's members, where `this` is the object's own, it starts from the nearest named declaration's
     * `this@Name`, which carries that declaration ([THIS_TARGET]) and which every object expression between captures
     * where it is created ([CAPTURED_OUTER_THIS]). Null where [target]'s instance is not reached this way.
     */
    private fun outerInstanceAt(
        at: PsiElement,
        target: KtClassOrObject,
    ): KtExpression? {
        val targetFqn = target.fqName?.asString() ?: return null
        val literals = mutableListOf<org.jetbrains.kotlin.psi.KtObjectLiteralExpression>()
        var scope = org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(at, KtClassOrObject::class.java)
        while (scope is KtObjectDeclaration && scope.isObjectLiteral() && scope !== target) {
            literals += scope.parent as? org.jetbrains.kotlin.psi.KtObjectLiteralExpression ?: return null
            scope = org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(scope, KtClassOrObject::class.java)
        }
        if (scope == null) return null
        val steps = if (scope === target) emptyList() else (scope as? KtClass)?.let { outerInstanceSteps(it, targetFqn) } ?: return null
        val scopeFqn = scope.fqName?.asString() ?: return null
        val base =
            when {
                literals.isNotEmpty() -> "this@${scope.name ?: return null}"
                steps.isEmpty() -> "this"
                else -> null
            }
        val expression = factory.createExpression(listOfNotNull(base, outerInstancePath(steps).takeIf { it.isNotEmpty() }).joinToString("."))
        if (base == null) {
            stampOuterInstancePath(expression, steps)
            return expression
        }
        var node: KtExpression = expression
        for (type in steps.asReversed()) {
            node.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, type)
            node = (node as KtDotQualifiedExpression).receiverExpression
        }
        node.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, scopeFqn)
        if (literals.isNotEmpty()) {
            (node as KtThisExpression).putUserData(THIS_TARGET, scope)
            for (literal in literals) {
                val captured = literal.getUserData(CAPTURED_OUTER_THIS).orEmpty()
                if (captured.none { it === scope }) literal.putUserData(CAPTURED_OUTER_THIS, captured + scope)
            }
        }
        return expression
    }

    /**
     * A bare read or write of an enclosing class's member inside an object expression's member goes through the outer
     * instance, as a bare call there does ([qualifyBareOuterMemberCall]): `count` in `object : Ticker { … }` written in
     * `Holder` is `this@Holder.count` ([outerInstanceAt]). Inside the member the language's `self`/`this` is the
     * object's own, so the bare name was a global: read as nil, and written over whatever global shared the name.
     * An object expression written in an inner class reaches further out the same way, calls included.
     */
    /** Stamps every object expression a property initializer of which reads the object itself ([OBJECT_LITERAL_BUILT_IN_ORDER]). */
    private fun stampObjectLiteralsBuiltInOrder(file: KtFile) {
        for (literal in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtObjectLiteralExpression>()) {
            val declaration = literal.objectDeclaration

            fun inThisObject(element: PsiElement): Boolean =
                org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(element, KtClassOrObject::class.java) === declaration

            val readsItself =
                declaration.body?.properties.orEmpty().any { property ->
                    val initializer = property.initializer ?: return@any false
                    (listOf(initializer) + initializer.collectDescendantsOfType<KtExpression>()).any { expression ->
                        when (expression) {
                            is KtThisExpression -> expression.getLabelName() == null && inThisObject(expression)
                            is KtNameReferenceExpression, is KtCallExpression ->
                                inThisObject(expression) && KtoxAnalysis.implicitDispatchReceiverOf(expression)?.first === declaration
                            else -> false
                        }
                    }
                }
            if (readsItself) literal.putUserData(OBJECT_LITERAL_BUILT_IN_ORDER, true)
        }
    }

    private fun lowerObjectExpressionOuterReads(file: KtFile) {
        for (literal in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtObjectLiteralExpression>()) {
            val declaration = literal.objectDeclaration
            val expressions =
                declaration.collectDescendantsOfType<KtExpression> { expression ->
                    when (expression) {
                        is KtCallExpression -> (expression.parent as? KtQualifiedExpression)?.selectorExpression !== expression
                        is KtNameReferenceExpression -> {
                            val parent = expression.parent
                            (parent as? KtQualifiedExpression)?.selectorExpression !== expression &&
                                (parent as? KtCallExpression)?.calleeExpression !== expression &&
                                parent !is org.jetbrains.kotlin.psi.KtValueArgumentName &&
                                parent !is org.jetbrains.kotlin.psi.KtUserType &&
                                parent !is org.jetbrains.kotlin.psi.KtCallableReferenceExpression &&
                                // The `this` of a `this` expression is no name of the program's.
                                parent !is org.jetbrains.kotlin.psi.KtInstanceExpressionWithLabel
                        }
                        else -> false
                    }
                }
            for (expression in expressions) {
                if (!expression.isValid) continue
                if (org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(expression, KtClassOrObject::class.java) !== declaration) continue
                val owner = KtoxAnalysis.implicitDispatchReceiverOf(expression)?.first as? KtClassOrObject ?: continue
                if (owner === declaration || !org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.isAncestor(owner, literal, true)) continue
                if (expression is KtCallExpression) {
                    // The call lowering spells a bare call on the nearest named class itself; one further out, through
                    // inner classes, is spelled here.
                    if (KtoxAnalysis.innerClassOuterFqn(expression) != null) continue
                    val nearest =
                        generateSequence<KtClassOrObject>(declaration) {
                            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(it, KtClassOrObject::class.java)
                        }.firstOrNull { !(it is KtObjectDeclaration && it.isObjectLiteral()) }
                    if (nearest === owner) continue
                }
                val receiver = outerInstanceAt(expression, owner) ?: continue
                qualifyMovedOn(expression, receiver)
            }
            // And a `this@Outer` the member writes itself: the same instance, reached the same way.
            for (labelled in declaration.collectDescendantsOfType<KtThisExpression> { it.getLabelName() != null }) {
                if (!labelled.isValid) continue
                if (org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(labelled, KtClassOrObject::class.java) !== declaration) continue
                val label = labelled.getLabelName()
                val target =
                    generateSequence<KtClassOrObject>(declaration) {
                        org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(it, KtClassOrObject::class.java)
                    }.drop(1).firstOrNull { it.name == label } ?: continue
                val replacement = outerInstanceAt(labelled, target) ?: continue
                labelled.node.treeParent.replaceChild(labelled.node, replacement.node)
            }
        }
    }

    /** Gives each step of [path], a read [outerInstancePath] spelled, the type it answers. */
    private fun stampOuterInstancePath(
        path: KtExpression,
        steps: List<String>,
    ) {
        var node: KtExpression? = path
        for (type in steps.asReversed()) {
            node?.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, type)
            node = (node as? KtDotQualifiedExpression)?.receiverExpression
        }
    }

    /**
     * `object : Comparator<T> { override fun compare(a: T, b: T): Int = … }` is the comparator VALUE
     * `Comparator<T> { a, b -> … }` is: every target renders that one shape (a runtime comparator carrying thenBy and
     * reversed), where an object with a `compare` method is a table lua's sortedWith cannot call and an object literal
     * with a function member C++ refuses. The lambda takes the body by node - an expression body, or a block whose
     * only `return` is its last statement - and carries the conversion ([SAM_CONVERSION]).
     */
    private fun lowerComparatorObjects(file: KtFile) {
        for (literal in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtObjectLiteralExpression>()) {
            if (!literal.isValid) continue
            val declaration = literal.objectDeclaration
            val supertype =
                declaration.superTypeListEntries.singleOrNull()?.typeReference?.text?.substringBefore('<')?.substringAfterLast('.')?.trim()
            if (supertype != "Comparator") continue
            val compare = declaration.body?.declarations?.singleOrNull() as? KtNamedFunction ?: continue
            if (compare.name != "compare" || compare.valueParameters.size != 2 || compare.typeParameters.isNotEmpty()) continue
            val names = compare.valueParameters.mapNotNull { it.name }
            if (names.size != 2) continue
            val body = compare.bodyExpression ?: continue
            val statements: List<KtExpression>
            val result: KtExpression
            if (body is org.jetbrains.kotlin.psi.KtBlockExpression) {
                val last = body.statements.lastOrNull() as? org.jetbrains.kotlin.psi.KtReturnExpression ?: continue
                if (body.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtReturnExpression>().size != 1) continue
                result = last.returnedExpression ?: continue
                statements = body.statements.dropLast(1)
            } else {
                result = body
                statements = emptyList()
            }
            val lambda = factory.createExpression("{ ${names[0]}, ${names[1]} -> __ktox_result }") as org.jetbrains.kotlin.psi.KtLambdaExpression
            val block = lambda.bodyExpression ?: continue
            val slot = block.statements.single()
            for (statement in statements) {
                val node = statement.node
                node.treeParent.removeChild(node)
                block.node.addChild(node, slot.node)
                block.node.addChild(factory.createNewLine().node, slot.node)
            }
            val resultNode = result.node
            resultNode.treeParent.removeChild(resultNode)
            slot.node.treeParent.replaceChild(slot.node, resultNode)
            lambda.putUserData(SAM_CONVERSION, KtoxAnalysis.COMPARATOR_CONVERSION)
            lambda.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.Comparator")
            literal.node.treeParent.replaceChild(literal.node, lambda.node)
        }
    }

    /**
     * Stamps `v in a..b` / `v !in a..b` whose bounds are not numbers or Chars ([COMPARABLE_RANGE_CHECK]): a Comparable
     * class or a String, which Kotlin's ClosedRange holds and a target's numeric range does not.
     */
    private fun stampComparableRangeChecks(file: KtFile) {
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid) continue
            val op = binary.operationToken
            if (op != org.jetbrains.kotlin.lexer.KtTokens.IN_KEYWORD && op != org.jetbrains.kotlin.lexer.KtTokens.NOT_IN) continue
            val range = binary.right as? KtBinaryExpression ?: continue
            if (range.operationToken != org.jetbrains.kotlin.lexer.KtTokens.RANGE) continue
            val low = range.left ?: continue
            val elementType = KtoxAnalysis.typeFqnOf(low)?.removeSuffix("?")?.substringBefore('<') ?: continue
            if (elementType in KotlinMetadata.NUMERIC_TYPE_FQNS || elementType == "kotlin.Char") continue
            binary.putUserData(COMPARABLE_RANGE_CHECK, true)
        }
    }

    /**
     * Stamps a bare `maxOf(a, b, …)` / `minOf` the frontend bound to kotlin.comparisons' whose values are not numbers
     * or Chars ([COMPARABLE_MINMAX]): a Comparable class or a String, ordered by compareTo where a target's math max
     * takes numbers.
     */
    private fun stampComparableMinMax(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            if ((call.parent as? KtQualifiedExpression)?.selectorExpression == call) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val name = callee.getReferencedName()
            if (name != "maxOf" && name != "minOf") continue
            if (call.lambdaArguments.isNotEmpty()) continue
            if (KtoxAnalysis.resolvedCallableFqn(callee) != "kotlin.comparisons.$name") continue
            // `maxOf(a, b, comparator)`: the comparer decides, whatever the values are, and is stamped as one
            // ([COMPARATOR_ARGUMENT]); read as a third VALUE it was compared with the other two (lua threw, JS
            // answered by the accident of a function comparing below a string).
            val comparator = KtoxAnalysis.argumentBoundTo(call, "comparator")
            if (comparator != null) {
                comparator.putUserData(COMPARATOR_ARGUMENT, true)
                call.putUserData(COMPARABLE_MINMAX, name)
                continue
            }
            val first = call.valueArguments.firstOrNull()?.getArgumentExpression() ?: continue
            val type = KtoxAnalysis.typeFqnOf(first)?.removeSuffix("?")?.substringBefore('<') ?: continue
            if (type in KotlinMetadata.NUMERIC_TYPE_FQNS || type == "kotlin.Char") continue
            call.putUserData(COMPARABLE_MINMAX, name)
        }
    }

    /**
     * Stamps each construction of a standard library exception ([STDLIB_EXCEPTION_ARGUMENTS]) with its message and cause
     * arguments, told apart by the parameter types the frontend resolved (`(String)`, `(String, Throwable)`,
     * `(Throwable)`); without analysis, the first argument is the message, as the emitters read it before.
     */
    private fun stampStdlibExceptionConstructions(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() !in KotlinMetadata.EXCEPTION_SUPERTYPES) continue
            if ((call.parent as? KtQualifiedExpression)?.selectorExpression === call) continue
            if (resolution.resolveSymbols(callee.getReferencedName()).any { it is KtClass }) continue
            val arguments = call.valueArguments.map { it.getArgumentExpression() }
            val types = KtoxAnalysis.parameterTypeFqns(call)
            var message: KtExpression? = null
            var cause: KtExpression? = null
            arguments.forEachIndexed { i, argument ->
                when (types.getOrNull(i)?.removeSuffix("?")) {
                    "kotlin.Throwable", "java.lang.Throwable" -> cause = argument
                    "kotlin.String", "java.lang.String" -> message = argument
                    else -> if (i == 0 && types.isEmpty()) message = argument
                }
            }
            call.putUserData(STDLIB_EXCEPTION_ARGUMENTS, ExceptionArguments(message, cause))
        }
        // The checks against one ([STDLIB_EXCEPTION_CHECK]): the same names, which no class of the program's shadows.
        fun stdlibException(type: org.jetbrains.kotlin.psi.KtTypeReference?): String? {
            val name = type?.text?.removeSuffix("?")?.substringAfterLast('.') ?: return null
            if (name !in KotlinMetadata.EXCEPTION_SUPERTYPES) return null
            return name.takeIf { resolution.resolveSymbols(name).none { it is KtClass } }
        }
        for (check in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtIsExpression>()) {
            stdlibException(check.typeReference)?.let { check.putUserData(STDLIB_EXCEPTION_CHECK, it) }
        }
        for (condition in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtWhenConditionIsPattern>()) {
            stdlibException(condition.typeReference)?.let { condition.putUserData(STDLIB_EXCEPTION_CHECK, it) }
        }
    }

    /** Stamps each call on a Kotlin Grouping ([GROUPING_MEMBER]). */
    private fun stampGroupingMembers(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            if (KtoxAnalysis.typeFqnOf(qualified.receiverExpression)?.removeSuffix("?") != "kotlin.collections.Grouping") continue
            call.putUserData(GROUPING_MEMBER, KtoxAnalysis.expressionTypeText(qualified).orEmpty())
        }
    }

    /** Stamps each `is` against a program value class with its underlying runtime kind ([VALUE_CLASS_KIND]). */
    private fun stampValueClassChecks(file: KtFile) {
        fun kindFor(typeText: String?): String? {
            val simple = typeText?.substringBefore('<')?.trimEnd('?')?.trim()?.substringAfterLast('.') ?: return null
            val cls = resolution.resolveSymbols(simple).filterIsInstance<KtClass>().firstOrNull() ?: return null
            if (!cls.isValueClass()) return null
            return valueClassRuntimeKind(cls)
        }
        for (check in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtIsExpression>()) {
            kindFor(check.typeReference?.text)?.let { check.putUserData(VALUE_CLASS_KIND, it) }
        }
        for (condition in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtWhenConditionIsPattern>()) {
            kindFor(condition.typeReference?.text)?.let { condition.putUserData(VALUE_CLASS_KIND, it) }
        }
    }

    /**
     * Stamps each check against an enum ([ENUM_TYPE_CHECK]) and each check against an interface enums implement
     * ([ENUM_IMPLEMENTORS]). The frontend's own type answers which a type reference is; a name does not.
     */
    private fun stampEnumTypeChecks(file: KtFile) {
        val implementing = resolution.enumsWithSupertypes
        fun stamp(
            check: org.jetbrains.kotlin.com.intellij.psi.PsiElement,
            type: org.jetbrains.kotlin.psi.KtTypeReference?,
        ) {
            type ?: return
            val enumName = KtoxAnalysis.emittedEnumOfTypeReference(type)
            if (enumName != null) {
                check.putUserData(ENUM_TYPE_CHECK, enumName)
                return
            }
            val enums = KtoxAnalysis.enumsBeneathTypeReference(type, implementing).mapNotNull { it.nativeName() ?: it.name }
            if (enums.isNotEmpty()) check.putUserData(ENUM_IMPLEMENTORS, enums)
        }
        for (check in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtIsExpression>()) stamp(check, check.typeReference)
        for (condition in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtWhenConditionIsPattern>()) {
            stamp(condition, condition.typeReference)
        }
        for (cast in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS>()) {
            if (cast.operationReference.text == "as?") stamp(cast, cast.right)
        }
    }

    /**
     * Stamps what is read and what is changed through a collection interface that does not say whether the value is a
     * list or a set ([EITHER_COLLECTION_VALUE], [EITHER_COLLECTION_TARGET]): the receiver of a member of `Collection`
     * or `MutableCollection`, written where it was implicit, and everything the standard library is handed to read as
     * one. `x in items` is the member `contains`.
     *
     * No target asked: each read the value as the list its type did not say it was, so a set handed to a
     * `MutableCollection<T>` parameter took every `add` in lua, and had no `push`, `includes` or `length` in JS.
     */
    private fun stampEitherCollections(file: KtFile) {
        val selectors =
            file.collectDescendantsOfType<KtExpression> {
                (it is KtCallExpression) ||
                    (it is KtNameReferenceExpression && it.getReferencedName() == "size" && it.parent !is KtCallExpression) ||
                    (it is org.jetbrains.kotlin.psi.KtOperationReferenceExpression && it.parent is KtBinaryExpression)
            }
        for (selector in selectors) {
            if (!selector.isValid) continue
            for (read in KtoxAnalysis.eitherCollectionsReadBy(selector)) read.putUserData(EITHER_COLLECTION_VALUE, true)
            if (selector is org.jetbrains.kotlin.psi.KtOperationReferenceExpression) {
                // `x in items` is the member `contains` of what stands on the right.
                val tested = (selector.parent as KtBinaryExpression).right ?: continue
                if (KtoxAnalysis.eitherCollectionMemberOf(selector) == "contains") tested.putUserData(EITHER_COLLECTION_VALUE, true)
                // A set a list's `+` or `-` takes as its elements is walked as the list of them.
                if (KtoxAnalysis.takesSetAsElements(selector.parent as KtBinaryExpression)) tested.putUserData(EITHER_COLLECTION_VALUE, true)
                KtoxAnalysis.collectionOperatorOperand(selector.parent as KtBinaryExpression)?.let {
                    selector.parent.putUserData(OPERATOR_OPERAND, it)
                    val binary = selector.parent as KtBinaryExpression
                    binary.left?.let { left -> KtoxAnalysis.widenedOperatorType(binary, left) }
                        ?.let { widened -> binary.putUserData(OPERATOR_RESULT_TYPE, widened) }
                    KtoxAnalysis.extensionReceiverName(selector)?.let { on -> selector.parent.putUserData(OPERATOR_RECEIVER, on) }
                    if (it == "element" && KtoxAnalysis.mayBeACollection(tested)) selector.parent.putUserData(OPERAND_MAY_BE_COLLECTION, true)
                }
                continue
            }
            KtoxAnalysis.eitherCollectionChangedBy(selector)?.putUserData(EITHER_COLLECTION_TARGET, true)
            KtoxAnalysis.eitherCollectionWalkedBy(selector)?.putUserData(EITHER_COLLECTION_WALKED, true)
            // A receiver that was implicit is the `this` written for it ([writeImplicitContainerReceivers]).
            (selector.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression === selector }?.receiverExpression?.let { written ->
                when (KtoxAnalysis.eitherImplicitReceiverOf(selector)) {
                    "read" -> written.putUserData(EITHER_COLLECTION_VALUE, true)
                    "walked" -> written.putUserData(EITHER_COLLECTION_WALKED, true)
                    "changed" -> written.putUserData(EITHER_COLLECTION_TARGET, true)
                }
            }
            val name = (selector as? KtCallExpression)?.let { (it.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() } ?: "size"
            if (name !in COLLECTION_MEMBERS) continue
            val member = KtoxAnalysis.eitherCollectionMemberOf(selector) ?: continue
            val qualified = (selector.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression === selector }
            val receiver =
                qualified?.receiverExpression
                    ?: run {
                        val (owner, innermost) = KtoxAnalysis.implicitDispatchReceiverOf(selector) ?: return@run null
                        val written =
                            when {
                                innermost -> "this"
                                owner is KtNamedDeclaration && owner.name != null -> "this@${owner.name}"
                                else -> return@run null
                            }
                        val type = KtoxAnalysis.implicitReceiverTypeFqnOf(selector)
                        qualifyMoved(selector, written).receiverExpression.also { receiver ->
                            type?.let { receiver.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
                        }
                    }
                    ?: continue
            // A MutableCollection's `iterator()` answers what removes from it; a Collection's only reads.
            val changes = member in COLLECTION_MUTATORS || (member == "iterator" && KtoxAnalysis.isMutableCollection(receiver))
            receiver.putUserData(if (changes) EITHER_COLLECTION_TARGET else EITHER_COLLECTION_VALUE, true)
        }
    }

    /**
     * A nullable receiver Kotlin knows is there (`fun String?.f() = if (this != null) length else 0`) is the value, not
     * the nullable holding it, as a nullable name is after its null check ([SMART_CAST_DROPS_NULL]). The implicit one a
     * bare call or read takes is written, `length` becoming `this.length` (the call moves, its bindings with it), and
     * stamped with the type it is narrowed to; a `this` the program wrote is stamped with the other smart casts
     * ([stampSmartCasts]). A dynamic target reads the same value either way; C++ holds a nullable in an optional and
     * takes the value out of it.
     */
    private fun writeNullDroppingReceivers(file: KtFile) {
        val callees =
            file.collectDescendantsOfType<KtNameReferenceExpression> { name ->
                val owner = (name.parent as? KtCallExpression)?.takeIf { it.calleeExpression === name } ?: name
                (owner.parent as? KtQualifiedExpression)?.selectorExpression !== owner &&
                    owner.parent !is org.jetbrains.kotlin.psi.KtInstanceExpressionWithLabel
            }
        for (callee in callees) {
            if (!callee.isValid) continue
            val (owner, innermost, narrowed) = KtoxAnalysis.nullDroppingImplicitReceiverOf(callee) ?: continue
            val receiver =
                when {
                    innermost -> "this"
                    owner is KtNamedDeclaration && owner.name != null -> "this@${owner.name}"
                    else -> continue
                }
            val expression = (callee.parent as? KtCallExpression)?.takeIf { it.calleeExpression === callee } ?: callee
            qualifyMoved(expression, receiver).receiverExpression.also { written ->
                written.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, narrowed)
                written.putUserData(SMART_CAST_DROPS_NULL, true)
            }
        }
    }

    /**
     * A CharSequence that is not a String - a StringBuilder, a program's own CharSequence, a value typed CharSequence that
     * holds either - is an object of its own in a target, not the string its string functions take: `cs[0]` on a held
     * builder threw in lua (`ktox_charAt` got a table) and `cs.trim()` in JS (a builder has no `trim`). Where the
     * standard library reads its characters ([KtoxAnalysis.charSequenceTextReadsOf]: the receiver of a function or
     * property CharSequence declares, an argument it takes as a CharSequence) the read takes `toString()` of it at that
     * moment, which Kotlin's CharSequence contract says is those characters, and which a builder answers with what it
     * holds then. An implicit receiver is written first (`isEmpty()` in `buildString { }` becomes
     * `this.toString().isEmpty()`). A StringBuilder's own members stay its own - its length, an index read, which is
     * its `get` (`sb[0]` read a raw index, nil in lua and undefined in JS), and an index write, which is its `set`
     * (`sb[1] = 'O'` wrote a table field or a property and left the text as it was) - and a String is a string already.
     */
    private fun readCharSequencesAsText(file: KtFile) {
        val sites =
            file.collectDescendantsOfType<KtExpression> { site ->
                site is KtCallExpression || site is org.jetbrains.kotlin.psi.KtArrayAccessExpression ||
                    site is org.jetbrains.kotlin.psi.KtForExpression ||
                    (site is KtBinaryExpression && site.operationToken in CONTAINS_TOKENS) ||
                    (site is KtNameReferenceExpression && (site.parent as? KtCallExpression)?.calleeExpression !== site)
            }
        // Every answer first, from the tree the frontend analyzed; the operands move, so each stays the node it named.
        val reads = sites.mapNotNull { site -> KtoxAnalysis.charSequenceTextReadsOf(site)?.let { site to it } }
        // A builder's index reads and plain writes; a compound assignment or a step keeps its own route.
        val builderIndexes =
            sites.filterIsInstance<org.jetbrains.kotlin.psi.KtArrayAccessExpression>().filter { access ->
                val parent = access.parent
                val compound =
                    parent is KtBinaryExpression && parent.left === access &&
                        parent.operationToken in org.jetbrains.kotlin.lexer.KtTokens.AUGMENTED_ASSIGNMENTS
                val stepped =
                    parent is org.jetbrains.kotlin.psi.KtUnaryExpression &&
                        (parent.operationToken == org.jetbrains.kotlin.lexer.KtTokens.PLUSPLUS ||
                            parent.operationToken == org.jetbrains.kotlin.lexer.KtTokens.MINUSMINUS)
                !compound && !stepped && KtoxAnalysis.isStringBuilderIndex(access)
            }
        for ((site, read) in reads) {
            read.arguments.forEach { readAsText(it) }
            read.receiver?.let { readAsText(it) }
            val owner = read.implicitOwner ?: continue
            val receiver =
                when {
                    read.innermost -> "this"
                    owner is KtNamedDeclaration && owner.name != null -> "this@${owner.name}"
                    else -> continue
                }
            val bare = site.takeIf { it.isValid } ?: continue
            readAsText(qualifyMoved(bare, receiver).receiverExpression)
        }
        for (access in builderIndexes) {
            if (!access.isValid) continue
            val builder = access.arrayExpression ?: continue
            val index = access.indexExpressions.singleOrNull() ?: continue
            val assignment =
                (access.parent as? KtBinaryExpression)
                    ?.takeIf { it.left === access && it.operationToken == org.jetbrains.kotlin.lexer.KtTokens.EQ }
            val value = assignment?.right
            if (assignment != null && value == null) continue
            val replaced: KtExpression = assignment ?: access
            val written =
                factory.createExpression(
                    if (value != null) "__ktox_builder.set(__ktox_index, __ktox_value)" else "__ktox_builder.get(__ktox_index)",
                ) as KtDotQualifiedExpression
            written.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, if (value != null) "kotlin.Unit" else "kotlin.Char")
            replaced.node.treeParent.replaceChild(replaced.node, written.node)
            val slots = (written.selectorExpression as KtCallExpression).valueArguments.map { it.getArgumentExpression()!! }
            for ((slot, moved) in slots.zip(listOfNotNull(index, value))) {
                moved.node.treeParent.removeChild(moved.node)
                slot.node.treeParent.replaceChild(slot.node, moved.node)
            }
            builder.node.treeParent.removeChild(builder.node)
            written.receiverExpression.node.treeParent.replaceChild(written.receiverExpression.node, builder.node)
        }
    }

    private val CONTAINS_TOKENS = setOf(org.jetbrains.kotlin.lexer.KtTokens.IN_KEYWORD, org.jetbrains.kotlin.lexer.KtTokens.NOT_IN)

    /** Replaces [operand] with `operand.toString()` (`?.` where it may be null), the operand moved in. */
    private fun readAsText(operand: KtExpression) {
        if (!operand.isValid) return
        val parent = operand.parent
        val nullable =
            (parent is KtSafeQualifiedExpression && parent.receiverExpression === operand) ||
                KtoxAnalysis.typeFqnOf(operand)?.endsWith("?") == true
        val plain =
            operand is KtNameReferenceExpression || operand is KtThisExpression || operand is KtQualifiedExpression ||
                operand is KtCallExpression || operand is org.jetbrains.kotlin.psi.KtParenthesizedExpression ||
                operand is org.jetbrains.kotlin.psi.KtArrayAccessExpression
        val slot = if (plain) "__ktox_text" else "(__ktox_text)"
        val written = factory.createExpression(if (nullable) "$slot?.toString()" else "$slot.toString()") as KtQualifiedExpression
        written.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, if (nullable) "kotlin.String?" else "kotlin.String")
        val type = KtoxAnalysis.typeFqnOf(operand)
        val node = operand.node
        node.treeParent.replaceChild(node, written.node)
        val receiver = written.receiverExpression
        val placeholder = (receiver as? org.jetbrains.kotlin.psi.KtParenthesizedExpression)?.expression ?: receiver
        if (receiver is org.jetbrains.kotlin.psi.KtParenthesizedExpression && type != null) {
            receiver.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, type)
        }
        placeholder.node.treeParent.replaceChild(placeholder.node, node)
    }

    /**
     * Writes the `this` a bare call or read of the standard library's takes implicitly, where it is a container that
     * is no list ([KtoxAnalysis.implicitContainerReceiverTypeOf]): `map { }` in `fun Set<Int>.doubled()` is
     * `this.map { }`. The call moves, so the frontend's bindings stay on it, and the `this` written carries the type
     * the frontend gave the receiver.
     */
    private fun writeImplicitContainerReceivers(file: KtFile) {
        val bare =
            file.collectDescendantsOfType<KtExpression> { expression ->
                val selected = (expression.parent as? KtQualifiedExpression)?.selectorExpression === expression
                when (expression) {
                    is KtCallExpression -> !selected
                    is KtNameReferenceExpression ->
                        !selected && (expression.parent as? KtCallExpression)?.calleeExpression !== expression &&
                            expression.parent !is org.jetbrains.kotlin.psi.KtInstanceExpressionWithLabel
                    else -> false
                }
            }
        for (expression in bare) {
            if (!expression.isValid) continue
            val type = KtoxAnalysis.implicitContainerReceiverTypeOf(expression) ?: continue
            qualifyMoved(expression, "this").receiverExpression.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, type)
        }
    }

    /**
     * Writes the `entries` a `for` over a map walks: `for (e in m)` is `for (e in m.entries)`. Kotlin's
     * `Map.iterator()` is its entries' iterator, and a target's own walk of its map is not one - JS hands the loop a
     * `[key, value]` array, on which `e.key` is undefined. A destructuring loop takes the two components a target's walk
     * already gives it, and is left as written.
     */
    private fun loopMapsByTheirEntries(file: KtFile) {
        for (loop in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtForExpression>()) {
            if (loop.destructuringDeclaration != null) continue
            val range = loop.loopRange ?: continue
            if (!KtoxAnalysis.isMapTyped(range)) continue
            val plain =
                range is KtNameReferenceExpression || range is KtThisExpression || range is KtQualifiedExpression ||
                    range is KtCallExpression || range is org.jetbrains.kotlin.psi.KtParenthesizedExpression
            val walked =
                factory.createExpression(if (plain) "__ktox_map.entries" else "(__ktox_map).entries") as KtDotQualifiedExpression
            walked.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.collections.Set")
            val type = KtoxAnalysis.typeFqnOf(range)
            val node = range.node
            node.treeParent.replaceChild(node, walked.node)
            val receiver = walked.receiverExpression
            val slot = (receiver as? org.jetbrains.kotlin.psi.KtParenthesizedExpression)?.expression ?: receiver
            if (receiver is org.jetbrains.kotlin.psi.KtParenthesizedExpression && type != null) receiver.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, type)
            slot.node.treeParent.replaceChild(slot.node, node)
        }
    }

    /**
     * Stamps every value a call, an operator or a standard read ANSWERS as a set ([SET_ANSWERED]): the outermost node
     * of each (`xs.toSet()` whole, not its call). A read of the program's own property is what was stored there, and
     * a call of a function the program wrote answers what its body made: both were marked where they were made. A
     * function with no body here (an `external` one, an interface's) answers what something else made, and is stamped.
     */
    private fun stampSetsAnswered(file: KtFile) {
        val answered =
            file.collectDescendantsOfType<KtExpression> {
                it is KtCallExpression || it is KtBinaryExpression || (it is KtNameReferenceExpression && it.parent is KtQualifiedExpression)
            }
        for (expression in answered) {
            if (!expression.isValid) continue
            if (expression is KtBinaryExpression) {
                val token = expression.operationToken
                if (token != org.jetbrains.kotlin.lexer.KtTokens.PLUS && token != org.jetbrains.kotlin.lexer.KtTokens.MINUS &&
                    token != org.jetbrains.kotlin.lexer.KtTokens.IDENTIFIER
                ) {
                    continue
                }
            }
            val qualified = (expression.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression === expression }
            if (expression is KtNameReferenceExpression) {
                if (qualified == null) continue
                if (KtoxAnalysis.resolvedCallableFqn(expression)?.startsWith("kotlin.") != true) continue
            }
            if (expression is KtCallExpression) {
                val written = (expression.calleeExpression as? KtNameReferenceExpression)?.let { KtoxAnalysis.declarationOfReference(it) }
                if (written != null && !(written is KtNamedFunction && !written.hasBody())) continue
            }
            val whole: KtExpression = qualified ?: expression
            if (!KtoxAnalysis.isSetTyped(whole)) continue
            whole.putUserData(SET_ANSWERED, true)
        }
    }

    /** Stamps the `comparator` argument of each sorted collection factory or conversion ([COMPARATOR_ARGUMENT]). */
    private fun stampComparatorArguments(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            if ((call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() !in SORTED_COLLECTION_FACTORIES) continue
            if (!call.isStdlibEligibleCall()) continue
            KtoxAnalysis.argumentBoundTo(call, "comparator")?.putUserData(COMPARATOR_ARGUMENT, true)
        }
    }

    /**
     * Stamps the receiver of each member call or read that may hold an enum's ENTRY ([ENUM_ENTRY_RECEIVER]): one typed
     * as an interface that program enums implement. Nothing is stamped in a program whose enums implement nothing.
     */
    private fun stampEnumEntryReceivers(file: KtFile) {
        val implementing = resolution.enumsWithSupertypes
        if (implementing.isEmpty()) return
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            val selector = qualified.selectorExpression ?: continue
            val receiver = qualified.receiverExpression
            val enums =
                KtoxAnalysis
                    .enumsAMemberReceiverCanBe(receiver, selector, implementing)
                    .mapNotNull { it.nativeName() ?: it.name }
            if (enums.isNotEmpty()) receiver.putUserData(ENUM_ENTRY_RECEIVER, enums)
        }
    }

    /**
     * Lowers a local `val x by lazy { body }` to what the delegate is, written out:
     *
     *     val __ktox_lazy_x = { body }
     *     var __ktox_lazy_x_value: T? = null
     *     var __ktox_lazy_x_done = false
     *     fun __ktox_lazy_x_get(): T { if (!__ktox_lazy_x_done) { __ktox_lazy_x_value = __ktox_lazy_x(); __ktox_lazy_x_done = true }; return __ktox_lazy_x_value!! }
     *
     * and every read of `x` the getter's call. The lambda MOVES (its body keeps the frontend's analysis). lua and JS
     * declared a function named `x` and read it as the value - a function concatenated, NaN - and lua dropped a block
     * body's value outright.
     */
    private fun lowerLocalLazyProperties(file: KtFile) {
        for (property in file.collectDescendantsOfType<KtProperty> { it.isLocal && it.delegate != null }) {
            if (!property.isValid) continue
            val call = property.delegate?.expression as? KtCallExpression ?: continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() != "lazy" || KtoxAnalysis.resolvedCallableFqn(callee) != "kotlin.lazy") continue
            if (call.valueArguments.size != 1) continue
            val lambda =
                call.lambdaArguments.firstOrNull()?.getLambdaExpression()
                    ?: call.valueArguments.single().getArgumentExpression() as? org.jetbrains.kotlin.psi.KtLambdaExpression
                    ?: continue
            val block = property.parent as? KtBlockExpression ?: continue
            val name = property.name ?: continue
            val reads =
                block.collectDescendantsOfType<KtNameReferenceExpression> {
                    it.getReferencedName() == name && KtoxAnalysis.declarationOfReference(it) === property
                }
            val typeText = property.typeReference?.text ?: reads.firstNotNullOfOrNull { KtoxAnalysis.expressionTypeText(it) } ?: continue
            val nullable = typeText.endsWith("?")
            val stem = "__ktox_lazy_$name"
            val result = if (nullable) "$stem${"_"}value as $typeText" else "$stem${"_"}value!!"
            val statements =
                listOf(
                    "val $stem = __ktox_lazy_body",
                    "var ${stem}_value: ${typeText.removeSuffix("?")}? = null",
                    "var ${stem}_done = false",
                    "fun ${stem}_get(): $typeText {\n    if (!${stem}_done) {\n        ${stem}_value = $stem()\n        ${stem}_done = true\n    }\n    return $result\n}",
                )
            var inserted: PsiElement? = null
            for (text in statements) {
                val statement = if (text.startsWith("fun ")) factory.createFunction(text) else factory.createProperty(text)
                val added = block.addBefore(statement, property)
                block.addBefore(factory.createNewLine(), property)
                if (inserted == null) inserted = added
            }
            val placeholder =
                inserted!!.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_lazy_body" }.single()
            val lambdaNode = lambda.node
            lambdaNode.treeParent.removeChild(lambdaNode)
            placeholder.node.treeParent.replaceChild(placeholder.node, lambdaNode)
            for (read in reads) {
                if (!read.isValid) continue
                val getterCall = factory.createExpression("${stem}_get()")
                getterCall.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, KtoxAnalysis.typeFqnOf(read) ?: typeText)
                read.node.treeParent.replaceChild(read.node, getterCall.node)
            }
            property.delete()
        }
    }

    /**
     * Stamps a program's reified type parameters ([REIFIED_PARAMETERS]), the descriptors each call of such a function
     * gives them ([REIFIED_ARGUMENTS]), and every check against one inside it ([REIFIED_TYPE_CHECK]).
     */
    private fun stampReifiedTypes(file: KtFile) {
        for (function in file.collectDescendantsOfType<KtNamedFunction>()) {
            val reified =
                function.typeParameters.filter { it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.REIFIED_KEYWORD) }.mapNotNull { it.name }
            if (reified.isNotEmpty()) function.putUserData(REIFIED_PARAMETERS, reified)
        }
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val target = KtoxAnalysis.declarationOfReference(callee) as? KtNamedFunction ?: continue
            if (target.typeParameters.none { it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.REIFIED_KEYWORD) }) continue
            val arguments = KtoxAnalysis.reifiedTypeArgumentsOf(call) ?: continue
            call.putUserData(REIFIED_ARGUMENTS, arguments.map { reifiedDescriptorOf(it, call) })
        }
        for (check in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtIsExpression>()) {
            reifiedParameterAt(check, check.typeReference?.text)?.let { check.putUserData(REIFIED_TYPE_CHECK, it) }
        }
        for (condition in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtWhenConditionIsPattern>()) {
            reifiedParameterAt(condition, condition.typeReference?.text)?.let { condition.putUserData(REIFIED_TYPE_CHECK, it) }
        }
        for (cast in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS>()) {
            if (cast.operationReference.text != "as?") continue
            reifiedParameterAt(cast, cast.right?.text)?.let { cast.putUserData(REIFIED_TYPE_CHECK, it) }
        }
    }

    /** The reified type parameter of [element]'s enclosing function named [typeText] (`T`, `T?`), or null. */
    private fun reifiedParameterAt(
        element: PsiElement,
        typeText: String?,
    ): String? {
        val name = typeText?.trim()?.removeSuffix("?")?.trim()?.substringAfterLast('.') ?: return null
        var function = org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(element, KtNamedFunction::class.java)
        // The nearest function declaring a type parameter of that name owns it (a local function's own T shadows).
        while (function != null) {
            val parameter = function.typeParameters.firstOrNull { it.name == name }
            if (parameter != null) return name.takeIf { parameter.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.REIFIED_KEYWORD) }
            function = org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(function, KtNamedFunction::class.java)
        }
        return null
    }

    /** The runtime descriptor of one reified type argument ([ReifiedDescriptor]). */
    private fun reifiedDescriptorOf(
        argument: ReifiedTypeArgument,
        call: KtCallExpression,
    ): ReifiedDescriptor {
        val simple = argument.simpleName ?: throw KtoxUnsupportedException.forUnknownReifiedType(call, call.calleeExpression?.text ?: "call")
        if (argument.typeParameter) return ReifiedDescriptor("param", simple)
        primitiveRuntimeKind(simple)?.let { return ReifiedDescriptor(it) }
        KotlinMetadata.CONTAINER_RUNTIME_KINDS[simple]?.let { return ReifiedDescriptor(it) }
        if (simple == "Char") return ReifiedDescriptor("string")
        val cls = resolution.resolveSymbols(simple).filterIsInstance<KtClass>().firstOrNull()
        return ReifiedDescriptor(if (cls?.isInterface() == true) "interface" else "class", cls?.nativeName() ?: simple)
    }

    /** Stamps every `vararg` parameter whose elements may be null ([VARARG_HOLDS_NULLS]). */
    private fun stampNullableVarargs(file: KtFile) {
        for (parameter in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtParameter>()) {
            if (!parameter.isVarArg) continue
            if (KtoxAnalysis.varargMayHoldNull(parameter) != false) parameter.putUserData(VARARG_HOLDS_NULLS, true)
        }
    }

    /** Stamps every `data object` declaring no toString with the name its generated one prints ([DATA_OBJECT_NAME]). */
    private fun stampDataObjects(file: KtFile) {
        for (obj in file.collectDescendantsOfType<KtObjectDeclaration>()) {
            if (!obj.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.DATA_KEYWORD)) continue
            val name = obj.name ?: continue
            val ownToString =
                obj.body?.declarations.orEmpty().filterIsInstance<KtNamedFunction>().any { it.name == "toString" && it.valueParameters.isEmpty() }
            if (!ownToString) obj.putUserData(DATA_OBJECT_NAME, name)
        }
    }

    /** Stamps every class (not an interface) with the interface defaults it owes ([OWED_INTERFACE_DEFAULTS]). */
    private fun stampOwedInterfaceDefaults(file: KtFile) {
        val resolveClass = { simple: String ->
            resolution.resolveSymbols(simple).filterIsInstance<org.jetbrains.kotlin.psi.KtClassOrObject>().firstOrNull()
        }
        for (cls in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtClassOrObject>()) {
            if (!cls.isValid) continue
            if ((cls as? org.jetbrains.kotlin.psi.KtClass)?.isInterface() == true) continue
            val owed = cls.unprovidedInterfaceDefaults(resolveClass)
            if (owed.isNotEmpty()) cls.putUserData(OWED_INTERFACE_DEFAULTS, owed)
        }
    }

    /**
     * `String.format(f, args)` is `f.format(args)`: one spelling for the member every target renders. The companion
     * form rendered its receiver, `String`, as a VALUE - a nil global in lua, a refusal in JS, an undeclared name in
     * C++. The format string and the arguments move by node, bindings with them.
     */
    /**
     * A String member's IntRange overload is its two-Int overload: `s.substring(1..2)` is `s.substring(1, 3)`,
     * `s.slice(a until b)` is `s.substring(a, b)`, `s.replaceRange(r, x)` is `s.replaceRange(r.first, r.last + 1, x)`
     * and `s.removeRange(r)` is `s.removeRange(r.first, r.last + 1)`. No target carries an IntRange into a string
     * operation, every target renders the two-Int spelling, and Kotlin defines the one as the other.
     *
     * A range written at the call gives its bounds by node. A range VALUE is read twice (`r.first`, `r.last`), so
     * anything but a plain name is bound to a name of its own first, through `let`; the receiver is bound before it
     * when it is not a plain name or a literal either, so the two are still evaluated in the order they are written.
     */
    private fun lowerStringRangeOverloads(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>().reversed()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val name = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: continue
            val twoInt = STRING_RANGE_OVERLOADS[name] ?: continue
            if (qualified is KtSafeQualifiedExpression) continue
            // Only the standard library's: a function written in Kotlin - the program's own, or the runtime's a target
            // takes - is called as Kotlin bound it.
            if (KtoxAnalysis.resolvedCallee(call)?.declaration != null) continue
            val arguments = call.valueArguments
            if (arguments.isEmpty() || call.lambdaArguments.isNotEmpty()) continue
            val rangeArgument = arguments.first().getArgumentExpression() ?: continue
            if (KtoxAnalysis.typeFqnOf(rangeArgument)?.removeSuffix("?") != "kotlin.ranges.IntRange") continue
            val receiverType = KtoxAnalysis.typeFqnOf(qualified.receiverExpression)?.removeSuffix("?") ?: continue
            if (receiverType != "kotlin.String" && receiverType != "kotlin.CharSequence") continue
            val rest = arguments.drop(1).map { it.getArgumentExpression() ?: continue }
            val receiver = qualified.receiverExpression

            var range: KtExpression = rangeArgument
            while (range is org.jetbrains.kotlin.psi.KtParenthesizedExpression) range = range.expression ?: break
            val written = range as? KtBinaryExpression
            val operator = written?.operationReference?.text
            val bounds = if (operator == ".." || operator == "..<" || operator == "until") written else null
            val left = bounds?.left
            val right = bounds?.right
            val restSlots = rest.indices.joinToString("") { ", __ktox_a$it" }
            val bindsRange = bounds == null && range !is KtNameReferenceExpression
            val bindsReceiver =
                bindsRange && receiver !is KtNameReferenceExpression && receiver !is KtThisExpression &&
                    receiver !is org.jetbrains.kotlin.psi.KtConstantExpression &&
                    receiver !is org.jetbrains.kotlin.psi.KtStringTemplateExpression
            val from = if (bounds != null) "__ktox_from" else "__ktox_range.first"
            val until =
                when {
                    bounds == null -> "(__ktox_range.last + 1)"
                    operator == ".." -> "(__ktox_to + 1)"
                    else -> "__ktox_to"
                }
            val target = if (bindsReceiver) "__ktox_string" else "__ktox_recv"
            val inner = "$target.$twoInt($from, $until$restSlots)"
            val text =
                when {
                    bindsReceiver -> "__ktox_recv.let { __ktox_string -> __ktox_bound.let { __ktox_range -> $inner } }"
                    bindsRange -> "__ktox_bound.let { __ktox_range -> $inner }"
                    else -> inner
                }
            val template = factory.createExpression(text)

            fun slot(placeholder: String): KtNameReferenceExpression? =
                template.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == placeholder }.firstOrNull()

            fun move(
                expression: KtExpression,
                placeholder: String,
            ) {
                val into = slot(placeholder) ?: return
                expression.node.treeParent.removeChild(expression.node)
                into.node.treeParent.replaceChild(into.node, expression.node)
            }

            // What the synthesized reads answer, which the frontend never saw.
            template.collectDescendantsOfType<KtExpression>().forEach { node ->
                when {
                    node is KtNameReferenceExpression && node.getReferencedName() == "__ktox_range" ->
                        node.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.ranges.IntRange")
                    node is KtNameReferenceExpression && node.getReferencedName() == "__ktox_string" ->
                        node.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, receiverType)
                    node is KtDotQualifiedExpression && (node.receiverExpression as? KtNameReferenceExpression)?.getReferencedName() == "__ktox_range" -> {
                        node.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.Int")
                        node.putUserData(RANGE_BOUND_READ, true)
                    }
                    node is org.jetbrains.kotlin.psi.KtParenthesizedExpression -> node.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.Int")
                    node is KtBinaryExpression && node.operationReference.text == "+" -> node.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.Int")
                }
            }
            (template as? KtExpression)?.let { whole ->
                val answers = if (bindsRange) whole else (whole as? KtQualifiedExpression)
                answers?.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.String")
            }
            template.collectDescendantsOfType<KtQualifiedExpression> { (it.selectorExpression as? KtCallExpression)?.calleeExpression?.text == twoInt }
                .forEach { written ->
                    written.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.String")
                    // Which parameter each argument fills, which the frontend says of a call it analyzed.
                    val parameters = listOf("startIndex", "endIndex") + if (twoInt == "replaceRange") listOf("replacement") else emptyList()
                    (written.selectorExpression as KtCallExpression).putUserData(
                        KtoxStringSurface.ARGUMENT_SLOTS,
                        parameters.mapIndexed { index, parameter -> KtoxStringSurface.ArgumentSlot(parameter, listOf(index)) },
                    )
                }

            rest.forEachIndexed { index, expression -> move(expression, "__ktox_a$index") }
            if (bounds != null) {
                move(left ?: continue, "__ktox_from")
                move(right ?: continue, "__ktox_to")
            } else if (bindsRange) {
                move(range, "__ktox_bound")
            } else {
                // A plain name: each read of it is the name again.
                template.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_range" }.forEach { read ->
                    read.getReferencedNameElement().replace(factory.createNameIdentifier((range as KtNameReferenceExpression).getReferencedName()))
                }
            }
            move(receiver, "__ktox_recv")
            qualified.node.treeParent.replaceChild(qualified.node, template.node)
        }
    }

    /** The String members with an IntRange overload, each with the member whose two Ints it is. */
    private val STRING_RANGE_OVERLOADS: Map<String, String> =
        mapOf("substring" to "substring", "slice" to "substring", "subSequence" to "substring", "replaceRange" to "replaceRange", "removeRange" to "removeRange")

    private fun lowerStringCompanionFormat(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            if ((call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() != "format") continue
            val receiver = qualified.receiverExpression as? KtNameReferenceExpression ?: continue
            if (receiver.getReferencedName() != "String") continue
            // The frontend's word when it has one: a program's own `String` object is the program's.
            KtoxAnalysis.typeFqnOf(receiver)?.let { if (it.removeSuffix("?") != "kotlin.String.Companion") continue }
            val arguments = call.valueArguments
            if (arguments.isEmpty() || arguments.any { it.getArgumentName() != null }) continue
            val format = arguments.first().getArgumentExpression() ?: continue
            val rest = arguments.drop(1).map { it.getArgumentExpression() ?: continue }
            val template =
                factory.createExpression(
                    "__ktox_f.format(${rest.indices.joinToString(", ") { "__ktox_a$it" }})",
                ) as org.jetbrains.kotlin.psi.KtDotQualifiedExpression
            val slots = (template.selectorExpression as KtCallExpression).valueArguments.map { it.getArgumentExpression()!! }
            rest.forEachIndexed { index, expression ->
                expression.node.treeParent.removeChild(expression.node)
                slots[index].node.treeParent.replaceChild(slots[index].node, expression.node)
            }
            val placeholder = template.receiverExpression
            format.node.treeParent.removeChild(format.node)
            placeholder.node.treeParent.replaceChild(placeholder.node, format.node)
            qualified.node.treeParent.replaceChild(qualified.node, template.node)
        }
    }

    /**
     * Stamps every read of a numeric type's CONSTANT with the value it answers ([NUMERIC_CONSTANT]).
     *
     * `Int.MAX_VALUE` and `Double.NaN` are members of a type the targets do not have, so the read emitted VERBATIM and
     * named nothing at all: `Int.MAX_VALUE` indexed a nil global in lua, `Double.NaN` was an undefined name in JS, and
     * C++ did not know the type. Core holds every one of these values and says which one a read answers; each language
     * writes it, since the spelling is the language's (`Infinity` against `math.huge`, and a bound that no literal of
     * the target's type can hold).
     *
     * A constant a target CANNOT hold — [KotlinMetadata.NUMERIC_UNSUPPORTED_CONSTANTS], Long's bounds, which neither a
     * JS number nor a lua double keeps — fails the build here rather than emitting a literal that is quietly wrong.
     */
    private fun stampNumericTypeConstants(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val selector = qualified.selectorExpression as? KtNameReferenceExpression ?: continue
            val member = KtoxAnalysis.resolvedCallableFqn(selector) ?: continue
            // `kotlin.Int.Companion.MAX_VALUE`, and `kotlin.Int.MAX_VALUE` where the frontend answers without it.
            val owner = member.substringBeforeLast('.').removeSuffix(".Companion")
            if (owner.substringBeforeLast('.', "") != "kotlin") continue
            val typeName = owner.substringAfterLast('.')
            val constantName = member.substringAfterLast('.')
            if (constantName in KotlinMetadata.NUMERIC_UNSUPPORTED_CONSTANTS[typeName].orEmpty()) {
                throw KtoxUnsupportedException(
                    "ktox: `$typeName.$constantName` has no value in the emitted code - neither a JS number nor a lua " +
                        "double holds a 64-bit bound, so any literal written for it would be quietly wrong " +
                        "(${KtoxUnsupportedException.locationOf(qualified)}). Use a bound your values actually reach.",
                )
            }
            val value = KotlinMetadata.NUMERIC_TYPE_CONSTANTS[typeName]?.get(constantName) ?: continue
            qualified.putUserData(NUMERIC_CONSTANT, NumericTypeConstant(typeName, constantName, value))
        }
    }

    /**
     * Rewrites every `tailrec` function into the loop Kotlin compiles it to. V8 has no tail calls, so `sumTo(100000)`
     * overflowed the stack in panorama; C++ has none guaranteed either. The body becomes
     * `var p = p` copies and `__ktox_tailrec@ while (true) { ... }`, where each tail call to itself evaluates its
     * arguments into temporaries, assigns them to the copies and continues, and every other tail value returns. Every
     * original node is MOVED into the new body (its analysis kept); the parameters' reads are renamed to the copies and
     * carry their types. A function whose tail call omits an argument (its default would be evaluated afresh), passes
     * a vararg, a type argument or a trailing lambda, or whose tail positions go through a `when` with a subject, is
     * left as it is.
     */
    private fun lowerTailrecFunctions(file: KtFile) {
        for (function in file.collectDescendantsOfType<KtNamedFunction>()) {
            if (!function.isValid || !function.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.TAILREC_KEYWORD)) continue
            try {
                lowerTailrecFunction(function)
            } catch (e: TailrecNotLowered) {
                // Left as the recursion it is.
            }
        }
    }

    private class TailrecNotLowered : RuntimeException()

    private fun lowerTailrecFunction(function: KtNamedFunction) {
        val body = function.bodyExpression ?: return
        val params = function.valueParameters
        if (params.isEmpty() || params.any { it.name == null || it.isVarArg || it.typeReference == null }) return
        val expressionBody = function.bodyBlockExpression == null
        val returnTypeText =
            function.typeReference?.text ?: KtoxAnalysis.functionReturnTypeText(function) ?: return
        val unit = returnTypeText == "Unit" || (function.typeReference == null && !expressionBody)

        fun selfCall(e: KtExpression?): KtCallExpression? {
            val call =
                when (e) {
                    is KtCallExpression -> e.takeIf { (it.parent as? KtQualifiedExpression)?.selectorExpression !== it }
                    is KtDotQualifiedExpression ->
                        e.takeIf { it.receiverExpression is org.jetbrains.kotlin.psi.KtThisExpression }?.selectorExpression as? KtCallExpression
                    else -> null
                } ?: return null
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: return null
            if (KtoxAnalysis.declarationOfReference(callee) !== function) return null
            return call
        }

        fun containsTail(e: KtExpression?): Boolean =
            when (e) {
                null -> false
                is org.jetbrains.kotlin.psi.KtParenthesizedExpression -> containsTail(e.expression)
                is org.jetbrains.kotlin.psi.KtIfExpression -> e.`else` != null && (containsTail(e.then) || containsTail(e.`else`))
                is org.jetbrains.kotlin.psi.KtWhenExpression ->
                    e.subjectExpression == null && e.elseExpression != null && e.entries.any { containsTail(it.expression) }
                is KtBlockExpression -> containsTail(e.statements.lastOrNull())
                is org.jetbrains.kotlin.psi.KtReturnExpression -> containsTail(e.returnedExpression)
                else -> selfCall(e) != null
            }

        // The parameters' reads, renamed to their loop copies (typed: the copies are synthesized names).
        val copies = params.associateWith { "__ktox_tr_" + it.name }
        for (ref in body.collectDescendantsOfType<KtNameReferenceExpression>()) {
            val param = KtoxAnalysis.declarationOfReference(ref) as? org.jetbrains.kotlin.psi.KtParameter ?: continue
            val copy = copies[param] ?: continue
            val type = KtoxAnalysis.typeFqnOf(ref)
            val renamed = factory.createSimpleName(copy)
            type?.let { renamed.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            ref.node.treeParent.replaceChild(ref.node, renamed.node)
        }

        val slots = mutableListOf<PsiElement>()
        fun slot(element: PsiElement): String {
            slots.add(element)
            return "__ktox_trs" + (slots.size - 1)
        }
        var temps = 0

        fun tailCallText(call: KtCallExpression): String {
            if (call.lambdaArguments.isNotEmpty() || call.typeArguments.isNotEmpty()) throw TailrecNotLowered()
            val arguments = call.valueArguments
            if (arguments.size != params.size) throw TailrecNotLowered()
            val byParam = LinkedHashMap<org.jetbrains.kotlin.psi.KtParameter, KtExpression>()
            arguments.forEachIndexed { i, argument ->
                if (argument.getSpreadElement() != null) throw TailrecNotLowered()
                val expression = argument.getArgumentExpression() ?: throw TailrecNotLowered()
                val param =
                    argument.getArgumentName()?.asName?.asString()?.let { name -> params.firstOrNull { it.name == name } }
                        ?: params[i]
                byParam[param] = expression
            }
            if (byParam.size != params.size) throw TailrecNotLowered()
            val lines = mutableListOf<String>()
            val names = mutableListOf<Pair<String, String>>()
            for (param in params) {
                val temp = "__ktox_trt" + temps++
                lines.add("val $temp: ${param.typeReference!!.text} = ${slot(byParam.getValue(param))}")
                names.add(copies.getValue(param) to temp)
            }
            names.forEach { (copy, temp) -> lines.add("$copy = $temp") }
            lines.add("continue@__ktox_tailrec")
            return lines.joinToString("\n")
        }

        fun statements(e: KtExpression?): String =
            when {
                e == null -> "return"
                e is org.jetbrains.kotlin.psi.KtParenthesizedExpression -> statements(e.expression)
                selfCall(e) != null -> tailCallText(selfCall(e)!!)
                e is org.jetbrains.kotlin.psi.KtReturnExpression -> statements(e.returnedExpression)
                e is org.jetbrains.kotlin.psi.KtIfExpression && containsTail(e) ->
                    "if (" + slot(e.condition!!) + ") {" + "\n" + statements(e.then) + "\n" + "} else {" + "\n" + statements(e.`else`) + "\n" + "}"
                e is org.jetbrains.kotlin.psi.KtWhenExpression && containsTail(e) ->
                    "when {" + "\n" +
                        e.entries.joinToString("\n") { entry ->
                            val conditions =
                                if (entry.isElse) {
                                    "else"
                                } else {
                                    entry.conditions.joinToString(", ") { condition ->
                                        val expression =
                                            (condition as? org.jetbrains.kotlin.psi.KtWhenConditionWithExpression)?.expression
                                                ?: throw TailrecNotLowered()
                                        slot(expression)
                                    }
                                }
                            conditions + " -> {" + "\n" + statements(entry.expression) + "\n" + "}"
                        } + "\n" + "}"
                e is KtBlockExpression && containsTail(e) ->
                    (e.statements.dropLast(1).map { slot(it) } + statements(e.statements.last())).joinToString("\n")
                unit -> slot(e) + "\n" + "return"
                else -> "return " + slot(e)
            }

        val loopBody: String
        if (expressionBody) {
            if (!containsTail(body)) return
            loopBody = statements(body)
        } else {
            // A block body: every `return` carrying a tail call (outside a lambda or local function) is replaced where it
            // stands; the block is the loop's body, closed with a `return` for a Unit function.
            val block = body as KtBlockExpression
            val tailReturns =
                block.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtReturnExpression>().filter { ret ->
                    containsTail(ret.returnedExpression) &&
                        org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(
                            ret,
                            org.jetbrains.kotlin.psi.KtFunction::class.java,
                        ) === function
                }
            if (tailReturns.isEmpty()) return
            // Validate every tail call first, so nothing moves unless the whole function lowers.
            for (ret in tailReturns) statements(ret.returnedExpression)
            slots.clear()
            temps = 0
            for (ret in tailReturns) {
                val text = statements(ret.returnedExpression)
                val holder = factory.createExpression("if (true) {" + "\n" + text + "\n" + "} else {}") as org.jetbrains.kotlin.psi.KtIfExpression
                val replacement = holder.then as KtBlockExpression
                fillSlots(replacement, slots)
                slots.clear()
                val parentBlock = ret.parent as? KtBlockExpression
                if (parentBlock != null) {
                    for (statement in replacement.statements) {
                        val node = statement.node
                        node.treeParent.removeChild(node)
                        parentBlock.node.addChild(node, ret.node)
                        parentBlock.node.addChild(factory.createNewLine().node, ret.node)
                    }
                    parentBlock.node.removeChild(ret.node)
                } else {
                    ret.node.treeParent.replaceChild(ret.node, replacement.node)
                }
            }
            loopBody = "__ktox_trbody" + (if (unit) "\n" + "return" else "")
        }
        val declarations = params.joinToString("\n") { "var ${copies.getValue(it)}: ${it.typeReference!!.text} = ${it.name}" }
        val newBody = factory.createBlock(declarations + "\n" + "__ktox_tailrec@ while (true) {" + "\n" + loopBody + "\n" + "}")
        fillSlots(newBody, slots)
        // A block body's statements go into the loop's own block, where the marker stands.
        if (!expressionBody) {
            val marker =
                newBody.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_trbody" }.single()
            val loopBlock = marker.parent as KtBlockExpression
            for (statement in (body as KtBlockExpression).statements) {
                val node = statement.node
                node.treeParent.removeChild(node)
                loopBlock.node.addChild(node, marker.node)
                loopBlock.node.addChild(factory.createNewLine().node, marker.node)
            }
            loopBlock.node.removeChild(marker.node)
        }
        if (expressionBody) {
            function.equalsToken?.delete()
            if (function.typeReference == null) function.setTypeReference(factory.createType(returnTypeText))
        }
        val bodyNode = function.bodyExpression!!.node
        bodyNode.treeParent.replaceChild(bodyNode, newBody.node)
    }

    /** Replaces each `__ktox_trsN` placeholder in [host] with the element [slots] holds at N, moved. */
    private fun fillSlots(
        host: PsiElement,
        slots: List<PsiElement>,
    ) {
        for (placeholder in host.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName().startsWith("__ktox_trs") }) {
            val index = placeholder.getReferencedName().removePrefix("__ktox_trs").toIntOrNull() ?: continue
            val element = slots.getOrNull(index) ?: continue
            val node = element.node
            node.treeParent?.removeChild(node)
            placeholder.node.treeParent.replaceChild(placeholder.node, node)
        }
    }

    /**
     * Rewrites every read of kotlin.math's `PI` and `E` to the literal double it is - written as the shortest decimal
     * that reads back as that double, which every target parses to the same value. lua mapped them by name to its own
     * library; JS and C++ emitted a bare `PI` nothing declared.
     */
    private fun lowerMathConstants(file: KtFile) {
        for (ref in file.collectDescendantsOfType<KtNameReferenceExpression>().reversed()) {
            if (!ref.isValid) continue
            val literal = MATH_CONSTANT_LITERALS[ref.getReferencedName()] ?: continue
            if (KtoxAnalysis.resolvedCallableFqn(ref) != "kotlin.math.${ref.getReferencedName()}") continue
            val qualified = ref.parent as? KtDotQualifiedExpression
            val target: KtExpression = if (qualified != null && qualified.selectorExpression === ref) qualified else ref
            val rewritten = factory.createExpression(literal)
            rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.Double")
            target.node.treeParent.replaceChild(target.node, rewritten.node)
        }
    }

    private val MATH_CONSTANT_LITERALS: Map<String, String> = mapOf("PI" to "3.141592653589793", "E" to "2.718281828459045")

    /**
     * Rewrites `Char(code)` on an Int to the `(code).toChar()` Kotlin means by it, which every target renders (a
     * one-character string from the code in lua and JS, a char in C++). It was taken for a CLASS construction by its
     * capital letter: `Char:new(72)`, `new Char(72)`, `Char(72)` - nothing declares any of them.
     */
    private fun lowerCharFromCode(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>().reversed()) {
            if (!call.isValid) continue
            if ((call.parent as? KtQualifiedExpression)?.selectorExpression === call) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() != "Char" || call.valueArguments.size != 1) continue
            if (KtoxAnalysis.resolvedCallableFqn(callee) != "kotlin.Char") continue
            val argument = call.valueArguments.single().getArgumentExpression() ?: continue
            if (KtoxAnalysis.typeFqnOf(argument)?.removeSuffix("?") != "kotlin.Int") continue
            val rewritten = factory.createExpression("(__ktox_x).toChar()") as KtDotQualifiedExpression
            val parenthesized = rewritten.receiverExpression as org.jetbrains.kotlin.psi.KtParenthesizedExpression
            val slot = parenthesized.expression!!
            val argumentNode = argument.node
            argumentNode.treeParent.removeChild(argumentNode)
            slot.node.treeParent.replaceChild(slot.node, argumentNode)
            parenthesized.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.Int")
            val conversion = rewritten.selectorExpression as KtCallExpression
            conversion.putUserData(STANDARD_LIBRARY_CALLEE, true)
            conversion.putUserData(STDLIB_ELIGIBLE, true)
            rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.Char")
            call.node.treeParent.replaceChild(call.node, rewritten.node)
        }
    }

    /** Int's bit functions and the core rules that are them ([lowerNumberPredicates]). */
    private val INT_BIT_RULES: Map<String, SharedRule> =
        mapOf(
            "countOneBits" to COUNT_ONE_BITS,
            "countLeadingZeroBits" to COUNT_LEADING_ZERO_BITS,
            "countTrailingZeroBits" to COUNT_TRAILING_ZERO_BITS,
            "takeHighestOneBit" to TAKE_HIGHEST_ONE_BIT,
            "takeLowestOneBit" to TAKE_LOWEST_ONE_BIT,
            "rotateLeft" to ROTATE_LEFT,
            "rotateRight" to ROTATE_RIGHT,
        )

    private val INT_BIT_RULES_WITH_COUNT: Set<String> = setOf("rotateLeft", "rotateRight")

    /**
     * Rewrites `x.isNaN()` / `x.isInfinite()` / `x.isFinite()` on a Double or Float to core's rules ([IS_NAN],
     * [IS_INFINITE], [IS_FINITE]), written once as Kotlin. No target lowered them: the names were declared as number
     * members and classified nowhere, so each was refused in lua and JS as an unlowered standard library call.
     */
    private fun lowerNumberPredicates(file: KtFile) {
        val rules = KtoxSharedRules(file, factory)
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val name = callee.getReferencedName()
            val rule =
                when (name) {
                    "isNaN" -> IS_NAN
                    "isInfinite" -> IS_INFINITE
                    "isFinite" -> IS_FINITE
                    else -> INT_BIT_RULES[name] ?: continue
                }
            val answers = if (name in INT_BIT_RULES) "kotlin.Int" else "kotlin.Boolean"
            // Int's bit functions are rules for an Int receiver; a Long's stay the refusal they were.
            if (name in INT_BIT_RULES && KtoxAnalysis.typeFqnOf(qualified.receiverExpression)?.removeSuffix("?") != "kotlin.Int") continue
            val argument = call.valueArguments.singleOrNull()?.getArgumentExpression()
            if (call.valueArguments.size != (if (name in INT_BIT_RULES_WITH_COUNT) 1 else 0)) continue
            if (KtoxAnalysis.resolvedCallableFqn(callee) != "kotlin.$name") continue
            val function = rules.require(rule)
            val safe = qualified is KtSafeQualifiedExpression
            val extra = if (argument != null) ", __ktox_arg" else ""
            val text = if (safe) "__ktox_recv?.let { __ktox_v -> $function(__ktox_v$extra) }" else "$function(__ktox_recv$extra)"
            val rewritten = factory.createExpression(text)
            val slot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_recv" }.single()
            val receiverNode = qualified.receiverExpression.node
            receiverNode.treeParent.removeChild(receiverNode)
            slot.node.treeParent.replaceChild(slot.node, receiverNode)
            if (argument != null) {
                val argumentSlot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_arg" }.single()
                val argumentNode = argument.node
                argumentNode.treeParent.removeChild(argumentNode)
                argumentSlot.node.treeParent.replaceChild(argumentSlot.node, argumentNode)
            }
            rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, if (safe) "$answers?" else answers)
            qualified.node.treeParent.replaceChild(qualified.node, rewritten.node)
        }
    }

    /**
     * Rewrites `a.compareTo(b)` on NUMBERS to core's own rule ([COMPARE_NUMBERS]), written once as Kotlin and
     * synthesized into the file — so every target renders the comparison it already renders for a person's code, and
     * no runtime library holds a copy of what the comparison MEANS.
     *
     * The languages route a standard-library call by NAME, and Kotlin registers `compareTo` as a String member, so a
     * numeric receiver took the STRING comparer: JS inlined a character compare and answered NaN for every pair of
     * numbers, with nothing said, which silently broke every Comparator written as `{ a, b -> a.compareTo(b) }`; lua
     * raised on the first call; C++ called a method an `int32_t` has not got.
     *
     * The rule itself is Kotlin's, and not the `<` a target has: it answers exactly -1, 0 and 1, a NaN is greater
     * than every number and equal to itself, and -0.0 is less than 0.0.
     */
    private fun lowerNumericCompareTo(file: KtFile) {
        val rules = KtoxSharedRules(file, factory)
        // An ORDERING of two Booleans (`<`, `>`, `<=`, `>=`) is the ordering of that comparison with zero.
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid) continue
            val op =
                when (binary.operationToken) {
                    org.jetbrains.kotlin.lexer.KtTokens.LT -> "<"
                    org.jetbrains.kotlin.lexer.KtTokens.GT -> ">"
                    org.jetbrains.kotlin.lexer.KtTokens.LTEQ -> "<="
                    org.jetbrains.kotlin.lexer.KtTokens.GTEQ -> ">="
                    else -> continue
                }
            val left = binary.left ?: continue
            val right = binary.right ?: continue
            // An ordering `Comparable` itself answers - of two values of a type parameter, or read through the
            // interface - is Kotlin's `compareValues` of them against zero: the values may be numbers, strings or a
            // program's own class, and a target's `<` orders only the first two.
            if (KtoxAnalysis.resolvedCallableFqn(binary.operationReference) == "kotlin.Comparable.compareTo") {
                writeCompareValues(binary, left, right, " $op 0", "kotlin.Boolean")
                continue
            }
            if (KtoxAnalysis.typeFqnOf(left)?.removeSuffix("?") != "kotlin.Boolean") continue
            if (KtoxAnalysis.typeFqnOf(right)?.removeSuffix("?") != "kotlin.Boolean") continue
            replaceWithMovedOperands(binary, "(${rules.require(COMPARE_BOOLEANS)}(__ktox_l, __ktox_r) $op 0)", left, right, "kotlin.Boolean")
        }
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() != "compareTo") continue
            val other = call.valueArguments.singleOrNull()?.getArgumentExpression() ?: continue
            val member = KtoxAnalysis.resolvedCallableFqn(callee) ?: continue
            // `Comparable`'s own, where the type says no more than that: a target that routed the name took it for a
            // String's, and JS answered NaN for two numbers.
            if (member == "kotlin.Comparable.compareTo" && qualified !is KtSafeQualifiedExpression) {
                writeCompareValues(qualified, qualified.receiverExpression, other, "", "kotlin.Int")
                continue
            }
            // A Char's compareTo counts -1/0/1 as a number's does; the targets' `<` on its one-character string orders only.
            val rule =
                when (member.substringBeforeLast('.')) {
                    in KotlinMetadata.NUMERIC_TYPE_FQNS -> rules.require(COMPARE_NUMBERS)
                    "kotlin.Char" -> rules.require(COMPARE_CHARS)
                    "kotlin.Boolean" -> rules.require(COMPARE_BOOLEANS)
                    else -> continue
                }
            // `a?.compareTo(b)`: the receiver decides whether the comparison happens at all, which is what `?.let`
            // says, and the answer is nullable — a string conversion of it prints "null", as Kotlin does.
            val safe = qualified is KtSafeQualifiedExpression
            val answered = KtoxAnalysis.typeFqnOf(qualified)
            val text = if (safe) "__ktox_recv?.let { __ktox_cmp -> $rule(__ktox_cmp, __ktox_arg) }" else "$rule(__ktox_recv, __ktox_arg)"
            val rewritten = factory.createExpression(text)
            val receiverSlot =
                rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_recv" }.single()
            val argumentSlot =
                rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_arg" }.single()
            val receiverNode = qualified.receiverExpression.node
            val argumentNode = other.node
            receiverNode.treeParent.removeChild(receiverNode)
            argumentNode.treeParent.removeChild(argumentNode)
            receiverSlot.node.treeParent.replaceChild(receiverSlot.node, receiverNode)
            argumentSlot.node.treeParent.replaceChild(argumentSlot.node, argumentNode)
            (answered ?: "kotlin.Int").let { rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            val node = qualified.node
            node.treeParent.replaceChild(node, rewritten.node)
        }
    }

    /**
     * Replaces [target] with `compareValues(left, right)` and what [tail] makes of it (` < 0`), the operands moved in
     * by node and the call stamped as the standard library's, which no frontend saw.
     */
    private fun writeCompareValues(
        target: KtExpression,
        left: KtExpression,
        right: KtExpression,
        tail: String,
        answeredType: String,
    ) {
        val rewritten = factory.createExpression("(compareValues(__ktox_l, __ktox_r)$tail)")
        val call = rewritten.collectDescendantsOfType<KtCallExpression>().single()
        val leftSlot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_l" }.single()
        val rightSlot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_r" }.single()
        val leftNode = left.node
        val rightNode = right.node
        leftNode.treeParent.removeChild(leftNode)
        rightNode.treeParent.removeChild(rightNode)
        leftSlot.node.treeParent.replaceChild(leftSlot.node, leftNode)
        rightSlot.node.treeParent.replaceChild(rightSlot.node, rightNode)
        call.putUserData(STDLIB_ELIGIBLE, true)
        call.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.Int")
        rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, answeredType)
        target.node.treeParent.replaceChild(target.node, rewritten.node)
    }

    /**
     * Rewrites an ORDERING of two enum values (`<`, `>`, `<=`, `>=`) to the ordering of their ordinals, and
     * `a.compareTo(b)` on enum values to the ordinals' difference - what Kotlin's Enum.compareTo answers.
     *
     * An enum value is a string in lua and JS and an enumerator in C++: `Color.BLUE > Color.RED` compared two STRINGS
     * in lua and JS (false where Kotlin answers true, silently), and `compareTo` was a call on nothing. `.ordinal` is
     * a read every target already renders ([stampEnumIdentityReads] runs after this and reads the type of the MOVED
     * operand, which keeps it); the operands go over by node.
     *
     * A HOST-declared enum (an engine's, whose entries are the engine's own globals) is left alone: its orderings and
     * compareTo are the native enum lowering's, which answers by the declaration's order without any table.
     */
    private fun lowerEnumComparisons(file: KtFile) {
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid) continue
            val op =
                when (binary.operationToken) {
                    org.jetbrains.kotlin.lexer.KtTokens.LT -> "<"
                    org.jetbrains.kotlin.lexer.KtTokens.GT -> ">"
                    org.jetbrains.kotlin.lexer.KtTokens.LTEQ -> "<="
                    org.jetbrains.kotlin.lexer.KtTokens.GTEQ -> ">="
                    else -> continue
                }
            val left = binary.left ?: continue
            val right = binary.right ?: continue
            if (KtoxAnalysis.enumTypeName(left) == null || KtoxAnalysis.enumTypeName(right) == null) continue
            if (isHostDeclaredEnumValue(left)) continue
            replaceWithMovedOperands(binary, "(__ktox_l.ordinal $op __ktox_r.ordinal)", left, right, "kotlin.Boolean")
        }
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            if ((call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() != "compareTo") continue
            val other = call.valueArguments.singleOrNull()?.getArgumentExpression() ?: continue
            val receiver = qualified.receiverExpression
            if (KtoxAnalysis.enumTypeName(receiver) == null || KtoxAnalysis.enumTypeName(other) == null) continue
            if (isHostDeclaredEnumValue(receiver)) continue
            replaceWithMovedOperands(qualified, "(__ktox_l.ordinal - __ktox_r.ordinal)", receiver, other, "kotlin.Int")
        }
    }

    /**
     * Whether [expr] is a value of a class every runtime defines itself (a StringBuilder, an Iterator:
     * [KotlinMetadata.RUNTIME_CLASS_FQNS]).
     */
    private fun isRuntimeClassValue(expr: KtExpression): Boolean =
        KtoxAnalysis.typeFqnOf(expr)?.removeSuffix("?")?.substringBefore('<') in KotlinMetadata.RUNTIME_CLASS_FQNS

    /** Whether [expr] is a value of an enum the HOST declares (see [isHostDeclaredEnum]), never of a source enum. */
    private fun isHostDeclaredEnumValue(expr: KtExpression): Boolean =
        KtoxAnalysis.typeFqnOf(expr)?.removeSuffix("?")?.let { isHostDeclaredEnum(it) } == true

    /**
     * Rewrites `buildString { ... }` to what Kotlin defines it as, `StringBuilder().apply { ... }.toString()`: a
     * StringBuilder every target's runtime has, a scope function every target renders, and the string. The block goes
     * over by node - its bare `append` calls are the builder's, which the frontend bound - and the three calls the
     * template adds are stamped stdlib-eligible, since no frontend saw them. A capacity argument is dropped: every
     * target's builder grows on its own. No target had a lowering for the call itself.
     */
    private fun lowerBuildString(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() != "buildString") continue
            if (KtoxAnalysis.resolvedCallableFqn(callee) != "kotlin.text.buildString") continue
            val block =
                call.lambdaArguments.firstOrNull()?.getLambdaExpression()
                    ?: call.valueArguments.lastOrNull()?.getArgumentExpression() as? org.jetbrains.kotlin.psi.KtLambdaExpression
                    ?: continue
            val rewritten = factory.createExpression("StringBuilder().apply {}.toString()")
            val own = rewritten.collectDescendantsOfType<KtCallExpression>()
            val slot = rewritten.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtLambdaExpression>().single()
            val blockNode = block.node
            blockNode.treeParent.removeChild(blockNode)
            slot.node.treeParent.replaceChild(slot.node, blockNode)
            for (synthesized in own) synthesized.putUserData(STDLIB_ELIGIBLE, true)
            rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.String")
            val target: KtExpression = call
            target.node.treeParent.replaceChild(target.node, rewritten.node)
        }
    }

    /**
     * Rewrites `buildList { }`, `buildSet { }` and `buildMap { }` to what Kotlin defines them as - the mutable collection
     * the block fills, `mutableListOf<E>().apply { }` and kin - which every target renders piecewise. The block goes over
     * by node, its bare `add` / `put` calls the builder's as the frontend bound them; the type arguments are the ones
     * the frontend inferred, which C++ names. A capacity argument is dropped: every target's collections grow on their
     * own. lua and JS had no lowering, and C++ named an undeclared `buildList`.
     */
    private fun lowerBuildCollections(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val name = callee.getReferencedName()
            val factoryName = BUILD_COLLECTION_FACTORIES[name] ?: continue
            if (KtoxAnalysis.resolvedCallableFqn(callee) != "kotlin.collections.$name") continue
            val block =
                call.lambdaArguments.firstOrNull()?.getLambdaExpression()
                    ?: call.valueArguments.lastOrNull()?.getArgumentExpression() as? org.jetbrains.kotlin.psi.KtLambdaExpression
                    ?: continue
            val typeText = KtoxAnalysis.expressionTypeText(call) ?: continue
            val typeArguments = typeText.substringAfter('<', "").substringBeforeLast('>', "")
            if (typeArguments.isEmpty()) continue
            val answered = KtoxAnalysis.typeFqnOf(call)
            val rewritten = factory.createExpression("$factoryName<$typeArguments>().apply {}")
            val own = rewritten.collectDescendantsOfType<KtCallExpression>()
            val slot = rewritten.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtLambdaExpression>().single()
            val blockNode = block.node
            blockNode.treeParent.removeChild(blockNode)
            slot.node.treeParent.replaceChild(slot.node, blockNode)
            for (synthesized in own) synthesized.putUserData(STDLIB_ELIGIBLE, true)
            answered?.let { rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            val target: KtExpression = call
            target.node.treeParent.replaceChild(target.node, rewritten.node)
        }
    }

    /**
     * `key in map`, `key !in map` and `map.contains(key)` are `map.containsKey(key)`: the standard library's `contains`
     * of a Map asks for a KEY, and the frontend says which `contains` an `in` is bound to.
     *
     * The targets read the operator as a collection's membership test. Lua's asks the table, and a table whose keys
     * count from one is a list to it: once a `MutableMap<Int, Float>` held the keys 1 to 7, `0 in countdowns` compared
     * 0 with the seven VALUES and answered false for a key that was there (pocket2's auto-ready never saw a player
     * counted down). `containsKey` is a call every target renders for a map.
     *
     * Kotlin evaluates the key before the map, and the call names the map first: where neither is a plain read, the
     * key is held by a `let`.
     */
    /**
     * `a.equals(b)` bound to the standard library's `equals` is `a == b`, which is what Kotlin's `==` is on a value that
     * is there; every target answers `==` structurally, by the operands' types. JS wrote the String rule `a === b` for
     * every receiver, an identity, so `(1 to "a").equals(1 to "a")` and `listOf(1).equals(listOf(1))` answered false.
     * The operands move, so they keep the frontend's types. A number's, a Char's and a Boolean's `equals` stays the call
     * it is - a boxed Double's is not its `==` (`0.0.equals(-0.0)` is false, `NaN.equals(NaN)` true) - and so do a safe
     * call, which answers null for a null receiver, and the String form that takes ignoreCase.
     */
    private fun lowerStandardLibraryEquals(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() != "equals" || call.lambdaArguments.isNotEmpty()) continue
            val argument =
                call.valueArguments.singleOrNull()?.takeIf { it.getArgumentName() == null }?.getArgumentExpression() ?: continue
            if (KtoxAnalysis.resolvedCallableFqn(callee)?.startsWith("kotlin.") != true) continue
            val receiver = qualified.receiverExpression
            val receiverType = KtoxAnalysis.typeFqnOf(receiver)?.removeSuffix("?") ?: continue
            if (receiverType in VALUE_EQUALS_TYPES) continue
            val rewritten = factory.createExpression("(__ktox_l == __ktox_r)") as org.jetbrains.kotlin.psi.KtParenthesizedExpression
            val comparison = rewritten.expression as KtBinaryExpression
            rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.Boolean")
            comparison.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.Boolean")
            val receiverNode = receiver.node
            val argumentNode = argument.node
            receiverNode.treeParent.removeChild(receiverNode)
            argumentNode.treeParent.removeChild(argumentNode)
            comparison.node.replaceChild(comparison.left!!.node, receiverNode)
            comparison.node.replaceChild(comparison.right!!.node, argumentNode)
            qualified.node.treeParent.replaceChild(qualified.node, rewritten.node)
        }
    }

    /** The types whose `equals` is not their `==`: a boxed number's compares its kind and bits. */
    private val VALUE_EQUALS_TYPES =
        setOf(
            "kotlin.Int", "kotlin.Long", "kotlin.Short", "kotlin.Byte", "kotlin.Double", "kotlin.Float", "kotlin.Char",
            "kotlin.Boolean", "kotlin.UInt", "kotlin.ULong", "kotlin.UShort", "kotlin.UByte",
        )

    private fun lowerMapKeyTests(file: KtFile) {
        fun written(
            target: KtExpression,
            text: String,
            key: KtExpression,
            map: KtExpression,
            answers: String = "kotlin.Boolean",
        ) {
            val rewritten = factory.createExpression(text)
            val keySlot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_l" }.single()
            val mapSlot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_r" }.single()
            // What the template wrote is typed before the operands go in: they bring the frontend's types with them.
            for (call in rewritten.collectDescendantsOfType<KtCallExpression>()) {
                call.putUserData(STDLIB_ELIGIBLE, true)
                call.putUserData(STANDARD_LIBRARY_CALLEE, true)
            }
            val composed =
                rewritten.collectDescendantsOfType<KtExpression> {
                    it is KtQualifiedExpression || it is org.jetbrains.kotlin.psi.KtParenthesizedExpression || it is org.jetbrains.kotlin.psi.KtPrefixExpression
                }
            for (node in composed + rewritten) node.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, answers)
            val keyNode = key.node
            val mapNode = map.node
            keyNode.treeParent.removeChild(keyNode)
            mapNode.treeParent.removeChild(mapNode)
            keySlot.node.treeParent.replaceChild(keySlot.node, keyNode)
            mapSlot.node.treeParent.replaceChild(mapSlot.node, mapNode)
            target.node.treeParent.replaceChild(target.node, rewritten.node)
        }

        fun plainRead(expression: KtExpression?): Boolean =
            when (expression) {
                is KtNameReferenceExpression, is KtThisExpression, is org.jetbrains.kotlin.psi.KtConstantExpression -> true
                is org.jetbrains.kotlin.psi.KtParenthesizedExpression -> plainRead(expression.expression)
                is KtDotQualifiedExpression -> plainRead(expression.receiverExpression) && expression.selectorExpression is KtNameReferenceExpression
                else -> false
            }

        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid) continue
            val token = binary.operationToken
            if (token != org.jetbrains.kotlin.lexer.KtTokens.IN_KEYWORD && token != org.jetbrains.kotlin.lexer.KtTokens.NOT_IN) continue
            if (!KtoxAnalysis.isMapKeyTest(binary.operationReference)) continue
            val key = binary.left ?: continue
            val map = binary.right ?: continue
            val test =
                if (plainRead(key) || plainRead(map)) {
                    "__ktox_r.containsKey(__ktox_l)"
                } else {
                    "__ktox_l.let { __ktox_key -> __ktox_r.containsKey(__ktox_key) }"
                }
            written(binary, if (token == org.jetbrains.kotlin.lexer.KtTokens.NOT_IN) "!$test" else test, key, map)
        }
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() != "contains" || !KtoxAnalysis.isMapKeyTest(callee)) continue
            val key = call.valueArguments.singleOrNull()?.getArgumentExpression() ?: continue
            val safe = qualified is KtSafeQualifiedExpression
            written(
                qualified,
                "__ktox_r${if (safe) "?." else "."}containsKey(__ktox_l)",
                key,
                qualified.receiverExpression,
                if (safe) "kotlin.Boolean?" else "kotlin.Boolean",
            )
        }
    }

    /**
     * Lowers a `+=` / `-=` the frontend resolved to the standard library's plusAssign / minusAssign on a MUTABLE
     * collection to the call it is (the parameter the frontend picked names the overload): `xs.add(x)`, `xs.addAll(ys)`,
     * `xs.remove(x)`, `xs.removeAll(ys)`, `m.putAll(other)`, `m.remove(k)`, and `m += k to v` is `m.put(k, v)`. The
     * operands move. A `+=` on a read-only `var` resolved to `plus` stays the reassignment it is. The targets guessed
     * from the value: `tags += "a"` on a member inside `apply` concatenated a string in JS and did not compile in C++.
     */
    private fun lowerCollectionCompoundAssignments(file: KtFile) {
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid) continue
            val token = binary.operationToken
            if (token != org.jetbrains.kotlin.lexer.KtTokens.PLUSEQ && token != org.jetbrains.kotlin.lexer.KtTokens.MINUSEQ) continue
            val fqn = KtoxAnalysis.resolvedCallableFqn(binary.operationReference) ?: continue
            if (fqn != "kotlin.collections.plusAssign" && fqn != "kotlin.collections.minusAssign") continue
            val parameter = KtoxAnalysis.operatorParameterName(binary) ?: continue
            val left = binary.left ?: continue
            val right = binary.right ?: continue
            val adding = fqn.endsWith("plusAssign")
            val pair = (right as? KtBinaryExpression)?.takeIf { it.operationReference.getReferencedName() == "to" }
            val text =
                when {
                    adding && parameter == "element" -> "__ktox_l.add(__ktox_r)"
                    adding && parameter == "elements" -> "__ktox_l.addAll(__ktox_r)"
                    !adding && parameter == "element" -> "__ktox_l.remove(__ktox_r)"
                    !adding && parameter == "elements" -> "__ktox_l.removeAll(__ktox_r)"
                    adding && parameter == "map" -> "__ktox_l.putAll(__ktox_r)"
                    !adding && parameter == "key" -> "__ktox_l.remove(__ktox_r)"
                    adding && parameter == "pair" && pair != null && pair.left != null && pair.right != null -> "__ktox_l.put(__ktox_k, __ktox_v)"
                    else -> continue
                }
            val rewritten = factory.createExpression(text) as KtDotQualifiedExpression
            fun moveInto(slotName: String, moved: KtExpression) {
                val slot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == slotName }.single()
                val node = moved.node
                node.treeParent.removeChild(node)
                slot.node.treeParent.replaceChild(slot.node, node)
            }
            // Through a type that does not say whether the collection is a list or a set, the member is the value's.
            if (KtoxAnalysis.isEitherCollection(left)) left.putUserData(EITHER_COLLECTION_TARGET, true)
            if (parameter == "elements" || parameter == "keys") {
                val walkedAsAList = KtoxAnalysis.isEitherCollection(right) || (KtoxAnalysis.isSetTyped(right) && !KtoxAnalysis.isSetTyped(left))
                if (walkedAsAList) right.putUserData(EITHER_COLLECTION_VALUE, true)
            }
            moveInto("__ktox_l", left)
            if (text.contains("__ktox_k")) {
                moveInto("__ktox_k", pair!!.left!!)
                moveInto("__ktox_v", pair.right!!)
            } else {
                moveInto("__ktox_r", right)
            }
            val call = rewritten.selectorExpression as KtCallExpression
            call.putUserData(STDLIB_ELIGIBLE, true)
            call.putUserData(STANDARD_LIBRARY_CALLEE, true)
            binary.node.treeParent.replaceChild(binary.node, rewritten.node)
        }
    }

    /**
     * Lowers every operator the frontend bound to an EXTENSION `operator fun` the program declares to the explicit call it
     * is ([KtoxAnalysis.programExtensionOperatorCallee]), its operands MOVED into the call and the call stamped with the
     * frontend's callee ([RESOLVED_CALLEE]), so the extension-call rewrite names it exactly as it names a written call of
     * the extension: `a + b` is `a.plus(b)`, `a in b` is `b.contains(a)`, `a < b` is `a.compareTo(b) < 0`, `-v` is
     * `v.unaryMinus()`, `a[i]` is `a.get(i)`, `a[i] = v` is `a.set(i, v)`, `v(1)` is `v.invoke(1)`, `bag += 5` is
     * `bag.plusAssign(5)` (or `x = x.plus(y)` for a `var` name), and a `c++` statement is `c = c.inc()`. No target had
     * them: each read the operator as its own.
     *
     * Refused, as no rewrite keeps Kotlin's meaning without evaluating something twice: an extension `inc` / `dec` used as
     * a VALUE or stepping anything but a local name, and an extension `plus` reassigned onto anything but a name.
     */
    private fun lowerExtensionOperators(file: KtFile) {
        val candidates =
            file.collectDescendantsOfType<KtExpression> {
                it is org.jetbrains.kotlin.psi.KtOperationExpression || it is org.jetbrains.kotlin.psi.KtArrayAccessExpression ||
                    it is KtCallExpression
            }
        // Innermost first: an operand that is itself an extension operator is rewritten before the expression holding it
        // moves it.
        for (expression in candidates.sortedByDescending { it.depthInTree() }) {
            if (!expression.isValid) continue
            val callee =
                KtoxAnalysis.programExtensionOperatorCallee(expression)
                    // An enum's `infix fun` is a function taking the entry too, and `a beats b` the call `a.beats(b)`.
                    ?: (expression as? KtBinaryExpression)?.let { KtoxAnalysis.programEnumInfixCallee(it) }
                    ?: continue
            val name = callee.declaration?.name ?: continue
            lowerExtensionOperator(expression, name, callee)
        }
    }

    /** Stamps [DEFAULT_TO_STRING] on every class in [file] no `toString` in its hierarchy overrides. */
    private fun stampDefaultToStrings(file: KtFile) {
        for (cls in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtClassOrObject>()) {
            if (!cls.isValid) continue
            KtoxAnalysis.defaultToStringName(cls)?.let { cls.putUserData(DEFAULT_TO_STRING, it) }
        }
    }

    /** Stamps [ELEMENT_DEEP_EQUALITY] on every element search over a list or a set of collections in [file]. */
    private fun stampElementDeepEqualities(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            val name = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: continue
            if (name != "contains" && name != "indexOf" && name != "lastIndexOf") continue
            val receiver = (call.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression === call }?.receiverExpression ?: continue
            receiver.resolveElementDeepEqualityHelper()?.let { call.putUserData(ELEMENT_DEEP_EQUALITY, it) }
        }
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid) continue
            val token = binary.operationToken
            if (token == org.jetbrains.kotlin.lexer.KtTokens.IN_KEYWORD || token == org.jetbrains.kotlin.lexer.KtTokens.NOT_IN) {
                binary.right?.resolveElementDeepEqualityHelper()?.let { binary.putUserData(ELEMENT_DEEP_EQUALITY, it) }
            }
            val named = (binary.operationReference as? org.jetbrains.kotlin.psi.KtOperationReferenceExpression)?.getReferencedName()
            if (token in ELEMENT_EQUALITY_OPERATORS || named in ELEMENT_EQUALITY_INFIXES) {
                for (value in listOfNotNull(binary.left, binary.right, binary)) stampDeepElements(value)
            }
        }
        // The values whose elements an operation compares: a call's receiver and what it answers, a set built bare.
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            val name = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: continue
            val qualified = (call.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression === call }
            when {
                qualified != null && name in ELEMENT_EQUALITY_MEMBERS -> {
                    stampDeepElements(qualified.receiverExpression)
                    stampDeepElements(qualified)
                }
                qualified == null && name in KotlinMetadata.SET_CONSTRUCTORS -> stampDeepElements(call)
            }
        }
        for (condition in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtWhenConditionInRange>()) {
            if (condition.isValid) condition.rangeExpression?.let { stampDeepElements(it) }
        }
    }

    /** [value]'s [ELEMENT_DEEP_EQUALITY], when it is a list or a set whose elements are themselves collections. */
    private fun stampDeepElements(value: KtExpression) {
        if (value.getUserData(ELEMENT_DEEP_EQUALITY) != null) return
        value.resolveElementDeepEqualityHelper()?.let { value.putUserData(ELEMENT_DEEP_EQUALITY, it) }
    }

    /** The members of a list or a set whose answer depends on which of its elements are EQUAL. */
    private val ELEMENT_EQUALITY_MEMBERS: Set<String> =
        setOf(
            "contains", "containsAll", "indexOf", "lastIndexOf", "remove", "removeAll", "retainAll", "add", "addAll",
            "minus", "minusElement", "plus", "plusElement", "distinct", "toSet", "toMutableSet", "toHashSet",
            "union", "intersect", "subtract",
        )

    /** The operators whose answer depends on which elements of a list or a set are EQUAL. */
    private val ELEMENT_EQUALITY_OPERATORS =
        setOf(
            org.jetbrains.kotlin.lexer.KtTokens.MINUS, org.jetbrains.kotlin.lexer.KtTokens.MINUSEQ,
            org.jetbrains.kotlin.lexer.KtTokens.PLUS, org.jetbrains.kotlin.lexer.KtTokens.PLUSEQ,
            org.jetbrains.kotlin.lexer.KtTokens.IN_KEYWORD, org.jetbrains.kotlin.lexer.KtTokens.NOT_IN,
        )

    /** The named infix calls whose answer depends on which elements are EQUAL. */
    private val ELEMENT_EQUALITY_INFIXES = setOf("union", "intersect", "subtract")

    /**
     * Stamps every Unit the program READS: the `Unit` object read as a value ([UNIT_OBJECT]), and an expression of type
     * Unit whose value something takes ([UNIT_VALUE], [unitValueIsTaken]). Kotlin's Unit is an object - it prints as
     * "kotlin.Unit" and equals itself - and a lua or JS function answering Unit returns nothing: `val u = log(); "" + u`
     * printed `null`, a list of such values was empty in lua, and `Unit` itself was an undefined name in JS. A Unit no
     * one reads (a statement, a branch of an `if` that is one) stays as it is; only where the value is taken does a
     * target make it. A name of type Unit other than the object is a variable, and holds what its writes were given.
     */
    private fun stampUnitValues(file: KtFile) {
        for (expression in file.collectDescendantsOfType<KtExpression>()) {
            if (!expression.isValid || !mayBeOfTypeUnit(expression)) continue
            if (expression is KtNameReferenceExpression) {
                if (expression.getReferencedName() != "Unit" || KtoxAnalysis.isUsedAsExpression(expression) == false) continue
                if (KtoxAnalysis.isUnitObject(expression)) expression.putUserData(UNIT_OBJECT, true)
                continue
            }
            if (!unitValueIsTaken(expression)) continue
            if (KtoxAnalysis.typeFqnOf(expression) != "kotlin.Unit") continue
            expression.putUserData(UNIT_VALUE, true)
        }
    }

    /**
     * Spells a java.util.Comparator combinator the frontend bound as Kotlin's own ([KtoxAnalysis.kotlinComparatorCombinatorOf]):
     * `cmp.thenComparing { a, b -> b.compareTo(a) }` is `cmp.thenComparator { ... }`, `thenComparing(other)` too,
     * `thenComparingInt { it.age }` is `thenBy { ... }`. On the JVM Kotlin's Comparator IS java.util.Comparator, so
     * code written there calls the JDK's members; no target has them, and they were refused
     * ([refuseJdkComparatorMember], which still refuses what has no Kotlin spelling). Each target renders Kotlin's.
     */
    private fun lowerJdkComparatorCombinators(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (!callee.getReferencedName().startsWith("thenComparing")) continue
            val kotlin = KtoxAnalysis.kotlinComparatorCombinatorOf(call) ?: continue
            callee.replace(factory.createSimpleName(kotlin))
        }
    }

    /**
     * Stamps every `sequence { }` / `iterator { }` builder the frontend bound to the standard library's
     * ([SEQUENCE_BUILDER]) and every `yield` / `yieldAll` it bound to SequenceScope's ([SEQUENCE_YIELD]). Every target
     * refused them as standard-library functions with no lowering; a builder's block runs a step at a time, and only
     * the target's own suspension can run it so.
     */
    private fun stampSequenceBuilders(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            when (callee.getReferencedName()) {
                "sequence", "iterator" -> {
                    val kind =
                        when (KtoxAnalysis.resolvedCallableFqn(callee)) {
                            "kotlin.sequences.sequence" -> "sequence"
                            "kotlin.sequences.iterator" -> "iterator"
                            else -> continue
                        }
                    val block = call.lambdaArguments.singleOrNull()?.getLambdaExpression() ?: continue
                    call.putUserData(SEQUENCE_BUILDER, kind)
                    block.putUserData(SEQUENCE_BUILDER_BLOCK, true)
                }
                "yield", "yieldAll" ->
                    when (KtoxAnalysis.resolvedCallableFqn(callee)) {
                        "kotlin.sequences.SequenceScope.yield" -> call.putUserData(SEQUENCE_YIELD, "yield")
                        "kotlin.sequences.SequenceScope.yieldAll" -> call.putUserData(SEQUENCE_YIELD, "yieldAll")
                    }
            }
        }
    }

    /**
     * Writes a `forEach`, a `forEachIndexed` or a `repeat` whose lambda YIELDS from a builder as the loop Kotlin inlines
     * it to - `xs.forEach { yield(it) }` is `for (it in xs) { yield(it) }` - so the yield stands in the builder's block
     * itself, where a target with lexical suspension (a JS generator) can yield. Kotlin allows a yield inside an inline
     * lambda; JS has no yield inside a function of its own. A lambda a labelled `return` leaves is left as it is. Then
     * stamps each yield still inside a function of its own within its block ([SEQUENCE_YIELD_NESTED]).
     */
    private fun lowerYieldingInlineLambdas(file: KtFile) {
        val loops =
            mapOf(
                "kotlin.collections.forEach" to "forEach", "kotlin.sequences.forEach" to "forEach",
                "kotlin.collections.forEachIndexed" to "forEachIndexed", "kotlin.sequences.forEachIndexed" to "forEachIndexed",
                "kotlin.repeat" to "repeat",
            )
        val calls = file.collectDescendantsOfType<KtCallExpression> { it.getUserData(SEQUENCE_YIELD) != null }
        if (calls.isEmpty()) return
        for (call in file.collectDescendantsOfType<KtCallExpression>().sortedByDescending { it.depthInTree() }) {
            if (!call.isValid) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val kind = loops[KtoxAnalysis.resolvedCallableFqn(callee) ?: continue] ?: continue
            val lambda = call.lambdaArguments.singleOrNull()?.getLambdaExpression() ?: continue
            if (lambda.collectDescendantsOfType<KtCallExpression> { it.getUserData(SEQUENCE_YIELD) != null }.isEmpty()) continue
            if (lambda.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtReturnExpression>().any { it.getLabelName() != null }) continue
            val statement = (call.parent as? KtDotQualifiedExpression)?.takeIf { it.selectorExpression === call } ?: call
            if (statement.parent !is org.jetbrains.kotlin.psi.KtBlockExpression) continue
            val parameters = lambda.valueParameters
            val loopHead =
                when (kind) {
                    "forEach" -> "for (${parameters.singleOrNull()?.text ?: "it"} in __ktox_r) {\n}"
                    "forEachIndexed" -> {
                        if (parameters.size != 2) continue
                        "for ((${parameters[0].text}, ${parameters[1].text}) in __ktox_r.withIndex()) {\n}"
                    }
                    else -> "for (${parameters.singleOrNull()?.text ?: "it"} in 0 until __ktox_r) {\n}"
                }
            val source =
                when (kind) {
                    "repeat" -> call.valueArgumentList?.arguments?.singleOrNull()?.getArgumentExpression()
                    else -> (statement as? KtDotQualifiedExpression)?.receiverExpression
                } ?: continue
            val loop = factory.createExpression(loopHead) as? org.jetbrains.kotlin.psi.KtForExpression ?: continue
            val slot = loop.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_r" }.single()
            val sourceNode = source.node
            sourceNode.treeParent.removeChild(sourceNode)
            slot.node.treeParent.replaceChild(slot.node, sourceNode)
            val loopBody = loop.body as org.jetbrains.kotlin.psi.KtBlockExpression
            val closing = loopBody.rBrace ?: continue
            for (moved in lambda.bodyExpression?.statements.orEmpty()) {
                val node = moved.node
                node.treeParent.removeChild(node)
                loopBody.node.addChild(node, closing.node)
                loopBody.node.addChild(factory.createNewLine().node, closing.node)
            }
            statement.node.treeParent.replaceChild(statement.node, loop.node)
        }
        for (call in file.collectDescendantsOfType<KtCallExpression> { it.getUserData(SEQUENCE_YIELD) != null }) {
            var current: PsiElement? = call.parent
            while (current != null) {
                if (current is org.jetbrains.kotlin.psi.KtLambdaExpression) {
                    if (current.getUserData(SEQUENCE_BUILDER_BLOCK) != true) call.putUserData(SEQUENCE_YIELD_NESTED, true)
                    break
                }
                if (current is KtNamedFunction || current is org.jetbrains.kotlin.psi.KtObjectLiteralExpression) {
                    call.putUserData(SEQUENCE_YIELD_NESTED, true)
                    break
                }
                current = current.parent
            }
        }
    }

    /**
     * Stamps every `java.util.TreeMap` / `TreeSet` construction with what it builds ([SORTED_CONSTRUCTION]). Neither
     * class exists in a target, and the emitters read a collection constructor's one argument by its SPELLING - a
     * literal is a capacity, anything else a source to copy - which made `TreeSet(compareBy { it.length })` a set
     * HOLDING the comparator in lua, and `TreeMap(cmp)` an undefined name in JS. Which overload it is only the frontend
     * can say.
     */
    private fun stampSortedConstructions(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            val callee = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: continue
            if (callee != "TreeMap" && callee != "TreeSet") continue
            KtoxAnalysis.sortedConstructionOf(call)?.let { call.putUserData(SORTED_CONSTRUCTION, it) }
        }
    }

    /** Whether [expression] is of a shape that can answer Unit at all: a literal, a lambda or a reference never does. */
    private fun mayBeOfTypeUnit(expression: KtExpression): Boolean =
        expression !is org.jetbrains.kotlin.psi.KtConstantExpression &&
            expression !is org.jetbrains.kotlin.psi.KtStringTemplateExpression &&
            expression !is org.jetbrains.kotlin.psi.KtLambdaExpression &&
            expression !is KtThisExpression &&
            expression !is org.jetbrains.kotlin.psi.KtCallableReferenceExpression &&
            expression !is org.jetbrains.kotlin.psi.KtClassLiteralExpression &&
            expression !is org.jetbrains.kotlin.psi.KtObjectLiteralExpression &&
            expression !is org.jetbrains.kotlin.psi.KtBlockExpression &&
            expression !is org.jetbrains.kotlin.psi.KtOperationReferenceExpression

    /**
     * Whether the value of [expression] is TAKEN where it stands: a local's or a property's initializer, an argument, a
     * read operand (an assignment's right side, `==`, `+`, a named infix call), a receiver, a template's entry, the
     * operand of `as` and `is`, what a function answering a value returns (by `return` or as its expression body), and
     * the last expression of a lambda whose result its caller holds ([KtoxAnalysis.lambdaResultIsRead]). A branch of
     * an `if` or a `when`, a block's last statement and the like forward their value to their parent, which answers
     * for it.
     */
    private fun unitValueIsTaken(expression: KtExpression): Boolean =
        when (val parent = expression.parent) {
            is KtProperty -> parent.initializer === expression
            is org.jetbrains.kotlin.psi.KtValueArgument -> true
            is KtBinaryExpression -> {
                val token = parent.operationToken
                when {
                    token == org.jetbrains.kotlin.lexer.KtTokens.EQ -> parent.right === expression
                    token in UNIT_READING_OPERATORS -> true
                    parent.operationReference.operationSignTokenType == null -> true
                    else -> false
                }
            }
            is KtQualifiedExpression -> parent.receiverExpression === expression
            is org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression -> true
            is org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS -> parent.left === expression
            is org.jetbrains.kotlin.psi.KtIsExpression -> parent.leftHandSide === expression
            is org.jetbrains.kotlin.psi.KtReturnExpression ->
                parent.getLabelName() == null &&
                    org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                        .getParentOfType(parent, KtNamedFunction::class.java, org.jetbrains.kotlin.psi.KtPropertyAccessor::class.java)
                        ?.let { KtoxAnalysis.answersAValue(it as org.jetbrains.kotlin.psi.KtDeclarationWithBody) } == true
            is org.jetbrains.kotlin.psi.KtDeclarationWithBody ->
                parent !is org.jetbrains.kotlin.psi.KtFunctionLiteral && parent.bodyExpression === expression &&
                    KtoxAnalysis.answersAValue(parent) == true
            is org.jetbrains.kotlin.psi.KtBlockExpression -> {
                val literal = parent.parent as? org.jetbrains.kotlin.psi.KtFunctionLiteral
                val lambda = literal?.parent as? org.jetbrains.kotlin.psi.KtLambdaExpression
                lambda != null && parent.statements.lastOrNull() === expression && KtoxAnalysis.lambdaResultIsRead(lambda)
            }
            else -> false
        }

    /** The operators whose operands are values the operation reads (an assignment's right side is answered apart). */
    private val UNIT_READING_OPERATORS =
        setOf(
            org.jetbrains.kotlin.lexer.KtTokens.EQEQ,
            org.jetbrains.kotlin.lexer.KtTokens.EXCLEQ,
            org.jetbrains.kotlin.lexer.KtTokens.EQEQEQ,
            org.jetbrains.kotlin.lexer.KtTokens.EXCLEQEQEQ,
            org.jetbrains.kotlin.lexer.KtTokens.PLUS,
        )

    /**
     * Removes every `Unit` whose value nothing reads: Kotlin's explicit no-op (`null -> Unit`, a body ending in `Unit`). A
     * bare name is no statement in lua (the module did not load, pocket2 KTOX-ISSUES #261) and a ReferenceError in JS,
     * which declares no `Unit`. A branch's body becomes an empty block; a statement of a block goes.
     */
    private fun lowerUnitStatements(file: KtFile) {
        for (ref in file.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "Unit" }) {
            if (!ref.isValid) continue
            val parent = ref.parent
            if (parent is KtQualifiedExpression || parent is KtCallExpression) continue
            if (KtoxAnalysis.typeFqnOf(ref) != "kotlin.Unit") continue
            if (KtoxAnalysis.isUsedAsExpression(ref) != false) continue
            when (parent) {
                is org.jetbrains.kotlin.psi.KtBlockExpression -> parent.node.removeChild(ref.node)
                is org.jetbrains.kotlin.psi.KtWhenEntry, is org.jetbrains.kotlin.psi.KtContainerNodeForControlStructureBody ->
                    ref.node.treeParent.replaceChild(ref.node, factory.createEmptyBody().node)
                else -> {}
            }
        }
    }

    /**
     * Lowers every indexed read `a[i, j]` and plain write `a[i, j] = v` the frontend bound to a PROGRAM member
     * `operator fun get` / `set` ([KtoxAnalysis.programMemberIndexOperatorCallee]) to the member call it is, `a.get(i, j)`
     * and `a.set(i, j, v)`: the operands moved in, the call stamped with the frontend's callee. lua took `g[1, 0]` for the
     * operator only when the class's simple name matched the type the frontend gave - which it does not in a file with a
     * package, the file every consumer writes - and read `g[1][0]` otherwise. A compound assignment and a step keep their
     * own route, which evaluates the receiver and the index once.
     */
    private fun lowerMemberIndexOperators(file: KtFile) {
        val accesses = file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtArrayAccessExpression>()
        for (access in accesses.sortedByDescending { it.depthInTree() }) {
            if (!access.isValid) continue
            val parent = access.parent
            // A compound assignment's target (`a[i] += 1`) keeps its own route; an operand of any other operator is a read.
            if (parent is KtBinaryExpression && parent.left === access && parent.operationToken in org.jetbrains.kotlin.lexer.KtTokens.AUGMENTED_ASSIGNMENTS) continue
            if (parent is org.jetbrains.kotlin.psi.KtUnaryExpression) {
                val token = parent.operationToken
                if (token == org.jetbrains.kotlin.lexer.KtTokens.PLUSPLUS || token == org.jetbrains.kotlin.lexer.KtTokens.MINUSMINUS) continue
            }
            val callee = KtoxAnalysis.programMemberIndexOperatorCallee(access) ?: continue
            val name = callee.declaration?.name ?: continue
            lowerExtensionOperator(access, name, callee)
        }
    }

    /**
     * Lowers each val [KtProperty.isDeferredLoadTimeVal] names to `val X by lazy { ... }` IN PLACE: the `= value` goes and
     * the delegate takes the value node itself (moved, so the frontend still types it), so the property keeps everything
     * the emitters read off it.
     */
    private fun lowerDeferredLoadTimeVals(file: KtFile) {
        for (property in file.collectDescendantsOfType<KtProperty>()) {
            if (!property.isValid || !property.isDeferredLoadTimeVal()) continue
            val value = property.initializer ?: continue
            val template = factory.createProperty("val __ktox_deferred by lazy { __ktox_value }")
            val delegate = template.delegate ?: continue
            val slot = delegate.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_value" }.single()
            property.equalsToken?.let { eq -> eq.node.treeParent.removeChild(eq.node) }
            val valueNode = value.node
            valueNode.treeParent.removeChild(valueNode)
            slot.node.treeParent.replaceChild(slot.node, valueNode)
            // After the name (or the type): `val X by lazy { value }`.
            property.node.addChild(factory.createWhiteSpace().node, null)
            insertMoved(property, delegate, null)
            property.putUserData(DEFERRED_LOAD_TIME_VAL, true)
        }
    }

    /** Stamps each `by lazy` property with no declared type with the type its value has ([LAZY_VALUE_TYPE]). */
    private fun stampLazyValueTypes(file: KtFile) {
        for (property in file.collectDescendantsOfType<KtProperty>()) {
            if (!property.isValid || property.typeReference != null || !property.isLazyDelegate()) continue
            val body = property.lazyDelegateBody() ?: continue
            val value = (body as? org.jetbrains.kotlin.psi.KtBlockExpression)?.statements?.lastOrNull() ?: body
            KtoxAnalysis.expressionTypeText(value)?.let { property.putUserData(LAZY_VALUE_TYPE, it) }
        }
    }

    private val EXTENSION_COMPARISONS =
        setOf(
            org.jetbrains.kotlin.lexer.KtTokens.LT,
            org.jetbrains.kotlin.lexer.KtTokens.GT,
            org.jetbrains.kotlin.lexer.KtTokens.LTEQ,
            org.jetbrains.kotlin.lexer.KtTokens.GTEQ,
        )

    private fun PsiElement.depthInTree(): Int {
        var depth = 0
        var current: PsiElement? = parent
        while (current != null) {
            depth++
            current = current.parent
        }
        return depth
    }

    /** Rewrites one [expression] bound to the extension operator [name] (see [lowerExtensionOperators]). */
    private fun lowerExtensionOperator(
        expression: KtExpression,
        name: String,
        callee: ResolvedCallee,
    ) {
        val operands = mutableListOf<KtExpression>()
        val text: String =
            when (expression) {
                is org.jetbrains.kotlin.psi.KtPrefixExpression -> {
                    val base = expression.baseExpression ?: return
                    val token = expression.operationToken
                    if (token == org.jetbrains.kotlin.lexer.KtTokens.PLUSPLUS || token == org.jetbrains.kotlin.lexer.KtTokens.MINUSMINUS) {
                        return lowerExtensionStep(expression, base, name, callee)
                    }
                    operands += base
                    "__ktox_o0.$name()"
                }
                is org.jetbrains.kotlin.psi.KtPostfixExpression -> {
                    val base = expression.baseExpression ?: return
                    return lowerExtensionStep(expression, base, name, callee)
                }
                is KtBinaryExpression -> {
                    val left = expression.left ?: return
                    val right = expression.right ?: return
                    val token = expression.operationToken
                    when {
                        token == org.jetbrains.kotlin.lexer.KtTokens.IN_KEYWORD || token == org.jetbrains.kotlin.lexer.KtTokens.NOT_IN -> {
                            operands += right
                            operands += left
                            (if (token == org.jetbrains.kotlin.lexer.KtTokens.NOT_IN) "!" else "") + "__ktox_o0.$name(__ktox_o1)"
                        }
                        token in EXTENSION_COMPARISONS && name == "compareTo" -> {
                            operands += left
                            operands += right
                            "__ktox_o0.compareTo(__ktox_o1) ${expression.operationReference.text} 0"
                        }
                        token in org.jetbrains.kotlin.lexer.KtTokens.AUGMENTED_ASSIGNMENTS && name.endsWith("Assign") -> {
                            operands += left
                            operands += right
                            "__ktox_o0.$name(__ktox_o1)"
                        }
                        token in org.jetbrains.kotlin.lexer.KtTokens.AUGMENTED_ASSIGNMENTS -> {
                            // `x += y` bound to an extension `plus`: `x = x.plus(y)`, for a name only.
                            val target = left as? KtNameReferenceExpression
                                ?: throw KtoxUnsupportedException(
                                    "ktox: the extension operator '$name' reassigned onto '${left.text}' " +
                                        "(${KtoxUnsupportedException.locationOf(expression)}) would evaluate it twice - assign the " +
                                        "result to a local first.",
                                )
                            operands += right
                            "${target.getReferencedName()} = ${target.getReferencedName()}.$name(__ktox_o0)"
                        }
                        else -> {
                            operands += left
                            operands += right
                            "__ktox_o0.$name(__ktox_o1)"
                        }
                    }
                }
                is org.jetbrains.kotlin.psi.KtArrayAccessExpression -> {
                    val array = expression.arrayExpression ?: return
                    val assignment = expression.parent as? KtBinaryExpression
                    if (name == "set" && assignment != null && assignment.left === expression) {
                        val value = assignment.right ?: return
                        operands += array
                        operands += expression.indexExpressions
                        operands += value
                        val args = (1 until operands.size).joinToString(", ") { "__ktox_o$it" }
                        return replaceWithExtensionCall(assignment, "__ktox_o0.set($args)", operands, callee, typed = null)
                    }
                    operands += array
                    operands += expression.indexExpressions
                    val args = (1 until operands.size).joinToString(", ") { "__ktox_o$it" }
                    "__ktox_o0.$name($args)"
                }
                is KtCallExpression -> {
                    // `v(1)` through an extension invoke: the value called is the receiver.
                    val value = expression.calleeExpression ?: return
                    val arguments = expression.valueArguments.mapNotNull { it.getArgumentExpression() }
                    if (arguments.size != expression.valueArguments.size) return
                    // `owner.v(1)`: the value called is `owner.v`, and the call is the whole qualified expression.
                    val qualified = (expression.parent as? KtDotQualifiedExpression)?.takeIf { it.selectorExpression === expression }
                    if (qualified != null) {
                        val called = factory.createExpression("__ktox_r.__ktox_c") as KtDotQualifiedExpression
                        KtoxAnalysis.typeFqnOf(value)?.let { called.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
                        val typed = KtoxAnalysis.typeFqnOf(qualified)
                        for ((slot, moved) in listOf(called.receiverExpression to qualified.receiverExpression, called.selectorExpression!! to value)) {
                            val node = moved.node
                            node.treeParent.removeChild(node)
                            slot.node.treeParent.replaceChild(slot.node, node)
                        }
                        val holder = factory.createExpression("__ktox_o0.invoke(${arguments.indices.joinToString(", ") { "__ktox_o${it + 1}" }})")
                        val slot = holder.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_o0" }.single()
                        slot.node.treeParent.replaceChild(slot.node, called.node)
                        val rewritten = holder as KtDotQualifiedExpression
                        for ((i, argument) in arguments.withIndex()) {
                            val argumentSlot =
                                rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_o${i + 1}" }.single()
                            val node = argument.node
                            node.treeParent.removeChild(node)
                            argumentSlot.node.treeParent.replaceChild(argumentSlot.node, node)
                        }
                        (rewritten.selectorExpression as KtCallExpression).putUserData(RESOLVED_CALLEE, callee)
                        typed?.let { rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
                        qualified.node.treeParent.replaceChild(qualified.node, rewritten.node)
                        return
                    }
                    operands += value
                    operands += arguments
                    val args = (1 until operands.size).joinToString(", ") { "__ktox_o$it" }
                    "__ktox_o0.invoke($args)"
                }
                else -> return
            }
        replaceWithExtensionCall(expression, text, operands, callee, typed = KtoxAnalysis.typeFqnOf(expression))
    }

    /**
     * An extension `inc` / `dec` on a local NAME, as a statement: `c = c.inc()`. Its value (`val d = c++`) would need the
     * old and the new value at once - refused, as is a step of anything but a name.
     */
    private fun lowerExtensionStep(
        expression: org.jetbrains.kotlin.psi.KtUnaryExpression,
        base: KtExpression,
        name: String,
        callee: ResolvedCallee,
    ) {
        val target = base as? KtNameReferenceExpression
        if (target == null || expression.parent !is org.jetbrains.kotlin.psi.KtBlockExpression) {
            throw KtoxUnsupportedException(
                "ktox: the extension operator '$name' as a value, or on '${base.text}' " +
                    "(${KtoxUnsupportedException.locationOf(expression)}), would read its operand twice - write " +
                    "`x = x.$name()` as a statement.",
            )
        }
        val spelled = target.getReferencedName()
        replaceWithExtensionCall(expression, "$spelled = $spelled.$name()", emptyList(), callee, typed = null)
    }

    /**
     * Replaces [original] with [text], each `__ktox_oN` placeholder taking the moved [operands] node N, and stamps the one
     * call to the extension with [callee] (and the whole with the type [typed], when there is one).
     */
    private fun replaceWithExtensionCall(
        original: KtExpression,
        text: String,
        operands: List<KtExpression>,
        callee: ResolvedCallee,
        typed: String?,
    ) {
        val rewritten = factory.createExpression(text)
        for ((i, operand) in operands.withIndex()) {
            val slot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_o$i" }.single()
            val node = operand.node
            node.treeParent.removeChild(node)
            slot.node.treeParent.replaceChild(slot.node, node)
        }
        val name = callee.declaration?.name
        val call =
            rewritten.collectDescendantsOfType<KtCallExpression> {
                (it.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() == name && it.parent is KtQualifiedExpression
            }.last()
        call.putUserData(RESOLVED_CALLEE, callee)
        typed?.let { rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
        original.node.treeParent.replaceChild(original.node, rewritten.node)
    }

    /**
     * Lowers `enumValueOf<E>(name)`, `enumValues<E>()` and `enumEntries<E>()` over a CONCRETE program enum to the enum's
     * own `E.valueOf(name)`, `E.values()` and `E.entries`, which every target has. No target had the reified functions.
     */
    private fun lowerReifiedEnumFunctions(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            if ((call.parent as? KtQualifiedExpression)?.selectorExpression === call) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val name = callee.getReferencedName()
            if (name != "enumValueOf" && name != "enumValues" && name != "enumEntries") continue
            val fqn = KtoxAnalysis.resolvedCallableFqn(callee) ?: continue
            if (fqn != "kotlin.$name" && fqn != "kotlin.enums.$name") continue
            val typeText = call.typeArguments.singleOrNull()?.typeReference?.text ?: continue
            // Over the enclosing function's own reified parameter, the enum is the descriptor the function was given
            // for it, which is the enum itself: its statics are called on that.
            val parameter = reifiedParameterAt(call, typeText)
            if (parameter != null) {
                if (name == "enumValueOf" && call.valueArguments.size != 1) continue
                call.putUserData(SOURCE_CALLEE_NAME, name)
                call.putUserData(DOTTED_NATIVE_CALLEE, "$parameter.${if (name == "enumValueOf") "valueOf" else "values"}")
                call.putUserData(DECLARED_MEMBER_CALL, true)
                call.typeArgumentList?.let { call.node.removeChild(it.node) }
                continue
            }
            val enum = resolution.resolveSymbols(typeText.substringAfterLast('.')).filterIsInstance<KtClass>().firstOrNull { it.isEnum() } ?: continue
            val enumName = enum.name ?: continue
            val text =
                when (name) {
                    "enumValueOf" -> if (call.valueArguments.size == 1) "$enumName.valueOf(__ktox_n)" else continue
                    "enumValues" -> "$enumName.values()"
                    else -> "$enumName.entries"
                }
            val rewritten = factory.createExpression(text)
            if (name == "enumValueOf") {
                val slot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_n" }.single()
                val argument = call.valueArguments.single().getArgumentExpression() ?: continue
                val node = argument.node
                node.treeParent.removeChild(node)
                slot.node.treeParent.replaceChild(slot.node, node)
            }
            KtoxAnalysis.typeFqnOf(call)?.let { rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            call.node.treeParent.replaceChild(call.node, rewritten.node)
        }
    }

    private val BUILD_COLLECTION_FACTORIES: Map<String, String> =
        mapOf("buildList" to "mutableListOf", "buildSet" to "mutableSetOf", "buildMap" to "mutableMapOf")

    /**
     * Rewrites `xs.joinTo(buffer, ...)` to `buffer.append(xs.joinToString(...))`: the same text appended to the same
     * buffer, which the call answers, and a joinToString every target renders - its arguments move over as written,
     * names and trailing transform included (after the buffer, joinTo's parameters ARE joinToString's). lua treated the
     * buffer as a list of strings and read a named `prefix` as the separator; JS and C++ had no lowering at all.
     */
    private fun lowerJoinTo(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() != "joinTo") continue
            val fqn = KtoxAnalysis.resolvedCallableFqn(callee) ?: continue
            if (fqn != "kotlin.collections.joinTo" && fqn != "kotlin.sequences.joinTo") continue
            val arguments = call.valueArgumentList?.arguments.orEmpty()
            val buffer =
                arguments.firstOrNull { it.getArgumentName()?.asName?.asString() == "buffer" }
                    ?: arguments.firstOrNull { !it.isNamed() }
                    ?: continue
            val bufferExpression = buffer.getArgumentExpression() ?: continue
            val bufferType = KtoxAnalysis.typeFqnOf(bufferExpression)?.removeSuffix("?") ?: continue
            if (bufferType !in KotlinMetadata.STRING_BUILDER_FQNS) continue
            val rest = arguments.filter { it !== buffer }
            if (rest.any { it.getArgumentExpression() == null }) continue
            val restText = rest.mapIndexed { i, argument -> (argument.getArgumentName()?.asName?.asString()?.let { "$it = " } ?: "") + "__ktox_j$i" }
            val lambda = call.lambdaArguments.firstOrNull()?.getLambdaExpression()
            val text = "__ktox_buf.append(__ktox_xs.joinToString(${restText.joinToString(", ")})${if (lambda != null) " {}" else ""})"
            val rewritten = factory.createExpression(text) as KtDotQualifiedExpression
            val answered = KtoxAnalysis.typeFqnOf(qualified)
            fun moveInto(slotName: String, moved: KtExpression) {
                val slot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == slotName }.single()
                val node = moved.node
                node.treeParent.removeChild(node)
                slot.node.treeParent.replaceChild(slot.node, node)
            }
            moveInto("__ktox_xs", qualified.receiverExpression)
            moveInto("__ktox_buf", bufferExpression)
            rest.forEachIndexed { i, argument -> moveInto("__ktox_j$i", argument.getArgumentExpression()!!) }
            if (lambda != null) {
                val slot = rewritten.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtLambdaExpression>().single()
                val node = lambda.node
                node.treeParent.removeChild(node)
                slot.node.treeParent.replaceChild(slot.node, node)
            }
            val append = rewritten.selectorExpression as KtCallExpression
            append.putUserData(STANDARD_LIBRARY_CALLEE, true)
            append.putUserData(RUNTIME_CLASS_MEMBER, true)
            val joined = rewritten.collectDescendantsOfType<KtCallExpression> { (it.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() == "joinToString" }.single()
            joined.putUserData(STANDARD_LIBRARY_CALLEE, true)
            joined.putUserData(STDLIB_ELIGIBLE, true)
            (joined.parent as? KtExpression)?.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.String")
            answered?.let { rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            qualified.node.treeParent.replaceChild(qualified.node, rewritten.node)
        }
    }

    /**
     * Stamps `v in a..b` / `v !in ...` over numbers or Chars ([RANGE_MEMBERSHIP]) - a range written in place, its infix
     * the standard library's - with the range's kind, for the targets to render as the two comparisons it is. A value
     * that is not a plain name or a constant is moved into `v.let { __ktox_v -> __ktox_v in a..b }` first, so it is
     * evaluated once, before the bounds, as Kotlin evaluates it.
     */
    private fun lowerRangeMembership(file: KtFile) {
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid) continue
            val op = binary.operationToken
            if (op != org.jetbrains.kotlin.lexer.KtTokens.IN_KEYWORD && op != org.jetbrains.kotlin.lexer.KtTokens.NOT_IN) continue
            val value = binary.left ?: continue
            val range = org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(binary.right ?: continue) as? KtBinaryExpression ?: continue
            val kind = rangeMembershipKind(range) ?: continue
            val low = range.left ?: continue
            range.right ?: continue
            val boundType = KtoxAnalysis.typeFqnOf(low)?.removeSuffix("?") ?: continue
            if (boundType !in KotlinMetadata.NUMERIC_TYPE_FQNS && boundType != "kotlin.Char") continue
            val valueType = KtoxAnalysis.typeFqnOf(value) ?: continue
            if (valueType.endsWith("?")) continue
            if (valueType !in KotlinMetadata.NUMERIC_TYPE_FQNS && valueType != "kotlin.Char") continue
            // The `in` itself must be the standard library's contains on the range.
            val contains = KtoxAnalysis.resolvedInfixCallee(binary)
            if (contains != null && !KtoxAnalysis.infixResolvesToStandardLibrary(binary)) continue
            // Written twice by the targets: only a constant, or a name bound to a local or a parameter, reads the same.
            val plain =
                value is org.jetbrains.kotlin.psi.KtConstantExpression ||
                    (value as? KtNameReferenceExpression)?.let { name ->
                        when (val declaration = KtoxAnalysis.declarationOfReference(name)) {
                            is org.jetbrains.kotlin.psi.KtParameter -> true
                            is KtProperty -> declaration.isLocal && declaration.delegate == null
                            else -> false
                        }
                    } == true
            if (plain) {
                binary.putUserData(RANGE_MEMBERSHIP, kind)
                continue
            }
            val negated = op == org.jetbrains.kotlin.lexer.KtTokens.NOT_IN
            val rewritten =
                factory.createExpression("__ktox_value.let { __ktox_v -> __ktox_v ${if (negated) "!in" else "in"} __ktox_range }")
                    as KtDotQualifiedExpression
            val valueSlot = rewritten.receiverExpression
            val rangeSlot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_range" }.single()
            val inner = rewritten.collectDescendantsOfType<KtBinaryExpression>().single()
            val valueNode = value.node
            val rangeNode = binary.right!!.node
            valueNode.treeParent.removeChild(valueNode)
            rangeNode.treeParent.removeChild(rangeNode)
            valueSlot.node.treeParent.replaceChild(valueSlot.node, valueNode)
            rangeSlot.node.treeParent.replaceChild(rangeSlot.node, rangeNode)
            inner.putUserData(RANGE_MEMBERSHIP, kind)
            inner.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.Boolean")
            (rewritten.selectorExpression as? KtCallExpression)?.putUserData(STDLIB_ELIGIBLE, true)
            rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.Boolean")
            binary.node.treeParent.replaceChild(binary.node, rewritten.node)
        }
    }

    /** The kind of range [range] writes in place ([RANGE_MEMBERSHIP]), or null for any other expression. */
    private fun rangeMembershipKind(range: KtBinaryExpression): String? {
        val token = range.operationToken
        if (token == org.jetbrains.kotlin.lexer.KtTokens.RANGE) return "closed"
        if (token == org.jetbrains.kotlin.lexer.KtTokens.RANGE_UNTIL) return "until"
        if (token != org.jetbrains.kotlin.lexer.KtTokens.IDENTIFIER) return null
        val kind =
            when (range.operationReference.getReferencedName()) {
                "rangeTo" -> "closed"
                "until", "rangeUntil" -> "until"
                "downTo" -> "downTo"
                else -> return null
            }
        return kind.takeIf { KtoxAnalysis.infixResolvesToStandardLibrary(range) }
    }

    /**
     * Rewrites a constructor reference (`::Pt`) to the lambda it is, `{ __ktox_c0: Int, __ktox_c1: Int -> Pt(__ktox_c0,
     * __ktox_c1) }`: a function value every target renders, calling the constructor the way a person writes it. lua and
     * JS called a method `Pt` on `self` / `this`, and C++ captured a `this` it has not got. A reference whose arity
     * leaves defaults or a vararg to fill keeps its form.
     */
    private fun rewriteConstructorReferences(file: KtFile) {
        for (ref in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtCallableReferenceExpression>()) {
            if (!ref.isValid || ref.receiverExpression != null) continue
            val target = KtoxAnalysis.referenceTargetOfReference(ref) ?: continue
            if (!target.isConstructor || target.varargElementTypeFqn != null) continue
            if (target.callArity != target.valueParameterTypeFqns.size) continue
            val className = ref.callableReference.getReferencedName()
            val params =
                target.valueParameterTypeFqns.mapIndexed { i, fqn ->
                    // A type parameter (no package) is left to the expected type.
                    if (fqn == null || '.' !in fqn) "__ktox_c$i" else "__ktox_c$i: ${fqn.substringAfterLast('.')}"
                }
            val args = target.valueParameterTypeFqns.indices.joinToString(", ") { "__ktox_c$it" }
            val text = if (params.isEmpty()) "{ $className() }" else "{ ${params.joinToString(", ")} -> $className($args) }"
            val lambda = factory.createExpression(text) as? org.jetbrains.kotlin.psi.KtLambdaExpression ?: continue
            ref.node.treeParent.replaceChild(ref.node, lambda.node)
        }
    }

    /**
     * An enum's getter-only BODY property - `val gravity: Double get() = G * mass / (radius * radius)` - becomes what a
     * person writes by hand: an extension property on the enum, `val Planet.gravity: Double get() = ...`, after the
     * top-level declaration the enum sits in. An entry is a bare value at runtime, so the member had nowhere to live,
     * and all three targets refused the enum.
     *
     * The ORIGINAL node moves, as [lowerEnumMemberFunctions] moves a function: its body keeps the frontend's analysis
     * (a fresh declaration holding it was fatal - the analyzer answers nothing inside a declaration it never saw).
     * Before it moves, every bare read reaching the entry through the implicit `this` is spelled `this.x`, in its own
     * getter and wherever the enum reads it bare. The frontend bound every read as a MEMBER's; the resolver gives them
     * the extension's free getter ([enumOfGetterProperty]).
     */
    private fun lowerEnumGetterProperties(file: KtFile) {
        for (enum in file.collectDescendantsOfType<KtClass> { it.isEnum() }) {
            val enumName = enum.name ?: continue
            val enumFqn = enum.fqName?.asString() ?: enumName
            // While the enum's members are still in it: they are what says which defaults it does not take.
            stampDefaultsAnEnumTakes(enum)
            // A constructor property that overrides a supertype's is read through the supertype by its accessor.
            // So is one the enum's body stores; a `var` is written through its setter.
            val storedOverrides: List<org.jetbrains.kotlin.psi.KtCallableDeclaration> =
                enum.primaryConstructorParameters.filter { it.hasValOrVar() } +
                    enum.body?.declarations.orEmpty().filterIsInstance<KtProperty>().filter { isStoredEnumProperty(it) }
            val overriding =
                storedOverrides
                    .filter { it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD) }
                    .flatMap { property ->
                        val name = property.name ?: return@flatMap emptyList()
                        val mutable = (property as? KtProperty)?.isVar ?: (property as KtParameter).isMutable
                        listOfNotNull(
                            EnumEntryMember(names = listOf(accessorNameOf(name)), constructorProperty = name),
                            if (mutable) {
                                EnumEntryMember(
                                    names = listOf("set${name.replaceFirstChar { it.uppercaseChar() }}"),
                                    constructorProperty = name,
                                    writes = true,
                                )
                            } else {
                                null
                            },
                        )
                    }
            if (overriding.isNotEmpty()) enum.putUserData(ENUM_ENTRY_MEMBERS, enum.getUserData(ENUM_ENTRY_MEMBERS).orEmpty() + overriding)
            val properties = enum.body?.declarations.orEmpty().filterIsInstance<KtProperty>().filter { it.enumOfGetterProperty() != null }
            if (properties.isEmpty()) continue
            // A bare read of one inside the enum reaches the entry through the implicit receiver: spell it out.
            for (ref in enum.collectDescendantsOfType<KtNameReferenceExpression>()) {
                if (!ref.isValid) continue
                val bound = KtoxAnalysis.declarationOfReference(ref) as? KtProperty ?: continue
                if (properties.none { it === bound }) continue
                val parent = ref.parent
                if ((parent as? KtQualifiedExpression)?.selectorExpression === ref) continue
                if (parent is org.jetbrains.kotlin.psi.KtCallableReferenceExpression) continue
                val (owner, innermost) = KtoxAnalysis.implicitDispatchReceiverOf(ref) ?: continue
                if (owner !== enum) continue
                if (!innermost) {
                    throw KtoxUnsupportedException(
                        "ktox: enum property '$enumName.${bound.name}' is read bare from inside a lambda with a receiver " +
                            "of its own (${ref.containingKtFile.name} line ${ref.kotlinLine()}). The property is lowered to " +
                            "an extension on the enum, and there a bare `this` names the lambda's receiver. Write " +
                            "`this@$enumName.${bound.name}`.",
                    )
                }
                qualifyMoved(ref, "this").receiverExpression.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, enumFqn)
            }
            var topLevel: PsiElement = enum
            while (topLevel.parent !is KtFile) topLevel = topLevel.parent
            val anchor = topLevel.nextSibling
            for (property in properties) {
                qualifyImplicitEntryReceiver(property, enum, enumFqn)
                property.putUserData(ENUM_GETTER_PROPERTY, enum)
                if (property.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD)) {
                    val name = property.name ?: continue
                    val prefix = enum.annotationEntries.firstOrNull { it.shortName?.asString() == "NativeName" }?.let { enum.nativeName() } ?: enumName
                    val member =
                        EnumEntryMember(
                            names = listOf(property.declaredNativeName() ?: accessorNameOf(name)),
                            getter = "${prefix}_${property.declaredNativeName() ?: name}",
                        )
                    enum.putUserData(ENUM_ENTRY_MEMBERS, enum.getUserData(ENUM_ENTRY_MEMBERS).orEmpty() + member)
                    property.removeModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD)
                }
                for (modifier in listOf(
                    org.jetbrains.kotlin.lexer.KtTokens.PROTECTED_KEYWORD,
                    org.jetbrains.kotlin.lexer.KtTokens.OPEN_KEYWORD,
                    org.jetbrains.kotlin.lexer.KtTokens.FINAL_KEYWORD,
                )) {
                    property.removeModifier(modifier)
                }
                insertMoved(file, property, anchor)
                file.addBefore(factory.createNewLine(2), property)
                property.setReceiverTypeReference(factory.createType(enumName))
            }
        }
    }

    /** The accessor a supertype-typed read of the property [name] calls: `title` is read by `getTitle`. */
    private fun accessorNameOf(name: String): String = "get${name.replaceFirstChar { it.uppercaseChar() }}"

    /**
     * Replaces [target] with [text], whose `__ktox_l` and `__ktox_r` slots take [left] and [right] BY NODE (a PSI copy
     * would carry none of the frontend's types), and records [answeredType] as the rewritten expression's type.
     * Answers what it wrote.
     */
    private fun replaceWithMovedOperands(
        target: KtExpression,
        text: String,
        left: KtExpression,
        right: KtExpression,
        answeredType: String,
    ): KtExpression {
        val rewritten = factory.createExpression(text)
        val leftSlot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_l" }.single()
        val rightSlot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_r" }.single()
        val leftNode = left.node
        val rightNode = right.node
        leftNode.treeParent.removeChild(leftNode)
        rightNode.treeParent.removeChild(rightNode)
        leftSlot.node.treeParent.replaceChild(leftSlot.node, leftNode)
        rightSlot.node.treeParent.replaceChild(rightSlot.node, rightNode)
        rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, answeredType)
        // And of what the parentheses hold, which is what a target reads once it has looked through them.
        (rewritten as? org.jetbrains.kotlin.psi.KtParenthesizedExpression)?.expression?.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, answeredType)
        // What core said of the value the expression answers is said of what is written in its place.
        for (stamp in listOf(SET_ANSWERED, EITHER_COLLECTION_VALUE, EITHER_COLLECTION_TARGET, EITHER_COLLECTION_WALKED, ANY_STRING_FORM, NULLABLE_STRING_FORM)) {
            if (target.getUserData(stamp) == true) rewritten.putUserData(stamp, true)
        }
        target.node.treeParent.replaceChild(target.node, rewritten.node)
        return rewritten
    }

    /**
     * Rewrites `copy` on a Pair or a Triple - `p.copy(second = 9)`, bound to kotlin.Pair's own - to the construction it
     * is, with the receiver read once: `p.let { __ktox_t -> Pair(__ktox_t.first, 9) }`, each field the argument named or
     * positioned for it, or the receiver's. Every target refused `copy` on a tuple as a standard-library function with
     * no lowering; a data class's own `copy` is the class's and stays.
     */
    private fun lowerTupleCopies(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() != "copy" || call.lambdaArguments.isNotEmpty()) continue
            val fields =
                when (KtoxAnalysis.resolvedCallableFqn(callee)) {
                    "kotlin.Pair.copy" -> listOf("first", "second")
                    "kotlin.Triple.copy" -> listOf("first", "second", "third")
                    else -> continue
                }
            val supplied = KtoxAnalysis.suppliedArguments(call) ?: continue
            if (supplied.values.any { it.size != 1 }) continue
            val answered = KtoxAnalysis.typeFqnOf(qualified) ?: continue
            val tuple = if (fields.size == 2) "Pair" else "Triple"
            val moved = ArrayList<KtExpression>()
            val parts =
                fields.map { field ->
                    val argument = supplied[field]?.single()?.getArgumentExpression()
                    if (argument == null) {
                        "__ktox_t.$field"
                    } else {
                        moved += argument
                        "__ktox_v${moved.size}"
                    }
                }
            val rewritten = factory.createExpression("__ktox_v0.let { __ktox_t -> $tuple(${parts.joinToString(", ")}) }")
            val slots = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName().startsWith("__ktox_v") }
            val receiverNode = qualified.receiverExpression.node
            receiverNode.treeParent.removeChild(receiverNode)
            slots.single { it.getReferencedName() == "__ktox_v0" }.node.let { it.treeParent.replaceChild(it, receiverNode) }
            for ((index, argument) in moved.withIndex()) {
                val node = argument.node
                node.treeParent.removeChild(node)
                slots.single { it.getReferencedName() == "__ktox_v${index + 1}" }.node.let { it.treeParent.replaceChild(it, node) }
            }
            rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, answered)
            qualified.node.treeParent.replaceChild(qualified.node, rewritten.node)
        }
    }

    /**
     * Rewrites the NAMED form of a numeric operator to the operator ([KotlinMetadata.NUMERIC_OPERATOR_METHODS]):
     * `a.rem(b)` to `(a % b)`, `a.and(b)` to `(a and b)`, `a.inv()` to `(a xor -1)`; and the two with no operator,
     * `mod` and `floorDiv`, to core's own rules written once as Kotlin ([MOD_INT] and its kin), so every target
     * renders what it already renders for a person's code. Only a call the frontend bound to Kotlin's own numeric
     * member (never a program's `fun rem`) - the emitters refused every one of these loudly before.
     */
    /**
     * Rewrites the NAMED spelling of Kotlin's `step` - `(0 until n).step(2)`, bound to `kotlin.ranges.step` - to the
     * infix binary `(0 until n) step 2`, which is the one spelling the targets render (a stepped range as a value, or
     * the counted loop). The named form used to be a nil method in lua and a missing member in JS.
     */
    /**
     * Rewrites the NAMED spelling of two operators Kotlin's own types declare to the operator every target renders:
     * `"abc".plus(1)`, bound to `kotlin.String.plus`, to `("abc" + 1)`, and `5.to(6)`, bound to `kotlin.to`, to
     * `(5 to 6)`. JS refused the first (a string has no `plus`) and wrote the second as `5.to(6)`, which it does not
     * parse. A program's own `plus` or `to` is the program's, and stays the call it is.
     */
    private fun lowerNamedPlusAndTo(file: KtFile) {
        // Through a safe call too (`s?.plus(1)`): the operator on the value, inside `s?.let { }`. And in the lambda a
        // member reference is (`String::plus`), whose call carries what the reference named ([REFERENCE_TARGET_FQN]).
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val named = KtoxAnalysis.resolvedCallableFqn(callee) ?: call.getUserData(REFERENCE_TARGET_FQN)
            val operator =
                when (named) {
                    "kotlin.String.plus" -> "+"
                    "kotlin.to" -> "to"
                    // A collection's, a set's and a map's `plus` and `minus` are the `+` and the `-` every target
                    // renders for them; `plusElement` and `minusElement` are those of one element.
                    "kotlin.collections.plus", "kotlin.collections.plusElement" -> "+"
                    "kotlin.collections.minus", "kotlin.collections.minusElement" -> "-"
                    else -> continue
                }
            if (call.lambdaArguments.isNotEmpty()) continue
            val argument = call.valueArguments.singleOrNull()?.getArgumentExpression() ?: continue
            // The operator says nothing of which overload it is: the parameter the call was bound to does, and
            // goes over with it ([OPERATOR_OPERAND]).
            val operand =
                if (named.startsWith("kotlin.collections.")) {
                    if (named.endsWith("Element")) "element" else KtoxAnalysis.singleParameterName(call)
                } else {
                    null
                }
            val receiver = qualified.receiverExpression
            val widened = if (operand != null) KtoxAnalysis.widenedOperatorType(qualified, receiver) else null
            val declaredOn = if (operand != null) KtoxAnalysis.extensionReceiverName(callee) else null
            val mayBeACollection = operand == "element" && KtoxAnalysis.mayBeACollection(argument)
            // A set handed over as the elements is walked as the list of them, as the operator's own is.
            if (operand == "elements" && KtoxAnalysis.isSetTyped(argument) && !KtoxAnalysis.isSetTyped(receiver)) {
                argument.putUserData(EITHER_COLLECTION_VALUE, true)
            }
            val answered = (KtoxAnalysis.typeFqnOf(qualified) ?: if (operator == "+") "kotlin.String" else "kotlin.Pair")
            if (named == "kotlin.String.plus" && KtoxAnalysis.typeFqnOf(receiver) == null) {
                receiver.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.String")
            }
            if (qualified !is KtSafeQualifiedExpression) {
                val written = replaceWithMovedOperands(qualified, "(__ktox_l $operator __ktox_r)", receiver, argument, answered)
                (written as? org.jetbrains.kotlin.psi.KtParenthesizedExpression)?.expression?.let { binary ->
                    if (operand != null) binary.putUserData(OPERATOR_OPERAND, operand)
                    if (widened != null) binary.putUserData(OPERATOR_RESULT_TYPE, widened)
                    if (declaredOn != null) binary.putUserData(OPERATOR_RECEIVER, declaredOn)
                    if (mayBeACollection) binary.putUserData(OPERAND_MAY_BE_COLLECTION, true)
                }
                continue
            }
            val rewritten = factory.createExpression("__ktox_recv?.let { __ktox_l -> (__ktox_l $operator __ktox_r) }") as KtSafeQualifiedExpression
            fun slot(name: String) = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == name }
            val receiverType = KtoxAnalysis.typeFqnOf(receiver)?.removeSuffix("?")
            slot("__ktox_l").forEach { read ->
                (receiverType ?: "kotlin.String".takeIf { named == "kotlin.String.plus" })?.let { read.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            }
            val receiverNode = receiver.node
            receiverNode.treeParent.removeChild(receiverNode)
            slot("__ktox_recv").single().let { it.node.treeParent.replaceChild(it.node, receiverNode) }
            val argumentNode = argument.node
            argumentNode.treeParent.removeChild(argumentNode)
            slot("__ktox_r").single().let { it.node.treeParent.replaceChild(it.node, argumentNode) }
            (rewritten.selectorExpression as? KtCallExpression)?.putUserData(STDLIB_ELIGIBLE, true)
            val body = rewritten.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtLambdaExpression>().single().bodyExpression?.statements?.singleOrNull()
            body?.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, answered.removeSuffix("?"))
            (body as? org.jetbrains.kotlin.psi.KtParenthesizedExpression)?.expression?.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, answered.removeSuffix("?"))
            (body as? org.jetbrains.kotlin.psi.KtParenthesizedExpression)?.expression?.let { binary ->
                if (operand != null) binary.putUserData(OPERATOR_OPERAND, operand)
                if (widened != null) binary.putUserData(OPERATOR_RESULT_TYPE, widened)
                if (declaredOn != null) binary.putUserData(OPERATOR_RECEIVER, declaredOn)
                if (mayBeACollection) binary.putUserData(OPERAND_MAY_BE_COLLECTION, true)
            }
            rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, answered.removeSuffix("?") + "?")
            qualified.node.treeParent.replaceChild(qualified.node, rewritten.node)
        }
    }

    /**
     * `text.lineSequence()`, bound to Kotlin's own, is `text.lines().asSequence()`: the lines every target splits a
     * text into, as the sequence every target has. No target had a `lineSequence` of its own, and each refused it.
     */
    private fun lowerLineSequence(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() != "lineSequence" || call.valueArguments.isNotEmpty()) continue
            if (KtoxAnalysis.resolvedCallableFqn(callee) != "kotlin.text.lineSequence") continue
            val rewritten = factory.createExpression("__ktox_text.lines().asSequence()") as KtDotQualifiedExpression
            val lines = rewritten.receiverExpression as KtDotQualifiedExpression
            lines.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.collections.List<kotlin.String>")
            rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, KtoxAnalysis.typeFqnOf(qualified) ?: "kotlin.sequences.Sequence<kotlin.String>")
            val receiverNode = qualified.receiverExpression.node
            receiverNode.treeParent.removeChild(receiverNode)
            lines.node.replaceChild(lines.receiverExpression.node, receiverNode)
            qualified.node.treeParent.replaceChild(qualified.node, rewritten.node)
        }
    }

    /**
     * `text.iterator()`, bound to Kotlin's own for a CharSequence, is `text.toList().iterator()`: the characters every
     * target lists, walked by the iterator every target has for a list. No target had an iterator of a string, and
     * each refused its `next()`.
     */
    private fun lowerCharSequenceIterator(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() != "iterator" || call.valueArguments.isNotEmpty()) continue
            if (KtoxAnalysis.resolvedCallableFqn(callee) != "kotlin.text.iterator") continue
            val rewritten = factory.createExpression("__ktox_text.toList().iterator()") as KtDotQualifiedExpression
            val characters = rewritten.receiverExpression as KtDotQualifiedExpression
            characters.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.collections.List<kotlin.Char>")
            rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.collections.Iterator<kotlin.Char>")
            val receiverNode = qualified.receiverExpression.node
            receiverNode.treeParent.removeChild(receiverNode)
            characters.node.replaceChild(characters.receiverExpression.node, receiverNode)
            qualified.node.treeParent.replaceChild(qualified.node, rewritten.node)
        }
    }

    /**
     * Rewrites a range's CONSTRUCTOR - `IntRange(1, 3)`, `LongRange(1L, 3L)`, `CharRange('a', 'c')`, bound to
     * kotlin.ranges' own - to the `(1..3)` every target builds a range from. lua made an instance of a class named
     * IntRange (nil), JS `new IntRange(...)` (a ReferenceError).
     */
    private fun lowerRangeConstructors(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            if ((call.parent as? KtQualifiedExpression)?.selectorExpression === call) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() !in RANGE_CLASS_NAMES) continue
            if (KtoxAnalysis.resolvedCallableFqn(callee) != "kotlin.ranges.${callee.getReferencedName()}.<init>") continue
            val arguments = call.valueArguments.takeIf { it.size == 2 && it.none { a -> a.isNamed() } } ?: continue
            val answered = KtoxAnalysis.typeFqnOf(call) ?: continue
            val name = callee.getReferencedName()
            val written = replaceWithMovedOperands(call, "(__ktox_l..__ktox_r)", arguments[0].getArgumentExpression()!!, arguments[1].getArgumentExpression()!!, answered)
            // A `..` of two Chars is the char range, which the pre-pass stamps on a written `'a'..'c'` (CHAR_ARITHMETIC)
            // and never saw here: without the stamp lua counted from a string.
            if (name == "CharRange") {
                ((written as? org.jetbrains.kotlin.psi.KtParenthesizedExpression)?.expression as? KtBinaryExpression)?.putUserData(CHAR_ARITHMETIC, "charRange")
            }
        }
    }

    private val RANGE_CLASS_NAMES: Set<String> = setOf("IntRange", "LongRange", "CharRange")

    private fun lowerNamedStep(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (callee.getReferencedName() != KotlinInfix.STEP) continue
            if (KtoxAnalysis.resolvedCallableFqn(callee) != "kotlin.ranges.step") continue
            val argument = call.valueArguments.singleOrNull()?.getArgumentExpression() ?: continue
            val answered = KtoxAnalysis.typeFqnOf(qualified) ?: "kotlin.ranges.IntProgression"
            replaceWithMovedOperands(qualified, "(__ktox_l step __ktox_r)", qualified.receiverExpression, argument, answered)
        }
    }

    private fun lowerNamedNumericOperators(file: KtFile) {
        val rules = KtoxSharedRules(file, factory)
        // Through a safe call too (`x?.plus(1)`): the operator on the value, inside `x?.let { }`.
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val name = callee.getReferencedName()
            if (name !in KotlinMetadata.NUMERIC_OPERATOR_METHODS && name != "floorDiv") continue
            val member = KtoxAnalysis.resolvedCallableFqn(callee) ?: continue
            val owner = member.substringBeforeLast('.')
            // `rem`, `and`, `inv` ... are MEMBERS of the number types; `mod` and `floorDiv` are Kotlin's own EXTENSIONS
            // of them (`kotlin.mod`), so the owner is the package there.
            if (owner !in KotlinMetadata.NUMERIC_TYPE_FQNS && !(owner == "kotlin" && (name == "mod" || name == "floorDiv"))) continue
            val receiverFqn = KtoxAnalysis.typeFqnOf(qualified.receiverExpression)?.removeSuffix("?") ?: continue
            val answered = KtoxAnalysis.typeFqnOf(qualified)
            val argument = call.valueArguments.singleOrNull()?.getArgumentExpression()
            val text =
                when (name) {
                    "inv" -> if (call.valueArguments.isNotEmpty()) continue else "(__ktox_a xor ${if (receiverFqn == "kotlin.Long") "-1L" else "-1"})"
                    "mod" ->
                        when (receiverFqn) {
                            "kotlin.Int", "kotlin.Short", "kotlin.Byte" -> "${rules.require(MOD_INT)}(__ktox_a, __ktox_b)"
                            "kotlin.Long" -> "${rules.require(MOD_LONG)}(__ktox_a, __ktox_b)"
                            "kotlin.Double", "kotlin.Float" -> "${rules.require(MOD_DOUBLE)}(__ktox_a, __ktox_b)"
                            else -> continue
                        }
                    "floorDiv" ->
                        when (receiverFqn) {
                            "kotlin.Int", "kotlin.Short", "kotlin.Byte" -> "${rules.require(FLOOR_DIV_INT)}(__ktox_a, __ktox_b)"
                            "kotlin.Long" -> "${rules.require(FLOOR_DIV_LONG)}(__ktox_a, __ktox_b)"
                            else -> continue
                        }
                    else -> {
                        val operator = KotlinMetadata.NUMERIC_OPERATOR_METHODS[name] ?: continue
                        if (argument == null) continue
                        "(__ktox_a $operator __ktox_b)"
                    }
                }
            if (name != "inv" && argument == null) continue
            val safe = qualified is KtSafeQualifiedExpression
            val rewritten = factory.createExpression(if (safe) "__ktox_recv?.let { __ktox_a -> $text }" else text)
            val aSlot =
                rewritten.collectDescendantsOfType<KtNameReferenceExpression> {
                    it.getReferencedName() == (if (safe) "__ktox_recv" else "__ktox_a")
                }.single()
            val receiverNode = qualified.receiverExpression.node
            receiverNode.treeParent.removeChild(receiverNode)
            aSlot.node.treeParent.replaceChild(aSlot.node, receiverNode)
            if (safe) {
                (rewritten as KtQualifiedExpression).selectorExpression?.let { (it as? KtCallExpression)?.putUserData(STDLIB_ELIGIBLE, true) }
                val lambdaBody =
                    rewritten.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtLambdaExpression>().single().bodyExpression?.statements?.singleOrNull()
                answered?.removeSuffix("?")?.let { lambdaBody?.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
                (lambdaBody as? org.jetbrains.kotlin.psi.KtParenthesizedExpression)?.expression?.let { inner ->
                    answered?.removeSuffix("?")?.let { inner.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
                }
            }
            if (argument != null) {
                val bSlot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_b" }.single()
                val argumentNode = argument.node
                argumentNode.treeParent.removeChild(argumentNode)
                bSlot.node.treeParent.replaceChild(bSlot.node, argumentNode)
            }
            // The replacement answers what the call did: the Int wrap and the Float rounding passes read the type
            // off it, and a Float's `mod` (a Double rule's answer) rounds where the call's own value would have.
            answered?.let { rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            (rewritten as? org.jetbrains.kotlin.psi.KtParenthesizedExpression)?.expression?.let { inner ->
                answered?.let { inner.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            }
            if (answered?.removeSuffix("?") == "kotlin.Float") rewritten.putUserData(FLOAT_PRECISION, "Float")
            qualified.node.treeParent.replaceChild(qualified.node, rewritten.node)
        }
    }

    /**
     * Lowers the standard library's throwing functions to the throws they are: `error(message)` to
     * `throw IllegalStateException(message.toString())`, and `TODO()`/`TODO(reason)` to `throw NotImplementedError(…)`
     * with Kotlin's own message ("An operation is not implemented." / "An operation is not implemented: reason").
     *
     * Each target spelled these calls its own way, and two got them wrong. Lua left `error` as its native `error`,
     * which raises a STRING: `catch (e: IllegalStateException)` did not take it, and `catch (e: Exception)` saw the
     * message with Lua's position in front (`Test.lua:6: boom`); `TODO` was a call to a nil global. JS threw a plain
     * Error for `TODO`, with a message of its own, which `catch (e: Exception)` took and `catch (e: NotImplementedError)`
     * did not name at all. As a `throw`, every target renders them through the one path its other throws take, and a
     * value position (`m[k] ?: error("missing")`) gets the jump handling a `throw` gets.
     *
     * Only a call the frontend bound to the standard library ([STANDARD_LIBRARY_CALLEE]); a program's own `error`
     * keeps its call. The argument is MOVED into the throw, so it keeps its analysis; a message that is not a String is
     * converted in a string template, as `toString()` would.
     */
    private fun lowerThrowingStandardCalls(file: KtFile) {
        val calls =
            file.collectDescendantsOfType<KtCallExpression> { call ->
                val name = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
                (name == "error" || name == "TODO") &&
                    call.getUserData(STANDARD_LIBRARY_CALLEE) == true &&
                    (call.parent as? KtQualifiedExpression)?.selectorExpression !== call &&
                    call.valueArguments.size <= 1 &&
                    call.lambdaArguments.isEmpty()
            }
        for (call in calls) {
            val isTodo = (call.calleeExpression as KtNameReferenceExpression).getReferencedName() == "TODO"
            val argument = call.valueArguments.singleOrNull()?.getArgumentExpression()
            val type = if (isTodo) "NotImplementedError" else "IllegalStateException"
            val prefix = if (isTodo) "An operation is not implemented: " else ""
            val passesString = !isTodo && argument != null && KtoxAnalysis.typeFqnOf(argument) == "kotlin.String"
            val text =
                when {
                    argument == null && isTodo -> "throw $type(\"An operation is not implemented.\")"
                    argument == null -> continue
                    passesString -> "throw $type(__ktox_message)"
                    else -> "throw $type(\"$prefix\${__ktox_message}\")"
                }
            val thrown = factory.createExpression(text)
            if (argument != null) {
                val placeholder =
                    thrown.collectDescendantsOfType<KtNameReferenceExpression> {
                        it.getReferencedName() == "__ktox_message"
                    }.single()
                val argumentNode = argument.node
                argumentNode.treeParent.removeChild(argumentNode)
                placeholder.node.treeParent.replaceChild(placeholder.node, argumentNode)
            }
            val callNode = call.node
            callNode.treeParent.replaceChild(callNode, thrown.node)
        }
    }

    /**
     * Lowers an enum's member functions to what a person writes by hand: a top-level extension function on the enum,
     * called as a free function taking the entry.
     *
     * An entry is a bare value at runtime (a Lua or JS string, a C++ enumerator), so there is nothing to dispatch a
     * member on, and these were refused outright (pocket2, `RoundParity.holds`). The enum type is known at every call
     * site, so the call needs no dispatch at all.
     *
     * Each function is MOVED, never rebuilt: its body keeps the frontend's analysis. Before it moves, every bare read
     * or call that reaches the entry through the implicit `this` (`weight`, `name`, `label()`) is spelled `this.x`,
     * which in the extension means the same entry. The function then goes after the top-level declaration the enum
     * sits in, with the enum as its receiver type, and is named from the member's own emission
     * ([ENUM_MEMBER_OWNER]); [rewriteEnumMemberCall] names every call to it the same way.
     *
     * An OVERRIDE of a supertype's member moves out as any other, and a call on the enum's own type reaches it as any
     * other. A call through the SUPERTYPE has a receiver that may be an entry or an instance of a class
     * ([ENUM_ENTRY_RECEIVER]), and reaches the function by the names recorded on the enum ([ENUM_ENTRY_MEMBERS]).
     *
     * An `operator` or `infix` member moves out as any other: its call sites are the calls they stand for by then
     * ([lowerExtensionOperators]).
     *
     * Its own `toString` moves out as any other, and is what prints an entry wherever the entry's type is known
     * ([KtoxNativeEnumLowering]). Where it is not - an entry held as `Any` - the value is the bare one, which prints
     * as itself.
     *
     * Left in place, and refused by the enum check as before: a function without a body.
     */
    private fun lowerEnumMemberFunctions(file: KtFile) {
        for (enum in file.collectDescendantsOfType<KtClass> { it.isEnum() }) {
            // While the enum's members are still in it: they are what says which defaults it does not take.
            stampDefaultsAnEnumTakes(enum)
            val functions =
                enum.body
                    ?.declarations
                    .orEmpty()
                    .filterIsInstance<KtNamedFunction>()
                    .filter { isLowerableEnumMember(it) }
            if (functions.isEmpty()) continue
            val enumName = enum.name ?: continue
            val enumFqn = enum.fqName?.asString() ?: enumName
            var topLevel: PsiElement = enum
            while (topLevel.parent !is KtFile) topLevel = topLevel.parent
            val anchor = topLevel.nextSibling
            for (function in functions) {
                qualifyImplicitEntryReceiver(function, enum, enumFqn)
                val emission = function.getUserData(DECLARED_MEMBER_EMISSION) ?: KtoxAnalysis.memberEmission(function)
                val free = enumMemberFreeName(enumName, emission?.name ?: function.name ?: continue)
                if (function.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD)) {
                    // One of `Any`'s is called through the runtime's own protocol, never by its name on the value.
                    if (function.getUserData(OVERRIDES_ANY_MEMBER) != true && !KtoxAnalysis.overridesAnyMember(function)) {
                        val names = listOf(emission?.name ?: function.name ?: continue) + emission?.aliases.orEmpty()
                        enum.putUserData(
                            ENUM_ENTRY_MEMBERS,
                            enum.getUserData(ENUM_ENTRY_MEMBERS).orEmpty() + EnumEntryMember(names.distinct(), function),
                        )
                    }
                    function.removeModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD)
                }
                function.putUserData(ENUM_MEMBER_OWNER, enum)
                function.putUserData(EXTENSION_FREE_NAME, free)
                function.putUserData(DECLARED_RECEIVER_PREFIX, enumName)
                function.putUserData(DECLARED_EXTENSION_FREE_NAME, free)
                emission?.suffix?.takeIf { it.isNotEmpty() }?.let {
                    function.putUserData(DECLARED_EXTENSION_OVERLOAD_SUFFIX, it)
                }
                for (modifier in listOf(
                    org.jetbrains.kotlin.lexer.KtTokens.PROTECTED_KEYWORD,
                    org.jetbrains.kotlin.lexer.KtTokens.OPEN_KEYWORD,
                    org.jetbrains.kotlin.lexer.KtTokens.FINAL_KEYWORD,
                )) {
                    function.removeModifier(modifier)
                }
                insertMoved(file, function, anchor)
                file.addBefore(factory.createNewLine(2), function)
                function.setReceiverTypeReference(factory.createType(enumName))
            }
        }
    }

    /**
     * A property of an enum's COMPANION that is computed - `val first: Step get() = entries.first()` - is the accessor
     * function every read of it already calls (`Step.getFirst()`), declared in the companion as a function is. An
     * enum's emission declares its companion's functions and its constants; a property with no value to declare had
     * nowhere to go, and the enum was refused.
     */
    private fun lowerEnumCompanionAccessors(file: KtFile) {
        // Every read and write of one first, in whichever file the enum is: the call of the accessor on the enum.
        for (reference in file.collectDescendantsOfType<KtNameReferenceExpression>()) {
            if (!reference.isValid) continue
            val property = KtoxAnalysis.declarationOfReference(reference) as? KtProperty ?: continue
            if (property.initializer != null || property.delegate != null || property.receiverTypeReference != null) continue
            if (property.getter?.bodyExpression == null && property.getUserData(ENUM_COMPANION_ACCESSOR) != true) continue
            val companion = property.containingClassOrObject as? KtObjectDeclaration ?: continue
            val enum = companion.containingClassOrObject as? KtClass ?: continue
            if (!companion.isCompanion() || !enum.isEnum()) continue
            val enumName = enum.name ?: continue
            val name = property.name ?: continue
            val suffix = name.replaceFirstChar { it.uppercaseChar() }
            val qualified = (reference.parent as? KtDotQualifiedExpression)?.takeIf { it.selectorExpression === reference }
            val whole: KtExpression = qualified ?: reference
            val assignment = (whole.parent as? KtBinaryExpression)?.takeIf { it.left === whole && it.operationToken == org.jetbrains.kotlin.lexer.KtTokens.EQ }
            val answered = KtoxAnalysis.typeFqnOf(whole)
            val rewritten =
                if (assignment != null) {
                    factory.createExpression("$enumName.${property.declaredNativeName("set") ?: "set$suffix"}(__ktox_v)")
                } else {
                    factory.createExpression("$enumName.${property.declaredNativeName("get") ?: property.declaredNativeName() ?: "get$suffix"}()")
                } as KtDotQualifiedExpression
            (rewritten.selectorExpression as KtCallExpression).putUserData(DECLARED_MEMBER_CALL, true)
            if (assignment != null) {
                val slot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_v" }.single()
                moveInto(slot, assignment.right ?: continue)
                assignment.node.treeParent.replaceChild(assignment.node, rewritten.node)
            } else {
                answered?.let { rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
                whole.node.treeParent.replaceChild(whole.node, rewritten.node)
            }
        }
        for (enum in file.collectDescendantsOfType<KtClass> { it.isEnum() }) {
            val companion = enum.companionObjects.firstOrNull() ?: continue
            val body = companion.body ?: continue
            // An entry named bare in the companion (`var chosen = TWO`) is the enum's, which its emission names.
            val enumName = enum.name ?: continue
            for (reference in companion.collectDescendantsOfType<KtNameReferenceExpression>()) {
                if (!reference.isValid) continue
                val parent = reference.parent
                if ((parent as? KtQualifiedExpression)?.selectorExpression === reference) continue
                if ((parent as? KtCallExpression)?.calleeExpression === reference) continue
                val entry = KtoxAnalysis.declarationOfReference(reference) as? org.jetbrains.kotlin.psi.KtEnumEntry ?: continue
                if (entry.parent?.parent === enum) qualifyMoved(reference, enumName)
            }
            for (property in body.properties) {
                if (property.initializer != null || property.delegate != null || property.receiverTypeReference != null) continue
                val getter = property.getter?.bodyExpression ?: continue
                val name = property.name ?: continue
                val type = property.typeReference?.text ?: KtoxAnalysis.expressionTypeText(getter)
                val suffix = name.replaceFirstChar { it.uppercaseChar() }
                val accessors =
                    listOfNotNull(
                        Triple(getter, "fun ${property.declaredNativeName("get") ?: property.declaredNativeName() ?: "get$suffix"}()${type?.let { ": $it" }.orEmpty()}", property.getter!!.hasBlockBody()),
                        property.setter?.let { setter ->
                            val value = setter.parameter?.name ?: "value"
                            Triple(
                                setter.bodyExpression ?: return@let null,
                                "fun ${property.declaredNativeName("set") ?: "set$suffix"}($value: ${setter.parameter?.typeReference?.text ?: type ?: "Any?"})",
                                true,
                            )
                        },
                    )
                for ((moved, signature, block) in accessors) {
                    val function = factory.createFunction(signature + if (block) " { __ktox_body }" else " = __ktox_body")
                    val slot: PsiElement = if (block) function.bodyBlockExpression!! else function.bodyExpression!!
                    moveInto(slot, moved)
                    insertMoved(body, function, property)
                    body.node.addChild(factory.createNewLine(2).node, property.node)
                    registerSynthesized(companion.fqName?.asString(), function)
                }
                property.putUserData(ENUM_COMPANION_ACCESSOR, true)
                property.node.treeParent.removeChild(property.node)
            }
        }
    }

    /**
     * Whether [property], in an enum's body, is one the enum STORES for each entry: one with an initializer, or with no
     * getter of its own (its value is given in an `init`). A getter-only property is a function of the entry
     * ([lowerEnumGetterProperties]); one that is both, or delegated, stays refused.
     */
    private fun isStoredEnumProperty(property: KtProperty): Boolean =
        property.receiverTypeReference == null &&
            property.delegate == null &&
            property.getter?.bodyExpression == null &&
            property.setter?.bodyExpression == null &&
            !property.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.ABSTRACT_KEYWORD)

    /** The names of the properties [enum] stores for its entries in its BODY, lowered already or not. */
    private fun storedEnumProperties(enum: KtClass): List<String> {
        val constructed = enum.getUserData(ENUM_CONSTRUCTION)
        if (constructed != null) return constructed.stored
        return enum.body?.declarations.orEmpty().filterIsInstance<KtProperty>().filter { isStoredEnumProperty(it) }.mapNotNull { it.name }
    }

    /**
     * An enum that STORES something for its entries beside its constructor's `val`s - a body property with an
     * initializer, one an `init` gives its value, state a member writes - or runs an `init`, or has a secondary
     * constructor, is CONSTRUCTED where it is declared: each entry by the function its constructor is, which takes the
     * entry and the constructor's parameters and gives every stored property its value for that entry,
     *
     *     fun Code.__ktox_init(raw: String, weight: Int = 1) { this.weight = weight; this.text = raw + raw + weight }
     *
     * in the order Kotlin runs them. A secondary constructor is a function calling the one it delegates to, then its
     * body. Every stored property is a value-keyed table beside the enum, as a constructor's `val` always was, read and
     * written through the entry ([ENUM_PROPERTY_READ]). The initializers, the `init` blocks and the constructors'
     * bodies move by node; the enum keeps its entries and nothing else of them.
     *
     * An entry is a bare value at runtime, so a property in the enum's body had nowhere to live, and the enum was
     * refused.
     */
    private fun lowerEnumConstruction(file: KtFile) {
        for (enum in file.collectDescendantsOfType<KtClass> { it.isEnum() }) {
            if (!enum.isValid || enum.getUserData(ENUM_CONSTRUCTION) != null) continue
            val body = enum.body ?: continue
            val stored = body.declarations.filterIsInstance<KtProperty>().filter { isStoredEnumProperty(it) }
            val inits = body.declarations.filterIsInstance<org.jetbrains.kotlin.psi.KtClassInitializer>()
            val secondaries = enum.secondaryConstructors
            if (stored.isEmpty() && inits.isEmpty() && secondaries.isEmpty()) continue
            val enumName = enum.name ?: continue
            val enumFqn = enum.fqName?.asString() ?: enumName
            val entries = body.declarations.filterIsInstance<org.jetbrains.kotlin.psi.KtEnumEntry>()
            // What each entry gives its constructor, and what each constructor gives the one it delegates to: the
            // frontend's answers, asked before anything moves.
            val given =
                entries.associateWith { entry ->
                    KtoxAnalysis.enumEntryArgumentsOf(entry)
                        ?: throw KtoxUnsupportedException(
                            "ktox: enum '$enumName' entry '${entry.name}' (${KtoxUnsupportedException.locationOf(entry)}) is built " +
                                "through a constructor taking a vararg, whose arguments are not placed one to a parameter yet. " +
                                "Give the constructor a List.",
                        )
                }
            val delegated =
                secondaries.associateWith { constructor ->
                    val delegation = constructor.getDelegationCall()
                    if (delegation.isImplicit) {
                        KtoxAnalysis.EnumEntryArguments(null, enum.primaryConstructorParameters.map { null })
                    } else {
                        KtoxAnalysis.constructorArgumentsOf(delegation)
                            ?: throw KtoxUnsupportedException(
                                "ktox: a constructor of enum '$enumName' (${KtoxUnsupportedException.locationOf(constructor)}) " +
                                    "delegates to one taking a vararg, whose arguments are not placed one to a parameter yet.",
                            )
                    }
                }
            for (scope in stored + inits + secondaries) qualifyImplicitEntryReceiver(scope, enum, enumFqn)
            var topLevel: PsiElement = enum
            while (topLevel.parent !is KtFile) topLevel = topLevel.parent
            // The primary constructor's function: its `val`s, then the body's initializers and `init` blocks in order.
            val moved = mutableListOf<PsiElement>()
            val statements = StringBuilder()
            for (parameter in enum.primaryConstructorParameters) {
                if (parameter.hasValOrVar()) statements.append("    this.${parameter.name} = ${parameter.name}\n")
            }
            for (declaration in body.declarations) {
                when {
                    declaration is KtProperty && declaration in stored -> {
                        val initializer = declaration.initializer ?: continue
                        val only = declaration.getUserData(ENUM_ENTRY_ONLY)
                        val guard = if (only != null) "if (this == $enumName.$only) " else ""
                        statements.append("    ${guard}this.${declaration.name} = __ktox_m${moved.size}\n")
                        moved += initializer
                    }
                    declaration is org.jetbrains.kotlin.psi.KtClassInitializer -> {
                        for (statement in (declaration.body as? KtBlockExpression)?.statements.orEmpty()) {
                            statements.append("    __ktox_m${moved.size}\n")
                            moved += statement
                        }
                    }
                }
            }
            val primary = enumInitializer(enum, enumName, enumFqn, "__ktox_init", enum.primaryConstructorParameters, statements.toString(), moved)
            insertMoved(file, primary, topLevel)
            file.addAfter(factory.createNewLine(2), primary)
            registerSynthesized(null, primary)
            val initializers = mutableMapOf<org.jetbrains.kotlin.psi.KtSecondaryConstructor, KtNamedFunction>()
            // A constructor another delegates to is declared first.
            val pending = secondaries.toMutableList()
            var index = 0
            while (pending.isNotEmpty()) {
                val constructor = pending.firstOrNull { delegated.getValue(it).secondary.let { target -> target == null || target in initializers } } ?: pending.first()
                pending.remove(constructor)
                index += 1
                val target = delegated.getValue(constructor)
                val targetName = target.secondary?.let { initializers[it]?.name } ?: "__ktox_init"
                val targetParameters = target.secondary?.valueParameters ?: enum.primaryConstructorParameters
                val movedHere = mutableListOf<PsiElement>()
                val arguments =
                    target.arguments.mapIndexedNotNull { position, argument ->
                        argument ?: return@mapIndexedNotNull null
                        movedHere += argument
                        "${targetParameters[position].name} = __ktox_m${movedHere.size - 1}"
                    }
                val text = StringBuilder("    this.${enumMemberFreeName(enumName, targetName)}(${arguments.joinToString(", ")})\n")
                for (statement in (constructor.bodyExpression as? KtBlockExpression)?.statements.orEmpty()) {
                    text.append("    __ktox_m${movedHere.size}\n")
                    movedHere += statement
                }
                val initializer = enumInitializer(enum, enumName, enumFqn, "__ktox_init_$index", constructor.valueParameters, text.toString(), movedHere)
                // The call of the constructor it delegates to is a call of that constructor's function, which takes the entry.
                val delegation = (initializer.bodyBlockExpression!!.statements.first() as KtDotQualifiedExpression)
                val call = delegation.selectorExpression as KtCallExpression
                call.putUserData(SOURCE_CALLEE_NAME, targetName)
                call.putUserData(CALL_EXTENSION_RECEIVER_BASE, enumName)
                call.putUserData(
                    RESOLVED_CALLEE,
                    ResolvedCallee(
                        valueParameters = targetParameters.map { ResolvedParamInfo(it.name, it.hasDefaultValue()) },
                        isExtension = false,
                        receiverFqn = enumFqn,
                        declaration = target.secondary?.let { initializers[it] } ?: primary,
                    ),
                )
                call.putUserData(DECLARED_MEMBER_CALL, true)
                delegation.putUserData(FREE_FUNCTION_CALL, true)
                insertMoved(file, initializer, topLevel)
                file.addAfter(factory.createNewLine(2), initializer)
                registerSynthesized(null, initializer)
                initializers[constructor] = initializer
            }
            enum.putUserData(
                ENUM_CONSTRUCTION,
                EnumConstruction(
                    stored =
                        (enum.primaryConstructorParameters.filter { it.hasValOrVar() }.mapNotNull { it.name } + stored.mapNotNull { it.name }).distinct(),
                    entries =
                        entries.mapNotNull { entry ->
                            val arguments = given.getValue(entry)
                            EnumEntryConstruction(
                                entry = entry.name ?: return@mapNotNull null,
                                initializer = arguments.secondary?.let { initializers[it] } ?: primary,
                                arguments = arguments.arguments,
                            )
                        },
                ),
            )
            for (gone in stored + inits + secondaries) gone.node.treeParent.removeChild(gone.node)
        }
    }

    /**
     * The function an enum's constructor is ([lowerEnumConstruction]): `fun Enum.<name>(<parameters>) { <statements> }`,
     * each parameter's default moved from the constructor's, each `__ktox_m<i>` of [statements] replaced by the node of
     * [moved] it stands for, each `this` it writes typed as the enum. Named and stamped as a member the enum's
     * lowering moved out is.
     */
    private fun enumInitializer(
        enum: KtClass,
        enumName: String,
        enumFqn: String,
        name: String,
        parameters: List<KtParameter>,
        statements: String,
        moved: List<PsiElement>,
    ): KtNamedFunction {
        val defaults = parameters.mapNotNull { it.defaultValue }
        var defaulted = 0
        val signature =
            parameters.joinToString(", ") { parameter ->
                val vararg = if (parameter.isVarArg) "vararg " else ""
                val default = if (parameter.defaultValue != null) " = __ktox_d${defaulted++}" else ""
                "$vararg${parameter.name}: ${parameter.typeReference?.text ?: "Any?"}$default"
            }
        val function = factory.createFunction("fun $enumName.$name($signature) {\n$statements}")
        for (written in function.collectDescendantsOfType<KtThisExpression>()) {
            written.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, enumFqn)
        }
        fun slot(placeholder: String) =
            function.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == placeholder }.single()
        defaults.forEachIndexed { i, default -> moveInto(slot("__ktox_d$i"), default) }
        moved.forEachIndexed { i, node -> moveInto(slot("__ktox_m$i"), node) }
        val free = enumMemberFreeName(enumName, name)
        function.putUserData(ENUM_MEMBER_OWNER, enum)
        function.putUserData(EXTENSION_FREE_NAME, free)
        function.putUserData(DECLARED_RECEIVER_PREFIX, enumName)
        function.putUserData(DECLARED_EXTENSION_FREE_NAME, free)
        return function
    }

    /**
     * Records on [enum] every interface DEFAULT it takes ([ENUM_ENTRY_MEMBERS], each an [EnumInheritedDefault]): a
     * default-bodied function the enum does not override. The enum answers it with a function taking the entry, named
     * as its own members are, so a call on the enum's type reaches it as it reaches them ([rewriteEnumMemberCall]).
     */
    private fun stampDefaultsAnEnumTakes(enum: KtClass) {
        if (enum.superTypeListEntries.isEmpty() || enum.getUserData(ENUM_DEFAULTS_STAMPED) == true) return
        enum.putUserData(ENUM_DEFAULTS_STAMPED, true)
        val enumName = enum.name ?: return
        val taken =
            enum.unprovidedInterfaceDefaults { simple ->
                resolution.resolveSymbols(simple).filterIsInstance<KtClassOrObject>().firstOrNull()
            }
        val members =
            taken.mapNotNull { member ->
                val interfaceName = member.declaringInterface.nativeName() ?: member.declaringInterface.name ?: return@mapNotNull null
                val function = member.function
                val inherited =
                    if (function != null) {
                        val emission = function.getUserData(DECLARED_MEMBER_EMISSION) ?: KtoxAnalysis.memberEmission(function)
                        EnumInheritedDefault(
                            interfaceName = interfaceName,
                            member = member.emittedName,
                            enumName = enumName,
                            kotlinName = function.name ?: return@mapNotNull null,
                            suffix = emission?.suffix.orEmpty(),
                            freeName = enumMemberFreeName(enumName, member.emittedName),
                            isGetter = false,
                        )
                    } else {
                        // A property's default getter: read on the enum's own type through the function a getter
                        // property of the enum's own is read through ([KtoxResolution.resolveMemberPropertyAccess]).
                        val property = member.declaration?.name ?: return@mapNotNull null
                        EnumInheritedDefault(
                            interfaceName = interfaceName,
                            member = member.emittedName,
                            enumName = enumName,
                            kotlinName = property,
                            suffix = "",
                            freeName = enumMemberFreeName(enumName, property),
                            isGetter = true,
                        )
                    }
                EnumEntryMember(names = (listOf(member.emittedName) + member.aliases).distinct(), inherited = inherited)
            }
        if (members.isNotEmpty()) enum.putUserData(ENUM_ENTRY_MEMBERS, enum.getUserData(ENUM_ENTRY_MEMBERS).orEmpty() + members)
    }

    /**
     * An interface's DEFAULT runs for an enum's entry as it runs for an instance of a class, and an entry is a bare
     * value: a member the body reaches through the implicit `this` - `who()` in `fun greet() = "hi " + who()` - is a
     * call on nothing. In an interface that program enums implement, each is spelled `this.who()`, the `this` a
     * receiver that may hold an entry ([ENUM_ENTRY_RECEIVER]).
     */
    private fun lowerDefaultsEnumsTake(file: KtFile) {
        val implementing = resolution.enumsWithSupertypes
        if (implementing.isEmpty()) return
        for (iface in file.collectDescendantsOfType<KtClass> { it.isInterface() }) {
            val enums = KtoxAnalysis.enumsBeneathClass(iface, implementing).mapNotNull { it.nativeName() ?: it.name }
            if (enums.isEmpty()) continue
            val ifaceName = iface.name ?: continue
            val ifaceFqn = iface.fqName?.asString() ?: ifaceName
            for (member in iface.body?.declarations.orEmpty()) {
                if (member !is KtNamedFunction && member !is KtProperty) continue
                val calls =
                    member.collectDescendantsOfType<KtCallExpression> {
                        (it.parent as? KtQualifiedExpression)?.selectorExpression !== it
                    }
                val names =
                    member.collectDescendantsOfType<KtNameReferenceExpression> { ref ->
                        val parent = ref.parent
                        (parent as? KtQualifiedExpression)?.selectorExpression !== ref &&
                            (parent as? KtCallExpression)?.calleeExpression !== ref &&
                            parent !is org.jetbrains.kotlin.psi.KtValueArgumentName &&
                            parent !is org.jetbrains.kotlin.psi.KtUserType &&
                            parent !is org.jetbrains.kotlin.psi.KtCallableReferenceExpression &&
                            // The `this` of a `this` expression is no name of the program's.
                            parent !is org.jetbrains.kotlin.psi.KtInstanceExpressionWithLabel
                    }
                for (expression in calls + names) {
                    val (owner, innermost) = KtoxAnalysis.implicitDispatchReceiverOf(expression) ?: continue
                    if (owner !== iface) continue
                    val receiver = qualifyMoved(expression, if (innermost) "this" else "this@$ifaceName").receiverExpression
                    receiver.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, ifaceFqn)
                    receiver.putUserData(ENUM_ENTRY_RECEIVER, enums)
                    if (!innermost) (receiver as? KtThisExpression)?.putUserData(THIS_TARGET, iface)
                }
            }
        }
    }

    /**
     * An enum's ENTRY with a body of its own - `ADD("+") { override fun apply(a: Int, b: Int) = a + b }` - is lowered
     * into the enum, which keeps its entries and none of their bodies:
     *
     *  - a member the entries OVERRIDE becomes one member switching on the entry,
     *
     *        fun apply(a: Int, b: Int): Int { when (this) { Op.ADD -> return a + b; Op.MUL -> return a * b; else -> ... } }
     *
     *    the enum's own where it declares one, and the first entry's override where the member is a supertype's (an
     *    interface's `apply`). Its `else` is the enum's own body, the supertype's default where some entry takes it, and
     *    a throw where every entry answers;
     *  - a function the entry declares for itself is a member of the enum under a name of its own
     *    (`describe__SQUARE`), which only that entry's code calls;
     *  - a property it declares for itself is one the enum stores, for that entry alone ([ENUM_ENTRY_ONLY]), or - a
     *    getter - a function as above.
     *
     * Every body moves by node. What an entry's code reads through its own `this` it reads through the entry, which is
     * what the enum's members read through: the moved code is then a member's for [lowerEnumMemberFunctions].
     */
    private fun lowerEnumEntryBodies(file: KtFile) {
        for (enum in file.collectDescendantsOfType<KtClass> { it.isEnum() }) {
            if (!enum.isValid) continue
            val entries = enum.body?.declarations.orEmpty().filterIsInstance<org.jetbrains.kotlin.psi.KtEnumEntry>()
            if (entries.none { it.body != null }) continue
            val enumName = enum.name ?: continue
            val enumFqn = enum.fqName?.asString() ?: enumName
            val enumBody = enum.body ?: continue
            for (entry in entries) hoistEnumEntryMembers(enum, enumName, enumFqn, entry)
            // An entry's `this` is the entry, in whatever the entry's code became.
            for (entry in entries) {
                for (written in entry.collectDescendantsOfType<KtThisExpression>()) {
                    if (KtoxAnalysis.thisTargetOf(written) === entry) written.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, enumFqn)
                }
            }
            fun keyOf(function: KtNamedFunction): String =
                (function.getUserData(DECLARED_MEMBER_EMISSION) ?: KtoxAnalysis.memberEmission(function))?.name ?: function.name.orEmpty()
            val overriding =
                entries.flatMap { entry ->
                    entry.body?.declarations.orEmpty().filterIsInstance<KtNamedFunction>()
                        .filter { it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD) }
                        .map { entry to it }
                }
            val groups = LinkedHashMap<String, MutableList<Pair<org.jetbrains.kotlin.psi.KtEnumEntry, KtNamedFunction>>>()
            for (pair in overriding) groups.getOrPut(keyOf(pair.second)) { mutableListOf() }.add(pair)
            val own = enumBody.declarations.filterIsInstance<KtNamedFunction>().associateBy { keyOf(it) }
            for ((key, overrides) in groups) {
                val declared = own[key]
                // A supertype's member has no declaration in the enum: the first entry's override is it, in the enum.
                val member = declared ?: overrides.first().second
                val parameters = member.valueParameters.map { it.name.orEmpty() }
                for ((_, function) in overrides) renameParameterReads(function, parameters)
                val memberName = member.name ?: continue
                val returnType = member.typeReference?.text ?: KtoxAnalysis.functionReturnTypeText(member)
                val returns = returnType != null && returnType != "Unit"
                fun branch(function: KtNamedFunction, index: Int): String {
                    val block = function.bodyExpression is KtBlockExpression
                    return if (block) "__ktox_b$index" else if (returns) "return __ktox_b$index" else "__ktox_b$index"
                }
                val branches = StringBuilder()
                overrides.forEachIndexed { index, (entry, function) ->
                    branches.append("        $enumName.${entry.name} -> ${branch(function, index)}\n")
                }
                val base = declared?.bodyExpression
                val inherited = if (declared == null && overrides.size < entries.size) inheritedDefaultBehind(enum, enumName, key, memberName) else null
                if (declared == null && inherited == null) forgetInheritedDefault(enum, key)
                val arguments = parameters.joinToString(", ")
                branches.append(
                    when {
                        base != null -> "        else -> ${branch(declared, overrides.size)}\n"
                        inherited != null -> "        else -> ${if (returns) "return " else ""}this.${inherited.freeName}($arguments)\n"
                        else -> "        else -> throw IllegalStateException(\"$memberName\")\n"
                    },
                )
                val parameterList = member.valueParameters.joinToString(", ") { it.text }
                val text = "fun $memberName($parameterList)${returnType?.let { ": $it" }.orEmpty()} {\n    when (this) {\n$branches    }\n}"
                val template = factory.createFunction(text)
                for (written in template.collectDescendantsOfType<KtThisExpression>()) {
                    written.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, enumFqn)
                }
                if (inherited != null) {
                    // The default's call is the call of the function the enum answers it with, which takes the entry.
                    val qualified =
                        template.collectDescendantsOfType<KtDotQualifiedExpression> {
                            ((it.selectorExpression as? KtCallExpression)?.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() == inherited.freeName
                        }.single()
                    val call = qualified.selectorExpression as KtCallExpression
                    call.putUserData(SOURCE_CALLEE_NAME, inherited.kotlinName)
                    call.putUserData(CALL_EXTENSION_RECEIVER_BASE, enumName)
                    inherited.suffix.takeIf { it.isNotEmpty() }?.let { call.putUserData(CALL_EXTENSION_OVERLOAD_SUFFIX, it) }
                    call.putUserData(DECLARED_MEMBER_CALL, true)
                    qualified.putUserData(FREE_FUNCTION_CALL, true)
                }
                val placeholders = template.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName().startsWith("__ktox_b") }
                val bodies = overrides.map { it.second.bodyExpression!! } + listOfNotNull(base)
                for ((placeholder, bodyExpression) in placeholders.sortedBy { it.getReferencedName().removePrefix("__ktox_b").toInt() }.zip(bodies)) {
                    val node = bodyExpression.node
                    node.treeParent.removeChild(node)
                    placeholder.node.treeParent.replaceChild(placeholder.node, node)
                }
                if (declared == null) {
                    insertMoved(enumBody, member, enumBody.rBrace)
                    enumBody.node.addChild(factory.createNewLine(2).node, member.node)
                }
                // The body goes onto the ORIGINAL member, which keeps the frontend's descriptor (a fresh function has
                // none, and analysis of one is fatal). Its own body, if it had one, moved into a branch above.
                val body = template.bodyBlockExpression!!.node
                body.treeParent.removeChild(body)
                member.equalsToken?.let { member.node.removeChild(it.node) }
                member.bodyExpression?.let { member.node.removeChild(it.node) }
                member.node.addChild(factory.createWhiteSpace().node, null)
                member.node.addChild(body, null)
                member.removeModifier(org.jetbrains.kotlin.lexer.KtTokens.ABSTRACT_KEYWORD)
                member.removeModifier(org.jetbrains.kotlin.lexer.KtTokens.OPEN_KEYWORD)
                for ((_, function) in overrides) if (function !== member) function.delete()
            }
            for (entry in entries) {
                val body = entry.body ?: continue
                if (body.declarations.isEmpty()) {
                    body.delete()
                } else {
                    throw KtoxUnsupportedException(
                        "enum '$enumName' entry '${entry.name}' declares '${body.declarations.first().text.lineSequence().first()}' in its " +
                            "body (${file.name}), which is neither a function nor a property - a class or an `init` of an entry's " +
                            "own is not lowered yet. Declare it in the enum.",
                    )
                }
            }
        }
    }

    /**
     * Names the reads of [function]'s parameters as [names] names them, in the body that is about to move into a
     * function whose parameters are named so: an override may name a parameter what it likes.
     */
    private fun renameParameterReads(
        function: KtNamedFunction,
        names: List<String>,
    ) {
        val renamed =
            function.valueParameters.withIndex().mapNotNull { (index, parameter) ->
                val name = names.getOrNull(index) ?: return@mapNotNull null
                if (parameter.name == name) null else parameter to name
            }
        if (renamed.isEmpty()) return
        val body = function.bodyExpression ?: return
        for (reference in body.collectDescendantsOfType<KtNameReferenceExpression>()) {
            if (!reference.isValid) continue
            val target = KtoxAnalysis.declarationOfReference(reference) ?: continue
            val name = renamed.firstOrNull { it.first === target }?.second ?: continue
            val answered = KtoxAnalysis.typeFqnOf(reference)
            val written = factory.createExpression(name)
            answered?.let { written.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            reference.node.treeParent.replaceChild(reference.node, written.node)
        }
    }

    /**
     * The default [enum] takes for the member emitted as [key], which its entries override only in part: it stays the
     * function the enum declares for it, under a name of its own (`<name>__inherited`), and no longer answers the
     * supertype's name - the member switching on the entry does. Null when the enum takes no such default.
     */
    private fun inheritedDefaultBehind(
        enum: KtClass,
        enumName: String,
        key: String,
        memberName: String,
    ): EnumInheritedDefault? {
        val members = enum.getUserData(ENUM_ENTRY_MEMBERS).orEmpty()
        val taken = members.firstOrNull { it.inherited != null && !it.inherited.isGetter && key in it.names } ?: return null
        val default = taken.inherited!!
        val behind =
            EnumInheritedDefault(
                interfaceName = default.interfaceName,
                member = default.member,
                enumName = enumName,
                kotlinName = "${memberName}__inherited",
                suffix = default.suffix,
                freeName = enumMemberFreeName(enumName, "${key}__inherited"),
                isGetter = false,
            )
        enum.putUserData(ENUM_ENTRY_MEMBERS, members.map { if (it === taken) EnumEntryMember(names = emptyList(), inherited = behind) else it })
        return behind
    }

    /** Takes the default [enum] was recorded to take for the member emitted as [key] off the record: every entry answers it. */
    private fun forgetInheritedDefault(
        enum: KtClass,
        key: String,
    ) {
        val members = enum.getUserData(ENUM_ENTRY_MEMBERS) ?: return
        enum.putUserData(ENUM_ENTRY_MEMBERS, members.filterNot { it.inherited != null && !it.inherited.isGetter && key in it.names })
    }

    /**
     * Moves what [entry] declares for itself - a function that overrides nothing, a property - into the enum's body
     * under a name of its own, `<name>__<ENTRY>`, and names every use of it in the entry's code so, read through the
     * entry. A property with an initializer is one the enum stores for this entry alone ([ENUM_ENTRY_ONLY]); a getter
     * is the function it is.
     */
    private fun hoistEnumEntryMembers(
        enum: KtClass,
        enumName: String,
        enumFqn: String,
        entry: org.jetbrains.kotlin.psi.KtEnumEntry,
    ) {
        val body = entry.body ?: return
        val enumBody = enum.body ?: return
        val entryName = entry.name ?: return
        val hoisted =
            body.declarations.filter { declaration ->
                when (declaration) {
                    is KtNamedFunction ->
                        !declaration.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD) && declaration.receiverTypeReference == null
                    is KtProperty ->
                        !declaration.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD) &&
                            declaration.receiverTypeReference == null && declaration.delegate == null && declaration.setter?.bodyExpression == null
                    else -> false
                }
            }
        if (hoisted.isEmpty()) return
        val names = hoisted.associateWith { "${(it as KtNamedDeclaration).name}__$entryName" }
        // Every use first, while each is where the frontend saw it.
        for (reference in entry.collectDescendantsOfType<KtNameReferenceExpression>()) {
            if (!reference.isValid) continue
            val target = KtoxAnalysis.declarationOfReference(reference) ?: continue
            val name = names[target] ?: continue
            val call = (reference.parent as? KtCallExpression)?.takeIf { it.calleeExpression === reference }
            val used: KtExpression = call ?: reference
            val qualified = (used.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression === used }
            val answered = KtoxAnalysis.typeFqnOf(qualified ?: used)
            val getter = target is KtProperty && target.getter?.bodyExpression != null
            if (call != null) {
                call.getUserData(RESOLVED_CALLEE)?.let { callee ->
                    call.putUserData(
                        RESOLVED_CALLEE,
                        callee.copy(
                            memberEmission =
                                (callee.memberEmission ?: MemberEmission(name, name, "", emptyList(), false)).copy(kotlinName = name, name = name, suffix = ""),
                        ),
                    )
                }
            }
            val whole =
                qualified ?: qualifyMoved(used, "this").also { it.receiverExpression.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, enumFqn) }
            answered?.let { whole.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            (whole.receiverExpression as? KtThisExpression)?.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, enumFqn)
            when {
                call != null -> reference.replace(factory.createSimpleName(name))
                getter -> {
                    // The read of a getter is the call of the function it became.
                    val read = factory.createExpression("$name()") as KtCallExpression
                    read.putUserData(DECLARED_MEMBER_CALL, true)
                    read.putUserData(ENUM_HOISTED_GETTER, target as KtProperty)
                    reference.node.treeParent.replaceChild(reference.node, read.node)
                }
                else -> {
                    reference.replace(factory.createSimpleName(name))
                    whole.putUserData(ENUM_PROPERTY_READ, enumName)
                }
            }
        }
        for (declaration in hoisted) {
            val name = names.getValue(declaration)
            when (declaration) {
                is KtNamedFunction -> {
                    declaration.nameIdentifier?.replace(factory.createNameIdentifier(name))
                    val emission = declaration.getUserData(DECLARED_MEMBER_EMISSION) ?: MemberEmission(name, name, "", emptyList(), false)
                    declaration.putUserData(DECLARED_MEMBER_EMISSION, emission.copy(kotlinName = name, name = name, suffix = ""))
                    declaration.removeModifier(org.jetbrains.kotlin.lexer.KtTokens.PRIVATE_KEYWORD)
                    insertMoved(enumBody, declaration, enumBody.rBrace)
                    enumBody.node.addChild(factory.createNewLine(2).node, declaration.node)
                }
                is KtProperty -> {
                    val getter = declaration.getter?.bodyExpression
                    if (getter != null) {
                        val type = declaration.typeReference?.text ?: KtoxAnalysis.expressionTypeText(getter)
                        val block = declaration.getter!!.hasBlockBody()
                        val function = factory.createFunction("fun $name()${type?.let { ": $it" }.orEmpty()}" + if (block) " { __ktox_body }" else " = __ktox_body")
                        moveInto(if (block) function.bodyBlockExpression!! else function.bodyExpression!!, getter)
                        function.putUserData(SYNTHESIZED_DECLARATION, true)
                        function.putUserData(DECLARED_MEMBER_EMISSION, MemberEmission(name, name, "", emptyList(), false))
                        insertMoved(enumBody, function, enumBody.rBrace)
                        enumBody.node.addChild(factory.createNewLine(2).node, function.node)
                        for (read in enum.collectDescendantsOfType<KtCallExpression> { it.getUserData(ENUM_HOISTED_GETTER) === declaration }) {
                            read.putUserData(
                                RESOLVED_CALLEE,
                                ResolvedCallee(
                                    valueParameters = emptyList(),
                                    isExtension = false,
                                    receiverFqn = enumFqn,
                                    declaration = function,
                                    memberEmission = MemberEmission(name, name, "", emptyList(), false),
                                ),
                            )
                        }
                        declaration.node.treeParent.removeChild(declaration.node)
                    } else {
                        declaration.nameIdentifier?.replace(factory.createNameIdentifier(name))
                        declaration.putUserData(ENUM_ENTRY_ONLY, entryName)
                        declaration.removeModifier(org.jetbrains.kotlin.lexer.KtTokens.PRIVATE_KEYWORD)
                        insertMoved(enumBody, declaration, enumBody.rBrace)
                        enumBody.node.addChild(factory.createNewLine(2).node, declaration.node)
                    }
                }
                else -> Unit
            }
        }
    }

    /** Whether [function], a member of an enum, is one [lowerEnumMemberFunctions] moves out. */
    private fun isLowerableEnumMember(function: KtNamedFunction): Boolean =
        function.bodyExpression != null &&
            function.receiverTypeReference == null &&
            !function.isExternalBinding() &&
            !function.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.ABSTRACT_KEYWORD)

    /**
     * The enum [function] belongs to as a member [lowerEnumMemberFunctions] moves out, whether the move has happened
     * yet or not (a call site's file may be lowered first); null for any other function.
     */
    private fun loweredEnumOf(function: KtNamedFunction): KtClass? =
        function.getUserData(ENUM_MEMBER_OWNER)
            ?: ((function.parent as? org.jetbrains.kotlin.psi.KtClassBody)?.parent as? KtClass)
                ?.takeIf { it.isEnum() && isLowerableEnumMember(function) }

    /** The free name a lowered enum member [memberName] of [enumName] is declared and called under. */
    private fun enumMemberFreeName(
        enumName: String,
        memberName: String,
    ): String = "${enumName}_$memberName"

    /**
     * Spells out every bare name in [function] that only the enum's own scope resolves, each moved into the qualified
     * expression it becomes, so it means the same thing once the function is outside the enum:
     *  - a read or call that reaches the entry through the implicit receiver becomes `this.x`, the `this` stamped with
     *    the enum's type ([KtoxAnalysis.SYNTHESIZED_TYPE]), which the frontend never saw it have;
     *  - a read or call that reaches the enum's companion becomes `Enum.x`;
     *  - an entry of the enum (`EVEN` in `this == EVEN`) becomes `Enum.EVEN`.
     *
     * Refused when the entry's receiver is not the innermost `this` there: inside a lambda with a receiver of its own,
     * a bare `this` would name the lambda's.
     */
    private fun qualifyImplicitEntryReceiver(
        function: org.jetbrains.kotlin.psi.KtElement,
        enum: KtClass,
        enumFqn: String,
    ) {
        val calls =
            function.collectDescendantsOfType<KtCallExpression> {
                (it.parent as? KtQualifiedExpression)?.selectorExpression !== it
            }
        val names =
            function.collectDescendantsOfType<KtNameReferenceExpression> { ref ->
                val parent = ref.parent
                (parent as? KtQualifiedExpression)?.selectorExpression !== ref &&
                    (parent as? KtCallExpression)?.calleeExpression !== ref &&
                    parent !is org.jetbrains.kotlin.psi.KtValueArgumentName &&
                    parent !is org.jetbrains.kotlin.psi.KtUserType &&
                    parent !is org.jetbrains.kotlin.psi.KtCallableReferenceExpression &&
                    // The `this` of a `this` expression is no name of the program's.
                    parent !is org.jetbrains.kotlin.psi.KtInstanceExpressionWithLabel
            }
        val enumName = enum.name ?: return
        val staticNames =
            names.filter { ref ->
                val target = KtoxAnalysis.declarationOfReference(ref)
                target is org.jetbrains.kotlin.psi.KtEnumEntry && target.parent?.parent === enum
            }
        val companionMembers =
            (calls + names).filter { expression ->
                val owner = KtoxAnalysis.implicitDispatchReceiverOf(expression)?.first
                owner is KtObjectDeclaration && owner.isCompanion() && owner.containingClassOrObject === enum
            }
        // The enum's own statics - `entries`, `values()`, `valueOf(name)` - are the enum's, whatever entry reads them.
        val statics =
            (calls + names).filter { expression ->
                val reference =
                    (expression as? KtCallExpression)?.calleeExpression as? KtNameReferenceExpression
                        ?: expression as? KtNameReferenceExpression
                        ?: return@filter false
                reference.getReferencedName() in ENUM_STATICS &&
                    KtoxAnalysis.resolvedCallableFqn(reference) == "$enumFqn.${reference.getReferencedName()}"
            }
        for (expression in staticNames + companionMembers + statics) qualifyMoved(expression, enumName)
        val bare =
            (calls + names).mapNotNull { expression ->
                if (expression in staticNames || expression in companionMembers || expression in statics) return@mapNotNull null
                val (owner, innermostThere) = KtoxAnalysis.implicitDispatchReceiverOf(expression) ?: return@mapNotNull null
                // An entry's own `this` is the entry: code moved out of an entry's body reads the enum's members through it.
                val ofAnEntry = owner is org.jetbrains.kotlin.psi.KtEnumEntry && owner.parent?.parent === enum
                if (owner !== enum && !ofAnEntry) return@mapNotNull null
                val innermost = if (ofAnEntry) thisOwnerOnceLowered(expression) === enum else innermostThere
                if (!innermost) {
                    throw KtoxUnsupportedException(
                        "ktox: enum member '${(function as? KtNamedDeclaration)?.name ?: "init"}' reads its entry as '${expression.text}' from " +
                            "inside a lambda with a receiver of its own (${function.containingKtFile.name} line " +
                            "${expression.kotlinLine()}). The member is lowered to a function taking the entry, and " +
                            "there a bare `this` names the lambda's receiver. Write `this@${enum.name}` as a local first.",
                    )
                }
                expression
            }
        for (expression in bare) {
            qualifyMoved(expression, "this").receiverExpression.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, enumFqn)
        }
    }

    /** Replaces [expression] with `receiver.expression`, both moved into the new node, which it answers. */
    private fun qualifyMovedOn(
        expression: KtExpression,
        receiver: KtExpression,
    ): KtDotQualifiedExpression {
        val qualified = qualifyMoved(expression, "__ktox_receiver")
        val placeholder = qualified.receiverExpression
        placeholder.node.treeParent.replaceChild(placeholder.node, receiver.node)
        return qualified
    }

    /** Replaces [expression] with `receiver.expression`, [expression] moved into the selector, and answers the new node. */
    private fun qualifyMoved(
        expression: KtExpression,
        receiver: String,
    ): KtDotQualifiedExpression {
        val qualified = factory.createExpression("$receiver.__ktox_member") as KtDotQualifiedExpression
        // The qualified node is fresh: it carries the type the moved selector has, so a target that asks what the
        // whole read is (a String, for its concatenation) is answered.
        KtoxAnalysis.typeFqnOf(expression)?.let { qualified.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
        val node = expression.node
        node.treeParent.replaceChild(node, qualified.node)
        val placeholder = qualified.selectorExpression!!
        placeholder.node.treeParent.replaceChild(placeholder.node, node)
        return qualified
    }

    /**
     * Names a call to an enum member [lowerEnumMemberFunctions] moves out the way its declaration is named, as a free
     * call taking the entry ([FREE_FUNCTION_CALL]), with the receiver base and overload suffix a language that composes
     * its own free names reads. Returns true when [call] was one.
     */
    private fun rewriteEnumMemberCall(
        e: KtQualifiedExpression,
        call: KtCallExpression,
        calleeRef: KtNameReferenceExpression,
        source: String,
    ): Boolean {
        val callee = call.getUserData(RESOLVED_CALLEE) ?: return false
        val enum = callee.declaration?.let { loweredEnumOf(it) ?: enumTakingDefault(e.receiverExpression, it) } ?: return false
        val enumName = enum.name ?: return false
        val emission = callee.memberEmission
        // A bare entry as the receiver (`HIGH.scaled(10)` in the companion) resolved in the enum's own scope, which
        // the free call does not keep.
        (e.receiverExpression as? KtNameReferenceExpression)?.let { receiver ->
            val entry = KtoxAnalysis.declarationOfReference(receiver) as? org.jetbrains.kotlin.psi.KtEnumEntry
            if (entry != null && entry.parent?.parent === enum) qualifyMoved(receiver, enumName)
        }
        // A member extension of the enum is declared under the name it was lowered to ([lowerMemberExtensions]).
        val memberExtension = callee.valueParameters.firstOrNull()?.name == KtoxAnalysis.MEMBER_EXTENSION_RECEIVER
        call.putUserData(SOURCE_CALLEE_NAME, if (memberExtension) emission?.name ?: source else source)
        call.putUserData(CALL_EXTENSION_RECEIVER_BASE, enumName)
        emission?.suffix?.takeIf { it.isNotEmpty() }?.let { call.putUserData(CALL_EXTENSION_OVERLOAD_SUFFIX, it) }
        calleeRef.replace(factory.createSimpleName(enumMemberFreeName(enumName, emission?.name ?: source)))
        e.putUserData(FREE_FUNCTION_CALL, true)
        return true
    }

    /**
     * The enum whose entry [receiver] is, when [declaration] is an INTERFACE's function: the enum answers it with a
     * function of its own taking the entry - its override, the member its entries' overrides became
     * ([lowerEnumEntryBodies]), or the default it takes ([stampDefaultsAnEnumTakes]). Null for a receiver that is no
     * program enum's, and for any other declaration.
     */
    private fun enumTakingDefault(
        receiver: KtExpression,
        declaration: KtNamedFunction,
    ): KtClass? {
        if (declaration.receiverTypeReference != null) return null
        if (((declaration.parent as? org.jetbrains.kotlin.psi.KtClassBody)?.parent as? KtClass)?.isInterface() != true) return null
        val enumName =
            KtoxAnalysis.enumTypeName(receiver)
                ?: receiver.getUserData(KtoxAnalysis.SYNTHESIZED_TYPE)?.removeSuffix("?")?.substringAfterLast('.')
                ?: return null
        return resolution.enumsWithSupertypes.firstOrNull { it.name == enumName }
    }

    /**
     * Replaces a reference BOUND to an enum's entry - `Suit.SPADES::twice`, `entry::name`, and a bare `::twice` in the
     * enum itself - with the lambda it is: `{ a0 -> Suit.SPADES.twice(a0) }`, the receiver moved into it. An entry is
     * a bare value with no member on it, so the reference named a method the value does not have; the call in the
     * lambda is a call like any other, which the enum's lowering routes ([rewriteEnumMemberCall]).
     */
    private fun rewriteBoundEnumMemberReferences(file: KtFile) {
        var held = 0
        for (ref in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtCallableReferenceExpression>()) {
            if (!ref.isValid) continue
            val receiver = ref.receiverExpression
            if (receiver != null && referenceLhsIsUnboundType(ref, receiver)) continue
            // Asked of the pristine reference: whether its receiver is a value the program computes, held from here.
            val holds = receiver != null && KtoxAnalysis.referenceHoldsReceiver(ref)
            val target = KtoxAnalysis.referenceTargetOfReference(ref) ?: continue
            if (target.isConstructor) continue
            val enumName =
                if (receiver != null) {
                    KtoxAnalysis.enumTypeName(receiver)
                } else {
                    target.callee.declaration?.let { loweredEnumOf(it) }?.name
                } ?: continue
            val enum = resolution.resolveSymbols(enumName).filterIsInstance<KtClass>().firstOrNull { it.isEnum() } ?: continue
            if (enum.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.EXTERNAL_KEYWORD) || enum.isDefinitionSuppressed()) continue
            val argCount = target.callArity
            if (argCount > target.callee.valueParameters.size && target.varargElementTypeFqn == null) continue
            val argTypeFqns =
                (0 until argCount).map {
                    (target.valueParameterTypeFqns.getOrNull(it) ?: target.varargElementTypeFqn)?.trimEnd('?')
                }
            val member = ref.callableReference.getReferencedName()
            val params =
                argTypeFqns
                    .mapIndexed { i, fqn -> if (fqn == null) "$UNBOUND_ARG$i" else "$UNBOUND_ARG$i: ${fqn.substringAfterLast('.')}" }
                    .joinToString(", ")
            val args = (0 until argCount).joinToString(", ") { "$UNBOUND_ARG$it" }
            val bound = if (receiver != null) UNBOUND_RECEIVER else "this"
            val access = if (target.isProperty) "$bound.$member" else "$bound.$member($args)"
            val lambda =
                factory.createExpression(if (params.isEmpty()) "{ $access }" else "{ $params -> $access }")
                    as? org.jetbrains.kotlin.psi.KtLambdaExpression ?: continue
            val body = lambda.bodyExpression?.statements?.singleOrNull() as? KtQualifiedExpression ?: continue
            val call = body.selectorExpression as? KtCallExpression
            call?.valueArguments?.forEachIndexed { i, arg ->
                argTypeFqns.getOrNull(i)?.let { arg.getArgumentExpression()?.putUserData(RETURN_TYPE_FQN, it) }
            }
            if (!target.standardLibrary) call?.putUserData(RESOLVED_CALLEE, target.callee)
            if (receiver != null && holds) {
                // The entry the receiver answers is held from where the reference stood: `pick().let { e -> { e.twice() } }`.
                val heldName = "__ktox_e${held++}"
                val heldRead = factory.createExpression(heldName)
                heldRead.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, enum.fqName?.asString() ?: enumName)
                body.receiverExpression.node.let { it.treeParent.replaceChild(it, heldRead.node) }
                val wrapper = factory.createExpression("__ktox_r.let { $heldName -> __ktox_f }")
                val receiverSlot = wrapper.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_r" }.single()
                val lambdaSlot = wrapper.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_f" }.single()
                ref.node.treeParent.replaceChild(ref.node, wrapper.node)
                val receiverNode = receiver.node
                receiverNode.treeParent.removeChild(receiverNode)
                receiverSlot.node.treeParent.replaceChild(receiverSlot.node, receiverNode)
                lambdaSlot.node.treeParent.replaceChild(lambdaSlot.node, lambda.node)
                continue
            }
            if (receiver != null) {
                val slot = body.receiverExpression
                val receiverNode = receiver.node
                receiverNode.treeParent.removeChild(receiverNode)
                slot.node.treeParent.replaceChild(slot.node, receiverNode)
            } else {
                body.receiverExpression.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, enum.fqName?.asString() ?: enumName)
            }
            ref.node.treeParent.replaceChild(ref.node, lambda.node)
        }
    }

    /** Gives [loop] a braced body holding the single statement it had, moved. */
    private fun bracedLoopBodyFor(loop: org.jetbrains.kotlin.psi.KtLoopExpression): KtBlockExpression? =
        loop.body?.let { braced(it) }

    /** Replaces [content] — an unbraced branch or loop body — with a block holding it, moved, and answers the block. */
    private fun braced(content: PsiElement): KtBlockExpression {
        val block = factory.createBlock("__ktox_value")
        val placeholder = block.statements.single()
        val contentNode = content.node
        contentNode.treeParent.replaceChild(contentNode, block.node)
        placeholder.node.treeParent.replaceChild(placeholder.node, contentNode)
        return block
    }

    /**
     * Stamps [BOOLEAN_RESULT] on the selector of every safe call in [file] whose result can be `false`
     * ([KtoxAnalysis.canHoldFalse]): a Boolean property read through a chain (`h?.flags?.on`), a function value's
     * `f?.invoke()`, an `operator fun invoke` through `b?.pred()`, a result typed `Any` or a type parameter. A PRE-pass:
     * only the pristine tree has the types, and the stamp travels with the selector wherever a rewrite moves it.
     */
    private fun stampSafeResultsThatCanBeFalse(file: KtFile) {
        for (safe in file.collectDescendantsOfType<KtSafeQualifiedExpression>()) {
            if (KtoxAnalysis.canHoldFalse(safe) == true) safe.selectorExpression?.putUserData(BOOLEAN_RESULT, true)
        }
    }

    /**
     * Records on every labelled `return` in [file] what it returns from ([RETURN_TARGET]). A PRE-pass:
     * the frontend answers only for the pristine label nodes, and the stamp travels with the return
     * wherever a rewrite moves it.
     */
    private fun stampReturnTargets(file: KtFile) {
        for (ret in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtReturnExpression>()) {
            if (ret.getLabelName() == null) continue
            val target = KtoxAnalysis.labelTargetOf(ret) ?: continue
            ret.putUserData(RETURN_TARGET, (target as? org.jetbrains.kotlin.psi.KtLambdaExpression)?.functionLiteral ?: target)
        }
    }

    /**
     * Stamps both ends of every `break@label` / `continue@label` in [file] that leaves a loop other
     * than the innermost one around it: [OUTER_LOOP_JUMP] on the jump, [LOOP_JUMP_TARGET] on the loop.
     * The last pass, so the stamps describe the tree the emitters render.
     *
     * Every target rendered such a jump as its plain form, leaving the innermost loop instead, and the
     * labelled loop itself did not render at all. A jump that leaves a lambda on its way is not one of
     * these.
     */
    private fun stampOuterLoopJumps(file: KtFile) {
        val jumps = mutableListOf<Pair<org.jetbrains.kotlin.psi.KtExpressionWithLabel, org.jetbrains.kotlin.psi.KtLoopExpression>>()
        for (jump in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtExpressionWithLabel>()) {
            if (jump !is org.jetbrains.kotlin.psi.KtBreakExpression && jump !is org.jetbrains.kotlin.psi.KtContinueExpression) continue
            val label = jump.getLabelName() ?: continue
            outerLoopLeftBy(jump, label)?.let { jumps.add(jump to it) }
        }
        if (jumps.isEmpty()) return
        // Ids in document order, so a file emits the same names however its jumps were found.
        var nextId = 0
        for (loop in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtLoopExpression>()) {
            val reaching = jumps.filter { it.second === loop }.map { it.first }
            if (reaching.isEmpty()) continue
            loop.putUserData(
                LOOP_JUMP_TARGET,
                LoopJumpTarget(
                    id = nextId++,
                    breaks = reaching.any { it is org.jetbrains.kotlin.psi.KtBreakExpression },
                    continues = reaching.any { it is org.jetbrains.kotlin.psi.KtContinueExpression },
                ),
            )
        }
        for ((jump, loop) in jumps) jump.putUserData(OUTER_LOOP_JUMP, checkNotNull(loop.getUserData(LOOP_JUMP_TARGET)).id)
    }

    /**
     * The loop `break@[label]` / `continue@[label]` leaves, when that is not the innermost loop whose
     * body holds [jump]; null when it is, or when a lambda or a function lies between the two.
     */
    private fun outerLoopLeftBy(
        jump: org.jetbrains.kotlin.psi.KtExpressionWithLabel,
        label: String,
    ): org.jetbrains.kotlin.psi.KtLoopExpression? {
        var innermost: org.jetbrains.kotlin.psi.KtLoopExpression? = null
        var current: PsiElement? = jump.parent
        while (current != null) {
            when (current) {
                is org.jetbrains.kotlin.psi.KtFunctionLiteral, is KtNamedFunction, is KtClassOrObject,
                is org.jetbrains.kotlin.psi.KtPropertyAccessor, is KtFile,
                -> return null
                is org.jetbrains.kotlin.psi.KtLoopExpression -> {
                    // A jump in a loop's condition or range belongs to the loops around that loop.
                    val body = current.body
                    if (body != null && org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.isAncestor(body, jump, false)) {
                        if ((current.parent as? org.jetbrains.kotlin.psi.KtLabeledExpression)?.getLabelName() == label) {
                            return current.takeIf { innermost != null }
                        }
                        if (innermost == null) innermost = current
                    }
                }
            }
            current = current.parent
        }
        return null
    }

    /**
     * A vararg that is not the LAST parameter (`fun tag(vararg xs: Int, sep: String = ",")`):
     * Kotlin fills it from the positional arguments and reaches what follows by name, but no
     * target has a rest parameter anywhere but last — lua's `function f(..., sep)` does not even
     * parse in the game's 5.1, and the positional reordering wrote an element into the trailing
     * slot and lost it. The elements are packed here into ONE named array argument
     * (`xs = arrayOf(1, 2)`; a lone spread argument is the array already; none at all is an
     * empty array), and the declaration takes that parameter plainly (the emitters gate their
     * rest-parameter shape on the vararg being last). Subtrees MOVE: the frontend's stamps inside
     * the elements survive.
     */
    private fun packLeadingVararg(call: KtCallExpression) {
        val (paramName, supplied) = KtoxAnalysis.leadingVarargArguments(call) ?: return
        val psiArgs = supplied.filterIsInstance<KtValueArgument>()
        if (psiArgs.any { it.getArgumentName() != null }) return
        val packed: org.jetbrains.kotlin.com.intellij.lang.ASTNode =
            if (psiArgs.size == 1 && psiArgs[0].getSpreadElement() != null) {
                detachNode(psiArgs[0].getArgumentExpression() ?: return)
            } else {
                val slots = psiArgs.indices.joinToString(", ") { "__ktox_v$it" }
                val skeleton = factory.createExpression("arrayOf($slots)") as KtCallExpression
                val placeholders = skeleton.valueArguments.map { it.getArgumentExpression() ?: return }
                for ((i, arg) in psiArgs.withIndex()) {
                    val placeholder = placeholders[i].node
                    placeholder.treeParent.replaceChild(placeholder, detachNode(arg.getArgumentExpression() ?: return))
                }
                skeleton.node
            }
        val argList = call.valueArgumentList
        if (argList == null) {
            // Only a trailing lambda (`tag { }`): the list is created to hold the empty vararg.
            val created = factory.createCallArguments("($paramName = __ktox_p)")
            val holder = (created.arguments.single().getArgumentExpression() ?: return).node
            holder.treeParent.replaceChild(holder, packed)
            call.node.addChild(created.node, call.lambdaArguments.firstOrNull()?.node)
            return
        }
        // The list is rebuilt from a text skeleton (the PSI list editors reformat, which the
        // embedded compiler cannot): every kept argument keeps its name or spread, the packed
        // vararg comes last by name, and the expression nodes MOVE into their slots.
        val kept = argList.arguments.filter { it !in psiArgs }
        val slots = mutableListOf<String>()
        for ((i, arg) in kept.withIndex()) {
            val name = arg.getArgumentName()?.asName?.asString()
            val spread = if (arg.getSpreadElement() != null) "*" else ""
            slots.add(if (name != null) "$name = __ktox_k$i" else "${spread}__ktox_k$i")
        }
        slots.add("$paramName = __ktox_p")
        val rebuilt = factory.createCallArguments("(" + slots.joinToString(", ") + ")")
        val rebuiltArgs = rebuilt.arguments
        for ((i, arg) in kept.withIndex()) {
            val placeholder = (rebuiltArgs[i].getArgumentExpression() ?: return).node
            placeholder.treeParent.replaceChild(placeholder, detachNode(arg.getArgumentExpression() ?: return))
        }
        val holder = (rebuiltArgs.last().getArgumentExpression() ?: return).node
        holder.treeParent.replaceChild(holder, packed)
        argList.node.treeParent.replaceChild(argList.node, rebuilt.node)
    }

    /** [e]'s node, taken out of its tree — to be spliced elsewhere with its stamps intact. */
    private fun detachNode(e: KtExpression): org.jetbrains.kotlin.com.intellij.lang.ASTNode {
        val node = e.node
        node.treeParent.removeChild(node)
        return node
    }

    /**
     * `speaker { … }` where `speaker` is a PROPERTY whose class declares `operator fun invoke`:
     * Kotlin defines the call as `speaker.invoke { … }`, and that is the shape the tree takes —
     * the property read then goes the qualified way every read goes (implicit receiver,
     * accessor, rename) and the invoke is a member call on the value. Bare, the name was
     * claimed by whatever function shared it (a module's `speaker(token) { }` swallowed the
     * DSL block that meant its `speaker` property) or shipped as a nil global. Subtrees MOVE:
     * the frontend's stamps inside the block must survive.
     */
    private fun rewriteImplicitInvokeOnProperty(call: KtCallExpression) {
        val calleeRef = call.calleeExpression as? KtNameReferenceExpression ?: return
        if ((call.parent as? KtQualifiedExpression)?.selectorExpression === call) return
        // The value's type travels: the rewritten node is fresh, and a `"" + Money(3)` needs to know its operand is
        // an object (lua concatenated a table).
        val type = KtoxAnalysis.typeFqnOf(call)
        val skeleton = factory.createExpression("__ktox_v.invoke()") as KtQualifiedExpression
        type?.let { skeleton.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
        val skeletonCall = skeleton.selectorExpression as KtCallExpression
        val holder = call.parent.node
        val calleeNode = calleeRef.node
        call.node.removeChild(calleeNode)
        skeleton.node.replaceChild(skeleton.receiverExpression.node, calleeNode)
        val argList = call.valueArgumentList
        if (argList != null) {
            val argNode = argList.node
            call.node.removeChild(argNode)
            skeletonCall.node.replaceChild(skeletonCall.valueArgumentList!!.node, argNode)
        }
        for (lambdaArg in call.lambdaArguments.toList()) {
            val node = lambdaArg.node
            call.node.removeChild(node)
            skeletonCall.node.addChild(node, null)
        }
        holder.replaceChild(call.node, skeleton.node)
        call.getUserData(RESOLVED_CALLEE)?.let { skeletonCall.putUserData(RESOLVED_CALLEE, it) }
        call.getUserData(IMPLICIT_RECEIVER_BINDING)?.let { skeletonCall.putUserData(IMPLICIT_RECEIVER_BINDING, it) }
    }

    private fun stampSamArguments(
        call: KtElement,
        arguments: SamArguments,
    ) {
        arguments.conversions.forEach { (expression, conversion) -> expression.putUserData(SAM_CONVERSION, conversion) }
        arguments.handoffs.forEach { (expression, handoff) -> expression.putUserData(SAM_HANDOFF, handoff) }
        if (arguments.constructorCall && call is KtCallExpression) call.putUserData(SAM_CONSTRUCTOR_CALL, true)
    }

    /**
     * A SAM constructor call ([SAM_CONSTRUCTOR_CALL]) is its one converted argument: the call node gives way to the
     * argument, which keeps its conversion ([SAM_CONVERSION]) and renders as the interface's object (or the runtime's
     * comparator value). Every target had rendered a class construction around the converted value
     * (`Comparator:new(...)`, `new Comparator(...)`, an undeclared C++ type).
     */
    private fun lowerSamConstructorCalls(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid || call.getUserData(SAM_CONSTRUCTOR_CALL) != true) continue
            val argument = call.valueArguments.singleOrNull()?.getArgumentExpression() ?: continue
            val node = argument.node
            node.treeParent.removeChild(node)
            call.node.treeParent.replaceChild(call.node, node)
        }
    }

    /**
     * Records the frontend's own answers on every call ([RESOLVED_CALLEE]) and every callable
     * reference ([REFERENCE_EXTENSION_RECEIVER], [REFERENCE_LHS_IS_TYPE]) in [file].
     *
     * A PRE-pass because it is the last moment the question can be asked: the rewrites below rename
     * callees to their final target names, and a renamed callee is no longer a node the binding
     * context knows anything about.
     */
    private fun stampResolvedTargets(file: KtFile) {
        KtoxTiming.count("lower.stampResolvedCallParams") {
            file.collectDescendantsOfType<KtCallExpression>().forEach { call ->
                KtoxAnalysis.resolvedCallee(call)?.let { callee ->
                    val emission = callee.memberEmission?.let { respelledMemberEmission(it, callee.declaration) }
                    call.putUserData(RESOLVED_CALLEE, if (emission === callee.memberEmission) callee else callee.copy(memberEmission = emission))
                }
                // An inner class's construction took the outer instance it is bound through as its first argument
                // ([lowerInnerClasses]): it has no implicit receiver left.
                if (KtoxAnalysis.innerClassOuterFqn(call) == null) {
                    KtoxAnalysis.implicitReceiverBindingOf(call)?.let { call.putUserData(IMPLICIT_RECEIVER_BINDING, it) }
                }
                if (KtoxAnalysis.resolvesToStandardLibrary(call)) {
                    call.putUserData(STANDARD_LIBRARY_CALLEE, true)
                    KtoxAnalysis.topLevelFunctionPackageOf(call)?.let { call.putUserData(STANDARD_LIBRARY_TOP_LEVEL, it) }
                }
                if (KtoxAnalysis.invokesFunctionValue(call)) call.putUserData(INVOKES_FUNCTION_VALUE, true)
                if (KtoxAnalysis.invokesReceiverFunctionValue(call)) call.putUserData(RECEIVER_FUNCTION_VALUE_CALL, true)
                KtoxAnalysis.samArgumentsOf(call)?.let { stampSamArguments(call, it) }
                if (KtoxAnalysis.callsNative(call)) {
                    val qualified = call.parent as? org.jetbrains.kotlin.psi.KtQualifiedExpression
                    (qualified?.takeIf { it.selectorExpression === call } ?: call).putUserData(NATIVE_CALL_VALUE, true)
                }
                packLeadingVararg(call)
                // A program class's implicit `invoke` is a MEMBER call — its transpiled table
                // carries the method (and lua's `__call`) — for a source class and a classpath one
                // alike: a library's handle class is as much a member call from its jar as from
                // its sources. A value the ENGINE calls (an extern face such as panorama's
                // `DollarStatic` behind `$`) stays the plain call it is; the descriptors tell the
                // two apart, where a by-name test for a source declaration handed every classpath
                // handle to the method form (`self:briefing(...)`, the module as `invoke`'s first
                // argument).
                // `Money(3)` the frontend bound to the COMPANION's `operator fun invoke` (a private constructor, or none
                // that fits) is `Money.invoke(3)`: a static of the class in every target. Rendered as a construction, it
                // built a Money of 3 cents in JS and C++, silently.
                if (KtoxAnalysis.companionInvokeThroughClass(call)) {
                    rewriteImplicitInvokeOnProperty(call)
                } else if (KtoxAnalysis.operatorInvokeIsMemberCall(call)) {
                    call.putUserData(OPERATOR_INVOKE_CALL, true)
                    if (KtoxAnalysis.implicitInvokeOnProperty(call)) rewriteImplicitInvokeOnProperty(call)
                }
            }
        }
        KtoxTiming.count("lower.stampResolvedInfixCallees") {
            // A NAMED infix (`a says b`, `a or b`) is a call whose callee is the operation
            // reference; stamped like a call so the emitters route it by what the frontend
            // bound — member, extension, or stdlib operator — not by its spelling.
            file.collectDescendantsOfType<KtBinaryExpression>().forEach { binary ->
                if (binary.operationReference.operationSignTokenType == null) {
                    KtoxAnalysis.samArgumentsOf(binary)?.let { stampSamArguments(binary, it) }
                    KtoxAnalysis.resolvedInfixCallee(binary)?.let { callee ->
                        val emission = callee.memberEmission?.let { respelledMemberEmission(it, callee.declaration) }
                        binary.putUserData(RESOLVED_CALLEE, if (emission === callee.memberEmission) callee else callee.copy(memberEmission = emission))
                    }
                    if (KtoxAnalysis.infixResolvesToStandardLibrary(binary)) binary.putUserData(STANDARD_LIBRARY_CALLEE, true)
                }
            }
        }
        KtoxTiming.count("lower.stampReceiverLambdas") {
            file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtLambdaExpression>().forEach { lambda ->
                KtoxAnalysis.lambdaReceiverFqn(lambda)?.let { lambda.putUserData(RECEIVER_LAMBDA, it) }
            }
        }
        KtoxTiming.count("lower.stampStructuralEquality") {
            file.collectDescendantsOfType<KtBinaryExpression>().forEach { binary ->
                binary.resolveStructuralEqualityClassName(resolution)?.let {
                    binary.putUserData(STRUCTURAL_EQUALITY_CLASS, it)
                }
                if (binary.resolveComparesNullableOperands()) binary.putUserData(NULLABLE_EQUALITY, true)
                if (binary.resolveComparesValuesOfNoSayingType(resolution)) binary.putUserData(EQUALITY_OF_ANY, true)
                binary.resolveCharArithmetic()?.let { binary.putUserData(CHAR_ARITHMETIC, it) }
            }
            file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtUnaryExpression>().forEach { unary ->
                unary.resolveCharStep()?.let { unary.putUserData(CHAR_ARITHMETIC, it) }
            }
        }
        KtoxTiming.count("lower.stampResolvedReferences") {
            file
                .collectDescendantsOfType<org.jetbrains.kotlin.psi.KtCallableReferenceExpression>()
                .forEach { ref ->
                    KtoxAnalysis.resolvedReferenceCallee(ref)?.let { callee ->
                        // Respelled as a call's callee is (renameReservedMembers): a reference to a member sharing a
                        // property's slot, or named with a reserved word, expands to a call of the respelled name.
                        val emission = callee.memberEmission?.let { respelledMemberEmission(it, callee.declaration) }
                        ref.putUserData(RESOLVED_CALLEE, if (emission === callee.memberEmission) callee else callee.copy(memberEmission = emission))
                    }
                    KtoxAnalysis
                        .extensionReceiverFqnOfReference(ref)
                        ?.let { ref.putUserData(REFERENCE_EXTENSION_RECEIVER, it) }
                    KtoxAnalysis.extensionPropertyOfReference(ref)?.let { property ->
                        // The getter's free face, composed as the declaration emitters compose it:
                        // core's receiver prefix and the property's own emitted name.
                        val name = property.declaredNativeName() ?: property.name ?: return@let
                        val prefix =
                            property.declaredExtensionReceiverPrefix()
                                ?: property.extensionFreeReceiverPrefix(sourceClassResolver)
                        ref.putUserData(REFERENCE_EXTENSION_PROPERTY, ExtensionPropertyReference(name, prefix?.let { "${it}_$name" }))
                    }
                    KtoxAnalysis.referenceLhsIsType(ref)?.let { ref.putUserData(REFERENCE_LHS_IS_TYPE, it) }
                    KtoxAnalysis
                        .referenceStaticOwnerName(ref)
                        ?.let { ref.putUserData(REFERENCE_STATIC_OWNER, it) }
                }
        }
    }

    /**
     * Spells a bare `::name` the frontend bound to an EXTENSION through the innermost `this` as the
     * BOUND reference it is — `this::name`, carrying the frontend's stamps — so it expands the way
     * a written `recv::name` does: the extension's free face, receiver first (#213's machinery).
     *
     * A PRE-pass, asked of the pristine node. The by-name walk has no answer for the bare form: it
     * would hand the reference to the enclosing class's same-named member (`self:f(...)`) or emit
     * a bare free name (nil) — valid code calling the wrong function. A binding through an OUTER
     * receiver is left as written and refused at emission
     * ([KtExpressionTranspiler.CallableReferenceKind.Extension]).
     */
    private fun bindBareExtensionReferences(file: KtFile) {
        KtoxTiming.count("lower.bindBareExtensionReferences") {
            for (ref in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtCallableReferenceExpression>()) {
                if (ref.receiverExpression != null) continue
                // An extension FUNCTION's or PROPERTY's receiver: the frontend stamps both.
                val extensionReceiver = ref.getUserData(REFERENCE_EXTENSION_RECEIVER) ?: continue
                if (KtoxAnalysis.bareExtensionReferenceBindsInnermostThis(ref) != true) continue
                val callee = ref.getUserData(RESOLVED_CALLEE)
                val extensionProperty = ref.getUserData(REFERENCE_EXTENSION_PROPERTY)
                val bound =
                    factory.createExpression("this::${ref.callableReference.text}")
                        as? org.jetbrains.kotlin.psi.KtCallableReferenceExpression ?: continue
                // The stamps go on the element the tree holds: a replacement inserts a copy.
                val inserted = ref.replace(bound) as? org.jetbrains.kotlin.psi.KtCallableReferenceExpression ?: continue
                callee?.let { inserted.putUserData(RESOLVED_CALLEE, it) }
                inserted.putUserData(REFERENCE_EXTENSION_RECEIVER, extensionReceiver)
                extensionProperty?.let { inserted.putUserData(REFERENCE_EXTENSION_PROPERTY, it) }
            }
        }
    }

    /**
     * Rewrites a reference to a PROPERTY whose value is a function - `b::n`, `Cfg::scale`, `::made`, `::n` in a class
     * - to the lambda Kotlin defines it as, reading the property where the function is called: `{ b.n }`. The receiver
     * is the value the reference was made with: read where the lambda reads it when reading it again answers the same
     * ([KtoxAnalysis.isStableValue]), else held from where the reference stood, `mk().let { __ktox_b0 -> { __ktox_b0.n } }`.
     *
     * The emitters expanded a bound reference as a METHOD call on its receiver (`b:n(...)`, `b.n(...)`) and an object's
     * or a top-level one as the property's VALUE (`read(Cfg.scale)`): a property is no method and a number no function,
     * and where a function shared the property's name the call reached the property's slot. That a reference is a
     * property's read only the frontend can say, so core writes the read and every target renders it as any other. A
     * reference flowing into a `kotlin.reflect` slot (the layout DSL's `bind ::content`) and one whose own members are
     * read (`::field.isInitialized`) stay references. The nodes MOVE: the receiver keeps its types, the name its binding.
     */
    private fun lowerPropertyReferences(file: KtFile) {
        var held = 0
        for (ref in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtCallableReferenceExpression>()) {
            if (!ref.isValid) continue
            var outer: PsiElement = ref
            while (outer.parent is org.jetbrains.kotlin.psi.KtParenthesizedExpression) outer = outer.parent
            if ((outer.parent as? KtQualifiedExpression)?.receiverExpression === outer) continue
            val read = KtoxAnalysis.propertyReadOfReference(ref)
            if (read == null) {
                // A FUNCTION reference keeps its own rendering; only a receiver it must hold is bound first.
                if (KtoxAnalysis.referenceHoldsReceiver(ref)) holdReferenceReceiver(ref, "__ktox_b${held++}")
                continue
            }
            val receiver = ref.receiverExpression
            val heldName = "__ktox_b$held"
            val holds = receiver != null && !KtoxAnalysis.isStableValue(receiver)
            val receiverType = if (holds) KtoxAnalysis.typeFqnOf(receiver!!) else null
            val text =
                when {
                    receiver == null -> "{ __ktox_p }"
                    !holds -> "{ __ktox_r.__ktox_p }"
                    else -> "__ktox_r.let { $heldName -> { $heldName.__ktox_p } }"
                }
            if (holds) held++
            val rewritten = factory.createExpression(text)
            val nameSlot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_p" }.single()
            val readSite = (nameSlot.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression === nameSlot } ?: nameSlot
            if (holds) {
                (readSite as KtQualifiedExpression).receiverExpression.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, receiverType)
            }
            readSite.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, read.typeFqn)
            if (receiver != null) {
                val receiverSlot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_r" }.single()
                val receiverNode = receiver.node
                receiverNode.treeParent.removeChild(receiverNode)
                receiverSlot.node.treeParent.replaceChild(receiverSlot.node, receiverNode)
            }
            val nameNode = ref.callableReference.node
            nameNode.treeParent.removeChild(nameNode)
            nameSlot.node.treeParent.replaceChild(nameSlot.node, nameNode)
            if (readSite === nameSlot) nameNode.psi.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, read.typeFqn)
            ref.node.treeParent.replaceChild(ref.node, rewritten.node)
        }
    }

    /**
     * Rewrites the bound reference [ref] - `mk()::twice` - to `mk().let { name -> name::twice }`: the receiver evaluated
     * once, where the reference stands, and the reference bound to what it answered. Every target expanded a bound
     * reference as a function evaluating its receiver at each CALL (`function(...) return mk():twice(...) end`), so a
     * receiver with an effect ran it per call, and not at all before the first. The reference node itself moves, with
     * every stamp the frontend's passes put on it; only its receiver changes, to the held name, typed as it was.
     */
    private fun holdReferenceReceiver(
        ref: org.jetbrains.kotlin.psi.KtCallableReferenceExpression,
        name: String,
    ) {
        val receiver = ref.receiverExpression ?: return
        val receiverType = KtoxAnalysis.typeFqnOf(receiver)
        val rewritten = factory.createExpression("__ktox_r.let { $name -> __ktox_f }")
        val receiverSlot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_r" }.single()
        val referenceSlot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_f" }.single()
        val held = factory.createExpression(name)
        held.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, receiverType)
        ref.node.treeParent.replaceChild(ref.node, rewritten.node)
        val receiverNode = receiver.node
        ref.node.replaceChild(receiverNode, held.node)
        receiverSlot.node.treeParent.replaceChild(receiverSlot.node, receiverNode)
        referenceSlot.node.treeParent.replaceChild(referenceSlot.node, ref.node)
    }

    /**
     * Replaces every UNBOUND `Type::member` reference with the lambda Kotlin DEFINES it as —
     * `{ __ktox_r, __ktox_a0… -> __ktox_r.member(__ktox_a0…) }` — so the member's OWN rendering
     * applies to it: stdlib mappings, `@NativeName` renames, accessor-call synthesis, extension
     * routing, all of it (#253).
     *
     * A rendering-level wrapper cannot be right here, which is why every language either rejected the
     * shape or emitted a wrong one. `(recv, …args) => recv.member(…args)` is a method call under the
     * SOURCE name whatever the member is: `String::isEmpty` is not a method on a JS string or a lua
     * one, `Card::offerId` is a FIELD, and `BaseNPC::unitName` is `GetUnitName()` in-engine. Only the
     * lowering can turn the reference into the access the emitters already know how to render.
     *
     * The synthesized subtree is not analyzable, so the frontend's answers travel IN it, twice over:
     *  - each parameter is DECLARED with its type, the route
     *    [KtElementExtensions.resolveLocalVariableType] takes for a hand-written `{ it: T -> … }`, so
     *    the language modules' own receiver inference (extension routing, cpp's parameter rendering)
     *    reads it as they read any typed lambda. The SIMPLE name, for the same reason: that is what
     *    every one of those consumers normalizes a declared type to.
     *  - each parameter REFERENCE carries [RETURN_TYPE_FQN], so core resolves against the frontend's
     *    exact type instead of re-deriving one from the use site's imports — a simple name resolved
     *    there is a fabricated FQN whenever the type is not imported (#180).
     * The call itself carries [RESOLVED_CALLEE] the way [insertComponentLocals] carries
     * [DECLARED_MEMBER_CALL] — see that key's KDoc for what an unstamped synthesized call costs.
     *
     * What is deliberately left alone, to fall on core's loud rejection rather than a guess:
     *  - a reference whose target the frontend cannot name (no analysis ⇒ no arity, no receiver type);
     *  - one whose call arity is 0, i.e. a receiver already BOUND (an object's member);
     *  - one with more arguments than the target has slots to take them, vararg included.
     * A source `object` LHS is skipped too: `Cleaner::wipe` is a detached STATIC, not an unbound
     * member, and the emitters route it as one (#165).
     */
    private fun rewriteUnboundMemberReferences(file: KtFile) {
        KtoxTiming.count("lower.rewriteUnboundMemberReferences") {
            for (ref in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtCallableReferenceExpression>()) {
                val receiver = ref.receiverExpression ?: continue
                if (!referenceLhsIsUnboundType(ref, receiver)) continue
                val target = KtoxAnalysis.referenceTargetOfReference(ref) ?: continue
                val receiverTypeFqn = target.receiverTypeFqn?.trimEnd('?') ?: continue
                val argCount = target.callArity - 1
                // Past the declared slots only a TRAILING vararg can absorb arguments; anything else
                // is an arity no synthesized call could satisfy.
                if (argCount < 0 ||
                    (argCount > target.callee.valueParameters.size && target.varargElementTypeFqn == null)
                ) {
                    continue
                }
                val argTypeFqns =
                    (0 until argCount).map {
                        (target.valueParameterTypeFqns.getOrNull(it) ?: target.varargElementTypeFqn)?.trimEnd('?')
                    }
                val member = ref.callableReference.getReferencedName()
                val params =
                    (
                        listOf("$UNBOUND_RECEIVER: ${receiverTypeFqn.substringAfterLast('.')}") +
                            argTypeFqns.mapIndexed { i, fqn ->
                                if (fqn == null) "$UNBOUND_ARG$i" else "$UNBOUND_ARG$i: ${fqn.substringAfterLast('.')}"
                            }
                    ).joinToString(", ")
                val args = (0 until argCount).joinToString(", ") { "$UNBOUND_ARG$it" }
                val access =
                    if (target.isProperty) "$UNBOUND_RECEIVER.$member" else "$UNBOUND_RECEIVER.$member($args)"
                val lambda =
                    factory.createExpression("{ $params -> $access }")
                        as? org.jetbrains.kotlin.psi.KtLambdaExpression ?: continue
                val body = lambda.bodyExpression?.statements?.singleOrNull() as? KtQualifiedExpression ?: continue
                body.receiverExpression.putUserData(RETURN_TYPE_FQN, receiverTypeFqn)
                val call = body.selectorExpression as? KtCallExpression
                call?.valueArguments?.forEachIndexed { i, arg ->
                    argTypeFqns.getOrNull(i)?.let { arg.getArgumentExpression()?.putUserData(RETURN_TYPE_FQN, it) }
                }
                call?.putUserData(REFERENCE_TARGET_FQN, target.targetFqn)
                if (!target.standardLibrary) {
                    // The same carve-out [KtoxAnalysis.resolvedCallee] makes, and for its reason: a
                    // stdlib callable is emitted as the runtime's own helper, whose face is not the
                    // Kotlin declaration's.
                    // Respelled as a call's callee is ([renameReservedMembers]): a member sharing a property's slot is
                    // called by its respelled name, and the reference names that member.
                    val emission = target.callee.memberEmission?.let { respelledMemberEmission(it, target.callee.declaration) }
                    call?.putUserData(
                        RESOLVED_CALLEE,
                        if (emission === target.callee.memberEmission) target.callee else target.callee.copy(memberEmission = emission),
                    )
                } else {
                    // A standard library member's call or read is the emitters' name-based lowering, as a hand-written
                    // `x.inc()` / `s.length` is. The synthesized tree carries no binding, so the classifications the
                    // analyzed tree gets ([markStdlibEligible], [STANDARD_LIBRARY_CALLEE]) are stamped here; `Int::inc`
                    // rendered `__ktox_r.inc()`, a method no number has, in every target.
                    // Stamped from the reference's own facts: the lambda is not in the file yet, and nothing about a
                    // detached node can be asked of the analyzer.
                    body.putUserData(STDLIB_ELIGIBLE, true)
                    if (call != null) {
                        call.putUserData(STANDARD_LIBRARY_CALLEE, true)
                        if (receiverTypeFqn.substringBefore('<') in KotlinMetadata.RUNTIME_CLASS_FQNS) {
                            call.putUserData(RUNTIME_CLASS_MEMBER, true)
                        } else {
                            call.putUserData(STDLIB_ELIGIBLE, true)
                        }
                    }
                }
                ref.node.treeParent.replaceChild(ref.node, lambda.node)
            }
        }
    }

    /**
     * Lowers every MEMBER EXTENSION - a function or a property declared in a class with a receiver of its own, `fun
     * String.wrapped() = sign + this + sign` in `class Wrapper(val sign: String)` - to what a person writes where the
     * language has none: a member taking the extension receiver as its first argument,
     *
     *     fun wrapped__String(__ktox_receiver: String) = sign + __ktox_receiver + sign
     *
     * and every use of it to a call of that member on the instance Kotlin dispatched it on: `text.wrapped()` in the
     * class is `this.wrapped__String(text)`, and `with(wrapper) { "a".wrapped() }` the same call on the block's
     * receiver. A property is the function its getter is (and `set_<name>`, its setter).
     *
     * It has two receivers, and every target rendered it with one: the member was emitted as a method whose `this`
     * was both, and called as a method of the extension receiver - a string's, a number's - which has no such member.
     *
     * The name is the frontend's ([KtoxAnalysis.memberExtensionName]), so a use in another file spells it as the
     * declaration does. Everything moves by node; the receiver's type is stamped on what is written for it.
     */
    private fun lowerMemberExtensions(file: KtFile) {
        val declarations =
            file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtCallableDeclaration> { isMemberExtension(it) }
                .mapNotNull { declaration -> KtoxAnalysis.memberExtensionName(declaration)?.let { declaration to it } }
        val uses =
            file
                .collectDescendantsOfType<KtExpression> { it is KtCallExpression || it is KtNameReferenceExpression }
                .filter { (it.parent as? KtCallExpression)?.calleeExpression !== it }
                .mapNotNull { expression -> KtoxAnalysis.memberExtensionUseOf(expression)?.let { expression to it } }
        if (declarations.isEmpty() && uses.isEmpty()) return
        // What each body reads through its own extension receiver, asked while every node is where the frontend saw it.
        val receiverReads = declarations.associate { (declaration, _) -> declaration to memberExtensionReceiverReads(declaration) }
        for ((expression, use) in uses.sortedByDescending { it.first.depthInTree() }) {
            if (expression.isValid) lowerMemberExtensionUse(expression, use)
        }
        for ((declaration, name) in declarations) {
            lowerMemberExtensionDeclaration(declaration, name, receiverReads.getValue(declaration))
        }
    }

    /** Whether [declaration] is declared in a class, an object or an interface with a receiver of its own. */
    private fun isMemberExtension(declaration: PsiElement?): Boolean =
        (declaration is KtNamedFunction || declaration is KtProperty) &&
            (declaration as org.jetbrains.kotlin.psi.KtCallableDeclaration).receiverTypeReference != null &&
            declaration.parent is org.jetbrains.kotlin.psi.KtClassBody

    /**
     * The expressions in [declaration]'s body that read its EXTENSION receiver: each `this` that names it, and each
     * bare read or call that takes it as an implicit receiver (a use of another member extension aside, which
     * [lowerMemberExtensionUse] writes out).
     */
    private fun memberExtensionReceiverReads(declaration: org.jetbrains.kotlin.psi.KtCallableDeclaration): List<KtExpression> {
        val named = declaration.collectDescendantsOfType<KtThisExpression> { KtoxAnalysis.thisTargetOf(it) === declaration }
        val bare =
            declaration
                .collectDescendantsOfType<KtExpression> { it is KtCallExpression || it is KtNameReferenceExpression }
                .filter { expression ->
                    val parent = expression.parent
                    (parent as? KtQualifiedExpression)?.selectorExpression !== expression &&
                        (parent as? KtCallExpression)?.calleeExpression !== expression &&
                        parent !is org.jetbrains.kotlin.psi.KtValueArgumentName &&
                        parent !is org.jetbrains.kotlin.psi.KtUserType &&
                        parent !is org.jetbrains.kotlin.psi.KtCallableReferenceExpression &&
                        parent !is KtThisExpression &&
                        KtoxAnalysis.memberExtensionUseOf(expression) == null &&
                        KtoxAnalysis.implicitReceiverOwnersOf(expression)?.let { (dispatch, extension) ->
                            dispatch === declaration || extension === declaration
                        } == true
                }
        return named + bare
    }

    /**
     * The declaration whose receiver a bare `this` written at [at] names once the member extensions are lowered: the
     * nearest enclosing lambda or top-level declaration with a receiver, else the nearest class or object. A member
     * extension has no receiver of its own by then.
     */
    private fun thisOwnerOnceLowered(at: PsiElement): PsiElement? {
        var current: PsiElement? = at.parent
        while (current != null) {
            when (current) {
                is org.jetbrains.kotlin.psi.KtFunctionLiteral ->
                    if ((current.parent as? org.jetbrains.kotlin.psi.KtLambdaExpression)?.let { KtoxAnalysis.lambdaReceiverFqn(it) } != null) {
                        return current
                    }
                is KtNamedFunction, is KtProperty ->
                    if ((current as org.jetbrains.kotlin.psi.KtCallableDeclaration).receiverTypeReference != null && !isMemberExtension(current)) {
                        return current
                    }
                is KtClassOrObject -> return current
            }
            current = current.parent
        }
        return null
    }

    /**
     * The expression that names, at [at], the receiver [owner] gives - the `this` of a class, of an object, of a lambda
     * or of a declaration with a receiver: `__ktox_receiver` for a member extension's own, `this` for the innermost
     * one, the object's name for an object's, `this@Name` for an enclosing class's.
     */
    private fun receiverWrittenAt(
        owner: PsiElement,
        at: KtExpression,
        typeFqn: String?,
    ): KtExpression {
        if (isMemberExtension(owner)) {
            return factory.createExpression(KtoxAnalysis.MEMBER_EXTENSION_RECEIVER).also { written ->
                typeFqn?.let { written.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            }
        }
        val fqn = typeFqn ?: (owner as? KtClassOrObject)?.fqName?.asString()
        if (owner is KtObjectDeclaration && !owner.isObjectLiteral()) {
            val name = if (owner.isCompanion()) owner.containingClassOrObject?.name else owner.name
            if (name != null && thisOwnerOnceLowered(at) !== owner) return factory.createExpression(name)
        }
        if (thisOwnerOnceLowered(at) === owner) {
            return factory.createExpression("this").also { written -> fqn?.let { written.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) } }
        }
        val name =
            (owner as? KtClassOrObject)?.name
                ?: throw KtoxUnsupportedException(
                    "ktox: '${at.text}' (${KtoxUnsupportedException.locationOf(at)}) uses a member extension through a " +
                        "receiver an enclosing block gives, from inside a block with a receiver of its own. Name the " +
                        "outer receiver as a local first (`val outer = this`).",
                )
        return (factory.createExpression("this@$name") as KtThisExpression).also { written ->
            written.putUserData(THIS_TARGET, owner as KtClassOrObject)
            fqn?.let { written.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
        }
    }

    /** Replaces the node of [slot] with [moved]'s, which is taken from where it was. */
    private fun moveInto(
        slot: PsiElement,
        moved: PsiElement,
    ) {
        val node = moved.node
        node.treeParent?.removeChild(node)
        slot.node.treeParent.replaceChild(slot.node, node)
    }

    private fun lowerMemberExtensionUse(
        expression: KtExpression,
        use: KtoxAnalysis.MemberExtensionUse,
    ) {
        val qualified = (expression.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression === expression }
        val whole: KtExpression = qualified ?: expression
        val answered = KtoxAnalysis.typeFqnOf(whole)
        val dispatch = receiverWrittenAt(use.dispatchOwner, expression, null)
        val written = qualified?.receiverExpression
        val receiver =
            written
                ?: receiverWrittenAt(
                    use.extensionOwner ?: return,
                    expression,
                    use.receiverTypeFqn,
                )
        val safe = qualified is KtSafeQualifiedExpression
        if (use.isProperty) {
            // A write is the setter's call, a read the getter's.
            val assignment =
                (whole.parent as? KtBinaryExpression)?.takeIf { it.left === whole && it.operationToken == org.jetbrains.kotlin.lexer.KtTokens.EQ }
            val stepped =
                (whole.parent as? KtBinaryExpression)?.takeIf {
                    it.left === whole && it.operationToken in org.jetbrains.kotlin.lexer.KtTokens.AUGMENTED_ASSIGNMENTS
                } ?: (whole.parent as? org.jetbrains.kotlin.psi.KtUnaryExpression)?.takeIf {
                    it.operationToken == org.jetbrains.kotlin.lexer.KtTokens.PLUSPLUS || it.operationToken == org.jetbrains.kotlin.lexer.KtTokens.MINUSMINUS
                }
            if (stepped != null || (safe && assignment != null)) {
                throw KtoxUnsupportedException(
                    "ktox: '${stepped?.text ?: whole.parent.text}' (${KtoxUnsupportedException.locationOf(whole)}) steps a member " +
                        "extension property in place, which would evaluate its receiver twice. Read it into a local and " +
                        "assign the result.",
                )
            }
            val name = if (assignment != null) "set_${use.name}" else use.name
            val arguments = if (assignment != null) "__ktox_e, __ktox_v" else "__ktox_e"
            val call = "__ktox_d.$name($arguments)"
            val rewritten =
                factory.createExpression(if (safe) "__ktox_e?.let { ${KtoxAnalysis.MEMBER_EXTENSION_RECEIVER}_it -> ${call.replace("__ktox_e", "${KtoxAnalysis.MEMBER_EXTENSION_RECEIVER}_it")} }" else call)
            val target: KtExpression = assignment ?: whole
            val value = assignment?.right
            fun slot(name: String) = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == name }.single()
            moveInto(slot("__ktox_d"), dispatch)
            moveInto(slot("__ktox_e"), receiver)
            value?.let { moveInto(slot("__ktox_v"), it) }
            stampMemberExtensionCall(rewritten, safe, use, answered.takeIf { assignment == null })
            target.node.treeParent.replaceChild(target.node, rewritten.node)
            return
        }
        val call = expression as? KtCallExpression ?: return
        // The extension receiver is the call's first argument, in the argument list the call has or is given.
        // By node, and parsed: the PSI list helpers reformat through a code-style manager this environment has none of.
        val parsed = (factory.createExpression("__ktox_f(__ktox_e)") as KtCallExpression).valueArgumentList!!
        val first = parsed.arguments.single()
        val arguments = call.valueArgumentList
        if (arguments == null) {
            val after = (call.typeArgumentList ?: call.calleeExpression ?: return).node
            call.node.addChild(parsed.node, after.treeNext)
        } else {
            val next = arguments.arguments.firstOrNull()
            if (next == null) {
                arguments.node.addChild(first.node, arguments.rightParenthesis!!.node)
            } else {
                arguments.node.addChild(first.node, next.node)
                arguments.node.addChild(factory.createComma().node, next.node)
                arguments.node.addChild(factory.createWhiteSpace().node, next.node)
            }
        }
        if (safe) {
            // `text?.wrapped()` calls nothing for a null: `text?.let { this.wrapped(it) }`.
            val bound = "${KtoxAnalysis.MEMBER_EXTENSION_RECEIVER}_it"
            val rewritten = factory.createExpression("__ktox_e?.let { $bound -> __ktox_d.__ktox_c }") as KtSafeQualifiedExpression
            fun slot(name: String) = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == name }.single()
            moveInto(slot("__ktox_e"), receiver)
            moveInto(slot("__ktox_d"), dispatch)
            val boundRead = factory.createExpression(bound)
            use.receiverTypeFqn?.removeSuffix("?")?.let { boundRead.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            first.getArgumentExpression()?.let { moveInto(it, boundRead) }
            val target = whole
            val parent = target.node.treeParent
            val anchor = factory.createExpression("__ktox_hole")
            parent.replaceChild(target.node, anchor.node)
            moveInto(slot("__ktox_c"), call)
            stampMemberExtensionCall(rewritten, true, use, answered)
            parent.replaceChild(anchor.node, rewritten.node)
            return
        }
        if (qualified != null) {
            val old = qualified.receiverExpression
            val oldNode = old.node
            oldNode.treeParent.replaceChild(oldNode, dispatch.node)
            first.getArgumentExpression()?.let { moveInto(it, old) }
        } else {
            first.getArgumentExpression()?.let { moveInto(it, receiver) }
            val wrapped = qualifyMovedOn(call, dispatch)
            answered?.let { wrapped.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
        }
    }

    /** Stamps the call of a member extension property's accessor [rewritten] holds: a member of a program class, settled. */
    private fun stampMemberExtensionCall(
        rewritten: KtExpression,
        safe: Boolean,
        use: KtoxAnalysis.MemberExtensionUse,
        answered: String?,
    ) {
        val names = setOf(use.name, "set_${use.name}")
        rewritten
            .collectDescendantsOfType<KtCallExpression> { (it.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() in names }
            .forEach { call ->
                if (use.isProperty) call.putUserData(DECLARED_MEMBER_CALL, true)
                (call.parent as? KtQualifiedExpression)?.let { member ->
                    answered?.removeSuffix("?")?.let { member.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
                }
            }
        if (safe) {
            ((rewritten as? KtQualifiedExpression)?.selectorExpression as? KtCallExpression)?.putUserData(STDLIB_ELIGIBLE, true)
            rewritten
                .collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "${KtoxAnalysis.MEMBER_EXTENSION_RECEIVER}_it" }
                .forEach { read -> use.receiverTypeFqn?.removeSuffix("?")?.let { read.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) } }
        }
        answered?.let { rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
    }

    private fun lowerMemberExtensionDeclaration(
        declaration: org.jetbrains.kotlin.psi.KtCallableDeclaration,
        name: String,
        receiverReads: List<KtExpression>,
    ) {
        val receiverType = declaration.receiverTypeReference ?: return
        val receiverFqn = KtoxAnalysis.typeFqnOfTypeReference(receiverType)
        for (read in receiverReads) {
            if (!read.isValid) continue
            if (read is KtThisExpression) {
                val written = factory.createExpression(KtoxAnalysis.MEMBER_EXTENSION_RECEIVER)
                (KtoxAnalysis.typeFqnOf(read) ?: receiverFqn)?.let { written.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
                read.node.treeParent.replaceChild(read.node, written.node)
            } else {
                val written = qualifyMoved(read, KtoxAnalysis.MEMBER_EXTENSION_RECEIVER).receiverExpression
                receiverFqn?.let { written.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            }
        }
        val parameter = "${KtoxAnalysis.MEMBER_EXTENSION_RECEIVER}: ${receiverType.text}"
        declaration.putUserData(ORIGINAL_NAME, declaration.name)
        when (declaration) {
            is KtNamedFunction -> {
                // By node, and parsed, as every list this pass writes into is.
                val parameters = declaration.valueParameterList ?: return
                val added = factory.createFunction("fun __ktox_f($parameter) {}").valueParameters.single()
                val next = parameters.parameters.firstOrNull()
                if (next == null) {
                    parameters.node.addChild(added.node, parameters.rightParenthesis!!.node)
                } else {
                    parameters.node.addChild(added.node, next.node)
                    parameters.node.addChild(factory.createComma().node, next.node)
                    parameters.node.addChild(factory.createWhiteSpace().node, next.node)
                }
                // The receiver and its dot go; the name is the lowered one.
                val dot = generateSequence(receiverType.node.treeNext) { it.treeNext }.first { it.elementType == org.jetbrains.kotlin.lexer.KtTokens.DOT }
                declaration.node.removeChild(dot)
                declaration.node.removeChild(receiverType.node)
                declaration.nameIdentifier?.replace(factory.createNameIdentifier(name))
            }
            is KtProperty -> {
                // The accessors are the functions they are; the property itself holds nothing.
                val type = declaration.typeReference?.text ?: KtoxAnalysis.expressionTypeText(declaration.getter?.bodyExpression ?: return)
                val accessors =
                    listOfNotNull(
                        declaration.getter?.let { getter ->
                            Triple(getter.bodyExpression ?: return, "fun $name($parameter)${type?.let { ": $it" }.orEmpty()}", getter.hasBlockBody())
                        },
                        declaration.setter?.let { setter ->
                            val value = setter.parameter?.name ?: "value"
                            val valueType = setter.parameter?.typeReference?.text ?: type ?: return
                            Triple(setter.bodyExpression ?: return, "fun set_$name($parameter, $value: $valueType)", true)
                        },
                    )
                val modifiers = declaration.modifierList?.text?.let { "$it " }.orEmpty()
                var anchor: PsiElement = declaration
                for ((body, signature, block) in accessors) {
                    val function = factory.createFunction(modifiers + signature + if (block) " { __ktox_body }" else " = __ktox_body")
                    function.putUserData(SYNTHESIZED_DECLARATION, true)
                    val slot: PsiElement = if (block) function.bodyBlockExpression!! else function.bodyExpression!!
                    moveInto(slot, body)
                    val parent = declaration.parent
                    parent.node.addChild(function.node, anchor.node.treeNext)
                    parent.node.addChild(factory.createNewLine(2).node, function.node)
                    anchor = function
                }
                declaration.node.treeParent.removeChild(declaration.node)
            }
            else -> Unit
        }
    }

    /**
     * Rewrites `x.inc()` / `x.dec()` on a number to the `(x + 1)` / `(x - 1)` Kotlin defines them as, so every target
     * renders the arithmetic it already renders (an Int's wraps at 32 bits). The frontend's binding names the member
     * where the tree was analyzed; the lambda [rewriteUnboundMemberReferences] leaves for `Int::inc` carries the
     * receiver's type on the receiver instead. A program's own `inc()` is untouched. No target lowered the call form
     * (only the `++` it is behind), so `Int::inc` was a method no number has, in every one.
     */
    private fun lowerNamedIncDec(file: KtFile) {
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>().reversed()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val name = callee.getReferencedName()
            if ((name != "inc" && name != "dec") || call.valueArguments.isNotEmpty() || call.lambdaArguments.isNotEmpty()) continue
            val receiver = qualified.receiverExpression
            val receiverType =
                (KtoxAnalysis.typeFqnOf(receiver) ?: receiver.getUserData(RETURN_TYPE_FQN))?.removeSuffix("?") ?: continue
            if (receiverType !in NUMERIC_INC_DEC_TYPES) continue
            val bound = KtoxAnalysis.resolvedCallableFqn(callee)
            if (bound != null && bound != "$receiverType.$name") continue
            val rewritten = factory.createExpression("(__ktox_l ${if (name == "inc") "+" else "-"} 1)")
            val slot = rewritten.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_l" }.single()
            val receiverNode = receiver.node
            receiverNode.treeParent.removeChild(receiverNode)
            slot.node.treeParent.replaceChild(slot.node, receiverNode)
            rewritten.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, receiverType)
            qualified.node.treeParent.replaceChild(qualified.node, rewritten.node)
        }
    }

    /** The numbers whose `inc()` / `dec()` [lowerNamedIncDec] rewrites (a Char's steps through the alphabet, its own rule). */
    private val NUMERIC_INC_DEC_TYPES: Set<String> =
        setOf("kotlin.Int", "kotlin.Long", "kotlin.Short", "kotlin.Byte", "kotlin.Double", "kotlin.Float")

    /**
     * A lambda CALLED where it is written - `{ x: Int -> x + 1 }(3)`, `{ ... }.invoke(3)`, or the lambda
     * [rewriteUnboundMemberReferences] leaves where a reference was called, `C::f.invoke(c, 3)` - is parenthesized:
     * `({ x: Int -> x + 1 })(3)`. Kotlin reads both spellings; every target refuses the bare one - lua's
     * `function ... end(3)` and JS's `(x) => { ... }(3)` are syntax errors, and C++ cannot call a lambda it has not
     * closed either. The parentheses say nothing to Kotlin and carry the call in every target, so core writes them
     * once. The lambda node is MOVED into them (never copied), keeping the frontend's types and the stamps on it.
     */
    private fun parenthesizeLambdaCallees(file: KtFile) {
        KtoxTiming.count("lower.parenthesizeLambdaCallees") {
            val lambdas =
                file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtLambdaExpression>().filter { lambda ->
                    when (val parent = lambda.parent) {
                        is KtCallExpression -> parent.calleeExpression == lambda
                        is KtQualifiedExpression -> parent.receiverExpression == lambda
                        else -> false
                    }
                }
            for (lambda in lambdas) {
                if (!lambda.isValid) continue
                val parent = lambda.parent ?: continue
                val wrapper =
                    factory.createExpression("(0)") as? org.jetbrains.kotlin.psi.KtParenthesizedExpression ?: continue
                val placeholder = wrapper.expression ?: continue
                val wrapperNode = wrapper.node
                wrapperNode.treeParent?.removeChild(wrapperNode)
                val lambdaNode = lambda.node
                parent.node.replaceChild(lambdaNode, wrapperNode)
                wrapperNode.replaceChild(placeholder.node, lambdaNode)
            }
        }
    }

    /**
     * Whether [ref] is the UNBOUND form — its left side a TYPE whose members the call site supplies a
     * receiver for. The frontend's [REFERENCE_LHS_IS_TYPE] stamp decides; its absence falls back to
     * the source-symbol lookup the emitters used before it existed, which cannot see a CLASSPATH type
     * (#213) and so answers conservatively.
     */
    private fun referenceLhsIsUnboundType(
        ref: org.jetbrains.kotlin.psi.KtCallableReferenceExpression,
        receiver: KtExpression,
    ): Boolean {
        // A COMPANION member is a STATIC: the call site supplies no receiver, so there is nothing for
        // the rewrite to synthesize. `Card::isSet` reads as unbound here — its left side really is a
        // type — and rewriting it produced `{ r -> r.isSet() }`, calling a static as an instance
        // method on the argument it was meant to be passed.
        if (ref.referenceStaticOwner() != null) return false
        val name = (receiver as? KtNameReferenceExpression)?.getReferencedName()
        val sourceSymbol =
            name
                ?.takeUnless { receiver.isShadowedByLocalBinding(it) }
                ?.let { resolution.resolveSymbols(it).filterIsInstance<KtClassOrObject>().firstOrNull() }
        // An `object`'s member is a detached STATIC in every target — the reference names no receiver
        // to synthesize, and the emitters have their own routing for it (#152/#165).
        if (sourceSymbol is KtObjectDeclaration) return false
        return ref.getUserData(REFERENCE_LHS_IS_TYPE) ?: (sourceSymbol != null)
    }

    /**
     * Replaces every `class W(d: I) : I by d` with the members Kotlin DEFINES it as: one private
     * property holding the delegate, and one forwarder per member of `I` the class does not override
     * itself. The `by` is then dropped, so the supertype list reads `: I` and no language module can
     * meet a delegation at all.
     *
     * Nothing renders a `by` clause today and none should have to. Left alone, the delegate is not
     * even STORED — `class Wrapper(g: Greeter) : Greeter by g` emitted a constructor that discards
     * `g` and a table with no `greet`, so the interface the class publicly implements was answered by
     * a nil index at the first call. A rendering-level wrapper cannot fix it either: the member list
     * lives on the SUPERTYPE (inherited members included, classpath interfaces included), which is a
     * resolution question, and resolution is core's.
     *
     * Faithful in the two places it is easy not to be:
     *  - the delegate expression is evaluated ONCE, into the property, before any body initializer
     *    (`Greeter by makeGreeter()` calls its factory a single time, as Kotlin does);
     *  - a forwarded property reads THROUGH the delegate on every access rather than snapshotting it
     *    into a field, so a `var` behind the interface is seen changing.
     */
    private fun lowerSupertypeDelegation(file: KtFile) {
        KtoxTiming.count("lower.lowerSupertypeDelegation") {
            for (klass in file.collectDescendantsOfType<KtClassOrObject>()) {
                klass.superTypeListEntries
                    .filterIsInstance<org.jetbrains.kotlin.psi.KtDelegatedSuperTypeEntry>()
                    .forEachIndexed { index, entry -> lowerDelegation(klass, entry, index) }
            }
        }
    }

    private fun lowerDelegation(
        klass: KtClassOrObject,
        entry: org.jetbrains.kotlin.psi.KtDelegatedSuperTypeEntry,
        index: Int,
    ) {
        val supertype = entry.typeReference?.text ?: return
        val delegateExpression = entry.delegateExpression ?: return
        val members =
            KtoxAnalysis.delegatedMembersOf(entry)
                ?: throw KtoxUnsupportedException(
                    "ktox: cannot lower `$supertype by …` on '${klass.name}' (${klass.containingKtFile.name}) — the " +
                        "frontend could not name the members to forward, and a delegating class whose forwarders " +
                        "are missing answers every delegated call with a nil (line ${entry.kotlinLine()}).",
                )
        val provided = declaredMemberKeys(klass)
        val forwarded = members.filterNot { memberKey(it.name, it.isProperty, it.parameters.size) in provided }
        forwarded.firstOrNull { it.hasExtensionReceiver }?.let { member ->
            throw KtoxUnsupportedException(
                "ktox: cannot lower `$supertype by …` on '${klass.name}' (${klass.containingKtFile.name}) — " +
                    "'${member.name}' is declared with a receiver of its own, which forwards as a scoped call, " +
                    "not as a call on the delegate. Override it explicitly (line ${entry.kotlinLine()}).",
            )
        }
        // An OVERLOADED member emits under a parameter-typed name ([memberOverloadSuffix]), and the frontend's slot
        // space counts `Any`'s members, which are never forwarded but still hold their name (`toString(prefix)` beside
        // `toString()`). Each forwarder takes the emitted name of the member it forwards, and calls the delegate's by
        // that name ([forwardUnderEmittedName]): under the plain one it was a forwarder no call reached, forwarding to
        // a method the delegate does not have.

        val field = "__ktox_by$index"
        val delegateNode = delegateExpression.node
        entry.node.removeChild(delegateNode)
        entry.parent.node.replaceChild(entry.node, factory.createSuperTypeEntry(supertype).node)

        val storage = factory.createProperty("private val $field: $supertype = __ktox_e")
        storage.initializer?.let { it.parent.node.replaceChild(it.node, delegateNode) }
        val body = klass.body ?: klass.add(factory.createEmptyClassBody()) as org.jetbrains.kotlin.psi.KtClassBody
        val lBrace = body.lBrace ?: return
        val ownerFqn = klass.fqName?.asString()
        // The delegate is stored FIRST: Kotlin evaluates it before any body initializer, and a body
        // initializer is free to call a member the forwarders answer.
        // The storage holds the MOVED delegate expression, so it is moved in too (see [insertMoved]).
        registerSynthesized(ownerFqn, insertMoved(body, storage, lBrace.nextSibling))
        body.addAfter(factory.createNewLine(), lBrace)
        for (member in forwarded) {
            val declaration =
                if (member.isProperty) {
                    factory.createProperty(propertyForwarderText(member, field))
                } else {
                    factory.createFunction(functionForwarderText(member, field))
                }
            body.rBrace?.let { rBrace ->
                body.addBefore(factory.createNewLine(), rBrace)
                val inserted = body.addBefore(declaration, rBrace)
                registerSynthesized(ownerFqn, inserted)
                (inserted as? KtNamedFunction)?.let { forwardUnderEmittedName(it, member) }
                body.addBefore(factory.createNewLine(), rBrace)
            }
        }
    }

    /**
     * Gives the [forwarder] of a function [member] the name that member is emitted under, where that is not its
     * Kotlin name (an overload's `toString_String`, a `@NativeName`), and spells its call of the delegate's member
     * the same way. The forwarder is a declaration the frontend never saw, so nothing else names it.
     */
    private fun forwardUnderEmittedName(
        forwarder: KtNamedFunction,
        member: DelegatedMember,
    ) {
        val emission = member.emission ?: return
        if (!emission.routesByFrontend) return
        forwarder.putUserData(DECLARED_MEMBER_EMISSION, emission)
        val call =
            forwarder.collectDescendantsOfType<KtCallExpression> { (it.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() == member.name }
                .firstOrNull { (it.parent as? KtQualifiedExpression)?.selectorExpression === it } ?: return
        val callee = call.calleeExpression as KtNameReferenceExpression
        if (emission.name != member.name && emission.name.none { it == '.' || it == '(' || it == ')' }) {
            call.putUserData(SOURCE_CALLEE_NAME, member.name)
            callee.getReferencedNameElement().replace(factory.createNameIdentifier(emission.name))
        }
        call.putUserData(DECLARED_MEMBER_CALL, true)
    }

    /**
     * Publishes a just-inserted member to the run's symbol index — see [KtoxSymbolIndex.register]
     * for why an unregistered one is a wrong answer rather than a slow one.
     *
     * Takes the element the insertion RETURNED, never the one passed in: `addBefore`/`addAfter` copy
     * into the tree, leaving the argument a detached node that resolves to nothing.
     */
    private fun registerSynthesized(
        ownerFqn: String?,
        inserted: PsiElement?,
    ) {
        (inserted as? KtNamedDeclaration)?.let {
            it.putUserData(SYNTHESIZED_DECLARATION, true)
            KtoxSymbolIndex.current()?.register(ownerFqn, it)
        }
    }

    /**
     * Retypes the KProperty-typed parameter of every source-declared delegate OPERATOR
     * (`operator fun getValue`/`setValue`) to `String`, and rewrites the `.name` reads in its body
     * to the parameter itself.
     *
     * A delegate's `getValue(thisRef, property)` is the one place transpiled code meets
     * reflection, and neither target has a KProperty — nor could one be synthesized: it is a
     * handle on a declaration that stops existing at emission. What delegate bodies actually READ
     * off it is `name` (map-backed delegation is nothing but `map[property.name]`), and a name is
     * a String both targets already carry. So core lowers the TYPE away, and
     * [lowerPropertyDelegation] passes the property's source name at every call site.
     *
     * SCOPED to the operator functions, never a file-wide parameter walk: a plain
     * `fun log(p: KProperty<*>)` is left alone — retyping it would silently hand a string to a
     * caller still passing a callable reference. The KProperty test asks
     * [KtoxAnalysis.typeFqnOfTypeReference] (typealiases expanded, `KProperty0/1`/`KMutableProperty*`
     * included), falling back to the simple names only when analysis is unavailable.
     *
     * Any OTHER member of the scoped parameter is rejected loudly — `returnType`, `getter`, `call`
     * are reflection over a program that no longer exists, and a nil there is a delegate quietly
     * answering the wrong value forever.
     */
    /**
     * A TOP-LEVEL `var` with a custom SETTER but the default getter has no sound emission yet:
     * every write routes to `set<Name>(v)` while the property emission's accessor pair only fires
     * for a getter-BODIED property, so the setter function was never defined — a nil call at the
     * first write, with the setter's side effect silently gone. The full fix needs its own leg
     * (`field` must lower to the bare module binding, and the setter body's own `field` write
     * must not re-route through the setter); until then the shape fails the BUILD naming the
     * rewrite. Class members are unaffected — their pair emits and their `field` is `self.<name>`.
     */
    /**
     * A top-level property with an accessor body keeps its value in a storage property of its own, and has both
     * accessors written out:
     *
     *     var total: Int = 5
     *         set(value) { field = value * 2 }
     *
     * is `private var __ktox_field_total: Int = 5` and `var total: Int` with `get() = __ktox_field_total` and
     * `set(value) { __ktox_field_total = value * 2 }`. Every target renders a plain top-level property and a top-level
     * property read and written through its accessor functions; none has a place for `field` outside a class. `field`
     * was written `self.total` / `this.total` in a function that has no `self`, the initializer was dropped, and a
     * setter with no getter beside it was refused.
     */
    private fun lowerTopLevelBackingFields(file: KtFile) {
        for (property in file.declarations.filterIsInstance<KtProperty>()) {
            if (!property.isValid || property.hasDelegate() || property.receiverTypeReference != null) continue
            val getterBody = property.getter?.bodyExpression
            val setterBody = property.setter?.bodyExpression
            if (getterBody == null && setterBody == null) continue
            val name = property.name ?: continue
            val fields =
                listOfNotNull(getterBody, setterBody).flatMap { body ->
                    (listOf(body) + body.collectDescendantsOfType<KtNameReferenceExpression>())
                        .filterIsInstance<KtNameReferenceExpression>()
                        .filter { it.isBackingFieldKeyword() }
                }
            // Kotlin keeps a field for the accessor it writes itself: a `var` with one accessor has the other by default.
            val defaulted = property.isVar && (getterBody == null || setterBody == null)
            if (fields.isEmpty() && !defaulted) continue
            val type =
                property.typeReference?.text
                    ?: property.initializer?.let { KtoxAnalysis.expressionTypeText(it) }
                    ?: throw KtoxUnsupportedException(
                        "ktox: the type of top-level property '$name' (${file.name} line ${property.kotlinLine()}) is not " +
                            "known, and its storage cannot be declared without it. Declare the type.",
                    )
            val storage = "__ktox_field_$name"
            val initializer = property.initializer
            if (initializer != null) {
                val node = initializer.node
                // The `=` goes with the value it introduced.
                property.equalsToken?.let { property.node.removeChild(it.node) }
                property.node.removeChild(node)
                insertHolder(property, "private var $storage: $type = __ktox_e", node)
            } else {
                insertHolder(property, "private lateinit var $storage: $type".takeIf { property.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.LATEINIT_KEYWORD) } ?: "private var $storage: $type? = null")
            }
            if (property.typeReference == null) property.setTypeReference(factory.createType(type))
            for (field in fields) {
                if (!field.isValid) continue
                val read = factory.createExpression(storage)
                read.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, KtoxAnalysis.typeFqnOf(field))
                field.node.treeParent.replaceChild(field.node, read.node)
            }
            if (getterBody == null) {
                property.getter?.delete()
                attachAccessors(property, "val $name: $type\n    get() = $storage")
            }
            if (property.isVar && setterBody == null) {
                property.setter?.delete()
                attachAccessors(property, "var $name: $type\n    get() = $storage\n    set(value) { $storage = value }").first().delete()
            }
        }
    }

    private fun lowerKPropertyParameters(file: KtFile) {
        KtoxTiming.count("lower.lowerKPropertyParameters") {
            for (function in file.collectDescendantsOfType<KtNamedFunction>()) {
                if (function.name !in DELEGATE_OPERATOR_NAMES) continue
                if (!function.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OPERATOR_KEYWORD)) continue
                for (parameter in function.valueParameters) {
                    val declared = parameter.typeReference ?: continue
                    // The compiler's own classification of the resolved type; the spelling only
                    // where analysis is unavailable.
                    val isKProperty =
                        KtoxAnalysis.isKPropertyTypeReference(declared)
                            ?: (
                                declared.text.substringAfterLast('.').substringBefore('<').trim() in
                                    KPROPERTY_SIMPLE_NAMES
                            )
                    if (!isKProperty) continue
                    val name = parameter.name ?: continue
                    declared.parent.node.replaceChild(declared.node, factory.createType("String").node)
                    collapseKPropertyReads(function, name) { qualified ->
                        "ktox: cannot lower '$name.${qualified.selectorExpression?.text}' in " +
                            "'${function.name}' (${file.name}) — a KProperty is a handle on a " +
                            "declaration that does not survive emission, and only its `name` has " +
                            "a value either target can carry (line ${qualified.kotlinLine()})."
                    }
                }
            }
        }
    }

    /**
     * The KProperty-parameter convention, applied to one scope: every `<paramName>.name` read
     * collapses to the bare parameter (which IS the property's name string at every synthesized
     * call site), and any OTHER member read on it rejects loudly with [message] — reflection over
     * a program that no longer exists, and a nil there is a delegate quietly answering the wrong
     * value forever. Shared by the delegate OPERATORS ([lowerKPropertyParameters]) and the
     * Delegates factory callbacks ([lowerCallbackDelegatedProperty]).
     */
    private fun collapseKPropertyReads(
        scope: PsiElement,
        paramName: String,
        message: (KtQualifiedExpression) -> String,
    ) {
        for (reference in scope.collectDescendantsOfType<KtNameReferenceExpression>()) {
            if (reference.getReferencedName() != paramName) continue
            val qualified = reference.parent as? KtQualifiedExpression ?: continue
            if (qualified.receiverExpression !== reference) continue
            val member =
                (qualified.selectorExpression as? KtNameReferenceExpression)
                    ?.getReferencedName()
            if (member != "name") {
                throw KtoxUnsupportedException(message(qualified))
            }
            qualified.parent.node.replaceChild(qualified.node, factory.createExpression(paramName).node)
        }
    }

    /**
     * Replaces every member/top-level `val x: T by <delegate>` with the members Kotlin DEFINES it
     * as: a private property holding the delegate (evaluated ONCE, in declaration order), and an
     * accessor pair that calls through it on every read/write. The `by` is then gone, so no
     * language module can meet a non-lazy property delegation at all.
     *
     * Nothing renders a property `by` today and none should have to — left alone, the delegate was
     * not even STORED: `class Tagged { val tag: String by Const("real") }` emitted a constructor
     * that discards the delegate and a read of a nil field, and the JS top-level form emitted
     * `const topTag;`, a SyntaxError that costs the whole module.
     *
     * `lazy` alone stays with the emitters: their hand-rolled done-flag branches are green in all
     * five sites, and folding them in here would churn every lazy emission for zero behavior.
     * FIXME(#delegation-phase-2): fold the nine hand-rolled lazy branches (LuaPropertyTranspiler
     * x2, LuaClassTranspiler, JsPropertyTranspiler x2, JsClassTranspiler, CppPropertyTranspiler
     * x2, CppClassTranspiler) into this lowering so they cannot drift.
     *
     * Faithful in the places it is easy not to be:
     *  - the delegate expression is evaluated once, into the holder, in declaration order;
     *  - the holder is DECLARED with the delegate's type — what keeps a source delegate's
     *    `getValue` off the stdlib map routing and puts a `by map` ON it;
     *  - `thisRef` is `this` for an instance member and `null` where the emitted accessor has no
     *    receiver (top level, companion, plain object — see [passesThisRef]).
     *
     * Everything it cannot do faithfully is rejected LOUDLY: delegated locals (no accessor to
     * route through), any `kotlin.properties` delegate that is not a direct
     * `Delegates.observable/vetoable/notNull` call (those three INLINE — see
     * [lowerCallbackDelegatedProperty] and [lowerNotNullDelegatedProperty]), any delegate whose
     * `getValue` is compiled code no target emits, and any delegate analysis cannot type.
     */
    private fun lowerPropertyDelegation(file: KtFile) {
        KtoxTiming.count("lower.lowerPropertyDelegation") {
            for (property in file.collectDescendantsOfType<KtProperty>()) {
                if (property.delegate == null) continue
                lowerDelegatedProperty(property)
            }
        }
    }

    private fun lowerDelegatedProperty(property: KtProperty) {
        if (property.isLazyDelegate()) return
        val name = property.name ?: return
        val where = "'$name' (${property.containingKtFile.name}, line ${property.kotlinLine()})"
        if (property.isLocal) {
            lowerDelegatedLocal(property, where)
            return
        }
        lowerDelegate(property, where)
    }

    /**
     * A delegated LOCAL is its delegate in a local of its own and two local functions over it, the accessors a member
     * has; every read of the local is the getter's call, and every write the setter's:
     *
     *     var v: String by Const("loc")
     *
     * is `val __ktox_delegate_v: Const = Const("loc")`, `fun __ktox_delegate_v_get(): String = __ktox_delegate_v.getValue(null, "v")`
     * and `fun __ktox_delegate_v_set(value: String) { __ktox_delegate_v.setValue(null, "v", value) }`. The delegate is
     * lowered as a member's is ([lowerDelegate]: a program's own operators, a provider, a Map, `Delegates.observable`,
     * `vetoable` and `notNull`), and the accessors that lowering writes become the functions. A local has no accessor
     * to read through, so a delegated local was refused.
     */
    private fun lowerDelegatedLocal(
        property: KtProperty,
        where: String,
    ) {
        val name = property.name ?: return
        val block =
            property.parent as? KtBlockExpression
                ?: throw KtoxUnsupportedException("ktox: cannot lower `by` on the local $where — it is declared outside a block.")
        // Bound to the local by the frontend, read off before anything is rewritten.
        val uses =
            block.collectDescendantsOfType<KtNameReferenceExpression> {
                it.getReferencedName() == name && KtoxAnalysis.declarationOfReference(it) === property
            }
        val valueType = uses.firstNotNullOfOrNull { KtoxAnalysis.typeFqnOf(it) }
        lowerDelegate(property, where)
        // A delegate that was the value itself (`by lazyOf(x)`) left a plain local.
        if (property.delegate == null && property.getter == null && property.initializer != null) return
        val stem = "__ktox_delegate_$name"
        // What the delegate's lowering declared `private`, as a member's holder is: a local has no visibility.
        generateSequence(property.prevSibling) { it.prevSibling }
            .filterIsInstance<KtProperty>()
            .firstOrNull { it.name == stem }
            ?.removeModifier(org.jetbrains.kotlin.lexer.KtTokens.PRIVATE_KEYWORD)
        val type =
            property.typeReference?.text
                ?: throw KtoxUnsupportedException("ktox: cannot lower `by` on the local $where — its type is not known.")
        val getter = property.getter
        val setter = property.setter
        if (getter?.bodyExpression == null) {
            throw KtoxUnsupportedException("ktox: cannot lower `by` on the local $where — its delegate gave it no getter.")
        }

        fun functionOver(
            accessor: org.jetbrains.kotlin.psi.KtPropertyAccessor,
            header: String,
        ) {
            val body = accessor.bodyExpression ?: return
            val function =
                if (body is KtBlockExpression) factory.createFunction("$header {\n}") else factory.createFunction("$header = __ktox_body")
            val slot = function.bodyExpression!!
            val bodyNode = body.node
            bodyNode.treeParent.removeChild(bodyNode)
            slot.node.treeParent.replaceChild(slot.node, bodyNode)
            insertMoved(block, function, property)
            block.addBefore(factory.createNewLine(), property)
        }
        functionOver(getter, "fun ${stem}_get(): $type")
        if (setter?.bodyExpression != null) {
            val parameter = setter.parameter?.name ?: "value"
            functionOver(setter, "fun ${stem}_set($parameter: $type)")
        }

        fun read(): String = "${stem}_get()"

        fun stamped(expression: KtExpression): KtExpression {
            for (call in (listOf(expression) + expression.collectDescendantsOfType<KtCallExpression>()).filterIsInstance<KtCallExpression>()) {
                if (call.calleeExpression?.text == "${stem}_get") valueType?.let { call.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            }
            return expression
        }
        for (use in uses) {
            if (!use.isValid) continue
            val parent = use.parent
            val assignment = (parent as? KtBinaryExpression)?.takeIf { it.left === use }
            val compound = assignment?.let { COMPOUND_OPS[it.operationToken] }
            val step = (parent as? KtUnaryExpression)?.takeIf { it.baseExpression === use && it.operationReference.text in setOf("++", "--") }
            when {
                assignment != null && (assignment.operationToken == org.jetbrains.kotlin.lexer.KtTokens.EQ || compound != null) -> {
                    val value = assignment.right ?: continue
                    val written =
                        stamped(factory.createExpression(if (compound == null) "${stem}_set(__ktox_v)" else "${stem}_set(${read()} $compound __ktox_v)"))
                    val slot = written.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_v" }.single()
                    (slot.parent as? KtBinaryExpression)?.let { sum ->
                        carryOperatorStamps(assignment, sum)
                        valueType?.let { sum.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
                    }
                    val valueNode = value.node
                    assignment.node.removeChild(valueNode)
                    slot.node.treeParent.replaceChild(slot.node, valueNode)
                    assignment.node.treeParent.replaceChild(assignment.node, written.node)
                }

                step != null -> {
                    val op = if (step.operationReference.text == "++") "+" else "-"
                    val postfix = step is org.jetbrains.kotlin.psi.KtPostfixExpression
                    val text =
                        when {
                            step.getUserData(STEP_VALUE_READ) != true -> "${stem}_set(${read()} $op 1)"
                            postfix -> "${read()}.let { __ktox_old -> ${stem}_set(__ktox_old $op 1); __ktox_old }"
                            else -> "(${read()} $op 1).let { __ktox_new -> ${stem}_set(__ktox_new); ${read()} }"
                        }
                    val written = stamped(factory.createExpression(text))
                    for (sum in (listOf(written) + written.collectDescendantsOfType<KtBinaryExpression>()).filterIsInstance<KtBinaryExpression>()) {
                        if (sum.operationReference.text != op) continue
                        carryOperatorStamps(step, sum)
                        valueType?.let { sum.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
                    }
                    valueType?.let { written.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
                    step.node.treeParent.replaceChild(step.node, written.node)
                }

                else -> {
                    val call = stamped(factory.createExpression(read()))
                    use.node.treeParent.replaceChild(use.node, call.node)
                }
            }
        }
        property.delete()
    }

    /**
     * `val seeded: String by lazyOf("x")` is `val seeded: String = "x"`: `lazyOf` makes a Lazy that holds its value
     * from the start, so the value is computed where the property is declared and every read answers it. Answers
     * whether [property] was one.
     */
    private fun lowerLazyOfDelegate(property: KtProperty): Boolean {
        val call = property.delegate?.expression as? KtCallExpression ?: return false
        val callee = call.calleeExpression as? KtNameReferenceExpression ?: return false
        if (KtoxAnalysis.resolvedCallableFqn(callee) != "kotlin.lazyOf") return false
        val value = call.valueArguments.singleOrNull()?.getArgumentExpression() ?: return false
        val type = property.typeReference?.text ?: KtoxAnalysis.expressionTypeText(value)
        val valueNode = value.node
        valueNode.treeParent.removeChild(valueNode)
        property.takeDelegateNode()
        val template = factory.createProperty("val __ktox_p: Any = __ktox_value")
        val placeholder = template.initializer!!
        property.node.addChild(template.equalsToken!!.node.copyElement(), null)
        property.node.addChild(factory.createWhiteSpace().node, null)
        property.node.addChild(valueNode, null)
        if (property.typeReference == null && type != null) property.setTypeReference(factory.createType(type))
        return placeholder.isValid
    }

    /** Lowers the delegate of [property] to a holder and the accessors that read and write through it. */
    private fun lowerDelegate(
        property: KtProperty,
        where: String,
    ) {
        val target =
            KtoxAnalysis.propertyDelegateOf(property)
                ?: throw KtoxUnsupportedException(
                    "ktox: cannot lower `by` on $where — the frontend could not name the getValue it " +
                        "calls, and a delegated property whose accessor is missing answers nil forever.",
                )
        when {
            // FIRST: a bound provideDelegate means the expression is a PROVIDER, and every other
            // arm would store it while the accessor calls getValue on it — a method the provider
            // does not have (lua: nil method at first read; js: TypeError), from a green build.
            target.provideDelegateFqn != null -> lowerProvidedDelegatedProperty(property, target, where)
            // A `Map` by the delegate type's own supertypes — the built-in, a class under it, a
            // type parameter bounded by one — never by its spelling.
            target.delegateIsMap -> lowerMapDelegatedProperty(property, target)
            // A member of the standard library's property-delegate interfaces — what the `Delegates`
            // factories build: only the three direct factories inline.
            target.getValueIsStandardPropertyDelegate ->
                lowerDelegatesFactoryProperty(property, target, where)
            target.getValueIsSourceDeclared -> lowerCustomDelegatedProperty(property, target)
            // `by lazyOf(value)`: Kotlin's Lazy that is initialized already, which is the value.
            lowerLazyOfDelegate(property) -> Unit
            else ->
                throw KtoxUnsupportedException(
                    "ktox: cannot lower `by` on $where — its getValue is '${target.getValueFqn}', " +
                        "which is compiled code no target emits. A delegate has to be declared in " +
                        "this source set, or be `lazy` or a Map.",
                )
        }
    }

    /**
     * `val x: T by <provider>` where the frontend bound a `provideDelegate`: the DELEGATE is the
     * provider call's RESULT, not the expression. The holder stores
     * `(<provider>).provideDelegate(thisRef, "x")`, declared as the PROVIDED type (which is what
     * keeps the accessors' getValue off the stdlib map routing), and the accessors are the custom
     * arm's. Both operators must be source-declared — compiled ones are code no target emits.
     */
    private fun lowerProvidedDelegatedProperty(
        property: KtProperty,
        target: PropertyDelegateTarget,
        where: String,
    ) {
        val name = property.name ?: return
        if (!target.provideDelegateIsSourceDeclared) {
            throw KtoxUnsupportedException(
                "ktox: cannot lower `by` on $where — its provideDelegate is " +
                    "'${target.provideDelegateFqn}', which is compiled code no target emits. " +
                    "Declare the operator in this source set, or write the call out into a val " +
                    "and delegate to that.",
            )
        }
        if (!target.getValueIsSourceDeclared) {
            throw KtoxUnsupportedException(
                "ktox: cannot lower `by` on $where — the provided delegate's getValue is " +
                    "'${target.getValueFqn}', which is compiled code no target emits.",
            )
        }
        val holderType =
            target.providedTypeFqn?.removeSuffix("?")?.substringAfterLast('.')
                ?: throw KtoxUnsupportedException(
                    "ktox: cannot lower `by` on $where — analysis could not name the type its " +
                        "provideDelegate provides, and an untyped holder would route the " +
                        "delegate's getValue through the stdlib map helper.",
                )
        val holder = "__ktox_delegate_$name"
        val thisRef = if (property.passesThisRef()) "this" else "null"
        insertHolder(
            property,
            "private val $holder: $holderType = (__ktox_e).provideDelegate($thisRef, \"$name\")",
            property.takeDelegateNode(),
        )
        attachDelegateAccessors(property, target, holder, thisRef)
    }

    /**
     * `val x: T by <d>` → a private holder plus `get()`/`set()` that call through it.
     *
     * The KProperty argument is the property's SOURCE name as a string — see
     * [lowerKPropertyParameters] for why that is the only KProperty either target can carry.
     */
    private fun lowerCustomDelegatedProperty(
        property: KtProperty,
        target: PropertyDelegateTarget,
    ) {
        val name = property.name ?: return
        // The holder's declared TYPE is load-bearing, not decoration: `getValue` sits in
        // KotlinMetadata.MAP_FUNCTIONS, and only the typed holder keeps the synthesized call off
        // the map routing. An untypeable delegate is rejected rather than declared `Any`.
        val holderType =
            target.delegateTypeFqn?.removeSuffix("?")?.substringAfterLast('.')
                ?: throw KtoxUnsupportedException(
                    "ktox: cannot lower `by` on '$name' (${property.containingKtFile.name}, line " +
                        "${property.kotlinLine()}) — analysis could not type the delegate " +
                        "expression, and an untyped holder would route the delegate's getValue " +
                        "through the stdlib map helper.",
                )
        val holder = "__ktox_delegate_$name"
        val thisRef = if (property.passesThisRef()) "this" else "null"
        insertHolder(property, "private val $holder: $holderType = __ktox_e", property.takeDelegateNode())
        attachDelegateAccessors(property, target, holder, thisRef)
    }

    /**
     * The getValue/setValue accessor pair every holder-backed arm attaches (custom and provided).
     *
     * The calls are STAMPED as settled member calls against the just-typed holder: without the
     * stamp the name-keyed classifiers would reconsider them — and `getValue` is the one name the
     * stdlib map pass claims (see DECLARED_MEMBER_CALL's KDoc for what an unstamped synthesized
     * call costs).
     */
    private fun attachDelegateAccessors(
        property: KtProperty,
        target: PropertyDelegateTarget,
        holder: String,
        thisRef: String,
    ) {
        val name = property.name ?: return
        ensureDeclaredType(property, target)
        val accessors =
            attachAccessors(
                property,
                "val $name: ${target.valueTypeText}\n" +
                    "    get() = $holder.getValue($thisRef, \"$name\")" +
                    if (property.isVar) {
                        "\n    set(value) { $holder.setValue($thisRef, \"$name\", value) }"
                    } else {
                        ""
                    },
            )
        for (accessor in accessors) {
            accessor.collectDescendantsOfType<KtCallExpression>().forEach {
                it.putUserData(DECLARED_MEMBER_CALL, true)
            }
        }
    }

    /**
     * `val x: T by <map>` → `get() = <holder>.getValue("x")`, the ONE-argument stdlib call both
     * runtimes carry as `ktox_getValue` — loud on a missing key, which is what Kotlin's map
     * delegate does. A `var` writes through `put`, MutableMap's own member, for the same reason:
     * both calls are STAMPED stdlib so the emitters route them to the helpers deterministically.
     */
    private fun lowerMapDelegatedProperty(
        property: KtProperty,
        target: PropertyDelegateTarget,
    ) {
        val name = property.name ?: return
        val holder = "__ktox_delegate_$name"
        // The map as it is (`Map<String, Any?>` behind a `val theme: String`): Kotlin's delegate reads the value out and
        // casts it to the property's type. Typed as the property's own value type, a statically typed target assigned
        // the one map type to the other.
        val mapType = property.delegate?.expression?.let { KtoxAnalysis.expressionTypeText(it) }
        val mapValueType = mapType?.substringAfter(',', "")?.substringBeforeLast('>')?.trim()?.takeIf { it.isNotEmpty() }
        val casts = mapValueType != null && mapValueType != target.valueTypeText
        val holderType =
            when {
                casts -> mapType!!.replaceFirst(Regex("^(Mutable)?Map"), if (property.isVar) "MutableMap" else "Map")
                property.isVar -> "MutableMap<String, ${target.valueTypeText}>"
                else -> "Map<String, ${target.valueTypeText}>"
            }
        insertHolder(property, "private val $holder: $holderType = __ktox_e", property.takeDelegateNode())
        ensureDeclaredType(property, target)
        val read = if (casts) "$holder.getValue(\"$name\") as ${target.valueTypeText}" else "$holder.getValue(\"$name\")"
        val accessors =
            attachAccessors(
                property,
                "val $name: ${target.valueTypeText}\n" +
                    "    get() = $read" +
                    if (property.isVar) "\n    set(value) { $holder.put(\"$name\", value) }" else "",
            )
        for (accessor in accessors) {
            accessor.collectDescendantsOfType<KtCallExpression>().forEach {
                it.putUserData(STDLIB_ELIGIBLE, true)
            }
            // Read out of a map of Anys, the value is the runtime's box until the cast takes it out.
            if (casts && mapValueType?.removeSuffix("?") == "Any") {
                accessor.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS>().forEach {
                    it.left.putUserData(ANY_VALUE, true)
                }
            }
        }
    }

    /**
     * The `kotlin.properties` arm: a DIRECT `Delegates.observable/vetoable/notNull(...)` call
     * INLINES (phase 2 of the delegation lowering, pure synthesis — every emitter renders members
     * it already knows, no runtime additions); every other kotlin.properties delegate still
     * rejects loudly.
     *
     * Direct-call only, deliberately: a stored or laundered delegate instance (`by savedDelegate`,
     * `by Delegates.observable(...).also { }`, a `ReadOnlyProperty { }` SAM) has IDENTITY — two
     * properties `by` the same observable share ONE stored value — which per-property backing
     * fields cannot replicate. A direct call's instance is anonymous and unnameable, which is
     * exactly what makes the inlining sound.
     */
    private fun lowerDelegatesFactoryProperty(
        property: KtProperty,
        target: PropertyDelegateTarget,
        where: String,
    ) {
        when (target.factory) {
            DelegatesFactory.OBSERVABLE -> lowerCallbackDelegatedProperty(property, target, where, vetoes = false)
            DelegatesFactory.VETOABLE -> lowerCallbackDelegatedProperty(property, target, where, vetoes = true)
            DelegatesFactory.NOT_NULL -> lowerNotNullDelegatedProperty(property, target)
            null ->
                throw KtoxUnsupportedException(
                    "ktox: cannot lower `by` on $where — its getValue is '${target.getValueFqn}', " +
                        "and only a DIRECT kotlin.properties.Delegates.observable/vetoable/notNull " +
                        "call inlines: a stored, wrapped, or SAM-built kotlin.properties delegate " +
                        "has instance identity no per-property lowering can carry. Write the " +
                        "Delegates call in the `by` clause itself, or use a `var` with an explicit " +
                        "setter body.",
                )
        }
    }

    /**
     * `var x: T by Delegates.observable(init) { p, old, new -> body }` → the members Kotlin
     * DEFINES it as — a private holder seeded with the MOVED initial value plus an accessor pair
     * whose setter inlines the MOVED callback body:
     *
     *     private var __ktox_delegate_x: T = <init>
     *     var x: T
     *         get() = __ktox_delegate_x
     *         set(__ktox_value: T) {
     *             val __ktox_old: T = __ktox_delegate_x
     *             __ktox_delegate_x = __ktox_value
     *             <body>
     *         }
     *
     * Exact per `ObservableProperty.setValue`: old is read BEFORE the write, the callback runs
     * AFTER it (a getter read inside the body sees the new value), it fires even when old == new
     * (no equality gate), and an assignment inside the body recurses into the setter exactly as
     * Kotlin recurses into setValue. [vetoes] flips the shape to vetoable's beforeChange gate —
     * the body runs BEFORE the write and its LAST expression decides it:
     *
     *     set(__ktox_value: T) {
     *         val __ktox_old: T = __ktox_delegate_x
     *         <body but its last expression>
     *         if (<last expression>) { __ktox_delegate_x = __ktox_value }
     *     }
     *
     * so `false` → no write, an exception mid-body → no write, and a getter read during the body
     * sees the OLD value.
     *
     * The callback's parameters never become locals; their REFERENCES rewrite into the setter's
     * own names — the KProperty parameter to the property's SOURCE name as a string (the
     * [lowerKPropertyParameters] convention: `.name` reads collapse first, any other member
     * rejects), the old value to `__ktox_old`, the new value to `__ktox_value`. Load-bearing, not
     * a style choice: the idiomatic callback names its parameters `old` and `new`, and `new` is a
     * RESERVED word in JS — a synthesized `const new = …` fails the whole module to parse. The
     * rewrite is by name, so an inner declaration SHADOWING a callback parameter rejects loudly;
     * `_` parameters have no references and need nothing. A `val by Delegates.observable(...)`
     * (legal, if pointless) keeps the holder + getter and drops the callback Kotlin would never
     * call.
     */
    private fun lowerCallbackDelegatedProperty(
        property: KtProperty,
        target: PropertyDelegateTarget,
        where: String,
        vetoes: Boolean,
    ) {
        val name = property.name ?: return
        val kind = if (vetoes) "vetoable" else "observable"
        val factoryCall = property.delegateFactoryCall() ?: return
        val supplied =
            KtoxAnalysis.suppliedArguments(factoryCall)
                ?: throw KtoxUnsupportedException(
                    "ktox: cannot lower `by Delegates.$kind` on $where — analysis could not map " +
                        "the factory call's arguments.",
                )
        val initial =
            supplied["initialValue"]?.singleOrNull()?.getArgumentExpression()
                ?: throw KtoxUnsupportedException(
                    "ktox: cannot lower `by Delegates.$kind` on $where — analysis could not find " +
                        "the initialValue argument.",
                )
        val callback =
            supplied["onChange"]?.singleOrNull()?.getArgumentExpression()
                as? org.jetbrains.kotlin.psi.KtLambdaExpression
        if (property.isVar && callback == null) {
            throw KtoxUnsupportedException(
                "ktox: cannot lower `by Delegates.$kind` on $where — the callback must be a " +
                    "LITERAL lambda at the call site (a reference or a function-typed variable " +
                    "has no body to inline into the setter). Pass the lambda directly.",
            )
        }
        val bodyBlock = if (property.isVar) callback?.bodyExpression else null
        val parameters = callback?.valueParameters.orEmpty()
        val pName = parameters.getOrNull(0)?.name?.takeUnless { it == "_" }
        val oldName = parameters.getOrNull(1)?.name?.takeUnless { it == "_" }
        val newName = parameters.getOrNull(2)?.name?.takeUnless { it == "_" }
        if (vetoes && bodyBlock != null && bodyBlock.statements.isEmpty()) {
            throw KtoxUnsupportedException(
                "ktox: cannot lower `by Delegates.vetoable` on $where — the callback has no " +
                    "result expression to gate the write with.",
            )
        }
        // Rewrites run while the callback still hangs off the property (pure PSI, but the loud
        // rejections should name a tree that still exists): shadow guard, the KProperty
        // convention, the parameter-reference rewrites, then the callback's own labeled returns.
        val paramNames = setOfNotNull(pName, oldName, newName)
        if (bodyBlock != null && paramNames.isNotEmpty()) {
            bodyBlock
                .collectDescendantsOfType<KtNamedDeclaration>()
                .firstOrNull { it.name in paramNames }
                ?.let { shadow ->
                    throw KtoxUnsupportedException(
                        "ktox: cannot lower `by Delegates.$kind` on $where — '${shadow.name}' " +
                            "redeclared inside the callback SHADOWS its parameter, and the " +
                            "inlining rewrites the parameter's references by name. Rename the " +
                            "inner '${shadow.name}' (line ${shadow.kotlinLine()}).",
                    )
                }
        }
        if (bodyBlock != null && pName != null) {
            collapseKPropertyReads(callback!!, pName) { qualified ->
                "ktox: cannot lower '$pName.${qualified.selectorExpression?.text}' in the " +
                    "Delegates.$kind callback of $where — a KProperty is a handle on a " +
                    "declaration that does not survive emission, and only its `name` has a value " +
                    "either target can carry (line ${qualified.kotlinLine()})."
            }
        }
        val holder = "__ktox_delegate_$name"
        if (bodyBlock != null) {
            // Never bound as user-named locals: `new` is the IDIOMATIC callback name and a
            // RESERVED word in JS — `const new = …` fails the whole module to parse.
            pName?.let { rewriteCallbackParamReferences(bodyBlock, it, "\"$name\"") }
            oldName?.let { rewriteCallbackParamReferences(bodyBlock, it, "__ktox_old") }
            newName?.let { rewriteCallbackParamReferences(bodyBlock, it, "__ktox_value") }
        }
        val label = factoryCall.calleeExpression?.text?.substringAfterLast('.') ?: kind
        if (bodyBlock != null) rewriteCallbackReturns(bodyBlock, label, kind, where, vetoes)

        val keyword = if (property.isVar) "var" else "val"
        property.takeDelegateNode()
        val initialNode = initial.node.also { it.treeParent.removeChild(it) }
        insertHolder(property, "private $keyword $holder: ${target.valueTypeText} = __ktox_e", initialNode)
        ensureDeclaredType(property, target)

        val lines = mutableListOf<String>()
        if (oldName != null) lines += "val __ktox_old: ${target.valueTypeText} = $holder"
        if (vetoes) {
            lines += "$BODY_PLACEHOLDER()"
            lines += "if ($GATE_PLACEHOLDER) {"
            lines += "    $holder = __ktox_value"
            lines += "}"
        } else {
            lines += "$holder = __ktox_value"
            lines += "$BODY_PLACEHOLDER()"
        }
        val setterText =
            "\n    set(__ktox_value: ${target.valueTypeText}) {\n" +
                lines.joinToString("\n") { "        $it" } +
                "\n    }"
        val accessors =
            attachAccessors(
                property,
                "val $name: ${target.valueTypeText}\n    get() = $holder" +
                    if (property.isVar) setterText else "",
            )
        if (bodyBlock == null) return
        val setter = accessors.single { it.isSetter }
        val statements = bodyBlock.statements
        spliceBodyPlaceholder(setter, if (vetoes) statements.dropLast(1) else statements)
        if (vetoes) {
            val gate =
                setter.collectDescendantsOfType<KtNameReferenceExpression>()
                    .single { it.getReferencedName() == GATE_PLACEHOLDER }
            val gateNode = statements.last().node.also { it.treeParent.removeChild(it) }
            gate.parent.node.replaceChild(gate.node, gateNode)
        }
    }

    /**
     * `var x: T by Delegates.notNull()` → a NULLABLE holder plus a guarded accessor pair —
     * Kotlin's `NotNullVar` exactly, its message included:
     *
     *     private var __ktox_delegate_x: T? = null
     *     var x: T
     *         get() { val __ktox_v = __ktox_delegate_x; if (__ktox_v == null) throw …; return __ktox_v }
     *         set(__ktox_value) { __ktox_delegate_x = __ktox_value }
     *
     * The stdlib signature enforces `T : Any`, so null is an unambiguous unassigned sentinel, and
     * an unassigned read is LOUD where the recorded lateinit decision leaves reads silent. The
     * `= null` initializer is explicit and load-bearing on JS: an elided field would be
     * `undefined`, and while the emitted guard is the loose `== null` both nils satisfy, a field
     * that never exists is one emitter optimization away from a silent miss. A `val by
     * Delegates.notNull()` (legal, if pointless) keeps the getter alone and throws forever —
     * faithful.
     */
    private fun lowerNotNullDelegatedProperty(
        property: KtProperty,
        target: PropertyDelegateTarget,
    ) {
        val name = property.name ?: return
        val holder = "__ktox_delegate_$name"
        val keyword = if (property.isVar) "var" else "val"
        property.takeDelegateNode()
        insertHolder(property, "private $keyword $holder: ${target.valueTypeText}? = null")
        ensureDeclaredType(property, target)
        attachAccessors(
            property,
            "val $name: ${target.valueTypeText}\n" +
                "    get() {\n" +
                "        val __ktox_v = $holder\n" +
                "        if (__ktox_v == null) {\n" +
                "            throw IllegalStateException(\"Property $name should be initialized " +
                "before get.\")\n" +
                "        }\n" +
                "        return __ktox_v\n" +
                "    }" +
                if (property.isVar) {
                    "\n    set(__ktox_value) {\n        $holder = __ktox_value\n    }"
                } else {
                    ""
                },
        )
    }

    /**
     * The direct factory CALL in this property's `by` clause (bare or the selector of a
     * dot-qualified `Delegates.observable(...)`), or null for any other delegate expression —
     * the same unwrap [KtoxAnalysis.propertyDelegateOf] classifies
     * [PropertyDelegateTarget.factory] with.
     */
    private fun KtProperty.delegateFactoryCall(): KtCallExpression? =
        when (val expression = delegate?.expression) {
            is KtCallExpression -> expression
            is KtDotQualifiedExpression -> expression.selectorExpression as? KtCallExpression
            else -> null
        }

    /**
     * Rewrites every reference to a Delegates-callback parameter under [scope] into
     * [replacementText] — the parameter is DEFINED as that value once the body inlines, and the
     * references must not keep a name the setter never binds. Selector positions and named
     * arguments keep their names (they reference members, not the parameter); nested literals are
     * NOT skipped — a closure capturing the parameter captures the setter's replacement instead
     * (the shadow guard in [lowerCallbackDelegatedProperty] rejects redeclarations first).
     */
    private fun rewriteCallbackParamReferences(
        scope: PsiElement,
        paramName: String,
        replacementText: String,
    ) {
        for (reference in scope.collectDescendantsOfType<KtNameReferenceExpression>()) {
            if (reference.getReferencedName() != paramName) continue
            if ((reference.parent as? KtQualifiedExpression)?.selectorExpression === reference) continue
            if (reference.parent is org.jetbrains.kotlin.psi.KtValueArgumentName) continue
            reference.parent.node.replaceChild(
                reference.node,
                factory.createExpression(replacementText).node,
            )
        }
    }

    /**
     * The callback's OWN `return@<label>`s, rewritten for the setter they now live in (nested
     * literals keep theirs — they move intact and stay closures): an unvalued one becomes the
     * plain `return` the setter gives exactly Kotlin's meaning, since nothing follows the body;
     * a VALUED one — vetoable's gate riding an early exit — cannot be expressed by the
     * statements/last-expression split and rejects loudly.
     */
    private fun rewriteCallbackReturns(
        body: KtBlockExpression,
        label: String,
        kind: String,
        where: String,
        vetoes: Boolean,
    ) {
        for (ret in ownLabeledReturns(body, label)) {
            if (vetoes || ret.returnedExpression != null) {
                throw KtoxUnsupportedException(
                    "ktox: cannot lower `by Delegates.$kind` on $where — a labeled " +
                        "`return@$label` carrying the callback's result cannot survive the " +
                        "inlining (the lowered setter reads the body's LAST expression as the " +
                        "result). Restructure the callback so its last expression is the result " +
                        "(line ${ret.kotlinLine()}).",
                )
            }
            val labelNode = ret.getTargetLabel()?.node ?: continue
            labelNode.treeParent.removeChild(labelNode)
        }
    }

    /**
     * Every `return@[label]` belonging to [root]'s own level: nested literals and local functions are
     * skipped, their returns are their own.
     */
    private fun ownLabeledReturns(
        root: PsiElement,
        label: String,
    ): List<org.jetbrains.kotlin.psi.KtReturnExpression> =
        buildList {
            fun walk(node: PsiElement) {
                if (node is org.jetbrains.kotlin.psi.KtReturnExpression && node.getLabelName() == label) add(node)
                for (child in node.children) {
                    if (child is org.jetbrains.kotlin.psi.KtFunctionLiteral || child is KtNamedFunction) continue
                    walk(child)
                }
            }
            walk(root)
        }

    /**
     * Replaces the `__ktox_body()` placeholder statement under [container] with [statements],
     * MOVED in order — the lowering's discipline: moved, never re-parsed (re-parsing text loses
     * string templates and lambdas, and the frontend's stamps travel with the nodes).
     */
    private fun spliceBodyPlaceholder(
        container: PsiElement,
        statements: List<KtExpression>,
    ) {
        val placeholder =
            container.collectDescendantsOfType<KtCallExpression>()
                .single { it.calleeExpression?.text == BODY_PLACEHOLDER }
        val block = placeholder.parent
        for (statement in statements) {
            val node = statement.node
            node.treeParent.removeChild(node)
            block.node.addChild(node, placeholder.node)
            block.node.addChild(factory.createNewLine().node, placeholder.node)
        }
        block.node.removeChild(placeholder.node)
    }

    /**
     * Writes [target]'s value type onto a `by` property declared without one (`val tag by
     * Const("x")` is legal Kotlin) — the surviving property header is what every downstream
     * consumer reads (collection routing, local-variable typing, cpp's verbatim rendering).
     */
    private fun ensureDeclaredType(
        property: KtProperty,
        target: PropertyDelegateTarget,
    ) {
        if (property.typeReference == null) {
            property.setTypeReference(factory.createType(target.valueTypeText))
        }
    }

    /**
     * The `by <expr>` node, detached — spliced into the holder so the expression is MOVED, never
     * re-parsed (lowerDelegation's discipline; re-parsing text loses string templates and lambdas).
     */
    private fun KtProperty.takeDelegateNode(): org.jetbrains.kotlin.com.intellij.lang.ASTNode {
        val delegate = this.delegate!!
        val expression = delegate.expression!!.node
        delegate.node.removeChild(expression)
        delegate.node.treeParent.removeChild(delegate.node)
        return expression
    }

    /**
     * Kotlin's `thisRef`. Null for a top-level property (there is no receiver) and wherever the
     * emitted accessor is a DOT function with no `self`: a companion's, and a plain object's (the
     * def-side #152 keying — instance-like objects keep the colon face, so their `this` is real).
     */
    private fun KtProperty.passesThisRef(): Boolean {
        val owner = containingClassOrObject ?: return false
        if (owner !is KtObjectDeclaration) return true
        return !owner.isCompanion() && owner.superTypeListEntries.isNotEmpty()
    }

    /**
     * Inserts [text] (whose `__ktox_e` placeholder receives [initializer], when one is given —
     * notNull's holder keeps its literal `= null`) directly before [property]. The placeholder may
     * sit INSIDE a larger initializer (the provided arm's `(__ktox_e).provideDelegate(...)`); a
     * bare `= __ktox_e` replaces the whole initializer as before.
     */
    private fun insertHolder(
        property: KtProperty,
        text: String,
        initializer: org.jetbrains.kotlin.com.intellij.lang.ASTNode? = null,
    ) {
        val holder = factory.createProperty(text)
        if (initializer != null) {
            val declared = holder.initializer
            val placeholder =
                (declared as? KtNameReferenceExpression)?.takeIf { it.getReferencedName() == "__ktox_e" }
                    ?: declared
                        ?.collectDescendantsOfType<KtNameReferenceExpression>()
                        ?.firstOrNull { it.getReferencedName() == "__ktox_e" }
                    ?: declared
            placeholder?.let { it.parent.node.replaceChild(it.node, initializer) }
        }
        val parent = property.parent
        // The holder carries the MOVED initializer, so it is moved in too (see [insertMoved]).
        registerSynthesized(
            property.containingClassOrObject?.fqName?.asString(),
            insertMoved(parent, holder, property),
        )
        parent.addBefore(factory.createNewLine(), property)
    }

    /**
     * Puts [element] into [parent] before [anchor] (at the end when null) BY NODE, and answers it — the same object.
     *
     * PSI's `add`, `addBefore`, `addAfter` and `replace` insert a COPY. A declaration this pass BUILT around subtrees it
     * MOVED out of the source must go in by node, or the tree ends up holding copies of those subtrees: nodes the
     * frontend never analyzed, carrying none of the stamps the lowering put on them. A destructuring initializer, a
     * delegate's initializer and a class delegation's delegate each lost their types that way — C++ emitted pointer
     * arithmetic for a `"x" + n` inside them, and JS compared two data-class values by identity.
     */
    private fun <T : PsiElement> insertMoved(
        parent: PsiElement,
        element: T,
        anchor: PsiElement?,
    ): T {
        val node = element.node
        node.treeParent?.removeChild(node)
        parent.node.addChild(node, anchor?.node)
        return element
    }

    /**
     * Attaches the accessors [text] declares to [property] itself, rather than replacing it —
     * the property keeps everything the emitters read off it (visibility, `override`, its position
     * among the body's initializers). The returned accessors are the ADDED elements, taken back
     * from `add`, never the template's (see [registerSynthesized] for why).
     */
    private fun attachAccessors(
        property: KtProperty,
        text: String,
    ): List<org.jetbrains.kotlin.psi.KtPropertyAccessor> {
        val template = factory.createProperty(text)
        return buildList {
            template.getter?.let {
                add(property.add(it) as org.jetbrains.kotlin.psi.KtPropertyAccessor)
            }
            template.setter?.let {
                add(property.add(it) as org.jetbrains.kotlin.psi.KtPropertyAccessor)
            }
        }
    }

    /**
     * Everything [klass] declares ITSELF, keyed as [memberKey] — an explicit override, which Kotlin
     * generates no forwarder for, and which includes a constructor `override val`.
     */
    private fun declaredMemberKeys(klass: KtClassOrObject): Set<String> {
        val body =
            klass.body?.declarations.orEmpty().mapNotNull { declaration ->
                when (declaration) {
                    is KtNamedFunction ->
                        declaration.name?.let { memberKey(it, isProperty = false, arity = declaration.valueParameters.size) }
                    is KtProperty -> declaration.name?.let { memberKey(it, isProperty = true, arity = 0) }
                    else -> null
                }
            }
        val constructorProperties =
            klass.primaryConstructorParameters
                .filter { it.hasValOrVar() }
                .mapNotNull { it.name?.let { name -> memberKey(name, isProperty = true, arity = 0) } }
        return (body + constructorProperties).toSet()
    }

    private fun memberKey(
        name: String,
        isProperty: Boolean,
        arity: Int,
    ): String = if (isProperty) "val $name" else "fun $name/$arity"

    private fun propertyForwarderText(
        member: DelegatedMember,
        field: String,
    ): String {
        val keyword = if (member.isMutable) "var" else "val"
        val setter = if (member.isMutable) "\n    set(value) { $field.${member.name} = value }" else ""
        return "override $keyword ${member.name}: ${member.typeText}\n    get() = $field.${member.name}$setter"
    }

    private fun functionForwarderText(
        member: DelegatedMember,
        field: String,
    ): String {
        val typeParameters =
            if (member.typeParameterNames.isEmpty()) "" else member.typeParameterNames.joinToString(", ", "<", "> ")
        val parameters =
            member.parameters.joinToString(", ") {
                (if (it.isVararg) "vararg " else "") + "${it.name}: ${it.typeText}"
            }
        // A spread, because a vararg parameter arrives as the array the callee must receive back as
        // separate arguments — forwarding it whole would pass ONE argument that happens to be a list.
        val arguments = member.parameters.joinToString(", ") { (if (it.isVararg) "*" else "") + it.name }
        val call = "$field.${member.name}($arguments)"
        val body = if (member.typeText == "Unit") "{\n    $call\n}" else "{\n    return $call\n}"
        return "override ${typeParameters}fun ${member.name}($parameters): ${member.typeText} $body"
    }

    /**
     * Walks the tree maintaining the OWNER-CLASS context (needed for `this`/implicit-receiver typing —
     * mirrors the emission-time context rules: a companion object's members belong to the OUTER class).
     */
    private fun lowerChildren(
        node: PsiElement,
        owner: KtClassOrObject?,
    ) {
        for (child in node.children.toList()) {
            // Imports and the package directive are resolution INPUTS, never rewrite targets — their
            // qualified chains must stay pristine (rewriting inside an import corrupts importedFqName).
            if (child is org.jetbrains.kotlin.psi.KtImportList ||
                child is org.jetbrains.kotlin.psi.KtPackageDirective
            ) {
                continue
            }
            val childOwner =
                when {
                    child is KtObjectDeclaration && child.isCompanion() -> owner
                    child is KtClassOrObject -> child
                    else -> owner
                }
            // A rewrite's REPLACEMENT re-enters the dispatch until a fixpoint: a synthesized subtree's
            // ROOT needs the same rewriting/classification as an original node (e.g. the `let` a
            // value-position ++ expands to must receive its scope-function/stdlib stamps).
            var effective: PsiElement = child
            var previous: PsiElement? = null
            while (previous !== effective) {
                previous = effective
                effective = dispatchNode(effective, childOwner)
            }
            lowerChildren(effective, childOwner)
        }
    }

    /**
     * Runs every node-level rewrite/classification applicable to [node], returning the replacement
     * when a rewrite swapped the node out (the caller re-dispatches it) or [node] itself.
     */
    private fun dispatchNode(
        node: PsiElement,
        owner: KtClassOrObject?,
    ): PsiElement {
        var effective: PsiElement = node
        if (node is org.jetbrains.kotlin.psi.KtLambdaExpression) {
            KtoxTiming.count("lower.rewriteComponentNDestructuredLambda") {
                rewriteComponentNDestructuredLambda(node)
                rewritePositionalDestructuredLambda(node)
            }
        }
        if (node is org.jetbrains.kotlin.psi.KtForExpression) {
            KtoxTiming.count("lower.rewriteComponentNDestructuredFor") {
                rewriteComponentNDestructuredFor(node)
            }
            // BEFORE the range's own subtree is dispatched: the decomposition reads the range as
            // WRITTEN, and the step rejection below keys on this stamp already being present.
            KtoxTiming.count("lower.classifyNumericRangeLoop") { classifyNumericRangeLoop(node, owner) }
        }
        // The CALL spelling of a range operator is the INFIX spelling — normalized FIRST, so the
        // selector machinery below never sees `0.until(n)` as a method call to classify.
        if (node is KtDotQualifiedExpression) {
            KtoxTiming.count("lower.normalizeRangeOperatorCall") { normalizeRangeOperatorCall(node, owner) }
                ?.let { return it }
        }
        if (node is KtQualifiedExpression) {
            KtoxTiming.count("lower.rewriteEnumEntries") { rewriteQualifiedEnumEntries(node) }?.let { return it }
            KtoxTiming.count("lower.rewriteSelectorCallee") { rewriteSelectorCallee(node, owner) }
            KtoxTiming.count("lower.rewriteReadAccessor") { rewriteReadAccessor(node, owner) }?.let { effective = it }
        }
        if (node is KtBinaryExpression) {
            // A stepped range only exists as a for-loop range core has decomposed; anywhere else it
            // has no rendering in either dynamic target.
            KtoxTiming.count("lower.rejectSteppedRangeValue") { rejectSteppedRangeValue(node, owner) }
            val jumpGuard = KtoxTiming.count("lower.rewriteBareJumpElvis") { rewriteBareJumpElvis(node) }
            if (jumpGuard != null) return jumpGuard
            val hoisted = KtoxTiming.count("lower.hoistExpressionJumpElvis") { hoistExpressionJumpElvis(node) }
            if (hoisted != null) return hoisted
            val replaced = KtoxTiming.count("lower.rewriteSetterAssignment") { rewriteSetterAssignment(node, owner) }
            if (replaced != null) {
                effective = replaced
            } else {
                KtoxTiming.count("lower.rewriteInfixCallee") { rewriteInfixCallee(node, owner) }
                KtoxTiming.count("lower.rewriteAmbiguousInfixCall") { rewriteAmbiguousInfixCall(node, owner) }
                KtoxTiming.count("lower.classifyOperatorOverload") { classifyOperatorOverload(node, owner) }
            }
        }
        if (node is KtCallExpression) {
            KtoxTiming.count("lower.rewriteBareCallee") { rewriteBareCallee(node, owner) }
                ?.let { effective = it }
        }
        if (node is org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS) {
            KtoxTiming.count("lower.classifySafeCast") { classifySafeCast(node) }
        }
        // `is` in both its shapes. Nothing is stamped — the classifier's TEXT already names what the
        // languages check — but a classifier no runtime carries is refused here, so `is`, `as?` and
        // `filterIsInstance` agree instead of two of them silently answering false (#237).
        if (node is org.jetbrains.kotlin.psi.KtIsExpression) {
            KtoxTiming.count("lower.enforceCheckableIs") {
                enforceCheckableIsPattern(node, node.typeReference)
            }
        }
        if (node is org.jetbrains.kotlin.psi.KtWhenConditionIsPattern) {
            KtoxTiming.count("lower.enforceCheckableIs") {
                enforceCheckableIsPattern(node, node.typeReference)
            }
        }
        if (node is KtNameReferenceExpression) {
            KtoxTiming.count("lower.rewriteBackingFieldReference") { rewriteBackingFieldReference(node) }
                ?.let { return it }
            KtoxTiming.count("lower.rewriteEnumEntries") { rewriteBareEnumEntries(node, owner) }?.let { return it }
            KtoxTiming.count("lower.rewriteBareAccessorRead") { rewriteBareAccessorRead(node, owner) }
                ?.let { effective = it }
        }
        if (node is KtNamedFunction || node is KtProperty) {
            KtoxTiming.count("lower.stampExtensionReceiver") {
                stampExtensionReceiver(node as org.jetbrains.kotlin.psi.KtCallableDeclaration)
            }
        }
        if (node is KtNamedDeclaration) {
            KtoxTiming.count("lower.stampDeclaredNatives") { stampDeclaredNatives(node) }
        }
        if (node is KtUnaryExpression) {
            KtoxTiming.count("lower.rewriteIncDec") { rewriteIncDec(node, owner) }?.let { effective = it }
        }
        if (node is org.jetbrains.kotlin.psi.KtCallableReferenceExpression) {
            KtoxTiming.count("lower.rewriteCallableReference") { rewriteCallableReference(node, owner) }
        }
        if (node is KtDotQualifiedExpression) {
            KtoxTiming.count("lower.flattenNestedClassifier") { flattenNestedClassifierQualifier(node) }
                ?.let { effective = it }
        }
        return effective
    }

    /**
     * Rewrites a reference spelled with its PACKAGE — `com.acme.shared.LIMIT`, `com.acme.shared.twice(1)`,
     * `is com.acme.shared.Probe` — to its bare name, importing it.
     *
     * That spelling is legal Kotlin with no import at all, and both targets took it as written: the
     * package's first segment is a nil global in lua and a ReferenceError in a panorama script. The
     * emitters find the modules a file needs from its imports and bare names, so nothing required the
     * declaring module either. After this the reference IS the imported spelling, and emits as one.
     *
     * The selector NODE moves out of the qualified expression rather than being copied: the frontend's
     * bindings are keyed by node identity, and every stamp after this pre-pass reads them. A bare name
     * that would reach something else where it stands (a local, a member, this file's own declaration,
     * another import of that name) cannot keep its meaning in either target, so it is rejected.
     */
    private fun flattenPackageQualifiers(file: KtFile) {
        fun inHeader(element: PsiElement): Boolean =
            generateSequence(element.parent) { it.parent }.any {
                it is org.jetbrains.kotlin.psi.KtImportDirective || it is org.jetbrains.kotlin.psi.KtPackageDirective
            }
        // Everything is asked before anything moves.
        val expressions =
            file.collectDescendantsOfType<KtDotQualifiedExpression>().mapNotNull { dot ->
                val reference =
                    when (val selector = dot.selectorExpression) {
                        is KtNameReferenceExpression -> selector
                        is KtCallExpression -> selector.calleeExpression as? KtNameReferenceExpression
                        else -> null
                    } ?: return@mapNotNull null
                if (inHeader(dot) || KtoxAnalysis.packageNamedBy(reference) != null) return@mapNotNull null
                val pkg = KtoxAnalysis.packageNamedBy(dot.receiverExpression) ?: return@mapNotNull null
                val name = reference.getReferencedName()
                // A STANDARD LIBRARY declaration spelled with its package (`kotlin.random.Random.nextInt(1, 7)`,
                // `kotlin.math.abs(x)`) flattens too, unless the program declares its bare name. Every target maps the
                // standard library's modules from a file's imports, so the qualified spelling reached none of them: a nil
                // global in lua, a ReferenceError in JS. Imported, a bare name nothing else declares means what it meant,
                // to Kotlin and to every emitter's by-name routing.
                val standardLibrary = (pkg == "kotlin" || pkg.startsWith("kotlin.")) && resolution.resolveSymbols(name).isEmpty()
                if (!standardLibrary && !isProgramDeclaration("$pkg.$name", reference)) return@mapNotNull null
                Triple(dot, pkg, name)
            }
        val types =
            file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtUserType>().mapNotNull { type ->
                val reference = type.referenceExpression ?: return@mapNotNull null
                val qualifier = type.qualifier?.referenceExpression ?: return@mapNotNull null
                if (inHeader(type) || KtoxAnalysis.packageNamedBy(reference) != null) return@mapNotNull null
                val pkg = KtoxAnalysis.packageNamedBy(qualifier) ?: return@mapNotNull null
                if (!isProgramDeclaration("$pkg.${reference.getReferencedName()}", reference)) return@mapNotNull null
                Triple(type, pkg, reference.getReferencedName())
            }
        for ((dot, pkg, name) in expressions) {
            requireBareNameReaches(file, dot, pkg, name, type = false)
            importIfMissing(file, "$pkg.$name")
            val selector = dot.selectorExpression!!.node
            val parent = dot.parent.node
            dot.node.removeChild(selector)
            parent.replaceChild(dot.node, selector)
        }
        for ((type, pkg, name) in types) {
            requireBareNameReaches(file, type, pkg, name, type = true)
            importIfMissing(file, "$pkg.$name")
            type.deleteQualifier()
        }
    }

    /**
     * A declaration the PROGRAM emits — in its sources, or in a jar bundling transpiled output — which
     * [flattenPackageQualifiers] rewrites wherever it is spelled with its package. The standard library's
     * own declarations flatten only where the program declares no bare name of theirs: a qualified
     * classpath name (`kotlin.collections.List` beside a source class `List`) is routed by what the frontend
     * bound, and a declared type never emits.
     */
    private fun isProgramDeclaration(
        fqn: String,
        reference: org.jetbrains.kotlin.psi.KtSimpleNameExpression,
    ): Boolean = hasEmittedSymbol(fqn) || KtoxAnalysis.resolvesToSourceDeclaration(reference)

    /** Rejects [pkg].[name] where its bare name, at [at], would reach something else — see [flattenPackageQualifiers]. */
    private fun requireBareNameReaches(
        file: KtFile,
        at: KtElement,
        pkg: String,
        name: String,
        type: Boolean,
    ) {
        val fqn = "$pkg.$name"
        fun org.jetbrains.kotlin.psi.KtDeclaration.counts(): Boolean = (this as? KtNamedDeclaration)?.name == name && (!type || this is KtClassOrObject)
        val clash =
            when {
                !type && at is KtExpression && at.isLocalVariableName(name) -> "a local or parameter"
                file.importDirectives.any { !it.isAllUnder && (it.aliasName ?: it.importedFqName?.shortName()?.asString()) == name && it.importedFqName?.asString() != fqn } ->
                    "another import of that name"
                file.packageFqName.asString() != pkg && file.declarations.any { it.counts() } -> "a declaration of ${file.name}"
                generateSequence(at.parent) { it.parent }.filterIsInstance<KtClassOrObject>().any { owner ->
                    owner.declarations.any { it.counts() } || (!type && owner.primaryConstructorParameters.any { it.hasValOrVar() && it.name == name })
                } -> "a member in scope"
                else -> null
            } ?: return
        throw KtoxUnsupportedException(
            "ktox: `${at.text}` (${file.name}) spells $fqn with its package, but the bare name `$name` would reach $clash there — " +
                "neither target can tell the two apart. Import $fqn, or rename one of them.",
        )
    }

    /** Adds `import [fqn]` to [file] unless it already imports it under its own name. */
    private fun importIfMissing(
        file: KtFile,
        fqn: String,
    ) {
        if (file.importDirectives.any { !it.isAllUnder && it.aliasName == null && it.importedFqName?.asString() == fqn }) return
        val importList = file.importList ?: return
        val directive = factory.createImportDirective(org.jetbrains.kotlin.resolve.ImportPath(org.jetbrains.kotlin.name.FqName(fqn), false))
        // In sorted place, where an IDE puts it: the emitters require in import order, so the rewritten
        // file emits what its hand-imported twin does.
        val next = file.importDirectives.firstOrNull { (it.importedFqName?.asString() ?: "") > fqn }
        if (next == null) {
            importList.add(factory.createNewLine())
            importList.add(directive)
        } else {
            importList.addBefore(directive, next)
            importList.addBefore(factory.createNewLine(), next)
        }
    }

    /**
     * Flattens `Outer.Nested` to `Nested` when [dot]'s receiver is a source class/object and the
     * selector names a CLASSIFIER declared inside it.
     *
     * Nested scoping is ERASED at emission — a nested class or enum emits as a flat global in both
     * dynamic targets, exactly as #12 documents (and guards against colliding on). But a QUALIFIED
     * reference used to emit as written, so `EffectUtil.StatusVerdict.LANDS` rendered a member
     * chain onto an object that has no such member — a nil index that killed a consumer's battle
     * timer on the first scored status (pocket2 KTOX-ISSUES #228). Emission flattens, so the
     * reference flattens: after this rewrite the bare name resolves through the same machinery
     * every top-level classifier uses, enum sidecars included.
     *
     * What deliberately does NOT flatten:
     *  - ENUM ENTRIES. `Weather.SUN`'s selector is a [KtEnumEntry], which IS-A KtClassOrObject in
     *    PSI — without the explicit exclusion this rewrite would strip the enum qualifier off
     *    every entry read in the program.
     *  - COMPANIONS, which inline into their owner rather than emitting flat.
     *  - INTERFACES, which emit nothing to reference.
     *  - A receiver SHADOWED by a local: `val EffectUtil = …; EffectUtil.Thing` is a member read
     *    on the local, whatever the name suggests.
     */
    private fun flattenNestedClassifierQualifier(dot: KtDotQualifiedExpression): KtExpression? {
        val receiverRef =
            when (val receiver = dot.receiverExpression) {
                is KtNameReferenceExpression -> receiver
                // `A.B.C` — the receiver is itself a chain, and only its LAST segment names the
                // owner. The walk dispatches a parent BEFORE its children (lowerChildren), so this
                // node is seen while its receiver is still written `A.B`; without this arm the
                // outer dot never flattens and the inner one leaves `B.C(…)`, a member read on a
                // class that has no such member. Known-limited to two levels: the last segment must
                // itself be in the symbol index's short-name map, which holds one nested level.
                is KtDotQualifiedExpression -> receiver.selectorExpression as? KtNameReferenceExpression
                else -> null
            } ?: return null
        val receiverName = receiverRef.getReferencedName()
        if (receiverRef.isLocalVariableName(receiverName)) return null
        val selectorName =
            when (val selector = dot.selectorExpression) {
                is KtNameReferenceExpression -> selector.getReferencedName()
                is KtCallExpression -> (selector.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
                else -> null
            } ?: return null
        val outer =
            resolution.resolveSymbols(receiverName).filterIsInstance<KtClassOrObject>().firstOrNull()
                ?: return null
        if (outer is org.jetbrains.kotlin.psi.KtEnumEntry) return null
        val nested =
            outer.declarations
                .filterIsInstance<KtClassOrObject>()
                .firstOrNull { it.name == selectorName } ?: return null
        if (nested is org.jetbrains.kotlin.psi.KtEnumEntry) return null
        if ((nested as? org.jetbrains.kotlin.psi.KtObjectDeclaration)?.isCompanion() == true) return null
        // The selector IS the flattened form — a bare name or a bare call — so it replaces the
        // whole qualified expression in place, MOVED: `replace` would put a copy there, and a copied call's
        // arguments are nodes the frontend never analyzed (see [insertMoved]).
        val selector = dot.selectorExpression!!
        val selectorNode = selector.node
        dot.node.removeChild(selectorNode)
        dot.parent.node.replaceChild(dot.node, selectorNode)
        return selector
    }

    /**
     * A TYPE written with a nested classifier's qualifier - `is Shape.Circle`, `as Outer.Nested`, `val x: Outer.Nested`
     * - loses the qualifier, as an expression's does ([flattenNestedClassifierQualifier]): every target emits a nested
     * class flat, and `ktox_isinstance(s, Shape.Circle)` / `s instanceof Shape.Circle` read a member the owner has no
     * runtime face for (a nil, a TypeError; a sealed class's `when` fell to NoWhenBranchMatched). The same exclusions:
     * an enum entry and a companion. A nested interface is flat like a nested class: `class Both : Contract.Marked`
     * takes `Marked`'s defaults by that name.
     */
    private fun flattenNestedTypeQualifiers(file: KtFile) {
        for (userType in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtUserType>()) {
            if (!userType.isValid) continue
            val qualifier = userType.qualifier ?: continue
            val outerName = qualifier.referencedName ?: continue
            val nestedName = userType.referencedName ?: continue
            val outer = resolution.resolveSymbols(outerName).filterIsInstance<KtClassOrObject>().firstOrNull() ?: continue
            if (outer is org.jetbrains.kotlin.psi.KtEnumEntry) continue
            val nested = outer.declarations.filterIsInstance<KtClassOrObject>().firstOrNull { it.name == nestedName } ?: continue
            if (nested is org.jetbrains.kotlin.psi.KtEnumEntry) continue
            if ((nested as? org.jetbrains.kotlin.psi.KtObjectDeclaration)?.isCompanion() == true) continue
            val arguments = userType.typeArgumentList?.text ?: ""
            val flat = factory.createType(nestedName + arguments).typeElement ?: continue
            userType.replace(flat)
        }
    }

    /**
     * A Kotlin LOCAL (or function/lambda parameter) whose name some target cannot carry is renamed `name_`
     * ([KotlinMetadata.RESERVED_LOCAL_NAMES]), or `name__` and so on when the file already uses `name_`. A local
     * named `ktox_…` renames the same way: ktox's own runtime helpers are globals of that spelling in every target,
     * and `val ktox_tostring = 5` shadowed the one the next string template called ("attempt to call number").
     *
     * A TOP-LEVEL function or property named with a word ITS OWN target reserves ([reservedTopLevelNames]) renames
     * too, and so does every reference the frontend binds to it, in whichever file: a top-level declaration is a
     * global `function delete()` / `const new` in JS and C++, which no grammar of theirs carries, where a member is
     * reached through its owner and can be spelled. Only its own target's words: a top-level declaration is the
     * module's face, called by name from the target's own side (a console, a KV file, a panorama attribute,
     * hand-written code), and a lua `register()` renamed for C++'s keyword left every such caller with a nil. Each
     * file respells the name on its own, by the same rule, so a caller in another file and the declaration agree —
     * as long as neither file already uses `name_` for something else, which is the price of not having a
     * cross-file pass.
     *
     * `self` SHADOWS Lua's implicit method receiver: `val self = effect.self; processEffect(self, ...)` emitted
     * `local self = effect.self; self:processEffect(self, ...)` - the intra-class call dispatched on the EFFECT table,
     * nil method in-engine (#106, pocket2 GenericAbilityExecution). Kotlin has no implicit `self`, so every bare `self`
     * is a USER binding. Lua's reserved words that Kotlin allows as names are worse: `function D:new(end, then)` does
     * not even load. Locals/params rename, and bare references that resolve to a local follow. Members keep their
     * name (their accesses are qualified, and each target spells a reserved one its own way).
     *
     * The new spelling must be one the file does not use. `val end_ = 1; run { val end = 2; end_ }` answers 1 in
     * Kotlin; renamed to `end_`, the inner local shadowed the outer one and every target answered 2, silently.
     *
     * Only the name LEAF is replaced, never the reference expression: a replaced expression is a node the frontend
     * never analyzed, so a renamed nullable local lost its type, and `"x" + end` went out as a bare Lua concatenation
     * of nil.
     */
    /**
     * Whether a bare [name] at [ref] is bound by a LOCAL that renames, read off the source's own scopes.
     *
     * The frontend answers this wherever it analyzed the reference; this is for the nodes it never saw, which a
     * lowering builds — a data class's `toString` is written out of its properties long after the file was analyzed.
     * [isLocalVariableName] is the wrong question for them: it counts a constructor `val` as a local binding (right
     * for the `invoke()` question it was written for, since a property holding a function is callable that way), so a
     * bare MEMBER read inside such a class renamed while the property it reads kept its name — pocket2's
     * `UGraphNode.toString` went out reading an undefined `type_`. A member keeps its name; only a local renames.
     */
    private fun bindsARenamableLocal(
        ref: KtExpression,
        name: String,
    ): Boolean {
        var current: PsiElement? = ref
        while (current != null) {
            when (current) {
                is KtBlockExpression ->
                    for (stmt in current.statements) {
                        if (stmt.textOffset >= ref.textOffset) break
                        // `val x = <init>` does not shadow references WITHIN its own initializer.
                        if (stmt is KtProperty && stmt.name == name && !stmt.textRange.contains(ref.textOffset)) {
                            return true
                        }
                        if (stmt is org.jetbrains.kotlin.psi.KtDestructuringDeclaration &&
                            stmt.entries.any { it.name == name }
                        ) {
                            return true
                        }
                    }
                is org.jetbrains.kotlin.psi.KtFunctionLiteral ->
                    if (current.valueParameters.any { it.name == name }) return true
                is org.jetbrains.kotlin.psi.KtNamedFunction ->
                    if (current.valueParameters.any { it.name == name }) return true
                is org.jetbrains.kotlin.psi.KtForExpression -> {
                    val loop = current.loopParameter
                    if (loop?.name == name) return true
                    if (loop?.destructuringDeclaration?.entries?.any { it.name == name } == true) return true
                }
                is org.jetbrains.kotlin.psi.KtCatchClause ->
                    if (current.catchParameter?.name == name) return true
                is KtClassOrObject -> {
                    // A MEMBER keeps its name, so a bare read of one is not a local: a body `val`/`var` declares one,
                    // and so does a constructor `val`/`var`. A PLAIN constructor parameter is a local of the
                    // constructor's own scope and renames like any other.
                    if (current.declarations.any { it is KtProperty && it.name == name }) return false
                    val param = (current as? KtClass)?.primaryConstructorParameters?.firstOrNull { it.name == name }
                    if (param != null) return !param.hasValOrVar()
                }
            }
            current = current.parent
        }
        return false
    }

    /**
     * The spelling a renamed [name] takes: `name_`, with as many underscores as it takes to be a name the file does not
     * use ([used]). A name that would still begin `ktox_` begins with the underscore instead (`ktox` is `_ktox`,
     * `ktox_tostring` is `_ktox_tostring`): that beginning is how a target tells the runtime's own names from a
     * program's, and lua called `joinToString` ON a local respelled `ktox_` as if it were one of the runtime's tables.
     */
    private fun respelling(
        name: String,
        used: Set<String>,
    ): String {
        var candidate = if ((name + "_").startsWith("ktox_")) "_$name" else name + "_"
        while (candidate in used) candidate += "_"
        return candidate
    }

    /**
     * A local named like something its own block reads BEFORE the local is declared takes a name of its own. A Kotlin
     * local is in scope from its declaration on: in `val made = block(3); val block = { … }` the first line constructs
     * the class `block`, and `val tag = tag` reads the outer `tag`. A target that declares a block's names for the
     * whole block (JavaScript's `const` and `let`, where reading one above its line is a ReferenceError) met the local
     * where Kotlin meets the outer declaration. The frontend says which declaration each read is bound to; one
     * that is read through a receiver (a member's `this.tag`) is no name of the block's, and the local keeps its own.
     */
    private fun renameLocalsDeclaredAfterAUseOfTheirName(file: KtFile) {
        val locals =
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .findChildrenOfType(file, KtProperty::class.java)
                .filter { it.isLocal && it.parent is KtBlockExpression }
        if (locals.isEmpty()) return
        var used: HashSet<String>? = null
        for (local in locals) {
            if (!local.isValid) continue
            val name = local.name ?: continue
            val block = local.parent as KtBlockExpression
            val declaredAt = local.textRange.endOffset
            val named =
                org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                    .findChildrenOfType(block, KtNameReferenceExpression::class.java)
                    .filter { it.getReferencedName() == name }
            val readsAnother =
                named.any { ref ->
                    ref.textRange.startOffset < declaredAt &&
                        ref.parent !is org.jetbrains.kotlin.psi.KtValueArgumentName &&
                        (ref.parent as? KtQualifiedExpression)?.selectorExpression !== ref &&
                        readsABareName(ref, local)
                }
            if (!readsAnother) continue
            val names =
                used ?: HashSet<String>().also { all ->
                    org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                        .findChildrenOfType(file, org.jetbrains.kotlin.psi.KtNamedDeclaration::class.java)
                        .mapNotNullTo(all) { it.name }
                    org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                        .findChildrenOfType(file, org.jetbrains.kotlin.psi.KtSimpleNameExpression::class.java)
                        .mapTo(all) { it.getReferencedName() }
                    used = all
                }
            val respelled = respelling(name, names)
            names.add(respelled)
            // Bound to the local before any of them is respelled: the frontend answers for the pristine nodes.
            val own = named.filter { KtoxAnalysis.declarationOfReference(it) === local }
            for (ref in own) {
                val element = ref.getReferencedNameElement()
                if (element.node.elementType == org.jetbrains.kotlin.lexer.KtTokens.IDENTIFIER) {
                    element.replace(factory.createNameIdentifier(respelled))
                }
            }
            local.nameIdentifier?.replace(factory.createNameIdentifier(respelled))
        }
    }

    /**
     * Whether [ref] reads a declaration of the program other than [local] that is written by its bare name where it is
     * read: a class or an object, a top-level function or property, another local or a parameter. A type is no read,
     * and a member is read through its receiver.
     */
    private fun readsABareName(
        ref: KtNameReferenceExpression,
        local: KtProperty,
    ): Boolean {
        if (ref.parent is org.jetbrains.kotlin.psi.KtUserType) return false
        if (org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .getParentOfType(ref, org.jetbrains.kotlin.psi.KtTypeReference::class.java, true) != null
        ) {
            return false
        }
        return when (val target = KtoxAnalysis.declarationOfReference(ref)) {
            null, local -> false
            is KtClassOrObject -> true
            is org.jetbrains.kotlin.psi.KtConstructor<*> -> true
            is KtProperty -> target.isLocal || target.parent is KtFile
            is KtNamedFunction -> target.isLocal || target.parent is KtFile
            is org.jetbrains.kotlin.psi.KtParameter -> !target.hasValOrVar()
            is org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry -> true
            else -> false
        }
    }

    private fun renameSelfCollisions(file: KtFile) {
        val reserved = KotlinMetadata.RESERVED_LOCAL_NAMES
        fun isReserved(name: String): Boolean = name in reserved || name.startsWith("ktox_")
        // What a top-level declaration renames for: its own target's words, and ktox's helper prefix.
        fun isReservedAtTopLevel(name: String): Boolean = name in reservedTopLevelNames || name.startsWith("ktox_")
        // A name either set holds is worth asking about; which declaration kinds it renames for is [renames]' answer.
        fun isReservedAnywhere(name: String): Boolean = isReserved(name) || isReservedAtTopLevel(name)
        // A declaration that renames, spelled [name] at the site asking: a local, a plain parameter, a destructured
        // local (the union of the targets' words), or a top-level function or property that is neither a binding nor
        // renamed by hand (its own target's words - which may hold a name the union does not, a C library global like
        // `log` that only a C++ TOP-LEVEL declaration collides with; a local of that name shadows it and keeps it).
        // A constructor's `val`/`var` parameter declares a PROPERTY and keeps its name; so does every member. A
        // top-level declaration is judged by the spelling at the SITE, not its current name: a file lowered earlier
        // may have renamed the declaration already, and the reference here, still spelled the reserved way, has to
        // follow it.
        fun renames(decl: PsiElement?, name: String): Boolean =
            (
                isReserved(name) &&
                    (
                        (decl is KtProperty && decl.isLocal) ||
                            // A LOCAL function is a `local function name` in lua, which no keyword can name.
                            (decl is KtNamedFunction && decl.isLocal) ||
                            (decl is org.jetbrains.kotlin.psi.KtParameter && !decl.hasValOrVar()) ||
                            decl is org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry
                    )
            ) ||
                (
                    isReservedAtTopLevel(name) &&
                        (
                            (
                                decl is KtNamedFunction && decl.parent is KtFile && decl.receiverTypeReference == null &&
                                    !decl.isExternalBinding() && decl.declaredNativeName() == null
                            ) ||
                                (
                                    decl is KtProperty && decl.parent is KtFile && decl.receiverTypeReference == null &&
                                        !decl.isExternalBinding() && decl.declaredNativeName() == null
                                )
                        )
                )
        // A TYPE names a type, whatever a local nearby is called: Kotlin keeps types and values in separate
        // namespaces, so `val byKey: Map<String, Int>` still names Map with `val Map = 4` beside it. Only a VALUE
        // position renames. Nothing enforced that while the reserved names were all lowercase target keywords; the
        // moment `Map` and `String` joined them, `Map<String, Int>` was renamed to `Map_<String_, Int>` and the
        // receiver stopped reading as a Map - a silent wrong, since an index read on a JS Map answers undefined.
        fun isTypePosition(ref: KtNameReferenceExpression): Boolean =
            ref.parent is org.jetbrains.kotlin.psi.KtUserType ||
                org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                    .getParentOfType(ref, org.jetbrains.kotlin.psi.KtTypeReference::class.java, true) != null ||
                (ref.parent as? org.jetbrains.kotlin.psi.KtClassLiteralExpression)?.receiverExpression === ref ||
                (ref.parent as? org.jetbrains.kotlin.psi.KtCallableReferenceExpression)?.receiverExpression === ref
        // REFERENCES first, while the tree is pristine: a reference renames exactly when the declaration the frontend
        // bound it to renames. A name test alone took a bare member read `then` inside a method for a local, because
        // a constructor `val then` of the same name was in view, and renamed the read but not the property.
        val references =
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .findChildrenOfType(file, KtNameReferenceExpression::class.java)
                .filter { ref ->
                    val name = ref.getReferencedName()
                    isReservedAnywhere(name) &&
                        !isTypePosition(ref) &&
                        (ref.parent as? KtQualifiedExpression)?.selectorExpression !== ref &&
                        ref.parent !is org.jetbrains.kotlin.psi.KtValueArgumentName &&
                        ref.parent !is org.jetbrains.kotlin.psi.KtImportDirective &&
                        KtoxAnalysis.declarationOfReference(ref).let { target ->
                            when {
                                target != null -> renames(target, name)
                                // Bound by the frontend to something with no source - a library symbol, Kotlin's own
                                // `error()` beside a local named `error` - is not a local, whatever is in scope.
                                KtoxAnalysis.resolvedCallableFqn(ref) != null -> false
                                else -> isReserved(name) && bindsARenamableLocal(ref, name)
                            }
                        }
                }
        val declarations =
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .findChildrenOfType(file, org.jetbrains.kotlin.psi.KtNamedDeclaration::class.java)
                .filter { decl -> decl.name?.let { isReservedAnywhere(it) && renames(decl, it) } == true }
        renameReservedMembers(file)
        if (references.isEmpty() && declarations.isEmpty()) return
        // Every name the file spells, before anything is renamed: a declaration's, and a reference's to a declaration
        // in any file.
        val used = HashSet<String>()
        org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
            .findChildrenOfType(file, org.jetbrains.kotlin.psi.KtNamedDeclaration::class.java)
            .mapNotNullTo(used) { it.name }
        org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
            .findChildrenOfType(file, org.jetbrains.kotlin.psi.KtSimpleNameExpression::class.java)
            .mapTo(used) { it.getReferencedName() }
        val spellings = HashMap<String, String>()
        fun respelled(name: String): String = spellings.getOrPut(name) { respelling(name, used) }
        for (ref in references) {
            ref.getReferencedNameElement().replace(factory.createNameIdentifier(respelled(ref.getReferencedName())))
        }
        for (decl in declarations) {
            val name = decl.name ?: continue
            decl.nameIdentifier?.replace(factory.createNameIdentifier(respelled(name)))
        }
    }

    /**
     * Whether [declaration] is a member FUNCTION named like a STORED property of its own classifier - a slot the two
     * would share in a target that keeps a class's members in one table. Kotlin keeps a property and a function
     * apart by kind, and `object PassiveLookups { private val inEffect = mutableMapOf<Int, P>(); fun inEffect(unit:
     * U, find: () -> P): P }` is valid; lua emitted `PassiveLookups.inEffect = ktox_mapOf()` and then `function
     * PassiveLookups.inEffect(unit, find)` over it, and `inEffect.clear()` was `bad argument: table expected, got
     * function` (pocket2). The FUNCTION respells (`inEffect_`), as a member named with a reserved word does: the
     * property's name is the shape of the data, which crosses the wire, and a function's is not. Not a binding
     * (its name is the engine's), not `@NativeName`d. An open, abstract or overriding function is refused: its
     * respelling would have to reach every override, and this pass sees one file at a time.
     */
    private fun sharesASlotWithAProperty(declaration: PsiElement?): Boolean {
        val function = declaration as? KtNamedFunction ?: return false
        val body = function.parent as? org.jetbrains.kotlin.psi.KtClassBody ?: return false
        val owner = body.parent as? KtClassOrObject ?: return false
        val name = function.getUserData(ORIGINAL_NAME) ?: function.name ?: return false
        if (function.receiverTypeReference != null) return false
        val stored =
            owner.declarations.any { it is KtProperty && it.name == name && it.getter == null && it.receiverTypeReference == null } ||
                (owner as? KtClass)?.primaryConstructorParameters?.any { it.hasValOrVar() && it.name == name } == true
        if (!stored) return false
        if (function.isExternalBinding() || function.declaredNativeName() != null) return false
        if (function.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD) ||
            function.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OPEN_KEYWORD) ||
            function.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.ABSTRACT_KEYWORD) ||
            (owner as? KtClass)?.isInterface() == true
        ) {
            throw KtoxUnsupportedException(
                "ktox: '${owner.name}' declares a property and an overridable function both named '$name' " +
                    "(${function.containingKtFile.name} line ${function.kotlinLine()}); the two share one slot in the " +
                    "emitted class. A final function of that name is respelled; an open, abstract or overriding one is " +
                    "not yet - name one of the two differently.",
            )
        }
        return true
    }

    /**
     * Whether [declaration] is a PROGRAM member named with a word the target reserves for members
     * ([reservedMemberNames]) - a member function, a member property or a constructor `val`/`var` - that respells: not a
     * binding (its name is the engine's), not `@NativeName`d. Or a member function that [sharesASlotWithAProperty].
     */
    private fun isReservedMember(declaration: PsiElement?): Boolean {
        if (sharesASlotWithAProperty(declaration)) return true
        if (reservedMemberNames.isEmpty()) return false
        val named = declaration as? org.jetbrains.kotlin.psi.KtNamedDeclaration ?: return false
        val name = named.getUserData(ORIGINAL_NAME) ?: named.name ?: return false
        if (name !in reservedMemberNames) return false
        val member =
            when (named) {
                is KtNamedFunction -> named.parent is org.jetbrains.kotlin.psi.KtClassBody
                is KtProperty -> named.parent is org.jetbrains.kotlin.psi.KtClassBody
                is org.jetbrains.kotlin.psi.KtParameter -> named.hasValOrVar() && named.parent?.parent is org.jetbrains.kotlin.psi.KtPrimaryConstructor
                else -> false
            }
        if (!member) return false
        val binding =
            when (named) {
                is KtNamedFunction -> named.isExternalBinding()
                is KtProperty -> named.isExternalBinding()
                else -> false
            }
        return !binding && (named as? org.jetbrains.kotlin.psi.KtCallableDeclaration)?.declaredNativeName() == null
    }

    /**
     * Respells each member [isReservedMember] names, and every reference the frontend binds to one (a call's callee, a
     * property read, an infix call's operator), as `name_` - ONE rule, so a file respells a member declared in another
     * exactly as that file does. The declaration keeps its Kotlin name ([ORIGINAL_NAME]).
     */
    private fun renameReservedMembers(file: KtFile) {
        // A reference worth resolving: one spelled with a reserved word, or a call's callee or a callable reference,
        // which is what a function sharing a property's slot is reached through.
        fun mayNameARespelledMember(ref: org.jetbrains.kotlin.psi.KtSimpleNameExpression): Boolean =
            ref.getReferencedName() in reservedMemberNames ||
                (ref.parent as? KtCallExpression)?.calleeExpression === ref ||
                (ref.parent as? org.jetbrains.kotlin.psi.KtCallableReferenceExpression)?.callableReference === ref
        val references =
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .findChildrenOfType(file, org.jetbrains.kotlin.psi.KtSimpleNameExpression::class.java)
                .filter { ref ->
                    mayNameARespelledMember(ref) &&
                        ref.parent !is org.jetbrains.kotlin.psi.KtValueArgumentName &&
                        isReservedMember(
                            // An infix call's operator is bound through its resolved call, not as a reference target;
                            // so is a callable reference, whose reference target is the PROPERTY where a property and a
                            // function share the name and the expected type chose the function.
                            (ref.parent as? KtBinaryExpression)?.takeIf { it.operationReference === ref }
                                ?.let { KtoxAnalysis.resolvedInfixCallee(it)?.declaration }
                                ?: (ref.parent as? org.jetbrains.kotlin.psi.KtCallableReferenceExpression)
                                    ?.takeIf { it.callableReference === ref }
                                    ?.let { KtoxAnalysis.resolvedReferenceCallee(it)?.declaration }
                                ?: KtoxAnalysis.declarationOfReference(ref),
                        )
                }
        val declarations =
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .findChildrenOfType(file, org.jetbrains.kotlin.psi.KtNamedDeclaration::class.java)
                .filter { isReservedMember(it) }
        for (ref in references) {
            val element = ref.getReferencedNameElement()
            if (element.node.elementType == org.jetbrains.kotlin.lexer.KtTokens.IDENTIFIER) {
                element.replace(factory.createNameIdentifier(ref.getReferencedName() + "_"))
            }
        }
        for (declaration in declarations) {
            val name = declaration.name ?: continue
            declaration.putUserData(ORIGINAL_NAME, name)
            declaration.nameIdentifier?.replace(factory.createNameIdentifier(name + "_"))
        }
    }

    /** [emission] with its name respelled as [renameReservedMembers] respells the member it names (not a native one). */
    private fun respelledMemberEmission(
        emission: MemberEmission,
        declaration: PsiElement?,
    ): MemberEmission {
        if (!isReservedMember(declaration)) return emission
        if (emission.name != emission.kotlinName + emission.suffix) return emission
        return emission.copy(name = emission.kotlinName + "_" + emission.suffix)
    }

    /**
     * Rewrites the member name of a bound callable reference `recv::member` to its receiver-scoped
     * `@NativeName` — the reference expands to a call on [recv] in every target (Lua
     * `function(...) return recv:Member(...) end`), so an unrenamed native member there is exactly
     * as broken as an unrenamed direct call (#102: `unit::hasAbility` emitted `unit:hasAbility`,
     * a nil method in-engine). No argument list exists on a reference, so resolution is
     * receiver+name only — same fallback resolveCallNativeName applies to a no-arg call.
     */
    private fun rewriteCallableReference(
        e: org.jetbrains.kotlin.psi.KtCallableReferenceExpression,
        owner: KtClassOrObject?,
    ) {
        // The frontend bound this reference to an EXTENSION, not a member — the receiver-scoped
        // member lookup below would hand back a same-named MEMBER's `@NativeName`, and the emitters
        // key their extension routing on the KOTLIN name anyway (#213).
        if (e.getUserData(REFERENCE_EXTENSION_RECEIVER) != null) return
        e.getUserData(RESOLVED_CALLEE)?.declaration?.let { target ->
            if (loweredEnumOf(target) != null) {
                throw KtoxUnsupportedException(
                    "ktox: a reference to enum member function '${target.name}' (${e.containingKtFile.name} line " +
                        "${e.kotlinLine()}) is not lowered yet: the member is a function taking the entry now, and " +
                        "the reference would still name a method the entry does not have. Pass a lambda instead " +
                        "(`{ it.${target.name}(…) }`).",
                )
            }
        }
        val source = e.callableReference.getReferencedName()
        // The frontend's callee first, on every spelling: a reference to a bound MEMBER expands to
        // a call of the member's emitted name (`function(...) return v:f_Int(...) end`), and a
        // bare `::f` binds the implicit receiver the same way `v::f` binds its explicit one; a
        // bound top-level or local function keeps its own name. The receiver-scoped by-name
        // lookup serves a reference the frontend did not bind, or bound to the runtime's own.
        val callee = e.getUserData(RESOLVED_CALLEE)
        val final =
            when {
                callee?.isBoundMember == true -> callee.memberEmission?.name
                callee?.isProgramDeclaration == true -> null
                else ->
                    e.receiverExpression?.let { receiver ->
                        resolution.resolveCallNativeName(source, receiver, null, owner)
                    }
            } ?: return
        if (final == source) return
        // Accessor/call-form results (`GetX()`) can't be a reference's identifier leaf.
        if (final.any { it == '.' || it == '(' || it == ')' }) return
        e.putUserData(SOURCE_CALLEE_NAME, source)
        e.callableReference.replace(factory.createSimpleName(final))
    }

    /**
     * Rewrites a plain `recv.prop = rhs` (or safe `recv?.prop = rhs`) whose setter is a function call
     * into the Kotlin call `recv.SetProp(rhs)` / `recv?.SetProp(rhs)` (each language renders its own
     * call + nil-guard syntax). The original receiver and rhs subtrees are MOVED into the new call —
     * never rebuilt from text or copied — so their lowering rewrites and userData stamps survive.
     * Returns the replacement node (the walker descends into it), or null when not rewritten (compound
     * assignments on a SAFE receiver, mixed accessor forms and cpp's generated-setter routing stay on
     * the emission hooks for now).
     */
    /**
     * Bare `name = rhs` (or `name OP= rhs`) whose LHS binds an implicit receiver — two legs,
     * mirroring the bare-READ chain in [rewriteBareAccessorRead]:
     *
     * 1. Inside a RECEIVER-BINDING scope lambda (`x.apply { … }` / `x.run { … }` /
     *    `with(x) { … }`): when `name` is a member property of the scope receiver's TYPE and
     *    not a local binding. Without this, the bare assignment emitted a GLOBAL write (#104:
     *    `abilityIndex = slot - 1` inside `unit.addAbility(...).apply {}` wrote
     *    `_G.abilityIndex` and left the ability untouched — silently).
     * 2. A property inherited from a COMPILED supertype of the enclosing class — the WRITE half
     *    of the #197 read leg ([KtoxResolution.classpathInheritedSetter]). The emission-side
     *    fallback for this shape is gated on the name resolving to NOTHING in source, so an
     *    unrelated source class merely SHARING the name switched it off (#230: `enabled = …` in
     *    a view class extending the compiled Panel emitted a bare JS GLOBAL write because a wire
     *    class elsewhere declared `enabled`; decoy-free `visible` qualified fine). Gated off the
     *    owner's SOURCE chain declaring the property — source members keep their ordinary
     *    lowering (see the increment counter-case on [KtoxResolution.classpathInheritedGetter]).
     *
     * Either way the LHS is qualified to `this.name` in place so the ordinary qualified setter
     * machinery (accessor rename, SetX-call synthesis) takes over. Returns the new qualified
     * LHS, or null when not applicable.
     */
    /**
     * Bare-statement jump elvis — `x ?: return` / `x ?: throw …` with NO assignment,
     * value unused — lowers to an ordinary `if (x == null) <jump>` in CORE, so every
     * emitter renders its plain if-statement (#141: ktox-js rendered the RHS `return`
     * inside the elvis ternary — invalid JavaScript; ktox-lua had its own statement
     * guard for the same shape). Assignment/expression jump-elvis forms keep their
     * existing lowerings. The LHS and jump subtrees are MOVED, never rebuilt.
     */
    private fun rewriteBareJumpElvis(bin: KtBinaryExpression): PsiElement? {
        if (bin.operationToken != org.jetbrains.kotlin.lexer.KtTokens.ELVIS) return null
        val block = bin.parent as? KtBlockExpression ?: return null
        val jump = bin.right ?: return null
        // The LAST statement of a block whose value is USED — `xs.map { it ?: return@map 0 }`, an if-branch whose
        // value is assigned — is not "value unused": its value is the block's. Rewritten into the `if` form below, the
        // lambda answered nothing for every element that was not null. The frontend knows whether the value is used,
        // and the block keeps it through a `val` whose name stays the last statement.
        if (block.statements.lastOrNull() === bin &&
            bin.left != null &&
            (jump is org.jetbrains.kotlin.psi.KtReturnExpression ||
                jump is org.jetbrains.kotlin.psi.KtThrowExpression ||
                jump is org.jetbrains.kotlin.psi.KtBreakExpression ||
                jump is org.jetbrains.kotlin.psi.KtContinueExpression) &&
            KtoxAnalysis.isUsedAsExpression(bin) == true
        ) {
            return liftIntoVal(bin, block, bin)
        }
        if (jump !is org.jetbrains.kotlin.psi.KtReturnExpression &&
            jump !is org.jetbrains.kotlin.psi.KtThrowExpression
        ) {
            return null
        }
        val lhs = bin.left ?: return null
        val skeleton =
            factory.createExpression("if (__ktox_l == null) __ktox_j") as org.jetbrains.kotlin.psi.KtIfExpression
        val condition = skeleton.condition as KtBinaryExpression
        val thenExpr = skeleton.then!!
        thenExpr.parent.node.replaceChild(thenExpr.node, jump.node.also { bin.node.removeChild(it) })
        condition.node.replaceChild(condition.left!!.node, lhs.node.also { bin.node.removeChild(it) })
        bin.parent.node.replaceChild(bin.node, skeleton.node)
        return skeleton
    }


    /**
     * EXPRESSION-position jump elvis — `f(x ?: return)`, `xs + (y ?: break)` — hoisted in CORE to the
     * statement form every emitter already lowers: a `val` bound by that same `?: <jump>` inserted
     * before the statement, and the name left in the expression's place.
     *
     * Kotlin allows the jump anywhere an expression is allowed, so a user writing it is writing valid
     * Kotlin; only the TARGETS cannot render it inline (`ktox_elvis(x, return)` is a lua syntax error
     * the engine reports at load, and `return` is not a JS expression either). Hoisting is the same
     * rewrite a person would do by hand, so the answer is a lowering, not a rejection.
     *
     * A BRANCH that runs only sometimes — an if/else arm, a when entry, a loop body — is where the hoist has to STOP,
     * or the LHS starts running every time and a null from it jumps on a path Kotlin never took. That check used to
     * compare the branch expression with its parent, but an if-arm and a loop body sit inside a PSI wrapper node, so
     * it never matched: `val h = if (c) f(x) ?: return else 7` ran `f` on the else path too. An unbraced branch now
     * gets braces of its own and the hoist lands inside them, which is what a person would write by hand.
     *
     * A position that runs only sometimes and has NO statement list to land in — the right of `&&`/`||`/`?:`, a safe
     * call's selector, a later when condition, a while condition (which runs again every pass) — is not hoisted, and
     * keeps the emitters' loud refusal: a build that stops beats a silent change of meaning. A lambda body needs no
     * guard: its own block is where the hoist lands, so the jump keeps the closure it was written in.
     *
     * What the statement evaluates BEFORE the elvis has to stay before it. In `note("a") + (m[k] ?: return -1)` Kotlin
     * takes the note first, and takes it whether or not the elvis returns; hoisting the elvis alone ran it second, and
     * not at all on the path that returned, in every target. Each such operand ([evaluatedBefore]) is hoisted too, into
     * a `val` of its own ahead of the elvis's, in the order Kotlin evaluates them ([liftEarlier]).
     */
    /**
     * Writes the compound assignment around [bin] out in full — `x += rhs` becomes `x = x + rhs` — so that the READ
     * of its target keeps its turn when the elvis inside `rhs` is lifted out.
     *
     * Kotlin reads the target FIRST: `total += side() ?: return` takes `total`, then runs `side()`, then stores the
     * sum. The lift moves the elvis into a statement of its own above, and the target was still being read after it,
     * so a `side()` that changes `total` was counted twice - 13 where Kotlin answers 3. Written out, the target's
     * read is an ordinary left operand, and [evaluatedBefore] already knows those keep their turn.
     *
     * Only where NAMING the target twice is the same program. A bare variable always is - the read is what has to
     * keep its turn, and the hoist is what gives it one - while a receiver or an index is an expression of its own,
     * and writing it out twice would run it twice.
     */
    /**
     * Whether writing [target] out twice — once read, once written — is the same program. A bare variable is: naming
     * it costs nothing, and it is the READ that has to keep its turn. A receiver or an index is an expression, and
     * naming it twice would run it twice, so it has to be free of effects itself.
     */
    private fun namesTheSameTargetTwice(target: KtExpression): Boolean =
        when (val e = org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(target)) {
            is KtNameReferenceExpression -> true
            is KtQualifiedExpression ->
                e !is org.jetbrains.kotlin.psi.KtSafeQualifiedExpression &&
                    isEvaluationFree(e.receiverExpression) &&
                    e.selectorExpression is KtNameReferenceExpression
            is org.jetbrains.kotlin.psi.KtArrayAccessExpression ->
                e.arrayExpression?.let { isEvaluationFree(it) } == true &&
                    e.indexExpressions.all { isEvaluationFree(it) }
            else -> false
        }

    private fun expandCompoundAssignmentAround(bin: KtBinaryExpression): Boolean {
        var child: PsiElement = bin
        var parent: PsiElement? = bin.parent
        while (parent != null && parent !is KtBlockExpression) {
            if (parent is KtBinaryExpression && parent.right === child) {
                val operator = COMPOUND_OPS[parent.operationToken]
                if (operator != null) {
                    val target = parent.left ?: return false
                    if (!namesTheSameTargetTwice(target)) return false
                    val rhs = parent.right ?: return false
                    val targetText = target.text
                    val skeleton =
                        factory.createExpression("$targetText = $targetText $operator __ktox_r") as KtBinaryExpression
                    val sum = skeleton.right as KtBinaryExpression
                    val placeholder = sum.right ?: return false
                    // The right side is MOVED, never rebuilt from text (see [insertMoved]); the target is a name a
                    // copy says the same thing, and it carries the type the frontend gave the original.
                    KtoxAnalysis.typeFqnOf(target)?.let { fqn ->
                        skeleton.left?.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, fqn)
                        sum.left?.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, fqn)
                    }
                    val rhsNode = rhs.node
                    parent.node.removeChild(rhsNode)
                    placeholder.node.treeParent.replaceChild(placeholder.node, rhsNode)
                    parent.parent.node.replaceChild(parent.node, skeleton.node)
                    return true
                }
                return false
            }
            child = parent
            parent = parent.parent
        }
        return false
    }

    private fun hoistExpressionJumpElvis(bin: KtBinaryExpression): PsiElement? {
        if (bin.operationToken != org.jetbrains.kotlin.lexer.KtTokens.ELVIS) return null
        val jump = bin.right ?: return null
        if (jump !is org.jetbrains.kotlin.psi.KtReturnExpression &&
            jump !is org.jetbrains.kotlin.psi.KtContinueExpression &&
            jump !is org.jetbrains.kotlin.psi.KtBreakExpression
        ) {
            return null
        }
        // Statement position and `val v = x ?: return` both already lower; leave them be.
        if (bin.parent is KtBlockExpression) return null
        // A compound assignment around it is written out first, so its target's READ keeps its turn.
        expandCompoundAssignmentAround(bin)
        (bin.parent as? org.jetbrains.kotlin.psi.KtProperty)?.let { if (it.initializer === bin) return null }
        if (bin.left == null) return null

        var child: PsiElement = bin
        var parent: PsiElement = bin.parent ?: return null
        // Innermost level first.
        val earlier = mutableListOf<List<KtExpression>>()
        while (parent !is KtBlockExpression) {
            when (liftStep(parent, child)) {
                LiftStep.THROUGH -> earlier.add(evaluatedBefore(parent, child))
                LiftStep.UNLIFTABLE -> return null
                LiftStep.BRANCH -> {
                    val block = braced(child)
                    // The elvis IS the whole branch: it is now a block statement, and whether its value is used
                    // decides how that is lowered (see [rewriteBareJumpElvis]), so it is re-dispatched from here.
                    if (child === bin) return block
                    liftEarlier(earlier, block, child)
                    return liftIntoVal(bin, block, child)
                }
            }
            child = parent
            parent = parent.parent ?: return null
        }
        liftEarlier(earlier, parent, child)
        return liftIntoVal(bin, parent, child)
    }

    /**
     * The operands [parent] evaluates before [child], in source order: the left of a binary operator; an assignment
     * target's receiver, or its array and indices; the arguments before [child]; the receiver of the call [child] is;
     * an indexed read's array, and the indices before [child]; the template parts before [child].
     */
    private fun evaluatedBefore(
        parent: PsiElement,
        child: PsiElement,
    ): List<KtExpression> =
        when (parent) {
            is KtBinaryExpression ->
                when {
                    parent.right !== child -> emptyList()
                    org.jetbrains.kotlin.lexer.KtTokens.ALL_ASSIGNMENTS.contains(parent.operationToken) ->
                        when (val target = parent.left?.let { org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(it) }) {
                            is KtQualifiedExpression -> listOf(target.receiverExpression)
                            is org.jetbrains.kotlin.psi.KtArrayAccessExpression ->
                                listOfNotNull(target.arrayExpression) + target.indexExpressions
                            else -> emptyList()
                        }
                    else -> listOfNotNull(parent.left)
                }
            is org.jetbrains.kotlin.psi.KtValueArgumentList ->
                parent.arguments.takeWhile { it !== child }.mapNotNull { it.getArgumentExpression() }
            is KtQualifiedExpression ->
                if (parent.selectorExpression === child) listOf(parent.receiverExpression) else emptyList()
            is org.jetbrains.kotlin.psi.KtArrayAccessExpression ->
                if (parent.arrayExpression !== child) listOfNotNull(parent.arrayExpression) else emptyList()
            is org.jetbrains.kotlin.psi.KtContainerNode ->
                (parent.parent as? org.jetbrains.kotlin.psi.KtArrayAccessExpression)
                    ?.indexExpressions
                    ?.takeWhile { it !== child }
                    .orEmpty()
            is org.jetbrains.kotlin.psi.KtStringTemplateExpression ->
                parent.entries.takeWhile { it !== child }.mapNotNull { it.expression }
            else -> emptyList()
        }

    /**
     * Hoists each operand in [levels] (innermost level first, as [hoistExpressionJumpElvis] collects them) into
     * `val __ktox_preN = operand` inserted into [block] before [before], outermost level first and each level in source
     * order, and leaves the name in its place. An operand whose evaluation has no effect to order stays where it is.
     */
    private fun liftEarlier(
        levels: List<List<KtExpression>>,
        block: PsiElement,
        before: PsiElement,
    ) {
        for (operand in levels.asReversed().flatten()) {
            if (isEvaluationFree(operand)) continue
            val name = "__ktox_pre${expressionElvisCounter++}"
            val donor = factory.createProperty("val $name = __ktox_x")
            val placeholder = donor.initializer!!
            val reference = factory.createExpression(name)
            KtoxAnalysis.typeFqnOf(operand)?.let { reference.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            val operandNode = operand.node
            operandNode.treeParent.replaceChild(operandNode, reference.node)
            placeholder.node.treeParent.replaceChild(placeholder.node, operandNode)
            // By node, not `addBefore`: the declaration holds the moved operand (see [insertMoved]).
            insertMoved(block, donor, before)
            block.addBefore(factory.createNewLine(), before)
        }
    }

    /**
     * Whether evaluating [expression] can neither have an effect nor see one: a literal, `this` or `super`, a lambda or
     * a callable reference (which only make a value), a local `val` or a parameter that is not a `var`, a class or
     * object, or a name that is no value at all (a qualifier). Anything else is hoisted to keep its turn.
     */
    /** A reference that reads a value nothing can change: a lowering's own ([FREE_READ]), or a `val`'s. */
    private fun isFreeReference(e: KtNameReferenceExpression): Boolean =
        e.getUserData(FREE_READ) == true ||
            when (val target = KtoxAnalysis.declarationOfReference(e)) {
                is KtProperty -> target.isLocal && !target.isVar
                is org.jetbrains.kotlin.psi.KtParameter -> !target.isMutable
                is KtClassOrObject -> true
                null -> KtoxAnalysis.typeFqnOf(e) == null
                else -> false
            }

    private fun isEvaluationFree(expression: KtExpression): Boolean =
        when (val e = org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(expression)) {
            is org.jetbrains.kotlin.psi.KtConstantExpression,
            is org.jetbrains.kotlin.psi.KtThisExpression,
            is org.jetbrains.kotlin.psi.KtSuperExpression,
            is org.jetbrains.kotlin.psi.KtLambdaExpression,
            is org.jetbrains.kotlin.psi.KtCallableReferenceExpression,
            is org.jetbrains.kotlin.psi.KtClassLiteralExpression,
            -> true
            is org.jetbrains.kotlin.psi.KtStringTemplateExpression -> !e.hasInterpolation()
            is KtNameReferenceExpression ->
                isFreeReference(e)
            // `step.id` where `id` is a `val` with no getter of its own is a BACKING FIELD read off a receiver that
            // is itself free: it can have no effect, and nothing can change it between one and the next, so it keeps
            // its meaning wherever it runs. A `var`, a custom getter or a receiver with an effect is none of that.
            is KtQualifiedExpression ->
                e !is org.jetbrains.kotlin.psi.KtSafeQualifiedExpression &&
                    isEvaluationFree(e.receiverExpression) &&
                    (e.selectorExpression as? KtNameReferenceExpression)
                        ?.let { KtoxAnalysis.declarationOfReference(it) }
                        .let { declaration ->
                            when (declaration) {
                                is KtProperty ->
                                    !declaration.isVar && declaration.getter == null && declaration.delegate == null
                                // A data class's `val` is a CONSTRUCTOR PARAMETER in PSI, not a property, and that
                                // is most of them - the first cut asked only for KtProperty and lifted every one.
                                is org.jetbrains.kotlin.psi.KtParameter ->
                                    declaration.hasValOrVar() && !declaration.isMutable
                                else -> false
                            }
                        }
            else -> false
        }

    /**
     * Moves [bin] — `lhs ?: jump` — into `val __ktox_jumpN = lhs ?: jump` inserted into [block] before [before], and
     * leaves the name where the elvis was. Answers the inserted declaration.
     */
    private fun liftIntoVal(
        bin: KtBinaryExpression,
        block: PsiElement,
        before: PsiElement,
    ): PsiElement {
        val lhs = bin.left!!
        val jump = bin.right!!
        val name = "__ktox_jump${expressionElvisCounter++}"
        val type = KtoxAnalysis.typeFqnOf(bin)
        val donor = factory.createProperty("val $name = __ktox_l ?: __ktox_j")
        val donorElvis = donor.initializer as KtBinaryExpression
        donorElvis.node.replaceChild(donorElvis.left!!.node, lhs.node.also { bin.node.removeChild(it) })
        donorElvis.node.replaceChild(donorElvis.right!!.node, jump.node.also { bin.node.removeChild(it) })
        // By node, not `addBefore`: the declaration holds the moved LHS and jump (see [insertMoved]).
        insertMoved(block, donor, before)
        block.addBefore(factory.createNewLine(), before)
        val reference = bin.replace(factory.createExpression(name))
        type?.let { reference.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
        return donor
    }

    /**
     * Rewrites a call whose NAMED arguments are written out of their declared order, so that each is evaluated where
     * it is WRITTEN.
     *
     * Kotlin evaluates a call's arguments in the order they are written, whatever slots they name. Every target
     * receives them POSITIONALLY, so ktox reorders them into their slots - and reordering the slots reordered the
     * EVALUATION with them: `taking(c = step("a"), a = step("bb"), b = step("ccc"))` ran step("bb") first in lua, JS
     * and C++ alike. The values landed in the right places, so nothing ever complained; only the order of the
     * effects was wrong, and silently.
     *
     * Each argument that can have an effect is hoisted into a `val` of its own, in WRITTEN order, ahead of the
     * statement the call is in. What is left in the argument list is a name, and a name may be reordered freely.
     *
     * Only where at least TWO arguments can have an effect: with fewer there is no order to observe. And only where
     * the call can be lifted at all ([liftStep]) - inside a short-circuit's right operand there is no statement of
     * its own to land in, and evaluating early would be a worse wrong than evaluating out of order.
     */
    private fun lowerOutOfOrderNamedArguments(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid || call.valueArguments.none { it.isNamed() }) continue
            val supplied = KtoxAnalysis.suppliedArguments(call) ?: continue
            // The map is keyed by PARAMETER, in declaration order, so its values in order are the slot order.
            val slotOrder = supplied.values.flatten()
            val writtenOrder = call.valueArguments.filter { written -> slotOrder.any { it === written } }
            if (slotOrder.size != writtenOrder.size) continue
            fun effectfulIn(order: List<org.jetbrains.kotlin.psi.ValueArgument>): List<KtExpression> =
                order.mapNotNull { it.getArgumentExpression() }.filterNot { isEvaluationFree(it) }
            val effectful = effectfulIn(writtenOrder)
            // Only a SWAP is observable. Two arguments that both have effects but keep their order relative to each
            // other run in the same sequence either way, and everything without an effect can go anywhere.
            val asSlotted = effectfulIn(slotOrder)
            if (effectful.size < 2) continue
            if (effectful.indices.all { effectful[it] === asSlotted[it] }) continue
            liftArgumentsInWrittenOrder(call, effectful)
        }
    }

    /**
     * Puts a STANDARD-LIBRARY call's named arguments in the order its parameters are declared, and drops the names:
     * `ints.fill(fromIndex = 1, element = 4)` is `ints.fill(4, 1)`.
     *
     * The frontend bound each name to its parameter. A program's callee has a declaration the emitters align a
     * named argument against ([KtArgumentReorderer]); the standard library's has none they can see, so they rendered
     * its arguments in the order WRITTEN, and every target put 1 in `element` and 4 in `fromIndex` - silently (JS's
     * Array.fill and lua's ktox_fill each took the two, C++'s List::fill the same). After
     * [lowerOutOfOrderNamedArguments], which has lifted whatever the written order has to evaluate first, so a name
     * may be moved freely.
     *
     * Only where the positional spelling exists ([KtoxAnalysis.argumentsInDeclaredOrder]): a call whose named
     * arguments skip a defaulted parameter (`fill(element = 4, toIndex = 2)` skips `fromIndex`) keeps its names,
     * since the default is the standard library's to spell - the emitters that slot a member's arguments by name
     * (joinToString's, the String surface's) still read them - and a vararg keeps its own.
     */
    private fun orderStandardLibraryArguments(file: KtFile) {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid || call.getUserData(STANDARD_LIBRARY_CALLEE) != true) continue
            val list = call.valueArgumentList ?: continue
            val written = list.arguments
            if (written.none { it.isNamed() } || written.any { it.getSpreadElement() != null }) continue
            val ordered = KtoxAnalysis.argumentsInDeclaredOrder(call) ?: continue
            // By node: the arguments MOVE, so each keeps the frontend's analysis of its expression, and the
            // KtValueArgument objects the frontend's binding names stay the ones in the tree.
            val closing = list.rightParenthesis?.node ?: continue
            var child = list.leftParenthesis?.node?.treeNext ?: continue
            while (child !== closing) {
                val next = child.treeNext
                list.node.removeChild(child)
                child = next
            }
            for ((index, argument) in ordered.withIndex()) {
                val node = argument.node
                var first = node.firstChildNode
                while (first != null && first.psi !== argument.getArgumentExpression()) {
                    val following = first.treeNext
                    node.removeChild(first)
                    first = following
                }
                if (index > 0) {
                    list.node.addChild(factory.createComma().node, closing)
                    list.node.addChild(factory.createWhiteSpace().node, closing)
                }
                list.node.addChild(node, closing)
            }
        }
    }

    /**
     * Hoists each of [effectful], in the order given, into `val __ktox_argN = <argument>` ahead of the statement
     * [call] is in, leaving the name in its place — see [lowerOutOfOrderNamedArguments].
     */
    private fun liftArgumentsInWrittenOrder(
        call: KtCallExpression,
        effectful: List<KtExpression>,
    ) = liftBeforeStatement(call, effectful, "__ktox_arg")

    /**
     * Moves each of [effectful] - in order - into a `val` of its own ahead of the statement [anchor] sits in, leaving
     * a reference in its place, so each runs exactly once and in that order. Where [anchor] is inside a branch that
     * runs only sometimes, the branch is given a block to land them in; where nothing can be lifted (a short-circuit
     * operand, say) nothing is moved. [prefix] names the temps.
     */
    private fun liftBeforeStatement(
        anchor: KtExpression,
        effectful: List<KtExpression>,
        prefix: String,
        next: () -> Int = { outOfOrderArgumentTemps++ },
    ) {
        var child: PsiElement = anchor
        var parent: PsiElement = anchor.parent ?: return
        var block: PsiElement? = null
        while (parent !is KtBlockExpression) {
            when (liftStep(parent, child)) {
                LiftStep.THROUGH -> {}
                LiftStep.UNLIFTABLE -> return
                LiftStep.BRANCH -> {
                    block = braced(child)
                    break
                }
            }
            child = parent
            parent = parent.parent ?: return
        }
        val target = block ?: parent
        for (argument in effectful) {
            val name = "$prefix${next()}"
            val donor = factory.createProperty("val $name = __ktox_x")
            val placeholder = donor.initializer!!
            val reference = factory.createExpression(name)
            KtoxAnalysis.typeFqnOf(argument)?.let { reference.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            reference.putUserData(FREE_READ, true)
            val argumentNode = argument.node
            argumentNode.treeParent.replaceChild(argumentNode, reference.node)
            placeholder.node.treeParent.replaceChild(placeholder.node, argumentNode)
            // By node, not `addBefore`: the declaration holds the MOVED argument (see [insertMoved]).
            insertMoved(target, donor, child)
            target.addBefore(factory.createNewLine(), child)
        }
    }

    /** Numbers the temps [liftBeforeStatement] writes within one file. */
    private var outOfOrderArgumentTemps = 0

    /**
     * A `for` over a value whose `iterator()` is the PROGRAM's own (`operator fun iterator()` on a class, or an
     * extension) is a while over that iterator:
     *
     *     val __ktox_it0 = grid.iterator()
     *     while (__ktox_it0.hasNext()) { val v = __ktox_it0.next(); ... }
     *
     * Every target walks its own arrays and tables in a `for`, and a program class is neither. The range moves by
     * node, the body's statements too.
     */
    private fun lowerProgramIteratorLoops(file: KtFile) {
        for (loop in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtForExpression>()) {
            if (!loop.isValid) continue
            // A `for` over an ITERATOR walks the iterator itself (the standard library's `Iterator.iterator()` is the
            // iterator): a target walked it as its own array, and the loop ran no times.
            val walksItself = KtoxAnalysis.loopIteratesAnIterator(loop)
            if (!walksItself && !KtoxAnalysis.loopIteratesProgramIterator(loop)) continue
            val range = loop.loopRange ?: continue
            val parameter = loop.loopParameter ?: continue
            // A loop that is a branch's or another loop's unbraced body gets a block of its own to hold the iterator.
            val holder = loop.parent as? KtBlockExpression ?: braced(loop)
            val name = "__ktox_it${iteratorTemps++}"
            val declaration = factory.createProperty(if (walksItself) "val $name = __ktox_range" else "val $name = __ktox_range.iterator()")
            val rangePlaceholder =
                declaration.initializer.let { if (walksItself) it!! else (it as KtDotQualifiedExpression).receiverExpression }
            range.node.treeParent.removeChild(range.node)
            rangePlaceholder.node.treeParent.replaceChild(rangePlaceholder.node, range.node)
            val binding =
                parameter.destructuringDeclaration?.let { "val ${it.text} = $name.next()" }
                    ?: "val ${parameter.name}${parameter.typeReference?.text?.let { ": $it" }.orEmpty()} = $name.next()"
            val whileExpression = factory.createExpression("while ($name.hasNext()) {\n    $binding\n}") as org.jetbrains.kotlin.psi.KtWhileExpression
            val whileBody = whileExpression.body as KtBlockExpression
            val body = loop.body
            val statements =
                when (body) {
                    null -> emptyList()
                    is KtBlockExpression -> body.statements.toList()
                    else -> listOf(body)
                }
            for (statement in statements) {
                val node = statement.node
                node.treeParent.removeChild(node)
                whileBody.node.addChild(node, whileBody.rBrace!!.node)
                whileBody.node.addChild(factory.createNewLine().node, whileBody.rBrace!!.node)
            }
            insertMoved(holder, declaration, loop)
            holder.addBefore(factory.createNewLine(), loop)
            loop.node.treeParent.replaceChild(loop.node, whileExpression.node)
        }
    }

    /** Numbers the iterator temps [lowerProgramIteratorLoops] writes within one file. */
    private var iteratorTemps = 0

    /**
     * Stamps each `for` whose range may be a program's own Iterable as much as a target's collection
     * ([ITERATION_DISPATCH]), and each program class or object that implements Kotlin's iteration
     * ([KOTLIN_ITERATION]).
     */
    private fun stampIteration(file: KtFile) {
        for (loop in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtForExpression>()) {
            if (KtoxAnalysis.loopRangeIsAnIterableInterface(loop)) loop.putUserData(ITERATION_DISPATCH, true)
        }
        for (declaration in file.collectDescendantsOfType<KtClassOrObject>()) {
            KtoxAnalysis.kotlinIterationOf(declaration)?.let { declaration.putUserData(KOTLIN_ITERATION, it) }
        }
    }

    /**
     * A compound assignment or a `++`/`--` whose TARGET has an effect in it evaluates that effect once.
     *
     * Kotlin reads `f().x += 1` as: evaluate `f()` once, read `x` off it, add, store back through the same receiver.
     * Every target writes such a statement out as `target = target op value` in some form, which evaluates the
     * receiver TWICE - so `pick()[0] += 2` counted two picks, and a receiver with a side effect (a spawn, a pop, a
     * log line) had it twice. The value was right; only the effect ran again, which is the silent kind.
     *
     * The receiver of a qualified target and each index of an indexed one are lifted into a `val` ahead of the
     * statement when they are not [isEvaluationFree]; the target then names only temps and free reads, which a
     * second evaluation cannot change. The same machinery as the named-argument lift, for the same reason.
     */
    private fun lowerEffectfulCompoundTargets(file: KtFile) {
        fun targetParts(target: KtExpression?): List<KtExpression> =
            when (val t = target?.let { org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(it) }) {
                is org.jetbrains.kotlin.psi.KtArrayAccessExpression -> listOfNotNull(t.arrayExpression) + t.indexExpressions
                is KtQualifiedExpression -> listOfNotNull(t.receiverExpression)
                else -> emptyList()
            }

        val statements = mutableListOf<Pair<KtExpression, KtExpression?>>()
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid || binary.operationToken !in COMPOUND_ASSIGNMENT_TOKENS) continue
            statements += binary to binary.left
        }
        for (unary in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtUnaryExpression>()) {
            if (!unary.isValid) continue
            val token = unary.operationToken
            if (token != org.jetbrains.kotlin.lexer.KtTokens.PLUSPLUS && token != org.jetbrains.kotlin.lexer.KtTokens.MINUSMINUS) continue
            statements += unary to unary.baseExpression
        }
        for ((statement, target) in statements) {
            if (!statement.isValid) continue
            val effectful = targetParts(target).filterNot { isEvaluationFree(it) }
            if (effectful.isEmpty()) continue
            // Named as the receiver hoist always named them: the accessor lowering hoisted a complex receiver of
            // its own get+set pair as `__ktox_recvN`, and this is the same hoist for every target.
            liftBeforeStatement(statement, effectful, "__ktox_recv") { hoistCounter++ }
        }
    }

    /**
     * A compound assignment or a `++`/`--` whose target is reached through a SAFE call — `h?.hp += 5`, `h?.hp++` —
     * is the same statement inside `?.let`: `h?.let { __ktox_r -> __ktox_r.hp += 5 }`.
     *
     * That is what Kotlin defines it as: the receiver evaluated once, nothing happening when it is null, and a
     * step's value `Int?` (null then). Every target wrote the READ form of the safe call where an assignment
     * target was wanted — `(h != null ? h.hp : null) = …` in JS, a syntax error in lua, a temporary bound to a
     * reference in C++ — and none of it loaded; the accessor rewrite covered the one shape it knew (a call-form
     * setter). The `let` is a shape every target already renders, in statement and value position alike, and
     * the statement inside it is the original node, so every stamp it carries (the Int wrap, whether a step's
     * value is read) travels with it.
     */
    private fun lowerSafeCompoundTargets(file: KtFile) {
        val statements = mutableListOf<Pair<KtExpression, KtExpression?>>()
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid || binary.operationToken !in COMPOUND_ASSIGNMENT_TOKENS) continue
            statements += binary to binary.left
        }
        for (unary in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtUnaryExpression>()) {
            if (!unary.isValid || !unary.isStep()) continue
            statements += unary to unary.baseExpression
        }
        for ((statement, target) in statements) {
            if (!statement.isValid) continue
            val lhs =
                target?.let { org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(it) } as? KtSafeQualifiedExpression
                    ?: continue
            val selector = lhs.selectorExpression as? KtNameReferenceExpression ?: continue
            val receiver = lhs.receiverExpression
            val receiverType = KtoxAnalysis.typeFqnOf(receiver)?.removeSuffix("?")
            val skeleton =
                factory.createExpression("__ktox_recv?.let { __ktox_r -> __ktox_stmt }") as KtSafeQualifiedExpression
            val letCall = skeleton.selectorExpression as KtCallExpression
            val lambda = checkNotNull(letCall.lambdaArguments.single().getLambdaExpression())
            val statementSlot = checkNotNull(lambda.bodyExpression).statements.single()
            val receiverSlot = skeleton.receiverExpression
            // The target inside the let: `__ktox_r.prop`, its selector MOVED so the frontend's binding of the
            // property (and with it the accessor it resolves to) comes along; the parameter read carries the
            // receiver's type, which the frontend never saw it have.
            val dotted = factory.createExpression("__ktox_r.__ktox_sel") as KtDotQualifiedExpression
            val selectorSlot = checkNotNull(dotted.selectorExpression)
            receiverType?.let { dotted.receiverExpression.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            dotted.receiverExpression.putUserData(FREE_READ, true)
            statement.node.treeParent.replaceChild(statement.node, skeleton.node)
            statementSlot.node.treeParent.replaceChild(statementSlot.node, statement.node)
            val receiverNode = receiver.node
            receiverNode.treeParent.removeChild(receiverNode)
            receiverSlot.node.treeParent.replaceChild(receiverSlot.node, receiverNode)
            val selectorNode = selector.node
            selectorNode.treeParent.removeChild(selectorNode)
            selectorSlot.node.treeParent.replaceChild(selectorSlot.node, selectorNode)
            lhs.node.treeParent.replaceChild(lhs.node, dotted.node)
        }
    }

    private val COMPOUND_ASSIGNMENT_TOKENS: Set<org.jetbrains.kotlin.com.intellij.psi.tree.IElementType> =
        setOf(
            org.jetbrains.kotlin.lexer.KtTokens.PLUSEQ,
            org.jetbrains.kotlin.lexer.KtTokens.MINUSEQ,
            org.jetbrains.kotlin.lexer.KtTokens.MULTEQ,
            org.jetbrains.kotlin.lexer.KtTokens.DIVEQ,
            org.jetbrains.kotlin.lexer.KtTokens.PERCEQ,
        )

    /** What lifting a jump-elvis up out of [child] into [parent] does to WHEN it runs — see [hoistExpressionJumpElvis]. */
    private enum class LiftStep {
        /** [parent] always evaluates [child]: keep walking. */
        THROUGH,

        /** [child] is a whole branch that runs only sometimes, and can be given a block to land in. */
        BRANCH,

        /** [child] runs only sometimes, or more than once, and there is no statement list to land in. */
        UNLIFTABLE,
    }

    private fun liftStep(
        parent: PsiElement,
        child: PsiElement,
    ): LiftStep =
        when (parent) {
            is KtBinaryExpression ->
                if (parent.right === child && parent.operationToken in CONDITIONAL_RIGHT_OPERANDS) {
                    LiftStep.UNLIFTABLE
                } else {
                    LiftStep.THROUGH
                }
            is org.jetbrains.kotlin.psi.KtSafeQualifiedExpression ->
                if (parent.selectorExpression === child) LiftStep.UNLIFTABLE else LiftStep.THROUGH
            // The entry's expression is its branch; its conditions run only when no earlier entry matched.
            is org.jetbrains.kotlin.psi.KtWhenEntry ->
                if (parent.expression === child) LiftStep.BRANCH else LiftStep.UNLIFTABLE
            // An if/else arm or a loop body: the wrapper node the old check never looked through.
            is org.jetbrains.kotlin.psi.KtContainerNodeForControlStructureBody -> LiftStep.BRANCH
            // A while/do-while condition runs again on every pass; an if condition or a for range runs once.
            is org.jetbrains.kotlin.psi.KtContainerNode ->
                if (parent.parent is org.jetbrains.kotlin.psi.KtWhileExpressionBase) LiftStep.UNLIFTABLE else LiftStep.THROUGH
            else -> LiftStep.THROUGH
        }

    /**
     * Rewrites a destructuring lambda over componentN-backed elements into what Kotlin DEFINES
     * it as — a plain parameter plus `val x = __ktox_d.componentK()` locals — so every emitter
     * renders ordinary member calls (#147: the parameter-list expansion emitted
     * `function(a, b, c)` for a ONE-argument callback, and the record stamps unpack
     * positionally — both wrong for a class instance).
     *
     * Gated on the element's TYPE, because that — and only that — says whether the value the emitters
     * hand the callback carries componentN methods at all. The gate used to be the ENTRY COUNT, on the
     * claim that "3+ entries can never be a pair/entry record", and `Triple` is three entries and IS a
     * record: both emitters render `Triple(a, b, c)` as the same positional literal the infix `to`
     * renders, so pocket2's shop `.forEach { (index, newOffer, oldOffer) -> … }` emitted
     * `__ktox_d.component1()` against a JS ARRAY — `component1 is not a function`, one card into the
     * refresh (KTOX-ISSUES #246). In lua the same shape failed the BUILD instead, on the
     * unlowered-member guard.
     *
     * [KtoxAnalysis.destructuredParameterTypeFqn] answers what the element is, and anything the
     * STDLIB owns stays positional: the tuple/entry records ([KotlinMetadata.POSITIONAL_COMPONENT_TYPE_BASES])
     * plus every list/array shape that destructures through Kotlin's own componentN EXTENSIONS, none
     * of which exist as methods on an emitted array/table. Only a class the PROGRAM declares emits an
     * object whose componentN can be called — which is exactly the shape #147 was about.
     *
     * An UNRESOLVABLE element type keeps the positional routing too. That is the conservative
     * direction: positional is what the working 1- and 2-ary paths already do, and reading `[1]` off
     * an object is a wrong value, while calling `componentN()` on an array is a hard throw.
     */
    private fun rewriteComponentNDestructuredLambda(lambda: org.jetbrains.kotlin.psi.KtLambdaExpression) {
        val param = lambda.valueParameters.singleOrNull() ?: return
        val destructuring = param.destructuringDeclaration ?: return
        val entries = destructuring.entries
        if (destructuresPositionally(KtoxAnalysis.destructuredParameterTypeFqn(param))) return
        val body = lambda.functionLiteral.bodyExpression ?: return
        val paramName = "__ktox_d"
        // Locals first (insert BEFORE mutating the parameter list): one per entry, skipping
        // Kotlin's `_` placeholders — componentK is still SKIPPED positionally, not renumbered.
        insertComponentLocals(entries, paramName, body, body.firstChild)
        // Swap the destructuring parameter for the plain one.
        val donor = factory.createExpression("{ $paramName -> 0 }") as org.jetbrains.kotlin.psi.KtLambdaExpression
        param.replace(donor.valueParameters.single())
    }

    /**
     * A destructured lambda parameter over a POSITIONAL record - a Pair, a Triple, a list ([destructuresPositionally])
     * - where the lambda is a VALUE (assigned, returned, passed to a program's function) becomes `{ __ktox_d -> val
     * (a, b) = __ktox_d; ... }`: the destructuring declaration every target renders. A standard library call's lambda
     * argument is left alone; the emitters unpack the element a list or map helper hands it. The old rendering expanded
     * the entries into the parameter list (`function(a, b)`), so `lambda(3 to 4)` bound the pair to `a` and nothing
     * to `b` - an arithmetic on a table in lua, NaN in JS.
     */
    private fun rewritePositionalDestructuredLambda(lambda: org.jetbrains.kotlin.psi.KtLambdaExpression) {
        val param = lambda.valueParameters.singleOrNull() ?: return
        val destructuring = param.destructuringDeclaration ?: return
        val typeFqn = KtoxAnalysis.destructuredParameterTypeFqn(param)
        if (!destructuresPositionally(typeFqn)) return
        // A LIST element is unpacked here too, in a standard library call's lambda as anywhere: by index, a short one
        // throwing ([DESTRUCTURED_LIST]), which no helper's unpacking of the element did.
        val list = isDestructuredByIndex(typeFqn)
        if (!list && isStandardLibraryCallArgument(lambda)) return
        val body = lambda.functionLiteral.bodyExpression ?: return
        val anchor = body.firstChild ?: return
        val paramName = "__ktox_d"
        val declaration = factory.createDestructuringDeclaration("val ${destructuring.text} = $paramName")
        val inserted = body.addBefore(declaration, anchor) as? org.jetbrains.kotlin.psi.KtDestructuringDeclaration
        body.addBefore(factory.createNewLine(), anchor)
        if (typeFqn != null) inserted?.initializer?.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, typeFqn)
        if (list) inserted?.putUserData(DESTRUCTURED_LIST, true)
        val typeText = param.typeReference?.text?.let { ": $it" } ?: ""
        val donor = factory.createExpression("{ $paramName$typeText -> 0 }") as org.jetbrains.kotlin.psi.KtLambdaExpression
        param.replace(donor.valueParameters.single())
    }

    /** Whether [lambda] is an argument (trailing or in the parentheses) of a call bound to the standard library. */
    private fun isStandardLibraryCallArgument(lambda: org.jetbrains.kotlin.psi.KtLambdaExpression): Boolean {
        val call =
            when (val parent = lambda.parent) {
                is org.jetbrains.kotlin.psi.KtLambdaArgument -> parent.parent as? KtCallExpression
                is org.jetbrains.kotlin.psi.KtValueArgument -> parent.parent?.parent as? KtCallExpression
                else -> null
            } ?: return false
        return KtoxAnalysis.resolvesToStandardLibrary(call)
    }

    /**
     * The `for ((a, b) in xs)` face of [rewriteComponentNDestructuredLambda], gated on the same
     * element TYPE: a loop over a program-declared class binds its entries through the methods that
     * class carries, while the tuple/entry records stay the positional reads every emitter models
     * them as.
     *
     * Without it the loop form was positional UNCONDITIONALLY — `for ((name, power) in options)`
     * read `[1]`/`[2]` off a class instance, which is nil in lua and undefined in JS with no error
     * anywhere, the silent half of #246.
     */
    private fun rewriteComponentNDestructuredFor(loop: org.jetbrains.kotlin.psi.KtForExpression) {
        val destructuring = loop.destructuringDeclaration ?: return
        val param = loop.loopParameter ?: return
        val range = loop.loopRange ?: return
        val elementFqn = KtoxAnalysis.loopElementTypeFqn(range)
        if (isDestructuredByIndex(elementFqn)) {
            unpackListElement(loop, param, destructuring, elementFqn)
            return
        }
        if (destructuresPositionally(elementFqn)) return
        val body = loop.body?.let { blockBodyOf(loop, it) } ?: return
        val anchor = body.statements.firstOrNull() ?: return
        val paramName = "__ktox_d"
        insertComponentLocals(destructuring.entries, paramName, body, anchor)
        param.replace(factory.createParameter(paramName))
    }

    /**
     * `for ((a, b) in lists)` over LIST elements: `for (__ktox_d in lists) { val (a, b) = __ktox_d; ... }`, the statement
     * form, which reads each element by index and throws for a short one ([DESTRUCTURED_LIST]). The loop's own
     * positional read took a missing one as null.
     */
    private fun unpackListElement(
        loop: org.jetbrains.kotlin.psi.KtForExpression,
        param: org.jetbrains.kotlin.psi.KtParameter,
        destructuring: KtDestructuringDeclaration,
        elementFqn: String?,
    ) {
        val body = loop.body?.let { blockBodyOf(loop, it) } ?: return
        val anchor = body.statements.firstOrNull() ?: body.lastChild ?: return
        val paramName = "__ktox_d"
        val declaration = factory.createDestructuringDeclaration("val ${destructuring.text} = $paramName")
        val inserted = body.addBefore(declaration, anchor) as? KtDestructuringDeclaration
        body.addBefore(factory.createNewLine(), anchor)
        if (elementFqn != null) inserted?.initializer?.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, elementFqn)
        inserted?.putUserData(DESTRUCTURED_LIST, true)
        param.replace(factory.createParameter(paramName))
    }

    /** Whether a value of type [fqn] is destructured through a LIST's componentN ([DESTRUCTURED_BY_INDEX]). */
    private fun isDestructuredByIndex(fqn: String?): Boolean = fqn?.trimEnd('?')?.substringBefore('<')?.trim() in DESTRUCTURED_BY_INDEX

    /**
     * [body] as a BLOCK, wrapping a braceless single-expression body (`for (x in xs) total += x`) in
     * one so locals can be declared alongside it.
     *
     * The original expression is MOVED node-for-node, never re-parsed from text: the pre-pass has
     * already stamped the frontend's answers ([RESOLVED_CALLEE] and friends) onto the calls inside it,
     * and a PSI copy would drop every one of them — a named argument in a braceless loop body would
     * then reorder against nothing.
     */
    private fun blockBodyOf(
        loop: org.jetbrains.kotlin.psi.KtForExpression,
        body: KtExpression,
    ): KtBlockExpression? {
        if (body is KtBlockExpression) return body
        val donor = factory.createBlock("__ktox_body")
        val placeholder = donor.statements.singleOrNull() ?: return null
        val bodyNode = body.node
        // The body hangs off the loop through a CONTAINER node, not the loop directly, so the loop is
        // not its parent and cannot replace it.
        body.parent.node.replaceChild(bodyNode, donor.node)
        placeholder.parent.node.replaceChild(placeholder.node, bodyNode)
        return donor
    }

    /**
     * Statement-form destructuring — `val (a, b) = row` — lowered to the temp-plus-`componentK()`
     * locals Kotlin DEFINES it as, whenever the initializer is a program-declared class.
     *
     * The gate is [destructuresPositionally], the same one the lambda and loop forms use, so one
     * value cannot be read three ways. Both emitters lowered this form POSITIONALLY whatever the
     * type: lua read `__ktox_d[1]` off a class instance (nil, no error) and JS emitted `const [a, b]
     * = row`, an array pattern against a non-iterable class instance — `TypeError: row is not
     * iterable`, which in panorama abandons the rest of the script.
     *
     * The temp is NUMBERED. Two destructurings in one block both binding a fixed `__ktox_d` is a
     * hard `SyntaxError: Identifier '__ktox_d' has already been declared` in JS (lua would merely
     * shadow), and the numbering also keeps it clear of the lambda form's `__ktox_d` PARAMETER when
     * a lowered statement lands inside a lowered lambda.
     */
    private fun rewriteComponentNDestructuringStatements(file: KtFile) {
        for (decl in file.collectDescendantsOfType<KtDestructuringDeclaration>()) {
            val block = decl.parent as? KtBlockExpression ?: continue
            val init = decl.initializer ?: continue
            val initFqn = KtoxAnalysis.typeFqnOf(init)
            if (destructuresPositionally(initFqn)) {
                if (isDestructuredByIndex(initFqn)) decl.putUserData(DESTRUCTURED_LIST, true)
                continue
            }
            val entries = decl.entries
            if (entries.isEmpty()) continue
            val tempName = "__ktox_d${++statementDestructuringTemps}"
            val holder = factory.createProperty("val $tempName = __ktox_init")
            val placeholder = holder.initializer ?: continue
            // The initializer subtree is MOVED, never rebuilt from text.
            placeholder.parent.node.replaceChild(placeholder.node, init.node.also { decl.node.removeChild(it) })
            // ...and the holder goes into the block by node too (see [insertMoved]).
            insertMoved(block, holder, decl)
            block.addBefore(factory.createNewLine(), decl)
            insertComponentLocals(entries, tempName, block, decl, initFqn)
            decl.delete()
        }
    }

    /**
     * Inserts one `val <name> = <receiver>.componentK()` local per destructuring entry into [block]
     * before [anchor], stamping each synthesized call [DECLARED_MEMBER_CALL].
     *
     * Kotlin's `_` placeholders bind nothing, and componentK is still SKIPPED positionally rather
     * than renumbered. The stamp is what keeps the name-based stdlib pass off a call whose receiver
     * the binding context cannot type — see [DECLARED_MEMBER_CALL].
     */
    private fun insertComponentLocals(
        entries: List<org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry>,
        receiverName: String,
        block: KtBlockExpression,
        anchor: PsiElement,
        /** The destructured value's type, carried onto each synthesized receiver read (no frontend saw those). */
        receiverFqn: String? = null,
    ) {
        entries.forEachIndexed { i, entry ->
            val name = entry.name ?: return@forEachIndexed
            if (name == "_") return@forEachIndexed
            val local = factory.createProperty("val $name = $receiverName.component${i + 1}()")
            val inserted = block.addBefore(local, anchor) as? KtProperty
            block.addBefore(factory.createNewLine(), anchor)
            val qualified = inserted?.initializer as? KtQualifiedExpression
            (qualified?.selectorExpression as? KtCallExpression)?.putUserData(DECLARED_MEMBER_CALL, true)
            // A statically typed target reads the receiver's model (a reference, `->`) off its type; the synthesized
            // read has none unless it is told - C++ called `__ktox_d1.component1()` on a shared_ptr.
            if (receiverFqn != null) qualified?.receiverExpression?.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, receiverFqn)
        }
    }

    /** The types Kotlin destructures through a LIST's componentN: by index, a short one throwing ([DESTRUCTURED_LIST]). */
    private val DESTRUCTURED_BY_INDEX: Set<String> =
        setOf(
            "kotlin.collections.List", "kotlin.collections.MutableList", "kotlin.collections.ArrayList", "java.util.ArrayList",
            "kotlin.Array", "kotlin.IntArray", "kotlin.LongArray", "kotlin.ShortArray", "kotlin.ByteArray", "kotlin.FloatArray",
            "kotlin.DoubleArray", "kotlin.BooleanArray", "kotlin.CharArray",
        )

    /** Numbers the statement-form destructuring temps within one file — see the rewrite's notes. */
    private var statementDestructuringTemps = 0

    /**
     * Whether a destructured element of type [elementFqn] is read POSITIONALLY by the emitters —
     * true also when [elementFqn] is null (type unknown), which is the conservative answer.
     *
     * The tuple/entry records are named outright, in the set the EXPLICIT-call form
     * ([tupleComponentIndex]) reads too — one question, one answer, wherever it is asked. The stdlib
     * NAMESPACES then cover the rest, because no stdlib value survives into a target as an object
     * carrying methods: a List/Array element destructures through Kotlin's componentN EXTENSIONS, so
     * there is nothing on the value to call there either, and the next shape nobody enumerated
     * (`MatchResult.Destructured`) would otherwise dispatch componentN into an array — #246 again.
     */
    private fun destructuresPositionally(elementFqn: String?): Boolean {
        val fqn = elementFqn?.trimEnd('?')?.substringBefore('<')?.trim() ?: return true
        if (fqn.substringAfterLast('.') in KotlinMetadata.POSITIONAL_COMPONENT_TYPE_BASES) return true
        return STDLIB_TYPE_PACKAGES.any { fqn.startsWith(it) }
    }

    private fun qualifyBareMemberWrite(
        bin: KtBinaryExpression,
        owner: KtClassOrObject?,
    ): KtQualifiedExpression? {
        val ref = bin.left as? KtNameReferenceExpression ?: return null
        val name = ref.getReferencedName()
        if (ref.isLocalVariableName(name)) return null
        // Scope-receiver leg first — Kotlin's innermost-receiver rule (#104).
        resolution.scopeFunctionReceiverFqnAt(ref, owner)?.let { receiverFqn ->
            if (resolution.receiverTypeDeclaresProperty(receiverFqn, name)) {
                return spellBareOnThis(ref, name) as KtQualifiedExpression
            }
        }
        // Extension-receiver leg — the WRITE twin of rewriteBareAccessorRead's extension leg
        // (#153): a bare assignment inside an extension body to a property the RECEIVER
        // declares is `this.name = …` under Kotlin's implicit-this rule. Bare, it emitted a
        // GLOBAL write — silently in every dynamic VM, an undeclared identifier in C++.
        extensionReceiverFqnAt(ref)?.let { extFqn ->
            if (resolution.bareReadBindsExtensionReceiver(extFqn, name)) {
                return spellBareOnThis(ref, name) as KtQualifiedExpression
            }
        }
        // Classpath-inherited leg (#230), the write twin of rewriteBareAccessorRead's
        // classpathInheritedGetter leg. A property the owner's SOURCE chain declares stays
        // bare here — the ordinary member lowering owns it.
        if (owner != null && !sourceChainDeclaresProperty(owner, name)) {
            owner.fqName?.asString()?.let { ownerFqn ->
                if (resolution.classpathInheritedSetter(ownerFqn, name)) {
                    return spellBareOnThis(ref, name) as KtQualifiedExpression
                }
            }
        }
        return null
    }

    /**
     * Whether [owner] or any SOURCE supertype declares a member property named [name] — a body
     * `val`/`var` or a primary-constructor `val`/`var` parameter. The source-membership gate for
     * [qualifyBareMemberWrite]'s classpath-inherited leg.
     */
    private fun sourceChainDeclaresProperty(
        owner: KtClassOrObject,
        name: String,
    ): Boolean {
        var cls: KtClassOrObject? = owner
        val seen = mutableSetOf<String>()
        while (cls != null) {
            val inBody =
                cls.declarations
                    .filterIsInstance<KtProperty>()
                    .any { it.name == name && it.receiverTypeReference == null }
            val inCtor =
                (cls as? org.jetbrains.kotlin.psi.KtClass)
                    ?.primaryConstructor
                    ?.valueParameters
                    ?.any { it.hasValOrVar() && it.name == name } == true
            if (inBody || inCtor) return true
            cls = cls.superTypeListEntries
                .mapNotNull { it.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim() }
                .firstNotNullOfOrNull { superName ->
                    if (!seen.add(superName)) return@firstNotNullOfOrNull null
                    resolution
                        .resolveSymbols(superName)
                        .filterIsInstance<org.jetbrains.kotlin.psi.KtClass>()
                        .firstOrNull()
                }
        }
        return false
    }

    private fun rewriteSetterAssignment(
        bin: KtBinaryExpression,
        owner: KtClassOrObject?,
    ): PsiElement? {
        val compoundOp = COMPOUND_OPS[bin.operationToken]
        if (bin.operationToken != org.jetbrains.kotlin.lexer.KtTokens.EQ && compoundOp == null) return null
        if (compoundOp != null && topLevelAccessorPropertyOf(bin.left) != null) return writeOutTopLevelCompound(bin, compoundOp)
        if (compoundOp != null) writeOutCompoundThroughSetter(bin, compoundOp)?.let { return it }
        val lhs = (bin.left as? KtQualifiedExpression) ?: qualifyBareMemberWrite(bin, owner) ?: return null
        if (lhs.getUserData(BACKING_FIELD_REF) != null) return null
        val safe = lhs is KtSafeQualifiedExpression
        val selector = lhs.selectorExpression as? KtNameReferenceExpression ?: return null
        val receiverExpr = lhs.receiverExpression
        if (receiverExpr is KtSuperExpression) return null
        val rhs = bin.right ?: return null
        val propName = selector.getReferencedName()
        val setter = resolution.resolveMemberPropertyAccess(receiverExpr, propName, true, owner)
        if (!isCleanIdentifier(setter.name)) return null
        if (compoundOp == null) {
            if (!setter.isFunctionCall) return null // plain/renamed field writes are leaf renames
            // Plain `recv.prop = rhs` -> `recv.SetProp(rhs)` (safe form keeps its `?.`).
            val op = if (safe) "?." else "."
            val skeleton =
                factory.createExpression("__ktox_r$op${setter.name}(__ktox_v)") as KtQualifiedExpression
            val skeletonCall = skeleton.selectorExpression as KtCallExpression
            val skeletonArg = skeletonCall.valueArguments.single().getArgumentExpression() ?: return null
            // MOVE the original subtrees (detach, then splice) — stamps/userData must survive.
            val receiverNode = receiverExpr.node
            val rhsNode = rhs.node
            receiverNode.treeParent.removeChild(receiverNode)
            bin.node.removeChild(rhsNode)
            skeleton.node.replaceChild(skeleton.receiverExpression.node, receiverNode)
            skeletonArg.parent.node.replaceChild(skeletonArg.node, rhsNode)
            bin.parent.node.replaceChild(bin.node, skeleton.node)
            skeleton.putUserData(ASSIGNMENT_CALL, true)
            return skeleton
        }
        // Compound `recv.prop OP= rhs` — the accessor MATRIX decides the synthesized shape (each
        // side independently a CALL or a renamed FIELD):
        //   call+call:   recv.SetProp(recv.GetProp() OP rhs)
        //   field+call:  recv.SetProp(recv.field OP rhs)      (read the field, write the setter)
        //   call+field:  recv.field = recv.GetProp() OP rhs   (read the getter, write the field)
        // (field+field is a plain compound after the leaf rename — nothing to synthesize.) The
        // receiver is duplicated: MOVE into the write position, fresh PSI copy into the read
        // position (children lower during descent into the replacement). A SAFE receiver is
        // supported for the call-setter shapes when it is a simple name / `this` — the duplicate
        // mention only evaluates when the safe call fires, so `hn?.hp += 5` becomes
        // `hn?.SetHp(hn.GetHp() + 5)` with intact nil semantics.
        val getter = resolution.resolveMemberPropertyAccess(receiverExpr, propName, false, owner)
        if (!isCleanIdentifier(getter.name)) return null
        if (!getter.isFunctionCall && !setter.isFunctionCall) return null
        if (safe && !setter.isFunctionCall) return null
        // The receiver is mentioned twice below; Kotlin evaluates it ONCE. Complex receivers are
        // hoisted into a synthesized local first (`val __ktox_recvN = foo()`), so both mentions read
        // the local. A complex receiver outside a block (braceless control body) stays on the hooks.
        val effectiveReceiver =
            if (receiverExpr is KtNameReferenceExpression || receiverExpr is KtThisExpression) {
                receiverExpr
            } else {
                hoistReceiver(bin, receiverExpr, owner) ?: return null
            }
        val readPart = if (getter.isFunctionCall) "__ktox_g.${getter.name}()" else "__ktox_g.${getter.name}"
        val writeOp = if (safe) "?." else "."
        val receiverCopy = effectiveReceiver.copy()
        // A copy carries none of what the lowering stamped on the original: what the receiver may hold goes with it.
        effectiveReceiver.getUserData(ENUM_ENTRY_RECEIVER)?.let { receiverCopy.putUserData(ENUM_ENTRY_RECEIVER, it) }
        val receiverNode = effectiveReceiver.node
        val rhsNode = rhs.node
        if (setter.isFunctionCall) {
            val skeleton =
                factory.createExpression(
                    "__ktox_r$writeOp${setter.name}($readPart $compoundOp __ktox_v)",
                ) as KtQualifiedExpression
            val skeletonCall = skeleton.selectorExpression as KtCallExpression
            val argBinary =
                skeletonCall.valueArguments.single().getArgumentExpression() as? KtBinaryExpression
                    ?: return null
            val getterQualified = argBinary.left as? KtDotQualifiedExpression ?: return null
            val vPlaceholder = argBinary.right ?: return null
            carryOperatorStamps(bin, argBinary)
            typedLike(getterQualified, bin.left)
            receiverNode.treeParent.removeChild(receiverNode)
            bin.node.removeChild(rhsNode)
            skeleton.node.replaceChild(skeleton.receiverExpression.node, receiverNode)
            getterQualified.node.replaceChild(getterQualified.receiverExpression.node, receiverCopy.node)
            argBinary.node.replaceChild(vPlaceholder.node, rhsNode)
            bin.parent.node.replaceChild(bin.node, skeleton.node)
            skeleton.putUserData(ASSIGNMENT_CALL, true)
            return skeleton
        }
        // call+field: a synthesized plain assignment `recv.field = recv.GetProp() OP rhs`.
        val skeleton =
            factory.createExpression(
                "__ktox_r.${setter.name} = $readPart $compoundOp __ktox_v",
            ) as KtBinaryExpression
        val writeLhs = skeleton.left as? KtDotQualifiedExpression ?: return null
        val rhsBinary = skeleton.right as? KtBinaryExpression ?: return null
        val getterQualified = rhsBinary.left as? KtDotQualifiedExpression ?: return null
        val vPlaceholder = rhsBinary.right ?: return null
        carryOperatorStamps(bin, rhsBinary)
        typedLike(getterQualified, bin.left)
        receiverNode.treeParent.removeChild(receiverNode)
        bin.node.removeChild(rhsNode)
        writeLhs.node.replaceChild(writeLhs.receiverExpression.node, receiverNode)
        getterQualified.node.replaceChild(getterQualified.receiverExpression.node, receiverCopy.node)
        rhsBinary.node.replaceChild(vPlaceholder.node, rhsNode)
        bin.parent.node.replaceChild(bin.node, skeleton.node)
        return skeleton
    }

    /**
     * Rewrites `recv.prop++` / `recv.prop--` on a property with at least one CALL-form accessor.
     * Statement position: both-call synthesizes `recv.SetProp(recv.GetProp() + 1)` directly; a MIXED
     * property (call + renamed field) re-expresses as `recv.prop OP= 1` for the compound matrix.
     * Expression position (needs the pre/post value) pipes through a synthesized `let`, each side
     * independently a call or a field. Pure-field properties keep the native shape (leaf rename).
     */
    /** The top-level property with an accessor body that [expression], a bare name, is bound to. */
    private fun topLevelAccessorPropertyOf(expression: KtExpression?): KtProperty? {
        val ref = expression as? KtNameReferenceExpression ?: return null
        val property = KtoxAnalysis.declarationOfReference(ref) as? KtProperty ?: return null
        if (property.parent !is KtFile || property.receiverTypeReference != null) return null
        if (property.getter?.bodyExpression == null && property.setter?.bodyExpression == null) return null
        return property
    }

    /** A read of the top-level property [written] names, with the type that read answers. */
    private fun topLevelRead(written: KtNameReferenceExpression): KtExpression {
        val read = factory.createExpression(written.getReferencedName())
        KtoxAnalysis.typeFqnOf(written)?.let { read.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
        return read
    }

    /**
     * `items += name`, where `items` is a bare property written through a setter of its own (a member's, an object's or
     * a companion's) or a property an enum keeps for its entries ([ENUM_PROPERTY_READ]), is `items = items + name`: the
     * assignment Kotlin defines it as, which every target already writes through that setter or into that slot. The
     * read is the target as written, MOVED, so the frontend's binding and what was stamped on it come along, and the
     * operation carries what the compound was stamped with ([carryOperatorStamps]). Each target computed the value
     * itself and guessed: a list's `+` was a number's in lua and a String's in JS. A compound the frontend bound to an
     * `...Assign` operator changes its target in place and is no assignment.
     */
    private fun writeOutCompoundThroughSetter(
        bin: KtBinaryExpression,
        op: String,
    ): PsiElement? {
        val target = bin.left ?: return null
        val value = bin.right ?: return null
        if (KtoxAnalysis.resolvedCallableFqn(bin.operationReference)?.endsWith("Assign") == true) return null
        // Read before the shape checks below narrow `target`.
        val targetNode = target.node
        val valueNode = value.node
        val written: KtExpression =
            when {
                target is KtDotQualifiedExpression && target.getUserData(ENUM_PROPERTY_READ) != null -> {
                    val copy = target.copy() as KtDotQualifiedExpression
                    copy.putUserData(ENUM_PROPERTY_READ, target.getUserData(ENUM_PROPERTY_READ))
                    // A copy carries none of what the lowering stamped on the original: what the receiver may hold goes with it.
                    target.receiverExpression.getUserData(ENUM_ENTRY_RECEIVER)?.let { copy.receiverExpression.putUserData(ENUM_ENTRY_RECEIVER, it) }
                    KtoxAnalysis.typeFqnOf(target.receiverExpression)?.let { copy.receiverExpression.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
                    copy
                }
                target is KtNameReferenceExpression && writesThroughBareSetter(target) -> factory.createExpression(target.getReferencedName())
                else -> return null
            }
        val skeleton = factory.createExpression("__ktox_t = __ktox_g $op __ktox_v") as KtBinaryExpression
        val operation = skeleton.right as? KtBinaryExpression ?: return null
        carryOperatorStamps(bin, operation)
        bin.node.removeChild(targetNode)
        bin.node.removeChild(valueNode)
        skeleton.node.replaceChild(skeleton.left!!.node, written.node)
        operation.node.replaceChild(operation.left!!.node, targetNode)
        operation.node.replaceChild(operation.right!!.node, valueNode)
        bin.parent.node.replaceChild(bin.node, skeleton.node)
        return skeleton
    }

    /**
     * Whether [ref], a bare name the frontend bound to a member property of a class or an object (not a local, not a
     * top-level property, not a classpath one), is written through a setter call: the one that property's accessor
     * matrix answers, as the plain assignment's own path asks it.
     */
    private fun writesThroughBareSetter(ref: KtNameReferenceExpression): Boolean {
        val name = ref.getReferencedName()
        if (ref.isLocalVariableName(name) || ref.isShadowedByLocalBinding(name)) return false
        val declaration = KtoxAnalysis.declarationOfReference(ref) as? org.jetbrains.kotlin.psi.KtNamedDeclaration ?: return false
        if (declaration !is KtProperty && declaration !is org.jetbrains.kotlin.psi.KtParameter) return false
        if (declaration.parent is KtFile || (declaration as? KtProperty)?.isLocal == true) return false
        return resolvePropertyAccess(declaration, name, null, isSetter = true, file = ref.containingKtFile).isFunctionCall
    }

    /**
     * `total += 3` on a top-level property read and written through its accessors is `total = total + 3`, the sum
     * carrying what the compound's arithmetic is (an Int's wraps). Each target wrote the accessors' calls itself and
     * left the arithmetic plain.
     */
    private fun writeOutTopLevelCompound(
        bin: KtBinaryExpression,
        op: String,
    ): PsiElement? {
        val written = bin.left as? KtNameReferenceExpression ?: return null
        val value = bin.right ?: return null
        val skeleton = factory.createExpression("__ktox_l = __ktox_g $op __ktox_v") as KtBinaryExpression
        val sum = skeleton.right as? KtBinaryExpression ?: return null
        carryOperatorStamps(bin, sum)
        KtoxAnalysis.typeFqnOf(written)?.let { sum.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
        val read = topLevelRead(written)
        sum.node.replaceChild(sum.left!!.node, read.node)
        val valueNode = value.node
        bin.node.removeChild(valueNode)
        sum.node.replaceChild(sum.right!!.node, valueNode)
        val writtenNode = written.node
        bin.node.removeChild(writtenNode)
        skeleton.node.replaceChild(skeleton.left!!.node, writtenNode)
        bin.parent.node.replaceChild(bin.node, skeleton.node)
        return skeleton
    }

    /**
     * `total++` on a top-level property read and written through its accessors, or on a bare member's, an object's or a
     * companion's property written through a setter of its own ([writesThroughBareSetter]): `total = total + 1` where
     * the value is not read, and through `let` where it is. The value of `total++` is the one read before the write; the
     * value of `++total` is READ AGAIN after it, as Kotlin does whether or not anything takes it, so a getter that counts
     * its calls counts that one. A top-level one was written as an assignment to the getter's call, which no target
     * loads; a member's stored into its field and never ran the setter.
     */
    private fun stepTopLevelProperty(
        unary: KtUnaryExpression,
        op: String,
    ): PsiElement? {
        val written = unary.baseExpression as? KtNameReferenceExpression ?: return null
        val name = written.getReferencedName()
        val type = KtoxAnalysis.typeFqnOf(written)
        val postfix = unary is org.jetbrains.kotlin.psi.KtPostfixExpression
        val valueRead = unary.getUserData(STEP_VALUE_READ) == true
        val text =
            when {
                !valueRead -> "$name = $name $op 1"
                postfix -> "$name.let { __ktox_old -> $name = __ktox_old $op 1; __ktox_old }"
                else -> "($name $op 1).let { __ktox_new -> $name = __ktox_new; $name }"
            }
        val skeleton = factory.createExpression(text)
        // A getter of the property's own is called once more after the write; a field read again does nothing, and a
        // read alone is no statement in every target.
        val readsThroughGetter = (KtoxAnalysis.declarationOfReference(written) as? KtProperty)?.getter?.bodyExpression != null
        if (!valueRead && !postfix && readsThroughGetter) {
            // The read Kotlin makes after the write, as a statement of its own behind it.
            val block = (unary.parent as? KtBlockExpression) ?: braced(unary)
            val read = factory.createExpression(name)
            type?.let { read.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
            val anchor = unary.node.treeNext
            block.node.addChild(factory.createNewLine().node, anchor)
            block.node.addChild(read.node, anchor)
        }
        for (step in (listOf(skeleton) + skeleton.collectDescendantsOfType<KtBinaryExpression>()).filterIsInstance<KtBinaryExpression>()) {
            if (step.operationReference.text != op) continue
            carryOperatorStamps(unary, step)
            type?.let { step.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
        }
        for (read in skeleton.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == name }) {
            type?.let { read.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
        }
        type?.let { skeleton.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
        unary.parent.node.replaceChild(unary.node, skeleton.node)
        return skeleton
    }

    private fun rewriteIncDec(
        unary: KtUnaryExpression,
        owner: KtClassOrObject?,
    ): PsiElement? {
        val op =
            when (unary.operationReference.text) {
                "++" -> "+"
                "--" -> "-"
                else -> return null
            }
        if (topLevelAccessorPropertyOf(unary.baseExpression) != null) return stepTopLevelProperty(unary, op)
        if ((unary.baseExpression as? KtNameReferenceExpression)?.let { writesThroughBareSetter(it) } == true) {
            return stepTopLevelProperty(unary, op)
        }
        val lhs = unary.baseExpression as? KtDotQualifiedExpression ?: return null
        if (lhs.getUserData(BACKING_FIELD_REF) != null) return null
        val selector = lhs.selectorExpression as? KtNameReferenceExpression ?: return null
        val receiverExpr = lhs.receiverExpression
        if (receiverExpr is KtSuperExpression) return null
        val propName = selector.getReferencedName()
        val setter = resolution.resolveMemberPropertyAccess(receiverExpr, propName, true, owner)
        val getter = resolution.resolveMemberPropertyAccess(receiverExpr, propName, false, owner)
        // PURE-FIELD properties (both sides the same renamed/plain field) keep the native `++/--`
        // shape — the read path's position-agnostic leaf rename covers them.
        if (!setter.isFunctionCall && !getter.isFunctionCall) return null
        if (!isCleanIdentifier(setter.name) || !isCleanIdentifier(getter.name)) return null
        // MIXED property (one CALL side, one renamed-FIELD side) in STATEMENT position: re-express
        // as `recv.prop OP= 1` and return it — the walker re-dispatches the replacement and the
        // compound MATRIX owns the mixed shapes (evaluate-once receiver hoisting included).
        val valueRead = unary.getUserData(STEP_VALUE_READ) == true
        if ((!setter.isFunctionCall || !getter.isFunctionCall) && !valueRead) {
            val skeleton = factory.createExpression("__ktox_l ${op}= 1") as KtBinaryExpression
            carryOperatorStamps(unary, skeleton)
            val skeletonLhs = skeleton.left ?: return null
            val lhsNode = lhs.node
            unary.node.removeChild(lhsNode)
            skeleton.node.replaceChild(skeletonLhs.node, lhsNode)
            unary.parent.node.replaceChild(unary.node, skeleton.node)
            return skeleton
        }
        if (setter.isFunctionCall && getter.isFunctionCall && !valueRead) {
            // STATEMENT position: the value is discarded -> a plain get-op-set call. Complex
            // receivers hoist into a local first (evaluate-once; see hoistReceiver) when a block is
            // available to insert into; otherwise the hooks keep the shape.
            val effectiveReceiver =
                if (receiverExpr is KtNameReferenceExpression || receiverExpr is KtThisExpression) {
                    receiverExpr
                } else {
                    hoistReceiver(unary, receiverExpr, owner) ?: return null
                }
            val skeleton =
                factory.createExpression(
                    "__ktox_r.${setter.name}(__ktox_g.${getter.name}() $op 1)",
                ) as KtDotQualifiedExpression
            val skeletonCall = skeleton.selectorExpression as KtCallExpression
            val argBinary =
                skeletonCall.valueArguments.single().getArgumentExpression() as? KtBinaryExpression
                    ?: return null
            val getterQualified = argBinary.left as? KtDotQualifiedExpression ?: return null
            carryOperatorStamps(unary, argBinary)
            val receiverCopy = effectiveReceiver.copy()
            val receiverNode = effectiveReceiver.node
            receiverNode.treeParent.removeChild(receiverNode)
            skeleton.node.replaceChild(skeleton.receiverExpression.node, receiverNode)
            getterQualified.node.replaceChild(getterQualified.receiverExpression.node, receiverCopy.node)
            unary.parent.node.replaceChild(unary.node, skeleton.node)
            skeleton.putUserData(ASSIGNMENT_CALL, true)
            return skeleton
        }
        // EXPRESSION position: the value matters (post yields the OLD value, pre the NEW), so the
        // rewrite pipes it through a synthesized stdlib `let` -- the setter's return value is NOT the
        // property value (the retired hook read it and produced nil). The receiver is mentioned twice
        // (getter arg + setter call inside the lambda), so anything but a simple name / `this` is
        // hoisted into a local first, as the statement forms do.
        val effectiveReceiver =
            if (receiverExpr is KtNameReferenceExpression || receiverExpr is KtThisExpression) {
                receiverExpr
            } else {
                hoistReceiver(unary, receiverExpr, owner) ?: return null
            }
        val postfix = unary is org.jetbrains.kotlin.psi.KtPostfixExpression
        // Each side is independently a CALL or a renamed FIELD (the mixed matrix, same as compounds).
        val readPart = if (getter.isFunctionCall) "__ktox_g.${getter.name}()" else "__ktox_g.${getter.name}"
        fun writeStmt(v: String) =
            if (setter.isFunctionCall) "__ktox_r.${setter.name}($v)" else "__ktox_r.${setter.name} = $v"
        val text =
            if (postfix) {
                "$readPart.let { __ktox_old -> ${writeStmt("__ktox_old $op 1")}; __ktox_old }"
            } else {
                "($readPart $op 1).let { __ktox_new -> ${writeStmt("__ktox_new")}; __ktox_new }"
            }
        val skeleton = factory.createExpression(text) as KtDotQualifiedExpression
        // Getter side: the `let` receiver (postfix) or the parenthesized binary's left (prefix).
        val getterQualified =
            if (postfix) {
                skeleton.receiverExpression as? KtDotQualifiedExpression ?: return null
            } else {
                val paren =
                    skeleton.receiverExpression as? org.jetbrains.kotlin.psi.KtParenthesizedExpression
                        ?: return null
                (paren.expression as? KtBinaryExpression)?.left as? KtDotQualifiedExpression ?: return null
            }
        // Setter side: the first statement of the lambda body.
        val letCall = skeleton.selectorExpression as? KtCallExpression ?: return null
        val lambda =
            letCall.lambdaArguments.firstOrNull()?.getLambdaExpression() ?: return null
        val setterStmt = lambda.bodyExpression?.statements?.firstOrNull() ?: return null
        val setterQualified =
            (
                if (setter.isFunctionCall) {
                    setterStmt as? KtDotQualifiedExpression
                } else {
                    // Field-setter side: the statement is the assignment `__ktox_r.field = …`.
                    (setterStmt as? KtBinaryExpression)?.left as? KtDotQualifiedExpression
                }
            ) ?: return null
        // The `+ 1` the rewrite wrote is the step's arithmetic: postfix inside the write, prefix as the `let` receiver.
        val stepping: KtBinaryExpression? =
            if (postfix) {
                when (setterStmt) {
                    is KtDotQualifiedExpression ->
                        (setterStmt.selectorExpression as? KtCallExpression)
                            ?.valueArguments
                            ?.singleOrNull()
                            ?.getArgumentExpression() as? KtBinaryExpression
                    is KtBinaryExpression -> setterStmt.right as? KtBinaryExpression
                    else -> null
                }
            } else {
                (skeleton.receiverExpression as? org.jetbrains.kotlin.psi.KtParenthesizedExpression)?.expression as? KtBinaryExpression
            }
        stepping?.let { carryOperatorStamps(unary, it) }
        val receiverCopy = effectiveReceiver.copy()
        val receiverNode = effectiveReceiver.node
        lhs.node.removeChild(receiverNode)
        getterQualified.node.replaceChild(getterQualified.receiverExpression.node, receiverNode)
        setterQualified.node.replaceChild(setterQualified.receiverExpression.node, receiverCopy.node)
        unary.parent.node.replaceChild(unary.node, skeleton.node)
        return skeleton
    }

    /**
     * Classifies a stdlib SCOPE-FUNCTION call: the name matches and NO user symbol (source, receiver-
     * scoped) shadows it. The stdlib scope functions never carry a @NativeName, so a resolvable symbol
     * for the name means a user override — not a scope function.
     */
    private fun classifyScopeFunction(
        call: KtCallExpression,
        source: String,
        receiverExpr: KtExpression?,
        owner: KtClassOrObject?,
    ) {
        if (source !in SCOPE_FUNCTIONS) return
        // A program declaration of the name the frontend bound — a member `let`, an extension
        // `apply` of the program's own — is that declaration; the standard library's scope
        // function is claimed only where the frontend bound the call there, or bound nothing.
        if (boundToProgramDeclaration(call)) return
        // A site the frontend bound to the standard library's own function IS the scope function,
        // whatever same-named member the receiver's type declares (`Plain().also { }` beside a
        // `fun also(x: Int)`); the by-name claim decides for a call it did not bind.
        if (call.getUserData(STANDARD_LIBRARY_CALLEE) != true) {
            val receiverFqn = receiverExpr?.let { resolution.getReceiverFqn(it, owner) }
            if (claimsQualifiedAccess(resolution.resolveSymbolForReceiver(source, receiverFqn))) return
        }
        call.putUserData(SCOPE_FUNCTION, source)
    }

    /**
     * Classifies a SAFE call whose result type is KNOWN Boolean (`x?.isAlive()`, `s?.startsWith(p)`)
     * — via the stdlib fixed-return table or classpath return-type resolution. Emitters use the tag
     * to pick a false-preserving nil-guard shape.
     */
    private fun classifyBooleanResult(
        e: KtQualifiedExpression,
        call: KtCallExpression,
        source: String,
        owner: KtClassOrObject?,
    ) {
        // The fixed-return table is keyed on the NAME and answers only for a call the frontend did
        // not bind to a program declaration: a program member of the stdlib's name
        // (`isEmpty(): String`) has the type its own descriptor gives it.
        val fixed =
            KotlinMetadata.STDLIB_FIXED_RETURN_TYPES[source]?.takeUnless { boundToProgramDeclaration(call) }
        val resultType =
            if (fixed != null && resolution.resolveSymbolForReceiver(source, null) == null) {
                fixed
            } else {
                resolution.getReceiverFqn(e, owner)
            }
        val simple = resultType?.substringAfterLast('.')?.substringBefore('<')?.trimEnd('?')?.trim()
        if (simple == "Boolean" || simple == "boolean") call.putUserData(BOOLEAN_RESULT, true)
    }

    /**
     * Classifies a stdlib-NAMED selector call that resolution could not attribute to any user or
     * native symbol: the language modules may apply their name-based stdlib call lowerings
     * (`list.add(x)` → `ktox_add(list, x)`, `s.split(…)` → helper, scope functions, …). A member call on a
     * RUNTIME CLASS's value (an Iterator's `hasNext`, a StringBuilder's `append`) is that class's own member
     * ([RUNTIME_CLASS_MEMBER]) whatever its name: `it.hasNext()` carries no stdlib name and was refused as an
     * unlowered stdlib call.
     */
    private fun classifyStdlibSelectorCall(
        call: KtCallExpression,
        source: String,
        receiverExpr: KtExpression?,
        owner: KtClassOrObject?,
    ) {
        // Not a call bound to a stdlib extension on ANY receiver: `sb.apply(block)` is the scope function, which every
        // target lowers, and taken for the class's member it rendered `sb:apply(block)` - a nil call. An extension
        // on the class itself (`sb.clear()`, `sb.isEmpty()`) is the runtime class's member.
        if (receiverExpr != null && isRuntimeClassValue(receiverExpr) && !boundToProgramDeclaration(call) &&
            !KtoxAnalysis.calleeIsGenericExtension(call)
        ) {
            call.putUserData(RUNTIME_CLASS_MEMBER, true)
            return
        }
        if (source !in STDLIB_CALL_NAMES) return
        // A call the frontend bound to a program declaration is that declaration's, whatever
        // stdlib name it carries; the classification by name serves a call it did not bind, or
        // bound to the standard library's own function.
        if (boundToProgramDeclaration(call)) return
        // `componentN()` written OUT — what an author reaches for mid-chain, where destructuring is
        // unavailable — is the same fork [rewriteComponentNDestructuredLambda] decides: a tuple/entry
        // receiver reads POSITIONALLY, and a class the program declares carries the method. Only the
        // positional side is the stdlib's, so a class receiver is stamped a member call here; without
        // it `row.component1()` on a data class was stdlib-eligible and lua's unlowered-member guard
        // failed the build on it, while `row.component3()` compiled — the name registry covers
        // arities 1 and 2 only.
        if (source in KotlinMetadata.TUPLE_COMPONENT_FUNCTIONS &&
            receiverExpr != null &&
            !destructuresPositionally(KtoxAnalysis.typeFqnOf(receiverExpr))
        ) {
            call.putUserData(DECLARED_MEMBER_CALL, true)
            return
        }
        // A receiver that POSITIVELY resolves to a collection is stdlib no matter what user
        // symbols share the name: the veto below keys on the resolved symbol for the receiver
        // FQN, and an unattributable receiver (inferred-type local `val xs = mutableListOf()`,
        // a class property, `this.xs`) fell through to a NAME-GLOBAL user-symbol match — one
        // user class declaring `add` anywhere poisoned every such `xs.add(x)` in the program
        // into a raw method-call emission, a runtime crash on a plain table/Array
        // (pocket2 KTOX-ISSUES #55).
        if (receiverExpr != null && receiverExpr.resolvesToCollectionType()) {
            markStdlibEligible(call, source, receiverExpr)
            return
        }
        val receiverFqn = receiverExpr?.let { resolution.getReceiverFqn(it, owner) }
        // The same escape for the other STDLIB-OWNED receivers. No user type can declare a member
        // on String, so a positively String-typed receiver settles the question by itself —
        // without this, one `val isEmpty` on any class anywhere in the module turned every
        // `s.isEmpty()` in it into a method call lua strings do not have, and the passive
        // display-name split died on the first unit deployed (pocket2 KTOX-ISSUES #200).
        if (receiverFqn?.substringAfterLast('.')?.substringBefore('<')?.trimEnd('?')?.trim()
            in STDLIB_OWNED_RECEIVER_TYPES
        ) {
            markStdlibEligible(call, source, receiverExpr)
            return
        }
        // Last, ask the COMPILER what the receiver is. The two escapes above are syntactic, and a
        // member READ is invisible to both: `resolved.units.isEmpty()` has no local to inspect and
        // no structural tell, so it fell through to the name-global veto below and any same-named
        // member anywhere in the module claimed it (pocket2 KTOX-ISSUES #200). The oracle types it
        // outright, and no user declaration can add a member to a stdlib type.
        if (receiverExpr != null && KtoxAnalysis.isStandardLibraryOwnedReceiver(receiverExpr)) {
            markStdlibEligible(call, source, receiverExpr)
            return
        }
        // A site the frontend bound to the standard library's own function is the lowering's,
        // whatever same-named member or extension the program declares elsewhere; the by-name
        // claim decides for a call it did not bind.
        if (call.getUserData(STANDARD_LIBRARY_CALLEE) != true &&
            claimsQualifiedAccess(resolution.resolveSymbolForReceiver(source, receiverFqn))
        ) {
            return
        }
        markStdlibEligible(call, source, receiverExpr)
    }

    /**
     * Stamps [STDLIB_ELIGIBLE] and, for a String/Char receiver, the OVERLOAD the frontend resolved.
     *
     * The two go together: eligibility is a PERMISSION to apply a name-based lowering, and a name is
     * not enough to render a String member — which parameters the call site filled decides whether
     * `indexOf(x, true)` searches from index 1 or matches case-insensitively, and the emitters cannot
     * see that (KTOX-ISSUES #235). Every eligibility stamp on this path therefore carries the
     * overload with it, so no route into the emitters can arrive without it.
     */
    private fun markStdlibEligible(
        call: KtCallExpression,
        source: String,
        receiverExpr: KtExpression?,
    ) {
        // A runtime class's member (a StringBuilder's) is the plain member, not a name to lower; a stdlib extension on
        // ANY receiver (`sb.apply { }`) is the lowering, as on any receiver.
        if (receiverExpr != null && isRuntimeClassValue(receiverExpr) && !KtoxAnalysis.calleeIsGenericExtension(call)) {
            call.putUserData(RUNTIME_CLASS_MEMBER, true)
            return
        }
        val receiverTypeFqn = receiverExpr?.let { KtoxAnalysis.typeFqnOf(it)?.removeSuffix("?")?.substringBefore('<') }
        if (receiverTypeFqn in KotlinMetadata.MAP_TYPE_FQNS) receiverExpr?.putUserData(MAP_TYPED_VALUE, true)
        if (receiverExpr != null && receiverTypeFqn in KotlinMetadata.SET_TYPE_FQNS) {
            receiverExpr.putUserData(SET_TYPED_VALUE, true)
        }
        call.putUserData(STDLIB_ELIGIBLE, true)
        KtoxStringSurface.classify(call, source, receiverExpr)
        KtoxGrouping.classify(call, source, receiverExpr)
    }

    /**
     * Settles a `kotlin.ranges` COERCION call (`x.coerceAtLeast(1)`, `x.coerceIn(1..9)`): which
     * overload the call site means, and — for the range overload — what its two bounds are. The
     * answer travels as [COERCE_LOWERING]; every backend then renders its math op from ONE decision
     * instead of re-deriving it per call path (#238: three of lua's four paths never did).
     *
     * Two shapes are REFUSED rather than lowered, because both emitted a silently wrong value:
     *  - a NON-NUMERIC `Comparable` receiver (`s.coerceAtLeast("b")` — legal Kotlin) has no math op
     *    at all: lua raised "expected number, got string" and JS answered NaN;
     *  - a range the lowering cannot SEE (`x.coerceIn(r)`) cannot be unpacked into bounds, and the
     *    unlowered emission passed the range itself as the LOW bound.
     */
    private fun classifyCoerceCall(
        call: KtCallExpression,
        source: String,
        receiverExpr: KtExpression?,
        owner: KtClassOrObject?,
    ) {
        val op = KotlinMetadata.COERCE_FUNCTIONS[source] ?: return
        if (call.lambdaArguments.isNotEmpty()) return
        // Every backend reads the bounds POSITIONALLY, and named arguments may be written in either
        // order — `coerceIn(maximumValue = 9, minimumValue = 1)` would clamp to [9, 1] and answer 9
        // for every input, silently.
        if (call.valueArguments.any { it.getArgumentName() != null }) {
            throw KtoxUnsupportedException(
                "`$source` with NAMED bounds " +
                    "(${call.containingKtFile.name} line ${call.kotlinLine()}: `${call.text.take(80)}`) — " +
                    "the math op every target lowers this to takes its bounds by POSITION, and a named " +
                    "call may write them in either order. Pass them positionally.",
            )
        }
        // The receiver decides WHICH overload this is. `coerceAtLeast` and friends are declared on
        // every Comparable, and only the numeric one has a math op.
        val receiverBase =
            receiverExpr?.let { expr ->
                (KtoxAnalysis.typeFqnOf(expr) ?: resolution.getReceiverFqn(expr, owner))
                    ?.trimEnd('?')
                    ?.substringBefore('<')
                    ?.substringAfterLast('.')
                    ?.trim()
            }
        // A type nothing can resolve keeps the numeric lowering — these names exist for numbers, and
        // an unresolvable receiver is where the shape came from in the first place (a `?.` chain).
        if (receiverBase != null && receiverBase !in KotlinMetadata.NUMERIC_TYPE_BASES) {
            throw KtoxUnsupportedException(
                "`$source` on a $receiverBase receiver " +
                    "(${call.containingKtFile.name} line ${call.kotlinLine()}: `${call.text.take(80)}`) is " +
                    "Kotlin's COMPARABLE overload, and no target has a generic comparison clamp — the " +
                    "numeric lowering would answer NaN (JS) or raise (lua). Write the comparison out: " +
                    "`if (a < b) b else a`.",
            )
        }
        // `coerceIn(a..b)` / `coerceIn(a until b)`: ONE argument that is a range. Unpacking it is
        // core's job — it holds the PSI — so every backend sees the same two-bound call.
        if (op == "clamp" && call.valueArguments.size == 1) rewriteCoerceInRangeArgument(call, source, owner)
        val expected = if (op == "clamp") 2 else 1
        if (call.valueArguments.size != expected) return
        call.putUserData(COERCE_LOWERING, op)
    }

    /**
     * Rewrites `x.coerceIn(lo..hi)` into `x.coerceIn(lo, hi)` (`lo until hi` → `lo, hi - 1`) so the
     * range overload IS the two-bound overload by the time any language renders it. The bound nodes
     * are MOVED, not re-parsed, so whatever the pre-pass stamped on them survives.
     */
    private fun rewriteCoerceInRangeArgument(
        call: KtCallExpression,
        source: String,
        owner: KtClassOrObject?,
    ) {
        val list = call.valueArgumentList ?: return
        val argument = list.arguments.singleOrNull() ?: return
        val rangeExpr = argument.getArgumentExpression() ?: return
        // The CALL spelling of the range (`x.coerceIn(0.until(n))`) is the same range; normalize it
        // to the infix form first so one unpacking serves both spellings.
        val range =
            (rangeExpr as? KtDotQualifiedExpression)?.let { normalizeRangeOperatorCall(it, owner) } ?: rangeExpr
        val bounds =
            literalRangeBounds(range)?.takeIf { !it.descending }
                ?: throw KtoxUnsupportedException(
                    "`$source` over a range this lowering cannot read " +
                        "(${call.containingKtFile.name} line ${call.kotlinLine()}: `${call.text.take(80)}`). " +
                        "Only a range WRITTEN at the call site (`1..9`, `0 until n`) can be unpacked into " +
                        "the two bounds every target's clamp takes — a range VALUE was emitted as the LOW " +
                        "bound. Pass the bounds directly: `coerceIn(lo, hi)`.",
                )
        val skeleton =
            factory.createExpression(
                if (bounds.endExclusive) "f(__ktox_lo, __ktox_hi - 1)" else "f(__ktox_lo, __ktox_hi)",
            ) as KtCallExpression
        val skeletonList = skeleton.valueArgumentList ?: return
        val lowSlot = skeletonList.arguments[0].getArgumentExpression() ?: return
        val highArg = skeletonList.arguments[1].getArgumentExpression() ?: return
        val highSlot = if (bounds.endExclusive) (highArg as? KtBinaryExpression)?.left ?: return else highArg
        val lowNode = bounds.start.node
        val highNode = bounds.end.node
        lowNode.treeParent.removeChild(lowNode)
        highNode.treeParent.removeChild(highNode)
        lowSlot.parent.node.replaceChild(lowSlot.node, lowNode)
        highSlot.parent.node.replaceChild(highSlot.node, highNode)
        skeleton.node.removeChild(skeletonList.node)
        call.node.replaceChild(list.node, skeletonList.node)
    }

    /**
     * The two bounds of a range WRITTEN at this site — `a..b`, `a..<b`, `a until b`, `a downTo b` —
     * or null when [e] is not one. Shared by the `coerceIn` unpacking and the loop decomposition, so
     * both read one answer about what a range literal is.
     */
    private fun literalRangeBounds(e: KtExpression?): NumericRangeLoop? {
        val bare = unwrapParentheses(e) as? KtBinaryExpression ?: return null
        val opRef = bare.operationReference.text
        if (bare.left == null || bare.right == null) return null
        return when {
            bare.operationToken == org.jetbrains.kotlin.lexer.KtTokens.RANGE || opRef == KotlinInfix.RANGE_TO ->
                NumericRangeLoop(bare, endExclusive = false, descending = false)
            bare.operationToken == org.jetbrains.kotlin.lexer.KtTokens.RANGE_UNTIL ||
                opRef == KotlinInfix.RANGE_UNTIL || opRef == KotlinInfix.UNTIL ->
                NumericRangeLoop(bare, endExclusive = true, descending = false)
            opRef == KotlinInfix.DOWN_TO ->
                NumericRangeLoop(bare, endExclusive = false, descending = true)
            else -> null
        }
    }

    private fun unwrapParentheses(e: KtExpression?): KtExpression? {
        var cur = e
        while (cur is org.jetbrains.kotlin.psi.KtParenthesizedExpression) cur = cur.expression
        return cur
    }

    /**
     * [e] with the CALL spelling of a range operator normalized to the infix one (see
     * [normalizeRangeOperatorCall]) — the shape the decomposition below reads.
     */
    private fun normalizeRangeSpelling(
        e: KtExpression?,
        owner: KtClassOrObject?,
    ): KtExpression? {
        val bare = unwrapParentheses(e) ?: return null
        return (bare as? KtDotQualifiedExpression)?.let { normalizeRangeOperatorCall(it, owner) } ?: bare
    }

    /**
     * Decomposes a `for` loop over a NUMERIC range into [NUMERIC_RANGE_LOOP] — the one decision every
     * backend's counted loop is rendered from (#238).
     *
     * A `step` the decomposition cannot carry is REFUSED: `for (i in p step 2)` over a progression
     * VALUE emitted `ipairs(p)` in lua, which iterates the range and DROPS the step silently, and an
     * unparseable `for (const i of p step 2)` in JS.
     */
    private fun classifyNumericRangeLoop(
        loop: org.jetbrains.kotlin.psi.KtForExpression,
        owner: KtClassOrObject?,
    ) {
        if (loop.loopParameter?.destructuringDeclaration != null) return
        // The range's CALL spelling first, so `for (i in 0.until(n))` decomposes like the infix form
        // it means — the walker has not reached the range's own subtree yet.
        val range = normalizeRangeSpelling(loop.loopRange, owner) ?: return
        // A CharRange (`'a'..'e'`) is not a counted loop: its bounds are one-character strings in lua and JS, which
        // a numeric `for` cannot count. It stays a loop over the range's elements ([CHAR_ARITHMETIC] "charRange").
        if ((unwrapParentheses(range) as? KtBinaryExpression)?.left?.let { KtoxAnalysis.typeFqnOf(it) }?.trimEnd('?') == "kotlin.Char") return
        val stepped = steppedRange(range, owner)
        if (stepped == null) {
            literalRangeBounds(range)?.let { loop.putUserData(NUMERIC_RANGE_LOOP, it) }
            return
        }
        val (steppedCore, _) = stepped
        val core = normalizeRangeSpelling(steppedCore, owner)
        val bounds =
            literalRangeBounds(core)
                ?: throw KtoxUnsupportedException(
                    "`step` over a range this lowering cannot decompose " +
                        "(${loop.containingKtFile.name} line ${loop.kotlinLine()}: " +
                        "`${range.text.take(80)}`). A counted loop needs the range's own bounds; a " +
                        "progression VALUE has none to read, and the emitted loop dropped the step " +
                        "silently. Write the bounds at the loop: `for (i in 0 until n step 2)`.",
                )
        // `steppedRange` proved [range] is the `step` infix's own binary; the stride is read from
        // its live right side at emission, like the bounds.
        loop.putUserData(NUMERIC_RANGE_LOOP, bounds.withStep(range as KtBinaryExpression))
    }

    /**
     * A `step` infix whose left side is the range and right side the stride, or null when [e] is not
     * the stdlib's `step` (a user `infix fun … step` claims its own name).
     */
    private fun steppedRange(
        e: KtExpression,
        owner: KtClassOrObject?,
    ): Pair<KtExpression, KtExpression>? {
        val bin = e as? KtBinaryExpression ?: return null
        if (bin.operationReference.text != KotlinInfix.STEP) return null
        if (bin.operationReference.operationSignTokenType != null) return null
        val left = bin.left ?: return null
        val right = bin.right ?: return null
        if (claimedByUser(bin, KotlinInfix.STEP, resolution.getReceiverFqn(left, owner))) return null
        return left to right
    }

    /**
     * Whether a USER declaration claims [name] for [receiverFqn] at [site] — the veto that keeps a
     * user's own `infix fun Foo.step(n: Int)` out of the range lowerings.
     *
     * A site the frontend bound to the standard library's own function is never claimed: the
     * lowering IS that function, and whatever the by-name resolver answers for the site — the
     * user's extension on some other receiver it could not tell apart, the compiled `kotlin.ranges`
     * declaration an explicit import reaches — is not the callee. Counting such an answer would
     * silently withdraw both the lowering and the rejection that replaces it, leaving the infix
     * keyword to fall through to raw text.
     */
    private fun claimedByUser(
        site: org.jetbrains.kotlin.psi.KtElement,
        name: String,
        receiverFqn: String?,
    ): Boolean {
        if (site.getUserData(STANDARD_LIBRARY_CALLEE) == true) return false
        val claim = resolution.resolveSymbolForReceiver(name, receiverFqn) ?: return false
        return claimsQualifiedAccess(claim)
    }

    /**
     * Refuses a stepped range used as a VALUE — anything but the range of a `for` loop core has
     * decomposed. Neither dynamic target has a stepped range: lua's infix arm rendered
     * `ktox_rangeUntil(0, n), 2`, a multiple-value expression that keeps the range and DROPS the
     * step, and JS emitted `step` verbatim into a file that will not parse (#238).
     */
    private fun rejectSteppedRangeValue(
        bin: KtBinaryExpression,
        owner: KtClassOrObject?,
    ) {
        if (steppedRange(bin, owner) == null) return
        var candidate: KtExpression = bin
        var parent = bin.parent
        while (parent is org.jetbrains.kotlin.psi.KtParenthesizedExpression) {
            candidate = parent
            parent = parent.parent
        }
        // A loop range hangs off the `for` through a container node, never directly — without this
        // step every legitimate `for (i in a until b step 2)` looked like a stepped range VALUE.
        if (parent is org.jetbrains.kotlin.psi.KtContainerNode) parent = parent.parent
        val loop = parent as? org.jetbrains.kotlin.psi.KtForExpression
        if (loop != null && loop.loopRange === candidate && loop.getUserData(NUMERIC_RANGE_LOOP) != null) return
        // A stepped range as a VALUE: every step-th value of the range it steps, which each target's runtime
        // answers (ktox_rangeStep / ktox::range_step). It used to be refused here.
        bin.putUserData(STEPPED_RANGE_VALUE, true)
    }

    /**
     * Normalizes the CALL spelling of a range operator — `a.until(b)`, `a.downTo(b)`, `a.rangeTo(b)`,
     * `r.step(n)` — into the INFIX spelling both dot forms already mean, returning the replacement.
     *
     * They are the same function, and only the infix form was ever lowered: the call form fell
     * through to a method call on a number, which is a lua SYNTAX error (`until` is a lua keyword, so
     * `0:until(n)` broke the whole emitted file) and `n.downTo is not a function` in JS (#238). A user
     * symbol claiming the name for this receiver keeps its own call.
     */
    private fun normalizeRangeOperatorCall(
        dot: KtDotQualifiedExpression,
        owner: KtClassOrObject?,
    ): KtExpression? {
        val call = dot.selectorExpression as? KtCallExpression ?: return null
        val name = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: return null
        val infix = RANGE_OPERATOR_SPELLINGS[name] ?: return null
        if (call.lambdaArguments.isNotEmpty()) return null
        val valueArgument = call.valueArguments.singleOrNull() ?: return null
        if (valueArgument.getArgumentName() != null) return null
        val argument = valueArgument.getArgumentExpression() ?: return null
        val receiver = dot.receiverExpression
        if (claimedByUser(call, name, resolution.getReceiverFqn(receiver, owner))) return null
        val skeleton = factory.createExpression("__ktox_a $infix __ktox_b") as KtBinaryExpression
        // The skeleton is the same call in its infix spelling: what the frontend bound the call to
        // travels with it, so the stepped-range lowering asks the skeleton what it asked the call.
        call.getUserData(RESOLVED_CALLEE)?.let { skeleton.putUserData(RESOLVED_CALLEE, it) }
        call.getUserData(STANDARD_LIBRARY_CALLEE)?.let { skeleton.putUserData(STANDARD_LIBRARY_CALLEE, it) }
        val leftSlot = skeleton.left ?: return null
        val rightSlot = skeleton.right ?: return null
        val receiverNode = receiver.node
        val argumentNode = argument.node
        receiverNode.treeParent.removeChild(receiverNode)
        argumentNode.treeParent.removeChild(argumentNode)
        skeleton.node.replaceChild(leftSlot.node, receiverNode)
        skeleton.node.replaceChild(rightSlot.node, argumentNode)
        dot.parent.node.replaceChild(dot.node, skeleton.node)
        return skeleton
    }

    /**
     * Stamps a declaration's own native names (trimmed `@NativeName` values, incl. the `get`/`set`
     * accessor targets) so declaration emitters render stamps and never touch the annotation API.
     */
    private fun stampDeclaredNatives(decl: KtNamedDeclaration) {
        decl.nativeName()?.let { decl.putUserData(DECLARED_NATIVE, it) }
        if (decl is KtProperty) {
            decl.nativeName("get")?.let { decl.putUserData(DECLARED_GET_NATIVE, it) }
            decl.nativeName("set")?.let { decl.putUserData(DECLARED_SET_NATIVE, it) }
        }
    }

    /**
     * Records the frontend's emission of every MEMBER function ([DECLARED_MEMBER_EMISSION]) and
     * every class's inherited members ([INHERITED_MEMBER_EMISSIONS]) in [file] — a PRE-pass, like
     * [stampResolvedTargets], because a lowered declaration is no longer a node analysis can be
     * asked about — and refuses, loudly, the shapes no emitted name can carry:
     *  - an `operator` function that would take an overload suffix: its call sites are operator
     *    TOKENS (`a + b`, `x[i]`, `f(x)` through `__call`), which carry no name to route;
     *  - an unannotated `externalSource()` binding that would take a suffix: it emits no
     *    definition, and the engine's member keeps the engine's name;
     *  - two DIFFERENT members of one class emitting one name — members inherited from two
     *    supertypes, each uncontested where it is declared, sharing one slot here.
     */
    private fun stampMemberEmissions(file: KtFile) {
        KtoxTiming.count("lower.stampMemberEmissions") {
            for (function in file.collectDescendantsOfType<KtNamedFunction>()) {
                // A top-level source extension's calls are rewritten to its free name ([EXTENSION_FREE_NAME]); the
                // declaration carries the same name, so an emitter that names declarations itself cannot name another.
                if (function.parent is KtFile && function.receiverTypeReference != null && !function.isExternalBinding()) {
                    resolution.extensionFreeNameOf(function, sourceClassResolver)?.let {
                        function.putUserData(EXTENSION_FREE_NAME, it)
                    }
                }
                if (function.parent !is org.jetbrains.kotlin.psi.KtClassBody) continue
                function.putUserData(OVERRIDES_ANY_MEMBER, KtoxAnalysis.overridesAnyMember(function))
                val emission = respelledMemberEmission(KtoxAnalysis.memberEmission(function) ?: continue, function)
                function.putUserData(DECLARED_MEMBER_EMISSION, emission)
                if (emission.suffix.isEmpty()) continue
                if (function.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OPERATOR_KEYWORD)) {
                    throw KtoxUnsupportedException(
                        "ktox: operator '${function.name}' in '${function.containingClassOrObject?.name}' " +
                            "(${file.name}) is one of several overloads and would emit as '${emission.name}', " +
                            "but its call sites are operator tokens, which carry no name to route. Give the " +
                            "overloads one signature or distinct names (line ${function.kotlinLine()}).",
                    )
                }
                if (function.isExternalBinding()) {
                    throw KtoxUnsupportedException(
                        "ktox: '${function.name}' in '${function.containingClassOrObject?.name}' (${file.name}) " +
                            "binds an engine member and emits no definition, yet it is one of several overloads " +
                            "and would be called as '${emission.name}' — a name the engine does not have. " +
                            "Declare engine overloads on an extern (@NativeName) type, or give them distinct " +
                            "@NativeName values (line ${function.kotlinLine()}).",
                    )
                }
            }
            for (cls in file.collectDescendantsOfType<KtClassOrObject>()) {
                cls.putUserData(INHERITED_MEMBER_EMISSIONS, KtoxAnalysis.inheritedMemberEmissions(cls))
                KtoxAnalysis.memberEmissionCollisionOf(cls)?.let { collision ->
                    throw KtoxUnsupportedException(
                        "ktox: '${cls.name ?: "object"}' (${file.name}) would emit two different members under " +
                            "one name — $collision. Every target has one slot per name, so one of them would " +
                            "silently answer both. Override the pair explicitly under distinct names " +
                            "(line ${cls.kotlinLine()}).",
                    )
                }
            }
        }
    }

    /**
     * Whether the frontend bound [call] to a declaration the program emits or binds — see
     * [ResolvedCallee.isProgramDeclaration]. The guard every by-name pass stands behind: such a
     * call is named and routed by its descriptor, and the pass serves only a call the frontend
     * did not bind, or bound to the runtime's own.
     */
    private fun boundToProgramDeclaration(call: KtCallExpression): Boolean =
        call.getUserData(RESOLVED_CALLEE)?.isProgramDeclaration == true

    /**
     * Stamps an extension declaration (function OR property) with the prefix its FREE face is named
     * with, so declaration emitters render the stamp instead of resolving. Delegates to the shared
     * [extensionFreeReceiverPrefix] classifier: `@NativeName` renames (classpath and source),
     * TYPE-PARAMETER receivers through their extends-bound, VALUE-CLASS receivers, and plain SOURCE
     * classes (#247).
     */
    private fun stampExtensionReceiver(decl: org.jetbrains.kotlin.psi.KtCallableDeclaration) {
        // A former enum member was named when it left the enum ([lowerEnumMemberFunctions]), from the member's own
        // emission; the extension rule here would name it differently from the calls that reach it.
        if (decl.getUserData(ENUM_MEMBER_OWNER) != null) return
        // The OVERLOAD suffix first: it is keyed on the RECEIVER TYPE, so it answers even for a
        // primitive receiver, whose free-face prefix is each language's own and resolves to nothing
        // here. Without it, overloads on `String` would still collide under one name.
        if (decl is KtNamedFunction) {
            val suffix = resolution.extensionOverloadSuffix(decl)
            if (suffix.isNotEmpty()) decl.putUserData(DECLARED_EXTENSION_OVERLOAD_SUFFIX, suffix)
        }
        val prefix = decl.extensionFreeReceiverPrefix(sourceClassResolver) ?: return
        decl.putUserData(DECLARED_RECEIVER_PREFIX, prefix)
        // …then the whole emitted name, for the receivers whose prefix IS core's to decide. Built
        // from the same rule the call sites ask, so the two cannot name different functions.
        if (decl is KtNamedFunction) {
            decl.putUserData(
                DECLARED_EXTENSION_FREE_NAME,
                // `declaredNativeName` first, exactly as the emitters composed this name before:
                // an @NativeName on an extension renames it, and the overload suffix rides on the
                // renamed name rather than replacing it.
                prefix + "_" + (decl.declaredNativeName() ?: decl.name) + resolution.extensionOverloadSuffix(decl),
            )
        }
    }

    /**
     * Resolves the `@NativeName` of a TOKEN-operator's synthesized method (`a += b` → `plusAssign` on
     * `a`'s type; `x in xs` → `contains` on `xs`'s type) and stamps the binary — the token form has no
     * tree identifier to rename. Only stamped when a rename EXISTS; the source method name is the
     * language default otherwise.
     */
    private fun classifyOperatorOverload(
        bin: KtBinaryExpression,
        owner: KtClassOrObject?,
    ) {
        val opRef = bin.operationReference
        if (opRef.operationSignTokenType == null) return // named infix — handled by rewriteInfixCallee
        val text = opRef.text
        val (methodName, receiverExpr) =
            when {
                text in KotlinMetadata.COMPOUND_ASSIGN_MAP ->
                    KotlinMetadata.COMPOUND_ASSIGN_MAP.getValue(text) to bin.left
                text == "in" || text == "!in" ->
                    KotlinInfix.CONTAINS to bin.right
                text == ".." || text == "..<" ->
                    KotlinMetadata.BINARY_OPERATOR_MAP.getValue(text) to bin.left
                else -> return
            }
        if (receiverExpr == null) return
        val final =
            resolution.resolveCallNativeName(methodName, receiverExpr, null, owner) ?: return
        if (final == methodName || !isCleanIdentifier(final)) return
        bin.putUserData(OPERATOR_NATIVE, final)
    }

    /**
     * Rewrites a NAMED-INFIX call's operation reference (`hero heals target` where `heals` carries a
     * `@NativeName`) to the final native name, stamping the source name for inference — the infix form
     * has the same one-name contract as `hero.heals(target)`. Operator-TOKEN forms (`a + b` lowering
     * to an `operator fun plus` overload) have NO identifier in the tree and stay on the emission hooks.
     */
    private fun rewriteInfixCallee(
        e: KtBinaryExpression,
        owner: KtClassOrObject?,
    ) {
        val opRef = e.operationReference
        if (opRef.operationSignTokenType != null) return // real operator token, not a named infix
        val source = opRef.getReferencedName()
        val callee = e.getUserData(RESOLVED_CALLEE)
        // A bound PROGRAM callee is named by its descriptor: a member's emission, an extension's
        // own `@NativeName` (its free face is [rewriteAmbiguousInfixCall]'s). The by-name
        // resolution serves a call the frontend did not bind, or bound to the runtime's own
        // (`a shl b`, whose operator the emitters render).
        val final =
            when {
                callee?.isBoundMember == true -> callee.memberEmission?.name
                callee?.isProgramDeclaration == true -> callee.nativeName
                else -> resolution.resolveCallNativeName(source, e.left, null, owner)
            } ?: return
        if (final == source) return
        if (final.any { it == '.' || it == '(' || it == ')' }) return
        if (!isCleanIdentifier(final)) return
        e.putUserData(SOURCE_CALLEE_NAME, source)
        opRef.getReferencedNameElement().replace(factory.createIdentifier(final))
    }

    /**
     * The named-infix twin of [rewriteAmbiguousExtensionCall]: `a says b` selects among overloads
     * and same-named receivers exactly as `a.says(b)` does. The frontend already bound the winner
     * ([RESOLVED_CALLEE]); this puts the emitted declaration's identity on the tree — the free
     * name on the operation reference, or the overload suffix and receiver base as stamps.
     * Without it the infix spelling of an overloaded extension emitted the bare source name, a
     * nil global.
     */
    private fun rewriteAmbiguousInfixCall(
        e: KtBinaryExpression,
        owner: KtClassOrObject?,
    ) {
        val opRef = e.operationReference
        if (opRef.operationSignTokenType != null) return
        val callee = e.getUserData(RESOLVED_CALLEE) ?: return
        if (!callee.isExtension) return
        val source = e.getUserData(SOURCE_CALLEE_NAME) ?: opRef.getReferencedName()
        // The frontend's own declaration, when it is a top-level SOURCE extension; a classpath
        // extension's free face is its descriptor's ([ExtensionEmission]), stamped for the
        // emitters to compose — the receiver base they prefix and the overload suffix they append.
        // The by-type arbitration over the declarations of the name answered for a bound classpath
        // callee before, and only where the SOURCE set held two of the name: `v chooses "Okay"`
        // on a jar overload set reached `PlayerVoice_chooses(v, ...)`, the unsuffixed name nobody
        // emits. An unbound infix (no callee) has nothing to arbitrate here.
        val target = callee.declaration?.takeIf { it.receiverTypeReference != null && it.parent is KtFile }
        // A binding emits no free function — see [rewriteAmbiguousExtensionCall].
        if (target?.isExternalBinding() == true) return
        if (target == null) {
            val emission = callee.extensionEmission ?: return
            if (emission.suffix.isNotEmpty()) e.putUserData(CALL_EXTENSION_OVERLOAD_SUFFIX, emission.suffix)
            e.putUserData(CALL_EXTENSION_RECEIVER_BASE, emission.receiverBase)
            return
        }
        val suffix = resolution.extensionOverloadSuffix(target)
        if (suffix.isNotEmpty()) e.putUserData(CALL_EXTENSION_OVERLOAD_SUFFIX, suffix)
        target.extensionReceiverBaseName()?.let { e.putUserData(CALL_EXTENSION_RECEIVER_BASE, it) }
        val free = resolution.extensionFreeNameOf(target, sourceClassResolver) ?: return
        if (!isCleanIdentifier(free)) return
        e.putUserData(SOURCE_CALLEE_NAME, source)
        opRef.getReferencedNameElement().replace(factory.createIdentifier(free))
        e.putUserData(FREE_FUNCTION_CALL, true)
    }

    /**
     * Classifies a stdlib-NAMED bare call (`listOf(…)`, `max(a, b)`, `println(…)`) that resolution
     * could not attribute to any user or native symbol. Unlike qualified access, a bare call CAN
     * target a top-level user function — a resolvable source symbol claims the name, as does a
     * local variable holding a function value. Both disqualify the stdlib lowering.
     *
     * A claim only counts when it is REACHABLE from this bare call site: top-level declarations
     * always, class members only from inside that class (or a subclass). A `val max: Int` member
     * of an unrelated config class used to disqualify every bare `max(a, b)` in the program —
     * the emitted bare `max(` was a nil global (pocket2 KTOX-ISSUES #55, math-name edition).
     */
    private fun classifyStdlibBareCall(
        call: KtCallExpression,
        source: String,
        owner: KtClassOrObject?,
    ) {
        if (source !in STDLIB_BARE_NAMES) return
        // A call the frontend bound to a program declaration — a top-level `max`, a local's
        // `invoke` reached through a value named `run` — is that declaration's; the
        // classification by name serves a call it did not bind, or bound to the standard
        // library's own function.
        if (boundToProgramDeclaration(call)) return
        // A site the frontend bound to the standard library's own function is not claimed by
        // whatever the by-name resolver turns up for the name — the compiled `kotlin.math`
        // declaration an explicit import reaches, a member of the name the class declares: the
        // stdlib lowering IS that function.
        val stdlibOwnDeclaration = call.getUserData(STANDARD_LIBRARY_CALLEE) == true
        val claim = if (stdlibOwnDeclaration) null else resolution.resolveSymbolForReceiver(source, null)
        if (claim != null && claimReachableFromBareCall(claim, owner) && claimIsInvokable(claim)) return
        val calleeRef = call.calleeExpression as? KtNameReferenceExpression
        if (calleeRef != null && localShadowsCall(calleeRef, source)) return
        call.putUserData(STDLIB_ELIGIBLE, true)
    }

    /**
     * Whether a claiming DECLARATION can be the target of a CALL. Kotlin resolves a call past a
     * non-invokable property straight to the imported/stdlib function, the same way it resolves
     * past a non-invokable local — `private var round: Int` in the enclosing class does not claim
     * `round(x)` when `kotlin.math.round` is imported. Before this rule the veto fired anyway and
     * the call emitted a BARE `round(` (neither `this.round` nor `Math.round`): a ReferenceError
     * armed behind whatever flag guards the code path (pocket2 KTOX-ISSUES #227).
     *
     * A property with a functional type (`val f: () -> Unit`) IS invokable and keeps the veto, as
     * does one whose declared type cannot be read (conservative, matching [localShadowsCall]).
     */
    private fun claimIsInvokable(claim: KtNamedDeclaration): Boolean {
        if (claim !is KtProperty) return true
        val declaredType = claim.typeReference?.text ?: return true
        return declaredType.contains("->")
    }

    /**
     * Whether a local named [source] shadows a CALL of that name. Kotlin resolves a call past a
     * NON-INVOKABLE local straight to the imported/stdlib function (`val min = box.lo;
     * min(a, b)` binds the import) — only a function-typed local claims the call. A local whose
     * type cannot be determined keeps the veto (conservative).
     */
    private fun localShadowsCall(
        calleeRef: KtNameReferenceExpression,
        source: String,
    ): Boolean {
        if (!calleeRef.isLocalVariableName(source)) return false
        val localType = calleeRef.resolveLocalVariableType(source)
        return localType == null || localType.contains("->")
    }

    /**
     * Rewrites a BARE (implicit-this) reference to an owner-chain property that has a CUSTOM
     * GETTER into the explicit `this.<name>` form, so the existing qualified-read accessor
     * machinery converts it to a getter CALL. Without this, a bare read in RECEIVER position
     * (`shop.sendUpdate()` where `val shop get() = board.shop`) emitted a plain nil field
     * read (`self.shop:sendUpdate()`) while standalone reads converted — incoherent within
     * one file (pocket2 KTOX-ISSUES #48, lua face).
     */
    /** Whether [ref] sits inside a TYPE REFERENCE (`fun BaseNPC.f()`, `val x: Foo`, `is Bar`)
     * rather than in expression position. */
    private fun isInTypePosition(ref: KtNameReferenceExpression): Boolean {
        var cur: PsiElement? = ref.parent
        while (cur != null && cur !is org.jetbrains.kotlin.psi.KtFile) {
            if (cur is org.jetbrains.kotlin.psi.KtTypeReference) return true
            if (cur is org.jetbrains.kotlin.psi.KtDeclaration || cur is KtBlockExpression) return false
            cur = cur.parent
        }
        return false
    }

    /**
     * `Enum.entries` — the modern spelling of `Enum.values()` — read through the SAME values table
     * every target already emits on the enum.
     *
     * `entries` resolves to a SYNTHETIC member: there is no declaration anywhere for the name
     * machinery to find, so both faces leaked out verbatim — a bare `entries` in an enum's own
     * scope emitted a nil GLOBAL, and `Foo.entries` matched the MAP-property route and swept the
     * enum's own table (its entries plus every sidecar and the values function), each silent until
     * the enclosing function first ran (#209). This is the property sibling of #131's bare
     * `values()`/`valueOf()` rule, and it rewrites rather than stamps so the result re-enters the
     * dispatch as the ordinary `Enum.values()` call every language already lowers.
     *
     * `Map.entries` is a real property on a real receiver and is untouched: only a receiver that
     * NAMES a source enum matches here.
     */
    private fun rewriteQualifiedEnumEntries(qualified: KtQualifiedExpression): PsiElement? {
        val selector = qualified.selectorExpression as? KtNameReferenceExpression ?: return null
        if (selector.getReferencedName() != ENUM_ENTRIES) return null
        val receiver = qualified.receiverExpression
        val name =
            when (receiver) {
                // A package-qualified `com.example.Foo.entries` names the enum in its own selector;
                // the rewrite uses the resolved SIMPLE name either way, matching the flat class
                // globals every target emits (#12).
                is KtNameReferenceExpression -> receiver.getReferencedName()
                is KtDotQualifiedExpression ->
                    (receiver.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()
                else -> null
            } ?: return null
        if (receiver.isLocalVariableName(name)) return null
        val enumName = sourceEnumNamed(name) ?: return null
        return qualified.replace(factory.createExpression("$enumName.values()")).also { it.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, enumListType(enumName)) }
    }

    /**
     * The type the entries rewrite answers, on the `Enum.values()` it writes: a List of the enum. The frontend never
     * saw the call, and a target that asks the type of an indexed receiver (lua's 1-based read of
     * `Suit.entries[n - 1]`) or names a local's type (C++) has nothing else to go on.
     */
    private fun enumListType(enumName: String): String = "kotlin.collections.List<$enumName>"

    /** The bare face of [rewriteQualifiedEnumEntries]: `entries` under Kotlin's implicit enum scope. */
    private fun rewriteBareEnumEntries(
        ref: KtNameReferenceExpression,
        owner: KtClassOrObject?,
    ): PsiElement? {
        if (ref.getReferencedName() != ENUM_ENTRIES) return null
        val parent = ref.parent
        if (parent is KtQualifiedExpression && parent.selectorExpression === ref) return null
        if (parent is KtCallExpression && parent.calleeExpression === ref) return null
        if (parent is org.jetbrains.kotlin.psi.KtValueArgumentName) return null
        if (parent is org.jetbrains.kotlin.psi.KtImportDirective) return null
        if (isInTypePosition(ref)) return null
        if (ref.isLocalVariableName(ENUM_ENTRIES)) return null
        // The enclosing enum, companion included — `owner` is already the OUTER class inside a
        // companion body, and a nested class sees its outers' scope.
        var scope: KtClassOrObject? = owner
        while (scope != null) {
            val enumName = (scope as? KtClass)?.takeIf { it.isEnum() && !it.shadowsEnumEntries() }?.name
            if (enumName != null) {
                return ref.replace(factory.createExpression("$enumName.values()")).also { it.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, enumListType(enumName)) }
            }
            scope = scope.containingClassOrObject
        }
        return null
    }

    /** The source enum declared under [name], unless it declares its own `entries` member. */
    private fun sourceEnumNamed(name: String): String? =
        resolution
            .resolveSymbols(name)
            .filterIsInstance<KtClass>()
            .firstOrNull { it.isEnum() && !it.shadowsEnumEntries() }
            ?.name

    /**
     * Whether [this] enum (or its companion) declares a member literally named `entries`, which
     * shadows the synthetic one and owns every reference to the name.
     */
    private fun KtClass.shadowsEnumEntries(): Boolean =
        (declarations + companionObjects.flatMap { it.declarations })
            .any { it is KtNamedDeclaration && it !is KtClassOrObject && it.name == ENUM_ENTRIES }

    /**
     * Rewrites Kotlin's `field` keyword — a read or write of the enclosing accessor's backing field —
     * into `this.<storage>`, stamped [BACKING_FIELD_REF].
     *
     * The three backends each answered this for themselves with a `Regex("\\bfield\\b")`, two over the
     * ALREADY-EMITTED accessor body and one over the accessor's Kotlin SOURCE, and the JS backend not at
     * all. `field` is a soft keyword, so a text pass cannot tell it from the three other things that
     * spell it — and rewrote all of them: a `"field"` string LITERAL became a silent backing read
     * (`local prefix = "self.label"`, wrong value, loads fine), a lambda PARAMETER became
     * `function(self.count)` and a METHOD named `field` became `self:self.strength(3)`, neither of which
     * even parses (pocket2 KTOX-ISSUES #244, #251).
     *
     * [isBackingFieldKeyword] is the shared predicate that answers all four at once, asked of the TREE:
     * a literal is not a name reference, a parameter is a declaration and not a reference, a callee and
     * a qualified selector are excluded by position, and a binding declared inside the accessor shadows
     * the keyword.
     */
    private fun rewriteBackingFieldReference(ref: KtNameReferenceExpression): PsiElement? {
        if (!ref.isBackingFieldKeyword()) return null
        val accessor = ref.enclosingPropertyAccessor() ?: return null
        val property = accessor.property
        val propName = property.name ?: return null
        noBackingFieldReason(property)?.let { reason ->
            throw KtoxUnsupportedException(
                "`field` in the accessor of '$propName' " +
                    "(${ref.containingKtFile.name} line ${ref.kotlinLine()}) — $reason, so `field` names " +
                    "storage that does not exist. Declare a private backing property and read that instead.",
            )
        }
        val storage = property.declaredNativeName() ?: propName
        val replacement = ref.replace(factory.createExpression("this.$storage")) as KtDotQualifiedExpression
        replacement.putUserData(BACKING_FIELD_REF, storage)
        accessor.putUserData(ACCESSOR_USES_BACKING_FIELD, true)
        return replacement
    }

    /**
     * Why [property] can hold no backing field — the shapes for which Kotlin itself rejects `field` —
     * or null when it can. Emitting a reference to storage that does not exist reads nil forever, which
     * is what the textual passes did for an extension property's accessor.
     */
    private fun noBackingFieldReason(property: KtProperty): String? =
        when {
            property.receiverTypeReference != null -> "an extension property has no storage of its own"
            property.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.ABSTRACT_KEYWORD) ->
                "an abstract property has no storage"
            property.delegate != null -> "a delegated property's storage belongs to the delegate"
            (property.containingClassOrObject as? KtClass)?.isInterface() == true ->
                "an interface property has no storage"
            else -> null
        }

    private fun rewriteBareAccessorRead(
        ref: KtNameReferenceExpression,
        owner: KtClassOrObject?,
    ): PsiElement? {
        val parent = ref.parent
        // Only a truly BARE reference: not a qualified selector, not a callee, not a named
        // argument, not a declaration name. (A qualified RECEIVER position is fine.)
        if (parent is KtQualifiedExpression && parent.selectorExpression === ref) return null
        if (parent is KtCallExpression && parent.calleeExpression === ref) return null
        if (parent is org.jetbrains.kotlin.psi.KtValueArgumentName) return null
        if (parent is org.jetbrains.kotlin.psi.KtImportDirective) return null
        // The leaf of a `::name` reference is not a read of the name: what the reference names,
        // and through which receiver, is the reference's own question ([bindBareExtensionReferences],
        // [rewriteCallableReference]) — a `this.` spliced in here leaves the reference without a leaf.
        if (parent is org.jetbrains.kotlin.psi.KtCallableReferenceExpression) return null
        // A TYPE POSITION is not a read at all. The name-based rules below cannot tell the
        // difference — a CLASSPATH type is not a source KtClassOrObject, so the class guard
        // misses it — and an extension's OWN receiver type reference sits inside that
        // extension's body by PSI ancestry: `fun BaseNPC.addModifierSelf(…)` had its receiver
        // rewritten to `this.BaseNPC`, which silently unrouted every call site of it.
        if (isInTypePosition(ref)) return null
        // An ASSIGNMENT TARGET is a write, owned by the setter path
        // ([qualifyBareMemberWrite] inside rewriteSetterAssignment).
        if (parent is KtBinaryExpression && parent.left === ref &&
            (
                parent.operationToken == org.jetbrains.kotlin.lexer.KtTokens.EQ ||
                    COMPOUND_OPS.containsKey(parent.operationToken)
            )
        ) {
            return null
        }
        val name = ref.getReferencedName()
        if (ref.isLocalVariableName(name)) return null
        // A bare CLASS/OBJECT/ENUM reference (`Type.values()`'s receiver, an object call
        // target) is never a member read — qualifying it fabricates `this.Type` (#134: the
        // classpath-getter matcher saw Panel's GetType behind the shared Type enum's name
        // inside a panel-derived class).
        if (resolution.resolveSymbols(name).any { it is KtClassOrObject }) return null
        // A bare read the frontend bound to the innermost RECEIVER DECLARATION's `this` (an extension's receiver, or a
        // receiver lambda's) reads that receiver's member, whatever type declares it: `size` inside
        // `fun <T> List<T>.lastItem()`, `length` inside `with(s) { … }`. The by-name rules below look for a member of a
        // source class or a compiled getter or field, which a builtin's `size` is not, so it emitted as a global.
        if (KtoxAnalysis.bareReadBindsReceiverDeclaration(ref) == true) return spellBareOnThis(ref, name)
        // A bare READ of the SCOPE receiver's member (`health` inside `x.apply { … }`)
        // reads the receiver's property under Kotlin's innermost-receiver rule, never a
        // global — qualify to `this.name` and let the qualified read machinery convert
        // accessors (#104's read half).
        resolution.scopeFunctionReceiverFqnAt(ref, owner)?.let { receiverFqn ->
            if (resolution.receiverTypeDeclaresProperty(receiverFqn, name)) {
                return spellBareOnThis(ref, name)
            }
        }
        // Kotlin's implicit `this` inside an EXTENSION body reaching a property of the extension
        // RECEIVER — its own member, or another extension on it. The CALL half of this binding has
        // been qualified since #166; the READ half emitted a receiverless GLOBAL, `nil` in every VM
        // and indistinguishable from a legitimate global (#153). Owner-independent on purpose: a
        // TOP-LEVEL extension property has no enclosing class, which is why the owner-scoped rules
        // below never saw the case at all.
        extensionReceiverFqnAt(ref)?.let { extFqn ->
            if (resolution.bareReadBindsExtensionReceiver(extFqn, name)) {
                return spellBareOnThis(ref, name)
            }
        }
        if (owner == null) return null
        // The owner chain (across files) must declare the name as a custom-GETTER property.
        var cls: KtClassOrObject? = owner
        val seen = mutableSetOf<String>()
        var found = false
        while (cls != null && !found) {
            found = cls.declarations
                .filterIsInstance<KtProperty>()
                .any { it.name == name && it.getter != null && it.receiverTypeReference == null }
            cls = cls.superTypeListEntries
                .mapNotNull { it.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim() }
                .firstNotNullOfOrNull { superName ->
                    if (!seen.add(superName)) return@firstNotNullOfOrNull null
                    resolution
                        .resolveSymbols(superName)
                        .filterIsInstance<org.jetbrains.kotlin.psi.KtClass>()
                        .firstOrNull()
                }
        }
        if (found) return spellBareOnThis(ref, name)
        // The source walk above sees only SOURCE supertypes; a GETTER accessor INHERITED from a
        // COMPILED supertype (e.g. dota-lua-types' `Buff.name` → `@NativeName("GetName")`) is
        // invisible to it, so a bare read leaked out as a nil Lua GLOBAL — the reason call sites
        // needed an explicit `this.` (`this.name` → `self:GetName()`). classpathInheritedGetter
        // qualifies exactly that case; it deliberately does NOT match source members or plain
        // fields (those keep flowing through the ordinary lowering — qualifying `currentId` here
        // would collide with the `return currentId++` increment path).
        owner.fqName?.asString()?.let { ownerFqn ->
            if (resolution.classpathInheritedGetter(ownerFqn, name)) {
                return spellBareOnThis(ref, name)
            }
        }
        // Kotlin's implicit `this` reaching an EXTENSION PROPERTY declared on the owner's own type
        // or a supertype (ktox-dota-lib's `val ModifierLua.serverParent`, read bare inside a
        // `ModifierLua` subclass). Qualifying hands it to the same machinery the explicit-receiver
        // read uses, which emits the free getter; the bare form emitted a nil GLOBAL — silently,
        // and for ten pocket2 sites at once (#185).
        if (resolution.bareBindsOwnerExtension(owner, name, isCall = false, argCount = 0)) {
            return spellBareOnThis(ref, name)
        }
        // A CLASSPATH program property the frontend bound the bare name to, read through the
        // accessor its descriptor declares — a getter-backed member inherited from a compiled base
        // — is spelled on the innermost `this` so the qualified read takes the accessor; the walks
        // above see source supertypes and `@NativeName` accessors only, and leave it a nil global.
        if (KtoxAnalysis.boundPropertyOf(ref)?.getter != null && KtoxAnalysis.bareReadBindsInnermostThis(ref) == true) {
            return spellBareOnThis(ref, name)
        }
        enforceBareExtensionRead(ref, name, owner)
        return null
    }

    /**
     * Spells a bare member read or write [ref] as `this.name`, carrying the frontend's binding of
     * the ORIGINAL reference onto the selector the replacement holds ([RESOLVED_PROPERTY]): the
     * new node is synthesized, outside the analyzed tree, and the qualified-access resolution
     * reads the stamp where the binding is gone.
     *
     * The `this` carries the receiver's type the same way ([KtoxAnalysis.SYNTHESIZED_TYPE]). A read
     * that routes by its receiver's type has nothing else to go on: `ordinal` inside
     * `fun Mode.k() = ordinal + 1` reads a table keyed by the entry, and without the type JS read it
     * as a field of the entry value, undefined, and answered NaN.
     */
    private fun spellBareOnThis(
        ref: KtNameReferenceExpression,
        name: String,
    ): PsiElement {
        val bound = KtoxAnalysis.boundPropertyOf(ref)
        val receiverType = KtoxAnalysis.implicitReceiverTypeFqnOf(ref)
        val replaced = ref.replace(factory.createExpression("this.$name"))
        (replaced as? KtQualifiedExpression)?.let { qualified ->
            if (bound != null) qualified.selectorExpression?.putUserData(RESOLVED_PROPERTY, bound)
            receiverType?.let { qualified.receiverExpression.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
        }
        return replaced
    }

    /**
     * The PROPERTY sibling of [enforceBareExternCall], and the reason #185 could ship silently: a
     * BARE identifier inside a class whose ONLY visible declaration anywhere is an EXTENSION
     * PROPERTY, but whose receiver the rule above could not bind to the owner's type. Every emitter
     * renders that as a naked GLOBAL — `nil` in every VM, and indistinguishable from a legitimate
     * global, so `val parent = serverParent ?: return` silently turned ten modifier bodies into
     * dead code. The compiled Kotlin proves the reference resolves to something; if nothing but an
     * extension carries the name, a miss here is a ktox resolution hole, not a global read.
     */
    private fun enforceBareExtensionRead(
        ref: KtNameReferenceExpression,
        name: String,
        owner: KtClassOrObject,
    ) {
        // Anything else that can legitimately claim the bare name keeps it: a non-extension source
        // callable (top-level or member, anywhere) or a member of the owner's own type chain.
        if (resolution.sourceDeclaresNonExtensionCallable(name)) return
        owner.fqName?.asString()?.let { if (resolution.receiverTypeDeclaresProperty(it, name)) return }
        if (!resolution.visibleExtensionPropertyNamed(name)) return
        throw KtoxUnsupportedException(
            "Bare read of '$name' inside '${owner.name}' (${ref.containingKtFile.name} line ${ref.kotlinLine()}) " +
                "— the only declaration of that name visible here is an EXTENSION PROPERTY, and its " +
                "receiver could not be bound to the enclosing type. A ktox resolution hole; emitting " +
                "the bare name would be a nil global at runtime.",
        )
    }

    /** Whether a claiming declaration is in scope for a BARE (receiver-less) reference at a call
     * site owned by [owner]: top-level declarations always; a class member only inside its own
     * class or a subclass (by supertype-chain name walk). */
    private fun claimReachableFromBareCall(
        claim: KtNamedDeclaration,
        owner: KtClassOrObject?,
    ): Boolean {
        val container = claim.containingClassOrObject ?: return true
        var current: KtClassOrObject? = owner ?: return false
        val seen = mutableSetOf<String>()
        while (current != null) {
            if (current.name == container.name) return true
            current =
                current.superTypeListEntries
                    .mapNotNull { it.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim() }
                    .firstNotNullOfOrNull { name ->
                        if (!seen.add(name)) return@firstNotNullOfOrNull null
                        resolution
                            .resolveSymbols(name)
                            .filterIsInstance<org.jetbrains.kotlin.psi.KtClass>()
                            .firstOrNull()
                    }
        }
        return false
    }

    /**
     * Classifies a bare call whose callee is a LOCAL VARIABLE (`val p = Panel(); p("x")`) — an invoke
     * of the value it holds, not a declared function. A resolvable source function claims the name.
     */
    private fun classifyLocalInvoke(
        call: KtCallExpression,
        source: String,
    ) {
        val calleeRef = call.calleeExpression as? KtNameReferenceExpression ?: return
        // A call through a local the frontend bound to a program declaration's `invoke` is
        // stamped from the binding itself ([rewriteBareCallee]); the by-name test serves a call
        // it did not bind, or bound to a function type's own `invoke`.
        if (boundToProgramDeclaration(call)) return
        if (resolution.resolveSymbolForReceiver(source, null) != null) return
        // Only an INVOKABLE local is a local invoke — a non-function-typed local doesn't
        // claim a call (Kotlin resolves past it to the imported/stdlib function).
        if (!localShadowsCall(calleeRef, source)) return
        call.putUserData(LOCAL_INVOKE, true)
    }

    /**
     * Whether [symbol] can be the target of a QUALIFIED `receiver.name` access. Kotlin only resolves
     * a qualified access to a MEMBER or an EXTENSION — a top-level non-extension declaration merely
     * sharing the name never claims it (it would shadow-suppress a legitimate stdlib lowering).
     */
    private fun claimsQualifiedAccess(symbol: KtNamedDeclaration?): Boolean =
        when (symbol) {
            null -> false
            is KtNamedFunction -> symbol.receiverTypeReference != null || symbol.containingClassOrObject != null
            // An ENUM ENTRY is a value of its own enum and lives nowhere else: `Kind.ANY` can be
            // read, never `x.any(...)`. It reached the `else` below and claimed every same-named
            // call in the module, so an entry the move dump calls `any` disabled the stdlib
            // `any {}` LOWERING everywhere (pocket2 KTOX-ISSUES #200).
            is org.jetbrains.kotlin.psi.KtEnumEntry -> false
            is KtProperty -> symbol.receiverTypeReference != null || symbol.containingClassOrObject != null
            // A `val`/`var` constructor parameter IS a member property; a plain parameter is only a
            // constructor-scope name (e.g. `class E(message: String) : RuntimeException(message)` — the
            // qualified `e.message` still reads the INHERITED member, not the parameter).
            is KtParameter -> symbol.hasValOrVar()
            else -> true
        }

    private fun isCleanIdentifier(name: String): Boolean =
        name.isNotEmpty() &&
            name.first().let { it.isLetter() || it == '_' } &&
            name.all { it.isLetterOrDigit() || it == '_' }

    /**
     * Rewrites a plain-dot property READ whose accessor is a function call (`recv.health` →
     * `recv.GetHealth()` in the KOTLIN tree; each language then renders its own call syntax). The
     * property's resolved TYPE is stamped as [RETURN_TYPE_FQN] on the qualified node BEFORE the rewrite,
     * so type inference never needs the (destroyed) source property name.
     *
     * Safe-call reads (`a?.prop` → `a?.GetProp()`) are rewritten too — for instance receivers lua's
     * safe-call emission uses the same precise `receiver and receiver:GetX()` guard the property hook
     * used. Deliberately SKIPPED (kept on the emission hooks): assignment/compound-assign LHS and
     * `++`/`--` operands (write paths), `super` receivers, enum-constant accesses, value-class /
     * bare-global-enum `.value` identities, and hostile (dotted/call-form) accessor names.
     */
    private fun rewriteReadAccessor(
        e: KtQualifiedExpression,
        owner: KtClassOrObject?,
    ): PsiElement? {
        if (e.getUserData(BACKING_FIELD_REF) != null) return null
        val selector = e.selectorExpression as? KtNameReferenceExpression ?: return null
        val propName = selector.getReferencedName()
        val receiverExpr = e.receiverExpression
        if (receiverExpr is KtSuperExpression) return null
        // Identity / constant accesses: CLASSIFY here (once) — emission reads the tag and formats.
        // Ordered FIRST: an enum-entry read must never be treated as a field rename below.
        val receiverFqn = resolution.getReceiverFqn(receiverExpr, owner)
        if (receiverFqn != null) {
            // An entry-level @ReplaceReferencesWithLiteral wins over the native-name global:
            // the enum declared that no VM global exists for its entries.
            enumEntryReplacementLiteral(receiverFqn, propName)?.let { literal ->
                e.putUserData(ENUM_VALUE, literal)
                return null
            }
            // Only the HOST's enum spells its entries its own way. A program's enum reached through a JAR renames
            // the entry's VALUE, not the member anything reads it by - the emitted table's members are the Kotlin
            // entry names - and reading the rename here made the same Kotlin emit `Type.reserveUnit` from a jar
            // where it emits `Type.RESERVE_UNIT` from source, against a table that only ever had the latter.
            if (isHostDeclaredEnum(receiverFqn)) {
                resolveEnumEntryNativeName(receiverFqn, propName)?.let { entryNative ->
                    e.putUserData(ENUM_ENTRY, resolveEnumClassNativeName(receiverFqn) to entryNative)
                    return null
                }
            }
            if (resolution.resolveValueClassUnderlyingProperty(receiverFqn) == propName) {
                // A SAFE read of the underlying property drops the SELECTOR entirely in the
                // tree: `x?.value` IS `x` for an erased value class (nil propagates
                // unchanged), and rewriting here makes every emitter path — including the
                // temp-chain renderers that would index the raw primitive — correct by
                // construction (#146). Plain-dot reads keep the IDENTITY tag for the hooks.
                if (e is org.jetbrains.kotlin.psi.KtSafeQualifiedExpression) {
                    val receiverNode = e.receiverExpression.node
                    e.node.removeChild(receiverNode)
                    e.parent.node.replaceChild(e.node, receiverNode)
                    return receiverNode.psi
                }
                e.putUserData(IDENTITY, true)
                return null
            }
            if (propName == "value" && isBareGlobalEnum(receiverFqn)) {
                // `.value` means the NUMBER. The entry's own native-name global is only
                // equal to it in VMs that define the global; the literal is always right.
                val entryName =
                    (receiverExpr as? org.jetbrains.kotlin.psi.KtQualifiedExpression)
                        ?.selectorExpression
                        ?.text
                enumEntryNumericValue(receiverFqn, entryName ?: "")?.let { literal ->
                    e.putUserData(ENUM_VALUE, literal)
                    return null
                }
                e.putUserData(IDENTITY, true)
                return null
            }
        }
        // A receiver the STANDARD LIBRARY owns has no member a program declares: its `size` is the list's, whatever
        // same-named property the enclosing class declares. The by-name walk below found the enclosing class's own
        // `val size get() = items.size` for the `items.size` inside it and rewrote the read to that getter - a call
        // on a list that has no such member, in every target.
        val access =
            if (receiverExpr != null && KtoxAnalysis.isStandardLibraryOwnedReceiver(receiverExpr)) {
                PropertyAccessInfo(propName, isFunctionCall = false)
            } else {
                resolution.resolveMemberPropertyAccess(receiverExpr, propName, false, owner)
            }
        // PLAIN-FIELD RENAME (a bare `@NativeName` on a property): position-AGNOSTIC — a read, an
        // assignment LHS, a compound LHS and statement `++/--` all use the same renamed field, so it
        // rewrites BEFORE the write-position guard (unlike accessor CALLS, which can't stand on an
        // assignment LHS and keep the hooks there).
        if (!access.isFunctionCall && access.name != propName) {
            return rewriteFieldRename(e, selector, access.name, owner)
        }
        // MIXED property on a plain-`=` LHS (call GETTER + renamed-FIELD setter): the setter-call
        // rewrite only handles call-form setters and the rename above keyed on the GETTER (a call),
        // so the WRITE renames here, keyed on the SETTER resolution. Compounds and `++/--` never
        // reach this shape — the matrix rewrites them before the walker descends to the LHS.
        if (access.isFunctionCall) {
            (e.parent as? KtBinaryExpression)?.let { bin ->
                if (bin.left == e && bin.operationToken == org.jetbrains.kotlin.lexer.KtTokens.EQ) {
                    val setter = resolution.resolveMemberPropertyAccess(receiverExpr, propName, true, owner)
                    if (!setter.isFunctionCall && setter.name != propName) {
                        return rewriteFieldRename(e, selector, setter.name, owner)
                    }
                }
            }
        }
        // Write positions keep the emission hooks.
        (e.parent as? KtBinaryExpression)?.let { bin ->
            if (bin.left == e && bin.operationToken in ASSIGNMENT_TOKENS) return null
        }
        (e.parent as? KtUnaryExpression)?.let { un ->
            val op = un.operationReference.text
            if (op == "++" || op == "--") return null
        }
        if (!access.isFunctionCall) {
            // Plain, un-renamed member with NO user symbol claiming the name → the languages' stdlib
            // property lowerings may apply. (A rename or a user member disqualifies.) A receiver the
            // frontend types as one the standard library owns needs no by-name walk, as for a call: no
            // program declaration can add a member to it, and an untyped receiver's walk borrowed any
            // program class's member of the name — `xs.size` on a `listOfNotNull(a?.b)` result took
            // `Events.size` and read a field the list does not have (pocket2 KTOX-ISSUES #212's positions).
            // A runtime class's property (a StringBuilder's `length`) is the plain field read every target has.
            if (receiverExpr != null && isRuntimeClassValue(receiverExpr)) {
                e.putUserData(RUNTIME_CLASS_MEMBER, true)
                return null
            }
            // The PROGRAM's extension property, as the frontend bound it (`val <T> List<T>.second`), is its own, whatever
            // standard library member shares its name: taken for one, `list.second` read a Pair's `[2]`.
            val boundDeclaration = (selector as? KtNameReferenceExpression)?.let { KtoxAnalysis.declarationOfReference(it) }
            if (boundDeclaration is KtProperty && boundDeclaration.receiverTypeReference != null) {
                e.putUserData(EXTENSION_PROPERTY_READ, boundDeclaration)
                return null
            }
            if ((receiverExpr != null && KtoxAnalysis.isStandardLibraryOwnedReceiver(receiverExpr)) ||
                !claimsQualifiedAccess(resolution.resolveSymbolForReceiver(propName, receiverFqn))
            ) {
                e.putUserData(STDLIB_ELIGIBLE, true)
                // A Char has no runtime identity in either target, so `c.code` read `undefined` in JS
                // and, on a Char LITERAL, emitted lua that does not even LOAD. The emitters have no
                // resolution; this is the only place the receiver's Char-ness is known (#235).
                KtoxStringSurface.classifyCharProperty(e, propName, receiverExpr)
            }
            return null
        }
        val name = access.name
        if (name.any { !it.isLetterOrDigit() && it != '_' } || !name.first().let { it.isLetter() || it == '_' }) return null
        // Resolve the property's type NOW (the source name won't exist after the rewrite) and stamp it.
        val propertyTypeFqn = resolution.getReceiverFqn(e, owner)
        propertyTypeFqn?.let { e.putUserData(RETURN_TYPE_FQN, it) }
        // AST-level child replacement: PsiElement.replace() runs reference-name reconstruction that
        // rejects swapping a name reference for a call expression in some tree shapes.
        val newCall = factory.createExpression("$name()")
        e.node.replaceChild(selector.node, newCall.node)
        // The SOURCE name, kept on the rewritten call: a read renamed onto an extension's free face
        // (`m.moveId` → `PocketMove_moveId(m)`) is otherwise unrecognisable afterwards, and the
        // same-package require scan — which matches a file's references against declaration names —
        // stopped seeing the dependency. The module then loaded without the one that DEFINES the
        // function it calls, and answered nil in any load order that did not happen to pull it in.
        (e.selectorExpression as? KtCallExpression)?.putUserData(SOURCE_CALLEE_NAME, propName)
        if (access.isFreeFunction) {
            e.putUserData(FREE_FUNCTION_CALL, true)
        } else {
            (e.selectorExpression as? KtCallExpression)?.putUserData(MEMBER_ACCESSOR_CALL, true)
        }
        // A SAFE read of a BOOLEAN-typed accessor gets the same false-preserving tag a safe
        // Boolean CALL gets ([classifyBooleanResult]). The nil-guard shapes built from `and`/`or`
        // degrade a `false` result to nil, and this rewrite is what turns a read into a call —
        // without the tag, `slot?.usable` answered nil for a slot that was merely unusable.
        if (e is KtSafeQualifiedExpression) {
            val simple = propertyTypeFqn?.substringAfterLast('.')?.substringBefore('<')?.trimEnd('?')?.trim()
            if (simple == "Boolean" || simple == "boolean") {
                (e.selectorExpression as? KtCallExpression)?.putUserData(BOOLEAN_RESULT, true)
            }
        }
        return null
    }

    /**
     * Rewrites a renamed FIELD access (a property carrying a bare `@NativeName`) as a selector-leaf
     * rename, in place. A DOTTED final name is REJECTED loudly: a flattened alias for a nested native
     * path (`@NativeName("style.clip")`) misrepresents the API being typed — the types must model the
     * intermediate object faithfully (an object-typed property whose members carry the leaf names),
     * and then plain member-access chains need no rewriting at all.
     */
    private fun rewriteFieldRename(
        e: KtQualifiedExpression,
        selector: KtNameReferenceExpression,
        final: String,
        owner: KtClassOrObject?,
    ): PsiElement? {
        // Resolve the property's type NOW (the source name won't exist after the rewrite).
        val typeFqn = resolution.getReceiverFqn(e, owner)
        typeFqn?.let { e.putUserData(RETURN_TYPE_FQN, it) }
        if (isCleanIdentifier(final)) {
            selector.replace(factory.createSimpleName(final))
            return null
        }
        if (final.contains('.')) {
            throw KtoxUnsupportedException.forDottedNativeName(e, final)
        }
        if (final.none { it == '(' || it == ')' || it == '`' }) {
            // Backtick-quoted identifier for hostile-but-legal names (e.g. `$`-names).
            selector.replace(factory.createSimpleName("`$final`"))
            return null
        }
        return null
    }

    /**
     * Renames a BARE call's callee (`func(args)` — no receiver) to its core-resolved final name.
     * Constructor calls of `@NativeName`-annotated classes rename too; emission decisions keyed on the
     * SOURCE name (constructor detection, value-class unwrapping, class-transpiler overrides, require
     * collection, named-arg parameter lookup) read the [SOURCE_CALLEE_NAME] stamp.
     */
    private fun rewriteBareCallee(
        call: KtCallExpression,
        owner: KtClassOrObject?,
    ): PsiElement? {
        if ((call.parent as? KtQualifiedExpression)?.selectorExpression == call) return null
        // A builder's yield is the suspension its target writes (SEQUENCE_YIELD), on no receiver.
        if (call.getUserData(SEQUENCE_YIELD) != null) return null
        val calleeRef = call.calleeExpression as? KtNameReferenceExpression ?: return null
        val source = calleeRef.getReferencedName()
        val callee = call.getUserData(RESOLVED_CALLEE)
        val binding = call.getUserData(IMPLICIT_RECEIVER_BINDING)
        // The callee identifier of a call THROUGH A VALUE — a local's or a property's `invoke`,
        // a function-typed local — names the value, never the member the frontend bound the call
        // to: the member routes below rename and qualify callees, and neither applies to it. The
        // invoke's own route is [OPERATOR_INVOKE_CALL] (a property's read is spelled out in the
        // pre-pass); the value's name keeps the classifications below.
        val throughValue = binding?.throughValue == true
        val receiverKind = if (binding != null) bareCallReceiverOf(call, binding) else BareCallReceiver.UNSPELLED
        // A STATIC member the frontend bound is its table's, whatever `this` is in scope: a
        // companion's member, a named object's own — from a member import, from a nested
        // declaration alike — and an enum's synthesized `values`/`valueOf`. The dotted target is
        // the descriptor's owner and the member's emitted name; the by-name walks over the file's
        // imports and the enclosing class's companions answer only for a call the frontend did
        // not bind (they handed a bound INHERITED member to a same-named import, and a classpath
        // object's member import to a bare global). A named object's own member called from its
        // own body under its Kotlin name is left to the emitter, which spells the object's table
        // itself; an INSTANCE-LIKE object's member dispatches colon, which no dotted stamp
        // carries, and takes the receiver routes below as a class member does.
        val staticOwner = callee?.takeIf { it.isBoundMember && !throughValue }?.staticOwner
        if (staticOwner != null && !staticOwner.instanceLike) {
            val ownBody = receiverKind == BareCallReceiver.ENCLOSING_THIS && !staticOwner.isCompanion
            if (!ownBody || callee.memberEmission?.routesByFrontend == true) {
                call.putUserData(SOURCE_CALLEE_NAME, source)
                call.putUserData(DOTTED_NATIVE_CALLEE, "${staticOwner.name}.${callee.memberEmission?.name ?: source}")
                return null
            }
        }
        // The CALL half of #104's innermost-receiver rule: a bare call inside a receiver-binding
        // scope lambda (`label(...).apply { addClass("x") }`) binds the SCOPE receiver's member —
        // qualify to `this.name(...)` in place so the qualified machinery renames it and the
        // emitters rebind `this` to the scope binding. WHICH receiver a bare call binds is the
        // frontend's answer ([IMPLICIT_RECEIVER_BINDING]): the block's own, the enclosing class's,
        // an outer class's (captured where an object expression is created, else refused), an
        // outer block's (refused), none. The by-name qualification asks instead which declaration
        // in scope happens to declare the name, and answered for a top-level callee whose name a
        // lambda's receiver type also carried (`self:signal(...)`, a nil method) and for a class's
        // own member from inside `other.run { }` — it is the route for an un-analyzed tree, and
        // for a receiver the frontend bound to no program declaration.
        when (receiverKind) {
            BareCallReceiver.INNERMOST_THIS -> return qualifyBareScopeMemberCall(call, binding?.receiverTypeFqn)
            BareCallReceiver.OUTER_THIS -> return qualifyBareOuterMemberCall(call, source, checkNotNull(binding))
            BareCallReceiver.ENCLOSING_THIS, BareCallReceiver.NONE -> Unit
            BareCallReceiver.UNSPELLED -> {
                if (binding?.owner != null && callee != null) refuseUnspelledReceiver(call, source, binding)
                qualifyBareCallByName(call, source, owner)?.let { return it }
            }
        }
        // A call THROUGH A VALUE the frontend bound to a program declaration's `invoke` — a
        // local's or a parameter's class with `operator fun invoke`, an extension `invoke` on its
        // type, an engine-bound property typed by an extern face — is the value's call and
        // nothing else: the value's own name (a property's read is spelled out in the pre-pass
        // when the invoke is a member call; an engine binding's is its `@NativeName`, the global
        // the value IS) and the invoke's route ([OPERATOR_INVOKE_CALL], the extension's free
        // face, the engine's plain call). None of the by-name passes below serve it — each
        // decides by what else in scope shares the VALUE's name: a member import took `d(3)`
        // (`Reg.d(3)` ran the import's body), an extern binding renamed it (`EngineThing(4)`),
        // the stdlib classification claimed a local named `run`. An EXTENSION `invoke` through a
        // local is stamped [LOCAL_INVOKE]: the emitters render it as the extension's face on the
        // local's type; a member `invoke` rides [OPERATOR_INVOKE_CALL], and the engine's callable
        // is the plain call.
        if (throughValue && callee?.isProgramDeclaration == true) {
            val valueBinding = checkNotNull(binding)
            if (valueBinding.valueIsLocal && callee.isExtension) call.putUserData(LOCAL_INVOKE, true)
            valueBinding.valueNativeName?.let { renameBoundCallee(call, calleeRef, source, it) }
            return null
        }
        classifyScopeFunction(call, source, receiverExpr = null, owner = owner)
        classifyExternalDataConstruction(call, source)
        // The implicit-`this` face of the #231 lowering — same rewrite the qualified path runs.
        rewriteNativeKClassLiteralArgs(call, source, receiverExpr = null, owner = owner)
        // A bound MEMBER's route is its descriptor's and nothing else: the receiver the frontend
        // dispatched on (the emitters spell it, `self:` / `Object:` / `this.`) and the name its
        // emission carries, renamed here when it is not the Kotlin name. None of the by-name
        // passes below run for it — the reflected facade walk, the stdlib classification of the
        // name, the extern-binding enforcement — each of which decides by what else in scope
        // happens to share the name. An instance-like object's member reached from outside the
        // object's own declaration (a member import) is refused: colon dispatch cannot ride the
        // dotted callee stamp. "Inside" is the declaration by identity — a simple name is shared
        // by `Outer.Util` and `Util`.
        if (callee != null && callee.isBoundMember && !throughValue) {
            if (staticOwner != null && (staticOwner.declaration == null || staticOwner.declaration !== owner)) {
                throw KtoxUnsupportedException(
                    "ktox: bare call '$source' via member-import of INSTANCE-LIKE object '${staticOwner.name}' " +
                        "(${call.containingKtFile.name}) — colon dispatch cannot ride the dotted callee " +
                        "stamp; call it qualified (${staticOwner.name}.$source(...)) instead.",
                )
            }
            renameBoundCallee(call, calleeRef, source, callee.memberEmission?.name ?: source)
            return null
        }
        // The descriptor's name for a FREE callee: a top-level function's own name (its
        // `@NativeName` else its Kotlin name, for a source and a classpath declaration alike), a
        // local function's Kotlin name. The by-name resolution answers only for a call the frontend
        // did not bind — for a bound one it picked a same-named sibling's `@NativeName` off a
        // reflected facade class in whichever order the JVM listed the overloads.
        val frontendFinal =
            callee?.topLevelEmission
                ?: source.takeIf { callee?.owner == CalleeOwner.LOCAL }
        val final =
            when (frontendFinal) {
                null ->
                    resolution.resolveCallNativeName(
                        source,
                        null,
                        call.valueArguments,
                        owner,
                        // Same rule on the implicit-`this` face: a bare call the frontend bound to a
                        // member of the runtime's own is not up for grabs by a same-named extension in scope.
                        frontendResolvedToMember = callee?.isExtension == false,
                    )
                // The bound callee keeps its Kotlin name: nothing to rename.
                source -> null
                else -> frontendFinal
            }
        if (final == null) {
            // A callee the frontend bound to a top-level or local function has its name and no
            // table: the by-name claims below — a companion's or an imported object's same-named
            // member, the stdlib lowering of the name, an extern binding the rename never reached —
            // are for a call it did not bind.
            if (callee?.isFree == true) return null
            companionCalleeTarget(call, source, owner)?.let { dotted ->
                call.putUserData(SOURCE_CALLEE_NAME, source)
                call.putUserData(DOTTED_NATIVE_CALLEE, dotted)
                return null
            }
            memberImportCalleeTarget(call, source, owner)?.let { dotted ->
                call.putUserData(SOURCE_CALLEE_NAME, source)
                call.putUserData(DOTTED_NATIVE_CALLEE, dotted)
                return null
            }
            classifyStdlibBareCall(call, source, owner)
            classifyLocalInvoke(call, source)
            if (call.getUserData(STDLIB_ELIGIBLE) != true) enforceBareExternCall(call, source, owner)
            return null
        }
        if (final == source) return null
        if (final.contains('.') && final.none { it == '(' || it == ')' || it == '`' }) {
            // A dotted target (`A.b`) cannot replace the name-reference identifier — stamp it for
            // the language emitters to render directly (KTOX-ISSUES #35).
            call.putUserData(SOURCE_CALLEE_NAME, source)
            call.putUserData(DOTTED_NATIVE_CALLEE, final)
            return null
        }
        if (final.any { it == '.' || it == '(' || it == ')' }) return null
        call.putUserData(SOURCE_CALLEE_NAME, source)
        val identifier =
            if (final.first().let { it.isLetter() || it == '_' } &&
                final.all { it.isLetterOrDigit() || it == '_' }
            ) {
                final
            } else {
                "`$final`"
            }
        calleeRef.replace(factory.createSimpleName(identifier))
        return null
    }

    /**
     * Whether [owner] declares a PROPERTY of function type named [name] — a body `val cb: (Int) -> Int`,
     * a nullable one, or a `val` constructor parameter. A call on such a name is a call through the
     * VALUE, which is a different emission from a method of the same name.
     */
    private fun ownerDeclaresFunctionTypedProperty(
        owner: KtClassOrObject,
        name: String,
    ): Boolean {
        fun isFunctionType(typeRef: org.jetbrains.kotlin.psi.KtTypeReference?): Boolean {
            var element = typeRef?.typeElement
            if (element is org.jetbrains.kotlin.psi.KtNullableType) element = element.innerType
            return element is org.jetbrains.kotlin.psi.KtFunctionType
        }
        owner.body
            ?.declarations
            ?.filterIsInstance<KtProperty>()
            ?.firstOrNull { it.name == name }
            ?.let { return isFunctionType(it.typeReference) || it.initializer is org.jetbrains.kotlin.psi.KtLambdaExpression }
        return (owner as? KtClass)
            ?.primaryConstructor
            ?.valueParameters
            ?.firstOrNull { it.hasValOrVar() && it.name == name }
            ?.let { isFunctionType(it.typeReference) } == true
    }

    /**
     * Wraps a bare scope-lambda member call in an explicit `this.` qualifier — the ORIGINAL
     * call node is MOVED into the skeleton's selector slot (stamps/userData survive), and the
     * returned qualified expression re-enters the dispatch so the selector machinery renames
     * the member and each emitter rebinds `this` to its scope binding.
     */
    /** What a bare call's implicit receiver is at the call site — see [bareCallReceiverOf]. */
    private enum class BareCallReceiver {
        /** No implicit receiver: a top-level or local function, a value a local holds. Nothing qualifies it. */
        NONE,

        /**
         * The `this` a bare `this` at the call names, and one the emitters do not spell for a bare
         * call: a receiver lambda's or an extension declaration's own receiver, the class's own
         * `this` for an EXTENSION callee (a free face that takes it as an argument), or a
         * function-typed member property called through its value. Spelled `this.name(...)`.
         */
        INNERMOST_THIS,

        /**
         * The class or object the call is written in, dispatching one of its members: the emitters
         * spell that receiver themselves (`self:`, `Object:`, `this.`), under the descriptor's name.
         */
        ENCLOSING_THIS,

        /**
         * An OUTER class's or object's `this`, dispatching one of its members from a declaration
         * nested in it — an object expression's member, a lambda inside one. Spelled
         * `this@Outer.name(...)`, the receiver captured where the object expression is created
         * ([qualifyBareOuterMemberCall]); refused where nothing captures it.
         */
        OUTER_THIS,

        /**
         * A receiver no `this` at the call spells and nothing captures — an outer block's, an
         * enclosing extension's from inside a block that rebinds `this`, an outer class's
         * function-typed property or extension — or a call the frontend did not bind. A bound
         * program callee is refused here ([refuseUnspelledReceiver]); the rest is the by-name
         * qualification's, the route for an un-analyzed tree.
         */
        UNSPELLED,
    }

    /**
     * Where a bare [call]'s implicit receiver is, from the frontend's [binding] — see
     * [BareCallReceiver]. A class's `this` counts as the enclosing one when it is the nearest
     * class or object the call is written in, whatever lambdas sit between: the emitters bind a
     * receiver lambda's `this` under a name of its own and keep `self` for the class's.
     */
    private fun bareCallReceiverOf(
        call: KtCallExpression,
        binding: ImplicitReceiverBinding,
    ): BareCallReceiver {
        if (binding.owner == null) return BareCallReceiver.NONE
        val receiverClass = binding.ownerClass
        val enclosingClass =
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(call, KtClassOrObject::class.java)
        return when {
            // A receiver parameter's `this` — a receiver lambda's, an extension's own.
            receiverClass == null -> if (binding.innermost) BareCallReceiver.INNERMOST_THIS else BareCallReceiver.UNSPELLED
            // The stored function value of a member property: read off the instance, then called.
            binding.throughValue ->
                if (receiverClass === enclosingClass) BareCallReceiver.INNERMOST_THIS else BareCallReceiver.UNSPELLED
            // An extension on the class's `this`: its free face takes the receiver as an argument.
            binding.extension -> if (binding.innermost) BareCallReceiver.INNERMOST_THIS else BareCallReceiver.UNSPELLED
            receiverClass === enclosingClass -> BareCallReceiver.ENCLOSING_THIS
            else -> BareCallReceiver.OUTER_THIS
        }
    }

    /**
     * Spells a bare member call bound through an OUTER class's or object's `this` as the qualified
     * call it is — `this@Outer.name(args)`, the this-expression carrying the outer declaration by
     * identity ([THIS_TARGET]) — and stamps every object expression between the call and that
     * declaration to CAPTURE the receiver where it is created ([CAPTURED_OUTER_THIS]): inside the
     * object's members the language's `self`/`this` is the object's own, and the outer instance
     * is reachable only as an upvalue taken at the creation site. Refused loudly when no object
     * expression is what separates the call from its receiver — an inner class, a local class —
     * or the outer declaration has no name to spell: neither target captures those, and the bare
     * global the call emitted before was nil at the first call.
     */
    private fun qualifyBareOuterMemberCall(
        call: KtCallExpression,
        source: String,
        binding: ImplicitReceiverBinding,
    ): PsiElement {
        val outer = checkNotNull(binding.ownerClass)
        val literals = mutableListOf<org.jetbrains.kotlin.psi.KtObjectLiteralExpression>()
        var current: PsiElement? = call.parent
        while (current != null && current !== outer) {
            if (current is KtClassOrObject) {
                val literal =
                    (current as? KtObjectDeclaration)
                        ?.takeIf { it.isObjectLiteral() }
                        ?.parent as? org.jetbrains.kotlin.psi.KtObjectLiteralExpression
                        ?: throw KtoxUnsupportedException(
                            "ktox: bare call '$source' (${call.containingKtFile.name} line ${call.kotlinLine()}) binds a " +
                                "member of the OUTER declaration '${outer.name}' from inside " +
                                "'${current.name ?: "an anonymous declaration"}', which no target reaches the outer " +
                                "instance from. Pass the outer instance in explicitly and call the member on it.",
                        )
                literals += literal
            }
            current = current.parent
        }
        val outerName = outer.name
        if (current == null || outerName == null) {
            throw KtoxUnsupportedException(
                "ktox: bare call '$source' (${call.containingKtFile.name} line ${call.kotlinLine()}) binds a member of " +
                    "an OUTER declaration no `this@` at the call can name. Bind the receiver to a local where it " +
                    "is in scope (`val outer = this`) and call `outer.$source(...)`.",
            )
        }
        for (literal in literals) {
            val captured = literal.getUserData(CAPTURED_OUTER_THIS).orEmpty()
            if (captured.none { it === outer }) literal.putUserData(CAPTURED_OUTER_THIS, captured + outer)
        }
        val skeleton = factory.createExpression("this@$outerName.__ktox_c()") as KtQualifiedExpression
        (skeleton.receiverExpression as KtThisExpression).putUserData(THIS_TARGET, outer)
        val skeletonCall = skeleton.selectorExpression as KtCallExpression
        val callNode = call.node
        val holder = call.parent.node
        holder.replaceChild(callNode, skeleton.node)
        skeleton.node.replaceChild(skeletonCall.node, callNode)
        return skeleton
    }

    /**
     * Refuses a bare call the frontend bound through a receiver no `this` at the call spells and
     * nothing captures — an OUTER BLOCK's receiver (`v.run { other.run { chooses("x") } }`), an
     * enclosing extension's receiver from inside a block that rebinds `this`, an outer class's
     * function-typed property or extension from inside an object expression. The by-name
     * qualification shipped these as a bare global (nil at the first call) or on the wrong
     * receiver; the shape is named so the caller can bind the receiver where it is in scope.
     */
    private fun refuseUnspelledReceiver(
        call: KtCallExpression,
        source: String,
        binding: ImplicitReceiverBinding,
    ): Nothing {
        val owner = binding.owner
        val receiver =
            when {
                owner is org.jetbrains.kotlin.psi.KtFunctionLiteral -> "the receiver of an OUTER block"
                binding.ownerClass != null && binding.throughValue ->
                    "a function-typed property of the OUTER declaration '${binding.ownerClass?.name}', called through its value,"
                binding.ownerClass != null && binding.extension ->
                    "an extension on the OUTER declaration '${binding.ownerClass?.name}'"
                owner is KtNamedDeclaration -> "the receiver of the enclosing extension '${owner.name}' from inside a block that rebinds `this`"
                else -> "an outer receiver"
            }
        throw KtoxUnsupportedException(
            "ktox: bare call '$source' (${call.containingKtFile.name} line ${call.kotlinLine()}) binds $receiver — " +
                "a receiver no `this` at the call spells and neither target captures here. Bind the receiver to a " +
                "local where it is in scope (`val outer = this`) and call `outer.$source(...)`.",
        )
    }

    /**
     * Renames a bound member call's callee to its emitted name when that is not the Kotlin name
     * (an overload suffix, a `@NativeName`), keeping the source name for the emission decisions
     * keyed on it. A name no identifier can carry is left for the emitters to refuse.
     */
    /**
     * Refuses a member of java.util.Comparator that Kotlin spells another way: `cmp.thenComparing { ... }` is the
     * JDK's, bound on the JVM because Kotlin's Comparator IS java.util.Comparator there, and no target has it (lua
     * called a nil method, JS a missing one - at RUN time). Kotlin's own combinators are kotlin.comparisons' `then`,
     * `thenBy`, `thenByDescending`, `thenComparator`, `thenDescending` and `reversed`, which every target renders.
     */
    private fun refuseJdkComparatorMember(
        call: KtCallExpression,
        calleeRef: KtNameReferenceExpression,
        source: String,
    ) {
        val fqn = KtoxAnalysis.resolvedCallableFqn(calleeRef) ?: return
        if (!fqn.startsWith("java.util.Comparator.") || source in JDK_COMPARATOR_MEMBERS_KOTLIN_SHARES) return
        throw KtoxUnsupportedException(
            "ktox: `$source` is java.util.Comparator's, which no target has (${KtoxUnsupportedException.locationOf(call)}). " +
                "Kotlin's own comparer combinators are `then`, `thenBy`, `thenByDescending`, `thenComparator`, " +
                "`thenDescending` and `reversed` (kotlin.comparisons), which every target renders.",
        )
    }

    /** The java.util.Comparator members Kotlin's Comparator declares itself, rendered by every target. */
    private val JDK_COMPARATOR_MEMBERS_KOTLIN_SHARES: Set<String> = setOf("compare", "reversed")

    private fun renameBoundCallee(
        call: KtCallExpression,
        calleeRef: KtNameReferenceExpression,
        source: String,
        emitted: String,
    ) {
        if (emitted == source) return
        if (emitted.any { it == '.' || it == '(' || it == ')' }) return
        call.putUserData(SOURCE_CALLEE_NAME, source)
        calleeRef.replace(factory.createSimpleName(if (isCleanIdentifier(emitted)) emitted else "`$emitted`"))
    }

    /**
     * The by-name qualification of a bare call onto `this` — the route for a tree analysis never
     * saw, and for a receiver the frontend bound that no `this` at the call spells. Each leg asks
     * which declaration in scope declares the name: a function-typed property of the enclosing
     * class (called through the stored value), the receiver-binding scope lambda's receiver type
     * (pocket2 KTOX-ISSUES #139), the enclosing extension body's receiver (#166), an extension on
     * the enclosing class's own type (#185). Null when none claims it.
     */
    private fun qualifyBareCallByName(
        call: KtCallExpression,
        source: String,
        owner: KtClassOrObject?,
    ): PsiElement? {
        if (localCallableShadows(call, source)) return null
        // A bare call to a function-typed PROPERTY of the enclosing class calls THROUGH the stored
        // value, and unqualified it emitted a receiverless global — nil in lua, undefined in JS,
        // and nothing in either language declares it. `this.` puts it back on the instance, where
        // the function-property classification renders it as a plain call rather than a method.
        if (owner != null && ownerDeclaresFunctionTypedProperty(owner, source)) {
            return qualifyBareScopeMemberCall(call)
        }
        val scopeReceiverFqn = resolution.scopeFunctionReceiverFqnAt(call, owner)
        if (scopeReceiverFqn != null && resolution.receiverTypeDeclaresFunction(scopeReceiverFqn, source)) {
            return qualifyBareScopeMemberCall(call)
        }
        // Kotlin's implicit-this inside an EXTENSION body: a bare call that binds the extension
        // receiver (member of the receiver type, or another extension on it) qualifies to
        // `this.name(...)` BEFORE the rename machinery — the bare form emitted a receiverless
        // global, sometimes natively RENAMED (`findAllModifiers()` → bare `FindAllModifiers()`).
        extensionReceiverFqnAt(call)?.let { extFqn ->
            if (resolution.bareCallBindsExtensionReceiver(extFqn, source, call.valueArguments.size)) {
                return qualifyBareScopeMemberCall(call)
            }
        }
        // An EXTENSION FUNCTION declared on the enclosing CLASS's own type or a supertype, called
        // bare on Kotlin's implicit `this`; from a class body it emitted a receiverless global.
        if (owner != null && resolution.bareBindsOwnerExtension(owner, source, true, call.valueArguments.size)) {
            return qualifyBareScopeMemberCall(call)
        }
        return null
    }

    /**
     * Spells a bare [call] on `this`. The `this` carries the implicit receiver's type where the frontend gave one
     * ([receiverTypeFqn]): no analysis ever sees the synthesized node, and every decision that asks what the receiver
     * is - `appendLine()` inside `buildString { }` is the runtime StringBuilder's member - asks it.
     */
    private fun qualifyBareScopeMemberCall(
        call: KtCallExpression,
        receiverTypeFqn: String? = null,
    ): PsiElement {
        val skeleton = factory.createExpression("this.__ktox_c()") as KtQualifiedExpression
        val skeletonCall = skeleton.selectorExpression as KtCallExpression
        receiverTypeFqn?.let { skeleton.receiverExpression.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, it) }
        val callNode = call.node
        val holder = call.parent.node
        holder.replaceChild(callNode, skeleton.node)
        skeleton.node.replaceChild(skeletonCall.node, callNode)
        return skeleton
    }

    /**
     * The qualified emission target (`Owner.fn`) for a bare call that binds to a COMPANION-OBJECT
     * function. Kotlin scopes an enclosing class's (and its source supertypes') companion members
     * into instance and companion bodies alike, but every target language emits companion functions
     * on the CLASS table/static side — so the bare name would be a dangling global. Shadowing
     * mirrors Kotlin's resolution order: locals/parameters and the class's own instance members
     * win over the companion member.
     */
    /**
     * The declared receiver-type FQN of the EXTENSION declaration enclosing [element], or null
     * when it is not inside an extension body. A nested plain named function or class
     * boundary changes `this`, so the walk stops there.
     */
    private fun extensionReceiverFqnAt(element: org.jetbrains.kotlin.com.intellij.psi.PsiElement): String? {
        var cur: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = element
        while (cur != null && cur !is org.jetbrains.kotlin.psi.KtFile) {
            // The BOUND, not the letter — see the note on the resolution's own walker.
            if (cur is KtNamedFunction) {
                if (cur.receiverTypeReference != null) {
                    return cur.extensionReceiverBaseName()?.let { qualifyAgainstDeclaringFile(it, cur.containingKtFile) }
                }
                if (cur.name != null) return null
            }
            if (cur is org.jetbrains.kotlin.psi.KtPropertyAccessor) {
                val prop = cur.property
                if (prop.receiverTypeReference != null) {
                    return prop.extensionReceiverBaseName()?.let { qualifyAgainstDeclaringFile(it, prop.containingKtFile) }
                }
            }
            if (cur is KtClassOrObject) return null
            cur = cur.parent
        }
        return null
    }

    /**
     * A bare call to a MEMBER-IMPORTED object function (`import a.b.UnitUtil.removeModifier`;
     * bare `removeModifier(...)`) qualifies to the object's table — the bare form emitted a
     * nil GLOBAL, silently (#162). Kotlin scoping: an enclosing-class member of the same name
     * wins over the import, so that shape stays untouched. Instance-like objects (#152 colon
     * dispatch) reject LOUDLY — their members cannot ride the dotted (dot-rendered) stamp.
     */
    private fun memberImportCalleeTarget(
        call: KtCallExpression,
        source: String,
        owner: KtClassOrObject?,
    ): String? {
        // A call the frontend bound to a program declaration — an inherited member, a value's
        // `invoke` — is never the import's; the walk over the file's imports serves a call it
        // did not bind.
        if (boundToProgramDeclaration(call)) return null
        if (owner
                ?.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.any { it.name == source } == true
        ) {
            return null
        }
        val importFqn =
            call.containingKtFile.importDirectives
                .firstOrNull { !it.isAllUnder && it.importedFqName?.shortName()?.asString() == source }
                ?.importedFqName ?: return null
        if (importFqn.isRoot || importFqn.parent().isRoot) return null
        val objName = importFqn.parent().shortName().asString()
        val obj =
            resolution
                .resolveSymbols(objName)
                .filterIsInstance<org.jetbrains.kotlin.psi.KtObjectDeclaration>()
                .firstOrNull() ?: return null
        val declares =
            obj.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.any { it.name == source } == true
        if (!declares) return null
        if (!obj.isCompanion() && obj.superTypeListEntries.isNotEmpty()) {
            throw KtoxUnsupportedException(
                "ktox: bare call '$source' via member-import of INSTANCE-LIKE object '$objName' " +
                    "(${call.containingKtFile.name}) — colon dispatch cannot ride the dotted callee " +
                    "stamp; call it qualified ($objName.$source(...)) instead.",
            )
        }
        return "$objName.$source"
    }

    private fun companionCalleeTarget(
        call: KtCallExpression,
        source: String,
        owner: KtClassOrObject?,
    ): String? {
        if (owner == null) return null
        if (localCallableShadows(call, source)) return null

        // The SYNTHETIC enum statics: a bare `values()`/`valueOf()` inside an enum's own
        // scope (companion included) is Kotlin's enum-static call — no source declaration
        // exists to find below, so qualify it onto the enum table directly (#131: bare
        // `values()` in BuffStat.fromWire emitted an unqualified nil call).
        if (source == "values" || source == "valueOf") {
            var scope: KtClassOrObject? = owner
            while (scope != null) {
                if ((scope as? KtClass)?.isEnum() == true) {
                    scope.name?.let { return "$it.$source" }
                }
                scope = scope.containingClassOrObject
            }
        }

        // The frontend's own binding first: it already chose between an instance member, a
        // companion member and an overload of either, and names the class whose companion
        // declares the callee. The walk below is the answer for an un-analyzed tree only.
        call.getUserData(RESOLVED_CALLEE)?.let { callee ->
            val staticOwner = callee.staticOwner?.takeIf { it.isCompanion } ?: return null
            return "${staticOwner.name}.${callee.memberEmission?.name ?: source}"
        }
        // Every enclosing class (a nested class sees its outers' companions too), each walked
        // up its SOURCE supertype chain — a base class's companion members are in scope for
        // subclasses and are emitted on the BASE class's table.
        var enclosing: KtClassOrObject? = owner
        while (enclosing != null) {
            var cls: KtClassOrObject? = enclosing
            val seen = mutableSetOf<String>()
            while (cls != null) {
                // The class's own instance member wins over any companion member.
                if (cls.declarations.any { it is KtNamedFunction && it.name == source }) return null
                val companionFns =
                    cls.companionObjects
                        .flatMap { it.declarations }
                        .filterIsInstance<KtNamedFunction>()
                // The frontend's own declaration where it bound one of these — overloads of a
                // companion member are told apart by it, not by whichever the body lists first.
                val bound = call.getUserData(RESOLVED_CALLEE)?.declaration
                val companionFn =
                    companionFns.firstOrNull { it === bound }
                        ?: companionFns.firstOrNull { it.name == source }
                if (companionFn != null) {
                    val clsName = cls.name ?: return null
                    return "$clsName.${companionFn.emittedFunctionName(sourceClassResolver)}"
                }
                cls =
                    cls.superTypeListEntries
                        .mapNotNull { it.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim() }
                        .firstNotNullOfOrNull { name ->
                            if (!seen.add(name)) return@firstNotNullOfOrNull null
                            resolution
                                .resolveSymbols(name)
                                .filterIsInstance<KtClass>()
                                .firstOrNull()
                        }
            }
            enclosing = enclosing.containingClassOrObject
        }
        return null
    }

    /**
     * Whether a local function, function-typed local, or function-typed parameter named [source]
     * is in scope at [call] — those shadow a companion member of the enclosing class.
     */
    private fun localCallableShadows(
        call: KtCallExpression,
        source: String,
    ): Boolean {
        var current: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = call
        while (current != null && current !is KtClassOrObject && current !is KtFile) {
            when (current) {
                is KtBlockExpression ->
                    if (current.statements.any {
                            (it is KtNamedFunction || it is KtProperty) && (it as KtNamedDeclaration).name == source
                        }
                    ) {
                        return true
                    }

                is KtFunction ->
                    if (current.valueParameters.any { it.name == source }) return true
            }
            current = current.parent
        }
        return false
    }

    /**
     * Classifies a constructor call of a CLASSPATH-ONLY Kotlin DATA class (see
     * [EXTERNAL_DATA_LITERAL]): the emitted program never contains the class, so dynamic-object
     * languages must render the construction as a native literal. The literal key for each argument
     * is the parameter's `@NativeName` (parameter / property / getter / backing field) when present,
     * else the parameter name; named arguments map to their parameter's key. Bails silently (no
     * stamp — ordinary constructor emission) for stdlib/JDK types, source-defined classes (never on
     * the classpath), non-data classes, and argument lists it can't map.
     */
    private fun classifyExternalDataConstruction(
        call: KtCallExpression,
        source: String,
    ) {
        if (source.isEmpty() || !source.first().isUpperCase()) return
        // A class declared ANYWHERE in the source set IS emitted — ordinary construction wins.
        if (resolution.resolveSymbols(source).any { it is KtClassOrObject }) return
        val fqn = resolveFqn(source, call.containingKtFile) ?: return
        // The runtime's own classes — a stdlib `Pair`, the JDK's `HashMap` behind its alias — are
        // constructed by the language's own mapping, never spelled as a literal.
        if (KtoxAnalysis.constructsRuntimeOwnedClass(call) == true) return
        val cls = forName(fqn) ?: return
        externalDataLiteralKeys(cls, call)?.let {
            call.putUserData(EXTERNAL_DATA_LITERAL, ExternalDataLiteral(fqn, it))
        }
    }

    /** Per-argument literal keys for [call] constructing data class [cls], or null when unmappable. */
    private fun externalDataLiteralKeys(
        cls: Class<*>,
        call: KtCallExpression,
    ): List<String>? =
        runCatching {
            val kclass = cls.kotlin
            if (!kclass.isData) return@runCatching null
            val params =
                kclass.primaryConstructor
                    ?.parameters
                    ?.filter { it.kind == kotlin.reflect.KParameter.Kind.VALUE }
                    ?: return@runCatching null
            val keyByParam =
                params.associate { p ->
                    val name = p.name ?: return@runCatching null
                    name to (nativeLiteralKey(kclass, p, name) ?: name)
                }
            val positional = params.map { keyByParam.getValue(it.name!!) }
            call.valueArguments.mapIndexed { i, arg ->
                val named =
                    arg
                        .getArgumentName()
                        ?.asName
                        ?.asString()
                (if (named != null) keyByParam[named] else positional.getOrNull(i))
                    ?: return@runCatching null
            }
        }.getOrNull()

    /** The `@NativeName` value on a data-class parameter / its property / getter / field, if any. */
    private fun nativeLiteralKey(
        kclass: kotlin.reflect.KClass<*>,
        param: kotlin.reflect.KParameter,
        name: String,
    ): String? {
        val property = kclass.memberProperties.find { it.name == name }
        val annotations =
            param.annotations +
                (property?.annotations ?: emptyList()) +
                (property?.getter?.annotations ?: emptyList()) +
                (property?.javaField?.annotations?.toList() ?: emptyList())
        return annotations.firstNotNullOfOrNull { ann ->
            if (ann.annotationClass.simpleName != "NativeName") return@firstNotNullOfOrNull null
            runCatching {
                ann.annotationClass.java.methods
                    .find { it.name == "value" }
                    ?.invoke(ann) as? String
            }.getOrNull()
        }
    }

    /**
     * Classifies `x.invoke(args)` where x is FUNCTION-TYPED (oracle-proven) — see
     * [FUNCTION_VALUE_INVOKE]. Unresolvable receivers stay untagged (method dispatch),
     * so operator-invoke classes are never hijacked.
     */
    private fun classifyExplicitInvoke(
        call: KtCallExpression,
        source: String,
        receiverExpr: KtExpression?,
    ) {
        if (source != "invoke" || receiverExpr == null) return
        // The callee's descriptor: the `invoke` a function type declares — a `Function`, a
        // `KFunction`, a `SuspendFunction` value alike — as opposed to a program class's own.
        if (KtoxAnalysis.invokesFunctionValue(call)) {
            call.putUserData(FUNCTION_VALUE_INVOKE, true)
            return
        }
        // PSI fallback for oracle misses (a @KtoxDataFile config property skips full
        // analysis): the receiver names a source property/param whose DECLARED type is a
        // FUNCTION type - `abilityData.powerCalculator?.invoke(a, d)` emitted a `:invoke`
        // METHOD call on the function value (index-a-function crash) without this.
        val propName =
            when (receiverExpr) {
                is KtNameReferenceExpression -> receiverExpr.getReferencedName()
                is KtQualifiedExpression ->
                    (receiverExpr.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()
                else -> null
            } ?: return
        val declaresFunctionType =
            resolution.resolveSymbols(propName).any { decl ->
                val typeRef =
                    when (decl) {
                        is KtProperty -> decl.typeReference
                        is org.jetbrains.kotlin.psi.KtParameter -> decl.typeReference
                        else -> null
                    }
                var element = typeRef?.typeElement
                if (element is org.jetbrains.kotlin.psi.KtNullableType) element = element.innerType
                element is org.jetbrains.kotlin.psi.KtFunctionType
            }
        if (declaresFunctionType) call.putUserData(FUNCTION_VALUE_INVOKE, true)
    }

    /** Renames the callee of `recv.func(args)` / `recv?.func(args)` to its core-resolved final name. */
    /**
     * Classifies `receiver.name(args)` where `name` resolves to a FUNCTION-TYPED PROPERTY of the
     * receiver's class (a member `val cb: (Int) -> Int` or a `val` constructor parameter) — the call
     * invokes the stored function value, not a method, so colon-call languages must emit a dot call
     * (KTOX-ISSUES #11: `h:cb(5)` injects the receiver as the lambda's first argument).
     */
    private fun classifyFunctionPropertyCall(
        call: KtCallExpression,
        source: String,
        receiverExpr: KtExpression?,
        owner: KtClassOrObject?,
    ) {
        val receiverFqn = receiverExpr?.let { resolution.getReceiverFqn(it, owner) } ?: return
        val typeText =
            when (val sym = resolution.resolveSymbolForReceiver(source, receiverFqn)) {
                is KtProperty -> sym.typeReference?.text
                is KtParameter -> sym.takeIf { it.hasValOrVar() }?.typeReference?.text
                else -> null
            } ?: return
        val stripped = typeText.trim().removeSurrounding("(", ")").trim()
        val functionTypeNames = setOf(
            "Function", "Function0", "Function1", "Function2", "Function3", "Function4",
            "KFunction", "KFunction0", "KFunction1", "KFunction2",
        )
        if (stripped.contains("->") || stripped.substringBefore('<').trim() in functionTypeNames) {
            call.putUserData(FUNCTION_PROPERTY_CALL, true)
        }
    }

    /**
     * Classifies an `as?` safe-cast - and a plain `as` - by its target's runtime checkability (KTOX-ISSUES #10): a
     * primitive kind, a transpiled source class, or a transpiled source INTERFACE (#176) stamps
     * the guard for language emitters; externs and generic containers stay a type-only
     * pass-through. The safe cast answers null on a mismatch, the plain one throws ([CHECKED_CAST_PRIMITIVE]).
     */
    private fun classifySafeCast(e: org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS) {
        val safe = e.operationReference.text == "as?"
        if (!safe && e.operationReference.text != "as") return
        // A plain `as` to a BUILT-IN kind takes the same answer under its own key: it throws where `as?` answers null.
        val primitiveKey = if (safe) SAFE_CAST_PRIMITIVE else CHECKED_CAST_PRIMITIVE
        if (!safe && e.right?.text?.trim()?.endsWith("?") == true) e.putUserData(CHECKED_CAST_NULLABLE, true)
        val simple = e.right?.text?.substringBefore('<')?.trimEnd('?')?.trim() ?: return
        primitiveRuntimeKind(simple)?.let {
            e.putUserData(primitiveKey, it)
            return
        }
        // A plain cast to a CLASS stays a type-only pass-through: a value of a program class may never have gone
        // through its constructor (an engine object, a networked record), so it carries no class identity for a
        // runtime check to find, and the check would refuse the very values the cast is written for. `as?` keeps
        // its guard, which is the documented edge of the same fact.
        if (!safe) return
        // The extern gate below filters `external` only, so a SOURCE interface carrying a class-level
        // `@NativeName` was stamped SAFE_CAST_INTERFACE and emitted a guard against a table that is
        // never emitted — nil, so the cast was null for every value (#237's `as?` twin).
        enforceCheckableClassifier(e, "${e.operationReference.text} $simple", simple)
        val source =
            resolution
                .resolveSymbols(simple)
                .filterIsInstance<org.jetbrains.kotlin.psi.KtClass>()
                .firstOrNull { !it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.EXTERNAL_KEYWORD) }
        if (source != null && source.isInterface()) {
            // `x is Iface` and `x as? Iface` must agree: both consult the implementor's
            // recorded interface closure. Dropping the check here made `as?` a silent
            // pass-through that read as a type guard (pocket2 KTOX-ISSUES #176).
            e.putUserData(SAFE_CAST_INTERFACE, source.nativeName() ?: simple)
            return
        }
        val cls = source
        if (cls != null) {
            // A VALUE CLASS erases to its underlying value — no runtime class exists to
            // instance-check against (the class-form check reads a nil global and returns
            // null ALWAYS, #143). Discriminate by the UNDERLYING runtime kind, exactly like
            // `is` does for typeof-discriminated sealed unions.
            if (cls.isValueClass()) {
                valueClassRuntimeKind(cls)?.let { e.putUserData(primitiveKey, it) }
                // A value class over a non-primitive stays a type-only pass-through.
                return
            }
            e.putUserData(SAFE_CAST_CLASS, cls.nativeName() ?: simple)
        }
        if (cls == null) {
            if (safe) warnUncheckedOpaqueSafeCast(e, simple)
        }
    }

    /**
     * An `as?` whose classifier the program never emits (an extern/engine class, or any
     * classpath type with no transpiled artifact) lowers to a type-only pass-through: it can
     * never yield null, and a later member call on a mis-typed value errors at the CALL site —
     * inside a host callback that treats a script error as a veto, that failure is silent.
     * Surfaced as a warning; `@Suppress("UNCHECKED_CAST")` accepts the cast deliberately.
     */
    private fun warnUncheckedOpaqueSafeCast(
        e: org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS,
        simple: String,
    ) {
        val ref = e.right ?: return
        val fqn = KtoxAnalysis.typeFqnOfTypeReference(ref) ?: return
        // A type parameter has no classifier of its own to warn about, and the runtime's own
        // classes — a built-in, a stdlib class, the JDK's behind an alias — are not the opaque
        // classpath shape this warns about.
        if (KtoxAnalysis.isRuntimeOwnedType(ref) != false) return
        if (hasEmittedSymbol(fqn)) return
        if (isUncheckedCastSuppressed(e)) return
        KtoxDiagnostics.warn(
            "ktox: `as? $simple` is a type-only pass-through — `$fqn` has no runtime identity " +
                "in the emitted program, so the safe-cast never yields null and a $simple-specific " +
                "member call on a mis-typed value errors at runtime. Narrow with a test the " +
                "runtime can answer (member probe, identity comparison) or accept the cast with " +
                "@Suppress(\"UNCHECKED_CAST\").\n" +
                "  At: ${KtoxUnsupportedException.locationOf(e)}",
        )
    }

    /** Whether [e] sits under a `@Suppress("UNCHECKED_CAST")` — expression, declaration, or file. */
    private fun isUncheckedCastSuppressed(e: org.jetbrains.kotlin.psi.KtElement): Boolean {
        fun suppresses(entries: List<org.jetbrains.kotlin.psi.KtAnnotationEntry>): Boolean =
            entries.any { ann ->
                ann.shortName?.asString() == "Suppress" &&
                    ann.valueArguments.any {
                        it.getArgumentExpression()?.text?.contains("UNCHECKED_CAST") == true
                    }
            }

        var node: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = e
        while (node != null) {
            if (node is org.jetbrains.kotlin.psi.KtFile) {
                return suppresses(node.annotationEntries)
            }
            if (node is org.jetbrains.kotlin.psi.KtAnnotated && suppresses(node.annotationEntries)) {
                return true
            }
            node = node.parent
        }
        return false
    }

    /**
     * Classifies the REIFIED type argument of `filterIsInstance<T>()` / `filterIsInstanceTo<T>(dst)`:
     * a runtime KIND when only the value's own shape can answer, else the FINAL name of the class
     * record to check against. One decision, resolved once, for every language.
     *
     * This decision used to live in the lua emitter, which threaded `T`'s SOURCE TEXT through as a
     * quoted string; the runtime then answered a SUBTYPE question with an equality on the instance's
     * own registered class name, so every non-primitive `T` matched NOTHING — silently, and cleanly
     * transpiled (pocket2 KTOX-ISSUES #237).
     */
    private fun classifyInstanceFilter(
        call: KtCallExpression,
        source: String,
    ) {
        // A REIFIED type parameter of the enclosing function: its descriptor is that function's hidden parameter.
        reifiedParameterAt(call, call.typeArguments.singleOrNull()?.typeReference?.text ?: KtoxAnalysis.reifiedTypeArgumentFqn(call))?.let {
            call.putUserData(INSTANCE_FILTER_REIFIED, it)
            return
        }
        // The frontend's answer first: a reified argument is not always written down —
        // `filterIsInstanceTo(mutableListOf<Move>())` infers it from the destination.
        val resolved =
            KtoxAnalysis.reifiedTypeArgumentFqn(call)
                ?: call.typeArguments.singleOrNull()?.typeReference?.text
                ?: throw KtoxUnsupportedException.forUnknownReifiedType(call, source)
        val simple = resolved.substringBefore('<').trimEnd('?').trim().substringAfterLast('.')
        // A Char is a one-char STRING in every ktox runtime, which is also the closest thing to a
        // check that exists for it — `primitiveRuntimeKind` leaves it out because `as? Char` is a
        // separate question (a String would pass that guard too).
        val kind = primitiveRuntimeKind(simple) ?: "string".takeIf { simple == "Char" }
        if (kind != null) {
            call.putUserData(INSTANCE_FILTER_KIND, kind)
            return
        }
        val construct = "$source<$simple>()"
        enforceCheckableClassifier(call, construct, simple)
        val cls = resolution.resolveSymbols(simple).filterIsInstance<KtClass>().firstOrNull()
        if (cls != null && cls.isValueClass()) {
            val underlyingKind =
                valueClassRuntimeKind(cls)
                    ?: throw KtoxUnsupportedException.forUncheckableClassifier(
                        call,
                        construct,
                        simple,
                        "a value class erases to its underlying value, and that value is not one the " +
                            "runtime can name a kind for",
                    )
            call.putUserData(INSTANCE_FILTER_KIND, underlyingKind)
            return
        }
        // A classifier no source declaration claims (a classpath type, a stdlib container) names
        // whatever the HOST carries under that name — the same bet `is` makes, so a class the engine
        // defines still answers. The runtime refuses when the name resolves to nothing, so an
        // unhonourable check fails LOUDLY instead of matching nothing.
        call.putUserData(INSTANCE_FILTER_TABLE, cls?.nativeName() ?: simple)
        // An enum's entries are bare values, and so are those of the enums that implement an interface: the filter
        // asks as a check against the type does ([ENUM_TYPE_CHECK], [ENUM_IMPLEMENTORS]).
        call.typeArguments.singleOrNull()?.typeReference?.let { type ->
            val enum = KtoxAnalysis.emittedEnumOfTypeReference(type)
            if (enum != null) {
                call.putUserData(ENUM_TYPE_CHECK, enum)
            } else {
                KtoxAnalysis
                    .enumsBeneathTypeReference(type, resolution.enumsWithSupertypes)
                    .mapNotNull { it.nativeName() ?: it.name }
                    .takeIf { it.isNotEmpty() }
                    ?.let { call.putUserData(ENUM_IMPLEMENTORS, it) }
            }
        }
    }

    /**
     * REJECTS an instance check whose classifier is an INTERFACE the compilation does not emit — a
     * class-level `@NativeName` over a host type, or `external`.
     *
     * A Kotlin interface has no runtime existence of its own: the only thing that can answer "does
     * this value implement it" is the record the transpiler writes onto IMPLEMENTORS, keyed by the
     * emitted interface's name. Suppress the definition and there is no such record, so `is`,
     * `as?` and `filterIsInstance<T>()` all read a name nothing is bound to and answer false / null /
     * nothing — for every value, with a clean transpile. pocket2's units all reported zero moves for
     * a play session that way (KTOX-ISSUES #237).
     *
     * A `contract { returns(true) implies (x is Iface) }` is exempt: a contract block emits no code at
     * all (#39), so its `is` is a COMPILE-TIME implication — and it is the sanctioned narrowing for
     * exactly these extern types, so rejecting it would reject the fix's own escape hatch.
     */
    private fun enforceCheckableClassifier(
        node: KtElement,
        construct: String,
        simple: String,
    ) {
        if (node.isInContractDeclaration()) return
        val cls = resolution.resolveSymbols(simple).filterIsInstance<KtClass>().firstOrNull() ?: return
        if (!cls.isInterface()) return
        val emitsNoDefinition =
            cls.isDefinitionSuppressed() ||
                cls.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.EXTERNAL_KEYWORD)
        if (!emitsNoDefinition) return
        throw KtoxUnsupportedException.forUncheckableClassifier(
            node,
            construct,
            simple,
            "`$simple` is an interface whose definition is not emitted (@NativeName / external)",
        )
    }

    /** The [enforceCheckableClassifier] gate for the two `is` shapes — an expression and a when-branch. */
    private fun enforceCheckableIsPattern(
        node: KtElement,
        typeReference: org.jetbrains.kotlin.psi.KtTypeReference?,
    ) {
        val simple =
            typeReference
                ?.text
                ?.substringBefore('<')
                ?.trimEnd('?')
                ?.trim()
                ?.substringAfterLast('.')
                ?.takeIf { it.isNotEmpty() } ?: return
        enforceCheckableClassifier(node, "is $simple", simple)
    }

    /** Whether [this] sits inside a `kotlin.contracts.contract { … }` block, which emits nothing (#39). */
    private fun KtElement.isInContractDeclaration(): Boolean {
        if (containingKtFile.importDirectives.none {
                it.importedFqName?.asString() == "kotlin.contracts.contract"
            }
        ) {
            return false
        }
        var current: PsiElement? = this
        while (current != null && current !is KtFile) {
            if (current is KtCallExpression &&
                (current.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() == "contract" &&
                current.lambdaArguments.isNotEmpty()
            ) {
                return true
            }
            current = current.parent
        }
        return false
    }

    /** Whether [this] erases to its single underlying value at runtime (`value class` / `@JvmInline`). */
    private fun KtClass.isValueClass(): Boolean =
        hasModifier(org.jetbrains.kotlin.lexer.KtTokens.VALUE_KEYWORD) ||
            annotationEntries.any { it.shortName?.asString() == "JvmInline" }

    /** The runtime kind a value class's instances actually have — its underlying value's — or null. */
    private fun valueClassRuntimeKind(cls: KtClass): String? =
        primitiveRuntimeKind(
            cls.primaryConstructor
                ?.valueParameters
                ?.firstOrNull()
                ?.typeReference
                ?.text
                ?.substringBefore('<')
                ?.trimEnd('?')
                ?.trim(),
        )

    /** The typeof/type() runtime kind for a Kotlin primitive-ish type name, or null. */
    private fun primitiveRuntimeKind(simple: String?): String? =
        when (simple) {
            // A whole-number type is its own kind: a Double is a number too, and `2.5 as? Int` is null.
            "Int", "Long", "Short", "Byte" -> "int"
            "Float", "Double", "Number" -> "number"
            "String", "CharSequence" -> "string"
            "Boolean" -> "boolean"
            else -> null
        }

    /**
     * The IMPOSSIBILITY guarantee for unrenamed emission: when a member CALL on a receiver that
     * roots to an EXTERN SURFACE (a classpath type whose members carry `@NativeName` — the ktox
     * types packages) resolves to no rename, the member must EXIST there UNANNOTATED, or the
     * transpile FAILS — successfully compiled Kotlin proves the member exists, so a miss is a
     * ktox resolution hole that would otherwise ship the source name and be nil at runtime
     * (pocket2 KTOX-ISSUES #62). Source-class receivers, stdlib-lowered calls, unattributable
     * receivers, and extension claims all pass through untouched — their source names are
     * legitimate emissions.
     */
    /**
     * The UNKNOWN-RECEIVER half of the same guarantee, for the one receiver shape that has no other
     * legitimate route: a LOCAL BINDING (lambda parameter, local val, loop variable) whose type
     * nothing could resolve. It is a VALUE, so no type-path or object-name reading of it exists;
     * the compiled Kotlin proves the member exists; and if no source declaration anywhere carries
     * the name, its only possible origin is an extern surface whose rename we just failed to find.
     * Emitting the source name there is nil at runtime — and silently so: this guard's old
     * pass-through is exactly what shipped `u:addNoDraw()`, with the emitted name depending on
     * whether the file happened to import an unrelated extern (#180).
     *
     * Deliberately NOT extended to `this`, to qualified paths (`Clock.System.now()`), or to
     * property chains: those reach the emitters through routes of their own, and an untypeable
     * value receiver is the shape that provably cannot.
     */
    private fun enforceUntypedReceiverCall(
        source: String,
        e: KtQualifiedExpression,
    ) {
        val receiver = e.receiverExpression as? KtNameReferenceExpression ?: return
        if (!receiver.bindsToLocalDeclaration(receiver.getReferencedName())) return
        // A name ANY source declaration claims stays legal: Lua dispatches by name, so a member of
        // an untypeable SOURCE value legitimately emits its own name.
        if (resolution.resolveSymbols(source).isNotEmpty()) return
        throw KtoxUnsupportedException(
            "Member call '$source' on local `${receiver.getReferencedName()}`, whose type is " +
                "UNRESOLVED (${e.containingKtFile.name}: `${e.text.take(120)}` line ${e.kotlinLine()}) " +
                "— no source declaration carries that name, so it can only come from an extern " +
                "surface. Emitting the source name would be nil at runtime.",
        )
    }

    /**
     * The source property whose ACCESSOR this callee is — `setExpanded`/`getExpanded` → the
     * `expanded` declared on [receiverFqn] with a custom getter or setter body — or null.
     *
     * A custom-accessor property emits as `getX()`/`setX(v)` METHODS, never as an ES6 accessor or a
     * lua field, so a cross-declaration read or write lowers to one of those names. Nothing in the
     * classpath carries it (the accessor is source), which is why an extern-rooted receiver made the
     * member check declare a resolution hole (#233).
     */
    private fun sourceAccessorProperty(
        callee: String,
        receiverFqn: String?,
    ): KtProperty? {
        val bare =
            when {
                callee.length > 3 && callee.startsWith("get") -> callee.removePrefix("get")
                callee.length > 3 && callee.startsWith("set") -> callee.removePrefix("set")
                else -> return null
            }.replaceFirstChar { it.lowercaseChar() }
        val property = resolution.resolveSymbolForReceiver(bare, receiverFqn) as? KtProperty ?: return null
        // Only a CUSTOM accessor emits as a method; a plain field keeps its name and would have
        // resolved as itself, so a `getFoo` beside a plain `foo` is not this shape.
        if (property.receiverTypeReference != null) return null
        val hasAccessorBody =
            property.getter?.bodyExpression != null || property.setter?.bodyExpression != null
        return property.takeIf { hasAccessorBody }
    }

    /**
     * The IMPLICIT-`this` half of the same guarantee: a BARE call inside a class that inherits the
     * callee from its classpath (extern) supertype root, where the rename resolved to NOTHING. The
     * Kotlin compiled, so the member exists; the emitters render the implicit receiver either way,
     * so the source name would ship as a live nil method — silently, which is exactly how 22
     * panorama call sites shipped `this.setHasClass(...)` for an engine `SetHasClass` (#182).
     *
     * A member the root declares WITHOUT `@NativeName` keeps its own name legitimately, so only an
     * all-`@NativeName` name set is a failure.
     */
    private fun enforceBareExternCall(
        call: KtCallExpression,
        source: String,
        owner: KtClassOrObject?,
    ) {
        // A call the frontend bound to a program declaration is named by its descriptor and has
        // no rename to lose; the reflected surface walks serve a call it did not bind.
        if (boundToProgramDeclaration(call)) return
        if (localCallableShadows(call, source)) return
        enforceBareSourceExternCall(call, source)
        if (owner == null) return
        val root = resolution.implicitThisExternRoot(owner, source, call.valueArguments.size) ?: return
        val cls = forNameOrPropertyType(root) ?: return
        val named =
            (runCatching { cls.methods }.getOrNull() ?: return)
                .filter { it.name == source || it.name.startsWith("$source-") }
        fun hasNativeName(m: java.lang.reflect.Method): Boolean =
            m.annotations.any { it.annotationClass.java.name.endsWith(".NativeName") }
        if (named.isEmpty() || !named.all(::hasNativeName)) return
        throw KtoxUnsupportedException(
            "Bare call '$source' on the implicit `this` of '${owner.name}' binds a member inherited " +
                "from extern '$root', which carries @NativeName — but the rename did not resolve " +
                "(${call.containingKtFile.name} line ${call.kotlinLine()}). A ktox resolution hole; " +
                "emitting the source name would be nil at runtime.",
        )
    }

    /**
     * The SOURCE-declaration half: a bare call whose only visible declarations are top-level
     * functions that ALL carry `@NativeName`, where the rename still resolved to nothing. Overload
     * selection can drop a resolved symbol for reasons that have nothing to do with the rename —
     * a function-typed parameter read as an arg mismatch (#187) — and the emitters then ship the
     * source name as a nil global, silently, which is how the timer pump died.
     *
     * An unannotated same-named declaration anywhere means the bare name is legitimately callable,
     * so only an all-`@NativeName` set is a failure.
     */
    private fun enforceBareSourceExternCall(
        call: KtCallExpression,
        source: String,
    ) {
        val candidates = resolution.resolveSymbols(source).filterIsInstance<KtNamedFunction>()
        if (candidates.isEmpty()) return
        if (!candidates.all { it.containingClassOrObject == null && it.receiverTypeReference == null }) return
        if (!candidates.all { it.declaredNativeName() != null }) return
        throw KtoxUnsupportedException(
            "Bare call '$source' (${call.containingKtFile.name} line ${call.kotlinLine()}) resolves only " +
                "to top-level @NativeName declarations, but the rename did not resolve. A ktox " +
                "resolution hole; emitting the source name would be nil at runtime.",
        )
    }

    private fun enforceExternCallResolution(
        call: KtCallExpression,
        source: String,
        e: KtQualifiedExpression,
        owner: KtClassOrObject?,
    ) {
        // A call the frontend bound to a program declaration is named by its descriptor and has
        // no rename to lose; the reflected surface walk serves a call it did not bind.
        if (boundToProgramDeclaration(call)) return
        val receiverFqn =
            resolution.getReceiverFqn(e.receiverExpression, owner)
                ?: return enforceUntypedReceiverCall(source, e)
        // A SOURCE symbol scoped to the receiver's type claims the call — a plain member of a
        // source class emits by its own name, legitimately (`mod.tick()` on a smart-cast
        // source modifier).
        if (resolution.resolveSymbolForReceiver(source, receiverFqn) != null) return
        val effectiveFqn =
            if (forNameOrPropertyType(receiverFqn) == null) {
                resolution.classpathSupertypeRoot(receiverFqn) ?: return
            } else {
                receiverFqn
            }
        val cls = forNameOrPropertyType(effectiveFqn) ?: return
        // Only extern SURFACES: at least one member carries @NativeName. Ordinary classpath
        // libraries (kotlin stdlib etc.) keep their names by design.
        val methods = runCatching { cls.methods }.getOrNull() ?: return
        fun hasNativeName(m: java.lang.reflect.Method): Boolean =
            m.annotations.any { it.annotationClass.java.name.endsWith(".NativeName") }
        if (methods.none(::hasNativeName)) return
        // A visible SOURCE extension function claims the call — legitimate source dispatch.
        if (resolution
                .resolveSymbols(source)
                .filterIsInstance<KtNamedFunction>()
                .any { it.receiverTypeReference != null }
        ) {
            return
        }
        // A callee that IS some member's @NativeName VALUE is lowering OUTPUT (accessor and
        // rename rewrites synthesize final-name calls in the tree) — already correct.
        fun nativeNameValue(m: java.lang.reflect.Method): String? =
            m.annotations
                .firstOrNull { it.annotationClass.java.name.endsWith(".NativeName") }
                ?.let { anno ->
                    runCatching { anno.javaClass.getMethod("value").invoke(anno) as? String }.getOrNull()
                }
        if (methods.any { nativeNameValue(it)?.removeSuffix("()") == source }) return
        // Likewise for a SOURCE property's accessor: `X.expanded = v` on a declaration that owns
        // `var expanded get() … set(v) …` lowers to `X.setExpanded(v)`, and that name exists on
        // nothing but the emitted accessor — the classpath root the object EXTENDS certainly does
        // not carry it. Looking `setExpanded` up as a member finds nothing and the guard called it a
        // resolution hole (KTOX-ISSUES #233). Ask instead whether it is the accessor name of a
        // property the receiver's own source type declares with a custom accessor.
        if (sourceAccessorProperty(source, receiverFqn) != null) return
        val named = methods.filter { it.name == source || it.name.startsWith("$source-") }
        if (named.isEmpty()) {
            throw KtoxUnsupportedException(
                "Member call '$source' on extern type '$effectiveFqn' resolved to NOTHING " +
                    "(${call.containingKtFile.name}: `${e.text.take(120)}`, receiver " +
                    "`${e.receiverExpression.text.take(60)}` line ${e.kotlinLine()}, " +
                    "narrowed=${resolution.narrowedTypeNameOf(e.receiverExpression)}, " +
                    "stamp=${e.receiverExpression.getUserData(RETURN_TYPE_FQN)}). " +
                    "The Kotlin compiled, so the member exists — " +
                    "this is a ktox resolution hole; emitting the source name would be nil at runtime.",
            )
        }
        if (named.all(::hasNativeName)) {
            throw KtoxUnsupportedException(
                "Member call '$source' on extern type '$effectiveFqn' carries @NativeName but the " +
                    "rename did not resolve (${call.containingKtFile.name}) — a ktox resolution hole; " +
                    "emitting the source name would be nil at runtime.",
            )
        }
        // The member exists unannotated on the extern surface — the source name IS its name.
    }

    /**
     * `panel.loadLayoutSnippet(UnitCardContents::class)` → `panel.loadLayoutSnippet("UnitCardContents")`
     * (pocket2 KTOX-ISSUES #231): a `::class` LITERAL argument bound to a `KClass` parameter that a
     * NATIVE (`@NativeName`) member of the receiver's classpath type DECLARES lowers to the class's
     * registered simple-name STRING LITERAL — the engine API takes the registered name (the same
     * simple name the panorama snippet auto-injection registers and Lua's `__ktox_class_name`
     * carries), and a class reference would reach it otherwise (`Foo::class` lowers to the class
     * reference everywhere else). Runs BEFORE the callee rename so the lowered tree is EXACTLY the
     * string-form tree and every emitter renders the two forms identically.
     *
     * A Kotlin-semantics decision, owned here: which overloads exist and what a KClass argument can
     * mean to a native binding is target-independent; emitters only ever see the finished string
     * literal. Library EXTENSIONS taking KClass (the ktox-dota-lib family) are never rewritten —
     * [KtoxResolution.nativeMemberKClassLiteralArgPositions] only matches members that declare
     * `KClass` at the literal's position AND carry `@NativeName` themselves.
     */
    private fun rewriteNativeKClassLiteralArgs(
        call: KtCallExpression,
        funcName: String,
        receiverExpr: KtExpression?,
        owner: KtClassOrObject?,
    ) {
        val args = call.valueArguments
        if (args.none { it.getArgumentExpression() is KtClassLiteralExpression }) return
        val positions =
            KtoxTiming.count("lower.nativeKClassLiteralArgs") {
                resolution.nativeMemberKClassLiteralArgPositions(funcName, receiverExpr, args, owner)
            }
        for (i in positions) {
            val literal = args[i].getArgumentExpression() as? KtClassLiteralExpression ?: continue
            val simple =
                literal.receiverExpression
                    ?.text
                    ?.substringBefore('<')
                    ?.substringAfterLast('.')
                    ?.trim()
            if (simple.isNullOrEmpty()) continue
            literal.replace(factory.createExpression("\"$simple\""))
        }
    }

    /**
     * Whether [receiverExpr] is a bare reference to a local or property whose value IS an object
     * literal declaring [member] in its own body — the one receiver shape whose members exist in
     * the tree but in NO symbol index, because the type is anonymous.
     */
    private fun receiverBoundToObjectLiteralMember(
        receiverExpr: KtExpression?,
        member: String,
    ): Boolean {
        val name = (receiverExpr as? KtNameReferenceExpression)?.getReferencedName() ?: return false
        var scope: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = receiverExpr.parent
        while (scope != null) {
            val declarations =
                when (scope) {
                    is KtBlockExpression -> scope.statements.filterIsInstance<KtProperty>()
                    is org.jetbrains.kotlin.psi.KtClassBody -> scope.declarations.filterIsInstance<KtProperty>()
                    is KtFile -> scope.declarations.filterIsInstance<KtProperty>()
                    else -> emptyList()
                }
            val bound = declarations.firstOrNull { it.name == name }
            if (bound != null) {
                val literal =
                    org.jetbrains.kotlin.psi.KtPsiUtil.deparenthesize(bound.initializer)
                        as? org.jetbrains.kotlin.psi.KtObjectLiteralExpression ?: return false
                return literal.objectDeclaration.declarations.any {
                    (it as? org.jetbrains.kotlin.psi.KtNamedDeclaration)?.name == member
                }
            }
            scope = scope.parent
        }
        return false
    }

    /**
     * Renames a call to a top-level EXTENSION whose name is declared several times — overloads on
     * one receiver, or the same name on unrelated receivers — onto the one free function the
     * receiver's type and the call's arguments select. Returns true when it did.
     *
     * Both halves were previously routed by NAME in the emitters, which cannot express either:
     * overloads collapsed onto one entry and silently overwrote each other, and a name declared on
     * several receivers refused the call unless the author annotated the receiver variable. Core
     * knows the receiver's type — including a lambda parameter's, which comes from the collection —
     * so it decides here and the emitters render the result.
     *
     * A tie is left to the existing path, which refuses loudly: a receiver that genuinely cannot be
     * told apart is still an error, not a guess.
     */
    private fun rewriteAmbiguousExtensionCall(
        e: KtQualifiedExpression,
        call: KtCallExpression,
        calleeRef: KtNameReferenceExpression,
        source: String,
        owner: KtClassOrObject?,
    ): Boolean {
        // A member's accessor a property read was rewritten to is that member's (MEMBER_ACCESSOR_CALL).
        if (call.getUserData(MEMBER_ACCESSOR_CALL) == true) return false
        val callee = call.getUserData(RESOLVED_CALLEE)
        // A callee the frontend bound to anything but an extension — a member beside a same-named
        // extension, a runtime-owned member — takes no extension face, whatever the by-type
        // arbitration would pick among the declarations of the name.
        if (callee != null && !callee.isExtension) return false
        val target =
            if (callee != null) {
                // The frontend's own declaration, when it is a top-level SOURCE extension; a
                // classpath one has no declaration here and takes its descriptor's emission
                // below. The by-type arbitration over every declaration of the name answered for
                // a bound classpath callee before — and picked among the SOURCE set, an unrelated
                // same-named extension included, with no suffix: `QuestModule_decorate(m, 1)`, a
                // name nobody emits.
                callee.declaration?.takeIf { it.receiverTypeReference != null && it.parent is KtFile }
            } else {
                // No binding (an un-analyzed tree): the by-type arbitration among the program's
                // top-level extensions of the name. NOT `?: return false` on the receiver:
                // overloads that share ONE receiver type are chosen by their ARGUMENTS, and an
                // unattributable receiver (a safe-call temp, a lambda parameter) takes nothing away
                // from that. Bailing here left the call renamed to the UNSUFFIXED free name — a
                // global no declaration ever emits.
                resolution.extensionCallTarget(
                    source,
                    resolution.getReceiverFqn(e.receiverExpression, owner),
                    resolution.argumentTypeFqns(call.valueArguments, owner),
                )
            }
        // A BINDING (`@NativeName("GetHealth") fun Npc.health(): Int = externalSource()`) emits no
        // free function: its call is the engine's own method on the receiver, which the rename
        // resolution writes. Renamed onto the free face it would have had, it called a nil global.
        if (target?.isExternalBinding() == true) return false
        if (target == null) {
            // A CLASSPATH extension the frontend bound: its free face is its descriptor's
            // ([ExtensionEmission]) — the receiver base and the overload suffix its declaration
            // emitted under. The emitters route the name through their jar-extension maps and
            // append the stamped suffix, exactly as they do for a source overload; without the
            // stamp an overload set on one receiver reached the unsuffixed name nobody emits.
            val emission = callee?.extensionEmission ?: return false
            if (emission.suffix.isNotEmpty()) call.putUserData(CALL_EXTENSION_OVERLOAD_SUFFIX, emission.suffix)
            call.putUserData(CALL_EXTENSION_RECEIVER_BASE, emission.receiverBase)
            return false
        }
        // The chosen overload's SUFFIX and receiver, whatever the prefix: a language that composes
        // its own free-face names (JS) needs both, and a PRIMITIVE receiver — whose prefix is each
        // language's own — is routed by name and takes the suffix from here.
        val suffix = resolution.extensionOverloadSuffix(target)
        if (suffix.isNotEmpty()) call.putUserData(CALL_EXTENSION_OVERLOAD_SUFFIX, suffix)
        target.extensionReceiverBaseName()?.let { call.putUserData(CALL_EXTENSION_RECEIVER_BASE, it) }
        val free = resolution.extensionFreeNameOf(target, sourceClassResolver) ?: return false
        call.putUserData(SOURCE_CALLEE_NAME, source)
        calleeRef.replace(factory.createSimpleName(free))
        e.putUserData(FREE_FUNCTION_CALL, true)
        return true
    }

    /**
     * Renames a call to a member the receiver's extern interface leaves UNBOUND onto the engine
     * method an extern SUB-interface binds it to, returning true when it did.
     *
     * The property half is [KtoxResolution.resolveMemberPropertyAccess]'s; this is the method half,
     * and it must arbitrate OVERLOADS, because overloads of one name bind to DIFFERENT engine
     * methods — `getMove(Int)` to GetAbilityByIndex and `getMove(String)` to FindAbilityByName. Only
     * the call site knows which one it resolved, so the binding is chosen per SIGNATURE here rather
     * than emitted once per name: one free function could not carry both.
     */
    private fun rewriteExternSubInterfaceBoundCall(
        e: KtQualifiedExpression,
        call: KtCallExpression,
        calleeRef: KtNameReferenceExpression,
        source: String,
        owner: KtClassOrObject?,
    ): Boolean {
        val receiverFqn = resolution.getReceiverFqn(e.receiverExpression, owner) ?: return false
        val iface = resolution.externInterfaceForReceiver(receiverFqn) ?: return false
        val resolved = resolution.resolveSymbolForReceiver(source, receiverFqn) as? KtNamedFunction ?: return false
        if (resolved.getUserData(KtoxResolution.CLASSPATH_ORIGIN) != null) return false
        if ((resolved.containingClassOrObject as? KtClass)?.isInterface() != true) return false
        // A member that names ITSELF is already answered; only an unbound one looks down.
        if (resolved.nativeName() != null) return false
        if (resolved.bodyExpression != null && !resolved.isExternalBinding()) return false
        val argTypeFqns = resolution.argumentTypeFqns(call.valueArguments, owner)
        val answer =
            resolution.externSubInterfaceAnswer(iface, source, null, call) { candidate ->
                (candidate as? KtNamedFunction)?.let { resolution.functionArgumentRank(it, argTypeFqns) }
            } ?: return false
        call.putUserData(SOURCE_CALLEE_NAME, source)
        calleeRef.replace(factory.createSimpleName(answer.name))
        if (answer is ExternSubInterfaceAnswer.FreeFunction) {
            // The body lives on the sub-interface, which emits it as a free function taking the
            // receiver — and the caller's file names that interface nowhere, so it also owes the
            // require the scan cannot infer.
            e.putUserData(FREE_FUNCTION_CALL, true)
            call.containingKtFile.requireExternOwner(answer.owner)
        }
        return true
    }

    /**
     * Routes a call to a default-bodied member of an EXTERN interface through that interface's FREE
     * function (`DotaPocketMove_describe(a, "move ")`), returning true when it did.
     *
     * The property face of the same guarantee lives in [KtoxResolution.resolveMemberPropertyAccess];
     * this is the method face, and the reason is identical. An extern interface emits no table, so
     * the member exists only on handles whose class ktox emitted — `handle:describe(…)` is a call to
     * nil on every other one, which lua answers by doing nothing and returning nothing.
     */
    private fun rewriteExternInterfaceDefaultCall(
        e: KtQualifiedExpression,
        call: KtCallExpression,
        calleeRef: KtNameReferenceExpression,
        source: String,
        owner: KtClassOrObject?,
    ): Boolean {
        val receiverFqn = resolution.getReceiverFqn(e.receiverExpression, owner) ?: return false
        val iface = resolution.externInterfaceForReceiver(receiverFqn) ?: return false
        val resolved = resolution.resolveSymbolForReceiver(source, receiverFqn) as? KtNamedFunction ?: return false
        if (resolved.getUserData(KtoxResolution.CLASSPATH_ORIGIN) != null) return false
        if ((resolved.containingClassOrObject as? KtClass)?.isInterface() != true) return false
        if (!resolved.isOwnInterfaceDefault()) return false
        call.putUserData(SOURCE_CALLEE_NAME, source)
        calleeRef.replace(factory.createSimpleName(externInterfaceDefaultFreeName(iface, source)))
        e.putUserData(FREE_FUNCTION_CALL, true)
        return true
    }

    private fun rewriteSelectorCallee(
        e: KtQualifiedExpression,
        owner: KtClassOrObject?,
    ) {
        val call = e.selectorExpression as? KtCallExpression ?: return
        val calleeRef = call.calleeExpression as? KtNameReferenceExpression ?: return
        val source = calleeRef.getReferencedName()
        // A member call the lowering itself built against a class it has already typed is settled.
        // Everything below classifies by NAME against a resolvable receiver, and neither applies:
        // the receiver is synthesized, so the stdlib pass would claim the name and the extern-call
        // enforcement would call the (compiler-SYNTHESIZED, hence unresolvable) member a hole.
        if (call.getUserData(DECLARED_MEMBER_CALL) == true) return
        // Ahead of the renames that settle a call: a safe call renamed onto a free face
        // (`u?.isWounded()`, an enum member's `p?.holds(3)`) still returns a Boolean its nil guard
        // must not turn from false into nil.
        if (e is KtSafeQualifiedExpression) classifyBooleanResult(e, call, source, owner)
        if (rewriteEnumMemberCall(e, call, calleeRef, source)) return
        if (rewriteExternSubInterfaceBoundCall(e, call, calleeRef, source, owner)) return
        if (rewriteAmbiguousExtensionCall(e, call, calleeRef, source, owner)) return
        if (rewriteExternInterfaceDefaultCall(e, call, calleeRef, source, owner)) return
        // BEFORE the rename resolution, so the resolved tree is exactly the string-form tree (#231).
        rewriteNativeKClassLiteralArgs(call, source, e.receiverExpression, owner)
        // A call the frontend bound to a PROGRAM declaration takes that descriptor's route and
        // enters none of the by-name passes below: a member's emitted name (`s:let(2)` on a
        // class whose uncontested member carries the stdlib's name — the stdlib classification
        // claimed it, `ktox_let(s, 2)`, because no SOURCE symbol answered for a compiled
        // receiver), an extension's own `@NativeName` (its free face is already on the tree or
        // stamped, by [rewriteAmbiguousExtensionCall]), a package-qualified top-level function's
        // own name. The scope-function, function-property, invoke, stdlib and extern-surface
        // classifications each decide by what else shares the name; they serve a call the
        // frontend did not bind, or bound to the runtime's own.
        val callee = call.getUserData(RESOLVED_CALLEE)
        if (callee != null && callee.isProgramDeclaration) {
            // The callee identifier of a call THROUGH A VALUE (`h.handle(5)`, the property's class
            // declaring `operator fun invoke`) names the VALUE, and the invoke's route is
            // [OPERATOR_INVOKE_CALL]: nothing to rename.
            val throughValue = call.getUserData(IMPLICIT_RECEIVER_BINDING)?.throughValue == true
            val emitted =
                when {
                    throughValue -> null
                    callee.isBoundMember -> callee.memberEmission?.name
                    callee.isExtension -> callee.nativeName
                    else -> callee.topLevelEmission
                }
            if (emitted != null) renameBoundCallee(call, calleeRef, source, emitted)
            return
        }
        refuseJdkComparatorMember(call, calleeRef, source)
        classifyScopeFunction(call, source, e.receiverExpression, owner)
        classifyFunctionPropertyCall(call, source, e.receiverExpression, owner)
        classifyExplicitInvoke(call, source, e.receiverExpression)
        // The by-name resolution, for a call the frontend did not bind or bound to a member of
        // the runtime's own: a JDK member's `@NativeName`-less name stands, an extern surface's
        // rename is looked up on the compiled class.
        val final =
            resolution.resolveCallNativeName(
                source,
                e.receiverExpression,
                call.valueArguments,
                owner,
                // The FRONTEND already chose between a member and a same-named extension. When it says
                // MEMBER, an extension candidate must not be allowed to stand in for it: the arg-type
                // arbitration in the resolver has nothing to discriminate on when the extension takes
                // the member's exact parameters, so it took the extension, found no @NativeName on it,
                // and shipped the SOURCE name — neither the extension's free face nor the member's
                // engine name, and a method the receiver does not have.
                frontendResolvedToMember = callee?.isExtension == false,
            )
        if (final == null) {
            // A receiver bound to an object EXPRESSION has an anonymous type no index carries, so
            // neither classifier below can see its members: the stdlib pass hijacked `x.add(1)` on
            // `val x = object { fun add(…) }` into the collection lowering (a boolean answer), and
            // the extern enforcement failed the build on any member name no NAMED declaration
            // shares. The declaration is right there in the tree — its member call is settled.
            if (receiverBoundToObjectLiteralMember(e.receiverExpression, source)) {
                call.putUserData(DECLARED_MEMBER_CALL, true)
                return
            }
            classifyStdlibSelectorCall(call, source, e.receiverExpression, owner)
            // Only once the call is KNOWN to be the stdlib's: a user function of the same name owns
            // its own type argument.
            if (call.getUserData(STDLIB_ELIGIBLE) == true && source in KotlinMetadata.INSTANCE_FILTERS) {
                KtoxTiming.count("lower.classifyInstanceFilter") { classifyInstanceFilter(call, source) }
            }
            // Gated on the same classification, and for the same reason: a user `fun Foo.coerceIn(…)`
            // is that function, not kotlin.ranges'.
            if (call.getUserData(STDLIB_ELIGIBLE) == true) {
                KtoxTiming.count("lower.classifyCoerceCall") {
                    classifyCoerceCall(call, source, e.receiverExpression, owner)
                }
            }
            if (call.getUserData(STDLIB_ELIGIBLE) != true &&
                call.getUserData(DECLARED_MEMBER_CALL) != true
            ) {
                enforceExternCallResolution(call, source, e, owner)
            }
            return
        }
        if (final == source) return
        // Dotted / call-form names can't be identifier leaves — structural increment handles them.
        if (final.any { it == '.' || it == '(' || it == ')' }) return
        call.putUserData(SOURCE_CALLEE_NAME, source)
        val identifier =
            if (final.first().let { it.isLetter() || it == '_' } &&
                final.all { it.isLetterOrDigit() || it == '_' }
            ) {
                final
            } else {
                // Backtick-quoted identifier for hostile-but-legal names (e.g. `$`-names).
                "`$final`"
            }
        calleeRef.replace(factory.createSimpleName(identifier))
    }
}

/**
 * Payload of [KtoxLoweringPass.EXTERNAL_DATA_LITERAL]: the constructed class's [fqn] (for the
 * language's own transpiled-artifact lookup) and the literal [keys], one per call argument in
 * argument order.
 */
data class ExternalDataLiteral(
    val fqn: String,
    val keys: List<String>,
)

/**
 * Payload of [KtoxLoweringPass.NUMERIC_RANGE_LOOP]: everything a counted loop needs, decided ONCE.
 *
 * [start], [end] and [step] are read from the LIVE tree at emission — the stamp holds the range
 * BINARY (and the `step` binary when present), never the bound nodes themselves. The stamp is
 * written BEFORE the walker lowers the loop's subtree (the stepped-range-value rejection keys on
 * its presence), so a bound the lowering then rewrites (`slotCount` → `this.slotCount` inside an
 * extension body) would leave a captured node DETACHED and render the un-lowered original (#262).
 * [endExclusive] is true for `until` / `..<`; [descending] for `downTo`, whose [step] counts DOWN.
 * A null [step] is Kotlin's implicit 1.
 */
class NumericRangeLoop(
    private val bounds: KtBinaryExpression,
    private val stepBinary: KtBinaryExpression? = null,
    val endExclusive: Boolean,
    val descending: Boolean,
) {
    val start: KtExpression get() = requireNotNull(bounds.left) { "range binary lost its left bound" }
    val end: KtExpression get() = requireNotNull(bounds.right) { "range binary lost its right bound" }
    val step: KtExpression? get() = stepBinary?.right

    /** This decomposition with [stepBinary]'s right side as its stride — the `step` infix's binary. */
    fun withStep(stepBinary: KtBinaryExpression): NumericRangeLoop =
        NumericRangeLoop(bounds, stepBinary, endExclusive, descending)
}

/**
 * Payload of [KtoxLoweringPass.LOOP_JUMP_TARGET]: the loop's [id], unique within its file, and which
 * labelled jumps from nested loops reach it.
 */
class LoopJumpTarget(
    val id: Int,
    val breaks: Boolean,
    val continues: Boolean,
)

/** Which jump a non-local exit performs where it lands. */
enum class JumpKind { RETURN, BREAK, CONTINUE }

/**
 * Payload of [KtoxLoweringPass.NON_LOCAL_EXIT]: the [NonLocalExitTarget.id] of what the jump leaves, its
 * [kind], and [valueTypeText] — the type a returning exit carries, as its target declares it; null for
 * `Unit` or when unknown.
 */
class NonLocalExit(
    val targetId: Int,
    val kind: JumpKind,
    val valueTypeText: String?,
)

/**
 * Payload of [KtoxLoweringPass.NON_LOCAL_EXIT_TARGET]: [id] names the body's token and is unique within its
 * file, [kinds] are the exits that reach it, and [valueTypeText] is the type a returning one carries (null
 * for `Unit` or when unknown).
 */
class NonLocalExitTarget(
    val id: Int,
    val kinds: Set<JumpKind>,
    val valueTypeText: String?,
)

/**
 * A [KtoxLoweringPass.NULL_BOUNDARY] stamp: which way the boundary is crossed ([kind], one of `asserts`, `seeks`,
 * `hands`) and the Kotlin type of the expression it is on, as the warning names it.
 */
data class NullBoundary(
    val kind: String,
    val type: String,
)
/** A top-level declaration a wildcard import brings in — see [KtoxLoweringPass.WILDCARD_IMPORT_TARGETS]. */
data class WildcardImportTarget(
    /** The declaration's fully qualified name. */
    val fqn: String,
    /** The declaring file's base name without its extension, which is what its module is named after. */
    val fileName: String,
)

