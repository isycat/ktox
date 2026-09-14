package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A lambda with an implicit `it`, passed to a program function whose parameter is a function type,
 * EXECUTED under node — the twin of CppImplicitItParameterTest, where the call did not compile.
 */
class JsImplicitItParameterTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-implicit-it").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    @Test
    fun `an implicit it lambda is accepted by a function-typed parameter`() {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file =
                    File(tempDir, "Test.kt").apply {
                        writeText(
                            """
                            fun twice(block: (Int) -> Int): Int = block(1) + block(2)

                            inline fun each(xs: List<Int>, block: (Int) -> Unit) {
                                for (x in xs) block(x)
                            }

                            fun probe(): String {
                                var seen = 0
                                each(listOf(4, 5)) { seen += it }
                                val doubled = twice { it * 10 }
                                return "${'$'}seen|${'$'}doubled"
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
        val file = File(tempDir, "implicit-it.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText().trim()
        assertEquals(0, process.waitFor(), "node failed:\n$output\n\n$js")
        assertEquals("9|30", output, "probe() under node:\n$js")
    }
}
