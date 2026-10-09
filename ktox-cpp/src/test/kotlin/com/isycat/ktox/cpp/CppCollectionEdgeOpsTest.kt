package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Collection operations ktox-cpp did not compile - CppRefusedCollectionOpsTest recorded them as missing from
 * ktox::List: `elementAt`, `single`, `partition`, `listOfNotNull`, a lambda whose whole body is a comparison, and an
 * `if` expression joining a String and a String?. EXECUTED under zig c++; every expected value is what the same
 * Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppCollectionEdgeOpsTest {
    private fun elementAtProbe(): String {
        val items = listOf("a", "b", "c")
        val inRange = items.elementAt(1)
        var outOfRange = "?"
        try {
            outOfRange = items.elementAt(5)
        } catch (e: IndexOutOfBoundsException) {
            outOfRange = "ioobe"
        }
        val orNull = items.elementAtOrNull(5)
        val orElse = items.elementAtOrElse(5) { "e" + it }
        return inRange + "|" + outOfRange + "|" + orNull + "|" + orElse
    }

    private fun singleOf(items: List<Int>): String {
        try {
            return "" + items.single()
        } catch (e: NoSuchElementException) {
            return "nsee"
        } catch (e: IllegalArgumentException) {
            return "iae"
        }
    }

    private fun singleOver(items: List<Int>): String {
        try {
            return "" + items.single { it > 1 }
        } catch (e: NoSuchElementException) {
            return "nsee"
        } catch (e: IllegalArgumentException) {
            return "iae"
        }
    }

    private fun singleProbe(): String =
        singleOf(listOf(7)) + "|" + singleOf(listOf()) + "|" + singleOf(listOf(1, 2)) + "|" +
            listOf(7).singleOrNull() + "|" + listOf<Int>().singleOrNull() + "|" + listOf(1, 2).singleOrNull() + "|" +
            singleOver(listOf(1, 2)) + "|" + singleOver(listOf(1)) + "|" + singleOver(listOf(2, 3)) + "|" +
            listOf(1, 2).singleOrNull { it > 1 } + "|" + listOf(2, 3).singleOrNull { it > 1 }

    private fun partitionProbe(): String {
        val (evens, odds) = listOf(1, 2, 3, 4, 5).partition { it % 2 == 0 }
        return evens.joinToString(",") + "|" + odds.joinToString(",")
    }

    private fun listOfNotNullProbe(): String {
        val maybe: Int? = null
        val sure: Int? = 5
        return listOfNotNull(1, null, 3).joinToString(",") + "|" + listOfNotNull(maybe, sure).joinToString(",") + "|" +
            setOfNotNull(1, null, 1, 3).joinToString(",") + "|" + listOfNotNull("a", null).joinToString(",")
    }

    private fun countComparisonProbe(): String {
        val items: List<Int?> = listOf(1, null, 3, null)
        return "" + items.count { it == null } + "|" + items.count { it != null }
    }

    private fun label(x: String?): String = if (x == null) "-" else x

    private fun ifExpressionProbe(): String = label(null) + "|" + label("v")

    @Test
    fun `elementAt answers the element and throws past the end`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val items = listOf("a", "b", "c")
                val inRange = items.elementAt(1)
                var outOfRange = "?"
                try {
                    outOfRange = items.elementAt(5)
                } catch (e: IndexOutOfBoundsException) {
                    outOfRange = "ioobe"
                }
                val orNull = items.elementAtOrNull(5)
                val orElse = items.elementAtOrElse(5) { "e" + it }
                return inRange + "|" + outOfRange + "|" + orNull + "|" + orElse
            }
            """,
            elementAtProbe(),
        )
    }

    @Test
    fun `single answers the only element and throws two different ways`() {
        CppExecutionHarness.assertProbe(
            """
            fun singleOf(items: List<Int>): String {
                try {
                    return "" + items.single()
                } catch (e: NoSuchElementException) {
                    return "nsee"
                } catch (e: IllegalArgumentException) {
                    return "iae"
                }
            }

            fun singleOver(items: List<Int>): String {
                try {
                    return "" + items.single { it > 1 }
                } catch (e: NoSuchElementException) {
                    return "nsee"
                } catch (e: IllegalArgumentException) {
                    return "iae"
                }
            }

            fun probe(): String =
                singleOf(listOf(7)) + "|" + singleOf(listOf()) + "|" + singleOf(listOf(1, 2)) + "|" +
                    listOf(7).singleOrNull() + "|" + listOf<Int>().singleOrNull() + "|" + listOf(1, 2).singleOrNull() + "|" +
                    singleOver(listOf(1, 2)) + "|" + singleOver(listOf(1)) + "|" + singleOver(listOf(2, 3)) + "|" +
                    listOf(1, 2).singleOrNull { it > 1 } + "|" + listOf(2, 3).singleOrNull { it > 1 }
            """,
            singleProbe(),
        )
    }

    @Test
    fun `partition splits by the predicate`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val (evens, odds) = listOf(1, 2, 3, 4, 5).partition { it % 2 == 0 }
                return evens.joinToString(",") + "|" + odds.joinToString(",")
            }
            """,
            partitionProbe(),
        )
    }

    @Test
    fun `listOfNotNull and setOfNotNull drop the nulls`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val maybe: Int? = null
                val sure: Int? = 5
                return listOfNotNull(1, null, 3).joinToString(",") + "|" + listOfNotNull(maybe, sure).joinToString(",") + "|" +
                    setOfNotNull(1, null, 1, 3).joinToString(",") + "|" + listOfNotNull("a", null).joinToString(",")
            }
            """,
            listOfNotNullProbe(),
        )
    }

    @Test
    fun `a lambda whose whole body is a comparison answers it`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val items: List<Int?> = listOf(1, null, 3, null)
                return "" + items.count { it == null } + "|" + items.count { it != null }
            }
            """,
            countComparisonProbe(),
        )
    }

    @Test
    fun `an if expression joins a String and a String?`() {
        CppExecutionHarness.assertProbe(
            """
            fun label(x: String?): String = if (x == null) "-" else x

            fun probe(): String = label(null) + "|" + label("v")
            """,
            ifExpressionProbe(),
        )
    }
}
