package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `by lazy` computes on FIRST READ, once, and every read answers that value.
 *
 * EXECUTED, because the accessor emitting correctly proves nothing: the defect was at the READ site,
 * which never called it. A read answered the untouched backing field — undefined, forever, with the
 * lazy body never running and nothing raised.
 */
class JsLazyPropertyTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-lazy").toFile()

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
        val script =
            "\"use strict\";\n" + js + "\n\n" +
                "const got = probe();\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + JSON.stringify(got)); process.exit(1); }\n"
        val scriptFile = File(tempDir, "lazy.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n\n$script")
    }

    @Test
    fun `a member lazy answers its value, and computes it once`() {
        val js =
            transpile(
                """
                var evaluations = 0

                fun compute(): Int {
                    evaluations += 1
                    return 42
                }

                class Holder {
                    val value: Int by lazy { compute() }
                }

                fun probe(): String {
                    val holder = Holder()
                    return "${'$'}{holder.value}/${'$'}{holder.value}/${'$'}evaluations"
                }
                """,
            )

        assertProbeAnswers(js, "42/42/1")
    }

    @Test
    fun `a top-level lazy answers its value, and computes it once`() {
        val js =
            transpile(
                """
                var evaluations = 0

                fun compute(): Int {
                    evaluations += 1
                    return 9
                }

                val seed: Int by lazy { compute() }

                fun probe(): String = "${'$'}seed/${'$'}seed/${'$'}evaluations"
                """,
            )

        assertProbeAnswers(js, "9/9/1")
    }

    @Test
    fun `a multi-statement lazy body answers its last expression`() {
        val js =
            transpile(
                """
                var evaluations = 0

                class Holder {
                    val value: Int by lazy {
                        evaluations += 1
                        40 + 2
                    }
                }

                fun probe(): String {
                    val holder = Holder()
                    return "${'$'}{holder.value}/${'$'}{holder.value}/${'$'}evaluations"
                }
                """,
            )

        assertProbeAnswers(js, "42/42/1")
    }

    @Test
    fun `a lazy body reads the constructor parameters of its own object`() {
        val js =
            transpile(
                """
                class Holder(val seed: Int) {
                    val scaled: Int by lazy { seed * 10 }
                }

                fun probe(): String = "${'$'}{Holder(4).scaled}"
                """,
            )

        assertProbeAnswers(js, "40")
    }

    @Test
    fun `an object's lazy answers its value`() {
        val js =
            transpile(
                """
                fun compute(): Int = 7

                object Registry {
                    val entries: Int by lazy { compute() }
                }

                fun probe(): String = "${'$'}{Registry.entries}"
                """,
            )

        assertProbeAnswers(js, "7")
    }
}
