package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.Inline
import com.isycat.ktox.core.KtWhenTranspiler
import com.isycat.ktox.core.KtoxLoweringPass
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
            // The same transpiler over the inner writer, receiver alias included: in an extension `this` is the `self`
            // parameter, and a fresh transpiler wrote C++'s own `this`, which a free function does not have.
            val innerExpr = expr.makeInner(innerWriter)
            val innerCtx = context.makeInner(innerWriter, innerExpr)
            // Core's answer for what this `when` answers ([KtoxLoweringPass.WHEN_VALUE_TYPE]) names the lambda's
            // return type, which its returns alone deduce WRONG or not at all: every branch of a String `when` is a
            // literal, and C++ deduces `const char*` from those ("NONE" + "," does not compile).
            val arrow =
                e
                    .getUserData(KtoxLoweringPass.WHEN_VALUE_TYPE)
                    ?.let { fileTranspilerOf(context)?.mapType(it) }
                    ?.let { " -> $it" }
                    ?: ""
            innerWriter.beginBlock("[&]()$arrow")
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

    /** The file transpiler, which alone maps a Kotlin type to its C++ spelling. */
    private fun fileTranspilerOf(context: TranspilerContext): CppFileTranspiler? =
        (context as? CppFileTranspiler.CppTranspilerContext)?.fileTranspiler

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

        val fileTranspiler = (context as? CppFileTranspiler.CppTranspilerContext)?.fileTranspiler
        // A reference-classified subject carries its object in a shared_ptr: is-patterns check
        // through ktox::isInstance (dynamic_pointer_cast), never dynamic_cast on the wrapper.
        val subjectIsRef = subjectIsReference(element, expr, fileTranspiler)
        // An `Any` subject (core's ANY_VALUE) is the runtime's box: an is-branch asks what it holds, an in-range branch
        // whether it holds a value of the range's kind that the range contains.
        val subjectIsAny = element.subjectExpression?.getUserData(KtoxLoweringPass.ANY_VALUE) == true
        // A subject typed by a TYPE PARAMETER (core's TYPE_PARAMETER_VALUE) is whatever T was instantiated with: an
        // is-branch boxes it and asks the box.
        val subjectIsTypeParameter = element.subjectExpression?.getUserData(KtoxLoweringPass.TYPE_PARAMETER_VALUE) == true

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
                            // `when (x) { y -> }` is `x == y`, Kotlin's equality like any other `==`: a REFERENCE subject (a
                            // data class) matched only the very reference it was, so it asks ktox::eq, as a reference `==`
                            // does. A value keeps C++'s own `==`, and a `null` branch the optional's own test.
                            when {
                                subject == null -> condExpr
                                subjectIsRef && cond.expression?.text != "null" -> "ktox::eq($subject, $condExpr)"
                                else -> "$subject == $condExpr"
                            }
                        }

                        is KtWhenConditionInRange -> {
                            val range = cond.rangeExpression?.let { expr.asExpression(it, context) } ?: ""
                            val neg = if (cond.isNegated) "!" else ""
                            when {
                                subject == null -> null
                                subjectIsAny -> "${neg}ktox::containsAny($range, $subject)"
                                else -> "${neg}ktox::contains($range, $subject)"
                            }
                        }

                        is KtWhenConditionIsPattern -> {
                            val type = cond.typeReference?.text ?: "auto"
                            val neg = if (cond.isNegated) "!" else ""
                            when {
                                subject == null -> null

                                // Against Any (core's NON_NULL_CHECK): whether the subject is there.
                                cond.getUserData(KtoxLoweringPass.NON_NULL_CHECK) == true -> "${neg}ktox::isPresent($subject)"

                                // Against an ENUM (core's ENUM_TYPE_CHECK), by its emitted name, whatever the subject is: the
                                // runtime asks a reference for the entry's face, an Any for the entry, a value for itself.
                                fileTranspiler != null && cond.getUserData(KtoxLoweringPass.ENUM_TYPE_CHECK) != null -> {
                                    val target = fileTranspiler.mapType(cond.getUserData(KtoxLoweringPass.ENUM_TYPE_CHECK)!!, wrapPointer = false)
                                    "${neg}ktox::isEnumValue<$target>($subject)"
                                }

                                subjectIsAny && fileTranspiler != null -> {
                                    "$neg${expr.anyIsA(fileTranspiler.checkTargetType(type), cond.getUserData(KtoxLoweringPass.ENUM_IMPLEMENTORS), subject)}"
                                }

                                subjectIsTypeParameter && fileTranspiler != null -> {
                                    "${neg}ktox::isA<${fileTranspiler.checkTargetType(type)}>(ktox::toAnyOrNull($subject))"
                                }

                                subjectIsRef && fileTranspiler?.typeModel?.isPointer(type) == true -> {
                                    val target = fileTranspiler.mapType(type, wrapPointer = false)
                                    "${neg}ktox::isInstance<$target>($subject)"
                                }

                                else -> "$neg(dynamic_cast<$type*>(&$subject) != nullptr)"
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
            if (body != null) emitBranchBody(body, asReturn, expr, context)
            writer.endBlock()
            first = false
        }
        // A when-EXPRESSION with no else: an out-of-vocabulary runtime value must be LOUD
        // (Kotlin throws NoWhenBranchMatchedException), never fall off the lambda (#150).
        if (asReturn && entries.none { it.isElse }) {
            writer.beginBlock("else")
            writer.line("throw ktox::NoWhenBranchMatchedException(\"NoWhenBranchMatched\");")
            writer.endBlock()
        }
    }

    /**
     * True when the when-subject is a (possibly nullable) reference — its own expression when
     * bare, or the bound variable's declared type / initializer for `when (val x = …)`.
     */
    private fun subjectIsReference(
        element: KtWhenExpression,
        expr: CppExpressionTranspiler,
        fileTranspiler: CppFileTranspiler?,
    ): Boolean {
        val subjectVariable = element.subjectVariable
        if (subjectVariable != null) {
            subjectVariable.typeReference?.text?.let { t ->
                if (fileTranspiler?.typeModel?.isPointer(t) == true) return true
            }
            return expr.exprIsPointerish(subjectVariable.initializer)
        }
        return expr.exprIsPointerish(element.subjectExpression)
    }

    /**
     * Emit a single when-branch body: a block's statements inline, or the one expression. The last
     * statement is what the branch answers when [asReturn] is true, and core decides what that is —
     * a `throw` or a `Nothing` call stays the statement it is (`return throw …` did not compile).
     */
    private fun emitBranchBody(
        body: org.jetbrains.kotlin.psi.KtExpression,
        asReturn: Boolean,
        expr: CppExpressionTranspiler,
        context: TranspilerContext,
    ) {
        val statements = (body as? org.jetbrains.kotlin.psi.KtBlockExpression)?.statements ?: listOf(body)
        statements.dropLast(1).forEach { expr.transpile(it, context) }
        statements.lastOrNull()?.let { last ->
            if (asReturn) expr.transpileStatementAsImplicitReturn(last, context) else expr.transpile(last, context)
        }
    }
}
