package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for bug fixes and newly added language features:
 *
 * 1. `lastOrNull { predicate }` — previously both branches returned `.back()` ignoring predicate
 * 2. `takeUnless { }` — previously embedded raw Kotlin source text as C++ code
 * 3. `operator set` — previously emitted invalid `operator[](T& a, K k, V v)` (3-arg subscript)
 * 4. `.reversed()` — previously had broken receiver-name-based type detection
 * 5. `super.method()` — `KtSuperExpression` was unsupported; now emits `Base::method()`
 * 6. Multiple interface inheritance — class now inherits all listed interfaces
 * 7. `operator invoke` — now wired to `operator()(T& a, params)`
 * 8. `sortedWith { comparator }` — now forwards comparator lambda
 * 9. `[[noreturn]]` attribute for functions returning `Nothing`
 */
class TranspilerMissingFeaturesTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-missing-test").toFile()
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
    // 1. lastOrNull with predicate
    // -------------------------------------------------------------------------

    @Test
    fun `lastOrNull without predicate returns back of non-empty container`() {
        val cpp = transpileSource(
            """
            fun last(items: List<Int>): Int? = items.lastOrNull()
            """.trimIndent(),
        )
        // This golden used to pin `items.empty() ? std::nullopt : std::optional{items.back()}`, which does not
        // compile - a ternary's branches must share a type - and named `items` twice. Nothing executed it until
        // CppOptionalAnswerTest did.
        assertContains(
            cpp,
            """
            std::optional<int32_t> last(ktox::List<int32_t> items) {
                return ktox::lastOrNull(items);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `lastOrNull with predicate goes through the runtime, which takes the receiver once`() {
        val cpp = transpileSource(
            """
            fun lastEven(items: List<Int>): Int? = items.lastOrNull { it % 2 == 0 }
            """.trimIndent(),
        )
        // The runtime's lastOrNull(container, predicate) searches from the back over ONE receiver: an inlined
        // std::find_if over reverse iterators spelled the receiver three times, and a call receiver built three
        // temporaries whose iterators were compared.
        assertContains(
            cpp,
            """
            std::optional<int32_t> lastEven(ktox::List<int32_t> items) {
            """.trimIndent(),
        )
        assertContains(cpp, "ktox::lastOrNull(items, [&](auto&& it) {")
        assertFalse(cpp.contains("std::find_if"), "lastOrNull with a predicate must not inline std::find_if over the receiver")
        assertFalse(cpp.contains("items.back()"), "lastOrNull with a predicate is not back()")
    }

    // -------------------------------------------------------------------------
    // 2. takeUnless
    // -------------------------------------------------------------------------

    @Test
    fun `takeUnless transpiles to ktox takeUnless with proper lambda`() {
        val cpp = transpileSource(
            """
            fun smallOnly(n: Int): Int? = n.takeUnless { it > 100 }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::optional<int32_t> smallOnly(int32_t n) {
                return ktox::takeUnless(n, [&](auto&& it) {
                return it > 100;
            });
            }
            """.trimIndent(),
        )
        assertFalse(
            cpp.contains("it > 100 }"),
            "takeUnless must not embed raw Kotlin source in the lambda body",
        )
    }

    @Test
    fun `ktox-lib contains takeUnless function`() {
        // Check that ktox::takeUnless is actually available as a runtime function
        // by verifying it appears in the generated header through an include chain.
        // We do this indirectly: the transpiled output includes ktox-lib.hpp, so
        // the output using ktox::takeUnless would need it defined there.
        val cpp = transpileSource(
            """
            fun test(x: Int): Int? = x.takeUnless { it < 0 }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            #include "ktox-lib.hpp"
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::optional<int32_t> test(int32_t x) {
                return ktox::takeUnless(x,
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 3. operator set — must NOT emit invalid 3-arg operator[]
    // -------------------------------------------------------------------------

    @Test
    fun `operator set does not emit invalid 3-arg operator bracket`() {
        val cpp = transpileSource(
            """
            class Matrix(val rows: Int, val cols: Int) {
                operator fun get(i: Int): Int = i
                operator fun set(i: Int, value: Int) {}
            }
            """.trimIndent(),
        )
        // Reference-model classes emit NO free operator[] at all — a shared_ptr operand has no
        // subscript, C++ (pre-23) rejects a free operator[], and Kotlin's a[k]/a[k]=v lower to
        // get/set calls THROUGH the reference at every use site instead.
        assertContains(cpp, "int32_t get(int32_t i)")
        assertFalse(
            cpp.contains("operator[]"),
            "reference-model classes render subscripts as ->get/->set calls, never operator[]",
        )
    }

    @Test
    fun `indexed read and write on a reference route through get and set`() {
        val cpp = transpileSource(
            """
            class Matrix(val rows: Int, val cols: Int) {
                operator fun get(i: Int): Int = i
                operator fun set(i: Int, value: Int) {}
            }
            fun test(m: Matrix): Int {
                m[2] = 9
                return m[1]
            }
            """.trimIndent(),
        )
        assertContains(cpp, "m->set(2, 9);")
        assertContains(cpp, "return m->get(1);")
    }

    // -------------------------------------------------------------------------
    // 4. reversed() — type-agnostic via ktox::reversed
    // -------------------------------------------------------------------------

    @Test
    fun `reversed on string variable uses ktox reversed`() {
        val cpp = transpileSource(
            """
            fun reverseStr(s: String): String = s.reversed()
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string reverseStr(std::string s) {
                return ktox::reversed(s);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `reversed on list variable uses ktox reversed`() {
        val cpp = transpileSource(
            """
            fun reverseList(items: List<Int>): List<Int> = items.reversed()
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> reverseList(ktox::List<int32_t> items) {
                return ktox::reversed(items);
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 5. super.method() → Base::method()
    // -------------------------------------------------------------------------

    @Test
    fun `super method call emits qualified base class scope resolution`() {
        val cpp = transpileSource(
            """
            open class Animal(val name: String) {
                open fun describe(): String = "Animal"
            }
            class Dog(name: String) : Animal(name) {
                override fun describe(): String = super.describe() + " (Dog)"
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Dog : public Animal {
            public:

                Dog(std::string name) : Animal(name) {}

                virtual std::string describe() {
                    return Animal::describe() + " (Dog)";
                }

                std::string toString() override { return "Dog"; }

            };
            """.trimIndent(),
        )
        assertFalse(
            cpp.contains("super.describe()"),
            "super.describe() must be transpiled to Animal::describe(), not left as super.describe()",
        )
        assertFalse(
            cpp.contains("/* unsupported: KtSuperExpression */"),
            "KtSuperExpression must not fall through to unsupported handler",
        )
    }

    @Test
    fun `super constructor call in subclass goes into init list`() {
        val cpp = transpileSource(
            """
            open class Shape(val color: String)
            class Circle(color: String, val radius: Double) : Shape(color)
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Circle : public Shape {
            public:
                double radius;

                Circle(std::string color, double radius) : Shape(color), radius(radius) {}

                std::string toString() override { return "Circle"; }

            };
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 6. Multiple interface inheritance
    // -------------------------------------------------------------------------

    @Test
    fun `class implementing a single interface includes it as public base`() {
        val cpp = transpileSource(
            """
            interface Printable {
                fun print(): String
            }
            class Doc(val text: String) : Printable {
                override fun print(): String = text
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Doc : public virtual Printable, public ktox::KtObject {
            """.trimIndent(),
        )
    }

    @Test
    fun `class implementing multiple interfaces lists all as public bases`() {
        val cpp = transpileSource(
            """
            interface Printable {
                fun print(): String
            }
            interface Serializable {
                fun serialize(): String
            }
            class Doc(val text: String) : Printable, Serializable {
                override fun print(): String = text
                override fun serialize(): String = text
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Doc : public virtual Printable, public virtual Serializable, public ktox::KtObject {
            """.trimIndent(),
        )
        assertFalse(
            cpp.contains("class Doc : public virtual Printable, public ktox::KtObject {"),
            "All implemented interfaces must appear in the inheritance list",
        )
    }

    @Test
    fun `class extending base and implementing interface lists both`() {
        val cpp = transpileSource(
            """
            open class Animal(val name: String)
            interface Nameable {
                fun getName(): String
            }
            class Cat(name: String) : Animal(name), Nameable {
                override fun getName(): String = name
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Cat : public Animal, public virtual Nameable {
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 7. operator invoke → member operator()
    // -------------------------------------------------------------------------

    @Test
    fun `operator invoke emits member operator-call function`() {
        val cpp = transpileSource(
            """
            class Adder(val n: Int) {
                operator fun invoke(x: Int): Int = x + n
            }
            """.trimIndent(),
        )
        // operator() must be a member function — emitted inside the class body, beside an `invoke` forwarding to it for
        // the calls that name it (`a.invoke(1)`)
        assertContains(
            cpp,
            """
            class Adder : public ktox::KtObject {
            public:
                int32_t n;

                Adder(int32_t n) : n(n) {}

                template <typename... A> auto invoke(A&&... a) -> decltype((*this)(std::forward<A>(a)...)) {
                    return (*this)(std::forward<A>(a)...);
                }
                template <typename... A> auto invoke(A&&... a) const -> decltype((*this)(std::forward<A>(a)...)) {
                    return (*this)(std::forward<A>(a)...);
                }
                int32_t operator()(int32_t x) {
                    return ktox::add32(x, n);
                }

                std::string toString() override { return "Adder"; }

            };
            """.trimIndent(),
        )
        assertFalse(
            cpp.contains("a.invoke(x)"),
            "operator invoke must rename the method to operator(), not keep 'invoke' and dispatch via a free function",
        )
    }

    @Test
    fun `operator invoke with no parameters emits zero-arg member operator-call`() {
        val cpp = transpileSource(
            """
            class Counter {
                var count: Int = 0
                operator fun invoke(): Int {
                    count++
                    return count
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Counter : public ktox::KtObject {
            public:
                int32_t count = 0;

                template <typename... A> auto invoke(A&&... a) -> decltype((*this)(std::forward<A>(a)...)) {
                    return (*this)(std::forward<A>(a)...);
                }
                template <typename... A> auto invoke(A&&... a) const -> decltype((*this)(std::forward<A>(a)...)) {
                    return (*this)(std::forward<A>(a)...);
                }
                int32_t operator()() {
                    ktox::postInc32(count);
                    return count;
                }

                std::string toString() override { return "Counter"; }

            };
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 8. sortedWith with comparator
    // -------------------------------------------------------------------------

    @Test
    fun `sortedWith emits ktox sortedWith with comparator lambda`() {
        val cpp = transpileSource(
            """
            fun sortDesc(items: List<Int>): List<Int> = items.sortedWith { a, b -> b - a }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> sortDesc(ktox::List<int32_t> items) {
                return ktox::sortedWith(items, [&](auto a, auto b) {
                return ktox::sub32(b, a);
            });
            }
            """.trimIndent(),
        )
        assertFalse(
            cpp.contains("ktox::sorted(items)"),
            "sortedWith must not fall through to ktox::sorted (which ignores the comparator)",
        )
    }

    @Test
    fun `sorted without comparator still uses ktox sorted`() {
        val cpp = transpileSource(
            """
            fun sortAsc(items: List<Int>): List<Int> = items.sorted()
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<int32_t> sortAsc(ktox::List<int32_t> items) {
                return ktox::sorted(items);
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 9. [[noreturn]] for functions returning Nothing
    // -------------------------------------------------------------------------

    @Test
    fun `top-level function returning Nothing gets noreturn attribute`() {
        val cpp = transpileSource(
            """
            fun fail(msg: String): Nothing {
                throw RuntimeException(msg)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            [[noreturn]] void fail(std::string msg) {
                throw ktox::RuntimeException(msg);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `member function returning Nothing gets noreturn attribute`() {
        val cpp = transpileSource(
            """
            open class Base {
                open fun error(msg: String): Nothing {
                    throw RuntimeException(msg)
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Base : public ktox::KtObject {
            public:

                [[noreturn]] virtual void error(std::string msg) {
                    throw ktox::RuntimeException(msg);
                }

                std::string toString() override { return "Base"; }

                virtual ~Base() = default;

            };
            """.trimIndent(),
        )
    }

    @Test
    fun `function returning Unit does not get noreturn attribute`() {
        val cpp = transpileSource(
            """
            fun doWork(): Unit {}
            """.trimIndent(),
        )
        assertFalse(
            cpp.contains("[[noreturn]]"),
            "[[noreturn]] must only be emitted for Nothing-returning functions",
        )
    }
}
