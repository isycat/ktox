package com.isycat.ktox.annotations

/**
 * Strong-typed language identifier for ktox transpiler targets.
 *
 * Language-specific modules extend [companion] with their own typed constants:
 * ```kotlin
 * // In ktox-lua:
 * val LanguageType.Companion.LUA: LanguageType get() = LanguageType("lua")
 * // In ktox-js:
 * val LanguageType.Companion.JS: LanguageType get() = LanguageType("js")
 * ```
 *
 * Because JVM annotation member types are restricted to compile-time constants,
 * [KtoxLibrarySource.language] is declared as `String`. Use [LanguageType.id]
 * (e.g. `LanguageType.LUA.id`) at annotation call sites rather than raw string
 * literals to avoid magic strings:
 * ```kotlin
 * // Prefer:
 * @file:KtoxLibrarySource(LanguageType.LUA.id)
 * // Over:
 * @file:KtoxLibrarySource("lua")
 * ```
 */
@JvmInline
value class LanguageType(
    val id: String,
) {
    companion object
}
