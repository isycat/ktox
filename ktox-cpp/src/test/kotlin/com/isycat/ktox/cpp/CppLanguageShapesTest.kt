package com.isycat.ktox.cpp

import kotlin.math.pow
import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Everyday Kotlin shapes, one per probe, EXECUTED under zig c++: `pow` with an Int and a Double exponent, a labeled
 * return from a lambda, `withIndex` and a map destructured in a for, `getOrPut`, `takeIf`/`takeUnless`, a sealed
 * class under an exhaustive `when`, `enumValues`/`ordinal`/`name`, `buildString`, `repeat`, a `try` used as an
 * expression with `finally`, a `vararg` spread, `indices`/`lastIndex`, and a `do`/`while`. Every expected value is
 * what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppLanguageShapesTest {
    private fun powProbe(): String = "" + 2.0.pow(3) + "|" + 2.0.pow(0.5).toInt() + "|" + 10.0.pow(-1)

    private fun labeledReturnProbe(): String {
        var seen = ""
        listOf(1, 2, 3, 4).forEach {
            if (it == 3) return@forEach
            seen += it
        }
        return seen
    }

    private fun withIndexProbe(): String {
        var out = ""
        for ((i, v) in listOf("a", "b", "c").withIndex()) out += "" + i + v
        for ((k, v) in mapOf("x" to 1, "y" to 2)) out += k + v
        val last = listOf("p", "q").withIndex().last()
        return out + "|" + last.index + last.value
    }

    private fun getOrPutProbe(): String {
        val counts = mutableMapOf<String, Int>()
        for (w in listOf("a", "b", "a")) counts[w] = counts.getOrPut(w) { 0 } + 1
        return "" + counts["a"] + "|" + counts["b"] + "|" + counts.getOrPut("c") { 9 }
    }

    private fun takeIfProbe(): String {
        val n = 7
        return "" + n.takeIf { it > 5 } + "|" + n.takeIf { it > 9 } + "|" + n.takeUnless { it > 9 }
    }

    private sealed class Shape
    private class Circle(val r: Int) : Shape()
    private class Rect(val w: Int, val h: Int) : Shape()

    private fun area(s: Shape): Int =
        when (s) {
            is Circle -> 3 * s.r * s.r
            is Rect -> s.w * s.h
        }

    private fun sealedProbe(): String = "" + area(Circle(2)) + "|" + area(Rect(3, 4))

    private enum class Color { RED, GREEN, BLUE }

    private fun enumProbe(): String {
        var out = ""
        for (c in Color.values()) out += c.name + c.ordinal
        return out + "|" + Color.valueOf("GREEN").ordinal + "|" + (Color.BLUE > Color.RED) + "|" +
            Color.BLUE.compareTo(Color.RED) + "|" + (Color.GREEN <= Color.GREEN) + "|" + Color.values().size
    }

    private fun buildStringProbe(): String {
        val s = buildString {
            append("a")
            append(1)
            repeat(2) { append("x") }
        }
        return s + "|" + s.length
    }

    private fun stringBuilderProbe(): String {
        val sb = StringBuilder()
        sb.append("a").append(1)
        sb.insert(0, "<")
        sb.append(true)
        val text = sb.toString()
        val reversed = StringBuilder("xy").reverse().toString()
        return text + "|" + sb.length + "|" + sb.isEmpty() + "|" + reversed + "|" + sb.clear().isEmpty()
    }

    private fun emptinessProbe(): String =
        "" + listOf(1).isEmpty() + "|" + listOf<Int>().isNotEmpty() + "|" + "".isEmpty() + "|" + mapOf("a" to 1).isEmpty() + "|" + setOf(1).isNotEmpty()

    private fun tryExpressionProbe(): String {
        var trace = ""
        val v =
            try {
                trace += "t"
                "5".toInt()
            } catch (e: NumberFormatException) {
                trace += "c"
                -1
            } finally {
                trace += "f"
            }
        val w =
            try {
                "x".toInt()
            } catch (e: NumberFormatException) {
                -1
            } finally {
                trace += "g"
            }
        return "" + v + "|" + w + "|" + trace
    }

    private fun total(vararg xs: Int): Int {
        var t = 0
        for (x in xs) t += x
        return t
    }

    private fun varargProbe(): String {
        val arr = intArrayOf(1, 2, 3)
        val boxed = arrayOf(1, 2, 3)
        return "" + total() + "|" + total(4) + "|" + total(*arr) + "|" + total(0, *arr, 10) + "|" +
            listOf(0, *boxed, 10).joinToString(",")
    }

    private fun indicesProbe(): String {
        val xs = listOf("p", "q", "r")
        var out = ""
        for (i in xs.indices) out += i
        return out + "|" + xs.lastIndex + "|" + (2 in xs.indices) + "|" + (3 in xs.indices)
    }

    private fun doWhileProbe(): String {
        var i = 0
        var out = ""
        do {
            out += i
            i += 2
        } while (i < 5)
        return out
    }

    @Test
    fun `pow takes an Int or a Double exponent`() {
        CppExecutionHarness.assertProbe(
            """
            import kotlin.math.pow

            fun probe(): String = "" + 2.0.pow(3) + "|" + 2.0.pow(0.5).toInt() + "|" + 10.0.pow(-1)
            """,
            powProbe(),
        )
    }

    @Test
    fun `a labeled return leaves the lambda only`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                var seen = ""
                listOf(1, 2, 3, 4).forEach {
                    if (it == 3) return@forEach
                    seen += it
                }
                return seen
            }
            """,
            labeledReturnProbe(),
        )
    }

    @Test
    fun `withIndex and a map destructure in a for`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                var out = ""
                for ((i, v) in listOf("a", "b", "c").withIndex()) out += "" + i + v
                for ((k, v) in mapOf("x" to 1, "y" to 2)) out += k + v
                val last = listOf("p", "q").withIndex().last()
                return out + "|" + last.index + last.value
            }
            """,
            withIndexProbe(),
        )
    }

    @Test
    fun `getOrPut stores the default once`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val counts = mutableMapOf<String, Int>()
                for (w in listOf("a", "b", "a")) counts[w] = counts.getOrPut(w) { 0 } + 1
                return "" + counts["a"] + "|" + counts["b"] + "|" + counts.getOrPut("c") { 9 }
            }
            """,
            getOrPutProbe(),
        )
    }

    @Test
    fun `takeIf and takeUnless answer the value or null`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val n = 7
                return "" + n.takeIf { it > 5 } + "|" + n.takeIf { it > 9 } + "|" + n.takeUnless { it > 9 }
            }
            """,
            takeIfProbe(),
        )
    }

    @Test
    fun `a sealed class is matched exhaustively`() {
        CppExecutionHarness.assertProbe(
            """
            sealed class Shape
            class Circle(val r: Int) : Shape()
            class Rect(val w: Int, val h: Int) : Shape()

            fun area(s: Shape): Int =
                when (s) {
                    is Circle -> 3 * s.r * s.r
                    is Rect -> s.w * s.h
                }

            fun probe(): String = "" + area(Circle(2)) + "|" + area(Rect(3, 4))
            """,
            sealedProbe(),
        )
    }

    @Test
    fun `an enum answers its values, names, ordinals and order`() {
        CppExecutionHarness.assertProbe(
            """
            enum class Color { RED, GREEN, BLUE }

            fun probe(): String {
                var out = ""
                for (c in Color.values()) out += c.name + c.ordinal
                return out + "|" + Color.valueOf("GREEN").ordinal + "|" + (Color.BLUE > Color.RED) + "|" +
                    Color.BLUE.compareTo(Color.RED) + "|" + (Color.GREEN <= Color.GREEN) + "|" + Color.values().size
            }
            """,
            enumProbe(),
        )
    }

    @Test
    fun `buildString appends and repeats`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val s = buildString {
                    append("a")
                    append(1)
                    repeat(2) { append("x") }
                }
                return s + "|" + s.length
            }
            """,
            buildStringProbe(),
        )
    }

    @Test
    fun `a StringBuilder appends, inserts, reverses and clears`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val sb = StringBuilder()
                sb.append("a").append(1)
                sb.insert(0, "<")
                sb.append(true)
                val text = sb.toString()
                val reversed = StringBuilder("xy").reverse().toString()
                return text + "|" + sb.length + "|" + sb.isEmpty() + "|" + reversed + "|" + sb.clear().isEmpty()
            }
            """,
            stringBuilderProbe(),
        )
    }

    @Test
    fun `isEmpty and isNotEmpty read as a value in a concatenation`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String =
                "" + listOf(1).isEmpty() + "|" + listOf<Int>().isNotEmpty() + "|" + "".isEmpty() + "|" + mapOf("a" to 1).isEmpty() + "|" + setOf(1).isNotEmpty()
            """,
            emptinessProbe(),
        )
    }

    @Test
    fun `a try is an expression and finally runs`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                var trace = ""
                val v =
                    try {
                        trace += "t"
                        "5".toInt()
                    } catch (e: NumberFormatException) {
                        trace += "c"
                        -1
                    } finally {
                        trace += "f"
                    }
                val w =
                    try {
                        "x".toInt()
                    } catch (e: NumberFormatException) {
                        -1
                    } finally {
                        trace += "g"
                    }
                return "" + v + "|" + w + "|" + trace
            }
            """,
            tryExpressionProbe(),
        )
    }

    @Test
    fun `a vararg takes none, some and a spread`() {
        CppExecutionHarness.assertProbe(
            """
            fun total(vararg xs: Int): Int {
                var t = 0
                for (x in xs) t += x
                return t
            }

            fun probe(): String {
                val arr = intArrayOf(1, 2, 3)
                val boxed = arrayOf(1, 2, 3)
                return "" + total() + "|" + total(4) + "|" + total(*arr) + "|" + total(0, *arr, 10) + "|" +
                    listOf(0, *boxed, 10).joinToString(",")
            }
            """,
            varargProbe(),
        )
    }

    @Test
    fun `indices and lastIndex describe a list`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf("p", "q", "r")
                var out = ""
                for (i in xs.indices) out += i
                return out + "|" + xs.lastIndex + "|" + (2 in xs.indices) + "|" + (3 in xs.indices)
            }
            """,
            indicesProbe(),
        )
    }

    @Test
    fun `a do-while runs its body first`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                var i = 0
                var out = ""
                do {
                    out += i
                    i += 2
                } while (i < 5)
                return out
            }
            """,
            doWhileProbe(),
        )
    }
}
