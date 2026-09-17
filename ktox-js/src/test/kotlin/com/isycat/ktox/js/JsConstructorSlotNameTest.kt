package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A constructor `val`/`var` parameter named with a Lua reserved word, EXECUTED on V8.
 *
 * The lua twin (LuaConstructorSlotNameTest) is where these shapes failed: the lua emitter spells such a parameter's
 * slot itself. This backend names the parameter as Kotlin does; this pins the same shapes here.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class JsConstructorSlotNameTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-ctor-slot").toFile()

    private data class D(
        val end: Int,
        val end_: Int,
    )

    private class E(
        val then: Int,
    ) {
        val s = thenUnderscore * 10 + then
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

    private class G(
        val end: Int,
        val then: Int = end + 1,
    ) {
        val twice = end * 2
        var total = 0

        init {
            total += end + then
        }
    }

    @Test
    fun `a keyword-named constructor property is read inside the constructor`() {
        assertEquals(
            G(3).let { g -> "" + g.twice + "," + g.total + "," + g.then },
            runProbe(
                """
                class G(val end: Int, val then: Int = end + 1) {
                    val twice = end * 2
                    var total = 0

                    init {
                        total += end + then
                    }
                }

                fun probe(): String = G(3).let { g -> "" + g.twice + "," + g.total + "," + g.then }
                """,
            ),
        )
    }

    @Test
    fun `a parameter spelled like the respelling keeps its own value`() {
        assertEquals(
            D(1, 2).let { d -> "" + d.end + "," + d.end_ + "|" + d.copy(end = 3) + "|" + d },
            runProbe(
                """
                data class D(val end: Int, val end_: Int)

                fun probe(): String {
                    val d = D(1, 2)
                    return "" + d.end + "," + d.end_ + "|" + d.copy(end = 3) + "|" + d
                }
                """,
            ),
        )
    }

    @Test
    fun `a top-level name spelled like the respelling is still read`() {
        assertEquals(
            "" + E(1).s + "," + E(1).then,
            runProbe(
                """
                val then_ = 9

                class E(val then: Int) {
                    val s = then_ * 10 + then
                }

                fun probe(): String = "" + E(1).s + "," + E(1).then
                """,
            ),
        )
    }
}

private const val thenUnderscore = 9
