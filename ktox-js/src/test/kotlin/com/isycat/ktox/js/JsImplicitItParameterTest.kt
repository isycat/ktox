package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A lambda with an implicit `it`, passed to a program function whose parameter is a function type,
 * EXECUTED on V8 — the twin of CppImplicitItParameterTest, where the call did not compile.
 */
class JsImplicitItParameterTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-implicit-it").toFile()

    @Test
    fun `an implicit it lambda is accepted by a function-typed parameter`() {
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
        val result = V8TestEngine.run(script)
        val output = result.output.trim()
        assertEquals(0, result.exitCode, "V8 failed:\n$output\n\n$js")
        assertEquals("9|30", output, "probe() on V8:\n$js")
    }
}
