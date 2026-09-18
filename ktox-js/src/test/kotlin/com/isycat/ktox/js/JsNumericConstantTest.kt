package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A numeric type's CONSTANTS, EXECUTED on the V8 Panorama runs.
 *
 * `Int.MAX_VALUE` and `Double.NaN` are members of a type no runtime has, so the emitted JS read an undefined name and
 * answered undefined (`"" + Int.MAX_VALUE` printed "undefined"). Core says WHICH value a read answers and each
 * language writes it (the twins are LuaNumericConstantTest and CppNumericConstantTest).
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class JsNumericConstantTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-numeric-constant").toFile()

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
    fun `an integer type's bounds and sizes are its own`() {
        val actual =
            run(
                """
                fun probe(): String =
                    "" + Int.MAX_VALUE + "," + Int.MIN_VALUE + "," + Int.SIZE_BITS + "," + Int.SIZE_BYTES +
                        "," + Short.MAX_VALUE + "," + Short.MIN_VALUE + "," + Byte.MAX_VALUE + "," + Byte.MIN_VALUE
                """,
            )
        val expected =
            "" + Int.MAX_VALUE + "," + Int.MIN_VALUE + "," + Int.SIZE_BITS + "," + Int.SIZE_BYTES +
                "," + Short.MAX_VALUE + "," + Short.MIN_VALUE + "," + Byte.MAX_VALUE + "," + Byte.MIN_VALUE
        assertEquals(expected, actual)
    }

    @Test
    fun `a NaN and the infinities are the language's own`() {
        val actual =
            run(
                """
                fun probe(): String {
                    val nan = Double.NaN
                    return "" + (nan != nan) + "," + (Double.POSITIVE_INFINITY > 0.0) +
                        "," + (Double.NEGATIVE_INFINITY < 0.0) + "," + (1.0 / Double.POSITIVE_INFINITY == 0.0) +
                        "," + (Float.POSITIVE_INFINITY > 0.0f)
                }
                """,
            )
        val nan = Double.NaN
        val expected =
            "" + (nan != nan) + "," + (Double.POSITIVE_INFINITY > 0.0) +
                "," + (Double.NEGATIVE_INFINITY < 0.0) + "," + (1.0 / Double.POSITIVE_INFINITY == 0.0) +
                "," + (Float.POSITIVE_INFINITY > 0.0f)
        assertEquals(expected, actual)
    }
}
