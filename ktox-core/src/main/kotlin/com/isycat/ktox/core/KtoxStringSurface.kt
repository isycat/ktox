package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression

/**
 * THE decision layer for the Kotlin `String`/`Char` member surface: which OVERLOAD a call is, what
 * SHAPE its result must take, and which spellings have no faithful lowering at all.
 *
 * A name registry is a PERMISSION, not a verdict. [KotlinMetadata.STRING_FUNCTIONS] stamps a call
 * STDLIB_ELIGIBLE and the emitters then render `name(args…)` positionally, which is how
 * `indexOf(x, ignoreCase = true)` became JS's search POSITION and lua's startIndex, how `limit` and
 * `radix` were dropped, and how `trim('x')` became `trim()` — eleven silently-dropped arguments, the
 * worst outcome on pocket2 KTOX-ISSUES #235's list. The DECISION those emitters were missing is the
 * overload, and an overload is not a name, so it cannot live in a name set and it cannot be
 * re-derived from a rendered argument list.
 *
 * Everything here is computed from the frontend's own resolution (which parameters the call site
 * actually supplied, what the call's result type IS) and stamped on the call for the emitters to
 * render. Nothing here renders.
 */
object KtoxStringSurface {
    /** The FQNs a Kotlin `String`/`CharSequence` receiver resolves to. */
    private val CHAR_SEQUENCE_TYPES = setOf("kotlin.String", "kotlin.CharSequence")

    /**
     * Char members with no faithful lowering in either dynamic target, on TOP of
     * [KotlinMetadata.CHAR_UNSUPPORTED_MEMBERS]. `titlecase` is not `uppercase`: it differs for the
     * digraphs (ǳ titlecases to ǲ, uppercases to Ǳ), and neither runtime carries the table, so
     * rendering it as `toUpperCase()` would answer the wrong character for exactly the inputs the
     * function exists to distinguish.
     */
    private val CHAR_UNRENDERABLE = KotlinMetadata.CHAR_UNSUPPORTED_MEMBERS + setOf("titlecase", "titlecaseChar")

    /**
     * String members with no faithful lowering in EITHER dynamic target, rejected by name.
     *
     * - `hashCode`: Kotlin's is a specified 32-bit-wrapping accumulation. Lua 5.1 has no bitwise
     *   operators and no integer type, so the wrap cannot be reproduced; a hash that disagrees
     *   between targets (or with Kotlin) is worse than no hash, because its whole use is as a key.
     *
     * The Regex and format members are NOT here: whether a target HAS a pattern engine or a printf
     * formatter is a language capability, so core marks those calls [ENGINE_MEMBER] and each emitter
     * answers for itself — lua renders both (over lua patterns and `string.format`), JS refuses both,
     * loudly, where it used to emit `new Regex(...)` and `"…".format(…)` and be a runtime error.
     */
    private val STRING_UNRENDERABLE = setOf("hashCode")

    /**
     * Parameters whose value NEITHER dynamic target renders, per String member — the precise
     * statement of what used to be dropped. A supplied parameter named here fails the build.
     *
     * `range` and `indices` are the IntRange overloads: a range is not a value either target carries,
     * and the two-Int spelling of every one of them IS lowered. `ignoreCase` survives only where the
     * member's answer cannot be made case-blind by lowercasing both operands — a set of NEEDLES has
     * no single pair to lower.
     */
    private val STRING_UNRENDERED_PARAMETERS: Map<String, Set<String>> =
        mapOf(
            "split" to setOf("ignoreCase"),
            "substring" to setOf("range"),
            "slice" to setOf("indices"),
            "replaceRange" to setOf("range"),
            "removeRange" to setOf("range"),
            "indexOfAny" to setOf("ignoreCase"),
            "lastIndexOfAny" to setOf("ignoreCase"),
        )

    /** The String members that need a runtime ENGINE — a pattern matcher, or a printf formatter. */
    private val ENGINE_MEMBERS = setOf("toRegex", "matches", "format")

