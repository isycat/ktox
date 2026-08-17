package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A top-level accessor-bodied property reads AND writes through its free accessor functions.
 *
 * EXECUTED because the write half looked clean and was not: a bare `top = v` asked the language
 * module for an implicit receiver, and `this.setTop(v)` inside a top-level function is a
 * TypeError in strict mode — there is no receiver, the accessor is a free function.
 */
class JsTopLevelAccessorPropertyTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-top-accessor").toFile()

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
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.lib + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "top-accessor.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output")
    }

    @Test
    fun `a top-level var with accessor bodies writes through its setter`() {
        assertProbe(
            """
                var store = "10"

                var top: String
                    get() = store
                    set(value) {
                        store = "wrote:" + value
                    }

                fun probe(): String {
                    val before = top
                    top = "3"
                    return before + "/" + top
                }
            """,
            "10/wrote:3",
        )
    }
}
