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
 * - Each sequence operation produces the correct nested standalone function call, e.g.
 *   `ktox_filter(ktox_asSequence(t), fn)`.  Runtime dispatch from those standalone
 *   helpers to the lazy `KtoxSequence` methods is handled by the patch table installed
 *   at the bottom of `ktox_sequence.lua` — the transpiler itself does not need to know
 *   about sequence types.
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
    fun `filter on sequence chain transpiles to ktox_filter wrapping ktox_asSequence`() {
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
                return ktox_toList(ktox_filter(ktox_asSequence(t), function(it)
                    return it > 2
                end))
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `map on sequence chain transpiles to ktox_map wrapping ktox_asSequence`() {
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
                return ktox_toList(ktox_map(ktox_asSequence(t), function(it)
                    return it * 2
                end))
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `filter-map chain on sequence produces correctly nested calls`() {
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
                return ktox_toList(ktox_map(ktox_filter(ktox_asSequence(t), function(it)
                    return it % 2 == 0
                end), function(it)
                    return it * 10
                end))
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `take on sequence chain transpiles to ktox_take wrapping sequence`() {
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
                return ktox_toList(ktox_take(ktox_asSequence(t), 5))
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `drop on sequence chain transpiles to ktox_drop wrapping sequence`() {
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
                return ktox_toList(ktox_drop(ktox_asSequence(t), 2))
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `distinct on sequence chain transpiles to ktox_distinct wrapping sequence`() {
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
                return ktox_toList(ktox_distinct(ktox_asSequence(t)))
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `sorted on sequence chain transpiles to ktox_sorted wrapping sequence`() {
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
                return ktox_toList(ktox_sorted(ktox_asSequence(t)))
            end
            """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // Terminal operations
    // -------------------------------------------------------------------------

    @Test
    fun `forEach on sequence transpiles to ktox_forEach wrapping sequence`() {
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
                ktox_forEach(ktox_asSequence(t), function(it)
                    return println(it)
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `fold on sequence transpiles to ktox_fold wrapping sequence`() {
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
                return ktox_fold(ktox_asSequence(t), 0, function(acc, v)
                    return acc + v
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `any on sequence transpiles to ktox_any wrapping sequence`() {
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
                return ktox_any(ktox_asSequence(t), function(it)
                    return it > 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `all on sequence transpiles to ktox_all wrapping sequence`() {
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
                return ktox_all(ktox_asSequence(t), function(it)
                    return it > 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `find on sequence transpiles to ktox_find wrapping sequence`() {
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
                return ktox_find(ktox_asSequence(t), function(it)
                    return it > 2
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `first on sequence transpiles to ktox_first wrapping sequence`() {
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
                return ktox_first(ktox_asSequence(t), function(it)
                    return it > 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `sumOf on sequence transpiles to ktox_sumOf wrapping sequence`() {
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
                return ktox_sumOf(ktox_asSequence(t), function(it)
                    return it * 2
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `count on sequence transpiles to ktox_count wrapping sequence`() {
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
                return ktox_count(ktox_asSequence(t), function(it)
                    return it > 0
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `groupBy on sequence transpiles to ktox_groupBy wrapping sequence`() {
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
                return ktox_groupBy(ktox_asSequence(t), function(it)
                    return it % 2
                end)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `toSet on sequence transpiles to ktox_toSet wrapping sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) = t.asSequence().toSet()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_toSet(ktox_asSequence(t))
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `joinToString on sequence transpiles to ktox_joinToString wrapping sequence`() {
        val lua = transpileSource(
            """
            fun test(t: List<String>): String = t.asSequence().joinToString(", ")
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(t)
                return ktox_joinToString(ktox_asSequence(t), ", ")
            end
            """.trimIndent().trim()
        )
    }
}