    /**
     * CLASSIFICATION tag: this String-surface call needs a runtime FACILITY the target may not have —
     * a regex engine (`toRegex`, `matches`, any `regex` argument) or a printf formatter (`format`).
     * The member name is the value.
     *
     * A capability is not a shape fact, which is why this is a tag and not a rejection: lua has
     * `string.find`/`string.format` and renders all of them, while JS has neither a `Regex` binding nor
     * a formatter and emitted `new Regex(...)` / `"…".format(…)` — a ReferenceError and a TypeError,
     * #234's asymmetry verbatim. Each emitter renders or refuses with [noEngineMessage].
     *
     * Lua's patterns are NOT regex (`%` escapes, no alternation, `\d` matches a literal d) and its
     * format spec is not Java's, so those answers coincide with Kotlin's only for the syntax the two
     * share. That is a standing divergence of the lua target, reported rather than introduced here.
     */
    val ENGINE_MEMBER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
        org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.string.engineMember")

    /** The refusal a target with no such facility of its own raises for [ENGINE_MEMBER]. */
    fun noEngineMessage(
        element: KtExpression,
        member: String,
    ): String =
        unsupported(
            element,
            "'$member'",
            if (member == "format") {
                "this target has no printf formatter, and Java's format spec is not one it could " +
                    "borrow (`%1\$s`, `%b`, `%,d`, locale rules) — use a string template"
            } else {
                "this target has no regex engine and no Regex binding — the plain-String overloads " +
                    "of replace/replaceFirst/split/contains ARE lowered, and a full-match test can " +
                    "be spelled with startsWith/endsWith/length"
            },
        )

    /**
     * CLASSIFICATION tag: this call is a Kotlin `String`/`Char` member (or a collection op on a
     * String receiver) whose spelling has NO rendering. The value is the whole rejection message —
     * built here, where the resolution that explains it is in scope, and thrown by whichever
     * emitter reaches the call.
     */
    val SURFACE_REJECTION: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
        org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.string.surfaceRejection")

    /**
     * CLASSIFICATION tag: the parameters this stdlib call SUPPLIES a value for, in declaration
     * order, each pointing at the PSI argument indices that fill it.
     *
     * The emitters render arguments positionally, so without this they cannot tell
     * `indexOf(x, 2)` from `indexOf(x, true)` — both are "two arguments" — and a defaulted
     * parameter in the middle shifts every slot after it. Overload resolution is the frontend's job
     * and it has already done it; this is that answer, carried forward.
     */
    val ARGUMENT_SLOTS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<List<ArgumentSlot>> =
        org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.string.argumentSlots")

    /**
     * CLASSIFICATION tag: a `Char` member call/read, with the member name as its value.
     *
     * A Char has no runtime identity in either target — it is a one-character string — so
     * `c.isDigit()` and `c.code` went out verbatim and were a TypeError / `undefined` at first use,
     * on a Char LITERAL as much as inside a String lambda. The emitters cannot type a lambda
     * parameter (they have no resolution at all, by design), and the frontend types `it` in
     * `"a1".any { it.isDigit() }` as a Char, so this tag is the only place that fact can come from.
     */
    val CHAR_MEMBER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
        org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.string.charMember")

    /**
     * CLASSIFICATION tag: a collection op whose RECEIVER is a String — the char-sequence overload.
     *
     * Two facts, both the frontend's: the receiver must be exploded to its characters before an
     * Iterable lowering can touch it (lua ran `ktox_take` over a lua string and answered a table of
     * nothing; JS got the array-like ones right by accident and threw on the rest), and the RESULT
     * has to be put back into the shape Kotlin's own overload answers — `"a1b2".filter { … }` is a
     * String, `"abcdef".chunked(2)` is a List<String>, and both targets answered arrays/tables of
     * one-character strings.
     */
    val ELEMENT_OP: org.jetbrains.kotlin.com.intellij.openapi.util.Key<ElementOp> =
        org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.string.elementOp")

    /**
     * CLASSIFICATION tag: this call's RECEIVER is a String/CharSequence.
     *
     * The emitters have no resolution, and the shape a receiver takes at runtime is what decides
     * which member names may be handed to it verbatim — a JS string carries neither `filter` nor
     * `replaceFirstChar`. Without this fact the JS reject guard had no String arm at all and picked
     * the ARRAY prototype for every String receiver it saw (#235).
     */
    val CHAR_SEQUENCE_RECEIVER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
        org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.string.charSequenceReceiver")

