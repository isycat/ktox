package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.KtoxAnalysis
import com.isycat.ktox.core.resolvesToCollectionType
import com.isycat.ktox.core.resolveElementComparerClass
import com.isycat.ktox.core.resolveKeyComparerClass
import com.isycat.ktox.core.resolveSelectorComparerClass
import com.isycat.ktox.core.BaseTranspilerWriter
import com.isycat.ktox.core.isDiscardedStatement
import com.isycat.ktox.core.isLazyDelegate
import com.isycat.ktox.core.isMapViewRead
import com.isycat.ktox.core.ThisRebinding
import com.isycat.ktox.core.rebindsThis
import com.isycat.ktox.core.thisRebinding
import com.isycat.ktox.core.rejectMapViewMutation
import com.isycat.ktox.core.tupleComponentIndex
import com.isycat.ktox.core.Inline
import com.isycat.ktox.core.asElvisWithJump
import com.isycat.ktox.core.KtArgumentReorderer
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.withValueStamps
import com.isycat.ktox.core.KtWhenTranspiler
import com.isycat.ktox.core.KtoxUnsupportedException
import com.isycat.ktox.core.PropertyAccessInfo
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.kotlinLine
import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtoxLoweringPass
import com.isycat.ktox.core.KtoxResolution
import com.isycat.ktox.core.charMember
import com.isycat.ktox.core.hasCharSequenceReceiver
import com.isycat.ktox.core.isFirstArgRegex
import com.isycat.ktox.core.isScopeFunctionCall
import com.isycat.ktox.core.isReturnTarget
import com.isycat.ktox.core.takesImplicitIt
import com.isycat.ktox.core.JumpKind
import com.isycat.ktox.core.NonLocalExitTarget
import com.isycat.ktox.core.engineMember
import com.isycat.ktox.core.stdlibArgument
import com.isycat.ktox.core.stdlibVarargArguments
import com.isycat.ktox.core.groupingOp
import com.isycat.ktox.core.stringElementOp
import com.isycat.ktox.core.stringSurfaceRejection
import com.isycat.ktox.core.implementedSourceInterfaceNames
import com.isycat.ktox.core.inheritsAnything
import com.isycat.ktox.core.isDefinitionSuppressed
import com.isycat.ktox.core.boundClasspathExtension
import com.isycat.ktox.core.boundToStandardLibrary
import com.isycat.ktox.core.isLocalInvokeCall
import com.isycat.ktox.core.isStdlibEligibleCall
import com.isycat.ktox.core.isUnloweredStandardLibraryCall
import com.isycat.ktox.core.isStdlibEligibleMember
import com.isycat.ktox.core.memberAliases
import com.isycat.ktox.core.objectExpressionMemberName
import com.isycat.ktox.core.replaceReferencesWithLiteral
import com.isycat.ktox.core.validateObjectExpressionMembers
import com.isycat.ktox.core.referenceExtensionReceiverFqn
import com.isycat.ktox.core.sourceCalleeName
import com.isycat.ktox.core.resolveArrayReceiverType
import com.isycat.ktox.core.isLocalVariableName
import com.isycat.ktox.core.resolveLocalVariableType
import com.isycat.ktox.core.resolvesToMapType
import com.isycat.ktox.core.resolvesToSetType
import com.isycat.ktox.core.declaredNativeName
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.com.intellij.psi.tree.IElementType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtBlockStringTemplateEntry
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtCatchClause
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassLiteralExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtContinueExpression
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtDoWhileExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtEscapeStringTemplateEntry
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtIsExpression
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtObjectLiteralExpression
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPostfixExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtSimpleNameStringTemplateEntry
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.KtWhileExpression

/**
 * Every method a collection call can land on WITHOUT a lowering: `Array.prototype`'s own, plus
 * `KtoxSequence`'s, which names its operations after Array's on purpose so one emitted method call
 * serves a list and a lazy sequence alike.
 *
 * Read from the shipped runtime rather than re-listed here, so adding an operation to
 * `ktox_sequence.js` is all it takes for calls to it to be accepted — and so a name that is in
 * NEITHER can be rejected at transpile time instead of throwing in a VM (#198).
 */
/**
 * What `Array.prototype` actually carries. A `List`/`MutableList` lowers to a bare JS array, so
 * this — and NOT the union with [sequenceMethods] — is what a list receiver may be handed
 * verbatim.
 */
private val arrayMethods: Set<String> =
    setOf(
        "at", "concat", "copyWithin", "entries", "every", "fill", "filter", "find", "findIndex",
        "findLast", "findLastIndex", "flat", "flatMap", "forEach", "includes", "indexOf", "join",
        "keys", "lastIndexOf", "map", "pop", "push", "reduce", "reduceRight", "reverse", "shift",
        "slice", "some", "sort", "splice", "toString", "unshift", "values",
    )

/** The fold/reduce members KtoxSequence carries under their Kotlin names, with Kotlin's parameter order. */
private val sequenceFolds: Set<String> = setOf("fold", "reduce", "reduceOrNull", "runningFold", "scan", "runningReduce")

/**
 * A member of the fold/reduce family over the JS array [elements], as an arrow IIFE that takes the array, the [seed]
 * (for the seeded members) and the [operation] once each, in that order. The operation is called in Kotlin's parameter
 * order: the index first when there is one, and on a right fold the element BEFORE the accumulator.
 */
private fun foldFamily(
    name: String,
    elements: String,
    seed: String?,
    operation: String,
): String {
    val indexed = "Indexed" in name
    val right = name.startsWith("foldRight") || name.startsWith("reduceRight")
    val running = name.startsWith("running") || name.startsWith("scan")
    val step =
        when {
            right && indexed -> "__f(__i, __a[__i], __acc)"
            right -> "__f(__a[__i], __acc)"
            indexed -> "__f(__i, __acc, __a[__i])"
            else -> "__f(__acc, __a[__i])"
        }
    val first = if (right) "__a.length - 1" else "0"
    val afterFirst = if (right) "__a.length - 2" else "1"
    val onEmpty =
        when {
            running -> "return [];"
            name.endsWith("OrNull") -> "return null;"
            // Kotlin's reduce on an empty collection is an UnsupportedOperationException, not a bare Error:
            // a clause naming it has to take it.
            else -> "throw ${ktoxExceptionValue("UnsupportedOperationException", "\"Empty collection can't be reduced.\"")};"
        }
    val start =
        if (seed != null) {
            "let __acc = __s; const __from = $first;"
        } else {
            "if (__a.length === 0) $onEmpty let __acc = __a[$first]; const __from = $afterFirst;"
        }
    val loop = if (right) "for (let __i = __from; __i >= 0; __i--)" else "for (let __i = __from; __i < __a.length; __i++)"
    val body =
        if (running) {
            "$start const __r = [__acc]; $loop __r.push(__acc = $step); return __r;"
        } else {
            "$start $loop __acc = $step; return __acc;"
        }
    return if (seed != null) {
        "((__a, __s, __f) => { $body })($elements, $seed, $operation)"
    } else {
        "((__a, __f) => { $body })($elements, $operation)"
    }
}

/**
 * What `Set.prototype` and `Map.prototype` actually carry.
 *
 * The unlowered-member guard checked every receiver against [arrayMethods], even a Set or a Map — so
 * every Set-missing name (`push`, `slice`, `indexOf`, `flatMap`, `includes`) and every Map-missing
 * one (`filter`, `map`, `some`, `every`, `reduce`) PASSED the build and threw at first use. "Some
 * runtime type has this method" is not the question; "THIS receiver has it" is.
 */
private val setMethods: Set<String> =
    setOf("add", "clear", "delete", "entries", "forEach", "has", "keys", "values")

/**
 * What `String.prototype` actually carries — the only names a Kotlin String receiver may be handed
 * verbatim, since a Kotlin String IS a bare JS string.
 *
 * Kotlin's `padStart`/`padEnd`/`repeat`/`trim`/`startsWith`/`endsWith`/`indexOf`/`split`/`substring`
 * are on this list on purpose: JS spells them the same way with the same meaning for the overloads
 * core lets through, so passthrough IS their lowering. The overloads where the two DISAGREE (an
 * `ignoreCase` flag, a `limit`, a `radix`, a `trim` argument) never reach here — core resolves the
 * overload and the lowerings below render each parameter into its own slot (#235).
 */
private val stringMethods: Set<String> =
    setOf(
        "at", "charAt", "charCodeAt", "codePointAt", "concat", "endsWith", "includes",
        "indexOf", "isWellFormed", "lastIndexOf", "localeCompare", "match", "matchAll",
        "normalize", "padEnd", "padStart", "repeat", "replace", "replaceAll", "search",
        "slice", "split", "startsWith", "substr", "substring", "toLocaleLowerCase",
        "toLocaleUpperCase", "toLowerCase", "toString", "toUpperCase", "toWellFormed",
        "trim", "trimEnd", "trimStart", "valueOf",
    )

private val mapMethods: Set<String> =
    setOf("clear", "delete", "entries", "forEach", "get", "has", "keys", "set", "values")

/**
 * What `KtoxSequence.prototype` carries — only a receiver that IS one may be handed these.
 *
 * Unioning the two sets was the bug: `drop` is on KtoxSequence and not on Array, so a
 * `MutableList.drop(1)` passed the check and emitted `queue.drop(1)`, clean JS and a TypeError the
 * first time it ran (KTOX-ISSUES #221). "Some runtime type has this method" is not the question;
 * "THIS receiver has it" is.
 */
private val sequenceMethods: Set<String> by lazy {
    JsExpressionTranspiler::class.java
        .getResourceAsStream("/ktox_sequence.js")
        ?.bufferedReader()
        ?.use { reader ->
            Regex("""^\s+([A-Za-z]\w*)\s*\(""", RegexOption.MULTILINE)
                .findAll(reader.readText())
                .map { it.groupValues[1] }
                .toSet()
        }?.minus(setOf("if", "for", "while", "return", "constructor"))
        ?: error("ktox_sequence.js is missing from the transpiler's resources")
}

/**
 * Whether this receiver expression is a KtoxSequence at runtime rather than a bare JS array — the
 * type oracle's answer, or a syntactic `asSequence()`/`sequenceOf()` chain when it has none (the
 * intermediate steps of a chain are synthesized nodes the oracle cannot type).
 *
 * The two carry DIFFERENT prototypes, which decides both what may be emitted verbatim and which
 * Array-shaped lowerings apply (#221).
 */
private fun KtExpression.resolvesToSequenceReceiver(): Boolean {
    val fqn =
        com.isycat.ktox.core.KtoxAnalysis
            .typeFqnOf(this)
            ?.substringBefore('<')
            ?.removeSuffix("?")
    if (fqn == "kotlin.sequences.Sequence") return true
    if (fqn != null) return false
    var current: KtExpression? = this
    while (current is KtQualifiedExpression) {
        val selector = current.selectorExpression
        val name =
            ((selector as? KtCallExpression)?.calleeExpression as? KtNameReferenceExpression)
                ?.getReferencedName()
        if (name == "asSequence") return true
        // Stop at a TERMINAL. Walking past one classified a MATERIALIZED array as a sequence, so the
        // unlowered-member guard checked `sequenceMethods` instead of `arrayMethods` — the exact
        // inversion of #221 — and `sequenceOf(1,2,3).toList().chunked(2)` emitted
        // `Array.from(KtoxSequence.of([1,2,3])).chunked(2)`: a verbatim call that is a TypeError at
        // first run, and in panorama abandons the rest of the script.
        if (name == null || name !in com.isycat.ktox.core.KotlinMetadata.SEQUENCE_LAZY_FUNCTIONS) return false
        current = current.receiverExpression
    }
    return ((current as? KtCallExpression)?.calleeExpression as? KtNameReferenceExpression)
        ?.getReferencedName() in setOf("sequenceOf", "emptySequence", "generateSequence")
}

/**
 * A three-way natural-order comparison, as a JS arrow EXPRESSION, that prefers a user `compareTo`.
 *
 * Every default sort used `a < b ? -1 : a > b ? 1 : 0` directly, and for a `data class Card(cost) :
 * Comparable<Card>` BOTH comparisons are false for every pair — so the comparator returned 0 for
 * everything and `.sort()` left the list in SOURCE order. No throw, no warning, just an unsorted list
 * out of `sorted()`.
 */
private const val JS_THREE_WAY: String =
    "((__x, __y) => (__x != null && typeof __x.compareTo === \"function\") ? __x.compareTo(__y) : " +
        "(__x < __y ? -1 : __x > __y ? 1 : 0))"

/**
 * Wraps a raw two-argument comparator [body] into a Kotlin `Comparator` VALUE — a callable that also
 * carries `thenBy`/`thenByDescending`/`thenComparator`/`reversed`, because those are Comparator
 * MEMBERS in Kotlin and `compareBy { … }.thenBy { … }` is a member call on the produced value.
 *
 * Self-contained on purpose: a named function expression can recurse, so chaining produces another
 * fully-featured comparator without any `ktox_*` global. The JS emitter has no runtime resource of its
 * own (`ktox_sequence.js` aside), and the panorama-only `ktox_*` helpers are a ReferenceError under a
 * plain js target — see the notes on `ktox_removeFirst` / `ktox_rangeTo`.
 */
/**
 * A plain name or field path — text a null guard may name TWICE for free. Anything else (a call, an
 * index, a nested guard) is a receiver that DOES something, and doing it twice is a defect: see
 * [guardedReceiver].
 */
private val REPEATABLE_RECEIVER = Regex("""^[A-Za-z_$][A-Za-z0-9_$]*(\.[A-Za-z_$][A-Za-z0-9_$]*)*$""")

/** The members that change a collection, which the runtime answers for a value that may be a list or a set. */
private val EITHER_COLLECTION_CHANGES = setOf("add", "addAll", "remove", "removeAll", "retainAll", "clear")

/**
 * Renders a null-guarded expression with its RECEIVER EVALUATED ONCE.
 *
 * JS has no `and-then` idiom, so a safe call becomes a ternary that names the receiver twice — and a
 * receiver that does something did it twice: `next()?.let { … }` advanced twice, `createPanel()?.also
 * { … }` built two panels and dropped one. [render] is handed the name to use; a receiver cheap enough
 * to repeat is passed through unwrapped so ordinary output stays readable.
 */
private fun guardedReceiver(
    receiver: String,
    render: (String) -> String,
): String = if (REPEATABLE_RECEIVER.matches(receiver)) render(receiver) else "((__r) => ${render("__r")})($receiver)"

/** The options a Regex was built with (core's REGEX_VALUE), as ktox_Regex's flags argument, or nothing. */
private fun jsRegexFlags(flags: String): String = if (flags.isEmpty()) "" else ", \"$flags\""

private fun jsComparator(body: String): String =
    "(function __mk(__c) { const __t = $JS_THREE_WAY; " +
        "__c.thenBy = (__s) => __mk((a, b) => __c(a, b) || __t(__s(a), __s(b))); " +
        "__c.thenByDescending = (__s) => __mk((a, b) => __c(a, b) || -__t(__s(a), __s(b))); " +
        "__c.thenComparator = (__o) => __mk((a, b) => __c(a, b) || __o(a, b)); " +
        "__c.reversed = () => __mk((a, b) => -__c(a, b)); " +
        "__c.compare = (a, b) => __c(a, b); return __c; })($body)"

/**
 * The VALUE a Kotlin exception of [type] is, carrying the supertype chain core keeps so a catch clause can
 * type-match it.
 *
 * The emitters spell several throws THEMSELVES — an unmatched `when`, `error`, the preconditions — and each used to
 * name a bare `Error`. That was survivable while every clause tested `instanceof Error` and took everything; once
 * clauses type-match, a bare Error is one only `catch (e: Exception)` can take, so `check(...)` would stop being
 * caught by the `catch (e: IllegalStateException)` written around it. Each of them names the type Kotlin names.
 */
internal fun ktoxExceptionValue(
    type: String,
    message: String,
): String {
    val chain = KotlinMetadata.EXCEPTION_SUPERTYPES[type].orEmpty()
    val supers = (listOf(type) + chain).joinToString(", ") { "$it: true" }
    return "ktox_exception(\"$type\", $message, { $supers })"
}

/**
 * Transpiles Kotlin expressions into JavaScript.
 *
 * This class owns **only rendering decisions** — how to represent each Kotlin construct
 * in valid JavaScript.  It never decides *whether* to transpile an element (that is
 * handled entirely by [com.isycat.ktox.core.KtFileTranspiler]).
 */
class JsExpressionTranspiler(
    internal val writer: JsWriter,
    private val ownerClass: KtClassOrObject?,
    private val fileTranspiler: JsFileTranspiler,
    /** When non-null, `this` expressions are rendered as this alias (e.g. `"self"` for extension functions). */
    private val receiverAlias: String? = null,
) : KtExpressionTranspiler {
    /**
     * Whether the target supports ES2020 syntax (`?.`, `??`). `false` for older V8 engines
     * (older embedded V8s), where ternary/IIFE fallbacks must be emitted instead.
     */
    val useOptionalChaining: Boolean get() = fileTranspiler.useOptionalChaining

    override fun getOwnerClass(): KtClassOrObject? = ownerClass

    override fun getTranspilerWriter(): BaseTranspilerWriter = writer

    /**
     * Scoped JS name for extension call [name] on [receiverExpr] when the name is visible on
     * SEVERAL receiver types (pocket2 KTOX-ISSUES #16) — picked by the receiver's inferred base
     * type. Returns null (→ normal method dispatch) when the inferred type matches no candidate,
     * or when the type can't be inferred but the name also exists as a source class MEMBER.
     * Throws loudly when the name is extension-only and the receiver can't be typed — silently
     * picking a candidate (or degrading to method dispatch) would be wrong output.
     */
    /** The overload suffix core stamped on [call] ([KtoxLoweringPass.CALL_EXTENSION_OVERLOAD_SUFFIX]), or "". */
    private fun overloadSuffix(call: KtCallExpression): String =
        call.getUserData(KtoxLoweringPass.CALL_EXTENSION_OVERLOAD_SUFFIX).orEmpty()

    /** The receiver base core stamped on [call] ([KtoxLoweringPass.CALL_EXTENSION_RECEIVER_BASE]). */
    private fun stampedReceiverBase(call: KtCallExpression): String? =
        call.getUserData(KtoxLoweringPass.CALL_EXTENSION_RECEIVER_BASE)

    private fun resolveAmbiguousExtensionName(
        name: String,
        candidates: List<Pair<String, String>>,
        receiverExpr: KtExpression,
        site: KtElement,
    ): String? {
        // Core's arbitration names the receiver where it ran (#16's frontend half): trust it.
        (site as? KtCallExpression)?.let { stampedReceiverBase(it) }?.let { stamped ->
            candidates.filter { it.first == stamped }.map { it.second }.distinct().singleOrNull()?.let { return it }
        }
        val base = inferredReceiverBaseType(receiverExpr)
        if (base != null) {
            return candidates.filter { it.first == base }.map { it.second }.distinct().singleOrNull()
        }
        val isAlsoSourceMember =
            fileTranspiler.resolveSymbols(name).any { decl ->
                decl is org.jetbrains.kotlin.psi.KtCallableDeclaration &&
                    decl.receiverTypeReference == null &&
                    decl.parent?.parent is KtClassOrObject
            }
        if (isAlsoSourceMember) return null
        throw KtoxUnsupportedException.forAmbiguousExtension(site, name, candidates.map { "${it.first}.$name" })
    }

    /**
     * The receiver's base type name (generics/nullability/package stripped) when statically
     * knowable: a typed local/param/member, a string/number/boolean literal, or `this`.
     */
    private fun inferredReceiverBaseType(receiverExpr: KtExpression): String? {
        val raw =
            when (receiverExpr) {
                is KtNameReferenceExpression ->
                    receiverExpr.resolveLocalVariableType(receiverExpr.getReferencedName())
                is KtStringTemplateExpression -> "String"
                is KtThisExpression -> ownerClass?.name
                is KtConstantExpression -> {
                    val text = receiverExpr.text
                    when {
                        text == "true" || text == "false" -> "Boolean"
                        // (A hex INTEGER may end in F: `0xFF` is an Int.)
                        text.startsWith("0x", ignoreCase = true) -> if (text.endsWith("L")) "Long" else "Int"
                        text.endsWith("f") || text.endsWith("F") -> "Float"
                        text.contains('.') -> "Double"
                        text.endsWith("L") -> "Long"
                        text.toLongOrNull() != null -> "Int"
                        else -> null
                    }
                }
                else -> null
            } ?: return null
        return raw.substringBefore('<').substringBefore('?').trim().substringAfterLast('.')
    }

    override fun getReplaceReferencesMap(): Map<String, String> = fileTranspiler.replaceReferencesMap

    override fun getSourceFile(): KtFile = fileTranspiler.file

    /**
     * `...` before a `*spread` argument: the array's ELEMENTS are the arguments, not the array. A spread rendered as
     * the array itself passed one argument that happened to be a list (`total(*arr)` summed nothing), silently.
     */
    private fun spreadPrefix(argument: KtExpression): String =
        if ((argument.parent as? org.jetbrains.kotlin.psi.KtValueArgument)?.getSpreadElement() != null) "..." else ""

    override fun orderedArguments(call: KtCallExpression): List<KtExpression?> =
        KtArgumentReorderer.reorderArgumentsWithPlaceholders(call, fileTranspiler)

    /** A lateinit slot is undefined (or null) until assigned. */
    override fun transpileLateinitCheck(
        holder: String,
        field: String,
        receiver: KtExpression?,
    ): String = "($holder.$field !== undefined && $holder.$field !== null)"

    override fun resolution(): KtoxResolution = fileTranspiler.resolution

    /**
     * JS-specific name rendering after core has resolved `@NativeName`.
     *
     * When [resolvedName] refers to a `val`/`var` member property of the enclosing class **or**
     * (non-companion) object and is not shadowed by a closer local declaration, prepends `this.`.
     * For an object method invoked via its global name (`Foo.method()`) and for a view-class
     * class method grafted onto a panel, the receiver is `this`, so a bare member reference must be
     * `this.member` rather than a bare global lookup (which would be a `ReferenceError`).
     */
    /**
     * While a CONSTRUCTOR is emitted: the local each `val`/`var` constructor parameter named with a JS reserved word is
     * spelled with there (`default` -> `default_`). The PROPERTY keeps its name (`this.default`); only the parameter is a
     * local, and `constructor(default)` does not parse.
     */
    var constructorParamSlots: Map<String, String> = emptyMap()

    override fun transpileResolvedName(
        expression: KtNameReferenceExpression,
        resolvedName: String,
        context: TranspilerContext,
    ): String {
        constructorParamSlots[expression.getReferencedName()]?.let { return it }
        if (isBareOwnerMemberReference(expression, expression.getReferencedName())) {
            // The receiver ALIAS where one is bound (an extension body's `self` parameter, an
            // object-expression init block's IIFE local) — a literal `this` there is the enclosing
            // scope's, or undefined in a strict-mode function.
            return "${receiverAlias ?: "this"}.$resolvedName"
        }
        // A bare reference to a COMPANION member is emitted as a `static` class field, so it must be
        // qualified `ClassName.member` — a bare identifier would be a ReferenceError at runtime.
        if (isBareCompanionMemberReference(expression, expression.getReferencedName())) {
            return "${getOwnerClass()?.name}.$resolvedName"
        }
        return resolvedName
    }

    /**
     * A bare `name = rhs` member-property assignment (init blocks and other class-body contexts)
     * must write the instance field: `this.name = rhs`. The core default is unqualified, which in
     * JS silently writes a GLOBAL and leaves the field untouched.
     */
    override fun transpileMemberPropertyAssignment(
        nativePropName: String,
        rhs: String,
        context: TranspilerContext,
    ): String = "${receiverAlias ?: "this"}.$nativePropName = $rhs"

    /**
     * `@ReplaceReferencesWithLiteral` substitutes a reference with a literal **string** value
     * (e.g. an event-key constant). In JS that must be emitted as a quoted string
     * literal, not a bare identifier — `Subscribe("wd_state", …)`, not `Subscribe(wd_state, …)`.
     */
    override fun renderReplacementLiteral(literal: String): String =
        "\"" + literal.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /**
     * Returns `true` when [name] refers to a `val`/`var` member property of the enclosing class or
     * (non-companion) object and is NOT shadowed by a closer local declaration between [expression]
     * and the owner boundary.
     */
    /**
     * True if [typeName] denotes a Kotlin function type — a lambda type such as `() -> Unit` or
     * `(Int) -> String` (possibly `suspend`), or a `kotlin.FunctionN` type. Such a value is invoked
     * directly (`f()`), unlike a non-function receiver carrying a user-defined `operator fun invoke`.
     */
    private fun isFunctionTypeName(typeName: String): Boolean =
        typeName.contains("->") ||
            Regex("""^(kotlin\.)?Function\d*\b""").containsMatchIn(typeName.trim())

    private fun isBareOwnerMemberReference(
        expression: KtNameReferenceExpression,
        name: String,
    ): Boolean {
        val owner = getOwnerClass() ?: return false
        if (owner is KtObjectDeclaration && owner.isCompanion()) return false
        // In CONSTRUCTOR scope (super-call args, ctor-param defaults, property initializers,
        // init blocks) a primary-constructor PARAMETER binding shadows any same-named member —
        // including an inherited one — and must render bare (`super(name)`, not
        // `super(this.name)`, which is invalid before super() even runs).
        if (ctorParamShadows(expression, owner, name)) return false
        // Confirm `name` is a val/var property of the owner OR of a SOURCE base class in its
        // superclass chain: either declared in a body, or a `val`/`var` primary-constructor
        // parameter (equally a member property). An INHERITED property still lives on `this` —
        // a bare identifier is a ReferenceError at runtime (KTOX-ISSUES #70, the js mirror of
        // the lua subclass-read bug).
        var cls: KtClassOrObject? = owner
        val seen = mutableSetOf<KtClassOrObject>()
        var found = false
        while (cls != null && seen.add(cls)) {
            val isBodyProperty =
                cls.body
                    ?.declarations
                    ?.filterIsInstance<KtProperty>()
                    ?.any { !it.isLocal && it.name == name } == true
            val isConstructorProperty =
                (cls as? KtClass)
                    ?.primaryConstructor
                    ?.valueParameters
                    ?.any { it.hasValOrVar() && it.name == name } == true
            if (isBodyProperty || isConstructorProperty) {
                found = true
                break
            }
            // KtClassOrObject, not KtClass: an `object X : Base(...)` inherits Base's properties the
            // same way, and narrowing to KtClass stopped the walk at the object — the read of an
            // inherited property emitted a bare identifier.
            cls =
                cls
                    .superTypeListEntries
                    .filterIsInstance<org.jetbrains.kotlin.psi.KtSuperTypeCallEntry>()
                    .firstOrNull()
                    ?.typeReference
                    ?.text
                    ?.substringBefore("(")
                    ?.let { resolveSourceSymbol(it) as? KtClassOrObject }
        }
        if (!found) return false
        return !isShadowedByCloserLocal(expression, name)
    }

    /**
     * Whether [expression] sits in [owner]'s constructor scope — inside the super-type list,
     * an init block, the primary constructor itself (parameter defaults), or a body property's
     * INITIALIZER — where a primary-constructor parameter named [name] is the binding in scope.
     * Method and accessor bodies see members, not ctor params, so the walk stops there.
     */
    private fun ctorParamShadows(
        expression: KtNameReferenceExpression,
        owner: KtClassOrObject,
        name: String,
    ): Boolean {
        val hasParam =
            (owner as? KtClass)?.primaryConstructor?.valueParameters?.any { it.name == name } == true
        if (!hasParam) return false
        var current: PsiElement? = expression.parent
        while (current != null && current !== owner) {
            when (current) {
                is org.jetbrains.kotlin.psi.KtSuperTypeList -> return true
                is org.jetbrains.kotlin.psi.KtAnonymousInitializer -> return true
                is org.jetbrains.kotlin.psi.KtPrimaryConstructor -> return true
                is org.jetbrains.kotlin.psi.KtPropertyAccessor -> return false
                // A `by lazy` body runs from the ACCESSOR, not the constructor: the ctor parameter is
                // long gone by then and the binding in scope is the member. Counting it as an
                // initializer emitted the bare parameter name, a ReferenceError on first read.
                is KtProperty ->
                    if (!current.isLocal && current.parent === owner.body) {
                        return !current.isLazyDelegate()
                    }
                is org.jetbrains.kotlin.psi.KtNamedFunction -> return false
            }
            current = current.parent
        }
        return false
    }

    /**
     * A bare reference to a property of the enclosing class's COMPANION object (e.g. a `const val`).
     * The companion member is emitted as a `static` class field, so it must be qualified
     * `ClassName.member` — a bare identifier is a ReferenceError at runtime. Not shadowed by a closer
     * local binding.
     */
    private fun isBareCompanionMemberReference(
        expression: KtNameReferenceExpression,
        name: String,
    ): Boolean {
        val owner = getOwnerClass() as? KtClass ?: return false
        val inCompanion =
            owner.companionObjects.any { companion ->
                companion.body
                    ?.declarations
                    ?.filterIsInstance<KtProperty>()
                    ?.any { !it.isLocal && it.name == name } == true
            }
        if (!inCompanion) return false
        return !isShadowedByCloserLocal(expression, name)
    }

    /**
     * Whether a binding of [name] (local `val`/`var`, destructuring entry, function/lambda parameter,
     * local function, loop variable, or catch parameter) appears between [expression] and the
     * enclosing owner class — meaning the reference resolves to that closer local, not to a member.
     */
    private fun isShadowedByCloserLocal(
        expression: KtNameReferenceExpression,
        name: String,
    ): Boolean {
        val owner = getOwnerClass()
        var current: PsiElement? = expression.parent
        while (current != null && current !== owner) {
            when (current) {
                is KtBlockExpression -> {
                    for (stmt in current.statements) {
                        if (stmt.textOffset >= expression.textOffset) break
                        // A `val x = <init>` does not shadow references WITHIN its own initializer (`val x = x`
                        // reads the outer x), only references after it. Skip when the expression is inside stmt.
                        if (stmt is KtProperty && stmt.name == name &&
                            !stmt.textRange.contains(expression.textOffset)
                        ) {
                            return true
                        }
                        if (stmt is KtNamedFunction && stmt.name == name) return true
                        if (stmt is KtDestructuringDeclaration && stmt.entries.any { it.name == name }) return true
                    }
                }
                is KtNamedFunction -> if (current.valueParameters.any { it.name == name }) return true
                is KtFunctionLiteral -> if (current.valueParameters.any { it.name == name }) return true
                is KtForExpression -> {
                    val loop = current.loopParameter
                    if (loop?.name == name) return true
                    if (loop?.destructuringDeclaration?.entries?.any { it.name == name } == true) return true
                }
                is KtCatchClause -> if (current.catchParameter?.name == name) return true
            }
            current = current.parent
        }
        return false
    }



    override fun transpile(
        element: KtExpression,
        context: TranspilerContext,
    ) {
        writer.sourceLineHint = element.kotlinLine()

        if (element is KtBlockExpression) {
            transpileBlock(element, context)
            return
        }

        // A bare `run { … }` STATEMENT is just a scoped block: `{ … }` (let/const stay scoped).
        // The old emission called a nonexistent `run` global — a ReferenceError at runtime
        // (KTOX-ISSUES #50). Not when a `return@run` leaves the block: written in place it returned
        // from the enclosing function, so that block keeps its function.
        if (element is KtCallExpression && element.isScopeFunctionCall("run") &&
            element.valueArguments.size == element.lambdaArguments.size
        ) {
            val lambda = element.lambdaArguments.firstOrNull()?.getLambdaExpression()
            if (lambda != null && !lambda.isReturnTarget()) {
                writer.beginBlock("")
                lambda.bodyExpression?.let { transpileBlock(it, context) }
                writer.endBlock()
                return
            }
        }

        when (element) {
            is KtProperty -> {
                transpileLocalProperty(element, context)
                return
            }

            is KtDestructuringDeclaration -> {
                transpileDestructuringDeclaration(element, context)
                return
            }

            is KtWhileExpression -> {
                transpileWhile(element, context)
                return
            }

            is KtDoWhileExpression -> {
                transpileDoWhile(element, context)
                return
            }

            is KtForExpression -> {
                transpileFor(element, context)
                return
            }

            is KtBreakExpression -> {
                transpileBreak(element, context)
                return
            }

            is KtContinueExpression -> {
                transpileContinue(element, context)
                return
            }

            is KtTryExpression -> {
                transpileTry(element, context)
                return
            }

            // A labelled loop is a loop: its label names a jump target the lowering resolved.
            is KtLabeledExpression -> {
                val base = element.baseExpression
                if (base is org.jetbrains.kotlin.psi.KtLoopExpression) {
                    transpile(base, context)
                    return
                }
            }
        }

        val result = jsDispatch(element, context, Inline.AS_STATEMENT)
        if (result != null && result.isNotEmpty()) {
            val trimmed = result.trimEnd()
            if (trimmed.endsWith(";") || trimmed.endsWith("}")) {
                writer.line(trimmed)
            } else {
                writer.line("$trimmed;")
            }
        }
    }

    override fun asExpression(
        e: KtExpression?,
        context: TranspilerContext,
    ): String {
        if (e == null) return transpileNull()
        return withValueStamps(e, jsDispatch(e, context, Inline.AS_EXPRESSION) ?: "", context)
    }

    /**
     * A JS number is a double, so a Kotlin Float has to be rounded back to 24 bits after every operation the way
     * Kotlin's own does — `ktox_fround` is Math.fround, or the same rounding through a Float32Array where the
     * engine predates it.
     */
    override fun roundedToFloat(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = "ktox_fround($rendered)"

    // A builder's block is a GENERATOR function, bound to the `this` around it as the arrow a lambda is would be, and
    // each yield the generator's own. A generator's suspension is lexical: a yield inside a function of its own within
    // the block (core's SEQUENCE_YIELD_NESTED - a lambda the lowering could not write as its loop) has none.
    override fun transpileSequenceBuilder(
        e: KtCallExpression,
        kind: String,
        block: KtLambdaExpression,
        context: TranspilerContext,
    ): String {
        val innerWriter = writer.createInnerWriter().also { it.indent() }
        val innerExpr = JsExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        val stmts = block.bodyExpression?.statements.orEmpty()
        stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
        stmts.lastOrNull()?.let { innerExpr.transpile(it, innerCtx) }
        val closingIndent = writer.indentOf(writer.currentIndent)
        return "ktox_${kind}Builder(function* (self) {\n$innerWriter$closingIndent}.bind(this))"
    }

    override fun transpileSequenceYield(
        e: KtCallExpression,
        kind: String,
        value: KtExpression,
        nested: Boolean,
        context: TranspilerContext,
    ): String {
        if (nested) {
            throw KtoxUnsupportedException(
                "ktox: `$kind` (${e.containingKtFile.name} line ${e.kotlinLine()}) yields from a lambda inside its " +
                    "builder, and a JS generator yields only from its own body. Write the loop with `for` (a `forEach`, " +
                    "a `forEachIndexed` and a `repeat` are written so already).",
            )
        }
        val rendered = asExpression(value, context)
        return if (kind == "yield") "(yield $rendered)" else "(yield* ktox_yieldable($rendered))"
    }

    // A JS function answering Unit returns undefined: where its value is read, the runtime's Unit object answers.
    override fun unitValue(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = "ktox_unit($rendered)"

    override fun unitObject(
        element: KtExpression,
        context: TranspilerContext,
    ): String = "ktox_Unit"

    // A Set has none of an array's methods, so what is read as a list is handed over as one. What was written as an
    // array here - the whole of an `Array.from(...)`, a literal - is one already.
    override fun eitherCollectionAsList(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = if (isWrittenAsAnArray(rendered)) rendered else "ktox_asList($rendered)"

    private fun isWrittenAsAnArray(rendered: String): Boolean {
        val open =
            when {
                rendered.startsWith("Array.from(") -> "Array.from(".length - 1
                rendered.startsWith("[") -> 0
                else -> return false
            }
        // The bracket that opens it must be the one that closes the whole text.
        var depth = 0
        var quote: Char? = null
        var index = open
        while (index < rendered.length) {
            val c = rendered[index]
            when {
                quote != null -> if (c == '\\') index++ else if (c == quote) quote = null
                c == '"' || c == '\'' || c == '`' -> quote = c
                c == '(' || c == '[' || c == '{' -> depth++
                c == ')' || c == ']' || c == '}' -> {
                    depth--
                    if (depth == 0) return index == rendered.length - 1
                }
            }
            index++
        }
        return false
    }

    // An object answers its own members; an entry of one of the enums is answered by what the enum declared for it.
    override fun enumEntrySelf(
        rendered: String,
        enums: List<String>,
        element: KtExpression,
        context: TranspilerContext,
    ): String = "ktox_enum_self($rendered, ${enums.joinToString(", ")})"

    private fun jsDispatch(
        e: KtExpression,
        context: TranspilerContext,
        inline: Inline,
    ): String? =
        when (e) {
            is KtConstantExpression -> transpileConstant(e, context)
            is KtStringTemplateExpression -> transpileStringTemplate(e, context)
            is KtNameReferenceExpression -> transpileName(e, context)
            is KtThisExpression -> transpileThis(e, context)
            is KtDotQualifiedExpression -> transpileDot(e, context)
            is KtSafeQualifiedExpression -> transpileSafeDot(e, context)
            is KtCallExpression -> transpileCall(e, context)
            is KtBinaryExpression -> transpileBinary(e, context)
            is KtPrefixExpression -> transpilePrefix(e, context)
            is KtPostfixExpression -> transpilePostfix(e, context)
            is KtParenthesizedExpression -> transpileParenthesized(e, context)
            is KtIfExpression -> transpileIf(e, context, inline = inline)
            is KtWhenExpression -> transpileWhen(e, context, inline = inline)
            is KtLambdaExpression -> transpileLambda(e, context)
            // A LOCAL function has a name and callers that use it; only an anonymous one is a value.
            is KtNamedFunction ->
                if (e.name == null) transpileAnonymousFunction(e, context) else transpileLocalNamedFunction(e, context)
            is KtCallableReferenceExpression -> transpileCallableReference(e, context)
            // Core's shared lowering: `Foo::class` IS the class reference (no runtime KClass).
            is KtClassLiteralExpression -> transpileClassLiteral(e, context)
            is KtObjectLiteralExpression -> transpileObjectLiteral(e, context)
            is KtArrayAccessExpression -> transpileArrayAccess(e, context)
            is KtBlockExpression -> transpileBlockExpression(e, context)
            is KtReturnExpression -> transpileReturn(e, context)
            is KtTryExpression -> transpileTryAsExpression(e, context)
            // JS has no throw expression: where a value is expected, the throw runs in an arrow function
            // called in place (`c ? 3 : throw …` was a SyntaxError).
            is KtThrowExpression ->
                if (inline.value) transpileThrow(e, context) else "(() => { ${transpileThrow(e, context)}; })()"
            is KtIsExpression -> transpileIs(e, context)
            is KtBinaryExpressionWithTypeRHS -> transpileBinaryWithTypeRHS(e, context)
            is KtAnnotatedExpression -> transpileAnnotated(e, context)
            is KtLabeledExpression -> transpileLabeled(e, context)
            is KtCollectionLiteralExpression -> transpileCollectionLiteral(e, context)
            else -> transpileOther(e, context)
        }

    // ─── Implicit return ──────────────────────────────────────────────────────

    override fun transpileImplicitReturnValueExpression(
        expression: KtExpression,
        context: TranspilerContext,
    ) {
        val result = asExpression(expression, context)
        writer.line("return $result;")
    }

    // ─── Statement-only constructs ────────────────────────────────────────────

    override fun transpileLocalProperty(
        property: KtProperty,
        context: TranspilerContext,
    ) {
        val name = property.name ?: return
        val keyword = if (property.isVar) "let" else "const"
        val init = property.initializer
        // `val y = x ?: return` (elvis with a return/throw/break/continue RHS): the RHS is a statement,
        // not a value, so bind the value then guard — the IIFE fallback only works for `throw`.
        val elvisJump = init?.asElvisWithJump()
        if (elvisJump != null) {
            val (lhs, jump) = elvisJump
            writer.line("$keyword $name = ${asExpression(lhs, context)};")
            writer.beginBlock("if ($name == null)")
            transpile(jump, context)
            writer.endBlock()
            return
        }
        if (init != null) {
            writer.line("$keyword $name = ${asExpression(init, context)};")
        } else {
            // A deferred `val x: T` (assigned later in each branch) has no JS `const` form —
            // `const x;` is a SyntaxError (const requires an initializer). KTOX-ISSUES #24.
            writer.line("let $name;")
        }
    }

    /**
     * Lowers `lhs ?: <jump>` (elvis with a return/break/continue/throw RHS) in statement position to a
     * JS null-guard, since the jump is a statement and cannot be the branch of the elvis expression
     * (a `return` inside the elvis IIFE would return from the arrow, not the enclosing function).
     */
    override fun tryTranspileJumpElvisStatement(
        element: KtExpression,
        context: TranspilerContext,
    ): Boolean {
        val parts = element.asElvisWithJump() ?: return false
        val (lhs, jump) = parts
        writer.beginBlock("if (${asExpression(lhs, context)} == null)")
        transpile(jump, context)
        writer.endBlock()
        return true
    }

    override fun transpileDestructuringDeclaration(
        declaration: KtDestructuringDeclaration,
        context: TranspilerContext,
    ) {
        val keyword = if (declaration.isVar) "let" else "const"
        var underscoreIdx = 0
        val names =
            declaration.entries.joinToString(", ") { entry ->
                val name = entry.name
                if (name == null || name == "_") "__ktox_u${++underscoreIdx}" else name
            }
        val rhs = declaration.initializer?.let { asExpression(it, context) } ?: ""
        // A LIST (core's DESTRUCTURED_LIST) shorter than the names throws as Kotlin's componentN does; an array pattern
        // read the missing ones as undefined.
        val value =
            if (declaration.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DESTRUCTURED_LIST) == true) {
                "ktox_destructure($rhs, ${declaration.entries.size})"
            } else {
                rhs
            }
        writer.line("$keyword [$names] = $value;")
    }

    override fun transpileWhile(
        expression: KtWhileExpression,
        context: TranspilerContext,
    ) {
        val cond = asExpression(expression.condition ?: return, context)
        writer.beginBlock("${loopLabel(expression)}while ($cond)")
        val body = expression.body
        if (body is KtBlockExpression) {
            transpileBlock(body, context)
        } else if (body != null) {
            transpile(body, context)
        }
        writer.endBlock()
    }

    override fun transpileDoWhile(
        expression: KtDoWhileExpression,
        context: TranspilerContext,
    ) {
        writer.beginBlock("${loopLabel(expression)}do")
        val body = expression.body
        if (body is KtBlockExpression) {
            transpileBlock(body, context)
        } else if (body != null) {
            transpile(body, context)
        }
        val cond = asExpression(expression.condition ?: return, context)
        writer.endBlock("while ($cond);")
    }

    override fun transpileFor(
        expression: KtForExpression,
        context: TranspilerContext,
    ) {
        val loopParam = expression.loopParameter
        val destructuring = expression.destructuringDeclaration
        val range = expression.loopRange ?: return

        val loopVar =
            when {
                destructuring != null -> {
                    val names =
                        destructuring.entries
                            .mapIndexed { i, entry -> jsParamName(entry.name, i) }
                            .joinToString(", ")
                    "[$names]"
                }

                else -> {
                    loopParam?.name ?: loopParam?.text ?: "_"
                }
            }

        // The COUNTED loop, from core's one decomposition of the range (#238). This emitter used to
        // decompose it itself and had no `step` case anywhere — `for (i in 0 until n step 2)` emitted
        // `for (const i of ktox_rangeUntil(0, n) step 2)`, a SyntaxError that took the whole file with
        // it — and matched only the `until` spelling, so `..<` fell through to a materialized range.
        val counted = expression.getUserData(KtoxLoweringPass.NUMERIC_RANGE_LOOP)
        if (counted != null) {
            val start = asExpression(counted.start, context)
            val end = asExpression(counted.end, context)
            val stride = counted.step?.let { asExpression(it, context) }
            val test =
                when {
                    counted.descending -> ">="
                    counted.endExclusive -> "<"
                    else -> "<="
                }
            val advance =
                when {
                    stride == null && counted.descending -> "$loopVar--"
                    stride == null -> "$loopVar++"
                    counted.descending -> "$loopVar -= $stride"
                    else -> "$loopVar += $stride"
                }
            writer.beginBlock("${loopLabel(expression)}for (let $loopVar = $start; $loopVar $test $end; $advance)")
        } else {
            val rangeExpr = asExpression(range, context)
            writer.beginBlock("${loopLabel(expression)}for (const $loopVar of $rangeExpr)")
        }

        val body = expression.body
        if (body is KtBlockExpression) {
            transpileBlock(body, context)
        } else if (body != null) {
            transpile(body, context)
        }
        writer.endBlock()
    }

    override fun transpileBreak(
        expression: KtBreakExpression,
        context: TranspilerContext,
    ) {
        expression.getUserData(KtoxLoweringPass.NON_LOCAL_EXIT)?.let {
            writer.line("throw { __ktox_exit: __ktox_exit${it.targetId}, k: \"break\" };")
            return
        }
        val outer = expression.getUserData(KtoxLoweringPass.OUTER_LOOP_JUMP)
        writer.line(if (outer != null) "break __ktox_loop$outer;" else "break;")
    }

    override fun transpileContinue(
        expression: KtContinueExpression,
        context: TranspilerContext,
    ) {
        expression.getUserData(KtoxLoweringPass.NON_LOCAL_EXIT)?.let {
            writer.line("throw { __ktox_exit: __ktox_exit${it.targetId}, k: \"continue\" };")
            return
        }
        val outer = expression.getUserData(KtoxLoweringPass.OUTER_LOOP_JUMP)
        writer.line(if (outer != null) "continue __ktox_loop$outer;" else "continue;")
    }

    /** The jump a caught non-local exit performs where it lands. */
    private fun exitJump(target: NonLocalExitTarget): List<String> =
        when {
            JumpKind.RETURN in target.kinds -> listOf("return __e.v;")
            JumpKind.BREAK in target.kinds && JumpKind.CONTINUE in target.kinds ->
                listOf("if (__e.k === \"break\") break;", "continue;")
            JumpKind.BREAK in target.kinds -> listOf("break;")
            else -> listOf("continue;")
        }

    /** `__ktox_loopN: ` on a loop that a labelled jump leaves from a loop nested inside it. */
    private fun loopLabel(loop: org.jetbrains.kotlin.psi.KtLoopExpression): String =
        loop.getUserData(KtoxLoweringPass.LOOP_JUMP_TARGET)?.let { "__ktox_loop${it.id}: " } ?: ""

    override fun transpileTry(
        expression: KtTryExpression,
        context: TranspilerContext,
    ) = emitTry(expression, context) { transpile(it, context) }

    override fun transpileTryAsImplicitReturn(
        expression: KtTryExpression,
        context: TranspilerContext,
    ) = emitTry(expression, context) { body ->
        val statements = (body as? KtBlockExpression)?.statements ?: listOf(body)
        statements.dropLast(1).forEach { transpile(it, context) }
        statements.lastOrNull()?.let { transpileStatementAsImplicitReturn(it, context) }
    }

    /**
     * A try whose value an operand, an argument or a template uses, where the lowering leaves it an expression: an
     * arrow function called in place, the body and each catch returning their last expression. (Refused before.)
     */
    override fun transpileTryAsExpression(
        e: KtTryExpression,
        context: TranspilerContext,
    ): String {
        val innerWriter = writer.createInnerWriter().also { it.indent() }
        val innerExpr = JsExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
        innerExpr.transpileTryAsImplicitReturn(e, context.makeInner(innerWriter, innerExpr))
        val closingIndent = writer.indentOf(writer.currentIndent)
        return "(() => {\n$innerWriter$closingIndent})()"
    }

    /**
     * The test a catch clause naming [type] performs on the caught value [caught].
     *
     * A Kotlin STDLIB exception has no JS class to test against: every one of them used to become `instanceof
     * Error`, so two clauses were the SAME test and the first took whatever was thrown. The thrown value carries
     * its type name and supertype chain (ktox_exception), and the runtime walks it. A USER exception class IS a
     * real JS class, so `instanceof` is exactly right for its own name — and its prototype carries the chain, so
     * a stdlib clause takes it too.
     */
    private fun catchTest(
        type: String,
        caught: String,
    ): String =
        if (type in KotlinMetadata.EXCEPTION_SUPERTYPES) {
            "ktox_exception_matches($caught, \"$type\")"
        } else {
            "$caught instanceof $type"
        }

    /**
     * `Throwable` takes everything Kotlin can throw, so its clause needs no test. `Exception` does not: an Error (what
     * `TODO()` throws) passes it.
     */
    private fun isCatchAllType(type: String): Boolean = type == "Throwable"

    /** A try statement whose body and catch blocks are each rendered by [branch]. */
    private fun emitTry(
        expression: KtTryExpression,
        context: TranspilerContext,
        branch: (KtExpression) -> Unit,
    ) {
        val finallyBlock = expression.finallyBlock
        val hasCatches = expression.catchClauses.isNotEmpty()

        // The lowering's wrap around a body that non-local exits leave: its one clause takes exactly the
        // exits carrying this run's token, and performs their jump.
        expression.catchClauses.singleOrNull()?.getUserData(KtoxLoweringPass.NON_LOCAL_EXIT_TARGET)?.let { target ->
            val token = "__ktox_exit${target.id}"
            writer.line("const $token = {};")
            writer.beginBlock("try")
            branch(expression.tryBlock)
            writer.endBlock()
            writer.beginBlock("catch (__e)")
            writer.beginBlock("if (__e !== null && typeof __e === \"object\" && __e.__ktox_exit === $token)")
            exitJump(target).forEach { writer.line(it) }
            writer.endBlock()
            writer.line("throw __e;")
            writer.endBlock()
            return
        }

        if (hasCatches) {
            writer.beginBlock("try")
            branch(expression.tryBlock)
            writer.endBlock()
            // JS only supports a single catch clause; combine multiple Kotlin catches into one.
            val firstParam =
                expression.catchClauses
                    .firstOrNull()
                    ?.catchParameter
                    ?.name ?: "e"
            if (expression.catchClauses.size == 1) {
                val clause = expression.catchClauses.first()
                val rawType =
                    clause.catchParameter
                        ?.typeReference
                        ?.text
                        ?.substringBefore('<')
                        ?.trimEnd('?')
                        ?.trim() ?: "Throwable"
                writer.beginBlock("catch ($firstParam)")
                // A non-local exit passing through is not this clause's exception.
                if (expression.getUserData(KtoxLoweringPass.PASSES_NON_LOCAL_EXITS) == true) {
                    writer.line(
                        "if ($firstParam !== null && typeof $firstParam === \"object\" && " +
                            "$firstParam.__ktox_exit !== undefined) throw $firstParam;",
                    )
                }
                // A SINGLE clause used to be a bare `catch (e)` with no test at all, so it took everything —
                // including what Kotlin lets propagate to the enclosing handler. `catch (e: Throwable)` DOES take
                // everything, and keeps the bare form; anything narrower asks, `Exception` included.
                if (!isCatchAllType(rawType)) {
                    writer.beginBlock("if (!(${catchTest(rawType, firstParam)}))")
                    writer.line("throw $firstParam;")
                    writer.endBlock()
                }
                clause.catchBody?.let { branch(it) }
                writer.endBlock()
            } else {
                // Multiple catch clauses: emit as instanceof checks inside a single catch block.
                writer.beginBlock("catch (__e)")
                var first = true
                for (clause in expression.catchClauses) {
                    val paramName = clause.catchParameter?.name ?: "e"
                    val rawType =
                        clause.catchParameter
                            ?.typeReference
                            ?.text
                            ?.substringBefore('<')
                            ?.trimEnd('?')
                            ?.trim() ?: "Throwable"
                    val keyword = if (first) "if" else "else if"
                    writer.beginBlock("$keyword (${catchTest(rawType, "__e")})")
                    writer.line("const $paramName = __e;")
                    clause.catchBody?.let { branch(it) }
                    writer.endBlock()
                    first = false
                }
                writer.beginBlock("else")
                writer.line("throw __e;")
                writer.endBlock()
                writer.endBlock()
            }
        } else if (finallyBlock != null) {
            // No catch still needs its `try`: a bare `finally` after the body is a SyntaxError that
            // takes the whole file down.
            writer.beginBlock("try")
            branch(expression.tryBlock)
            writer.endBlock()
        } else {
            branch(expression.tryBlock)
        }

        if (finallyBlock != null) {
            writer.beginBlock("finally")
            transpile(finallyBlock.finalExpression, context)
            writer.endBlock()
        }
    }

    override fun transpileGenericStatement(
        expression: KtExpression,
        context: TranspilerContext,
    ) {
        val text = asExpression(expression, context)
        writer.line("$text;")
    }

    // ─── Expression methods ───────────────────────────────────────────────────

    override fun transpileNull(): String = "null"

    override fun transpileOther(
        e: KtExpression?,
        context: TranspilerContext,
    ): String {
        if (e == null) return ""
        if (fileTranspiler.failOnUnsupported) {
            throw KtoxUnsupportedException.forElement(e)
        }
        writer.line("/* unsupported: ${e::class.simpleName} */")
        return ""
    }

    // Through the PROTOTYPE with an explicit this, not the `super` keyword: an emitted class is a
    // plain constructor function whose methods hang off its prototype, and a self-call would find the
    // override again and recurse. Same shape the derived-view init chain already uses.
    override fun transpileSuperCall(
        superClass: String,
        member: String,
        args: String,
        context: TranspilerContext,
    ): String {
        val thisRef = receiverAlias ?: "this"
        return "$superClass.prototype.$member.call($thisRef${if (args.isEmpty()) "" else ", $args"})"
    }

    override fun transpileBoundCallableReference(
        e: KtCallableReferenceExpression,
        name: String,
        context: TranspilerContext,
    ): String {
        val thisRef = receiverAlias ?: "this"
        return "(..._args) => $thisRef.$name(..._args)"
    }

    /**
     * Detached `Owner.method` loses `this` when the callback fires (Subscribe invokes it
     * bare, so `this.member` inside the method reads undefined) — call through the owner.
     */
    override fun transpileObjectMemberCallableReference(
        e: KtCallableReferenceExpression,
        ownerName: String,
        name: String,
        instanceLike: Boolean,
        context: TranspilerContext,
    ): String = "(..._args) => $ownerName.$name(..._args)"

    override fun transpileExplicitReceiverCallableReference(
        e: KtCallableReferenceExpression,
        receiver: String,
        name: String,
        context: TranspilerContext,
    ): String =
        extensionPropertyReferenceGetter(e)
            ?.let { "() => $it($receiver)" }
            ?: extensionReferenceFreeName(e, name)
                ?.let { "(..._args) => $it($receiver, ..._args)" }
            ?: "(..._args) => $receiver.$name(..._args)"

    /**
     * The free GETTER a bound reference to an EXTENSION PROPERTY reads through — the name core
     * composed for a class receiver, else this emitter's own for a builtin receiver (the
     * `String_N_ext_shout` face every read of the property already routes to) — or null when the
     * reference names no extension property. A property reference is a read of the getter, and a
     * method expansion of it (`self.p(...)`) is a TypeError.
     */
    private fun extensionPropertyReferenceGetter(e: KtCallableReferenceExpression): String? {
        val property = e.getUserData(KtoxLoweringPass.REFERENCE_EXTENSION_PROPERTY) ?: return null
        return property.freeName ?: fileTranspiler.primitiveExtensionProperties[property.name]
    }

    /**
     * The scoped free-function name a `::` reference routes to, or null when the reference names a
     * MEMBER and the plain method expansion is right.
     *
     * The reference twin of [renderExtensionSelectorCall]. A reference carries no arguments, so the
     * name-keyed routing there has nothing to classify with and the expansion took the member every
     * time — calling a method the object does not have (#213). CORE stamps which callable the
     * frontend bound; this only has to name what was emitted for it.
     */
    private fun extensionReferenceFreeName(
        e: KtCallableReferenceExpression,
        name: String,
    ): String? {
        val receiverFqn = e.referenceExtensionReceiverFqn() ?: return null
        fileTranspiler.extensionFunctions[name]?.let { return it }
        val candidates = fileTranspiler.ambiguousExtensionFunctions[name] ?: return null
        val receiverSimple = receiverFqn.substringAfterLast('.')
        return candidates
            .filter { it.first == receiverSimple }
            .distinct()
            .singleOrNull()
            ?.second
    }

    override fun transpileConstant(
        constantExpression: KtConstantExpression,
        context: TranspilerContext,
    ): String {
        if (constantExpression.text == "null") return "null"
        // A Float LITERAL is a different number from the decimal that spells it: `0.1f` is
        // 0.100000001490116119384765625, and JS's own `0.1` is a nearer double. Core named the value.
        constantExpression.getUserData(KtoxLoweringPass.FLOAT_LITERAL_VALUE)?.let { return it }
        // Digit separators are stripped rather than passed through: ES2021 accepts them, but
        // panorama's engine is not ES2021, and a separator carries no value to lose.
        return when (constantExpression.elementType) {
            KtNodeTypes.INTEGER_CONSTANT ->
                constantExpression.text.replace("_", "").replace(Regex("[uUlL]+$"), "")
            KtNodeTypes.FLOAT_CONSTANT -> constantExpression.text.replace("_", "").trimEnd('f', 'F')
            KtTokens.NULL_KEYWORD -> "null"
            KtTokens.TRUE_KEYWORD -> "true"
            KtTokens.FALSE_KEYWORD -> "false"
            // A Char is a one-character STRING here, and the literal's own text carries Kotlin's escapes: core reads
            // the character it names ([com.isycat.ktox.core.KotlinMetadata.charLiteralCode]) and this writes it, so
            // a unicode escape is the character it means rather than the six characters of the escape.
            KtNodeTypes.CHARACTER_CONSTANT -> jsCharLiteral(constantExpression.text)
            else -> constantExpression.text
        }
    }

    /**
     * A Kotlin Char literal as JS writes the character it names: a one-character string, with a unicode escape for
     * anything that is not plain printable ASCII.
     */
    internal fun jsCharLiteral(text: String): String {
        val code = com.isycat.ktox.core.KotlinMetadata.charLiteralCode(text) ?: return text
        return if (code in 32..126 && code != 34 && code != 92) {
            "\"${code.toChar()}\""
        } else {
            "\"\\u%04x\"".format(code)
        }
    }

    override fun transpileStringTemplate(
        stringTemplate: KtStringTemplateExpression,
        context: TranspilerContext,
    ): String {
        if (stringTemplate.entries.isEmpty()) return "\"\""

        // Detect whether we need template literals (for interpolations)
        val hasInterpolations =
            stringTemplate.entries.any { entry ->
                entry is KtSimpleNameStringTemplateEntry || entry is KtBlockStringTemplateEntry
            }

        if (!hasInterpolations) {
            // Plain string — use regular double-quoted string
            val parts =
                stringTemplate.entries.joinToString("") { entry ->
                    when (entry) {
                        // A RAW string's literal text carries its line breaks as they are, which a double-quoted JS
                        // string cannot: `"""..."""` spanning lines was a SyntaxError that took the file with it.
                        is KtLiteralStringTemplateEntry -> {
                            entry.text
                                .replace("\\", "\\\\")
                                .replace("\"", "\\\"")
                                .replace("\n", "\\n")
                                .replace("\r", "\\r")
                        }

                        is KtEscapeStringTemplateEntry -> {
                            entry.text
                        }

                        else -> {
                            entry.text
                        }
                    }
                }
            return "\"$parts\""
        }

        // Template literal
        val parts =
            stringTemplate.entries.joinToString("") { entry ->
                when (entry) {
                    is KtLiteralStringTemplateEntry -> {
                        entry.text
                            .replace("\\", "\\\\")
                            .replace("`", "\\`")
                            .replace("\$", "\\\$")
                    }

                    is KtEscapeStringTemplateEntry -> {
                        entry.text
                    }

                    is KtSimpleNameStringTemplateEntry -> {
                        "\${${entry.expression?.let { stringPart(it, asExpression(it, context)) } ?: ""}}"
                    }

                    is KtBlockStringTemplateEntry -> {
                        "\${${entry.expression?.let { stringPart(it, asExpression(it, context)) } ?: ""}}"
                    }

                    else -> {
                        entry.text
                    }
                }
            }
        return "`$parts`"
    }

    /**
     * [rendered] as Kotlin would print [expression] inside a string: through [printedCollection] for a collection or a
     * tuple. Anything else is left for the string around it to convert, which for a String, a number, a Boolean, null
     * and a class with its own toString is Kotlin's answer already.
     */
    internal fun stringPart(
        expression: KtExpression,
        rendered: String,
    ): String {
        // A FLOATING value prints as Kotlin prints one (core said which those are): JS writes a whole-valued number
        // without its fraction, so `"" + 1.0` read "1" where Kotlin reads "1.0". A Float is a different number from
        // the double holding it, and prints with the digits that read back as that same Float.
        when (expression.getUserData(KtoxLoweringPass.FLOATING_STRING_FORM)) {
            null -> {}
            "Float" -> return "ktox_tostring_float($rendered)"
            else -> return "ktox_tostring_double($rendered)"
        }
        // A NULLABLE value prints its null as "null": an absent map key reads `undefined` in JS, and `"" + undefined` is
        // "undefined" (core's NULLABLE_STRING_FORM).
        printedCollection(expression, rendered)?.let { return it }
        if (expression.getUserData(KtoxLoweringPass.NULLABLE_STRING_FORM) == true) return "ktox_toString($rendered)"
        // And a value whose type does not say what it is prints as what it is (core's ANY_STRING_FORM).
        if (expression.getUserData(KtoxLoweringPass.ANY_STRING_FORM) == true) return "ktox_toString($rendered)"
        return rendered
    }

    /**
     * [rendered] printed as Kotlin prints [expression] when that is a list, a set, a map or an array (the runtime's
     * [ktox_toString]) or a Pair or a Triple (its tuple form), whose JS representations print otherwise (`1,2`,
     * `[object Map]`, `a,1`); null for any other value. A caller that needs a string on its own, not inside one, still
     * has to convert that other value itself.
     */
    private fun printedCollection(
        expression: KtExpression,
        rendered: String,
    ): String? {
        val fqn = com.isycat.ktox.core.KtoxAnalysis.typeFqnOf(expression)?.removeSuffix("?")
        return when {
            fqn == "kotlin.Pair" || fqn == "kotlin.Triple" -> "ktox_tupleToString($rendered)"
            fqn != null && (fqn in STRING_PRINTED_COLLECTIONS || fqn.endsWith("Array") && fqn.startsWith("kotlin.")) ->
                "ktox_toString($rendered)"
            fqn == null && expression.resolvesToCollectionType() -> "ktox_toString($rendered)"
            else -> null
        }
    }

    // The default Random as a value: the runtime's default Random object.
    override fun defaultRandomValue(element: KtExpression): String = "ktox_defaultRandom"

    override fun transpileThis(
        e: KtThisExpression,
        context: TranspilerContext,
    ): String {
        // A `this@Outer` the lowering spelled for a bare member call bound through an OUTER
        // declaration's receiver: that declaration's own receiver where this emitter IS the
        // declaration, else the alias the enclosing object expression captured it under —
        // whatever block rebinds `this` around the call.
        e.getUserData(KtoxLoweringPass.THIS_TARGET)?.let { return outerThisReference(it) }
        // EVERY receiver-rebinding scope call binds `this` to the emitted `self` parameter —
        // `apply`, a qualified `run`, and `with` alike (core's rebindingScopeCall classifies all
        // three; the lua emitter has always honoured all three).
        //
        // Only `apply` was honoured here, and the consequences were not a gap but two live defects:
        // `Box(1).run { v }` emitted `(() => { return this.v; })()` — the receiver GONE from the
        // output entirely, and `this` inside an arrow function is the ENCLOSING this, so in a strict
        // module it was `TypeError: Cannot read properties of undefined`. `with(x) { … }` had no
        // branch at all and fell through to a bare call on `with`, a RESERVED JS statement keyword:
        // `SyntaxError: Unexpected token 'with'`, which fails the whole file to parse and takes
        // every other function in it down.
        return if (e.rebindsThis()) "self" else (receiverAlias ?: "this")
    }

    /**
     * How [target]'s `this` is reached from the declaration this emitter renders: `this` itself
     * (or the alias an object literal's init block binds it under) when that declaration IS the
     * target — a lambda in between is an arrow function and keeps it — else the closure variable
     * an enclosing object expression captured it under ([KtExpressionTranspiler.outerThisAlias];
     * see [transpileObjectLiteral]).
     */
    private fun outerThisReference(target: KtClassOrObject): String =
        if (target === ownerClass) (receiverAlias ?: "this") else KtExpressionTranspiler.outerThisAlias(target)

    override fun transpileParenthesized(
        e: KtParenthesizedExpression,
        context: TranspilerContext,
    ): String {
        val inner = e.expression ?: return "()"
        return "(${asExpression(inner, context)})"
    }

    /**
     * An object EXPRESSION. One that inherits something (or carries an init block) IS an instance
     * of what it names: built by the base constructor with its own members laid over the result —
     * the same shape [JsObjectTranspiler] gives a named `object X : Base(…)` — plus the
     * `__ktox_interfaces` list `is` consults, the materialized interface defaults and the
     * field-backed accessors. The bare literal answered `instanceof` false, read every inherited
     * property as undefined, and made `o.twice()` a TypeError, silently. One with nothing to
     * inherit stays a plain literal (the engine options-bag idiom must arrive as the declared keys
     * and nothing else). Core owns the gate ([inheritsAnything]) and the member validation, so
     * both backends split — and reject — identically.
     *
     * Each initialised property becomes a `key: value` entry; the key (honoring @NativeName from
     * the overridden interface member, e.g. `override var orderType` → `OrderType`) is resolved by
     * core's objectLiteralPropertyKey, so JS and Lua agree on keys. Property initializers evaluate
     * in the ENCLOSING scope (that is where a JS literal's values run); init blocks run AFTER
     * them, owned by the object — the same load-order deviation [JsObjectTranspiler] documents.
     */
    /**
     * A `fun interface` object is built by `ktox_sam` (ktox_lib.js); the interface's default members are materialized
     * into it the way an object expression's are ([transpileObjectLiteral]).
     */
    override fun samConversion(
        function: String,
        conversion: com.isycat.ktox.core.SamConversion,
        element: KtExpression,
        context: TranspilerContext,
    ): String {
        // Kotlin's Comparator (core's COMPARATOR_CONVERSION): the comparator value, which carries thenBy and reversed.
        if (conversion.interfaceFqn == "kotlin.Comparator") return jsComparator(function)
        val interfaces = conversion.interfaces.joinToString(", ", "[", "]") { "\"$it\"" }
        val declaration = conversion.declaration
        val defaults =
            if (conversion.defaultMembers && declaration != null) {
                val defaultsWriter = writer.createInnerWriter().also { it.indent() }
                val defaultsExpr = JsExpressionTranspiler(defaultsWriter, declaration, fileTranspiler, receiverAlias = null)
                emitInterfaceDefaults(declaration, context.makeInner(defaultsWriter, defaultsExpr), objectLiteralStyle = true)
                defaultsWriter.toString().trim().removeSuffix(",").takeIf { it.isNotEmpty() }?.let { ", { $it }" }
            } else {
                null
            }
        return "ktox_sam($function, \"${conversion.method}\", ${conversion.varargIndex}, $interfaces${defaults.orEmpty()})"
    }

    /** A native calls a function: the object's method, bound to it (`ktox_samFn`, ktox_lib.js). */
    override fun samHandoff(
        value: String,
        handoff: com.isycat.ktox.core.SamHandoff,
        element: KtExpression,
        context: TranspilerContext,
    ): String = "ktox_samFn($value, \"${handoff.method}\")"

    override fun transpileObjectLiteral(
        e: KtObjectLiteralExpression,
        context: TranspilerContext,
    ): String {
        val declaration = e.objectDeclaration
        val resolveClass = { simple: String -> resolveSourceSymbol(simple) as? KtClassOrObject }
        val initBlocks = declaration.body?.anonymousInitializers.orEmpty()
        // One whose initializers read the object itself is built in order (core's OBJECT_LITERAL_BUILT_IN_ORDER): each
        // property is written onto the object in turn, with the object as the receiver, as its init blocks are.
        val builtInOrder = e.getUserData(KtoxLoweringPass.OBJECT_LITERAL_BUILT_IN_ORDER) == true
        val constructed =
            declaration.inheritsAnything(resolveClass) { resolveSourceSymbols(it) } || initBlocks.isNotEmpty()
        e.validateObjectExpressionMembers(resolveClass, constructed)

        val body = declaration.body
        val members = mutableListOf<String>()
        body?.properties.orEmpty().forEach { prop ->
            // A getter-only property is its accessor, which every read of it calls.
            if (prop.getter?.bodyExpression != null) {
                members.add(transpileObjectLiteralGetter(prop, declaration, context))
                return@forEach
            }
            val initializer = prop.initializer ?: return@forEach
            val key = objectLiteralPropertyKey(prop, e)
            if (!builtInOrder) members.add("$key: ${asExpression(initializer, context)}")
            // The accessor an accessor-read interface property is read through (core's LITERAL_ACCESSOR).
            if (prop.getUserData(KtoxLoweringPass.LITERAL_ACCESSOR) == true) {
                val getterName = prop.declaredNativeName("get") ?: "get${(prop.name ?: "_").replaceFirstChar { it.uppercaseChar() }}"
                members.add("$getterName() { return this.$key; }")
            }
        }
        body?.functions.orEmpty().forEach { fn ->
            // Abstract overrides (no body) have no runtime representation — skip them, as core
            // does the members it never emits.
            if (fn.bodyExpression == null) return@forEach
            if (fn.replaceReferencesWithLiteral() != null || fn.isDefinitionSuppressed()) return@forEach
            members.add(transpileObjectLiteralMethod(fn, declaration, context))
            // An override whose roots emit under different names answers to every one.
            val emitted = fn.objectExpressionMemberName { resolveSourceSymbol(it) as? KtClassOrObject } ?: "_"
            for (alias in fn.memberAliases()) {
                members.add("$alias(..._args) { return this.$emitted(..._args); }")
            }
        }
        // An object implementing Kotlin's iteration (core's KOTLIN_ITERATION) is walked as an iterable, as a class is.
        declaration.getUserData(KtoxLoweringPass.KOTLIN_ITERATION)?.let { members.add(JsClassTranspiler.iterationMember(it)) }
        val base: String?
        if (constructed) {
            // The members no interface dispatches at runtime, and the accessor a field-backed
            // abstract property is read through — an interface is not a JS value, so an
            // implementor that does not carry them has nothing at those names.
            val defaultsWriter = writer.createInnerWriter().also { it.indent() }
            val defaultsExpr = JsExpressionTranspiler(defaultsWriter, declaration, fileTranspiler, receiverAlias = null)
            emitInterfaceDefaults(declaration, context.makeInner(defaultsWriter, defaultsExpr), objectLiteralStyle = true)
            defaultsWriter.toString().trim().removeSuffix(",").takeIf { it.isNotEmpty() }?.let { members.add(it) }
            // Its own list, not a static beside it: an object literal's constructor is the plain
            // Object every other literal shares, so a static there would answer for all of them
            // (#176). The list is the full closure — the frontend's, a classpath interface as
            // much as a source one — so carrying it here shadows nothing.
            val interfaces =
                KtoxAnalysis.implementedInterfaceNames(declaration)
                    ?: declaration.implementedSourceInterfaceNames { resolveSourceSymbols(it) }
            if (interfaces.isNotEmpty()) {
                members.add("__ktox_interfaces: [${interfaces.joinToString(", ") { "\"$it\"" }}]")
            }
            base = JsClassTranspiler.superConstructorCall(declaration, context)
        } else {
            base = null
        }

        val literal = if (members.isEmpty()) "{}" else "{ ${members.joinToString(", ")} }"
        val value =
            when {
                base != null && members.isEmpty() -> base
                base != null -> "Object.assign($base, $literal)"
                else -> literal
            }
        // The OUTER receivers the object's members reach through (`this@Outer.name(...)`, the
        // lowering's [KtoxLoweringPass.CAPTURED_OUTER_THIS]): inside a method shorthand `this`
        // is the object's own, so each outer instance is taken as a closure variable here, where
        // it is still in scope — under the alias the members read it by.
        val captured = e.getUserData(KtoxLoweringPass.CAPTURED_OUTER_THIS).orEmpty()
        fun capturing(expression: String): String {
            if (captured.isEmpty()) return expression
            val aliases = captured.joinToString(", ") { KtExpressionTranspiler.outerThisAlias(it) }
            val receivers = captured.joinToString(", ") { outerThisReference(it) }
            return "(($aliases) => ($expression))($receivers)"
        }
        if (initBlocks.isEmpty() && !builtInOrder) return capturing(value)

        val initWriter = writer.createInnerWriter().also { it.indent() }
        // `self`, not `this`: inside the arrow IIFE `this` is the enclosing scope's, and the init
        // statements' implicit receiver must be the object being built.
        val initExpr = JsExpressionTranspiler(initWriter, declaration, fileTranspiler, receiverAlias = "self")
        val initCtx = context.makeInner(initWriter, initExpr)
        for (member in body?.declarations.orEmpty()) {
            when (member) {
                is org.jetbrains.kotlin.psi.KtProperty -> {
                    if (!builtInOrder || member.getter?.bodyExpression != null) continue
                    val initializer = member.initializer ?: continue
                    val key = objectLiteralPropertyKey(member, e)
                    val slot = if (Regex("[A-Za-z_$][A-Za-z0-9_$]*").matches(key)) "self.$key" else "self[$key]"
                    initWriter.line("$slot = ${initExpr.asExpression(initializer, initCtx)};")
                }

                is org.jetbrains.kotlin.psi.KtAnonymousInitializer ->
                    when (val blockBody = member.body) {
                        is KtBlockExpression -> initExpr.transpileBlock(blockBody, initCtx)
                        null -> Unit
                        else -> initExpr.transpile(blockBody, initCtx)
                    }
            }
        }
        val inner = writer.indentOf(writer.currentIndent + 1)
        val closing = writer.indentOf(writer.currentIndent)
        return capturing("(() => {\n${inner}const self = $value;\n$initWriter${inner}return self;\n$closing})()")
    }

    /**
     * Renders an object-literal function member as a JS method shorthand `name(params) { body }`.
     *
     * Owned by the OBJECT, not the enclosing class: with the enclosing class as owner scope a bare
     * read of a sibling member emitted the ENCLOSING receiver, and `super.f()` dispatched through
     * the enclosing declaration's base. `receiverAlias` is dropped for the same reason — inside a
     * method shorthand `this` is the object, never an enclosing extension's `self` parameter. The
     * name and parameter list go through the shared resolution ([objectExpressionMemberName],
     * [JsFunctionTranspiler.buildParamList]) so @NativeName overrides and ES6 parameter defaults
     * behave as they do on every other emitted function.
     */
    /** An object expression's getter-only [property] as its accessor method, rendered as a member method is. */
    private fun transpileObjectLiteralGetter(
        property: org.jetbrains.kotlin.psi.KtProperty,
        owner: org.jetbrains.kotlin.psi.KtObjectDeclaration,
        context: TranspilerContext,
    ): String {
        val name = property.declaredNativeName("get") ?: "get${(property.name ?: "_").replaceFirstChar { it.uppercaseChar() }}"
        val innerWriter = writer.createInnerWriter().also { it.indent() }
        val innerExpr = JsExpressionTranspiler(innerWriter, owner, fileTranspiler, receiverAlias = null)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        when (val body = property.getter!!.bodyExpression) {
            is org.jetbrains.kotlin.psi.KtBlockExpression -> body.statements.forEach { innerExpr.transpile(it, innerCtx) }
            null -> Unit
            else -> innerWriter.line("return ${innerExpr.asExpression(body, innerCtx)};")
        }
        val closingIndent = writer.indentOf(writer.currentIndent)
        return "$name() {\n$innerWriter$closingIndent}"
    }

    private fun transpileObjectLiteralMethod(
        fn: org.jetbrains.kotlin.psi.KtNamedFunction,
        owner: org.jetbrains.kotlin.psi.KtObjectDeclaration,
        context: TranspilerContext,
    ): String {
        val name = fn.objectExpressionMemberName { resolveSourceSymbol(it) as? KtClassOrObject } ?: "_"
        val innerWriter = writer.createInnerWriter().also { it.indent() }
        val innerExpr = JsExpressionTranspiler(innerWriter, owner, fileTranspiler, receiverAlias = null)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        val params = JsFunctionTranspiler.buildParamList(fn, innerExpr, innerCtx, isExtension = false)
        val blockBody = fn.bodyBlockExpression
        if (blockBody != null) {
            blockBody.statements.forEach { innerExpr.transpile(it, innerCtx) }
        } else {
            fn.bodyExpression?.let { innerWriter.line("return ${innerExpr.asExpression(it, innerCtx)};") }
        }
        val closingIndent = writer.indentOf(writer.currentIndent)
        return "$name($params) {\n$innerWriter$closingIndent}"
    }

    override fun transpileReturn(
        e: KtReturnExpression,
        context: TranspilerContext,
    ): String {
        val returned = e.returnedExpression
        e.getUserData(KtoxLoweringPass.NON_LOCAL_EXIT)?.let { exit ->
            val value = returned?.let { ", v: ${asExpression(it, context)}" } ?: ""
            return "throw { __ktox_exit: __ktox_exit${exit.targetId}$value };"
        }
        return if (returned != null) "return ${asExpression(returned, context)}" else "return"
    }

    override fun transpileThrow(
        e: KtThrowExpression,
        context: TranspilerContext,
    ): String {
        val thrown = e.thrownExpression
        return if (thrown != null) "throw ${asExpression(thrown, context)}" else "throw new Error()"
    }

    override fun transpileBinaryWithTypeRHS(
        e: KtBinaryExpressionWithTypeRHS,
        context: TranspilerContext,
    ): String {
        val left = asExpression(e.left, context)
        // CORE classified the cast: `as?` has RUNTIME semantics (null on mismatch,
        // KTOX-ISSUES #10) — a primitive kind renders a typeof guard, a source class an
        // instanceof guard, an interface a membership test (see [jsInterfaceMembership]).
        // Erased targets (and every plain `as`) keep the type-only cast.
        // Against a reified T (core's REIFIED_TYPE_CHECK): the function's hidden descriptor parameter.
        e.getUserData(KtoxLoweringPass.REIFIED_TYPE_CHECK)?.let { return "((__v) => ktox_isOfType(__v, $it) ? __v : null)($left)" }
        e.getUserData(KtoxLoweringPass.SAFE_CAST_PRIMITIVE)?.let { kind ->
            return "((__v) => ktox_isKind(__v, \"$kind\") ? __v : null)($left)"
        }
        // Against an enum (core's ENUM_TYPE_CHECK): the value is one of its entries.
        e.getUserData(KtoxLoweringPass.ENUM_TYPE_CHECK)?.let { enum ->
            return "((__v) => ${jsEnumMembership("__v", enum)} ? __v : null)($left)"
        }
        e.getUserData(KtoxLoweringPass.SAFE_CAST_CLASS)?.let { cls ->
            return "((__v) => __v instanceof $cls ? __v : null)($left)"
        }
        e.getUserData(KtoxLoweringPass.SAFE_CAST_INTERFACE)?.let { iface ->
            val enums = e.getUserData(KtoxLoweringPass.ENUM_IMPLEMENTORS).orEmpty()
            return "((__v) => ${jsInterfaceMembership("__v", iface, enums)} ? __v : null)($left)"
        }
        // A plain `as` to a built-in kind THROWS on a mismatch (core's CHECKED_CAST_PRIMITIVE): it used to answer the
        // value unchecked. A cast to a class stays the pass-through core leaves it (see KtoxLoweringPass.classifySafeCast).
        val nullable = e.getUserData(KtoxLoweringPass.CHECKED_CAST_NULLABLE) == true
        e.getUserData(KtoxLoweringPass.CHECKED_CAST_PRIMITIVE)?.let { kind ->
            return "ktox_cast($left, \"$kind\", $nullable)"
        }
        return left
    }

    override fun transpileAnnotated(
        e: KtAnnotatedExpression,
        context: TranspilerContext,
    ): String = e.baseExpression?.let { asExpression(it, context) } ?: ""

    override fun transpileLabeled(
        e: KtLabeledExpression,
        context: TranspilerContext,
    ): String = e.baseExpression?.let { asExpression(it, context) } ?: ""

    override fun transpileIs(
        e: KtIsExpression,
        context: TranspilerContext,
    ): String {
        val expr = asExpression(e.leftHandSide, context)
        val neg = if (e.isNegated) "!" else ""
        // Against a reified T (core's REIFIED_TYPE_CHECK): the function's hidden descriptor parameter.
        e.getUserData(KtoxLoweringPass.REIFIED_TYPE_CHECK)?.let { return "${neg}ktox_isOfType($expr, $it)" }
        // Against a value class (core's VALUE_CLASS_KIND): its underlying value's kind.
        e.getUserData(KtoxLoweringPass.VALUE_CLASS_KIND)?.let { return "${neg}ktox_isKind($expr, \"$it\")" }
        // Against a standard library exception (core's STDLIB_EXCEPTION_CHECK): its name and supertype chain.
        e.getUserData(KtoxLoweringPass.STDLIB_EXCEPTION_CHECK)?.let { return "${neg}ktox_isException($expr, \"$it\")" }
        enumCheck(expr, e)?.let { return "$neg$it" }
        return "$neg${jsIsCheck(expr, e.typeReference?.text ?: "Object", e.getUserData(KtoxLoweringPass.ENUM_IMPLEMENTORS).orEmpty())}"
    }

    /** The check against an ENUM core stamped on [check] ([KtoxLoweringPass.ENUM_TYPE_CHECK]): the value is one of its entries. */
    fun enumCheck(
        operand: String,
        check: PsiElement,
    ): String? =
        check.getUserData(KtoxLoweringPass.ENUM_TYPE_CHECK)?.let { enum ->
            // An enum the file never names (core's ENUM_MAY_BE_ABSENT) is asked only where it is loaded.
            if (check.getUserData(KtoxLoweringPass.ENUM_MAY_BE_ABSENT) == true) {
                "(typeof $enum !== \"undefined\" && ${jsEnumMembership(operand, enum)})"
            } else {
                jsEnumMembership(operand, enum)
            }
        }

    /** Whether [operand] is an entry of the enum [name]: one of its values, by identity and by kind. */
    private fun jsEnumMembership(
        operand: String,
        name: String,
    ): String = "$name.values().includes($operand)"

    /**
     * The JS runtime check proving `operand is <rawType>` — ONE implementation for both `is`
     * expressions and `when` is-branches. Primitives and VALUE CLASSES (which erase to their
     * underlying value) discriminate by typeof — `instanceof Int` / `instanceof Item`
     * reference classes with no runtime representation (#132 sealed unions).
     */
    fun jsIsCheck(
        operand: String,
        rawType: String,
        // The enums whose entries are values of the type as well (core's ENUM_IMPLEMENTORS).
        enums: List<String> = emptyList(),
    ): String {
        val type = rawType.substringBefore('<').trimEnd('?').trim()
        // An integral type is a WHOLE number: `2.5 is Int` answered true on typeof alone. (A whole Double still
        // passes - one number type; documented.)
        if (type in INTEGRAL_IS_TYPES) return "Number.isInteger($operand)"
        // A Char is a one-character string here: `x is Char` was `instanceof Char`, a ReferenceError on a name no script
        // declares.
        if (type == "Char") return "ktox_isChar($operand)"
        val typeofName = KOTLIN_TYPE_TO_JS_TYPEOF[type] ?: valueClassUnderlyingJsTypeof(type)
        if (typeofName != null) return "(typeof $operand === \"$typeofName\")"
        // A Pair and a Triple extend Array here: a list is an array that is neither, and they are their own classes.
        if (type == "List" || type == "MutableList" || type == "Array") {
            return "ktox_isListValue($operand)"
        }
        if (type == "Collection" || type == "MutableCollection" || type == "Iterable") {
            return "(ktox_isListValue($operand) || $operand instanceof Set)"
        }
        if (type == "Pair") return "($operand instanceof ktox_Pair)"
        if (type == "Triple") return "($operand instanceof ktox_Triple)"
        if (type == "MutableMap" || type == "HashMap" || type == "LinkedHashMap") return "($operand instanceof Map)"
        if (type == "MutableSet" || type == "HashSet" || type == "LinkedHashSet") return "($operand instanceof Set)"
        // An interface is not a JS value, so `instanceof` it is a ReferenceError on the name that
        // was never declared — an ordinary `x is Marker` took the whole script down (#176).
        if (isSourceInterface(type)) return "((__v) => ${jsInterfaceMembership("__v", type, enums)})($operand)"
        return "($operand instanceof $type)"
    }

    /**
     * The class whose structural comparer decides ELEMENT equality for [receiver], or null when
     * identity already agrees with Kotlin — see [com.isycat.ktox.core.resolveElementComparerClass],
     * which is where the narrowness of that answer is argued. An element that is itself a collection
     * (core's ELEMENT_DEEP_EQUALITY) compares by its contents through the runtime's deep comparer, in
     * the same shape: `listOf(listOf(1), listOf(2)) - listOf(listOf(2))` removed nothing by identity.
     */
    internal fun elementComparer(receiver: KtExpression?): String? =
        receiver?.resolveElementComparerClass(fileTranspiler?.resolution)
            ?: receiver?.getUserData(KtoxLoweringPass.ELEMENT_DEEP_EQUALITY)?.let {
                if (it == "deepEqualsUnordered") "ktox_DeepUnorderedElements" else "ktox_DeepElements"
            }

    /** The KEY-equality half of [elementComparer], for a Map-typed [receiver]. */
    private fun keyComparer(receiver: KtExpression?): String? =
        receiver?.resolveKeyComparerClass(fileTranspiler?.resolution)

    /**
     * [elementComparer] asked of [call]'s own RESULT type — how a construction site (`toSet`,
     * `union`) names the element it dedupes when its receiver may type as something else entirely.
     */
    private fun callResultElementComparer(call: KtCallExpression): String? = elementComparer(callResultNode(call))

    /** [keyComparer] asked of [call]'s own RESULT type (`mapOf`, `groupBy`, `associateBy`, `toMap`). */
    private fun callResultKeyComparer(call: KtCallExpression): String? = keyComparer(callResultNode(call))

    /** The node whose type IS the call's result: the qualified parent for a selector, else the call. */
    private fun callResultNode(call: KtCallExpression): KtExpression =
        (call.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression == call } ?: call

    /**
     * The operator members the class of [expression] declares, or null when its type names no class
     * that declares any — see [com.isycat.ktox.core.KtFileTranspiler.operatorOverloadClasses], which
     * ktox-lua reads for the same question and JS had never asked.
     */
    fun declaredOperators(expression: KtExpression?): Set<String>? {
        val type =
            expression
                ?.let { com.isycat.ktox.core.KtoxAnalysis.typeFqnOf(it) }
                ?.trimEnd('?')
                ?.substringBefore('<')
                ?.substringAfterLast('.') ?: return null
        return fileTranspiler?.operatorOverloadClasses?.get(type)
    }

    /** Whether [typeName] resolves to a source INTERFACE, which has no JS runtime value. */
    private fun isSourceInterface(typeName: String): Boolean =
        fileTranspiler
            .resolveSymbols(typeName)
            .filterIsInstance<org.jetbrains.kotlin.psi.KtClass>()
            .firstOrNull()
            ?.isInterface() == true

    /**
     * Whether [operand] is an instance of the interface [name], read off the membership list its
     * class carries (see [JsClassTranspiler]'s `__ktox_interfaces`).
     *
     * Written inline rather than as a helper call: the plain JS target ships no runtime library, so
     * a helper would be a ReferenceError everywhere outside panorama. The list is the full closure
     * per declaration, so no chain walking is needed. Read off the value ITSELF first — an `object`
     * carries its own list, since its constructor is a plain Object shared with every literal.
     */
    private fun jsInterfaceMembership(
        operand: String,
        name: String,
        // The enums that implement the interface: an entry of one is a value of it, and carries no list.
        enums: List<String> = emptyList(),
    ): String =
        "$operand != null && (($operand.__ktox_interfaces || " +
            "($operand.constructor || {}).__ktox_interfaces || []).indexOf(\"$name\") >= 0" +
            enums.joinToString("") { " || ${jsEnumMembership(operand, it)}" } + ")"


    /**
     * The JS typeof of a SOURCE value class's single underlying property, or null when
     * [typeName] is not a resolvable source value class (#132 sealed unions).
     */
    private fun valueClassUnderlyingJsTypeof(typeName: String): String? {
        val cls =
            fileTranspiler
                .resolveSymbols(typeName)
                .filterIsInstance<org.jetbrains.kotlin.psi.KtClass>()
                .firstOrNull() ?: return null
        if (!cls.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.VALUE_KEYWORD)) return null
        val underlying =
            cls.primaryConstructor
                ?.valueParameters
                ?.singleOrNull()
                ?.typeReference
                ?.text
                ?.substringBefore('<')
                ?.trimEnd('?')
                ?.trim() ?: return null
        return KOTLIN_TYPE_TO_JS_TYPEOF[underlying]
    }

    override fun transpileCollectionLiteral(
        e: KtCollectionLiteralExpression,
        context: TranspilerContext,
    ): String {
        val items = e.getInnerExpressions().joinToString(", ") { asExpression(it, context) }
        return "[$items]"
    }

    override fun transpileBlockExpression(
        e: KtBlockExpression,
        context: TranspilerContext,
    ): String {
        // Body is one level deeper; closing brace aligns with the opening expression.
        val innerWriter = writer.createInnerWriter().also { it.indent() }
        val innerExpr = JsExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        val stmts = e.statements
        stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
        stmts.lastOrNull()?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
        val closingIndent = writer.indentOf(writer.currentIndent)
        return "(() => {\n$innerWriter$closingIndent})()"
    }

    override fun transpileIf(
        e: KtIfExpression,
        context: TranspilerContext,
        inline: Inline,
    ): String {
        val cond = asExpression(e.condition ?: return "/* if */", context)

        if (!inline.value) {
            // Expression context: ternary
            val thenExpr = e.then?.let { asExpression(it, context) } ?: "undefined"
            val elseExpr = e.`else`?.let { asExpression(it, context) } ?: "undefined"
            return "($cond ? $thenExpr : $elseExpr)"
        }

        writeIfChain(e, context, "if")
        return ""
    }

    private fun writeIfChain(
        e: KtIfExpression,
        context: TranspilerContext,
        keyword: String,
    ) {
        val cond = asExpression(e.condition ?: return, context)
        writer.beginBlock("$keyword ($cond)")
        val then = e.then
        if (then is KtBlockExpression) {
            transpileBlock(then, context)
        } else if (then != null) {
            transpile(then, context)
        }
        writer.endBlock()

        val elseExpr = e.`else`
        if (elseExpr is KtIfExpression) {
            writeIfChain(elseExpr, context, "else if")
        } else if (elseExpr != null) {
            writer.beginBlock("else")
            if (elseExpr is KtBlockExpression) {
                transpileBlock(elseExpr, context)
            } else {
                transpile(elseExpr, context)
            }
            writer.endBlock()
        }
    }

    override fun transpileWhen(
        e: KtWhenExpression,
        context: TranspilerContext,
        inline: Inline,
    ): String = fileTranspiler.getTranspiler(KtWhenTranspiler::class)?.transpile(e, context, inline) ?: ""

    override fun transpileLambda(
        e: KtLambdaExpression,
        context: TranspilerContext,
    ): String {
        val explicitParams = e.valueParameters
        val params =
            if (explicitParams.isNotEmpty()) {
                // See [jsLambdaParam]: a destructuring parameter is an array pattern, not `_`.
                explicitParams.mapIndexed { i, p -> jsLambdaParam(p, i) }.joinToString(", ")
            } else if (e.takesImplicitIt()) {
                "it"
            } else {
                ""
            }

        // Body is one level deeper; closing brace aligns with the opening expression so that
        // embedded lambdas format correctly when placed inside a writer.line(...) call
        // (which only indents the first line of a multi-line string).
        val innerWriter = writer.createInnerWriter().also { it.indent() }
        val innerExpr = JsExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        val body = e.bodyExpression
        if (body != null) {
            val stmts = body.statements
            stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
            stmts.lastOrNull()?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
        }
        val closingIndent = writer.indentOf(writer.currentIndent)
        // A receiver lambda (`T.() -> R`, the frontend's RECEIVER_LAMBDA) binds its receiver as the
        // leading `self`: the caller passes it first (`script(scope)` / `scope.script()` alike),
        // and `this` inside renders `self` — an arrow function has no `this` of its own to bind.
        // A scope function's block is rendered by its own shape (funcExpr), receiver and all.
        val allParams =
            if (e.thisRebinding() !is ThisRebinding.ReceiverLambda) {
                params
            } else if (params.isEmpty()) {
                "self"
            } else {
                "self, $params"
            }
        return "($allParams) => {\n$innerWriter$closingIndent}"
    }

    /**
     * Transpiles an anonymous function expression — `fun(a, b) { … }` or `fun(a) = expr` — to a JS arrow
     * function (arrow so it captures the enclosing `this`, like a lambda). Unlike a lambda, an anonymous
     * function does NOT implicitly return its last statement: a block body relies on explicit `return`s,
     * while an expression body (`= expr`) returns its value.
     */
    /**
     * A local `fun name(...)` inside a body — bound to a `const`, because it is CALLED by name.
     *
     * It used to render as the anonymous form, which threw the name away: the arrow was emitted as a
     * bare expression statement and every call to it was a ReferenceError at the first execution, from
     * a transpile with nothing to report.
     */
    private fun transpileLocalNamedFunction(
        e: KtNamedFunction,
        context: TranspilerContext,
    ): String {
        val name = e.name ?: return transpileAnonymousFunction(e, context)
        writer.line("const $name = ${transpileAnonymousFunction(e, context)};")
        return ""
    }

    override fun transpileAnonymousFunction(
        e: KtNamedFunction,
        context: TranspilerContext,
    ): String {
        val params = e.valueParameters.mapIndexed { i, p -> jsParamName(p.name, i) }.joinToString(", ")
        val innerWriter = writer.createInnerWriter().also { it.indent() }
        val innerExpr = JsExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        val blockBody = e.bodyBlockExpression
        if (blockBody != null) {
            blockBody.statements.forEach { innerExpr.transpile(it, innerCtx) }
        } else {
            e.bodyExpression?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
        }
        val closingIndent = writer.indentOf(writer.currentIndent)
        return "($params) => {\n$innerWriter$closingIndent}"
    }

    override fun transpileArrayAccess(
        e: KtArrayAccessExpression,
        context: TranspilerContext,
    ): String {
        val array = asExpression(e.arrayExpression, context)
        // Check whether the `get` operator has a @NativeName annotation, e.g. Panel.get →
        // @NativeName("FindChild").  If so, emit a direct method call on the receiver instead
        // of the plain bracket syntax, so that `panel["id"]` becomes `panel.FindChild("id")`
        // in the inline-script JS output.
        //
        // Guard: only apply when the receiver type can be concretely determined so that
        // plain array / list accesses (e.g. `parts[1]`) are not accidentally matched against
        // a same-file extension `get` whose receiver type is different.
        val receiverType = e.resolveArrayReceiverType(getOwnerClass())
        if (receiverType != null) {
            // Resolve the `get` operator's @NativeName against the *already-resolved* receiver
            // type. resolveArrayReceiverType handles imported top-level vals (e.g.
            // a global engine object), so overloaded `get` extensions are disambiguated by
            // receiver — DollarStatic?.get → FindChildInContext vs Panel?.get → FindChild —
            // rather than picked arbitrarily by re-deriving the receiver from the expression.
            val lookupReceiver =
                if (receiverType == "this") getOwnerClass()?.name ?: receiverType else receiverType.trimEnd('?')
            val nativeName = resolveNativeName("get", lookupReceiver)
            if (nativeName != null && nativeName != "get") {
                val args = e.indexExpressions.joinToString(", ") { asExpression(it, context) }
                // For nullable receiver types, use null-safe or ternary access based on the flag.
                return if (receiverType.endsWith("?")) {
                    guardedReceiver(array) {
                        if (fileTranspiler.useOptionalChaining) {
                            "$it?.$nativeName($args)"
                        } else {
                            "($it != null ? $it.$nativeName($args) : null)"
                        }
                    }
                } else {
                    "$array.$nativeName($args)"
                }
            }

            // No @NativeName, but the receiver may define a user `operator get` extension
            // (e.g. `operator fun DollarStatic?.get(id)`).  A custom Kotlin `get` is a function
            // call, NOT a JS `[]` index, so route to the scoped free function the library emits
            // (`DollarStatic_N_ext_get(receiver, id)`) — mirroring how `operator invoke` is
            // lowered.  Guarded by classpath evidence that the extension actually exists, so
            // plain array / list / map / string indexing still falls through to bracket access.
            if (hasExtensionFunction(lookupReceiver, "get")) {
                val args = e.indexExpressions.joinToString(", ") { asExpression(it, context) }
                val jsName = JsFileTranspiler.scopedExtensionFunctionName(lookupReceiver, "get")
                return "$jsName($array, $args)"
            }
        }
        // A MEMBER `operator fun get`. The extension face above was routed and this one never
        // was, so `v3[0]` emitted a bracket read on an object — a property named "0" that is not
        // there, answering undefined with nothing raised.
        if (declaredOperators(e.arrayExpression)?.contains("get") == true) {
            val args = e.indexExpressions.joinToString(", ") { asExpression(it, context) }
            return "$array.get($args)"
        }
        // Kotlin Map read `m[k]`: the runtime container is a real JS `Map` — bracket access is
        // a PROPERTY read (silently undefined), so the Map API must be emitted instead. Stores
        // (`m[k] = v`) are rewritten by transpileIndexedAssignment. A structural KEY goes through
        // the entry scan — `Map.get` keys on SameValueZero, so `mapOf(P(1) to "x")[P(1)]` read
        // `undefined`, indistinguishable from an absent entry.
        if (receiverIsMapOrSet(e.arrayExpression)) {
            val args = e.indexExpressions.joinToString(", ") { asExpression(it, context) }
            keyComparer(e.arrayExpression)?.let { eq ->
                return "((__e) => __e === undefined ? undefined : __e[1])" +
                    "(ktox_entryBy($array, $args, $eq.__ktox_eq))"
            }
            return "$array.get($args)"
        }
        val indices = e.indexExpressions.joinToString("][") { asExpression(it, context) }
        return "$array[$indices]"
    }

    override fun transpileIndexedAssignment(
        lhs: KtArrayAccessExpression,
        rhs: KtExpression,
        context: TranspilerContext,
    ): String? {
        // The write face of the member `operator get` above: `v3[0] = x` is `v3.set(0, x)`.
        if (declaredOperators(lhs.arrayExpression)?.contains("set") == true) {
            val args = lhs.indexExpressions.joinToString(", ") { asExpression(it, context) }
            val array = asExpression(lhs.arrayExpression, context)
            return "$array.set($args, ${asExpression(rhs, context)})"
        }
        // A bracket write on a real JS `Map` is a property write — the entry is silently lost.
        if (!receiverIsMapOrSet(lhs.arrayExpression)) return null
        val receiver = asExpression(lhs.arrayExpression, context)
        val key = lhs.indexExpressions.joinToString(", ") { asExpression(it, context) }
        // A structurally-equal key would otherwise become a SECOND entry, so `m[P(1)] = 2` after
        // `m[P(1)] = 1` left a two-entry map where Kotlin has one. The EXISTING key keeps the slot.
        keyComparer(lhs.arrayExpression)?.let { eq ->
            return "((__m, __k, __v) => { const __e = ktox_entryBy(__m, __k, $eq.__ktox_eq); " +
                "__m.set(__e === undefined ? __k : __e[0], __v); })" +
                "($receiver, $key, ${asExpression(rhs, context)})"
        }
        return "$receiver.set($key, ${asExpression(rhs, context)})"
    }

    override fun transpileDotFallback(
        e: KtDotQualifiedExpression,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(e.receiverExpression, context)
        val selector = e.selectorExpression
        return when (selector) {
            is KtCallExpression -> {
                val funcName = selector.calleeExpression?.text ?: return receiver
                // kotlin.random.Random -> Math.random forms (import-gated) - parity with
                // ktox-lua's ktox_random. Arrow-IIFE where a parameter is used twice so
                // side-effecting arguments evaluate exactly once (#110's lesson).
                if (fileTranspiler.usesKotlinRandom &&
                    (e.receiverExpression as? KtNameReferenceExpression)?.getReferencedName() == "Random"
                ) {
                    transpileKotlinRandomCall(funcName, selector, context)?.let { return it }
                }
                renderExtensionSelectorCall(e, receiver, funcName, selector, context)
                    ?: transpileDotCall(receiver, funcName, selector, context, e.receiverExpression)
            }

            is KtNameReferenceExpression -> {
                val propName = selector.getReferencedName()
                // A Char is a one-character JS string, so `c.code` read `undefined` — a NUMBER-shaped
                // hole that then flowed into arithmetic as NaN. Core typed the receiver (#235).
                e.stringSurfaceRejection()?.let { throw KtoxUnsupportedException(it) }
                e.charMember()?.let { return charMemberRead(it, receiver) }
                transpileDotProperty(receiver, propName, e.receiverExpression, e.isStdlibEligibleMember())
            }

            else -> {
                "$receiver.${selector?.text ?: ""}"
            }
        }
    }

    /**
     * Renders a selector CALL whose callee is an EXTENSION as the free call the extension emits
     * (`Receiver_N_ext_name(receiver, args)`), or null when the callee is not extension-routed and
     * the caller's own [transpileDotCall] rendering applies.
     *
     * SHARED by the plain-dot fallback and the safe-call fallback. The safe path used to delegate
     * straight to [transpileDotCall] — one level BELOW this routing — so `panel?.someExtension()`
     * emitted `panel.someExtension()`, a TypeError, while the direct call emitted the free face
     * (#184; the lua emitter had the identical hole in its temp-chain renderer).
     */
    /** The free-function name an extension called [name] emits under, or null when none is declared. */
    /**
     * This emitter's free-face name for extension [source] on receiver base [receiverBase] with
     * overload [suffix] appended: the routing tables (own declarations, imports, jar extensions)
     * decide the scoped name, so a call and its declaration cannot spell it differently.
     */
    internal fun extensionCallName(
        source: String,
        receiverBase: String?,
        suffix: String,
    ): String? {
        fileTranspiler.extensionFunctions[source]?.let { return it + suffix }
        val candidates = fileTranspiler.ambiguousExtensionFunctions[source] ?: return null
        return candidates
            .filter { receiverBase != null && it.first == receiverBase }
            .map { it.second }
            .distinct()
            .singleOrNull()
            ?.let { it + suffix }
    }

    /**
     * The scoped free face of a CLASSPATH extension the frontend bound [site] to
     * ([boundClasspathExtension]), composed as the library's declaration emitter composed it: the
     * receiver's resolved classifier, the Kotlin name, the overload suffix. Null when the call is
     * not one.
     */
    internal fun classpathExtensionFace(site: KtElement): String? {
        val emission = site.boundClasspathExtension() ?: return null
        return JsFileTranspiler.scopedExtensionFunctionName(emission.receiverClassifier, emission.name) + emission.suffix
    }

    /**
     * A named infix the frontend bound to a user function ([KtoxLoweringPass.RESOLVED_CALLEE]),
     * rendered as that call: a MEMBER as the method call, an EXTENSION as the scoped free
     * function its declaration emitted ([extensionCallName]). Null when nothing is stamped (a
     * stdlib operator) or the extension routes nowhere this emitter knows.
     */
    internal fun userInfixCall(
        e: KtBinaryExpression,
        left: String,
        right: String,
    ): String? {
        val callee = e.getUserData(KtoxLoweringPass.RESOLVED_CALLEE) ?: return null
        val opText = e.operationReference.text
        if (!callee.isExtension) return "$left.$opText($right)"
        // A CLASSPATH extension's face is its descriptor's, whatever the maps hold for the name:
        // left to them, a marker-free library's infix is emitted verbatim (`wisp says "hello"`), a
        // syntax error.
        classpathExtensionFace(e)?.let { return "$it($left, $right)" }
        val source = e.sourceCalleeName() ?: opText
        val base = e.getUserData(KtoxLoweringPass.CALL_EXTENSION_RECEIVER_BASE) ?: callee.receiverFqn?.substringAfterLast('.')
        val suffix = e.getUserData(KtoxLoweringPass.CALL_EXTENSION_OVERLOAD_SUFFIX).orEmpty()
        val name = extensionCallName(source, base, suffix) ?: return null
        return "$name($left, $right)"
    }

    private fun renderExtensionSelectorCall(
        qualified: KtQualifiedExpression,
        receiver: String,
        funcName: String,
        selector: KtCallExpression,
        context: TranspilerContext,
    ): String? {
        val receiverExpr = qualified.receiverExpression
        fun freeCall(jsName: String): String {
            val args = buildCallArgList(selector, context)
            return if (args.isEmpty()) "$jsName($receiver)" else "$jsName($receiver, $args)"
        }
        // CORE already decided this one: an extension-PROPERTY read the lowering rewrote to
        // `recv.<Prefix>_<name>()`, whose emitted implementation takes the receiver as its
        // ARGUMENT. The tree looks like a method call, and rendering it as one called a method no
        // plain object has (#247) — the stamp is what tells the two apart.
        if (qualified.getUserData(KtoxLoweringPass.FREE_FUNCTION_CALL) == true) {
            // Core's overload arbitration renamed the callee to ITS free-face spelling; this
            // emitter's is scoped differently (`Receiver_N_ext_name`), so compose the same choice
            // from the source name and the receiver base it stamped. A rewrite without the base
            // (an extension-property read, #247) keeps the name it carries.
            val base = stampedReceiverBase(selector)
            val source = selector.sourceCalleeName()
            val composed =
                if (base != null && source != null) {
                    extensionCallName(source, base, overloadSuffix(selector))
                        // The routing tables hold the extensions this file can see as extensions. A declaration they
                        // do not hold — an enum member core has not moved out yet when this file is lowered first —
                        // is named the way its own emitter names it, from the same receiver base and source name.
                        ?: (JsFileTranspiler.scopedExtensionFunctionName(base, source) + overloadSuffix(selector))
                } else {
                    null
                }
            return freeCall(composed ?: funcName)
        }
        // The maps below are keyed by NAME, so ANY extension of that name in the module claims the
        // call — including one the compiler never resolved to. A class member sitting beside a
        // same-named extension was routed into the extension's free face, receiver and all (#210),
        // and a call bound to the STANDARD LIBRARY's own `let { }`/`also { }` — no program callee,
        // a stamp — is a claim for a same-named program extension on the receiver's type. The
        // frontend already picked; when it says MEMBER or the stdlib's, this rendering does not
        // apply, and a CLASSPATH extension is its descriptor's face.
        if (selector.boundToStandardLibrary()) return null
        if (selector.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.isExtension == false) return null
        // A member's accessor a property read was rewritten to is that member's, whatever extension is spelled like it.
        if (selector.getUserData(KtoxLoweringPass.MEMBER_ACCESSOR_CALL) == true) return null
        classpathExtensionFace(selector)?.let { return freeCall(it) }
        // The overload core chose among same-receiver declarations rides as a suffix, exactly as
        // the declaration emitted it (a primitive receiver's prefix is this emitter's own).
        fileTranspiler.extensionFunctions[funcName]?.let { return freeCall(it + overloadSuffix(selector)) }
        // Same name visible on several receiver types → pick by the receiver's inferred
        // type (KTOX-ISSUES #16).
        val candidates = fileTranspiler.ambiguousExtensionFunctions[funcName] ?: return null
        return resolveAmbiguousExtensionName(funcName, candidates, receiverExpr, selector)
            ?.let { freeCall(it + overloadSuffix(selector)) }
    }

    /**
     * `Random.<fn>(...)` (kotlin.random.Random.Default) as a plain Math.random expression,
     * or null when the member has no JS mapping (falls through to the normal dot call and
     * fails loudly downstream). Seeded `Random(seed)` instances are not supported in JS.
     */
    private fun transpileKotlinRandomCall(
        funcName: String,
        call: KtCallExpression,
        context: TranspilerContext,
    ): String? {
        val args = call.valueArguments.mapNotNull { it.getArgumentExpression()?.let { a -> asExpression(a, context) } }
        return when (funcName) {
            "nextInt" ->
                when (args.size) {
                    0 -> "(Math.floor(Math.random() * 4294967296) - 2147483648)"
                    1 -> "Math.floor(Math.random() * (${args[0]}))"
                    else -> "((from, until) => from + Math.floor(Math.random() * (until - from)))(${args[0]}, ${args[1]})"
                }
            "nextDouble", "nextFloat" ->
                when (args.size) {
                    0 -> "Math.random()"
                    1 -> "(Math.random() * (${args[0]}))"
                    else -> "((from, until) => from + Math.random() * (until - from))(${args[0]}, ${args[1]})"
                }
            "nextBoolean" -> "(Math.random() < 0.5)"
            // A Long below a bound, or from one bound up to another; JS's number holds a Long only to 2^53 (documented).
            "nextLong" ->
                when (args.size) {
                    0 -> "ktox_randomLong()"
                    1 -> "Math.floor(Math.random() * (${args[0]}))"
                    else -> "((from, until) => from + Math.floor(Math.random() * (until - from)))(${args[0]}, ${args[1]})"
                }
            // The low `bitCount` bits random, as an Int; and an array of random bytes.
            "nextBits" -> args.singleOrNull()?.let { "ktox_randomBits($it)" }
            "nextBytes" -> args.singleOrNull()?.let { "ktox_randomBytes($it)" }
            else -> null
        }
    }

    override fun transpileSafeDotFallback(
        e: KtSafeQualifiedExpression,
        context: TranspilerContext,
    ): String {
        val receiverText = asExpression(e.receiverExpression, context)
        return guardedReceiver(receiverText) { renderSafeDot(e, it, context) }
    }

    private fun renderSafeDot(
        e: KtSafeQualifiedExpression,
        receiver: String,
        context: TranspilerContext,
    ): String {
        val selector = e.selectorExpression
        return when (selector) {
            is KtCallExpression -> {
                val funcName = selector.calleeExpression?.text ?: return receiver
                // ONE selector-rendering path (#140): the selector of a safe call renders exactly
                // as the plain-dot fallback renders it — [renderExtensionSelectorCall] for an
                // extension callee, else [transpileDotCall] (stdlib lowerings, scope-function
                // inlining, plain core-renamed member calls) — wrapped in the null guard. Keeping a
                // SECOND raw path here meant safe-called stdlib kept its Kotlin name
                // (`units?.forEachIndexed` was a TypeError, with the Kotlin (index, element) param
                // order). #140 delegated to transpileDotCall, one level BELOW the extension routing,
                // so a safe-called extension still emitted method dispatch on the receiver (#184).
                renderExtensionSelectorCall(e, receiver, funcName, selector, context)
                    ?.let { return "($receiver != null ? $it : null)" }
                val innerWriter = writer.createInnerWriter().also { it.indent() }
                val innerExpr = JsExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
                val innerCtx = context.makeInner(innerWriter, innerExpr)
                val rendered =
                    innerExpr.transpileDotCall(receiver, funcName, selector, innerCtx, e.receiverExpression)
                val statements = "$innerWriter"
                when {
                    statements.isNotBlank() -> {
                        // A statement-form lowering (add/remove/clear/…): the guard must cover
                        // the statements too — render as a guarded IIFE.
                        val indent = writer.indentOf(writer.currentIndent)
                        val tail = if (rendered.isEmpty()) "" else "$indent    return $rendered;\n"
                        "($receiver != null ? (() => {\n$statements$tail$indent})() : null)"
                    }
                    fileTranspiler.useOptionalChaining && rendered.startsWith("$receiver.") ->
                        "$receiver?.${rendered.removePrefix("$receiver.")}"
                    else -> "($receiver != null ? $rendered : null)"
                }
            }

            is KtNameReferenceExpression -> {
                val propName = selector.getReferencedName()
                val resolved = transpileDotProperty(receiver, propName, e.receiverExpression)
                val prefix = "$receiver."
                if (!resolved.startsWith(prefix)) {
                    // The lowering produced a NON-member form (an enum sidecar lookup, a Math.*
                    // wrap, an Array.from) — guard it whole. The old "defensive" fallback here
                    // re-emitted the raw member instead, silently UNDOING the lowering on every
                    // safe call: `Prestige.of(t)?.name` kept `.name` while the plain-dot form got
                    // the sidecar, and the two forms of one expression disagreed at runtime.
                    "($receiver != null ? $resolved : null)"
                } else {
                    val memberPart = resolved.removePrefix(prefix)
                    if (fileTranspiler.useOptionalChaining) {
                        "$receiver?.$memberPart"
                    } else {
                        "($receiver != null ? $receiver.$memberPart : null)"
                    }
                }
            }

            else -> {
                val sel = selector?.text ?: ""
                if (fileTranspiler.useOptionalChaining) {
                    "$receiver?.$sel"
                } else {
                    "($receiver != null ? $receiver.$sel : null)"
                }
            }
        }
    }

    /**
     * Renders a qualified property getter call for JavaScript.
     * Called by core when @NativeName resolves to a function-call getter.
     */
    override fun transpileQualifiedPropertyRead(
        qualified: KtQualifiedExpression,
        access: PropertyAccessInfo,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(qualified.receiverExpression, context)
        // An extension property's getter is a FREE function taking the receiver as its ARGUMENT
        // (#86 for a native receiver, #247 for the program's own classes): the object carries no
        // such method, so the member form is a TypeError.
        if (access.isFreeFunction) {
            return if (qualified is KtSafeQualifiedExpression) {
                guardedReceiver(receiver) { "($it != null ? ${access.name}($it) : null)" }
            } else {
                "${access.name}($receiver)"
            }
        }
        val member = "${access.name}()"
        return if (qualified is KtSafeQualifiedExpression) {
            guardedReceiver(receiver) {
                if (fileTranspiler.useOptionalChaining) "$it?.$member" else "($it != null ? $it.$member : null)"
            }
        } else {
            "$receiver.$member"
        }
    }

    /**
     * Handles method calls on a receiver — maps Kotlin stdlib methods to their JS equivalents.
     */
    /**
     * Whether the call site asked for case-insensitive matching — core's resolved answer, since a
     * positional `true` is indistinguishable from a startIndex in a rendered argument list.
     *
     * A literal `ignoreCase = false` is the default spelled out, and needs no lowering at all.
     */
    /**
     * True when this argument is a literal that cannot be empty: a Char constant, or a string with at least one entry and
     * no interpolation. JS's own split and join agree with Kotlin only for a non-empty needle, and this is the one case
     * the emitter can see without evaluating anything.
     */
    private fun KtExpression.isNonEmptyLiteral(): Boolean =
        this is KtConstantExpression ||
            (
                this is KtStringTemplateExpression &&
                    entries.isNotEmpty() &&
                    entries.none { it is KtSimpleNameStringTemplateEntry || it is KtBlockStringTemplateEntry }
            )

    /**
     * Kotlin's findAnyOf, or findLastAnyOf when [last], over [receiver]: the runtime's ktox_findAnyOf, which its
     * ktox_split searches through as well. [start] is `undefined` for Kotlin's default, and [ignoreCase] is read at run
     * time. Kotlin defines indexOfAny and lastIndexOfAny as this call's index.
     */
    private fun findAnyOfCall(
        last: Boolean,
        receiver: String,
        strings: String,
        start: String,
        ignoreCase: String,
    ): String = "ktox_findAnyOf($receiver, $strings, $start, $ignoreCase, $last)"

    /** How a String member's `ignoreCase` argument reads: absent or `false`, `true`, or a value known only at run time. */
    private sealed interface CaseFlag {
        data object Off : CaseFlag

        data object On : CaseFlag

        /** A non-literal flag, rendered as [js] and read when the call runs. */
        data class Dynamic(
            val js: String,
        ) : CaseFlag
    }

    /**
     * The call's `ignoreCase`. A literal decides the lowering here; anything else is read at run time, because taking every
     * non-literal flag as true searched case-blind exactly when the value held false.
     */
    private fun caseFlag(
        call: KtCallExpression,
        context: TranspilerContext,
    ): CaseFlag {
        val arg = call.stdlibArgument("ignoreCase") ?: return CaseFlag.Off
        return when (arg.text.trim()) {
            "false" -> CaseFlag.Off
            "true" -> CaseFlag.On
            else -> CaseFlag.Dynamic(asExpression(arg, context))
        }
    }

    /** A rendered operand, lowercased — the case-insensitive comparison both sides go through. */
    private fun String.lowered(): String = "$this.toLowerCase()"

    /**
     * Kotlin's `trim`/`trimStart`/`trimEnd` argument as a JS PREDICATE over one character: the
     * `predicate` overload's lambda as it stands, or a membership test built from the `chars` vararg.
     * Null for the no-argument (whitespace) spelling.
     */
    private fun charPredicateArgument(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String? {
        call.stdlibArgument("predicate")?.let { predicate ->
            return when (predicate) {
                is KtLambdaExpression -> transpileLambda(predicate, context)
                else -> asExpression(predicate, context)
            }
        }
        val arguments = call.stdlibVarargArguments("chars")
        if (arguments.isEmpty()) return null
        if (arguments.any { spreadPrefix(it).isNotEmpty() }) return "((__c) => [${varargElements(arguments, context)}].includes(__c))"
        val chars = arguments.map { asExpression(it, context) }
        return "((__c) => ${chars.joinToString(" || ") { "__c === $it" }})"
    }

    /** A vararg's arguments as the elements of an array literal: a `*spread` argument's own elements spread into it. */
    private fun varargElements(
        arguments: List<KtExpression>,
        context: TranspilerContext,
    ): String = arguments.joinToString(", ") { spreadPrefix(it) + asExpression(it, context) }

    /**
     * A parser IIFE with Kotlin's contract: an optional sign, at least one digit VALID IN THE RADIX,
     * nothing else, and null outside [floor]…[bound].
     *
     * `parseInt` alone answers none of that — it is prefix-lenient ("12abc" → 12), radix-blind when the
     * radix is dropped, and range-blind ("2147483648" is not an Int and Kotlin says so).
     */
    private fun radixParser(
        bound: String,
        floor: String,
    ): String =
        "((__v, __r) => { const __alpha = \"0123456789abcdefghijklmnopqrstuvwxyz\".substring(0, __r); " +
            "let __b = __v; let __sign = 1; " +
            "if (__b.charAt(0) === \"+\") { __b = __b.substring(1); } " +
            "else if (__b.charAt(0) === \"-\") { __sign = -1; __b = __b.substring(1); } " +
            "if (__b.length === 0) return null; " +
            "for (const __c of __b.toLowerCase()) { if (__alpha.indexOf(__c) === -1) return null; } " +
            "const __n = __sign * parseInt(__b, __r); " +
            "return (__n > $bound || __n < $floor) ? null : __n; })"

    /**
     * A `Char` member READ (`c.code`), rendered against the one-character string a Kotlin Char is.
     *
     * [receiver] is interpolated once per use, so every shape here uses it exactly once — a Char
     * receiver is routinely a call (`s.first().code`).
     */
    /** [rendered], a sum answering an Int (core's INT_SUM), wrapped at 32 bits. */
    private fun wrappedIntSum(
        call: KtCallExpression,
        rendered: String,
    ): String = if (call.getUserData(KtoxLoweringPass.INT_SUM) == true) "($rendered | 0)" else rendered

    /**
     * A NUMBER's `toInt`/`toLong`/`toShort`/`toByte`, by what it was (core's NUMERIC_CONVERSION_FROM): from an
     * integral number Kotlin keeps the low bits (`3000000000L.toInt()` is -1294967296, which `| 0` is); from a
     * floating one it truncates toward zero and SATURATES (`1e10.toInt()` is 2147483647, NaN is 0), which
     * `parseInt` did not - it answered 10000000000. An unstamped receiver keeps the parse it had.
     */
    private fun numericToIntegral(
        call: KtCallExpression,
        funcName: String,
        receiver: String,
    ): String {
        val from = call.getUserData(KtoxLoweringPass.NUMERIC_CONVERSION_FROM) ?: return "parseInt($receiver, 10)"
        val floating = from == "Double" || from == "Float"
        val asInt = if (floating) "ktox_toInt32($receiver)" else "($receiver | 0)"
        return when (funcName) {
            "toInt" -> asInt
            "toLong" -> if (floating) "ktox_toInt64($receiver)" else receiver
            "toShort" -> "(($asInt << 16) >> 16)"
            else -> "(($asInt << 24) >> 24)"
        }
    }

    private fun charMemberRead(
        member: String,
        receiver: String,
    ): String =
        when (member) {
            "code" -> "$receiver.charCodeAt(0)"
            else -> error("ktox: no JS rendering for the Char member '$member' — core stamped it CHAR_MEMBER")
        }

    /**
     * A `Char` member CALL, rendered against the one-character string a Kotlin Char is.
     *
     * The predicates are Unicode-correct here (`\p{L}`, `\p{Lu}`, `\p{Nd}`) because a JS regex can be;
     * ktox-lib.lua's twins are ASCII and say so loudly above U+007F rather than answering `false` for
     * a letter lua cannot classify. Both agree on every ASCII input, which is the whole of the
     * addon-facing surface.
     */
    private fun charMemberCall(
        member: String,
        receiver: String,
        args: String,
    ): String =
        when (member) {
            "uppercaseChar" -> "$receiver.toUpperCase()"
            "lowercaseChar" -> "$receiver.toLowerCase()"
            "isDigit" -> "(/^\\p{Nd}$/u.test($receiver))"
            "isLetter" -> "(/^\\p{L}$/u.test($receiver))"
            "isLetterOrDigit" -> "(/^[\\p{L}\\p{Nd}]$/u.test($receiver))"
            "isWhitespace" -> "(/^\\s$/u.test($receiver))"
            "isUpperCase" -> "(/^\\p{Lu}$/u.test($receiver))"
            "isLowerCase" -> "(/^\\p{Ll}$/u.test($receiver))"
            // Kotlin's digitToInt THROWS on a non-digit and honours a radix; `charCodeAt() - 48`
            // would answer a negative number for '!' and 17 for 'A'.
            "digitToInt", "digitToIntOrNull" -> {
                val onBad =
                    if (member.endsWith("OrNull")) {
                        "null"
                    } else {
                        // Kotlin's is an IllegalArgumentException, which a clause naming it has to take.
                        val bad =
                            ktoxExceptionValue("IllegalArgumentException", "\"ktox: '\" + __c + \"' is not a digit\"")
                        "(() => { throw $bad; })()"
                    }
                "((__c, __r) => { const __d = parseInt(__c, __r); " +
                    "return Number.isNaN(__d) ? $onBad : __d; })($receiver, ${args.ifEmpty { "10" }})"
            }
            // Int.digitToChar answers the digit VALUE's character, which is not `String(n)` above 9.
            "digitToChar" -> {
                val bad =
                    ktoxExceptionValue(
                        "IllegalArgumentException",
                        "\"ktox: \" + __n + \" is not a digit in radix \" + __r",
                    )
                "((__n, __r) => { if (__n < 0 || __n >= __r) throw $bad; " +
                    "return __n.toString(__r).toUpperCase(); })($receiver, ${args.ifEmpty { "10" }})"
            }
            "toChar" -> receiver
            // An INTEGRAL receiver, told apart by core: `97.toChar()` builds the character, and
            // emitting the receiver alone answered the number 97. The source spelling `97.toChar()`
            // was a JS syntax error besides, which took the whole file with it.
            "charFromCode" -> "String.fromCharCode($receiver)"
            else -> error("ktox: no JS rendering for the Char member '$member' — core stamped it CHAR_MEMBER")
        }

    private fun transpileDotCall(
        receiver: String,
        funcName: String,
        call: KtCallExpression,
        context: TranspilerContext,
        receiverExpr: KtExpression? = null,
        charSequenceExploded: Boolean = false,
    ): String {
        // kotlin.math receiver EXTENSIONS: x.pow(y) -> Math.pow(x, y), x.roundToInt() -> Math.round(x)
        // — for a call the frontend bound to the standard library's function. Keyed on the file's
        // `kotlin.math` import and the callee's name, a program member named `pow` becomes
        // `Math.pow(v, 2)` the moment the file imports any math function.
        if (call.boundToStandardLibrary()) {
            when (funcName) {
                "pow" ->
                    call.valueArguments.firstOrNull()?.getArgumentExpression()?.let { exp ->
                        return "Math.pow($receiver, ${asExpression(exp, context)})"
                    }
                // Half up like Math.round, but SATURATED and refusing NaN (Kotlin throws IllegalArgumentException).
                "roundToInt" -> if (call.valueArguments.isEmpty()) return "ktox_roundToInt32($receiver)"
                "roundToLong" -> if (call.valueArguments.isEmpty()) return "ktox_roundToInt64($receiver)"
                // A double's neighbours, its sign copied from another, its IEEE remainder: the runtime's, which read
                // the double's bits; JS's Math has none of them.
                "nextUp", "nextDown" -> if (call.valueArguments.isEmpty()) return "ktox_$funcName($receiver)"
                "nextTowards", "withSign", "IEEErem" ->
                    call.valueArguments.singleOrNull()?.getArgumentExpression()?.let { other ->
                        return "ktox_$funcName($receiver, ${asExpression(other, context)})"
                    }
            }
        }
        // Individual-argument transpile for lowerings that place args in distinct slots. NEVER
        // split the joined `args` string on commas - an argument containing a call with its own
        // commas (e.g. `parseInt(x, 10)` from a nested .toInt()) shatters into fragments.
        fun argAt(
            index: Int,
            fallback: String,
        ): String =
            call.valueArguments
                .getOrNull(index)
                ?.getArgumentExpression()
                ?.let { asExpression(it, context) }
                ?: fallback

        /**
         * The argument occupying stdlib parameter [paramName], or null when the call site omitted it
         * (leaving Kotlin's default to the lowering). Read BY NAME first, then as the [index]-th
         * argument the call site did not name — `s.substringBefore(missingDelimiterValue = "?",
         * delimiter = "_")` is legal Kotlin, and a purely positional read would swap the two.
         */
        fun paramArg(
            paramName: String,
            index: Int,
        ): String? {
            call.valueArguments
                .firstOrNull { it.getArgumentName()?.asName?.identifier == paramName }
                ?.getArgumentExpression()
                ?.let { return asExpression(it, context) }
            // A LAMBDA argument never fills a positional non-lambda slot. PSI `valueArguments`
            // concatenates the trailing-syntax lambda with the parenthesized list, so an unfiltered
            // positional read handed it to whatever slot it happened to land in:
            // `joinToString(", ") { it.uppercase() }` put the transform in `prefix`, and the lambda's
            // SOURCE TEXT was string-concatenated into the answer.
            return call.valueArguments
                .filter { it.getArgumentName() == null && it.getArgumentExpression() !is KtLambdaExpression }
                .getOrNull(index)
                ?.getArgumentExpression()
                ?.let { asExpression(it, context) }
        }
        val trailingLambda =
            call.lambdaArguments.firstOrNull()?.getLambdaExpression()
                ?: call.valueArguments
                    .lastOrNull()
                    ?.takeIf { it.getArgumentExpression() is KtLambdaExpression }
                    ?.let { it.getArgumentExpression() as KtLambdaExpression }
        val regularArgs =
            call.valueArguments.filter {
                it.getArgumentExpression() !is KtLambdaExpression
            }
        val args =
            regularArgs.joinToString(", ") {
                it.getArgumentExpression()?.let { arg -> asExpression(arg, context) } ?: ""
            }
        // True when the call site passes a callable reference or a plain function value as
        // a positional (non-lambda) argument — e.g. `all(::isCute)` or `filter(Cat::isCute)`.
        val hasFuncArg: Boolean = trailingLambda == null && regularArgs.isNotEmpty()

        fun lambdaStr(
            paramOverride: String? = null,
            implicitReturn: Boolean = false,
            jsParamsOverride: String? = null,
        ): String {
            // A caller that may be handed a function VALUE instead of a literal goes through
            // [funcExpr]; reaching here without a lambda emitted `()`, a SyntaxError that took the
            // whole script down with it.
            if (trailingLambda == null) {
                throw KtoxUnsupportedException("ktox: `$funcName` has no lambda to render here")
            }
            val params = trailingLambda.valueParameters
            val jsParams =
                jsParamsOverride ?: when {
                    // A destructuring parameter renders as an ARRAY PATTERN — its component names
                    // were dropped entirely before, so they read as free identifiers at runtime.
                    params.isNotEmpty() -> params.mapIndexed { i, p -> jsLambdaParam(p, i) }.joinToString(", ")
                    paramOverride != null -> paramOverride
                    trailingLambda.takesImplicitIt() -> "it"
                    else -> ""
                }
            val innerWriter = writer.createInnerWriter().also { it.indent() }
            val innerExpr = JsExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
            val innerCtx = context.makeInner(innerWriter, innerExpr)
            if (implicitReturn) {
                val stmts = trailingLambda.bodyExpression?.statements ?: emptyList()
                stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
                stmts.lastOrNull()?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
            } else {
                trailingLambda.bodyExpression?.let { innerExpr.transpileBlock(it, innerCtx) }
            }
            return "($jsParams) => {\n$innerWriter${writer.indentOf(writer.currentIndent)}}"
        }

        /**
         * Returns the predicate/mapper expression for higher-order functions.
         *
         * When the call has a trailing lambda (most common Kotlin style), renders it as
         * an arrow-function via [lambdaStr].  When the argument is a callable reference
         * or a plain function value ([hasFuncArg] is true, e.g. `all(::isCute)`), returns
         * the already-transpiled [args] string directly — e.g. `Cat.isCute`.
         * This ensures that constructs like `sequenceOf(Cat()).all(::isCute)` correctly
         * emit `KtoxSequence.of([new Cat()]).every(Cat.isCute)` rather than `.every()`.
         *
         * Note: [implicitReturn] only applies to trailing-lambda path; it has no effect
         * when [hasFuncArg] is true (callable ref is passed through as-is).
         */
        fun funcExpr(
            paramOverride: String? = "it",
            implicitReturn: Boolean = true,
        ): String = if (trailingLambda != null) lambdaStr(paramOverride, implicitReturn) else args

        // JS param list for the *Indexed family. Kotlin's lambda is `(index, element)`, but a JS
        // Array callback (forEach/map) passes `(element, index)` — so the emitted arrow lists the
        // element name FIRST and the index name SECOND, binding each Kotlin param to the JS slot
        // that actually carries its value.
        fun indexedJsParams(): String {
            val params = trailingLambda?.valueParameters ?: emptyList()
            // [jsLambdaParam], not a bare name: the ELEMENT of an *Indexed lambda destructures as often
            // as any other (`forEachIndexed { i, (a, b) -> … }` over pairs), and naming it dropped the
            // pattern — the components read as free identifiers and threw on first use.
            val indexName = params.getOrNull(0)?.let { jsLambdaParam(it, 0) } ?: "__i"
            val elementName = params.getOrNull(1)?.let { jsLambdaParam(it, 1) } ?: "__e"
            return "$elementName, $indexName"
        }

        /**
         * The *Indexed callback for an Array method, whose callback order is `(element, index)` where
         * Kotlin's is `(index, element)`. A lambda LITERAL gets its parameters listed in JS order by
         * [indexedJsParams]; a function VALUE has no parameters to relist, so it is wrapped in an
         * adapter that swaps them.
         */
        fun indexedFuncExpr(implicitReturn: Boolean): String =
            if (trailingLambda != null) {
                lambdaStr(implicitReturn = implicitReturn, jsParamsOverride = indexedJsParams())
            } else {
                "(__e, __i) => ($args)(__i, __e)"
            }

        // Every argument as the callee takes it: the list [plainDotCall] renders. A call through a function VALUE
        // takes the same list. It rendered the non-lambda arguments alone, so its trailing block went nowhere and
        // `twice.invoke(1) { 2 }` emitted `twice(1)`.
        fun callArguments(): String {
            // Render EVERY parenthesized argument IN PLACE — a lambda literal in the middle of
            // the list must survive (KTOX-ISSUES #41: `regularArgs` filtered ALL lambdas out and
            // only the trailing one was re-appended, so mid-list callbacks silently vanished and
            // every later argument misbound). A trailing-syntax lambda block still comes last.
            // CRUCIAL: PSI `valueArguments` CONCATENATES the parenthesized list with the
            // trailing-syntax lambda arguments (KtLambdaArgument IS-A KtValueArgument), so the
            // trailing block must be excluded here or it renders TWICE — in place AND re-appended
            // below (pocket2 KTOX-ISSUES #52: `p.SetPanelEvent("x") { … }` emitted
            // `SetPanelEvent("x", fn, fn)` and the engine rejected the arity).
            // DECLARATION order, not source order. A named argument on a method call was emitted
            // exactly where it was written, so `apply(name = "x")` against
            // `apply(caster = null, ability = null, name, table = null)` became `apply("x")` — the
            // name in the caster's slot (#210). The reorderer drops the trailing-syntax lambda
            // itself (re-appended below) and keeps every other argument, lambda literals included.
            val reordered =
                KtArgumentReorderer
                    .reorderArgumentsWithPlaceholders(call, fileTranspiler)
                    .toMutableList()
            if (call.lambdaArguments.isEmpty()) {
                // An omitted TRAILING slot needs no argument at all — JS applies the default.
                while (reordered.isNotEmpty() && reordered.last() == null) reordered.removeLast()
            } else if (reordered.isNotEmpty() && reordered.last() == null) {
                // The lambda owns the LAST parameter, so drop exactly its placeholder. No further:
                // an interior omitted default must survive as `undefined` or the appended block
                // collapses into that slot instead (KTOX-ISSUES #52).
                //
                // The isNotEmpty() guard is load-bearing: `lastOrNull()` answers null for an EMPTY
                // list too, and a stdlib callee the reorderer knows no parameters for (`list.removeAll
                // { … }`) reordered to exactly that — `removeLast()` on an empty list threw
                // NoSuchElementException with a NULL message, surfacing as `Failed to transpile
                // View.kt: null`, no line, no expression (KTOX-ISSUES #220).
                reordered.removeLast()
            }
            val positional =
                reordered.joinToString(", ") { argExpr ->
                    when (argExpr) {
                        null -> "undefined"
                        is KtLambdaExpression -> withValueStamps(argExpr, transpileLambda(argExpr, context), context)
                        else -> spreadPrefix(argExpr) + asExpression(argExpr, context)
                    }
                }
            // The trailing block renders as any lambda argument does ([transpileLambda]): a receiver
            // lambda (`T.() -> R`) binds its receiver as the leading `self` there, which the hand-built
            // stdlib shape ([lambdaStr]) never declared — `h.through { n }` read `self` off nothing.
            if (call.lambdaArguments.isEmpty()) return positional
            val lambda =
                call.lambdaArguments.firstOrNull()?.getLambdaExpression()?.let {
                    withValueStamps(it, transpileLambda(it, context), context)
                } ?: lambdaStr(implicitReturn = true)
            return if (positional.isEmpty()) lambda else "$positional, $lambda"
        }

        // The plain method call — the `else` of the stdlib `when`, and the ONLY path when core
        // classified this call as NOT stdlib-eligible (a user symbol claims the name). [funcName] is the
        // FINAL callee name, already resolved by CORE and passed in.
        fun plainDotCall(): String {
            val callArgs = callArguments()
            return if (callArgs.isEmpty()) "$receiver.$funcName()" else "$receiver.$funcName($callArgs)"
        }
        // A FUNCTION VALUE's explicit `.invoke(...)` is a CALL — core classified it as one, and a JS
        // function has no `.invoke` member, so the method form was a TypeError. Before the stdlib gate:
        // the receiver is a user's own property, so nothing below this claims the name.
        if (call.getUserData(KtoxLoweringPass.FUNCTION_VALUE_INVOKE) == true) return "$receiver(${callArguments()})"
        // `value.fn(args)` on a function VALUE typed `T.() -> R`: the qualifier is the function's
        // first argument — the method form was `fn is not a function` on the value.
        if (call.getUserData(KtoxLoweringPass.RECEIVER_FUNCTION_VALUE_CALL) == true) {
            return if (args.isEmpty()) "$funcName($receiver)" else "$funcName($receiver, $args)"
        }
        // An implicit `operator fun invoke` on a PROPERTY's value (`h.handle(5)`), classified by
        // core as on the bare face: the value is an object, so the method form is "not a
        // function" — the class's own `invoke` is the call. lua rides the emitted `__call`.
        if (call.getUserData(KtoxLoweringPass.OPERATOR_INVOKE_CALL) == true) {
            return if (args.isEmpty()) "$receiver.$funcName.invoke()" else "$receiver.$funcName.invoke($args)"
        }
        if (!call.isStdlibEligibleCall()) {
            rejectUnloweredStandardLibraryCall(call, funcName)
            return plainDotCall()
        }

        // A Grouping operation core classified (`groupingBy { }.eachCount()` and the rest): its runtime helper, handed the
        // grouping, the call's arguments and, for a key that compares structurally, the key comparer. A To form's result is
        // its destination, whose key type names the comparer.
        call.groupingOp()?.let { op ->
            val keyed = if (op.hasDestination) call.valueArguments.firstOrNull()?.getArgumentExpression() else callResultNode(call)
            val eq = keyComparer(keyed)?.let { "$it.__ktox_eq" }
            return "ktox_grouping_${op.helper}(" + listOfNotNull(receiver, callArguments().ifEmpty { null }, eq).joinToString(", ") + ")"
        }

        // Core resolved the OVERLOAD and found no rendering for it. This has to fire BEFORE the
        // name-keyed lowerings below, not in their fall-through: `contains`, `replace`, `replaceFirst`
        // and `split` all HAVE a lowering for their plain-String overload, so their Regex overload
        // reached that lowering and emitted `new Regex(...)` — a ReferenceError, since JS has no such
        // binding — while the guard at the bottom never saw the call (#235).
        call.stringSurfaceRejection()?.let { throw KtoxUnsupportedException(it) }

        // Kotlin's `Regex` has no JS binding at all: `Regex("b")` emitted `new Regex("b")`, a
        // ReferenceError, and `s.matches(...)`/`replace(Regex, …)`/`split(Regex)` all led there. JS
        // does have `RegExp`, but Kotlin's Regex is a CLASS with find/groups/matchEntire behind it, so
        // lowering the constructor alone would trade a loud ReferenceError for a silent partial API.
        // Refused until the class has a lowering; the lua target answers this one (with lua patterns).
        call.engineMember()?.let { member ->
            // The printf formatter the runtime has (ktox_format, Java's spec).
            if (member == "format") return "ktox_format($receiver${if (args.isNotEmpty()) ", $args" else ""})"
            // Kotlin's Regex is the runtime's ktox_Regex: `toRegex()` builds one (core's REGEX_VALUE carries the
            // options), and a String member taking a Regex is the object's method with the string first.
            if (member == "toRegex") return "new ktox_Regex($receiver${jsRegexFlags(call.getUserData(KtoxLoweringPass.REGEX_VALUE) ?: "")})"
            val rendered = call.valueArguments.mapNotNull { it.getArgumentExpression() }.map { asExpression(it, context) }
            if (rendered.isEmpty()) throw KtoxUnsupportedException(com.isycat.ktox.core.KtoxStringSurface.noEngineMessage(call, member))
            val method = if (member == "contains") "containsMatchIn" else member
            return "${rendered[0]}.$method($receiver${rendered.drop(1).joinToString("") { ", $it" }})"
        }

        // A Char member: core typed the receiver, which is the one fact this emitter cannot work out
        // for itself — a Char is a one-character string with no methods of its own.
        call.charMember()?.let { return charMemberCall(it, receiver, args) }

        // A collection op on a STRING receiver is the CHAR-SEQUENCE overload: the characters are the
        // elements, so the receiver is exploded and the result put back into the shape Kotlin's own
        // overload answers. Both halves are core's decision (#235) — this only renders them. The
        // recursion re-enters with the exploded receiver, and the flag is what stops it looping.
        call.stringElementOp()
            ?.takeIf { !charSequenceExploded }
            ?.let { op ->
                val exploded =
                    transpileDotCall(
                        "Array.from($receiver)", funcName, call, context, receiverExpr,
                        charSequenceExploded = true,
                    )
                return when (op.resultShape) {
                    com.isycat.ktox.core.KtoxStringSurface.ResultShape.STRING -> "$exploded.join(\"\")"
                    com.isycat.ktox.core.KtoxStringSurface.ResultShape.STRING_LIST ->
                        "$exploded.map((__w) => __w.join(\"\"))"
                    com.isycat.ktox.core.KtoxStringSurface.ResultShape.AS_IS -> exploded
                }
            }

        // Kotlin's keys/values/entries are WRITE-THROUGH views; a materialized snapshot cannot honour
        // that, so a mutation through one landed on the COPY and vanished with no error. Fail the
        // build instead — the idiom is rare and always rewritable as a direct map mutation.
        rejectMapViewMutation(call, funcName, receiverExpr)

        // A member that CHANGES a collection, reached through a type that does not say whether it is a list or a set
        // (core's EITHER_COLLECTION_TARGET), is the value's own: the runtime asks the value which it is.
        if (receiverExpr?.getUserData(KtoxLoweringPass.EITHER_COLLECTION_TARGET) == true && funcName in EITHER_COLLECTION_CHANGES) {
            val given = listOfNotNull(args.takeIf { it.isNotEmpty() }, trailingLambda?.let { funcExpr() })
            val eq = elementComparer(receiverExpr)?.takeIf { funcName != "clear" && trailingLambda == null }?.let { "$it.__ktox_eq" }
            return "ktox_coll_$funcName(${(listOf(receiver) + given + listOfNotNull(eq)).joinToString(", ")})"
        }

        // A JS Set is a real Set, not an Array: the list-shaped lowerings below would call
        // missing Array methods (`set.filter` is undefined — a TypeError) or read missing
        // properties (`set.length` is undefined, so a length comparison is ALWAYS-false).
        // Kotlin's chain ops on a Set return a List anyway, so those lowerings iterate an
        // Array snapshot.
        //
        // A JS Map is not an Array either, and its iterable ops iterate `Map.Entry` in Kotlin. ONE
        // shared entries materialization serves every one of them, so `it.key`, `it.value`, `[0]`,
        // `[1]` and `(k, v)` destructuring all resolve against the SAME entry shape — the records the
        // `entries` lowering already builds.
        //
        // Before this, the Array-shaped lowerings were handed the Map itself: `m.filter { … }` was
        // `TypeError: m.filter is not a function`, `m.maxByOrNull { … }` was `__arr.reduce is not a
        // function`, and `m.forEach { e -> … }` did not throw at ALL — a JS Map HAS forEach, but its
        // callback is `(value, key, map)`, so `e` bound to the value and `e.value` was undefined. In
        // panorama an uncaught throw abandons the rest of the script, taking the panel and its
        // caller with it (#220/#221).
        val receiverIsMap = receiverExpr?.resolvesToMapType() == true && !receiverExpr.isMapViewArrayRead()
        val mapEntries = "Array.from($receiver.entries(), function (e) { e.key = e[0]; e.value = e[1]; return e; })"

        // A JS Set is a real Set, not an Array: the list-shaped lowerings below would call
        // missing Array methods (`set.filter` is undefined — a TypeError) or read missing
        // properties (`set.length` is undefined, so a length comparison is ALWAYS-false).
        // Kotlin's chain ops on a Set return a List anyway, so those lowerings iterate an
        // Array snapshot. Set-native lowerings (forEach/add/remove/clear/contains and the
        // spread- or Array.from-based ones) keep the raw receiver.
        //
        // The receiver appears exactly ONCE in either materialization, so a call-valued receiver is
        // evaluated once.
        val receiverIsSet = receiverExpr?.resolvesToSetType() == true && !receiverExpr.isMapViewArrayRead()
        val receiverIsEither = receiverExpr?.getUserData(KtoxLoweringPass.EITHER_COLLECTION_WALKED) == true

        // The list a collection is walked as, where [collection] is the collection as it is rendered.
        fun listViewOf(collection: String): String =
            when {
                // A collection whose type does not say which it is, walked and answered back (core's
                // EITHER_COLLECTION_WALKED): walked as the list of its elements.
                receiverIsEither -> "ktox_asList($collection)"
                receiverIsSet -> "Array.from($collection)"
                receiverIsMap -> "Array.from($collection.entries(), function (e) { e.key = e[0]; e.value = e[1]; return e; })"
                else -> collection
            }
        val listReceiver = listViewOf(receiver)

        // A Sequence is a KtoxSequence object with its own prototype; everything else list-shaped
        // is a bare JS array. The two carry DIFFERENT methods, so which one this is decides both
        // whether a name may be emitted verbatim and whether an Array-shaped lowering applies at
        // all (#221 — `take` is real on KtoxSequence and absent on Array, and vice versa for
        // `slice`).
        // The rendered receiver settles it outright when it IS a KtoxSequence expression — by this
        // point the chain's earlier steps have already emitted, and a lowered/synthesized node the
        // oracle cannot type is exactly the case the type check misses.
        //
        // The rendered-text check has to be ANCHORED, not a `contains`: a TERMINAL's output still
        // MENTIONS KtoxSequence (`Array.from(KtoxSequence.of([1,2,3]))` is a plain array), so a
        // substring test classified a materialized array as a sequence and handed it
        // `.chunked(2, …)` — the #221 guard inversion the LAZY/TERMINAL split exists to close.
        val receiverIsSequence =
            receiver.startsWith("KtoxSequence.") ||
                receiver.startsWith("ktox_generateSequence(") ||
                (receiverExpr != null && receiverExpr.resolvesToSequenceReceiver())

        // The elements a TERMINAL walks: a sequence's array, where the receiver is one (a lazy op keeps the
        // sequence; see each branch), and the list view otherwise.
        val walkedReceiver = if (receiverIsSequence) "$receiver.toArray()" else listReceiver

        // CORE's answer, not a guess: the emitter has no resolution, and "is this receiver a string"
        // is the fact that decides which prototype the reject guard may measure against.
        val receiverIsCharSequence = call.hasCharSequenceReceiver()

        return when (funcName) {
            // Scope functions
            "let" -> {
                val lambda = funcExpr("it")
                "($lambda)($receiver)"
            }

            // The receiver is bound to a name of its own, never the lambda's parameter: a receiver spelled like the
            // parameter read itself before initialization (`const self = self` inside an extension function,
            // `const it = it` for `it.also { … }`), a ReferenceError the moment it ran.
            "also" -> {
                val params = trailingLambda?.valueParameters ?: emptyList()
                val paramName = params.firstOrNull()?.name ?: "it"
                val lambda = funcExpr(paramName, implicitReturn = false)
                "(() => { const __ktox_receiver = $receiver; ($lambda)(__ktox_receiver); return __ktox_receiver; })()"
            }

            "apply" -> {
                val lambda = funcExpr("self", implicitReturn = false)
                "(() => { const __ktox_receiver = $receiver; ($lambda)(__ktox_receiver); return __ktox_receiver; })()"
            }

            // The QUALIFIED `run` binds its receiver as the lambda's parameter, which is the only
            // shape that survives strict mode: the old `($lambda)()` dropped `$receiver` from the
            // output entirely (constructor side effects lost) and relied on an arrow function
            // carrying a rebound `this`, which arrows never do. The BARE `run { … }` is a different
            // form and is handled in transpileFunctionCall.
            "run" -> {
                val lambda = funcExpr("self")
                "($lambda)($receiver)"
            }

            // Bind the receiver ONCE as an IIFE parameter — the convention the neighbouring
            // `also`/`apply` branches already use. The old unparenthesized ternary interpolated
            // `$receiver` TWICE (a side-effecting receiver ran twice, and its predicate with it),
            // and because it was not a single expression the safe-call renderer spliced `?.v`
            // straight into it: `pred(b) ? b : null != null ? … : null` collapsed to `pred(b) ? b :
            // null`, answering the RECEIVER where Kotlin answers the member.
            "takeIf" -> {
                val lambda = funcExpr("it")
                "((__v) => ($lambda)(__v) ? __v : null)($receiver)"
            }

            "takeUnless" -> {
                val lambda = funcExpr("it")
                "((__v) => !($lambda)(__v) ? __v : null)($receiver)"
            }

            // Collection operations
            //
            // A Map receiver iterates the ENTRY RECORDS, not the native Map.forEach, whose callback
            // signature is `(value, key, map)` — `e` bound to the VALUE, so `e.value` was undefined
            // and nothing threw.
            "forEach" -> {
                "$listReceiver.forEach(${funcExpr("it", implicitReturn = false)})"
            }

            // The *Indexed family on a SEQUENCE keeps Kotlin's `(index, element)` parameter order and
            // goes to the KtoxSequence method of the same name. [indexedJsParams] exists ONLY to
            // compensate for an Array callback's `(element, index)` order — applying it to a sequence
            // bound the index parameter to the element and the element parameter to `undefined`, so
            // `sequenceOf(1,2,3).mapIndexed { i, v -> i * v }` answered [NaN, NaN, NaN].
            "forEachIndexed" -> {
                // Set.forEach passes (value, value, set) — the index slot carries the VALUE —
                // so the *Indexed family always iterates the Array snapshot.
                if (receiverIsSequence) {
                    "$receiver.forEachIndexed(${funcExpr(implicitReturn = false)})"
                } else {
                    "$listReceiver.forEach(${indexedFuncExpr(implicitReturn = false)})"
                }
            }

            "onEachIndexed" -> {
                // Walked as a list, and the RECEIVER answered - the set or the map it is, not the list it was walked
                // as - so the chain continues on what Kotlin's onEachIndexed answers.
                if (receiverIsSequence) {
                    "$receiver.onEachIndexed(${funcExpr(implicitReturn = false)})"
                } else {
                    "((__c) => { ${listViewOf("__c")}.forEach(${indexedFuncExpr(implicitReturn = false)}); return __c; })($receiver)"
                }
            }

            "onEach" -> {
                if (receiverIsSequence) {
                    "$receiver.onEach(${funcExpr("it", implicitReturn = false)})"
                } else {
                    "((__c, __f) => { ${listViewOf("__c")}.forEach(__f); return __c; })" +
                        "($receiver, ${funcExpr("it", implicitReturn = false)})"
                }
            }

            "map" -> {
                "$listReceiver.map(${funcExpr("it")})"
            }

            // Kotlin's flatMapIndexed: JS's flatMap flattens the array each call answers, one level, as Kotlin's does.
            "flatMapIndexed" -> {
                if (receiverIsSequence) {
                    "$receiver.flatMapIndexed(${funcExpr()})"
                } else {
                    "$listReceiver.flatMap(${indexedFuncExpr(implicitReturn = true)})"
                }
            }

            "mapIndexed" -> {
                if (receiverIsSequence) {
                    "$receiver.mapIndexed(${funcExpr()})"
                } else {
                    "$listReceiver.map(${indexedFuncExpr(implicitReturn = true)})"
                }
            }

            "withIndex" -> if (receiverIsSequence) plainDotCall() else {
                // The runtime's IndexedValue: the `[index, value]` array a destructuring `(i, x)` takes apart, read by
                // `.index`/`.value` and printed as Kotlin prints it.
                "Array.from($receiver, function (v, i) { return new ktox_IndexedValue(i, v); })"
            }

            // By the host's generator. A `Random` handed in is a seeded one, which keeps the refusal it had.
            "random", "randomOrNull", "shuffled" ->
                if (call.valueArguments.isEmpty() && !receiverIsSequence && !receiverIsMap) "ktox_$funcName($listReceiver)" else plainDotCall()

            // Kotlin's `Map.filter`/`filterNot` answer a MAP, so the surviving entries are rewrapped
            // — a List answer would leave the caller indexing by key into an array.
            "filter", "filterNot" -> {
                val negate = if (funcName == "filterNot") "!" else ""
                val predicate = funcExpr("it")
                if (receiverIsMap) {
                    "new Map($listReceiver.filter((__e) => $negate($predicate)(__e)).map((__e) => [__e[0], __e[1]]))"
                } else if (negate.isEmpty()) {
                    "$listReceiver.filter($predicate)"
                } else {
                    "$listReceiver.filter((__e) => !($predicate)(__e))"
                }
            }

            "filterIndexed" -> {
                if (receiverIsSequence) {
                    "$receiver.filterIndexed(${funcExpr()})"
                } else {
                    "$listReceiver.filter(${indexedFuncExpr(implicitReturn = true)})"
                }
            }

            // `.slice` CLAMPS, so an out-of-range subList answered a slice where Kotlin reports the
            // bad bound — a silently short array in panorama. The runtime helper carries Kotlin's
            // contract, the same one lua's ktox_subList and cpp's ktox::subList already carried.
            "subList" -> {
                "ktox_subList($receiver, $args)"
            }

            // `list.iterator()`: the runtime's iterator object (hasNext / next / remove), which a `for` over a
            // program's own iterator is lowered to walk. A Set's and a Map's iterators (core's SET_TYPED_VALUE /
            // MAP_TYPED_VALUE on the receiver) hold the collection, so `remove` reaches it and not the snapshot they walk.
            // A list's ListIterator: the runtime's, walking both ways from its cursor (at the index given, or 0).
            "listIterator" -> "ktox_listIterator($receiver${if (args.isEmpty()) "" else ", $args"})"

            "iterator" -> {
                when {
                    receiverExpr?.getUserData(KtoxLoweringPass.MAP_TYPED_VALUE) == true -> "ktox_mapIterator($receiver)"
                    receiverExpr?.getUserData(KtoxLoweringPass.SET_TYPED_VALUE) == true -> "ktox_setIterator($receiver)"
                    else -> "ktox_iterator($receiver)"
                }
            }

            "filterNotNull" -> {
                "$listReceiver.filter((it) => it != null)"
            }

            // `filterIsInstance<T>()`: T is a reified TYPE argument, and what it means at runtime is core's
            // (INSTANCE_FILTER_KIND for a primitive kind, INSTANCE_FILTER_TABLE for a class or an interface) - the
            // same answer `is` renders. Refused before, as a name with no lowering.
            "filterIsInstance", "filterIsInstanceTo" -> {
                val check =
                    call.getUserData(KtoxLoweringPass.INSTANCE_FILTER_REIFIED)?.let { "ktox_isOfType(__v, $it)" }
                        ?: call.getUserData(KtoxLoweringPass.INSTANCE_FILTER_KIND)?.let { "ktox_isKind(__v, \"$it\")" }
                        ?: enumCheck("__v", call)
                        ?: call.getUserData(KtoxLoweringPass.INSTANCE_FILTER_TABLE)?.let {
                            jsIsCheck("__v", it, call.getUserData(KtoxLoweringPass.ENUM_IMPLEMENTORS).orEmpty())
                        }
                        ?: throw KtoxUnsupportedException.forUnknownReifiedType(call, funcName)
                val filtered = "$listReceiver.filter((__v) => $check)"
                if (funcName == "filterIsInstance") {
                    filtered
                } else {
                    // The destination takes what passes, each the way it adds - a list appends, a set holds what it
                    // holds once, structurally where its elements' equality is their own: the runtime tells them apart.
                    val destination = call.valueArguments.firstOrNull()?.getArgumentExpression()
                    val eq = elementComparer(destination)
                    "ktox_addEach(${destination?.let { asExpression(it, context) }}, $filtered${eq?.let { ", $it.__ktox_eq" }.orEmpty()})"
                }
            }

            "mapNotNull" -> {
                "$listReceiver.map(${funcExpr("it")}).filter((it) => it != null)"
            }

            "mapIndexedNotNull" -> {
                "$listReceiver.map(${indexedFuncExpr(implicitReturn = true)}).filter((it) => it != null)"
            }

            // A null collection as an empty one of its kind.
            "orEmpty" -> {
                val empty = if (receiverIsMap) "new Map()" else if (receiverExpr?.getUserData(KtoxLoweringPass.SET_TYPED_VALUE) == true) "new Set()" else "[]"
                "((__v) => __v == null ? $empty : __v)($receiver)"
            }

            // A list's (or map's, or set's) ifEmpty: the default's answer when there is nothing in it.
            "ifEmpty" -> {
                "((__a) => (__a.length ?? __a.size) === 0 ? (${funcExpr(null)})() : __a)($receiver)"
            }

            "any" -> {
                when {
                    // `.length` on a KtoxSequence is a getter that COUNTS the whole sequence, so this
                    // answered right for a finite one and never returned for an infinite one. Kotlin
                    // documents any()/none() as short-circuiting on the first element.
                    receiverIsSequence -> plainDotCall()
                    trailingLambda != null -> "$listReceiver.some(${lambdaStr("it", implicitReturn = true)})"
                    hasFuncArg -> "$listReceiver.some($args)"
                    else -> if (receiverIsMapOrSet(receiverExpr)) "$receiver.size > 0" else "$receiver.length > 0"
                }
            }

            "all" -> {
                "$listReceiver.every(${funcExpr("it")})"
            }

            "none" -> {
                when {
                    receiverIsSequence -> plainDotCall()
                    trailingLambda != null -> "!$listReceiver.some(${lambdaStr("it", implicitReturn = true)})"
                    hasFuncArg -> "!$listReceiver.some($args)"
                    else -> if (receiverIsMapOrSet(receiverExpr)) "$receiver.size === 0" else "$receiver.length === 0"
                }
            }

            "count" -> {
                if (trailingLambda != null || hasFuncArg) {
                    "$listReceiver.filter(${funcExpr("it")}).length"
                } else {
                    if (receiverIsMapOrSet(receiverExpr)) "$receiver.size" else "$receiver.length"
                }
            }

            // Emptiness on a Map/Set must read `.size` — `.length` is undefined there, so the
            // comparison would be ALWAYS-false (a silent wrong, not even a TypeError).
            // Parenthesized: `"" + xs.isEmpty()` rendered `"" + xs.length === 0`, a comparison of the whole
            // concatenation - always false, silently.
            "isEmpty" -> {
                if (receiverIsMapOrSet(receiverExpr)) "($receiver.size === 0)" else "($receiver.length === 0)"
            }

            "isNotEmpty" -> {
                if (receiverIsMapOrSet(receiverExpr)) "($receiver.size > 0)" else "($receiver.length > 0)"
            }

            // Kotlin's non-null `first`/`last` THROW NoSuchElementException on an empty receiver and
            // on no match; these answered `undefined`, which then read as a missing property somewhere
            // else entirely. firstOrNull/lastOrNull/getOrNull are the forms that answer null and are
            // correct already.
            //
            // A KtoxSequence has a `length` GETTER but NO index properties, so on a sequence receiver
            // `__a[0]` was undefined and `__a.length > 0` was true — the sequence had to be routed to
            // its own prototype method, which already implements the Kotlin contract.
            // Both faces throw NoSuchElementException in Kotlin, so a clause naming it takes them. A bare Error
            // was taken by every clause while they all tested `instanceof Error`, and by no typed one after.
            "first" -> {
                val noMatch =
                    ktoxExceptionValue(
                        "NoSuchElementException",
                        "\"Collection contains no element matching the predicate.\"",
                    )
                val empty = ktoxExceptionValue("NoSuchElementException", "\"List is empty.\"")
                when {
                    receiverIsSequence -> plainDotCall()
                    trailingLambda != null || hasFuncArg ->
                        "((__r) => { if (__r === undefined) throw $noMatch; return __r; })" +
                            "($listReceiver.find(${funcExpr("it")}))"
                    else ->
                        "((__a) => { if (__a.length === 0) throw $empty; return __a[0]; })" +
                            "($listReceiver)"
                }
            }

            "last" -> {
                val noMatch =
                    ktoxExceptionValue(
                        "NoSuchElementException",
                        "\"Collection contains no element matching the predicate.\"",
                    )
                val empty = ktoxExceptionValue("NoSuchElementException", "\"List is empty.\"")
                when {
                    receiverIsSequence -> plainDotCall()
                    trailingLambda != null || hasFuncArg ->
                        "((__r) => { if (__r === undefined) throw $noMatch; return __r; })" +
                            "($listReceiver.findLast(${funcExpr("it")}))"
                    else ->
                        "((__a) => { if (__a.length === 0) throw $empty; " +
                            "return __a[__a.length - 1]; })($listReceiver)"
                }
            }

            "find" -> {
                "$listReceiver.find(${funcExpr("it")})"
            }

            "findLast" -> {
                "$listReceiver.findLast(${funcExpr("it")})"
            }

            // KtoxSequence carries these under their KOTLIN names, not Array's — emitting
            // `findIndex`/`findLastIndex`/`includes` onto one was a TypeError at first use.
            "indexOfFirst" -> {
                if (receiverIsSequence) plainDotCall() else "$listReceiver.findIndex(${funcExpr("it")})"
            }

            "indexOfLast" -> {
                if (receiverIsSequence) plainDotCall() else "$listReceiver.findLastIndex(${funcExpr("it")})"
            }

            // The OrNull family returns null (not undefined) on miss; the no-arg forms use an
            // arrow-IIFE so the receiver expression is evaluated exactly once.
            // A sequence has its own OrNull methods; the Array shapes read `length`, which on a
            // KtoxSequence is a getter that counts the whole sequence, and then index into nothing.
            "firstOrNull" -> {
                when {
                    receiverIsSequence -> plainDotCall()
                    trailingLambda != null || hasFuncArg ->
                        "((__r) => __r === undefined ? null : __r)($listReceiver.find(${funcExpr("it")}))"
                    else -> "((__a) => __a.length > 0 ? __a[0] : null)($listReceiver)"
                }
            }

            "lastOrNull" -> {
                when {
                    receiverIsSequence -> plainDotCall()
                    trailingLambda != null || hasFuncArg ->
                        "((__r) => __r === undefined ? null : __r)($listReceiver.findLast(${funcExpr("it")}))"
                    else -> "((__a) => __a.length > 0 ? __a[__a.length - 1] : null)($listReceiver)"
                }
            }

            "getOrNull" -> {
                "((__a, __i) => __i >= 0 && __i < __a.length ? __a[__i] : null)($listReceiver, $args)"
            }

            // Kotlin's elementAt family. None of the three had a lowering at all, so `xs.elementAt(1)` was refused
            // at transpile time - valid Kotlin that JS simply would not take. elementAt THROWS out of range, which
            // is the one thing the getOrNull shape above cannot stand in for.
            "elementAt" -> {
                val outOfBounds =
                    ktoxExceptionValue(
                        "IndexOutOfBoundsException",
                        "\"Index out of bounds: \" + __i",
                    )
                if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    "((__a, __i) => { if (__i < 0 || __i >= __a.length) throw $outOfBounds; return __a[__i]; })" +
                        "($listReceiver, $args)"
                }
            }

            // A sorted list's search: the key's index, else -(insertion point) - 1. The key may be a comparison lambda.
            "binarySearch" -> {
                val compare = if (trailingLambda != null) lambdaStr("it", implicitReturn = true) else "null"
                val key = if (trailingLambda != null) "undefined" else (paramArg("element", 0) ?: "undefined")
                val from = paramArg("fromIndex", if (trailingLambda != null) 0 else 1) ?: "0"
                val to = paramArg("toIndex", if (trailingLambda != null) 1 else 2) ?: "__a.length"
                "((__a, __k, __c) => { let __lo = $from; let __hi = ($to) - 1; " +
                    "while (__lo <= __hi) { const __m = (__lo + __hi) >>> 1; const __v = __a[__m]; " +
                    "const __d = __c ? __c(__v) : (__v < __k ? -1 : (__v > __k ? 1 : 0)); " +
                    "if (__d < 0) __lo = __m + 1; else if (__d > 0) __hi = __m - 1; else return __m; } " +
                    "return -(__lo + 1); })($listReceiver, $key, $compare)"
            }

            "elementAtOrNull" -> {
                if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    "((__a, __i) => __i >= 0 && __i < __a.length ? __a[__i] : null)($listReceiver, $args)"
                }
            }

            "elementAtOrElse" -> {
                if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    "((__a, __i, __f) => (__i >= 0 && __i < __a.length) ? __a[__i] : __f(__i))" +
                        "($listReceiver, ${paramArg("index", 0) ?: "0"}, ${funcExpr("it")})"
                }
            }

            // Kotlin's single: one element or a throw, and the throw is a DIFFERENT type for each way it can fail -
            // empty or no match is a NoSuchElementException, more than one is an IllegalArgumentException, and a
            // catch clause naming either has to take only its own.
            "single", "singleOrNull" -> {
                val orNull = funcName == "singleOrNull"
                val empty = ktoxExceptionValue("NoSuchElementException", "\"Collection is empty.\"")
                val many = ktoxExceptionValue("IllegalArgumentException", "\"Collection has more than one element.\"")
                val noMatch =
                    ktoxExceptionValue(
                        "NoSuchElementException",
                        "\"Collection contains no element matching the predicate.\"",
                    )
                val manyMatches =
                    ktoxExceptionValue(
                        "IllegalArgumentException",
                        "\"Collection contains more than one matching element.\"",
                    )
                when {
                    receiverIsSequence -> plainDotCall()
                    trailingLambda != null || hasFuncArg ->
                        "((__a, __f) => { let __s = null; let __seen = false; " +
                            "for (let __i = 0; __i < __a.length; __i++) { if (!__f(__a[__i])) continue; " +
                            "if (__seen) ${if (orNull) "return null;" else "throw $manyMatches;"} " +
                            "__s = __a[__i]; __seen = true; } " +
                            "if (!__seen) ${if (orNull) "return null;" else "throw $noMatch;"} return __s; })" +
                            "($listReceiver, ${funcExpr("it")})"
                    else ->
                        "((__a) => { if (__a.length === 0) ${if (orNull) "return null;" else "throw $empty;"} " +
                            "if (__a.length > 1) ${if (orNull) "return null;" else "throw $many;"} " +
                            "return __a[0]; })($listReceiver)"
                }
            }

            // Kotlin's partition: the matching elements and the rest, as a Pair - a two-element array here, which
            // is what the destructuring lowering and `.first`/`.second` both read.
            "partition" -> {
                if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    "((__a, __f) => { const __y = []; const __n = []; " +
                        "for (let __i = 0; __i < __a.length; __i++) { (__f(__a[__i]) ? __y : __n).push(__a[__i]); } " +
                        "return new ktox_Pair(__y, __n); })($listReceiver, ${funcExpr("it")})"
                }
            }

            // Kotlin's zip: pairs up to the SHORTER of the two, or the transform of each pair. zipWithNext beside it
            // already did this for adjacent elements; the two-collection form had no lowering at all.
            "zip" -> {
                val transform = if (trailingLambda != null) lambdaStr("a, b", implicitReturn = true) else "null"
                if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    "((__a, __b, __f) => { const __r = []; const __n = Math.min(__a.length, __b.length); " +
                        "for (let __i = 0; __i < __n; __i++) { " +
                        "__r.push(__f ? __f(__a[__i], __b[__i]) : new ktox_Pair(__a[__i], __b[__i])); } return __r; })" +
                        "($listReceiver, ${paramArg("other", 0) ?: "[]"}, $transform)"
                }
            }

            // Kotlin's flatMap: the lambda answers an Iterable - a list, a SET, a map's keys - and every answer is
            // taken apart one level. JS's flatMap takes apart arrays alone, and put a Set answered in as ONE
            // element; on a Set receiver the name reached the guard, which refused it.
            "flatMap" -> {
                if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    "$listReceiver.flatMap((__x) => { const __r = (${funcExpr("it")})(__x); return Array.isArray(__r) ? __r : Array.from(__r); })"
                }
            }

            // Kotlin's flatten: ONE level, of lists and of sets alike. `flat()` takes apart the arrays alone, and left
            // a list of sets as it was.
            "flatten" -> {
                if (receiverIsSequence) plainDotCall() else "$listReceiver.flatMap((__xs) => Array.isArray(__xs) ? __xs : Array.from(__xs))"
            }

            // JS Array.sort() with NO comparator is lexicographic, so listOf(3,10,2).sorted() would be
            // [10,2,3]. Kotlin's sorted() is natural order. Spread first: Kotlin's sortedX returns a
            // copy; JS .sort() mutates in place. Array.prototype.sort has been spec-stable since
            // ES2019, which matches Kotlin.
            //
            // The comparison goes through [JS_THREE_WAY], which prefers a user `compareTo`: with a
            // plain `<`/`>` a `Comparable` data class compared false BOTH ways, so the comparator
            // answered 0 for every pair and the "sorted" list came back in source order.
            // IN PLACE: Kotlin's `sort()` orders by the element's own order - the verbatim Array sort compared as
            // strings ([1, 10, 2]) - and `sortDescending()` the reverse, which a JS array does not have.
            "sort" -> {
                "$receiver.sort($JS_THREE_WAY)"
            }

            "sortDescending" -> {
                "$receiver.sort((__a, __b) => -($JS_THREE_WAY)(__a, __b))"
            }

            "sortBy" -> {
                val key = funcExpr("it")
                "((__a, __k, __t) => { __a.sort((a, b) => __t(__k(a), __k(b))); })($receiver, $key, $JS_THREE_WAY)"
            }

            "sortByDescending" -> {
                val key = funcExpr("it")
                "((__a, __k, __t) => { __a.sort((a, b) => -__t(__k(a), __k(b))); })($receiver, $key, $JS_THREE_WAY)"
            }

            // `unzip()`: the Pair of the firsts and the seconds, which a JS array does not have.
            "unzip" -> {
                "new ktox_Pair($listReceiver.map((__p) => __p.first), $listReceiver.map((__p) => __p.second))"
            }

            "sorted", "sortedArray" -> {
                if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    "((__a, __t) => [...__a].sort(__t))($listReceiver, $JS_THREE_WAY)"
                }
            }

            "sortedDescending", "sortedArrayDescending" -> {
                if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    "((__a, __t) => [...__a].sort((a, b) => -__t(a, b)))($listReceiver, $JS_THREE_WAY)"
                }
            }

            // IN PLACE, by the comparator: a JS array has no `sortWith`, and its own sort takes the same function.
            "sortWith" -> {
                val comparator = if (trailingLambda != null) lambdaStr("a, b", implicitReturn = true) else args
                "$receiver.sort($comparator)"
            }

            "sortedWith" -> {
                val comparator = if (trailingLambda != null) lambdaStr("a, b", implicitReturn = true) else args
                if (receiverIsSequence) plainDotCall() else "[...$listReceiver].sort($comparator)"
            }

            "sortedBy" -> {
                // Bind the selector ONCE per comparison and return 0 on equal keys, so the sort is stable —
                // the old `($key)(a) < ($key)(b) ? -1 : 1` called the selector twice and never returned 0.
                val key = funcExpr("it")
                if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    "((__a, __k, __t) => [...__a].sort((a, b) => __t(__k(a), __k(b))))" +
                        "($listReceiver, $key, $JS_THREE_WAY)"
                }
            }

            // The fold/reduce family. A JS array's own `reduceRight` hands its callback (accumulator, element), the
            // reverse of Kotlin's (element, acc), so it answered the wrong result for any operation that is not
            // symmetric; the rest have no JS counterpart and were refused, `String.fold` among them.
            "fold", "foldIndexed", "foldRight", "foldRightIndexed",
            "runningFold", "runningFoldIndexed", "scan", "scanIndexed",
            "reduce", "reduceIndexed", "reduceOrNull", "reduceIndexedOrNull",
            "reduceRight", "reduceRightIndexed", "reduceRightOrNull", "reduceRightIndexedOrNull",
            "runningReduce", "runningReduceIndexed",
            -> {
                if (receiverIsSequence && funcName in sequenceFolds) {
                    plainDotCall()
                } else {
                    val seeded = funcName.startsWith("fold") || funcName.startsWith("runningFold") || funcName.startsWith("scan")
                    val operation =
                        if (trailingLambda != null) {
                            lambdaStr(implicitReturn = true)
                        } else {
                            paramArg("operation", if (seeded) 1 else 0)
                                ?: throw KtoxUnsupportedException("ktox: `$funcName` has no operation to render: ${call.text.take(80)}")
                        }
                    val seed = if (seeded) paramArg("initial", 0) else null
                    val elements = if (receiverIsSequence) "$receiver.toArray()" else listReceiver
                    foldFamily(funcName, elements, seed, operation)
                }
            }

            // The ...By... family answers the ELEMENT whose selected value is the least or the greatest, and the ...Of...
            // family that VALUE; the forms without OrNull throw on an empty collection, as Kotlin's do. Each selected
            // value is taken once and compared through the three-way compare: `<` and Math.min order numbers only, so
            // a String's `minOf` was NaN and a Comparable's was whichever came first. The first of equals is kept.
            // A TERMINAL over the elements: a sequence receiver, which has no `length` and no index, is walked to
            // its array first (`sq.minOf { it * 2 }` read `undefined[0]` and answered NaN, silently).
            "minByOrNull", "maxByOrNull", "minBy", "maxBy", "minOfOrNull", "maxOfOrNull", "minOf", "maxOf" -> {
                val keep = if (funcName.startsWith("min")) "<" else ">"
                val empty =
                    if (funcName.endsWith("OrNull")) {
                        "return null;"
                    } else {
                        "throw ${ktoxExceptionValue("NoSuchElementException", "\"$funcName on an empty collection\"")};"
                    }
                val answer = if (funcName.contains("By")) "__b" else "__k"
                "((__a, __s, __t) => { if (__a.length === 0) $empty let __b = __a[0]; let __k = __s(__b); " +
                    "for (let __i = 1; __i < __a.length; __i++) { const __v = __s(__a[__i]); " +
                    "if (__t(__v, __k) $keep 0) { __b = __a[__i]; __k = __v; } } return $answer; })" +
                    "($walkedReceiver, ${funcExpr("it")}, $JS_THREE_WAY)"
            }

            // The SELECTOR-LESS family, which reached the VM as nonexistent Array methods: `min`/`max`
            // (back in the stdlib since 1.7, throwing on empty) and their OrNull pair.
            //
            // A `>` REDUCE rather than Math.min/max, because a string receiver arrives here EXPLODED
            // into its characters — `Math.max` over them is NaN, where `>` is the lexicographic
            // comparison Kotlin's Comparable overload makes, and it stays correct for numbers.
            "minOrNull", "maxOrNull", "min", "max" -> {
                val keep = if (funcName.startsWith("min")) "<" else ">"
                val empty =
                    if (funcName.endsWith("OrNull")) {
                        "return null;"
                    } else {
                        // NoSuchElementException, as Kotlin's selector-less min/max throw on empty.
                        "throw ${ktoxExceptionValue("NoSuchElementException", "\"$funcName on an empty collection\"")};"
                    }
                // Through the three-way compare: a Comparable class orders by its compareTo, where `<` on two objects
                // answered false (or ordered their string forms).
                "((__a, __t) => { if (__a.length === 0) $empty " +
                    "return __a.reduce((__x, __y) => (__t(__y, __x) $keep 0 ? __y : __x)); })($walkedReceiver, $JS_THREE_WAY)"
            }

            "maxWithOrNull", "minWithOrNull", "maxWith", "minWith" -> {
                val keep = if (funcName.startsWith("min")) "<" else ">"
                val empty =
                    if (funcName.endsWith("OrNull")) {
                        "return null;"
                    } else {
                        "throw ${ktoxExceptionValue("NoSuchElementException", "\"$funcName on an empty collection\"")};"
                    }
                val comparator = if (trailingLambda != null) lambdaStr("a, b", implicitReturn = true) else args
                "((__a, __c) => { if (__a.length === 0) $empty " +
                    "return __a.reduce((__x, __y) => (__c(__y, __x) $keep 0 ? __y : __x)); })($walkedReceiver, $comparator)"
            }

            "sortedByDescending" -> {
                val key = funcExpr("it")
                if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    "((__a, __k, __t) => [...__a].sort((a, b) => -__t(__k(a), __k(b))))" +
                        "($listReceiver, $key, $JS_THREE_WAY)"
                }
            }

            "reversed" -> {
                // A COMPARATOR's reversed (core's COMPARATOR_VALUE on the receiver) is the comparator's own member.
                if (receiverExpr?.getUserData(KtoxLoweringPass.COMPARATOR_VALUE) == true) {
                    "$receiver.reversed()"
                } else if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    "[...$listReceiver].reverse()"
                }
            }

            // Kotlin's FULL signature, every argument read BY NAME:
            //   joinToString(separator = ", ", prefix = "", postfix = "", limit = -1,
            //                truncated = "...", transform = null)
            //
            // This was `$listReceiver.join($args)` — every argument splatted positionally into
            // Array.prototype.join, which takes ONE. So `joinToString(", ", "[", "]")` answered
            // "3, 1, 2" (Kotlin "[3, 1, 2]"), `joinToString(prefix = "<")` answered "3<1<2",
            // `joinToString(limit = 2)` answered "32122", and a transform lambda was DROPPED outright.
            // All four run clean and answer the wrong string.
            "joinToString" -> {
                if (receiverIsSequence) {
                    // Explicit slots, NOT plainDotCall: the reorderer has no declared parameters for a
                    // stdlib extension, so it emits them in SOURCE order — `joinToString(prefix = "[",
                    // postfix = "]")` would land the prefix in the separator slot all over again.
                    val transform = if (trailingLambda != null) lambdaStr("it", implicitReturn = true) else "null"
                    "$receiver.joinToString(${paramArg("separator", 0) ?: "\", \""}, " +
                        "${paramArg("prefix", 1) ?: "\"\""}, ${paramArg("postfix", 2) ?: "\"\""}, " +
                        "${paramArg("limit", 3) ?: "-1"}, ${paramArg("truncated", 4) ?: "\"...\""}, $transform)"
                } else {
                    val sep = paramArg("separator", 0) ?: "\", \""
                    val prefix = paramArg("prefix", 1) ?: "\"\""
                    val postfix = paramArg("postfix", 2) ?: "\"\""
                    val limit = paramArg("limit", 3) ?: "-1"
                    val truncated = paramArg("truncated", 4) ?: "\"...\""
                    val transform = if (trailingLambda != null) lambdaStr("it", implicitReturn = true) else "null"
                    "((__a, __s, __p, __q, __l, __tr, __f) => { " +
                        "const __n = __l >= 0 ? Math.min(__l, __a.length) : __a.length; const __r = []; " +
                        // Each element as Kotlin's toString has it: a nested list is `[9, 5]` (String() gave `9,5`).
                        "for (let __i = 0; __i < __n; __i++) __r.push(__f ? __f(__a[__i]) : ktox_toString(__a[__i])); " +
                        "let __b = __r.join(__s); " +
                        "if (__l >= 0 && __a.length > __l) __b += (__r.length ? __s : \"\") + __tr; " +
                        "return __p + __b + __q; })" +
                        "($listReceiver, $sep, $prefix, $postfix, $limit, $truncated, $transform)"
                }
            }

            // The map-PRODUCING builders. All four threw KtoxUnsupportedException at transpile time,
            // which made `xs.groupBy { … }` — the ordinary way to build a Map — unusable from
            // JS/panorama entirely. Kotlin's result is a Map, and a JS Map is what mapOf already
            // emits, so the shapes line up. Selectors are read BY NAME because `associateBy` and
            // `groupBy` both have a two-selector overload a positional read would misbind.
            // Kotlin keeps ONE entry per equal key (last value wins), so with a structural key the
            // entries dedupe before `new Map` — which keys on SameValueZero and would keep both.
            "associate" -> {
                val entries =
                    "$listReceiver.map((__x) => { const __p = (${funcExpr("it")})(__x); " +
                        "return [__p[0], __p[1]]; })"
                callResultKeyComparer(call)?.let { eq -> "new Map(ktox_entriesDedupeBy($entries, $eq.__ktox_eq))" }
                    ?: "new Map($entries)"
            }

            "associateBy" -> {
                // `associateBy({ it.id }, { it.name })`: two LAMBDA arguments in the parentheses, which the positional
                // read skips (a lambda never fills a non-lambda slot); the value transform was dropped, silently.
                val lambdas = call.valueArguments.mapNotNull { it.getArgumentExpression() as? KtLambdaExpression }
                val keySelector = paramArg("keySelector", 0) ?: lambdas.getOrNull(0)?.let { asExpression(it, context) } ?: funcExpr("it")
                val valueTransform = paramArg("valueTransform", 1) ?: lambdas.getOrNull(1)?.let { asExpression(it, context) }
                val value = if (valueTransform != null) "($valueTransform)(__x)" else "__x"
                val entries = "$listReceiver.map((__x) => [($keySelector)(__x), $value])"
                callResultKeyComparer(call)?.let { eq -> "new Map(ktox_entriesDedupeBy($entries, $eq.__ktox_eq))" }
                    ?: "new Map($entries)"
            }

            "associateWith" -> {
                val entries = "$listReceiver.map((__x) => [__x, (${funcExpr("it")})(__x)])"
                callResultKeyComparer(call)?.let { eq -> "new Map(ktox_entriesDedupeBy($entries, $eq.__ktox_eq))" }
                    ?: "new Map($entries)"
            }

            // A Grouping: the source and its key selector, which the Grouping operations aggregate (KtoxGrouping). It was
            // refused as a member a JS array lacks.
            "groupingBy" -> {
                val source = if (receiverIsSequence) "$receiver.toArray()" else listReceiver
                "ktox_groupingBy($source, ${paramArg("keySelector", 0) ?: funcExpr("it")})"
            }

            "groupBy" -> {
                val keySelector = paramArg("keySelector", 0) ?: funcExpr("it")
                val valueTransform = paramArg("valueTransform", 1)
                val value = if (valueTransform != null) "($valueTransform)(__x)" else "__x"
                // The bucket lookup IS the equality: `Map.get` keys on SameValueZero, so a record
                // key opened a NEW bucket per element and every group had exactly one member.
                callResultKeyComparer(call)?.let { eq ->
                    return "((__a, __s) => { const __m = new Map(); for (const __x of __a) { " +
                        "const __k = __s(__x); const __e = ktox_entryBy(__m, __k, $eq.__ktox_eq); " +
                        "let __g; if (__e === undefined) { __g = []; __m.set(__k, __g); } else { __g = __e[1]; } " +
                        "__g.push($value); } return __m; })($listReceiver, $keySelector)"
                }
                "((__a, __s) => { const __m = new Map(); for (const __x of __a) { const __k = __s(__x); " +
                    "let __g = __m.get(__k); if (__g === undefined) { __g = []; __m.set(__k, __g); } " +
                    "__g.push($value); } return __m; })($listReceiver, $keySelector)"
            }

            // The two most natural aggregations over a collection had no lowering at all, so
            // `m.values.sum()` and `m.entries.sumOf { … }` failed the build.
            // An Int sum (core's INT_SUM) wraps at 32 bits, as Kotlin's does; a double's is a double.
            "sum" -> {
                wrappedIntSum(call, "((__a) => { let __s = 0; for (const __v of __a) __s += __v; return __s; })($listReceiver)")
            }

            "sumOf", "sumBy", "sumByDouble" -> {
                wrappedIntSum(
                    call,
                    "((__a, __f) => { let __s = 0; for (const __v of __a) __s += __f(__v); return __s; })" +
                        "($listReceiver, ${funcExpr("it")})",
                )
            }

            "average" -> {
                // Kotlin's average of an EMPTY collection is NaN, not 0 — a 0 would travel.
                "((__a) => { if (__a.length === 0) return NaN; let __s = 0; " +
                    "for (const __v of __a) __s += __v; return __s / __a.length; })($listReceiver)"
            }

            // Sequence operations — asSequence() wraps the receiver in a lazy KtoxSequence.
            // Subsequent collection operations (filter, map, …) are handled by the
            // KtoxSequence prototype methods which have the same signatures as
            // native Array methods, so the existing filter/map/… handlers work on both.
            "asSequence" -> {
                "KtoxSequence.of($receiver)"
            }

            // toList / asIterable — materialise to a plain Array.
            // Array.from() accepts any iterable (KtoxSequence implements Symbol.iterator)
            // and also works on plain Arrays, making it the correct universal implementation.
            "asIterable", "toList", "toMutableList" -> {
                // A map's toList is its entries as Pairs, which print `(k, v)`; its raw [k, v] arrays printed `[k, v]`.
                // Its asIterable is its ENTRIES, each carrying `key` and `value`: a bare `Array.from(map)` answered the
                // [k, v] records without them, and `m.asIterable().first().value` was undefined.
                when {
                    receiverIsMap && funcName == "toList" -> "Array.from($receiver, (__e) => new ktox_Pair(__e[0], __e[1]))"
                    receiverIsMap -> mapEntries
                    else -> "Array.from($receiver)"
                }
            }

            "toSet", "toMutableSet" -> {
                // A JS Set dedupes by SameValueZero and cannot be taught otherwise afterwards, so
                // the dedupe happens BEFORE construction; the container stays a real Set.
                callResultElementComparer(call)?.let { eq ->
                    return "new Set(ktox_dedupeBy($receiver, $eq.__ktox_eq))"
                }
                "new Set($receiver)"
            }

            // A sorted set or map - Kotlin's TreeSet and TreeMap - orders by its comparer (the argument the frontend
            // bound to `comparator`, or natural order), which is also what tells two of its members apart, so no
            // structural dedupe comes before it: the runtime's classes take the members one by one.
            "toSortedSet" -> "new ktox_SortedSet(${comparatorArgument(call, context)}, $receiver)"
            "toSortedMap" -> "new ktox_SortedMap(${comparatorArgument(call, context)}, $receiver)"

            "constrainOnce" -> {
                "$receiver"
            }

            // Both were BUILD REJECTIONS on a list receiver while `toSet` right beside them was
            // lowered — and the LAZY/TERMINAL split now sends `seq.toList().distinct()` down the list
            // path, so the rejection became reachable from ordinary sequence code.
            //
            // NOTE: a JS Set compares by IDENTITY, so this dedupes non-primitive elements by reference
            // where Kotlin dedupes by equals. That is the same limitation `toSet`/`contains`/`indexOf`
            // already have in this emitter (no structural equality anywhere in it) — reported, not
            // introduced here.
            "distinct" ->
                when {
                    receiverIsSequence -> plainDotCall()
                    // A Set de-dupes by SameValueZero, which is identity for anything not a
                    // primitive: two equal data-class instances both survived.
                    elementComparer(receiverExpr) != null -> {
                        val eq = elementComparer(receiverExpr)
                        "((__xs) => __xs.filter((__e, __i) => " +
                            "__xs.findIndex((__o) => $eq.__ktox_eq(__o, __e)) === __i))($listReceiver)"
                    }
                    else -> "Array.from(new Set($listReceiver))"
                }

            "distinctBy" ->
                when {
                    receiverIsSequence -> plainDotCall()
                    else -> {
                        // The seen-set is keyed on the SELECTOR's result, whose type only the
                        // selector body names — a structural key never collapsed two equal records.
                        call.resolveSelectorComparerClass(fileTranspiler?.resolution)?.let { eq ->
                            return "((__a, __k) => { const __seen = []; const __r = []; " +
                                "for (const __v of __a) { const __key = __k(__v); " +
                                "if (!ktox_hasBy(__seen, __key, $eq.__ktox_eq)) { __seen.push(__key); __r.push(__v); } } " +
                                "return __r; })($listReceiver, ${funcExpr("it")})"
                        }
                        "((__a, __k) => { const __seen = new Set(); const __r = []; " +
                            "for (const __v of __a) { const __key = __k(__v); " +
                            "if (!__seen.has(__key)) { __seen.add(__key); __r.push(__v); } } return __r; })" +
                            "($listReceiver, ${funcExpr("it")})"
                    }
                }

            "contains" -> {
                // Kotlin's `Map.contains` IS `containsKey` — the operator function is defined on the
                // KEY — so `"b" in m` must be `.has`, exactly what `m.containsKey("b")` already
                // emitted. Without the map case the two spellings of one Kotlin call disagreed and
                // `in` lost: `m.includes is not a function`.
                //
                // A `.values`/`.entries` view is Array-shaped despite `entries` typing as a Set, which is why
                // `receiverIsMapOrSet`/`resolvesToSetType` are both filtered through `isMapViewArrayRead`.
                if (receiverIsSequence) return plainDotCall()
                // `includes`, `Set.has` and a Map key are all SameValueZero — identity for anything
                // not a primitive — so a container of data-class instances answered false for a
                // value equal to one it holds. ktox_hasBy iterates whatever shape the receiver
                // renders as (Array, Set, keys view), with the native `has` kept as its fast path;
                // a Map's `contains` IS `containsKey`, so it goes through the entry lookup instead.
                val flag = caseFlag(call, context)
                if (flag == CaseFlag.Off) {
                    if (receiverIsMap) {
                        keyComparer(receiverExpr)?.let { eq ->
                            return "(ktox_entryBy($receiver, $args, $eq.__ktox_eq) !== undefined)"
                        }
                    } else {
                        elementComparer(receiverExpr)?.let { eq ->
                            return "ktox_hasBy($receiver, $args, $eq.__ktox_eq)"
                        }
                        // An element that is itself a collection compares by its contents (core names the runtime's
                        // deep comparer): `listOf(listOf(1)).contains(listOf(1))` is true.
                        call.getUserData(KtoxLoweringPass.ELEMENT_DEEP_EQUALITY)?.let { helper ->
                            return "ktox_hasBy($receiver, $args, ktox_$helper)"
                        }
                    }
                }
                val method =
                    when {
                        receiverIsMap -> "has"
                        receiverExpr?.resolvesToSetType() == true && !receiverExpr.isMapViewArrayRead() -> "has"
                        else -> "includes"
                    }
                // `contains(x, ignoreCase = true)` rendered positionally as `includes(x, true)`, whose
                // second parameter is a search POSITION: the flag was ignored and the search skipped a
                // character. Lowercasing both sides is the substring test the flag asks for.
                if (flag != CaseFlag.Off) {
                    // `char` for the same reason startsWith needs it: `contains(char: Char, ignoreCase)`
                    // names its parameter `char`, and an empty-string default is `includes("")` — true
                    // for every input.
                    val other =
                        (call.stdlibArgument("other") ?: call.stdlibArgument("char"))
                            ?.let { asExpression(it, context) }
                            ?: throw KtoxUnsupportedException(
                                "ktox: `contains` has no resolvable other/char argument in " +
                                    "`${call.text}` — an overload the String surface does not know.",
                            )
                    if (flag is CaseFlag.Dynamic) {
                        "((__s, __x, __c) => __c ? __s.toLowerCase().includes(__x.toLowerCase()) : __s.includes(__x))" +
                            "($receiver, $other, ${flag.js})"
                    } else {
                        "$receiver.toLowerCase().includes(${other.lowered()})"
                    }
                } else {
                    "$receiver.$method($args)"
                }
            }

            // Kotlin's containsAll is `every element of the argument is present`. Absent from every
            // registry it escaped the unlowered-member guard AND had no lowering, so it emitted
            // verbatim onto a Set/Array that has no such method.
            "containsAll" -> {
                // Both native legs compare by identity, so a record in the argument was "missing"
                // from a receiver that holds its equal. One comparer-driven shape serves a Set and
                // an Array receiver alike — ktox_hasBy iterates either.
                elementComparer(receiverExpr)?.let { eq ->
                    return "((__c, __xs) => { for (const __v of __xs) " +
                        "if (!ktox_hasBy(__c, __v, $eq.__ktox_eq)) return false; return true; })" +
                        "($receiver, $args)"
                }
                if (receiverExpr?.resolvesToSetType() == true && !receiverExpr.isMapViewArrayRead()) {
                    "((__s, __xs) => { for (const __v of __xs) if (!__s.has(__v)) return false; return true; })" +
                        "($receiver, $args)"
                } else {
                    "((__a, __xs) => { for (const __v of __xs) if (!__a.includes(__v)) return false; return true; })" +
                        "($listReceiver, $args)"
                }
            }

            // All three answer a SET in Kotlin, so a plain concat is not an acceptable stand-in.
            // Absent from every registry, `x union y` survived as RAW TEXT — `return x union y;`, a
            // SyntaxError that fails the whole file to parse — and `x.union(y)` as a missing method.
            // The argument is wrapped in `new Set(...)` so a List operand works and lookup is O(1).
            // All three ANSWER a Set, so with a structural element they must dedupe with the same
            // comparer they filter with — the `new Set` operand wrap is exactly the identity lookup
            // that made `intersect` on records answer empty, so the operand iterates as-is instead.
            "union" ->
                callResultElementComparer(call)?.let { eq ->
                    "new Set(ktox_dedupeBy([...$listReceiver, ...${argAt(0, "[]")}], $eq.__ktox_eq))"
                } ?: "new Set([...$listReceiver, ...${argAt(0, "[]")}])"
            "intersect" ->
                callResultElementComparer(call)?.let { eq ->
                    "((__a, __b) => new Set(ktox_dedupeBy(" +
                        "[...__a].filter((__v) => ktox_hasBy(__b, __v, $eq.__ktox_eq)), $eq.__ktox_eq)))" +
                        "($listReceiver, ${argAt(0, "[]")})"
                } ?: (
                    "((__a, __b) => new Set([...__a].filter((__v) => __b.has(__v))))" +
                        "($listReceiver, new Set(${argAt(0, "[]")}))"
                )
            "subtract" ->
                callResultElementComparer(call)?.let { eq ->
                    "((__a, __b) => new Set(ktox_dedupeBy(" +
                        "[...__a].filter((__v) => !ktox_hasBy(__b, __v, $eq.__ktox_eq)), $eq.__ktox_eq)))" +
                        "($listReceiver, ${argAt(0, "[]")})"
                } ?: (
                    "((__a, __b) => new Set([...__a].filter((__v) => !__b.has(__v))))" +
                        "($listReceiver, new Set(${argAt(0, "[]")}))"
                )

            // `indexOf`/`lastIndexOf` share JS's spelling and its startIndex, but Kotlin's third
            // parameter is `ignoreCase` — rendered positionally it became the START POSITION, so
            // `"aXbXc".indexOf("x", ignoreCase = true)` searched from index 1 and answered -1 where
            // Kotlin answers 1. Lowercasing both sides preserves the INDEX (a length-preserving map
            // on every character JS's toLowerCase touches one-to-one) while making the match
            // case-blind.
            "indexOf", "lastIndexOf" -> {
                val flag = caseFlag(call, context)
                val elementEq =
                    if (flag != CaseFlag.Off) {
                        null
                    } else {
                        elementComparer(receiverExpr)?.let { "$it.__ktox_eq" }
                            ?: call.getUserData(KtoxLoweringPass.ELEMENT_DEEP_EQUALITY)?.let { "ktox_$it" }
                    }
                if (elementEq != null) {
                    val other = call.valueArguments.firstOrNull()?.getArgumentExpression()
                    val finder = if (funcName == "lastIndexOf") "findLastIndex" else "findIndex"
                    if (other != null) {
                        return "((__xs, __v) => __xs.$finder((__e) => $elementEq(__e, __v)))" +
                            "($listReceiver, ${asExpression(other, context)})"
                    }
                }
                // The String overloads name their needle `string` or `char`; a List's is `element`, and JS's Array
                // methods answer that one as Kotlin does.
                val needleArg = call.stdlibArgument("string") ?: call.stdlibArgument("char")
                if (needleArg == null) return "$listReceiver.$funcName($args)"
                val needle = asExpression(needleArg, context)
                val start = call.stdlibArgument("startIndex")?.let { asExpression(it, context) }
                val ignoreCase = flag == CaseFlag.On
                val dynamic = (flag as? CaseFlag.Dynamic)?.js
                when {
                    // A flag held in a value is read when the call runs, choosing between the two searches below.
                    dynamic != null && funcName == "indexOf" ->
                        "((__s, __x, __f, __c) => { if (!__c) return __s.indexOf(__x, __f); " +
                            "const __i = __f === undefined || __f < 0 ? 0 : __f; " +
                            "return __i > __s.length ? -1 : __s.toLowerCase().indexOf(__x.toLowerCase(), __i); })" +
                            "($receiver, $needle, ${start ?: "undefined"}, $dynamic)"
                    dynamic != null ->
                        "((__s, __x, __f, __c) => { const __i = Math.min(__f === undefined ? __s.length - 1 : __f, " +
                            "__c ? __s.length - 1 : __s.length - __x.length); return __i < 0 ? -1 : " +
                            "(__c ? __s.toLowerCase().lastIndexOf(__x.toLowerCase(), __i) : __s.lastIndexOf(__x, __i)); })" +
                            "($receiver, $needle, ${start ?: "undefined"}, $dynamic)"
                    // A case-sensitive indexOf is the JVM's String.indexOf, which JS's indexOf matches at both ends.
                    funcName == "indexOf" && !ignoreCase ->
                        "$receiver.indexOf($needle${start?.let { ", $it" } ?: ""})"
                    // With ignoreCase it is Kotlin's region scan over startIndex through the length, which finds nothing
                    // past the length, not even an empty needle.
                    funcName == "indexOf" ->
                        "((__s, __x, __f) => { const __i = __f === undefined || __f < 0 ? 0 : __f; " +
                            "return __i > __s.length ? -1 : __s.toLowerCase().indexOf(__x.toLowerCase(), __i); })" +
                            "($receiver, $needle, ${start ?: "undefined"})"
                    // lastIndexOf starts at startIndex, by default the last index, clamped to the last index a match could
                    // begin at (the JVM's String.lastIndexOf) or, with ignoreCase, to the last index (Kotlin's region
                    // scan). JS's own lastIndexOf clamps to the length instead, and reads a negative start as 0.
                    else -> {
                        val bound = if (ignoreCase) "__s.length - 1" else "__s.length - __x.length"
                        val search =
                            if (ignoreCase) {
                                "__s.toLowerCase().lastIndexOf(__x.toLowerCase(), __i)"
                            } else {
                                "__s.lastIndexOf(__x, __i)"
                            }
                        "((__s, __x, __f) => { const __i = Math.min(__f === undefined ? __s.length - 1 : __f, $bound); " +
                            "return __i < 0 ? -1 : $search; })($receiver, $needle, ${start ?: "undefined"})"
                    }
                }
            }

            // In-place mutators are container-shape-sensitive: a JS Set/Map is a real Set/Map
            // (not an Array), so the Array lowerings are TypeErrors or silent no-ops on them
            // (`set.push` undefined, `map.remove-by-splice` never fires, `map.length = 0`
            // leaves every entry — pocket2 KTOX-ISSUES #54). Resolution is conservative:
            // an unresolvable receiver keeps the Array lowering.
            // Kotlin's `MutableSet.add` answers a BOOLEAN — true iff the element was new — and these
            // branches were `writer.line(...)`-only, returning "". So `return s.add(k)` emitted
            // `return ;` (undefined where Kotlin answers a Boolean, so the `if (seen.add(k))` dedupe
            // idiom silently never fired), and in CONDITION position `if (s.add(k))` emitted
            // `if ()` — a JS SyntaxError — having already added TWICE.
            //
            // Receiver and argument are each bound once as IIFE parameters, so a side-effecting
            // receiver is evaluated exactly once.
            // In pure statement position the value goes nowhere, so the cheap native call stands —
            // identical effect, far better output ([isDiscardedStatement]).
            // Kotlin's TWO-argument overloads insert AT AN INDEX. `q.add(1, "b")` emitted
            // `q.push(1, "b")`, so the INDEX became an element and travelled on — no throw, a list one
            // element too long with a number in it. `q.addAll(1, listOf("b"))` emitted
            // `q.push(...1, [...])`, a TypeError. Arity is the discriminator, and a named `index =` is
            // read by name; lua's ktox_add already implemented this contract correctly and is the
            // reference.
            "add" -> {
                val isSet = receiverExpr?.resolvesToSetType() == true && !receiverExpr.isMapViewArrayRead()
                val indexArg = paramArg("index", 0).takeIf { regularArgs.size >= 2 }
                val elementArg = if (indexArg != null) paramArg("element", 1) ?: "undefined" else args
                // A structural element defeats the size-delta trick: `Set.add` cannot see that the
                // set already holds an EQUAL member, so it both double-inserted and answered true
                // where Kotlin answers false. The membership test runs in BOTH positions — a
                // discarded `s.add(P(1))` must not grow the set either.
                val setEq = if (isSet) elementComparer(receiverExpr) else null
                when {
                    indexArg != null && call.isDiscardedStatement() -> "$receiver.splice($indexArg, 0, $elementArg)"
                    indexArg != null ->
                        "((__a, __i, __v) => { __a.splice(__i, 0, __v); return true; })" +
                            "($receiver, $indexArg, $elementArg)"
                    setEq != null && call.isDiscardedStatement() ->
                        "((__s, __v) => { if (!ktox_hasBy(__s, __v, $setEq.__ktox_eq)) __s.add(__v); })" +
                            "($receiver, $args)"
                    setEq != null ->
                        "((__s, __v) => { if (ktox_hasBy(__s, __v, $setEq.__ktox_eq)) return false; " +
                            "__s.add(__v); return true; })($receiver, $args)"
                    call.isDiscardedStatement() && isSet -> "$receiver.add($args)"
                    call.isDiscardedStatement() -> "$receiver.push($args)"
                    isSet ->
                        "((__s, __v) => { const __n = __s.size; __s.add(__v); return __s.size !== __n; })" +
                            "($receiver, $args)"
                    else -> "((__a, __v) => { __a.push(__v); return true; })($receiver, $args)"
                }
            }

            "addAll" -> {
                val indexArg = paramArg("index", 0).takeIf { regularArgs.size >= 2 }
                val collArg = if (indexArg != null) paramArg("elements", 1) ?: "[]" else args
                if (indexArg != null) {
                    "((__a, __i, __xs) => { __a.splice(__i, 0, ...__xs); return __xs.length > 0; })" +
                        "($receiver, $indexArg, $collArg)"
                } else if (receiverExpr?.resolvesToSetType() == true && !receiverExpr.isMapViewArrayRead()) {
                    // `push` is not a Set method — this was a TypeError at first use, and a Set has
                    // no single-call bulk add, so the loop stands in both positions.
                    elementComparer(receiverExpr)?.let { eq ->
                        return "((__s, __xs) => { let __c = false; for (const __v of __xs) " +
                            "if (!ktox_hasBy(__s, __v, $eq.__ktox_eq)) { __s.add(__v); __c = true; } " +
                            "return __c; })($receiver, $collArg)"
                    }
                    "((__s, __xs) => { const __n = __s.size; for (const __v of __xs) __s.add(__v); " +
                        "return __s.size !== __n; })($receiver, $collArg)"
                } else if (call.isDiscardedStatement()) {
                    "$receiver.push(...$collArg)"
                } else {
                    "((__a, __xs) => { const __n = __a.length; __a.push(...__xs); " +
                        "return __a.length !== __n; })($receiver, $collArg)"
                }
            }

            // A MutableList's (and ArrayDeque's) ends: Kotlin's addFirst / addLast answer Unit.
            "addFirst" -> "$receiver.unshift($args)"
            "addLast" -> "$receiver.push($args)"
            "removeFirst" -> "ktox_removeFirst($receiver)"
            "removeFirstOrNull" -> "ktox_removeFirstOrNull($receiver)"
            "removeLast" -> "ktox_removeLast($receiver)"
            "removeLastOrNull" -> "ktox_removeLastOrNull($receiver)"

            // `splice(i, 1)` returns the REMOVED slice; Kotlin's removeAt answers the element, so
            // index it. Was emitted verbatim as `arr.removeAt(i)` — a TypeError that skipped the
            // rest of the panorama script, taking the caller with it (#221).
            "removeAt" -> "$receiver.splice($args, 1)[0]"

            // In-place, and answering Kotlin's Boolean "did anything go". A filter-and-reassign
            // cannot stand in: the caller holds the same array. The compacting write-index loop
            // avoids `splice(0, len, ...kept)`, whose spread blows the stack on a large list.
            //
            // Two splits are mandatory here and neither was made. By RECEIVER SHAPE: on a Set
            // `__a.length` is undefined, so the loop never ran, `__a.length = __w` created a junk own
            // property, and it returned TRUE — a silent no-op CLAIMING it changed the collection. And
            // by OVERLOAD: the collection form's argument is a COLLECTION, not a predicate, so
            // `xs.removeAll(listOf(1))` invoked it as `__p(element)` — `__p is not a function`.
            // Both overloads are unary, so they are distinguished by the ARGUMENT NODE (a lambda
            // argument is the predicate) rather than by arity.
            // The JVM's members of a collection, which Kotlin's own library has under other names: `removeIf` is
            // `removeAll` by a predicate, on a list or a set alike, and `replaceAll` writes each element's answer back.
            "removeIf" -> "ktox_coll_removeWhere($receiver, ${funcExpr("it")})"
            "replaceAll" ->
                if (receiverIsCharSequence || receiverIsMap) {
                    plainDotCall()
                } else {
                    "((__a, __f) => { for (let __i = 0; __i < __a.length; __i++) __a[__i] = __f(__a[__i]); })" +
                        "($receiver, ${funcExpr("it")})"
                }
            "shuffle" -> if (call.valueArguments.isEmpty()) "ktox_shuffle($receiver)" else plainDotCall()

            "removeAll", "retainAll" -> {
                val isRemove = funcName == "removeAll"
                val hasPredicate = trailingLambda != null
                val isSet = receiverExpr?.resolvesToSetType() == true && !receiverExpr.isMapViewArrayRead()
                val predicate = if (hasPredicate) lambdaStr("it", implicitReturn = true) else args
                // The collection overload compares ELEMENTS, so a structural type scans by
                // comparer on both container shapes; the predicate overload compares nothing.
                val collectionEq = if (hasPredicate) null else elementComparer(receiverExpr)
                when {
                    isSet && hasPredicate -> {
                        val test = if (isRemove) "__p(__v)" else "!__p(__v)"
                        "((__s, __p) => { let __c = false; for (const __v of [...__s]) " +
                            "if ($test) { __s.delete(__v); __c = true; } return __c; })($receiver, $predicate)"
                    }
                    isSet && isRemove ->
                        collectionEq?.let { eq ->
                            "((__s, __xs) => { let __c = false; for (const __v of __xs) " +
                                "for (const __e of [...__s]) if ($eq.__ktox_eq(__e, __v)) " +
                                "{ __s.delete(__e); __c = true; } return __c; })($receiver, $predicate)"
                        } ?: (
                            "((__s, __xs) => { let __c = false; for (const __v of __xs) " +
                                "__c = __s.delete(__v) || __c; return __c; })($receiver, $predicate)"
                        )
                    isSet ->
                        // retainAll(collection): keep only what the operand contains.
                        collectionEq?.let { eq ->
                            "((__s, __xs) => { let __c = false; for (const __e of [...__s]) " +
                                "if (!ktox_hasBy(__xs, __e, $eq.__ktox_eq)) { __s.delete(__e); __c = true; } " +
                                "return __c; })($receiver, $predicate)"
                        } ?: (
                            "((__s, __xs) => { const __k = new Set(__xs); let __c = false; " +
                                "for (const __v of [...__s]) if (!__k.has(__v)) { __s.delete(__v); __c = true; } " +
                                "return __c; })($receiver, $predicate)"
                        )
                    else -> {
                        // A list compacts in place — a filter-and-reassign cannot stand in, because
                        // the caller holds the same array. The write-index loop avoids
                        // `splice(0, len, ...kept)`, whose spread blows the stack on a large list.
                        val keep =
                            when {
                                hasPredicate && isRemove -> "!__p(__a[__r])"
                                hasPredicate -> "__p(__a[__r])"
                                collectionEq != null && isRemove -> "!ktox_hasBy(__p, __a[__r], $collectionEq.__ktox_eq)"
                                collectionEq != null -> "ktox_hasBy(__p, __a[__r], $collectionEq.__ktox_eq)"
                                isRemove -> "!__p.includes(__a[__r])"
                                else -> "__p.includes(__a[__r])"
                            }
                        "((__a, __p) => { let __w = 0; for (let __r = 0; __r < __a.length; __r++) " +
                            "if ($keep) __a[__w++] = __a[__r]; const __changed = __a.length !== __w; " +
                            "__a.length = __w; return __changed; })($receiver, $predicate)"
                    }
                }
            }

            // Real methods, wrong prototype: KtoxSequence has drop/take and no slice, an Array has
            // slice and neither of the others, and emitting either onto the wrong one is a
            // TypeError at first use (#221). A sequence keeps its own method call.
            // `slice` is an Array method; a Set has none, so these took the shape-aware snapshot.
            // Kotlin's `require(n >= 0)`. `take(-1)` was `slice(0, -1)`, which drops the LAST element,
            // and `drop(-1)` was `slice(-1)`, which KEEPS only the last — both answered a plausible
            // list where Kotlin throws IllegalArgumentException.
            // Kotlin's takeWhile / dropWhile on a list: JS's array has neither; the predicate runs until it first fails.
            "takeWhile" ->
                if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    "((__a, __p) => { const __r = []; for (const __x of __a) { if (!__p(__x)) break; __r.push(__x); } return __r; })" +
                        "($listReceiver, ${funcExpr("it")})"
                }
            "dropWhile" ->
                if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    "((__a, __p) => { let __i = 0; while (__i < __a.length && __p(__a[__i])) __i++; return __a.slice(__i); })" +
                        "($listReceiver, ${funcExpr("it")})"
                }
            "drop" ->
                if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    val negative =
                        ktoxExceptionValue(
                            "IllegalArgumentException",
                            "\"Requested element count \" + __n + \" is less than zero.\"",
                        )
                    "((__a, __n) => { if (__n < 0) throw $negative; " +
                        "return __a.slice(__n); })($listReceiver, $args)"
                }
            "take" ->
                if (receiverIsSequence) {
                    plainDotCall()
                } else {
                    val negative =
                        ktoxExceptionValue(
                            "IllegalArgumentException",
                            "\"Requested element count \" + __n + \" is less than zero.\"",
                        )
                    "((__a, __n) => { if (__n < 0) throw $negative; " +
                        "return __a.slice(0, __n); })($listReceiver, $args)"
                }

            // The tail-anchored twins, absent from every registry and so emitted verbatim onto an
            // array that has no such method. The receiver's LENGTH is read twice, so it is bound once.
            "takeLast" -> {
                val negative =
                    ktoxExceptionValue(
                        "IllegalArgumentException",
                        "\"Requested element count \" + __n + \" is less than zero.\"",
                    )
                "((__a, __n) => { if (__n < 0) throw $negative; " +
                    "return __a.slice(Math.max(0, __a.length - __n)); })" +
                    "($listReceiver, $args)"
            }
            "dropLast" -> {
                val negative =
                    ktoxExceptionValue(
                        "IllegalArgumentException",
                        "\"Requested element count \" + __n + \" is less than zero.\"",
                    )
                "((__a, __n) => { if (__n < 0) throw $negative; " +
                    "return __a.slice(0, Math.max(0, __a.length - __n)); })" +
                    "($listReceiver, $args)"
            }
            "takeLastWhile" ->
                "((__a, __p) => { let __i = __a.length; while (__i > 0 && __p(__a[__i - 1])) __i--; " +
                    "return __a.slice(__i); })($listReceiver, ${funcExpr("it")})"
            "dropLastWhile" ->
                "((__a, __p) => { let __i = __a.length; while (__i > 0 && __p(__a[__i - 1])) __i--; " +
                    "return __a.slice(0, __i); })($listReceiver, ${funcExpr("it")})"

            // Kotlin's `slice` takes an IntRange (INCLUSIVE of `last`) or any collection of indices.
            // Registered nowhere, it fell through to a verbatim call and COLLIDED with
            // Array.prototype.slice, whose end bound is exclusive and which has no index-collection
            // overload at all: `xs.slice(listOf(0, 2))` answered the whole list where Kotlin answers
            // two elements, and `xs.slice(1..2)` reached `ktox_rangeTo` — undefined under a plain js
            // target. A range renders as a materialized index array here, so ONE lowering serves both.
            "slice" ->
                "((__a, __ix) => Array.from(__ix, (__k) => __a[__k]))($listReceiver, $args)"

            // A list's `set` by name is the indexed write, which answers the element it replaced and checks the
            // bound as `get` does. A JS array has no `set`, and a Map's is its own.
            "set" ->
                if (receiverIsMap || regularArgs.size != 2) {
                    "$receiver.set($args)"
                } else {
                    "((__a, __i, __v) => { if (__i < 0 || __i >= __a.length) throw " +
                        ktoxExceptionValue(
                            "IndexOutOfBoundsException",
                            "\"Index \" + __i + \" out of bounds for length \" + __a.length",
                        ) + "; const __o = __a[__i]; __a[__i] = __v; return __o; })($receiver, $args)"
                }

            // Kotlin's `get` is the same read as indexing, PLUS the bound check that separates it from
            // getOrNull. Registered only for maps, a list receiver reached no lowering at all.
            "get" ->
                if (receiverIsMap) {
                    // `Map.get` keys on SameValueZero, so a structural key read `undefined` — an
                    // answer indistinguishable from an absent entry. Only a structural MISS pays
                    // for the scan; the native lookup stays the fast path inside ktox_entryBy.
                    keyComparer(receiverExpr)?.let { eq ->
                        return "((__e) => __e === undefined ? undefined : __e[1])" +
                            "(ktox_entryBy($receiver, $args, $eq.__ktox_eq))"
                    }
                    "$receiver.get($args)"
                } else {
                    // The bound check IS the difference from getOrNull, so it throws what Kotlin throws:
                    // IndexOutOfBoundsException, which a clause naming it can take.
                    "((__a, __i) => { if (__i < 0 || __i >= __a.length) throw " +
                        ktoxExceptionValue(
                            "IndexOutOfBoundsException",
                            "\"Index \" + __i + \" out of bounds for length \" + __a.length",
                        ) + "; return __a[__i]; })($listReceiver, $args)"
                }

            // Kotlin's array→list and list→array conversions are all the same copy in JS, and `asList`
            // may alias (that IS its view semantics). None were registered, so all of them emitted
            // verbatim onto an array that has none of them.
            "toTypedArray", "toIntArray", "toLongArray", "toShortArray", "toByteArray",
            "toFloatArray", "toDoubleArray", "toBooleanArray",
            -> "Array.from($listReceiver)"

            "asList" -> "$listReceiver"

            // asReversed() is a write-through VIEW in Kotlin, which no target represents cheaply. It
            // is lowered to reversed()'s COPY, and a WRITE through the result is rejected by
            // [rejectMapViewMutation]'s sibling guard below — a copy without that rejection would be a
            // silently-wrong defect waiting to be filed.
            "asReversed" -> "[...$listReceiver].reverse()"

            // copyOf(n) PADS where n is longer, and with the ELEMENT's default — 0, false, or null in the
            // Array<T?> an Array<T> copies into — which only the receiver's type knows. It padded with 0
            // whatever the array held, and a negative n silently dropped elements from the end.
            "copyOf" ->
                if (args.isEmpty()) {
                    "$listReceiver.slice()"
                } else {
                    "ktox_copyOf($listReceiver, $args, ${arrayPadding(receiverExpr, call)})"
                }

            // subList's bounds contract on an array — the inline slice arrow CLAMPED the same way.
            "copyOfRange" -> "ktox_copyOfRange($listReceiver, ${argAt(0, "0")}, ${argAt(1, "0")})"

            // chunked / windowed. Both were BUILD REJECTIONS on a list receiver, and on a SEQUENCE
            // they reached plainDotCall in SOURCE order — so `chunked(2) { it.size }` handed the
            // transform to the runtime as a second positional argument it ignored (answering lists
            // where the caller wanted numbers), and `windowed(size = 2, partialWindows = true)` handed
            // `true` to `step`, where `i += true` coerces to 1 and partialWindows stayed falsy.
            // Every slot is read BY NAME and the trailing lambda always occupies `transform`.
            "chunked" -> {
                val size = paramArg("size", 0) ?: "1"
                val transform = if (trailingLambda != null) lambdaStr("it", implicitReturn = true) else "null"
                if (receiverIsSequence) {
                    "$receiver.chunked($size, $transform)"
                } else {
                    // Kotlin's `require(size > 0)`: an IllegalArgumentException a clause can take.
                    val badSize =
                        ktoxExceptionValue(
                            "IllegalArgumentException",
                            "\"size \" + __n + \" must be greater than zero.\"",
                        )
                    "((__a, __n, __f) => { if (__n <= 0) throw $badSize; const __r = []; " +
                        "for (let __i = 0; __i < __a.length; __i += __n) { const __c = __a.slice(__i, __i + __n); " +
                        "__r.push(__f ? __f(__c) : __c); } return __r; })($listReceiver, $size, $transform)"
                }
            }

            // Kotlin's zipWithNext: adjacent PAIRS, or the transform of each adjacent pair. A Pair is
            // a two-element array here, which is what the destructuring lowering reads.
            "zipWithNext" -> {
                val transform = if (trailingLambda != null) lambdaStr("a, b", implicitReturn = true) else "null"
                if (receiverIsSequence) {
                    "$receiver.zipWithNext($transform)"
                } else {
                    "((__a, __f) => { const __r = []; for (let __i = 0; __i + 1 < __a.length; __i++) { " +
                        "__r.push(__f ? __f(__a[__i], __a[__i + 1]) : new ktox_Pair(__a[__i], __a[__i + 1])); } return __r; })" +
                        "($listReceiver, $transform)"
                }
            }

            "windowed" -> {
                val size = paramArg("size", 0) ?: "1"
                val step = paramArg("step", 1) ?: "1"
                val partial = paramArg("partialWindows", 2) ?: "false"
                val transform = if (trailingLambda != null) lambdaStr("it", implicitReturn = true) else "null"
                if (receiverIsSequence) {
                    "$receiver.windowed($size, $step, $partial, $transform)"
                } else {
                    // Kotlin's `require(size > 0 && step > 0)`: an IllegalArgumentException a clause can take.
                    val badSize =
                        ktoxExceptionValue(
                            "IllegalArgumentException",
                            "\"size \" + __n + \" and step \" + __st + \" must be greater than zero.\"",
                        )
                    "((__a, __n, __st, __p, __f) => { if (__n <= 0 || __st <= 0) throw $badSize; const __r = []; " +
                        "for (let __i = 0; __i < __a.length; __i += __st) { const __w = __a.slice(__i, __i + __n); " +
                        "if (__w.length === __n || __p) __r.push(__f ? __f(__w) : __w); } return __r; })" +
                        "($listReceiver, $size, $step, $partial, $transform)"
                }
            }

            // Explicit `.invoke()` on a FUNCTION VALUE — the receiver IS the callable (#153);
            // an operator-invoke class (untagged) keeps its method dispatch.
            "invoke" -> {
                if (call.getUserData(KtoxLoweringPass.FUNCTION_VALUE_INVOKE) == true) {
                    "$receiver(${callArguments()})"
                } else {
                    plainDotCall()
                }
            }

            "remove" -> {
                if (receiverIsMap) {
                    // Kotlin's `MutableMap.remove(k)` answers the PREVIOUS VALUE; `Map.delete`
                    // answers a Boolean, so a used result was `true` where Kotlin answers `1`. Read
                    // before writing, receiver and key bound once, and normalize `undefined` → null
                    // the way every other OrNull-shaped lowering here does — Kotlin's answer is `V?`.
                    // In statement position the cheap delete stands. A structural key deletes the
                    // EXISTING entry, which `delete(k)` could never find.
                    keyComparer(receiverExpr)?.let { eq ->
                        return "((__m, __k) => { const __e = ktox_entryBy(__m, __k, $eq.__ktox_eq); " +
                            "if (__e === undefined) return null; __m.delete(__e[0]); return __e[1]; })" +
                            "($receiver, $args)"
                    }
                    if (call.isDiscardedStatement()) {
                        "$receiver.delete($args)"
                    } else {
                        "((__m, __k) => { const __o = __m.get(__k); __m.delete(__k); " +
                            "return __o === undefined ? null : __o; })($receiver, $args)"
                    }
                } else if (receiverExpr?.resolvesToSetType() == true && !receiverExpr.isMapViewArrayRead()) {
                    elementComparer(receiverExpr)?.let { eq ->
                        return "((__s, __v) => { for (const __e of __s) if ($eq.__ktox_eq(__e, __v)) " +
                            "{ __s.delete(__e); return true; } return false; })($receiver, $args)"
                    }
                    "$receiver.delete($args)"
                } else if (elementComparer(receiverExpr) != null) {
                    // A list removes the first element EQUAL to the argument: by its comparer for a data class or
                    // a collection, which indexOf's identity never found (`xs.remove(P(1))` answered false).
                    "((__a, __v) => { const __i = __a.findIndex((__e) => ${elementComparer(receiverExpr)}.__ktox_eq(__e, __v)); " +
                        "if (__i < 0) return false; __a.splice(__i, 1); return true; })($receiver, $args)"
                } else if (call.isDiscardedStatement()) {
                    "((__a, __v) => { const __i = __a.indexOf(__v); if (__i >= 0) __a.splice(__i, 1); })" +
                        "($receiver, $args)"
                } else {
                    // A single EXPRESSION carrying Kotlin's Boolean. This used to write two
                    // `writer.line` STATEMENTS and return "", so `val b = q.remove("a")` emitted
                    // `const b = ;` — a LOAD-TIME SyntaxError that kills the whole module, not one
                    // call — `return q.remove(x)` emitted `return;`, and `if (q.remove(x))` declared
                    // `const __idx` TWICE in one scope AND removed twice. The receiver was also
                    // emitted twice, so a side-effecting receiver ran twice.
                    "((__a, __v) => { const __i = __a.indexOf(__v); if (__i < 0) return false; " +
                        "__a.splice(__i, 1); return true; })($receiver, $args)"
                }
            }

            // Same statement shape as `remove` had, and the same latent double evaluation of the
            // receiver — its "" result simply is not read as a value today. An expression keeps both
            // positions correct.
            "clear" -> {
                val isKeyed =
                    receiverExpr?.resolvesToMapType() == true || receiverExpr?.resolvesToSetType() == true
                // In pure statement position the cheap native form stands, exactly as `add`/`put`
                // already do. Elsewhere it has to be an EXPRESSION: the old `writer.line` shape
                // returned "", so `clear()` anywhere a value was read emitted nothing at all.
                if (call.isDiscardedStatement()) {
                    if (isKeyed) "$receiver.clear()" else "$receiver.length = 0"
                } else if (isKeyed) {
                    "((__c) => { __c.clear(); })($receiver)"
                } else {
                    "((__c) => { __c.length = 0; })($receiver)"
                }
            }

            "size" -> {
                if (receiverExpr?.resolvesToMapType() == true || receiverExpr?.resolvesToSetType() == true) {
                    "$receiver.size"
                } else {
                    "$receiver.length"
                }
            }

            // Map operations
            "containsKey" -> {
                keyComparer(receiverExpr)?.let { eq ->
                    return "(ktox_entryBy($receiver, $args, $eq.__ktox_eq) !== undefined)"
                }
                "$receiver.has($args)"
            }

            "containsValue" -> {
                "Array.from($receiver.values()).includes($args)"
            }

            // `??` treats a STORED null as absent, so `getOrDefault("a", 7)` on a map holding
            // `"a" -> null` answered 7 where Kotlin answers null. `has` is the presence test Kotlin
            // means. The arguments are also read BY NAME: a purely positional `argAt` swapped them
            // for `getOrDefault(defaultValue = 7, key = "a")`, the failure `paramArg` exists for.
            "getOrDefault" -> {
                val key = paramArg("key", 0) ?: "undefined"
                val default = paramArg("defaultValue", 1) ?: "null"
                keyComparer(receiverExpr)?.let { eq ->
                    return "((__m, __k, __d) => { const __e = ktox_entryBy(__m, __k, $eq.__ktox_eq); " +
                        "return __e === undefined ? __d : __e[1]; })($receiver, $key, $default)"
                }
                "((__m, __k, __d) => __m.has(__k) ? __m.get(__k) : __d)($receiver, $key, $default)"
            }

            // Kotlin Map.getValue THROWS on a missing key — the lib helper carries the throw
            // (an inline `.get()` would silently read undefined, #144). The structural-key form
            // keeps the helper's message so the failure stays recognizable.
            "getValue" -> {
                keyComparer(receiverExpr)?.let { eq ->
                    // NoSuchElementException, as Kotlin's getValue throws — the same type ktox_getValue
                    // carries for the plain-key form, so both spellings are caught by one clause.
                    val missing =
                        ktoxExceptionValue(
                            "NoSuchElementException",
                            "\"Key \" + __k + \" is missing in the map.\"",
                        )
                    return "((__m, __k) => { const __e = ktox_entryBy(__m, __k, $eq.__ktox_eq); " +
                        "if (__e === undefined) throw $missing; return __e[1]; })($receiver, $args)"
                }
                "ktox_getValue($receiver, $args)"
            }

            // Kotlin's map getOrElse IS `get(key) ?: defaultValue()`, so a stored NULL takes the default as much as an
            // absent key does — asking `has` answered the stored null instead. A stored `false` is not null and keeps
            // its own value, which is why the test is against null rather than truthiness, and `??` is not written
            // because panorama's V8 does not have it. The default stays LAZY: Kotlin runs it only on the miss.
            "getOrElse" -> {
                if (receiverIsMap) {
                    keyComparer(receiverExpr)?.let { eq ->
                        return "((__m, __k, __f) => { const __e = ktox_entryBy(__m, __k, $eq.__ktox_eq); " +
                            "return (__e === undefined || __e[1] === null || __e[1] === undefined) ? __f() : __e[1]; })" +
                            "($receiver, ${paramArg("key", 0) ?: "undefined"}, ${funcExpr(null)})"
                    }
                    "((__m, __k, __f) => { const __v = __m.get(__k); " +
                        "return (__v === null || __v === undefined) ? __f() : __v; })" +
                        "($receiver, ${paramArg("key", 0) ?: "undefined"}, ${funcExpr(null)})"
                } else {
                    // The LIST overload: registered only for maps, it fell through verbatim
                    // (`xs.getOrElse is not a function`). Kotlin passes the INDEX to the default
                    // lambda, and the lambda is INLINE — so it must only run on the miss path; an
                    // eager default would be a second, separate defect.
                    "((__a, __i, __f) => (__i >= 0 && __i < __a.length) ? __a[__i] : __f(__i))" +
                        "($listReceiver, ${paramArg("index", 0) ?: "0"}, ${funcExpr("it")})"
                }
            }

            // getOrPut invokes its default ONLY on a miss and stores it; receiver and key bound once.
            "getOrPut" -> {
                keyComparer(receiverExpr)?.let { eq ->
                    return "((__m, __k, __f) => { const __e = ktox_entryBy(__m, __k, $eq.__ktox_eq); " +
                        "if (__e !== undefined) return __e[1]; const __v = __f(); " +
                        "__m.set(__k, __v); return __v; })" +
                        "($receiver, ${paramArg("key", 0) ?: "undefined"}, ${funcExpr(null)})"
                }
                "((__m, __k, __f) => { if (__m.has(__k)) return __m.get(__k); const __v = __f(); " +
                    "__m.set(__k, __v); return __v; })" +
                    "($receiver, ${paramArg("key", 0) ?: "undefined"}, ${funcExpr(null)})"
            }

            // Kotlin answers the PREVIOUS value, or null when the key was absent.
            "putIfAbsent" -> {
                keyComparer(receiverExpr)?.let { eq ->
                    return "((__m, __k, __v) => { const __e = ktox_entryBy(__m, __k, $eq.__ktox_eq); " +
                        "if (__e !== undefined) return __e[1]; __m.set(__k, __v); return null; })" +
                        "($receiver, ${paramArg("key", 0) ?: "undefined"}, ${paramArg("value", 1) ?: "undefined"})"
                }
                "((__m, __k, __v) => { if (__m.has(__k)) return __m.get(__k); __m.set(__k, __v); return null; })" +
                    "($receiver, ${paramArg("key", 0) ?: "undefined"}, ${paramArg("value", 1) ?: "undefined"})"
            }

            "put" -> {
                // `Map.prototype.set` returns the MAP, and Kotlin's `put` returns the previous VALUE
                // — a used result was `[object Map]` where Kotlin answers `1`. Read before writing.
                // In statement position the cheap set stands. A structural key must land on the
                // EXISTING entry in both positions — LinkedHashMap's contract: the first insertion
                // keeps the slot, the last value wins it.
                val key = paramArg("key", 0) ?: "undefined"
                val value = paramArg("value", 1) ?: "undefined"
                keyComparer(receiverExpr)?.let { eq ->
                    return "((__m, __k, __v) => { const __e = ktox_entryBy(__m, __k, $eq.__ktox_eq); " +
                        "__m.set(__e === undefined ? __k : __e[0], __v); " +
                        "return __e === undefined ? null : __e[1]; })($receiver, $key, $value)"
                }
                if (call.isDiscardedStatement()) {
                    "$receiver.set($key, $value)"
                } else {
                    "((__m, __k, __v) => { const __o = __m.get(__k); __m.set(__k, __v); " +
                        "return __o === undefined ? null : __o; })($receiver, $key, $value)"
                }
            }

            "putAll" -> {
                "((__m, __o) => { for (const [__k, __v] of __o) __m.set(__k, __v); })($receiver, $args)"
            }

            // A JS Map's constructor accepts an iterable of `[k, v]` entries — which is exactly how a
            // Pair renders — so ONE lowering serves both a Map receiver and a `List<Pair>` receiver.
            // `toMutableMap` is the same shallow copy, and the copy must be independent.
            "toMap", "toMutableMap" -> {
                // A `List<Pair>` receiver may hold two structurally-equal keys; Kotlin's result
                // keeps one entry, last value winning.
                callResultKeyComparer(call)?.let { eq ->
                    return "new Map(ktox_entriesDedupeBy($receiver, $eq.__ktox_eq))"
                }
                "new Map($receiver)"
            }

            // Kotlin hands mapValues/mapKeys a `Map.Entry`, so the selector is applied to the entry
            // record — which is what `mapEntries` builds, with `.key`/`.value` AND `[0]`/`[1]`.
            "mapValues" -> {
                "new Map($mapEntries.map((__e) => [__e[0], (${funcExpr("it")})(__e)]))"
            }

            "mapKeys" -> {
                // A key TRANSFORM is precisely where structurally-equal keys must collapse —
                // Kotlin keeps the entry whose key was transformed LAST.
                val entries = "$mapEntries.map((__e) => [(${funcExpr("it")})(__e), __e[1]])"
                callResultKeyComparer(call)?.let { eq -> "new Map(ktox_entriesDedupeBy($entries, $eq.__ktox_eq))" }
                    ?: "new Map($entries)"
            }

            // filterKeys/filterValues take the KEY / the VALUE, not the entry.
            "filterKeys" -> {
                "new Map([...$receiver].filter((__e) => (${funcExpr("it")})(__e[0])))"
            }

            "filterValues" -> {
                "new Map([...$receiver].filter((__e) => (${funcExpr("it")})(__e[1])))"
            }

            // Kotlin types a map's `keys` as a SET, and a Set it is here: a `Set<K>` parameter handed `m.keys` asked
            // `.has` of an Array (a TypeError), and `m.keys.size` read `.length` of one.
            "keys" -> {
                "new Set($receiver.keys())"
            }

            "values" -> {
                "Array.from($receiver.values())"
            }

            "entries" -> {
                // Pair arrays WITH key/value attached: destructuring consumers keep `[k, v]`,
                // and Kotlin `Map.Entry.key`/`.value` property reads (emitted verbatim) resolve
                // instead of being undefined. In a Set, as Kotlin types `entries`: a local or a parameter typed
                // Set<Map.Entry> asks `.size` and `.has` of it.
                "new Set(Array.from($receiver.entries(), function (e) { e.key = e[0]; e.value = e[1]; return e; }))"
            }

            // Tuple / Map.Entry `componentN()` → the 0-based index read `first`/`second`/`third` get.
            // Positional destructuring was already lowered; the EXPLICIT call form — what an author
            // writes mid-chain, where destructuring is unavailable — emitted verbatim onto an array
            // and threw. A DATA CLASS `componentN()` means the Nth DECLARED property, a different
            // rendering from the same name, so this is gated on the receiver's type.
            in KotlinMetadata.TUPLE_COMPONENT_FUNCTIONS.keys -> {
                val index = tupleComponentIndex(funcName, call, receiverExpr)
                // No tuple index and still stdlib-eligible means core could not type the receiver at
                // all — a componentN on a class the PROGRAM declares is stamped a member call and
                // never reaches here. Emitting `recv.componentN()` blind is the #234 shape: it parses,
                // and it is `componentN is not a function` the first time it runs. Rejected at every
                // arity, where lua's guard used to reject 1 and 2 and wave 3 through.
                index?.let { "$receiver[${it - 1}]" } ?: rejectUntypedComponentN(call, funcName)
            }

            // String operations
            "length" -> {
                "$receiver.length"
            }

            "hashCode" -> {
                "ktox_hashCode($receiver)"
            }

            "uppercase", "toUpperCase" -> {
                "$receiver.toUpperCase()"
            }

            "lowercase", "toLowerCase" -> {
                "$receiver.toLowerCase()"
            }

            // Kotlin's trim family takes a Char vararg or a PREDICATE, and both were dropped: the
            // argument vanished and `"xxaxx".trim('x')` answered the whole receiver back. The
            // no-argument spelling is whitespace and stays JS's own `trim`.
            "trim", "trimStart", "trimEnd" -> {
                val predicate = charPredicateArgument(call, context)
                if (predicate == null) {
                    "$receiver.${if (funcName == "trim") "trim" else funcName}()"
                } else {
                    val fromStart = funcName != "trimEnd"
                    val fromEnd = funcName != "trimStart"
                    "((__s, __p) => { let __a = 0; let __b = __s.length; " +
                        (if (fromStart) "while (__a < __b && __p(__s[__a])) __a++; " else "") +
                        (if (fromEnd) "while (__b > __a && __p(__s[__b - 1])) __b--; " else "") +
                        "return __s.substring(__a, __b); })($receiver, $predicate)"
                }
            }

            // Kotlin's trimIndent is NOT trimStart: it strips the indent COMMON to every non-blank
            // line and drops a blank first/last line, which is what makes a raw string literal read
            // as its own content. `trimStart()` stood in for it and silently kept the inner lines'
            // indentation while flattening only the first (#234's audit).
            "trimIndent" -> {
                "((__s) => { const __l = __s.split(/\\r\\n|\\n|\\r/); let __n = -1; " +
                    "for (const __x of __l) { if (__x.trim().length === 0) continue; " +
                    "const __w = __x.search(/\\S/); if (__n < 0 || __w < __n) __n = __w; } " +
                    "if (__n < 0) __n = 0; const __o = []; " +
                    "for (let __i = 0; __i < __l.length; __i++) { " +
                    "if ((__i === 0 || __i === __l.length - 1) && __l[__i].trim().length === 0) continue; " +
                    "__o.push(__l[__i].substring(__n)); } return __o.join(\"\\n\"); })($receiver)"
            }

            // trimMargin cuts each line at its margin prefix (default "|") and — per Kotlin — leaves
            // a line WITHOUT the prefix untouched rather than dropping it.
            // replaceIndentByMargin is that with a new indent in front of each line it cut.
            "trimMargin", "replaceIndentByMargin" -> {
                val indent = if (funcName == "trimMargin") "\"\"" else paramArg("newIndent", 0) ?: "\"\""
                val prefix = paramArg("marginPrefix", if (funcName == "trimMargin") 0 else 1) ?: "\"|\""
                "((__s, __n, __p) => { const __l = __s.split(/\\r\\n|\\n|\\r/); const __o = []; " +
                    "for (let __i = 0; __i < __l.length; __i++) { const __x = __l[__i]; " +
                    "if ((__i === 0 || __i === __l.length - 1) && __x.trim().length === 0) continue; " +
                    "const __f = __x.search(/\\S/); " +
                    "__o.push(__f >= 0 && __x.startsWith(__p, __f) ? __n + __x.substring(__f + __p.length) : __x); } " +
                    "return __o.join(\"\\n\"); })($receiver, $indent, $prefix)"
            }

            // `ignoreCase = true` USED TO BE RENDERED POSITIONALLY, which is JS's search-POSITION
            // parameter on startsWith/endsWith/indexOf and nothing at all on includes: the flag was
            // both ignored AND corrupted the search. Core resolved which parameter each argument
            // fills, so each one is rendered into its own slot here and never by position.
            "startsWith", "endsWith" -> {
                // `char` is the third name, and the CHAR OVERLOAD is why: Kotlin calls that parameter
                // `char` where the String overload calls it `prefix`/`suffix`. Reading only the latter
                // two left `s.startsWith('.')` with no argument at all, and an empty-string default
                // below turned it into `s.startsWith("")` — true for every input, silently. A consumer's
                // selector parser then matched every element it was asked to filter.
                val affix =
                    call.stdlibArgument("prefix")
                        ?: call.stdlibArgument("suffix")
                        ?: call.stdlibArgument("char")
                        ?: throw KtoxUnsupportedException(
                            "ktox: `$funcName` has no resolvable prefix/suffix/char argument in " +
                                "`${call.text}` — an overload the String surface does not know. " +
                                "A defaulted affix is a plausible-looking wrong answer, so this rejects.",
                        )
                val affixJs = asExpression(affix, context)
                val fromIndex = call.stdlibArgument("startIndex")?.let { asExpression(it, context) }
                val op = if (funcName == "startsWith") "startsWith" else "endsWith"
                val flag = caseFlag(call, context)
                when {
                    // A flag held in a value is read when the call runs; each operand is still evaluated once.
                    flag is CaseFlag.Dynamic && op == "startsWith" ->
                        "((__s, __p, __f, __c) => { const __h = __c ? __s.toLowerCase() : __s; " +
                            "const __q = __c ? __p.toLowerCase() : __p; " +
                            "return __f === undefined ? __h.startsWith(__q) : __h.startsWith(__q, __f); })" +
                            "($receiver, $affixJs, ${fromIndex ?: "undefined"}, ${flag.js})"
                    flag is CaseFlag.Dynamic ->
                        "((__s, __p, __c) => __c ? __s.toLowerCase().endsWith(__p.toLowerCase()) : __s.endsWith(__p))" +
                            "($receiver, $affixJs, ${flag.js})"
                    flag == CaseFlag.Off && fromIndex == null -> "$receiver.$op($affixJs)"
                    flag == CaseFlag.Off -> "$receiver.startsWith($affixJs, $fromIndex)"
                    fromIndex == null -> "$receiver.toLowerCase().$op(${affixJs.lowered()})"
                    else -> "$receiver.toLowerCase().startsWith(${affixJs.lowered()}, $fromIndex)"
                }
            }

            "replace" -> {
                // Kotlin String.replace(old, new) replaces ALL occurrences; JS String.replace(str, str)
                // replaces only the FIRST. split/join is the all-occurrences lowering — and unlike a
                // RegExp-based global replace it needs no escaping of the search string.
                //
                // split/join answers as Kotlin does only for a NON-EMPTY old value searched case-sensitively:
                // `"abc".split("")` puts the new value between characters, where Kotlin puts it before every
                // character and once at the end. Anything else goes to the runtime's ktox_replace, which walks
                // the occurrences the way Kotlin does and reads `ignoreCase` at run time (the SEARCH is
                // case-insensitive while the KEPT text is not).
                val old = call.stdlibArgument("oldValue") ?: call.stdlibArgument("oldChar")
                val new = call.stdlibArgument("newValue") ?: call.stdlibArgument("newChar")
                val oldJs = old?.let { asExpression(it, context) } ?: "\"\""
                val newJs = new?.let { asExpression(it, context) } ?: "\"\""
                val ignoreCase =
                    call.stdlibArgument("ignoreCase")
                        ?.takeIf { it.text.trim() != "false" }
                        ?.let { asExpression(it, context) }
                if (ignoreCase == null && old?.isNonEmptyLiteral() == true) {
                    "$receiver.split($oldJs).join($newJs)"
                } else {
                    "ktox_replace($receiver, $oldJs, $newJs, ${ignoreCase ?: "false"})"
                }
            }

            // Kotlin's split takes a VARARG of delimiters and a `limit` whose contract is not JS's:
            // Kotlin keeps the unsplit REMAINDER in the last part, JS truncates it. Rendering the
            // argument list positionally read delimiter #2 as JS's limit ("a1b2c".split("1","2") →
            // ["a","b2c"]) and handed a Kotlin limit straight to the truncating one.
            //
            // JS's own split agrees with Kotlin only for ONE non-empty literal delimiter with neither a
            // limit nor ignoreCase: `"abc".split("")` has no empty ends in JS. Everything else goes to
            // the runtime's ktox_split, which walks the delimiters the way Kotlin does.
            "split" -> {
                val delimiterArgs = call.stdlibVarargArguments("delimiters")
                val delimiters = delimiterArgs.map { asExpression(it, context) }
                val limit = call.stdlibArgument("limit")?.let { asExpression(it, context) }
                val ignoreCase =
                    call.stdlibArgument("ignoreCase")
                        ?.takeIf { it.text.trim() != "false" }
                        ?.let { asExpression(it, context) }
                if (limit == null && ignoreCase == null && delimiterArgs.singleOrNull()?.isNonEmptyLiteral() == true) {
                    "$receiver.split(${delimiters.single()})"
                } else {
                    "ktox_split($receiver, [${varargElements(delimiterArgs, context)}], ${ignoreCase ?: "false"}, ${limit ?: "0"})"
                }
            }

            // Through the runtime: Kotlin's bounds are checked (StringIndexOutOfBoundsException), where JS's clamp.
            "substring" -> {
                "ktox_substring($receiver, $args)"
            }

            // ── substringBefore / substringAfter (+Last) ───────────────────────────────────────
            // The whole point of these is the MISSING-delimiter case: with no occurrence the answer
            // is `missingDelimiterValue`, which DEFAULTS TO THE WHOLE RECEIVER — not "". JS String
            // carries none of the four, so before #234 the name sailed out verbatim and was
            // `TypeError: unitId.substringBefore is not a function` the first time it ran, which in
            // panorama abandons the rest of the script.
            //
            // The IIFE names the receiver ONCE. Each lowering both probes the delimiter's index and
            // slices around it, and the receiver may be a call with side effects
            // (`next().substringBefore("_")`), so single evaluation has to be structural — the same
            // shape `removeAll` uses.
            //
            // `__d.length` serves BOTH delimiter overloads: a Kotlin Char lowers to a one-char JS
            // string, so `__i + __d.length` IS the Char rule (index + 1) without a separate branch.
            "substringBefore", "substringBeforeLast", "substringAfter", "substringAfterLast" -> {
                // Kotlin's lastIndexOf searches back from lastIndex, not from the length: an empty delimiter's last
                // occurrence is at length - 1, and an empty receiver has none.
                val probe =
                    if (funcName.endsWith("Last")) {
                        "(__s.length === 0 ? -1 : __s.lastIndexOf(__d, __s.length - 1))"
                    } else {
                        "__s.indexOf(__d)"
                    }
                val slice =
                    if (funcName.startsWith("substringBefore")) {
                        "__s.substring(0, __i)"
                    } else {
                        "__s.substring(__i + __d.length)"
                    }
                val delimiter = paramArg("delimiter", 0) ?: "\"\""
                val missing = paramArg("missingDelimiterValue", 1)
                if (missing == null) {
                    "((__s, __d) => { const __i = $probe; " +
                        "return __i === -1 ? __s : $slice; })($receiver, $delimiter)"
                } else {
                    "((__s, __d, __m) => { const __i = $probe; " +
                        "return __i === -1 ? __m : $slice; })($receiver, $delimiter, $missing)"
                }
            }

            // replaceAfter / replaceBefore (+Last): the text after (or before) the first (or last) delimiter, replaced.
            // No delimiter answers `missingDelimiterValue`, which defaults to the receiver; a supplied one is passed in,
            // so every argument is evaluated once and in order, before the call. A Kotlin Char lowers to a one-character
            // string, so `__d.length` serves the Char overload too.
            "replaceAfter", "replaceAfterLast", "replaceBefore", "replaceBeforeLast" -> {
                // Kotlin's lastIndexOf searches back from lastIndex, not from the length: an empty delimiter's last
                // occurrence is at length - 1, and an empty receiver has none.
                val probe =
                    if (funcName.endsWith("Last")) {
                        "(__s.length === 0 ? -1 : __s.lastIndexOf(__d, __s.length - 1))"
                    } else {
                        "__s.indexOf(__d)"
                    }
                val replaced =
                    if (funcName.startsWith("replaceAfter")) {
                        "__s.substring(0, __i + __d.length) + __r"
                    } else {
                        "__r + __s.substring(__i)"
                    }
                val delimiter = call.stdlibArgument("delimiter")?.let { asExpression(it, context) } ?: "\"\""
                val replacement = call.stdlibArgument("replacement")?.let { asExpression(it, context) } ?: "\"\""
                val missing = call.stdlibArgument("missingDelimiterValue")?.let { asExpression(it, context) }
                "((__s, __d, __r, __m) => { const __i = $probe; " +
                    "return __i === -1 ? ${if (missing == null) "__s" else "__m"} : $replaced; })" +
                    "($receiver, $delimiter, $replacement${if (missing == null) "" else ", $missing"})"
            }

            // regionMatches: `length` characters from thisOffset against `other` from otherOffset. A region outside its
            // string answers false, and a non-positive length inside both answers true, as Kotlin's String does.
            "regionMatches" -> {
                val thisOffset = call.stdlibArgument("thisOffset")?.let { asExpression(it, context) } ?: "0"
                val other = call.stdlibArgument("other")?.let { asExpression(it, context) } ?: "\"\""
                val otherOffset = call.stdlibArgument("otherOffset")?.let { asExpression(it, context) } ?: "0"
                val length = call.stdlibArgument("length")?.let { asExpression(it, context) } ?: "0"
                val ignoreCase = call.stdlibArgument("ignoreCase")?.let { asExpression(it, context) } ?: "false"
                "((__s, __t, __o, __u, __n, __c) => { " +
                    "if (__u < 0 || __t < 0 || __t > __s.length - __n || __u > __o.length - __n) return false; " +
                    "if (__n <= 0) return true; " +
                    "const __a = __s.substring(__t, __t + __n), __b = __o.substring(__u, __u + __n); " +
                    "return __c ? __a.toLowerCase() === __b.toLowerCase() : __a === __b; })" +
                    "($receiver, $thisOffset, $other, $otherOffset, $length, $ignoreCase)"
            }

            // findAnyOf / findLastAnyOf: the first (or last) index at which any of `strings` occurs, paired with the string
            // that occurs there, or null ([findAnyOfCall]).
            "findAnyOf", "findLastAnyOf" -> {
                val strings = call.stdlibArgument("strings")?.let { asExpression(it, context) } ?: "[]"
                val start = call.stdlibArgument("startIndex")?.let { asExpression(it, context) } ?: "undefined"
                val ignoreCase = call.stdlibArgument("ignoreCase")?.let { asExpression(it, context) } ?: "false"
                findAnyOfCall(funcName == "findLastAnyOf", receiver, strings, start, ignoreCase)
            }

            // removePrefix/removeSuffix answer the receiver UNCHANGED when the affix is absent, so
            // both the test and the slice need the receiver and the affix — named once each.
            "removePrefix" -> {
                "((__s, __p) => __s.startsWith(__p) ? __s.substring(__p.length) : __s)($receiver, $args)"
            }

            "removeSuffix" -> {
                "((__s, __x) => __s.endsWith(__x) ? __s.substring(0, __s.length - __x.length) : __s)" +
                    "($receiver, $args)"
            }

            // removeSurrounding requires BOTH ends AND a receiver long enough to hold them —
            // `"'".removeSurrounding("'")` is `"'"`, not "", because one quote cannot be both ends of
            // itself. The one-argument form binds the delimiter to a SINGLE parameter used for both
            // ends: passing the argument expression twice would evaluate it twice, which Kotlin's
            // `removeSurrounding(delimiter) = removeSurrounding(delimiter, delimiter)` does not.
            "removeSurrounding" -> {
                val prefix = paramArg("prefix", 0) ?: paramArg("delimiter", 0) ?: "\"\""
                val suffix = paramArg("suffix", 1)
                if (suffix == null) {
                    "((__s, __d) => (__s.length >= 2 * __d.length && __s.startsWith(__d) && __s.endsWith(__d)) " +
                        "? __s.substring(__d.length, __s.length - __d.length) : __s)($receiver, $prefix)"
                } else {
                    "((__s, __p, __x) => (__s.length >= __p.length + __x.length && __s.startsWith(__p) && " +
                        "__s.endsWith(__x)) ? __s.substring(__p.length, __s.length - __x.length) : __s)" +
                        "($receiver, $prefix, $suffix)"
                }
            }

            // Kotlin replaceFirst(old, new) replaces the FIRST plain-text occurrence and answers the
            // receiver when there is none. JS `replace(str, str)` is first-only too, but it treats
            // `$&`/`$1` in the REPLACEMENT as capture references — a literal "$" in the new value
            // would silently mangle the result, so this splices by index instead. The Regex overload
            // is not this lowering's business and keeps the default path.
            "replaceFirst" -> {
                if (call.isFirstArgRegex) {
                    plainDotCall()
                } else {
                    // Read by parameter, not by position: `replaceFirst(newValue = "b", oldValue = "a")` is the
                    // same call, and the Char overload names its parameters oldChar and newChar. `ignoreCase`
                    // is read at run time.
                    val old = call.stdlibArgument("oldValue") ?: call.stdlibArgument("oldChar")
                    val new = call.stdlibArgument("newValue") ?: call.stdlibArgument("newChar")
                    val oldJs = old?.let { asExpression(it, context) } ?: "\"\""
                    val newJs = new?.let { asExpression(it, context) } ?: "\"\""
                    val ignoreCase = call.stdlibArgument("ignoreCase")?.let { asExpression(it, context) } ?: "false"
                    "((__s, __o, __n, __c) => { const __i = __c ? __s.toLowerCase().indexOf(__o.toLowerCase()) : " +
                        "__s.indexOf(__o); return __i === -1 ? __s : " +
                        "__s.substring(0, __i) + __n + __s.substring(__i + __o.length); })" +
                        "($receiver, $oldJs, $newJs, $ignoreCase)"
                }
            }

            // Kotlin `lines()` splits on \r\n, \n AND \r. `split("\n")` would keep a stray \r on the
            // end of every line of CRLF text.
            "lines" -> {
                "$receiver.split(/\\r\\n|\\n|\\r/)"
            }

            // `equals`/`compareTo` are METHODS on a Kotlin String and operators on a JS one, so both
            // emitted verbatim and were `equals is not a function` at first use. `compareTo` answers
            // the difference of the first differing characters (or of the lengths), which is what a
            // comparator built on it sorts by — the SIGN alone is not the contract.
            "equals" -> {
                val other = call.stdlibArgument("other")?.let { asExpression(it, context) } ?: "null"
                // Kotlin's `String?.equals(other, ignoreCase)` answers `this === null ? other === null : …`, so a
                // null operand is an ANSWER, never a failure. Lowercasing both operands first called toLowerCase on
                // null — a TypeError, which in panorama abandons the rest of the script — for `s.equals(null,
                // ignoreCase = true)` and for a null receiver alike. `== null` catches undefined too, which is what
                // a missing map entry reads as.
                when (val flag = caseFlag(call, context)) {
                    CaseFlag.Off -> "($receiver === $other)"
                    CaseFlag.On ->
                        "((__a, __b) => __a == null ? __b == null : " +
                            "__b != null && __a.toLowerCase() === __b.toLowerCase())($receiver, $other)"
                    // A flag held in a value is read when the call runs; a null other is never equal.
                    is CaseFlag.Dynamic ->
                        "((__a, __b, __c) => __a == null ? __b == null : " +
                            "__c ? __b != null && __a.toLowerCase() === __b.toLowerCase() : __a === __b)" +
                            "($receiver, $other, ${flag.js})"
                }
            }

            "compareTo" -> {
                val other = call.stdlibArgument("other")?.let { asExpression(it, context) } ?: "\"\""
                val compare =
                    "const __m = Math.min(__a.length, __b.length); " +
                        "for (let __i = 0; __i < __m; __i++) { " +
                        "if (__a[__i] !== __b[__i]) return __a.charCodeAt(__i) - __b.charCodeAt(__i); } " +
                        "return __a.length - __b.length;"
                when (val flag = caseFlag(call, context)) {
                    CaseFlag.Off -> "((__a, __b) => { $compare })($receiver, $other)"
                    CaseFlag.On -> "((__a, __b) => { $compare })($receiver.toLowerCase(), ${other.lowered()})"
                    // A flag held in a value is read when the call runs, lowering both operands inside.
                    is CaseFlag.Dynamic ->
                        "((__x, __y, __c) => { const __a = __c ? __x.toLowerCase() : __x; " +
                            "const __b = __c ? __y.toLowerCase() : __y; $compare })($receiver, $other, ${flag.js})"
                }
            }

            // A Kotlin CharSequence IS a JS string, so subSequence is a substring — the name just does
            // not exist on String.prototype.
            "subSequence" -> {
                val start = call.stdlibArgument("startIndex")?.let { asExpression(it, context) } ?: "0"
                val end = call.stdlibArgument("endIndex")?.let { asExpression(it, context) } ?: "0"
                "$receiver.substring($start, $end)"
            }

            // replaceIndent is trimIndent with the new indent in front of every line it keeps: the indent common to
            // the lines that are not blank is cut, and a blank first or last line is dropped.
            "replaceIndent" -> {
                val indent = call.stdlibArgument("newIndent")?.let { asExpression(it, context) } ?: "\"\""
                "((__s, __p) => { const __l = __s.split(/\\r\\n|\\n|\\r/); let __n = -1; " +
                    "for (const __x of __l) { if (__x.trim().length === 0) continue; " +
                    "const __w = __x.search(/\\S/); if (__n < 0 || __w < __n) __n = __w; } " +
                    "if (__n < 0) __n = 0; const __o = []; " +
                    "for (let __i = 0; __i < __l.length; __i++) { " +
                    "if ((__i === 0 || __i === __l.length - 1) && __l[__i].trim().length === 0) continue; " +
                    "__o.push(__p + __l[__i].substring(__n)); } return __o.join(\"\\n\"); })($receiver, $indent)"
            }

            // Kotlin prepends the indent to every line that is not blank; a blank line shorter than the indent is the
            // indent, and any other blank line is left as it is.
            "prependIndent" -> {
                val indent = call.stdlibArgument("indent")?.let { asExpression(it, context) } ?: "\"    \""
                "((__s, __i) => __s.split(/\\r\\n|\\n|\\r/).map((__l) => " +
                    "__l.trim().length === 0 ? (__l.length < __i.length ? __i : __l) : __i + __l" +
                    ").join(\"\\n\"))($receiver, $indent)"
            }

            // ifBlank/ifEmpty answer the LAMBDA's value for a blank/empty receiver — and the lambda
            // takes no argument, so it cannot be rendered as a collection `ifEmpty`.
            "ifBlank", "ifEmpty" -> {
                val test = if (funcName == "ifBlank") "__s.trim().length === 0" else "__s.length === 0"
                "((__s) => $test ? (${funcExpr(null)})() : __s)($receiver)"
            }

            // A null String as the empty one.
            "orEmpty" -> {
                "((__s) => __s == null ? \"\" : __s)($receiver)"
            }

            // Kotlin's replaceFirstChar hands the lambda the first CHARACTER and answers the receiver
            // unchanged when it is empty. LIVE IN POCKET2: AbilityKVUtil emitted
            // `ktox_replaceFirstChar(name, …)` into the shipped addon tree against a helper
            // ktox-lib.lua never defined (#235).
            "replaceFirstChar" -> {
                "((__s, __t) => __s.length === 0 ? __s : __t(__s[0]) + __s.substring(1))" +
                    "($receiver, ${funcExpr("it")})"
            }

            // Kotlin's strict Boolean parser: exactly "true" or "false", nothing else, no case
            // folding — the lenient `toBoolean` is a different function and answers a different value.
            "toBooleanStrict", "toBooleanStrictOrNull" -> {
                val onBad =
                    if (funcName.endsWith("OrNull")) {
                        "null"
                    } else {
                        // Kotlin's toBooleanStrict throws IllegalArgumentException on anything else.
                        val bad =
                            ktoxExceptionValue(
                                "IllegalArgumentException",
                                "\"ktox: '\" + __v + \"' is not a Boolean\"",
                            )
                        "(() => { throw $bad; })()"
                    }
                "((__v) => __v === \"true\" ? true : (__v === \"false\" ? false : $onBad))($receiver)"
            }

            // indexOfAny/lastIndexOfAny answer the FIRST (or last) position at which ANY of the
            // needles occurs — not the first needle's position, which a fold over indexOf would give.
            // Kotlin defines them as findAnyOf's (or findLastAnyOf's) index, or -1, so they share its
            // clamping, its answers for an empty needle, and its ignoreCase.
            "indexOfAny", "lastIndexOfAny" -> {
                val needles =
                    (call.stdlibVarargArguments("chars").takeIf { it.isNotEmpty() }
                        ?: call.stdlibArgument("strings")?.let { listOf(it) }
                        ?: call.stdlibArgument("chars")?.let { listOf(it) }
                        ?: emptyList()).map { asExpression(it, context) }
                val list = if (needles.size == 1) needles.single() else "[${needles.joinToString(", ")}]"
                val start = call.stdlibArgument("startIndex")?.let { asExpression(it, context) } ?: "undefined"
                val ignoreCase = call.stdlibArgument("ignoreCase")?.let { asExpression(it, context) } ?: "false"
                "((__h) => __h === null ? -1 : __h[0])(" +
                    findAnyOfCall(funcName == "lastIndexOfAny", receiver, list, start, ignoreCase) + ")"
            }

            "concatToString" -> "$receiver.join(\"\")"

            // The two-Int splice family. Neither was in any registry, so neither reached a lowering
            // OR a reject guard: `s.replaceRange(1, 3, "X")` emitted verbatim and was
            // `replaceRange is not a function` at first use (#235). The IntRange spellings are
            // rejected in core — a range is not a value either target carries.
            "replaceRange", "removeRange" -> {
                val start = call.stdlibArgument("startIndex")?.let { asExpression(it, context) } ?: "0"
                val end = call.stdlibArgument("endIndex")?.let { asExpression(it, context) } ?: "0"
                val middle =
                    call.stdlibArgument("replacement")?.let { " + ${asExpression(it, context)}" } ?: ""
                "((__s) => __s.substring(0, $start)$middle + __s.substring($end))($receiver)"
            }

            "isBlank" -> {
                "($receiver.trim().length === 0)"
            }

            "isNotBlank" -> {
                "($receiver.trim().length > 0)"
            }

            // Kotlin's *OrNull parsers answer null unless the WHOLE string is a number. parseInt's
            // prefix leniency ("12abc" → 12) is not that contract, and `Number("")` is 0.
            //
            // Two more things Kotlin's contract says and this did not: `toIntOrNull` answers null
            // OUTSIDE 32 bits (both targets answered 2147483648 for "2147483648"), and the `radix`
            // overload parses in that base — the radix was dropped, so `"ff".toIntOrNull(16)` went to
            // `parseInt("ff", 10)` and answered NaN dressed as a number.
            "toIntOrNull", "toLongOrNull", "toByteOrNull", "toShortOrNull" -> {
                val radix = call.stdlibArgument("radix")?.let { asExpression(it, context) } ?: "10"
                val bound =
                    when (funcName) {
                        "toByteOrNull" -> "127"
                        "toShortOrNull" -> "32767"
                        // A Kotlin Long is a JS double here, whose exact-integer range is smaller than
                        // Long's; the Int bound is the honest one for `toIntOrNull` and the double's
                        // own safe bound is the honest one for `toLongOrNull`.
                        "toLongOrNull" -> "Number.MAX_SAFE_INTEGER"
                        else -> "2147483647"
                    }
                val floor = if (funcName == "toLongOrNull") "(-Number.MAX_SAFE_INTEGER - 1)" else "(-$bound - 1)"
                "${radixParser(bound, floor)}($receiver, $radix)"
            }

            // The text the JVM's parser reads (ktox_parseDouble); a Float rounded to a Float's precision.
            "toDoubleOrNull", "toFloatOrNull" -> {
                "ktox_$funcName($receiver)"
            }

            // Kotlin String.toBoolean() is `equals("true", ignoreCase = true)` — NOT JS truthiness,
            // under which every non-empty string including "false" is true.
            "toBoolean" -> {
                "($receiver.toLowerCase() === \"true\")"
            }

            "toCharArray" -> {
                "Array.from($receiver)"
            }

            "commonPrefixWith" -> {
                "((__a, __b) => { const __m = Math.min(__a.length, __b.length); let __i = 0; " +
                    "while (__i < __m && __a[__i] === __b[__i]) __i++; return __a.substring(0, __i); })" +
                    "($receiver, $args)"
            }

            "commonSuffixWith" -> {
                "((__a, __b) => { const __m = Math.min(__a.length, __b.length); let __i = 0; " +
                    "while (__i < __m && __a[__a.length - __i - 1] === __b[__b.length - __i - 1]) __i++; " +
                    "return __a.substring(__a.length - __i); })($receiver, $args)"
            }

            // Kotlin's throwing parsers are the *OrNull parse plus a NumberFormatException — the same
            // digit-and-range contract, including the `radix` overload `parseInt(v, 10)` dropped.
            //
            // STRING receivers only, on core's say-so: `toInt` is also `Number.toInt()`, whose job is
            // truncation, and handing a number to a character-by-character digit check is a TypeError.
            // The same registry serving both receiver kinds is #234's numeric half.
            "toInt", "toLong", "toByte", "toShort" -> {
                if (!receiverIsCharSequence) return numericToIntegral(call, funcName, receiver)
                val radix = call.stdlibArgument("radix")?.let { asExpression(it, context) } ?: "10"
                val bound =
                    when (funcName) {
                        "toByte" -> "127"
                        "toShort" -> "32767"
                        "toLong" -> "Number.MAX_SAFE_INTEGER"
                        else -> "2147483647"
                    }
                val floor = if (funcName == "toLong") "(-Number.MAX_SAFE_INTEGER - 1)" else "(-$bound - 1)"
                // Kotlin throws NumberFormatException here, with exactly this message.
                val badNumber =
                    ktoxExceptionValue("NumberFormatException", "\"For input string: \\\"\" + __v + \"\\\"\"")
                "((__v) => { const __p = ${radixParser(bound, floor)}(__v, $radix); " +
                    "if (__p === null) throw $badNumber; " +
                    "return __p; })($receiver)"
            }

            // A String's: the text the JVM's parser reads, else its NumberFormatException (parseFloat took "1.5abc"
            // as 1.5 and answered NaN for "z"). A number's is its value.
            "toDouble", "toFloat" -> {
                if (receiverIsCharSequence) "ktox_$funcName($receiver)" else "parseFloat($receiver)"
            }

            "toString" -> {
                // `n.toString(radix)`: the number in that base, through the runtime (a bare String(n) dropped the radix).
                if (call.valueArguments.isNotEmpty()) return "ktox_intToString($receiver, $args)"
                // The call's value is a string on its own, so a number or a Boolean is converted here: left bare,
                // `a.toString() + b.toString()` would add two Ints. A FLOATING value goes through stringPart, which
                // writes it as Kotlin writes one.
                val receiverExpr = (call.parent as? KtQualifiedExpression)?.receiverExpression
                receiverExpr?.let { stringPart(it, receiver).takeIf { converted -> converted != receiver } }
                    ?: "String($receiver)"
            }

            "toLong" -> {
                "parseInt($receiver, 10)"
            }

            // An array is a list here: contentToString / contentDeepToString are its printed form.
            "contentToString", "contentDeepToString" -> {
                "ktox_toString($receiver)"
            }

            "isNullOrEmpty" -> {
                "($receiver == null || $receiver.length === 0)"
            }

            "isNullOrBlank" -> {
                "($receiver == null || $receiver.trim().length === 0)"
            }

            // Math / number
            "absoluteValue" -> {
                "Math.abs($receiver)"
            }

            "sign" -> {
                "Math.sign($receiver)"
            }

            // The numeric coercion family reads CORE's stamp, never these names: which overload the
            // call site means and what its bounds ARE is core's decision (#238). The `argAt(1, "0")`
            // default this replaces invented a HIGH BOUND OF ZERO, so the `coerceIn(1..9)` overload —
            // whose single range argument core now unpacks into two bounds — answered NaN for every
            // input, silently.
            in KotlinMetadata.COERCE_FUNCTIONS -> {
                when (call.getUserData(KtoxLoweringPass.COERCE_LOWERING)) {
                    "min" -> "Math.min($receiver, $args)"
                    "max" -> "Math.max($receiver, $args)"
                    "clamp" -> {
                        val bounds = regularArgs.mapNotNull { it.getArgumentExpression() }
                        // Core normalizes every clamp to exactly two bounds before stamping it.
                        check(bounds.size == 2) { "clamp stamped with ${bounds.size} bounds: ${call.text}" }
                        val lo = asExpression(bounds[0], context)
                        val hi = asExpression(bounds[1], context)
                        "Math.min(Math.max($receiver, $lo), $hi)"
                    }
                    // Unstamped: core did not classify this call as the numeric family at all, so the
                    // math op is not what it means. Nothing here can render it.
                    else -> throw KtoxUnsupportedException(
                        "ktox: '$funcName' has no JS lowering for this receiver " +
                            "(${call.containingKtFile.name} line ${call.kotlinLine()}: " +
                            "`${call.text.take(80)}`) — the numeric coercion lowering applies only " +
                            "where core classified the call as the NUMERIC overload.",
                    )
                }
            }

            // println / print
            "println" -> {
                "${fileTranspiler.printlnFunctionName}($args)"
            }

            "print" -> {
                "${fileTranspiler.printFunctionName}($args)"
            }

            else -> {
                // Reaching here means NO branch above lowered this name, so it is about to be
                // emitted verbatim as a method call on the receiver's runtime representation. That
                // is only correct when that representation actually carries the method.
                //
                // A `List`/`MutableList` is a bare JS array; a `Sequence` is a KtoxSequence. The
                // check used to accept the UNION of both prototypes, so every sequence-only name
                // (`drop`, `take`, `chunked`, `distinct`, `withIndex`, …) sailed through on a list
                // receiver and emitted clean JS that throws at first use — and panorama abandons
                // the whole script on an uncaught throw, so one such call takes the panel and its
                // caller with it (#221). Mutators were not checked at all (#220/#221).
                // The available set has to follow the RECEIVER'S SHAPE, not just sequence-vs-array:
                // a Map and a Set carry neither `push` nor `slice` nor `includes`, so every
                // Set-missing name passed the build against `arrayMethods` and threw at runtime.
                // Core resolved the OVERLOAD and found no rendering for it — a Regex argument, an
                // IntRange, a Java format spec. Its message names the parameter and says why, which a
                // name-keyed guard cannot: the NAME is fine, the spelling is not (#235).
                call.stringSurfaceRejection()?.let { throw KtoxUnsupportedException(it) }
                val available =
                    when {
                        receiverIsSequence -> sequenceMethods
                        receiverIsMap -> mapMethods
                        receiverExpr?.resolvesToSetType() == true && !receiverExpr.isMapViewArrayRead() -> setMethods
                        // A Kotlin String is a bare JS string, so the only names it may be handed
                        // verbatim are `String.prototype`'s own. Nothing tested that at all: every
                        // unlowered String/Char member fell straight through to `plainDotCall()`, and
                        // the eleven rejections that did fire came from the COLLECTION guard catching
                        // a receiver core happened to type as an array (#235).
                        receiverIsCharSequence -> stringMethods
                        else -> arrayMethods
                    }
                // MAP_MEMBERS is the read-only twin of MUTABLE_COLLECTION_MEMBERS and belongs in the
                // SAME condition. Without it there was no reject-set for the Map surface at all, so
                // `m.getOrElse(…)`, `m.toMap()`, `m.mapValues { … }`, `m.filterKeys { … }` and
                // `e.component1()` sailed straight through to verbatim emission — and SEVEN of those
                // names are in MAP_FUNCTIONS, i.e. core CLAIMED them and this emitter never
                // implemented them. That is #234's asymmetry exactly, one type over.
                val kotlinCollectionMember =
                    funcName in KotlinMetadata.ITERABLE_FUNCTIONS ||
                        funcName in KotlinMetadata.MUTABLE_COLLECTION_MEMBERS ||
                        funcName in KotlinMetadata.MAP_MEMBERS ||
                        funcName in KotlinMetadata.SET_ALGEBRA_FUNCTIONS ||
                        // The String and Char registries were in NEITHER set, so an unlowered String
                        // or Char member was not even a candidate for rejection — #234's asymmetry,
                        // one type over, for the whole second half of the surface (#235).
                        //
                        // Only for a receiver CORE TYPED as a string, though: `hashCode` is in
                        // STRING_FUNCTIONS and is also an ordinary method on a program class, which
                        // this guard must not swallow.
                        (
                            receiverIsCharSequence &&
                                (
                                    funcName in KotlinMetadata.STRING_FUNCTIONS ||
                                        funcName in KotlinMetadata.CHAR_FUNCTIONS
                                )
                        )
                if (kotlinCollectionMember && funcName !in available) {
                    val shape =
                        when {
                            receiverIsSequence -> "KtoxSequence"
                            receiverIsMap -> "a JS Map"
                            available === setMethods -> "a JS Set"
                            available === stringMethods -> "a JS string"
                            else -> "a JS array"
                        }
                    throw KtoxUnsupportedException(
                        "ktox: '$funcName' has no JS lowering and $shape " +
                            "has no such method — `${call.text.take(120)}` at ${call.containingKtFile.name} line " +
                            "${call.kotlinLine()}. Emitting it would parse fine and be a TypeError the first time it " +
                            "runs, which in panorama skips the rest of the script. Add a lowering to " +
                            "JsExpressionTranspiler, or rewrite the call (a list is read by index and a NEW list assigned).",
                    )
                }
                plainDotCall()
            }
        }
    }

    /**
     * Fails the build on a `componentN()` whose receiver core could type as NEITHER a positional
     * tuple/entry NOR a class the program declares.
     *
     * The two typed answers are both renderable — an index read, or a method call on the object that
     * carries the method. An UNTYPED receiver is neither, and emitting the member call anyway is the
     * #234 shape: valid JS, `componentN is not a function` the first time it runs, and in panorama an
     * uncaught throw abandons the rest of the script. The lua guard rejected this too, but only at the
     * arities [KotlinMetadata.MAP_MEMBERS] happens to name.
     */
    private fun rejectUntypedComponentN(
        call: KtCallExpression,
        funcName: String,
    ): Nothing =
        throw KtoxUnsupportedException(
            "ktox: '$funcName' on a receiver ktox cannot type — `${call.text.take(120)}` at " +
                "${call.containingKtFile.name} line ${call.kotlinLine()}. A tuple/entry reads by index " +
                "and a declared class carries the method; an unknown receiver is neither, and emitting " +
                "the call would parse fine and be a TypeError the first time it runs. Give the receiver " +
                "an explicit type, or destructure the value instead.",
        )

    /**
     * Emits a resolved enum-entry constant. Embedded JS engines expose native enums as
     * engine-provided objects keyed by the enum type's `@NativeName`, so the constant is
     * class-qualified — `UIElement.TOP(.value)` → `UIElement_t.UI_TOP`
     * (unlike Lua, where the same constant is a bare global). Core has already resolved both names.
     */
    /** Kotlin's numeric comparison, through the runtime's own helper. */
    /** A numeric type's constant, written as JS holds numbers: doubles, whose NaN and infinities have their own names. */
    override fun numericTypeConstant(
        constant: com.isycat.ktox.core.NumericTypeConstant,
        element: org.jetbrains.kotlin.psi.KtExpression,
    ): String =
        when (constant.value) {
            com.isycat.ktox.core.KotlinMetadata.NAN_SENTINEL -> "NaN"
            com.isycat.ktox.core.KotlinMetadata.INF_SENTINEL -> "Infinity"
            com.isycat.ktox.core.KotlinMetadata.NEGINF_SENTINEL -> "-Infinity"
            else -> super.numericTypeConstant(constant, element)
        }

    override fun transpileEnumEntryReference(
        enumClassNativeName: String?,
        entryNativeName: String,
    ): String =
        if (enumClassNativeName != null) "$enumClassNativeName.$entryNativeName" else entryNativeName

    /** Whether [receiverExpr] is a class literal or a `KClass`-typed value — the receivers `.simpleName` names a class on. */
    private fun isKClassValue(receiverExpr: KtExpression?): Boolean {
        if (receiverExpr is KtClassLiteralExpression) return true
        val typeText =
            (receiverExpr as? KtNameReferenceExpression)?.let { it.resolveLocalVariableType(it.getReferencedName()) }
                ?: receiverExpr?.let { KtoxAnalysis.typeFqnOf(it) }
        return typeText?.substringBefore("<")?.trimEnd('?')?.substringAfterLast('.')?.trim() == "KClass"
    }

    private fun transpileDotProperty(
        receiver: String,
        propName: String,
        receiverExpr: KtExpression? = null,
        stdlibEligible: Boolean = true,
    ): String {
        // Enum-typed receiver: the entry's runtime value is its wire STRING, so `.ordinal`, `.name`
        // and every ctor-property read route through the enum's value-keyed sidecars — a raw member
        // access on a primitive is silently undefined (#225; ported from the lua emitter's #131).
        // Before the stdlib gate on purpose: `it.wire` inside a fromWire lambda is not a stdlib
        // read, and it was exactly the site that died.
        // A property the enum stores for its entries (core's ENUM_PROPERTY_READ, stamped on the read): its table's slot.
        (receiverExpr?.parent as? KtQualifiedExpression)
            ?.takeIf { it.receiverExpression === receiverExpr }
            ?.getUserData(KtoxLoweringPass.ENUM_PROPERTY_READ)
            ?.let { enumName -> return "$enumName.__ktox_prop_$propName[$receiver]" }
        resolvedEnumClassOf(receiverExpr)?.let { enumName ->
            when {
                propName == "ordinal" -> return "$enumName.__ktox_ordinal[$receiver]"
                propName == "name" -> return "$enumName.__ktox_name[$receiver]"
                enumDeclaresCtorProperty(enumName, propName) ->
                    return "$enumName.__ktox_prop_$propName[$receiver]"
            }
        }
        // An extension property on a Kotlin builtin receiver reads through its free getter
        // (`String_N_ext_shout(s)`), the way a builtin-receiver extension FUNCTION calls do —
        // the bare field read was `undefined` on every string. The receiver's type is the
        // frontend's where it answers, the spelling's otherwise.
        fileTranspiler.primitiveExtensionProperties[propName]?.let { getter ->
            val base =
                receiverExpr?.let { KtoxAnalysis.typeFqnOf(it) }?.trimEnd('?')?.substringAfterLast('.')
                    ?: receiverExpr?.let { inferredReceiverBaseType(it) }
            if (base != null && base in com.isycat.ktox.core.KotlinMetadata.KOTLIN_BUILTIN_TYPES) {
                return "$getter($receiver)"
            }
        }
        // `KClass.simpleName`: a JS class IS its constructor, so the name is `.name` — and
        // `this::class` is `this.constructor`. Unhandled, `this::class.simpleName` emitted
        // `this.simpleName`, a read of nothing (undefined; a throw under `!!`).
        if (propName == "simpleName" && isKClassValue(receiverExpr)) {
            val literal = receiverExpr as? KtClassLiteralExpression
            return if (literal?.receiverExpression is KtThisExpression) "this.constructor.name" else "$receiver.name"
        }
        // NOTE: enum constants, value-class identity, @NativeName accessors/renames and custom getter
        // bodies never reach this fallback — CORE resolves them (transpileResolvedMemberRead) and pushes
        // the result through the emit hooks. Only JS-specific stdlib lowerings + the plain default remain,
        // gated on core's STDLIB_ELIGIBLE classification.
        if (!stdlibEligible) return "$receiver.$propName"
        // A range's `first` / `last` / `step` (core's RANGE_BOUND_READ): the bounds the runtime marked the range's
        // array with. `step` read a property the array has not got (undefined), and `last` read the array's tail,
        // which an empty range has not got either where Kotlin still answers `(1..0).last`.
        (receiverExpr?.parent as? KtQualifiedExpression)
            ?.takeIf { it.receiverExpression === receiverExpr && it.getUserData(KtoxLoweringPass.RANGE_BOUND_READ) == true }
            ?.let { return "${RANGE_BOUND_HELPERS.getValue(propName)}($receiver)" }
        // A double's ulp (core's MATH_EXTENSION on the read): the runtime's; JS's Math has none.
        (receiverExpr?.parent as? KtQualifiedExpression)
            ?.takeIf { it.receiverExpression === receiverExpr && it.getUserData(KtoxLoweringPass.MATH_EXTENSION) == "ulp" }
            ?.let { return "ktox_ulp($receiver)" }
        return when (propName) {
            // JS Maps/Sets expose `.size`; arrays and strings expose `.length`.
            "size" -> if (receiverIsMapOrSet(receiverExpr)) "$receiver.size" else "$receiver.length"
            "length" -> "$receiver.length"
            // A runtime range (it prints `0..2`).
            "indices" -> "ktox_indices($receiver)"
            // Parenthesized: `out + "|" + xs.lastIndex` rendered `out + "|" + xs.length - 1`, a subtraction from a
            // string - NaN, silently.
            "lastIndex" -> "($receiver.length - 1)"
            // A range is modelled as its materialized array, so its `last` is that array's tail — read
            // through an IIFE because the receiver is usually a whole `indices` expression and must be
            // evaluated once. `s.indices.last` answered `undefined`, which then flowed into arithmetic
            // as NaN (#235).
            "last" -> "((__a) => __a[__a.length - 1])($receiver)"
            "first" -> "$receiver[0]"
            "second" -> "$receiver[1]"
            "third" -> "$receiver[2]"
            // kotlin.math numeric extension properties.
            "sign" -> "Math.sign($receiver)"
            "absoluteValue" -> "Math.abs($receiver)"
            // Map view properties: a RAW `.keys`/`.values`/`.entries` read on a JS Map is the
            // built-in METHOD reference (pocket2 KTOX-ISSUES #44c/#47) — call it and materialize.
            "keys" -> "new Set($receiver.keys())"
            "values" -> "Array.from($receiver.values())"
            "entries" ->
                "new Set(Array.from($receiver.entries(), function (e) { e.key = e[0]; e.value = e[1]; return e; }))"
            else -> "$receiver.$propName"
        }
    }

    /**
     * The SOURCE enum class name of [receiverExpr]'s inferred type, or null when the receiver is
     * not enum-typed. Mirrors the lua emitter's resolver — the K1 oracle answers for call results
     * (`Prestige.of(tier)`), lambda parameters (`it` in a fromWire find) and locals alike.
     */
    /**
     * The enum a receiver's value belongs to, by simple name.
     *
     * Core's answer first ([KtoxLoweringPass.ENUM_IDENTITY_READ], stamped on the READ that this receiver belongs to):
     * it holds for an enum that arrives in a JAR as readily as for one in this source set, and the same Kotlin must
     * emit the same thing either way - a consumer's shared module is source in its own build and a jar in every
     * other. The source walk below stays for the reads core does not stamp.
     */
    private fun resolvedEnumClassOf(receiverExpr: KtExpression?): String? {
        (receiverExpr?.parent as? KtQualifiedExpression)
            ?.let { it.getUserData(KtoxLoweringPass.ENUM_IDENTITY_READ) ?: it.getUserData(KtoxLoweringPass.ENUM_PROPERTY_READ) }
            ?.let { return it }
        return resolvedEnumClassOfSource(receiverExpr)
    }

    private fun resolvedEnumClassOfSource(receiverExpr: KtExpression?): String? {
        if (receiverExpr == null) return null
        val base =
            com.isycat.ktox.core.KtoxAnalysis
                .typeFqnOf(receiverExpr)
                ?.removeSuffix("?")
                ?.substringAfterLast('.') ?: return null
        val cls = resolveSourceSymbol(base) as? org.jetbrains.kotlin.psi.KtClass ?: return null
        return if (cls.isEnum()) cls.name else null
    }

    /** True when source enum [enumName] declares `val [propName]` in its primary constructor. */
    private fun enumDeclaresCtorProperty(
        enumName: String,
        propName: String,
    ): Boolean {
        val cls = resolveSourceSymbol(enumName) as? org.jetbrains.kotlin.psi.KtClass ?: return false
        return cls.isEnum() &&
            cls.primaryConstructor?.valueParameters?.any { it.hasValOrVar() && it.name == propName } == true
    }

    /** Whether [receiverExpr]'s type positively resolves to a Kotlin Map or Set (JS `.size` containers). */
    private fun receiverIsMapOrSet(receiverExpr: KtExpression?): Boolean {
        if (receiverExpr.isMapViewArrayRead()) return false
        if (receiverExpr?.resolvesToSetType() == true) return true
        val typeName =
            when (receiverExpr) {
                null -> return false
                is KtNameReferenceExpression ->
                    // Locals first (cheap), then the K1 oracle: an IMPORTED top-level val or a
                    // MEMBER property receiver resolved to nothing here, so `ModelScales[id]`
                    // emitted RAW brackets on a JS Map — silently undefined at every read
                    // (#137: card portraits shrank on SetScale("NaN"), unstyled classes).
                    receiverExpr.resolveLocalVariableType(receiverExpr.getReferencedName())
                        ?: com.isycat.ktox.core.KtoxAnalysis.typeFqnOf(receiverExpr)
                else ->
                    getReceiverFqn(receiverExpr)
                        ?: com.isycat.ktox.core.KtoxAnalysis.typeFqnOf(receiverExpr)
            } ?: return false
        val simple =
            typeName
                .substringAfterLast('.')
                .substringBefore('<')
                .trimEnd('?')
                .trim()
        return simple in KotlinMetadata.MAP_TYPE_NAMES || simple in KotlinMetadata.MAP_CONSTRUCTORS
    }

    /** A reified type argument's runtime descriptor (core's REIFIED_ARGUMENTS), as JS passes it. */
    private fun jsReifiedDescriptor(descriptor: com.isycat.ktox.core.ReifiedDescriptor): String =
        when (descriptor.kind) {
            "class", "param" -> descriptor.name ?: "undefined"
            "interface" -> "\"#${descriptor.name}\""
            else -> "\"${descriptor.kind}\""
        }

    override fun transpileFunctionCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val calleeRef = e.calleeExpression as? KtNameReferenceExpression
        val calleeName = calleeRef?.getReferencedName()
        val callee = calleeName ?: asExpression(e.calleeExpression ?: return "", context)
        val args = buildCallArgList(e, context)
        // Kotlin's Regex(pattern[, option]) (core's REGEX_VALUE): the runtime's ktox_Regex over RegExp.
        e.getUserData(KtoxLoweringPass.REGEX_VALUE)?.let { flags ->
            val pattern = e.valueArguments.firstOrNull()?.getArgumentExpression()?.let { asExpression(it, context) } ?: "\"\""
            return "new ktox_Regex($pattern${jsRegexFlags(flags)})"
        }

        // An IMPLICIT `operator fun invoke`, classified by core: `d(3)` where `d` is an object is
        // "d is not a function" in JS. lua answers the same shape with a `__call` metamethod and
        // needs no rewrite, which is why this only ever bit here.
        if (e.getUserData(KtoxLoweringPass.OPERATOR_INVOKE_CALL) == true) {
            return if (args.isEmpty()) "$callee.invoke()" else "$callee.invoke($args)"
        }

        // A dotted @NativeName target (`A.b`) cannot live in the tree as a name reference — core
        // stamps it and the emitter renders the qualified call directly (KTOX-ISSUES #35).
        e.getUserData(KtoxLoweringPass.DOTTED_NATIVE_CALLEE)?.let { dotted ->
            return if (args.isEmpty()) "$dotted()" else "$dotted($args)"
        }

        // Bare `run { … }` as an EXPRESSION → arrow IIFE yielding the body's value. The old
        // emission called a nonexistent `run` global (KTOX-ISSUES #50); the statement form is
        // handled as a plain block in transpile().
        if (e.isScopeFunctionCall("run") && e.valueArguments.size == e.lambdaArguments.size) {
            val lambda = e.lambdaArguments.firstOrNull()?.getLambdaExpression()
            if (lambda != null) {
                return "(${transpileLambda(lambda, context)})()"
            }
        }

        // Map Kotlin collection/sequence constructors to native JS equivalents using
        // the canonical KotlinMetadata sets to avoid scattered magic strings. Gated on core's
        // STDLIB_ELIGIBLE classification — a user function merely sharing the name is not this.
        if (calleeName != null && e.isStdlibEligibleCall()) {
            when {
                // EVERY Set factory → a JS Set, gated on the REGISTRY (checked before
                // LIST_CONSTRUCTORS, which also contains them).
                //
                // The branch used to be two hardcoded names, so `hashSetOf`/`linkedSetOf`/`emptySet`
                // fell through and emitted ARRAYS — while core's `resolvesToSetType()` recognised all
                // of them, so member dispatch believed the value was a real Set: `linkedSetOf(1,1,2)`
                // built `[1, 1, 2]` (dedupe silently gone) and `.size` on it read undefined;
                // `emptySet().contains(1)` was `[].has is not a function`. One representation per
                // Kotlin type, and one registry both the emitters and the oracle read.
                calleeName in KotlinMetadata.SET_CONSTRUCTORS -> {
                    // A sorted set keeps its elements in the order its comparer gives them, whatever order they
                    // were written in and whatever is added later - an empty one too. Sorting the elements once
                    // into a Set had `sortedSetOf(3, 1).apply { add(2) }` answer [1, 3, 2].
                    if (calleeName in KotlinMetadata.SORTED_SET_CONSTRUCTORS) {
                        return sortedFactoryCall("ktox_SortedSet", e, context)
                    }
                    if (args.isEmpty()) return "new Set()"
                    // The dedupe happens BEFORE construction: a JS Set cannot be made to collapse
                    // two structurally-equal members afterwards, so `setOf(P(1), P(1)).size`
                    // answered 2. The container stays a real Set — size, iteration and spread are
                    // untouched.
                    elementComparer(e)?.let { eq ->
                        return "new Set(ktox_dedupeBy([$args], $eq.__ktox_eq))"
                    }
                    return "new Set([$args])"
                }

                // listOf/arrayOf/emptyList/emptySet/emptyArray → native JS array literal
                calleeName in KotlinMetadata.LIST_CONSTRUCTORS -> {
                    val isEmpty = calleeName.startsWith("empty")
                    if (isEmpty) return "[]"
                    // A `*spread` argument is a KOTLIN syntactic fact the argument TEXT cannot
                    // recover: `listOf(*arr)` rendered `[arr]` — a ONE-element list holding the
                    // array, silently, with every index read wrong from there.
                    return "[${
                        e.valueArguments.joinToString(", ") { arg ->
                            val rendered = arg.getArgumentExpression()?.let { asExpression(it, context) } ?: "undefined"
                            if (arg.getSpreadElement() != null) "...$rendered" else rendered
                        }
                    }]"
                }

                // `arrayOfNulls<T>(n)` is LENGTH-driven, which the element-list rendering above cannot
                // express — it emitted the bare name, a ReferenceError.
                calleeName == KotlinMetadata.ARRAY_OF_NULLS -> {
                    val negative = KotlinMetadata.NEGATIVE_SIZE_EXCEPTIONS.getValue(calleeName)
                    return "ktox_sizedList($args, null, null, \"$negative\")"
                }

                // The comparator FACTORIES. `xs.sortedWith(compareBy { it.n })` emitted `compareBy(fn)`
                // — a ReferenceError, while `sortedWith` itself was lowered and correct, so the sort
                // was unreachable by its only idiomatic argument. Each selector expression appears
                // exactly once; the produced value carries `thenBy` and friends ([jsComparator]).
                calleeName in KotlinMetadata.COMPARATOR_FACTORIES ->
                    return comparatorFactoryCall(e, calleeName, context)

                // Kotlin's SIZED collection FACTORIES reach the emitter as ordinary bare CALLS (they
                // are functions, whatever they look like), so `Array(3) { it }` emitted
                // `Array(3, fn)` — the JS `Array(len, ...)` builtin, which for two arguments builds
                // the TWO-element array [3, fn]: no throw, wrong length AND wrong contents. `List(3)
                // { … }` and `IntArray(3)` were ReferenceErrors. Also handled in
                // [transpileConstructorCall], for the shapes core classifies as construction.
                KotlinMetadata.SIZED_COLLECTION_FACTORIES.containsKey(calleeName) ->
                    sizedFactoryCall(e, calleeName, context)?.let { return it }

                // mapOf/mutableMapOf/emptyMap → JS Map
                calleeName in KotlinMetadata.MAP_CONSTRUCTORS -> {
                    // A sorted map keeps its keys in the order its comparer gives them, on every later put too.
                    if (calleeName in KotlinMetadata.SORTED_MAP_CONSTRUCTORS) {
                        return sortedFactoryCall("ktox_SortedMap", e, context)
                    }
                    // Each `k to v` pair argument renders as a [k, v] entry array — the infix
                    // `to` otherwise survives VERBATIM into the JS (a SyntaxError; pocket2
                    // KTOX-ISSUES #25).
                    val entries =
                        e.valueArguments.joinToString(", ") { arg ->
                            val argExpr = arg.getArgumentExpression()
                            if (argExpr is KtBinaryExpression && argExpr.operationReference.text == "to") {
                                "[${asExpression(argExpr.left, context)}, ${asExpression(argExpr.right, context)}]"
                            } else {
                                val rendered = argExpr?.let { asExpression(it, context) } ?: "undefined"
                                // `mapOf(*pairs)` — the list-spread bug's map face: the array
                                // spliced in as ONE [k, v] entry, keyed by the array itself. Each
                                // spread operand is already an array of entry arrays (a Pair
                                // renders as [k, v]), so JS's own spread splices it.
                                if (arg.getSpreadElement() != null) "...$rendered" else rendered
                            }
                        }
                    if (entries.isEmpty()) return "new Map()"
                    // Kotlin's mapOf keeps ONE entry per equal key, last value winning; `new Map`
                    // keys on SameValueZero and would keep both.
                    keyComparer(e)?.let { eq ->
                        return "new Map(ktox_entriesDedupeBy([$entries], $eq.__ktox_eq))"
                    }
                    return "new Map([$entries])"
                }

                // sequenceOf → KtoxSequence.of([])
                calleeName == "sequenceOf" -> return "KtoxSequence.of([$args])"
                calleeName == "emptySequence" -> return "KtoxSequence.of([])"
                calleeName == "generateSequence" -> return "ktox_generateSequence($args)"

                // listOfNotNull → compact filter expression
                calleeName in KotlinMetadata.NOT_NULL_LIST_CONSTRUCTORS ->
                    return if (args.isEmpty()) "[]" else "[$args].filter((it) => it != null)"

                // setOfNotNull: the nulls filtered out, then the Set built as setOf builds it, deduped through
                // the element comparer first when the element compares structurally.
                calleeName in KotlinMetadata.NOT_NULL_SET_CONSTRUCTORS -> {
                    if (args.isEmpty()) return "new Set()"
                    val present = "[$args].filter((it) => it != null)"
                    elementComparer(e)?.let { eq -> return "new Set(ktox_dedupeBy($present, $eq.__ktox_eq))" }
                    return "new Set($present)"
                }

                // println / print — map to the target-specific output function
                calleeName == "println" -> return emitPrintCall(fileTranspiler.printlnFunctionName, args)
                calleeName == "print" -> return emitPrintCall(fileTranspiler.printFunctionName, args)

                // `with(receiver) { … }` had NO branch, so it fell through to bare-call emission —
                // and `with` is a RESERVED JS STATEMENT keyword: `SyntaxError: Unexpected token
                // 'with'` fails the whole emitted file to parse, taking every other function in it
                // down. Mirrors the lua emission: bind the receiver ONCE as the lambda's parameter
                // (`this` inside the body already rewrites to `self` — see transpileThis).
                calleeName == "with" && e.isScopeFunctionCall("with") ->
                    withReceiverCall(e, context)?.let { return it }

                // The precondition family. None of these existed as JS globals, so a bare
                // `require(x > 0)` was a `ReferenceError` wearing the same message as a working
                // throw — or, in a CommonJS context, a module load of `true`/`false` that threw
                // MODULE_NOT_FOUND whether the precondition passed or FAILED.
                calleeName in PRECONDITION_FUNCTIONS -> return preconditionCall(e, calleeName, context)
            }
        }

        // The FINAL callee name for simple (unqualified) calls, already resolved by CORE
        // (overload-aware) and passed in — never resolved here. Null strictly means the callee is not a
        // simple name (callee is then the transpiled expression).
        val resolvedCallee = callee

        // Detect `localVar(args)` — the `invoke()` operator called on a local variable
        // that is not a named function.  Resolve the variable's declared Kotlin type via
        // PSI-based type inference (same approach as ktox-lua) to find the scoped
        // extension-function name, e.g.:
        //   mainPanel(".AddonNameLabel")  →  Panel_N_ext_invoke(mainPanel, ".AddonNameLabel")
        //
        // resolveLocalVariableType handles:
        //   - explicit type annotations: `val p: Panel = ...`
        //   - constructor calls: `val p = Panel()`
        //   - typed parameters: `fun f(p: Panel) { p("selector") }`
        //   - Elvis + constructor: `val p = Panel() ?: throw ...`
        //   - dot-method return types (via classpath reflection)
        //   - array-access return types via imported extension `get` (via classpath scan)
        if (calleeName != null && e.isLocalInvokeCall()) {
            val receiverTypeName = calleeRef.resolveLocalVariableType(calleeName)
            // A Kotlin function type (`() -> Unit`, `(T) -> R`, `FunctionN<…>`) is invoked directly —
            // `onClick()` → `onClick()` — NOT through an `operator fun invoke` extension. Only a
            // non-function receiver with a POSITIVELY RESOLVED type uses the scoped-extension form
            // (e.g. `Panel_N_ext_invoke(panel, selector)`). An UNRESOLVED type (a lambda-literal
            // local like `val f = { p: Panel -> … }` has no class name) also invokes directly:
            // the old bare-`invoke(f, …)` fallback was a guaranteed ReferenceError (#81).
            if (receiverTypeName == null || isFunctionTypeName(receiverTypeName)) {
                return if (args.isEmpty()) "$callee()" else "$callee($args)"
            }
            val invokeJsName = JsFileTranspiler.scopedExtensionFunctionName(receiverTypeName, "invoke")
            return if (args.isEmpty()) "$invokeJsName($callee)" else "$invokeJsName($callee, $args)"
        }

        // The frontend bound the call to a top-level or local function: a plain call, whatever
        // member of the enclosing declaration shares its name.
        if (calleeName != null && bareCallIsFree(e)) {
            return if (args.isEmpty()) "$resolvedCallee()" else "$resolvedCallee($args)"
        }

        // The member the FRONTEND bound a bare call to, reached through this declaration's own
        // `this` — a class's, an object's, an anonymous object's: its emitted name is the
        // descriptor's — never a same-named sibling's `@NativeName` a by-name walk lists first —
        // and a SOURCE supertype's member is qualified like a classpath one, which the
        // body-and-classpath check below does not see (a bare ReferenceError). That check answers
        // only for a call the frontend did not bind.
        if (calleeName != null) {
            implicitThisMemberName(e)?.let { member ->
                val receiver =
                    ownerObjectName().takeUnless { context.objectMembersEmitClassStyle } ?: "this"
                return if (args.isEmpty()) "$receiver.$member()" else "$receiver.$member($args)"
            }
        }

        // Bare call to a function member of the enclosing class/object → qualify with the implicit
        // receiver so it resolves at runtime. Inside `object GameHud`, `onState()` must lower to
        // `GameHud.onState()` (singleton global), and inside a class to `this.onState()` — never a
        // bare free call, which would be undefined. A name shadowed by a closer local is left alone.
        if (calleeName != null &&
            ownerDeclaresMemberFunction(e.sourceCalleeName() ?: calleeName) &&
            !calleeRef.isLocalVariableName(calleeName)
        ) {
            // An object VIEW emits class-style and grafts onto a panel: the implicit
            // receiver is the INSTANCE, never the object const (which is a lazy proxy
            // without the panel's inherited methods — #136).
            val receiver =
                ownerObjectName().takeUnless { context.objectMembersEmitClassStyle } ?: "this"
            return if (args.isEmpty()) "$receiver.$resolvedCallee()" else "$receiver.$resolvedCallee($args)"
        }

        // Kotlin `repeat(n) { … }` — no such JS global exists, so the generic bare-call emission
        // was a runtime ReferenceError; an inline IIFE loop keeps it self-contained (the arg list
        // already renders `n, (it) => { … }` correctly - only the callee was wrong).
        // `runCatching { ... }` rides the same gate: the runtime's Result over the block (ktox_Result, ktox_lib.js).
        if ((calleeName == "repeat" || calleeName == "runCatching") && e.isStdlibEligibleCall() && e.lambdaArguments.isNotEmpty()) {
            return if (calleeName == "repeat") "((__n, __fn) => { for (let __i = 0; __i < __n; __i++) __fn(__i); })($args)" else "ktox_runCatching($args)"
        }
        // Scalar minOf/maxOf(a, b, …) → Math.min/Math.max (both variadic). Auto-imported (no import to
        // key off), so mapped unconditionally for the top-level no-lambda form; the collection form
        // (`receiver.minOf { … }`) is a dot-qualified call handled elsewhere.
        // maxOf / minOf over Comparables that are not numbers (core's COMPARABLE_MINMAX): by the three-way compare.
        // Or by the comparer the call was given (core's COMPARATOR_ARGUMENT), over the other arguments.
        e.getUserData(KtoxLoweringPass.COMPARABLE_MINMAX)?.let { name ->
            val keep = if (name == "maxOf") ">" else "<"
            val values = e.valueArguments.mapNotNull { it.getArgumentExpression() }
            val comparator = values.firstOrNull { it.getUserData(KtoxLoweringPass.COMPARATOR_ARGUMENT) == true }
            val compare = comparator?.let { asExpression(it, context) } ?: JS_THREE_WAY
            val over = if (comparator == null) args else values.filter { it !== comparator }.joinToString(", ") { asExpression(it, context) }
            return "((__t) => (...__v) => __v.reduce((__x, __y) => (__t(__y, __x) $keep 0 ? __y : __x)))($compare)($over)"
        }
        if (calleeName != null &&
            calleeName in KotlinMetadata.SCALAR_MINMAX_FUNCTIONS &&
            e.isStdlibEligibleCall() &&
            e.lambdaArguments.isEmpty()
        ) {
            return "Math.${KotlinMetadata.SCALAR_MINMAX_FUNCTIONS[calleeName]}($args)"
        }

        // Top-level kotlin.math.* calls (e.g. `ceil(x)`, `sqrt(x)`, `max(a, b)`) map to the JS `Math`
        // object — parity with ktox-lua's `ktox_math.*`. Most names match 1:1; a few are renamed.
        if (calleeName != null &&
            calleeName in KotlinMetadata.KOTLIN_MATH_FUNCTIONS &&
            e.isStdlibEligibleCall()
        ) {
            val jsName =
                when (calleeName) {
                    "ln" -> "log"
                    "ln1p" -> "log1p"
                    "truncate" -> "trunc"
                    else -> calleeName
                }
            // Kotlin's `round` is half to EVEN (2.5 is 2.0, 3.5 is 4.0); Math.round is half up. `roundToInt` is
            // half up in Kotlin too, so only this one differs.
            if (calleeName == "round") return "ktox_round($args)"
            // `log(x, base)`: Math.log takes no base, and dropped it.
            if (calleeName == "log" && e.valueArguments.size == 2) return "ktox_log($args)"
            return "Math.$jsName($args)"
        }

        // Kotlin `error(msg)` / `TODO()` THROW. JS has no global of the name, so the verbatim emission was a
        // ReferenceError — which does stop the program, but with a message blaming the wrong thing and a habit of
        // being caught by wrappers that expected an Error (#225). Core lowers a bound call to the throw it is
        // (KtoxLoweringPass.lowerThrowingStandardCalls); these two answer only a call the frontend did not bind, with
        // the same exception Kotlin throws. Arrow-IIFE: expression position, no runtime lib.
        if (calleeName == "error" && e.isStdlibEligibleCall()) {
            return "((__m) => { throw ${ktoxExceptionValue("IllegalStateException", "__m")}; })($args)"
        }
        if (calleeName == "TODO" && e.isStdlibEligibleCall()) {
            return if (args.isEmpty()) {
                "(() => { throw ${ktoxExceptionValue("NotImplementedError", "\"An operation is not implemented.\"")}; })()"
            } else {
                "((__m) => { throw ${ktoxExceptionValue("NotImplementedError", "\"An operation is not implemented: \" + __m")}; })($args)"
            }
        }

        rejectUnloweredStandardLibraryCall(e, calleeName ?: resolvedCallee)
        return if (args.isEmpty()) "$resolvedCallee()" else "$resolvedCallee($args)"
    }

    /**
     * Refuses a call the frontend bound to a Kotlin standard library function that core classified for no lowering
     * ([isUnloweredStandardLibraryCall]), at the point it would be written out verbatim: a method or a global no JS
     * runtime defines, which parses fine and throws the first time it runs, and in panorama skips the rest of the
     * script (#234).
     */
    private fun rejectUnloweredStandardLibraryCall(
        call: KtCallExpression,
        name: String,
    ) {
        if (!call.isUnloweredStandardLibraryCall()) return
        throw KtoxUnsupportedException(
            "ktox: '$name' is a Kotlin standard library function with no JS lowering — `${call.text.take(120)}` at " +
                "${call.containingKtFile.name} line ${call.kotlinLine()}. Emitting it would parse fine and throw the first " +
                "time it runs. Add a lowering to JsExpressionTranspiler, or write the call another way.",
        )
    }

    // An inherited member property (e.g. a view class's `visible`) is qualified with the implicit
    // receiver — `ObjectName.x` for a singleton, else `this.x`. Mirrors the method-qualification path.
    override fun transpileImplicitReceiverMemberProperty(
        nativeName: String,
        context: TranspilerContext,
    ): String {
        // Same instance-receiver rule as the call path (#136).
        val receiver =
            ownerObjectName().takeUnless { context.objectMembersEmitClassStyle } ?: "this"
        return "$receiver.$nativeName"
    }

    override fun transpileConstructorCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        // A TreeMap / TreeSet (core's SORTED_CONSTRUCTION): the runtime's sorted map or set, ordered by what core said.
        e.getUserData(KtoxLoweringPass.SORTED_CONSTRUCTION)?.let { built ->
            val argument = e.valueArguments.singleOrNull()?.getArgumentExpression()?.let { asExpression(it, context) }
            val type = if (built.kind == com.isycat.ktox.core.SortedConstruction.Kind.MAP) "ktox_SortedMap" else "ktox_SortedSet"
            return when (built.argument) {
                com.isycat.ktox.core.SortedConstruction.Argument.NONE -> "new $type(undefined)"
                com.isycat.ktox.core.SortedConstruction.Argument.COMPARATOR -> "new $type($argument)"
                com.isycat.ktox.core.SortedConstruction.Argument.COPY -> "new $type(undefined, $argument)"
                com.isycat.ktox.core.SortedConstruction.Argument.SORTED_COPY -> "ktox_sortedCopy($type, $argument)"
            }
        }
        // Kotlin's Regex(pattern[, option]) (core's REGEX_VALUE): the runtime's ktox_Regex over RegExp.
        e.getUserData(KtoxLoweringPass.REGEX_VALUE)?.let { flags ->
            val pattern = e.valueArguments.firstOrNull()?.getArgumentExpression()?.let { asExpression(it, context) } ?: "\"\""
            return "new ktox_Regex($pattern${jsRegexFlags(flags)})"
        }
        // A classpath data class with NO transpiled JS artifact (types-jar value shape) never
        // exists in the emitted program (`new X` would throw a ReferenceError) — core classified
        // the construction with per-argument keys, so it renders as an object literal. A class the
        // symbol index KNOWS (e.g. a sibling module's jar bundling its transpiled output)
        // constructs normally below.
        e.getUserData(KtoxLoweringPass.EXTERNAL_DATA_LITERAL)?.let { info ->
            if (!fileTranspiler.hasTranspiledSymbol(info.fqn)) {
                val values =
                    e.valueArguments.mapNotNull { arg ->
                        arg.getArgumentExpression()?.let { asExpression(it, context) }
                    }
                return info.keys
                    .zip(values)
                    .joinToString(", ", "{ ", " }") { (key, value) -> "$key: $value" }
            }
        }
        val rawCallee =
            (e.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
                ?: asExpression(e.calleeExpression ?: return "", context)

        // Pair(a, b) / Triple(a, b, c) → the SAME literal the infix `to` renders. These were
        // treated as ordinary class instantiations of a class that exists in NO JS runtime:
        // `new Pair(1, 2)` is `ReferenceError: Pair is not defined`, while `1 to 2` correctly emitted
        // `[1, 2]` — two spellings of one value disagreeing, and every `p.first` read (`[0]`/`[1]`)
        // assumes the literal shape. The arities live in a registry both emitters read.
        tupleLiteral(e, rawCallee, context)?.let { return it }

        // kotlin.random's Random(seed) (core's SEEDED_RANDOM): the runtime's XorWow Random, which answers the sequence the
        // JVM answers for that seed. No JS global of the name exists.
        if (e.getUserData(KtoxLoweringPass.SEEDED_RANDOM) == true) {
            val seed = e.valueArguments.singleOrNull()?.getArgumentExpression()?.let { asExpression(it, context) } ?: "0"
            return "new ktox_SeededRandom($seed)"
        }

        // Kotlin's SIZED collection FACTORIES — `List(n) { init }`, `MutableList(n) { … }`,
        // `Array(n) { … }`, `IntArray(n)`. They LOOK like constructors and are not, so they reached
        // the `new $callee(...)` default: `Array(3) { it }` emitted `new Array(3, fn)`, which in JS
        // builds the TWO-element array [3, fn] — no throw, wrong length AND wrong contents — while
        // `IntArray(3)` and `MutableList(3) { … }` were ReferenceErrors.
        sizedFactoryCall(e, rawCallee, context)?.let { return it }

        // Kotlin stdlib collection CLASS constructors: no such JS globals — `new HashSet()` is a
        // ReferenceError. Zero args (or a single Int-literal capacity hint) → empty native
        // container; a single collection/map argument → the native copy constructor.
        val collectionKind = KotlinMetadata.COLLECTION_CLASS_CONSTRUCTORS[rawCallee]
        if (collectionKind != null && e.isStdlibEligibleCall()) {
            val singleArg = e.valueArguments.singleOrNull()?.getArgumentExpression()
            // The runtime's StringBuilder, with its initial text when one is given (a capacity is not text).
            if (collectionKind == KotlinMetadata.STRING_BUILDER_KIND) {
                val initial =
                    singleArg?.takeUnless { it is org.jetbrains.kotlin.psi.KtConstantExpression }?.let { asExpression(it, context) } ?: ""
                return "new ktox_StringBuilder($initial)"
            }
            val copyArg =
                singleArg
                    ?.takeIf { it !is org.jetbrains.kotlin.psi.KtConstantExpression }
                    ?.let { asExpression(it, context) }
            return when (collectionKind) {
                // The copy constructors dedupe like their factory siblings: `HashSet(listOf(P(1),
                // P(1)))` is a one-member set in Kotlin.
                "mutableSetOf" ->
                    when {
                        copyArg == null -> "new Set()"
                        else ->
                            elementComparer(e)?.let { eq -> "new Set(ktox_dedupeBy($copyArg, $eq.__ktox_eq))" }
                                ?: "new Set($copyArg)"
                    }
                "mutableMapOf" ->
                    when {
                        copyArg == null -> "new Map()"
                        else ->
                            keyComparer(e)?.let { eq -> "new Map(ktox_entriesDedupeBy($copyArg, $eq.__ktox_eq))" }
                                ?: "new Map($copyArg)"
                    }
                else -> if (copyArg != null) "Array.from($copyArg)" else "[]"
            }
        }

        // A Kotlin stdlib exception has no JS class of its own, and became the platform `Error` — which threw the
        // TYPE away: two catch clauses were then the same `instanceof Error` test, and the first took whatever was
        // thrown. It carries its name and its supertype chain instead, read from core's EXCEPTION_SUPERTYPES —
        // the same table lua's throw reads — and ktox_exception_matches walks that at the catch.
        //
        // The value is built here rather than at the throw, because a Kotlin exception is an ordinary value: one
        // held in a `val` and thrown later must carry its type just as much as one thrown where it is made.
        KotlinMetadata.EXCEPTION_SUPERTYPES[rawCallee]?.let { supertypes ->
            // Kotlin's exception constructors take a message, a cause or both (core's STDLIB_EXCEPTION_ARGUMENTS).
            val arguments = e.getUserData(KtoxLoweringPass.STDLIB_EXCEPTION_ARGUMENTS)
            val message =
                (arguments?.message ?: e.valueArguments.takeIf { arguments == null }?.firstOrNull()?.getArgumentExpression())
                    ?.let { asExpression(it, context) } ?: "null"
            val cause = arguments?.cause?.let { ", " + asExpression(it, context) }.orEmpty()
            val supers = supertypes.joinToString(", ") { "$it: true" }
            return "ktox_exception(\"$rawCallee\", $message, { $supers }$cause)"
        }
        val args = buildCallArgList(e, context)
        return if (args.isEmpty()) "new $rawCallee()" else "new $rawCallee($args)"
    }

    override fun transpilePrefix(
        e: KtPrefixExpression,
        context: TranspilerContext,
    ): String {
        val op = e.operationReference.text
        val base = asExpression(e.baseExpression ?: return "", context)
        // The operand grouped unless it is one primary expression (core's RenderedText): `- -d` was `--d`, a decrement.
        val grouped = com.isycat.ktox.core.RenderedText.prefixOperand(op, base)
        if (e.getUserData(KtoxLoweringPass.INT_ARITHMETIC) == "neg") return "((-$grouped) | 0)"
        // A step bound to the class's own inc / dec (core's USER_STEP) is that call; JS's `++` on an object is NaN.
        e.getUserData(KtoxLoweringPass.USER_STEP)?.let { step ->
            val valueRead = e.getUserData(KtoxLoweringPass.STEP_VALUE_READ) == true
            return "$base = $base.$step()".let { if (valueRead) "($it)" else it }
        }
        if (op == "++" || op == "--") {
            // A prefix step whose value is read (core's STEP_VALUE_READ) answers the NEW value, which the assignment
            // expression does once parenthesized.
            val valueRead = e.getUserData(KtoxLoweringPass.STEP_VALUE_READ) == true
            val stored = steppedStore(e, base, op == "++") ?: return "$op$base"
            return "$base = $stored".let { if (valueRead) "($it)" else it }
        }
        // A member operator the program declares (core's USER_UNARY_OPERATOR: `-v` on a Vec declaring unaryMinus) is that
        // call; JS's `-` on an object is NaN, silently.
        e.getUserData(KtoxLoweringPass.USER_UNARY_OPERATOR)?.let { member ->
            return com.isycat.ktox.core.RenderedText.memberReceiver(base) + "." + member + "()"
        }
        return "$op$grouped"
    }

    /**
     * The value a `++`/`--` on [base] (or on [base]'s old value, bound elsewhere) stores, as its type has it where
     * core says so: wrapped at 32 bits for an Int ([KtoxLoweringPass.INT_ARITHMETIC]), rounded for a Float
     * ([KtoxLoweringPass.FLOAT_PRECISION]), the next or previous character for a Char
     * ([KtoxLoweringPass.CHAR_ARITHMETIC] - a one-character string, which JS's own `++` turns into NaN). Null where
     * JS's own step is right.
     */
    private fun steppedStore(
        e: org.jetbrains.kotlin.psi.KtUnaryExpression,
        base: String,
        increment: Boolean,
    ): String? {
        val sign = if (increment) "+" else "-"
        return when {
            e.getUserData(KtoxLoweringPass.INT_ARITHMETIC) != null -> "(($base $sign 1) | 0)"
            e.getUserData(KtoxLoweringPass.FLOAT_PRECISION) != null -> "ktox_fround($base $sign 1)"
            e.getUserData(KtoxLoweringPass.CHAR_ARITHMETIC) != null -> "String.fromCharCode($base.charCodeAt(0) $sign 1)"
            else -> null
        }
    }

    override fun transpilePostfix(
        e: KtPostfixExpression,
        context: TranspilerContext,
    ): String {
        val op = e.operationReference.text
        val base = asExpression(e.baseExpression ?: return "", context)
        // A step bound to the class's own inc / dec (core's USER_STEP) is that call; a read answers the OLD value.
        e.getUserData(KtoxLoweringPass.USER_STEP)?.let { step ->
            val valueRead = e.getUserData(KtoxLoweringPass.STEP_VALUE_READ) == true
            return if (valueRead) "((__ktox_old) => ($base = __ktox_old.$step(), __ktox_old))($base)" else "$base = $base.$step()"
        }
        if (op == "++" || op == "--") {
            val increment = op == "++"
            // A postfix step whose value is read (core's STEP_VALUE_READ) answers the OLD value.
            val valueRead = e.getUserData(KtoxLoweringPass.STEP_VALUE_READ) == true
            val stored = steppedStore(e, base, increment)
            if (stored != null) {
                if (!valueRead) return "$base = $stored"
                // An Int's old value is the new one stepped back, which wraps back exactly (`(MIN - 1) | 0` is MAX).
                // A Float's or a Char's cannot be stepped back (2^24 + 1 rounds to 2^24), so it is bound first.
                return if (e.getUserData(KtoxLoweringPass.INT_ARITHMETIC) != null) {
                    val back = if (increment) "-" else "+"
                    "(($base = $stored), (($base $back 1) | 0))"
                } else {
                    "((__ktox_old) => ($base = ${steppedStore(e, "__ktox_old", increment)}, __ktox_old))($base)"
                }
            }
        }
        return when (op) {
            // Kotlin's `!!` CONTRACT is throw-on-null, and dropping it turned a guaranteed NPE
            // into silent undefined propagation: `ModelScales[unitId]!!.pow(1.4f)` reached
            // Math.pow as undefined, and the engine was fed the string "NaN" — five times, on a
            // scheduled retry loop, with no error anywhere (#226). Inline arrow so no runtime
            // library is required on any JS target; single evaluation of the operand.
            // Kotlin's `!!` throws NullPointerException, so a clause naming it takes the failure. A bare Error
            // was taken by every clause while they all tested `instanceof Error`, and by none of the typed ones
            // after — neither being what Kotlin does.
            "!!" -> {
                val npe = ktoxExceptionValue("NullPointerException", "\"non-null assertion failed\"")
                "((__v) => { if (__v == null) throw $npe; return __v; })($base)"
            }

            else -> "$base$op"
        }
    }

    override fun makeInner(writer: BaseTranspilerWriter): KtExpressionTranspiler =
        JsExpressionTranspiler(writer as? JsWriter ?: JsWriter(), ownerClass, fileTranspiler, receiverAlias)

    /**
     * A copy of this transpiler whose OWNER SCOPE is [owner] — how a body declared in ONE
     * declaration is rendered as a member of another (an interface default materialized onto an
     * implementor). The receiver alias is deliberately NOT carried: the body lands in a method
     * shorthand, where `this` is the receiver, not an extension function's `self` parameter.
     */
    internal fun withOwner(owner: KtClassOrObject): JsExpressionTranspiler =
        JsExpressionTranspiler(writer, owner, fileTranspiler, receiverAlias = null)

    // ─── NativeName setter dispatch (core hooks) ──────────────────────────────

    /**
     * Renders a resolved member FIELD read (core has already resolved the target-language [name]).
     * For safe-qualified expressions (`?.`) emits the JS null-guard form.
     */
    override fun transpileQualifiedFieldRead(
        qualified: KtQualifiedExpression,
        name: String,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(qualified.receiverExpression, context)
        return if (qualified is KtSafeQualifiedExpression) {
            guardedReceiver(receiver) {
                if (fileTranspiler.useOptionalChaining) "$it?.$name" else "($it != null ? $it.$name : null)"
            }
        } else {
            "$receiver.$name"
        }
    }

    /**
     * Emits a JS setter call for `qualified.property = rhs`.
     * Example: `hero.health = 200`  →  `hero.SetHealth(200)`
     */
    override fun transpileQualifiedPropertyAssignment(
        qualified: KtQualifiedExpression,
        setter: PropertyAccessInfo,
        rhs: KtExpression,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(qualified.receiverExpression, context)
        val rhsStr = asExpression(rhs, context)
        return "$receiver.${setter.name}($rhsStr)"
    }

    /**
     * Emits a JS read–modify–write setter call for `qualified.property OP= rhs`.
     * Example: `hero.health += 25`  →  `hero.SetHealth(hero.GetHealth() + 25)`
     */
    override fun transpileCompoundAssignWithSetter(
        qualified: KtQualifiedExpression,
        getter: PropertyAccessInfo,
        setter: PropertyAccessInfo,
        rhs: KtExpression,
        token: IElementType,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(qualified.receiverExpression, context)
        val getterExpr =
            if (getter.isFunctionCall) "$receiver.${getter.name}()" else "$receiver.${getter.name}"
        val newVal = computeCompoundAssignNewValue(getterExpr, rhs, token, context)
        return "$receiver.${setter.name}($newVal)"
    }

    /**
     * Emits a JS getter call for a bare property read with `@get:NativeName`.
     * Example: `acceptsfocus` (in class body)  →  `this.BAcceptsFocus()`
     */
    override fun transpileBarePropertyFunctionRead(
        expression: KtNameReferenceExpression,
        access: PropertyAccessInfo,
        context: TranspilerContext,
    ): String = "${receiverAlias ?: "this"}.${access.name}()"

    /** A companion's accessor is its class's static, an object's its own (core's static-owner routing). */
    override fun transpileStaticPropertyFunctionRead(
        owner: org.jetbrains.kotlin.psi.KtObjectDeclaration,
        expression: KtNameReferenceExpression,
        access: PropertyAccessInfo,
        context: TranspilerContext,
    ): String = "${jsStaticOwner(owner) ?: (receiverAlias ?: "this")}.${access.name}()"

    override fun transpileStaticPropertyFunctionAssignment(
        owner: org.jetbrains.kotlin.psi.KtObjectDeclaration,
        leftExpr: KtNameReferenceExpression,
        setter: PropertyAccessInfo,
        rhsStr: String,
        context: TranspilerContext,
    ): String = "${jsStaticOwner(owner) ?: (receiverAlias ?: "this")}.${setter.name}($rhsStr)"

    /** The name [owner]'s members are reached through: a companion's class, an object's own. */
    private fun jsStaticOwner(owner: org.jetbrains.kotlin.psi.KtObjectDeclaration): String? =
        if (owner.isCompanion()) (owner.parent?.parent as? org.jetbrains.kotlin.psi.KtClass)?.name else owner.name

    /**
     * Emits a JS setter call for a bare property assignment with `@set:NativeName`.
     * Example: `acceptsfocus = true` (in class body)  →  `this.SetAcceptsFocus(true)`
     * For compound assignments the [rhsStr] is the pre-computed new-value expression.
     */
    override fun transpileBareMemberPropertyFunctionAssignment(
        leftExpr: KtNameReferenceExpression,
        setter: PropertyAccessInfo,
        rhsStr: String,
        context: TranspilerContext,
    ): String = "${receiverAlias ?: "this"}.${setter.name}($rhsStr)"

    private fun buildCallArgList(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String {
        // Placeholder-aware reordering keeps omitted parameter slots as nulls, so a named
        // argument that skips defaulted parameters (`Foo(a, name = x)`) stays in its declared
        // slot — INTERIOR nulls become `undefined`, which triggers the JS default value.
        val reordered =
            KtArgumentReorderer
                .reorderArgumentsWithPlaceholders(call, fileTranspiler)
                .toMutableList()
        val trailingLambda = call.lambdaArguments.firstOrNull()?.getLambdaExpression()
        if (trailingLambda != null) {
            // The trailing lambda is always the LAST parameter, so its placeholder slot is the final
            // null; drop exactly that one and re-append the lambda below. Crucially, do NOT keep
            // trimming: an interior omitted-default slot before the lambda must survive as
            // `undefined`, or the lambda would collapse into that slot (`foo(0) {}` with a defaulted
            // middle param -> `foo(0, undefined, block)`, never `foo(0, block)`).
            if (reordered.lastOrNull() == null) reordered.removeLastOrNull()
        } else {
            // No lambda: omitted TRAILING defaults need no argument at all (JS applies the default).
            while (reordered.lastOrNull() == null && reordered.isNotEmpty()) reordered.removeLastOrNull()
        }
        val allArgExprs =
            buildList {
                for (expr in reordered) {
                    add(expr?.let { spreadPrefix(it) + asExpression(it, context) } ?: "undefined")
                }
                if (trailingLambda != null) {
                    add(withValueStamps(trailingLambda, transpileLambda(trailingLambda, context), context))
                }
            }
        // A reified type argument's runtime descriptor leads (core's REIFIED_ARGUMENTS).
        val reified = call.getUserData(KtoxLoweringPass.REIFIED_ARGUMENTS).orEmpty().map { jsReifiedDescriptor(it) }
        return (reified + allArgExprs).joinToString(", ")
    }

    /** Emits a `functionName(args)` call. */
    private fun emitPrintCall(functionName: String, args: String): String = "$functionName($args)"

    /**
     * A `kotlin.comparisons` factory call as a real three-way comparator VALUE, or the plain call when
     * the name is not one. Selectors are rendered exactly once each and invoked once per operand per
     * comparison — Kotlin's own behaviour, so there is no single-evaluation concern.
     */
    private fun comparatorFactoryCall(
        e: KtCallExpression,
        calleeName: String,
        context: TranspilerContext,
    ): String {
        val selectors =
            (
                e.valueArguments.mapNotNull { it.getArgumentExpression() } +
                    e.lambdaArguments.mapNotNull { it.getLambdaExpression() }
            ).distinct()
                .map { asExpression(it, context) }
        val foldSelectors =
            "((__sels) => (a, b) => { const __t = $JS_THREE_WAY; for (const __s of __sels) " +
                "{ const __r = __t(__s(a), __s(b)); if (__r !== 0) return __r; } return 0; })"
        return when (calleeName) {
            "compareBy" -> jsComparator("$foldSelectors([${selectors.joinToString(", ")}])")
            "compareByDescending" ->
                jsComparator(
                    "((__c) => (a, b) => -__c(a, b))($foldSelectors([${selectors.joinToString(", ")}]))",
                )
            "naturalOrder" -> jsComparator(JS_THREE_WAY)
            "reverseOrder" -> jsComparator("((__t) => (a, b) => -__t(a, b))($JS_THREE_WAY)")
            // compareValues/compareValuesBy answer an Int, not a Comparator, and put null FIRST.
            "compareValues" ->
                "((__a, __b, __t) => __a == null && __b == null ? 0 : __a == null ? -1 : __b == null ? 1 : " +
                    "__t(__a, __b))(${selectors.getOrElse(0) { "null" }}, " +
                    "${selectors.getOrElse(1) { "null" }}, $JS_THREE_WAY)"
            "compareValuesBy" ->
                "((__a, __b, __sels) => { const __t = $JS_THREE_WAY; for (const __s of __sels) " +
                    "{ const __ka = __s(__a), __kb = __s(__b); const __r = __ka == null && __kb == null ? 0 : " +
                    "__ka == null ? -1 : __kb == null ? 1 : __t(__ka, __kb); if (__r !== 0) return __r; } " +
                    "return 0; })(${selectors.getOrElse(0) { "null" }}, ${selectors.getOrElse(1) { "null" }}, " +
                    "[${selectors.drop(2).joinToString(", ")}])"
            else -> "$calleeName(${selectors.joinToString(", ")})"
        }
    }

    /** The argument core stamped as [call]'s comparer (COMPARATOR_ARGUMENT), or null for natural order. */
    private fun comparatorOf(call: KtCallExpression): KtExpression? =
        call.valueArguments.mapNotNull { it.getArgumentExpression() }.firstOrNull { it.getUserData(KtoxLoweringPass.COMPARATOR_ARGUMENT) == true }

    /** The comparer [call] hands to its `comparator` parameter, rendered, or `undefined` for natural order. */
    private fun comparatorArgument(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String = comparatorOf(call)?.let { asExpression(it, context) } ?: "undefined"

    /**
     * The construction of a sorted set or a sorted map ([runtimeClass]): the comparer the call was given - the
     * argument core stamped COMPARATOR_ARGUMENT, whatever its position - and then the elements, or the `k to v`
     * pairs as the `[k, v]` entries a Map takes, in one array.
     */
    private fun sortedFactoryCall(
        runtimeClass: String,
        call: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val comparator = comparatorOf(call)
        val elements =
            call.valueArguments
                .filter { it.getArgumentExpression() != comparator }
                .joinToString(", ") { argument ->
                    val expression = argument.getArgumentExpression()
                    val rendered =
                        when {
                            expression is KtBinaryExpression && expression.operationReference.text == "to" ->
                                "[${asExpression(expression.left, context)}, ${asExpression(expression.right, context)}]"
                            expression == null -> "undefined"
                            else -> asExpression(expression, context)
                        }
                    if (argument.getSpreadElement() != null) "...$rendered" else rendered
                }
        val cmp = comparator?.let { asExpression(it, context) } ?: "undefined"
        return "new $runtimeClass($cmp, [$elements])"
    }

    /**
     * Kotlin's SIZED collection factory — `List(n) { init }`, `Array(n) { … }`, `IntArray(n)` — or null
     * when [calleeName] is not one.
     *
     * `init` receives the KOTLIN 0-based index, matching every *Indexed lowering. `n` and `init` each
     * appear exactly once. The no-initializer forms fill with the element type's ZERO, because
     * `new Array(n)` alone is a sparse array whose reads are `undefined` — not Kotlin's 0/false.
     */
    private fun sizedFactoryCall(
        e: KtCallExpression,
        calleeName: String,
        context: TranspilerContext,
    ): String? {
        if (!KotlinMetadata.SIZED_COLLECTION_FACTORIES.containsKey(calleeName)) return null
        // No stdlib-eligibility gate, matching [tupleLiteral]'s precedent in this same path: these are
        // Kotlin BUILT-IN names, and the classification a member call gets does not reach a
        // constructor-shaped call.
        // The zero core names may be a CHARACTER, which only this target knows how to write.
        val zero = KotlinMetadata.SIZED_COLLECTION_FACTORIES[calleeName]?.let { jsCharLiteral(it) }
        val sizeExpr =
            e.valueArguments
                .firstOrNull { it !is org.jetbrains.kotlin.psi.KtLambdaArgument }
                ?.getArgumentExpression()
                ?.takeIf { it !is KtLambdaExpression }
                ?.let { asExpression(it, context) }
                ?: "0"
        val init =
            e.lambdaArguments.firstOrNull()?.getLambdaExpression()
                ?: e.valueArguments
                    .lastOrNull()
                    ?.getArgumentExpression()
                    ?.takeIf { it is KtLambdaExpression } as? KtLambdaExpression
        // A negative size throws what Kotlin/JVM throws for THIS factory, which core names.
        val negative = KotlinMetadata.NEGATIVE_SIZE_EXCEPTIONS.getValue(calleeName)
        if (init != null) {
            return "ktox_sizedList($sizeExpr, null, ${transpileLambda(init, context)}, \"$negative\")"
        }
        val fill = zero ?: return null
        return "ktox_sizedList($sizeExpr, $fill, null, \"$negative\")"
    }

    /**
     * The value `copyOf(n)` pads an array with: the element default core names for a primitive array, and null in the
     * Array<T?> an `Array<T>` copies into. A receiver analysis cannot type is refused rather than padded with a guess.
     */
    private fun arrayPadding(
        receiverExpr: KtExpression?,
        call: KtCallExpression,
    ): String {
        val type = receiverExpr?.let { KtoxAnalysis.expressionTypeText(it) }?.removeSuffix("?")
        return when {
            // `Array<T>`, and the bare `Array` an erased generic receiver reads as (the runtime's own `Array<T>.sliceArray`).
            type != null && (type.startsWith("Array<") || type == "Array") -> "null"
            type != null -> KotlinMetadata.SIZED_COLLECTION_FACTORIES[type]
            else -> null
        } ?: throw KtoxUnsupportedException(
            "ktox-js: `copyOf` with a size on a receiver of no known array type (${type ?: "unanalyzed"}), so there " +
                "is no element default to pad with (${call.containingKtFile.name} line ${call.kotlinLine()}).",
        )
    }

    /**
     * `Pair(a, b)` / `Triple(a, b, c)` → the `[a, b]` / `[a, b, c]` literal the infix `to` renders,
     * or null when the arity does not match (leave it to the ordinary path).
     *
     * Slotted by NAME where the call site named it: `Pair(second = 2, first = 1)` is legal Kotlin and
     * a purely positional read would swap the components.
     */
    private fun tupleLiteral(
        e: KtCallExpression,
        calleeName: String,
        context: TranspilerContext,
    ): String? {
        val arity = KotlinMetadata.TUPLE_CLASS_CONSTRUCTORS[calleeName] ?: return null
        if (e.valueArguments.size != arity) return null
        val positional = e.valueArguments.filter { it.getArgumentName() == null }
        var nextPositional = 0
        val rendered =
            KotlinMetadata.TUPLE_COMPONENT_NAMES.take(arity).map { slot ->
                val named = e.valueArguments.firstOrNull { it.getArgumentName()?.asName?.identifier == slot }
                val arg = named ?: positional.getOrNull(nextPositional++)
                arg?.getArgumentExpression()?.let { asExpression(it, context) } ?: "undefined"
            }
        // The runtime's own type (ktox_Pair / ktox_Triple): the array as a subclass carrying Kotlin's equality,
        // printed form and member names.
        return "new ktox_${if (arity == 2) "Pair" else "Triple"}(${rendered.joinToString(", ")})"
    }

    /**
     * `with(receiver) { … }` → `((self) => { …body… })(receiver)`, or null when the shape is not the
     * receiver form.
     *
     * The receiver is read from the resolved argument list rather than positionally, so
     * `with(receiver = x) { … }` binds correctly. It appears exactly ONCE, in the call's argument
     * position, so a call-valued receiver is evaluated once.
     */
    private fun withReceiverCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String? {
        val lambda = e.lambdaArguments.firstOrNull()?.getLambdaExpression() ?: return null
        val receiverArg =
            e.valueArguments
                .firstOrNull { it.getArgumentName()?.asName?.identifier == "receiver" }
                ?: e.valueArguments.firstOrNull {
                    it.getArgumentName() == null && it.getArgumentExpression() !is KtLambdaExpression
                }
        val receiverExpr = receiverArg?.getArgumentExpression() ?: return null
        val innerWriter = writer.createInnerWriter().also { it.indent() }
        val innerExpr = JsExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        val stmts = lambda.bodyExpression?.statements ?: emptyList()
        stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
        stmts.lastOrNull()?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
        val closing = writer.indentOf(writer.currentIndent)
        return "((self) => {\n$innerWriter$closing})(${asExpression(receiverExpr, context)})"
    }

    /**
     * `require` / `check` / `requireNotNull` / `checkNotNull` → the throw Kotlin means, honouring
     * Kotlin's exception TYPE and its lazy message.
     *
     * `requireNotNull`/`checkNotNull` both TEST and RETURN the value, so it must be bound exactly
     * once — the arrow-IIFE shape `error`/`TODO` already use. Arguments are read from the RESOLVED
     * argument list: `requireNotNull(value = x)` appears in the wild and `argAt(0)` would mis-slot it.
     */
    private fun preconditionCall(
        e: KtCallExpression,
        calleeName: String,
        context: TranspilerContext,
    ): String {
        val lazyMessage =
            e.lambdaArguments.firstOrNull()?.getLambdaExpression()
                ?: e.valueArguments.lastOrNull()?.getArgumentExpression() as? KtLambdaExpression
        val valueArg =
            e.valueArguments
                .firstOrNull { it.getArgumentName()?.asName?.identifier == "value" }
                ?: e.valueArguments.firstOrNull {
                    it.getArgumentName() == null && it.getArgumentExpression() !is KtLambdaExpression
                }
        val value = valueArg?.getArgumentExpression()?.let { asExpression(it, context) } ?: "undefined"
        val message = lazyMessage?.let { "(${transpileLambda(it, context)})()" }
        val notNull = calleeName == "requireNotNull" || calleeName == "checkNotNull"
        val errorType =
            if (calleeName.startsWith("require")) "IllegalArgumentException" else "IllegalStateException"
        val fallback =
            when {
                calleeName == "require" -> "\"Failed requirement.\""
                calleeName == "check" -> "\"Check failed.\""
                calleeName == "requireNotNull" -> "\"Required value was null.\""
                else -> "\"Required value was null.\""
            }
        val msgExpr = message ?: fallback
        // The type is the exception's OWN now, not a prefix on its message: `require(...)` is an
        // IllegalArgumentException and `check(...)` an IllegalStateException, and a clause naming either takes
        // it. The message is just the message again — it used to carry the type name because nothing else could.
        val throwIt = "{ throw ${ktoxExceptionValue(errorType, "($msgExpr)")}; }"
        return if (notNull) {
            "((__v) => { if (__v == null) $throwIt return __v; })($value)"
        } else {
            "((__c) => { if (!__c) $throwIt })($value)"
        }
    }

    private companion object {
        /**
         * Kotlin's precondition functions — all four THROW, and none exists as a JS global. Read from core rather
         * than copied here: a language module keeping its own copy of such a list is how one drifts out of step
         * with the other that has it.
         */
        val PRECONDITION_FUNCTIONS: Set<String> = KotlinMetadata.PRECONDITION_FUNCTIONS

        /** The runtime's reader of each range bound (core's RANGE_BOUND_READ names the three). */
        val RANGE_BOUND_HELPERS: Map<String, String> =
            mapOf(
                "first" to "ktox_rangeFirst", "start" to "ktox_rangeFirst",
                "last" to "ktox_rangeLast", "endInclusive" to "ktox_rangeLast",
                "step" to "ktox_rangeStepOf",
            )
    }
}

/** Kotlin primitive names → the JS `typeof` string that proves them at runtime (#132). */
/** The integral types, whose `is` asks for a whole number. */
internal val INTEGRAL_IS_TYPES: Set<String> = setOf("Int", "Long", "Short", "Byte")

internal val KOTLIN_TYPE_TO_JS_TYPEOF: Map<String, String> =
    mapOf(
        "String" to "string",
        "CharSequence" to "string",
        "Int" to "number",
        "Long" to "number",
        "Short" to "number",
        "Byte" to "number",
        "Float" to "number",
        "Double" to "number",
        "Number" to "number",
        "Boolean" to "boolean",
    )

/** The collection types a string prints with [JsExpressionTranspiler.stringPart]'s runtime helper. */
private val STRING_PRINTED_COLLECTIONS =
    setOf(
        "kotlin.collections.List", "kotlin.collections.MutableList", "kotlin.collections.ArrayList",
        "kotlin.collections.Set", "kotlin.collections.MutableSet", "kotlin.collections.HashSet",
        "kotlin.collections.LinkedHashSet", "kotlin.collections.Map", "kotlin.collections.MutableMap",
        "kotlin.collections.HashMap", "kotlin.collections.LinkedHashMap", "kotlin.collections.Collection",
        "kotlin.collections.MutableCollection", "kotlin.collections.Iterable",
        // The classes behind Kotlin's own aliases, which is what the frontend names where a type argument is one
        // (`toCollection(ArrayList())` answers the `java.util.ArrayList` it was given).
        "java.util.ArrayList", "java.util.HashSet", "java.util.LinkedHashSet", "java.util.HashMap", "java.util.LinkedHashMap",
        // The sorted set and map (sortedSetOf, toSortedMap), which are a Set and a Map too.
        "java.util.TreeSet", "java.util.SortedSet", "java.util.TreeMap", "java.util.SortedMap",
        // A range prints its bounds through the runtime; concatenated raw, its array printed `0,1,2`.
        "kotlin.ranges.IntRange", "kotlin.ranges.LongRange", "kotlin.ranges.CharRange",
        "kotlin.ranges.IntProgression", "kotlin.ranges.LongProgression", "kotlin.ranges.CharProgression",
    )

/**
 * A `.values` read of a map, which RENDERS an Array: Kotlin types it a Collection, and a Collection is an Array here.
 * `m.keys` and `m.entries` are Sets here, as Kotlin types them. Shape follows what is rendered: deciding from the
 * type made `m.values.size` read `.size` off an Array (undefined), and rendering the sets as arrays made
 * `held(m.keys)` ask `.has` of one.
 */
internal fun KtExpression?.isMapViewArrayRead(): Boolean =
    isMapViewRead() && ((this as? KtDotQualifiedExpression)?.selectorExpression as? KtNameReferenceExpression)?.getReferencedName() == "values"
