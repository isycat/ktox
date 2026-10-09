package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A Kotlin Byte becomes its NUMBER in a string, EXECUTED under zig c++.
 *
 * C++ spells an 8-bit integer as a character type, so the stream form the runtime's toString uses printed the
 * CHARACTER with that code: `"" + b` answered a control character where Kotlin answers 65, silently, and a list of
 * bytes printed as text.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppByteToStringTest {
    @Test
    fun `a byte prints its number, alone and in a list`() {
        val small: Byte = 65
        val negative: Byte = -3
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val small: Byte = 65
                val negative: Byte = -3
                return "" + small + "," + negative + "," + listOf(small, negative)
            }
            """,
            "" + small + "," + negative + "," + listOf(small, negative),
        )
    }
}