    /**
     * Whether core resolved this call's argument mapping — i.e. whether [ARGUMENT_SLOTS] may be
     * trusted to say a parameter is ABSENT. Null resolution (a synthesized call) is "unknown", and an
     * emitter must fall back to its own positional reading rather than read absence into it.
     */
    fun hasResolvedSlots(call: KtCallExpression): Boolean = call.getUserData(ARGUMENT_SLOTS) != null

    /** One supplied parameter, and the PSI argument indices that fill it (several, for a vararg). */
    data class ArgumentSlot(
        val parameter: String,
        val argumentIndices: List<Int>,
    )

    /** How a String-receiver collection op's result has to be re-shaped. */
    enum class ResultShape {
        /** The op answers characters or a scalar — nothing to re-join (`first`, `any`, `toList`). */
        AS_IS,

        /** The op answers a String (`filter`, `take`, `reversed`, `dropLastWhile`). */
        STRING,

        /** The op answers a List of Strings (`chunked`, `windowed`). */
        STRING_LIST,
    }

    /**
     * A collection op on a String receiver: which one, the shape its result must take, and which of
     * its ARGUMENTS are char sequences that need exploding too (`"ab".zip("cd")` pairs characters
     * with characters, so a lowering that explodes only the receiver zips them against one string).
     */
    data class ElementOp(
        val name: String,
        val resultShape: ResultShape,
        val charSequenceArguments: List<Int> = emptyList(),
    )

    /**
     * Classifies [call] — already stamped STDLIB_ELIGIBLE — against the String/Char surface, given
     * its rendered [receiverExpr]. Stamps [ARGUMENT_SLOTS], and one of [CHAR_MEMBER] / [ELEMENT_OP] /
     * [SURFACE_REJECTION].
     */
    fun classify(
        call: KtCallExpression,
        name: String,
        receiverExpr: KtExpression?,
    ) {
        val receiverType = receiverExpr?.let { KtoxAnalysis.typeFqnOf(it) }?.trimEnd('?')?.substringBefore('<')
        argumentSlots(call)?.let { call.putUserData(ARGUMENT_SLOTS, it) }
        if (receiverType == "kotlin.Char" || (receiverType.isIntegral() && name in INT_CHAR_MEMBERS)) {
            classifyCharMember(call, name, receiverIsIntegral = receiverType.isIntegral())
            return
        }
        if (receiverType == "kotlin.text.Regex") {
            classifyRegexReceiverMember(call, name)
            return
        }
        if (receiverType !in CHAR_SEQUENCE_TYPES) return
        call.putUserData(CHAR_SEQUENCE_RECEIVER, true)
        rejectionFor(call, name)?.let {
            call.putUserData(SURFACE_REJECTION, it)
            return
        }
        if (name in ENGINE_MEMBERS || call.suppliesStdlibParameter("regex")) {
            call.putUserData(ENGINE_MEMBER, name)
            return
        }
        elementOpFor(call, name)?.let { call.putUserData(ELEMENT_OP, it) }
    }

    /**
     * Classifies a Char PROPERTY read (`c.code`) — the same decision as [classifyCharMember], for the
     * spelling that carries no argument list.
     */
    fun classifyCharProperty(
        read: org.jetbrains.kotlin.psi.KtQualifiedExpression,
        name: String,
        receiverExpr: KtExpression,
    ) {
        if (name !in KotlinMetadata.CHAR_PROPERTIES) return
        if (KtoxAnalysis.typeFqnOf(receiverExpr)?.trimEnd('?') != "kotlin.Char") return
        if (name in CHAR_UNRENDERABLE) {
            read.putUserData(
                SURFACE_REJECTION,
                unsupported(
                    read,
                    "'$name' on a Char",
                    "a Unicode general-category answer needs a category table neither a JS runtime " +
                        "nor lua 5.1 carries, so there is no honest value to read",
                ),
            )
            return
        }
        read.putUserData(CHAR_MEMBER, name)
    }

