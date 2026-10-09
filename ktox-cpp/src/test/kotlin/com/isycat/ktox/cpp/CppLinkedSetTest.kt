package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Kotlin's Set in C++, EXECUTED under zig c++: one of each element, iterated in insertion order, compared as a set.
 * Every Set factory built a std::vector, so `setOf(1, 1, 2).size` answered 3, and a declared `Set<Int>` did not compile
 * against the std::unordered_set its type mapped to. Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppLinkedSetTest {
    @Test
    fun `a set keeps one of each element in insertion order`() {
        val fromList = listOf(3, 1, 3).toSet()
        var fromListOrder = ""
        for (x in fromList) fromListOrder = fromListOrder + x + ","
        var order = ""
        for (x in setOf(30, 10, 20, 10)) order = order + x + ","
        val declared: Set<Int> = setOf(1, 1, 2)
        val kotlin =
            "" + setOf(1, 1, 2).size + "|" + declared.size + "|" + order + "|" + fromListOrder + "|" +
                setOf("b", "a", "b").size + "|" + (3 in fromList) + "|" + (setOf(1, 2) == setOf(2, 1))
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val dup = setOf(1, 1, 2)
                val declared: Set<Int> = setOf(1, 1, 2)
                var order = ""
                for (x in setOf(30, 10, 20, 10)) order = order + x + ","
                val fromList = listOf(3, 1, 3).toSet()
                var fromListOrder = ""
                for (x in fromList) fromListOrder = fromListOrder + x + ","
                val words = setOf("b", "a", "b")
                val same = setOf(1, 2) == setOf(2, 1)
                val three = 3 in fromList
                return "" + dup.size + "|" + declared.size + "|" + order + "|" + fromListOrder + "|" + words.size + "|" + three + "|" + same
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a mutable set answers add and remove as Kotlin does`() {
        val s = mutableSetOf<Int>()
        val firstAdd = s.add(5)
        val secondAdd = s.add(5)
        s.add(6)
        val removed = s.remove(5)
        val removedAgain = s.remove(5)
        s.add(4)
        s.add(6)
        var order = ""
        for (x in s) order = order + x + ","
        val kotlin = "" + firstAdd + "|" + secondAdd + "|" + removed + "|" + removedAgain + "|" + s.size + "|" + order
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val s = mutableSetOf<Int>()
                val firstAdd = s.add(5)
                val secondAdd = s.add(5)
                s.add(6)
                val removed = s.remove(5)
                val removedAgain = s.remove(5)
                s.add(4)
                s.add(6)
                var order = ""
                for (x in s) order = order + x + ","
                return "" + firstAdd + "|" + secondAdd + "|" + removed + "|" + removedAgain + "|" + s.size + "|" + order
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `plus, minus and sorted on a set answer as Kotlin does`() {
        val base = setOf(3, 1, 2)
        val plusNew = base + 4
        var order = ""
        for (x in plusNew) order = order + x + ","
        val kotlin =
            "" + (base + 2).size + "|" + plusNew.size + "|" + (base - 1).size + "|" + order + "|" + base.sorted().first()
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val base = setOf(3, 1, 2)
                val plus = base + 2
                val plusNew = base + 4
                val minus = base - 1
                var order = ""
                for (x in plusNew) order = order + x + ","
                val sortedFirst = base.sorted().first()
                return "" + plus.size + "|" + plusNew.size + "|" + minus.size + "|" + order + "|" + sortedFirst
            }
            """,
            kotlin,
        )
    }
}
