package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A range whose end is before its start yields nothing, EXECUTED under zig c++. Its iterator compared its current
 * value for INEQUALITY with one past the end, so `3..1` started past its own end and stepping away from it never
 * made the two equal: every walk over such a range ran forever, and the probe timed out. Each expected value is what
 * the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppEmptyRangeTest {
    @Test
    fun `a range that ends before it starts yields nothing`() {
        val empty = (3..1).map { it }
        val emptySum = (3..1).sumOf { it }
        val untilEmpty = (1 until 1).map { it }
        val full = (1..3).map { it }
        val kotlin = "" + empty.size + "|" + emptySum + "|" + untilEmpty.size + "|" + full.size + "|" + full.joinToString(",")
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val empty = (3..1).map { it }
                val emptySum = (3..1).sumOf { it }
                val untilEmpty = (1 until 1).map { it }
                val full = (1..3).map { it }
                return "" + empty.size + "|" + emptySum + "|" + untilEmpty.size + "|" + full.size + "|" +
                    full.joinToString(",")
            }
            """,
            kotlin,
        )
    }
}