    /**
     * A member called ON a `Regex`. Two of them are a pattern test with the operands the other way
     * round from the String spelling, and the rest of the class — `find`, `findAll`, `matchEntire`,
     * `groupValues` — has no lowering in any target.
     *
     * The rest is the dangerous half: `find` is also an ITERABLE function, so `regex.find(input)`
     * routed to the LIST helper `ktox_find(regex, input)` and answered nil rather than failing.
     */
    private fun classifyRegexReceiverMember(
        call: KtCallExpression,
        name: String,
    ) {
        if (name !in REGEX_RECEIVER_TESTS) {
            call.putUserData(
                SURFACE_REJECTION,
                unsupported(
                    call,
                    "'Regex.$name'",
                    "no target emits a Regex OBJECT — the two pattern TESTS (matches, " +
                        "containsMatchIn) lower to a pattern search, and the match-result surface " +
                        "(find/findAll/matchEntire/groupValues) has nothing to lower to",
                ),
            )
            return
        }
        call.putUserData(REGEX_RECEIVER, true)
        call.putUserData(ENGINE_MEMBER, name)
    }

    /** The `Regex` members that are a pattern test, and so need no match object. */
    private val REGEX_RECEIVER_TESTS = setOf("matches", "containsMatchIn")

    /**
     * CLASSIFICATION tag: this call's RECEIVER is the `Regex` and its ARGUMENT is the input —
     * `regex.matches(s)`, the operands of `s.matches(regex)` the other way round. A target that
     * renders a pattern search takes the input first, so it has to know which spelling it has.
     */
    val REGEX_RECEIVER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
        org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.string.regexReceiver")

    /** `Int.digitToChar()` lives on the Char surface even though its receiver is a number. */
    // Char members reachable on an INTEGRAL receiver. `toChar` belongs here for the same reason
    // `digitToChar` does: the receiver is a number, so nothing else routes it, and an unrouted
    // `97.toChar()` emitted a member call on a lua number and a JS syntax error on `97.`.
    private val INT_CHAR_MEMBERS = setOf("digitToChar", "toChar")

    private fun String?.isIntegral(): Boolean = this in setOf("kotlin.Int", "kotlin.Long", "kotlin.Short", "kotlin.Byte")

    private fun classifyCharMember(
        call: KtCallExpression,
        name: String,
        receiverIsIntegral: Boolean = false,
    ) {
        if (name !in KotlinMetadata.CHAR_FUNCTIONS) return
        // `Int.toChar()` and `Char.toChar()` share a name and are not the same call: one BUILDS a
        // character from a code, the other is identity. Told apart here, where the receiver type is
        // still in hand, so neither emitter has to re-derive it.
        if (receiverIsIntegral && name == "toChar") {
            call.putUserData(CHAR_MEMBER, "charFromCode")
            return
        }
        if (name in CHAR_UNRENDERABLE) {
            call.putUserData(
                SURFACE_REJECTION,
                unsupported(
                    call,
                    "'$name' on a Char",
                    "neither target can answer it faithfully — a JS runtime and lua 5.1 carry no " +
                        "Unicode category or titlecase table, and an approximation would be wrong " +
                        "for exactly the characters the call exists to distinguish",
                ),
            )
            return
        }
        call.putUserData(CHAR_MEMBER, name)
    }

    /**
     * The rejection message for a String member spelling no target renders, or null when the call is
     * renderable. Name-level first, then the supplied parameters.
     */
    private fun rejectionFor(
        call: KtCallExpression,
        name: String,
    ): String? {
        if (name in STRING_UNRENDERABLE) {
            return unsupported(call, "'$name' on a String", reasonFor(name))
        }
        val unrendered = STRING_UNRENDERED_PARAMETERS[name] ?: return null
        val supplied = call.getUserData(ARGUMENT_SLOTS)?.map { it.parameter }.orEmpty()
        val offender = supplied.firstOrNull { it in unrendered } ?: return null
        return unsupported(call, "'$name(… $offender = …)'", reasonFor(offender))
    }

    /** Why a spelling is refused — the half of a rejection an author can act on. */
    private fun reasonFor(subject: String): String =
        when (subject) {
            "hashCode" ->
                "Kotlin's String hash is a specified 32-bit-wrapping accumulation, and lua 5.1 has " +
                    "neither bitwise operators nor an integer type to wrap — a hash that disagrees " +
                    "with Kotlin's is worse than none, since its only use is as a key"
            "format" ->
                "Java's format spec is not lua's string.format and is nothing at all in JS. Use " +
                    "string templates or explicit concatenation"
            "ignoreCase" ->
                "case-insensitive matching over a pattern has no lowering here — lowercase both " +
                    "sides explicitly if a case-insensitive comparison is what you want"
            "range", "indices" ->
                "an IntRange is not a value either target carries. The two-Int spelling of this " +
                    "member is lowered — pass `from` and `toExclusive`"
            else -> "no target renders it"
        }

