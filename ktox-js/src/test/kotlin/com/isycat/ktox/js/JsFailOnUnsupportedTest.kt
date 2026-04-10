package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests that verify the `failOnUnsupported` behaviour for JS transpilation.
 *
 * 1. Callable references are now fully supported — no exception or comment.
 * 2. Normal code: no exception, no comment.
 */
class JsFailOnUnsupportedTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("ktox-js-failon-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun transpileSource(
        source: String,
        failOnUnsupported: Boolean = true,
    ): String {
        val transpiler = KotlinToJsTranspiler(failOnUnsupported = failOnUnsupported)
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.use { it.transpile(file, allSourceFiles = listOf(file)) }
    }

    // -------------------------------------------------------------------------
    // 1. Callable references are now supported
    // -------------------------------------------------------------------------

    @Test
    fun `callable reference to top-level function emits bare function name`() {
        val js = transpileSource(
            """
            fun greet(name: String) = "Hello, ${"$"}name"
            val fn = ::greet
            """.trimIndent(),
        )
        assertContains(js, "greet")
        assertFalse(js.contains("unsupported"), "Callable reference must not produce unsupported output")
    }

    // -------------------------------------------------------------------------
    // 2. Normal code: no exception, no comment
    // -------------------------------------------------------------------------

    @Test
    fun `normal code does not throw and produces no unsupported comment`() {
        val js = transpileSource(
            """
            fun add(a: Int, b: Int): Int = a + b
            """.trimIndent(),
        )
        assertFalse(js.contains("unsupported"), "No unsupported output should appear for normal code")
    }
}
