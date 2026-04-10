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
    // 1. Default behaviour: KtoxUnsupportedException thrown
    // -------------------------------------------------------------------------

    @Test
    fun `callable reference expression throws KtoxUnsupportedException by default`() {
        val ex = assertFailsWith<KtoxUnsupportedException> {
            transpileSource(
                """
                fun greet(name: String) = "Hello, ${"$"}name"
                val fn = ::greet
                """.trimIndent(),
            )
        }
        assertContains(ex.message ?: "", "KtCallableReferenceExpression", ignoreCase = true)
    }

    @Test
    fun `error message contains location and suppress hint`() {
        val ex = assertFailsWith<KtoxUnsupportedException> {
            transpileSource(
                """
                fun greet(name: String) = "Hello, ${"$"}name"
                val fn = ::greet
                """.trimIndent(),
            )
        }
        val msg = ex.message ?: ""
        assertContains(msg, "file://")
        assertContains(msg, "Test.kt")
        assertContains(msg, "failOnUnsupported.set(false)")
    }

    // -------------------------------------------------------------------------
    // 2. Opt-out: legacy runtime error call emitted instead
    // -------------------------------------------------------------------------

    @Test
    fun `callable reference with failOnUnsupported=false emits runtime error call`() {
        val lua = transpileSource(
            """
            fun greet(name: String) = "Hello, ${"$"}name"
            val fn = ::greet
            """.trimIndent(),
            failOnUnsupported = false,
        )
        assertContains(lua, "error(\"ktox: unsupported expression (KtCallableReferenceExpression)")
        assertFalse(lua.contains("failOnUnsupported"), "Legacy output must not mention the config flag")
    }

    // -------------------------------------------------------------------------
    // 3. Normal code: no exception, no error call for unsupported
    // -------------------------------------------------------------------------

    @Test
    fun `normal code does not throw and produces no unsupported error call`() {
        val lua = transpileSource(
            """
            fun add(a: Int, b: Int): Int = a + b
            """.trimIndent(),
        )
        assertFalse(lua.contains("ktox: unsupported"), "No unsupported output should appear for normal code")
    }
}
