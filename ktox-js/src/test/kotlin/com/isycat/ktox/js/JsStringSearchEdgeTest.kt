package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * indexOf and lastIndexOf, and indexOfAny and lastIndexOfAny, at their edges, transpiled and EXECUTED on V8 against what
 * the real Kotlin stdlib answers in this JVM: a startIndex before the start or past the end, an empty needle or receiver,
 * ignoreCase, and the Char overloads. A case-sensitive search is the JVM's String.indexOf / lastIndexOf, and ignoreCase
 * is Kotlin's own region scan; the two clamp startIndex differently at the ends, and neither clamps the way JS's
 * lastIndexOf does. Kotlin defines indexOfAny and lastIndexOfAny as findAnyOf's and findLastAnyOf's index.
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

    @Test
    fun `indexOfAny and lastIndexOfAny answer what Kotlin answers at the edges`() {
        assertEquals(kotlinAnyAnswer(), runProbe(ANY_SOURCE))
    }

    @Test
    fun `indexOfAny and lastIndexOfAny take ignoreCase`() {
        assertEquals(kotlinAnyIgnoreCaseAnswer(), runProbe(ANY_IGNORE_CASE_SOURCE))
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

    /** The indexOfAny probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnyAnswer(): String {
        val abcab = "abcab"
        val abc = "abc"
        val empty = ""
        return listOf(
            abcab.lastIndexOfAny(listOf("a"), 2),
            abcab.lastIndexOfAny(charArrayOf('a', 'b'), 2),
            abc.lastIndexOfAny(listOf("")),
            abc.lastIndexOfAny(listOf("", "c"), 10),
            abc.indexOfAny(listOf("", "z"), 10),
            abc.indexOfAny(listOf(""), 10),
            abc.indexOfAny(listOf("c", "b")),
            abc.lastIndexOfAny(listOf("a", "b")),
            empty.lastIndexOfAny(listOf("")),
            empty.indexOfAny(listOf("")),
            abc.indexOfAny(listOf("b"), -5),
        ).joinToString("|")
    }

    /** The ignoreCase probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnyIgnoreCaseAnswer(): String {
        val mixed = "aXbX"
        val on = true
        val off = false
        return listOf(
            mixed.indexOfAny(listOf("x"), ignoreCase = true),
            mixed.lastIndexOfAny(listOf("x", "b"), ignoreCase = true),
            mixed.indexOfAny(charArrayOf('x'), ignoreCase = true),
            mixed.lastIndexOfAny(charArrayOf('X'), 2, ignoreCase = true),
            mixed.indexOfAny(listOf("x"), ignoreCase = on),
            mixed.indexOfAny(listOf("x"), ignoreCase = off),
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

        const val ANY_SOURCE = """
            fun probe(): String {
                val abcab = "abcab"
                val abc = "abc"
                val empty = ""
                return listOf(
                    abcab.lastIndexOfAny(listOf("a"), 2),
                    abcab.lastIndexOfAny(charArrayOf('a', 'b'), 2),
                    abc.lastIndexOfAny(listOf("")),
                    abc.lastIndexOfAny(listOf("", "c"), 10),
                    abc.indexOfAny(listOf("", "z"), 10),
                    abc.indexOfAny(listOf(""), 10),
                    abc.indexOfAny(listOf("c", "b")),
                    abc.lastIndexOfAny(listOf("a", "b")),
                    empty.lastIndexOfAny(listOf("")),
                    empty.indexOfAny(listOf("")),
                    abc.indexOfAny(listOf("b"), -5),
                ).joinToString("|")
            }
            """

        const val ANY_IGNORE_CASE_SOURCE = """
            fun probe(): String {
                val mixed = "aXbX"
                val on = true
                val off = false
                return listOf(
                    mixed.indexOfAny(listOf("x"), ignoreCase = true),
                    mixed.lastIndexOfAny(listOf("x", "b"), ignoreCase = true),
                    mixed.indexOfAny(charArrayOf('x'), ignoreCase = true),
                    mixed.lastIndexOfAny(charArrayOf('X'), 2, ignoreCase = true),
                    mixed.indexOfAny(listOf("x"), ignoreCase = on),
                    mixed.indexOfAny(listOf("x"), ignoreCase = off),
                ).joinToString("|")
            }
            """
    }
}
