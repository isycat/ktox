package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A `when` used as a VALUE answers the type Kotlin says it answers, EXECUTED under zig c++.
 *
 * C++ writes such a `when` as a lambda called in place, and what its branches DEDUCE is not what Kotlin says: every
 * branch of a String `when` is a literal, whose C++ type is `const char*`, so the value would not join a string
 * (`when (n) { … } + ","` does not compile) and branches of differing spellings — a literal in one, a `std::string`
 * in another — deduce apart outright. Core stamps what each `when` answers and the emitter names it.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppWhenValueTypeTest {
    @Test
    fun `a String when joins a string`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val n = 2
                val word = when (n) {
                    1 -> "one"
                    2 -> "two"
                    else -> "many"
                }
                return word + "," + when (n) {
                    1 -> "first"
                    else -> "later"
                }
            }
            """,
            probe(2),
        )
    }

    @Test
    fun `a when whose branches are a literal and a value answers one type`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val name = "alice"
                val n = 3
                val answer = when (n) {
                    1 -> "one"
                    else -> name + "!"
                }
                return answer + "." + answer.length
            }
            """,
            "alice!" + "." + "alice!".length,
        )
    }

    private fun probe(n: Int): String {
        val word =
            when (n) {
                1 -> "one"
                2 -> "two"
                else -> "many"
            }
        return word + "," +
            when (n) {
                1 -> "first"
                else -> "later"
            }
    }
}
