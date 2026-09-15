package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Kotlin's `==` between two COLLECTIONS compares CONTENTS.
 *
 * EXECUTED, because `===` answers a boolean too: two separately-built collections holding the same
 * values compared false with nothing raised, and a guard written against that comparison never
 * fired. pocket2's tier graph repainted on every shop event for exactly this reason.
 */
class JsCollectionEqualityTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-collection-eq").toFile()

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
    fun `two lists built apart are equal by contents`() {
        assertProbe("fun probe(): String = (listOf(1, 2, 3) == listOf(1, 2, 3)).toString()", "true")
    }

    @Test
    fun `lists that differ are not equal`() {
        assertProbe("fun probe(): String = (listOf(1, 2) == listOf(1, 3)).toString()", "false")
        assertProbe("fun probe(): String = (listOf(1, 2) == listOf(1, 2, 3)).toString()", "false")
    }

    @Test
    fun `not-equals answers the other way`() {
        assertProbe("fun probe(): String = (listOf(1, 2) != listOf(1, 2)).toString()", "false")
    }

    @Test
    fun `empty lists are equal`() {
        assertProbe("fun probe(): String = (listOf<Int>() == listOf<Int>()).toString()", "true")
    }

    @Test
    fun `nested lists compare by contents`() {
        assertProbe(
            "fun probe(): String = (listOf(listOf(1), listOf(2)) == listOf(listOf(1), listOf(2))).toString()",
            "true",
        )
    }

    @Test
    fun `maps compare by key and value`() {
        assertProbe("""fun probe(): String = (mapOf("a" to 1) == mapOf("a" to 1)).toString()""", "true")
        assertProbe("""fun probe(): String = (mapOf("a" to 1) == mapOf("a" to 2)).toString()""", "false")
    }

    @Test
    fun `sets compare by membership`() {
        assertProbe("fun probe(): String = (setOf(1, 2) == setOf(2, 1)).toString()", "true")
    }

    @Test
    fun `a list held in a variable still compares by contents`() {
        assertProbe(
            """
            fun probe(): String {
                val a: List<Int> = listOf(4, 5)
                val b: List<Int> = listOf(4, 5)
                return (a == b).toString()
            }
            """,
            "true",
        )
    }
}
