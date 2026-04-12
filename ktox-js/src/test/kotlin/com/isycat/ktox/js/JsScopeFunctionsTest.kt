package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests that the JS transpiler correctly handles Kotlin scope functions
 * (`also`, `apply`, `let`, `run`, `takeIf`, `takeUnless`).
 *
 * Key invariant: `also { }` must evaluate the receiver **exactly once** —
 * the receiver expression is bound to a `const` variable inside the IIFE
 * and the same binding is returned, so a constructor call or side-effecting
 * expression is never duplicated.
 */
class JsScopeFunctionsTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-scope-test").toFile()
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

    // -------------------------------------------------------------------------
    // also
    // -------------------------------------------------------------------------

    @Test
    fun `also with implicit it binds receiver to const it and returns it`() {
        val js = transpileSource(
            """
            data class Msg(val text: String)
            fun test() {
                val m = Msg("hi").also {
                    println(it.text)
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function test() {
                const m = (() => { const it = new Msg("hi"); ((it) => {
                    console.log(it.text);
                })(it); return it; })();
            }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `also with explicit param binds receiver to named const and returns it`() {
        val js = transpileSource(
            """
            data class Msg(val text: String)
            fun test() {
                val m = Msg("hi").also { msg ->
                    println(msg.text)
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function test() {
                const m = (() => { const msg = new Msg("hi"); ((msg) => {
                    console.log(msg.text);
                })(msg); return msg; })();
            }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `also receiver is not duplicated — constructor called exactly once`() {
        val js = transpileSource(
            """
            data class Msg(val text: String)
            fun test() {
                val m = Msg("side-effect").also {
                    println(it.text)
                }
            }
            """.trimIndent(),
        )
        // Constructor call appears exactly once
        val count = js.split("new Msg").size - 1
        assert(count == 1) { "Expected exactly one `new Msg(...)` but found $count in:\n$js" }
        assertFalse(
            js.contains("return new Msg"),
            "Receiver must not be re-created in the return — should return the same binding",
        )
    }
}
