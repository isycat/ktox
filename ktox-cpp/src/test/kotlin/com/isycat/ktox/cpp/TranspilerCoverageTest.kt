package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for newly covered C++ transpiler features:
 *  1. `for (i in a downTo b)` → C-style decrementing for loop
 *  2. `for (i in a..b step n)` → C-style for loop with step
 *  3. Extension function receiver added as first parameter
 *  4. Default parameter values emitted
 *  5. `vararg` parameters → std::initializer_list
 *  6. `inline fun` → `inline` keyword
 *  7. `operator fun` → free C++ operator overloads
 */
class TranspilerCoverageTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-coverage-test").toFile()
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
    // Item 1: for (i in a downTo b)
    // -------------------------------------------------------------------------

    @Test
    fun `for downTo range emits decrementing C-style for loop`() {
        val cpp = transpileSource(
            """
            fun countDown() {
                for (i in 5 downTo 1) {
                    println(i)
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto countDown() {
                for (auto i = 5; i >= 1; i -= 1) {
                    println(i);
                }
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("ktox::range"), "downTo must not use ktox::range")
    }

    @Test
    fun `for range with step emits C-style for loop with step`() {
        val cpp = transpileSource(
            """
            fun evens() {
                for (i in 0..10 step 2) {
                    println(i)
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto evens() {
                for (auto i = 0; i <= 10; i += 2) {
                    println(i);
                }
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("ktox::range"), "stepped range must not use ktox::range")
    }

    @Test
    fun `for downTo with step emits C-style decrementing loop with step`() {
        val cpp = transpileSource(
            """
            fun odds() {
                for (i in 9 downTo 1 step 2) {
                    println(i)
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto odds() {
                for (auto i = 9; i >= 1; i -= 2) {
                    println(i);
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `for range without step emits simple C-style for loop`() {
        val cpp = transpileSource(
            """
            fun sum() {
                for (i in 1..10) {
                    println(i)
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto sum() {
                for (auto i = 1; i <= 10; i += 1) {
                    println(i);
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `for until range emits exclusive upper bound`() {
        val cpp = transpileSource(
            """
            fun loop() {
                for (i in 0 until 5) {
                    println(i)
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto loop() {
                for (auto i = 0; i < 5; i += 1) {
                    println(i);
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `until as expression emits ktox range_until`() {
        val cpp = transpileSource(
            """
            fun test(n: Int) {
                val r = 0 until n
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto test(int32_t n) {
                const auto r = ktox::range_until(0, n);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `downTo as expression emits ktox range_down_to`() {
        val cpp = transpileSource(
            """
            fun test(n: Int) {
                val r = n downTo 1
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto test(int32_t n) {
                const auto r = ktox::range_down_to(n, 1);
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Item 2: Extension function receiver as first parameter
    // -------------------------------------------------------------------------

    @Test
    fun `extension function adds receiver as first parameter`() {
        val cpp = transpileSource(
            """
            fun String.shout(): String = this + "!"
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string shout(std::string self) {
                return self + "!";
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("shout()"), "extension function must have receiver parameter")
    }

    @Test
    fun `extension function with extra params has receiver first`() {
        val cpp = transpileSource(
            """
            fun String.repeat(n: Int): String = this
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string repeat(std::string self, int32_t n) {
                return self;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `call to same-file extension function uses free call syntax`() {
        val cpp = transpileSource(
            """
            fun String.shout(): String = this + "!"
            fun test(s: String): String = s.shout()
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string test(std::string s) {
                return shout(s);
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("s.shout("), "extension function call must not use dot syntax")
    }

    @Test
    fun `call to extension function with args uses free call with receiver first`() {
        val cpp = transpileSource(
            """
            fun String.prefix(p: String): String = p + this
            fun test(s: String): String = s.prefix("hello")
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string test(std::string s) {
                return prefix(s, "hello");
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("s.prefix("), "extension call must not use dot syntax")
    }

    // -------------------------------------------------------------------------
    // Item 3: Default parameter values
    // -------------------------------------------------------------------------

    @Test
    fun `default parameter value is emitted in function signature`() {
        val cpp = transpileSource(
            """
            fun greet(name: String = "World"): String {
                return "Hello, ${'$'}name!"
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string greet(std::string name = "World") {
                return "Hello, " + ktox::toString(name) + "!";
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `default integer parameter value is emitted`() {
        val cpp = transpileSource(
            """
            fun add(a: Int, b: Int = 0): Int = a + b
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t add(int32_t a, int32_t b = 0) {
                return a + b;
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Item 4: vararg parameters → std::initializer_list
    // -------------------------------------------------------------------------

    @Test
    fun `vararg parameter emits as std initializer_list`() {
        val cpp = transpileSource(
            """
            fun sum(vararg items: Int): Int {
                return 0
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t sum(std::initializer_list<int32_t> items) {
                return 0;
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Item 5: inline fun → inline keyword
    // -------------------------------------------------------------------------

    @Test
    fun `inline fun emits inline keyword`() {
        val cpp = transpileSource(
            """
            inline fun twice(x: Int): Int = x * 2
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            inline int32_t twice(int32_t x) {
                return x * 2;
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Item 6: operator fun → C++ operator overloads
    // -------------------------------------------------------------------------

    @Test
    fun `operator plus emits free operator+ function`() {
        val cpp = transpileSource(
            """
            class Vec(val x: Int, val y: Int) {
                operator fun plus(other: Vec): Vec = Vec(x + other.x, y + other.y)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Vec {
            public:
                int32_t x;
                int32_t y;

                Vec(int32_t x, int32_t y) : x(x), y(y) {}

                Vec plus(Vec other) {
                    return Vec(x + other.x, y + other.y);
                }

            };
            inline Vec operator+(Vec a, Vec b) { return a.plus(b); }
            """.trimIndent(),
        )
    }

    @Test
    fun `operator minus emits free operator- function`() {
        val cpp = transpileSource(
            """
            class Vec(val x: Int, val y: Int) {
                operator fun minus(other: Vec): Vec = Vec(x - other.x, y - other.y)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Vec {
            public:
                int32_t x;
                int32_t y;

                Vec(int32_t x, int32_t y) : x(x), y(y) {}

                Vec minus(Vec other) {
                    return Vec(x - other.x, y - other.y);
                }

            };
            inline Vec operator-(Vec a, Vec b) { return a.minus(b); }
            """.trimIndent(),
        )
    }

    @Test
    fun `operator unaryMinus emits free unary operator- function`() {
        val cpp = transpileSource(
            """
            class Vec(val x: Int, val y: Int) {
                operator fun unaryMinus(): Vec = Vec(-x, -y)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Vec {
            public:
                int32_t x;
                int32_t y;

                Vec(int32_t x, int32_t y) : x(x), y(y) {}

                Vec unaryMinus() {
                    return Vec(-x, -y);
                }

            };
            inline Vec operator-(Vec a) { return a.unaryMinus(); }
            """.trimIndent(),
        )
    }

    @Test
    fun `operator equals emits free operator== and operator!= functions`() {
        val cpp = transpileSource(
            """
            class Point(val x: Int, val y: Int) {
                override operator fun equals(other: Any?): Boolean = other is Point && x == (other as Point).x
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Point {
            public:
                int32_t x;
                int32_t y;

                Point(int32_t x, int32_t y) : x(x), y(y) {}

                virtual bool equals(std::optional<ktox::Any> other) {
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            inline bool operator==(Point a, Point b) { return a.equals(b); }
            inline bool operator!=(Point a, Point b) { return !a.equals(b); }
            """.trimIndent(),
        )
    }

    @Test
    fun `operator compareTo emits all comparison operators`() {
        val cpp = transpileSource(
            """
            class Score(val value: Int) {
                operator fun compareTo(other: Score): Int = value - other.value
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Score {
            public:
                int32_t value;

                Score(int32_t value) : value(value) {}

                int32_t compareTo(Score other) {
                    return value - other.value;
                }

            };
            inline bool operator<(Score a, Score b) { return a.compareTo(b) < 0; }
            inline bool operator<=(Score a, Score b) { return a.compareTo(b) <= 0; }
            inline bool operator>(Score a, Score b) { return a.compareTo(b) > 0; }
            inline bool operator>=(Score a, Score b) { return a.compareTo(b) >= 0; }
            """.trimIndent(),
        )
    }

    @Test
    fun `operator times emits free operator asterisk function`() {
        val cpp = transpileSource(
            """
            class Vec(val x: Int, val y: Int) {
                operator fun times(scalar: Int): Vec = Vec(x * scalar, y * scalar)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Vec {
            public:
                int32_t x;
                int32_t y;

                Vec(int32_t x, int32_t y) : x(x), y(y) {}

                Vec times(int32_t scalar) {
                    return Vec(x * scalar, y * scalar);
                }

            };
            inline Vec operator*(Vec a, int32_t b) { return a.times(b); }
            """.trimIndent(),
        )
    }
}
