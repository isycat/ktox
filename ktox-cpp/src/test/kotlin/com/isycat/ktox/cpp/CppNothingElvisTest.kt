package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * An elvis whose right side NEVER COMPLETES — `x ?: error("m")` — EXECUTED under zig c++.
 *
 * Core already knows this shape: `lhs ?: <jump>` cannot be an expression, because the right side is a statement, so
 * it lowers to a null-guard, and all three backends implement that. What decides it is [isJumpExpression], which
 * names four PSI shapes — `return`, `throw`, `break`, `continue` — while stating the rule they share: type
 * `Nothing`, legal as a Kotlin expression, never a value in a target language. A `Nothing`-returning CALL meets that
 * rule and was not recognised, so it fell through to the expression form: `x.value_or(throw …)` here, where a
 * throw-expression is `void` and ill-formed as an argument, and which would evaluate the failure branch
 * unconditionally besides.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppNothingElvisTest {
    @Test
    fun `an elvis defaulting to error throws, and is caught by its Kotlin type`() {
        val kotlin =
            try {
                val missing: Int? = null
                val v: Int = missing ?: error("no value")
                "" + v
            } catch (e: IllegalStateException) {
                "ise"
            }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                return try {
                    val missing: Int? = null
                    val v: Int = missing ?: error("no value")
                    "" + v
                } catch (e: IllegalStateException) {
                    "ise"
                }
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `an elvis whose left side has a value never runs the default`() {
        val present: Int? = 7
        val v: Int = present ?: error("no value")
        val kotlin = "" + v
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val present: Int? = 7
                val v: Int = present ?: error("no value")
                return "" + v
            }
            """,
            kotlin,
        )
    }
}
