package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for C++ features that significantly improve language coverage:
 *  1. `object` singleton declarations → single-instance global struct
 *  2. `companion object` members → hoisted to class scope (static-like)
 *  3. `when` expression as statement and as expression
 *  4. `enum class` → C++ enum class
 *  5. `@ReplaceReferencesWithLiteral` → declaration suppressed, references inlined
 *  6. Null-safety: `?.` safe call and `?:` elvis operator
 *  7. Generic class → C++ template
 *  8. Explicit return type on function
 */
class TranspilerLanguageCoverageTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-lang-coverage-test").toFile()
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
    // 1. object singleton
    // -------------------------------------------------------------------------

    @Test
    fun `object singleton emits global struct with singleton instance method`() {
        val cpp = transpileSource(
            """
            object Registry {
                var count: Int = 0
                fun add() { count++ }
            }
            """.trimIndent(),
        )
        // Object members are emitted as static inline fields and static methods, and an object no toString overrides
        // prints its JVM name, as a class does
        assertContains(
            cpp,
            """
            struct Registry {
                static Registry& instance()
                {
                    static Registry inst;
                    return inst;
                }

                static inline int32_t count = 0;

                auto add() {
                    ktox::postInc32(count);
                }

                std::string toString() { return "Registry"; }
            };
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 2. companion object
    // -------------------------------------------------------------------------

    @Test
    fun `companion object members are emitted as static class members`() {
        val cpp = transpileSource(
            """
            class Config(val host: String) {
                companion object {
                    val DEFAULT_PORT = 8080
                    fun create(): Config = Config("localhost")
                }
            }
            """.trimIndent(),
        )
        // Companion object members are emitted inside the class as static members
        assertContains(
            cpp,
            """
            class Config : public ktox::KtObject {
            public:
                std::string host;

                Config(std::string host) : host(host) {}

                static constexpr auto DEFAULT_PORT = 8080;

                static std::shared_ptr<Config> create() {
                    return std::make_shared<Config>("localhost");
                }

                std::string toString() override { return "Config"; }

            };
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 3. when expression and statement
    // -------------------------------------------------------------------------

    @Test
    fun `when statement with Int subject emits if-else chain`() {
        val cpp = transpileSource(
            """
            fun describe(n: Int): String {
                when (n) {
                    1 -> return "one"
                    2 -> return "two"
                    else -> return "other"
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string describe(int32_t n) {
                if (n == 1) {
                    return "one";
                }
                else if (n == 2) {
                    return "two";
                }
                else {
                    return "other";
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `when expression without subject emits if-else chain`() {
        val cpp = transpileSource(
            """
            fun grade(score: Int): String {
                val letter = when {
                    score >= 90 -> "A"
                    score >= 80 -> "B"
                    else -> "C"
                }
                return letter
            }
            """.trimIndent(),
        )
        // Without a subject, when becomes an if-else chain inside a lambda (IIFE)
        assertContains(
            cpp,
            """
            std::string grade(int32_t score) {
            """.trimIndent(),
        )
        assertContains(cpp, "score >= 90")
        assertContains(cpp, "score >= 80")
        assertContains(cpp, """"A"""")
        assertContains(cpp, """"B"""")
        assertContains(cpp, """"C"""")
    }

    // -------------------------------------------------------------------------
    // 4. enum class
    // -------------------------------------------------------------------------

    @Test
    fun `enum class emits C++ enum class`() {
        val cpp = transpileSource(
            """
            enum class Direction {
                NORTH, SOUTH, EAST, WEST
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            enum class Direction {
                NORTH,
                SOUTH,
                EAST,
                WEST
            };
            """.trimIndent(),
        )
    }

    @Test
    fun `enum class with when subject emits if-else chain comparing enum values`() {
        val cpp = transpileSource(
            """
            enum class Color { RED, GREEN, BLUE }

            fun colorName(c: Color): String {
                return when (c) {
                    Color.RED -> "red"
                    Color.GREEN -> "green"
                    Color.BLUE -> "blue"
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string colorName(Color c) {
                if (c == Color::RED) {
                    return "red";
                }
                else if (c == Color::GREEN) {
                    return "green";
                }
                else if (c == Color::BLUE) {
                    return "blue";
                }
                else {
                    throw ktox::NoWhenBranchMatchedException(ktox::toString("NoWhenBranchMatched: ") + ktox::toString(c));
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `when with a bound subject variable renders the binding as a local`() {
        // #154: `when (val x = f())` — the subject is a KtProperty, not an expression;
        // it binds as an ordinary local (inside the IIFE on the expression path).
        val cpp = transpileSource(
            """
            fun label(x: Int): String =
                when (val doubled = x * 2) {
                    4 -> "four"
                    else -> "other"
                }
            """.trimIndent(),
        )
        assertContains(cpp, "const auto doubled = ktox::mul32(x, 2);")
        assertContains(cpp, "doubled == 4")
    }

    // -------------------------------------------------------------------------
    // 5. @ReplaceReferencesWithLiteral
    // -------------------------------------------------------------------------

    @Test
    fun `ReplaceReferencesWithLiteral suppresses declaration and inlines references`() {
        val cpp = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral

            @ReplaceReferencesWithLiteral("GAME_MODE_ALL_PICK")
            val GameModeAllPick: Int = 0

            fun getMode(): Int = GameModeAllPick
            """.trimIndent(),
        )
        // Declaration must NOT be emitted
        assertFalse(cpp.contains("GameModeAllPick ="))
        // References to it must be replaced by the literal
        assertContains(
            cpp,
            """
            int32_t getMode() {
                return GAME_MODE_ALL_PICK;
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 6. Null safety
    // -------------------------------------------------------------------------

    @Test
    fun `nullable Int var initialized to null emits std optional`() {
        val cpp = transpileSource(
            """
            fun maybeValue(): Int? {
                var v: Int? = null
                return v
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::optional<int32_t> maybeValue() {
                std::optional<int32_t> v = std::nullopt;
                return v;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `elvis operator on nullable returns fallback`() {
        val cpp = transpileSource(
            """
            fun fallback(v: Int?): Int = v ?: -1
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t fallback(std::optional<int32_t> v) {
                return v.value_or(-1);
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 7. Generic class
    // -------------------------------------------------------------------------

    @Test
    fun `generic class emits C++ template`() {
        val cpp = transpileSource(
            """
            class Box<T>(val value: T) {
                fun get(): T = value
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            template <typename T>
            class Box : public ktox::KtObject {
            public:
                T value;

                Box(T value) : value(value) {}

                T get() {
                    return value;
                }

                std::string toString() override { return "Box"; }

            };
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 8. Explicit return type
    // -------------------------------------------------------------------------

    @Test
    fun `explicit return type on function is emitted correctly`() {
        val cpp = transpileSource(
            """
            fun identity(x: Int): Int = x
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t identity(int32_t x) {
                return x;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `function returning nullable type emits std optional return type`() {
        val cpp = transpileSource(
            """
            fun findFirst(items: List<Int>, target: Int): Int? {
                for (item in items) {
                    if (item == target) return item
                }
                return null
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::optional<int32_t> findFirst(ktox::List<int32_t> items, int32_t target) {
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
                return std::nullopt;
            """.trimIndent(),
        )
    }
}
