package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Kotlin's `length`, `size` and `count()` are an Int — a SIGNED one — EXECUTED under zig c++.
 *
 * C++'s `size()` answers an unsigned type, so subtracting two of them does not go negative, it WRAPS: `b.length -
 * a.length` answered 4294967295 where Kotlin answers -1, which silently reversed every comparator written that way,
 * and `s.length - 1` on an empty string was a huge positive index rather than -1.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppSizeIsAnIntTest {
    @Test
    fun `subtracting two lengths goes negative`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val short = "ab"
                val long = "abcd"
                val empty = ""
                return "" + (short.length - long.length) + "," + (long.length - short.length) + "," + (empty.length - 1)
            }
            """,
            "" + ("ab".length - "abcd".length) + "," + ("abcd".length - "ab".length) + "," + ("".length - 1),
        )
    }

    @Test
    fun `subtracting two collection sizes goes negative`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val few = listOf(1)
                val many = listOf(1, 2, 3)
                return "" + (few.size - many.size) + "," + (few.count() - many.count()) + "," +
                    (mapOf(1 to "a").size - many.size)
            }
            """,
            "" + (listOf(1).size - listOf(1, 2, 3).size) + "," + (listOf(1).count() - listOf(1, 2, 3).count()) + "," +
                (mapOf(1 to "a").size - listOf(1, 2, 3).size),
        )
    }

    @Test
    fun `a length read on a literal answers the literal's length`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String = "" + "abc".length + "," + "".length + "," + "abc".isEmpty() + "," + "".isEmpty()
            """,
            "" + "abc".length + "," + "".length + "," + "abc".isEmpty() + "," + "".isEmpty(),
        )
    }
}
