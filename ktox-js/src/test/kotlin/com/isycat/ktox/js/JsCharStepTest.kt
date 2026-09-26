package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A Char's `++`/`--` is the next or previous character, EXECUTED on V8.
 *
 * The twin of LuaCharStepTest, and the silent half: a Char is a one-character string here, and JS's own `c++` on
 * one is NaN - no error, and every later use of `c` was wrong. Core names the step (CHAR_ARITHMETIC inc/dec) beside
 * the binary kinds it already had, and the step is spelled as the byte arithmetic `c + 1` already was; a step whose
 * value is read answers the old or new character, the old one bound first since a character cannot be stepped
 * back from a string.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class JsCharStepTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-char-step").toFile()

    private fun probeFile(source: String): String {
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
        return if (result.exitCode == 0) result.output.trim() else "!! ${result.output}"
    }

    @Test
    fun `a char steps, computes and ranges as Kotlin does`() {
        var c = 'a'
        c++
        val d = c + 1
        val e = 'z' - 'a'
        val range = ('a'..'e').joinToString("")
        var f = 'm'
        val old = f++
        val new = --f
        var g = 'q'
        g--
        val code = c.code
        var walked = ""
        for (k in 'a'..'c') walked += k
        assertEquals(
            "$c|$d|$e|$range|$old|$f|$new|$g|$code|$walked|${c == 'b'}",
            probeFile(
                """
                fun probe(): String {
                    var c = 'a'
                    c++
                    val d = c + 1
                    val e = 'z' - 'a'
                    val range = ('a'..'e').joinToString("")
                    var f = 'm'
                    val old = f++
                    val new = --f
                    var g = 'q'
                    g--
                    val code = c.code
                    var walked = ""
                    for (k in 'a'..'c') walked += k
                    return "${'$'}c|${'$'}d|${'$'}e|${'$'}range|${'$'}old|${'$'}f|${'$'}new|${'$'}g|${'$'}code|${'$'}walked|${'$'}{c == 'b'}"
                }
                """,
            ),
        )
    }
}
