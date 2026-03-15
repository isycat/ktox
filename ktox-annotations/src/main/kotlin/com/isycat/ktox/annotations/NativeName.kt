package com.isycat.ktox.annotations

/**
 * Overrides the name used in the transpiled output for the annotated declaration.
 *
 * When applied to a **class**, **interface**, or **enum**, the transpiler emits the
 * provided [value] instead of the Kotlin class name wherever the type is referenced.
 *
 * When applied to a **function**, [value] replaces the Kotlin function name at the
 * call site and at the declaration site.
 *
 * When applied to a **property** with `@get:NativeName` or `@set:NativeName`,
 * the transpiler treats the property access as a function call (getter/setter method)
 * using [value] as the method name instead of emitting a direct field access.
 *
 * This annotation is language-agnostic: the ktox-core resolves it **before** delegating
 * to any language module, so language modules receive the resolved name and must never
 * inspect `@NativeName` themselves.
 *
 * ### Usage examples
 * ```kotlin
 * // Class rename
 * @NativeName("CDOTA_BaseNPC")
 * class BaseNpc
 *
 * // Function rename
 * @NativeName("GetHealth")
 * fun getHealth(): Int = TODO()
 *
 * // Property accessor rename (treated as getter/setter function calls)
 * @get:NativeName("GetHealth")
 * @set:NativeName("SetHealth")
 * var health: Int = 0
 * ```
 */
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.PROPERTY_GETTER,
    AnnotationTarget.PROPERTY_SETTER,
    AnnotationTarget.VALUE_PARAMETER,
    AnnotationTarget.FIELD,
)
@Retention(AnnotationRetention.RUNTIME)
annotation class NativeName(val value: String)
