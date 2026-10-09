package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * The String, Char and Triple surface C++ lacked, EXECUTED under zig c++: String.compareTo, equals/startsWith/endsWith
 * with ignoreCase, split with several delimiters, replaceFirstChar, a Char's predicates and conversions, a String's map
 * and a `count { }` whose predicate answered nothing, and a Triple's first/second/third (a std::tuple has no such
 * members). Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppStringSurfaceTest {
    @Test
    fun `compareTo orders as Kotlin's does`() {
        val expected = run {
            "" + "a".compareTo("B") + "|" + "abc".compareTo("abc") + "|" + "b".compareTo("a") + "|" + "ab".compareTo("abc")
        }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                return "" + "a".compareTo("B") + "|" + "abc".compareTo("abc") + "|" + "b".compareTo("a") + "|" + "ab".compareTo("abc")
            }
            """,
            expected,
        )
    }

    @Test
    fun `equals, startsWith and endsWith with ignoreCase`() {
        val expected = run {
            "" + "Abc".equals("aBC", ignoreCase = true) + "|" + "Abc".equals("abd", ignoreCase = true) + "|" + "Hello".startsWith("he", ignoreCase = true) + "|" + "Hello".endsWith("LO", ignoreCase = true) + "|" + "Hello".startsWith("he")
        }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                return "" + "Abc".equals("aBC", ignoreCase = true) + "|" + "Abc".equals("abd", ignoreCase = true) + "|" + "Hello".startsWith("he", ignoreCase = true) + "|" + "Hello".endsWith("LO", ignoreCase = true) + "|" + "Hello".startsWith("he")
            }
            """,
            expected,
        )
    }

    @Test
    fun `split with several delimiters`() {
        val expected = run {
            "a,b;c".split(",", ";").joinToString("|") + "/" + "a,,b".split(",").size + "/" + "x--y-z".split("--", "-").joinToString("|")
        }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                return "a,b;c".split(",", ";").joinToString("|") + "/" + "a,,b".split(",").size + "/" + "x--y-z".split("--", "-").joinToString("|")
            }
            """,
            expected,
        )
    }

    @Test
    fun `replaceFirstChar`() {
        val expected = run {
            "kotlin".replaceFirstChar { it.uppercaseChar() } + "|" + "Kotlin".replaceFirstChar { it.lowercaseChar() } + "|" + "".replaceFirstChar { it.uppercaseChar() }
        }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                return "kotlin".replaceFirstChar { it.uppercaseChar() } + "|" + "Kotlin".replaceFirstChar { it.lowercaseChar() } + "|" + "".replaceFirstChar { it.uppercaseChar() }
            }
            """,
            expected,
        )
    }

    @Test
    fun `a Char's predicates and conversions`() {
        val expected = run {
            "" + '7'.isDigit() + "|" + 'x'.isLetter() + "|" + ' '.isWhitespace() + "|" + 'A'.isUpperCase() + "|" + 'a'.isLowerCase() + "|" + '7'.digitToInt() + "|" + 'q'.uppercaseChar() + "|" + 'Q'.lowercaseChar() + "|" + 'x'.digitToIntOrNull()
        }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                return "" + '7'.isDigit() + "|" + 'x'.isLetter() + "|" + ' '.isWhitespace() + "|" + 'A'.isUpperCase() + "|" + 'a'.isLowerCase() + "|" + '7'.digitToInt() + "|" + 'q'.uppercaseChar() + "|" + 'Q'.lowercaseChar() + "|" + 'x'.digitToIntOrNull()
            }
            """,
            expected,
        )
    }

    @Test
    fun `a String's map, filter, count and any`() {
        val expected = run {
            "abc".map { it.code }.joinToString(",") + "|" + "a1b2".filter { it.isDigit() } + "|" + "hello".count { it == 'l' } + "|" + "abc".any { it == 'b' }
        }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                return "abc".map { it.code }.joinToString(",") + "|" + "a1b2".filter { it.isDigit() } + "|" + "hello".count { it == 'l' } + "|" + "abc".any { it == 'b' }
            }
            """,
            expected,
        )
    }

    @Test
    fun `a Pair compares by its parts`() {
        val expected = run {
            val p = Pair("a", 1)
            val same = p == Pair("a", 1)
            val other = p != Pair("a", 2)
            val nested = listOf(Pair(1, 2)) == listOf(Pair(1, 2))
            val found = listOf(Pair("x", 1), Pair("y", 2)).indexOf(Pair("y", 2))
            val contains = listOf(Pair(1, 1)).contains(Pair(1, 1))
            val infix = ("a" to 1) == p
            val zipped = listOf(1, 2).zip(listOf("a", "b")).contains(Pair(2, "b"))
            val parted = listOf(1, 2, 3).partition { it > 1 } == Pair(listOf(2, 3), listOf(1))
            val printed = listOf(Pair(1, "x")).toString() + "|" + (2 to 3).toString()
            val distinct = listOf(Pair(1, 1), Pair(1, 1), Pair(1, 2)).distinct().size
            val parts = p.first + p.second + "|" + (p.component1() + p.component2())
            "${same}|${other}|${nested}|${found}|${contains}|${infix}|${zipped}|${parted}|${printed}|${distinct}|${parts}"
        }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val p = Pair("a", 1)
                val same = p == Pair("a", 1)
                val other = p != Pair("a", 2)
                val nested = listOf(Pair(1, 2)) == listOf(Pair(1, 2))
                val found = listOf(Pair("x", 1), Pair("y", 2)).indexOf(Pair("y", 2))
                val contains = listOf(Pair(1, 1)).contains(Pair(1, 1))
                val infix = ("a" to 1) == p
                val zipped = listOf(1, 2).zip(listOf("a", "b")).contains(Pair(2, "b"))
                val parted = listOf(1, 2, 3).partition { it > 1 } == Pair(listOf(2, 3), listOf(1))
                val printed = listOf(Pair(1, "x")).toString() + "|" + (2 to 3).toString()
                val distinct = listOf(Pair(1, 1), Pair(1, 1), Pair(1, 2)).distinct().size
                val parts = p.first + p.second + "|" + (p.component1() + p.component2())
                return "${'$'}{same}|${'$'}{other}|${'$'}{nested}|${'$'}{found}|${'$'}{contains}|${'$'}{infix}|${'$'}{zipped}|${'$'}{parted}|${'$'}{printed}|${'$'}{distinct}|${'$'}{parts}"
            }
            """,
            expected,
        )
    }

    @Test
    fun `a Triple's members and printed form`() {
        val expected = run {
            val t = Triple(1, "b", 2.5)
            val (x, y, z) = t
            "" + t.first + t.second + t.third + "|" + t.toString() + "|" + x + y + z + "|" + (t == Triple(1, "b", 2.5))
        }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val t = Triple(1, "b", 2.5)
                val (x, y, z) = t
                return "" + t.first + t.second + t.third + "|" + t.toString() + "|" + x + y + z + "|" + (t == Triple(1, "b", 2.5))
            }
            """,
            expected,
        )
    }
}
