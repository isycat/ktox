package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A compound assignment's TARGET runs its effect once, EXECUTED on V8.
 *
 * The twin of LuaCompoundTargetOnceTest. JS's own `x += v` reads its lvalue once, but the Int-wrapping store is
 * written out, and a `++` on an Int is a statement here - so an effectful receiver ran twice on exactly the shapes
 * the lua emission always got wrong. Core lifts the effect into a `val` ahead of the statement for every target.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class JsCompoundTargetOnceTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-compound-target-once").toFile()

    private fun probeFile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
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

    private class Counter(var n: Int)

    @Test
    fun `an effectful receiver of a compound assignment runs once`() {
        var picks = 0
        val counter = Counter(5)
        fun pick(): Counter {
            picks += 1
            return counter
        }
        pick().n += 2
        pick().n -= 1
        pick().n *= 3
        assertEquals(
            "${counter.n}|$picks",
            probeFile(
                """
                class Counter(var n: Int)

                var picks = 0
                val counter = Counter(5)

                fun pick(): Counter {
                    picks += 1
                    return counter
                }

                fun probe(): String {
                    pick().n += 2
                    pick().n -= 1
                    pick().n *= 3
                    return "${'$'}{counter.n}|${'$'}picks"
                }
                """,
            ),
        )
    }

    @Test
    fun `an effectful index and array of an indexed target run once each`() {
        var slotReads = 0
        var arrayReads = 0
        val slots = intArrayOf(10, 20, 30)
        fun which(): Int {
            slotReads += 1
            return 1
        }
        fun arr(): IntArray {
            arrayReads += 1
            return slots
        }
        arr()[which()] += 5
        slots[which()] *= 2
        assertEquals(
            "${slots.joinToString()}|$slotReads|$arrayReads",
            probeFile(
                """
                var slotReads = 0
                var arrayReads = 0
                val slots = intArrayOf(10, 20, 30)

                fun which(): Int {
                    slotReads += 1
                    return 1
                }

                fun arr(): IntArray {
                    arrayReads += 1
                    return slots
                }

                fun probe(): String {
                    arr()[which()] += 5
                    slots[which()] *= 2
                    return "${'$'}{slots.joinToString()}|${'$'}slotReads|${'$'}arrayReads"
                }
                """,
            ),
        )
    }

    @Test
    fun `an effectful receiver of a step runs once`() {
        var picks = 0
        val counter = Counter(0)
        fun pick(): Counter {
            picks += 1
            return counter
        }
        pick().n++
        pick().n--
        ++pick().n
        assertEquals(
            "${counter.n}|$picks",
            probeFile(
                """
                class Counter(var n: Int)

                var picks = 0
                val counter = Counter(0)

                fun pick(): Counter {
                    picks += 1
                    return counter
                }

                fun probe(): String {
                    pick().n++
                    pick().n--
                    ++pick().n
                    return "${'$'}{counter.n}|${'$'}picks"
                }
                """,
            ),
        )
    }

    @Test
    fun `a plain target is written as it was`() {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Plain.kt").apply {
                    writeText(
                        """
                        class Counter(var n: Int)

                        fun probe(c: Counter, xs: IntArray, i: Int): Int {
                            c.n += 1
                            xs[i] += 1
                            return c.n + xs[i]
                        }
                        """.trimIndent(),
                    )
                }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        // A parameter, a `val` and a plain index carry no effect, so nothing is lifted and no temp appears.
        assertEquals(false, js.contains("__ktox_lv"), js)
    }
}
