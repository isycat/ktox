package com.isycat.ktox.annotations

/**
 * File-level annotation that marks a Kotlin source file as a **ktox library source**.
 *
 * When the transpiler encounters a file annotated with `@KtoxLibrarySource`, instead of
 * generating the target language output by transpilation, it copies the specified
 * pre-existing target-language file to the output directory at the canonical path derived
 * from the Kotlin package and file name.
 *
 * For language targets **not** listed in any `@KtoxLibrarySource` annotation on the file,
 * the transpiler skips the file entirely — no output is produced. This allows a file to
 * target only a subset of the configured target languages.
 *
 * ## Source resolution
 *
 * The [source] parameter supports three forms:
 * - **Relative path** (no prefix): resolved relative to the Kotlin source file's
 *   parent directory. Example: `"events.lua"`.
 * - **Classpath resource** (`"classpath:"` prefix): extracted from any JAR on the
 *   compile classpath. Example: `"classpath:com/isycat/ktox/dota/lib/events.lua"`.
 * - **URL** (`"http://"` or `"https://"` prefix): downloaded from the network at
 *   build time and cached in the Gradle build directory.
 *   Example: `"https://example.com/events.lua"`.
 *
 * ## Example — hand-written Lua alongside Kotlin definitions
 * ```kotlin
 * @file:KtoxLibrarySource(language = "lua", source = "events.lua")
 * package com.example.mylib
 *
 * fun onGameEvent(eventName: String, listener: (Any) -> Unit) = externalSource()
 * ```
 *
 * ## Example — bundled classpath resource (published library)
 * ```kotlin
 * @file:KtoxLibrarySource(language = "lua", source = "classpath:com/example/mylib/events.lua")
 * @file:KtoxLibrarySource(language = "js",  source = "classpath:com/example/mylib/events.js")
 * package com.example.mylib
 *
 * fun onGameEvent(eventName: String, listener: (Any) -> Unit) = externalSource()
 * ```
 */
@Target(AnnotationTarget.FILE)
@Retention(AnnotationRetention.RUNTIME)
@Repeatable
annotation class KtoxLibrarySource(
    /** Target language identifier, e.g. `"lua"`, `"js"`, `"cpp"`. */
    val language: String,
    /**
     * Path to the pre-existing target-language source file.
     * Supports relative paths, `"classpath:<resource>"`, and HTTP/HTTPS URLs.
     */
    val source: String,
)
