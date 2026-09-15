package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An ignoreCase held in a variable, transpiled and EXECUTED on V8 against what the real Kotlin stdlib answers in this
 * JVM, for every String member that takes one. The flag's value is only known at run time: a lowering that decides
 * case-blindness from the argument's spelling took any flag that was not the literal `false` as true, and searched
 * case-blind when the variable held false.
 */
class JsStringIgnoreCaseFlagTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-string-ignorecase-flag").toFile()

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
    fun `an ignoreCase held in a variable answers what Kotlin answers`() {
        assertEquals(kotlinAnswer(), runProbe(PROBE_SOURCE))
    }

    /** The probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnswer(): String {
        val on = true
        val off = false
        val mixed = "aXbX"
        return listOf(
            mixed.contains("x", ignoreCase = on),
            mixed.contains("x", ignoreCase = off),
            mixed.contains('x', ignoreCase = off),
            mixed.indexOf("x", ignoreCase = on),
            mixed.indexOf("x", ignoreCase = off),
            mixed.indexOf('x', ignoreCase = off),
            mixed.lastIndexOf("x", ignoreCase = on),
            mixed.lastIndexOf("x", ignoreCase = off),
            mixed.startsWith("AX", ignoreCase = on),
            mixed.startsWith("AX", ignoreCase = off),
            mixed.startsWith('A', ignoreCase = on),
            mixed.endsWith("bx", ignoreCase = on),
            mixed.endsWith("bx", ignoreCase = off),
            mixed.equals("AXBX", ignoreCase = on),
            mixed.equals("AXBX", ignoreCase = off),
            mixed.compareTo("AXBX", ignoreCase = on),
            mixed.compareTo("AXBX", ignoreCase = off),
        ).joinToString("|")
    }

    private companion object {
        const val PROBE_SOURCE = """
            fun probe(): String {
                val on = true
                val off = false
                val mixed = "aXbX"
                return listOf(
                    mixed.contains("x", ignoreCase = on),
                    mixed.contains("x", ignoreCase = off),
                    mixed.contains('x', ignoreCase = off),
                    mixed.indexOf("x", ignoreCase = on),
                    mixed.indexOf("x", ignoreCase = off),
                    mixed.indexOf('x', ignoreCase = off),
                    mixed.lastIndexOf("x", ignoreCase = on),
                    mixed.lastIndexOf("x", ignoreCase = off),
                    mixed.startsWith("AX", ignoreCase = on),
                    mixed.startsWith("AX", ignoreCase = off),
                    mixed.startsWith('A', ignoreCase = on),
                    mixed.endsWith("bx", ignoreCase = on),
                    mixed.endsWith("bx", ignoreCase = off),
                    mixed.equals("AXBX", ignoreCase = on),
                    mixed.equals("AXBX", ignoreCase = off),
                    mixed.compareTo("AXBX", ignoreCase = on),
                    mixed.compareTo("AXBX", ignoreCase = off),
                ).joinToString("|")
            }
            """
    }
}
