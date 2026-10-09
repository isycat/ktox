package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A lambda's PARAMETERS come from its Kotlin type, EXECUTED under zig c++.
 *
 * A lambda that declares no parameter was given one — `auto&& it` — whenever the TEXT of its body contained the word
 * `it`, and none otherwise. The text answers the wrong question twice. A nested `{ it }` spells `it` inside a lambda
 * that takes nothing, so `run0 { apply1(3) { it + 1 } }` handed a one-parameter lambda to a `() -> Int`; and a lambda
 * passed where `(Int) -> T` is expected takes Kotlin's implicit `it` whether or not it names it, so `apply1(3) { 7 }`
 * handed a lambda taking nothing to a `(Int) -> Int`. C++ converts neither, so neither program built. The frontend
 * knows the answer, from the function type the lambda is passed as.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
@RunWith(CppProbeBatch::class)
class CppLambdaParameterTest {
    private fun run0(block: () -> Int): Int = block()

    private fun apply1(
        x: Int,
        f: (Int) -> Int,
    ): Int = f(x)

    @Test
    fun `a lambda taking nothing may hold a nested lambda that names it`() {
        val kotlin = "" + run0 { apply1(3) { it + 1 } }
        CppExecutionHarness.assertProbe(
            """
            fun run0(block: () -> Int): Int = block()

            fun apply1(x: Int, f: (Int) -> Int): Int = f(x)

            fun probe(): String = "" + run0 { apply1(3) { it + 1 } }
            """,
            kotlin,
        )
    }

    @Test
    fun `a lambda takes its implicit parameter without naming it`() {
        val kotlin = "" + apply1(3) { 7 }
        CppExecutionHarness.assertProbe(
            """
            fun apply1(x: Int, f: (Int) -> Int): Int = f(x)

            fun probe(): String = "" + apply1(3) { 7 }
            """,
            kotlin,
        )
    }

    @Test
    fun `a stdlib call's lambda follows its type too`() {
        // getOrPut's default is a `() -> V`: the member-call path rendered it by the same text test.
        val m = mutableMapOf<String, Int>()
        val kotlin = "" + m.getOrPut("k") { apply1(2) { it * 10 } }
        CppExecutionHarness.assertProbe(
            """
            fun apply1(x: Int, f: (Int) -> Int): Int = f(x)

            fun probe(): String {
                val m = mutableMapOf<String, Int>()
                return "" + m.getOrPut("k") { apply1(2) { it * 10 } }
            }
            """,
            kotlin,
        )
    }
}
