package com.isycat.ktox.cpp

import kotlin.test.Test

/**
 * Standard-library edges where C++ differed from Kotlin, EXECUTED under zig c++. An Int sum overflowed an int32_t
 * (undefined; Kotlin wraps); an exception's `message` was a const char* that took neither `?:` nor `?.`;
 * `"abc".substring(0, 5)` clamped through std::string::substr (Kotlin throws StringIndexOutOfBoundsException); a map
 * entry's `key`/`value` were read on a std::pair; a String's takeLast, a List's windowed, chunked and associateWith
 * had no rendering at all. Every expected value is what the same Kotlin answers in this JVM.
 */
class CppStdlibEdgeTest {
    @Test
    fun `an Int sum wraps at 32 bits`() {
        val expected = run {
            val wrapped = listOf(Int.MAX_VALUE, 1).sum()
            val wrappedOf = listOf(1, 2).sumOf { it * Int.MAX_VALUE }
            val doubles = listOf(1.5, 2.5).sum()
            val longs = listOf(1L, 2L).sum()
            val plain = listOf(1, 2, 3).sum()
            "${wrapped}|${wrappedOf}|${doubles}|${longs}|${plain}"
        }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val wrapped = listOf(Int.MAX_VALUE, 1).sum()
                val wrappedOf = listOf(1, 2).sumOf { it * Int.MAX_VALUE }
                val doubles = listOf(1.5, 2.5).sum()
                val longs = listOf(1L, 2L).sum()
                val plain = listOf(1, 2, 3).sum()
                return "${'$'}{wrapped}|${'$'}{wrappedOf}|${'$'}{doubles}|${'$'}{longs}|${'$'}{plain}"
            }
            """,
            expected,
        )
    }
}
