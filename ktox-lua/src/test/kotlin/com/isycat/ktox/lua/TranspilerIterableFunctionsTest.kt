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
        assertContains(lua, "return ktox_imul(it, 2)")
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
        assertContains(lua, "return ktox_wrap32(acc + v)")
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
        // joinToString carries Kotlin's FULL signature now — (separator, prefix, postfix, limit,
        // truncated, transform) — each slot filled from the argument that actually occupies it. The
        // three-parameter contract this used to pin is what handed a `prefix` to the TRANSFORM slot
        // (attempt to call a string) and made `joinToString(limit = 2)` join with the separator "2".
        assertContains(lua, """ktox_joinToString(t, "-", nil, nil, nil, nil, function(it)""")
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
    fun `setOf emits the dedupe set factory`() {
        // A plain table literal silently loses Set semantics (`setOf("a","b","a")` must have 2
        // elements) — set factories build through ktox_setOf (pocket2 KTOX-ISSUES #31).
        val lua = transpileSource(
            """
            fun test(): Set<String> = setOf("a", "b")
            """.trimIndent()
        )
        assertContains(lua, """ktox_setOf({"a", "b"})""")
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
    fun `minus on list emits ktox_minusElement`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.minus(3)
            """.trimIndent()
        )
        assertContains(lua, "ktox_minusElement(t, 3)")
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
    fun `withIndex destructuring for-loop destructures the record per element`() {
        // pairs() over the record ARRAY binds k to array indices and v to {index, value}
        // records — u:method() then explodes on a plain table (pocket2 #77).
        val lua = transpileSource(
            """
            fun test(xs: List<String>): Int {
                var n = 0
                for ((i, u) in xs.withIndex()) {
                    n = n + i + u.length
                }
                return n
            }
            """.trimIndent()
        )
        assertContains(lua, "for _, __ktox_e in ipairs(ktox_withIndex(xs)) do")
        assertContains(lua, "local i = __ktox_e[1]")
        assertContains(lua, "local u = __ktox_e[2]")
    }

    @Test
    fun `map destructuring for-loop still iterates pairs directly`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Int {
                var n = 0
                for ((k, v) in m) {
                    n = n + v
                }
                return n
            }
            """.trimIndent()
        )
        assertContains(lua, "for k, v in ktox_mpairs(m) do")
    }

    @Test
    fun `rangeTo as expression emits ktox_range with all elements`() {
        val lua = transpileSource(
            """
            fun test(): List<String> = (0..5).map { "bench_" + it }
            """.trimIndent()
        )
        assertContains(lua, "ktox_map((ktox_range(0, 5))")
        assertFalse(lua.contains("{0, 5}"), "a..b must not emit as a two-element endpoint table")
    }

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

    // -------------------------------------------------------------------------
    // New sequence / collection functions added for full sequence support
    // -------------------------------------------------------------------------

    @Test
    fun `sorted no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.sorted()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_sorted(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `sortedDescending no-arg emits sortedDescending`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.sortedDescending()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_sortedDescending(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `sortedWith comparator emits ktox_sortedWith`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.sortedWith(compareBy { it })
            """.trimIndent()
        )
        // The bare `compareBy(` this used to pin is a call to a global NO runtime defines — the whole
        // comparator surface was dead while sortedWith itself was lowered and correct.
        assertContains(lua, "ktox_sortedWith(t, ktox_compareBy(")
    }

    @Test
    fun `distinctBy emits ktox_distinctBy`() {
        val lua = transpileSource(
            """
            fun test(t: List<String>) = t.distinctBy { it.length }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_distinctBy(t, function(it)
                    return #(it)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `filterNot emits ktox_filterNot`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.filterNot { it < 0 }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_filterNot(t, function(it)
                    return it < 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `takeWhile emits ktox_takeWhile`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.takeWhile { it > 0 }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_takeWhile(t, function(it)
                    return it > 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `dropWhile emits ktox_dropWhile`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.dropWhile { it > 0 }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_dropWhile(t, function(it)
                    return it > 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `chunked emits ktox_chunked`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.chunked(3)
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_chunked(t, 3)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `windowed emits ktox_windowed`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.windowed(3)
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_windowed(t, 3)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `zipWithNext no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.zipWithNext()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_zipWithNext(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `withIndex no-arg emits ktox_withIndex`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.withIndex()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_withIndex(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `unzip no-arg emits ktox_unzip`() {
        val lua = transpileSource(
            """
            fun test(t: List<Pair<Int,Int>>) = t.unzip()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_unzip(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `partition emits ktox_partition`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.partition { it > 0 }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_partition(t, function(it)
                    return it > 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `onEach emits ktox_onEach`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.onEach { println(it) }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_onEach(t, function(it)
                    return println(it)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `onEachIndexed emits ktox_onEachIndexed`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.onEachIndexed { i, v -> println(i) }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_onEachIndexed(t, function(i, v)
                    return println(i)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `associate emits ktox_associate`() {
        val lua = transpileSource(
            """
            fun test(t: List<String>) = t.associate { it to it.length }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_associate(t, function(it)
                    return ktox_pairOf(it, #(it))
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `associateWith emits ktox_associateWith`() {
        val lua = transpileSource(
            """
            fun test(t: List<String>) = t.associateWith { it.length }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_associateWith(t, function(it)
                    return #(it)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `average no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.average()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_average(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `sumBy emits ktox_sumBy`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.sumBy { it }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_sumBy(t, function(it)
                    return it
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `single no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.single()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_single(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `singleOrNull no-arg emits no trailing comma`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.singleOrNull()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_singleOrNull(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `findLast emits ktox_findLast`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.findLast { it > 0 }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_findLast(t, function(it)
                    return it > 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `reduceOrNull emits ktox_reduceOrNull`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.reduceOrNull { a, b -> a + b }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_reduceOrNull(t, function(a, b)
                    return ktox_wrap32(a + b)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `runningFold emits ktox_runningFold`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.runningFold(0) { acc, v -> acc + v }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_runningFold(t, 0, function(acc, v)
                    return ktox_wrap32(acc + v)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `scan emits ktox_scan`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.scan(0) { acc, v -> acc + v }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_scan(t, 0, function(acc, v)
                    return ktox_wrap32(acc + v)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `toSet no-arg emits ktox_toSet`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.toSet()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_toSet(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `toMutableList no-arg emits ktox_toMutableList`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.toMutableList()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_toMutableList(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `toHashSet no-arg emits ktox_toHashSet`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.toHashSet()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_toHashSet(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `shuffled no-arg emits ktox_shuffled`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.shuffled()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_shuffled(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `minOf emits ktox_minOf`() {
        val lua = transpileSource(
            """
            fun test(t: List<String>) = t.minOf { it.length }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_minOf(t, function(it)
                    return #(it)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `maxOf emits ktox_maxOf`() {
        val lua = transpileSource(
            """
            fun test(t: List<String>) = t.maxOf { it.length }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_maxOf(t, function(it)
                    return #(it)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `minOfOrNull emits ktox_minOfOrNull`() {
        val lua = transpileSource(
            """
            fun test(t: List<String>) = t.minOfOrNull { it.length }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_minOfOrNull(t, function(it)
                    return #(it)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `maxOfOrNull emits ktox_maxOfOrNull`() {
        val lua = transpileSource(
            """
            fun test(t: List<String>) = t.maxOfOrNull { it.length }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_maxOfOrNull(t, function(it)
                    return #(it)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `asSequence no-arg emits ktox_asSequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.asSequence()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_asSequence(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `asSequence usage triggers ktox_sequence require`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.asSequence().toList()
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_sequence")""")
        assertContains(
            lua, """
            function test(t)
                return ktox_asSequence(t):toList()
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `orEmpty no-arg emits ktox_orEmpty`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>?) = t.orEmpty()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_orEmpty(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `plusElement is the operator's append`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.plusElement(99)
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return (ktox_listAppend(t, 99))
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `minusElement is the operator's minus`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.minusElement(1)
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return (ktox_minusElement(t, 1))
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `ifEmpty emits ktox_ifEmpty`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.ifEmpty { listOf(0) }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_ifEmpty(t, function()
                    return {0}
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `requireNoNulls no-arg emits ktox_requireNoNulls`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.requireNoNulls()
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_requireNoNulls(t)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `foldIndexed emits ktox_foldIndexed`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.foldIndexed(0) { i, acc, v -> acc + v }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_foldIndexed(t, 0, function(i, acc, v)
                    return ktox_wrap32(acc + v)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `groupByTo is Kotlin's own, written in Kotlin and declared in the file that calls it`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>, dst: MutableMap<Int, MutableList<Int>>) = t.groupByTo(dst) { it }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t, dst)
                return Iterable_groupByTo(t, dst, function(it)
                    return it
                end)
            end
            """.trimIndent().trim()
        )
        assertContains(lua, "function Iterable_groupByTo(self, destination, keySelector)")
    }

    @Test
    fun `flatMapIndexed emits ktox_flatMapIndexed`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.flatMapIndexed { i, v -> listOf(i, v) }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_flatMapIndexed(t, function(i, v)
                    return {i, v}
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `indexOfFirst emits ktox_indexOfFirst`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.indexOfFirst { it > 0 }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_indexOfFirst(t, function(it)
                    return it > 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `indexOfLast emits ktox_indexOfLast`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.indexOfLast { it > 0 }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_indexOfLast(t, function(it)
                    return it > 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `subList emits ktox_subList`() {
        // Kotlin's bounds are 0-based and end-exclusive; the helper maps them onto Lua's
        // 1-based inclusive indexing, so the ARGUMENTS pass through unshifted.
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.subList(0, 2)
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test(t)
                return ktox_subList(t, 0, 2)
            end
            """.trimIndent().trim()
        )
    }
}
