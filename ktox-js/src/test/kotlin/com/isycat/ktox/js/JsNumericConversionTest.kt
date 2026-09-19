package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A NUMBER's conversion to another number, EXECUTED on V8.
 *
 * `toInt` and its siblings read a STRING in Kotlin as well as a number, and the two are nothing alike: one parses,
 * one converts. A target that decides by the name renders the parse for both — C++ wrote `std::stof(aDouble)`, which
 * does not compile. Core stamps which one a call is ([com.isycat.ktox.core.KtoxLoweringPass.NUMERIC_CONVERSION]);
 * Lua/CppNumericConversionTest run the same shapes.
 *
 * Every expected value is what the same Kotlin answers in this JVM — a truncation toward zero included.
 */
class JsNumericConversionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-conv").toFile()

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

    private fun converted(): String {
        val d = -1.9
        val f = 2.7f
        return "${d.toInt()},${d.toLong()},${f.toInt()},${d.toFloat()},${7.toDouble()},${(-7).toFloat()}"
    }

    @Test
    fun `numeric conversions on a number receiver`() {
        assertEquals(
            converted(),
            runProbe(
                """
                fun converted(): String {
                    val d = -1.9
                    val f = 2.7f
                    return "${'$'}{d.toInt()},${'$'}{d.toLong()},${'$'}{f.toInt()},${'$'}{d.toFloat()}," +
                        "${'$'}{7.toDouble()},${'$'}{(-7).toFloat()}"
                }

                fun probe(): String = converted()
                """,
            ),
        )
    }
}
