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
    fun `also with implicit it hands the lambda its receiver and returns it`() {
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
                const m = (() => { const __ktox_receiver = new Msg("hi"); ((it) => {
                    console.log(it.text);
                })(__ktox_receiver); return __ktox_receiver; })();
            }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `also with an explicit parameter hands the lambda its receiver and returns it`() {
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
                const m = (() => { const __ktox_receiver = new Msg("hi"); ((msg) => {
                    console.log(msg.text);
                })(__ktox_receiver); return __ktox_receiver; })();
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
        // Scoped to the CALL SITE. The whole-file count was correct only while a data class emitted
        // nothing of its own: `Msg`'s synthesized `copy()` legitimately contains a `new Msg(...)` of
        // its own (#248), so counting file-wide now measures the class, not the `also` lowering. The
        // claim under test — the receiver is constructed once and the return re-uses the binding — is
        // a claim about `test()`.
        val body = js.substringAfter("function test() {").substringBefore("\n}")
        val count = body.split("new Msg").size - 1
        assert(count == 1) { "Expected exactly one `new Msg(...)` in test() but found $count in:\n$js" }
        assertFalse(
            body.contains("return new Msg"),
            "Receiver must not be re-created in the return — should return the same binding",
        )
        // The assertion the count was standing in for: the return names the BINDING. Without this,
        // any lowering that re-created the receiver under a different spelling would still pass.
        assertContains(body, "return __ktox_receiver; })()", false, "the also returns the bound receiver: $js")
        // And the other `new Msg` is the data class's own copy(), not a second construction here.
        assertContains(js, "return new Msg(text);", message = "copy() rebuilds the record: $js")
    }
}
