package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `a.compareTo(b)` on NUMBERS, EXECUTED on the V8 Panorama runs.
 *
 * The languages route a standard-library call by NAME, and Kotlin registers `compareTo` as a String member, so a
 * numeric receiver took the STRING comparer: JS inlined a character compare and answered NaN for every pair of
 * numbers, with nothing said, which silently broke every comparator written as `{ a, b -> a.compareTo(b) }`. Core
 * stamps which receiver is a number and the languages render the numeric comparison (the twins are
 * LuaNumericCompareToTest and CppNumericCompareToTest).
 *
 * Every expected value is what the same Kotlin answers in this JVM — Kotlin's number comparison is a TOTAL order, so
 * a NaN is greater than every number and equal to itself, and -0.0 is less than 0.0, none of which `<` answers.
 */
class JsNumericCompareToTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-compare-to").toFile()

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
    fun `comparing numbers answers Kotlin's own -1, 0 and 1, through a safe call too`() {
        val actual =
            run(
                """
                fun probe(): String {
                    val small = 1
                    val big = 3
                    val absent: Int? = null
                    val present: Int? = 4
                    return "" + small.compareTo(big) + "," + big.compareTo(small) + "," + small.compareTo(1) +
                        "," + 2.5.compareTo(2.5) + "," + 2.5.compareTo(1.5) + "," + 7L.compareTo(9L) +
                        "," + small.compareTo(1.5) + "," + absent?.compareTo(big) + "," + present?.compareTo(big)
                }
                """,
            )
        val small = 1
        val big = 3
        val absent: Int? = null
        val present: Int? = 4
        val expected =
            "" + small.compareTo(big) + "," + big.compareTo(small) + "," + small.compareTo(1) +
                "," + 2.5.compareTo(2.5) + "," + 2.5.compareTo(1.5) + "," + 7L.compareTo(9L) +
                "," + small.compareTo(1.5) + "," + absent?.compareTo(big) + "," + present?.compareTo(big)
        assertEquals(expected, actual)
    }

    @Test
    fun `a NaN and a negative zero compare as Kotlin's total order, not as a bare less-than`() {
        val actual =
            run(
                """
                fun probe(): String {
                    val nan = 0.0 / 0.0
                    return "" + nan.compareTo(1.0) + "," + 1.0.compareTo(nan) + "," + nan.compareTo(nan) +
                        "," + (-0.0).compareTo(0.0) + "," + 0.0.compareTo(-0.0) + "," + 0.0.compareTo(0.0)
                }
                """,
            )
        val nan = 0.0 / 0.0
        val expected =
            "" + nan.compareTo(1.0) + "," + 1.0.compareTo(nan) + "," + nan.compareTo(nan) +
                "," + (-0.0).compareTo(0.0) + "," + 0.0.compareTo(-0.0) + "," + 0.0.compareTo(0.0)
        assertEquals(expected, actual)
    }

    @Test
    fun `a comparator written as a compareTo lambda sorts`() {
        val actual =
            run(
                """
                fun probe(): String = listOf(5, 1, 4).sortedWith { a, b -> a.compareTo(b) }.joinToString(",")
                """,
            )
        assertEquals(listOf(5, 1, 4).sortedWith { a, b -> a.compareTo(b) }.joinToString(","), actual)
    }
}
