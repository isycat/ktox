package com.isycat.ktox.lua

import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.lua.transpiler.LuaClassTranspiler
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass

/**
 * Handles transpilation for classes marked with `@CallConstructorClass`.
 * Delegates class and interface declarations to [LuaClassTranspiler], but
 * changes the constructor call format to `ClassName(args)`.
 *
 * When transpiling a class declaration, it also emits a Lua `__call` metamethod
 * so that `ClassName(args)` call syntax works at runtime for Kotlin-transpiled
 * classes (in addition to the existing `ClassName:new(args)` constructor).
 * External Lua classes that already provide their own `__call` metamethod are
 * unaffected — the metamethod simply delegates to `:new()` as a fallback.
 */
class CallConstructorClassTranspiler : KtClassTranspiler {
    override fun transpileClassDeclaration(
        cls: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        LuaClassTranspiler.transpileClassDeclaration(cls, name, context)
        // Emit a __call metamethod so that ClassName(args) works at runtime.
        // setmetatable is applied to the class table itself (not instances), enabling
        // the call syntax that @CallConstructorClass call-sites emit.
        context.writer.line("setmetatable($name, {__call = function(cls, ...) return cls:new(...) end})")
    }

    override fun transpileInterfaceDeclaration(
        iface: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        LuaClassTranspiler.transpileInterfaceDeclaration(iface, name, context)
    }

    override fun transpileEnumClassDeclaration(
        enum: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        LuaClassTranspiler.transpileEnumClassDeclaration(enum, name, context)
    }

    override fun transpileConstructorCall(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String {
        // Use ClassName(args) instead of ClassName:new(args)
        val callee = call.calleeExpression?.text ?: return ""
        val args =
            call.valueArguments.joinToString(", ") {
                context.expression(it.getArgumentExpression())
            }
        return "$callee($args)"
    }
}
