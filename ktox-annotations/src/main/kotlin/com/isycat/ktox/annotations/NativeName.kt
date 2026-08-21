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
 * - Mark a binding whose native name is ALREADY the declaration's own name: `@NativeName` —
 *   the annotation is the MARKER that says "this exists in the target runtime", so it is needed
 *   even when nothing is being renamed, and repeating the name (`@NativeName("PocketUnit")
 *   interface PocketUnit`) says nothing the declaration did not.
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
    /**
     * The name the element carries in the target runtime. Defaults to the element's OWN name —
     * omit it whenever the two agree.
     */
    val value: String = "",
    val transpileBehavior: TranspileBehavior = TranspileBehavior.NONE,
)
