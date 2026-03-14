package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerExceptionTest {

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

    @Test
    fun `throw transpiles to Lua error() call`() {
        val lua = transpileSource(
            """
            fun test() {
                throw RuntimeException("oops")
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test()
                error(RuntimeException:new("oops"))
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `try-catch transpiles to pcall with if-not-ok handler`() {
        val lua = transpileSource(
            """
            fun test() {
                try {
                    println("try body")
                } catch (e: Exception) {
                    println("catch body")
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test()
                local __ok, __err = pcall(function()
                    println("try body")
                end)
                if not __ok then
                    local e = __err
                    println("catch body")
                end
            end
            """.trimIndent().trim()
        )
        assertFalse(lua.contains("-- try"), "old comment-based try stub must not appear")
    }

    @Test
    fun `try-catch-finally transpiles to pcall with handler then finally block`() {
        val lua = transpileSource(
            """
            fun test() {
                try {
                    println("try")
                } catch (e: Exception) {
                    println("catch")
                } finally {
                    println("finally")
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test()
                local __ok, __err = pcall(function()
                    println("try")
                end)
                if not __ok then
                    local e = __err
                    println("catch")
                end
                println("finally")
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `try-finally without catch runs cleanup then re-throws`() {
        val lua = transpileSource(
            """
            fun test() {
                try {
                    println("try")
                } finally {
                    println("finally")
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test()
                local __ok, __err = pcall(function()
                    println("try")
                end)
                println("finally")
                if not __ok then
                    error(__err, 0)
                end
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `multiple catch clauses emit type comments and each handler in order`() {
        val lua = transpileSource(
            """
            fun test() {
                try {
                    println("try")
                } catch (e: IllegalArgumentException) {
                    println("illegal")
                } catch (e: Exception) {
                    println("general")
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test()
                local __ok, __err = pcall(function()
                    println("try")
                end)
                if not __ok then
                    -- catch (IllegalArgumentException)
                    local e = __err
                    println("illegal")
                    -- catch (Exception)
                    local e = __err
                    println("general")
                end
            end
            """.trimIndent().trim()
        )
    }
}
