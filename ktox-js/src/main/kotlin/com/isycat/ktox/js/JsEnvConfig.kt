package com.isycat.ktox.js

/**
 * Configuration bundle for all JavaScript environment-specific transpilation settings.
 *
 * Different JS environments (standard ESModules, embedded V8/inline) have different
 * runtime capabilities and APIs.  Rather than scattering individual flags throughout
 * the transpiler chain, all environment-specific knobs are gathered here.
 *
 * @param printlnFunctionName JS function called for Kotlin `println(...)`.
 *        Defaults to `console.log`; consumer plugins override it.
 * @param printFunctionName JS function called for Kotlin `print(...)`.
 *        Defaults to `process.stdout.write`; consumer plugins override it.
 * @param useOptionalChaining When `true`, emit ES2020+ `?.` syntax for safe calls.
 *        When `false` (the default), emit ternary expressions instead, for compatibility
 *        with older embedded V8 engines.
 */
data class JsEnvConfig(
    val printlnFunctionName: String = "console.log",
    val printFunctionName: String = "process.stdout.write",
    val useOptionalChaining: Boolean = false,
)
