package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * pocket2 KTOX-ISSUES #212's positions: `listOfNotNull` with a null-safe argument as the operand of a
 * `return` inside nested blocks, as a local's initializer, and as the receiver of `.size`, beside a
 * program class that declares a `size` of its own.
 *
 * EXECUTED, because the wrong answers run: an untyped receiver's by-name walk borrowed the program's
 * `Events.size`, so `xs.size` read a field the list does not have and `xs.size + ys.size` was NaN.
 */
class JsListOfNotNullPositionsTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-listofnotnull").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    @Test
    fun `listOfNotNull with a null-safe argument answers in block and expression positions`() {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file =
                    File(tempDir, "Test.kt").apply {
                        writeText(
                            """
                            class Aimed(val asPocketUnit: String?)

                            class Events(val size: Int)

                            fun spreadTargets(events: Events?, aimed: Aimed?): List<String> {
                                if (events == null) {
                                    return listOfNotNull(aimed?.asPocketUnit)
                                }
                                return listOf("battle")
                            }

                            fun nested(events: Events?, aimed: Aimed?): List<String> {
                                if (events != null) {
                                    if (events.size > 0) {
                                        return listOfNotNull(aimed?.asPocketUnit)
                                    }
                                }
                                return emptyList()
                            }

                            fun counted(aimed: Aimed?): Int {
                                val xs = listOfNotNull(aimed?.asPocketUnit)
                                return xs.size + listOfNotNull(aimed?.asPocketUnit).size
                            }

                            fun probe(): String =
                                "" + spreadTargets(null, Aimed("pikachu")).size + ":" + spreadTargets(null, Aimed(null)).size + ":" +
                                    nested(Events(1), Aimed("x")).size + ":" + nested(Events(0), Aimed("x")).size + ":" +
                                    counted(Aimed("x")) + ":" + counted(null)
                            """.trimIndent(),
                        )
                    }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"1:0:1:0:2:0\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "listofnotnull.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected 1:0:1:0:2:0:\n$output\n$js")
    }
}
