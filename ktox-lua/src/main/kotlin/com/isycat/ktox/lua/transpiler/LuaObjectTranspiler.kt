package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtObjectDeclaration

/**
 * Handles Lua object (singleton and companion) transpilation.
 *
 * Companion object handling (expanding members into the parent scope) is
 * managed entirely by the core [KtObjectTranspiler.transpile] default — this
 * transpiler only needs to handle the singleton (non-companion) case.
 */
object LuaObjectTranspiler : KtObjectTranspiler {
    override fun transpileObjectDeclaration(
        element: KtObjectDeclaration,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        // Non-companion object declarations always have a name in valid Kotlin.
        // Companion handling (which may be anonymous) is dealt with in the core transpile().
        val name = element.name ?: return

        // Object declarations are global singletons so they can be accessed from other files.
        writer.line("$name = {}")
        emitInterfaceMembership(element, name, context)
        writer.line()

        transpileObjectMembers(element, context)

        // Interface DEFAULT methods, exactly as for classes: an object inherits nothing at
        // runtime, so `object X : SomeInterface` with only defaults emitted an EMPTY table
        // and every call on it was nil (#155).
        LuaClassTranspiler.emitInterfaceDefaultMethods(element, name, context)
        writer.line()
    }
}
