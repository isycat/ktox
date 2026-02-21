package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Tests for the Kotlin-to-Lua transpiler covering the core language constructs
 * and the @NativeName annotation.
 */
class KotlinToLuaTranspilerTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file)
    }

    // -------------------------------------------------------------------------
    // Package
    // -------------------------------------------------------------------------

    @Test
    fun `package declaration emitted as comment`() {
        val lua = transpileSource(
            """
            package com.example
            """.trimIndent()
        )
        assertContains(lua, "-- package: com.example")
    }

    // -------------------------------------------------------------------------
    // Top-level functions
    // -------------------------------------------------------------------------

    @Test
    fun `simple top-level function`() {
        val lua = transpileSource(
            """
            fun greet(name: String): String {
                return "Hello, " + name
            }
            """.trimIndent()
        )
        assertContains(lua, "function greet(name)")
        assertContains(lua, "return")
        assertContains(lua, "\"Hello, \"")
    }

    @Test
    fun `top-level function with expression body`() {
        val lua = transpileSource(
            """
            fun add(a: Int, b: Int) = a + b
            """.trimIndent()
        )
        assertContains(lua, "function add(a, b)")
        assertContains(lua, "return a + b")
    }

    @Test
    fun `NativeName on top-level function uses native name`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.NativeName
            @NativeName("AddNewModifier")
            fun addNewModifier() {}
            """.trimIndent()
        )
        assertContains(lua, "function AddNewModifier()")
        assertFalse(lua.contains("function addNewModifier"))
    }

    // -------------------------------------------------------------------------
    // Classes
    // -------------------------------------------------------------------------

    @Test
    fun `simple class produces table and constructor`() {
        val lua = transpileSource(
            """
            class Animal(val name: String)
            """.trimIndent()
        )
        assertContains(lua, "local Animal = {}")
        assertContains(lua, "Animal.__index = Animal")
        assertContains(lua, "function Animal.new(name)")
        assertContains(lua, "self.name = name")
    }

    @Test
    fun `class with method`() {
        val lua = transpileSource(
            """
            class Greeter(val greeting: String) {
                fun greet(name: String): String {
                    return greeting + name
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "function Greeter:greet(name)")
        assertContains(lua, "return")
    }

    @Test
    fun `class inheritance uses setmetatable`() {
        val lua = transpileSource(
            """
            open class Animal(val name: String)
            class Dog(name: String) : Animal(name)
            """.trimIndent()
        )
        assertContains(lua, "setmetatable({}, {__index = Animal})")
        assertContains(lua, "function Dog.new(name)")
    }

    @Test
    fun `NativeName on method uses native name`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.NativeName
            class Unit {
                @NativeName("GetHealth")
                fun getHealth(): Int = 0
            }
            """.trimIndent()
        )
        assertContains(lua, "function Unit:GetHealth()")
        assertFalse(lua.contains("function Unit:getHealth"))
    }

    // -------------------------------------------------------------------------
    // Properties
    // -------------------------------------------------------------------------

    @Test
    fun `property getter generated`() {
        val lua = transpileSource(
            """
            class Foo {
                val bar: String get() = "baz"
            }
            """.trimIndent()
        )
        assertContains(lua, "function Foo:getBar()")
        assertContains(lua, "return \"baz\"")
    }

    @Test
    fun `NativeName on property getter`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.NativeName
            class Hero {
                @get:NativeName("GetHealth")
                var health: Int = 0
            }
            """.trimIndent()
        )
        assertContains(lua, "function Hero:GetHealth()")
    }

    @Test
    fun `NativeName on property setter`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.NativeName
            class Hero {
                @set:NativeName("SetHealth")
                var health: Int = 0
            }
            """.trimIndent()
        )
        assertContains(lua, "function Hero:SetHealth(value)")
    }

    // -------------------------------------------------------------------------
    // Enums
    // -------------------------------------------------------------------------

    @Test
    fun `enum class emits table with entries`() {
        val lua = transpileSource(
            """
            enum class Color { RED, GREEN, BLUE }
            """.trimIndent()
        )
        assertContains(lua, "local Color = {}")
        assertContains(lua, "Color.RED = \"RED\"")
        assertContains(lua, "Color.GREEN = \"GREEN\"")
        assertContains(lua, "Color.BLUE = \"BLUE\"")
    }

    @Test
    fun `NativeName on enum entry uses native name as value`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.NativeName
            enum class DamageFlag {
                @NativeName("DOTA_DAMAGE_FLAG_IGNORES_MAGIC_ARMOR")
                IGNORES_MAGIC_ARMOR
            }
            """.trimIndent()
        )
        assertContains(lua, "DamageFlag.IGNORES_MAGIC_ARMOR = \"DOTA_DAMAGE_FLAG_IGNORES_MAGIC_ARMOR\"")
    }

    // -------------------------------------------------------------------------
    // Interface
    // -------------------------------------------------------------------------

    @Test
    fun `interface emits table with stubs`() {
        val lua = transpileSource(
            """
            interface Speakable {
                fun speak(): String
            }
            """.trimIndent()
        )
        assertContains(lua, "-- Interface: Speakable")
        assertContains(lua, "local Speakable = {}")
        assertContains(lua, "function Speakable:speak()")
    }

    // -------------------------------------------------------------------------
    // Object
    // -------------------------------------------------------------------------

    @Test
    fun `object declaration emits singleton table`() {
        val lua = transpileSource(
            """
            object Registry {
                val version = 1
                fun reset() {}
            }
            """.trimIndent()
        )
        assertContains(lua, "local Registry = {}")
    }

    // -------------------------------------------------------------------------
    // Control flow
    // -------------------------------------------------------------------------

    @Test
    fun `if-else statement`() {
        val lua = transpileSource(
            """
            fun check(x: Int) {
                if (x > 0) {
                    return
                } else {
                    return
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "if x > 0 then")
        assertContains(lua, "else")
        assertContains(lua, "end")
    }

    @Test
    fun `while loop`() {
        val lua = transpileSource(
            """
            fun loop() {
                var i = 0
                while (i < 10) {
                    i = i + 1
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "while i < 10 do")
        assertContains(lua, "end")
    }

    @Test
    fun `for range loop`() {
        val lua = transpileSource(
            """
            fun countUp() {
                for (i in 0..9) {
                    println(i)
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "for i = 0, 9 do")
    }

    // -------------------------------------------------------------------------
    // Top-level property
    // -------------------------------------------------------------------------

    @Test
    fun `top-level property`() {
        val lua = transpileSource(
            """
            val VERSION = 42
            """.trimIndent()
        )
        assertContains(lua, "VERSION = 42")
    }
}
