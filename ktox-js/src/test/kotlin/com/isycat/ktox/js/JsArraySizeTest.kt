package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An array's SIZE contract — how `copyOf(n)` pads, and what a negative size throws — EXECUTED on V8.
 *
 * `copyOf(n)` padded a longer copy with `0` whatever the array held, so `booleanArrayOf(true).copyOf(2)[1]` printed
 * `0` where Kotlin prints `false`, and `arrayOf("a").copyOf(3)[2] == null` answered false. Kotlin pads with the
 * ELEMENT's default, which the receiver's array type decides.
 *
 * A negative size answered where Kotlin throws. `copyOf(-1)` became `slice(0, -1)`, which silently DROPS the last
 * element; `IntArray(-1) { it }` became `Array.from({ length: -1 }, …)`, which silently answers `[]`; `IntArray(-1)`
 * raised a bare RangeError no Kotlin clause names. Kotlin/JVM throws NegativeArraySizeException for an array, and
 * IllegalArgumentException for `List(n) { … }`, whose ArrayList checks its capacity.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
class JsArraySizeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-array-size").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "console.log(String(probe()));\n"
        val result = V8TestEngine.run(script)
        val output = result.output.trim()
        assertEquals(0, result.exitCode, "V8 failed:\n$output\n\n$js")
        assertEquals(expected, output, "probe() on V8:\n$js")
    }

    @Test
    fun `copyOf pads with the element default`() {
        val a = intArrayOf(1, 2, 3)
        val padded = a.copyOf(5)
        val flags = booleanArrayOf(true).copyOf(2)
        val names = arrayOf("a").copyOf(3)
        val kotlin =
            "" + padded[3] + padded[4] + padded.size + "," + a.copyOf(2).size + "," + flags[1] + "," + names[0] + "," +
                (names[2] == null)
        assertProbe(
            """
            fun probe(): String {
                val a = intArrayOf(1, 2, 3)
                val padded = a.copyOf(5)
                val flags = booleanArrayOf(true).copyOf(2)
                val names = arrayOf("a").copyOf(3)
                return "" + padded[3] + padded[4] + padded.size + "," + a.copyOf(2).size + "," + flags[1] + "," +
                    names[0] + "," + (names[2] == null)
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a negative size is the exception Kotlin throws for that call`() {
        val kotlin =
            sizeFace { intArrayOf(1).copyOf(-1).size } + "/" + sizeFace { IntArray(-1).size } + "/" +
                sizeFace { IntArray(-1) { it }.size } + "/" + sizeFace { Array(-1) { "" }.size } + "/" +
                sizeFace { arrayOfNulls<String>(-1).size } + "/" + sizeFace { List(-1) { it }.size } + "/" +
                sizeFace { MutableList(-1) { it }.size }
        assertProbe(
            """
            fun sizeFace(block: () -> Int): String =
                try {
                    "" + block()
                } catch (e: NegativeArraySizeException) {
                    "NegativeArraySizeException"
                } catch (e: IllegalArgumentException) {
                    "IllegalArgumentException"
                } catch (e: Exception) {
                    "Exception"
                }

            fun probe(): String =
                sizeFace { intArrayOf(1).copyOf(-1).size } + "/" + sizeFace { IntArray(-1).size } + "/" +
                    sizeFace { IntArray(-1) { it }.size } + "/" + sizeFace { Array(-1) { "" }.size } + "/" +
                    sizeFace { arrayOfNulls<String>(-1).size } + "/" + sizeFace { List(-1) { it }.size } + "/" +
                    sizeFace { MutableList(-1) { it }.size }
            """,
            kotlin,
        )
    }

    /** The probe's `sizeFace` chain, answered by this JVM's Kotlin. */
    private fun sizeFace(block: () -> Int): String =
        try {
            "" + block()
        } catch (e: NegativeArraySizeException) {
            "NegativeArraySizeException"
        } catch (e: IllegalArgumentException) {
            "IllegalArgumentException"
        } catch (e: Exception) {
            "Exception"
        }
}
