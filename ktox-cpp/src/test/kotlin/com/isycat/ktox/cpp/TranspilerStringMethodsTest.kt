package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for C++ transpilation of Kotlin String methods.
 *
 * Kotlin → C++ mappings tested here:
 *   `.length`          → `.size()`
 *   `.uppercase()`     → `ktox::to_upper(s)`
 *   `.lowercase()`     → `ktox::to_lower(s)`
 *   `.trim()`          → `ktox::trim(s)`
 *   `.startsWith(p)`   → `ktox::starts_with(s, p)`
 *   `.endsWith(s)`     → `ktox::ends_with(s, p)`
 *   `.replace(o,n)`    → `ktox::replace_all(s, o, n)`
 *   `.split(d)`        → `ktox::split(s, d)`
 *   `.toInt()`         → `std::stoi(s)`
 *   `.toDouble()`      → `std::stod(s)`
 *   `.toFloat()`       → `std::stof(s)`
 */
class TranspilerStringMethodsTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-string-test").toFile()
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
    // .length property
    // ------------------------------------------------------------------

    @Test
    fun `length property maps to size()`() {
        val cpp = transpileSource(
            """
            fun len(s: String): Int {
                return s.length
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t len(std::string s) {
                return static_cast<int32_t>(s.size());
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("s.length"), "Kotlin .length must not appear verbatim in C++ output")
    }

    // ------------------------------------------------------------------
    // Case conversion
    // ------------------------------------------------------------------

    @Test
    fun `uppercase maps to ktox-to_upper`() {
        val cpp = transpileSource(
            """
            fun shout(s: String): String {
                return s.uppercase()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string shout(std::string s) {
                return ktox::to_upper(s);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `lowercase maps to ktox-to_lower`() {
        val cpp = transpileSource(
            """
            fun quiet(s: String): String {
                return s.lowercase()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string quiet(std::string s) {
                return ktox::to_lower(s);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // Trimming
    // ------------------------------------------------------------------

    @Test
    fun `trim maps to ktox-trim`() {
        val cpp = transpileSource(
            """
            fun clean(s: String): String {
                return s.trim()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string clean(std::string s) {
                return ktox::trim(s);
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // Prefix / suffix checks
    // ------------------------------------------------------------------

    @Test
    fun `startsWith maps to ktox-starts_with`() {
        val cpp = transpileSource(
            """
            fun startsWithHello(s: String): Boolean {
                return s.startsWith("hello")
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            bool startsWithHello(std::string s) {
                return ktox::starts_with(s, "hello");
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `endsWith maps to ktox-ends_with`() {
        val cpp = transpileSource(
            """
            fun endsWithBang(s: String): Boolean {
                return s.endsWith("!")
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            bool endsWithBang(std::string s) {
                return ktox::ends_with(s, "!");
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // Replace and split
    // ------------------------------------------------------------------

    @Test
    fun `replace is the Kotlin-written runtime's`() {
        val cpp = transpileSource(
            """
            fun swapChars(s: String): String {
                return s.replace("a", "b")
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string swapChars(std::string s) {
                return replace(s, "a", "b");
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `split is the Kotlin-written runtime's, answering a list of strings`() {
        val cpp = transpileSource(
            """
            fun tokenize(s: String): List<String> {
                return s.split(",")
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<std::string> tokenize(std::string s) {
                return CharSequence_split(s, ktox::List<std::string>{","});
            }
            """.trimIndent(),
        )
    }

    // ------------------------------------------------------------------
    // Numeric conversions
    // ------------------------------------------------------------------

    @Test
    fun `toInt maps to the runtime's whole-string parse`() {
        val cpp = transpileSource(
            """
            fun parse(s: String): Int {
                return s.toInt()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t parse(std::string s) {
                return ktox::toInt(s);
            }
            """.trimIndent(),
        )
    }

    @Test
    // A String's toDouble is the Kotlin-written runtime's grammar, declared into the file; a number's widens.
    fun `toDouble goes through the Kotlin-written grammar, which parses a String`() {
        val cpp = transpileSource(
            """
            fun parseDouble(s: String): Double {
                return s.toDouble()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            double parseDouble(std::string s) {
                return toDouble(s);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `toFloat goes through the Kotlin-written grammar, which parses a String`() {
        val cpp = transpileSource(
            """
            fun parseAsFloat(s: String): Float {
                return s.toFloat()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            float parseAsFloat(std::string s) {
                return toFloat(s);
            }
            """.trimIndent(),
        )
    }
}
