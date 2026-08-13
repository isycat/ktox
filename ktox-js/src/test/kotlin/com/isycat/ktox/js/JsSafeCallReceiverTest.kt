package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A safe call evaluates its RECEIVER ONCE, EXECUTED under node.
 *
 * JS has no and-then idiom, so `a?.b` becomes a ternary that names the receiver twice — and a receiver
 * that DOES something did it twice. `next()?.let { … }` advanced two steps per call and
 * `createPanel()?.also { … }` built two panels and dropped one, in both cases with the visible answer
 * still right, which is why this executes and counts instead of reading the emitted text.
 */
class JsSafeCallReceiverTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-safe-receiver").toFile()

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

    /** Transpiles `case0()` and asserts, under node, that it answers [expected]. */
    private fun assertAnswers(
        source: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val js = transpile(source)
        val script =
            """
            "use strict";
            const assert = require("node:assert/strict");

            $js

            assert.strictEqual(String(case0()), ${'"'}$expected${'"'});
            """.trimIndent()
        val scriptFile = File(tempDir, "safe-receiver-check.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "the emitted JS did not evaluate the receiver once:\n$output\n\n$script")
    }

    private val counterPrelude =
        """
        var calls = 0

        fun next(): String? {
            calls += 1
            return "x"
        }
        """

    @Test
    fun `a scope function on a call receiver calls it once`() {
        assertAnswers(
            """
            $counterPrelude

            fun case0(): Int {
                next()?.let { it.length }
                next()?.also { it.length }
                return calls
            }
            """,
            "2",
        )
    }

    @Test
    fun `a chained safe member read on a call receiver calls it once`() {
        assertAnswers(
            """
            $counterPrelude

            fun case0(): Int {
                val length = next()?.length
                return calls * 10 + (length ?: 0)
            }
            """,
            "11",
        )
    }

    @Test
    fun `a safe member CALL on a call receiver calls it once`() {
        assertAnswers(
            """
            $counterPrelude

            fun case0(): Int {
                val upper = next()?.uppercase()
                return calls * 10 + (upper?.length ?: 0)
            }
            """,
            "11",
        )
    }

    @Test
    fun `a safe call on a list element read calls the read once`() {
        assertAnswers(
            """
            var reads = 0

            fun items(): List<String> {
                reads += 1
                return listOf("axe")
            }

            fun case0(): Int {
                items().firstOrNull()?.let { it.length }
                return reads
            }
            """,
            "1",
        )
    }
}
