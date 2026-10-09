package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Kotlin's `error(msg)`, EXECUTED under zig c++.
 *
 * Core classifies `error` and `TODO` stdlib-eligible so an emitter can lower them — its note there records that a
 * bare emission is a `ReferenceError` in js "wearing the same message as a working throw". This backend has no
 * branch for either, so `error("boom")` went out as a call to an undeclared `error`, exactly as the precondition
 * family did.
 *
 * `error` throws IllegalStateException in Kotlin, which is what the clause below names. Only STATEMENT position is
 * pinned here: `error` answers `Nothing`, so it is also legal where a value is wanted (`x ?: error("m")`), and that
 * shape needs the jump-elvis lowering rather than this one — its own fix, with its own test.
 */
@RunWith(CppProbeBatch::class)
class CppErrorCallTest {
    @Test
    fun `error throws an IllegalStateException a clause can take`() {
        val kotlin =
            try {
                error("boom")
                "no"
            } catch (e: IllegalStateException) {
                "ise"
            }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                return try {
                    error("boom")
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
    fun `an error that does not run leaves the value alone`() {
        val xs = listOf(1, 2, 3)
        val kotlin =
            try {
                if (xs.isEmpty()) error("empty")
                "" + xs.size
            } catch (e: IllegalStateException) {
                "ise"
            }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf(1, 2, 3)
                return try {
                    if (xs.isEmpty()) error("empty")
                    "" + xs.size
                } catch (e: IllegalStateException) {
                    "ise"
                }
            }
            """,
            kotlin,
        )
    }
}
