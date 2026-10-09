package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * `sortedWith` orders by what the COMPARATOR answers, EXECUTED under zig c++.
 *
 * A Kotlin Comparator answers an Int — negative when the first element comes first, 0 when the two tie — and the
 * emitted call handed it straight to `std::stable_sort`, which asks "is a less than b" and reads every non-zero
 * answer as yes, the 1 that means "a comes SECOND" included. So the sort ordered by neither: a comparator that is
 * just `a - b` answered 4, 1, 5 for 5, 1, 4, with nothing said (and a predicate that calls both a < b and
 * b < a is not the strict weak ordering std::sort requires of what it is given).
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppSortedWithComparatorTest {
    @Test
    fun `a list sorted with a comparator is in the comparator's order`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String = listOf(5, 1, 4, 2).sortedWith { a, b -> a - b }.joinToString(",")
            """,
            listOf(5, 1, 4, 2).sortedWith { a, b -> a - b }.joinToString(","),
        )
    }

    @Test
    fun `a descending comparator reverses the order, and equal elements keep theirs`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val words = listOf("bb", "a", "cc", "d")
                return words.sortedWith { a, b -> b.length - a.length }.joinToString(",")
            }
            """,
            listOf("bb", "a", "cc", "d").sortedWith { a, b -> b.length - a.length }.joinToString(","),
        )
    }

    @Test
    fun `a set sorted with a comparator answers a list in that order`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String = setOf(5, 1, 4, 2).sortedWith { a, b -> a - b }.joinToString(",")
            """,
            setOf(5, 1, 4, 2).sortedWith { a, b -> a - b }.joinToString(","),
        )
    }
}
