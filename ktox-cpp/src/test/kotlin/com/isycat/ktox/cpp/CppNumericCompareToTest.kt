package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * `a.compareTo(b)` on NUMBERS, EXECUTED under zig c++.
 *
 * The languages route a standard-library call by NAME, and Kotlin registers `compareTo` as a String member, so a
 * numeric receiver took the STRING comparer: C++ called a method an `int32_t` has not got. Core stamps which receiver
 * is a number and the languages render the numeric comparison (the twins are LuaNumericCompareToTest and
 * JsNumericCompareToTest).
 *
 * Every expected value is what the same Kotlin answers in this JVM — Kotlin's number comparison is a TOTAL order, so
 * a NaN is greater than every number and equal to itself, and -0.0 is less than 0.0, none of which `<` answers.
 */
@RunWith(CppProbeBatch::class)
class CppNumericCompareToTest {
    @Test
    fun `comparing numbers answers Kotlin's own -1, 0 and 1`() {
        val small = 1
        val big = 3
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val small = 1
                val big = 3
                return "" + small.compareTo(big) + "," + big.compareTo(small) + "," + small.compareTo(1) +
                    "," + 2.5.compareTo(2.5) + "," + 2.5.compareTo(1.5) + "," + 7L.compareTo(9L) +
                    "," + small.compareTo(1.5)
            }
            """,
            "" + small.compareTo(big) + "," + big.compareTo(small) + "," + small.compareTo(1) +
                "," + 2.5.compareTo(2.5) + "," + 2.5.compareTo(1.5) + "," + 7L.compareTo(9L) +
                "," + small.compareTo(1.5),
        )
    }

    @Test
    fun `a NaN and a negative zero compare as Kotlin's total order, not as a bare less-than`() {
        val nan = 0.0 / 0.0
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val nan = 0.0 / 0.0
                return "" + nan.compareTo(1.0) + "," + 1.0.compareTo(nan) + "," + nan.compareTo(nan) +
                    "," + (-0.0).compareTo(0.0) + "," + 0.0.compareTo(-0.0) + "," + 0.0.compareTo(0.0)
            }
            """,
            "" + nan.compareTo(1.0) + "," + 1.0.compareTo(nan) + "," + nan.compareTo(nan) +
                "," + (-0.0).compareTo(0.0) + "," + 0.0.compareTo(-0.0) + "," + 0.0.compareTo(0.0),
        )
    }

    @Test
    fun `a comparator written as a compareTo lambda sorts`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String = listOf(5, 1, 4).sortedWith { a, b -> a.compareTo(b) }.joinToString(",")
            """,
            listOf(5, 1, 4).sortedWith { a, b -> a.compareTo(b) }.joinToString(","),
        )
    }
}
