package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Arguments are evaluated LEFT TO RIGHT, as Kotlin evaluates them, EXECUTED on V8.
 *
 * Kotlin evaluates a call's arguments in the order they are WRITTEN, whatever slots they name. Every target receives
 * them positionally, so core reorders them into their slots - and that reordered the EVALUATION with them, in lua,
 * JS and C++ alike. The values landed in the right places, so nothing complained; only the effects ran in the wrong
 * order, silently. Cpp/LuaArgumentOrderTest run the same shapes.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class JsArgumentOrderTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-argorder").toFile()

    private var trace = ""

    private fun step(name: String): Int {
        trace += name
        return name.length
    }

    private fun taking(
        a: Int,
        b: Int,
        c: Int,
    ): String = "$a$b$c"

    private fun named(): String {
        trace = ""
        val answer = taking(c = step("a"), a = step("bb"), b = step("ccc"))
        return "$trace/$answer"
    }

    private fun namedInsideAnIf(): String {
        trace = ""
        val answer = if (trace.isEmpty()) taking(c = step("x"), a = step("yy"), b = step("zzz")) else "none"
        return "$trace/$answer"
    }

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

    @Test
    fun `named arguments evaluate where they are written, not where they land`() {
        assertEquals(
            named(),
            runProbe(
                """
                var trace = ""

                fun step(name: String): Int {
                    trace += name
                    return name.length
                }

                fun taking(a: Int, b: Int, c: Int): String = "${'$'}a${'$'}b${'$'}c"

                fun probe(): String {
                    val answer = taking(c = step("a"), a = step("bb"), b = step("ccc"))
                    return "${'$'}trace/${'$'}answer"
                }
                """,
            ),
        )
    }

    @Test
    fun `an out-of-order call inside a branch keeps its turn`() {
        assertEquals(
            namedInsideAnIf(),
            runProbe(
                """
                var trace = ""

                fun step(name: String): Int {
                    trace += name
                    return name.length
                }

                fun taking(a: Int, b: Int, c: Int): String = "${'$'}a${'$'}b${'$'}c"

                fun probe(): String {
                    val answer =
                        if (trace.isEmpty()) taking(c = step("x"), a = step("yy"), b = step("zzz")) else "none"
                    return "${'$'}trace/${'$'}answer"
                }
                """,
            ),
        )
    }
}
