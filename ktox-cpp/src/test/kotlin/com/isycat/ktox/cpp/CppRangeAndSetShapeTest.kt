package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * An operation that answers a Kotlin LIST answers a list, whatever it read, EXECUTED under zig c++. The helpers built
 * their result as the receiver's own type: over a range that did not compile at all (a range cannot be built empty
 * and appended to), and over a set it answered a SET, which drops an element a Kotlin List keeps. Each expected value
 * is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppRangeAndSetShapeTest {
    @Test
    fun `filter, take, drop and reversed over a range answer a list`() {
        val evens = (1..6).filter { it % 2 == 0 }
        val firstTwo = (1..6).take(2)
        val afterThree = (1..6).drop(3)
        val backwards = (1..4).reversed()
        val kotlin =
            evens.joinToString(",") + "|" + firstTwo.joinToString(",") + "|" + afterThree.joinToString(",") + "|" +
                backwards.joinToString(",")
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val evens = (1..6).filter { it % 2 == 0 }
                val firstTwo = (1..6).take(2)
                val afterThree = (1..6).drop(3)
                val backwards = (1..4).reversed()
                return evens.joinToString(",") + "|" + firstTwo.joinToString(",") + "|" +
                    afterThree.joinToString(",") + "|" + backwards.joinToString(",")
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `filter and take over a set answer a list, and plus still keeps the set a set`() {
        val s = setOf(3, 1, 2)
        val kept = s.filter { it > 1 }
        val two = s.take(2)
        val withDuplicate = s.filter { true } + 3
        val stillSet = s + 3
        val kotlin =
            kept.joinToString(",") + "|" + two.joinToString(",") + "|" + withDuplicate.size + "|" + stillSet.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val s = setOf(3, 1, 2)
                val kept = s.filter { it > 1 }
                val two = s.take(2)
                val withDuplicate = s.filter { true } + 3
                val stillSet = s + 3
                return kept.joinToString(",") + "|" + two.joinToString(",") + "|" + withDuplicate.size + "|" +
                    stillSet.size
            }
            """,
            kotlin,
        )
    }
}
