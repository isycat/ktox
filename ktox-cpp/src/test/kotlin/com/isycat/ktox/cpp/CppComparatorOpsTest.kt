package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * The standard library's COMPARATOR operations, EXECUTED under zig c++.
 *
 * `sortWith`, `maxWith`, `minWith` and their OrNull forms reached no rendering at all, so ordinary Kotlin using any
 * of them did not compile: the emitted code called a method a ktox::List has not got. Loud, unlike `sortedWith`,
 * which was silently wrong until 58bdca2b - but valid Kotlin all the same.
 *
 * Every expected value is what the same Kotlin answers in this JVM, including which of two equal elements Kotlin
 * keeps (the FIRST, for both maxWith and minWith).
 */
@RunWith(CppProbeBatch::class)
class CppComparatorOpsTest {
    @Test
    fun `sortWith orders the list in place`() {
        val sorted = mutableListOf(5, 1, 4, 2).apply { sortWith { a, b -> a - b } }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val values = mutableListOf(5, 1, 4, 2)
                values.sortWith { a, b -> a - b }
                return values.joinToString(",")
            }
            """,
            sorted.joinToString(","),
        )
    }

    @Test
    fun `maxWith and minWith answer by the comparator`() {
        val words = listOf("bb", "a", "cccc", "dd")
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val words = listOf("bb", "a", "cccc", "dd")
                return words.maxWith { a, b -> a.length - b.length } + "," +
                    words.minWith { a, b -> a.length - b.length }
            }
            """,
            words.maxWith { a, b -> a.length - b.length } + "," + words.minWith { a, b -> a.length - b.length },
        )
    }

    @Test
    fun `the OrNull forms answer null for an empty list`() {
        val empty = emptyList<Int>()
        val some = listOf(3, 9, 4)
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val empty = emptyList<Int>()
                val some = listOf(3, 9, 4)
                return "" + empty.maxWithOrNull { a, b -> a - b } + "," + empty.minWithOrNull { a, b -> a - b } +
                    "," + some.maxWithOrNull { a, b -> a - b } + "," + some.minWithOrNull { a, b -> a - b }
            }
            """,
            "" + empty.maxWithOrNull { a, b -> a - b } + "," + empty.minWithOrNull { a, b -> a - b } +
                "," + some.maxWithOrNull { a, b -> a - b } + "," + some.minWithOrNull { a, b -> a - b },
        )
    }
}
