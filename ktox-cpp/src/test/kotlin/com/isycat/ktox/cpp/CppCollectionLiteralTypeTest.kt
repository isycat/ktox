package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A collection literal takes the type the frontend gave it, EXECUTED under zig c++. `listOf(listOf(1, 2))` emitted
 * `ktox::List{ktox::List{1, 2}}`, and C++ deduction prefers the COPY candidate when the single element is the same
 * class template, so the outer literal WAS the inner list: it answered size 2 where Kotlin answers 1, and reading a
 * row out of it did not compile. Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppCollectionLiteralTypeTest {
    @Test
    fun `a list of one list has one element`() {
        val rows = listOf(listOf(1, 2))
        val sets = setOf(setOf(1))
        val maps = listOf(mapOf("a" to 1))
        val kotlin = "" + rows.size + "|" + sets.size + "|" + maps.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val rows = listOf(listOf(1, 2))
                val sets = setOf(setOf(1))
                val maps = listOf(mapOf("a" to 1))
                return "" + rows.size + "|" + sets.size + "|" + maps.size
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a row read out of a list of one list is that row`() {
        val rows = listOf(listOf(1, 2))
        val grid = mutableListOf(mutableListOf<Int>())
        grid[0].add(7)
        val kotlin = "" + rows[0].size + "|" + rows[0][1] + "|" + grid.size + "|" + grid[0].size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val rows = listOf(listOf(1, 2))
                val grid = mutableListOf(mutableListOf<Int>())
                grid[0].add(7)
                return "" + rows[0].size + "|" + rows[0][1] + "|" + grid.size + "|" + grid[0].size
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `an untyped map literal is keyed by its Kotlin key type`() {
        val ages = mapOf("ada" to 36, "alan" to 41)
        val name = "a" + "da"
        val kotlin = "" + ages.containsKey(name) + "|" + ages.getOrDefault(name, 0) + "|" + ages.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val ages = mapOf("ada" to 36, "alan" to 41)
                val name = "a" + "da"
                return "" + ages.containsKey(name) + "|" + ages.getOrDefault(name, 0) + "|" + ages.size
            }
            """,
            kotlin,
        )
    }
}
