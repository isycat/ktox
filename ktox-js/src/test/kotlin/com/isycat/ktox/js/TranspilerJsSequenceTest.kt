package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests that the JavaScript transpiler correctly handles Kotlin sequence chains.
 *
 * Key invariants:
 * - `asSequence()` emits `KtoxSequence.of($receiver)` and triggers the sequence
 *   library import.
 * - Intermediate operations chain as native method calls on the KtoxSequence object.
 * - Terminal operations (`toList`, `asIterable`) materialise via `Array.from()` which
 *   works for both KtoxSequence (via Symbol.iterator) and plain Arrays.
 * - Files without `.asSequence()` must NOT emit the sequence import.
 */
class TranspilerJsSequenceTest {

    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-seq-test").toFile()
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
    // Import / require emission
    // -------------------------------------------------------------------------

    @Test
    fun `asSequence usage triggers ktox_sequence import`() {
        val js = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.asSequence().toList()
            """.trimIndent()
        )
        assertContains(js, """import { KtoxSequence, ktox_generateSequence } from "./ktox_sequence.js";""")
    }

    /**
     * The import used to be gated on a TEXT scan for the literal `.asSequence()`, so every OTHER
     * sequence root emitted a body referencing `KtoxSequence.of(…)` with no import above it —
     * `ReferenceError: KtoxSequence is not defined` at LOAD, killing the whole module. The asSequence
     * spelling did emit it, which is what kept the gap invisible.
     */
    @Test
    fun `every sequence root triggers the ktox_sequence import, not just asSequence`() {
        for (root in listOf("sequenceOf(1, 2, 3)", "emptySequence<Int>()", "generateSequence(1) { it + 1 }")) {
            val js = transpileSource("fun test(): List<Int> = $root.take(2).toList()")
            assertContains(
                js,
                """import { KtoxSequence, ktox_generateSequence } from "./ktox_sequence.js";""",
                message = "`$root` needs the sequence runtime imported:\n$js",
            )
        }
    }

    @Test
    fun `file without asSequence does not emit sequence import`() {
        val js = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.filter { it > 0 }
            """.trimIndent()
        )
        assertFalse(js.contains("KtoxSequence"), "KtoxSequence should not appear without .asSequence()")
        assertFalse(js.contains("ktox_sequence"), "ktox_sequence import should not appear without .asSequence()")
    }

    // -------------------------------------------------------------------------
    // asSequence transpilation
    // -------------------------------------------------------------------------

    @Test
    fun `asSequence wraps receiver in KtoxSequence dot of`() {
        val js = transpileSource(
            """
            fun test(t: List<Int>) = t.asSequence()
            """.trimIndent()
        )
        assertContains(
            js,
            """
            function test(t) {
                return KtoxSequence.of(t);
            }
            """.trimIndent()
        )
    }

    // -------------------------------------------------------------------------
    // Intermediate and terminal chains
    // -------------------------------------------------------------------------

    @Test
    fun `filter on sequence emits KtoxSequence filter chain then Array dot from`() {
        val js = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().filter { it > 2 }.toList()
            """.trimIndent()
        )
        assertContains(
            js,
            """
            function test(t) {
                return Array.from(KtoxSequence.of(t).filter((it) => {
                    return it > 2;
                }));
            }
            """.trimIndent()
        )
    }

    @Test
    fun `map on sequence emits KtoxSequence map chain then Array dot from`() {
        val js = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().map { it * 2 }.toList()
            """.trimIndent()
        )
        assertContains(
            js,
            """
            function test(t) {
                return Array.from(KtoxSequence.of(t).map((it) => {
                    return Math.imul(it, 2);
                }));
            }
            """.trimIndent()
        )
    }

    @Test
    fun `filter-map chain emits fully chained KtoxSequence calls then Array dot from`() {
        val js = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().filter { it % 2 == 0 }.map { it * 10 }.toList()
            """.trimIndent()
        )
        assertContains(
            js,
            """
            function test(t) {
                return Array.from(KtoxSequence.of(t).filter((it) => {
                    return ktox_irem(it, 2) === 0;
                }).map((it) => {
                    return Math.imul(it, 10);
                }));
            }
            """.trimIndent()
        )
    }

    @Test
    fun `take on sequence emits KtoxSequence take chain then Array dot from`() {
        val js = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().take(3).toList()
            """.trimIndent()
        )
        assertContains(
            js,
            """
            function test(t) {
                return Array.from(KtoxSequence.of(t).take(3));
            }
            """.trimIndent()
        )
    }

    @Test
    fun `any on sequence uses KtoxSequence some method`() {
        val js = transpileSource(
            """
            fun test(t: List<Int>): Boolean =
                t.asSequence().any { it > 0 }
            """.trimIndent()
        )
        // `any` under its KOTLIN name, not Array's `some`. The no-predicate form is why: it lowered to
        // `receiver.length > 0`, and `length` on a KtoxSequence is a getter that COUNTS the whole
        // sequence — right for a finite one, never returning for an infinite one, where Kotlin
        // short-circuits on the first element. One branch for both forms, so they cannot diverge.
        assertContains(
            js,
            """
            function test(t) {
                return KtoxSequence.of(t).any((it) => {
                    return it > 0;
                });
            }
            """.trimIndent()
        )
    }

    // -------------------------------------------------------------------------
    // Callable-reference arguments (e.g. all(::isCute), filter(Cat::isCute))
    // -------------------------------------------------------------------------

    @Test
    fun `all with callable reference emits every with function value — not empty every`() {
        val js = transpileSource(
            """
            class Cat {
                companion object {
                    fun isCute(cat: Cat): Boolean = true
                }
            }
            fun test(cats: List<Cat>): Boolean = sequenceOf(Cat()).all(::isCute)
            """.trimIndent()
        )
        assertContains(
            js,
            """
            function test(cats) {
                return KtoxSequence.of([new Cat()]).every(Cat.isCute);
            }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `filter with callable reference emits filter with function value`() {
        val js = transpileSource(
            """
            class Cat {
                companion object {
                    fun isCute(cat: Cat): Boolean = true
                }
            }
            fun test(items: List<Cat>): List<Cat> = items.filter(::isCute)
            """.trimIndent()
        )
        assertContains(
            js,
            """
            function test(items) {
                return items.filter(Cat.isCute);
            }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `any with callable reference emits some with function value`() {
        val js = transpileSource(
            """
            class Cat {
                companion object {
                    fun isCute(cat: Cat): Boolean = true
                }
            }
            fun test(items: List<Cat>): Boolean = items.any(::isCute)
            """.trimIndent()
        )
        assertContains(js, "items.some(Cat.isCute)")
    }

    @Test
    fun `map with callable reference emits map with function value`() {
        val js = transpileSource(
            """
            fun toLen(s: String): Int = s.length
            fun test(items: List<String>): List<Int> = items.map(::toLen)
            """.trimIndent()
        )
        assertContains(js, "items.map(toLen)")
    }
}
