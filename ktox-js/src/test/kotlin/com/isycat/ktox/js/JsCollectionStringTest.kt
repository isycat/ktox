package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A collection, a map or a pair turned into a string — by `+`, by a template, by `toString()` — EXECUTED on V8.
 *
 * Kotlin prints a list as `[1, 2]`, a map as `{a=1}` and a pair as `(a, 1)`. A list is a JS array here, a map a JS
 * Map and a pair a two-element array, and JS prints those as `1,2`, `[object Map]` and `a,1`. Every such string was
 * wrong, silently; `"" + list` even went down the collection-plus path, as `"".concat(list)`.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class JsCollectionStringTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-collection-string").toFile()

    private data class P(
        val x: Int,
    )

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

    private fun probe(body: String): String = runProbe("data class P(val x: Int)\n\nfun probe(): String {\n$body\n}\n")

    @Test
    fun `a list after a string`() {
        val xs = listOf(1, 2).map { it * 2 }
        assertEquals("" + xs, probe("val xs = listOf(1, 2).map { it * 2 }\nreturn \"\" + xs"))
    }

    @Test
    fun `a list in a template`() {
        val xs = listOf(1, 2)
        assertEquals("v=$xs!", probe("val xs = listOf(1, 2)\nreturn \"v=\$xs!\""))
    }

    @Test
    fun `a map and a set`() {
        val m = mapOf("a" to 1, "b" to 2)
        val s = setOf(3, 4)
        assertEquals("m=" + m + " s=$s", probe("val m = mapOf(\"a\" to 1, \"b\" to 2)\nval s = setOf(3, 4)\nreturn \"m=\" + m + \" s=\$s\""))
    }

    @Test
    fun `nested lists and a list of strings`() {
        val nested = listOf(listOf(1), listOf())
        val words = listOf("a", "b")
        assertEquals(
            "" + nested + "|" + words,
            probe("val nested = listOf(listOf(1), listOf())\nval words = listOf(\"a\", \"b\")\nreturn \"\" + nested + \"|\" + words"),
        )
    }

    @Test
    fun `toString of a list and a map`() {
        val xs = mutableListOf(1)
        val m = mapOf(1 to "one")
        assertEquals(
            xs.toString() + "|" + m.toString(),
            probe("val xs = mutableListOf(1)\nval m = mapOf(1 to \"one\")\nreturn xs.toString() + \"|\" + m.toString()"),
        )
    }

    @Test
    fun `a null list`() {
        val xs: List<Int>? = null
        assertEquals("" + xs + "|$xs", probe("val xs: List<Int>? = null\nreturn \"\" + xs + \"|\$xs\""))
    }

    @Test
    fun `a list of data class values`() {
        val ps = listOf(P(1), P(2))
        assertEquals("" + ps, probe("val ps = listOf(P(1), P(2))\nreturn \"\" + ps"))
    }

    @Test
    fun `a pair and a triple`() {
        val p = "a" to 1
        val t = Triple(1, "b", true)
        assertEquals(
            "" + p + "|$t|" + p.toString(),
            probe("val p = \"a\" to 1\nval t = Triple(1, \"b\", true)\nreturn \"\" + p + \"|\$t|\" + p.toString()"),
        )
    }
}
