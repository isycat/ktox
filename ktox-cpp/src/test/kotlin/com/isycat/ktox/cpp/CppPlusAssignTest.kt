package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * `+=` and `-=` on a mutable collection change THAT collection, EXECUTED under zig c++. Kotlin resolves them to
 * plusAssign/minusAssign — an add in place — so every name holding the collection sees the change; the emission
 * rebound the name to a fresh collection instead, which does not compile for a `val` and leaves the other names on
 * the old collection for a `var`. Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppPlusAssignTest {
    @Test
    fun `plusAssign on a val list is seen through every name holding it`() {
        val xs = mutableListOf(1)
        val alias = xs
        xs += 2
        xs += 3
        xs -= 1
        val kotlin = "" + xs.size + "|" + alias.size + "|" + alias.joinToString(",")
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = mutableListOf(1)
                val alias = xs
                xs += 2
                xs += 3
                xs -= 1
                return "" + xs.size + "|" + alias.size + "|" + alias.joinToString(",")
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `plusAssign on a val set and map changes the one they hold`() {
        val s = mutableSetOf(1)
        val sAlias = s
        s += 2
        s += 1
        val m = mutableMapOf<String, Int>()
        val mAlias = m
        m += ("a" to 1)
        val kotlin = "" + s.size + "|" + sAlias.size + "|" + m.size + "|" + mAlias.size + "|" + mAlias["a"]
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val s = mutableSetOf(1)
                val sAlias = s
                s += 2
                s += 1
                val m = mutableMapOf<String, Int>()
                val mAlias = m
                m += ("a" to 1)
                return "" + s.size + "|" + sAlias.size + "|" + m.size + "|" + mAlias.size + "|" + mAlias["a"]
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `plus on a read-only var rebinds that name only`() {
        var xs: List<Int> = listOf(1)
        val kept = xs
        xs = xs + 2
        val kotlin = "" + xs.size + "|" + kept.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                var xs: List<Int> = listOf(1)
                val kept = xs
                xs = xs + 2
                return "" + xs.size + "|" + kept.size
            }
            """,
            kotlin,
        )
    }
}
