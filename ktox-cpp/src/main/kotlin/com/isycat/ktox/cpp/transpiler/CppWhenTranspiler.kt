package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.Inline
import com.isycat.ktox.core.KtWhenTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtWhenConditionInRange
import org.jetbrains.kotlin.psi.KtWhenConditionIsPattern
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression
import org.jetbrains.kotlin.psi.KtWhenExpression

object CppWhenTranspiler : KtWhenTranspiler {

    override fun transpile(element: KtWhenExpression, context: TranspilerContext) {
        transpile(element, context, Inline.AS_STATEMENT)
    }

    override fun transpile(e: KtWhenExpression, context: TranspilerContext, inline: Inline): String {
        val expr = context.expressionTranspiler as? CppExpressionTranspiler ?: return ""
        val writer = context.writer as? CppWriter ?: return ""
        val subject = e.subjectExpression?.let { expr.asExpression(it, context) }

        if (!inline.value) {
            // Expression context: emit as an IIFE lambda
            val innerWriter = writer.createInnerWriter()
            val fileTranspiler = (context as? CppFileTranspiler.CppTranspilerContext)?.fileTranspiler ?: return ""
            val innerExpr = CppExpressionTranspiler(innerWriter, expr.getOwnerClass(), fileTranspiler)
            val innerCtx = context.makeInner(innerWriter, innerExpr)
            innerWriter.beginBlock("[&]()")
            transpileWhenBody(e, innerCtx, subject, innerExpr, innerWriter, asReturn = true)
            innerWriter.endBlock("()")
            return innerWriter.toString().trim()
        }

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
                if (body != null) {
                    if (asReturn) writer.line("return ${expr.asExpression(body, context)};")
                    else expr.transpile(body, context)
                }
                writer.endBlock()
                break
            }

            val conditions = entry.conditions.mapNotNull { cond ->
                when (cond) {
                    is KtWhenConditionWithExpression -> {
                        val condExpr = cond.expression?.let { expr.asExpression(it, context) } ?: ""
                        if (subject != null) "$subject == $condExpr" else condExpr
                    }
                    is KtWhenConditionInRange -> {
                        val range = cond.rangeExpression?.let { expr.asExpression(it, context) } ?: ""
                        val neg = if (cond.isNegated) "!" else ""
                        if (subject != null) "${neg}ktox::contains($range, $subject)"
                        else "${neg}ktox::contains($range, /*subject*/)"
                    }
                    is KtWhenConditionIsPattern -> {
                        val type = cond.typeReference?.text ?: "auto"
                        val neg = if (cond.isNegated) "!" else ""
                        if (subject != null) "${neg}(dynamic_cast<${type}*>(&$subject) != nullptr)"
                        else "/* is $type */"
                    }
                    else -> null
                }
            }

            val condStr = conditions.joinToString(" || ")
            val keyword = if (first) "if ($condStr)" else "else if ($condStr)"
            writer.beginBlock(keyword)
            if (body != null) {
                if (asReturn) writer.line("return ${expr.asExpression(body, context)};")
                else expr.transpile(body, context)
            }
            writer.endBlock()
            first = false
        }
    }
}
