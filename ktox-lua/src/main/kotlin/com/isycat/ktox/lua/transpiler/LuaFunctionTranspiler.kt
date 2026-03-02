package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtFunctionTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtNamedFunction

/**
 * Handles Lua function (top-level and method) transpilation.
 */
object LuaFunctionTranspiler : KtFunctionTranspiler {
    override fun transpile(element: KtNamedFunction, context: TranspilerContext) {
        val writer = context.writer
        val fileTranspiler = (context as? LuaFileTranspiler.LuaTranspilerContext)?.fileTranspiler ?: return
        val funcName = fileTranspiler.resolveMethodName(element)
        val params = fileTranspiler.buildParamList(element)
        val ownerClass = (context as? LuaFileTranspiler.LuaTranspilerContext)?.exprTranspiler?.getOwnerClass()

        // Determine if it is a method or top-level function.
        // If ownerClass is set, it is a method.
        if (ownerClass != null) {
            val isStatic = element.parent?.parent is org.jetbrains.kotlin.psi.KtObjectDeclaration
            val separator = if (isStatic) "." else ":"

            when (val body = element.bodyExpression) {
                is KtBlockExpression -> {
                    writer.beginBlock("function $ownerClass$separator$funcName($params)")
                    fileTranspiler.makeExpr(ownerClass).transpileBlock(body)
                    writer.endBlock("end")
                }

                null -> {
                    writer.line("function $ownerClass$separator$funcName($params) end")
                }

                else -> {
                    writer.beginBlock("function $ownerClass$separator$funcName($params)")
                    writer.line("return ${fileTranspiler.makeExpr(ownerClass).expr(body)}")
                    writer.endBlock("end")
                }
            }
        } else {
            // Top-level function
            fileTranspiler.transpileTopLevelFunction(element)
        }
        writer.line()
    }
}
