package com.isycat.ktox.lua.dota

import com.isycat.ktox.core.KtTranspilerOverride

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
@KtTranspilerOverride(
    transpilerClass = Dota2ClassTranspiler::class,
    target = AnnotationTarget.CLASS
)
annotation class Dota2Class
