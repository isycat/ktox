package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for advanced C++ transpilation features that are documented but were
 * previously only covered implicitly:
 *
 *  1. Generic top-level functions → C++ function templates
 *  2. Lambda stored in a `val` → `const auto lambda = [&](auto ...) { ... }`
 *  3. Higher-order functions receiving lambdas → invoked as callables
 *  4. `abstract class` with abstract and concrete methods
 *  5. `sealed class` subclasses inherit the sealed base
 *  6. `companion object` call via `ClassName.method()`
 *  7. `object` singleton method call via `Singleton.method()`
 *  8. `do-while` loop
 *  9. `break` and `continue` in loops
 * 10. Nested class access (basic sanity)
 */
class TranspilerAdvancedFeaturesTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-advanced-test").toFile()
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
    // 1. Generic top-level functions → C++ function templates
    // -------------------------------------------------------------------------

    @Test
    fun `unqualified call resolves NativeName and source overloads by argument type`() {
        // cpp previously emitted the raw callee for bare calls (missing @NativeName + overload resolution).
        val cpp = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            @NativeName("AddByName") external fun addThing(name: String)
            @NativeName("AddByCount") external fun addThing(count: Int)
            fun doStuff() {
                addThing("x")
                addThing(5)
            }
            """.trimIndent(),
        )
        assertContains(cpp, "AddByName(")
        assertContains(cpp, "AddByCount(5)")
    }

    @Test
    fun `generic top-level function emits C++ function template`() {
        val cpp = transpileSource(
            """
            fun <T> identity(item: T): T = item
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            template <typename T>
            T identity(T item) {
                return item;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `generic function with two type params emits two-param template`() {
        val cpp = transpileSource(
            """
            fun <A, B> pair(a: A, b: B): A = a
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            template <typename A, typename B>
            A pair(A a, B b) {
                return a;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `generic class with method using type param emits template class`() {
        val cpp = transpileSource(
            """
            class Wrapper<T>(val value: T) {
                fun unwrap(): T = value
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            template <typename T>
            class Wrapper : public ktox::KtObject {
            public:
                T value;

                Wrapper(T value) : value(value) {}

                T unwrap() {
                    return value;
                }

                std::string toString() override { return "Wrapper"; }

            };
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 2. Lambda stored in a val
    // -------------------------------------------------------------------------

    @Test
    fun `lambda value stored in val emits const auto lambda`() {
        val cpp = transpileSource(
            """
            fun test() {
                val multiply = { x: Int, y: Int -> x * y }
                val result = multiply(3, 4)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto test() {
                const auto multiply = [&](int32_t x, int32_t y) {
                return ktox::mul32(x, y);
            };
                const auto result = multiply(3, 4);
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("{ x: Int, y: Int ->"), "Raw Kotlin lambda syntax must not appear in C++ output")
    }

    @Test
    fun `lambda with single param and implicit it`() {
        val cpp = transpileSource(
            """
            fun test() {
                val double = { n: Int -> n * 2 }
            }
            """.trimIndent(),
        )
        // `double` is a C++ keyword, so core renames the local (KotlinMetadata.RESERVED_LOCAL_NAMES).
        assertContains(
            cpp,
            """
            auto test() {
                const auto double_ = [&](int32_t n) {
                return ktox::mul32(n, 2);
            };
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 3. Higher-order function receiving and invoking a lambda
    // -------------------------------------------------------------------------

    @Test
    fun `higher-order function invokes lambda parameter as callable`() {
        val cpp = transpileSource(
            """
            fun apply(value: Int, transform: (Int) -> Int): Int {
                return transform(value)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t apply(int32_t value, std::function<int32_t(int32_t)> transform) {
                return transform(value);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `lambda passed as trailing argument in function call`() {
        val cpp = transpileSource(
            """
            fun test(items: List<Int>): List<Int> {
                return items.map { it * 3 }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> test(ktox::List<int32_t> items) {
                return ktox::map(items, [&](auto&& it) {
                return ktox::mul32(it, 3);
            });
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 4. Abstract class with abstract and concrete methods
    // -------------------------------------------------------------------------

    @Test
    fun `abstract class emits abstract methods as pure virtual and concrete as regular virtual`() {
        val cpp = transpileSource(
            """
            abstract class Animal(val name: String) {
                abstract fun sound(): String
                fun describe(): String = "I am ${'$'}name"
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

                virtual std::string sound() = 0;

                virtual std::string describe() {
                    return "I am " + ktox::toString(name) + "";
                }

                std::string toString() override { return "Animal"; }

                virtual ~Animal() = default;

            };
            """.trimIndent(),
        )
    }

    @Test
    fun `concrete subclass implementing abstract method overrides pure virtual`() {
        val cpp = transpileSource(
            """
            abstract class Shape {
                abstract fun area(): Double
            }
            class Square(val side: Double) : Shape() {
                override fun area(): Double = side * side
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Shape : public ktox::KtObject {
            public:

                virtual double area() = 0;

                std::string toString() override { return "Shape"; }

                virtual ~Shape() = default;

            };
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Square : public Shape {
            public:
                double side;

                Square(double side) : side(side) {}

                virtual double area() {
                    return side * side;
                }

                std::string toString() override { return "Square"; }

            };
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 5. Sealed class subclass hierarchy
    // -------------------------------------------------------------------------

    @Test
    fun `sealed class base emits virtual destructor`() {
        val cpp = transpileSource(
            """
            sealed class Result
            class Success(val value: Int) : Result()
            class Failure(val error: String) : Result()
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Result : public ktox::KtObject {
            public:

                std::string toString() override { return "Result"; }

                virtual ~Result() = default;

            };
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Success : public Result {
            public:
                int32_t value;

                Success(int32_t value) : value(value) {}

                std::string toString() override { return "Success"; }

            };
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Failure : public Result {
            public:
                std::string error;

                Failure(std::string error) : error(error) {}

                std::string toString() override { return "Failure"; }

            };
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 6. Companion object call via ClassName.method()
    // -------------------------------------------------------------------------

    @Test
    fun `companion object method call uses scope resolution operator`() {
        val cpp = transpileSource(
            """
            class Factory {
                companion object {
                    fun create(): String = "instance"
                }
            }
            fun test(): String = Factory.create()
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string test() {
                return Factory::create();
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("Factory.create()"), "Companion call must use :: not .")
    }

    // -------------------------------------------------------------------------
    // 7. Object singleton method call
    // -------------------------------------------------------------------------

    @Test
    fun `object singleton method call uses scope resolution operator`() {
        val cpp = transpileSource(
            """
            object Logger {
                fun log(msg: String) {}
            }
            fun test() { Logger.log("hello") }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto test() {
                Logger::instance().log("hello");
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("Logger.log("), "Singleton call must use instance() accessor not .")
    }

    // -------------------------------------------------------------------------
    // 8. do-while loop
    // -------------------------------------------------------------------------

    @Test
    fun `do-while loop emits C++ do-while`() {
        val cpp = transpileSource(
            """
            fun test() {
                var x = 0
                do {
                    x++
                } while (x < 5)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto test() {
                auto x = 0;
                do {
                    ktox::postInc32(x);
                }while (x < 5);
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 9. break and continue in loops
    // -------------------------------------------------------------------------

    @Test
    fun `break inside for loop emits C++ break`() {
        val cpp = transpileSource(
            """
            fun findFirst(items: List<Int>, target: Int) {
                for (item in items) {
                    if (item == target) break
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto findFirst(ktox::List<int32_t> items, int32_t target) {
                for (auto&& item : items) {
                    if (item == target) {
                        break;
                    }
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `continue inside while loop emits C++ continue`() {
        val cpp = transpileSource(
            """
            fun skipNeg(items: List<Int>): List<Int> {
                val result = mutableListOf<Int>()
                for (item in items) {
                    if (item < 0) continue
                    result.add(item)
                }
                return result
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> skipNeg(ktox::List<int32_t> items) {
                const auto result = ktox::List<int32_t>{};
                for (auto&& item : items) {
                    if (item < 0) {
                        continue;
                    }
                    result.push_back(item);
                }
                return result;
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("continue }"), "continue must not have a trailing brace")
    }

    // -------------------------------------------------------------------------
    // 10. Class with body-only property (no constructor param) and init block
    // -------------------------------------------------------------------------

    @Test
    fun `class with body property and init block initializes field in constructor`() {
        val cpp = transpileSource(
            """
            class Accumulator {
                var total: Int = 0
                init {
                    total = 100
                }
                fun add(n: Int) {
                    total += n
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Accumulator : public ktox::KtObject {
            public:
                int32_t total = 0;

                Accumulator() {
                    this->total = 100;
                }

                auto add(int32_t n) {
                    ktox::addAssign32(total, n);
                }

                std::string toString() override { return "Accumulator"; }

            };
            """.trimIndent(),
        )
    }
}
