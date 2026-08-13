package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Division by a lambda parameter over an INTEGER RANGE truncates, as Kotlin's does.
 *
 * EXECUTED, because a float divide here answers a number, not an error: the fraction indexes a list
 * at 0.125 (undefined), rounds a position half a pixel out, or measures a width of NaN — and every
 * one of those is a picture that is wrong rather than a build that failed.
 */
class JsRangeLambdaIntegerDivisionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-range-int-div").toFile()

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

    private fun assertProbeAnswers(
        js: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        // The range helpers `a..b` / `a until b` lower to, which live in the runtime lib every
        // layout includes.
        val prelude =
            "function ktox_rangeTo(from, to) { const r = []; for (let i = from; i <= to; i++) r.push(i); return r; }\n" +
                "function ktox_rangeUntil(from, to) { const r = []; for (let i = from; i < to; i++) r.push(i); return r; }\n"
        val script =
            "\"use strict\";\n" + prelude + js + "\n\n" +
                "const got = probe();\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + JSON.stringify(got)); process.exit(1); }\n"
        val scriptFile = File(tempDir, "range-int-div.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n\n$script")
    }

    @Test
    fun `a named range parameter divides as an integer`() {
        val js =
            transpile(
                """
                private const val PER_SPAN = 4

                fun probe(): String = (0..8).map { step -> step / PER_SPAN }.joinToString(",")
                """,
            )

        assertProbeAnswers(js, "0,0,0,0,1,1,1,1,2")
    }

    @Test
    fun `the implicit it divides as an integer too`() {
        val js =
            transpile(
                """
                fun probe(): String = (0 until 6).map { it / 2 }.joinToString(",")
                """,
            )

        assertProbeAnswers(js, "0,0,1,1,2,2")
    }

    @Test
    fun `a range parameter indexes a list at a whole position`() {
        val js =
            transpile(
                """
                private const val PER_SPAN = 4

                fun probe(): String {
                    val odds = listOf(10, 20, 30)
                    return (0..8).map { step -> odds[step / PER_SPAN] }.joinToString(",")
                }
                """,
            )

        assertProbeAnswers(js, "10,10,10,10,20,20,20,20,30")
    }
}
