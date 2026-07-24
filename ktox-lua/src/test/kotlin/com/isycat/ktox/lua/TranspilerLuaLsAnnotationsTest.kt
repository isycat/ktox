package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for LuaLS typing comment emission
 * (https://luals.github.io/wiki/annotations/).
 *
 * Verifies that `---@class`, `---@field`, `---@param`, `---@return`, and
 * `---@alias` comments are emitted correctly for all declaration kinds, and
 * that emission can be disabled via the `emitLuaLsAnnotations = false`
 * transpiler option.
 */
class TranspilerLuaLsAnnotationsTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-luals-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String, emitAnnotations: Boolean = true): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file), emitLuaLsAnnotations = emitAnnotations)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // @class and @field
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `class emits @class annotation`() {
        val lua = transpileSource("class Foo")
        assertContains(
            lua, """
            ---@class Foo
            Foo = {}
            Foo.__index = Foo
        """.trimIndent().trim()
        )
    }

    @Test
    fun `class with constructor params emits @field for val or var params`() {
        val lua = transpileSource(
            """
            class Point(val x: Int, val y: Int)
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@class Point
            ---@field x number
            ---@field y number
            Point = {}
        """.trimIndent().trim()
        )
    }

    @Test
    fun `non-val or non-var constructor params do not produce @field`() {
        val lua = transpileSource(
            """
            class Greeter(greeting: String)
            """.trimIndent()
        )
        assertFalse(lua.contains("---@field greeting"), "Non-val/var ctor param should not produce @field")
        assertContains(
            lua, """
            ---@class Greeter
            Greeter = {}
            Greeter.__index = Greeter
        """.trimIndent().trim()
        )
    }

    @Test
    fun `class with member property emits @field`() {
        val lua = transpileSource(
            """
            class Counter {
                var count: Int = 0
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@class Counter
            ---@field count number
        """.trimIndent().trim()
        )
    }

    @Test
    fun `inherited class emits @class with superclass`() {
        val lua = transpileSource(
            """
            open class Animal(val name: String)
            class Dog(name: String) : Animal(name)
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@class Animal
            ---@field name string
            Animal = {}
            Animal.__index = Animal
        """.trimIndent().trim()
        )
        assertContains(
            lua, """
            ---@class Dog : Animal
            Dog = setmetatable({}, {__index = Animal, __ktox_base_name = "Animal"})
            Dog.__index = Dog
        """.trimIndent().trim()
        )
    }

    @Test
    fun `interface emits @class annotation`() {
        val lua = transpileSource(
            """
            interface Drawable {
                fun draw()
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@class Drawable
            -- Interface: Drawable
            local Drawable = {}
            Drawable.__index = Drawable
        """.trimIndent().trim()
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // @alias for enums
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `enum emits @alias annotation with string literal values`() {
        val lua = transpileSource(
            """
            enum class Color { RED, GREEN, BLUE }
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@alias Color "RED" | "GREEN" | "BLUE"
            Color = {}
        """.trimIndent().trim()
        )
    }

    @Test
    fun `enum with NativeName emits @alias using native names`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            enum class Flag {
                @NativeName("FLAG_IGNORES_FOO")
                IGNORES_FOO
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@alias Flag "FLAG_IGNORES_FOO"
            Flag = {}
        """.trimIndent().trim()
        )
    }

    @Test
    fun `enum with numeric constructor arg emits @alias using numeric literals`() {
        val lua = transpileSource(
            """
            enum class ErrorCode(val code: Int) {
                OK(0),
                NOT_FOUND(404)
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@alias ErrorCode 0 | 404
            ErrorCode = {}
        """.trimIndent().trim()
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // @param and @return
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `function with params emits @param annotations`() {
        val lua = transpileSource(
            """
            fun add(a: Int, b: Int): Int = a + b
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@param a number
            ---@param b number
            ---@return number
            function add(a, b)
        """.trimIndent().trim()
        )
    }

    @Test
    fun `function without explicit return type omits @return`() {
        val lua = transpileSource(
            """
            fun greet(name: String) {}
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@param name string
            function greet(name)
            end
        """.trimIndent().trim()
        )
        assertFalse(lua.contains("---@return"), "No @return expected for Unit-returning function")
    }

    @Test
    fun `function returning Unit omits @return`() {
        val lua = transpileSource(
            """
            fun doNothing(): Unit {}
            """.trimIndent()
        )
        assertFalse(lua.contains("---@return"), "No @return expected for Unit return type")
    }

    @Test
    fun `member function emits @param and @return`() {
        val lua = transpileSource(
            """
            class Calc {
                fun multiply(x: Int, y: Int): Int = x * y
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@param x number
            ---@param y number
            ---@return number
            function Calc:multiply(x, y)
        """.trimIndent().trim()
        )
    }

    @Test
    fun `nullable return type emits nullable @return`() {
        val lua = transpileSource(
            """
            fun findFirst(list: List<String>): String? = null
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@param list table
            ---@return string?
            function findFirst(list)
        """.trimIndent().trim()
        )
    }

    @Test
    fun `vararg parameter uses ellipsis in @param annotation`() {
        val lua = transpileSource(
            """
            fun sum(vararg nums: Int): Int = 0
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@param ... number
            ---@return number
            function sum(...)
        """.trimIndent().trim()
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Type mapping
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `kotlin string type maps to lua string`() {
        val lua = transpileSource("fun f(s: String) {}")
        assertContains(
            lua, """
            ---@param s string
            function f(s)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `kotlin int type maps to lua number`() {
        val lua = transpileSource("fun f(n: Int) {}")
        assertContains(
            lua, """
            ---@param n number
            function f(n)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `kotlin boolean type maps to lua boolean`() {
        val lua = transpileSource("fun f(b: Boolean) {}")
        assertContains(
            lua, """
            ---@param b boolean
            function f(b)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `kotlin list type maps to lua table`() {
        val lua = transpileSource("fun f(l: List<Int>) {}")
        assertContains(
            lua, """
            ---@param l table
            function f(l)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `kotlin map type maps to lua table`() {
        val lua = transpileSource("fun f(m: Map<String, Int>) {}")
        assertContains(
            lua, """
            ---@param m table
            function f(m)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `user-defined type uses class name in annotation`() {
        val lua = transpileSource(
            """
            class Foo
            fun f(x: Foo) {}
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@param x Foo
            function f(x)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `nullable type emits question mark in annotation`() {
        val lua = transpileSource("fun f(s: String?) {}")
        assertContains(
            lua, """
            ---@param s string?
            function f(s)
            end
        """.trimIndent().trim()
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Opt-out: emitLuaLsAnnotations = false
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `annotations disabled - no @class emitted`() {
        val lua = transpileSource("class Foo", emitAnnotations = false)
        assertFalse(lua.contains("---@class"), "No @class when annotations disabled")
    }

    @Test
    fun `annotations disabled - no @param emitted`() {
        val lua = transpileSource("fun add(a: Int, b: Int): Int = a + b", emitAnnotations = false)
        assertFalse(lua.contains("---@param"), "No @param when annotations disabled")
    }

    @Test
    fun `annotations disabled - no @alias emitted`() {
        val lua = transpileSource("enum class Color { RED, GREEN, BLUE }", emitAnnotations = false)
        assertFalse(lua.contains("---@alias"), "No @alias when annotations disabled")
    }

    @Test
    fun `annotations disabled - class table still emitted`() {
        val lua = transpileSource("class Foo", emitAnnotations = false)
        assertContains(
            lua, """
            Foo = {}
            Foo.__index = Foo
        """.trimIndent().trim()
        )
    }
}
