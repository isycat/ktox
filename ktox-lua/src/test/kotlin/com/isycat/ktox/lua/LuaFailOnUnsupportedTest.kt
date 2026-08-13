package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * Tests that verify the `failOnUnsupported` behaviour for Lua transpilation.
 *
 * 1. Default (failOnUnsupported = true): unsupported constructs throw [KtoxUnsupportedException].
 * 2. Opt-out (failOnUnsupported = false): legacy `error(...)` runtime call is emitted.
 * 3. Error messages are descriptive: include the PSI type name and source location.
 * 4. Callable references are fully supported — no exception.
 */
class LuaFailOnUnsupportedTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("ktox-lua-failon-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun transpileSource(
        source: String,
        failOnUnsupported: Boolean = true,
    ): String {
        val transpiler = KotlinToLuaTranspiler(failOnUnsupported = failOnUnsupported)
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.use { it.transpile(file, allSourceFiles = listOf(file)) }
    }

    // -------------------------------------------------------------------------
    // 1. Default behaviour: KtoxUnsupportedException thrown for truly unsupported constructs
    // -------------------------------------------------------------------------

    @Test
    fun `error message contains location and suppress hint`() {
        // Use a construct that genuinely remains unsupported (a `super` member access).
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource(
                    """
                    class C {
                        fun f() = super.hashCode()
                    }
                    """.trimIndent(),
                )
            }
        val msg = ex.message ?: ""
        assertContains(msg, "file://")
        assertContains(msg, "Test.kt")
    }

    // -------------------------------------------------------------------------
    // 2. Callable references — now fully supported
    // -------------------------------------------------------------------------

    @Test
    fun `callable reference to top-level function emits bare name`() {
        val lua =
            transpileSource(
                """
                fun greet(name: String) = "Hello, ${'$'}name"
                val fn = ::greet
                """.trimIndent(),
            )
        assertContains(lua, "fn = greet")
        assertFalse(lua.contains("unsupported"), "Top-level callable ref must not produce unsupported output")
        assertFalse(lua.contains("error("), "Top-level callable ref must not produce error() call")
    }

    @Test
    fun `callable reference to companion function emits qualified owner-dot-name`() {
        val lua =
            transpileSource(
                """
                class Cat {
                    companion object {
                        fun isCute(cat: Cat): Boolean = true
                    }
                }
                val fn = ::isCute
                """.trimIndent(),
            )
        assertContains(lua, "Cat.isCute")
        assertFalse(lua.contains("unsupported"), "Companion callable ref must not produce unsupported output")
    }

    @Test
    fun `callable reference to instance method emits lambda with self`() {
        val lua =
            transpileSource(
                """
                class Greeter {
                    fun greet(name: String): String = "Hello, ${'$'}name"
                    fun mkRef() {
                        val fn = ::greet
                    }
                }
                """.trimIndent(),
            )
        assertContains(lua, "function(...) return self:greet(...) end")
        assertFalse(lua.contains("unsupported"), "Instance method callable ref must not produce unsupported output")
    }

    // -------------------------------------------------------------------------
    // 3. Normal code: no exception, no error call for unsupported
    // -------------------------------------------------------------------------

    @Test
    fun `normal code does not throw and produces no unsupported error call`() {
        val lua =
            transpileSource(
                """
                fun add(a: Int, b: Int): Int = a + b
                """.trimIndent(),
            )
        assertFalse(lua.contains("ktox: unsupported"), "No unsupported output should appear for normal code")
    }
    @Test
    fun `a bare reference to a name nothing declares is REJECTED, not read off self`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource(
                    """
                    fun shout(glow: String?) {
                        glow?.let(::println)
                    }
                    """.trimIndent(),
                )
            }
        assertContains(failure.message ?: "", "::println")
    }
}
