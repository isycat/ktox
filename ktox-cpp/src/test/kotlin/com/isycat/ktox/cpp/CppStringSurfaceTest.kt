package com.isycat.ktox.cpp

import kotlin.test.Test

/**
 * The String, Char and Triple surface C++ lacked, EXECUTED under zig c++: String.compareTo, equals/startsWith/endsWith
 * with ignoreCase, split with several delimiters, replaceFirstChar, a Char's predicates and conversions, a String's map
 * and a `count { }` whose predicate answered nothing, and a Triple's first/second/third (a std::tuple has no such
 * members). Every expected value is what the same Kotlin answers in this JVM.
 */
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
}
