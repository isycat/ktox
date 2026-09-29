package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests that the Lua transpiler correctly handles Kotlin sequence chains.
 *
 * Key invariants:
 * - `ktox_require("ktox_sequence")` is emitted whenever `.asSequence()` appears in source.
 * - `asSequence()` itself transpiles to `ktox_asSequence(receiver)` — the sequence entry point.
 * - Every subsequent operation in a sequence chain is emitted as a method call on the sequence
 *   object, e.g. `ktox_asSequence(t):filter(fn):toList()`.  This avoids deeply-nested call
 *   stacks and matches the `KtoxSequence` Lua class API directly.
 * - Files that do not call `.asSequence()` must NOT emit the sequence require.
 */
class TranspilerSequenceTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-seq-test").toFile()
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
    // Require emission
    // -------------------------------------------------------------------------

    @Test
    fun `asSequence usage triggers ktox_sequence require`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.asSequence().toList()
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_sequence")""")
    }

    @Test
    fun `file without asSequence does not emit sequence require`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.filter { it > 0 }
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox_sequence"), "ktox_sequence should not appear without .asSequence()")
    }

    // -------------------------------------------------------------------------
    // asSequence transpilation
    // -------------------------------------------------------------------------

    @Test
    fun `asSequence alone transpiles to ktox_asSequence call`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.asSequence()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t)
            end
            """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // Intermediate operation chains
    // -------------------------------------------------------------------------

    @Test
    fun `filter on sequence chain transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().filter { it > 2 }.toList()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):filter(function(it)
                    return it > 2
                end):toList()
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `map on sequence chain transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().map { it * 2 }.toList()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):map(function(it)
                    return ktox_imul(it, 2)
                end):toList()
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `filter-map chain on sequence produces chained method calls`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().filter { it % 2 == 0 }.map { it * 10 }.toList()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):filter(function(it)
                    return ktox_irem(it, 2) == 0
                end):map(function(it)
                    return ktox_imul(it, 10)
                end):toList()
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `take on sequence chain transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().take(5).toList()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):take(5):toList()
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `drop on sequence chain transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().drop(2).toList()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):drop(2):toList()
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `distinct on sequence chain transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().distinct().toList()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):distinct():toList()
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `sorted on sequence chain transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().sorted().toList()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):sorted():toList()
            end
            """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // Terminal operations
    // -------------------------------------------------------------------------

    @Test
    fun `forEach on sequence transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) {
                t.asSequence().forEach { println(it) }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                ktox_asSequence(t):forEach(function(it)
                    return println(it)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `fold on sequence transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int =
                t.asSequence().fold(0) { acc, v -> acc + v }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):fold(0, function(acc, v)
                    return ktox_wrap32(acc + v)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `any on sequence transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Boolean =
                t.asSequence().any { it > 0 }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):any(function(it)
                    return it > 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `all on sequence transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Boolean =
                t.asSequence().all { it > 0 }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):all(function(it)
                    return it > 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `find on sequence transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int? =
                t.asSequence().find { it > 2 }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):find(function(it)
                    return it > 2
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `first on sequence transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int =
                t.asSequence().first { it > 0 }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):first(function(it)
                    return it > 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `sumOf on sequence transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int =
                t.asSequence().sumOf { it * 2 }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_wrap32(ktox_asSequence(t):sumOf(function(it)
                    return ktox_imul(it, 2)
                end))
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `count on sequence transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>): Int =
                t.asSequence().count { it > 0 }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):count(function(it)
                    return it > 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `groupBy on sequence transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) =
                t.asSequence().groupBy { it % 2 }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):groupBy(function(it)
                    return ktox_irem(it, 2)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `toSet on sequence transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.asSequence().toSet()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_markSet(ktox_asSequence(t):toSet())
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `joinToString on sequence transpiles to method call on sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<String>): String = t.asSequence().joinToString(", ")
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_asSequence(t):joinToString(", ")
            end
            """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // Require emission from sequence constructors
    // -------------------------------------------------------------------------

    @Test
    fun `sequenceOf usage triggers ktox_sequence require`() {
        val lua = transpileSource(
            """
            fun test(): List<Int> = sequenceOf(1, 2, 3).toList()
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_sequence")""")
    }

    @Test
    fun `emptySequence usage triggers ktox_sequence require`() {
        val lua = transpileSource(
            """
            fun test(): List<Int> = emptySequence<Int>().toList()
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_sequence")""")
    }

    @Test
    fun `generateSequence usage triggers ktox_sequence require`() {
        val lua = transpileSource(
            """
            fun test(): List<Int> = generateSequence(1) { if (it < 5) it + 1 else null }.toList()
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_sequence")""")
    }

    // -------------------------------------------------------------------------
    // Sequence constructors
    // -------------------------------------------------------------------------

    @Test
    fun `sequenceOf transpiles to ktox_asSequence with table literal`() {
        val lua = transpileSource(
            """
            fun test(): List<Int> = sequenceOf(1, 2, 3).toList()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_asSequence({1, 2, 3}):toList()
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `emptySequence transpiles to ktox_asSequence with empty table`() {
        val lua = transpileSource(
            """
            fun test(): List<Int> = emptySequence<Int>().toList()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_asSequence({}):toList()
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `generateSequence transpiles to ktox_generateSequence call`() {
        val lua = transpileSource(
            """
            fun test(): List<Int> = generateSequence(0) { it + 1 }.take(5).toList()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_generateSequence(0, function(it)
                    return ktox_wrap32(it + 1)
                end):take(5):toList()
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `sequenceOf chain with filter and toList emits method chain`() {
        val lua = transpileSource(
            """
            fun test(): List<Int> = sequenceOf(1, 2, 3, 4).filter { it % 2 == 0 }.toList()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_asSequence({1, 2, 3, 4}):filter(function(it)
                    return ktox_irem(it, 2) == 0
                end):toList()
            end
            """.trimIndent().trim()
        )
    }
}
