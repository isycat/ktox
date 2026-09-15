package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Char arithmetic answers characters and distances.
 *
 * EXECUTED, because JS answers something for all of it: `'z' - 'a'` was NaN and `'a' + 1` was the
 * string "a1", which looks like a character right up until it is compared to one.
 */
class JsCharArithmeticTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-char-arithmetic").toFile()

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
        val lib = KtoxJsRuntime.all
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + lib + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "expected $expected:\n${result.output}")
    }

    @Test
    fun `a char difference is the distance between them`() {
        assertProbe(
            """
                fun probe(): String = ('z' - 'a').toString()
            """,
            "25",
        )
    }

    @Test
    fun `a char plus an int is a char`() {
        assertProbe(
            """
                fun probe(): String = ('a' + 1).toString()
            """,
            "b",
        )
    }

    @Test
    fun `a char minus an int is a char`() {
        assertProbe(
            """
                fun probe(): String = ('c' - 1).toString()
            """,
            "b",
        )
    }

    @Test
    fun `an int converts to its character`() {
        assertProbe(
            """
                fun probe(): String = 97.toChar().toString()
            """,
            "a",
        )
    }

    @Test
    fun `a char still reads its code`() {
        assertProbe(
            """
                fun probe(): String = 'a'.code.toString()
            """,
            "97",
        )
    }
}
