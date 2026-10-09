package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Kotlin's `check`, `require` and `error`, EXECUTED under zig c++.
 *
 * Core classifies all of these stdlib-eligible (KtoxLoweringPass) precisely so an emitter can lower them — its note
 * there records what a bare emission costs: a `ReferenceError` in js, and lua's module loader answering `require`.
 * js lowers all six of the family. This backend has no branch for any of them, and it never rejects an unlowered
 * stdlib call either, so the question this test asks is whether `check(x)` reaches C++ as a call to something that
 * exists at all.
 *
 * Each expected value is what the same Kotlin answers in this JVM: `check` and `error` throw
 * IllegalStateException, `require` throws IllegalArgumentException.
 */
@RunWith(CppProbeBatch::class)
class CppPreconditionTest {
    @Test
    fun `check and error throw an IllegalStateException a clause can take`() {
        val kotlin =
            try {
                check(false) { "boom" }
                "no"
            } catch (e: IllegalStateException) {
                "ise"
            }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                return try {
                    check(false) { "boom" }
                    "no"
                } catch (e: IllegalStateException) {
                    "ise"
                }
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `require throws an IllegalArgumentException a clause can take`() {
        val kotlin =
            try {
                require(false) { "bad" }
                "no"
            } catch (e: IllegalArgumentException) {
                "iae"
            }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                return try {
                    require(false) { "bad" }
                    "no"
                } catch (e: IllegalArgumentException) {
                    "iae"
                }
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `requireNotNull answers the value, unwrapped`() {
        // The *NotNull pair both TEST and ANSWER, and what they answer is the value INSIDE the nullable — a
        // std::optional in this backend. Handing back the optional instead type-checks nowhere the result is used.
        val xs = listOf(1, 2, 3)
        val first: Int = requireNotNull(xs.firstOrNull()) { "none" }
        val kotlin = "" + first
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf(1, 2, 3)
                val first: Int = requireNotNull(xs.firstOrNull()) { "none" }
                return "" + first
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a satisfied precondition answers and does not throw`() {
        val xs = listOf(1, 2, 3)
        require(xs.isNotEmpty()) { "empty" }
        val kotlin = "" + xs.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf(1, 2, 3)
                require(xs.isNotEmpty()) { "empty" }
                return "" + xs.size
            }
            """,
            kotlin,
        )
    }
}
