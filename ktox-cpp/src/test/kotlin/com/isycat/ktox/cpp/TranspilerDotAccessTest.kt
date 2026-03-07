package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for correct C++ dot-access emission.
 *
 * In Kotlin, `.` is used for all member access. In C++ the correct separator
 * depends on what the receiver is:
 *
 * | Kotlin               | C++ receiver kind         | C++ output                    |
 * |----------------------|---------------------------|-------------------------------|
 * | `this.field`         | `this` pointer            | `this->field`                 |
 * | `this.fn()`          | `this` pointer            | `this->fn()`                  |
 * | `Color.RED`          | enum class name           | `Color::RED`                  |
 * | `Registry.fn()`      | object singleton name     | `Registry::instance().fn()`   |
 * | `Config.factory()`   | class with companion obj  | `Config::factory()`           |
 * | `obj.method()`       | local variable            | `obj.method()`                |
 *
 * Also covers `ktox::toString` in string templates (instead of `std::to_string`
 * which doesn't compile for `std::string` values).
 */
class TranspilerDotAccessTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-dot-access-test").toFile()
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

    // -------------------------------------------------------------------------
    // this-> in struct member access
    // -------------------------------------------------------------------------

    @Test
    fun `this dot field access uses arrow operator`() {
        val cpp = transpileSource(
            """
            class Counter {
                var count: Int = 0
                fun increment() {
                    this.count++
                }
            }
            """.trimIndent(),
        )
        assertContains(cpp, "this->count++;")
        assertFalse(cpp.contains("this.count"), "this.count is not valid C++ — must use this->count")
    }

    @Test
    fun `this dot method call uses arrow operator`() {
        val cpp = transpileSource(
            """
            class Dog {
                fun sound(): String = "Woof"
                fun bark(): String {
                    return this.sound()
                }
            }
            """.trimIndent(),
        )
        assertContains(cpp, "return this->sound();")
        assertFalse(cpp.contains("this.sound"), "this.sound() is not valid C++ — must use this->sound()")
    }

    @Test
    fun `this dot field access in return expression uses arrow operator`() {
        val cpp = transpileSource(
            """
            class Holder {
                val value: Int = 42
                fun get(): Int = this.value
            }
            """.trimIndent(),
        )
        assertContains(cpp, "return this->value;")
    }

    // -------------------------------------------------------------------------
    // Enum class member access with ::
    // -------------------------------------------------------------------------

    @Test
    fun `enum class member access uses double colon`() {
        val cpp = transpileSource(
            """
            enum class Color { RED, GREEN, BLUE }
            fun primary(): Color = Color.RED
            """.trimIndent(),
        )
        assertContains(cpp, "return Color::RED;")
        assertFalse(cpp.contains("Color.RED"), "Color.RED is not valid C++ — must use Color::RED")
    }

    @Test
    fun `enum class member access in when expression uses double colon`() {
        val cpp = transpileSource(
            """
            enum class Direction { NORTH, SOUTH, EAST, WEST }
            fun label(d: Direction): String = when (d) {
                Direction.NORTH -> "north"
                Direction.SOUTH -> "south"
                Direction.EAST -> "east"
                Direction.WEST -> "west"
            }
            """.trimIndent(),
        )
        assertContains(cpp, "if (d == Direction::NORTH)")
        assertContains(cpp, "else if (d == Direction::SOUTH)")
        assertFalse(
            cpp.contains("Direction.NORTH"),
            "Direction.NORTH is not valid C++ — must use Direction::NORTH",
        )
    }

    // -------------------------------------------------------------------------
    // Object singleton access via ::instance()
    // -------------------------------------------------------------------------

    @Test
    fun `object singleton method call uses instance()`() {
        val cpp = transpileSource(
            """
            object Registry {
                fun defaultName(): String = "default"
            }
            fun demo(): String = Registry.defaultName()
            """.trimIndent(),
        )
        assertContains(cpp, "return Registry::instance().defaultName();")
        assertFalse(
            cpp.contains("Registry.defaultName"),
            "Registry.defaultName() is not valid C++ — must use Registry::instance().defaultName()",
        )
    }

    @Test
    fun `object singleton property access uses instance()`() {
        val cpp = transpileSource(
            """
            object Config {
                val timeout: Int = 30
            }
            fun demo(): Int = Config.timeout
            """.trimIndent(),
        )
        assertContains(cpp, "return Config::instance().timeout;")
        assertFalse(cpp.contains("Config.timeout"), "Config.timeout must use Config::instance().timeout")
    }

    // -------------------------------------------------------------------------
    // Companion object static access via ::
    // -------------------------------------------------------------------------

    @Test
    fun `companion object method call uses double colon`() {
        val cpp = transpileSource(
            """
            class Widget {
                companion object {
                    fun create(): Widget = Widget()
                }
            }
            fun demo(): Widget = Widget.create()
            """.trimIndent(),
        )
        assertContains(cpp, "return Widget::create();")
        assertFalse(
            cpp.contains("Widget.create"),
            "Widget.create() is not valid C++ static call — must use Widget::create()",
        )
    }

    @Test
    fun `companion object property access uses double colon`() {
        val cpp = transpileSource(
            """
            class Server {
                companion object {
                    val DEFAULT_PORT: Int = 8080
                }
            }
            fun port(): Int = Server.DEFAULT_PORT
            """.trimIndent(),
        )
        assertContains(cpp, "return Server::DEFAULT_PORT;")
        assertFalse(cpp.contains("Server.DEFAULT_PORT"), "Server.DEFAULT_PORT must use Server::DEFAULT_PORT")
    }

    // -------------------------------------------------------------------------
    // Normal local variable dot access is unchanged
    // -------------------------------------------------------------------------

    @Test
    fun `local variable method call still uses dot`() {
        val cpp = transpileSource(
            """
            class Counter {
                var count: Int = 0
                fun increment(): Int {
                    this.count++
                    return this.count
                }
            }
            fun demo(): Int {
                val c = Counter()
                c.increment()
                return c.increment()
            }
            """.trimIndent(),
        )
        assertContains(cpp, "c.increment();")
        assertContains(cpp, "return c.increment();")
    }

    // -------------------------------------------------------------------------
    // String template uses ktox::toString (compiles for std::string values)
    // -------------------------------------------------------------------------

    @Test
    fun `string template uses ktox toString for string values`() {
        val cpp = transpileSource(
            """
            fun greet(name: String): String = "Hello, ${'$'}name!"
            """.trimIndent(),
        )
        assertContains(cpp, "ktox::toString(name)")
        assertFalse(
            cpp.contains("std::to_string(name)"),
            "std::to_string(std::string) does not compile — must use ktox::toString",
        )
    }

    @Test
    fun `string template uses ktox toString for int values`() {
        val cpp = transpileSource(
            """
            fun describe(n: Int): String = "n is ${'$'}n"
            """.trimIndent(),
        )
        assertContains(cpp, "ktox::toString(n)")
    }

    @Test
    fun `string template uses ktox toString for block expressions`() {
        val cpp = transpileSource(
            """
            fun describe(n: Int): String = "double is ${'$'}{n * 2}"
            """.trimIndent(),
        )
        assertContains(cpp, "ktox::toString(n * 2)")
        assertFalse(cpp.contains("std::to_string"), "must use ktox::toString not std::to_string")
    }
}
