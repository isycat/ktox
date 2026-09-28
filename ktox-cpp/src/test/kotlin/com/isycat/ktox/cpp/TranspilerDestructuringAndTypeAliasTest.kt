package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for:
 *  1. Destructuring declarations → C++17 structured bindings
 *  2. `typealias` → C++ `using` declaration
 *  3. Function type mapping `(A, B) -> C` → `std::function<C(A, B)>`
 */
class TranspilerDestructuringAndTypeAliasTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-destruct-test").toFile()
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
    // 1. Destructuring declarations
    // -------------------------------------------------------------------------

    @Test
    fun `val destructuring pair uses C++17 structured bindings`() {
        val cpp = transpileSource(
            """
            fun test(p: Pair<Int, String>) {
                val (a, b) = p
                println(a)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto test(std::pair<int32_t, std::string> p) {
                const auto [a, b] = p;
                ktox::println(a);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `var destructuring triple uses mutable structured bindings`() {
        val cpp = transpileSource(
            """
            fun test(t: Triple<Int, Int, Int>) {
                var (x, y, z) = t
                x = x + 1
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto test(ktox::Triple<int32_t, int32_t, int32_t> t) {
                auto [x, y, z] = t;
                x = ktox::add32(x, 1);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `destructuring with underscore uses placeholder name`() {
        val cpp = transpileSource(
            """
            fun test(p: Pair<Int, String>) {
                val (first, _) = p
                println(first)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto test(std::pair<int32_t, std::string> p) {
                const auto [first, __ktox_u1] = p;
                ktox::println(first);
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("val (first"), "Raw Kotlin destructuring syntax must not appear in output")
    }

    // -------------------------------------------------------------------------
    // 2. typealias
    // -------------------------------------------------------------------------

    @Test
    fun `simple typealias emits using declaration`() {
        val cpp = transpileSource(
            """
            typealias StringList = List<String>
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            using StringList = ktox::List<std::string>;
            """.trimIndent(),
        )
    }

    @Test
    fun `typealias for map emits using with correct template args`() {
        val cpp = transpileSource(
            """
            typealias IndexMap = Map<String, Int>
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            using IndexMap = ktox::LinkedMap<std::string, int32_t>;
            """.trimIndent(),
        )
    }

    @Test
    fun `typealias for primitive type emits using`() {
        val cpp = transpileSource(
            """
            typealias Score = Int
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            using Score = int32_t;
            """.trimIndent(),
        )
    }

    @Test
    fun `typealias for nullable type emits using with optional`() {
        val cpp = transpileSource(
            """
            typealias OptionalInt = Int?
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            using OptionalInt = std::optional<int32_t>;
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 3. Function type mapping
    // -------------------------------------------------------------------------

    @Test
    fun `function type parameter maps to std function`() {
        val cpp = transpileSource(
            """
            fun applyOp(x: Int, op: (Int) -> Int): Int {
                return op(x)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t applyOp(int32_t x, std::function<int32_t(int32_t)> op) {
                return op(x);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `function type with multiple params maps to std function`() {
        val cpp = transpileSource(
            """
            fun combine(a: Int, b: Int, f: (Int, Int) -> String): String {
                return f(a, b)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string combine(int32_t a, int32_t b, std::function<std::string(int32_t, int32_t)> f) {
                return f(a, b);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `function type returning Unit maps to std function with void`() {
        val cpp = transpileSource(
            """
            fun withCallback(cb: (String) -> Unit) {
                cb("hello")
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto withCallback(std::function<void(std::string)> cb) {
                cb("hello");
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `typealias for function type emits using with std function`() {
        val cpp = transpileSource(
            """
            typealias IntTransformer = (Int) -> Int
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            using IntTransformer = std::function<int32_t(int32_t)>;
            """.trimIndent(),
        )
    }
}
