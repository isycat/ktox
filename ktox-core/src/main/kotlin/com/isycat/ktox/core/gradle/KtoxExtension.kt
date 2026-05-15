package com.isycat.ktox.core.gradle

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property

/**
 * Base extension DSL shared by all ktox language plugins.
 *
 * Every language plugin extension (Lua, JS, C++, V8Js, Panorama) extends this class so
 * that the two universally-shared settings have a single definition and documented home.
 *
 * See [KtoxTranspileExtension] for additional properties shared by the language-transpile
 * plugins specifically (Lua, JS, C++, V8Js).
 */
abstract class KtoxExtension {
    /**
     * Directory where generated output files are written.
     *
     * Each language plugin sets its own default convention (e.g.
     * `build/generated/lua`, `build/generated/js`). Override in the consumer
     * build script to redirect output to a custom location:
     * ```kotlin
     * kotlinToLua {          // or kotlinToJs / kotlinToCpp / etc.
     *     outputDirectory.set(layout.projectDirectory.dir("out"))
     * }
     * ```
     */
    abstract val outputDirectory: DirectoryProperty

    /**
     * Root package namespace for this project.  When set, this prefix is stripped from
     * output file paths (and from `require`/`import` paths where applicable) so generated
     * output is relative to the project root rather than the full package hierarchy.
     *
     * Example: `rootNamespace.set("com.example.myapp")`
     *
     * Defaults to `""` (no stripping).
     */
    abstract val rootNamespace: Property<String>

    init {
        rootNamespace.convention("")
    }
}

/**
 * Extension DSL shared by all ktox *transpile* plugins (Lua, JS, C++, V8Js).
 *
 * Extends [KtoxExtension] with properties that are relevant to every language
 * that performs Kotlin-source transpilation directly (as opposed to Panorama,
 * which delegates transpilation to the V8Js plugin).
 */
abstract class KtoxTranspileExtension : KtoxExtension() {
    /**
     * Optional package prefix filter.  When non-empty, only source files whose
     * declared package starts with one of the listed prefixes are transpiled.
     * An empty list means "transpile everything."
     *
     * Setting this is most useful for multi-module projects where a single source
     * set contains files for multiple output libraries and you only want to
     * transpile one slice at a time.
     */
    abstract val includePackages: ListProperty<String>

    /**
     * When `true` (the default), the transpile task is wired to depend on
     * `compileKotlin` so that the build fails fast when there are Kotlin
     * compilation errors instead of producing output from broken sources.
     *
     * Set to `false` to decouple the transpiler from Kotlin compilation (e.g.
     * if you want transpilation to succeed even when the project does not
     * compile fully).
     */
    abstract val failOnKotlinErrors: Property<Boolean>

    /**
     * When `true` (the default), any unsupported Kotlin construct encountered
     * during transpilation throws a [com.isycat.ktox.core.KtoxUnsupportedException]
     * with a clear error message, failing the build immediately.
     *
     * Set to `false` to restore the legacy behaviour where unsupported constructs
     * produce comment placeholders or runtime-error calls in the generated output
     * instead of aborting.
     * ```kotlin
     * kotlinToLua {     // or kotlinToJs / kotlinToCpp / kotlinToV8Js
     *     failOnUnsupported.set(false)
     * }
     * ```
     */
    abstract val failOnUnsupported: Property<Boolean>

    init {
        includePackages.convention(emptyList())
        @Suppress("UNCHECKED_CAST")
        failOnKotlinErrors.convention(true)
        @Suppress("UNCHECKED_CAST")
        failOnUnsupported.convention(true)
    }
}
