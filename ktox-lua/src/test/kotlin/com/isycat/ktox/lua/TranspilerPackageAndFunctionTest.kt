package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TranspilerPackageAndFunctionTest {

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

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    private fun transpileSource(source: String, rootNamespace: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, rootNamespace = rootNamespace, allSourceFiles = listOf(file))
    }

    @Test
    fun `package declaration emitted as comment`() {
        val lua = transpileSource(
            """
            package com.example
            """.trimIndent()
        )
        assertContains(lua, "-- package: com.example")
    }

    @Test
    fun `simple top-level function`() {
        val lua = transpileSource(
            """
            fun greet(name: String): String {
                return "Hello, " + name
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function greet(name)
                return "Hello, " .. name
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `top-level function with expression body`() {
        val lua = transpileSource(
            """
            fun add(a: Int, b: Int) = a + b
            """.trimIndent()
        )
        assertContains(
            lua, """
            function add(a, b)
                return ktox_wrap32(a + b)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `NativeName on top-level function uses native name`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.TranspileBehavior
            @NativeName("AddNewModifier", TranspileBehavior.NORMAL)
            fun addNewModifier() {}
            """.trimIndent()
        )
        assertContains(
            lua, """
            function AddNewModifier()
            end
        """.trimIndent().trim()
        )
        assertFalse(lua.contains("function addNewModifier"))
    }

    @Test
    fun `top-level property`() {
        val lua = transpileSource(
            """
            val VERSION = 42
            """.trimIndent()
        )
        assertContains(lua, "VERSION = 42")
    }

    @Test
    fun `main function emitted as local with trailing call`() {
        val lua = transpileSource(
            """
            fun main() {
                print("Hello World")
            }
            """.trimIndent()
        ).trim()
        
        val expectedMainDefinition = "local function main()"
        val expectedMainCall = "main()"
        
        assertContains(lua, expectedMainDefinition)
        assertTrue(lua.endsWith(expectedMainCall), "Output should end with 'main()', but was:\n$lua")
        assertContains(lua, "-- Auto-generated call to main function")
        
        // Ensure main() call is not just part of the definition
        val occurrences = lua.split(expectedMainCall).size - 1
        assertTrue(occurrences >= 2, "Should contain 'main()' at least twice (definition and call), but found $occurrences")
    }

    @Test
    fun `nested function inside top-level function emitted as local function`() {
        val lua = transpileSource(
            """
            fun outer() {
                fun inner(x: Int): Int {
                    return x + 1
                }
                inner(42)
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function outer()
                ---@param x number
                ---@return number
                local function inner(x)
                    return ktox_wrap32(x + 1)
                end

                inner(42)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `nested function with expression body emitted as local function`() {
        val lua = transpileSource(
            """
            fun outer() {
                fun double(x: Int) = x * 2
                double(5)
            }
            """.trimIndent()
        )
        // `double` is a C++ word: a local function renames for every target's reserved words, as a local does.
        assertContains(
            lua, """
            function outer()
                ---@param x number
                local function double_(x)
                    return ktox_imul(x, 2)
                end

                double_(5)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `nested class inside function is generated`() {
        val lua = transpileSource(
            """
            fun outer() {
                data class Point(val x: Int, val y: Int)
                val p = Point(1, 2)
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function outer()
                ---@class Point
                ---@field x number
                ---@field y number
                Point = {}
                Point.__index = Point

                function Point:new(x, y)
                    local self = setmetatable({}, Point)
                    self.x = x
                    self.y = y
                    return self
                end

                function Point:equals(other)
                    if type(other) ~= "table" then return false end
                    local __mt = getmetatable(other)
                    if __mt ~= nil and __mt ~= Point and not (type(__mt) == "table" and __mt.__index == Point) then return false end
                    return self.x == other.x and self.y == other.y
                end
                Point.__eq = function(a, b) return a:equals(b) end
                function Point:toString()
                    return "Point(" .. "x=" .. ktox_tostring(self.x) .. ", " .. "y=" .. ktox_tostring(self.y) .. ")"
                end
                Point.__tostring = function(a) return a:toString() end
                function Point:copy(x, y)
                    if x == nil then x = self.x end
                    if y == nil then y = self.y end
                    return Point:new(x, y)
                end
                function Point:hashCode()
                    local h = ktox_hashCode(self.x)
                    h = ktox_wrap32(ktox_imul(h, 31) + ktox_hashCode(self.y))
                    return h
                end
                function Point:component1()
                    return self.x
                end
                function Point:component2()
                    return self.y
                end
                Point.__ktox_eq = function(a, b)
                    if a == b then return true end
                    if a == nil or b == nil then return false end
                    if type(a) ~= "table" or type(b) ~= "table" then return a ~= a and b ~= b end
                    if type(a.equals) == "function" then return a.equals(a, b) == true end
                    if type(Point.equals) == "function" then return Point.equals(a, b) == true end
                    return Point.__ktox_deep(a, b)
                end
                Point.__ktox_deep = function(a, b)
                    if a == b then return true end
                    if a == nil or b == nil then return false end
                    if type(a) ~= "table" or type(b) ~= "table" then return a ~= a and b ~= b end
                    if type(a.equals) == "function" then return a.equals(a, b) == true end
                    if getmetatable(a) ~= nil or getmetatable(b) ~= nil then return false end
                    local count = 0
                    for k, v in pairs(a) do
                        count = count + 1
                        if not Point.__ktox_deep(v, b[k]) then return false end
                    end
                    for _ in pairs(b) do count = count - 1 end
                    return count == 0
                end
                Point.__ktox_class_name = "Point"

                local p = Point:new(1, 2)
            end
        """.trimIndent().trim()
        )
        // A data class emits its structural comparer wherever it is declared, nested included — `==`
        // lowers to `Point.__ktox_eq(...)`, so a nested declaration that skipped it would emit a call
        // to a nil field (#248). A FREE function on the class table, never a method: the values it is
        // handed may have no metatable at all.
        assertFalse(
            lua.contains("function Point:__ktox_eq"),
            "the comparer must not be a method — a bare record cannot dispatch one:\n$lua",
        )
    }

    @Test
    fun `triply nested function is generated at each level`() {
        val lua = transpileSource(
            """
            fun outer() {
                fun middle(x: Int): Int {
                    fun innermost(y: Int): Int {
                        return y * 2
                    }
                    return innermost(x) + 1
                }
                middle(10)
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function outer()
                ---@param x number
                ---@return number
                local function middle(x)
                    ---@param y number
                    ---@return number
                    local function innermost(y)
                        return ktox_imul(y, 2)
                    end

                    return ktox_wrap32(innermost(x) + 1)
                end

                middle(10)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `unsigned integer types map to number in Lua annotations`() {
        val lua = transpileSource(
            """
            fun foo(a: UInt, b: ULong, c: UShort, d: UByte) {}
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            function foo(a, b, c, d)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `unsigned integer literals have suffix stripped`() {
        val lua = transpileSource(
            """
            fun foo() {
                val a = 42u
                val b = 100uL
                val c = 255U
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            function foo()
                local a = 42
                local b = 100
                local c = 255
            end
            """.trimIndent(),
        )
    }
}
