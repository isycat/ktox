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
 *  1. Properties without backing fields (computed getters)
 *  2. Elvis ?: operator
 *  3. Infix function support
 *  4. `by lazy` delegates
 *  5. Backing fields (`field` keyword in getter/setter)
 */
class TranspilerPropertiesAndFunctionsTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-props-test").toFile()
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
    // Item 1: Properties without backing fields
    // -------------------------------------------------------------------------

    @Test
    fun `computed property with explicit getter emits getter method`() {
        val cpp = transpileSource(
            """
            class Box(val width: Int, val height: Int) {
                val area: Int get() = width * height
            }
            """.trimIndent(),
        )
        // Area is a computed property — should emit a getter method
        assertContains(cpp, "getArea()")
        assertContains(cpp, "return width * height;")
        // No backing field named `area` should be emitted
        assertFalse(cpp.contains("int32_t area;"), "computed property must not emit a backing field")
    }

    @Test
    fun `computed property with block getter emits getter method`() {
        val cpp = transpileSource(
            """
            class Counter {
                val label: String
                    get() {
                        return "Counter"
                    }
            }
            """.trimIndent(),
        )
        assertContains(cpp, "getLabel() const")
        assertContains(cpp, "return \"Counter\"")
        assertFalse(cpp.contains("std::string label;"), "computed property must not emit a backing field")
    }

    @Test
    fun `top-level computed property emits getter function`() {
        val cpp = transpileSource(
            """
            val greeting: String get() = "Hello"
            """.trimIndent(),
        )
        assertContains(cpp, "getGreeting()")
        assertContains(cpp, "return \"Hello\"")
    }

    // -------------------------------------------------------------------------
    // Item 2: Elvis operator in C++
    // -------------------------------------------------------------------------

    @Test
    fun `elvis operator on nullable type maps to value_or`() {
        val cpp = transpileSource(
            """
            fun getName(x: String?): String {
                return x ?: "default"
            }
            """.trimIndent(),
        )
        assertContains(cpp, "value_or(\"default\")")
    }

    @Test
    fun `elvis operator in local variable assignment`() {
        val cpp = transpileSource(
            """
            fun test(x: Int?): Int {
                val y = x ?: 0
                return y
            }
            """.trimIndent(),
        )
        assertContains(cpp, "value_or(0)")
    }

    @Test
    fun `safe call followed by elvis maps to safe_call then value_or`() {
        val cpp = transpileSource(
            """
            fun test(s: String?): String {
                val upper = s?.uppercase() ?: "none"
                return upper
            }
            """.trimIndent(),
        )
        // The safe_call result is optional; ?: on it becomes .value_or()
        assertContains(cpp, "value_or(\"none\")")
        assertFalse(cpp.contains("?:"), "Raw ?: must not appear in C++ output")
    }

    // -------------------------------------------------------------------------
    // Item 3: Infix function support
    // -------------------------------------------------------------------------

    @Test
    fun `infix member function dispatches as dot call in cpp`() {
        val cpp = transpileSource(
            """
            class Vec(val x: Int, val y: Int) {
                infix fun dot(other: Vec): Int = x * other.x + y * other.y
            }

            fun test(a: Vec, b: Vec): Int {
                return a dot b
            }
            """.trimIndent(),
        )
        assertContains(cpp, "a.dot(b)")
    }

    @Test
    fun `top-level infix function dispatches as free call in cpp`() {
        val cpp = transpileSource(
            """
            infix fun String.concat(other: String): String = this + other

            fun test(s: String): String {
                return s concat "world"
            }
            """.trimIndent(),
        )
        assertContains(cpp, "concat(s, \"world\")")
    }

    // -------------------------------------------------------------------------
    // Item 4: `by lazy` support
    // -------------------------------------------------------------------------

    @Test
    fun `by lazy member property emits mutable optional and cached getter`() {
        val cpp = transpileSource(
            """
            class Foo {
                val expensive: Int by lazy { computeIt() }
            }
            """.trimIndent(),
        )
        assertContains(cpp, "mutable std::optional<int32_t> __expensive_lazy;")
        assertContains(cpp, "getExpensive() const")
        assertContains(cpp, "__expensive_lazy.has_value()")
        assertContains(cpp, "__expensive_lazy = computeIt();")
        assertContains(cpp, "return *__expensive_lazy;")
    }

    // -------------------------------------------------------------------------
    // Item 5: Backing field (`field` keyword)
    // -------------------------------------------------------------------------

    @Test
    fun `property with getter using field emits backing field and getter`() {
        val cpp = transpileSource(
            """
            class Wrapper {
                var x: Int = 0
                    get() = field * 2
                    set(value) { field = value / 2 }
            }
            """.trimIndent(),
        )
        // Should emit a backing field named __x_field
        assertContains(cpp, "__x_field")
        // Getter should return the backing field times 2
        assertContains(cpp, "__x_field * 2")
        // Setter should divide value by 2 and store in backing field
        assertContains(cpp, "__x_field = value / 2")
    }
}
