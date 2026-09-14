package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Control flow EXECUTED under node: where a `try`, a loop or a jump hands control is only visible by
 * running it. Each probe's `probe()` answers a string built along the path the program took.
 */
class JsControlFlowRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-control-flow").toFile()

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
                "console.log(String(probe()));\n"
        val file = File(tempDir, "control-flow.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText().trim()
        assertEquals(0, process.waitFor(), "node failed:\n$output\n\n$js")
        assertEquals(expected, output, "probe() under node:\n$js")
    }

    @Test
    fun `a try with only a finally runs the finally on every exit`() {
        // With no catch the emitter dropped the `try` keyword and left a bare `finally` after the body:
        // a SyntaxError that took the whole file down.
        assertProbe(
            """
            var trail = ""

            fun work(fail: Boolean): Int {
                try {
                    trail += "body;"
                    if (fail) return 1
                    trail += "after;"
                } finally {
                    trail += "finally;"
                }
                return 2
            }

            fun risky(fail: Boolean): String {
                var out = "start"
                try {
                    try {
                        if (fail) throw IllegalStateException("boom")
                        out += ":ok"
                    } finally {
                        out += ":cleanup"
                    }
                } catch (e: IllegalStateException) {
                    out += ":caught"
                }
                return out
            }

            fun probe(): String {
                val a = work(false)
                val b = work(true)
                return "${'$'}a,${'$'}b,${'$'}trail|" + risky(false) + "|" + risky(true)
            }
            """,
            "2,1,body;after;finally;body;finally;|start:ok:cleanup|start:cleanup:caught",
        )
    }
}
