package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * indexOf and lastIndexOf at their edges, transpiled and EXECUTED on V8 against what the real Kotlin stdlib answers in
 * this JVM: a startIndex before the start or past the end, an empty needle or receiver, ignoreCase, and the Char
 * overload. A case-sensitive search is the JVM's String.indexOf / lastIndexOf, and ignoreCase is Kotlin's own region
 * scan; the two clamp startIndex differently at the ends, and neither clamps the way JS's lastIndexOf does.
 */
class JsStringSearchEdgeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-string-search").toFile()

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
    fun `indexOf and lastIndexOf answer what Kotlin answers at the edges`() {
        assertEquals(kotlinAnswer(), runProbe(PROBE_SOURCE))
    }

    /** The probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnswer(): String {
        val abcb = "abcb"
        val abc = "abc"
        val empty = ""
        val mixed = "aXbX"
        val twice = "abcabc"
        return listOf(
            abcb.lastIndexOf("b", 2),
            abcb.lastIndexOf('b', 2),
            abc.lastIndexOf(""),
            empty.lastIndexOf(""),
            abc.lastIndexOf("", 10),
            abc.lastIndexOf("", 10, ignoreCase = true),
            abc.lastIndexOf("a", -1),
            abc.lastIndexOf('a', -1),
            mixed.lastIndexOf("x", 2, ignoreCase = true),
            mixed.lastIndexOf('x', ignoreCase = true),
            twice.lastIndexOf("bc", 3),
            twice.lastIndexOf("bc", 4),
            abc.lastIndexOf("abcd"),
            abc.indexOf("a", -2),
            abc.indexOf('a', -2),
            abc.indexOf("", 10),
            abc.indexOf("", 10, ignoreCase = true),
            abc.indexOf("", 3, ignoreCase = true),
            mixed.indexOf("x", 2, ignoreCase = true),
            abc.indexOf('c', 5),
            empty.indexOf(""),
        ).joinToString("|")
    }

    private companion object {
        const val PROBE_SOURCE = """
            fun probe(): String {
                val abcb = "abcb"
                val abc = "abc"
                val empty = ""
                val mixed = "aXbX"
                val twice = "abcabc"
                return listOf(
                    abcb.lastIndexOf("b", 2),
                    abcb.lastIndexOf('b', 2),
                    abc.lastIndexOf(""),
                    empty.lastIndexOf(""),
                    abc.lastIndexOf("", 10),
                    abc.lastIndexOf("", 10, ignoreCase = true),
                    abc.lastIndexOf("a", -1),
                    abc.lastIndexOf('a', -1),
                    mixed.lastIndexOf("x", 2, ignoreCase = true),
                    mixed.lastIndexOf('x', ignoreCase = true),
                    twice.lastIndexOf("bc", 3),
                    twice.lastIndexOf("bc", 4),
                    abc.lastIndexOf("abcd"),
                    abc.indexOf("a", -2),
                    abc.indexOf('a', -2),
                    abc.indexOf("", 10),
                    abc.indexOf("", 10, ignoreCase = true),
                    abc.indexOf("", 3, ignoreCase = true),
                    mixed.indexOf("x", 2, ignoreCase = true),
                    abc.indexOf('c', 5),
                    empty.indexOf(""),
                ).joinToString("|")
            }
            """
    }
}
