package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A jump-elvis core LIFTS out of an expression keeps what it is, EXECUTED on V8.
 *
 * Core lifts `g(f(x) ?: return "E/" + calls)` into a `val` before the statement, and used to insert a COPY of that
 * declaration, so the moved nodes lost the frontend's analysis and every stamp the lowering had put on them. The C++
 * twin (CppLiftedJumpElvisTest) is where that showed as a wrong answer; this pins the same shape here.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
class JsLiftedJumpElvisTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-lifted-jump-elvis").toFile()

    private var calls = 0

    private fun f(x: Int?): Int? {
        calls++
        return x
    }

    private fun g(n: Int): String = "g$n"

    private fun lifted(x: Int?): String {
        calls = 0
        return g(f(x) ?: return "E/$calls")
    }

    @Test
    fun `a lifted jump-elvis keeps the frontend's types`() {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file =
                    File(tempDir, "Test.kt").apply {
                        writeText(
                            """
                            var calls = 0

                            fun f(x: Int?): Int? {
                                calls++
                                return x
                            }

                            fun g(n: Int): String = "g" + n

                            fun lifted(x: Int?): String {
                                calls = 0
                                return g(f(x) ?: return "E/" + calls)
                            }

                            fun probe(): String = lifted(5) + "|" + lifted(null)
                            """.trimIndent(),
                        )
                    }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val result =
            V8TestEngine.run(
                "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                    "console.log(String(probe()));\n",
            )
        assertEquals(0, result.exitCode, "V8 failed:\n${result.output}\n\n$js")
        assertEquals(lifted(5) + "|" + lifted(null), result.output.trim(), "probe() on V8:\n$js")
    }
}
