package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.nativeName
import com.isycat.ktox.core.replaceReferencesWithLiteral
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty

/**
 * Handles Lua property (top-level and member) transpilation.
 */
object LuaPropertyTranspiler : KtPropertyTranspiler {
    override fun transpile(
        element: KtProperty,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val expressionTranspiler = (context as? LuaFileTranspiler.LuaTranspilerContext)?.expressionTranspiler ?: return
        val owner = expressionTranspiler.getOwnerClass()

        // 1. Check for overrides or special annotations
        if (element.replaceReferencesWithLiteral() != null) return

        if (owner != null) {
            val isStatic = element.parent?.parent is KtObjectDeclaration
            transpilePropertyAccessors(element, owner, isStatic, context, expressionTranspiler)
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
                                expressionTranspiler.transpileBlock(body, context)
                                writer.endBlock()
                            } else {
                                writer.beginBlock("function $luaName(self)")
                                writer.line("return ${expressionTranspiler.asExpression(body, context)}")
                                writer.endBlock()
                            }
                        }

                        element.initializer != null -> {
                            writer.beginBlock("function $luaName(self)")
                            writer.line("return ${expressionTranspiler.asExpression(element.initializer!!, context)}")
                            writer.endBlock()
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
                                expressionTranspiler.transpileBlock(body, context)
                                writer.endBlock()
                            } else {
                                writer.beginBlock("function $baseType:$kotlinName()")
                                writer.line("return ${expressionTranspiler.asExpression(body, context)}")
                                writer.endBlock()
                            }
                        }

                        element.initializer != null -> {
                            writer.beginBlock("function $baseType:$kotlinName()")
                            writer.line("return ${expressionTranspiler.asExpression(element.initializer!!, context)}")
                            writer.endBlock()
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
            val value = if (init != null) expressionTranspiler.asExpression(init, context) else "nil"
            writer.line("$kotlinName = $value")
            writer.line()
        }
    }

    private fun transpilePropertyAccessors(
        prop: KtProperty,
        owner: org.jetbrains.kotlin.psi.KtClassOrObject?,
        isStatic: Boolean,
        ctx: TranspilerContext,
        expressionTranspiler: LuaExpressionTranspiler,
    ) {
        val writer = ctx.writer
        val className = owner?.name ?: "Unknown"
        val separator = if (isStatic) "." else ":"
        val kotlinName = prop.name ?: return

        // ---- Getter ----
        val nativeGetName = prop.nativeName("get") ?: prop.nativeName()
        val getter = prop.getter

        // Static (companion/object) property with initializer and no explicit getter:
        // emit as a plain table field `ClassName.prop = value`.
        if (isStatic && getter == null && nativeGetName == null && prop.initializer != null) {
            writer.line("$className.$kotlinName = ${expressionTranspiler.asExpression(prop.initializer!!, ctx)}")
            writer.line()
            // Fall through to check for an explicit var setter below.
        } else {
            when {
                getter != null && getter.bodyExpression != null -> {
                    // Explicit getter body
                    val getterName =
                        nativeGetName
                            ?: "get${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                    val body = getter.bodyExpression!!
                    if (body is org.jetbrains.kotlin.psi.KtBlockExpression) {
                        writer.beginBlock("function $className$separator$getterName()")
                        expressionTranspiler.transpileBlock(body, ctx)
                        writer.endBlock()
                    } else {
                        writer.beginBlock("function $className$separator$getterName()")
                        writer.line("return ${expressionTranspiler.asExpression(body, ctx)}")
                        writer.endBlock()
                    }
                    writer.line()
                }

                nativeGetName != null -> {
                    // @get:NativeName or @NativeName without explicit getter body -> default accessor
                    writer.beginBlock("function $className$separator$nativeGetName()")
                    writer.line("return self.$kotlinName")
                    writer.endBlock()
                    writer.line()
                }

                getter == null && prop.initializer == null -> {
                    // Abstract / interface property stub
                    val getterName = "get${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                    writer.line("function $className$separator$getterName() end")
                    writer.line()
                }
            }
        }

        // ---- Setter (only for `var`) ----
        if (prop.isVar) {
            val nativeSetName = prop.nativeName("set")
            val setter = prop.setter

            when {
                setter != null && setter.bodyExpression != null -> {
                    val setterName =
                        nativeSetName
                            ?: "set${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                    val paramName = setter.parameter?.name ?: "value"
                    val body = setter.bodyExpression!!
                    if (body is org.jetbrains.kotlin.psi.KtBlockExpression) {
                        writer.beginBlock("function $className$separator$setterName($paramName)")
                        expressionTranspiler.transpileBlock(body, ctx)
                        writer.endBlock()
                    } else {
                        writer.beginBlock("function $className$separator$setterName($paramName)")
                        writer.line(expressionTranspiler.asExpression(body, ctx))
                        writer.endBlock()
                    }
                    writer.line()
                }

                nativeSetName != null -> {
                    // @set:NativeName without explicit setter body -> default accessor
                    writer.beginBlock("function $className$separator$nativeSetName(value)")
                    writer.line("self.$kotlinName = value")
                    writer.endBlock()
                    writer.line()
                }

                setter == null && !isStatic && prop.initializer == null -> {
                    // Abstract / interface var property stub
                    val setterName = "set${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                    writer.beginBlock("function $className$separator$setterName(value)")
                    writer.line("self.$kotlinName = value")
                    writer.endBlock()
                    writer.line()
                }
            }
        }
    }
}
