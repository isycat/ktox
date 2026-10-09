package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A Kotlin list is a reference, EXECUTED under zig c++: passing, assigning, storing or returning one shares the one
 * list, so a change made through any of those names is seen through all of them, and a `val` holding a mutable list
 * can still change it. Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppCollectionReferenceTest {
    private class Bag {
        val items: MutableList<Int> = mutableListOf()
    }

    private class Holder(val xs: MutableList<Int>)

    private data class Point(val x: Int, val y: Int)

    private fun addOne(xs: MutableList<Int>) {
        xs.add(1)
    }

    private fun itemsOf(bag: Bag): MutableList<Int> = bag.items

    @Test
    fun `a mutable list passed to a function is the caller's list`() {
        val xs = mutableListOf<Int>()
        addOne(xs)
        addOne(xs)
        CppExecutionHarness.assertProbe(
            """
            fun addOne(xs: MutableList<Int>) {
                xs.add(1)
            }

            fun probe(): String {
                val xs = mutableListOf<Int>()
                addOne(xs)
                addOne(xs)
                return "" + xs.size
            }
            """,
            "" + xs.size,
        )
    }

    @Test
    fun `a list assigned to a second name is one list`() {
        val a = mutableListOf(1)
        val b = a
        b.add(2)
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val a = mutableListOf(1)
                val b = a
                b.add(2)
                return "" + a.size + "|" + a[1]
            }
            """,
            "" + a.size + "|" + a[1],
        )
    }

    @Test
    fun `a list read out of a field is the field's list`() {
        val bag = Bag()
        val items = bag.items
        items.add(1)
        CppExecutionHarness.assertProbe(
            """
            class Bag {
                val items: MutableList<Int> = mutableListOf()
            }

            fun probe(): String {
                val bag = Bag()
                val items = bag.items
                items.add(1)
                return "" + bag.items.size
            }
            """,
            "" + bag.items.size,
        )
    }

    @Test
    fun `a list returned from a function is the list it returned`() {
        val bag = Bag()
        itemsOf(bag).add(1)
        CppExecutionHarness.assertProbe(
            """
            class Bag {
                val items: MutableList<Int> = mutableListOf()
            }

            fun itemsOf(bag: Bag): MutableList<Int> = bag.items

            fun probe(): String {
                val bag = Bag()
                itemsOf(bag).add(1)
                return "" + bag.items.size
            }
            """,
            "" + bag.items.size,
        )
    }

    @Test
    fun `a read-only view sees a later change to its list`() {
        val m = mutableListOf(1)
        val r: List<Int> = m
        m.add(2)
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val m = mutableListOf(1)
                val r: List<Int> = m
                m.add(2)
                return "" + r.size + "|" + r[1]
            }
            """,
            "" + r.size + "|" + r[1],
        )
    }

    @Test
    fun `a list given to a constructor is the list the object holds`() {
        val xs = mutableListOf<Int>()
        val h = Holder(xs)
        xs.add(1)
        h.xs.add(2)
        CppExecutionHarness.assertProbe(
            """
            class Holder(val xs: MutableList<Int>)

            fun probe(): String {
                val xs = mutableListOf<Int>()
                val h = Holder(xs)
                xs.add(1)
                h.xs.add(2)
                return "" + h.xs.size + "|" + xs.size
            }
            """,
            "" + h.xs.size + "|" + xs.size,
        )
    }

    @Test
    fun `a val holding a mutable list can change it`() {
        val xs = mutableListOf<Int>()
        xs.add(3)
        xs.add(4)
        xs[0] = 5
        xs.removeAt(1)
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = mutableListOf<Int>()
                xs.add(3)
                xs.add(4)
                xs[0] = 5
                xs.removeAt(1)
                return "" + xs.size + "|" + xs[0]
            }
            """,
            "" + xs.size + "|" + xs[0],
        )
    }

    @Test
    fun `lists of data classes compare their elements by value`() {
        val same = listOf(Point(1, 2)) == listOf(Point(1, 2))
        val different = listOf(Point(1, 2)) == listOf(Point(2, 1))
        CppExecutionHarness.assertProbe(
            """
            data class Point(val x: Int, val y: Int)

            fun probe(): String {
                val same = listOf(Point(1, 2)) == listOf(Point(1, 2))
                val different = listOf(Point(1, 2)) == listOf(Point(2, 1))
                return "" + same + "|" + different
            }
            """,
            "" + same + "|" + different,
        )
    }

    @Test
    fun `plus, sorted, reversed and toMutableList leave the list they read alone`() {
        val xs = mutableListOf(3, 1, 2)
        val more = xs + 4
        val both = xs + listOf(5, 6)
        val sortedXs = xs.sorted()
        val backwards = xs.reversed()
        val copy = xs.toMutableList()
        copy.add(9)
        val byValue = xs.sortedBy { it }
        val kotlin =
            "" + xs.size + "|" + xs[0] + "|" + more.size + "|" + both.size + "|" + sortedXs[0] + "|" + backwards[0] +
                "|" + copy.size + "|" + byValue[0]
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = mutableListOf(3, 1, 2)
                val more = xs + 4
                val both = xs + listOf(5, 6)
                val sortedXs = xs.sorted()
                val backwards = xs.reversed()
                val copy = xs.toMutableList()
                copy.add(9)
                val byValue = xs.sortedBy { it }
                return "" + xs.size + "|" + xs[0] + "|" + more.size + "|" + both.size + "|" + sortedXs[0] + "|" +
                    backwards[0] + "|" + copy.size + "|" + byValue[0]
            }
            """,
            kotlin,
        )
    }
}
