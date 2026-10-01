package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The SHAPE of an exhaustive `when` a function answers (2026-10-01): core writes the throw Kotlin's expression form
 * makes where no entry matches as the `else`, and statementizes the when with it
 * ([KtoxLoweringPass.statementizeValueControlFlow]). What JS renders then is the if/else chain returning from each
 * branch, no function called in place, and the fallback stays LOUD (#150). The conformance corpus (exhaustivewhen/)
 * says the rewrite ANSWERS right; this says it happened.
 */
class JsAnsweredWhenShapeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-answered-when").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    @Test
    fun `an answered when with no else returns from its branches and throws from a written else`() {
        val js =
            transpile(
                """
                enum class Weather { SUN, RAIN }
                class Move {
                    fun heal(w: Weather): Int =
                        when (w) {
                            Weather.SUN -> 3
                            Weather.RAIN -> 1
                        }
                }
                """,
            )
        assertFalse("(() => {" in js || "(function()" in js, "no function called in place:\n$js")
        assertTrue("return 3;" in js && "return 1;" in js, "the when's branches return:\n$js")
        assertTrue("NoWhenBranchMatchedException" in js && "NoWhenBranchMatched: " in js, "the loud else:\n$js")
    }
}
