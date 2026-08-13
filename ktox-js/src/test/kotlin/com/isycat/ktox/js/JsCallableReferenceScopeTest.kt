package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A bare `::name` binds to the declaration it is WRITTEN IN, even when another one shares the name.
 *
 * EXECUTED, because the broken emission is a well-formed call to a real function: the reference
 * emitted the OTHER declaration's member, which took the argument, returned, and did nothing.
 */
class JsCallableReferenceScopeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-ref-scope").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    /** Runs `probe()` under node and asserts what it answers. */
    private fun assertProbeAnswers(
        js: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val script =
            "\"use strict\";\n" + js + "\n\n" +
                "const got = probe();\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + JSON.stringify(got)); process.exit(1); }\n"
        val scriptFile = File(tempDir, "ref-scope.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n\n$script")
    }

    @Test
    fun `an object's own member wins over another object's member of the same name`() {
        val js =
            transpile(
                """
                fun register(listener: (String) -> String): (String) -> String = listener

                object Machine {
                    fun handle(event: String): String = "machine:${'$'}event"
                }

                object Mode {
                    fun handle(event: String): String = "mode:${'$'}event"

                    fun boot(): String = register(::handle)("go")
                }

                fun probe(): String = Mode.boot()
                """,
            )

        assertProbeAnswers(js, "mode:go")
    }

    @Test
    fun `a top-level function of the same name does not capture an object's reference`() {
        val js =
            transpile(
                """
                fun register(listener: (String) -> String): (String) -> String = listener

                fun handle(event: String): String = "top:${'$'}event"

                object Mode {
                    fun handle(event: String): String = "mode:${'$'}event"

                    fun boot(): String = register(::handle)("go")
                }

                fun probe(): String = Mode.boot()
                """,
            )

        assertProbeAnswers(js, "mode:go")
    }
}
