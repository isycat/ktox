package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Members named with a word another language reserves, EXECUTED on V8.
 *
 * Kotlin allows a member to be named `end`, `then`, `or`, `repeat`, `delete`, `new`. The lua twin
 * (LuaKeywordMemberTest) is where such a name broke the load; this pins that JS reaches every one of them, including
 * `delete` and `new`, which JavaScript reserves.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each owner is its own case.
 */
class JsKeywordMemberTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-keyword-member").toFile()

    private object O {
        fun end(x: Int): Int = x + 1

        val then: Int = 5

        fun delete(x: Int): Int = x * 10
    }

    private class C {
        fun or(x: Int): Int = x * 2

        val new: Int = 3

        companion object {
            fun repeat(x: Int): Int = x - 1
        }
    }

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
        val result =
            V8TestEngine.run(
                "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                    "console.log(String(probe()));\n",
            )
        assertEquals(0, result.exitCode, "V8 failed:\n${result.output}\n\n$js")
        assertEquals(expected, result.output.trim(), "probe() on V8:\n$js")
    }

    @Test
    fun `an object's keyword-named members are reachable`() {
        assertProbe(
            """
            object O {
                fun end(x: Int): Int = x + 1
                val then: Int = 5
                fun delete(x: Int): Int = x * 10
            }

            fun probe(): String = "" + O.end(1) + "," + O.then + "," + O.delete(2)
            """,
            "" + O.end(1) + "," + O.then + "," + O.delete(2),
        )
    }

    @Test
    fun `a class's keyword-named members are reachable`() {
        assertProbe(
            """
            class C {
                fun or(x: Int): Int = x * 2
                val new: Int = 3
            }

            fun probe(): String = "" + C().or(4) + "," + C().new
            """,
            "" + C().or(4) + "," + C().new,
        )
    }

    private fun localShapes(end: Int): String {
        val then = end + 1
        val (or, and) = Pair(then, end)
        return "" + then + "," + listOf(1, 2).map { until -> until + or }.joinToString("|") + "," + and
    }

    @Test
    fun `keyword-named locals and parameters survive the shared rename`() {
        // Core renames a local that some target cannot spell (lua cannot spell `end`), for every target at once; JS
        // must see a consistent program either way.
        assertProbe(
            """
            fun localShapes(end: Int): String {
                val then = end + 1
                val (or, and) = Pair(then, end)
                return "" + then + "," + listOf(1, 2).map { until -> until + or }.joinToString("|") + "," + and
            }

            fun probe(): String = localShapes(4)
            """,
            localShapes(4),
        )
    }

    @Test
    fun `a companion's keyword-named members are reachable`() {
        assertProbe(
            """
            class C {
                companion object {
                    fun repeat(x: Int): Int = x - 1
                }
            }

            fun probe(): String = "" + C.repeat(9)
            """,
            "" + C.repeat(9),
        )
    }
}
