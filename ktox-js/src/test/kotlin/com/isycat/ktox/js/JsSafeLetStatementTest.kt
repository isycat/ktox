package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A statement `x?.let { … }` whose lambda answers nothing, EXECUTED under node — the twin of
 * CppSafeLetStatementTest, where no such statement compiled.
 */
class JsSafeLetStatementTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-safe-let").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    @Test
    fun `a safe let whose lambda answers nothing runs only for a value`() {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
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
        val file = File(tempDir, "safe-let.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText().trim()
        assertEquals(0, process.waitFor(), "node failed:\n$output\n\n$js")
        assertEquals("7", output, "probe() under node:\n$js")
    }
}
