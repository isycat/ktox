package com.isycat.ktox.annotations

/**
 * Controls whether the definition of a `@NativeName`-annotated element is transpiled.
 *
 * Used as the optional second parameter of `@NativeName`.
 */
enum class TranspileBehavior {
    /**
     * The definition of the annotated element is **not** transpiled.
     * All transpiled references use the native name.
     *
     * This is the default: the native symbol is assumed to already exist in the
     * target runtime environment.
     */
    NONE,

    /**
     * The definition of the annotated element **is** transpiled, using the
     * native name supplied to `@NativeName`.
     * All transpiled references also use the native name.
     */
    NORMAL,
}
