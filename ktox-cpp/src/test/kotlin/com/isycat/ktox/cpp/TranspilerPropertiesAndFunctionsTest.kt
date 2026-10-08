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
        return transpiler.transpile(file, allSourceFiles = listOf(file))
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
        assertContains(
            cpp,
            """
            class Box : public ktox::KtObject {
            public:
                int32_t width;
                int32_t height;

                Box(int32_t width, int32_t height) : width(width), height(height) {}

                int32_t getArea() const {
                    return ktox::mul32(width, height);
                }

                std::string toString() override { return "Box"; }

            };
            """.trimIndent(),
        )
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
        assertContains(
            cpp,
            """
            class Counter : public ktox::KtObject {
            public:

                std::string getLabel() const {
                    return "Counter";
                }

                std::string toString() override { return "Counter"; }

            };
            """.trimIndent(),
        )
        assertFalse(cpp.contains("std::string label;"), "computed property must not emit a backing field")
    }

    @Test
    fun `top-level computed property emits getter function`() {
        val cpp = transpileSource(
            """
            val greeting: String get() = "Hello"
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string getGreeting() {
                return "Hello";
            }
            """.trimIndent(),
        )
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
        assertContains(
            cpp,
            """
            std::string getName(std::optional<std::string> x) {
                return x.value_or("default");
            }
            """.trimIndent(),
        )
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
        assertContains(
            cpp,
            """
            int32_t test(std::optional<int32_t> x) {
                const auto y = x.value_or(0);
                return y;
            }
            """.trimIndent(),
        )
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
        assertContains(
            cpp,
            """
            std::string test(std::optional<std::string> s) {
                const std::string upper = ktox::safe_call(s, [&](auto&& __it) { return ktox::to_upper(__it); }).value_or("none");
                return upper;
            }
            """.trimIndent(),
        )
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
        assertContains(
            cpp,
            """
            class Vec : public ktox::KtObject {
            public:
                int32_t x;
                int32_t y;

                Vec(int32_t x, int32_t y) : x(x), y(y) {}

                int32_t dot(std::shared_ptr<Vec> other) {
                    return ktox::add32(ktox::mul32(x, other->x), ktox::mul32(y, other->y));
                }

                std::string toString() override { return "Vec"; }

            };
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t test(std::shared_ptr<Vec> a, std::shared_ptr<Vec> b) {
                return a->dot(b);
            }
            """.trimIndent(),
        )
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
        assertContains(
            cpp,
            """
            std::string test(std::string s) {
                return concat(s, "world");
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Item 4: `by lazy` support
    // -------------------------------------------------------------------------

    @Test
    fun `by lazy member property emits mutable optional and cached getter`() {
        val cpp = transpileSource(
            """
            fun computeIt(): Int = 42

            class Foo {
                val expensive: Int by lazy { computeIt() }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Foo : public ktox::KtObject {
            public:
                mutable std::optional<int32_t> __expensive_lazy;

                int32_t getExpensive() {
                    if (!__expensive_lazy.has_value()) {
                        __expensive_lazy.emplace(computeIt());
                    }
                    return *__expensive_lazy;
                }

                std::string toString() override { return "Foo"; }

            };
            """.trimIndent(),
        )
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
        assertContains(
            cpp,
            """
            class Wrapper : public ktox::KtObject {
            public:
                int32_t __x_field = 0;

                int32_t getX() const {
                    return ktox::mul32(__x_field, 2);
                }

                void setX(int32_t value) {
                    __x_field = ktox::div32(value, 2);
                }

                std::string toString() override { return "Wrapper"; }

            };
            """.trimIndent(),
        )
    }
}
