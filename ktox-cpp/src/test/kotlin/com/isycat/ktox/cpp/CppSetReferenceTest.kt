package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A Kotlin set is a reference, EXECUTED under zig c++: passing, assigning, storing or returning one shares the one
 * set, so a change made through any of those names is seen through all of them, and a `val` holding a mutable set
 * can still change it. Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppSetReferenceTest {
    private class Holder(val s: MutableSet<Int>)

    private fun addTwice(s: MutableSet<Int>): Boolean {
        s.add(1)
        return s.add(1)
    }

    @Test
    fun `a mutable set passed to a function is the caller's set`() {
        val s = mutableSetOf<Int>()
        val again = addTwice(s)
        CppExecutionHarness.assertProbe(
            """
            fun addTwice(s: MutableSet<Int>): Boolean {
                s.add(1)
                return s.add(1)
            }

            fun probe(): String {
                val s = mutableSetOf<Int>()
                val again = addTwice(s)
                return "" + s.size + "|" + again
            }
            """,
            "" + s.size + "|" + again,
        )
    }

    @Test
    fun `a set assigned to a second name, a read-only view and a constructor share it`() {
        val a = mutableSetOf(1)
        val b = a
        val view: Set<Int> = a
        val h = Holder(a)
        b.add(2)
        h.s.add(3)
        a.remove(1)
        val kotlin = "" + a.size + "|" + view.size + "|" + h.s.size + "|" + (2 in view) + "|" + (1 in b)
        CppExecutionHarness.assertProbe(
            """
            class Holder(val s: MutableSet<Int>)

            fun probe(): String {
                val a = mutableSetOf(1)
                val b = a
                val view: Set<Int> = a
                val h = Holder(a)
                b.add(2)
                h.s.add(3)
                a.remove(1)
                return "" + a.size + "|" + view.size + "|" + h.s.size + "|" + (2 in view) + "|" + (1 in b)
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `plus, minus and toMutableSet leave the set they read alone`() {
        val s = mutableSetOf(1, 2)
        val more = s + 3
        val less = s - 1
        val copy = s.toMutableSet()
        copy.add(9)
        val kotlin = "" + s.size + "|" + more.size + "|" + less.size + "|" + copy.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val s = mutableSetOf(1, 2)
                val more = s + 3
                val less = s - 1
                val copy = s.toMutableSet()
                copy.add(9)
                return "" + s.size + "|" + more.size + "|" + less.size + "|" + copy.size
            }
            """,
            kotlin,
        )
    }
}
