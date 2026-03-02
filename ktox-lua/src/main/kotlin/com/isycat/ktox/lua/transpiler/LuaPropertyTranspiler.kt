package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtProperty

/**
 * Handles Lua property (top-level and member) transpilation.
 */
object LuaPropertyTranspiler : KtPropertyTranspiler {
    override fun transpile(element: KtProperty, context: TranspilerContext) {
        val writer = context.writer
        val fileTranspiler = (context as? LuaFileTranspiler.LuaTranspilerContext)?.fileTranspiler ?: return
        val ownerClass = (context as? LuaFileTranspiler.LuaTranspilerContext)?.exprTranspiler?.getOwnerClass()

        if (ownerClass != null) {
            val isStatic = element.parent?.parent is org.jetbrains.kotlin.psi.KtObjectDeclaration
            fileTranspiler.transpilePropertyAccessors(element, ownerClass, isStatic)
        } else {
            fileTranspiler.transpileTopLevelProperty(element)
        }
    }
}
