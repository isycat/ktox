package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `groupingBy` and every aggregation on its Grouping EXECUTED on V8, into a fresh map and into one that already holds
 * entries, keyed by a string and by a data class. JS refused `groupingBy` outright; the Lua twin's answered the counts
 * themselves, so `eachCount()` on it failed at runtime.
 */
class JsGroupingTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-grouping").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        // A sequence source needs the sequence runtime, which a panorama page loads as its own script.
        val sequenceLib =
            checkNotNull(javaClass.getResourceAsStream("/ktox_sequence.js")) { "ktox_sequence.js missing" }
                .bufferedReader()
                .readText()
        val script =
            "\"use strict\";\n" + KtoxJsRuntime.all + "\n" + sequenceLib + "\n" + js + "\nconsole.log(String(probe()));\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "V8 failed:\n${result.output}\n\n$js")
        assertEquals(expected, result.output.trim(), "probe() on V8:\n$js")
    }

    @Test
    fun `a grouping counts, folds, reduces and aggregates each key's elements`() {
        assertProbe(
            """
            class Fetch(val key: String, val n: Int)

            data class Key(val id: String)

            fun probe(): String {
                val items = listOf(Fetch("a", 1), Fetch("b", 2), Fetch("a", 3))
                val counts = items.groupingBy { it.key }.eachCount()
                val sums = items.groupingBy { it.key }.fold(0) { acc, e -> acc + e.n }
                val best = items.groupingBy { it.key }.reduce { _, acc, e -> if (e.n > acc.n) e else acc }
                val digits = items.groupingBy { it.key }.aggregate { _, acc: Int?, e, first -> if (first) e.n else acc!! * 10 + e.n }
                val sumsInto = items.groupingBy { it.key }.foldTo(mutableMapOf("c" to 100), 0) { acc, e -> acc + e.n }
                val seeded = items.groupingBy { it.key }.fold({ k, _ -> k.length * 100 }, { _, acc, e -> acc + e.n })
                val countsInto = items.groupingBy { it.key }.eachCountTo(mutableMapOf("a" to 10))
                val byRecord = items.groupingBy { Key(it.key) }.eachCount()
                val lazily = items.asSequence().groupingBy { it.key }.eachCount()
                return listOf(
                    "a=" + counts.getValue("a") + ",b=" + counts.getValue("b"),
                    "a=" + sums.getValue("a") + ",b=" + sums.getValue("b"),
                    "a=" + best.getValue("a").n + ",b=" + best.getValue("b").n,
                    "a=" + digits.getValue("a") + ",b=" + digits.getValue("b"),
                    "a=" + sumsInto.getValue("a") + ",b=" + sumsInto.getValue("b") + ",c=" + sumsInto.getValue("c"),
                    "a=" + seeded.getValue("a") + ",b=" + seeded.getValue("b"),
                    "a=" + countsInto.getValue("a") + ",b=" + countsInto.getValue("b"),
                    "size=" + byRecord.size + ",a=" + byRecord.getValue(Key("a")),
                    "a=" + lazily.getValue("a") + ",b=" + lazily.getValue("b"),
                ).joinToString("|")
            }
            """,
            "a=2,b=1|a=4,b=2|a=3,b=2|a=13,b=2|a=4,b=2,c=100|a=104,b=102|a=12,b=1|size=2,a=2|a=2,b=1",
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
        assertProbe(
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
