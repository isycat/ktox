package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `toString()` on a number or a Boolean, EXECUTED on V8: its value is a string, whatever is done with it next.
 *
 * Printing a collection as Kotlin does (JsCollectionStringTest) routed every `toString()` through the helper that
 * prints values inside a string, and that helper leaves anything but a collection for the string around it to
 * convert. A `toString()` has no string around it, so a number stayed a number: `a.toString() + b.toString()` added
 * two Ints, and the result had no `length` and no string functions.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class JsScalarToStringTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-scalar-to-string").toFile()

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

    private fun probe(body: String): String = runProbe("fun probe(): String {\n$body\n}\n")

    @Test
    fun `two Ints turned into strings are joined, not added`() {
        val a = 1
        val b = 2
        assertEquals(a.toString() + b.toString(), probe("val a = 1\nval b = 2\nreturn a.toString() + b.toString()"))
    }

    @Test
    fun `a number's string has a length and equals its text`() {
        val s = (40 + 2).toString()
        assertEquals(
            "" + s.length + "," + (s == "42"),
            probe("val s = (40 + 2).toString()\nreturn \"\" + s.length + \",\" + (s == \"42\")"),
        )
    }

    @Test
    fun `a number's string takes string functions`() {
        val n = 7
        assertEquals(n.toString().padStart(3, '0'), probe("val n = 7\nreturn n.toString().padStart(3, '0')"))
    }

    @Test
    fun `a Boolean's string`() {
        val f = 3 > 4
        assertEquals(f.toString() + f.toString().length, probe("val f = 3 > 4\nreturn f.toString() + f.toString().length"))
    }
}
