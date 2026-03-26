package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtObjectDeclaration

/**
 * Transpiles Kotlin `object` declarations to JavaScript frozen singleton literals.
 *
 * This class owns **only rendering decisions** — how to represent each Kotlin object
 * in valid JavaScript.
 *
 * Kotlin `object` → `const Name = Object.freeze({ ... })`.
 *
 * Companion object handling (expanding members into the parent scope) is managed
 * entirely by the core [KtObjectTranspiler.transpile] default — this transpiler
 * only handles the singleton (non-companion) case.
 */
object JsObjectTranspiler : KtObjectTranspiler {
    override fun transpileObjectDeclaration(
        element: KtObjectDeclaration,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? JsWriter ?: return
        val name = element.name ?: return

        writer.beginBlock("const $name = Object.freeze(")
        writer.beginBlock("")
        transpileObjectMembers(element, context)
        writer.endBlock()
        writer.endBlock(");")
        writer.line()
    }
}
