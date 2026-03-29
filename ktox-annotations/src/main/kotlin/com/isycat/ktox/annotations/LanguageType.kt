package com.isycat.ktox.annotations

/**
 * Marker interface for ktox transpiler language types.
 *
 * Each language module defines a dedicated sub-interface that callers use with
 * [KtoxLibrarySource] to identify the target language at the annotation site:
 * ```kotlin
 * // In ktox-lua:
 * interface Lua : LanguageType
 * // In ktox-js:
 * interface Js : LanguageType
 * ```
 *
 * At annotation call sites, pass the sub-interface's class literal:
 * ```kotlin
 * @file:KtoxLibrarySource(language = Lua::class)
 * ```
 *
 * **Naming convention**: the ktox plugin derives the language ID from the simple
 * name of the implementing interface, lowercased.  For example, `Lua::class` produces
 * the ID `"lua"` and `Js::class` produces `"js"`.  Sub-interface names must therefore
 * match the expected language ID (case-insensitively) so that the derived ID resolves
 * correctly against descriptor filenames and output paths.
 *
 * Language-specific properties and metadata can be declared on sub-interfaces,
 * making them available to plugin code that inspects the [KClass] at build time.
 */
interface LanguageType
