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
                return a + b
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `NativeName on top-level function uses native name`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            @NativeName("AddNewModifier")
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
        assertContains(lua, "local function inner(x)")
        assertContains(lua, "return x + 1")
        assertContains(lua, "inner(42)")
        assertFalse(lua.contains("error(\"ktox:"), "must not emit unsupported-expression error for nested function")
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
        assertContains(lua, "local function double(x)")
        assertContains(lua, "return x * 2")
        assertFalse(lua.contains("error(\"ktox:"), "must not emit unsupported-expression error for nested function")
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
        assertContains(lua, "Point = {}")
        assertContains(lua, "Point:new(1, 2)")
        assertFalse(lua.contains("error(\"ktox:"), "must not emit unsupported-expression error for nested class")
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
        assertContains(lua, "local function middle(x)")
        assertContains(lua, "local function innermost(y)")
        assertContains(lua, "return y * 2")
        assertContains(lua, "return innermost(x) + 1")
        assertContains(lua, "middle(10)")
        assertFalse(lua.contains("error(\"ktox:"), "must not emit unsupported-expression error for triply nested functions")
    }
}
