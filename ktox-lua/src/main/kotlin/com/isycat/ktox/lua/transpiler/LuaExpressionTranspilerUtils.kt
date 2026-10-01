package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtoxLoweringPass
import com.isycat.ktox.core.KtoxResolution
import com.isycat.ktox.core.NullSafeChain
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.extractNullSafeChain
import com.isycat.ktox.core.destructuringLambdaArg
import com.isycat.ktox.core.hasDestructuringLambdaArg
import com.isycat.ktox.core.resultCanBeFalse
import com.isycat.ktox.core.isListConstructor
import com.isycat.ktox.core.isMapConstructor
import com.isycat.ktox.core.isScopeFunctionCall
import com.isycat.ktox.core.isStdlibEligibleCall
import com.isycat.ktox.core.kotlinLine
import com.isycat.ktox.core.resolveElementComparerClass
import com.isycat.ktox.core.resolveElementDeepEqualityHelper
import com.isycat.ktox.core.resolveKeyComparerClass
import com.isycat.ktox.core.resolveSelectorComparerClass
import com.isycat.ktox.core.resolvesToListType
import com.isycat.ktox.core.resolvesToMapType
import com.isycat.ktox.core.resolvesToSequenceType
import com.isycat.ktox.core.resolvesToSetType
import org.jetbrains.kotlin.psi.*

/**
 * Returns true when [expr] is (or contains) a `.asSequence()` call or a
 * sequence-constructor call (`sequenceOf`, `emptySequence`, `generateSequence`)
 * as part of a chain of ITERABLE_FUNCTIONS, meaning [expr] evaluates to a
 * [KtoxSequence].
 *
 * Used by [LuaExpressionTranspiler.transpileDotFallback] to decide whether to
 * emit method-call style (`seq:filter(fn)`) instead of the standalone wrapper
 * style (`ktox_filter(seq, fn)`).
 *
 * Example true cases:
 *   - `t.asSequence()`               → direct asSequence call
 *   - `t.asSequence().filter{…}`     → intermediate op on top of asSequence
 *   - `sequenceOf(1, 2, 3)`          → sequence constructor root
 *   - `generateSequence(0){it+1}`    → generate constructor root
 *   - `sequenceOf(1,2).filter{…}`    → intermediate op on top of constructor
 */
