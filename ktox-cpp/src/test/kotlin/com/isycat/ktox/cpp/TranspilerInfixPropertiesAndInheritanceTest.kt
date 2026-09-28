package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

/**
 * Tests for C++ transpilation of:
 *   - Infix function calls (top-level and member)
 *   - Property getters (computed `val area get() = …` → `getArea()` at call sites)
 *   - Property setters (`var label set(v) { … }` → `setLabel(v)` at assignment sites)
 *   - Companion object static methods and properties
 *   - Class inheritance with superclass constructor forwarding
 *   - `when` with block-body branches in expression context
 *   - Implicit returns from `run { }` blocks with multiple statements
 */
class TranspilerInfixPropertiesAndInheritanceTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-new-feat-test").toFile()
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
    // Infix functions
    // -------------------------------------------------------------------------

    @Test
    fun `top-level infix function call transpiles to free function call`() {
        val cpp = transpileSource(
            """
            infix fun String.surroundWith(delim: String): String = delim + this + delim
            fun test(): String {
                val s = "hello" surroundWith "**"
                return s
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string surroundWith(std::string self, std::string delim) {
                return delim + self + delim;
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string test() {
                const auto s = surroundWith("hello", "**");
                return s;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `infix member function call transpiles to member call`() {
        val cpp = transpileSource(
            """
            class Vec(val x: Int, val y: Int) {
                infix fun dot(other: Vec): Int = x * other.x + y * other.y
            }
            fun test(): Int {
                var a = Vec(3, 4)
                var b = Vec(1, 2)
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
            int32_t test() {
                auto a = std::make_shared<Vec>(3, 4);
                auto b = std::make_shared<Vec>(1, 2);
                return a->dot(b);
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Property getters
    // -------------------------------------------------------------------------

    @Test
    fun `computed val property with getter emits getX() method and routes call site`() {
        val cpp = transpileSource(
            """
            class Rect(val width: Int, val height: Int) {
                val area: Int get() = width * height
            }
            fun test(): Int {
                val r = Rect(4, 5)
                return r.area
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Rect : public ktox::KtObject {
            public:
                int32_t width;
                int32_t height;

                Rect(int32_t width, int32_t height) : width(width), height(height) {}

                int32_t getArea() const {
                    return ktox::mul32(width, height);
                }

                std::string toString() override { return "Rect"; }

            };
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t test() {
                const auto r = std::make_shared<Rect>(4, 5);
                return r->getArea();
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Property setters
    // -------------------------------------------------------------------------

    @Test
    fun `var property with explicit setter emits setX() method and routes assignment`() {
        val cpp = transpileSource(
            """
            class Box {
                var label: String = ""
                    set(value) { field = value.trim() }
            }
            fun test(): String {
                var b = Box()
                b.label = "  hi  "
                return b.label
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Box : public ktox::KtObject {
            public:
                std::string label = "";

                void setLabel(std::string value) {
                    label = ktox::trim(value);
                }

                std::string toString() override { return "Box"; }

            };
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string test() {
                auto b = std::make_shared<Box>();
                b->setLabel("  hi  ");
                return b->label;
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Companion objects
    // -------------------------------------------------------------------------

    @Test
    fun `companion object static method is called with scope resolution operator`() {
        val cpp = transpileSource(
            """
            class Config(val host: String, val port: Int) {
                companion object {
                    val DEFAULT_PORT = 8080
                    fun createDefault(): Config = Config("localhost", 8080)
                }
            }
            fun test(): String {
                val cfg = Config.createDefault()
                return cfg.host
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Config : public ktox::KtObject {
            public:
                std::string host;
                int32_t port;

                Config(std::string host, int32_t port) : host(host), port(port) {}

                static constexpr auto DEFAULT_PORT = 8080;

                static std::shared_ptr<Config> createDefault() {
                    return std::make_shared<Config>("localhost", 8080);
                }

                std::string toString() override { return "Config"; }

            };
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string test() {
                const auto cfg = Config::createDefault();
                return cfg->host;
            }
            """.trimIndent(),
        )
        // The same static constexpr member is also verified in the full class block above;
        // this additional check confirms the member appears (redundant but explicit).
        assertContains(
            cpp,
            """
                static constexpr auto DEFAULT_PORT = 8080;
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Inheritance
    // -------------------------------------------------------------------------

    @Test
    fun `subclass constructor forwards to superclass via init list`() {
        val cpp = transpileSource(
            """
            open class Animal(val name: String) {
                open fun sound(): String = "..."
            }
            class Dog(name: String) : Animal(name) {
                override fun sound(): String = "Woof!"
            }
            fun test(): String {
                var d = Dog("Rex")
                return d.sound()
            }
            """.trimIndent(),
        )
        // Animal constructor
        assertContains(
            cpp,
            """
            class Animal : public ktox::KtObject {
            public:
                std::string name;

                Animal(std::string name) : name(name) {}
            """.trimIndent(),
        )
        // Dog inherits and forwards name to Animal; no duplicate name field
        assertContains(
            cpp,
            """
            class Dog : public Animal {
            public:

                Dog(std::string name) : Animal(name) {}
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string test() {
                auto d = std::make_shared<Dog>("Rex");
                return d->sound();
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // when with block bodies
    // -------------------------------------------------------------------------

    @Test
    fun `when expression with block bodies emits IIFE with implicit returns`() {
        val cpp = transpileSource(
            """
            fun test(n: Int): String {
                return when (n) {
                    1 -> {
                        val msg = "one"
                        msg
                    }
                    else -> {
                        val msg = "other"
                        msg
                    }
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string test(int32_t n) {
                return [&]() -> std::string {
                    if (n == 1) {
                        const std::string msg = "one";
                        return msg;
                    }
                    else {
                        const std::string msg = "other";
                        return msg;
                    }
                }();
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Implicit returns in run blocks
    // -------------------------------------------------------------------------

    @Test
    fun `run block with multiple statements emits last as implicit return`() {
        val cpp = transpileSource(
            """
            fun test(): Int {
                val result = run {
                    val a = 10
                    val b = 20
                    a + b
                }
                return result
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t test() {
                const auto result = ktox::run([&]() {
                const auto a = 10;
                const auto b = 20;
                return ktox::add32(a, b);
            });
                return result;
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Extension properties (pocket2 KTOX-ISSUES #247)
    // -------------------------------------------------------------------------

    @Test
    fun `extension property on a source class emits a free getter both sides call`() {
        // #247: the getter emitted as a receiverless `int32_t getDoubled()` whose body read `this`,
        // and every use site emitted `s.doubled` — a member the class does not declare. C++ at least
        // refuses to compile that, unlike the lua and JS twins which shipped it silently; the fix is
        // the same free face the extension FUNCTION below already had.
        val cpp = transpileSource(
            """
            class Slot(val hp: Int)

            val Slot.doubled: Int get() = hp * 2

            fun Slot.describe(prefix: String): String = prefix

            fun report(s: Slot): Int = s.doubled + s.describe("p").length
            """.trimIndent(),
        )
        assertContains(cpp, "int32_t Slot_doubled(std::shared_ptr<Slot> self) {")
        assertContains(cpp, "Slot_doubled(s)")
        // The extension FUNCTION control: its declaration and its call share the free name. This used to pin the
        // declaration as `describe` beside a `Slot_describe(s, "p")` call, which named an undeclared function.
        assertContains(cpp, "std::string Slot_describe(std::shared_ptr<Slot> self, std::string prefix)")
        assertContains(cpp, "Slot_describe(s, \"p\")")
    }
}
