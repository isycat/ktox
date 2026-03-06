package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.nativeName
import com.isycat.ktox.core.replaceReferencesWithLiteral
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty

object CppPropertyTranspiler : KtPropertyTranspiler {

    override fun transpile(element: KtProperty, context: TranspilerContext) {
        if (element.replaceReferencesWithLiteral() != null) return

        val writer = context.writer as? CppWriter ?: return
        val expr = context.expressionTranspiler as? CppExpressionTranspiler ?: return
        val ctx = context as? CppFileTranspiler.CppTranspilerContext ?: return
        val fileTranspiler = ctx.fileTranspiler
        val owner = expr.getOwnerClass()

        if (owner != null) {
            // Member properties are declared as fields in CppClassTranspiler.
            // Only emit static initializers for object declarations.
            val isStatic = element.parent?.parent is KtObjectDeclaration
            if (isStatic && element.initializer != null) {
                val name = element.name ?: return
                val type = element.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                writer.line("static $type $name = ${expr.asExpression(element.initializer!!, context)};")
                writer.line()
            }
            return
        }

        // Top-level property
        val name = element.nativeName() ?: element.name ?: return
        val type = element.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
        val keyword = if (element.isVar) "" else "const "
        val init = element.initializer
        if (init != null) {
            writer.line("$keyword$type $name = ${expr.asExpression(init, context)};")
        } else {
            writer.line("$keyword$type $name;")
        }
        writer.line()
    }
}
