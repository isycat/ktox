package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Kotlin's Grouping in C++: counted, folded (from a value and from an initial selector), reduced and aggregated per
 * key, into a fresh map and into one holding entries, keyed by a String, a data class and a nullable, EXECUTED under
 * zig c++. C++ had no groupingBy at all. The lua and JS faces are LuaGroupingTest / JsGroupingTest.
 */
@RunWith(CppProbeBatch::class)
class CppGroupingTest {
    private class Fetch(val key: String, val n: Int)

    private data class Key(val id: String)

    private fun expected(): String {
        val items = listOf(Fetch("a", 1), Fetch("b", 2), Fetch("a", 3))
        val counts = items.groupingBy { it.key }.eachCount()
        val sums = items.groupingBy { it.key }.fold(0) { acc, e -> acc + e.n }
        val best = items.groupingBy { it.key }.reduce { _, acc, e -> if (e.n > acc.n) e else acc }
        val sumsInto = items.groupingBy { it.key }.foldTo(mutableMapOf("c" to 100), 0) { acc, e -> acc + e.n }
        val seeded = items.groupingBy { it.key }.fold({ k, _ -> k.length * 100 }, { _, acc, e -> acc + e.n })
        val countsInto = items.groupingBy { it.key }.eachCountTo(mutableMapOf("a" to 10))
        val byRecord = items.groupingBy { Key(it.key) }.eachCount()
        val letters = "mississippi".groupingBy { it }.eachCount()
        return listOf(
            "a=" + counts.getValue("a") + ",b=" + counts.getValue("b"),
            "a=" + sums.getValue("a") + ",b=" + sums.getValue("b"),
            "a=" + best.getValue("a").n + ",b=" + best.getValue("b").n,
            "a=" + sumsInto.getValue("a") + ",b=" + sumsInto.getValue("b") + ",c=" + sumsInto.getValue("c"),
            "a=" + seeded.getValue("a") + ",b=" + seeded.getValue("b"),
            "a=" + countsInto.getValue("a") + ",b=" + countsInto.getValue("b"),
            "size=" + byRecord.size + ",a=" + byRecord.getValue(Key("a")),
            "" + letters,
        ).joinToString("|")
    }

    @Test
    fun `a grouping counts, folds and reduces each key's elements`() {
        CppExecutionHarness.assertProbe(
            """
            class Fetch(val key: String, val n: Int)

            data class Key(val id: String)

            fun probe(): String {
                val items = listOf(Fetch("a", 1), Fetch("b", 2), Fetch("a", 3))
                val counts = items.groupingBy { it.key }.eachCount()
                val sums = items.groupingBy { it.key }.fold(0) { acc, e -> acc + e.n }
                val best = items.groupingBy { it.key }.reduce { _, acc, e -> if (e.n > acc.n) e else acc }
                val sumsInto = items.groupingBy { it.key }.foldTo(mutableMapOf("c" to 100), 0) { acc, e -> acc + e.n }
                val seeded = items.groupingBy { it.key }.fold({ k, _ -> k.length * 100 }, { _, acc, e -> acc + e.n })
                val countsInto = items.groupingBy { it.key }.eachCountTo(mutableMapOf("a" to 10))
                val byRecord = items.groupingBy { Key(it.key) }.eachCount()
                val letters = "mississippi".groupingBy { it }.eachCount()
                return listOf(
                    "a=" + counts.getValue("a") + ",b=" + counts.getValue("b"),
                    "a=" + sums.getValue("a") + ",b=" + sums.getValue("b"),
                    "a=" + best.getValue("a").n + ",b=" + best.getValue("b").n,
                    "a=" + sumsInto.getValue("a") + ",b=" + sumsInto.getValue("b") + ",c=" + sumsInto.getValue("c"),
                    "a=" + seeded.getValue("a") + ",b=" + seeded.getValue("b"),
                    "a=" + countsInto.getValue("a") + ",b=" + countsInto.getValue("b"),
                    "size=" + byRecord.size + ",a=" + byRecord.getValue(Key("a")),
                    "" + letters,
                ).joinToString("|")
            }
            """,
            expected(),
        )
    }

    private class Fetch2(val key: String, val n: Int)

    private fun expectedEdges(): String {
        val items = listOf(Fetch2("a", 1), Fetch2("b", 2), Fetch2("a", 3))
        val digitsInto =
            items.groupingBy { it.key }.aggregateTo(mutableMapOf("z" to 9)) { _, acc: Int?, e, first -> if (first) e.n else acc!! * 10 + e.n }
        val bestInto = items.groupingBy { it.key }.reduceTo(mutableMapOf<String, Fetch2>()) { _, acc, e -> if (e.n > acc.n) e else acc }
        val seededInto = items.groupingBy { it.key }.foldTo(mutableMapOf<String, Int>(), { k, _ -> k.length * 100 }, { _, acc, e -> acc + e.n })
        val nullableKeys = listOf("a", null, "b", null).groupingBy { it }.eachCount()
        val nullAcc = items.groupingBy { it.key }.aggregate { _, acc: Int?, e, first -> if (first) null else (acc ?: 0) + e.n }
        val lazily = items.asSequence().groupingBy { it.key }.fold(0) { acc, e -> acc + e.n }
        val digits = items.groupingBy { it.key }.aggregate { _, acc: Int?, e, first -> if (first) e.n else acc!! * 10 + e.n }
        return listOf(
            "" + digitsInto,
            "a=" + bestInto.getValue("a").n + ",b=" + bestInto.getValue("b").n,
            "" + seededInto,
            "" + nullableKeys,
            "" + nullAcc,
            "" + lazily,
            "" + digits,
        ).joinToString("|")
    }

    @Test
    fun `the -To forms into a map holding entries, a nullable key, a null accumulator and a sequence's grouping`() {
        CppExecutionHarness.assertProbe(
            """
            class Fetch(val key: String, val n: Int)

            fun probe(): String {
                val items = listOf(Fetch("a", 1), Fetch("b", 2), Fetch("a", 3))
                val digitsInto =
                    items.groupingBy { it.key }.aggregateTo(mutableMapOf("z" to 9)) { _, acc: Int?, e, first -> if (first) e.n else acc!! * 10 + e.n }
                val bestInto = items.groupingBy { it.key }.reduceTo(mutableMapOf<String, Fetch>()) { _, acc, e -> if (e.n > acc.n) e else acc }
                val seededInto = items.groupingBy { it.key }.foldTo(mutableMapOf<String, Int>(), { k, _ -> k.length * 100 }, { _, acc, e -> acc + e.n })
                val nullableKeys = listOf("a", null, "b", null).groupingBy { it }.eachCount()
                val nullAcc = items.groupingBy { it.key }.aggregate { _, acc: Int?, e, first -> if (first) null else (acc ?: 0) + e.n }
                val lazily = items.asSequence().groupingBy { it.key }.fold(0) { acc, e -> acc + e.n }
                val digits = items.groupingBy { it.key }.aggregate { _, acc: Int?, e, first -> if (first) e.n else acc!! * 10 + e.n }
                return listOf(
                    "" + digitsInto,
                    "a=" + bestInto.getValue("a").n + ",b=" + bestInto.getValue("b").n,
                    "" + seededInto,
                    "" + nullableKeys,
                    "" + nullAcc,
                    "" + lazily,
                    "" + digits,
                ).joinToString("|")
            }
            """,
            expectedEdges(),
        )
    }
}
