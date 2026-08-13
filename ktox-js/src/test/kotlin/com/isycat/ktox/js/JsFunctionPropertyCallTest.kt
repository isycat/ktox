package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A FUNCTION-TYPED PROPERTY is called through, not dispatched to, EXECUTED under node.
 *
 * `listener?.invoke(true)` emitted `listener.invoke(true)` — a JS function has no `.invoke`, so the
 * handler died on its first call; and a bare `required(true)` inside the class emitted a receiverless
 * global that nothing declares. Both are TypeErrors, and in panorama a TypeError abandons the rest of
 * the frame, so the visible symptom was a panel that stopped updating rather than an error anyone saw.
 */
class JsFunctionPropertyCallTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-function-property").toFile()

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
        val scriptFile = File(tempDir, "function-property-check.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "the emitted JS did not call the stored function:\n$output\n\n$script")
    }

    @Test
    fun `a nullable function property fires through safe invoke`() {
        assertAnswers(
            """
            class Holder {
                var seen: String = ""
                var listener: ((String) -> Unit)? = null

                fun fire() {
                    listener?.invoke("a")
                }
            }

            fun case0(): String {
                val h = Holder()
                h.fire()
                h.listener = { s -> h.seen += s }
                h.fire()
                h.fire()
                return h.seen
            }
            """,
            "aa",
        )
    }

    @Test
    fun `a safe invoke used as a VALUE answers what the function answered`() {
        assertAnswers(
            """
            class Holder {
                var mapper: ((Int) -> Int)? = null

                fun map(v: Int): Int? = mapper?.invoke(v)
            }

            fun case0(): String {
                val h = Holder()
                val before = h.map(2)
                h.mapper = { v -> v * 3 }
                return "${'$'}before/${'$'}{h.map(2)}"
            }
            """,
            "null/6",
        )
    }

    @Test
    fun `a bare call to a function-typed property targets the implicit receiver`() {
        assertAnswers(
            """
            class Holder(private val decorate: (String) -> String) {
                private val exclaim: (String) -> String = { s -> s + "!" }

                fun run(s: String): String = exclaim(decorate(s))
            }

            fun case0(): String = Holder({ s -> "<" + s + ">" }).run("axe")
            """,
            "<axe>!",
        )
    }
}
