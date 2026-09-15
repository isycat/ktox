package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * replace and replaceFirst at their edges, transpiled and EXECUTED on V8 against what the real Kotlin stdlib answers in
 * this JVM: an empty oldValue, an empty receiver, ignoreCase given as a literal and as a value, and the Char overloads.
 * Kotlin replaces an empty oldValue before every character and once at the end, where JS's split and join put it only
 * between characters.
 */
class JsStringReplaceEdgeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-string-replace-edge").toFile()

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
    fun `replace and replaceFirst answer what Kotlin answers at the edges`() {
        assertEquals(kotlinAnswer(), runProbe(PROBE_SOURCE))
    }

    /** The probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnswer(): String {
        val abc = "abc"
        val ab = "ab"
        val empty = ""
        val mixed = "aXbX"
        val dotted = "a.b.c"
        val percent = "a%b"
        val aaa = "aaa"
        val nothing = ""
        val off = false
        val on = true
        return listOf(
            abc.replace("", "-"),
            empty.replace("", "-"),
            mixed.replace("x", "-", ignoreCase = true),
            mixed.replace("", "-", ignoreCase = true),
            mixed.replace('x', '-', ignoreCase = true),
            dotted.replace(".", ""),
            percent.replace("%", "%%"),
            aaa.replace("aa", "b"),
            abc.replaceFirst("", "-"),
            empty.replaceFirst("", "-"),
            mixed.replaceFirst("x", "-", ignoreCase = true),
            dotted.replaceFirst('.', '-'),
            mixed.replaceFirst('x', '-', ignoreCase = true),
            mixed.replace("x", "-", ignoreCase = off),
            mixed.replace("x", "-", ignoreCase = on),
            ab.replace(nothing, "-"),
        ).joinToString("|")
    }

    private companion object {
        const val PROBE_SOURCE = """
            fun probe(): String {
                val abc = "abc"
                val ab = "ab"
                val empty = ""
                val mixed = "aXbX"
                val dotted = "a.b.c"
                val percent = "a%b"
                val aaa = "aaa"
                val nothing = ""
                val off = false
                val on = true
                return listOf(
                    abc.replace("", "-"),
                    empty.replace("", "-"),
                    mixed.replace("x", "-", ignoreCase = true),
                    mixed.replace("", "-", ignoreCase = true),
                    mixed.replace('x', '-', ignoreCase = true),
                    dotted.replace(".", ""),
                    percent.replace("%", "%%"),
                    aaa.replace("aa", "b"),
                    abc.replaceFirst("", "-"),
                    empty.replaceFirst("", "-"),
                    mixed.replaceFirst("x", "-", ignoreCase = true),
                    dotted.replaceFirst('.', '-'),
                    mixed.replaceFirst('x', '-', ignoreCase = true),
                    mixed.replace("x", "-", ignoreCase = off),
                    mixed.replace("x", "-", ignoreCase = on),
                    ab.replace(nothing, "-"),
                ).joinToString("|")
            }
            """
    }
}
