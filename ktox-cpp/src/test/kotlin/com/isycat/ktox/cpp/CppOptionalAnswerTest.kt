package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * `firstOrNull`, `lastOrNull`, `minOrNull` and `maxOrNull` answer a value or nothing, EXECUTED under zig c++.
 *
 * Each was written out at the call site as `c.empty() ? std::nullopt : std::optional{c.front()}`, which does not
 * compile at all: the two branches of a ternary must share a type, and `nullopt_t` is not an `optional<T>`. It went
 * unnoticed because nothing executed one - and under it, the same line named the container TWICE, so a receiver with
 * a side effect had it twice and a literal one was rebuilt. They are functions in the runtime now, each taking the
 * container once, by reference.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppOptionalAnswerTest {
    private fun answers(): String {
        val values = listOf(4, 9, 2)
        val empty = listOf<Int>()
        return "${values.firstOrNull()},${values.lastOrNull()},${values.minOrNull()},${values.maxOrNull()}," +
            "${empty.firstOrNull()},${empty.lastOrNull()},${empty.minOrNull()},${empty.maxOrNull()}"
    }

    private fun withFallbacks(): String {
        val values = listOf(4, 9, 2)
        val empty = listOf<Int>()
        return "${values.firstOrNull() ?: 0},${empty.firstOrNull() ?: 0},${empty.maxOrNull() ?: -1}"
    }

    @Test
    fun `each answers a value or nothing`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val values = listOf(4, 9, 2)
                val empty = listOf<Int>()
                return "${'$'}{values.firstOrNull()},${'$'}{values.lastOrNull()},${'$'}{values.minOrNull()}," +
                    "${'$'}{values.maxOrNull()},${'$'}{empty.firstOrNull()},${'$'}{empty.lastOrNull()}," +
                    "${'$'}{empty.minOrNull()},${'$'}{empty.maxOrNull()}"
            }
            """,
            answers(),
        )
    }

    @Test
    fun `an elvis takes the fallback`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val values = listOf(4, 9, 2)
                val empty = listOf<Int>()
                return "${'$'}{values.firstOrNull() ?: 0},${'$'}{empty.firstOrNull() ?: 0}," +
                    "${'$'}{empty.maxOrNull() ?: -1}"
            }
            """,
            withFallbacks(),
        )
    }

    @Test
    fun `the receiver is evaluated once`() {
        CppExecutionHarness.assertProbe(
            """
            var calls = 0

            fun values(): List<Int> {
                calls += 1
                return listOf(4, 9, 2)
            }

            fun probe(): String {
                val first = values().firstOrNull()
                return "${'$'}first,${'$'}calls"
            }
            """,
            "4,1",
        )
    }
}
