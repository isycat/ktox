package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtObjectDeclaration

/**
 * Handles C++ object (singleton and companion) transpilation.
 *
 * Companion object handling (expanding members into the parent scope) is
 * managed entirely by the core [KtObjectTranspiler.transpile] default — this
 * transpiler only needs to handle the singleton (non-companion) case.
 */
object CppObjectTranspiler : KtObjectTranspiler {
    override fun transpileObjectDeclaration(
        element: KtObjectDeclaration,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? CppWriter ?: return
        // Non-companion object declarations always have a name in valid Kotlin.
        // Companion handling (which may be anonymous) is dealt with in the core transpile().
        val name = element.name ?: return

        // Singleton pattern in C++: struct with a static instance() accessor.
        writer.beginBlock("struct $name")
        writer.line("static $name& instance()")
        writer.beginBlock("")
        writer.line("static $name inst;")
        writer.line("return inst;")
        writer.endBlock()
        writer.line()
        // The object's `init` blocks run once, when the singleton is first reached: in its constructor. Written as
        // bare statements among the members, they did not compile.
        val initBlocks = element.body?.declarations.orEmpty().filterIsInstance<org.jetbrains.kotlin.psi.KtAnonymousInitializer>()
        val expr = context.expressionTranspiler as? CppExpressionTranspiler
        if (initBlocks.isNotEmpty() && expr != null) {
            writer.beginBlock("$name()")
            for (init in initBlocks) {
                (init.body as? org.jetbrains.kotlin.psi.KtBlockExpression)?.let { expr.transpileBlock(it, context) }
            }
            writer.endBlock()
            writer.line()
        }
        element.body?.declarations?.filter { it !is org.jetbrains.kotlin.psi.KtAnonymousInitializer }?.forEach { context.transpileDefault(it) }
        writer.endBlock(";")
        writer.line()
    }
}
