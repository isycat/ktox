package com.isycat.ktox.annotations

/**
 * Assigns a native target-language name to a Kotlin element (function, class, property, etc.),
 * and controls whether the element's definition is transpiled.
 *
 * Usage:
 * - Suppress definition, rename references (default / NONE):
 *   `@NativeName("AddNewModifier")` — the element is assumed to already exist in the
 *   target runtime; no definition is emitted, but all references use the native name.
 * - Emit definition with renamed identifier (NORMAL):
 *   `@NativeName("AddNewModifier", TranspileBehavior.NORMAL)` — the definition is transpiled
 *   using the native name, and all references also use the native name.
 * - For property accessors: `@get:NativeName("GetHealth")` or `@set:NativeName("SetHealth")`
 */
@Target(
    AnnotationTarget.PROPERTY,
    AnnotationTarget.PROPERTY_GETTER,
    AnnotationTarget.PROPERTY_SETTER,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.FIELD,
    AnnotationTarget.CLASS,
)
@Retention(AnnotationRetention.RUNTIME)
annotation class NativeName(
    val value: String,
    val transpileBehavior: TranspileBehavior = TranspileBehavior.NONE,
)
