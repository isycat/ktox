package com.isycat.ktox.cpp

import kotlin.test.Test

/**
 * Int arithmetic WRAPS at 32 bits, EXECUTED under zig c++.
 *
 * The twin of LuaIntWrapTest. C++ is the backend that seemed fine: an int32_t happened to wrap. It happened to,
 * because signed overflow is UNDEFINED behaviour in C++ and an optimizer may assume it never occurs - so every Int
 * `+ - * /`, negation and step is computed in 64 bits and brought back into range arithmetically, which every
 * standard defines, and the compound forms bind the lvalue by reference so it is evaluated once.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class CppIntWrapTest {
    @Test
    fun `a sum, a difference and a product wrap`() {
        val max = Int.MAX_VALUE
        val min = Int.MIN_VALUE
        val a = 100000
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val max = Int.MAX_VALUE
                val min = Int.MIN_VALUE
                val a = 100000
                return "${'$'}{max + 1}|${'$'}{min - 1}|${'$'}{a * a}|${'$'}{max * max}|${'$'}{min * -1}|${'$'}{2 + 3}"
            }
            """,
            "${max + 1}|${min - 1}|${a * a}|${max * max}|${min * -1}|${2 + 3}",
        )
    }

    @Test
    fun `the one division and the one negation that wrap`() {
        val min = Int.MIN_VALUE
        val minus = -1
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val min = Int.MIN_VALUE
                val minus = -1
                return "${'$'}{min / minus}|${'$'}{-min}|${'$'}{7 / 2}|${'$'}{-7 / 2}"
            }
            """,
            "${min / minus}|${-min}|${7 / 2}|${-7 / 2}",
        )
    }

    @Test
    fun `a compound assignment and a step wrap what they store, evaluating the lvalue once`() {
        var x = Int.MAX_VALUE
        x += 1
        var p = 100000
        p *= 100000
        var i = Int.MAX_VALUE
        i++
        var j = Int.MIN_VALUE
        --j
        val slots = intArrayOf(Int.MAX_VALUE, 3)
        var reads = 0
        fun pick(): IntArray {
            reads += 1
            return slots
        }
        pick()[0] += 2
        CppExecutionHarness.assertProbe(
            """
            var reads = 0
            val slots = intArrayOf(Int.MAX_VALUE, 3)

            fun pick(): IntArray {
                reads += 1
                return slots
            }

            fun probe(): String {
                var x = Int.MAX_VALUE
                x += 1
                var p = 100000
                p *= 100000
                var i = Int.MAX_VALUE
                i++
                var j = Int.MIN_VALUE
                --j
                pick()[0] += 2
                return "${'$'}x|${'$'}p|${'$'}i|${'$'}j|${'$'}{slots[0]}|${'$'}reads"
            }
            """,
            "$x|$p|$i|$j|${slots[0]}|$reads",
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
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val x = 5
                val y = 3
                var c = Int.MAX_VALUE
                val old = c++
                var d = Int.MAX_VALUE
                val new = ++d
                return "${'$'}{x + 1 > y}|${'$'}{x - 9 > y}|${'$'}{if (x + y > 7) "big" else "small"}|${'$'}old|${'$'}c|${'$'}new|${'$'}d"
            }
            """,
            "${x + 1 > y}|${x - 9 > y}|${if (x + y > 7) "big" else "small"}|$old|$c|$new|$d",
        )
    }
}
