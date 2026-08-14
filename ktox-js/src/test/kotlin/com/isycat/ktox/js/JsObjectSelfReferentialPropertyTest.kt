package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An object property computed FROM ANOTHER MEMBER of the same object.
 *
 * EXECUTED, because the failure is not in the shape of the output: an object literal's `this` is
 * the enclosing scope's, so `maxLevel: this.rows.length` is valid JavaScript that throws the moment
 * the file loads — and in panorama that takes every export in the file with it, so the symptom is
 * "X is not defined" somewhere else entirely.
 */
class JsObjectSelfReferentialPropertyTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-object-self-ref").toFile()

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
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + JSON.stringify(got)); process.exit(1); }\n"
        val scriptFile = File(tempDir, "object-self-ref.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n\n$script")
    }

    @Test
    fun `a property computed from another member loads and answers`() {
        val js =
            transpile(
                """
                object Table {
                    val rows: List<List<Int>> = listOf(listOf(1, 2), listOf(3, 4), listOf(5, 6))
                    val rowCount: Int = rows.size
                }

                fun probe(): Int = Table.rowCount
                """,
            )

        assertProbeAnswers(js, "3")
    }

    @Test
    fun `the object is still frozen`() {
        val js =
            transpile(
                """
                object Table {
                    val rows: List<Int> = listOf(1, 2, 3)
                    val rowCount: Int = rows.size
                }

                fun probe(): String = "${'$'}{Table.rowCount}"
                """,
            )

        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val script =
            "\"use strict\";\n" + js + "\n\n" +
                "if (!Object.isFrozen(Table)) { console.log(\"not frozen\"); process.exit(1); }\n" +
                "if (Table.rowCount !== 3) { console.log(\"size was \" + Table.rowCount); process.exit(1); }\n"
        val scriptFile = File(tempDir, "object-frozen.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "an immutable object must still be frozen:\n$output\n\n$script")
    }

    @Test
    fun `an init block still runs, and can write to the object`() {
        val js =
            transpile(
                """
                object Counter {
                    val base: Int = 10
                    var total: Int = 0

                    init {
                        total = base + 5
                    }
                }

                fun probe(): Int = Counter.total
                """,
            )

        assertProbeAnswers(js, "15")
    }

    @Test
    fun `a member function reached from a property initializer still resolves`() {
        val js =
            transpile(
                """
                object Table {
                    val rows: List<Int> = listOf(4, 5, 6)
                    val first: Int = at(0)

                    fun at(i: Int): Int = rows[i]
                }

                fun probe(): Int = Table.first
                """,
            )

        assertProbeAnswers(js, "4")
    }
}
