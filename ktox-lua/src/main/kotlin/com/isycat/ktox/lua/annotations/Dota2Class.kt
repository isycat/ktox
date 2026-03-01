package com.isycat.ktox.lua.annotations

/**
 * Marks a Kotlin class as a Dota 2 engine-bound class, lowered to the
 * `class({})` idiom in Lua.
 *
 * When present, the transpiler emits:
 * ```lua
 * ClassName = class({})
 * function ClassName:Method(...) end
 * ```
 *
 * The engine creates instances; no Lua constructor is generated.
 * Methods are emitted with `:` style as normal.
 *
 * Without this annotation the project-level `defaultClassMode` applies
 * (default: `LuaClassMode.LUA_METATABLE`).
 *
 * Usage:
 * ```kotlin
 * @Dota2Class
 * class FireballAbility {
 *     fun onSpellStart() { ... }
 * }
 * ```
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class Dota2Class
