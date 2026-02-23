package com.isycat.ktox.lua

/**
 * Controls how Kotlin classes are lowered to Lua by the transpiler.
 *
 * Configure the project-level default via the Gradle extension:
 * ```kotlin
 * kotlinToLua {
 *     defaultClassMode = LuaClassMode.DOTA2_CLASS
 * }
 * ```
 *
 * Individual classes can override the project default with the
 * `@com.isycat.ktox.Dota2Class` annotation.
 */
enum class LuaClassMode {
    /**
     * Emit classes using the Dota 2 scripting `class({})` idiom.
     * The engine creates instances — no Lua constructor is generated.
     *
     * ```lua
     * ClassName = class({})
     * function ClassName:OnSpellStart() ... end
     * ```
     *
     * Constructor parameters on the Kotlin class are silently ignored.
     * Kotlin constructor call sites emit plain `ClassName(args)` calls,
     * which work because `class({})` installs a `__call` metamethod.
     *
     * Apply `@Dota2Class` to individual Kotlin classes to use this mode
     * per-class regardless of the project-level default.
     */
    DOTA2_CLASS,

    /**
     * Emit classes using plain Lua metatables with a colon-style `:new()`
     * factory function (default mode):
     *
     * ```lua
     * ClassName = {}
     * ClassName.__index = ClassName
     *
     * function ClassName:new(...)
     *     local self = setmetatable({}, ClassName)
     *     -- initialize fields
     *     return self
     * end
     *
     * function ClassName:Method(...) end
     * ```
     *
     * Kotlin constructor calls (`ClassName(args)`) are rewritten to
     * `ClassName:new(args)`.
     */
    LUA_METATABLE,
}
