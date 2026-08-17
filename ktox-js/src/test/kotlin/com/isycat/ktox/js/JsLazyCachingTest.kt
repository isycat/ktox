package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `by lazy` computes once, whatever the value turns out to be.
 *
 * EXECUTED and COUNTING, because the wrong answer looks right: the memo was "have I got a value
 * yet" spelled as "is the slot still undefined", so a lazy answering null or false recomputed on
 * every read — the value stayed correct, and every side effect in the body happened again.
 */
class JsLazyCachingTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-lazy-caching").toFile()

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
        val file = File(tempDir, "lazy-caching.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output")
    }

    @Test
    fun `a lazy null computes once`() {
        assertProbe(
            """
                var runs = 0

                val cached: String? by lazy {
                    runs += 1
                    null
                }

                fun probe(): String = "" + cached + "/" + cached + "/" + runs
            """,
            "null/null/1",
        )
    }

    @Test
    fun `a lazy false computes once`() {
        assertProbe(
            """
                var runs = 0

                val cached: Boolean by lazy {
                    runs += 1
                    false
                }

                fun probe(): String = "" + cached + "/" + cached + "/" + runs
            """,
            "false/false/1",
        )
    }

    @Test
    fun `a member lazy null computes once`() {
        assertProbe(
            """
                var runs = 0

                class Holder {
                    val cached: String? by lazy {
                        runs += 1
                        null
                    }
                }

                fun probe(): String {
                    val h = Holder()
                    return "" + h.cached + "/" + h.cached + "/" + runs
                }
            """,
            "null/null/1",
        )
    }

    @Test
    fun `a lazy with a real value still caches`() {
        assertProbe(
            """
                var runs = 0

                val cached: Int by lazy {
                    runs += 1
                    7
                }

                fun probe(): String = "" + cached + "/" + cached + "/" + runs
            """,
            "7/7/1",
        )
    }

    @Test
    fun `a companion lazy emits a static accessor and computes once`() {
        // The read site is a STATIC call (`Registry.getEntries()`), so the accessor must be
        // `static` — the instance-method shape was `Registry.getEntries is not a function`.
        assertProbe(
            """
                var runs = 0

                class Registry {
                    companion object {
                        val entries: Int by lazy {
                            runs += 1
                            42
                        }
                    }
                }

                fun probe(): String = "" + Registry.entries + "/" + Registry.entries + "/" + runs
            """,
            "42/42/1",
        )
    }

    @Test
    fun `a companion lazy next to a same-named instance property reads statically`() {
        // Resolution collision: the plural symbol index skipped companion members, so any class
        // declaring an instance `a` made `CompAfter.a` a raw field index — the lazy body never
        // ran and the read answered undefined forever.
        assertProbe(
            """
                var evals = 0

                class InstBefore {
                    val a: Int by lazy {
                        evals += 1
                        1
                    }
                }

                class CompAfter {
                    companion object {
                        val a: Int by lazy {
                            evals += 1
                            2
                        }
                    }
                }

                fun probe(): String {
                    val x = CompAfter.a
                    return "" + x + "/" + evals
                }
            """,
            "2/1",
        )
    }

    @Test
    fun `a companion accessor-bodied property reads statically`() {
        assertProbe(
            """
                class Labeled {
                    companion object {
                        val label: String
                            get() = "L"
                    }
                }

                fun probe(): String = Labeled.label
            """,
            "L",
        )
    }

    @Test
    fun `two instances each compute their own`() {
        assertProbe(
            """
                var runs = 0

                class Holder(val n: Int) {
                    val cached: Int by lazy {
                        runs += 1
                        n
                    }
                }

                fun probe(): String = "" + Holder(1).cached + "/" + Holder(2).cached + "/" + runs
            """,
            "1/2/2",
        )
    }
}
