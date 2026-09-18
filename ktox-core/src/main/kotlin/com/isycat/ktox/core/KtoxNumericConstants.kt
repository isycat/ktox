package com.isycat.ktox.core

/**
 * A numeric type's CONSTANT, as core resolved it: which type declares it, which constant it is, and the value it
 * answers ([KotlinMetadata.NUMERIC_TYPE_CONSTANTS]). Stamped on the read ([KtoxLoweringPass.NUMERIC_CONSTANT]) and
 * written by [KtExpressionTranspiler.numericTypeConstant].
 */
data class NumericTypeConstant(
    val typeName: String,
    val constantName: String,
    val value: String,
) {
    /** Whether the value is one no literal writes — a NaN, an infinity, a Char's bounds — which a language renders. */
    val isSentinel: Boolean get() = value.startsWith("@")
}
