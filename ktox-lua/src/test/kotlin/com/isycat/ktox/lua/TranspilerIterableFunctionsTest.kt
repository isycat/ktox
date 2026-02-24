package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerIterableFunctionsTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file)
    }

    // -------------------------------------------------------------------------
    // ktox-lib auto-require
    // -------------------------------------------------------------------------

    @Test
    fun `file using map emits ktox-lib require`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.map { it * 2 }
            """.trimIndent()
        )
        assertContains(lua, """require("ktox-lib")""")
    }

    @Test
    fun `file with no iterable functions does not emit ktox-lib require`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int = x + 1
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox-lib"), "no collection usage → no ktox-lib require")
    }

    // -------------------------------------------------------------------------
    // forEach / forEachIndexed
    // -------------------------------------------------------------------------

    @Test
    fun `forEach with implicit it`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) { t.forEach { println(it) } }
            """.trimIndent()
        )
        assertContains(lua, "ktox_forEach(t, function(it)")
        assertFalse(lua.contains("t:forEach"), "should not use colon syntax")
    }

    @Test
    fun `forEachIndexed with explicit params`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) { t.forEachIndexed { i, v -> println(i) } }
            """.trimIndent()
        )
        assertContains(lua, "ktox_forEachIndexed(t, function(i, v)")
    }

    // -------------------------------------------------------------------------
    // map / mapIndexed
    // -------------------------------------------------------------------------

    @Test
    fun `map with implicit it`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.map { it * 2 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_map(t, function(it)")
        assertContains(lua, "return it * 2")
    }

    @Test
    fun `mapIndexed with explicit params`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.mapIndexed { i, v -> i + v }
            """.trimIndent()
        )
        assertContains(lua, "ktox_mapIndexed(t, function(i, v)")
    }

    // -------------------------------------------------------------------------
    // filter / filterIndexed
    // -------------------------------------------------------------------------

    @Test
    fun `filter with implicit it`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.filter { it > 0 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_filter(t, function(it)")
        assertContains(lua, "return it > 0")
    }

    @Test
    fun `filterIndexed with explicit params`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.filterIndexed { i, v -> i % 2 == 0 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_filterIndexed(t, function(i, v)")
    }

    // -------------------------------------------------------------------------
    // flatMap / flatten
    // -------------------------------------------------------------------------

    @Test
    fun `flatMap with lambda`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.flatMap { listOf(it, it) }
            """.trimIndent()
        )
        assertContains(lua, "ktox_flatMap(t, function(it)")
    }

    @Test
    fun `flatten no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<List<Int>>): List<Int> = t.flatten()
            """.trimIndent()
        )
        assertContains(lua, "ktox_flatten(t)")
        assertFalse(lua.contains("ktox_flatten(t, )"), "trailing comma must not appear")
    }

    // -------------------------------------------------------------------------
    // fold / reduce / sum / sumOf
    // -------------------------------------------------------------------------

    @Test
    fun `fold with initial value and lambda`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int = t.fold(0) { acc, v -> acc + v }
            """.trimIndent()
        )
        assertContains(lua, "ktox_fold(t, 0, function(acc, v)")
        assertContains(lua, "return acc + v")
    }

    @Test
    fun `reduce with lambda`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int = t.reduce { acc, v -> acc * v }
            """.trimIndent()
        )
        assertContains(lua, "ktox_reduce(t, function(acc, v)")
    }

    @Test
    fun `sum no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int = t.sum()
            """.trimIndent()
        )
        assertContains(lua, "ktox_sum(t)")
        assertFalse(lua.contains("ktox_sum(t, )"), "trailing comma must not appear")
    }

    @Test
    fun `sumOf with lambda`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int = t.sumOf { it * 2 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_sumOf(t, function(it)")
    }

    // -------------------------------------------------------------------------
    // any / all / none / count
    // -------------------------------------------------------------------------

    @Test
    fun `any with predicate`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Boolean = t.any { it > 0 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_any(t, function(it)")
    }

    @Test
    fun `all with predicate`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Boolean = t.all { it > 0 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_all(t, function(it)")
    }

    @Test
    fun `none with predicate`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Boolean = t.none { it < 0 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_none(t, function(it)")
    }

    @Test
    fun `count no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int = t.count()
            """.trimIndent()
        )
        assertContains(lua, "ktox_count(t)")
        assertFalse(lua.contains("ktox_count(t, )"), "trailing comma must not appear")
    }

    @Test
    fun `count with predicate`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int = t.count { it % 2 == 0 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_count(t, function(it)")
    }

    // -------------------------------------------------------------------------
    // find / first / firstOrNull / last / lastOrNull
    // -------------------------------------------------------------------------

    @Test
    fun `find with predicate`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int? = t.find { it > 3 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_find(t, function(it)")
    }

    @Test
    fun `firstOrNull with predicate`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int? = t.firstOrNull { it > 3 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_firstOrNull(t, function(it)")
    }

    @Test
    fun `first no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int = t.first()
            """.trimIndent()
        )
        assertContains(lua, "ktox_first(t)")
        assertFalse(lua.contains("ktox_first(t, )"), "trailing comma must not appear")
    }

    @Test
    fun `last no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int = t.last()
            """.trimIndent()
        )
        assertContains(lua, "ktox_last(t)")
        assertFalse(lua.contains("ktox_last(t, )"), "trailing comma must not appear")
    }

    @Test
    fun `lastOrNull with predicate`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int? = t.lastOrNull { it < 3 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_lastOrNull(t, function(it)")
    }

    // -------------------------------------------------------------------------
    // min / max helpers
    // -------------------------------------------------------------------------

    @Test
    fun `minOrNull no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int? = t.minOrNull()
            """.trimIndent()
        )
        assertContains(lua, "ktox_minOrNull(t)")
        assertFalse(lua.contains("ktox_minOrNull(t, )"), "trailing comma must not appear")
    }

    @Test
    fun `maxOrNull no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int? = t.maxOrNull()
            """.trimIndent()
        )
        assertContains(lua, "ktox_maxOrNull(t)")
    }

    @Test
    fun `minByOrNull with key selector`() {
        val lua = transpileSource(
            """
            fun test(t: List<String>): String? = t.minByOrNull { it.length }
            """.trimIndent()
        )
        assertContains(lua, "ktox_minByOrNull(t, function(it)")
    }

    @Test
    fun `maxByOrNull with key selector`() {
        val lua = transpileSource(
            """
            fun test(t: List<String>): String? = t.maxByOrNull { it.length }
            """.trimIndent()
        )
        assertContains(lua, "ktox_maxByOrNull(t, function(it)")
    }

    // -------------------------------------------------------------------------
    // Ordering / deduplication
    // -------------------------------------------------------------------------

    @Test
    fun `distinct no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.distinct()
            """.trimIndent()
        )
        assertContains(lua, "ktox_distinct(t)")
        assertFalse(lua.contains("ktox_distinct(t, )"), "trailing comma must not appear")
    }

    @Test
    fun `reversed no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.reversed()
            """.trimIndent()
        )
        assertContains(lua, "ktox_reversed(t)")
    }

    @Test
    fun `sortedBy with key selector`() {
        val lua = transpileSource(
            """
            fun test(t: List<String>): List<String> = t.sortedBy { it.length }
            """.trimIndent()
        )
        assertContains(lua, "ktox_sortedBy(t, function(it)")
    }

    @Test
    fun `sortedByDescending with key selector`() {
        val lua = transpileSource(
            """
            fun test(t: List<String>): List<String> = t.sortedByDescending { it.length }
            """.trimIndent()
        )
        assertContains(lua, "ktox_sortedByDescending(t, function(it)")
    }

    // -------------------------------------------------------------------------
    // Grouping / association
    // -------------------------------------------------------------------------

    @Test
    fun `groupBy with key selector`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.groupBy { it % 2 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_groupBy(t, function(it)")
    }

    @Test
    fun `associateBy with key selector`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.associateBy { it * 10 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_associateBy(t, function(it)")
    }

    // -------------------------------------------------------------------------
    // Slicing / building
    // -------------------------------------------------------------------------

    @Test
    fun `take with count arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.take(3)
            """.trimIndent()
        )
        assertContains(lua, "ktox_take(t, 3)")
        assertFalse(lua.contains("ktox_take(t, 3, )"), "trailing comma must not appear")
    }

    @Test
    fun `drop with count arg`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.drop(2)
            """.trimIndent()
        )
        assertContains(lua, "ktox_drop(t, 2)")
    }

    @Test
    fun `contains with value arg`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Boolean = t.contains(42)
            """.trimIndent()
        )
        assertContains(lua, "ktox_contains(t, 42)")
    }

    @Test
    fun `toList no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.toList()
            """.trimIndent()
        )
        assertContains(lua, "ktox_toList(t)")
        assertFalse(lua.contains("ktox_toList(t, )"), "trailing comma must not appear")
    }

    @Test
    fun `plus with second list`() {
        val lua = transpileSource(
            """
            fun test(a: List<Int>, b: List<Int>): List<Int> = a.plus(b)
            """.trimIndent()
        )
        assertContains(lua, "ktox_plus(a, b)")
    }

    @Test
    fun `zip with second list`() {
        val lua = transpileSource(
            """
            fun test(a: List<Int>, b: List<Int>) = a.zip(b)
            """.trimIndent()
        )
        assertContains(lua, "ktox_zip(a, b)")
    }

    @Test
    fun `joinToString with separator`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): String = t.joinToString(", ")
            """.trimIndent()
        )
        assertContains(lua, """ktox_joinToString(t, ", ")""")
    }

    @Test
    fun `joinToString with separator and transform`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): String = t.joinToString("-") { it * 2 }
            """.trimIndent()
        )
        assertContains(lua, """ktox_joinToString(t, "-", function(it)""")
    }
}
