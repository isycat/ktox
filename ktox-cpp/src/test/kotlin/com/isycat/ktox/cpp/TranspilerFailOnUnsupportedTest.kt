package com.isycat.ktox.cpp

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
 * Tests that verify the `failOnUnsupported` behaviour introduced to replace the
 * silent `/* unsupported: … */` comment output with explicit build errors.
 *
 * 1. Default (failOnUnsupported = true): unsupported constructs throw [KtoxUnsupportedException].
 * 2. Opt-out (failOnUnsupported = false): legacy `/* unsupported: … */` comment is emitted.
 * 3. Error messages are descriptive: include the PSI type name and source location.
 */
class TranspilerFailOnUnsupportedTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("ktox-cpp-failon-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun transpileSource(
        source: String,
        failOnUnsupported: Boolean = true,
    ): String {
        val transpiler = KotlinToCppTranspiler(failOnUnsupported = failOnUnsupported)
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
    // 2. Opt-out: legacy comment emitted instead
    // -------------------------------------------------------------------------

    @Test
    fun `callable reference with failOnUnsupported=false emits comment`() {
        val cpp = transpileSource(
            """
            fun greet(name: String) = "Hello, ${"$"}name"
            val fn = ::greet
            """.trimIndent(),
            failOnUnsupported = false,
        )
        assertContains(cpp, "/* unsupported: KtCallableReferenceExpression */")
        assertFalse(cpp.contains("failOnUnsupported"), "Legacy output must not mention the config flag")
    }

    // -------------------------------------------------------------------------
    // 3. Normal code: no exception, no comment
    // -------------------------------------------------------------------------

    @Test
    fun `normal code does not throw and produces no unsupported comment`() {
        val cpp = transpileSource(
            """
            fun add(a: Int, b: Int): Int = a + b
            """.trimIndent(),
        )
        assertFalse(cpp.contains("unsupported"), "No unsupported output should appear for normal code")
    }
}
