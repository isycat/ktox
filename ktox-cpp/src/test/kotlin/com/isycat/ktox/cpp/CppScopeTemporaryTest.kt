package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * `let`, `also` and `apply` on a receiver that is a TEMPORARY — a constructor call, a list literal, an arithmetic
 * result — EXECUTED under zig c++.
 *
 * The runtime's scope helpers took their receiver as `T&`, which a temporary cannot bind to, so `G(3).let { … }` did
 * not compile at all. The same calls on a variable always worked, and are pinned beside them.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
@RunWith(CppProbeBatch::class)
class CppScopeTemporaryTest {
    private class G(
        val n: Int,
    ) {
        var total = n
    }

    @Test
    fun `let on a constructed object`() {
        CppExecutionHarness.assertProbe(
            """
            class G(val n: Int) {
                var total = n
            }

            fun probe(): String = "" + G(3).let { it.n * 2 }
            """,
            "" + G(3).let { it.n * 2 },
        )
    }

    @Test
    fun `let on a list literal and on an arithmetic result`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String = "" + listOf(1, 2, 3).let { it.size } + "," + (4 + 5).let { it * 2 }
            """,
            "" + listOf(1, 2, 3).let { it.size } + "," + (4 + 5).let { it * 2 },
        )
    }

    @Test
    fun `also on a constructed object answers that object`() {
        CppExecutionHarness.assertProbe(
            """
            class G(val n: Int) {
                var total = n
            }

            fun probe(): String {
                val g = G(3).also { it.total += 10 }
                return "" + g.total + "," + g.n
            }
            """,
            G(3).also { it.total += 10 }.let { g -> "" + g.total + "," + g.n },
        )
    }

    @Test
    fun `apply on a constructed object and on a list literal`() {
        CppExecutionHarness.assertProbe(
            """
            class G(val n: Int) {
                var total = n
            }

            fun probe(): String {
                val g = G(3).apply { total += 20 }
                val items = mutableListOf(1).apply { add(2) }
                return "" + g.total + "," + items.size
            }
            """,
            "" + G(3).apply { total += 20 }.total + "," + mutableListOf(1).apply { add(2) }.size,
        )
    }

    @Test
    fun `the same calls on a variable still reach the variable`() {
        CppExecutionHarness.assertProbe(
            """
            class G(val n: Int) {
                var total = n
            }

            fun probe(): String {
                val g = G(1)
                val doubled = g.let { it.n * 2 }
                g.also { it.total += 5 }
                g.apply { total += 7 }
                return "" + doubled + "," + g.total
            }
            """,
            G(1).let { g ->
                val doubled = g.let { it.n * 2 }
                g.also { it.total += 5 }
                g.apply { total += 7 }
                "" + doubled + "," + g.total
            },
        )
    }
}
