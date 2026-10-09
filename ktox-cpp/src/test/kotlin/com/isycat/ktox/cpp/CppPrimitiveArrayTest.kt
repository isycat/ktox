package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Kotlin's PRIMITIVE arrays as C++ types, EXECUTED under zig c++.
 *
 * `IntArray` and its siblings had no C++ spelling. A parameter or return type went out as the Kotlin name
 * (`int32_t f(IntArray xs)`), which names no C++ type, so a function that takes or answers one could not be built.
 * The literal factories went out untyped (`ktox::List{2, 3}`), leaving C++ to deduce the element type from the
 * literals — and the integer literals had already lost their `L`, so `longArrayOf(2L, 3L)` became a list of `int`,
 * where arithmetic Kotlin does in Long overflows.
 *
 * Every array is a `ktox::List` of its element type, as `Array<T>` already was. Kotlin arrays are references and
 * ktox::List is one, so a write through a parameter is the caller's.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppPrimitiveArrayTest {
    @Test
    fun `an IntArray crosses a function boundary as the same array`() {
        fun bump(xs: IntArray) {
            xs[0] = xs[0] + 10
        }

        fun make(): IntArray = intArrayOf(1, 2, 3)

        val xs = make()
        bump(xs)
        // An EMPTY factory names its own type too: `{}` needs a declared type to be built, and `val` has none.
        val empty = intArrayOf()
        val kotlin = "" + xs[0] + "," + xs.size + "," + empty.size
        CppExecutionHarness.assertProbe(
            """
            fun bump(xs: IntArray) {
                xs[0] = xs[0] + 10
            }

            fun make(): IntArray = intArrayOf(1, 2, 3)

            fun probe(): String {
                val xs = make()
                bump(xs)
                val empty = intArrayOf()
                return "" + xs[0] + "," + xs.size + "," + empty.size
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a LongArray holds Longs, so its arithmetic does not overflow an Int`() {
        // The shape that compiled before and answered wrong: two small literals deduce a list of int, and
        // `int * 2000000000` overflows where Kotlin's `Long * Int` does not.
        val xs = longArrayOf(2L, 3L)
        val kotlin = "" + (xs[0] * 2000000000) + "," + (xs[1] * 2000000000)
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = longArrayOf(2L, 3L)
                return "" + (xs[0] * 2000000000) + "," + (xs[1] * 2000000000)
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a LongArray passed to a function keeps a value past the Int range`() {
        fun total(xs: LongArray): Long {
            var s: Long = 0
            for (x in xs) s += x
            return s
        }

        val kotlin = "" + total(longArrayOf(3000000000L, 1L))
        CppExecutionHarness.assertProbe(
            """
            fun total(xs: LongArray): Long {
                var s: Long = 0
                for (x in xs) s += x
                return s
            }

            fun probe(): String = "" + total(longArrayOf(3000000000L, 1L))
            """,
            kotlin,
        )
    }

    @Test
    fun `the other primitive arrays pass through functions with their element types`() {
        fun total(xs: DoubleArray): Double {
            var s = 0.0
            for (x in xs) s += x
            return s
        }

        fun flip(xs: BooleanArray) {
            xs[0] = !xs[0]
        }

        fun second(xs: CharArray): Char = xs[1]

        fun sumBytes(xs: ByteArray): Int = xs[0] + xs[1]

        fun sumShorts(xs: ShortArray): Int = xs[0] + xs[1]

        fun half(xs: FloatArray): Float = xs[0] / 2

        val b = booleanArrayOf(false, true)
        flip(b)
        val kotlin =
            "" + (total(doubleArrayOf(1.5, 2.0)) == 3.5) + "," + b[0] + "," + second(charArrayOf('a', 'b')) + "," +
                sumBytes(byteArrayOf(100, 100)) + "," + sumShorts(shortArrayOf(30000, 30000)) + "," +
                (half(floatArrayOf(1.5f)) == 0.75f)
        CppExecutionHarness.assertProbe(
            """
            fun total(xs: DoubleArray): Double {
                var s = 0.0
                for (x in xs) s += x
                return s
            }

            fun flip(xs: BooleanArray) {
                xs[0] = !xs[0]
            }

            fun second(xs: CharArray): Char = xs[1]

            fun sumBytes(xs: ByteArray): Int = xs[0] + xs[1]

            fun sumShorts(xs: ShortArray): Int = xs[0] + xs[1]

            fun half(xs: FloatArray): Float = xs[0] / 2

            fun probe(): String {
                val b = booleanArrayOf(false, true)
                flip(b)
                return "" + (total(doubleArrayOf(1.5, 2.0)) == 3.5) + "," + b[0] + "," + second(charArrayOf('a', 'b')) +
                    "," + sumBytes(byteArrayOf(100, 100)) + "," + sumShorts(shortArrayOf(30000, 30000)) + "," +
                    (half(floatArrayOf(1.5f)) == 0.75f)
            }
            """,
            kotlin,
        )
    }
}
