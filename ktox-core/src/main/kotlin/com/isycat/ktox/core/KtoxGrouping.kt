package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression

/**
 * The operations on a Kotlin `Grouping`, the answer of `groupingBy`, classified by the receiver's TYPE. Their names are
 * the Iterable ops' names (`fold`, `reduce`), so a name registry sent `groupingBy { }.fold(0) { … }` to the LIST fold
 * over the grouping, and `eachCount` and `aggregate` to methods nothing defines.
 *
 * Every one of them is Kotlin's `aggregateTo` with its own operation, into a fresh map or into the destination the call
 * names. Core stamps which one; the emitters render the runtime helper of that name.
 */
object KtoxGrouping {
    /** A Grouping operation: its runtime helper's name, and whether its first argument is the destination map. */
    enum class Op(
        val helper: String,
        val hasDestination: Boolean,
    ) {
        EACH_COUNT("eachCount", false),
        EACH_COUNT_TO("eachCountTo", true),
        FOLD("fold", false),
        FOLD_TO("foldTo", true),
        FOLD_BY_SELECTOR("foldBySelector", false),
        FOLD_BY_SELECTOR_TO("foldBySelectorTo", true),
        REDUCE("reduce", false),
        REDUCE_TO("reduceTo", true),
        AGGREGATE("aggregate", false),
        AGGREGATE_TO("aggregateTo", true),
    }

    /** CLASSIFICATION tag: the Grouping operation this call is. */
    val GROUPING_OP: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Op> =
        org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.grouping.op")

    private const val GROUPING_TYPE = "kotlin.collections.Grouping"

    /**
     * Stamps [GROUPING_OP] on [call], named [name] and made on [receiverExpr], when that receiver is a Grouping. A member
     * of one that no target renders (`keyOf`, `sourceIterator`) is refused instead, by name.
     */
    fun classify(
        call: KtCallExpression,
        name: String,
        receiverExpr: KtExpression?,
    ) {
        val receiverType = receiverExpr?.let { KtoxAnalysis.typeFqnOf(it) }?.trimEnd('?')?.substringBefore('<')
        if (receiverType != GROUPING_TYPE) return
        // `fold` and `foldTo` each have an overload seeded per key; which one the call is, the parameter it fills says.
        val bySelector = call.suppliesStdlibParameter("initialValueSelector")
        val op =
            when (name) {
                "eachCount" -> Op.EACH_COUNT
                "eachCountTo" -> Op.EACH_COUNT_TO
                "fold" -> if (bySelector) Op.FOLD_BY_SELECTOR else Op.FOLD
                "foldTo" -> if (bySelector) Op.FOLD_BY_SELECTOR_TO else Op.FOLD_TO
                "reduce" -> Op.REDUCE
                "reduceTo" -> Op.REDUCE_TO
                "aggregate" -> Op.AGGREGATE
                "aggregateTo" -> Op.AGGREGATE_TO
                else -> null
            }
        if (op != null) {
            call.putUserData(GROUPING_OP, op)
            return
        }
        call.putUserData(
            KtoxStringSurface.SURFACE_REJECTION,
            "ktox: 'Grouping.$name' has no lowering — `${call.text.take(120)}` at ${call.containingKtFile.name} line " +
                "${call.kotlinLine()}. A Grouping is its source and key selector, aggregated by eachCount, fold, reduce " +
                "and aggregate and their To forms; nothing else on it has a rendering.",
        )
    }
}

/** The Grouping operation core classified this call as, or null when it is not one. */
fun KtCallExpression.groupingOp(): KtoxGrouping.Op? = getUserData(KtoxGrouping.GROUPING_OP)
