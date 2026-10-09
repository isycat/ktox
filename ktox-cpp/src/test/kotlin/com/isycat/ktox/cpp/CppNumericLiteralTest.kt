package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Kotlin's numeric LITERALS keep their Kotlin type in C++, EXECUTED under zig c++.
 *
 * The constant renderer trimmed a Long's `L` and a Float's `f` and passed everything else through as written. So a
 * literal took whatever type C++ gives its digits: `var s = 0L` was declared `auto s = 0`, an `int`, and every Long
 * added to it was truncated; `0L until 3L` counted in `int`; `val g = 1f` was the INT `1`, so `g / 2` divided as
 * integers; and `0.1f` was the double `0.1`, so Float arithmetic answered a double's result. A literal Kotlin types
 * as Long because of where it stands — `maxOf(5, big)` — met a 64-bit argument as an `int` and did not build. And
 * Kotlin's digit separators went out verbatim (`1_000_000`), which C++ does not accept.
 *
 * The TYPE of a literal is the frontend's to decide, including where the expected type decides it; this backend
 * renders the type it is given.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case, so a probe that does
 * not build cannot hide what the others answer.
 */
@RunWith(CppProbeBatch::class)
class CppNumericLiteralTest {
    @Test
    fun `a Long accumulator declared from a literal holds Longs`() {
        var s = 0L
        s += 3000000000L
        s += 1
        val kotlin = "" + s
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                var s = 0L
                s += 3000000000L
                s += 1
                return "" + s
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a loop over a Long range counts in Long`() {
        var total = 0L
        for (i in 0L until 3L) total += i * 2000000000
        val kotlin = "" + total
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                var total = 0L
                for (i in 0L until 3L) total += i * 2000000000
                return "" + total
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a literal the expected type makes a Long is a Long`() {
        val big = 3000000000L
        val kotlin = "" + maxOf(5, big) + "," + minOf(big, 7)
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val big = 3000000000L
                return "" + maxOf(5, big) + "," + minOf(big, 7)
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a Float literal is a Float`() {
        var f = 0.1f
        f = f * 3
        val g = 1f
        val kotlin = "" + (f == 0.3f) + "," + (g / 2 == 0.5f)
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                var f = 0.1f
                f = f * 3
                val g = 1f
                return "" + (f == 0.3f) + "," + (g / 2 == 0.5f)
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `digit separators are Kotlin syntax, not C++`() {
        val n = 1_000_000
        val big = 3_000_000_000L
        val d = 1_000.5
        val kotlin = "" + (n + 1) + "," + (big + 1) + "," + (d == 1000.5)
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val n = 1_000_000
                val big = 3_000_000_000L
                val d = 1_000.5
                return "" + (n + 1) + "," + (big + 1) + "," + (d == 1000.5)
            }
            """,
            kotlin,
        )
    }
}
