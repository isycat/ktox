package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Two shapes the JS emitter shipped silently wrong: a `vararg` parameter (declared plain, the
 * first argument was iterated as if it were the array) and an extension property on a Kotlin
 * builtin receiver (a receiverless getter no read site could reach; every read `undefined`).
 * Executed under node.
 */
class JsVarargAndBuiltinExtensionPropertyTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-vararg-builtin-ext").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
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
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "vararg-builtin-ext.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n$js")
    }

    @Test
    fun `a vararg parameter is the array of every argument, free or member`() {
        assertProbe(
            """
            fun sum(vararg xs: Int): Int {
                var s = 0
                for (x in xs) s += x
                return s
            }

            class Picker {
                fun chooses(vararg options: String): String {
                    val rows = mutableListOf<String>()
                    for (option in options) rows.add(option)
                    return rows.joinToString("|") + ":" + options.size
                }
            }

            fun probe(): String = sum(1, 2, 3).toString() + " " + Picker().chooses("a", "b") + " " + sum()
            """,
            "6 a|b:2 0",
        )
    }

    @Test
    fun `an extension property on a builtin receiver reads through its free getter`() {
        assertProbe(
            """
            val String.shout: String
                get() = this + "!"

            val Int.twice: Int
                get() = this * 2

            class Row(val text: String)

            val String.row: Row
                get() = Row(this)

            fun probe(): String {
                val s = "hey"
                return "hi".shout + " " + s.shout + " " + 21.twice + " " + "x".row.text
            }
            """,
            "hi! hey! 42 x",
        )
    }
}
