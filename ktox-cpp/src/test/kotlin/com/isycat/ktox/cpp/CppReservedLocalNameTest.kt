package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Locals and parameters named with a word JavaScript or C++ reserves, EXECUTED under zig c++.
 *
 * Kotlin allows `new`, `default`, `function`, `let`, `const`, `delete`, `yield`, `arguments` and `int` as the name of a
 * local, a parameter, a lambda parameter, a destructured local, a loop variable or a caught exception. JavaScript
 * reserves most of them and C++ reserves `int`, `typename` and `const`; the JS twin (JsReservedLocalNameTest) is where
 * they failed to load. Core renames them for every target, so this pins the same shapes here.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
@RunWith(CppProbeBatch::class)
class CppReservedLocalNameTest {
    private fun f(
        new: Int,
        default: Int = 2,
    ): Int {
        val int = new + default
        val function = { let: Int -> let * int }
        return function(3)
    }

    private fun destructured(): String {
        val (delete, typename) = Pair(1, 2)
        var const = 0
        for (yield in 1..3) const += yield
        val arguments = delete + typename
        return "" + arguments + "," + const
    }

    private fun caught(): String =
        try {
            throw IllegalStateException("boom")
        } catch (default: IllegalStateException) {
            "caught " + default.message
        }

    private fun nullable(): String {
        val switch: Int? = null
        val eval: String? = null
        return "x" + switch + eval
    }

    @Test
    fun `reserved-word parameters, locals and lambda parameters`() {
        CppExecutionHarness.assertProbe(
            """
            fun f(new: Int, default: Int = 2): Int {
                val int = new + default
                val function = { let: Int -> let * int }
                return function(3)
            }

            fun probe(): String = "" + f(1) + "," + f(default = 5, new = 1)
            """,
            "" + f(1) + "," + f(default = 5, new = 1),
        )
    }

    @Test
    fun `reserved-word destructured locals and loop variables`() {
        CppExecutionHarness.assertProbe(
            """
            fun destructured(): String {
                val (delete, typename) = Pair(1, 2)
                var const = 0
                for (yield in 1..3) const += yield
                val arguments = delete + typename
                return "" + arguments + "," + const
            }

            fun probe(): String = destructured()
            """,
            destructured(),
        )
    }

    @Test
    fun `a reserved-word caught exception`() {
        CppExecutionHarness.assertProbe(
            """
            fun caught(): String =
                try {
                    throw IllegalStateException("boom")
                } catch (default: IllegalStateException) {
                    "caught " + default.message
                }

            fun probe(): String = caught()
            """,
            caught(),
        )
    }

    @Test
    fun `reserved-word nullable locals keep their types`() {
        CppExecutionHarness.assertProbe(
            """
            fun nullable(): String {
                val switch: Int? = null
                val eval: String? = null
                return "x" + switch + eval
            }

            fun probe(): String = nullable()
            """,
            nullable(),
        )
    }
}
