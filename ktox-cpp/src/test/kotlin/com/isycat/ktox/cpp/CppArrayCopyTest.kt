package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Kotlin's array COPY and CONVERSION calls, EXECUTED under zig c++.
 *
 * None of them had a lowering in this backend. Core registers the whole family, but no arm claimed any of it, so each
 * went out as a member call on a ktox::List that declares no such member — `xs.copyOfRange(1, 3)`, `xs.copyOf()`,
 * `xs.asList()`, `xs.toIntArray()`, `xs.sortedArray()` — and a program making any of those calls could not be built.
 *
 * The semantics are Kotlin's, and they differ from call to call: `copyOf(n)` pads with the element's default and a
 * negative size is a NegativeArraySizeException; `copyOfRange` checks its end, then its order, then a negative start
 * (an ArrayIndexOutOfBoundsException), which is not `subList`'s order; `asList` is a VIEW of the array; every other
 * conversion is a COPY.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each call is its own case, so one that does not
 * build cannot hide what the others answer.
 */
@RunWith(CppProbeBatch::class)
class CppArrayCopyTest {
    @Test
    fun `copyOf is a copy of the array`() {
        val x = intArrayOf(1, 2)
        val y = x.copyOf()
        x[0] = 9
        val kotlin = "" + y[0] + "," + y.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val x = intArrayOf(1, 2)
                val y = x.copyOf()
                x[0] = 9
                return "" + y[0] + "," + y.size
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `copyOf with a size truncates, or pads with the element default`() {
        val a = intArrayOf(1, 2, 3)
        val padded = a.copyOf(5)
        val flags = booleanArrayOf(true).copyOf(2)
        val names = arrayOf("a").copyOf(3)
        val kotlin =
            "" + padded[3] + padded[4] + padded.size + "," + a.copyOf(2).size + "," + flags[1] + "," + names[0] + "," +
                (names[2] == null)
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val a = intArrayOf(1, 2, 3)
                val padded = a.copyOf(5)
                val flags = booleanArrayOf(true).copyOf(2)
                val names = arrayOf("a").copyOf(3)
                return "" + padded[3] + padded[4] + padded.size + "," + a.copyOf(2).size + "," + flags[1] + "," +
                    names[0] + "," + (names[2] == null)
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `copyOf with a negative size is Kotlin's NegativeArraySizeException`() {
        val kotlin =
            try {
                "" + intArrayOf(1).copyOf(-1).size
            } catch (e: NegativeArraySizeException) {
                "NegativeArraySizeException"
            } catch (e: IllegalArgumentException) {
                "IllegalArgumentException"
            }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String =
                try {
                    "" + intArrayOf(1).copyOf(-1).size
                } catch (e: NegativeArraySizeException) {
                    "NegativeArraySizeException"
                } catch (e: IllegalArgumentException) {
                    "IllegalArgumentException"
                }
            """,
            kotlin,
        )
    }

    @Test
    fun `copyOfRange checks its end, then its order, then a negative start`() {
        val a = intArrayOf(1, 2, 3)
        val kotlin =
            rangeFace { a.copyOfRange(1, 3).size } + "/" + rangeFace { a.copyOfRange(0, 9).size } + "/" +
                rangeFace { a.copyOfRange(3, 1).size } + "/" + rangeFace { a.copyOfRange(-1, 2).size } + "/" +
                rangeFace { a.copyOfRange(-1, -2).size }
        CppExecutionHarness.assertProbe(
            """
            fun rangeFace(block: () -> Int): String =
                try {
                    "" + block()
                } catch (e: ArrayIndexOutOfBoundsException) {
                    "ArrayIndexOutOfBoundsException"
                } catch (e: IndexOutOfBoundsException) {
                    "IndexOutOfBoundsException"
                } catch (e: IllegalArgumentException) {
                    "IllegalArgumentException"
                }

            fun probe(): String {
                val a = intArrayOf(1, 2, 3)
                return rangeFace { a.copyOfRange(1, 3).size } + "/" + rangeFace { a.copyOfRange(0, 9).size } + "/" +
                    rangeFace { a.copyOfRange(3, 1).size } + "/" + rangeFace { a.copyOfRange(-1, 2).size } + "/" +
                    rangeFace { a.copyOfRange(-1, -2).size }
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `asList is a view of the array`() {
        val x = intArrayOf(1, 2, 3)
        val l = x.asList()
        x[0] = 9
        val kotlin = "" + l[0] + "," + l.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val x = intArrayOf(1, 2, 3)
                val l = x.asList()
                x[0] = 9
                return "" + l[0] + "," + l.size
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `the to-array conversions are copies`() {
        val l = mutableListOf(1, 2)
        val a = l.toIntArray()
        val t = l.toTypedArray()
        val b = listOf(true, false).toBooleanArray()
        l[0] = 9
        val kotlin = "" + a[0] + t[0] + a.size + t.size + "," + b[0]
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val l = mutableListOf(1, 2)
                val a = l.toIntArray()
                val t = l.toTypedArray()
                val b = listOf(true, false).toBooleanArray()
                l[0] = 9
                return "" + a[0] + t[0] + a.size + t.size + "," + b[0]
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `sortedArray and sortedArrayDescending answer new sorted arrays`() {
        val x = intArrayOf(3, 1, 2)
        val s = x.sortedArray()
        val d = x.sortedArrayDescending()
        val kotlin = "" + s[0] + s[2] + "," + d[0] + d[2] + "," + x[0]
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val x = intArrayOf(3, 1, 2)
                val s = x.sortedArray()
                val d = x.sortedArrayDescending()
                return "" + s[0] + s[2] + "," + d[0] + d[2] + "," + x[0]
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `sortedDescending on a list answers a new list`() {
        val xs = listOf(3, 1, 2)
        val d = xs.sortedDescending()
        val kotlin = "" + d[0] + d[1] + d[2] + "," + xs[0]
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf(3, 1, 2)
                val d = xs.sortedDescending()
                return "" + d[0] + d[1] + d[2] + "," + xs[0]
            }
            """,
            kotlin,
        )
    }

    /** The probe's `rangeFace` chain, answered by this JVM's Kotlin — the subtype named before its supertype. */
    private fun rangeFace(block: () -> Int): String =
        try {
            "" + block()
        } catch (e: ArrayIndexOutOfBoundsException) {
            "ArrayIndexOutOfBoundsException"
        } catch (e: IndexOutOfBoundsException) {
            "IndexOutOfBoundsException"
        } catch (e: IllegalArgumentException) {
            "IllegalArgumentException"
        }
}
