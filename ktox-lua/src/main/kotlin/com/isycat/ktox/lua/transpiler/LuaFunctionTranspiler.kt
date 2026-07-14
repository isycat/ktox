package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtFunctionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredReceiverNativeType
import com.isycat.ktox.core.declaredNativeName
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration

/**
 * Handles Lua function (top-level and method) transpilation.
 */
object LuaFunctionTranspiler : KtFunctionTranspiler {
    /**
     * Transpiles a named function.
     * Example: `fun foo() { ... }` -> `function foo() ... end`
     *
     * The `@ReplaceReferencesWithLiteral` skip and `@NativeName` resolution are handled by the
     * core [KtFunctionTranspiler.transpile]; [name] is the already-resolved target-language name.
     */
    override fun transpileNamedFunction(
        element: KtNamedFunction,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val expressionTranspiler = context.expressionTranspiler
        val owner = expressionTranspiler.getOwnerClass()
        val ownerName = owner?.declaredNativeName() ?: owner?.name

        // Handle special top-level functions (if no owner class)
        if (owner == null) {
            // `fun defaultScript()` (no parameters) is the Lua script entry point â€”
            // emit its body as top-level Lua statements without a function wrapper.
            if (element.name == "defaultScript" && element.valueParameters.isEmpty()) {
                val body = element.bodyExpression as? KtBlockExpression ?: return
                expressionTranspiler.transpileBlock(body, context)
                writer.line()
                return
            }

            // `fun main()` (no parameters) is emitted as a local function plus a
            // trailing call, so that requiring the file from another Lua module
            // does not pollute the global namespace.
            if (element.name == "main" && element.valueParameters.isEmpty()) {
                val body = element.bodyExpression as? KtBlockExpression ?: return
                writer.beginBlock("local function main()")
                expressionTranspiler.transpileBlock(body, context)
                writer.endBlock()
                writer.line()
                return
            }
        }

        val ctx = context as? LuaFileTranspiler.LuaTranspilerContext ?: return
        val fileTranspiler = ctx.fileTranspiler

        // The function name is resolved by core (passed via the name parameter).
        val kotlinName = name
        val params = fileTranspiler.buildParamList(element)
        val receiverTypeRef = element.receiverTypeReference

        // Emit LuaLS @param / @return annotations before the function declaration
        if (fileTranspiler.emitLuaLsAnnotations) {
            for (param in element.valueParameters) {
                val paramName = if (param.isVarArg) "..." else param.name ?: "_"
                val luaType = LuaFileTranspiler.kotlinTypeToLuaLs(param.typeReference?.text)
                writer.line("---@param $paramName $luaType")
            }
            val returnTypeText = element.typeReference?.text
            if (returnTypeText != null && returnTypeText != "Unit") {
                val returnType = LuaFileTranspiler.kotlinTypeToLuaLs(returnTypeText)
                writer.line("---@return $returnType")
            }
        }
        val paramDefaults = fileTranspiler.buildParamDefaults(element, context)

        // Helper to emit default-param initializers at the start of a block body
        fun emitBlock(body: KtBlockExpression) {
            if (paramDefaults.isNotEmpty()) {
                for (line in paramDefaults.lines()) writer.line(line)
            }
            expressionTranspiler.transpileBlock(body, context)
        }

        // Helper to emit expression body with optional defaults
        fun emitExpressionBody(body: org.jetbrains.kotlin.psi.KtExpression) {
            if (paramDefaults.isNotEmpty()) {
                for (line in paramDefaults.lines()) writer.line(line)
            }
            writer.line("return ${expressionTranspiler.asExpression(body, context)}")
        }

        // Determine the transpilation style based on the context
        if (owner != null) {
            // Member function: dispatch based on companion/object status
            val isStatic = element.parent?.parent is KtObjectDeclaration
            val separator = if (isStatic) "." else ":"

            when (val body = element.bodyExpression) {
                is KtBlockExpression -> {
                    writer.beginBlock("function $ownerName$separator$kotlinName($params)")
                    emitBlock(body)
                    writer.endBlock()
                }

                null -> {
                    writer.line("function $ownerName$separator$kotlinName($params) end")
                }

                else -> {
                    writer.beginBlock("function $ownerName$separator$kotlinName($params)")
                    emitExpressionBody(body)
                    writer.endBlock()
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
                        emitBlock(body)
                        writer.endBlock()
                    }

                    null -> {
                        writer.line("function $luaName($extParams) end")
                    }

                    else -> {
                        writer.beginBlock("function $luaName($extParams)")
                        emitExpressionBody(body)
                        writer.endBlock()
                    }
                }
            } else {
                // Class receiver: emit as `function ClassName:name(...)` (colon style). Use the receiver
                // type's @NativeName so the method lands on the engine class table
                // that instances actually use — calls emit `inst:name(...)` and resolve via that metatable.
                // Falls back to the source name for plain Kotlin classes (no @NativeName).
                val baseTypeRaw = receiverText.substringBefore("<").substringBefore("?").trim()
                // Resolved ONCE by the lowering (DECLARED_RECEIVER_NATIVE stamp); the source name is
                // correct for plain Kotlin receivers.
                val baseType = element.declaredReceiverNativeType() ?: baseTypeRaw
                val guarded = baseType != baseTypeRaw
                // A NATIVE class table may not exist yet (hosts create class globals at their
                // own time) or ever (foreign VMs). Install immediately when present, else
                // defer to ktox_flush_global_installs — an unguarded install crashed foreign
                // VMs, and a silent skip left the method permanently nil (pocket2 #86).
                if (guarded) {
                    writer.beginBlock("do")
                    writer.beginBlock("local function __ktox_install()")
                }
                when (val body = element.bodyExpression) {
                    is KtBlockExpression -> {
                        writer.beginBlock("function $baseType:$kotlinName($params)")
                        emitBlock(body)
                        writer.endBlock()
                    }

                    null -> {
                        writer.line("function $baseType:$kotlinName($params) end")
                    }

                    else -> {
                        writer.beginBlock("function $baseType:$kotlinName($params)")
                        emitExpressionBody(body)
                        writer.endBlock()
                    }
                }
                if (guarded) {
                    writer.endBlock()
                    writer.line(
                        "if $baseType ~= nil then __ktox_install() " +
                            "else ktox_defer_global_install(\"$baseType\", __ktox_install) end",
                    )
                    writer.endBlock()
                }
            }
        } else if (element.isLocal) {
            // Local (nested) function: must be `local function` to stay block-scoped in Lua
            when (val body = element.bodyExpression) {
                is KtBlockExpression -> {
                    writer.beginBlock("local function $kotlinName($params)")
                    emitBlock(body)
                    writer.endBlock()
                }

                null -> {
                    writer.line("local function $kotlinName($params) end")
                }

                else -> {
                    writer.beginBlock("local function $kotlinName($params)")
                    emitExpressionBody(body)
                    writer.endBlock()
                }
            }
        } else {
            // Standard top-level function
            when (val body = element.bodyExpression) {
                is KtBlockExpression -> {
                    writer.beginBlock("function $kotlinName($params)")
                    emitBlock(body)
                    writer.endBlock()
                }

                null -> {
                    writer.line("function $kotlinName($params) end")
                }

                else -> {
                    writer.beginBlock("function $kotlinName($params)")
                    emitExpressionBody(body)
                    writer.endBlock()
                }
            }
        }
        writer.line()
    }
}
