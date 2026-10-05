package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.whenSubjectComparer
import com.isycat.ktox.core.Inline
import com.isycat.ktox.core.KtWhenTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.resolveKeyComparerClass
import com.isycat.ktox.core.resolvesToMapType
import com.isycat.ktox.core.resolvesToSetType
import org.jetbrains.kotlin.psi.KtWhenConditionInRange
import org.jetbrains.kotlin.psi.KtWhenConditionIsPattern
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression
import org.jetbrains.kotlin.psi.KtWhenExpression

/**
 * Transpiles Kotlin `when` expressions to JavaScript `if/else if/else` chains.
 *
 * `when` with a subject → compares subject against each branch condition.
 * `when` without a subject → each condition is a standalone boolean expression.
 *
 * In expression context (`Inline.AS_EXPRESSION`) the branches are wrapped in an IIFE.
 */
object JsWhenTranspiler : KtWhenTranspiler {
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
        val expr = context.expressionTranspiler as? JsExpressionTranspiler ?: return ""
        val writer = context.writer as? JsWriter ?: return ""

        if (!inline.value) {
            // Expression context: wrap in IIFE
            val innerWriter = writer.createInnerWriter()
            // The same transpiler over the inner writer, receiver alias included: in an extension `this` is the `self`
            // parameter, and a fresh transpiler wrote the arrow's own `this`, undefined in strict mode, so
            // `when (this)` matched no entry.
            val innerExpr = expr.makeInner(innerWriter) as JsExpressionTranspiler
            val innerCtx = context.makeInner(innerWriter, innerExpr)
            innerWriter.beginBlock("(() =>")
            // Subject renders inside the IIFE so a bound subject's declaration lands in scope.
            val subject = transpileSubject(e, innerCtx)
            transpileWhenBody(e, innerCtx, subject, innerExpr, innerWriter, asReturn = true)
            innerWriter.endBlock(")()")
            return innerWriter.toString().trim()
        }

