package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for advanced C++ transpilation of Kotlin collection operations:
 *   `flatMap { }`          → `ktox::flatMap(c, lambda)`
 *   `zip(other)`           → `ktox::zip(c, other)`
 *   `take(n)` / `drop(n)`  → `ktox::take` / `ktox::drop`
 *   `takeWhile` / `dropWhile` → `ktox::take_while` / `ktox::drop_while`
 *   `distinct()`           → `ktox::distinct(c)`
 *   `sum()`                → `ktox::sum(c)`
 *   `sumOf { }`            → `ktox::sumOf(c, lambda)` (not std::accumulate hack)
 *   `fold(seed) { }`       → `ktox::fold(c, seed, lambda)`
 *   `reduce { }`           → `ktox::reduce(c, lambda)`
 *   `forEachIndexed { }`   → `ktox::forEachIndexed(c, lambda)`
 *   `mapIndexed { }`       → `ktox::mapIndexed(c, lambda)`
 *   `filterIndexed { }`    → `ktox::filterIndexed(c, lambda)`
 *   `groupBy { }`          → `ktox::groupBy(c, lambda)`
 *   `associateBy { }`      → `ktox::associateBy(c, lambda)`
 *   `sortedBy { }`         → `ktox::sortedBy(c, lambda)`
 *   `sortedByDescending { }` → `ktox::sortedByDescending(c, lambda)`
 *   `minByOrNull { }`      → `ktox::minByOrNull(c, lambda)`
 *   `maxByOrNull { }`      → `ktox::maxByOrNull(c, lambda)`
 *   `flatten()`            → `ktox::flatten(c)`
 *   `.plus(other)`         → `ktox::concat(c, other)`
 *   `for ((k, v) in map)`  → `for (auto& [k, v] : map)`
 */
class TranspilerAdvancedCollectionsTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-adv-coll-test").toFile()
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
    // flatMap
    // ------------------------------------------------------------------

    @Test
    fun `flatMap maps to ktox-flatMap with implicit return`() {
        val cpp = transpileSource(
            """
            fun test(nested: List<List<Int>>): List<Int> {
                return nested.flatMap { it }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> test(ktox::List<ktox::List<int32_t>> nested) {
                return ktox::flatMap(nested, [&](auto&& it) {
                return it;
            });
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // zip
    // ------------------------------------------------------------------

    @Test
    fun `zip maps to ktox-zip`() {
        val cpp = transpileSource(
            """
            fun test(a: List<Int>, b: List<String>) {
                val zipped = a.zip(b)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
                const auto zipped = ktox::zip(a, b);
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // take / drop
    // ------------------------------------------------------------------

    @Test
    fun `take maps to ktox-take`() {
        val cpp = transpileSource(
            """
            fun first3(items: List<Int>): List<Int> {
                return items.take(3)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> first3(ktox::List<int32_t> items) {
                return ktox::take(items, 3);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `drop maps to ktox-drop`() {
        val cpp = transpileSource(
            """
            fun skipFirst2(items: List<Int>): List<Int> {
                return items.drop(2)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> skipFirst2(ktox::List<int32_t> items) {
                return ktox::drop(items, 2);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // takeWhile / dropWhile
    // ------------------------------------------------------------------

    @Test
    fun `takeWhile maps to ktox-take_while`() {
        val cpp = transpileSource(
            """
            fun small(items: List<Int>): List<Int> {
                return items.takeWhile { it < 5 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> small(ktox::List<int32_t> items) {
                return ktox::take_while(items, [&](auto&& it) {
                return it < 5;
            });
            """.trimIndent(),
        )
    }

    @Test
    fun `dropWhile maps to ktox-drop_while`() {
        val cpp = transpileSource(
            """
            fun skipSmall(items: List<Int>): List<Int> {
                return items.dropWhile { it < 5 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> skipSmall(ktox::List<int32_t> items) {
                return ktox::drop_while(items, [&](auto&& it) {
                return it < 5;
            });
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // distinct
    // ------------------------------------------------------------------

    @Test
    fun `distinct maps to ktox-distinct`() {
        val cpp = transpileSource(
            """
            fun unique(items: List<Int>): List<Int> {
                return items.distinct()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> unique(ktox::List<int32_t> items) {
                return ktox::distinct(items);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // sum / sumOf
    // ------------------------------------------------------------------

    @Test
    fun `sum maps to ktox-sum`() {
        val cpp = transpileSource(
            """
            fun total(items: List<Int>): Int {
                return items.sum()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t total(ktox::List<int32_t> items) {
                return ktox::sum(items);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `sumOf maps to ktox-sumOf with implicit return lambda`() {
        val cpp = transpileSource(
            """
            fun totalLength(words: List<String>): Int {
                return words.sumOf { it.length }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t totalLength(ktox::List<std::string> words) {
                return ktox::sumOf(words, [&](auto&& it) {
                return static_cast<int32_t>(it.size());
            });
            """.trimIndent(),
        )
        assertFalse(cpp.contains("std::accumulate"), "sumOf must use ktox::sumOf, not std::accumulate directly")
    }

    // ------------------------------------------------------------------
    // fold / reduce
    // ------------------------------------------------------------------

    @Test
    fun `fold maps to ktox-fold with seed and lambda`() {
        val cpp = transpileSource(
            """
            fun sumFold(items: List<Int>): Int {
                return items.fold(0) { acc, it -> acc + it }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t sumFold(ktox::List<int32_t> items) {
                return ktox::fold(items, 0, [&](auto acc, auto it) {
                return acc + it;
            });
            """.trimIndent(),
        )
    }

    @Test
    fun `reduce maps to ktox-reduce with lambda`() {
        val cpp = transpileSource(
            """
            fun product(items: List<Int>): Int {
                return items.reduce { acc, it -> acc * it }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t product(ktox::List<int32_t> items) {
                return ktox::reduce(items, [&](auto acc, auto it) {
                return acc * it;
            });
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // forEachIndexed / mapIndexed / filterIndexed
    // ------------------------------------------------------------------

    @Test
    fun `forEachIndexed maps to ktox-forEachIndexed`() {
        val cpp = transpileSource(
            """
            fun printWithIndex(items: List<String>) {
                items.forEachIndexed { index, item -> println(item) }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto printWithIndex(ktox::List<std::string> items) {
                ktox::forEachIndexed(items, [&](auto index, auto item) {
                println(item);
            });
            """.trimIndent(),
        )
    }

    @Test
    fun `mapIndexed maps to ktox-mapIndexed`() {
        val cpp = transpileSource(
            """
            fun withIndices(items: List<String>): List<Int> {
                return items.mapIndexed { index, _ -> index * 2 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> withIndices(ktox::List<std::string> items) {
                return ktox::mapIndexed(items, [&](auto index, auto __1) {
                return index * 2;
            });
            """.trimIndent(),
        )
    }

    @Test
    fun `filterIndexed maps to ktox-filterIndexed`() {
        val cpp = transpileSource(
            """
            fun evenIndexed(items: List<Int>): List<Int> {
                return items.filterIndexed { index, _ -> index % 2 == 0 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> evenIndexed(ktox::List<int32_t> items) {
                return ktox::filterIndexed(items, [&](auto index, auto __1) {
                return index % 2 == 0;
            });
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // groupBy / associateBy
    // ------------------------------------------------------------------

    @Test
    fun `groupBy maps to ktox-groupBy`() {
        val cpp = transpileSource(
            """
            fun groupByMod(items: List<Int>) {
                val grouped = items.groupBy { it % 2 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
                const auto grouped = ktox::groupBy(items, [&](auto&& it) {
                return it % 2;
            });
            """.trimIndent(),
        )
    }

    @Test
    fun `associateBy maps to ktox-associateBy`() {
        val cpp = transpileSource(
            """
            fun byFirst(words: List<String>) {
                val map = words.associateBy { it.first() }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
                const auto map = ktox::associateBy(words, [&](auto&& it) {
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // sortedBy / sortedByDescending
    // ------------------------------------------------------------------

    @Test
    fun `sortedBy maps to ktox-sortedBy`() {
        val cpp = transpileSource(
            """
            fun sortByLength(words: List<String>): List<String> {
                return words.sortedBy { it.length }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<std::string> sortByLength(ktox::List<std::string> words) {
                return ktox::sortedBy(words, [&](auto&& it) {
                return static_cast<int32_t>(it.size());
            });
            """.trimIndent(),
        )
        assertFalse(cpp.contains("ktox::sorted(words)"), "sortedBy must use ktox::sortedBy, not ktox::sorted")
    }

    @Test
    fun `sortedByDescending maps to ktox-sortedByDescending`() {
        val cpp = transpileSource(
            """
            fun sortByLengthDesc(words: List<String>): List<String> {
                return words.sortedByDescending { it.length }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<std::string> sortByLengthDesc(ktox::List<std::string> words) {
                return ktox::sortedByDescending(words, [&](auto&& it) {
                return static_cast<int32_t>(it.size());
            });
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // minByOrNull / maxByOrNull
    // ------------------------------------------------------------------

    @Test
    fun `minByOrNull maps to ktox-minByOrNull`() {
        val cpp = transpileSource(
            """
            fun shortest(words: List<String>): String? {
                return words.minByOrNull { it.length }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::optional<std::string> shortest(ktox::List<std::string> words) {
                return ktox::minByOrNull(words, [&](auto&& it) {
                return static_cast<int32_t>(it.size());
            });
            """.trimIndent(),
        )
    }

    @Test
    fun `maxByOrNull maps to ktox-maxByOrNull`() {
        val cpp = transpileSource(
            """
            fun longest(words: List<String>): String? {
                return words.maxByOrNull { it.length }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::optional<std::string> longest(ktox::List<std::string> words) {
                return ktox::maxByOrNull(words, [&](auto&& it) {
                return static_cast<int32_t>(it.size());
            });
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // flatten
    // ------------------------------------------------------------------

    @Test
    fun `flatten maps to ktox-flatten`() {
        val cpp = transpileSource(
            """
            fun flat(nested: List<List<Int>>): List<Int> {
                return nested.flatten()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> flat(ktox::List<ktox::List<int32_t>> nested) {
                return ktox::flatten(nested);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // plus (concat)
    // ------------------------------------------------------------------

    @Test
    fun `plus on collections maps to ktox-concat`() {
        val cpp = transpileSource(
            """
            fun merge(a: List<Int>, b: List<Int>): List<Int> {
                return a.plus(b)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> merge(ktox::List<int32_t> a, ktox::List<int32_t> b) {
                return ktox::concat(a, b);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // for-loop destructuring: for ((k, v) in map)
    // ------------------------------------------------------------------

    @Test
    fun `for-loop destructuring pair emits C++17 structured binding`() {
        val cpp = transpileSource(
            """
            fun sumValues(m: Map<String, Int>): Int {
                var total = 0
                for ((k, v) in m) {
                    total += v
                }
                return total
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
                for (auto& [k, v] : m) {
            """.trimIndent(),
        )
        assertFalse(cpp.contains("auto& (k, v)"), "destructuring for-loop must use [k, v] not (k, v)")
    }

    // ------------------------------------------------------------------
    // toMap
    // ------------------------------------------------------------------

    @Test
    fun `toMap converts list of pairs to unordered_map`() {
        val cpp = transpileSource(
            """
            fun makeMap(entries: List<Pair<String, Int>>): Map<String, Int> {
                return entries.toMap()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
                return ktox::toMap(entries);
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // Pair / Triple constructors
    // ------------------------------------------------------------------

    @Test
    fun `Pair constructor maps to std-make_pair`() {
        val cpp = transpileSource(
            """
            fun makePair(a: Int, b: String) {
                val p = Pair(a, b)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
                const auto p = std::make_pair(a, b);
            """.trimIndent(),
        )
        assertFalse(cpp.contains("Pair(a, b)"), "Pair constructor must be replaced with std::make_pair")
    }

    @Test
    fun `Triple constructor maps to std-make_tuple`() {
        val cpp = transpileSource(
            """
            fun makeTriple(a: Int, b: String, c: Boolean) {
                val t = Triple(a, b, c)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
                const auto t = std::make_tuple(a, b, c);
            """.trimIndent(),
        )
        assertFalse(cpp.contains("Triple(a, b, c)"), "Triple constructor must be replaced with std::make_tuple")
    }

    // ------------------------------------------------------------------
    // Index lookups and slicing
    // ------------------------------------------------------------------

    @Test
    fun `indexOfFirst maps to ktox-indexOfFirst with implicit return`() {
        val cpp = transpileSource("fun test(xs: List<Int>): Int = xs.indexOfFirst { it > 2 }")
        assertContains(cpp, "ktox::indexOfFirst(xs, [&](auto&& it) {")
        // A bare member call also loses the lambda's implicit return, so the predicate is void.
        assertContains(cpp, "return it > 2;")
        assertFalse(cpp.contains("xs.indexOfFirst("), "must not emit a bare member call:\n$cpp")
    }

    @Test
    fun `indexOfLast maps to ktox-indexOfLast`() {
        val cpp = transpileSource("fun test(xs: List<Int>): Int = xs.indexOfLast { it > 2 }")
        assertContains(cpp, "ktox::indexOfLast(xs, [&](auto&& it) {")
        assertFalse(cpp.contains("xs.indexOfLast("), "must not emit a bare member call:\n$cpp")
    }

    @Test
    fun `subList maps to ktox-subList`() {
        val cpp = transpileSource("fun test(xs: List<Int>): List<Int> = xs.subList(0, 2)")
        assertContains(cpp, "ktox::subList(xs, 0, 2)")
        assertFalse(cpp.contains("xs.subList("), "must not emit a bare member call:\n$cpp")
    }

    // ------------------------------------------------------------------
    // Collection + / - : ktox::List and ktox::LinkedMap define no such
    // operators, so a raw `a + b` is a COMPILE error.
    // ------------------------------------------------------------------

    @Test
    fun `List plus element maps to ktox-plus`() {
        val cpp = transpileSource("fun test(xs: List<Int>, x: Int): List<Int> = xs + x")
        assertContains(cpp, "ktox::plus(xs, x)")
    }

    @Test
    fun `List plus List maps to ktox-plus`() {
        val cpp = transpileSource("fun test(xs: List<Int>, ys: List<Int>): List<Int> = xs + ys")
        assertContains(cpp, "ktox::plus(xs, ys)")
    }

    @Test
    fun `List minus maps to ktox-minus`() {
        val cpp = transpileSource("fun test(xs: List<Int>, ys: List<Int>): List<Int> = xs - ys")
        assertContains(cpp, "ktox::minus(xs, ys)")
    }

    @Test
    fun `Map plus pair maps to ktox-mapPlus`() {
        val cpp =
            transpileSource(
                """fun test(m: Map<String, Int>): Map<String, Int> = m + ("a" to 1)""",
            )
        assertContains(cpp, "ktox::mapPlus(m, ")
    }

    @Test
    fun `Int plus Int stays a bare addition`() {
        val cpp = transpileSource("fun test(a: Int, b: Int): Int = a + b")
        assertContains(cpp, "return a + b;")
        assertFalse(cpp.contains("ktox::plus"), "numeric addition must not route through ktox::plus:\n$cpp")
    }
}
