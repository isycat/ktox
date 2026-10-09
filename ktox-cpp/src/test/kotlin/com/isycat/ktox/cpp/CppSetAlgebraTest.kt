package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Kotlin's set algebra — `union`, `intersect`, `subtract` and `containsAll` — EXECUTED under zig c++. Core stamps all
 * four (SET_ALGEBRA_FUNCTIONS and the collection members feed STDLIB_ELIGIBLE), and lua and js lower them, but the C++
 * emitter had no branch for any: the DOT form went out as a verbatim member call on a `ktox::LinkedSet`/`ktox::List`
 * that has no such member, and the INFIX form fell through to the top-level-infix fallback as `union(a, b)` — where
 * `union` is a C++ KEYWORD, so the emission was not even parseable.
 *
 * All three of union/intersect/subtract answer a SET in Kotlin: deduped, in the receiver's encounter order. A concat
 * would answer four elements where Kotlin answers three, so the result is built as a LinkedSet, whose add already
 * dedupes through `eq`. Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppSetAlgebraTest {
    @Test
    fun `infix union intersect and subtract answer a deduped set in encounter order`() {
        val a = setOf(3, 1, 2)
        val b = setOf(2, 4)
        val u = a union b
        val i = a intersect b
        val s = a subtract b
        var uo = ""
        for (x in u) uo = uo + x + ","
        var io = ""
        for (x in i) io = io + x + ","
        var so = ""
        for (x in s) so = so + x + ","
        val kotlin = "" + uo + "|" + io + "|" + so + "|" + u.size + "|" + i.size + "|" + s.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val a = setOf(3, 1, 2)
                val b = setOf(2, 4)
                val u = a union b
                val i = a intersect b
                val s = a subtract b
                var uo = ""
                for (x in u) uo = uo + x + ","
                var io = ""
                for (x in i) io = io + x + ","
                var so = ""
                for (x in s) so = so + x + ","
                return "" + uo + "|" + io + "|" + so + "|" + u.size + "|" + i.size + "|" + s.size
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `the dot form on a list receiver dedupes the same way`() {
        val xs = listOf(3, 1, 2, 3)
        val ys = listOf(2, 4)
        val u = xs.union(ys)
        val i = xs.intersect(ys)
        val s = xs.subtract(ys)
        var uo = ""
        for (x in u) uo = uo + x + ","
        var io = ""
        for (x in i) io = io + x + ","
        var so = ""
        for (x in s) so = so + x + ","
        val kotlin = "" + uo + "|" + io + "|" + so
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf(3, 1, 2, 3)
                val ys = listOf(2, 4)
                val u = xs.union(ys)
                val i = xs.intersect(ys)
                val s = xs.subtract(ys)
                var uo = ""
                for (x in u) uo = uo + x + ","
                var io = ""
                for (x in i) io = io + x + ","
                var so = ""
                for (x in s) so = so + x + ","
                return "" + uo + "|" + io + "|" + so
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `containsAll asks whether every element of the argument is present`() {
        val xs = listOf(1, 2, 3)
        val s = setOf(1, 2)
        val kotlin =
            "" + xs.containsAll(listOf(1, 3)) + "|" + xs.containsAll(listOf(1, 9)) +
                "|" + s.containsAll(listOf(1, 2)) + "|" + s.containsAll(listOf(3))
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf(1, 2, 3)
                val s = setOf(1, 2)
                return "" + xs.containsAll(listOf(1, 3)) + "|" + xs.containsAll(listOf(1, 9)) +
                    "|" + s.containsAll(listOf(1, 2)) + "|" + s.containsAll(listOf(3))
            }
            """,
            kotlin,
        )
    }
}
