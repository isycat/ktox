package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `Char + String` is Kotlin's String plus, EXECUTED on V8, while `Char + Int`, `Char - Int` and `Char - Char` stay
 * Char arithmetic.
 *
 * Core classified every `+` with a Char on the left as Char arithmetic, so `'a' + "bc"` became a character code plus a
 * string and printed a replacement character, silently.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
class JsCharPlusStringTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-char-plus-string").toFile()

    private fun runProbe(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val result =
            V8TestEngine.run(
                listOf(
                    "\"use strict\";",
                    "var $ = { Msg: function () {} };",
                    KtoxJsRuntime.all,
                    js,
                    "console.log(String(probe()));",
                    "",
                ).joinToString(System.lineSeparator()),
            )
        return if (result.exitCode == 0) result.output.trim() else "!! ${result.output} // $js"
    }

    @Test
    fun `a Char plus a String is the String`() {
        val c = 'a'
        val s = "bc"
        assertEquals(c + s, runProbe("fun probe(): String {\n    val c = 'a'\n    val s = \"bc\"\n    return c + s\n}\n"))
    }

    @Test
    fun `Char arithmetic stays arithmetic`() {
        val c = 'c'
        assertEquals(
            "" + (c + 1) + (c - 1) + (c - 'a'),
            runProbe("fun probe(): String {\n    val c = 'c'\n    return \"\" + (c + 1) + (c - 1) + (c - 'a')\n}\n"),
        )
    }
}
