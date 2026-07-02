package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty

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

        // Freeze for immutability — UNLESS the object holds mutable state (a `var` property). Freezing a
        // var makes it read-only, so `Obj.theVar = x` throws "Cannot assign to read only property".
        val hasMutableState = element.declarations.filterIsInstance<KtProperty>().any { it.isVar }
        writer.line(if (hasMutableState) "const $name = {" else "const $name = Object.freeze({")
        writer.indent()
        transpileObjectMembers(element, context)
        writer.dedent()
        writer.line(if (hasMutableState) "};" else "});")
        writer.line()
    }
}
