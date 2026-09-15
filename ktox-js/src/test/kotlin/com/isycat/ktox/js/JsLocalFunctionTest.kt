package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A local `fun` is CALLED BY NAME, EXECUTED on V8.
 *
 * It used to emit as the anonymous form — a bare arrow expression statement with the name thrown
 * away — so every call to it was a ReferenceError on first execution, from a transpile that reported
 * nothing. In panorama that abandons the rest of the frame: a graph whose spline helper was local
 * simply never drew, and the only sign was a console line in the running client.
 */
class JsLocalFunctionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-local-function").toFile()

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
        val js = transpile(source)
        val script =
            """
            "use strict";
            const assert = require("node:assert/strict");

            $js

            assert.strictEqual(String(case0()), ${'"'}$expected${'"'});
            """.trimIndent()
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "the emitted JS did not call the local function:\n${result.output}\n\n$script")
    }

    @Test
    fun `a local function in a top-level function is callable, including from another local one`() {
        assertAnswers(
            """
            fun total(xs: List<Int>, i: Int): Int {
                fun at(k: Int): Int = xs[if (k < 0) 0 else k]

                fun twice(k: Int): Int {
                    return at(k) * 2
                }

                return at(i) + twice(i)
            }

            fun case0(): String = "${'$'}{total(listOf(3, 5, 7), 1)}"
            """,
            "15",
        )
    }

    @Test
    fun `a local function in a class member sees the member's receiver`() {
        assertAnswers(
            """
            class Counter(private val step: Int) {
                fun advance(from: Int): Int {
                    fun next(v: Int) = v + step
                    return next(next(from))
                }
            }

            fun case0(): String = "${'$'}{Counter(4).advance(1)}"
            """,
            "9",
        )
    }

    @Test
    fun `a local function captures the locals declared before it`() {
        assertAnswers(
            """
            fun label(prefix: String, values: List<Int>): String {
                val separator = "/"

                fun render(v: Int): String = prefix + separator + v

                return values.joinToString(",") { render(it) }
            }

            fun case0(): String = label("v", listOf(1, 2))
            """,
            "v/1,v/2",
        )
    }
}
