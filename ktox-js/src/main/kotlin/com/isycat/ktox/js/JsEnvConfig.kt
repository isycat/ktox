package com.isycat.ktox.js

/**
 * Configuration bundle for all JavaScript environment-specific transpilation settings.
 *
 * Different JS environments (standard ESModules, V8/inline, Panorama) have different
 * runtime capabilities and APIs.  Rather than scattering individual flags throughout
 * the transpiler chain, all environment-specific knobs are gathered here.
 *
 * @param printlnFunctionName JS function called for Kotlin `println(...)`.
 *        Defaults to `console.log`.  Set to `$.Msg` for Panorama targets.
 * @param printFunctionName JS function called for Kotlin `print(...)`.
 *        Defaults to `process.stdout.write`.  Set to `$.Msg` for Panorama targets.
 * @param useOptionalChaining When `true`, emit ES2020+ `?.` syntax for safe calls.
 *        When `false` (the default), emit ternary expressions instead, for compatibility
 *        with older V8 engines (e.g. Dota 2 Panorama).
 */
data class JsEnvConfig(
    val printlnFunctionName: String = "console.log",
    val printFunctionName: String = "process.stdout.write",
    val useOptionalChaining: Boolean = false,
)
