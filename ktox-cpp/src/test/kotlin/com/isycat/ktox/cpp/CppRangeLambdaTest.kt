package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A lambda over a RANGE takes each value, EXECUTED under zig c++. `(1..5).map { it * 2 }` did not compile: the
 * emitted block took `auto& it`, a non-const lvalue reference, and a range's iterator answers a prvalue, so no call
 * to the block was viable. Over a list the same block is fine, because there `*begin()` is an lvalue. Each expected
 * value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppRangeLambdaTest {
    @Test
    fun `map and sumOf over a range answer what Kotlin answers`() {
        val doubled = (1..5).map { it * 2 }
        val total = (1..5).sumOf { it }
        val labels = (1..3).map { "" + it + "!" }
        val kotlin = doubled.joinToString(",") + "|" + total + "|" + labels.joinToString(",")
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val doubled = (1..5).map { it * 2 }
                val total = (1..5).sumOf { it }
                val labels = (1..3).map { "" + it + "!" }
                return doubled.joinToString(",") + "|" + total + "|" + labels.joinToString(",")
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a lambda over a list still binds its element`() {
        val xs = listOf(1, 2, 3)
        val doubled = xs.map { it * 2 }
        var seen = ""
        xs.forEach { seen = seen + it }
        val kotlin = doubled.joinToString(",") + "|" + seen
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf(1, 2, 3)
                val doubled = xs.map { it * 2 }
                var seen = ""
                xs.forEach { seen = seen + it }
                return doubled.joinToString(",") + "|" + seen
            }
            """,
            kotlin,
        )
    }
}
