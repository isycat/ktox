package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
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
        return transpiler.transpile(file, allSourceFiles = listOf(file))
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
    fun `file always emits ktox-lib require for sourcemap registration`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int = x + 1
            """.trimIndent()
        )
        assertContains(lua, """require("ktox-lib")""")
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
    // filter / filterIndexed / filterNotNull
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

    @Test
    fun `filterNotNull emits ktox_filterNotNull`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int?>): List<Int> = t.filterNotNull()
            """.trimIndent()
        )
        assertContains(lua, "ktox_filterNotNull(t)")
    }

    @Test
    fun `mapNotNull emits ktox_mapNotNull`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<String> = t.mapNotNull { if (it > 0) it.toString() else null }
            """.trimIndent()
        )
        assertContains(lua, "ktox_mapNotNull(t, function(it)")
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
            fun test(t: List<Int>): String = t.joinToString("-") { "${'$'}{it * 2}" }
            """.trimIndent()
        )
        assertContains(lua, """ktox_joinToString(t, "-", function(it)""")
    }

    // -------------------------------------------------------------------------
    // Collection constructors → Lua table literals
    // -------------------------------------------------------------------------

    @Test
    fun `listOf emits Lua table literal`() {
        val lua = transpileSource(
            """
            fun test(): List<Int> = listOf(1, 2, 3)
            """.trimIndent()
        )
        assertContains(lua, "{1, 2, 3}")
        assertFalse(lua.contains("listOf("), "listOf must not appear in Lua output")
    }

    @Test
    fun `listOf empty emits empty table`() {
        val lua = transpileSource(
            """
            fun test(): List<Int> = listOf()
            """.trimIndent()
        )
        assertContains(lua, "{}")
        assertFalse(lua.contains("listOf("), "listOf must not appear in Lua output")
    }

    @Test
    fun `mutableListOf emits Lua table literal`() {
        val lua = transpileSource(
            """
            fun test(): MutableList<Int> = mutableListOf(10, 20)
            """.trimIndent()
        )
        assertContains(lua, "{10, 20}")
        assertFalse(lua.contains("mutableListOf("), "mutableListOf must not appear in Lua output")
    }

    @Test
    fun `setOf emits Lua table literal`() {
        val lua = transpileSource(
            """
            fun test(): Set<String> = setOf("a", "b")
            """.trimIndent()
        )
        assertContains(lua, """{"a", "b"}""")
        assertFalse(lua.contains("setOf("), "setOf must not appear in Lua output")
    }

    @Test
    fun `arrayOf emits Lua table literal`() {
        val lua = transpileSource(
            """
            fun test(): Array<Int> = arrayOf(7, 8, 9)
            """.trimIndent()
        )
        assertContains(lua, "{7, 8, 9}")
        assertFalse(lua.contains("arrayOf("), "arrayOf must not appear in Lua output")
    }

    @Test
    fun `emptyList emits empty table`() {
        val lua = transpileSource(
            """
            fun test(): List<Int> = emptyList()
            """.trimIndent()
        )
        assertContains(lua, "{}")
        assertFalse(lua.contains("emptyList("), "emptyList must not appear in Lua output")
    }

    @Test
    fun `listOf inside flatMap lambda emits table literal`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.flatMap { listOf(it, it) }
            """.trimIndent()
        )
        assertContains(lua, "ktox_flatMap(t, function(it)")
        assertContains(lua, "{it, it}")
        assertFalse(lua.contains("listOf("), "listOf must not appear in Lua output")
    }

    // -------------------------------------------------------------------------
    // .length / .size → Lua # operator
    // -------------------------------------------------------------------------

    @Test
    fun `dot length property maps to Lua hash operator`() {
        val lua = transpileSource(
            """
            fun test(s: String): Int = s.length
            """.trimIndent()
        )
        assertContains(lua, "#(s)")
        assertFalse(lua.contains("s.length"), ".length must not appear in Lua output")
    }

    @Test
    fun `dot size property maps to Lua hash operator`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int = t.size
            """.trimIndent()
        )
        assertContains(lua, "#(t)")
        assertFalse(lua.contains("t.size"), ".size must not appear in Lua output")
    }

    @Test
    fun `length used inside lambda maps to hash operator`() {
        val lua = transpileSource(
            """
            fun test(t: List<String>): List<String> = t.sortedBy { it.length }
            """.trimIndent()
        )
        assertContains(lua, "ktox_sortedBy(t, function(it)")
        assertContains(lua, "#(it)")
        assertFalse(lua.contains("it.length"), ".length inside lambda must not appear in Lua output")
    }

    // -------------------------------------------------------------------------
    // minus on list
    // -------------------------------------------------------------------------

    @Test
    fun `minus on list emits ktox_minus`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.minus(3)
            """.trimIndent()
        )
        assertContains(lua, "ktox_minus(t, 3)")
    }

    // -------------------------------------------------------------------------
    // isNullOrEmpty on list
    // -------------------------------------------------------------------------

    @Test
    fun `isNullOrEmpty on list emits ktox_isNullOrEmpty`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>?): Boolean = t.isNullOrEmpty()
            """.trimIndent()
        )
        assertContains(lua, "ktox_isNullOrEmpty(t)")
    }

    // -------------------------------------------------------------------------
    // in operator on list
    // -------------------------------------------------------------------------

    @Test
    fun `in operator on list emits ktox_contains`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Boolean = 3 in t
            """.trimIndent()
        )
        assertContains(lua, "ktox_contains(t, 3)")
    }

    @Test
    fun `not-in operator on list emits not ktox_contains`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Boolean = 3 !in t
            """.trimIndent()
        )
        assertContains(lua, "not ktox_contains(t, 3)")
    }

    // -------------------------------------------------------------------------
    // Range expressions (until / downTo as non-for-loop expressions)
    // -------------------------------------------------------------------------

    @Test
    fun `until as expression emits ktox_rangeUntil not keyword`() {
        val lua = transpileSource(
            """
            fun test(n: Int): List<Int> = (0 until n).toList()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(n)
                return ktox_toList((ktox_rangeUntil(0, n)))
            end
        """.trimIndent().trim()
        )
        assertFalse(lua.contains("until(0"), "must not emit Lua keyword 'until' as a function call")
    }

    @Test
    fun `downTo as expression emits ktox_rangeDownTo`() {
        val lua = transpileSource(
            """
            fun test(n: Int): List<Int> = (n downTo 1).toList()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(n)
                return ktox_toList((ktox_rangeDownTo(n, 1)))
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `until forEach chain does not emit Lua keyword until`() {
        val lua = transpileSource(
            """
            fun test(n: Int) {
                (0 until n).forEach { println(it) }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(n)
                ktox_forEach((ktox_rangeUntil(0, n)), function(it)
                    return println(it)
                end)
            end
        """.trimIndent().trim()
        )
        assertFalse(lua.contains("until(0"), "must not emit Lua keyword 'until' as a function call")
    }

    @Test
    fun `downTo forEach chain emits ktox_rangeDownTo`() {
        val lua = transpileSource(
            """
            fun test(n: Int) {
                (n downTo 1).forEach { println(it) }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(n)
                ktox_forEach((ktox_rangeDownTo(n, 1)), function(it)
                    return println(it)
                end)
            end
        """.trimIndent().trim()
        )
    }
}