    /**
     * Whether [call] is an ITERABLE op on a String receiver, and the shape its result must be put
     * back into.
     *
     * The RESULT SHAPE is read off the frontend's own answer for the call's type rather than from a
     * table of names: Kotlin's char-sequence overloads answer a String for `filter`/`take`/
     * `reversed`/`dropLastWhile`, a List<String> for `chunked`/`windowed`, and Chars or a scalar for
     * everything else. A name table would have to be kept in step with the stdlib by hand; the
     * frontend is never out of step.
     */
    private fun elementOpFor(
        call: KtCallExpression,
        name: String,
    ): ElementOp? {
        if (name !in KotlinMetadata.ITERABLE_FUNCTIONS && name !in ELEMENT_ACCESS_FUNCTIONS) return null
        if (name in STRING_OWN_LOWERINGS) return null
        // The PARAMETER has to be a char sequence too, not just the argument. `fold("")` passes a
        // String into a slot declared `R`, and exploding it turned the fold's SEED into a table of
        // characters that the accumulator could not concatenate. Both, because the parameter alone
        // would explode a `CharSequence`-declared slot handed something that is not one.
        val parameterTypes = KtoxAnalysis.parameterTypeFqns(call)
        val charSequenceArguments =
            call.valueArguments.withIndex()
                .filter { (index, argument) ->
                    argument.getArgumentExpression()
                        ?.let { KtoxAnalysis.typeFqnOf(it)?.trimEnd('?') } in CHAR_SEQUENCE_TYPES &&
                        parameterTypes.getOrNull(index)?.trimEnd('?') in CHAR_SEQUENCE_TYPES
                }
                .map { (index, _) -> index }
        return ElementOp(name, resultShapeOf(call, name), charSequenceArguments)
    }

    /**
     * Names that reach a String's CHARACTERS through the collection surface but whose STRING
     * overload both emitters already lower correctly — `s.contains("ab")` is a substring test, not a
     * search for one character, and `s.count()` is its length. Exploding these would be correct and
     * slower; leaving them alone keeps the output the shape #234 settled on.
     *
     * Note what is NOT here: `takeLastWhile`/`dropLastWhile` are in [KotlinMetadata.STRING_FUNCTIONS]
     * too, so they routed to the LIST helper and answered a table of characters where Kotlin answers
     * a String. On a String receiver the element-op rewrite wins.
     */
    private val STRING_OWN_LOWERINGS =
        setOf(
            "contains", "indexOf", "lastIndexOf", "isEmpty", "isNotEmpty", "isNullOrEmpty",
            "plus", "minus", "split", "replace", "ifEmpty", "orEmpty", "toString", "asIterable",
        )

    /** Element reads that are not Iterable ops but still index a String's characters. */
    private val ELEMENT_ACCESS_FUNCTIONS = setOf("getOrNull", "getOrElse", "withIndex")

    /**
     * The shape the result has to be put back into.
     *
     * TWO facts have to agree, and each one alone is wrong. The op must be one that builds its answer
     * out of the receiver's CHARACTERS — `"ab".fold("") { a, c -> a + c }` and `"ab".map { … }` also
     * answer a String and a List<String>, but they build them in the LAMBDA, so re-joining them would
     * be joining a string. And the frontend's answer for the call's type has to confirm it, because
     * `slice`/`filter` answer a String on a String receiver and a List on any other.
     */
    private fun resultShapeOf(
        call: KtCallExpression,
        name: String,
    ): ResultShape {
        val result = KtoxAnalysis.typeFqnOf(call)?.trimEnd('?') ?: return ResultShape.AS_IS
        return when {
            name in STRING_ANSWERING_OPS && result in CHAR_SEQUENCE_TYPES -> ResultShape.STRING
            name in CHARACTER_GROUPING_OPS &&
                KtoxAnalysis.typeArgumentFqns(call).singleOrNull()?.trimEnd('?') == "kotlin.String" ->
                ResultShape.STRING_LIST
            else -> ResultShape.AS_IS
        }
    }

