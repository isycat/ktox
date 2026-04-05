package com.isycat.ktox.dota

import com.isycat.ktox.annotations.LanguageType
import org.gradle.api.provider.Property
import kotlin.reflect.KClass

/**
 * Extension DSL exposed as `kotlinShared { }` in a shared-module build script.
 *
 * A shared module is a Kotlin module whose transpiled output (Lua, JS, etc.) is
 * bundled in the module's JAR and automatically deployed to every consuming module
 * that depends on it — without requiring per-file `@KtoxLibrarySource` annotations.
 *
 * ## Minimal usage
 * ```kotlin
 * plugins {
 *     kotlin("jvm")
 *     id("com.isycat.ktox-dota.shared")
 * }
 *
 * kotlinShared {
 *     outputs = listOf(Lua::class, Js::class)
 *     rootNamespace = "com.example.myaddon"
 * }
 * ```
 *
 * ## Optional per-language overrides
 * After the `kotlinShared {}` block the per-language DSLs (`kotlinToLua {}`,
 * `kotlinToV8Js {}`) are available for fine-grained overrides:
 * ```kotlin
 * kotlinToLua {
 *     skipRequirePackages = setOf("com.example.myaddon.types")
 * }
 * ```
 */
abstract class DotaSharedExtension {
    /**
     * List of target language types to transpile to.
     *
     * Each entry must be a [KClass] of a [LanguageType] sub-interface:
     * - [com.isycat.ktox.lua.Lua]`::class` → Lua (via `com.isycat.ktox.lua` plugin)
     * - [com.isycat.ktox.js.Js]`::class`  → V8/Panorama JS (via `com.isycat.ktox.js.v8` plugin)
     *
     * Defaults to both Lua and JS when not set.
     */
    var outputs: List<KClass<out LanguageType>> = emptyList()

    /**
     * Root Kotlin package namespace shared across all transpile targets.
     *
     * When set, this prefix is stripped from output file paths in every target
     * language so that generated files are relative to the project root rather
     * than the full package hierarchy.
     *
     * Example: `rootNamespace = "com.example.myaddon"` causes
     * `com/example/myaddon/shared/Foo.kt` to be output as `shared/Foo.lua`
     * (or `shared/Foo.js`).
     */
    abstract val rootNamespace: Property<String>

    init {
        rootNamespace.convention("")
    }
}
