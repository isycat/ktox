package com.isycat.ktox.annotations

/**
 * Marks a top-level `val`/`var` or `fun` declaration so that every **reference** to
 * it in the transpiled output is replaced with [value] as a literal string, and
 * the declaration itself is **not emitted** at all.
 *
 * This is the primary mechanism for binding a Kotlin name to an already-existing
 * value in the target runtime without generating any declaration code.  It is
 * especially useful for Dota 2 / game-engine APIs where constants such as
 * `DOTA_GAMEMODE_AP` already exist in the Lua runtime and must not be redeclared.
 *
 * The ktox-core handles the skip decision (whether to emit the declaration)
 * language-agnostically in `KtFunctionTranspiler.transpile()` and
 * `KtPropertyTranspiler.transpile()`.  Language expression transpilers use the
 * companion utility `KtFileTranspiler.collectReplaceReferencesMap()` to obtain the
 * name→literal map for inline substitution at call/reference sites.
 *
 * ### Usage example
 * ```kotlin
 * @ReplaceReferencesWithLiteral("DOTA_GAMEMODE_AP")
 * val GamemodeAllPick: Int = 0
 * ```
 * Every reference to `GamemodeAllPick` in the transpiled output becomes the bare
 * token `DOTA_GAMEMODE_AP`; the declaration line is omitted entirely.
 */
@Target(AnnotationTarget.PROPERTY, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class ReplaceReferencesWithLiteral(val value: String)
