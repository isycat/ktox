package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertTrue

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
        return transpiler.transpile(file)
    }

    @Test
    fun `pragma once is emitted`() {
        val cpp = transpileSource("fun foo() {}")
        assertContains(cpp, "#pragma once")
    }

    @Test
    fun `ktox-lib include is emitted`() {
        val cpp = transpileSource("fun foo() {}")
        assertContains(cpp, "#include \"ktox-lib.hpp\"")
    }

    @Test
    fun `package declaration emitted as namespace`() {
        val cpp = transpileSource(
            """
            package com.example
            fun foo() {}
            """.trimIndent(),
        )
        assertContains(cpp, "namespace com")
        assertContains(cpp, "namespace example")
        assertContains(cpp, "// package: com.example")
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
        assertContains(cpp, "std::string greet(std::string name)")
    }

    @Test
    fun `void function`() {
        val cpp = transpileSource(
            """
            fun doNothing(): Unit {}
            """.trimIndent(),
        )
        assertContains(cpp, "void doNothing()")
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
        assertContains(cpp, "int32_t add(int32_t a, int32_t b)")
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
        assertContains(cpp, "const auto x = 42")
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
        assertContains(cpp, "auto x = 0")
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
            class Person {
            public:
                std::string name;
                int32_t age;
            """.trimIndent(),
        )
        assertContains(cpp, "Person(std::string name, int32_t age) : name(name), age(age) {}")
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
        assertContains(cpp, "if (x < 0)")
        assertContains(cpp, "else")
    }

    @Test
    fun `for loop`() {
        val cpp = transpileSource(
            """
            fun printItems(items: List<String>) {
                for (item in items) {
                    println(item)
                }
            }
            """.trimIndent(),
        )
        assertContains(cpp, "for (auto& item : items)")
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
        assertContains(cpp, "while (i > 0)")
    }

    @Test
    fun `type mapping list`() {
        val cpp = transpileSource(
            """
            fun foo(items: List<Int>): List<String> {
                return listOf()
            }
            """.trimIndent(),
        )
        assertContains(cpp, "std::vector<int32_t>")
        assertContains(cpp, "std::vector<std::string>")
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
        assertContains(cpp, "std::optional<int32_t>")
        assertContains(cpp, "std::optional<std::string>")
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
            class Box {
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
        assertContains(cpp, "enum class Color")
        assertContains(cpp, "RED")
        assertContains(cpp, "GREEN")
        assertContains(cpp, "BLUE")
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
        assertContains(cpp, "struct Singleton")
        assertContains(cpp, "static Singleton& instance()")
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
        assertContains(cpp, "std::unordered_map<std::string, int32_t>")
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
        assertContains(cpp, "if (x < 0)")
        assertContains(cpp, "else if (x == 0)")
        assertContains(cpp, "else")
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
        assertTrue(cpp.contains("{"))
        assertTrue(cpp.contains("}"))
    }
}
