package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests that the C++ transpiler correctly handles Kotlin sequence chains.
 *
 * Key invariants:
 * - `asSequence()` emits `ktox::asSequence($receiver)`, wrapping the vector in
 *   a lazy `KtoxSequence<T>` defined in `ktox-lib.hpp`.
 * - Subsequent operations (filter, map, take, …) are overloaded in `ktox-lib.hpp`
 *   to accept `KtoxSequence<T>` and delegate lazily.
 * - `toList()` emits `ktox::toList($receiver)` which works for both
 *   `KtoxSequence<T>` and `ktox::List<T>` via overloaded functions.
 * - Files without `.asSequence()` must NOT introduce sequence-related output.
 */
class TranspilerCppSequenceTest {

    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-seq-test").toFile()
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
    // asSequence transpilation
    // -------------------------------------------------------------------------

    @Test
    fun `asSequence wraps receiver in ktox asSequence`() {
        val cpp = transpileSource(
            """
            fun test(t: List<Int>) = t.asSequence()
            """.trimIndent()
        )
        assertContains(
            cpp,
            """
            auto test(ktox::List<int32_t> t) {
                return ktox::asSequence(t);
            }
            """.trimIndent()
        )
    }

    @Test
    fun `file without asSequence does not emit asSequence call`() {
        val cpp = transpileSource(
            """
            fun test(t: List<Int>): List<Int> = t.filter { it > 0 }.toList()
            """.trimIndent()
        )
        assertFalse(cpp.contains("asSequence"), "asSequence must not appear without .asSequence() in source")
    }

    // -------------------------------------------------------------------------
    // Intermediate and terminal chains
    // -------------------------------------------------------------------------

    @Test
    fun `filter on sequence chain emits ktox filter on asSequence then ktox toList`() {
        val cpp = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().filter { it > 2 }.toList()
            """.trimIndent()
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> test(ktox::List<int32_t> t) {
                return ktox::toList(ktox::filter(ktox::asSequence(t), [&](auto&& it) {
                return it > 2;
            }));
            }
            """.trimIndent()
        )
    }

    @Test
    fun `map on sequence chain emits ktox map on asSequence then ktox toList`() {
        val cpp = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().map { it * 2 }.toList()
            """.trimIndent()
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> test(ktox::List<int32_t> t) {
                return ktox::toList(ktox::map(ktox::asSequence(t), [&](auto&& it) {
                return ktox::mul32(it, 2);
            }));
            }
            """.trimIndent()
        )
    }

    @Test
    fun `filter-map chain emits correctly nested ktox calls`() {
        val cpp = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().filter { it % 2 == 0 }.map { it * 10 }.toList()
            """.trimIndent()
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> test(ktox::List<int32_t> t) {
                return ktox::toList(ktox::map(ktox::filter(ktox::asSequence(t), [&](auto&& it) {
                return ktox::rem32(it, 2) == 0;
            }), [&](auto&& it) {
                return ktox::mul32(it, 10);
            }));
            }
            """.trimIndent()
        )
    }

    @Test
    fun `take on sequence chain emits ktox take on asSequence then ktox toList`() {
        val cpp = transpileSource(
            """
            fun test(t: List<Int>): List<Int> =
                t.asSequence().take(3).toList()
            """.trimIndent()
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> test(ktox::List<int32_t> t) {
                return ktox::toList(ktox::take(ktox::asSequence(t), 3));
            }
            """.trimIndent()
        )
    }

    @Test
    fun `any on sequence chain emits ktox any on asSequence`() {
        val cpp = transpileSource(
            """
            fun test(t: List<Int>): Boolean =
                t.asSequence().any { it > 0 }
            """.trimIndent()
        )
        assertContains(
            cpp,
            """
            bool test(ktox::List<int32_t> t) {
                return ktox::any(ktox::asSequence(t), [&](auto&& it) {
                return it > 0;
            });
            }
            """.trimIndent()
        )
    }
}
