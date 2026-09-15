package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A LABELLED trailing lambda (`calls tag@{ … }`) is one argument, EXECUTED on V8 — the twin of
 * LuaLabelledTrailingLambdaTest, where the argument list passed it twice.
 */
class JsLabelledTrailingLambdaTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-labelled-lambda").toFile()

    @Test
    fun `a labelled trailing lambda is passed once`() {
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
        val result = V8TestEngine.run(script)
        val output = result.output.trim()
        assertEquals(0, result.exitCode, "V8 failed:\n$output\n\n$js")
        assertEquals("none:1|none:2", output, "probe() on V8:\n$js")
    }
}
