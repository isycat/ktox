package com.isycat.ktox.lua.transpiler

import org.jetbrains.kotlin.psi.KtExpression
import com.isycat.ktox.core.whenSubjectComparer
import com.isycat.ktox.core.Inline
import com.isycat.ktox.core.KotlinInfix
import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtWhenTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.lua.transpiler.LuaExpressionTranspiler.Companion.KOTLIN_TYPE_TO_LUA_TYPE
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtWhenCondition
import org.jetbrains.kotlin.psi.KtWhenConditionInRange
import org.jetbrains.kotlin.psi.KtWhenConditionIsPattern
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression
import org.jetbrains.kotlin.psi.KtWhenEntry
import org.jetbrains.kotlin.psi.KtWhenExpression

object LuaWhenTranspiler : KtWhenTranspiler {
    override fun transpile(
        element: KtWhenExpression,
        context: TranspilerContext,
    ) {
        transpile(element, context, Inline.AS_STATEMENT)
    }

    override fun transpile(
        e: KtWhenExpression,
        context: TranspilerContext,
        inline: Inline,
    ): String {
        val expressionTranspiler = context.expressionTranspiler
        val writer = context.writer

        if (!inline.value) {
            val innerWriter = writer.createInnerWriter()
            innerWriter.beginBlock("(function()")
            val bodyTranspiler = expressionTranspiler.makeInner(innerWriter)
            val bodyContext = context.makeInner(innerWriter, bodyTranspiler)

            transpileAsExpression(e, bodyContext)

            innerWriter.endBlock("end)()")
            return innerWriter.toString().trim()
        }

        // Every condition form splices the subject into a lua operator context (`==`, a range
        // comparison, an isinstance argument), so an and/or-chain subject is guarded ONCE here.
        val subject = transpileSubject(e, context)?.let(::parenthesizeAndOrChain)

        fun transpileEntry(entry: KtWhenEntry) {
            val expr = entry.expression ?: return
            expressionTranspiler.transpile(expr, context)
        }

        fun hasConditions(entry: KtWhenEntry) = !entry.isElse && entry.conditions.isNotEmpty()

        if (e.entries.size == 1) {
            val singleEntry = e.entries[0]
            if (!hasConditions(singleEntry)) {
                if (singleEntry.expression is KtBlockExpression) {
                    transpileEntry(singleEntry)
                } else {
                    return expressionTranspiler.asExpression(singleEntry.expression, context)
                }
                return ""
            }
        }

        e.entries.forEachIndexed { index, entry ->
            val conds = entry.conditions
            val isElse = !hasConditions(entry)

            if (index == 0) {
                if (isElse) {
                    writer.beginBlock("do")
                } else {
                    val joinedConds =
                        conds.joinToString(" or ") {
                            transpileWhenCondition(it, context, subject, e.subjectExpression)
                        }
                    writer.beginBlock("if $joinedConds then")
                }
            } else {
                writer.dedent()
                if (isElse) {
                    writer.line("else")
                } else {
                    val joinedConds =
                        conds.joinToString(" or ") {
                            transpileWhenCondition(it, context, subject, e.subjectExpression)
                        }
                    writer.line("elseif $joinedConds then")
                }
                writer.indent()
            }
            transpileEntry(entry)
        }
        if (e.entries.isNotEmpty()) {
            writer.endBlock()
        }

        return ""
    }

