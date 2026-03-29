package com.isycat.ktox.core

/**
 * Runtime language identifier for ktox transpiler plugin code.
 *
 * Used internally by [KtoxTranspileTask] and [KtoxLibrarySources] to derive
 * file-system paths (e.g. output file extensions, descriptor resource names).
 *
 * Language-specific modules add typed companion constants:
 * ```kotlin
 * // In ktox-lua:
 * val LanguageType.Companion.LUA: LanguageType get() = LanguageType("lua")
 * // In ktox-js:
 * val LanguageType.Companion.JS: LanguageType get() = LanguageType("js")
 * ```
 *
 * At annotation sites, use [com.isycat.ktox.annotations.LanguageType] sub-interfaces
 * (e.g. [com.isycat.ktox.lua.Lua]) instead — JVM annotation parameters must be
 * compile-time constants, so [KClass] references are used there rather than this class.
 */
@JvmInline
value class LanguageType(val id: String) {
    companion object
}
