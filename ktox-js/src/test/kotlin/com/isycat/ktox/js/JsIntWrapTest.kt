package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Int arithmetic WRAPS at 32 bits, EXECUTED on V8.
 *
 * The twin of LuaIntWrapTest, and the same bug: a JS number is a double, so `Int.MAX_VALUE + 1` answered 2147483648
 * and `100000 * 100000` answered 10000000000 - plausible numbers Kotlin never produces, silently. A sum is wrapped
 * with `| 0`; a product goes through Math.imul, because a double has already rounded one past 2^53 and wrapping it
 * afterwards wraps the wrong number.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class JsIntWrapTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-int-wrap").toFile()

    private fun probe(body: String): String =
        probeFile("fun probe(): String {" + System.lineSeparator() + body.trimIndent() + System.lineSeparator() + "}")

    private fun probeFile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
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
    fun `a sum and a difference wrap at the edges`() {
        val max = Int.MAX_VALUE
        val min = Int.MIN_VALUE
        assertEquals(
            "${max + 1}|${min - 1}|${max + max}|${min + min}|${2 + 3}|${7 - 10}",
            probe(
                """
                val max = Int.MAX_VALUE
                val min = Int.MIN_VALUE
                return "${'$'}{max + 1}|${'$'}{min - 1}|${'$'}{max + max}|${'$'}{min + min}|${'$'}{2 + 3}|${'$'}{7 - 10}"
                """,
            ),
        )
    }

    @Test
    fun `a product wraps, including one a double has already rounded`() {
        val a = 100000
        val max = Int.MAX_VALUE
        val min = Int.MIN_VALUE
        assertEquals(
            "${a * a}|${max * max}|${min * -1}|${-a * a}|${46341 * 46341}|${6 * 7}|${max * 2}",
            probe(
                """
                val a = 100000
                val max = Int.MAX_VALUE
                val min = Int.MIN_VALUE
                return "${'$'}{a * a}|${'$'}{max * max}|${'$'}{min * -1}|${'$'}{-a * a}|${'$'}{46341 * 46341}|" +
                    "${'$'}{6 * 7}|${'$'}{max * 2}"
                """,
            ),
        )
    }

    @Test
    fun `the one division and the one negation that wrap`() {
        val min = Int.MIN_VALUE
        val minus = -1
        assertEquals(
            "${min / minus}|${-min}|${7 / 2}|${-7 / 2}",
            probe(
                """
                val min = Int.MIN_VALUE
                val minus = -1
                return "${'$'}{min / minus}|${'$'}{-min}|${'$'}{7 / 2}|${'$'}{-7 / 2}"
                """,
            ),
        )
    }

    @Test
    fun `a compound assignment and a step wrap what they store`() {
        var x = Int.MAX_VALUE
        x += 1
        var y = Int.MIN_VALUE
        y -= 1
        var p = 100000
        p *= 100000
        var q = Int.MIN_VALUE
        q /= -1
        var i = Int.MAX_VALUE
        i++
        var j = Int.MIN_VALUE
        j--
        var k = Int.MAX_VALUE
        ++k
        assertEquals(
            "$x|$y|$p|$q|$i|$j|$k",
            probe(
                """
                var x = Int.MAX_VALUE
                x += 1
                var y = Int.MIN_VALUE
                y -= 1
                var p = 100000
                p *= 100000
                var q = Int.MIN_VALUE
                q /= -1
                var i = Int.MAX_VALUE
                i++
                var j = Int.MIN_VALUE
                j--
                var k = Int.MAX_VALUE
                ++k
                return "${'$'}x|${'$'}y|${'$'}p|${'$'}q|${'$'}i|${'$'}j|${'$'}k"
                """,
            ),
        )
    }

    @Test
    fun `a property and an array slot wrap through their compound assignment`() {
        class Counter(var n: Int)
        val c = Counter(Int.MAX_VALUE)
        c.n += 1
        val slots = intArrayOf(Int.MAX_VALUE, 3)
        slots[0] += 2
        slots[1] *= 1000000000
        assertEquals(
            "${c.n}|${slots[0]}|${slots[1]}",
            probeFile(
                """
                class Counter(var n: Int)

                fun probe(): String {
                    val c = Counter(Int.MAX_VALUE)
                    c.n += 1
                    val slots = intArrayOf(Int.MAX_VALUE, 3)
                    slots[0] += 2
                    slots[1] *= 1000000000
                    return "${'$'}{c.n}|${'$'}{slots[0]}|${'$'}{slots[1]}"
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun `a compound assignment on an effectful lvalue runs the effect once`() {
        val slots = intArrayOf(Int.MAX_VALUE, 3)
        var reads = 0
        fun pick(): IntArray {
            reads += 1
            return slots
        }
        pick()[0] += 2
        pick()[1] *= 1000000000
        assertEquals(
            "${slots[0]}|${slots[1]}|$reads",
            probeFile(
                """
                var reads = 0
                val slots = intArrayOf(Int.MAX_VALUE, 3)

                fun pick(): IntArray {
                    reads += 1
                    return slots
                }

                fun probe(): String {
                    pick()[0] += 2
                    pick()[1] *= 1000000000
                    return "${'$'}{slots[0]}|${'$'}{slots[1]}|${'$'}reads"
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun `a Long is left alone and a Double is a Double`() {
        val big = 3000000000L
        val d = 2147483647.0
        assertEquals(
            "${big + 1L}|${d + 1.0}|${2147483647 + 0.5}",
            probe(
                """
                val big = 3000000000L
                val d = 2147483647.0
                return "${'$'}{big + 1L}|${'$'}{d + 1.0}|${'$'}{2147483647 + 0.5}"
                """,
            ),
        )
    }

    @Test
    fun `a wrapped sum inside a comparison and a step used as a value keep their meaning`() {
        val x = 5
        val y = 3
        var c = Int.MAX_VALUE
        val old = c++
        var d = Int.MAX_VALUE
        val new = ++d
        assertEquals(
            "${x + 1 > y}|${x - 9 > y}|${if (x + y > 7) "big" else "small"}|$old|$c|$new|$d",
            probe(
                """
                val x = 5
                val y = 3
                var c = Int.MAX_VALUE
                val old = c++
                var d = Int.MAX_VALUE
                val new = ++d
                return "${'$'}{x + 1 > y}|${'$'}{x - 9 > y}|${'$'}{if (x + y > 7) "big" else "small"}|${'$'}old|${'$'}c|${'$'}new|${'$'}d"
                """,
            ),
        )
    }
}
