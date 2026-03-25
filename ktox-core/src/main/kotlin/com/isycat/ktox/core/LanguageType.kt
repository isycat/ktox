package com.isycat.ktox.core

/**
 * Strong-typed language identifier for ktox transpiler targets.
 *
 * This is a value wrapper around a plain string so that language-specific code
 * avoids magic strings in task and plugin logic. The actual annotation
 * (`@KtoxLibrarySource`) still takes a plain [String] because JVM annotation
 * values must be compile-time constants.
 *
 * Language-specific modules extend [companion] with their own constants:
 * ```kotlin
 * // In ktox-lua:
 * val LanguageType.Companion.LUA: LanguageType get() = LanguageType("lua")
 * // In ktox-js:
 * val LanguageType.Companion.JS: LanguageType get() = LanguageType("js")
 * ```
 */
@JvmInline
value class LanguageType(val id: String) {
    companion object
}