        val subject = transpileSubject(e, context)
        transpileWhenBody(e, context, subject, expr, writer, asReturn = false)
        return ""
    }

    private fun transpileWhenBody(
        element: KtWhenExpression,
        context: TranspilerContext,
        subject: String?,
        expr: JsExpressionTranspiler,
        writer: JsWriter,
        asReturn: Boolean,
    ) {
        val entries = element.entries
        if (entries.isEmpty()) return

        var first = true
        for (entry in entries) {
            val body = entry.expression
            if (entry.isElse) {
                val keyword = if (first) "if (true)" else "else"
                writer.beginBlock(keyword)
                if (body != null) emitBranchBody(body, asReturn, expr, context)
                writer.endBlock()
                break
            }

            val conditions =
                entry.conditions.mapNotNull { cond ->
                    when (cond) {
                        is KtWhenConditionWithExpression -> {
                            val condExpr = cond.expression?.let { expr.asExpression(it, context) } ?: ""
                            if (subject == null) {
                                condExpr
                            } else {
                                // `when (x) { y -> }` IS `x == y`, structural like any other `==`.
                                whenSubjectComparer(element.subjectExpression, expr.resolution())
                                    ?.let { "$it($subject, $condExpr)" }
                                    ?: "$subject === $condExpr"
                            }
                        }

                        is KtWhenConditionInRange -> {
                            val range = cond.rangeExpression?.let { expr.asExpression(it, context) } ?: ""
                            val neg = if (cond.isNegated) "!" else ""
                            // The membership `in` spelling, one syntax over: the same Map/Set/List
                            // split and the same comparer gate as the binary `in` operator. A Set
                            // range was `.includes` — a TypeError — and a record subject compared
                            // by identity, so the branch never matched.
                            val rangeExpr = cond.rangeExpression
                            val isMap = rangeExpr?.resolvesToMapType() == true && !rangeExpr.isMapViewArrayRead()
                            val isSet = rangeExpr?.resolvesToSetType() == true && !rangeExpr.isMapViewArrayRead()
                            val keyEq =
                                if (isMap) rangeExpr?.resolveKeyComparerClass(expr.resolution()) else null
                            val elementEq =
                                if (!isMap) expr.elementComparer(rangeExpr) else null
                            when {
                                subject == null -> null
                                keyEq != null -> {
                                    val cmp = if (cond.isNegated) "===" else "!=="
                                    "(ktox_entryBy($range, $subject, $keyEq.__ktox_eq) $cmp undefined)"
                                }
                                elementEq != null -> "${neg}ktox_hasBy($range, $subject, $elementEq.__ktox_eq)"
                                isMap || isSet -> "$neg$range.has($subject)"
                                else -> "$neg$range.includes($subject)"
                            }
                        }

                        is KtWhenConditionIsPattern -> {
                            // The SAME check `is` expressions emit — bare instanceof is wrong
                            // for primitives and erased value classes (#132).
                            val neg = if (cond.isNegated) "!" else ""
                            val isCheck =
                                (context.expressionTranspiler as? JsExpressionTranspiler)
                                    ?.let { tr ->
                                        cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.REIFIED_TYPE_CHECK)
                                            ?.let { "ktox_isOfType(${subject ?: "it"}, $it)" }
                                            ?: cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.VALUE_CLASS_KIND)
                                                ?.let { "ktox_isKind(${subject ?: "it"}, \"$it\")" }
                                            ?: cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.STDLIB_EXCEPTION_CHECK)
                                                ?.let { "ktox_isException(${subject ?: "it"}, \"$it\")" }
                                            ?: cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.STANDARD_INTERFACE_CHECK)
                                                ?.let { "ktox_isStandard(${subject ?: "it"}, \"$it\")" }
                                            ?: cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.NATIVE_CLASS_CHECK)
                                                ?.let { "ktox_isNative(${subject ?: "it"}, \"$it\")" }
                                            ?: "(${subject ?: "it"} != null)".takeIf {
                                                cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.NON_NULL_CHECK) == true
                                            }
                                            ?: tr.enumCheck(subject ?: "it", cond)
                                            ?: tr.jsIsCheck(
                                                subject ?: "it",
                                                cond.typeReference?.text ?: "Object",
                                                cond.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ENUM_IMPLEMENTORS).orEmpty(),
                                            )
                                    }
                            if (subject != null && isCheck != null) "$neg$isCheck" else null
                        }

                        else -> {
                            null
                        }
                    }
                }

            if (conditions.isEmpty()) continue
            val condStr = conditions.joinToString(" || ")
            val keyword = if (first) "if ($condStr)" else "else if ($condStr)"
            writer.beginBlock(keyword)
            if (body != null) emitBranchBody(body, asReturn, expr, context)
            writer.endBlock()
            first = false
        }
        // A when-EXPRESSION with no else: an out-of-vocabulary runtime value must be LOUD
        // (Kotlin throws NoWhenBranchMatchedException), never a silent undefined (#150).
        if (asReturn && entries.none { it.isElse }) {
            writer.beginBlock("else")
            // Kotlin throws NoWhenBranchMatchedException, a RuntimeException — so a clause naming either takes
            // it. A bare `Error` here was catchable by every clause while they all tested `instanceof Error`,
            // and by only a catch-all once they type-match; neither is what Kotlin does.
            val message =
                if (subject != null) "\"NoWhenBranchMatched: \" + $subject" else "\"NoWhenBranchMatched\""
            writer.line("throw ${ktoxExceptionValue("NoWhenBranchMatchedException", message)};")
            writer.endBlock()
        }
    }

    private fun emitBranchBody(
        body: org.jetbrains.kotlin.psi.KtExpression,
        asReturn: Boolean,
        expr: JsExpressionTranspiler,
        context: TranspilerContext,
    ) {
        val statements = (body as? org.jetbrains.kotlin.psi.KtBlockExpression)?.statements ?: listOf(body)
        statements.dropLast(1).forEach { expr.transpile(it, context) }
        statements.lastOrNull()?.let { last ->
            // Core decides what a returned branch answers: a `throw` or a `Nothing` call stays the statement it is
            // (`return throw …` was a SyntaxError).
            if (asReturn) expr.transpileStatementAsImplicitReturn(last, context) else expr.transpile(last, context)
        }
    }
}
