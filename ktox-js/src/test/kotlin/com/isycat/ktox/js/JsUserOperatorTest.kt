package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A user-defined operator is the call Kotlin defines it to be.
 *
 * EXECUTED, because JS answers something for every one of these: `a + b` coerced both operands with
 * toString and concatenated them, and `a > b` compared "(2,0)" against "(10,0)" as strings — the
 * wrong answer, with no error, from a class whose operator is right there in the source.
 */
class JsUserOperatorTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-user-operator").toFile()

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
        val file = File(tempDir, "user-operator.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output")
    }

    @Test
    fun `plus calls the member`() {
        assertProbe(
            """
                class V3(val x: Int, val y: Int) {
                    operator fun plus(o: V3): V3 = V3(x + o.x, y + o.y)
                    operator fun minus(o: V3): V3 = V3(x - o.x, y - o.y)
                    operator fun times(n: Int): V3 = V3(x * n, y * n)
                    override fun toString(): String = "(" + x + "," + y + ")"
                }

                fun probe(): String = (V3(1, 2) + V3(3, 4)).toString()
            """,
            "(4,6)",
        )
    }

    @Test
    fun `minus calls the member`() {
        assertProbe(
            """
                class V3(val x: Int, val y: Int) {
                    operator fun plus(o: V3): V3 = V3(x + o.x, y + o.y)
                    operator fun minus(o: V3): V3 = V3(x - o.x, y - o.y)
                    operator fun times(n: Int): V3 = V3(x * n, y * n)
                    override fun toString(): String = "(" + x + "," + y + ")"
                }

                fun probe(): String = (V3(3, 4) - V3(1, 2)).toString()
            """,
            "(2,2)",
        )
    }

    @Test
    fun `times calls the member`() {
        assertProbe(
            """
                class V3(val x: Int, val y: Int) {
                    operator fun plus(o: V3): V3 = V3(x + o.x, y + o.y)
                    operator fun minus(o: V3): V3 = V3(x - o.x, y - o.y)
                    operator fun times(n: Int): V3 = V3(x * n, y * n)
                    override fun toString(): String = "(" + x + "," + y + ")"
                }

                fun probe(): String = (V3(1, 2) * 3).toString()
            """,
            "(3,6)",
        )
    }

    @Test
    fun `greater-than goes through compareTo`() {
        assertProbe(
            """
                class Vec(val x: Int) {
                    operator fun compareTo(o: Vec): Int = x - o.x
                }

                fun probe(): String = (Vec(2) > Vec(10)).toString()
            """,
            "false",
        )
    }

    @Test
    fun `less-than-or-equal goes through compareTo`() {
        assertProbe(
            """
                class Vec(val x: Int) {
                    operator fun compareTo(o: Vec): Int = x - o.x
                }

                fun probe(): String = (Vec(2) <= Vec(10)).toString()
            """,
            "true",
        )
    }

    @Test
    fun `plain arithmetic is untouched`() {
        assertProbe(
            """

                fun probe(): String = (2 + 3).toString() + "/" + (7 > 3).toString()
            """,
            "5/true",
        )
    }

    @Test
    fun `string concatenation is untouched`() {
        assertProbe(
            """

                fun probe(): String = "a" + "b"
            """,
            "ab",
        )
    }
    @Test
    fun `the get operator answers through the member`() {
        assertProbe(
            """
                class V3(val x: Int, val y: Int) {
                    operator fun get(i: Int): Int = if (i == 0) x else y
                }

                fun probe(): String {
                    val a = V3(7, 8)
                    return "" + a[0] + a[1]
                }
            """,
            "78",
        )
    }

    @Test
    fun `the set operator answers through the member`() {
        assertProbe(
            """
                class Slots {
                    var first: Int = 0
                    var second: Int = 0

                    operator fun set(i: Int, v: Int) {
                        if (i == 0) first = v else second = v
                    }
                }

                fun probe(): String {
                    val s = Slots()
                    s[0] = 4
                    s[1] = 5
                    return "" + s.first + s.second
                }
            """,
            "45",
        )
    }

    @Test
    fun `plain list indexing is untouched`() {
        assertProbe(
            """
                fun probe(): String = listOf("a", "b")[1]
            """,
            "b",
        )
    }
    @Test
    fun `an implicit invoke calls the member`() {
        assertProbe(
            """
                class Doubler {
                    operator fun invoke(n: Int): Int = n * 2
                }

                fun probe(): String {
                    val d = Doubler()
                    return "" + d(3) + d.invoke(4)
                }
            """,
            "68",
        )
    }

    @Test
    fun `an implicit invoke on a NATIVE callable stays a plain call`() {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file =
                    File(tempDir, "Test.kt").apply {
                        writeText(
                            """
                            import game.compiledDollar

                            fun probe(): String = compiledDollar("#Root")
                            """.trimIndent(),
                        )
                    }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        assertTrue(".invoke" !in js, "a native callable took the member form:\n$js")
        val script =
            "\"use strict\";\nvar probeDollar = function (s) { return \"found:\" + s; };\n" +
                KtoxJsRuntime.all + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"found:#Root\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "native-invoke.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected found:#Root:\n$output")
    }

    @Test
    fun `a plain function call is untouched`() {
        assertProbe(
            """
                fun twice(n: Int): Int = n * 2

                fun probe(): String = twice(3).toString()
            """,
            "6",
        )
    }
}
