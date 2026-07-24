package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.Inline
import com.isycat.ktox.core.KtWhenTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtWhenConditionInRange
import org.jetbrains.kotlin.psi.KtWhenConditionIsPattern
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression
import org.jetbrains.kotlin.psi.KtWhenExpression

object CppWhenTranspiler : KtWhenTranspiler {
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
        val expr = context.expressionTranspiler as? CppExpressionTranspiler ?: return ""
        val writer = context.writer as? CppWriter ?: return ""

        if (!inline.value) {
            // Expression context: emit as an IIFE lambda
            val innerWriter = writer.createInnerWriter()
            val fileTranspiler =
                (context as? CppFileTranspiler.CppTranspilerContext)?.fileTranspiler ?: return ""
            val innerExpr = CppExpressionTranspiler(innerWriter, expr.getOwnerClass(), fileTranspiler)
            val innerCtx = context.makeInner(innerWriter, innerExpr)
            innerWriter.beginBlock("[&]()")
            // Subject renders inside the IIFE so a bound subject's declaration lands in scope.
            val subject = transpileSubject(e, innerCtx)
            transpileWhenBody(e, innerCtx, subject, innerExpr, innerWriter, asReturn = true)
            innerWriter.endBlock("()")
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
        expr: CppExpressionTranspiler,
        writer: CppWriter,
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
                if (body != null) emitBranchBody(body, asReturn, expr, context, writer)
                writer.endBlock()
                break
            }

            val conditions =
                entry.conditions.mapNotNull { cond ->
                    when (cond) {
                        is KtWhenConditionWithExpression -> {
                            val condExpr = cond.expression?.let { expr.asExpression(it, context) } ?: ""
                            if (subject != null) "$subject == $condExpr" else condExpr
                        }

                        is KtWhenConditionInRange -> {
                            val range = cond.rangeExpression?.let { expr.asExpression(it, context) } ?: ""
                            val neg = if (cond.isNegated) "!" else ""
                            if (subject != null) {
                                "${neg}ktox::contains($range, $subject)"
                            } else {
                                null
                            }
                        }

                        is KtWhenConditionIsPattern -> {
                            val type = cond.typeReference?.text ?: "auto"
                            val neg = if (cond.isNegated) "!" else ""
                            if (subject != null) {
                                "$neg(dynamic_cast<$type*>(&$subject) != nullptr)"
                            } else {
                                null
                            }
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
            if (body != null) emitBranchBody(body, asReturn, expr, context, writer)
            writer.endBlock()
            first = false
        }
        // A when-EXPRESSION with no else: an out-of-vocabulary runtime value must be LOUD
        // (Kotlin throws NoWhenBranchMatchedException), never fall off the lambda (#150).
        if (asReturn && entries.none { it.isElse }) {
            writer.beginBlock("else")
            writer.line("throw std::runtime_error(\"NoWhenBranchMatched\");")
            writer.endBlock()
        }
    }

    /**
     * Emit a single when-branch body.  If the body is a block expression, its
     * statements are emitted inline (with the last one as an implicit return when
     * [asReturn] is true).  Simple (non-block) expressions are emitted as either
     * a `return` statement or a regular expression-statement.
     */
    private fun emitBranchBody(
        body: org.jetbrains.kotlin.psi.KtExpression,
        asReturn: Boolean,
        expr: CppExpressionTranspiler,
        context: TranspilerContext,
        writer: CppWriter,
    ) {
        if (body is org.jetbrains.kotlin.psi.KtBlockExpression) {
            val stmts = body.statements
            stmts.dropLast(1).forEach { expr.transpile(it, context) }
            stmts.lastOrNull()?.let { last ->
                if (asReturn) {
                    expr.transpileStatementAsImplicitReturn(last, context)
                } else {
                    expr.transpile(last, context)
                }
            }
        } else {
            if (asReturn) {
                writer.line("return ${expr.asExpression(body, context)};")
            } else {
                expr.transpile(body, context)
            }
        }
    }
}
