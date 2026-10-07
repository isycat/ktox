package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

/**
 * Tests for C++ transpilation of Kotlin collection operations.
 *
 * Kotlin → C++ mappings tested here:
 *   `forEach { }` → `ktox::forEach(c, [&](auto&& it) { ... })`
 *   `map { }`     → `ktox::map(c, [&](auto&& it) { return ...; })`
 *   `filter { }`  → `ktox::filter(c, [&](auto&& it) { return ...; })`
 *   `any { }`     → `ktox::any(c, [&](auto&& it) { return ...; })`
 *   `all { }`     → `ktox::all(c, [&](auto&& it) { return ...; })`
 *   `none { }`    → `ktox::none(c, [&](auto&& it) { return ...; })`
 *   `.first()`    → `ktox::first(c)` (throws NoSuchElementException on an empty receiver, as Kotlin does)
 *   `.last()`     → `ktox::last(c)`
 *   `.isEmpty()`  → `.empty()`
 *   `.isNotEmpty()` → `!c.empty()`
 *   `.sorted()`   → `ktox::sorted(c)`
 *   `.reversed()` → `ktox::reversed(c)`
 *   `.joinToString(sep)` → `ktox::joinToString(c, sep)`
 *   `.size`       → `.size()`
 */
class TranspilerCollectionOperationsTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-coll-test").toFile()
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

    // ------------------------------------------------------------------
    // forEach
    // ------------------------------------------------------------------

    @Test
    fun `forEach with implicit it maps to ktox-forEach`() {
        val cpp = transpileSource(
            """
            fun printAll(items: List<Int>) {
                items.forEach { println(it) }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto printAll(ktox::List<int32_t> items) {
                ktox::forEach(items, [&](auto&& it) {
                ktox::println(it);
            });
            """.trimIndent(),
        )
    }

    @Test
    fun `forEach with explicit parameter uses that name`() {
        val cpp = transpileSource(
            """
            fun printAll(items: List<String>) {
                items.forEach { s -> println(s) }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto printAll(ktox::List<std::string> items) {
                ktox::forEach(items, [&](auto s) {
                ktox::println(s);
            });
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // map
    // ------------------------------------------------------------------

    @Test
    fun `map with implicit it maps to ktox-map with return`() {
        val cpp = transpileSource(
            """
            fun doubled(items: List<Int>): List<Int> {
                return items.map { it * 2 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> doubled(ktox::List<int32_t> items) {
                return ktox::map(items, [&](auto&& it) {
                return ktox::mul32(it, 2);
            });
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // filter / filterNotNull / mapNotNull
    // ------------------------------------------------------------------

    @Test
    fun `filter with predicate maps to ktox-filter with return`() {
        val cpp = transpileSource(
            """
            fun positives(items: List<Int>): List<Int> {
                return items.filter { it > 0 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> positives(ktox::List<int32_t> items) {
                return ktox::filter(items, [&](auto&& it) {
                return it > 0;
            });
            """.trimIndent(),
        )
    }

    @Test
    fun `filterNotNull maps to ktox-filterNotNull`() {
        val cpp = transpileSource(
            """
            fun nonNulls(items: List<Int?>): List<Int> {
                return items.filterNotNull()
            }
            """.trimIndent(),
        )
        assertContains(cpp, "ktox::filterNotNull(items)")
    }

    @Test
    fun `mapNotNull maps to ktox-mapNotNull`() {
        val cpp = transpileSource(
            """
            fun mapped(items: List<Int>): List<Int> {
                return items.mapNotNull { if (it > 0) it else null }
            }
            """.trimIndent(),
        )
        assertContains(cpp, "ktox::mapNotNull(items, [&](auto&& it) {")
    }

    // ------------------------------------------------------------------
    // any / all / none
    // ------------------------------------------------------------------

    @Test
    fun `any with predicate maps to ktox-any`() {
        val cpp = transpileSource(
            """
            fun hasPositive(items: List<Int>): Boolean {
                return items.any { it > 0 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            bool hasPositive(ktox::List<int32_t> items) {
                return ktox::any(items, [&](auto&& it) {
                return it > 0;
            });
            """.trimIndent(),
        )
    }

    @Test
    fun `all with predicate maps to ktox-all`() {
        val cpp = transpileSource(
            """
            fun allPositive(items: List<Int>): Boolean {
                return items.all { it > 0 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            bool allPositive(ktox::List<int32_t> items) {
                return ktox::all(items, [&](auto&& it) {
                return it > 0;
            });
            """.trimIndent(),
        )
    }

    @Test
    fun `none with predicate maps to ktox-none`() {
        val cpp = transpileSource(
            """
            fun noneNegative(items: List<Int>): Boolean {
                return items.none { it < 0 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            bool noneNegative(ktox::List<int32_t> items) {
                return ktox::none(items, [&](auto&& it) {
                return it < 0;
            });
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // first / last
    // ------------------------------------------------------------------

    @Test
    fun `first() goes through the runtime`() {
        val cpp = transpileSource(
            """
            fun getFirst(items: List<Int>): Int {
                return items.first()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t getFirst(ktox::List<int32_t> items) {
                return ktox::first(items);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `last() goes through the runtime`() {
        val cpp = transpileSource(
            """
            fun getLast(items: List<Int>): Int {
                return items.last()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t getLast(ktox::List<int32_t> items) {
                return ktox::last(items);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // isEmpty / isNotEmpty
    // ------------------------------------------------------------------

    @Test
    fun `isEmpty() maps to empty()`() {
        val cpp = transpileSource(
            """
            fun checkEmpty(items: List<Int>): Boolean {
                return items.isEmpty()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            bool checkEmpty(ktox::List<int32_t> items) {
                return items.empty();
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `isNotEmpty() maps to not empty()`() {
        val cpp = transpileSource(
            """
            fun checkNotEmpty(items: List<Int>): Boolean {
                return items.isNotEmpty()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            bool checkNotEmpty(ktox::List<int32_t> items) {
                return !items.empty();
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // sorted / reversed
    // ------------------------------------------------------------------

    @Test
    fun `sorted() maps to ktox-sorted`() {
        val cpp = transpileSource(
            """
            fun sort(items: List<Int>): List<Int> {
                return items.sorted()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> sort(ktox::List<int32_t> items) {
                return ktox::sorted(items);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `reversed() maps to ktox-reversed`() {
        val cpp = transpileSource(
            """
            fun reverse(items: List<Int>): List<Int> {
                return items.reversed()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> reverse(ktox::List<int32_t> items) {
                return ktox::reversed(items);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // joinToString
    // ------------------------------------------------------------------

    @Test
    fun `joinToString with separator maps to ktox-joinToString`() {
        val cpp = transpileSource(
            """
            fun joined(items: List<String>): String {
                return items.joinToString(", ")
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string joined(ktox::List<std::string> items) {
                return ktox::joinToString(items, ", ");
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // size property
    // ------------------------------------------------------------------

    @Test
    fun `size property maps to size() method`() {
        val cpp = transpileSource(
            """
            fun count(items: List<Int>): Int {
                return items.size
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t count(ktox::List<int32_t> items) {
                return static_cast<int32_t>(items.size());
            }
            """.trimIndent(),
        )
    }
}
