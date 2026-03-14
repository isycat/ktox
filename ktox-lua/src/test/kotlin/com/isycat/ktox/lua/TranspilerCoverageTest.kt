package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for newly covered Lua transpiler features:
 *  1. Default parameter values → `if x == nil then x = <default> end`
 *  2. `vararg` parameters → `...` with `local items = {...}`
 */
class TranspilerCoverageTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-coverage-test").toFile()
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
    // Default parameter values
    // -------------------------------------------------------------------------

    @Test
    fun `default string parameter emits nil guard with default value`() {
        val lua = transpileSource(
            """
            fun greet(name: String = "World"): String {
                return "Hello, ${'$'}name!"
            }
            """.trimIndent(),
        )
        assertContains(lua, """if name == nil then name = "World" end""")
    }

    @Test
    fun `default integer parameter emits nil guard`() {
        val lua = transpileSource(
            """
            fun add(a: Int, b: Int = 0): Int {
                return a + b
            }
            """.trimIndent(),
        )
        assertContains(lua, "if b == nil then b = 0 end")
    }

    @Test
    fun `function with no defaults does not emit nil guards`() {
        val lua = transpileSource(
            """
            fun multiply(a: Int, b: Int): Int = a * b
            """.trimIndent(),
        )
        assertFalse(lua.contains("if a == nil"), "non-default param must not emit nil guard")
        assertFalse(lua.contains("if b == nil"), "non-default param must not emit nil guard")
    }

    @Test
    fun `default param in expression body function emits nil guard`() {
        val lua = transpileSource(
            """
            fun triple(n: Int = 1): Int = n * 3
            """.trimIndent(),
        )
        assertContains(lua, "if n == nil then n = 1 end")
    }

    // -------------------------------------------------------------------------
    // vararg parameters
    // -------------------------------------------------------------------------

    @Test
    fun `vararg parameter emits dot-dot-dot in function signature`() {
        val lua = transpileSource(
            """
            fun sum(vararg items: Int): Int {
                return 0
            }
            """.trimIndent(),
        )
        assertContains(lua, "function sum(...)")
    }

    @Test
    fun `vararg parameter body emits local alias table`() {
        val lua = transpileSource(
            """
            fun sum(vararg items: Int): Int {
                return 0
            }
            """.trimIndent(),
        )
        assertContains(lua, "local items = {...}")
    }

    @Test
    fun `vararg with leading params emits both params and vararg`() {
        val lua = transpileSource(
            """
            fun join(sep: String, vararg parts: String): String {
                return sep
            }
            """.trimIndent(),
        )
        assertContains(lua, "function join(sep, ...)")
        assertContains(lua, "local parts = {...}")
    }
}
