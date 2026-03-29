package com.isycat.ktox.annotations

import kotlin.reflect.KClass

/**
 * File-level annotation that marks a Kotlin source file as a **ktox library source**.
 *
 * Behaviour depends on the value of [source]:
 *
 * ### Auto-transpile mode (`source = ""`, the default)
 * When no explicit source is provided, the transpiler compiles the annotated
 * Kotlin file to the target language normally.  The output is then bundled as
 * a classpath resource inside the library JAR alongside an auto-generated
 * descriptor (`META-INF/ktox-<language>-library.properties`).  Consumer
 * projects that depend on the JAR automatically receive the pre-compiled source
 * in their output directory without any extra configuration.
 *
 * ### Explicit source mode (`source` provided)
 * When a [source] path is given, the transpiler skips compilation of the
 * annotated file and instead copies the specified pre-existing file to the
 * output directory.  For language targets **not** listed in any
 * `@KtoxLibrarySource` annotation on the file, the transpiler skips the file
 * entirely — no output is produced.
 *
 * ## Source path formats (explicit source mode only)
 * - **Relative path** (no prefix): resolved relative to the Kotlin source file.
 *   Example: `"events.lua"`.
 * - **Classpath resource** (`"classpath:"` prefix): extracted from any JAR on
 *   the compile classpath.
 *   Example: `"classpath:com/isycat/ktox/dota/lib/events.lua"`.
 * - **URL** (`"http://"` or `"https://"` prefix): downloaded at build time.
 *   Example: `"https://example.com/events.lua"`.
 *
 * ## Example — auto-transpile (recommended for library authors)
 * ```kotlin
 * @file:KtoxLibrarySource(language = Lua::class)
 * package com.example.mylib
 *
 * import com.isycat.ktox.annotations.KtoxLibrarySource
 * import com.isycat.ktox.lua.Lua
 *
 * // Real Kotlin implementation — transpiled to Lua and bundled in the JAR.
 * fun onGameEvent(eventName: String, listener: (Any) -> Unit) {
 *     listenToGameEvent(eventName, listener, null)
 * }
 * ```
 *
 * ## Example — explicit in-source Lua file
 * ```kotlin
 * @file:KtoxLibrarySource(language = Lua::class, source = "events.lua")
 * package com.example.mylib
 * ```
 *
 * ## Example — multiple language targets from classpath resources
 * ```kotlin
 * @file:KtoxLibrarySource(language = Lua::class, source = "classpath:com/example/mylib/events.lua")
 * @file:KtoxLibrarySource(language = Js::class,  source = "classpath:com/example/mylib/events.js")
 * package com.example.mylib
 * ```
 */
@Target(AnnotationTarget.FILE)
@Retention(AnnotationRetention.RUNTIME)
@Repeatable
annotation class KtoxLibrarySource(
    /**
     * Target language type — pass the [KClass] of a [LanguageType] sub-interface,
     * e.g. `Lua::class` (from `ktox-lua`) or `Js::class` (from `ktox-js`).
     *
     * Using a class reference instead of a plain string ensures compile-time
     * type-checking and eliminates magic strings at annotation call sites.
     */
    val language: KClass<out LanguageType>,
    /**
     * Path to the pre-existing target-language source file.
     * When empty (the default), the annotated Kotlin file is transpiled normally
     * and the output is bundled in the library JAR automatically.
     * When non-empty, supports relative paths, `"classpath:<resource>"`, and
     * HTTP/HTTPS URLs.
     */
    val source: String = "",
)
