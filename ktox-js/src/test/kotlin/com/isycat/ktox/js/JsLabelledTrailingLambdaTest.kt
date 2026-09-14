package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A LABELLED trailing lambda (`calls tag@{ … }`) is one argument, EXECUTED under node — the twin of
 * LuaLabelledTrailingLambdaTest, where the argument list passed it twice.
 */
class JsLabelledTrailingLambdaTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-labelled-lambda").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    @Test
    fun `a labelled trailing lambda is passed once`() {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file =
                    File(tempDir, "Test.kt").apply {
                        writeText(
                            """
                            fun calls(extra: String = "none", block: () -> Int): String = "${'$'}extra:${'$'}{block()}"

                            fun probe(): String {
                                val plain = calls { 1 }
                                val labelled = calls tag@{ return@tag 2 }
                                return "${'$'}plain|${'$'}labelled"
                            }
                            """.trimIndent(),
                        )
                    }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "console.log(String(probe()));\n"
        val file = File(tempDir, "labelled-lambda.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText().trim()
        assertEquals(0, process.waitFor(), "node failed:\n$output\n\n$js")
        assertEquals("none:1|none:2", output, "probe() under node:\n$js")
    }
}
