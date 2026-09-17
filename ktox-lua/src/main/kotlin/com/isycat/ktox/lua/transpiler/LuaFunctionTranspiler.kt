package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtFunctionTranspiler
import com.isycat.ktox.core.KtoxUnsupportedException
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredExtensionFreeName
import com.isycat.ktox.core.declaredExtensionOverloadSuffix
import com.isycat.ktox.core.declaredExtensionReceiverPrefix
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.kotlinLine
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration

/**
 * Handles Lua function (top-level and method) transpilation.
 */
object LuaFunctionTranspiler : KtFunctionTranspiler {
    /**
     * A further name a member answers to — `function C:f(...) return self:f_Int(...) end` — in the
     * table its definition sits in, colon or dot as that definition is.
     */
    override fun transpileMemberAlias(
        element: KtNamedFunction,
        name: String,
        alias: String,
        context: TranspilerContext,
    ) {
        val owner = context.expressionTranspiler.getOwnerClass() ?: return
        val ownerName = owner.declaredNativeName() ?: owner.name ?: return
        val objectOwner = element.parent?.parent as? KtObjectDeclaration
        val isStatic = objectOwner != null && (objectOwner.isCompanion() || objectOwner.superTypeListEntries.isEmpty())
        val forward = if (isStatic) "${luaDot(ownerName, name)}(...)" else luaMethodCall("self", name, "...")
        context.writer.line("${luaMethodHeader(ownerName, if (isStatic) "." else ":", alias, "...")} return $forward end")
    }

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
            // `fun defaultScript()` (no parameters) is the Lua script entry point —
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
                val paramName = if (fileTranspiler.isRestParameter(element, param)) "..." else param.name ?: "_"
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

        // Determine the transpilation style based on the context. A LOCAL function sits in a body
        // and transpiles in that body's context — its owner is the enclosing class, whose `self`
        // is an upvalue inside it — but it is no member of that class: it declares `local`.
        if (owner != null && !element.isLocal) {
            // Member function: dispatch based on companion/object status. An object WITH
            // supertypes is INSTANCE-LIKE (#152) — its members define COLON so interface-typed
            // vals/params dispatch correctly; plain objects and companions stay dot-static.
            val objectOwner = element.parent?.parent as? KtObjectDeclaration
            val isStatic =
                objectOwner != null &&
                    (objectOwner.isCompanion() || objectOwner.superTypeListEntries.isEmpty())
            val separator = if (isStatic) "." else ":"
            // Reserved-word names (`or`, `then`) take the bracket form — see [luaMethodHeader].
            val header = luaMethodHeader(ownerName ?: "", separator, kotlinName, params)

            when (val body = element.bodyExpression) {
                is KtBlockExpression -> {
                    writer.beginBlock(header)
                    emitBlock(body)
                    writer.endBlock()
                }

                null -> {
                    writer.line("$header end")
                }

                else -> {
                    writer.beginBlock(header)
                    emitExpressionBody(body)
                    writer.endBlock()
                }
            }
        } else if (receiverTypeRef != null) {
            // Extension function: dispatch on receiver type.
            val receiverText = receiverTypeRef.text
            val prefix = LuaFileTranspiler.luaExtensionPrefix(receiverText)
            // CLASS receivers emit the same FREE form as primitives
            // (`function <Prefix>_<name>(self, ...)`): host class tables may never exist as
            // globals (an install onto one load-crashed the module when the global was nil,
            // pocket2 #95; a deferred install left the method nil in foreign VMs, #86),
            // value-class instances are raw numbers/strings (#92), and a NETWORKED table carries
            // no metatable for a colon call to dispatch through (#247). Call sites route through
            // the extension routing map exactly like extension properties.
            val freePrefix = if (prefix == null) element.declaredExtensionReceiverPrefix() else null
            if (prefix != null || freePrefix != null) {
                // The overload-aware name is CORE's (stamped at lowering); the plain form is the
                // fallback for a primitive-receiver prefix, which has no overload set to consult.
                val luaName =
                    element.declaredExtensionFreeName()
                        ?: "${prefix ?: freePrefix}_$kotlinName${element.declaredExtensionOverloadSuffix()}"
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
                // A receiver CORE could name no free face for (an unbounded type parameter):
                // emit as `function T:name(...)` (colon style). Every class receiver takes the
                // free face above.
                val baseType = receiverText.substringBefore("<").substringBefore("?").trim()
                // Reserved-word names take the bracket form — see [luaMethodHeader].
                val header = luaMethodHeader(baseType, ":", kotlinName, params)
                when (val body = element.bodyExpression) {
                    is KtBlockExpression -> {
                        writer.beginBlock(header)
                        emitBlock(body)
                        writer.endBlock()
                    }

                    null -> {
                        writer.line("$header end")
                    }

                    else -> {
                        writer.beginBlock(header)
                        emitExpressionBody(body)
                        writer.endBlock()
                    }
                }
            }
        } else if (element.isLocal) {
            // Local (nested) function: must be `local function` to stay block-scoped in Lua. Its
            // name is the statement's own identifier, which Lua's grammar spells only for a
            // non-keyword — there is no bracket form for a local, so a reserved-word name is
            // refused here rather than emitted as the load-time syntax error the whole file dies of.
            if (kotlinName in LUA_KEYWORDS) {
                throw KtoxUnsupportedException(
                    "ktox: local function '$kotlinName' (${element.containingKtFile.name} line " +
                        "${element.kotlinLine()}) is named with a Lua reserved word, which a " +
                        "`local function` cannot carry — rename it.",
                )
            }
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
            // Standard top-level function. Its name is the statement's own identifier, and lua's
            // grammar spells `function <name>` only for a non-keyword — `function repeat(x)` is the
            // load-time syntax error the whole file dies of — so a reserved-word name is refused
            // here, as the local function's is.
            if (kotlinName in LUA_KEYWORDS) {
                throw KtoxUnsupportedException(
                    "ktox: top-level function '$kotlinName' (${element.containingKtFile.name} line " +
                        "${element.kotlinLine()}) is named with a Lua reserved word, which a " +
                        "`function` statement cannot carry — rename it.",
                )
            }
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
