package com.isycat.ktox.lua.dota

import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry

/**
 * Handles transpilation of Dota 2 classes marked with `@Dota2Class`.
 * Implements the `class({})` idiom for class declarations and `ClassName(args)` for constructor calls.
 */
class Dota2ClassTranspiler : KtClassTranspiler {
    override fun transpileClassDeclaration(
        cls: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val className = cls.name ?: return

        val superTypes = cls.superTypeListEntries
        val superClass =
            superTypes
                .filterIsInstance<KtSuperTypeCallEntry>()
                .firstOrNull()
                ?.typeReference
                ?.text
                ?.substringBefore("(")

        if (superClass != null) {
            writer.line("$className = class({}, $superClass)")
        } else {
            writer.line("$className = class({})")
        }
        writer.line()

        cls.body?.let { body ->
            for (member in body.declarations) {
                context.transpileDefault(member)
            }
        }
        writer.line()
    }

    override fun transpileInterfaceDeclaration(
        iface: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        // Fall back to default Lua interface lowering
        com.isycat.ktox.lua.transpiler.LuaClassTranspiler
            .transpileInterfaceDeclaration(iface, name, context)
    }

    override fun transpileEnumClassDeclaration(
        enum: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        // Fall back to default Lua enum lowering
        com.isycat.ktox.lua.transpiler.LuaClassTranspiler
            .transpileEnumClassDeclaration(enum, name, context)
    }

    override fun transpileConstructorCall(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String {
        // Dota 2 classes emit a plain ClassName(args) call for construction,
        // because the class({}) idiom installs a __call metamethod.
        val callee = call.calleeExpression?.text ?: return ""
        val exprTranspiler = context.expressionTranspiler as com.isycat.ktox.lua.transpiler.LuaExpressionTranspiler
        val args = exprTranspiler.transpileArgs(call, context)
        return "$callee($args)"
    }
}
