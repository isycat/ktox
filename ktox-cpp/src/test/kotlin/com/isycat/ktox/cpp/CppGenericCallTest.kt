package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A GENERIC call is written with the type arguments Kotlin inferred, EXECUTED under zig c++.
 *
 * Kotlin infers them and the source writes nothing, and C++'s own deduction is not Kotlin's: it cannot deduce `T` in
 * `fun <T> attempt(block: () -> T)` from a lambda at all, because a lambda is not a std::function until something
 * converts it, and the conversion is what would need T. The frontend already decided what T is, so core hands that
 * over ([com.isycat.ktox.core.KtoxLoweringPass.RESOLVED_TYPE_ARGUMENTS]) and the call is written with it.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppGenericCallTest {
    private fun <T> attempt(block: () -> T): T = block()

    private fun <T> identity(value: T): T = value

    private fun <T> countOf(values: List<T>): Int = values.size

    @Test
    fun `a generic function called with a lambda`() {
        CppExecutionHarness.assertProbe(
            """
            fun <T> attempt(block: () -> T): T = block()

            fun probe(): String = "${'$'}{attempt { 7 }}"
            """,
            attempt { 7 }.toString(),
        )
    }

    @Test
    fun `a generic function called with a value`() {
        CppExecutionHarness.assertProbe(
            """
            fun <T> identity(value: T): T = value

            fun probe(): String = "${'$'}{identity(3)},${'$'}{identity("a")}"
            """,
            "${identity(3)},${identity("a")}",
        )
    }

    @Test
    fun `a generic function whose parameter is a collection`() {
        CppExecutionHarness.assertProbe(
            """
            fun <T> countOf(values: List<T>): Int = values.size

            fun probe(): String = "${'$'}{countOf(listOf(4, 5))},${'$'}{countOf(listOf<String>())}"
            """,
            "${countOf(listOf(4, 5))},${countOf(listOf<String>())}",
        )
    }
}
