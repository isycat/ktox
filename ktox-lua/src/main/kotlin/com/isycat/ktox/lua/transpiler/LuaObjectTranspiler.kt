package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtObjectDeclaration

/**
 * Handles Lua object (singleton and companion) transpilation.
 */
object LuaObjectTranspiler : KtObjectTranspiler {
    override fun transpile(element: KtObjectDeclaration, context: TranspilerContext) {
        val writer = context.writer
        val name = element.name ?: "Companion" // Default to Companion for companion objects
        
        if (element.isCompanion()) {
            // Companion object: members are emitted as static members of the outer class table.
            element.body?.declarations?.forEach { member ->
                context.transpileDefault(member)
            }
            return
        }

        // Object declarations are global singletons so they can be accessed from other files.
        writer.line("$name = {}")
        writer.line()

        element.body?.declarations?.forEach { member ->
            context.transpileDefault(member)
        }
        writer.line()
    }
}
