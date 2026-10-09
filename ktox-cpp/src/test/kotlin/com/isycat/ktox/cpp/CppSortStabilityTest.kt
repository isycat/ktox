package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Sorting keeps the order of elements whose keys compare equal, EXECUTED under zig c++. Kotlin's sorted, sortedBy,
 * sortedByDescending and sortedWith are stable; the runtime sorted with std::sort, which is not, so a list sorted by
 * a key that repeats could come out in a different order than Kotlin's for the same input, with exit 0. Each
 * expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppSortStabilityTest {
    @Test
    fun `sorting keeps the order of elements with equal keys`() {
        val items = mutableListOf<String>()
        for (i in 1..40) items.add("" + (i % 4) + ":" + i)
        val byKey = items.sortedBy { it[0] }
        val byLength = items.sortedBy { it.length }
        val byKeyDesc = items.sortedByDescending { it[0] }
        val kotlin = byKey.joinToString(",") + "|" + byLength.joinToString(",") + "|" + byKeyDesc.joinToString(",")
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val items = mutableListOf<String>()
                for (i in 1..40) items.add("" + (i % 4) + ":" + i)
                val byKey = items.sortedBy { it[0] }
                val byLength = items.sortedBy { it.length }
                val byKeyDesc = items.sortedByDescending { it[0] }
                return byKey.joinToString(",") + "|" + byLength.joinToString(",") + "|" + byKeyDesc.joinToString(",")
            }
            """,
            kotlin,
        )
    }
}
