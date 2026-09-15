package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * String.replace all-occurrences semantics and `_` placeholder parameter uniquification — two silent
 * Kotlin-vs-JS divergences: JS String.replace(str, str) replaces only the FIRST occurrence, and JS
 * rejects duplicate parameter names where Kotlin allows repeated `_` placeholders.
 */
class JsStringAndParamTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-test").toFile()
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

    // --- String.replace → all occurrences -----------------------------------------

    @Test
    fun `string replace emits split-join, not first-only JS replace`() {
        val js = transpileSource("""fun f(s: String) = s.replace(" ", "_")""")
        assertContains(js, """.split(" ").join("_")""")
        assertFalse(js.contains(".replace("), "String.replace must lower to split/join (all occurrences):\n$js")
    }

    @Test
    fun `string replace with expression arguments keeps both argument slots`() {
        val js =
            transpileSource(
                """
                fun f(s: String, from: String, to: String) = s.replace(from, to)
                """.trimIndent(),
            )
        // A non-literal oldValue may be empty at run time, where split/join answers differently from Kotlin, so it
        // goes to the runtime's ktox_replace with both slots and a case-sensitive search.
        assertContains(js, "ktox_replace(s, from, to, false)")
    }

    // --- `_` placeholder parameters -----------------------------------------------

    @Test
    fun `repeated underscore lambda params are uniquified`() {
        val js =
            transpileSource(
                """
                fun listen(cb: (String, Int, Boolean) -> Unit) {}

                fun f() {
                    listen { _, _, _ -> }
                }
                """.trimIndent(),
            )
        assertContains(js, "(_, __1, __2)")
        assertFalse(js.contains("(_, _, _)"), "duplicate `_` params are a JS SyntaxError:\n$js")
    }

    @Test
    fun `mixed named and underscore lambda params keep the names`() {
        val js =
            transpileSource(
                """
                fun listen(cb: (String, Int, Boolean) -> Unit) {}

                fun f() {
                    listen { _, count, _ -> println(count) }
                }
                """.trimIndent(),
            )
        assertContains(js, "(_, count, __2)")
    }

    @Test
    fun `repeated underscore anonymous-function params are uniquified`() {
        val js =
            transpileSource(
                """
                fun listen(cb: (String, Int) -> Unit) {}

                fun f() {
                    listen(
                        fun(
                            _: String,
                            _: Int,
                        ) {},
                    )
                }
                """.trimIndent(),
            )
        assertContains(js, "(_, __1)")
        assertFalse(js.contains("(_, _)"), "duplicate `_` params are a JS SyntaxError:\n$js")
    }
}
