package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A numeric type's CONSTANTS, EXECUTED under zig c++.
 *
 * `Int.MAX_VALUE` and `Double.NaN` are members of a type C++ does not have, so the emitted code did not compile. Core
 * says WHICH value a read answers and each language writes it; C++ takes every bound from std::numeric_limits, since
 * `-2147483648` is not an int32_t literal there (it is a negated 2147483648, which does not fit one).
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppNumericConstantTest {
    @Test
    fun `an integer type's bounds and sizes are its own`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String =
                "" + Int.MAX_VALUE + "," + Int.MIN_VALUE + "," + Int.SIZE_BITS + "," + Int.SIZE_BYTES +
                    "," + Short.MAX_VALUE + "," + Short.MIN_VALUE + "," + Byte.MAX_VALUE + "," + Byte.MIN_VALUE
            """,
            "" + Int.MAX_VALUE + "," + Int.MIN_VALUE + "," + Int.SIZE_BITS + "," + Int.SIZE_BYTES +
                "," + Short.MAX_VALUE + "," + Short.MIN_VALUE + "," + Byte.MAX_VALUE + "," + Byte.MIN_VALUE,
        )
    }

    @Test
    fun `a NaN and the infinities are the language's own`() {
        val nan = Double.NaN
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val nan = Double.NaN
                return "" + (nan != nan) + "," + (Double.POSITIVE_INFINITY > 0.0) +
                    "," + (Double.NEGATIVE_INFINITY < 0.0) + "," + (1.0 / Double.POSITIVE_INFINITY == 0.0) +
                    "," + (Float.POSITIVE_INFINITY > 0.0f)
            }
            """,
            "" + (nan != nan) + "," + (Double.POSITIVE_INFINITY > 0.0) +
                "," + (Double.NEGATIVE_INFINITY < 0.0) + "," + (1.0 / Double.POSITIVE_INFINITY == 0.0) +
                "," + (Float.POSITIVE_INFINITY > 0.0f),
        )
    }
}
