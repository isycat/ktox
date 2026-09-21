package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for C++ string interpolation correctness.
 *
 * The transpiler uses `ktox::toString(x)` (from ktox-lib.hpp) for all
 * string template expansions.  This works for any type that implements
 * `operator<<` — including `std::string`, numeric types, and custom
 * structs — unlike `std::to_string` which only works for numeric types.
 */
class TranspilerStringInterpolationTest {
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

    @Test
    fun `string template with Int variable uses ktox toString`() {
        val cpp = transpileSource(
            """
            fun test(n: Int): String {
                return "value is ${'$'}n"
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string test(int32_t n) {
                return "value is " + ktox::toString(n) + "";
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("std::to_string"), "std::to_string must not appear; use ktox::toString instead")
    }

    @Test
    fun `string template with String variable uses ktox toString`() {
        val cpp = transpileSource(
            """
            fun greet(name: String): String {
                return "Hello, ${'$'}name!"
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string greet(std::string name) {
                return "Hello, " + ktox::toString(name) + "!";
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `string template with block expression uses ktox toString`() {
        val cpp = transpileSource(
            """
            fun test(a: Int, b: Int): String {
                return "sum is ${'$'}{a + b}"
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string test(int32_t a, int32_t b) {
                return "sum is " + ktox::toString(ktox::add32(a, b)) + "";
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `string template with multiple parts concatenates correctly`() {
        val cpp = transpileSource(
            """
            fun describe(name: String, age: Int): String {
                return "${'$'}name is ${'$'}age years old"
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string describe(std::string name, int32_t age) {
                return "" + ktox::toString(name) + " is " + ktox::toString(age) + " years old";
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `empty string template produces empty string`() {
        val cpp = transpileSource(
            """
            fun empty(): String = ""
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string empty() {
                return "";
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `plain string literal without template entries is unchanged`() {
        val cpp = transpileSource(
            """
            fun hello(): String = "hello world"
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string hello() {
                return "hello world";
            }
            """.trimIndent(),
        )
    }
}
