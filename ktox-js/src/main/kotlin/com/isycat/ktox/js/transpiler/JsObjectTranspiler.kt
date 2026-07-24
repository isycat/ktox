package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtBlockExpression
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
 * `init { … }` blocks emit as a generated `__ktoxInit__()` member invoked immediately after the
 * literal — dropping them silently shipped objects whose registrations (event listeners wired in
 * init) never happened. NOTE the semantic shift vs Kotlin: a Kotlin object initializes LAZILY on
 * first access; the JS literal runs init at SCRIPT LOAD. For panorama objects that register
 * listeners this is benign (subscription order does not matter), but init code must not depend
 * on state that only exists later.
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
        // NOT transpileObjectMembers: init { … } blocks are not members — dispatching them
        // emitted their statements INLINE inside the literal (invalid JS). They collect into
        // the generated __ktoxInit__() below instead. Other declaration kinds dispatch as usual.
        element.body
            ?.declarations
            ?.filterNot { it is org.jetbrains.kotlin.psi.KtAnonymousInitializer }
            ?.forEach { context.transpileDefault(it) }
        val initializers = element.body?.anonymousInitializers.orEmpty()
        if (initializers.isNotEmpty()) {
            val expr = context.expressionTranspiler as? JsExpressionTranspiler
            writer.beginBlock("__ktoxInit__()")
            for (initializer in initializers) {
                val body = initializer.body
                if (body is KtBlockExpression && expr != null) {
                    expr.transpileBlock(body, context)
                }
            }
            writer.endBlock(",")
        }
        writer.dedent()
        writer.line(if (hasMutableState) "};" else "});")
        if (initializers.isNotEmpty()) {
            writer.line("$name.__ktoxInit__();")
        }
        writer.line()
    }
}
