package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for C++ transpilation of Kotlin map operations and additional string methods:
 *
 * Map operations:
 *   `map.containsKey(k)`        → `map.count(k) > 0`
 *   `map.containsValue(v)`      → `ktox::containsValue(map, v)`
 *   `map.getOrDefault(k, d)`    → `ktox::getOrDefault(map, k, d)`
 *   `map.isEmpty()`             → `map.empty()`
 *   `map.isNotEmpty()`          → `!map.empty()`
 *   `map.size`                  → `map.size()`
 *   `map.keys`                  → `ktox::keys(map)`
 *   `map.values`                → `ktox::values(map)`
 *   `map.mapValues { }`         → `ktox::mapValues(map, lambda)`
 *   `map.mapKeys { }`           → `ktox::mapKeys(map, lambda)`
 *   `map.filterKeys { }`        → `ktox::filterKeys(map, lambda)`
 *   `map.filterValues { }`      → `ktox::filterValues(map, lambda)`
 *   `map.put(k, v)`             → `(map[k] = v)`
 *   `for ((k, v) in map)`       → `for (auto&& [k, v] : map)`
 *
 * Additional string methods:
 *   `.isBlank()`                → `ktox::is_blank(s)`
 *   `.isNotBlank()`             → `!ktox::is_blank(s)`
 *   `.padStart(n, c)`           → `ktox::pad_start(s, n)`
 *   `.padEnd(n, c)`             → `ktox::pad_end(s, n)`
 *   `.removePrefix(p)`          → `ktox::remove_prefix(s, p)`
 *   `.removeSuffix(p)`          → `ktox::remove_suffix(s, p)`
 *   `.repeat(n)`                → `ktox::str_repeat(s, n)`
 *   `.lines()`                  → `ktox::split(s, "\\n")`
 *   `.contains(sub)`            → `ktox::contains(s, sub)`
 *   `.trimStart()` / `.trimEnd()` → `ktox::ltrim` / `ktox::rtrim`
 *   `with(obj) { }`             → `ktox::with(obj, lambda)`
 *   `.toString()`               → `ktox::toString(x)` (not std::to_string)
 */
class TranspilerMapAndStringTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-map-str-test").toFile()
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
    // containsKey
    // ------------------------------------------------------------------

    @Test
    fun `containsKey maps to map-count greater than zero`() {
        val cpp = transpileSource(
            """
            fun hasKey(m: Map<String, Int>, k: String): Boolean {
                return m.containsKey(k)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            bool hasKey(ktox::LinkedMap<std::string, int32_t> m, std::string k) {
                return m.count(k) > 0;
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // containsValue
    // ------------------------------------------------------------------

    @Test
    fun `containsValue maps to ktox-containsValue`() {
        val cpp = transpileSource(
            """
            fun hasValue(m: Map<String, Int>, v: Int): Boolean {
                return m.containsValue(v)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            bool hasValue(ktox::LinkedMap<std::string, int32_t> m, int32_t v) {
                return ktox::containsValue(m, v);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // getOrDefault
    // ------------------------------------------------------------------

    @Test
    fun `getOrDefault maps to ktox-getOrDefault`() {
        val cpp = transpileSource(
            """
            fun safeGet(m: Map<String, Int>, k: String): Int {
                return m.getOrDefault(k, 0)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t safeGet(ktox::LinkedMap<std::string, int32_t> m, std::string k) {
                return ktox::getOrDefault(m, k, 0);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // map isEmpty / isNotEmpty
    // ------------------------------------------------------------------

    @Test
    fun `map isEmpty maps to empty()`() {
        val cpp = transpileSource(
            """
            fun checkEmpty(m: Map<String, Int>): Boolean {
                return m.isEmpty()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            bool checkEmpty(ktox::LinkedMap<std::string, int32_t> m) {
                return m.empty();
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `map isNotEmpty maps to not empty()`() {
        val cpp = transpileSource(
            """
            fun checkNotEmpty(m: Map<String, Int>): Boolean {
                return m.isNotEmpty()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            bool checkNotEmpty(ktox::LinkedMap<std::string, int32_t> m) {
                return !m.empty();
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // map.size
    // ------------------------------------------------------------------

    @Test
    fun `map size maps to size()`() {
        val cpp = transpileSource(
            """
            fun mapCount(m: Map<String, Int>): Int {
                return m.size
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t mapCount(ktox::LinkedMap<std::string, int32_t> m) {
                return static_cast<int32_t>(m.size());
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // map.keys / map.values
    // ------------------------------------------------------------------

    @Test
    fun `map keys property maps to ktox-keys`() {
        val cpp = transpileSource(
            """
            fun getKeys(m: Map<String, Int>): List<String> {
                return m.keys
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<std::string> getKeys(ktox::LinkedMap<std::string, int32_t> m) {
                return ktox::keys(m);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `map values property maps to ktox-values`() {
        val cpp = transpileSource(
            """
            fun getValues(m: Map<String, Int>): List<Int> {
                return m.values
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> getValues(ktox::LinkedMap<std::string, int32_t> m) {
                return ktox::values(m);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // mapValues / mapKeys / filterKeys / filterValues
    // ------------------------------------------------------------------

    @Test
    fun `mapValues maps to ktox-mapValues`() {
        val cpp = transpileSource(
            """
            fun doubleValues(m: Map<String, Int>): Map<String, Int> {
                return m.mapValues { it.value * 2 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
                return ktox::mapValues(m, [&](auto&& it) {
                return ktox::mul32(it.second, 2);
            });
            """.trimIndent(),
        )
    }

    @Test
    fun `filterKeys maps to ktox-filterKeys`() {
        val cpp = transpileSource(
            """
            fun filterByKey(m: Map<String, Int>): Map<String, Int> {
                return m.filterKeys { it.startsWith("a") }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
                return ktox::filterKeys(m, [&](auto&& it) {
                return ktox::starts_with(it, "a");
            });
            """.trimIndent(),
        )
    }

    @Test
    fun `filterValues maps to ktox-filterValues`() {
        val cpp = transpileSource(
            """
            fun filterPositive(m: Map<String, Int>): Map<String, Int> {
                return m.filterValues { it > 0 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
                return ktox::filterValues(m, [&](auto&& it) {
                return it > 0;
            });
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // put
    // ------------------------------------------------------------------

    @Test
    fun `put is the map's put, which answers the value the key held`() {
        val cpp = transpileSource(
            """
            fun insertEntry(m: MutableMap<String, Int>) {
                m.put("key", 42)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
                m.put("key", 42);
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // String isBlank / isNotBlank
    // ------------------------------------------------------------------

    @Test
    fun `isBlank maps to ktox-is_blank`() {
        val cpp = transpileSource(
            """
            fun checkBlank(s: String): Boolean {
                return s.isBlank()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            bool checkBlank(std::string s) {
                return ktox::is_blank(s);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `isNotBlank maps to negated ktox-is_blank`() {
        val cpp = transpileSource(
            """
            fun checkNotBlank(s: String): Boolean {
                return s.isNotBlank()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            bool checkNotBlank(std::string s) {
                return !ktox::is_blank(s);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // padStart / padEnd
    // ------------------------------------------------------------------

    @Test
    fun `padStart maps to ktox-pad_start`() {
        val cpp = transpileSource(
            """
            fun padded(s: String): String {
                return s.padStart(10)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string padded(std::string s) {
                return ktox::pad_start(s, 10);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `padEnd maps to ktox-pad_end`() {
        val cpp = transpileSource(
            """
            fun padded(s: String): String {
                return s.padEnd(10)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string padded(std::string s) {
                return ktox::pad_end(s, 10);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // removePrefix / removeSuffix
    // ------------------------------------------------------------------

    @Test
    fun `removePrefix maps to ktox-remove_prefix`() {
        val cpp = transpileSource(
            """
            fun stripPrefix(s: String): String {
                return s.removePrefix("<<")
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string stripPrefix(std::string s) {
                return ktox::remove_prefix(s, "<<");
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `removeSuffix maps to ktox-remove_suffix`() {
        val cpp = transpileSource(
            """
            fun stripSuffix(s: String): String {
                return s.removeSuffix(">>")
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string stripSuffix(std::string s) {
                return ktox::remove_suffix(s, ">>");
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // repeat (string method)
    // ------------------------------------------------------------------

    @Test
    fun `string repeat maps to ktox-str_repeat`() {
        val cpp = transpileSource(
            """
            fun repeated(s: String): String {
                return s.repeat(3)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string repeated(std::string s) {
                return ktox::str_repeat(s, 3);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // lines
    // ------------------------------------------------------------------

    @Test
    fun `lines splits at every line break, through the Kotlin-written runtime`() {
        val cpp = transpileSource(
            """
            fun getLines(s: String): List<String> {
                return s.lines()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<std::string> getLines(std::string s) {
                return CharSequence_lines(s);
            }
            """.trimIndent(),
        )
        assertContains(cpp, """return CharSequence_split(self, ktox::List<std::string>{"\r\n", "\n", "\r"});""")
    }

    // ------------------------------------------------------------------
    // trimStart / trimEnd
    // ------------------------------------------------------------------

    @Test
    fun `trimStart maps to ktox-ltrim`() {
        val cpp = transpileSource(
            """
            fun ltrimmed(s: String): String {
                return s.trimStart()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string ltrimmed(std::string s) {
                return ktox::ltrim(s);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `trimEnd maps to ktox-rtrim`() {
        val cpp = transpileSource(
            """
            fun rtrimmed(s: String): String {
                return s.trimEnd()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string rtrimmed(std::string s) {
                return ktox::rtrim(s);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // toString uses ktox::toString (not std::to_string)
    // ------------------------------------------------------------------

    @Test
    fun `toString maps to ktox-toString not std-to_string`() {
        val cpp = transpileSource(
            """
            fun stringify(n: Int): String {
                return n.toString()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string stringify(int32_t n) {
                return ktox::toString(n);
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("std::to_string"), "toString must use ktox::toString, not std::to_string")
    }

    // ------------------------------------------------------------------
    // with scope function
    // ------------------------------------------------------------------

    @Test
    fun `with scope function maps to ktox-with`() {
        val cpp = transpileSource(
            """
            fun test(n: Int): Int {
                return with(n) {
                    this * 2
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t test(int32_t n) {
                return ktox::with(n, [&](auto& self) {
                return ktox::mul32(self, 2);
            });
            }
            """.trimIndent(),
        )
    }
}
