package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

/**
 * Tests for C++ transpilation of Kotlin scope functions:
 *   - `let` → `ktox::let(receiver, [&](auto& it) { return ...; })`
 *   - `also` → `ktox::also(receiver, [&](auto& it) { ...; })`
 *   - `apply` → `ktox::apply(receiver, [&](auto& self) { ...; })`
 *   - `run` → `ktox::run([&]() { return ...; })`
 *   - `takeIf` → `ktox::takeIf(receiver, [&](auto& it) { return ...; })`
 *   - `repeat` → `ktox::repeat(n, [&](int32_t __i) { ...; })`
 */
class TranspilerScopeFunctionsTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-scope-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file)
    }

    // ------------------------------------------------------------------
    // let
    // ------------------------------------------------------------------

    @Test
    fun `let scope function maps to ktox-let with implicit it`() {
        val cpp = transpileSource(
            """
            fun test(s: String): Int {
                return s.let { it.length }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t test(std::string s) {
                return ktox::let(s, [&](auto& it) {
            """.trimIndent(),
        )
        assertContains(cpp, "return it.size();")
    }

    @Test
    fun `let with explicit parameter uses that parameter name`() {
        val cpp = transpileSource(
            """
            fun test(n: Int): Int {
                return n.let { x -> x * 2 }
            }
            """.trimIndent(),
        )
        assertContains(cpp, "ktox::let(n, [&](auto x) {")
        assertContains(cpp, "return x * 2;")
    }

    // ------------------------------------------------------------------
    // also
    // ------------------------------------------------------------------

    @Test
    fun `also scope function maps to ktox-also`() {
        val cpp = transpileSource(
            """
            fun test(n: Int): Int {
                return n.also { println(it) }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t test(int32_t n) {
                return ktox::also(n, [&](auto& it) {
            """.trimIndent(),
        )
        assertContains(cpp, "println(it);")
    }

    // ------------------------------------------------------------------
    // apply
    // ------------------------------------------------------------------

    @Test
    fun `apply scope function maps to ktox-apply`() {
        val cpp = transpileSource(
            """
            class Counter {
                var count: Int = 0
            }
            fun test(): Counter {
                val c = Counter()
                c.apply { this.count = 5 }
                return c
            }
            """.trimIndent(),
        )
        assertContains(cpp, "ktox::apply(c, [&](auto& self) {")
    }

    // ------------------------------------------------------------------
    // run
    // ------------------------------------------------------------------

    @Test
    fun `run scope function maps to ktox-run with IIFE`() {
        val cpp = transpileSource(
            """
            fun test(): Int {
                return run { 42 }
            }
            """.trimIndent(),
        )
        assertContains(cpp, "ktox::run([&]() {")
        assertContains(cpp, "return 42;")
    }

    // ------------------------------------------------------------------
    // takeIf
    // ------------------------------------------------------------------

    @Test
    fun `takeIf maps to ktox-takeIf`() {
        val cpp = transpileSource(
            """
            fun test(n: Int) {
                val result = n.takeIf { it > 0 }
            }
            """.trimIndent(),
        )
        assertContains(cpp, "ktox::takeIf(n, [&](auto& it) {")
        assertContains(cpp, "return it > 0;")
    }

    // ------------------------------------------------------------------
    // repeat
    // ------------------------------------------------------------------

    @Test
    fun `repeat function maps to ktox-repeat with index lambda`() {
        val cpp = transpileSource(
            """
            fun test(n: Int) {
                repeat(n) {
                    println("hello")
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto test(int32_t n) {
                ktox::repeat(n, [&](int32_t __i) {
            """.trimIndent(),
        )
        assertContains(cpp, "println(\"hello\");")
    }

    @Test
    fun `repeat with count literal`() {
        val cpp = transpileSource(
            """
            fun test() {
                repeat(3) {
                    println("tick")
                }
            }
            """.trimIndent(),
        )
        assertContains(cpp, "ktox::repeat(3, [&](int32_t __i) {")
        assertContains(cpp, "println(\"tick\");")
    }

    // ------------------------------------------------------------------
    // lambda body correctness: implicit `it` vs explicit param
    // ------------------------------------------------------------------

    @Test
    fun `lambda with explicit param uses that name`() {
        val cpp = transpileSource(
            """
            fun test(items: List<Int>) {
                items.forEach { item -> println(item) }
            }
            """.trimIndent(),
        )
        assertContains(cpp, "[&](auto item) {")
        assertContains(cpp, "println(item);")
    }

    @Test
    fun `lambda body is not written twice to outer scope`() {
        val cpp = transpileSource(
            """
            fun test(items: List<Int>) {
                items.forEach { println(it) }
            }
            """.trimIndent(),
        )
        // Body should appear ONCE (inside lambda), not standalone before the call
        val forEachIdx = cpp.indexOf("ktox::forEach")
        val printIdx = cpp.indexOf("println(it)")
        assert(printIdx > forEachIdx) {
            "println(it) should appear inside the forEach lambda, not before it"
        }
        // Appears exactly once
        assert(cpp.indexOf("println(it)") == cpp.lastIndexOf("println(it)")) {
            "println(it) must appear exactly once (not duplicated)"
        }
    }
}