    private fun transpileAsExpression(
        e: KtWhenExpression,
        context: TranspilerContext,
    ) {
        val expressionTranspiler = context.expressionTranspiler
        val writer = context.writer
        val subject = transpileSubject(e, context)?.let(::parenthesizeAndOrChain)

        fun transpileEntry(entry: KtWhenEntry) {
            val expr = entry.expression ?: return
            if (expr is KtBlockExpression) {
                expr.statements.dropLast(1).forEach { expressionTranspiler.transpile(it, context) }
                expr.statements.lastOrNull()?.let {
                    expressionTranspiler.transpileStatementAsImplicitReturn(
                        it,
                        context,
                    )
                }
            } else {
                expressionTranspiler.transpileStatementAsImplicitReturn(expr, context)
            }
        }

        fun hasConditions(entry: KtWhenEntry) = !entry.isElse && entry.conditions.isNotEmpty()

        if (e.entries.isEmpty()) return

        if (e.entries.size == 1) {
            val singleEntry = e.entries[0]
            if (!hasConditions(singleEntry)) {
                transpileEntry(singleEntry)
                return
            }
        }

        e.entries.forEachIndexed { index, entry ->
            val conds = entry.conditions
            val isElse = !hasConditions(entry)

            if (index == 0) {
                if (isElse) {
                    writer.beginBlock("do")
                } else {
                    val joinedConds =
                        conds.joinToString(" or ") {
                            transpileWhenCondition(it, context, subject, e.subjectExpression)
                        }
                    writer.beginBlock("if $joinedConds then")
                }
            } else {
                writer.dedent()
                if (isElse) {
                    writer.line("else")
                } else {
                    val joinedConds =
                        conds.joinToString(" or ") {
                            transpileWhenCondition(it, context, subject, e.subjectExpression)
                        }
                    writer.line("elseif $joinedConds then")
                }
                writer.indent()
            }
            transpileEntry(entry)
        }
        // A when-EXPRESSION with no else: Kotlin proves exhaustiveness at COMPILE time, but
        // untyped runtime callers can pass out-of-vocabulary values — Kotlin's runtime answer
        // is NoWhenBranchMatchedException, so falling through must be LOUD, never nil (#150).
        if (e.entries.none { !hasConditions(it) }) {
            writer.dedent()
            writer.line("else")
            writer.indent()
            // Kotlin throws NoWhenBranchMatchedException, a RuntimeException — so a clause naming either takes it.
            // A plain STRING error is no clause's exception here: ktox_exception_matches answers false for a
            // non-table unless the clause names Exception or Throwable, so `catch (e: RuntimeException)` let this
            // through and a broader clause took it instead. Every other throw this backend makes is typed; this one
            // it spells itself was the exception.
            val supers =
                KotlinMetadata.EXCEPTION_SUPERTYPES["NoWhenBranchMatchedException"]
                    .orEmpty()
                    .joinToString(", ") { "$it = true" }
            val message =
                if (subject != null) {
                    "\"NoWhenBranchMatched: \" .. ktox_tostring($subject)"
                } else {
                    "\"NoWhenBranchMatched\""
                }
            writer.line("error(ktox_exception(\"NoWhenBranchMatchedException\", $message, {$supers}))")
        }
        writer.endBlock()
    }

