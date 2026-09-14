package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #15 + #17 + #18: the lua try/catch lowering.
 * - #17: `return x` inside try returned from the pcall CLOSURE only — the enclosing function
 *   silently fell through. Direct returns now wrap in a marker table and re-raise.
 * - #15: multiple catch clauses ran BOTH handler bodies. Clauses now type-match first-match-only
 *   via ktox_exception_matches, with unmatched errors re-raised.
 * - #18: expression-position try was rejected; it now lowers to a pcall IIFE.
 */
class TryCatchSemanticsTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-trycatch-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `return inside try propagates out of the enclosing function`() {
        val lua =
            transpileSource(
                """
                fun risky(): Int = 1

                fun a(): Int {
                    try {
                        return risky()
                    } catch (e: Exception) {
                        print("boom")
                    }
                    return 2
                }
                """,
            )
        assertTrue(lua.contains("return {risky()}"), "the direct return wraps in a marker table:\n$lua")
        assertTrue(lua.contains("if __ok and __r ~= nil then"), "the epilogue re-raises the return:\n$lua")
        assertTrue(lua.contains("return __r[1]"), "the epilogue returns the carried value:\n$lua")
    }

    @Test
    fun `multiple catch clauses type-match first-match-only`() {
        val lua =
            transpileSource(
                """
                fun risky(): Int = 1

                fun c() {
                    try {
                        risky()
                    } catch (e: IllegalStateException) {
                        print("ise")
                    } catch (e: Exception) {
                        print("ex")
                    }
                }
                """,
            )
        assertContains(lua, "if ktox_exception_matches(__r, \"IllegalStateException\") then")
        // Trailing catch-all becomes the else branch — clauses are mutually exclusive.
        assertContains(lua, "else")
        assertFalse(
            lua.contains("-- catch ("),
            "the old run-all-handlers emission must be gone:\n$lua",
        )
    }

    @Test
    fun `single specific-typed catch rethrows unmatched errors after finally`() {
        val lua =
            transpileSource(
                """
                fun risky(): Int = 1

                fun c() {
                    try {
                        risky()
                    } catch (e: IllegalStateException) {
                        print("ise")
                    } finally {
                        print("cleanup")
                    }
                }
                """,
            )
        // With a finally, the clauses run in a pcall closure of their own: an unmatched error is raised
        // again inside it and leaves through `__cok`/`__cr`, after finally.
        assertContains(lua, "__cok, __cr = pcall(function()")
        assertContains(lua, "error(__r, 0)")
        val finallyIdx = lua.indexOf("print(\"cleanup\")")
        val rethrowIdx = lua.indexOf("if not __cok then")
        assertTrue(finallyIdx in 1 until rethrowIdx, "finally must run before the rethrow:\n$lua")
    }

    @Test
    fun `expression-position try yields the body or handler value`() {
        val lua =
            transpileSource(
                """
                fun risky(): Int = 1

                fun b(): Int {
                    val x = try { risky() } catch (e: Exception) { -1 }
                    return x
                }
                """,
            )
        assertContains(lua, "local __ok, __r = pcall(function()")
        assertContains(lua, "return {risky()}")
        assertContains(lua, "return __r[1]")
        assertContains(lua, "return -1")
    }

    @Test
    fun `stdlib exception throw lowers to a typed error value`() {
        val lua =
            transpileSource(
                """
                fun d() {
                    throw IllegalStateException("bad")
                }
                """,
            )
        assertContains(
            lua,
            "error(ktox_exception(\"IllegalStateException\", \"bad\", " +
                "{RuntimeException = true, Exception = true, Throwable = true}))",
        )
        assertFalse(lua.contains(":new"), "no nil-class ctor at the throw site:\n$lua")
    }
}
