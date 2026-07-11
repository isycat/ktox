package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Set membership (`in` / `!in` / `.contains`) and List sort lowering. A JS `Set` has `.has()` but NOT
 * `.includes()` (which would return `undefined` — making `!in` always true), and Kotlin's non-mutating
 * sort functions have no same-named JS array method.
 */
class JsCollectionOpsTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-test").toFile()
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

    // --- Set membership → .has() ------------------------------------------------

    @Test
    fun `in on a setOf literal emits has, not includes`() {
        val js = transpileSource("fun f(x: Int) = x in setOf(1, 2, 3)")
        assertContains(js, ".has(")
        assertFalse(js.contains(".includes("), "Set membership must use .has():\n$js")
    }

    @Test
    fun `not-in on a Set-typed local emits negated has`() {
        val js =
            transpileSource(
                """
                fun f(x: Int): Boolean {
                    val s = setOf(1, 2, 3)
                    return x !in s
                }
                """.trimIndent(),
            )
        assertContains(js, ".has(")
        assertFalse(js.contains(".includes("), "!in on a Set must be !set.has():\n$js")
    }

    @Test
    fun `in on a toSet() local emits has`() {
        // The exact shape that first surfaced the bug: a local initialised from a .toSet() chain.
        val js =
            transpileSource(
                """
                fun f(xs: List<Int>, x: Int): Boolean {
                    val s = xs.map { it + 1 }.toSet()
                    return x !in s
                }
                """.trimIndent(),
            )
        assertContains(js, ".has(")
        assertFalse(js.contains(".includes("), "!in on a .toSet() local must use .has():\n$js")
    }

    @Test
    fun `contains on a Set-typed local emits has`() {
        val js =
            transpileSource(
                """
                fun f(x: Int): Boolean {
                    val s = mutableSetOf(1, 2)
                    return s.contains(x)
                }
                """.trimIndent(),
            )
        assertContains(js, ".has(")
        assertFalse(js.contains(".includes("), "Set.contains must use .has():\n$js")
    }

    @Test
    fun `in on a List still uses includes`() {
        val js =
            transpileSource(
                """
                fun f(x: Int): Boolean {
                    val l = listOf(1, 2, 3)
                    return x in l
                }
                """.trimIndent(),
            )
        assertContains(js, ".includes(")
        assertFalse(js.contains(".has("), "List membership must stay .includes():\n$js")
    }

    // --- Sorts ------------------------------------------------------------------

    @Test
    fun `sortedByDescending emits a sort, not a bare method call`() {
        val js =
            transpileSource(
                """
                data class T(val tier: Int)
                fun f(ts: List<T>) = ts.sortedByDescending { it.tier }
                """.trimIndent(),
            )
        assertContains(js, ".sort(")
        assertFalse(js.contains(".sortedByDescending("), "sortedByDescending must map to .sort():\n$js")
    }

    @Test
    fun `sortedDescending emits a sort`() {
        val js = transpileSource("fun f(xs: List<Int>) = xs.sortedDescending()")
        assertContains(js, ".sort(")
        assertFalse(js.contains(".sortedDescending("), "sortedDescending must map to .sort():\n$js")
    }

    @Test
    fun `sorted emits a comparator, not a bare lexicographic sort`() {
        // Bare .sort() sorts numbers as strings ([3,10,2] -> [10,2,3]); a comparator is required.
        val js = transpileSource("fun f(xs: List<Int>) = xs.sorted()")
        assertContains(js, ".sort((a, b) =>")
        assertFalse(js.contains(".sort()"), "sorted() must supply a comparator:\n$js")
    }
    // -------------------------------------------------------------------------
    // Container-shape-sensitive mutators (KTOX-ISSUES #54): JS Set/Map are real
    // Set/Map objects, so Array lowerings are TypeErrors or silent no-ops on them.
    // -------------------------------------------------------------------------

    @Test
    fun `remove on MutableMap emits delete, not splice`() {
        val js = transpileSource(
            """
            fun f(m: MutableMap<String, Int>) {
                m.remove("a")
            }
            """.trimIndent()
        )
        assertContains(js, """m.delete("a")""")
        assertFalse(js.contains(".splice("), "map remove must not use the Array splice lowering:\n$js")
    }

    @Test
    fun `clear on MutableMap emits Map clear, not length assignment`() {
        val js = transpileSource(
            """
            fun f(m: MutableMap<String, Int>) {
                m.clear()
            }
            """.trimIndent()
        )
        assertContains(js, "m.clear()")
        assertFalse(js.contains("m.length = 0"), "map clear must not zero .length:\n$js")
    }

    @Test
    fun `size on MutableMap emits dot-size, not dot-length`() {
        val js = transpileSource("fun f(m: MutableMap<String, Int>) = m.size")
        assertContains(js, "m.size")
        assertFalse(js.contains("m.length"), "map size must read .size:\n$js")
    }

    @Test
    fun `add on MutableSet emits Set add, not push`() {
        val js = transpileSource(
            """
            fun f(s: MutableSet<String>) {
                s.add("a")
            }
            """.trimIndent()
        )
        assertContains(js, """s.add("a")""")
        assertFalse(js.contains(".push("), "set add must not use the Array push lowering:\n$js")
    }

    @Test
    fun `remove on MutableList keeps the splice lowering`() {
        val js = transpileSource(
            """
            fun f(xs: MutableList<String>) {
                xs.remove("a")
            }
            """.trimIndent()
        )
        assertContains(js, ".splice(")
    }
}
