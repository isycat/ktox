package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KtFunctionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.replaceReferencesWithLiteral
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtNamedFunction

object CppFunctionTranspiler : KtFunctionTranspiler {

    override fun transpile(element: KtNamedFunction, context: TranspilerContext) {
        if (element.replaceReferencesWithLiteral() != null) return

        val ctx = context as? CppFileTranspiler.CppTranspilerContext ?: return
        val fileTranspiler = ctx.fileTranspiler
        val writer = context.writer as? CppWriter ?: return
        val expr = context.expressionTranspiler as? CppExpressionTranspiler ?: return

        val name = fileTranspiler.resolveMethodName(element)
        val receiverTypeRef = element.receiverTypeReference
        val params = if (receiverTypeRef != null) {
            fileTranspiler.buildExtensionParamList(element)
        } else {
            fileTranspiler.buildParamList(element)
        }
        val returnType = fileTranspiler.buildReturnType(element)
        val templateLine = fileTranspiler.buildTemplateParams(element.typeParameters)

        if (templateLine != null) {
            writer.line(templateLine)
        }

        // Build function qualifier prefix: inline, virtual, etc.
        val modifiers = buildList {
            if (element.hasModifier(KtTokens.INLINE_KEYWORD)) add("inline")
        }.joinToString(" ")
        val funcSig = if (modifiers.isNotEmpty()) "$modifiers $returnType $name($params)" else "$returnType $name($params)"

        when (val body = element.bodyExpression) {
            is KtBlockExpression -> {
                writer.beginBlock(funcSig)
                expr.transpileBlock(body, context)
                writer.endBlock()
            }
            null -> {
                writer.line("$funcSig;")
            }
            else -> {
                writer.beginBlock(funcSig)
                writer.line("return ${expr.asExpression(body, context)};")
                writer.endBlock()
            }
        }
        writer.line()
    }
}
