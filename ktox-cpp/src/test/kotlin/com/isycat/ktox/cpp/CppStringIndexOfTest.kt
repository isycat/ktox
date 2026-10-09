package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * `indexOf` and `lastIndexOf` on a STRING search for a substring or a character, EXECUTED under zig c++, while the
 * same call on a list searches for an element.
 *
 * Routing every receiver to the element walk broke every string search: the walk compares each `char` of the string
 * with the whole needle, which for a string needle is `comparison between pointer and integer ('char' and 'const
 * char *')` — the C++ compile fails. No test caught it, because the string probes that name indexOf never executed
 * this path; the regenerated cpp-example did. Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppStringIndexOfTest {
    @Test
    fun `indexOf on a string finds a substring, and on a list finds an element`() {
        val text = "abcde"
        val bySub = text.indexOf("cde")
        val byChar = text.indexOf('c')
        val missing = text.indexOf("zz")
        val repeated = "abcabc"
        val lastSub = repeated.lastIndexOf("abc")
        val lastChar = repeated.lastIndexOf('b')
        val xs = listOf(10, 20, 30, 20)
        val inList = xs.indexOf(20)
        val lastInList = xs.lastIndexOf(20)
        val kotlin =
            "" + bySub + "|" + byChar + "|" + missing + "|" + lastSub + "|" + lastChar + "|" + inList + "|" +
                lastInList
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val text = "abcde"
                val bySub = text.indexOf("cde")
                val byChar = text.indexOf('c')
                val missing = text.indexOf("zz")
                val repeated = "abcabc"
                val lastSub = repeated.lastIndexOf("abc")
                val lastChar = repeated.lastIndexOf('b')
                val xs = listOf(10, 20, 30, 20)
                val inList = xs.indexOf(20)
                val lastInList = xs.lastIndexOf(20)
                return "" + bySub + "|" + byChar + "|" + missing + "|" + lastSub + "|" + lastChar + "|" + inList +
                    "|" + lastInList
            }
            """,
            kotlin,
        )
    }
}
