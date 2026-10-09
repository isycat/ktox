package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A NUMBER's conversion to another number, EXECUTED under zig c++.
 *
 * `toInt` and its siblings read a STRING in Kotlin as well as a number, and the two are nothing alike: one parses,
 * one converts. C++ decided by the NAME and rendered the parse for both, so `aDouble.toFloat()` went out as
 * `std::stof(aDouble)` — it does not compile, and the whole family did it. Core stamps which one a call is
 * ([com.isycat.ktox.core.KtoxLoweringPass.NUMERIC_CONVERSION]); Lua/JsNumericConversionTest run the same shapes, and
 * CppStringToNumberTest keeps the string parses where they are.
 *
 * Every expected value is what the same Kotlin answers in this JVM — a truncation toward zero included.
 */
@RunWith(CppProbeBatch::class)
class CppNumericConversionTest {
    private fun converted(): String {
        val d = -1.9
        val f = 2.7f
        return "${d.toInt()},${d.toLong()},${f.toInt()},${d.toFloat()},${7.toDouble()},${(-7).toFloat()}"
    }

    @Test
    fun `numeric conversions on a number receiver`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val d = -1.9
                val f = 2.7f
                return "${'$'}{d.toInt()},${'$'}{d.toLong()},${'$'}{f.toInt()},${'$'}{d.toFloat()}," +
                    "${'$'}{7.toDouble()},${'$'}{(-7).toFloat()}"
            }
            """,
            converted(),
        )
    }
}
