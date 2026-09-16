package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `equals(other, ignoreCase)` with a null receiver or a null argument, transpiled and EXECUTED on V8 against what the
 * real Kotlin stdlib answers in this JVM. Kotlin's `String?.equals` answers true for null against null and false for
 * null against a string, whatever ignoreCase says. The case-blind lowering lowercased both operands first, which
 * threw a TypeError on either null — and in panorama a TypeError abandons the rest of the script.
 */
class JsStringEqualsNullTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-string-equals-null").toFile()

    private fun runProbe(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val script = "\"use strict\";\n" + KtoxJsRuntime.all + "\n" + js + "\nconsole.log(String(probe()));\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "V8 failed:\n${result.output}\n\n$js")
        return result.output.trim()
    }

    @Test
    fun `equals with a null operand answers what Kotlin answers`() {
        assertEquals(kotlinAnswer(), runProbe(PROBE_SOURCE))
    }

    /** The probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnswer(): String {
        val on = true
        val off = false
        val none: String? = null
        val upper: String? = "A"
        return listOf(
            none.equals(null, ignoreCase = true),
            none.equals("a", ignoreCase = true),
            "a".equals(null, ignoreCase = true),
            upper.equals("a", ignoreCase = true),
            none.equals(null, ignoreCase = on),
            none.equals("a", ignoreCase = on),
            "a".equals(none, ignoreCase = on),
            none.equals(null, ignoreCase = off),
            "a".equals(none, ignoreCase = off),
            upper.equals(none, ignoreCase = false),
        ).joinToString("|")
    }

    private companion object {
        const val PROBE_SOURCE = """
            fun probe(): String {
                val on = true
                val off = false
                val none: String? = null
                val upper: String? = "A"
                return listOf(
                    none.equals(null, ignoreCase = true),
                    none.equals("a", ignoreCase = true),
                    "a".equals(null, ignoreCase = true),
                    upper.equals("a", ignoreCase = true),
                    none.equals(null, ignoreCase = on),
                    none.equals("a", ignoreCase = on),
                    "a".equals(none, ignoreCase = on),
                    none.equals(null, ignoreCase = off),
                    "a".equals(none, ignoreCase = off),
                    upper.equals(none, ignoreCase = false),
                ).joinToString("|")
            }
            """
    }
}
