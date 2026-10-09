package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A Double becomes a string the way KOTLIN writes one, EXECUTED under zig c++.
 *
 * C++ writes a whole-valued double without a fraction ("1" for 1.0) where Kotlin writes "1.0", and switches to
 * exponent form at a different size, so every Double the emitted code printed read as a different number than the
 * same Kotlin prints. C++ keeps the static type, so an overload on the runtime's toString answers for every
 * conversion (the twins are LuaDoubleToStringTest and JsDoubleToStringTest).
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppDoubleToStringTest {
    @Test
    fun `a whole-valued Double keeps its fraction, and an Int does not gain one`() {
        val whole = 1.0
        val third = 2.5
        val counted = 4
        val averaged = 10.0 / 5
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val whole = 1.0
                val third = 2.5
                val counted = 4
                val averaged = 10.0 / 5
                return "" + whole + "," + third + "," + counted + "," + averaged + "," + whole.toString()
            }
            """,
            "" + whole + "," + third + "," + counted + "," + averaged + "," + whole.toString(),
        )
    }

    @Test
    fun `the shape Kotlin uses at each magnitude, and the values with no digits`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String =
                "" + 0.0 + "," + (-0.0) + "," + 0.001 + "," + 0.0001 + "," + 1.5e-7 + "," + 9999999.0 +
                    "," + 1.0e7 + "," + 1.0e20 + "," + 0.1 + "," + (1.0 / 3) +
                    "|" + (0.0 / 0.0) + "," + (1.0 / 0.0) + "," + (-1.0 / 0.0)
            """,
            "" + 0.0 + "," + (-0.0) + "," + 0.001 + "," + 0.0001 + "," + 1.5e-7 + "," + 9999999.0 +
                "," + 1.0e7 + "," + 1.0e20 + "," + 0.1 + "," + (1.0 / 3) +
                "|" + (0.0 / 0.0) + "," + (1.0 / 0.0) + "," + (-1.0 / 0.0),
        )
    }

    @Test
    fun `a Float prints its own shortest digits, not the double's`() {
        val tenth = 0.1f
        val third = 1.0f / 3
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val tenth = 0.1f
                val third = 1.0f / 3
                return "" + tenth + "," + third + "," + 1.0f
            }
            """,
            "" + tenth + "," + third + "," + 1.0f,
        )
    }

    @Test
    fun `a Double inside a collection keeps its fraction`() {
        val values = listOf(1.0, 2.5, 3.0)
        val byName = mapOf("a" to 1.0)
        val pair = 1.0 to 2.0
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val values = listOf(1.0, 2.5, 3.0)
                val byName = mapOf("a" to 1.0)
                val pair = 1.0 to 2.0
                return "" + values + "," + byName + "," + pair + "," + values.joinToString("|")
            }
            """,
            "" + values + "," + byName + "," + pair + "," + values.joinToString("|"),
        )
    }
}