fun isInSequenceChain(expr: KtExpression): Boolean {
    // Core's answer first (SEQUENCE_VALUE): a Sequence a runtime class answers (`re.findAll(s)`) has no asSequence()
    // in its spelling, and its map / toList are the KtoxSequence's own methods.
    if (expr.getUserData(com.isycat.ktox.core.KtoxLoweringPass.SEQUENCE_VALUE) == true) return true
    var current: KtExpression = expr
    while (current is KtDotQualifiedExpression) {
        val selector = current.selectorExpression
        if (selector is KtCallExpression) {
            val name = (selector.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
            if (name == "asSequence") return true
            // Continue walking only through the LAZY ops — the ones that answer another Sequence.
            // Walking through ANY iterable name meant a TERMINAL's result was still classified as a
            // sequence, so `sequenceOf(1,2,3).toList().map { … }` emitted
            // `ktox_asSequence({1,2,3}):toList():map(fn)` — a colon call on the PLAIN TABLE toList
            // produced, `attempt to call a nil value (method 'map')` at first run. Same for
            // `.toSet().contains(…)` and `groupBy { }.mapValues { }`.
            if (name == null || name !in KotlinMetadata.SEQUENCE_LAZY_FUNCTIONS) return false
        } else {
            return false
        }
        current = current.receiverExpression
    }
    // Also check if the root of the chain is a standalone sequence constructor
    // (sequenceOf, emptySequence, generateSequence).
    if (current is KtCallExpression) {
        val name = (current.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
        return name in KotlinMetadata.SEQUENCE_CONSTRUCTORS
    }
    return false
}

/**
 * If [call] has exactly one argument that is a null-safe chain (possibly
 * wrapped in `?:`), return the chain; otherwise return null.
 */
fun singleArgNullSafeChain(call: KtCallExpression): NullSafeChain? {
    val args = call.valueArguments
    if (args.size != 1) return null
    return args[0].getArgumentExpression().extractNullSafeChain()
}

/**
 * Emit a `ktox_<name>(receiver, args)` call, handling the case where [args]
 * is empty to avoid an invalid trailing comma: `ktox_sum(t, )`.
 */
fun ktoxCall(
    name: String,
    receiver: String,
    args: String,
): String = if (args.isEmpty()) "ktox_$name($receiver)" else "ktox_$name($receiver, $args)"

/**
 * When [receiverExpr] is a `<map>.entries` property read, returns the map expression — consumers
 * that iterate (k, v) directly (destructuring for-loops, the mapXXX k,v-callback helpers) must
 * receive the MAP itself: feeding them the ktox_entries record ARRAY iterates indices/records
 * instead of keys/values, silently corrupting both loop variables.
 */
fun entriesReceiverBase(receiverExpr: KtExpression?): KtExpression? =
    (receiverExpr as? KtDotQualifiedExpression)
        ?.takeIf { (it.selectorExpression as? KtNameReferenceExpression)?.getReferencedName() == "entries" }
        ?.receiverExpression

/**
 * Whether a DESTRUCTURED collection-op lambda on [receiverExpr] takes the MAP (k, v)-callback
 * route. A receiver that POSITIVELY resolves to a List (e.g. `List<Pair<K, V>>`) destructures
 * its RECORD elements positionally instead — pairs() over its array part would bind k to
 * ARRAY INDICES and v to the record itself (pocket2 KTOX-ISSUES #91). Unresolvable receivers
 * keep the historic map default: chain intermediates (a map-routed `filter` result) resolve
 * to nothing statically but ARE map-represented at runtime.
 */
fun destructuredLambdaRoutesToMap(receiverExpr: KtExpression?): Boolean {
    if (receiverExpr == null) return true
    if (entriesReceiverBase(receiverExpr) != null) return true
    if (receiverExpr.resolvesToMapType()) return true
    // A SEQUENCE is never map-routed. "Not positively a list" caught it, so MAP_ENTRY_ROUTING
    // renamed the member and the rename was then used as the COLON METHOD on the sequence:
    // `sequenceOf(7,8).withIndex().map { (i, v) -> … }` emitted `:mapTransform(function(i, v) … end)`
    // and KtoxSequence has no mapTransform — `attempt to call a nil value`. The sequence takes the
    // one-element-callback path instead, where the destructured parameter unpacks positionally.
    if (isInSequenceChain(receiverExpr) || receiverExpr.resolvesToSequenceType()) return false
    return !receiverExpr.resolvesToListType()
}

/**
 * Whether [receiverExpr] is a chain intermediate that stays MAP-represented at runtime: a
 * map-routed destructured `filter` (`ktox_mapFilter` — the only map→map member of
 * MAP_ENTRY_ROUTING). Kotlin types its result as a collection of `Map.Entry`, so a following
 * NON-destructured entry op (`.map { it.key }`) must not iterate it as a record array — the
 * emitter wraps it in `ktox_entries(...)` first (pocket2 KTOX-ISSUES #91: the unwrapped
 * `ktox_map` over the hash-part map returned {} and every move list came back empty).
 */
fun emitsMapShapedIntermediate(receiverExpr: KtExpression?): Boolean {
    val dot = receiverExpr as? KtDotQualifiedExpression ?: return false
    val call = dot.selectorExpression as? KtCallExpression ?: return false
    val name = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
    if (name != "filter") return false
    if (!call.hasDestructuringLambdaArg) return false
    return destructuredLambdaRoutesToMap(dot.receiverExpression)
}

/**
 * Whether the elements a helper will iterate are `ktox_entries` RECORDS — `{key = k, value = v}` —
 * so a destructured lambda parameter over them reads `.key`/`.value` rather than `[1]`/`[2]`.
 *
 * Two different receivers produce them and they must not be confused with each other:
 *  - `map.entries` has ALREADY rendered as `ktox_entries(m)`; it needs no further materializing,
 *    and [emitsMapShapedIntermediate] answering true for it double-wrapped the receiver into
 *    `ktox_entries(ktox_entries(m))` — records of INDEX to record.
 *  - a map-routed `filter` intermediate is still a map at that point and IS materialized here.
 *
 * Indexing `[1]`/`[2]` into either record is nil, which is #219 one layer below where it was found.
 */
fun yieldsEntryRecords(receiverExpr: KtExpression?): Boolean =
    entriesReceiverBase(receiverExpr) != null || emitsMapShapedIntermediate(receiverExpr)

/**
 * The `ktox_` helpers that take the MAP ITSELF, so a map-typed receiver must NOT be materialized
 * into an entry array before they see it. Everything else walks `for i = 1, #t`, which is ZERO
 * iterations for a string-keyed table.
 *
 * `contains` belongs here because ktox_contains has a map-KEY branch, and `count` because
 * ktox_count carries a `pairs` fallback — but only in its NO-PREDICATE form, which is why
 * [mapReceiverIteratesEntries] asks about the callback separately.
 */
private val MAP_NATIVE_HELPERS: Set<String> =
    KotlinMetadata.MAP_FUNCTIONS +
        LuaExpressionTranspiler.MAP_ENTRY_ROUTING.values +
        setOf(
            "removeKey", "clear", "keys", "values", "entries", "contains",
            "mapSize", "mapPlus", "mapPlusPairs", "mapMinus", "pairsToMap",
            "toMutableMap", "toSortedMap", "toSortedMapWith", "orEmpty", "isNullOrEmpty",
            // Map algebra answers a MAP keyed the same way, so ktox_plus/ktox_minus take the map
            // itself — their map branches already exist. Materializing entries here would answer a
            // LIST of records where the caller indexes by key.
            "plus", "minus", "plusElement", "minusElement",
        )

/**
 * Whether an op on a MAP-typed receiver has to iterate that map's ENTRIES — i.e. the receiver must
 * be materialized as `ktox_entries(recv)` before the list-shaped helper sees it.
 *
 * Kotlin's iterable ops on a Map iterate `Map.Entry`. Lua's map is a table whose entries live in the
 * HASH part, so handing it straight to a helper that walks `for i = 1, #t` runs the loop zero times:
 * `m.forEach { … }` visited nothing, `m.filter { … }` answered an empty list where Kotlin answers a
 * 2-entry MAP, `m.toList()` answered 0 pairs, `m.maxByOrNull { … }` answered nil. No error in any of
 * them — the program just answers empty, which is the defect class that survives review.
 *
 * MAP_ENTRY_ROUTING already covered eight names, but only for a DESTRUCTURED lambda; the entry-lambda
 * and no-lambda spellings of the very same call fell through to the list helpers.
 */
fun mapReceiverIteratesEntries(
    receiverExpr: KtExpression?,
    effectiveName: String,
    hasCallback: Boolean,
): Boolean {
    if (receiverExpr?.resolvesToMapType() != true) return false
    if (effectiveName in MAP_NATIVE_HELPERS) return false
    // A scope function hands its lambda the MAP, and answers it: `m.also { it["c"] = 3 }` wrote to a list of entries.
    if (effectiveName in KotlinMetadata.SCOPE_FUNCTIONS) return false
    // `count()` no-arg is already correct on a map (the pairs fallback); `count { … }` is not.
    if (effectiveName == "count" && !hasCallback) return false
    // `isEmpty`/`isNotEmpty` test `next(m)`, which is the entry question already.
    if (effectiveName == "isEmpty" || effectiveName == "isNotEmpty") return false
    // `hashCode` sums key xor value over the MAP itself (ktox_hashCode reads its key sidecar); handed the entry
    // list it hashed a list of pairs.
    if (effectiveName == "hashCode") return false
    return true
}

/**
 * Routes `add` on a Set-typed receiver to the dedupe helper (`ktox_addUnique`) — Kotlin `Set.add`
 * must not append duplicates, but the plain array-backed `ktox_add` would — and `remove` on a
 * Map-typed receiver to the KEYED helper (`ktox_removeKey`): the array-backed `ktox_remove`
 * scans `#t` for an equal VALUE, which on a hash-part map is a silent no-op (pocket2
 * KTOX-ISSUES #54 — `MutableMap.remove(key)` never removed anything). All other names (and
 * unresolvable receivers, which keep list behaviour) pass through unchanged.
 */
fun setAwareHelperName(
    funcName: String,
    receiver: org.jetbrains.kotlin.psi.KtExpression?,
): String =
    when {
        // Through a type that does not say whether the collection is a list or a set, the value says
        // (core's EITHER_COLLECTION_TARGET).
        funcName == "add" && receiver?.getUserData(KtoxLoweringPass.EITHER_COLLECTION_TARGET) == true -> "addEither"
        funcName == "addAll" && receiver?.getUserData(KtoxLoweringPass.EITHER_COLLECTION_TARGET) == true -> "addAllEither"
        funcName == "add" && receiver?.resolvesToSetType() == true -> "addUnique"
        // A set is an array table at run time, so its hash (the SUM of its members, Kotlin's) cannot be told from a
        // list's (a 31-polynomial) by the value: the receiver's type decides.
        funcName == "hashCode" && receiver?.getUserData(KtoxLoweringPass.SET_TYPED_VALUE) == true -> "hashCodeSet"
        // Kotlin Set.addAll must not append duplicates either — the blind list append answered
        // size 3 for add(1) + addAll(listOf(1, 2)) where Kotlin answers 2, wrong even for scalars.
        funcName == "addAll" && receiver?.resolvesToSetType() == true -> "addAllUnique"
        funcName == "remove" && receiver?.resolvesToMapType() == true -> "removeKey"
        // `List<Pair<K, V>>.toMap()` is a DIFFERENT operation from `Map.toMap()`. ktox_toMap is a
        // shallow `pairs()` copy, which on a list of pairs copies the NUMERIC indices and answers
        // {[1]={"a",1}, …} — every lookup by key nil. Selecting by the receiver's type is the only
        // way: an empty list and an empty map are the same table at runtime, which is exactly why
        // ktox_mapPlus had to be split out of ktox_plus.
        funcName == "toMap" && receiver?.resolvesToListType() == true -> "pairsToMap"
        // A shallow copy IS Kotlin's toMutableMap contract, and the copy must be independent.
        funcName == "toMutableMap" -> "toMap"
        // `get` / `getOrElse` are declared on Map AND on List, so the NAME cannot decide the
        // lowering — the receiver does. Both were registered for maps only, and the getOrElse
        // consequence was the nastier of the two: ktox_getOrElse read the lua table at the RAW
        // 0-based key, so `listOf(3, 1, 2).getOrElse(0) { -1 }` answered the DEFAULT for a valid
        // index. Off by one for the whole list, and `getOrElse(9)` coincidentally agrees.
        // A map's `get` where core typed the receiver as a map (MAP_TYPED_VALUE); the checked index read otherwise.
        funcName == "get" && receiver?.getUserData(KtoxLoweringPass.MAP_TYPED_VALUE) != true && receiver?.resolvesToMapType() != true -> "get_index"
        funcName == "getOrElse" && receiver?.resolvesToListType() == true -> "getOrElseIndex"
        else -> funcName
    }

/**
 * The helpers whose optional TRAILING comparer decides ELEMENT equality, resolved from the
 * receiver — the lua consumption of [com.isycat.ktox.core.resolveElementComparerClass]. Every
 * name here scans with `==` and answered identity for a metatable-less wire value; the comparer
 * is the only face such a value can compare through. Omitted when the gate answers null, so an
 * ungated call stays byte-identical.
 */
private val ELEMENT_COMPARER_HELPERS =
    setOf(
        "hasBy", "containsAll", "indexOf", "lastIndexOf", "distinct", "toSet", "toHashSet", "toSortedSet",
        "toSortedSetWith", "toMutableSet", "union", "intersect", "subtract", "addUnique", "addAllUnique", "addEither",
        "addAllEither",
        "plusUnique", "remove", "removeAll", "retainAll", "minusElement", "minusAll",
    )

/**
 * The map-member helpers whose optional trailing comparer decides KEY equality, resolved from the
 * MAP receiver — [com.isycat.ktox.core.resolveKeyComparerClass]. Lua table indexing is raw
 * identity, so without the comparer every one of these missed a structurally-held record key.
 */
private val KEY_COMPARER_HELPERS =
    setOf(
        "get", "getValue", "put", "putIfAbsent", "containsKey", "getOrDefault", "getOrElse",
        "getOrPut", "removeKey", "removeKeys", "putPair", "putAll", "putAllPairs",
        "mapPlus", "mapPlusPairs", "mapMinus", "toMap", "toSortedMap", "toSortedMapWith",
    )

/**
 * The map BUILDERS, whose key comparer is named by the CALL's own RESULT type (the receiver types
 * as a list; the selector's key type is nameable nowhere else). Gated to the single-selector
 * spelling: with a second value-transform argument the appended comparer would land in its slot.
 */
private val RESULT_KEY_COMPARER_HELPERS = setOf("pairsToMap", "groupBy", "associateBy", "associateByValue", "associate", "associateWith")

/** The node whose type IS the call's result: the qualified parent for a selector, else the call. */
fun callResultNode(call: KtCallExpression): KtExpression =
    (call.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression == call } ?: call

/** The receiver expression of a call spelled as a qualified selector, or null for a bare call. */
private fun callReceiver(call: KtCallExpression): KtExpression? =
    (call.parent as? KtQualifiedExpression)
        ?.takeIf { it.selectorExpression == call }
        ?.receiverExpression

/**
 * Routes a member whose GATED lowering is a different helper. `contains` cannot thread a comparer
 * through ktox_contains — its third slot is already the string face's ignoreCase — so a gated
 * collection receiver takes ktox_hasBy and a gated map receiver the keyed ktox_containsKey.
 * Ungated calls keep their existing route untouched.
 */
fun comparerAwareHelperName(
    funcName: String,
    receiverExpr: KtExpression?,
    resolution: KtoxResolution?,
): String =
    when {
        funcName != "contains" || receiverExpr == null -> funcName
        receiverExpr.resolveKeyComparerClass(resolution) != null -> "containsKey"
        receiverExpr.resolveElementComparerClass(resolution) != null ||
            receiverExpr.resolveElementDeepEqualityHelper() != null -> "hasBy"
        else -> funcName
    }

/**
 * The comparer expression Kotlin's equality needs for [receiverExpr]'s ELEMENTS, or null when lua's
 * identity already agrees: the emitted class comparer (`P.__ktox_eq`) for a record element, the
 * runtime deep comparer for a collection-typed element (`listOf(listOf(1)).contains(listOf(1))`
 * is true in Kotlin and no class comparer can be named for it).
 */
fun elementComparerExpression(
    receiverExpr: KtExpression?,
    resolution: KtoxResolution?,
): String? =
    receiverExpr?.resolveElementComparerClass(resolution)?.let { "$it.__ktox_eq" }
        ?: receiverExpr?.resolveElementDeepEqualityHelper()?.let { "ktox_$it" }

/** The KEY-equality half of [elementComparerExpression], for a Map-typed [receiverExpr]. */
fun keyComparerExpression(
    receiverExpr: KtExpression?,
    resolution: KtoxResolution?,
): String? = receiverExpr?.resolveKeyComparerClass(resolution)?.let { "$it.__ktox_eq" }

/**
 * The value `copyOf(n)` pads an array with, which only the receiver's type knows: the element default core names for
 * a primitive array, and for an `Array<T>` — whose copy Kotlin pads with null — the null sentinel, since a lua table
 * cannot end in nil and keep its length. The pad used to be the runtime's default of 0 whatever the array held, so a
 * BooleanArray padded with 0. A receiver analysis cannot type is refused rather than padded with a guess.
 */
fun arrayPaddingArg(call: KtCallExpression): String {
    val type = callReceiver(call)?.let { com.isycat.ktox.core.KtoxAnalysis.expressionTypeText(it) }?.removeSuffix("?")
    return when {
        // `Array<T>`, and the bare `Array` an erased generic receiver reads as (the runtime's own `Array<T>.sliceArray`).
        type != null && (type.startsWith("Array<") || type == "Array") -> "ktox_null"
        type != null -> KotlinMetadata.SIZED_COLLECTION_FACTORIES[type]
        else -> null
    } ?: throw com.isycat.ktox.core.KtoxUnsupportedException(
        "ktox-lua: `copyOf` with a size on a receiver of no known array type (${type ?: "unanalyzed"}), so there is " +
            "no element default to pad with (${call.containingKtFile.name} line ${call.kotlinLine()}).",
    )
}

/**
 * The TRAILING argument the gated `ktox_` helper call named [helperName] carries, or null when it carries none — in
 * which case the argument is omitted and the emitted call stays byte-identical to the ungated form. Mostly a comparer,
 * for the helpers whose answer depends on Kotlin's `==`; for `copyOf` with a size, the value it pads with.
 */
fun helperComparerArg(
    call: KtCallExpression,
    helperName: String,
    resolution: KtoxResolution?,
): String? {
    val receiver = callReceiver(call)
    return when {
        helperName in ELEMENT_COMPARER_HELPERS -> elementComparerExpression(receiver, resolution)
        helperName in KEY_COMPARER_HELPERS -> keyComparerExpression(receiver, resolution)
        helperName in RESULT_KEY_COMPARER_HELPERS && call.valueArguments.size <= 1 ->
            keyComparerExpression(callResultNode(call), resolution)
        helperName == "distinctBy" && call.valueArguments.size <= 1 ->
            call.resolveSelectorComparerClass(resolution)?.let { "$it.__ktox_eq" }
        // ktox_minus serves both container shapes; the emitter picks the comparer the same way the
        // helper picks its branch — by the receiver's static kind.
        helperName == "minus" ->
            keyComparerExpression(receiver, resolution) ?: elementComparerExpression(receiver, resolution)
        helperName == "copyOf" && call.valueArguments.size == 1 -> arrayPaddingArg(call)
        else -> null
    }
}

/** [args] with the gated comparer for [helperName] appended, when the gates name one. */
fun LuaExpressionTranspiler.withComparerArg(
    call: KtCallExpression,
    helperName: String,
    args: String,
): String {
    val eq = helperComparerArg(call, helperName, resolution()) ?: return args
    return if (args.isEmpty()) eq else "$args, $eq"
}

/**
 * A block lua runs inside a pcall CLOSURE: a try's body, and — so that finally runs before anything
 * leaves one — the catch body of a try that has a finally.
 */
fun KtBlockExpression.isPcallRegion(): Boolean {
    val holder = parent
    if (holder is KtTryExpression) return holder.tryBlock === this
    val clause = holder as? org.jetbrains.kotlin.psi.KtCatchClause ?: return false
    return (clause.parent as? KtTryExpression)?.finallyBlock != null
}

/**
 * The NEAREST enclosing pcall region ([isPcallRegion]) this element sits in — crossing no
 * function/lambda boundary — or null. A `return` lexically inside one executes inside a pcall
 * CLOSURE, so it needs the wrap/re-raise protocol (KTOX-ISSUES #17).
 */
fun org.jetbrains.kotlin.com.intellij.psi.PsiElement.nearestPcallTryBlock(): KtBlockExpression? {
    var current: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = parent
    while (current != null) {
        when {
            current is KtNamedFunction || current is KtLambdaExpression -> return null
            current is KtBlockExpression && current.isPcallRegion() -> return current
        }
        current = current.parent
    }
    return null
}

/**
 * Whether any `return` lexically inside [KtTryExpression.tryBlock] (crossing no function/lambda
 * boundary) will execute inside this try's pcall closure — i.e. the emission needs the
 * return-propagation epilogue.
 */
fun KtTryExpression.bodyPropagatesReturn(): Boolean = tryBlock.holdsReturn()

/** Whether a `return` lies under this expression, crossing no function or lambda boundary. */
fun KtExpression.holdsReturn(): Boolean {
    val root = this
    return org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
        .findChildrenOfType(root, KtReturnExpression::class.java)
        .any { ret ->
            var cur: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = ret.parent
            while (cur != null && cur !== root) {
                if (cur is KtNamedFunction || cur is KtLambdaExpression) return@any false
                cur = cur.parent
            }
            cur === root
        }
}

/**
 * The try-body blocks a `break` / `continue` leaves on its way to its loop, innermost first. Each is a
 * pcall CLOSURE that a plain `break` or `goto` cannot leave, so the jump travels out as a marker the
 * try's epilogue performs. Empty when no try body lies between the jump and its loop — and when a
 * function, a lambda, or an `if`/`when`/`try` in expression position does: those closures are not
 * crossed this way.
 */
fun org.jetbrains.kotlin.psi.KtExpressionWithLabel.tryBlocksLeftForLoop(): List<KtBlockExpression> {
    val outer = getUserData(com.isycat.ktox.core.KtoxLoweringPass.OUTER_LOOP_JUMP)
    val crossed = mutableListOf<KtBlockExpression>()
    var current: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = parent
    while (current != null) {
        when (current) {
            is KtNamedFunction, is KtLambdaExpression -> return emptyList()
            is org.jetbrains.kotlin.psi.KtLoopExpression -> {
                val body = current.body
                val holdsJump =
                    body != null && org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.isAncestor(body, this, false)
                val named = outer == null || current.getUserData(com.isycat.ktox.core.KtoxLoweringPass.LOOP_JUMP_TARGET)?.id == outer
                if (holdsJump && named) return crossed
            }
            is org.jetbrains.kotlin.psi.KtIfExpression, is org.jetbrains.kotlin.psi.KtWhenExpression, is KtTryExpression -> {
                val holder = current.parent
                if (holder !is KtBlockExpression &&
                    holder !is org.jetbrains.kotlin.psi.KtContainerNodeForControlStructureBody &&
                    holder !is org.jetbrains.kotlin.psi.KtWhenEntry
                ) {
                    return emptyList()
                }
            }
            is KtBlockExpression -> if (current.isPcallRegion()) crossed.add(current)
        }
        current = current.parent
    }
    return emptyList()
}

/**
 * [rendered] made safe to hang a `:method()` / `.field` off, parenthesising it when lua's grammar
 * will not accept it bare.
 *
 * Lua only allows a member access on a PREFIX EXPRESSION — a name, an index, a call, or a
 * parenthesised expression. A literal and an operator expression are neither, so `"abc":get(1)` and
 * `"a" .. "b":x()` are not "a nil method at runtime", they are LOAD-TIME SYNTAX ERRORS that take the
 * whole emitted module down (and the second one silently binds the colon to the LAST operand when it
 * does parse). Five String probes emitted exactly that (KTOX-ISSUES #235).
 *
 * Parenthesised only where needed: wrapping every receiver would be valid lua but would churn the
 * output of every existing chain.
 */
fun luaPrefixExpression(rendered: String): String =
    if (isLuaPrefixExpression(rendered)) rendered else "($rendered)"

/**
 * Whether [rendered] is already a lua prefix expression: it neither starts with a literal/constructor
 * nor carries a binary operator at bracket depth 0.
 */
private fun isLuaPrefixExpression(rendered: String): Boolean {
    val text = rendered.trim()
    if (text.isEmpty()) return true
    if (text.first().let { it == '"' || it == '\'' || it == '{' || it.isDigit() || it == '-' }) return false
    if (text.startsWith("[[") || text.startsWith("function")) return false
    return !hasOperatorAtDepthZero(text, LUA_BINARY_OPERATORS)
}

/**
 * [rendered] made safe as an operand of `..`, parenthesised when it carries an operator at bracket depth 0 that binds
 * looser than `..` does: `and`, `or` or a comparison.
 *
 * A safe call on a local renders as `m and m.v`, so `"x" + m?.v + "y"` emitted `"x" .. m and m.v .. "y"`, which Lua
 * reads as `("x" .. m) and (m.v .. "y")`: an error for a table receiver, and for a String receiver
 * (`"x" + s?.length`) the bare length, silently. Every other operand is left exactly as rendered.
 */
fun luaConcatOperand(rendered: String): String =
    if (hasOperatorAtDepthZero(rendered.trim(), LUA_LOOSER_THAN_CONCAT)) "($rendered)" else rendered

/** Whether [text] carries one of [operators] as a token at bracket depth 0, outside any string literal. */
private fun hasOperatorAtDepthZero(
    text: String,
    operators: Set<String>,
): Boolean {
    var depth = 0
    var quote: Char? = null
    var index = 0
    while (index < text.length) {
        val c = text[index]
        when {
            quote != null -> {
                if (c == '\\') index++ else if (c == quote) quote = null
            }
            c == '"' || c == '\'' -> quote = c
            c == '(' || c == '[' || c == '{' -> depth++
            c == ')' || c == ']' || c == '}' -> depth--
            depth == 0 && c == ' ' -> {
                // An operator at depth 0 is always surrounded by spaces in this emitter's output, so a
                // space-delimited token scan is enough to find one — and cannot mistake the `-` of a
                // negative literal or the `.` of a field access for one.
                val token = text.drop(index + 1).takeWhile { it != ' ' }
                if (token in operators) return true
            }
        }
        index++
    }
    return false
}

/** The operator tokens this emitter puts at depth 0 between operands. */
private val LUA_BINARY_OPERATORS =
    setOf("..", "+", "-", "*", "/", "%", "^", "==", "~=", "<", ">", "<=", ">=", "and", "or")

/** The binary operators Lua binds looser than `..`. */
private val LUA_LOOSER_THAN_CONCAT = setOf("==", "~=", "<", ">", "<=", ">=", "and", "or")

/** A clean lua identifier: letters/digits/underscore, not starting with a digit. */
fun String.isCleanLuaIdentifierName(): Boolean =
    isNotEmpty() && (first().isLetter() || first() == '_') && all { it.isLetterOrDigit() || it == '_' }

/**
 * Renders `owner.member`, bracket-quoting member names that are not clean lua identifiers —
 * a backtick Kotlin name like `` `5` `` emitted `Object.5`, a lua syntax error
 * (KTOX-ISSUES #13).
 */
fun luaMemberRef(
    owner: String,
    member: String,
): String =
    luaDot(luaPrefixExpression(owner), member)

/**
 * Every `ktox_*` helper ktox-lib.lua actually DEFINES, read from the resource this emitter ships.
 *
 * Both spellings count: `function ktox_x(…)` and the top-level aliases (`ktox_toLong = ktox_toInt`).
 * Column 0 is required for the alias form so a local assignment inside a helper body cannot pass for
 * a definition.
 */
private val ktoxLibHelpers: Set<String> by lazy {
    val source =
        checkNotNull(KotlinMetadata::class.java.getResource("/ktox-lib.lua")) {
            "ktox-lib.lua is not on the classpath — the lua emitter cannot know what it may route to"
        }.readText()
    Regex("""^(?:function\s+(ktox_[A-Za-z0-9_]+)|(ktox_[A-Za-z0-9_]+)\s*=)""", RegexOption.MULTILINE)
        .findAll(source)
        .map { it.groupValues[1].ifEmpty { it.groupValues[2] } }
        .toSet()
}

/**
 * True when [name] should be routed through a `ktox_<name>` helper — which means the LIBRARY DEFINES
 * `ktox_<name>`, not merely that some registry in core lists the name.
 *
 * The registry answer was the bug (KTOX-ISSUES #235). Every name added to
 * [KotlinMetadata.STRING_FUNCTIONS] was routed to a helper AND — because
 * [LuaExpressionTranspiler.rejectUnloweredCollectionMember] trusts this predicate — exempted from the
 * unlowered-member guard. Fifteen of those helpers did not exist, so the emitter cheerfully called a
 * nil global and the guard that exists to catch exactly that stayed silent; pocket2 shipped a
 * `ktox_replaceFirstChar` call into its addon tree on the strength of it. Asking the resource makes
 * the two answers the same answer.
 */
fun isKtoxLibFunction(name: String): Boolean =
    (
        name in KotlinMetadata.SCOPE_FUNCTIONS ||
            name in KotlinMetadata.ITERABLE_FUNCTIONS ||
            name in KotlinMetadata.MUTABLE_COLLECTION_FUNCTIONS ||
            name in KotlinMetadata.MAP_FUNCTIONS ||
            name in KotlinMetadata.STRING_FUNCTIONS
    ) &&
        "ktox_$name" in ktoxLibHelpers

/** Whether ktox-lib.lua defines `ktox_<name>` — the routing question, asked directly. */
fun ktoxLibDefines(name: String): Boolean = "ktox_$name" in ktoxLibHelpers

fun LuaExpressionTranspiler.transpileIfExpression(
    e: KtIfExpression,
    context: TranspilerContext,
): String {
    val cond = transpileExpression(e.condition, context)
    // The `cond and a or b` ternary is only SOUND when `a` can never evaluate to nil/false —
    // otherwise `b` runs instead of (or in addition to, for multi-statement IIFE branches) `a`.
    // pocket2 #80: a forEach-tail if/else emitted as and/or ran BOTH board-seeding branches.
    //
    // ...and only when both branches ARE a single expression. A multi-statement block has no
    // inline form in lua, and splicing one in emitted its tail as a bare statement with no
    // `return` — invalid lua outright (pocket2 #192). The THEN branch was already excluded by
    // isAlwaysTruthyResult, whose whitelist no block of several statements can satisfy; the
    // ELSE branch reached the splice unchecked, which is the half that broke.
    if (e.then.isAlwaysTruthyResult() &&
        e.then.isSingleExpressionBranch() &&
        e.`else`.isSingleExpressionBranch()
    ) {
        val then = singleExpression(e.then, context)
        val els = singleExpression(e.`else`, context)
        // The CONDITION has to survive the splice too: lua binds `and` tighter than `or`, so a
        // disjunctive condition loses its first operand and the expression returns a boolean (#181).
        return "(${parenthesizeOrChain(cond)} and $then or $els)"
    }
    // General form: a closure with the STATEMENT if inside; each branch returns its value,
    // so exactly one branch executes and nil/false results survive.
    val writer = getTranspilerWriter()
    val outerIndent = writer.indentOf(writer.currentIndent)
    writer.indent()
    val ifIndent = writer.indentOf(writer.currentIndent)
    writer.indent()
    val thenBody =
        e.then?.let { ifExpressionBranchBody(it, context) }
            ?: "${writer.indentOf(writer.currentIndent)}return nil"
    val elseBody = e.`else`?.let { ifExpressionBranchBody(it, context) }
    writer.dedent()
    writer.dedent()
    return buildString {
        append("(function()\n")
        append(ifIndent).append("if ").append(cond).append(" then\n")
        append(thenBody).append('\n')
        if (elseBody != null) {
            append(ifIndent).append("else\n")
            append(elseBody).append('\n')
        }
        append(ifIndent).append("end\n")
        append(outerIndent).append("end)()")
    }
}

/**
 * Renders one branch of an expression-position if for the closure form: a block transpiles
 * with implicit-return semantics (only the tail value is returned); a bare expression IS the
 * branch's return value.
 */
private fun LuaExpressionTranspiler.ifExpressionBranchBody(
    branch: KtExpression,
    context: TranspilerContext,
): String {
    if (branch is KtBlockExpression) return transpileBody(branch, context)
    val writer = getTranspilerWriter()
    return "${writer.indentOf(writer.currentIndent)}return ${asExpression(branch, context)}"
}

/**
 * True when [this] branch IS one expression, and so can be spliced into the compact ternary.
 *
 * A block of several statements cannot be: lua has no comma operator, so the branch has to
 * become a closure body with an explicit return — which is precisely what the general form
 * does, and why an unsplicable branch must fall through to it rather than be inlined.
 */
private fun KtExpression?.isSingleExpressionBranch(): Boolean =
    this !is KtBlockExpression || statements.size == 1

/**
 * True when [this] branch's RESULT can never be nil/false at runtime — the compact and/or
 * ternary is sound only then. The frontend's answer first (core's VALUE_NEVER_NULL_OR_FALSE: a type neither nullable
 * nor Boolean), then the syntactic whitelist for a node it did not type: truthy literals, string templates, and
 * list/map constructions (tables are always truthy). Everything else takes the closure.
 */
private fun KtExpression?.isAlwaysTruthyResult(): Boolean {
    val e = if (this is KtBlockExpression && statements.size == 1) statements[0] else this
    if (e?.getUserData(KtoxLoweringPass.VALUE_NEVER_NULL_OR_FALSE) == true) return true
    return when (e) {
        is KtConstantExpression -> e.text != "null" && e.text != "false"
        is KtStringTemplateExpression -> true
        is KtCallExpression -> e.isListConstructor || e.isMapConstructor
        else -> false
    }
}

fun LuaExpressionTranspiler.singleExpression(
    e: KtExpression?,
    context: TranspilerContext,
): String {
    if (e == null) return "nil"
    if (e is KtBlockExpression) {
        val statement = e.statements
        if (statement.size == 1) return transpileExpression(statement[0], context)
    }
    return transpileExpression(e, context)
}

fun LuaExpressionTranspiler.transpileExpression(
    e: KtExpression?,
    context: TranspilerContext,
): String = asExpression(e, context)

/**
 * Guards one temp-chain step: [call] (a call or a read) runs only when [prev] is non-nil.
 *
 * A step whose result core found can be `false` routes through the false-preserving helper — the
 * compact `and`/`or` idiom degrades a `false` result to `nil`, which is the same silent-wrong-value
 * failure the flat safe fallback already avoids this way.
 */
private fun guardStep(
    prev: String,
    call: String,
    step: KtExpression,
): String =
    if (step.resultCanBeFalse()) {
        "ktox_safe_result($prev, function() return $call end)"
    } else {
        "($prev ~= nil) and $call or nil"
    }

/**
 * One SCOPE FUNCTION step of a temp chain (`x?.apply { … } ?: y`), or null when [step] is not
 * one.
 *
 * The direct path and the statement path each rebind the lambda's receiver — `apply`/`run` bind
 * it as `self`, `let`/`also` pass it as the argument. This path had no branch at all, so the
 * generic fallback emitted `__t0:apply(function() … end)`: a nil METHOD on the value, with the
 * body's `self` still bound to whatever enclosed it (#215).
 */
private fun LuaExpressionTranspiler.scopeFunctionStep(
    step: KtCallExpression,
    prev: String,
    context: TranspilerContext,
): String? {
    val name =
        when {
            step.isScopeFunctionCall("apply") -> "apply"
            step.isScopeFunctionCall("run") -> "run"
            else -> return null
        }
    val lambda =
        step.lambdaArguments.firstOrNull()?.getLambdaExpression()
            ?: step.valueArguments.firstOrNull()?.getArgumentExpression() as? KtLambdaExpression
            ?: return null
    val writer = getTranspilerWriter()
    val outerIndent = writer.indentOf(writer.currentIndent)
    writer.indent()
    val body = transpileBody(lambda.bodyExpression, context)
    writer.dedent()
    // `apply`/`also` hand the receiver back; `run`/`let` hand the lambda's result back. The
    // receiver is bound the way each one binds it: `self` for the receiver-scoped pair, the
    // declared (or implicit `it`) parameter for the argument-scoped pair.
    return when (name) {
        "apply" -> "ktox_apply($prev, function(self)\n$body\n${outerIndent}end)"
        "run" -> "(function(self)\n$body\n${outerIndent}end)($prev)"
        // `let`/`also`/`takeIf`/`takeUnless` pass the receiver as an ARGUMENT, which the lib
        // helpers below already render correctly (`ktox_let(__t0, function(it) … end)`) — only
        // the RECEIVER-scoped pair had no branch, so only they are claimed here.
        else -> null
    }
}

/**
 * Emit the `do...end` block for a null-safe chain, calling [onFinalVar]
 * with the name of the last `__tN` local so the caller can emit the
 * assignment or call.
 */
fun LuaExpressionTranspiler.emitNullSafeBlock(
    chain: NullSafeChain,
    context: TranspilerContext,
    onFinalVar: (String) -> Unit,
) {
    val writer = getTranspilerWriter()
    writer.beginBlock("do")
    writer.line("local __t0 = ${transpileExpression(chain.root, context)}")
    for ((i, step) in chain.steps.withIndex()) {
        val prev = "__t$i"
        val next = "__t${i + 1}"
        val stepLua =
            when (step) {
                is KtCallExpression -> {
                    val name =
                        (step.calleeExpression as? KtNameReferenceExpression)
                            ?.getReferencedName() ?: transpileExpression(step.calleeExpression, context)
                    // For the first step the receiver is the chain root, whose type we can resolve, so
                    // an ambiguous mutator on a user class / unknown type stays a method call. Deeper
                    // steps act on a prior result we can't type, so keep the collection-helper default.
                    val routeToHelper = if (i == 0) routesToCollectionHelper(chain.root, name) else true
                    // Map (k, v) routing only for map-shaped receivers; a first-step receiver that
                    // POSITIVELY resolves to a List unpacks its records positionally instead (#91).
                    // Deeper steps keep the historic map default (their type is unresolvable). The
                    // stamp must land BEFORE transpileArgs emits the lambda.
                    val entryRouted =
                        LuaExpressionTranspiler.MAP_ENTRY_ROUTING[name]?.takeIf {
                            step.hasDestructuringLambdaArg &&
                                (i > 0 || destructuredLambdaRoutesToMap(chain.root))
                        }
                    // Only the first step can be list-routed (deeper steps default to map);
                    // its receiver is the chain root. A map-represented root needs its entry
                    // records materialized, and the lambda unpacks NAMED records then.
                    val rootIsMapShaped = i == 0 && yieldsEntryRecords(chain.root)
                    // Not a (k, v) helper → the callback gets ONE element, so a destructured
                    // parameter unpacks it rather than splitting into positional params (#219).
                    if ((entryRouted ?: name) !in LuaExpressionTranspiler.TWO_ARG_CALLBACK_HELPERS) {
                        val stamp =
                            if (rootIsMapShaped) {
                                LuaExpressionTranspiler.ENTRY_RECORD_DESTRUCTURED_LAMBDA
                            } else {
                                LuaExpressionTranspiler.LIST_DESTRUCTURED_LAMBDA
                            }
                        step.destructuringLambdaArg?.putUserData(stamp, true)
                    }
                    // The extension ROUTING decision, taken from the SOURCE receiver's type by the
                    // same renderer the direct and flat-safe paths use — never from `prev`, an
                    // untypeable temp. Decided before the arguments are rendered; it does not
                    // render them.
                    val extensionName =
                        (step.parent as? KtQualifiedExpression)?.let { extensionSelectorName(it, step) }
                    val coerceOp = step.getUserData(KtoxLoweringPass.COERCE_LOWERING)
                    // Rendered BEFORE the arguments: a receiver-scoped lambda is not an argument
                    // at all, and transpiling it twice would double whatever its body hoists.
                    val scopeLua = scopeFunctionStep(step, prev, context)
                    val args = if (scopeLua != null) "" else transpileArgs(step, context)
                    val groupingOp = step.getUserData(com.isycat.ktox.core.KtoxGrouping.GROUPING_OP)
                    if (scopeLua != null) {
                        guardStep(prev, scopeLua, step)
                    } else if (groupingOp != null) {
                        // A Grouping operation: its own helper, ahead of the collection helpers that share its names.
                        guardStep(prev, groupingCall(groupingOp, prev, step, args), step)
                    } else if (isKtoxLibFunction(name) && step.isStdlibEligibleCall() && routeToHelper) {
                        // Set/Map-aware naming, on exactly `routeToHelper`'s terms and through the
                        // same renderer the direct and flat-safe paths use: the FIRST step's
                        // receiver is the chain root, whose type resolves, so `remove` on a Map is
                        // still the KEYED helper here. Without it a temp chain reached the
                        // array-backed `ktox_remove`, which scans for an equal VALUE and is a
                        // silent no-op on a map (pocket2 KTOX-ISSUES #203). Deeper steps act on an
                        // untypeable temp and keep the collection default.
                        // Every step routes by its ORIGINAL receiver, which the frontend typed even where the emitted
                        // temp is untypeable: `m?.groupValues?.get(1)` on a List reached the MAP helper at the raw key.
                        val stepReceiver =
                            if (i == 0) chain.root else (step.parent as? org.jetbrains.kotlin.psi.KtQualifiedExpression)?.receiverExpression
                        val effectiveName =
                            entryRouted ?: comparerAwareHelperName(
                                setAwareHelperName(name, stepReceiver),
                                stepReceiver,
                                resolution(),
                            )
                        val effectivePrev =
                            if (entryRouted == null && rootIsMapShaped) "ktox_entries($prev)" else prev
                        // The gated trailing comparer, appended without re-rendering the already
                        // transpiled arguments (a second transpileArgs would double-hoist).
                        val gatedArgs =
                            helperComparerArg(step, effectiveName, resolution())
                                ?.let { if (args.isEmpty()) it else "$args, $it" }
                                ?: args
                        guardStep(prev, ktoxCall(effectiveName, effectivePrev, gatedArgs), step)
                    } else if (name == "toString" && args.isEmpty() && step.isStdlibEligibleCall()) {
                        "($prev ~= nil) and ktox_tostring($prev) or nil"
                    } else if (coerceOp != null) {
                        // The numeric coercion family, from the SAME core stamp the direct and
                        // flat-safe paths read. This ladder's catch-all is where
                        // `__t1:coerceAtLeast(1)` was born — indexing a lua number, and the shape
                        // #238 was reported in.
                        guardStep(prev, "ktox_math.$coerceOp($prev, $args)", step)
                    } else if (step.getUserData(KtoxLoweringPass.FUNCTION_VALUE_INVOKE) == true) {
                        // Explicit `?.invoke()` on a FUNCTION VALUE (#153/#158): the prior temp
                        // IS the function — a `:invoke()` method call is a nil method at runtime.
                        guardStep(prev, "$prev($args)", step)
                    } else if (extensionName != null) {
                        // Same renderer the direct and flat-safe calls use: an extension FUNCTION in
                        // a temp chain must keep its emitted FREE face, not degrade to a method call
                        // on the temp (#184 — the FUNCTION half of #173's property fix). Ordered
                        // after the stdlib branches exactly as the flat path orders them.
                        guardStep(prev, freeExtensionCall(extensionName, prev, args), step)
                    } else if (step.getUserData(KtoxLoweringPass.FREE_FUNCTION_CALL) == true ||
                        (step.parent as? KtExpression)?.getUserData(KtoxLoweringPass.FREE_FUNCTION_CALL) == true
                    ) {
                        // A FREE-face read (#86/#151) lowered to `Name()` — the stamp lives on the
                        // QUALIFIED node (the step's parent), and the temp is the ARGUMENT, not a
                        // method receiver: the colon form is a nil method at runtime (#169).
                        val callArgs = if (args.isEmpty()) prev else "$prev, $args"
                        guardStep(prev, "$name($callArgs)", step)
                    } else if (step.getUserData(KtoxLoweringPass.FUNCTION_PROPERTY_CALL) == true) {
                        // A function-typed PROPERTY invocation: the colon form would inject the temp
                        // as the stored lambda's first argument (KTOX-ISSUES #11).
                        guardStep(prev, "${luaDot(prev, name)}($args)", step)
                    } else if (name in fileTranspiler?.extensionFreeFaceNames.orEmpty()) {
                        // A FREE face reached the chain already renamed — a `var` extension
                        // property's SETTER does, because `x?.prop = v` lowers to a chain step.
                        // The name lives in the module, never on the temp: the colon form is a nil
                        // method at runtime, which is what silently swallowed every `?.level = 1`.
                        val callArgs = if (args.isEmpty()) prev else "$prev, $args"
                        guardStep(prev, "$name($callArgs)", step)
                    } else {
                        guardStep(prev, "$prev:$name($args)", step)
                    }
                }

                is KtNameReferenceExpression -> {
                    // Same renderer the direct read uses: an extension property in a temp chain
                    // must keep its free/method face, not degrade to a raw field read (#173).
                    val qualified = step.parent as? KtQualifiedExpression
                    val read =
                        if (qualified != null) {
                            renderChainPropertyRead(qualified, step, prev)
                        } else {
                            luaDot(prev, step.getReferencedName())
                        }
                    guardStep(prev, read, step)
                }

                else -> {
                    guardStep(prev, "$prev.${transpileExpression(step, context)}", step)
                }
            }
        writer.line("local $next = $stepLua")
    }
    val finalVar = "__t${chain.steps.size}"
    onFinalVar(finalVar)
    writer.endBlock()
}

/**
 * The Lua spelling of a parameter SLOT the lua emitter names itself: a constructor's `val`/`var` parameter, which
 * declares a property and so keeps its Kotlin name in the tree. [declaration] is the parameter, or any node in its
 * file.
 *
 * A parameter named `self` collides with Lua's implicit method receiver inside `:new()` (the emitted instance local)
 * and method bodies (#106), and a reserved word (`end`, `then`) cannot name a parameter at all, so the slot is spelled
 * `name_`, or `name__` and so on when the file already uses `name_`: the slot would shadow a top-level `end_` the
 * class body reads, or share its name with a sibling parameter `end_`. That is the spelling core gives a renamed local
 * (KtoxLoweringPass.renameSelfCollisions). Field names are untouched (`self.self = self_` stays a `self` field). Every
 * other name is returned unchanged.
 */
internal fun luaSafeLocalName(
    name: String,
    declaration: org.jetbrains.kotlin.com.intellij.psi.PsiElement,
): String {
    if (name != "self" && name !in LUA_KEYWORDS) return name
    val used = namesSpelledIn(declaration.containingFile as? KtFile ?: return "${name}_")
    var candidate = name + "_"
    while (candidate in used) candidate += "_"
    return candidate
}

/** Every declaration and reference name [file] spells, remembered while the file is unchanged. */
private fun namesSpelledIn(file: KtFile): Set<String> =
    synchronized(spelledNames) {
        spelledNames[file]?.takeIf { it.first == file.modificationStamp }?.second
            ?: buildSet {
                org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                    .findChildrenOfType(file, KtNamedDeclaration::class.java)
                    .mapNotNullTo(this) { it.name }
                org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                    .findChildrenOfType(file, KtSimpleNameExpression::class.java)
                    .mapTo(this) { it.getReferencedName() }
            }.also { spelledNames[file] = file.modificationStamp to it }
    }

private val spelledNames = java.util.WeakHashMap<KtFile, Pair<Long, Set<String>>>()

/**
 * `owner.member`, or `owner["member"]` where [member] cannot follow a dot in Lua — a reserved word (`end`, `then`)
 * or a name that is no clean identifier. Kotlin allows both as member names, and their declarations are written in
 * the bracket form, so every reference has to be too: `O.end(1)` is a syntax error the whole file dies of at load.
 * [owner] is left exactly as given.
 */
fun luaDot(
    owner: String,
    member: String,
): String = if (member.isCleanLuaIdentifierName() && member !in LUA_KEYWORDS) "$owner.$member" else "$owner[\"$member\"]"

/** Lua's reserved words: a Kotlin member may be named any of them (`or`, `then`, `end`). */
val LUA_KEYWORDS: Set<String> =
    setOf(
        "and", "break", "do", "else", "elseif", "end", "false", "for", "function", "goto", "if", "in",
        "local", "nil", "not", "or", "repeat", "return", "then", "true", "until", "while",
    )

private val LUA_PLAIN_NAME = Regex("^[A-Za-z_][A-Za-z0-9_]*$")

/**
 * A member-function definition header for [name] on [owner]: the `function Owner:name(...)`
 * shorthand where Lua's grammar allows it, the bracket assignment where the name is a reserved
 * word (`function Row:or(` is a syntax error; `Row["or"] = function(self, ...)` is the same
 * method). [separator] ":" binds `self`, "." (a static owner) does not.
 */
fun luaMethodHeader(
    owner: String,
    separator: String,
    name: String,
    params: String,
): String =
    if (name !in LUA_KEYWORDS) {
        "function $owner$separator$name($params)"
    } else {
        val selfParam = if (separator == ":") (if (params.isEmpty()) "self" else "self, $params") else params
        "$owner[\"$name\"] = function($selfParam)"
    }

/**
 * The colon call of member [name] on [receiver] with [args] — `recv:name(args)` — or, for a
 * reserved-word name Lua cannot spell after the colon, the same dispatch through an index:
 * `recv["or"](recv, args)`, the receiver bound ONCE through a parameter when it is more than
 * a plain name (an expression must not evaluate twice).
 */
fun luaMethodCall(
    receiver: String,
    name: String,
    args: String,
): String {
    if (name !in LUA_KEYWORDS) return if (args.isEmpty()) "$receiver:$name()" else "$receiver:$name($args)"
    val rest = if (args.isEmpty()) "" else ", $args"
    if (LUA_PLAIN_NAME.matches(receiver)) return "$receiver[\"$name\"]($receiver$rest)"
    return "(function(__r) return __r[\"$name\"](__r$rest) end)($receiver)"
}
