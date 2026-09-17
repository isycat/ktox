package com.isycat.ktox.lua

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
    fun `throw of a stdlib exception lowers to a typed error value`() {
        // There is no lua RuntimeException class to `:new` — the old emission crashed at the
        // throw site. Stdlib exceptions carry their type + supertype chain for catch matching.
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
                error(ktox_exception("RuntimeException", "oops", {Exception = true, Throwable = true}))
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
        // `Exception` is no catch-all: an Error passes it, so the clause asks and anything else is re-raised.
        assertContains(
            lua, """
            function test()
                local __ok, __r = pcall(function()
                    println("try body")
                end)
                local __handled = true
                if not __ok then
                    if ktox_exception_matches(__r, "Exception") then
                        local e = ktox_exception_wrap(__r)
                        println("catch body")
                    else
                        __handled = false
                    end
                end
                if not __ok and not __handled then
                    error(__r, 0)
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
                local __ok, __r = pcall(function()
                    println("try")
                end)
                local __cok, __cr = true, nil
                if not __ok then
                    __cok, __cr = pcall(function()
                        if ktox_exception_matches(__r, "Exception") then
                            local e = ktox_exception_wrap(__r)
                            println("catch")
                        else
                            error(__r, 0)
                        end
                    end)
                end
                println("finally")
                if not __cok then
                    error(__cr, 0)
                end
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
                local __ok, __r = pcall(function()
                    println("try")
                end)
                println("finally")
                if not __ok then
                    error(__r, 0)
                end
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `multiple catch clauses type-match and run first-match-only`() {
        // KTOX-ISSUES #15: the old emission ran BOTH handler bodies in the single error path.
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
                local __ok, __r = pcall(function()
                    println("try")
                end)
                local __handled = true
                if not __ok then
                    if ktox_exception_matches(__r, "IllegalArgumentException") then
                        local e = ktox_exception_wrap(__r)
                        println("illegal")
                    elseif ktox_exception_matches(__r, "Exception") then
                        local e = ktox_exception_wrap(__r)
                        println("general")
                    else
                        __handled = false
                    end
                end
                if not __ok and not __handled then
                    error(__r, 0)
                end
            end
            """.trimIndent().trim()
        )
        assertFalse(lua.contains("-- catch ("), "the old run-all-handlers emission must be gone")
    }
}
