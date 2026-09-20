package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An ELVIS whose value is a String concatenates, EXECUTED on V8.
 *
 * The twin of LuaElvisStringConcatTest, where the bug was: lua spells concatenation `..` and `+` is arithmetic, and
 * the emitter answered "not a String" for every binary that was not itself a `+` chain. JS spells both `+` as Kotlin
 * does, so it is expected to have been right all along - which is a claim until something executes it.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class JsElvisStringConcatTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-elvis-concat").toFile()

    private fun probe(body: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val source = "fun probe(): String {\n" + body.trimIndent() + "\n}\n"
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val result =
            V8TestEngine.run(
                listOf(
                    "\"use strict\";",
                    "var $ = { Msg: function () {} };",
                    KtoxJsRuntime.all,
                    js,
                    "console.log(String(probe()));",
                    "",
                ).joinToString(System.lineSeparator()),
            )
        return if (result.exitCode == 0) result.output.trim() else "!! ${result.output}"
    }

    @Test
    fun `an elvis answering a String concatenates with a number`() {
        val missing: String? = null
        val there: String? = "yes"
        val n = 2
        assertEquals(
            (missing ?: "-") + n + ((there ?: "-") + n),
            probe(
                """
                val missing: String? = null
                val there: String? = "yes"
                val n = 2
                return (missing ?: "-") + n + ((there ?: "-") + n)
                """,
            ),
        )
    }

    @Test
    fun `an elvis answering a String concatenates with a boolean`() {
        val missing: String? = null
        val flag = true
        assertEquals(
            (missing ?: "-") + flag,
            probe(
                """
                val missing: String? = null
                val flag = true
                return (missing ?: "-") + flag
                """,
            ),
        )
    }

    @Test
    fun `an elvis on the RIGHT of a plus concatenates too`() {
        val missing: String? = null
        val n = 7
        assertEquals(
            n.toString() + (missing ?: "-"),
            probe(
                """
                val missing: String? = null
                val n = 7
                return n.toString() + (missing ?: "-")
                """,
            ),
        )
    }
}
