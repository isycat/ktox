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
    // -------------------------------------------------------------------------
    // Stdlib classification vs same-named user members (KTOX-ISSUES #55): a user
    // class declaring `add` must not poison collection `add` on receivers the
    // symbol table can't attribute (inferred-type locals, class properties).
    // -------------------------------------------------------------------------

    @Test
    fun `collection add survives a user class declaring add - local receiver`() {
        val js = transpileSource(
            """
            class Vec {
                fun add(other: Vec): Vec = other
            }

            fun f() {
                val xs = mutableListOf<Int>()
                xs.add(1)
            }
            """.trimIndent()
        )
        assertContains(js, "xs.push(1)")
        assertFalse(js.contains("xs.add(1)"), "list add must not emit a raw method call:\n$js")
    }

    @Test
    fun `collection add survives a user class declaring add - class property receiver`() {
        val js = transpileSource(
            """
            class Vec {
                fun add(other: Vec): Vec = other
            }

            class Handler {
                private var listeners = mutableListOf<Int>()

                fun register(l: Int) {
                    listeners.add(l)
                }
            }
            """.trimIndent()
        )
        assertContains(js, ".push(l)")
        assertFalse(js.contains("listeners.add(l)"), "property list add must not emit a raw method call:\n$js")
    }

    @Test
    fun `user class add on a TYPED receiver stays a method call`() {
        val js = transpileSource(
            """
            class Vec {
                fun add(other: Vec): Vec = other
            }

            fun f(a: Vec, b: Vec): Vec = a.add(b)
            """.trimIndent()
        )
        assertContains(js, "a.add(b)")
        assertFalse(js.contains("a.push("), "user method must not be hijacked by the stdlib lowering:\n$js")
    }
    @Test
    fun `collection add survives on a declared-return-type function call receiver`() {
        val js = transpileSource(
            """
            class Vec {
                fun add(other: Vec): Vec = other
            }

            class Inv {
                private val items = mutableListOf<Int>()

                fun items(): MutableList<Int> = items

                fun put(item: Int) {
                    items().add(item)
                }
            }
            """.trimIndent()
        )
        assertContains(js, ".push(item)")
    }

    @Test
    fun `collection add survives on a property-read receiver of a source class`() {
        val js = transpileSource(
            """
            class Vec {
                fun add(other: Vec): Vec = other
            }

            class Ev {
                val disables: MutableList<String> = mutableListOf()
            }

            fun f(event: Ev) {
                event.disables.add("x")
            }
            """.trimIndent()
        )
        assertContains(js, """.push("x")""")
    }

    // --- The *Indexed family + withIndex ---------------------------------------
    // Kotlin's indexed lambda is (index, element); a JS Array callback passes (element, index),
    // so the emitted arrow must SWAP the param names, and the method must be the plain JS
    // .forEach/.map — never a bare `.forEachIndexed(...)` (not a function at runtime).

    @Test
    fun `forEachIndexed lowers to forEach with swapped params`() {
        val js =
            transpileSource(
                """
                fun f(xs: List<String>) {
                    xs.forEachIndexed { i, s -> println(s + i) }
                }
                """.trimIndent(),
            )
        // element name (s) first, index name (i) second — the JS callback order.
        assertContains(js, ".forEach((s, i) =>")
        assertFalse(js.contains(".forEachIndexed("), "must not emit a bare .forEachIndexed call:\n$js")
    }

    @Test
    fun `mapIndexed lowers to map with swapped params`() {
        val js =
            transpileSource(
                """
                fun f(xs: List<Int>): List<Int> = xs.mapIndexed { i, v -> v * i }
                """.trimIndent(),
            )
        assertContains(js, ".map((v, i) =>")
        assertFalse(js.contains(".mapIndexed("), "must not emit a bare .mapIndexed call:\n$js")
    }

    @Test
    fun `withIndex emits index-value entry arrays with named props`() {
        val js =
            transpileSource(
                """
                fun f(xs: List<String>) {
                    for ((i, s) in xs.withIndex()) {
                        println(s + i)
                    }
                }
                """.trimIndent(),
            )
        // [index, value] array so `(i, s)` array-destructuring binds i=index, s=value,
        // plus .index/.value attached for property reads.
        assertContains(js, "Array.from(")
        assertContains(js, "e.index = i")
        assertContains(js, "e.value = v")
        assertFalse(js.contains(".withIndex("), "must not emit a bare .withIndex call:\n$js")
    }
}