    fun transpileWhenCondition(
        cond: KtWhenCondition,
        context: TranspilerContext,
        subject: String?,
        subjectExpr: KtExpression? = null,
    ): String {
        val expressionTranspiler = context.expressionTranspiler
        return when (cond) {
            is KtWhenConditionWithExpression -> {
                if (subject != null) {
                    // The implicit subject equality is a lua comparison like any other: a branch
                    // that renders as an `and`/`or` chain (a safe call — `when (id) { a?.id -> }`)
                    // MUST be parenthesized or `==` steals its first operand and the branch is
                    // permanently false (#172). The subject is already guarded by transpile().
                    val branch = parenthesizeAndOrChain(expressionTranspiler.asExpression(cond.expression, context))
                    // `when (x) { y -> }` IS `x == y`, structural like any other `==`: a raw `==`
                    // here matched a data class only against itself and a collection never at all.
                    whenSubjectComparer(subjectExpr, expressionTranspiler.resolution())
                        ?.let { "$it($subject, $branch)" }
                        ?: "$subject == $branch"
                } else {
                    expressionTranspiler.asExpression(cond.expression, context)
                }
            }

            is KtWhenConditionIsPattern -> {
                val target = subject ?: "it"
                // The SAME check `is` expressions emit — the old path stubbed non-primitive
                // targets as a silent always-true comment, so the FIRST is-branch always won
                // regardless of the subject's actual type (#132).
                val check =
                    (expressionTranspiler as LuaExpressionTranspiler)
                        .let { tr ->
                            cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.REIFIED_TYPE_CHECK)?.let { "ktox_isinstance_of($target, $it)" }
                                ?: cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.VALUE_CLASS_KIND)?.let { "ktox_isKind($target, \"$it\")" }
                                ?: cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.STDLIB_EXCEPTION_CHECK)?.let {
                                    "ktox_isException($target, \"$it\")"
                                }
                                ?: cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.STANDARD_INTERFACE_CHECK)?.let {
                                    "ktox_isStandard($target, \"$it\")"
                                }
                                ?: cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.NATIVE_CLASS_CHECK)?.let {
                                    "ktox_isNative($target, \"$it\")"
                                }
                                ?: "($target ~= nil)".takeIf {
                                    cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.NON_NULL_CHECK) == true
                                }
                                ?: tr.enumCheck(target, cond)
                                ?: tr.luaIsCheck(
                                    target,
                                    cond.typeReference?.text ?: "?",
                                    cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ENUM_IMPLEMENTORS).orEmpty(),
                                )
                        }
                if (cond.isNegated) "not ($check)" else check
            }

            is KtWhenConditionInRange -> {
                val target = subject ?: "it"
                // An `Any` subject (core's ANY_VALUE) may hold a value of another kind, which lua cannot compare with
                // the bound (`attempt to compare string with number`); Kotlin answers false. The guard asks the
                // subject's kind against the bound's.
                val subjectIsAny =
                    (cond.parent?.parent as? org.jetbrains.kotlin.psi.KtWhenExpression)?.subjectExpression
                        ?.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ANY_VALUE) == true
                // ... and, for an INTEGRAL range (core's INTEGRAL_RANGE), for a whole number: 2.5 is not in `1..9`.
                val integralRange = cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.INTEGRAL_RANGE) == true
                fun anyGuard(target: String, bound: String): String =
                    if (!subjectIsAny) "" else "type($target) == type($bound) and " + (if (integralRange) "$target == math.floor($target) and " else "")
                val rangeExpression = cond.rangeExpression ?: return "true"

                val check =
                    if (rangeExpression is KtBinaryExpression) {
                        val opRef = rangeExpression.operationReference.text
                        when {
                            rangeExpression.operationToken == KtTokens.RANGE || opRef == KotlinInfix.RANGE_TO -> {
                                val lo = expressionTranspiler.asExpression(rangeExpression.left, context)
                                val hi = expressionTranspiler.asExpression(rangeExpression.right, context)
                                "(${anyGuard(target, lo)}$target >= $lo and $target <= $hi)"
                            }

                            opRef == KotlinInfix.UNTIL -> {
                                val lo = expressionTranspiler.asExpression(rangeExpression.left, context)
                                val hi = expressionTranspiler.asExpression(rangeExpression.right, context)
                                "(${anyGuard(target, lo)}$target >= $lo and $target < $hi)"
                            }

                            opRef == KotlinInfix.DOWN_TO -> {
                                val lo = expressionTranspiler.asExpression(rangeExpression.right, context)
                                val hi = expressionTranspiler.asExpression(rangeExpression.left, context)
                                "(${anyGuard(target, lo)}$target >= $lo and $target <= $hi)"
                            }

                            else -> {
                                null
                            }
                        }
                    } else {
                        null
                    }
                        ?: run {
                            // The when-in fall-through is `range.contains(subject)`, gated the
                            // same way the `in` operator is: a key comparer for a map range, an
                            // element comparer for a collection one, ktox_contains untouched
                            // otherwise.
                            val range = expressionTranspiler.asExpression(rangeExpression, context)
                            val resolution = expressionTranspiler.resolution()
                            keyComparerExpression(rangeExpression, resolution)
                                ?.let { "ktox_containsKey($range, $target, $it)" }
                                ?: elementComparerExpression(rangeExpression, resolution)
                                    ?.let { "ktox_hasBy($range, $target, $it)" }
                                ?: "ktox_contains($range, $target)"
                        }

                if (cond.isNegated) "not $check" else check
            }

            else -> {
                "true"
            }
        }
    }
}
