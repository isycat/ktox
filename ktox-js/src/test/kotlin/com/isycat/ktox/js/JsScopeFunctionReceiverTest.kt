package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A scope function's receiver EXECUTED on V8: `apply` and `also` hand their lambda the receiver they were called on.
 * They bound it under the lambda's parameter name, so a receiver spelled the same way read itself before
 * initialization: `apply` inside an extension function wrote `const self = self`, and `it.also { … }` wrote
 * `const it = it`. Both threw a ReferenceError only when they ran, so no load check saw them.
 */
class JsScopeFunctionReceiverTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-scope-receiver").toFile()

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
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "console.log(String(probe()));\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "V8 failed:\n${result.output}\n\n$js")
        assertEquals(expected, result.output.trim(), "probe() on V8:\n$js")
    }

    @Test
    fun `apply and also on a receiver spelled like their parameter answer that receiver`() {
        assertProbe(
            """
            class Step {
                var sound: String = ""
            }

            infix fun Step.sound(handle: String): Step = apply { sound = handle }

            fun Step.loud(): Step = also { it.sound = it.sound + "!" }

            fun probe(): String {
                val a = (Step() sound "boom").loud().sound
                val b = listOf(Step()).map { it.also { it.sound = "y" } }.first().sound
                return "${'$'}a|${'$'}b"
            }
            """,
            "boom!|y",
        )
    }
}
