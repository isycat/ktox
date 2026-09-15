package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A statement `x?.let { … }` whose lambda answers nothing, EXECUTED on V8 — the twin of
 * CppSafeLetStatementTest, where no such statement compiled.
 */
class JsSafeLetStatementTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-safe-let").toFile()

    @Test
    fun `a safe let whose lambda answers nothing runs only for a value`() {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file =
                    File(tempDir, "Test.kt").apply {
                        writeText(
                            """
                            var seen = 0

                            fun touch(v: Int?) {
                                v?.let { seen += it }
                            }

                            fun probe(): String {
                                touch(3)
                                touch(null)
                                touch(4)
                                return "${'$'}seen"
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
        assertEquals("7", output, "probe() on V8:\n$js")
    }
}
