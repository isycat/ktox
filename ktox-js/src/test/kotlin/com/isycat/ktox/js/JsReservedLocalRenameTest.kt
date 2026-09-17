package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Locals and parameters core renames because a target reserves their name, EXECUTED on V8.
 *
 * The rename is core's and the lowered tree is shared, so it reaches this backend too, although JavaScript reserves
 * none of these names. The lua twin (LuaReservedLocalRenameTest) has the account of each shape.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class JsReservedLocalRenameTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-reserved-rename").toFile()

    private fun f(
        end: Int,
        then: Int = 2,
    ): Int = end * 10 + then

    private fun shadowed(): Int {
        val end_ = 1
        var r = 0
        run {
            val end = 2
            r = end_ * 10 + end
        }
        return r
    }

    private fun lambdaShadowed(): Int {
        val then_ = 5
        val g = { then: Int -> then_ * 10 + then }
        return g(7)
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
    fun `a named argument reaches a renamed parameter`() {
        assertEquals(
            "" + f(then = 3, end = 1) + "," + f(end = 4),
            runProbe(
                """
                fun f(end: Int, then: Int = 2): Int = end * 10 + then

                fun probe(): String = "" + f(then = 3, end = 1) + "," + f(end = 4)
                """,
            ),
        )
    }

    private fun h(end: Int?): String = "x" + end

    @Test
    fun `a renamed nullable parameter keeps its type`() {
        assertEquals(
            h(null) + "," + h(3),
            runProbe(
                """
                fun h(end: Int?): String = "x" + end

                fun probe(): String = h(null) + "," + h(3)
                """,
            ),
        )
    }

    @Test
    fun `a renamed local does not take the name of one the file already has`() {
        assertEquals(
            "" + shadowed(),
            runProbe(
                """
                fun shadowed(): Int {
                    val end_ = 1
                    var r = 0
                    run {
                        val end = 2
                        r = end_ * 10 + end
                    }
                    return r
                }

                fun probe(): String = "" + shadowed()
                """,
            ),
        )
    }

    @Test
    fun `a renamed lambda parameter does not take the name of one the file already has`() {
        assertEquals(
            "" + lambdaShadowed(),
            runProbe(
                """
                fun lambdaShadowed(): Int {
                    val then_ = 5
                    val g = { then: Int -> then_ * 10 + then }
                    return g(7)
                }

                fun probe(): String = "" + lambdaShadowed()
                """,
            ),
        )
    }
}
