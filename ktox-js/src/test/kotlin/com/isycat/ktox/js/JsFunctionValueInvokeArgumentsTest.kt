package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Calls through a function value EXECUTED on V8, with a program class's `operator fun invoke` in the same source set.
 * The Lua twin looked a function type's `invoke` parameters up by name, found that class's, and padded the call.
 */
class JsFunctionValueInvokeArgumentsTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-function-value-arguments").toFile()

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
        val script = "\"use strict\";\n" + KtoxJsRuntime.all + "\n" + js + "\nconsole.log(String(probe()));\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "V8 failed:\n${result.output}\n\n$js")
        assertEquals(expected, result.output.trim(), "probe() on V8:\n$js")
    }

    @Test
    fun `a call through a function value passes exactly its own arguments`() {
        assertProbe(
            """
            class Speaker {
                operator fun invoke(text: String, a: Int = 0, b: Int = 0, c: Int = 0): String = text + (a + b + c)
            }

            fun probe(): String {
                val add: ((Int, Int) -> Int)? = { a, b -> a + b }
                val twice: (Int, () -> Int) -> Int = { a, f -> a + f() + f() }
                val maybeTwice: ((Int, () -> Int) -> Int)? = twice
                return listOf(
                    add?.invoke(2, 3),
                    twice.invoke(1) { 2 },
                    maybeTwice?.invoke(1) { 3 },
                    Speaker()("hi", 1),
                    Speaker().invoke("yo"),
                ).joinToString("|")
            }
            """,
            "5|5|7|hi1|yo0",
        )
    }
}
