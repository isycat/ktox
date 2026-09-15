package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * replaceAfter / replaceBefore (+Last), regionMatches and findAnyOf / findLastAnyOf, transpiled and EXECUTED on V8,
 * against what the real Kotlin stdlib answers in this JVM. None of them was in a registry, so each went out as a method
 * a JS string does not have and threw the first time it ran (#234).
 */
class JsStringReplaceFindTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-string-replace-find").toFile()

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
    fun `the replace family, regionMatches and findAnyOf answer what Kotlin answers`() {
        assertEquals(kotlinAnswer(), runProbe(PROBE_SOURCE))
    }

    /** The probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnswer(): String {
        fun show(p: Pair<Int, String>?): String = if (p == null) "null" else "" + p.first + ":" + p.second
        val s = "key=value=more"
        val t = "one two three"
        val u = "one two one"
        val empty = ""
        return listOf(
            s.replaceAfter("=", "X"),
            s.replaceAfterLast("=", "X"),
            s.replaceBefore("=", "K"),
            s.replaceBeforeLast("=", "K"),
            s.replaceAfter("#", "X"),
            s.replaceAfter("#", "X", "none"),
            s.replaceBefore('=', "K"),
            s.replaceAfter(replacement = "R", delimiter = "value"),
            s.replaceBeforeLast("", "E"),
            s.replaceAfterLast("", "E"),
            empty.replaceAfterLast("", "E"),
            "abc".regionMatches(1, "xbcx", 1, 2).toString(),
            "abc".regionMatches(0, "ABC", 0, 3).toString(),
            "abc".regionMatches(thisOffset = 0, other = "ABC", otherOffset = 0, length = 3, ignoreCase = true).toString(),
            "abc".regionMatches(2, "xbc", 1, 2).toString(),
            show(t.findAnyOf(listOf("two", "one"))),
            show(t.findAnyOf(listOf("x", "three"), 2)),
            show(t.findAnyOf(listOf("TWO"), ignoreCase = true)),
            show(t.findAnyOf(listOf("zz"))),
            show(u.findLastAnyOf(listOf("one", "two"))),
            show(u.findLastAnyOf(listOf("two"), 6)),
            show(u.findLastAnyOf(listOf("ONE"), ignoreCase = true)),
            // An empty needle, from past the end, from the default start, and in an empty receiver.
            show("abc".findLastAnyOf(listOf(""), 10)),
            show("abc".findLastAnyOf(listOf(""))),
            show(empty.findLastAnyOf(listOf(""))),
            show("abc".findAnyOf(listOf(""), 10)),
        ).joinToString("|")
    }

    private companion object {
        const val PROBE_SOURCE = """
            fun show(p: Pair<Int, String>?): String = if (p == null) "null" else "" + p.first + ":" + p.second

            fun probe(): String {
                val s = "key=value=more"
                val t = "one two three"
                val u = "one two one"
                val empty = ""
                return listOf(
                    s.replaceAfter("=", "X"),
                    s.replaceAfterLast("=", "X"),
                    s.replaceBefore("=", "K"),
                    s.replaceBeforeLast("=", "K"),
                    s.replaceAfter("#", "X"),
                    s.replaceAfter("#", "X", "none"),
                    s.replaceBefore('=', "K"),
                    s.replaceAfter(replacement = "R", delimiter = "value"),
                    s.replaceBeforeLast("", "E"),
                    s.replaceAfterLast("", "E"),
                    empty.replaceAfterLast("", "E"),
                    "abc".regionMatches(1, "xbcx", 1, 2).toString(),
                    "abc".regionMatches(0, "ABC", 0, 3).toString(),
                    "abc".regionMatches(thisOffset = 0, other = "ABC", otherOffset = 0, length = 3, ignoreCase = true).toString(),
                    "abc".regionMatches(2, "xbc", 1, 2).toString(),
                    show(t.findAnyOf(listOf("two", "one"))),
                    show(t.findAnyOf(listOf("x", "three"), 2)),
                    show(t.findAnyOf(listOf("TWO"), ignoreCase = true)),
                    show(t.findAnyOf(listOf("zz"))),
                    show(u.findLastAnyOf(listOf("one", "two"))),
                    show(u.findLastAnyOf(listOf("two"), 6)),
                    show(u.findLastAnyOf(listOf("ONE"), ignoreCase = true)),
                    show("abc".findLastAnyOf(listOf(""), 10)),
                    show("abc".findLastAnyOf(listOf(""))),
                    show(empty.findLastAnyOf(listOf(""))),
                    show("abc".findAnyOf(listOf(""), 10)),
                ).joinToString("|")
            }
            """
    }
}
