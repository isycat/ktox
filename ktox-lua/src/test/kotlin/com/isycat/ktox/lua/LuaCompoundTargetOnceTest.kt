package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A compound assignment's TARGET runs its effect once, EXECUTED under LuaJ.
 *
 * Kotlin reads `f().x += 1` as: evaluate `f()` once, read `x` off it, add, store back through the same receiver. The
 * emitted statement was `f().x = f().x + 1` in one spelling or another, so `f()` ran twice - a spawn, a pop, a log
 * line, twice - while the stored value was right. The silent kind. Core lifts an effectful receiver or index into a
 * `val` ahead of the statement now, so every target writes the second read against a temp. Js/CppCompoundTargetOnceTest
 * run the same shapes.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaCompoundTargetOnceTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-compound-target-once").toFile()

    private fun probeFile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        return runCatching {
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
            globals.load(chunk, "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message}" }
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
        val transpiler = KotlinToLuaTranspiler()
        val lua =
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
        assertEquals(false, lua.contains("__ktox_lv"), lua)
    }
}