    /**
     * The char-sequence ops whose answer IS the receiver's characters, re-joined — Kotlin's
     * `kotlin.text` overloads of these answer a String where the `kotlin.collections` ones answer a
     * List, and both targets answered the List.
     */
    private val STRING_ANSWERING_OPS =
        setOf(
            "filter", "filterNot", "filterIndexed", "take", "takeLast", "takeWhile", "takeLastWhile",
            "drop", "dropLast", "dropWhile", "dropLastWhile", "reversed", "slice", "onEach",
        )

    /** The ops that answer GROUPS of characters — a List<String> whose entries need re-joining. */
    private val CHARACTER_GROUPING_OPS = setOf("chunked", "windowed")

    /**
     * The parameters [call] supplies, as the frontend's argument mapping recorded them. Null when
     * resolution is unavailable (a lowering-SYNTHESIZED call was never analyzed) — callers must
     * treat that as "unknown" and not as "nothing supplied".
     */
    private fun argumentSlots(call: KtCallExpression): List<ArgumentSlot>? {
        val mapping = KtoxAnalysis.suppliedArguments(call) ?: return null
        val positions =
            call.valueArguments.withIndex().associate { (index, argument) -> argument to index }
        return mapping.map { (parameter, arguments) ->
            ArgumentSlot(parameter, arguments.mapNotNull { positions[it] })
        }
    }

    /** The house rejection: what was refused, where, and why — never a bare "unsupported". */
    private fun unsupported(
        element: KtExpression,
        subject: String,
        reason: String,
    ): String =
        "ktox: $subject has no lowering — `${element.text.take(120)}` at " +
            "${element.containingKtFile.name} line ${element.kotlinLine()}. $reason. Emitting it " +
            "anyway would compile clean and be wrong (or a missing method) the first time it runs."
}

/** The String/Char-surface rejection core stamped here, or null when the spelling is renderable. */
fun KtExpression.stringSurfaceRejection(): String? = getUserData(KtoxStringSurface.SURFACE_REJECTION)

/** The `Char` member core resolved for this call or read, or null when the receiver is not a Char. */
fun KtExpression.charMember(): String? = getUserData(KtoxStringSurface.CHAR_MEMBER)

/** The String-receiver collection op core resolved for this call, or null. */
fun KtCallExpression.stringElementOp(): KtoxStringSurface.ElementOp? =
    getUserData(KtoxStringSurface.ELEMENT_OP)

/** Whether core typed this call's receiver as a String/CharSequence. */
fun KtCallExpression.hasCharSequenceReceiver(): Boolean =
    getUserData(KtoxStringSurface.CHAR_SEQUENCE_RECEIVER) == true

/** The String member needing a regex engine or a printf formatter, as core resolved it. */
fun KtCallExpression.engineMember(): String? = getUserData(KtoxStringSurface.ENGINE_MEMBER)

/** Whether this call's receiver is the `Regex` and its argument the input, not the other way round. */
fun KtCallExpression.hasRegexReceiver(): Boolean =
    getUserData(KtoxStringSurface.REGEX_RECEIVER) == true

/**
 * Whether the call site supplied a value for stdlib parameter [parameter] — the question a
 * positional argument list cannot answer, and the one that tells `indexOf(x, 2)` from
 * `indexOf(x, ignoreCase = true)`.
 */
fun KtCallExpression.suppliesStdlibParameter(parameter: String): Boolean =
    getUserData(KtoxStringSurface.ARGUMENT_SLOTS)?.any { it.parameter == parameter } == true

/** The argument expression filling stdlib parameter [parameter], or null when it was left defaulted. */
fun KtCallExpression.stdlibArgument(parameter: String): KtExpression? =
    stdlibVarargArguments(parameter).singleOrNull()

/** Every argument expression filling stdlib (vararg) parameter [parameter], in source order. */
fun KtCallExpression.stdlibVarargArguments(parameter: String): List<KtExpression> {
    val slot =
        getUserData(KtoxStringSurface.ARGUMENT_SLOTS)?.firstOrNull { it.parameter == parameter }
            ?: return emptyList()
    val arguments = valueArguments
    return slot.argumentIndices.mapNotNull { arguments.getOrNull(it)?.getArgumentExpression() }
}
