package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A jump-elvis where it only SOMETIMES runs, or where its value is the value of its block, EXECUTED on V8.
 *
 * The lowering is core's, so this backend shared lua's defects: an if-branch or brace-less loop body lifted
 * `f(x) ?: return` above the whole statement, and a lambda whose last statement is a jump-elvis lost its value. See
 * the lua twin, LuaJumpElvisBranchTest, for the shapes in full.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class JsJumpElvisBranchTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-jump-elvis-branch").toFile()

    private val prelude =
        """
        var calls = 0

        fun f(x: Int?): Int? {
            calls++
            return x
        }

        fun half(n: Int): Int? = if (n % 2 == 0) n / 2 else null
        """.trimIndent()

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(prelude + "\n\n" + source.trimIndent() + "\n") }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        val js = transpile(source)
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "console.log(String(probe()));\n"
        val result = V8TestEngine.run(script)
        val output = result.output.trim()
        assertEquals(0, result.exitCode, "V8 failed:\n$output\n\n$js")
        assertEquals(expected, output, "probe() on V8:\n$js")
    }

    // The same functions, answered by this JVM's Kotlin.
    private var calls = 0

    private fun f(x: Int?): Int? {
        calls++
        return x
    }

    private fun half(n: Int): Int? = if (n % 2 == 0) n / 2 else null

    private fun ifBranch(
        c: Boolean,
        x: Int?,
    ): String {
        calls = 0
        val h = if (c) f(x) ?: return "ret/$calls" else 7
        return "$h/$calls"
    }

    private fun whenEntry(
        k: Int,
        x: Int?,
    ): String {
        calls = 0
        val h =
            when (k) {
                1 -> f(x) ?: return "ret/$calls"
                else -> 7
            }
        return "$h/$calls"
    }

    private fun statementIf(
        c: Boolean,
        x: Int?,
    ): String {
        calls = 0
        if (c) f(x) ?: return "ret/$calls" else calls += 10
        return "done/$calls"
    }

    @Test
    fun `an if-branch jump-elvis runs only on its own branch`() {
        assertProbe(
            """
            fun ifBranch(c: Boolean, x: Int?): String {
                calls = 0
                val h = if (c) f(x) ?: return "ret/" + calls else 7
                return "" + h + "/" + calls
            }

            fun probe(): String =
                ifBranch(true, 5) + "|" + ifBranch(true, null) + "|" + ifBranch(false, 5) + "|" + ifBranch(false, null)
            """,
            ifBranch(true, 5) + "|" + ifBranch(true, null) + "|" + ifBranch(false, 5) + "|" + ifBranch(false, null),
        )
    }

    @Test
    fun `a when-entry jump-elvis runs only on its own entry`() {
        assertProbe(
            """
            fun whenEntry(k: Int, x: Int?): String {
                calls = 0
                val h = when (k) {
                    1 -> f(x) ?: return "ret/" + calls
                    else -> 7
                }
                return "" + h + "/" + calls
            }

            fun probe(): String =
                whenEntry(1, 5) + "|" + whenEntry(1, null) + "|" + whenEntry(2, 5) + "|" + whenEntry(2, null)
            """,
            whenEntry(1, 5) + "|" + whenEntry(1, null) + "|" + whenEntry(2, 5) + "|" + whenEntry(2, null),
        )
    }

    @Test
    fun `a statement if keeps its jump-elvis on its own branch`() {
        assertProbe(
            """
            fun statementIf(c: Boolean, x: Int?): String {
                calls = 0
                if (c) f(x) ?: return "ret/" + calls else calls += 10
                return "done/" + calls
            }

            fun probe(): String = statementIf(true, 5) + "|" + statementIf(true, null) + "|" + statementIf(false, 5)
            """,
            statementIf(true, 5) + "|" + statementIf(true, null) + "|" + statementIf(false, 5),
        )
    }

    @Test
    fun `a loop body without braces keeps its jump-elvis inside the loop`() {
        var total = 0
        for (x in listOf(1, 2, 3, 4)) total += half(x) ?: continue
        assertProbe(
            """
            fun probe(): String {
                var total = 0
                for (x in listOf(1, 2, 3, 4)) total += half(x) ?: continue
                return "" + total
            }
            """,
            "" + total,
        )
    }

    @Test
    fun `a lambda's last-statement jump-elvis keeps its value`() {
        assertProbe(
            """
            fun probe(): String =
                listOf(1, 2, 3).map { half(it) ?: return@map 0 }.joinToString(",") + "|" +
                    listOf(2, 4).map { half(it) ?: throw IllegalStateException() }.joinToString(",")
            """,
            listOf(1, 2, 3).map { half(it) ?: return@map 0 }.joinToString(",") + "|" +
                listOf(2, 4).map { half(it) ?: throw IllegalStateException() }.joinToString(","),
        )
    }

    private fun safeArg(
        a: Int?,
        x: Int?,
    ): String {
        val h = a?.plus(f(x) ?: return "ret")
        return "" + h
    }

    private fun safeArgExpected(): String {
        calls = 0
        val first = safeArg(null, 5) + "/" + calls
        val second = safeArg(2, null) + "/" + calls
        val third = safeArg(2, 3) + "/" + calls
        return first + "|" + second + "|" + third
    }

    @Test
    fun `a jump-elvis in a safe call's argument runs only when the receiver is not null`() {
        assertProbe(
            """
            fun safeArg(a: Int?, x: Int?): String {
                val h = a?.plus(f(x) ?: return "ret")
                return "" + h
            }

            fun probe(): String {
                calls = 0
                val first = safeArg(null, 5) + "/" + calls
                val second = safeArg(2, null) + "/" + calls
                val third = safeArg(2, 3) + "/" + calls
                return first + "|" + second + "|" + third
            }
            """,
            safeArgExpected(),
        )
    }
}
