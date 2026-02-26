package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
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
        return transpiler.transpile(file)
    }

    @Test
    fun `throw transpiles to error()`() {
        val lua = transpileSource(
            """
            fun test() {
                throw RuntimeException("oops")
            }
            """.trimIndent()
        )
        assertContains(lua, "error(")
    }

    @Test
    fun `try-catch with single catch uses pcall`() {
        val lua = transpileSource(
            """
            fun test() {
                try {
                    println("try")
                } catch (e: Exception) {
                    println("catch")
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "pcall(function()")
        assertContains(lua, "local e = __err")
        assertContains(lua, "if not __ok then")
        assertFalse(lua.contains("-- try"), "old comment-based try should not be present")
    }

    @Test
    fun `try-catch body and handler are emitted`() {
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
        assertContains(lua, """println("try body")""")
        assertContains(lua, """println("catch body")""")
    }

    @Test
    fun `try-finally without catch runs finally and re-throws`() {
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
        assertContains(lua, "pcall(function()")
        assertContains(lua, """println("finally")""")
        assertContains(lua, "error(__err")
    }

    @Test
    fun `try-catch-finally emits all three sections`() {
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
        assertContains(lua, "pcall(function()")
        assertContains(lua, "local e = __err")
        assertContains(lua, """println("try")""")
        assertContains(lua, """println("catch")""")
        assertContains(lua, """println("finally")""")
    }

    @Test
    fun `multiple catch clauses are emitted with comments`() {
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
        assertContains(lua, "pcall(function()")
        assertContains(lua, "-- catch (IllegalArgumentException)")
        assertContains(lua, "-- catch (Exception)")
    }
}
