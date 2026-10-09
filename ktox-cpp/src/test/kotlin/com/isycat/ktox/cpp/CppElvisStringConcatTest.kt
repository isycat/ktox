package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * An ELVIS whose value is a String concatenates, EXECUTED under zig c++.
 *
 * The twin of LuaElvisStringConcatTest, where the bug was: lua spells concatenation `..` and `+` is arithmetic, and
 * the emitter answered "not a String" for every binary that was not itself a `+` chain. C++ has the same question -
 * a `std::string` and an `int32_t` do not add - so the shape is executed here too.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppElvisStringConcatTest {
    @Test
    fun `an elvis answering a String concatenates with a number`() {
        val missing: String? = null
        val there: String? = "yes"
        val n = 2
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val missing: String? = null
                val there: String? = "yes"
                val n = 2
                return (missing ?: "-") + n + ((there ?: "-") + n)
            }
            """,
            (missing ?: "-") + n + ((there ?: "-") + n),
        )
    }

    @Test
    fun `an elvis on the RIGHT of a plus concatenates too`() {
        val missing: String? = null
        val n = 7
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val missing: String? = null
                val n = 7
                return n.toString() + (missing ?: "-")
            }
            """,
            n.toString() + (missing ?: "-"),
        )
    }
}
