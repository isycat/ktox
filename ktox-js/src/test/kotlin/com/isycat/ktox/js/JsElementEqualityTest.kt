package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A list compares its ELEMENTS the way Kotlin does.
 *
 * EXECUTED, because every wrong answer here is a plausible one: `includes`, `indexOf` and a `Set`
 * all compare with SameValueZero, which is identity for anything that is not a primitive — so a
 * list of data-class instances said it did not hold a value equal to one it holds, and `distinct()`
 * kept both copies. The comparer was emitted beside the class the whole time.
 */
class JsElementEqualityTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-element-equality").toFile()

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
        val lib = KtoxJsRuntime.all
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + lib + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "element-equality.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output")
    }

    @Test
    fun `contains finds an equal instance`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(2)).contains(P(1)).toString()
            """,
            "true",
        )
    }

    @Test
    fun `contains still answers false for a value not held`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(2)).contains(P(3)).toString()
            """,
            "false",
        )
    }

    @Test
    fun `the in operator agrees with contains`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String = (P(1) in listOf(P(1))).toString()
            """,
            "true",
        )
    }

    @Test
    fun `indexOf finds the first equal instance`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(2), P(1)).indexOf(P(1)).toString()
            """,
            "0",
        )
    }

    @Test
    fun `lastIndexOf finds the last`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(2), P(1)).lastIndexOf(P(1)).toString()
            """,
            "2",
        )
    }

    @Test
    fun `distinct collapses equal instances`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(1), P(2)).distinct().size.toString()
            """,
            "2",
        )
    }

    @Test
    fun `a class with no declared equality keeps identity, as Kotlin does`() {
        assertProbe(
            """
                class Handle(val a: Int)

                fun probe(): String = listOf(Handle(1)).contains(Handle(1)).toString()
            """,
            "false",
        )
    }

    @Test
    fun `a list of scalars is unaffected`() {
        assertProbe(
            """
                fun probe(): String =
                    listOf(1, 2).contains(2).toString() + "/" + listOf(1, 1, 2).distinct().size.toString()
            """,
            "true/2",
        )
    }
}
