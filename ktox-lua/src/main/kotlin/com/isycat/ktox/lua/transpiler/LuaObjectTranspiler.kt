package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtObjectDeclaration

/**
 * Handles Lua object (singleton and companion) transpilation.
 *
 * Companion object handling (expanding members into the parent scope) is
 * managed entirely by the core [KtObjectTranspiler.transpile] default — this
 * transpiler only needs to handle the singleton (non-companion) case.
 */
object LuaObjectTranspiler : KtObjectTranspiler {
    override fun transpileObjectDeclaration(
        element: KtObjectDeclaration,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        // Non-companion object declarations always have a name in valid Kotlin.
        // Companion handling (which may be anonymous) is dealt with in the core transpile().
        val name = element.name ?: return

        // Object declarations are global singletons so they can be accessed from other files. One
        // that extends a class IS an instance of it: built by the base constructor, so it carries the
        // properties that constructor sets and answers an is-check for the whole chain. Emitting a
        // bare table instead left every inherited property nil and every `as?` null, silently
        // (pocket2: eleven side conditions that reported an empty field).
        val base = LuaClassTranspiler.superConstructorCall(element, context)
        writer.line("$name = ${base ?: "{}"}")
        emitInterfaceMembership(element, name, context)
        // A data object prints its name (core's DATA_OBJECT_NAME), and any other object the JVM name it prints before its
        // identity hash (DEFAULT_TO_STRING): its own toString, reached by tostring through the metatable - a base class's
        // already dispatches to it, a bare table is given one.
        (
            element.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DATA_OBJECT_NAME)
                ?: element.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DEFAULT_TO_STRING)
        )?.let { printed ->
            writer.line("function $name:toString() return \"$printed\" end")
            if (base == null) writer.line("setmetatable($name, { __tostring = function(a) return a:toString() end })")
        }
        writer.line()

        transpileObjectMembers(element, context)

        // Interface DEFAULT methods, exactly as for classes: an object inherits nothing at
        // runtime, so `object X : SomeInterface` with only defaults emitted an EMPTY table
        // and every call on it was nil (#155).
        emitInterfaceDefaultMembers(element, name, context)
        writer.line()
    }

    /**
     * A companion's members emit as statics on the enclosing class's table, and inside them `this` (and a
     * `field`, lowered to `this.x`) names that table - `self` is nobody's in a dot-called function: a
     * companion's `var y = "a"; get() = field + "?"` rendered `self.y`, nil at the first read (or a
     * hard index error). A singleton's members go through here too, with nothing to set: the object's
     * own table is their receiver already (see [LuaExpressionTranspiler.transpileThis]).
     */
    override fun transpileObjectMembers(
        element: KtObjectDeclaration,
        context: TranspilerContext,
    ) {
        val fileTranspiler = (context as? LuaFileTranspiler.LuaTranspilerContext)?.fileTranspiler
        // The ENCLOSING class's table, which is where the companion's members and fields are emitted.
        val table = if (element.isCompanion()) (element.parent?.parent as? org.jetbrains.kotlin.psi.KtClass)?.name else null
        if (fileTranspiler == null || table == null) {
            super.transpileObjectMembers(element, context)
            return
        }
        val outer = fileTranspiler.companionScopeTable
        fileTranspiler.companionScopeTable = table
        try {
            super.transpileObjectMembers(element, context)
        } finally {
            fileTranspiler.companionScopeTable = outer
        }
    }
}
