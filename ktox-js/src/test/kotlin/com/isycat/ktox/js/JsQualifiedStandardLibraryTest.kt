package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A standard library call spelled with its package and no import, EXECUTED on V8. Every target maps the standard library's
 * modules from a file's imports, so `kotlin.random.Random.nextInt(1, 2)` never met JS's `Random` lowering and went out as
 * a method on a `kotlin` global, a ReferenceError the first time it ran.
 */
class JsQualifiedStandardLibraryTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-qualified-stdlib").toFile()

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
    fun `standard library calls spelled with their package reach the standard library`() {
        assertProbe(
            """
            fun probe(): String {
                val roll = kotlin.random.Random.nextInt(1, 2)
                val magnitude = kotlin.math.abs(-3)
                val larger = kotlin.math.max(2, 5)
                val count = kotlin.collections.listOf(1, 2, 3).size
                return "" + roll + "," + magnitude + "," + larger + "," + count
            }
            """,
            "1,3,5,3",
        )
    }
}
