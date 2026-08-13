package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A stdlib call whose callback is a function VALUE — `glow?.let(body::addClass)`, `xs.mapIndexed(::pair)` —
 * rather than a lambda literal, EXECUTED under node.
 *
 * Every case here emitted `()` before: an empty callee, which is a SyntaxError, which in panorama
 * abandons the whole script and takes the panel with it. The emitters assumed a trailing lambda and
 * had nothing to render without one — `glow?.let(body::addClass)` became `(glow != null ? ()(glow) :
 * null)` and the shop card stopped existing. Nothing in the build said so; only loading it did.
 *
 * Each expectation is the answer the same Kotlin gives in this test JVM.
 */
class JsFunctionValueArgumentTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-function-value-arg").toFile()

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

    /** Transpiles `case0()` and asserts, under node in strict mode, that it answers [expected]. */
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
        val scriptFile = File(tempDir, "function-value-check.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "the emitted JS did not answer what Kotlin answers:\n$output\n\n$script")
    }

    @Test
    fun `let and also take a BOUND member reference`() {
        class Log {
            val seen = mutableListOf<String>()

            fun add(name: String) {
                seen.add(name)
            }
        }

        val log = Log()
        val glow: String? = "UpgradeGlow"
        glow?.let(log::add)
        val alsoAnswer = "Rare".also(log::add)
        assertAnswers(
            """
            class Log {
                val seen: MutableList<String> = mutableListOf()

                fun add(name: String) {
                    seen.add(name)
                }
            }

            fun case0(): String {
                val log = Log()
                val glow: String? = "UpgradeGlow"
                glow?.let(log::add)
                val alsoAnswer = "Rare".also(log::add)
                return log.seen.joinToString(",") + "|" + alsoAnswer
            }
            """,
            log.seen.joinToString(",") + "|" + alsoAnswer,
        )
    }

    @Test
    fun `let takes a TOP-LEVEL function reference and answers its result`() {
        assertAnswers(
            """
            fun shout(name: String): String = name + "!"

            fun case0(): String {
                val glow: String? = "Legendary"
                return glow?.let(::shout) ?: "none"
            }
            """,
            "Legendary!",
        )
    }

    @Test
    fun `takeIf and takeUnless take a predicate reference`() {
        val kept = "axe".takeIf(::isShort)
        val dropped = "juggernaut".takeUnless(::isShort)
        assertAnswers(
            """
            fun isShort(name: String): Boolean = name.length < 5

            fun case0(): String {
                val kept = "axe".takeIf(::isShort)
                val dropped = "juggernaut".takeUnless(::isShort)
                return "${'$'}kept/${'$'}dropped"
            }
            """,
            "$kept/$dropped",
        )
    }

    @Test
    fun `the *Indexed family hands a function value Kotlin's index FIRST`() {
        val labels = listOf("a", "b", "c")
        val mapped = labels.mapIndexed(::label)
        val filtered = labels.filterIndexed(::isEven)
        assertAnswers(
            """
            fun label(index: Int, value: String): String = "${'$'}index:${'$'}value"

            fun isEven(index: Int, value: String): Boolean = index % 2 == 0

            fun case0(): String {
                val labels = listOf("a", "b", "c")
                return labels.mapIndexed(::label).joinToString(",") + "|" + labels.filterIndexed(::isEven).joinToString(",")
            }
            """,
            mapped.joinToString(",") + "|" + filtered.joinToString(","),
        )
    }

    @Test
    fun `forEachIndexed hands a function value Kotlin's index FIRST`() {
        val seen = mutableListOf<String>()
        listOf("x", "y").forEachIndexed { i, v -> seen.add("$i:$v") }
        assertAnswers(
            """
            fun case0(): String {
                val seen = mutableListOf<String>()
                val record = { index: Int, value: String -> seen.add("${'$'}index:${'$'}value") }
                listOf("x", "y").forEachIndexed(record)
                return seen.joinToString(",")
            }
            """,
            seen.joinToString(","),
        )
    }
}

private fun isShort(name: String): Boolean = name.length < 5

private fun label(
    index: Int,
    value: String,
): String = "$index:$value"

private fun isEven(
    index: Int,
    value: String,
): Boolean = index % 2 == 0
