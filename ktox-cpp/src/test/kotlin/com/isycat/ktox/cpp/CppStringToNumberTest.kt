package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Parsing a String to a number, EXECUTED under zig c++.
 *
 * Kotlin's `toInt` reads the WHOLE string or throws NumberFormatException, and `toIntOrNull` answers null instead.
 * C++'s std::stoi reads a numeric PREFIX and stops: "12abc" answered 12 where Kotlin throws, and " 7" answered 7
 * where Kotlin throws - silently, in both cases. std::stol is 32-bit on Windows, so a Long past 2^31 came back wrong
 * or threw out_of_range, which no Kotlin catch clause names.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppStringToNumberTest {
    @Test
    fun `a whole number parses, and trailing text is refused as Kotlin refuses it`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val good = "42".toInt()
                val refused =
                    try {
                        "12abc".toInt()
                        "no"
                    } catch (e: NumberFormatException) {
                        "threw"
                    }
                return "" + good + "," + refused + "," + "12abc".toIntOrNull() + "," + "42".toIntOrNull()
            }
            """,
            run {
                val good = "42".toInt()
                val refused =
                    try {
                        "12abc".toInt()
                        "no"
                    } catch (e: NumberFormatException) {
                        "threw"
                    }
                "" + good + "," + refused + "," + "12abc".toIntOrNull() + "," + "42".toIntOrNull()
            },
        )
    }

    @Test
    fun `a Long keeps its 64 bits`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String = "" + "9007199254740993".toLong() + "," + "-9007199254740993".toLong() +
                "," + "nope".toLongOrNull()
            """,
            "" + "9007199254740993".toLong() + "," + "-9007199254740993".toLong() + "," + "nope".toLongOrNull(),
        )
    }
}
