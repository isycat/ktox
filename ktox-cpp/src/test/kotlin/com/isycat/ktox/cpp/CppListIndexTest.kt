package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * removeAt and indexOf on a list, EXECUTED under zig c++. `removeAt(i)` answered the ITERATOR that erase() hands
 * back, which is not a value any Kotlin program reads, and `indexOf(x)` emitted `.find(x)`, a member a list does not
 * have — so both failed the C++ compile. Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppListIndexTest {
    @Test
    fun `removeAt answers the element it took out`() {
        val xs = mutableListOf("a", "b", "c")
        val taken = xs.removeAt(1)
        val kotlin = taken + "|" + xs.size + "|" + xs.joinToString(",")
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = mutableListOf("a", "b", "c")
                val taken = xs.removeAt(1)
                return taken + "|" + xs.size + "|" + xs.joinToString(",")
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `indexOf and lastIndexOf answer the position or minus one`() {
        val xs = listOf(10, 20, 30, 20)
        val first = xs.indexOf(20)
        val last = xs.lastIndexOf(20)
        val missing = xs.indexOf(99)
        val kotlin = "" + first + "|" + last + "|" + missing
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf(10, 20, 30, 20)
                val first = xs.indexOf(20)
                val last = xs.lastIndexOf(20)
                val missing = xs.indexOf(99)
                return "" + first + "|" + last + "|" + missing
            }
            """,
            kotlin,
        )
    }
}
