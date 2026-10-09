package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A descending range used as a VALUE, EXECUTED under zig c++. `downTo` has always emitted `ktox::range_down_to(…)`,
 * which the runtime did not define, so `(5 downTo 1).map { }` did not compile — only the counted `for` loop form
 * worked, because that never builds a range at all. Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppDownToTest {
    @Test
    fun `a descending range yields its values from start down to end`() {
        val down = (5 downTo 1).map { it }
        val total = (5 downTo 1).sumOf { it }
        val none = (1 downTo 5).map { it }
        val up = (1..3).map { it }
        var loop = ""
        for (i in 3 downTo 1) loop = loop + i
        val kotlin =
            down.joinToString(",") + "|" + total + "|" + none.size + "|" + up.joinToString(",") + "|" + loop
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val down = (5 downTo 1).map { it }
                val total = (5 downTo 1).sumOf { it }
                val none = (1 downTo 5).map { it }
                val up = (1..3).map { it }
                var loop = ""
                for (i in 3 downTo 1) loop = loop + i
                return down.joinToString(",") + "|" + total + "|" + none.size + "|" + up.joinToString(",") + "|" + loop
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `membership in a descending range answers as Kotlin does`() {
        val inside = 3 in 5 downTo 1
        val below = 0 in 5 downTo 1
        val above = 6 in 5 downTo 1
        val kotlin = "" + inside + "|" + below + "|" + above
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val inside = 3 in 5 downTo 1
                val below = 0 in 5 downTo 1
                val above = 6 in 5 downTo 1
                return "" + inside + "|" + below + "|" + above
            }
            """,
            kotlin,
        )
    }
}
