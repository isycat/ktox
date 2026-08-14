package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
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

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val lib =
            KotlinToJsTranspiler::class.java.classLoader
                .getResourceAsStream("ktox_panorama.js")
                ?.readBytes()
                ?.decodeToString()
                ?: File("../ktox-panorama/src/main/resources/ktox_panorama.js").readText()
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + lib + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "collection-eq.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output")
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
