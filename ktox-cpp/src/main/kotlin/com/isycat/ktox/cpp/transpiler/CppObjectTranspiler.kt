package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtObjectDeclaration

object CppObjectTranspiler : KtObjectTranspiler {

    override fun transpile(element: KtObjectDeclaration, context: TranspilerContext) {
        val writer = context.writer as? CppWriter ?: return
        val name = element.name ?: "Companion"

        if (element.isCompanion()) {
            // Companion object: emit members inline (they become part of the enclosing class).
            element.body?.declarations?.forEach { member ->
                context.transpileDefault(member)
            }
            return
        }

        // Singleton pattern in C++: struct with a static instance() accessor.
        writer.beginBlock("struct $name")
        writer.line("static $name& instance()")
        writer.beginBlock("")
        writer.line("static $name inst;")
        writer.line("return inst;")
        writer.endBlock()
        writer.line()
        element.body?.declarations?.forEach { member ->
            context.transpileDefault(member)
        }
        writer.endBlock(";")
        writer.line()
    }
}
