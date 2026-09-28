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
 *  5. `vararg` parameters → ktox::List (a braced list initializes it; a `*spread` builds it)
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
                    ktox::println(i);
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
                    ktox::println(i);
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
                    ktox::println(i);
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
                    ktox::println(i);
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
                    ktox::println(i);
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
                return ktox::add32(a, b);
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Item 4: vararg parameters → ktox::List
    // -------------------------------------------------------------------------

    @Test
    fun `vararg parameter emits as a ktox List`() {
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
            int32_t sum(ktox::List<int32_t> items) {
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
                return ktox::mul32(x, 2);
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Item 6: operator fun → C++ operator overloads
    // -------------------------------------------------------------------------

    @Test
    fun `operator plus emits free operator+ forwarding through the reference`() {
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
            class Vec : public ktox::KtObject {
            public:
                int32_t x;
                int32_t y;

                Vec(int32_t x, int32_t y) : x(x), y(y) {}

                std::shared_ptr<Vec> plus(std::shared_ptr<Vec> other) {
                    return std::make_shared<Vec>(ktox::add32(x, other->x), ktox::add32(y, other->y));
                }

                std::string toString() override { return "Vec"; }

            };
            inline std::shared_ptr<Vec> operator+(const std::shared_ptr<Vec>& a, std::shared_ptr<Vec> b) { return a->plus(b); }
            """.trimIndent(),
        )
    }

    @Test
    fun `operator minus emits free operator- forwarding through the reference`() {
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
            class Vec : public ktox::KtObject {
            public:
                int32_t x;
                int32_t y;

                Vec(int32_t x, int32_t y) : x(x), y(y) {}

                std::shared_ptr<Vec> minus(std::shared_ptr<Vec> other) {
                    return std::make_shared<Vec>(ktox::sub32(x, other->x), ktox::sub32(y, other->y));
                }

                std::string toString() override { return "Vec"; }

            };
            inline std::shared_ptr<Vec> operator-(const std::shared_ptr<Vec>& a, std::shared_ptr<Vec> b) { return a->minus(b); }
            """.trimIndent(),
        )
    }

    @Test
    fun `operator unaryMinus emits free unary operator- forwarding through the reference`() {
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
            class Vec : public ktox::KtObject {
            public:
                int32_t x;
                int32_t y;

                Vec(int32_t x, int32_t y) : x(x), y(y) {}

                std::shared_ptr<Vec> unaryMinus() {
                    return std::make_shared<Vec>(ktox::neg32(x), ktox::neg32(y));
                }

                std::string toString() override { return "Vec"; }

            };
            inline std::shared_ptr<Vec> operator-(const std::shared_ptr<Vec>& a) { return a->unaryMinus(); }
            """.trimIndent(),
        )
    }

    @Test
    fun `equality on references routes through ktox eq - no free operator== is emitted`() {
        // A free ==/!= on shared_ptr operands would silently shadow reference identity, so the
        // reference model emits NONE: Kotlin's == lowers to ktox::eq, which falls back to identity,
        // Any.equals, for a class that does not override equals. `fun equals(other: Word)` is an
        // overload `==` never calls, and core names it with its parameter type (a member overload's
        // suffix), so ktox::eq cannot reach it as `equals`.
        val cpp = transpileSource(
            """
            class Word(val s: String) {
                fun equals(other: Word): Boolean = other.s == s
            }
            fun same(a: Word, b: Word): Boolean = a == b
            fun ident(a: Word, b: Word): Boolean = a === b
            """.trimIndent(),
        )
        assertContains(cpp, "bool equals_Word(std::shared_ptr<Word> other)")
        assertContains(cpp, "return ktox::eq(a, b);")
        assertContains(cpp, "return a == b;")
        assertFalse(cpp.contains("operator=="), "no free operator== may shadow reference identity")
    }

    @Test
    fun `comparisons on references route through the ktox lt family`() {
        // Raw shared_ptr </<= would silently compare ADDRESSES — comparisons on references
        // dereference through compareTo via the ktox helpers instead of free operators.
        val cpp = transpileSource(
            """
            class Score(val value: Int) {
                operator fun compareTo(other: Score): Int = value - other.value
            }
            fun cmp(a: Score, b: Score): Boolean = a < b
            fun cmpGe(a: Score, b: Score): Boolean = a >= b
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Score : public ktox::KtObject {
            public:
                int32_t value;

                Score(int32_t value) : value(value) {}

                int32_t compareTo(std::shared_ptr<Score> other) {
                    return ktox::sub32(value, other->value);
                }

                std::string toString() override { return "Score"; }

            };
            """.trimIndent(),
        )
        assertContains(cpp, "return ktox::lt(a, b);")
        assertContains(cpp, "return ktox::ge(a, b);")
        assertFalse(cpp.contains("operator<"), "no free operator< may shadow pointer ordering")
    }

    @Test
    fun `operator times emits free operator asterisk forwarding through the reference`() {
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
            class Vec : public ktox::KtObject {
            public:
                int32_t x;
                int32_t y;

                Vec(int32_t x, int32_t y) : x(x), y(y) {}

                std::shared_ptr<Vec> times(int32_t scalar) {
                    return std::make_shared<Vec>(ktox::mul32(x, scalar), ktox::mul32(y, scalar));
                }

                std::string toString() override { return "Vec"; }

            };
            inline std::shared_ptr<Vec> operator*(const std::shared_ptr<Vec>& a, int32_t b) { return a->times(b); }
            """.trimIndent(),
        )
    }
}
