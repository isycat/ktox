package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerBasicTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-test").toFile()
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

    @Test
    fun `file header contains pragma once and ktox-lib include`() {
        val cpp = transpileSource("fun foo() {}")
        assertContains(
            cpp,
            """
            #pragma once

            #include "ktox-lib.hpp"
            """.trimIndent(),
        )
    }

    @Test
    fun `package declaration emitted as namespace`() {
        val cpp = transpileSource(
            """
            package com.example
            fun foo() {}
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            // package: com.example

            namespace com {
                namespace example {
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            } // namespace example
            } // namespace com
            """.trimIndent(),
        )
    }

    @Test
    fun `simple top-level function`() {
        val cpp = transpileSource(
            """
            fun greet(name: String): String {
                return "Hello"
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string greet(std::string name) {
                return "Hello";
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `void function`() {
        val cpp = transpileSource(
            """
            fun doNothing(): Unit {}
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            void doNothing() {
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `int return type`() {
        val cpp = transpileSource(
            """
            fun add(a: Int, b: Int): Int {
                return a + b
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t add(int32_t a, int32_t b) {
                return ktox::add32(a, b);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `val local variable`() {
        val cpp = transpileSource(
            """
            fun foo() {
                val x = 42
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto foo() {
                const auto x = 42;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `var local variable`() {
        val cpp = transpileSource(
            """
            fun foo() {
                var x = 0
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto foo() {
                auto x = 0;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `simple class`() {
        val cpp = transpileSource(
            """
            class Person(val name: String, val age: Int)
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class Person : public ktox::KtObject {
            public:
                std::string name;
                int32_t age;

                Person(std::string name, int32_t age) : name(name), age(age) {}

                std::string toString() override { return "Person"; }

            };
            """.trimIndent(),
        )
    }

    @Test
    fun `if-else statement`() {
        val cpp = transpileSource(
            """
            fun abs(x: Int): Int {
                if (x < 0) {
                    return -x
                } else {
                    return x
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t abs_(int32_t x) {
                if (x < 0) {
                    return ktox::neg32(x);
                }
                else {
                    return x;
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `for loop over collection`() {
        val cpp = transpileSource(
            """
            fun printItems(items: List<String>) {
                for (item in items) {
                    println(item)
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto printItems(ktox::List<std::string> items) {
                for (auto&& item : items) {
                    ktox::println(item);
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `while loop`() {
        val cpp = transpileSource(
            """
            fun countdown(n: Int) {
                var i = n
                while (i > 0) {
                    i--
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto countdown(int32_t n) {
                auto i = n;
                while (i > 0) {
                    ktox::postDec32(i);
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `type mapping for List`() {
        val cpp = transpileSource(
            """
            fun foo(items: List<Int>): List<String> {
                return listOf()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::List<std::string> foo(ktox::List<int32_t> items) {
            """.trimIndent(),
        )
    }

    @Test
    fun `nullable type mapping`() {
        val cpp = transpileSource(
            """
            fun foo(x: Int?): String? {
                return null
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::optional<std::string> foo(std::optional<int32_t> x) {
                return std::nullopt;
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("return null;"), "null must be translated to std::nullopt")
    }

    @Test
    fun `generic class`() {
        val cpp = transpileSource(
            """
            class Box<T>(val value: T)
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            template <typename T>
            class Box : public ktox::KtObject {
            public:
                T value;
            """.trimIndent(),
        )
    }

    @Test
    fun `enum class`() {
        val cpp = transpileSource(
            """
            enum class Color {
                RED, GREEN, BLUE
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            enum class Color {
                RED,
                GREEN,
                BLUE
            };
            """.trimIndent(),
        )
    }

    @Test
    fun `object singleton`() {
        val cpp = transpileSource(
            """
            object Singleton {
                val value = 42
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            struct Singleton {
                static Singleton& instance()
                {
                    static Singleton inst;
                    return inst;
                }
            """.trimIndent(),
        )
    }

    @Test
    fun `map type`() {
        val cpp = transpileSource(
            """
            fun foo(): Map<String, Int> {
                return mapOf()
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            ktox::LinkedMap<std::string, int32_t> foo() {
            """.trimIndent(),
        )
    }

    @Test
    fun `else-if chaining`() {
        val cpp = transpileSource(
            """
            fun classify(x: Int): String {
                if (x < 0) {
                    return "negative"
                } else if (x == 0) {
                    return "zero"
                } else {
                    return "positive"
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string classify(int32_t x) {
                if (x < 0) {
                    return "negative";
                }
                else if (x == 0) {
                    return "zero";
                }
                else {
                    return "positive";
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `brace-style blocks`() {
        val cpp = transpileSource(
            """
            fun foo() {
                if (true) {
                    val x = 1
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto foo() {
                if (true) {
                    const auto x = 1;
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `unsigned integer types map to correct C++ unsigned types`() {
        val cpp = transpileSource(
            """
            fun foo(a: UInt, b: ULong, c: UShort, d: UByte): UInt {
                return a
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            uint32_t foo(uint32_t a, uint64_t b, uint16_t c, uint8_t d) {
                return a;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `unsigned integer literal constants are emitted with unsigned suffix`() {
        val cpp = transpileSource(
            """
            fun foo(): UInt {
                val x: UInt = 42u
                return x
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            uint32_t foo() {
                const uint32_t x = 42u;
                return x;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `object literal becomes a designated initialiser`() {
        val cpp = transpileSource(
            """
            interface Opts {
                var count: Int
            }

            fun make(): Opts {
                return object : Opts {
                    override var count = 7
                }
            }
            """.trimIndent(),
        )
        // The designated initialiser is the construction; the value handed out is a REFERENCE.
        assertContains(cpp, "std::make_shared<Opts>(Opts{ .count = 7 })")
    }
}
