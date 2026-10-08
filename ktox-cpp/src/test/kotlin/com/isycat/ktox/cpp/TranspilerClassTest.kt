package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

/**
 * Tests for C++ class transpilation correctness:
 *  1. Regular class with constructor and member field
 *  2. `data class` → auto-generated `operator==`, `toString()`, `copy()`, `componentN()`
 *  3. `open class` → virtual destructor + virtual member functions
 *  4. `abstract class` → abstract methods emitted as `= 0`, virtual destructor
 *  5. `sealed class` → treated as abstract with virtual destructor
 *  6. `init {}` block → body included in constructor
 *  7. Interface → pure-virtual `class` with virtual destructor
 *  8. Single inheritance
 */
class TranspilerClassTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-class-test").toFile()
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
    // 1. Regular class
    // -------------------------------------------------------------------------

    @Test
    fun `class with primary constructor emits class with public fields and constructor`() {
        val cpp = transpileSource(
            """
            class Point(val x: Int, val y: Int)
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Point : public ktox::KtObject {
            public:
                int32_t x;
                int32_t y;

                Point(int32_t x, int32_t y) : x(x), y(y) {}

                std::string toString() override { return "Point"; }

            };
            """.trimIndent(),
        )
    }

    @Test
    fun `class with body member function emits public method`() {
        val cpp = transpileSource(
            """
            class Greeter(val name: String) {
                fun greet(): String {
                    return "Hello"
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Greeter : public ktox::KtObject {
            public:
                std::string name;

                Greeter(std::string name) : name(name) {}

                std::string greet() {
                    return "Hello";
                }

                std::string toString() override { return "Greeter"; }

            };
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 2. data class
    // -------------------------------------------------------------------------

    @Test
    fun `data class generates operator== comparing all fields`() {
        val cpp = transpileSource(
            """
            data class Pair(val first: Int, val second: Int)
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            bool operator==(const Pair& other) const { return ktox::eq(first, other.first) && ktox::eq(second, other.second); }
            """.trimIndent(),
        )
    }

    @Test
    fun `data class generates toString method`() {
        val cpp = transpileSource(
            """
            data class Point(val x: Int, val y: Int)
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string toString() const { return "Point(x=" + ktox::toString(x) + ", y=" + ktox::toString(y) + ")"; }
            """.trimIndent(),
        )
    }

    @Test
    fun `data class generates copy and componentN methods`() {
        val cpp = transpileSource(
            """
            data class Point(val x: Int, val y: Int)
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

                bool operator==(const Point& other) const { return ktox::eq(x, other.x) && ktox::eq(y, other.y); }
                std::string toString() const { return "Point(x=" + ktox::toString(x) + ", y=" + ktox::toString(y) + ")"; }
                std::shared_ptr<Point> copy(std::optional<int32_t> x = std::nullopt, std::optional<int32_t> y = std::nullopt) const {
                    auto __copy = std::make_shared<Point>(*this);
                    if (x) __copy->x = *x;
                    if (y) __copy->y = *y;
                    return __copy;
                }
                auto component1() const { return x; }
                auto component2() const { return y; }
                int32_t hashCode() const {
                    uint32_t __h = static_cast<uint32_t>(ktox::hashCode(x));
                    __h = __h * 31u + static_cast<uint32_t>(ktox::hashCode(y));
                    return static_cast<int32_t>(__h);
                }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 3. open class
    // -------------------------------------------------------------------------

    @Test
    fun `open class emits virtual destructor`() {
        val cpp = transpileSource(
            """
            open class Animal(val name: String) {
                open fun speak(): String {
                    return "..."
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Animal : public ktox::KtObject {
            public:
                std::string name;

                Animal(std::string name) : name(name) {}

                virtual std::string speak() {
                    return "...";
                }

                std::string toString() override { return "Animal"; }

                virtual ~Animal() = default;

            };
            """.trimIndent(),
        )
    }

    @Test
    fun `override function in open class emits virtual`() {
        val cpp = transpileSource(
            """
            open class Base {
                open fun compute(): Int = 0
            }
            class Derived : Base() {
                override fun compute(): Int = 42
            }
            """.trimIndent(),
        )
        // Base open method is virtual
        assertContains(
            cpp,
            """
            class Base : public ktox::KtObject {
            public:

                virtual int32_t compute() {
                    return 0;
                }

                std::string toString() override { return "Base"; }

                virtual ~Base() = default;

            };
            """.trimIndent(),
        )
        // Derived override is also virtual
        assertContains(
            cpp,
            """
            class Derived : public Base {
            public:

                virtual int32_t compute() {
                    return 42;
                }

                std::string toString() override { return "Derived"; }

            };
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 4. abstract class
    // -------------------------------------------------------------------------

    @Test
    fun `abstract class emits pure virtual abstract methods and virtual destructor`() {
        val cpp = transpileSource(
            """
            abstract class Shape {
                abstract fun area(): Double
                abstract fun perimeter(): Double
                fun describe(): String {
                    return "shape"
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Shape : public ktox::KtObject {
            public:

                virtual double area() = 0;

                virtual double perimeter() = 0;

                virtual std::string describe() {
                    return "shape";
                }

                std::string toString() override { return "Shape"; }

                virtual ~Shape() = default;

            };
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 5. sealed class
    // -------------------------------------------------------------------------

    @Test
    fun `sealed class emits virtual destructor like abstract class`() {
        val cpp = transpileSource(
            """
            sealed class Result {
                fun isSuccess(): Boolean = false
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Result : public ktox::KtObject {
            public:

                virtual bool isSuccess() {
                    return false;
                }

                std::string toString() override { return "Result"; }

                virtual ~Result() = default;
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 6. init {} block
    // -------------------------------------------------------------------------

    @Test
    fun `init block body is included in constructor`() {
        val cpp = transpileSource(
            """
            class Counter(val start: Int) {
                init {
                    println(start)
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Counter : public ktox::KtObject {
            public:
                int32_t start;

                Counter(int32_t start) : start(start) {
                    ktox::println(start);
                }

                std::string toString() override { return "Counter"; }

            };
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 7. Interface → pure-virtual class
    // -------------------------------------------------------------------------

    @Test
    fun `interface emits class with pure virtual methods and virtual destructor`() {
        val cpp = transpileSource(
            """
            interface Drawable {
                fun draw()
                fun resize(factor: Double)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Drawable : public virtual ktox::KtRoot {
            public:
                virtual void draw() = 0;
                virtual void resize(double factor) = 0;
                virtual ~Drawable() = default;
            };
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 8. Inheritance
    // -------------------------------------------------------------------------

    @Test
    fun `class extending another emits public inheritance`() {
        val cpp = transpileSource(
            """
            open class Animal(val name: String)
            class Dog(name: String) : Animal(name)
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Dog : public Animal {
            """.trimIndent(),
        )
    }

    @Test
    fun `bare access to custom-getter property inside class method routes through getter in C++`() {
        // Regression guard: a property with a custom getter body must be accessed via
        // this->getXxx() when read bare inside a class method — NOT via direct field access.
        val cpp = transpileSource(
            """
            class Foo {
                var counter: Int
                    get() { return 0 }
                    set(value) { println(value) }
                val computed: Int get() = 42
                fun test(): Int {
                    val c = counter
                    counter = 5
                    val v = computed
                    return c + v
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Foo : public ktox::KtObject {
            public:

                int32_t getCounter() const {
                    return 0;
                }

                void setCounter(int32_t value) {
                    ktox::println(value);
                }

                int32_t getComputed() const {
                    return 42;
                }

                int32_t test() {
                    const auto c = this->getCounter();
                    this->setCounter(5);
                    const auto v = this->getComputed();
                    return ktox::add32(c, v);
                }

                std::string toString() override { return "Foo"; }

            };
            """.trimIndent(),
        )
    }

    @Test
    fun `plain property without getter or setter in class body is direct field access in C++`() {
        // Plain properties must remain direct field access — not routed through getter/setter.
        val cpp = transpileSource(
            """
            class Foo {
                var plainProp: String = "hello"
                fun test() {
                    val p = plainProp
                    plainProp = "world"
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Foo : public ktox::KtObject {
            public:
                std::string plainProp = "hello";

                auto test() {
                    const std::string p = plainProp;
                    plainProp = "world";
                }

                std::string toString() override { return "Foo"; }

            };
            """.trimIndent(),
        )
    }
}
