package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A Kotlin `Float` answers what a Float answers, EXECUTED under zig c++.
 *
 * C++ has a real binary32 `float`, so it needs none of the rounding lua and JS do — and that is exactly why these
 * cases belong here too: the three targets have to answer the SAME thing as the same Kotlin, whichever way each of
 * them gets there. Lua/JsFloatPrecisionTest run the same shapes.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppFloatPrecisionTest {
    private fun divided(): String {
        val third = 1.0f / 3
        return "$third"
    }

    private fun added(): String {
        val sum = 0.1f + 0.2f
        return "$sum"
    }

    private fun accumulated(): String {
        var total = 0.0f
        for (i in 1..10) total += 0.1f
        return "$total"
    }

    private fun narrowed(): String {
        val wide = 1.0 / 3
        val narrow = wide.toFloat()
        return "$narrow,${narrow * 3}"
    }

    @Test
    fun `a Float division answers a Float`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val third = 1.0f / 3
                return "${'$'}third"
            }
            """,
            divided(),
        )
    }

    @Test
    fun `a Float sum answers a Float`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val sum = 0.1f + 0.2f
                return "${'$'}sum"
            }
            """,
            added(),
        )
    }

    @Test
    fun `a Float accumulated in a loop keeps Float precision`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                var total = 0.0f
                for (i in 1..10) total += 0.1f
                return "${'$'}total"
            }
            """,
            accumulated(),
        )
    }

    @Test
    fun `toFloat narrows a Double`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val wide = 1.0 / 3
                val narrow = wide.toFloat()
                return "${'$'}narrow,${'$'}{narrow * 3}"
            }
            """,
            narrowed(),
        )
    }
}
