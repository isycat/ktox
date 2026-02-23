package com.isycat.ktox.lua

/**
 * Controls how Kotlin classes are lowered to Lua by the transpiler.
 *
 * Configure via the Gradle extension:
 * ```kotlin
 * kotlinToLua {
 *     defaultClassMode = LuaClassMode.DOTA2_CLASS
 * }
 * ```
 */
enum class LuaClassMode {
    /**
     * Emit classes using the Dota 2 scripting `class({})` idiom:
     * ```lua
     * ClassName = class({})
     * function ClassName:Method(...) end
     * ```
     * Constructor calls (`ClassName(...)`) are not permitted in this mode —
     * the transpiler emits a compile-time error comment.
     */
    DOTA2_CLASS,

    /**
     * Emit classes using plain Lua metatables:
     * ```lua
     * local ClassName = {}
     * ClassName.__index = ClassName
     * function ClassName:new(...)
     *     local self = setmetatable({}, ClassName)
     *     return self
     * end
     * ```
     * Kotlin constructor calls (`ClassName(args)`) are rewritten to
     * `ClassName:new(args)`.
     */
    LUA_METATABLE,
}
