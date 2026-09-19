package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A Double becomes a string the way KOTLIN writes one, EXECUTED on the V8 Panorama runs.
 *
 * JS writes a whole-valued number without a fraction ("1" for 1.0) where Kotlin writes "1.0", and switches to
 * exponent form at a different size, so every Double a panel printed read as a different number than the same Kotlin
 * prints. Only the static type says which values are floating, and the frontend knows it (the lua twin is
 * LuaDoubleToStringTest).
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class JsDoubleToStringTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-double-tostring").toFile()

    private fun run(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val result = V8TestEngine.run(listOf(KtoxJsRuntime.all, js, "console.log(String(probe()));").joinToString("\n"))
        return if (result.exitCode == 0) result.output.trim() else error("probe failed:\n${result.output}\n$js")
    }

    @Test
    fun `a whole-valued Double keeps its fraction, and an Int does not gain one`() {
        val actual =
            run(
                """
                fun probe(): String {
                    val whole = 1.0
                    val third = 2.5
                    val counted = 4
                    val averaged = 10.0 / 5
                    return "" + whole + "," + third + "," + counted + "," + averaged + "," + whole.toString()
                }
                """,
            )
        val whole = 1.0
        val third = 2.5
        val counted = 4
        val averaged = 10.0 / 5
        val expected = "" + whole + "," + third + "," + counted + "," + averaged + "," + whole.toString()
        assertEquals(expected, actual)
    }

    @Test
    fun `the shape Kotlin uses at each magnitude, and the values with no digits`() {
        val actual =
            run(
                """
                fun probe(): String =
                    "" + 0.0 + "," + (-0.0) + "," + 0.001 + "," + 0.0001 + "," + 1.5e-7 + "," + 9999999.0 +
                        "," + 1.0e7 + "," + 1.0e20 + "," + 0.1 + "," + (1.0 / 3) +
                        "|" + (0.0 / 0.0) + "," + (1.0 / 0.0) + "," + (-1.0 / 0.0)
                """,
            )
        val expected =
            "" + 0.0 + "," + (-0.0) + "," + 0.001 + "," + 0.0001 + "," + 1.5e-7 + "," + 9999999.0 +
                "," + 1.0e7 + "," + 1.0e20 + "," + 0.1 + "," + (1.0 / 3) +
                "|" + (0.0 / 0.0) + "," + (1.0 / 0.0) + "," + (-1.0 / 0.0)
        assertEquals(expected, actual)
    }

    @Test
    fun `a Double inside a collection keeps its fraction`() {
        val actual =
            run(
                """
                fun probe(): String {
                    val values = listOf(1.0, 2.5, 3.0)
                    val byName = mapOf("a" to 1.0)
                    val pair = 1.0 to 2.0
                    return "" + values + "," + byName + "," + pair + "," + values.joinToString("|")
                }
                """,
            )
        val values = listOf(1.0, 2.5, 3.0)
        val byName = mapOf("a" to 1.0)
        val pair = 1.0 to 2.0
        assertEquals("" + values + "," + byName + "," + pair + "," + values.joinToString("|"), actual)
    }
}
