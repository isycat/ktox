package com.isycat.ktox.js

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
 * Tests that verify the `failOnUnsupported` behaviour for JS transpilation.
 *
 * 1. Default (failOnUnsupported = true): unsupported constructs throw [KtoxUnsupportedException].
 * 2. Opt-out (failOnUnsupported = false): legacy `/* unsupported: … */` comment is emitted.
 * 3. Error messages are descriptive: include the PSI type name and source location.
 * 4. Callable references are fully supported — no exception.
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
    // 1. Default behaviour: KtoxUnsupportedException thrown for truly unsupported constructs
    // -------------------------------------------------------------------------

    @Test
    fun `error message contains location and suppress hint`() {
        // A refusal by design: a dotted `@NativeName` flattens a nested native path. Valid Kotlin makes
        // no lasting specimen — every earlier one (`Foo::class`, a `try` used as a value) became supported.
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource(
                    """
                    import com.isycat.ktox.annotations.NativeName

                    class Widget {
                        @NativeName("style.clip")
                        var styleClip: String = ""
                    }

                    fun sweep(w: Widget, v: String) {
                        w.styleClip = v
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
        val js =
            transpileSource(
                """
                fun greet(name: String) = "Hello, ${'$'}name"
                val fn = ::greet
                """.trimIndent(),
            )
        assertContains(
            js,
            """
            const fn = greet;
            """.trimIndent().trim(),
        )
        assertFalse(js.contains("unsupported"), "Top-level callable ref must not produce unsupported output")
    }

    @Test
    fun `callable reference to companion function emits qualified owner-dot-name`() {
        val js =
            transpileSource(
                """
                class Cat {
                    companion object {
                        fun isCute(cat: Cat): Boolean = true
                    }
                }
                val fn = Cat.Companion::isCute
                """.trimIndent(),
            )
        assertContains(js, "Cat.isCute")
        assertFalse(js.contains("unsupported"), "Companion callable ref must not produce unsupported output")
    }

    @Test
    fun `callable reference to instance method emits lambda with this`() {
        val js =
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
        assertContains(js, "(..._args) => this.greet(..._args)")
        assertFalse(js.contains("unsupported"), "Instance method callable ref must not produce unsupported output")
    }

    // -------------------------------------------------------------------------
    // 3. Normal code: no exception, no comment
    // -------------------------------------------------------------------------

    @Test
    fun `normal code does not throw and produces no unsupported comment`() {
        val js =
            transpileSource(
                """
                fun add(a: Int, b: Int): Int = a + b
                """.trimIndent(),
            )
        assertFalse(js.contains("unsupported"), "No unsupported output should appear for normal code")
    }
    @Test
    fun `a bare reference to a name nothing declares is REJECTED, not read off this`() {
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
