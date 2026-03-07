package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for C++ scope function transpilation:
 *  1. `x.let { it.foo() }` → `ktox::let(x, [&](auto& it) { return ...; })`
 *  2. `x.also { println(it) }` → `ktox::also(x, [&](auto& it) { ...; })`
 *  3. `x.apply { doSomething() }` → `ktox::apply(x, [&](auto& self) { ...; })`
 *  4. `x.run { foo() }` → `ktox::run(x, [&](auto& self) { return ...; })`
 *  5. `x.takeIf { it > 0 }` → `ktox::takeIf(x, [&](auto& it) { return ...; })`
 *  6. `with(x) { foo() }` → `ktox::run(x, [&](auto& self) { return ...; })`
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

    // -------------------------------------------------------------------------
    // 1. let
    // -------------------------------------------------------------------------

    @Test
    fun `let with single expression body emits ktox let call with return`() {
        val cpp = transpileSource(
            """
            fun test(x: Int): Int {
                return x.let { it + 1 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t test(int32_t x) {
                return ktox::let(x, [&](auto& it) {
                    return it + 1;
                });
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `let with explicit parameter name uses that name`() {
        val cpp = transpileSource(
            """
            fun test(x: Int): Int {
                return x.let { value -> value * 2 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t test(int32_t x) {
                return ktox::let(x, [&](auto& value) {
                    return value * 2;
                });
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `let with multi-statement body emits all statements and returns last`() {
        val cpp = transpileSource(
            """
            fun test(x: Int): Int {
                val result = x.let {
                    val doubled = it * 2
                    doubled + 1
                }
                return result
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t test(int32_t x) {
                const auto result = ktox::let(x, [&](auto& it) {
                    const auto doubled = it * 2;
                    return doubled + 1;
                });
                return result;
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 2. also
    // -------------------------------------------------------------------------

    @Test
    fun `also with side-effect body emits ktox also call without return`() {
        val cpp = transpileSource(
            """
            fun test(x: Int): Int {
                return x.also { println(it) }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t test(int32_t x) {
                return ktox::also(x, [&](auto& it) {
                    println(it);
                });
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `also used as statement emits ktox also call`() {
        val cpp = transpileSource(
            """
            fun test(x: Int) {
                x.also { println(it) }
            }
            """.trimIndent(),
        )
        assertContains(cpp, "ktox::also(x, [&](auto& it) {")
        assertContains(cpp, "println(it);")
    }

    // -------------------------------------------------------------------------
    // 3. apply
    // -------------------------------------------------------------------------

    @Test
    fun `apply with body emits ktox apply call with self receiver`() {
        val cpp = transpileSource(
            """
            class Builder {
                var value: Int = 0
            }
            fun test(b: Builder): Builder {
                return b.apply { this.value = 42 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            Builder test(Builder b) {
                return ktox::apply(b, [&](auto& self) {
                    self.value = 42;
                });
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 4. run
    // -------------------------------------------------------------------------

    @Test
    fun `run with body emits ktox run call with return`() {
        val cpp = transpileSource(
            """
            fun test(x: Int): Int {
                return x.run { this + 10 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t test(int32_t x) {
                return ktox::run(x, [&](auto& self) {
                    return self + 10;
                });
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 5. takeIf
    // -------------------------------------------------------------------------

    @Test
    fun `takeIf with predicate emits ktox takeIf call`() {
        val cpp = transpileSource(
            """
            fun test(x: Int): Int? {
                return x.takeIf { it > 0 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::optional<int32_t> test(int32_t x) {
                return ktox::takeIf(x, [&](auto& it) {
                    return it > 0;
                });
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 6. Absence of original Kotlin syntax
    // -------------------------------------------------------------------------

    @Test
    fun `scope function calls do not emit raw kotlin dot syntax`() {
        val cpp = transpileSource(
            """
            fun test(x: Int): Int {
                val a = x.let { it + 1 }
                val b = x.also { println(it) }
                return a
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains(".let {"), "Raw .let { } must not appear in C++ output")
        assertFalse(cpp.contains(".also {"), "Raw .also { } must not appear in C++ output")
        assertContains(cpp, "ktox::let(")
        assertContains(cpp, "ktox::also(")
    }
}
