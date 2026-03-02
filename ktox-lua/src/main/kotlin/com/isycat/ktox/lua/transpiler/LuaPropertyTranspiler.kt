package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.nativeName
import com.isycat.ktox.core.replaceReferencesWithLiteral
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtObjectDeclaration

/**
 * Handles Lua property (top-level and member) transpilation.
 */
object LuaPropertyTranspiler : KtPropertyTranspiler {
    override fun transpile(element: KtProperty, context: TranspilerContext) {
        val writer = context.writer
        val fileTranspiler = (context as? LuaFileTranspiler.LuaTranspilerContext)?.fileTranspiler ?: return
        val owner = (context as? LuaFileTranspiler.LuaTranspilerContext)?.exprTranspiler?.getOwnerClass()

        // 1. Check for overrides or special annotations
        if (element.replaceReferencesWithLiteral() != null) return

        if (owner != null) {
            val isStatic = element.parent?.parent is KtObjectDeclaration
            fileTranspiler.transpilePropertyAccessors(element, owner, isStatic)
        } else {
            // Standard top-level property
            val kotlinName = element.nativeName() ?: element.name ?: return

            // Extension property: `val ReceiverType.propName: T get() = ...`
            // Dispatch on receiver type to determine the Lua naming/style.
            if (element.receiverTypeReference != null) {
                val receiverText = element.receiverTypeReference!!.text
                val prefix = LuaFileTranspiler.luaExtensionPrefix(receiverText)
                val getter = element.getter

                if (prefix != null) {
                    // Primitive receiver: emit as `function prefix_name(self)`
                    val luaName = "${prefix}_$kotlinName"
                    when {
                        getter != null && getter.bodyExpression != null -> {
                            val body = getter.bodyExpression!!
                            if (body is org.jetbrains.kotlin.psi.KtBlockExpression) {
                                writer.beginBlock("function $luaName(self)")
                                fileTranspiler.makeExpr(null).transpileBlock(body)
                                writer.endBlock("end")
                            } else {
                                writer.beginBlock("function $luaName(self)")
                                writer.line("return ${fileTranspiler.makeExpr(null).expr(body)}")
                                writer.endBlock("end")
                            }
                        }

                        element.initializer != null -> {
                            writer.beginBlock("function $luaName(self)")
                            writer.line("return ${fileTranspiler.makeExpr(null).expr(element.initializer!!)}")
                            writer.endBlock("end")
                        }

                        else -> {
                            writer.line("function $luaName(self) end")
                        }
                    }
                } else {
                    // Class receiver: emit as `function ClassName:name()` (colon style)
                    val baseType = receiverText.substringBefore("<").substringBefore("?").trim()
                    when {
                        getter != null && getter.bodyExpression != null -> {
                            val body = getter.bodyExpression!!
                            if (body is org.jetbrains.kotlin.psi.KtBlockExpression) {
                                writer.beginBlock("function $baseType:$kotlinName()")
                                fileTranspiler.makeExpr(null).transpileBlock(body)
                                writer.endBlock("end")
                            } else {
                                writer.beginBlock("function $baseType:$kotlinName()")
                                writer.line("return ${fileTranspiler.makeExpr(null).expr(body)}")
                                writer.endBlock("end")
                            }
                        }

                        element.initializer != null -> {
                            writer.beginBlock("function $baseType:$kotlinName()")
                            writer.line("return ${fileTranspiler.makeExpr(null).expr(element.initializer!!)}")
                            writer.endBlock("end")
                        }

                        else -> {
                            writer.line("function $baseType:$kotlinName() end")
                        }
                    }
                }
                writer.line()
                return
            }

            val init = element.initializer
            val value = if (init != null) fileTranspiler.makeExpr(null).expr(init) else "nil"
            writer.line("$kotlinName = $value")
            writer.line()
        }
    }
}
