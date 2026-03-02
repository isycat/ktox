package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.nativeName
import com.isycat.ktox.core.replaceReferencesWithLiteral
import com.isycat.ktox.core.KtFunctionTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration

/**
 * Handles Lua function (top-level and method) transpilation.
 */
object LuaFunctionTranspiler : KtFunctionTranspiler {
    override fun transpile(element: KtNamedFunction, context: TranspilerContext) {
        val writer = context.writer
        val fileTranspiler = (context as? LuaFileTranspiler.LuaTranspilerContext)?.fileTranspiler ?: return
        val owner = (context as? LuaFileTranspiler.LuaTranspilerContext)?.exprTranspiler?.getOwnerClass()
        val ownerName = owner?.name

        // 1. Check for overrides or special annotations
        if (element.replaceReferencesWithLiteral() != null) return

        // 2. Handle special top-level functions (if no owner class)
        if (owner == null) {
            // `fun defaultScript()` (no parameters) is the Lua script entry point â€”
            // emit its body as top-level Lua statements without a function wrapper.
            if (element.name == "defaultScript" && element.valueParameters.isEmpty()) {
                val body = element.bodyExpression as? org.jetbrains.kotlin.psi.KtBlockExpression ?: return
                fileTranspiler.makeExpr(null).transpileBlock(body)
                writer.line()
                return
            }

            // `fun main()` (no parameters) is emitted as a local function plus a
            // trailing call, so that requiring the file from another Lua module
            // does not pollute the global namespace.
            if (element.name == "main" && element.valueParameters.isEmpty()) {
                val body = element.bodyExpression as? KtBlockExpression ?: return
                writer.beginBlock("local function main()")
                fileTranspiler.makeExpr(null).transpileBlock(body)
                writer.endBlock("end")
                writer.line()
                fileTranspiler.hasMain = true
                return
            }
        }

        // 3. Resolve the function/method name and parameters
        val kotlinName = fileTranspiler.resolveMethodName(element)
        val params = fileTranspiler.buildParamList(element)
        val receiverTypeRef = element.receiverTypeReference

        // 4. Determine the transpilation style based on the context
        if (owner != null) {
            // Member function: dispatch based on companion/object status
            val isStatic = element.parent?.parent is KtObjectDeclaration
            val separator = if (isStatic) "." else ":"

            when (val body = element.bodyExpression) {
                is KtBlockExpression -> {
                    writer.beginBlock("function $ownerName$separator$kotlinName($params)")
                    fileTranspiler.makeExpr(owner).transpileBlock(body)
                    writer.endBlock("end")
                }

                null -> {
                    writer.line("function $ownerName$separator$kotlinName($params) end")
                }

                else -> {
                    writer.beginBlock("function $ownerName$separator$kotlinName($params)")
                    writer.line("return ${fileTranspiler.makeExpr(owner).expr(body)}")
                    writer.endBlock("end")
                }
            }
        } else if (receiverTypeRef != null) {
            // Extension function: dispatch on receiver type.
            val receiverText = receiverTypeRef.text
            val prefix = LuaFileTranspiler.luaExtensionPrefix(receiverText)
            if (prefix != null) {
                // Primitive receiver: emit as `function prefix_name(self, ...)`
                val luaName = "${prefix}_$kotlinName"
                val extParams = fileTranspiler.buildExtensionParamList(element)
                when (val body = element.bodyExpression) {
                    is KtBlockExpression -> {
                        writer.beginBlock("function $luaName($extParams)")
                        fileTranspiler.makeExpr(null).transpileBlock(body)
                        writer.endBlock("end")
                    }

                    null -> {
                        writer.line("function $luaName($extParams) end")
                    }

                    else -> {
                        writer.beginBlock("function $luaName($extParams)")
                        writer.line("return ${fileTranspiler.makeExpr(null).expr(body)}")
                        writer.endBlock("end")
                    }
                }
            } else {
                // Class receiver: emit as `function ClassName:name(...)` (colon style)
                val baseType = receiverText.substringBefore("<").substringBefore("?").trim()
                when (val body = element.bodyExpression) {
                    is KtBlockExpression -> {
                        writer.beginBlock("function $baseType:$kotlinName($params)")
                        fileTranspiler.makeExpr(null).transpileBlock(body)
                        writer.endBlock("end")
                    }

                    null -> {
                        writer.line("function $baseType:$kotlinName($params) end")
                    }

                    else -> {
                        writer.beginBlock("function $baseType:$kotlinName($params)")
                        writer.line("return ${fileTranspiler.makeExpr(null).expr(body)}")
                        writer.endBlock("end")
                    }
                }
            }
        } else {
            // Standard top-level function
            when (val body = element.bodyExpression) {
                is KtBlockExpression -> {
                    writer.beginBlock("function $kotlinName($params)")
                    fileTranspiler.makeExpr(null).transpileBlock(body)
                    writer.endBlock("end")
                }

                null -> {
                    writer.line("function $kotlinName($params) end")
                }

                else -> {
                    writer.beginBlock("function $kotlinName($params)")
                    writer.line("return ${fileTranspiler.makeExpr(null).expr(body)}")
                    writer.endBlock("end")
                }
            }
        }
        writer.line()
    }
}
