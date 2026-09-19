package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #24, JS faces: a deferred `val x: T` (no initializer) emitted `const x;`
 * (SyntaxError — const requires an initializer); a Float literal's `f` suffix leaked into
 * default-parameter position (`delay = 0.03f`); `!!` inside a super-call argument emitted
 * verbatim (`super(source!!)`).
 */
class JsIssue24FacesTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-issue24-test").toFile()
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
    fun `deferred val without initializer emits let`() {
        val js =
            transpileSource(
                """
                fun pick(flag: Boolean): Int {
                    val x: Int
                    if (flag) {
                        x = 1
                    } else {
                        x = 2
                    }
                    return x
                }
                """,
            )
        assertTrue(!js.contains("const x;"), "a deferred val must not emit `const x;` (SyntaxError):\n$js")
        assertTrue(js.contains("let x;"), "a deferred val must emit `let x;`:\n$js")
    }

    @Test
    fun `float literal suffix does not leak into default parameters`() {
        val js =
            transpileSource(
                """
                fun schedule(delay: Float = 0.03f): Float {
                    return delay
                }
                """,
            )
        assertTrue(!js.contains("0.03f"), "the Kotlin `f` suffix must not survive into JS:\n$js")
        // The value a JS number holds is the Float's own: `0.03f` is 0.029999999329447746, and the double named
        // `0.03` is a different number that a comparison would answer false to (JsFloatPrecisionTest).
        assertTrue(js.contains("0.029999999329447746"), "the numeric default must survive:\n$js")
    }

    @Test
    fun `not-null assertion inside a super-call argument is lowered, not leaked`() {
        val js =
            transpileSource(
                """
                open class BaseView(val id: String)

                class SubView(source: String?) : BaseView(source!!)
                """,
            )
        // #24's contract holds — the raw `!!` operator text never survives. Since #226 the
        // assertion is LOWERED rather than erased: the super argument arrives wrapped in the
        // throwing null check, which is Kotlin's actual contract for `source!!`.
        assertTrue(!js.contains("!!"), "Kotlin `!!` must never survive into JS:\n$js")
        assertTrue(
            js.contains("super(") && js.contains("non-null assertion failed"),
            "the super argument must carry the throwing null check:\n$js",
        )
    }
}
